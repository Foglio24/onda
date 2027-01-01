// The official, visible YouTube player owns decoding and playback. All times are in seconds.
const videoIdPattern = /^[A-Za-z0-9_-]{11}$/;
const youtube = "https://www.youtube.com";
const sdkLoads = new WeakMap();
const capabilities = Object.freeze({ seek: true, rate: false });
const errorCodes = {
  2: "invalid_video",
  5: "video_unsupported",
  100: "video_unavailable",
  101: "video_not_embeddable",
  150: "video_not_embeddable",
  153: "player_identification_required",
};

function loadYouTubeAPI(document) {
  const window = document.defaultView;
  if (typeof window.YT?.Player === "function") return Promise.resolve(window.YT);
  if (sdkLoads.has(document)) return sdkLoads.get(document);
  const loading = new Promise((resolve, reject) => {
    const script = document.createElement("script");
    const previous = window.onYouTubeIframeAPIReady;
    const timer = setTimeout(() => finish(new Error("YouTube player timed out")), 15_000);
    function finish(error) {
      clearTimeout(timer);
      if (window.onYouTubeIframeAPIReady === ready) window.onYouTubeIframeAPIReady = previous;
      if (error) {
        script.remove();
        reject(error);
      } else {
        resolve(window.YT);
      }
    }
    function ready() {
      try {
        if (typeof previous === "function") previous();
      } finally {
        finish(typeof window.YT?.Player === "function" ? null : new Error("YouTube player unavailable"));
      }
    }
    window.onYouTubeIframeAPIReady = ready;
    script.src = youtube + "/iframe_api";
    script.async = true;
    script.onerror = () => finish(new Error("YouTube player unavailable"));
    document.head.append(script);
  });
  sdkLoads.set(document, loading);
  loading.catch(() => sdkLoads.delete(document));
  return loading;
}

function seconds(value, fallback = 0) {
  return Number.isFinite(value) && value >= 0 ? value : fallback;
}

