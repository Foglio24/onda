// The developer's dashboard: everyone who has a Seaglass account and how the apps are used, for the
// one account marked in the database. It only reads, from two addresses of the service that answer that
// account alone, for an hour after its password (src/developer.mjs). In Italian: it has one reader.
// Names, emails and titles come from other people: they are only ever set as text.

import {
  appNames, appsOf, cohorts, dayOf, downloadNames, downloadPlatforms, downloadsByDay, downloadTotals, lastDays, lookNames, looks, matching, perDay,
  planNames, planOf, plans, recency, usedApps, versions, weekly,
} from "./developer-data.js";

const $ = (selector) => document.querySelector(selector);
const number = new Intl.NumberFormat("it", { useGrouping: "always" });
const format = (options) => {
  const formatter = new Intl.DateTimeFormat("it", { timeZone: "Europe/Rome", ...options });
  return (seconds) => formatter.format(new Date(seconds * 1000));
};
const date = format({ day: "numeric", month: "short", year: "numeric" });
const dateTime = format({ dateStyle: "medium", timeStyle: "short" });
const clock = format({ timeStyle: "short" });
const relative = new Intl.RelativeTimeFormat("it", { numeric: "auto" });
const noon = (day) => Date.parse(day + "T12:00:00Z") / 1000;
const shortDay = (() => { const of = format({ day: "numeric", month: "short" }); return (day) => of(noon(day)); })();
const longDay = (() => { const of = format({ weekday: "short", day: "numeric", month: "long" }); return (day) => of(noon(day)); })();

let data = null;
let days = 30;
let filter = "all";
let sort = { key: "lastSeenAt", down: true };
let narrow = 0;

/** An element with its class, attributes and children (text as text). */
function make(tag, className, ...children) {
  const element = document.createElement(tag);
  if (className) element.className = className;
  element.append(...children.filter((child) => child != null));
  return element;
}
function draw(tag, attributes, ...children) {
  const element = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [name, value] of Object.entries(attributes)) element.setAttribute(name, value);
  element.append(...children);
  return element;
}

async function api(method, path, body) {
  let response;
  try {
    response = await fetch(path, {
      method, credentials: "same-origin",
      ...(body ? { headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) } : {}),
    });
  } catch {
    throw Object.assign(new Error("network"), { status: 0 });
  }
  const answer = await response.json().catch(() => null);
  if (!response.ok) throw Object.assign(new Error(answer?.error ?? "error"), { status: response.status });
  return answer;
}
const problems = {
  invalid_credentials: "Password sbagliata.", login_rate_limited: "Troppi tentativi: aspetta un minuto e riprova.",
  network: "Il servizio non risponde: controlla la connessione e riprova.",
};
const problem = (error) => problems[error.message] ?? "Qualcosa è andato storto. Riprova.";

// MARK: Opening

function show(name) {
  for (const id of ["locked", "loading", "board"]) $("#" + id).hidden = id !== name;
  if (name === "locked") $("#unlock").password.focus();
}

/** Signed out, or the hour is over: where to go from here. True when the error was one of these. */
function turnedAway(error) {
  if (error.status === 401 && error.message === "authentication_required") location.href = "/account?view=developer";
  else if (error.message === "developer_locked") { $("#person").close(); show("locked"); }
  else return false;
  return true;
}

async function load() {
  $("#board").classList.add("busy");
  $("#notice").hidden = true;
  try {
    data = await api("GET", "/v1/developer/dashboard");
    show("board");
    render();
  } catch (error) {
    if (turnedAway(error)) return;
    show("board");
    $("#notice").textContent = problem(error);
    $("#notice").hidden = false;
  } finally {
    $("#board").classList.remove("busy");
  }
}

