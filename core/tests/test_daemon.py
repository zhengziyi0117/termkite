#!/usr/bin/env python3
"""Integration & live smoke test suite for TermKite remote daemon (core/src/daemon/script.py)."""

from __future__ import annotations

import json
import os
from pathlib import Path
import py_compile
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest


REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DAEMON_SCRIPT = os.path.join(REPO_ROOT, "core", "src", "daemon", "script.py")


MOCK_ACP_HARNESS = r'''#!/usr/bin/env python3
import json, sys, time

sid = "mock-acp-sess-1"
for raw in sys.stdin:
    line = raw.strip()
    if not line:
        continue
    msg = json.loads(line)
    mid = msg.get("id")
    method = msg.get("method")
    params = msg.get("params") or {}
    if method == "initialize":
        resp = {
            "jsonrpc": "2.0",
            "id": mid,
            "result": {
                "protocolVersion": 1,
                "agentCapabilities": {"loadSession": True, "sessionCapabilities": {"resume": {}, "list": {}, "close": {}}},
            },
        }
        print(json.dumps(resp), flush=True)
    elif method == "session/new":
        resp = {
            "jsonrpc": "2.0",
            "id": mid,
            "result": {
                "sessionId": sid,
                "models": {"currentModelId": "mock-model-1", "availableModels": [{"modelId": "mock-model-1"}, {"modelId": "mock-model-2"}]},
                "modes": {"currentModeId": "default", "availableModes": [{"id": "default", "name": "Default"}, {"id": "yolo", "name": "Bypass"}]},
                "configOptions": [
                    {"id": "thought_level", "category": "thought_level", "currentValue": "medium"},
                    {"id": "mode", "category": "mode", "currentValue": "default"},
                ],
            },
        }
        print(json.dumps(resp), flush=True)
    elif method == "session/list":
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"sessions": [{"sessionId": "hist-1", "title": "Mock History", "cwd": "/tmp", "updatedAt": "2026-12-16T00:00:00Z"}]}}), flush=True)
    elif method in ("session/set_model", "session/set_mode", "session/set_config_option"):
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {}}), flush=True)
        if method == "session/set_config_option" and params.get("configId") == "mode":
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "config_option_update", "configOptions": [{"id": "mode", "category": "mode", "currentValue": params.get("value")}]}}}), flush=True)
    elif method == "session/prompt":
        prompt_text = params.get("prompt", [{}])[0].get("text", "")
        if "STREAM_SLOW" in prompt_text:
            for idx in range(1, 5):
                upd = {"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": f"chunk-{idx} "}}}}
                print(json.dumps(upd), flush=True)
                time.sleep(0.18)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_thought_chunk", "content": {"type": "text", "text": "thought"}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn", "usage": {"inputTokens": 100, "cachedReadTokens": 20, "cachedWriteTokens": 0, "outputTokens": 40, "thoughtTokens": 5}}}), flush=True)
        elif "NEED_PERMISSION" in prompt_text:
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call", "toolCallId": "tc-1", "name": "Bash", "title": "Run echo", "rawInput": {"command": "echo hi"}, "status": "running"}}}), flush=True)
            perm_id = "perm-1"
            print(json.dumps({"jsonrpc": "2.0", "id": perm_id, "method": "session/request_permission", "params": {"sessionId": sid, "toolCall": {"toolCallId": "tc-1", "name": "Bash", "title": "Run echo", "rawInput": {"command": "echo hi"}}, "options": [{"optionId": "allow_once", "kind": "allow_once"}, {"optionId": "reject_once", "kind": "reject_once"}]}}), flush=True)
            dec_line = sys.stdin.readline()
            dec = json.loads(dec_line)
            opt = dec.get("result", {}).get("outcome", {}).get("optionId")
            st = "done" if opt == "allow_once" else "error"
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call_update", "toolCallId": "tc-1", "status": st, "rawOutput": "hi"}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "approved-done"}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}}), flush=True)
        elif "MULTI_STEP_USAGE" in prompt_text:
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "usage_update", "used": 0, "size": 1048576}}}), flush=True)
            for idx, used in enumerate((20000, 21000, 22000), start=1):
                cid = f"tc-ms-{idx}"
                print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call", "toolCallId": cid, "name": "read_file", "title": f"Read {idx}", "status": "in_progress"}}}), flush=True)
                print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call_update", "toolCallId": cid, "status": "completed"}}}), flush=True)
                print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "usage_update", "used": used, "size": 1048576}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "multi-step-ok"}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn", "usage": {"inputTokens": 6000, "cachedReadTokens": 57000, "cachedWriteTokens": 0, "outputTokens": 150, "thoughtTokens": 60, "totalTokens": 63150}}}), flush=True)
        elif "SHOW_PLAN" in prompt_text:
            plan_a = [{"content": "Read the file", "status": "completed"}, {"content": "Edit the file", "status": "in_progress"}]
            plan_b = [{"content": "Read the file", "status": "completed"}, {"content": "Edit the file", "status": "completed"}]
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "plan", "entries": plan_a}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "plan", "entries": plan_b}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "plan-done"}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}}), flush=True)
        elif "ASK_QUESTION" in prompt_text or "ASK_DISMISS" in prompt_text:
            cid = "call-ask-1" if "ASK_QUESTION" in prompt_text else "call-ask-2"
            qs = [
                {"is_multi_select": False, "options": ["(Recommended) Alpha", "Beta"], "question": "Pick one"},
                {"is_multi_select": True, "options": ["One", "Two"], "question": "Pick many"},
            ]
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call", "toolCallId": cid, "name": "ask_question", "args": {"questions": qs}, "status": "in_progress", "kind": "other", "title": "Run ask_question", "rawInput": {"questions": qs}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call_update", "toolCallId": cid, "name": "ask_question", "status": "pending", "kind": "other", "title": "Run ask_question"}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "\nPick one\n- [1] (Recommended) Alpha\n- [2] Beta\n"}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}}), flush=True)
        elif "Q1: Alpha" in prompt_text:
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "tool_call_update", "toolCallId": "call-ask-1", "name": "ask_question", "status": "completed"}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": f"got-answers:{prompt_text}"}}}}), flush=True)
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}}), flush=True)
        elif "WAIT_CANCEL" in prompt_text:
            for raw2 in sys.stdin:
                m2 = json.loads(raw2)
                if m2.get("method") == "session/cancel":
                    print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "cancelled"}}), flush=True)
                    break
        else:
            print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}}), flush=True)
    elif method == "session/close":
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {}}), flush=True)
        break
'''

