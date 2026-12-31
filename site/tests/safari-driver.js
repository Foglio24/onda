// Runs inside Safari on the probe's localhost page. This only controls generated fixtures.
const $ = selector => document.querySelector(selector);
const title = () => $("#content h1")?.textContent?.trim();
const mode = new URLSearchParams(location.search).get("smoke");
const result = {
  ok: false,
  mode,
  agent: navigator.userAgent,
  viewport: { width: innerWidth, height: innerHeight, screen: screen.width, touch: navigator.maxTouchPoints },
  steps: [],
  pageErrors: [],
};

window.addEventListener("error", event => {
  if (event.message) result.pageErrors.push(event.message);
});
window.addEventListener("unhandledrejection", event => result.pageErrors.push(String(event.reason)));

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

async function until(description, check) {
  const deadline = performance.now() + 10_000;
  do {
    if (check()) return;
    await new Promise(resolve => setTimeout(resolve, 70));
  } while (performance.now() < deadline);
  throw new Error(description + " timed out");
}

function action(name) {
  return `[data-action="${name}"]`;
}

function click(selector) {
  const button = $(selector);
  assert(button && !button.disabled, `Missing control ${selector}`);
  button.click();
}

function go(page) {
  const link = [...document.querySelectorAll(`.navigation [data-nav="${page}"]`)].find(link => link.offsetWidth > 0);
  assert(link, `Visible ${page} navigation missing`);
  link.click();
}

function layout() {
  assert(document.documentElement.scrollWidth <= document.documentElement.clientWidth + 1, "Page scrolls horizontally");
}

async function run() {
  if (mode !== "harness") assert(/Version\/[^ ]+.+Safari\//.test(result.agent), "Browser is missing a native Safari user agent");
  if (mode === "iphone" || mode === "ipad") {
    assert(result.viewport.touch > 0, "Simulator must expose touchscreen");
    assert(mode === "iphone" ? result.viewport.width < 600 : result.viewport.width >= 700, "Unexpected mobile viewport");
  }
  await until("Home and saved playlist", () => title() === "Home" && $("#content")?.textContent.includes("Generated Set"));
  layout();
  result.steps.push("home and saved playlist");
  go("library");
  await until("Library", () => title() === "Libreria" && $("#content")?.textContent.includes("Generated Set"));
  layout();
  result.steps.push("library");

  $("#search-query").value = "Generated";
  $("#search-form").requestSubmit();
  await until("Catalogue result", () => title() === "Cerca" && $("#content")?.textContent.includes("Generated Tones"));
  click("#content " + action("play-track"));
  await until("Mock SDK playback", () => window.fixturePlayer?.playing === "Synthetic01");
  const frame = $("#youtube-player iframe");
  assert(frame?.getBoundingClientRect().width >= 200 && frame.getBoundingClientRect().height >= 200, "Provider iframe is too small");
  assert(frame.src.startsWith(location.origin + "/embed/"), "Playback must only use the local mock iframe");
  layout();
  result.steps.push("catalogue and visible mock player");

  go("jam");
  await until("Jam form", () => $("#jam-join") !== null);
  const form = $("#jam-join");
  form.elements.namedItem("code").value = "DEMA23";
  form.elements.namedItem("name").value = "Safari Guest";
  form.requestSubmit();
  await until("Connected Jam and remote queue", () => $("#content .tag")?.textContent === "Connesso" && $("#content")?.textContent.includes("Generated Pulses"));
  assert(window.fixturePlayer?.playing === null, "Joining a Jam must pause local playback and wait for consent");
  result.steps.push("Jam joined silently over WebSocket");
  click(action("jam-listen"));
  await until("Consented Jam mock playback", () => window.fixturePlayer?.playing === "Synthetic02");
  assert($("#open-youtube")?.hidden, "Mock provider unexpectedly opened an external playback link");
  result.position = window.fixturePlayer.position;
  assert(result.position >= 12 && result.position < 18, "Jam did not apply the fixture host's position");
  layout();
  result.steps.push("opt-in Jam playback and time sync");
  assert(!result.pageErrors.length, result.pageErrors.join(" | "));
  result.ok = true;
}

try {
  await run();
} catch (error) {
  result.error = error.message;
  result.heading = title();
}
await fetch("/__smoke/report", { method: "POST", body: JSON.stringify(result) });
