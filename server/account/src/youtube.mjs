import { HttpError, json, respond, unix } from "./http.mjs";

// YouTube search and playlists, through YouTube's official Data API: the account page links a Google account
// (OAuth as a web app, with the read-only "youtube.readonly" scope) and the apps then list its
// playlists and the songs in them, to import them into the library. Nothing is ever written to the
// YouTube account. Google's refresh token is kept, encrypted with a key derived from the OAuth
// client's secret (which a refresh token needs anyway), until the account is unlinked or deleted;
// the access token too, until it expires.

const authorizeURL = "https://accounts.google.com/o/oauth2/v2/auth";
const defaultOAuthEndpoint = "https://oauth2.googleapis.com";
const defaultApiEndpoint = "https://www.googleapis.com/youtube/v3";
const scope = "https://www.googleapis.com/auth/youtube.readonly";
const stateLifetime = 600;
// Each page is 50, and one unit of the project's daily quota: up to 200 playlists, and 200 songs a
// call (the app asks for the next 200 until there are none).
const playlistPages = 4;
const itemPagesPerCall = 4;
const encoder = new TextEncoder();
const decoder = new TextDecoder();
const playlistIdPattern = /^[A-Za-z0-9_-]{2,64}$/;
const videoIdPattern = /^[A-Za-z0-9_-]{11}$/;
const pageTokenPattern = /^[A-Za-z0-9_=-]{1,256}$/;

function base64url(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}
function fromBase64url(text) {
  const binary = atob(text.replaceAll("-", "+").replaceAll("_", "/"));
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}
async function hash(value) {
  return base64url(new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(value))));
}

export function youtubeConfigured(env) {
  return Boolean(env.GOOGLE_CLIENT_ID && env.GOOGLE_CLIENT_SECRET);
}

export function youtubeSearchConfigured(env) {
  return Boolean(env.YOUTUBE_DATA_API_KEY?.trim()) || youtubeConfigured(env);
}

function callbackURL(env) {
  return new URL("/v1/youtube/callback", env.PUBLIC_ORIGIN).href;
}
const oauthBase = (env) => (env.GOOGLE_OAUTH_ENDPOINT || defaultOAuthEndpoint).replace(/\/+$/, "");
const apiBase = (env) => (env.YOUTUBE_API_ENDPOINT || defaultApiEndpoint).replace(/\/+$/, "");

function redirect(location) {
  return respond(null, 303, { Location: location });
}

// MARK: Tokens at rest

async function tokenKey(env) {
  const material = await crypto.subtle.importKey("raw", encoder.encode(env.GOOGLE_CLIENT_SECRET.trim()), "HKDF", false, ["deriveKey"]);
  return crypto.subtle.deriveKey(
    { name: "HKDF", hash: "SHA-256", salt: encoder.encode("seaglass-youtube"), info: encoder.encode("google-tokens") },
    material, { name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"],
  );
}

async function seal(env, value) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const sealed = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, await tokenKey(env), encoder.encode(value)));
  const all = new Uint8Array(iv.length + sealed.length);
  all.set(iv);
  all.set(sealed, iv.length);
  return base64url(all);
}

/** Null when it can't be read (the client's secret changed): the account is linked again. */
async function unseal(env, value) {
  try {
    const bytes = fromBase64url(value);
    const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: bytes.slice(0, 12) }, await tokenKey(env), bytes.slice(12));
    return decoder.decode(plain);
  } catch {
    return null;
  }
}

// MARK: Linking, on the account page

/** The page asks to link YouTube: where to send the browser. */
export async function startYouTube(env, accountId) {
  if (!youtubeConfigured(env)) throw new HttpError(503, "youtube_unconfigured");
  const state = base64url(crypto.getRandomValues(new Uint8Array(32)));
  await env.DB.prepare("INSERT INTO youtube_states (state_hash, account_id, expires_at) VALUES (?, ?, ?)")
    .bind(await hash(state), accountId, unix() + stateLifetime).run();
  const url = new URL(authorizeURL);
  url.searchParams.set("response_type", "code");
  url.searchParams.set("client_id", env.GOOGLE_CLIENT_ID.trim());
  url.searchParams.set("redirect_uri", callbackURL(env));
  url.searchParams.set("scope", scope);
  // A refresh token every time: the apps read the playlists long after this sign-in.
  url.searchParams.set("access_type", "offline");
  url.searchParams.set("prompt", "consent");
  url.searchParams.set("state", state);
  return json({ redirect: url.href });
}

