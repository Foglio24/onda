# Changelog

## TestFlight-only builds

Versions marked **TestFlight only** are listed here for reference. Install those builds through Apple's TestFlight app. For the standard iPhone and iPad download, see [GitHub Releases](https://github.com/Foglio24/onda/releases/latest). GitHub Actions lists new TestFlight uploads by their exact build number in the [workflow summaries](https://github.com/Foglio24/onda/actions/workflows/testflight.yml).

## 1.53.15 (2027-01-02)

### Changed
- The GitHub and AltStore Classic edition resumes the 1.53 series with offline downloads and Premium.
- iPhone and iPad require a free Seaglass account. Existing sessions and local libraries carry over.
- Settings groups listening, appearance, services and app management. Longer explanations open on demand in all three styles.
- If you installed 1.56.0 or 1.56.1 from GitHub or AltStore Classic, update checks may treat 1.53.15 as older. Use the same signing method and install over the existing app if your tool supports it. Keep the existing installation if your tool would require removing it.

## 1.56.1 (2027-01-02)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

### Changed
- iPhone and iPad require a free Seaglass account. Existing sessions and local libraries carry over.
- Settings group listening, appearance, services and app management. Longer explanations open on demand in all three styles.

## 1.56.0 (2027-01-01)

### Changed
- **Account** uses the requested name consistently across languages, with adapted scripts.

## 1.55.9 (2026-12-31)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight’s version with the Material You appearance in 1.53.14.

## 1.53.14 (2026-12-31)

### Changed
- **Material You** follows Metrolist's layout, with floating Home and Library navigation, a separate Search button, compact library tiles, and controls and lyrics arranged around the cover's colors.
- **Listen Together and recognition** use tonal surfaces, with separate host and join forms and a centered listening button. The room explains how the host's AutoMix and crossfade settings apply.

## 1.55.8 (2026-12-31)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with the appearance in 1.53.13.

## 1.53.13 (2026-12-31)

### Changed
- **Material You** is the third appearance, with light and dark tonal surfaces across the player, lyrics, library, playlists and Settings. If you had Onda selected, Material You opens next time.
- **Saved playlists** open Home in every appearance. Up to six appear as compact tiles with covers in two columns, with the most recently opened playlists first. The first cards in CarPlay Home also show saved playlists.

## 1.55.7 (2026-12-31)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with the fixes in 1.53.12.

## 1.53.12 (2026-12-31)

### Fixed
- **Playlist covers** refresh in CarPlay as they load, including during background playback. Playlist pages on iPhone can use the covers of their songs when the playlist cover is unavailable.

### Changed
- **Room hosts** keep their AutoMix or crossfade settings while others are connected. The host hears the transition on their device. Guests follow the track and position chosen by the host.

## 1.55.6 (2026-12-30)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.11, but for the downloads.

## 1.53.11 (2026-12-30)

### Fixed
- **Deleting a playlist from Recents** now asks for confirmation by name and removes the selected playlist even when its position in the library has changed.

