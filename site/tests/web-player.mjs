// Local end-to-end checks for the account Worker's web player.
// From site/: node tests/web-player.mjs
// ONDA_WEB_BROWSERS=chromium,webkit,chrome,edge selects installed browsers.
// ONDA_CHROME_PATH, ONDA_EDGE_PATH and ONDA_WEBKIT_PATH may point to unpacked browser binaries.
// ONDA_WEB_SHOTS=/path saves desktop and phone Jam screenshots.
import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { existsSync, mkdirSync } from "node:fs";
import { join } from "node:path";
import { chromium, webkit } from "playwright";
import { standIn, startService, text } from "../../server/account/test/local.mjs";

const fixtures = [
  { id: "Synthetic01", title: "Generated Tones", artist: "Test Artist" },
  { id: "Synthetic02", title: "Generated Pulses", artist: "Test Artist" },
];
const cookieName = "__Host-seaglass-session";
const timeout = 8_000;
const tinyImage = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGO8sew9AwMDEwMDAwMDAwAdLwJxIlc9+QAAAABJRU5ErkJggg==", "base64");

// Only the expected official JavaScript surface, with a static local iframe in place of media.
const youtubeSDK = `
  window.__testYouTube = { calls: [] };
  class Player {
    constructor(frame, { events }) {
      this.frame = frame;
      this.events = events;
      this.position = 0;
      this.videoId = new URL(frame.src).pathname.split("/").at(-1);
      queueMicrotask(() => events.onReady({ target: this }));
    }
    emit(data) {
      window.__testYouTube.calls.push(["state", this.videoId, data]);
      queueMicrotask(() => this.events.onStateChange({ data, target: this }));
    }
    loadVideoById({ videoId, startSeconds }) {
      this.videoId = videoId;
      this.position = startSeconds;
      window.__testYouTube.calls.push(["load", videoId]);
      this.emit(1);
    }
    cueVideoById({ videoId, startSeconds }) {
      this.videoId = videoId;
      this.position = startSeconds;
      window.__testYouTube.calls.push(["cue", videoId]);
      this.emit(5);
    }
    getVideoData() { return { video_id: this.videoId }; }
    getCurrentTime() { return this.position; }
    getDuration() { return 124; }
    seekTo(position) {
      this.position = position;
      window.__testYouTube.calls.push(["seek", this.videoId, position]);
    }
    playVideo() { this.emit(1); }
    pauseVideo() { this.emit(2); }
    destroy() { this.frame.remove(); }
  }
  window.YT = { Player };
  window.onYouTubeIframeAPIReady();
`;

async function startCatalogue() {
  const calls = [];
  const server = await standIn((request, response) => {
    const url = new URL(request.url, "http://localhost");
    calls.push({ path: url.pathname, query: Object.fromEntries(url.searchParams), key: request.headers["x-goog-api-key"] });
    if (url.pathname !== "/youtube/v3/search" || request.headers["x-goog-api-key"] !== "fixture-key") {
      response.writeHead(404);
      response.end();
      return;
    }
    const items = fixtures.map(({ id, title, artist }) => ({
      id: { videoId: id },
      snippet: {
        title: artist + " - " + title,
        channelTitle: artist,
        liveBroadcastContent: "none",
        thumbnails: { medium: { url: `https://i.ytimg.com/vi/${id}/mqdefault.jpg` } },
      },
    }));
    response.writeHead(200, { "Content-Type": "application/json" });
    response.end(JSON.stringify({ items }));
  });
  return { ...server, calls };
}

async function makeAccount(service, profileName) {
  const cookies = new Map();
  const email = `${randomUUID()}@browser-test.example`;
  const password = "browser-fixture+sample";
  const start = await service.call("GET", "/v1/auth/start?client=web", { cookies });
  assert.equal(start.status, 303, "web sign-in starts");
  const registration = await service.call("POST", "/v1/auth/register", {
    body: { email, password, firstName: profileName, language: "it" }, cookies,
  });
  assert.equal(registration.status, 200, "account registered");
  assert.equal(registration.data.verify, true, "account must verify its email");
  const message = service.lastEmail();
  assert.equal(message?.to?.[0], email);
  const verification = new URL(message.text.match(/https:\/\/\S+/)[0]);
  assert.equal(verification.pathname, "/v1/auth/verify");
  const verified = await service.call("GET", verification.pathname + verification.search);
  assert.equal(verified.status, 303, "verification token is accepted");
  const login = await service.call("POST", "/v1/auth/login", { cookies, body: { email, password } });
  assert.equal(login.status, 200, "verified user signs in");
  assert.ok(cookies.has(cookieName), "login issues a secure session cookie");
  const setCookie = login.headers.getSetCookie().find((line) => line.startsWith(cookieName + "="));
  assert.match(setCookie, /HttpOnly/i);
  assert.match(setCookie, /Secure/i);
  return cookies;
}

