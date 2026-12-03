import { clamp01, easeInOut, easeOutBack, easeOutCubic, pseudoRandom, roundedRectPath } from "./recorder";

export type CinemaTheme = "neon" | "matrix" | "clean";

export type CinemaOptions = {
  code: string;
  fileName: string;
  theme: CinemaTheme;
  vertical: boolean;
  caption: string;
  bpm?: number | null;
};

type TokenKind = "plain" | "keyword" | "string" | "number" | "comment" | "func" | "punct";
type Token = { text: string; kind: TokenKind; start: number };
type Line = { text: string; tokens: Token[]; offset: number };

const KEYWORDS = new Set([
  "const", "let", "var", "function", "return", "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "new", "class", "extends", "import", "from", "export", "default", "async", "await", "try", "catch", "finally", "throw", "typeof", "instanceof", "interface", "type", "enum", "public", "private", "protected", "static", "void", "int", "long", "float", "double", "boolean", "string", "bool", "char", "def", "lambda", "pass", "None", "True", "False", "null", "undefined", "true", "false", "this", "self", "super", "fun", "val", "override", "package", "namespace", "using", "struct", "impl", "fn", "pub", "mut", "use", "in", "of", "as", "is", "not", "and", "or", "with", "yield", "echo", "print"
]);

const THEMES: Record<CinemaTheme, { bgA: string; bgB: string; glow: string; window: string; bar: string; text: string; dim: string; keyword: string; string: string; number: string; comment: string; func: string; punct: string; cursor: string; accent: string }> = {
  neon: { bgA: "#07070f", bgB: "#15082b", glow: "#7c5cff", window: "#0d0f1a", bar: "#141830", text: "#e6e8ff", dim: "#5b6190", keyword: "#ff6ac1", string: "#7dffb3", number: "#ffcb6b", comment: "#5c6490", func: "#7cc4ff", punct: "#9aa3d6", cursor: "#ffffff", accent: "#ff3d81" },
  matrix: { bgA: "#010a04", bgB: "#03180a", glow: "#19ff6a", window: "#030f07", bar: "#06200f", text: "#c9ffd9", dim: "#3b7a52", keyword: "#4dff9a", string: "#e8ff6b", number: "#7dffe0", comment: "#3b7a52", func: "#a5ffd0", punct: "#6bd68f", cursor: "#eaffef", accent: "#19ff6a" },
  clean: { bgA: "#0a0b0d", bgB: "#1b1e24", glow: "#e9eef2", window: "#111317", bar: "#1a1d23", text: "#f1f4f6", dim: "#6c747d", keyword: "#ffffff", string: "#c9d2d9", number: "#e0e6ea", comment: "#68707a", func: "#d9e0e6", punct: "#8e979f", cursor: "#ffffff", accent: "#ffffff" }
};

export const MONO_FONT = `ui-monospace, "SF Mono", "JetBrains Mono", Menlo, Consolas, "Liberation Mono", monospace`;
const SANS_FONT = `system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`;

const MAX_CHARS = 3200;
const MAX_LINES = 110;
const INTRO_MS = 1400;
const OUTRO_MS = 2600;

function wrapCode(code: string, columns: number) {
  const out: string[] = [];
  const clean = code.replace(/\r\n?/g, "\n").replace(/\t/g, "  ").replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, "");
  for (const raw of clean.split("\n")) {
    const line = raw.replace(/\s+$/, "");
    if (line.length <= columns) { out.push(line); continue; }
    const indent = (line.match(/^\s*/)?.[0] || "").slice(0, 12);
    let rest = line;
    let first = true;
    while (rest.length > columns) {
      let cut = rest.lastIndexOf(" ", columns);
      if (cut < columns * 0.5) cut = columns;
      out.push(first ? rest.slice(0, cut) : indent + "  " + rest.slice(0, cut).trimStart());
      rest = rest.slice(cut).trimStart();
      first = false;
    }
    out.push((first ? "" : indent + "  ") + rest);
  }
  return out;
}

