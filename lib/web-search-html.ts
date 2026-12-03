export type SearchHit = { title: string; url: string; snippet: string; source: string };

const BLOCKED_HOSTS = ["duckduckgo.com", "bing.com", "google.com", "yahoo.com", "search.yahoo.com"];

function decodeEntities(value: string) {
  return value
    .replace(/&nbsp;|&#160;/gi, " ")
    .replace(/&amp;/gi, "&")
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&hellip;/gi, "…")
    .replace(/&mdash;/gi, "—")
    .replace(/&ndash;/gi, "–")
    .replace(/&#(\d+);/g, (_, code: string) => String.fromCodePoint(Number(code)))
    .replace(/&#x([\da-f]+);/gi, (_, code: string) => String.fromCodePoint(parseInt(code, 16)));
}

function cleanText(value: string, limit = 500) {
  return decodeEntities(value.replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi, " ").replace(/<style\b[^>]*>[\s\S]*?<\/style>/gi, " ").replace(/<[^>]+>/g, " "))
    .replace(/\s+/g, " ").trim().slice(0, limit);
}

function attr(attrs: string, name: string) {
  const match = attrs.match(new RegExp(`\\b${name}\\s*=\\s*(["'])([\\s\\S]*?)\\1`, "i"));
  return match?.[2] ? decodeEntities(match[2]) : "";
}

function unwrapResultUrl(raw: string, base: string) {
  try {
    const candidate = new URL(raw, base);
    if (candidate.hostname.endsWith("duckduckgo.com")) {
      const target = candidate.searchParams.get("uddg");
      if (target) return new URL(target);
    }
    if (candidate.hostname.endsWith("bing.com") && candidate.pathname === "/ck/a") {
      const target = candidate.searchParams.get("u");
      if (target?.startsWith("a1")) {
        const decoded = Buffer.from(target.slice(2), "base64").toString("utf8");
        if (/^https?:\/\//i.test(decoded)) return new URL(decoded);
      }
    }
    if (!["http:", "https:"].includes(candidate.protocol)) return null;
    if (BLOCKED_HOSTS.some((host) => candidate.hostname === host || candidate.hostname.endsWith(`.${host}`))) return null;
    if (candidate.username || candidate.password || !candidate.hostname.includes(".")) return null;
    candidate.hash = "";
    return candidate;
  } catch { return null; }
}

export function parseDuckDuckGo(html: string): SearchHit[] {
  const hits: SearchHit[] = [];
  const anchors = [...html.matchAll(/<a\b([^>]*class=["'][^"']*result__a[^"']*["'][^>]*)>([\s\S]*?)<\/a>/gi)];
  for (const match of anchors) {
    const href = attr(match[1], "href");
    const url = unwrapResultUrl(href, "https://html.duckduckgo.com/html/");
    const title = cleanText(match[2], 220);
    if (!url || title.length < 3) continue;
    const start = (match.index ?? 0) + match[0].length;
    const next = html.indexOf("class=\"result__a", start);
    const segment = html.slice(start, next >= 0 ? next : start + 5000);
    const snippetMatch = segment.match(/<a\b[^>]*class=["'][^"']*result__snippet[^"']*["'][^>]*>([\s\S]*?)<\/a>|<div\b[^>]*class=["'][^"']*result__snippet[^"']*["'][^>]*>([\s\S]*?)<\/div>/i);
    hits.push({ title, url: url.toString(), snippet: cleanText(snippetMatch?.[1] || snippetMatch?.[2] || "", 420), source: url.hostname });
  }
  return dedupe(hits);
}

export function parseBing(html: string): SearchHit[] {
  const hits: SearchHit[] = [];
  const blocks = [...html.matchAll(/<li\b[^>]*class=["'][^"']*b_algo[^"']*["'][^>]*>([\s\S]*?)<\/li>/gi)];
  for (const block of blocks) {
    const anchor = block[1].match(/<h2\b[^>]*>\s*<a\b([^>]*)>([\s\S]*?)<\/a>/i);
    if (!anchor) continue;
    const url = unwrapResultUrl(attr(anchor[1], "href"), "https://www.bing.com/search");
    const title = cleanText(anchor[2], 220);
    if (!url || title.length < 3) continue;
    const snippet = block[1].match(/<p\b[^>]*>([\s\S]*?)<\/p>/i)?.[1] || "";
    hits.push({ title, url: url.toString(), snippet: cleanText(snippet, 420), source: url.hostname });
  }
  return dedupe(hits);
}

function dedupe(hits: SearchHit[]) {
  const seen = new Set<string>();
  return hits.filter((hit) => {
    const key = hit.url.replace(/\/$/, "").toLowerCase();
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  }).slice(0, 10);
}