$("#unlock").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  const [button, error] = [form.querySelector("button"), form.querySelector(".error")];
  button.disabled = true;
  error.hidden = true;
  try {
    await api("POST", "/v1/developer/unlock", { password: form.password.value });
    form.reset();
    show("loading");
    await load();
  } catch (failure) {
    if (!turnedAway(failure)) { error.textContent = problem(failure); error.hidden = false; }
  } finally {
    button.disabled = false;
  }
});
$("#refresh").addEventListener("click", load);

// MARK: Charts

const plural = (count, one, many) => `${number.format(count)} ${count === 1 ? one : many}`;

/** The title, a note under it and, for more than one series, what each colour is. */
function caption(figure, title, note, series = []) {
  figure.replaceChildren(make("figcaption", "", title, note ? make("p", "note", note) : null));
  if (series.length > 1) {
    figure.append(make("ul", "legend", ...series.map(({ name, fill }) => make("li", "", make("span", `swatch ${fill}`), name))));
  }
}

/** Round steps for an axis from zero, at most four. */
function ticks(most) {
  const rough = Math.max(1, most) / 4;
  const power = 10 ** Math.floor(Math.log10(rough));
  const step = Math.max(1, [1, 2, 5, 10].map((times) => times * power).find((value) => value >= rough));
  return Array.from({ length: Math.ceil(Math.max(1, most) / step) + 1 }, (_, index) => index * step);
}

function tip(x, y, title, rows) {
  const element = $("#tip");
  element.replaceChildren(make("p", "", title), ...rows.map(({ value, name, fill }) =>
    make("div", "", fill ? make("i", fill) : null, make("strong", "", value), make("span", "", name))));
  element.hidden = false;
  const box = element.getBoundingClientRect();
  element.style.left = `${Math.min(Math.max(8, x - box.width / 2), innerWidth - box.width - 8)}px`;
  element.style.top = `${y - box.height - 12 < 8 ? y + 20 : y - box.height - 12}px`;
}
const hideTip = () => { $("#tip").hidden = true; };

/**
 * A chart over time: stacked columns, or a line. `rows` are {day, values}, oldest first; with `weeks`
 * each is a week. The pointer or the arrow keys read a day; "Numeri" has them all.
 */
