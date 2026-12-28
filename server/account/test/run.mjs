// The account service end to end, on a local copy of the Worker and its database (Miniflare,
// through Wrangler): signing up (confirming the address) and in from the page and from the app,
// syncing, the profile, Patreon's webhook, changing and resetting the password, signing out and
// deleting the account, an artist's concerts, lyrics translations and YouTube playlists. Emails go to a stand-in
// for Resend's API on this machine, concerts come from a stand-in for Ticketmaster's, YouTube from one for Google's.
// Run with `npm test` from server/account. Nothing here reaches Cloudflare, Patreon, Resend, Ticketmaster or Google.

import { createHash, createHmac, randomBytes, randomUUID } from "node:crypto";
import { base64url, checks, origin, standIn, startService, text } from "./local.mjs";

const webhookSecret = "test-webhook-secret";
// Ticketmaster's Discovery API, as far as the Worker can tell: one artist with three concerts (one
// cancelled, one without a ticket link), a tribute band with the same word in its name, and an
// artist whose lookups fail. `ticketmasterCalls` counts what reached it.
let ticketmasterCalls = 0;
const venue = (city, latitude, longitude) => ({
  name: `${city} Arena`, city: { name: city }, country: { countryCode: "IT" }, location: { latitude, longitude },
});
const concerts = [
  { id: "e1", name: "Coldplay", url: "https://www.ticketmaster.it/event/e1", dates: { start: { localDate: "2027-06-12", localTime: "21:00:00" }, status: { code: "onsale" } },
    _embedded: { venues: [venue("Milano", "45.4642", "9.19")] } },
  { id: "e2", name: "Coldplay", url: "https://www.ticketmaster.it/event/e2", dates: { start: { localDate: "2027-06-15" }, status: { code: "cancelled" } },
    _embedded: { venues: [venue("Roma", "41.9028", "12.4964")] } },
  { id: "e3", name: "Coldplay", url: "http://example.com/e3", dates: { start: { localDate: "2027-06-18" }, status: { code: "onsale" } } },
  { id: "e4", name: "Coldplay", url: "https://www.ticketmaster.de/event/e4", dates: { start: { localDate: "2027-07-01" }, status: { code: "postponed" } },
    _embedded: { venues: [{ name: "Olympiastadion", city: { name: "Berlin" }, country: { countryCode: "DE" }, location: { latitude: "x" } }] } },
];
const ticketmaster = await standIn((request, response) => {
  ticketmasterCalls += 1;
  const url = new URL(request.url, "http://127.0.0.1");
  let body = {};
  let status = url.searchParams.get("apikey") === "test-ticketmaster" ? 200 : 401;
  if (url.searchParams.get("keyword") === "Broken") status = 500;
  if (status === 200 && url.pathname === "/discovery/v2/attractions.json") {
    const keyword = url.searchParams.get("keyword");
    body = keyword === "Coldplay"
      ? { _embedded: { attractions: [
        { id: "tribute", name: "Coldplay Tribute", upcomingEvents: { _total: 40 } },
        { id: "K1", name: "Coldplay", upcomingEvents: { _total: 4 } },
      ] } }
      : {};
  } else if (status === 200 && url.pathname === "/discovery/v2/events.json") {
    body = url.searchParams.get("attractionId") === "K1" ? { _embedded: { events: concerts } } : {};
  }
  response.writeHead(status, { "Content-Type": "application/json" });
  response.end(JSON.stringify(body));
});
// Workers AI's translation model, as far as the Worker can tell: "[it] line" for each line it's
// given. `translations` keeps what reached it.
const translations = [];
const translator = await standIn((request, response) => {
  let body = "";
  request.on("data", (chunk) => { body += chunk; });
  request.on("end", () => {
    const input = JSON.parse(body);
    translations.push(input);
    response.writeHead(200, { "Content-Type": "application/json" });
    response.end(JSON.stringify({ translated_text: `[${input.target_lang}] ${input.text}` }));
  });
});
// Google's OAuth endpoints and YouTube's Data API, as far as the Worker can tell. `google` keeps what
// reached them: the token requests, the revoked tokens and the API calls.
const google = { tokens: [], revoked: [], calls: [], refuseRefresh: false, refuseAccess: new Set() };
const playlistItem = (videoId, title, owner, privacyStatus = "public") => ({
  snippet: { title, videoOwnerChannelTitle: owner, thumbnails: { medium: { url: `https://i.ytimg.com/vi/${videoId}/mqdefault.jpg` } } },
  contentDetails: { videoId }, status: { privacyStatus },
});
const googleServer = await standIn((request, response) => {
  let body = "";
  request.on("data", (chunk) => { body += chunk; });
  request.on("end", () => {
    const url = new URL(request.url, "http://127.0.0.1");
    const send = (status, data) => {
      response.writeHead(status, { "Content-Type": "application/json" });
      response.end(JSON.stringify(data));
    };
    if (url.pathname === "/oauth/token") {
      const form = Object.fromEntries(new URLSearchParams(body));
      google.tokens.push(form);
      if (form.client_id !== "test-google" || form.client_secret !== "test-google-secret") return send(401, { error: "invalid_client" });
      const readonly = "https://www.googleapis.com/auth/youtube.readonly";
      if (form.grant_type === "authorization_code") {
        if (form.code === "good-code") return send(200, { access_token: "access-1", expires_in: 3599, refresh_token: "refresh-1", scope: readonly });
        if (form.code === "no-scope") return send(200, { access_token: "access-x", expires_in: 3599, refresh_token: "refresh-x", scope: "openid" });
        return send(400, { error: "invalid_grant" });
      }
      if (form.grant_type === "refresh_token" && form.refresh_token === "refresh-1" && !google.refuseRefresh) {
        return send(200, { access_token: `access-${google.tokens.length}`, expires_in: 3599, scope: readonly });
      }
      return send(400, { error: "invalid_grant" });
    }
    if (url.pathname === "/oauth/revoke") {
      google.revoked.push(new URLSearchParams(body).get("token"));
      return send(200, {});
    }
    const token = (request.headers.authorization ?? "").replace(/^Bearer /, "");
    google.calls.push({ path: url.pathname, token, params: Object.fromEntries(url.searchParams) });
    if (!token.startsWith("access-") || google.refuseAccess.has(token)) return send(401, { error: { code: 401, errors: [{ reason: "authError" }] } });
    if (url.pathname === "/youtube/v3/channels") {
      return send(200, { items: [{ id: "UCtestchannel0000000000a", snippet: { title: "Canale di prova" } }] });
    }
    if (url.pathname === "/youtube/v3/playlists" && url.searchParams.get("mine") === "true") {
      if (url.searchParams.get("pageToken") === "P2") {
        return send(200, { items: [{ id: "PLsecond", snippet: { title: "Seconda pagina" }, contentDetails: { itemCount: 3 }, status: { privacyStatus: "unlisted" } }] });
      }
      return send(200, { nextPageToken: "P2", items: [
        { id: "PLmix", snippet: { title: "  Estate\n2026  ", thumbnails: { medium: { url: "https://i.ytimg.com/vi/aaaaaaaaaaa/mqdefault.jpg" } } },
          contentDetails: { itemCount: 5 }, status: { privacyStatus: "private" } },
        { id: "../escape", snippet: { title: "Not a playlist" } },
        { id: "PLempty", snippet: { title: "" } },
        { id: "PLodd", snippet: { title: "Strana", thumbnails: { medium: { url: "http://example.com/x.jpg" } } }, contentDetails: { itemCount: -4 } },
      ] });
    }
    if (url.pathname === "/youtube/v3/playlistItems") {
      if (url.searchParams.get("playlistId") === "PLgone") return send(404, { error: { code: 404, errors: [{ reason: "playlistNotFound" }] } });
      if (url.searchParams.get("playlistId") === "PLquota") return send(403, { error: { code: 403, errors: [{ reason: "quotaExceeded" }] } });
      // PLmix: five pages of songs, one each, so a call (four pages) leaves the fifth for the next.
      const page = Number((url.searchParams.get("pageToken") ?? "T1").slice(1));
      const pages = {
        1: [playlistItem("aaaaaaaaaaa", "Onda lunga", "Cantante Uno - Topic"), playlistItem("deleted0000", "Deleted video", undefined, "privacyStatusUnspecified")],
        2: [playlistItem("bbbbbbbbbbb", "Cantante Due - Notte chiara (Official Video)", "CantanteDueVEVO")],
        3: [playlistItem("ccccccccccc", "Dal vivo - Parte 2", "Gruppo Tre"), playlistItem("bad/id", "Bad", "Someone")],
        4: [playlistItem("ddddddddddd", "Private video", "Someone", "private")],
        5: [playlistItem("eeeeeeeeeee", "Ultima [Official Audio]", "Gruppo Quattro")],
      };
      return send(200, { items: pages[page] ?? [], ...(page < 5 ? { nextPageToken: `T${page + 1}` } : {}) });
    }
    send(404, { error: { code: 404, errors: [{ reason: "notFound" }] } });
  });
});
const { call, sql, emails, lastEmail, stop } = await startService({
  PATREON_CLIENT_ID: text("test-client"),
  PATREON_CLIENT_SECRET: text("test-secret"),
  PATREON_WEBHOOK_SECRET: text(webhookSecret),
  PATREON_CAMPAIGN_ID: text("4242"),
  PATREON_URL: text("https://www.patreon.com/seaglass"),
  TICKETMASTER_API_KEY: text("test-ticketmaster"),
  TICKETMASTER_ENDPOINT: text(`${ticketmaster.address}/discovery/v2`),
  TRANSLATE_ENDPOINT: text(`${translator.address}/translate`),
  GOOGLE_CLIENT_ID: text("test-google"),
  GOOGLE_CLIENT_SECRET: text("test-google-secret"),
  GOOGLE_OAUTH_ENDPOINT: text(`${googleServer.address}/oauth`),
  YOUTUBE_API_ENDPOINT: text(`${googleServer.address}/youtube/v3`),
});
const { check, crashed, finish } = checks();

