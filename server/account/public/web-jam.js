const roomCode = /^[2-9A-HJ-NP-Z]{6}$/;
const videoID = /^[A-Za-z0-9_-]{11}$/;
const keyFormat = /^[A-Za-z0-9_-]{1,100}$/;
const pageID = /^[A-Za-z0-9_-]{2,64}$/;
const imageHosts = ["googleusercontent.com", "ggpht.com", "ytimg.com"];
const storageKey = "seaglass.webJam.v1";
const maximumTime = 86_400;
const maximumSongs = 100;
const pace = 300;
const encoder = new TextEncoder();

const boundedPosition = (value) => Math.min(maximumTime, Math.max(0, value));
const validPosition = (value) => Number.isFinite(value) && value >= 0 && value <= maximumTime;
const indexIn = (index, count) => Number.isInteger(index) && index >= 0 && index < count;
const personID = (value) => Number.isSafeInteger(value) && value > 0;
const isCode = (value) => typeof value === "string" && roomCode.test(value);
const isKey = (value) => typeof value === "string" && keyFormat.test(value);
const line = (value, limit) => typeof value === "string"
  ? [...value.slice(0, limit * 4).replace(/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]+/gu, " ").trim()].slice(0, limit).join("")
  : "";

function song(value) {
  if (!value || typeof value.videoId !== "string" || !videoID.test(value.videoId)) return null;
  const result = {
    videoId: value.videoId,
    title: line(value.title, 120),
    artists: (Array.isArray(value.artists) ? value.artists : []).slice(0, 6).map((artist) => line(artist, 80)).filter(Boolean),
  };
  if (typeof value.album === "string") result.album = line(value.album, 120);
  if (typeof value.artistId === "string" && pageID.test(value.artistId)) result.artistId = value.artistId;
  if (typeof value.albumId === "string" && pageID.test(value.albumId)) result.albumId = value.albumId;
  if (validPosition(value.duration) && value.duration > 0) result.duration = value.duration;
  if (personID(value.by)) result.by = value.by;
  if (typeof value.artwork === "string" && value.artwork.length <= 300) {
    try {
      const url = new URL(value.artwork);
      if (url.protocol === "https:" && !url.port && !url.username && !url.password &&
          imageHosts.some((host) => url.hostname === host || url.hostname.endsWith("." + host))) result.artwork = url.href;
    } catch { /* The other metadata is still usable. */ }
  }
  return result;
}

function readQueue(values) {
  if (!Array.isArray(values) || values.length > maximumSongs) return null;
  const queue = values.map(song);
  return queue.includes(null) ? null : queue;
}

function readNow(value, queue) {
  if (!value || !indexIn(value.index, queue.length) || value.videoId !== queue[value.index].videoId ||
      !validPosition(value.position) || typeof value.playing !== "boolean" ||
      !Number.isFinite(value.at) || !personID(value.rev)) return null;
  return { index: value.index, videoId: value.videoId, position: value.position, playing: value.playing, at: value.at, rev: value.rev };
}

/** The part of a long queue around the current song, capped for the server message limit. */
function queueWindow(tracks, current) {
  if (!Array.isArray(tracks) || !indexIn(current, tracks.length)) return null;
  const playing = song(tracks[current]);
  if (!playing) return null;
  const queue = [];
  const slots = [];
  let bytes = 0;
  const start = Math.max(0, current - 12);
  for (let at = start; at <= current; at++) {
    const track = at === current ? playing : song(tracks[at]);
    if (!track) continue;
    bytes += encoder.encode(JSON.stringify(track)).length + 1;
    queue.push(track);
    slots.push(at);
  }
  const index = queue.length - 1;
  for (let at = current + 1; at < tracks.length && queue.length < maximumSongs; at++) {
    const track = song(tracks[at]);
    if (!track) continue;
    const size = encoder.encode(JSON.stringify(track)).length + 1;
    if (bytes + size > 57_000) break;
    bytes += size;
    queue.push(track);
    slots.push(at);
  }
  return { queue, index, slots };
}

