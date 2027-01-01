// Seaglass's website: the film, the highlights, the looks and the small demos. No libraries, no requests.
(() => {
  "use strict";

  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));
  const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");

  /** Runs `start` while `element` is on screen and the tab is showing, `stop` otherwise. */
  function whileVisible(element, start, stop) {
    let on = false;
    let visible = false;
    const update = () => {
      const should = visible && !document.hidden;
      if (should && !on) { on = true; start(); } else if (!should && on) { on = false; stop(); }
    };
    if (!("IntersectionObserver" in window)) { visible = true; update(); return; }
    new IntersectionObserver((entries) => { visible = entries[entries.length - 1].isIntersecting; update(); }, { rootMargin: "80px" }).observe(element);
    document.addEventListener("visibilitychange", update);
  }

  // ---- Navigation -------------------------------------------------------------------------------
  const nav = $(".nav");
  const lineup = $(".lineup");
  let scrollQueued = false;
  const onScroll = () => {
    if (scrollQueued) return;
    scrollQueued = true;
    requestAnimationFrame(() => {
      scrollQueued = false;
      nav.classList.toggle("scrolled", window.scrollY > 12);
      const shift = reduced.matches ? 0 : Math.min(Math.max(0, window.scrollY), 800);
      lineup.style.setProperty("--lift", `${-shift * 0.075}px`);
      lineup.style.setProperty("--drift", `${shift * 0.045}px`);
    });
  };
  window.addEventListener("scroll", onScroll, { passive: true });
  reduced.addEventListener("change", onScroll);
  onScroll();

  const burger = $("#burger");
  const links = $("#links");
  const closeMenu = () => { links.classList.remove("open"); burger.setAttribute("aria-expanded", "false"); };
  burger.addEventListener("click", () => {
    const open = links.classList.toggle("open");
    burger.setAttribute("aria-expanded", String(open));
  });
  links.addEventListener("click", (event) => { if (event.target.closest("a")) closeMenu(); });
  document.addEventListener("keydown", (event) => { if (event.key === "Escape") closeMenu(); });

  // ---- Reveal on scroll -------------------------------------------------------------------------
  const revealed = $$(".reveal");
  for (const group of $$(".bento, .facts")) {
    $$(".reveal", group).forEach((el, index) => el.style.setProperty("--d", `${(index % 3) * 90}ms`));
  }
  if (reduced.matches || !("IntersectionObserver" in window)) {
    revealed.forEach((el) => el.classList.add("in"));
  } else {
    const observer = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        entry.target.classList.add("in");
        observer.unobserve(entry.target);
      }
    }, { threshold: 0.12, rootMargin: "0px 0px -6% 0px" });
    revealed.forEach((el) => observer.observe(el));
  }

  // ---- The film: in a window over the page. Without it (an old browser), the links open the file. -----
  (function film() {
    const dialog = $("#film");
    const video = $("#filmVideo");
    if (!dialog || !dialog.showModal) return;
    for (const link of $$("[data-film]")) {
      link.addEventListener("click", (event) => {
        if (event.metaKey || event.ctrlKey || event.shiftKey) return;
        event.preventDefault();
        if (!video.getAttribute("src")) video.src = link.getAttribute("href");
        dialog.showModal();
        const started = video.play();
        if (started) started.catch(() => { /* the controls are there to start it */ });
      });
    }
    $("#filmClose").addEventListener("click", () => dialog.close());
    dialog.addEventListener("click", (event) => { if (event.target === dialog) dialog.close(); });
    dialog.addEventListener("close", () => video.pause());
  })();

  // ---- Highlights: cards that go by on their own until someone takes over ------------------------------
  (function highlights() {
    const gallery = $("#gallery");
    const bar = $("#dots");
    if (!gallery || !bar) return;
    const slides = $$(".slide", gallery);
    const play = $("#dotsPlay");
    const pauseLabel = play.getAttribute("aria-label");
    const direction = getComputedStyle(gallery).direction === "rtl" ? -1 : 1;
    const EACH = 6000;
    let active = 0;
    let playing = !reduced.matches;
    let frame = 0;
    let last = 0;
    let spent = 0;
    const dots = slides.map((slide, index) => {
      const dot = document.createElement("button");
      dot.type = "button";
      dot.setAttribute("aria-label", $("b", slide).textContent);
      dot.append(document.createElement("i"));
      dot.addEventListener("click", () => { setPlaying(false); go(index); });
      return dot;
    });
    $(".dots", bar).append(...dots);
    bar.hidden = false;
    const fill = () => dots[active].style.setProperty("--p", playing ? `${Math.min(1, spent / EACH) * 100}%` : "100%");
    function mark(index) {
      active = index;
      spent = 0;
      dots.forEach((dot, i) => dot.setAttribute("aria-current", String(i === index)));
      fill();
    }
    function go(index) {
      gallery.scrollTo({ left: slides[index].offsetLeft - slides[0].offsetLeft, behavior: reduced.matches ? "auto" : "smooth" });
      mark(index);
    }
    function setPlaying(on) {
      playing = on;
      play.classList.toggle("off", !on);
      play.setAttribute("aria-label", on ? pauseLabel : play.dataset.playLabel);
      spent = 0;
      fill();
    }
    for (const arrow of $$("[data-step]", bar)) {
      arrow.addEventListener("click", () => {
        setPlaying(false);
        go((active + Number(arrow.dataset.step) + slides.length) % slides.length);
      });
    }
    play.addEventListener("click", () => setPlaying(!playing));
    // Swiped, wheeled or moved by keyboard: it stops by itself, and the dots follow the card shown.
    for (const kind of ["pointerdown", "wheel", "keydown"]) gallery.addEventListener(kind, () => { if (playing) setPlaying(false); }, { passive: true });
    let settled = 0;
    gallery.addEventListener("scroll", () => {
      clearTimeout(settled);
      settled = setTimeout(() => {
        const left = gallery.scrollLeft + slides[0].offsetLeft;
        const atEnd = direction * gallery.scrollLeft + gallery.clientWidth >= gallery.scrollWidth - 4;
        const nearest = atEnd ? slides.length - 1 : slides.reduce((best, slide, i) =>
          (Math.abs(slide.offsetLeft - left) < Math.abs(slides[best].offsetLeft - left) ? i : best), 0);
        if (nearest !== active) mark(nearest);
      }, 160);
    }, { passive: true });
    const tick = (now) => {
      if (playing) {
        spent += Math.min(100, now - last);
        fill();
        if (spent >= EACH) go((active + 1) % slides.length);
      }
      last = now;
      frame = requestAnimationFrame(tick);
    };
    mark(0);
    setPlaying(playing);
    if (reduced.matches) return;
    whileVisible(gallery, () => { last = performance.now(); frame = requestAnimationFrame(tick); }, () => cancelAnimationFrame(frame));
  })();

  // ---- Looks ------------------------------------------------------------------------------------------
  (function looks() {
    const stage = $("#lookStage");
    const bar = $("#lookBar");
    if (!stage || !bar) return;
    const notes = {
      seaglass: $("#lookNote").dataset.seaglassNote,
      classic: $("#lookNote").dataset.classicNote,
      material: $("#lookNote").textContent,
    };
    const show = () => {
      for (const look of $$(".look", stage)) look.hidden = look.dataset.look !== stage.dataset.look || look.dataset.mode !== stage.dataset.mode;
      for (const button of $$("[data-set-look]", bar)) button.setAttribute("aria-pressed", String(button.dataset.setLook === stage.dataset.look));
      for (const button of $$("[data-set-mode]", bar)) button.setAttribute("aria-pressed", String(button.dataset.setMode === stage.dataset.mode));
      const note = notes[stage.dataset.look];
      if ($("#lookNote").textContent !== note) $("#lookNote").textContent = note;
    };
    bar.addEventListener("click", (event) => {
      const button = event.target.closest("button");
      if (!button) return;
      if (button.dataset.setLook) stage.dataset.look = button.dataset.setLook;
      if (button.dataset.setMode) stage.dataset.mode = button.dataset.setMode;
      show();
    });
    show();
    stage.classList.add("ready");
    bar.hidden = false;
  })();

  // ---- AutoMix: one song gliding into the next ----------------------------------------------
  (function autoMix() {
    const canvas = $("#mixCanvas");
    const readout = $("#mixReadout");
    if (!canvas || !canvas.getContext) return;
    const ctx = canvas.getContext("2d");
    let W = 960, H = 560, PLAY = 480;
    const BEAT_PX = 44, PX_PER_SECOND = 92;
    const BPM_A = 124, BPM_B = 128;
    const MIX_START = 4, MIX_END = 12, GLIDE_END = 10, CYCLE = 16;
    const LANE_A = { top: 44, bottom: 256 }, LANE_B = { top: 304, bottom: 516 };
    const smooth = (a, b, t) => { const x = Math.min(1, Math.max(0, (t - a) / (b - a))); return x * x * (3 - 2 * x); };
    const fract = (x) => x - Math.floor(x);
    const noise = (i) => fract(Math.sin(i * 12.9898) * 43758.5453);

    // Where each song is, in beats, 60 times a second: A's tempo glides from 124 to 128 BPM, B plays at its own.
    const STEP = 1 / 60;
    const count = Math.ceil(CYCLE / STEP) + 2;
    const posA = new Float32Array(count);
    let a = 0;
    for (let k = 0; k < count; k++) {
      posA[k] = a;
      a += (BPM_A / 60) * (1 + (BPM_B / BPM_A - 1) * smooth(MIX_START, GLIDE_END, k * STEP)) * STEP;
    }
    const beatsB = (t) => (BPM_B / 60) * (t - MIX_START);
    const alignment = fract(posA[Math.round(GLIDE_END / STEP)]) - fract(beatsB(GLIDE_END)); // B's beats land on A's
    const posB = (t) => beatsB(t) + alignment + (alignment < 0 ? 1 : 0);
    const endOfA = posA[Math.round(MIX_END / STEP)];

    /** A drum-like envelope: a hit on every beat, hats between, a swell every bar. */
    function wave(beat, seed) {
      const phase = fract(beat);
      const kick = Math.exp(-phase * 7);
      const hat = Math.exp(-fract(beat * 2 + 0.5) * 11) * 0.32;
      const swell = 0.62 + 0.24 * Math.sin(beat * 0.8 + seed);
      const grain = 0.82 + 0.18 * noise(Math.floor(beat * 8) + seed * 100);
      return Math.min(1, (0.2 + 0.7 * kick + hat) * swell * grain);
    }

    let scale = 1;
    function resize() {
      const width = canvas.getBoundingClientRect().width || 960;
      // On a narrow screen it is drawn larger and taller, so the waveforms stay readable.
      const narrow = width < 560;
      W = narrow ? 600 : 960;
      H = narrow ? 720 : 560;
      PLAY = W / 2;
      LANE_A.bottom = H / 2 - 24;
      LANE_B.top = H / 2 + 24;
      LANE_B.bottom = H - 44;
      const ratio = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.round(width * ratio);
      canvas.height = Math.round((width * ratio * H) / W);
      scale = canvas.width / W;
    }

    function lane(position, lanePos, color, gainAt, exists) {
      const middle = (lanePos.top + lanePos.bottom) / 2;
      const half = (lanePos.bottom - lanePos.top) / 2;
      ctx.lineWidth = 1;
      for (let x = 0; x < W; x += 6) {
        const beat = position + (x - PLAY) / BEAT_PX;
        if (!exists(beat)) continue;
        const gain = gainAt(clockAt(x));
        const height = wave(beat, color.seed) * half * (0.42 + 0.58 * gain);
        ctx.fillStyle = `rgba(${color.rgb}, ${(x < PLAY ? 0.55 : 0.95) * (0.3 + 0.7 * gain)})`;
        ctx.fillRect(x, middle - height, 3.4, height * 2);
      }
      // The beats, as lines: A's drift against B's until the tempo has glided.
      ctx.fillStyle = `rgba(${color.rgb}, 0.2)`;
      const first = Math.ceil(position - PLAY / BEAT_PX);
      for (let beat = first; beat < position + (W - PLAY) / BEAT_PX; beat++) {
        if (!exists(beat)) continue;
        ctx.fillRect(PLAY + (beat - position) * BEAT_PX - 0.5, lanePos.top, 1, lanePos.bottom - lanePos.top);
      }
    }

    let nowT = 0;
    const clockAt = (x) => nowT + (x - PLAY) / PX_PER_SECOND;

    function draw(t) {
      nowT = t;
      ctx.setTransform(scale, 0, 0, scale, 0, 0);
      ctx.clearRect(0, 0, W, H);
      const fade = Math.min(1, t / 0.5, (CYCLE - t) / 0.5);
      ctx.globalAlpha = Math.max(0, fade);

      const index = Math.min(count - 1, Math.round(t / STEP));
      const gainA = (time) => 1 - smooth(MIX_START, MIX_END, time);
      const gainB = (time) => smooth(MIX_START, MIX_END, time);

      // The mix, as a zone with the volume curves and the bass swap, as in the app's editor.
      const x0 = PLAY + (MIX_START - t) * PX_PER_SECOND;
      const x1 = PLAY + (MIX_END - t) * PX_PER_SECOND;
      const xm = (x0 + x1) / 2;
      ctx.fillStyle = "rgba(236, 63, 142, 0.1)";
      ctx.fillRect(x0, 24, x1 - x0, H - 48);
      ctx.strokeStyle = "rgba(236, 63, 142, 0.55)";
      ctx.lineWidth = 1.5;
      ctx.setLineDash([6, 6]);
      ctx.strokeRect(x0, 24, x1 - x0, H - 48);
      ctx.setLineDash([]);

      lane(posA[index], LANE_A, { rgb: "255, 138, 92", seed: 1 }, gainA, (beat) => beat <= endOfA);
      lane(posB(t), LANE_B, { rgb: "107, 140, 255", seed: 2 }, gainB, (beat) => beat >= 0);

      ctx.lineJoin = "round";
      ctx.lineCap = "round";
      ctx.lineWidth = 3.5;
      ctx.strokeStyle = "#7fb8ff";
      ctx.beginPath();
      for (let x = x0; x <= x1; x += 6) {
        const y = LANE_A.top + (1 - gainA(clockAt(x))) * (LANE_A.bottom - LANE_A.top);
        x === x0 ? ctx.moveTo(x, y) : ctx.lineTo(x, y);
      }
      ctx.stroke();
      ctx.beginPath();
      for (let x = x0; x <= x1; x += 6) {
        const y = LANE_B.bottom - gainB(clockAt(x)) * (LANE_B.bottom - LANE_B.top);
        x === x0 ? ctx.moveTo(x, y) : ctx.lineTo(x, y);
      }
      ctx.stroke();
      ctx.strokeStyle = "#ffcf4a";
      ctx.beginPath();
      const cutA = LANE_A.top + (LANE_A.bottom - LANE_A.top) * 0.52;
      const cutB = LANE_B.bottom - (LANE_B.bottom - LANE_B.top) * 0.52;
      ctx.moveTo(x0, LANE_A.top + 6); ctx.lineTo(xm, LANE_A.top + 6); ctx.lineTo(xm, cutA); ctx.lineTo(x1, cutA);
      ctx.moveTo(x0, LANE_B.bottom - 6); ctx.lineTo(xm, LANE_B.bottom - 6); ctx.lineTo(xm, cutB); ctx.lineTo(x1, cutB);
      ctx.stroke();

      // The playhead.
      ctx.fillStyle = "#fff";
      ctx.fillRect(PLAY - 1, 12, 2, H - 24);
      ctx.beginPath();
      ctx.moveTo(PLAY - 8, 6); ctx.lineTo(PLAY + 8, 6); ctx.lineTo(PLAY, 18); ctx.closePath();
      ctx.fill();
      ctx.globalAlpha = 1;

      // The tempo of the song you hear: A's, gliding to B's, then B's own.
      const bpm = BPM_A + (BPM_B - BPM_A) * smooth(MIX_START, GLIDE_END, t);
      const text = t >= GLIDE_END ? `${BPM_B} BPM` : t <= MIX_START ? `${BPM_A} BPM` : `${bpm.toFixed(1)} BPM`;
      if (readout.textContent !== text) readout.textContent = text;
    }

    let frame = 0;
    let startedAt = 0;
    const tick = (now) => {
      draw(((now - startedAt) / 1000) % CYCLE);
      frame = requestAnimationFrame(tick);
    };
    resize();
    draw(8);
    if ("ResizeObserver" in window) {
      // Setting the backing height changes the canvas's intrinsic aspect ratio.
      // React only to width changes, outside the observer's layout pass.
      let previousWidth = canvas.getBoundingClientRect().width;
      new ResizeObserver(([entry]) => {
        if (entry.contentRect.width === previousWidth) return;
        previousWidth = entry.contentRect.width;
        requestAnimationFrame(() => { resize(); if (!frame) draw(8); });
      }).observe(canvas);
    }
    if (reduced.matches) return;
    whileVisible($("#mixStage"), () => { startedAt = performance.now() - 2000; frame = requestAnimationFrame(tick); }, () => { cancelAnimationFrame(frame); frame = 0; });
  })();

  // ---- Tempo fader ------------------------------------------------------------------------------
  (function tempo() {
    const range = $("#tRange");
    if (!range) return;
    const lock = $("#tLock");
    const deck = $("#deck");
    const hint = $("#tHint");
    const BASE = 124;
    const pitch = $("#tPitch");
    const originalKey = pitch.textContent;
    const render = () => {
      const percent = Number(range.value);
      const ratio = 1 + percent / 100;
      $("#tSpeed").textContent = `${percent > 0 ? "+" : percent < 0 ? "−" : ""}${Math.abs(percent)}%`;
      $("#tBpm").textContent = (BASE * ratio).toFixed(1);
      const semitones = 12 * Math.log2(ratio);
      pitch.textContent = lock.checked || percent === 0 ? originalKey : `${semitones > 0 ? "+" : "−"}${Math.abs(semitones).toFixed(2)} ${pitch.dataset.semitonesUnit}`;
      deck.style.setProperty("--spin", `${(1.8 / ratio).toFixed(3)}s`);
    };
    range.addEventListener("input", () => { hint.style.opacity = "0"; render(); });
    lock.addEventListener("change", render);
    render();
  })();

  // ---- Lyrics and karaoke -----------------------------------------------------------------------
  (function lyrics() {
    const demo = $("#lyricsDemo");
    if (!demo) return;
    const lines = $$(".lines li", demo);
    const fill = $("#vocalFill");
    const out = $("#vocalOut");
    let active = 0;
    const show = (index) => {
      active = index;
      lines.forEach((line, i) => {
        line.classList.toggle("on", i === index);
        line.classList.toggle("near", Math.abs(i - index) === 1);
      });
    };
    show(1);
    if (reduced.matches) return;
    let timer = 0;
    let frame = 0;
    let startedAt = 0;
    const vocals = (now) => {
      // From the full voice to silence and back, slowly, as a slider dragged by hand.
      const phase = ((now - startedAt) / 11000) % 1;
      const level = Math.round((0.5 + 0.5 * Math.cos(phase * Math.PI * 2)) * 100);
      fill.style.width = `${level}%`;
      out.textContent = `${level}%`;
      frame = requestAnimationFrame(vocals);
    };
    whileVisible(demo, () => {
      startedAt = performance.now();
      timer = setInterval(() => show((active + 1) % lines.length), 2300);
      frame = requestAnimationFrame(vocals);
    }, () => { clearInterval(timer); cancelAnimationFrame(frame); });
  })();

  // ---- Equaliser --------------------------------------------------------------------------------
  (function equaliser() {
    const root = $("#eq");
    if (!root) return;
    const presets = {
      flat: [0, 0, 0, 0, 0, 0],
      bass: [6, 4, 1, 0, 0, 0],
      vocal: [-2, -1, 3, 5, 3, -1],
      treble: [0, 0, 0, 1, 4, 6],
      rock: [4, 2, -2, -1, 3, 4],
      classical: [3, 2, -1, -1, 1, 3],
    };
    const columns = $$(".band-col", root);
    const buttons = $$("[data-eq]", root);
    const RANGE = 8;
    function set(name) {
      const values = presets[name] || presets.flat;
      columns.forEach((column, index) => {
        const db = values[index];
        const bar = $("i", column);
        const share = Math.abs(db) / RANGE * 50;
        bar.style.height = `max(2px, ${share}%)`;
        bar.style.top = db > 0 ? `${50 - share}%` : "50%";
        $(".db", column).textContent = db === 0 ? "0" : `${db > 0 ? "+" : "−"}${Math.abs(db)}`;
      });
      buttons.forEach((button) => button.setAttribute("aria-pressed", String(button.dataset.eq === name)));
    }
    let touched = false;
    buttons.forEach((button) => button.addEventListener("click", () => { touched = true; set(button.dataset.eq); }));
    set("flat");
    if (reduced.matches) return;
    // Until someone tries it, it plays through the presets by itself.
    const order = ["bass", "vocal", "treble", "rock", "classical", "flat"];
    let step = 0;
    let timer = 0;
    whileVisible(root, () => {
      timer = setInterval(() => { if (!touched) set(order[step++ % order.length]); }, 2600);
      if (!touched) setTimeout(() => { if (!touched) set(order[step++ % order.length]); }, 500);
    }, () => clearInterval(timer));
  })();

  // ---- Tabs: the devices, and how to get Seaglass (opened on the visitor's device) -------------------
  const agent = navigator.userAgent;
  // iPadOS also reports Macintosh, but has a touch screen.
  const mine = /android/i.test(agent) ? "android" : /windows/i.test(agent) ? "windows"
    : /macintosh/i.test(agent) && !/mobile/i.test(agent) && !navigator.maxTouchPoints ? "mac" : "ios";
  const lists = $$(".tabs").map((root) => $$('[role="tab"]', root));
  function chooseDevice(device) {
    for (const list of lists) {
      for (const tab of list) {
        const on = tab.id.endsWith("-" + device);
        tab.setAttribute("aria-selected", String(on));
        tab.tabIndex = on ? 0 : -1;
        $("#" + tab.getAttribute("aria-controls")).hidden = !on;
      }
    }
  }
  for (const list of lists) {
    list.forEach((tab, index) => {
      tab.addEventListener("click", () => chooseDevice(tab.id.split("-")[1]));
      tab.addEventListener("keydown", (event) => {
        const step = getComputedStyle(tab).direction === "rtl" ? -1 : 1;
        const target = { ArrowRight: index + step, ArrowLeft: index - step, Home: 0, End: list.length - 1 }[event.key];
        if (target === undefined) return;
        event.preventDefault();
        const next = list[(target + list.length) % list.length];
        next.click();
        next.focus();
      });
    });
  }
  for (const link of $$("[data-device]")) {
    link.addEventListener("click", () => chooseDevice(link.dataset.device));
  }
  chooseDevice(mine);
  for (const root of $$(".tabs")) root.classList.add("ready");

  // ---- Copy the AltStore address ---------------------------------------------------------------
  (function copy() {
    const button = $("#copyAlt");
    const source = $("#altSource");
    const note = $("#copied");
    if (!button) return;
    let timer = 0;
    button.addEventListener("click", async () => {
      const text = source.textContent.trim();
      let done = false;
      try { await navigator.clipboard.writeText(text); done = true; } catch { /* try the old way */ }
      if (!done) {
        try {
          const range = document.createRange();
          range.selectNodeContents(source);
          const selection = getSelection();
          selection.removeAllRanges();
          selection.addRange(range);
          done = document.execCommand("copy");
        } catch { /* the address stays selected for a manual copy */ }
      }
      if (!done) return;
      note.textContent = note.dataset.copiedLabel;
      clearTimeout(timer);
      timer = setTimeout(() => { note.textContent = ""; }, 2600);
    });
  })();
})();
