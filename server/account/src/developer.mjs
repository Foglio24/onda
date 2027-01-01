import { appRow, dayOf } from "./activity.mjs";
import { ownPassword } from "./auth.mjs";
import { HttpError, json, unix } from "./http.mjs";
import { planOf } from "./patreon.mjs";

// The developer's dashboard: who uses Seaglass and how, for the one account marked in the database
// (accounts.developer), in a browser, for an hour after its password. For anyone else it doesn't
// exist. It only reads. What people listen to is given as charts of everyone together, only for what
// at least two people played: nothing here names a song, an artist or a playlist of one person.

const openFor = 3600;
const mostUsers = 5000;
const chartLength = 15;
const fewestPeople = 2;
const settingKey = /^[a-zA-Z][a-zA-Z0-9_.-]{0,79}$/;

/** The account that can open the dashboard, in a browser: an app's token never does. */
export function isDeveloper(request, session) {
  return session.developer && session.emailVerified && !request.headers.has("Authorization");
}

function requireDeveloper(request, session, open = true) {
  if (!isDeveloper(request, session)) throw new HttpError(404, "not_found");
  if (open && !(session.developerUntil > unix())) throw new HttpError(403, "developer_locked");
}

/** The password again, before everyone's addresses are shown. */
export async function unlockDashboard(request, env, session) {
  requireDeveloper(request, session, false);
  await ownPassword(request, env, session);
  const until = unix() + openFor;
  await env.DB.prepare("UPDATE sessions SET developer_until = ? WHERE token_hash = ?").bind(until, session.tokenHash).run();
  return json({ until });
}

export async function dashboard(request, env, session) {
  requireDeveloper(request, session);
  const [[users, apps, activity, artists, songs, settings, returnDays], downloads] = await Promise.all([
    env.DB.batch([
      env.DB.prepare(`SELECT accounts.id, accounts.email, accounts.created_at, accounts.email_verified_at, accounts.activity_complete,
          accounts.premium_lifetime, accounts.premium_trial_started_at, patreon_links.patron_status, patreon_links.entitled_cents,
          patreon_links.linked_at AS patreon_linked_at, youtube_links.linked_at AS youtube_linked_at,
          profile.payload AS profile, library.updated_at AS synced_at,
          json_array_length(library.payload, '$.liked') AS liked, json_array_length(library.payload, '$.playlists') AS playlists,
          json_array_length(library.payload, '$.history') AS history
        FROM accounts
        LEFT JOIN patreon_links ON patreon_links.account_id = accounts.id
        LEFT JOIN youtube_links ON youtube_links.account_id = accounts.id
        LEFT JOIN sync_records AS profile ON profile.account_id = accounts.id AND profile.kind = 'profile' AND profile.record_id = 'profile'
        LEFT JOIN sync_records AS library ON library.account_id = accounts.id AND library.kind = 'library' AND library.record_id = 'library'
        ORDER BY accounts.created_at DESC LIMIT ${mostUsers}`),
      env.DB.prepare("SELECT * FROM account_apps ORDER BY last_seen_at DESC"),
      env.DB.prepare("SELECT day, COUNT(*) AS people FROM account_days GROUP BY day ORDER BY day"),
      topMusic(env, "MIN(json_extract(played.value, '$.primaryArtist')) AS name", "lower(trim(json_extract(played.value, '$.primaryArtist')))"),
      topMusic(env, "MIN(json_extract(played.value, '$.title')) AS title, MIN(json_extract(played.value, '$.artist')) AS artist",
        "json_extract(played.value, '$.id')"),
      env.DB.prepare(`SELECT setting.key AS key, COUNT(*) AS people FROM sync_records, json_each(sync_records.payload, '$.preferences') AS setting
        WHERE sync_records.kind = 'library' GROUP BY setting.key ORDER BY people DESC, key LIMIT 40`),
      env.DB.prepare(`SELECT account_days.account_id, account_days.day FROM account_days
        JOIN accounts ON accounts.id = account_days.account_id
        WHERE accounts.activity_complete = 1 AND accounts.created_at >= unixepoch() - 400 * 86400
          AND account_days.day IN (date(accounts.created_at, 'unixepoch', '+7 days'),
            date(accounts.created_at, 'unixepoch', '+8 days'), date(accounts.created_at, 'unixepoch', '+30 days'),
            date(accounts.created_at, 'unixepoch', '+31 days'))`),
    ]),
    downloadHistory(env),
  ]);
  const appsOf = Map.groupBy(apps.results, (row) => row.account_id);
  const now = unix();
  const people = users.results.map((row) => person(env, row, appsOf.get(row.id) ?? []));
  return json({
    generatedAt: now,
    users: people,
    retention: retention(people, returnDays.results, now),
    activity: activity.results,
    music: { artists: artists.results, songs: songs.results },
    settings: settings.results.filter((row) => settingKey.test(row.key)),
    downloads,
  });
}