/** Keep host requests on exactly the native v1 wire allowlist. */
function checkedAsk(value) {
  if (!value || typeof value !== "object") return null;
  switch (value.do) {
    case "play": case "pause": case "next": case "previous":
      return { do: value.do };
    case "seek":
      return validPosition(value.position) ? { do: value.do, position: value.position } : null;
    case "jump": case "remove":
      return indexIn(value.index, maximumSongs) && typeof value.videoId === "string" && videoID.test(value.videoId)
        ? { do: value.do, index: value.index, videoId: value.videoId } : null;
    case "move":
      return indexIn(value.from, maximumSongs) && indexIn(value.to, maximumSongs) &&
        typeof value.videoId === "string" && videoID.test(value.videoId)
        ? { do: value.do, from: value.from, to: value.to, videoId: value.videoId } : null;
    case "add": case "playNext": case "start": {
      const window = queueWindow(value.tracks, value.do === "start" ? value.index : 0);
      if (!window) return null;
      return value.do === "start"
        ? { do: value.do, tracks: window.queue, index: window.index }
        : { do: value.do, tracks: window.queue };
    }
    default:
      return null;
  }
}

function blank(status = "idle") {
  return { status, code: null, link: null, connected: false, host: null, isHost: false, listening: false, open: false, people: [], queue: [], now: null };
}

/**
 * The web side of the native v1 room protocol. The visible playback component owns local audio
 * and calls setListening(true) only after the user asks to hear it.
 */
