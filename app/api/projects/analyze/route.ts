import { NextResponse } from "next/server";
import { projectSchema } from "@/lib/schemas";
import { extractText, kyioGet } from "@/lib/kyio";
import { rateLimit, requestIp } from "@/lib/rate-limit";

export const runtime = "nodejs";
export const maxDuration = 60;

function safePath(path: string) {
  const normalized = path.replace(/\\/g, "/");
  if (normalized.startsWith("/") || normalized.split("/").some((part) => part === ".." || part === "node_modules" || part === ".git" || part === ".next" || part === ".vercel")) return false;
  if (/^(\.env($|\.)|.*\.(pem|key|p12|pfx|keystore)$)/i.test(normalized)) return false;
  return /^[\w.@+\-/]+$/.test(normalized);
}

export async function POST(request: Request) {
  const ip = requestIp(request);
  if (!rateLimit(`project-audit:${ip}`, 2, 60_000).allowed) return NextResponse.json({ error: "Batas DEEP SCAN tercapai. Coba kembali satu menit lagi." }, { status: 429 });
  try {
    const body = projectSchema.parse({ ...(await request.json()), task: "audit" });
    if (body.files.some((file) => !safePath(file.path))) return NextResponse.json({ error: "Path file proyek tidak aman." }, { status: 400 });
    const inventory = body.files.map((file) => `### FILE: ${file.path}\n${file.content}`).join("\n\n");
    const prompt = [
      "Lakukan DEEP PROJECT INSPECTION. Analisis isi file yang diberikan, hubungan antar modul, arsitektur, dependency, konfigurasi, kemungkinan bug, dan risiko keamanan. Jangan mengklaim menjalankan build atau kode karena file hanya dibaca statis.",
      "Kembalikan laporan berformat Markdown dengan: ringkasan eksekutif, peta arsitektur, file penting, temuan dengan severity Critical/High/Medium/Low, bukti berupa path file, dependensi lintas file, pengujian aman yang bisa dijalankan pemilik proyek, dan rencana perbaikan berurutan.",
      "Jika konteks file tidak lengkap, sebutkan gap dan jangan mengarang struktur yang tidak tersedia.",
      `INVENTORY (${body.files.length} file):\n${inventory.slice(0, 190_000)}`
    ].join("\n\n");
    const result = await kyioGet("/api/v2/ai/gpt-5", prompt, 50_000);
    const text = extractText(result);
    if (!text) return NextResponse.json({ error: "Gateway tidak mengembalikan laporan teks yang dikenali." }, { status: 502 });
    return NextResponse.json({ report: text, filesAnalyzed: body.files.length, execution: "static-only" });
  } catch (error) {
    return NextResponse.json({ error: error instanceof Error ? error.message.slice(0, 350) : "Audit proyek gagal." }, { status: 400 });
  }
}
