import { NextResponse } from "next/server";
import { lookup } from "node:dns/promises";
import { isIP } from "node:net";
import { z } from "zod";
import { rateLimit, requestIp } from "@/lib/rate-limit";

export const runtime = "nodejs";
export const maxDuration = 20;

const bodySchema = z.object({ url: z.string().trim().min(3).max(2_000) });
const MAX_BYTES = 1_200_000;

function isPrivateIpv4(ip: string) {
  const parts = ip.split(".").map(Number);
  if (parts.length !== 4 || parts.some((part) => !Number.isInteger(part) || part < 0 || part > 255)) return true;
  const [a, b] = parts;
  return a === 0 || a === 10 || a === 127 || a >= 224 || (a === 169 && b === 254) ||
    (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) ||
    (a === 100 && b >= 64 && b <= 127) || (a === 198 && (b === 18 || b === 19));
}

function isPrivateAddress(ip: string) {
  if (isIP(ip) === 4) return isPrivateIpv4(ip);
  if (isIP(ip) === 6) {
    const value = ip.toLowerCase();
    return value === "::" || value === "::1" || value.startsWith("fc") || value.startsWith("fd") ||
      value.startsWith("fe8") || value.startsWith("fe9") || value.startsWith("fea") || value.startsWith("feb") ||
      value.startsWith("::ffff:");
  }
  return true;
}

async function validatePublicUrl(value: string) {
  const url = new URL(value);
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password) throw new Error("Gunakan URL HTTP/HTTPS publik tanpa username atau password.");
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, "");
  if (!host || host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
    throw new Error("Alamat lokal atau jaringan internal tidak dapat dibaca.");
  }
  const ipVersion = isIP(host);
  if (ipVersion && isPrivateAddress(host)) throw new Error("IP privat atau alamat jaringan internal tidak diizinkan.");
  if (!ipVersion) {
    const addresses = await lookup(host, { all: true, verbatim: true });
    if (!addresses.length || addresses.some((entry) => isPrivateAddress(entry.address))) throw new Error("Domain tidak dapat diverifikasi sebagai alamat publik.");
  }
  url.hash = "";
  return url;
}

async function readLimited(response: Response) {
  const reader = response.body?.getReader();
  if (!reader) return "";
  const chunks: Uint8Array[] = [];
  let size = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > MAX_BYTES) {
      await reader.cancel();
      throw new Error("Halaman terlalu besar untuk dibaca (batas 1,2 MB).");
    }
    chunks.push(value);
  }
  const joined = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { joined.set(chunk, offset); offset += chunk.byteLength; }
  return new TextDecoder("utf-8", { fatal: false }).decode(joined);
}

