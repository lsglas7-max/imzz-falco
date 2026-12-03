"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createCodeCinema, type CinemaTheme, type CodeCinema } from "@/lib/code-cinema";
import { decodeAudioFile, isRecordingSupported, pickRecorderFormat, recordCanvas } from "@/lib/recorder";

/** Logo kecil Code Cinema: layar kode dengan tombol play dan percikan. */
export function CinemaLogo({ size = 16 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true" className="cinema-logo-svg">
      <rect x="2.5" y="4" width="19" height="14" rx="3.5" stroke="currentColor" strokeWidth="1.8" />
      <path d="M10 8.2v5.6l4.6-2.8L10 8.2Z" fill="currentColor" />
      <path d="M7 21h10" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
      <path d="M20.5 1.5v3M19 3h3" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
    </svg>
  );
}

export function CodeCinemaButton({ onClick, disabled, label = "Code Cinema" }: { onClick: () => void; disabled?: boolean; label?: string }) {
  return (
    <button type="button" className="cinema-logo-btn" disabled={disabled} onClick={onClick} title="Code Cinema: ubah kode ini jadi video ngoding ala TikTok" aria-label={label}>
      <CinemaLogo size={15} />
      <span className="cinema-logo-dot" aria-hidden="true" />
    </button>
  );
}

function saveBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url; anchor.download = filename; anchor.rel = "noopener";
  document.body.appendChild(anchor); anchor.click(); anchor.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

type Props = {
  code: string;
  fileName: string;
  bpm?: number | null;
  onClose: () => void;
  notify: (message: string) => void;
};

const THEME_LABELS: Record<CinemaTheme, string> = { neon: "Neon", matrix: "Matrix", clean: "Clean B/W" };

