# Changelog (Android)

## 0.22.3 (2027-01-02)

### Changed
- A free Seaglass account is required. Existing sessions and local libraries carry over.

## 0.22.2 (2027-01-01)

### Changed
- **Account** uses the requested name consistently across languages, with adapted scripts.

## 0.22.1 (2026-12-31)

### Changed
- **Material You** follows Metrolist's layout, with floating Home and Library navigation, a separate Search button, compact library tiles, and controls and lyrics arranged around the cover's colors.
- **Listen Together and recognition** use tonal surfaces, with separate host and join forms and a centered listening button. The room explains how the host's AutoMix and crossfade settings apply.

## 0.22.0 (2026-12-31)

### Changed
- **Material You** is the third appearance, including the player, lyrics, library, playlists and Settings. It follows Android's system colors where supported and has its own light and dark palettes. If you had Onda selected, Material You opens next time.
- **Saved playlists** appear first on Home in all three appearances. Up to six appear as compact tiles with covers in two columns, with the most recently opened playlists first.
- **Karaoke** reuses its audio buffers, uses a lower-memory model session on devices with less RAM, and prepares a continuous stretch ahead of playback when separation takes longer.
- **AutoMix and crossfade in Listen Together.** The host's device plays transitions according to their playback settings. Guests listening on their own devices follow the host's track and position.

### Fixed
- **AutoMix preparation** analyzes the windows needed for the transition. Its status clears when the queue changes or when there's no longer time to prepare a mix.
- **Karaoke** works with mono audio streams and aligns the voice even when Opus or AAC delivers short buffers.

## 0.21.1 (2026-12-31)

### Fixed
- **AutoMix can recover from incomplete audio.** An interrupted copy is no longer kept for future analyses. If preparing a transition fails and enough time remains, the player tries again once.
- **The queue shows when AutoMix is preparing a mix.** It shows the chosen transition once it is ready, with a plain crossfade still available when a mix cannot be prepared in time.

## 0.21.0 (2026-12-30)

### Added
- **Podcasts.** Look for one, or browse them by topic; follow it, and its new episodes are in the library, under Podcast. An episode goes on from where you left it, at the speed you choose (0.5× to 2×), with 15 seconds back and 30 forward, its chapters and its description. Episodes can be downloaded as songs are. They stay out of your statistics, your mixes and AutoMix.
- **Modalità serata**, in Impostazioni › Riproduzione. AutoMix as a DJ who builds a whole evening: long, soft mixes at first, then the dance floor, then short ones and cuts for the peak. Follow the evening over 1 to 4 hours, or choose the moment yourself. The coming songs are put in order too: tempos close together, keys that go well, energy that rises in waves; the next song, and those you added with "Riproduci dopo", stay where they are. Part of Premium, as AutoMix is.
- **Ordina per il mix**, in a playlist's menu: its songs in the order that mixes best, or from the calmest to the most energetic, each with its BPM, key and energy. It is saved as a new playlist; yours stays as it is.

Only songs that are downloaded, or already played with AutoMix, can be put in order: the others stay where they are, and nothing is downloaded for it.

### Fixed
- The listening statistics button in the monthly recap avoids the glass effect that can stall rendering when the player covers part of it.

### Not the same as on the iPhone
- "Ordina per il mix" has no preview of the passages, and Modalità serata's mixes have no echo: AutoMix on Android doesn't make them.

## 0.20.0 (2026-12-30)

