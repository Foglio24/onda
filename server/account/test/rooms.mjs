// "Ascolta insieme" end to end on a local copy of the service: rooms, who is in them, what plays, and
// what happens when people drop, come back or leave. The waits are the real ones, made short.
import { checks, startService, text } from "./local.mjs";

const { check, crashed, finish } = checks();
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

const service = await startService({
  ROOM_GRACE_MS: text("1500"), ROOM_EMPTY_MS: text("3000"), ROOM_CHECK_MS: text("2000"), ROOM_SILENT_MS: text("4000"),
  ROOM_HELLO_MS: text("1500"),
}, { secure: false });
const { call } = service;
const sockets = (await service.address()).replace(/^http/, "ws");

let addresses = 0;
/** An address of one's own: the limits are per address. */
const elsewhere = () => ({ "CF-Connecting-IP": `203.0.113.${++addresses}` });
const song = (id, fields = {}) => ({ videoId: id.padEnd(11, "_"), title: `Song ${id}`, artists: ["Somebody"], duration: 180, ...fields });

/** Someone in a room: what they were told, and a way to wait for it. */
async function connect(code, hello, { silent = false } = {}) {
  const socket = new WebSocket(`${sockets}/v1/rooms/${code}/socket`);
  const heard = [];
  const waiting = new Set();
  const person = {
    heard, socket, closed: null, pongs: 0,
    say: (message) => socket.send(typeof message === "string" ? message : JSON.stringify(message)),
    /** The next message (not read yet) of this type that is as asked; fails after three seconds. */
    async hear(type, right = () => true, within = 3000) {
      const until = Date.now() + within;
      for (;;) {
        const at = heard.findIndex((message) => message.type === type && right(message));
        if (at >= 0) return heard.splice(at, 1)[0];
        const left = until - Date.now();
        if (left <= 0) return null;
        await new Promise((resolve) => { waiting.add(resolve); setTimeout(resolve, left); });
      }
    },
    forget: () => heard.splice(0),
    leave: () => socket.close(),
  };
  const stir = () => { for (const resolve of waiting) resolve(); waiting.clear(); };
  socket.addEventListener("message", ({ data }) => {
    if (data === "pong") person.pongs += 1; else heard.push(JSON.parse(data));
    stir();
  });
  socket.addEventListener("close", (event) => { person.closed = event.code; stir(); });
  await new Promise((resolve) => { socket.addEventListener("open", resolve); socket.addEventListener("error", (event) => { person.failed = event.message || String(event.error); resolve(); }); });
  // As the apps do, more often.
  const pinging = silent ? null : setInterval(() => { if (socket.readyState === WebSocket.OPEN) person.say("ping"); }, 1000);
  socket.addEventListener("close", () => clearInterval(pinging));
  if (person.failed && hello) throw new Error(`couldn't join ${code}: ${person.failed}`);
  if (hello) {
    person.say({ type: "hello", v: 1, ...hello });
    person.welcome = await person.hear("welcome");
  }
  return person;
}
const gone = async (person, within = 3000) => {
  for (const until = Date.now() + within; person.closed === null && Date.now() < until;) await wait(20);
  return person.closed;
};
const open = async () => (await call("POST", "/v1/rooms", { headers: elsewhere() })).data;

/** What plays in most of them. */
const queue = [song("a", { artwork: "https://lh3.googleusercontent.com/x=w226-h226" }), song("b", { artwork: "https://example.com/b.png" }), song("c")];

