// The website's checks: the page's text and files first (no browser), then the page itself in
// Chromium, on a computer and on a phone, served with the headers it is deployed with.
//
//   npm test                      from site/ (needs `npx playwright install chromium` the first time)
//   SHOTS=/some/dir npm test      also saves screenshots there
import { execFileSync } from "node:child_process";
import { createRequire } from "node:module";
import { existsSync, mkdirSync, readFileSync, readdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";
import { parseRange } from "../scripts/range.mjs";
import { resolveDownloads } from "../scripts/releases.mjs";
import { serve } from "../scripts/serve-lib.mjs";

const root = fileURLToPath(new URL("..", import.meta.url));
const shots = process.env.SHOTS || path.join(root, "tests", "out");
let failures = 0;
let checks = 0;

function check(ok, message) {
  checks++;
  if (!ok) {
    failures++;
    console.error(`  ✗ ${message}`);
  }
}
const section = (name) => console.log(`\n${name}`);

// ---------------------------------------------------------------------------------------------
section("Text and files");
const html = readFileSync(path.join(root, "index.html"), "utf8");
const css = readFileSync(path.join(root, "style.css"), "utf8");

check(!existsSync(path.join(root, "i18n.js")) && !/data-i18n|data-lang/.test(html), "the page is in English only");
check(/<html lang="en"/.test(html), "the page declares English");
const visible = html.replace(/<(script|style|svg)[\s\S]*?<\/\1>/g, "").replace(/<[^>]+>/g, " ");
const italian = visible.match(/\b(il|della|delle|degli|che|per|con|sono|nel|nella|non|una|uno|gli)\b/g) ?? [];
check(italian.length < 3, `Italian words in the page: ${[...new Set(italian)].join(", ")}`);
check(/not affiliated/i.test(html), "the page says Seaglass isn't affiliated");
check(/<p class="fine">An unofficial, independent project: not affiliated with Google, YouTube, Spotify or Apple\./.test(html) && /<p class="disclaimer">Seaglass is an independent personal project, not affiliated with or endorsed by Google, YouTube, YouTube Music, Spotify, Apple, Patreon, Last\.fm or LRCLIB/.test(html), "the non-affiliation notice is in the hero and the footer");
check((html.match(/<h1[\s>]/g) ?? []).length === 1, "one h1");
check(/<meta name="description" content="[^"]{60,}/.test(html), "a meta description");
check(!/\sstyle="/.test(html), "no inline style attributes (the content security policy forbids them)");
check(!/<script(?![^>]*\ssrc=)(?! type="application\/ld\+json">)[^>]*>/.test(html), "no inline scripts");
// What people search for: a YouTube Music app, said to be unofficial.
check(/<title>[^<]*unofficial YouTube Music[^<]*<\/title>/i.test(html), "the title says it plays YouTube Music, unofficially");
check(/<meta name="description" content="[^"]*unofficial YouTube Music/i.test(html), "the description says it too");
check(/unofficial YouTube Music/i.test(html.slice(html.indexOf("<h1"), html.indexOf("<!-- Highlights"))), "the top of the page says it too");
check(/7 days free/i.test(visible.slice(visible.indexOf("Free to play"))), "Premium names its free trial");
const app = JSON.parse(html.match(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/)?.[1] ?? "{}");
check(app["@type"] === "SoftwareApplication" && app.name === "Seaglass" && app.offers?.price === "0" && /Windows/.test(app.operatingSystem) && /unofficial/i.test(app.description) && !app.aggregateRating, "search engines are told what Seaglass is");
for (const image of html.matchAll(/<img\b[^>]*>/g)) check(/\salt="/.test(image[0]), `an image has no alt: ${image[0].slice(0, 60)}`);

const allowedHosts = new Set(["github.com", "raw.githubusercontent.com", "altdirect.app", "buymeacoffee.com", "altstore.io", "sidestore.io", "sideloadly.io", "schema.org"]);
for (const match of html.matchAll(/(?:href|src|content)="(https?:\/\/[^"]+)"/g)) {
  check(allowedHosts.has(new URL(match[1].replace(/&amp;/g, "&")).hostname), `an address outside the allowed list: ${match[1]}`);
}
for (const match of html.matchAll(/(?:href|src)="([^"#:]+)"/g)) {
  if (match[1].startsWith("/install/")) continue; // checked with the guides, below
  check(existsSync(path.join(root, match[1].replace(/\?.*$/, ""))), `${match[1]} is referenced but missing`);
}
check(!/url\(\s*["']?https?:/.test(css) && !/@import/.test(css), "the stylesheet loads nothing from elsewhere");
for (const id of html.matchAll(/\sid="([^"]+)"/g)) check(html.split(`id="${id[1]}"`).length === 2, `id ${id[1]} is used twice`);
for (const target of html.matchAll(/href="#([^"]+)"/g)) check(html.includes(`id="${target[1]}"`), `#${target[1]} has no target`);
const weigh = (keep) => readdirSync(path.join(root, "assets"), { recursive: true }).filter(keep).reduce((sum, name) => {
  try { return sum + readFileSync(path.join(root, "assets", name)).length; } catch { return sum; }
}, 0);
// Most pictures load only when they come near the screen; the film only when it is opened.
const imageBytes = weigh((name) => !name.endsWith(".mp4"));
check(imageBytes < 2_200_000, `the images weigh ${(imageBytes / 1e6).toFixed(1)} MB`);
const filmBytes = weigh((name) => name.endsWith(".mp4"));
check(filmBytes > 0 && filmBytes < 8_000_000, `the film weighs ${(filmBytes / 1e6).toFixed(1)} MB`);
for (const name of readdirSync(path.join(root, "assets", "shots"))) check(html.includes(`assets/shots/${name}`), `${name} isn't used by the page`);
for (const [style, mode] of ["seaglass", "classic", "material"].flatMap((style) => [[style, "dark"], [style, "light"]])) {
  check(html.includes(`data-look="${style}" data-mode="${mode}"`), `the ${style} look in ${mode} isn't shown`);
}

// Where the build writes the account page's address and the newest downloads (scripts/build.mjs).
check(html.split('href="#premium" data-stamp="account" hidden>').length === 3, "the menu and Premium link the account page");
check(html.includes('id="accountLink"'), "the account page's button is there");
for (const app of ["windows", "android"]) check(html.includes(`href="https://github.com/Foglio24/onda/releases?q=${app}-v&amp;expanded=true" data-${app}-download>`), `the ${app} download is there`);

check(html.includes("data-android32-download>") && !/shots\/(android-|mac-)?onda-/.test(html), "32-bit Android link and current artwork");
section("Release selection");
{
  const release = (tag_name, ...files) => ({
    tag_name, assets: files.map((name) => ({ name, state: "uploaded", size: 42 })),
  });
  const releases = [
    release("v1.0.0", "Seaglass.ipa", "Seaglass-mac.zip"),
    release("android-v1.9.9", "Seaglass-1.9.9.apk", "Seaglass-1.9.9-32bit.apk"),
    release("windows-v1.2.3", "Seaglass-Setup.exe"),
    { ...release("windows-v1.3.0"), draft: true },
    { ...release("android-v2.0.0"), prerelease: true },
    release("android-v1.10.0", "Seaglass-1.10.0.apk", "Seaglass-1.10.0-32bit.apk"),
  ];
  const links = resolveDownloads(releases, "v1.0.0");
  check(links.iphone.endsWith("/latest/download/Seaglass.ipa") && links.mac.endsWith("/latest/download/Seaglass-mac.zip"), "Apple follows latest");
  check(links.android.endsWith("/android-v1.10.0/Seaglass-1.10.0.apk") && links.android32.endsWith("/android-v1.10.0/Seaglass-1.10.0-32bit.apk"), "both APKs use the highest stable version");
  check(links.windows.endsWith("/windows-v1.2.3/Seaglass-Setup.exe"), "Windows ignores drafts");
  for (const [data, latest, reason] of [
    [releases, "windows-v1.2.3", "GitHub latest"],
    [[...releases, release("android-v1.10.1", "Seaglass-1.10.1.apk")], "v1.0.0", "Missing Seaglass-1.10.1-32bit.apk"],
  ]) {
    let message = "";
    try { resolveDownloads(data, latest); } catch (error) { message = error.message; }
    check(message.startsWith(reason), `rejects inconsistent releases: ${reason}`);
  }
}

section("The installation guides");
const guides = { iphone: "iPhone", mac: "Mac", android: "Android", windows: "Windows" };
const described = new Set([html.match(/<meta name="description" content="([^"]+)"/)[1]]);
for (const [name, device] of Object.entries(guides)) {
  const file = path.join(root, "install", `${name}.html`);
  const guide = existsSync(file) ? readFileSync(file, "utf8") : "";
  check(html.includes(`href="/install/${name}"`), `the page links the ${device} guide`);
  check(new RegExp(`<title>[^<]*${device}[^<]*</title>`).test(guide) && (guide.match(/<h1[\s>]/g) ?? []).length === 1, `the ${device} guide has its title`);
  check(/unofficial/i.test(guide) && /not affiliated with or endorsed by Google, YouTube/.test(guide), `the ${device} guide says Seaglass is unofficial`);
  check(!/\sstyle="/.test(guide) && !/<script(?![^>]*\ssrc=)[^>]*>/.test(guide), `the ${device} guide keeps to the content security policy`);
  const description = guide.match(/<meta name="description" content="([^"]{60,})"/)?.[1];
  check(description && !described.has(description), `the ${device} guide has a description of its own`);
  described.add(description);
  for (const image of guide.matchAll(/<img\b[^>]*>/g)) check(/\salt="/.test(image[0]), `an image in the ${device} guide has no alt`);
  for (const match of guide.matchAll(/(?:href|src)="([^"]+)"/g)) {
    const address = match[1].replace(/&amp;/g, "&");
    if (/^https?:/.test(address)) { check(allowedHosts.has(new URL(address).hostname), `an address outside the allowed list: ${address}`); continue; }
    const [place, target] = address.split("#");
    if (place === "/" || !place) check(!target || (place ? html : guide).includes(`id="${target}"`), `${address} has no target`);
    else check(existsSync(path.join(root, place)) || existsSync(path.join(root, `${place}.html`)), `${address} is referenced but missing`);
  }
}

section("What is published");
{
  // The build with a domain: every page has its own address, in the sitemap too.
  execFileSync(process.execPath, [path.join(root, "scripts", "build.mjs")], { env: { ...process.env, SITE_ORIGIN: "https://site.test", ACCOUNT_URL: "https://account.test" }, stdio: "ignore" });
  const built = (name) => existsSync(path.join(root, "dist", name)) ? readFileSync(path.join(root, "dist", name), "utf8") : "";
  const map = built("sitemap.xml");
  for (const marker of ["android", "android32", "windows"]) {
    const guide = marker === "android32" ? "android" : marker;
    const link = (text) => text.match(new RegExp(`href="([^"]+)" data-${marker}-download`))?.[1];
    const url = link(built("index.html"));
    check(url && url === link(built(`install/${guide}.html`)), `same ${marker} download on home and guide`);
  }
  for (const [name, address] of [["index.html", "/"], ...Object.keys(guides).map((name) => [`install/${name}.html`, `/install/${name}`])]) {
    check(map.includes(`<loc>https://site.test${address}</loc>`), `${address} is in the sitemap`);
    const page = built(name);
    check(page.includes(`<link rel="canonical" href="https://site.test${address}">`) && page.includes(`<meta property="og:url" content="https://site.test${address}">`), `${address} has its address`);
    check(page.includes('content="https://site.test/assets/social.jpg"'), `${address} has its preview's image`);
  }
}

section("The film in parts");
const parts = [["bytes=0-1", { start: 0, end: 1 }], ["bytes=90-", { start: 90, end: 99 }], ["bytes=-10", { start: 90, end: 99 }], ["bytes=0-500", { start: 0, end: 99 }],
  ["bytes=100-", "unsatisfiable"], ["bytes=-0", "unsatisfiable"], ["bytes=5-2", null], ["bytes=0-1,4-5", null], ["bytes=-", null], [null, null]];
for (const [asked, part] of parts) check(JSON.stringify(parseRange(asked, 100)) === JSON.stringify(part), `the range ${asked} of 100 bytes`);
{
  const { default: worker } = await import("../worker.js");
  const env = { ASSETS: { fetch: async (request) => (request.headers.has("Range") ? new Response("no", { status: 500 }) : new Response("0123456789", { headers: { "Content-Type": "video/mp4", "Content-Length": "10" } })) } };
  const ask = (range, method = "GET") => worker.fetch(new Request("https://x.test/assets/film/a.mp4", { method, headers: range ? { Range: range } : {} }), env);
  const middle = await ask("bytes=2-4");
  check(middle.status === 206 && (await middle.text()) === "234" && middle.headers.get("Content-Range") === "bytes 2-4/10" && middle.headers.get("Content-Length") === "3" && middle.headers.get("Content-Type") === "video/mp4", "the Worker sends the part asked for");
  const all = await ask(null);
  check(all.status === 200 && (await all.text()) === "0123456789" && all.headers.get("Accept-Ranges") === "bytes", "the Worker sends the whole film");
  check((await ask("bytes=10-")).status === 416, "the Worker refuses a part past the end");
}

// ---------------------------------------------------------------------------------------------
section("The page in a browser");
let playwright;
for (const base of [import.meta.url, "/opt/node22/lib/node_modules/", process.env.PLAYWRIGHT_PATH ? process.env.PLAYWRIGHT_PATH + "/" : null]) {
  if (!base) continue;
  try { playwright = createRequire(base.startsWith("file:") ? base : `file://${base}`)("playwright"); break; } catch { /* try the next place */ }
}
if (!playwright) {
  console.error("  ✗ Playwright isn't installed (npm ci, then npx playwright install chromium).");
  process.exit(1);
}

mkdirSync(shots, { recursive: true });
const server = await serve(path.join(root));
const browser = await playwright.chromium.launch();

async function scrollThrough(page) {
  const height = await page.evaluate(() => document.documentElement.scrollHeight);
  for (let y = 0; y < height; y += 500) {
    await page.evaluate((top) => window.scrollTo(0, top), y);
    await page.waitForTimeout(60);
  }
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.waitForTimeout(300);
}

async function open(options, label) {
  const context = await browser.newContext({ ...options, locale: "en-GB" });
  const page = await context.newPage();
  const problems = [];
  page.on("console", (message) => { if (["error", "warning"].includes(message.type())) problems.push(`${message.type()}: ${message.text()}`); });
  page.on("pageerror", (error) => problems.push(`exception: ${error.message}`));
  page.on("requestfailed", (request) => {
    // Closing the film while it is still loading stops its download: that is meant.
    if (request.url().endsWith("/assets/film/seaglass.mp4") && request.failure()?.errorText === "net::ERR_ABORTED") return;
    problems.push(`request failed: ${request.url()}`);
  });
  page.on("response", (response) => { if (response.status() >= 400) problems.push(`${response.status()}: ${response.url()}`); });
  await page.goto(server.url + "/", { waitUntil: "load" });
  return { context, page, problems, label };
}

// The two at the same time: each has its own browser context.
await Promise.all([
  ["computer", { viewport: { width: 1440, height: 900 }, userAgent: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140" }],
  ["phone", { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 2, userAgent: "Mozilla/5.0 (Linux; Android 16; Pixel) Chrome/140 Mobile" }],
].map(async ([label, options]) => {
  section(`  ${label}`);
  const { context, page, problems } = await open(options, label);
  await page.waitForTimeout(500);
  check(await page.locator("h1").innerText() === "Make every playlist flow.", "the title reads right");
  await page.screenshot({ path: path.join(shots, `${label}-top.png`) });

  await scrollThrough(page);
  check(await page.evaluate((width) => document.documentElement.scrollWidth <= width && window.innerWidth === width, options.viewport.width), "nothing makes the page scroll sideways");
  check(await page.locator(".reveal:not(.in)").count() === 0, "everything has appeared after scrolling");
  const broken = async () => {
    // The screenshots in a reel load as it scrolls to them: scroll each one that shows, to its end.
    for (const reel of await page.locator(".reel:visible, .gallery").all()) {
      await reel.scrollIntoViewIfNeeded();
      for (const share of [0.25, 0.5, 0.75, 1, 0]) {
        await reel.evaluate((el, at) => { el.scrollLeft = (el.scrollWidth - el.clientWidth) * at; }, share);
        await page.waitForTimeout(150);
      }
    }
    await page.waitForTimeout(250);
    return page.evaluate(() => Array.from(document.images)
      .filter((image) => image.offsetParent !== null && (!image.complete || image.naturalWidth === 0)).map((image) => image.getAttribute("src")));
  };
  check((await broken()).length === 0, `images that didn't load: ${(await broken()).join(", ")}`);

  // The mix animation draws, and moves.
  const frame = () => page.evaluate(() => {
    const canvas = document.querySelector("#mixCanvas");
    const copy = document.createElement("canvas");
    copy.width = canvas.width;
    copy.height = canvas.height;
    const reader = copy.getContext("2d", { willReadFrequently: true });
    reader.drawImage(canvas, 0, 0);
    const data = reader.getImageData(0, 0, copy.width, copy.height).data;
    let sum = 0, lit = 0;
    for (let i = 0; i < data.length; i += 16) { sum = (sum + data[i] * 3 + data[i + 1] * 5 + data[i + 2] * 7 + data[i + 3]) % 1e9; if (data[i + 3] > 0) lit++; }
    return { sum, lit };
  });
  await page.locator("#mixStage").scrollIntoViewIfNeeded();
  await page.waitForTimeout(900);
  const first = await frame();
  await page.waitForTimeout(1200);
  const second = await frame();
  check(first.lit > 2000, "the mix animation draws something");
  check(first.sum !== second.sum, "the mix animation moves");
  check(/BPM$/.test(await page.locator("#mixReadout").innerText()), "the mix shows a tempo");
  await page.locator("#mixStage").screenshot({ path: path.join(shots, `${label}-mix.png`) });

  // Tempo: ±15 % and the key lock.
  await page.locator("#tRange").evaluate((input) => { input.value = "15"; input.dispatchEvent(new Event("input", { bubbles: true })); });
  check(await page.locator("#tBpm").innerText() === "142.6", "tempo +15 % of 124 BPM is 142.6");
  check(await page.locator("#tSpeed").innerText() === "+15%", "tempo shows +15%");
  check(await page.locator("#tPitch").innerText() === "original key", "the key stays with the lock on");
  await page.locator("label.switch").click();
  check(/^\+2\.42 st$/.test(await page.locator("#tPitch").innerText()), "the pitch moves with the lock off");
  await page.locator("#tRange").evaluate((input) => { input.value = "-8"; input.dispatchEvent(new Event("input", { bubbles: true })); });
  check(await page.locator("#tBpm").innerText() === "114.1", "tempo −8 % of 124 BPM is 114.1");

  // The highlights: the dots move them, and the button stops and starts them.
  check(await page.locator("#dots .dots button").count() === await page.locator(".slide").count(), "a dot for each highlight");
  await page.locator("#gallery").scrollIntoViewIfNeeded();
  await page.locator("#dots .dots button").nth(2).click();
  await page.waitForTimeout(1100);
  check(await page.locator("#dots .dots button").nth(2).getAttribute("aria-current") === "true", "the third dot is the current one");
  const third = await page.locator(".slide").nth(2).boundingBox();
  check(third.x >= 0 && third.x < options.viewport.width / 2, "the third highlight is on screen");
  check(await page.locator("#dotsPlay").getAttribute("aria-label") === "Play the highlights", "choosing a highlight stops them");
  await page.screenshot({ path: path.join(shots, `${label}-highlights.png`) });
  await page.locator("#dotsPlay").click();
  check(await page.locator("#dotsPlay").getAttribute("aria-label") === "Pause the highlights", "the button starts them again");
  await page.locator("#dotsPlay").click();

  await page.locator('[data-step="-1"]').click();
  await page.waitForTimeout(900);
  check(await page.locator("#dots .dots button").nth(1).getAttribute("aria-current") === "true", "previous highlight button");

  // The looks.
  check(await page.locator('#lookStage').getAttribute("data-look") === "material", "Material You is the initial preview");
  await page.locator("#lookBar").scrollIntoViewIfNeeded();
  for (const [style, mode] of [["material", "dark"], ["classic", "light"], ["seaglass", "light"]]) {
    await page.locator(`[data-set-look="${style}"]`).click();
    await page.locator(`[data-set-mode="${mode}"]`).click();
    await page.waitForTimeout(700);
    check(await page.locator(".look:visible").count() === 1 && await page.locator(`.look[data-look="${style}"][data-mode="${mode}"]`).isVisible(), `the ${style} look in ${mode} shows alone`);
    check((await broken()).length === 0, `${style} ${mode} images that didn't load: ${(await broken()).join(", ")}`);
    await page.locator("#looks").screenshot({ path: path.join(shots, `${label}-look-${style}-${mode}.png`) });
  }

  // The film opens over the page, loads only then, and stops when closed.
  check(await page.locator("#filmVideo").getAttribute("src") === null, "the film isn't loaded before it is asked for");
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.locator(".hero [data-film]").click();
  await page.waitForTimeout(700);
  check(await page.locator("#film").evaluate((dialog) => dialog.open), "the film opens");
  check(await page.locator("#filmVideo").getAttribute("src") === "assets/film/seaglass.mp4", "it is the film");
  await page.screenshot({ path: path.join(shots, `${label}-film.png`) });
  await page.locator("#filmClose").click();
  await page.waitForTimeout(200);
  check(await page.locator("#filmVideo").evaluate((video) => video.paused) && !(await page.locator("#film").evaluate((dialog) => dialog.open)), "the film closes and stops");

  // Equaliser.
  await page.locator("#eq").scrollIntoViewIfNeeded();
  await page.locator('[data-eq="bass"]').click();
  check(await page.locator('[data-eq="bass"]').getAttribute("aria-pressed") === "true", "the bass preset is selected");
  await page.waitForTimeout(900);
  const bars = await page.locator("#eq .rail i").evaluateAll((bars) => bars.map((bar) => bar.getBoundingClientRect().height));
  check(bars[0] > bars[5] + 20, "the bass preset raises the low band above the high one");
  await page.screenshot({ path: path.join(shots, `${label}-eq.png`) });

  const mine = label === "phone" ? "android" : "windows";
  check(await page.locator(`#get-${mine}`).getAttribute("aria-selected") === "true" && await page.locator(`#get-panel-${mine}`).isVisible(), `${mine} is chosen for a visitor on ${mine}`);

  // Devices.
  await page.locator("#tabs").scrollIntoViewIfNeeded();
  await page.locator("#tab-mac").click();
  check(await page.locator("#panel-mac").isVisible() && !(await page.locator("#panel-ios").isVisible()), "the Mac tab shows the Mac");
  await page.locator("#panel-mac").scrollIntoViewIfNeeded();
  await page.waitForTimeout(500);
  check((await broken()).length === 0, `Mac images that didn't load: ${(await broken()).join(", ")}`);
  await page.screenshot({ path: path.join(shots, `${label}-mac.png`) });
  await page.locator("#tab-mac").press("ArrowRight");
  check(await page.locator("#panel-android").isVisible(), "the arrow key moves to Android");
  check(await page.locator("#tab-android").getAttribute("aria-selected") === "true", "the Android tab is selected");
  await page.locator("#panel-android").scrollIntoViewIfNeeded();
  await page.waitForTimeout(500);
  check((await broken()).length === 0, `Android images that didn't load: ${(await broken()).join(", ")}`);
  check(await page.locator("#get-panel-android [data-android32-download]").isVisible(), "keyboard choice offers both Android builds");
  await page.locator("#tab-ios").click();

  // Getting Seaglass: the visitor's own device first, any other a tap away.
  check(await page.locator("#get-ios").getAttribute("aria-selected") === "true", "device selection also selects its installer");
  await page.locator(`#get-${mine}`).click();
  check(await page.locator(`#panel-${mine}`).isVisible(), "choosing a download also changes the device preview");
  check(await page.locator("#install [role=tabpanel]:visible").count() === 1, "one way to get it at a time");
  await page.locator("#install").screenshot({ path: path.join(shots, `${label}-install.png`) });
  await page.locator("#compare").screenshot({ path: path.join(shots, `${label}-compare.png`) });
  await page.locator("#get-ios").click();

  // The AltStore address.
  await context.grantPermissions(["clipboard-read", "clipboard-write"]).catch(() => {});
  await page.locator("#copyAlt").scrollIntoViewIfNeeded();
  await page.locator("#copyAlt").click();
  await page.waitForTimeout(200);
  check((await page.locator("#copied").innerText()) === "Copied", "copying the source address says so");

  // FAQ.
  await page.locator("#faq summary").first().click();
  check(await page.locator("#faq details").first().evaluate((details) => details.open), "a question opens");

  if (label === "phone") {
    await page.evaluate(() => window.scrollTo(0, 0));
    await page.locator("#burger").click();
    check(await page.locator("#links").isVisible(), "the menu opens on a phone");
    await page.locator("#links a").first().click();
    await page.waitForTimeout(300);
    check(!(await page.locator("#links").isVisible()), "the menu closes after a choice");
  }

  await page.evaluate(() => window.scrollTo(0, 0));
  await page.waitForTimeout(400);
  await page.screenshot({ path: path.join(shots, `${label}-full.png`), fullPage: true });
  check(problems.length === 0, `the browser reported: ${problems.join(" | ")}`);
  await context.close();
}));

section("  iPad with a desktop user agent");
{
  const { context, page } = await open({ viewport: { width: 820, height: 1180 }, hasTouch: true, userAgent: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15) AppleWebKit/605.1.15" }, "tablet");
  check(await page.locator("#get-panel-ios").isVisible(), "a touch iPad gets the iPhone and iPad download");
  await page.locator('[data-device="windows"]').click();
  check(await page.locator("#get-panel-windows").isVisible(), "a platform shortcut overrides automatic detection");
  await context.close();
}

section("  reduced motion");
{
  const { context, page, problems } = await open({ viewport: { width: 1280, height: 800 }, reducedMotion: "reduce" }, "reduced");
  await page.waitForTimeout(400);
  check(await page.locator(".reveal:not(.in)").count() === 0, "everything is shown at once");
  const moving = await page.evaluate(() => Array.from(document.querySelectorAll(".disc, .look, .lineup img")).filter((el) => getComputedStyle(el).animationName !== "none").length);
  check(moving === 0, "nothing keeps animating");
  const a = await page.evaluate(() => document.querySelector("#mixReadout").textContent);
  await page.waitForTimeout(800);
  check(a === await page.evaluate(() => document.querySelector("#mixReadout").textContent), "the mix animation stays still");
  check(problems.length === 0, `the browser reported: ${problems.join(" | ")}`);
  await context.close();
}

section("  without JavaScript");
{
  const context = await browser.newContext({ javaScriptEnabled: false, viewport: { width: 1280, height: 800 } });
  const page = await context.newPage();
  await page.goto(server.url + "/");
  check(await page.locator("h1").innerText() === "Make every playlist flow.", "the title is there");
  check(await page.locator(".reveal").first().evaluate((el) => getComputedStyle(el).opacity) === "1", "nothing is hidden waiting for a script");
  check(await page.locator("#install .btn:visible").count() === 5, "every download is there");
  check(await page.locator(".hero [data-film]").getAttribute("href") === "assets/film/seaglass.mp4", "the film's link opens the file");
  check(await page.locator(".look:visible").count() === 6, "every look is shown");
  await context.close();
}

section("  the installation guides");
await Promise.all(Object.entries(guides).flatMap(([name, device]) => [1280, 390].map(async (width) => {
  const context = await browser.newContext({ viewport: { width, height: 844 }, isMobile: width === 390 });
  const page = await context.newPage();
  const problems = [];
  page.on("console", (message) => { if (["error", "warning"].includes(message.type())) problems.push(message.text()); });
  page.on("response", (response) => { if (response.status() >= 400) problems.push(`${response.status()}: ${response.url()}`); });
  await page.goto(`${server.url}/install/${name}`);
  check((await page.locator("h1").innerText()).includes(device), `the ${device} guide opens (${width})`);
  check(await page.evaluate((width) => document.documentElement.scrollWidth <= width, width), `the ${device} guide doesn't scroll sideways (${width})`);
  check(await page.locator("main .btn:visible").count() >= 1, `the ${device} guide has its download (${width})`);
  await page.screenshot({ path: path.join(shots, `guide-${name}-${width}.png`), fullPage: true });
  check(problems.length === 0, `the browser reported on the ${device} guide: ${problems.join(" | ")}`);
  await context.close();
})));

section("  a page that doesn't exist");
{
  const context = await browser.newContext();
  const page = await context.newPage();
  const response = await page.goto(server.url + "/nothing-here");
  check(response.status() === 404 && (await page.locator("h1").innerText()) === "404", "a 404 page");
  await context.close();
}

await browser.close();
await server.close();
console.log(`\n${checks - failures}/${checks} checks passed${failures ? `, ${failures} failed` : ""}.`);
process.exit(failures ? 1 : 0);
