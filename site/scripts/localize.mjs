import { parse, parseFragment, serialize, serializeOuter } from "parse5";
import { mkdir, readFile, writeFile } from "node:fs/promises";
import path from "node:path";
import { languages, localePath } from "./languages.mjs";
import { filmText, filmVersion } from "./film-text.mjs";

const textAttributes = new Set([
  "alt", "aria-label", "title", "placeholder",
  "data-play-label", "data-seaglass-note", "data-classic-note", "data-copied-label", "data-semitones-unit",
]);
const textContainers = new Set("a b button dd dt em figcaption h1 h2 h3 label li output p small span strong summary td th title".split(" "));
const inline = new Set("a b br code em i img input kbd small span strong svg wbr".split(" "));
const names = /^(Seaglass|AutoMix|Material You|Classic|Premium|AltStore(?: Classic)?|SideStore|Sideloadly|GitHub|YouTube Music|Android|Windows|iPhone|iPad|Mac|macOS|Linux|FAQ|IPA|APK|BPM|EQ|ON|OFF|[A-Z]|[\d.\s+−%×·–-]+)$/u;
const hasText = /\p{L}/u;
const collapse = (text) => text.replace(/\s+/gu, " ").trim();
const escape = (text) => text.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
const attribute = (node, name) => node.attrs?.find((a) => a.name === name);
const neutral = (text) => !hasText.test(text) || names.test(text);
const keyPattern = /<\/?[a-z]+\d+>/g;
const blank = (node) => !node || (node.nodeName === "#text" && !node.value.trim());
const decoration = (node) => node?.tagName === "svg" || node?.tagName === "img" || node?.tagName === "input";

function pack(node, tags) {
  if (node.nodeName === "#text") return node.value;
  const tag = `${node.tagName}${tags.length}`;
  const content = serialize(node);
  const html = serializeOuter(node);
  tags.push({ tag, html, open: html.slice(0, html.indexOf(">") + 1), close: `</${node.tagName}>`, locked: /^(code|kbd|br|wbr|input|img|svg)$/.test(node.tagName) });
  return `<${tag}>${node.tagName === "svg" ? "" : node.tagName === "code" || node.tagName === "kbd"
    ? content : node.childNodes.map((child) => pack(child, tags)).join("")}</${tag}>`;
}