### Added
- **New songs download by themselves.** A song added to a playlist that is all on your phone (by you, from another device, or by Spotify's sync) downloads on its own, on Wi-Fi and while there is room. The playlist's menu, or Preferiti's, has the switch, "Scarica i nuovi brani"; a song you delete isn't downloaded again.
- **Listening statistics.** From the recap of your month: how much you listened each day, at what times, and on which days of the week. Touch a day to see its songs. All worked out on your phone.
- **The songs you recognized, in a list**, under the button of "Riconosci un brano": open one again, take it out, or clear them all. The list stays on your phone.
- **Write or correct a song's lyrics**, from "Fonte del testo". Change the words and the timing stays; or paste lyrics with their own timing (.lrc). Your version stays on this phone, and you can go back to another at any time.
- **Search in the settings.** Type "bassi" or "AutoMix", and go straight to that setting.
- **A room at every launch, if you like.** Impostazioni › Riproduzione › "Apri una stanza all'avvio" (off until you turn it on) opens a room of Ascolta insieme each time you open Seaglass, ready for the link to be sent. While a room is open the songs follow one another without AutoMix or a crossfade, as in any room. While you are alone in it, music stopped by a phone call or by headphones pulled out starts again from where it was.

## 0.19.0 (2026-12-30)

### Added
- **Playlists imported from Spotify stay in step with it**, as on iPhone, iPad and Mac: a song added or removed on Spotify is added or removed here, and what you add yourself stays. It happens while Seaglass is open, and can be turned off when you import. The playlist's page says which Spotify playlist it follows and when it was last checked, and "Scollega da Spotify" stops it. With a Seaglass account the links are the same on all your devices.
- **A pasted link finds its song.** Paste a link to one song from Spotify, Apple Music or YouTube in Cerca, and Seaglass finds it.
- **Your music in a file.** One playlist, or the whole library, can be exported to a file and imported again, with the very same songs.

### Fixed
- **AutoMix looked chosen while every song crossfaded.** AutoMix is part of Premium: without it, or with the free trial over, the songs crossfade, but Impostazioni › Riproduzione still showed AutoMix as the choice. Now it shows what really plays, and says that AutoMix is part of Premium, as on the iPhone.
- When AutoMix can't analyse two songs, "Ultimo passaggio AutoMix" says so, instead of looking like a crossfade AutoMix had chosen.

## 0.18.3 (2026-12-27)

### Fixed
- **AutoMix and the crossfade cut the music, and the next song started over.** Only the first transition after opening Seaglass was right: from the second on, the player that keeps the outgoing song going started seconds too early, so the crossfade didn't happen or the mix came in out of place. And with a slow connection, the next song could stop at the end of a mix and begin again from its start. Now:
  - every transition begins only when both songs are there and in step; if the next one is late, the crossfade is shorter, or the song simply plays to its end and the next one follows;
  - after a mix the next song goes on from where it is: if the connection breaks off, it waits there instead of starting over or being skipped;
  - the songs load a little further ahead.
- During a phone call, or while a navigator speaks, a mix under way went on playing over it. It stops, and the song goes on afterwards.
- If a transition can't be played, Impostazioni › Riproduzione says why under the last one.
- **Spotify's page that stayed still after the sign-in** ("nothing asked … 10%"): when the page doesn't answer, Seaglass asks for it again, up to three times, instead of waiting a minute for nothing. If it still doesn't open, the message says so, with what is known of the phone's connection.

## 0.18.2 (2026-12-26)

### Changed
- **After signing in to Spotify, the playlists are read with more patience** ("libraryV3: not sent by the player"). Seaglass now lets Spotify finish the sign-in before it opens your library, opens it once more if Spotify's page behaves as if nobody had signed in, and waits up to a minute instead of half on a slow phone or connection. If it still fails, the message says what the page was doing, so a screenshot is enough to find out why.

## 0.18.1 (2026-12-26)

### Fixed
- **"Accedi a Spotify" answered "Ops, qualcosa è andato storto" after the email.** Spotify's page now starts by sending a code to your email, and inside an app it fails. Seaglass opens the page that asks for email and password instead. If you sign in to Spotify with Google, Apple or Facebook, the page says how to create a password.
- **YouTube Music refusing the searches while importing (403).** It answers so many searches and then refuses them all for a while. Seaglass now asks for fewer at a time and waits longer if it is refused again, also after being closed; with the import's summary open, **it looks up the missing songs by itself** when the wait is over, and says at what time. The alternatives for a song do the same, instead of saying that there are none.
- An artist with a comma in the name is no longer taken for two when importing from a Spotify link.

### Not the same as on the iPhone
- On iPhone, iPad and Mac, Spotify playlists stay in sync after the import. On Android they are still imported once.

## 0.18.0 (2026-12-26)

### Added
- **Google Cast**: the music on a Chromecast, a television or a speaker of your home. Tap the output button in the player and choose it under **"Ascolta su"**, where the headphones and the other outputs are too; the song goes on there from where it is, and the phone is the remote: queue, play, pause, next, volume, the notification and the lock screen too. "Questo dispositivo" brings it back.
  - On the device the songs follow one another plainly: no AutoMix, crossfade, equalizer, karaoke, uniform volume or changed speed. Your own files can't be sent and are skipped.
  - In a room the music stays on each person's own device, so joining one ends it.
  - If the device goes away, the music waits here, paused.
- **"Ascolta insieme" has a page for the room**: who is in it, the song playing and what comes next, with who added each song. The queue is the same for everyone, on iPhone, iPad, Mac, Android and Windows. "Aggiungi brani" searches without leaving the room; the songs can be moved and removed, and the player's queue shows the room's.
- **"Dove vuoi ascoltare?"** Joining a room, choose whether the music plays on your device too or only on the other person's: next to each other, you don't hear it twice. Yours then stays silent, and you still see the queue and choose the songs.
- **Rooms nearby.** With "Dispositivi vicini" on, Seaglass finds the rooms open next to you over Bluetooth and asks whether to join. It is off until you turn it on, and it has to be on on both devices, with Seaglass open. Only the room's code goes on the air. On Android 11 and earlier the system wants the location permission for this; Seaglass doesn't read where you are.
- **"Invita"** gathers the ways into the room: the link, the devices nearby and a **QR code** to point a phone's camera at.

### Not the same as on the iPhone
- iPhone, iPad and Mac send the music with AirPlay, not Google Cast.

## 0.17.0 (2026-12-26)

### Added
- **"Ascolta insieme"**: open a room and send its link, or its six-letter code, and everyone in it hears the same song at the same moment, each on their own device: Android, Windows, iPhone, iPad and Mac together. No account is needed. It is in Impostazioni › Ascolta insieme and in the player's ··· menu; in a room, the top of the player says who you are listening with.
  - Everyone can pause, skip, choose songs and change the queue, from the notification, the headphones and the car too. Whoever opened the room can keep that for themselves.
  - Whoever runs the room can leave: it passes on to someone else and the music goes on.
  - A phone call, headphones pulled out, the sleep timer and "Pausa quando il volume è a zero" stop only your phone. After the call you are back where the others are; otherwise "Riprendi con gli altri" takes you there.
  - A room's link opens Seaglass, which asks before joining.
  - In a room songs change without AutoMix or crossfades, without repeat and at normal speed, so the devices stay together. Files on your phone play only for you.
  - The room gets only the name you type and the queue, and deletes them when it closes. The music never goes through it.

### Fixed
- With the equalizer, "Modalità notte" or another sound option on, a change of speed (**Tempo**, or the end of an AutoMix mix) made a faint click. Karaoke no longer lets the voice back for a moment either.
- Long button titles, such as "Riproduci" in German, were cut off on narrow phones.

## 0.16.0 (2026-12-25)

### Added
- **Home screen widgets**: "In riproduzione" (cover, title, previous, play and next; it stretches from a small square to a bar) and "Avvio rapido", as on the iPhone (Preferiti shuffled, the last playlist, a radio). They work with Seaglass closed too, and nothing runs in the background for them.
- **Android Auto**: Seaglass on the car's screen, with "Per te" (take up where you left off, Preferiti, last playlist, radio, picks), your playlists, the downloads and the recent songs; search by voice ("metti … su Seaglass"). Android Auto shows apps from outside Google Play only with **"Origini sconosciute"** turned on: Android Auto's settings, tap the version, then "Version and permission info" ten times, and OK; the option is in the developer settings of the ⋮ menu.
- **Recognise a song** (Premium), as on the iPhone: the button beside "Home" and "Cerca" listens for ten seconds and says what is playing around you, to play, save, download or add to a playlist. Only the sound's fingerprint is sent, never the recording. The microphone is asked for at the first tap and used only while listening.
- **"Il tuo anno"**: the year in one picture to share, with the minutes, the artists, the songs and the month with the most music. The monthly recap has the same picker. From now on Seaglass keeps every listen: it used to forget those before the last 3000.
- **Lyrics**: in **Latin letters** under each line, for Russian and the other Cyrillic languages, Greek, Korean and Chinese (Impostazioni › Testi); **"Tempo del testo"**, to move a song's lyrics earlier or later, half a second at a time, remembered for the song; **"Condividi una strofa"**, up to five lines as an image with the cover.
- **"Non consigliarmi più …"** in a song's menu: that artist no longer shows up in radios, mixes and suggestions. Albums, playlists and searches you open yourself still play it. Impostazioni › Artisti nascosti brings it back.
- **ListenBrainz**, the free and open alternative to Last.fm: paste the token of your page there. Both can be on. Listens made offline wait and go later.

### Changed
- **The sleep timer brings the music down little by little** in its last twenty seconds instead of stopping it at once, and the volume is back where it was the next time. "Fine del brano" is as before.

### Fixed
- Glass buttons and boxes took their inner margins twice: some were taller or narrower than meant.

### Not here yet
- Japanese lyrics in Latin letters: writing them needs a dictionary Android doesn't have.

## 0.15.0 (2026-12-25)

### Added
- **Playlists from your Spotify account**, as on the iPhone: Library, **+**, "Importa dal tuo account Spotify". Sign in on Spotify's own page (Seaglass never sees the password), tick the playlists, and each becomes a Seaglass playlist of the songs found on YouTube Music: private ones too, inside folders, and past the 100 songs of a link. The next time there is no need to sign in again; "Esci da Spotify" forgets the sign-in. Nothing is ever changed on Spotify. A Premium feature, as Spotify links are.
- Each playlist has its summary, with the songs to check and alternatives to choose. Once the songs are being looked up you can close the page: the import goes on as long as Seaglass stays open.
- **"Cerca di nuovo i brani mancanti"** in the summary of every import, as on the iPhone: when YouTube Music stops answering during a long import, the songs left are looked up again all together, and go where they stood in the original.

### Changed
- Imports look their songs up at an even pace after the first hundred, and stop asking once YouTube Music refuses: long lists used to have dozens of songs "not found", and the rest of Seaglass stopped working for some minutes with them.
- "Annulla" stops an import that is under way.

### Not here yet
- From the Spotify account only playlists are imported: liked songs, Spotify's own playlists of its Home, saved albums, followed artists, podcasts and keeping playlists in sync are on the iPhone, iPad and Mac only.

## 0.14.1 (2026-12-25)

### Fixed
- **"Dissolvenza incrociata" chosen while AutoMix's next mix was ready plays that very song's crossfade.** The mix already prepared used to play all the same, and so did a crossfade with the seconds of before. Turning transitions off counts at once too.
- **Songs of the same album crossfade as any others, for the seconds chosen**, as on the iPhone and Windows. They used to follow each other with no crossfade at all. AutoMix still leaves albums as they are.
- With less of the song left than the seconds chosen (after a jump near its end), the crossfade lasts what is left instead of being skipped.

## 0.14.0 (2026-12-23)

### Added
- **A welcome screen for the Seaglass account**, as on the iPhone. Opened without an account, Seaglass shows what one gives (the library kept safe, the same on every device, Premium free for 7 days) with "Crea account", "Accedi" and "Più tardi". The account stays optional: music, downloads and the library work without one, and after "Più tardi" (or Back) the screen comes back a week later, never at every opening. It isn't shown offline, or when Seaglass is opened from its notification or a link.
- "Crea account" opens the sign-up directly, and the screen links the privacy notice. The library already on the phone is merged with the account's, as before: nothing is lost.

## 0.13.1 (2026-12-23)

### Changed
- **Signed in to a Seaglass account, the app tells the account service its version and the look you use**, with the requests it already makes: no new ones, no device identifiers. The service also notes the days you use Seaglass. What is kept, why and for how long is in the privacy notice on the account page, and "Scarica i tuoi dati" includes it. Without an account nothing is sent. Not on the iPhone and Mac yet, whose requests already say the build.

## 0.13.0 (2026-12-23)

### Added
- **Lyrics word by word**, as on the iPhone: when LRCLIB has them timed that way, the words of the line being sung light up one after the other.
- **Choose where a song's lyrics come from.** "Fonte del testo", in the player's ··· menu and under the lyrics, lists every version found; "Prova un'altra fonte" goes on to the next one. The choice is remembered for that song.
- **Lyrics from YouTube Music too**, when LRCLIB has none (Impostazioni › Testi › Fonte dei testi).
- **Lyrics kept with the downloads**, to read without a connection (Impostazioni › Testi › Scarica anche i testi, on from the start).
- **AutoMix: Durata del mix and Passaggio dei bassi**, as on the iPhone. The length starts on Breve, which is how AutoMix has mixed on Android until now (the iPhone starts on Normale).
- **Mischia persistente**: with shuffle on, a queue that ends starts over in a new order, instead of the automatic radio. Off from the start. Not on the iPhone and Mac yet.
- **Pause when the volume is at zero**, resuming when you raise it. Off from the start.
- **Ferma la musica quando chiudi l'app** can now be turned off: the music goes on when Seaglass is removed from the recent apps, and stops from its notification.
- **Vibrazione a tempo**: the phone vibrates along with the music, where it can (Android 12 or later, on the phones that support it). Off from the start.
- **The phone's own audio effects** (Impostazioni › Audio): its equalizer or Dolby Atmos can work on Seaglass's music too, with a button that opens them. Off from the start.
- **New releases**: a notification when an album or single comes out by the artists you listen to most, looked for once a day. Off from the start.
- **Save the songs you listen to**: a song listened to at least halfway is downloaded, on Wi-Fi and while there is room. Off from the start; only you delete them.

## 0.12.0 (2026-12-23)

### Added
- **Try Premium free for 7 days.** With a Seaglass account, once: every Premium feature, AutoMix included, with no card and no renewal. It starts with a tap from any Premium feature or from Impostazioni › Account Seaglass, works on all your devices, and ends by itself. The account shows until when it runs.
- **Share a playlist** from its menu: a message with its songs (the first 30) and Seaglass's website, as on the iPhone.
- **Recommend Seaglass** (Impostazioni › Informazioni): a message with the website's address, to send to a friend.

### Changed
- The monthly recap's image shows Seaglass's website beside the name.

## 0.11.0 (2026-12-22)

### Changed
- **Seaglass and Classico have the iPhone's new looks** (its 1.49), on phones and tablets, in the dark and the light. Onda stays as it was.
- **Playlists, albums and artists take their colours from the cover.** In Seaglass's style the cover fills the top of the page and melts into a shade of its own colour, with the name big under it, one large play button and the others round beside it; on a tablet it glows behind the page. In Classico its colour washes down from the top, with a green play button on the right. The page's name shows in the bar once it has scrolled away. "Colori dalla copertina" off keeps the theme's colours.
- **Home in Seaglass's style** opens with the day's mix on a large cover (two on a tablet), the moods in a row, then the song you left and your playlists as covers. **In Classico** the shortcuts sit on its green, the day's mix has a card of its cover's colour with the songs it starts from and a button that saves it as a playlist, and the moods are at the bottom.
- **The library in Seaglass's style** has four tiles for your own songs (Download shows its progress), then the playlists or the smart collections as covers, in a grid or a list. Hold a playlist's cover to delete it. Classico shows three covers per row, with how many songs under each. The two share the choice between grid and list, which is remembered.
- **The player in Seaglass's style**: a larger cover, only back, play and forward in the middle, and everything else (lyrics, shuffle, tempo, output, repeat, queue) in one capsule, where what is on sits on a lighter disc. The sleep timer and the karaoke show between the times. Over the lyrics and the queue the song is a small header. The karaoke's button is over the lyrics and in "···".
- **The player in Classico** keeps the cover's colour down to the bottom, a plus saves the song (a tick once saved), and the lyrics' card shows its top at the foot of the screen.
- The top of the player says what is playing: the playlist, the album, the artist, the mix.
- In Seaglass's style the pages' background takes the colours of the song playing.

### Added
- **Shuffle lights up on the page that is playing**, in all three looks, and turns on and off there without stopping the song; "Riproduci" becomes "Pausa" on that page.
- Albums can be saved as a playlist from their page.

### Fixed
- Over the lyrics in Seaglass's style, the translation is a button in the header, where the heart is elsewhere, instead of covering the first lines.
- The player's background is blurred on Android 10 and 11 too, where the cover used to show enlarged and sharp.
- A song whose download failed no longer has its second line pushed to the right.

### Notes
- On the iPhone the keyboard now follows the app's light or dark mode. On Android the keyboard's colours are its own app's (Gboard's theme), so Seaglass can't choose them.

