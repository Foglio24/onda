// The developer's dashboard end to end, on a local copy of the service: who can open it (the account
// marked in the database, in a browser, after its password), what it answers and what it never does
// (what one person listens to, passwords, tokens), the activity the service keeps to fill it, what a
// person sees of their own, and the names asked at sign-up. The downloads come from a stand-in.

import { createHash, randomBytes, randomUUID } from "node:crypto";
import { base64url, checks, standIn, startService, text } from "./local.mjs";

let downloadsStatus = 200;
const downloadHistory = {
  days: [{ day: "2026-12-22", total: 824 }, { day: "2026-12-23", total: 832, platforms: { iphone: 500, mac: 90, android: 142, windows: 100 } }],
  releases: [{ platform: "iphone", version: "1.51.0", day: "2026-12-23", downloads: 9 }],
};
const downloads = await standIn((_request, response) => {
  response.writeHead(downloadsStatus, { "Content-Type": "application/json" });
  response.end(JSON.stringify(downloadHistory));
});
const { call, sql, lastEmail, stop } = await startService({
  PATREON_CLIENT_ID: text("test-client"),
  PATREON_CLIENT_SECRET: text("test-secret"),
  PATREON_URL: text("https://www.patreon.com/seaglass"),
  DOWNLOADS_URL: text(`${downloads.address}/download-history.json`),
});
const { check, crashed, finish } = checks();

const password = "correct-horse";
let people = 0;

/** Signs someone up and confirms their address; the browser jar is signed in. */
async function person(name, fields = {}) {
  people += 1;
  const email = `${name}-${randomUUID().slice(0, 8)}@example.com`;
  const headers = { "CF-Connecting-IP": `203.0.113.${people}` };
  const browser = new Map();
  await call("POST", "/v1/auth/register", { body: { email, password, language: "it", ...fields }, headers });
  const link = new URL(lastEmail().text.match(/https:\/\/\S+/)[0]);
  await call("GET", link.pathname + link.search);
  await signIn(browser, email, headers);
  const { data } = await call("GET", "/v1/account", { cookies: browser });
  return { id: data.id, email, headers, browser, account: data };
}
async function signIn(browser, email, headers) {
  await call("GET", "/v1/auth/start?client=web", { cookies: browser, headers });
  return call("POST", "/v1/auth/login", { body: { email, password }, cookies: browser, headers });
}
/** The app's sign-in for a person: its token. */
async function appToken({ email, headers }) {
  const verifier = base64url(randomBytes(32));
  const challenge = base64url(createHash("sha256").update(verifier).digest());
  const jar = new Map();
  await call("GET", `/v1/auth/start?challenge=${challenge}&state=${base64url(randomBytes(32))}`, { cookies: jar, headers });
  const { data } = await call("POST", "/v1/auth/login", { body: { email, password }, cookies: jar, headers });
  const code = new URL(data.redirect).searchParams.get("code");
  return (await call("POST", "/v1/auth/exchange", { body: { code, verifier } })).data.token;
}
const track = (id, title, artist) => ({ id: `yt:${id}`, videoId: id, title, artist, primaryArtist: artist, duration: 200 });
async function push(token, headers, { liked = [], playlists = [], history = [], preferences } = {}) {
  return call("PUT", "/v1/sync/library/library", {
    bearer: token, origin: null, headers,
    body: { revision: 0, operationId: randomUUID(), data: { liked, playlists, history, ...(preferences ? { preferences } : {}) } },
  });
}
// The activity is written after the answer (waitUntil).
const settle = () => new Promise((resolve) => setTimeout(resolve, 400));

