# Features inspired by Metrolist (2026-12-25)

The owner pointed at Metrolist and, from the list of what Seaglass lacks, chose the first and second groups
without "In ascolto su Discord" and Windows's mini player ("vai, parti con il primo e secondo giro (no N.7) e
pubblica tutto"), to start once 1.54.0 (134) was on TestFlight. Metrolist is GPL-3.0: only its README and
release notes were read, never its code. Everything here is written from scratch.

Out: Android 0.16.0 and Windows 1.17.0 are released. The iPhone, iPad and Mac code follows, but **isn't
released**: `main` is 1.54.x, TestFlight only, until the owner says otherwise.

| | Android | Windows | iPhone, iPad, Mac |
| --- | --- | --- | --- |
| Home screen widgets, Android Auto | new | – | widgets already there |
| Year recap | new | new | new |
| Lyrics in Latin letters, moved earlier or later, a verse as an image | new | new | new |
| Song recognition | new | – | already there |
| Hidden artists | new | new | new |
| Sleep timer that fades out | new | new | new |
| ListenBrainz | new | new | new |

## Decisions

**Year recap.** The log keeps the last 3000 plays, and rewriting a longer one after every song would be slow. So the
plays that leave the log are appended to an archive (`ListeningArchive`: the same plays, one JSON line each), and leave the
log only once they're written there. If the app dies between the two, a play is in both and the recap counts it once.
They leave in groups of 200, so the archive isn't written after every song. Clearing the history, or a song from it,
clears it from the archive too. The recap says from when it counts: nothing is estimated. (The first idea, monthly totals,
could neither forget one song nor be read again by a better recap.)

**Lyrics.**
- *Latin letters*: Cyrillic, Greek and Korean by tables of our own, the same on every platform; Chinese (pinyin) by
  the system's transliterator, which Windows doesn't have: not offered there. Japanese needs a dictionary: only Apple's
  systems have one, so Android and Windows don't offer it. Arabic and Hebrew don't write their short vowels: not
  offered. A switch, for every song, remembered.
- *Timing*: half a second a step, ten seconds at most either way, remembered for the song (the last 500).
- *A verse as an image*: up to five lines the user picks, with the cover, title and artist, as the recap's card.

**Hidden artists.** Left out of what Seaglass picks (radios, automatic radio, daily mixes, "Scelti per te", moods,
new releases); an album, a playlist or a search the user opens still plays them. By name, on this device.

**Sleep timer.** The last 20 seconds fade, then playback pauses and the volume comes back for next time. It is a
volume of its own over the player's (`MixVolumes` on Android, `Engine.quiet` on Windows), so a mix under way fades as
well: never inside "Volume uniforme"'s gain, which is rendered into the mixes. "Fine del brano" stays as is.

**ListenBrainz.** The user's token from their ListenBrainz page, checked and kept in the secure store; the same
rule as Last.fm for what counts; listens that can't go wait in a file. New host: `api.listenbrainz.org`.

**Recognition on Android.** The iPhone uses Apple's ShazamKit for the fingerprint. Here it's computed by our own
code from the format's public description, checked against ShazamIO's reference signature (MIT), and sent to the same community service, under the same rules
(SECURITY.md): only on a tap, only the fingerprint, one request, no retry after a refusal. Premium, as there.

**Android Auto.** The playback service becomes a `MediaLibraryService`: Continua, Playlist, Preferiti, Scaricati and
the day's mixes. Only Android itself, Android Auto and Google's assistant may read the library through it. Apps not
from Google Play need "Origini sconosciute" in Android Auto's developer settings: the guide says so.

**Widgets.** The player (cover, title, previous/play/next) and quick play (Preferiti, Ultima playlist, Radio), as on
the iPhone. Updated by the player when something changes: no timer.

**Strings.** Android's and Windows's new texts are in `l10n-android` and `l10n-windows` for now: in the iPhone's
tables `check_localization.py` would call them unused until its code is on `main`. They move there with it.
