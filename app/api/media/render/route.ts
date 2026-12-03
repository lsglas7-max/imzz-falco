import { spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdir, readFile, rm, writeFile } from "node:fs/promises";
import { existsSync } from "node:fs";
import os from "node:os";
import path from "node:path";
import { NextResponse } from "next/server";

export const runtime = "nodejs";
export const maxDuration = 300;

const FPS = 24;
const WIDTH = 1280;
const HEIGHT = 720;
const MAX_AUDIO_BYTES = 24 * 1024 * 1024;
const ALLOWED_AUDIO = new Set(["mp3", "m4a", "wav", "aac", "ogg"]);

type Scene = {
  headline: string;
  subline?: string;
  durationSeconds: number;
  background: string;
  accent: string;
  visual?: string;
};

function jsonError(message: string, status: number) {
  return NextResponse.json({ error: message }, { status });
}

function safeScene(value: unknown): Scene | null {
  if (!value || typeof value !== "object") return null;
  const source = value as Record<string, unknown>;
  const background = typeof source.background === "string" && /^#[0-9a-f]{6}$/i.test(source.background) ? source.background : "#101419";
  const accent = typeof source.accent === "string" && /^#[0-9a-f]{6}$/i.test(source.accent) ? source.accent : "#e7edf2";
  const duration = Number(source.durationSeconds);
  return {
    headline: typeof source.headline === "string" ? source.headline.replace(/[\u0000-\u001f]/g, " ").slice(0, 90) : "",
    subline: typeof source.subline === "string" ? source.subline.replace(/[\u0000-\u001f]/g, " ").slice(0, 180) : "",
    durationSeconds: Math.max(3, Math.min(7, Number.isFinite(duration) ? duration : 5)),
    background,
    accent,
    visual: typeof source.visual === "string" ? source.visual.replace(/[\u0000-\u001f]/g, " ").slice(0, 180) : ""
  };
}

