import { clamp01, easeInOut, easeOutCubic, pseudoRandom } from "./recorder";

export type VideoScene = {
  headline: string;
  subline: string;
  durationSeconds: number;
  background: string;
  accent: string;
  visual: string;
};

export type SceneVideo = {
  width: number;
  height: number;
  durationMs: number;
  draw: (ctx: CanvasRenderingContext2D, tMs: number) => void;
};

const SANS = `system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`;
const FADE_MS = 600;

function hexToRgb(hex: string): [number, number, number] {
  const clean = hex.replace("#", "");
  const full = clean.length === 3 ? clean.split("").map((c) => c + c).join("") : clean.slice(0, 6);
  const value = parseInt(full, 16);
  if (!Number.isFinite(value)) return [16, 20, 25];
  return [(value >> 16) & 255, (value >> 8) & 255, value & 255];
}
const rgba = (hex: string, alpha: number) => { const [r, g, b] = hexToRgb(hex); return `rgba(${r},${g},${b},${alpha})`; };

function wrapText(ctx: CanvasRenderingContext2D, text: string, maxWidth: number) {
  const words = text.trim().split(/\s+/).filter(Boolean);
  const lines: string[] = [];
  let line = "";
  for (const word of words) {
    const next = line ? `${line} ${word}` : word;
    if (ctx.measureText(next).width > maxWidth && line) { lines.push(line); line = word; } else line = next;
  }
  if (line) lines.push(line);
  return lines;
}