function overTime(figure, { title, note, rows, series, line = false, weeks = false, none = "Ancora niente in questo periodo." }) {
  caption(figure, title, note, series);
  if (!rows.some((row) => row.values.some(Boolean))) { figure.append(make("p", "none", none)); return; }
  const dayName = (day) => weeks ? `Settimana del ${longDay(day).replace(/^\S+ /, "")}` : longDay(day);
  const total = (row) => row.values.reduce((sum, value) => sum + value, 0);

  const width = Math.max(240, figure.clientWidth - 36);
  const [height, bottom, top] = [190, 24, 8];
  const steps = ticks(Math.max(...rows.map(total)));
  const left = 12 + number.format(steps.at(-1)).length * 7;
  const band = (width - left) / rows.length;
  const y = (value) => top + (height - top - bottom) * (1 - value / steps.at(-1));
  const middle = (index) => left + band * (index + 0.5);
  const svg = draw("svg", { viewBox: `0 0 ${width} ${height}`, height, role: "img", tabindex: 0,
    "aria-label": `${title}: ${plural(rows.reduce((sum, row) => sum + total(row), 0), "in tutto", "in tutto")}. Con le frecce si leggono i giorni; i numeri sono nella tabella sotto.` });
  for (const step of steps) {
    svg.append(draw("line", { class: "grid", x1: left, x2: width, y1: y(step), y2: y(step) }),
      draw("text", { x: left - 6, y: y(step) + 4, "text-anchor": "end" }, number.format(step)));
  }
  const every = Math.ceil(rows.length / Math.max(2, Math.floor((width - left) / 70)));
  rows.forEach((row, index) => {
    // The last day is always named, the others back from it.
    if ((rows.length - 1 - index) % every) return;
    const x = middle(index);
    svg.append(draw("text", { x: Math.min(Math.max(x, left + 18), width - 18), y: height - 6, "text-anchor": "middle" }, shortDay(row.day)));
  });
  const pointed = draw("rect", { class: "pointed", y: top, width: band, height: height - top - bottom, visibility: "hidden" });
  svg.append(pointed);

  if (line) {
    const points = rows.map((row, index) => [middle(index), y(total(row))]);
    const path = points.map(([x, at]) => `${x.toFixed(1)} ${at.toFixed(1)}`).join("L");
    svg.append(draw("path", { class: "wash", d: `M${points[0][0]} ${y(0)}L${path}L${points.at(-1)[0]} ${y(0)}Z` }),
      draw("path", { class: "line", d: `M${path}` }),
      draw("circle", { class: "dot", cx: points.at(-1)[0], cy: points.at(-1)[1], r: 5 }));
  } else {
    const thick = Math.max(1, Math.min(24, band - 2));
    rows.forEach((row, index) => {
      const x = middle(index) - thick / 2;
      let base = 0;
      const last = row.values.findLastIndex(Boolean);
      row.values.forEach((value, at) => {
        if (!value) return;
        const [low, high] = [y(base) - (base ? 2 : 0), Math.min(y(base + value), y(base) - 3)];
        const round = at === last ? Math.min(4, thick / 2, low - high) : 0;
        svg.append(draw("path", { class: series[at].fill, d: `M${x} ${low}V${high + round}Q${x} ${high} ${x + round} ${high}` +
          `H${x + thick - round}Q${x + thick} ${high} ${x + thick} ${high + round}V${low}Z` }));
        base += value;
      });
    });
  }

  let current = null;
  const point = (index) => {
    current = Math.min(Math.max(index, 0), rows.length - 1);
    const row = rows[current];
    pointed.setAttribute("x", middle(current) - band / 2);
    pointed.setAttribute("visibility", "visible");
    const box = svg.getBoundingClientRect();
    const shown = series.map(({ name, one, fill }, at) => ({ value: number.format(row.values[at]), name: row.values[at] === 1 && one ? one : name, fill, count: row.values[at] }))
      .filter((entry) => entry.count || series.length === 1);
    tip(box.left + middle(current) * box.width / width, box.top + y(total(row)) * box.height / height, dayName(row.day),
      shown.length ? shown : [{ value: "0", name: "in tutto" }]);
  };
  const leave = () => { pointed.setAttribute("visibility", "hidden"); hideTip(); };
  const under = (event) => {
    const box = svg.getBoundingClientRect();
    point(Math.floor(((event.clientX - box.left) * width / box.width - left) / band));
  };
  svg.addEventListener("pointermove", under);
  svg.addEventListener("pointerdown", under);
  svg.addEventListener("pointerleave", leave);
  svg.addEventListener("focus", () => { if (svg.matches(":focus-visible")) point(current ?? rows.length - 1); });
  svg.addEventListener("blur", leave);
  svg.addEventListener("keydown", (event) => {
    const by = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
    if (by) { event.preventDefault(); point((current ?? rows.length - 1) + by); }
  });
  figure.append(make("div", "plot", svg));

  const open = make("details", "", make("summary", "", "Numeri"));
  open.addEventListener("toggle", () => {
    if (!open.open || open.children.length > 1) return;
    const cells = (tag, values) => make("tr", "", ...values.map((value) => make(tag, "", value)));
    open.append(make("div", "", make("table", "", make("thead", "", cells("th", [weeks ? "Settimana del" : "Giorno", ...series.map(({ name }) => name)])),
      make("tbody", "", ...rows.toReversed().map((row) => cells("td", [date(noon(row.day)), ...row.values.map((value) => number.format(value))]))))));
  });
  figure.append(open);
}

