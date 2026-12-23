// Builds dist/, the files the Worker serves: the page and what it loads, and nothing else (no tests,
// scripts or tooling). With SITE_ORIGIN (https://seaglass.example.com) the page gets its canonical
// address, the social preview's full address and a sitemap; with ACCOUNT_URL the "Open the account
// page" button and the menu's "Account" point there (without it they stay hidden).
import { cp, mkdir, readdir, readFile, rm, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";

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
const address = (file) => `${origin}/${file.replace(/(index)?\.html$/, "")}`;
let page = pages.get("index.html");
if (origin) {
  for (const [file, text] of pages) {
    let stamped = replaceOnce(text, 'content="assets/social.jpg"', `content="${origin}/assets/social.jpg"`);
    stamped = replaceOnce(stamped, '<meta name="twitter:card"', `<meta property="og:url" content="${address(file)}">\n  <link rel="canonical" href="${address(file)}">\n  <meta name="twitter:card"`);
    pages.set(file, stamped);
  }
  page = pages.get("index.html");
  await writeFile(path.join(dist, "robots.txt"), `User-agent: *\nAllow: /\nSitemap: ${origin}/sitemap.xml\n`);
  await writeFile(path.join(dist, "sitemap.xml"), `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${[...pages.keys()].map((file) => `<url><loc>${address(file)}</loc></url>`).join("")}</urlset>\n`);
} else {
  await cp(path.join(root, "robots.txt"), path.join(dist, "robots.txt"));
}
if (account) {
  if (!/^https:\/\/[a-z0-9.-]+(\/[\w./-]*)?$/i.test(account)) throw new Error("ACCOUNT_URL isn't an https address.");
  const link = 'href="#premium" data-stamp="account" hidden>';
  if (page.split(link).length !== 3) throw new Error("The page no longer has its two links to the account page");
  page = page.replaceAll(link, `href="${account}" data-stamp="account">`);
}
// The Windows installer and the Android APK: their releases (windows-vX.Y.Z, android-vX.Y.Z) are never
// the repository's "Latest", so there's no fixed address for the newest one. The page links the list of
// each app's releases; when GitHub answers, the build points those links straight at the newest file
// instead. (Each of these releases deploys the page again, so the link follows it.)
const downloads = [
  { name: "Windows", tag: /^windows-v(\d+\.\d+\.\d+)$/, file: () => "Seaglass-Setup.exe",
    link: 'href="https://github.com/Foglio24/onda/releases?q=windows-v&amp;expanded=true" data-windows-download' },
  { name: "Android", tag: /^android-v(\d+\.\d+\.\d+)$/, file: (version) => `Seaglass-${version}.apk`,
    link: 'href="https://github.com/Foglio24/onda/releases?q=android-v&amp;expanded=true" data-android-download' },
];
for (const { name, link } of downloads) if (!page.includes(link)) throw new Error(`The page no longer has its ${name} download link`);
try {
  const response = await fetch("https://api.github.com/repos/Foglio24/onda/releases?per_page=60", {
    // In CI the workflow's token, so the lookup isn't held to the shared limit of anonymous calls.
    headers: {
      Accept: "application/vnd.github+json", "User-Agent": "seaglass-site-build",
      ...(process.env.GITHUB_TOKEN ? { Authorization: `Bearer ${process.env.GITHUB_TOKEN}` } : {}),
    },
    signal: AbortSignal.timeout(10_000),
  });
  if (!response.ok) throw new Error(`GitHub answered ${response.status}`);
  const releases = (await response.json()).filter((release) => !release.draft && !release.prerelease);
  const order = (version) => version.split(".").reduce((sum, part) => sum * 1000 + Number(part), 0);
  for (const { name, tag, file, link } of downloads) {
    // The highest version, not the first listed: GitHub doesn't always list them in order.
    const newest = releases.map((release) => ({ release, version: tag.exec(release.tag_name)?.[1] }))
      .filter(({ release, version }) => version && release.assets?.some((asset) => asset.name === file(version)))
      .sort((a, b) => order(b.version) - order(a.version))[0];
    if (!newest) { console.log(`${name} download: the releases list (no release found)`); continue; }
    const url = `https://github.com/Foglio24/onda/releases/download/${newest.release.tag_name}/${file(newest.version)}`;
    page = page.replaceAll(link, link.replace(/href="[^"]*"/, `href="${url}"`));
    for (const [file, text] of pages) if (file !== "index.html") pages.set(file, text.replaceAll(link, link.replace(/href="[^"]*"/, `href="${url}"`)));
    console.log(`${name} download: ${newest.release.tag_name}`);
  }
} catch (error) {
  console.log(`Windows and Android downloads: the releases lists (${error.message})`);
}
pages.set("index.html", page);
for (const [file, text] of pages) await writeFile(path.join(dist, file), text);
console.log(`dist/ built${origin ? ` for ${origin}` : ""}${account ? `, account page ${account}` : ""}`);
