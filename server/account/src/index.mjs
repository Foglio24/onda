import {
  authenticate, changePassword, clearSessionCookie, createWebLink, emailReady, exchangeLogin, loginAccount, openWebLink, registerAccount,
  requestPasswordReset, requestVerification, resetPassword, startLogin, verifyEmail,
} from "./auth.mjs";
import { noteActivity, oldActivity, ownActivity } from "./activity.mjs";
import { dashboard, dashboardUser, isDeveloper, unlockDashboard } from "./developer.mjs";
import { HttpError, json, readJson, respond, unix } from "./http.mjs";
import { artistEvents } from "./events.mjs";
import { disconnectPatreon, finishPatreon, patreonConfigured, patreonWebhook, premiumOnSale, startPatreon, startTrial, trialOffer, membership } from "./patreon.mjs";
import { codePattern, joinRoom, lookAtRoom, openRoom } from "./rooms.mjs";
import { pullSpotifyLinks, writeSpotifyLinks } from "./spotify.mjs";
import { pullLibrary, pullSync, writeSync } from "./sync.mjs";
import { translateLyrics } from "./translate.mjs";
import {
  disconnectYouTube, finishYouTube, revokeYouTube, startYouTube, youtubeConfigured, youtubeLink, youtubePlaylistItems, youtubePlaylists,
} from "./youtube.mjs";

// Seaglass's account service: sign-in for the app and the account page, the library and
// preferences the app syncs, and Seaglass Premium (a Patreon membership, or its free trial). Everything about the
// account is managed on the page (as on Spotify): the app only signs in, shows it and signs out.
// It also looks up artists' concerts for the classic player (events.mjs), signed in or not, and
// translates lyrics for the Windows app (translate.mjs), for Premium members. A YouTube account linked
// on the page lets the apps import its playlists (youtube.mjs). The developer's own account also has a
// dashboard of who uses the apps (developer.mjs), from what activity.mjs notes. "Ascolta insieme" has its
// rooms here too (rooms.mjs): no account needed, and nothing kept once a room closes.

export { Room } from "./rooms.mjs";

const recordPath = /^\/v1\/sync\/(profile|playlist|history|favorites|preferences|library)\/([a-z0-9-]+)$/;
const youtubePlaylistPath = /^\/v1\/youtube\/playlists\/([A-Za-z0-9_-]{2,64})$/;
const roomPath = /^\/v1\/rooms\/([^/]+)(\/socket)?$/;
const developerUserPath = /^\/v1\/developer\/users\/([0-9a-f-]{36})$/;
const authenticated = new Set([
  "GET /v1/account/activity", "POST /v1/developer/unlock", "GET /v1/developer/dashboard",
  "GET /v1/account", "DELETE /v1/account", "POST /v1/account/password", "DELETE /v1/session", "DELETE /v1/sessions",
  "POST /v1/auth/web-link",
  "GET /v1/sync", "GET /v1/sync/library", "GET /v1/sync/spotify", "PUT /v1/sync/spotify", "GET /v1/premium", "POST /v1/premium/trial", "POST /v1/patreon/connect", "POST /v1/patreon/disconnect",
  "POST /v1/translate",
  "GET /v1/youtube", "POST /v1/youtube/connect", "POST /v1/youtube/disconnect", "GET /v1/youtube/playlists",
]);
const deletionPhrase = "ELIMINA IL MIO ACCOUNT";

// The page is the only HTML served: it loads nothing from elsewhere and can't be framed.
const pageHeaders = {
  "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; " +
    "connect-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'",
  "Strict-Transport-Security": "max-age=31536000",
  "X-Frame-Options": "DENY",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
};

