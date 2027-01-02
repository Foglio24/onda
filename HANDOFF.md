# Handoff: read this before you touch anything

This file is for an AI agent (ChatGPT/Codex or another) taking over this repository with no memory of
earlier sessions. It was written on 2026-11-15 by the agent that did the work until then. Read it
whole, then `AGENTS.md` and `SECURITY.md` on the branch you work on. Where this file and `AGENTS.md`
disagree, `AGENTS.md` wins. When you finish something, update the "State" and "What's missing"
sections here so the next agent starts from the truth.

## 1. The owner and how to work with them

- **Always answer in Italian**, in plain words: what changed, what they have to do (if anything),
  what is not verified. They are not a developer. Code, comments, commit messages and repository
  docs stay in English.
- They want **finished, published work**, not questions. Publish automatically once the checks
  are green (`AGENTS.md`, "Publishing"). Stop and ask only before something that could lose a
  user's data, or when you are truly blocked on a decision only they can make.
- They report bugs with screenshots or screen recordings. Reproduce, find the real cause, fix it,
  add a check, publish. Do not claim something works unless a test or CI run showed it.
- They were burned by an earlier agent (Cursor) that shipped a Windows app that "didn't work at
  all". Never ship something you have not built and tested.

Standing rules from the owner (on top of `AGENTS.md`):

1. Never add simulator UI tests.
2. Whenever AutoMix changes (any platform), test specifically that the audio never jumps: no
   step, click or loudness jump at the start, during and after the mix.
3. Every new or changed user-visible string gets an entry in all 10 languages (en, fr, es, de, pt,
   zh-Hans, ja, ru, tr, ar) with the same format specifiers. `it.lproj` stays empty (Italian is the
   key).
4. iOS releases are "Latest". Android and Windows releases are **never** "Latest".
5. No force pushes, `main` only by fast-forward, no secrets in the repository, no YouTube
   bot-check evasion, a version bump always with its changelog entry.

## 2. State on 2027-01-01

**Apple release lines (2027-01-02).** The complete 1.53.x edition goes to GitHub, AltStore Classic
and TestFlight internal testers. The edition for Apple review was numbered 1.55.x. The owner asked
to keep the already uploaded 1.56.1 (162.93.1) exclusively on TestFlight. The shared tree uses
`MARKETING_VERSION` for the complete edition. Dispatch `testflight.yml` with `internal_only=true`
for the complete edition, with Apple's internal-testing-only export. The default review edition
uses `SEAGLASS_TESTFLIGHT_VERSION`. The complete 1.53.15 is build 163 and carries the same free
account requirement and settings. GitHub's selected Latest governs the website and AltStore even when a historical
release has a higher version number. The release notes explain how to handle the version number
when the previous higher-numbered public build is installed. The old tree-switching procedure
below describes the December releases and is no longer needed.

**Marketing website, 2027-01-01.** The home page, four installation guides and 404 use the new light
navigation and artwork. Material You is the initial design preview. Use native Material You captures for
the six phone images and the Android Home image. The internal theme key `onda` in the capture tools
still means Material You. The film, poster and sharing image also show the updated design. The film
keeps the existing audio. The account service is separate.
The platform shortcuts, previews and download selector share one choice. The production build
(`site/scripts/releases.mjs`, `GITHUB_TOKEN` set by Website) checks the Apple latest tag, the IPA and Mac
ZIP, both Android APKs and Windows Setup. It fails on an incomplete release. Local previews without a
token can still fall back to the release lists if GitHub is unreachable. The previous website notes below
describe the original layout and how the release workflows refresh the site.

The website now publishes eleven languages, matching the apps. English page templates remain in
`site/` and the translation catalogs in `site/locales/`. The build creates localized HTML, guide links,
sitemaps, and film subtitle tracks. On unprefixed page URLs, the Worker uses the language preference
cookie or Accept-Language. Explicit language routes are stable and the language selector works
without JavaScript. The sites and native app releases use the same platform download URLs in every locale.

| App | Version | Release tag | Where the code is |
| --- | --- | --- | --- |
| iPhone, iPad, Mac | 1.53.14 (159) on GitHub and AltStore Classic. Apple accepted 1.53.14 (159.88.1) for internal TestFlight. Apple also accepted the TestFlight edition on main, 1.55.9 (160.89.1). | `v1.53.14`, the repository's "Latest" | Public release at its tag, TestFlight edition on `main` |
| Android | 0.22.1 (versionCode 37). Both APKs use the Seaglass release certificate. | `android-v0.22.1` | `main`, `android/` |
| Windows | 1.22.1. Room hosts keep their playback transition preferences. | `windows-v1.22.1` | `windows`, `windows/` |

The previous intermediate versions 1.53.10, Android 0.19.0 and 0.20.0, and Windows 1.21.0 were carried
into later public releases. The CarPlay artwork and room transition fixes in 1.53.12 first shipped in
1.53.13. The next shared Apple build number is 161.

**Material You (2026-12-31).** The third appearance uses Metrolist's public screenshots as a visual reference.
The iPhone and Android layouts use Onda's native components. All three appearances put up to six recently
opened saved playlists first on Home, in two columns with covers. iPhone preview run 52985721808 captured the
new appearance in light and dark. Android run 52982349651 captured both Material You modes, and run
52983943198 checked the compact Home grid in all three appearances.

**Room transitions, CarPlay and Android playback (2026-12-31).** The host's device follows their AutoMix or
crossfade setting while guests follow the host's track and position. The Android emulator recorded an
eight-bar beat-matched transition with a median 9 ms phase error in run 52964454592. Karaoke attenuated the
synthetic voice by 26.9 dB in run 52970404444 with two cores and 2.91 GiB of RAM. The first preparation
remained slow on that configuration, and the short cold fixture did not finish in time. CarPlay showed
the saved playlist covers with the phone's app inactive in run 52970432826. A passcode-locked physical
iPhone and car have yet to be verified.

The Android emulator rendered the monthly recap, yearly recap and listening statistics. Some podcast and
mix-order captures were left on Home during live catalog lookups. The screenshot run reached its time limit
during the last tablet scenes. CI verified the signed APKs, but those screens still need a device check.
The Windows Google Cast test now accepts either event order for the same final queue. The shipping installer
was checked on Windows before publication.

**Round one of the twelve proposals (2026-12-30): Android 0.19.0, Windows 1.20.0, iPhone, iPad and Mac 1.53.10 and 1.55.5.**
The owner chose "Tutte e 12", one round at a time. Round one: Siri and CarPlay's Siri row (iPhone, only in what Apple signs), Spotify's
playlists kept in step on Android and Windows (`spotify/SpotifySync.kt`, `SpotifyLink.kt`, the same files on both), Windows' media
panel, exporting to a file (`PlaylistExport`), a pasted song link (`SongLink`). Round two: automatic downloads of new songs in downloaded
playlists, listening statistics, the list of recognized songs, a song's lyrics added or corrected, search in Settings. Round three:
podcasts on Android and Windows, then Modalità serata and "Ordina per il mix" there. Left out on purpose: animated covers, SponsorBlock,
a filter for AI music, video, Sonos. Signing for TestFlight requires Siri on App ID `com.onda.player` in Apple Developer
Identifiers. The upload verifies the signed entitlement before sending the archive. Voice Siri and the CarPlay row
still need a check on a person's devices.

