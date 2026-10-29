"""No-cache static server for the Public Complaint Intelligence frontend.

Serves the directory it is run from on port 50062 with
`Cache-Control: no-cache, no-store, must-revalidate` so Chromium always
fetches fresh JS/HTML (the project's login/session code changes between
phases; a cached auth-guard.js causes confusing false bugs).

Usage:  python tools/noserve.py   (from the project root)
"""
import http.server
import os
import socketserver

PORT = 50062
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir, "frontend")


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=os.path.abspath(ROOT), **kwargs)

    def end_headers(self):
        self.send_header("Cache-Control", "no-cache, no-store, must-revalidate")
        self.send_header("Pragma", "no-cache")
        self.send_header("Expires", "0")
        super().end_headers()

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    # Threaded + daemon: a client that opens a connection and stalls (browser
    # preconnect, killed tab) must not wedge the whole frontend server — a
    # single-threaded TCPServer blocks forever on such a socket, making every
    # later page load hang (observed as HTTP 000 / CLOSE_WAIT sockets).
    class ThreadingServer(socketserver.ThreadingTCPServer):
        daemon_threads = True
        allow_reuse_address = True

    with ThreadingServer(("0.0.0.0", PORT), Handler) as server:
        print(f"Serving frontend on http://localhost:{PORT} (no-cache)")
        server.serve_forever()
