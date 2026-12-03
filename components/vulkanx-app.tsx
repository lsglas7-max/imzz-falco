"use client";

import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import { AnimatePresence, motion } from "framer-motion";
import JSZip from "jszip";
import {
  Activity, ArrowDown, ArrowRight, ArrowUpRight, Bot, BrainCircuit, BriefcaseBusiness, Check,
  CheckCircle2, ChevronDown, ChevronRight, CircleHelp, Clock3, Code2, Command, Cpu, Database,
  Download, FileArchive, FileCode2, FileImage, FileJson, FileText, Fingerprint, FolderCode,
  Gauge, Github, Globe2, HardDrive, History, ImagePlus, Layers3, LockKeyhole, LogOut, Menu,
  MessageSquare, MonitorCog, MoreHorizontal, Network, PanelLeftClose, Paperclip,
  Plus, RefreshCw, Search, Send, Settings2, ShieldCheck, Sparkles, TerminalSquare, Trash2,
  Upload, UserRound, WandSparkles, X, Zap, Clapperboard, Music2, Volume2, VolumeX,
  Copy, FileDown, ExternalLink, Link2
} from "lucide-react";
import { readLocal, writeLocal } from "@/lib/storage";
import { DEFAULT_SKILLS, type Skill } from "@/lib/skills";
import { buildStickerPackManifest, validateStickerPackAssets, buildWaStickersMeta } from "@/lib/sticker-pack";
import { CodeCinemaButton, CodeCinemaModal } from "@/components/code-cinema";
import { createSceneVideo } from "@/lib/scene-video";
import { decodeAudioFile, isRecordingSupported, recordCanvas } from "@/lib/recorder";

type View = "home" | "chat" | "search" | "image" | "project" | "coding" | "media" | "skills" | "memory" | "admin";
type ModelId = "vulkanx" | "vulkano" | "terracortex" | "triple";
type ChatMessage = { id: string; role: "user" | "assistant"; content: string; model?: string; attachments?: string[]; createdAt: number };
type Attachment = { name: string; kind: "text" | "image" | "zip" | "pdf" | "docx"; content: string; preview?: string };
type ProjectFile = { path: string; content: string };
type SearchResult = {
  title: string; source: string; url: string; description: string;
  content: string; publishedAt: string; domainCreatedAt: string; fetchedAt: string;
  dateNote: string; domainDateNote: string;
};
type SearchHit = { title: string; source: string; url: string; snippet: string };
type StickerPackItem = { id: string; fileName: string; blob: Blob; animated: boolean; size: number };
type MediaScene = { headline: string; subline: string; durationSeconds: number; background: string; accent: string; visual: string };
type BeatAnalysis = { durationSeconds: number; bpm: number | null; confidence: "high" | "medium" | "low"; beatTimes: number[] };
type MediaMode = "video" | "sticker";
type MemoryEntry = { id: string; title: string; content: string; type: "General" | "Project" | "Preference"; createdAt: number };
type LogEntry = { id: string; type: "info" | "error" | "success"; message: string; createdAt: number };

const models: { id: ModelId; name: string; detail: string; icon: typeof BrainCircuit }[] = [
  { id: "vulkanx", name: "Vulkanx Agen 1.1", detail: "General intelligence · GPT route", icon: BrainCircuit },
  { id: "vulkano", name: "Vulkano Agen 1.1", detail: "Critical reasoning · Claude route", icon: Cpu },
  { id: "terracortex", name: "Vulkan Terracortex", detail: "Systems review · same Claude route", icon: Network },
  { id: "triple", name: "Vulkan Triple Brainer", detail: "Multi-pass review + synthesis", icon: Layers3 }
];

const mainNavigation: { id: View; label: string; icon: typeof MessageSquare; group: string }[] = [
  { id: "home", label: "Overview", icon: Gauge, group: "Workspace" },
  { id: "coding", label: "Coding Workspace", icon: Code2, group: "Workspace" },
  { id: "chat", label: "AI Workspace", icon: MessageSquare, group: "Workspace" },
  { id: "project", label: "Deep Project Scan", icon: FolderCode, group: "Engineering" },
  { id: "search", label: "Web Intelligence", icon: Globe2, group: "Tools" },
  { id: "image", label: "Image Studio", icon: ImagePlus, group: "Tools" },
  { id: "media", label: "Media Lab", icon: Clapperboard, group: "Tools" },
  { id: "skills", label: "Source Skills", icon: Layers3, group: "Intelligence" },
  { id: "memory", label: "Memory Center", icon: Database, group: "Intelligence" },
  { id: "admin", label: "Admin Control", icon: ShieldCheck, group: "System" }
];

const adminSections = [
  "Overview", "AI Models", "Model Health", "API Manager", "Triple Brainer", "Manual Web Research", "Image Studio",
  "Plugin Manager", "Skills Builder", "Skills Marketplace", "Memory Control", "User Management",
  "Access Control", "Authentication", "Session Manager", "Chat Management", "Project Manager",
  "File Manager", "Usage Analytics", "Performance Monitor", "Error Logs", "API Logs", "System Health",
  "Website Settings", "Appearance", "Maintenance Mode", "Backup Center", "Security Center", "Admin Activity", "About Vulkanx"
];

const adminDescriptions: Record<string, string> = {
  "Overview": "Ringkasan runtime, integrasi, dan status konfigurasi aplikasi.",
  "AI Models": "Pemetaan model yang diaktifkan melalui server-side gateway.",
  "Model Health": "Uji respons model secara langsung sebelum digunakan.",
  "API Manager": "Pengelolaan gateway dilakukan melalui route server. Secret upstream tidak dikirim ke browser.",
  "Triple Brainer": "Tiga pass analisis dengan sintesis final; dua label model berbagi satu endpoint sesuai konfigurasi.",
  "Manual Web Research": "Cari website dengan kata kunci melalui HTML DuckDuckGo/Bing, atau tempel URL untuk membaca isi dan metadata di dalam workspace.",
  "Image Studio": "Buka generator gambar dan riwayat hasil lokal.",
  "Plugin Manager": "Kelola prompt-skill. Skill tidak mendapat izin mengeksekusi kode di server.",
  "Skills Builder": "Buat dan publikasikan instruksi skill baru tanpa menjalankan kode arbitrer.",
  "Skills Marketplace": "Katalog skill bawaan dan custom yang tersimpan pada browser ini.",
  "Memory Control": "Lihat, cari, ubah, dan hapus memory pada perangkat ini.",
  "User Management": "Akun publik belum diaktifkan. Akses admin tunggal menggunakan bootstrap environment.",
  "Access Control": "Permission skill dibatasi sebagai metadata prompt; tidak ada akses filesystem/server untuk plugin.",
  "Authentication": "Session admin memakai cookie HttpOnly, Secure di production, SameSite Strict, dan masa berlaku 8 jam.",
  "Session Manager": "Kelola sesi admin saat ini. Logout menghapus cookie sesi browser ini.",
  "Chat Management": "Ekspor atau bersihkan riwayat percakapan lokal.",
  "Project Manager": "Proyek yang dipindai disimpan sementara pada workspace browser ini.",
  "File Manager": "File hasil dibuat dan diekspor melalui browser. File upload tidak dijalankan di server.",
  "Usage Analytics": "Statistik permintaan lokal untuk sesi browser ini, bukan analitik global seluruh pengguna.",
  "Performance Monitor": "Informasi runtime browser dan preferensi animasi perangkat.",
  "Error Logs": "Daftar error yang tercatat pada browser ini.",
  "API Logs": "Ringkasan pemanggilan API lokal tanpa menyimpan prompt rahasia.",
  "System Health": "Periksa status aplikasi dan kesiapan konfigurasi environment.",
  "Website Settings": "Preferensi workspace, sound effects, dan engine default.",
  "Appearance": "Pengaturan tampilan dan animasi workspace.",
  "Maintenance Mode": "Global maintenance mode membutuhkan konfigurasi server/deployment; toggle lokal tidak akan memblokir pengguna lain.",
  "Backup Center": "Buat backup data workspace lokal menjadi ZIP.",
  "Security Center": "Status kontrol keamanan dan batas deployment.",
  "Admin Activity": "Aktivitas admin pada perangkat browser ini.",
  "About Vulkanx": "Informasi produk dan credit developer."
};

const textExtensions = [".txt", ".md", ".mdx", ".json", ".jsonc", ".json5", ".xml", ".csv", ".tsv", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".conf", ".html", ".htm", ".css", ".scss", ".sass", ".js", ".jsx", ".mjs", ".cjs", ".ts", ".tsx", ".py", ".java", ".kt", ".kts", ".go", ".rs", ".c", ".h", ".cpp", ".hpp", ".cs", ".php", ".rb", ".sh", ".bat", ".ps1", ".sql", ".gradle", ".properties", ".lock", ".gitignore", ".dockerignore", ".env.example"];
const skippedFolders = ["node_modules/", ".git/", ".next/", "dist/", "build/", "coverage/", "vendor/", ".vercel/"];

