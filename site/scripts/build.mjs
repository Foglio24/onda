// Builds dist/, the files the Worker serves: the page and what it loads, and nothing else (no tests,
// scripts or tooling). With SITE_ORIGIN (https://seaglass.example.com) the page gets its canonical
// address, the social preview's full address and a sitemap; with ACCOUNT_URL the "Open the account
// page" button and the menu's "Account" point there (without it they stay hidden).
import { cp, mkdir, readdir, readFile, rm, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";
import { languages, localePath } from "./languages.mjs";
import { writeLanguages } from "./localize.mjs";
import { publishedDownloads } from "./releases.mjs";

const root = fileURLToPath(new URL("..", import.meta.url));
const dist = path.join(root, "dist");
const origin = (process.env.SITE_ORIGIN ?? "").replace(/\/$/, "");
const account = process.env.ACCOUNT_URL ?? "";

await rm(dist, { recursive: true, force: true });
await mkdir(dist, { recursive: true });
for (const name of ["index.html", "404.html", "style.css", "main.js", "boot.js", "_headers", "assets", "install"]) {
  await cp(path.join(root, name), path.join(dist, name), { recursive: true });
}

function replaceOnce(text, from, to) {
  if (!text.includes(from)) throw new Error(`The page no longer has ${from}`);
  return text.replace(from, to);
}

// Every page and its address: the page itself, and one guide for each device.
const pages = new Map();
for (const file of ["index.html", ...(await readdir(path.join(root, "install"))).sort().map((name) => `install/${name}`)]) {
  pages.set(file, await readFile(path.join(dist, file), "utf8"));
}
const pagePath = (file) => `/${file.replace(/(index)?\.html$/, "")}`;
let page = pages.get("index.html");
if (origin) {
  for (const [file, text] of pages) {
    const stamped = replaceOnce(text, 'content="assets/social.jpg"', `content="${origin}/assets/social.jpg"`);
    pages.set(file, stamped);
  }
  page = pages.get("index.html");
  await writeFile(path.join(dist, "robots.txt"), `User-agent: *\nAllow: /\nSitemap: ${origin}/sitemap.xml\n`);
  await writeFile(path.join(dist, "sitemap.xml"), `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${[...pages.keys()].flatMap((file) => Object.keys(languages).map((code) =>
    `<url><loc>${origin + localePath(code, pagePath(file))}</loc></url>`)).join("")}</urlset>\n`);
} else {
  await cp(path.join(root, "robots.txt"), path.join(dist, "robots.txt"));
}
if (account) {
  if (!/^https:\/\/[a-z0-9.-]+(\/[\w./-]*)?$/i.test(account)) throw new Error("ACCOUNT_URL isn't an https address.");
  const link = 'href="#premium" data-stamp="account" hidden>';
  if (page.split(link).length !== 3) throw new Error("The page no longer has its two links to the account page");
  page = page.replaceAll(link, `href="${account}" data-stamp="account">`);
}
pages.set("index.html", page);
let downloads;
try {
  downloads = await publishedDownloads();
} catch (error) {
  // Local offline previews may use the release lists. Never deploy a fallback.
  if (process.env.GITHUB_TOKEN) throw error;
  console.warn(`Using the release lists for local preview: ${error.message}`);
}
for (const [key, url] of Object.entries(downloads ?? {})) {
  const guide = key === "android32" ? "android" : key;
  for (const file of ["index.html", `install/${guide}.html`]) {
    const text = pages.get(file);
    const marker = `data-${key}-download`;
    const href = `href="${url}"`;
    if (key === "iphone" || key === "mac") {
      if (!text.includes(href)) throw new Error(`Missing ${key} permalink in ${file}`);
    } else {
      const fallback = `href="https://github.com/Foglio24/onda/releases?q=${guide}-v&amp;expanded=true" ${marker}`;
      pages.set(file, replaceOnce(text, fallback, `${href} ${marker}`));
    }
  }
  console.log(`${key}: ${url}`);
}
pages.set("404.html", await readFile(path.join(root, "404.html"), "utf8"));
await writeLanguages(root, dist, pages, origin);
console.log(`dist/ built${origin ? ` for ${origin}` : ""}${account ? `, account page ${account}` : ""}`);
