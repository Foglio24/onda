# Seaglass account service

A Cloudflare Worker with a D1 database. It gives Seaglass accounts, as Spotify does:

- **The account page** (`/account`): sign up, log in, reset the password, edit the first name,
  last name and display name, change the password, get Premium (Patreon), download the data,
  sign out everywhere and delete the account. Everything about the account is managed here.
- **The app** (iPhone, iPad and Mac) signs in through the page, then only shows the account
  (name, email, plan, last sync) and signs out. It syncs the library (liked songs, playlists,
  history) and some preferences.
- **Seaglass Premium** is a Patreon membership of Seaglass's campaign, linked on the page: an
  active paid membership (at least `PREMIUM_MIN_CENTS` a month, any paid tier by default) is
  Premium. In the app it unlocks AutoMix and playlist Mixes (both beta features), importing playlists from
  links, song recognition, lyrics translation, AI karaoke and Tempo. The app locks them only when the service says Premium can be
  bought (`premiumEnabled` in `/v1/status`: Patreon set up, with `PATREON_URL`).
- **The free trial**: an account can have Premium free for seven days, once (`POST /v1/premium/trial`,
  from the page or an app). Nothing is paid and nothing renews; `membership.trial` says whether it's
  available, active and when it ends, and `trialDays` in `/v1/status` offers it before signing in. It's offered only while
  Premium can be bought. Deleting the account deletes this too.
- **Concerts** (`/v1/events?artist=…`, signed in or not): an artist's upcoming concerts for the
  classic player's "Eventi dal vivo", from Ticketmaster's Discovery API with the service's key.
  Only the artist's name comes in (the app works out which concerts are near on the device), the
  answer is kept at Cloudflare's edge for six hours, and lookups that miss it are limited to 30 a
  minute per address.
- **Lyrics translations** (`POST /v1/translate` with `{lines, target}`, signed in, Premium when
  Premium can be bought): for the Windows app, which has no translator of its own (the iPhone and
  Android apps translate on the device). The song's language is recognised from its script and
  commonest words; Workers AI's `@cf/meta/m2m100-1.2b` translates each different line once (the
  deploy adds the `AI` binding; it uses the account's Workers AI allowance). Each song's
  translation is kept at Cloudflare's edge for a week.
- **YouTube playlists** (`/v1/youtube…`): the page links a Google account through Google's own
  sign-in (OAuth as a web app, the read-only `youtube.readonly` scope), and the apps then list
  its playlists (`GET /v1/youtube/playlists`: its own, up to 200, and `LL`, its liked videos) and
  their songs (`GET /v1/youtube/playlists/<id>?page=…`, 200 a call), through YouTube's official
  Data API, to import them into the library. Nothing is written to the YouTube account. Each
  page of 50 costs one unit of the Google project's daily quota (10,000 by default), and an
  account can make 60 such requests a minute.

- **"Ascolta insieme"** (`/v1/rooms…`, signed in or not): rooms where everyone hears the same song at the same moment.
  Each is a Durable Object that passes on what its holder's app says is playing; the music comes to each person from
  their own YouTube Music. The page behind a room's link is `/r/<code>`. Messages, limits and waits are in
  [the design](../../docs/superpowers/specs/2026-12-26-listen-together-design.md). They run on Cloudflare's free plan, within its
  daily limits (100,000 requests, twenty messages counting as one): past them rooms answer `503 rooms_unavailable`
  until midnight UTC, and the rest of the service goes on.

- **Onda Web** (`/play`) uses the same Onda account for saved playlists, likes and listening
  history. Playlist owners can publish a revocable listening link (`/p/<token>`) and issue
  single-use invitations (`/s/<token>`) with read or edit access. Collaborative playlists are
  stored separately. Saving a copy adds a regular playlist to the synced library.
  Web Jam uses the existing rooms service. Each listener uses their own visible YouTube player
  and enables audio on their device. Browser autoplay rules and YouTube video restrictions apply.

## Layout

