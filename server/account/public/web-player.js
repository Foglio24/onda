import { AccountError, accountRequest, changeLibrary, readLibrary, sameTrack, toLibraryTrack, trackCover } from "./web-library.js";
import { createYouTubePlayback } from "./web-playback.js";
import { createWebJam } from "./web-jam.js";

const $ = selector => document.querySelector(selector);
const content = $("#content");
const workspace = $("#workspace");
const dialog = $("#dialog");
const provider = $("#provider-panel");
const panel = $("#right-panel");
const names = { home: "Home", search: "Cerca", library: "Libreria", jam: "Jam" };
const errors = {
  network_error: "Connessione non disponibile. Riprova.",
  invalid_credentials: "Accedi per continuare.",
  unauthorized: "Accedi per continuare.",
  youtube_search_unavailable: "La ricerca YouTube non è disponibile. Puoi aprire un link a un brano.",
  youtube_search_unconfigured: "La ricerca YouTube non è configurata. Puoi aprire un link a un brano.",
  youtube_unconfigured: "La ricerca YouTube non è configurata. Puoi aprire un link a un brano.",
  invalid_query: "Scrivi almeno due caratteri per cercare.",
  youtube_not_linked: "Collega il tuo account YouTube oppure incolla un link a un brano.",
  youtube_reconnect: "Ricollega il tuo account YouTube per continuare.",
  youtube_rate_limited: "Troppe ricerche in poco tempo. Riprova tra un minuto.",
  youtube_quota_exceeded: "La quota giornaliera di ricerca YouTube è esaurita. Puoi ancora aprire un link.",
  youtube_quota: "La quota giornaliera di ricerca YouTube è esaurita. Puoi ancora aprire un link.",
  revision_conflict: "La playlist è stata aggiornata da un altro dispositivo. Riprova sulla versione corrente.",
  shared_playlist_not_found: "La playlist non è più disponibile.",
  share_not_found: "Il link non è più valido.",
  invalid_video: "Il brano non ha un video YouTube riproducibile.",
  video_unsupported: "YouTube non può riprodurre questo video nel player.",
  video_unavailable: "Questo video non è disponibile su YouTube.",
  video_not_embeddable: "Puoi aprire questo video direttamente su YouTube.",
  player_identification_required: "YouTube non riesce a identificare questo player.",
  youtube_player_unavailable: "Non è stato possibile aprire il player YouTube.",
};
const inviteToken = /^[A-Za-z0-9_-]{20,128}$/;
const uuid = /^[0-9a-f-]{36}$/;
const videoId = /^[A-Za-z0-9_-]{11}$/;
const emptyLibrary = { liked: [], playlists: [], history: [] };
let account = null;
let sessionReady = false;
let library = null;
let shared = [];
let sharedLoaded = false;
let selected = null;
let selectionError = "";
let screen = route();
let routeGeneration = 0;
let search = { query: "", tracks: [], next: null, busy: false, error: "" };
let searchGeneration = 0;
let queue = [];
let positionInQueue = -1;
let activeTrack = null;
let queueOpen = false;
let videoOpen = false;
let historyRecorded = null;
let playerReadyVideo = null;
let toastTimer;
let submitDialog;
let consentGesture = false;
let lastPublished = { code: null, queue: "", playback: "", at: 0 };

function h(value) {
  return String(value ?? "").replace(/[&<>"']/g, char => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[char]);
}

function icon(name) {
  return `<svg class="icon" aria-hidden="true"><use href="#i-${name}"/></svg>`;
}

function time(seconds) {
  const whole = Math.max(0, Math.floor(seconds || 0));
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, "0")}`;
}

function message(error, fallback = "Operazione non riuscita. Riprova.") {
  if (error?.status === 401) return "Accedi per continuare.";
  if (error?.status === 404) return "Questa playlist o questo link non sono più disponibili.";
  return errors[error?.message] ?? fallback;
}

function toast(text) {
  const node = $("#toast");
  clearTimeout(toastTimer);
  node.textContent = text;
  toastTimer = setTimeout(() => { node.textContent = ""; }, 4800);
}

function action(label, name, { glyph, value, primary = false, compact = false, disabled = false, quiet = false } = {}) {
  const className = compact ? "icon-button" : "button";
  return `<button type="button" class="${className}${primary ? " primary" : ""}${quiet ? " quiet" : ""}" data-action="${name}"${value === undefined ? "" : ` data-value="${h(value)}"`}${compact ? ` aria-label="${h(label)}" title="${h(label)}"` : ""}${disabled ? " disabled" : ""}>${glyph ? icon(glyph) : ""}${compact ? "" : h(label)}</button>`;
}

function cover(tracks, alt = "") {
  const pictures = [...new Set(tracks.map(trackCover).filter(Boolean))].slice(0, 4);
  if (pictures.length < 4) pictures.splice(1);
  return `<span class="cover${pictures.length === 4 ? " duo" : ""}">${pictures.length ? pictures.map((url, index) => `<img src="${h(url)}" alt="${index === 0 ? h(alt) : ""}" loading="lazy">`).join("") : icon("music")}</span>`;
}

function empty(title, detail, actions = "") {
  return `<div class="empty"><strong>${h(title)}</strong>${detail ? `<p>${h(detail)}</p>` : ""}${actions}</div>`;
}

function route() {
  const publicLink = /^\/([ps])\/([^/]+)$/.exec(location.pathname);
  if (publicLink && inviteToken.test(publicLink[2])) return { page: publicLink[1] === "p" ? "public" : "invite", token: publicLink[2] };
  const jamCode = new URLSearchParams(location.search).get("jam");
  const detail = /^#(personal|shared)\/([a-z0-9-]+)$/i.exec(location.hash);
  if (detail && uuid.test(detail[2])) return { page: detail[1], id: detail[2] };
  const page = location.hash.slice(1);
  if (Object.hasOwn(names, page)) return { page, code: page === "jam" ? jamCode : null };
  return jamCode ? { page: "jam", code: jamCode } : { page: "home" };
}

function navigate(path) {
  history.pushState(null, "", path);
  loadRoute().catch(error => toast(message(error)));
}

function go(page) {
  navigate(page === "home" ? "/play" : `/play#${page}`);
}

function editPage(kind, id) {
  navigate(`/play#${kind}/${id}`);
}

const accountURL = (view = "") => {
  const query = new URLSearchParams({ return: location.pathname + location.search + location.hash });
  if (view) query.set("view", view);
  return "/account?" + query;
};
const signIn = () => `<a class="button primary" href="${h(accountURL())}">Accedi a Onda</a>`;