function makeId() { return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 9)}`; }
async function readJson(response: Response) {
  try { return await response.json(); }
  catch { return { error: response.status === 504 || response.status === 502 ? "Server AI sedang lambat atau gateway tidak merespons. Coba lagi sebentar lagi." : `Server mengembalikan respons tidak valid (HTTP ${response.status}).` }; }
}
function ext(path: string) { const pos = path.lastIndexOf("."); return pos >= 0 ? path.slice(pos).toLowerCase() : ""; }
function formatTime(timestamp: number) { return new Intl.DateTimeFormat("id-ID", { hour: "2-digit", minute: "2-digit" }).format(timestamp); }
function shortDate(timestamp: number) { return new Intl.DateTimeFormat("id-ID", { day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit" }).format(timestamp); }
function formatResearchDate(value: string) {
  if (!value) return "Tidak tersedia";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "Tidak tersedia" : new Intl.DateTimeFormat("id-ID", { dateStyle: "long", timeZone: "UTC" }).format(date);
}
function extractJsonObject(raw: string) {
  const cleaned = raw.trim().replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "");
  const first = cleaned.indexOf("{");
  const last = cleaned.lastIndexOf("}");
  if (first < 0 || last <= first) throw new Error("AI belum mengembalikan storyboard JSON yang valid. Coba generate sekali lagi.");
  return JSON.parse(cleaned.slice(first, last + 1)) as Record<string, unknown>;
}

/** Estimate tempo and a beat grid from decoded PCM. This is local signal analysis,
 * not a model guess: short-time energy rises form an onset envelope, then
 * autocorrelation estimates the dominant pulse in a practical music range.
 */
function analyzeBeatBuffer(buffer: AudioBuffer): BeatAnalysis {
  const targetFramesPerSecond = 50;
  const hopSize = Math.max(64, Math.floor(buffer.sampleRate / targetFramesPerSecond));
  // A minimum 256-sample hop is cheaper on small sample rates. Use the actual
  // analysis-frame rate in tempo math so low-rate voice tracks are not misread.
  const framesPerSecond = buffer.sampleRate / hopSize;
  // Only the first 35.5 seconds are rendered by this workspace, so do not
  // spend mobile CPU decoding a much longer track than the current timeline.
  const analyzedSampleCount = Math.min(buffer.length, Math.ceil(buffer.sampleRate * 35.5));
  const frameCount = Math.ceil(analyzedSampleCount / hopSize);
  const energy = new Float32Array(frameCount);
  const channels = Array.from({ length: buffer.numberOfChannels }, (_, index) => buffer.getChannelData(index));

  for (let frame = 0; frame < frameCount; frame += 1) {
    const start = frame * hopSize;
    const end = Math.min(analyzedSampleCount, start + hopSize);
    const count = Math.max(1, end - start);
    let sum = 0;
    for (const channel of channels) {
      for (let sample = start; sample < end; sample += 1) {
        const value = channel[sample] || 0;
        sum += value * value;
      }
    }
    energy[frame] = Math.sqrt(sum / (count * Math.max(1, channels.length)));
  }

  const smooth = new Float32Array(frameCount);
  let totalEnergy = 0;
  for (let index = 0; index < frameCount; index += 1) {
    const previous = energy[Math.max(0, index - 1)];
    const current = energy[index];
    const next = energy[Math.min(frameCount - 1, index + 1)];
    smooth[index] = (previous + 2 * current + next) / 4;
    totalEnergy += smooth[index];
  }

  const onset = new Float32Array(frameCount);
  let onsetSum = 0;
  let onsetSquareSum = 0;
  for (let index = 1; index < frameCount; index += 1) {
    const rise = Math.max(0, smooth[index] - smooth[index - 1]);
    onset[index] = rise;
    onsetSum += rise;
    onsetSquareSum += rise * rise;
  }

  const durationSeconds = buffer.duration;
  const mean = onsetSum / Math.max(1, frameCount - 1);
  const averageEnergy = totalEnergy / Math.max(1, frameCount);
  const onsetRms = Math.sqrt(onsetSquareSum / Math.max(1, frameCount));
  // A steady tone or constant ambience has no meaningful transient envelope.
  if (!Number.isFinite(durationSeconds) || durationSeconds < 4 || mean < 0.000015 || mean / Math.max(averageEnergy, 1e-9) < 0.0015) {
    return { durationSeconds, bpm: null, confidence: "low", beatTimes: [] };
  }

  const centered = new Float32Array(frameCount);
  for (let index = 0; index < frameCount; index += 1) centered[index] = onset[index] - mean;
  const minLag = Math.max(2, Math.floor((60 / 200) * framesPerSecond));
  const maxLag = Math.min(Math.floor((60 / 60) * framesPerSecond), Math.floor(frameCount / 2));
  const autocorrelation = new Map<number, number>();
  let bestLag = 0;
  let bestScore = -1;

  for (let lag = minLag; lag <= maxLag; lag += 1) {
    let cross = 0;
    let leftEnergy = 0;
    let rightEnergy = 0;
    for (let index = lag; index < frameCount; index += 1) {
      const left = centered[index];
      const right = centered[index - lag];
      cross += left * right;
      leftEnergy += left * left;
      rightEnergy += right * right;
    }
    const score = cross / Math.sqrt(Math.max(1e-12, leftEnergy * rightEnergy));
    autocorrelation.set(lag, score);
    if (score > bestScore) {
      bestScore = score;
      bestLag = lag;
    }
  }

  // Independent transient-spacing estimate resolves common half/double-time
  // ambiguity in autocorrelation (for example, 128 BPM being reported as 64).
  const peakThreshold = mean + onsetRms * 0.7;
  const onsetPeaks: { position: number; strength: number }[] = [];
  const minimumPeakDistance = Math.max(6, Math.floor((60 / 200) * framesPerSecond * 0.68));
  for (let index = 1; index < frameCount - 1; index += 1) {
    const previous = onset[index - 1];
    const current = onset[index];
    const next = onset[index + 1];
    if (current < peakThreshold || current < previous || current <= next) continue;
    // Parabolic interpolation estimates the transient peak between analysis
    // frames and reduces BPM quantization for tempos such as 140/180 BPM.
    const curvature = previous - 2 * current + next;
    const correction = Math.abs(curvature) > 1e-12
      ? Math.max(-0.5, Math.min(0.5, 0.5 * (previous - next) / curvature))
      : 0;
    const position = index + correction;
    const last = onsetPeaks[onsetPeaks.length - 1];
    if (!last || position - last.position >= minimumPeakDistance) {
      onsetPeaks.push({ position, strength: current });
    } else if (current > last.strength) {
      onsetPeaks[onsetPeaks.length - 1] = { position, strength: current };
    }
  }

  const intervals: number[] = [];
  for (let index = 1; index < onsetPeaks.length; index += 1) {
    const interval = (onsetPeaks[index].position - onsetPeaks[index - 1].position) / framesPerSecond;
    if (interval >= 0.30 && interval <= 1.0) intervals.push(interval);
  }
  intervals.sort((left, right) => left - right);

  let periodSeconds = bestLag ? bestLag / framesPerSecond : 0;
  let confidence: BeatAnalysis["confidence"] = bestScore >= 0.34 ? "high" : bestScore >= 0.21 ? "medium" : "low";
  if (intervals.length >= 6) {
    const middle = Math.floor(intervals.length / 2);
    const medianInterval = intervals.length % 2
      ? intervals[middle]
      : (intervals[middle - 1] + intervals[middle]) / 2;
    const deviations = intervals.map((value) => Math.abs(value - medianInterval)).sort((left, right) => left - right);
    const mad = deviations[Math.floor(deviations.length / 2)] || 0;
    const consistency = mad / Math.max(medianInterval, 0.001);
    if (consistency <= 0.18) {
      periodSeconds = medianInterval;
      const periodLag = Math.max(minLag, Math.min(maxLag, Math.round(periodSeconds * framesPerSecond)));
      const periodScore = autocorrelation.get(periodLag) ?? 0;
      confidence = consistency <= 0.08 && periodScore >= 0.24 ? "high" : periodScore >= 0.12 ? "medium" : "low";
    }
  }

  if (!periodSeconds || bestScore < 0.12) {
    return { durationSeconds, bpm: null, confidence: "low", beatTimes: [] };
  }
  const bpm = Math.round(60 / periodSeconds);
  if (!Number.isFinite(bpm) || bpm < 60 || bpm > 200 || confidence === "low") {
    return { durationSeconds, bpm: null, confidence: "low", beatTimes: [] };
  }

  const periodFrames = periodSeconds * framesPerSecond;
  const maxPhase = Math.max(1, Math.ceil(periodFrames));
  let bestPhase = 0;
  let bestPhaseEnergy = -1;
  for (let phase = 0; phase < maxPhase; phase += 1) {
    let phaseEnergy = 0;
    for (let index = phase; index < frameCount; index += periodFrames) {
      phaseEnergy += onset[Math.min(frameCount - 1, Math.round(index))] || 0;
    }
    if (phaseEnergy > bestPhaseEnergy) {
      bestPhaseEnergy = phaseEnergy;
      bestPhase = phase;
    }
  }

  const beatTimes: number[] = [];
  for (let time = bestPhase / framesPerSecond; time <= Math.min(durationSeconds, 35.5); time += periodSeconds) {
    beatTimes.push(Number(time.toFixed(3)));
  }
  return { durationSeconds, bpm, confidence, beatTimes };
}

function snapDurationToBeatGrid(durationSeconds: number, bpm: number) {
  if (!Number.isFinite(bpm) || bpm <= 0) return durationSeconds;
  const barSeconds = (60 / bpm) * 4;
  const candidates = [1, 2, 3, 4, 5].map((bars) => barSeconds * bars).filter((value) => value >= 3 && value <= 7);
  if (!candidates.length) return durationSeconds;
  return candidates.reduce((best, value) => Math.abs(value - durationSeconds) < Math.abs(best - durationSeconds) ? value : best, candidates[0]);
}

function concatBytes(parts: Uint8Array[]) {
  const length = parts.reduce((sum, part) => sum + part.length, 0);
  const output = new Uint8Array(length);
  let offset = 0;
  for (const part of parts) { output.set(part, offset); offset += part.length; }
  return output;
}
function writeUint24(target: Uint8Array, offset: number, value: number) {
  target[offset] = value & 255;
  target[offset + 1] = (value >> 8) & 255;
  target[offset + 2] = (value >> 16) & 255;
}
function writeUint32(target: Uint8Array, offset: number, value: number) {
  target[offset] = value & 255;
  target[offset + 1] = (value >> 8) & 255;
  target[offset + 2] = (value >> 16) & 255;
  target[offset + 3] = (value >> 24) & 255;
}
function webpChunk(name: string, data: Uint8Array) {
  const paddedLength = data.length + (data.length % 2);
  const chunk = new Uint8Array(8 + paddedLength);
  chunk.set(new TextEncoder().encode(name), 0);
  writeUint32(chunk, 4, data.length);
  chunk.set(data, 8);
  return chunk;
}
function extractWebpFrameChunks(bytes: Uint8Array) {
  const fourcc = new TextDecoder();
  if (fourcc.decode(bytes.slice(0, 4)) !== "RIFF" || fourcc.decode(bytes.slice(8, 12)) !== "WEBP") {
    throw new Error("Frame encoder tidak menghasilkan WebP yang valid.");
  }
  const chunks: Uint8Array[] = [];
  let offset = 12;
  while (offset + 8 <= bytes.length) {
    const name = fourcc.decode(bytes.slice(offset, offset + 4));
    const size = new DataView(bytes.buffer, bytes.byteOffset + offset + 4, 4).getUint32(0, true);
    const end = offset + 8 + size;
    if (end > bytes.length) throw new Error("Data frame WebP tidak lengkap.");
    if (["ALPH", "VP8 ", "VP8L"].includes(name)) chunks.push(bytes.slice(offset, end + (size % 2)));
    offset = end + (size % 2);
  }
  if (!chunks.length) throw new Error("Codec WebP tidak dikenali untuk frame animasi.");
  return chunks;
}
function muxAnimatedWebP(frames: Uint8Array[], width: number, height: number, frameDurationMs: number) {
  const chunks: Uint8Array[] = [];
  const extendedHeader = new Uint8Array(10);
  extendedHeader[0] = 0x12; // Animation + alpha channel.
  writeUint24(extendedHeader, 4, width - 1);
  writeUint24(extendedHeader, 7, height - 1);
  chunks.push(webpChunk("VP8X", extendedHeader));
  chunks.push(webpChunk("ANIM", new Uint8Array(6))); // Transparent background, infinite loop.
  frames.forEach((frame, index) => {
    const frameHeader = new Uint8Array(16);
    writeUint24(frameHeader, 0, 0); writeUint24(frameHeader, 3, 0);
    writeUint24(frameHeader, 6, width - 1); writeUint24(frameHeader, 9, height - 1);
    writeUint24(frameHeader, 12, Math.max(8, frameDurationMs));
    frameHeader[15] = 0x02; // Full-canvas frame, no blend with previous frame.
    chunks.push(webpChunk("ANMF", concatBytes([frameHeader, ...extractWebpFrameChunks(frame)])));
  });
  const riffPayload = concatBytes([new TextEncoder().encode("WEBP"), ...chunks]);
  const output = new Uint8Array(8 + riffPayload.length);
  output.set(new TextEncoder().encode("RIFF"), 0);
  writeUint32(output, 4, riffPayload.length);
  output.set(riffPayload, 8);
  return output;
}
function fileIcon(path: string) {
  const suffix = ext(path);
  if ([".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg"].includes(suffix)) return FileImage;
  if ([".json", ".jsonc", ".json5"].includes(suffix)) return FileJson;
  if ([".js", ".jsx", ".ts", ".tsx", ".py", ".java", ".kt", ".go", ".rs", ".cs"].includes(suffix)) return FileCode2;
  return FileText;
}
function isSafeProjectPath(path: string) {
  const p = path.replace(/\\/g, "/");
  return !p.startsWith("/") && !p.split("/").some((part) => part === ".." || part === "node_modules" || part === ".git" || part === ".next" || part === ".vercel") && !/(^\.env($|\.)|.*\.(pem|key|p12|pfx|keystore)$)/i.test(p);
}

type GeneratedFile = { path: string; language: string; content: string };

function parseGeneratedFiles(text: string): GeneratedFile[] {
  const blocks = [...text.matchAll(/```([\w+#.-]*)\s*\n([\s\S]*?)```/g)];
  const used = new Set<string>();
  const extensionByLanguage: Record<string, string> = {
    ts: "ts", typescript: "ts", tsx: "tsx", js: "js", javascript: "js", jsx: "jsx", py: "py", python: "py",
    java: "java", kt: "kt", kotlin: "kt", css: "css", html: "html", json: "json", sql: "sql", sh: "sh",
    bash: "sh", yaml: "yml", yml: "yml", md: "md", xml: "xml", rust: "rs", rs: "rs", go: "go",
    c: "c", cpp: "cpp", csharp: "cs", php: "php", ruby: "rb", toml: "toml"
  };
  return blocks.flatMap((match, index) => {
    const language = (match[1] || "text").toLowerCase();
    let content = String(match[2] || "").replace(/\r\n/g, "\n").trimEnd();
    const firstLine = content.split("\n", 1)[0];
    const marker = firstLine.match(/^(?:\/\/|#|<!--)\s*file:\s*([\w./@+-]+)\s*(?:-->)?$/i);
    const extension = extensionByLanguage[language] || "txt";
    const path = marker ? marker[1] : `generated/file-${index + 1}.${extension}`;
    if (!isSafeProjectPath(path) || used.has(path)) return [];
    if (marker) content = content.slice(firstLine.length).replace(/^\n/, "");
    used.add(path);
    return [{ path, language, content }];
  });
}

async function extractZipText(file: File): Promise<{ files: ProjectFile[]; totalEntries: number; skipped: number; zip: JSZip }> {
  if (file.size > 12 * 1024 * 1024) throw new Error("ZIP maksimal 12 MB pada mode Vercel gratis.");
  const zip = await JSZip.loadAsync(file, { checkCRC32: true, createFolders: false });
  const entries = Object.values(zip.files).filter((entry) => !entry.dir);
  if (entries.length > 700) throw new Error("ZIP berisi terlalu banyak file (maksimal 700 entry).");
  const output: ProjectFile[] = [];
  let totalChars = 0;
  let skipped = 0;
  for (const entry of entries) {
    const path = entry.name.replace(/\\/g, "/");
    if (!isSafeProjectPath(path) || skippedFolders.some((folder) => path.startsWith(folder)) || path.split("/").some((part) => part.startsWith("." ) && part !== ".github")) { skipped++; continue; }
    const extname = ext(path);
    const isText = textExtensions.includes(extname) || ["Dockerfile", "Makefile", "LICENSE", "README", ".gitignore"].some((name) => path.split("/").at(-1) === name);
    if (!isText) { skipped++; continue; }
    const metadata = entry as JSZip.JSZipObject & { _data?: { uncompressedSize?: number } };
    const expandedBytes = metadata._data?.uncompressedSize;
    if (typeof expandedBytes !== "number" || expandedBytes > 35_000) { skipped++; continue; }
    const unixMode = typeof entry.unixPermissions === "number" ? entry.unixPermissions & 0o170000 : 0;
    if (unixMode === 0o120000) { skipped++; continue; }
    try {
      const content = await entry.async("string");
      if (content.length > 35_000 || totalChars + content.length > 220_000) { skipped++; continue; }
      output.push({ path, content });
      totalChars += content.length;
      if (output.length >= 45) break;
    } catch { skipped++; }
  }
  if (!output.length) throw new Error("Tidak ditemukan file teks yang aman untuk dianalisis di dalam ZIP.");
  return { files: output, totalEntries: entries.length, skipped, zip };
}

async function readAttachment(file: File): Promise<Attachment> {
  if (file.size > 7 * 1024 * 1024) throw new Error(`${file.name}: ukuran maksimum 7 MB.`);
  const suffix = ext(file.name);
  if (file.type.startsWith("image/")) {
    const preview = URL.createObjectURL(file);
    return { name: file.name, kind: "image", content: "[File gambar terlampir. Gateway AI saat ini memakai parameter teks q dan belum memiliki kontrak upload gambar/vision yang terverifikasi. Jangan menebak isi visual.]", preview };
  }
  if (suffix === ".zip") {
    const scan = await extractZipText(file);
    const content = scan.files.slice(0, 30).map((item) => `FILE: ${item.path}\n${item.content.slice(0, 3_000)}`).join("\n\n");
    return { name: file.name, kind: "zip", content: `ZIP inventory: ${scan.totalEntries} entries, ${scan.files.length} text files extracted, ${scan.skipped} entries skipped for safety/size.\n${content}` };
  }
  if (suffix === ".pdf") {
    const pdfjs = await import("pdfjs-dist/legacy/build/pdf.mjs");
    pdfjs.GlobalWorkerOptions.workerSrc = "/pdf.worker.mjs";
    const pdf = await pdfjs.getDocument({ data: await file.arrayBuffer(), isEvalSupported: false, useSystemFonts: true } as Parameters<typeof pdfjs.getDocument>[0]).promise;
    const pages: string[] = [];
    for (let pageNo = 1; pageNo <= Math.min(pdf.numPages, 22); pageNo++) {
      const page = await pdf.getPage(pageNo);
      const text = await page.getTextContent();
      pages.push(`PAGE ${pageNo}: ${text.items.map((item) => "str" in item ? item.str : "").join(" ")}`);
    }
    return { name: file.name, kind: "pdf", content: pages.join("\n").slice(0, 25_000) };
  }
  if (suffix === ".docx") {
    const mammoth = await import("mammoth");
    const extracted = await mammoth.extractRawText({ arrayBuffer: await file.arrayBuffer() });
    return { name: file.name, kind: "docx", content: extracted.value.slice(0, 25_000) };
  }
  if (textExtensions.includes(suffix) || file.type.startsWith("text/") || [".java", ".kt", ".py", ".js", ".ts", ".tsx", ".jsx", ".go", ".rs", ".c", ".cpp", ".cs", ".sql", ".sh"].includes(suffix)) {
    return { name: file.name, kind: "text", content: (await file.text()).slice(0, 25_000) };
  }
  throw new Error(`${file.name}: format belum didukung untuk ekstraksi teks.`);
}

function playStoneImpact(context: AudioContext) {
  const now = context.currentTime;
  const duration = 0.34;
  const sampleCount = Math.floor(context.sampleRate * duration);
  const buffer = context.createBuffer(1, sampleCount, context.sampleRate);
  const channel = buffer.getChannelData(0);
  for (let index = 0; index < sampleCount; index += 1) {
    const decay = Math.pow(1 - index / sampleCount, 1.7);
    channel[index] = (Math.random() * 2 - 1) * decay;
  }

  const crack = context.createBufferSource();
  crack.buffer = buffer;
  const band = context.createBiquadFilter();
  band.type = "bandpass";
  band.frequency.setValueAtTime(1450, now);
  band.Q.setValueAtTime(0.72, now);
  const crackGain = context.createGain();
  crackGain.gain.setValueAtTime(0.0001, now);
  crackGain.gain.exponentialRampToValueAtTime(0.105, now + 0.012);
  crackGain.gain.exponentialRampToValueAtTime(0.0001, now + duration);
  crack.connect(band); band.connect(crackGain); crackGain.connect(context.destination);
  crack.start(now); crack.stop(now + duration);

  const sub = context.createOscillator();
  const subGain = context.createGain();
  sub.type = "sine";
  sub.frequency.setValueAtTime(92, now);
  sub.frequency.exponentialRampToValueAtTime(39, now + 0.27);
  subGain.gain.setValueAtTime(0.0001, now);
  subGain.gain.exponentialRampToValueAtTime(0.16, now + 0.018);
  subGain.gain.exponentialRampToValueAtTime(0.0001, now + 0.31);
  sub.connect(subGain); subGain.connect(context.destination);
  sub.start(now); sub.stop(now + 0.33);

  const sharp = context.createBufferSource();
  sharp.buffer = buffer;
  const high = context.createBiquadFilter();
  high.type = "highpass";
  high.frequency.setValueAtTime(2600, now + 0.035);
  const sharpGain = context.createGain();
  sharpGain.gain.setValueAtTime(0.0001, now);
  sharpGain.gain.setValueAtTime(0.0001, now + 0.035);
  sharpGain.gain.exponentialRampToValueAtTime(0.045, now + 0.05);
  sharpGain.gain.exponentialRampToValueAtTime(0.0001, now + 0.15);
  sharp.connect(high); high.connect(sharpGain); sharpGain.connect(context.destination);
  sharp.start(now + 0.035); sharp.stop(now + 0.16);
}

export default function VulkanxApp() {
  const [view, setView] = useState<View>("coding");
  const [intro, setIntro] = useState(true);
  const introImpactPlayedRef = useRef(false);
  const [model, setModel] = useState<ModelId>("vulkanx");
  const [showEngineSettings, setShowEngineSettings] = useState(false);
  const [soundEffects, setSoundEffects] = useState(true);
  const [typingMessageId, setTypingMessageId] = useState("");
  const audioContextRef = useRef<AudioContext | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [historyReady, setHistoryReady] = useState(false);
  const [input, setInput] = useState("");
  const [chatBusy, setChatBusy] = useState(false);
  const [attachments, setAttachments] = useState<Attachment[]>([]);
  const [activeSkill, setActiveSkill] = useState<string>("");
  const [skills, setSkills] = useState<Skill[]>(DEFAULT_SKILLS);
  const [searchQuery, setSearchQuery] = useState("");
  const [searchResults, setSearchResults] = useState<SearchResult[]>([]);
  const [searchHits, setSearchHits] = useState<SearchHit[]>([]);
  const [searchProvider, setSearchProvider] = useState("");
  const [searchFallbackUrl, setSearchFallbackUrl] = useState("");
  const [readingUrl, setReadingUrl] = useState("");
  const [searchBusy, setSearchBusy] = useState(false);
  const [searchNote, setSearchNote] = useState("");
  const [imagePrompt, setImagePrompt] = useState("");
  const [imageRatio, setImageRatio] = useState("1:1");
  const [images, setImages] = useState<{ url: string; prompt: string; createdAt: number }[]>([]);
  const [imageBusy, setImageBusy] = useState(false);
  const [projectFiles, setProjectFiles] = useState<ProjectFile[]>([]);
  const [projectZip, setProjectZip] = useState<JSZip | null>(null);
  const [projectName, setProjectName] = useState("");
  const [projectReport, setProjectReport] = useState("");
  const [projectBusy, setProjectBusy] = useState(false);
  const [rebuildPrompt, setRebuildPrompt] = useState("Perbaiki bug dan konflik yang ditemukan, pertahankan struktur serta kompatibilitas proyek.");
  const [projectPatches, setProjectPatches] = useState<{ path: string; content: string; reason?: string }[]>([]);
  const [projectStatus, setProjectStatus] = useState("");
  const [codingPrompt, setCodingPrompt] = useState("");
  const [codingOutput, setCodingOutput] = useState("");
  const [codingBusy, setCodingBusy] = useState(false);
  const [selectedCodeFile, setSelectedCodeFile] = useState("");
  const [memoryEntries, setMemoryEntries] = useState<MemoryEntry[]>([]);
  const [memorySearch, setMemorySearch] = useState("");
  const [memoryDraft, setMemoryDraft] = useState("");
  const [memoryTitle, setMemoryTitle] = useState("");
  const [memoryType, setMemoryType] = useState<MemoryEntry["type"]>("General");
  const [autoMemory, setAutoMemory] = useState(true);
    const [toast, setToast] = useState("");
  const [adminAuthenticated, setAdminAuthenticated] = useState(false);
  const [adminUsername, setAdminUsername] = useState("");
  const [showLogin, setShowLogin] = useState(false);
  const [loginUser, setLoginUser] = useState("ImzyyOwnerX");
  const [loginPassword, setLoginPassword] = useState("");
  const [loginBusy, setLoginBusy] = useState(false);
  const [adminSection, setAdminSection] = useState("Overview");
  const [skillsBuilderName, setSkillsBuilderName] = useState("");
  const [skillsBuilderDesc, setSkillsBuilderDesc] = useState("");
  const [skillsBuilderInstructions, setSkillsBuilderInstructions] = useState("");
  const [skillsBuilderBusy, setSkillsBuilderBusy] = useState(false);
  const [logs, setLogs] = useState<LogEntry[]>([]);
  const [apiCalls, setApiCalls] = useState(0);
  const [systemHealth, setSystemHealth] = useState<Record<string, unknown> | null>(null);
  const [appearanceGlow, setAppearanceGlow] = useState(true);
  const [adminStateEnabled, setAdminStateEnabled] = useState(false);
  const [adminStorageMessage, setAdminStorageMessage] = useState("");
  const [performanceInfo, setPerformanceInfo] = useState("Reading client capabilities...");
  const [mediaMode, setMediaMode] = useState<MediaMode>("video");
  const [mediaPrompt, setMediaPrompt] = useState("");
  const [mediaTitle, setMediaTitle] = useState("VULKANX Video");
  const [mediaBusy, setMediaBusy] = useState(false);
  const [mediaRenderBusy, setMediaRenderBusy] = useState(false);
  const [remotionExportBusy, setRemotionExportBusy] = useState(false);
  const [videoOutputUrl, setVideoOutputUrl] = useState("");
  const [videoOutputSize, setVideoOutputSize] = useState(0);
  const [mediaScenes, setMediaScenes] = useState<MediaScene[]>([]);
  const [audioFile, setAudioFile] = useState<File | null>(null);
  const [beatAnalysis, setBeatAnalysis] = useState<BeatAnalysis | null>(null);
  const [beatAnalysisStatus, setBeatAnalysisStatus] = useState<"idle" | "analyzing" | "ready" | "error">("idle");
  const [beatAnalysisError, setBeatAnalysisError] = useState("");
  const [stickerPrompt, setStickerPrompt] = useState("");
  const [stickerBusy, setStickerBusy] = useState(false);
  const [stickerImageUrl, setStickerImageUrl] = useState("");
  const [stickerSourceFile, setStickerSourceFile] = useState<File | null>(null);
  const [stickerAudioFile, setStickerAudioFile] = useState<File | null>(null);
  const [stickerAnimated, setStickerAnimated] = useState(true);
  const [stickerBusyExport, setStickerBusyExport] = useState(false);
  const [stickerOutputUrl, setStickerOutputUrl] = useState("");
  const [stickerOutputName, setStickerOutputName] = useState("vulkanx-sticker.webp");
  const [stickerPackItems, setStickerPackItems] = useState<StickerPackItem[]>([]);
  const [stickerPackName, setStickerPackName] = useState("IMZYY Sticker Pack");
  const [stickerPackPublisher, setStickerPackPublisher] = useState("IMZYY");
  const [stickerPackBusy, setStickerPackBusy] = useState(false);
  const [cinemaOpen, setCinemaOpen] = useState(false);
  const [videoOutputExt, setVideoOutputExt] = useState<"mp4" | "webm">("mp4");
  const [browserRenderProgress, setBrowserRenderProgress] = useState(0);
  const [mediaVertical, setMediaVertical] = useState(false);
  const chatFileInput = useRef<HTMLInputElement>(null);
  const projectFileInput = useRef<HTMLInputElement>(null);
  const audioFileInput = useRef<HTMLInputElement>(null);
  const audioAnalysisTokenRef = useRef(0);
  const stickerFileInput = useRef<HTMLInputElement>(null);
  const stickerAudioInput = useRef<HTMLInputElement>(null);

  const notify = useCallback((message: string) => {
    setToast(message);
    window.setTimeout(() => setToast(""), 3600);
  }, []);

  const analyzeAudioTrack = async (file: File) => {
    const token = ++audioAnalysisTokenRef.current;
    setAudioFile(file);
    setBeatAnalysis(null);
    setBeatAnalysisStatus("analyzing");
    setBeatAnalysisError("");
    let context: AudioContext | null = null;
    try {
      if (!("AudioContext" in window)) throw new Error("Browser ini belum menyediakan Web Audio untuk analisis beat.");
      context = new AudioContext();
      const bytes = await file.arrayBuffer();
      const decoded = await context.decodeAudioData(bytes.slice(0));
      const result = analyzeBeatBuffer(decoded);
      if (token !== audioAnalysisTokenRef.current) return;
      setBeatAnalysis(result);
      setBeatAnalysisStatus("ready");
      if (result.bpm) {
        notify(`Audio dianalisis · sekitar ${result.bpm} BPM · ${result.beatTimes.length} titik beat terdeteksi.`);
      } else {
        notify("Audio berhasil dibaca, tetapi tempo belum cukup jelas untuk dikunci otomatis.");
      }
    } catch (error) {
      if (token !== audioAnalysisTokenRef.current) return;
      const message = error instanceof Error ? error.message : "Audio tidak dapat dianalisis oleh browser ini.";
      setBeatAnalysisStatus("error");
      setBeatAnalysisError(message);
      notify(`Audio tetap dilampirkan, tetapi analisis beat gagal: ${message}`);
    } finally {
      if (context && context.state !== "closed") await context.close().catch(() => undefined);
    }
  };

  const removeAudioTrack = () => {
    audioAnalysisTokenRef.current += 1;
    setAudioFile(null);
    setBeatAnalysis(null);
    setBeatAnalysisStatus("idle");
    setBeatAnalysisError("");
  };
  const finishTyping = useCallback((id: string) => {
    setTypingMessageId((current) => current === id ? "" : current);
  }, []);
  const addLog = useCallback((type: LogEntry["type"], message: string) => {
    setLogs((current) => [{ id: makeId(), type, message, createdAt: Date.now() }, ...current].slice(0, 90));
  }, []);

  useEffect(() => {
    introImpactPlayedRef.current = false;
    const introStartedAt = performance.now();
    const fireImpact = () => {
      if (!soundEffects || introImpactPlayedRef.current) return;
      try {
        const AudioContextConstructor = window.AudioContext;
        if (!AudioContextConstructor) return;
        const context = audioContextRef.current || (audioContextRef.current = new AudioContextConstructor());
        const play = () => {
          if (introImpactPlayedRef.current) return;
          introImpactPlayedRef.current = true;
          playStoneImpact(context);
        };
        if (context.state === "suspended") void context.resume().then(play).catch(() => undefined);
        else play();
      } catch { /* Some browsers require a user gesture before audio can start. */ }
    };
    const impactTimer = window.setTimeout(fireImpact, 1500);
    const firstGesture = () => {
      if (!soundEffects || introImpactPlayedRef.current) return;
      // Unlock WebAudio on the user's first touch, but keep the impact aligned with the title stopping.
      try {
        const AudioContextConstructor = window.AudioContext;
        if (AudioContextConstructor) {
          const context = audioContextRef.current || (audioContextRef.current = new AudioContextConstructor());
          if (context.state === "suspended") void context.resume().catch(() => undefined);
        }
      } catch { /* Audio remains optional. */ }
      if (performance.now() - introStartedAt >= 1320) fireImpact();
    };
    window.addEventListener("pointerdown", firstGesture, { once: true, passive: true });
    const finishTimer = window.setTimeout(() => setIntro(false), 3900);
    return () => {
      window.clearTimeout(impactTimer);
      window.clearTimeout(finishTimer);
      window.removeEventListener("pointerdown", firstGesture);
    };
  }, [soundEffects]);

  useEffect(() => () => {
    if (videoOutputUrl) URL.revokeObjectURL(videoOutputUrl);
  }, [videoOutputUrl]);

  useEffect(() => {
    let alive = true;
    (async () => {
      const [savedMessages, savedSkills, savedMemories, savedImages, savedLogs, savedCount, savedAuto, savedGlow, savedSound] = await Promise.all([
        readLocal<ChatMessage[]>("history", []),
        readLocal<Skill[]>("skills", DEFAULT_SKILLS),
        readLocal<MemoryEntry[]>("memories", []),
        readLocal<{ url: string; prompt: string; createdAt: number }[]>("images", []),
        readLocal<LogEntry[]>("logs", []),
        readLocal<number>("apiCalls", 0),
        readLocal<boolean>("autoMemory", true),
        readLocal<boolean>("appearanceGlow", true),
        readLocal<boolean>("soundEffects", true)
      ]);
      if (!alive) return;
      setMessages(savedMessages.length ? savedMessages : [{ id: makeId(), role: "assistant", content: "VULKANX AGEN siap membantu. Pilih engine, tulis instruksi, atau unggah dokumen dan source code untuk dianalisis.\n\nUntuk membaca website, temukan URL secara manual lalu tempel di menu Web Research. Untuk coding, gunakan Coding Workspace agar source bisa diekspor sebagai file atau ZIP.", model: "Vulkanx Intelligence 1.1", createdAt: Date.now() }]);
      setSkills(savedSkills.length ? savedSkills : DEFAULT_SKILLS);
      setMemoryEntries(savedMemories);
      setImages(savedImages);
      setLogs(savedLogs);
      setApiCalls(savedCount);
      setAutoMemory(savedAuto);
      setAppearanceGlow(savedGlow);
      setSoundEffects(savedSound);
      setHistoryReady(true);
    })();
    if (typeof navigator !== "undefined") {
      const memory = "deviceMemory" in navigator ? String((navigator as Navigator & { deviceMemory?: number }).deviceMemory) + " GB RAM estimate" : "not exposed by browser";
      setPerformanceInfo(`${memory} · ${navigator.hardwareConcurrency || "unknown"} CPU threads`);
    }
    fetch("/api/auth/session").then((response) => response.json()).then((data) => {
      if (alive && data.authenticated) { setAdminAuthenticated(true); setAdminUsername(data.username || "Admin"); }
    }).catch(() => undefined);
    return () => { alive = false; };
  }, []);

  useEffect(() => { if (historyReady) void writeLocal("history", messages); }, [messages, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("skills", skills); }, [skills, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("memories", memoryEntries); }, [memoryEntries, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("images", images); }, [images, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("logs", logs); }, [logs, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("apiCalls", apiCalls); }, [apiCalls, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("autoMemory", autoMemory); }, [autoMemory, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("appearanceGlow", appearanceGlow); }, [appearanceGlow, historyReady]);
  useEffect(() => { if (historyReady) void writeLocal("soundEffects", soundEffects); }, [soundEffects, historyReady]);

  useEffect(() => {
    const handleClickSound = (event: MouseEvent) => {
      if (!soundEffects) return;
      const target = event.target;
      if (!(target instanceof Element) || !target.closest("button, a, select, [role='button']")) return;
      try {
        const AudioContextConstructor = window.AudioContext;
        if (!AudioContextConstructor) return;
        const context = audioContextRef.current || (audioContextRef.current = new AudioContextConstructor());
        if (context.state === "suspended") void context.resume();
        const oscillator = context.createOscillator();
        const gain = context.createGain();
        oscillator.type = "sine";
        oscillator.frequency.setValueAtTime(590, context.currentTime);
        oscillator.frequency.exponentialRampToValueAtTime(410, context.currentTime + 0.045);
        gain.gain.setValueAtTime(0.0001, context.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.026, context.currentTime + 0.008);
        gain.gain.exponentialRampToValueAtTime(0.0001, context.currentTime + 0.07);
        oscillator.connect(gain); gain.connect(context.destination);
        oscillator.start(); oscillator.stop(context.currentTime + 0.075);
      } catch { /* Audio is an optional interface detail. */ }
    };
    document.addEventListener("click", handleClickSound, true);
    return () => document.removeEventListener("click", handleClickSound, true);
  }, [soundEffects]);

  const activeModel = useMemo(() => models.find((item) => item.id === model)!, [model]);
  const activeSkillData = useMemo(() => skills.find((item) => item.id === activeSkill), [skills, activeSkill]);
  const filteredMemory = useMemo(() => memoryEntries.filter((entry) => `${entry.title} ${entry.content} ${entry.type}`.toLowerCase().includes(memorySearch.toLowerCase())), [memoryEntries, memorySearch]);
  const generatedFiles = useMemo(() => parseGeneratedFiles(codingOutput), [codingOutput]);
  const activeGeneratedFile = generatedFiles.find((file) => file.path === selectedCodeFile) || generatedFiles[0];
  const codingResponseNote = useMemo(() => codingOutput.replace(/```[\w+#.-]*\s*\n[\s\S]*?```/g, "").trim(), [codingOutput]);
  const stickerLocalPreview = useMemo(() => stickerSourceFile ? URL.createObjectURL(stickerSourceFile) : "", [stickerSourceFile]);
  useEffect(() => () => { if (stickerLocalPreview) URL.revokeObjectURL(stickerLocalPreview); }, [stickerLocalPreview]);
  useEffect(() => () => { if (stickerOutputUrl) URL.revokeObjectURL(stickerOutputUrl); }, [stickerOutputUrl]);

  const sendMessage = async () => {
    const message = input.trim();
    if ((!message && attachments.length === 0) || chatBusy) return;
    setChatBusy(true);
    const attachmentNames = attachments.map((item) => item.name);
    const attachmentContext = attachments.map((item) => `ATTACHMENT: ${item.name}\nTYPE: ${item.kind}\n${item.content}`).join("\n\n");
    const imageCount = attachments.filter((item) => item.kind === "image").length;
    const skillContext = activeSkillData ? `ACTIVE SKILL — ${activeSkillData.name}\n${activeSkillData.instructions}\nPermissions: ${activeSkillData.permissions.join(", ")}` : "";
    const memoryContext = memoryEntries.filter((entry) => message.toLowerCase().includes(entry.title.toLowerCase()) || entry.type === "Project").slice(0, 4).map((entry) => `${entry.title}: ${entry.content}`).join("\n");
    const context = [
      skillContext,
      memoryContext ? `RELEVANT LOCAL MEMORY:\n${memoryContext}` : "",
      attachmentContext
    ].filter(Boolean).join("\n\n").slice(0, 24_000);
    const userMessage: ChatMessage = { id: makeId(), role: "user", content: message || "Tolong analisis lampiran yang saya unggah.", attachments: attachmentNames, createdAt: Date.now() };
    setMessages((current) => [...current, userMessage]);
    setInput("");
    setAttachments([]);
    try {
      const history = messages.slice(-8).map((item) => ({ role: item.role, content: item.content.slice(0, 3_500) }));
      const response = await fetch("/api/ai", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ model, message: userMessage.content, context, history }) });
      const data = await readJson(response);
      if (!response.ok) throw new Error(data.error || "Permintaan AI gagal.");
      const answer = String(data.text || "Tidak ada jawaban yang diterima.");
      if (data.fallbackFrom) notify("Jalur utama lambat, jawaban ini datang dari jalur cadangan.");
      const assistantMessage: ChatMessage = { id: makeId(), role: "assistant", content: answer, model: activeModel.name, createdAt: Date.now() };
      setMessages((current) => [...current, assistantMessage]);
      setTypingMessageId(assistantMessage.id);
      setApiCalls((current) => current + (model === "triple" ? 4 : 1));
      addLog("success", `${activeModel.name} · respons diterima`);
      if (autoMemory && (userMessage.content.toLowerCase().includes("proyek") || userMessage.content.toLowerCase().includes("project"))) {
        setMemoryEntries((current) => [{ id: makeId(), title: "Konteks percakapan terbaru", content: `${userMessage.content.slice(0, 420)}\nJawaban: ${answer.slice(0, 500)}`, type: "Project" as const, createdAt: Date.now() }, ...current].slice(0, 30));
      }
      if (imageCount) notify("Lampiran gambar tersimpan untuk preview, tetapi gateway saat ini belum mendukung analisis visual langsung.");
    } catch (error) {
      const messageText = error instanceof Error ? error.message : "Terjadi kesalahan tidak dikenal.";
      setMessages((current) => [...current, { id: makeId(), role: "assistant", content: `Permintaan gagal: ${messageText}`, model: "System", createdAt: Date.now() }]);
      addLog("error", `AI request failed: ${messageText}`);
      notify(messageText);
    } finally { setChatBusy(false); }
  };

  const handleChatFiles = async (fileList: FileList | null) => {
    if (!fileList) return;
    for (const file of Array.from(fileList).slice(0, 5)) {
      try {
        const attachment = await readAttachment(file);
        setAttachments((current) => [...current, attachment].slice(0, 5));
        if (["image", "pdf", "docx", "zip"].includes(attachment.kind)) notify(`${file.name}: file diterima dan diekstrak sesuai format yang tersedia.`);
      } catch (error) { notify(error instanceof Error ? error.message : "File gagal dibaca."); }
    }
    if (chatFileInput.current) chatFileInput.current.value = "";
  };

  const readSearchSource = async (rawUrl: string) => {
    if (searchBusy) return;
    setSearchBusy(true);
    setReadingUrl(rawUrl);
    setSearchNote("");
    try {
      const response = await fetch("/api/research", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ url: rawUrl }) });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "Website gagal dibaca.");
      const page = data as SearchResult;
      setSearchResults((current) => [page, ...current.filter((item) => item.url !== page.url)].slice(0, 12));
      setSearchNote(`Berhasil membaca ${page.source}. Metadata dan isi halaman sekarang tampil di Research Desk.`);
      setApiCalls((current) => current + 1);
      addLog("success", `Website source extracted · ${page.source}`);
      setSearchFallbackUrl("");
    } catch (error) {
      const text = error instanceof Error ? error.message : "Website gagal dibaca.";
      setSearchNote(text); addLog("error", `Website source read failed: ${text}`);
    } finally {
      setSearchBusy(false);
      setReadingUrl("");
    }
  };

  const runSearch = async () => {
    const candidate = searchQuery.trim();
    if (candidate.length < 3 || searchBusy) return;
    const looksLikeUrl = /^https?:\/\//i.test(candidate) || /^[a-z0-9.-]+\.[a-z]{2,}(?:[/:?#]|$)/i.test(candidate);
    if (looksLikeUrl) {
      await readSearchSource(/^https?:\/\//i.test(candidate) ? candidate : `https://${candidate}`);
      return;
    }
    setSearchBusy(true);
    setSearchNote("");
    setSearchFallbackUrl("");
    setSearchHits([]);
    setSearchProvider("");
    try {
      const response = await fetch("/api/research/search", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ query: candidate }) });
      const data = await response.json();
      if (!response.ok) {
        if (typeof data.fallbackUrl === "string") setSearchFallbackUrl(data.fallbackUrl);
        throw new Error(data.error || "Pencarian web gagal.");
      }
      const hits = Array.isArray(data.results) ? data.results as SearchHit[] : [];
      setSearchHits(hits);
      setSearchProvider(String(data.provider || "HTML Search"));
      setSearchFallbackUrl(typeof data.fallbackUrl === "string" ? data.fallbackUrl : "");
      setSearchNote(hits.length ? `${hits.length} hasil ditemukan lewat ${String(data.provider || "HTML Search")}. Pilih Read in VULKANX untuk membuka isi halaman tanpa pindah tab.` : "Tidak ada hasil yang dapat dibaca untuk kata kunci ini.");
      addLog("success", `Keyword search · ${hits.length} results`);
    } catch (error) {
      const text = error instanceof Error ? error.message : "Pencarian web gagal.";
      setSearchNote(text);
      addLog("error", `Keyword search failed: ${text}`);
    } finally { setSearchBusy(false); }
  };

  const runImageGeneration = async () => {
    if (imagePrompt.trim().length < 3 || imageBusy) return;
    setImageBusy(true);
    try {
      const response = await fetch("/api/image", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ prompt: imagePrompt.trim(), aspectRatio: imageRatio }) });
      const data = await readJson(response);
      if (!response.ok) throw new Error(data.error || "Image generation gagal.");
      const generated = (data.images as string[]).map((url) => ({ url, prompt: imagePrompt.trim(), createdAt: Date.now() }));
      setImages((current) => [...generated, ...current].slice(0, 24));
      setApiCalls((current) => current + 1);
      addLog("success", "Image Studio · image result diterima");
      notify("Hasil image generator masuk ke riwayat lokal.");
    } catch (error) {
      const text = error instanceof Error ? error.message : "Image generation gagal.";
      notify(text); addLog("error", `Image generation failed: ${text}`);
    } finally { setImageBusy(false); }
  };

  const scanProject = async () => {
    if (!projectFiles.length || projectBusy) return;
    setProjectBusy(true); setProjectReport(""); setProjectPatches([]); setProjectStatus("Memindai isi file dan mengirim inventory teks terpilih ke AI...");
    try {
      const response = await fetch("/api/projects/analyze", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ files: projectFiles.slice(0, 45) }) });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "DEEP SCAN gagal.");
      setProjectReport(data.report || "Laporan kosong.");
      setProjectStatus(`Static scan selesai · ${data.filesAnalyzed} file dianalisis · source tidak dieksekusi.`);
      setMemoryEntries((current) => [{ id: makeId(), title: `Project: ${projectName || "Uploaded ZIP"}`, content: `File: ${projectFiles.length}. Ringkasan scan: ${String(data.report).slice(0, 1100)}`, type: "Project" as const, createdAt: Date.now() }, ...current].slice(0, 30));
      setApiCalls((current) => current + 1); addLog("success", `DEEP SCAN · ${projectName || "project ZIP"}`);
    } catch (error) {
      const text = error instanceof Error ? error.message : "Scan gagal.";
      setProjectStatus(text); addLog("error", `Project scan failed: ${text}`);
    } finally { setProjectBusy(false); }
  };

  const uploadProject = async (file: File | undefined) => {
    if (!file) return;
    try {
      const parsed = await extractZipText(file);
      setProjectName(file.name);
      setProjectFiles(parsed.files);
      setProjectZip(parsed.zip);
      setProjectReport(""); setProjectPatches([]);
      setProjectStatus(`ZIP dibaca aman: ${parsed.totalEntries} entry · ${parsed.files.length} file teks dipilih · ${parsed.skipped} diabaikan.`);
      addLog("info", `Project uploaded locally · ${file.name}`);
    } catch (error) { notify(error instanceof Error ? error.message : "ZIP gagal diproses."); }
    if (projectFileInput.current) projectFileInput.current.value = "";
  };

  const rebuildProject = async () => {
    if (!projectFiles.length || projectBusy) return;
    setProjectBusy(true); setProjectStatus("Menyiapkan patch pada salinan proyek...");
    try {
      const response = await fetch("/api/projects/rebuild", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ files: projectFiles.slice(0, 45), prompt: rebuildPrompt }) });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "Project rebuild gagal.");
      setProjectPatches(data.patches || []);
      setProjectStatus(`${data.summary || "Patch disiapkan."} · ${data.patches?.length || 0} file berubah. Source asli tetap utuh.`);
      setApiCalls((current) => current + 1); addLog("success", `PROJECT REBUILD · ${data.patches?.length || 0} patch`);
    } catch (error) {
      const text = error instanceof Error ? error.message : "Project rebuild gagal.";
      setProjectStatus(text); addLog("error", `Rebuild failed: ${text}`);
    } finally { setProjectBusy(false); }
  };

  const exportRebuiltProject = async () => {
    if (!projectZip || !projectPatches.length) return;
    const copy = await JSZip.loadAsync(await projectZip.generateAsync({ type: "uint8array" }));
    for (const patch of projectPatches) if (isSafeProjectPath(patch.path)) copy.file(patch.path, patch.content);
    copy.file("VULKANX-REBUILD-REPORT.md", `# VULKANX AGEN — Rebuild Report\n\nProject: ${projectName}\n\n${projectStatus}\n\n${projectPatches.map((patch) => `- ${patch.path}: ${patch.reason || "Updated by AI proposal"}`).join("\n")}\n\nGenerated by VULKANX AGEN. Review and run your own tests before production use.\n`);
    const blob = await copy.generateAsync({ type: "blob", compression: "DEFLATE", compressionOptions: { level: 5 } });
    downloadBlob(blob, `${projectName.replace(/\.zip$/i, "") || "vulkanx-project"}-rebuilt.zip`);
    notify("ZIP hasil rebuild berhasil dibuat di browser.");
  };

  const generateCode = async () => {
    if (codingPrompt.trim().length < 8 || codingBusy) return;
    setCodingBusy(true); setCodingOutput("");
    try {
      const response = await fetch("/api/ai", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          model,
          message: `Kamu adalah VULKANX ENGINEERING CORE, lead software engineer yang sangat teliti. Prioritaskan implementasi pemrograman yang lengkap, konsisten, maintainable, aman, dan bisa dijalankan. Pahami seluruh permintaan dan buat asumsi yang masuk akal tanpa bertanya kecuali ada informasi yang benar-benar menghalangi implementasi.\n\nATURAN OUTPUT WAJIB:\n1. Mulai dengan ringkasan arsitektur singkat dan pohon file.\n2. Berikan setiap file sebagai code fence tersendiri. Baris pertama setiap code fence wajib berupa marker path, misalnya // file: app/page.tsx, # file: app.py, atau <!-- file: index.html -->.\n3. Sertakan seluruh file inti yang diperlukan: konfigurasi, dependency manifest, source, styling, dan README/setup sesuai jenis proyek. Jangan mengganti implementasi penting dengan TODO, placeholder, pseudocode, atau tombol palsu.\n4. Pastikan import, nama file, tipe, API contract, dan dependency saling konsisten. Validasi input, error state, loading state, responsive behavior, dan aksesibilitas bila relevan.\n5. Untuk proyek besar, pecah implementasi secara masuk akal dan nyatakan bagian yang belum dapat dimasukkan karena batas respons.\n6. Akhiri dengan cara instalasi, menjalankan, dan pengujian lokal yang bisa dilakukan pengguna. Jangan pernah mengaku sudah menjalankan build atau test bila tidak benar-benar dieksekusi.\n7. Jangan mengarang hasil integrasi API. Tandai konfigurasi atau credential yang harus disediakan melalui environment variables.\n\nPERMINTAAN PENGGUNA:\n${codingPrompt}`
        })
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "Coding agent gagal.");
      setCodingOutput(String(data.text || "")); setSelectedCodeFile(""); setApiCalls((current) => current + (model === "triple" ? 4 : 1));
      addLog("success", "Coding Workspace · output diterima");
    } catch (error) {
      const text = error instanceof Error ? error.message : "Coding agent gagal.";
      setCodingOutput(`Request failed: ${text}`); addLog("error", `Coding failed: ${text}`);
    } finally { setCodingBusy(false); }
  };

  const exportGeneratedCode = async () => {
    if (!codingOutput || !generatedFiles.length) {
      notify("Belum ada code fence dengan file path untuk diekspor. Minta AI mengirim source per file.");
      return;
    }
    const zip = new JSZip();
    generatedFiles.forEach((file) => zip.file(file.path, file.content));
    zip.file("README-VULKANX.md", `# Generated by VULKANX AGEN\n\n${codingPrompt}\n\nGenerated source must be reviewed and tested locally. This workspace did not execute the project or claim a passing build.\n\nFiles: ${generatedFiles.length}\n`);
    const blob = await zip.generateAsync({ type: "blob", compression: "DEFLATE", compressionOptions: { level: 5 } });
    downloadBlob(blob, "vulkanx-generated-project.zip");
    notify(`${generatedFiles.length} file berhasil dikemas ke ZIP.`);
  };

  const generateStoryboard = async () => {
    if (mediaPrompt.trim().length < 8 || mediaBusy) return;
    setMediaBusy(true);
    setMediaScenes([]);
    setVideoOutputUrl("");
    try {
      const storyboardPrompt = [
        "Bertindak sebagai creative director dan motion designer profesional. Susun storyboard motion graphics yang dapat diproduksi, bukan jawaban promosi.",
        "Kembalikan JSON valid saja tanpa markdown dengan format: {\"title\":string,\"scenes\":[{\"headline\":string,\"subline\":string,\"durationSeconds\":number,\"background\":string,\"accent\":string,\"visual\":string}]}.",
        "Buat 4 sampai 7 scene, durasi masing-masing 3 sampai 7 detik. Total durasi maksimal 35 detik. Setiap scene harus punya komposisi, ritme, gerak tipografi dan arah visual yang berbeda, pacing yang disengaja, transisi masuk akal, dan visual sesuai brief. Teks harus ringkas. Gunakan warna CSS hex yang valid. Jangan menyalin karakter, brand, film, atau gaya khas kreator tertentu. Jangan menulis lirik lagu berhak cipta.",
        `BRIEF VIDEO:\n${mediaPrompt.trim()}`,
        audioFile ? `AUDIO TRACK PROVIDED: ${audioFile.name}. ${beatAnalysis?.bpm ? `Local signal analysis estimates ${beatAnalysis.bpm} BPM (${beatAnalysis.confidence} confidence), duration ${beatAnalysis.durationSeconds.toFixed(1)} seconds, and beat grid timestamps ${beatAnalysis.beatTimes.slice(0, 32).join(", ")} seconds.` : `Track duration ${beatAnalysis?.durationSeconds.toFixed(1) || "unknown"} seconds; tempo was not confidently identified.`} Align scene pacing and cut points to the supplied beat grid when available. Do not claim to understand lyrics or music semantics from metadata alone.` : "NO AUDIO FILE. Buat motion video dengan timing visual mandiri; jangan menambahkan lagu yang tidak tersedia."
      ].join("\n\n");
      const response = await fetch("/api/ai", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ model, message: storyboardPrompt }) });
      const data = await readJson(response);
      if (!response.ok) throw new Error(data.error || "Storyboard AI gagal dibuat.");
      const raw = extractJsonObject(String(data.text || ""));
      const sourceScenes = Array.isArray(raw.scenes) ? raw.scenes : [];
      const scenes: MediaScene[] = sourceScenes.slice(0, 7).map((value, index) => {
        const item = value && typeof value === "object" ? value as Record<string, unknown> : {};
        const background = typeof item.background === "string" && /^#[0-9a-f]{3,8}$/i.test(item.background) ? item.background : ["#090b0e", "#171c22", "#101317", "#20252a"][index % 4];
        const accent = typeof item.accent === "string" && /^#[0-9a-f]{3,8}$/i.test(item.accent) ? item.accent : "#e9eef2";
        return {
          headline: String(item.headline || `Scene ${index + 1}`).slice(0, 90),
          subline: String(item.subline || "").slice(0, 160),
          durationSeconds: Math.min(7, Math.max(3, Number(item.durationSeconds) || 5)),
          background, accent, visual: String(item.visual || "Typography-led motion").slice(0, 220)
        };
      });
      if (scenes.length < 4) throw new Error("Storyboard belum memiliki minimal empat scene yang valid.");
      let remainingSeconds = 35;
      const finalScenes = scenes.map((scene, index) => {
        const remainingSlots = scenes.length - index - 1;
        const maximumForThisScene = Math.max(3, Math.min(7, remainingSeconds - remainingSlots * 3));
        const beatAlignedDuration = beatAnalysis?.bpm ? snapDurationToBeatGrid(scene.durationSeconds, beatAnalysis.bpm) : scene.durationSeconds;
        const durationSeconds = Math.min(beatAlignedDuration, maximumForThisScene);
        remainingSeconds -= durationSeconds;
        return { ...scene, durationSeconds };
      });
      setMediaScenes(finalScenes);
      setMediaTitle(String(raw.title || "VULKANX Video").slice(0, 100));
      setApiCalls((current) => current + (model === "triple" ? 4 : 1));
      addLog("success", `Media Lab storyboard ready · ${finalScenes.length} scenes`);
      notify(`Storyboard siap: ${finalScenes.length} scene. Sekarang render MP4 atau ekspor source Remotion.`);
    } catch (error) {
      const message = error instanceof Error ? error.message : "Storyboard gagal dibuat.";
      addLog("error", `Storyboard failed: ${message}`);
      createQuickStoryboardCore(true);
      notify(`AI storyboard belum berhasil (${message}) Saya pakai Quick template dulu supaya kamu tetap bisa render video atau export Remotion.`);
    } finally { setMediaBusy(false); }
  };

  const createQuickStoryboardCore = (force: boolean) => {
    const brief = mediaPrompt.trim().replace(/\s+/g, " ");
    if (brief.length < 8 || (mediaBusy && !force) || mediaRenderBusy) return;
    const subject = brief.length > 72 ? `${brief.slice(0, 69).trimEnd()}...` : brief;
    const template: MediaScene[] = [
      { headline: "The opening frame", subline: subject, durationSeconds: 4, background: "#080b0e", accent: "#f1f4f6", visual: "Slow reveal · title enters from darkness" },
      { headline: "Set the direction", subline: "Establish the subject, atmosphere, and visual language.", durationSeconds: 4, background: "#151a1f", accent: "#d9e0e6", visual: "Kinetic typography · measured camera drift" },
      { headline: "Build the momentum", subline: "Bring the main idea forward with a clear visual rhythm.", durationSeconds: 4, background: "#0d1115", accent: "#ffffff", visual: "Layered panels · beat-aware transition" },
      { headline: "Focus the detail", subline: "Hold the key message long enough to read and understand.", durationSeconds: 4, background: "#1b2026", accent: "#e7edf2", visual: "Scale movement · fine grain and contrast" },
      { headline: "The final frame", subline: "Close with a clean end card and a short visual hold.", durationSeconds: 4, background: "#080b0e", accent: "#ffffff", visual: "Fade to black · IMZYY PROJECTED end card" }
    ];
    const scenes = template.map((scene) => ({ ...scene, durationSeconds: beatAnalysis?.bpm ? snapDurationToBeatGrid(scene.durationSeconds, beatAnalysis.bpm) : scene.durationSeconds }));
    setMediaScenes(scenes);
    setMediaTitle("VULKANX · Quick Motion Template");
    setVideoOutputUrl("");
    notify("Storyboard template siap tanpa memanggil AI. Lu bisa langsung render MP4 atau ekspor source Remotion.");
    addLog("success", `Local motion template created · ${scenes.length} scenes`);
  };
  const createQuickStoryboard = () => createQuickStoryboardCore(false);

  const exportRemotionProject = async () => {
    if (mediaScenes.length < 4 || remotionExportBusy) return;
    setRemotionExportBusy(true);
    try {
      const scenes = mediaScenes;
      const fps = 30;
      const durationInFrames = scenes.reduce((total, scene) => total + Math.round(scene.durationSeconds * fps), 0);
      const audioExt = audioFile?.name.toLowerCase().match(/\.(mp3|wav|m4a|aac|ogg)$/)?.[1] || "mp3";
      const audioPath = audioFile ? `public/audio.${audioExt}` : "";
      const videoSource = `import React from "react";\nimport { AbsoluteFill, Audio, Composition, interpolate, staticFile, useCurrentFrame, useVideoConfig } from "remotion";\n\ntype Scene = { headline: string; subline: string; durationSeconds: number; background: string; accent: string; visual: string };\nconst scenes: Scene[] = ${JSON.stringify(scenes, null, 2)};\nconst fps = 30;\nconst durations = scenes.map((scene) => Math.round(scene.durationSeconds * fps));\nconst totalFrames = durations.reduce((sum, value) => sum + value, 0);\n\nconst Video: React.FC = () => {\n  const frame = useCurrentFrame();\n  const { height, width } = useVideoConfig();\n  let start = 0;\n  let activeIndex = scenes.length - 1;\n  for (let index = 0; index < durations.length; index += 1) { if (frame < start + durations[index]) { activeIndex = index; break; } start += durations[index]; }\n  const scene = scenes[activeIndex];\n  const localFrame = frame - start;\n  const sceneFrames = durations[activeIndex];\n  const opacity = interpolate(localFrame, [0, 12, Math.max(13, sceneFrames - 12), sceneFrames], [0, 1, 1, 0], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });\n  const y = interpolate(localFrame, [0, sceneFrames], [42, -8], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });\n  const scale = interpolate(localFrame, [0, sceneFrames], [0.96, 1.035], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });\n  return <AbsoluteFill style={{ backgroundColor: scene.background, color: "#f4f6f8", justifyContent: "center", padding: width * 0.09, overflow: "hidden", fontFamily: "Arial, sans-serif" }}>\n    <AbsoluteFill style={{ opacity: 0.16, backgroundImage: "linear-gradient(rgba(255,255,255,.12) 1px, transparent 1px), linear-gradient(90deg, rgba(255,255,255,.12) 1px, transparent 1px)", backgroundSize: "72px 72px" }} />\n    <div style={{ position: "absolute", top: height * 0.11, left: width * 0.09, color: scene.accent, opacity: 0.72, fontSize: Math.max(16, width * 0.012), letterSpacing: ".24em", fontWeight: 700 }}>VULKANX / IMZYY PROJECTED</div>\n    <div style={{ position: "relative", opacity, transform: \`translateY(\${y}px) scale(\${scale})\`, maxWidth: width * 0.8 }}>\n      <div style={{ width: 68, height: 3, background: scene.accent, marginBottom: 32 }} />\n      <div style={{ fontSize: \`clamp(48px, 7.8vw, 142px)\`, lineHeight: 0.94, letterSpacing: "-.075em", fontWeight: 900, maxWidth: width * 0.8 }}>{scene.headline}</div>\n      <div style={{ marginTop: 28, color: "rgba(244,246,248,.72)", fontSize: Math.max(20, width * 0.022), lineHeight: 1.45, maxWidth: width * 0.62 }}>{scene.subline}</div>\n      <div style={{ marginTop: 42, color: "rgba(244,246,248,.42)", fontSize: 15, letterSpacing: ".12em" }}>{scene.visual}</div>\n    </div>\n    <div style={{ position: "absolute", bottom: height * 0.08, left: width * 0.09, right: width * 0.09, height: 1, background: "rgba(255,255,255,.22)" }} />\n    <div style={{ position: "absolute", bottom: height * 0.045, left: width * 0.09, color: "rgba(255,255,255,.5)", fontSize: 14, letterSpacing: ".18em" }}>{String(activeIndex + 1).padStart(2, "0")} / {String(scenes.length).padStart(2, "0")}</div>\n    ${audioFile ? `<Audio src={staticFile(${JSON.stringify(`audio.${audioExt}`)})} volume={0.9} />` : ""}\n  </AbsoluteFill>;\n};\n\nexport const VideoComposition: React.FC = () => <Composition id="Main" component={Video} durationInFrames={totalFrames} fps={fps} width={1920} height={1080} />;\n`;
      const rootSource = `import React from "react";\nimport { Composition, registerRoot } from "remotion";\nimport { VideoComposition } from "./Video";\nconst Root: React.FC = () => <VideoComposition />;\nregisterRoot(Root);\n`;
      const zip = new JSZip();
      zip.file("package.json", JSON.stringify({ name: "vulkanx-remotion-video", version: "1.0.0", private: true, scripts: { preview: "remotion preview src/index.tsx", "browser:ensure": "remotion browser ensure", render: "remotion render src/index.tsx Main out.mp4 --codec h264 --crf 22 --concurrency 2" }, dependencies: { "@remotion/cli": "4.0.548", "remotion": "4.0.548", "react": "19.2.0", "react-dom": "19.2.0" }, devDependencies: { "@types/react": "^19.0.0", typescript: "^5.9.3" } }, null, 2));
      zip.file("src/Video.tsx", videoSource);
      zip.file("src/index.tsx", rootSource);
      zip.file("tsconfig.json", JSON.stringify({ compilerOptions: { target: "ES2020", lib: ["ES2020", "DOM"], jsx: "react-jsx", module: "ESNext", moduleResolution: "Bundler", strict: true, skipLibCheck: true, esModuleInterop: true }, include: ["src"] }, null, 2));
      zip.file("storyboard.json", JSON.stringify({ title: mediaTitle, fps, durationInFrames, scenes }, null, 2));
      if (audioFile) zip.file(audioPath, audioFile);
      zip.file("README.md", [
        "# VULKANX Remotion Project", "", `Title: ${mediaTitle}`, "", "## Render an MP4", "", "Use Node.js 20+ on a supported desktop/Linux environment. Remotion renders React frames in its managed Chrome Headless Shell and encodes the result with its renderer pipeline.", "",
        "~~~bash", "npm install", "npm run browser:ensure", "npm run preview", "npm run render", "~~~", "",
        "The render command creates out.mp4 (H.264). For Termux/Android, use the FFmpeg MP4 renderer inside VULKANX instead; Remotion's headless browser is not a supported Android runtime.",
        audioFile ? `The supplied audio is included at ${audioPath} and placed on the composition timeline.` : "No soundtrack was attached. Add audio you have permission to use to the Video component when needed.",
        "", "Remotion packages are pinned to version 4.0.548. Review the license terms for your intended use."
      ].join("\n"));
      const blob = await zip.generateAsync({ type: "blob", compression: "DEFLATE", compressionOptions: { level: 5 } });
      downloadBlob(blob, "vulkanx-remotion-project.zip");
      addLog("success", `Remotion source ZIP exported · ${scenes.length} scenes`);
      notify(`Remotion source ZIP siap · ${scenes.length} scene${audioFile ? " + audio track" : ""}.`);
    } catch (error) {
      const message = error instanceof Error ? error.message : "Remotion source ZIP gagal dibuat.";
      notify(message);
      addLog("error", `Remotion export failed: ${message}`);
    } finally { setRemotionExportBusy(false); }
  };

  const generateStickerImage = async () => {
    if (stickerPrompt.trim().length < 3 || stickerBusy) return;
    setStickerBusy(true);
    try {
      const response = await fetch("/api/image", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ prompt: `Create one clean WhatsApp sticker subject: ${stickerPrompt.trim()}. Centered isolated subject, simple bold silhouette, transparent background if supported, no watermark, square composition.`, aspectRatio: "1:1" }) });
      const data = await readJson(response);
      if (!response.ok || !Array.isArray(data.images) || !data.images[0]) throw new Error(data.error || "Sticker image generation gagal.");
      setStickerImageUrl(String(data.images[0])); setStickerSourceFile(null); setStickerOutputUrl("");
      setApiCalls((current) => current + 1); addLog("success", "Sticker Studio · source image created");
      notify("Gambar sticker dibuat. Sekarang konversi ke WebP 512×512.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "Sticker generation gagal.";
      notify(`${message} Kamu tetap bisa pakai tombol Upload image, karena export sticker tidak butuh AI.`); addLog("error", `Sticker generation failed: ${message}`);
    } finally { setStickerBusy(false); }
  };

  const renderMediaVideo = async () => {
    if (mediaScenes.length < 4 || mediaRenderBusy) return;
    setMediaRenderBusy(true);
    try {
      const payload = new FormData();
      payload.append("scenes", JSON.stringify(mediaScenes));
      if (audioFile) payload.append("audio", audioFile, audioFile.name);
      if (beatAnalysis?.beatTimes.length) payload.append("beatTimes", JSON.stringify(beatAnalysis.beatTimes));
      const response = await fetch("/api/media/render", { method: "POST", body: payload });
      if (!response.ok) {
        const data = await response.json().catch(() => ({} as { error?: string }));
        if (isRecordingSupported()) {
          setMediaRenderBusy(false);
          notify("Server FFmpeg tidak tersedia di sini (normal di Vercel). Pindah ke render di browser...");
          await renderMediaInBrowser();
          return;
        }
        throw new Error(data.error || "FFmpeg tidak dapat merender video.");
      }
      const video = await response.blob();
      if (!video.size || !video.type.includes("video/mp4")) throw new Error("Server tidak mengembalikan file MP4 yang valid.");
      const outputUrl = URL.createObjectURL(video);
      setVideoOutputUrl(outputUrl);
      setVideoOutputSize(video.size); setVideoOutputExt("mp4");
      addLog("success", `FFmpeg render complete · ${(video.size / 1024 / 1024).toFixed(1)} MB`);
      notify(beatAnalysis?.bpm ? `MP4 selesai · transisi diselaraskan ke grid sekitar ${beatAnalysis.bpm} BPM. Unduh dari Samsung Internet.` : "MP4 selesai dirender. Pratinjau tersedia; tekan Download MP4 untuk menyimpan di Samsung Internet.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "Render video gagal.";
      notify(message);
      addLog("error", `FFmpeg render failed: ${message}`);
    } finally {
      setMediaRenderBusy(false);
    }
  };

  const renderMediaInBrowser = async () => {
    if (mediaScenes.length < 4 || mediaRenderBusy) return;
    if (!isRecordingSupported()) { notify("Browser ini belum mendukung rekam video canvas. Pakai Chrome atau Samsung Internet terbaru, atau pakai ekspor Remotion ZIP."); return; }
    setMediaRenderBusy(true); setBrowserRenderProgress(0);
    const canvas = document.createElement("canvas");
    canvas.style.cssText = "position:fixed;left:-9999px;top:0;width:320px;height:180px;pointer-events:none";
    document.body.appendChild(canvas);
    try {
      const video = createSceneVideo(mediaScenes, { beatTimes: beatAnalysis?.beatTimes, title: mediaTitle, vertical: mediaVertical });
      canvas.width = video.width; canvas.height = video.height;
      const ctx = canvas.getContext("2d");
      if (!ctx) throw new Error("Canvas 2D tidak tersedia pada browser ini.");
      const audio = audioFile ? await decodeAudioFile(audioFile).catch(() => null) : null;
      if (audioFile && !audio) notify("Audio tidak bisa didekode, video dirender tanpa suara.");
      notify(`Merender di browser · ${Math.round(video.durationMs / 1000)} detik real-time. Biarkan tab tetap terbuka.`);
      const output = await recordCanvas({ canvas, fps: 30, durationMs: video.durationMs, audio, draw: (t) => video.draw(ctx, t), onProgress: setBrowserRenderProgress });
      if (videoOutputUrl) URL.revokeObjectURL(videoOutputUrl);
      setVideoOutputUrl(URL.createObjectURL(output.blob));
      setVideoOutputSize(output.blob.size); setVideoOutputExt(output.ext);
      addLog("success", `Browser render complete · ${(output.blob.size / 1024 / 1024).toFixed(1)} MB ${output.ext}`);
      notify(`Video selesai (${output.ext.toUpperCase()}${mediaVertical ? " · 9:16" : " · 16:9"}). Tekan Download untuk menyimpan.`);
    } catch (error) {
      const message = error instanceof Error ? error.message : "Render di browser gagal.";
      notify(message); addLog("error", `Browser render failed: ${message}`);
    } finally {
      canvas.remove(); setMediaRenderBusy(false); setBrowserRenderProgress(0);
    }
  };

  const exportWaStickers = async () => {
    if (stickerPackBusy) return;
    const assetError = validateStickerPackAssets(stickerPackItems);
    if (assetError) { notify(assetError); return; }
    setStickerPackBusy(true);
    try {
      const trayBlob = await createTrayPng(stickerPackItems[0].blob);
      const meta = buildWaStickersMeta(stickerPackName, stickerPackPublisher);
      const zip = new JSZip();
      zip.file("title.txt", meta.title);
      zip.file("author.txt", meta.author);
      zip.file("tray.png", trayBlob);
      for (const item of stickerPackItems) zip.file(item.fileName, item.blob);
      const blob = await zip.generateAsync({ type: "blob", compression: "STORE" });
      downloadBlob(new Blob([blob], { type: "application/octet-stream" }), `${meta.slug}.wastickers`);
      addLog("success", `.wastickers exported · ${stickerPackItems.length} stickers`);
      notify("File .wastickers siap. Buka lewat aplikasi Sticker Maker (atau sejenisnya), lalu tekan Add to WhatsApp.");
    } catch (error) {
      notify(error instanceof Error ? error.message : "Ekspor .wastickers gagal.");
    } finally { setStickerPackBusy(false); }
  };

  const shareAllStickers = async () => {
    if (!stickerPackItems.length) return;
    const files = stickerPackItems.map((item) => new File([item.blob], item.fileName, { type: "image/webp" }));
    if (navigator.share && navigator.canShare?.({ files })) {
      try { await navigator.share({ files, title: "Sticker VULKANX" }); return; }
      catch { /* user cancelled or share failed; fall through to ZIP */ }
    }
    notify("Browser tidak bisa membagikan banyak file sekaligus. Pakai .wastickers atau ZIP.");
  };

  const exportSticker = async () => {
    if ((!stickerSourceFile && !stickerImageUrl) || stickerBusyExport) return;
    setStickerBusyExport(true);
    let temporarySourceUrl = "";
    try {
      const source = stickerSourceFile ? (temporarySourceUrl = URL.createObjectURL(stickerSourceFile)) : stickerImageUrl;
      const image = new Image();
      image.decoding = "async";
      image.src = source;
      await new Promise<void>((resolve, reject) => {
        if (image.complete && image.naturalWidth > 0) { resolve(); return; }
        image.onload = () => resolve();
        image.onerror = () => reject(new Error("Browser tidak dapat membaca gambar sumber. Coba unggah ulang file PNG, JPEG, atau WebP."));
      });
      if (!image.naturalWidth || !image.naturalHeight) throw new Error("File sumber bukan gambar yang dapat dibaca.");
      const drawSticker = (canvas: HTMLCanvasElement, phase = 0) => {
        const context = canvas.getContext("2d", { alpha: true });
        if (!context) throw new Error("Canvas 2D tidak tersedia pada browser ini.");
        context.clearRect(0, 0, 512, 512);
        const ratio = Math.min(420 / image.naturalWidth, 420 / image.naturalHeight);
        const width = image.naturalWidth * ratio;
        const height = image.naturalHeight * ratio;
        const scale = 1 + 0.045 * Math.sin(phase * Math.PI * 2);
        const rotation = 0.025 * Math.sin(phase * Math.PI * 2);
        context.save(); context.translate(256, 256); context.rotate(rotation); context.scale(scale, scale);
        context.shadowColor = "rgba(255,255,255,.7)"; context.shadowBlur = 7;
        context.drawImage(image, -width / 2, -height / 2, width, height);
        context.restore();
      };
      const canvasBlob = (canvas: HTMLCanvasElement, quality: number) => new Promise<Blob>((resolve, reject) => {
        canvas.toBlob((blob) => blob && blob.type === "image/webp" ? resolve(blob) : reject(new Error("Browser gagal membuat WebP. Perbarui Samsung Internet atau gunakan Chrome terbaru.")), "image/webp", quality);
      });
      let output: Blob | null = null;
      if (stickerAnimated) {
        const frameCount = 8;
        for (const quality of [0.58, 0.46, 0.36, 0.28]) {
          const frames: Uint8Array[] = [];
          for (let index = 0; index < frameCount; index += 1) {
            const canvas = document.createElement("canvas"); canvas.width = 512; canvas.height = 512;
            drawSticker(canvas, index / frameCount);
            frames.push(new Uint8Array(await (await canvasBlob(canvas, quality)).arrayBuffer()));
          }
          const animated = muxAnimatedWebP(frames, 512, 512, 120);
          if (animated.byteLength <= 500 * 1024) {
            const frameBytes = animated.buffer.slice(animated.byteOffset, animated.byteOffset + animated.byteLength) as ArrayBuffer;
            output = new Blob([frameBytes], { type: "image/webp" });
            break;
          }
        }
        if (!output) throw new Error("Animasi melewati batas 500 KB. Pilih Static atau unggah gambar yang lebih sederhana.");
        if (output.size > 500 * 1024) throw new Error("File animasi melampaui 500 KB.");
      } else {
        for (const quality of [0.82, 0.72, 0.62, 0.52, 0.42, 0.32]) {
          const canvas = document.createElement("canvas"); canvas.width = 512; canvas.height = 512;
          drawSticker(canvas);
          const candidate = await canvasBlob(canvas, quality);
          if (candidate.size <= 100 * 1024) { output = candidate; break; }
        }
        if (!output) throw new Error("Gambar tidak bisa dipadatkan hingga batas 100 KB. Coba gambar yang lebih sederhana.");
      }
      const nextUrl = URL.createObjectURL(output);
      setStickerOutputUrl(nextUrl);
      setStickerOutputName(stickerAnimated ? "vulkanx-animated-sticker.webp" : "vulkanx-sticker.webp");
      notify(`Sticker WebP siap · ${(output.size / 1024).toFixed(1)} KB · 512×512.`);
    } catch (error) {
      const message = error instanceof Error ? error.message : "Sticker export gagal.";
      notify(message);
      addLog("error", `Sticker export failed: ${message}`);
    } finally {
      if (temporarySourceUrl) URL.revokeObjectURL(temporarySourceUrl);
      setStickerBusyExport(false);
    }
  };

  const addStickerToPack = async () => {
    if (!stickerOutputUrl) return;
    if (stickerPackItems.length >= 30) { notify("Satu paket maksimal 30 sticker."); return; }
    if (stickerPackItems.length && stickerPackItems[0].animated !== stickerAnimated) { notify("Satu paket tidak boleh mencampur sticker statis dan animasi. Buat paket terpisah."); return; }
    try {
      const response = await fetch(stickerOutputUrl);
      const blob = await response.blob();
      const maxBytes = stickerAnimated ? 500 * 1024 : 100 * 1024;
      if (blob.type !== "image/webp" || blob.size > maxBytes) throw new Error("File WebP tidak memenuhi batas ukuran paket.");
      const nextNumber = stickerPackItems.reduce((maximum, item) => Math.max(maximum, Number(item.fileName.match(/sticker_(\d+)/)?.[1] || 0)), 0) + 1;
      const fileName = `sticker_${String(nextNumber).padStart(2, "0")}.webp`;
      setStickerPackItems((current) => [...current, { id: makeId(), fileName, blob, animated: stickerAnimated, size: blob.size }]);
      notify(`${fileName} ditambahkan ke paket (${stickerPackItems.length + 1}/30).`);
    } catch (error) { notify(error instanceof Error ? error.message : "Sticker gagal dimasukkan ke paket."); }
  };

  const exportStickerPack = async () => {
    if (stickerPackBusy) return;
    const assetError = validateStickerPackAssets(stickerPackItems);
    if (assetError) { notify(assetError); return; }
    const animated = stickerPackItems[0].animated;
    setStickerPackBusy(true);
    try {
      const zip = new JSZip();
      const packFolder = zip.folder("1");
      if (!packFolder) throw new Error("Folder paket tidak dapat dibuat.");
      for (const item of stickerPackItems) packFolder.file(item.fileName, item.blob);
      const trayImage = new Image();
      const firstUrl = URL.createObjectURL(stickerPackItems[0].blob);
      try {
        trayImage.src = firstUrl;
        await new Promise<void>((resolve, reject) => {
          if (trayImage.complete && trayImage.naturalWidth > 0) { resolve(); return; }
          trayImage.onload = () => resolve();
          trayImage.onerror = () => reject(new Error("Sticker pertama tidak dapat dipakai sebagai tray icon."));
        });
        const trayCanvas = document.createElement("canvas"); trayCanvas.width = 96; trayCanvas.height = 96;
        const trayContext = trayCanvas.getContext("2d");
        if (!trayContext) throw new Error("Canvas tray icon tidak tersedia.");
        trayContext.clearRect(0, 0, 96, 96);
        const scale = Math.min(82 / trayImage.naturalWidth, 82 / trayImage.naturalHeight);
        const width = trayImage.naturalWidth * scale;
        const height = trayImage.naturalHeight * scale;
        trayContext.drawImage(trayImage, (96 - width) / 2, (96 - height) / 2, width, height);
        const trayBlob = await new Promise<Blob>((resolve, reject) => trayCanvas.toBlob((blob) => blob ? resolve(blob) : reject(new Error("Gagal membuat tray icon PNG.")), "image/png"));
        if (trayBlob.size > 50 * 1024) throw new Error("Tray icon melebihi batas 50 KB.");
        packFolder.file("tray.png", trayBlob);
      } finally { URL.revokeObjectURL(firstUrl); }

      const safeName = stickerPackName.trim().slice(0, 40) || "IMZYY Sticker Pack";
      const safePublisher = stickerPackPublisher.trim().slice(0, 40) || "IMZYY";
      const identifier = `com.imzyy.vulkanx.${Date.now().toString(36)}`;
      const contents = buildStickerPackManifest({
        identifier, name: safeName, publisher: safePublisher, animated, items: stickerPackItems
      });
      packFolder.file("contents.json", JSON.stringify(contents, null, 2));
      zip.file("README-ID.txt", [
        "VULKANX / IMZYY WHATSAPP STICKER PACK ASSETS", "",
        `Nama paket: ${safeName}`, `Publisher: ${safePublisher}`, `Jenis: ${animated ? "Animated WebP" : "Static WebP"}`,
        `Jumlah sticker: ${stickerPackItems.length}`, "", "STRUKTUR:",
        "1/contents.json", "1/tray.png", ...stickerPackItems.map((item) => `1/${item.fileName}`), "",
        "Catatan instalasi:",
        "File ini adalah paket aset/metadata untuk aplikasi Android sticker pack. Browser tidak dapat mendaftarkan sticker pack langsung ke WhatsApp.",
        "Untuk pemasangan ke WhatsApp, impor folder '1' ke aplikasi Android sticker pack yang mendukung format WhatsApp contents.json / ContentProvider, lalu tekan Add to WhatsApp.",
        "Semua sticker dalam satu paket harus memiliki tipe yang sama. Pastikan tiap sticker sesuai ukuran maksimum platform WhatsApp."
      ].join("\n"));
      const blob = await zip.generateAsync({ type: "blob", compression: "DEFLATE", compressionOptions: { level: 5 } });
      downloadBlob(blob, `${safeName.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "imzyy-stickers"}-whatsapp-assets.zip`);
      addLog("success", `Sticker pack assets exported · ${stickerPackItems.length} stickers`);
      notify(`Paket aset siap · ${stickerPackItems.length} sticker. Impor ZIP ini melalui aplikasi Android sticker pack.`);
    } catch (error) {
      notify(error instanceof Error ? error.message : "Paket sticker gagal diekspor.");
      addLog("error", "Sticker pack export failed");
    } finally { setStickerPackBusy(false); }
  };
  const shareSticker = async () => {
    if (!stickerOutputUrl) return;
    const response = await fetch(stickerOutputUrl);
    const blob = await response.blob();
    const file = new File([blob], stickerOutputName, { type: "image/webp" });
    if (navigator.share && navigator.canShare?.({ files: [file] })) {
      try { await navigator.share({ files: [file], title: "VULKANX WhatsApp Sticker" }); return; }
      catch { /* User can still download the WebP below. */ }
    }
    downloadBlob(blob, stickerOutputName);
  };

  const shareStickerAudio = async () => {
    if (!stickerAudioFile) return;
    if (navigator.share && navigator.canShare?.({ files: [stickerAudioFile] })) {
      try { await navigator.share({ files: [stickerAudioFile], title: "Sticker audio" }); return; }
      catch { /* Fall through to download. */ }
    }
    downloadBlob(stickerAudioFile, stickerAudioFile.name);
  };

  const downloadActiveGeneratedFile = () => {
    if (!activeGeneratedFile) return;
    const filename = activeGeneratedFile.path.split("/").pop() || "generated-source.txt";
    downloadBlob(new Blob([activeGeneratedFile.content], { type: "text/plain;charset=utf-8" }), filename);
  };

  const saveMemory = () => {
    if (memoryTitle.trim().length < 2 || memoryDraft.trim().length < 3) { notify("Isi judul dan konten memory terlebih dahulu."); return; }
    setMemoryEntries((current) => [{ id: makeId(), title: memoryTitle.trim(), content: memoryDraft.trim(), type: memoryType, createdAt: Date.now() }, ...current].slice(0, 100));
    setMemoryTitle(""); setMemoryDraft(""); notify("Memory disimpan pada IndexedDB perangkat ini.");
  };

  const loginAdmin = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault(); setLoginBusy(true);
    try {
      const response = await fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: loginUser, password: loginPassword }) });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "Login ditolak.");
      setAdminAuthenticated(true); setAdminUsername(data.username || loginUser); setShowLogin(false); setLoginPassword(""); setView("admin"); void refreshSystemHealth();
      addLog("success", "Admin sign-in berhasil"); notify("Admin session aktif selama 8 jam.");
    } catch (error) { notify(error instanceof Error ? error.message : "Login gagal."); }
    finally { setLoginBusy(false); }
  };

  const logoutAdmin = async () => {
    await fetch("/api/auth/logout", { method: "POST" }).catch(() => undefined);
    setAdminAuthenticated(false); setAdminUsername(""); addLog("info", "Admin logout"); setView("home");
  };

  const refreshSystemHealth = async () => {
    try {
      const response = await fetch("/api/health", { cache: "no-store" });
      const data = await response.json(); setSystemHealth(data); setAdminStateEnabled(Boolean(data.sharedStorageConfigured));
      addLog("success", "System health refreshed");
    } catch (error) { notify(error instanceof Error ? error.message : "Health check gagal."); }
  };

  const runModelHealth = async () => {
    const previous = adminSection; setAdminSection("Model Health");
    try {
      const checks = await Promise.allSettled(models.slice(0, 3).map(async (item) => {
        const response = await fetch("/api/ai", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ model: item.id, message: "Balas tepat dengan kata: ONLINE" }) });
        const data = await response.json();
        if (!response.ok) throw new Error(data.error || "Offline");
        return { name: item.name, status: "Online", response: String(data.text).slice(0, 90) };
      }));
      const summary = checks.map((result, index) => result.status === "fulfilled" ? `${result.value.name}: ONLINE` : `${models[index].name}: ERROR`).join(" · ");
      addLog("info", `Model health test selesai: ${summary}`);
      notify(summary);
    } finally { setAdminSection(previous); }
  };

  const generateSkillDraft = async () => {
    if (skillsBuilderName.trim().length < 3 || skillsBuilderBusy) { notify("Isi nama atau topik skill terlebih dahulu."); return; }
    setSkillsBuilderBusy(true);
    try {
      const response = await fetch("/api/ai", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          model: "vulkanx",
          message: `Buat spesifikasi IMZYY Source Skill berdasarkan nama: ${skillsBuilderName.trim()} dan konteks: ${skillsBuilderDesc.trim() || "Tentukan kegunaannya secara profesional."}. Kembalikan JSON valid saja dengan properti description, instructions, example. Instruksi harus spesifik, memiliki workflow, standar output, batasan keamanan, dan tidak meminta eksekusi kode pada server. description maksimal 180 karakter; example satu contoh singkat.`
        })
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "AI Skill Builder gagal.");
      const raw = String(data.text || "").trim();
      const cleaned = raw.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "");
      const first = cleaned.indexOf("{");
      const last = cleaned.lastIndexOf("}");
      const spec = JSON.parse(first >= 0 && last > first ? cleaned.slice(first, last + 1) : cleaned) as { description?: unknown; instructions?: unknown; example?: unknown };
      if (typeof spec.instructions !== "string" || spec.instructions.length < 10) throw new Error("Output AI tidak memuat instruksi skill yang valid.");
      setSkillsBuilderDesc(typeof spec.description === "string" ? spec.description.slice(0, 180) : skillsBuilderDesc);
      setSkillsBuilderInstructions(spec.instructions.slice(0, 5_000));
      setApiCalls((current) => current + 1);
      if (typeof spec.example === "string") notify("Draf skill dibuat. Periksa instruksi lalu publikasikan.");
      addLog("success", `AI Skill Builder · draft ${skillsBuilderName.trim()}`);
    } catch (error) {
      const message = error instanceof Error ? error.message : "AI Skill Builder gagal.";
      notify(message); addLog("error", `Skill Builder failed: ${message}`);
    } finally { setSkillsBuilderBusy(false); }
  };

  const publishSkill = () => {
    if (skillsBuilderName.trim().length < 3 || skillsBuilderInstructions.trim().length < 10) { notify("Nama dan instruksi skill harus dilengkapi."); return; }
    const id = `custom-${makeId()}`;
    const skill: Skill = { id, name: skillsBuilderName.trim(), category: "Custom", description: skillsBuilderDesc.trim() || "Custom skill by admin.", instructions: skillsBuilderInstructions.trim(), permissions: ["generate-code", "read-project-context"], example: "Ikuti instruksi skill untuk tugas yang relevan." };
    setSkills((current) => [skill, ...current]); setSkillsBuilderName(""); setSkillsBuilderDesc(""); setSkillsBuilderInstructions("");
    notify("Skill dipublikasikan ke marketplace lokal. Skill tidak dapat mengeksekusi kode server."); addLog("success", `Skill published · ${skill.name}`);
  };

  const saveAdminSnapshot = async () => {
    try {
      const response = await fetch("/api/admin/state", { method: "PUT", headers: { "content-type": "application/json" }, body: JSON.stringify({ version: 1, savedAt: new Date().toISOString(), preferences: { autoMemory, appearanceGlow, activeModel: model }, skillCatalog: skills, counts: { memories: memoryEntries.length, chats: messages.length } }) });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "Snapshot storage is not configured.");
      setAdminStorageMessage("Admin settings snapshot saved to private Vercel Blob.");
      notify("Admin snapshot tersimpan di private storage.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "Snapshot gagal disimpan.";
      setAdminStorageMessage(message); notify(message);
    }
  };

  const exportBackup = async () => {
    const zip = new JSZip();
    const keys = ["history", "skills", "memories", "images", "logs", "apiCalls", "autoMemory", "appearanceGlow"];
    for (const key of keys) zip.file(`${key}.json`, JSON.stringify(await readLocal(key, null), null, 2));
    zip.file("README.txt", "VULKANX AGEN local workspace backup. Contains local browser records only. Server secrets are never included.");
    const blob = await zip.generateAsync({ type: "blob", compression: "DEFLATE" });
    downloadBlob(blob, `vulkanx-backup-${new Date().toISOString().slice(0, 10)}.zip`);
  };

  const clearHistory = () => {
    setMessages([]); void writeLocal("history", []); notify("Conversation history lokal dibersihkan.");
  };
  const clearMemories = () => {
    setMemoryEntries([]); void writeLocal("memories", []); notify("Semua memory lokal dihapus.");
  };

  const navigate = (nextView: View) => {
    if (nextView === "admin" && !adminAuthenticated) { setShowLogin(true); return; }
    setView(nextView);
    if (nextView === "admin") void refreshSystemHealth();
  };

  const renderAdminContent = () => {
    const standardInfo = (items: string[]) => <div className="admin-list">{items.map((item) => <div className="admin-row" key={item}><div><strong>{item}</strong><small>{adminDescriptions[adminSection] || "Konfigurasi workspace"}</small></div><span className="chip">Informational</span></div>)}</div>;
    if (adminSection === "Overview") return <>
      <div className="metric-grid" style={{ marginBottom: 16 }}>
        <Metric icon={Activity} value="Online" label="Application runtime" />
        <Metric icon={Zap} value={String(apiCalls)} label="API calls · this browser" />
        <Metric icon={Layers3} value={String(skills.length)} label="Available skills" />
        <Metric icon={Database} value={String(memoryEntries.length)} label="Local memories" />
      </div>
      <div className="glass-card pad"><div className="card-title">System readiness</div><div className="card-subtitle">Status endpoint membaca environment deployment. Refresh untuk mengambil kondisi terbaru.</div><div className="admin-list" style={{ marginTop: 12 }}>{[
        ["Admin bootstrap", String(Boolean(systemHealth?.adminBootstrapConfigured))], ["Private Blob", String(Boolean(systemHealth?.sharedStorageConfigured))], ["AI gateway proxy", "Ready · network check on request"], ["Browser IndexedDB", "Local-first storage"]
      ].map(([label, value]) => <div className="admin-row" key={label}><strong>{label}</strong><span className="chip">{value === "true" ? "Ready" : value}</span></div>)}</div><button className="secondary-btn" style={{ marginTop: 13 }} onClick={refreshSystemHealth}><RefreshCw size={13} /> Refresh system health</button></div>
    </>;
    if (adminSection === "AI Models") return <>
      <div className="model-admin-list">{models.map((item) => <button className={`model-admin-row ${model === item.id ? "active" : ""}`} key={item.id} onClick={() => setModel(item.id)}><span className="engine-choice-icon"><item.icon size={18} /></span><span><strong>{item.name}</strong><small>{item.detail}</small></span><span className="model-admin-state">{model === item.id ? "DEFAULT" : "SELECT"}</span></button>)}</div>
      <p className="card-subtitle" style={{ marginTop: 13 }}>Vulkano dan Terracortex saat ini diarahkan ke endpoint upstream yang sama dengan instruksi review berbeda. Triple Brainer menjalankan multi-pass pada konfigurasi tersebut, bukan tiga provider independen. API key tidak ditampilkan di browser.</p>
    </>;
    if (adminSection === "Model Health") return <div className="glass-card pad"><div className="card-title">Gateway health check</div><p className="card-subtitle">Uji endpoint dengan permintaan singkat. Tiap pemanggilan dihitung dalam kuota API.</p><button className="primary-btn" style={{ marginTop: 14 }} onClick={runModelHealth}><Activity size={14} /> Run model checks</button><div className="card-subtitle" style={{ marginTop: 12 }}>Terakhir dicek: pilih tombol di atas untuk tes live.</div></div>;
    if (adminSection === "API Manager") return <>{standardInfo(["Vulkanx text generation route", "Vulkano review route", "Terracortex review route", "Manual URL reader (no search API)", "Image generation route", "Project inspection route"])}<p className="card-subtitle" style={{ marginTop: 10 }}>URL upstream tidak ditampilkan pada client bundle. Edit base URL dan integrasi hanya melalui environment server dan kode backend.</p><div className="glass-card pad" style={{ marginTop: 13 }}><div className="card-title">Private admin snapshot</div><p className="card-subtitle">{adminStateEnabled ? "Private Blob terdeteksi pada environment deployment." : "Private Blob belum terdeteksi. Snapshot lintas deployment tidak tersedia; preferensi tetap lokal."}</p><button className="secondary-btn" style={{ marginTop: 12 }} onClick={() => void saveAdminSnapshot()}><Database size={13} /> Save admin snapshot</button>{adminStorageMessage && <p className="card-subtitle" style={{ marginTop: 9 }}>{adminStorageMessage}</p>}</div></>;
    if (adminSection === "Triple Brainer") return <div className="glass-card pad"><div className="card-title">Multi-pass synthesis</div><p className="card-subtitle">Tiga analisis berjalan paralel. Endpoint Vulkano dan Terracortex identik sesuai input spesifikasi, sehingga sistem memberi instruksi review berbeda, lalu meminta model sintesis menyatukan kesepakatan, konflik, dan ketidakpastian.</p><button className="secondary-btn" style={{ marginTop: 13 }} onClick={() => { setModel("triple"); setView("chat"); }}>Open Triple Brainer <ArrowUpRight size={13} /></button></div>;
    if (adminSection === "Manual Web Research") return <div className="glass-card pad"><div className="card-title">Manual source reader</div><p className="card-subtitle">Cari menggunakan kata kunci melalui HTML DuckDuckGo/Bing tanpa search API key. Jika mesin pencari membatasi scraping, tempel URL publik untuk membaca konten dan metadata halaman.</p><button className="secondary-btn" style={{ marginTop: 13 }} onClick={() => setView("search")}>Open Web Research <ArrowUpRight size={13} /></button></div>;
    if (adminSection === "Image Studio") return <div className="glass-card pad"><div className="card-title">Image generation service</div><p className="card-subtitle">Generator menggunakan endpoint yang ditentukan. Riwayat gambar tersimpan pada IndexedDB lokal browser ini.</p><button className="secondary-btn" style={{ marginTop: 13 }} onClick={() => setView("image")}>Open Image Studio <ArrowUpRight size={13} /></button></div>;
    if (adminSection === "Skills Builder") return <div className="glass-card pad"><div className="card-title">Create a new skill</div><p className="card-subtitle">Skills adalah paket instruksi dan permission metadata, bukan plugin executable.</p><div style={{ display: "grid", gap: 11, marginTop: 14 }}><label><span className="label-text">Skill name</span><input className="field" value={skillsBuilderName} onChange={(event) => setSkillsBuilderName(event.target.value)} placeholder="e.g. Kotlin Reviewer" /></label><label><span className="label-text">Description</span><input className="field" value={skillsBuilderDesc} onChange={(event) => setSkillsBuilderDesc(event.target.value)} placeholder="What this skill helps with" /></label><label><span className="label-text">Instructions</span><textarea className="textarea-field" value={skillsBuilderInstructions} onChange={(event) => setSkillsBuilderInstructions(event.target.value)} placeholder="Define scope, workflow, output format, and guardrails..." /></label><div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}><button className="secondary-btn" disabled={skillsBuilderBusy || skillsBuilderName.trim().length < 3} onClick={() => void generateSkillDraft()}>{skillsBuilderBusy ? <RefreshCw size={13} className="spin" /> : <Sparkles size={13} />}{skillsBuilderBusy ? "Drafting..." : "Generate with AI"}</button><button className="primary-btn" onClick={publishSkill}><Plus size={14} /> Publish skill</button></div></div></div>;
    if (["Plugin Manager", "Skills Marketplace"].includes(adminSection)) return <div className="admin-list">{skills.map((skill) => <div className="admin-row" key={skill.id}><div><strong>{skill.name}</strong><small>{skill.category} · {skill.permissions.join(", ")}</small></div><button className="secondary-btn" onClick={() => setSkills((current) => current.filter((item) => item.id !== skill.id))} disabled={DEFAULT_SKILLS.some((item) => item.id === skill.id)}><Trash2 size={12} /> Remove</button></div>)}</div>;
    if (adminSection === "Memory Control") return <div className="glass-card pad"><div className="row" style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 12 }}><div><div className="card-title">Memory status</div><div className="card-subtitle">{memoryEntries.length} records · local IndexedDB</div></div><button className="secondary-btn danger-btn" onClick={clearMemories}><Trash2 size={13} /> Clear memories</button></div><button className="secondary-btn" style={{ marginTop: 13 }} onClick={() => setView("memory")}>Open Memory Center <ArrowUpRight size={13} /></button></div>;
    if (adminSection === "Authentication" || adminSection === "Session Manager") return <div className="glass-card pad"><div className="row" style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 12 }}><div><div className="card-title">Authenticated administrator</div><div className="card-subtitle">{adminUsername} · session expires within 8 hours</div></div><span className="chip green"><LockKeyhole size={12} /> Active</span></div><p className="card-subtitle" style={{ marginTop: 12 }}>Cookie HttpOnly · Secure on production · SameSite Strict · bcrypt verification · brute-force limiter per function instance.</p><button className="secondary-btn danger-btn" style={{ marginTop: 12 }} onClick={logoutAdmin}><LogOut size={13} /> End this session</button></div>;
    if (adminSection === "Chat Management") return <div className="glass-card pad"><div className="card-title">Conversation data</div><p className="card-subtitle">{messages.length} messages on this browser.</p><div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginTop: 13 }}><button className="secondary-btn" onClick={() => downloadBlob(new Blob([JSON.stringify(messages, null, 2)], { type: "application/json" }), "vulkanx-chat-history.json")}><Download size={13} /> Export history</button><button className="secondary-btn danger-btn" onClick={clearHistory}><Trash2 size={13} /> Clear history</button></div></div>;
    if (adminSection === "Usage Analytics") return <>{standardInfo([`${apiCalls} API calls in this browser`, `${messages.length} chat messages`, `${images.length} generated image links`, `${projectFiles.length} current project text files`])}<p className="card-subtitle" style={{ marginTop: 10 }}>Data ini bersifat lokal dan tidak mewakili seluruh pengunjung website.</p></>;
    if (adminSection === "Performance Monitor") return <>{standardInfo([`Client capability: ${performanceInfo}`, "Motion: CSS respects prefers-reduced-motion", "Animation target: adaptive 60–90 FPS (not guaranteed)"])} </>;
    if (adminSection === "System Health") return <div className="glass-card pad"><div className="card-title">System health</div><pre className="project-report" style={{ marginTop: 12 }}>{systemHealth ? JSON.stringify(systemHealth, null, 2) : "Belum ada data. Tekan refresh untuk memeriksa."}</pre><button className="secondary-btn" style={{ marginTop: 12 }} onClick={refreshSystemHealth}><RefreshCw size={13} /> Refresh</button></div>;
    if (adminSection === "Backup Center") return <div className="glass-card pad"><div className="card-title">Local workspace backup</div><p className="card-subtitle">Ekspor riwayat, memory, skills, logs, dan indeks image menjadi ZIP. Secret deployment tidak pernah dimasukkan.</p><button className="primary-btn" style={{ marginTop: 13 }} onClick={exportBackup}><Download size={14} /> Export workspace ZIP</button></div>;
    if (adminSection === "Appearance") return <div className="glass-card pad"><div className="card-title">Visual preferences</div><div className="admin-row" style={{ marginTop: 12 }}><div><strong>Atmospheric glow</strong><small>Accent light in dashboard panels</small></div><button className={`toggle ${appearanceGlow ? "on" : ""}`} onClick={() => setAppearanceGlow((value) => !value)} aria-label="Toggle atmospheric glow" /></div><div className="admin-row" style={{ marginTop: 8 }}><div><strong>Reduced motion awareness</strong><small>CSS honours device accessibility preferences</small></div><span className="chip green">Enabled</span></div></div>;
    if (adminSection === "Website Settings") return <div className="glass-card pad"><div className="card-title">Workspace preferences</div><div className="admin-row" style={{ marginTop: 12 }}><div><strong>Auto Memory</strong><small>Store recent project context locally when detected</small></div><button className={`toggle ${autoMemory ? "on" : ""}`} onClick={() => setAutoMemory((value) => !value)} aria-label="Toggle Auto Memory" /></div><div className="admin-row" style={{ marginTop: 8 }}><div><strong>Interface sound</strong><small>Subtle audio feedback on menu and button clicks</small></div><button className={`toggle ${soundEffects ? "on" : ""}`} onClick={() => setSoundEffects((value) => !value)} aria-label="Toggle sound effects" /></div><div className="admin-row" style={{ marginTop: 8 }}><div><strong>Active default model</strong><small>Selection for current chat session</small></div><span className="chip">{activeModel.name}</span></div></div>;
    if (adminSection === "Maintenance Mode") return <div className="glass-card pad"><div className="card-title">Global maintenance mode</div><p className="card-subtitle">Mode global sengaja tidak diberi toggle palsu. Untuk mengaktifkannya, set MAINTENANCE_MODE di deployment dan tambahkan guard server-side pada route aplikasi.</p><span className="chip">Not enabled · server controlled</span></div>;
    if (adminSection === "Security Center") return <div className="admin-list">{["Admin only login · no public registration", "bcrypt password hash from environment", "HttpOnly + SameSite Strict cookie", "Input validation on server routes", "Upload path traversal protection", "Upload text-size and entry-count limits", "Uploaded source never executed", "Project rebuild operates on ZIP copy", "Private Blob support for server snapshots", "AI/search/image calls are rate-limited per instance"].map((item) => <div className="admin-row" key={item}><strong>{item}</strong><CheckCircle2 size={14} color="#c8ced4" /></div>)}</div>;
    if (adminSection === "Error Logs" || adminSection === "API Logs" || adminSection === "Admin Activity") {
      const filtered = logs.filter((entry) => adminSection === "Error Logs" ? entry.type === "error" : adminSection === "API Logs" ? /AI|search|Image|API|scan|rebuild/i.test(entry.message) : true);
      return <div className="admin-list">{filtered.length ? filtered.map((entry) => <div className="admin-row" key={entry.id}><div><strong>{entry.message}</strong><small>{shortDate(entry.createdAt)}</small></div><span className={`chip ${entry.type === "error" ? "" : "green"}`}>{entry.type}</span></div>) : <div className="empty-state">Belum ada log untuk kategori ini.</div>}</div>;
    }
    if (adminSection === "Project Manager" || adminSection === "File Manager") return <div className="glass-card pad"><div className="card-title">Current workspace files</div><div className="card-subtitle">{projectName || "No project selected"} · {projectFiles.length} text files · {projectPatches.length} proposed patches</div><button className="secondary-btn" style={{ marginTop: 13 }} onClick={() => setView("project")}>Open Project Scan <ArrowUpRight size={13} /></button></div>;
    if (adminSection === "User Management" || adminSection === "Access Control") return <div className="glass-card pad"><div className="card-title">Single-owner access model</div><p className="card-subtitle">Public account registration is not implemented. Admin access comes only from server environment bootstrap. User/plugin permissions are not simulated as registered accounts.</p><span className="chip green" style={{ marginTop: 12 }}>Public admin registration disabled</span></div>;
    return <div className="glass-card pad"><div className="card-title">{adminSection}</div><p className="card-subtitle">{adminDescriptions[adminSection]}</p><div className="admin-row" style={{ marginTop: 14 }}><strong>Product</strong><span className="chip">VULKANX AGEN 1.6.0</span></div><div className="admin-row" style={{ marginTop: 8 }}><strong>Developer</strong><span className="chip">Imzyy</span></div><div className="admin-row" style={{ marginTop: 8 }}><strong>Storage mode</strong><span className="chip">Local-first + optional private Blob</span></div></div>;
  };

  return <>
    <AnimatePresence>
      {intro && <motion.div className="intro-screen" initial={{ opacity: 1 }} exit={{ opacity: 0, filter: "blur(8px)" }} transition={{ duration: .7, ease: [0.22, 1, 0.36, 1] }}>
        <div className="intro-grid" aria-hidden="true" />
        <div className="intro-topline"><span>IMZYY / ORIGINAL PROJECT</span><span>VULKANX INTELLIGENCE · 001</span></div>
        <div className="intro-core intro-core-impact">
          <div className="intro-index"><span>STARTUP SEQUENCE</span><span>IMZYY SYSTEM / 01</span></div>
          <div className="intro-impact-stage">
            <motion.h1 className="intro-wordmark intro-wordmark-impact" initial={{ x: "-125vw", opacity: 0, filter: "blur(12px)" }} animate={{ x: 0, opacity: 1, filter: "blur(0px)" }} transition={{ duration: 1.22, delay: .18, ease: [0.16, 1, 0.3, 1] }}>
              <span>IMZYY</span><span className="intro-wordmark-outline">PROJECTED</span>
            </motion.h1>
            <motion.svg className="intro-crack-lines" viewBox="0 0 900 210" preserveAspectRatio="none" aria-hidden="true" initial={{ opacity: 0 }} animate={{ opacity: [0, .95, 0] }} transition={{ duration: .9, delay: 1.48, times: [0, .22, 1], ease: "easeOut" }}>
              <motion.path d="M438 8 L424 54 L446 73 L417 105 L437 127 L402 170 L411 202 M438 73 L475 59 L493 28 M417 105 L378 92 L354 54 M437 127 L470 149 L454 190 M402 170 L367 183" fill="none" stroke="rgba(245,248,250,.92)" strokeWidth="2.1" strokeLinecap="square" strokeLinejoin="miter" initial={{ pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ duration: .38, delay: 1.5, ease: "easeOut" }} />
              <motion.path d="M453 14 L469 48 L450 70 L481 99 L462 125 L498 158 M450 70 L418 45 L397 20 M481 99 L518 83 L542 56" fill="none" stroke="rgba(184,194,202,.78)" strokeWidth="1.15" strokeLinecap="square" initial={{ pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ duration: .32, delay: 1.55, ease: "easeOut" }} />
            </motion.svg>
            <motion.div className="intro-impact-flash" initial={{ opacity: 0, scaleX: .15 }} animate={{ opacity: [0, .8, 0], scaleX: [0.15, 1, 1] }} transition={{ duration: .48, delay: 1.48, ease: "easeOut" }} />
          </div>
          <div className="intro-subline"><span className="intro-live-dot" /> VULKANX INTELLIGENCE <span className="intro-subline-separator">/</span> ENGINEERING WORKSPACE</div>
          <div className="intro-progress intro-progress-impact"><motion.span initial={{ scaleX: 0 }} animate={{ scaleX: 1 }} transition={{ duration: 3.15, delay: .2, ease: "linear" }} /></div>
          <div className="intro-footline"><span>INITIALIZING WORKSPACE</span><span>BUILT BY IMZYY</span></div>
        </div>
        <div className="intro-footer"><span>DESIGNED TO BUILD</span><span>VULKANX AGEN · v1.7.0</span></div>
        <div className="intro-scanline" aria-hidden="true" />
      </motion.div>}
    </AnimatePresence>

    <div className={`app-frame ${view === "chat" ? "chat-focus-frame" : ""}`}>
      <aside className="sidebar">
        <div className="brand-row"><div className="brand-mark"><Zap size={22} fill="currentColor" /></div><div><div className="brand-name">VULKANX AGEN</div><div className="brand-sub">INTELLIGENCE 1.5</div></div></div>
        {(["Workspace", "Tools", "Engineering", "Intelligence", "System"] as const).map((group) => {
          const items = mainNavigation.filter((item) => item.group === group);
          if (!items.length) return null;
          return <div key={group}><div className="nav-label">{group}</div><div className="nav-list">{items.map((item) => <button key={item.id} className={`nav-item ${view === item.id ? "active" : ""}`} onClick={() => navigate(item.id)}><item.icon size={16} strokeWidth={1.8} />{item.label}{item.id === "admin" && !adminAuthenticated ? <LockKeyhole size={11} style={{ marginLeft: "auto" }} /> : null}</button>)}</div></div>;
        })}
        <div className="sidebar-spacer" />
        <div className="owner-card"><div className="owner-avatar"><UserRound size={15} /></div><div style={{ minWidth: 0 }}><div className="owner-title">IMZYY WORKSPACE</div><div className="owner-caption">Asisten AI dibuat oleh Imzyy.</div></div></div>
        <div className="sidebar-foot">VULKANX INTELLIGENCE 1.5 · 2026</div>
      </aside>

      <main className="main-stage">
        <header className="topbar">
          <div><div className="eyebrow">IMZYY / VULKANX INTELLIGENCE · v1.7.0</div><div className="top-title">{mainNavigation.find((item) => item.id === view)?.label || "Workspace"}</div></div>
          <div className="top-actions"><span className="status-pill"><span className="status-dot" /> SYSTEM READY</span><button className="icon-button" title="New conversation" onClick={() => { setMessages([]); setView("chat"); }}><Plus size={16} /></button><button className="icon-button" title="AI & workspace settings" onClick={() => setShowEngineSettings(true)}><Settings2 size={16} /></button></div>
        </header>

        <section className={`content-area ${view === "chat" ? "chat-view-shell" : ""}`}>
          <AnimatePresence mode="wait">
            <motion.div key={view} className={`content-scroll ${view === "chat" ? "chat-page" : ""}`} initial={{ opacity: 0, y: 7 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -5 }} transition={{ duration: .32, ease: [0.22, 1, 0.36, 1] }}>
              {view === "home" && <>
                <div className="dashboard-grid">
                  <div className="glass-card hero-card"><div className="hero-kicker">AI WORKSPACE · BY IMZYY</div><div className="hero-title">From idea to <span>working source.</span></div><div className="hero-copy">Coding adalah workflow utama VULKANX. Rancang arsitektur, bangun file proyek, review implementasi, inspeksi ZIP, lalu ekspor source untuk diuji di lingkunganmu.</div><div className="hero-actions"><button className="primary-btn" onClick={() => setView("coding")}><Code2 size={14} /> Open Coding Workspace <ArrowRight size={14} /></button><button className="secondary-btn" onClick={() => setView("chat")}><MessageSquare size={14} /> Open AI workspace</button></div></div>
                  <div className="metric-grid"><Metric icon={BrainCircuit} value="04" label="AI reasoning modes" /><Metric icon={Globe2} value="MANUAL" label="Web source reader" /><Metric icon={FileArchive} value={String(projectFiles.length || 0)} label="Project files loaded" /><Metric icon={Database} value={String(memoryEntries.length)} label="Local memory records" /></div>
                </div>
                <div className="section-row"><div><div className="mini-label">Intelligence layer</div><div className="card-title" style={{ marginTop: 5 }}>Choose your engine</div></div><span className="chip orange">01 / MODELS</span></div>
                <div className="model-grid">{models.map((item) => <button key={item.id} className={`glass-card model-card ${model === item.id ? "selected" : ""}`} onClick={() => { setModel(item.id); setView("chat"); }}><div className="model-symbol"><item.icon size={17} /></div><div className="model-name">{item.name}</div><div className="model-meta">{item.detail}</div></button>)}</div>
                <div className="section-row"><div><div className="mini-label">Build environment</div><div className="card-title" style={{ marginTop: 5 }}>Tools ready for real work</div></div><span className="chip">02 / WORKSPACE</span></div>
                <div className="feature-grid">
                  <FeatureCard icon={Code2} title="Coding Workspace" description="Architect projects, generate real source files, review code, and export ZIP." onClick={() => setView("coding")} />
                  <FeatureCard icon={FolderCode} title="Deep Project Scan" description="Inspect ZIP contents, map modules, and prepare reviewable patches." onClick={() => setView("project")} />
                  <FeatureCard icon={Search} title="Web Intelligence" description="Read manually selected web pages, documentation, repositories, and tutorials." onClick={() => setView("search")} />
                  <FeatureCard icon={ImagePlus} title="Image Studio" description="Generate images and keep a local output history." onClick={() => setView("image")} />
                  <FeatureCard icon={Layers3} title="IMZYY Source Skills" description="Activate safe prompt modules for specialist workflows." onClick={() => setView("skills")} />
                  <FeatureCard icon={Database} title="Memory Center" description="Search, edit, and control local project memory." onClick={() => setView("memory")} />
                </div>
                <div className="section-row"><div className="card-subtitle">Platform: Next.js 16 · TypeScript · Tailwind CSS · Framer Motion · Vercel</div><div className="card-subtitle">Asisten AI dibuat oleh Imzyy.</div></div>
              </>}

              {view === "chat" && <>
                <div className="chat-layout">
                  <div className="chat-toolbar"><div className="chat-toolbar-left"><span className="conversation-mark"><span className="status-dot" /> PRIVATE CONVERSATION</span>{activeSkillData && <span className="chip"><Layers3 size={11} /> {activeSkillData.name}</span>}</div><button className="secondary-btn" onClick={clearHistory}><Trash2 size={12} /><span>Clear</span></button></div>
                  <div className="chat-messages">
                    {messages.map((message) => <div className={`chat-message ${message.role}`} key={message.id}><div className="message-avatar">{message.role === "user" ? <UserRound size={14} /> : <Zap size={14} />}</div><div><div className="message-meta">{message.role === "user" ? "YOU" : message.model || "VULKANX"} · {formatTime(message.createdAt)}</div><div className="message-bubble">{message.role === "assistant" ? <TypewriterText id={message.id} text={message.content} active={typingMessageId === message.id} onDone={finishTyping} /> : message.content}{message.attachments?.length ? <div style={{ display: "flex", flexWrap: "wrap", gap: 5, marginTop: 10 }}>{message.attachments.map((name) => <span className="attachment-chip" key={name}><Paperclip size={10} />{name}</span>)}</div> : null}</div>{message.role === "assistant" && <button className="icon-button" style={{ width: 27, height: 27, marginTop: 6 }} title="Copy answer" onClick={() => { void navigator.clipboard.writeText(message.content); notify("Jawaban disalin."); }}><Command size={12} /></button>}</div></div>)}
                    {chatBusy && <div className="chat-message"><div className="message-avatar"><Zap size={14} /></div><div><div className="message-meta">VULKANX IS THINKING</div><div className="message-bubble"><span style={{ color: "#d7dce1" }}>Processing request</span><span className="pulse-dots"> ···</span></div></div></div>}
                    {!messages.length && <div className="empty-state">New conversation ready. Select an engine and ask your first question.</div>}
                  </div>
                  {attachments.length > 0 && <div className="chat-attachment-strip" style={{ display: "flex", flexWrap: "wrap", gap: 7, marginBottom: 9 }}>{attachments.map((attachment, index) => <div className="attachment-chip" key={`${attachment.name}-${index}`}>{attachment.kind === "image" ? <FileImage size={12} /> : <FileText size={12} />}{attachment.name}<button onClick={() => setAttachments((current) => current.filter((_, i) => i !== index))} style={{ background: "transparent", color: "#8c8f93", border: 0, padding: 0 }}><X size={11} /></button></div>)}</div>}
                  <div className="chat-composer"><textarea className="composer-textarea" value={input} onChange={(event) => setInput(event.target.value)} onKeyDown={(event) => { if (event.key === "Enter" && !event.shiftKey) { event.preventDefault(); void sendMessage(); } }} placeholder="Message Vulkanx Agen..." /><div className="composer-bottom"><div className="composer-tools"><input ref={chatFileInput} type="file" multiple accept="image/*,.pdf,.docx,.txt,.md,.mdx,.json,.xml,.csv,.zip,.js,.ts,.tsx,.jsx,.py,.java,.kt,.go,.rs,.html,.css,.sql,.yaml,.yml,.toml" style={{ display: "none" }} onChange={(event) => void handleChatFiles(event.target.files)} /><button className="icon-button composer-attach-button" title="Attach files or images" aria-label="Attach files or images" onClick={() => chatFileInput.current?.click()}><Paperclip size={15} /></button><label className="composer-engine-control"><activeModel.icon className="composer-engine-icon" size={13} /><span className="sr-only">Choose AI engine</span><select className="composer-engine-select" value={model} onChange={(event) => setModel(event.target.value as ModelId)} aria-label="Choose AI engine">{models.map((item) => <option value={item.id} key={item.id}>{item.name}</option>)}</select><ChevronDown size={12} /></label></div><button className="primary-btn composer-send-button" disabled={chatBusy || (!input.trim() && !attachments.length)} onClick={() => void sendMessage()}><Send size={14} /><span className="composer-send-label">Send</span><ArrowUpRight className="composer-send-arrow" size={13} /></button></div></div>
                  {attachments.some((item) => item.kind === "image") && <div className="upload-warning">Gambar dapat dipratinjau, tetapi gateway teks yang diberikan belum memiliki parameter vision/image upload yang terverifikasi. AI tidak akan mengarang isi gambar.</div>}
                </div>
              </>}

              {view === "search" && <>
                <div className="view-heading"><div><div className="eyebrow">WEB DISCOVERY / SOURCE READER</div><div className="view-title">Web Research<span style={{ color: "var(--orange)" }}>.</span></div><div className="view-desc">Cari dengan kata kunci langsung di sini, atau tempel URL untuk membaca satu halaman. Isi halaman dibuka di Research Desk tanpa harus berpindah tab.</div></div><span className="chip"><Globe2 size={12} /> HTML SEARCH</span></div>
                <div className="research-layout">
                  <section className="research-control">
                    <div className="research-control-top"><div><div className="mini-label">01 / WEB INPUT</div><div className="card-title" style={{ marginTop: 5 }}>Search or inspect</div></div><span className="chip">NO API KEY</span></div>
                    <p className="card-subtitle">Masukkan kata kunci seperti “Android Vulkan renderer” atau URL lengkap seperti https://example.com/article. Kata kunci dicari lewat halaman HTML publik; URL dibaca langsung.</p>
                    <label className="research-url-label"><span className="label-text">Keyword or website URL</span><input className="field research-url-field" value={searchQuery} onChange={(event) => setSearchQuery(event.target.value)} onKeyDown={(event) => { if (event.key === "Enter") void runSearch(); }} placeholder="Cari website / artikel atau tempel URL..." inputMode="search" autoCapitalize="none" autoCorrect="off" /></label>
                    <button className="primary-btn research-run" disabled={searchBusy || searchQuery.trim().length < 3} onClick={() => void runSearch()}>{searchBusy ? <RefreshCw size={14} className="spin" /> : <Search size={14} />}{searchBusy ? (readingUrl ? "Reading page..." : "Searching websites...") : "Search web / Read URL"}</button>
                    <div className="research-process"><div><span>01</span> Keyword discovery</div><div><span>02</span> Read page inline</div><div><span>03</span> Copy / send to AI</div></div>
                    <p className="research-footnote">Tanggal publikasi ditampilkan jika dicantumkan pada metadata halaman. Tanggal registrasi domain berasal dari RDAP, bukan tanggal website pertama dibuat. Mesin pencari dapat membatasi hasil otomatis; tautan pencarian cadangan ditampilkan jika diblokir.</p>
                  </section>
                  <section className="research-results-panel">
                    <div className="research-results-head"><div><div className="mini-label">02 / RESEARCH DESK</div><div className="card-title" style={{ marginTop: 5 }}>Search results & page readings</div></div><span className="chip">{searchHits.length + searchResults.length} ITEMS</span></div>
                    {searchBusy && <div className="research-loading"><span className="research-loader" /><div><strong>{readingUrl ? "Reading website" : "Searching public web pages"}</strong><small>{readingUrl || "Checking DuckDuckGo and Bing HTML result pages."}</small></div></div>}
                    {searchNote && <div className="research-note">{searchNote}</div>}
                    {searchFallbackUrl && <div className="research-note"><a href={searchFallbackUrl} target="_blank" rel="noreferrer">Open fallback search page <ExternalLink size={11} /></a> · Salin hasil URL dari sana lalu tempel kembali di atas untuk membaca isi halaman di sini.</div>}
                    {searchHits.length > 0 && <>
                      <div className="research-results-head" style={{ marginTop: 16 }}><div><div className="mini-label">KEYWORD RESULTS</div><div className="card-title" style={{ marginTop: 4 }}>{searchProvider || "Public web search"}</div></div><span className="chip">{searchHits.length} RESULTS</span></div>
                      <div className="research-source-list">{searchHits.map((hit, index) => <article className="research-source-card" key={`${hit.url}-${index}`}>
                        <div className="research-source-head"><div><div className="research-source-domain">{hit.source}</div><h3>{hit.title}</h3><span className="research-source-url">{hit.url}</span></div><span className="research-index">{String(index + 1).padStart(2, "0")}</span></div>
                        {hit.snippet && <p className="research-description">{hit.snippet}</p>}
                        <div className="research-actions"><button className="secondary-btn" onClick={() => { void copyText(`${hit.title}
${hit.url}
${hit.snippet}`); notify("Judul, link, dan ringkasan hasil pencarian disalin."); }}><Copy size={12} /> Copy result</button><button className="primary-btn" disabled={searchBusy} onClick={() => { setSearchQuery(hit.url); void readSearchSource(hit.url); }}><FileText size={12} /> {readingUrl === hit.url ? "Reading..." : "Read in VULKANX"}</button></div>
                      </article>)}</div>
                    </>}
                    {searchResults.length > 0 && <div className="research-source-list">{searchResults.map((result, index) => <article className="research-source-card" key={`${result.url}-${index}`}>
                      <div className="research-source-head"><div><div className="research-source-domain">{result.source}</div><h3>{result.title}</h3><span className="research-source-url">{result.url}</span></div><span className="research-index">{String(index + 1).padStart(2, "0")}</span></div>
                      {result.description && <p className="research-description">{result.description}</p>}
                      <div className="research-date-grid"><div><span>PAGE PUBLISHED</span><strong>{formatResearchDate(result.publishedAt)}</strong><small>{result.dateNote}</small></div><div><span>DOMAIN REGISTERED</span><strong>{formatResearchDate(result.domainCreatedAt)}</strong><small>{result.domainDateNote}</small></div></div>
                      <div className="research-extract"><div className="research-extract-head"><span>EXTRACTED CONTENT</span><span>{result.content.length.toLocaleString("id-ID")} chars</span></div><p>{result.content}</p></div>
                      <div className="research-actions"><button className="secondary-btn" onClick={() => { void copyText(`${result.title}
${result.url}
${result.description}
Published: ${formatResearchDate(result.publishedAt)}
Domain registered: ${formatResearchDate(result.domainCreatedAt)}

${result.content}`); notify("Informasi website dan isi halaman disalin."); }}><Copy size={12} /> Copy all info</button><button className="secondary-btn" onClick={() => { void copyText(result.url); notify("Link website disalin."); }}><Link2 size={12} /> Copy link</button><button className="primary-btn" onClick={() => { setInput(`Analisis sumber berikut berdasarkan isi yang diekstrak. Pisahkan fakta, opini, dan hal yang belum dapat diverifikasi.\n\nTITLE: ${result.title}\nURL: ${result.url}\nPUBLISHED: ${result.publishedAt || "not disclosed"}\n\nCONTENT:\n${result.content.slice(0, 9000)}`); setView("chat"); notify("Sumber ditambahkan ke draft AI Workspace."); }}><MessageSquare size={12} /> Send to AI</button></div>
                    </article>)}</div>}
                    {!searchBusy && !searchHits.length && !searchResults.length && !searchFallbackUrl && <div className="research-empty"><Globe2 size={25} /><strong>Research desk is ready</strong><span>Ketik kata kunci untuk mencari website atau masukkan URL untuk membaca isi halaman. Hasil dibuka di sini, bukan otomatis membuka tab baru.</span></div>}
                  </section>
                </div>
              </>}
              {view === "image" && <>
                <div className="view-heading"><div><div className="view-title">Image Studio<span style={{ color: "var(--orange)" }}>.</span></div><div className="view-desc">Buat gambar dari prompt dengan endpoint image generator. Hasil dan tautan disimpan pada riwayat lokal perangkat ini.</div></div><span className="chip orange"><WandSparkles size={12} /> GENERATIVE MEDIA</span></div>
                <div className="two-col"><div className="glass-card pad"><div className="card-title">Create an image</div><div className="card-subtitle">Tuliskan detail subjek, lighting, composition, texture, dan style.</div><label style={{ display: "block", marginTop: 16 }}><span className="label-text">Image prompt</span><textarea className="textarea-field" style={{ minHeight: 130 }} value={imagePrompt} onChange={(event) => setImagePrompt(event.target.value)} placeholder="A cinematic research lab, graphite surfaces, monochrome lighting, detailed material textures..." /></label><label style={{ display: "block", marginTop: 13 }}><span className="label-text">Aspect ratio</span><select className="select-field" value={imageRatio} onChange={(event) => setImageRatio(event.target.value)}>{["1:1", "16:9", "9:16", "4:3"].map((ratio) => <option key={ratio} value={ratio}>{ratio}</option>)}</select></label><div className="card-subtitle" style={{ marginTop: 7 }}>Rasio dikirim sebagai parameter aspectRatio pada endpoint. Nilai selain 1:1 belum diverifikasi provider; jika ditolak, pilih 1:1.</div><button className="primary-btn" style={{ marginTop: 16 }} disabled={imageBusy || imagePrompt.trim().length < 3} onClick={() => void runImageGeneration()}>{imageBusy ? <RefreshCw size={14} className="spin" /> : <WandSparkles size={14} />}{imageBusy ? "Generating..." : "Generate image"}</button></div>
                  <div className="glass-card pad"><div className="card-title">Generation status</div><div className="empty-state" style={{ padding: "36px 12px" }}>{imageBusy ? "Image gateway sedang memproses prompt..." : <><div className="model-symbol" style={{ margin: "0 auto 12px" }}><ImagePlus size={18} /></div>Hasil generator akan muncul di galeri setelah URL gambar valid diterima.</>}</div><div className="admin-row"><strong>Provider route</strong><span className="chip">Server proxy</span></div><div className="admin-row" style={{ marginTop: 7 }}><strong>History</strong><span className="chip">{images.length} items</span></div></div></div>
                <div className="section-row"><div><div className="card-title">Generated gallery</div><div className="card-subtitle">Image links are stored locally; external source retention depends on the provider.</div></div><button className="secondary-btn" onClick={() => { setImages([]); void writeLocal("images", []); }}><Trash2 size={12} /> Clear history</button></div>
                {images.length ? <div className="image-grid">{images.map((image, index) => <div className="image-tile" key={`${image.url}-${index}`}><a href={image.url} target="_blank" rel="noreferrer"><img src={image.url} alt={image.prompt} loading="lazy" /></a><div className="image-tile-caption">{image.prompt.slice(0, 80)}<div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginTop: 7 }}><span>{shortDate(image.createdAt)}</span><a href={image.url} target="_blank" rel="noreferrer" download><Download size={12} /></a></div></div></div>)}</div> : <div className="empty-state">No generated images saved yet.</div>}
              </>}

              {view === "project" && <>
                <div className="view-heading"><div><div className="view-title">DEEP PROJECT SCAN<span style={{ color: "var(--orange)" }}>.</span></div><div className="view-desc">Upload ZIP, inspect file contents safely, identify module relationships, and prepare a patch on a copy. No uploaded code is executed on the server.</div></div><span className="chip orange"><ShieldCheck size={12} /> STATIC INSPECTION</span></div>
                <div className="two-col"><div className="glass-card pad"><div className="card-title">01 · Upload project archive</div><div className="card-subtitle">Limit 12 MB ZIP · 700 entries · up to 45 text files · 220 KB combined AI context.</div><input ref={projectFileInput} type="file" accept=".zip,application/zip" style={{ display: "none" }} onChange={(event) => void uploadProject(event.target.files?.[0])} /><button className="secondary-btn" style={{ marginTop: 14 }} onClick={() => projectFileInput.current?.click()}><Upload size={14} /> Select project ZIP</button>{projectName && <div className="attachment-chip" style={{ marginTop: 13 }}><FileArchive size={13} /> {projectName}</div>}<div className="project-file-list">{projectFiles.slice(0, 35).map((file) => { const Icon = fileIcon(file.path); return <div className="project-file" key={file.path}><Icon size={13} color="#c8ced4" /><span style={{ overflowWrap: "anywhere" }}>{file.path}</span><span style={{ marginLeft: "auto", color: "#666" }}>{Math.round(file.content.length / 1024 * 10) / 10} KB</span></div>; })}</div><div className="card-subtitle" style={{ marginTop: 9 }}>{projectFiles.length ? `${projectFiles.length} text files selected for analysis.` : "Project inventory will appear here."}</div><button className="primary-btn" style={{ marginTop: 14 }} disabled={!projectFiles.length || projectBusy} onClick={() => void scanProject()}>{projectBusy ? <RefreshCw size={14} className="spin" /> : <Activity size={14} />} {projectBusy ? "Scanning..." : "Run DEEP SCAN"}</button></div>
                  <div className="glass-card pad"><div className="card-title">02 · Project rebuild</div><div className="card-subtitle">AI creates a proposed set of complete file replacements. Review each path before exporting.</div><label style={{ display: "block", marginTop: 14 }}><span className="label-text">Repair instruction</span><textarea className="textarea-field" value={rebuildPrompt} onChange={(event) => setRebuildPrompt(event.target.value)} /></label><button className="secondary-btn" style={{ marginTop: 13 }} disabled={!projectFiles.length || projectBusy} onClick={() => void rebuildProject()}><WandSparkles size={13} /> Propose rebuild patches</button>{projectPatches.length > 0 && <><div className="section-row"><strong className="card-title">{projectPatches.length} proposed changes</strong><span className="chip orange">COPY ONLY</span></div>{projectPatches.map((patch) => <div className="admin-row" key={patch.path}><div><strong>{patch.path}</strong><small>{patch.reason || "AI-generated replacement"}</small></div><span className="chip">Review</span></div>)}<button className="primary-btn" style={{ marginTop: 13 }} onClick={() => void exportRebuiltProject()}><Download size={13} /> Export rebuilt ZIP</button></>}</div></div>
                {projectStatus && <div className="card-subtitle" style={{ marginTop: 14 }}>{projectStatus}</div>}
                {projectReport && <><div className="section-row"><div className="card-title">03 · Audit report</div><button className="secondary-btn" onClick={() => downloadBlob(new Blob([projectReport], { type: "text/markdown" }), "VULKANX-DEEP-SCAN-REPORT.md")}><Download size={12} /> Export report</button></div><pre className="project-report">{projectReport}</pre></>}
                <div className="upload-warning" style={{ marginTop: 15 }}>Safety boundary: this is static analysis only. The free Vercel function does not run uploaded projects, install their dependencies, or claim that build/test execution succeeded. Binary assets and large folders are skipped.</div>
              </>}

              {view === "coding" && <>
                <div className="coding-intro">
                  <div>
                    <div className="mini-label">VULKANX ENGINEERING CORE · PRIMARY WORKFLOW</div>
                    <div className="coding-intro-title">Design the system. Build the source.</div>
                    <div className="coding-intro-copy">Ruang kerja utama untuk rekayasa software. Tulis spesifikasi, susun source per file, tinjau hasilnya, lalu ekspor proyek sebagai ZIP.</div>
                  </div>
                  <span className="chip"><Code2 size={12} /> CODE FIRST</span>
                </div>
                <div className="coding-workspace">
                  <div className="coding-brief">
                    <div className="coding-panel-heading"><div><div className="mini-label">01 / INPUT</div><div className="card-title" style={{ marginTop: 5 }}>Project brief</div></div><span className="chip">SPECIFICATION</span></div>
                    <div className="card-subtitle">Jelaskan masalah, platform, stack, kebutuhan, dan hasil akhir yang harus dibuat.</div>
                    <label style={{ display: "block", marginTop: 14 }}>
                      <span className="label-text">Apa yang harus dibangun?</span>
                      <textarea className="textarea-field" value={codingPrompt} onChange={(event) => setCodingPrompt(event.target.value)} placeholder="Contoh: Buat aplikasi Android Kotlin untuk mengelola instance Minecraft Java. Susun arsitektur, seluruh source file, state management, validasi, error handling, dan dokumentasi setup..." />
                    </label>
                    <label style={{ display: "block", marginTop: 11 }}>
                      <span className="label-text">MODEL ENGINE</span>
                      <select className="select-field" value={model} onChange={(event) => setModel(event.target.value as ModelId)}>{models.map((item) => <option value={item.id} key={item.id}>{item.name}</option>)}</select>
                    </label>
                    <div className="coding-brief-actions">
                      <button className="primary-btn" disabled={codingBusy || codingPrompt.trim().length < 8} onClick={() => void generateCode()}>{codingBusy ? <RefreshCw size={13} className="spin" /> : <Code2 size={13} />}{codingBusy ? "Generating source..." : "Generate project"}</button>
                      <button className="secondary-btn" disabled={!codingOutput} onClick={() => { setCodingOutput(""); setSelectedCodeFile(""); }}><Plus size={12} /> New brief</button>
                    </div>
                    <div className="coding-utilities">
                      <div className="coding-utility"><strong><FolderCode size={12} style={{ display: "inline", marginRight: 5 }} />Project structure</strong>File path and source blocks are collected into a real ZIP.</div>
                      <div className="coding-utility"><strong><Activity size={12} style={{ display: "inline", marginRight: 5 }} />Code review</strong>Ask AI to inspect, explain, or rewrite uploaded source.</div>
                      <div className="coding-utility"><strong><ShieldCheck size={12} style={{ display: "inline", marginRight: 5 }} />Safe workflow</strong>Uploaded code is not executed on the Vercel server.</div>
                      <div className="coding-utility"><strong><Download size={12} style={{ display: "inline", marginRight: 5 }} />Export</strong>Review generated files, then package them to ZIP.</div>
                    </div>
                  </div>
                  <div className="coding-output">
                    <div className="coding-output-head">
                      <div><div className="mini-label">02 / OUTPUT</div><div className="card-title" style={{ marginTop: 4 }}>Source workspace</div><div className="card-subtitle" style={{ marginTop: 3 }}>{codingBusy ? "Sedang menyusun source files..." : codingOutput ? `${generatedFiles.length} source files detected` : "Hasil proyek akan muncul di sini"}</div></div>
                      <div className="coding-export-actions"><button className="secondary-btn" disabled={!activeGeneratedFile || codingBusy} onClick={downloadActiveGeneratedFile}><FileDown size={12} /> File</button><button className="primary-btn" disabled={!generatedFiles.length || codingBusy} onClick={() => void exportGeneratedCode()}><Download size={12} /> ZIP</button></div>
                    </div>
                    {codingBusy ? <div className="coding-empty"><RefreshCw size={22} className="spin" style={{ margin: "0 auto 12px" }} /><div>VULKANX sedang menyusun struktur proyek.</div><div className="card-subtitle">Menganalisis brief dan menyiapkan file source.</div></div> : generatedFiles.length ? <>
                      <div className="coding-editor">
                        <aside className="coding-file-rail">
                          <div className="mini-label" style={{ padding: "6px 7px 9px" }}>FILES</div>
                          {generatedFiles.map((file) => {
                            const FileIcon = fileIcon(file.path);
                            return <button key={file.path} className={`coding-file-button ${activeGeneratedFile?.path === file.path ? "active" : ""}`} onClick={() => setSelectedCodeFile(file.path)}><FileIcon size={12} /> <span>{file.path}</span></button>;
                          })}
                        </aside>
                        <div className="coding-code-panel">
                          <div className="coding-code-head">{activeGeneratedFile?.path || "Generated source"} <span className="code-head-actions"><span style={{ color: "#717a83" }}>{activeGeneratedFile?.language || "text"}</span><CodeCinemaButton disabled={!activeGeneratedFile} onClick={() => setCinemaOpen(true)} /></span></div>
                          <pre className="coding-code"><code>{activeGeneratedFile?.content || "Select a file to inspect its source."}</code></pre>
                        </div>
                      </div>
                      {codingResponseNote && <div className="coding-response-note">{codingResponseNote}</div>}
                    </> : codingOutput ? <div className="coding-empty"><div><Code2 size={22} style={{ margin: "0 auto 12px" }} /><div>AI returned a response, but no file code blocks were detected.</div><div className="card-subtitle">Ask the model to return each source file in a separate code block with a path marker, for example: // file: src/index.ts</div><pre className="project-report" style={{ maxHeight: 190, textAlign: "left", marginTop: 12 }}>{codingOutput}</pre></div></div> : <div className="coding-empty"><div><FolderCode size={25} style={{ margin: "0 auto 12px", opacity: .7 }} /><div>Your generated files will appear here.</div><div className="card-subtitle">The file explorer and code preview are ready for your first build.</div></div></div>}
                  </div>
                </div>
                <div className="upload-warning">Execution note: VULKANX can generate, review, analyze, and package code. It does not run arbitrary uploaded projects or claim that builds/tests passed inside Vercel Functions. Run and test exported projects in a dedicated development environment.</div>
              </>}

              {view === "media" && <>
                <div className="view-heading"><div><div className="eyebrow">VULKANX / MOTION & STICKER WORKSHOP</div><div className="view-title">Media Lab<span className="title-period">.</span></div><div className="view-desc">Susun video, render MP4, dan kelola sticker dalam satu studio produksi.</div></div><span className="chip">CREATIVE TOOLS</span></div>
                <div className="media-mode-tabs"><button className={mediaMode === "video" ? "active" : ""} onClick={() => setMediaMode("video")}><Clapperboard size={15} /> Remotion Video</button><button className={mediaMode === "sticker" ? "active" : ""} onClick={() => setMediaMode("sticker")}><ImagePlus size={15} /> WhatsApp Sticker</button></div>
                {mediaMode === "video" ? <div className="media-studio-grid">
                  <section className="media-brief-panel"><div className="mini-label">01 / CREATIVE BRIEF</div><h2>Describe the motion.</h2><p className="card-subtitle">Jelaskan tema, suasana, tempo, teks, warna, format, dan transisi. AI membuat storyboard dan source project Remotion.</p>
                    <label className="media-field-label"><span className="label-text">Video direction</span><textarea className="textarea-field media-prompt" value={mediaPrompt} onChange={(event) => setMediaPrompt(event.target.value)} placeholder="Buat video cinematic 25 detik untuk intro VULKANX PROJECTED. Teks muncul tegas dengan kinetic typography, kamera bergerak perlahan, potongan scene mengikuti beat, warna hitam-putih, ending logo IMZYY..." /></label>
                    <div className="audio-drop" onDragOver={(event) => event.preventDefault()} onDrop={(event) => { event.preventDefault(); const file = event.dataTransfer.files[0]; if (file && /audio\/(mpeg|mp4|wav|aac|ogg)|\.mp3$|\.m4a$|\.wav$|\.aac$|\.ogg$/i.test(`${file.type} ${file.name}`) && file.size <= 24 * 1024 * 1024) void analyzeAudioTrack(file); else notify("Pilih audio MP3, M4A, WAV, AAC, atau OGG maksimal 24 MB."); }}>
                      <Music2 size={19} /><div><strong>{audioFile ? audioFile.name : "Drop audio track here"}</strong><span>{audioFile ? `${(audioFile.size / 1024 / 1024).toFixed(1)} MB · audio akan masuk ke timeline` : "MP3, M4A, WAV, AAC, OGG · maks. 24 MB"}</span></div><button className="secondary-btn" onClick={() => audioFileInput.current?.click()}>{audioFile ? "Replace" : "Browse"}</button>
                      <input ref={audioFileInput} type="file" accept="audio/mpeg,audio/mp4,audio/wav,audio/aac,audio/ogg,.mp3,.m4a,.wav,.aac,.ogg" hidden onChange={(event) => { const file = event.target.files?.[0]; if (file && file.size <= 24 * 1024 * 1024) void analyzeAudioTrack(file); else if (file) notify("File audio maksimal 24 MB."); event.currentTarget.value = ""; }} />
                    </div>
                    <div className="media-audio-note">{beatAnalysisStatus === "analyzing" ? "Menganalisis waveform dan mencari pola ketukan..." : beatAnalysisStatus === "ready" && beatAnalysis?.bpm ? `Beat analysis selesai: sekitar ${beatAnalysis.bpm} BPM · ${beatAnalysis.confidence} confidence · ${beatAnalysis.beatTimes.length} beat-grid points. Durasi scene dan transisi akan mengikuti ketukan.` : beatAnalysisStatus === "ready" ? `Audio terbaca (${beatAnalysis?.durationSeconds.toFixed(1)} detik), tetapi tempo tidak cukup konsisten untuk sinkronisasi otomatis. Render tetap dapat dilakukan.` : beatAnalysisStatus === "error" ? `Analisis beat tidak tersedia: ${beatAnalysisError} Audio tetap dapat dipakai sebagai soundtrack.` : "Audio akan dianalisis otomatis saat diunggah. Beat grid digunakan untuk menyelaraskan pacing scene dan transisi MP4."}</div>
                    <div className="media-brief-actions"><button className="primary-btn media-generate" disabled={mediaBusy || mediaPrompt.trim().length < 8} onClick={() => void generateStoryboard()}>{mediaBusy ? <RefreshCw size={14} className="spin" /> : <Clapperboard size={14} />}{mediaBusy ? "Creating storyboard..." : "Create AI storyboard"}<ArrowUpRight size={13} /></button><button className="secondary-btn" disabled={mediaBusy || mediaRenderBusy || mediaPrompt.trim().length < 8} onClick={() => createQuickStoryboard()}><Layers3 size={13} /> Quick template</button></div>
                    {audioFile && <button className="text-action" onClick={removeAudioTrack}>Remove audio track</button>}
                  </section>
                  <section className="media-preview-panel"><div className="research-results-head"><div><div className="mini-label">02 / STORYBOARD</div><div className="card-title" style={{ marginTop: 5 }}>Motion sequence</div></div><span className="chip">{mediaScenes.length ? `${mediaScenes.length} SCENES` : "WAITING FOR BRIEF"}</span></div>
                    {mediaBusy ? <div className="media-rendering"><span className="research-loader" /><strong>Building the sequence</strong><small>Brief analysis · scene pacing · Remotion source packaging</small></div> : mediaScenes.length ? <div className="scene-list">{mediaScenes.map((scene, index) => <div className="scene-card" key={`${scene.headline}-${index}`}><div className="scene-swatch" style={{ background: scene.background }}><span style={{ color: scene.accent }}>{String(index + 1).padStart(2, "0")}</span><strong style={{ color: scene.accent }}>{scene.headline}</strong></div><div className="scene-info"><strong>{scene.headline}</strong><span>{scene.durationSeconds}s · {scene.visual}</span><small>{scene.subline}</small></div></div>)}</div> : <div className="media-preview-empty"><Clapperboard size={25} /><strong>Storyboard preview</strong><span>Setelah brief diproses, daftar scene, durasi, dan arah visual akan tampil di sini.</span></div>}
                    <div className="remotion-export-note"><div className="mini-label">OUTPUT PIPELINE</div><strong>Render browser · FFmpeg lokal · Remotion source ZIP</strong><span>Render browser langsung merekam animasi scene di perangkatmu (tanpa server, cocok untuk Vercel). FFmpeg lokal hanya untuk server Node/Termux. File dibuka sebagai preview terlebih dahulu, lalu diunduh melalui kontrol browser agar kompatibel dengan Samsung Internet.</span></div>
                    {mediaScenes.length > 0 && <div className="media-render-actions"><div className="media-render-buttons"><button className="primary-btn" disabled={mediaRenderBusy || mediaBusy} onClick={() => void renderMediaInBrowser()}>{mediaRenderBusy ? <RefreshCw size={14} className="spin" /> : <Clapperboard size={14} />}{mediaRenderBusy ? `Rendering ${Math.round(browserRenderProgress * 100)}%...` : "Render video (browser)"}</button><button className="secondary-btn" disabled={mediaRenderBusy || mediaBusy} onClick={() => void renderMediaVideo()}><Clapperboard size={13} /> FFmpeg lokal</button><button className={`cinema-chip ${mediaVertical ? "active" : ""}`} disabled={mediaRenderBusy} onClick={() => setMediaVertical((value) => !value)}>{mediaVertical ? "9:16 TikTok" : "16:9"}</button><button className="secondary-btn" disabled={remotionExportBusy || mediaBusy} onClick={() => void exportRemotionProject()}>{remotionExportBusy ? <RefreshCw size={13} className="spin" /> : <FileArchive size={13} />}{remotionExportBusy ? "Packing source..." : "Export Remotion ZIP"}</button></div><span>{mediaVertical ? "720 × 1280" : "1280 × 720"} · 30 FPS · render browser jalan di Vercel & HP · {audioFile ? "audio included" : "no audio"}</span></div>}
                    {videoOutputUrl && <div className="video-output-panel"><div className="video-output-head"><div><strong>Rendered video</strong><small>{(videoOutputSize / 1024 / 1024).toFixed(2)} MB · {videoOutputExt.toUpperCase()}</small></div><button className="text-action" onClick={() => setVideoOutputUrl("")}>Remove preview</button></div><video className="video-output-player" src={videoOutputUrl} controls playsInline preload="metadata" /><div className="video-output-actions"><a className="primary-btn" href={videoOutputUrl} download={`VULKANX-IMZYY-PROJECTED.${videoOutputExt}`}><Download size={14} /> Download MP4</a><a className="secondary-btn" href={videoOutputUrl} target="_blank" rel="noreferrer">Open video <ExternalLink size={12} /></a></div><p className="research-footnote">Samsung Internet: tekan Download MP4 selepas preview siap. Browser akan menyimpan fail melalui pengurus muat turun Android.</p></div>}
                  </section>
                </div> : <div className="sticker-studio-grid">
                  <section className="sticker-control-panel"><div className="mini-label">01 / STICKER DESIGN</div><h2>Make it a sticker.</h2><p className="card-subtitle">Buat gambar dari prompt atau unggah gambar sendiri. VULKANX mengemasnya menjadi WebP 512×512 sesuai batas ukuran WhatsApp.</p>
                    <label className="media-field-label"><span className="label-text">Sticker concept</span><textarea className="textarea-field sticker-prompt" value={stickerPrompt} onChange={(event) => setStickerPrompt(event.target.value)} placeholder="Karakter kucing hitam ekspresif, gaya clean vector, outline putih tebal, background transparan..." /></label>
                    <div className="sticker-source-actions"><button className="secondary-btn" disabled={stickerBusy || stickerPrompt.trim().length < 3} onClick={() => void generateStickerImage()}>{stickerBusy ? <RefreshCw size={13} className="spin" /> : <WandSparkles size={13} />}Generate with AI</button><button className="secondary-btn" onClick={() => stickerFileInput.current?.click()}><Upload size={13} /> Upload image</button><input ref={stickerFileInput} type="file" accept="image/png,image/jpeg,image/webp" hidden onChange={(event) => { const file = event.target.files?.[0]; if (file && file.size <= 15 * 1024 * 1024) { setStickerSourceFile(file); setStickerImageUrl(""); setStickerOutputUrl(""); } else if (file) notify("Gambar maksimal 15 MB."); event.currentTarget.value = ""; }} /></div>
                    <div className="sticker-source-preview">{stickerSourceFile ? <><img src={stickerLocalPreview} alt="Uploaded sticker source" /><span>{stickerSourceFile.name}</span></> : stickerImageUrl ? <><img src={stickerImageUrl} alt="Generated sticker source" /><span>AI-generated source image</span></> : <><ImagePlus size={24} /><span>Image source will appear here</span></>}</div>
                    <div className="sticker-format-row"><div><strong>Output style</strong><small>Animated WebP is a short looping motion of the source image.</small></div><div className="sticker-format-switch"><button className={!stickerAnimated ? "active" : ""} onClick={() => setStickerAnimated(false)}>Static</button><button className={stickerAnimated ? "active" : ""} onClick={() => setStickerAnimated(true)}>Animated</button></div></div>
                    <button className="primary-btn media-generate" disabled={(!stickerSourceFile && !stickerImageUrl) || stickerBusyExport} onClick={() => void exportSticker()}>{stickerBusyExport ? <RefreshCw size={14} className="spin" /> : <FileDown size={14} />}{stickerBusyExport ? "Encoding WebP..." : `Export ${stickerAnimated ? "animated" : "static"} WebP`}</button>
                  </section>
                  <section className="sticker-preview-panel"><div className="research-results-head"><div><div className="mini-label">02 / EXPORT</div><div className="card-title" style={{ marginTop: 5 }}>WhatsApp sticker file</div></div><span className="chip">512 × 512</span></div>
                    {stickerOutputUrl ? <div className="sticker-output"><div className="sticker-output-canvas checker-bg"><img src={stickerOutputUrl} alt="Converted WhatsApp sticker" /></div><strong>{stickerOutputName}</strong><span>{stickerAnimated ? "Animated WebP · max 500 KB" : "Static WebP · max 100 KB"}</span><button className="primary-btn" onClick={() => void shareSticker()}><Download size={13} /> Share / download sticker</button><button className="secondary-btn" onClick={() => void addStickerToPack()}><Plus size={13} /> Add to sticker pack</button></div> : <div className="media-preview-empty"><ImagePlus size={25} /><strong>Sticker preview</strong><span>Hasil WebP 512×512 akan muncul di sini. Unduh satu sticker atau kumpulkan minimal 3 file untuk ekspor paket.</span></div>}
                    <div className="sticker-audio-box"><div className="sticker-audio-copy"><Music2 size={16} /><div><strong>Separate sound file</strong><small>WhatsApp sticker WebP tidak punya jalur audio bawaan. Audio hanya bisa dibagikan sebagai file terpisah.</small></div></div><input ref={stickerAudioInput} type="file" accept="audio/*,.mp3,.m4a,.wav,.ogg" hidden onChange={(event) => { const file = event.target.files?.[0]; if (file && file.size <= 20 * 1024 * 1024) setStickerAudioFile(file); else if (file) notify("Audio maksimal 20 MB."); event.currentTarget.value = ""; }} /><div className="sticker-audio-actions"><span>{stickerAudioFile?.name || "No audio attached"}</span><button className="secondary-btn" onClick={() => stickerAudioInput.current?.click()}>Choose audio</button>{stickerAudioFile && <button className="secondary-btn" onClick={() => void shareStickerAudio()}><Volume2 size={12} /> Share audio</button>}</div></div>
                    <div className="sticker-pack-box"><div className="research-results-head"><div><div className="mini-label">03 / PACK BUILDER</div><div className="card-title" style={{ marginTop: 4 }}>WhatsApp sticker pack</div></div><span className="chip">{stickerPackItems.length} / 30</span></div><label className="media-field-label"><span className="label-text">Pack name</span><input className="field" value={stickerPackName} maxLength={40} onChange={(event) => setStickerPackName(event.target.value)} /></label><label className="media-field-label"><span className="label-text">Publisher</span><input className="field" value={stickerPackPublisher} maxLength={40} onChange={(event) => setStickerPackPublisher(event.target.value)} /></label>{stickerPackItems.length > 0 && <div className="sticker-pack-list">{stickerPackItems.map((item) => <div className="admin-row" key={item.id}><div><strong>{item.fileName}</strong><small>{item.animated ? "Animated WebP" : "Static WebP"} · {(item.size / 1024).toFixed(1)} KB</small></div><button className="text-action" onClick={() => setStickerPackItems((current) => current.filter((entry) => entry.id !== item.id))}><X size={12} /> Remove</button></div>)}</div>}<div className="sticker-pack-actions"><button className="primary-btn" disabled={stickerPackBusy || stickerPackItems.length < 3} onClick={() => void exportWaStickers()}><FileArchive size={13} /> Export .wastickers</button><button className="secondary-btn" disabled={!stickerPackItems.length || stickerPackBusy} onClick={() => void shareAllStickers()}><Send size={13} /> Kirim ke WhatsApp</button><button className="secondary-btn" disabled={stickerPackBusy || stickerPackItems.length < 3} onClick={() => void exportStickerPack()}>{stickerPackBusy ? <RefreshCw size={13} className="spin" /> : <FileArchive size={13} />}{stickerPackBusy ? "Building ZIP..." : "Export sticker pack ZIP"}</button><button className="secondary-btn" disabled={!stickerPackItems.length || stickerPackBusy} onClick={() => setStickerPackItems([])}><Trash2 size={12} /> Clear pack</button></div><p className="research-footnote">Minimum 3, maximum 30 sticker; semuanya statis atau semuanya animasi. <b>.wastickers</b> dibuka lewat aplikasi Sticker Maker (atau sejenisnya) lalu tekan Add to WhatsApp. <b>Kirim ke WhatsApp</b> membuka share sheet Android supaya sticker bisa dikirim langsung ke chat. Browser tidak bisa memasang pack ke WhatsApp tanpa aplikasi perantara; itu batasan WhatsApp, bukan bug.</p></div>
                  </section>
                </div>}
              </>}

              {view === "skills" && <>
                <div className="view-heading"><div><div className="view-title">IMZYY Source Skills<span style={{ color: "var(--orange)" }}>.</span></div><div className="view-desc">Prompt modules with documented capabilities, permission metadata, and usage examples. Skills guide the AI; they cannot run arbitrary server code.</div></div><span className="chip orange">{skills.length} SKILLS</span></div>
                <div className="skills-grid">{skills.map((skill) => <div className="glass-card skill-card" key={skill.id}><div className="skill-card-top"><div><span className="chip">{skill.category}</span><div className="card-title" style={{ marginTop: 9 }}>{skill.name}</div></div><button className={`toggle ${activeSkill === skill.id ? "on" : ""}`} onClick={() => setActiveSkill((current) => current === skill.id ? "" : skill.id)} aria-label={`Toggle ${skill.name}`} /></div><p className="card-subtitle">{skill.description}</p><div className="mini-label" style={{ marginTop: 12 }}>PERMISSIONS</div><div style={{ display: "flex", flexWrap: "wrap", gap: 5, marginTop: 7 }}>{skill.permissions.map((permission) => <span className="chip" key={permission}>{permission}</span>)}</div><div className="card-subtitle" style={{ marginTop: 11 }}><strong style={{ color: "#bfc1c3" }}>Example:</strong> {skill.example}</div><button className="secondary-btn" style={{ marginTop: 12 }} onClick={() => { setActiveSkill(skill.id); setView("chat"); }}>Activate in chat <ArrowRight size={12} /></button></div>)}</div>
              </>}

              {view === "memory" && <>
                <div className="view-heading"><div><div className="view-title">Memory Center<span style={{ color: "var(--orange)" }}>.</span></div><div className="view-desc">Memory, history, and project context live in this browser's IndexedDB. Review or delete them at any time.</div></div><span className="chip green"><Database size={12} /> LOCAL STORAGE</span></div>
                <div className="two-col"><div className="glass-card pad"><div className="card-title">Create a memory</div><div className="card-subtitle">Save project instructions, technical preferences, or working context explicitly.</div><label style={{ display: "block", marginTop: 13 }}><span className="label-text">Title</span><input className="field" value={memoryTitle} onChange={(event) => setMemoryTitle(event.target.value)} placeholder="Project: VULKANX AGEN" /></label><label style={{ display: "block", marginTop: 11 }}><span className="label-text">Type</span><select className="select-field" value={memoryType} onChange={(event) => setMemoryType(event.target.value as MemoryEntry["type"])}><option>General</option><option>Project</option><option>Preference</option></select></label><label style={{ display: "block", marginTop: 11 }}><span className="label-text">Memory content</span><textarea className="textarea-field" value={memoryDraft} onChange={(event) => setMemoryDraft(event.target.value)} placeholder="Use TypeScript, keep Vercel Hobby constraints in mind..." /></label><button className="primary-btn" style={{ marginTop: 12 }} onClick={saveMemory}><Plus size={13} /> Save memory</button><div className="admin-row" style={{ marginTop: 18 }}><div><strong>Auto Memory</strong><small>Keep recent project context from relevant chats in this browser.</small></div><button className={`toggle ${autoMemory ? "on" : ""}`} onClick={() => setAutoMemory((value) => !value)} /></div></div>
                  <div className="glass-card pad"><div className="card-title">Memory controls</div><div className="card-subtitle">{memoryEntries.length} stored memories · {messages.length} chat messages</div><input className="field" style={{ marginTop: 13 }} value={memorySearch} onChange={(event) => setMemorySearch(event.target.value)} placeholder="Search memory..." /><div style={{ display: "flex", flexWrap: "wrap", gap: 8, marginTop: 12 }}><button className="secondary-btn" onClick={() => downloadBlob(new Blob([JSON.stringify(memoryEntries, null, 2)], { type: "application/json" }), "vulkanx-memory.json")}><Download size={12} /> Export memories</button><button className="secondary-btn danger-btn" onClick={clearMemories}><Trash2 size={12} /> Clear memory</button></div><p className="card-subtitle" style={{ marginTop: 14 }}>IndexedDB persists on this device/browser. Cross-device memory requires enabling private Vercel Blob or another authenticated storage provider.</p></div></div>
                <div className="section-row"><div className="card-title">Saved memories</div><span className="chip">{filteredMemory.length} entries</span></div>
                <div className="admin-list">{filteredMemory.length ? filteredMemory.map((entry) => <MemoryCard key={entry.id} entry={entry} onSave={(updated) => setMemoryEntries((current) => current.map((item) => item.id === updated.id ? updated : item))} onDelete={() => setMemoryEntries((current) => current.filter((item) => item.id !== entry.id))} />) : <div className="empty-state">No memory matches. Add your first memory above.</div>}</div>
              </>}

              {view === "admin" && <>
                <div className="view-heading"><div><div className="view-title">Admin Control Center<span style={{ color: "var(--orange)" }}>.</span></div><div className="view-desc">Secure system console · {adminUsername || "Administrator"}</div></div><button className="secondary-btn danger-btn" onClick={() => void logoutAdmin()}><LogOut size={13} /> Logout</button></div>
                <div className="admin-layout"><div className="glass-card admin-nav">{adminSections.map((section) => <button className={adminSection === section ? "active" : ""} key={section} onClick={() => { setAdminSection(section); if (section === "System Health" || section === "Overview") void refreshSystemHealth(); if (section === "API Manager") { void fetch("/api/admin/state").then((r) => r.json()).then((d) => setAdminStateEnabled(Boolean(d.enabled))).catch(() => undefined); } }}>{section}</button>)}</div><div className="admin-content"><div className="section-row" style={{ marginTop: 0 }}><div><div className="card-title">{adminSection}</div><div className="card-subtitle">{adminDescriptions[adminSection]}</div></div><span className="chip orange">ADMIN ONLY</span></div>{renderAdminContent()}</div></div>
              </>}
            </motion.div>
          </AnimatePresence>
        </section>
      </main>
    </div>

    <nav className="mobile-nav" aria-label="Main navigation">{["coding", "chat", "project", "search", "media", "memory"].map((key) => { const item = mainNavigation.find((entry) => entry.id === key)!; const shortLabel = key === "coding" ? "Code" : key === "project" ? "Deep" : key === "search" ? "Web" : key === "media" ? "Media" : key === "memory" ? "Memory" : "AI"; return <button key={key} className={view === key ? "active" : ""} onClick={() => navigate(item.id)} aria-current={view === key ? "page" : undefined}><item.icon size={17} strokeWidth={1.8} /><span>{shortLabel}</span></button>; })}</nav>

    {showEngineSettings && <div className="modal-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) setShowEngineSettings(false); }}><motion.div className="modal-card engine-settings-modal" initial={{ opacity: 0, y: 14, scale: .985 }} animate={{ opacity: 1, y: 0, scale: 1 }}><div className="engine-settings-head"><div><div className="eyebrow">VULKANX / CONFIGURATION</div><div className="card-title" style={{ fontSize: 20, marginTop: 5 }}>Workspace settings</div><p className="card-subtitle">Pilih engine default dan atur interaksi workspace.</p></div><button className="icon-button" onClick={() => setShowEngineSettings(false)}><X size={15} /></button></div><div className="engine-settings-list">{models.map((item) => <button key={item.id} className={`engine-settings-option ${model === item.id ? "active" : ""}`} onClick={() => setModel(item.id)}><span className="engine-choice-icon"><item.icon size={17} /></span><span><strong>{item.name}</strong><small>{item.detail}</small></span>{model === item.id && <CheckCircle2 size={16} />}</button>)}</div><div className="admin-row settings-sound-row"><div><strong>Interface sound</strong><small>Subtle click feedback for buttons and menu controls</small></div><button className={`toggle ${soundEffects ? "on" : ""}`} onClick={() => setSoundEffects((value) => !value)} aria-label="Toggle interface sound">{soundEffects ? <Volume2 size={10} /> : <VolumeX size={10} />}</button></div><div className="engine-settings-foot"><span>Engine selection is applied to new requests. API secrets stay on the server.</span><button className="primary-btn" onClick={() => setShowEngineSettings(false)}>Done <Check size={13} /></button></div></motion.div></div>}
    {showLogin && <div className="modal-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) setShowLogin(false); }}><motion.form className="modal-card" initial={{ opacity: 0, y: 14, scale: .98 }} animate={{ opacity: 1, y: 0, scale: 1 }} onSubmit={loginAdmin}><div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}><div><div className="eyebrow">RESTRICTED ACCESS</div><div className="card-title" style={{ fontSize: 20, marginTop: 5 }}>Admin authentication</div></div><button type="button" className="icon-button" onClick={() => setShowLogin(false)}><X size={15} /></button></div><div className="card-subtitle">Admin credentials are verified server-side. No public admin registration exists.</div><label style={{ display: "block", marginTop: 20 }}><span className="label-text">Username</span><input autoComplete="username" className="field" value={loginUser} onChange={(event) => setLoginUser(event.target.value)} /></label><label style={{ display: "block", marginTop: 12 }}><span className="label-text">Password</span><input autoComplete="current-password" type="password" className="field" value={loginPassword} onChange={(event) => setLoginPassword(event.target.value)} placeholder="Admin password" /></label><button type="submit" className="primary-btn" style={{ width: "100%", marginTop: 19 }} disabled={loginBusy}>{loginBusy ? "Verifying..." : <><LockKeyhole size={14} /> Sign in securely</>}</button><div className="card-subtitle" style={{ textAlign: "center", marginTop: 13 }}>Bootstrap credentials are set in Vercel Environment Variables.</div></motion.form></div>}
    {cinemaOpen && activeGeneratedFile && <CodeCinemaModal code={activeGeneratedFile.content} fileName={activeGeneratedFile.path} bpm={beatAnalysis?.bpm ?? null} onClose={() => setCinemaOpen(false)} notify={notify} />}
    {toast && <div className="toast">{toast}</div>}
  </>;
}

function TypewriterText({ id, text, active, onDone }: { id: string; text: string; active: boolean; onDone: (id: string) => void }) {
  const [visible, setVisible] = useState(active ? "" : text);
  useEffect(() => {
    if (!active) { setVisible(text); return; }
    setVisible("");
    let cursor = 0;
    const chunk = text.length > 5_000 ? 14 : text.length > 2_500 ? 7 : text.length > 900 ? 3 : 1;
    const interval = text.length > 5_000 ? 7 : 13;
    const timer = window.setInterval(() => {
      cursor = Math.min(text.length, cursor + chunk);
      setVisible(text.slice(0, cursor));
      if (cursor >= text.length) { window.clearInterval(timer); onDone(id); }
    }, interval);
    return () => window.clearInterval(timer);
  }, [active, id, text, onDone]);
  return <span>{visible}{active && visible.length < text.length ? <span className="typewriter-caret" aria-hidden="true">▍</span> : null}</span>;
}

function Metric({ icon: Icon, value, label }: { icon: typeof Activity; value: string; label: string }) {
  return <div className="glass-card metric-card"><div className="metric-icon"><Icon size={16} /></div><div className="metric-value">{value}</div><div className="metric-label">{label}</div></div>;
}
function FeatureCard({ icon: Icon, title, description, onClick }: { icon: typeof Search; title: string; description: string; onClick: () => void }) {
  return <button className="glass-card feature-card" onClick={onClick}><div className="feature-icon"><Icon size={17} /></div><div className="card-title">{title}</div><div className="card-subtitle">{description}</div></button>;
}
function MemoryCard({ entry, onSave, onDelete }: { entry: MemoryEntry; onSave: (entry: MemoryEntry) => void; onDelete: () => void }) {
  const [editing, setEditing] = useState(false);
  const [title, setTitle] = useState(entry.title);
  const [content, setContent] = useState(entry.content);
  return <div className="glass-card pad">{editing ? <><input className="field" value={title} onChange={(event) => setTitle(event.target.value)} /><textarea className="textarea-field" style={{ marginTop: 8 }} value={content} onChange={(event) => setContent(event.target.value)} /><div style={{ display: "flex", gap: 8, marginTop: 9 }}><button className="primary-btn" onClick={() => { onSave({ ...entry, title, content }); setEditing(false); }}>Save changes</button><button className="secondary-btn" onClick={() => setEditing(false)}>Cancel</button></div></> : <><div className="row" style={{ display: "flex", justifyContent: "space-between", gap: 12, alignItems: "flex-start" }}><div><span className="chip">{entry.type}</span><div className="card-title" style={{ marginTop: 8 }}>{entry.title}</div></div><span className="card-subtitle">{shortDate(entry.createdAt)}</span></div><div className="card-subtitle" style={{ color: "#babcc0", whiteSpace: "pre-wrap", marginTop: 9 }}>{entry.content}</div><div style={{ display: "flex", gap: 7, marginTop: 13 }}><button className="secondary-btn" onClick={() => setEditing(true)}><Settings2 size={12} /> Edit</button><button className="secondary-btn danger-btn" onClick={onDelete}><Trash2 size={12} /> Delete</button></div></>}</div>;
}
async function copyText(value: string) {
  if (navigator.clipboard?.writeText) {
    try { await navigator.clipboard.writeText(value); return; } catch { /* Fall back for browsers without clipboard permission. */ }
  }
  const textarea = document.createElement("textarea");
  textarea.value = value; textarea.style.position = "fixed"; textarea.style.opacity = "0";
  document.body.appendChild(textarea); textarea.select();
  const copied = document.execCommand("copy"); textarea.remove();
  if (!copied) throw new Error("Browser tidak mengizinkan penyalinan teks.");
}

async function createTrayPng(source: Blob): Promise<Blob> {
  const url = URL.createObjectURL(source);
  try {
    const image = new Image();
    image.src = url;
    await new Promise<void>((resolve, reject) => {
      if (image.complete && image.naturalWidth > 0) { resolve(); return; }
      image.onload = () => resolve();
      image.onerror = () => reject(new Error("Sticker pertama tidak dapat dipakai sebagai tray icon."));
    });
    const canvas = document.createElement("canvas"); canvas.width = 96; canvas.height = 96;
    const context = canvas.getContext("2d");
    if (!context) throw new Error("Canvas tray icon tidak tersedia.");
    const scale = Math.min(82 / image.naturalWidth, 82 / image.naturalHeight);
    const width = image.naturalWidth * scale; const height = image.naturalHeight * scale;
    context.drawImage(image, (96 - width) / 2, (96 - height) / 2, width, height);
    const blob = await new Promise<Blob>((resolve, reject) => canvas.toBlob((value) => value ? resolve(value) : reject(new Error("Gagal membuat tray icon PNG.")), "image/png"));
    if (blob.size > 50 * 1024) throw new Error("Tray icon melebihi batas 50 KB.");
    return blob;
  } finally { URL.revokeObjectURL(url); }
}

function downloadBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = filename;
  anchor.rel = "noopener";
  anchor.style.display = "none";
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  // Samsung Internet can take longer to hand a Blob URL to Android Downloads.
  window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
}
