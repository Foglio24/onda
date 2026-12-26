"""Serves one file in ranges on this machine, as YouTube serves its audio: /file has it, /expired is an address
that is no longer good, and /cut (/cut2, ...) serves only what starts in the first 64 KB and refuses the rest, as
YouTube does now and then; /short does too, and closes the connection where that part ends; /lost closes it there
and answers nothing more, as when the network goes. /slow serves it by a line of 600 KB a second that every request
shares; /drops too, breaking off every 200 KB until 1.5 MB are through. Prints its port, and goes on until it is stopped."""
import http.server
import re
import sys
import threading
import time

data = open(sys.argv[1], "rb").read()


class Line:
    """A line that gives `speed` bytes a second to all who use it together, a little to each in turn. A wait can end a
    little late, on a Mac above all: the next ones make up for it, or the line would be slower than it says."""

    def __init__(self, speed):
        self.speed, self.free, self.lock = speed, 0.0, threading.Lock()

    def wait(self, count):
        with self.lock:
            self.free = max(self.free, time.monotonic() - 0.1) + count / self.speed
            until = self.free
        time.sleep(max(0.0, until - time.monotonic()))


line = Line(600_000)


class Ranges(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        asked = re.fullmatch(r"bytes=(\d+)-(\d+)", self.headers.get("Range", ""))
        closes = self.path in ("/short", "/lost")
        cut = self.path.startswith("/cut") or closes
        if self.path == "/lost" and asked and int(asked[1]) >= 64 << 10:
            self.close_connection = True
            return
        slow = self.path in ("/slow", "/drops")
        refused = self.path == "/expired" or cut and asked and int(asked[1]) >= 64 << 10
        if refused or not (cut or slow or self.path == "/file") or not asked or int(asked[1]) >= len(data):
            self.send_response(403 if refused else 416)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        first, last = int(asked[1]), min(int(asked[2]), len(data) - 1)
        self.send_response(206)
        self.send_header("Content-Range", f"bytes {first}-{last}/{len(data)}")
        self.send_header("Content-Length", str(last - first + 1))
        self.end_headers()
        if slow:
            drops = self.path == "/drops" and 512 << 10 <= first < 1_536 << 10
            end = min(last + 1, first + 200_000) if drops else last + 1
            for start in range(first, end, 8 << 10):
                piece = data[start:min(end, start + (8 << 10))]
                line.wait(len(piece))
                try:
                    self.wfile.write(piece)
                except OSError:
                    break  # Whoever asked has gone.
            self.close_connection = end <= last
            return
        self.wfile.write(data[first:min(last + 1, 64 << 10) if closes else last + 1])
        self.close_connection = closes

    def log_message(self, *arguments):
        pass


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Ranges)
print(server.server_address[1], flush=True)
server.serve_forever()