function renderNavigation() {
  const current = names[screen.page] ? screen.page : "library";
  for (const link of document.querySelectorAll(".navigation a")) {
    if (link.dataset.nav === current) link.setAttribute("aria-current", "page");
    else link.removeAttribute("aria-current");
  }
  for (const node of document.querySelectorAll("[data-account]")) {
    node.textContent = account?.profile?.displayName || account?.profile?.firstName || (account ? "Account" : "Accedi");
    node.closest("a").href = accountURL();
  }
  $("#sidebar-playlists").innerHTML = (library?.data.playlists || []).slice(0, 10).map(item =>
    `<a class="sidebar-playlist" data-route="/play#personal/${h(item.id)}" href="/play#personal/${h(item.id)}">${icon("music")}<span>${h(item.title)}</span></a>`).join("");
}

function playlists(items, kind, compact = false) {
  return `<div class="${compact ? "compact-collection" : "collection"}">${items.map(item => {
    const tracks = item.tracks || item.entries?.map(entry => entry.track) || (item.coverTrack ? [item.coverTrack] : []);
    const count = item.trackCount ?? tracks.length;
    const path = `/play#${kind}/${h(item.id)}`;
    return `<a class="playlist-card" data-route="${path}" href="${path}">${cover(tracks)}
      <span class="playlist-text"><span class="playlist-title">${h(item.title)}</span>
      <span class="playlist-meta">${count} ${count === 1 ? "brano" : "brani"}</span></span></a>`;
  }).join("")}</div>`;
}

function recentPlaylists() {
  let visits = [];
  try { visits = JSON.parse(localStorage.getItem("onda-web-recent-playlists") || "[]"); } catch { /* local ordering is optional */ }
  const rank = new Map((Array.isArray(visits) ? visits : []).map((id, index) => [id, index]));
  return [...(library?.data.playlists || [])].sort((a, b) => (rank.get(a.id) ?? Infinity) - (rank.get(b.id) ?? Infinity)).slice(0, 6);
}

function rememberVisit(id) {
  try {
    const stored = JSON.parse(localStorage.getItem("onda-web-recent-playlists") || "[]");
    const visits = Array.isArray(stored) ? stored : [];
    localStorage.setItem("onda-web-recent-playlists", JSON.stringify([id, ...visits.filter(other => other !== id)].slice(0, 60)));
  } catch { /* Safari private browsing can restrict storage */ }
}

function tracksHTML(items, list, options = {}) {
  if (!items.length) return empty("La lista è vuota", "Aggiungi i brani che vuoi ascoltare.", action("Cerca musica", "browse-search", { glyph: "search" }));
  return `<div class="track-list">${items.map((track, i) => {
    const index = `${list}:${i}`;
    const controls = options.editable ? [
      action("Sposta su", "move-track-up", { compact: true, glyph: "arrow-up", value: String(i), disabled: i === 0, quiet: true }),
      action("Sposta giù", "move-track-down", { compact: true, glyph: "arrow-down", value: String(i), disabled: i === items.length - 1, quiet: true }),
      action("Rimuovi", "remove-track", { compact: true, glyph: "close", value: String(i), quiet: true }),
    ].join("") : track.videoId ? [
      action("Aggiungi alla coda", "enqueue", { compact: true, glyph: "queue", value: index, quiet: true }),
      account ? action("Aggiungi a una playlist", "choose-playlist", { compact: true, glyph: "plus", value: index, quiet: true }) : "",
    ].join("") : "";
    return `<div class="track-row"><button type="button" class="track-main" data-action="play-track" data-value="${index}"${track.videoId ? "" : " disabled"}>${cover([track])}
      <span class="track-label"><span class="track-title">${h(track.title)}</span><span class="track-subtitle">${h(track.artist || track.artists?.join(", ") || "YouTube")}</span></span>
      ${icon("play")}</button>${controls}</div>`;
  }).join("")}</div>`;
}

function queueHTML(items) {
  if (!items.length) return '<p>La coda è vuota. Aggiungi un brano da Cerca o da una playlist.</p>';
  return `<div class="track-list">${items.map((track, i) => `<div class="track-row${i === positionInQueue ? " is-playing" : ""}">
    <button type="button" class="track-main" data-action="play-queue" data-value="${i}">${cover([track])}
    <span class="track-label"><span class="track-title">${h(track.title)}</span><span class="track-subtitle">${h(track.artist || track.artists?.join(", ") || "YouTube")}</span></span></button>
    ${!jam.view().connected ? action("Rimuovi dalla coda", "remove-queue", { value: String(i), glyph: "close", compact: true, quiet: true }) : ""}</div>`).join("")}</div>`;
}

function homeHTML() {
  const recent = recentPlaylists();
  const personal = account ? (recent.length ? playlists(recent, "personal", true) : empty(
    "Nessuna playlist salvata", "Crea una playlist o accedi su Onda con lo stesso account per sincronizzarla.",
    action("Nuova playlist", "create-personal", { glyph: "plus" }),
  )) : empty("La tua libreria, su ogni dispositivo", "Accedi con il tuo account Onda per ritrovare le playlist.", signIn());
  return `<h1 class="main-heading">Home</h1>
    <div class="section-heading"><h2>Le tue playlist</h2>${account ? action("Libreria", "browse-library", { glyph: "chevron", quiet: true }) : ""}</div>
    ${personal}
    <section class="hero"><div class="hero-content"><h2>Cerca musica</h2><p>Apri un brano nel player ufficiale di YouTube.</p>
    <div class="section-actions">${action("Cerca un brano", "browse-search", { glyph: "search", primary: true })}${action("Apri un link", "open-link", { glyph: "link" })}</div></div></section>
    ${account && (library?.data.history?.length || 0) > 0 ? `<div class="section-heading"><h2>Ascoltati di recente</h2></div>${tracksHTML(library.data.history.slice(0, 8), "history")}` : ""}`;
}

function searchHTML() {
  let results = empty("Trova un brano o un artista", "Usa la ricerca in alto o incolla un link a un video YouTube.", action("Apri un link", "open-link", { glyph: "link" }));
  if (!account && sessionReady) results = empty("Accedi per cercare nel catalogo", "I link YouTube possono essere aperti anche come ospite.", signIn() + action("Apri un link", "open-link", { glyph: "link" }));
  else if (search.busy && !search.tracks.length) results = '<p class="notice" role="status">Ricerca in corso…</p>';
  else if (search.error) results = empty("Ricerca non disponibile", search.error,
    action("Apri un link", "open-link", { glyph: "link" }) + ` <a class="button quiet" href="${h(accountURL("youtube"))}">Collega YouTube</a>`);
  else if (search.query) results = search.tracks.length ? tracksHTML(search.tracks, "search") : empty("Nessun risultato", "Prova con un titolo o un artista diverso.");
  return `<h1 class="main-heading">Cerca</h1><p class="subtle">Risultati dal catalogo YouTube</p>
    <div class="section-heading"><h2>${search.query ? h(search.query) : "Cerca musica"}</h2></div>${results}
    ${search.next && !search.error ? `<div class="section-actions">${action("Altri risultati", "search-more", { disabled: search.busy })}</div>` : ""}`;
}

function libraryHTML() {
  if (!account) return `<h1 class="main-heading">Libreria</h1>${empty("Accedi per aprire la libreria", "Le modifiche si vedranno anche nelle app Onda associate all’account.", signIn())}`;
  const personal = library?.data.playlists || [];
  return `<h1 class="main-heading">Libreria</h1>
    <div class="section-actions">${action("Nuova playlist", "create-personal", { glyph: "plus", primary: true })}${action("Nuova condivisa", "create-shared", { glyph: "jam" })}
    ${action("Sincronizza", "sync", { glyph: "sync" })}</div>
    <div class="section-heading"><h2>Le tue playlist</h2></div>${personal.length ? playlists(personal, "personal") : empty("Nessuna playlist", "Puoi crearne una o aspettare la sincronizzazione dall’app Onda.")}
    <div class="section-heading"><h2>Playlist condivise</h2></div>${shared.length ? playlists(shared, "shared") : empty(
      sharedLoaded ? "Nessuna playlist condivisa" : "Caricamento…",
      sharedLoaded ? "Crea una playlist o apri un invito ricevuto." : "",
      sharedLoaded ? action("Nuova condivisa", "create-shared", { glyph: "plus" }) : "",
    )}
    <div class="section-heading"><h2>Preferiti</h2></div>${tracksHTML(library?.data.liked || [], "liked")}`;
}

function selectedTracks() {
  return selected?.tracks || selected?.entries?.map(entry => entry.track) || [];
}

function playlistHTML() {
  const back = `<div class="section-actions">${action("Libreria", "browse-library", { glyph: "back", quiet: true })}</div>`;
  if (!account && sessionReady && ["personal", "shared"].includes(screen.page))
    return back + empty("Accedi per aprire la playlist", "", signIn());
  if (selectionError) return back + empty("Playlist non disponibile", selectionError);
  if (!selected) return back + '<p class="notice" role="status">Caricamento della playlist…</p>';
  const items = selectedTracks();
  const kind = screen.page;
  const label = kind === "public" ? "Playlist condivisa" : kind === "shared" ? "Playlist collaborativa" : "Playlist personale";
  const editor = kind === "personal" || kind === "shared" && ["owner", "editor"].includes(selected.role);
  const owner = kind === "shared" && selected.role === "owner";
  const management = kind === "personal" ? action("Crea link e collabora", "share-personal", { glyph: "link" })
    : owner ? action("Link e collaboratori", "share-settings", { glyph: "link" }) : "";
  return `${back}<div class="playlist-header">${cover(items)}<div>
    <span class="tag">${label}</span><h1 class="main-heading">${h(selected.title)}</h1>
    <p class="subtle">${items.length} ${items.length === 1 ? "brano" : "brani"}</p>
    </div></div>
    <div class="section-actions">${action("Riproduci playlist", "play-playlist", { primary: true, glyph: "play", disabled: !items.some(track => track.videoId) })}
    ${editor ? action("Aggiungi brano", "add-link", { glyph: "plus" }) + action("Rinomina", "rename-playlist") : ""}
    ${management}
    ${kind === "public" ? (account ? action("Salva una copia", "copy-playlist", { glyph: "plus" }) : signIn()) : ""}
    ${kind === "personal" || owner ? action("Elimina", "delete-playlist", { quiet: true }) : ""}
    </div>${tracksHTML(items, "playlist", { editable: editor })}`;
}

function readableJamStatus(state) {
  const labels = { idle: "Nessuna stanza", opening: "Creazione…", joining: "Connessione…", connecting: "Connessione…", reconnecting: "Riconnessione…", connected: "Connesso" };
  return labels[state.status] || "Stanza";
}

function jamHTML() {
  const state = jam.view();
  const code = state.code || screen.code || "";
  if (!state.code) return `<h1 class="main-heading">Jam</h1><div class="jam-layout">
    <section class="jam-box"><h2>Entra in una stanza</h2><form id="jam-join" autocomplete="off">
    <label class="field"><span>Codice stanza</span><input name="code" value="${h(code)}" minlength="6" maxlength="6" pattern="[A-Za-z0-9]{6}" required></label>
    <label class="field"><span>Il tuo nome</span><input name="name" maxlength="40" value="${h(account?.profile?.firstName || "")}" required></label>
    <button class="button primary" type="submit">Entra nella Jam</button></form></section>
    <section class="jam-box"><h2>Ospita una Jam</h2><p class="subtle">Aggiungi un brano o una playlist alla coda, poi invita chi vuoi.</p>
    <div class="section-actions">${action("Apri una stanza", "open-jam", { glyph: "jam", disabled: !queue.length })}</div></section>
    </div>`;
  const current = state.now?.videoId ? state.queue.find(track => track.videoId === state.now.videoId) : state.queue[state.now?.index ?? 0];
  return `<h1 class="main-heading">Jam</h1><div class="jam-layout">
    <section class="jam-box"><div class="panel-heading"><h2>Stanza ${h(state.code)}</h2><span class="tag">${h(readableJamStatus(state))}</span></div>
    ${current ? `<p>${h(current.title)} <span class="subtle">· ${h(current.artists?.join(", ") || current.artist || "")}</span></p>` : ""}
    <div class="section-actions">
    ${state.isHost ? action("Invita", "jam-invite", { glyph: "link", disabled: !state.connected }) : action(state.listening && !playback.state().needsGesture ? "Ascolto silenzioso" : "Ascolta su questo dispositivo", "jam-listen", { glyph: "play", primary: !state.listening, disabled: !state.connected })}
    ${state.isHost ? action(state.open ? "Solo l’host sceglie" : "Fai scegliere tutti", "jam-control", { disabled: !state.connected }) : ""}
    ${action("Esci", "leave-jam", { quiet: true })}
    ${state.isHost ? action("Chiudi la stanza", "close-jam", { quiet: true }) : ""}
    </div></section>
    <section class="jam-box"><h2>Partecipanti</h2>
    ${state.people.length ? state.people.map(person => `<div class="dialog-row"><span>${h(person.name || "Ospite")}</span><span class="subtle">${person.id === state.host ? "Host" : person.here === false ? "Disconnesso" : person.listens === false ? "Silenzioso" : "In ascolto"}</span></div>`).join("") : '<p class="subtle">Connessione alla stanza…</p>'}</section>
    ${state.queue.length ? `<section class="jam-box"><h2>Coda della Jam</h2>${tracksHTML(state.queue, "jam")}</section>` : ""}
    </div>`;
}

function render() {
  renderNavigation();
  content.innerHTML = ({
    home: homeHTML,
    library: libraryHTML,
    search: searchHTML,
    jam: jamHTML,
    personal: playlistHTML,
    shared: playlistHTML,
    public: playlistHTML,
    invite: () => `<h1 class="main-heading">Invito alla playlist</h1>${empty("Unisciti alla playlist", selectionError || "Accetta l’invito per aprire la playlist con il ruolo ricevuto.",
      account ? action("Accetta invito", "join-shared", { primary: true }) : signIn())}`,
  }[screen.page] || homeHTML)();
  renderQueue();
  renderFavorite();
}

async function loadRoute() {
  const generation = ++routeGeneration;
  screen = route();
  selected = null;
  selectionError = "";
  if (screen.page === "personal") selected = library?.data.playlists.find(item => item.id === screen.id);
  render();
  workspace.scrollTop = 0;
  if (screen.page === "personal") {
    rememberVisit(screen.id);
    if (!selected && account && library) selectionError = "Questa playlist non è più nella tua libreria.";
    render();
  } else if (screen.page === "shared" || screen.page === "public") {
    const url = screen.page === "public" ? `/v1/shared-playlists/public/${screen.token}` : `/v1/shared-playlists/${screen.id}`;
    try {
      const { playlist } = await accountRequest(url);
      if (generation !== routeGeneration) return;
      selected = playlist;
    } catch (error) {
      if (generation !== routeGeneration) return;
      selectionError = message(error);
    }
    render();
  }
}

let refreshing = false;
let mutationCount = 0;
async function refresh(force = false) {
  if (refreshing) return;
  refreshing = true;
  try {
    if (!sessionReady || force) {
      account = await accountRequest("/v1/account").catch(error => {
        if (error instanceof AccountError && error.status === 401) return null;
        throw error;
      });
      sessionReady = true;
    }
    if (!account) return;
    if (mutationCount) return;
    const [next, result] = await Promise.all([readLibrary(), accountRequest("/v1/shared-playlists")]);
    if (mutationCount) return;
    const changed = library?.revision !== next?.revision || JSON.stringify(shared) !== JSON.stringify(result.playlists) || !sharedLoaded;
    library = next;
    shared = result.playlists;
    sharedLoaded = true;
    if (screen.page === "personal") selected = library?.data.playlists.find(item => item.id === screen.id);
    if (screen.page === "shared") {
      const generation = routeGeneration;
      const current = await accountRequest(`/v1/shared-playlists/${screen.id}`).catch(error => {
        if (error instanceof AccountError && error.status === 404) return null;
        throw error;
      });
      if (generation !== routeGeneration || mutationCount) return;
      if (current?.playlist?.revision !== selected?.revision || current?.playlist?.role !== selected?.role) {
        selected = current?.playlist || null;
        selectionError = selected ? "" : "La playlist non è più disponibile per il tuo account.";
        render();
      }
    } else if (changed || force) render();
  } catch (error) {
    if (error instanceof AccountError && error.status === 401) {
      account = null;
      library = null;
      shared = [];
      sharedLoaded = false;
      if (["personal", "shared"].includes(screen.page)) {
        selected = null;
        selectionError = "Accedi per visualizzare questa playlist.";
      }
      render();
    } else if (force) throw error;
  } finally {
    refreshing = false;
    renderNavigation();
  }
}

let writeTail = Promise.resolve();
function updateLibrary(apply) {
  if (!account) return Promise.reject(new AccountError(401, { error: "unauthorized" }));
  mutationCount++;
  const write = writeTail.then(async () => {
    library = await changeLibrary(library, apply);
    if (screen.page === "personal") selected = library?.data.playlists.find(item => item.id === screen.id);
    render();
  });
  writeTail = write.catch(() => {});
  return write.finally(() => { mutationCount--; });
}

async function searchCatalogue(query, more = false) {
  const normalized = query.trim();
  if (normalized.length < 2) throw new Error("Cerca con almeno due caratteri.");
  if (!account) { go("search"); return; }
  const generation = ++searchGeneration;
  const filters = new URLSearchParams({ q: normalized });
  if (more && search.next) filters.set("page", search.next);
  search = { query: normalized, tracks: more ? search.tracks : [], next: null, busy: true, error: "" };
  render();
  try {
    const result = await accountRequest("/v1/youtube/search?" + filters);
    if (generation !== searchGeneration) return;
    search.tracks = [...search.tracks, ...result.tracks.map(toLibraryTrack).filter(Boolean)];
    search.next = result.next;
  } catch (error) {
    if (generation !== searchGeneration) return;
    search.error = message(error, "Non è stato possibile cercare su YouTube.");
  } finally {
    if (generation === searchGeneration) {
      search.busy = false;
      if (screen.page === "search") render();
    }
  }
}

function renderQueue() {
  $("#queue-list").innerHTML = queueHTML(queue);
  panel.classList.toggle("queue-open", queueOpen);
  panel.classList.toggle("player-visible", videoOpen && !dialog.open);
  for (const button of document.querySelectorAll('[data-action="toggle-queue"]')) {
    button.setAttribute("aria-expanded", String(queueOpen));
  }
}

function setVideoVisible(visible) {
  videoOpen = visible;
  provider.hidden = !visible || dialog.open;
  renderQueue();
}

function renderPlayback(state) {
  const track = activeTrack;
  const now = $("#now-track");
  const key = track ? `${track.videoId}:${track.title}` : "";
  if (now.dataset.track !== key) {
    now.dataset.track = key;
    now.innerHTML = track ? `${cover([track])}<span class="track-label"><span class="track-title">${h(track.title)}</span><span class="track-subtitle">${h(track.artist || track.artists?.join(", ") || "YouTube")}</span></span>`
      : `${cover([])}<span class="track-label"><span class="track-subtitle">Nessun brano in riproduzione</span></span>`;
  }
  const button = $('[data-action="toggle-play"]');
  const glyph = state.playing ? "pause" : "play";
  button.querySelector("use").setAttribute("href", `#i-${glyph}`);
  button.setAttribute("aria-label", state.playing ? "Pausa" : "Riproduci");
  button.disabled = !track;
  renderFavorite();
  $('[data-action="previous"]').disabled = positionInQueue <= 0;
  $('[data-action="next"]').disabled = positionInQueue < 0 || positionInQueue >= queue.length - 1;
  const seek = $("#seek");
  seek.max = state.duration || 1;
  if (!seek.matches(":active")) seek.value = state.position || 0;
  seek.disabled = !track || !state.duration || !state.capabilities.seek;
  $("#position").textContent = time(state.position);
  $("#duration").textContent = time(state.duration);
  const notice = $("#player-message");
  notice.textContent = state.error ? errors[state.error] || "YouTube non può riprodurre questo brano."
    : state.needsGesture ? "Premi Riproduci per avviare l’audio in questo browser." : "";
  notice.hidden = !notice.textContent;
  const external = $("#open-youtube");
  external.hidden = !state.error || !track?.videoId;
  if (!external.hidden) external.href = `https://www.youtube.com/watch?v=${encodeURIComponent(track.videoId)}`;
}