/**
 * Google sends the browser back here. Only the browser that started it, signed in to the same
 * account, links it: a link sent to someone else can't tie their YouTube to another account.
 */
export async function finishYouTube(url, env, accountId) {
  const state = url.searchParams.get("state") ?? "";
  const code = url.searchParams.get("code") ?? "";
  if (!/^[A-Za-z0-9_-]{43}$/.test(state)) return redirect("/account?youtube=failed");
  const pending = await env.DB.prepare("DELETE FROM youtube_states WHERE state_hash = ? AND expires_at > ? RETURNING account_id")
    .bind(await hash(state), unix()).first();
  if (!pending || pending.account_id !== accountId || !youtubeConfigured(env)) return redirect("/account?youtube=failed");
  // "Cancel" on Google's page: nothing is linked.
  if (url.searchParams.get("error") === "access_denied") return redirect("/account?youtube=cancelled");
  if (!code || code.length > 1024) return redirect("/account?youtube=failed");
  try {
    const tokens = await requestTokens(env, { code, grant_type: "authorization_code", redirect_uri: callbackURL(env) });
    // Google lets the user untick the permission: without it the token can't read the playlists.
    if (!tokens.scopes.includes(scope)) {
      await revoke(env, tokens.refreshToken ?? tokens.accessToken);
      return redirect("/account?youtube=scope");
    }
    if (!tokens.refreshToken) throw new Error("no refresh token");
    const channel = await readChannel(env, tokens.accessToken);
    const now = unix();
    await env.DB.prepare(`INSERT INTO youtube_links (account_id, channel_id, channel_title, refresh_token, access_token,
        access_expires_at, linked_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(account_id) DO UPDATE SET channel_id = excluded.channel_id, channel_title = excluded.channel_title,
        refresh_token = excluded.refresh_token, access_token = excluded.access_token,
        access_expires_at = excluded.access_expires_at, updated_at = excluded.updated_at`)
      .bind(pending.account_id, channel.id, channel.title, await seal(env, tokens.refreshToken), await seal(env, tokens.accessToken),
        tokens.expiresAt, now, now).run();
    return redirect("/account?youtube=linked");
  } catch {
    return redirect("/account?youtube=failed");
  }
}

async function requestTokens(env, params) {
  let response;
  try {
    response = await fetch(oauthBase(env) + "/token", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
      body: new URLSearchParams({ ...params, client_id: env.GOOGLE_CLIENT_ID.trim(), client_secret: env.GOOGLE_CLIENT_SECRET.trim() }),
    });
  } catch {
    throw new HttpError(502, "youtube_unavailable");
  }
  let body = null;
  try { body = await response.json(); } catch { body = null; }
  if (!response.ok) {
    // Revoked by the user, or past the 7 days Google gives a sign-in while the app is in testing.
    if (body?.error === "invalid_grant") throw new HttpError(409, "youtube_reconnect");
    throw new HttpError(502, "youtube_unavailable");
  }
  const accessToken = typeof body?.access_token === "string" ? body.access_token : "";
  if (!accessToken || accessToken.length > 4096) throw new HttpError(502, "youtube_unavailable");
  const expiresIn = Number.isSafeInteger(body.expires_in) ? Math.min(Math.max(body.expires_in, 60), 86_400) : 3600;
  const refreshToken = typeof body.refresh_token === "string" && body.refresh_token && body.refresh_token.length <= 4096
    ? body.refresh_token : null;
  return { accessToken, refreshToken, expiresAt: unix() + expiresIn, scopes: typeof body.scope === "string" ? body.scope.split(" ") : [] };
}

async function revoke(env, token) {
  if (!token) return;
  try {
    await fetch(oauthBase(env) + "/revoke", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ token }),
    });
  } catch { /* Unlinked here either way; the user can also remove access in their Google account. */ }
}

async function readChannel(env, accessToken) {
  const body = await get(env, accessToken, "/channels", { part: "snippet", mine: "true" }).catch(() => null);
  const channel = Array.isArray(body?.items) ? body.items[0] : null;
  const id = typeof channel?.id === "string" && playlistIdPattern.test(channel.id) ? channel.id : null;
  return { id, title: text(channel?.snippet?.title, 120) };
}

