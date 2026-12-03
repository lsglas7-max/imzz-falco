import { NextResponse } from "next/server";
import { lookup } from "node:dns/promises";
import { isIP } from "node:net";
import { imageSchema } from "@/lib/schemas";
import { extractImageUrls, kyioGet } from "@/lib/kyio";
import { rateLimit, requestIp } from "@/lib/rate-limit";

export const runtime = "nodejs";
export const maxDuration = 60;

const MAX_IMAGE_BYTES = 10 * 1024 * 1024;
const ALLOWED_IMAGE_TYPES = new Set(["image/png", "image/jpeg", "image/webp", "image/avif", "image/gif"]);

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

async function validatePublicImageUrl(value: string) {
  const url = new URL(value);
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password) throw new Error("Gateway mengembalikan URL gambar yang tidak valid.");
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, "");
  if (!host || host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
    throw new Error("Host gambar bukan alamat publik yang diizinkan.");
  }
  if (isIP(host)) {
    if (isPrivateAddress(host)) throw new Error("Alamat gambar privat ditolak.");
  } else {
    const addresses = await lookup(host, { all: true, verbatim: true });
    if (!addresses.length || addresses.some((entry) => isPrivateAddress(entry.address))) throw new Error("Domain gambar tidak dapat diverifikasi sebagai alamat publik.");
  }
  url.hash = "";
  return url;
}

function sniffImage(bytes: Uint8Array): string {
  if (bytes.length >= 8 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) return "image/png";
  if (bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return "image/jpeg";
  if (bytes.length >= 12 && String.fromCharCode(...bytes.slice(0, 4)) === "RIFF" && String.fromCharCode(...bytes.slice(8, 12)) === "WEBP") return "image/webp";
  if (bytes.length >= 6 && /^GIF8[79]a$/.test(String.fromCharCode(...bytes.slice(0, 6)))) return "image/gif";
  if (bytes.length >= 12 && /^ftypavis?$/.test(String.fromCharCode(...bytes.slice(4, 12)))) return "image/avif";
  return "";
}

async function fetchImageAsDataUrl(initialUrl: string) {
  let target = await validatePublicImageUrl(initialUrl);
  let response: Response | null = null;
  for (let attempt = 0; attempt < 4; attempt += 1) {
    response = await fetch(target, {
      redirect: "manual",
      cache: "no-store",
      signal: AbortSignal.timeout(14_000),
      headers: { accept: "image/avif,image/webp,image/png,image/jpeg,image/gif;q=0.9,*/*;q=0.1", "user-agent": "Mozilla/5.0 VULKANX-ImageProxy/1.0" }
    });
    if ([301, 302, 303, 307, 308].includes(response.status)) {
      const location = response.headers.get("location");
      if (!location) throw new Error("CDN gambar memberikan redirect tanpa tujuan.");
      target = await validatePublicImageUrl(new URL(location, target).toString());
      continue;
    }
    break;
  }
  if (!response) throw new Error("CDN gambar tidak memberi respons.");
  if (!response.ok) throw new Error(`CDN gambar mengembalikan HTTP ${response.status}.`);
  const reader = response.body?.getReader();
  if (!reader) throw new Error("File gambar tidak memiliki body.");
  const chunks: Uint8Array[] = [];
  let total = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_IMAGE_BYTES) { await reader.cancel(); throw new Error("Gambar dari gateway melebihi batas 10 MB."); }
    chunks.push(value);
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  const sniffedType = sniffImage(bytes);
  const declaredType = (response.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
  const mime = sniffedType || (ALLOWED_IMAGE_TYPES.has(declaredType) ? declaredType : "");
  if (!mime || !ALLOWED_IMAGE_TYPES.has(mime)) throw new Error("URL dari gateway tidak berisi gambar PNG, JPEG, WebP, AVIF, atau GIF yang valid.");
  return `data:${mime};base64,${Buffer.from(bytes).toString("base64")}`;
}

export async function POST(request: Request) {
  const ip = requestIp(request);
  if (!rateLimit(`image:${ip}`, 3, 60_000).allowed) return NextResponse.json({ error: "Batas image generation tercapai. Tunggu satu menit." }, { status: 429 });
  try {
    const { prompt, aspectRatio } = imageSchema.parse(await request.json());
    const payload = await kyioGet("/api/v2/ai/aiapp-image", prompt, 50_000, aspectRatio);
    const urls = extractImageUrls(payload);
    if (!urls.length) return NextResponse.json({ error: "Gateway merespons tetapi tidak mengembalikan URL gambar yang dikenali.", raw: JSON.stringify(payload).slice(0, 900) }, { status: 502 });

    const settled = await Promise.allSettled(urls.slice(0, 3).map(fetchImageAsDataUrl));
    const images = settled.flatMap((item) => item.status === "fulfilled" ? [item.value] : []);
    if (!images.length) {
      const detail = settled.find((item): item is PromiseRejectedResult => item.status === "rejected");
      const message = detail?.reason instanceof Error ? detail.reason.message : "File gambar dari gateway gagal diambil.";
      return NextResponse.json({ error: `Gateway mengirim link gambar, tetapi file-nya gagal diambil: ${message}` }, { status: 502 });
    }
    return NextResponse.json({ images, aspectRatio, prompt, proxied: true });
  } catch (error) {
    return NextResponse.json({ error: error instanceof Error ? error.message.slice(0, 350) : "Image generation gagal." }, { status: 502 });
  }
}
