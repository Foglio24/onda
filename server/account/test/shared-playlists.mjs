import { createHash, randomBytes, randomUUID } from "node:crypto";
import { checks, startService } from "./local.mjs";

const { check, crashed, finish } = checks();
const base = "/v1/shared-playlists";
const track = { videoId: "testSong001", title: "Test song", artist: "Test artist", duration: 123 };
const anotherTrack = { ...track, videoId: "testSong002", title: "Another test song" };

let service;
try {
  service = await startService();
  const accounts = ["owner", "editor", "viewer", "outsider"].map((name) => {
    const id = randomUUID();
    const bearer = randomBytes(32).toString("base64url");
    const hash = createHash("sha256").update(bearer).digest("base64url");
    return { id, bearer, name, hash };
  });
  const now = Math.floor(Date.now() / 1000);
  service.sql(accounts.map(({ id, name, hash }) => `
    INSERT INTO accounts (id, oidc_issuer, oidc_subject, created_at, email, email_verified_at)
    VALUES ('${id}', 'test', '${name}', ${now}, '${name}@example.test', ${now});
    INSERT INTO sessions (token_hash, account_id, expires_at) VALUES ('${hash}', '${id}', ${now + 30 * 86_400});
  `).join("\n"));
  const [owner, editor, viewer, outsider] = accounts;
  const call = (method, path, account, body) => service.call(method, path, { bearer: account?.bearer, body });

  const inaccessible = await call("GET", base);
  check(inaccessible.status === 401, "listing playlists requires an account", inaccessible.data);
  const spoofed = await service.call("POST", base, {
    cookies: new Map([["__Host-seaglass-session", owner.bearer]]), origin: "https://not-seaglass.test",
    body: { operationId: randomUUID(), title: "Cross-origin playlist" },
  });
  check(spoofed.status === 403, "cross-origin browser changes are rejected", spoofed.data);

  const original = {
    operationId: randomUUID(), title: "Shared set",
    tracks: [{ ...track, sourceURL: "https://example.test/never-fetch", artworkURL: "https://example.test/pixel" }, track, anotherTrack],
  };
  const creation = await call("POST", base, owner, original);
  const first = creation.data?.playlist;
  check(creation.status === 201 && first?.role === "owner" && first?.revision === 1,
    "signed-in account owns a newly shared playlist", creation.data);
  if (!first) throw new Error("Missing created playlist");
  const path = `${base}/${first.id}`;
  check(first.entries.length === 3 && first.entries[0].id !== first.entries[1].id,
    "duplicate videos have independent, stable entry ids", first.entries);
  check(!("sourceURL" in first.entries[0].track) && first.entries[0].track.artworkURL === null,
    "shared entries retain only allowlisted video metadata", first.entries[0]);

  const duplicate = await call("POST", base, owner, original);
  check(duplicate.status === 200 && duplicate.data?.playlist.id === first.id &&
    duplicate.data?.playlist.entries[0].id === first.entries[0].id, "creation retry keeps the original playlist and entries", duplicate.data);
  const conflict = await call("POST", base, owner, { ...original, title: "Different shared set" });
  check(conflict.status === 409 && conflict.data?.error === "operation_conflict", "creation id cannot be reused for a different playlist", conflict.data);
  const invalid = await call("POST", base, owner, { ...original, operationId: randomUUID(), tracks: [{ ...track, videoId: "https://example.test" }] });
  check(invalid.status === 400, "submitted tracks require a video id", invalid.data);
  const strangerView = await call("GET", path, outsider);
  const strangerList = await call("GET", base, outsider);
  check(strangerView.status === 404 && strangerList.data?.playlists.length === 0, "outsiders cannot enumerate a shared playlist by id");

  async function createLink(scope) {
    const result = await call("POST", `${path}/links`, owner, { scope });
    if (result.status !== 201) throw new Error(`Link creation returned ${result.status}: ${JSON.stringify(result.data)}`);
    return result.data.link;
  }
  const readLink = await createLink("read");
  const editorLink = await createLink("editor");
  const viewerLink = await createLink("viewer");
  const revokedInvite = await createLink("editor");
  const linkToken = (link) => link.path.split("/").at(-1);
  const publicPath = `${base}/public/${linkToken(readLink)}`;
  const publicView = await call("GET", publicPath);
  check(publicView.status === 200 && publicView.headers.get("Cache-Control") === "no-store" &&
    Object.keys(publicView.data.playlist).sort().join() === "entries,title",
  "unlisted link exposes only non-cacheable playlist metadata", publicView.data);
  const invitePublic = await call("GET", `${base}/public/${linkToken(editorLink)}`);
  check(invitePublic.status === 404, "invitation does not act as a public reader link");
  const links = await call("GET", `${path}/links`, owner);
  check(links.status === 200 && links.data?.links.length === 4 &&
    links.data.links.every((link) => !("path" in link) && !("token" in link)), "existing share secrets are not returned by the management list", links.data);

  const join = (account, link) => call("POST", `${base}/join`, account, { token: linkToken(link) });
  check((await join(null, editorLink)).status === 401, "accepting an invitation requires sign-in");
  check((await join(outsider, readLink)).status === 404, "anonymous reader link does not grant account membership");
  check((await join(owner, editorLink)).data?.playlist.role === "owner", "owner opening an invitation does not spend it");
  const accepted = await join(editor, editorLink);
  check(accepted.status === 200 && accepted.data?.playlist.role === "editor", "invited account becomes an editor", accepted.data);
  check((await join(editor, editorLink)).status === 200, "same account may retry invite redemption");
  check((await join(outsider, editorLink)).status === 404, "a different account cannot redeem a spent invitation");
  check((await join(viewer, viewerLink)).data?.playlist.role === "viewer", "viewer invitation grants read-only access");
  check((await call("GET", base, editor)).data?.playlists[0]?.role === "editor", "invited playlist is listed for the collaborator");
  check((await call("GET", `${path}/links`, editor)).status === 403 &&
    (await call("GET", `${path}/members`, viewer)).status === 403, "only the owner can manage links and participants");
  const membership = await call("GET", `${path}/members`, owner);
  check(membership.status === 200 && membership.data?.members.length === 2 &&
    membership.data.members.every((member) => !("email" in member)), "member list carries roles without account email", membership.data);

  const edit = {
    revision: first.revision, operationId: randomUUID(), title: "Shared set remix",
    entries: [first.entries[2], first.entries[0], { id: randomUUID(), track: anotherTrack }],
  };
  const invalidDuplicate = await call("PUT", path, owner, { ...edit, entries: [first.entries[0], first.entries[0]] });
  check(invalidDuplicate.status === 400, "two entries cannot use the same id", invalidDuplicate.data);
  check((await call("PUT", path, viewer, edit)).status === 403, "viewer cannot change content");
  check((await call("DELETE", path, editor)).status === 403, "editor cannot remove the shared playlist");

  const concurrentEdit = { ...edit, operationId: randomUUID(), title: "Concurrent title" };
  const writes = [
    { body: edit, account: editor },
    { body: concurrentEdit, account: owner },
  ];
  const concurrent = await Promise.all(writes.map(({ body, account }) => call("PUT", path, account, body)));
  const winner = concurrent.findIndex((response) => response.status === 200);
  const updated = concurrent[winner]?.data?.playlist;
  const stale = concurrent.find((response) => response.status === 409);
  check(updated?.revision === 2 && stale?.data?.error === "revision_conflict" && stale.data.current.revision === 2,
    "exactly one simultaneous edit wins and the other sees its current revision", concurrent);
  if (!updated) throw new Error("Missing winning edit");
  check(updated.entries.map(({ id }) => id).join() === edit.entries.map(({ id }) => id).join(),
    "adding, moving and removing use stable entry ids", updated.entries);

  // The old request can still be retried after a newer write, without rolling the content back.
  const newer = await call("PUT", path, owner, { ...edit, operationId: randomUUID(), revision: 2, title: "Newest title" });
  check(newer.status === 200 && newer.data?.playlist.revision === 3, "subsequent edit advances revision", newer.data);
  const replay = await call("PUT", path, writes[winner].account, writes[winner].body);
  check(replay.status === 200 && replay.data?.playlist.title === "Newest title" && replay.data.playlist.revision === 3,
    "replayed edit succeeds without setting old content or advancing revision", replay.data);
  const modifiedReplay = await call("PUT", path, writes[winner].account, { ...writes[winner].body, title: "Changed retry" });
  check(modifiedReplay.status === 409 && modifiedReplay.data?.error === "operation_conflict",
    "same mutation id with different content is rejected", modifiedReplay.data);
  check((await call("GET", publicPath)).data?.playlist.title === "Newest title", "public link reads the current saved playlist");

  const revoke = (link) => call("DELETE", `${path}/links/${link.id}`, owner);
  check((await revoke(revokedInvite)).status === 204 && (await join(outsider, revokedInvite)).status === 404,
    "revoked unspent invitation cannot be used");
  check((await revoke(readLink)).status === 204 && (await call("GET", publicPath)).status === 404,
    "revoked public link no longer reads the playlist");
  check((await call("GET", path, editor)).status === 200, "revoking a link leaves existing participants' access");
  check((await call("DELETE", `${path}/members/${editor.id}`, owner)).status === 204, "owner can remove an editor");
  check((await call("GET", path, editor)).status === 404 && (await join(editor, editorLink)).status === 404 &&
    (await call("PUT", path, editor, edit)).status === 404, "revoked membership cannot be restored by replaying the old invite or edit");

  const activeLink = await createLink("read");
  check((await call("DELETE", path, owner)).status === 204 && (await call("GET", path, viewer)).status === 404 &&
    (await call("GET", `${base}/public/${linkToken(activeLink)}`)).status === 404, "deleting a shared playlist revokes guest and public access");
  check((await call("POST", base, owner, original)).status === 404, "delayed create retry does not restore deleted playlists");
  check(service.sql("SELECT COUNT(*) AS count FROM sync_records")[0]?.count === 0, "shared changes do not create or alter personal sync records");
} catch (error) {
  crashed(error);
} finally {
  await service?.stop();
}
finish();
