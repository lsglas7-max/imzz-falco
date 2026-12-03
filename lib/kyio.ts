const BASE = (process.env.KYIO_BASE_URL || "https://api.kyio.web.id").replace(/\/$/, "");

export const MODEL_ENDPOINTS = {
  vulkanx: "/api/v2/ai/gpt-5",
  vulkano: "/api/v2/ai/claude-opus-5-5",
  terracortex: "/api/v2/ai/claude-opus-5-5"
} as const;

export type ModelId = keyof typeof MODEL_ENDPOINTS;

export async function kyioGet(path: string, query: string, timeoutMs = 38_000, aspectRatio = "1:1") {
  const allowed = [...Object.values(MODEL_ENDPOINTS), "/api/v2/ai/aiapp-image"];
  if (!allowed.includes(path)) throw new Error("Endpoint tidak diizinkan.");
  const url = new URL(path, BASE);
  url.searchParams.set("q", query);
  if (path === "/api/v2/ai/aiapp-image") {
    url.searchParams.set("model", "image-generator");
    url.searchParams.set("aspectRatio", aspectRatio);
  }
  const response = await fetch(url, {
    method: "GET",
    headers: { accept: "application/json" },
    signal: AbortSignal.timeout(timeoutMs),
    cache: "no-store"
  });
  const raw = await response.text();
  let body: unknown;
  try { body = JSON.parse(raw); } catch { body = raw; }
  if (!response.ok) {
    const message = typeof body === "object" && body && "message" in body ? String((body as {message: unknown}).message) : `Gateway error ${response.status}`;
    throw new Error(message.slice(0, 300));
  }
  return body;
}

export function extractText(payload: unknown): string {
  if (typeof payload === "string") return payload;
  if (!payload || typeof payload !== "object") return "";
  const obj = payload as Record<string, unknown>;
  const result = obj.result;
  if (typeof result === "string") return result;
  if (result && typeof result === "object") {
    const r = result as Record<string, unknown>;
    for (const key of ["response", "text", "content", "answer", "output"]) {
      if (typeof r[key] === "string") return r[key] as string;
    }
  }
  for (const key of ["response", "text", "content", "answer", "output", "message"]) {
    if (typeof obj[key] === "string") return obj[key] as string;
  }
  return "";
}

export function extractImageUrls(payload: unknown): string[] {
  const found = new Set<string>();
  const visit = (value: unknown, depth = 0) => {
    if (depth > 5 || value == null) return;
    if (typeof value === "string") {
      const match = value.match(/https?:\/\/[^\s"'<>]+/g) || [];
      for (const item of match) {
        try {
          const u = new URL(item.replace(/[),.;]+$/, ""));
          if (u.protocol.startsWith("http")) found.add(u.toString());
        } catch { /* ignore */ }
      }
      return;
    }
    if (Array.isArray(value)) { value.forEach((item) => visit(item, depth + 1)); return; }
    if (typeof value === "object") Object.values(value as Record<string, unknown>).forEach((item) => visit(item, depth + 1));
  };
  visit(payload);
  return [...found].slice(0, 4);
}
