# Rooms nearby (Bluetooth)

Asked by the owner on 2026-12-26: "vorrei che l'app, come la jam di Spotify trovasse i dispositivi vicini per mandare
l'invito, se c'è una stanza aperta per l'ascolto insieme". On iPhone, iPad, Mac, Android and Windows.

## What people see

- **One switch, "Dispositivi vicini"**, in "Ascolta insieme" (outside and inside a room). Off until someone turns it on;
  turning it on is when the system asks for Bluetooth. It covers both ways: being found, and finding.
- **Whoever holds a room** (whose it is to invite, as in a Jam): devices nearby with Seaglass open are offered it, for as
  long as it is open. Opening a room is when the switch is offered again, under the link.
- **Whoever isn't in one**: with the switch on, opening Seaglass looks around for a few seconds; a room found shows a card at the
  bottom ("Luca ascolta musica qui vicino", *Entra*, *Non ora*). In "Ascolta insieme" the rooms nearby are a list that
  stays up to date while the page is open.
- *Entra* opens the question the room's link already opens. Nothing is ever joined by itself. *Non ora* is remembered
  until the app is closed.
- Seaglass must be open on the screen of whoever is to be found by a room: no looking around in the background, on any
  system (energy, and nobody wants it).

## The beacon

A Bluetooth LE advertisement with the room's code and nothing else: no name, nothing of the account or the device.
Two forms, because no system can send every kind and every system can read these:

- **iPhone, iPad, Mac, Android**: a service UUID that *is* the message: ten fixed bytes, then the code's six letters:
  `5EA61A55-1157-4E70-8A9C-` + the six ASCII bytes. (iOS can advertise only service UUIDs and a name.)
- **Windows** (its publisher refuses service UUIDs): manufacturer data, company `0xFFFF` (the one reserved for
  uses with no company), then `SGR1` and the six letters.

Everyone reads both. A code that isn't six letters of the rooms' alphabet is not a beacon. iPhone and iPad can only be found
while the app is in front (iOS hides what an app advertises in the background); Android and Windows for as long as the room.

## From a beacon to a card (`NearbyRooms`, the same logic on the three code bases)

- Heard codes go in; at most **5** rooms are shown (and 30 codes remembered), a room not heard for **30 s** goes away. The room one is in, and
  the ones answered *Non ora*, are left out.
- Each new code is looked up once at the account service (`GET /v1/rooms/<code>`, the call the link's question already
  makes): the holder's name and how many are in it. No room, full, or no answer: no card. It is asked again after 60 s
  only while the page is open. At most 10 lookups a minute, whatever is on the air.
- What comes back is a stranger's text (one line, 40 letters), shown as text.
- The logic has no Bluetooth in it: times and answers are passed in, so the checks run it whole.

## Each system

- **iOS/macOS** (`Seaglass/Services/Rooms/NearbyRadio.swift`): `CBPeripheralManager` to be found, `CBCentralManager` to
  look (no filter: a UUID with the code in it can't be asked for by name; told of every advertisement again, or a room would
  look gone after 30 s; only in front, only for as long as said above).
  Made only when the switch is on, so the permission is asked only then. `NSBluetoothAlwaysUsageDescription` in 11 languages.
- **Android** (`room/NearbyRadio.kt`): `BluetoothLeAdvertiser` and `BluetoothLeScanner` with two filters (UUID with a mask,
  manufacturer data), neither with the device's name; a look on opening at most every 30 s (Android silences an app that starts
  scans too often). Android 12 and later: `BLUETOOTH_ADVERTISE` and `BLUETOOTH_SCAN` with `neverForLocation`. Android 10
  and 11 (where `BLUETOOTH` and `BLUETOOTH_ADMIN` are given by installing) give scan results only with the location permission and the location on: it is asked there only
  (`maxSdkVersion="30"`), and the page says that Seaglass doesn't read the position.
- **Windows** (`room/NearbyRadio.kt` and `windows/nearby/nearby.cpp`): a small helper program beside the app, written with
  C++/WinRT and built in CI, told what to do by lines on its input and answering by lines on its output. Apart from the
  app, so that a crash in a Bluetooth driver can't take the music with it. It ends with its input, and before an update. No Bluetooth, or off:
  the page says so.

## Rules (SECURITY.md)

Only the code is on the air, only with the switch on and only in an open room; whoever hears it could join, as with the
link: that is what it's for, and the switch says it. No scanning in the background. Nothing heard is kept or sent, but the
look-up of the code. `/privacy` says it too.

## Approaches weighed

- **Bluetooth beacon + the service** (chosen): works between all systems, also on different networks.
- **Same Wi-Fi** (Bonjour/mDNS): no Bluetooth permission, but a local-network one on iOS and Android 17, nothing at a
  friend's house on mobile data, and routers that isolate devices.
- **Nearby Connections / Multipeer**: Google's and Apple's own, each only among its own devices.

## Checks

The beacon both ways (and garbage), the list's rules with a made-up clock, on iOS (`Tools/RoomCheck`), Android and
Windows; the screens drawn; on Windows the helper itself runs on CI (`--self-test`: it writes and reads its own beacon and
says how the radio is). Bluetooth between two real devices can only be tried by people.
