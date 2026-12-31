import assert from "node:assert/strict";
import { test } from "node:test";
import { createWebJam } from "../public/web-jam.js";

const code = "DEMA23";
const key = "generated-local-key";
const tracks = [
  { videoId: "DemoMusic01", title: "Generated first", artists: ["Fixture"], duration: 180 },
  { videoId: "DemoMusic02", title: "Generated second", artists: ["Fixture"], duration: 190 },
];
const epoch = 1_800_000_000_000;
const member = (id, name, listens = true) => ({ id, name, here: true, ...(listens ? {} : { listens: false }) });
const anchor = (fields = {}) => ({ index: 0, videoId: tracks[0].videoId, position: 12, playing: true, at: epoch, rev: 1, ...fields });

function rig(options = {}, saved = new Map()) {
  let here = 0;
  let nextTimer = 0;
  const timers = new Map();
  const sockets = [];
  const requests = [];
  const remote = [];
  const asked = [];
  const notices = [];
  const suspended = [];
  const changes = [];

  class TestSocket extends EventTarget {
    readyState = 0;
    sent = [];
    constructor(url) {
      super();
      this.url = url;
      sockets.push(this);
    }
    open() {
      this.readyState = 1;
      this.dispatchEvent(new Event("open"));
    }
    close(code = 1000) {
      this.readyState = 3;
      this.dispatchEvent(Object.assign(new Event("close"), { code }));
    }
    send(text) {
      assert.equal(this.readyState, 1);
      this.sent.push(text === "ping" ? text : JSON.parse(text));
    }
    receive(message) {
      this.dispatchEvent(Object.assign(new Event("message"), { data: typeof message === "string" ? message : JSON.stringify(message) }));
    }
  }

  const browser = Object.assign(new EventTarget(), {
    location: { origin: "https://account.example" },
    document: Object.assign(new EventTarget(), { visibilityState: "visible" }),
    navigator: { onLine: true },
    performance: { now: () => here },
    sessionStorage: {
      getItem: (name) => saved.get(name),
      setItem: (name, value) => saved.set(name, value),
      removeItem: (name) => saved.delete(name),
    },
    fetch: async (url, init) => {
      requests.push({ url, method: init?.method ?? "GET" });
      return options.response?.(url) ?? {
        ok: true, json: async () => url === "/v1/rooms" ? { code, key } : { full: false },
      };
    },
    WebSocket: TestSocket,
    setTimeout: (callback, delay) => {
      const id = ++nextTimer;
      timers.set(id, { callback, at: here + delay });
      return id;
    },
    clearTimeout: (id) => timers.delete(id),
  });

  function advance(elapsed) {
    const end = here + elapsed;
    while (true) {
      const next = [...timers.entries()].sort((a, b) => a[1].at - b[1].at)[0];
      if (!next || next[1].at > end) break;
      const [id, timer] = next;
      timers.delete(id);
      here = timer.at;
      timer.callback();
    }
    here = end;
  }

  function show(visibilityState) {
    browser.document.visibilityState = visibilityState;
    browser.document.dispatchEvent(new Event("visibilitychange"));
  }

  function welcome({ you = 2, host = 1, now = anchor(), queue = tracks } = {}) {
    const connection = sockets.at(-1);
    connection.receive({
      type: "welcome", v: 1, you, key, time: epoch + here,
      room: { code, host, open: true, people: [member(1, "Host"), member(2, "Guest", false)], now, queue },
    });
  }

  const jam = createWebJam({
    onChange: (value) => changes.push(value),
    onRemotePlayback: (value) => remote.push(value),
    onAsk: (value) => asked.push(value),
    onNotice: (value) => notices.push(value),
    onSuspend: (value) => suspended.push(value),
    getPlayback: options.getPlayback,
  }, browser);
  return { jam, browser, sockets, requests, remote, asked, notices, suspended, changes, saved, advance, show, welcome };
}

