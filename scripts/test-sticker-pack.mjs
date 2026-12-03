import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const require = createRequire(import.meta.url);
const ts = require("typescript");
const root = dirname(dirname(fileURLToPath(import.meta.url)));
const source = readFileSync(join(root, "lib/sticker-pack.ts"), "utf8");
const js = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS } }).outputText;
const moduleLike = { exports: {} };
new Function("exports", js)(moduleLike.exports);
const { validateStickerPackAssets, buildStickerPackManifest } = moduleLike.exports;
const staticItems = [1, 2, 3].map((value) => ({ fileName: `sticker_${String(value).padStart(2, "0")}.webp`, animated: false, size: 95_000 }));
const animatedItems = staticItems.map((item) => ({ ...item, animated: true, size: 450_000 }));
const manifest = buildStickerPackManifest({ identifier: "com.imzyy.vulkanx.test", name: "IMZYY Pack", publisher: "IMZYY", animated: false, items: staticItems });
const checks = [
  ["Three static WebP assets accepted", validateStickerPackAssets(staticItems) === null],
  ["Three animated WebP assets accepted", validateStickerPackAssets(animatedItems) === null],
  ["Two-item pack rejected", Boolean(validateStickerPackAssets(staticItems.slice(0, 2)))],
  ["Mixed animated/static pack rejected", Boolean(validateStickerPackAssets([...staticItems.slice(0, 2), { ...staticItems[2], animated: true }]))],
  ["Oversized static asset rejected", Boolean(validateStickerPackAssets(staticItems.map((item) => ({ ...item, size: 100 * 1024 + 1 }))))],
  ["Manifest contains three sticker entries and tray image", manifest.sticker_packs[0].stickers.length === 3 && manifest.sticker_packs[0].tray_image_file === "tray.png"]
];
for (const [name, ok] of checks) process.stdout.write(`${ok ? "PASS" : "FAIL"} ${name}\n`);
if (checks.some(([, ok]) => !ok)) process.exit(1);
