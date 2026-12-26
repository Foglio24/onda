# Ascolta insieme (2026-12-26)

The owner asked for the two items left of Metrolist's list ("continua con le novità rimanenti"): listening
together, and casting. This is the first one. Casting has a design of its own: it needs a decision of the
owner's first (SECURITY.md forbids custom trust managers, and a Chromecast's certificate is self-signed).
Metrolist is GPL-3.0: only its README was read, never its code.

A room with a link: everyone in it hears the same song at the same moment, each from their own YouTube Music
connection. On Android 0.17.0, Windows 1.18.0, and iPhone, iPad and Mac 1.53.5 (with downloads and Premium) and
1.55.0 (TestFlight only). Free for everyone, no account needed.

## What people see

- **Open a room**: type a name (remembered; the account's to begin with), get a six-character code and a link to send. What was
  playing goes on, and becomes the room's.
- **Join**: the link opens a page of ours with "Apri in Seaglass"; or type the code. Seaglass asks before joining: a
  link never replaces the music by itself.
- **In the room**: the code, who's there, who holds it, "Condividi", "Esci". The player says that it's a room and how many are in it.
- **Who chooses the music**: everyone, unless the holder turns "Tutti possono scegliere la musica" off. Pausing from the
  app or the notification is then for oneself only. A phone call, or headphones pulled out, never stop the others.
- **The holder leaves**: the first person who came in after them takes the room over and the music goes on. The holder can
  also close it for everyone.
- In a room there are no mixes or crossfades, no tempo change, no automatic radio and no repeat: the devices would drift apart. The
  equalizer, the karaoke and the volume stay each person's own.
- The phone's own files can't be shared (nobody else has them): they leave the queue on opening a room, and Seaglass says so.
- A song someone can't play is silent for them, and says why; they join again at the next one.

## Approaches

1. **A server that only relays, one device in charge** (chosen). The holder's player is the truth: it says what plays and
   where it is; the others follow. Little for the server to know, nothing to simulate, and the holder's own player can be anything.
2. *The server holds the clock and the queue.* Nobody in charge, but the server must know when songs end, and every app
   becomes a remote control of it. More code in the four places, for no gain that a user sees.
3. *Device to device (WebRTC).* No server for the messages, but one is needed to meet, and it fails on many mobile networks.

## The service (`server/account/src/rooms.mjs`)

One Durable Object per room (SQLite storage, so it runs on Cloudflare's free plan; WebSocket hibernation, so a quiet room
costs nothing). The free plan's daily limits hold for the whole account: past them rooms don't open until midnight UTC, and the
apps say the service isn't answering.

| | |
| --- | --- |
| `POST /v1/rooms` | opens one: `{code, key, link}` |
| `GET /v1/rooms/<code>` | `{people, host, full}`, or 404 |
| `GET /v1/rooms/<code>/socket` | the WebSocket |
| `/r/<code>` | the link's page (Italian and English) |

Codes are six characters of `23456789ABCDEFGHJKLMNPQRSTUVWXYZ` (a thousand million). Opening, looking and joining are
limited per address, before the room is touched; an unknown code writes nothing.

Messages are JSON with a `type`. `v` is 1: another version is told to update.

- To the server: `hello {v, name, key?}`, `time {id}`, `now {index, position, playing, at, queue?}` (holder),
  `ask {do, …}`, `settings {open}` (holder), `leave`, `close` (holder). `ping` as plain text gets `pong` without waking the room.
- From the server: `welcome {v, you, key, time, room}`, `time {id, time}`, `people {host, open, people}`,
  `now {rev, index, position, playing, at, queue?}`, `ask {by, do, …}` (to the holder), `closed {reason}`, `error {code}`.

`position` is in seconds at the server's time `at` (milliseconds), so a message that arrives late still says the right place.
`ask`'s `do` is one of `play`, `pause`, `next`, `previous`, `seek {position}`, `jump {index, videoId}`, `add {tracks}`,
`playNext {tracks}`, `remove {index, videoId}`, `move {from, to, videoId}`, `start {tracks, index}`.

Limits: 20 people, 100 songs, 64 KB a message, 40 messages in 10 seconds. A song has an 11-character video ID and artwork from
YouTube's image hosts only; texts are cut. The apps check all of it again: what a stranger's app sends is untrusted.

A connection lost isn't a departure: whoever drops has 45 seconds to come back with their key (also when the service itself is
updated, which drops everyone at once). After that the holder's place goes to the next person. A room nobody is in is deleted after
10 minutes, any room after 24 hours. All timing is by the room's alarm; nothing runs in between.

**Kept**: the names typed, the queue and where it is, while the room is open; deleted with it. No link with the account, nothing logged.
`/privacy` says so.

## In the apps

`room/` is the same Kotlin on Android and Windows, and the same in Swift:

- **RoomClock**: the server's time from a few `time` exchanges on connecting (the quickest answer wins), over the device's monotonic clock.
- **RoomSync**: pure rules. Given where the song should be and where it is: nothing under 30 ms; up to half a second, the speed
  changes by 2 to 4 % (its pitch kept) until it is within 15 ms; beyond, or just after a song is loaded, one jump. After a jump, three
  seconds without another, and what the jump itself took is learned for the next. So a slow connection can't make it jump over and over.
- **RoomMessages**: reading and writing messages, with the limits above.
- **RoomBrain**: the room on this device, without threads or a clock of its own (so whole rooms are checked in a simulation): the
  connection (hello, clock, keepalive every 30 seconds, coming back after 1, 2, 4… 30 seconds, for 10 minutes), saying what plays when
  this device holds the room, following when another does.
- **Room**: joins it to a real connection and to the player. Lives with playback, not with a screen; leaving, or closing the app, ends it.

The holder's device says where it is when something changes (song, pause, jump, queue) and when its own place strays from what it said by over 150 ms
(it had to load). Everyone else plays the same queue by themselves, so songs follow without a gap, and adjusts.

What must keep still while following: automatic radio, "Mischia persistente", skipping a song that failed, AutoMix and crossfades
(also one already prepared), "Avanti" with a mix, the tempo. On Android every command goes through the media session (the app's
screens, the notification, headphones, the car, widgets), so one player in front of the real one (`RoomPlayer`) turns them into
`ask`s; on Windows the same at the top of `Player`'s functions.

`seaglass://r/<code>` opens the app (the scheme is new on Android and Windows; the sign-in's stays its own).

## Checks

- The service end to end on a local copy: opening, joining, the holder's rights, limits, dropping and coming back, handing over, deletion, a
  room asleep for long, unknown codes.
- RoomClock, RoomSync and RoomMessages alone, with the same cases in Kotlin and Swift; RoomSync also against a simulated player: it settles, and never
  jumps twice for one cause.
- Two real players (the Windows engine without a sound card) in a room of the local service: the offset measured, through a pause, a jump, a
  song's end and a lost connection.
