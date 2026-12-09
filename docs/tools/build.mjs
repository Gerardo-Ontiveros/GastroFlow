// Usage: node build.mjs <input.md> <output.pdf> [--badge "..."] [--meta "..."]
// See README.md in this folder.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { marked } from "marked";
import hljs from "highlight.js";
import puppeteer from "puppeteer-core";

const HERE = path.dirname(fileURLToPath(import.meta.url));

// ----- Arguments -----
const args = process.argv.slice(2);
const flag = (name, fallback) => {
  const i = args.indexOf(`--${name}`);
  if (i === -1) return fallback;
  const value = args[i + 1];
  args.splice(i, 2);
  return value ?? fallback;
};
const badge = flag("badge", "GastroFlow · Proyecto final");
const meta = flag("meta", "Guía de estudio");
const [input, output] = args;
if (!input || !output) {
  console.error('Usage: node build.mjs <input.md> <output.pdf> [--badge "..."] [--meta "..."]');
  process.exit(1);
}

// ----- Browser (Edge or Chrome; override with BROWSER_PATH) -----
function findBrowser() {
  const candidates = [
    process.env.BROWSER_PATH,
    "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
    "C:/Program Files/Microsoft/Edge/Application/msedge.exe",
    "C:/Program Files/Google/Chrome/Application/chrome.exe",
    "C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    "/usr/bin/google-chrome",
    "/usr/bin/chromium",
  ];
  const found = candidates.find((p) => p && fs.existsSync(p));
  if (!found) throw new Error("No Chrome/Edge found. Set BROWSER_PATH to its executable.");
  return found;
}
const browserPath = findBrowser();

const work = fs.mkdtempSync(path.join(os.tmpdir(), "gastroflow-pdf-"));
const puppeteerConfig = path.join(work, "puppeteer.json");
fs.writeFileSync(puppeteerConfig, JSON.stringify({ executablePath: browserPath, args: ["--no-sandbox"] }));
const mermaidCli = path.join(HERE, "node_modules/@mermaid-js/mermaid-cli/src/cli.js");

// ----- 1. Mermaid blocks -> PNG (embedded as base64) -----
const source = fs.readFileSync(input, "utf8").replace(/\r\n/g, "\n");
let diagrams = 0;
const withImages = source.replace(/```mermaid\n([\s\S]*?)```/g, (_, code) => {
  diagrams++;
  const mmd = path.join(work, `d${diagrams}.mmd`);
  const png = path.join(work, `d${diagrams}.png`);
  fs.writeFileSync(mmd, code);
  execFileSync("node", [mermaidCli, "-i", mmd, "-o", png, "-p", puppeteerConfig,
    "-c", path.join(HERE, "mm.json"), "-s", "3", "-b", "white", "-q"], { stdio: "inherit" });
  const buf = fs.readFileSync(png);
  const widthPx = Math.round((buf.readUInt32BE(16) / 3) * 1.1); // natural size, so small diagrams stay small
  return `<figure><img style="width:min(100%,${widthPx}px)" src="data:image/png;base64,${buf.toString("base64")}"></figure>\n`;
}).replace(
  // Local images (![alt](img/x.png) or <img src="img/x.png">), relative to the .md: embedded as
  // base64, because the PDF page is loaded from memory and cannot resolve relative paths.
  /(!\[[^\]]*\]\(|<img\b[^>]*?\bsrc=")([^)"\s]+\.(png|jpe?g|gif|svg|webp))/gi,
  (match, prefix, ref, ext) => {
    if (/^(data:|https?:)/i.test(ref)) return match;
    const file = path.resolve(path.dirname(input), ref);
    if (!fs.existsSync(file)) throw new Error(`Image not found: ${ref} (${file})`);
    const mime = { jpg: "jpeg", svg: "svg+xml" }[ext.toLowerCase()] ?? ext.toLowerCase();
    return `${prefix}data:image/${mime};base64,${fs.readFileSync(file).toString("base64")}`;
  },
);

// ----- 2. Markdown -> HTML with syntax highlighting -----
const escapeHtml = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
const renderer = new marked.Renderer();
renderer.code = ({ text, lang }) => {
  const known = lang && hljs.getLanguage(lang) ? lang : null;
  const html = known ? hljs.highlight(text, { language: known }).value : escapeHtml(text);
  return `<pre><code class="hljs">${html}</code></pre>`;
};
const toc = [];
renderer.heading = ({ tokens, depth }) => {
  const text = marked.Parser.parseInline(tokens, renderer);
  const id = `s${toc.length}`;
  if (depth === 2) toc.push({ id, plain: text.replace(/<[^>]+>/g, "") });
  return `<h${depth}${depth === 2 ? ` id="${id}"` : ""}>${text}</h${depth}>`;
};
let body = marked.parse(withImages, { renderer });
// keep the paragraph that introduces a figure on the same page as the figure
body = body.replace(/<p>((?:(?!<\/p>)[\s\S])*)<\/p>\s*<figure>/g, '<p class="keep">$1</p>\n<figure>');

// Cover: "# Title — Subtitle", then the first paragraph. Both are removed from the body.
const h1 = body.match(/<h1[^>]*>([\s\S]*?)<\/h1>\s*(?:<p>([\s\S]*?)<\/p>)?\s*(?:<hr>)?/);
const [fullTitle = "", lead = ""] = [h1?.[1] ?? "Documento", h1?.[2] ?? ""];
const [title = fullTitle, subtitle = ""] = fullTitle.split(/\s+—\s+/);
if (h1) body = body.replace(h1[0], "");

const css = fs.readFileSync(path.join(HERE, "style.css"), "utf8");
const hlcss = fs.readFileSync(path.join(HERE, "node_modules/highlight.js/styles/github.css"), "utf8");
const html = `<!doctype html><html lang="es"><head><meta charset="utf-8"><style>${hlcss}${css}</style></head><body>
<section class="cover">
  <div class="badge">${badge}</div>
  <h1>${title}</h1>
  <h2 class="sub">${subtitle}</h2>
  <p class="lead">${lead.replace(/^<p>|<\/p>$/g, "")}</p>
  <p class="meta">${meta}</p>
</section>
<section class="toc"><h2 class="tochead">Índice</h2><ol>
${toc.map((t) => `<li><a href="#${t.id}">${t.plain.replace(/^\d+\.\s*/, "")}</a></li>`).join("\n")}
</ol></section>
<main>${body}</main></body></html>`;
fs.writeFileSync(path.join(work, "out.html"), html);

// ----- 3. HTML -> PDF -----
const browser = await puppeteer.launch({ executablePath: browserPath, args: ["--no-sandbox"] });
try {
  const page = await browser.newPage();
  await page.setContent(html, { waitUntil: "load" });
  fs.mkdirSync(path.dirname(path.resolve(output)), { recursive: true });
  await page.pdf({
    path: path.resolve(output), format: "A4", printBackground: true,
    margin: { top: "22mm", bottom: "22mm", left: "20mm", right: "20mm" },
    displayHeaderFooter: true,
    headerTemplate: "<div></div>",
    footerTemplate: `<div style="font-size:8px;color:#868e96;width:100%;text-align:center;font-family:Segoe UI,Arial">GastroFlow · ${title.replace(/<[^>]+>/g, "")} · <span class="pageNumber"></span></div>`,
  });
} finally {
  await browser.close();
  fs.rmSync(work, { recursive: true, force: true });
}
console.log(`OK: ${output} (${diagrams} diagrams)`);
