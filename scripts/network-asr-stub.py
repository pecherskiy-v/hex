#!/usr/bin/env python3
"""Local OpenAI-compatible ASR stub. Python stdlib only; never records audio."""

import argparse
from email.parser import BytesParser
from email.policy import default
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import time


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=18900)
    parser.add_argument("--text", default="Проверка сетевого распознавания Hex.")
    parser.add_argument("--delay", type=float, default=0, help="Response delay in seconds")
    parser.add_argument("--status", type=int, default=200)
    args = parser.parse_args()
    if args.delay < 0 or not 100 <= args.status <= 599:
        parser.error("delay must be nonnegative; status must be 100..599")

    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            if self.path != "/v1/audio/transcriptions":
                self.send_error(404)
                return
            try:
                size = int(self.headers.get("Content-Length", "-1"))
            except ValueError:
                size = -1
            if not 0 <= size <= 128 * 1024 * 1024:
                self.send_error(413)
                return
            self.connection.settimeout(10)
            data = self.rfile.read(size)
            message = BytesParser(policy=default).parsebytes(
                b"Content-Type: " + self.headers.get("Content-Type", "").encode("ascii")
                + b"\r\nMIME-Version: 1.0\r\n\r\n" + data
            )
            if not message.is_multipart():
                self.send_error(400, "Expected multipart/form-data")
                return
            fields = {}
            file_bytes = 0
            for part in message.iter_parts():
                name = part.get_param("name", header="content-disposition")
                payload = part.get_payload(decode=True) or b""
                if name == "file":
                    file_bytes = len(payload)
                elif name in ("model", "language", "prompt"):
                    fields[name] = payload.decode("utf-8", errors="replace")
            print(json.dumps({**fields, "file_bytes": file_bytes}, ensure_ascii=False), flush=True)
            time.sleep(args.delay)
            response = json.dumps({"text": args.text}, ensure_ascii=False).encode("utf-8")
            try:
                self.send_response(args.status)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(response)))
                self.end_headers()
                self.wfile.write(response)
            except (BrokenPipeError, ConnectionResetError):
                pass  # A timeout test deliberately closes its connection early.

        def log_message(self, fmt, *values):
            pass

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"Network ASR stub listening on http://{args.host}:{server.server_port}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
