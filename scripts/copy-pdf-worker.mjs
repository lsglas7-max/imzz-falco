import { access, copyFile, mkdir } from "node:fs/promises";
import { join } from "node:path";

const source = join(process.cwd(), "node_modules", "pdfjs-dist", "legacy", "build", "pdf.worker.mjs");
const publicDir = join(process.cwd(), "public");
const target = join(publicDir, "pdf.worker.mjs");

try {
  await access(source);
  await mkdir(publicDir, { recursive: true });
  await copyFile(source, target);
  console.log("[VULKANX] PDF.js worker copied to public/pdf.worker.mjs");
} catch (error) {
  console.error("[VULKANX] Could not prepare the PDF.js worker.");
  console.error("Make sure pdfjs-dist is installed and run npm install again.");
  throw error;
}