function renderFavorite() {
  const favorite = $('[data-action="toggle-favorite"]');
  const selected = !!activeTrack && (library?.data.liked || []).some(item => sameTrack(item, activeTrack));
  favorite.disabled = !account || !activeTrack;
  favorite.classList.toggle("selected", selected);
  favorite.setAttribute("aria-pressed", String(selected));
  favorite.setAttribute("aria-label", selected ? "Togli dai preferiti" : "Aggiungi ai preferiti");
}

function playerChanged(state) {
  renderPlayback(state);
  if (jam.view().isHost && activeTrack && state.track?.videoId === activeTrack.videoId) publish();
  if (state.duration && state.track?.videoId !== playerReadyVideo) {
    playerReadyVideo = state.track.videoId;
    queueMicrotask(() => jam.markReady());
  }
  if (state.playing && state.track?.videoId && historyRecorded !== state.track.videoId && account) {
    const item = toLibraryTrack(state.track);
    const key = historyRecorded = state.track.videoId;
    if (item) updateLibrary(data => {
      data.history = [item, ...data.history.filter(track => !sameTrack(track, item))].slice(0, 200);
      return true;
    }).catch(() => { if (historyRecorded === key) historyRecorded = null; });
  }
}

function playAt(items, index, { userGesture = false, start = 0, shouldPlay = true } = {}) {
  if (!items[index]?.videoId) return;
  queue = items;
  positionInQueue = index;
  activeTrack = queue[index];
  historyRecorded = null;
  playerReadyVideo = null;
  setVideoVisible(true);
  playback.select(activeTrack, { autoplay: shouldPlay, userGesture, start });
}

