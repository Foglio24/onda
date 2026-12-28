// The playlists that follow one on Spotify (Seaglass/Models/SpotifyLink.swift): only which, and what Spotify had in them at
// the last sync, for the app to go on from there after it is installed again. Nothing of the Spotify account: Seaglass has
// neither its password nor a token to send, and this service never talks to Spotify.
import { HttpError, json, readJson, unix } from "./http.mjs";

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const videoId = /^[A-Za-z0-9_-]{11}$/;
const address = /^spotify:(playlist:[A-Za-z0-9]{1,64}|collection:tracks)$/;
// D1 keeps up to 2 MB in a row. (A playlist each, and the liked songs.)
const most = { links: 1001, rows: 10_000, key: 1000, name: 500, bytes: 1_900_000 };

function spotifyLink(link) {
  if (!link || typeof link !== "object" || typeof link.uri !== "string" || !address.test(link.uri) ||
      typeof link.name !== "string" || link.name.length > most.name ||
      (link.byLink != null && typeof link.byLink !== "boolean") ||
      (link.lastSync != null && !(Number.isFinite(link.lastSync) && link.lastSync > 0)) ||
      !Array.isArray(link.rows) || link.rows.length > most.rows ||
      !link.rows.every((row) => Array.isArray(row) && row.length === 2 && typeof row[0] === "string" && row[0].length <= most.key &&
        (row[1] === null || (typeof row[1] === "string" && videoId.test(row[1]))))) return null;
  return {
    uri: link.uri, name: link.name, rows: link.rows,
    ...(link.byLink == null ? {} : { byLink: link.byLink }),
    ...(link.lastSync == null ? {} : { lastSync: link.lastSync }),
  };
}

function linksPayload(data) {
  const links = data?.links;
  if (!links || typeof links !== "object" || Array.isArray(links)) throw new HttpError(400, "invalid_record");
  const entries = Object.entries(links).map(([id, link]) => [id, uuid.test(id) ? spotifyLink(link) : null]);
  if (entries.length > most.links || entries.some(([, link]) => !link)) throw new HttpError(400, "invalid_record");
  const payload = JSON.stringify({ links: Object.fromEntries(entries) });
  if (new TextEncoder().encode(payload).byteLength > most.bytes) throw new HttpError(413, "sync_record_too_large");
  return payload;
}

const record = (row) => row ? { revision: row.revision, updatedAt: row.updated_at, data: JSON.parse(row.payload) } : null;

const saved = (db, accountId) => db.prepare("SELECT * FROM spotify_links WHERE account_id = ?").bind(accountId);

export async function pullSpotifyLinks(db, accountId) {
  return json({ record: record(await saved(db, accountId).first()) });
}

/** Written only over the revision the app had read: another device's is merged by the app, then sent again. */
export async function writeSpotifyLinks(request, db, accountId) {
  const { revision, operationId, data } = await readJson(request, 2_200_000);
  if (!Number.isSafeInteger(revision) || revision < 0 || typeof operationId !== "string" || !uuid.test(operationId)) {
    throw new HttpError(400, "invalid_mutation");
  }
  const payload = linksPayload(data);
  const write = revision === 0
    ? db.prepare(`INSERT INTO spotify_links (account_id, revision, operation_id, payload, updated_at) VALUES (?, 1, ?, ?, ?)
        ON CONFLICT(account_id) DO NOTHING RETURNING *`).bind(accountId, operationId, payload, unix())
    : db.prepare(`UPDATE spotify_links SET revision = revision + 1, operation_id = ?, payload = ?, updated_at = ?
        WHERE account_id = ? AND revision = ? RETURNING *`).bind(operationId, payload, unix(), accountId, revision);
  const [changed, current] = await db.batch([write, saved(db, accountId)]);
  const row = current.results[0];
  // The same write sent twice (its answer was lost) isn't a conflict.
  if (changed.results.length || (row?.operation_id === operationId && row.revision === revision + 1)) return json(record(row));
  return json({ error: "revision_conflict", current: record(row) }, 409);
}
