-- Shared playlists are independent of every account's personal library.
CREATE TABLE shared_playlists (
  id TEXT PRIMARY KEY NOT NULL,
  owner_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  entries TEXT NOT NULL,
  track_count INTEGER NOT NULL,
  revision INTEGER NOT NULL DEFAULT 1,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX shared_playlists_owner ON shared_playlists(owner_id, updated_at DESC);

CREATE TABLE shared_playlist_members (
  playlist_id TEXT NOT NULL REFERENCES shared_playlists(id) ON DELETE CASCADE,
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  role TEXT NOT NULL CHECK (role IN ('viewer', 'editor')),
  joined_at INTEGER NOT NULL,
  PRIMARY KEY (playlist_id, account_id)
);
CREATE INDEX shared_playlist_members_account ON shared_playlist_members(account_id, playlist_id);

CREATE TABLE shared_playlist_links (
  id TEXT PRIMARY KEY NOT NULL,
  playlist_id TEXT NOT NULL REFERENCES shared_playlists(id) ON DELETE CASCADE,
  scope TEXT NOT NULL CHECK (scope IN ('read', 'viewer', 'editor')),
  token_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  redeemed_by TEXT REFERENCES accounts(id) ON DELETE SET NULL,
  redemption_id TEXT
);
CREATE INDEX shared_playlist_links_playlist ON shared_playlist_links(playlist_id, created_at DESC);

-- Keeping creation ids after deletion prevents a delayed retry from recreating a playlist.
CREATE TABLE shared_playlist_creations (
  owner_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  operation_id TEXT NOT NULL,
  playlist_id TEXT NOT NULL,
  fingerprint TEXT NOT NULL,
  PRIMARY KEY (owner_id, operation_id)
);

CREATE TABLE shared_playlist_updates (
  playlist_id TEXT NOT NULL REFERENCES shared_playlists(id) ON DELETE CASCADE,
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  operation_id TEXT NOT NULL,
  fingerprint TEXT NOT NULL,
  claim_id TEXT NOT NULL,
  PRIMARY KEY (playlist_id, account_id, operation_id)
);
