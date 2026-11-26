#!/usr/bin/env python3
"""Loopback HTTP + WebSocket ASR fixture; fake text, no model or microphone.

Run: uv run --with websockets python scripts/network-asr-stub-stream.py
Or install websockets in your Python environment and run with python3.
"""

import argparse
import asyncio
from http import HTTPStatus
import json
from urllib.parse import urlsplit

try:
    from websockets.datastructures import Headers
    from websockets.frames import OP_BINARY, OP_CLOSE, OP_CONT, OP_TEXT
    from websockets.http11 import Request
    from websockets.server import ServerProtocol
except ImportError:
    raise SystemExit(
        "Install websockets, or run:\n"
        "uv run --with websockets python scripts/network-asr-stub-stream.py"
    )


MAX_BODY = 128 * 1024 * 1024
INTERVAL = 0.6


async def http_reply(writer, status, body):
    data = json.dumps(body, ensure_ascii=False).encode()
    writer.write(
        f"HTTP/1.1 {status} {HTTPStatus(status).phrase}\r\n"
        "Content-Type: application/json; charset=utf-8\r\n"
        f"Content-Length: {len(data)}\r\nConnection: close\r\n\r\n".encode()
        + data
    )
    await writer.drain()


async def stream(reader, writer, path, headers, args):
    # The public Sans-I/O API lets HTTP and WebSocket share the same port.
    protocol = ServerProtocol(max_size=MAX_BODY)
    protocol.receive_data(Request(path, headers).serialize())
    request, = protocol.events_received()
    response = protocol.accept(request)
    protocol.send_response(response)

    async def flush():
        for data in protocol.data_to_send():
            writer.write(data)
        await writer.drain()

    async def send(body):
        protocol.send_text(json.dumps(body, ensure_ascii=False).encode())
        await flush()

    await flush()
    if response.status_code != 101:
        return
    await send({"type": "ready", "sample_rate": 16000, "partial_interval_ms": 600})
    audio_bytes = 0
    last_partial = asyncio.get_running_loop().time()
    last_count = 0
    text = bytearray()
    opcode = None
    while True:
        try:
            data = await asyncio.wait_for(reader.read(65536), timeout=INTERVAL)
        except asyncio.TimeoutError:
            data = None
        if data == b"":
            return
        if data:
            protocol.receive_data(data)
            for event in protocol.events_received():
                if event.opcode == OP_CLOSE:
                    await flush()
                    return
                if event.opcode in (OP_BINARY, OP_TEXT):
                    opcode = event.opcode
                    text.clear()
                elif event.opcode != OP_CONT:
                    continue
                if opcode == OP_BINARY:
                    audio_bytes += len(event.data)
                elif opcode == OP_TEXT:
                    text.extend(event.data)
                    if len(text) > 65536:
                        return
                    if event.fin:
                        command = json.loads(text)
                        if command.get("type") == "cancel":
                            protocol.send_close()
                            await flush()
                            return
                        if command.get("type") == "end":
                            await asyncio.sleep(args.final_delay)
                            await send({"type": "final", "text": args.text})
                            protocol.send_close()
                            await flush()
                            return
            await flush()  # Includes automatic pong / close replies.
        now = asyncio.get_running_loop().time()
        if audio_bytes != last_count and now - last_partial >= INTERVAL:
            await send({"type": "partial", "text": f"… {audio_bytes / 32000:.1f} s of audio"})
            last_partial, last_count = now, audio_bytes


async def client(reader, writer, args):
    try:
        raw = await asyncio.wait_for(reader.readuntil(b"\r\n\r\n"), timeout=10)
        lines = raw.decode("latin-1").split("\r\n")
        method, path, _ = lines[0].split(" ", 2)
        headers = Headers()
        for line in lines[1:]:
            if line:
                key, value = line.split(":", 1)
                headers[key] = value.strip()
        route = urlsplit(path).path
        if args.key and headers.get("Authorization") != f"Bearer {args.key}":
            await http_reply(writer, 401, {"error": "Unauthorized"})
        elif method == "GET" and route == "/v1/models":
            await http_reply(writer, 200, {
                "object": "list", "data": [{"id": "whisper-1", "object": "model"}],
                "streams": True,
            })
        elif method == "POST" and route == "/v1/audio/transcriptions":
            size = int(headers.get("Content-Length", "-1"))
            if not 0 <= size <= MAX_BODY:
                await http_reply(writer, 413, {"error": "Invalid body size"})
                return
            await asyncio.wait_for(reader.readexactly(size), timeout=30)
            await http_reply(writer, 200, {"text": args.text})
        elif method == "GET" and route == "/v1/stream":
            await stream(reader, writer, path, headers, args)
        else:
            await http_reply(writer, 404, {"error": "Not found"})
    except (ValueError, EOFError, OSError, asyncio.TimeoutError):
        pass  # Tests may intentionally abandon connections; never log request data.
    finally:
        writer.close()
        await writer.wait_closed()


async def main(args):
    server = await asyncio.start_server(lambda r, w: client(r, w, args), args.host, args.port)
    port = server.sockets[0].getsockname()[1]
    print(f"Network ASR streaming stub: http://{args.host}:{port}", flush=True)
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=18900)
    parser.add_argument("--text", default="Проверка сетевого распознавания Hex.")
    parser.add_argument("--key", default="", help="Optional bearer key")
    parser.add_argument("--final-delay", type=float, default=0, help="Delay final, for timeout tests")
    arguments = parser.parse_args()
    if arguments.final_delay < 0:
        parser.error("final-delay must be nonnegative")
    try:
        asyncio.run(main(arguments))
    except KeyboardInterrupt:
        pass