/** Bars side by side, each with its name and number: rows are {label, people, under}. */
function bars(figure, { title, note, rows, long = false, none = "Ancora niente da mostrare." }) {
  caption(figure, title, note);
  if (!rows.some((row) => row.people)) { figure.append(make("p", "none", none)); return; }
  const most = Math.max(...rows.map((row) => row.people));
  figure.append(make("ul", long ? "bars long" : "bars", ...rows.map(({ label, people, under }) => {
    const bar = make("span", people ? "fill-main" : "zero");
    bar.style.width = `${people / most * 100}%`;
    const what = make("span", "what", label, under ? make("small", "", under) : null);
    what.title = under ? `${label}, ${under}` : label;
    return make("li", "", what, make("span", "track", bar), make("strong", "", number.format(people)));
  })));
}

const settingNames = {
  "audio.quality.wifi": "Qualità in Wi-Fi", "audio.quality.cellular": "Qualità con i dati mobili", "audio.quality.download": "Qualità dei download",
  "audio.spatial": "Audio spaziale", "audio.preferDolby": "Preferisci Dolby", "audio.normalizeVolume": "Normalizza il volume",
  "audio.volumeLevel": "Livello del volume", "radio.skipLongMixes": "Salta i mix lunghi", "playback.crossfade": "Durata della dissolvenza",
  "playback.transition": "Transizione tra i brani", "theme.accent": "Colore dell'app", "theme.dynamicColors": "Colori dalla copertina",
  "player.interactiveArtwork": "Copertina interattiva", "lyrics.style": "Stile del testo", "lyrics.size": "Dimensione del testo",
  "lyrics.translate": "Traduzione del testo", "lyrics.translationTarget": "Lingua della traduzione",
};
const valueNames = {
  max: "Massima", high: "Alta", medium: "Media", low: "Bassa", autoMix: "AutoMix", crossfade: "Dissolvenza incrociata", off: "Nessuna",
  loud: "Forte", normal: "Normale", quiet: "Basso", focus: "Messa a fuoco", fade: "Dissolvenza", glow: "Bagliore", small: "Piccolo", large: "Grande",
  pink: "Rosa", red: "Rosso", orange: "Arancione", yellow: "Giallo", lightGreen: "Verde chiaro", darkGreen: "Verde scuro", mint: "Menta",
  lightBlue: "Azzurro", blue: "Blu", indigo: "Indaco", purple: "Viola",
};
const settingValue = (key, value) => typeof value === "boolean" ? (value ? "Sì" : "No")
  : key === "playback.crossfade" ? `${number.format(value)} secondi`
  : key === "lyrics.size" && value === "medium" ? "Medio" : valueNames[value] ?? String(value);

function render() {
  const now = data.generatedAt;
  $("#updated").textContent = `Aggiornato alle ${clock(now)}`;
  renderTiles(now);
  renderCharts(now);
  renderPeople();
}

function renderTiles(now) {
  const { users } = data;
  const active = (within) => users.filter((user) => user.lastSeenAt && now - user.lastSeenAt < within * 86_400).length;
  const has = (...names) => users.filter((user) => names.includes(user.plan)).length;
  const recent = downloadsByDay(data.downloads).slice(-7).flatMap((row) => row.values).reduce((sum, value) => sum + value, 0);
  const finishedTrials = users.filter((user) => user.trial && user.trial.endsAt <= now);
  const paidAfterTrial = finishedTrials.filter((user) => user.plan === "patreon").length;
  const returnTile = (offset) => {
    const result = data.retention?.[offset];
    if (!result?.eligible) return [`Ritorno al giorno ${offset}`, "–", "Nessun account con dati completi e tempo sufficiente"];
    return [`Ritorno al giorno ${offset}`, `${Math.round(100 * result.returned / result.eligible)}%`,
      `${result.returned} su ${result.eligible} iscritti con dati completi, attivi esattamente quel giorno`];
  };
  const tiles = [
    ["Account", users.length, `+${number.format(users.filter((user) => now - user.createdAt < 7 * 86_400).length)} negli ultimi 7 giorni`],
    ["Attivi negli ultimi 7 giorni", active(7), `${number.format(active(30))} negli ultimi 30`],
    ["Premium", has("patreon", "lifetime"), `${plural(has("patreon"), "pagante", "paganti")}, ${number.format(has("lifetime"))} a vita`],
    ["Prove gratuite in corso", has("trial"), `${plural(users.filter((user) => user.trial).length, "attivata", "attivate")} finora`],
    ["Download", data.downloads?.days.at(-1)?.total ?? "–", data.downloads ? `+${number.format(recent)} negli ultimi 7 giorni` : "Conteggio non disponibile ora"],
    returnTile(7),
    returnTile(30),
    ["Prove concluse, oggi paganti", finishedTrials.length ? `${Math.round(100 * paidAfterTrial / finishedTrials.length)}%` : "–",
      `${paidAfterTrial} su ${finishedTrials.length} prove concluse; stato Patreon attuale, non storico dei pagamenti`],
  ];
  $("#tiles").replaceChildren(...tiles.map(([label, value, note]) =>
    make("div", "tile", make("p", "", label), make("strong", "", typeof value === "number" ? number.format(value) : value), make("p", "", note))));
}