function playList(items, index) {
  const track = items[index];
  if (!track?.videoId) return;
  const playable = items.filter(item => item.videoId);
  const next = items.slice(0, index).filter(item => item.videoId).length;
  if (jam.view().connected && !jam.view().isHost) {
    if (jam.view().open) jam.ask({ do: "add", tracks: [roomTrack(track)] });
    else toast("L’host decide la coda della Jam.");
    return;
  }
  playAt(playable, next, { userGesture: true });
}

function pick(value) {
  const [list, rawIndex] = value.split(":");
  const lists = {
    search: search.tracks,
    playlist: selectedTracks(),
    history: library?.data.history || [],
    liked: library?.data.liked || [],
    jam: jam.view().queue,
  };
  const items = lists[list] ?? [];
  return { items, index: Number(rawIndex), list };
}

function jump(index, userGesture) {
  if (!queue[index]) return;
  const room = jam.view();
  if (room.connected && !room.isHost) {
    if (room.open) jam.ask({ do: "jump", index, videoId: queue[index].videoId });
    else toast("L’host sceglie il brano.");
    return;
  }
  playAt(queue, index, { userGesture });
}

function togglePlay(userGesture = true) {
  if (!activeTrack) return;
  if (jam.view().connected && !jam.view().isHost) {
    toggleRoomListening();
    return;
  }
  const state = playback.state();
  if (state.track?.videoId !== activeTrack.videoId) playAt(queue, positionInQueue, { userGesture });
  else if (state.playing) playback.pause();
  else {
    setVideoVisible(true);
    if (!playback.play({ userGesture }) && userGesture && !state.needsGesture) {
      toast("Tieni visibile il riquadro di YouTube e premi Riproduci.");
    }
  }
}

