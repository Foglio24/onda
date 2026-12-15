// Renders pages to PNG with Chromium, for Tools/Brand/make.py.
//
//   node Tools/Brand/render.cjs jobs.json
//
// jobs.json is a list of {html, width, height, out, transparent}. Each page is drawn at its own size
// with nothing around it, so an SVG at 100% fills the image exactly.
const fs = require("fs");
const path = require("path");

function playwright() {
  try {
    return require("playwright");
  } catch {
    // The website's own copy, after npm ci in site/.
    return require(path.join(__dirname, "..", "..", "site", "node_modules", "playwright"));
  }
}

(async () => {
  const jobs = JSON.parse(fs.readFileSync(process.argv[2], "utf8"));
  const browser = await playwright().chromium.launch();
  try {
    for (const job of jobs) {
      const page = await browser.newPage({ viewport: { width: job.width, height: job.height }, deviceScaleFactor: 1 });
      await page.setContent(job.html, { waitUntil: "load" });
      await page.evaluate(() => document.fonts.ready);
      await page.screenshot({ path: job.out, omitBackground: Boolean(job.transparent), clip: { x: 0, y: 0, width: job.width, height: job.height } });
      await page.close();
    }
  } finally {
    await browser.close();
  }
})().catch((error) => {
  console.error(error);
  process.exit(1);
});