export async function disconnectYouTube(env, accountId) {
  const row = await env.DB.prepare("DELETE FROM youtube_links WHERE account_id = ? RETURNING refresh_token").bind(accountId).first();
  if (row?.refresh_token) await revoke(env, await unseal(env, row.refresh_token));
  return respond(null, 204);
}

/** Before an account is deleted: Google forgets Seaglass's access too. */
export async function revokeYouTube(env, accountId) {
  if (!youtubeConfigured(env)) return;
  const row = await env.DB.prepare("SELECT refresh_token FROM youtube_links WHERE account_id = ?").bind(accountId).first();
  if (row?.refresh_token) await revoke(env, await unseal(env, row.refresh_token));
}

/** What the page and the apps show. */
export async function youtubeLink(env, accountId) {
  const row = await env.DB.prepare("SELECT channel_title, refresh_token IS NOT NULL AS active, linked_at FROM youtube_links WHERE account_id = ?")
    .bind(accountId).first();
  return {
    available: youtubeConfigured(env),
    linked: Boolean(row),
    // Google refused the sign-in since: it has to be linked again.
    expired: Boolean(row) && !row.active,
    channel: row?.channel_title ?? null,
    linkedAt: row?.linked_at ?? null,
  };
}

// MARK: Reading, for the apps

async function expire(env, accountId) {
  await env.DB.prepare("UPDATE youtube_links SET refresh_token = NULL, access_token = NULL, access_expires_at = 0, updated_at = ? WHERE account_id = ?")
    .bind(unix(), accountId).run();
}

/** A valid access token for the account: the stored one, or a new one from the refresh token. */
async function accessToken(env, accountId, { fresh = false } = {}) {
  if (!youtubeConfigured(env)) throw new HttpError(503, "youtube_unconfigured");
  const row = await env.DB.prepare("SELECT refresh_token, access_token, access_expires_at FROM youtube_links WHERE account_id = ?")
    .bind(accountId).first();
  if (!row) throw new HttpError(409, "youtube_not_linked");
  if (!row.refresh_token) throw new HttpError(409, "youtube_reconnect");
  if (!fresh && row.access_token && row.access_expires_at > unix() + 60) {
    const stored = await unseal(env, row.access_token);
    if (stored) return stored;
  }
  const refreshToken = await unseal(env, row.refresh_token);
  if (!refreshToken) {
    await expire(env, accountId);
    throw new HttpError(409, "youtube_reconnect");
  }
  let tokens;
  try {
    tokens = await requestTokens(env, { grant_type: "refresh_token", refresh_token: refreshToken });
  } catch (error) {
    if (error?.code === "youtube_reconnect") await expire(env, accountId);
    throw error;
  }
  await env.DB.prepare("UPDATE youtube_links SET access_token = ?, access_expires_at = ?, updated_at = ? WHERE account_id = ?")
    .bind(await seal(env, tokens.accessToken), tokens.expiresAt, unix(), accountId).run();
  return tokens.accessToken;
}

async function get(env, token, path, params, apiKey = null) {
  const url = new URL(apiBase(env) + path);
  for (const [name, value] of Object.entries(params)) if (value !== undefined) url.searchParams.set(name, value);
  let response;
  try {
    const credentials = apiKey ? { "X-Goog-Api-Key": apiKey } : { Authorization: `Bearer ${token}` };
    response = await fetch(url, { headers: { ...credentials, Accept: "application/json" } });
  } catch {
    throw new HttpError(502, "youtube_unavailable");
  }
  let body = null;
  try { body = await response.json(); } catch { body = null; }
  if (response.ok && body && typeof body === "object" && !Array.isArray(body)) return body;
  const reasons = Array.isArray(body?.error?.errors) ? body.error.errors.map((error) => String(error?.reason ?? "")) : [];
  if (response.status === 401 && !apiKey) throw new HttpError(401, "youtube_token");
  if (response.status === 429 || (response.status === 403 && reasons.some((reason) => /quota|(?:daily|rate)limit/i.test(reason)))) {
    throw new HttpError(503, "youtube_quota");
  }
  if (path !== "/search" && (response.status === 404 || reasons.includes("playlistItemsNotAccessible"))) throw new HttpError(404, "playlist_not_found");
  throw new HttpError(502, "youtube_unavailable");
}

