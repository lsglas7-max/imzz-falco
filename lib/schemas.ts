import { z } from "zod";

export const aiSchema = z.object({
  model: z.enum(["vulkanx", "vulkano", "terracortex", "triple"]),
  message: z.string().trim().min(1).max(12_000),
  context: z.string().max(24_000).optional(),
  history: z.array(z.object({ role: z.enum(["user", "assistant"]), content: z.string().max(4_000) })).max(8).optional()
});
export const searchSchema = z.object({ query: z.string().trim().min(2).max(300) });
export const imageSchema = z.object({ prompt: z.string().trim().min(3).max(700), aspectRatio: z.enum(["1:1", "16:9", "9:16", "4:3"]).default("1:1") });
export const projectSchema = z.object({
  task: z.enum(["audit", "rebuild"]),
  prompt: z.string().trim().max(2_000).optional(),
  files: z.array(z.object({ path: z.string().min(1).max(240), content: z.string().max(35_000) })).min(1).max(45)
}).refine((value) => value.files.reduce((sum, file) => sum + file.content.length, 0) <= 220_000, "Ukuran teks proyek terlalu besar.");