MOCK_CODEX_HARNESS = r'''#!/usr/bin/env python3
import json, sys, time

for raw in sys.stdin:
    line = raw.strip()
    if not line:
        continue
    msg = json.loads(line)
    mid = msg.get("id")
    method = msg.get("method")
    params = msg.get("params") or {}
    if method == "initialize":
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"userAgent": "mock-codex"}}), flush=True)
    elif method == "initialized":
        continue
    elif method == "thread/start":
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"thread": {"id": "codex-th-1", "name": "Codex Test"}, "model": "gpt-5.4", "reasoningEffort": "medium"}}), flush=True)
    elif method == "thread/list":
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"data": [{"id": "codex-th-hist", "name": "Old Codex", "cwd": "/tmp", "updatedAt": "2026-12-16T00:00:00Z", "turns": [{}], "status": "idle"}]}}), flush=True)
    elif method == "turn/start":
        turn_id = "turn-1"
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {"turn": {"id": turn_id, "status": "inProgress", "items": []}}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "method": "turn/started", "params": {"threadId": "codex-th-1", "turn": {"id": turn_id}}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "method": "item/agentMessage/delta", "params": {"threadId": "codex-th-1", "turnId": turn_id, "itemId": "im-1", "delta": "Hello from "}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "method": "item/agentMessage/delta", "params": {"threadId": "codex-th-1", "turnId": turn_id, "itemId": "im-1", "delta": "Codex!"}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "id": "cx-perm-1", "method": "item/commandExecution/requestApproval", "params": {"threadId": "codex-th-1", "turnId": turn_id, "itemId": "cmd-1", "command": "ls -la", "cwd": "/tmp"}}), flush=True)
        dec = json.loads(sys.stdin.readline())
        assert dec["result"]["decision"] == "accept"
        print(json.dumps({"jsonrpc": "2.0", "method": "item/started", "params": {"threadId": "codex-th-1", "turnId": turn_id, "startedAtMs": 1, "item": {"type": "commandExecution", "id": "cmd-1", "command": "ls -la", "cwd": "/tmp"}}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "method": "item/completed", "params": {"threadId": "codex-th-1", "turnId": turn_id, "completedAtMs": 2, "item": {"type": "commandExecution", "id": "cmd-1", "command": "ls -la", "exitCode": 0, "aggregatedOutput": "total 0"}}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "id": "cx-q-1", "method": "item/tool/requestUserInput", "params": {"threadId": "codex-th-1", "turnId": turn_id, "itemId": "ui-1", "isBlocking": True, "questions": [{"id": "env", "header": "Target", "question": "Which env?", "isOther": False, "isSecret": False, "options": [{"label": "Staging", "description": "Safe test"}, {"label": "Prod", "description": "Live"}]}, {"id": "notes", "header": "Notes", "question": "Any note?", "isOther": True, "isSecret": False, "options": None}]}}), flush=True)
        q_resp = json.loads(sys.stdin.readline())
        assert q_resp["result"]["answers"] == {"env": {"answers": ["Staging"]}, "notes": {"answers": ["custom note"]}}
        print(json.dumps({"jsonrpc": "2.0", "method": "thread/tokenUsage/updated", "params": {"threadId": "codex-th-1", "turnId": turn_id, "tokenUsage": {"modelContextWindow": 400000, "last": {"inputTokens": 200, "cachedInputTokens": 50, "outputTokens": 30, "reasoningOutputTokens": 5}}}}), flush=True)
        print(json.dumps({"jsonrpc": "2.0", "method": "turn/completed", "params": {"threadId": "codex-th-1", "turn": {"id": turn_id, "status": "completed"}}}), flush=True)
    elif method == "turn/interrupt":
        print(json.dumps({"jsonrpc": "2.0", "id": mid, "result": {}}), flush=True)
'''