function roomTrack(item) {
  const artwork = trackCover(item);
  return {
    videoId: item.videoId,
    title: item.title,
    artists: item.artists || [item.artist || "YouTube"],
    ...(Number.isFinite(item.duration) ? { duration: item.duration } : {}),
    ...(artwork ? { artwork } : {}),
  };
}

function roomPlayback() {
  const state = playback.state();
  return { queue: queue.map(roomTrack), index: Math.max(0, positionInQueue), position: state.position || 0, playing: state.playing };
}

function publish(force = false, position) {
  const room = jam.view();
  if (!room.connected || !room.isHost || !activeTrack || positionInQueue < 0) return;
  const state = roomPlayback();
  if (Number.isFinite(position)) state.position = position;
  const tracks = state.queue.map(item => item.videoId).join(",");
  const key = `${state.index}:${state.playing}`;
  const now = performance.now();
  const changedQueue = tracks !== lastPublished.queue || room.code !== lastPublished.code;
  if (!force && !changedQueue && lastPublished.playback === key && now - lastPublished.at < 12000) return;
  if (!changedQueue && !force) delete state.queue;
  jam.publish(state);
  lastPublished = { code: room.code, queue: tracks, playback: key, at: now };
}

function hostSeek(position) {
  const { duration } = playback.state();
  const target = Math.max(0, duration ? Math.min(position, duration) : position);
  if (playback.seek(target)) publish(true, target);
}

function applyRemote(frame) {
  const state = playback.state();
  if (!frame.queue[frame.index] || dialog.open) return;
  if (activeTrack?.videoId !== frame.videoId || positionInQueue !== frame.index || !state.track) {
    playAt(frame.queue, frame.index, { userGesture: consentGesture, start: frame.position, shouldPlay: frame.playing });
    return;
  }
  queue = frame.queue;
  positionInQueue = frame.index;
  renderQueue();
  if (Math.abs(state.position - frame.position) > 1.15 && state.duration > 0) playback.seek(frame.position);
  if (frame.playing && (!state.playing && state.status !== "buffering" || state.needsGesture && consentGesture)) {
    setVideoVisible(true);
    playback.play({ userGesture: consentGesture });
  } else if (!frame.playing && state.playing) {
    playback.pause();
  }
}

function toggleRoomListening() {
  const state = jam.view();
  if (state.isHost || !state.connected) return;
  const enable = !state.listening || playback.state().needsGesture;
  if (enable) setVideoVisible(true);
  consentGesture = enable;
  try {
    jam.setListening(enable);
    if (enable) jam.markReady();
  } finally {
    consentGesture = false;
  }
  if (!enable) setVideoVisible(false);
  if (screen.page === "jam") render();
}

function incomingAsk(request) {
  if (request.do === "play" && !playback.state().playing) togglePlay(false);
  if (request.do === "pause") playback.pause();
  if (request.do === "seek") hostSeek(request.position);
  if (request.do === "next") jump(positionInQueue + 1, false);
  if (request.do === "previous") jump(positionInQueue - 1, false);
  if (request.do === "jump" && queue[request.index]?.videoId === request.videoId) jump(request.index, false);
  if (request.do === "start") playAt(request.tracks, request.index);
  if (request.do === "add" || request.do === "playNext") {
    const at = request.do === "add" ? queue.length : positionInQueue + 1;
    queue.splice(at, 0, ...request.tracks);
  } else if (request.do === "remove" && request.index !== positionInQueue && queue[request.index]?.videoId === request.videoId) {
    queue.splice(request.index, 1);
    if (request.index < positionInQueue) positionInQueue--;
  } else if (request.do === "move" && queue[request.from]?.videoId === request.videoId && queue[request.to]) {
    const [track] = queue.splice(request.from, 1);
    queue.splice(request.to, 0, track);
    if (request.from === positionInQueue) positionInQueue = request.to;
    else if (request.from < positionInQueue && request.to >= positionInQueue) positionInQueue--;
    else if (request.from > positionInQueue && request.to <= positionInQueue) positionInQueue++;
  } else {
    return;
  }
  publish();
  renderQueue();
}

