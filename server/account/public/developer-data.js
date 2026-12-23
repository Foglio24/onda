// What the developer's dashboard works out from the service's answer (GET /v1/developer/dashboard),
// apart from the page so it's tested without one (test/data.mjs). Days are Italy's, "YYYY-MM-DD".

const daySeconds = 86_400;
const dayFormat = new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Rome", year: "numeric", month: "2-digit", day: "2-digit" });

export const appNames = { iphone: "iPhone", ipad: "iPad", mac: "Mac", android: "Android", windows: "Windows", apple: "Apple", other: "Altro" };
/** The apps the downloads are counted by: an IPA is for the iPhone and the iPad. */
export const downloadPlatforms = ["iphone", "mac", "android", "windows"];
export const downloadNames = { iphone: "iPhone e iPad", mac: "Mac", android: "Android", windows: "Windows", retired: "Versioni ritirate" };
export const lookNames = { seaglass: "Seaglass", classic: "Classico", onda: "Onda" };

export function dayOf(seconds) {
  return dayFormat.format(new Date(seconds * 1000));
}

// Days are counted at noon UTC, where a change of the clocks can't skip or repeat one.
const noon = (day) => Date.parse(day + "T12:00:00Z") / 1000;
const shift = (day, by) => new Date((noon(day) + by * daySeconds) * 1000).toISOString().slice(0, 10);
const monday = (day) => shift(day, -((new Date(noon(day) * 1000).getUTCDay() + 6) % 7));

/** The last `count` days, today included, oldest first. */
export function lastDays(count, now) {
  const today = dayOf(now);
  return Array.from({ length: count }, (_, index) => shift(today, index - count + 1));
}

/** How many of the times fall on each day. */
export function perDay(times, days) {
  const counts = new Map(days.map((day) => [day, 0]));
  for (const time of times) {
    const day = dayOf(time);
    if (counts.has(day)) counts.set(day, counts.get(day) + 1);
  }
  return [...counts.values()];
}

/** Days ({day, values}) added up by week, each named by its Monday. */
export function weekly(rows) {
  const weeks = new Map();
  for (const { day, values } of rows) {
    const start = monday(day);
    const sum = weeks.get(start);
    weeks.set(start, sum ? sum.map((value, index) => value + values[index]) : values);
  }
  return [...weeks].map(([day, values]) => ({ day, values }));
}

/** How many have each value; `of` gives one's values. The most first. */
export function countBy(users, of) {
  const counts = new Map();
  for (const user of users) {
    for (const value of new Set(of(user))) {
      if (value != null) counts.set(value, (counts.get(value) ?? 0) + 1);
    }
  }
  return [...counts].map(([key, people]) => ({ key, people })).sort((a, b) => b.people - a.people || String(a.key).localeCompare(String(b.key)));
}

export function recency(users, now) {
  const steps = [["today", "Oggi", 0], ["week", "Da 1 a 6 giorni fa", 6], ["month", "Da 7 a 29 giorni fa", 29], ["older", "30 giorni fa o più", Infinity]];
  const today = noon(dayOf(now));
  const rows = [...steps.map(([key, label]) => ({ key, label, people: 0 })), { key: "never", label: "Mai usato l'app", people: 0 }];
  for (const { lastSeenAt } of users) {
    const ago = lastSeenAt ? Math.round((today - noon(dayOf(lastSeenAt))) / daySeconds) : null;
    rows[ago === null ? 4 : steps.findIndex(([, , most]) => ago <= most)].people += 1;
  }
  return rows;
}

/** Someone's plan, telling who has already used the trial from who never tried it. */
export function planOf(user) {
  return user.plan === "free" && user.trial ? "ended" : user.plan;
}
export const planNames = { free: "Gratis", ended: "Gratis, prova finita", trial: "In prova", patreon: "Premium (Patreon)", lifetime: "Premium a vita" };
export function plans(users) {
  return Object.entries(planNames).map(([key, label]) => ({ key, label, people: users.filter((user) => planOf(user) === key).length }));
}

/**
 * Someone's apps, without the entry an older version left under "Apple" when a newer one has since
 * said which Apple device it is.
 */