## 0.10.2 (2026-12-22)

### Fixed
- **AutoMix often mixed two songs out of step**, sometimes by half a beat (reggaeton above all, and songs that start without drums). The beats are now checked against the sound, as on the iPhone, and placed where the kick and the bass fall. Songs already analysed are analysed again.
- When the beat isn't sure where the two songs would play together, AutoMix no longer matches it: it switches on a downbeat, or fades, instead of playing two beats against each other. So there are fewer "a tempo" mixes, and more of them are in time.
- When a song slows down or loses its beat at the end, the mix may come up to 30 seconds earlier, where the beat is still steady (the iPhone goes up to 40).
- In some cuts, the song playing lost its bass a few seconds before the next one came in.

### Notes
- Deliberate difference: the iPhone fits the beats on the whole song, Android on its first and last minute, so Android also looks at each half of that minute on its own, and at the bass.

## 0.10.1 (2026-12-21)

### Fixed
- **Updates asked to be confirmed every time, on Android 12 and later too.** 0.10.0 didn't declare the permission Android wants before an app may update itself without asking. From this version on, once you have confirmed an update installed from Seaglass, the next ones go in by themselves.
- Tapping "Installa" while Seaglass was already downloading the same update in the background could fail with "Questo aggiornamento non è valido": the two downloads deleted each other's file. The second now waits for the first and uses its file.