/** Where users write for help (the page and the app show it). */
function supportEmail(env) {
  const value = (env.SUPPORT_EMAIL ?? "").trim();
  return /^[^\s@<>"]+@[^\s@<>"]+\.[^\s@<>"]+$/.test(value) ? value : null;
}

async function asset(env, request, path) {
  const response = await env.ASSETS.fetch(new URL(path, request.url));
  if (response.status === 404) return json({ error: "not_found" }, 404);
  const headers = new Headers(response.headers);
  for (const [name, value] of Object.entries(pageHeaders)) headers.set(name, value);
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Referrer-Policy", "no-referrer");
  // The page changes with each deploy and holds no data: revalidated, never kept stale.
  headers.set("Cache-Control", "no-cache");
  return new Response(response.body, { status: response.status, headers });
}

async function accountOverview(env, session) {
  const [{ results }, profile, library, plan, youtube] = await Promise.all([
    env.DB.prepare(`SELECT kind, COUNT(*) AS count FROM sync_records
      WHERE account_id = ? AND payload IS NOT NULL GROUP BY kind`).bind(session.accountId).all(),
    env.DB.prepare("SELECT revision, payload FROM sync_records WHERE account_id = ? AND kind = 'profile' AND record_id = 'profile'")
      .bind(session.accountId).first(),
    env.DB.prepare("SELECT payload, updated_at FROM sync_records WHERE account_id = ? AND kind = 'library' AND record_id = 'library'")
      .bind(session.accountId).first(),
    membership(env, session.accountId),
    youtubeLink(env, session.accountId),
  ]);
  const records = Object.fromEntries(results.map((row) => [row.kind, row.count]));
  if (library?.payload) {
    const snapshot = JSON.parse(library.payload);
    records.playlist = Math.max(records.playlist ?? 0, snapshot.playlists?.length ?? 0);
    records.favorites = Math.max(records.favorites ?? 0, snapshot.liked?.length ?? 0);
    records.history = Math.max(records.history ?? 0, snapshot.history?.length ?? 0);
  }
  return json({
    id: session.accountId,
    email: session.email,
    emailVerified: session.emailVerified,
    createdAt: session.createdAt,
    records,
    syncedAt: library?.updated_at ?? null,
    profile: profile?.payload ? JSON.parse(profile.payload) : null,
    profileRevision: profile?.revision ?? 0,
    membership: plan,
    youtube,
    // Only the developer's account is told about the dashboard.
    ...(session.developer ? { developer: true } : {}),
  });
}

/** Each YouTube request uses the project's daily quota with Google: a few a second per account at most. */
async function youtubeLimited(env, accountId) {
  if (env.YOUTUBE_RATE_LIMITER && !(await env.YOUTUBE_RATE_LIMITER.limit({ key: accountId })).success) {
    throw new HttpError(429, "youtube_rate_limited");
  }
}

async function route(request, env, context) {
  const url = new URL(request.url);
  const path = request.method + " " + url.pathname;
  if (path === "GET /health") return json({ status: "ok" });
  if (path === "GET /v1/status") {
    // premiumEnabled: the app locks the Premium features only when Premium can be bought.
    return json({ accountLoginEnabled: true, emailEnabled: emailReady(env), patreonEnabled: patreonConfigured(env),
      premiumEnabled: premiumOnSale(env), trialDays: trialOffer(env), youtubeEnabled: youtubeConfigured(env),
      supportEmail: supportEmail(env) });
  }
  if (!url.pathname.startsWith("/v1/")) {
    if (!env.ASSETS || !["GET", "HEAD"].includes(request.method)) throw new HttpError(404, "not_found");
    if (url.pathname === "/" || url.pathname === "/account") return asset(env, request, "/account.html");
    if (url.pathname === "/privacy") return asset(env, request, "/privacy.html");
    if (url.pathname === "/developer") {
      const session = await authenticate(request, env.DB).catch(() => null);
      if (!session) return respond(null, 303, { Location: "/account?view=developer" });
      if (!isDeveloper(request, session)) throw new HttpError(404, "not_found");
      return asset(env, request, "/developer.html");
    }
    // The link of an "Ascolta insieme" room: the page finds the code in its own address.
    if (url.pathname.startsWith("/r/") && codePattern.test(url.pathname.slice(3))) return asset(env, request, "/room.html");
    if (/^\/[a-z0-9-]+\.(css|js|svg|png)$/.test(url.pathname)) return asset(env, request, url.pathname);
    throw new HttpError(404, "not_found");
  }
  switch (path) {
    case "GET /v1/auth/start": return startLogin(request, url, env);
    case "GET /v1/auth/verify": return verifyEmail(request, url, env);
    case "POST /v1/auth/register": return registerAccount(request, env);
    case "POST /v1/auth/login": return loginAccount(request, env);
    case "POST /v1/auth/reset/request": return requestPasswordReset(request, env);
    case "POST /v1/auth/reset": return resetPassword(request, env);
    case "POST /v1/auth/verify/resend": return requestVerification(request, env);
    case "POST /v1/auth/exchange": return exchangeLogin(request, env);
    case "GET /v1/auth/web": return openWebLink(url, env);
    case "GET /v1/patreon/callback": {
      const session = await authenticate(request, env.DB).catch(() => null);
      return finishPatreon(url, env, session?.accountId ?? null);
    }
    case "POST /v1/patreon/webhook": return patreonWebhook(request, env);
    case "GET /v1/youtube/callback": {
      const session = await authenticate(request, env.DB).catch(() => null);
      return finishYouTube(url, env, session?.accountId ?? null);
    }
    case "GET /v1/events": return artistEvents(request, url, env, context);
    case "POST /v1/rooms": return openRoom(request, env);
  }
  const roomMatch = request.method === "GET" ? roomPath.exec(url.pathname) : null;
  if (roomMatch) {
    if (!codePattern.test(roomMatch[1])) throw new HttpError(404, "room_not_found");
    return roomMatch[2] ? joinRoom(request, env, roomMatch[1]) : lookAtRoom(request, env, roomMatch[1]);
  }
  const syncMatch = request.method === "PUT" ? recordPath.exec(url.pathname) : null;
  const playlistMatch = request.method === "GET" ? youtubePlaylistPath.exec(url.pathname) : null;
  const userMatch = request.method === "GET" ? developerUserPath.exec(url.pathname) : null;
  if (!syncMatch && !playlistMatch && !userMatch && !authenticated.has(path)) throw new HttpError(404, "not_found");
  const session = await authenticate(request, env.DB);
  if (userMatch) return dashboardUser(request, env, session, userMatch[1]);
  noteActivity(request, env, context, session.accountId);
  if (syncMatch) return writeSync(request, env.DB, session.accountId, syncMatch[1], syncMatch[2]);
  if (playlistMatch) {
    await youtubeLimited(env, session.accountId);
    return youtubePlaylistItems(url, env, session.accountId, playlistMatch[1]);
  }
  switch (path) {
    case "GET /v1/sync/library": return pullLibrary(env.DB, session.accountId);
    case "GET /v1/sync": return pullSync(url, env.DB, session.accountId);
    case "GET /v1/sync/spotify": return pullSpotifyLinks(env.DB, session.accountId);
    case "PUT /v1/sync/spotify": return writeSpotifyLinks(request, env.DB, session.accountId);
    case "GET /v1/account": return accountOverview(env, session);
    case "GET /v1/account/activity": return ownActivity(env, session.accountId);
    case "POST /v1/developer/unlock": return unlockDashboard(request, env, session);
    case "GET /v1/developer/dashboard": return dashboard(request, env, session);
    case "GET /v1/premium": return json(await membership(env, session.accountId));
    case "POST /v1/premium/trial": return startTrial(env, session.accountId);
    case "POST /v1/account/password": return changePassword(request, env, session);
    case "POST /v1/auth/web-link": return createWebLink(request, env, session);
    case "POST /v1/patreon/connect": return startPatreon(env, session.accountId);
    case "POST /v1/patreon/disconnect": return disconnectPatreon(env, session.accountId);
    case "POST /v1/translate": return translateLyrics(request, env, session);
    case "GET /v1/youtube": return json(await youtubeLink(env, session.accountId));
    case "POST /v1/youtube/connect": return startYouTube(env, session.accountId);
    case "POST /v1/youtube/disconnect": return disconnectYouTube(env, session.accountId);
    case "GET /v1/youtube/playlists":
      await youtubeLimited(env, session.accountId);
      return youtubePlaylists(env, session.accountId);
    case "DELETE /v1/account": {
      const body = await readJson(request);
      if (body.confirm !== deletionPhrase) throw new HttpError(400, "confirmation_required");
      await revokeYouTube(env, session.accountId);
      // Everything else goes with the account (ON DELETE CASCADE): sessions, synced data, Patreon and YouTube links.
      const deleted = await env.DB.prepare("DELETE FROM accounts WHERE id = ? RETURNING id").bind(session.accountId).first();
      if (!deleted) throw new HttpError(404, "account_not_found");
      const response = respond(null, 204);
      response.headers.append("Set-Cookie", clearSessionCookie());
      return response;
    }
    case "DELETE /v1/sessions": {
      // Sign out everywhere: the app on every device and every browser, this one included.
      await env.DB.prepare("DELETE FROM sessions WHERE account_id = ?").bind(session.accountId).run();
      const response = respond(null, 204);
      if (!request.headers.has("Authorization")) response.headers.append("Set-Cookie", clearSessionCookie());
      return response;
    }
  }
  // DELETE /v1/session: this device only.
  await env.DB.prepare("DELETE FROM sessions WHERE token_hash = ?").bind(session.tokenHash).run();
  const response = respond(null, 204);
  if (!request.headers.has("Authorization")) response.headers.append("Set-Cookie", clearSessionCookie());
  return response;
}

export default {
  async fetch(request, env, context) {
    try {
      return await route(request, env, context);
    } catch (error) {
      if (error instanceof HttpError) return json({ error: error.code }, error.status);
      console.error(error);
      return json({ error: "internal_error" }, 500);
    }
  },

  async scheduled(_event, env) {
    const now = unix();
    await env.DB.batch([
      env.DB.prepare("DELETE FROM login_attempts WHERE expires_at <= ?").bind(now),
      env.DB.prepare("DELETE FROM login_codes WHERE expires_at <= ?").bind(now),
      env.DB.prepare("DELETE FROM sessions WHERE expires_at <= ?").bind(now),
      env.DB.prepare("DELETE FROM email_tokens WHERE expires_at <= ?").bind(now),
      env.DB.prepare("DELETE FROM patreon_states WHERE expires_at <= ?").bind(now),
      env.DB.prepare("DELETE FROM youtube_states WHERE expires_at <= ?").bind(now),
      ...oldActivity(env, now),
    ]);
  },
};
