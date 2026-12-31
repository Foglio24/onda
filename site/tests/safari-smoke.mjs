// Native Safari browser probes. The local-only server substitutes catalogue, session,
// provider and Jam peer fixtures so no media or external site is opened.
import assert from "node:assert/strict";
import { execFile, spawn } from "node:child_process";
import { mkdir, readFile, writeFile } from "node:fs/promises";
import { createServer } from "node:http";
import { join } from "node:path";
import { setTimeout as sleep } from "node:timers/promises";
import { promisify } from "node:util";
import { WebSocketServer } from "ws";

const execute = promisify(execFile);
const [mode, output = "safari-smoke"] = process.argv.slice(2);
assert(["safari", "iphone", "ipad", "harness"].includes(mode), "Choose safari, iphone, ipad or harness");
await mkdir(output, { recursive: true });

const publicPath = new URL("../../server/account/public/", import.meta.url);
const script = await readFile(new URL("safari-driver.js", import.meta.url), "utf8");
const catalogue = [
  { id: "Synthetic01", videoId: "Synthetic01", title: "Generated Tones", artist: "Onda Fixtures", duration: 124 },
  { id: "Synthetic02", videoId: "Synthetic02", title: "Generated Pulses", artist: "Onda Fixtures", duration: 124 },
];
const roomCode = "DEMA23";
const jamLog = [];
const requests = [];
const scriptType = "text/javascript; charset=utf-8";
const staticFiles = new Map([
  ["/web-player.js", scriptType], ["/web-player.css", "text/css"], ["/web-library.js", scriptType],
  ["/web-jam.js", scriptType], ["/logo.png", "image/png"], ["/favicon.png", "image/png"],
]);

const mockProvider = `
  window.fixturePlayer = { playing: null, position: 0 };
  class Player {
    constructor(frame, { events }) {
      this.frame = frame;
      this.events = events;
      this.id = new URL(frame.src).pathname.split("/").at(-1);
      queueMicrotask(() => events.onReady({ target: this }));
    }
    emit(data) {
      queueMicrotask(() => this.events.onStateChange({ data, target: this }));
    }
    loadVideoById({ videoId, startSeconds }) {
      this.id = videoId;
      this.seekTo(startSeconds);
      this.playVideo();
    }
    cueVideoById({ videoId, startSeconds }) {
      this.id = videoId;
      this.seekTo(startSeconds);
      this.emit(5);
    }
    getVideoData() { return { video_id: this.id }; }
    getCurrentTime() { return window.fixturePlayer.position; }
    getDuration() { return 124; }
    seekTo(position) { window.fixturePlayer.position = position; }
    playVideo() { window.fixturePlayer.playing = this.id; this.emit(1); }
    pauseVideo() { window.fixturePlayer.playing = null; this.emit(2); }
    destroy() { this.frame.remove(); }
  }
  window.YT = { Player };
  window.onYouTubeIframeAPIReady();
`;

let origin;
let resolveReport;
const reportReceived = new Promise(resolve => { resolveReport = resolve; });
function reply(response, body, type = "application/json; charset=utf-8", code = 200) {
  response.writeHead(code, { "Content-Type": type, "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" });
  response.end(type.startsWith("application/json") ? JSON.stringify(body) : body);
}