## 0.10.0 (2026-12-21)

### Added
- **Seaglass installs its own updates** (Settings › Aggiornamenti). "Nuove versioni" chooses between **Installa in automatico** (the default) and **Avvisami**. Seaglass looks for a new version twice a day, and when you open it, and says so in a notification. With "Installa in automatico" it downloads the new version on Wi-Fi and installs it by itself when you aren't listening to music, the app is closed and nothing is downloading; your library stays. Before installing, it checks that the file is the one on Seaglass's GitHub release (its size and SHA-256), that it is Seaglass, a newer version, and signed with the same key as the app you have. "Seaglass x.y.z" installs a new version right away. The first time, Android asks once to allow Seaglass to install apps (only for its own updates) and to confirm the update; from then on, on Android 12 and later, the updates install without asking. On Android 10 and 11, Android still asks to confirm each one: a notification says when it's ready.
- **Livello del volume** (Settings › Audio, with "Volume uniforme"), as on the iPhone, and as on Spotify: "Volume forte" lets songs play up to -11 LUFS, "Volume normale" brings them to YouTube's -14 LUFS (as before) and "Volume basso" to -19 LUFS, for quiet rooms. Louder songs come down to the level and quieter ones stay as they are, so nothing is made louder or clips. A song's details say how much it is lowered. Local files play as they are.

