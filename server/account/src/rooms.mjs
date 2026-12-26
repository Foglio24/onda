import { createHash, randomBytes } from "node:crypto";
import { DurableObject } from "cloudflare:workers";
import { HttpError, json } from "./http.mjs";

// "Ascolta insieme": a room is a link, and everyone in it hears the same song at the same moment, each
// from their own YouTube Music connection. One person holds it: their app says what plays and where it
// is, this service passes it on, and the others' apps follow. Anyone may open or join one, signed in or not.
//
// Each room is a Durable Object. It keeps the names typed, the queue and the place in it while the room is
// open, and deletes them with it; nothing is logged, and nothing ties a person to an account. It sleeps
// between messages with its sockets open (hibernation), so nothing it needs may live only in memory, and
// all its waits are one alarm. What the apps send is a stranger's input: checked here, and again by who gets it.

export const version = 1;
const alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
export const codePattern = /^[2-9A-HJ-NP-Za-hj-np-z]{6}$/;
const maxPeople = 20;
const maxSongs = 100;
const maxBytes = 65_536;
/** Sockets a room takes at all, those still to say hello included. */
const maxSockets = 60;
const maxMessages = 40;
const messageWindow = 10_000;
const pictureHosts = ["googleusercontent.com", "ggpht.com", "ytimg.com"];

/** The waits, in milliseconds; the tests make them short. */
function waits(env) {
  const value = (name, usual) => Number(env[name]) || usual;
  return {
    // Whoever drops has this long to come back before they're out (and before the room changes holder).
    grace: value("ROOM_GRACE_MS", 45_000),
    // A room nobody is in, and any room at all.
    empty: value("ROOM_EMPTY_MS", 10 * 60_000),
    life: value("ROOM_LIFE_MS", 24 * 3_600_000),
    // The apps say "ping" every 30 seconds: a phone that lost its network doesn't close its socket.
    check: value("ROOM_CHECK_MS", 120_000),
    silent: value("ROOM_SILENT_MS", 100_000),
    hello: value("ROOM_HELLO_MS", 20_000),
  };
}

const hashed = (key) => createHash("sha256").update(key).digest("base64url");
const newKey = () => randomBytes(24).toString("base64url");
const newCode = () => [...randomBytes(6)].map((byte) => alphabet[byte & 31]).join("");

// MARK: What the apps send

class BadMessage extends Error {}

function bad() {
  throw new BadMessage();
}

/** One line of text, tidied and cut. */
function line(value, limit) {
  if (typeof value !== "string") return "";
  return [...value.slice(0, limit * 4).replace(/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]+/gu, " ").replace(/\s+/g, " ").trim()].slice(0, limit).join("").trim();
}

/** YouTube's ID of a video, an artist's page or an album's. */
const pageID = (value) => (typeof value === "string" && /^[A-Za-z0-9_-]{2,64}$/.test(value) ? value : undefined);

function picture(value) {
  if (typeof value !== "string" || value.length > 500) return undefined;
  try {
    const url = new URL(value);
    const known = pictureHosts.some((host) => url.hostname === host || url.hostname.endsWith("." + host));
    return url.protocol === "https:" && known && !url.port && !url.username ? url.href : undefined;
  } catch {
    return undefined;
  }
}

/** A song as the apps write it, with only what they show of it. */
function song(value) {
  if (!value || typeof value !== "object" || !/^[A-Za-z0-9_-]{11}$/.test(value.videoId ?? "")) bad();
  const artists = (Array.isArray(value.artists) ? value.artists : []).slice(0, 10).map((name) => line(name, 200)).filter(Boolean);
  const { duration } = value;
  return {
    videoId: value.videoId,
    title: line(value.title, 200),
    artists,
    album: line(value.album, 200) || undefined,
    duration: Number.isFinite(duration) && duration > 0 && duration < 86_400 ? duration : undefined,
    artwork: picture(value.artwork),
    artistId: pageID(value.artistId),
    albumId: pageID(value.albumId),
  };
}

function songs(value) {
  if (!Array.isArray(value) || value.length === 0 || value.length > maxSongs) bad();
  return value.map(song);
}

/** The holder's queue: each song also says who added it, a person's ID in the room, when the holder's app knows (older ones don't). */
function queued(value) {
  return songs(value).map((song, at) => {
    const { by } = value[at];
    return Number.isSafeInteger(by) && by > 0 && by < 1e9 ? { ...song, by } : song;
  });
}

function place(value) {
  if (!Number.isFinite(value) || value < 0 || value > 86_400) bad();
  return value;
}

function index(value, count = maxSongs) {
  if (!Number.isInteger(value) || value < 0 || value >= count) bad();
  return value;
}

