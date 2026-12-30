# What to write for Apple

The owner fills these in on Apple's sites; keep them true when the app changes. Nothing here may hide or
play down what Seaglass is: Apple's rules forbid it (2.3.1), and an app that did would be removed later.
Contact details (name, phone, email) go only on Apple's site, never in this file.

## Public TestFlight link

App Store Connect → Apps → Seaglass → TestFlight.

**Test Information → Beta App Description**

> Seaglass is an unofficial player for YouTube Music, made by an independent developer. It mixes one song into the
> next like a DJ, shows lyrics in time with the music, has a karaoke mode, an equalizer and three looks. This is a
> test version: tell us what breaks and what you would like. Seaglass is not affiliated with Google or YouTube.

**What to Test**

> Playing music from Home and Search, the transitions between songs (AutoMix), lyrics and karaoke, the "Quick play"
> widget, and the new CarPlay app: Home, Recents, Browse, Library and Now Playing on the car's screen.

**Test Information → Beta App Review Information → Review Notes** (Sign-in required: no)

> Seaglass is an unofficial client for YouTube Music. Songs, search and pages come from YouTube Music, contacted
> directly from the device. It is not affiliated with, or endorsed by, Google or YouTube.
>
> - No account is needed: open the app, search for a song or tap one on Home, and it plays. The optional Seaglass
>   account only keeps favorites, playlists and history in sync, and can be deleted from Settings > Account.
> - This version streams only. It has no download or offline listening feature. It does keep caches so as not to fetch the
>   same data twice (artwork, recently played audio, and the voice and music that karaoke separates on the device):
>   Settings > Storage shows and clears them.
> - There is nothing to buy: every feature is available to every tester.
> - With CarPlay, the car's screen has lists to choose music from and the system's Now Playing page: no video, no lyrics
>   and no text entry.
> - The microphone is used only when the tester starts song recognition, the location only for concerts nearby.
> - A complete version, distributed outside Apple's channels, is on the project's GitHub page; it has downloads and an
>   optional paid membership, which are not part of this build.

**Then**, in the same tab: "+" beside External Testing, a group name, Create; Add Builds, the version and the build,
What to Test. Leave "Automatically notify testers" off: the approved build then reaches nobody until "Notify Testers" is
clicked. Submit Review. One build of each version can be in review at a time; a corrected build of the same version may
need no full review. Once approved: the group's Testers → Create Public Link → Open to Anyone (10,000 testers at most; a
lower limit can be set, and the link can be turned off).

## CarPlay

**Granted on 2026-12-27**, and turned on by the owner for `com.onda.player` (Identifiers → Capabilities → CarPlay Audio App). What was
asked, which is what the app must stay (<https://developer.apple.com/carplay/> → Request the CarPlay entitlement, Audio):

> Seaglass is an audio player for iPhone and iPad (bundle ID com.onda.player). It is an unofficial client for YouTube
> Music: the music is streamed from YouTube Music, and Seaglass is not affiliated with Google or YouTube. In the car we
> would use only the CarPlay audio templates: a tab bar with Home, Playlists and Favorites, lists to choose what to
> play, and the Now Playing screen. No video, no lyrics and no text entry while driving. The app is in TestFlight.

Since 1.55.4 the tabs are Home, Recents, Browse and Library: still lists and grids of pictures to choose what to play from, with
the same templates, no video, no lyrics and nothing to type.

Since 1.55.5 the Home tab has the system's "Ask Siri" row (`CPAssistantCellConfiguration`, `INPlayMediaIntent`), and Siri can be
asked to play music, a playlist, the favorites or the radio, and to identify a song (App Shortcuts). Siri must be on for the App ID.