export function createSceneVideo(scenes: VideoScene[], options: { beatTimes?: number[]; title?: string; vertical?: boolean } = {}): SceneVideo {
  const vertical = Boolean(options.vertical);
  const width = vertical ? 720 : 1280;
  const height = vertical ? 1280 : 720;
  const starts: number[] = [];
  let cursor = 0;
  for (const scene of scenes) { starts.push(cursor); cursor += scene.durationSeconds * 1000; }
  const durationMs = Math.max(1000, cursor);
  const beats = (options.beatTimes || []).filter((value) => Number.isFinite(value) && value >= 0).map((value) => value * 1000).sort((a, b) => a - b);

  const beatPulse = (t: number) => {
    if (!beats.length) return 0;
    let lo = 0; let hi = beats.length - 1; let found = -1;
    while (lo <= hi) { const mid = (lo + hi) >> 1; if (beats[mid] <= t) { found = mid; lo = mid + 1; } else hi = mid - 1; }
    if (found < 0) return 0;
    return Math.max(0, 1 - (t - beats[found]) / 320);
  };

  const drawScene = (ctx: CanvasRenderingContext2D, scene: VideoScene, index: number, localMs: number, alpha: number, pulse: number) => {
    const sceneMs = scene.durationSeconds * 1000;
    const p = clamp01(localMs / sceneMs);
    ctx.save();
    ctx.globalAlpha = alpha;
    // Latar gradasi dengan drift pelan.
    const drift = (p - 0.5) * 80;
    const gradient = ctx.createLinearGradient(-drift, 0, width + drift, height);
    gradient.addColorStop(0, scene.background); gradient.addColorStop(1, "#000000");
    ctx.fillStyle = scene.background; ctx.fillRect(0, 0, width, height);
    ctx.fillStyle = gradient; ctx.globalAlpha = alpha * 0.55; ctx.fillRect(0, 0, width, height); ctx.globalAlpha = alpha;
    // Lingkaran aksen bergerak, berbeda tiap scene.
    const variant = index % 4;
    const orbX = width * (variant % 2 === 0 ? 0.2 + 0.6 * p : 0.8 - 0.6 * p);
    const orbY = height * (variant < 2 ? 0.3 : 0.7);
    const orb = ctx.createRadialGradient(orbX, orbY, 0, orbX, orbY, width * 0.55);
    orb.addColorStop(0, rgba(scene.accent, 0.22 + 0.12 * pulse)); orb.addColorStop(1, rgba(scene.accent, 0));
    ctx.fillStyle = orb; ctx.fillRect(0, 0, width, height);
    // Garis diagonal/panel sesuai varian.
    ctx.strokeStyle = rgba(scene.accent, 0.12); ctx.lineWidth = 2;
    for (let i = 0; i < 6; i += 1) {
      const offset = ((i * 140 + localMs / (variant + 3) * 0.6) % (width + 300)) - 150;
      ctx.beginPath();
      if (variant === 0) { ctx.moveTo(offset, 0); ctx.lineTo(offset - 220, height); }
      else if (variant === 1) { ctx.moveTo(0, (offset / width) * height); ctx.lineTo(width, (offset / width) * height - 60); }
      else if (variant === 2) { ctx.arc(width / 2, height / 2, 80 + i * 70 + p * 40, 0, Math.PI * 2); }
      else { ctx.rect(offset * 0.5 + 40, 60 + i * 40, 180, height - 140 - i * 40); }
      ctx.stroke();
    }
    // Headline: kata demi kata naik dan muncul bertahap.
    const headSize = vertical ? 62 : 74;
    ctx.font = `900 ${headSize}px ${SANS}`; ctx.textAlign = variant % 2 === 0 ? "left" : "center"; ctx.textBaseline = "alphabetic";
    const margin = vertical ? 54 : 110;
    const lines = wrapText(ctx, scene.headline.toUpperCase(), width - margin * 2);
    const zoom = 1 + 0.06 * p + 0.025 * pulse;
    ctx.translate(width / 2, height / 2); ctx.scale(zoom, zoom); ctx.translate(-width / 2, -height / 2);
    const blockHeight = lines.length * headSize * 1.08;
    let y = height / 2 - blockHeight / 2 + headSize;
    let wordIndex = 0;
    for (const line of lines) {
      const words = line.split(" ");
      const lineWidth = ctx.measureText(line).width;
      let x = variant % 2 === 0 ? margin : (width - lineWidth) / 2;
      ctx.textAlign = "left";
      for (const word of words) {
        const reveal = easeOutCubic((localMs - wordIndex * 140 - 200) / 520);
        ctx.globalAlpha = alpha * reveal;
        ctx.fillStyle = wordIndex % 3 === 1 ? scene.accent : "#ffffff";
        ctx.shadowColor = rgba(scene.accent, 0.5); ctx.shadowBlur = 18 * pulse + 6;
        ctx.fillText(word, x, y + (1 - reveal) * 46);
        x += ctx.measureText(`${word} `).width; wordIndex += 1;
      }
      y += headSize * 1.08;
    }
    ctx.shadowBlur = 0; ctx.globalAlpha = alpha;
    // Garis aksen tumbuh.
    const lineGrow = easeOutCubic((localMs - 150) / 700);
    ctx.fillStyle = scene.accent;
    const barX = variant % 2 === 0 ? margin : width / 2 - 90 * lineGrow;
    ctx.fillRect(barX, height / 2 - blockHeight / 2 - 22, (variant % 2 === 0 ? 180 : 180) * lineGrow, 6);
    // Subline fade-in.
    const subReveal = easeOutCubic((localMs - 900) / 700);
    ctx.globalAlpha = alpha * subReveal * 0.9; ctx.fillStyle = "#e9eef2"; ctx.font = `500 ${vertical ? 26 : 30}px ${SANS}`;
    const subLines = wrapText(ctx, scene.subline, width - margin * 2);
    let subY = y + 34 + (1 - subReveal) * 20;
    for (const sub of subLines.slice(0, 3)) { ctx.textAlign = variant % 2 === 0 ? "left" : "center"; ctx.fillText(sub, variant % 2 === 0 ? margin : width / 2, subY); subY += 40; }
    ctx.restore();
  };

  const draw = (ctx: CanvasRenderingContext2D, tMs: number) => {
    const t = Math.max(0, Math.min(tMs, durationMs - 1));
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.globalAlpha = 1; ctx.fillStyle = "#000"; ctx.fillRect(0, 0, width, height);
    let current = 0;
    for (let i = 0; i < scenes.length; i += 1) if (starts[i] <= t) current = i;
    const local = t - starts[current];
    const pulse = beatPulse(t);
    drawScene(ctx, scenes[current], current, local, 1, pulse);
    const remaining = scenes[current].durationSeconds * 1000 - local;
    if (current + 1 < scenes.length && remaining < FADE_MS) {
      const mix = easeInOut(1 - remaining / FADE_MS);
      drawScene(ctx, scenes[current + 1], current + 1, 0, mix, pulse);
    }
    // Grain halus + vignette + progres.
    ctx.save();
    ctx.globalAlpha = 0.05; ctx.fillStyle = "#ffffff";
    for (let i = 0; i < 90; i += 1) ctx.fillRect(pseudoRandom(i + Math.floor(t / 60) * 7) * width, pseudoRandom(i * 3 + Math.floor(t / 60)) * height, 2, 2);
    ctx.restore();
    const vignette = ctx.createRadialGradient(width / 2, height / 2, height * 0.4, width / 2, height / 2, height * 0.95);
    vignette.addColorStop(0, "rgba(0,0,0,0)"); vignette.addColorStop(1, "rgba(0,0,0,0.55)");
    ctx.fillStyle = vignette; ctx.fillRect(0, 0, width, height);
    ctx.fillStyle = "rgba(255,255,255,0.14)"; ctx.fillRect(0, height - 5, width, 5);
    ctx.fillStyle = scenes[current].accent; ctx.fillRect(0, height - 5, width * clamp01(t / durationMs), 5);
    ctx.font = `700 14px ${SANS}`; ctx.fillStyle = "rgba(255,255,255,0.55)"; ctx.textAlign = "right"; ctx.textBaseline = "alphabetic";
    ctx.fillText(`VULKANX AGEN · ${String(current + 1).padStart(2, "0")}/${String(scenes.length).padStart(2, "0")}`, width - 24, height - 20);
  };

  return { width, height, durationMs, draw };
}