/** A Data API request for the account, asking Google for a new access token once if it's refused. */
async function client(env, accountId) {
  let token = await accessToken(env, accountId);
  return async (path, params) => {
    try {
      return await get(env, token, path, params);
    } catch (error) {
      if (error?.code !== "youtube_token") throw error;
      token = await accessToken(env, accountId, { fresh: true });
      try {
        return await get(env, token, path, params);
      } catch (again) {
        if (again?.code === "youtube_token") throw new HttpError(409, "youtube_reconnect");
        throw again;
      }
    }
  };
}

/** A page of public, embeddable music videos. The Data API returns catalogue details only. */
export async function youtubeSearch(url, env, accountId) {
  const query = url.searchParams.get("q")?.trim().replace(/\s+/gu, " ") ?? "";
  const length = Array.from(query).length;
  if (length < 2 || length > 160 || /[\u0000-\u001f\u007f]/u.test(query)) throw new HttpError(400, "invalid_query");
  const pageToken = url.searchParams.get("page") || undefined;
  if (pageToken && !pageTokenPattern.test(pageToken)) throw new HttpError(400, "invalid_page");
  const key = env.YOUTUBE_DATA_API_KEY?.trim();
  const request = key ? (path, params) => get(env, null, path, params, key) : await client(env, accountId);
  const body = await request("/search", {
    part: "snippet", type: "video", videoCategoryId: "10", videoEmbeddable: "true",
    maxResults: "20", q: query, pageToken,
  });
  const tracks = [];
  const seen = new Set();
  for (const item of Array.isArray(body.items) ? body.items : []) {
    const videoId = item?.id?.videoId;
    const snippet = item?.snippet;
    if (typeof videoId !== "string" || !videoIdPattern.test(videoId) || seen.has(videoId) ||
        ["live", "upcoming"].includes(snippet?.liveBroadcastContent)) continue;
    const title = searchText(snippet?.title, 200);
    const owner = searchText(snippet?.channelTitle, 120);
    if (!title || !owner) continue;
    seen.add(videoId);
    tracks.push({ videoId, ...songName(title, owner), thumbnail: thumbnail(snippet.thumbnails) });
  }
  const next = typeof body.nextPageToken === "string" && pageTokenPattern.test(body.nextPageToken) ? body.nextPageToken : null;
  return json({ tracks, next });
}

/** The account's own playlists, newest first as YouTube lists them; "LL" is its liked videos. */
export async function youtubePlaylists(env, accountId) {
  const request = await client(env, accountId);
  const playlists = [];
  let pageToken;
  for (let page = 0; page < playlistPages; page += 1) {
    let body;
    try {
      body = await request("/playlists", { part: "snippet,contentDetails,status", mine: "true", maxResults: "50", pageToken });
    } catch (error) {
      // An account without a channel has no playlists of its own.
      if (error?.code === "playlist_not_found") break;
      throw error;
    }
    for (const item of Array.isArray(body.items) ? body.items : []) {
      const found = playlist(item);
      if (found && !playlists.some((other) => other.id === found.id)) playlists.push(found);
    }
    pageToken = typeof body.nextPageToken === "string" && pageTokenPattern.test(body.nextPageToken) ? body.nextPageToken : undefined;
    if (!pageToken) break;
  }
  const link = await youtubeLink(env, accountId);
  return json({ channel: link.channel, liked: "LL", playlists });
}

/** The songs of one of them, 200 at a time: `next` is the `page` to ask for the rest. */
export async function youtubePlaylistItems(url, env, accountId, playlistId) {
  if (!playlistIdPattern.test(playlistId)) throw new HttpError(400, "invalid_playlist");
  let pageToken = url.searchParams.get("page") || undefined;
  if (pageToken && !pageTokenPattern.test(pageToken)) throw new HttpError(400, "invalid_page");
  const request = await client(env, accountId);
  const tracks = [];
  for (let page = 0; page < itemPagesPerCall; page += 1) {
    const body = await request("/playlistItems", { part: "snippet,contentDetails,status", playlistId, maxResults: "50", pageToken });
    for (const item of Array.isArray(body.items) ? body.items : []) {
      const found = track(item);
      if (found) tracks.push(found);
    }
    pageToken = typeof body.nextPageToken === "string" && pageTokenPattern.test(body.nextPageToken) ? body.nextPageToken : undefined;
    if (!pageToken) break;
  }
  return json({ id: playlistId, tracks, next: pageToken ?? null });
}

// MARK: YouTube's answers, read defensively

