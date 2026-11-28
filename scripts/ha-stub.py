#!/usr/bin/env python3
"""A stub Home Assistant for Labs › Home Assistant commands.

Serves POST /api/conversation/process on 127.0.0.1:18123 the way Home
Assistant does, so the lab can be tried without a real one:

    python3 scripts/ha-stub.py
    HEX_HA_TOKEN=stub-token hex settings set labs.home_assistant_commands on
    hex settings set home_assistant.url http://127.0.0.1:18123

A text containing "включи", "выключи", or "свет" is done ("Готово");
anything else answers the error no_intent_match, as an unknown intent
would. The token is never checked; send any bearer token.
"""

import json
from http.server import BaseHTTPRequestHandler, HTTPServer

HOST, PORT = "127.0.0.1", 18123
KEYWORDS = ("включи", "выключи", "свет")


def reply(text: str) -> dict:
    if any(word in text.lower() for word in KEYWORDS):
        return {
            "response": {
                "response_type": "action_done",
                "speech": {"plain": {"speech": "Готово", "extra_data": None}},
            }
        }
    return {
        "response": {
            "response_type": "error",
            "data": {"code": "no_intent_match"},
            "speech": {"plain": {"speech": "Не поняла", "extra_data": None}},
        }
    }


class Handler(BaseHTTPRequestHandler):
    def do_POST(self) -> None:
        if self.path != "/api/conversation/process":
            self.send_error(404, "only /api/conversation/process is here")
            return
        length = int(self.headers.get("Content-Length", 0))
        try:
            request = json.loads(self.rfile.read(length) or b"{}")
        except json.JSONDecodeError:
            self.send_error(400, "the body was not JSON")
            return
        body = json.dumps(reply(request.get("text", ""))).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format: str, *args) -> None:
        print(f"{self.address_string()} {format % args}")


if __name__ == "__main__":
    print(f"Home Assistant stub on http://{HOST}:{PORT}")
    HTTPServer((HOST, PORT), Handler).serve_forever()
