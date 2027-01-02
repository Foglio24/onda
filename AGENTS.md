# AGENTS.md

Guidance for coding agents and automated code review (Codex) in this repository.

If you are starting without the history of earlier sessions, read [HANDOFF.md](HANDOFF.md) first: the
state of the work, what is left to do, and the owner's standing rules.

## The project

Seaglass is a YouTube Music player. It talks to YouTube Music (InnerTube) directly from the
device; its only server is the optional account service (`server/account`), where the iPhone,
iPad and Mac app keep the library in sync. It comes in two apps:

- **iPhone and iPad**: SwiftUI, iOS 26 or later. The Xcode project is generated from `project.yml`
  with XcodeGen. The sources are in `Seaglass/` (`App`, `Car`, `Models`, `Player`, `Services`, `Views`,
  `Utilities`; `Car` is CarPlay, only in what Apple signs: `Tools/TestFlight/carplay.py`). It is distributed as an unsigned IPA for sideloading and through an AltStore source.
  The same target also builds for Macs with Apple silicon (Mac Catalyst, iPad idiom, macOS 26 or
  later): CI signs it with the owner's Developer ID and has Apple notarize it (`Tools/MacSigning`,
  only when releasing; ad hoc in its checks), without the sandbox, sets `UIApplicationSupportsMultipleScenes` in
  its Info.plist (so it keeps playing with its window closed) and publishes `Seaglass-mac.zip`
  beside the IPA. Its AppKit plug-in (`Mac/Bridge`, target `SeaglassMac`, embedded in the Mac
  build only) puts it in the menu bar and installs updates; the app talks to it through
  `Seaglass/Services/MacBridge.swift`.
  The edition for TestFlight's public link (`testflight.yml`) is compiled with the
  Swift condition `TESTFLIGHT`: no downloads (the code isn't in it: `DownloadManager`), nothing to buy
  (every Premium feature open to everyone) and no updates from GitHub. Screens ask
  `Seaglass/Services/Distribution.swift` with an ordinary `if`, so that the texts of both versions are
  compiled, and checked, in the normal build; `#if TESTFLIGHT` is only for code that must not be there.
  The complete edition also ships to TestFlight internal testers. The workflow verifies the archive
  and exports it with Apple's `testFlightInternalTestingOnly` option for that audience. The edition
  for review is built separately and leaves out features unavailable in that edition.
  Mac-only behaviour checks `ProcessInfo.processInfo.isMacCatalystApp` (so its text is compiled,
  and checked, in the iOS build too) or `#if targetEnvironment(macCatalyst)`.
- **Android**: Kotlin, Jetpack Compose and Media3, in `android/`, for Android 10 or later. It is
  distributed as APKs on GitHub Releases, tagged `android-vX.Y.Z`, not on Google Play.

Other folders:

- `Tools/` holds the iOS checks (one folder each, run with `bash Tools/<Name>/run.sh`), the logo
  (`python3 Tools/Brand/make.py` draws it and writes every icon and banner) and the
  release, localization and download-count scripts.
- `.github/workflows/` holds CI: `build.yml` (iOS), `testflight.yml` (iOS for TestFlight),
  `android.yml`, the AltStore source and the download counter.
- `server/account/` holds the account service: a Cloudflare Worker with D1 and the account's web
  page, deployed by `.github/workflows/account.yml` (see its README). As on Spotify, the account
  is managed on the page; the app (`Seaglass/Services/Account.swift`) signs in, shows it and syncs
  the library (`Seaglass/Services/LibrarySync.swift`).
- `site/` holds the website: one animated page and an installation guide
  for each device (`site/install/`), with the same eleven languages as the apps and no third-party
  requests at runtime. English is the source. When changing the copy, update the catalogs in
  `site/locales/`. A Cloudflare Worker serves the site and it deploys from `main` through
  `.github/workflows/site.yml` (see its header for the variables). `npm test` in `site/` checks the page and
  its files, and the page in Chromium (computer, phone, reduced motion, no JavaScript). The page must keep
  saying that Seaglass is unofficial and unaffiliated.
- `docs/` holds the README's screenshots.
- `AutoMix-listening/` holds listening material for AutoMix, not code.

## Conventions

- **The UI text in the code is Italian.** It is the localization key. Translations live in
  `Seaglass/Resources/<lang>.lproj/Localizable.strings`: English, French, Spanish, German,
  Portuguese, Simplified Chinese, Japanese, Russian, Turkish and Arabic. Android reads the same
  files at build time. Android-only text goes in `android/app/src/main/assets/l10n-android/`.
  Every new or changed user-visible string needs an entry in every language, with the same
  format specifiers (`%@`, `%lld`, ...) as the key. `it.lproj` stays empty.
- **Versions.** iOS uses `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` in `project.yml`, with
  `CHANGELOG.md`. Android uses `versionCode` and `versionName` in `android/app/build.gradle.kts`,
  with `android/CHANGELOG.md`. `versionCode` must always increase.
- **Apple release lines.** `MARKETING_VERSION` is for the complete GitHub and AltStore edition
  (1.53.x) and the internal-only TestFlight export. The edition for Apple's review uses
  `SEAGLASS_TESTFLIGHT_VERSION` (historically 1.55.x, currently 1.56.1). Both use the same increasing
  `CURRENT_PROJECT_VERSION` counter.
- **TestFlight notes.** When a version is reserved exclusively for TestFlight, start its changelog
  section with the `TESTFLIGHT_NOTICE` from `Tools/release_notes.py`. Use the version's regular
  changelog section when it ships on both channels. The TestFlight workflow labels each uploaded
  build separately by its exact build number.
- **Releases.** iOS releases (`vX.Y.Z`) are the repository's "Latest" release, which the iPhone
  app's updater, the AltStore source and the README's IPA link read. Android releases are normal
  releases but never "Latest".
- **Comments.** They explain why, in plain English. Keep them accurate when the code changes.
- **Parity.** A feature described as "as on the iPhone" should behave the same on both apps. A
  deliberate difference belongs in the changelog.

## Building and checking

- **Android** (JDK 21, Android SDK platform 37 and build-tools 36), from `android/`:
  - `./gradlew testDebugUnitTest` runs the unit tests in `app/src/test`. The catalog and stream
    metadata checks can talk to YouTube Music. Audio transport and analysis checks use generated
    fixtures.
  - `./gradlew assembleRelease` builds the APKs, one per ABI.
- **Account service** (Node 22), from `server/account/`: `npm ci`, then `npm test` runs the
  whole service end to end on a local copy.
- **Website** (Node 22), from `site/`: `npm ci`, `npx playwright install chromium`, then `npm test`;
  `npm run dev` serves it at http://127.0.0.1:8787 with the headers it is deployed with.
- **iOS** (macOS with Xcode 27):
  - `xcodegen generate`, then build the `Seaglass` scheme (for the Mac:
    `-destination 'generic/platform=macOS,variant=Mac Catalyst'`).
  - The logic checks are `bash Tools/<Name>/run.sh`: PlaybackCheck, LibraryCheck,
    EqualizerCheck, AutoMixCheck and the others listed in `build.yml`.
  - `python3 Tools/check_localization.py` checks the translations against the strings the
    compiler found, and `python3 Tools/check_images.py` checks the images.
  - `python3 Tools/check_privacy.py` checks `Seaglass/PrivacyInfo.xcprivacy` against the APIs the code
    uses; the data it declares must stay the same as in the account's privacy notice.

## Publishing

The owner has asked for finished work to be **published automatically**, without waiting for a
confirmation, in every session. Once a change is done and its checks are green:

1. Merge the working branch into `main` by fast-forward only (merge `origin/main` into the branch
   first when the bots have moved it), never with a force push.
2. Release what changed: iOS and Mac with a `build.yml` run on `main` and `release=true` (it becomes
   "Latest"), then refresh the AltStore source. Send the complete iOS release to internal testers
   with `testflight.yml` and `internal_only=true`. Android with `android.yml` and `release=true` (never
   "Latest"); the account page and the website deploy from `main` by themselves.
3. Check the result (release assets, "Latest", AltStore version) and tell the owner in Italian.

The guardrails stay: no release while a check is red (a live-service check that skipped itself is not
red), no skipped or disabled checks to get green, no force pushes, no secrets in the repository, and a
version bump always comes with its changelog entry. A change that could lose a user's data is the one
case to stop and ask first.

## Review guidelines

Write review comments in Italian. Keep code, identifiers and quoted text as they are.

Treat these as **P1**:

- **Translations.** A user-visible string added or changed without an entry in every
  `Localizable.strings`, or with format specifiers that differ from the key's.
- **Playback that can't be stopped or never ends.** For example, music that keeps playing after
  the app is swiped away, a foreground service or notification that is never stopped, or a
  player, audio session or wake lock that is never released.
- **Real-time audio code doing slow work.** This covers Android `AudioProcessor`s and the iOS
  render/tap blocks and DSP in `Player/`. Allocating, locking, logging, doing I/O or calling into
  the UI per buffer is a P1. Parameters shared with other threads must be safe to read from the
  audio thread (`@Volatile`, atomics, or values copied before use).
- **Threading.** On Android, ExoPlayer, `MediaController` and Compose state are used from the
  main thread only. On iOS, UI and `@Published` state are updated on the main actor.
- **Data loss.** Changes to stored data (library, playlists, downloads, preferences keys,
  `UserDefaults`/`SharedPreferences`, cached analyses) must keep reading what earlier versions
  wrote. Renamed keys are migrated, not dropped. Downloads and the library are never deleted
  except by the user. Account sync removes from a device only what the user removed on another
  device since the last sync (`LibraryMerge`), never what it couldn't send.
- **Fragile YouTube parsing.** InnerTube responses change without notice. Parsing must tolerate
  missing or unexpected fields: no force unwraps (`!`, `!!`, `as!`) or unchecked indexing on
  response data. A song, album or page that can't be parsed is skipped, not a crash.
- **Releases.** A version bump without its changelog entry, an Android `versionCode` that
  doesn't increase, an iOS release that wouldn't be "Latest", or an Android release that would
  be.
- **Security.** Anything that breaks the rules in [SECURITY.md](SECURITY.md).

Also check:

- **Energy and network.** No polling or network requests per frame or per player tick, and no
  timers left running in the background. Requests go through the shared HTTP clients (with their
  timeouts).
- **Tests.** New logic in AutoMix, the equalizer, stream choice, InnerTube parsing, the library
  or playlist import comes with a check: an iOS `Tools/*Check` or an Android test in
  `android/app/src/test`.
- **CI.** Changes to workflows keep checks that talk to the live service non-blocking where they
  already are, and don't skip or disable checks to get a green build.

Don't flag:

- Italian user-interface strings in the code. They are intended: the Italian text is the
  localization key.
- The Android activity's `scene` and `query` intent extras. They exist for CI screenshots
  (`android/Tools/screenshots.sh`).
- Live checks that skip themselves when YouTube refuses the CI runner. This is intended.
