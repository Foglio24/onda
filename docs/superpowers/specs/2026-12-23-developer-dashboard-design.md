# Developer dashboard: design

Approved by the owner on 2026-12-23 ("A", plus first name, surname and useful charts).

## What and why

A page of the reserved area that only the owner's account can open. It answers: how many people use
Seaglass, who they are, whether they come back, who has Premium or tried it, on which devices and
versions, and what works. Read-only, in Italian (its one reader is Italian).

## Goals

- **Today at a glance:** accounts, active people, Premium, free trials, downloads.
- **Over time** (7, 30, 90 days, all): sign-ups, active people, downloads by platform.
- **People:** when they were last active, plan, apps and versions, look, sign-ups by week still active.
- **Music, without names:** artists and songs that at least two people played, and how many did.
- **Each person:** name and surname, email, sign-up, first and last use of the app, plan, trial,
  Patreon and YouTube links, apps with versions, library sizes, settings they changed.

## Not goals

- What one person listens to: neither the API nor the page gives titles for a single account.
- Changing or deleting anything from the dashboard.
- When someone downloaded the app: GitHub's counts are anonymous. The first use of the app stands in.
- People without an account: nothing is known about them, and nothing is added to know it.

## Decisions

- **Who:** a flag on the account (`accounts.developer`), set in the database like Premium for life,
  never an address in this public repository. Checked by the server on every request: anyone else gets
  a 404, on the page and on the API. Only the browser's session works, not an app's token.
- **Password again:** the session opens the dashboard for an hour after the password (rate limited).
- **Activity:** an authenticated request notes the app (platform, version, look), when it was first and
  last seen (written at most every 15 minutes) and the day. No device identifier, no address. Days and
  apps not seen for 400 days are deleted; everything goes with the account.
- **How the platform is known:** the apps send `X-Seaglass-App: <platform>/<version>; look=<look>`. Versions
  without it are told apart by their HTTP client: Apple (with the build), Android or Windows.
- **Names:** sign-up gets optional name and surname fields (2 accounts of 21 had filled them in).
- **Downloads:** the counter's workflow also keeps a history by day and platform in the
  `download-stats` branch, which the service reads. Days before today have the total only.
- **Privacy:** a notice at `/privacy` (Italian and English) says all this, linked from sign-up and the
  footer. "Scarica i tuoi dati" includes the activity.

## Approaches considered

1. **A page of the account service (chosen):** same sign-in, same database, nothing new to host.
2. Cloudflare Access in front of a separate page: a second sign-in and more to set up, for one reader.
3. A third-party analytics service: sends people's data elsewhere, and doesn't know accounts or plans.

## Building order

1. Migration 0007, activity, names at sign-up, the data export (tests first).
2. The developer API (tests first), then the page and its charts, checked in Chromium.
3. The downloads' history; the privacy notice; README, SECURITY.md, HANDOFF.md.
4. The header in the Android and Windows apps, then iPhone, iPad and Mac after 1.52.0.
