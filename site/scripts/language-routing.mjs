import { languages, localePath, selection } from "./languages.mjs";

export async function serveLanguage(request, fetchAsset) {
  const url = new URL(request.url);
  const { code, path, manual, page, preferred } = selection(url, request.headers);
  const vary = "Accept-Language, Cookie";
  const cookie = manual
    ? `seaglass_lang=${manual}; Path=/; Max-Age=31536000; SameSite=Lax${url.protocol === "https:" ? "; Secure" : ""}`
    : null;
  if (page && (preferred !== code || manual)) {
    const target = new URL(url);
    target.pathname = localePath(preferred, path);
    target.searchParams.delete("lang");
    const headers = new Headers({ Location: target.href, "Cache-Control": "private, no-store", Vary: vary });
    if (cookie) headers.set("Set-Cookie", cookie);
    return new Response(null, { status: 302, headers });
  }
  const asset = await fetchAsset(request);
  if (asset.status !== 404 && !page) return asset;
  if (asset.status === 404) {
    const locale = code === "en" ? preferred : code;
    const fallback = new URL(locale === "en" ? "/404" : `/${locale}/not-found`, url);
    const errorPage = await fetchAsset(new Request(fallback, { method: request.method }));
    if (errorPage.status !== 200) return asset;
    const headers = new Headers(errorPage.headers);
    headers.set("Cache-Control", "private, no-store");
    headers.set("Vary", vary);
    headers.set("Content-Language", languages[locale].tag ?? locale);
    return new Response(errorPage.body, { status: 404, headers });
  }
  const headers = new Headers(asset.headers);
  headers.set("Content-Language", languages[code].tag ?? code);
  if (code === "en") {
    headers.set("Cache-Control", "private, no-store");
    headers.append("Vary", vary);
  }
  return new Response(asset.body, { status: asset.status, headers });
}