function tokenizeLine(text: string, state: { block: boolean }): Token[] {
  const tokens: Token[] = [];
  let index = 0;
  const push = (value: string, kind: TokenKind, start: number) => { if (value) tokens.push({ text: value, kind, start }); };
  while (index < text.length) {
    if (state.block) {
      const end = text.indexOf("*/", index);
      if (end === -1) { push(text.slice(index), "comment", index); index = text.length; }
      else { push(text.slice(index, end + 2), "comment", index); index = end + 2; state.block = false; }
      continue;
    }
    const rest = text.slice(index);
    let match: RegExpMatchArray | null;
    if (rest.startsWith("//") || (rest.startsWith("#") && !/^#[0-9a-f]{3,8}\b/i.test(rest)) || rest.startsWith("--")) { push(rest, "comment", index); index = text.length; continue; }
    if (rest.startsWith("/*")) { state.block = true; continue; }
    if ((match = rest.match(/^(["'`])(?:\\.|(?!\1).)*\1?/))) { push(match[0], "string", index); index += match[0].length; continue; }
    if ((match = rest.match(/^\d[\d_.]*(?:[eE][+-]?\d+)?[a-zA-Z]*/))) { push(match[0], "number", index); index += match[0].length; continue; }
    if ((match = rest.match(/^[A-Za-z_$][\w$]*/))) {
      const word = match[0];
      const after = rest.slice(word.length).trimStart();
      push(word, KEYWORDS.has(word) ? "keyword" : after.startsWith("(") ? "func" : "plain", index);
      index += word.length; continue;
    }
    if ((match = rest.match(/^\s+/))) { push(match[0], "plain", index); index += match[0].length; continue; }
    push(rest[0], "punct", index); index += 1;
  }
  return tokens;
}

function buildLines(code: string, columns: number): Line[] {
  const trimmed = code.length > MAX_CHARS ? code.slice(0, MAX_CHARS) : code;
  let wrapped = wrapCode(trimmed, columns);
  if (wrapped.length > MAX_LINES || code.length > MAX_CHARS) {
    wrapped = wrapped.slice(0, MAX_LINES);
    wrapped.push("// ... dipotong untuk video, source lengkap ada di ZIP");
  }
  const state = { block: false };
  let offset = 0;
  return wrapped.map((text) => {
    const line: Line = { text, tokens: tokenizeLine(text, state), offset };
    offset += text.length + 1;
    return line;
  });
}

function cumulativeTimes(lines: Line[]) {
  const total = lines.reduce((sum, line) => sum + line.text.length + 1, 0);
  const weights = new Float32Array(total + 1);
  let index = 0;
  let running = 0;
  for (const line of lines) {
    for (let col = 0; col < line.text.length; col += 1) {
      const ch = line.text[col];
      let weight = 0.55 + pseudoRandom(index * 3.7) * 0.9;
      if (ch === " ") weight *= 0.45;
      if (ch === "{" || ch === ";" || ch === "(" || ch === ",") weight *= 1.8;
      running += weight; weights[index] = running; index += 1;
    }
    running += 7 + pseudoRandom(index) * 4; weights[index] = running; index += 1;
  }
  return { cumulative: weights, total, totalWeight: running || 1 };
}

function findTypedCount(cumulative: Float32Array, total: number, weight: number) {
  let lo = 0; let hi = total;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (cumulative[mid] <= weight) lo = mid + 1; else hi = mid;
  }
  return lo;
}

export type CodeCinema = {
  width: number;
  height: number;
  durationMs: number;
  draw: (ctx: CanvasRenderingContext2D, tMs: number) => void;
};

export function createCodeCinema(options: CinemaOptions): CodeCinema {
  const theme = THEMES[options.theme];
  const vertical = options.vertical;
  const width = vertical ? 720 : 1280;
  const height = vertical ? 1280 : 720;
  const columns = vertical ? 38 : 76;
  const fontSize = vertical ? 25 : 24;
  const charWidth = fontSize * 0.602;
  const lineHeight = Math.round(fontSize * 1.62);
  const gutter = charWidth * 4;
  const windowX = vertical ? 28 : 150;
  const windowY = vertical ? 250 : 120;
  const windowW = width - windowX * 2;
  const padX = 22 + gutter;
  const padTop = 78;
  const lines = buildLines(options.code || "// belum ada kode", columns);
  const times = cumulativeTimes(lines);
  const typingMs = Math.min(42_000, Math.max(9_000, times.total * 24));
  const durationMs = INTRO_MS + typingMs + OUTRO_MS;
  const windowH = vertical ? 740 : 470;
  const bpm = options.bpm && options.bpm > 40 && options.bpm < 220 ? options.bpm : 0;
  const beatMs = bpm ? 60_000 / bpm : 0;

  const cam = { x: windowX + windowW / 2, y: windowY + windowH / 2, zoom: 1, last: 0, shake: 0, lastLine: 0, pulseAt: -9999 };
  const caption = (options.caption || "AI lagi ngoding live").slice(0, 60);
  const particles = Array.from({ length: 18 }, (_, i) => ({ x: pseudoRandom(i + 1) * width, speed: 30 + pseudoRandom(i + 40) * 70, phase: pseudoRandom(i + 90) * 10, size: 14 + pseudoRandom(i + 20) * 18, glyph: ["⚡", "{ }", "</>", "✦", "01", "λ"][i % 6] }));

  const drawBackground = (ctx: CanvasRenderingContext2D, t: number, beat: number) => {
    const gradient = ctx.createLinearGradient(0, 0, width * 0.4, height);
    gradient.addColorStop(0, theme.bgA); gradient.addColorStop(1, theme.bgB);
    ctx.fillStyle = gradient; ctx.fillRect(0, 0, width, height);
    const orbX = width * (0.5 + 0.35 * Math.sin(t / 2600));
    const orbY = height * (0.3 + 0.12 * Math.cos(t / 3100));
    const orb = ctx.createRadialGradient(orbX, orbY, 10, orbX, orbY, width * 0.8);
    orb.addColorStop(0, `${theme.glow}${beat > 0.5 ? "55" : "33"}`); orb.addColorStop(1, `${theme.glow}00`);
    ctx.fillStyle = orb; ctx.fillRect(0, 0, width, height);
    ctx.strokeStyle = `${theme.glow}18`; ctx.lineWidth = 1;
    const step = 48; const shift = (t / 40) % step;
    ctx.beginPath();
    for (let x = -step + shift; x < width; x += step) { ctx.moveTo(x, 0); ctx.lineTo(x, height); }
    for (let y = -step + shift; y < height; y += step) { ctx.moveTo(0, y); ctx.lineTo(width, y); }
    ctx.stroke();
    ctx.textAlign = "center"; ctx.textBaseline = "middle";
    for (const p of particles) {
      const y = height - ((t / 1000 * p.speed + p.phase * 120) % (height + 80)) + 40;
      ctx.globalAlpha = 0.16; ctx.fillStyle = theme.glow; ctx.font = `${p.size}px ${MONO_FONT}`;
      ctx.fillText(p.glyph, p.x + Math.sin(t / 900 + p.phase) * 14, y);
    }
    ctx.globalAlpha = 1;
  };

  const drawCode = (ctx: CanvasRenderingContext2D, typedCount: number, t: number, cursorLine: number, cursorCol: number, blink: boolean) => {
    roundedRectPath(ctx, windowX, windowY, windowW, windowH, 18);
    ctx.fillStyle = theme.window; ctx.shadowColor = theme.glow; ctx.shadowBlur = 38; ctx.fill(); ctx.shadowBlur = 0;
    ctx.strokeStyle = `${theme.glow}66`; ctx.lineWidth = 1.5; ctx.stroke();
    ctx.save();
    roundedRectPath(ctx, windowX, windowY, windowW, windowH, 18); ctx.clip();
    ctx.fillStyle = theme.bar; ctx.fillRect(windowX, windowY, windowW, 48);
    ["#ff5f57", "#febc2e", "#28c840"].forEach((color, i) => { ctx.beginPath(); ctx.arc(windowX + 26 + i * 22, windowY + 24, 6.5, 0, Math.PI * 2); ctx.fillStyle = color; ctx.fill(); });
    ctx.fillStyle = theme.dim; ctx.font = `600 15px ${SANS_FONT}`; ctx.textAlign = "center"; ctx.textBaseline = "middle";
    ctx.fillText(options.fileName.slice(-44), windowX + windowW / 2 + 20, windowY + 25);

    ctx.font = `${fontSize}px ${MONO_FONT}`; ctx.textAlign = "left"; ctx.textBaseline = "alphabetic";
    const top = windowY + padTop;
    const viewTop = cam.y - height / (2 * cam.zoom) - lineHeight;
    const viewBottom = cam.y + height / (2 * cam.zoom) + lineHeight;
    for (let li = 0; li < lines.length; li += 1) {
      const line = lines[li];
      if (line.offset > typedCount + 1) break;
      const baseY = top + li * lineHeight;
      if (baseY < viewTop || baseY > viewBottom) continue;
      if (li === cursorLine) { ctx.fillStyle = `${theme.glow}22`; ctx.fillRect(windowX, baseY - lineHeight * 0.78, windowW, lineHeight); }
      ctx.fillStyle = li === cursorLine ? theme.text : theme.dim;
      ctx.textAlign = "right"; ctx.fillText(String(li + 1), windowX + padX - 16, baseY);
      ctx.textAlign = "left";
      const visible = Math.min(line.text.length, typedCount - line.offset);
      for (const token of line.tokens) {
        if (token.start >= visible) break;
        const piece = token.text.slice(0, visible - token.start);
        ctx.fillStyle = theme[token.kind === "plain" ? "text" : token.kind];
        ctx.fillText(piece, windowX + padX + token.start * charWidth, baseY);
      }
    }
    if (blink) {
      const cx = windowX + padX + cursorCol * charWidth;
      const cy = top + cursorLine * lineHeight;
      ctx.fillStyle = theme.cursor; ctx.shadowColor = theme.cursor; ctx.shadowBlur = 14;
      ctx.fillRect(cx + 1, cy - lineHeight * 0.74, 3, lineHeight * 0.9); ctx.shadowBlur = 0;
      // Lencana AI yang menempel di kursor.
      const label = "VULKANX";
      ctx.font = `700 ${Math.round(fontSize * 0.5)}px ${SANS_FONT}`;
      const lw = ctx.measureText(label).width + 18;
      const bob = Math.sin(t / 220) * 2;
      roundedRectPath(ctx, cx + 10, cy - lineHeight * 1.5 + bob, lw, 22, 11);
      ctx.fillStyle = theme.accent; ctx.fill();
      ctx.fillStyle = options.theme === "clean" ? "#0a0b0d" : "#ffffff"; ctx.textAlign = "center"; ctx.textBaseline = "middle";
      ctx.fillText(label, cx + 10 + lw / 2, cy - lineHeight * 1.5 + 11 + bob);
    }
    ctx.restore();
  };

  const drawOverlay = (ctx: CanvasRenderingContext2D, t: number, progress: number, typedLines: number, done: number) => {
    ctx.textBaseline = "middle"; ctx.textAlign = "center";
    // Caption atas ala TikTok.
    const capY = vertical ? 92 : 56;
    ctx.font = `800 ${vertical ? 40 : 30}px ${SANS_FONT}`;
    const dots = ".".repeat(1 + (Math.floor(t / 350) % 3));
    const text = done > 0.5 ? "SELESAI NGODING ✅" : `${caption}${dots}`;
    const capW = Math.min(width - 40, ctx.measureText(text).width + 44);
    const pop = easeOutBack(clamp01(t / 600));
    ctx.save(); ctx.translate(width / 2, capY); ctx.scale(pop, pop);
    roundedRectPath(ctx, -capW / 2, -34, capW, 68, 18); ctx.fillStyle = "#000000cc"; ctx.fill();
    ctx.lineWidth = 3; ctx.strokeStyle = theme.accent; ctx.stroke();
    ctx.fillStyle = "#ffffff"; ctx.fillText(text, 0, 2);
    ctx.restore();
    // REC + counter baris.
    const recOn = Math.floor(t / 500) % 2 === 0;
    ctx.textAlign = "left"; ctx.font = `700 ${vertical ? 20 : 17}px ${SANS_FONT}`;
    const hudY = vertical ? 168 : 100;
    ctx.fillStyle = recOn && done < 0.5 ? "#ff3b3b" : "#ff3b3b55"; ctx.beginPath(); ctx.arc(34, hudY, 7, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = "#ffffffcc"; ctx.fillText(done > 0.5 ? "DONE" : "REC", 50, hudY);
    ctx.textAlign = "right"; ctx.fillText(`${typedLines} / ${lines.length} baris`, width - 34, hudY);
    // Watermark + progress bar bawah.
    ctx.textAlign = "center"; ctx.font = `800 ${vertical ? 26 : 20}px ${SANS_FONT}`;
    ctx.fillStyle = "#ffffffdd"; ctx.fillText("VULKANX AGEN", width / 2, height - (vertical ? 120 : 62));
    ctx.font = `600 ${vertical ? 17 : 14}px ${SANS_FONT}`; ctx.fillStyle = "#ffffff77";
    ctx.fillText("by IMZYY · #coding #ai #devlife", width / 2, height - (vertical ? 86 : 38));
    ctx.fillStyle = "#ffffff22"; ctx.fillRect(0, height - 8, width, 8);
    ctx.fillStyle = theme.accent; ctx.fillRect(0, height - 8, width * progress, 8);
  };

  const drawIntro = (ctx: CanvasRenderingContext2D, t: number) => {
    const p = clamp01(t / INTRO_MS);
    ctx.save(); ctx.globalAlpha = 1 - easeInOut(clamp01((p - 0.7) / 0.3));
    ctx.fillStyle = "#000000"; ctx.fillRect(0, 0, width, height);
    ctx.globalAlpha = (1 - easeInOut(clamp01((p - 0.7) / 0.3))) * easeOutCubic(p * 2);
    const scale = 0.8 + 0.35 * easeOutCubic(p);
    ctx.translate(width / 2, height / 2); ctx.scale(scale, scale);
    ctx.textAlign = "center"; ctx.textBaseline = "middle";
    ctx.fillStyle = theme.accent; ctx.font = `900 ${vertical ? 64 : 60}px ${SANS_FONT}`; ctx.shadowColor = theme.accent; ctx.shadowBlur = 30;
    ctx.fillText("CODE CINEMA", 0, -10); ctx.shadowBlur = 0;
    ctx.fillStyle = "#ffffffcc"; ctx.font = `600 ${vertical ? 22 : 20}px ${SANS_FONT}`; ctx.fillText("watch the AI build it live", 0, 44);
    ctx.restore();
  };

  const drawOutro = (ctx: CanvasRenderingContext2D, t: number) => {
    const p = clamp01((t - (INTRO_MS + typingMs)) / OUTRO_MS);
    if (p <= 0) return;
    ctx.save(); ctx.globalAlpha = easeOutCubic(p * 1.6) * 0.82;
    ctx.fillStyle = "#000"; ctx.fillRect(0, 0, width, height);
    ctx.globalAlpha = easeOutCubic(clamp01(p * 2 - 0.2));
    const s = easeOutBack(clamp01(p * 1.8));
    ctx.translate(width / 2, height / 2); ctx.scale(s, s);
    ctx.textAlign = "center"; ctx.textBaseline = "middle";
    ctx.fillStyle = "#fff"; ctx.font = `900 ${vertical ? 58 : 54}px ${SANS_FONT}`; ctx.fillText("SOURCE SIAP ✅", 0, -30);
    ctx.fillStyle = theme.accent; ctx.font = `800 ${vertical ? 30 : 26}px ${SANS_FONT}`; ctx.fillText("VULKANX AGEN · by IMZYY", 0, 34);
    ctx.fillStyle = "#ffffff99"; ctx.font = `600 ${vertical ? 20 : 18}px ${SANS_FONT}`; ctx.fillText("follow buat lihat AI ngoding lagi", 0, 82);
    ctx.restore();
  };

  const draw = (ctx: CanvasRenderingContext2D, tMs: number) => {
    const t = Math.max(0, Math.min(tMs, durationMs));
    if (t < cam.last) { cam.x = windowX + windowW / 2; cam.y = windowY + windowH / 2; cam.zoom = 1; cam.shake = 0; cam.lastLine = 0; cam.pulseAt = -9999; }
    const dt = Math.min(0.1, (t - cam.last) / 1000);
    cam.last = t;

    const typingT = clamp01((t - INTRO_MS) / typingMs);
    const typedCount = t < INTRO_MS ? 0 : findTypedCount(times.cumulative, times.total, typingT * times.totalWeight);
    let cursorLine = 0;
    for (let i = 0; i < lines.length; i += 1) { if (lines[i].offset <= typedCount) cursorLine = i; else break; }
    const cursorCol = Math.min(lines[cursorLine].text.length, Math.max(0, typedCount - lines[cursorLine].offset));
    const done = typingT >= 1 ? 1 : 0;

    if (cursorLine !== cam.lastLine) { cam.lastLine = cursorLine; cam.pulseAt = t; cam.shake = 1; }
    const sincePulse = (t - cam.pulseAt) / 1000;
    const beat = beatMs ? Math.max(0, 1 - ((t % beatMs) / beatMs) * 3) : 0;
    const linePulse = Math.max(0, 1 - sincePulse * 4);

    const baseZoom = vertical ? 1.75 : 1.35;
    const zoomTarget = (done ? 1 : baseZoom) + 0.12 * linePulse + 0.06 * beat;
    const worldCx = windowX + padX + cursorCol * charWidth;
    const worldCy = windowY + padTop + cursorLine * lineHeight - lineHeight * 0.3;
    const halfW = width / (2 * zoomTarget);
    const halfH = height / (2 * zoomTarget);
    const minX = windowX + halfW - 10; const maxX = Math.max(minX, windowX + windowW - halfW + 10);
    const targetX = done ? windowX + windowW / 2 : Math.min(maxX, Math.max(minX, worldCx + (vertical ? 60 : 160)));
    const targetY = done ? windowY + windowH / 2 : Math.max(windowY + halfH * 0.6, worldCy);
    const follow = 1 - Math.exp(-dt * 5.5);
    cam.x += (targetX - cam.x) * follow;
    cam.y += (targetY - cam.y) * follow;
    cam.zoom += (zoomTarget - cam.zoom) * (1 - Math.exp(-dt * 7));
    cam.shake = Math.max(0, cam.shake - dt * 5);

    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, width, height);
    drawBackground(ctx, t, beat);

    ctx.save();
    const shakeX = (pseudoRandom(t / 40) - 0.5) * 7 * cam.shake;
    const shakeY = (pseudoRandom(t / 33 + 9) - 0.5) * 7 * cam.shake;
    ctx.translate(width / 2 + shakeX, height * (vertical ? 0.46 : 0.5) + shakeY);
    ctx.scale(cam.zoom, cam.zoom);
    ctx.translate(-cam.x, -cam.y);
    const blink = done ? false : (Math.floor(t / 420) % 2 === 0 || sincePulse < 0.25 || t < INTRO_MS + 400 ? true : false);
    drawCode(ctx, typedCount, t, cursorLine, cursorCol, blink || typingT < 1);
    ctx.restore();

    // Vignette.
    const vignette = ctx.createRadialGradient(width / 2, height / 2, height * 0.35, width / 2, height / 2, height * 0.85);
    vignette.addColorStop(0, "#00000000"); vignette.addColorStop(1, "#000000aa");
    ctx.fillStyle = vignette; ctx.fillRect(0, 0, width, height);
    // Scanlines tipis.
    ctx.fillStyle = "#00000014";
    for (let y = 0; y < height; y += 4) ctx.fillRect(0, y, width, 1);

    drawOverlay(ctx, t, clamp01(t / durationMs), Math.min(lines.length, cursorLine + (typedCount > 0 ? 1 : 0)), done);
    if (t < INTRO_MS) drawIntro(ctx, t);
    drawOutro(ctx, t);
  };

  return { width, height, durationMs, draw };
}
