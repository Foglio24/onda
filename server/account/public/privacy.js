// The privacy notice in the reader's language, with a button for the other; without this script both
// are shown. The address to write to is the service's (SUPPORT_EMAIL).

const names = { it: "Italiano", en: "English" };
const titles = { it: "Informativa sulla privacy · Seaglass", en: "Privacy notice · Seaglass" };
const button = document.querySelector("#language");

function show(language) {
  const other = language === "it" ? "en" : "it";
  document.querySelector("#" + language).hidden = false;
  document.querySelector("#" + other).hidden = true;
  document.documentElement.lang = language;
  document.title = titles[language];
  button.textContent = names[other];
  button.lang = other;
  button.onclick = () => { show(other); scrollTo(0, 0); };
}
button.hidden = false;
show((navigator.languages ?? [navigator.language]).map((tag) => String(tag).slice(0, 2).toLowerCase()).find((tag) => tag in names) ?? "en");

fetch("/v1/status").then((response) => response.json()).then(({ supportEmail, emailEnabled }) => {
  // Who sends the emails, only while the service sends any.
  if (emailEnabled === false) for (const item of document.querySelectorAll(".emails")) item.hidden = true;
  if (!supportEmail) return;
  for (const link of document.querySelectorAll("a.support")) {
    link.textContent = supportEmail;
    link.href = "mailto:" + supportEmail;
    link.hidden = false;
  }
  for (const none of document.querySelectorAll(".support-none")) none.hidden = true;
}).catch(() => {});