test("a host opens from its original queue and sends v1 playback state", async () => {
  const { jam, sockets, requests, welcome } = rig();
  assert.deepEqual(await jam.open({ name: "Host", queue: tracks, index: 1, position: 7, playing: true }), {
    code, link: "https://account.example/r/DEMA23",
  });
  assert.deepEqual(requests, [{ url: "/v1/rooms", method: "POST" }]);
  assert.equal(sockets[0].url, "wss://account.example/v1/rooms/DEMA23/socket");
  sockets[0].open();
  assert.deepEqual(sockets[0].sent[0], { type: "hello", v: 1, name: "Host", key, listens: true });
  welcome({ you: 1, now: null, queue: [] });
  assert.deepEqual(sockets[0].sent.find((event) => event.type === "now"), {
    type: "now", index: 1, position: 7, playing: true, at: epoch, queue: tracks,
  });
  assert.equal(jam.view().isHost, true);
  assert(!JSON.stringify(jam.view()).includes(key));
});

test("a guest remains silent until consenting, and ignores stale or mismatched playback", async () => {
  const { jam, sockets, remote, advance, welcome } = rig();
  assert.equal(await jam.join(code, { name: "Guest" }), true);
  sockets[0].open();
  assert.deepEqual(sockets[0].sent[0], { type: "hello", v: 1, name: "Guest", listens: false });
  welcome();
  jam.markReady();
  assert.equal(remote.length, 0);
  advance(1200);
  assert(jam.setListening(true));
  assert.equal(remote.length, 1);
  assert.equal(remote[0].position, 13.2);
  sockets[0].receive({ type: "now", ...anchor({ rev: 1, position: 1 }) });
  sockets[0].receive({ type: "now", ...anchor({ rev: 2, videoId: tracks[1].videoId }) });
  assert.equal(remote.length, 1);
  sockets[0].receive({ type: "now", ...anchor({ rev: 3, index: 1, videoId: tracks[1].videoId, position: 4, playing: false }) });
  assert.equal(remote.at(-1).videoId, tracks[1].videoId);
  assert.equal(remote.at(-1).position, 4);
  assert.equal(remote.at(-1).playing, false);
});

test("allowlisted guest actions reach a host and attempts to open a URL are ignored", async () => {
  const { jam, sockets, asked, welcome } = rig();
  await jam.open({ queue: tracks, index: 0, position: 0 });
  sockets[0].open();
  welcome({ you: 1 });
  sockets[0].receive({ type: "ask", do: "openURL", url: "https://example.test", by: 2 });
  sockets[0].receive({ type: "ask", do: "jump", index: 1, videoId: "invalid", by: 2 });
  sockets[0].receive({ type: "ask", do: "seek", position: 50, by: 2 });
  assert.deepEqual(asked, [{ do: "seek", position: 50, by: 2 }]);
  assert.equal(jam.ask({ do: "next" }), false);
  assert.equal(jam.setOpen(false), true);
  assert.deepEqual(sockets[0].sent.at(-1), { type: "settings", open: false });
  sockets[0].receive({ type: "people", host: 1, open: false, people: [member(1, "Host"), member(2, "Guest")] });
  sockets[0].receive({ type: "ask", do: "next", by: 2 });
  assert.equal(asked.length, 1);
});

test("a guest cannot ask for arbitrary operations or edit a closed room", async () => {
  const { jam, sockets, notices, welcome, advance } = rig();
  await jam.join(code);
  const connection = sockets[0];
  connection.open();
  welcome();
  assert.equal(jam.publish({ index: 0, position: 4, playing: true }), false);
  assert.equal(jam.ask({ do: "openURL" }), false);
  assert.equal(jam.ask({ do: "jump", index: 0, videoId: tracks[0].videoId }), true);
  assert.deepEqual(connection.sent.at(-1), { type: "ask", do: "jump", index: 0, videoId: tracks[0].videoId });
  assert.equal(jam.ask({ do: "next" }), false);
  advance(300);
  connection.receive({ type: "error", code: "host_away" });
  assert.equal(notices.at(-1), "host_away");
  connection.receive({ type: "people", host: 1, open: false, people: [member(1, "Host"), member(2, "Guest")] });
  assert.equal(jam.ask({ do: "next" }), false);
});