async function openBrowser(name) {
  if (name === "webkit") {
    const executablePath = process.env.ONDA_WEBKIT_PATH;
    return webkit.launch(executablePath ? { executablePath } : {});
  }
  if (name === "chrome") {
    const executablePath = process.env.ONDA_CHROME_PATH || chromium.executablePath();
    return existsSync(executablePath) ? chromium.launch({ executablePath }) : chromium.launch({ channel: "chrome" });
  }
  if (name === "edge") {
    const executablePath = process.env.ONDA_EDGE_PATH;
    return chromium.launch(executablePath ? { executablePath } : { channel: "msedge" });
  }
  assert.equal(name, "chromium", "known browser name");
  return chromium.launch();
}

async function newContext(browser, origin, { cookies, mobile = false, viewport = { width: 1440, height: 900 } } = {}) {
  const context = await browser.newContext({
    ignoreHTTPSErrors: true, serviceWorkers: "block", locale: "it-IT", isMobile: mobile, hasTouch: mobile, viewport,
  });
  if (cookies) await seedSession(context, origin, cookies);
  const unexpected = [];
  await context.route("**/*", async (route) => {
    const url = new URL(route.request().url());
    if (url.origin === origin) return route.continue();
    if (url.origin === "https://www.youtube.com" && url.pathname === "/iframe_api") {
      return route.fulfill({ contentType: "application/javascript", body: youtubeSDK });
    }
    if (url.origin === "https://www.youtube.com" && fixtures.some(({ id }) => url.pathname === "/embed/" + id)) {
      return route.fulfill({ contentType: "text/html", body: "<title>Test video frame</title><p>Generated fixture</p>" });
    }
    if (url.origin === "https://i.ytimg.com" && fixtures.some(({ id }) => url.pathname === `/vi/${id}/mqdefault.jpg`)) {
      return route.fulfill({ contentType: "image/png", body: tinyImage });
    }
    unexpected.push(url.origin + url.pathname);
    return route.abort();
  });
  const errors = [];
  context.on("page", (page) => {
    page.setDefaultTimeout(timeout);
    page.on("pageerror", (error) => errors.push(error.message));
  });
  return { context, unexpected, errors };
}

function seedSession(context, origin, cookies) {
  return context.addCookies([{
    name: cookieName, value: cookies.get(cookieName), url: origin + "/", secure: true, httpOnly: true, sameSite: "Lax",
  }]);
}

const visible = (locator) => locator.filter({ visible: true }).first();
const main = (page) => page.locator("#content");
const nav = (page, name) => visible(page.locator(`nav [data-nav="${name}"]`));
const action = (scope, name, value) => visible(scope.locator(
  `[data-action="${name}"]${value === undefined ? "" : `[data-value="${value}"]`}`));
const waitFor = (locator) => locator.waitFor({ state: "visible" });

async function requestByClick(page, method, path, click) {
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.request().method() === method &&
      new URL(response.url()).pathname === path),
    click(),
  ]);
  assert.ok(response.ok(), `${method} ${path}: ${response.status()} ${await response.text()}`);
  return response.status() === 204 ? null : response.json();
}

async function search(page) {
  await page.locator("#search-query").fill("Generated");
  const data = await requestByClick(page, "GET", "/v1/youtube/search", () =>
    page.locator("#search-form button[type=submit]").click());
  assert.deepEqual(data.tracks.map(({ videoId }) => videoId), fixtures.map(({ id }) => id));
  await waitFor(main(page).getByText(fixtures[0].title, { exact: true }));
}

async function assertViewport(page, origin, label) {
  await nav(page, "search").click();
  await waitFor(page.locator("#search-query"));
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth + 1), true,
    `${label}: no horizontal overflow`);
  assert.equal(new URL(page.url()).origin, origin);
}

async function saveTitle(page, value, method, path) {
  const dialog = page.locator("#dialog");
  await waitFor(dialog);
  await dialog.locator("input").fill(value);
  return requestByClick(page, method, path, () => dialog.locator('button[type="submit"]').click());
}

