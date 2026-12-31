# Seaglass for Windows changelog

## 1.22.1 (2026-12-31)

### Changed
- **AutoMix and crossfade in Ascolta insieme.** The host's device plays the transition chosen in its settings. Guests listening on their own devices follow the room's song and position, with their own transitions off.

## 1.22.0 (2026-12-30)

### Added
- **Podcasts.** Look for one, or browse them by topic; follow it, and its new episodes are in the library, under Podcast. An episode goes on from where you left it, at the speed you choose (0.5× to 2×), with 15 seconds back and 30 forward, its chapters and its description. Episodes can be downloaded as songs are. They stay out of your statistics, your mixes and AutoMix.
- **Modalità serata**, in Impostazioni. AutoMix as a DJ who builds a whole evening: long, soft mixes at first, then the dance floor, then short ones and cuts for the peak. Follow the evening over 1 to 4 hours, or choose the moment yourself. The coming songs are put in order too: tempos close together, keys that go well, energy that rises in waves; the next song, and those you added with "Riproduci dopo", stay where they are. Part of Premium, as AutoMix is.
- **Ordina per il mix**, in a playlist's ··· menu: its songs in the order that mixes best, or from the calmest to the most energetic, each with its BPM, key and energy. It is saved as a new playlist; yours stays as it is.

Only songs on your computer (downloaded, your own, or played lately), or already played with AutoMix, can be put in order: the others stay where they are, and nothing is downloaded for it.

### Fixed
- After a move in the song, the bar went back to the old place for a moment, and two quick skips could count as one.

### Not the same as on the iPhone
- "Ordina per il mix" has no preview of the passages, and Modalità serata's mixes have no echo: AutoMix on Windows doesn't make them.

## 1.21.0 (2026-12-30)