test("a hidden host announces pause before disconnecting and returns silent", async () => {
  const rigged = rig({ getPlayback: () => ({ queue: tracks, index: 0, position: 32, playing: true }) });
  const { jam, sockets, welcome, show, suspended } = rigged;
  await jam.open({ queue: tracks, index: 0, position: 7, playing: true });
  const first = sockets[0];
  first.open();
  welcome({ you: 1 });
  show("hidden");
  assert.equal(first.sent.at(-1).type, "now");
  assert.equal(first.sent.at(-1).playing, false);
  assert.equal(first.sent.at(-1).position, 32);
  assert.equal(first.readyState, 3);
  assert.equal(suspended.at(-1), "page_hidden");
  assert.equal(jam.view().listening, false);
  assert.equal(jam.setListening(true), false);
  show("visible");
  const second = sockets[1];
  second.open();
  assert.deepEqual(second.sent[0], { type: "hello", v: 1, name: "", key, listens: false });
  welcome({ you: 1, now: anchor({ position: 32, playing: false }) });
  assert.equal(jam.view().connected, true);
  assert.equal(jam.view().listening, false);
});

test("promotion of a silent guest publishes a paused clock, with no audio request", async () => {
  const { jam, sockets, remote, notices, welcome } = rig();
  await jam.join(code);
  const connection = sockets[0];
  connection.open();
  welcome();
  connection.receive({ type: "people", host: 2, open: true, people: [member(2, "Guest", false)] });
  assert.equal(jam.view().isHost, true);
  assert.equal(connection.sent.find((event) => event.type === "now").playing, false);
  assert.equal(remote.length, 0);
  assert.equal(notices.at(-1), "became_host");
});

test("tab reload restores only its room membership, and server closure never reconnects", async () => {
  const first = rig();
  await first.jam.join(code);
  first.sockets[0].open();
  first.welcome();
  first.jam.setListening(true);
  first.jam.dispose();
  const reloaded = rig({}, first.saved);
  assert.equal(reloaded.jam.resume(), true);
  assert.equal(reloaded.requests.length, 0);
  const connection = reloaded.sockets[0];
  connection.open();
  assert.deepEqual(connection.sent[0], { type: "hello", v: 1, name: "", key, listens: false });
  reloaded.welcome();
  connection.receive({ type: "closed", reason: "host" });
  reloaded.advance(90_000);
  assert.equal(reloaded.sockets.length, 1);
  assert.equal(reloaded.jam.view().status, "closed");
  assert.equal(first.saved.size, 0);
});

test("invalid and unavailable invitations do not open a WebSocket", async () => {
  const { jam, notices, sockets, requests } = rig({ response: () => ({ ok: false, status: 404 }) });
  assert.equal(await jam.join("https://example.test/"), false);
  assert.equal(await jam.join(code), false);
  assert.deepEqual(notices, ["invalid_code", "room_not_found"]);
  assert.equal(requests.length, 1);
  assert.equal(sockets.length, 0);
});

test("host publishing coalesces rapid updates, sends queue edits and keeps timing in range", async () => {
  const { jam, sockets, advance, welcome } = rig();
  await jam.open({ queue: tracks, index: 0, position: 0, playing: true });
  const connection = sockets[0];
  connection.open();
  welcome({ you: 1 });
  const updates = () => connection.sent.filter((event) => event.type === "now");
  assert.equal(updates().length, 1);
  for (let position = 1; position < 8; position++) {
    jam.publish({ queue: tracks, index: 0, position, playing: true });
  }
  assert.equal(updates().length, 1);
  advance(300);
  assert.equal(updates().length, 2);
  assert.equal(updates()[1].position, 7);
  assert.equal(updates()[1].queue, undefined);
  const reordered = [tracks[1], tracks[0]];
  jam.publish({ queue: reordered, index: 1, position: 7, playing: true });
  advance(300);
  assert.deepEqual(updates()[2].queue, reordered);
});

test("requests from the native queue window target the right items in a long web queue", async () => {
  const { jam, sockets, welcome, asked } = rig();
  const queue = Array.from({ length: 126 }, (_, index) => ({
    videoId: "Fixture" + String(index).padStart(4, "0"), title: "Generated track " + index, artists: [],
  }));
  await jam.open({ queue, index: 106, position: 0 });
  const connection = sockets[0];
  connection.open();
  welcome({ you: 1 });
  const shared = jam.view().queue;
  assert.equal(shared[0].videoId, queue[94].videoId);
  assert.equal(jam.view().now.index, 12);
  connection.receive({ type: "ask", do: "remove", index: 2, videoId: shared[2].videoId, by: 2 });
  connection.receive({ type: "ask", do: "move", from: 4, to: 8, videoId: shared[4].videoId, by: 2 });
  assert.equal(asked[0].index, 96);
  assert.equal(asked[1].from, 98);
  assert.equal(asked[1].to, 102);
});