export function createWebJam({
  onChange = () => {}, onRemotePlayback = () => {}, onAsk = () => {},
  onNotice = () => {}, onSuspend = () => {}, getPlayback = () => null,
} = {}, browser = globalThis) {
  const page = browser.document;
  const nowHere = () => browser.performance.now();
  const visible = () => page.visibilityState === "visible";
  let state = blank();
  let room = null;
  let socket = null;
  let epoch = 0;
  let retryDelay = 750;
  let retryTimer;
  let connectionTimer;
  let publishTimer;
  let lastHeard = 0;
  let nextPing = 0;
  let nextTime = 0;
  let nextTimeID = 0;
  let myID = null;
  let hostID = null;
  let helloSent = 0;
  let measured = null;
  let draft = null;
  let lastSent = null;
  let lastAsk = -Infinity;
  let disposed = false;
  const timeRequests = new Map();

  const view = () => ({ ...state });
  const emit = () => onChange(view());
  const roomLink = (code) => new URL("/r/" + code, browser.location.origin).href;

  function remember() {
    try {
      if (room?.key) browser.sessionStorage.setItem(storageKey, JSON.stringify(room));
      else browser.sessionStorage.removeItem(storageKey);
    } catch { /* Some private browsing modes restrict storage. */ }
  }

  function savedRoom() {
    try {
      const saved = JSON.parse(browser.sessionStorage.getItem(storageKey) ?? "null");
      if (isCode(saved?.code) && isKey(saved?.key)) return saved;
    } catch { /* A missing record doesn't prevent an explicit join. */ }
    return null;
  }

  function cancelTimers() {
    browser.clearTimeout(retryTimer);
    browser.clearTimeout(connectionTimer);
    browser.clearTimeout(publishTimer);
    retryTimer = connectionTimer = publishTimer = undefined;
  }

  function disconnect() {
    cancelTimers();
    const previous = socket;
    socket = null;
    if (previous?.readyState === 0 || previous?.readyState === 1) previous.close(1000);
  }

  function finish(status = "idle") {
    const wasListening = state.listening;
    epoch++;
    disconnect();
    room = null;
    draft = lastSent = null;
    measured = null;
    timeRequests.clear();
    myID = hostID = null;
    lastAsk = -Infinity;
    state = blank(status);
    remember();
    if (wasListening) onSuspend("left");
    emit();
  }

  function fail(code) {
    finish("closed");
    onNotice(code);
  }

  function send(message) {
    if (socket?.readyState !== 1) return false;
    const text = typeof message === "string" ? message : JSON.stringify(message);
    if (encoder.encode(text).length > 65_536) return false;
    try {
      socket.send(text);
      return true;
    } catch {
      return false;
    }
  }

  function install(code, name, key, initial, listening = false) {
    room = { code, name, key };
    draft = initial;
    retryDelay = 750;
    state = { ...blank("joining"), code, link: roomLink(code), listening };
    if (!listening) onSuspend("joined_silent");
    emit();
    connect();
  }

  async function open({ name = "", queue, index, position = 0, playing = false } = {}) {
    if (disposed || !visible()) return null;
    leave();
    const operation = epoch;
    state = blank("opening");
    emit();
    try {
      const response = await browser.fetch("/v1/rooms", { method: "POST", cache: "no-store" });
      if (operation !== epoch || disposed) return null;
      if (!response.ok) {
        fail(response.status === 429 ? "rooms_rate_limited" : "rooms_unavailable");
        return null;
      }
      const result = await response.json();
      if (operation !== epoch || disposed) return null;
      if (!isCode(result?.code) || !isKey(result?.key)) {
        fail("rooms_unavailable");
        return null;
      }
      const initial = snapshot({ queue, index, position, playing });
      const listening = visible();
      install(result.code, line(name, 40), result.key, initial && { ...initial, playing: playing && listening }, listening);
      remember();
      return { code: result.code, link: state.link };
    } catch {
      if (operation === epoch && !disposed) fail("rooms_unavailable");
      return null;
    }
  }

  async function join(input, { name = "" } = {}) {
    if (disposed) return false;
    const code = typeof input === "string" ? input.trim().toUpperCase() : "";
    if (!isCode(code)) {
      onNotice("invalid_code");
      return false;
    }
    if (room?.code === code) return resume();
    const saved = savedRoom();
    if (!room && saved?.code === code) {
      install(code, line(name || saved.name, 40), saved.key, null);
      return true;
    }
    leave();
    const operation = epoch;
    state = { ...blank("joining"), code, link: roomLink(code) };
    emit();
    try {
      const response = await browser.fetch("/v1/rooms/" + code, { cache: "no-store" });
      if (operation !== epoch || disposed) return false;
      if (!response.ok) {
        fail(response.status === 404 ? "room_not_found" : response.status === 429 ? "rooms_rate_limited" : "rooms_unavailable");
        return false;
      }
      const details = await response.json();
      if (operation !== epoch || disposed) return false;
      if (details?.full === true) {
        fail("room_full");
        return false;
      }
      install(code, line(name, 40), null, null);
      return true;
    } catch {
      if (operation === epoch && !disposed) fail("rooms_unavailable");
      return false;
    }
  }

  function leave() {
    if (state.connected) send({ type: "leave" });
    finish();
  }

  function close() {
    if (!state.connected || !state.isHost) return false;
    return send({ type: "close" });
  }

  function resume() {
    if (disposed || !visible()) return false;
    if (room) {
      if (!socket) connect();
      return true;
    }
    if (state.status === "joining" || state.status === "opening") return false;
    const saved = savedRoom();
    if (saved) {
      install(saved.code, line(saved.name, 40), saved.key, null);
      return true;
    }
    return false;
  }

  function connect() {
    if (!room || socket || !visible() || disposed || browser.navigator.onLine === false) return;
    browser.clearTimeout(retryTimer);
    retryTimer = undefined;
    const url = new URL("/v1/rooms/" + room.code + "/socket", browser.location.origin);
    url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
    let current;
    try {
      current = new browser.WebSocket(url.href);
    } catch {
      lost("rooms_unavailable");
      return;
    }
    socket = current;
    measured = null;
    timeRequests.clear();
    connectionTimer = browser.setTimeout(() => {
      if (socket === current && !state.connected) lost("connection_lost");
    }, 15_000);
    current.addEventListener("open", () => {
      if (socket !== current) return;
      helloSent = nowHere();
      send({ type: "hello", v: 1, name: room.name, key: room.key ?? undefined, listens: state.listening });
    });
    current.addEventListener("message", (event) => {
      if (socket === current) receive(event.data);
    });
    current.addEventListener("close", ({ code }) => {
      if (socket !== current) return;
      const reason = { 4000: "room_closed", 4005: "room_elsewhere", 4009: "room_full", 4010: "update_needed" }[code];
      if (reason) fail(reason);
      else lost("connection_lost");
    });
  }

  function lost(reason) {
    if (state.connected && state.isHost) {
      const current = snapshot(getPlayback()) ?? target();
      if (current) draft = { ...current, playing: false };
    }
    disconnect();
    lastSent = null;
    const listened = state.listening;
    state = { ...state, connected: false, listening: false, status: "reconnecting" };
    if (draft) draft.playing = false;
    if (listened) onSuspend(reason);
    emit();
    if (!room || !visible() || browser.navigator.onLine === false) return;
    retryTimer = browser.setTimeout(connect, retryDelay);
    retryDelay = Math.min(8000, retryDelay * 2);
  }

  function measure(sent, service, here) {
    if (!Number.isFinite(service) || here < sent) return;
    const delay = (here - sent) / 2;
    if (!measured || delay < measured.delay + (here - measured.here) * 0.00005) {
      measured = { offset: service + delay - here, delay, here };
    }
  }

  const serviceTime = () => nowHere() + (measured?.offset ?? 0);

  function target() {
    if (!state.now) return null;
    const { now, queue } = state;
    const elapsed = now.playing ? Math.max(0, serviceTime() - now.at) / 1000 : 0;
    const duration = queue[now.index]?.duration ?? maximumTime;
    return { ...now, position: Math.min(duration, now.position + elapsed), queue };
  }

  function applyRemote(reason) {
    if (!state.connected || !state.listening || state.isHost || !visible() || !measured) return;
    const current = target();
    if (current) onRemotePlayback({ ...current, reason });
  }

  function arrange() {
    browser.clearTimeout(connectionTimer);
    if (!state.connected) return;
    const due = Math.min(nextPing, nextTime, lastHeard + 55_000);
    connectionTimer = browser.setTimeout(maintain, Math.max(0, due - nowHere()));
  }

  function maintain() {
    if (!visible()) return suspended();
    const here = nowHere();
    if (here >= lastHeard + 55_000) return lost("connection_lost");
    if (here >= nextPing) {
      send("ping");
      nextPing = here + 30_000;
    }
    if (here >= nextTime) {
      const id = ++nextTimeID;
      timeRequests.set(id, here);
      if (timeRequests.size > 4) timeRequests.delete(timeRequests.keys().next().value);
      send({ type: "time", id });
      nextTime = here + 60_000;
    }
    arrange();
  }

  function readPeople(message) {
    if (!personID(message.host) || typeof message.open !== "boolean" ||
        !Array.isArray(message.people)) return null;
    const list = message.people.slice(0, 100).filter((person) => person && personID(person.id) && typeof person.here === "boolean")
      .map((person) => ({ id: person.id, name: line(person.name, 40), here: person.here, listens: person.listens !== false }));
    return { open: message.open, people: list, host: message.host, isHost: message.host === myID };
  }

  function becameHost(wasHost) {
    if (!state.isHost || wasHost) return;
    const current = target();
    if (!draft && current) draft = { ...current, playing: state.listening && current.playing };
    if (draft) publishNow(true);
    onNotice("became_host");
  }

  function welcome(message, here) {
    if (message.v !== 1 || !personID(message.you) || !isKey(message.key) ||
        message.room?.code !== room.code || !Number.isFinite(message.time)) return;
    const queue = readQueue(message.room.queue);
    if (!queue) return;
    myID = message.you;
    const people = readPeople(message.room);
    if (!people) return;
    const current = readNow(message.room.now, queue);
    if (message.room.now != null && !current) return;
    measure(helloSent, message.time, here);
    retryDelay = 750;
    nextPing = here + 30_000;
    nextTime = here;
    room.key = message.key;
    hostID = message.room.host;
    const wasHost = state.isHost && state.connected;
    state = { ...state, ...people, queue, now: current, connected: true, status: "connected" };
    remember();
    emit();
    becameHost(wasHost);
    applyRemote("welcome");
    maintain();
  }

  function hostRequest(message) {
    const request = checkedAsk(message);
    if (!request) return null;
    const from = request.do === "move" ? request.from : request.index;
    if (request.do !== "jump" && request.do !== "remove" && request.do !== "move") return request;
    if (state.queue[from]?.videoId !== request.videoId) return null;
    const slots = lastSent?.slots;
    if (!slots) return request;
    if (request.do === "move") {
      const to = slots[request.to];
      return to === undefined ? null : { ...request, from: slots[from], to };
    }
    return { ...request, index: slots[from] };
  }

  function receive(raw) {
    if (typeof raw !== "string" || raw.length > 180_000) return;
    const here = nowHere();
    if (raw === "pong") {
      lastHeard = here;
      return;
    }
    let message;
    try { message = JSON.parse(raw); } catch { return; }
    if (!message || typeof message !== "object") return;
    lastHeard = here;
    if (message.type === "closed") return fail("room_closed");
    if (message.type === "refused" || message.type === "error") {
      onNotice(line(message.code ?? message.reason ?? message.error, 80) || "room_refused");
      return;
    }
    if (message.type === "welcome" && !state.connected) return welcome(message, here);
    if (!state.connected) return;
    switch (message.type) {
      case "time": {
        const sent = timeRequests.get(message.id);
        if (sent !== undefined) {
          measure(sent, message.time, here);
          timeRequests.delete(message.id);
        }
        break;
      }
      case "people": {
        const people = readPeople(message);
        if (!people) break;
        const wasHost = state.isHost;
        if (hostID !== message.host) {
          hostID = message.host;
          draft = lastSent = null;
        }
        state = { ...state, ...people };
        emit();
        becameHost(wasHost);
        break;
      }
      case "now": {
        if (state.isHost) break;
        const queue = message.queue === undefined ? state.queue : readQueue(message.queue);
        const current = queue && readNow(message, queue);
        if (!current || (state.now && current.rev <= state.now.rev)) break;
        state = { ...state, queue, now: current };
        emit();
        applyRemote("now");
        break;
      }
      case "ask": {
        if (!state.isHost || !visible() || !state.open || !personID(message.by)) break;
        const request = hostRequest(message);
        if (request) onAsk({ ...request, by: message.by });
        break;
      }
    }
  }

  function snapshot(value) {
    if (!value || !validPosition(value.position) || typeof value.playing !== "boolean") return null;
    const window = queueWindow(value.queue ?? draft?.queue ?? state.queue, value.index);
    if (!window) return null;
    return { ...window, position: value.position, playing: value.playing };
  }

  function publish(value) {
    if (!state.connected || !state.isHost || !visible()) return false;
    const current = snapshot(value);
    if (!current) return false;
    draft = { ...current, playing: current.playing && state.listening };
    const remaining = pace - (nowHere() - (lastSent?.here ?? -Infinity));
    if (remaining <= 0) publishNow();
    else if (publishTimer === undefined) publishTimer = browser.setTimeout(publishNow, remaining);
    return true;
  }

  function publishNow(force = false) {
    browser.clearTimeout(publishTimer);
    publishTimer = undefined;
    if (!draft || !state.connected || !state.isHost || !measured) return;
    const here = nowHere();
    const at = Math.round(serviceTime());
    const queueSignature = JSON.stringify(draft.queue);
    const changedQueue = queueSignature !== lastSent?.queueSignature;
    const expected = lastSent ? lastSent.position + (lastSent.playing ? (here - lastSent.here) / 1000 : 0) : 0;
    if (!force && !changedQueue && lastSent?.index === draft.index && lastSent.playing === draft.playing &&
        Math.abs(draft.position - expected) < 0.20) return;
    const { queue, index, position, playing } = draft;
    if (!send({ type: "now", index, position, playing, at, ...(changedQueue ? { queue } : {}) })) return;
    lastSent = { here, index, position, playing, queueSignature, slots: draft.slots ?? lastSent?.slots };
    state = { ...state, queue, now: { rev: (state.now?.rev ?? 0) + 1, index, videoId: queue[index].videoId, position, playing, at } };
    emit();
  }

  function ask(value) {
    if (!state.connected || state.isHost || !state.open || !visible() || nowHere() - lastAsk < pace) return false;
    const request = checkedAsk(value);
    if (!request || !send({ type: "ask", ...request })) return false;
    lastAsk = nowHere();
    return true;
  }

  function setOpen(open) {
    return state.connected && state.isHost && visible() && typeof open === "boolean" && send({ type: "settings", open });
  }

  function setListening(listening) {
    if (typeof listening !== "boolean" || !state.connected || (listening && !visible())) return false;
    state = { ...state, listening };
    send({ type: "listens", listens: listening });
    if (!listening) {
      if (state.isHost) pauseHost();
      onSuspend("silent");
    }
    emit();
    if (listening) applyRemote("consent");
    return true;
  }

  function pauseHost() {
    const current = snapshot(getPlayback()) ?? target();
    if (!current) return;
    draft = { queue: current.queue, index: current.index, position: boundedPosition(current.position),
      slots: current.slots ?? lastSent?.slots, playing: false };
    publishNow(true);
  }

  function suspended() {
    if (!room || !socket) return;
    if (state.connected && state.isHost) pauseHost();
    lost("page_hidden");
  }

  function visibility() {
    if (visible()) resume();
    else suspended();
  }

  function onOffline() { if (room && socket) lost("connection_lost"); }

  function dispose() {
    disposed = true;
    page.removeEventListener("visibilitychange", visibility);
    browser.removeEventListener("pagehide", suspended);
    browser.removeEventListener("pageshow", visibility);
    browser.removeEventListener("online", visibility);
    browser.removeEventListener("offline", onOffline);
    disconnect();
  }

  page.addEventListener("visibilitychange", visibility);
  browser.addEventListener("pagehide", suspended);
  browser.addEventListener("pageshow", visibility);
  browser.addEventListener("online", visibility);
  browser.addEventListener("offline", onOffline);
  return { open, join, resume, leave, close, publish, ask, setOpen, setListening, markReady: () => applyRemote("ready"), view, dispose };
}