function renderCharts(now) {
  const { users, music, settings, downloads } = data;
  const counted = downloadsByDay(downloads);
  // "Tutto" starts from the first account or the first download counted, for every chart alike.
  const first = [dayOf(Math.min(now, ...users.map((user) => user.createdAt))), counted[0]?.day].filter(Boolean).sort()[0];
  const span = days || Math.round((noon(dayOf(now)) - noon(first)) / 86_400) + 1;
  const range = lastDays(span, now);
  const weeks = span > 100;
  const byRange = (rows) => weeks ? weekly(rows) : rows;
  for (const button of $("#range").children) button.setAttribute("aria-pressed", String(Number(button.dataset.days) === days));

  const signups = perDay(users.map((user) => user.createdAt), range).map((value, index) => ({ day: range[index], values: [value] }));
  const added = signups.reduce((sum, row) => sum + row.values[0], 0);
  overTime($("#signups"), { title: "Nuovi iscritti", note: `${plural(added, "iscritto", "iscritti")} nel periodo`, rows: byRange(signups), weeks,
    series: [{ name: "iscritti", one: "iscritto", fill: "fill-main" }], none: "Nessun nuovo iscritto in questo periodo." });

  // The days before the first one noted aren't zero: nobody was counting.
  const since = data.activity[0]?.day;
  const activity = new Map(data.activity.map((row) => [row.day, row.people]));
  overTime($("#active"), { title: "Persone attive al giorno", note: since ? `Chi ha usato l'app, contato dal ${date(noon(since))}` : "Chi ha usato l'app",
    rows: range.filter((day) => since && day >= since).map((day) => ({ day, values: [activity.get(day) ?? 0] })), line: true,
    series: [{ name: "persone", one: "persona", fill: "fill-main" }], none: "Si riempie da quando le app cominciano a usare il nuovo servizio." });

  const series = [...downloadPlatforms.map((key, index) => ({ name: downloadNames[key], fill: `fill-${index + 1}` })),
    { name: "Piattaforma non registrata", fill: "fill-quiet" }];
  overTime($("#downloads"), { title: "Download al giorno", note: "Da GitHub, aggiornamenti compresi. Sono anonimi: non si può sapere chi ha scaricato.",
    rows: byRange(counted.filter((row) => row.day >= range[0])), series, weeks, none: downloads ? undefined : "Il conteggio dei download non è disponibile ora." });

  bars($("#recency"), { title: "Ultima volta nell'app", note: "Persone", rows: recency(users, now) });
  bars($("#plans"), { title: "Piano", note: "Persone", rows: plans(users) });
  overTime($("#cohorts"), { title: "Chi resta", note: "Iscritti di ogni settimana, divisi tra chi ha usato l'app negli ultimi 14 giorni e chi no",
    rows: cohorts(users, now), weeks: true, series: [{ name: "Ancora attivi", fill: "fill-main" }, { name: "Non più attivi", fill: "fill-quiet" }] });
  const lately = "Persone, negli ultimi 30 giorni";
  bars($("#apps"), { title: "App usate", note: lately, rows: usedApps(users, now) });
  bars($("#versions"), { title: "Versioni installate", note: lately, rows: versions(users, now).slice(0, 10) });
  bars($("#looks"), { title: "Aspetto scelto", note: lately, rows: looks(users, now), none: "Lo diranno le prossime versioni delle app." });
  const using = (label, test) => ({ label, people: users.filter(test).length });
  bars($("#uses"), { title: "Cosa usano", note: "Persone", rows: [
    using("Preferiti", (user) => user.liked), using("Playlist", (user) => user.playlists), using("Più di un'app", (user) => appsOf(user).length > 1),
    using("YouTube collegato", (user) => user.youtubeLinkedAt), using("Patreon collegato", (user) => user.patreon),
  ].sort((a, b) => b.people - a.people) });

  const together = "Ancora nessuno ascoltato da due persone.";
  bars($("#artists"), { title: "Artisti", note: "Persone che li hanno ascoltati di recente", long: true, none: together,
    rows: music.artists.slice(0, 10).map(({ name, people }) => ({ label: name, people })) });
  bars($("#songs"), { title: "Brani", note: "Persone che li hanno ascoltati di recente", long: true, none: together,
    rows: music.songs.slice(0, 10).map(({ title, artist, people }) => ({ label: title, under: artist, people })) });

  const uncounted = "Il conteggio per piattaforma non è ancora disponibile.";
  bars($("#platforms"), { title: "Download per piattaforma", note: "Dall'inizio, aggiornamenti compresi", rows: downloadTotals(downloads), none: uncounted });
  bars($("#releases"), { title: "Download delle ultime versioni", note: "Dalla più recente", none: uncounted,
    rows: (downloads?.releases ?? []).slice(0, 10).map(({ platform, version, day, downloads: people }) =>
      ({ label: `${downloadNames[platform] ?? platform} ${version}`, under: date(noon(day)), people })) });
  bars($("#settings"), { title: "Impostazioni che cambiano di più", note: "Persone che le hanno toccate, tra quelle che si sincronizzano", long: true,
    rows: settings.slice(0, 12).map(({ key, people }) => ({ label: settingNames[key] ?? key, people })) });
}