MOCK_CLAUDE_HARNESS = r'''#!/usr/bin/env python3
import json, sys

print(json.dumps({"type": "system", "subtype": "init", "session_id": "cl-sess-1", "model": "claude-sonnet-4-6", "permissionMode": "default", "cwd": "/tmp"}), flush=True)
for raw in sys.stdin:
    line = raw.strip()
    if not line:
        continue
    ev = json.loads(line)
    if ev.get("type") == "user":
        print(json.dumps({"type": "stream_event", "session_id": "cl-sess-1", "event": {"type": "content_block_delta", "delta": {"type": "thinking_delta", "thinking": "checking"}}}), flush=True)
        print(json.dumps({"type": "stream_event", "session_id": "cl-sess-1", "event": {"type": "content_block_delta", "delta": {"type": "text_delta", "text": "Claude reply"}}}), flush=True)
        print(json.dumps({"type": "assistant", "session_id": "cl-sess-1", "message": {"role": "assistant", "model": "claude-sonnet-4-6", "usage": {"input_tokens": 1000, "cache_read_input_tokens": 19000, "cache_creation_input_tokens": 0}, "content": [{"type": "tool_use", "id": "tu-1", "name": "Bash", "input": {"command": "pwd"}}]}}), flush=True)
        print(json.dumps({"type": "control_request", "request_id": "ctrl-1", "request": {"subtype": "can_use_tool", "tool_name": "Bash", "input": {"command": "pwd"}}}), flush=True)
        resp_line = sys.stdin.readline()
        resp = json.loads(resp_line)
        assert resp["response"]["response"]["behavior"] == "allow"
        print(json.dumps({"type": "user", "session_id": "cl-sess-1", "message": {"role": "user", "content": [{"type": "tool_result", "tool_use_id": "tu-1", "content": "/tmp", "is_error": False}]}}), flush=True)
        print(json.dumps({"type": "assistant", "session_id": "cl-sess-1", "message": {"role": "assistant", "model": "claude-sonnet-4-6", "usage": {"input_tokens": 1500, "cache_read_input_tokens": 20500, "cache_creation_input_tokens": 0}, "content": [{"type": "tool_use", "id": "tu-q1", "name": "AskUserQuestion", "input": {"questions": [{"question": "Mode?", "header": "Mode", "multiSelect": False, "options": [{"label": "(Recommended) Fast", "description": "Quick"}]}]}}]}}), flush=True)
        print(json.dumps({"type": "control_request", "request_id": "ctrl-q1", "request": {"subtype": "can_use_tool", "tool_name": "AskUserQuestion", "input": {"questions": [{"question": "Mode?", "header": "Mode", "multiSelect": False, "options": [{"label": "(Recommended) Fast", "description": "Quick"}]}]}}}), flush=True)
        q_resp = json.loads(sys.stdin.readline())
        assert q_resp["response"]["response"]["behavior"] == "allow"
        assert q_resp["response"]["response"]["updatedInput"]["answers"] == {"Mode?": "Fast"}
        print(json.dumps({"type": "user", "session_id": "cl-sess-1", "message": {"role": "user", "content": [{"type": "tool_result", "tool_use_id": "tu-q1", "content": "Fast", "is_error": False}]}}), flush=True)
        print(json.dumps({"type": "result", "subtype": "success", "session_id": "cl-sess-1", "duration_ms": 600, "total_cost_usd": 0.01, "usage": {"input_tokens": 2500, "cache_read_input_tokens": 39500, "cache_creation_input_tokens": 0, "output_tokens": 25}}), flush=True)
'''


def rpc(root_dir: str, method: str, params: dict | None = None) -> dict:
    req = {"jsonrpc": "2.0", "id": 1, "method": method, "params": params or {}}
    out = subprocess.check_output(
        [sys.executable, DAEMON_SCRIPT, "--rpc", "--root", root_dir],
        input=(json.dumps(req) + "\n").encode("utf-8"),
        timeout=30,
    )
    resp = json.loads(out.decode("utf-8").strip())
    if "error" in resp and resp["error"] is not None:
        raise RuntimeError(resp["error"])
    return resp["result"]


class DaemonMockIntegrationTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="termkite-daemon-test-")
        self.mock_dir = os.path.join(self.tmp, "mocks")
        self.root_dir = os.path.join(self.tmp, "runtime")
        os.makedirs(self.mock_dir, exist_ok=True)

        self.acp_py = os.path.join(self.mock_dir, "mock_acp.py")
        self.codex_py = os.path.join(self.mock_dir, "mock_codex.py")
        self.claude_py = os.path.join(self.mock_dir, "mock_claude.py")
        for path, body in (
            (self.acp_py, MOCK_ACP_HARNESS),
            (self.codex_py, MOCK_CODEX_HARNESS),
            (self.claude_py, MOCK_CLAUDE_HARNESS),
        ):
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(body)
            os.chmod(path, 0o755)

        env = os.environ.copy()
        env["TERMKITE_ACP_CMD_AGY"] = f"{sys.executable} {self.acp_py}"
        env["TERMKITE_CODEX_CMD"] = f"{sys.executable} {self.codex_py}"
        env["TERMKITE_CLAUDE_CMD"] = f"{sys.executable} {self.claude_py}"
        src = Path(DAEMON_SCRIPT).parent
        bundle = Path(self.tmp) / "deploy" / "daemon.pyz"
        sources = {path.name: path.read_text() for path in src.glob("tk_*.py")}
        sources["__main__.py"] = Path(DAEMON_SCRIPT).read_text()
        subprocess.run([sys.executable, str(src / "install.py"), str(bundle)],
                       input=json.dumps(sources), text=True, check=True, timeout=10)
        subprocess.check_call(
            [sys.executable, str(bundle), "--serve", "--daemonize", "--root", self.root_dir],
            env=env,
            timeout=10,
        )

    def tearDown(self):
        try:
            rpc(self.root_dir, "daemon/shutdown")
        except Exception:
            pass
        pid_file = os.path.join(self.root_dir, "daemon.pid")
        if os.path.exists(pid_file):
            try:
                with open(pid_file, encoding="utf-8") as pf:
                    pid = int(pf.read().strip())
                os.kill(pid, 15)
            except Exception:
                pass
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_01_compile_and_socket_permissions(self):
        py_compile.compile(DAEMON_SCRIPT, doraise=True)
        sock_path = os.path.join(self.root_dir, "daemon.sock")
        self.assertTrue(os.path.exists(sock_path))
        self.assertEqual(os.stat(sock_path).st_mode & 0o777, 0o600)
        health = rpc(self.root_dir, "daemon/health")
        daemon_dir = os.path.dirname(DAEMON_SCRIPT)
        if daemon_dir not in sys.path:
            sys.path.insert(0, daemon_dir)
        from tk_common import DAEMON_VERSION
        self.assertEqual(health["version"], DAEMON_VERSION)

    def test_scope_mismatch_does_not_resume_another_project(self):
        for harness in ("agy", "codex"):
            with self.subTest(harness=harness):
                with self.assertRaisesRegex(RuntimeError, "当前项目"):
                    rpc(self.root_dir, "daemon/create_session", {
                        "harness": harness, "cwd": self.tmp, "continue_last": True,
                    })
        with self.assertRaisesRegex(RuntimeError, "目录不可用"):
            rpc(self.root_dir, "daemon/create_session", {
                "harness": "claude", "cwd": os.path.join(self.tmp, "missing"),
            })
        with self.assertRaisesRegex(RuntimeError, "Unsupported harness"):
            rpc(self.root_dir, "daemon/create_session", {"harness": "other"})
        self.assertEqual(rpc(self.root_dir, "daemon/list_sessions")["items"], [])

    def test_02_acp_streaming_disconnect_contiguous_replay_and_permissions(self):
        item = rpc(
            self.root_dir,
            "daemon/create_session",
            {"harness": "agy", "cwd": self.tmp, "permission_mode": "default"},
        )
        tid = item["id"]
        self.assertEqual(item["agent_kind"], "Agy")

        # Start slow streaming turn and attach subscriber 1
        sub1 = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sub1.connect(os.path.join(self.root_dir, "daemon.sock"))
        sub1.settimeout(10)
        sub1.sendall(
            (json.dumps({"jsonrpc": "2.0", "id": 1, "method": "daemon/subscribe", "params": {"since_seq": 0, "target_id": tid}}) + "\n").encode()
        )
        f1 = sub1.makefile("r", encoding="utf-8")
        try:
            att1 = json.loads(f1.readline())
            self.assertEqual(att1["type"], "attached")
            # since_seq=0 replays from seq 1 onward
            last_seq = 0

            res = rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "STREAM_SLOW", "client_msg_id": "msg-1"})
            self.assertTrue(res["accepted"])
            # Deduplication check
            dup = rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "STREAM_SLOW", "client_msg_id": "msg-1"})
            self.assertTrue(dup.get("deduplicated"))

            # Read 3 events (replayed session_ready + prompt_accepted + first chunk), then disconnect mid-turn
            for _ in range(3):
                ev = json.loads(f1.readline())
                self.assertEqual(ev["seq"], last_seq + 1)
                last_seq = ev["seq"]
        finally:
            f1.close()
            sub1.close()

        time.sleep(0.5)

        # Reconnect subscriber 2 and ensure strictly contiguous seqs until turn_completed
        sub2 = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sub2.connect(os.path.join(self.root_dir, "daemon.sock"))
        sub2.settimeout(10)
        sub2.sendall(
            (json.dumps({"jsonrpc": "2.0", "id": 1, "method": "daemon/subscribe", "params": {"since_seq": last_seq, "target_id": tid}}) + "\n").encode()
        )
        f2 = sub2.makefile("r", encoding="utf-8")
        att2 = json.loads(f2.readline())
        self.assertEqual(att2["type"], "attached")
        seen_seqs = []
        while True:
            ev = json.loads(f2.readline())
            seen_seqs.append(ev["seq"])
            if ev.get("kind") == "turn_completed":
                break
        f2.close()
        sub2.close()

        expected = list(range(last_seq + 1, seen_seqs[-1] + 1))
        self.assertEqual(seen_seqs, expected)

        snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
        self.assertEqual(snap["source"], "acp_daemon")
        self.assertEqual(len(snap["messages"]), 2)
        self.assertEqual(snap["messages"][0]["role"], "user")
        self.assertIn("chunk-1", snap["messages"][1]["text"])
        self.assertEqual(snap["messages"][1]["thinking"], "thought")
        self.assertEqual(snap["messages"][1]["output_tokens"], 45)

        # Permission request + idempotent double ack
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "NEED_PERMISSION"})
        deadline = time.time() + 5
        perm = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_approval"):
                perm = snap["pending_approval"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(perm)
        r_pass = rpc(self.root_dir, "daemon/respond_permission", {"request_id": perm["request_id"], "decision": "passthrough"})
        self.assertFalse(r_pass["delivered"])
        self.assertEqual(r_pass["status"], "unsupported")
        r1 = rpc(self.root_dir, "daemon/respond_permission", {"request_id": perm["request_id"], "decision": "allow"})
        self.assertTrue(r1["delivered"])
        r2 = rpc(self.root_dir, "daemon/respond_permission", {"request_id": perm["request_id"], "decision": "allow"})
        self.assertFalse(r2["delivered"])
        self.assertEqual(r2["status"], "already_resolved")

        deadline = time.time() + 5
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done" and "approved-done" in snap["messages"][-1]["text"]:
                break
            time.sleep(0.05)
        self.assertIn("approved-done", snap["messages"][-1]["text"])

        # Multi-step usage_update should reflect the last step context (22000), NOT turn-cumulative result.usage (63000),
        # and should not double-count thoughtTokens when outputTokens already equals totalTokens - inputs.
        prev_out = snap["context"]["output_tokens"]
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "MULTI_STEP_USAGE"})
        deadline = time.time() + 5
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done" and "multi-step-ok" in snap["messages"][-1]["text"]:
                break
            time.sleep(0.05)
        self.assertEqual(snap["context"]["context_tokens"], 22000)
        self.assertEqual(snap["context"]["context_window"], 1048576)
        self.assertEqual(snap["context"]["context_percent"], 2)
        self.assertEqual(snap["context"]["output_tokens"], prev_out + 150)
        read_cards = [m for m in snap["messages"] if any(t.get("name") == "read_file" for t in m.get("tools") or [])]
        self.assertEqual(len(read_cards), 3)
        self.assertTrue(all(len(m["tools"]) == 1 for m in read_cards))
        self.assertEqual(snap["messages"][-1]["tools"], [])

        # Structured ask_question roundtrip (pending_question + empty-guard + answer + tool completion)
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "ASK_QUESTION"})
        deadline = time.time() + 5
        pq = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_question"):
                pq = snap["pending_question"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(pq)
        self.assertEqual(snap["status"], "waiting")
        self.assertTrue(pq["request_id"].startswith("acp:q:"))
        self.assertEqual(len(pq["questions"]), 2)
        self.assertEqual(pq["questions"][0]["options"][0]["label"], "Alpha")
        self.assertTrue(pq["questions"][0]["options"][0]["recommended"])
        self.assertFalse(pq["questions"][0]["multi_select"])
        self.assertTrue(pq["questions"][1]["multi_select"])
        ask_msg_idx = next(
            i for i, m in enumerate(snap["messages"])
            if any(t.get("name") == "ask_question" for t in m.get("tools") or [])
        )
        self.assertNotEqual(ask_msg_idx, len(snap["messages"]) - 1)
        self.assertEqual(snap["messages"][ask_msg_idx]["tools"][0]["status"], "running")

        # Empty answer must fail cleanly without dropping the pending question
        q_bad = rpc(self.root_dir, "daemon/respond_permission", {"request_id": pq["request_id"], "decision": "answer", "message": "{}"})
        self.assertFalse(q_bad["delivered"])
        self.assertEqual(q_bad["status"], "invalid")
        self.assertIsNotNone(rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid}).get("pending_question"))

        q_ok = rpc(
            self.root_dir,
            "daemon/respond_permission",
            {"request_id": pq["request_id"], "decision": "answer", "message": json.dumps({"answers": {"q1": ["Alpha"], "q2": ["One", "Two"]}})},
        )
        self.assertTrue(q_ok["delivered"])
        q_dup = rpc(
            self.root_dir,
            "daemon/respond_permission",
            {"request_id": pq["request_id"], "decision": "answer", "message": json.dumps({"answers": {"q1": ["Alpha"]}})},
        )
        self.assertFalse(q_dup["delivered"])
        self.assertEqual(q_dup["status"], "already_resolved")

        deadline = time.time() + 5
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done" and "got-answers:" in snap["messages"][-1]["text"]:
                break
            time.sleep(0.05)
        self.assertIsNone(snap.get("pending_question"))
        self.assertEqual(snap["messages"][ask_msg_idx]["tools"][0]["status"], "done")
        self.assertIn("Q1: Alpha", snap["messages"][-1]["text"])
        self.assertIn("Q2: One, Two", snap["messages"][-1]["text"])

        # Dismiss / cancel question card clears pending_question cleanly
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "ASK_DISMISS"})
        deadline = time.time() + 5
        pq2 = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_question"):
                pq2 = snap["pending_question"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(pq2)
        q_dis = rpc(self.root_dir, "daemon/respond_permission", {"request_id": pq2["request_id"], "decision": "cancel"})
        self.assertTrue(q_dis["delivered"])
        snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
        self.assertIsNone(snap.get("pending_question"))
        self.assertEqual(snap["status"], "done")

        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "SHOW_PLAN"})
        deadline = time.time() + 5
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done" and snap["messages"][-1]["text"] == "plan-done":
                break
            time.sleep(0.05)
        plan_msgs = [m for m in snap["messages"] if "Edit the file" in m.get("text", "")]
        self.assertEqual(len(plan_msgs), 1)
        self.assertIn("- [x] Read the file", plan_msgs[0]["text"])
        self.assertIn("- [x] Edit the file", plan_msgs[0]["text"])
        self.assertNotIn("in_progress", plan_msgs[0]["text"])

        # /model, /mode, /new reset, list_history, cancel, close
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "/model mock-model-2"})
        time.sleep(0.15)
        snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
        self.assertEqual(snap["context"]["model"], "mock-model-2")

        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "/mode plan"})
        time.sleep(0.15)
        snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
        self.assertEqual(snap["context"]["permission_mode"], "plan")

        # YOLO session must preserve "yolo" even when ACP server reports modes.currentModeId="default"
        # or sends config_option_update with mode="default".
        yolo_item = rpc(
            self.root_dir,
            "daemon/create_session",
            {"harness": "agy", "cwd": self.tmp, "permission_mode": "yolo"},
        )
        yolo_tid = yolo_item["id"]
        yolo_snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": yolo_tid})
        self.assertEqual(yolo_snap["context"]["permission_mode"], "yolo")
        rpc(self.root_dir, "daemon/close_session", {"target_id": yolo_tid})

        hist = rpc(self.root_dir, "daemon/list_history", {"harness": "agy", "cwd": self.tmp})
        self.assertEqual(len(hist["sessions"]), 1)

        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "/new"})
        time.sleep(0.2)
        snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
        self.assertEqual(snap["messages"], [])

        closed = rpc(self.root_dir, "daemon/close_session", {"target_id": tid})
        self.assertTrue(closed["closed"])

    def test_03_codex_app_server_adapter_end_to_end(self):
        item = rpc(self.root_dir, "daemon/create_session", {"harness": "codex", "cwd": self.tmp})
        tid = item["id"]
        self.assertEqual(item["agent_kind"], "Codex")
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "hi codex"})

        deadline = time.time() + 5
        perm = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_approval"):
                perm = snap["pending_approval"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(perm)
        self.assertTrue(perm["request_id"].startswith("codex:"))
        res = rpc(self.root_dir, "daemon/respond_permission", {"request_id": perm["request_id"], "decision": "allow"})
        self.assertTrue(res["delivered"])

        deadline = time.time() + 5
        pq = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_question"):
                pq = snap["pending_question"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(pq)
        self.assertTrue(pq["request_id"].startswith("codex:q:"))
        self.assertEqual(pq["questions"][1]["allow_other"], True)
        q_res = rpc(
            self.root_dir,
            "daemon/respond_permission",
            {"request_id": pq["request_id"], "decision": "answer", "message": json.dumps({"answers": {"env": ["Staging"], "notes": ["custom note"]}})},
        )
        self.assertTrue(q_res["delivered"])

        deadline = time.time() + 5
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done":
                break
            time.sleep(0.05)
        self.assertEqual(snap["messages"][-1]["text"], "Hello from Codex!")
        self.assertEqual(snap["messages"][-1]["tools"][0]["status"], "done")
        self.assertEqual(snap["context"]["context_window"], 400000)

        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "/model --reasoning=high --speed=fast"})
        time.sleep(0.15)
        snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
        self.assertEqual(snap["context"]["model"], "gpt-5.4")
        self.assertEqual(snap["context"]["reasoning_effort"], "high")
        self.assertEqual(snap["context"]["service_tier"], "fast")

        hist = rpc(self.root_dir, "daemon/list_history", {"harness": "codex", "cwd": self.tmp})
        self.assertEqual(hist["sessions"][0]["id"], "codex-th-hist")
        rpc(self.root_dir, "daemon/close_session", {"target_id": tid})

    def test_04_claude_stream_json_adapter_end_to_end(self):
        item = rpc(self.root_dir, "daemon/create_session", {"harness": "claude", "cwd": self.tmp})
        tid = item["id"]
        self.assertEqual(item["agent_kind"], "Claude")
        rpc(self.root_dir, "daemon/send_prompt", {"target_id": tid, "text": "hi claude"})

        deadline = time.time() + 5
        perm = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_approval"):
                perm = snap["pending_approval"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(perm)
        self.assertTrue(perm["request_id"].startswith("claude:"))
        rpc(self.root_dir, "daemon/respond_permission", {"request_id": perm["request_id"], "decision": "allow"})

        deadline = time.time() + 5
        pq = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_question"):
                pq = snap["pending_question"]
                break
            time.sleep(0.05)
        self.assertIsNotNone(pq)
        self.assertTrue(pq["request_id"].startswith("claude:q:"))
        self.assertEqual(pq["questions"][0]["options"][0]["label"], "Fast")
        self.assertTrue(pq["questions"][0]["options"][0]["recommended"])
        q_res = rpc(
            self.root_dir,
            "daemon/respond_permission",
            {"request_id": pq["request_id"], "decision": "answer", "message": json.dumps({"answers": {"q1": ["Fast"]}})},
        )
        self.assertTrue(q_res["delivered"])

        deadline = time.time() + 5
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done":
                break
            time.sleep(0.05)
        self.assertEqual(snap["messages"][-1]["text"], "Claude reply")
        self.assertEqual(snap["messages"][-1]["thinking"], "checking")
        self.assertEqual(snap["messages"][-1]["tools"][0]["status"], "done")
        self.assertEqual(snap["context"]["context_tokens"], 22000)
        self.assertEqual(snap["context"]["total_cost_usd"], 0.01)
        rpc(self.root_dir, "daemon/close_session", {"target_id": tid})


class DaemonLiveSmokeTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="termkite-daemon-live-")
        self.root_dir = os.path.join(self.tmp, "runtime")

    def tearDown(self):
        try:
            rpc(self.root_dir, "daemon/shutdown")
        except Exception:
            pass
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_live_agy_acp_keepalive_replay_and_permission(self):
        if not shutil.which("agy"):
            self.skipTest("agy binary not installed")
        subprocess.check_call(
            [sys.executable, DAEMON_SCRIPT, "--serve", "--daemonize", "--root", self.root_dir],
            timeout=10,
        )
        item = rpc(
            self.root_dir,
            "daemon/create_session",
            {"harness": "agy", "cwd": self.tmp, "permission_mode": "default"},
        )
        tid = item["id"]
        sub1 = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sub1.connect(os.path.join(self.root_dir, "daemon.sock"))
        sub1.settimeout(30)
        sub1.sendall(
            (json.dumps({"jsonrpc": "2.0", "id": 1, "method": "daemon/subscribe", "params": {"since_seq": 0, "target_id": tid}}) + "\n").encode()
        )
        f1 = sub1.makefile("r", encoding="utf-8")
        att1 = json.loads(f1.readline())
        last_seq = att1["latest_seq"]

        rpc(
            self.root_dir,
            "daemon/send_prompt",
            {"target_id": tid, "text": "Reply with 5 short numbered lines about TCP vs UDP. Do not call tools."},
        )
        ev1 = json.loads(f1.readline())
        last_seq = ev1["seq"]
        f1.close()
        sub1.close()
        time.sleep(1.2)

        sub2 = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sub2.connect(os.path.join(self.root_dir, "daemon.sock"))
        sub2.settimeout(30)
        sub2.sendall(
            (json.dumps({"jsonrpc": "2.0", "id": 1, "method": "daemon/subscribe", "params": {"since_seq": last_seq, "target_id": tid}}) + "\n").encode()
        )
        f2 = sub2.makefile("r", encoding="utf-8")
        _att2 = json.loads(f2.readline())
        seqs = []
        while True:
            ev = json.loads(f2.readline())
            seqs.append(ev["seq"])
            if ev.get("kind") in ("turn_completed", "turn_error"):
                break
        f2.close()
        sub2.close()
        self.assertEqual(seqs, list(range(last_seq + 1, seqs[-1] + 1)))

        # Permission roundtrip
        rpc(
            self.root_dir,
            "daemon/send_prompt",
            {"target_id": tid, "text": f"Run `echo termkite_live_ok > {self.tmp}/probe.txt` using your shell tool, then say DONE."},
        )
        deadline = time.time() + 30
        perm = None
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap.get("pending_approval"):
                perm = snap["pending_approval"]
                break
            if snap["status"] == "done" and os.path.exists(os.path.join(self.tmp, "probe.txt")):
                break
            time.sleep(0.1)
        if perm is not None:
            r = rpc(self.root_dir, "daemon/respond_permission", {"request_id": perm["request_id"], "decision": "allow"})
            self.assertTrue(r["delivered"])
        deadline = time.time() + 30
        while time.time() < deadline:
            snap = rpc(self.root_dir, "daemon/get_snapshot", {"target_id": tid})
            if snap["status"] == "done":
                break
            time.sleep(0.1)
        self.assertTrue(os.path.exists(os.path.join(self.tmp, "probe.txt")))
        rpc(self.root_dir, "daemon/close_session", {"target_id": tid})

    def test_live_codex_app_server_lifecycle(self):
        if not shutil.which("codex"):
            self.skipTest("codex binary not installed")
        subprocess.check_call(
            [sys.executable, DAEMON_SCRIPT, "--serve", "--daemonize", "--root", self.root_dir],
            timeout=10,
        )
        hist = rpc(self.root_dir, "daemon/list_history", {"harness": "codex", "cwd": self.tmp})
        self.assertIn("sessions", hist)
        item = rpc(self.root_dir, "daemon/create_session", {"harness": "codex", "cwd": self.tmp})
        self.assertEqual(item["agent_kind"], "Codex")
        rpc(self.root_dir, "daemon/close_session", {"target_id": item["id"]})