export function CodeCinemaModal({ code, fileName, bpm, onClose, notify }: Props) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const frameRef = useRef(0);
  const abortRef = useRef<AbortController | null>(null);
  const resultUrlRef = useRef("");
  const [theme, setTheme] = useState<CinemaTheme>("neon");
  const [vertical, setVertical] = useState(true);
  const [caption, setCaption] = useState("AI lagi ngoding live");
  const [mode, setMode] = useState<"idle" | "playing" | "recording">("idle");
  const [progress, setProgress] = useState(0);
  const [audioFile, setAudioFile] = useState<File | null>(null);
  const [result, setResult] = useState<{ url: string; ext: string; size: number; blob: Blob } | null>(null);
  const supported = typeof window !== "undefined" && isRecordingSupported() && Boolean(pickRecorderFormat());

  const cinema: CodeCinema = useMemo(() => createCodeCinema({ code, fileName, theme, vertical, caption, bpm }), [code, fileName, theme, vertical, caption, bpm]);

  const stopPlayback = useCallback(() => { cancelAnimationFrame(frameRef.current); frameRef.current = 0; }, []);

  const drawStill = useCallback(() => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext("2d");
    if (!canvas || !ctx) return;
    canvas.width = cinema.width; canvas.height = cinema.height;
    const target = Math.min(cinema.durationMs * 0.42, 6000);
    for (let t = 0; t <= target; t += 40) cinema.draw(ctx, t);
  }, [cinema]);

  useEffect(() => { stopPlayback(); setMode((current) => current === "recording" ? current : "idle"); setProgress(0); drawStill(); }, [cinema, drawStill, stopPlayback]);

  useEffect(() => () => {
    stopPlayback(); abortRef.current?.abort();
    if (resultUrlRef.current) URL.revokeObjectURL(resultUrlRef.current);
  }, [stopPlayback]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => { if (event.key === "Escape" && mode !== "recording") onClose(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [mode, onClose]);

  const play = () => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext("2d");
    if (!canvas || !ctx || mode === "recording") return;
    stopPlayback();
    canvas.width = cinema.width; canvas.height = cinema.height;
    setMode("playing");
    const startedAt = performance.now();
    const tick = () => {
      const elapsed = performance.now() - startedAt;
      cinema.draw(ctx, Math.min(elapsed, cinema.durationMs));
      setProgress(Math.min(1, elapsed / cinema.durationMs));
      if (elapsed < cinema.durationMs) frameRef.current = requestAnimationFrame(tick);
      else { frameRef.current = 0; setMode("idle"); }
    };
    frameRef.current = requestAnimationFrame(tick);
  };

  const pickAudio = async (file: File | null) => {
    if (!file) { setAudioFile(null); return; }
    if (file.size > 24 * 1024 * 1024) { notify("File audio maksimal 24 MB."); return; }
    setAudioFile(file);
  };

  const record = async () => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext("2d");
    if (!canvas || !ctx || mode === "recording") return;
    if (!supported) { notify("Browser ini belum mendukung rekam video. Pakai Chrome atau Samsung Internet terbaru."); return; }
    stopPlayback();
    setMode("recording"); setProgress(0);
    if (resultUrlRef.current) { URL.revokeObjectURL(resultUrlRef.current); resultUrlRef.current = ""; }
    setResult(null);
    canvas.width = cinema.width; canvas.height = cinema.height;
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      const audio = audioFile ? await decodeAudioFile(audioFile) : null;
      const output = await recordCanvas({
        canvas, fps: 30, durationMs: cinema.durationMs, audio, signal: controller.signal,
        draw: (t) => cinema.draw(ctx, t), onProgress: setProgress
      });
      const url = URL.createObjectURL(output.blob);
      resultUrlRef.current = url;
      setResult({ url, ext: output.ext, size: output.blob.size, blob: output.blob });
      notify(`Video siap · ${(output.blob.size / 1024 / 1024).toFixed(1)} MB (${output.ext.toUpperCase()}). Tekan Simpan video.`);
    } catch (error) {
      notify(error instanceof Error ? error.message : "Rekam video gagal.");
    } finally { abortRef.current = null; setMode("idle"); drawStill(); }
  };

  const shareResult = async () => {
    if (!result) return;
    const file = new File([result.blob], `vulkanx-code-cinema.${result.ext}`, { type: result.blob.type });
    if (navigator.share && navigator.canShare?.({ files: [file] })) {
      try { await navigator.share({ files: [file], title: "VULKANX Code Cinema" }); return; } catch { /* fall through to download */ }
    }
    saveBlob(result.blob, file.name);
  };

  const seconds = Math.round(cinema.durationMs / 1000);

  return (
    <div className="cinema-overlay" role="dialog" aria-modal="true" aria-label="Code Cinema" onClick={(event) => { if (event.target === event.currentTarget && mode !== "recording") onClose(); }}>
      <div className="cinema-panel">
        <div className="cinema-head">
          <div><div className="mini-label">CODE CINEMA · TIKTOK STYLE</div><strong>{fileName}</strong></div>
          <button className="text-action" onClick={() => { if (mode === "recording") abortRef.current?.abort(); onClose(); }} aria-label="Tutup">Tutup</button>
        </div>
        <div className="cinema-stage" style={{ aspectRatio: vertical ? "9 / 16" : "16 / 9" }}>
          <canvas ref={canvasRef} className="cinema-canvas" />
          {mode === "recording" && <div className="cinema-rec-badge">● REC {Math.round(progress * 100)}%</div>}
        </div>
        <div className="cinema-progress"><span style={{ width: `${progress * 100}%` }} /></div>
        <div className="cinema-controls">
          <div className="cinema-row">
            {(Object.keys(THEME_LABELS) as CinemaTheme[]).map((key) => <button key={key} className={`cinema-chip ${theme === key ? "active" : ""}`} disabled={mode === "recording"} onClick={() => setTheme(key)}>{THEME_LABELS[key]}</button>)}
            <span className="cinema-sep" />
            <button className={`cinema-chip ${vertical ? "active" : ""}`} disabled={mode === "recording"} onClick={() => setVertical(true)}>9:16</button>
            <button className={`cinema-chip ${!vertical ? "active" : ""}`} disabled={mode === "recording"} onClick={() => setVertical(false)}>16:9</button>
          </div>
          <input className="field" value={caption} maxLength={60} disabled={mode === "recording"} onChange={(event) => setCaption(event.target.value)} placeholder="Caption di atas video" />
          <label className="cinema-audio">
            <span>{audioFile ? `Musik: ${audioFile.name}` : "Tambah musik (opsional)"}</span>
            <input type="file" accept="audio/*,.mp3,.m4a,.wav,.aac,.ogg" disabled={mode === "recording"} onChange={(event) => { void pickAudio(event.target.files?.[0] ?? null); event.currentTarget.value = ""; }} />
          </label>
          <div className="cinema-row">
            <button className="secondary-btn" disabled={mode === "recording"} onClick={play}>{mode === "playing" ? "Ulangi preview" : "Putar preview"}</button>
            <button className="primary-btn" disabled={mode === "recording"} onClick={() => void record()}>{mode === "recording" ? `Merekam ${Math.round(progress * 100)}%...` : `Rekam video (${seconds} dtk)`}</button>
          </div>
          {!supported && <p className="research-footnote">Browser ini belum mendukung rekam canvas. Preview tetap jalan, tapi simpan video butuh Chrome/Samsung Internet terbaru.</p>}
          {mode === "recording" && <p className="research-footnote">Biarkan tab ini tetap terbuka dan di layar sampai selesai. Rekaman berjalan real-time.</p>}
        </div>
        {result && <div className="cinema-result">
          <video src={result.url} controls playsInline className="cinema-video" />
          <div className="cinema-row">
            <button className="primary-btn" onClick={() => saveBlob(result.blob, `vulkanx-code-cinema.${result.ext}`)}>Simpan video ({result.ext.toUpperCase()} · {(result.size / 1024 / 1024).toFixed(1)} MB)</button>
            <button className="secondary-btn" onClick={() => void shareResult()}>Bagikan</button>
          </div>
        </div>}
      </div>
    </div>
  );
}
