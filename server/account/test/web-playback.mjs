import assert from "node:assert/strict";
import { setImmediate } from "node:timers/promises";
import { test } from "node:test";
import { createYouTubePlayback } from "../public/web-playback.js";

const first = { videoId: "Synthetic01", title: "Generated Tones" };
const second = { videoId: "Synthetic02", title: "Generated Speech" };

function fixture(t) {
  const window = Object.assign(new EventTarget(), { location: new URL("https://onda.test/player") });
  const document = Object.assign(new EventTarget(), {
    defaultView: window,
    hidden: false,
    visibilityState: "visible",
    createElement(tag) {
      assert.equal(tag, "iframe");
      return { removed: false, remove() { this.removed = true; } };
    },
  });
  const mount = {
    ownerDocument: document, frame: null, replacements: 0,
    replaceChildren(frame) {
      this.frame = frame;
      this.replacements += 1;
    },
  };
  const commands = [];
  let player;
  let sdkLoads = 0;
  class Player {
    constructor(frame, { events }) {
      this.events = events;
      this.videoId = new URL(frame.src).pathname.split("/").at(-1);
      this.currentTime = 0;
      player = this;
    }
    cueVideoById(item) { this.choose("cue", item); }
    loadVideoById(item) { this.choose("load", item); }
    choose(operation, item) {
      this.videoId = item.videoId;
      this.currentTime = item.startSeconds;
      commands.push([operation, item]);
    }
    playVideo() { commands.push(["play"]); }
    pauseVideo() { commands.push(["pause"]); }
    seekTo(value) {
      this.currentTime = value;
      commands.push(["seek", value]);
    }
    getCurrentTime() { return this.currentTime; }
    getDuration() { return 120; }
    getVideoData() { return { video_id: this.videoId }; }
    emit(name, data) { this.events[name]({ target: this, data }); }
    destroy() { commands.push(["destroy"]); }
  }
  const ended = [];
  const playback = createYouTubePlayback({
    mount, onEnded: (track) => ended.push(track),
    loadAPI: async () => { sdkLoads += 1; return { Player }; },
  });
  t.after(() => playback.destroy());
  return {
    document, window, mount, playback, commands, ended, get player() { return player; },
    get sdkLoads() { return sdkLoads; },
    hide(hidden) {
      document.hidden = hidden;
      document.visibilityState = hidden ? "hidden" : "visible";
      document.dispatchEvent(new Event("visibilitychange"));
    },
  };
}

test("the visible iframe is lazy, keeps the standard controls and does not play without a gesture", async (t) => {
  const f = fixture(t);
  assert.equal(f.sdkLoads, 0);
  assert.equal(f.playback.state().status, "idle");
  f.hide(true);
  f.playback.select(first, { autoplay: true, userGesture: true, start: 17 });
  await setImmediate();
  assert.equal(f.sdkLoads, 0);
  assert.equal(f.mount.frame, null);

  f.hide(false);
  await setImmediate();
  assert.equal(f.sdkLoads, 1);
  const { frame } = f.mount;
  const video = new URL(frame.src);
  assert.equal(video.origin + video.pathname, "https://www.youtube.com/embed/Synthetic01");
  assert.equal(video.searchParams.get("origin"), "https://onda.test");
  assert.equal(video.searchParams.get("playsinline"), "1");
  assert.equal(video.searchParams.get("controls"), "1");
  assert.equal(video.searchParams.get("autoplay"), "0");
  assert.equal(frame.referrerPolicy, "strict-origin-when-cross-origin");
  f.player.emit("onReady");
  assert.deepEqual(f.commands, [["cue", { videoId: first.videoId, startSeconds: 17 }]]);
  f.player.emit("onStateChange", 5);
  assert.equal(f.playback.play(), false);
  assert.equal(f.playback.state().needsGesture, true);
  assert.equal(f.playback.state().playing, false);
});