/** Each part has a room of its own, so that the waits go by together. */
const parts = {
  async "the holder and the guests"() {
    // Opening a room and finding it.
    const opened = await call("POST", "/v1/rooms", { headers: elsewhere() });
    const { code, key, link } = opened.data;
    check(opened.status === 201 && /^[2-9A-HJ-NP-Z]{6}$/.test(code ?? "") && key?.length >= 32, "a room opens with a code and a key", opened.data);
    check(link === `https://account.seaglass.test/r/${code}`, "and a link to send", link);
    check((await call("GET", "/v1/rooms/222222", { headers: elsewhere() })).status === 404, "a code nobody has isn't a room");
    check((await call("GET", "/v1/rooms/../account", { headers: elsewhere() })).status !== 200, "a code is only a code");
    const nowhere = await connect("222222");
    check(nowhere.failed, "nor can it be joined");

    // The holder, then a guest.
    const anna = await connect(code, { name: "  Anna\u0000\n ", key });
    check(anna.welcome?.you === 1 && anna.welcome.room.host === 1 && anna.welcome.room.code === code, "whoever opened it holds it", anna.welcome);
    check(anna.welcome.room.people[0].name === "Anna", "names are tidied", anna.welcome.room.people);
    check(anna.welcome.room.now === null && anna.welcome.room.queue.length === 0 && anna.welcome.room.open === true, "nothing plays yet; everyone may choose");
    check(Math.abs(anna.welcome.time - Date.now()) < 2000, "with the service's time", anna.welcome.time);
    anna.say({ type: "now", index: 0, position: 12.5, playing: true, at: anna.welcome.time, queue });
    await wait(200);

    const looked = await call("GET", `/v1/rooms/${code.toLowerCase()}`, { headers: elsewhere() });
    check(looked.status === 200 && looked.data.people === 1 && looked.data.host === "Anna" && looked.data.full === false, "the code finds it, in small letters too", looked.data);

    const bruno = await connect(code, { name: "Bruno" });
    const { room } = bruno.welcome ?? {};
    check(bruno.welcome?.you === 2 && bruno.welcome.key && bruno.welcome.key !== key, "a guest has a key of their own", bruno.welcome);
    check(room?.queue.length === 3 && room.now.index === 0 && room.now.position === 12.5 && room.now.playing === true && room.now.at === anna.welcome.time,
      "a guest is told what plays and where", room?.now);
    check(room?.queue[0].artwork?.startsWith("https://lh3.") && !room.queue[1].artwork, "pictures only from YouTube", room?.queue.map((track) => track.artwork));
    check((await anna.hear("people", (message) => message.people.length === 2))?.people[1].name === "Bruno", "the holder sees them arrive");

    // The clock.
    bruno.say({ type: "time", id: 7 });
    const time = await bruno.hear("time");
    check(time?.id === 7 && Math.abs(time.time - Date.now()) < 1000, "the service says the time when asked", time);
    bruno.say("ping");
    await wait(300);
    check(bruno.pongs > 0, "and that it's there");

    // What plays, from the holder only.
    anna.say({ type: "now", index: 1, position: 0, playing: true, at: Date.now() });
    const next = await bruno.hear("now");
    check(next?.index === 1 && next.videoId === queue[1].videoId && next.queue === undefined && next.rev > room.now.rev, "the next song", next);
    check(!anna.heard.some((message) => message.type === "now"), "the holder isn't told what they said");
    bruno.say({ type: "now", index: 2, position: 0, playing: true, at: Date.now() });
    check((await bruno.hear("error"))?.code === "not_host", "a guest can't say what plays");
    anna.say({ type: "now", index: 1, position: 3, playing: false, at: Date.now() - 3_600_000 });
    check(Math.abs((await bruno.hear("now"))?.at - Date.now()) < 1000, "a time that can't be is taken as now");
    for (const [bad, label] of [
      [{ index: 9 }, "a song that isn't there"], [{ position: -4 }, "a place before the start"], [{ position: "1" }, "a place that isn't a number"], [{ playing: 1 }, "neither playing nor not"],
      [{ queue: [song("a", { videoId: "local:1234567" })] }, "a file of the phone's"], [{ queue: [song("a", { videoId: "../../../etc" })] }, "a path"],
      [{ queue: Array.from({ length: 101 }, (_, i) => song(`n${i}`)) }, "too many songs"], [{ queue: "a" }, "not a queue"], [{ queue: [] }, "an empty queue"],
    ]) {
      anna.say({ type: "now", index: 0, position: 0, playing: true, at: Date.now(), ...bad });
      check((await anna.hear("error"))?.code === "bad_message", `refused: ${label}`);
    }
    check(!bruno.heard.some((message) => message.type === "now"), "and nobody hears of them");
    const long = "x".repeat(400);
    anna.say({ type: "now", index: 0, position: 0, playing: true, at: Date.now(), queue: [song("d", { title: long, artists: Array(50).fill(long), extra: 1, duration: -5 })] });
    const cut = (await bruno.hear("now", (message) => message.queue))?.queue?.[0];
    check(cut?.title.length === 200 && cut.artists.length <= 10 && cut.artists[0].length === 200 && cut.extra === undefined && cut.duration === undefined, "long texts are cut, the rest left out", Object.keys(cut ?? {}));
    // Who added each song goes along, when it's a person's number; anything else is left out, not refused (older apps say nothing).
    anna.say({ type: "now", index: 1, position: 20, playing: true, at: Date.now(), queue: [{ ...queue[0], by: 2 }, { ...queue[1], by: "2" }, { ...queue[2], by: -1 }] });
    const whose = await bruno.hear("now", (message) => message.queue?.length === 3);
    check(whose?.queue[0].by === 2 && whose.queue[1].by === undefined && whose.queue[2].by === undefined, "who added each song", whose?.queue.map((track) => track.by));
    bruno.say({ type: "ask", do: "add", tracks: [{ ...queue[0], by: 1 }] });
    const theirs = await anna.hear("ask", (message) => message.do === "add");
    check(theirs?.by === bruno.welcome.you && theirs.tracks[0].by === undefined, "nobody adds a song in someone else's name", theirs);

    // Asking the holder.
    bruno.say({ type: "ask", do: "seek", position: 42 });
    const asked = await anna.hear("ask");
    check(asked?.by === 2 && asked.do === "seek" && asked.position === 42, "a guest asks, the holder's app does", asked);
    bruno.say({ type: "ask", do: "add", tracks: [song("e"), song("f", { artwork: "javascript:alert(1)" })], anything: "else" });
    const added = await anna.hear("ask");
    check(added?.tracks?.length === 2 && added.tracks[1].artwork === undefined && added.anything === undefined, "songs to add are checked too", added);
    bruno.say({ type: "ask", do: "move", from: 0, to: 2, videoId: queue[0].videoId });
    const moved = await anna.hear("ask");
    check(moved?.by === 2 && moved.from === 0 && moved.to === 2, "a move says from where to where, and who asks", moved);
    for (const bad of [{ do: "explode" }, { do: "seek" }, { do: "seek", position: "1" }, { do: "jump", index: -1, videoId: queue[0].videoId }, { do: "jump", index: 0 }, { do: "add", tracks: [] },
      { do: "start", tracks: [song("a")], index: 1 }]) {
      bruno.say({ type: "ask", ...bad });
      check((await bruno.hear("error"))?.code === "bad_message", `refused: ${JSON.stringify(bad).slice(0, 50)}`);
    }
    bruno.say({ type: "settings", open: false });
    check((await bruno.hear("error"))?.code === "not_host", "a guest doesn't decide who chooses");
    anna.say({ type: "settings", open: false });
    check((await bruno.hear("people", (message) => message.open === false)), "the holder keeps the choice to themselves");
    bruno.say({ type: "ask", do: "next" });
    check((await bruno.hear("error"))?.code === "not_open" && !anna.heard.some((message) => message.type === "ask"), "then a guest can't ask");
    anna.say({ type: "settings", open: true });
    await bruno.hear("people", (message) => message.open === true);

    // Nonsense.
    bruno.say("not json");
    check((await bruno.hear("error"))?.code === "bad_message", "nonsense is refused");
    bruno.say(JSON.stringify([1]));
    check((await bruno.hear("error"))?.code === "bad_message", "an array too");
    anna.forget(); bruno.forget();

    // Dropping and coming back: the same person, still holding the room.
    anna.leave();
    const away = await bruno.hear("people", (message) => message.people.find((person) => person.id === 1)?.here === false);
    check(away?.host === 1, "a dropped holder still holds the room", away);
    bruno.say({ type: "ask", do: "next" });
    check((await bruno.hear("error"))?.code === "host_away", "but can't be asked");
    const back = await connect(code, { name: "Anna", key });
    check(back.welcome?.you === 1 && back.welcome.room.host === 1 && back.welcome.room.people.length === 2, "coming back in time changes nothing", back.welcome?.room.people);
    const again = await connect(code, { name: "Anna", key });
    check(again.welcome?.you === 1 && await gone(back) === 4005, "the same person twice: the last one stays");

    // Handing over, when the holder doesn't come back.
    const carla = await connect(code, { name: "Carla" });
    bruno.forget();
    again.leave();
    const heir = await bruno.hear("people", (message) => message.host === 2, 6000);
    check(heir && !heir.people.some((person) => person.id === 1), "the first who came in after takes over", heir);
    bruno.say({ type: "now", index: 2, position: 1, playing: true, at: Date.now() });
    check((await carla.hear("now"))?.index === 2, "and says what plays");
    const late = await connect(code, { name: "Anna", key });
    check(late.welcome?.you > 3 && late.welcome.room.host === 2, "the old holder comes back as a guest", late.welcome?.room);
    check(late.welcome.room.queue.length === 3 && late.welcome.room.now.index === 2 && late.welcome.room.queue[0].by === 2, "with everything that plays", late.welcome.room.queue[0]);

    // Leaving on purpose: at once.
    bruno.say({ type: "leave" });
    const left = await carla.hear("people", (message) => message.host === carla.welcome.you, 1000);
    check(left && !left.people.some((person) => person.id === 2), "leaving hands over at once", left);
    check(await gone(bruno) === 1000, "and closes");
  },

  async "music heard from the holder's device"() {
    const { code, key } = await open();
    const anna = await connect(code, { name: "Anna", key });
    const bruno = await connect(code, { name: "Bruno", listens: false });
    const seen = await anna.hear("people", (message) => message.people.length === 2);
    check(seen?.people[0].listens === undefined && seen.people[1].listens === false, "the others know whose device is silent", seen?.people);
    check(bruno.welcome.room.people[1].listens === false, "and so does its owner", bruno.welcome.room.people);
    bruno.say({ type: "listens", listens: true });
    check((await anna.hear("people"))?.people[1].listens === undefined, "it can be heard there after all");
    bruno.say({ type: "listens", listens: "no" });
    check((await bruno.hear("error"))?.code === "bad_message", "yes or no");
    bruno.say({ type: "listens", listens: false });
    check((await anna.hear("people"))?.people[1].listens === false, "or no longer");
    // Who takes over is somebody the music is heard from already, not the first who came in.
    const carla = await connect(code, { name: "Carla" });
    anna.say({ type: "leave" });
    const heir = await bruno.hear("people", (message) => message.host !== 1);
    check(heir?.host === carla.welcome.you, "a silent device isn't given the room", heir);
    carla.say({ type: "leave" });
    check((await bruno.hear("people", (message) => message.host === bruno.welcome.you)) !== null, "unless there's no other");
  },

  async "who isn't as they should be"() {
    const { code, key } = await open();
    const ines = await connect(code, { name: "Ines", key });
    await Promise.all([(async () => {
    const old = await connect(code);
    old.say({ type: "hello", v: 2, name: "Old" });
    check((await old.hear("error"))?.code === "update_needed" && await gone(old) === 4010, "another version is told to update");
    const rude = await connect(code);
    rude.say({ type: "ask", do: "next" });
    check(await gone(rude) === 4001, "who doesn't say hello is shown out", rude.closed);
    const mute = await connect(code);
    check(await gone(mute, 6000) === 4001, "and so is who says nothing", mute.closed);
    const flood = await connect(code, { name: "Flood" });
    for (let i = 0; i < 60; i += 1) flood.say({ type: "time", id: i });
    check(await gone(flood) === 4008, "too many messages", flood.closed);
    const heavy = await connect(code, { name: "Heavy" });
    heavy.say({ type: "time", id: 1, padding: "x".repeat(70_000) });
    check(await gone(heavy) === 1009, "too big a message", heavy.closed);
    })(), (async () => {
    // A phone that lost its network: its socket stays open and says nothing.
    const muted = await connect(code, { name: "Gino" }, { silent: true });
    check(await gone(muted, 9000) === 4002, "someone who says nothing for long is taken as gone", muted.closed);
    check(ines.closed === null, "not who says ping");

    })()]);
  },

  async "a room asleep"() {
    // Asleep: nothing but pings for long enough that the room is put away (after ten seconds), then somebody comes.
    const second = await open();
    const dora = await connect(second.code, { name: "Dora", key: second.key });
    dora.say({ type: "now", index: 0, position: 5, playing: true, at: Date.now(), queue });
    await wait(13_000);
    const elio = await connect(second.code, { name: "Elio" });
    check(elio.welcome?.room.queue.length === 3 && elio.welcome.room.now.position === 5 && dora.closed === null, "a quiet room is as it was", elio.welcome?.room.now);
    check((await dora.hear("people", (message) => message.people.length === 2)) !== null, "and awake again");

    // Closing for everyone.
    dora.say({ type: "close" });
    check((await elio.hear("closed"))?.reason === "host" && await gone(elio) === 4000 && await gone(dora) === 4000, "the holder closes it for everyone");
    check((await call("GET", `/v1/rooms/${second.code}`, { headers: elsewhere() })).status === 404, "and it's gone");
  },

  async "a room left empty"() {
    // Nobody left.
    const third = await open();
    const fabio = await connect(third.code, { name: "Fabio", key: third.key });
    fabio.leave();
    await wait(1000);
    check((await call("GET", `/v1/rooms/${third.code}`, { headers: elsewhere() })).status === 200, "an empty room waits a little");
    await wait(5000);
    check((await call("GET", `/v1/rooms/${third.code}`, { headers: elsewhere() })).status === 404, "then it's deleted");
  },

  async "a room nobody came to"() {
    const never = await open();
    await wait(5000);
    check((await call("GET", `/v1/rooms/${never.code}`, { headers: elsewhere() })).status === 404, "a room nobody ever came to, too");
  },

  async "a full room"() {
    // Full.
    const crowded = await open();
    const crowd = [];
    for (let i = 0; i < 20; i += 1) crowd.push(await connect(crowded.code, { name: `P${i}`, key: i ? undefined : crowded.key }));
    check(crowd.every((person) => person.welcome), "twenty people fit");
    const oneMore = await connect(crowded.code);
    oneMore.say({ type: "hello", v: 1, name: "One more" });
    check((await oneMore.hear("error"))?.code === "room_full" && await gone(oneMore) === 4009, "one more doesn't", oneMore.closed);
    check((await call("GET", `/v1/rooms/${crowded.code}`, { headers: elsewhere() })).data.full === true, "and the page knows");
    crowd[0].say({ type: "close" });
  },

  async "the page and the limits"() {
    // The page behind the link, and the limits.
    const page = await call("GET", "/r/K7MPQX");
    check(page.status === 200 && /text\/html/.test(page.headers.get("Content-Type")) && page.headers.get("Content-Security-Policy")?.includes("script-src 'self'"), "the link opens a page", page.status);
    check((await call("GET", "/r/%3Cscript%3E")).status === 404, "only for a code");
    const greedy = elsewhere();
    const answers = [];
    for (let i = 0; i < 14; i += 1) answers.push((await call("POST", "/v1/rooms", { headers: greedy })).status);
    check(answers.includes(429) && answers[0] === 201, "one address can't open rooms without end", answers);
  },
};

try {
  await Promise.all(Object.entries(parts).map(([name, part]) => part().catch((error) => { console.error(`(in: ${name})`); crashed(error); })));
} catch (error) {
  crashed(error);
} finally {
  await service.stop();
}
finish();