const jam = createWebJam({
  onChange: () => { if (screen.page === "jam") render(); else renderQueue(); },
  onRemotePlayback: applyRemote,
  onAsk: incomingAsk,
  onNotice: code => toast(({
    room_full: "La stanza è piena.", room_not_found: "La stanza non è più aperta.",
    closed: "La stanza è stata chiusa.", connection_lost: "Connessione alla Jam interrotta.",
    not_open: "L’host sceglie il brano.", rooms_unavailable: "Le stanze non sono disponibili.",
  })[code] || "Connessione alla Jam aggiornata."),
  onSuspend: () => playback.pause(),
  getPlayback: roomPlayback,
});
const playback = createYouTubePlayback({
  mount: $("#youtube-player"),
  onChange: playerChanged,
  onEnded: () => { if (!jam.view().connected || jam.view().isHost) jump(positionInQueue + 1, false); },
});

function showDialog(title, html, label, onSubmit) {
  if (videoOpen) {
    playback.pause();
    setVideoVisible(false);
  }
  $("#dialog-title").textContent = title;
  $("#dialog-body").innerHTML = html;
  $("#dialog-error").hidden = true;
  $("#dialog-actions").innerHTML = label ? `<button type="submit" class="button primary">${h(label)}</button>` : "";
  submitDialog = onSubmit;
  if (!dialog.open) dialog.showModal();
}

const field = (label, name, options = {}) => `<label class="field"><span>${h(label)}</span><input name="${h(name)}" value="${h(options.value)}" maxlength="${options.max || 200}" ${options.required === false ? "" : "required"}></label>`;

