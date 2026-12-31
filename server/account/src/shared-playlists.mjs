import { HttpError, json, readJson, respond, unix } from "./http.mjs";

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const videoId = /^[A-Za-z0-9_-]{11}$/;
const tokenPattern = /^[A-Za-z0-9_-]{43}$/;
const artworkHost = /(?:^|\.)(ytimg\.com|ggpht\.com|googleusercontent\.com)$/;
const maxTracks = 1000;
const maxPlaylistBytes = 1_500_000;
const encoder = new TextEncoder();

function base64url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

async function hash(value) {
  return base64url(new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(value))));
}

function notFound() {
  return new HttpError(404, "shared_playlist_not_found");
}

function requireId(value) {
  if (typeof value !== "string" || !uuid.test(value)) throw notFound();
}

function operationId(value) {
  if (typeof value !== "string" || !uuid.test(value)) throw new HttpError(400, "invalid_operation_id");
  return value;
}

function title(value, max) {
  if (typeof value !== "string" || !value.trim() || value.length > max) {
    throw new HttpError(400, "invalid_title");
  }
  return value.trim();
}

function text(value, max) {
  if (value == null) return null;
  if (typeof value !== "string" || value.length > max) throw new HttpError(400, "invalid_track");
  return value.trim() || null;
}

function artwork(value) {
  const input = text(value, 2048);
  if (!input) return null;
  try {
    const url = new URL(input);
    if (url.protocol === "https:" && !url.username && !url.password && !url.port &&
        artworkHost.test(url.hostname)) return url.href;
  } catch {
    // Unrecognized images fall back to the video's regular cover in the player.
  }
  return null;
}

function track(value) {
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      typeof value.videoId !== "string" || !videoId.test(value.videoId) ||
      (value.duration != null && (!Number.isFinite(value.duration) || value.duration < 0 || value.duration > 86_400))) {
    throw new HttpError(400, "invalid_track");
  }
  let artist = text(value.artist, 500);
  if (!artist && Array.isArray(value.artists) && value.artists.length <= 20) {
    artist = text(value.artists.map((name) => text(name, 255)).filter(Boolean).join(", "), 500);
  }
  return {
    id: text(value.id, 255) ?? value.videoId,
    videoId: value.videoId,
    title: title(value.title, 500),
    artist: artist ?? "",
    primaryArtist: text(value.primaryArtist, 255) ?? artist?.slice(0, 255) ?? "",
    album: text(value.album, 500),
    duration: value.duration ?? null,
    artworkURL: artwork(value.artworkURL),
  };
}

function trackArray(value) {
  if (!Array.isArray(value) || value.length > maxTracks) throw new HttpError(400, "invalid_entries");
  return value;
}

function entries(value) {
  const seen = new Set();
  return trackArray(value).map((entry) => {
    if (!entry || typeof entry.id !== "string" || !uuid.test(entry.id) || seen.has(entry.id)) {
      throw new HttpError(400, "invalid_entry_id");
    }
    seen.add(entry.id);
    return { id: entry.id, track: track(entry.track) };
  });
}

function encodeEntries(value) {
  const encoded = JSON.stringify(value);
  if (encoder.encode(encoded).byteLength > maxPlaylistBytes) throw new HttpError(413, "playlist_too_large");
  return encoded;
}

function privateRow(db, accountId, id) {
  return db.prepare(`
    SELECT p.*, CASE WHEN p.owner_id = ?1 THEN 'owner' ELSE m.role END AS role
      FROM shared_playlists p
      LEFT JOIN shared_playlist_members m ON m.playlist_id = p.id AND m.account_id = ?1
     WHERE p.id = ?2 AND (p.owner_id = ?1 OR m.account_id IS NOT NULL)
  `).bind(accountId, id);
}

function playlistSummary(row) {
  return {
    id: row.id,
    title: row.title,
    role: row.role,
    revision: row.revision,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    trackCount: row.track_count,
  };
}

function playlist(row) {
  return { ...playlistSummary(row), entries: JSON.parse(row.entries) };
}

async function requireRole(db, accountId, id, ...roles) {
  requireId(id);
  const row = await privateRow(db, accountId, id).first();
  if (!row) throw notFound();
  if (roles.length && !roles.includes(row.role)) throw new HttpError(403, "shared_playlist_forbidden");
  return row;
}

export async function listSharedPlaylists(db, accountId) {
  const { results } = await db.prepare(`
    WITH membership AS (
      SELECT id, 'owner' AS role FROM shared_playlists WHERE owner_id = ?1
      UNION ALL
      SELECT playlist_id, role FROM shared_playlist_members WHERE account_id = ?1
    )
    SELECT p.id, p.title, p.revision, p.track_count, p.created_at, p.updated_at, membership.role,
           json_extract(p.entries, '$[0].track.videoId') AS cover_video_id,
           json_extract(p.entries, '$[0].track.artworkURL') AS cover_artwork_url
      FROM membership JOIN shared_playlists p ON p.id = membership.id
     ORDER BY p.updated_at DESC, p.id
  `).bind(accountId).all();
  return json({ playlists: results.map(row => ({
    ...playlistSummary(row),
    coverTrack: row.cover_video_id ? { videoId: row.cover_video_id, artworkURL: row.cover_artwork_url } : null,
  })) });
}