/** Calendar-day return after sign-up, in Italy, for accounts with complete retained history. */
export function retention(users, days, now) {
  const seen = new Set(days.map((row) => `${row.account_id}|${row.day}`));
  const today = Date.parse(dayOf(now) + "T12:00:00Z");
  return Object.fromEntries([7, 30].map((offset) => {
    const eligible = users.filter((user) => {
      const age = (today - Date.parse(dayOf(user.createdAt) + "T12:00:00Z")) / 86400000;
      return user.firstAppKnown && age > offset && age < 399;
    });
    const returned = eligible.filter((user) => {
      const target = new Date(Date.parse(dayOf(user.createdAt) + "T12:00:00Z") + offset * 86400000).toISOString().slice(0, 10);
      return seen.has(`${user.id}|${target}`);
    }).length;
    return [offset, { eligible: eligible.length, returned }];
  }));
}

/** What at least two people played lately, with how many did. */
function topMusic(env, names, key) {
  return env.DB.prepare(`SELECT ${names}, COUNT(DISTINCT sync_records.account_id) AS people
    FROM sync_records, json_each(sync_records.payload, '$.history') AS played
    WHERE sync_records.kind = 'library' AND ${key} <> ''
    GROUP BY ${key} HAVING people >= ${fewestPeople} ORDER BY people DESC, COUNT(*) DESC, 1 LIMIT ${chartLength}`);
}

function person(env, row, apps) {
  const profile = row.profile ? JSON.parse(row.profile) : {};
  const used = apps.filter((app) => app.platform !== "web");
  const lastSeen = Math.max(0, row.synced_at ?? 0, ...used.map((app) => app.last_seen_at));
  const { plan, trialStartedAt, trialEndsAt } = planOf(env, row);
  return {
    id: row.id,
    email: row.email,
    // While the service can't send emails, an address is accepted as it is, at sign-up (auth.mjs).
    emailState: row.email_verified_at === null ? "waiting" : row.email_verified_at > row.created_at ? "confirmed" : "unchecked",
    firstName: profile.firstName ?? null,
    lastName: profile.lastName ?? null,
    displayName: profile.displayName ?? null,
    createdAt: row.created_at,
    plan,
    trial: trialStartedAt === null ? null : { startedAt: trialStartedAt, endsAt: trialEndsAt },
    patreon: row.patreon_linked_at === null ? null
      : { status: row.patron_status, cents: row.entitled_cents, linkedAt: row.patreon_linked_at },
    youtubeLinkedAt: row.youtube_linked_at,
    // The first use of an account from before the activity was kept isn't known.
    firstAppAt: row.activity_complete && used.length ? Math.min(...used.map((app) => app.first_seen_at)) : null,
    firstAppKnown: row.activity_complete === 1,
    lastSeenAt: lastSeen || null,
    syncedAt: row.synced_at,
    pageSeenAt: apps.find((app) => app.platform === "web")?.last_seen_at ?? null,
    apps: used.map(appRow),
    liked: row.liked ?? 0,
    playlists: row.playlists ?? 0,
    history: row.history ?? 0,
  };
}

/** One person's days of use and the settings they changed. */
export async function dashboardUser(request, env, session, id) {
  requireDeveloper(request, session);
  const [account, days, settings, sessions] = await env.DB.batch([
    env.DB.prepare("SELECT id FROM accounts WHERE id = ?").bind(id),
    env.DB.prepare("SELECT day FROM account_days WHERE account_id = ? ORDER BY day").bind(id),
    env.DB.prepare(`SELECT json_extract(payload, '$.preferences') AS settings FROM sync_records
      WHERE account_id = ? AND kind = 'library' AND record_id = 'library'`).bind(id),
    env.DB.prepare("SELECT COUNT(*) AS count FROM sessions WHERE account_id = ? AND expires_at > ?").bind(id, unix()),
  ]);
  if (!account.results.length) throw new HttpError(404, "not_found");
  return json({
    id,
    days: days.results.map((row) => row.day),
    settings: JSON.parse(settings.results[0]?.settings ?? "null") ?? {},
    sessions: sessions.results[0].count,
  });
}

/**
 * The app's downloads by day, platform and version, which the repository's counter keeps
 * (.github/workflows/download-count.yml); null when they can't be read.
 */
async function downloadHistory(env) {
  try {
    const response = await fetch(env.DOWNLOADS_URL, {
      headers: { "User-Agent": "Seaglass-Account" }, signal: AbortSignal.timeout(5000), cf: { cacheEverything: true, cacheTtl: 900 },
    });
    if (!response.ok) return null;
    const history = await response.json();
    return Array.isArray(history?.days) ? { days: history.days, releases: Array.isArray(history.releases) ? history.releases : [] } : null;
  } catch {
    return null;
  }
}
