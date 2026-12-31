import http from 'node:http';
import { pathToFileURL } from 'node:url';

const { default: WebSocket, WebSocketServer } = await import(pathToFileURL(process.env.ROOM_PROBE_WS).href);

const port = 8789;
const code = 'ABC234';
let queue = [], now = null, host, guest, guestPeer;
let rev = 0;
const people = () => ({
    host: 1, open: true,
    people: [
        ...(host ? [{ id: 1, name: 'Synthetic Host', here: true, listens: true }] : []),
        ...(guest ? [{ id: 2, name: 'Socket guest', here: true, listens: true }] : []),
    ],
});
const send = (target, message) => target?.send(JSON.stringify(message));
const server = http.createServer((request, response) => {
    if (request.method === 'POST' && request.url === '/v1/rooms') {
        response.writeHead(201, { 'Content-Type': 'application/json' });
        response.end(JSON.stringify({code, key: 'local-host'}));
    } else {
        response.writeHead(404);
        response.end();
    }
});
const wss = new WebSocketServer({ server, path: `/v1/rooms/${code}/socket` });
wss.on('connection', socket => {
    let identity;
    socket.on('message', data => {
        if (data.toString() === 'ping') return socket.send('pong');
        const message = JSON.parse(data);
        switch (message.type) {
            case 'hello': {
                identity = message.key === 'local-host' ? 1 : 2;
                if (identity === 1) host = socket;
                else guest = socket;
                send(socket, {
                    type: 'welcome', v: 1, you: identity, key: identity === 1 ? 'local-host' : 'local-guest',
                    time: Date.now(), room: { code, ...people(), now, queue },
                });
                send(identity === 1 ? guest : host, { type: 'people', ...people() });
                console.log(JSON.stringify({kind:'join', identity, listened: message.listens !== false, clock:Date.now()}));
                if (identity === 1 && !guestPeer) {
                    guestPeer = new WebSocket(`ws://127.0.0.1:${port}/v1/rooms/${code}/socket`);
                    guestPeer.on('open', () => send(guestPeer, {type:'hello', v:1, name:'Socket guest', listens:true}));
                    guestPeer.on('message', text => {
                        const got=JSON.parse(text);
                        if(got.type==='now') console.log(JSON.stringify({kind:'guest-now', ...got, received:Date.now()}));
                    });
                }
                break;
            }
            case 'time':
                send(socket, { type:'time', id:message.id, time:Date.now() });
                break;
            case 'now':
                if (identity !== 1) throw Error('A guest published playback state');
                if (message.queue) queue = message.queue;
                if (!queue[message.index]) throw Error('Host named an unknown queue item');
                now = { rev:++rev, index:message.index, position:message.position, playing:message.playing,
                    at:message.at, videoId:queue[message.index].videoId };
                send(guest, { type:'now', ...now, ...(message.queue ? {queue} : {}) });
                break;
            default:
                break;
        }
    });
});
server.listen(port, '127.0.0.1', () => console.log('Room probe listening'));