function decodeEntities(value: string) {
  return value.replace(/&nbsp;/gi, " ").replace(/&amp;/gi, "&").replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'").replace(/&lt;/gi, "<").replace(/&gt;/gi, ">")
    .replace(/&#(\d+);/g, (_, code: string) => String.fromCodePoint(Number(code)))
    .replace(/&#x([\da-f]+);/gi, (_, code: string) => String.fromCodePoint(parseInt(code, 16)));
}

function metaValue(html: string, keys: string[]) {
  for (const key of keys) {
    const escaped = key.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const patterns = [
      new RegExp(`<meta[^>]+(?:property|name|itemprop)=["']${escaped}["'][^>]+content=["']([^"']+)["'][^>]*>`, "i"),
      new RegExp(`<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name|itemprop)=["']${escaped}["'][^>]*>`, "i")
    ];
    for (const pattern of patterns) {
      const match = html.match(pattern);
      if (match?.[1]) return decodeEntities(match[1].trim()).slice(0, 500);
    }
  }
  return "";
}

function extractStructuredDate(html: string) {
  const scripts = [...html.matchAll(/<script[^>]+type=["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi)];
  for (const script of scripts) {
    try {
      const parsed = JSON.parse(script[1]);
      const queue = Array.isArray(parsed) ? [...parsed] : [parsed];
      while (queue.length) {
        const item = queue.shift();
        if (!item || typeof item !== "object") continue;
        const data = item as Record<string, unknown>;
        for (const key of ["datePublished", "dateCreated", "uploadDate"]) {
          if (typeof data[key] === "string") return data[key] as string;
        }
        if (Array.isArray(data["@graph"])) queue.push(...data["@graph"]);
      }
    } catch { /* JSON-LD is optional and often malformed. */ }
  }
  return "";
}

function extractPageDate(html: string) {
  const structured = extractStructuredDate(html);
  const candidates = [
    metaValue(html, ["article:published_time", "datePublished", "date.created", "date", "pubdate", "publish_date", "og:published_time"]),
    structured,
    html.match(/<time[^>]+datetime=["']([^"']+)["']/i)?.[1] || ""
  ];
  for (const candidate of candidates) {
    if (!candidate) continue;
    const date = new Date(candidate);
    if (!Number.isNaN(date.getTime()) && date.getUTCFullYear() >= 1970 && date.getTime() <= Date.now() + 86_400_000) return date.toISOString();
  }
  return "";
}

function extractReadableText(html: string) {
  const main = html.match(/<(?:main|article)\b[^>]*>([\s\S]*?)<\/(?:main|article)>/i)?.[1] || html;
  const plain = main
    .replace(/<!--[\s\S]*?-->/g, " ")
    .replace(/<(script|style|svg|noscript|nav|footer|header|aside|form|iframe|button)\b[^>]*>[\s\S]*?<\/\1>/gi, " ")
    .replace(/<(br|\/p|\/div|\/li|\/h[1-6]|\/section|\/article|\/tr)\s*\/?>/gi, "\n")
    .replace(/<[^>]+>/g, " ");
  return decodeEntities(plain).replace(/[\t\r ]+/g, " ").replace(/\n\s*/g, "\n").replace(/\n{3,}/g, "\n\n").trim().slice(0, 12_000);
}

async function domainRegistrationDate(host: string) {
  if (isIP(host)) return "";
  try {
    const response = await fetch(`https://rdap.org/domain/${encodeURIComponent(host)}`, { headers: { accept: "application/rdap+json, application/json" }, signal: AbortSignal.timeout(3_500), cache: "no-store" });
    if (!response.ok) return "";
    const data = await response.json() as { events?: { eventAction?: string; eventDate?: string }[] };
    const registered = data.events?.find((event) => /registration|registered|domain registration/i.test(event.eventAction || ""))?.eventDate;
    if (!registered) return "";
    const date = new Date(registered);
    return Number.isNaN(date.getTime()) ? "" : date.toISOString();
  } catch { return ""; }
}

export async function POST(request: Request) {
  const ip = requestIp(request);
  if (!rateLimit(`research:${ip}`, 10, 60_000).allowed) return NextResponse.json({ error: "Batas pembacaan sumber tercapai. Coba lagi sebentar." }, { status: 429 });
  try {
    const { url: rawUrl } = bodySchema.parse(await request.json());
    const normalized = /^https?:\/\//i.test(rawUrl) ? rawUrl : `https://${rawUrl}`;
    let target = await validatePublicUrl(normalized);
    let response: Response | null = null;
    for (let attempt = 0; attempt < 4; attempt += 1) {
      response = await fetch(target, {
        redirect: "manual", cache: "no-store", signal: AbortSignal.timeout(12_000),
        headers: { "user-agent": "Mozilla/5.0 (compatible; VULKANXResearch/1.3; +https://example.org/bot)", accept: "text/html, text/plain;q=0.9" }
      });
      if ([301, 302, 303, 307, 308].includes(response.status)) {
        const location = response.headers.get("location");
        if (!location) throw new Error("Website mengarahkan ke alamat yang tidak valid.");
        target = await validatePublicUrl(new URL(location, target).toString());
        continue;
      }
      break;
    }
    if (!response) throw new Error("Website tidak memberi respons.");
    if (!response.ok) throw new Error(`Website mengembalikan HTTP ${response.status}.`);
    const contentType = response.headers.get("content-type") || "";
    if (!/(text\/html|text\/plain|application\/xhtml\+xml)/i.test(contentType)) throw new Error(`Format ${contentType || "tidak diketahui"} tidak didukung. Masukkan halaman HTML atau teks, bukan file unduhan.`);
    const html = await readLimited(response);
    const title = metaValue(html, ["og:title", "twitter:title"]) || decodeEntities(html.match(/<title[^>]*>([\s\S]*?)<\/title>/i)?.[1] || "Website tanpa judul").replace(/\s+/g, " ").trim().slice(0, 240);
    const description = metaValue(html, ["description", "og:description", "twitter:description"]);
    const publishedAt = extractPageDate(html);
    const domainCreatedAt = await domainRegistrationDate(target.hostname.toLowerCase().replace(/^www\./, ""));
    const text = extractReadableText(html);
    if (text.length < 40) throw new Error("Isi halaman terlalu sedikit atau dilindungi JavaScript/login sehingga tidak dapat dibaca otomatis.");
    return NextResponse.json({
      title, url: target.toString(), source: target.hostname, description,
      publishedAt, domainCreatedAt, content: text,
      fetchedAt: new Date().toISOString(),
      dateNote: publishedAt ? "Tanggal publikasi berasal dari metadata halaman." : "Website tidak menyediakan tanggal publikasi yang dapat diverifikasi.",
      domainDateNote: domainCreatedAt ? "Tanggal registrasi domain berasal dari RDAP; ini bukan tanggal pertama website tampil." : "Tanggal registrasi domain tidak tersedia dari RDAP."
    });
  } catch (error) {
    const message = error instanceof Error ? error.message : "Sumber gagal dibaca.";
    return NextResponse.json({ error: message.slice(0, 400) }, { status: 502 });
  }
}