const searchEntities = { amp: "&", apos: "'", gt: ">", lt: "<", quot: '"' };

/** Search snippets can contain HTML-escaped punctuation even in a JSON response. */
function searchText(value, max) {
  if (typeof value !== "string") return null;
  const decoded = value.replace(/&(amp|apos|gt|lt|quot|#\d{1,7}|#x[0-9a-f]{1,6});/gi, (original, entity) => {
    if (!entity.startsWith("#")) return searchEntities[entity.toLowerCase()];
    const code = Number(entity.replace(/^#x/i, "0x").replace(/^#/, ""));
    return code <= 0x10ffff && !(code >= 0xd800 && code <= 0xdfff) ? String.fromCodePoint(code) : original;
  });
  return text(decoded, max);
}

/** A string from the response: trimmed, without control characters, at most `max` characters. */
function text(value, max) {
  if (typeof value !== "string") return null;
  const clean = value.replace(/[\u0000-\u001f\u007f]/g, " ").replace(/\s+/g, " ").trim();
  return clean ? Array.from(clean).slice(0, max).join("") : null;
}

function thumbnail(thumbnails) {
  for (const size of ["medium", "high", "standard", "default", "maxres"]) {
    const value = thumbnails?.[size]?.url;
    if (typeof value !== "string" || value.length > 512) continue;
    try {
      const url = new URL(value);
      if (url.protocol === "https:" && /(^|\.)(ytimg\.com|ggpht\.com|googleusercontent\.com)$/.test(url.hostname)) return url.href;
    } catch { /* the next size */ }
  }
  return null;
}

function playlist(item) {
  const id = item?.id;
  if (typeof id !== "string" || !playlistIdPattern.test(id)) return null;
  const title = text(item.snippet?.title, 150);
  if (!title) return null;
  const count = item.contentDetails?.itemCount;
  const privacy = item.status?.privacyStatus;
  return {
    id,
    title,
    count: Number.isSafeInteger(count) && count >= 0 ? count : null,
    privacy: ["public", "unlisted", "private"].includes(privacy) ? privacy : null,
    thumbnail: thumbnail(item.snippet?.thumbnails),
  };
}

function track(item) {
  const videoId = item?.contentDetails?.videoId ?? item?.snippet?.resourceId?.videoId;
  if (typeof videoId !== "string" || !videoIdPattern.test(videoId)) return null;
  const snippet = item.snippet ?? {};
  // A deleted or private video keeps its place with a stand-in title and no channel: it can't play.
  const owner = text(snippet.videoOwnerChannelTitle, 120);
  if (!owner || ["private", "privacyStatusUnspecified"].includes(item.status?.privacyStatus)) return null;
  const title = text(snippet.title, 200);
  if (!title) return null;
  return { videoId, ...songName(title, owner), thumbnail: thumbnail(snippet.thumbnails) };
}

const loose = (value) => value.normalize("NFKD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
// "(Official Video)", "[Official Music Video]", "(Lyrics)", "(Official Audio)", "(Visualizer)", "(Official HD Video)"…
const videoLabel = /\s*[([]\s*(?:official\s+)?(?:hd\s+|4k\s+)?(?:music\s+|lyric\s+)?(?:video|audio|visuali[sz]er|lyrics?)(?:\s+video)?\s*[)\]]/gi;

/**
 * The song and the artist. A song of YouTube Music comes from the artist's "Topic" channel with its own
 * title; a video is often "Artist - Song (Official Video)" on the artist's channel ("ArtistVEVO"): the
 * artist is taken from the title only when it is the channel's, so nothing is split on a guess.
 */
export function songName(title, owner) {
  if (owner.endsWith(" - Topic")) return { title, artist: owner.slice(0, -8).trim() || owner };
  const vevo = /VEVO$/.test(owner);
  // "TaylorSwiftVEVO" → "Taylor Swift".
  const channel = vevo ? owner.slice(0, -4).replace(/(\p{Ll})(\p{Lu})/gu, "$1 $2").trim() || owner : owner;
  const name = title.replace(videoLabel, "").trim() || title;
  const dash = /^(.{1,100}?)\s+[-–—]\s+(.+)$/u.exec(name);
  if (dash && loose(dash[1]) && loose(dash[1]) === loose(channel)) return { title: dash[2].trim(), artist: dash[1].trim() };
  return { title: name, artist: channel };
}