function videoID(value) {
  if (typeof value !== "string" || !/^[A-Za-z0-9_-]{11}$/.test(value)) bad();
  return value;
}

/** What a guest asks the holder's app to do. A song in the queue is told by its place and its ID: the queue may have moved. */
function request(message) {
  switch (message.do) {
    case "play": case "pause": case "next": case "previous": return { do: message.do };
    case "seek": return { do: "seek", position: place(message.position) };
    case "jump": case "remove": return { do: message.do, index: index(message.index), videoId: videoID(message.videoId) };
    case "move": return { do: "move", from: index(message.from), to: index(message.to), videoId: videoID(message.videoId) };
    case "add": case "playNext": return { do: message.do, tracks: songs(message.tracks) };
    case "start": {
      const tracks = songs(message.tracks);
      return { do: "start", tracks, index: index(message.index, tracks.length) };
    }
    default: return bad();
  }
}

// MARK: The room

/**
 * Stored: `room` (its code, holder, who chooses, the people, each with their key's hash and since when
 * they're away, and whether their device is silent), `now` (what plays and where, at a time of the service's) and `queue`, apart so that a
 * pause doesn't write a hundred songs. Each socket carries whose it is and when it was last heard.
 */
export class Room extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.waits = waits(env);
    // Only to slow down a flood: it needn't survive a sleep.
    this.pace = new WeakMap();
    // Answered without waking the room.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  /** Makes the room, for the worker that picked its code. False when somebody's is open with it. */
  async open(code, keyHash) {
    if (await this.ctx.storage.get("room")) return false;
    const now = Date.now();
    await this.ctx.storage.put("room", {
      code, created: now, open: true, host: 1, next: 2, people: [{ id: 1, name: "", key: keyHash, away: now }],
    });
    await this.schedule();
    return true;
  }

  /** What the link's page and the apps show before joining. */
  async look() {
    const room = await this.ctx.storage.get("room");
    if (!room) return null;
    const here = this.here();
    return { people: here.size, host: room.people.find((person) => person.id === room.host)?.name || null, full: here.size >= maxPeople };
  }

  async fetch() {
    if (!await this.ctx.storage.get("room")) return json({ error: "room_not_found" }, 404);
    if (this.sockets().length >= maxSockets) return json({ error: "room_full" }, 503);
    const [client, server] = Object.values(new WebSocketPair());
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ at: Date.now() });
    await this.schedule();
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(socket, data) {
    if (typeof data !== "string" || new TextEncoder().encode(data).length > maxBytes) return this.dismiss(socket, 1009, "too_big");
    const now = Date.now();
    const pace = this.pace.get(socket);
    if (!pace || now - pace.since > messageWindow) this.pace.set(socket, { since: now, count: 1 });
    else if (++pace.count > maxMessages) return this.dismiss(socket, 4008, "too_fast");
    const mine = socket.deserializeAttachment() ?? {};
    socket.serializeAttachment({ ...mine, at: now });
    const room = await this.ctx.storage.get("room");
    if (!room) return this.dismiss(socket, 4000, "closed");
    try {
      let message;
      try { message = JSON.parse(data); } catch { bad(); }
      if (!message || typeof message !== "object" || Array.isArray(message)) bad();
      if (message.type === "hello" && mine.id === undefined) return await this.hello(socket, room, message);
      if (mine.id === undefined) return this.dismiss(socket, 4001, "hello_first");
      const holds = room.host === mine.id;
      switch (message.type) {
        case "time": return this.tell(socket, { type: "time", id: Number.isSafeInteger(message.id) ? message.id : 0, time: Date.now() });
        case "now": return holds ? await this.now(socket, message) : this.refuse(socket, "not_host");
        case "ask": return this.ask(socket, room, mine.id, request(message));
        case "settings":
          if (!holds) return this.refuse(socket, "not_host");
          if (typeof message.open !== "boolean") bad();
          room.open = message.open;
          await this.ctx.storage.put("room", room);
          return this.people(room);
        case "listens": {
          // Where they hear the music: on their own device, or only on the holder's.
          if (typeof message.listens !== "boolean") bad();
          const person = room.people.find((other) => other.id === mine.id);
          if (!person) return undefined;
          person.silent = !message.listens;
          await this.ctx.storage.put("room", room);
          return this.people(room);
        }
        case "leave": {
          socket.serializeAttachment({ left: true });
          socket.close(1000, "left");
          room.people = room.people.filter((person) => person.id !== mine.id);
          return await this.settle(room, true);
        }
        case "close": return holds ? await this.end("host") : this.refuse(socket, "not_host");
        default: return bad();
      }
    } catch (error) {
      if (!(error instanceof BadMessage)) throw error;
      this.refuse(socket, "bad_message");
    }
  }

  async webSocketClose(socket) {
    await this.gone(socket);
  }

  async webSocketError(socket) {
    await this.gone(socket);
  }

  /** The room's only clock: who dropped, who went silent, who never said hello, and its own end. */
  async alarm() {
    const room = await this.ctx.storage.get("room");
    if (!room) return;
    const now = Date.now();
    if (now >= room.created + this.waits.life) return this.end("expired");
    for (const socket of this.sockets()) {
      const { id, at = 0 } = socket.deserializeAttachment() ?? {};
      const heard = Math.max(at, this.ctx.getWebSocketAutoResponseTimestamp(socket)?.getTime() ?? 0);
      if (id === undefined && now >= at + this.waits.hello) this.dismiss(socket, 4001, "hello_first");
      else if (id !== undefined && now >= heard + this.waits.silent) this.dismiss(socket, 4002, "silent");
    }
    const here = this.here();
    let changed = false;
    for (const person of room.people) {
      if (person.away === null && !here.has(person.id)) { person.away = now; changed = true; }
    }
    await this.settle(room, changed);
  }

  // MARK: Messages

  async hello(socket, room, message) {
    if (message.v !== version) {
      this.refuse(socket, "update_needed");
      return this.dismiss(socket, 4010, "update_needed");
    }
    const name = line(message.name, 40);
    const key = typeof message.key === "string" && message.key.length <= 100 ? message.key : null;
    let person = key && room.people.find((other) => other.key === hashed(key));
    let ownKey = key;
    if (person) {
      // The same person from another connection: the last one counts.
      for (const other of this.sockets()) {
        if (other.deserializeAttachment()?.id === person.id) this.dismiss(other, 4005, "elsewhere");
      }
      if (name) person.name = name;
      person.away = null;
    } else {
      if (this.here().size >= maxPeople) {
        this.refuse(socket, "room_full");
        return this.dismiss(socket, 4009, "room_full");
      }
      ownKey = newKey();
      person = { id: room.next, name, key: hashed(ownKey), away: null };
      room.next += 1;
      room.people.push(person);
    }
    person.silent = message.listens === false;
    socket.serializeAttachment({ id: person.id, at: Date.now() });
    // Nobody holds it: everyone had gone, and the first to come back does.
    if (!room.people.some((other) => other.id === room.host)) room.host = person.id;
    await this.ctx.storage.put("room", room);
    const [now, queue] = await Promise.all([this.ctx.storage.get("now"), this.ctx.storage.get("queue")]);
    this.tell(socket, {
      type: "welcome", v: version, you: person.id, key: ownKey, time: Date.now(),
      room: { code: room.code, ...this.who(room), now: now ?? null, queue: queue ?? [] },
    });
    this.people(room, socket);
    await this.schedule();
  }

  /** What plays, from the holder: a place at a time of the service's, so that it's right however late it arrives. */
  async now(socket, message) {
    const queue = message.queue === undefined ? null : queued(message.queue);
    const known = queue ?? await this.ctx.storage.get("queue") ?? [];
    if (typeof message.playing !== "boolean") bad();
    const time = Date.now();
    const at = Number.isFinite(message.at) && Math.abs(message.at - time) <= 15_000 ? Math.round(message.at) : time;
    const song = index(message.index, known.length);
    const now = {
      rev: ((await this.ctx.storage.get("now"))?.rev ?? 0) + 1,
      index: song, videoId: known[song].videoId, position: place(message.position), playing: message.playing, at,
    };
    await this.ctx.storage.put(queue ? { now, queue } : { now });
    this.tellAll({ type: "now", ...now, ...(queue ? { queue } : {}) }, socket);
  }

  ask(socket, room, from, asked) {
    if (!room.open && from !== room.host) return this.refuse(socket, "not_open");
    const holder = this.sockets().find((other) => other.deserializeAttachment()?.id === room.host);
    if (!holder) return this.refuse(socket, "host_away");
    // (`by` and not `from`, which a move has already.)
    this.tell(holder, { type: "ask", by: from, ...asked });
  }

  // MARK: People

  sockets() {
    return this.ctx.getWebSockets().filter((socket) => socket.readyState === WebSocket.OPEN);
  }

  /** Who is connected. */
  here() {
    return new Set(this.sockets().map((socket) => socket.deserializeAttachment()?.id).filter((id) => id !== undefined));
  }

  who(room) {
    return { host: room.host, open: room.open, people: room.people.map(({ id, name, away, silent }) => ({ id, name, here: away === null, ...(silent ? { listens: false } : {}) })) };
  }

  async gone(socket) {
    const { id } = socket.deserializeAttachment() ?? {};
    // The runtime answers the closing itself; a socket the room closed is already accounted for.
    if (id === undefined) return;
    const room = await this.ctx.storage.get("room");
    const person = room?.people.find((other) => other.id === id);
    if (!person || person.away !== null || this.here().has(id)) return;
    person.away = Date.now();
    await this.settle(room, true);
  }

  /** Who is out for good, who holds the room now, and when to look again. `changed`: somebody came or went. */
  async settle(room, changed) {
    const now = Date.now();
    const present = room.people.filter((person) => person.away === null);
    if (room.people.length === 0) return this.end("empty");
    if (present.length === 0) {
      // Everyone dropped at once, as when the service is updated: all of them may still come back.
      if (now >= Math.max(...room.people.map((person) => person.away)) + this.waits.empty) return this.end("empty");
    } else {
      const staying = room.people.filter((person) => person.away === null || now < person.away + this.waits.grace);
      changed ||= staying.length !== room.people.length;
      room.people = staying;
      // (Ids only grow: the first is who came in before the others. One whose device plays goes before a silent one.)
      if (!staying.some((person) => person.id === room.host)) { room.host = (present.find((person) => !person.silent) ?? present[0]).id; changed = true; }
    }
    if (changed) {
      await this.ctx.storage.put("room", room);
      this.people(room);
    }
    await this.schedule(room);
  }

  /** Deletes the room and everything it kept. */
  async end(reason) {
    this.tellAll({ type: "closed", reason });
    for (const socket of this.sockets()) this.dismiss(socket, 4000, reason);
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
  }

  /** Sets the alarm to the next thing to look at, unless one comes sooner. */
  async schedule(room) {
    room ??= await this.ctx.storage.get("room");
    if (!room) return;
    const { life, check, empty, grace, hello } = this.waits;
    const now = Date.now();
    const times = [room.created + life];
    const away = room.people.map((person) => person.away).filter((since) => since !== null);
    const present = room.people.length - away.length;
    if (present > 0) times.push(now + check, ...away.map((since) => since + grace));
    else times.push(Math.max(...away) + empty);
    if (this.sockets().some((socket) => socket.deserializeAttachment()?.id === undefined)) times.push(now + hello);
    const next = Math.max(now + 100, Math.min(...times));
    const set = await this.ctx.storage.getAlarm();
    if (set === null || set > next || set <= now) await this.ctx.storage.setAlarm(next);
  }

  // MARK: Telling

  tell(socket, message) {
    // (A socket can close between looking and telling.)
    try { socket.send(JSON.stringify(message)); } catch { /* its close is on the way */ }
  }

  tellAll(message, except) {
    for (const socket of this.sockets()) {
      if (socket !== except && socket.deserializeAttachment()?.id !== undefined) this.tell(socket, message);
    }
  }

  people(room, except) {
    this.tellAll({ type: "people", ...this.who(room) }, except);
  }

  refuse(socket, code) {
    this.tell(socket, { type: "error", code });
  }

  dismiss(socket, code, reason) {
    try { socket.close(code, reason); } catch { /* closed already */ }
  }
}

