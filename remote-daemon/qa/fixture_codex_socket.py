"""One private fake Codex WebSocket server per test. No CLI, packages or accounts."""
import base64
import hashlib
import os
from pathlib import Path
import socketserver
import subprocess
import threading


def serve_codex(test, env, cwd):
    home = Path(env["HOME"]) / ".codex"
    env["CODEX_HOME"] = str(home)
    path = home / "app-server-control/app-server-control.sock"
    path.parent.mkdir(mode=0o700, parents=True)
    fixture = Path(env["PATH"]) / "codex"

    class Client(socketserver.StreamRequestHandler):
        def handle(self):
            # Only RFC 6455 single-frame text messages emitted by the test client.
            if not self.rfile.readline().startswith(b"GET / "):
                return
            headers = {}
            while line := self.rfile.readline().strip():
                k, v = line.split(b":", 1)
                headers[k.lower()] = v.strip()
            key = headers[b"sec-websocket-key"] + b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            self.wfile.write(b"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n"
                             b"Connection: Upgrade\r\nSec-WebSocket-Accept: " +
                             base64.b64encode(hashlib.sha1(key).digest()) + b"\r\n\r\n")
            with subprocess.Popen([fixture, "cli"], cwd=cwd, env=env,
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE) as peer:
                def emit():
                    try:
                        for line in peer.stdout:
                            size = len(line)
                            header = bytes([size]) if size < 126 else b"\x7e" + size.to_bytes(2, "big")
                            self.wfile.write(b"\x81" + header + line)
                    except OSError:
                        pass

                writer = threading.Thread(target=emit, daemon=True)
                writer.start()
                try:
                    while self.rfile.read(1) == b"\x81":
                        size = self.rfile.read(1)[0] & 127
                        if size == 126:
                            size = int.from_bytes(self.rfile.read(2), "big")
                        assert size < 65536
                        mask = self.rfile.read(4)
                        payload = self.rfile.read(size)
                        peer.stdin.write(bytes(b ^ mask[i % 4] for i, b in enumerate(payload)) + b"\n")
                        peer.stdin.flush()
                finally:
                    peer.stdin.close()
                    writer.join(2)

    server = socketserver.ThreadingUnixStreamServer(os.fspath(path), Client)
    server.daemon_threads = True
    threading.Thread(target=server.serve_forever, args=(0.02,), daemon=True).start()
    test.addCleanup(server.server_close)
    test.addCleanup(server.shutdown)
    return server
