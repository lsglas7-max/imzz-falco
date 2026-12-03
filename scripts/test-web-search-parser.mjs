import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const require = createRequire(import.meta.url);
const ts = require("typescript");
const root = dirname(dirname(fileURLToPath(import.meta.url)));
const source = readFileSync(join(root, "lib/web-search-html.ts"), "utf8");
const js = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS } }).outputText;
const moduleLike = { exports: {} };
new Function("exports", js)(moduleLike.exports);
const { parseDuckDuckGo, parseBing } = moduleLike.exports;

const ddg = `<div class="result"><a class="result__a" href="https://example.org/guide">Example &amp; Guide</a><a class="result__snippet">A useful page for parser tests.</a></div>`;
const bing = `<li class="b_algo"><h2><a href="https://example.net/article">Bing Article</a></h2><p>Readable Bing snippet.</p></li>`;
const blocked = `<div><a class="result__a" href="https://www.google.com/search?q=ignore">Search Engine Mirror</a></div>`;

const ddgResults = parseDuckDuckGo(ddg);
const bingResults = parseBing(bing);
const blockedResults = parseDuckDuckGo(blocked);
const checks = [
  ["DuckDuckGo result parsed", ddgResults.length === 1 && ddgResults[0].title === "Example & Guide" && ddgResults[0].url === "https://example.org/guide"],
  ["Bing result parsed", bingResults.length === 1 && bingResults[0].url === "https://example.net/article"],
  ["Search engine URL blocked", blockedResults.length === 0]
];
for (const [name, ok] of checks) process.stdout.write(`${ok ? "PASS" : "FAIL"} ${name}\n`);
if (checks.some(([, ok]) => !ok)) process.exit(1);
