# The room's page (2026-12-26)

The owner sent three screens of Spotify's Jam ("fai una roba simile a livello grafico e funzionale"): the room with its
people and queue, the invitation (link, phones nearby, QR code), and what comes up when a room is found nearby. And: "controlla
che in tutte le versioni si possa vedere anche la coda condivisa … e che sia uguale per tutti i dispositivi". On iPhone, iPad,
Mac, Android and Windows, in the app's own style (its accent and its three looks), with our own words and drawings.

## The shared queue

Everyone already plays the same queue: the holder's app sends it and the others load it. What differed is what each *shows*:
the holder's own queue may hold more (songs only on that device, more than a hundred songs). The room's page therefore shows on
every device the queue **the room has** (`RoomBrain.queue`, what the service sent or got), never the player's: the same songs in
the same order, the same one playing. Checked in the simulation: every device's list is equal after each kind of change.

Who added a song: the service passes on a new optional field, `by`, a person's number in the room, on the songs of `now`'s queue.
The holder's app fills it: a song asked for by a guest (`add`, `playNext`) is theirs, one that appears in the holder's own queue while
the rest stays is the holder's, a queue started anew is nobody's. Older apps ignore it, and a room they hold has none.

What's pressed on the page is in the room's places, which the holder's player may have elsewhere: `RoomBrain.choose` translates.

## The page

- Top: close, where the music is heard ("Su questo dispositivo", or "Sul dispositivo di Marta"; a guest's tap changes it), the
  title "Stanza di Marta" ("La tua stanza" for whoever holds it), the faces (first letters) of up to three people
  with "+N", which open the list of who's there, then "Invita" and "Esci dalla stanza". The holder's "Esci" asks: leave it to the others, or
  close it for all (alone, it just closes).
- A line only when something is off: the connection lost, paused only here, a file only here.
- The holder's switch "Tutti possono scegliere la musica".
- "In riproduzione" with "Aggiungi brani" (whoever may choose), then "Prossimi in coda": cover, title, artist, the face of who added
  it, and for whoever may choose, a handle to move it, a tap to play it, a way to remove it.
- The player's own "Coda" button, while in a room, opens this page (or shows it in the queue's panel, where there is one).
- Bottom: how far the song is, previous, play or pause, next. No shuffle or repeat: a room has neither.
- "Aggiungi brani": a search of songs with "+" on each; before typing, songs like the one playing.

## The invitation

A sheet over the page, opened by "Invita" and by itself when a room has just been opened: "Condividi link" first; "Dispositivi
vicini" with its switch and what it needs; the QR code of the room's link with the code in letters under it. The code is drawn on the
device: iOS has it built in, Android and Windows use ZXing (Apache 2.0). Nothing asks a server for it.

## A room found, or a link opened

One sheet from the bottom for both (on Windows and wide screens a dialog): the holder's face and "+N", "Vuoi entrare nella stanza di Marta?", the
name to go in with, "Entra", "Non ora", and one line on what the others see (the name typed) and what happens to the music. It is the question: nothing is
joined before "Entra". Only the holder's name is known from outside, as before: no other names are given to who isn't in.

## Where to listen

Asked by the owner the same day: "ti chiede se vuoi ascoltarlo nel tuo dispositivo o se no nel dispositivo dell'altra persona, in
modo da non avere in automatico audio duplicati". The sheet asks "Dove vuoi ascoltare?": here, or only on the device of whoever holds
the room; then this one stays silent and is a remote, with the queue. For a room found nearby the other's device is the one chosen at
the start, for a link this one. It can be changed on the page at any time, and the others see it in the list of people. Whoever
holds the room always plays; when they go, the room passes first to someone who listens on their own device.

## Outside a room

As now, in the same style: what it is, rooms nearby, the name, "Apri una stanza", the code or link, the switch.
