"""Serves two files as YouTube serves a song's audio, on links that stop halfway: only what starts in the first part of
a cut one is served, the rest is refused (403), or never answered; "Slow" ones are whole, each answer two and a half
seconds late. The address says which: /<song>/<lookup>/<opus|aac.m4a>,
see `cut()`. Prints its port, then what is asked for (on the error output), until it is stopped."""
import http.server
import socketserver
import sys
import time

files = {"opus": open(sys.argv[1], "rb").read(), "aac.m4a": open(sys.argv[2], "rb").read()}
FIRST = {"opus": 512 << 10, "aac.m4a": 200 << 10}
start = time.time()


def cut(song, lookup, name):
    """Whether this link stops halfway."""
    opus = name == "opus"
    if song.startswith("Ever"):
        return True
    return {"Once": lookup == 1, "Twice": lookup <= 2 and opus, "Thrice": lookup <= 2, "Stuck": opus,
            "Plain": lookup == 1}.get(song, False)


class Links(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        _, song, lookup, name = self.path.split("/")
        song = song[3:-1]
        if song.startswith("Slow"):
            time.sleep(2.5)
        data, first = files[name], FIRST[name] if cut(song, int(lookup), name) else len(files[name])
        asked = self.headers.get("Range")
        low, high = 0, len(data)
        if asked:
            a, b = asked.split("=")[1].split("-")
            low, high = int(a), min(len(data), int(b) + 1) if b else len(data)
        status = 403 if low >= first else 206 if asked else 200
        stuck = song == "Stuck" and status == 403
        print(f"{time.time() - start:7.2f} {self.path} {asked} -> {'nothing' if stuck else status}", file=sys.stderr, flush=True)
        if stuck:
            time.sleep(120)
            self.close_connection = True
            return
        self.send_response(status)
        if status == 403:
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_header("Content-Type", "audio/webm" if name == "opus" else "audio/mp4")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(high - low))
        if asked:
            self.send_header("Content-Range", f"bytes {low}-{high - 1}/{len(data)}")
        self.end_headers()
        # AAC at four times the song's pace to AVPlayer, which reads it whole, and at once to the app, which asks for a
        # megabyte at a time: as YouTube does.
        slow = name != "opus" and (song.startswith("Slow") or not asked or not b or int(b) < len(data))
        step = 16 << 10
        try:
            for at in range(low, min(high, first), step):
                self.wfile.write(data[at:min(at + step, high, first)])
                self.wfile.flush()
                if slow:
                    time.sleep(0.25)
        except OSError:
            self.close_connection = True
        if high > first:
            self.close_connection = True

    def log_message(self, *arguments):
        pass


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True

    def server_bind(self):
        # HTTPServer's own also asks the DNS for this machine's name, which on a Mac can take longer than the port is
        # waited for.
        socketserver.TCPServer.server_bind(self)
        self.server_name, self.server_port = self.server_address[:2]


server = Server(("127.0.0.1", 0), Links)
print(server.server_address[1], flush=True)
server.serve_forever()
