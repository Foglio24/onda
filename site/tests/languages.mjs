import { languages, localePath } from "../scripts/languages.mjs";
import { serve } from "../scripts/serve-lib.mjs";
import path from "node:path";
import { filmText, filmVersion } from "../scripts/film-text.mjs";

export async function checkLanguages(root, browser, check) {
  const local = await serve(path.join(root, "dist"));
  const guides = ["/install/iphone", "/install/mac", "/install/android", "/install/windows"];
  try {
    const sitemap = await (await fetch(local.url + "/sitemap.xml")).text();
    const extractDownloads = (markup) => [...markup.matchAll(/href="(https:[^"]+(?:\/download\/|altdirect\.app\/|\/releases\?q=)[^"]+)"/g)]
      .map((match) => match[1]).sort();
    const home = await (await fetch(local.url + "/")).text();
    const englishDownloads = extractDownloads(home);
    for (const [code, language] of Object.entries(languages)) {
      const tag = language.tag ?? code;
      for (const pathname of ["/", ...guides]) {
        const route = localePath(code, pathname);
        const auto = await fetch(local.url + pathname, { headers: { "Accept-Language": `${tag};q=0.9,en;q=0.1` } });
        const markup = await auto.text();
        check(auto.ok && new URL(auto.url).pathname === route, `browser preference opens ${route}`);
        check(markup.includes(`<html lang="${tag}" dir="${language.direction ?? "ltr"}">`), `language and direction on ${route}`);
        check(sitemap.includes(`<loc>https://site.test${route}</loc>`) &&
          markup.includes(`rel="canonical" href="https://site.test${route}"`) &&
          (markup.match(/hreflang="[^"]+" href="https:\/\/site\.test/g) ?? []).length === 12, `search metadata on ${route}`);
        check(markup.includes(`href="${route}?lang=${code}"`) && markup.includes('aria-current="true"'), `selected language on ${route}`);
        const downloads = extractDownloads(markup);
        if (pathname === "/") {
          check(downloads.length === englishDownloads.length && downloads.every((download, i) => download === englishDownloads[i]),
            `all ${code} download addresses match English`);
          const caption = `/assets/captions/${code}.vtt?v=${filmVersion}`;
          const vtt = await fetch(local.url + caption);
          const track = markup.match(/<track [^>]+>/)?.[0] ?? "";
          const cues = (await vtt.text()).trim().split("\n\n");
          check(track.includes(`srclang="${tag}"`) && track.includes(`src="${caption}"`) &&
            track.includes(" default") === (code !== "en") && vtt.ok && cues.shift() === "WEBVTT", `film subtitles in ${code}`);
          check(cues.length === filmText.length && filmText.every(([start, end], i) =>
            cues[i].startsWith(`${start} --> ${end}\n`) && end <= "00:44.000" && start < end &&
            (i === 0 || start >= filmText[i - 1][1])), `trailer cue timings in ${code}`);
          check(markup.split(`href="/assets/film/seaglass.mp4?v=${filmVersion}"`).length === 3 &&
            markup.includes(`poster="/assets/film/poster.webp?v=${filmVersion}"`), `both film links and poster match the track in ${code}`);
        } else {
          check(downloads.length && downloads.every((link) => englishDownloads.includes(link)), `download guide links on ${route}`);
        }
      }
      const notFound = await fetch(local.url + localePath(code, "/missing-page"), { headers: { "Accept-Language": tag } });
      check(notFound.status === 404 && (await notFound.text()).includes(`lang="${tag}"`), `404 in ${code}`);
    }

    for (const [accept, result] of [["pt-BR", "/pt/"], ["zh-CN", "/zh-hans/"], ["zh-TW,ja;q=0.6", "/ja/"],
      ["ar;q=0,de-DE;q=0.6,en;q=0.8", "/"], ["nl-NL", "/"], ["fr;q=0,tr;q=0.9", "/tr/"]]) {
      const answer = await fetch(local.url + "/", { headers: { "Accept-Language": accept } });
      check(new URL(answer.url).pathname === result, `ordered language preference ${accept}`);
    }

    // The cookie comes from the same HTTP response with or without JavaScript.
    const context = await browser.newContext({ locale: "fr-FR", viewport: { width: 390, height: 844 }, javaScriptEnabled: false });
    try {
      const page = await context.newPage();
      await page.goto(local.url + "/install/android");
      await page.locator(".language-picker summary").click();
      await page.locator('.language-picker a[hreflang="it"]').click();
      check(new URL(page.url()).pathname === "/it/install/android", "manual selection keeps the current guide");
      await page.goto(local.url + "/");
      check(new URL(page.url()).pathname === "/it/", "manual preference survives navigation");
      await page.locator(".language-picker summary").click();
      await page.locator('.language-picker a[hreflang="en"]').click();
      check(new URL(page.url()).pathname === "/", "English works even with the browser set to French");
      await page.goto(local.url + "/install/mac");
      check(new URL(page.url()).pathname === "/install/mac", "manually chosen English is remembered");
    } finally { await context.close(); }
  } finally { await local.close(); }
}