### Added
- **New songs download by themselves.** A song added to a playlist that is all on your computer (by you, from another device, or by Spotify's sync) downloads on its own, while there is room. The playlist's menu has the switch, "Scarica i nuovi brani"; a song you delete isn't downloaded again.
- **Listening statistics.** From the recap of your month: how much you listened each day, at what times, and on which days of the week. Click a day to see its songs. All worked out on your computer.
- **Write or correct a song's lyrics**, from "Fonte del testo". Change the words and the timing stays; or paste lyrics with their own timing (.lrc). Your version stays on this computer, and you can go back to another at any time.
- **Search in the settings.** Type "bassi" or "AutoMix", and only those settings are shown.

## 1.20.0 (2026-12-30)

### Added
- **The song in Windows' own media panel** (beside the volume, and on the lock screen): title, artist, cover, how far it is, and the buttons to play, pause, skip and move in the song.
- **Playlists imported from Spotify stay in step with it**, as on iPhone, iPad and Mac: a song added or removed on Spotify is added or removed here, and what you add yourself stays. It happens while Seaglass is open, and can be turned off when you import. The playlist's page says which Spotify playlist it follows and when it was last checked, and "Scollega da Spotify" stops it. With a Seaglass account the links are the same on all your devices.
- **A pasted link finds its song.** Paste a link to one song from Spotify, Apple Music or YouTube in Cerca, and Seaglass finds it.
- **Your music in a file.** One playlist, or the whole library, can be exported to a file and imported again, with the very same songs.

### Fixed
- **AutoMix looked chosen without Premium** (when the free trial ended, say), while the songs crossfaded. The settings now show what really plays, and say that AutoMix is part of Premium.

## 1.19.2 (2026-12-26)

### Changed
- **After signing in to Spotify, the playlists are read with more patience** ("libraryV3: not sent by the player"). If Spotify's page behaves as if nobody had signed in, Seaglass opens it once more, and it waits up to a minute instead of half on a slow connection. If it still fails, the message says what the page was doing.

## 1.19.1 (2026-12-26)

### Fixed
- **YouTube Music refusing the searches while importing (403).** It answers so many searches and then refuses them all for a while. Seaglass now asks for fewer at a time and waits longer if it is refused again, also after being closed; with the import's summary open, **it looks up the missing songs by itself** when the wait is over, and says at what time. The alternatives for a song do the same, instead of saying that there are none.
- An artist with a comma in the name is no longer taken for two when importing from a Spotify link.
- "Accedi a Spotify" opens Spotify's page for email and password at once. The one before started by sending a code to your email, which failed on Android.

### Not the same as on the iPhone
- On iPhone, iPad and Mac, Spotify playlists stay in sync after the import. On Windows they are still imported once.

## 1.19.0 (2026-12-26)

### Added
- **Google Cast**: the music on a Chromecast, a television or a speaker of your home. Click the output button in the player bar and choose it under **"Ascolta su"**; the song goes on there from where it is, and the computer is the remote: queue, play, pause, next, volume. "Questo computer" brings it back.
  - On the device the songs follow one another plainly: no AutoMix, crossfade, equalizer, karaoke, uniform volume or changed speed. Your own files can't be sent and are skipped.
  - In a room the music stays on each person's own device, so joining one ends it.
  - If the device goes away, the music waits here, paused.
- **"Ascolta insieme" has a page for the room**: who is in it, the song playing and what comes next, with who added each song. The queue is the same for everyone, on iPhone, iPad, Mac, Android and Windows. "Aggiungi brani" searches without leaving the room; the songs can be moved and removed, and the queue shows the room's.
- **"Dove vuoi ascoltare?"** Joining a room, choose whether the music plays on your device too or only on the other person's: next to each other, you don't hear it twice. Yours then stays silent, and you still see the queue and choose the songs.
- **Rooms nearby.** With "Dispositivi vicini" on, Seaglass finds the rooms open next to you over Bluetooth and asks whether to join. It is off until you turn it on, and it has to be on on both devices, with Seaglass open. Only the room's code goes on the air.
- **"Invita"** gathers the ways into the room: the link, the devices nearby and a **QR code** to point a phone's camera at.

### Not the same as on the iPhone
- iPhone, iPad and Mac send the music with AirPlay, not Google Cast.

## 1.18.0 (2026-12-26)

### Added
- **"Ascolta insieme"**: open a room and send its link, or its six-letter code, and everyone in it hears the same song at the same moment, each on their own device: Windows, Android, iPhone, iPad and Mac together. No account is needed. The button is in the player bar and in the full player, and in Impostazioni › Ascolta insieme.
  - Everyone can pause, skip, choose songs and change the queue. Whoever opened the room can keep that for themselves.
  - Whoever runs the room can leave: it passes on to someone else and the music goes on.
  - The sleep timer and "Pausa quando il volume è a zero" pause only your device; "Riprendi con gli altri" takes you back to where the others are.
  - A room's link opens Seaglass, which asks before joining.
  - In a room songs change without AutoMix or crossfades, without repeat and at normal speed, so the devices stay together. Files on your computer play only for you.
  - The room gets only the name you type and the queue, and deletes them when it closes. The music never goes through it.

### Fixed
- **Tempo**: going back to normal speed jumped ahead by up to a fifth of a second, and changing speed cut the sound for an instant. Neither is heard any more.
- In Classico and Onda the volume and the full-screen button were cut off when the window wasn't wide.
- Pausing while a song was still loading didn't hold: it started anyway.

## 1.17.0 (2026-12-25)

### Added
- **"Il tuo anno"**: the year in one picture to save or copy, with the minutes, the artists, the songs and the month with the most music. It is in the library, and the monthly recap has the same picker. From now on Seaglass keeps every listen: it used to forget those before the last 3000.
- **Lyrics**: in **Latin letters** under each line, for Russian and the other Cyrillic languages, Greek and Korean (Impostazioni › Testi); **"Tempo del testo"** in the "Fonte del testo" menu, to move a song's lyrics earlier or later, half a second at a time, remembered for the song; **"Condividi una strofa"** under the lyrics, up to five lines as an image with the cover, to save or copy.
- **"Non consigliarmi più …"** in a song's menu: that artist no longer shows up in radios, mixes and suggestions. Albums, playlists and searches you open yourself still play it. Impostazioni › Artisti nascosti brings it back.
- **ListenBrainz**, the free and open alternative to Last.fm: paste the token of your page there. Both can be on. Listens made offline wait and go later.

### Changed
- **The sleep timer brings the music down little by little** in its last twenty seconds instead of stopping it at once. The volume slider stays where it is, and the next song starts at its usual volume.

### Fixed
- The lyrics wait four seconds after you turn the wheel before going back to the line being sung: their end, with its buttons, was hard to reach.
- Changing song quickly could show "no lyrics" for a moment, from the search of the song before.

### Not here yet
- Chinese and Japanese lyrics in Latin letters, and song recognition: the first are on Android (Chinese only), the second on the iPhone, iPad, Mac and Android.

## 1.16.0 (2026-12-25)

### Added
- **"Importa dal tuo account Spotify" has its own place in the library's + menu**, as on the iPhone: it was hidden inside the links' window, where it also stays. Sign in on Spotify's own page in an Edge window, tick the playlists ("Tutti" ticks them all), and each becomes a Seaglass playlist.
- After importing several playlists, a list shows each one with the songs found and the ones to check; a click opens its summary, to choose alternatives.
- **"Cerca di nuovo i brani mancanti"** in the summary of every import, as on the iPhone: when YouTube Music stops answering during a long import, the songs left are looked up again all together, and go where they stood in the original.

### Fixed
- **An empty playlist, or one Spotify doesn't answer for, no longer stops the import of the others**: it is named at the end.
- "Annulla" stops an import that is under way (it couldn't be stopped), and keeps the playlists made so far.
- Imports look their songs up at an even pace after the first hundred, and stop asking once YouTube Music refuses: long lists used to have dozens of songs "not found", and the rest of Seaglass stopped working for some minutes with them.
- When Spotify doesn't answer as expected, the message says which request failed.

### Not here yet
- From the Spotify account only playlists are imported: liked songs, Spotify's own playlists of its Home, saved albums, followed artists, podcasts and keeping playlists in sync are on the iPhone, iPad and Mac only.

## 1.15.1 (2026-12-25)

### Fixed
- **"Dissolvenza incrociata" chosen while AutoMix's next mix was ready plays that very song's crossfade.** The mix already prepared, and its mark on the bar, used to stay: AutoMix was heard once more although the crossfade was chosen. "Senza pause" counts at once too.
- The mark on the bar follows the crossfade's seconds as you change them.

## 1.15.0 (2026-12-23)

### Added
- **A welcome screen for the Seaglass account**, as on the iPhone and Android. Opened without an account, Seaglass shows what one gives (the library kept safe, the same on every device, Premium free for 7 days) with "Crea account", "Accedi" and "Più tardi". The account stays optional: music, downloads and the library work without one, and after "Più tardi" (or Esc) the screen comes back a week later, never at every opening. It isn't shown offline, or over the full player or a dialog.
- "Crea account" opens the sign-up directly in the browser, and the screen links the privacy notice. The library already on the computer is merged with the account's, as before: nothing is lost.

## 1.14.1 (2026-12-23)

### Changed
- **Signed in to a Seaglass account, the app tells the account service its version and the look you use**, with the requests it already makes: no new ones, no device identifiers. The service also notes the days you use Seaglass. What is kept, why and for how long is in the privacy notice on the account page, and "Scarica i tuoi dati" includes it. Without an account nothing is sent. Not on the iPhone and Mac yet, whose requests already say the build.

## 1.14.0 (2026-12-23)

### Added
- **Lyrics word by word**, as on the iPhone: when LRCLIB has them timed that way, the words of the line being sung light up one after the other.
- **Choose where a song's lyrics come from.** "Fonte del testo", at the end of the lyrics, lists every version found; "Prova un'altra fonte" goes on to the next one. The choice is remembered for that song.
- **Lyrics from YouTube Music too**, when LRCLIB has none (Impostazioni › Testi › Fonte dei testi).
- **Lyrics kept with the downloads**, to read without a connection (Impostazioni › Testi › Scarica anche i testi, on from the start).
- **Mischia persistente**: with shuffle on, a queue that ends starts over in a new order, instead of the automatic radio. Off from the start.
- **Pause when the volume is at zero**, resuming when you raise it. It follows Seaglass's own volume, not Windows's. Off from the start.
- **New releases**: a notification beside the clock when an album or single comes out by the artists you listen to most, looked for once a day while Seaglass runs. Off from the start.
- **Save the songs you listen to**: a song listened to at least halfway is downloaded, while there is room. Off from the start; only you delete them.

## 1.13.0 (2026-12-23)

### Added
- **Try Premium free for 7 days.** With a Seaglass account, once: every Premium feature, AutoMix included, with no card and no renewal. It starts with a tap from any Premium feature or from your account's page, works on all your devices, and ends by itself. The account shows until when it runs.
- **Copy a playlist's songs** from its page: a message with the songs (the first 30) and Seaglass's website, to paste where you like. On the phones it is sent through the share menu.
- **Recommend Seaglass** (Impostazioni › Informazioni): copies a message with the website's address, to send to a friend.
- The account's page offers Premium, as the other devices do.

### Changed
- The monthly recap's image shows Seaglass's website beside the name.

## 1.12.1 (2026-12-22)

### Fixed
- **AutoMix mixes on the beat you hear** (as Android since 0.10.2). In songs whose snare or hi-hat is louder off the beat (reggaeton), and in songs that start or end without drums, Seaglass could take the off-beats for the beats, and the two songs played half a beat apart. It now checks the beats against the sound itself and places them on the bass.
- AutoMix matches two songs' beats only where both keep a steady one; elsewhere it fades from one to the other. When a song slows down at the end, the mix can start up to half a minute earlier, on its last steady bars.
- The next song's speed comes from the beats the two songs play together, so they stay in step to the end of a long mix.
- When little of the playing song is left, AutoMix makes a shorter mix instead of falling back to a plain crossfade.
- In a small window, a playlist's or an album's line under its name no longer ends with a stray dot.

Songs already analysed are analysed again the next time they are mixed.

## 1.12.0 (2026-12-22)

### Changed
- **Seaglass and Classico have the iPhone's and the Mac's new looks** (their 1.49), in the dark and the light. Onda stays as it was.
- **Playlists, albums and artists take their colours from the cover.** In Seaglass's style the cover, blurred, colours the whole window behind its glass, and the links and the song playing take its colour. In Classico its colour washes down from the page's top. The cover is larger, with the name big beside it, and the page's other buttons are symbols that say their name under the pointer. **Colori dalla copertina** (Impostazioni › Aspetto) turns it off.
- **Home in Seaglass's style** opens with the day's mixes on large covers, then the moods in a row, your playlists, the other mixes, "Scelti per te" and the songs played last, as covers. **In Classico** your playlists are one click away on its green, the day's mix has a card of its cover's colour with a button that saves it as a playlist, and the moods come last.
- **The full player in Seaglass's style** has only back, play and forward in the middle; the lyrics, the translation, the queue, shuffle, karaoke, tempo, the timer and repeat share one capsule, where what is on sits on a lighter disc. **In Classico** it keeps the cover's colour down to the bottom, and a plus saves the song (a tick once saved). Its top names the playlist, the album or the mix playing.
- With no page of its own cover open, Seaglass's window takes the colours of the song playing.

### Added
- **The day's mixes**, as on the other devices: up to six mixes a day, each starting from an artist you like, in all three looks. They are worked out on this computer from what you play, like and keep in playlists. "Scelti per te" now follows the same taste, and leaves out songs you skipped twice in the last month.
- **The library on a page** ("Mostra tutto" beside "+", in the library on the left): your playlists as covers, in a grid or a list. In Seaglass's style it has four tiles for your own songs (Scaricati shows its progress) and the smart collections too. A right click on a playlist plays or deletes it.
- **Shuffle lights up on the page that is playing**, in all three looks, and turns on and off there without stopping the song; "Riproduci" becomes "Pausa" on that page.
- Albums can be saved as a playlist from their page, and a page's download shows how far it is.
- Rows that scroll sideways have arrows at their ends while the pointer is over them.

### Fixed
- With "Installa in automatico" on, closing the window right after pausing no longer installs a waiting update straight away: it waits two minutes from the pause, as it does when the window is already closed.

## 1.11.0 (2026-12-21)

### Added
- **Livello del volume** (Impostazioni › Audio, under "Volume uniforme"), as on the iPhone and Android, and as on Spotify: "Volume forte" lets songs play up to -11 LUFS, "Volume normale" brings them to YouTube's -14 LUFS (as before) and "Volume basso" to -19 LUFS, for quiet rooms. Louder songs come down to the level, quieter ones stay as they are, so nothing is made louder or clips. It changes the song that is playing straight away (so does "Volume uniforme" now); local files play as they are.
- **Installa in automatico** (Impostazioni › Aggiornamenti, the old "Aggiornamenti automatici"): a new version that Seaglass has downloaded and checked no longer waits for you to quit or restart when Seaglass is out of the way. With the window closed to the notification area, no music playing and no song downloading, it installs straight away and Seaglass comes back in the notification area, as it was. Otherwise it still installs when you quit, or with "Riavvia e aggiorna". After music stops, it waits two minutes first, so a pause doesn't count.

## 1.10.0 (2026-12-20)

### Added
- **Importa dal tuo account YouTube** (the library's "+" menu and the Playlist page), as on the iPhone and Android: once your YouTube account is linked on your Seaglass account's page (it opens from here, already signed in), choose which of its playlists to copy into the library, with your liked videos first. Seaglass only reads them, through YouTube's official API: nothing changes on your YouTube account. Imported again, a playlist gets only the songs added on YouTube since, at the end; what you removed or moved in Seaglass stays. It's free, as YouTube links are, and it shows up once the account service can link YouTube accounts.

## 1.9.0 (2026-12-20)

### Added
- **Anteprima del testo** in the panel on the right, as under the iPhone's classic player: a card in the cover's colour shows four lines of the lyrics, from the one before the line being sung, and lights up the ones already sung (plain lyrics show their first four lines). A click on it, or on "Mostra testo", opens the whole lyrics in the panel. In Onda it has the sea's wave behind it and the gradient button.
- **Informazioni sull'artista** and **Riconoscimenti** in the panel on the right, under "Prossimo in coda", as under the iPhone's classic player: the first artist's photo, their monthly listeners, the start of their biography ("mostra altro" opens the rest) and "Vai all'artista"; then up to four people who made the song, with their roles, and "Mostra tutto" for the song's full details. Local files don't show them.
- **Novità della versione**, as on the iPhone: when an update has been downloaded, Impostazioni › Aggiornamenti shows "Novità della …" under it, with what the new version changes, and "Riavvia e aggiorna" right there.

## 1.8.0 (2026-12-19)

### Added
- **The listening log**, as on the iPhone and Android: Seaglass for Windows now notes on this computer which songs you play, for how long, and which ones you skip in their first 30 seconds. It keeps the last 3000 plays, in `listening.json` in the app's data folder, in the format the other apps use. Removing a song from Cronologia removes its plays too, and "Cancella cronologia" clears the log.
- **Smart collections** in the library, lists that update by themselves:
  - **Ascoltati di recente** shows the last 50 songs you started.
  - **Preferiti che ascolti poco** shows the favourites you have listened to for 30 seconds or more at most once since the log began.
  Each one says its rule at the top.
- **Riepilogo del mese**, in the library: your month in a card shaped like a phone story. It shows the minutes, the listens, the top artists, the song of the month and the artists you heard for the first time, for any month the log covers. "Salva immagine…" saves it as a 1080 × 1920 PNG, and "Copia immagine" puts it on the clipboard to paste into a chat. Nothing leaves the computer until you do one of those.

### Differences from the iPhone
- The iPhone's "Scaricati" smart collection is the library's own "Scaricati" here, as it already was.
- The card is saved or copied, not shared: Windows has no share menu for apps like this one. The recap can't add Spotify's streaming history yet, and the log doesn't count the plays made before this version.

## 1.7.0 (2026-12-19)

### Added
- **Impostazioni › Suono**, the iPhone's own sound, worked out in the app before the volume:
  - **Crossfeed per cuffie** brings a little of each channel to the other ear, as from loudspeakers, for records where an instrument plays on one side only.
  - **Correzione cuffie** makes 53 popular headphone models sound neutral, with the curves AutoEq computed from published measurements. "Modello cuffie" picks the model, or recognizes it from the name of the chosen output.
  - **Restauro alti** gives back, softly, the top octave that compressed streams cut, only when it is missing.
  - **Modalità notte** brings quiet passages up and loud ones down, for listening at a low volume.
- **Your own equalizer curves**, as on the iPhone: "Salva come preset" under the curve keeps it with a name, in "I tuoi preset"; each one can be renamed or deleted from its menu. Moving a band of a saved curve changes that curve.

### Differences from the iPhone
- No "Loudness dinamica", as on the Mac: it follows the device's volume, which Windows doesn't tell apps. No "Modalità auto" either: a computer isn't in a car.
- Windows doesn't say whether the output is a pair of headphones, so the crossfeed works unless the chosen output's name says loudspeakers (or HDMI). With the default output, "Modello cuffie" is chosen by hand.

## 1.6.0 (2026-12-19)

### Added
- **The iPhone's three interface styles**, in Impostazioni › Aspetto › Stile dell'interfaccia:
  - **Seaglass** is glass in the theme's colour, as on the Mac. The library floats on the left and the panel on the right, over a wash of the theme's colour, and the player is a glass capsule at the bottom, with a thin progress line under the song.
  - **Classico** is the look Seaglass for Windows had until now: flat and green, with the library on the left, the page in the middle and the player at the bottom.
  - **Onda** has Classico's layout with a look of its own. It uses the sea's colours (aquamarine, blue and violet), waves behind the pages and the full player, a wavy progress line, a wave under each section's title, the rounded Nunito type and rounder corners.
- **Each style in light and dark**, in Impostazioni › Aspetto › Modalità (Automatica, Chiara or Scura; Automatica follows Windows). As on the iPhone, the Seaglass full player stays dark on the cover's colours, while Classico's and Onda's turn light in the light mode. "Colore del tema" colours Seaglass; Classico is always green and Onda aquamarine.

### Differences from the iPhone
- Seaglass for Windows starts in Classico, the look it always had, and an existing installation keeps it. The iPhone starts in Seaglass.
- The bar at the top (back, forward, search and the account) stays in every style. The Seaglass player keeps the Windows bar's buttons (karaoke, tempo, timer, full screen), and its progress line can be clicked to jump.

## 1.5.4 (2026-12-15)

### Changed
- **A new icon**, as on the iPhone, the Mac and Android: a dark music note, its flag a wave, on a round badge in Seaglass's colours. It shows on the window, the taskbar, the notification area, the desktop shortcut and the installer.

## 1.5.3 (2026-11-17)

### Fixed
- **After an update, opening Seaglass said "Error opening … Seaglass.cfg: No such file or directory"**, and kept saying it on every launch: "Riavvia e aggiorna" started the installer, and quitting started it a second time. The second copy waited two minutes for the new app to quit, gave up, and wiped the app's folder while the new app held its files. The app now starts the installer once; setup never touches the files while the app still runs (it stops after the wait instead), and a copy of an update that is already installed whole does nothing. If your Seaglass shows that error now, run the latest Seaglass-Setup.exe once: your library is kept.

## 1.5.2 (2026-11-17)

### Added
- **The installer fetches what Seaglass needs from Windows**, on a new install and on every update (the app's own silent one too): the Microsoft Visual C++ runtime (ONNX Runtime's library, for the karaoke) and Microsoft Edge (Spotify's sign-in; Windows 11 has it, a Windows 10 may not), each only when the computer lacks it. Setup downloads Microsoft's own installer, checks that it is signed by Microsoft, runs it (Windows asks for permission once) and waits up to ten minutes for it. If one can't be installed, setup says so and goes on, so an update never leaves the app closed.

### Fixed
- **The karaoke failed on a computer without the Visual C++ runtime** ("UnsatisfiedLinkError … onnxruntime.dll", as on a freshly installed Windows): ONNX Runtime is now loaded from a folder of its own beside the runtime's DLLs that FFmpeg's package carries, so it no longer depends on the computer having them.
- **The space bar did nothing** in 1.5.1: it is now taken before whatever has the focus (a focused button took it as a click, or nothing got it), once per press (holding it doesn't toggle again and again), and every text field in the app keeps its spaces.

## 1.5.1 (2026-11-17)

### Changed
- **The player's buttons are in groups**: in the bar and in the full player, what the right side shows (In riproduzione, Testo, Coda), the sound's tools (Karaoke, Tempo, Timer) and the volume are set apart by thin lines, with room between them, instead of one row of eight icons.

### Added
- **The space bar plays and pauses**, anywhere in the window except where you are typing (a text field keeps its spaces).

### Fixed
- **The keyboard's media keys (play/pause, next, previous, also the ones on Fn + F keys)**: the app's keyboard hook now also takes them with Alt held, writes in the app's log whether it was installed ("Media keys: …"), and if the hook misses a press the window takes it instead (never both). If they still do nothing on a computer, that log line says why.
- **When the karaoke can't separate a song, it says why**: the message now ends with the kind of error and a few words of it (the full line is in the app's log, "Registro dell'app" in Settings), so a report can say what went wrong on that computer.

## 1.5.0 (2026-11-17)

### Added
- **AutoMix's options, as on the iPhone and the Mac** (Settings › Audio, under "AutoMix · Beta"): "Mix dal vivo" (off, AutoMix plans as it did before these options), "Stile" (Automatico, Blend, Taglio, Dissolvenza), "Durata del mix" (Breve up to 8 bars, Normale 16, Lunga 32), "Variazione di tempo" (Delicata, Normale, Ampia: how far apart two tempos may be for a mix on the beat, 4, 8 or 12 %), "Equalizzazione automatica" (off: only the volumes change), "Tieni l'album intero" (an album's songs played in order run on gapless), and "Mix Lab" with "Passaggio dei bassi", "Dissolvenza sul beat" and "Stile per energia". A change plans the queued next mix again at once.
- **"Avanti"**: what Next does while AutoMix plays: Taglio (as before), Mix veloce (the next song comes in over 3 seconds) or Mix a tempo (over one bar, from the playing song's next downbeat). Early in a song the next one is opened at once; if it isn't ready within 3 seconds, Next cuts as before.
- **"Segna il mix sulla barra"**: the progress bar shows a mark where the next mix or crossfade will start.
- **"Radio automatica"**: off, the queue ends instead of going on with songs like the last one.

- **Karaoke AI, as on the iPhone and Android** (Premium, the microphone button in the player bar and the full player): "Senza voce" takes the voice out of the song, "Solo voce" keeps it alone, "Intensità" Leggera, Media or Piena. The vocals are separated on this computer by the same model (UVR MDX-Net Voc_FT, 64 MB, downloaded once the first time, checksum checked) with ONNX Runtime, a piece of about 6 seconds at a time from where the song plays; the song goes on meanwhile and the karaoke comes in once the separation is far enough ahead, saying how far it is. The next song is separated while this one plays, so its karaoke is there from its first note. The newest three songs' separation is kept (in the cache), songs of 15 minutes or more aren't separated. The karaoke is taken from the app's own decode of the whole song, so it is on the engine's frames exactly, and it comes in and goes out over 20 ms: no click when it starts or stops. It is applied where each deck hands out its frames, so Tempo's time stretch (checked) and the crossfades go through it too.
- **The installer fetches the runtime the karaoke needs**: on a new install, when the Microsoft Visual C++ runtime (ONNX Runtime's library needs it; FFmpeg's already brings its own) isn't on the computer, setup downloads Microsoft's installer, checks that it is signed by Microsoft and runs it (Windows asks for permission once). A computer that has it is left alone, and so is an update (the app's own silent one: no permission prompt out of nowhere). If it can't be installed, setup says so and goes on: Seaglass works, only the karaoke needs it.

### Changed
- **Tempos are matched as on the Mac**: "Normale" matches songs up to 8 % apart in tempo (1.4.0 allowed about 25 %: wider gaps meant a stretched song); "Ampia" up to 12 %. Each song still covers half of the gap. Turn "Mix dal vivo" off to plan as in 1.4.0.
- AutoMix now analyses 80 seconds at the end and at the start of each song (it was 60), so a "Lunga" mix of 32 bars fits; songs analysed before keep working, and are analysed again only when "Lunga" needs the longer window.

### Not on Windows yet
- "Mix armonico" (keys), "Voci pulite" and "Coda d'eco" of Mix Lab: they need key and voice detection and an echo that the Windows engine doesn't have.

## 1.4.1 (2026-11-16)

### Fixed
- Buttons never break their label across lines any more ("Rina / mina" in a narrow playlist page): the buttons under a playlist's, an album's or an artist's title go on to a second line as a whole.

### Changed
- Seaglass for Windows is on the website and in the README, with its download; each Windows release now updates the website's "Download for Windows" to point at it.

## 1.4.0 (2026-11-16)

### Changed
- **AutoMix mixes songs further apart in tempo, as on the iPhone**: the two songs now meet halfway between their tempos, each changing by at most 12 %, so tempos up to about 25 % apart are mixed on the beat (148 → 120 or 120 → 97 BPM were plain crossfades: only 12 % in all was allowed, all of it on the next song). Over the 16 beats before the mix the song playing glides to the meeting tempo; both play at it during the mix; over the 16 beats after it the next song glides back to its own tempo, then plays untouched. Checked for steps, clicks and loudness jumps before, during and after the mix.

### Added
- **The mix banner**: over the player bar, "Mix tra 8 s" in the last seconds before an AutoMix mix, then a bar filling as the mix goes ("Mix in corso", or "Dissolvenza in corso" for a crossfade), with the next song and how it comes in.
- **Ricerche recenti**, as on the iPhone: with the search field empty, what you searched for (Enter) and what you picked from the results (songs, artists, albums, playlists), newest first, at most 20. A click plays or opens it again, right-click opens a song's menu, × removes one, "Cancella ricerche recenti" removes all. They stay on this computer only.
- **"+" says where the song went, as on Spotify**: "Aggiunto a Brani preferiti" at the bottom of the window with "Cambia", which opens "Salva in": Brani preferiti and your playlists to tick (or a new one). The tick of a saved song in the player bar opens "Salva in" too; the heart in lists says "Aggiunto a" / "Rimosso da Brani preferiti".

### Fixed
- Right-click on the search's top result, when it's a song, now opens its menu, as on any song.

## 1.3.2 (2026-11-16)

### Fixed
- **Updating could still leave Seaglass unable to start** ("Error opening ... Seaglass.cfg"): 1.3.1's installer started again outside the app at once, while the app was still quitting (it takes some seconds). Windows can't close Seaglass for the installer, so the files the app still held couldn't be replaced and the install stopped after deleting the others. An update now waits for the app to have quit before touching anything. Checked in Windows 11 with the real sequence (the installer started by the app, the app quitting 8 s later): 1.3.1's installer left 48 of 53 files and no Seaglass.cfg, this one installs every file.

## 1.3.1 (2026-11-16)

### Added
- **Your whole Spotify account** (Premium): "Accedi a Spotify" in the import window signs you in to Spotify in a Microsoft Edge window (once; Seaglass keeps that Edge profile of its own, "Esci da Spotify" forgets it), lists your playlists, private ones and those in folders too, and imports the ones you tick, every song, past the 100 of a public link. The songs are looked up with the same rules as a link or a file; one playlist ends on the same summary.

### Fixed
- **An update could leave Seaglass unable to start** ("Error opening ... Seaglass.cfg"): the app's launcher closes everything it started when the app exits, the installer among them, so it was stopped halfway through replacing the app. An update now restarts its installer outside the app first, so it finishes. Updating from 1.3.0 goes through this new installer, so it is covered too. If Seaglass already won't start, run the installer from the releases again.
- **"Riavvia e aggiorna" came seconds after the download bar was full**: the downloaded installer was read whole again to check it. It is now checked while it downloads, and the button comes with the full bar.

## 1.3.0 (2026-11-16)

### Added
- **Playlists from Spotify and Apple Music** (Premium, as on the iPhone): "Importa da Spotify, Apple Music o YouTube" (in Playlist, and in the library's "+") takes the link of a public playlist or album of Spotify, Apple Music, YouTube or YouTube Music (also with text around it, as apps share them, and Spotify's short links). Each song is looked up on YouTube Music with the iPhone's rules (the same title and artist, the same version: no live or remix in its place, a similar length), four at a time, saying how far it got.
- **Long Spotify playlists from a file**: Spotify's public page shows only the first 100 songs, so a whole playlist comes from a file, as on the iPhone: a CSV made by Exportify (the dialog opens exportify.net, where you sign in with Spotify and download any playlist whole) or Playlist1.json from Spotify's account data (you choose which of its playlists).
- **The import summary**: the songs now in the playlist, the ones to check (not found, search failed, the same recording twice, podcast episodes, unavailable rows) and, for each one not found, YouTube Music's likely recordings to choose from; the chosen one goes where it stood in the original. When Spotify's page may have stopped at 100 songs, the summary says so.

## 1.2.0 (2026-11-15)

### Changed
- **A new look, close to Spotify's**: black around three rounded panels, each border dragged to resize them (sizes kept from one launch to the next): "La tua libreria" on the left (liked songs, downloads, history, your songs and your playlists, shrunk to its covers when dragged narrow or when its title is clicked), the page in the middle, and on the right "In riproduzione" (the cover large, the song, "Informazioni sul brano", what comes next and AutoMix's plan), the queue or the lyrics. Home and the search sit in the middle of the top bar; settings and the account on the right. The player bar is laid out as Spotify's, and fits narrow windows (the song's title gives way, never the buttons).
- **Readable everywhere**: every text colour reads at least 4.5:1 on its background, the Mood tiles are darkened under their white names, light accents are darkened on the light theme, text on the accent is black or white as reads best, and long folder paths no longer push "Rimuovi" into a column of single letters.
- **The full player** (the cover in the bar, or the new full-screen button): the cover's colour behind it, previous, play or pause and next large in the middle with shuffle and repeat, the progress, and the buttons for the lyrics, their translation, the queue, Tempo, the sleep timer and the volume; the lyrics or the queue beside the cover.
- **The equalizer is in Settings**, drawn as Spotify's: six points on a curve, each dragged up or down.
- **AutoMix mixes much more often**: its plan follows the iPhone's, matching beats when the tempos are up to 12 % apart (they had to be within 6 %, so most pairs of songs got a plain fade), over 16 bars when they're close, the next song fully in by the bass swap on the middle downbeat; the mix starts on its planned downbeat to the sample (it could start up to 21 ms late, enough to hear the two kicks apart); if the next song isn't ready in time (the network), a crossfade instead of a mix out of step. Crossfades follow the iPhone's too: longer into a song's own fade-out, on a downbeat. The queue, the "In riproduzione" panel and the full player show what AutoMix is doing ("Analisi dei brani…", "a tempo, 8 battute", "dissolvenza di 9 s").
- **Tempo** as the iPhone's: the song's BPM, the change to a tenth of a percent (− and +), "Reimposta", the range (±8, 15, 25 or 50 %), and a real "Blocca tonalità" switch: on, voices keep their pitch; off, faster is higher, as on a turntable (before, the panel only said "Blocca tonalità").
- Video thumbnails are shown without their black bands.

### Added
- **Lyrics translation** (Premium, as on the iPhone): "Traduci" by the lyrics (in the panel and in the full player) shows each line's translation under it, in the app's language or the one chosen. Windows has no translator of its own, so the Seaglass account service translates them; it needs you signed in.
- **Registro dell'app** (Settings → Informazioni): a short diary of songs that couldn't play and of AutoMix's choices, to send with a screenshot when something goes wrong. It never holds tokens or addresses.

## 1.1.0 (2026-11-15)

### Added
- **Tempo** (Premium, as on the iPhone): the player bar's speed button plays the music from 15 % slower to 15 % faster with the key locked (the note stays the same), until you reset it. While it's not at 0 % the songs follow without a crossfade or a mix, which would change the speed while heard.
- **Last.fm**, as on the iPhone: Settings → Last.fm with your own free API key, the account authorised in the browser, "now playing", and each song scrobbled after half of it or 4 minutes; scrobbles that can't go wait (even with the app closed) and go later in batches. The shared secret and the session are protected by Windows (DPAPI).

## 1.0.0 (2026-11-15)

Seaglass for Windows, rebuilt from scratch: the first version played nothing.

### The app
- **The Mac app's layout**: the sidebar with search and the library, the pages with back and forward, the player bar, the queue and the synced lyrics beside the page, and the full player (the cover large, the lyrics beside it).
- **It plays**: YouTube Music's Opus and AAC streamed in pieces as on the iPhone (seeking anywhere at once), downloads, and your own songs (MP3, FLAC, M4A, WAV, OGG, Opus…), decoded by FFmpeg. Songs follow without a gap, or with a crossfade of 1 to 12 seconds; "Volume uniforme" brings them to the same loudness.
- **Catalogue**: Home (Scelti per te, Mood, recent songs), search as you type (top result, songs, artists, albums, playlists), artist, album and playlist pages, Informazioni sul brano (label, release date, credits).
- **Library**: liked songs, playlists (create, rename, delete, reorder, import a YouTube Music link, save one from YouTube Music), downloads, history, your own songs from the folders you choose (only read, never changed).
- **AutoMix** (Premium, as on the iPhone): each song's first and last minute analysed (tempo, beats, bars, where the sound starts and ends), and the next song brought in as a DJ would: on a downbeat, the tempo moving gradually from one song's to the other's across the mix, the bass passing over half way, the song going out filtered; songs without a beat get a long blend, songs that fade out by themselves meet the next one in their fade. After the mix the song is heard exactly as it is (tested sample by sample, with no step and no jump in level across the mix).
- **Player**: shuffle, repeat (all, one), Riproduci dopo and Aggiungi in coda, the queue to reorder, the radio of the last song when the queue ends, the sleep timer, the equalizer with Spotify's presets, the audio output to use, the quality.
- **Account**: sign in through the account page and the library (liked songs, playlists, history) is the same as on the iPhone and the Mac, merged by the iPhone's rules (only what you removed elsewhere is removed here).
- **Windows**: the notification area (the music goes on with the window closed), the keyboard's media keys even with the window closed, start with Windows, keyboard shortcuts (Ctrl+P, Ctrl+←/→, Ctrl+↑/↓, Ctrl+L), light and dark theme, the accent colours, the 11 languages of the iPhone app.

### Installing and updating
- **An installer** (`Seaglass-Setup.exe`) instead of a zip: for your user only, without administrator rights, it asks whether to put an icon on the desktop (and whether to start with Windows), and uninstalls from Windows's Settings, leaving your library.
- **Automatic updates** from Seaglass for Windows's own releases (`windows-v…`, never the iPhone's): once at launch and every hour; the new installer is checked (size and SHA-256 as GitHub gives them) and installs silently when you restart or quit, opening the app again.
