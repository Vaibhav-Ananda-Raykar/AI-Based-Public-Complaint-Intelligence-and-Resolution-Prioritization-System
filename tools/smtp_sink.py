#!/usr/bin/env python
"""Minimal SMTP sink — a TEST TOOL, never part of the application.

Why this exists
---------------
The email-OTP password recovery feature has to be verified against a real SMTP
conversation, not against a mock: the interesting failures (wrong port, STARTTLS
mismatch, a message that is never actually sent) only appear when a real client
talks to a real server. Requiring the operator to have production SMTP
credentials before the feature can be tested at all would mean the feature ships
unverified.

So this script accepts SMTP, writes each received message to a file, and exits
never having spoken to the outside world. It is deliberately dependency-free —
Python 3.12 removed the standard-library `smtpd` module and the project must not
gain a mail-server dependency, so the small protocol subset JavaMail uses
(EHLO / MAIL FROM / RCPT TO / DATA / QUIT) is implemented directly on a socket.

Usage (normally started by tools/e2e_password_otp_check.sh):

    python tools/smtp_sink.py --port 2525 --outdir .tmp_verify/mail

It prints ``LISTENING <port>`` once bound, then one line per captured message,
so a shell script can wait for readiness and then assert on the files.
"""

import argparse
import os
import socket
import threading

# The subset of SMTP that JavaMail actually issues. Anything else gets a
# permissive 250 so an unfamiliar command cannot stall a test run.
KNOWN_OK = ("MAIL FROM", "RCPT TO", "RSET", "NOOP")


def handle(conn, outdir, counter, lock):
    """Serves one client until it quits or the connection drops."""
    stream = conn.makefile("rwb", buffering=0)

    def reply(line):
        stream.write(line.encode("utf-8") + b"\r\n")

    reply("220 smtp-sink ready")
    message, in_data = [], False
    try:
        while True:
            raw = stream.readline()
            if not raw:
                break
            line = raw.decode("utf-8", "replace").rstrip("\r\n")
            if in_data:
                if line == ".":
                    in_data = False
                    with lock:
                        index = counter[0]
                        counter[0] += 1
                    path = os.path.join(outdir, "message-%03d.eml" % index)
                    with open(path, "w", encoding="utf-8") as out:
                        out.write("\n".join(message))
                    print("[sink] captured %s (%d lines)" % (path, len(message)), flush=True)
                    message = []
                    reply("250 OK: queued")
                    continue
                # Undo SMTP dot-stuffing, exactly as a real server would.
                message.append(line[1:] if line.startswith("..") else line)
                continue
            upper = line.upper()
            if upper.startswith("EHLO") or upper.startswith("HELO"):
                # Multi-line greeting, terminated by the space after 250.
                reply("250-smtp-sink")
                reply("250 SIZE 10485760")
            elif upper == "DATA":
                in_data = True
                reply("354 Start mail input; end with <CRLF>.<CRLF>")
            elif upper.startswith("QUIT"):
                reply("221 Bye")
                break
            elif upper.startswith(KNOWN_OK):
                reply("250 OK")
            else:
                reply("250 OK")
    except OSError as error:
        print("[sink] connection ended: %s" % error, flush=True)
    finally:
        try:
            stream.close()
            conn.close()
        except OSError:
            pass


def main():
    parser = argparse.ArgumentParser(description="Minimal SMTP sink for tests.")
    parser.add_argument("--port", type=int, default=2525, help="TCP port to listen on.")
    parser.add_argument("--outdir", default=".tmp_verify/mail", help="Where captured messages are written.")
    parser.add_argument("--host", default="127.0.0.1", help="Interface to bind (loopback by default).")
    args = parser.parse_args()

    os.makedirs(args.outdir, exist_ok=True)
    counter, lock = [0], threading.Lock()

    listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    listener.bind((args.host, args.port))
    listener.listen(16)
    # The caller waits for this line rather than guessing a sleep.
    print("LISTENING %d" % listener.getsockname()[1], flush=True)

    try:
        while True:
            conn, _ = listener.accept()
            threading.Thread(target=handle, args=(conn, args.outdir, counter, lock), daemon=True).start()
    except KeyboardInterrupt:
        pass
    finally:
        listener.close()


if __name__ == "__main__":
    main()
