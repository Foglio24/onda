# Security

## Supported versions

Security fixes go into the latest release of each app: the newest `vX.Y.Z` release for iPhone and
iPad, and the newest `android-vX.Y.Z` release for Android.

## Reporting a vulnerability

Please report it privately, through
[GitHub's private vulnerability reporting](https://github.com/Foglio24/onda/security/advisories/new).
Don't open a public issue. Include the version, the device and steps to reproduce it.

In scope:

- the two apps;
- this repository's workflows;
- the published IPA and APKs;
- the AltStore source.

Out of scope:

- YouTube Music, Last.fm, LRCLIB and GitHub themselves;
- sideloading tools;
- problems that need a jailbroken or rooted device.

## How Seaglass handles data

- **An optional account, no third-party analytics.** Seaglass contains no analytics or advertising
  code, and without an account nothing is recorded: the library, playlists, downloads, listening
  history and settings stay on the device.
  On iPhone, iPad and Mac the user can sign in to a Seaglass account (the service in
  `server/account`, on Cloudflare): liked songs, playlists (name and songs), the listening
  history and some listening preferences are then kept on it and synced between devices.
  Downloads, playlist covers and Mixes stay on each device. The account is managed on its web
  page (name, password, the Premium subscription on Patreon, deleting it, downloading its data);
  deleting it deletes everything synced at once.
- **What the account service records about use.** For a signed-in account: which apps it uses
  (platform, version, chosen look), the first and last time of each, and the days of use, deleted
  after 400 days. No device identifiers and no location. The developer sees them on a dashboard (rules
  below), and the privacy notice (`/privacy` on the account page) says so. Change the notice together
  with anything that changes what is kept or who sees it.
- **Network.** The apps talk only to:
  - YouTube Music (`music.youtube.com`, and `www.youtube.com` and Google's media hosts for
    streams);
  - LRCLIB (`lrclib.net`) for lyrics (and the song's own lyrics tab on YouTube Music, in the
    first item);
  - Last.fm (`ws.audioscrobbler.com`, `www.last.fm`), only when the user connects it with their
    own API key;
  - ListenBrainz (`api.listenbrainz.org`), only when the user connects it with the
    token of their own page there: the title, artist, album and length of what they listen to, and when;
  - Spotify's and Apple Music's public pages (`open.spotify.com`, `music.apple.com` and their
    short links), when the user imports a playlist from a link, and with them Apple's public search service
    (`itunes.apple.com`) when the user pastes the link of one song in Search: only the song's number and country;
  - Spotify's own web player (`accounts.spotify.com`, `open.spotify.com` and the hosts its page
    loads), only when the user imports from their Spotify account and
    then to keep the playlists (and the liked songs) they chose to keep in sync, those imported from a
    public link too (see below); and
    Spotify's image servers (`*.scdn.co`, `*.spotifycdn.com`) for the picture of a playlist imported
    from it, used as its cover;
  - on Android and Windows, a Google Cast device on the user's own network, only when the user picks it in "Ascolta su"
    (rules below);
  - GitHub, to check for updates: the latest release's description file (`Seaglass-release.json`,
    among its downloads), else the GitHub API;
  - the Seaglass account service (`account.<domain>`, set at build time), when the user
    signs in; and, signed in or not, for the concerts under the classic player, to which only
    the artist's name is sent (the service asks Ticketmaster with its own key, which the app
    never has); and for "Ascolta insieme", when the user opens or joins a room, or each time
    the app is opened if the user turned on "Apri una stanza all'avvio" (rules below).
  - Shazam (`amp.shazam.com`), only when the user starts song recognition on iPhone, iPad, Mac
    or Android. Only a locally generated audio fingerprint is sent, not the recorded audio. Artwork
    and optional catalog links in the response are accepted only over HTTPS.
- **Last.fm credentials.** On iOS the Last.fm API secret and session key are kept in the
  Keychain; on a Mac, in the Mac's login keychain (the app is signed without the
  entitlements the iOS keychain needs there).
- **ListenBrainz's token** is kept as Last.fm's credentials are: in the Keychain, encrypted with a key of
  the Android Keystore, or by Windows for its user. Listens that couldn't be sent wait in a file on the device
  (`listenbrainz-pending.json`), deleted on disconnecting.
- **Listening history on the device.** The plays the recaps count stay on the device: the latest in one
  file, the older ones in another (`listening-archive.jsonl`). Clearing the history, or a
  song from it, clears both. They aren't synced: the account gets the latest plays, as its notice says.