### Changed
- **Tablets get the iPad's layout.** On screens at least 600 dp wide, Home shows three cards per row (four for the moods), the player keeps the iPad's width when the tablet is upright, with the cover, the controls and the lyrics card centred, and Settings stay at a readable width in the middle. Turned sideways, the player keeps its two columns.

### Notes
- Install this version (or a later one) from the browser, over 0.8.0 or 0.9.0 (no need to uninstall). The next ones install from the app.
- If Android says the APK "isn't compatible" with the installed app, that copy was signed with another key (a test build): uninstall Seaglass once, install 0.10.0 from the browser, and from then on the updates install over it.

## 0.9.0 (2026-12-20)

### Added
- **Tempo** (Premium), as on the iPhone: the player's tempo button opens a DJ app's tempo fader. Songs play up to 15 % faster or slower (or 8, 25 or 50 %, in "Intervallo"), by dragging the fader or nudging it with − and +; the dot beside it goes back to the song's own tempo. With **Blocca tonalità** on (the default) the voice keeps its pitch at any tempo; off, it changes with the tempo as on a turntable. Once the song is measured, the tempo shows in BPM. It stays for every song until it's reset; while the tempo is changed, AutoMix and the crossfade pause and the songs follow one another without a mix. Bit-perfect output plays the songs' own tempo.
- **Importa dal tuo account YouTube** (Library, beside "Importa playlist"), as on the iPhone: once your YouTube account is linked on your Seaglass account's page (it opens from here), choose which of its playlists to copy into the library, with your liked videos first. Seaglass only reads them, through YouTube's official API: nothing changes on your YouTube account. Imported again, a playlist gets only the songs added on YouTube since, at the end; what you removed or moved in Seaglass stays. It's free, as YouTube links are, and it shows up once the account service can link YouTube accounts.
- **Variazione di tempo** (Settings › Riproduzione, with AutoMix), as on the iPhone: how much the next song may speed up or slow down to match the beat of the one playing, without changing its key: 4, 8 (the default) or 12 %.

### Changed
- **The classic player's bottom row is Spotify's**, as on the iPhone, in Classico and Onda: where the sound goes on the left (the system's output switcher, with the headphones' or speaker's name in the accent), and the tempo, share and the queue on the right, with no pill. The sleep timer, the equalizer and the karaoke are in the player's "···" menu; the lyrics are the card under the player (and the lines under the cover, with "Anteprima nel player"). Back, or the chevron, closes the lyrics or the queue before the player.
- In Seaglass's style the player's row has the lyrics, the tempo, where the sound goes, the karaoke and the queue, as on the iPhone; the sleep timer and the equalizer moved to "···".

### Fixed
- **AutoMix mixed almost nothing but crossfades.** Songs whose tempos were more than 6 % apart (most pairs) got a plain blend. Now they are matched within "Variazione di tempo", from the tempo measured on the beats where the mix happens; and when the two tempos are further apart, AutoMix switches to the next song on the first beat of a bar, as a DJ's cut, instead of fading. The beats of songs with a steady tempo are found on a straight grid, so the mixes land on the beat (songs analysed by earlier versions are analysed again).
- The knob on the player's bar stayed at the start while the song played, until the bar was first touched.
- The sleep timer's dialog was dark in the light mode.
- **Downloading a song, an album or a playlist closed the app**, on every phone, since downloads arrived in 0.2.0: the download service asked Android for its notification channel's name with an empty resource, which throws, the moment it first started. The service now uses the channel the app creates itself. It also comes to the foreground on its own, so Android's refusals no longer close the app either (a restart in the background after the system closed the app, which Samsung's phones do often, or Android 15's daily time for downloads): the downloads then go on while the app is open. While they wait for a connection the service leaves the foreground, so the waiting doesn't use up that time. Downloads left unfinished resume as soon as the app is opened again; an error reading the list of downloads no longer closes the app.
- **After a crash**, the next launch offers to share what happened (the phone's model, Android's version and where in the app it stopped) through Android's menu, so it can be fixed. It is kept only on the phone and sent nowhere by itself.

### Notes
- The output switcher is Android's own: from Android 14 the system's switcher, on Android 10 to 13 the media output panel of the system, as its media controls open it.

## 0.8.0 (2026-12-19)

**Uninstall 0.4.3 before installing this version.** Seaglass for Android now has a new signature: the key that signed versions 0.2.0 to 0.4.3 was lost, so Android won't install 0.8.0 over them ("App not installed"). Uninstalling removes what 0.4.3 kept on the phone (favourites, playlists, downloads, settings), because 0.4.3 had no account sync. From 0.8.0 on, updates install over the app again, keeping its library, and signed in with a Seaglass account it is kept in sync with the account too.

### Added
- **Results as you type**, as on the iPhone: the search starts by itself once you pause, and the results before stay on screen until the new ones come. The search key still searches at once.
- **Ricerche recenti with covers**: what you picked from the results (a song, an artist, an album, a playlist) is kept with its cover, round for an artist, beside the searches you sent. A song plays its radio, a page opens, a search runs again; the × beside each one removes it. Up to 20, kept only on this phone. The searches saved by earlier versions are kept.
- **Last.fm** (Settings › Last.fm), as on the iPhone: with your own free API key and shared secret, connect your account on Last.fm's page in the browser (coming back to the app finishes the connection). Each song goes to Last.fm as "now playing", and is scrobbled after half of it or 4 minutes; scrobbles that can't go now wait and go later, 50 at a time. The secret and the session are encrypted with the phone's Keystore.
- **Importa playlist from Spotify, Apple Music and files**, as on the iPhone: paste the link of a public playlist or album of Spotify, Apple Music, YouTube or YouTube Music. For Spotify playlists over 100 songs, import Exportify's CSV or Playlist1.json from your Spotify account data (a file with several playlists asks which one). Each song is looked up on YouTube Music with the iPhone's rules, so a live or a cover isn't taken for the original. The summary shows what's in the playlist and what to check, with alternatives to choose from. YouTube links stay free; Spotify, Apple Music and files are Premium, as on the iPhone.
- **File locali**, as on the iPhone: Libreria › "File locali" plays the music copied on the phone (for example into the Music folder), read from Android's media library once you allow it; songs added later appear by themselves. Search shows them too, in "Sul dispositivo", above the results from YouTube Music.
- **The classic player's cards**, as on the iPhone: in Classico and Onda the player scrolls down from the cover and the controls to "Anteprima del testo" (four lines around the one being sung, on the cover's colour, with the translation's switch and "Mostra testo"), "Prossimi brani" (the next three, "Apri la coda"), the artist (photo, monthly listeners, biography, "Vai all'artista") and "Riconoscimenti" (who made the song, "Mostra tutto"). Pulled down at its top, the player still closes; scrolled into the cards, a drag down scrolls back first.
- **Anteprima nel player** (Settings › Testi): the line being sung and the next under the cover, in every style. Its room stays the same whatever the line, so the cover never jumps.
- **Segna il mix sulla barra** (Settings › Riproduzione), as on the iPhone: less than a minute before the transition into the next song, the player's bar shows where it will happen (AutoMix's mix or the crossfade), in cyan and purple under the part already played. On by default; it can be turned off.
- **Riepilogo del mese** (Libreria), as on the iPhone: the month's listening as a story card (1080 × 1920): the minutes, the listens and artists, the five most listened artists, the song of the month and the new discoveries, from what the listening log recorded on this phone. Choose the month, then share it through Android's menu or save it in the gallery (Pictures/Seaglass). A month with few listens or none says so.
- **Informazioni sul brano**, in every song's ··· menu: the artist, the album, the release date (or when the video went up), the length, the plays on YouTube, the label and ℗, the credits (composers, producers, musicians…, in the app's language), the description of videos that aren't in the catalogue, the download's size and how loud YouTube measures the song and what "Volume uniforme" does with it; "Apri in YouTube Music" and "Condividi".