### Added
- **New songs download by themselves.** A song added to a playlist that is all on your device (by you, from another device, or by Spotify's sync) downloads on its own, on a connection that isn't metered and while there is room. The playlist's menu, or Preferiti's, has the switch, "Scarica i nuovi brani"; a song you delete isn't downloaded again.
- **Listening statistics.** From the recap of your month: how much you listened each day, at what times, and on which days of the week. Touch a day to see its songs. All worked out on your device.
- **The songs you recognized, in a list**, under the button of "Riconosci un brano": open one again, take it out, or clear them all. The list stays on your device.
- **Write or correct a song's lyrics**, from "Fonte del testo". Change the words and the timing stays; or paste lyrics with their own timing (.lrc). Your version stays on this device, and you can go back to another at any time.
- **Search in the settings.** Type "bassi" or "AutoMix", and go straight to that setting.
- **A room at every launch, if you like.** Impostazioni › Riproduzione › "Apri una stanza all'avvio" (off until you turn it on) opens a room of Ascolta insieme each time you open Seaglass, ready for the link to be sent (iPhone and iPad). While a room is open the songs follow one another without AutoMix or a crossfade, as in any room. While you are alone in it, music stopped by a phone call or by headphones pulled out starts again from where it was.

## 1.55.5 (2026-12-30)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.10.

## 1.53.10 (2026-12-30)

### Added
- **Siri plays Seaglass.** "Riproduci musica su Seaglass" asks what you want to hear; you can also ask for one of your playlists by name, your Preferiti or your radio, or have it recognize a song. The same commands are in the Shortcuts app and in Spotlight, with nothing to set up.
- **"Chiedi a Siri" in the car** (CarPlay, on TestFlight only: see 1.53.8): a row at the top asks Siri for a song, an artist or a playlist by voice.
- **A pasted link finds its song.** Paste a link to one song from Spotify, Apple Music or YouTube in Cerca, and Seaglass finds it.
- **Your music in a file.** One playlist, or the whole library, can be exported to a file and imported again, with the very same songs, on any of Seaglass's apps.

### Changed
- Playlists imported from Spotify stay in sync on Android (0.19.0) and Windows (1.20.0) too, and follow your account there as well.

## 1.55.4 (2026-12-28)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.9.

## 1.53.9 (2026-12-28)

### Added
- **The playlists that follow Spotify keep following it when Seaglass is installed again.** Which Spotify playlist each one follows is now kept in your Seaglass account, with the songs it had at the last sync: sign in, and they go on from there, on your other iPhones, iPads and Macs too. The ones imported with a link go on by themselves; the ones from your Spotify account, and Preferiti, ask you to sign in to Spotify again once, because Seaglass never keeps that sign-in in the account. "Scollega da Spotify" on one device unlinks the playlist on all of them. (Not on Android and Windows yet, where imported playlists aren't kept in sync.)

### Changed
- **New pages on the car's screen** (CarPlay, on TestFlight only: see 1.53.8). Home opens with a grid of covers, Preferiti, your playlists and a radio, then the mixes, Scelti per te, your artists, albums and podcasts in rows of large pictures. Recenti has what you opened and played last, Cerca the genres and moods to choose from, Libreria your playlists, artists, albums and podcasts. While a song plays there are the heart, random order, repeat and the song's radio, and its album opens from there.

### Fixed
- **Installed again, Seaglass syncs with your account at once.** The iPhone remembered the sign-in and Seaglass showed the account, but nothing was synced until you signed out and in again.
- **The cover is back on the iPhone's own player, for every song.** With iOS 27 the lock screen, Control Center, the Dynamic Island and the car's screen showed the first song's cover and then none, or not always: Seaglass told the iPhone the song first and its cover a moment later, when the iPhone had already stopped looking. Now the cover goes with the song, and one that doesn't arrive is asked for again.
- **Wide covers fill their square on the car's screen**, instead of leaving bands above and below.

## 1.55.3 (2026-12-27)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.8.

## 1.53.8 (2026-12-27)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

On TestFlight only: CarPlay works in the versions signed with Seaglass's own Apple account, not in those installed with AltStore or another Apple ID, for which nothing changes from 1.53.7.

### Added
- **Seaglass on the car's screen, with CarPlay.** Home has the quick starts (Preferiti in random order, the last playlist, a radio), the day's mixes, Scelti per te and the songs you listened to last; Playlist and Preferiti have your music, and every list can be played in random order. While a song plays you can like it with the heart, and "Coda" shows the songs that come next: touch one to go to it. No lyrics and nothing to type while you drive.

## 1.55.2 (2026-12-26)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.7.

## 1.55.1 (2026-12-26)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.6.

## 1.55.0 (2026-12-26)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

TestFlight's version (see 1.54.0) with everything new in 1.53.5.

- **Mac:** with Seaglass dark and the Mac light, the title and the buttons at the top of a sheet can be read: they stayed
  as on a light one.

## 1.54.0 (2026-12-24)

**TestFlight only.** Install this build exclusively through Apple's TestFlight app. Do not sideload it from GitHub or install it through AltStore.

### Added
- **"Avvio rapido", a widget that starts the music with one tap**: Preferiti (in random order), Ultima playlist (the one you opened last) and Radio (from one of the last songs you listened to). It works with Seaglass closed, on the iPhone's and iPad's Home Screen. On an iPhone, iOS 26 shows it in the car too, among CarPlay's widgets, in cars with a touchscreen: add it in the iPhone's Impostazioni › Generali › CarPlay › your car.
- **"Elimina account" in the app** (Impostazioni › Account): it opens the account's page where the deletion is confirmed.
- **"Collega a Spotify"**, in the menu of a playlist that isn't linked and of Preferiti: choose the Spotify playlist it should follow, and it is kept in sync from then on. The songs already in it stay.

### Fixed
- **Playlists brought over by the account can be kept in sync with Spotify.** The link to Spotify stays on the device that imported the playlist, so on another device, or in TestFlight's app beside AltStore's, "Sincronizzata con Spotify" was missing and there was no way to turn it on. Now importing the playlist again links the one already there, told by its songs, instead of making a second copy.

### Changed
- **A version for TestFlight's public link**, made for Apple's review: it streams only, without saving music for offline listening, and has nothing to buy, with every feature open to everyone. The version on GitHub and AltStore stays complete, downloads and Premium included.

## 1.53.7 (2026-12-26)

### Added
- **Spotify playlists imported with a link stay in sync.** Paste the link of a public playlist and that's all: songs added or removed on Spotify change here too, with no Spotify account. It happens when Seaglass is open: at most once an hour for playlists of fewer than 100 songs, every six hours for longer ones, or with "Sincronizza ora". What you do here stays: a song you add isn't removed, and one you remove doesn't come back.
- **Playlists of more than 100 songs come in whole from a link.** Spotify's page shows the first 100; Seaglass reads the others from its web player.
- A playlist you had already imported from a link is linked when you paste the link again, without a second copy. The ones from your account keep syncing without signing in, if they are public.

### Fixed
- **On a slow connection, songs in Opus no longer stop after a few seconds.** The song played what had come first, half a minute or only seven seconds of it, then stayed silent without being paused, while in "Alta" (AAC) it went on. Seaglass asked for the rest in several large pieces at once, and none could be heard until it was whole. On a slow connection it now asks for one at a time and plays it as it comes, and picks up where it left off if the connection drops. On a fast one nothing changes.
- **"YouTube Music non accetta altre richieste per ora (403)" while importing.** YouTube Music answers so many searches and then refuses them all for a while. Seaglass now asks for fewer at a time, doesn't look up again the songs you already have, waits longer if it is refused again, and **looks up the missing songs by itself** when the wait is over, while it is open: it says from what time. The page to choose an alternative does the same.
- "1 playlist importate" is now said properly.
- A Spotify playlist that can't be read any more, because it became private or was deleted, says so and stays as it is.
- Importing a playlist from your Spotify account no longer links it to an earlier import that only has the same name.
- An artist with a comma in the name is no longer taken for two when importing from a Spotify link.
- "Accedi a Spotify" opens Spotify's page for email and password at once. The one before started by sending a code to your email, which failed on Android.

## 1.53.6 (2026-12-26)

### Added
- **"Ascolta insieme" has a page for the room**: who is in it, the song playing and what comes next, with who added each song. The queue is the same for everyone, on iPhone, iPad, Mac, Android and Windows. "Aggiungi brani" searches without leaving the room; the songs can be moved and removed, and the player's queue shows the room's.
- **"Dove vuoi ascoltare?"** Joining a room, choose whether the music plays on your device too or only on the other person's: next to each other, you don't hear it twice. Yours then stays silent, and you still see the queue and choose the songs.
- **Rooms nearby.** With "Dispositivi vicini" on, Seaglass finds the rooms open next to you over Bluetooth and asks whether to join. It is off until you turn it on, and it has to be on on both devices. Only the room's code goes on the air. An iPhone or iPad with a room open can be found only while Seaglass is on its screen; everyone's Seaglass has to be open.
- **"Invita"** gathers the ways into the room: the link, the devices nearby and a **QR code** to point a phone's camera at.

### Fixed
- **A song that YouTube cuts off no longer leaves you in silence.** To some devices YouTube sends only the first half a minute or so of a song and refuses the rest. The player kept waiting, silent for almost half a minute with the button on "playing", and the same again with the next song. Now it says so within a few seconds and goes on. If it happens to three songs in a row it stops there and says that it is every song, and Impostazioni › Diagnostica shows the last one. Seaglass can't get those songs whole: that is up to YouTube.
- **"Ascolta insieme" with Motore Seaglass: in step again right after a pause.** Your device could stay almost a tenth of a second behind the others for up to 20 seconds. Now it is put right within a couple of seconds.
- **Mac with macOS 27: opening a playlist could freeze the app** in the Seaglass look. The head of the page, the same for albums, artists and podcasts, never finished being laid out. Classico and Onda weren't affected.
- **Mac:** with Seaglass dark and the Mac light, the title and the buttons at the top of a sheet can be read: they stayed as on a light one.

### Changed
- Built with Apple's iOS 27 tools. On iOS 27 the lock screen and Control Center use the system's new player, where the position can be moved and episodes go back 15 seconds and on 30, as before.

## 1.53.5 (2026-12-26)

### Added
- **"Ascolta insieme"**: open a room and send its link, or its six-letter code, and everyone in it hears the same song at the same moment, each on their own device: iPhone, iPad, Mac, Android and Windows together. No account is needed. It is in Impostazioni › Ascolta insieme and in the player's ··· menu; in a room, the top of the player says who you are listening with.
  - Everyone can pause, skip, choose songs and change the queue, from the lock screen, the headphones and the widgets too. Whoever opened the room can keep that for themselves.
  - Whoever runs the room can leave: it passes on to someone else and the music goes on.
  - A phone call, headphones pulled out, the sleep timer and "Pausa quando il volume è a zero" stop only your device. After the call you are back where the others are; otherwise "Riprendi con gli altri" takes you there.
  - A room's link opens Seaglass, which asks before joining.
  - In a room songs change without AutoMix or crossfades, without repeat and at normal speed, so the devices stay together, within a few hundredths of a second. Files on your device play only for you.
  - The room gets only the name you type and the queue, and deletes them when it closes. The music never goes through it.
- **"Il tuo anno"**: the year in one picture to share, with the minutes, the artists, the songs and the month with the most music. It is beside the month in the recap. From now on Seaglass keeps every listen: it used to forget those before the last 3000.
- **Lyrics**: in **Latin letters** under each line, for Russian and the other Cyrillic languages, Greek, Korean, Chinese and Japanese (Impostazioni › Testi); **"Tempo del testo"**, to move a song's lyrics earlier or later, half a second at a time, remembered for the song; **"Condividi una strofa"**, up to five lines as an image with the cover.
- **"Non consigliarmi più …"** in a song's menu: that artist no longer shows up in radios, mixes and suggestions. Albums, playlists and searches you open yourself still play it. Impostazioni › Riproduzione › Artisti nascosti brings it back.
- **ListenBrainz**, the free and open alternative to Last.fm: paste the token of your page there. Both can be on. Listens made offline wait and go later.

### Changed
- **The sleep timer brings the music down little by little** in its last twenty seconds instead of stopping it at once, and the volume is back where it was the next time. "Fine del brano" is as before.

## 1.53.4 (2026-12-25)

### Changed
- **On a Mac, Seaglass opens like any other app.** It is signed with an Apple developer certificate and checked by Apple for malware (notarized), so macOS no longer refuses it the first time and there is no "Open Anyway" to look for in Privacy & Security. Your library, downloads and settings stay where they are. After this update macOS may ask once for the Mac's password, to let the signed app read the account's sign-in from the keychain, and once more for the microphone, the position or the Photos if you use them.
- Nothing changes on iPhone and iPad.

## 1.53.3 (2026-12-25)

### Fixed
- **With "Dissolvenza incrociata" chosen, songs crossfade: AutoMix no longer plays in its place.** Modalità serata, once on, stays on until it is turned off, and it always mixes with AutoMix, whatever the transition; the settings went on showing "Dissolvenza incrociata" and choosing it again did nothing. Now, with Modalità serata on, Impostazioni › Riproduzione › Transizioni says so, and choosing another transition turns it off. If a playlist's own Mix is what is playing, the same page says that too.
- **The crossfade lasts the seconds you chose.** The next song was loaded only when its crossfade had to begin, so the two songs were heard together for less than that, down to a moment on a slow connection. Now it is readied in the last minute of the song playing. With Motore Seaglass, seconds raised while a song plays count from that song on.
- In a playlist with its Mix on, the songs it can't mix crossfade for the seconds chosen in the settings, no longer always 5.
- Turning AutoMix off and on again from the player or the queue no longer forgets that a crossfade was chosen.
- A transition changed on another device and brought over by the account's sync counts at once, not at the next opening.

## 1.53.2 (2026-12-24)

### Fixed
- **Songs that YouTube Music has only as the artist's own video are found when a playlist is imported**, such as "Hotline Bling", when the playlist says how long the song is. Users' uploads, covers, concerts and versions of another length are still left for you to choose, and the alternatives to choose from now include videos too.
- "Cerca di nuovo i brani mancanti" is also there when the only songs left are the ones not found, and no longer adds a song that was taken off the Spotify playlist meanwhile.
- With the iPhone in Chinese or Japanese, an import also recognizes the songs with a guest, whose title YouTube Music writes with wide brackets.
- After an import, a sync and a new search of the missing songs had overlapped, Seaglass could go on saying that it was searching, and refuse every other import until it was opened again.
- Songs found from the import's summary while a sync was running stay tied to the Spotify playlist, and a playlist unlinked during a sync stays unlinked.

## 1.53.1 (2026-12-24)

### Fixed
- **Importing a long playlist from Spotify no longer leaves out half of it.** After a hundred or more searches in a row YouTube Music refuses them for some minutes, and Seaglass kept asking: every song left ended in "Da controllare", even the best-known ones, and playlists imported just after came out empty. Now the first hundred searches go out at once and the others one per second, and at the first refusal Seaglass stops and leaves YouTube Music alone for five minutes.
- **The songs left out come back all together.** "Cerca di nuovo i brani mancanti", in the import's summary, looks them all up and puts each where it was in the original playlist. It works on playlists imported before this version too. A playlist kept in sync with Spotify does it by itself at the next sync.
- **The Spotify sync no longer forgets a song** whose search got no answer: it looks it up again the next time. It used to take it for one already known, and never tried again.
- When YouTube Music refuses a request, Seaglass says so and to try again in a few minutes, instead of only giving the error's number.

### Changed
- While songs are being imported the screen stays on, so that the iPhone doesn't lock itself halfway.

## 1.53.0 (2026-12-23)

### Added
- **A welcome screen for the Seaglass account.** Opened without an account, Seaglass shows what one gives (the library kept safe, the same on every device, Premium free for 7 days) with "Crea account", "Accedi" and "Più tardi". The account stays optional: music, downloads and the library work without one, and after "Più tardi" the screen comes back a week later, never at every opening. It isn't shown offline or over the player.
- "Crea account" opens the sign-up directly, and the screen links the privacy notice. The library already on the device is merged with the account's, as before: nothing is lost.

### Changed
- With an account, Seaglass tells the account service whether it runs on an iPhone, an iPad or a Mac, its version and the look in use, as Android and Windows do. Without an account nothing is recorded.

## 1.52.0 (2026-12-23)

### Added
- **Motore Seaglass (beta): Seaglass's own audio engine**, beside Apple's. Choose it in Impostazioni › Audio › Motore audio; Apple's stays on until you do. If it can't go on with a song, Apple's takes it from the same point.
  - **Songs and AutoMix's mixes meet on the exact sample**, and FLAC files are read as they are. Streaming is in Opus, at "Alta" too.
  - **AutoMix with the tempo changed and with the karaoke on.** Apple's engine crossfades only at the normal tempo.
  - **New in the Tempo panel** (Premium, as the tempo is): the key, from -6 to +6 semitones; reverb and echo, with the presets "Slowed + reverb" and "Nightcore"; loops of 1, 2, 4 or 8 bars on the beat.
  - **Podcasts and songs over 20 minutes** start at once and jump at once to any point.
  - **Audio spaziale Seaglass as you listen**, with no file to prepare first, together with AutoMix, the tempo and the karaoke. In another key songs play in stereo.
  - Dolby, the "Risparmio" quality and the system's own spatial audio stay with Apple's engine.

### Fixed
- **A song no longer goes silent after its first half minute** with the player still going, as happened on the Mac. Now and then YouTube serves only the first part of a song: Seaglass now asks for the rest once more and the music goes on, or carries on in AAC from the same point. If YouTube refuses all of it, Seaglass says so and moves on to the next song.
- A song that has to be loaded again goes on from where it was, not from its start.
- Choosing another song no longer shows the last one's time for a moment.

## 1.51.0 (2026-12-23)

### Added
- **Lyrics word by word.** When LRCLIB has a song's lyrics timed word by word, the words of the line being sung light up one after the other, in the three looks.
- **Choose where a song's lyrics come from.** "Fonte del testo", in the player's ··· menu and at the end of the lyrics, lists every version found, with its length and how closely it follows the voice; "Prova un'altra fonte" goes on to the next one. The choice shows at once and is remembered for that song.
- **Lyrics from YouTube Music too**, when LRCLIB has none. Impostazioni › Testi › Fonte dei testi chooses between the two, or lets Seaglass pick the best.
- **Lyrics kept with the downloads**: a downloaded song's lyrics stay on the device and open without a connection (Impostazioni › Testi › Scarica anche i testi, on from the start). They go when the download goes.
- **Pause when the volume is at zero** (Impostazioni › Riproduzione, off from the start). It resumes when you raise the volume with Seaglass open; with the iPhone locked, iOS keeps it paused. On a Mac it follows Seaglass's own volume.
- **New releases** (Impostazioni › Riproduzione, off from the start): a notification when an album or single comes out by the artists you listen to most. Seaglass reads their pages once a day, when you open it or when iOS wakes it.
- **Save the songs you listen to** (Impostazioni › Spazio, off from the start): a song listened to at least halfway is downloaded, on Wi-Fi and while there is room. Only you delete them.

### Changed
- Between two versions of a song's lyrics, the ones written for a recording of the same length win, even when another edit's follow the voice more closely.

## 1.50.0 (2026-12-23)

### Added
- **Try Premium free for 7 days.** With a Seaglass account, once: every Premium feature, AutoMix included, with no card and no renewal. It starts with a tap from any Premium feature or from Impostazioni › Account, works on all your devices, and ends by itself. The account shows until when it runs.
- **Recommend Seaglass** (Impostazioni › Informazioni): a message with the website's address, to send to a friend.

### Changed
- **A shared playlist lists its songs** (the first 30) and says where Seaglass is. It used to be only a name and a number.
- The monthly recap's image shows Seaglass's website beside the name.
- The AutoMix demo says more clearly that it uses only the songs the app makes.

## 1.49.1 (2026-12-22)

### Fixed
- **Pause and play answer wherever you touch them.** In Seaglass's player only the symbol in the middle of the glass disc took the tap: touched nearer its edge, the glass lit up as if pressed and the music went on. Now the whole disc is the button, and so is the whole space of every other button in the player and in the mini players, where a near miss could open the player instead.
- **Nothing lights up behind the player's sheets.** Dragging the tempo's fader made the play button behind it light up, as if it was being touched too.
- **The keyboard follows the app's light or dark mode** in Classico's search too, where it was always light. With it open, the songs no longer show through behind the names of the tabs.
- **The day's mix has no grey card any more** when its first song has no cover: it takes the next song's, or the theme's colour.

### Changed
- **The shuffle button shows when it's on** in playlists, albums and the other lists of songs, in the three looks: the theme's colour in Seaglass, green with a dot in Classico, the wave's colours in Onda. It's lit on the page whose songs are playing, and there it now turns shuffle on and off without stopping the song (it used to start over from another one). On any other page it starts the songs in shuffle, as before.
- **Lyrics' translation appears all at once**, on the whole song, instead of line by line from the top. If you use it, it's also made ready while the lyrics are open, so turning it on halfway through a song usually shows it straight away. On a long song that takes more than a few seconds, it starts from the line being sung.
- **Seaglass, with the lyrics open**: the translation's button takes the heart's place at the top right. The heart is in the ··· menu there, and where it was everywhere else.

## 1.49.0 (2026-12-22)

### Changed
- **Seaglass, refreshed** (iPhone, iPad and Mac, dark and light): more covers, fewer boxes, and the glass only where it's touched.
  - **The colours follow the music.** The pages take the blurred colours of the cover that is playing (the theme's colour with nothing playing, or with "Colori dinamici" off).
  - **Home** opens with the greeting, large, and the day's mix across the page; the moods are a row of capsules, and the song to resume, the favourites and the playlists are rows of covers.
  - **Playlists, albums, artists and podcasts**: the cover fills the top of the page and melts into its own colour (beside the name on an iPad and a Mac). One solid button plays, and pauses a playlist that is already playing; shuffle and the Mix are round glass buttons beside it, download and the menu are at the top.
  - **Library**: four glass tiles (Preferiti, Download, Cronologia, File locali), then your playlists, albums, artists, podcasts and smart collections as covers, one kind at a time. A button at the top switches to a list; touch and hold a cover to delete a playlist, or take away an album or an artist. New playlists and imports are under the plus.
  - **Player**: a bigger, rounder cover, and shuffle, repeat, lyrics, tempo, AirPlay and queue together in one capsule of glass. The format, the spatial audio and the timer are written between the times. "Aggiungi a playlist" is in the ··· menu.
- **Classico, refreshed** (iPhone, iPad and Mac, dark and light):
  - **Home** has a shade of green at the top, tidier shortcuts (the playlist that is playing shows it) and the day's mix on a card of its cover's colour, with a button that saves it as a playlist.
  - **Playlists, albums and artists** take the colour of their cover at the top of the page. Download, the Mix and the menu are in one row under the name; share and reorder are in the menu.
  - **Your library** opens as a grid of covers, with a line under each name; the button on the right brings the list back.
  - **Player**: the cover's colour goes all the way down, and the lyrics' card rises from the bottom.
- **The volume bar in the player is off** unless you ask for it: Impostazioni › Audio › "Volume nel player". If you had chosen yourself, your choice stays.

Onda looks as it did.

### Elsewhere
- Android and Windows keep the previous Seaglass and Classico looks for now.

## 1.48.0 (2026-12-21)

### Added
- **Livello del volume** (Impostazioni › Audio, under "Volume uniforme"; iPhone, iPad and Mac), as on Spotify: "Volume forte" lets songs play up to -11 LUFS, "Volume normale" brings them to YouTube's -14 LUFS (as before) and "Volume basso" to -19 LUFS, for quiet rooms. Louder songs come down to the level and quieter ones stay as they are, so nothing is made louder or clips; a song YouTube didn't measure counts as -14 LUFS. It changes the song that is playing straight away, a song's details say how much it is lowered, and the Seaglass account keeps it the same on every device. Local files play as they are.

### Changed
- **Modalità serata is turned on from Settings › Riproduzione only.** Its row is gone from the queue, under AutoMix, where it was in the way; turning AutoMix off in the queue still turns it off too.

### Elsewhere
- Android 0.10.0 installs its own updates (downloaded on Wi-Fi and installed when you aren't listening), has a tablet layout like the iPad's and the same "Livello del volume".
- Windows 1.11.0 installs an update straight away when the window is closed and nothing plays, and has "Livello del volume" too.

## 1.47.0 (2026-12-20)

### Added
- **Importa dal tuo account YouTube** (Libreria, with the other imports; iPhone, iPad and Mac): link your YouTube account on your Seaglass account's page (the button here opens it, already signed in), then choose which of its playlists to copy into the library, with your liked videos first. Seaglass only reads them, through YouTube's official API, and nothing changes on your YouTube account. Imported again, a playlist gets only the songs added on YouTube since, at the end: what you removed or moved in Seaglass stays. It's free, as YouTube links are, and it shows up once the account service can link YouTube accounts. On the account page, "YouTube" shows the linked channel and unlinks it; deleting the account unlinks it too.

### Elsewhere
- Android (0.9.0, not yet released) imports from the YouTube account too, and no longer closes when downloading songs: the download service asked Android for its notification channel's name with an empty resource, which crashed the app on every phone since downloads arrived in 0.2.0.

## 1.46.3 (2026-12-19)

### Changed
- **Onda reaches the lyrics, the karaoke and the tempo** (iPhone, iPad and Mac):
  - **The lyrics** sit on Onda's deep sea, tinted by the cover from the top, with the player's waves at the bottom, in the light mode too. The line being sung is written in the wave's colours (aqua, blue, violet), its translation too; the header carries the little wave.
  - **The karaoke**: the voice's slider beside the lyrics fills with the wave's colours, and the "Preparazione del karaoke" card is Onda's round floating card, its ring and its waves in the same colours. The karaoke and tempo buttons, when on, are discs of the wave's colours.
  - **Tempo**: the panel has Onda's sea behind it and round cards; the BPM is written in the wave's colours, the fader lights its travel from 0 to the handle in those colours and its handle is on them, and the key lock and the dot at 0 light up in aqua.

### Fixed
- In Classico and Onda, the player's cover had a dark band on each side: its shadow was cut along two straight lines by the page's margins. It now fades out evenly.
- In Classico and Onda, the search's section titles (Ricerche recenti, Brani, Artista, Sfoglia tutto…) stayed pinned at the top on a see-through band as you scrolled, with the songs showing through behind them. They now scroll away with their songs, as in the common streaming apps.

### Elsewhere
- Android (0.8.0, not yet released) imports playlists from Spotify, Apple Music and files, as on the iPhone.

## 1.46.2 (2026-12-19)

### Changed
- **Onda reaches the pages it had missed** (iPhone, iPad and Mac). They still looked like Classico:
  - **Search**: the search field is a rounded pebble that lights up with the wave's colours while you type, the section titles (Artista, Brani, Ricerche recenti, Sfoglia tutto) carry the little wave, and the genre and mood tiles are on soft gradients of their colour with a wave across them.
  - **The queue**: its sheet has Onda's sea behind it, the title carries the wave, the play button is round on the wave's colours, and the AutoMix card and the Shuffle and Timer buttons are round; a button that is on takes the wave's colours.
  - **The lyrics**: rounded type, and the player's waves behind them. The lyrics' card under the player has the wave in its title and behind it, and "Mostra testo" is a capsule on the wave's colours; the card of the next songs matches.
  - **Cronologia, Preferiti and Download** open with a head of their own: the page's symbol on the wave's colours, its name with the little wave, how many songs it holds, and round play and shuffle buttons.
  - The cards of the Home's concerts and new releases are as round as the rest.
- Classico and Seaglass haven't changed.

### Elsewhere
- The iPhone's sound (Crossfeed, Correzione cuffie, Restauro alti, Modalità notte and the saved equalizer curves) is on Windows (1.7.0) and Android (0.7.0, with Loudness dinamica and Modalità auto through Android Auto).

## 1.46.1 (2026-12-19)

### Fixed
- **Settings › Aspetto described Onda's old look** ("in pink, with softer corners"). Its note now says what Onda has been since 1.46.0: the colours of the sea, waves behind the pages, rounded shapes and a floating mini player. The note is fixed in every language.

### Elsewhere
- The three interface styles and their light mode are on Android (0.6.0) and Windows (1.6.0) too.

## 1.46.0 (2026-12-19)

### Changed
- **Onda has a look of its own** (iPhone, iPad and Mac; Settings › Aspetto › Stile dell'interfaccia). It was Classico in pink; now it looks like neither Seaglass nor Classico:
  - The colours of the sea at night: a deep blue page (a pearl white in the light mode), with still waves of aqua, blue and violet at the top of every page. The theme's colour is aquamarine.
  - Rounded type throughout, and very round covers and cards.
  - The tabs float at the bottom in a capsule, symbols only, with a little wave under the one you're on; the mini player floats above them as a pebble, its round cover inside a ring that fills as the song plays.
  - A new Home: the day and the greeting, the day's first mix as a big card on the wave's colours with its covers fanned out, the other mixes as round bubbles, the moods as capsules, the songs played last in circles. The Mac and the iPad have it too.
  - La tua libreria shows its playlists, albums and artists as a grid of cards (the list is one tap away, as before).
  - In the player the progress line waves while the song plays and lies flat when it stops, the play button is round on the wave's colours, and waves of the cover's colour rise at its foot.
  - Section titles carry a small wave, and the settings' icons are round drops of colour.
  - Nothing in it moves continuously, so it costs no more battery than Classico. Classico and Seaglass haven't changed. Android has no interface styles yet.

### Fixed
- **La tua libreria's grid** (Classico and Onda) no longer shows a little arrow beside every cover, which also made the covers narrower.

## 1.45.0 (2026-12-18)

### Added
- **Modalità serata** (iPhone, iPad and Mac; in the queue under AutoMix, and in Settings › Riproduzione), in beta: AutoMix pushed further, as a DJ builds a whole evening. It is separate from AutoMix and off by default; turned off, AutoMix plans and plays exactly as before. Turned on, the transitions are AutoMix's live mixes whatever Transizioni says, planned for the evening's moment:
  - **Aperitivo**: long, smooth mixes, up to 32 bars where the beat holds, the bass passed gently (a bass swap or the three bands one by one).
  - **Pista**: beat-matched mixes of 8 to 16 bars; a bass swap, a filter opening or an echo, chosen by how the energy moves from one song into the next.
  - **Picco**: short, decisive mixes of 4 to 8 bars, with filters opening, echoes out and crossings on the downbeat; two songs too far apart in tempo to lock are cut on the downbeat rather than faded.
  - **Segui la serata** moves through the three over the hours chosen (1 to 4): Aperitivo for the first 30 %, Pista to 75 %, then Picco until it is turned off. Or pick the moment yourself.
  - **Riordina la coda** puts the coming songs in a DJ's order: close tempos, keys next to each other on the Camelot wheel, and the energy rising in waves with the evening. The next song (its mix may already be prepared) and the songs added with Riproduci dopo stay where they are, and so do songs not analysed yet: songs are known from their downloads, your own songs, the streams in the cache and the songs already heard; nothing is downloaded to order the queue.
  - Every mix still goes through AutoMix's guards (voices, pauses, loudness) and its renderer: Modalità serata only changes which lengths, shapes and levels are tried first, never how a mix is played. Tools/PartyModeCheck renders each moment's mixes and every shape a moment can choose, and checks that they start and end on the songs' own samples, with no step in speed, no click and no jump in loudness.
  - Android doesn't have Modalità serata yet.

### Fixed
- **The cover no longer changes size with the lyrics under it** (Settings › Testi › Anteprima nel player, iPhone and iPad). The lines took the room they needed, so the cover shrank and grew at every line, between songs and while the lyrics loaded, which made it jump and glitch. Now the lines have one space of their own, kept even while there are no lyrics to show, and a long line gets a smaller font instead (the next line makes way when it has to).

## 1.44.0 (2026-12-18)

### Added
- **Onda, a third look** (iPhone, iPad and Mac; Settings › Aspetto › Stile dell'interfaccia), beside Seaglass and Classico. It has Classico's layout (Home, Cerca and La tua libreria along the bottom with the mini player above them, the profile menu, the filter pills; on the Mac the library, the page and the queue side by side, with the player bar along the bottom) in Seaglass's pink, on a softer near-black, or on white in the light mode (Settings › Aspetto › Modalità: automatica, chiara or scura, as for Classico). Covers and cards have rounder corners, and the queue has AutoMix back at the top: its switch and what the next mix will do, in a card outlined in AutoMix's own coral-pink-violet gradient. As in Classico, the theme's colour is fixed (pink). Switching back to Seaglass or Classico keeps everything as it was; an older version opened after it shows Seaglass. Android has no interface styles.

## 1.43.1 (2026-12-15)

### Changed
- **A new icon.** A dark music note, its flag a wave, on a round badge in Seaglass's colours (coral, pink and violet) over near-black: one flat shape, easy to spot on the Home Screen, in the Dock and in AltStore, and still a note at the smallest sizes. On the Mac too. The website, the account page, the README and the AltStore source have the same new look.

## 1.43.0 (2026-12-11)

### Added
- **I tuoi preset** in the equalizer (iPhone, iPad and Mac). **Salva come preset** keeps the curve you're listening to under a name, as many as you like (one for the car, one for the AirPods, one for podcasts…). Pick one to play it; dragging a point while it plays changes it, and the change is saved by itself. Swipe left on one (or touch and hold it) to rename or delete it; deleting the one playing keeps its sound, as "Personalizzato". They're kept on the device. Android keeps one curve of your own for now.

## 1.42.0 (2026-12-11)

### Added
- **Modalità auto** (iPhone, iPad and Mac; Settings › Audio › Suono). Switched on, it comes on by itself in the car: with CarPlay (wired or wireless), or with a Bluetooth device recognized as a car by its name ("Uconnect", "Audi MMI", "VW BT", "BMW 12345", "My Car", …). On the **Modalità auto** page you can say whether the device connected is a car, and the choice is remembered for it. In the car:
  - **Posto di guida**: the driver sits closer to the speakers on their side, so a voice seems to come from the door. The nearer side plays 1.4 ms later, as a car sound processor's time alignment does, and the voice comes back to the middle of the dashboard. Left-hand drive, right-hand drive (the default where traffic keeps left) or all seats (no alignment). A change crossfades over 50 ms, without a click.
  - **Rumore della strada**: a gentler compressor than Modalità notte (2:1 above -30 dBFS, raised 8 dB, let go over 0.4 s) keeps quiet passages above the noise of the drive. With Modalità notte on, the night's curve applies instead.
  - 1 dB of headroom: iOS compresses the sound again for the car's Bluetooth, and a loud master's peaks would distort when the car decodes it.
  - Loudness dinamica and Audio spaziale Seaglass stay off: the car's own knob sets the level, which the device doesn't know, and the car plays two channels. iOS chooses the Bluetooth codec (AAC, or SBC when the car has no AAC); no app can change it.

### Fixed
- A car's Bluetooth was taken for headphones: the crossfeed could run in the car. A device recognized as a car is no longer headphones (no crossfeed, no headphone correction), whether Modalità auto is on or not.

## 1.41.0 (2026-12-11)

### Added
- **Correzione cuffie** (iPhone, iPad and Mac; Settings › Audio › Suono). Every pair of headphones colours the sound its own way; Seaglass now evens it out with the curve that brings your model to the Harman target (the response most listeners prefer in blind tests). 53 models are known: AirPods (2, 3, 4, 4 with noise cancellation, Pro, Pro 2, Max), EarPods, Beats, Sony, Bose, Samsung Galaxy Buds, Google Pixel Buds, Sennheiser, Jabra, JBL and Audio-Technica. The curves are [AutoEq](https://github.com/jaakkopasanen/AutoEq)'s, from published measurements (oratory1990, Rtings, Kuulokenurkka). Bluetooth headphones are recognized by their name (AirPods Pro are taken for AirPods Pro 2, AirPods for AirPods 4); in **Modello cuffie** you can pick the model or no correction, and the choice is remembered for that pair. The curve lowers the level first, so it never clips.
- **Restauro alti** (iPhone, iPad and Mac). AAC at 128 kbps, the stream most songs play from, has nothing above about 16 kHz: the air of cymbals and voices goes with it. When Seaglass hears that cut (the octave above 18.5 kHz empty while the one under it isn't), it makes the top octave again from the one below, at about 9 dB under it, following its level. Streams with their whole band (Opus, AAC 256) and songs without treble are left as they are.
- **Modalità notte** (iPhone, iPad and Mac): the quiet passages come up and the loud ones down (a compressor over all the channels together: above -30 dBFS the level rises a quarter as fast, and the whole is raised 10 dB), so you can listen at a low volume without the loud parts startling. Peaks it can't catch in time are rounded, never clipped.

## 1.40.0 (2026-12-10)

### Added
- **Audio spaziale Seaglass** (iPhone, iPad and Mac; Settings › Audio › Suono). Songs on YouTube Music are stereo, so Seaglass makes a spatial mix of its own: it separates each song on the device, as the karaoke does, and remixes it on five channels, the voice in the centre, the instruments in front, the ambience (what differs between the two sides, with a short room reflection) behind. iOS's spatial audio then places the five channels around you, with headphones that render it (AirPods, Beats…). **Ampiezza** sets how much goes behind. A song is prepared the first time it plays, in a few seconds, while it plays as it is (a badge under the cover shows how far along it is); it then moves to the remix at the same point. Meanwhile the next two songs in the queue are prepared, and again whenever the queue changes, so they start in five channels with no switch. The remixes are kept (up to 600 MB; the ones least recently played go first). It needs Seaglass's **Audio spaziale** on. It isn't Dolby Atmos. AutoMix waits while the remix plays, as with karaoke. Songs YouTube has in Dolby (at Massima, with **Dolby quando disponibile**), podcasts and your own files stay as they are. With the screen locked nothing new is prepared (as for the karaoke): the songs already prepared still play in five channels.
- **Loudness dinamica** (iPhone and iPad): at a low volume the ear hears less bass and treble, so Seaglass gives them back, more the lower the volume (up to +10 dB in the bass and +4 dB in the treble), following the device's volume. Nothing changes at full volume.
- **Crossfeed per cuffie** (iPhone, iPad and Mac): with headphones, a little of each channel reaches the other ear, delayed and darker, as it does from speakers. Records with an instrument on one side only tire less. Off with speakers, and while iOS's spatial audio places the sound itself.

## 1.39.3 (2026-12-09)

### Fixed
- **Spatial audio changed in Control Center now applies to Seaglass at once** (iPhone, iPad and Mac). Switching the AirPods' spatial audio between No, Fixed and Head Tracked in Control Center changed nothing until Seaglass's own switch (Settings › Audio spaziale) was turned off and on again. Seaglass now listens for the change and applies it to the song playing (and to the next one being mixed in), with a pause of a fraction of a second. With Seaglass's switch off, nothing is spatialized, whatever Control Center says.

## 1.39.2 (2026-12-01)

### Fixed
- **"Brani che ti piacciono" from Spotify ("likedSongs: not sent by the player")** (iPhone, iPad and Mac). Spotify's web player no longer reads the liked songs with the query Seaglass waited for. Seaglass now tries, in turn, the queries the liked songs' page really sends (only ones that read, never one that changes something) and keeps the first that answers with songs; the same for the playlists Spotify makes for you on its Home.
- If the liked songs still can't be read, the import no longer stops: playlists, albums, artists and podcasts are brought in, and the summary says what went wrong with the liked songs (with the queries tried).

## 1.39.1 (2026-12-01)

### Changed
- **Accesso rapido shows your recent playlists** (Home, iPhone, iPad and Mac, in both styles): Preferiti, then the playlists you opened most recently, then Download if there is room (up to twelve on a Mac, whose shelf scrolls). Last.fm's Taste Mix, Riscopri and Top del mese are no longer there.

### Fixed
- **"Importa dal tuo account Spotify" could stop at once with "Spotify non ha risposto correttamente"** (iPhone, iPad and Mac). Since 1.39.0 the sheet asks Spotify for the whole library, albums, artists and podcasts included; when Spotify refuses that, the sheet now reads the playlists as it did before, instead of stopping, and still offers the liked songs. If a later page of the library fails, what was read is kept.
- When Spotify does refuse, the message now names the request and its answer (for example "libraryV3: HTTP 400"), so a screenshot says where it failed.
- **The last songs of a long playlist are no longer hidden under the player** (classic style on iPhone and iPad, Seaglass style on a Mac). The room kept for the player and the bar reached only a tab's first page, not the pages opened inside it (a playlist, an album, Preferiti…): it is now kept in every list and page of the tab.

## 1.39.0 (2026-11-30)

### Added
- **Everything from your Spotify account, not only playlists** (iPhone, iPad and Mac). **Importa dal tuo account Spotify** now lists, to tick as you like (each section has **Tutti**):
  - **Brani che ti piacciono**, into **Preferiti**, beside the songs already there. With **Tieni sincronizzate con Spotify** they stay linked like a playlist: a song liked on Spotify since comes in at the top of Preferiti, one unliked there goes (if the sync brought it), and what you do in Preferiti stays. Preferiti shows the link, with **Sincronizza ora** and **Scollega da Spotify** in its ··· menu.
  - **Fatte per te da Spotify**: Discover Weekly, Release Radar, the Daily Mix and the other playlists Spotify's Home makes for you, even when they aren't in your library. Kept in sync, they change in Seaglass when they change on Spotify.
  - **Album salvati** and **Artisti che segui**: each is looked up on YouTube Music and kept only when the names agree (an album: the same title, edition aside, by the same artist; an artist: the same name), so no one else's album or artist ends up in your library. The summary says how many were found.
  - **Podcast** you follow, followed in Seaglass when YouTube Music has one with the same name.
  - A playlist copied from Spotify now gets its Spotify picture as its cover.
- **Album and Artisti in the Library** (both styles; filters in the classic one). **Salva nella libreria** (the bookmark on an album's page) and **Segui** on an artist's page keep them there; swipe to remove. Followed artists count for the Home's recommendations: their best-known songs let an artist you never played have a daily mix, and a saved album counts for its artist. Kept on this device, like the podcasts you follow.
- **Your Spotify listening history in the monthly recap.** In **Riepilogo del mese**, **Aggiungi la cronologia di Spotify…** reads the history files of Spotify's data download (Account › Privacy: the extended streaming history, or the account data; open the zip in Files and pick the JSON files). Plays already imported, from either kind of file, count once; podcasts are left out. The recap then covers your Spotify months too, and says when a month includes them; the recommendations count recent ones. They stay on this device and can be deleted from the recap.

### Changed
- The Spotify sync looks songs up four at a time, as an import does.

## 1.38.1 (2026-11-29)

### Fixed
- **"GitHub non ha risposto correttamente (403)" when looking for updates** (Mac, iPhone and iPad). Seaglass asked GitHub's API, which answers only 60 requests an hour for each network address, counting every app and device on it: on a network shared by many people (a mobile connection, an office, a VPN) the limit is often reached by others, and the check failed. Each release now carries a small description file (version, notes, and each file's size and SHA-256), which Seaglass reads from the release's downloads, outside that limit; the Mac still checks its download against the SHA-256 before installing. The API is asked only for a release without that file, and when its limit is reached Seaglass now says so ("GitHub limita le richieste da questa rete: riprova più tardi.") instead of showing the code.

## 1.38.0 (2026-11-29)

### Added
- **Playlists kept in sync with Spotify** (iPhone, iPad and Mac). When you import from your Spotify account (Library › **Importa dal tuo account Spotify**), **Tieni sincronizzate con Spotify** (on by default) keeps each playlist linked to its Spotify playlist: songs added on Spotify since are looked up on YouTube Music and added in the same place, and songs removed on Spotify are taken out. It is a three-way merge, so what you do in Seaglass stays: a song you added is never removed, one you removed doesn't come back, the order you chose is kept, and only songs the sync itself brought in are ever removed. It changes only Seaglass: nothing is written to Spotify.
  - It runs when Seaglass comes to the foreground, at most every six hours, and with **Sincronizza ora** on the playlist (also in its ··· menu, with **Scollega da Spotify**). An iPhone gives an app no time to load Spotify's page in the background, so there is no sync while Seaglass is closed.
  - The playlist shows when it was last updated, or why it wasn't: Spotify signed out (sign in again from the import sheet), or a reading that wasn't whole, which changes nothing and is tried again later.
  - A Spotify playlist imported before this version, chosen again in the import sheet, is linked and brought up to date instead of copied a second time.
  - The links are kept on the device that reads Spotify; the changes reach your other devices through the Seaglass account as any edit does.

## 1.37.0 (2026-11-24)

### Added
- **Prova AutoMix** (Home, iPhone, iPad and Mac, in both styles). Hear the same two songs twice, from the same seconds of the first: one after the other, as with no transitions, and mixed by AutoMix, at the same volume, so only the transition differs. A bar shows where the transition is and counts down to it. The two songs are made by Seaglass on the device, so the demo works without an account, without Premium and offline; it is AutoMix's own mix (the same analysis, planning with your Settings › AutoMix, and rendering as in the player), and it unlocks nothing for your own songs. If something is playing, it pauses while you listen and carries on from the same song and position when you close the demo (a paused song stays paused); nothing the demo plays goes into your history, your listening or Last.fm.
- **Ordina per il mix** (a playlist's ··· menu, from three songs). Suggests another order: **Fluido**, each song next to the ones closest in tempo (half and double count), key (neighbours on the Camelot wheel) and energy, starting from the playlist's first song and never rougher than its own order; or **Energia crescente**, from the calmest song to the most energetic. It uses AutoMix's analysis of the songs on the device (downloaded, or your own files), and only what it measured reliably: a song whose beat or key isn't clear shows "Tempo incerto" or "Tonalità incerta" and is placed without it; songs that aren't downloaded, or can't be analysed, stay at the end in the playlist's order. The page shows each song's BPM, key and energy, how many transitions are in tempo and in key before and after, and lets you hear each transition (mixed by AutoMix with Premium, one song after the other without). **Salva come nuova playlist** keeps every song; the original playlist stays as it is.
- **Raccolte intelligenti** (Library). Three lists that update on the device by themselves, each showing its rule: **Ascoltati di recente** (the last 50 songs you started, from the history), **Scaricati** (downloads whose file is on the device) and **Preferiti che ascolti poco** (favourites played at most once, for 30 seconds or more, since the day Seaglass started recording your listening on this device; before there is any, the favourites that aren't in your history). Each can show only what plays offline, and does so by itself without a connection. Nothing is stored or synced.
- **Riepilogo del mese** (Library). A story-sized card (1080 × 1920) of your month: minutes, listens, artists, your top five artists, the song of the month and the artists you heard for the first time, from what Seaglass recorded on this device, nothing estimated. It says from when the data cover the month, says so when a month has few listens, and lets you pick earlier months. Share it from the system menu, or save it (Photos on iPhone and iPad, a file on a Mac); Seaglass asks for Photos only when you save there.

### Changed
- **Listens are counted once.** A song taken up again where you left it (after closing Seaglass, or with **Riprendi** on the Home) now continues its listen instead of starting another, and earlier ones are joined the same way when counted; a pause, a jump within the song or a change of stream never added one. A song repeated with **Ripeti brano** now counts each time. Listens now keep the song's title (what earlier versions recorded still reads).

## 1.36.22 (2026-11-23)

### Fixed
- **The widget now shows the song playing and its buttons work** (iPhone and iPad). In 1.36.21 it could stay on "Niente in riproduzione" while a song played, and its play and next buttons did nothing:
  - The widget reads the song from a folder it shares with Seaglass, which the signing tool renames after its account. Seaglass looked for it only under its own name and the one AltStore lists in the app; it now reads the real name from the signature itself (the provisioning profile every signing tool puts in the app), so it finds it however Seaglass was installed.
  - The buttons' commands could run in the widget itself, where they reached nothing. They now reach Seaglass in any case, through a system notification that needs no shared folder, and the song plays, pauses or moves on at once.
- **Settings › Informazioni › Diagnostica › Widget** shows the shared folder the widgets use, or "—" when the signing tool made none (then the widget can't show the song, but its buttons still work).

## 1.36.21 (2026-11-23)

### Added
- **Widgets** (iPhone and iPad). Hold the Home Screen, tap **Modifica** › **Aggiungi widget** and look for Seaglass: **In riproduzione**, small or medium, shows the song playing with its cover, play/pause and the next song; a tap opens the player. On the lock screen it comes in two sizes too. In Control Center (**Modifica** › **Aggiungi un controllo**) there are **Riconosci un brano**, which opens Seaglass on song recognition, and **Riproduci o metti in pausa**. The buttons work without opening Seaglass. They arrive with the update: there is nothing to reinstall, only open Seaglass once after updating so the widgets can show the song.
  - The widgets read the song from a folder Seaglass shares with them, which AltStore and SideStore now create when they sign the app (the IPA declares it). Where the signing tool makes none, the widgets show "Niente in riproduzione" and their buttons still work.
  - With a free Apple account, AltStore counts the widgets as one more app of the three it allows; if it asks, it can install Seaglass without them.
  - Not on a Mac: macOS runs widgets only inside its sandbox, and the Mac app, signed anew at each version, would make macOS ask after every update whether the widget may open its data. On a Mac with the same Apple Account, System Settings › Desktop & Dock › **Use iPhone widgets** may show the iPhone's Seaglass widgets.

### Changed
- **The browsing screens' new look, fixed and finished** (iPhone, iPad and Mac; the player is unchanged). The theme's colour now fades from the top of the screen over its whole height: it used to end in a straight edge across the page (mid-screen on an iPhone in dark mode), and on a Mac it started with an edge beside the sidebar and changed colour as pages opened; the account, equaliser and import pages now share it too. Home opens with the date and the greeting, the recognition button always beside them (it fell under an English greeting); its sections come in one after the other, the quick-access tiles open their page by zooming out of themselves, and covers, cards and genres sink a little under a finger. **Riproduci** is filled with the theme's colour (on a Mac it nearly disappeared on the light panel). On a Mac, **Scelti per te** pages with the shelves' arrows, without a scroll bar across it or a column cut at the edge. A playlist's page says "Your playlist" in other languages, no longer "Playlists", and its cover's camera stays small at the largest text sizes. Reduce Motion turns the movement off, Reduce Transparency the colour.

## 1.36.20 (2026-11-18)

### Changed
- **One button to recognise a song on Home** (iPhone, iPad and Mac). The round button in the welcome panel now opens song recognition, and the small one at the top right is gone, so it is no longer there twice. Search keeps its own.

## 1.36.19 (2026-11-18)

### Changed
- **Seaglass browsing on iPhone, iPad and Mac.** Home has a welcome panel, playlists adapt their cover layout to the available space, and Search lets you browse genres before typing. The library, settings, artist and album pages, podcasts and downloads share the new browsing palette. The Mac sidebar identifies the selected page with an accent marker.

## 1.36.18 (2026-11-17)

### Fixed
- **No more half a second of silence just before every AutoMix mix.** Every mix is played ahead from a file, and that file's player takes over from the playing song just before the mix. It was started only 0.35 s before taking over. On an iPhone playing over Bluetooth, and busy (maps, a screen recording), it needed more than that to get going: it kept in step, but its first half second was never heard, while the playing song had already gone out, so every mix, of every style, began with a gap (measured on the recording of one: the file's player was about 0.4 s late). With the phone less busy it was in time, which is why the same versions could sound fine one day and not the next. The file's player now starts silent at least two seconds before it takes over, more where the sound leaves late (up to more than three seconds; the file now starts four seconds before the mix to leave room for it), already in place and ready (it is no longer moved again as it starts), and it is set going early enough for the delay of the audio output. The next song's title now appears a couple of seconds earlier than before, while the file's player is still silent. The 1.36.17 change (no mix right after a song's own pause) stays, but it wasn't the cause of this gap.

## 1.36.17 (2026-11-17)

### Fixed
- **AutoMix no longer starts a mix just after a song's own pause, which sounded as if the mix cut the sound out.** Many dance songs stop for a beat of silence before a drop. AutoMix could plan its mix to begin a bar after that drop, so the pause came a second or two before the mix, just as the next song's title appeared, and it sounded as if AutoMix dropped the sound for half a second before mixing (in the recording that showed it, the mix itself, measured, had no gap at all). AutoMix now finds where a song's sound stops (for 0.15 s or more, 30 dB under the song) and doesn't plan a mix where one would be heard: in the playing song in the 6 seconds before the mix, in the next song in the 4 seconds after it, or in either song during the mix where the other one is quiet. Songs analysed by earlier versions get their stops the next time AutoMix needs them; until then they are found, less finely, from the loudness already known. Checked (SegueCheck): a song with a half-second stop just before the window the mix would have used gets its mix moved away from it, and a dip of a few hundredths of a second doesn't count as a stop.

## 1.36.16 (2026-11-17)

### Fixed
- **The Spotify account import now also recovers when a page change tears down the request itself** (iPhone, iPad and Mac). 1.36.15 sent the request again only when the page answered it with "Load failed"; when the page changed so fast that WebKit dropped the request without an answer, the import still ended with "Spotify non ha risposto correttamente". Seaglass now sends it again in both cases, after waiting for the page to settle, and that wait now lasts a full second, as intended, instead of three quarters of one.

## 1.36.15 (2026-11-16)

### Fixed
- **"Importa dal tuo account Spotify" no longer ends with "Spotify non ha risposto correttamente"** (iPhone, iPad and Mac). After you signed in, the import read the first page of your playlists, opened one playlist in the web player and asked for the list again while that page was still loading; the page's move cancelled the request. Seaglass now waits for the page to settle and sends the request again if a page change interrupts it.

## 1.36.14 (2026-11-16)

### Added
- **Your whole Spotify account, in the import** (iPhone, iPad and Mac; Premium, as on Windows): Libreria → **+** → **Importa dal tuo account Spotify**. You sign in on Spotify's own page (Seaglass never sees your password; signing in with Google may not work in that window, email and password do), tick the playlists (private ones and those in folders too) and each one becomes a Seaglass playlist of the songs found on YouTube Music, every song, past the 100 of a public link. A playlist ends on the same summary as a link or a file, with the songs to check. **Esci da Spotify** forgets the sign-in.

### Fixed
- **An email address registered twice before it was confirmed no longer keeps the first password** (account service). Someone could register your address with a password of their own; when you then confirmed the address, the account was yours but they knew its password. Now an unconfirmed address keeps no password, and once you confirm it the account page tells you to choose yours with *Password dimenticata?*.
- **The six-digit code to reset a password can no longer be guessed with requests sent all at once.** Its five tries are now counted before each one is checked.
- **The screenshot settings `SeaglassScene` and `SeaglassAccountToken` only work from the launch arguments**, not from saved settings: `defaults write` could keep every Premium feature open for good.

## 1.36.13 (2026-11-16)

### Fixed
- **Short AutoMix mixes no longer cut from one song to the other.** Where a beat-matched mix was short (4 bars, or 2) and the two voices would have met, or randomly in half of the short mixes with Mix Lab's equaliser off, the songs changed over with a cut on the downbeat, over a quarter of a beat (about a tenth of a second): it sounded as if the song stopped and the next one was dropped in. They now cross over a whole bar centred on that downbeat, in step, the faders moving smoothly and the loudness steady, short enough to keep two voices from singing over each other for long. Short mixes without the equaliser now always swap the levels across the window instead. The "Taglio" style, chosen as such, still cuts. Checked (SegueCheck): no fader moves by more than 0.03 in 10 ms across the crossing, the two together stay as loud as one, and they overlap for most of a bar.

## 1.36.12 (2026-11-14)

### Fixed
- **The classic player fits the screen again.** With 1.36.11's cards under it, the artist's photo (a wide picture) made the whole player page as wide as itself, so its right side was cut off on an iPhone: the title, the controls and the cards' buttons. The photos now only fill the space they are given, and the page is never wider than the screen. The title over the artist's photo is easier to read on light pictures.

## 1.36.11 (2026-11-14)

### Added
- **Under the classic player, as on Spotify** (iPhone and iPad; scroll down past the next songs):
  - **Informazioni sull'artista**: the artist's photo, name and monthly listeners (as YouTube Music counts them), and the biography, three lines of it with *mostra altro*. **Vai all'artista** opens their page (Seaglass has no following of artists, so it takes the place of Spotify's *Segui*).
  - **Eventi dal vivo**: the artist's upcoming concerts, how many and from when to when, and **Trova biglietti** with every date, its venue and its distance, a tap from its ticket page. They come from Ticketmaster through Seaglass's account service (signed in or not), which receives only the artist's name. **Mostra gli eventi vicino a te** asks once for the iPhone's approximate position: then the card shows the concerts within about 300 km, else those in your country (from the iPhone's region), else all of them. The position stays on the iPhone, in memory: the concerts are compared with it there.
  - **Riconoscimenti**: who made the song, each person once with all their roles (*Artista principale • Produttore • …*), from the credits the label sent to YouTube Music; the song's artists open their page, **Mostra tutto** opens Informazioni sul brano.
- The concerts need a Ticketmaster key on the account service (the `TICKETMASTER_API_KEY` secret, see `server/account/README.md`); until it is there the card doesn't show.

## 1.36.10 (2026-11-14)

### Fixed
- **The playing song is no longer heard twice for a moment as an AutoMix mix comes in.** Its fade out was set as the mix's file started, but a song's sound is processed half a second and more ahead of what is heard: the fade came too late for it, so the song played on over the file (the same music, twice as loud) for a fifth of a second and was then cut. The fade is now set four seconds ahead, and the song's player is silenced right after it whatever happens.
- **Every AutoMix mix is now played ahead, so none has the break and the step in tempo any more.** Some mixes went smoothly and others didn't: when a mix couldn't be prepared it was played the live way instead, on two players, with its break and its step in tempo after the mix. That happened whenever the mix ended with the song (or its echo's tail ran past the song's end), which now prepares like the others; and when a mix still can't be prepared, the earlier kind of prepared mix is made instead, never a live one. A song that moves to another file while its mix is being prepared (a seek, its local copy) gets its mix made again.
- **Mixes made the earlier way** (a playlist's Mix, an album in order, with "Mix dal vivo" off) **no longer come back louder after the mix.** They were still played as two parts joined by the player, the second of which came in at full volume, without "Volume uniforme". They are now one file too: the mix, then the song to its end at its own level.
- Where the mix's file goes on with the rest of the song there is now a 50 ms crossover between the two decodings, so a file whose decoder doesn't give the very same samples twice can't be heard as a step.
- A mix's file is no longer cleared while its song still plays (a song paused for a quarter of an hour, then played to its end and seeked).

### Changed
- **On a Mac, Seaglass looks for a new version once an hour** when it comes forward (it was twice a day): on a day with several releases an open Mac stayed a version or two behind. Settings → Aggiornamenti → Cerca aggiornamenti looks at once, as before.
- Settings → Informazioni → **Ultimo passaggio AutoMix** now says how the last mix was played: *mix preparato* (played ahead, one file), *mix dal vivo* (two players) or the earlier way, and **Ultima scelta AutoMix** says why a mix couldn't be prepared when it wasn't.

## 1.36.9 (2026-11-13)

### Fixed
- **No more jump in volume after an AutoMix mix, nor a moment of doubled sound as it starts.** After the mix the song brought in played from its own file again, and there it came back several decibels louder (as if "Volume uniforme" were off, up to clipping), sometimes with a few milliseconds' break; as the mix came in, the playing song could be heard twice for a moment. The player's volume changes on that item weren't held. Now the mix's file holds the song brought in to its very end at its own level, so after the mix nothing changes: no other file, no other level, no join. The file comes in, and the playing song goes out, inside their own audio processing, on the sample, with matching curves.
- **No more small break at the end of an AutoMix mix.** The song brought in was resampled with a simple filter that dulled its highest sounds a little while its tempo moved; when its own sound came back after the mix, that was heard as a small break, as if AutoMix stopped and the plain song came in. The resampling now uses a long, high-quality filter, flat to about 20 kHz, so the song sounds as itself through and after the mix.
- **The mix ends where the mark on the progress bar ends.** The tempo now goes from the playing song's to the next one's across the mix itself: at the start the playing song is at its own tempo (the next one, still quiet, follows it), at the end the next song is at its own (the playing one, faded out, follows it). The song you hear most is always at or near its own tempo and pitch, and nothing changes after the mark; before, the next song took another fifteen seconds after it to get back to its own tempo.

### Changed
- **Search joins the other tabs** in the Liquid Glass bar at the bottom (Seaglass style, iPhone and iPad), instead of a separate circle beside it; its field is at the top of the page.
- **Preparing the karaoke is easy to see**: a card at the top of the player, on every page of it, with a ring filling up, the voice's waves being drawn apart, the share done and the time left, and a × to call it off.

## 1.36.8 (2026-11-13)

### Fixed
- **AutoMix's tempo never changes in a step any more, for either song.** The song brought in by a mix went back to its own tempo all at once after the mix, heard as a clean break with the key lock's sound changing; the steps before that were heard too. Now each mix is played ahead into a file, both songs on their own samples, and every change of tempo happens there, gradually, as a DJ moves the fader:
  - through the mix the two songs meet halfway in tempo, gliding together, their beats locked on each other's from start to end;
  - after the mix the song brought in glides back to its own tempo over eight of its bars, with no corner anywhere;
  - the file starts on the playing song's very samples and ends on the next song's, so the players hand over on the same music, in phase, and nothing is heard there.
  The tempo is changed by resampling rather than by a time stretch: there are no time-stretch artefacts, and the pitch moves with the tempo by half the gap at most (about a tenth of a semitone for songs 2 BPM apart), as on a turntable. When a mix can't be played ahead, the live mix of before plays it.
- CI checks both on every build: the file is the songs' own samples at both ends (exactly), no speed changes in a step, the beats don't drift while the tempos glide, the next song's tempo comes back beat by beat without a step, nothing clicks, and in the Mac app the file's player takes over within 2 ms of the playing song.

## 1.36.7 (2026-11-13)

### Fixed
- **After an AutoMix live mix, the song brought in goes back to its own tempo.** Beat-matched mixes stretch that song to match the one ending; from 1.36.4 it kept that stretch to its end (a pause or stop brought it back), so the beats and speed stayed wrong until you stopped. It now returns to its own speed on a fresh player a couple of seconds after the mix, on a downbeat. CI's live AutoMix check requires that return after each locked mix, and fails when the fresh player crosses over more than 5 ms from the stretched one (heard as a skip) or its sound jumps after it.

## 1.36.6 (2026-11-13)

### Changed
- **Classico on the Mac as the common streaming apps' desktop window**: three resizable panels — **La tua libreria** on the left (with Playlist / Podcast filters), the page in the middle (Home, Cerca, playlist…), and **Coda** on the right (Stai ascoltando, next from the source, drag handles). Drag the gaps between panels to resize them; the widths are kept. The queue button on the player bar opens and closes the right panel (green when open) instead of the full player. Song ··· on the Mac opens a desktop menu, not the phone's bottom sheet.

## 1.36.5 (2026-11-13)

### Fixed
- **The classic player shrinks when dragged down from the cover too.** The cover tilted with the finger, and that drag of its own took the finger before the player's: dragging down from it did nothing. In the classic player the cover no longer tilts with the finger (it still follows the phone's movement, and a double tap still likes the song), so a drag down from it, as from anywhere on the player, shrinks it into the mini player.

### Added
- **AutoMix's settings** (Settings › Riproduzione › AutoMix, with Mix dal vivo on):
  - **Stile**: Automatico (the best that fits the two songs: on the beat, filtered, a cut or a fade, as until now), Blend (the songs overlap on the beat, never a cut), Taglio (a cut on a downbeat) or Dissolvenza (a fade). When the chosen kind can't be done for a pair, a plain fade takes over, and failing that the songs simply follow each other.
  - **Variazione di tempo**: how far the next song may speed up or slow down to be on the beat: Delicata (4 %), Normale (8 %, as until now) or Ampia (12 %). It keeps its pitch.
  - **Mix armonico**: whether the songs' keys count when choosing the mix.
  - **Tieni l'album intero**: an album played in order stays as it is, its songs one after the other with no mix (on by default, as until now); off, AutoMix mixes them too.
  - **Mix Lab**, five ideas to turn on or off: **Passaggio dei bassi** (in mixes on the beat the bass changes hands on a downbeat), **Voci pulite** (two voices almost never at once), **Coda d'eco** (the song ending may leave with an echo on its beat), **Dissolvenza sul beat** (fades start on a bar's first beat) and **Stile per energia** (when the energy rises the next song opens up; when it falls, the one playing moves away).
- **What Avanti does with AutoMix** (Settings › Riproduzione › AutoMix › Avanti): **Taglio**, straight to the next song (as until now); **Mix veloce**, the next song mixed in over three seconds; **Mix a tempo**, mixed in over a bar from the playing song's next downbeat.
- **The cover pulses on the beat during a mix**: from where the mix starts (the stretch marked on the progress bar) to its end, the cover beats slightly with the music. The mark stays on the progress bar of the song brought in, too, until the mix is over.

## 1.36.4 (2026-11-13)

### Fixed
- **AutoMix no longer skips before and during its mixes.** To match the beats, the song ending was brought to the next one's tempo in steps over the bars before the mix, each step on another player of the same song: every step was heard as a short skip, and the change began before the mix itself. Now the song ending is never touched: the next song starts, silent, at its tempo, is kept on the beat only while it is still quiet in the mix, and keeps that speed to its end (a pause or a seek, which hide it, bring it back to its own). The change of player after the mix, also heard, is gone too. CI's live AutoMix check on the Mac now fails if either song's sound jumps while it is heard in a mix, so no future change to AutoMix can bring a skip back unnoticed.
- **Your recent searches in Cerca can be swiped** (Classico): to the right a song joins the queue, to the left it goes to your favourites or leaves the history; held, it opens its menu. Those rows (with the ×) had no swipes at all.
- **The classic player shrinks as you drag it down from anywhere** (the cover, the controls…), following the finger into the mini player as in Seaglass's style; scrolled down to the lyrics' preview, a drag down scrolls back first.

### Added
- **The lyrics in the player** (Settings › Testi › Anteprima nel player): the line being sung and the next one under the cover, a tap opening the lyrics; the preview under the player stays.

### Changed
- AutoMix in the classic queue's sheet is a button again, beside Riproduzione casuale and Timer.

## 1.36.3 (2026-11-13)

### Fixed
- **Swiping your recent searches in Cerca works** (Classico). The recent searches showed only while the search field had the cursor: a drag on the list put the keyboard away and, with it, the list being swiped. They now stay open from a tap in the field until Annulla, as in the common streaming apps.
- **The light mode reaches the player** (Classico). In the light mode the player is light: the cover's colour fading to white, the text and the controls black, a black play button; its queue's glass too. The lyrics' preview and the lyrics stay on the cover's colour.

### Changed
- **The playlist page as the common streaming apps'** (Classico): the name at a smaller size, whose playlist it is (your profile's letter and name), the songs and length, then download, share and reorder on the left, shuffle and the green play on the right, without lines between the songs. The ··· and Mix buttons left that row: they are the ones at the top right.
- **The bar at the bottom is translucent** (Classico), as in the common streaming apps: a fade from clear above the mini player to nearly opaque at the screen's edge, the page showing through it.
- AutoMix in the queue's sheet is a switch, with its Beta label.

## 1.36.2 (2026-11-13)

### Changed
- **Classico on the Mac, as the common streaming apps' desktop.** On the window, the sidebar is two dark panels: Home, Cerca and Impostazioni, then **La tua libreria** with Brani che ti piacciono, Cronologia, Download, Podcast and your playlists, each with its cover (or tile) and what it is. The page sits in its own rounded panel beside it, and the player bar runs along the whole bottom: the song on the left with its favourite tick, the controls in the middle over the progress and its times (click or drag on it to move), the lyrics, the queue, the output and the volume on the right. Home, Cerca and La tua libreria are the classic pages, as on the iPhone; the full player's corner buttons are flat, without glass.
- **The classic queue's sheet is Liquid Glass when half open** (opaque when extended), and it has **AutoMix** on or off between Riproduzione casuale and Timer.
- **The progress bars glide** at the screen's own rate (120 Hz on ProMotion) between the player's updates, instead of stepping four times a second: the player's, the mini player's and the Mac's bar.

### Fixed
- **Swiping a song in Cerca works again in Classico**, to both sides (queue it; favourites or remove from the history).

## 1.36.1 (2026-11-12)

### Fixed
- **A song picked in Cerca no longer empties the queue** (Classico). It plays at once, and what was playing carries on after it: the songs you added to the queue, then the rest of the playlist, album or radio. (Before, it started the song's radio in place of the whole queue.) In Seaglass's style a song picked in Cerca still starts its radio.
- **Tempo is back in the classic player**, beside share and the queue (an episode's speed there for podcasts).
- **The classic player closes when dragged down again.** Its header (the arrow, what plays, ···) stays at the top and follows the finger down as before; pulling the cover down past its top closes the player when you let go. (Since 1.36.0 the drag only scrolled the page.)

## 1.36.0 (2026-11-12)

### Added
- **Light and dark mode** (iPhone, iPad and Mac). **Settings › Aspetto › Modalità**: **Automatica** (as the device, the default), **Chiara** or **Scura**, for the whole app in both styles. In the light mode Classico has white pages, light grey cards and black text; the player stays dark on the cover's colours, as in the common streaming apps. The classic pages are plain (no wash of the cover's colour under their header).

### Changed
- **The classic player, as the common streaming apps'.** It fills the screen with the cover as wide as the screen, and scrolls down to **Anteprima del testo** and **Prossimi brani** (the next three songs, **Apri la coda**); pulling it down past its top closes it.
- **The queue opens as a sheet over the classic player**, as the common streaming apps': half or full height, with Coda and what plays, the song playing in green with play, the next songs with their handles only (no red delete buttons), and **Riproduzione casuale** and **Timer** at the bottom. It no longer squeezes into the player between the controls and the lyrics.
- **The lyrics' preview under the classic player**: four lines from the one before the line being sung, wrapped in full (the button no longer covers them), sung ones white and the next ones dark, on the cover's colour; its translation button works and shows the translation under each line.
- Under the classic player's controls, **the name of the headphones or speaker** the sound goes to, in green.
- **The lyrics open in the classic style**, full screen on the cover's colour: the lines large on the left, the ones already sung white and the ones to come dark, the line being sung a third of the way down; the scrubber and play under them, and the karaoke. They no longer open in Seaglass's lyrics view. The queue opens on its own page.
- **The profile menu slides in from the left** over the page, with your profile at the top, then Recenti and Impostazioni e privacy; a tap beside it or a swipe to the left closes it.

### Fixed
- **The profile button and the pages' titles sat off-centre.** The system's toolbar wrapped the profile in a wider glass capsule and cut "Cerca" and "La tua libreria" off: the main pages now have their own header row (the profile, the title or the Home's filters, the page's buttons).

## 1.35.3 (2026-11-12)

### Fixed
- **The classic profile menu sat off-centre** (a gap on the right, especially on iPad). It now opens full-width like the other pages.
- **Dragging songs was missing in Classico** on the queue (no handles), playlists (only buried in ···) and search (list swipe fought the new look). The queue always shows drag handles; playlists and Preferiti have a clear reorder control; search uses the horizontal drag-to-queue gesture.

### Changed
- **Classic lyrics card** under the player — and under the queue when that panel is open: peek lines, translate affordance and **Mostra testo**, coloured from the cover.
- **Settings in Classico**: black page, flat grey section cards, green icons instead of the multicolour Seaglass tiles; the sheet opens full-width.

## 1.35.2 (2026-11-12)

### Fixed
- **The iPhone and Mac builds of 1.35.1 failed to compile.** The classic full player's layout and the Seaglass one were two different opaque view types in the same `if`; both apps now build again.
- **The classic daily-mix caption had no English (or other) translation**, so packaging the IPA stopped after a successful compile. `Mix %lld · %@` is in every language now.

### Changed
- **Classico on the Mac** (sidebar and player bar). Choosing Classico now restyles the floating sidebar (flat black, green selection, La tua libreria / Brani che ti piacciono) and the bottom player bar (flat elevated capsule, white play button, green shuffle/repeat and progress), instead of leaving Apple Music's glass chrome. The Home's shelf arrows and hover play badges follow the same look.

## 1.35.1 (2026-11-12)

### Changed
- **Classico closer to the common streaming apps** (iPhone and iPad). Pure black pages; Home opens with Tutti / Musica / Podcast pills, an eight-tile quick-access grid with no title, **Continua ad ascoltare** and **Recenti** (with Mostra tutto); Cerca has a white **Cosa vuoi ascoltare?** field, Musica / Podcast cards above Sfoglia tutto, and recent searches with × to clear; La tua libreria has Playlist / Podcast / File locali pills, Recenti + list/grid, and dense rows (Brani che ti piacciono pinned in purple); playlist pages put download / share / ··· beside shuffle and the green play; song ··· opens a bottom sheet of actions instead of the system menu.
- **The profile button opens a classic menu** (name, Profilo, Recenti, Impostazioni e privacy) — not friends' listening or messages, which Seaglass doesn't have.
- **The classic full player**: source in the header, the current lyric under the cover, green check, scrubber with a thumb and remaining time, AirPlay / share / queue, and an **Anteprima del testo** card that opens the lyrics.

## 1.35.0 (2026-11-12)

### Added
- **A second look for the whole app: Classico** (iPhone and iPad). **Settings › Aspetto › Stile dell'interfaccia** now offers **Seaglass** (Liquid Glass, as it was) or **Classico**: black and flat, in green, laid out as the most common streaming apps. The same app, features and pages in both; only how they look changes, and it switches at once.
  - **Tabs along the bottom**: Home, Cerca and La tua libreria, over a fade to black, with the mini player above them in the colours of the cover (song, artist, output, play, and a thin line for where the song is). The settings open from the round profile button at the top of the main pages.
  - **Pages** on near-black with a faint wash of the cover's colour at the top; nearly square covers; flat grey cards and buttons instead of glass.
  - **Home**: the shortcuts as flat grey tiles with the cover against the edge; the moods as solid coloured tiles.
  - **Cerca**: **Sfoglia tutto**, twenty coloured tiles of genres and moods (Pop, Hip-Hop, Rock, Dance, Relax, Concentrazione…); one tap searches it.
  - **La tua libreria**: edge to edge on black, with large square tiles for Preferiti, Download, Cronologia, File locali and Podcast and the number of songs under each name.
  - **Albums and playlists**: the title, the artist and the details on the left under the cover, and the round green play button with shuffle beside it.
  - **The player**: from the cover's colour down to black, a white play button, shuffle and repeat in green with a dot, the favourite as a green tick.
- On the Mac the classic style makes the app dark and green and flattens the pages; the sidebar and the player bar stay as they are.

## 1.34.3 (2026-11-12)

### Fixed
- **Your own songs said "Video non disponibile" and didn't play.** When the app didn't find a song's file at that moment (a folder chosen with the Files picker whose access had to be opened again, a file in iCloud not on the device yet), it didn't treat the song as one of yours and asked YouTube for it, which answered "Video non disponibile": the real cause was hidden and the song could never play. Now your songs never go to YouTube; before one plays, its folder is opened again if needed and the file is read through iOS's file coordination, which brings it down from iCloud or a cloud app (Google Drive, OneDrive…); if it still can't be opened, the message names the file.
- **Songs in iCloud Drive not on the iPhone yet are found.** iCloud keeps a hidden stand-in for them, which the list left out: they are now asked for, Library › File locali says how many are on their way ("Download da iCloud"), and they appear when they arrive. The folders are read the way Apple asks for folders from the Files picker.
- **Songs copied into a folder while Seaglass is open appear.** The folders were read once per launch: now whenever the page opens and when the app comes back.

## 1.34.2 (2026-11-12)

### Fixed
- **A song of your own that AVPlayer wouldn't open ("Video non disponibile") now plays.** iOS reads a file through a system service of its own, which refuses some files that the app itself can read: with no video, no cover, or an unusual container. When that happens, Seaglass decodes the song itself (audio only, in this app, which holds the access to your folder) into a PCM copy in its cache, and plays the copy. If the file can't be decoded either, the message now ends with the numbers of the error (for example `AVFoundationErrorDomain -11828`), so the cause can be told.

## 1.34.1 (2026-11-12)

### Added
- **Seaglass's own Musica folder** (iPhone and iPad). Files shows it as **Sul mio iPhone › Seaglass › Musica**: songs copied there with Files are read by the app with no picker and no permission, and appear in Library › File locali, always the first folder of the list (it can't be removed). It is the way in that doesn't depend on the access the Files picker hands over.
- **Aggiungi file…** in Library › File locali: the Files picker for audio files, which the system copies for the app (no access to where they are is needed); they are moved into the Musica folder and read.

### Changed
- A folder with no songs in it says so ("Nessun brano trovato"), and the page explains the Musica folder.

## 1.34.0 (2026-11-11)

### Changed
- **The playlists' Mix is a Premium feature of its own** (iPhone, iPad and Mac). The transitions designed between the songs of a downloaded playlist (**Mix delle playlist**) now have their own line among what Premium unlocks, in the app and on the account page, and the explanation of Premium opens on it when the Mix is used without Premium. (It was locked together with AutoMix before, and still is where Premium can be bought and there is none.)
- **AutoMix and the playlists' Mix are marked as beta features.** A **Beta** label stands beside their names: in Settings › Riproduzione (the choice of transitions and the AutoMix section), the queue's AutoMix switch, the playlist's Mix buttons and the Mix editor, and the list of what Premium unlocks; and on the account page, the README, the AltStore source and the documentation. On Android, Settings › Riproduzione names it "AutoMix · Beta" (0.4.3).

### Fixed
- **Choosing a folder for the local files did nothing.** In Files' picker, "Apri" didn't answer: the picker of SwiftUI stops working when another one is in the same page (the Library has one, for importing playlists). The folder is now chosen with Files' own picker, and a folder that can't be opened says so instead of staying silent.

## 1.33.0 (2026-11-11)

### Added
- **Your own songs, from a folder on the device** (iPhone, iPad and Mac). **Library › File locali** takes a folder you choose (in Files, iCloud Drive, a USB drive) and lists the MP3, M4A, AAC, FLAC, WAV, AIFF and CAF files in it and its subfolders as songs, with their title, artist, album, length and cover read from their tags (the file's name stands in for a missing title). The songs play from where they are: Seaglass never copies, changes or deletes them, and removing a folder only makes the app forget it. They queue, join the favourites and the playlists, mix with AutoMix, sing along with the karaoke and have lyrics as any song does, and the search shows the ones that match first, under **Sul dispositivo**, with no network. A folder is read again when the page is opened for the first time since the app started and with **Aggiorna**, and only the files that are new or changed are read again. Files that are in iCloud Drive but not downloaded yet have to be downloaded in Files first. These songs stay on the device: they aren't synced to the account, have no YouTube radio, and aren't downloaded or shared.

### Changed
- **The search's history works as the other song lists.** A song in it is a row like any other: swipe it right to add it to the queue, left for the favourites or to take it out of the history, and hold it for its menu. An artist, an album, a playlist or a search in the history are taken out by a swipe left, or held.

## 1.32.0 (2026-11-11)

### Added
- **AutoMix live** (iPhone, iPad and Mac). AutoMix can now mix the next song live, the way a DJ does with two decks, instead of preparing the transition as a file.
  - The next song plays on a second player that is loaded well ahead (15 to 30 seconds before the transition). It starts silently just before the transition, in step with the playing song, and is corrected only while it is still quiet in the mix.
  - During the transition, each song's level, bass, middle, top and filters move as the plan says, by the time of the music itself, so the headphones' or speaker's delay doesn't matter.
  - Each transition is chosen from the two songs' analyses. AutoMix first tries a beat-matched mix over 16 bars on a phrase, then over 8, 4 or 2 bars. If none fits, it tries a filtered fade, then a cut on the beat, then a short fade, and otherwise plays one song after the other. A candidate that would need a speed change of more than 8 %, put beats more than 20 ms apart, sing two voices together, or leave out too much of the song is refused, whatever its score.
  - The next song plays at its own speed and with its own sound from its first note, so nothing changes once the mix is over: for a beat-matched mix it is the song that is ending which takes the new tempo, gliding there over the bars before the mix in steps of at most half a percent a bar, too small to hear. Each step is a fresh player of the song at the next speed, taking over on a downbeat (an 80 ms crossover between two copies of the same music); changing a playing song's speed can be heard (the sound jumps), so a heard player's speed never changes. The next transition is prepared once the mix is over, so the analysis doesn't compete with the two players.
  - If anything isn't ready in time, the transition becomes a plain fade or the mix prepared as a file, as before. If the next song stalls or drifts while both are heard, the effects ramp back out and the song carries on.
  - **Beats from a neural beat tracker.** The bars, phrases and stretches AutoMix mixes on come from Beat This! (JKU Linz, MIT licence), run on the device with Core ML when a song is analysed, as Myspoti's Segue does. Seaglass's own analysis found the tempo but rarely a stretch steady enough to beat-match on real songs, so mixes stopped at a filtered fade.
  - **Mix length:** Breve (up to 8 bars), Normale (up to 16) or Lunga (up to 32, when both songs hold their beat that long), with shorter or longer fades to match.
  - **Automatic equaliser:** bass, mids, highs, filters and an echo on the beat pass from one song to the other; turned off, only the volumes move.
  - **Echo:** in some mixes the outgoing song's last beats are thrown into an echo on its beat, which rings on over the next song.
  - **Where the next song comes in.** It can come in where it really starts, not always at its very beginning: after a quiet intro, on a section start or where it arrives after the mix, up to a minute in (never past a third of it). Up to 30 seconds of its start can be left out this way without counting against the mix; a quiet intro the mix spans, with the song arriving right after it, is still played as a DJ would.
  - Settings shows the last choice and why the more ambitious levels weren't used. **Settings › Riproduzione › Mix dal vivo** turns it off (back to the prepared mixes); its length and equaliser are under it.
- **The mix on the progress bar** (iPhone, iPad, and the full player on a Mac). Less than a minute before the transition into the next song, the player's progress bar shows where it will happen: the live mix, the prepared mix or the crossfade. **Settings › Riproduzione › Segna il mix sulla barra** turns it off.
- **Recent searches with their covers** (iPhone, iPad and Mac). What you pick from the results (a song, an artist, an album, a playlist) is kept in the search's history with its cover, round for an artist; a tap plays the song or opens the page. Searches sent without picking anything stay, with a magnifying glass.

### Changed
- **The "Massima" download quality is called "Opus 160 kbps (~5 MB/min)"** instead of "lossless da Opus": the file keeps YouTube's Opus as it was decoded, and was never lossless audio.
- **The karaoke's voice slider works as Apple Music's Sing** (iPhone and iPad). Dragged down, the voice gets softer all the way and is gone at the bottom; up, it comes back. Its volume follows a loudness curve (half way down is 18 dB softer), so the whole travel is heard, and it moves smoothly while the song plays, without clicks. The karaoke stays on while you drag (at the top the voice is whole); a tap turns it off. The drag no longer gets taken by the lyrics' scrolling.
- **Search results while you type.** The songs show as soon as they arrive, a moment after you stop typing, without waiting for the playlists and artists or for the return key; the previous results stay until then, instead of "no results".

### Fixed
- **The queue's AutoMix and Radio card** had broken corners: its glass was cut by the list's square edges. It is now a translucent card like the songs' rows.
- **No more silence after going back in a song a live mix brought in.** Moved back to before where the mix began, or back to its start during the mix, the song went on without a sound: its mix was still holding it silent there. Its sound now goes back to plain once the mix is over, and a mix still to come starts over from where the song was moved to.
- **Last.fm's lists in the queue** (Top Last.fm, Taste Mix, Riscopri, recognized songs): the next five songs are looked up on YouTube Music ahead, not only when they play, so the queue shows their covers and AutoMix can mix into them instead of saying "Non disponibile per questi brani".
- **Tempo no longer freezes streamed songs.** With Tempo away from 0, a song that wasn't downloaded could stop loading for good, even after resetting Tempo: YouTube's stream comes in at about the song's own speed, slower than a sped-up song plays. Now the song's copy on the device takes over as soon as it is there. A song that stays stuck for 8 seconds gets a fresh stream, once, and then plays with what has arrived. Measuring the BPM no longer competes with playback.

### What still has to be checked
- AutoMix live was listened to on an iPhone and on a Mac; AirPlay's timing and the tuning on more genres still need listening. The automatic checks run on songs made for them, on the build Mac.

## 1.31.4 (2026-11-10)

### Fixed
- **Mac: a bigger sidebar.** Its names, symbols and playlist covers are larger and easier to see, with more room between them.
- **Mac: the sidebar's top.** No line runs under the window's buttons any more, and the list doesn't scroll under them.
- **Mac: the Home follows the colours of the song playing**, as the other pages do.
- **Mac: the volume slider drags smoothly.** Each step of a drag saved the volume, and every save woke what watches the preferences; it is now saved once the slider stops.

## 1.31.3 (2026-11-10)

### Fixed
- **Mac: the sidebar is Liquid Glass**, as Apple Music's on macOS 26: a glass panel floating inside the window, tinted by the theme's colour, with the window's buttons on it, the library and the playlists in sections that fold, and Settings at its foot. The system's sidebar was opaque in Seaglass.
- **Mac: the zoom works.** It now makes the whole window bigger or smaller, text, buttons, covers and spacing together, as Spotify's zoom does; before, it changed nothing. It applies at once, from **Settings › Appearance › Zoom** or with ⌘+, ⌘− and ⌘0.

## 1.31.2 (2026-11-10)

### Added
- **iPhone and iPad: karaoke as Apple Music's Sing.** With the lyrics open, a slider beside them sets how much of the voice is left: down takes it away, up brings it back. A tap turns the karaoke on (without the voice) or off, and holding it offers the voice alone. It replaces the karaoke button under the player for songs; podcasts keep their speed there.
- **Mac: zoom.** **Settings › Appearance › Zoom** makes text, and the controls sized with it, smaller or larger, from 75 % to 150 %, as Spotify's zoom does. **View › Zoom In** (⌘+), **Zoom Out** (⌘−) and **Actual Size** (⌘0) change it too.

### Changed
- **Mac: the system's sidebar, in Liquid Glass**, with search at the top, Home, the library (Library, Favourites, History, Downloads, Podcasts), each playlist with its cover, and Settings.
- **Mac: a larger player bar**, as in Apple Music, floating in glass at the bottom of every page, playlists opened from the library included, with the page scrolling under it.

### Fixed
- **Tempo shows the song's BPM again** (iPhone, iPad and Mac). It showed it only for songs on a perfectly steady beat, which left about half of real songs (played freely, live, swung) without a number though their tempo was measured right. Now any song whose beat is followed shows its BPM.
- **Mac: the volume slider no longer drags the window.** Dragging the slider moved the whole window at times: the window now moves only by its title bar, and the slider is the Mac's own.
- **Mac: AirPlay's list opens by its button.** It opened far up and to the left of it.
- **Mac: the player bar inside playlists.** A playlist opened from the library hid the player bar.

## 1.30.1 (2026-11-10)

### Fixed
- **Mac: the account stays signed in.** After signing in, the Mac's keychain refused to keep the session, so Settings › Account showed no name, email or plan and nothing synced. The session is now kept in the Mac's login keychain, and the account shows and syncs as on iPhone. Last.fm's sign-in on Mac had the same problem and is fixed too.
- **Mac: the player bar is Liquid Glass again**, floating at the bottom of the page as in Apple Music, with the page scrolling under it. The sidebar keeps the playlists' covers.
- **Mac: Install and restart closes everything.** Every open sheet and alert closes before Seaglass quits to install the update; with one still open, the app used to stay as it was instead of restarting.

## 1.30.0 (2026-11-10)

### Added
- **Seaglass account** (iPhone, iPad and Mac). **Settings › Account** signs in to a Seaglass account, or creates one, through its web page. Favourites, playlists (their names and songs), the listening history and listening preferences (audio quality, transitions, lyrics, appearance) are then the same on every device signed in: what one device adds or removes, the others do too, and when two devices change the same playlist both changes are kept. Downloads, playlist covers and Mixes stay on each device; signing out keeps the library on the device. As on Spotify, the app only shows the account (name, email, plan, last sync): the name, the password, the subscription and deleting the account are on the account page, which **Manage account** opens already signed in. New passwords need at least 8 characters, one of them special; the page shows how strong a password is as it's typed, and whether the two match.
- **Seaglass Premium**, a subscription on Patreon linked on the account page. Premium unlocks AutoMix (and playlists' Mixes), importing playlists from links (Spotify, Apple Music, YouTube), song recognition, lyrics translation, AI karaoke and Tempo; without it they show what Premium is and lead to the account page, as Spotify's app does, and AutoMix's transitions become crossfades. Listening, the library, crossfades, downloads and importing playlists from files stay free. Premium is checked when the app opens and keeps working offline for 30 days.

- **Help and a forgotten password.** The account page emails a six-digit code to choose a new password, and **Settings › Account › Write to support** writes to Seaglass's support by email.

The account and Premium are available in builds that know the account service (see `server/account/README.md`); where Premium can't be bought there (no Patreon set up), its features stay unlocked. The Android app has no accounts yet, and its features are unchanged.

## 1.29.1 (2026-11-09)

### Fixed
- **A recognized song's radio.** Playing a song found by recognition now fills the queue with its radio of similar songs, as any song does. A song known only by its title and artist (recognized, or from Last.fm) had no radio until it was found on YouTube Music, so the queue stayed empty.
- **The queue's layout when it's empty.** Its "The queue is empty" message sits below the header. In the iPhone's short panel it used to cover the header and the Shuffle button.
- **Mac: recognizing a song more than once.** After the first time, especially with a song playing, recognition stopped as soon as it started: switching to the microphone changes the audio output, and that counted as losing the microphone. Now only the microphone really going away stops it.

### Added
- **Settings › Audio › Volume in the player** (iPhone and iPad) shows or hides the volume bar under the player's controls. A Mac's player always has its volume.

## 1.29.0 (2026-11-09)

### Added
- **Recognize a song on iPhone, iPad and Mac.** The button in Home and Search opens an animated listening panel. With microphone permission, Seaglass records a short sample, computes an audio fingerprint on the device and looks it up through Shazam's community endpoint, without API keys or paid services. The result shows the cover and song metadata, with actions to play, favorite, download or add it to an existing playlist. Recording stops on cancellation, closing the panel, backgrounding or an interruption. This is an unofficial integration; service errors and rate limits stop the request without automatic retries.

### Changed
- **Mac: a larger player that follows the window.** The cover and controls use the available space, and lyrics and queue text scale with the panel. The sidebar shows each playlist's artwork.
- **Mac: Seaglass's own volume.** The sliders control only this app, including AutoMix, crossfades and karaoke, keep their level between launches, and work with HDMI and USB outputs too.
- **Mac: visible, cancellable update downloads.** A progress bar shows the transfer, with an option to cancel. Seaglass checks and prepares the update automatically, then asks before restarting. Choosing later keeps it ready to install when the app quits. Restarting exits the whole app, including its menu bar and background playback.

### Fixed
- **Mac: the player closes reliably.** Its close button sits below the titlebar, away from the window controls, and dismisses the player even if Catalyst drops an animation completion.

The player layout, volume and updater changes apply to Mac; song recognition is shared with iPhone and iPad.

## 1.28.1 (2026-11-09)

### Fixed
- **Mac: the space bar plays or pauses** anywhere in Seaglass, as in Apple Music, not only in the player. While you type (search, a playlist's name), it's a space.
- **Mac: the volume bar works**, in the player and in the player bar. A click sets the volume and a drag follows the pointer: the system's slider lost its drags to the glass around it. An output with no overall volume has each of its channels set instead.

## 1.28.0 (2026-11-09)

### Changed
- **Mac: laid out as Apple Music.**
  - **Sidebar:** Search at the top with the Home and Settings, then the library (Library, Favorites, History, Downloads, Podcasts) and every one of your playlists.
  - **Player bar:** along the bottom of the window, as Apple Music's. It has shuffle, back, play, forward and repeat, the song with its progress (a click opens the player), the lyrics, the queue, AirPlay and the volume.
  - **Player:** the cover, the song and its controls are in the middle, with "Artist — Album", the favorite button and the ⋯ menu. The rest sits in glass at the corners: closing at the top left; AirPlay and the volume at the top right; karaoke, tempo, lyrics and queue at the bottom right. The lyrics and the queue open beside the player.
  - **Home:** on the window's own background.
- **Mac: the queue as on the iPhone**, from the player bar or the player: automatic radio (∞) carries on with similar songs once the queue ends, AutoMix, and shuffle over the whole playlist.

Nothing changes on iPhone and iPad.

## 1.27.0 (2026-11-09)

### Added
- **Volume bar in the player**, under the controls, as in Apple Music. On iPhone and iPad it's the system's volume and follows the buttons. On a Mac it's the volume of the sound output, the same as in the menu bar, and follows the keyboard's keys. It's dimmed for an output with no volume to set.
- **Mac: Seaglass in the menu bar.** Its note sits in the menu bar while the app is open, even with the window closed, so you can see it's still there. Its menu shows the song playing, with play or pause, next and previous, opening the window again, and quitting.
- **Mac: automatic updates.** A new version downloads and installs by itself, with no zip to open and no "Open Anyway". It installs right away if nothing is playing, otherwise when you quit Seaglass, and Seaglass opens again on the new version. Settings › Updates can also install it now ("Install and relaunch"), or only tell you about it. Before installing, the download is checked against GitHub's (size and SHA-256), and the app inside must be Seaglass, at that version, with a valid signature. Seaglass must be in the Applications folder to update itself. This first time, 1.27.0 still has to be downloaded by hand.

### Changed
- **The tempo's BPM shows sooner.** With the tempo changed, each song's BPM is measured as it starts, so it's there when the tempo panel opens. It's measured from the file already playing, instead of downloading the song again, and ahead of other work. While it's measured, the panel shows a spinner.

## 1.26.1 (2026-11-09)

### Fixed
- **Mac: the music keeps playing with the window closed**, as with Apple Music: closing the window no longer quits Seaglass. It stays open in the Dock and the menu bar, its Dock icon opens the window again, and ⌘Q quits it. With the window closed or minimised it also goes on preparing what comes next (AutoMix's mixes, the karaoke, the songs' best quality), as with it open.
- **Mac: the player's corners** match the window's. They were rounded as an iPhone's screen, more than a Mac window, and left the app showing at the corners.

### Changed
- **Mac: the Home is laid out as Apple Music's**: big cards for the daily mixes, with the title on the cover's own colours; square covers for the songs played lately and the quick access; the moods as coloured cards; and rows that scroll a page at a time with the arrows at their ends, under the pointer. A play button shows on the cover under the pointer.

Nothing changes on iPhone and iPad.

## 1.26.0 (2026-11-09)

### Added
- **Seaglass for Mac**, for Macs with Apple silicon (M1 or later) and macOS 26 Tahoe or later: the same app as on the iPad, with its Liquid Glass design, in a window of its own, with every feature: AutoMix, the tempo fader and key lock, the AI karaoke, the equalizer, lyrics and their translation, downloads, podcasts, Last.fm, playlists and the library. The keyboard's media keys and Now Playing in Control Center control the music; ⌘→ and ⌘← skip, and the space bar plays or pauses in the player. Download `Seaglass-mac.zip` from the release, open it and drag Seaglass to Applications; the first time, allow it in System Settings › Privacy & Security ("Open Anyway"), since it isn't signed by an Apple developer account. On a Mac, updates download in the browser, and Last.fm is connected in the browser too.

## 1.25.2 (2026-11-09)

### Fixed
- **Shuffle takes the whole playlist.** A song chosen near the end of a playlist, and shuffle turned on afterwards, shuffled only the few songs after it: shuffle now brings back every song of the queue not played yet, those before it too, as Spotify and Apple Music do. (A song chosen with shuffle already on was played with all the others shuffled after it, and still is.)

## 1.25.1 (2026-11-09)

### Fixed
- **The lock screen's time follows the song.** On iOS 27 the lock screen and the Dynamic Island move the song's position on by themselves at normal speed: with the tempo changed it ran ahead of the song, and after some moves (a new song, a jump) it could stay well off it. The app now checks it while the song plays and sends the position again as soon as it strays by more than three quarters of a second.

## 1.25.0 (2026-11-08)

### Added
- **Tempo fader**, laid out as in a DJ app (djay Pro's): the metronome button in the player opens an upright fader with notches that makes songs up to 15% faster or slower (up for slower, down for faster, as on a turntable), with − and + to nudge by 0.1% and the dot beside it to go back to 0. Above it, the song's tempo in BPM once AutoMix's analysis has measured it, and the change in percent, whose arrow sets the fader's range: ±8%, ±15%, ±25% or ±50%. The tempo stays for every song until it's reset; podcasts keep their own speed.
- **Key lock**, the note beside the fader: on (the default), voices keep their pitch at any tempo; off, the pitch moves with the tempo as on a turntable, higher when faster and lower when slower.
- While the tempo is changed, AutoMix and the crossfade pause and songs follow each other without a mix; at 0 they come back.

### Fixed
- **Songs added to the queue play next.** "Add to queue" put a song at the very end, after the rest of the album, playlist or radio: it now goes right after the song playing and after the songs added before it, in the order they were added, as in Spotify's queue ("Play next" still puts it first). Shuffle leaves the added songs where they are.

## 1.24.0 (2026-11-04)

### Added
- **Nine more languages.** Seaglass is now also in French, Spanish, German, Portuguese, Chinese (Simplified), Japanese, Russian, Turkish and Arabic, besides English and Italian. It follows the device's language; Settings → Language changes it for Seaglass only. In Arabic the app reads right to left, while the player's timeline, its controls, the equalizer and the Mix editor keep running left to right, as in Apple's apps.

### Changed
- **Simpler Settings.** A short list of topics, each opening its own page: Audio, Playback, Lyrics, Appearance, Language, Last.fm, Storage, Updates and About. Each page keeps one line of explanation at most; the long notes are gone. The technical details (crash reports, start times, the last AutoMix choice, the karaoke model) moved to About → Diagnostics, and the saved karaoke tracks to Storage.
- Lyrics translation defaults to the device's language for Portuguese and Chinese too.

### For development
- The localization check covers every language: each needs exactly the English keys, with the same format specifiers. CI also takes screenshots in Arabic, Japanese and German.

## 1.23.1 (2026-11-03)

### Changed
- **ProMotion on iPhone.** On iPhones with a 120 Hz display, the app's own animations (the player card opening and closing, the lyrics and queue panels, the other transitions) can now run at up to 120 Hz, not only scrolling. An iPad Pro already used it. The display still slows down when nothing moves.

## 1.23.0 (2026-11-03)

### Added
- **Seaglass on iPad.** The app is now universal: the same IPA installs on iPhone and iPad (iPadOS 26 or later), as the same app with its own library on each device. On an iPad it turns to every orientation and opens in resizable windows.
  - Tabs at the top that can become a sidebar, as in the Music app.
  - The player keeps an iPhone's proportions, centred; in landscape, the lyrics (or an episode's chapters) and the queue open beside the cover instead of in its place.
  - Home shows three shortcuts and four moods to a row; album, playlist and podcast pages keep a readable width.
  - With a keyboard: ⌘→ and ⌘← skip songs, and in the player the space bar plays or pauses.

### For development
- CI also takes screenshots on a 13-inch iPad Pro, in portrait and landscape.

## 1.22.2 (2026-11-01)

### Fixed
- **The app icon showed only its top half.** The icon file of 1.22.1 (and the disc of 1.21.1) was damaged when it was saved: past its first 448 rows a block of the image was missing, so iOS, AltStore and GitHub drew the top of the note and nothing below. The icon is rebuilt whole from the same artwork (the note of the README's banner, placed and lit as in the original), and every build now checks that the repository's images are intact.

## 1.22.1 (2026-11-01)

### Changed
- A redesigned musical-note app icon and matching GitHub and AltStore artwork.

## 1.22.0 (2026-11-01)

### Added
- **Podcasts**, from YouTube Music's catalogue, in Library → Podcast:
  - **Continue listening**: the episodes you've started, with how much is left. Each episode starts again from where you stopped (a few seconds earlier), and one you finish is marked as played.
  - **Following**: follow a show from its page; the shows you follow are kept on the iPhone, no account needed.
  - YouTube Music's suggestions, shows **by topic**, and a search for shows and single episodes. Podcasts also appear in the main search, after albums.
  - A show's page lists its episodes, newest first, loading older ones as you scroll; a show's description, "Resume" or "Latest episode", and "Follow".
- **In the player, for an episode**: back 15 seconds and forward 30 seconds (also on the Lock Screen), a speed from 0.5× to 2× (kept between episodes; songs always play at 1×), and, in place of the lyrics, the episode's **chapters** (from the timestamps in its description; tap one to jump there) and its description with working links.
- Episodes can be queued, downloaded, shared and marked as played or unplayed from their menu.

### Changed
- Episodes stay out of AutoMix, crossfades, karaoke, Last.fm scrobbling, the listening history and the recommendations, and no radio of songs starts after an episode ends. The exact length of an episode is fetched when it starts (the lists round it to the minute).

## 1.21.1 (2026-10-31)

### Changed
- A new iridescent disc app icon and matching artwork for the GitHub page and AltStore source.

## 1.21.0 (2026-10-29)

### Improved
- **Playlist import.** The app keeps a report of songs it couldn't match, searches that failed, unavailable entries and duplicates. Open the report after importing or from the playlist later, and choose a suggested YouTube Music recording for a missing song. A chosen alternative is placed near its original neighbors.
- **Long Spotify playlists.** Public Spotify links may expose only their first 100 entries; the app now warns when the list may be incomplete. To import a longer list, choose a Spotify account-data playlist JSON file or a CSV containing song titles and artists in Library → Import playlist from file. The file is read on the device; song searches still use YouTube Music.
- Matching tries a second search when needed and checks the title, artist, duration and recognizable versions such as live and remix before adding a result automatically.

## 1.20.0 (2026-10-29)

### Improved
- **AutoMix: more beat-matched transitions.** The planner now gives a safe mix in time priority when its quality is close to the best alternative. It can bring songs with a wider difference in tempo together, changing each song's speed gradually while keeping its pitch, and can use a steady part of a song even when its overall beat grid is less reliable. It still avoids forcing incompatible or unsteady rhythms and excessive vocal overlap.
- After a beat-matched mix, the incoming song spends a little longer at its original tempo before playback returns to the original file. The return point is matched over a longer stretch when the usual comparison is unclear.

## 1.19.1 (2026-10-29)

### Changed
- **AutoMix audio.** Restores the playback handover used in 1.15: the mix fades in immediately and the outgoing player fades out with its volume. When the equalizer is off, the mix no longer has an audio-processing tap solely for the handover. This addresses a possible cause of silence on iPhone; it still needs listening on the affected device. A brief volume dip at the change of players may return.
- Checks the beginning and end of the saved mix against the renderer's output. If either loses nearly all its sound, the app uses a simple crossfade instead of handing over to a damaged mix.

## 1.19.0 (2026-10-29)

### Improved
- **AutoMix volume and bass.** The bass now passes between the songs more smoothly, and the planner estimates the sound of its filters using the songs' measured spectrum, including deep bass and high frequencies. Its level controls release earlier where they are no longer needed, reducing unnecessary dips.
- **Short transitions.** A brief gapless or sequential transition fades the two songs through the crossing rather than starting both at full volume. Harmonically incompatible songs are given more weight when choosing a transition.
- The song analysis is refreshed once to use the new measurements. Settings → Diagnostics records the latest AutoMix level checks.

### For development
- AutoMix checks cover partial loudness windows, the full-spectrum estimate, the bass swap, short transitions and equalizer settings. The iOS build and the real-song render workflow passed. Some real-song estimates still differ from the rendered level, so the result should also be checked by listening on an iPhone.

## 1.18.2 (2026-10-28)

### Fixed
- **No sound during AutoMix's mixes in 1.18.1.** 1.18.1 saved the rendered mix as 32-bit floating point (to keep the songs' peaks over full scale), and on the iPhone the mix was heard as silence: from the handover to where the next song carries on by itself, nothing. The mix is saved as 16-bit again, with the limiter of 1.18.0, as up to 1.18.0 (measured on real songs, it takes over within 0.06 dB of the song's level). The shorter, quieter crossing of 1.18.1 stays. The render check now makes sure the mix stays 16-bit.

## 1.18.1 (2026-10-28)

### Fixed
- **AutoMix: the volume dipping for a moment as the mix takes over.** At the handover the song and the mix (which starts as a copy of it) crossed over a quarter of a second, each in its own player. Two players are never on the very same sample, and the same music a few milliseconds apart, half and half, partly cancels out: on 8 pairs of real songs, with the players 1, 2 or 5 ms apart, the volume dipped for a moment by about 2 dB, up to 6.4. They now cross over 40 ms, at the quietest moment of the mix's first second (between the beats rather than on a kick): about 0.3 dB, at most 0.9 (the quietest tenth of a second against the song's). Songs that fade out with the player's volume (Dolby, or one started before AutoMix was turned on) still cross over a quarter of a second, as their timing is looser.

### Changed
- The mix's limiter now works only where both songs play together, and the mix is saved as floating point: where one song plays alone the mix is exactly that song, its peaks included. Measured on 8 pairs of real songs, at full volume and 6 dB down, the mix takes over within 0.06 dB of the song and hands the next one back within 0.01 dB.
- Settings → Informazioni → "Ultima scelta AutoMix" also shows the "Volume uniforme" of the two songs (how much each is turned down), and "Ultimo passaggio AutoMix" still shows how far apart the two players started ("scarto"): if a jump in volume is still heard at a transition, those two say where it comes from.

## 1.18.0 (2026-10-28)

### Changed
- **Onda is now Seaglass.** A new name, in English: sea glass is glass smoothed by the waves. It is the same app: it installs over Onda and keeps your library, downloads, playlists, Mixes and settings (its identifier and data are unchanged). In the Files app its folder is now called Seaglass, and the IPA is `Seaglass.ipa`.
- **Search: songs first.** Results start with the songs (the first six; "Mostra tutti i brani" shows the rest), then playlists, then artists and albums. When what you type is an artist's name (give or take capitals, accents, spaces and punctuation: "ac dc" is AC/DC), that artist comes first.
- **AutoMix up to 40 seconds from the ends.** It can now finish the mix up to 40 seconds before the end of the song playing (leaving its outro out) and start the next song up to 40 seconds in (leaving its intro out). These are weighed with the others, on phrases where a section starts, and chosen when they sound better: a quieter or longer ending, a long intro. Leaving loud music out still costs a little, and leaving words out a lot.
- Two songs at full together for long now costs too (two whole arrangements at once), so a long mix brings the next song's main part in as the first one leaves; and the next song's voice is kept from coming in over the first one while that is still up.
- Phrases are counted from the start of each section (where the harmony and the loudness change), so an intro of odd length doesn't shift them.
- Choosing among the candidates (now up to about 1,700 for two four-minute songs) runs away from the main thread.

### Added
- **Mix from the playlist's page.** Under "Riproduci" and "Casuale", "Attiva il Mix" turns the playlist's Mix on (or off) in one tap, and "Transizioni" opens its transitions. With the Mix on, every song of the playlist is mixed into the next when you listen to it, even with AutoMix off: with the transitions you designed, and with AutoMix's choice for the others.
- **Reorder a playlist's songs.** "Riordina i brani" in the playlist's ··· menu shows a handle on each song: drag it up or down (or tap the red button to remove it), then "Fine". Holding a song opens its menu, which is why dragging it didn't work.
- **Playlists in search**, from YouTube Music's playlist search, in a row after the songs.

### Fixed
- **Artists in search didn't open.** Tapping an artist (or an album) in the search results could do nothing: the tap that saves the search to "Ricerche recenti" could keep the link from opening. Results are now buttons that save the search and open the page. And an artist page opened from a song whose channel isn't an artist's page now looks the artist up by name instead of failing.
- **AutoMix: kicks on kicks when both songs change tempo.** Time stretching moves high, short sounds (hi-hats) differently from low ones, more so when both songs are stretched (each by a few per cent, meeting halfway): the mix lined up all onsets and could leave the kick drums some 18 ms apart. It now lines up the low ones (kick and bass) as a DJ does, within 80 ms either way, and all onsets only when the low ones don't line up clearly.
- **Playlist Mixes that didn't play:**
  - The Mix could only be turned on once every song of the playlist was downloaded: with a single song missing, the switch stayed grey. Now it turns on for any playlist; songs not downloaded are mixed as AutoMix mixes them, from the copy streamed anyway. Designing a transition still needs its two songs downloaded (they are analysed from their files), and only those transitions are greyed out.
  - After the app was closed and opened again, the queue came back without knowing which playlist it was playing, so its Mix no longer played. The queue now remembers it.
  - In 1.17.0, two songs of the same album one after the other in a playlist were played as on the album, without mixing. That now happens only when an album is played in order, not in a playlist.

## 1.17.0 (2026-10-28)

### Changed
- **AutoMix chooses each transition instead of taking the longest that fits.** Up to 1.16 it always tried 16, then 8, then 4 bars of beat-matched mix, with both songs' tempos meeting halfway up to 30 % apart. Now, for each pair of songs, it builds many candidates and weighs them, without rendering any, from what it knows of the two songs where they would actually play together:
  - the candidates: beats matched over 2, 4, 8 or 16 bars (at the tempo of the song playing, of the next one, or meeting between), crossfades of 2 to 12 seconds at the songs' own tempos, the next song coming in during a fade-out, the next song starting as this one's sound ends (the silence left out), or one after the other with a short breath;
  - what each costs: beats that drift off the grid in that stretch (live and freely played songs), two beats heard together without being matched, keys that clash (the more the longer and the more melodic the overlap), two voices singing at once, a phrase faded or cut, the next song's first words buried or left out, jumps and holes in the loudness, how much the tempo changes and whether a voice is heard meanwhile, a mix that doesn't start or end on a phrase, and loud music of either song left out;
  - a long transition is played only when it is better: every risk grows with the overlap, and a length other than eight bars (or four seconds for a crossfade) costs a little, so that equally good candidates don't simply default to the longest or the shortest. When nothing is good enough, a three-second crossfade.
- **Voices.** Before choosing, AutoMix looks for where the two songs are sung near where they meet (the last minute of the song playing, the first 45 seconds of the next) with the karaoke's vocal model, which is trained on singing in music. On 40 Creative Commons songs with every sung word timed by hand, it agreed with the timed phrases 91 % of the time (precision 0.93, recall 0.92); it found where each song's first words start within a quarter of a second in 80 % of the songs (median 0.12 s) and where the last phrase ends within a second in 80 % (median 0.4 s). So a song that ends its phrase lets the next one's instrumental bars come in under its end, the next voice arriving after it has gone; two songs sung right up to the junction aren't laid over each other. Each stretch is measured once per song and kept. It needs the energy for it (not in Low Power Mode or with a hot iPhone) and the time (it gives up a minute and a half before the song's end); without it AutoMix plans as if voices could be anywhere, which keeps overlaps short.
- **Tempo.** Each song's tempo changes by 5 % at most (it was up to 15 %); further apart, the songs are crossfaded at their own tempos. The song whose voice is heard keeps its tempo and the other adapts to it; with no voice on either side they meet halfway.
- **Volumes.** Crossfades are equal-power over the same stretch: until now the next song was at full volume half way through while the first was still at 71 %, 1.76 dB louder than either. Where both songs play at full, their levels (measured in the analysis, with "Volume uniforme") hold them down so that together they are never louder than the louder alone, the song leaving only going down and the next only up, so neither pumps and the limiter has less to do.
- **Bass and filters.** The bass passes from one song to the other, gradually over a bar, only when both are carried by it; the song leaving thins out with a high-pass only when it is. Acoustic songs are no longer cut.
- **Albums.** Two songs that follow each other on their album, played in order without shuffle, are played as the album has them: the first to its last sample, the next from its first, nothing faded or left out.
- Settings → Diagnostica shows the last choice: the candidate played with its cost and main problems, how many were weighed, whether the voices were measured, and why the best of the other kinds weren't chosen.
- Playlist Mixes are unchanged: they still start from the timing of up to 1.16.
- The analyses are made again (version 2): they now also hold each beat's share of bass, how far each beat's onset is from the grid, and each bar's harmony.

### Measured on real songs
Eight pairs of Creative Commons songs (dance, sung pop, rap, acoustic, tempos far apart, rock, reggae and one more), rendered as 1.16 did and as now from the same files, and compared with their hand-timed lyrics (not with the voice detection):
- two voices heard at once: 8.1 s over the eight pairs with 1.16 (6.6 s in the dance pair), none now;
- the first song's words faded or left out: 14.8 s with 1.16, 7.8 s now (more in one pair, the acoustic one: 2.2 s against none);
- the next song's first words under 70 % or left out: 2.2 s with 1.16, none now.
The excerpts (X and Y in random order, for blind listening) are in the "AutoMix on real songs" workflow's artifact.

### What still has to be checked
- How it sounds: the choices follow measurable criteria, checked on test songs and on Creative Commons songs, but their weights are a starting point to tune by listening. No comparison with Apple Music has been made: its transitions can't be rendered outside an iPhone.
- The voice detection's time on an iPhone (on the build Mac it takes about 1 s per 5.8 s of music, about 20 s for a pair of songs) and how often it can't finish before the mix is due.
- Live recordings: none in the test songs. And the timed lyrics leave out backing vocals and "ooh"s, so the figures above count those as no voice.

### For development
- `Tools/AutoMixCheck` checks the choice on songs made for it, with voices given: beats matched only within 5 % per song; no two voices together when both songs are sung at the junction; the next song's instrumental bars under the end of a phrase and its words after it; the sung song's tempo kept; clashing keys kept short; no bass cut for a song light on bass; a fade-out mixed into; a long intro skipped; an album as it is; the curves never pumping, never louder together than the louder alone; the plan of up to 1.16 unchanged.
- `Tools/AutoMixRenderCheck` renders beat-matched mixes within the new tempo limit and a crossfade, and checks the voice detection's arithmetic with a stand-in for the model.
- `Tools/AutoMixRealMusic` and the "AutoMix on real songs" workflow try it on the Creative Commons songs of [JamendoLyrics](https://github.com/f90/jamendolyrics) whose licence allows derivative works: the voice detection against the timed lyrics, and representative pairs (dance, sung pop, rap, acoustic, tempos far apart, rock, reggae) rendered as 1.16 did and as now, from the same files at the same gains, as X and Y for blind listening, with a report of the choices and of the loudness.

## 1.16.0 (2026-10-28)

### Added
- **Opus from the first note.** At "Massima" (for videos without Dolby or AAC 256) and "Media", a song no longer starts in AAC with Opus only from the next listen or seek. Onda downloads the WebM in pieces, takes the Opus packets out of each piece as it arrives, decodes them on the iPhone with Apple's decoder and plays them right away while the rest comes in. The song is an ordinary player item, so seeks, AutoMix, the equalizer, the lock screen and Control Center work as before. The first half second of audio is in the first ~9 KB of the file.
  - The next song in the queue, or the one you are about to tap, has its first ~8 seconds ready: 128 KB downloaded and decoded, only on Wi-Fi that isn't metered, as for AAC until now. The rest downloads when it plays. Whole playlists are never downloaded ahead.
  - When the whole song is in, its decoded audio stays as the song's cached file: seeks, karaoke and the next listen use it.
  - With AutoMix the song after a mix plays Opus too (it was the AAC copy).
  - AAC plays instead only when Opus can't, and the reason is written next to the format: a song over 20 minutes, Low Power Mode or a hot iPhone, or a stream that fails (AAC then carries on from where the song is). "Opus dal primo suono" in Settings → Audio turns it off, back to the old way.
- **Settings → Diagnostica** shows start times by how the song started (Opus prepared, Opus with its link ready, Opus from the internet, and the AAC ways). For the last start it also shows when Opus's first byte and first decoded audio arrived and when the first audio went through the audio processing. The last fallback to AAC is listed with its reason.

### For development
- `Tools/OpusStreamCheck` (CI) encodes a test signal with Apple's Opus encoder into a WebM like YouTube's and checks:
  - the progressive parser finds the whole-file packets for pieces of 1 byte to 1 MB;
  - the PCM decoded piece by piece is the PCM of the whole-file Apple Lossless conversion;
  - the first audio's timing, and prepared and cancelled streams;
  - AVFoundation opens, plays and seeks the stream through the resource loader while the data is still arriving. Before it plays, AVFoundation reads the file's last block: the stream answers it at once with silence after the song (never heard, since the item stops at the song's end), so it doesn't wait for the whole song to be decoded.
- `Tools/OpusStartupProbe` (a live CI step that never blocks the build; also runs on a Mac) times each way of starting, from the "tap": a new song (links, then AAC or Opus), AAC and Opus with their link known, AAC and Opus prepared, and the whole-file Opus of up to 1.15. It also times a seek far ahead right after the start.
- `Tools/StartupMetricsCheck` checks the timings by source, the Opus steps and the fallbacks.

## 1.15.1 (2026-10-28)

### Fixed
- **AutoMix: no more cut where the mix takes over, also with AirPods.** In 1.15.0 the playing song faded out with the player's volume, which acts on the sound as it is made: with AirPods, which play it about a fifth of a second later, the song was still at full volume while the mix came in, and was then stopped while still loud, which was heard as a cut. Nothing checked either that the mix had really started: had it started late, the song would have gone quiet anyway. Now:
  - The mix starts silent, on the exact moment of the song. A moment later Onda checks that it is playing, in step with the song; only then, about half a second in (where the mix is still the song alone), the song fades out as the mix fades in. (Over AirPlay, where the sound is heard about two seconds later, there is no time to look: the two cross where the mix starts.) A mix that didn't get ready, didn't start or isn't in step is dropped before it is ever heard, and the song ends with a plain crossfade.
  - The song fades out inside its own audio processing, over the very quarter of a second of music the mix fades in on, so the two always add up to the song: on the iPhone's speaker, AirPods, Bluetooth or AirPlay, and however busy the iPhone is while the screen moves to the next song. The song stops only once its fade has been heard.
  - The mix is made from the very audio that plays: the song's file, or a copy of the same stream. At "Massima" it could be made from the song's decoded Opus (or its AAC 256) while the AAC stream was playing: encoded differently, its music landed some milliseconds off.
  - The mix is made at the volume the song plays with ("Volume uniforme"), and made again if that changes or the song moves to another file.
  - A song that started before AutoMix was turned on (and Dolby Digital Plus) still fades with the player's volume, now set ahead by the time the sound takes to be heard.
- Settings → Informazioni shows the last AutoMix handover: whether the mix started and how far off, the output's latency and how the song faded out, or why it fell back to a crossfade.

### For development
- `Tools/AutoMixRenderCheck` plays the handover as the player makes it: the mix silent at first, then the song through the fade in buffers of uneven sizes while the mix fades in (as loud as the song before, during and after the fade, never a gap), the fade exact, set only ahead of the music and refused when it comes too late. It can't play the two players on an iPhone: that is what the line in Settings is for.

## 1.15.0 (2026-10-28)

### Added
- **Mix: 2, 4, 8 or 16 bars, like Spotify's.** Under the waveforms a "16 barre" button opens the choice of how many bars the two songs play together (the ones the songs are too short for are greyed out). The box over the waveforms always stands for those bars.
- **Mix: lines drawn by hand.** "Personalizza" (under the waveforms, or at the top of each part's options) shows the points of the Volume, EQ, Filtra or Effetti lines over the songs: drag a point to move it, tap a line to add one, tap a point to remove it; "Ripristina" goes back to the option's shape. The ends where a song plays on its own stay fixed, so a mix always starts and ends as the songs sound, and any jump drawn is smoothed over 50 ms so it never clicks.
  - The filter line works like a DJ's filter knob: open in the middle, a high-pass when it goes up, a low-pass when it goes down, on either song.
  - The effect line is how much of the song leaving goes into its reverb or echo.
  - Choosing an option again replaces the lines drawn for that part.
- The box shows the beats of the song leaving, a stronger line at each bar.
- **Swipes on songs, like Spotify's.** Swipe a song to the right to add it to the queue, to the left to add it to your favourites; a note at the bottom of the screen says so, and tapping it ("Cambia") opens the playlists to put the song in instead. In lists you could remove songs from (a playlist, favourites, downloads, the queue), "Rimuovi" sits next to the heart. On album and artist pages the row itself slides under the finger, showing what letting go will do.

### Fixed
- **AutoMix: no more cut when the mix takes over.** The playing song and the mix are two players, and two players never start on exactly the same sample: switched at once, the change was heard as a cut. Now the two (which play the same music at that moment) overlap for a quarter of a second, one fading out as the other fades in.
- **Taking off your AirPods pauses the music.** Onda only paused when iOS gave "device unavailable" as the reason for the change, with the AirPods among a few known kinds of output; now it pauses whenever the sound moves from headphones, AirPods, a Bluetooth or AirPlay speaker or the car to the iPhone itself, whatever reason iOS gives, waiting a moment when the route is still changing. Settings → Informazioni shows the last change of output and what Onda did.
- **Mix editor: dragging a song no longer shrinks the waveforms.** Dragging the lower song used to change the length of the mix, so the whole picture zoomed out and in under the finger. Now dragging a song slides it under the box, which keeps its length: the upper song changes where it leaves, the lower one where it comes in (it can skip its first bars), in whole bars with beatmatching, and only as far as the mix can be made (dragging back moves it at once). The waveforms cover the whole songs, faded where they don't play in the mix.

### For development
- `Tools/AutoMixCheck`: every choice of bars over two-minute songs (on the beat), moving each song by whole bars (exactly that far, the same length, on the beat), moves past the ends kept where the mix can be made, lines traced from every option (sound like it, start and end right, no clicks, also over a 3.5-second overlap), the filter knob, fixed ends, and designs saved by 1.14 still read. `Tools/AutoMixRenderCheck` renders a mix with lines drawn by hand.
- New screenshot: drawing the volume lines (`-OndaScene mix:edit`). The screenshot job has 20 minutes.
- `HorizontalPan`: a sideways drag (a UIKit pan that only starts across) that leaves vertical scrolling alone.

## 1.14.0 (2026-10-27)

### Added
- **Mix for playlists, like Spotify's.** Downloaded playlists get a Mix button: turn the Mix on and design the transition between each pair of songs in an editor like Spotify's (in Liquid Glass):
  - Both songs' waveforms, overlapping in a box that stands for the time they play together, with the volume (blue), bass (yellow), filter (pink) and effect (white) curves drawn over them. Drag the lower song to make the mix longer or shorter, the upper one to move where the first song ends; with beatmatching on, in whole bars.
  - Each song's tempo (in orange when the beats can't be matched) and key in Camelot notation (8B is C major).
  - Presets: Auto, Dissolvenza, Ascendente, Sfumatura, Onda, Fusione, Passaggio brusco, Eco, Picco, Fusione calda.
  - **Volume:** smooth crossfade, overlap, fade in/fade out, cut in, cut out, center cut, plain crossfade, quick fade, one-bar fade in or overlap with a cut out.
  - **EQ:** bass swap in the middle, at the end or at the start, three-band fade, quick or long bass cut, bass fade out.
  - **Filtra:** low-pass and high-pass sweeps on the song leaving, on the song coming in or both, a half high-pass, and a noise sweep at the end.
  - **Effetti:** reverb in the middle or at the end (with a cut or fading), echo with half-beat, three-quarter or full-beat repeats (cut or fading), and a shorter delay.
  - **Looping:** the song leaving repeats its last 1, 2, 4, 8 or 16 beats while it goes.
  - **Beatmatching** on or off (not available when the tempos are more than 30 percent apart).
  - The play button renders the mix as it will sound and plays it from a few seconds before the next song comes in, with a green line following it.
  - The transitions play whenever you play the playlist (in order or shuffled, where two songs with a designed transition meet); between the others, AutoMix decides. The queue shows the playlist's mix coming up.
- Mixes are rendered with the same engine as AutoMix, now with a five-band EQ, reverb, echo, a noise generator and beat loops for each song, and each song through its own mixer.

### For development
- `Tools/AutoMixCheck` checks every option of every part and every preset (in range, the first song alone at the start and the next alone at the end, no change faster than a 50 ms ramp), the timing the designer gives (presets keep the automatic timing, four bars eight bars earlier stay on the beat, beatmatching off, loops and echoes) and Camelot codes. `Tools/AutoMixRenderCheck` renders three designed mixes with reverb, loops, echo and noise (they start where the song is and join the next one within a millisecond) and checks that a muted song isn't heard.
- New screenshots: the Mix editor and its options sheet, on two songs the app makes for the occasion (`-OndaScene mix`).

## 1.13.0 (2026-10-27)

### Improved
- **AutoMix is now a real mix, prepared ahead like a DJ's.** Until 1.12.1 the iPhone's player changed the two songs' speed and volume while they played, which was imprecise, and songs far apart in tempo got a two-second cut. Now Onda builds the whole mix in advance, while the song plays, with a proper audio engine, offline and faster than real time:
  - Both songs go through their own time stretch (the pitch doesn't change), bass cut and high-pass filter, with volumes and filters automated every 12 milliseconds, and a peak limiter so two songs at once never distort.
  - **Tempos up to 30 % apart are matched** (half and double time count): the playing song glides to a tempo between the two over four bars, the next one comes in on the first beat of a bar at that tempo, and the two stay on the same beat (within a few milliseconds) while they play together for up to 16 bars and the bass passes from one to the other; then the new song glides back to its own tempo.
  - Long intros of the next song are skipped, so its main part arrives as the previous song leaves.
  - Tempos further apart, and songs without a steady beat, get a long crossfade (6–12 seconds) on the song's ending, filtered when the song has a beat. **There is never a cut.**
  - At the right moment the player hands over to the prepared mix, started on the exact sample of the system clock where the song is, and the mix carries straight on into the rest of the next song (joined with a 30 ms crossfade), so there is no jump on either side. While the mix plays, the player shows "AutoMix" where the audio format usually is, like Apple Music's "Mixing".
  - Seeking back into the start of a song that came in through a mix plays it from its own file.
- The queue tells when the mix is being prepared ("Preparazione del mix…") and why it falls back to a plain crossfade if it can't be made.

### Fixed
- **A crash with AutoMix:** analysing a song whose sound starts at its very first sample could crash the app (the first beat of its grid fell before the start of the file).

### For development
- New `Tools/AutoMixRenderCheck` (run in CI on macOS) renders real mixes between songs made by the check and measures them: the mix starts within a millisecond of where the song is at the handover and ends within a millisecond of where the next song carries on, it never goes silent, and the two songs' kicks land together through the overlap (median 2 ms, 90 % within 10 ms), also when the tempos meet from 24 % apart (124 → 126 and 124 → 100 BPM). `Tools/AutoMixCheck` checks the mix schedule (on the same beat all through the overlap, back to the next song's own tempo at the end) and a song with sound from its first sample.

## 1.12.1 (2026-10-27)

### Improved
- **AutoMix now mixes every pair of songs, as Apple Music's does.** In 1.12.0 it matched beats only for songs within 6 % of each other's tempo and only over the last eight bars, so with most songs it ended up as a crossfade on the last seconds, with the next song from its start. Now:
  - **Beats matched up to 20 % apart** (half and double time count): both songs change tempo to meet halfway, without changing pitch. The playing song glides to the meeting tempo during the bars before the mix, the next one starts at it, then glides back to its own.
  - **Longer mixes, earlier:** sixteen bars when both songs have a beat there and their tempos and keys are close (about 30–40 seconds before the end), eight or four otherwise. The mix starts on a downbeat, at a change of section when there is one nearby.
  - **Long intros are skipped:** the next song starts so that its main part (where it gets louder after the intro) arrives just as the previous song leaves, as a DJ would.
  - **Filters:** the outgoing song thins out through a rising high-pass filter at the end of the mix, on top of the bass swap.
  - **Tempos too far apart:** a cut on the beat; the outgoing song thins out (filter and bass cut) while the next one comes in on one of its downbeats, straight into its main part.
  - **Songs without a steady beat** (ballads, live recordings): a crossfade on the ending, filtered when the outgoing song has a beat; during the fade-out when it has one.
  - Songs of the same album are mixed too.
- **The queue shows what AutoMix will do** at the end of the current song, under its switch: for example "Mix a tempo: 16 battute, 124 → 126 BPM, 34 s prima della fine · il prossimo parte da 0:16", or why it falls back to a plain crossfade.

### For development
- `Tools/AutoMixCheck` now also checks that both tempos meet halfway with the beats landing within 2 ms (124 → 126 and 124 → 140 BPM), the cut on the beat for 124 → 100 BPM, the skipped intro (the next song's main part arriving as the previous one leaves), filtered crossfades and the outgoing song's high-pass. `Tools/EqualizerCheck` checks the new high-pass filter.

## 1.12.0 (2026-10-27)

### Added
- **AutoMix, like Apple Music.** Songs now flow into each other like a DJ set. Onda analyses each song on the iPhone (tempo, beat grid, bars, key, where the sound starts and ends, how it fades out) and picks the transition that suits the two songs:
  - **Matched beats:** when both songs are made to a steady beat at tempos within 6 % (half and double time count), the next song comes in on the first beat of a bar, sped up or slowed down to this song's tempo without changing its pitch. They play together for eight bars (four at slow tempos or with clashing keys): the next song without its bass at first, then the bass passes from one to the other on a beat and the first song fades out. Afterwards the new song glides back to its own tempo over eight seconds. The next song is started at an exact moment of the system clock, so the beats land together.
  - **Otherwise a crossfade fitted to the songs:** the silence at the end and at the start is left out; a song that fades out gets the next one during its fade; two beats that don't match get a short blend that passes the bass over halfway; a song that ends abruptly is followed right away; a quiet intro comes in under the end of the previous song.
  - Songs of the same album, one after the other in order, play as they are.
  - AutoMix works from the copy of the next song that Onda downloads ahead anyway, and the song then plays from that copy: no extra data. Each song is analysed once (about a second) and the analysis is kept.
  - Until a transition is planned, or when it can't be (karaoke on, a seek past it, a song over 15 minutes), the song ends with a short crossfade.
- **Settings → Playback → Song transitions:** AutoMix (the default), Crossfade (1–12 seconds, the old setting) or None. A crossfade set to 0 before this version becomes None. AutoMix can also be switched on and off at the top of the queue, as in Apple Music.

### For development
- `Tools/AutoMixCheck` (run in CI) checks the analysis and the planner on songs made by the check itself, whose beats, bars, key and silences are known: tempo, the grid within a few milliseconds of the kicks, downbeats, key (C major and A minor), silence at both ends, a song without a beat, and that matched beats land on each other within 2 ms, that tempos too far apart, fades and songs without a beat get crossfades, that albums play as they are and that volumes and bass cuts move the right way.
- The beat grid was tuned on real songs: for Daft Punk, Avicii, David Guetta, The Weeknd and Ed Sheeran, 77–99 % of the strong onsets fall within 15 ms of the grid, and the tempos come out exact (121.29, 122.88, 126.00, 126.00, 96/192 BPM); Queen's "Bohemian Rhapsody" and Adele's "Someone Like You", played freely, are recognised as not matchable.

## 1.11.0 (2026-10-27)

### Added
- **Recommendations that change every day.** The daily mixes, "Scelti per te" and the moods used to stay the same: the mixes were always the four most played artists, "Scelti per te" was the radio of the last song played, and each mood was always the same search. Now:
  - Onda learns your taste on the iPhone: what you play to the end, what you skip with "next" in the first 30 seconds, what you like, keep in playlists or download. Recent listening counts most, and the log stays on the iPhone (the last 3000 plays; clearing the history clears it too).
  - **Daily mixes:** six a day, drawn from your 16 favourite artists, the most loved more often and those featured the day before less often, so they rotate. Each mix starts from three of the artist's songs (different every day), mixes their radios together with your favourites by that artist, and leaves out songs you skipped twice lately or heard in the last day.
  - **Scelti per te:** from four songs you like, drawn every day, mostly songs you haven't played in the last week, plus a few favourites you haven't heard for two weeks. They stay the same all day; pull the Home down for new ones.
  - **Moods:** each has five searches, a different one every day, with the radios of the top results, so they last longer and change.
- **The player opens and closes like Spotify's.** It grows out of the mini player as a card that fills the screen, with the app visible behind it, and shrinks back into the mini player when closed. Dragging it down, the card follows the finger and gets smaller as it nears the mini player.
- **Pause when headphones come off.** Taking both AirPods out of your ears (or putting them in their case), switching off Bluetooth headphones or unplugging wired ones pauses the music instead of moving it to the speaker, and it carries on when they come back within half an hour. Taking out a single AirPod, or Beats with ear detection, pauses and resumes through the headphones' own commands.

### For development
- CI checks the recommendations without the network: the taste profile, that mixes stay the same all day and change from day to day, that favourites come up more often without taking every mix, and how mixes and picks are put together. A new screenshot shows the player card half way.

## 1.10.1 (2026-10-27)

### Fixed
- **No more gaps at the start of songs.** Since songs began loading quickly, the sound broke two or three times in their first seconds: Onda moved the playing song from the stream to its local copy as soon as the copy arrived, then to decoded Opus at Massima, and put the Volume uniforme / equalizer mix on after the song had started.
  - A song now keeps the stream it started with to the end. The local copy and Opus are still prepared meanwhile: they play from the next listen, or from the moment you move the progress bar, when a pause is expected anyway.
  - At Massima a song starts in the best format the iPhone plays directly: Dolby or AAC 256 kbps when YouTube has them, otherwise AAC; Opus plays from the next listen.
  - The Volume uniforme and equalizer mix is put on before the first note (it is nearly always ready at once, since the loudness comes with the audio links; after 0.6 s the song starts anyway).

## 1.10.0 (2026-10-26)

### Improved
- **Songs start much sooner.** Onda now asks YouTube for a song's audio links the way YouTube's visionOS app does: one request of about a third of a second, answered with direct links to every quality. Before, YouTubeKit downloaded the video's web page (over 1 MB) for every song, often YouTube's player script too (about 3 MB), and decoded the links, which took 1.5–3 seconds; it is still used whenever the quick way fails.
  - The quick way needs a visitor ID from YouTube, which is the same for every song: Onda keeps it between launches.
  - The same answer tells how loud the song is, so Volume uniforme no longer makes a request of its own.
- **One lookup per song.** All the qualities of a song come from a single lookup, instead of one for the quality that starts playing and another for the local copy or Opus.
- **Nothing competes with the first note.** The local copy, Opus, the next song and karaoke now start only once the song is audible, instead of downloading alongside its first seconds.
- **A song ready in advance.** On Wi-Fi, when the iPhone is cool and not in Low Power Mode, Onda keeps one paused player ready for the most likely next song (the next one in the queue, or the song you are looking at), with its first seconds already loaded, so it starts almost at once. It is dropped after two minutes, or as soon as it is no longer the likely one.
- Songs on screen are prepared only while they are actually visible, most likely first, and a row that scrolls away withdraws its request.

### Added
- **Start times** in Settings → Diagnostica: how long songs you pick take from the tap to the first note (median of the last 20), how long automatic changes take, and where the last one came from (already prepared, link ready, from the internet, file on the iPhone). The times stay on the iPhone.

### For development
- CI checks how direct links are read from YouTube's answer (no dubbed tracks, no compressed copies, no ciphered links), the start-time statistics, and, against the live service when YouTube answers CI, the quick way itself.
- Most of the prepared player, the start-time measurements and their check were written by ChatGPT, which ran out of usage before connecting them to the player.

## 1.9.2 (2026-10-26)

### Fixed
- Cancelling a running download now also cancels its detached Opus conversion worker between chunks, instead of continuing to use CPU until the whole song is converted. Cleanup finishes before the download removes its temporary files.
- Regression checks cover cancellation during conversion, cancellation before the worker starts and normal completion.

## 1.9.1 (2026-10-26)

### Improved
- **Less work during normal listening.** Wi-Fi now defaults to native AAC 128 kbps, like cellular. Existing explicit quality choices are kept; Maximum remains available.
- Only the next song's native AAC copy is prepared ahead. Upcoming songs are no longer converted from Opus to Apple Lossless, and old preparation is cancelled when songs change or playback pauses.
- Shared audio preparation stops once no caller needs it, while one cancelled caller cannot interrupt another caller's audio. Cache files become visible only when complete.
- Opus conversions for playback and downloads run one at a time at utility priority, and stop between chunks when iOS reports serious thermal pressure or Low Power Mode is enabled. Downloads fall back to native AAC.
- Karaoke AI prepares the current song on demand, stops on pause/background or excessive heat, and releases its model when it is no longer needed. Already prepared audio continues to play.
- Cover motion uses fewer sensor updates and stops from the first elevated thermal state, in addition to the existing background, Reduce Motion and Low Power Mode limits.

### For development
- CI runs regression checks for energy budgets and shared audio cancellation in addition to all existing app logic, karaoke, localization and screenshot checks.
- Temperature and battery improvements still need measurement on an iPhone; the automated checks verify scheduling and correctness, not physical device temperature.

## 1.9.0 (2026-10-26)

### Added
- **Song details.** Swipe up on the player, or choose **Informazioni sul brano** in any song's ··· menu, to see the song's general data on a card that opens at half height:
  - Artist and album (tap them to open their pages), release date, length and plays on YouTube.
  - The label that delivered the song and its ℗ line, and the credits (composers, lyricists, producers, engineers, performers…), as the label sent them to YouTube Music.
  - The audio: the format playing now, the downloaded copy's format and size, and the song's loudness compared with YouTube's reference, with what Volume uniforme does to it.
  - Videos that aren't catalogue songs show their description instead. Buttons open the song in YouTube Music or share it.
- **Equalizer** (Settings → Audio → Equalizzatore, or the player's ··· menu), with Spotify's presets: Acoustic, Bass Booster, Bass Reducer, Classical, Dance, Deep, Electronic, Hip-Hop, Jazz, Latin, Loudness, Lounge, Piano, Pop, R&B, Rock, Small Speakers, Spoken Word, Treble Booster, Treble Reducer, Vocal Booster and Flat.
  - Six bands (60 Hz to 15 kHz) drawn as a curve: drag a point up or down to make your own.
  - It works on every song, streamed or downloaded, karaoke included, and changes are heard at once.
  - When a preset raises some frequencies, the overall volume goes down by as much, so the sound doesn't distort.

### Improved
- **Lighter lists.** Song rows, the Home and the album, artist, playlist, search and download pages no longer redraw for every change of the player (loading, karaoke progress, lyrics, colours): only when the song that plays, or play and pause, change.

### For development
- CI checks the equalizer's filters (gains, stability, no clipping for any preset) and how song details are read from YouTube's descriptions (offline, and against the live service when YouTube answers CI). Screenshots include the song details, in Italian and English, and the equalizer.

## 1.8.1 (2026-10-26)

### Fixed
- **Swipe down to close the player again.** Dragging down on the player now moves it with the finger, and letting go far enough down (or with a flick) shrinks it back into the mini player, like the Music app. It works on the cover, the title and the top bar; with the lyrics or the queue open, on the header, so their lists still scroll. The interactive cover's own drag had been taking these swipes since 1.4.0, so only the ⌄ button closed the player. Sideways drags still tilt the cover.

## 1.8.0 (2026-10-26)

### Improved
- **Cooler iPhone.** Onda does less work in the background and redraws less on screen:
  - The full-screen player no longer redraws everything four times a second: only the progress bar follows the song, and the lyrics redraw only when the line changes.
  - The interactive cover's motion sensor no longer redraws anything while the iPhone is held still or lies on a table. It stops when the app is in the background or the screen is locked, and it is off with Reduce Motion, in Low Power Mode and while the iPhone is hot.
  - While the iPhone is warm or in Low Power Mode, Onda skips work for songs that may never play: links of songs on screen are no longer unlocked in advance, only the next song is cached (not the next two), and karaoke prepares the next song only when it starts.
  - Songs cached in advance are decoded at low priority, on the iPhone's efficiency cores, instead of at full speed.
  - The cover is no longer re-encoded at every song for a lock-screen player that doesn't use it.

### Changed
- **Downloads look like the Music app's.**
  - In song lists, a dotted circle marks a song waiting to download, a ring fills up while it downloads, and a small arrow marks a song that is on the iPhone, next to its length.
  - Albums and playlists have a download button that turns into a ring filling up as the songs arrive (tap it to stop), then into a tick once everything is saved.
  - **Library → Download** shows the number of songs, total length and space used, the songs still downloading with their own ring (tap to stop one, or stop all), and a choice of order: recently downloaded, title or artist. While songs download, the Download row in the Library shows how many are left with an overall ring.
  - **Storage** (from Download's menu, or Settings → Spazio e dati → Brani scaricati), like iPhone Settings → Music: a bar with Onda's downloads, the rest of the iPhone and the free space, then the space taken by each artist. Each artist lists their songs with format and size. Swipe left on an artist or a song to remove it from the iPhone.
  - A download that is running can now be stopped too (from the ring or the song's ··· menu), not only those waiting; stopping one is no longer reported as a failure.
  - Pieces of downloads interrupted when the app was closed are deleted at the next launch, so they no longer take up space.

## 1.7.0 (2026-10-26)

### Added
- **Artist and album pages.** An artist page has the picture, Play, Shuffle and the artist's radio, the top songs (with all songs a tap away), albums, singles, videos, playlists, similar artists and the biography. An album page has its songs, Play and Shuffle, and buttons to download the album or save it as a playlist. Public YouTube Music playlists open the same way, without importing them.
  - Open them from search, from the new **Vai all'artista** / **Vai all'album** in every song's ··· menu, or by tapping the artist's name in the player.
- **Richer search.** Results now show YouTube Music's top result, artists and albums as well as songs.
- **Normalize volume** (Settings → Audio → Volume uniforme, on by default). Songs louder than YouTube's reference level (-14 LUFS), as YouTube measures them, are turned down, so the volume stays similar from song to song. Quieter songs are left as they are.
- **The queue comes back after a restart.** Onda reopens on the song you were listening to, paused at the same point, with the rest of the queue; play carries on from there. The Home's "Riprendi da dove eri" card does the same.
- **Diagnostics** (Settings → Diagnostica). When Onda crashes or freezes, iOS hands a technical report to the app at a later launch; it is listed there and can be shared with a tap.

### For development
- CI takes screenshots of the main screens on an iPhone simulator, in Italian and English, to check the interface before a beta.
- CI checks the YouTube Music parsing (search, artist and album pages, loudness) against the live service, without blocking the build when YouTube is down.
- Debug symbols are kept with each build and attached to releases, to read crash reports.

## 1.6.0 (2026-10-26)

### Added
- **Updates from GitHub.** At every launch, or with Settings → Aggiornamenti → Cerca aggiornamenti, Onda asks GitHub for the latest release. You choose what happens when there is a new one:
  - **Avvisami:** a sheet shows the new version and its changelog, with buttons to download the IPA, share it or open the release.
  - **Scarica in automatico:** the IPA is saved straight away in the Files app (On My iPhone → Onda → Aggiornamenti), then the same sheet appears.
  - At launch the sheet appears at most once a day for the same version. IPAs of versions already installed are deleted.
  - Installing stays manual (Sideloadly, AltStore or SideStore): iOS doesn't let a sideloaded app replace itself.
- **Copyright, license and credits** in Settings → Informazioni, with links to the license and the source code.

### Changed
- Downloaded songs moved from the app's Documents folder, which is now visible in the Files app, to its private storage. The move happens once at launch, as an instant rename; if it fails the old folder keeps being used.
- The repository is public, under an all-rights-reserved license (see LICENSE). Work by others is listed in THIRD_PARTY_NOTICES.md.

## 1.5.0 (2026-10-26)

### Changed
- **A new Home**, all on Liquid Glass:
  - **Pick up where you left off.** When nothing is playing, a card at the top shows the last song and where it stopped; one tap carries on from there, followed by its radio. The position is saved every few seconds and on pause.
  - **Quick access.** Up to six compact tiles: favourites, Taste Mix, Rediscover and the month's top songs (with Last.fm), downloads, and the playlists you opened most recently. They replace the playlist, favourites and mix shelves and the Last.fm top list.
  - **Daily mixes.** Up to four mixes, one per artist you play most (history and favourites), each starting from a different song of theirs every day and continuing with YouTube Music's radio. Covers are a mosaic of your songs by that artist.
  - **Moods** are now tinted glass tiles, ordered by time of day: energy in the morning, focus in the afternoon, calm in the evening.
  - **Recently played** has smaller covers, so more fit on screen.

### Improved
- **Smoother pages.** Covers are kept in memory once decoded, so pages you go back to show them at once instead of loading them again, and small rows decode a small copy instead of the full-size cover (downloaded songs used to decode a 1080-pixel image for every row).
- **Lighter player.** Its blurred background is made once per song instead of being blurred live, which slowed down opening and closing the player.

## 1.4.1 (2026-10-26)

### Fixed
- A delayed retry can no longer replace a newly selected song with the previous song's audio.
- Radio responses and queue advancement stay attached to the queue that requested them, even when songs change during a slow request.
- Turning shuffle off preserves repeated songs in the queue; removing one occurrence keeps the others.
- Switching from a stream to a local copy after seeking no longer counts pauses or buffering as listening time.
- Last.fm tracks are reconciled with their YouTube versions in favourites and playlists instead of creating duplicate favourites after playback.
- Playlist downloads resolve Last.fm tracks before saving them and no longer report an unresolved playlist as already downloaded.
- Download failures are shown in the app with the affected song and the reason.
- Offline scrobbles are kept separately for each Last.fm account, including when the account changes during a request.

### Verification
- Added executable Swift regression checks for playback state, library identity/download state and Last.fm account isolation, run in CI before the iOS build.
- The existing karaoke reference comparison and English localization checks remain part of the IPA build.

## 1.4.0 (2026-10-25)

### Added
- **English.** The whole app is now also in English, including messages, errors and the karaoke and translation statuses. It follows the iPhone's language, and iPhones in any other language get English.
  - Settings → Lingua opens the app's iOS settings, where Onda can have its own language. iOS shows that choice when the iPhone has more than one preferred language.
  - The app now declares both languages, so iOS's own buttons inside it (Cancel, Delete…) use the app's language as well.
  - CI checks that every text in the code has its English version.
- **Lyrics translation.** Synced lyrics can show a translation under each line, in the language you pick (Settings → Testi). It uses Apple's on-device Translation:
  - Download the language once, then lyrics translate offline without slowing songs down.
  - Translation starts as soon as a song does, and the next song's lyrics are fetched and translated while the current one plays, so the translation is usually ready when you open the lyrics.
  - Lines appear as they are translated, repeated lines are translated once, and translations are kept for replays.
  - The 文A button in the lyrics panel shows or hides the translation.
  - For a song in a language you haven't downloaded, the lyrics panel offers to download it.
- **Interactive cover.** The player's artwork tilts in 3D with the iPhone and with your finger, with a sliding light reflection and a moving shadow. A double tap likes the song. You can turn it off in Settings → Aspetto.
- **AI karaoke mode.** The microphone button in the player removes the vocals or keeps only the vocals, at three strengths, like Apple Music Sing.
  - The separation uses the UVR MDX-Net "Voc_FT" model, converted to Core ML and run on the iPhone's Neural Engine and GPU. The model is included in the app, so there is nothing to download.
  - The song keeps playing while it is prepared, with the progress and the time left shown in the player, then switches to the separated stems at the same position.
  - Songs are separated in pieces of about 6 seconds, crossfaded together, which keeps memory use low.
  - The vocal/instrumental balance changes instantly.
  - The next song is prepared in advance, and stems are cached for replays. Settings → Karaoke shows how long the last song took and manages the cache.
  - CI converts the model and checks the app's own separation code against ONNX Runtime on every build.

## 1.3.4 (2026-10-25)

### Fixed
- **Crash 6–8 seconds into a song after a crossfade (introduced in 1.3.1).** At the end of the fade the old player was removed from the `MPNowPlayingSession` it had been created with, which crashed the app. Onda is back to the shared Now Playing info and command centers, as in 1.3.0.

### Known issue
- **On iOS 27 the lock screen and Dynamic Island player can belong to another music app.** Tapping it opens that app (e.g. Spotify), and closing Onda doesn't animate into the Dynamic Island. iOS 27 replaces the old Now Playing APIs with the new NowPlaying framework. Support for it (`MediaSession`) is already in the code, but it only switches on when the app is built with Xcode 27, and GitHub's Mac runners only have Xcode 26.6 so far. Settings → Informazioni shows which system is in use.

## 1.3.2 (2026-10-25)

### Added
- **Diagnostics in Settings → Informazioni.** They show the app's bundle ID and whether iOS accepted Onda as the Now Playing app. This helps track down why the lock screen and Dynamic Island player can open another music app.

## 1.3.1 (2026-10-25)

### Fixed
- **Tapping the player on the lock screen or in the Dynamic Island opened another music app (e.g. Spotify) instead of Onda.** Onda now registers its own Now Playing session and asks iOS to make it the active one whenever playback starts. Remote commands and song info go through that session.

## 1.3.0 (2026-10-25)

### Added
- **Theme colour.** Choose the app's accent colour in Settings: pink, red, orange, yellow, light green, dark green, mint, light blue, blue, indigo or purple.

### Improved
- **Songs start almost instantly, like on Spotify.**
  - The stream links of songs on screen (search results, shelves, playlists, queue) are unlocked in the background before you tap them.
  - Playback begins as soon as the first audio arrives instead of waiting for a large buffer.
  - The last played song is prepared at launch, which also warms YouTube's player script for the first song you tap.

## 1.2.0 (2026-10-25)

### Added
- **Four audio quality levels.** Wi-Fi, cellular and downloads each have their own setting.
  - **Maximum:** Opus ~160 kbps, decoded on the iPhone into Apple Lossless. Dolby Digital Plus or 256 kbps AAC is used instead when the video offers it.
  - **High:** AAC 128 kbps.
  - **Medium:** Opus ~70 kbps.
  - **Data saver:** HE-AAC 48 kbps.
- **Crossfade** between songs, adjustable from 0 to 12 seconds. It uses an equal-power curve, like Spotify.
- **Import from Spotify and Apple Music links.** Public playlists and albums can now be imported from Spotify (up to 100 songs) and Apple Music, as well as from YouTube and YouTube Music. Each song is matched on YouTube Music by artist, title and length.
- **Custom playlist covers** picked from Photos.
- **Download a whole playlist** with one tap. Downloads go through a queue, three at a time.
- **New app icon**, with dark and tinted variants for the iOS 18+ home screen.
- A "Prefer Dolby when available" setting.
- The last Opus error, if any, is shown in Settings.

### Fixed
- **Wrong song length on the progress bar.** YouTube's audio files often report a doubled length to AVPlayer, so the length now comes from the YouTube Music catalogue.
- **Seeking with the progress bar.** The player's swipe-to-dismiss gesture often swallowed the end of the system slider's drag, so the seek was never sent. A custom scrubber now always seeks where the finger lifts.
- **Seeking in streamed songs.** Songs still start streaming instantly, then switch to a local copy where seeking is reliable.
- **Slow start of the next song during a crossfade.**
  - The next two songs are cached ahead of time.
  - Downloads now fetch 1 MB ranges four at a time, because YouTube throttles a single full-file request to about playback speed.
- A crossfade no longer leaves silence when the next song is slow to start.
- "Maximum" quality no longer waits for the Opus decode. It starts in AAC and switches to Opus once it is ready.

## 1.1.0 (2026-10-25)

### Added
- **Playlists:** create, rename, reorder and delete them, and import public YouTube Music playlists.
- **Actions on every song:**
  - An "Add to playlist" sheet.
  - A "···" menu on every row.
  - Swipe right to like a song or add it to a playlist.
- **A real shuffle mode** that also applies to radios and mixes, plus repeat all / repeat one and a sleep timer.
- **Settings:**
  - Streaming quality for Wi-Fi, cellular and downloads.
  - Spatial audio.
  - An option to skip long compilations.
  - Lyrics size and animation style.
  - Colours taken from the album art.
  - Cache and history cleanup.
- **Library:** split into Favourites, Downloads, History and Playlists. Home gains playlist and favourite shelves.
- **Player badges** for format and bitrate, spatial audio and the sleep timer.

### Fixed
- Home, Library, Search and Settings had a plain background. They are now tinted with the colours of the album that is playing.
- The queue had square rows and a sticky header. Its rows are now rounded cards.
- Shuffle did nothing on radios.

## 1.0.0 (2026-10-25)

First release.
- YouTube Music search and song radios.
- Background playback, with lock screen, Control Center and AirPlay controls.
- Synced lyrics from LRCLIB, with auto-scroll and tap-to-seek.
- Last.fm scrobbling (now playing and offline queue), plus the Taste Mix and Rediscover mixes.
- Offline downloads, favourites and listening history.
- A Liquid Glass interface with a tab-bar mini player, and colours taken from the album art.
- A GitHub Actions workflow that builds an unsigned IPA for sideloading.