const server = createServer(async (request, response) => {
  const { pathname } = new URL(request.url, origin);
  requests.push(pathname);
  try {
    if (pathname === "/play") {
      const page = await readFile(new URL("web-player.html", publicPath), "utf8");
      response.setHeader("Content-Security-Policy", `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self' ${origin.replace("http:", "ws:")}; frame-src 'self'; base-uri 'none'; form-action 'self'`);
      return reply(response, page.replace("</head>", '<script type="module" src="/safari-driver.js"></script></head>'), "text/html");
    }
    if (staticFiles.has(pathname)) return reply(response, await readFile(new URL(pathname.slice(1), publicPath)), staticFiles.get(pathname));
    if (pathname === "/safari-driver.js") return reply(response, script, scriptType);
    if (pathname === "/web-playback.js") {
      const contents = await readFile(new URL("web-playback.js", publicPath), "utf8");
      const provider = 'const youtube = "https://www.youtube.com";';
      assert.equal(contents.split(provider).length, 2, "Fixture must replace the exact official player origin");
      return reply(response, contents.replace(provider, "const youtube = window.location.origin;"), scriptType);
    }
    if (pathname === "/iframe_api") return reply(response, mockProvider, scriptType);
    if (catalogue.some(track => pathname === "/embed/" + track.videoId)) {
      return reply(response, "<title>Onda generated fixture</title><p>Generated fixture · no media</p>", "text/html");
    }
    if (pathname === "/v1/account") return reply(response, { profile: { displayName: "Safari Fixture" } });
    if (pathname === "/v1/sync/library") {
      return reply(response, {
        record: { revision: 1, data: { playlists: [{ id: "generated-set", title: "Generated Set", tracks: catalogue }], liked: [], history: [] } },
      });
    }
    if (pathname === "/v1/sync/library/library" && request.method === "PUT") {
      const payload = JSON.parse(await readBody(request));
      return reply(response, { revision: 2, data: payload.data });
    }
    if (pathname === "/v1/shared-playlists") return reply(response, { playlists: [] });
    if (pathname === "/v1/youtube/search") return reply(response, { tracks: catalogue, next: null });
    if (pathname === "/v1/rooms/" + roomCode) return reply(response, { code: roomCode, full: false });
    if (pathname === "/__smoke/report" && request.method === "POST") {
      resolveReport(JSON.parse(await readBody(request)));
      return reply(response, { accepted: true });
    }
    reply(response, { error: "unexpected_fixture_request" }, undefined, 404);
  } catch (error) {
    console.error(pathname, error);
    if (!response.headersSent) reply(response, { error: error.message }, undefined, 500);
  }
});

async function readBody(request) {
  let body = "";
  for await (const chunk of request) body += chunk.toString();
  return body;
}

const sockets = new WebSocketServer({ server, path: `/v1/rooms/${roomCode}/socket`, maxPayload: 65536 });
sockets.on("connection", (peer, request) => {
  requests.push(request.url);
  peer.on("error", error => console.error("Fixture WebSocket:", error.message));
  peer.on("message", data => {
    if (data.toString() === "ping") return peer.send("pong");
    const message = JSON.parse(data);
    jamLog.push(message);
    const send = body => peer.send(JSON.stringify(body));
    if (message.type === "time") send({ type: "time", id: message.id, time: Date.now() });
    if (message.type !== "hello") return;
    const time = Date.now();
    const track = catalogue[1];
    send({
      type: "welcome", v: 1, you: 2, key: "LocalSafariGuest", time,
      room: {
        code: roomCode, host: 1, open: true,
        people: [{ id: 1, name: "Fixture Host", here: true, listens: true }, { id: 2, name: message.name, here: true, listens: false }],
        queue: [{ ...track, artists: [track.artist] }],
        now: { index: 0, videoId: track.videoId, position: 12, playing: true, at: time, rev: 1 },
      },
    });
  });
});

await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
origin = "http://127.0.0.1:" + server.address().port;
const pageURL = origin + "/play?smoke=" + mode;
console.log("Local fixture page:", pageURL);
let safariDriver;
let session;
let device;
let browser;
let engine;
let timeout;

async function webdriver(path, data, method = data ? "POST" : "GET") {
  const response = await fetch("http://127.0.0.1:4444" + path, {
    method, signal: AbortSignal.timeout(10_000),
    headers: data ? { "Content-Type": "application/json" } : undefined,
    body: data ? JSON.stringify(data) : undefined,
  });
  const result = await response.json();
  if (!response.ok) throw new Error(result.value?.message || response.statusText);
  return result.value;
}

async function launchMac() {
  engine = "macOS Safari via WebDriver";
  safariDriver = spawn("/usr/bin/safaridriver", ["--port", "4444"], { stdio: "inherit" });
  await new Promise((resolve, reject) => {
    safariDriver.once("spawn", resolve);
    safariDriver.once("error", reject);
  });
  for (let attempt = 0; attempt < 30; attempt++) {
    if (await webdriver("/status").then(() => true, () => false)) break;
    await sleep(250);
  }
  try {
    session = (await webdriver("/session", { capabilities: { alwaysMatch: { browserName: "safari" } } })).sessionId;
    await webdriver(`/session/${session}/url`, { url: pageURL });
  } catch (error) {
    console.error("Safari WebDriver:", error.message);
    engine = "macOS Safari via open";
    await execute("/usr/bin/open", ["-a", "Safari", pageURL]);
  }
}

