const videoId = /^[A-Za-z0-9_-]{11}$/;
const pictureHosts = ["ytimg.com", "ggpht.com", "googleusercontent.com"];

export class AccountError extends Error {
  constructor(status, body) {
    super(body?.error || "network_error");
    this.status = status;
    this.body = body;
  }
}

export async function accountRequest(path, { method = "GET", data, signal } = {}) {
  const response = await fetch(path, {
    method,
    signal,
    credentials: "same-origin",
    headers: data === undefined ? undefined : { "Content-Type": "application/json" },
    body: data === undefined ? undefined : JSON.stringify(data),
  });
  if (response.status === 204) return null;
  const body = await response.json().catch(() => null);
  if (!response.ok) throw new AccountError(response.status, body);
  return body;
}

export function coverURL(value) {
  if (!value) return null;
  try {
    const url = new URL(value);
    if (url.protocol !== "https:" || url.port || url.username || url.password) return null;
    return pictureHosts.some(host => url.hostname === host || url.hostname.endsWith("." + host)) ? url.href : null;
  } catch {
    return null;
  }
}

export function trackCover(item) {
  if (!item) return null;
  return coverURL(item.artworkURL || item.artwork || item.thumbnail) ||
    (videoId.test(item.videoId || "") ? `https://i.ytimg.com/vi/${item.videoId}/mqdefault.jpg` : null);
}

export function toLibraryTrack(item) {
  const id = item?.videoId;
  if (!videoId.test(id || "")) return null;
  const artist = (item.artist || item.artists?.join(", ") || "YouTube").slice(0, 500);
  return {
    id: item.id || id,
    videoId: id,
    title: (item.title || "Video YouTube").slice(0, 500),
    artist,
    primaryArtist: (item.primaryArtist || artist).slice(0, 255),
    album: item.album || null,
    duration: Number.isFinite(item.duration) ? item.duration : null,
    artworkURL: trackCover(item),
    sourceIDs: item.sourceIDs || null,
    artistID: item.artistID || null,
    albumID: item.albumID || null,
    podcastID: item.podcastID || null,
  };
}

export function sameTrack(first, second) {
  return (first.videoId || first.id) === (second.videoId || second.id);
}

export function readLibrary() {
  return accountRequest("/v1/sync/library").then(result => result.record);
}

export async function changeLibrary(current, apply) {
  let base = current;
  for (let attempt = 0; attempt < 4; attempt++) {
    const data = structuredClone(base?.data || { liked: [], playlists: [], history: [] });
    if (apply(data) === false) return base;
    const payload = {
      revision: base?.revision || 0,
      operationId: crypto.randomUUID(),
      data,
    };
    try {
      // Reusing the operation ID is safe even if the first response was lost after the write.
      const request = () => accountRequest("/v1/sync/library/library", { method: "PUT", data: payload });
      const result = await request().catch(error => {
        if (error instanceof AccountError) throw error;
        return request();
      });
      return result;
    } catch (error) {
      if (!(error instanceof AccountError) || error.status !== 409 || !error.body) throw error;
      base = error.body.current;
    }
  }
  throw new AccountError(409, { error: "revision_conflict" });
}