### Notes
- The classic player's cards have no "Eventi dal vivo" yet (the iPhone's concerts card), and the monthly recap can't add Spotify's streaming history yet.
- Deliberate differences for phone songs: they blend into the next song with the plain transition, not AutoMix's beat-matched mix, and have no karaoke, radio, download, sharing or song info, which need the song on YouTube Music.

## 0.7.0 (2026-12-19)

### Added
- **Settings › Audio › Suono**, the iPhone's own sound, worked out in the app after the equalizer:
  - **Loudness dinamica** strengthens bass and treble when the volume is low, as the ear hears them at a high volume. It follows the music volume.
  - **Crossfeed per cuffie** brings a little of each channel to the other ear, as from loudspeakers, for records where an instrument plays on one side only. It works with headphones (wired, Bluetooth, and USB ones it recognizes), not on the speaker.
  - **Correzione cuffie** makes 53 popular headphone models sound neutral, with the curves AutoEq computed from published measurements. "Modello cuffie" recognizes the model from the headphones' name, or lets you pick it; the choice is remembered for each pair.
  - **Restauro alti** gives back, softly, the top octave that 128 kbps streams cut above 16 kHz, only when it is missing.
  - **Modalità notte** brings quiet passages up and loud ones down, for listening at a low volume.
  - **Modalità auto** comes on by itself in the car, with Android Auto or a car's Bluetooth (recognized by its name, or marked in "È un'auto"): it brings the voice back to the middle of the dashboard for the driver ("Posto di guida"), keeps quiet passages audible over the road ("Rumore della strada") and leaves a little headroom against the Bluetooth's distortion.
- **Your own equalizer curves**, as on the iPhone: "Salva come preset" keeps the curve with a name, in "I tuoi preset"; each one can be renamed or deleted from its ⋮ menu. Moving a point of a saved curve changes that curve.

### Notes
- With bit-perfect output on, the sound settings rest, as the equalizer does. Deliberate differences: the car is recognized by Android Auto instead of CarPlay; there is no "Audio spaziale Seaglass" (Apple's spatial audio).

## 0.6.0 (2026-12-19)

### Added
- **The iPhone's interface styles.** Settings › Aspetto › "Stile dell'interfaccia" chooses Seaglass (the glass, as until now), Classico (flat, in green, like the most popular streaming apps) or Onda (Classico's layout in a look of its own: the deep blue of the sea at night, still waves of aqua, blue and violet at the top of the pages, rounded type and shapes). In Classico and Onda the tabs are Home, Cerca and La tua libreria, and the settings are behind the profile: the round letter at the top of the main pages opens the profile menu, with Recenti and Impostazioni e privacy. Classico's mini player takes the cover's colour, over a bar that fades into the page; Onda's floats as a pebble, the round cover in a ring that fills as the song goes on, over a floating dock with a little wave under the chosen tab. Each style has its own Home (Classico: the quick access grid, "Continua ad ascoltare", "Recenti"; Onda: today's mix as a big card on the wave's colours, the other mixes as bubbles, the moods as capsules, the last songs in circles), library (Classico: a dense list with the filters, "Recenti" and a switch to the grid; Onda: the covers in cards, two to a row), settings rows and player (Classico: a flat play button and a line with a knob; Onda: a play button on the wave's gradient, a line that waves while the song plays and waves at the foot of the player).
- **Light mode.** Settings › Aspetto › "Modalità": Automatica (follows the phone), Chiara or Scura, in every style. As on the iPhone, Seaglass's player stays dark, on the cover's colours, while Classico's and Onda's follow the mode.

### Notes
- Deliberate differences: Onda's rounded type is Nunito (bundled, under the SIL Open Font License), as Android has no rounded system font like the iPhone's; the Home has no "Podcast" filter and the library's filters are only "Playlist", until Android has podcasts, saved albums and artists and local files; Classico's mini player has no AirPlay button.

## 0.5.0 (2026-12-19)

### Changed
- **The iPhone's look.** The pages have the iPhone's background, the theme's colour washed down from the top (no longer the playing song's colours, which stay in the player). The Home opens with the day and the greeting on a card, then where playback stopped (with how far it had got), quick access, the day's mixes, the moods in a grid with their symbols (the ones that suit the time of day first), "Scelti per te" and what was played lately. The Library is a list of coloured rows (Preferiti, Download, Cronologia), the smart collections and the playlists with their four-cover mosaic. Settings start with the account and list each topic with its coloured symbol and how it is set. The tab bar has the iPhone's order: Home, Libreria, Impostazioni, Cerca.

