"use client";

/**
 * Perekam video di browser: menggambar frame ke <canvas>, merekamnya dengan
 * MediaRecorder, dan (opsional) menyatukan audio. Tidak butuh server/FFmpeg,
 * jadi bisa dipakai di Vercel maupun di HP.
 */

export type RecorderFormat = { mime: string; ext: "mp4" | "webm" };

const CANDIDATES: RecorderFormat[] = [
  { mime: "video/mp4;codecs=avc1.42E01E,mp4a.40.2", ext: "mp4" },
  { mime: "video/mp4;codecs=avc1", ext: "mp4" },
  { mime: "video/mp4", ext: "mp4" },
  { mime: "video/webm;codecs=vp9,opus", ext: "webm" },
  { mime: "video/webm;codecs=vp8,opus", ext: "webm" },
  { mime: "video/webm", ext: "webm" }
];

export function isRecordingSupported() {
  return typeof window !== "undefined" && typeof MediaRecorder !== "undefined" && typeof HTMLCanvasElement !== "undefined" && "captureStream" in HTMLCanvasElement.prototype;
}

export function pickRecorderFormat(): RecorderFormat | null {
  if (typeof MediaRecorder === "undefined") return null;
  for (const candidate of CANDIDATES) {
    try { if (MediaRecorder.isTypeSupported(candidate.mime)) return candidate; } catch { /* try the next candidate */ }
  }
  return null;
}

type AudioContextCtor = typeof AudioContext;
function audioContextConstructor(): AudioContextCtor | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as { AudioContext?: AudioContextCtor; webkitAudioContext?: AudioContextCtor };
  return w.AudioContext || w.webkitAudioContext || null;
}

export async function decodeAudioFile(file: File): Promise<AudioBuffer> {
  const Ctor = audioContextConstructor();
  if (!Ctor) throw new Error("Browser ini tidak mendukung Web Audio.");
  const context = new Ctor();
  try {
    const data = await file.arrayBuffer();
    return await context.decodeAudioData(data);
  } finally { void context.close().catch(() => undefined); }
}

export type RecordOptions = {
  canvas: HTMLCanvasElement;
  fps?: number;
  durationMs: number;
  /** Dipanggil tiap frame dengan waktu (ms) sejak rekaman mulai. */
  draw: (tMs: number) => void;
  audio?: AudioBuffer | null;
  videoBitsPerSecond?: number;
  onProgress?: (ratio: number) => void;
  signal?: AbortSignal;
};

export type RecordResult = { blob: Blob; mime: string; ext: "mp4" | "webm" };

export async function recordCanvas(options: RecordOptions): Promise<RecordResult> {
  if (!isRecordingSupported()) throw new Error("Browser ini belum mendukung perekaman canvas. Pakai Chrome atau Samsung Internet terbaru.");
  const format = pickRecorderFormat();
  if (!format) throw new Error("Browser tidak punya codec video yang bisa dipakai untuk merekam.");
  const fps = options.fps ?? 30;
  options.draw(0);
  const stream = options.canvas.captureStream(fps);

  let audioContext: AudioContext | null = null;
  let audioSource: AudioBufferSourceNode | null = null;
  if (options.audio) {
    const Ctor = audioContextConstructor();
    if (Ctor) {
      audioContext = new Ctor();
      if (audioContext.state === "suspended") await audioContext.resume().catch(() => undefined);
      const destination = audioContext.createMediaStreamDestination();
      audioSource = audioContext.createBufferSource();
      audioSource.buffer = options.audio;
      audioSource.connect(destination);
      destination.stream.getAudioTracks().forEach((track) => stream.addTrack(track));
    }
  }

  const chunks: BlobPart[] = [];
  const recorder = new MediaRecorder(stream, { mimeType: format.mime, videoBitsPerSecond: options.videoBitsPerSecond ?? 5_000_000 });
  recorder.ondataavailable = (event) => { if (event.data && event.data.size > 0) chunks.push(event.data); };

  const finished = new Promise<void>((resolve, reject) => {
    recorder.onstop = () => resolve();
    recorder.onerror = () => reject(new Error("Perekaman video gagal di browser ini."));
  });

  recorder.start(250);
  const startedAt = performance.now();
  audioSource?.start();
  let aborted = false;

  await new Promise<void>((resolve) => {
    const tick = () => {
      if (options.signal?.aborted) { aborted = true; resolve(); return; }
      const elapsed = performance.now() - startedAt;
      const clamped = Math.min(elapsed, options.durationMs);
      options.draw(clamped);
      options.onProgress?.(clamped / options.durationMs);
      if (elapsed >= options.durationMs) { resolve(); return; }
      requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  });

  // Tahan sebentar supaya frame terakhir ikut tertulis.
  await new Promise((resolve) => setTimeout(resolve, 250));
  if (recorder.state !== "inactive") recorder.stop();
  await finished;
  try { audioSource?.stop(); } catch { /* already stopped */ }
  stream.getTracks().forEach((track) => track.stop());
  if (audioContext) void audioContext.close().catch(() => undefined);
  if (aborted) throw new Error("Perekaman dibatalkan.");

  const blob = new Blob(chunks, { type: format.mime.split(";")[0] });
  if (!blob.size) throw new Error("Hasil rekaman kosong. Biarkan tab tetap terbuka selama proses rekam.");
  return { blob, mime: blob.type, ext: format.ext };
}

export function roundedRectPath(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  const radius = Math.max(0, Math.min(r, w / 2, h / 2));
  ctx.beginPath();
  ctx.moveTo(x + radius, y);
  ctx.arcTo(x + w, y, x + w, y + h, radius);
  ctx.arcTo(x + w, y + h, x, y + h, radius);
  ctx.arcTo(x, y + h, x, y, radius);
  ctx.arcTo(x, y, x + w, y, radius);
  ctx.closePath();
}

export const clamp01 = (value: number) => Math.max(0, Math.min(1, value));
export const easeOutCubic = (value: number) => 1 - Math.pow(1 - clamp01(value), 3);
export const easeOutBack = (value: number) => { const t = clamp01(value) - 1; return 1 + 2.70158 * t * t * t + 1.70158 * t * t; };
export const easeInOut = (value: number) => { const t = clamp01(value); return t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2; };
export const pseudoRandom = (seed: number) => { const x = Math.sin(seed * 127.1 + 311.7) * 43758.5453; return x - Math.floor(x); };
