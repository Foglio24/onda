export const languages = {
  en: { name: "English", label: "Site language" },
  it: { name: "Italiano", label: "Lingua del sito" },
  fr: { name: "Français", label: "Langue du site" },
  es: { name: "Español", label: "Idioma del sitio" },
  de: { name: "Deutsch", label: "Sprache der Website" },
  pt: { name: "Português", label: "Idioma do site" },
  "zh-hans": { name: "简体中文", label: "网站语言", tag: "zh-Hans" },
  ja: { name: "日本語", label: "サイトの言語" },
  ru: { name: "Русский", label: "Язык сайта" },
  tr: { name: "Türkçe", label: "Site dili" },
  ar: { name: "العربية", label: "لغة الموقع", direction: "rtl" },
};
export const isLanguage = (code) => Object.hasOwn(languages, code);
export const localePath = (code, path) => (code === "en" ? "" : `/${code}`) + path;

export function browserLanguage(header) {
  const preferred = (header ?? "").split(",").map((entry) => {
    const [tag, quality] = entry.trim().toLowerCase().split(";");
    const weight = quality === undefined ? 1 : Number(quality.trim().replace(/^q=/, ""));
    return { tag, weight };
  }).filter(({ weight }) => weight > 0 && weight <= 1).sort((a, b) => b.weight - a.weight);
  for (const { tag } of preferred) {
    if (tag === "zh-hans" || tag.startsWith("zh-hans-")) return "zh-hans";
    if (/^zh(?:-[a-z0-9]+)*$/.test(tag) && !/(?:^|-)(?:hant|tw|hk|mo)(?:-|$)/.test(tag)) return "zh-hans";
    const base = tag.split("-")[0];
    if (isLanguage(base)) return base;
  }
  return "en";
}

export function selection(url, headers) {
  const segment = url.pathname.split("/")[1];
  const localized = isLanguage(segment) && segment !== "en";
  const code = localized ? segment : "en";
  const path = localized ? url.pathname.slice(segment.length + 1) || "/" : url.pathname;
  const requested = url.searchParams.get("lang");
  const saved = headers.get("Cookie")?.match(/(?:^|;\s*)seaglass_lang=([a-z-]+)(?=;|$)/)?.[1];
  const manual = isLanguage(requested) ? requested : null;
  const preference = manual ?? (isLanguage(saved) ? saved : browserLanguage(headers.get("Accept-Language")));
  const page = path === "/" || /^\/install\/(iphone|mac|android|windows)\/?$/.test(path);
  const preferred = manual ?? (localized ? code : preference);
  return { code, path, manual, page, preferred };
}
