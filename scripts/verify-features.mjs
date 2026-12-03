import { readFileSync, existsSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { join } from "node:path";

const root = process.cwd();
const read = (file) => readFileSync(join(root, file), "utf8");
const checks = [];
function check(name, ok, detail = "") {
  checks.push({ name, ok: Boolean(ok), detail });
}

const pkg = JSON.parse(read("package.json"));
const app = read("components/vulkanx-app.tsx");
const research = read("app/api/research/route.ts");
const search = read("app/api/research/search/route.ts");
const image = read("app/api/image/route.ts");
const render = read("app/api/media/render/route.ts");
const searchParser = read("lib/web-search-html.ts");
const stickerPack = read("lib/sticker-pack.ts");
const recorder = read("lib/recorder.ts");
const codeCinema = read("lib/code-cinema.ts");
const cinemaUi = read("components/code-cinema.tsx");
const sceneVideo = read("lib/scene-video.ts");

check("Project version", pkg.version === "1.7.0", `version=${pkg.version}`);
check("AI chat route preserved", existsSync(join(root, "app/api/ai/route.ts")), "route exists; this feature-fix release does not replace the AI chat route");
check("Keyword web search route", search.includes("parseDuckDuckGo") && search.includes("parseBing"));
check("Search parser host allow/deny logic", searchParser.includes("const BLOCKED_HOSTS") && searchParser.includes("export function parseDuckDuckGo") && searchParser.includes("export function parseBing"));
check("In-app website reader", research.includes("extractReadableText") && research.includes("domainRegistrationDate") && research.includes("publishedAt"));
check("Image proxy for sticker generation", image.includes("fetchImageAsDataUrl") && image.includes("data:${mime};base64"));
check("Sticker WebP export", app.includes("const exportSticker = async") && app.includes("muxAnimatedWebP"));
check("Sticker pack ZIP builder", app.includes("const addStickerToPack = async") && app.includes("const exportStickerPack = async") && app.includes("contents.json"));
check("Sticker pack constraints + manifest", stickerPack.includes("validateStickerPackAssets") && stickerPack.includes("buildStickerPackManifest") && stickerPack.includes("items.length > 30"));
check("Remotion source export", app.includes("const exportRemotionProject = async") && app.includes("src/Video.tsx"));
check("Quick storyboard (no AI call)", app.includes("const createQuickStoryboard = () =>"));
check("FFmpeg render endpoint", render.includes("export async function POST") && render.includes("drawtext") && render.includes("xfade"));
check("Browser video recorder (works on Vercel)", recorder.includes("new MediaRecorder") && recorder.includes("captureStream") && app.includes("const renderMediaInBrowser = async"));
check("Scene renderer (kinetic title + beat pulse)", sceneVideo.includes("createSceneVideo") && sceneVideo.includes("beatPulse"));
check("Code Cinema engine (typing + camera zoom)", codeCinema.includes("createCodeCinema") && codeCinema.includes("cam.zoom") && codeCinema.includes("tokenizeLine"));
check("Code Cinema logo button wired into coding output", cinemaUi.includes("CodeCinemaButton") && app.includes("<CodeCinemaButton") && app.includes("<CodeCinemaModal"));
check("WhatsApp .wastickers export + share", app.includes("const exportWaStickers = async") && app.includes("const shareAllStickers = async") && stickerPack.includes("buildWaStickersMeta"));
check("Audio beat analysis", app.includes("function analyzeBeatBuffer") && app.includes("const analyzeAudioTrack = async"));
check("MP4 browser preview + download", app.includes("video-output-player") && app.includes("Download MP4"));

const ffmpegPath = process.env.FFMPEG_PATH || "ffmpeg";
const filters = spawnSync(ffmpegPath, ["-hide_banner", "-filters"], { encoding: "utf8", maxBuffer: 4 * 1024 * 1024, timeout: 15_000 });
if (filters.error || filters.status !== 0) {
  check("FFmpeg executable", false, filters.error?.message || filters.stderr?.trim() || "FFmpeg not available");
  check("FFmpeg drawtext + xfade", false, "install a Termux/Linux FFmpeg build with libfreetype and xfade");
} else {
  const listing = `${filters.stdout || ""}\n${filters.stderr || ""}`;
  check("FFmpeg executable", true, ffmpegPath);
  check("FFmpeg drawtext + xfade", listing.includes("drawtext") && listing.includes("xfade"), listing.includes("drawtext") && listing.includes("xfade") ? "both required filters are present" : "missing drawtext and/or xfade");
}

for (const item of checks) {
  const marker = item.ok ? "PASS" : "FAIL";
  process.stdout.write(`${marker.padEnd(4)} ${item.name}${item.detail ? ` — ${item.detail}` : ""}\n`);
}
const failed = checks.filter((item) => !item.ok);
process.stdout.write(`\n${checks.length - failed.length}/${checks.length} checks passed.\n`);
if (failed.length) process.exitCode = 1;
