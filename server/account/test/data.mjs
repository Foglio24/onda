// What the dashboard's page works out from the service's answer (public/developer-data.js).
import { cohorts, countBy, dayOf, downloadsByDay, downloadTotals, lastDays, matching, perDay, plans, recency, usedApps, versions, weekly } from "../public/developer-data.js";
import { checks } from "./local.mjs";
import { retention } from "../src/developer.mjs";

const { check, finish } = checks();
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const at = (iso) => Math.floor(Date.parse(iso) / 1000);
const now = at("2026-12-23T12:00:00Z");
const day = 86_400;
const returned = retention([
  { id: "a", createdAt: at("2026-11-20T23:30:00Z"), firstAppKnown: true },
  { id: "b", createdAt: at("2026-12-15T12:00:00Z"), firstAppKnown: true },
  { id: "c", createdAt: at("2026-11-20T12:00:00Z"), firstAppKnown: false },
], [{ account_id: "a", day: "2026-11-28" }, { account_id: "a", day: "2026-12-21" }], now);
check(same(returned[7], { eligible: 2, returned: 1 }) && same(returned[30], { eligible: 1, returned: 1 }),
  "retention counts the exact Italian calendar day, excludes incomplete and immature accounts", returned);
const app = (platform, version, lastSeenAt = now, look = null) => ({ platform, version, look, firstSeenAt: lastSeenAt, lastSeenAt });
const user = (fields) => ({ email: "a@example.com", firstName: null, lastName: null, displayName: null, createdAt: now, plan: "free",
  trial: null, patreon: null, lastSeenAt: null, apps: [], liked: 0, playlists: 0, ...fields });

check(dayOf(at("2026-12-22T23:30:00Z")) === "2026-12-23", "a day is Italy's", dayOf(at("2026-12-22T23:30:00Z")));
check(same(lastDays(3, now), ["2026-12-21", "2026-12-22", "2026-12-23"]), "the last days", lastDays(3, now));
check(lastDays(200, at("2026-05-01T22:30:00Z")).length === new Set(lastDays(200, at("2026-05-01T22:30:00Z"))).size, "no day twice when the clocks change");
check(same(perDay([now, now - day, now - day, now - 9 * day], lastDays(3, now)), [0, 2, 1]), "how many a day");
const long = lastDays(150, now).map((name) => ({ day: name, values: [1, 2] }));
const weeks = weekly(long);
check(weeks.length < 25 && weeks.reduce((sum, week) => sum + week.values[1], 0) === 300 && weeks.at(-1).day === "2026-12-21", "weeks start on Monday and lose nothing", weeks.at(-1));

const people = [
  user({ lastSeenAt: now - 60, plan: "trial", trial: { startedAt: now - day, endsAt: now + 6 * day }, apps: [app("iphone", "1.52.0"), app("apple", "build 125", now - 5 * day)] }),
  user({ lastSeenAt: now - 3 * day, plan: "patreon", createdAt: now - 20 * day, apps: [app("windows", "1.14.0", now - 3 * day), app("apple", "build 125", now - 3 * day)] }),
  user({ lastSeenAt: now - 20 * day, trial: { startedAt: now - 30 * day, endsAt: now - 23 * day }, createdAt: now - 40 * day, apps: [app("android", null, now - 20 * day)] }),
  user({ lastSeenAt: now - 90 * day, createdAt: now - 100 * day, apps: [app("windows", "1.2.0", now - 90 * day)] }),
  user({ plan: "lifetime", createdAt: now - 2 * day }),
];
check(same(recency(people, now).map((row) => row.people), [1, 1, 1, 1, 1]), "when they were last active", recency(people, now));
check(same(plans(people).map((row) => [row.key, row.people]), [["free", 1], ["ended", 1], ["trial", 1], ["patreon", 1], ["lifetime", 1]]), "plans", plans(people));
check(same(usedApps(people, now).map((row) => [row.key, row.people]), [["android", 1], ["apple", 1], ["iphone", 1], ["windows", 1]]),
  "apps of the last month, an older entry of the same phone left out", usedApps(people, now));
check(same(versions(people, now).map((row) => row.label), ["Apple build 125", "iPhone 1.52.0", "Windows 1.14.0"]), "versions in use", versions(people, now));
const made = cohorts(people, now, 4);
check(made.length === 4 && made.at(-1).day === "2026-12-21" && same(made.at(-1).values, [1, 1]) && same(made[0].values, [1, 0]),
  "sign-ups by week, still active or not", made);
check(cohorts(people.slice(0, 2), now).length === 4, "the weeks start from the first sign-up", cohorts(people.slice(0, 2), now).length);
check(same(countBy(people, (one) => one.apps.map((used) => used.look)), []), "nothing to count", countBy(people, (one) => one.apps.map((used) => used.look)));

const history = { days: [
  { day: "2026-12-20", total: 100 }, { day: "2026-12-21", total: 110 },
  { day: "2026-12-22", total: 130, platforms: { iphone: 60, mac: 10, android: 30, windows: 20 } },
  { day: "2026-12-23", total: 129, platforms: { iphone: 55, mac: 12, android: 33, windows: 20 } },
] };
const downloads = downloadsByDay(history);
check(same(downloads.map((one) => [one.day, ...one.values]), [["2026-12-21", 0, 0, 0, 0, 10], ["2026-12-22", 0, 0, 0, 0, 20], ["2026-12-23", 0, 2, 3, 0, 0]]),
  "downloads by day: the platforms from when they're known, never below zero", downloads);
check(same(downloadTotals(history).map((row) => [row.key, row.people]), [["iphone", 55], ["android", 33], ["windows", 20], ["mac", 12], ["retired", 9]]),
  "downloads by platform, the withdrawn versions apart", downloadTotals(history));
check(downloadsByDay(null).length === 0 && downloadTotals(null).length === 0, "without the counts");

const named = user({ firstName: "Zoë", lastName: "D'Àngelo", email: "zoe@example.com", plan: "trial", lastSeenAt: now });
check(matching([named, ...people], "dangelo zoe", "all", now)[0] === named && matching([named, ...people], "d'angelo", "all", now).length === 1 &&
  matching([named, ...people], "ZOE@", "all", now).length === 1, "searching by name, without accents, or email");
check(matching([named, ...people], "", "trial", now).length === 2 && matching(people, "", "premium", now).length === 2 &&
  matching(people, "", "inactive", now).length === 2, "filters", matching(people, "", "inactive", now).length);
finish();