// MARK: People

const fullName = (user) => [user.firstName, user.lastName].filter(Boolean).join(" ") || user.displayName || "";
/** "oggi", "ieri", "3 giorni fa"; the date for longer ago. */
function ago(seconds) {
  if (!seconds) return "mai";
  const past = Math.round((noon(dayOf(data.generatedAt)) - noon(dayOf(seconds))) / 86_400);
  return past <= 30 ? relative.format(-past, "day") : date(seconds);
}
const appLabel = (app) => `${appNames[app.platform] ?? app.platform}${app.version ? " " + app.version : ""}`;
const badge = (user) => make("span", `badge ${{ patreon: "paid", lifetime: "paid", trial: "trial" }[user.plan] ?? ""}`, planNames[planOf(user)]);

const columns = [
  { key: "name", label: "Utente", value: (user) => (fullName(user) || user.email).toLowerCase(), cell(user) {
    const open = make("button", "open", fullName(user) || user.email, fullName(user) ? make("span", "", user.email) : null);
    open.type = "button";
    return make("td", "", open, make("span", "brief", `Attivo: ${ago(user.lastSeenAt)}`));
  } },
  { key: "createdAt", label: "Iscritto", detail: "detail", value: (user) => user.createdAt, text: (user) => date(user.createdAt) },
  { key: "lastSeenAt", label: "Ultima attività", detail: "detail", value: (user) => user.lastSeenAt ?? 0, text: (user) => ago(user.lastSeenAt) },
  { key: "plan", label: "Piano", value: (user) => Object.keys(planNames).indexOf(planOf(user)), cell: (user) => make("td", "", badge(user)) },
  { key: "apps", label: "App", detail: "detail", value: (user) => appsOf(user).length, text: (user) => appsOf(user).map(appLabel).join(", ") || "–" },
  { key: "liked", label: "Preferiti", detail: "extra number", value: (user) => user.liked, text: (user) => number.format(user.liked) },
  { key: "playlists", label: "Playlist", detail: "extra number", value: (user) => user.playlists, text: (user) => number.format(user.playlists) },
];