function youtubeLink(value) {
  let id = String(value).trim();
  if (!videoId.test(id)) {
    try {
      const url = new URL(id);
      if (url.protocol !== "https:" || url.port || url.username || url.password) return null;
      if (url.hostname === "youtu.be") id = url.pathname.split("/")[1];
      else if (["youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com"].includes(url.hostname)) {
        id = url.searchParams.get("v") || (/^\/(?:shorts|embed)\//.test(url.pathname) ? url.pathname.split("/")[2] : "");
      } else return null;
    } catch { return null; }
  }
  return videoId.test(id || "") ? id : null;
}

function trackFromLink(data) {
  const id = youtubeLink(data.get("link"));
  if (!id) throw new Error("Inserisci il link a un video YouTube valido.");
  return toLibraryTrack({ videoId: id, title: String(data.get("title") || "").trim() || "Video YouTube", artist: "YouTube" });
}

async function addPersonal(title, tracks = []) {
  const id = crypto.randomUUID();
  await updateLibrary(data => {
    if (data.playlists.some(item => item.id === id)) return false;
    data.playlists.push({ id, title, tracks });
    return true;
  });
  return id;
}

function editPersonal(id, apply) {
  return updateLibrary(data => {
    const playlist = data.playlists.find(item => item.id === id);
    if (!playlist) throw new Error("La playlist è stata rimossa da un altro dispositivo.");
    return apply(playlist);
  });
}

async function createShared(title, tracks = []) {
  const { playlist } = await accountRequest("/v1/shared-playlists", {
    method: "POST",
    data: { title, tracks, operationId: crypto.randomUUID() },
  });
  shared = [...shared, { ...playlist, trackCount: playlist.entries.length }];
  return playlist.id;
}

async function editShared(id, current, apply) {
  mutationCount++;
  try {
    for (let attempt = 0; attempt < 4; attempt++) {
      const data = structuredClone(current);
      if (apply(data) === false) return;
      const payload = {
        revision: current.revision, operationId: crypto.randomUUID(), title: data.title, entries: data.entries,
      };
      try {
        const request = () => accountRequest(`/v1/shared-playlists/${id}`, { method: "PUT", data: payload });
        const { playlist } = await request().catch(error => {
          if (error instanceof AccountError) throw error;
          return request();
        });
        if (screen.page === "shared" && screen.id === id) selected = playlist;
        render();
        return;
      } catch (error) {
        if (!(error instanceof AccountError) || error.status !== 409 || !error.body?.current) throw error;
        current = error.body.current;
        if (screen.page === "shared" && screen.id === id) selected = current;
      }
    }
    throw new AccountError(409, { error: "revision_conflict" });
  } finally {
    mutationCount--;
  }
}

function addToPlaylist(kind, id, track) {
  if (kind === "personal") return editPersonal(id, item => {
    if (item.tracks.some(other => sameTrack(other, track))) return false;
    item.tracks.push(track);
    return true;
  });
  return (selected?.id === id ? Promise.resolve(selected) : accountRequest(`/v1/shared-playlists/${id}`).then(result => result.playlist))
    .then(current => {
      const entry = { id: crypto.randomUUID(), track };
      return editShared(id, current, item => {
        if (item.entries.some(other => other.id === entry.id)) return false;
        item.entries.push(entry);
        return true;
      });
    });
}

function playlistAction(index, direction) {
  if (!selected) return;
  const kind = screen.page;
  const current = selected;
  const items = kind === "personal" ? current.tracks : current.entries;
  const first = items[index];
  const second = direction ? items[index + direction] : null;
  if (!first || (direction && !second)) return;
  const change = list => {
    const at = list.findIndex(entry => kind === "personal" ? sameTrack(entry, first) : entry.id === first.id);
    if (at === -1) return false;
    if (!direction) {
      list.splice(at, 1);
      return true;
    }
    if (at + direction < 0 || at + direction >= list.length) return false;
    const neighbor = list[at + direction];
    if (kind === "personal" ? !sameTrack(neighbor, second) : neighbor.id !== second.id) {
      throw new AccountError(409, { error: "revision_conflict" });
    }
    [list[at], list[at + direction]] = [neighbor, list[at]];
    return true;
  };
  return kind === "personal"
    ? editPersonal(current.id, item => change(item.tracks))
    : editShared(current.id, current, item => change(item.entries));
}

async function shareSettings(id, generated = "") {
  const [links, people] = await Promise.all([
    accountRequest(`/v1/shared-playlists/${id}/links`),
    accountRequest(`/v1/shared-playlists/${id}/members`),
  ]);
  const scopes = { read: "Ascolto e copia", editor: "Invito a modificare", viewer: "Invito a leggere" };
  const roles = { editor: "Editor", viewer: "Lettore" };
  showDialog("Link e collaboratori", `
    <p class="subtle">Il link di ascolto si può revocare. Ogni invito a collaborare vale per un solo account Onda.</p>
    <div class="section-actions">${action("Link di ascolto", "make-link", { value: `${id}:read` })}${action("Invita un editor", "make-link", { value: `${id}:editor` })}${action("Invita un lettore", "make-link", { value: `${id}:viewer` })}</div>
    ${generated ? `<label class="field"><span>Link da inviare</span><input class="url-field" id="share-url" readonly value="${h(generated)}"></label>${action("Copia link", "copy-link", { glyph: "link" })}` : ""}
    <div class="dialog-list">${links.links.map(link => `<div class="dialog-row"><span>${h(scopes[link.scope] || link.scope)}${link.redeemed ? " · usato" : ""}</span>${action("Revoca", "revoke-link", { value: `${id}:${link.id}`, quiet: true })}</div>`).join("")}</div>
    <h3>Collaboratori</h3>
    <div class="dialog-list">${people.members.length ? people.members.map((person, i) => `<div class="dialog-row"><span>${h(person.name || `${roles[person.role] || "Membro"} ${i + 1}`)}</span>${action("Rimuovi", "remove-member", { value: `${id}:${person.id}`, quiet: true })}</div>`).join("") : '<p class="subtle">Nessun collaboratore.</p>'}</div>`);
}

async function copyURL() {
  const field = $("#share-url");
  if (!field) return;
  field.focus();
  field.select();
  try {
    await navigator.clipboard.writeText(field.value);
    toast("Link copiato.");
  } catch {
    toast("Link selezionato. Copialo dal menu del browser.");
  }
}

function titleFrom(data) {
  const title = String(data.get("title") || "").trim();
  if (!title) throw new Error("Inserisci il nome della playlist.");
  return title;
}

function playJam() {
  if (jam.view().connected && !jam.view().isHost) {
    toast("La Jam segue il brano scelto dall’host.");
  }
}

const actions = {
  "browse-search": () => { go("search"); $("#search-query").focus(); },
  "browse-library": () => go("library"),
  "search-more": () => searchCatalogue(search.query, true),
  "sync": async () => { await refresh(true); toast("Libreria sincronizzata."); },
  "open-link": () => showDialog("Apri un link YouTube", field("Link a un video", "link", { max: 500 }), "Riproduci", data => {
    const track = trackFromLink(data);
    dialog.close();
    playList([track], 0);
  }),
  "create-personal": () => {
    if (!account) { location.href = accountURL(); return; }
    showDialog("Nuova playlist", field("Nome", "title"), "Crea", async data => {
      const id = await addPersonal(titleFrom(data));
      editPage("personal", id);
    });
  },
  "create-shared": () => showDialog("Nuova playlist condivisa", field("Nome", "title"), "Crea", async data => {
    editPage("shared", await createShared(titleFrom(data)));
  }),
  "share-personal": () => {
    const item = selected;
    if (!item) return;
    showDialog("Condividi una copia", '<p class="subtle">La copia condivisa potrà essere modificata dai collaboratori che inviti.</p>' +
      field("Nome della playlist condivisa", "title", { value: item.title }), "Crea e condividi", async data => {
      const id = await createShared(titleFrom(data), (item.tracks || []).map(toLibraryTrack).filter(Boolean));
      dialog.close();
      editPage("shared", id);
      await shareSettings(id);
    });
  },
  "share-settings": () => shareSettings(selected.id),
  "make-link": async value => {
    const [id, scope] = value.split(":");
    const { link } = await accountRequest(`/v1/shared-playlists/${id}/links`, { method: "POST", data: { scope } });
    await shareSettings(id, new URL(link.path, location.origin).href);
  },
  "revoke-link": async value => {
    const [id, linkId] = value.split(":");
    await accountRequest(`/v1/shared-playlists/${id}/links/${linkId}`, { method: "DELETE" });
    await shareSettings(id);
    toast("Link revocato.");
  },
  "remove-member": async value => {
    const [id, memberId] = value.split(":");
    await accountRequest(`/v1/shared-playlists/${id}/members/${memberId}`, { method: "DELETE" });
    await shareSettings(id);
    toast("Accesso revocato.");
  },
  "copy-link": copyURL,
  "copy-playlist": async () => {
    if (!selected) return;
    const id = await addPersonal(selected.title, selectedTracks().map(toLibraryTrack).filter(Boolean));
    editPage("personal", id);
    toast("Copia salvata nella tua libreria.");
  },
  "join-shared": async () => {
    const { playlist } = await accountRequest("/v1/shared-playlists/join", { method: "POST", data: { token: screen.token } });
    shared = [...shared.filter(item => item.id !== playlist.id), { ...playlist, trackCount: playlist.entries.length }];
    editPage("shared", playlist.id);
  },
  "add-link": () => {
    const { page: kind } = screen;
    const id = selected?.id;
    if (!id) return;
    showDialog("Aggiungi un brano", field("Link a un video YouTube", "link", { max: 500 }) +
      field("Titolo", "title", { required: false }), "Aggiungi", data => addToPlaylist(kind, id, trackFromLink(data)));
  },
  "choose-playlist": value => {
    const { items, index } = pick(value);
    const track = toLibraryTrack(items[index]);
    if (!track) return;
    const options = [
      ...(library?.data.playlists || []).map(item => [`personal:${item.id}`, item.title]),
      ...shared.filter(item => item.role !== "viewer").map(item => [`shared:${item.id}`, `${item.title} (condivisa)`]),
    ];
    if (!options.length) {
      showDialog("Salva il brano", field("Nome della nuova playlist", "title"), "Crea playlist", async data => {
        editPage("personal", await addPersonal(titleFrom(data), [track]));
      });
      return;
    }
    showDialog("Aggiungi a una playlist",
      `<label class="field"><span>Playlist</span><select name="playlist">${options.map(([id, title]) => `<option value="${h(id)}">${h(title)}</option>`).join("")}</select></label>`,
      "Aggiungi", async data => {
        const [kind, id] = String(data.get("playlist")).split(":");
        await addToPlaylist(kind, id, track);
        toast("Brano aggiunto alla playlist.");
      });
  },
  "rename-playlist": () => {
    const item = selected;
    const kind = screen.page;
    if (!item) return;
    showDialog("Rinomina playlist", field("Nome", "title", { value: item.title }), "Salva", async data => {
      const title = titleFrom(data);
      const apply = latest => {
        if (latest.title === title) return false;
        if (latest.title !== item.title) throw new AccountError(409, { error: "revision_conflict" });
        latest.title = title;
        return true;
      };
      if (kind === "personal") await editPersonal(item.id, apply);
      else await editShared(item.id, item, apply);
    });
  },
  "delete-playlist": () => {
    const item = selected;
    const kind = screen.page;
    if (!item) return;
    showDialog("Elimina playlist", `<p>Eliminare «${h(item.title)}»?</p>`, "Elimina", async () => {
      if (kind === "personal") await updateLibrary(data => {
        const current = data.playlists.find(playlist => playlist.id === item.id);
        if (!current) return false;
        if (JSON.stringify(current) !== JSON.stringify(item)) throw new AccountError(409, { error: "revision_conflict" });
        data.playlists = data.playlists.filter(playlist => playlist.id !== item.id);
        return true;
      });
      else {
        await accountRequest(`/v1/shared-playlists/${item.id}`, { method: "DELETE" });
        shared = shared.filter(playlist => playlist.id !== item.id);
      }
      go("library");
    });
  },
  "move-track-up": value => playlistAction(Number(value), -1),
  "move-track-down": value => playlistAction(Number(value), 1),
  "remove-track": value => playlistAction(Number(value), 0),
  "play-playlist": () => {
    const items = selectedTracks();
    playList(items, items.findIndex(track => track.videoId));
  },
  "play-track": value => {
    const { items, index, list } = pick(value);
    if (list === "jam" && !jam.view().isHost) {
      if (jam.view().open && items[index]?.videoId) jam.ask({ do: "jump", index, videoId: items[index].videoId });
      else playJam();
      return;
    }
    playList(items, index);
  },
  enqueue: value => {
    const { items, index } = pick(value);
    const track = items[index];
    if (!track?.videoId) return;
    if (jam.view().connected && !jam.view().isHost) {
      if (jam.view().open) jam.ask({ do: "add", tracks: [roomTrack(track)] });
      else playJam();
      return;
    }
    queue = [...queue, track];
    if (jam.view().isHost) publish(true);
    renderQueue();
    toast("Brano aggiunto alla coda.");
  },
  "remove-queue": value => {
    const i = Number(value);
    if (!queue[i] || jam.view().connected) return;
    if (i === positionInQueue) {
      playback.pause();
      activeTrack = null;
      positionInQueue = -1;
      setVideoVisible(false);
    } else if (i < positionInQueue) positionInQueue--;
    queue = queue.filter((_, index) => index !== i);
    renderPlayback(playback.state());
    renderQueue();
  },
  "play-queue": value => jump(Number(value), true),
  "toggle-play": () => {
    if (!activeTrack && queue.length) jump(0, true);
    else togglePlay();
  },
  "toggle-favorite": () => {
    const item = toLibraryTrack(activeTrack);
    if (!item) return;
    const removing = (library?.data.liked || []).some(track => sameTrack(track, item));
    return updateLibrary(data => {
      if (removing) data.liked = data.liked.filter(track => !sameTrack(track, item));
      else if (!data.liked.some(track => sameTrack(track, item))) data.liked.unshift(item);
      else return false;
      return true;
    });
  },
  previous: () => jump(positionInQueue - 1, true),
  next: () => jump(positionInQueue + 1, true),
  "toggle-queue": () => { queueOpen = !queueOpen; renderQueue(); },
  "dismiss-video": () => {
    if (jam.view().connected && !jam.view().isHost) jam.setListening(false);
    else playback.pause();
    setVideoVisible(false);
  },
  "close-dialog": () => dialog.close(),
  "open-jam": () => showDialog("Apri una Jam", field("Il tuo nome", "name", { value: account?.profile?.firstName, max: 40 }), "Apri stanza", async data => {
    if (!queue.length) return;
    const index = Math.max(0, positionInQueue);
    const state = playback.state();
    positionInQueue = index;
    activeTrack = queue[index];
    renderPlayback(state);
    const result = await jam.open({ name: String(data.get("name")).trim(), queue: queue.map(roomTrack), index,
      position: state.track?.videoId === activeTrack.videoId ? state.position : 0, playing: false });
    if (!result) throw new Error("Non è stato possibile aprire la stanza.");
    go("jam");
  }),
  "jam-invite": () => showDialog("Invita nella Jam", `<label class="field"><span>Link della stanza</span><input id="share-url" readonly value="${h(jam.view().link)}"></label>${action("Copia link", "copy-link", { glyph: "link" })}`),
  "jam-listen": toggleRoomListening,
  "jam-control": () => jam.setOpen(!jam.view().open),
  "leave-jam": () => { jam.leave(); lastPublished.code = null; render(); },
  "close-jam": () => { jam.close(); lastPublished.code = null; render(); },
};

document.addEventListener("click", event => {
  if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
  const link = event.target.closest("a[data-nav], a[data-route]");
  if (link) {
    event.preventDefault();
    link.dataset.route ? navigate(link.dataset.route) : go(link.dataset.nav);
    return;
  }
  const button = event.target.closest("button[data-action]");
  if (!button || button.disabled) return;
  const action = actions[button.dataset.action];
  if (!action) return;
  try {
    Promise.resolve(action(button.dataset.value)).catch(error => toast(message(error, error.message)));
  } catch (error) {
    toast(message(error, error.message));
  }
});

$("#dialog-form").addEventListener("submit", async event => {
  event.preventDefault();
  if (!submitDialog) return;
  const handler = submitDialog;
  const submit = event.submitter;
  if (submit) submit.disabled = true;
  try {
    await handler(new FormData(event.currentTarget));
    if (dialog.open && submitDialog === handler) dialog.close();
  } catch (error) {
    $("#dialog-error").textContent = message(error, error.message);
    $("#dialog-error").hidden = false;
  } finally {
    if (submit) submit.disabled = false;
  }
});
$("#search-form").addEventListener("submit", event => {
  event.preventDefault();
  if (screen.page !== "search") go("search");
  searchCatalogue($("#search-query").value).catch(error => toast(message(error, error.message)));
});
content.addEventListener("submit", async event => {
  if (event.target.id !== "jam-join") return;
  event.preventDefault();
  const data = new FormData(event.target);
  const join = await jam.join(String(data.get("code")).trim(), { name: String(data.get("name")).trim() });
  if (!join) toast("Non è stato possibile entrare nella stanza.");
});
$("#seek").addEventListener("change", event => {
  const position = Number(event.currentTarget.value);
  if (jam.view().connected && !jam.view().isHost) {
    if (jam.view().open) jam.ask({ do: "seek", position });
    else toast("L’host controlla la riproduzione.");
    return;
  }
  hostSeek(position);
});
dialog.addEventListener("close", () => { if (!dialog.open) submitDialog = null; });
window.addEventListener("popstate", () => loadRoute().catch(error => toast(message(error))));
window.addEventListener("focus", () => refresh().catch(() => {}));
window.addEventListener("online", () => {
  refresh().catch(() => {});
  jam.resume();
});
setInterval(() => { if (!document.hidden) refresh().catch(() => {}); }, 8000);

await refresh(true).catch(error => toast(message(error)));
await loadRoute().catch(error => toast(message(error)));
renderPlayback(playback.state());