export function createYouTubePlayback({ mount, onChange = () => {}, onEnded = () => {}, loadAPI = loadYouTubeAPI }) {
  const document = mount.ownerDocument;
  const window = document.defaultView;
  let player = null;
  let frame = null;
  let loading = null;
  let ready = false;
  let disposed = false;
  let track = null;
  let status = "idle";
  let error = null;
  let granted = false;
  let wantsPlay = false;
  let needsGesture = false;
  let startAt = 0;
  let ticker = null;
  let readyTimer = null;
  let ended = false;

  function visible() {
    if (document.hidden || document.visibilityState === "hidden" || mount.hidden || mount.isConnected === false ||
        (window.getComputedStyle && window.getComputedStyle(mount).visibility !== "visible")) return false;
    const box = mount.getBoundingClientRect?.();
    if (!box || !Number.isFinite(window.innerHeight)) return true;
    if (box.width < 200 || box.height < 200) return false;
    const viewport = window.visualViewport;
    const left = viewport?.offsetLeft ?? 0;
    const top = viewport?.offsetTop ?? 0;
    const width = Math.min(box.right, left + (viewport?.width ?? window.innerWidth)) - Math.max(box.left, left);
    const height = Math.min(box.bottom, top + (viewport?.height ?? window.innerHeight)) - Math.max(box.top, top);
    // The embedded player must be visible before the application starts playback.
    return Math.max(0, width) * Math.max(0, height) > box.width * box.height / 2;
  }

  function onSelectedVideo() {
    if (!ready || !track) return false;
    const currentId = player.getVideoData?.()?.video_id;
    return !currentId || currentId === track.videoId;
  }

  function state() {
    const current = onSelectedVideo() && status !== "loading" && status !== "error";
    return {
      track, status, error, needsGesture, playing: status === "playing",
      position: current ? seconds(player.getCurrentTime?.(), startAt) : startAt,
      duration: current ? seconds(player.getDuration?.()) : 0,
      capabilities,
    };
  }

  function notify() {
    if (disposed) return;
    if (status === "playing" && visible()) {
      ticker ??= setInterval(() => {
        if (visible()) onChange(state());
        else stopForVisibility();
      }, 500);
    } else {
      clearInterval(ticker);
      ticker = null;
    }
    onChange(state());
  }

  function applySelection() {
    if (!ready || !videoIdPattern.test(track?.videoId ?? "")) return;
    const item = { videoId: track.videoId, startSeconds: startAt };
    if (wantsPlay && granted && visible()) player.loadVideoById(item);
    else player.cueVideoById(item);
  }

  function onReady(event) {
    if (disposed || event.target !== player) return;
    clearTimeout(readyTimer);
    ready = true;
    applySelection();
    notify();
  }

  function onPlayerState(event) {
    if (disposed || event.target !== player || !onSelectedVideo() || status === "error") return;
    switch (event.data) {
      case -1:
        // The iframe can go through unstarted while loading a different video.
        return;
      case 0:
        if (ended || status === "loading" || status === "ready") return;
        ended = true;
        wantsPlay = false;
        status = "ended";
        notify();
        onEnded(track);
        return;
      case 1:
        if (!visible()) {
          stopForVisibility();
          return;
        }
        // Also recognize play pressed directly in YouTube's controls.
        granted = true;
        wantsPlay = true;
        needsGesture = false;
        ended = false;
        status = "playing";
        break;
      case 2:
        wantsPlay = false;
        status = "paused";
        break;
      case 3:
        status = "buffering";
        break;
      case 5:
        status = "ready";
        break;
      default:
        return;
    }
    notify();
  }

  function onBlocked(event) {
    if (disposed || event.target !== player || !onSelectedVideo() || status === "error") return;
    granted = false;
    wantsPlay = false;
    needsGesture = true;
    status = "ready";
    notify();
  }

  function onError(event) {
    if (disposed || event.target !== player || !track) return;
    clearTimeout(readyTimer);
    if (!ready) retirePlayer();
    wantsPlay = false;
    needsGesture = false;
    error = errorCodes[event.data] ?? "youtube_player_unavailable";
    status = "error";
    notify();
  }

  function retirePlayer() {
    clearTimeout(readyTimer);
    const previous = player;
    player = null;
    ready = false;
    previous?.destroy();
    frame?.remove();
    frame = null;
  }

  function playerUnavailable() {
    if (disposed || !videoIdPattern.test(track?.videoId ?? "")) return;
    retirePlayer();
    wantsPlay = false;
    status = "error";
    error = "youtube_player_unavailable";
    notify();
  }

  function init() {
    if (disposed || player || loading || !visible() || !videoIdPattern.test(track?.videoId ?? "")) return;
    loading = Promise.resolve().then(() => !disposed && visible() ? loadAPI(document) : null).then((api) => {
      if (!api || disposed || !visible() || !videoIdPattern.test(track?.videoId ?? "")) return;
      const url = new URL("/embed/" + track.videoId, youtube);
      url.search = new URLSearchParams({
        origin: window.location.origin, enablejsapi: "1", controls: "1", playsinline: "1", autoplay: "0",
      });
      frame = document.createElement("iframe");
      frame.className = "youtube-player-frame";
      frame.title = track.title || "YouTube";
      frame.width = "100%";
      frame.height = "360";
      frame.allow = "autoplay; encrypted-media; fullscreen";
      frame.allowFullscreen = true;
      frame.referrerPolicy = "strict-origin-when-cross-origin";
      frame.src = url.href;
      mount.replaceChildren(frame);
      player = new api.Player(frame, {
        events: { onReady, onStateChange: onPlayerState, onAutoplayBlocked: onBlocked, onError },
      });
      readyTimer = setTimeout(playerUnavailable, 15_000);
    }).catch(playerUnavailable).finally(() => { loading = null; });
  }

  function select(selection, { autoplay = false, start = 0, userGesture = false } = {}) {
    if (disposed) return false;
    track = selection ?? null;
    ended = false;
    startAt = seconds(start);
    error = null;
    if (userGesture && visible()) granted = true;
    wantsPlay = autoplay && granted && visible();
    needsGesture = !granted;
    status = track ? "loading" : "idle";
    if (!videoIdPattern.test(track?.videoId ?? "")) {
      wantsPlay = false;
      retirePlayer();
      if (track) {
        status = "error";
        error = "invalid_video";
      }
      notify();
      return false;
    }
    if (frame) frame.title = track.title || "YouTube";
    notify();
    if (ready) applySelection();
    else init();
    return true;
  }

  function play({ userGesture = false } = {}) {
    if (disposed || !videoIdPattern.test(track?.videoId ?? "") || !visible()) return false;
    if (userGesture) granted = true;
    if (!granted) {
      needsGesture = true;
      notify();
      return false;
    }
    needsGesture = false;
    wantsPlay = true;
    if (ready) {
      if (status === "error" || status === "loading") {
        error = null;
        status = "loading";
        applySelection();
      } else {
        player.playVideo();
      }
    } else {
      error = null;
      status = "loading";
      init();
    }
    notify();
    return true;
  }

  function pause() {
    if (disposed) return;
    wantsPlay = false;
    if (ready && track) player.pauseVideo();
    if (["playing", "buffering"].includes(status)) status = "paused";
    notify();
  }

  function seek(value) {
    if (disposed || !videoIdPattern.test(track?.videoId ?? "") || !Number.isFinite(value)) return false;
    const duration = state().duration;
    startAt = Math.max(0, duration ? Math.min(value, duration) : value);
    if (ready && visible() && status !== "error") {
      if (["playing", "paused", "buffering"].includes(status)) player.seekTo(startAt, true);
      else applySelection(); // Cueing at a position doesn't make an unplayed video start.
    }
    notify();
    return true;
  }

  function stopForVisibility() {
    if (!track || disposed) return;
    granted = false;
    needsGesture = true;
    pause();
  }

  function onVisibilityChange() {
    if (visible()) init();
    else stopForVisibility();
  }

  function destroy() {
    if (disposed) return;
    disposed = true;
    clearInterval(ticker);
    document.removeEventListener("visibilitychange", onVisibilityChange);
    window.removeEventListener("pagehide", stopForVisibility);
    retirePlayer();
  }

  document.addEventListener("visibilitychange", onVisibilityChange);
  window.addEventListener("pagehide", stopForVisibility);
  return { select, play, pause, seek, state, destroy };
}