function renderPeople() {
  for (const button of $("#filter").children) button.setAttribute("aria-pressed", String(button.dataset.filter === filter));
  $("#people thead tr").replaceChildren(...columns.map(({ key, label, detail }) => {
    const button = make("button", "", label);
    button.type = "button";
    button.addEventListener("click", () => {
      sort = { key, down: sort.key === key ? !sort.down : key !== "name" };
      renderPeople();
      $(`#people th[data-key="${key}"] button`).focus();
    });
    const head = make("th", detail ?? "", button);
    head.scope = "col";
    head.dataset.key = key;
    if (sort.key === key) head.setAttribute("aria-sort", sort.down ? "descending" : "ascending");
    return head;
  }));
  const { value } = columns.find((column) => column.key === sort.key);
  const found = matching(data.users, $("#search").value, filter, data.generatedAt)
    .sort((a, b) => (value(a) < value(b) ? -1 : value(a) > value(b) ? 1 : 0) * (sort.down ? -1 : 1));
  $("#people-title").textContent = found.length === data.users.length ? "Utenti" : `Utenti (${number.format(found.length)} di ${number.format(data.users.length)})`;
  $("#people").hidden = found.length === 0;
  $("#nobody").hidden = found.length > 0;
  $("#people tbody").replaceChildren(...found.map((user) => {
    const row = make("tr", "", ...columns.map((column) => column.cell?.(user) ?? make("td", column.detail ?? "", column.text(user))));
    row.addEventListener("click", () => openPerson(user));
    return row;
  }));
}
$("#search").addEventListener("input", renderPeople);
$("#filter").addEventListener("click", (event) => {
  if (!event.target.dataset.filter) return;
  filter = event.target.dataset.filter;
  renderPeople();
});
$("#range").addEventListener("click", (event) => {
  if (!event.target.dataset.days) return;
  days = Number(event.target.dataset.days);
  renderCharts(data.generatedAt);
});

const facts = (title, rows) => [make("h3", "", title), make("dl", "", ...rows.flatMap(([name, value]) => [make("dt", "", name), make("dd", "", value)]))];
const patreonStates = { active_patron: "Abbonamento attivo", declined_patron: "Pagamento non riuscito", former_patron: "Abbonamento finito" };

