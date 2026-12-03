import { extractText, kyioGet, MODEL_ENDPOINTS, type ModelId } from "@/lib/kyio";

/**
 * AI proxy layer: sits between the app and the Kyio gateway.
 * - Tries the preferred route first with the full prompt.
 * - If it times out / fails, retries on the other gateway route with a compact prompt.
 * - Keeps the whole thing inside one serverless invocation (budget < maxDuration).
 */
const ROUTE_ORDER: ModelId[] = ["vulkanx", "vulkano"];

export type ProxyAttempt = { model: ModelId; ok: boolean; ms: number; error?: string };

export class ProxyError extends Error {
  attempts: ProxyAttempt[];
  constructor(message: string, attempts: ProxyAttempt[]) {
    super(message);
    this.name = "ProxyError";
    this.attempts = attempts;
  }
}

export function isTimeoutError(message: string) {
  return /timeout|timed out|aborted|abort/i.test(message);
}

export function friendlyAiError(message: string, attempts = 0) {
  if (isTimeoutError(message)) {
    return `Server AI sedang lambat dan belum sempat menjawab${attempts > 1 ? ` (sudah dicoba di ${attempts} jalur)` : ""}. Coba kirim ulang sebentar lagi, atau minta hasil yang lebih singkat / dipecah per bagian.`;
  }
  if (/fetch failed|ENOTFOUND|ECONN|EAI_AGAIN|network|socket/i.test(message)) {
    return "Gateway AI tidak bisa dijangkau dari server saat ini. Coba lagi beberapa saat lagi.";
  }
  if (/Gateway error 429/.test(message)) return "Gateway AI sedang membatasi permintaan. Tunggu sebentar lalu coba lagi.";
  return message;
}

export async function askWithFallback(preferred: ModelId, fullPrompt: string, compactPrompt: string, budgetMs = 54_000) {
  const started = Date.now();
  const chain: ModelId[] = [preferred];
  for (const candidate of ROUTE_ORDER) {
    if (!chain.some((item) => MODEL_ENDPOINTS[item] === MODEL_ENDPOINTS[candidate])) chain.push(candidate);
  }

  const attempts: ProxyAttempt[] = [];
  let lastError = "Semua jalur AI gagal.";
  for (let index = 0; index < chain.length; index += 1) {
    const left = budgetMs - (Date.now() - started);
    if (left < 5_000) break;
    const timeoutMs = index === chain.length - 1 ? left : Math.floor(left * 0.55);
    const model = chain[index];
    const t0 = Date.now();
    try {
      const payload = await kyioGet(MODEL_ENDPOINTS[model], index === 0 ? fullPrompt : compactPrompt, timeoutMs);
      const text = extractText(payload).trim();
      if (!text) throw new Error("Respons model kosong.");
      attempts.push({ model, ok: true, ms: Date.now() - t0 });
      return { text, model, fallbackFrom: index === 0 ? null : preferred, attempts };
    } catch (error) {
      lastError = error instanceof Error ? error.message : String(error);
      attempts.push({ model, ok: false, ms: Date.now() - t0, error: lastError.slice(0, 160) });
    }
  }
  throw new ProxyError(lastError, attempts);
}
