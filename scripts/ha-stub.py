#!/usr/bin/env python3
"""A stub Home Assistant for Labs › Home Assistant commands.

Serves POST /api/conversation/process, POST /api/template, and the
/api/websocket handshake on 127.0.0.1:18123 the way Home Assistant does,
so the lab can be tried without a real one:

    python3 scripts/ha-stub.py
    HEX_HA_TOKEN=stub-token hex settings set labs.home_assistant_commands on
    hex settings set home_assistant.url http://127.0.0.1:18123
    hex settings set home_assistant.device_id 0123456789abcdef0123456789abcdef

A text containing "включи", "выключи", or "свет" is done ("Готово");
anything else answers the error no_intent_match, as an unknown intent
would. A room switch ("Алёша, я в ванной", `hex ha room ванной`) resolves
against the AREAS below and moves the device with the id above between
them, answering over the WebSocket API. The token is never checked; send
any bearer token.
"""

import base64
import hashlib
import json
import struct
from http.server import BaseHTTPRequestHandler, HTTPServer

HOST, PORT = "127.0.0.1", 18123
KEYWORDS = ("включи", "выключи", "свет")
AREAS = [
    ("kitchen", "Кухня"),
    ("bathroom", "Ванная"),
    ("bedroom", "Спальня"),
    ("hallway", "Прихожая"),
    ("living_room", "Гостиная"),
    ("kids_room", "Детская"),
]
DEVICE_AREA = {"0123456789abcdef0123456789abcdef": "kitchen"}
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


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


def areas_template() -> str:
    return "".join(f"{area_id}|{name}\n" for area_id, name in AREAS)


def render(template: str) -> str:
    if "areas()" in template:
        return areas_template()
    if "area_id(device_id(" in template or "area_name(" in template:
        for device, area in DEVICE_AREA.items():
            if f'"{device}"' in template:
                return next(name for area_id, name in AREAS if area_id == area)
        return ""
    raise ValueError(f"the stub renders no template like {template!r}")


def ws_send(connection, text: str) -> None:
    payload = text.encode()
    header = bytes([0x81])  # FIN + text opcode
    length = len(payload)
    if length < 126:
        header += bytes([length])
    else:
        header += bytes([126]) + struct.pack(">H", length)
    connection.sendall(header + payload)


def ws_receive(connection) -> str:
    def read(count: int) -> bytes:
        data = b""
        while len(data) < count:
            chunk = connection.recv(count - len(data))
            if not chunk:
                raise ConnectionError("the WebSocket client closed")
            data += chunk
        return data

    first, second = read(2)
    length = second & 0x7F
    if length == 126:
        (length,) = struct.unpack(">H", read(2))
    elif length == 127:
        (length,) = struct.unpack(">Q", read(8))
    mask = read(4) if second & 0x80 else b""
    payload = bytes(byte ^ mask[index % 4] for index, byte in enumerate(read(length)))
    return payload.decode()


def serve_websocket(handler: BaseHTTPRequestHandler) -> None:
    key = handler.headers["Sec-WebSocket-Key"]
    accept = base64.b64encode(hashlib.sha1((key + WS_GUID).encode()).digest()).decode()
    raw = handler.connection
    raw.sendall(
        b"HTTP/1.1 101 Switching Protocols\r\n"
        b"Upgrade: websocket\r\n"
        b"Connection: Upgrade\r\n"
        + f"Sec-WebSocket-Accept: {accept}\r\n\r\n".encode()
    )
    ws_send(raw, '{"type":"auth_required"}')
    auth = json.loads(ws_receive(raw))
    print(f"websocket auth ({'token' if auth.get('access_token') else 'no token'})")
    ws_send(raw, '{"type":"auth_ok"}')
    command = json.loads(ws_receive(raw))
    if command.get("type") == "config/device_registry/update":
        DEVICE_AREA[command["device_id"]] = command["area_id"]
        area = next(name for area_id, name in AREAS if area_id == command["area_id"])
        print(f"device {command['device_id']} moved to {area}")
        result = {"id": command["id"], "type": "result", "success": True, "result": {}}
    else:
        result = {
            "id": command.get("id", 1),
            "type": "result",
            "success": False,
            "error": {"code": "unknown_command"},
        }
    ws_send(raw, json.dumps(result))
    raw.recv(1)  # wait for the client to close


class Handler(BaseHTTPRequestHandler):
    def do_GET(self) -> None:
        if self.path == "/api/websocket":
            serve_websocket(self)
            return
        self.send_error(404, "only /api/websocket is here")

    def do_POST(self) -> None:
        length = int(self.headers.get("Content-Length", 0))
        try:
            request = json.loads(self.rfile.read(length) or b"{}")
        except json.JSONDecodeError:
            self.send_error(400, "the body was not JSON")
            return
        if self.path == "/api/conversation/process":
            body = json.dumps(reply(request.get("text", ""))).encode()
            type_ = "application/json"
        elif self.path == "/api/template":
            try:
                body = render(request.get("template", "")).encode()
            except ValueError as error:
                self.send_error(400, str(error))
                return
            type_ = "text/plain"
        else:
            self.send_error(404, "only /api/conversation/process and /api/template are here")
            return
        self.send_response(200)
        self.send_header("Content-Type", type_)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format: str, *args) -> None:
        print(f"{self.address_string()} {format % args}")


if __name__ == "__main__":
    print(f"Home Assistant stub on http://{HOST}:{PORT}")
    print(f"areas: {', '.join(name for _, name in AREAS)}")
    HTTPServer((HOST, PORT), Handler).serve_forever()
