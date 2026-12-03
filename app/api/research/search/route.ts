import { NextResponse } from "next/server";
import { z } from "zod";
import { rateLimit, requestIp } from "@/lib/rate-limit";
import { parseBing, parseDuckDuckGo } from "@/lib/web-search-html";

export const runtime = "nodejs";
export const maxDuration = 20;

const schema = z.object({ query: z.string().trim().min(2).max(240) });
const MAX_SEARCH_BYTES = 1_500_000;
const BLOCKED_HOSTS = ["duckduckgo.com", "bing.com", "google.com", "yahoo.com", "search.yahoo.com"];


async function readSearchHtml(url: URL) {
  const response = await fetch(url, {
    redirect: "follow",
    cache: "no-store",
    signal: AbortSignal.timeout(9_000),
    headers: {
      "user-agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
      accept: "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
      "accept-language": "en-US,en;q=0.9,id;q=0.8"
    }
  });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  const type = response.headers.get("content-type") || "";
  if (!type.includes("text/html")) throw new Error("Search engine did not return HTML.");
  const reader = response.body?.getReader();
  if (!reader) throw new Error("Search response has no body.");
  const chunks: Uint8Array[] = [];
  let total = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_SEARCH_BYTES) { await reader.cancel(); throw new Error("Search response too large."); }
    chunks.push(value);
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  return new TextDecoder().decode(bytes);
}

export async function POST(request: Request) {
  const ip = requestIp(request);
  if (!rateLimit(`web-search:${ip}`, 8, 60_000).allowed) {
    return NextResponse.json({ error: "Batas pencarian tercapai. Coba lagi dalam satu menit." }, { status: 429 });
  }
  try {
    const { query } = schema.parse(await request.json());
    const ddg = new URL("https://html.duckduckgo.com/html/");
    ddg.searchParams.set("q", query);
    let htmlError = "";
    try {
      const html = await readSearchHtml(ddg);
      const results = parseDuckDuckGo(html);
      if (results.length) return NextResponse.json({ query, provider: "DuckDuckGo HTML", results, searchedAt: new Date().toISOString() });
      htmlError = "DuckDuckGo tidak mengembalikan hasil yang dapat dibaca.";
    } catch (error) { htmlError = error instanceof Error ? error.message : "DuckDuckGo request gagal."; }

    const bing = new URL("https://www.bing.com/search");
    bing.searchParams.set("q", query);
    try {
      const html = await readSearchHtml(bing);
      const results = parseBing(html);
      if (results.length) return NextResponse.json({ query, provider: "Bing HTML", results, searchedAt: new Date().toISOString() });
      throw new Error("Bing tidak mengembalikan hasil yang dapat dibaca.");
    } catch (error) {
      const detail = error instanceof Error ? error.message : "Bing request gagal.";
      const fallbackUrl = `https://www.google.com/search?q=${encodeURIComponent(query)}`;
      return NextResponse.json({
        error: `Mesin pencari menolak atau membatasi pembacaan otomatis (${htmlError}; ${detail}). Coba buka hasil pencarian langsung.`,
        fallbackUrl,
        query,
        provider: "manual fallback",
        results: []
      }, { status: 502 });
    }
  } catch (error) {
    const message = error instanceof Error ? error.message : "Pencarian website gagal.";
    return NextResponse.json({ error: message.slice(0, 400) }, { status: 400 });
  }
}
