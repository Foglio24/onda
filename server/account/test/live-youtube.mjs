import assert from "node:assert/strict";
import { createHash, randomBytes, randomUUID } from "node:crypto";
import { startService, text } from "./local.mjs";

const key = process.env.YOUTUBE_DATA_API_KEY?.trim();
if (!key) {
  const oauthConfigured = process.env.YOUTUBE_OAUTH_CONFIGURED === "true";
  throw new Error(oauthConfigured
    ? "YOUTUBE_DATA_API_KEY is missing. Google OAuth client credentials still require a linked YouTube account."
    : "YOUTUBE_DATA_API_KEY is missing and a Google OAuth client is not configured.");
}

// Use a disposable account and a local Worker with its normal Google API endpoint.
// Check returned metadata without loading artwork, video pages, embeds or media.
const service = await startService({ YOUTUBE_DATA_API_KEY: text(key) });
try {
  const accountId = randomUUID();
  const bearer = randomBytes(32).toString("base64url");
  const tokenHash = createHash("sha256").update(bearer).digest("base64url");
  const now = Math.floor(Date.now() / 1000);
  service.sql(`
    INSERT INTO accounts (id, oidc_issuer, oidc_subject, created_at, email, email_verified_at)
    VALUES ('${accountId}', 'test', 'live-catalogue', ${now}, 'live-catalogue@example.test', ${now});
    INSERT INTO sessions (token_hash, account_id, expires_at)
    VALUES ('${tokenHash}', '${accountId}', ${now + 600});
  `);

  const config = await service.call("GET", "/v1/status");
  assert.equal(config.data?.youtubeSearchEnabled, true, "the local Worker enables YouTube search");
  const query = "/v1/youtube/search?" + new URLSearchParams({ q: "Bach Brandenburg Concerto" });
  assert.equal((await service.call("GET", query)).status, 401, "anonymous requests cannot spend catalogue quota");
  const result = await service.call("GET", query, { bearer });
  const code = result.data?.error;
  const detail = typeof code === "string" && /^youtube_[a-z_]+$/.test(code) ? ` (${code})` : "";
  assert.equal(result.status, 200, `live search returned HTTP ${result.status}${detail}`);
  assert.equal(result.headers.get("Cache-Control"), "no-store");
  assert.ok(Array.isArray(result.data?.tracks) && result.data.tracks.length > 0 && result.data.tracks.length <= 20,
    "the official catalogue returns a non-empty bounded page");
  for (const track of result.data.tracks) {
    assert.deepEqual(Object.keys(track).sort(), ["artist", "thumbnail", "title", "videoId"]);
    assert.match(track.videoId, /^[A-Za-z0-9_-]{11}$/);
    assert.ok(typeof track.title === "string" && track.title.trim());
    assert.ok(typeof track.artist === "string" && track.artist.trim());
  }
  console.log(`Live YouTube Data API search passed (${result.data.tracks.length} metadata results).`);
} finally {
  await service.stop();
}