export async function createSharedPlaylist(request, db, accountId) {
  const body = await readJson(request, maxPlaylistBytes);
  const operation = operationId(body.operationId);
  const name = title(body.title, 240);
  const tracks = trackArray(body.tracks ?? []).map(track);
  const fingerprint = await hash(JSON.stringify({ title: name, tracks }));
  const id = crypto.randomUUID();
  const encoded = encodeEntries(tracks.map((value) => ({ id: crypto.randomUUID(), track: value })));
  const now = unix();

  const [reservation, , row] = await db.batch([
    db.prepare(`
      INSERT INTO shared_playlist_creations (owner_id, operation_id, playlist_id, fingerprint)
      VALUES (?, ?, ?, ?) ON CONFLICT (owner_id, operation_id) DO NOTHING
    `).bind(accountId, operation, id, fingerprint),
    db.prepare(`
      INSERT INTO shared_playlists (id, owner_id, title, entries, track_count, created_at, updated_at)
      SELECT playlist_id, owner_id, ?1, ?2, ?3, ?4, ?4 FROM shared_playlist_creations
       WHERE owner_id = ?5 AND operation_id = ?6 AND playlist_id = ?7
    `).bind(name, encoded, tracks.length, now, accountId, operation, id),
    db.prepare(`
      SELECT c.fingerprint, p.*, 'owner' AS role FROM shared_playlist_creations c
      LEFT JOIN shared_playlists p ON p.id = c.playlist_id
      WHERE c.owner_id = ? AND c.operation_id = ?
    `).bind(accountId, operation),
  ]);
  const result = row.results[0];
  if (result.fingerprint !== fingerprint) throw new HttpError(409, "operation_conflict");
  if (!result.id) throw notFound();
  return json({ playlist: playlist(result) }, reservation.meta.changes ? 201 : 200);
}

export async function getSharedPlaylist(db, accountId, id) {
  return json({ playlist: playlist(await requireRole(db, accountId, id)) });
}

export async function updateSharedPlaylist(request, db, accountId, id) {
  await requireRole(db, accountId, id, "owner", "editor");
  const body = await readJson(request, maxPlaylistBytes);
  const operation = operationId(body.operationId);
  const name = title(body.title, 240);
  const revision = body.revision;
  if (!Number.isSafeInteger(revision) || revision < 1) throw new HttpError(400, "invalid_revision");
  const edited = entries(body.entries);
  const encoded = encodeEntries(edited);
  const fingerprint = await hash(JSON.stringify({ revision, title: name, entries: edited }));
  const claim = crypto.randomUUID();

  // Reserve only at the supplied revision and only while this account is an active editor.
  // The write and its claim share one D1 transaction, including conflicts and request retries.
  const [, , saved, current] = await db.batch([
    db.prepare(`
      INSERT INTO shared_playlist_updates (playlist_id, account_id, operation_id, fingerprint, claim_id)
      SELECT p.id, ?1, ?2, ?3, ?4 FROM shared_playlists p
       WHERE p.id = ?5 AND p.revision = ?6 AND (p.owner_id = ?1 OR EXISTS (
         SELECT 1 FROM shared_playlist_members
          WHERE playlist_id = p.id AND account_id = ?1 AND role = 'editor'
       )) ON CONFLICT (playlist_id, account_id, operation_id) DO NOTHING
    `).bind(accountId, operation, fingerprint, claim, id, revision),
    db.prepare(`
      UPDATE shared_playlists SET title = ?1, entries = ?2, track_count = ?3, updated_at = ?4, revision = revision + 1
       WHERE id = ?5 AND EXISTS (
         SELECT 1 FROM shared_playlist_updates
          WHERE playlist_id = ?5 AND account_id = ?6 AND operation_id = ?7 AND claim_id = ?8
       )
    `).bind(name, encoded, edited.length, unix(), id, accountId, operation, claim),
    db.prepare(`
      SELECT fingerprint FROM shared_playlist_updates WHERE playlist_id = ? AND account_id = ? AND operation_id = ?
    `).bind(id, accountId, operation),
    privateRow(db, accountId, id),
  ]);
  const row = current.results[0];
  if (!row) throw notFound();
  if (row.role === "viewer") throw new HttpError(403, "shared_playlist_forbidden");
  const previous = saved.results[0];
  if (!previous) return json({ error: "revision_conflict", current: playlist(row) }, 409);
  if (previous.fingerprint !== fingerprint) throw new HttpError(409, "operation_conflict");
  return json({ playlist: playlist(row) });
}

export async function deleteSharedPlaylist(db, accountId, id) {
  await requireRole(db, accountId, id, "owner");
  await db.prepare("DELETE FROM shared_playlists WHERE id = ? AND owner_id = ?").bind(id, accountId).run();
  return respond(null, 204);
}