async function checkAccountReturn(page, origin, privateInvite, cookies) {
  await page.goto(origin + privateInvite);
  await main(page).getByRole("link", { name: "Accedi a Onda" }).click();
  await waitFor(page.locator("#login-form"));
  assert.equal(new URL(page.url()).searchParams.get("return"), privateInvite);
  await seedSession(page.context(), origin, cookies);
  await page.reload();
  await page.waitForURL(origin + privateInvite);
  await waitFor(action(main(page), "join-shared"));
}

function playerState(page, videoId, state) {
  return page.waitForFunction(([videoId, state]) => window.__testYouTube?.calls.some(([kind, id, value]) =>
    kind === "state" && id === videoId && value === state), [videoId, state]);
}

async function checkJam(host, guest, origin, label) {
  await host.bringToFront();
  await search(host);
  const first = fixtures[0].id;
  const second = fixtures[1].id;
  await action(main(host), "play-track", "search:0").click();
  await playerState(host, first, 1);
  await nav(host, "jam").click();
  await action(main(host), "open-jam").click();
  const newRoom = host.locator("#dialog");
  await newRoom.locator("input[name=name]").fill("Jam Host");
  const { code } = await requestByClick(host, "POST", "/v1/rooms", () => newRoom.locator('button[type="submit"]').click());
  await waitFor(main(host).getByText("Connesso", { exact: true }));
  await action(main(host), "jam-invite").click();
  const inviteField = host.locator("#dialog #share-url");
  await waitFor(inviteField);
  const link = await inviteField.inputValue();
  assert.equal(link, origin + "/r/" + code);
  await action(host.locator("#dialog"), "close-dialog").click();

  await guest.goto(link);
  await guest.locator("#join-web").click();
  const joinForm = guest.locator("#jam-join");
  assert.equal(await joinForm.locator("input[name=code]").inputValue(), code);
  await joinForm.locator("input[name=name]").fill("Jam Guest");
  await joinForm.locator('button[type="submit"]').click();
  await waitFor(main(guest).getByText("Connesso", { exact: true }));
  const hostGuest = main(host).locator(".dialog-row").filter({ hasText: "Jam Guest" });
  await waitFor(hostGuest.getByText("Silenzioso"));
  await waitFor(main(guest).locator(".dialog-row").filter({ hasText: "Jam Host" }).getByText("Host", { exact: true }));
  assert.equal(await guest.locator("iframe.youtube-player-frame").count(), 0, "guest does not load YouTube before opting in");

  await action(main(guest), "jam-listen").click();
  await waitFor(hostGuest.getByText("In ascolto"));
  await playerState(guest, first, 5);
  await action(host, "toggle-play").click();
  await playerState(guest, first, 1);

  await host.locator("#seek").fill("42");
  await guest.waitForFunction((id) => window.__testYouTube?.calls.some(([command, videoId, position]) =>
    command === "seek" && videoId === id && Math.abs(position - 42) < 3), first);

  await action(host, "next").click();
  await playerState(guest, second, 1);
  await waitFor(guest.locator("#now-track").getByText(fixtures[1].title, { exact: true }));

  if (process.env.ONDA_WEB_SHOTS) {
    mkdirSync(process.env.ONDA_WEB_SHOTS, { recursive: true });
    await host.screenshot({ path: join(process.env.ONDA_WEB_SHOTS, `${label}-host.png`) });
    await guest.screenshot({ path: join(process.env.ONDA_WEB_SHOTS, `${label}-guest.png`) });
  }

  // When the host allows everyone to choose, the existing room protocol forwards the request
  // to the host, whose player appends it and republishes the queue to all participants.
  await action(guest, "dismiss-video").click();
  await action(main(guest), "enqueue", "jam:0").click();
  await waitFor(action(main(host), "play-track", "jam:2").getByText(fixtures[0].title, { exact: true }));
  await waitFor(action(main(guest), "play-track", "jam:2").getByText(fixtures[0].title, { exact: true }));
  await action(main(host), "close-jam").click();
  await waitFor(guest.locator("#jam-join"));
}

