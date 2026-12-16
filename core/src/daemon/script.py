#!/usr/bin/env python3
"""TermKite lightweight remote AI daemon.

Exposes a unified local Unix domain socket (0600, zero TCP ports) speaking
JSON-RPC + monotonic seq event streams to TermKite over SSH, while keeping
child harness processes alive across SSH disconnects and normalizing:
  - Standard ACP CLIs (`agy acp`, `cursor-agent acp`,)
  - Codex App Server (`codex app-server proxy` / `codex app-server --stdio`)
  - Claude Code (`claude --print --input-format stream-json --output-format stream-json ...`)

Privacy & security:
  - Never listens on TCP/UDP.
  - Never modifies user CLI configs or injects hooks.
  - Never logs chat prompts, responses, or credentials.
"""

from __future__ import annotations

import argparse
import json
import os
import socket
import subprocess
import sys
import time
from typing import Any, Dict
from tk_common import DAEMON_VERSION, DEFAULT_ROOT
from tk_server import TermKiteDaemon


def socket_rpc_call(sock_path: str, req: Dict[str, Any], timeout: float = 35.0) -> Dict[str, Any]:
    conn = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    conn.settimeout(timeout)
    conn.connect(sock_path)
    try:
        conn.sendall((json.dumps(req, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8"))
        f = conn.makefile("r", encoding="utf-8", errors="replace")
        line = f.readline()
        if not line:
            raise EOFError("Daemon closed socket without response")
        return json.loads(line)
    finally:
        conn.close()


def cli_daemonize(root_dir: str) -> int:
    sock_path = os.path.join(root_dir, "daemon.sock")
    try:
        res = socket_rpc_call(sock_path, {"jsonrpc": "2.0", "id": 1, "method": "daemon/health", "params": {}}, timeout=1.5)
        if res.get("result", {}).get("version") == DAEMON_VERSION:
            return 0
    except OSError:
        pass

    subprocess.Popen(
        [sys.executable, os.path.abspath(sys.argv[0]), "--serve", "--root", root_dir],
        start_new_session=True,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        close_fds=True,
    )
    deadline = time.time() + 5.0
    while time.time() < deadline:
        if os.path.exists(sock_path):
            try:
                res = socket_rpc_call(
                    sock_path,
                    {"jsonrpc": "2.0", "id": 1, "method": "daemon/health", "params": {}},
                    timeout=1.5,
                )
                if "result" in res:
                    return 0
            except OSError:
                pass
        time.sleep(0.05)
    sys.stderr.write("Timed out waiting for daemon socket\n")
    return 1


def cli_subscribe(root_dir: str, since_seq: int, target_id: str) -> int:
    sock_path = os.path.join(root_dir, "daemon.sock")
    conn = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    conn.connect(sock_path)
    try:
        req = {
            "jsonrpc": "2.0",
            "id": 1,
            "method": "daemon/subscribe",
            "params": {"since_seq": since_seq, "target_id": target_id or None},
        }
        conn.sendall((json.dumps(req, separators=(",", ":")) + "\n").encode("utf-8"))
        f = conn.makefile("r", encoding="utf-8", errors="replace")
        for line in f:
            sys.stdout.write(line)
            sys.stdout.flush()
    except (OSError, BrokenPipeError):
        pass
    finally:
        conn.close()
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="TermKite lightweight remote AI daemon")
    parser.add_argument("--root", default=DEFAULT_ROOT, help="Daemon runtime directory")
    parser.add_argument("--serve", action="store_true", help="Run Unix socket daemon")
    parser.add_argument("--daemonize", action="store_true", help="Detach daemon in background")
    parser.add_argument("--rpc", action="store_true", help="Send one JSON-RPC request from stdin")
    parser.add_argument("--subscribe", action="store_true", help="Stream NDJSON events from daemon")
    parser.add_argument("--since", type=int, default=0, help="Replay events after seq")
    parser.add_argument("--target", default="", help="Optional target_id filter")
    parser.add_argument("--health", action="store_true", help="Query daemon health")
    args = parser.parse_args()

    root = os.path.expanduser(args.root)
    sock_path = os.path.join(root, "daemon.sock")

    if args.serve and args.daemonize:
        return cli_daemonize(root)
    if args.serve:
        TermKiteDaemon(root).serve()
        return 0
    if args.health:
        try:
            resp = socket_rpc_call(sock_path, {"jsonrpc": "2.0", "id": 1, "method": "daemon/health", "params": {}}, timeout=3.0)
            sys.stdout.write(json.dumps(resp, ensure_ascii=False) + "\n")
            return 0
        except Exception as exc:
            sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": 1, "error": {"code": -32000, "message": str(exc)}}) + "\n")
            return 1
    if args.subscribe:
        return cli_subscribe(root, args.since, args.target)
    if args.rpc:
        raw = sys.stdin.read().strip()
        if not raw:
            sys.stderr.write("Empty JSON-RPC input\n")
            return 1
        req = json.loads(raw)
        resp = socket_rpc_call(sock_path, req, timeout=45.0)
        sys.stdout.write(json.dumps(resp, ensure_ascii=False, separators=(",", ":")) + "\n")
        return 0

    parser.print_help()
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
