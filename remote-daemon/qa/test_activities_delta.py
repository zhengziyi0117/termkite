"""Black-box QA for text_delta streaming and ACP activities lifecycle.
TERMKITE_QA_BIN=/absolute/path/to/termkite-daemon python3 -m unittest discover -s qa -p test_activities_delta.py
"""

import json, os, selectors, shutil, subprocess, sys, tempfile, time, unittest
from pathlib import Path

MOCK_AGY = r"""
import json, sys

def send(obj):
    sys.stdout.write(json.dumps(obj, ensure_ascii=False) + "\n")
    sys.stdout.flush()

def update(sid, payload):
    send({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": payload}})

SID = "sess-qa-act-1"
CONV = "11111111-2222-3333-4444-555555555555"

for raw in sys.stdin:
    raw = raw.strip()
    if not raw:
        continue
    msg = json.loads(raw)
    mid = msg.get("id")
    method = msg.get("method")
    if method == "initialize":
        send({"jsonrpc": "2.0", "id": mid, "result": {"protocolVersion": 1, "agentCapabilities": {}}})
    elif method == "session/new":
        send({"jsonrpc": "2.0", "id": mid, "result": {"sessionId": SID}})
    elif method == "session/prompt":
        text = msg["params"]["prompt"][0]["text"]
        if text == "stream_chunks":
            update(SID, {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "你好💡"}})
            update(SID, {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "世界"}})
            update(SID, {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "!"}})
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
        elif text == "subagent_and_large_tool":
            update(SID, {
                "sessionUpdate": "tool_call",
                "toolCallId": "tc-sub-1",
                "kind": "other",
                "title": "Run tool",
                "rawInput": {"Role": "Code Reviewer", "TypeName": "research", "Prompt": "Inspect diff"},
                "status": "in_progress",
            })
            update(SID, {
                "sessionUpdate": "tool_call_update",
                "toolCallId": "tc-sub-1",
                "status": "completed",
                "content": [{"type": "content", "content": {"type": "text", "text": "Subagent conversationId: " + CONV}}],
            })
            update(SID, {
                "sessionUpdate": "tool_call",
                "toolCallId": "tc-big-1",
                "kind": "execute",
                "title": "big_output",
                "rawInput": {"command": "cat big"},
                "status": "in_progress",
            })
            update(SID, {
                "sessionUpdate": "tool_call_update",
                "toolCallId": "tc-big-1",
                "status": "completed",
                "rawOutput": "Z" * 9500,
            })
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
        elif text == "notify_done":
            update(SID, {
                "sessionUpdate": "user_message_chunk",
                "content": {"type": "text", "text": "[Message] sender=" + CONV + " content=Task finished with result:\nAll green"},
            })
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
        else:
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
"""