function escapeFilterPath(value: string) {
  return value.replace(/\\/g, "\\\\").replace(/:/g, "\\:").replace(/'/g, "\\'").replace(/,/g, "\\,");
}

function wrapVideoText(value: string, maxCharacters: number) {
  const words = value.trim().split(/\s+/).filter(Boolean);
  const lines: string[] = [];
  let line = "";
  for (const word of words) {
    const next = line ? `${line} ${word}` : word;
    if (next.length > maxCharacters && line) {
      lines.push(line);
      line = word;
    } else {
      line = next;
    }
  }
  if (line) lines.push(line);
  return lines.join("\n");
}

function run(command: string, args: string[], timeoutMs: number) {
  return new Promise<{ code: number; stderr: string; stdout: string }>((resolve, reject) => {
    const child = spawn(command, args, { stdio: ["ignore", "pipe", "pipe"] });
    let stdout = "";
    let stderr = "";
    const timer = setTimeout(() => {
      child.kill("SIGKILL");
      reject(new Error("FFmpeg render melewati batas waktu 5 menit. Coba durasi lebih pendek atau resolusi kerja yang lebih ringan."));
    }, timeoutMs);
    child.stdout.setEncoding("utf8");
    child.stderr.setEncoding("utf8");
    child.stdout.on("data", (chunk: string) => { stdout = (stdout + chunk).slice(-100_000); });
    child.stderr.on("data", (chunk: string) => { stderr = (stderr + chunk).slice(-24_000); });
    child.once("error", (error) => { clearTimeout(timer); reject(error); });
    child.once("close", (code) => { clearTimeout(timer); resolve({ code: code ?? 1, stderr, stdout }); });
  });
}

function findFont() {
  const candidates = [
    process.env.VULKANX_FONT_FILE,
    "/system/fonts/Roboto-Regular.ttf",
    "/system/fonts/Roboto-Bold.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    "/usr/share/fonts/truetype/liberation2/LiberationSans-Regular.ttf",
    "/usr/share/fonts/TTF/DejaVuSans.ttf"
  ].filter((candidate): candidate is string => Boolean(candidate));
  return candidates.find((candidate) => existsSync(candidate)) || "";
}

export async function POST(request: Request) {
  if (process.env.VERCEL === "1") {
    return jsonError("Render MP4 lokal tidak dijalankan di Vercel Serverless. Jalankan VULKANX di Termux/Linux dengan FFmpeg terpasang, atau render Remotion ZIP di desktop/Linux.", 501);
  }

  const workDir = path.join(os.tmpdir(), `vulkanx-render-${randomUUID()}`);
  try {
    const form = await request.formData();
    let parsed: unknown;
    try { parsed = JSON.parse(String(form.get("scenes") || "")); }
    catch { return jsonError("Storyboard tidak valid. Generate storyboard lagi, lalu render ulang.", 400); }

    if (!Array.isArray(parsed) || parsed.length < 4 || parsed.length > 7) {
      return jsonError("Storyboard harus berisi 4 sampai 7 scene.", 400);
    }
    const scenes = parsed.map(safeScene);
    if (scenes.some((scene) => !scene || !scene.headline.trim())) {
      return jsonError("Ada scene yang tidak memiliki judul valid.", 400);
    }
    const validScenes = scenes as Scene[];
    const durations = validScenes.map((scene) => scene.durationSeconds);
    let beatTimes: number[] = [];
    try {
      const parsedBeatTimes = JSON.parse(String(form.get("beatTimes") || "[]")) as unknown;
      if (Array.isArray(parsedBeatTimes)) {
        beatTimes = [...new Set(parsedBeatTimes
          .map((value) => Number(value))
          .filter((value) => Number.isFinite(value) && value >= 0 && value <= 35.5))]
          .sort((left, right) => left - right)
          .slice(0, 180);
      }
    } catch {
      beatTimes = [];
    }
    const transition = 0.38;
    const baseOutputDuration = durations.reduce((total, duration) => total + duration, 0) - transition * (durations.length - 1);
    if (baseOutputDuration > 35.5) return jsonError("Durasi storyboard terlalu panjang. Batas maksimal 35 detik.", 400);
    let outputDuration = baseOutputDuration;

    const audio = form.get("audio");
    let audioPath = "";
    if (audio instanceof File && audio.size > 0) {
      const extension = path.extname(audio.name).replace(/^\./, "").toLowerCase();
      if (!ALLOWED_AUDIO.has(extension)) return jsonError("Audio harus MP3, M4A, WAV, AAC, atau OGG.", 400);
      if (audio.size > MAX_AUDIO_BYTES) return jsonError("Audio maksimal 24 MB untuk render lokal.", 413);
      await mkdir(workDir, { recursive: true });
      audioPath = path.join(workDir, `track.${extension}`);
      await writeFile(audioPath, Buffer.from(await audio.arrayBuffer()));
    } else {
      await mkdir(workDir, { recursive: true });
    }

    const ffmpegPath = process.env.FFMPEG_PATH || "ffmpeg";
    try { await run(ffmpegPath, ["-version"], 8000); }
    catch {
      return jsonError("FFmpeg belum ditemukan. Di Termux jalankan: pkg install ffmpeg -y. Setelah instalasi, mulai ulang npm run dev.", 503);
    }

    const supportedFilters = await run(ffmpegPath, ["-hide_banner", "-filters"], 8000);
    if (!supportedFilters.stdout.includes("drawtext") || !supportedFilters.stdout.includes("xfade")) {
      return jsonError("FFmpeg pada perangkat ini belum memiliki filter drawtext/xfade yang dibutuhkan. Pasang build FFmpeg Termux yang mendukung libfreetype dan xfade, lalu coba lagi.", 503);
    }

    const font = findFont();
    const inputArgs: string[] = ["-hide_banner", "-loglevel", "error", "-y"];
    for (const scene of validScenes) {
      const duration = scene.durationSeconds;
      const color = `0x${scene.background.slice(1)}`;
      inputArgs.push("-f", "lavfi", "-t", String(duration), "-i", `color=c=${color}:s=${WIDTH}x${HEIGHT}:r=${FPS}:d=${duration}`);
    }
    if (audioPath) inputArgs.push("-i", audioPath);

    const filters: string[] = [];
    const fontPart = font ? `fontfile='${escapeFilterPath(font)}':` : "";
    for (let index = 0; index < validScenes.length; index += 1) {
      const scene = validScenes[index];
      const titlePath = path.join(workDir, `title-${index}.txt`);
      const sublinePath = path.join(workDir, `subline-${index}.txt`);
      const visualPath = path.join(workDir, `visual-${index}.txt`);
      await writeFile(titlePath, wrapVideoText(scene.headline, 25), "utf8");
      await writeFile(sublinePath, wrapVideoText(scene.subline || "", 52), "utf8");
      await writeFile(visualPath, wrapVideoText(scene.visual || "VULKANX / IMZYY PROJECTED", 66), "utf8");
      const titleFile = escapeFilterPath(titlePath);
      const sublineFile = escapeFilterPath(sublinePath);
      const visualFile = escapeFilterPath(visualPath);
      const accent = scene.accent.slice(1);
      const titleSize = scene.headline.length > 34 ? 48 : scene.headline.length > 20 ? 56 : 66;
      const plate = `drawbox=x='iw*0.075':y='ih*0.205':w='iw*0.85':h='ih*0.60':color=white@0.018:t=fill`;
      const accentRail = `drawbox=x='iw*0.075':y='ih*0.205':w=2:h='ih*0.60':color=0x${accent}@0.82:t=fill`;
      const bar = `drawbox=x='(iw-104)/2':y='ih*0.285':w=104:h=4:color=0x${accent}:t=fill`;
      const title = `drawtext=${fontPart}textfile='${titleFile}':fontcolor=white:fontsize=${titleSize}:x='(w-text_w)/2+42*(1-min(t/0.55\\,1))':y='h*0.35+18*(1-min(t/0.55\\,1))':alpha='min(t/0.35\\,1)':shadowcolor=black@0.35:shadowx=2:shadowy=3:line_spacing=8`;
      const subline = `drawtext=${fontPart}textfile='${sublineFile}':fontcolor=0xCFD5DB:fontsize=23:x='(w-text_w)/2':y='h*0.60':alpha='min(t/0.55\\,1)':shadowcolor=black@0.35:shadowx=1:shadowy=2:line_spacing=5`;
      const visual = `drawtext=${fontPart}textfile='${visualFile}':fontcolor=0x9DA8B1:fontsize=15:x='w*0.11':y='h*0.735':alpha='min(t/0.8\\,1)'`;
      const brand = `drawtext=${fontPart}text='VULKANX  /  IMZYY PROJECTED':fontcolor=0xAAB2BA:fontsize=16:x='w*0.08':y='h*0.105':alpha=0.78`;
      const sceneNo = `drawtext=${fontPart}text='${String(index + 1).padStart(2, "0")}  /  ${String(validScenes.length).padStart(2, "0")}':fontcolor=0xAAB2BA:fontsize=15:x='w*0.82':y='h*0.105':alpha=0.72`;
      const progressLine = `drawbox=x='iw*0.08+(iw*0.84)*t/${scene.durationSeconds}':y='ih*0.835':w=5:h=2:color=0x${accent}:t=fill`;
      filters.push(`[${index}:v]${plate},${accentRail},${bar},${title},${subline},${visual},${brand},${sceneNo},${progressLine},fps=${FPS},format=yuv420p,setsar=1,settb=AVTB[v${index}]`);
    }

    let currentVideo = "v0";
    let currentTimelineDuration = durations[0];
    let previousOffset = -1;
    let beatSyncedTransitions = 0;
    for (let index = 1; index < validScenes.length; index += 1) {
      const nextLabel = index === validScenes.length - 1 ? "vout" : `vx${index}`;
      const idealOffset = currentTimelineDuration - transition;
      const minimumOffset = previousOffset < 0 ? 0 : previousOffset + transition + 0.08;
      // Align the visual midpoint of each crossfade to a beat, not its start.
      const beatAlignedOffsets = beatTimes
        .map((time) => time - transition / 2)
        .filter((time) => time >= minimumOffset && Math.abs(time - idealOffset) <= 0.42);
      const snappedOffset = beatAlignedOffsets.length
        ? beatAlignedOffsets.reduce((best, time) => Math.abs(time - idealOffset) < Math.abs(best - idealOffset) ? time : best, beatAlignedOffsets[0])
        : idealOffset;
      const offset = Math.max(minimumOffset, snappedOffset);
      if (beatAlignedOffsets.length) beatSyncedTransitions += 1;
      filters.push(`[${currentVideo}][v${index}]xfade=transition=fade:duration=${transition}:offset=${offset.toFixed(3)}[${nextLabel}]`);
      currentVideo = nextLabel;
      previousOffset = offset;
      currentTimelineDuration = offset + durations[index];
    }
    outputDuration = currentTimelineDuration;
    if (outputDuration > 35.5) return jsonError("Beat grid membuat durasi akhir melewati batas 35 detik. Coba analisis ulang atau gunakan tempo tanpa sinkronisasi beat.", 400);

    if (audioPath) {
      const audioInputIndex = validScenes.length;
      const fadeStart = Math.max(0, outputDuration - 1.2);
      filters.push(`[${audioInputIndex}:a]aresample=48000,apad,atrim=duration=${outputDuration.toFixed(3)},volume=0.92,afade=t=out:st=${fadeStart.toFixed(3)}:d=${Math.min(1.2, outputDuration).toFixed(3)}[aout]`);
    }

    const outputPath = path.join(workDir, "vulkanx-output.mp4");
    inputArgs.push("-filter_complex", filters.join(";"), "-map", "[vout]");
    if (audioPath) inputArgs.push("-map", "[aout]", "-c:a", "aac", "-b:a", "160k");
    const encoderList = await run(ffmpegPath, ["-hide_banner", "-encoders"], 8000).catch(() => ({ code: 1, stdout: "", stderr: "" }));
    if (encoderList.stdout.includes("libx264")) {
      inputArgs.push("-c:v", "libx264", "-preset", "ultrafast", "-crf", "24");
    } else {
      inputArgs.push("-c:v", "mpeg4", "-q:v", "4");
    }
    inputArgs.push("-pix_fmt", "yuv420p", "-r", String(FPS), "-threads", "2", "-movflags", "+faststart", "-t", outputDuration.toFixed(3), outputPath);

    const rendered = await run(ffmpegPath, inputArgs, 300_000);
    if (rendered.code !== 0 || !existsSync(outputPath)) {
      const detail = rendered.stderr.trim().split("\n").slice(-5).join(" ").slice(0, 700);
      return jsonError(`FFmpeg gagal menyelesaikan video. ${detail || "Periksa dukungan encoder pada instalasi FFmpeg."}`, 500);
    }

    const bytes = await readFile(outputPath);
    return new NextResponse(new Uint8Array(bytes), {
      status: 200,
      headers: {
        "Content-Type": "video/mp4",
        "Content-Length": String(bytes.length),
        "Content-Disposition": 'attachment; filename="vulkanx-imzyy-video.mp4"',
        "Cache-Control": "no-store",
        "X-Vulkanx-Beat-Synced": String(beatSyncedTransitions),
      }
    });
  } catch (error) {
    const message = error instanceof Error ? error.message : "Proses render gagal.";
    if (message.includes("ENOENT")) {
      return jsonError("FFmpeg belum terpasang atau tidak ada di PATH. Di Termux jalankan: pkg install ffmpeg -y.", 503);
    }
    return jsonError(message.slice(0, 900), 500);
  } finally {
    await rm(workDir, { recursive: true, force: true }).catch(() => undefined);
  }
}