- **Account sign-in.** The app signs in through the account page in a private sign-in sheet
  (`ASWebAuthenticationSession`, never sharing the browser's cookies). The page returns a
  one-time code to the app's callback, which only the verifier the app generated can exchange
  (as PKCE). The resulting session token is kept like Last.fm's credentials, in the Keychain.
  The service stores passwords as PBKDF2-SHA256 hashes with a salt per account, and sessions,
  codes and email links only as SHA-256 hashes. Patreon's tokens are used once and not kept.
  The address-confirmation links and password-reset codes are emailed through Resend (or
  Cloudflare's Email Service); a reset code lasts 15 minutes and five tries.
- **YouTube account.** On the account page the user can link a Google account, to import their
  YouTube and YouTube Music playlists. The sign-in is on Google's own page (OAuth, the read-only
  `youtube.readonly` scope). The account service, not the app, then reads the playlists from
  YouTube's official Data API (`oauth2.googleapis.com`, `www.googleapis.com`) and gives the app
  their names and songs. Google's tokens stay on the service, encrypted, until the user unlinks
  YouTube or deletes the account (both revoke them at Google); the app never sees them. Nothing is
  ever written to the YouTube account, and imported playlists are ordinary library playlists.
- **Spotify account.** Importing from a Spotify account signs in on Spotify's own page, in a web
  view with a data store of its own (never Safari's cookies or other sites'). Seaglass never sees
  the password and keeps no token: the page holds the sign-in, and Seaglass reads the playlists
  by asking Spotify from inside that page, with the token it already uses. Nothing is ever
  written to the account. **Esci da Spotify** in the import sheet deletes that data store. To keep
  imported playlists in sync, Seaglass loads the same page, unseen, when it comes to the
  foreground (at most every six hours, or on **Sincronizza ora**), reads the linked playlists and
  closes it; it never runs in the background. Which Seaglass playlist is linked to which Spotify
  playlist, and the songs that one had at the last sync, is kept in a file on the device
  (`spotify-links.json`) and, with a Seaglass account, in it (`/v1/sync/spotify`: only the playlist's
  Spotify address, its name, and each song's name with its YouTube video). Nothing of the Spotify
  sign-in ever goes there: the account's playlists need signing in to Spotify again on a new installation.
  A playlist imported from a public link is kept in sync the same way without an account: Seaglass reads
  Spotify's public page first, and loads the player, signed out, only for a playlist that page doesn't show
  whole (it stops at 100 songs). It is a visitor there, as anyone opening the link in a browser is.
  Besides playlists, the import reads (only what the user ticks) the liked songs, the playlists
  Spotify's Home shows, saved albums, followed artists and podcasts; albums, artists and podcasts
  are looked up on YouTube Music by name, and kept on the device (`saved-catalog.json`, the podcasts
  followed), not synced.
  On Android the sign-in is in the app's web view, which nothing else in Seaglass uses, and is left
  out of Android's backups; only `open.spotify.com` gets Seaglass's script and can talk to the app,
  never the page where the password is typed (Spotify's page for email and password: the one it opens by
  default, a code by email, fails inside an app); the page is closed as soon as the playlists are read,
  and **Esci da Spotify** deletes its cookies and data. On Windows the page is a Microsoft Edge window
  with a profile of its own (never the user's), and Seaglass sends the player's queries itself, with
  its token, to `spotify.com` hosts only; the token stays in memory, and **Esci da Spotify** deletes the
  profile. Both read the playlists the user ticks and nothing else, and keep them in sync as above, while Seaglass is
  open: the public ones of up to 100 songs from Spotify's public page, the others only while the user is signed in to
  Spotify there (no visitor's player, as on the iPhone). The links are kept in the same file and account record.
- **Spotify listening history.** The recap can add the history files of Spotify's data download,
  which the user picks in the Files picker. They are read as untrusted data (JSON, loosely, only
  the song, artist, time and length of each play; files over 200 MB are skipped) and kept on the
  device only (`spotify-history.json`), never sent anywhere or synced; the recap deletes them on request.
- **Your own songs.** A folder the user picks in the Files picker is kept as a bookmark (with the
  access the picker gave, on iPhone and iPad). The apps only read the audio files in it, their tags
  and their embedded covers (the covers are kept, small, in the app's own folder); they never write
  to, copy out of or delete from the folder. The app's own folder (Documents/Musica, shown in Files)
  is read the same way, and "Aggiungi file…" moves the copies the system made of the files the user
  picked into it, which the user can delete in Files. The songs' names, tags and covers aren't sent anywhere or
  synced to the account, and the apps make no request to YouTube Music for them. As for any song
  played, the title and artist go to LRCLIB for lyrics, and to Last.fm when the user connected it.
- **Concerts near you.** The classic player asks for the device's location only after a tap on
  "Mostra gli eventi vicino a te": when in use, approximate by default. The position stays in
  memory on the device, where the artist's concerts are compared with it; it is never sent,
  stored or logged. A concert opens its ticket page in the browser.
- **Lyrics translation.** It runs on the device: Apple's Translation framework on iOS, ML Kit on
  Android.
- **New releases.** Off until the user turns it on. Once a day the app reads from YouTube Music the
  pages of the (at most 12) artists listened to most, and compares their albums with a file on the
  device (`known-releases.json`). The notifications are made on the device: there is no push
  service, and nobody else learns who the artists are.
- **Lyrics kept with downloads** are one `.lrc` file per song in the app's own folder, named by the
  video ID, which is checked (`[A-Za-z0-9_-]`) before it becomes a file name.
- **Lyrics the user writes or corrects** are kept the same way, in a folder of their own. They stay on the
  device: nothing is sent to LRCLIB or to the account.
- **Listening statistics** are worked out on the device from the history already there; nothing is sent.
- **Song recognition.** The microphone is requested only after a tap on the recognition control.
  A short recording stays in the app's private temporary folder and is deleted after generating
  its fingerprint, on cancellation and on errors; on Android it is only ever in memory. Capturing stops on dismissal, backgrounding,
  interruption or app termination. There is no continuous or background listening, account,
  shared API credential or paid provider. The community Shazam endpoint is unofficial; refusals
  and rate limits stop the request, without client rotation or automatic retries. The songs recognized
  (title, artist, cover and links; never the sound) are listed in a file on the device, at most 200, until
  the user removes them; the list isn't synced.

## Security review guidelines

Treat a change that breaks any of these as **P0** (secrets, updates) or **P1** (everything else).

### Secrets

- Never commit private keys, keystores (`.jks`, `.p12`, `.keystore`), API keys, tokens or
  passwords. Signing keys don't go in `android-builds` or any other branch either.
- The only key material in the repository is the public certificate
  `android/signing/seaglass-cert.pem`. The Android signing key lives in the
  `ANDROID_SIGNING_KEY` secret. The App Store Connect key that signs and uploads TestFlight's
  builds lives in `APPSTORE_PRIVATE_KEY` (with `APPSTORE_KEY_ID`, `APPSTORE_ISSUER_ID` and
  `APPLE_TEAM_ID`): it can do anything on the owner's Apple developer account, so in
  `testflight.yml` only the job that signs and uploads sees it, on `main`, and that job runs no
  third-party action or build tool. Apple keeps the distribution certificate: none is stored. The
  signed app is never kept as an artifact, and Apple's messages reach the public log without the
  account holder's name or email (`Tools/TestFlight/upload.sh`).
- The Mac app is signed with the owner's Developer ID certificate, whose private key lives in the
  `MACOS_CERTIFICATE_P12` secret (its password in `MACOS_CERTIFICATE_PASSWORD`). Who has them can sign
  any Mac app in the owner's name. Only `build.yml`'s `mac-sign` job sees them, and the App Store
  Connect key it sends the app to Apple's notary service with: on `main`, with no third-party action
  or build tool, in a keychain deleted right after. The owner's name is in the app's signature (they
  know, and agreed), never in the public log (`Tools/MacSigning/sign.sh`). Don't loosen any of this,
  and don't publish a Mac app that isn't notarized.
- The edition for Apple's review saves no media from YouTube (Apple's guideline 5.2.3): the code
  that downloads isn't compiled in it. The complete TestFlight edition is exported with
  `testFlightInternalTestingOnly` and is limited to internal testers. The upload verifies the
  archive's edition and download code before signing and checks the signed binary again. Keep
  the download code out of anything that can be sent to Apple for review.
- Apple granted CarPlay's audio entitlement for what the request said (`Tools/TestFlight/REVIEW.md`): lists, and the
  system's Now Playing page. On the car's screen (`Seaglass/Car`) never show lyrics, video, messages or anything to type,
  and declare the entitlement only in what Apple signs for the owner's account
  (`Entitlements/SeaglassTestFlight.entitlements`), never in the IPA or in the Mac app.
- Credentials the user enters (Last.fm) and the account's session token go in the Keychain on
  iOS (the login keychain on a Mac),
  never in `UserDefaults`, files in Documents, logs or diagnostics. The same applies on Android when Last.fm arrives:
  encrypted storage, never plain preferences or logs.

### Updates

- The iOS updater reads only `api.github.com/repos/Foglio24/onda`, and the IPA it downloads is
  that release's own asset.
- The Android updater (`SelfUpdate`) reads only that repository's `android-v*` releases and installs
  updates itself. It downloads only the release's own APK, from
  `https://github.com/Foglio24/onda/releases/download/android-v<version>/`. The file's size and
  SHA-256 must match what the GitHub API gives for that asset (a release without them opens in the
  browser instead). The APK must then be Seaglass's package, of the release's version, with a higher
  version code than the installed app, and signed with the installed app's certificate. Only then is
  it handed to Android's `PackageInstaller`, which checks the signature again. Don't drop or loosen
  any of these checks.
- The Mac updater (`AppUpdater.updateMac`, with the AppKit plug-in in `Mac/Bridge`) installs
  updates itself. It downloads only the latest release's own `Seaglass-mac.zip`, from
  `https://github.com/Foglio24/onda/releases/download/`. The file's size and SHA-256 must match
  what the GitHub API gives for that asset. Once unzipped, the app must have Seaglass's bundle
  identifier and the release's version, and pass `codesign --verify --deep --strict`. Only then
  does it replace the app, and it is never run before that. Don't drop or loosen any of these
  checks.
- Never point any updater at another host, mirror or repository, and never install or run
  downloaded code any other way.
- APKs are signed with the key whose certificate is `android/signing/seaglass-cert.pem`. The
  Android workflow checks that certificate and the version before publishing. Don't weaken or
  skip that check, and don't publish an APK signed with another key: it couldn't update the
  installed app.

### Network

- HTTPS only:
  - no App Transport Security exceptions on iOS;
  - no cleartext traffic and no `networkSecurityConfig` that allows it on Android;
  - no custom trust managers, hostname verifiers or certificate pinning bypasses, but for one: Google Cast on Windows
    (below).
- Logs and the diagnostics the user can share must not contain credentials, Last.fm session
  keys, YouTube `visitorData` or full stream URLs (they carry the device's IP address).

### Untrusted input

Everything that comes from the network or from the user's files is untrusted:

- InnerTube responses;
- lyrics;
- imported playlist files and links;
- links shared to the app (`music.youtube.com` on Android);
- GitHub release data.

Parse it defensively: no crashes on unexpected values, sizes bounded before reading, no
unbounded recursion.

When an ID or a title from such input is used in a file name or path (downloads, cached
analyses, exported files), it must be validated, so `..` or `/` can never leave the app's
folder. For example, a YouTube video ID matches `[A-Za-z0-9_-]{11}`.

### Android components

- Exported components stay as they are:
  - the launcher activity with its `music.youtube.com` and `seaglass://r/` link filters;
  - the Media3 `PlaybackService`. Any app may control the playback, as with every music app; the library
    (playlists, favourites, history) is browsed only by Android itself, Android Auto, cars and Google's
    assistant (`LibraryCallback.mayBrowse`: their permissions, or a package name Android confirms);
  - `ArtworkProvider`, which gives the car's screen the covers: read-only, and only pictures from
    YouTube's image hosts, never the user's files.
- New components are `exported="false"` unless another app must reach them.
- `PendingIntent`s are immutable unless they must be mutable.
- Intent extras (including the CI `scene` extras) may only navigate and start playback. They
  must never delete data, change credentials, or read or write files outside the app.

### Listening together

- A room (`src/rooms.mjs`) keeps the names typed, the queue with who added each song, the place in it and who hears it from
  the holder's device, only while it is open. Nothing ties them to an account, nothing is logged, and the audio never goes
  through it. Keep `/privacy` in step.
- A person's key, which lets them come back as themselves, is sent once over the socket and stored as a SHA-256 hash.
  It never goes in an address. The code is what lets someone in: opening, looking and joining stay limited per address.
- What comes from a room is a stranger's: the service and the apps both accept only 11-character video IDs, artwork from
  YouTube's image hosts and cut, one-line texts, and at most 100 songs. A guest's request is one of a fixed list. Nothing
  a room says may open a link or a file, or touch the library.
- A room's link (`seaglass://r/<code>`) only opens the question whether to join. The scheme is never used for signing in.
- "Dispositivi vicini" (Bluetooth LE) is off until the person turns it on. Only the room's code goes on the air: no name, no
  account, no identifier of the device, and only from whoever holds the room, while it is open. Nothing is ever connected to
  or paired, and there is no scanning in the background. What is heard is a stranger's: only a well-formed code is taken, at most 5 rooms are
  shown and 10 looked up a minute, and a room found only opens the same question. Don't use it to find or follow people.

### Google Cast (Android and Windows)

- The device is handed YouTube's own link of the song playing and of the next one, never the whole queue, with the title,
  the artist and the cover's address: what the television shows anyway. No account, cookie, token or `visitorData` ever goes
  there. The statuses and what is sent aren't logged (they hold full stream URLs).
- **Windows.** A Chromecast's certificate is made by the device, so nobody can vouch for it: the owner accepted that on
  2026-12-26, for this alone. Only `CastChannel` accepts it, on a socket of its own that nothing else uses, only to a private
  address that `CastDiscovery` has just found. Never through the shared HTTP client, never for another host or another
  purpose, never on Android. What a device answers is a stranger's: messages are bounded, and unexpected ones ignored.
- `CastDiscovery` asks the local network (mDNS) only while the list of devices is open.
- **Android.** Google's own library does it (`play-services-cast-framework`), started only when "Ascolta su" is opened: from
  then on it sends Google anonymous statistics about Cast that can't be turned off, and it looks for devices while the app
  is on the screen. Don't start it earlier. `ACCESS_LOCAL_NETWORK` is asked for, from Android 17, when that list is opened.
- No web server in the app to hand over the user's own files: it would be plain HTTP on the home network. Don't add one
  without asking.

### Account service (`server/account`)

- Passwords are hashed with PBKDF2-SHA256 and a salt per account. Session tokens, sign-in codes,
  Patreon and YouTube states and email links are stored only as SHA-256 hashes; none of them is logged.
- The page's session cookie stays `__Host-`, `HttpOnly`, `Secure` and `SameSite=Lax`, and every
  write made with it checks that the request comes from the page's own origin.
- The app's sign-in ends with a one-time code bound to the app's verifier. The callback is
  `com.onda.player.auth:/callback` and nothing else.
- The page keeps its Content-Security-Policy (only its own scripts and styles, no framing) and
  builds every user-supplied text with `textContent`, never `innerHTML`.
- "Manage account" opens the page signed in through a link the app's session asks for: it works
  once, within a minute, and only an app session (a Bearer token) can make one.
- A password-reset code is six digits: it expires in 15 minutes, stops after five wrong tries,
  and an account gets at most one a minute. Asking for one answers the same whether the address
  has an account or not.
- Patreon's webhook is accepted only with a valid `X-Patreon-Signature`. Linking Patreon only
  finishes in the browser, signed in to the account, that started it.
- The developer's dashboard (`/developer`, `/v1/developer/*`) opens only for an account with
  `developer = 1`, which is set by hand in the database and by no request, with a confirmed email, in a
  browser session (never an app's token), after its password is typed again (good for an hour). Anyone
  else gets a 404. It is read-only. It shows how many songs, playlists and plays a person has, never
  which ones: artists and songs appear only as charts of everyone together, from two listeners up.
- Deleting the account deletes everything synced with it, and its recorded use, at once. Sync never deletes anything
  on a device except what the user deleted on another device (see `LibraryMerge`).
- Linking YouTube only finishes in the browser, signed in to the account, that started it. Google's
  tokens are stored only encrypted (AES-GCM, with a key derived from the OAuth client's secret),
  never logged or returned, and revoked at Google when YouTube is unlinked or the account deleted.
  The scope stays read-only (`youtube.readonly`), never one that can change the YouTube account.
- Cloudflare, Patreon, Google and Ticketmaster credentials are GitHub secrets, given to the deploy steps
  that use them. Ticketmaster's key stays a Worker secret: the concerts lookup takes only an
  artist's name, never a location, and never passes the key on.
- Lyrics translations (`POST /v1/translate`, for the Windows app) need a session and, once Premium
  can be bought, Premium. They take only the lyrics' lines and the target language, within fixed
  limits (lines, line length, total size); the translation is cached by a hash of the two, with
  nothing that says who asked. Workers AI is reached through the Worker's binding: no key exists
  for it.

### iOS files

- `UIFileSharingEnabled` shows the app's Documents folder in the Files app. Don't put
  credentials or private state there.

### YouTube

- Seaglass uses YouTube Music as a client does. Don't add code to get around YouTube's
  protections: bot checks, attestation or proof-of-origin tokens, rate limits, or rotating
  clients or identities after a refusal.
- Don't add DRM circumvention.

### Workflows and dependencies

- Workflows keep the smallest `permissions` they need. Secrets are passed only to the steps that
  use them and are never printed.
- No `pull_request_target` workflow checks out or runs a pull request's code.
- Third-party actions come from known publishers, with a version.
- Files downloaded during a build (models, tools) come from their official source over HTTPS.
- New dependencies are pinned to a version and listed in `THIRD_PARTY_NOTICES.md` with their
  license.