class CursorAcpArgvTests(unittest.TestCase):
    def test_yolo_uses_force_before_acp_subcommand(self):
        import importlib.util

        daemon_dir = os.path.dirname(DAEMON_SCRIPT)
        sys.path.insert(0, daemon_dir)
        acp_path = os.path.join(daemon_dir, "tk_acp.py")
        spec = importlib.util.spec_from_file_location("tk_acp", acp_path)
        assert spec is not None and spec.loader is not None
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        self.assertEqual(
            mod.cursor_acp_argv("/usr/bin/cursor-agent", "yolo"),
            ["/usr/bin/cursor-agent", "--force", "acp"],
        )
        self.assertEqual(
            mod.cursor_acp_argv("agent", "auto", "gpt-5"),
            ["agent", "--auto-review", "--model", "gpt-5", "acp"],
        )
        self.assertEqual(
            mod.cursor_acp_argv("cursor-agent", "plan"),
            ["cursor-agent", "--plan", "acp"],
        )
        self.assertEqual(
            mod.cursor_acp_argv("cursor-agent", "default"),
            ["cursor-agent", "acp"],
        )
        self.assertEqual(
            mod.cursor_acp_argv("cursor-agent", "ask"),
            ["cursor-agent", "--mode", "ask", "acp"],
        )
        self.assertEqual(mod.cursor_mode_id("default"), "agent")
        self.assertEqual(mod.cursor_mode_id("search"), "ask")
        self.assertEqual(mod.cursor_mode_id("architect"), "plan")
        self.assertEqual(mod.cursor_mode_id("yolo"), "yolo")

        common = sys.modules["tk_common"]
        self.assertEqual(common.parse_context_token_size("256k"), 256_000)
        self.assertEqual(common.parse_context_token_size("1m"), 1_000_000)
        self.assertEqual(common.parse_context_token_size("500K"), 500_000)
        self.assertEqual(common.parse_context_token_size(""), 0)
        self.assertEqual(common.parse_context_token_size("nope"), 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
