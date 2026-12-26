# Google Cast (Android and Windows)

Decided by the owner on 2026-12-26: both, with a contained exception for a Chromecast's own certificate on Windows. The
iPhone, iPad and Mac app keeps AirPlay.

## What people see

A Cast button with the other output devices: on Android in the players (and beside the system's own output switcher), on
Windows in the player bar. It lists the devices on the same Wi-Fi; choosing one moves the song there from where it is, and
"Questo telefono"/"Questo computer" brings it back and goes on. The app stays the remote: queue, play, pause, next, seek,
the device's volume (the phone's volume keys too), the notification. Radio automatica, history and scrobbling go on.

On the device the songs follow one another plainly: no AutoMix, crossfade, equalizer, karaoke, tempo or uniform volume (the
receiver only plays files), and the panel says so. A room and Cast exclude each other. If the device is lost the music
pauses here, it never starts from the phone's speaker by itself; closing the app under "Ferma la musica quando chiudi
l'app" stops the device too.

## How the audio gets there: from this device

Google's **Default Media Receiver** (`CC1AD845`) is handed an address to play. Which one:

- *YouTube's own link* looks simplest but isn't good: read as a player reads it, it's throttled (measured on 2026-12-26:
  a plain request got 12 KB/s, less than the song needs; that's why both apps read in 1 MB pieces), it is tied to
  the address that asked for it (with IPv6 the Chromecast has another) and it expires with the queue. Downloads and
  the user's own files have none.
- **The device hands the song over** (chosen): a small HTTP server in the app, only while casting, on the
  local network's address only, that serves the songs of the moment under a random 128-bit path, with ranges. It reads
  them as the player does: download, own file, or YouTube in pieces. Plain HTTP, because a Chromecast refuses certificates
  it doesn't know.
- YouTube's link stays as the second way: when a song fails and the device never came to our door (Windows' firewall
  said no, the router keeps devices apart), songs that have a link go by link from then on, and the panel says why the
  others can't.

## The parts

Shared by the two apps (`cast/`, the same files but the package, as `room/`):

- `CastBrain`: what the receiver has (the song and the next one, so songs run on without a wait) against what the queue
  says; it gets statuses and says *advanced*, *ended*, *failed*, *moved*. No sockets, no Android: tested whole.
- `CastRelay`: the HTTP server above.
- `CastReceiver`: the interface to the device (load, follow, play, pause, seek, volume, stop; statuses back).

Android: `GoogleCast` (Google's `play-services-cast-framework`: devices, session, `RemoteMediaClient`) and `CastDeck`, a
Media3 `SimpleBasePlayer` that holds the whole queue and drives `CastBrain`; while casting it takes ExoPlayer's place in the
session. (Media3's own `CastPlayer` sends the whole queue in one message, which fails past 64 KB, a few dozen songs, and
needs every address beforehand.) Google's library is started only when someone opens the list of devices: it sends Google
anonymous statistics about Cast that can't be turned off, so nobody who doesn't use Cast sends any. Without Google Play
services there is no button. Android 17 asks "devices nearby" for the local network, when a device is chosen. The Wi-Fi and
the processor are kept awake only while it plays there.

Windows: `CastDiscovery` (an mDNS question for `_googlecast._tcp.local`, only while the list is open) and `CastChannel`
(Google's CASTV2: TLS, length-prefixed protobuf with one message type, JSON inside), with `Player` handing what it would
give the engine to `CastBrain`.

## The exception on Windows (SECURITY.md)

A Chromecast's certificate is made by the device: nobody can vouch for it by name. Only `CastChannel` accepts it, on a
socket of its own, never through the shared HTTP client, only to a private address that discovery found. What travels
there is what the television shows anyway (title, artist, cover's address, the song's address) and the controls: no
account, cookie, token or `visitorData`.

## Checks

`CastBrain` with a made-up receiver (order, next song changed, skipped, failed, refused relay, lost device); `CastRelay` with
real requests (ranges, wrong path, closed); `CastDeck` in Robolectric; on Windows a made-up Chromecast, a real TLS server that
speaks CASTV2 and fetches the song from the relay, end to end with `Player`, and discovery against a made-up responder.
Never tried with a real Chromecast: only the owner or a user can.