test("an offscreen or too small mount cannot load or start the embed", async (t) => {
  const f = fixture(t);
  f.window.innerWidth = 400;
  f.window.innerHeight = 600;
  let box = { width: 320, height: 300, left: 40, right: 360, top: 480, bottom: 780 };
  f.mount.getBoundingClientRect = () => box;
  f.playback.select(first, { autoplay: true, userGesture: true });
  await setImmediate();
  assert.equal(f.sdkLoads, 0);
  assert.equal(f.playback.play({ userGesture: true }), false);
  box = { width: 320, height: 180, left: 40, right: 360, top: 80, bottom: 260 };
  assert.equal(f.playback.play({ userGesture: true }), false);
  box = { width: 320, height: 300, left: 40, right: 360, top: 80, bottom: 380 };
  assert.equal(f.playback.play({ userGesture: true }), true);
  await setImmediate();
  f.player.emit("onReady");
  assert.equal(f.sdkLoads, 1);
  assert.deepEqual(f.commands, [["load", { videoId: first.videoId, startSeconds: 0 }]]);
});

test("an explicit decision enables playback and continuous queueing in one iframe", async (t) => {
  const f = fixture(t);
  f.playback.select(first, { autoplay: true, userGesture: true });
  await setImmediate();
  f.player.emit("onReady");
  assert.deepEqual(f.commands[0], ["load", { videoId: first.videoId, startSeconds: 0 }]);
  f.player.emit("onStateChange", 1);
  assert.equal(f.playback.state().playing, true);
  f.playback.seek(160);
  assert.deepEqual(f.commands.at(-1), ["seek", 120]);
  assert.equal(f.playback.state().position, 120);
  f.player.emit("onStateChange", 0);
  f.player.emit("onStateChange", 0);
  assert.deepEqual(f.ended, [first]);
  f.playback.select(second, { autoplay: true, start: 45 });
  assert.deepEqual(f.commands.at(-1), ["load", { videoId: second.videoId, startSeconds: 45 }]);
  assert.equal(f.mount.replacements, 1);
  f.player.emit("onStateChange", 1);
  f.hide(true);
  assert.deepEqual(f.commands.at(-1), ["pause"]);
  assert.equal(f.playback.state().needsGesture, true);
  f.hide(false);
  assert.equal(f.playback.play(), false);
  assert.equal(f.playback.play({ userGesture: true }), true);
  assert.deepEqual(f.commands.at(-1), ["play"]);
  f.playback.destroy();
  assert.equal(f.mount.frame.removed, true);
  assert.deepEqual(f.commands.at(-1), ["destroy"]);
  f.hide(true);
  assert.deepEqual(f.commands.at(-1), ["destroy"]);
});

test("a cue can be moved without starting it, and embed errors and autoplay denial are exposed", async (t) => {
  const f = fixture(t);
  f.playback.select(first);
  await setImmediate();
  f.player.emit("onReady");
  f.player.emit("onStateChange", 5);
  assert.equal(f.playback.seek(15), true);
  assert.deepEqual(f.commands.at(-1), ["cue", { videoId: first.videoId, startSeconds: 15 }]);
  assert.equal(f.playback.play({ userGesture: true }), true);
  f.player.emit("onAutoplayBlocked");
  assert.equal(f.playback.state().needsGesture, true);
  assert.equal(f.playback.state().status, "ready");
  f.player.emit("onError", 150);
  assert.equal(f.playback.state().error, "video_not_embeddable");
  assert.equal(f.playback.state().status, "error");
  assert.equal(f.playback.select(null), false);
  assert.equal(f.playback.state().status, "idle");
  assert.equal(f.mount.frame.removed, true);
});

test("a late SDK callback cannot mount an iframe after the player was disposed", async () => {
  let finish;
  const window = Object.assign(new EventTarget(), { location: new URL("https://onda.test/player") });
  const document = Object.assign(new EventTarget(), { defaultView: window, visibilityState: "visible" });
  const playback = createYouTubePlayback({
    mount: { ownerDocument: document, replaceChildren() { assert.fail("disposed adapter must not mount"); } },
    loadAPI: () => new Promise((resolve) => { finish = resolve; }),
  });
  playback.select(first);
  await setImmediate();
  playback.destroy();
  finish({ Player: class { constructor() { assert.fail("late SDK reply must be ignored"); } } });
  await setImmediate();
  assert.equal(playback.state().playing, false);
});