async function authenticatedFlows(browser, service, origin, owner, editor, suffix) {
  const sessions = [];
  async function session(options) {
    const current = await newContext(browser, origin, options);
    sessions.push(current);
    return current.context.newPage();
  }

  try {
    const page = await session({ cookies: owner });
    const response = await page.goto(origin + "/play");
    assert.equal(response.status(), 200, "account Worker serves the browser player");
    const account = await page.evaluate(async () => {
      const response = await fetch("/v1/account");
      return { status: response.status, body: await response.json() };
    });
    assert.equal(account.status, 200, "the browser sends the actual session cookie");
    assert.equal(account.body.profile?.firstName, "Browser Owner");
    await waitFor(main(page).getByRole("heading").first());
    await waitFor(visible(page.locator("[data-account]").filter({ hasText: "Browser Owner" })));
    await search(page);

    const libraryPath = "/v1/sync/library/library";
    const row = main(page).locator(".track-row").filter({ hasText: fixtures[0].title });
    const listening = await requestByClick(page, "PUT", libraryPath, () => action(row, "play-track").click());
    assert.equal(listening.data.history[0].videoId, fixtures[0].id, "playback syncs listening history");
    const frame = page.locator("iframe.youtube-player-frame");
    await waitFor(frame);
    const frameURL = new URL(await frame.getAttribute("src"));
    assert.equal(frameURL.origin + frameURL.pathname, `https://www.youtube.com/embed/${fixtures[0].id}`);
    assert.equal(frameURL.searchParams.get("origin"), origin);
    const bounds = await frame.boundingBox();
    assert.ok(bounds && bounds.width >= 200 && bounds.height >= 200, "official player stays visible at a usable size");
    await page.waitForFunction((id) => window.__testYouTube?.calls.some(([method, videoId]) => method === "load" && videoId === id), fixtures[0].id);

    const personalTitle = `Raccolta ${suffix}`;
    await action(page, "create-personal").click();
    await saveTitle(page, personalTitle, "PUT", libraryPath);
    await nav(page, "search").click();
    await search(page);
    await action(row, "choose-playlist").click();
    const addDialog = page.locator("#dialog");
    await addDialog.locator("select[name=playlist]").selectOption({ label: personalTitle });
    await requestByClick(page, "PUT", libraryPath, () => addDialog.locator('button[type="submit"]').click());

    const sync = await service.call("GET", "/v1/sync/library", { cookies: owner });
    assert.equal(sync.status, 200);
    const personal = sync.data.record.data.playlists.find(({ title }) => title === personalTitle);
    assert.deepEqual(personal?.tracks.map(({ videoId }) => videoId), [fixtures[0].id], "web edit is stored in the apps' native sync record");
    const fresh = await session({ cookies: owner });
    await fresh.goto(origin + "/play");
    const savedCover = main(fresh).locator(".compact-collection .playlist-card")
      .filter({ hasText: personalTitle }).locator("img");
    await waitFor(savedCover);
    await savedCover.evaluate(image => image.decode());
    await nav(fresh, "library").click();
    await waitFor(main(fresh).getByText(personalTitle, { exact: true }));
    await main(fresh).getByText(personalTitle, { exact: true }).click();
    await waitFor(main(fresh).getByText(fixtures[0].title, { exact: true }));

    const sharedTitle = `Sessione ${suffix}`;
    await action(main(fresh), "share-personal").click();
    const created = await saveTitle(fresh, sharedTitle, "POST", "/v1/shared-playlists");
    const sharedPath = `/v1/shared-playlists/${created.playlist.id}`;
    assert.equal(created.playlist.role, "owner");
    assert.deepEqual(created.playlist.entries.map(({ track }) => track.videoId), [fixtures[0].id]);
    await waitFor(main(fresh).getByRole("heading", { name: sharedTitle }));
    await action(fresh.locator("#dialog"), "close-dialog").click();

    const editedTitle = `${sharedTitle} aggiornata`;
    await action(main(fresh), "rename-playlist").click();
    const edited = await saveTitle(fresh, editedTitle, "PUT", sharedPath);
    assert.equal(edited.playlist.revision, created.playlist.revision + 1);
    assert.equal(edited.playlist.entries[0].id, created.playlist.entries[0].id);

    const linksPath = sharedPath + "/links";
    await action(main(fresh), "share-settings").click();
    const linkDialog = fresh.locator("#dialog");
    const publicLink = await requestByClick(fresh, "POST", linksPath, () =>
      action(linkDialog, "make-link", `${created.playlist.id}:read`).click());
    assert.match(publicLink.link.path, /^\/p\//);
    const shareField = linkDialog.locator("#share-url");
    await waitFor(shareField);
    assert.equal(await shareField.inputValue(), origin + publicLink.link.path);
    const visitor = await session();
    const publicResponse = await visitor.goto(origin + publicLink.link.path);
    assert.equal(publicResponse.status(), 200);
    assert.equal(publicResponse.headers()["x-robots-tag"], "noindex, nofollow");
    await waitFor(main(visitor).getByRole("heading", { name: editedTitle }));
    await waitFor(main(visitor).getByText(fixtures[0].title, { exact: true }));
    assert.equal(await action(main(visitor), "rename-playlist").count(), 0, "public link shows no editing controls");

    const invitation = await requestByClick(fresh, "POST", linksPath, () =>
      action(linkDialog, "make-link", `${created.playlist.id}:editor`).click());
    assert.match(invitation.link.path, /^\/s\//);
    const collaborator = await session();
    await checkAccountReturn(collaborator, origin, invitation.link.path, editor);
    const joined = await requestByClick(collaborator, "POST", "/v1/shared-playlists/join", () =>
      action(main(collaborator), "join-shared").click());
    assert.equal(joined.playlist.role, "editor");
    await waitFor(main(collaborator).getByRole("heading", { name: editedTitle }));
    assert.equal(await action(main(collaborator), "share-settings").count(), 0, "editor cannot manage links");
    await action(main(collaborator), "rename-playlist").click();
    const finalTitle = `${sharedTitle} collaborativa`;
    const collaboratorEdit = await saveTitle(collaborator, finalTitle, "PUT", sharedPath);
    assert.equal(collaboratorEdit.playlist.revision, edited.playlist.revision + 1);
    await visitor.reload();
    await waitFor(main(visitor).getByRole("heading", { name: finalTitle }));
    const recipient = await session({ cookies: editor });
    await recipient.goto(origin + publicLink.link.path);
    await requestByClick(recipient, "PUT", libraryPath, () => action(main(recipient), "copy-playlist").click());
    await recipient.waitForURL(/\/play#personal\//);
    const copy = await service.call("GET", "/v1/sync/library", { cookies: editor });
    assert.deepEqual(copy.data.record.data.playlists.find(item => item.title === finalTitle)?.tracks.map(item => item.videoId),
      [fixtures[0].id], "a recipient can save an independent copy to their synced library");

    await action(linkDialog, "close-dialog").click();

    await assertViewport(fresh, origin, "desktop");
    for (const viewport of [{ width: 390, height: 844 }, { width: 768, height: 1024 }]) {
      const touch = await session({ mobile: true, viewport });
      await touch.goto(origin + publicLink.link.path);
      await waitFor(main(touch).getByRole("heading", { name: finalTitle }));
      await assertViewport(touch, origin, `${viewport.width}px touch`);
    }

    const phone = { mobile: true, viewport: { width: 390, height: 844 } };
    const desktopGuest = await session(phone);
    await checkJam(fresh, desktopGuest, origin, `${suffix}-jam-desktop-phone`);

    const tabletHost = await session({ cookies: owner, mobile: true, viewport: { width: 768, height: 1024 } });
    await tabletHost.goto(origin + "/play");
    await waitFor(visible(tabletHost.locator("[data-account]").filter({ hasText: "Browser Owner" })));
    const tabletGuest = await session(phone);
    await checkJam(tabletHost, tabletGuest, origin, `${suffix}-jam-tablet-phone`);

    for (const { errors, unexpected } of sessions) {
      assert.deepEqual(errors, [], "player runs without uncaught errors");
      assert.deepEqual(unexpected, [], "no requests were made outside the app and known fixtures");
    }
  } finally {
    await Promise.all(sessions.map(({ context }) => context.close()));
  }
}

const catalogue = await startCatalogue();
let service;
try {
  service = await startService({
    YOUTUBE_API_ENDPOINT: text(catalogue.address + "/youtube/v3"),
    YOUTUBE_DATA_API_KEY: text("fixture-key"),
  });
  const origin = await service.address();
  const owner = await makeAccount(service, "Browser Owner");
  const editor = await makeAccount(service, "Browser Editor");
  const browsers = (process.env.ONDA_WEB_BROWSERS || "chromium").split(",").map((name) => name.trim());
  for (const name of browsers) {
    const browser = await openBrowser(name);
    try {
      await authenticatedFlows(browser, service, origin, owner, editor, name);
      console.log(`✓ ${name} ${browser.version()} · account, library sync, shared playlist and Jam (desktop–phone and tablet–phone)`);
    } finally {
      await browser.close();
    }
  }
  assert.ok(catalogue.calls.length > 0, "browser searches used the mocked catalogue through the real account Worker");
  assert.ok(catalogue.calls.every(({ path, key, query }) =>
    path === "/youtube/v3/search" && key === "fixture-key" && query.q === "Generated" && query.videoEmbeddable === "true"),
  "catalogue receives only expected, embeddable metadata requests");
} finally {
  await service?.stop();
  catalogue.close();
}
