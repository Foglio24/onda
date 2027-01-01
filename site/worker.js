// Localized HTML and video ranges are handled here. Shared static assets go straight to Cloudflare.
import { parseRange } from "./scripts/range.mjs";
import { serveLanguage } from "./scripts/language-routing.mjs";

export default {
  async fetch(request, env) {
    if (!new URL(request.url).pathname.startsWith("/assets/film/")) {
      return serveLanguage(request, (input) => env.ASSETS.fetch(input));
    }
    const asked = request.headers.get("Range");
    const headers = new Headers(request.headers);
    headers.delete("Range");
    const whole = await env.ASSETS.fetch(new Request(request.url, { method: request.method, headers }));
    if (whole.status !== 200) return whole;
    const answer = new Headers(whole.headers);
    answer.set("Accept-Ranges", "bytes");
    if (!asked || request.method !== "GET") return new Response(whole.body, { status: 200, headers: answer });
    const file = await whole.arrayBuffer();
    const range = parseRange(asked, file.byteLength);
    if (range === null) return new Response(file, { status: 200, headers: answer });
    if (range === "unsatisfiable") {
      answer.set("Content-Range", `bytes */${file.byteLength}`);
      answer.delete("Content-Length");
      return new Response(null, { status: 416, headers: answer });
    }
    answer.set("Content-Range", `bytes ${range.start}-${range.end}/${file.byteLength}`);
    answer.set("Content-Length", String(range.end - range.start + 1));
    return new Response(file.slice(range.start, range.end + 1), { status: 206, headers: answer });
  },
};
