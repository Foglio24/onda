import { json, unix } from "./http.mjs";

// Which apps an account uses and on which days: a request signed in to the account notes its app
// (platform, version and look, from the X-Seaglass-App header) and the day. It fills the developer's
// dashboard (developer.mjs), and its owner gets it with their data.

const writeEvery = 900;
const keptDays = 400;
const platforms = /^(iphone|ipad|mac|android|windows)\/(\d{1,4}(?:\.\d{1,4}){1,3})(?:; look=(seaglass|classic|onda))?$/;
const day = new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Rome", year: "numeric", month: "2-digit", day: "2-digit" });

/** YYYY-MM-DD in Italy, where the dashboard is read. */
export function dayOf(seconds) {
  return day.format(new Date(seconds * 1000));
}

/** The app a request comes from: {platform, version, look}. */
export function appOf(request) {
  if (!request.headers.has("Authorization")) return { platform: "web", version: null, look: null };
  const said = platforms.exec(request.headers.get("X-Seaglass-App") ?? "");
  if (said) return { platform: said[1], version: said[2], look: said[3] ?? null };
  // Versions from before the header: Apple's client says the build; Android and Windows have used
  // the same HTTP library since their first versions, each its own release of it.
  const client = request.headers.get("User-Agent") ?? "";
  const build = /^[^\s/]+\/(\d{1,6}) CFNetwork\//.exec(client);
  if (build) return { platform: "apple", version: `build ${build[1]}`, look: null };
  const library = /^okhttp\/(5\.5|5\.1)\./.exec(client)?.[1];
  return { platform: library === "5.5" ? "android" : library === "5.1" ? "windows" : "other", version: null, look: null };
}

/** Notes a request of the account's, after its answer: a failure here never reaches the app. */
export function noteActivity(request, env, context, accountId) {
  const { platform, version, look } = appOf(request);
  const now = unix();
  const writes = [
    // Written again only for something new or after a while.
    env.DB.prepare(`INSERT INTO account_apps (account_id, platform, version, look, first_seen_at, last_seen_at)
      VALUES (?, ?, ?, ?, ?, ?)
      ON CONFLICT(account_id, platform) DO UPDATE SET version = COALESCE(excluded.version, version),
        look = COALESCE(excluded.look, look), last_seen_at = excluded.last_seen_at
      WHERE excluded.last_seen_at - last_seen_at >= ${writeEvery} OR
        (excluded.version IS NOT NULL AND excluded.version IS NOT version) OR
        (excluded.look IS NOT NULL AND excluded.look IS NOT look)`)
      .bind(accountId, platform, version, look, now, now),
  ];
  // A day of use is a day an app was used, not one the page was opened.
  if (platform !== "web") {
    writes.push(env.DB.prepare("INSERT OR IGNORE INTO account_days (account_id, day) VALUES (?, ?)").bind(accountId, dayOf(now)));
  }
  context.waitUntil(env.DB.batch(writes).catch((error) => console.error("activity", error)));
}

/** The account's own activity, for the data its owner downloads. */
export async function ownActivity(env, accountId) {
  const [apps, days] = await env.DB.batch([
    env.DB.prepare("SELECT platform, version, look, first_seen_at, last_seen_at FROM account_apps WHERE account_id = ? ORDER BY platform").bind(accountId),
    env.DB.prepare("SELECT day FROM account_days WHERE account_id = ? ORDER BY day").bind(accountId),
  ]);
  return json({ apps: apps.results.map(appRow), days: days.results.map((row) => row.day) });
}

export function appRow(row) {
  return { platform: row.platform, version: row.version, look: row.look, firstSeenAt: row.first_seen_at, lastSeenAt: row.last_seen_at };
}

/** For the daily cleaning. */
export function oldActivity(env, now) {
  const limit = now - keptDays * 86_400;
  return [
    env.DB.prepare("DELETE FROM account_days WHERE day < ?").bind(dayOf(limit)),
    env.DB.prepare("DELETE FROM account_apps WHERE last_seen_at < ?").bind(limit),
  ];
}
