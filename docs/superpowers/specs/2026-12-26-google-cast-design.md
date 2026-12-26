# Google Cast (Android and Windows)

Decided by the owner on 2026-12-26: both, with a contained exception for a Chromecast's own certificate on Windows. The
iPhone, iPad and Mac app keeps AirPlay.

## What people see

A list, "Ascolta su", with the other output devices: on Android it opens from the players' output button (the system's own
output switcher is one of its rows), on Windows from the player bar. It lists the devices on the same Wi-Fi; choosing one moves the song there from where it is, and
"Questo telefono"/"Questo computer" brings it back and goes on. The app stays the remote: queue, play, pause, next, seek,
the device's volume (the phone's volume keys too), the notification. Radio automatica, history and scrobbling go on.

On the device the songs follow one another plainly: no AutoMix, crossfade, equalizer, karaoke, tempo or uniform volume (the
receiver only plays files), and the panel says so. A room and Cast exclude each other. If the device is lost the music
pauses here, it never starts from the phone's speaker by itself; closing the app under "Ferma la musica quando chiudi
l'app" stops the device too.

## How the audio gets there: YouTube's own link

Google's **Default Media Receiver** (`CC1AD845`) is handed an address to play, and gets the song from it by itself. The
address is YouTube's link of the song, the same the app plays from. Measured on 2026-12-26: a request without a range is
throttled under the song's own speed (12 KB/s), but `Range: bytes=0-`, which is how a Chromecast's player (Chromium's) asks,
gets the whole song in half a second, from the middle too.

- The rendition is **AAC in MP4** at the quality chosen for streaming (never Dolby; Opus only if there's no AAC): every
  receiver plays it.
- A link lasts about six hours and is asked for only when its turn comes: the song playing and the next one, never the
  whole queue. A song that fails is asked for again once, with a new link.
- Downloaded songs go by link too. The user's **own files** have none: they are skipped, and the app says so.
- YouTube ties a link to the address that asked for it. On a home network with one public address that is the same for the
  Chromecast; with IPv6 it may not be, and then the song fails. Not known until someone tries.

Left out: a small HTTP server in the app that would hand over the user's own files, and the songs whose link is refused.
A Chromecast only takes plain HTTP from a device at home (it refuses a certificate it doesn't know), so it would be an
exception to "HTTPS only", which the owner hasn't been asked for; on Windows the firewall would ask about it too, and on Android 17 the
local network's permission.

## The parts

`CastBrain` is shared by the two apps (`cast/`, the same file, as in `room/`): what the receiver has (the song and the next
one, so songs run on without a wait) against what the queue says. It gets statuses and says *advanced*, *ended*, *failed*,
*changed*. No sockets and no Android in it: tested whole, against a made-up `CastReceiver` (load, follow, play, pause, seek).

Android: `GoogleCast` (Google's `play-services-cast-framework`: devices, session, `RemoteMediaClient`) and `CastDeck`, a
Media3 `SimpleBasePlayer` that holds the whole queue and drives `CastBrain`; while casting it takes ExoPlayer's place in the
session **and in everything `PlaybackService` does to "the player"** (sleep timer, pause at volume zero, radio, history, resume
state). Media3's own `CastPlayer` isn't used: it sends the whole queue in one message, which fails past 64 KB (a few dozen
songs), and needs every link beforehand. The list of devices is Seaglass's own, from `MediaRouter`, scanned only while it is open.
Google's library is started only when someone opens that list: it sends Google anonymous statistics about Cast that can't be
turned off, so whoever never opens it sends none. Once started, the library itself looks for devices while the app is on the
screen; Seaglass's own scan runs only with the list open. From Android 17 the list asks for `ACCESS_LOCAL_NETWORK` when it
opens; refused, it still shows what Google's services find. Without Google Play services the button opens the system's
switcher, as before. The processor and the
Wi-Fi are kept awake only while it plays there (the next song is handed over once per song).

Windows: `CastDiscovery` (an mDNS question for `_googlecast._tcp.local`, only while the list is open) and `CastChannel`
(Google's CASTV2: TLS, length-prefixed protobuf with one message type, JSON inside), with `Player` handing what it would
give the engine to `CastBrain`.

## The exception on Windows (SECURITY.md)

A Chromecast's certificate is made by the device: nobody can vouch for it by name. Only `CastChannel` accepts it, on a
socket of its own, never through the shared HTTP client, only to a private address that discovery found. What travels
there is what the television shows anyway (title, artist, cover's address, the song's address) and the controls: no
account, cookie, token or `visitorData`.

## Checks

`CastBrain` with a made-up receiver (order, next song changed, skipped, failed, lost device); `CastDeck` in Robolectric with the
service's own logic (sleep timer, volume zero, radio, closing the app); on Windows a made-up Chromecast, a real TLS server that
speaks CASTV2, end to end with `Player`, and discovery against a made-up responder. The merged Android manifest is compared
before and after Google's library (exported components, permissions).
Never tried with a real Chromecast: only the owner or a user can.
