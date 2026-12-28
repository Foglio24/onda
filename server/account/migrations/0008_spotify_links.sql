-- Which playlists follow one on Spotify, and what Spotify had in them at the last sync: they come back when Seaglass
-- is installed again. In a row of their own, not in the library's record: an app that doesn't know them, which rewrites
-- the library as a whole, would drop them.
CREATE TABLE spotify_links (
  account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
  revision INTEGER NOT NULL CHECK (revision > 0),
  operation_id TEXT NOT NULL,
  payload TEXT NOT NULL CHECK (json_valid(payload)),
  updated_at INTEGER NOT NULL
);