async function openPerson(user) {
  const dialog = $("#person");
  const close = make("button", "close", "✕");
  close.type = "button";
  close.setAttribute("aria-label", "Chiudi");
  close.addEventListener("click", () => dialog.close());
  const name = make("h2", "", fullName(user) || user.email);
  name.id = "person-name";
  const email = make("a", "", user.email);
  email.href = `mailto:${encodeURIComponent(user.email)}`;
  const apps = appsOf(user);
  const more = make("div", "", make("p", "muted", "Caricamento…"));
  dialog.replaceChildren(
    make("header", "", make("div", "", name, make("p", "", email), make("p", "", badge(user))), close),
    ...facts("Account", [
      ["Iscritto il", dateTime(user.createdAt)],
      ["Email", { confirmed: "Confermata", waiting: "Non ancora confermata", unchecked: "Non verificata: iscrizione con le email spente" }[user.emailState]],
      ["Ultima visita all'area riservata", ago(user.pageSeenAt)],
    ]),
    ...facts("App", [
      ["Primo accesso dall'app", user.firstAppAt ? dateTime(user.firstAppAt) : user.firstAppKnown ? "Mai" : "Non registrato: l'account è di prima che si contasse"],
      ["Ultima attività", user.lastSeenAt ? dateTime(user.lastSeenAt) : "Mai"],
      ["Ultima sincronizzazione", user.syncedAt ? dateTime(user.syncedAt) : "Mai"],
      ...apps.map((app) => [appLabel(app), [app.look ? `Aspetto ${lookNames[app.look] ?? app.look}` : null, `ultima volta ${ago(app.lastSeenAt)}`].filter(Boolean).join(", ")]),
    ]),
    ...facts("Premium", [
      ["Piano", planNames[planOf(user)]],
      ["Prova gratuita", user.trial ? `Attivata il ${dateTime(user.trial.startedAt)}, ${user.trial.endsAt > data.generatedAt ? "finisce" : "finita"} il ${dateTime(user.trial.endsAt)}` : "Mai attivata"],
      ["Patreon", user.patreon ? `${patreonStates[user.patreon.status] ?? "Collegato, senza abbonamento"}` +
        `${user.patreon.cents ? ` da ${number.format(user.patreon.cents / 100)} al mese` : ""}, collegato il ${date(user.patreon.linkedAt)}` : "Non collegato"],
    ]),
    ...facts("Libreria", [
      ["Preferiti", number.format(user.liked)],
      ["Playlist", number.format(user.playlists)],
      ["Ascolti recenti", user.history >= 200 ? "200 o più" : number.format(user.history)],
      ["YouTube", user.youtubeLinkedAt ? `Collegato il ${date(user.youtubeLinkedAt)}` : "Non collegato"],
    ]),
    more,
  );
  if (!dialog.open) dialog.showModal();
  dialog.scrollTop = 0;
  try {
    const { days: used, settings, sessions } = await api("GET", `/v1/developer/users/${encodeURIComponent(user.id)}`);
    const changed = Object.entries(settings);
    more.replaceChildren(...calendar(new Set(used)),
      ...facts("Accessi e impostazioni", [["Accessi aperti, tra app e browser", number.format(sessions)],
        ...(changed.length ? changed.map(([key, value]) => [settingNames[key] ?? key, settingValue(key, value)]) : [["Impostazioni", "Tutte come all'inizio"]])]));
  } catch (error) {
    if (!turnedAway(error)) more.replaceChildren(make("p", "error", problem(error)));
  }
}

/** The days of use of the last 16 weeks, a column a week from Monday. */
function calendar(used) {
  const today = dayOf(data.generatedAt);
  const weekday = (new Date(noon(today) * 1000).getUTCDay() + 6) % 7;
  const range = lastDays(15 * 7 + weekday + 1, data.generatedAt);
  const month = lastDays(30, data.generatedAt).filter((day) => used.has(day)).length;
  const grid = make("div", "calendar", ...range.map((day) => {
    const cell = make("span", used.has(day) ? "used" : "");
    cell.title = `${longDay(day)}: ${used.has(day) ? "app usata" : "app non usata"}`;
    return cell;
  }));
  grid.setAttribute("aria-hidden", "true");
  const since = data.activity[0]?.day;
  return [make("h3", "", "Giorni di utilizzo"), make("p", "muted", `${plural(month, "giorno", "giorni")} negli ultimi 30` +
    (since ? ` (contati dal ${date(noon(since))})` : "")), grid];
}
$("#person").addEventListener("click", (event) => { if (event.target === event.currentTarget) event.currentTarget.close(); });

// The charts are drawn for their width: again when it changes.
new ResizeObserver(() => {
  const width = $("#board").clientWidth;
  if (!data || !width || width === narrow) return;
  narrow = width;
  requestAnimationFrame(() => renderCharts(data.generatedAt));
}).observe($("#board"));
addEventListener("scroll", hideTip, { passive: true });

await load();