async function launchSimulator() {
  const { stdout } = await execute("xcrun", ["simctl", "list", "devices", "available", "-j"]);
  const runtime = Object.entries(JSON.parse(stdout).devices)
    .filter(([name]) => name.includes("." + (process.env.ONDA_IOS_RUNTIME || "iOS-"))).sort(([left], [right]) => right.localeCompare(left, undefined, { numeric: true }))[0];
  const wanted = mode === "iphone" ? "iPhone" : "iPad";
  device = runtime?.[1].find(item => item.name.startsWith(wanted) && item.name.includes("Pro"))
    || runtime?.[1].find(item => item.name.startsWith(wanted));
  assert(device, `No available ${wanted} Simulator among ${Object.keys(JSON.parse(stdout).devices).join(", ")}`);
  engine = `Safari on ${device.name} (${runtime[0].split(".").at(-1)} Simulator)`;
  console.log("Booting:", engine);
  if (device.state !== "Booted") await execute("xcrun", ["simctl", "boot", device.udid]);
  const { stdout: developerDir } = await execute("xcode-select", ["-p"]);
  await execute("/usr/bin/open", ["-a", join(developerDir.trim(), "Applications", "Simulator.app"), "--args", "-CurrentDeviceUDID", device.udid]);
  await execute("xcrun", ["simctl", "bootstatus", device.udid, "-b"], { timeout: 240_000 });
  const safariBundle = "com.apple.mobilesafari";
  const { stdout: bundlePath } = await execute("xcrun", ["simctl", "get_app_container", device.udid, safariBundle, "app"], { timeout: 30_000 });
  console.log("Simulator Safari:", bundlePath.trim());
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      const { stdout: process } = await execute("xcrun", ["simctl", "launch", device.udid, safariBundle], { timeout: 60_000 });
      console.log("Simulator Safari process:", process.trim());
      await execute("xcrun", ["simctl", "openurl", device.udid, pageURL], { timeout: 60_000 });
      return;
    } catch (error) {
      console.error(`Simulator launch attempt ${attempt}:`, error.message);
      if (attempt === 3) throw error;
      await sleep(5000);
    }
  }
}

async function capture() {
  const destination = join(output, `${mode}.png`);
  if (device) return execute("xcrun", ["simctl", "io", device.udid, "screenshot", destination]);
  if (session && engine.endsWith("WebDriver")) {
    const image = await webdriver(`/session/${session}/screenshot`);
    return writeFile(destination, Buffer.from(image, "base64"));
  }
  if (browser) return (await browser.contexts()[0].pages()[0].screenshot({ path: destination }));
  if (mode === "safari") return execute("/usr/sbin/screencapture", ["-x", destination]);
}

try {
  if (mode === "safari") await launchMac();
  else if (mode === "harness") {
    const { chromium } = await import("playwright");
    engine = "Playwright Chromium (harness check)";
    browser = await chromium.launch();
    const page = await browser.newPage();
    await page.goto(pageURL, { waitUntil: "domcontentloaded" });
  } else await launchSimulator();
  const report = await Promise.race([
    reportReceived,
    new Promise((_, reject) => { timeout = setTimeout(() => reject(new Error("Safari did not report from the fixture page")), 80_000); }),
  ]);
  console.log(JSON.stringify({ engine, ...report }, null, 2));
  await writeFile(join(output, "report.json"), JSON.stringify({ engine, ...report, requests, jamLog }, null, 2));
  await capture();
  assert.equal(report.ok, true, report.error);
  assert.ok(jamLog.some(frame => frame.type === "hello" && frame.v === 1 && frame.listens === false), "Jam starts with silent v1 handshake");
  assert.ok(jamLog.some(frame => frame.type === "listens" && frame.listens === true), "Jam reports explicit local listening consent");
  assert.ok(jamLog.some(frame => frame.type === "time"), "WebSocket measured the service clock");
  assert.ok(!requests.some(path => path.startsWith("/embed/") && !catalogue.some(track => path.endsWith("/" + track.videoId))), "Only generated fixture frames were requested");
} catch (error) {
  console.error(error);
  await writeFile(join(output, "diagnostics.json"), JSON.stringify({ engine, error: error.message, requests, jamLog }, null, 2));
  await capture().catch(captureError => console.error("Screenshot:", captureError.message));
  process.exitCode = 1;
} finally {
  clearTimeout(timeout);
  if (session) await webdriver(`/session/${session}`, undefined, "DELETE").catch(() => {});
  safariDriver?.kill();
  if (device) await execute("xcrun", ["simctl", "shutdown", device.udid]).catch(() => {});
  await browser?.close();
  for (const peer of sockets.clients) peer.terminate();
  sockets.close();
  server.closeAllConnections();
  await new Promise(resolve => server.close(resolve));
}
