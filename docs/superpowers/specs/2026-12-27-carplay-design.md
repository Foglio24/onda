# CarPlay (2026-12-27)

The owner asked for it on 2026-12-24 ("ora possiamo fare l'app per carplay?"); it needed Apple's entitlement
(`com.apple.developer.carplay-audio`), which Apple granted to their account on 2026-12-27.

**Since 2026-12-28 (1.53.9, 1.55.4) its pages are laid out as in the owner's pictures of Spotify in their car**: see
"The pages since 2026-12-28" below; what follows says how it began.

## What it is

Seaglass's icon on the car's screen, with what the request to Apple said and nothing else: Home, Playlist, Preferiti,
lists to choose from, and the system's Now Playing. No lyrics, no search, no typing.

- **Home**: "Avvio rapido" (Preferiti at random, the last playlist, a radio: the quick-play widget's three, by the same
  code), the day's mixes side by side, Scelti per te, Ascoltati di recente (each starts its radio, as on the iPhone).
- **Playlist**: the library's, the last opened first; each opens its songs.
- **Preferiti**: the liked songs.
- Each list starts with "Riproduzione casuale". A song touched plays the list from there.
- **Now Playing**: the system's, with the heart and "Coda" (the songs that come next; a touch goes to one).

## Decisions

- **Only in the versions Apple signs for the owner's account** (TestFlight: 1.55.x, and 1.53.x for the internal testers).
  The entitlement is the account's: an IPA signed by AltStore with someone's Apple ID doesn't get it, and there the
  scene is never made. The code is compiled everywhere but on the Mac, so one build checks it and its texts;
  `Tools/TestFlight/carplay.py` adds the scene to the Info.plist and `Entitlements/SeaglassTestFlight.entitlements` the
  entitlement, for TestFlight only.
- **An iPad keeps one window.** CarPlay asks for `UIApplicationSupportsMultipleScenes`, which on an iPad would open
  Seaglass twice: `UIApplicationSceneManifest~ipad` keeps it off there.
- **Shuffle and repeat on Now Playing are the system's buttons** (since 2026-12-28; there were none before). Apple asks not to
  imitate them with others. They take their state from the player's modes: `changeRepeatMode` and `changeShuffleMode` with
  iOS 27's NowPlaying framework (`SystemNowPlaying`), MPRemoteCommandCenter before it, and only in the car
  (`PlayerController.isInCar`): elsewhere the lock screen stays as it was. **Not proven** that CarPlay reads them from the new
  framework: Apple's pages only speak of MPRemoteCommandCenter.
- **Rows are cut, queues aren't.** A car shows a dozen rows while it moves (`CPListTemplate.maximumItemCount`, read each
  time): the song touched plays with its whole list behind it.
- **No window is taken for granted.** The system may start the app for the car alone, with the iPhone locked: what the
  app's window does on opening hasn't happened (`CarScreen.init` does what playing needs, as `WidgetPlayback`).

## The pages since 2026-12-28

The owner sent five pictures of Spotify on their car's screen and asked for the same: Home, Recenti, Cerca, Libreria, Now Playing.

- **Home**: a grid of small cards (Preferiti, the playlists opened last, a radio), then rows of large pictures with a title that
  opens the whole list: the mixes, Scelti per te, Artisti, Album, Podcast. (`CPListImageRowItem`, condensed and row elements.)
- **Recenti**: playlists opened and songs played, the latest first, once each.
- **Cerca**: the Search page's genres and moods, each with songs to play. Nothing to type. **Without "Chiedi a Siri"**: that row
  (`CPAssistantCellConfiguration`) needs an `INPlayMediaIntent` of Seaglass's, or the app is closed by the system.
- **Libreria**: Preferiti, Playlist, Artisti, Album, Podcast, each to its own list.
- **Now Playing**: the heart, shuffle, repeat, the song's radio, "Coda", and the album from the artist's line.
- `Car/CarScreen.swift` has the tabs, what is playing and the player; `Car/CarPages.swift` what each page lists; `Car/CarPictures.swift`
  the covers, asked for at the size each kind of row draws; `Services/CarMenu.swift` the choices, checked in `Tools/CarPlayCheck`.
- At most five pages deep, the root included (CarPlay closes an app that goes further): a page opened past that replaces the last.

## Checks

`Tools/CarPlayCheck` (rows, sharing out, the queue that changed meanwhile), `Tools/TestFlight/test_carplay.py`
(Info.plist), `prepare.sh` and `upload.sh` (the scene and the entitlement in the app, before anything is sent). What a real
car shows can only be tried in one.