class ActivitiesAndDeltaQA(unittest.TestCase):
    def setUp(self):
        self.base = Path(tempfile.mkdtemp(prefix="tk-act-delta-qa-"))
        self.addCleanup(shutil.rmtree, self.base)
        self.root = self.base / "root"
        self.root.mkdir(mode=0o700)
        self.bin = self.base / "bin"
        self.bin.mkdir()
        self.cwd = self.base / "proj"
        self.cwd.mkdir()
        self.exe = str(Path(os.environ["TERMKITE_QA_BIN"]).resolve())
        self.env = dict(os.environ, PATH=str(self.bin), HOME=str(self.base))
        agy = self.bin / "agy"
        agy.write_text("#!" + sys.executable + "\n" + MOCK_AGY)
        agy.chmod(0o700)
        self.runner = subprocess.Popen(
            [self.exe, "--serve", "--root", str(self.root)],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            env=self.env,
        )
        self.addCleanup(self.stop)
        until = time.monotonic() + 5
        while time.monotonic() < until:
            if subprocess.run([self.exe, "--health", "--root", str(self.root)], env=self.env, capture_output=True).returncode == 0:
                break
            time.sleep(0.025)
        else:
            self.fail("daemon did not become healthy")

    def stop(self):
        if self.runner.poll() is None:
            try:
                self.rpc("shutdown")
            except Exception:
                pass
        if self.runner.poll() is None:
            self.runner.terminate()
            self.runner.wait(timeout=3)
        self.runner.stderr.close()

    def rpc(self, method, **params):
        js = {"jsonrpc": "2.0", "id": 1, "method": "daemon/" + method, "params": params}
        p = subprocess.run(
            [self.exe, "--rpc", "--root", str(self.root)],
            input=json.dumps(js) + "\n",
            text=True,
            capture_output=True,
            env=self.env,
            timeout=5,
        )
        self.assertEqual(p.returncode, 0, p.stderr)
        data = json.loads(p.stdout)
        self.assertNotIn("error", data, data)
        return data["result"]

    def read_events(self, sub, count, buf_state, timeout=5.0):
        sel = selectors.DefaultSelector()
        sel.register(sub.stdout, selectors.EVENT_READ)
        events = []
        until = time.monotonic() + timeout
        try:
            while len(events) < count and time.monotonic() < until:
                while b"\n" in buf_state[0] and len(events) < count:
                    line, buf_state[0] = buf_state[0].split(b"\n", 1)
                    if line.strip():
                        events.append(json.loads(line))
                if len(events) >= count:
                    break
                if not sel.select(timeout=0.2):
                    continue
                chunk = os.read(sub.stdout.fileno(), 65536)
                if not chunk:
                    break
                buf_state[0] += chunk
        finally:
            sel.close()
        return events

    def wait_done(self, tid):
        until = time.monotonic() + 5
        while time.monotonic() < until:
            snap = self.rpc("get_snapshot", target_id=tid)
            if snap["status"] == "done":
                return snap
            time.sleep(0.025)
        self.fail("turn did not finish")

    def test_text_delta_and_activities_lifecycle(self):
        tid = self.rpc("create_session", harness="agy", cwd=str(self.cwd))["target_id"]
        since_seq = self.rpc("health")["latest_seq"]
        sub = subprocess.Popen(
            [self.exe, "--subscribe", "--since", str(since_seq), "--target", tid, "--root", str(self.root)],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            env=self.env,
        )
        buf_state = [b""]
        try:
            attached = self.read_events(sub, 1, buf_state)[0]
            self.assertEqual(attached["type"], "attached")
            self.rpc("send_prompt", target_id=tid, text="stream_chunks")
            evs = self.read_events(sub, 5, buf_state)
            kinds = [e["kind"] for e in evs]
            self.assertEqual(kinds, ["turn_started", "session_updated", "text_delta", "text_delta", "turn_completed"])
            seqs = [e["seq"] for e in evs]
            self.assertEqual(seqs, list(range(seqs[0], seqs[0] + len(seqs))))
            self.assertEqual(evs[2]["delta"]["field"], "text")
            self.assertEqual(evs[2]["delta"]["offset"], 3)
            self.assertEqual(evs[2]["delta"]["chunk"], "世界")
            self.assertEqual(evs[3]["delta"]["offset"], 5)
            self.assertEqual(evs[3]["delta"]["chunk"], "!")
        finally:
            sub.terminate()
            sub.wait(timeout=3)
            sub.stdout.close()
            sub.stderr.close()

        snap = self.rpc("get_snapshot", target_id=tid)
        self.assertEqual(snap["messages"][-1]["text"], "你好💡世界!")

        self.rpc("send_prompt", target_id=tid, text="subagent_and_large_tool")
        snap = self.wait_done(tid)
        acts = snap["activities"]
        self.assertEqual(len(acts), 1)
        self.assertEqual(acts[0]["id"], "11111111-2222-3333-4444-555555555555")
        self.assertEqual(acts[0]["kind"], "subagent")
        self.assertEqual(acts[0]["title"], "Code Reviewer")
        self.assertEqual(acts[0]["status"], "running")

        tools = [t for m in snap["messages"] for t in m.get("tools", [])]
        big = next(t for t in tools if t["id"] == "tc-big-1")
        self.assertEqual(big["status"], "done")
        self.assertLessEqual(len(big["output_detail"]), 4096)

        msg_count_before = len(snap["messages"])
        self.rpc("send_prompt", target_id=tid, text="notify_done")
        snap2 = self.wait_done(tid)
        self.assertEqual(snap2["activities"][0]["status"], "done")
        self.assertIn("All green", snap2["activities"][0]["output_preview"])
        # The system notification itself must not appear as an extra user bubble beyond the prompt/reply.
        self.assertEqual(len(snap2["messages"]), msg_count_before + 2)
