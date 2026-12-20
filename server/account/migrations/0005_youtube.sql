-- A YouTube (Google) account linked from the account page, read-only, so the apps can list its
-- playlists and import them. Google's tokens are kept encrypted (AES-GCM, with a key derived from
-- the OAuth client's secret, without which a refresh token can't be used anyway).

CREATE TABLE youtube_links (
  account_id TEXT PRIMARY KEY NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  channel_id TEXT,
  channel_title TEXT,
  -- NULL once Google refuses it (revoked, or expired): the page then asks to link again.
  refresh_token TEXT,
  access_token TEXT,
  access_expires_at INTEGER NOT NULL DEFAULT 0,
  linked_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

-- One Google sign-in started from the account page, for ten minutes.
CREATE TABLE youtube_states (
  state_hash TEXT PRIMARY KEY NOT NULL,
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  expires_at INTEGER NOT NULL
);
CREATE INDEX youtube_states_expiry ON youtube_states(expires_at);