### Added
- **The Seaglass account**, as on the iPhone: Settings starts with the account. "Accedi o crea un account" opens the account page in the browser and comes back to the app signed in. Signed in, the liked songs, playlists and history are kept in sync with the account, a few seconds after they change and when the app opens, so the same library is on the iPhone, the iPad, the Mac, the computer and the phone. As on the other apps, only what was removed on another device since the last sync is removed here: a library emptied elsewhere, or songs the account doesn't take, never empty this phone. The account page shows the email, the plan and the last sync, with "Sincronizza ora", "Gestisci account" and "Esci" (the library stays on the phone). The sign-in is kept encrypted with a key in the phone's keystore and isn't copied to backups. Deliberate difference: the iPhone's preferences travel with the account but aren't applied on Android, whose settings are different; they are kept as they are for the other devices.
- **Daily mixes and a listening log**, as on the iPhone: the phone now remembers what was played, for how long and what was skipped (the last 3000 plays, kept only on the phone), and learns from it which songs and artists are liked. The Home shows "I tuoi mix del giorno", six mixes of artists the user likes with similar music, that change every day; "Scelti per te" and the moods use the same rules (songs skipped twice lately are left out, songs heard in the last week aren't picked again).
- **Smart collections** in the Library, as on the iPhone: "Ascoltati di recente", "Scaricati" and "Preferiti che ascolti poco", each with its rule in words.
- **Seaglass Premium**, as on the iPhone: AutoMix, the translation of the lyrics and the AI karaoke are part of Premium (the membership on Patreon, activated on the Seaglass website), and a short window says so when one of them is chosen without it. Without Premium, an AutoMix setting plays as crossfade. Premium stays active offline for 30 days after it was last confirmed.

## 0.4.4 (2026-12-15)

### Changed
- **A new icon**, as on the iPhone: a dark music note, its flag a wave, on a round badge in Seaglass's colours over near-black. With themed icons on (Android 13 and later), the launcher shows the note in the system's colours. The playback notification uses the same note.

## 0.4.3 (2026-11-11)

### Changed
- **AutoMix is marked as a beta feature**, as on the iPhone: it is new and still being tuned on many kinds of music. Settings › Riproduzione names it "AutoMix · Beta".

## 0.4.2 (2026-11-09)

### Fixed
- **Shuffle takes the whole playlist.** A song chosen from a list turned shuffle off, and turning it on shuffled only the songs after that one: a song chosen now keeps shuffle as it was (on: all the other songs shuffled after it, those before it in the list too), and turning shuffle on brings back every song of the queue not played yet, as Spotify and Apple Music do. "Riproduci" plays in order, "Casuale" shuffled.

## 0.4.1 (2026-11-08)

### Fixed
- **Songs added to the queue play next.** "Aggiungi in coda" put a song at the very end, after the rest of the album, playlist or radio, and with shuffle on anywhere in the order: it now goes right after the song playing and after the songs added before it, in the order they were added, as in Spotify's queue ("Riproduci dopo" still puts it first).
- **Shuffle shows the order it plays.** Shuffle now reorders the songs to come, as on the iPhone, so "Prossimi brani" lists them as they'll play; turning it off puts them back in their order. The songs added to the queue stay first.

## 0.4.0 (2026-11-08)

### Added
- **AI karaoke**, as on the iPhone: the karaoke button in the player takes the voice away from the song ("Senza voce") or keeps it alone ("Solo voce"), at three strengths (light, medium, full). The voice is separated on the phone by the same AI model the iPhone app uses (UVR MDX-Net "Voc_FT"), which downloads once (64 MB) the first time karaoke is used. The song keeps playing meanwhile: the separation starts where it plays, a few seconds at a time, and the karaoke starts as soon as it can stay ahead of the song to its end ("Karaoke: preparazione 35% · 12 s"), so the voice doesn't come and go; on a phone slower than the music, that's once the rest of the song is ready. Meanwhile the next song in the queue is separated too, so it starts in karaoke from its first note. The last three songs stay separated for next time. While karaoke is on, songs follow each other without AutoMix or crossfade, as on the iPhone.

- **Bit-perfect on more devices** (Android 14 and later): not only USB DACs but every output Android says can take it, such as USB-C headphones and dongles, USB docks and accessories, and on the phones whose makers support it, wired headphones, line and HDMI outputs. It's set on the output the music is actually going to, and follows it when that changes. When it can't work, Settings says why: Bluetooth always encodes the sound again; the phone's speaker and most wired headphones go through Android's mixer; or the device doesn't take the song's sample rate.

### Fixed
- **AutoMix mixes in time.** The next song no longer starts loud over the playing one and then drops out: another part of the player put it back to full volume just as the transition began. Beat-matched mixes are now rendered ahead of time into a file, as the iPhone app does, so the two songs' beats stay together sample for sample (the next song is time-stretched to the playing song's tempo, its pitch kept); the players only have to take over from the song and hand back to the next one, where each plays the same music.
- **The crossfade keeps one steady volume.** The two songs cross at equal power all along, with no swell in the middle or dip at the end; AutoMix's blends too.
- **Lyrics sit higher.** The line being sung is a fifth of the way down the lyrics, with the lines to come below it, instead of near the bottom.