**Round two (2026-12-30): iPhone, iPad and Mac 1.53.11 (build 152) and 1.55.6 (153), Android 0.20.0, Windows 1.21.0.**
Written on `feature/round-two` and `feature/round-two-windows`. The Android and Windows changes are included in
0.21.0 and 1.22.0. New songs of a playlist that is on the device
(`KeptPlaylists`, `NewSongDownloads`: only IDs, no timer, a song the user deletes doesn't come back); listening statistics
(`ListeningStats`, opened from the recap); the recognized songs (`RecognizedList`; Windows has no recognition); the user's own lyrics
(`LyricsEditing` puts the corrected words back on the old times, a second `SavedLyrics` keeps them in a folder that no download touches,
the choice's id is `own`); search in Settings (`SettingsSearch`): **a new setting goes in the search's list too**
(`SettingsPlace` in SettingsView.swift, `settingsPlaces()` in SettingsScreen.kt, `settingsTopics()` on Windows), and
`Tools/check_settings_search.py` and Windows' SettingsSearchTest fail when one is missing. The Kotlin files of the same name are the same on
Android and Windows.

**Round three (2026-12-30): Android 0.21.0, Windows 1.22.0; nothing on iPhone, which had it all.**
Written on `feature/round-three` and `feature/round-three-windows`. **Podcasts**: `Podcasts` (reading YouTube
Music's pages), `PodcastLibrary` (what is followed, each episode's place, kept on the device), `Track.podcastId` marks an episode, which
stays out of history, statistics, radio, lyrics and AutoMix. **Modalità serata and "Ordina per il mix"**: `MixOrder` (tempo, key and
energy of each song, and the order), `PartyMode` (the evening's arc and its order), `MixOrderModel`, `ui/MixOrderRows`: the same files on
Android and Windows. `playback/PartySession` (Android) and `audio/PartySession` (Windows) put the coming songs in order when the queue
starts, never the next one nor those added by hand, and only songs whose audio is on the device or already analysed: no network. The key
comes from `chroma`, an optional field of the stored analysis (still version 3): older analyses are read, and the key is added when the
song's audio is at hand. Against the iPhone: no preview of the passages and no echo. Modalità serata forces AutoMix, so it needs Premium.
Nobody has listened to an evening on a real phone or PC yet.
A review found two things that the iPhone still has and Android and Windows don't: a "Ripeti" left on by the songs repeats an episode
with no button to see it (there the button shows while it is on), and an album put in the evening's order still counts as played in
order (`isPlayingAlbumInOrder`), so its songs aren't mixed (there `PartyMode.playsAlbum` asks). For the next iPhone version.

**A room at launch (2026-12-30, in round two's versions).** The owner: "l'impostazione che la jam si possa attivare in automatico
all'avvio dell'app … solo android e ios": not on Windows, and hidden on the Mac. `RoomAtLaunch` (Swift and Kotlin, same cases in
`Tools/RoomCheck/AtLaunch.swift` and `RoomAtLaunchTest.kt`) decides; `ListenTogether.openAtLaunch` opens. In a room there is no AutoMix
or crossfade, also with nobody else in it: whoever turns this on never hears them, and the setting says so. Seen working
in the iPhone simulator with the real service (30 December); not on a real phone, and not on Android.

**"On Android AutoMix always crossfades" (2026-12-30).** Premium is on sale (`/v1/status`: `premiumEnabled`), and without it
`Transitions.mode()` makes AutoMix a crossfade, for every song; the settings page showed AutoMix chosen all the same. CI never saw it:
its scenes set `Account.screenshots`, which unlocks everything. `SongTransition.playing()` is now the one rule for the player and
the settings. It isn't confirmed that this was the owner's case: ask whether that phone is signed in with Premium, and for
"Ultimo passaggio AutoMix". **The planner wasn't the cause**: on the 132 passages between 12 well-known songs Android plans 24 on the
beat, 54 cuts on a downbeat and 54 fades into a song's own fade-out; Windows, with its default options, 25 on the beat.

**Android 0.21.1 AutoMix (2026-12-31).** A broken legacy analysis audio copy reproduced the reported
fallback on the Android 15 emulator. AutoMix now checks transfers and decoded windows, ignores the old
unverified audio files, and retries preparation once if there is time. The queue says the mix is being
prepared while analysis or rendering is pending. The diagnostic uses two generated tracks at 124 and
132 BPM and records the emulator's actual audio. A full playback from cold cache ran the eight-bar mix.
Both marker trains ran at about 124 BPM during the overlap, with 95% of the measured onsets within 15 ms
and the incoming song back at about 132 BPM after the handback. No anomalous transient was found around
that handback. An earlier near-end seek left too little time and still faded. This covers the generated
pair on the emulator. Other tracks and physical devices still need a playback check.
[Device diagnostic](https://github.com/Foglio24/onda/actions/runs/52927391445)

**Windows' media panel (1.20.0).** `windows/media/media.cpp` (`seaglass-media.exe`, beside the app as `seaglass-nearby.exe` is) has the
hidden window Windows asks for; `MediaPanel.kt` tells it the song and the position, line by line. With the panel Windows hands it the
media keys too, which the keyboard hook has taken already: `hookTookAMediaKey()` keeps a press from counting twice. The name shown
comes from `AppUserModelId\Seaglass.MediaPanel` in the registry (the installer writes it); nobody has looked at it on a real PC yet.

**Historical procedure for the two lines of the iPhone and Mac app (2026-12-26).** The owner: "pubblicale come versione 1.53.5 (versione con download e
premium a pagamento) su github, altstore testflight e 1.55 solo su testflight se è la versione legittima con la base della
1.54". So **1.53.x** is the whole app, for GitHub, AltStore and TestFlight's internal testers, and **1.54/1.55** is Apple's version
(no downloads, nothing to buy), on TestFlight only. `main` holds the second. To release the first:
1. `python3 Tools/whole_app_tree.py <a git worktree> <commit> <version> <build>` makes the whole app's tree from TestFlight's (`main` or the
   working branch) and leaves it staged. Commit it there with the changelog of 1.53.x. Build numbers grow across both lines.
   It undoes the commit that last went back to TestFlight's version (`WHOLE, BACK` at its top: **after each whole-app release, put that
   release's two commits there**). **Android reads the same `Localizable.strings`**: a text that goes away with 1.54 and that Android
   uses goes into `l10n-android`; run Android's `L10nCheck` in that tree.
2. `build.yml` there without a release; then `main` to it, the releases of the iPhone, of Android if any, and `testflight.yml`
   (that commit's `upload.sh` marks the build for internal testers only: never add it to the "Pubblico" group).
3. Once every run started from `main` is over, revert that commit (keeping `altstore-source.json` and the changelog's
   new entry), `main` to it, and `testflight.yml` again for 1.55.
1.53.x doesn't have what 1.54 added: the quick-play widget (its one-touch starts are there since 1.53.8, for CarPlay), "Elimina account" and "Collega a Spotify".

**1.54.0 is on TestFlight only (2026-12-24; now 1.55.4, for which all this holds).** The owner first wrote "non pubblicare nulla su github o altstore", then
that 1.53.1 goes out everywhere, the current TestFlight included, while "la versione 1.54 invece deve essere a parte perché
la devo testare prima io", then "ok, carica la 1.54 su TestFlight dopo la 1.53.1". So `main` holds that line (TestFlight is
uploaded from there, and the account page Apple looks at is deployed from there) but **nobody releases it**: no `build.yml`
with `release=true`, no AltStore, until the owner says that 1.54.0 can go out to everyone. This wins over `AGENTS.md`
("Publishing"). The owner says that build 130 is in Apple's review for the public link since 2026-12-24 (external group
"Pubblico"). Next: if approved, Create Public Link in that group; if rejected, start from Apple's message. The quick-play
widget hasn't been tried on a real iPhone or in a car yet, as far as we know.

**1.54.0, build 134 (2026-12-25): "Collega a Spotify".** The owner, on TestFlight: "non mi appare niente nelle playlist",
no Spotify sync to be seen. Nothing had been removed: TestFlight's app installs beside AltStore's, its playlists come with
the account, and the account carries neither the link (`spotify-links.json`) nor `importReport`; the import told a playlist
only by that report, so importing again made a second copy, and an unlinked playlist had no button at all. Now its songs
tell it (`Track.sourceIDs` holds each Spotify song's identity and does go through the account: `SpotifyLink.rows(recognizing:in:)`,
`isCopy`), and the playlist's menu and Preferiti's have "Collega a Spotify". Since 1.53.9 the account keeps the link too (below).
Not tried with a real Spotify account by us. Uploaded to TestFlight on 2026-12-25 for the internal testers ("Carica su
TestFlight"): once Apple approves 130, the build to add to the "Pubblico" group is the newest of this line
(141, 1.55.2, which Apple reviews as a new version), not 132.

**Android 0.15.0 and Windows 1.16.0 (2026-12-25): playlists from the Spotify account.** The owner: "su android e windows
manca l'importazione delle playlist tramite account spotify". Android had none; on Windows it was hidden inside the links'
window. Android reads it as the iPhone does (`spotify/SpotifySession.kt`: Spotify's page in a web view, `SpotifyHook.kt`
in it, the player's queries sent from inside it; `spotify/SpotifyImport.kt`: the steps, outside the screen so that a
rotation doesn't stop them; `ui/SpotifyImportScreen.kt`). `spotify/SpotifyWeb.kt`, `spotify/SpotifyPlaylists.kt`,
`data/ImportPace.kt` and `data/PlaylistImport.kt` are the **same files on Android and Windows**: change both. Checked with
the real Spotify without an account: the script, a public playlist read and imported (CI's `08f` to `08h` pictures);
`Tools/SpotifyImportCheck/hook.mjs` runs the iPhone's and Android's scripts. **With a real account** (the owner's, 0.18.1) the
sign-in works and the account's list didn't come: "libraryV3: not sent by the player". Two states end so, and the photo didn't
say which: a player opened **as for nobody** (it goes to its Home, asks `home` and never `libraryV3`: measured with an anonymous
token) or one **still loading** after 30 s. 0.18.2 lets Spotify's page land after the sign-in, opens a player for nobody once
more (`awaitLibrary`), waits up to 60 s for one that has asked nothing, and its error says which it was (`PlayerTraffic.summary`,
place, progress, seconds). On CI's emulator, with made-up answers, all three work (a first token that is nobody's, a script held for
40 s, tokens that stay nobody's: run 52017265477, its files removed since); **the owner's cause is not proven**: ask
whether it reads the playlists now, or for the new screenshot. What was ruled out there: the page's width, the change of user
agent after the sign-in, web views 124 and 133. **The owner's third photo (0.18.2)** said "nothing asked; /collection/playlists
10% 60s", with the "!" of a Wi-Fi without internet: the page was asked for and nothing of it ever came. 0.18.3 asks for it
three times, 20 s each (`awaitLibrary`'s `arrived`), and says that the page doesn't open, the web view's reason if it gave one,
and the kind of network ("Wi-Fi, without internet, private DNS": `SpotifySession.network`). Playlists only: liked songs, Home's playlists, albums, artists,
podcasts and sync are still iPhone and Mac only.

**Android 0.18.3 (2026-12-27): mixes that cut the music and started the next song over.** The owner: "l'AutoMix e dissolvenza …
staccano l'audio e fanno ripartire la canzone all'inizio". `TransitionsCheck` runs two real ExoPlayers with a modelled
loudspeaker, songs whose samples say which song and where, and a network that can be slow, stop or refuse; it writes what
is **heard** (silences, songs together, jumps). On 0.18.2's code it showed two faults, neither recent: `ExoPlayer.stop()` leaves
`playWhenReady` on, so from the second transition the hidden player started as soon as it was loaded, about 14 s early; and
nothing looked whether the songs were there before beginning, nor whether the main player could go on when a mix ended (it
sought backwards, without a back buffer, so from the network). What holds now: a transition begins only when `missing()` says
nothing is; the main player moves to the next song as the file reaches it, never before; both players keep the last 15 s
(`songBuffer()`); a next song that stops coming waits where the file ends, and one that breaks off is asked for again in place
(`recover()`, from the service's `onPlayerError`) instead of being skipped; a call (the main player suppressed, not paused) ends the
mix. How far apart the players are is the middle of five measures (`Drift`), and the tolerance widens from 25 to 100 ms as the
time runs out: with a strict one, a phone whose sound output tells its place badly skipped most of them (seen on CI's emulator). A transition that can't be played leaves its reason in
`TransitionInfo.last` ("Transizione saltata (…)"), which Impostazioni › Riproduzione shows: ask for that screenshot. Run
`TransitionsCheck` after any change to `Transitions.kt`.

**1.53.3 (2026-12-25): the crossfade that didn't play.** The owner: "quando metto la dissolvenza incrociata … continua a
essere usato l'automix". Only Modalità serata (on until turned off, and it forces AutoMix) or a playlist's own Mix can do
that with the crossfade stored; the settings said neither. What plays is now decided in one place, `TransitionRules`
(`Models/SongTransition.swift`, checked by `Tools/TransitionCheck`): choosing another transition ends the evening, and the
settings say what is playing. A playlist's Mix still wins, by design. The crossfade was also shorter than chosen by the time
the next song took to load: it is downloaded in the last minute now. `Tools/CrossfadeScene` measures the seconds heard in
the Mac app with a slow server. Android and Windows dropped nothing already prepared when the transition was changed: they
do now. 1.53.3 was released from `main` with 1.53.2's files, then `main` went back to 1.54.0, build 132, with the same
fix. **Build 130, in Apple's review, still has the bug**: 132 was uploaded to TestFlight on 2026-12-25 for the internal testers
("carica la 1.54 corretta su TestFlight"); once Apple approves 130, add the newest of its line (137) to the "Pubblico" group (one build of a
version in review at a time).

**"Ascolta insieme" (2026-12-26): Android 0.17.0, Windows 1.18.0, iPhone, iPad and Mac 1.53.5 and 1.55.0.** Item 9 of the
Metrolist list. Design and decisions: `docs/superpowers/specs/2026-12-26-listen-together-design.md`; rules in `SECURITY.md`.
- **Service**: `server/account/src/rooms.mjs`, a Durable Object per room, and the link's page (`public/room.*`), which names
  the versions that have rooms: keep them true. `node test/rooms.mjs` runs it; `node test/serve.mjs` serves a local copy.
- **The same logic three times**: `room/*.kt` on Android and Windows (the same files but the package), `Services/Rooms/*.swift`
  on the iPhone. The brain (`RoomBrain`) is a pure state machine: same cases in `RoomCheck.kt` and `Tools/RoomCheck`.
  Change the three together, and never the messages in a way an older app wouldn't understand (4010 tells it to update).
- **The player.** Every button that moves the music asks the room first (`ListenTogether.takes` / `forbids` on the iPhone);
  what the app does on its own (sleep timer, headphones, volume at zero, a call) stops only this device (`pauseHere`).
  A new command or a new automatism must choose one of the two. In a room: no AutoMix, crossfade, repeat or other tempo.
- **Keeping together**: Android and Windows also nudge the speed for small differences; the iPhone only jumps, because changing
  AVPlayer's rate while it plays was heard as a 20-40 ms jump. So iPhones may stay up to about 6 hundredths apart.
- `Tools/RoomScene` plays with a made-up room (`DemoRoom`) in the Mac app on both engines and measures the distance: 0.12 s at most
  by the app's own idea of the room's time, and that idea 0.08 s from the real one (so up to 0.2 s in all, on a busy runner).
- **Never tried on real devices together.** Known limits: Android may not let a phone whose app has long been in the
  background with the music paused start by itself; a paused iPhone app in the background is suspended, and reconnects on return.

**The room as a Jam, rooms nearby, Google Cast (2026-12-26): iPhone, iPad and Mac 1.53.6 and 1.55.1, Android 0.18.0, Windows
1.19.0.** The owner, with Spotify's Jam screens: "fai una roba simile a livello grafico e funzionale", one queue the same for
everyone, "trovasse i dispositivi vicini per mandare l'invito", and to be asked where to listen "in modo da non avere in automatico
audio duplicati". Designs, with every decision: `docs/superpowers/specs/2026-12-26-{room-page,nearby-rooms,google-cast}-design.md`.
- **The room's page** (`RoomPage`/`RoomSheets` on each platform) and the messages are the same everywhere; the order of the queue
  is `RoomOrder`, one more file to keep the same three times. The service is deployed from `main` **before** the apps go out.
- **Who listens on the holder's device** stays silent and in the room (`listens`): what this device does on its own doesn't count for it.
- **Rooms nearby**: Bluetooth LE advertising of the code alone. An iPhone is found only while Seaglass is on its screen (iOS
  takes the code off the air in the background). **Never tried between two real devices**: Android's phone finding an iPhone, and
  the other way round, are the first to try.
- **Google Cast**, on Android and Windows: `cast/CastBrain.kt` is the same file in both. The device plays YouTube's own link, AAC. On
  Android `CastDeck` takes the player's place in the session (`PlaybackService.casting`), so whatever is asked of "the player"
  reaches it: a new automatism there must work on both. **Never tried with a real Chromecast**: whether YouTube's link opens from
  the device's own address (IPv6) is the first question; a song that can't be had there is passed over, with a message.

**Android 0.16.0 and Windows 1.17.0 (2026-12-25): the round taken from Metrolist's list.** The owner chose items 1-6 and 8
(not 7: Discord, Windows's mini player) of the list made from its README ("vai, parti con il primo e secondo giro (no N.7) e
pubblica tutto"; later "vai avanti con tutto"). Design, with the decisions and why:
`docs/superpowers/specs/2026-12-25-metrolist-round-design.md`. Its code is GPL-3.0 and was never read: don't.
- **The same files on Android and Windows** (only the package of some differs): `ListeningArchive`, `HiddenArtists`,
  `LyricsTools`, `LyricsRomanizer`, `MonthlyRecap`, `ListenBrainz`, `SleepFade`, and their checks. Change both.
- Android only: widgets (`playback/Widgets.kt`), Android Auto (`CarLibrary`, `LibraryCallback`, `ArtworkProvider`),
  recognition (`recognition/`, our own fingerprint; a real song was recognised from a file).
- `ScreensCheck` (Android) and `ScreensTest` (Windows) draw the new screens; with `SEAGLASS_RENDERS=<folder>` they save the
  pictures: look at them after changing a screen, no emulator needed.
- **Not tried on a real device**: the widgets on a launcher, a car or Android Auto's desktop head unit, the microphone, a
  real ListenBrainz account, the fade heard from a phone. Android Auto hides apps from outside Google Play until "Unknown
  sources" is on in its developer settings: the README and the site's Android guide say how.
- Hiding an artist doesn't take their songs out of the queue already made: only what is chosen after.
- The new screens were also looked at in German and Arabic, light mode (`PillButton`'s cut titles: fixed in 0.17.0).
- What the listener has open belongs to the song it was opened for (a verse to share), so its state is kept above the
  lyrics: those come and go as they scroll and at every song. Both apps' screen checks change song with it open.
- **iPhone, iPad and Mac: 1.53.5 and 1.55.0** have the same (not the widgets, Android Auto and recognition, which they have
  or can't have). Differences from Android: Japanese too in Latin letters (the system has
  the dictionary), and a listen's artist is the first one named (`Track` has only the joined text).
- The texts the iPhone now shares moved out of `l10n-android` into `Seaglass/Resources`. When `windows` next merges `main`
  with them, take them out of `windows/app/src/main/l10n-windows` too.

**Xcode 27 (since 1.53.6 and 1.55.1).** Apple asks for the iOS 27 SDK from April 2027 (ITMS-90725). Every macOS job that builds
the app runs on GitHub's `xcode-27` machine, with Xcode 27.2 chosen by number: "latest" there is a release candidate without its
simulators. When GitHub takes 27.2 off the machine, put the newest released one in all the workflows. That machine's simulators
are iOS 27's only: `older-system.yml` (on demand) opens what it builds on iOS 26 and macOS 26, and `build.yml`'s `mac-sign` checks
the signed app on macOS 26. The newer SDK compiles in the iOS 27 player (`SystemNowPlaying`, `canImport(NowPlaying)`).
That machine is slow: its simulators show the app many seconds after it has started, whichever Xcode built it (15 launches of
each, Debug and Release), so the pictures' script waits for a drawn page. On macOS 27
a playlist opened in Seaglass's style froze the app in its layout, 1.53.5 included: a `ViewThatFits` inside another in the page's head
(`CoverPageHeader`), now a `Layout` of its own. `Tools/MacPageCheck` opens one several times.

**TestFlight (2026-12-24).** The owner joined the Apple Developer Program (active from 2026-12-24). First TestFlight was
for themselves and a few friends; then they asked for a public link, open to anyone, and approved the version it needs.
A public link goes through Apple's Beta App Review, which may well refuse Seaglass all the same (it plays YouTube Music
without Google's permission): they know. Nothing gets hidden from Apple. AltStore stays unchanged and complete.
- **Apple's version** is compiled with the condition `TESTFLIGHT` (`SEAGLASS_DISTRIBUTION=testflight`, `project.yml`):
  `DownloadManager`'s code that downloads isn't in it (`Tools/check_downloads.sh` checks both apps), Premium isn't sold and
  every feature is open (`AccountService.premiumEnabled` stays false), no look at GitHub's releases, no other
  platforms named. What it asks the account page carries `edition=testflight`: the page then leaves out Premium and
  Patreon (`server/account/public/account.js`). Both versions have "Elimina account", which opens the page at `view=delete`
  (Apple's 5.1.1(v)). Songs downloaded by an earlier TestFlight build stay and can be played and deleted.
- `testflight.yml`: run by hand on `main`; `archive` builds and checks, `upload` signs with the App Store Connect key and
  uploads. A push to a working branch that changes the app runs `archive` alone: nothing else compiles this version. The
  build number is `project.yml`'s, the run's number and its attempt (127.4.1): App Store Connect takes each only once. It
  doesn't publish on its own: **after an iOS release, run it too**. A build lasts 90 days: the owner needs a new one
  before then (the first, 1.53.0, ends about 2027-03-24). Internal testers get it at once; the public link's need Apple's
  review of the first build of each version. The texts to fill in are in `Tools/TestFlight/REVIEW.md`.
- It installs beside AltStore's (another identifier and signature), so its library starts empty: signing in to the
  Seaglass account brings it over, not the downloaded files.
- **CarPlay (2026-12-27): 1.53.8 (142) and 1.55.3 (143), TestFlight only.** Apple granted `com.apple.developer.carplay-audio` to the
  owner's account and they turned it on for `com.onda.player`. Design: `docs/superpowers/specs/2026-12-27-carplay-design.md`; code in
  `Seaglass/Car`, what it lists in `Services/CarMenu.swift` (`Tools/CarPlayCheck`). The scene (`Tools/TestFlight/carplay.py`) and the
  entitlement (`Entitlements/SeaglassTestFlight.entitlements`) are only in what Apple signs: **GitHub's IPA and AltStore can't have
  it**, so 1.53.8 isn't released there (the owner was told): the next 1.53.x with something for them is. Never lyrics on the
  car's screen, and nothing beyond what the request said (`REVIEW.md`).
  The "Avvio rapido" widget (`QuickPlayWidget`, `Services/WidgetPlayback.swift`) stays: iOS 26 shows it in the car too.
  **Neither was ever tried in a real car.** Its intents (`AudioPlaybackIntent`) and CarPlay's scene run with the app closed and the
  iPhone locked. Ask the owner how it went.
  On CI's simulator (Xcode 26.6, iPhone 17 with iOS 26.5) Seaglass, closed, opens from the car's screen, all its pages were
  photographed (the owner has the pictures) and the songs started there go on second by second. **Open:** the system's Now
  Playing page stayed on ▶ and 0:00 although the app told it a rate of 1, also with the app open on the iPhone, and the row of
  the song playing wasn't marked although `isPlaying` was set on it. Probably the simulator (others report it on Apple's
  forums), not proven, and on iOS 27 that page reads `SystemNowPlaying`, which this simulator doesn't have. **Ask the owner
  what the car shows**: ▶ or pause, the time, the mark on the row. To try again: commit `68345c5` (`Tools/CarTry`,
  `car-try.yml`). The car's window takes no touch until it is closed and opened again (I/O › External Displays).
  Since 1.53.9 and 1.55.4 wide covers fill their square (`CarMenu.filling`), and **the pages are laid out as in the owner's pictures
  of Spotify in their car** (Home with a grid of cards and rows of large pictures, Recenti, Cerca, Libreria; the heart, shuffle, repeat
  and radio on Now Playing): the design's "The pages since 2026-12-28". **Compiled, never seen on a car's screen, simulated or real:**
  the owner said they would do the tests themselves ("i test li faccio tutti io sto giro, carica subito l'app"). `Tools/CarTry`
  photographs the old pages: its tour has to be written again. **Without "Chiedi a Siri"**, which is in their pictures: it needs an
  `INPlayMediaIntent` and maybe Siri on the App ID; the owner was told.
- **Spotify's links in the account (2026-12-28).** The owner: "quando si disinstalla l'app e poi si rimetta, rimanga la sincronizzazione
  automatica tra le playlist spotify … tanto deve essere tutto sincronizzato con l'account". `server/account/src/spotify.mjs`
  (`/v1/sync/spotify`, migration 0008, one record per account with its own revision, so that Android, Windows and older apps, which
  rewrite the library's record, can't drop it); `Services/SpotifyLinkSync.swift` merges it (`SpotifyLinkMerge`: a link goes only when
  its user takes it away; the later sync wins); `AccountService.syncSpotifyLinks`, after the library. The Spotify sign-in lives in the
  app's web view and goes with the app: playlists of the account and Preferiti say "Accedi di nuovo a Spotify", those imported by link
  go on alone. Seaglass installed again was still signed in (the Keychain stays) without knowing to which account, and synced nothing
  until the user signed out and in: `refresh` now says which. Checks: `Tools/SpotifyImportCheck`, `Tools/SpotifySyncCheck`,
  `server/account/test/run.mjs`. When Android and Windows keep playlists in sync (task 122), they should use the same record.
- **The cover on the system's player (2026-12-28).** The owner: after the first song, no cover on iOS's player nor in CarPlay. On iOS 27
  (`SystemNowPlaying`) the song went out first and its cover a moment later, under the same content id. Now the cover goes with the
  song: its name at once, and its picture is waited for by whoever draws it (`SystemCover`, `SystemPicture`); one that fails is
  asked for again and goes out under another name. **Not
  proven:** the reading of Apple's documentation and of our code, and the first version with that framework (1.53.6), all point there;
  ask the owner whether the covers are back. A simulated iPhone with iOS 27 can't say: there `requestToBecomeSystemPrimary` fails
  (`internalFailure`) and no cover is ever asked for, not even the first song's (commit `120634c`, `Tools/CoverTry`; don't try it again).
- **Set-up, done on 2026-12-24** (kept as the record; `APPLE_TEAM_ID` had to be a Secret, not a Variable):
  1. developer.apple.com/account → Certificates, Identifiers & Profiles → Identifiers: the App Group
     `group.com.onda.player`; the App IDs `com.onda.player` and `com.onda.player.widgets`, both with App Groups, set to
     that group. If `com.onda.player` is taken by someone else, stop: it needs another identifier in `project.yml` for this
     build only, never for the IPA (updates there keep their data by that name).
  2. App Store Connect: accept the agreement (Business), then Apps → + → New App: iOS, `com.onda.player`, SKU `seaglass`.
     The name must be free on the App Store; it doesn't change the name on the Home Screen.
  3. App Store Connect → Users and Access → Integrations → Team Keys: a key with the **Admin** role (App Manager's can't
     use the certificate Apple keeps). Its `.p8` downloads once.
  4. GitHub → Settings → Secrets and variables → Actions: `APPLE_TEAM_ID`, `APPSTORE_KEY_ID`, `APPSTORE_ISSUER_ID`,
     `APPSTORE_PRIVATE_KEY` (the `.p8`'s text). Never in chat.
  5. Then: `gh api -X POST repos/foglio24/onda/actions/workflows/testflight.yml/dispatches -f ref=main`, and in the app's
     TestFlight tab an internal group with automatic distribution. Testers must be users of the account (Users and Access),
     100 at most; the Marketing role is enough.

**The Mac app signed and notarized (asked for on 2026-12-25: "ma su mac possiamo rendere l'app firmata?", then "si
preparala").** The owner knows that their name can be read in the signature and that Apple can revoke the certificate,
after which the app no longer opens. `build.yml`'s `mac` job signs ad hoc, under the hardened runtime, and runs every Mac
check on that; `mac-sign` (`Tools/MacSigning/sign.sh`, only on `main`) signs that same app with the Developer ID, waits for
Apple's notary service, staples the ticket and has the updater install it over the ad hoc one. A dispatch with
`inputs[sign_mac]=true` does all this without publishing. The certificate was made on 2026-12-25 on Apple's site from a
request made here (it can't come from the API key) and **expires on 2028-01-24**: apps already signed go on opening, new
ones need a new certificate (same steps: a key and a request, the owner uploads it at developer.apple.com → Certificates →
Developer ID Application, G2, then a `.p12` made with `openssl pkcs12 -legacy`, with `DeveloperIDG2CA.cer` in it, in base64).
The first signed release is 1.53.4 (build 133, 2026-12-25: 1.53.3's app, released from `main` as 1.53.3 was); README, the
site and its Mac guide say so. Build 134 is 1.54.0 with "Collega a Spotify"; 136 is 1.53.5, 137 is 1.55.0: the next free one is 138.

**The account's welcome screen (2026-12-23).** The owner asked whether to make the account compulsory. The advice was
not yet (the service sends no emails, so a forgotten password locks someone out of their music; few users; privacy law),
and they chose a full screen with "Crea account", "Accedi" and "Più tardi". The rule is the same in every app and has
its check: `Models/AccountWelcome.swift` (`Tools/AccountSyncCheck`), `account/AccountWelcome.kt` on Android
(`AccountWelcomeCheck`) and on Windows (`AccountWelcomeTest`): only signed out, only when the service has just answered,
seven days after it was last shown (`account.welcomeShown`), and signing out counts as shown. It never blocks anything
and never covers the player, a menu or an update. "Crea account" opens the page's sign-up (`/v1/auth/start?...&view=register`).
**Compulsory or not is decided later by the owner**, on the dashboard's numbers after two or three weeks, and not before
the service's emails are on. The design is `docs/superpowers/specs/2026-12-23-account-welcome-design.md`.

**The developer's dashboard (2026-12-23).** The owner asked for a page, for their account only, with every user and as
much as possible about the app's use, and chose "counts per person, music only as charts of everyone": never add which
songs a person plays. It is `/developer` on the account page (`server/account/src/developer.mjs`, `public/developer.*`),
opened by `accounts.developer = 1` in the production database. Activity (`src/activity.mjs`) starts with migration 0007;
the apps say platform, version and look in `X-Seaglass-App`, older ones are told apart by their User-Agent. Downloads by
day and platform are kept by `Tools/count_downloads.py` in the `download-stats` branch. The iPhone, iPad and
Mac app sends the header from 1.53.0 (`Models/AppHeader.swift`), Android from 0.13.1, Windows from 1.14.1. `/privacy` is the notice users
read: keep it true. The design is `docs/superpowers/specs/2026-12-23-developer-dashboard-design.md`.

**The domain and the service's emails (2026-12-23).** On Cloudflare the owner turned on "Always Use HTTPS" and set the
minimum TLS version to 1.2 for `mystudioappweb.com` (checked from outside: plain HTTP answers 301, TLS 1.0 and 1.1 are
refused). The production service sends no emails: `RESEND_API_KEY` and `SEAGLASS_EMAIL_FROM` aren't set, so sign-ups
aren't confirmed and a forgotten password goes through support (`server/account/README.md`, "3. Email").

**Being found, and the free trial (2026-12-23).** The owner asked for more visibility. An account can have Premium
free for 7 days, once (`premium_trial_started_at`, `POST /v1/premium/trial`, `server/account/src/patreon.mjs`): the
service decides, the apps end it at `endsAt` even offline (`Models/PremiumTrial.swift`, `account/PremiumTrial.kt` on
Android and Windows). Apps before 1.50.0 / 0.12.0 / 1.13.0 can't start it but honour one started on the page. A shared
playlist lists its songs and the website (`PlaylistShare.swift`, `core/Sharing.kt`), the recap's image carries the
address, and Settings can recommend the app. The website says "unofficial YouTube Music player" in its title and
description, has structured data and a guide for each device (`site/install/`). Avoid "free YouTube Music" and "no ads"
in any text: they invite a takedown.

**LastWave's settings (2026-12-23).** The owner sent photos of LastWave for Android's settings and asked for the same
in every app, where possible. LastWave is GPL-3.0: nothing of it was read or copied, the features were written from the
photos. Done: lyrics sources (LRCLIB with its word timing, YouTube Music's lyrics tab), a version per song, lyrics kept
with downloads, pause at volume zero, new releases, save what plays (all apps); mix length and bass handover on Android
(`MixOptions`), endless shuffle on Android and Windows, music haptics, the phone's effects and "stop when closed" on
Android. The logic is the same in `Services/LyricsText.swift` + `ListeningOptions.swift` (`Tools/LyricsCheck`,
`Tools/ListeningOptionsCheck`) and in `data/Lyrics.kt`, `data/NewReleases.kt`, `VolumePause.kt` on the other two.
Not done, on purpose: LastWave's other lyrics providers (Apple Music, QQ, lrc.red, BetterLyrics: no permission to use
them), a USB driver, direct/Qualcomm outputs, DSD and a DAC volume mode (YouTube's audio is Opus or AAC at 44.1/48 kHz:
nothing to gain; Android 14's own bit-perfect USB is there already). On the iPhone and Mac, endless shuffle and haptics
wait for the engine (`Seaglass/Player`), which another session was working on: that release didn't touch the folder.
Android's haptics and effects panel, and the iPhone's background look for new releases, were never seen on a real
device: ask the owner.

iOS 1.37.0 added the Home's AutoMix demo, "Ordina per il mix", the library's smart collections and
the monthly recap; 1.38.0 keeps playlists imported from a Spotify account in sync with Spotify, one
way (`Models/SpotifyLink.swift`, `Services/SpotifySync.swift`; since 1.53.7 those imported by link too, see below).
iPhone, iPad and Mac only: none of them is on Android or Windows yet. The owner asked why Spotify sync wasn't there; two-way sync was
left out on purpose (it would need the web player's private write queries, matching YouTube songs
back to Spotify's, and would risk the user's Spotify account): don't add it without asking.
1.38.1: the updater reads `Seaglass-release.json` (written by `Tools/release_manifest.py` in
`build.yml`'s release job) from the latest release's downloads before asking GitHub's API, whose
unauthenticated limit (60 an hour per network address) made the Mac's check fail with 403 on the
owner's network. Keep that file in every iOS release.
1.39.0 reads the rest of the Spotify account (the owner asked for every read-only option): liked
songs into Preferiti (linked under `SpotifySync.likedID`), the Home's made-for-you playlists, saved
albums and followed artists (new `SavedCatalog`, with Album and Artisti in the Library), podcasts,
playlist covers, and the listening history files of Spotify's data download (`SpotifyHistory`, in
the recap and the taste). The queries for the liked songs and the Home are learned on their own pages
(`SpotifySession.learn`). Writing to Spotify (two-way sync, likes, export) is still not done: it waits
for the owner's Spotify developer app Client ID (official Web API, Premium, 5 users at most).
1.39.1: on the owner's iPhone the 1.39.0 sheet stopped at once with "Spotify non ha risposto
correttamente" (cause unknown: no Spotify account in CI). The library asked for every kind now falls
back to the page's own query (playlists), and `SpotifyImportError.failed` names the request and the
answer in the message: ask the owner for a screenshot of it if the import still fails.
1.39.2: the owner's screenshot said "likedSongs: not sent by the player": the liked songs' page no
longer sends `fetchLibraryTracks`. `SpotifySession.learn` now returns the read queries a page sent
(ranked by name) and `SpotifyWeb` tries them until one answers with songs (or, for the Home, playlists);
the message lists the queries tried. If it still fails, the next screenshot names them.
1.53.1: a friend of the owner imported 241 songs and 110 were left to review: YouTube Music answered 403
from about the 134th song on, and the import kept asking. Imports now go through
`ImportPace` (`Services/ImportSearch.swift`: 100 searches at once, then one a second, five minutes'
rest after a 403 or 429); the numbers come from that one recording, not from anything YouTube
documents. Don't answer a refusal with retries or another client (SECURITY.md). 1.53.2: a song the songs' filter
leaves out is looked up once more without it, and only an official recording with the same title, artist and
length is taken (`InnerTube.bestWiderCandidate`). Android and Windows still
import the old way.
1.53.7 and 1.55.2 (the owner: "voglio che l'app riesca a creare una sincronizzazione automatica tra le playlist di
Spotify, anche se viene importata con il link", and two screenshots of the 403 from the same friend):
- **A playlist imported from a public Spotify link stays in sync**, with no account. `SpotifyParse.embed` reads the public page
  (at most 100 songs), `SpotifyParse.songCount` says from the playlist's page how many there are, and only when they are more
  Spotify's player is loaded signed out (`SpotifySession.connectToPublic`). `SpotifyLink.byLink` marks these links;
  `SpotifySync` reads them again every six hours, or every hour when short, while Seaglass is open. Playlists imported by link
  **before** this aren't linked: pasting the link again links them (`unlinkedImport(named:of:)`), it doesn't make a second one.
- **`ImportPace` is slower and remembers**: 60 searches, then one every 1.5 s, one every 3 s for an hour after a refusal, a rest of
  5 minutes that doubles at each refusal up to an hour, kept in `UserDefaults` (`importPace`). They are careful guesses, not limits
  YouTube documents. `ImportResume` looks up the songs left when the rest is over, only while Seaglass is in front; the user's own
  imports go before the sync (`PlaylistImporter.makeRoom`).
- Checks: `Tools/SpotifySyncCheck` (the app's own code against a made-up Spotify and YouTube Music, on any computer) and the scene
  `spotify-public:<id>` (`Tools/SpotifyScene`, live and not blocking).
Android 0.18.1 and Windows 1.19.1 have the same pace, and the import's summary searches again by itself while it is open; **they
have no Spotify sync yet**: it is the next thing to bring there (`SpotifyImport.importPublic` is a start on Android).
Android 0.18.1 also fixes the sign-in to Spotify ("Ops, qualcosa è andato storto"): Spotify's page starts with a code by email and
refuses it inside an app; `accounts.spotify.com/login?allow_password=1` opens the one for email and password, with the web view's
own user agent (1.53.7, 1.55.2 and Windows 1.19.1 open the same page). In the app on CI's emulator that page answers made-up details as it should ("Incorrect email address or password"), where the old one failed; the owner has signed in with it.
1.40.0 (the owner asked for "a Dolby Atmos made by you", then for anything that improves the sound):
real Dolby Atmos is licensed and the sources are stereo, so it isn't that. **Audio spaziale Seaglass**
remixes a song on five channels (C, L, R, Ls, Rs) from the karaoke's stems (`Player/SpatialUpmix.swift`:
`SpatialUpmixer` the DSP, `SpatialRenderer` the AAC 5.0 files in `Storage.spatial`, 600 MB LRU) and
plays the file in place of the stream (`PlayerController.startSeaglassSpatial`, like the karaoke's
`switchItem`); iOS's spatial audio renders the channels. Only the first song switches mid-song: the
next `spatialAhead` (2) are made ahead (`prepareNextSeaglassSpatial`, also from `offerUpcoming`) and
start from their file (`readySpatialFile`, checked before `PreparedPlayback` and Opus). AutoMix waits while it is on (it mixes the usual
files). **Loudness dinamica** (equal-loudness shelves following `outputVolume`, iPhone/iPad only) and
**Crossfeed per cuffie** (bs2b, headphones without system spatial rendering) are `Player/SoundProcessing.swift`,
run in `EqualizerTap` after the equalizer; `Player/SoundSettings.swift` feeds them volume and route.
Checks: `Tools/SoundCheck`, `Tools/SpatialCheck` (which renders a real AAC 5.0 file on the runner).
1.41.0 (the owner chose these three from a list of ideas): **Correzione cuffie** (`Player/HeadphoneCorrection.swift`;
the 53 curves in `Player/HeadphoneProfiles.swift` are generated by `python3 -I Tools/headphone_profiles.py` from
AutoEq's results, MIT, credited in THIRD_PARTY_NOTICES.md: add a model there, not by hand), chosen per pair by
the route's port uid (`Preferences.headphoneModels`) or matched in the Bluetooth name; **Restauro alti**
(`TrebleRestorer`, only when the octave over 18.5 kHz is missing) and **Modalità notte** (`Compressor.night`),
both in `SoundProcessor` with Loudness dinamica and the crossfeed. All checked in `Tools/SoundCheck`. Still on
the list the owner saw, not chosen yet: Seaglass's spatial remix rendered binaurally for any headphones, a
hearing test, and Loudness/crossfeed on Android.
1.42.0 (the owner asked for something for the car; they use CarPlay both wired and wireless, depending on the
car): **Modalità auto**. `SoundSettings.car(in:)` takes CarPlay (`.carAudio`) or a Bluetooth port said to be a
car (`Preferences.carDevices`, by uid) or recognized by name (`CarNames` in `Player/CarAudio.swift`: short
brands only as whole words); a car is never headphones, switch or not. In `SoundProcessor`: the driver's seat
(`CarSeat`, a 1.4 ms delay of the nearer side, crossfaded), `Compressor.road`, 1 dB of headroom (ramped);
Loudness off in the car; `PlayerController.wantsSeaglassSpatial` is false while it applies. Checked in
`Tools/SoundCheck`. The Bluetooth codec itself is iOS's choice: don't promise more.
1.43.0 (the owner asked for several custom equalizer presets): **I tuoi preset**. `UserEqualizerPreset`
(`Player/EqualizerDSP.swift`) is kept as JSON in `Preferences.equalizerUserPresets`, read leniently (an odd
entry is dropped or made flat, the rest kept; checked in `Tools/EqualizerCheck`), with the one playing in
`Preferences.equalizerUserPreset`; `Equalizer` selects, saves, renames and deletes them, and dragging a point
edits the one playing. Device-only (not in `SyncedPreferences`), iOS only: Android's equalizer still has one
custom curve.
1.43.1 and Android 0.4.4 (the owner asked for a logo "more like a music app, very intuitive, very like
Spotify", and the websites and GitHub to match): **a new logo**, a dark note with a wave for a flag on a round
badge (coral, pink #ff4f99, violet) over #121212. `python3 Tools/Brand/make.py` draws it (Chromium through
`Tools/Brand/render.cjs`) and writes every copy: AppIcon.png and the Mac sizes, Android's foreground PNGs, themed
icon and notification vectors, the website's and account page's icons, `docs/images/seaglass-banner.jpg`
(README, AltStore header), `site/assets/social.jpg`, and `windows/.../resources` when run on `windows`. Change
the logo there, not in the files. It follows Spotify's style (one flat round badge with one dark shape), not its
mark: don't move it towards Spotify's three arcs in a green circle, which are their trademark. The website moved
from purple to the same near-black. GitHub's social preview can't be set through the API: the owner uploads
`docs/images/social-preview.jpg` in the repository's Settings › Social preview.
Android 0.4.4 (the new icon) is on `main` but not published: `android.yml`'s release needs the
`ANDROID_SIGNING_KEY` secret or APKs signed with the release key in `android-builds/0.4.4/` (as 0.4.3 was), and
on 2026-12-15 neither was there, so the dispatch stopped at "Use the APKs signed with the release key
elsewhere", as it should. When the owner adds one of them, dispatch `android.yml` on `main` with release=true.
**Android 0.9.0 (2026-12-20).** The owner said AutoMix "only fades" on Android: the planner gave a plain blend
to every pair more than 6 % apart in tempo. Now `Planner` matches within the iPhone's "Variazione di tempo"
(`AutoMixTempoBend`, key `automix.tempoBend`), with the rate from the beats where the mix happens, and cuts on the
incoming song's first downbeat (`Style.CUT`, rendered by `MixRenderer`) when the tempos are further apart;
`Analyzer.steadyGrid` puts steady songs' beats on a straight grid (`SongAnalysis.VERSION` 2). The iPhone's Tempo is
on Android too (`playback/PlaybackTempo.kt`, keys `playback.tempo`, `playback.tempoRange`, `playback.keyLock`; the
service sets `PlaybackParameters` only when the effective tempo changes and transitions wait while it isn't 0).
The classic player's bottom row is Spotify's (`ui/PlayerOutput.kt`: the system output switcher and the device's
name); the sleep timer, the equalizer and the karaoke are in the player's "···" (`TrackMenu`'s `extra` slot).
The owner's father (Samsung Galaxy A53) said downloads closed the app. They did on every phone since 0.2.0: Media3's
`DownloadService` was given a channel id with name resource 0, and its `onCreate` calls `getString(0)`, which
throws (`DownloadServiceCheck` reproduces it). `SeaglassDownloadService` now passes
`FOREGROUND_NOTIFICATION_ID_NONE` and comes to the foreground itself, inside a try/catch (Android 12's background
refusal, Android 15's dataSync limit), leaving it while downloads wait for a connection; `Downloads.setVisible`
(MainActivity's start/stop) starts the service when downloads are left unfinished, since Media3 keeps them paused
until the service first runs in a process. `core/CrashLog.kt` writes the next crash to `last-crash.txt`, and the
app offers to share it on the next launch. CI's emulator confirmed it (run of 358326c: five songs downloaded, no crash).
**YouTube playlists from the user's account (2026-12-20).** The owner asked to bring playlists from YouTube; they
chose a link (already there, free) and signing in with Google. The account service links a YouTube account on the
account page (`server/account/src/youtube.mjs`, OAuth web client with the read-only `youtube.readonly` scope, tokens
sealed with AES-GCM under a key derived from `GOOGLE_CLIENT_SECRET`) and lists its playlists and their songs through
YouTube's official Data API; the apps never see Google's tokens. iOS 1.47.0 (`Services/YouTubeImport.swift`,
`Models/YouTubeAccountData.swift`, `Views/YouTubeImportSheet.swift`, `Tools/YouTubeImportCheck`) and Android 0.9.0
(`account/YouTubeImport.kt`, `ui/YouTubeImportDialog.kt`, `YouTubeImportCheck`) import the chosen ones, free, and
remember each import in `youtube-links.json` (not synced), so a new import only appends the songs added on YouTube
since. The entry shows only when `/v1/status` says `youtubeEnabled`, which needs the `GOOGLE_CLIENT_ID` and
`GOOGLE_CLIENT_SECRET` secrets (setup in `server/account/README.md`, "6. YouTube playlists"). While the Google
project is in Testing, only its test users can link, and Google ends each link after 7 days (the apps then say to
link again); going to Production needs Google's verification of the sensitive scope. Windows 1.10.0 has it too
(`account/YouTubeImport.kt`, `ui/pages/YouTubeImportDialog.kt`, `YouTubeImportTest`), the same code as Android's.
**In-app updates, tablets and volume level (2026-12-21).** The owner asked for updates that install themselves on
Android and Windows (Android sent them to the browser, and an APK signed with another key "wasn't compatible": that
was the test-key 0.8.0 APK sent on 2026-12-19, fixed by uninstalling once). Android 0.10.0 (`data/SelfUpdate.kt`,
`data/Updates.kt`, `UpdatesCheck`) checks every 12 hours with JobScheduler (no WorkManager), downloads on unmetered
networks only, verifies the APK (release URL, GitHub's size and SHA-256 `digest`, package, higher version code, the
installed app's signing certificate) and installs it with `PackageInstaller` when nothing plays, nothing downloads
and the app isn't visible; silent (`USER_ACTION_NOT_REQUIRED`) on Android 12+ once Seaglass is the installer of
record, otherwise Android's confirmation through a notification (0.10.0 lacked the
`UPDATE_PACKAGES_WITHOUT_USER_ACTION` permission, so it always asked; 0.10.1 has it, and a `Mutex` around the
downloaded file). Nobody has watched an update install itself on a real phone yet. SECURITY.md lists these checks. 0.10.0 itself still
installs from the browser. Windows 1.11.0 (`update/AppUpdater.kt` `installIfIdle`) installs a ready update straight
away when the window is in the tray, nothing plays (for 2 minutes) and nothing downloads, and the installer
(`/SEAGLASSBACKGROUND`) starts Seaglass again with `--background`. Android tablets (`isRegularWidth()`, 600 dp, in
`ui/Components.kt`) get 3-column Home grids, a 620 dp upright player and settings at 720 dp. "Livello del volume"
(key `audio.volumeLevel`: `loud`/`normal`/`quiet`, offsets +3/0/-5 dB from -14 LUFS, only with "Volume uniforme";
iOS `Models/VolumeLevel.swift` + `Tools/VolumeLevelCheck`, synced by the account; Android `VolumeLevel` in
`data/Prefs.kt` + `VolumeLevelCheck`; Windows `Streams.gain(decibels, level)` + `VolumeLevelTest`) never boosts:
songs below the target stay as they are, unmeasured ones count as -14 LUFS, local files are untouched.
**New release key (2026-12-20).** The key that signed 0.2.0 to 0.4.3 was made in an earlier container of a
cloud session and never saved anywhere lasting, so it is gone, and no build can update 0.4.3 in place. With
the owner's agreement a new key was made (EC P-256, certificate `CN=Seaglass, O=Foglio24`, SHA-256
`b60978d57390426f32b33115f9c85b486b4b8a9e4d3cf5e6456d20e3ef8bfcd7`, now `android/signing/seaglass-cert.pem`).
The private key went to the owner as a file, to keep a copy of and to save as the `ANDROID_SIGNING_KEY` secret;
it is in no branch and in no container. 0.8.0's changelog and the README tell 0.4.3 users to uninstall first
(they lose what 0.4.3 kept on the phone: it had no account sync). The APKs in `android-builds` keep the old
signature; never put new ones there signed another way.
Windows 1.5.4 has the new icons, and only them (`windows/app/src/main/resources`, rendered from main's
`Tools/Brand/make.py`): main wasn't merged into `windows` for it, because that merge conflicts in README.md,
SECURITY.md, HANDOFF.md and site/index.html. This session couldn't change the repository's settings either: the
description should name Windows and the homepage should be the website.
1.44.0 (the owner saw a redesign as mockups on a Design canvas, "Seaglass Nero", and asked for it as a third
look, with a light mode too): **Onda** (`InterfaceStyle.onda`, stored as "onda" under `theme.style`). It reuses
Classico's flat layout: every layout check is `style.isFlat`, never `== .classic`, except where Onda keeps
Seaglass's way on purpose (the player's heart rather than Classico's plus; the liked-songs tile is the wave's
violet since 1.46.0). Colours come
from `FlatPalette` (`.classic`, `.onda`); `ClassicPalette`'s statics read the active one, so a view that uses them
must also read `\.interfaceStyle` from its environment, or it isn't drawn again when the style moves from one flat
style to the other. Corners: `coverRadius`, `radius(flat:seaglass:)` and `flatRadius`. The theme's colour is
fixed in both flat styles (green; Onda's pink, aquamarine since 1.46.0), which also spares every view from following the accent picker. Onda adds
the AutoMix card at the top of the queue (`QueueView.ondaAutoMixCard`, `AutoMixGradient`). Screenshots:
`ui-preview.yml` with kind `onda` (iPhone and Mac, dark and light).
1.45.0: **Modalità serata** (the owner asked for a DJ's evening on top of AutoMix, "without breaking the
current AutoMix", as something switched on separately). It is kept apart on purpose: everything is behind
`PlayerController.partyActive` (the `party.on` key and AutoMix unlocked) or `SegueRequest.party`; with no
moment in the request `SeguePolicy` decides exactly as before (`Tools/SegueCheck` and the others still pass
unchanged), and `SegueRender`, `SegueStage`, `SegueSession` and the deck code weren't touched. A moment
(`PartyPhase` in `Player/Segue/SegueParty.swift`) only picks the length, the speed change, which levels come
first (at the peak `hard` before `filtered`) and which shapes are chosen from; every plan still passes the same
guards and plays through the same renderer. On, it forces AutoMix and its live mix without changing the stored
settings (`transitionSetting`, `liveMixActive`); turning AutoMix off in the queue or the player turns it off.
The arc (`PartyMode`, keys `party.*`, device-only, not synced) and the queue's order (`PartyOrder`, greedy on
`MixOrder.cost` and the evening's energy target) are pure and checked by `Tools/PartyModeCheck`, which also
renders every moment's mix and every shape for steps, clicks and loudness jumps (owner's rule 2). No moment
picks the filtered `echoOut`: PartyModeCheck found that over a fade of a few seconds its repeats still ring
when `SegueRender` is back on the next song's own samples (tail difference about 1e-3), so the player refuses
the render (`tailDifference < 1e-4`) and makes the earlier way's mix. That is so in AutoMix without the
evening too (it can pick `echoOut` among its filtered fades): a rendered mix is lost, never a jump. Fixing it
means `SegueRender` waiting for the echo before handing back, an engine change left for the owner to ask for.
`PartySession` reads the analyses (`AutoMixLibrary.savedAnalysis` reads one kept from an earlier listen without
the audio), never the network, and never moves the next song or the songs added with Riproduci dopo
(`PlayerController.partyStretch`, `reorderUpcoming`). Android doesn't have it (said in the changelog). Since 1.48.0
its page opens from Settings › Riproduzione only: the owner asked to take its row out of the queue.
1.49.0 (the owner saw both looks as mockups and approved them): **Seaglass and Classico refreshed**, Onda left as it
was, so a change for Classico alone tests `style == .classic`, not `isFlat`. `Views/CoverPages.swift` holds what the
pages take from a cover (`CoverTones`, the backdrops, `CoverPageHeader`, the title that shows once scrolled) and
`Views/HomeCards.swift` the Home's cards; Onda's heads are the `ondaHead`/`ondaHeader` functions beside them. What
follows the scrolling reads `PageScroll` in a view of its own, so the page isn't drawn again. On a Mac
`BrowseBackground` must stay a wash that only changes from top to bottom: the window draws it behind the sidebar too.
The library's grid is `library.grid` (on), the volume bar `player.volumeBar` now defaults to off. Android 0.11.0
has the same: `ui/CoverPages.kt` and `ui/HomeCards.kt` are those two files, `playback/CoverTones.kt` the covers' colours
and small blurred copies (drawn stretched, so no live blur), and `PlayerController.State.source`/`playlistId` say what
plays (`plays()` lights a page's shuffle; every `play()` from a page passes its `source`). Windows 1.12.0
has it too, laid out as the Mac's: `ui/CoverPages.kt`, `ui/CoverTones.kt`, `ui/HomeCards.kt`, `ui/pages/HomePage.kt`,
`ui/pages/LibraryPage.kt`, and `data/Taste.kt` for the day's mixes. A page gives its cover to `Page(cover)`: in
Seaglass's style it colours the whole window (`PageCover`), in Classico the page. Look at it without a Windows
computer with `./gradlew :app:test --tests '*StyleScreenshotTest*' -Pshots=<folder>` (`-PshotsOnly=seaglass-dark`,
`-PshotsSize=980x640` for the smallest window); it draws invented songs, without the network.
1.49.1: a `.plain` button with glass takes taps only on its symbol unless it has a `contentShape`, while interactive
glass lights up everywhere (that was "pause doesn't always work"): give every new button one. The player's glass goes
through `PlayerGlass`, still while a sheet is open over it (`playerCovered`), as interactive glass follows touches on
the sheet too. A list's shuffle button is lit through `NowPlayingState.plays(playlist:source:)`.
| Account service | deployed | none | `main`, `server/account/` (deploys by itself) |
| Website | deployed | none | `main`, `site/` (deploys by itself) |
**The website redrawn (2026-12-21).** The owner asked for it "more Apple style, with the same marketing logic and
functions": one page of black and light bands, a highlights carousel, a switcher for the three looks, tabs for the
devices, a comparison of the four versions (`#compare`: update it when a feature reaches another version) and
downloads opened on the visitor's own device. The account page (`server/account`) is a separate service and was not
touched: the build stamps its address on the two links marked `data-stamp="account"`. The build also points the
Windows and Android buttons at the newest release's file, so `windows.yml` and `android.yml` deploy the site again
after a release. The film (`site/assets/film/seaglass.mp4`) goes through a small Worker (`site/worker.js`, for that
folder only) because Safari plays a video only from a server that answers `Range`, which static assets don't.
The pictures come from `Tools/Screenshots/run.sh` with the kind `site` (the `ui-preview.yml` workflow), as 600 px
WebP; the ones that show lyrics use the demo's invented lines. Android's come from the emulator shots of an
`android.yml` run (never those with real lyrics; on a slow runner some are taken before the page is drawn, and are
blank: take another run's), Windows' from `ReadmeScreenshotTest` on its branch (`-Preadme=<folder>`).
Also in 1.45.0: the lyrics' preview under the player's cover (`NowPlayingView.playerLyricLines`) has one fixed
height (`lyricLinesHeight`, scaled with the text size), kept empty when there is nothing to show, and
`PlayerLyricLines` picks the largest font that fits (`ViewThatFits`). The owner saw the cover resize, and
glitch, at every line: keep the cover's size independent of the lines. Screenshots `15d`–`15f` show it.
1.46.0: **Onda redrawn as a look of its own.** The owner found 1.44.0's Onda "literally Classico in purple" and
asked for something new, unlike both other styles. It keeps the flat layout's pages and checks (`isFlat`), but
draws them its own way (`Seaglass/Views/OndaStyle.swift`, `OndaHome.swift`): ocean colours (`FlatPalette.onda`,
`OndaColors`: aqua, blue, violet; aqua is the fixed theme colour, deeper in the light mode), rounded type for the
whole app (`InterfaceStyleModifier`'s `fontDesign`), still waves at the top of every page (`OndaBackdrop` through
`FlatBackground` and `AmbientBackground`; fixed height from the screen's top so the pinned header shows the same
slice, plain with Reduce Transparency), a floating dock and a pebble mini player with a progress ring
(`OndaBottomBar`), its own Home on iPhone, iPad and Mac (`HomeView.ondaSections`: the day's first mix as
`OndaMixHero`, the others as `OndaMixBubble`, moods as `OndaMoodChip` in `OndaFlowLayout`, recent songs in
circles), the library as a grid of cards by default (`LibraryView.showsGrid`), the player's line waving while it
plays (`PlayerScrubber` with `onda`; the wave doesn't travel, so nothing redraws between position updates), a
gradient play button and waves of the cover's colour at the player's foot, round settings icons. Nothing moves
continuously anywhere in it, for the battery. Classico is untouched.
1.46.1 fixes Onda's note in Settings › Aspetto, which still described 1.44.0's pink look. The same week the
three styles and their light mode reached Android 0.6.0 (`android/.../ui/FlatStyle.kt`, `Palettes.kt`; CI's
screenshots 20–33 show them) and Windows 1.6.0 (branch `windows`: `ui/Theme.kt`, `ui/StyleViews.kt`; Windows
starts in Classico, its old look). Both bundle Nunito (SIL OFL) for Onda's rounded type.
Then the iPhone's sound reached Windows 1.7.0 (Crossfeed, Correzione cuffie, Restauro alti, Modalità notte and
"I tuoi preset"; no Loudness dinamica or Modalità auto, as on the Mac) and Android 0.7.0 (all of it, Modalità
auto by Android Auto or a car's Bluetooth), on one Kotlin DSP (`SoundProcessing.kt`) shared by the two apps; the
53 AutoEq models are in `headphone-profiles.json` beside each, written by `Tools/headphone_profiles.py`.
1.46.2 brings Onda to the pages that were still Classico: the search field (`SearchView.ondaSearchField`), the genre
tiles, the queue sheet (`OndaSheetBackground`, `OndaPlayDisc`), the lyrics (rounded type, the player's waves behind
them) and their card under the player, and an Onda head for Cronologia, Preferiti and Download
(`TrackCollectionView.ondaHeader`). Section titles use `FlatListHeader` (`OndaTitleWave` under them in Onda); CI's
Onda screenshots 14–17 show the new pages.
1.46.3 brings Onda to the lyrics full screen (`NowPlayingView.background`: the cover's colour mixed into
`OndaColors.ink`, always dark, so `lightPlayer` is false there; `SyncedLyrics` writes the sung line with
`OndaColors.linear`), the karaoke (`SingControl`, `KaraokePreparingCard`), the tempo panel (`TempoView`, `TempoFader`)
and the player's buttons that are on (`PlayerButtonOn`). It fixes the cover's shadow, which the classic player's
scroll view clipped inside the page's margins (the scroll view is now as wide as the screen, the margins inside it),
and the search's pinned section headers in the flat styles (`FlatSection` makes the title the section's first row).
CI's Onda screenshots 18–20 show tempo and the lyrics in the light mode.

See `git log` on `main` and `windows` for the heads; this file is updated with every release.

**Waiting on the owner, not on code:** the GitHub secret `TICKETMASTER_API_KEY` (read by
`.github/workflows/account.yml`). Without it the account service can't fetch concerts, so the
"events near you" card under the classic-style player stays empty. Don't put a key in the
repository; remind the owner if events come up.

**AutoMix's beats on Android (2026-12-22, 0.10.2; see the changelog).** `RealMusicCheck`
failed on "Despacito" before 0.9.0, and passed after it for the wrong reason: `steadyGrid` drew a straight line
through strayed beats, both ends half a beat off, and a song mixed into itself agrees with itself. `Analyzer` now has
the iPhone's tracker and grid fit (`fitGrid`, judged on the onsets), tries each half of the minute, and settles the
half beat with the bass (`onTheBeat`); `WindowAnalysis.isSteady` decides whether `Planner` may match
(`SongAnalysis.VERSION` 3). Measured against Beat This! on the 79 JamendoLyrics songs, each mixed into itself: 28 of
72 matched mixes in step before, 33 of 46 now (11 out of step, against 40; the others have no beat there to judge).
**Never judge the beats only by the analysis's own**: `AnalyzerCheck` uses songs whose beats are known. Still open:
tempos read at 4/3, and off-beats the bass doesn't settle; the iPhone has Beat This! for those. Windows has
had the same since 1.12.1: `Analyzer.kt` is Android's file with another package (copy it over when it changes), over
80 s instead of 60; its `Planner` is its own (longer mixes, both songs bending) with the same `isSteady` rule, and never
plans a mix from a point already played (`notBefore`). Its checks: `AnalyzerTest`, `PlannerBeatTest`,
`AutoMixEngineTest`.

## 3. Branches: get this right

- `main`: iPhone/iPad/Mac (`Seaglass/`, `Mac/`), Android (`android/`), the account service, the
  website, `Tools/`. **The Windows code is not on `main`.**
- `windows`: `main` as of `45e33b9` plus `windows/`, `.github/workflows/windows.yml`, and Windows
  sections in `AGENTS.md`, `README.md`, `SECURITY.md`, `THIRD_PARTY_NOTICES.md`. All Windows work
  and Windows releases happen here.
  - Never merge `windows` into `main`, and never bump or tag Windows from `main`.
  - The Windows build reads the iPhone app's translations (`Seaglass/Resources/*.lproj/Localizable.strings`)
    from the `windows` branch's own copy. When you need newer strings from `main`, merge
    `origin/main` into `windows` with a merge commit (no rebase, no force push).
- `cursor/windows-desktop-34a4`: Cursor's broken first attempt (released as `windows-v0.1.0`, a zip
  with no updater). Ignore it; don't delete it.
- The many `cursor/*`, `feature/*`, `test/*`, `claude/*` branches are old. Don't work on them.
  Start new work from `main` (iOS/Android) or `windows` (Windows) on a new branch, then publish as
  `AGENTS.md` says.

## 4. The Windows app (where the active work is)

The owner asked for: a Windows app with **every feature of the iPhone/Mac app**, automatic updates
that only follow Windows releases, and a real installer that lets the user choose the desktop icon.
The installer and the updater are done; feature parity is partly done (section 5).

Since 1.2.0 the window looks **as close to Spotify's as possible without copying it** (the owner's
request): black around three rounded panels whose borders are dragged to resize them (library on the
left, page in the middle, "In riproduzione" / queue / lyrics on the right), Home and the search in
the middle of the top bar, Spotify's player bar, a full player with every control (previous, play,
next, shuffle, repeat, lyrics, translation, queue, Tempo, timer, volume), the equalizer inside
Settings. The owner complained about **unreadable text**: keep every text colour at 4.5:1 on its
background (`Theme.kt` has `contrast()` and `Color.forWhiteText()`), test the smallest window
(`-Pwindow=980x640`) and look for text squeezed into columns (give the long text `weight` and
`maxLines = 1`, never the button beside it).

Stack: Kotlin 2.1 on JVM 21, Compose Multiplatform Desktop 1.8, Gradle wrapper, OkHttp 5,
org.json, JNA (Windows APIs), JavaCPP FFmpeg 7.1 (decoding). Google's Maven Central mirror is
first in `settings.gradle.kts` because Maven Central sometimes refuses CI.

Map (`windows/app/src/main/kotlin/com/onda/seaglass/`):

| Path | What it does |
| --- | --- |
| `Main.kt` | Start-up order, tray icon, window, keyboard shortcuts |
| `MediaPanel.kt` | The song in Windows' media panel, through `seaglass-media.exe` (`windows/media/media.cpp`) |
| `WindowsIntegration.kt` | Single instance (loopback socket), start with Windows (registry), media keys (low-level keyboard hook) |
| `SelfTest.kt` | `Seaglass.exe --self-test`: what CI runs after a real install |
| `audio/Decoder.kt`, `ByteSource.kt` | FFmpeg decoding through custom I/O; output 48 kHz stereo float |
| `audio/Engine.kt` | Render thread, two decks with ring buffers, gapless, crossfade, AutoMix transitions, equalizer, volume, Tempo; Java Sound output or a null sink |
| `audio/TimeStretch.kt` | WSOLA, Tempo with the key kept |
| `audio/Player.kt` | Queue, shuffle/repeat, play next, radio at the end of the queue, sleep timer, picks local file / download / cache / stream, prepares AutoMix 75 s ahead |
| `audio/automix/` | `Analyzer` and `Planner` copied from Android, `AutoMix.kt` (analysis cache, plan, `Transition`) |
| `data/` | `InnerTube`, `Streams`, `Lyrics` (shared with Android), `LyricsTranslator` (through the account service's `POST /v1/translate`, Workers AI), `Library`, `Downloads` (+ `SongCache`), `LocalMusic`, `Recommendations`, `SongDetails`, `LastFM` |
| `account/` | Seaglass account: PKCE sign-in in the browser, callback through the `com.onda.player.auth:` protocol, token protected with DPAPI, sync (`LibraryMerge`, the iPhone's rules), Premium (`Account.unlocks()`) |
| `update/AppUpdater.kt` | Updates from `windows-v*` releases only |
| `ui/` | `Shell.kt` (top bar, the three resizable panels, library), `PlayerBar.kt` (bar, controls, Tempo panel), `Panels.kt` (now playing, queue, lyrics with translation, full player), `Theme.kt` (palette), pages, settings with the equalizer |
| `core/` | HTTP, JSON, translations (`L10n`, `tr("Italian key")`), paths, settings, `Log` (the app's log the owner can send: `%LOCALAPPDATA%\Seaglass\Logs\seaglass.log`) |

Rules the code depends on (break one and something fails in ways tests may not catch):

- **The audio render thread never allocates, locks or logs.** Shared parameters are `@Volatile` or
  copied before use.
- **JavaCPP limits callback instances per type.** All decoders share one pair of FFmpeg I/O
  callbacks with an opaque id (`Decoder.kt`, `Io`). Creating callbacks per decoder broke
  concurrent decoding ("Unsupported audio file").
- **Streams** are fetched as 512 KB ranged chunks (`&range=`), four ahead, and the whole song goes
  to `SongCache`. YouTube stream URLs are bound to the IP that requested them.
- **AutoMix**: the planner (`automix/Planner.kt`) follows the iPhone's: beats matched up to 12 %
  apart (16 bars when within 6 %), otherwise a crossfade (longer into a song's own fade-out). The
  engine starts the mix on its planned frame (it splits the block), and drops the plan for a
  crossfade if the next song isn't ready by then. The incoming song's rate is exactly 1.0 when the
  transition ends; after a tempo glide the deck settles on a whole sample and plays untouched.
  AutoMix's decisions go to the app's log; when the owner says "AutoMix doesn't work", ask for it. `AutoMixEngineTest` checks no step
  beyond the songs' own, no loudness jump over 3 dB between 50 ms windows, exact samples after the
  mix. Keep it green and extend it with every AutoMix change.
- **Media keys** are handled only by the keyboard hook on Windows; handling them in the window too
  made them count twice.
- **Secrets** (account token, Last.fm session) only through DPAPI (`SecureStore`), never in the
  settings file or logs.
- **Updater**: only release assets named `Seaglass-Setup.exe` under
  `https://github.com/Foglio24/onda/releases/download/windows-v…/`, size and GitHub's SHA-256
  digest checked (again right before running), run with
  `/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /CLOSEAPPLICATIONS` on restart or quit.
- **Installer** (`windows/installer/Seaglass.iss`, Inno Setup 6): per user, no admin rights,
  `{localappdata}\Programs\Seaglass`; tasks "desktop icon" (checked) and "start with Windows"
  (unchecked); registers the sign-in protocol; uninstalling keeps the user's library.
- **Data**: `%APPDATA%\Seaglass` (library, settings), `%LOCALAPPDATA%\Seaglass` (cache, downloads,
  updates). `-Dseaglass.home=<folder>` (or `-Phome=` with `runDev`) moves both, for tests.
- **Translations**: UI text is `tr("Italian text")`. Keys come from the iPhone app's
  `Localizable.strings` plus Windows-only ones in `windows/app/src/main/l10n-windows/<lang>.strings`.
  `L10nTest` fails if a `tr()` key is missing in any language or its specifiers differ.
- **Premium** features are locked behind `Account.unlocks()` as on the iPhone (AutoMix, Tempo,
  link import, lyrics translation, and every Premium feature you add).
- **Tempo**: `Engine.keyLock` on uses `TimeStretch` (WSOLA, pitch kept); off uses the deck's
  variable-rate reading (pitch follows, as a turntable). `TempoKeyLockTest` checks both.

Build and check, from `windows/` (JDK 21):

```sh
./gradlew :app:test                               # all tests; add -Plive=true for YouTube Music
./gradlew :app:runDev -Phome=/tmp/sg -Pheadless=true   # run with its own profile, no sound card
```

CI (`.github/workflows/windows.yml`, runs on pushes to `windows` touching `windows/**`): tests on
Ubuntu (the live YouTube test is non-blocking), then on `windows-latest` it builds the app and the
installer, **installs it silently**, checks the exe, the desktop shortcut and the protocol key,
runs `--self-test` (FFmpeg decodes Opus, DPAPI works), uninstalls it and checks it's gone.

Releasing Windows:

1. Add `## X.Y.Z (YYYY-MM-DD)` at the top of `windows/CHANGELOG.md` with what changed (the app's
   version comes from that heading; it must increase).
2. Push to `windows`; wait for CI to be green.
3. Dispatch `windows.yml` on ref `windows` with `release=true`.
4. Check: release `windows-vX.Y.Z` exists with `Seaglass-Setup.exe` (about 130 MB) and a sha256
   digest, it is **not** "Latest", and "Latest" is still the iOS `v…` release. Installed apps update
   themselves within the hour or on the next start.

## 5. What's missing on Windows (the owner wants all of it), in order

Port from the Android code when it exists (same Kotlin, same server formats), otherwise from Swift.
Each one: Premium-gated where it is on the iPhone, translated in all languages, with tests,
released as a new `windows-v` minor version.

1. **Windows media controls (SMTC).** Done in 1.20.0 (`windows/media`, `MediaPanel.kt`).
2. **Karaoke AI** (Premium). Port `android/.../playback/karaoke/` (`MdxSeparator`, `KaraokeStems`,
   `KaraokeModel`, `KaraokeProcessor`, `Fft`, `Resample`) with ONNX Runtime for Java (already in
   `windows/gradle/libs.versions.toml`, unused so far). The model is downloaded on first use and its
   SHA-256 checked (`KaraokeModel.kt` has the URL and hash). Vocal slider as `Seaglass/Views/SingControl.swift`.
   No allocation on the render thread.
3. **Song recognition** (Premium): iPhone only so far (`Seaglass/Services/MusicRecognizer.swift`,
   `RecognitionSignature.swift`, `RecognitionAPI.swift`, `RecognitionOperation.swift`,
   `Views/RecognitionView.swift`). Microphone through Java Sound `TargetDataLine`.
4. **Podcasts**: `Seaglass/Services/InnerTube+Podcasts.swift`, `PodcastLibrary.swift`,
   `Views/PodcastViews.swift`.
5. **Playlist import from Spotify and Apple Music links** (Premium; Windows imports only YouTube
   Music links now): `Seaglass/Services/PlaylistImporter.swift`, `PlaylistImportFile.swift`,
   `Views/PlaylistImportReview.swift`.
6. **Classic style's player cards** (artist, events, credits; the window itself is already Spotify-like):
   `Seaglass/Views/InterfaceStyle.swift`, `ClassicSongCards.swift`.
7. Smaller gaps: "what's new" after an update (`Services/ReleaseNotes.swift`), the playlist mix
   views (`Views/MixViews.swift`), and AutoMix quality: Windows uses Android's analysis; the
   iPhone's is better (`Player/BeatThis.swift`, `VocalDetector.swift`, `MixDesign.swift`).
8. Nice to have: a smaller installer (list the
   jlink modules instead of `includeAllModules`). The installer isn't code-signed, so Windows shows
   "unrecognized app"; there is no certificate, don't invent one.

## 6. Not verified yet

- **Website, 2027-01-01.** Browser layout and download routing checks use emulated viewports.
  Hardware installs from the website and an AltStore handoff on a physical iPhone were not tested.
  The translated copy was generated and edited without a separate native-speaker review. App text
  baked into screenshots and the original film graphics retain the language in which they were captured.

- **iOS 1.45.0's Modalità serata on a device.** CI checks the moments' plans, renders them and every shape a
  moment can choose (exact ends, no speed step, no click, no loudness jump) and the queue's order; nobody has
  heard an evening yet. To try: the three moments by hand on the same playlist (Aperitivo long and soft,
  Picco short with cuts on the downbeat between far tempos), "Riordina ora" with downloaded songs (the next
  song must not move), and that turning it off gives back today's AutoMix.
- **iOS 1.40.0's sound features on a device.** CI checks the DSP and writes a five-channel AAC file on
  macOS; nobody has heard them yet. To try with AirPods: Audio spaziale Seaglass on, a song played for
  the first time (badge "Spazio Seaglass n%", then "Spazio Seaglass · 5.0" as the format), whether iOS
  really spatializes the five channels (the AirPods' Control Center tile should say multichannel /
  spatial), the voice in front and the ambience behind, the switch back when the AirPods are taken
  off, and Ampiezza changes (a new file per width). Loudness dinamica: bass coming up as the volume
  goes down. Crossfeed: only with headphones, off with Spatial Audio on.
- **iOS 1.43.0's saved equalizer presets on a device.** EqualizerCheck checks how they're stored and read
  back. To try: save, rename (the alert's text field), delete by swiping, editing the one playing, and that
  they're still there after the app is closed.
- **iOS 1.42.0's Modalità auto in a real car.** CI checks the names, the seat delay (exact, and no click
  when it changes or goes), the road's levels and the headroom. To try: the `portName` real head units give
  (add the ones `CarNames` misses), that CarPlay wired and wireless both report `.carAudio`, the voice moving
  to the middle with Posto di guida, and the remix stopping when the car connects with Audio spaziale
  Seaglass on.
- **iOS 1.41.0's Correzione cuffie, Restauro alti and Modalità notte on a device.** CI checks the curves
  (no added level, names recognized, applied as drawn), the restorer on cut and whole spectra and the
  compressor's levels. To try: the name iOS gives real AirPods (`portName`) and that `uid` stays the same
  across connections (the choice in "Modello cuffie" is stored under it); a 128 kbps song with Restauro
  alti (brighter top, nothing on an Opus song); night mode on a dynamic song.
- **iOS 1.37.0's four features on a real iPhone, iPad and Mac.** CI checks their logic (AutoMixDemoCheck,
  MixOrderCheck, SmartCollectionsCheck, MonthlyRecapCheck) and runs them in the Mac app
  (`Tools/FeatureScenes/run.sh`: the AutoMix demo over a playing queue, "Ordina per il mix" on a playlist
  analysed in part, the smart collections, plays recorded once through pause, seek and "Riprendi", the
  recap's image); the simulator only takes screenshots. Not heard or tapped by a person yet: the demo's
  sound through Bluetooth and CarPlay (it plays a file beside the player, so the lock screen still shows
  the paused song), the system share sheet and the Photos permission when saving the recap, and the
  first analysis of a large playlist on a real phone (one song at a time; a few seconds each).

- **iOS 1.39.3's spatial audio from Control Center** (with AirPods): No, Fixed and Head Tracked should
  apply at once. `PlayerController.refreshSpatialization` tells the items again (no formats for 150 ms,
  then the app's) when `renderingModeChangeNotification` / `spatialPlaybackCapabilitiesChangedNotification`
  arrive or the app becomes active with the route's rendering changed; announcements for 1.5 s after are
  ignored (its own change triggers them). Fixed and Head Tracked look the same to the app (both spatial).
- **iOS 1.39.0's Spotify reading with a real account.** The liked songs' query (`fetchLibraryTracks`,
  learned on /collection/tracks) and the Home's (`home`) have only been checked against answers shaped
  as the web player gave them when written (`Tools/SpotifyImportCheck`); the library with every kind
  is the same query as before with no filter. To try: an import with liked songs, a made-for-you
  playlist, albums, artists and podcasts ticked; then a sync of Preferiti after liking a song on Spotify.
- **iOS 1.38.0's Spotify sync with a real Spotify account.** CI has no Spotify account: it checks only
  the merge (`Tools/SpotifyImportCheck`: keys, plan, placement, user edits kept, incomplete readings
  ignored). To try on a device: import a playlist with the toggle on, add and remove songs on Spotify,
  edit the Seaglass copy, then "Sincronizza ora"; check that the hidden web view (`SpotifySyncHost` in
  `RootView`) loads the player at the window's size and that opening the import sheet during a sync
  waits for it to stop (`SpotifySync.stop()`).
- **Streaming and sound on a real Windows PC** are tested only by the owner (they use it). The
  development machine couldn't play YouTube streams (URLs bound to another IP) and has no sound card;
  CI checks decoding, install, DPAPI and the updater, not live playback. Test AutoMix and the engine
  with real music from local files: Creative Commons songs from Jamendo
  (`https://prod-1.storage.jamendo.com/download/track/<id>/mp32/`, ids in
  `AutoMix-listening/CREDITS.txt`) played through `Engine` with a capture sink (see
  `AutoMixEngineTest`); never commit them. A local HTTP server answering `&range=a-b` stands in for
  YouTube's streams (`StreamSource`).
- **Lyrics translation** was tested against a stand-in for Workers AI (the account service's
  tests); the live endpoint answers, but a real translation needs a Premium account's token.
- Artist pages may come back reduced (no albums) from some IPs.
- Users of Cursor's `windows-v0.1.0` zip won't be updated automatically: they must install
  `Seaglass-Setup.exe` once.

## 7. Traps already hit (don't repeat them)

- **Audio in automated checks.** Apple audio startup and screenshot playback use generated AAC and Opus over loopback HTTP.
  Android checks byte ranges and offline cache against an in-process HTTP response, AutoMix against encoded generated
  rhythms, and karaoke against synthesized speech and tones. The Android emulator APK uses a generated Opus asset in
  the screenshot build type. The APKs distributed on GitHub use the release build type. Live catalog checks read metadata.

- OkHttp 4's nullable body broke the shared Android code: use OkHttp 5.
- `AVFMT_FLAG_CUSTOM_IO` isn't in the FFmpeg bindings: the value is `0x0080`.
- A deck short of data during a mix caused gaps: read only what both decks have (`available()`).
- InnerTube's song-search filter sometimes returns nothing: fall back to the plain search.
- `return@repeat` in Kotlin is a `continue`, not a `break` (it broke the sync loop).
- Tests that run faster than real time race the player: the AutoMix test paces its sink at 20×.
- A Kotlin parameter named `size` hides `PointerInputScope.size` inside `pointerInput { }`.
- The screenshot helper must never `pkill -f seaglass`: it kills the shell running it (its command
  line holds the path). Kill `seaglass.MainKt` instead.
- Touch wording ("Tocca…") is wrong on a PC: use "Fai clic…".
- iOS: `Tools/*Check` scripts run on macOS only; CI (`build.yml`) runs them.
- **Android: a glass button cut by the screen's bottom edge, half under the glass tab bar, freezes CI's emulator** (the
  whole machine, `adb` included; software GPU). Found on 2026-12-25, when 0.16.0's recap gained the Mese/Anno picker and
  "Salva" came to sit there: 7 emulators out of 7 froze within five openings; with 36 dp more on top, 0.15.0's page did too
  (3 of 3); without that button's glass, 0 of 56 openings. The run stayed green, with empty pictures: `screenshots.sh` now
  says so and stops. No phone is known to do it, but other glass in the pages can scroll there. **Look at the pictures
  before publishing.** The last one, `46-tablet-landscape-lyrics`, stops the emulator too, and did before 0.16.0 (2 of 3 of
  0.15.0's runs); its cause isn't known. The pictures that show Home instead of a song are YouTube refusing the runner.
- **Don't move `main` to other workflow files while a release is running.** Android 0.14.1's first run (2026-12-25) passed
  everything and then couldn't create its release: 403, "Resource not accessible by integration". In between, `main` had
  gone from 1.53.3 back to 1.54.0, whose `build.yml` is different, and a workflow's own token can't tag a commit
  whose workflow files are no longer those of a branch (the same release went through with `main` left alone). Wait for every release started from `main`, then move it.
  In a hurry, `main` can move if its workflow files stay the same: on 2026-12-28 1.55.4 went to TestFlight (145) while 1.53.9 was
  still coming out, with 1.53.9's `build.yml` and `testflight.yml` left in `main`, and both went through; the 1.55.x ones came back after.

## 8. Releasing the other apps (short version of `AGENTS.md`)

- **iPhone/iPad/Mac**: bump `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` in `project.yml` +
  `CHANGELOG.md`; fast-forward `main`; dispatch `build.yml` on `main` with `release=true` (cancel
  the duplicate run the push started); check `v…` is "Latest" with the IPA and `Seaglass-mac.zip`;
  dispatch `altstore-source.yml` and check the source shows the new version. Upload to internal
  TestFlight with `testflight.yml`, `upload=true` and `internal_only=true`.
- **Android**: bump `versionCode` (must increase) and `versionName` + `android/CHANGELOG.md`;
  dispatch `android.yml` with `release=true`; check `android-v…` is not "Latest".

## 9. Parity with the iPhone app (owner's request of 2026-12-19)

The owner asked for Android and Windows to match the iPhone app, **in features and in looks**, and to keep
going until they do. It is a long job (the iPhone app is about 50,000 lines, Android 10,000, Windows 14,000):
work through the lists below in order, release each step (Android: `android.yml`, still waiting for the release
key, so its steps pile up on `main` until the key is there; Windows: `windows.yml` on the `windows` branch),
and tick the items here as they land. Write each piece once in Kotlin where it can serve both (Windows was
ported from Android and shares its models, InnerTube, lyrics and AutoMix analysis; Windows already has the
account, Last.fm, link import, recent searches, local music and Spotify import that Android lacked, so those went
from Windows to Android). Platform-only iPhone features are left out on purpose and say so in the changelogs:
Apple's spatial audio (Audio spaziale Seaglass writes a 5.0 file for AirPods), the Mac's menu bar, AirPlay,
iOS widgets (Android gets its own home-screen widget), CarPlay (Modalità auto becomes Android Auto/car Bluetooth
on Android, nothing on Windows).

**Android** (from 0.4.4):
- [x] Seaglass account, Premium locks and library sync (0.5.0: `account/` from Windows, sign-in in the browser
  with the `com.onda.player.auth` scheme, token encrypted with an Android Keystore key in `SecureStore`;
  `LibraryMergeCheck`; `L10nCheck` checks every `tr(...)` key against the tables).
- [x] The Seaglass browsing look of iOS 1.36.19–1.36.21: Home's greeting card, the moods grid, Library as
  coloured rows, Settings as grouped cards with the account at the top, the tab bar with the mini player (0.5.0).
- [x] Last.fm, recent searches with covers, results while typing, song info (0.8.0: `data/LastFM.kt` from Windows,
  secret and session in `SecureStore`, scrobbles decided by `ListeningLog` with one delayed wake-up per play, no
  timer while Last.fm isn't connected; `data/RecentSearches.kt` under `search.recentItems`, reading and still
  writing 0.7.0's `search.recent`; `SearchModel.type` searches 250 ms after the last key; `data/SongDetails.kt`
  and `ui/SongInfoScreen.kt`, route `song/{id}`; `LastFMCheck`, `RecentSearchesCheck`, `SongDetailsCheck`).
- [x] Link and file import (0.8.0: `data/PlaylistImport.kt` copied from Windows, `ui/ImportDialogs.kt`,
  checked by `PlaylistImportCheck`; YouTube links free, the rest Premium).
- [x] Local files (0.8.0: `data/LocalMusic.kt` reads Android's media library (`MediaStore`, READ_MEDIA_AUDIO or
  READ_EXTERNAL_STORAGE up to Android 12) and keeps it current with a debounced `ContentObserver`; a phone song's id
  is `local:<MediaStore id>`, played from its `content://` URI by `SwitchingDataSource`'s `ContentDataSource`;
  `ui/LocalFilesScreen.kt`, route `device-music`; search's "Sul dispositivo"; `LocalMusicCheck`. AutoMix's
  analysis, karaoke, radio, downloads and sharing skip `local:` ids, so phone songs blend with the plain transition.)
- [x] Interface styles: Classico and Onda, light and dark mode (0.6.0: `data/Prefs.kt` `InterfaceStyle` and
  `AppearanceMode` under `theme.style` / `theme.mode`; `ui/Theme.kt` `Palette`/`Palettes` with the iPhone's
  colours, `StyledTheme`, `coverCorner`/`styleCorner`; `ui/FlatStyle.kt` the bars, mini players, profile menu,
  header, pills, Onda's waves; the flat Home, library, search and player beside Seaglass's in their screens.
  Onda's type is Nunito, `res/font/nunito.ttf`, licence in `assets/licenses/`. CI screenshots 20–33.)
- [x] Sound: saved equalizer presets, Loudness dinamica, Crossfeed, Correzione cuffie, Restauro alti,
  Modalità notte, Modalità auto (0.7.0: `playback/SoundProcessing.kt`, the same file as Windows's but for its
  package, run by `SoundAudioProcessor` after the equalizer; `SoundSettings` reads the route from `AudioManager`
  (Android Auto by the car UI mode, a car's Bluetooth by `CarNames` or "È un'auto") and the music volume; the
  iPhone's preference keys; `SoundProcessingCheck`, `SoundPathCheck`).
- [x] The lyrics' preview in the player (0.8.0: `ui/PlayerCards.kt`: `PlayerLyrics`, one LRCLIB lookup per song
  shared by the lyrics page and both previews; `PlayerLyricLines` under the cover with `lyrics.inPlayer`; the classic
  player's cards `LyricsPreviewCard`, `UpNextCard`, `SongCards` (artist with `ArtistPage.monthlyListeners`, credits
  with `SongDetails.people`) under `NowPlaying.kt`'s `ClassicPlayerPage`, whose `NestedScrollConnection` lets the
  player be pulled down at the top; CI screenshots 24b and 27b. Not yet: the concerts card.)
- [x] Segna il mix sulla barra (0.8.0: `TransitionInfo.mark`, published by `Transitions.tick` from the chosen plan,
  drawn by the `Scrubber` a minute ahead; `player.transitionMark`, on by default as on the iPhone).
- [x] Monthly recap (0.8.0: `data/MonthlyRecap.kt`, the iPhone's rules on `ListeningLog`'s plays, checked by
  `MonthlyRecapCheck` with the iOS check's cases; `ui/MonthlyRecapScreen.kt`, route `recap`, the story card drawn
  at 3 px per dp into a `GraphicsLayer` for a 1080 × 1920 PNG, shared through the `${applicationId}.files`
  FileProvider (cache `recap/` only) or saved with MediaStore in Pictures/Seaglass; CI screenshot 07b).
  The smart collections and the listening log were already there (0.5.0).
- [ ] Ordina per il mix, Prova AutoMix, AutoMix's Avanti option, Modalità serata, the concerts card under the player,
  Spotify's streaming history in the recap.
- [x] Playlists from the Spotify account (0.15.0, see section 2).
- [ ] Podcasts, song recognition, a home-screen widget, "what's new", Spotify's liked songs and sync, saved
  albums and followed artists.

**Windows** (from 1.5.4, on `windows`):
- [x] Windows media controls (SMTC).
- [ ] The lyrics' preview in the player.
- [x] Saved equalizer presets and the sound features (1.7.0, below).
- [x] Interface styles: Seaglass, Classico (the old window) and Onda, each light and dark (1.6.0: `ui/Theme.kt`
  `Style`, `Palette`, `palette()`; `ui/StyleViews.kt`; stored as `app.style`, default "classic"; Nunito in
  `resources/fonts`; `StyleScreenshotTest` draws every style with `-Pshots=<folder>`).
- [x] The listening log, smart collections and monthly recap (1.8.0, below).
- [ ] Ordina per il mix, Prova AutoMix, Modalità serata.
- [ ] Song recognition (microphone), podcasts, Spotify sync, saved albums and artists, "what's new", the
  playlists' Mix.

## 10. Motore Seaglass: a second audio engine on iOS (beta, published in 1.52.0)

The owner asked for it on 2026-12-22, with these rules: chosen in the settings beside Apple's, AutoMix, Tempo and
Karaoke all working on it, and no jump, distortion or bug between one mix and the next. It was kept off GitHub until
the owner asked, on 2026-12-23, for one release with everything (1.52.0). It is still marked "Beta" and Apple's is the default.

- **Where.** `Seaglass/Player/Engine/`: `EngineFeed` puts the sound together some five seconds ahead on its
  own queue, `EngineRenderer` is the audio thread, `SeaglassEngine` is the player, `EngineFiles` reads files and
  Opus streams, `EngineLongStream` the long ones, `EngineOutputs` has the two outputs (`EngineAudioOutput`,
  AVAudioEngine in stereo; `EngineAroundOutput`, around the listener), `EngineFollow` decides what follows a song. The rest is
  "Motore Seaglass" at the end of `PlayerController.swift`. The setting is Impostazioni › Audio › Motore audio
  (`audio.engine`, Apple's by default, kept on the device and not in the account).
- **How songs meet.** AutoMix's rendered mix is lined up with the playing song on the exact sample, then the next
  song's own file takes over from the mix in the same way. Without a mix: an equal-power crossfade, or one song
  after the other with no gap.
- **What only it does** (asked for on 2026-12-23): AutoMix and the crossfade at any tempo (the songs are mixed at
  their own speed, and the tempo changes what comes out); AutoMix with the karaoke on, once the next song's parts
  are ready (`prepareNextParts`; the mix is made twice, of the voices and of the backings, and a transition designed
  in a playlist becomes a plain crossfade); the key from -6 to +6 semitones; reverb and echo (`EngineEffects`), with
  the presets "Slowed + reverb" and "Nightcore"; loops of 1, 2, 4 or 8 bars on the beat (`EngineBars`), where "Avanti"
  is a cut; with the queue repeated, the first song joined to the last. All of it is in the Tempo panel
  (`TempoView`), Premium as the tempo is, and shown only with this engine chosen.
- **Podcasts and songs over 20 minutes** (asked for on 2026-12-23, with the next one) are read in pieces, a few minutes
  around the place heard and never the whole file (`LongOpusStream`): the WebM file's index says where each moment is.
  An episode has its own speed and no key, effects or loops; AutoMix and the separation leave long songs alone.
- **"Audio spaziale Seaglass" as the songs play.** `EngineSurround` puts them on six channels: a song in one piece as it
  is in front with its ambience behind, one in its two parts with the voice in the centre. The player starts with the
  first and goes to the second once the song is separated (`startSurround`; the next two are separated ahead, in the
  foreground only). AVAudioEngine can't have more than two channels placed by the system's spatial audio, so they go
  to `AVSampleBufferAudioRenderer` (`EngineSystemSink`), made 0.25 s ahead by `EngineQueue`: a pause, a seek, another
  song or another tempo end that run and start a new one from the very sample. In another key it is stereo. Over
  AirPlay, or where the renderer refuses, the five-channel file plays on AVPlayer, as with Apple's engine.
- **Its mixes' files** hold three seconds of the next song after the mix, not all of it (`SegueRender.render`,
  `rest`): `PlannedTransition.engineOnly` keeps them from AVPlayer.
- **What stays with Apple's.** Dolby, the "Risparmio" quality and anything streamed in AAC, and the system's own spatial
  audio on stereo songs. With the crossfade or AutoMix on, the song that follows one of these stays
  there too, until a song is chosen by hand. If the engine can't go on, AVPlayer takes the song from the same
  point; the reason is in Diagnostica.
- **Streaming is in Opus** even at "Alta": the app decodes it itself as it comes in.
- **Checks.** `Tools/EngineCheck` (runs on Linux too; `SANITIZE=thread` for races), `Tools/EngineFilesCheck` and the
  engine's part of `Tools/OpusStreamCheck` (macOS). `Tools/EngineScene` plays it in the Mac app and records it
  (`ONLY=around` for the spatial audio alone). A gap of 15 to 20 ms in a recording, with the song going on from the very
  next sample, is CI's machine skipping a beat: the engine takes 0.2 ms of the 10 it has. Record it again to be sure.
- **A song silent after its first half minute, not paused** (the owner, on the Mac, 2026-12-23; fixed in 1.52.0, on
  both engines). Now and then YouTube gives a link that serves only the first
  part of a song and answers 403 to the rest: seen once in some forty tries, on "Despacito", with the app's own request.
  At the Opus qualities the first range (512 KB) is 32 s of music. The stream gave up, but AVPlayer reports no error for a
  song it has started: it waited for ever, and `watchStall` left Opus streams out. Now `StreamAddress` asks for another
  address **once, in the same way as the first** (never another client: SECURITY.md) and the song goes on from the same
  byte, unheard. Refused again, the item ends where what is decoded does and AAC goes on from there (`follow(opus:)`,
  `playAAC`); when nothing comes at all, after 8 s (`watchStall`, `watchEngineStall`). AAC from the start ("Alta") has its
  copy made by another link too (`prepareCopy`), and a song nothing serves says so: `ChunkedDownload` tells a refusal from a
  lost network, which is waited for. **Every song, on some devices** (a friend of the owner's, 1.53.5, 2026-12-26: "dopo qualche
  secondo la canzone smette di andare avanti"). Measured: YouTube cuts every song for some visitor codes (1 of 9 new ones), and the
  app keeps its own (`youtube.visitorData`) for good: the likeliest cause, not seen on that device. 1.53.4 and 1.53.5 behave the same, so no version brought it.
  **The cut is in bytes, about 1 MB** (ours: 600 KB in is served, half of the file isn't; others with the same client, since the end
  of November 2026: up to 758 KB served, from 1 MiB on refused, https://github.com/ygelfand/LANovo/issues/29, who suspect YouTube
  asks that client for a proof-of-origin token, which `SECURITY.md` forbids). So how much is heard depends on the quality: about
  52 s of Opus 160, 65 s of AAC 128, 120 s of Opus 70, 171 s of AAC 48; and at the Opus qualities only the first 512 KB, about half
  a minute, as the next range goes over the limit. The player gives up after AAC 128 and never tries the 48 kbps: not built.
  **It isn't what the friend of the owner's had with Opus**: at "Alta" the songs reached their end (the owner, 2026-12-26). The likeliest
  cause is Opus on a slow line: after the first range (128 KB, 7 s, for a song made ready; else 512 KB, 26 s) `OpusStream` asked for four
  1 MB ranges at once, each heard only once whole, so below about 5 Mbit/s (1.3) the music ran out before any was in; after 8 s of
  silence AAC took over. Reproduced on a Mac against a slow local server (600 KB/s for a song that takes 359: 5 to 6.6 s of silence
  before the fix, none after), not seen on that phone: "Ultimo ripiego su AAC" in Diagnostica would
  tell (empty brackets: a slow line; 403: cut). Fixed in 1.53.7 (`StreamLead`, one range at a time, played as it comes).
  Android reads one range at a time as it comes and never had it; Windows starts late on such a line (four pieces of 512 KB together
  before the first sound) but then goes on: read in the code, not measured.
  **The searches' 403 while importing is another matter**: they don't carry that code, and another app's user had every search
  refused while songs played (https://github.com/ItzSkyeYT/InterTune/issues/531). In common they have the network and, on iPhone and
  Mac only, the cookies of `URLSession.shared` (not checked whether YouTube sets any there).
  Asking for a new code after a refusal is the rotation `SECURITY.md` forbids: how long a code is kept is for the owner to decide,
  and **don't probe YouTube to study it**: it answered with bot checks. Since 1.53.6 the app says so in a few seconds rather than wait
  in silence for half a minute per song, goes on to the next, and stops at the third in a row (`CutSongs`, `cutSong`,
  `giveUpCut`); Diagnostica shows "Ultimo brano interrotto da YouTube". A retry keeps the song's place
  (`takenOver`). Checks: `Tools/OpusStreamCheck` (the stream, against a server that cuts it) and `Tools/CutScene` (the Mac
  app on both engines; run by `build.yml` too). Which of these the owner's Mac met isn't known: Impostazioni › Diagnostica says when AAC took over.
- **A private repository**, `seaglass-beta` (the owner agreed to it), built the engine before it was published. It must stay
  private, its macOS minutes are few, and since 1.52.0 nothing needs it.
- **Never tried on a device yet**: calls, headphones pulled out, AirPlay, Bluetooth, a USB converter, the battery, and the
  spatial audio on real AirPods (the Mac's scene records what the system is given, not what it makes of it).