export function appsOf(user) {
  const named = Math.max(0, ...user.apps.filter((app) => ["iphone", "ipad", "mac"].includes(app.platform)).map((app) => app.lastSeenAt));
  return user.apps.filter((app) => app.platform !== "apple" || app.lastSeenAt > named);
}
const recentApps = (user, now) => appsOf(user).filter((app) => now - app.lastSeenAt < 30 * daySeconds);

export function usedApps(users, now) {
  return countBy(users, (user) => recentApps(user, now).map((app) => app.platform)).map((row) => ({ ...row, label: appNames[row.key] ?? row.key }));
}
export function versions(users, now) {
  return countBy(users, (user) => recentApps(user, now).filter((app) => app.version).map((app) => `${appNames[app.platform] ?? app.platform} ${app.version}`))
    .map((row) => ({ ...row, label: row.key })).sort((a, b) => b.people - a.people || a.label.localeCompare(b.label));
}
export function looks(users, now) {
  return countBy(users, (user) => recentApps(user, now).map((app) => app.look)).map((row) => ({ ...row, label: lookNames[row.key] ?? row.key }));
}

/**
 * Sign-ups by week, split between who used the app in the last 14 days and who didn't: the last weeks,
 * from the first sign-up at the most.
 */
export function cohorts(users, now, most = 12) {
  const start = monday(dayOf(now));
  const first = monday(dayOf(Math.min(now, ...users.map((user) => user.createdAt))));
  const count = Math.min(most, Math.round((noon(start) - noon(first)) / (7 * daySeconds)) + 1);
  const weeks = Array.from({ length: count }, (_, index) => ({ day: shift(start, (index - count + 1) * 7), values: [0, 0] }));
  for (const user of users) {
    const week = weeks.find((one) => one.day === monday(dayOf(user.createdAt)));
    if (week) week.values[user.lastSeenAt && now - user.lastSeenAt < 14 * daySeconds ? 0 : 1] += 1;
  }
  return weeks;
}

/**
 * Downloads of each day by platform, then those of no known platform, from the running totals. A total
 * goes down when a release is deleted: that day counts nothing, not less than nothing.
 */
export function downloadsByDay(history) {
  const days = history?.days ?? [];
  return days.slice(1).map((today, index) => {
    const before = days[index];
    const known = downloadPlatforms.map((name) => today.platforms && before.platforms
      ? Math.max(0, (today.platforms[name] ?? 0) - (before.platforms[name] ?? 0)) : 0);
    return { day: today.day, values: [...known, today.platforms && before.platforms ? 0 : Math.max(0, today.total - before.total)] };
  });
}

/** All the downloads by platform; the withdrawn versions are only in the total. */
export function downloadTotals(history) {
  const latest = history?.days?.at(-1);
  if (!latest?.platforms) return [];
  const rows = downloadPlatforms.map((key) => ({ key, people: latest.platforms[key] ?? 0 })).sort((a, b) => b.people - a.people || String(a.key).localeCompare(String(b.key)));
  const retired = latest.total - rows.reduce((sum, row) => sum + row.people, 0);
  return [...rows, ...(retired > 0 ? [{ key: "retired", people: retired }] : [])].map((row) => ({ ...row, label: downloadNames[row.key] }));
}

const plain = (value) => (value ?? "").normalize("NFD").replace(/[^\p{L}\p{N}\s@.]/gu, "").toLowerCase();
const filters = {
  all: () => true,
  premium: (user) => user.plan === "patreon" || user.plan === "lifetime",
  trial: (user) => user.plan === "trial",
  inactive: (user, now) => Boolean(user.lastSeenAt) && now - user.lastSeenAt >= 14 * daySeconds,
  never: (user) => !user.lastSeenAt,
};

/** Who the search and the filter keep: every word, in the name or the email. */
export function matching(users, query, filter, now) {
  const words = plain(query).split(/\s+/).filter(Boolean);
  return users.filter((user) => {
    const about = plain([user.firstName, user.lastName, user.displayName, user.email].filter(Boolean).join(" "));
    return words.every((word) => about.includes(word)) && (filters[filter] ?? filters.all)(user, now);
  });
}