## 0.3.0 (2026-11-05)

### Added
- **AutoMix**, as on the iPhone, now the default transition (Settings → Playback → Transitions). Each song's first and last minute are analysed on the phone, once: the tempo, the beats, the bars and where the sound starts and ends. Between two songs AutoMix then chooses:
  - **in time, like a DJ**, when both have a steady beat at close tempos (or at half or double): the next song comes in on its first downbeat at the playing song's tempo, the two play together for 8 or 4 bars while the bass passes from one to the other, the song leaving is filtered and fades, then the new song glides back to its own tempo;
  - **into the song's own fade-out**, when it fades by itself;
  - otherwise **a blend** on the last seconds of sound, with no silence left between the songs.
  Songs of the same album follow each other as on the album. The queue shows the next transition ("AutoMix · a tempo, 8 battute"), Settings → Playback the last one.
- The plain crossfade stays as a choice, from 1 to 12 seconds.
- **Equalizer**, as on the iPhone: Spotify's six bands (60 Hz to 15 kHz) and its 22 presets (Acoustic, Bass Booster, Bass Reducer, Classical, Dance, Deep, Electronic, Hip-Hop, Jazz, Latin, Loudness, Lounge, Piano, Pop, R&B, Rock, Small Speakers, Spoken Word, Treble Booster, Treble Reducer, Vocal Booster, and Flat), plus your own curve by dragging its points. When a preset raises frequencies, the overall volume comes down just enough not to distort. Settings → Audio → Equalizer, or the equalizer button in the player. With bit-perfect output on, it waits until that's off.

### Changed
- The crossfade and AutoMix share one engine: if AutoMix's analysis isn't ready in time, the songs crossfade instead of not mixing.

## 0.2.1 (2026-11-05)

### Fixed
- **Lyrics translation works.** In 0.2.0 it stopped at once with an internal error: the release build's code shrinking emptied the parts ML Kit looks up by name, so the language of the lyrics couldn't be recognised. When a translation can't be made, the lyrics now say so plainly.

### Changed
- **Clearer Settings.** Each topic shows how it's set under its name (the qualities for Wi-Fi and cellular, the transition, the translation language, the theme colour, the downloaded songs and the space they take, the version), so a page is opened only to change something.

## 0.2.0 (2026-11-05)

### Added
- **Downloads.** Songs, albums and playlists (also the favourites and your own playlists) download to the phone and play without a connection: "Scarica" in a song's menu, "Scarica tutta la playlist" on a page, with the progress beside each song and in a notification. Downloads resume after the app is closed. Library → Download lists them; Settings → Storage shows the space they take and deletes them.
- **Audio quality as on the iPhone.** Separate qualities for Wi-Fi, cellular and downloads: Maximum (Dolby or AAC 256 kbps when YouTube offers them, otherwise Opus 160 kbps), High (AAC 128 kbps), Medium (Opus 70 kbps), Data saver (HE-AAC 48 kbps). The player shows the format playing.
- **Dolby when available** (Dolby Digital Plus, and Dolby Atmos on phones that decode it), and **uniform volume**, which brings every song to YouTube's reference loudness.
- **Crossfade** between songs, from 1 to 12 seconds (Settings → Playback → Transitions). Songs of the same album follow each other without a fade.
- **Lyrics translation** on the phone: "Mostra traduzione" in the lyrics puts each line's translation under it; the language is recognised by itself, and its model downloads once, then works offline. Settings → Lyrics chooses the language.
- **Bit-perfect output to a USB DAC** (Android 14 and later), as in LastWave: the audio reaches the DAC unchanged, at each song's own sample rate, without Android's mixer.
- **Pull the player down to close it**, from anywhere on it (the artwork too), as on the iPhone; the mini player opens with a swipe up.
- Settings are a short list of topics, each with its own page: Audio, Playback, Lyrics, Appearance, Language, Storage, Updates, About.

### Fixed
- Closing Seaglass from the recent apps now stops the music, as on the iPhone; "Riprendi da dove eri" remembers where it was.
- After three songs fail in a row, playback stops instead of running through the queue.

## 0.1.0 (2026-11-05)

### Added
- **Seaglass for Android.** The first version of the app for Android 10 and later, built with Kotlin, Jetpack Compose and Media3, from the same YouTube Music catalog as the iPhone app:
  - Search for songs, artists, albums and playlists; artist pages (top songs, albums, singles, similar artists), albums and public playlists.
  - A song starts a radio of similar ones; "Radio automatica" keeps the queue going when it ends, leaving out hour-long compilations.
  - Background playback with the media notification, lock-screen and Bluetooth controls, and audio focus (calls, other apps, headphones unplugged).
  - Audio straight from YouTube: Opus at the highest quality, or AAC 48 kbps with "Risparmio", loaded in ranges so songs start at once.
  - Full-screen player on the artwork's colours, synced lyrics from LRCLIB (tap a line to jump to it), the queue, shuffle, repeat and a sleep timer.
  - Favourites, your own playlists (also imported from a YouTube or YouTube Music link), the listening history and "Riprendi da dove eri".
  - Home with daily "Scelti per te", moods and the songs heard lately.
  - **Liquid glass:** the tab bar, the mini player, the search field and the player's controls are glass that refracts what scrolls behind (Android 13 and later; frosted on Android 12).
  - The iPhone app's eleven languages, with Arabic right to left; Android 13 and later can pick the app's language in the system settings.
  - "Cerca aggiornamenti" finds new versions on GitHub.
- Links from YouTube Music (songs, albums, playlists, artists) can open in the app.

### For development
- The project is in `android/`; CI builds the signed APK, checks the YouTube Music code, the audio links, the lyrics and the translations against the real services, and takes screenshots on an emulator.
