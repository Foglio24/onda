// The page behind the link of an "Ascolta insieme" room: who holds it, its code, and a button that opens
// the app, which asks before joining. In the reader's language: Italian, or English for everyone else.

const english = {
  title: "Listen together",
  lead: "The same song at the same moment, each on your own device.",
  join: "Open in Seaglass",
  joinWeb: "Join in the browser",
  byHand: "If nothing happens, open Seaglass, go to Settings › Listen together and type the code.",
  without: "Don't have Seaglass? It's a free, independent music app for iPhone, iPad, Mac, Windows and Android.",
  get: "Get Seaglass",
  versions: "You need a recent version to join: 1.53.5 on iPhone, iPad and Mac, 1.18 on Windows, 0.17 on Android.",
  privacy: "Privacy notice",
};
const italian = (navigator.languages ?? [navigator.language]).map((tag) => String(tag).slice(0, 2).toLowerCase()).find((tag) => tag === "it" || tag === "en") === "it";
if (!italian) {
  document.documentElement.lang = "en";
  document.title = "Listen together · Seaglass";
  for (const element of document.querySelectorAll("[data-t]")) element.textContent = english[element.dataset.t] ?? element.textContent;
}

const code = location.pathname.split("/").pop().toUpperCase();
const who = document.querySelector("#who");
document.querySelector("#code").textContent = code;
document.querySelector("#join").href = "seaglass://r/" + code;
document.querySelector("#join-web").href = "/play?jam=" + encodeURIComponent(code);

function invitation({ host, people, full }) {
  if (full) return italian ? "Questa stanza è al completo." : "This room is full.";
  const others = Math.max(0, people - 1);
  if (!host) return italian ? "Sei invitato in una stanza." : "You're invited to a room.";
  if (italian) return `${host} ti invita ad ascoltare insieme.` + (others === 1 ? " C'è già un'altra persona." : others > 1 ? ` Ci sono già altre ${others} persone.` : "");
  return `${host} invites you to listen together.` + (others === 1 ? " One more person is already there." : others > 1 ? ` ${others} more people are already there.` : "");
}

fetch("/v1/rooms/" + code).then(async (response) => {
  if (response.ok) { who.textContent = invitation(await response.json()); return; }
  if (response.status !== 404) return;
  who.textContent = italian ? "Questa stanza è stata chiusa: chiedi un nuovo link." : "This room has closed: ask for a new link.";
  document.querySelector("#open").hidden = true;
}).catch(() => {});