try {
  // The service and the page.
  let response = await call("GET", "/health");
  check(response.status === 200 && response.data.status === "ok", "health");
  response = await call("GET", "/v1/status");
  check(response.data.accountLoginEnabled === true && response.data.emailEnabled === true && response.data.patreonEnabled === true &&
    response.data.premiumEnabled === true && response.data.youtubeEnabled === true && response.data.supportEmail?.includes("@"), "status", response.data);
  response = await call("GET", "/account");
  check(response.status === 200 && String(response.data).includes("account.js"), "page served", response.status);
  check((response.headers.get("Content-Security-Policy") ?? "").includes("frame-ancestors 'none'"), "page CSP");
  response = await call("GET", "/account.js");
  check(response.status === 200 && response.headers.get("Content-Security-Policy"), "script served");
  response = await call("GET", "/wrangler.jsonc");
  check(response.status === 404, "only the page's files are served", response.status);

  // An artist's concerts, signed in or not: only that artist's (not the tribute band's), without the
  // cancelled one or one whose tickets aren't on HTTPS; then the same answer from the edge's cache.
  response = await call("GET", "/v1/events?artist=");
  check(response.status === 400, "concerts need an artist", response.status);
  response = await call("GET", "/v1/events?artist=" + "x".repeat(101));
  check(response.status === 400, "an artist's name has a limit", response.status);
  response = await call("GET", "/v1/events?artist=Coldplay");
  const shows = response.data?.events ?? [];
  check(response.status === 200 && response.data.enabled === true && shows.map((show) => show.id).join() === "e1,e4",
    "concerts", response.data);
  check(shows[0]?.city === "Milano" && shows[0].country === "IT" && shows[0].latitude === 45.4642 && shows[0].longitude === 9.19 &&
    shows[0].time === "21:00" && shows[0].date === "2027-06-12" && shows[0].postponed === false, "a concert's details", shows[0]);
  check(shows[1]?.latitude === null && shows[1].longitude === null && shows[1].postponed === true && shows[1].time === null,
    "a postponed concert without a place on the map", shows[1]);
  check(!JSON.stringify(response.data).includes("test-ticketmaster"), "the key isn't passed on");
  const callsBefore = ticketmasterCalls;
  response = await call("GET", "/v1/events?artist=COLDPLAY");
  check(response.status === 200 && response.data.events?.length === 2 && ticketmasterCalls === callsBefore,
    "concerts from the cache", [ticketmasterCalls, callsBefore, response.data]);
  response = await call("GET", "/v1/events?artist=Nobody%20Here");
  check(response.status === 200 && response.data.events?.length === 0, "an artist without concerts", response.data);
  response = await call("GET", "/v1/events?artist=Broken");
  check(response.status === 502 && response.data.error === "events_unavailable", "Ticketmaster failing", response.data);

  // Signing up on the page, confirming the address from the email, then signing in.
  const email = `test-${randomUUID().slice(0, 8)}@example.com`;
  const password = "correct-horse";
  const browser = new Map();
  response = await call("GET", "/v1/auth/start?client=web", { cookies: browser });
  check(response.status === 303 && response.headers.get("Location") === "/account?login=web", "web login start", [response.headers.get("Location"), [...response.headers]]);
  response = await call("POST", "/v1/auth/register", { body: { email, password, language: "it" }, cookies: browser });
  check(response.status === 200 && response.data.verify === true, "register", response.data);
  check(lastEmail()?.to?.[0] === email && lastEmail().subject.startsWith("Conferma"), "confirmation email", lastEmail());
  const stored = sql(`SELECT password_hash FROM accounts WHERE email_normalized = '${email}'`)[0]?.password_hash ?? "";
  // Cloudflare's Web Crypto refuses more than 100,000 PBKDF2 iterations (a local copy doesn't).
  check(/^pbkdf2-sha256\$100000\$[A-Za-z0-9_-]{43}$/.test(stored), "password stored with its iterations", stored.slice(0, 22));
  response = await call("POST", "/v1/auth/login", { body: { email, password }, cookies: browser });
  check(response.status === 403 && response.data.error === "email_not_verified", "unconfirmed address refused", response.data);
  const verifyLink = new URL(lastEmail()?.text?.match(/https:\/\/\S+/)?.[0] ?? "invalid:");
  check(verifyLink.pathname === "/v1/auth/verify", "confirmation link", verifyLink.href);
  response = await call("GET", verifyLink.pathname + verifyLink.search);
  check(response.status === 303 && response.headers.get("Location") === "/account?verify=success", "address confirmed", response.status);
  // Pre-hijacking: an address someone registered first, unconfirmed, keeps nobody's password.
  const squatted = `squat-${randomUUID().slice(0, 8)}@example.com`;
  const squatter = { "CF-Connecting-IP": "203.0.113.9" };
  const squatterBrowser = new Map();
  await call("POST", "/v1/auth/register", { body: { email: squatted, password: "attacker pass#1" }, headers: squatter });
  const beforeSecond = emails.length;
  response = await call("POST", "/v1/auth/register", { body: { email: squatted, password: "owner pass#1" }, headers: squatter });
  check(response.status === 200 && response.data.verify === true && emails.length === beforeSecond + 1 && lastEmail().to[0] === squatted,
    "a second registration sends the confirmation again", response.data);
  check(sql(`SELECT password_hash FROM accounts WHERE email_normalized = '${squatted}'`)[0]?.password_hash === null,
    "an unconfirmed address keeps no password");
  const squatLink = new URL(lastEmail().text.match(/https:\/\/\S+/)[0]);
  response = await call("GET", squatLink.pathname + squatLink.search);
  check(response.status === 303 && response.headers.get("Location") === "/account?verify=password", "no password: the page is told to choose one", response.headers.get("Location"));
  await call("GET", "/v1/auth/start?client=web", { cookies: squatterBrowser, headers: squatter });
  response = await call("POST", "/v1/auth/login", { body: { email: squatted, password: "attacker pass#1" }, cookies: squatterBrowser, headers: squatter });
  check(response.status === 401, "the first registrant's password doesn't work once confirmed", response.status);
  for (const weak of ["sh0rt!", "longenough1", "only letters and spaces"]) {
    response = await call("POST", "/v1/auth/register", { body: { email: `weak-${randomUUID().slice(0, 8)}@example.com`, password: weak }, cookies: browser });
    check(response.status === 400 && response.data.error === "weak_password", `weak password refused (${weak})`, response.data);
  }
  response = await call("POST", "/v1/auth/login", { body: { email, password: "wrong password!!" }, cookies: browser });
  check(response.status === 401, "wrong password refused", response.status);
  response = await call("POST", "/v1/auth/login", { body: { email, password }, cookies: browser, origin: "https://evil.test" });
  check(response.status === 403, "login from another origin refused", response.status);
  response = await call("POST", "/v1/auth/login", { body: { email: email.toUpperCase(), password }, cookies: browser });
  check(response.status === 200 && response.data.redirect === "/account", "web login", response.data);
  check(browser.has("__Host-seaglass-session"), "session cookie set");

  response = await call("GET", "/v1/account", { cookies: browser });
  check(response.status === 200 && response.data.email === email && response.data.emailVerified === true, "account", response.data);
  check(response.data.membership?.available === true && response.data.membership.linked === false &&
    response.data.membership.joinURL === "https://www.patreon.com/seaglass", "membership", response.data.membership);
  const accountId = response.data.id;

  // The profile, edited on the page.
  response = await call("PUT", "/v1/sync/profile/profile", {
    cookies: browser, body: { revision: 0, operationId: randomUUID(), data: { firstName: " Ada ", lastName: "Lovelace" } },
  });
  check(response.status === 200 && response.data.revision === 1 && response.data.data.firstName === "Ada", "profile saved", response.data);
  response = await call("PUT", "/v1/sync/profile/profile", {
    cookies: browser, origin: null, body: { revision: 1, operationId: randomUUID(), data: { firstName: "Eve" } },
  });
  check(response.status === 403, "cookie write without Origin refused", response.status);
  response = await call("PUT", "/v1/sync/profile/profile", {
    cookies: browser, body: { revision: 0, operationId: randomUUID(), data: { firstName: "Eve" } },
  });
  check(response.status === 409 && response.data.current?.data?.firstName === "Ada", "stale profile refused", response.data);

  // The app's sign-in: the page, then the code exchanged with the verifier.
  const verifier = base64url(randomBytes(32));
  const challenge = base64url(createHash("sha256").update(verifier).digest());
  const appState = base64url(randomBytes(32));
  const appBrowser = new Map();
  response = await call("GET", `/v1/auth/start?challenge=${challenge}&state=${appState}`, { cookies: appBrowser });
  check(response.status === 303 && response.headers.get("Location") === "/account?login=app", "app login start", response.status);
  // "Crea account" in the app's welcome screen: the page opens on its sign-up; nothing else is passed on.
  response = await call("GET", `/v1/auth/start?challenge=${challenge}&state=${appState}&view=register`, { cookies: new Map() });
  check(response.headers.get("Location") === "/account?login=app&view=register", "app login start on the sign-up", response.headers.get("Location"));
  response = await call("GET", `/v1/auth/start?challenge=${challenge}&state=${appState}&view=developer`, { cookies: new Map() });
  check(response.headers.get("Location") === "/account?login=app", "app login start with another view", response.headers.get("Location"));
  // TestFlight's version says so, and the page leaves Premium out (it isn't sold there).
  const fromTestFlight = { "CF-Connecting-IP": "203.0.113.12" };
  response = await call("GET", `/v1/auth/start?challenge=${challenge}&state=${appState}&view=register&edition=testflight`, { cookies: new Map(), headers: fromTestFlight });
  check(response.headers.get("Location") === "/account?login=app&view=register&edition=testflight", "TestFlight's login start", response.headers.get("Location"));
  response = await call("GET", `/v1/auth/start?challenge=${challenge}&state=${appState}&edition=other`, { cookies: new Map(), headers: fromTestFlight });
  check(response.headers.get("Location") === "/account?login=app", "login start with an unknown edition", response.headers.get("Location"));
  response = await call("POST", "/v1/auth/login", { body: { email, password }, cookies: appBrowser });
  const callback = new URL(response.data?.redirect ?? "invalid:");
  check(callback.protocol === "com.onda.player.auth:" && callback.searchParams.get("state") === appState, "app callback", response.data);
  response = await call("POST", "/v1/auth/exchange", { body: { code: callback.searchParams.get("code"), verifier: base64url(randomBytes(32)) } });
  check(response.status === 401, "exchange with the wrong verifier refused", response.status);
  response = await call("GET", `/v1/auth/start?challenge=${challenge}&state=${appState}`, { cookies: appBrowser });
  response = await call("POST", "/v1/auth/login", { body: { email, password }, cookies: appBrowser });
  const code = new URL(response.data.redirect).searchParams.get("code");
  response = await call("POST", "/v1/auth/exchange", { body: { code, verifier } });
  check(response.status === 200 && response.data.accountId === accountId && typeof response.data.token === "string", "exchange", response.data);
  const token = response.data.token;
  response = await call("POST", "/v1/auth/exchange", { body: { code, verifier } });
  check(response.status === 401, "a code works once", response.status);

  // The app's library.
  const track = { id: "yt:dQw4w9WgXcQ", videoId: "dQw4w9WgXcQ", title: "Song", artist: "Artist", primaryArtist: "Artist", duration: 213 };
  const library = { liked: [track], playlists: [{ id: randomUUID(), title: "Mix", tracks: [track] }], history: [track] };
  response = await call("PUT", "/v1/sync/library/library", { bearer: token, origin: null, body: { revision: 0, operationId: randomUUID(), data: library } });
  check(response.status === 200 && response.data.revision === 1, "library pushed", response.data);
  response = await call("PUT", "/v1/sync/library/library", { bearer: token, origin: null, body: { revision: 0, operationId: randomUUID(), data: library } });
  check(response.status === 409 && response.data.current?.revision === 1, "stale library refused", response.data);
  response = await call("PUT", "/v1/sync/preferences/" + randomUUID(), {
    bearer: token, origin: null, body: { revision: 0, operationId: randomUUID(), data: { values: { "player.crossfade": 6, "eq.preset": "rock" } } },
  });
  check(response.status === 200, "preferences pushed", response.data);
  const withPreferences = { ...library, preferences: { "playback.crossfade": 6, "audio.spatial": true, "theme.accent": "blue" } };
  response = await call("PUT", "/v1/sync/library/library", { bearer: token, origin: null, body: { revision: 1, operationId: randomUUID(), data: withPreferences } });
  check(response.status === 200 && response.data.revision === 2 && response.data.data.preferences?.["audio.spatial"] === true,
    "library with preferences pushed", response.data);
  response = await call("PUT", "/v1/sync/library/library", {
    bearer: token, origin: null, body: { revision: 2, operationId: randomUUID(), data: { ...library, preferences: { "bad key!": 1 } } },
  });
  check(response.status === 400, "invalid preferences refused", response.status);
  response = await call("GET", "/v1/sync/library", { bearer: token });
  check(response.data.record?.data?.playlists?.[0]?.title === "Mix" && response.data.record.revision === 2, "library pulled", response.data);

  // The playlists that follow one on Spotify: apart from the library, so that an app that doesn't know them can't drop them.
  const linkedID = randomUUID(), likedID = "5b07f1d0-5ea6-4a55-9b07-00000000004c";
  const links = {
    [linkedID]: { uri: "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M", name: "On the road", byLink: true, lastSync: 1_798_000_000.5,
      rows: [["song one|artist", "dQw4w9WgXcQ"], ["song two|artist", null]] },
    [likedID]: { uri: "spotify:collection:tracks", name: "", rows: [] },
  };
  const putLinks = (revision, data, operationId = randomUUID(), options = { bearer: token, origin: null }) =>
    call("PUT", "/v1/sync/spotify", { ...options, body: { revision, operationId, data } });
  response = await call("GET", "/v1/sync/spotify", { bearer: token });
  check(response.status === 200 && response.data.record === null, "no Spotify links yet", response.data);
  const operation = randomUUID();
  response = await putLinks(0, { links }, operation);
  check(response.status === 200 && response.data.revision === 1 && response.data.data.links[linkedID].rows.length === 2 &&
    response.data.data.links[linkedID].rows[1][1] === null, "Spotify links pushed", response.data);
  response = await putLinks(0, { links }, operation);
  check(response.status === 200 && response.data.revision === 1, "the same push again changes nothing", response.data);
  response = await putLinks(0, { links: {} });
  check(response.status === 409 && response.data.current?.data.links[linkedID].name === "On the road", "stale Spotify links refused", response.data);
  response = await putLinks(1, { links: { [linkedID]: links[linkedID] } });
  check(response.status === 200 && response.data.revision === 2, "a link taken away", response.data);
  response = await call("GET", "/v1/sync/spotify", { bearer: token });
  check(response.data.record?.revision === 2 && Object.keys(response.data.record.data.links).join() === linkedID, "Spotify links pulled", response.data);
  const one = links[linkedID];
  for (const [what, bad] of [
    ["an address that isn't Spotify's", { [linkedID]: { ...one, uri: "https://example.com" } }],
    ["a key that isn't a playlist's", { nothing: one }],
    ["a row that isn't one", { [linkedID]: { ...one, rows: [["song"]] } }],
    ["a video that isn't one", { [linkedID]: { ...one, rows: [["song", "javascript:"]] } }],
    ["a name too long", { [linkedID]: { ...one, name: "n".repeat(501) } }],
    ["too many", Object.fromEntries(Array.from({ length: 1002 }, () => [randomUUID(), { ...one, rows: [] }]))],
    ["a list", []],
  ]) {
    response = await putLinks(2, { links: bad });
    check(response.status === 400 && response.data.error === "invalid_record", "Spotify links refused: " + what, response.data);
  }
  response = await call("GET", "/v1/sync/spotify", {});
  check(response.status === 401, "Spotify links need an account", response.status);
  response = await call("GET", "/v1/sync/library", { bearer: token });
  check(response.data.record?.revision === 2, "the library is as it was", response.data);

  // A session in use is renewed past half its life.
  sql(`UPDATE sessions SET expires_at = strftime('%s', 'now') + 3600 WHERE account_id = '${accountId}'`);
  response = await call("GET", "/v1/account", { bearer: token });
  const tokenHash = createHash("sha256").update(token).digest("base64url");
  const renewed = sql(`SELECT expires_at - strftime('%s', 'now') AS left FROM sessions WHERE token_hash = '${tokenHash}'`)[0];
  check(response.status === 200 && renewed.left > 29 * 86_400 - 60, "session renewed", renewed);
  response = await call("GET", "/v1/account", { bearer: token });
  check(response.data.records?.playlist === 1 && response.data.records?.favorites === 1 && response.data.syncedAt > 0 &&
    response.data.profile?.lastName === "Lovelace", "account counts", response.data);

  // The app opens the page signed in: a link that works once.
  response = await call("POST", "/v1/auth/web-link", { bearer: token, origin: null, body: { view: "premium" } });
  const webLink = new URL(response.data?.url ?? "invalid:");
  check(response.status === 200 && webLink.pathname === "/v1/auth/web" && webLink.searchParams.get("view") === "premium",
    "web link made", response.data);
  const linkedBrowser = new Map();
  response = await call("GET", webLink.pathname + webLink.search, { cookies: linkedBrowser });
  check(response.status === 303 && response.headers.get("Location") === "/account?view=premium" &&
    linkedBrowser.has("__Host-seaglass-session"), "web link signs the browser in", response.status);
  response = await call("GET", "/v1/account", { cookies: linkedBrowser });
  check(response.status === 200 && response.data.id === accountId, "the browser is in the account", response.data);
  const replay = new Map();
  response = await call("GET", webLink.pathname + webLink.search, { cookies: replay });
  check(response.status === 303 && !replay.has("__Host-seaglass-session"), "a web link works once", response.status);
  // Deleting the account starts in the app too, and TestFlight's version says which it is.
  for (const [body, location] of [
    [{ view: "delete" }, "/account?view=delete"],
    [{ view: "delete", edition: "testflight" }, "/account?view=delete&edition=testflight"],
    [{ view: "account", edition: "testflight" }, "/account?edition=testflight"],
    [{ view: "developer", edition: "https://example.com" }, "/account"],
  ]) {
    response = await call("POST", "/v1/auth/web-link", { bearer: token, origin: null, body, headers: fromTestFlight });
    const link = new URL(response.data?.url ?? "invalid:");
    response = await call("GET", link.pathname + link.search, { cookies: new Map() });
    check(response.status === 303 && response.headers.get("Location") === location, `web link to ${location}`, response.headers.get("Location"));
  }
  response = await call("POST", "/v1/auth/web-link", { cookies: browser, body: {} });
  check(response.status === 403, "only the app makes web links", response.status);

  // Patreon: the page's link starts at Patreon, and comes back only to the browser that started it.
  response = await call("POST", "/v1/patreon/connect", { cookies: browser, body: {} });
  const authorize = new URL(response.data?.redirect ?? "invalid:");
  check(authorize.origin === "https://www.patreon.com" && authorize.searchParams.get("redirect_uri") === origin + "/v1/patreon/callback",
    "patreon authorize", response.data);
  response = await call("GET", `/v1/patreon/callback?state=${authorize.searchParams.get("state")}&code=abc`);
  check(response.status === 303 && response.headers.get("Location") === "/account?patreon=failed", "callback without the session refused");

  sql(`INSERT INTO patreon_links (account_id, patreon_user_id, patron_status, entitled_cents, linked_at, updated_at)
    VALUES ('${accountId}', '987654', NULL, 0, 1, 1)`);
  const event = JSON.stringify({
    data: {
      type: "member", id: "m-1",
      attributes: { patron_status: "active_patron", currently_entitled_amount_cents: 500 },
      relationships: { user: { data: { id: "987654", type: "user" } }, campaign: { data: { id: "4242", type: "campaign" } } },
    },
  });
  const signature = createHmac("md5", webhookSecret).update(event).digest("hex");
  response = await call("POST", "/v1/patreon/webhook", {
    raw: true, body: event, origin: null, headers: { "X-Patreon-Event": "members:pledge:create", "X-Patreon-Signature": "0".repeat(32) },
  });
  check(response.status === 401, "unsigned webhook refused", response.status);
  response = await call("POST", "/v1/patreon/webhook", {
    raw: true, body: event, origin: null, headers: { "X-Patreon-Event": "members:pledge:create", "X-Patreon-Signature": signature },
  });
  check(response.status === 200 && response.data.accepted, "webhook accepted", response.data);
  response = await call("GET", "/v1/premium", { bearer: token });
  check(response.data.premium === true && response.data.entitledCents === 500, "premium", response.data);
  response = await call("POST", "/v1/patreon/webhook", {
    raw: true, body: event, origin: null, headers: { "X-Patreon-Event": "members:delete", "X-Patreon-Signature": signature },
  });
  response = await call("GET", "/v1/premium", { bearer: token });
  check(response.data.premium === false && response.data.status === "former_patron", "membership ended", response.data);
  // Lyrics translations (the Windows app): for Premium members only, once Premium can be bought.
  const lyrics = ["I love you baby", "", "and you know it's true", "I love you baby", "oh oh oh what can I do", "when you call my name"];
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: lyrics, target: "it" } });
  check(response.status === 403 && response.data.error === "premium_required", "translations need Premium", response.data);
  response = await call("POST", "/v1/translate", { origin: null, body: { lines: lyrics, target: "it" } });
  check(response.status === 401, "translations need an account", response.status);

  // The free trial: seven days of Premium, once for each account, started by its owner.
  response = await call("GET", "/v1/status");
  check(response.data.trialDays === 7, "the trial is offered", response.data);
  response = await call("GET", "/v1/premium", { bearer: token });
  check(response.data.trial?.available === true && response.data.trial.active === false && response.data.trial.endsAt === null,
    "trial available", response.data);
  response = await call("POST", "/v1/premium/trial", { origin: null, body: {} });
  check(response.status === 401, "a trial needs an account", response.status);
  response = await call("POST", "/v1/premium/trial", { cookies: browser, origin: "https://evil.test", body: {} });
  check(response.status === 403, "a trial from another origin refused", response.status);
  const attempts = await Promise.all([1, 2, 3].map(() => call("POST", "/v1/premium/trial", { bearer: token, origin: null, body: {} })));
  const trialStarted = attempts.find((attempt) => attempt.status === 200);
  const trialLeft = (trialStarted?.data.trial?.endsAt ?? 0) - Date.now() / 1000;
  check(attempts.filter((attempt) => attempt.status === 200).length === 1 &&
    attempts.filter((attempt) => attempt.status === 409).length === 2, "a trial starts once", attempts.map((attempt) => attempt.status));
  check(trialStarted?.data.premium === true && trialStarted.data.trial.active === true && trialStarted.data.trial.available === false &&
    Math.abs(trialLeft - 7 * 86_400) < 60, "the trial is Premium for seven days", trialStarted?.data);
  response = await call("GET", "/v1/account", { bearer: token });
  check(response.data.membership?.premium === true && response.data.membership.trial?.active === true, "the account shows the trial", response.data.membership);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: ["na na na"], target: "it" } });
  check(response.status === 422, "the trial opens Premium's features", response.data);
  sql(`UPDATE accounts SET premium_trial_started_at = premium_trial_started_at - 7 * 86400 WHERE id = '${accountId}'`);
  response = await call("GET", "/v1/premium", { bearer: token });
  check(response.data.premium === false && response.data.trial?.active === false && response.data.trial.available === false &&
    response.data.trial.endsAt > 0, "the trial ends by itself", response.data);
  response = await call("POST", "/v1/premium/trial", { bearer: token, origin: null, body: {} });
  check(response.status === 409 && response.data.error === "trial_used", "no second trial", response.data);
  response = await call("POST", "/v1/patreon/disconnect", { cookies: browser, body: {} });
  check(response.status === 204, "patreon unlinked", response.status);
  sql(`UPDATE accounts SET premium_lifetime = 1 WHERE id = '${accountId}'`);
  response = await call("GET", "/v1/premium", { bearer: token });
  check(response.data.premium === true && response.data.lifetime === true && response.data.linked === false,
    "premium for life without Patreon", response.data);
  sql(`UPDATE accounts SET premium_trial_started_at = NULL WHERE id = '${accountId}'`);
  response = await call("GET", "/v1/premium", { bearer: token });
  check(response.data.trial?.available === false, "no trial offered to who has Premium", response.data);
  response = await call("POST", "/v1/premium/trial", { bearer: token, origin: null, body: {} });
  check(response.status === 409 && response.data.error === "premium_active", "a trial isn't spent on Premium", response.data);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: lyrics, target: "it" } });
  check(response.status === 200 && response.data.source === "en" && response.data.target === "it" &&
    JSON.stringify(response.data.lines) === JSON.stringify(["[it] I love you baby", "", "[it] and you know it's true", "[it] I love you baby",
      "[it] oh oh oh what can I do", "[it] when you call my name"]), "lyrics translated line by line", response.data);
  check(translations.length === 4 && translations.every((input) => input.source_lang === "en" && input.target_lang === "it"),
    "each different line translated once, from the language recognised", translations);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: ["Ti amo e non ti lascio più", "sei la mia vita, amore mio", "come il mare che non dorme"], target: "it" } });
  check(response.status === 409 && response.data.error === "same_language" && response.data.source === "it", "lyrics already in the language", response.data);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: ["Te quiero más que a nada", "eres mi vida y mi amor", "no me dejes nunca"], target: "en" } });
  check(response.status === 200 && response.data.source === "es", "Spanish recognised", response.data);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: ["君の名前を呼んでいる", "夜空に光る星のように"], target: "it" } });
  check(response.status === 200 && response.data.source === "ja", "Japanese recognised", response.data);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: ["na na na", "la la la"], target: "it" } });
  check(response.status === 422 && response.data.error === "language_unknown", "no language to recognise", response.data);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: lyrics, target: "xx" } });
  check(response.status === 400 && response.data.error === "unsupported_language", "unknown target language", response.data);
  response = await call("POST", "/v1/translate", { bearer: token, origin: null, body: { lines: Array(401).fill("hello"), target: "it" } });
  check(response.status === 400 && response.data.error === "invalid_lines", "too many lines", response.data);
  sql(`UPDATE accounts SET premium_lifetime = 0 WHERE id = '${accountId}'`);

  // YouTube: linked on the page through Google (only in the browser that started it, and only with
  // the read-only permission ticked), then the app lists the playlists and their songs.
  response = await call("GET", "/v1/youtube/playlists", { bearer: token });
  check(response.status === 409 && response.data.error === "youtube_not_linked", "no playlists before linking", response.data);
  response = await call("GET", "/v1/youtube", { bearer: token });
  check(response.data.available === true && response.data.linked === false, "YouTube not linked yet", response.data);
  const startGoogle = async () => {
    const started = await call("POST", "/v1/youtube/connect", { cookies: browser, body: {} });
    return new URL(started.data?.redirect ?? "invalid:");
  };
  let consent = await startGoogle();
  check(consent.origin === "https://accounts.google.com" && consent.searchParams.get("redirect_uri") === origin + "/v1/youtube/callback" &&
    consent.searchParams.get("scope") === "https://www.googleapis.com/auth/youtube.readonly" &&
    consent.searchParams.get("access_type") === "offline" && consent.searchParams.get("client_id") === "test-google", "google consent", consent.href);
  response = await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&code=good-code`);
  check(response.status === 303 && response.headers.get("Location") === "/account?youtube=failed", "callback without the session refused");
  response = await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&code=good-code`, { cookies: browser });
  check(response.headers.get("Location") === "/account?youtube=failed", "a state works once", response.headers.get("Location"));
  consent = await startGoogle();
  response = await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&error=access_denied`, { cookies: browser });
  check(response.headers.get("Location") === "/account?youtube=cancelled", "cancelled on Google's page", response.headers.get("Location"));
  consent = await startGoogle();
  response = await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&code=no-scope`, { cookies: browser });
  check(response.headers.get("Location") === "/account?youtube=scope" && google.revoked.includes("refresh-x"),
    "without the permission nothing is linked", [response.headers.get("Location"), google.revoked]);
  consent = await startGoogle();
  response = await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&code=good-code`, { cookies: browser });
  check(response.headers.get("Location") === "/account?youtube=linked", "YouTube linked", response.headers.get("Location"));
  const youtubeRow = sql(`SELECT channel_title, refresh_token, access_token FROM youtube_links WHERE account_id = '${accountId}'`)[0] ?? {};
  check(youtubeRow.channel_title === "Canale di prova" && youtubeRow.refresh_token && !youtubeRow.refresh_token.includes("refresh-1") &&
    !String(youtubeRow.access_token).includes("access-1"), "Google's tokens are stored encrypted", youtubeRow);
  response = await call("GET", "/v1/account", { bearer: token });
  check(response.data.youtube?.linked === true && response.data.youtube.channel === "Canale di prova" && response.data.youtube.expired === false,
    "the account shows YouTube", response.data.youtube);

  response = await call("GET", "/v1/youtube/playlists", { bearer: token });
  const lists = response.data?.playlists ?? [];
  check(response.status === 200 && response.data.liked === "LL" && lists.map((list) => list.id).join() === "PLmix,PLodd,PLsecond",
    "the account's playlists, both pages, the broken ones left out", response.data);
  check(lists[0]?.title === "Estate 2026" && lists[0].count === 5 && lists[0].privacy === "private" &&
    lists[0].thumbnail === "https://i.ytimg.com/vi/aaaaaaaaaaa/mqdefault.jpg", "a playlist's details", lists[0]);
  check(lists[1]?.count === null && lists[1].thumbnail === null && lists[1].privacy === null, "odd details are dropped", lists[1]);
  check(google.calls.at(-1)?.token === "access-1", "the stored access token is used", google.calls.at(-1));

  response = await call("GET", "/v1/youtube/playlists/PLmix", { bearer: token });
  const songs = response.data?.tracks ?? [];
  check(response.status === 200 && songs.map((song) => song.videoId).join() === "aaaaaaaaaaa,bbbbbbbbbbb,ccccccccccc" && response.data.next === "T5",
    "200 songs a call, without deleted, private or broken videos", response.data);
  check(songs[0]?.title === "Onda lunga" && songs[0].artist === "Cantante Uno" && songs[0].thumbnail?.startsWith("https://i.ytimg.com/"),
    "a song of YouTube Music", songs[0]);
  check(songs[1]?.title === "Notte chiara" && songs[1].artist === "Cantante Due", "a video's title split on its artist", songs[1]);
  check(songs[2]?.title === "Dal vivo - Parte 2" && songs[2].artist === "Gruppo Tre", "a dash that isn't the artist's stays", songs[2]);
  response = await call("GET", "/v1/youtube/playlists/PLmix?page=T5", { bearer: token });
  check(response.data?.tracks?.map((song) => song.videoId).join() === "eeeeeeeeeee" && response.data.tracks[0].title === "Ultima" &&
    response.data.next === null, "the rest of the playlist", response.data);
  response = await call("GET", "/v1/youtube/playlists/PLmix?page=bad%20page", { bearer: token });
  check(response.status === 400, "a page token is checked", response.status);
  response = await call("GET", "/v1/youtube/playlists/PLgone", { bearer: token });
  check(response.status === 404 && response.data.error === "playlist_not_found", "a playlist that's gone", response.data);
  response = await call("GET", "/v1/youtube/playlists/PLquota", { bearer: token });
  check(response.status === 503 && response.data.error === "youtube_quota", "YouTube's quota used up", response.data);
  response = await call("GET", "/v1/youtube/playlists/PLmix", { cookies: new Map() });
  check(response.status === 401, "playlists need the account", response.status);

  // An access token Google refuses, or one that expired: a new one from the refresh token.
  google.refuseAccess.add("access-1");
  let before = google.tokens.length;
  response = await call("GET", "/v1/youtube/playlists", { bearer: token });
  check(response.status === 200 && google.tokens.length === before + 1 && google.tokens.at(-1).grant_type === "refresh_token",
    "a refused access token is renewed", [response.status, google.tokens.length - before]);
  sql(`UPDATE youtube_links SET access_expires_at = 0 WHERE account_id = '${accountId}'`);
  before = google.tokens.length;
  response = await call("GET", "/v1/youtube/playlists", { bearer: token });
  check(response.status === 200 && google.tokens.length === before + 1, "an expired access token is renewed", google.tokens.length - before);
  // Google refuses the refresh token (revoked, or a week old while the app is in testing): link again.
  google.refuseRefresh = true;
  sql(`UPDATE youtube_links SET access_expires_at = 0 WHERE account_id = '${accountId}'`);
  response = await call("GET", "/v1/youtube/playlists", { bearer: token });
  check(response.status === 409 && response.data.error === "youtube_reconnect", "a refused sign-in asks to link again", response.data);
  response = await call("GET", "/v1/youtube", { bearer: token });
  check(response.data.linked === true && response.data.expired === true, "the link shows it needs linking again", response.data);
  google.refuseRefresh = false;
  google.refuseAccess.clear();
  consent = await startGoogle();
  response = await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&code=good-code`, { cookies: browser });
  response = await call("GET", "/v1/youtube", { bearer: token });
  check(response.data.expired === false, "linked again", response.data);
  response = await call("POST", "/v1/youtube/disconnect", { cookies: browser, body: {} });
  check(response.status === 204 && google.revoked.at(-1) === "refresh-1", "unlinking revokes Google's access", google.revoked);
  response = await call("GET", "/v1/youtube", { bearer: token });
  check(response.data.linked === false, "YouTube unlinked", response.data);
  consent = await startGoogle();
  await call("GET", `/v1/youtube/callback?state=${consent.searchParams.get("state")}&code=good-code`, { cookies: browser });

  // A new password ends the other sessions (the app's), not this one.
  response = await call("POST", "/v1/account/password", { cookies: browser, body: { current: "wrong password!!", password: "another pass!" } });
  check(response.status === 401, "password change needs the current one", response.status);
  response = await call("POST", "/v1/account/password", { cookies: browser, body: { current: password, password: "another pass!" } });
  check(response.status === 200, "password changed", response.data);
  response = await call("GET", "/v1/account", { bearer: token });
  check(response.status === 401, "the app was signed out", response.status);
  response = await call("GET", "/v1/account", { cookies: browser });
  check(response.status === 200, "the page stayed signed in", response.status);

  // A forgotten password: a six-digit code by email, five tries, every session ends. From
  // another address: sign-in requests are limited to 20 a minute for each.
  const fromElsewhere = { "CF-Connecting-IP": "203.0.113.7" };
  const sent = emails.length;
  response = await call("POST", "/v1/auth/reset/request", { body: { email, language: "en" }, headers: fromElsewhere });
  const resetCode = lastEmail()?.text?.match(/\b\d{6}\b/)?.[0];
  check(response.status === 200 && emails.length === sent + 1 && resetCode && lastEmail().subject.includes("code"), "reset code sent", lastEmail());
  response = await call("POST", "/v1/auth/reset/request", { body: { email: "nobody@example.com" }, headers: fromElsewhere });
  check(response.status === 200 && emails.length === sent + 1, "no email for an unknown address, same answer", response.data);
  response = await call("POST", "/v1/auth/reset/request", { body: { email }, headers: fromElsewhere });
  check(response.status === 200 && emails.length === sent + 1, "one code a minute", emails.length);
  const wrongCode = resetCode === "000000" ? "111111" : "000000";
  response = await call("POST", "/v1/auth/reset", { body: { email, code: wrongCode, password: "reset pass#1" }, headers: fromElsewhere });
  check(response.status === 400 && response.data.error === "invalid_reset", "wrong code refused", response.data);
  response = await call("POST", "/v1/auth/reset", { body: { email, code: resetCode, password: "reset pass#1" }, headers: fromElsewhere });
  check(response.status === 200, "password reset", response.data);
  response = await call("GET", "/v1/account", { cookies: browser });
  check(response.status === 401, "a reset signs out everywhere", response.status);
  response = await call("POST", "/v1/auth/reset", { body: { email, code: resetCode, password: "reset pass#1" }, headers: fromElsewhere });
  check(response.status === 400, "a code works once", response.status);
  sql(`UPDATE email_tokens SET created_at = created_at - 120`);
  response = await call("POST", "/v1/auth/reset/request", { body: { email }, headers: fromElsewhere });
  const secondCode = lastEmail()?.text?.match(/\b\d{6}\b/)?.[0];
  const otherCode = secondCode === "000000" ? "111111" : "000000";
  for (let attempt = 1; attempt <= 4; attempt += 1) {
    response = await call("POST", "/v1/auth/reset", { body: { email, code: otherCode, password: "yet another?" }, headers: fromElsewhere });
  }
  check(response.status === 400 && response.data.error === "invalid_reset", "four wrong codes", response.data);
  response = await call("POST", "/v1/auth/reset", { body: { email, code: otherCode, password: "yet another?" }, headers: fromElsewhere });
  check(response.status === 400 && response.data.error === "too_many_attempts", "the fifth ends the code", response.data);
  response = await call("POST", "/v1/auth/reset", { body: { email, code: secondCode, password: "yet another?" }, headers: fromElsewhere });
  check(response.status === 400, "an ended code doesn't work", response.data);

  // Wrong codes sent all at once still count one by one: after five, the code is gone.
  sql(`UPDATE email_tokens SET created_at = created_at - 120`);
  const racing = { "CF-Connecting-IP": "203.0.113.10" };
  await call("POST", "/v1/auth/reset/request", { body: { email }, headers: racing });
  const racedCode = lastEmail()?.text?.match(/\b\d{6}\b/)?.[0];
  const racedWrong = racedCode === "000000" ? "111111" : "000000";
  await Promise.all(Array.from({ length: 12 }, () =>
    call("POST", "/v1/auth/reset", { body: { email, code: racedWrong, password: "yet another?" }, headers: racing })));
  response = await call("POST", "/v1/auth/reset", { body: { email, code: racedCode, password: "yet another?" }, headers: racing });
  check(response.status === 400, "parallel wrong codes end the code too", response.data);

  // Signing in with the reset password, signing out everywhere, deleting the account (with
  // everything that went with it). From another address: the checks above come close to the 20
  // sign-in requests a minute the service allows each one.
  const later = { "CF-Connecting-IP": "203.0.113.11" };
  response = await call("GET", "/v1/auth/start?client=web", { cookies: browser, headers: later });
  response = await call("POST", "/v1/auth/login", { body: { email, password: "reset pass#1" }, cookies: browser, headers: later });
  check(response.status === 200, "login with the reset password", response.data);
  response = await call("DELETE", "/v1/sessions", { cookies: browser });
  check(response.status === 204 && !browser.has("__Host-seaglass-session"), "signed out everywhere", response.status);
  response = await call("GET", "/v1/auth/start?client=web", { cookies: browser, headers: later });
  response = await call("POST", "/v1/auth/login", { body: { email, password: "reset pass#1" }, cookies: browser, headers: later });
  check(response.status === 200, "login again", response.data);
  response = await call("DELETE", "/v1/account", { cookies: browser, body: { confirm: "yes" } });
  check(response.status === 400, "deletion needs the confirmation", response.status);
  response = await call("DELETE", "/v1/account", { cookies: browser, body: { confirm: "ELIMINA IL MIO ACCOUNT" } });
  check(response.status === 204, "account deleted", response.status);
  const left = sql(`SELECT (SELECT COUNT(*) FROM sync_records WHERE account_id = '${accountId}') AS records,
    (SELECT COUNT(*) FROM sessions WHERE account_id = '${accountId}') AS sessions,
    (SELECT COUNT(*) FROM patreon_links WHERE account_id = '${accountId}') AS links,
    (SELECT COUNT(*) FROM youtube_links WHERE account_id = '${accountId}') AS youtube,
    (SELECT COUNT(*) FROM spotify_links WHERE account_id = '${accountId}') AS spotify`)[0];
  check(left.records === 0 && left.sessions === 0 && left.links === 0 && left.youtube === 0 && left.spotify === 0, "nothing left behind", left);
  check(google.revoked.filter((revoked) => revoked === "refresh-1").length === 2, "deleting the account revokes YouTube's access", google.revoked);
} catch (error) {
  crashed(error);
} finally {
  await stop();
  ticketmaster.close();
  translator.close();
  googleServer.close();
}
finish();