| Path | What it is |
| --- | --- |
| `src/index.mjs` | Routes, the page's security headers, the daily cleanup |
| `src/auth.mjs` | Accounts, passwords (PBKDF2), sessions, the app's sign-in (a code exchanged with a verifier, as PKCE) |
| `src/sync.mjs` | Synced records, with revisions: a stale write gets `409` and the current record |
| `src/spotify.mjs` | Which playlists follow one on Spotify (`/v1/sync/spotify`), in a record of their own: apps that don't know them rewrite the library's as a whole |
| `src/patreon.mjs` | Patreon's OAuth link and its signed webhook |
| `src/events.mjs` | An artist's concerts, from Ticketmaster |
| `src/translate.mjs` | Lyrics translations for the Windows app (Workers AI) |
| `src/youtube.mjs` | The YouTube link (Google's OAuth) and the playlists, from YouTube's Data API |
| `src/shared-playlists.mjs` | Collaborative playlists, member roles and revocable links |
| `src/rooms.mjs` | "Ascolta insieme": opening, finding and joining rooms, and the room itself |
| `src/activity.mjs` | Which apps an account uses, and on which days |
| `src/developer.mjs` | The developer's dashboard: its access and its numbers |
| `public/` | The account page and the privacy notice (Italian and English), the dashboard (Italian) |
| `migrations/` | The D1 schema |
| `scripts/cloudflare.mjs` | Finds the domain and the database for the deploy workflow and the app's build |
| `test/` | `run.mjs`, the whole service end to end on a local copy (Miniflare), `developer.mjs`, activity and the dashboard on another, `data.mjs`, the dashboard's sums, and `rooms.mjs`, the rooms; `all.mjs` runs them together |

## Running it locally

```sh
cd server/account
npm ci
npm test                 # the end-to-end checks
npm run migrate:local    # then: npx wrangler dev --local-protocol https
```

The standalone browser suite uses a local Worker and a fake YouTube catalogue and player.
Run `npm ci` in `site`, install a Playwright browser with `npx playwright install chromium`,
then run `node tests/web-player.mjs` from `site`.

## Deploying

`.github/workflows/account.yml` tests every change and deploys from `main`. It finds the
domain on the Cloudflare account and serves the service at **`account.<domain>`** (a Worker
custom domain: Cloudflare creates the DNS record and the certificate), creates the
`seaglass-account` D1 database the first time and applies its migrations. Without a domain it
uses `seaglass-account.<subdomain>.workers.dev`. Today it is `https://account.mystudioappweb.com`,
which `project.yml` gives the app; the app's build (`build.yml`) asks Cloudflare for the same
address and puts it in the app.

### 1. Cloudflare API token (required)

Cloudflare dashboard › My Profile › API Tokens › Create Token › Custom token, with:

- Account › **Workers Scripts** › Edit
- Account › **D1** › Edit
- Account › **Account Settings** › Read
- Zone › **Workers Routes** › Edit, Zone › **DNS** › Edit, Zone › **Zone** › Read (on the domain)

Add it to the GitHub repository as the secret **`CLOUDFLARE_API_TOKEN`**. If the token opens
more than one account, also add the variable `CLOUDFLARE_ACCOUNT_ID`. With more than one domain,
the first one alphabetically is used: set the variable `SEAGLASS_ACCOUNT_DOMAIN` (for example
`account.example.com`) to choose.

### 2. Patreon, for Premium (optional: without it Premium "is coming soon" and the app keeps every feature unlocked)

1. On <https://www.patreon.com/portal/registration/register-clients>, create a client with the
   redirect URI `https://account.<domain>/v1/patreon/callback`.
2. On <https://www.patreon.com/portal/registration/register-webhooks>, add a webhook to
   `https://account.<domain>/v1/patreon/webhook` with the `members:create`, `members:update`,
   `members:delete`, `members:pledge:create`, `members:pledge:update` and
   `members:pledge:delete` triggers.
3. In GitHub add the secrets `PATREON_CLIENT_ID`, `PATREON_CLIENT_SECRET` and
   `PATREON_WEBHOOK_SECRET` (the webhook's secret), and the variables `PATREON_URL` (the
   campaign's page, `https://www.patreon.com/<name>`), `PATREON_CAMPAIGN_ID` and, optionally,
   `PREMIUM_MIN_CENTS` (the least a tier pays a month to be Premium, in cents).
4. Run the "Account service" workflow again.

### 3. Email (optional: password reset and email confirmation)

Without it, accounts work at once, and a forgotten password goes through support (the page
says to write to `SUPPORT_EMAIL`). With it, "Forgot your password?" emails a six-digit code
(valid 15 minutes, five tries, one email a minute), and new accounts confirm their address
with a link.

The free way is [Resend](https://resend.com) (free plan: 100 emails a day, 3,000 a month):

1. Create a Resend account, add the domain (Domains › Add Domain) and let Resend add its DNS
   records to Cloudflare (or copy them into Cloudflare's DNS), then wait for "Verified".
2. Create an API key with "Sending access" and add it to GitHub as the secret `RESEND_API_KEY`.
3. Set the variable `SEAGLASS_EMAIL_FROM`, for example `Seaglass <no-reply@<domain>>`.
4. Run the "Account service" workflow again.

Without `RESEND_API_KEY`, `SEAGLASS_EMAIL_FROM` uses Cloudflare's Email Service instead, which
sends to any address only on the Workers Paid plan.

### 4. Web catalogue search

The web player searches music videos through the YouTube Data API v3. It uses the optional
`YOUTUBE_DATA_API_KEY` repository secret when configured. Otherwise the user can link their
Google account through the account page. Restrict the key to YouTube Data API v3.
Each search page consumes 100 units of the Google project's daily quota. The IFrame Player
can also open a supported YouTube video link without using catalogue search.

To check the real catalogue without deploying, run the **Account service** workflow for the
candidate branch with `live_youtube=true` and `deploy=false`. The check needs the
`YOUTUBE_DATA_API_KEY` secret. It makes one authenticated search from an isolated local
Worker and checks the metadata response. It loads no YouTube player or media.

### Premium for life

An account can have Premium without Patreon (the creator's): set `premium_lifetime` in the
database, for example with `npx wrangler d1 execute DB --remote -c wrangler.deploy.jsonc
--command "UPDATE accounts SET premium_lifetime = 1 WHERE email_normalized = '<email>'"`.

### The developer's dashboard

`/developer` shows sign-ups, activity, plans, apps, downloads and the list of accounts, for one account
only: set `developer` in the database, as for Premium for life, with
`--command "UPDATE accounts SET developer = 1 WHERE email_normalized = '<email>'"`. That account finds
"Sviluppatore" in its account page, and types its password again to open it. The rules it keeps to are
in [SECURITY.md](../../SECURITY.md).

- Activity (`src/activity.mjs`) comes from the apps' own requests: the `X-Seaglass-App` header
  (`iphone/1.52.0; look=onda`), or the User-Agent for the versions that don't send it. It starts with
  migration 0007: what came before isn't known, and the page says so.
- Downloads are GitHub's counts, kept by day and platform in the `download-stats` branch by
  `.github/workflows/download-count.yml` (`DOWNLOADS_URL`). They are anonymous and include updates.

### 4. Support

`SUPPORT_EMAIL` in `wrangler.jsonc` is the address the page and the app give for help.

### 5. Concerts (optional: without it the classic player shows no "Eventi dal vivo")

1. Sign up at [developer.ticketmaster.com](https://developer.ticketmaster.com) (free) and open
   My Apps: the app it made has a "Consumer Key".
2. Add it to GitHub as the secret `TICKETMASTER_API_KEY` and run the "Account service" workflow
   again. The key stays a Worker secret: the app never sees it.

### 6. YouTube playlists (optional: without it the apps don't offer "Dal tuo account YouTube")

1. In the [Google Cloud console](https://console.cloud.google.com), create a project (for example
   "Seaglass"), open **APIs & Services › Library** and enable **YouTube Data API v3**.
2. **Google Auth Platform › Branding** (the "OAuth consent screen"): the app's name (Seaglass),
   a support email, the logo, the home page (`https://<site>`), the privacy policy's link and
   the authorized domain (the site's and the account service's). **Audience**: External; while
   it is in **Testing**, add the Google accounts that may link (up to 100) as test users.
   **Data Access**: add the scope `https://www.googleapis.com/auth/youtube.readonly`.
3. **Clients › Create client**: "Web application", with the authorized redirect URI
   `https://account.<domain>/v1/youtube/callback`. Copy its client ID and client secret.
4. Add them to GitHub as the secrets `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` and run the
   "Account service" workflow again.

While the app is in Testing, Google ends each sign-in after 7 days: the page and the apps then
ask to link YouTube again. Publishing it ("In production") needs Google's verification of the
sensitive scope (the privacy policy, a short video of the sign-in); until then Google shows the
user a warning that the app isn't verified, and at most 100 accounts can link.

## Security

Passwords are hashed with PBKDF2-SHA256 (100,000 iterations, the most Cloudflare allows) and a salt per account. Sessions,
sign-in codes, Patreon states and email links are stored as SHA-256 hashes only. The page's
session cookie is `__Host-`, `HttpOnly`, `Secure` and `SameSite=Lax`, and every write made with
it must come from the page's own origin. The app's sign-in ends with a one-time code that only
the verifier the app kept can exchange. Patreon's tokens are used once and never stored; its
webhook is accepted only with a valid signature. Sign-in requests are rate-limited per IP.
Google's refresh and access tokens for a linked YouTube account are stored encrypted (AES-GCM,
with a key derived from `GOOGLE_CLIENT_SECRET` by HKDF), never logged, and revoked at Google when
YouTube is unlinked or the account deleted; linking finishes only in the browser, signed in to the
account, that started it.
