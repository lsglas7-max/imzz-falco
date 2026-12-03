import { NextResponse } from "next/server";
import { z } from "zod";
import { projectSchema } from "@/lib/schemas";
import { extractText, kyioGet } from "@/lib/kyio";
import { rateLimit, requestIp } from "@/lib/rate-limit";

export const runtime = "nodejs";
export const maxDuration = 60;

const patchSchema = z.object({
  summary: z.string().max(2_000).optional(),
  patches: z.array(z.object({ path: z.string().min(1).max(240), content: z.string().max(35_000), reason: z.string().max(800).optional() })).max(8)
});
function safePath(path: string) {
  const p = path.replace(/\\/g, "/");
  return !p.startsWith("/") && !p.split("/").some((part) => part === ".." || part === "node_modules" || part === ".git" || part === ".next" || part === ".vercel") && !/^(\.env($|\.)|.*\.(pem|key|p12|pfx|keystore)$)/i.test(p) && /^[\w.@+\-/]+$/.test(p);
}
function parseJson(text: string) {
  const clean = text.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "").trim();
  const first = clean.indexOf("{");
  const last = clean.lastIndexOf("}");
  return JSON.parse(first >= 0 && last > first ? clean.slice(first, last + 1) : clean);
}

export async function POST(request: Request) {
  const ip = requestIp(request);
  if (!rateLimit(`project-rebuild:${ip}`, 2, 60_000).allowed) return NextResponse.json({ error: "Batas PROJECT REBUILD tercapai. Coba satu menit lagi." }, { status: 429 });
  try {
    const body = projectSchema.parse({ ...(await request.json()), task: "rebuild" });
    if (body.files.some((file) => !safePath(file.path))) return NextResponse.json({ error: "Path file proyek tidak aman." }, { status: 400 });
    const inventory = body.files.map((file) => `### FILE: ${file.path}\n${file.content}`).join("\n\n");
    const prompt = [
      "You are a careful project repair engineer. Propose a minimal, coherent patch set based on the exact source files. Never claim that the code has been executed. Preserve conventions and compatibility. Do not include secrets or binary data.",
      "Return ONLY valid JSON: {\"summary\":\"...\",\"patches\":[{\"path\":\"relative/path\",\"content\":\"complete replacement file text\",\"reason\":\"why\"}]}. Limit to 8 files. If no safe repair can be proposed, return patches: [].",
      `REQUEST: ${body.prompt || "Audit dan perbaiki masalah yang terdeteksi."}`,
      `FILES:\n${inventory.slice(0, 170_000)}`
    ].join("\n\n");
    const result = await kyioGet("/api/v2/ai/gpt-5", prompt, 50_000);
    const text = extractText(result);
    if (!text) return NextResponse.json({ error: "Model tidak mengembalikan patch." }, { status: 502 });
    const parsed = patchSchema.parse(parseJson(text));
    if (parsed.patches.some((patch) => !safePath(patch.path))) return NextResponse.json({ error: "Model mengusulkan path yang tidak aman; patch ditolak." }, { status: 422 });
    const original = new Set(body.files.map((file) => file.path));
    const changed = parsed.patches.filter((patch) => original.has(patch.path));
    return NextResponse.json({ summary: parsed.summary ?? "Patch disiapkan.", patches: changed, note: "Patch hanya dikembalikan sebagai data. File asli tidak pernah ditimpa dan tidak ada source yang dieksekusi." });
  } catch (error) {
    return NextResponse.json({ error: error instanceof Error ? error.message.slice(0, 350) : "Project rebuild gagal." }, { status: 400 });
  }
}