try {
  // The names at sign-up are optional, and kept as the profile the page edits.
  const ada = await person("ada", { firstName: " Ada ", lastName: "Lovelace" });
  check(ada.account.profile?.firstName === "Ada" && ada.account.profile.lastName === "Lovelace" && ada.account.profileRevision === 1,
    "names given at sign-up", ada.account.profile);
  const bruno = await person("bruno");
  check(bruno.account.profile === null, "no names, no profile", bruno.account.profile);
  let response = await call("PUT", "/v1/sync/profile/profile", {
    cookies: ada.browser, body: { revision: 1, operationId: randomUUID(), data: { firstName: "Ada", lastName: "Byron" } },
  });
  check(response.status === 200 && response.data.revision === 2, "names given at sign-up can be edited", response.data);
  response = await call("POST", "/v1/auth/register", {
    body: { email: `long-${randomUUID()}@example.com`, password, firstName: "x".repeat(81) }, headers: { "CF-Connecting-IP": "203.0.113.90" },
  });
  check(response.status === 400 && response.data.error === "invalid_name", "a name has a limit", response.data);
  // Someone who registers an address they don't own leaves no name on it either.
  const squatted = `squat-${randomUUID().slice(0, 8)}@example.com`;
  const squatter = { "CF-Connecting-IP": "203.0.113.91" };
  await call("POST", "/v1/auth/register", { body: { email: squatted, password, firstName: "Mallory" }, headers: squatter });
  await call("POST", "/v1/auth/register", { body: { email: squatted, password, firstName: "Owner" }, headers: squatter });
  check(sql(`SELECT COUNT(*) AS n FROM sync_records JOIN accounts ON accounts.id = account_id WHERE email_normalized = '${squatted}'`)[0].n === 0,
    "an address registered twice keeps no names");

  const carla = await person("carla");
  const owner = await person("owner", { firstName: "Olga", lastName: "Owner" });
  sql(`UPDATE accounts SET developer = 1 WHERE id = '${owner.id}'`);

  // What the apps say about themselves, and how the versions that say nothing are told apart.
  const adaToken = await appToken(ada);
  const brunoToken = await appToken(bruno);
  const carlaToken = await appToken(carla);
  const shared = track("aaaaaaaaaaa", "Onda condivisa", "Cantante Uno");
  const secretSong = track("bbbbbbbbbbb", "Brano segreto", "Cantante Segreto");
  response = await push(adaToken, { "X-Seaglass-App": "iphone/1.52.1; look=onda" }, {
    liked: [shared, secretSong], history: [shared, secretSong], playlists: [{ id: randomUUID(), title: "Titolo privato", tracks: [secretSong] }],
    preferences: { "audio.spatial": true, "theme.accent": "blue" },
  });
  check(response.status === 200, "a library synced", response.data);
  await call("GET", "/v1/account", { bearer: adaToken, headers: { "X-Seaglass-App": "windows/1.14.1" } });
  await push(brunoToken, { "User-Agent": "Seaglass/125 CFNetwork/3860.100 Darwin/25.0.0" }, {
    history: [{ ...shared, title: "Onda condivisa (Live)" }], preferences: { "audio.spatial": false },
  });
  await call("GET", "/v1/account", { bearer: carlaToken, headers: { "User-Agent": "okhttp/5.5.1", "X-Seaglass-App": "fridge/<script>" } });
  await call("GET", "/v1/account", { bearer: carlaToken, headers: { "User-Agent": "okhttp/5.1.0" } });
  await call("GET", "/v1/account", { bearer: carlaToken, headers: { "User-Agent": "curl/8" } });
  await settle();
  const seen = sql(`SELECT account_id, platform, version, look, first_seen_at, last_seen_at FROM account_apps ORDER BY platform`);
  const of = (someone) => Object.fromEntries(seen.filter((row) => row.account_id === someone.id && row.platform !== "web").map((row) => [row.platform, row]));
  check(of(ada).iphone?.version === "1.52.1" && of(ada).iphone.look === "onda" && of(ada).windows?.version === "1.14.1" && of(ada).windows.look === null,
    "the apps say who they are", of(ada));
  check(of(bruno).apple?.version === "build 125" && Object.keys(of(bruno)).length === 1, "an older Apple app is told by its client", of(bruno));
  check(Object.keys(of(carla)).sort().join() === "android,other,windows" && of(carla).android.version === null,
    "older Android and Windows apps are told by their client, anything else is kept apart", of(carla));
  check(seen.some((row) => row.account_id === ada.id && row.platform === "web"), "the page is noted too");

  // A request a few minutes later writes nothing; a new version or a quarter of an hour does.
  sql(`UPDATE account_apps SET first_seen_at = first_seen_at - 5000, last_seen_at = last_seen_at - 300 WHERE account_id = '${ada.id}'`);
  const before = sql(`SELECT last_seen_at FROM account_apps WHERE account_id = '${ada.id}' AND platform = 'iphone'`)[0].last_seen_at;
  await call("GET", "/v1/account", { bearer: adaToken, headers: { "X-Seaglass-App": "iphone/1.52.1; look=onda" } });
  await settle();
  check(sql(`SELECT last_seen_at FROM account_apps WHERE account_id = '${ada.id}' AND platform = 'iphone'`)[0].last_seen_at === before,
    "the activity isn't written at every request");
  await call("GET", "/v1/account", { bearer: adaToken, headers: { "X-Seaglass-App": "iphone/1.53.0; look=seaglass" } });
  await settle();
  const updated = sql(`SELECT * FROM account_apps WHERE account_id = '${ada.id}' AND platform = 'iphone'`)[0];
  check(updated.version === "1.53.0" && updated.look === "seaglass" && updated.last_seen_at > before && updated.first_seen_at < before,
    "an update of the app is noted, its first use stays", updated);
  const days = sql(`SELECT account_id, day FROM account_days`);
  check(days.length === 3 && days.every((row) => /^\d{4}-\d{2}-\d{2}$/.test(row.day)) && !days.some((row) => row.account_id === owner.id),
    "a day of use for each person who used an app, not for the page", days);

  // Everyone sees their own activity, in the data they can download.
  response = await call("GET", "/v1/account/activity", { cookies: ada.browser });
  check(response.status === 200 && response.data.apps?.length === 3 && response.data.days?.length === 1 &&
    response.data.apps.some((app) => app.platform === "iphone" && app.version === "1.53.0"), "one's own activity", response.data);
  response = await call("GET", "/v1/account/activity");
  check(response.status === 401, "the activity needs an account", response.status);

  // Who can open the dashboard: nobody signed out, no other account, no app.
  response = await call("GET", "/developer");
  check(response.status === 303 && response.headers.get("Location") === "/account?view=developer", "signed out: to the sign-in", response.status);
  response = await call("GET", "/developer", { cookies: ada.browser });
  check(response.status === 404, "another account: no such page", response.status);
  for (const path of ["/v1/developer/dashboard", `/v1/developer/users/${bruno.id}`]) {
    response = await call("GET", path);
    check(response.status === 401, `signed out: ${path} refused`, response.status);
    response = await call("GET", path, { cookies: ada.browser });
    check(response.status === 404 && response.data.error === "not_found", `another account: no ${path}`, response.data);
  }
  response = await call("POST", "/v1/developer/unlock", { cookies: ada.browser, body: { password }, headers: ada.headers });
  check(response.status === 404, "another account can't unlock it", response.status);
  check(ada.account.developer === undefined, "another account isn't told about it");
  const ownerToken = await appToken(owner);
  response = await call("POST", "/v1/developer/unlock", { bearer: ownerToken, origin: null, body: { password }, headers: owner.headers });
  check(response.status === 404, "the app's token can't unlock it", response.status);

  // The owner, in the browser: the page, then the password.
  response = await call("GET", "/v1/account", { cookies: owner.browser });
  check(response.data.developer === true, "the owner's account shows the way in", response.data.developer);
  response = await call("GET", "/developer", { cookies: owner.browser });
  check(response.status === 200 && String(response.data).includes("developer.js") &&
    (response.headers.get("Content-Security-Policy") ?? "").includes("default-src 'none'"), "the page", response.status);
  response = await call("GET", "/v1/developer/dashboard", { cookies: owner.browser });
  check(response.status === 403 && response.data.error === "developer_locked", "locked until the password", response.data);
  response = await call("POST", "/v1/developer/unlock", { cookies: owner.browser, body: { password: "wrong password!" }, headers: owner.headers });
  check(response.status === 401 && response.data.error === "invalid_credentials", "a wrong password doesn't open it", response.data);
  response = await call("POST", "/v1/developer/unlock", { cookies: owner.browser, body: {}, headers: owner.headers });
  check(response.status === 401, "no password doesn't open it", response.status);
  response = await call("POST", "/v1/developer/unlock", { cookies: owner.browser, body: { password }, headers: owner.headers, origin: "https://evil.test" });
  check(response.status === 403, "another site can't open it", response.status);
  response = await call("POST", "/v1/developer/unlock", { cookies: owner.browser, body: { password }, headers: owner.headers });
  check(response.status === 200 && response.data.until > Date.now() / 1000 + 3500, "the password opens it for an hour", response.data);
  const elsewhere = new Map();
  await signIn(elsewhere, owner.email, owner.headers);
  response = await call("GET", "/v1/developer/dashboard", { cookies: elsewhere });
  check(response.status === 403, "another browser stays locked", response.status);

  // The dashboard.
  const past = Math.floor(Date.now() / 1000) - 40 * 86_400;
  sql(`UPDATE accounts SET premium_trial_started_at = strftime('%s', 'now') WHERE id = '${ada.id}';
    UPDATE accounts SET premium_trial_started_at = ${past}, activity_complete = 0 WHERE id = '${bruno.id}';
    INSERT INTO patreon_links (account_id, patreon_user_id, patron_status, entitled_cents, linked_at, updated_at) VALUES ('${carla.id}', '11', 'active_patron', 300, 5, 6);
    UPDATE accounts SET premium_lifetime = 1 WHERE id = '${owner.id}';
    UPDATE accounts SET created_at = email_verified_at - 60 WHERE id = '${ada.id}';
    UPDATE accounts SET created_at = email_verified_at WHERE id = '${bruno.id}'`);
  response = await call("GET", "/v1/developer/dashboard", { cookies: owner.browser });
  const board = response.data;
  check(response.status === 200 && board.users?.length === 5, "every account", board.users?.length ?? board);
  const row = (someone) => board.users.find((user) => user.id === someone.id) ?? {};
  check(row(ada).email === ada.email && row(ada).firstName === "Ada" && row(ada).lastName === "Byron" && row(ada).emailState === "confirmed",
    "who they are", row(ada));
  check(row(bruno).emailState === "unchecked", "an address accepted while emails were off isn't called confirmed", row(bruno).emailState);
  check(row(ada).plan === "trial" && row(ada).trial.endsAt - row(ada).trial.startedAt === 7 * 86_400 && row(bruno).plan === "free" &&
    row(bruno).trial.endsAt < Date.now() / 1000 && row(carla).plan === "patreon" && row(carla).patreon.cents === 300 &&
    row(owner).plan === "lifetime" && row(owner).trial === null, "their plan", board.users.map((user) => [user.email, user.plan]));
  check(row(ada).liked === 2 && row(ada).playlists === 1 && row(ada).history === 2 && row(carla).liked === 0, "how much they use the library", row(ada));
  check(row(ada).apps.map((app) => app.platform).sort().join() === "iphone,windows" && row(ada).pageSeenAt > 0, "their apps", row(ada).apps);
  check(row(ada).firstAppAt > 0 && row(ada).firstAppAt <= row(ada).lastSeenAt, "first and last use", row(ada));
  check(row(bruno).firstAppAt === null && row(bruno).lastSeenAt > 0, "the first use of an account from before isn't invented", row(bruno));
  const unused = board.users.find((user) => user.email === squatted);
  check(unused.lastSeenAt === null && unused.firstAppAt === null && unused.firstAppKnown && unused.emailState === "waiting", "never used an app", unused);
  // Three people, and the owner's app above.
  check(board.activity.length === 1 && board.activity[0].people === 4, "people a day", board.activity);
  check(board.music.artists.length === 1 && board.music.artists[0].name === "Cantante Uno" && board.music.artists[0].people === 2 &&
    board.music.songs.length === 1 && board.music.songs[0].people === 2, "music two people heard", board.music);
  check(board.settings.find((setting) => setting.key === "audio.spatial")?.people === 2, "the settings they change", board.settings);
  check(board.downloads?.days?.length === 2 && board.downloads.days[1].platforms.android === 142 && board.downloads.releases.length === 1,
    "the downloads", board.downloads);

  // One person: their days and settings, never what they listen to.
  response = await call("GET", `/v1/developer/users/${ada.id}`, { cookies: owner.browser });
  check(response.status === 200 && response.data.days?.length === 1 && response.data.settings?.["theme.accent"] === "blue" && response.data.sessions === 2,
    "one person", response.data);
  const answers = JSON.stringify([board, response.data]);
  check(!/Brano segreto|Cantante Segreto|Titolo privato|bbbbbbbbbbb/.test(answers), "no song, artist or playlist of one person");
  check(!/pbkdf2|password|token|hash|salt/i.test(answers), "no password or token", answers.match(/pbkdf2|password|token|hash|salt/i)?.[0]);
  response = await call("GET", `/v1/developer/users/${randomUUID()}`, { cookies: owner.browser });
  check(response.status === 404, "nobody by that id", response.status);

  // The downloads failing don't take the rest with them; the hour ends; the database does the cleaning.
  downloadsStatus = 500;
  sql(`UPDATE sessions SET developer_until = strftime('%s', 'now') - 1 WHERE developer_until IS NOT NULL`);
  response = await call("GET", "/v1/developer/dashboard", { cookies: owner.browser });
  check(response.status === 403, "it locks again after an hour", response.status);
  await call("POST", "/v1/developer/unlock", { cookies: owner.browser, body: { password }, headers: owner.headers });
  response = await call("GET", "/v1/developer/dashboard", { cookies: owner.browser });
  check(response.status === 200 && response.data.users.length === 5, "the dashboard without the downloads", response.status);
  sql(`INSERT INTO account_days VALUES ('${ada.id}', '2020-01-01');
    UPDATE account_apps SET last_seen_at = 5 WHERE account_id = '${carla.id}' AND platform = 'other'`);
  response = await call("GET", "/cdn-cgi/local/scheduled?cron=17+3+*+*+*");
  check(response.status === 200, "the daily cleaning ran", [response.status, response.data]);
  await settle();
  const old = sql(`SELECT (SELECT COUNT(*) FROM account_days WHERE day = '2020-01-01') AS days,
    (SELECT COUNT(*) FROM account_apps WHERE platform = 'other' AND account_id = '${carla.id}') AS apps`)[0];
  check(old.days === 0 && old.apps === 0, "old activity is deleted", old);
  response = await call("DELETE", "/v1/account", { cookies: ada.browser, body: { confirm: "ELIMINA IL MIO ACCOUNT" } });
  check(response.status === 204 && sql(`SELECT (SELECT COUNT(*) FROM account_days WHERE account_id = '${ada.id}') +
    (SELECT COUNT(*) FROM account_apps WHERE account_id = '${ada.id}') AS n`)[0].n === 0, "the activity goes with the account");

  // The privacy notice, for everyone.
  response = await call("GET", "/privacy");
  check(response.status === 200 && String(response.data).includes("400"), "the privacy notice", response.status);
} catch (error) {
  crashed(error);
} finally {
  await stop();
  downloads.close();
}
finish();