export function translatePage(html, translate, { code = "en", pagePath = "/", origin = "", localized = false } = {}) {
  const document = parse(html);
  function visit(node) {
    if (node.tagName === "script") {
      if (attribute(node, "type")?.value === "application/ld+json") {
        const data = JSON.parse(node.childNodes[0].value);
        data.description = translate(data.description);
        if (localized) data.inLanguage = languages[code].tag ?? code;
        node.childNodes[0].value = JSON.stringify(data).replaceAll("<", "\\u003c");
      }
      return;
    }
    for (const prop of node.attrs ?? []) {
      const property = attribute(node, "name")?.value ?? attribute(node, "property")?.value;
      if (localized && ["href", "poster"].includes(prop.name) && prop.value.startsWith("assets/film/")) {
        prop.value += `?v=${filmVersion}`;
      }
      if (prop.name === "href" && localized) {
        if (prop.value.startsWith("assets/") || /^(style\.css)$/.test(prop.value)) prop.value = "/" + prop.value;
        if (/^\/(?:install\/[a-z]+)?(?:#.*)?$/.test(prop.value)) prop.value = localePath(code, prop.value);
      }
      if (prop.name === "src" && localized && prop.value.startsWith("assets/")) prop.value = "/" + prop.value;
      if (prop.name === "poster" && localized && prop.value.startsWith("assets/")) prop.value = "/" + prop.value;
      if (prop.name === "lang" && node.tagName !== "html") continue;
      if (textAttributes.has(prop.name) || (prop.name === "content" && ["description", "og:description", "og:title"].includes(property))) {
        if (!neutral(prop.value)) prop.value = translate(prop.value);
      }
    }
    if (!node.childNodes?.length) return;
    for (const child of node.childNodes) visit(child);
    if (!textContainers.has(node.tagName)) return;
    if (node.parentNode && textContainers.has(node.parentNode.tagName)
        && node.parentNode.childNodes.every((n) => !n.tagName || inline.has(n.tagName))) return;
    if (node.childNodes.some((n) => !n.tagName ? n.nodeName !== "#text" : !inline.has(n.tagName))) return;
    let start = 0;
    let end = node.childNodes.length;
    while (start < end && (blank(node.childNodes[start]) || decoration(node.childNodes[start]))) start++;
    while (end > start && (blank(node.childNodes[end - 1]) || decoration(node.childNodes[end - 1]))) end--;
    const nodes = node.childNodes.slice(start, end);
    const tags = [];
    const key = collapse(nodes.map((n) => pack(n, tags)).join(""));
    if (neutral(key.replace(/<\/?[a-z]+\d+>/g, ""))) return;
    const value = translate(key);
    if (value === key) return;
    // Translate complete phrases, restoring the original links and formatting afterwards.
    const expected = (key.match(keyPattern) ?? []).sort();
    const actual = (value.match(keyPattern) ?? []).sort();
    if (expected.join() !== actual.join()) throw new Error(`Invalid inline tags in ${code}: ${key}`);
    const stack = [];
    let result = "";
    let skip = false;
    for (const chunk of value.split(/(<\/?[a-z]+\d+>)/)) {
      const token = /^<(\/?)([a-z]+)(\d+)>$/.exec(chunk);
      if (!token) { if (!skip) result += escape(chunk); continue; }
      const [, closing,, id] = token;
      const item = tags[Number(id)];
      if (closing) {
        if (stack.pop() !== item) throw new Error(`Unbalanced inline tags in ${code}: ${key}`);
        if (item.locked) skip = false;
        else if (!skip) result += item.close;
      } else {
        stack.push(item);
        if (!skip) result += item.locked ? item.html : item.open;
        skip ||= item.locked;
      }
    }
    if (value.startsWith("<") && start && decoration(node.childNodes[start - 1])) result = " " + result;
    if (nodes[0]?.nodeName === "#text" && /^\s/.test(nodes[0].value)) result = " " + result;
    if (nodes.at(-1)?.nodeName === "#text" && /\s$/.test(nodes.at(-1).value)) result += " ";
    const translated = parseFragment(node, result).childNodes;
    for (const child of translated) child.parentNode = node;
    node.childNodes.splice(start, end - start, ...translated);
  }
  visit(document);
  if (!localized) return serialize(document);

  const htmlNode = document.childNodes.find((node) => node.tagName === "html");
  const head = htmlNode.childNodes.find((node) => node.tagName === "head");
  const body = htmlNode.childNodes.find((node) => node.tagName === "body");
  const language = languages[code];
  attribute(htmlNode, "lang").value = language.tag ?? code;
  const dir = language.direction ?? "ltr";
  const dirAttribute = attribute(htmlNode, "dir");
  if (dirAttribute) dirAttribute.value = dir;
  else htmlNode.attrs.push({ name: "dir", value: dir });
  function find(node, condition) {
    if (condition(node)) return node;
    for (const child of node.childNodes ?? []) {
      const match = find(child, condition);
      if (match) return match;
    }
  }
  function append(node, markup) {
    for (const child of parseFragment(node, markup).childNodes) {
      child.parentNode = node;
      node.childNodes.push(child);
    }
  }
  const header = find(body, (node) => node.tagName === "header");
  const nav = header && find(header, (node) => attribute(node, "class")?.value === "wrap nav-in");
  const end = nav && find(nav, (node) => attribute(node, "class")?.value === "nav-end");
  const switchPath = pagePath === "/404" ? "/" : pagePath;
  const menu = Object.entries(languages).map(([id, entry]) => {
    const label = entry.tag ?? id;
    const selected = id === code ? ' aria-current="true"' : "";
    const href = localePath(id, switchPath) + `?lang=${id}`;
    return `<li><a href="${href}" lang="${label}" hreflang="${label}" dir="${entry.direction ?? "ltr"}"${selected}>${entry.name}</a></li>`;
  }).join("");
  append(end ?? nav ?? body, `<details class="language-picker light"><summary aria-label="${escape(language.label)}"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><ellipse cx="12" cy="12" rx="4" ry="9"/><path d="M3 12h18"/></svg><span>${language.name}</span></summary><ul>${menu}</ul></details>`);
  if (pagePath === "/404") {
    const home = find(body, (node) => node.tagName === "a");
    if (home) attribute(home, "href").value = localePath(code, "/");
  }
  // Existing interactive controls still load their original script from the shared URL.
  for (const container of [head, body]) {
    const script = find(container, (node) => node.tagName === "script" && attribute(node, "src"));
    if (script) attribute(script, "src").value = "/" + attribute(script, "src").value.replace(/^\//, "");
  }
  const film = find(body, (node) => node.tagName === "video");
  if (film) {
    append(film, `<track kind="subtitles" srclang="${language.tag ?? code}" label="${escape(language.name)}" src="/assets/captions/${code}.vtt?v=${filmVersion}"${code === "en" ? "" : " default"}>`);
  }
  if (origin && pagePath !== "/404") {
    const canonical = origin + localePath(code, pagePath);
    const links = Object.entries(languages).map(([id, entry]) =>
      `<link rel="alternate" hreflang="${entry.tag ?? id}" href="${origin + localePath(id, pagePath)}">`).join("\n");
    append(head, `${links}\n<link rel="alternate" hreflang="x-default" href="${origin + pagePath}">\n<link rel="canonical" href="${canonical}">\n<meta property="og:url" content="${canonical}">`);
  }
  return serialize(document);
}

export async function writeLanguages(root, dist, pages, origin) {
  const captionDirectory = path.join(dist, "assets", "captions");
  await mkdir(captionDirectory, { recursive: true });
  for (const code of Object.keys(languages)) {
    const catalog = code === "en" ? {} : JSON.parse(await readFile(path.join(root, "locales", code + ".json"), "utf8"));
    const translate = (key) => {
      if (code === "en" || neutral(key)) return key;
      if (!Object.hasOwn(catalog, key) || !catalog[key]?.trim()) throw new Error(`Missing ${code} translation: ${key}`);
      return catalog[key];
    };
    for (const [file, text] of pages) {
      const pagePath = "/" + file.replace(/(index)?\.html$/, "");
      const target = code === "en" ? file : `${code}/${file === "404.html" ? "not-found.html" : file}`;
      const output = path.join(dist, target);
      await mkdir(path.dirname(output), { recursive: true });
      await writeFile(output, translatePage(text, translate, { code, pagePath, origin, localized: true }));
    }
    const cues = filmText.map(([start, end, ...lines]) => `${start} --> ${end}\n${lines.map((line) => escape(translate(line))).join("\n")}`);
    await writeFile(path.join(captionDirectory, code + ".vtt"), "WEBVTT\n\n" + cues.join("\n\n") + "\n");
  }
}