function linkInfo(row) {
  return { id: row.id, scope: row.scope, createdAt: row.created_at, redeemed: row.redemption_id !== null };
}

export async function listSharedPlaylistLinks(db, accountId, id) {
  await requireRole(db, accountId, id, "owner");
  const { results } = await db.prepare(`
    SELECT id, scope, created_at, redemption_id
      FROM shared_playlist_links WHERE playlist_id = ? ORDER BY created_at DESC, id
  `).bind(id).all();
  return json({ links: results.map(linkInfo) });
}

export async function createSharedPlaylistLink(request, db, accountId, id) {
  await requireRole(db, accountId, id, "owner");
  const { scope } = await readJson(request);
  if (!["read", "viewer", "editor"].includes(scope)) throw new HttpError(400, "invalid_link_scope");
  const token = base64url(crypto.getRandomValues(new Uint8Array(32)));
  const linkId = crypto.randomUUID();
  const now = unix();
  const result = await db.prepare(`
    INSERT INTO shared_playlist_links (id, playlist_id, scope, token_hash, created_at)
    SELECT ?1, id, ?2, ?3, ?4 FROM shared_playlists WHERE id = ?5 AND owner_id = ?6
  `).bind(linkId, scope, await hash(token), now, id, accountId).run();
  if (!result.meta.changes) throw notFound();
  return json({ link: { id: linkId, scope, createdAt: now, redeemed: false, path: `/${scope === "read" ? "p" : "s"}/${token}` } }, 201);
}

export async function revokeSharedPlaylistLink(db, accountId, id, linkId) {
  requireId(linkId);
  await requireRole(db, accountId, id, "owner");
  await db.prepare("DELETE FROM shared_playlist_links WHERE id = ? AND playlist_id = ?").bind(linkId, id).run();
  return respond(null, 204);
}

export async function publicSharedPlaylist(db, token) {
  if (typeof token !== "string" || !tokenPattern.test(token)) throw notFound();
  const row = await db.prepare(`
    SELECT p.title, p.entries FROM shared_playlist_links l
      JOIN shared_playlists p ON p.id = l.playlist_id
     WHERE l.token_hash = ? AND l.scope = 'read'
  `).bind(await hash(token)).first();
  if (!row) throw notFound();
  return json({ playlist: { title: row.title, entries: JSON.parse(row.entries) } });
}

export async function joinSharedPlaylist(request, db, accountId) {
  const { token } = await readJson(request);
  if (typeof token !== "string" || !tokenPattern.test(token)) throw notFound();
  const tokenHash = await hash(token);
  const claim = crypto.randomUUID();
  const [, , result] = await db.batch([
    db.prepare(`
      UPDATE shared_playlist_links SET redeemed_by = ?1, redemption_id = ?2
       WHERE token_hash = ?3 AND scope <> 'read' AND redemption_id IS NULL
         AND EXISTS (SELECT 1 FROM shared_playlists WHERE id = playlist_id AND owner_id <> ?1)
    `).bind(accountId, claim, tokenHash),
    db.prepare(`
      INSERT INTO shared_playlist_members (playlist_id, account_id, role, joined_at)
      SELECT playlist_id, redeemed_by, scope, ?1 FROM shared_playlist_links
       WHERE token_hash = ?2 AND redemption_id = ?3
      ON CONFLICT (playlist_id, account_id) DO UPDATE SET role = 'editor' WHERE excluded.role = 'editor'
    `).bind(unix(), tokenHash, claim),
    db.prepare(`
      SELECT p.*, CASE WHEN p.owner_id = ?1 THEN 'owner' ELSE m.role END AS role
        FROM shared_playlist_links l JOIN shared_playlists p ON p.id = l.playlist_id
        LEFT JOIN shared_playlist_members m ON m.playlist_id = p.id AND m.account_id = ?1
       WHERE l.token_hash = ?2 AND l.scope <> 'read'
         AND (p.owner_id = ?1 OR (l.redeemed_by = ?1 AND m.account_id IS NOT NULL))
    `).bind(accountId, tokenHash),
  ]);
  const row = result.results[0];
  if (!row) throw notFound();
  return json({ playlist: playlist(row) });
}

export async function listSharedPlaylistMembers(db, accountId, id) {
  await requireRole(db, accountId, id, "owner");
  const { results } = await db.prepare(`
    SELECT account_id AS id, role, joined_at AS joinedAt
      FROM shared_playlist_members WHERE playlist_id = ? ORDER BY joined_at, account_id
  `).bind(id).all();
  return json({ members: results });
}

export async function removeSharedPlaylistMember(db, accountId, id, memberId) {
  requireId(memberId);
  await requireRole(db, accountId, id, "owner");
  await db.prepare("DELETE FROM shared_playlist_members WHERE playlist_id = ? AND account_id = ?").bind(id, memberId).run();
  return respond(null, 204);
}