// MARK: Routes

async function limited(request, limiter) {
  const ip = request.headers.get("CF-Connecting-IP");
  if (limiter && ip && !(await limiter.limit({ key: ip })).success) throw new HttpError(429, "rooms_rate_limited");
}

/** Past the free plan's daily limits every call to a room fails: the apps say that rooms aren't available. */
async function ofRoom(env, code, action) {
  if (!env.ROOMS) throw new HttpError(503, "rooms_unavailable");
  try {
    return await action(env.ROOMS.getByName(code.toUpperCase()));
  } catch (error) {
    if (error instanceof HttpError) throw error;
    console.error(error);
    throw new HttpError(503, "rooms_unavailable");
  }
}

export async function openRoom(request, env) {
  await limited(request, env.ROOM_OPENING_LIMITER);
  const key = newKey();
  for (let attempt = 0; attempt < 5; attempt += 1) {
    const code = newCode();
    if (await ofRoom(env, code, (room) => room.open(code, hashed(key)))) {
      return json({ code, key, link: new URL(`/r/${code}`, env.PUBLIC_ORIGIN).href }, 201);
    }
  }
  throw new HttpError(503, "rooms_unavailable");
}

export async function lookAtRoom(request, env, code) {
  await limited(request, env.ROOMS_LIMITER);
  const seen = await ofRoom(env, code, (room) => room.look());
  if (!seen) throw new HttpError(404, "room_not_found");
  return json(seen);
}

/** The room's own answer, as it is: the socket goes with it. */
export async function joinRoom(request, env, code) {
  if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") throw new HttpError(426, "expected_websocket");
  await limited(request, env.ROOMS_LIMITER);
  return ofRoom(env, code, (room) => room.fetch(request));
}
