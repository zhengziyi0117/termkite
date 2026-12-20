"""Black-box QA for text_delta streaming and ACP activities lifecycle.
TERMKITE_QA_BIN=/absolute/path/to/termkite-daemon python3 -m unittest discover -s qa -p test_activities_delta.py
"""

import json, os, selectors, shutil, subprocess, sys, tempfile, time, unittest
from pathlib import Path

MOCK_AGY = r"""
import json, os, sys

def send(obj):
    sys.stdout.write(json.dumps(obj, ensure_ascii=False) + "\n")
    sys.stdout.flush()

def update(sid, payload):
    send({"jsonrpc": "2.0", "method": "session/update", "params": {"sessionId": sid, "update": payload}})

SID = "sess-qa-act-1"
CONV = "11111111-2222-3333-4444-555555555555"
LOG = os.environ.get("MOCK_AGY_LOG")
def log(entry):
    if LOG:
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(json.dumps(entry, ensure_ascii=False) + "\n")

MODEL_CFG = [{
    "id": "model",
    "name": "Model",
    "category": "model",
    "currentValue": "Orchestrator (Carbon)",
    "options": [
        {"value": "Orchestrator (Carbon)", "name": "Orchestrator (Carbon)"},
        {"value": "Orchestrator (Neon)", "name": "Orchestrator (Neon)"},
    ],
}]

for raw in sys.stdin:
    raw = raw.strip()
    if not raw:
        continue
    msg = json.loads(raw)
    mid = msg.get("id")
    method = msg.get("method")
    log({"pid": os.getpid(), "method": method, "params": msg.get("params")})
    if method == "initialize":
        send({"jsonrpc": "2.0", "id": mid, "result": {
            "protocolVersion": 1,
            "agentInfo": {"name": "Mock Agy", "version": "1.6.0"},
            "agentCapabilities": {
                "loadSession": True,
                "sessionCapabilities": {"list": {}, "resume": {}},
            },
        }})
    elif method == "session/list":
        send({"jsonrpc": "2.0", "id": mid, "result": {"sessions": [
            {"sessionId": "hist-act-1", "title": "Replay Session", "cwd": os.getcwd()},
        ]}})
    elif method == "session/new":
        send({"jsonrpc": "2.0", "id": mid, "result": {"sessionId": SID, "configOptions": MODEL_CFG}})
    elif method == "session/resume":
        send({"jsonrpc": "2.0", "id": mid, "result": {
            "sessionId": msg["params"]["sessionId"],
            "configOptions": MODEL_CFG,
        }})
    elif method == "session/load":
        rsid = msg["params"]["sessionId"]
        update(rsid, {"sessionUpdate": "user_message_chunk", "content": {"type": "text", "text": "start replay"}})
        update(rsid, {
            "sessionUpdate": "tool_call",
            "toolCallId": "tc-replay-sub",
            "kind": "other",
            "title": "Run tool",
            "rawInput": {"Role": "History Auditor", "TypeName": "research", "Prompt": "Audit"},
            "status": "in_progress",
        })
        update(rsid, {
            "sessionUpdate": "tool_call_update",
            "toolCallId": "tc-replay-sub",
            "status": "completed",
            "content": [{"type": "content", "content": {"type": "text", "text": "Subagent conversationId: " + CONV}}],
        })
        update(rsid, {
            "sessionUpdate": "user_message_chunk",
            "content": {"type": "text", "text": "[Message] sender=" + CONV + " content=Task finished with result:\nReplay green"},
        })
        update(rsid, {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "replay done"}})
        send({"jsonrpc": "2.0", "id": mid, "result": {"sessionId": rsid, "configOptions": MODEL_CFG}})
    elif method == "session/set_config_option":
        val = msg["params"]["value"]
        cfg = [dict(MODEL_CFG[0], currentValue=val)]
        send({"jsonrpc": "2.0", "id": mid, "result": {"configOptions": cfg}})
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
        elif text == "post_turn_bg":
            update(SID, {
                "sessionUpdate": "tool_call",
                "toolCallId": "tc-post-1",
                "kind": "execute",
                "title": "Dev Server",
                "rawInput": {"CommandLine": "npm run dev", "IsDaemon": True},
                "status": "in_progress",
            })
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
            import time
            time.sleep(0.08)
            update(SID, {
                "sessionUpdate": "tool_call_update",
                "toolCallId": "tc-post-1",
                "status": "failed",
                "rawOutput": "Server stopped cleanly",
            })
        elif text == "notify_done":
            update(SID, {
                "sessionUpdate": "user_message_chunk",
                "content": {"type": "text", "text": "[Message] sender=" + CONV + " content=Task finished with result:\nAll green"},
            })
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
        elif text == "slow_turn":
            import time
            time.sleep(0.35)
            update(SID, {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "slow-done"}})
            send({"jsonrpc": "2.0", "id": mid, "result": {"stopReason": "end_turn"}})
        else:
            update(SID, {"sessionUpdate": "agent_message_chunk", "content": {"type": "text", "text": "echo:" + text}})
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
        self.mock_log = self.base / "mock_agy.log"
        self.env = dict(os.environ, PATH=str(self.bin), HOME=str(self.base), MOCK_AGY_LOG=str(self.mock_log))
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

    def test_session_id_in_list_and_mid_turn_queue(self):
        tid = self.rpc("create_session", harness="agy", cwd=str(self.cwd))["target_id"]
        items = self.rpc("list_sessions")["items"]
        self.assertEqual(items[0]["session_id"], "sess-qa-act-1")

        self.assertTrue(self.rpc("send_prompt", target_id=tid, text="slow_turn")["accepted"])
        q1 = self.rpc("send_prompt", target_id=tid, text="drop_me")
        q2 = self.rpc("send_prompt", target_id=tid, text="run_next")
        self.assertTrue(q1["queued"])
        self.assertTrue(q2["queued"])
        self.assertEqual(q2["queue_len"], 2)

        removed = self.rpc("cancel_queued_prompt", target_id=tid, queued_id=q1["queued_id"])
        self.assertEqual(removed, {"removed": True, "text": "drop_me"})

        until = time.monotonic() + 5
        while time.monotonic() < until:
            snap = self.rpc("get_snapshot", target_id=tid)
            if snap["status"] == "done" and not snap["queued_prompts"] and any(
                m["text"] == "echo:run_next" for m in snap["messages"]
            ):
                break
            time.sleep(0.03)
        else:
            self.fail("queued follow-up prompt did not auto-dispatch after slow_turn")

    def test_agent_version_post_turn_activity_replay_and_reload(self):
        # 1) Create session & verify agent_version + list_sessions activity counts.
        tid = self.rpc("create_session", harness="agy", cwd=str(self.cwd))["target_id"]
        snap = self.rpc("get_snapshot", target_id=tid)
        self.assertEqual(snap["context"]["agent_version"], "1.6.0")

        # 2) Post-turn tool_call_update updates activities without adding chat messages.
        self.rpc("send_prompt", target_id=tid, text="post_turn_bg")
        snap = self.wait_done(tid)
        msg_count = len(snap["messages"])
        self.assertEqual(snap["activities"][0]["id"], "tc-post-1")
        until = time.monotonic() + 3
        while time.monotonic() < until:
            snap = self.rpc("get_snapshot", target_id=tid)
            if snap["activities"] and snap["activities"][0]["status"] == "error":
                break
            time.sleep(0.03)
        else:
            self.fail("post-turn tool_call_update did not update activity status")
        self.assertEqual(len(snap["messages"]), msg_count)
        self.assertIn("Server stopped cleanly", snap["activities"][0]["output_preview"])
        item = self.rpc("list_sessions")["items"][0]
        self.assertEqual(item["running_activities"], 0)
        self.assertEqual(item["total_activities"], 1)

        # 3) Reload session respawns ACP child, calls session/resume, switches model, keeps messages.
        reloaded = self.rpc("reload_session", target_id=tid, model="Orchestrator (Neon)")
        self.assertEqual(reloaded, {"reloaded": True, "session_id": "sess-qa-act-1"})
        snap_after = self.rpc("get_snapshot", target_id=tid)
        self.assertEqual(snap_after["status"], "done")
        self.assertEqual(snap_after["context"]["model"], "Orchestrator (Neon)")
        self.assertEqual(len(snap_after["messages"]), msg_count)
        entries = [json.loads(line) for line in self.mock_log.read_text().splitlines() if line.strip()]
        pids_resumed = [e["pid"] for e in entries if e["method"] == "session/resume"]
        pids_new = [e["pid"] for e in entries if e["method"] == "session/new"]
        self.assertTrue(pids_resumed and pids_new and pids_resumed[-1] != pids_new[0])

        # 4) Resuming via session/load replays tool_call activities and skips [Message] sender=... user bubble.
        rtid = self.rpc("create_session", harness="agy", cwd=str(self.cwd), resume_session_id="hist-act-1")["target_id"]
        rsnap = self.rpc("get_snapshot", target_id=rtid)
        self.assertEqual(len(rsnap["activities"]), 1)
        self.assertEqual(rsnap["activities"][0]["title"], "History Auditor")
        self.assertEqual(rsnap["activities"][0]["status"], "done")
        self.assertIn("Replay green", rsnap["activities"][0]["output_preview"])
        self.assertFalse(any("[Message]" in m.get("text", "") for m in rsnap["messages"]))
        ritem = next(it for it in self.rpc("list_sessions")["items"] if it["id"] == rtid)
        self.assertEqual(ritem["total_activities"], 1)
        self.assertEqual(ritem["running_activities"], 0)
