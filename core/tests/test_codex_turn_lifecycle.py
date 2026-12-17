"""Regression tests exercising the Codex adapter against a deterministic stdio peer."""
from pathlib import Path
import sys
import tempfile
import threading
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src" / "daemon"))

from tk_codex import CodexAppServerAdapter


MOCK = r"""
import json
import sys

def send(message):
    print(json.dumps({"jsonrpc": "2.0", **message}), flush=True)

def notify(method, turn):
    send({"method": method, "params": {"threadId": "thread-1", "turn": turn}})

for line in sys.stdin:
    msg = json.loads(line)
    method, mid = msg["method"], msg.get("id")
    request = msg.get("params") or {}
    if method == "initialized":
        continue
    reply = {}
    if method == "thread/start":
        reply = {"thread": {"id": "thread-1"}, "serviceTier": sys.argv[1]}
    elif method == "thread/resume":
        reply = {"thread": {"id": request["threadId"]}, "serviceTier": sys.argv[1]}
    elif method == "turn/start":
        text = request["input"][0]["text"]
        turn_id = "turn-" + text
        progress = {"id": turn_id, "status": "inProgress"}
        notify("turn/started", progress)
        if text == "failure":
            terminal = {"id": turn_id, "status": "failed", "error": {"message": "rate limit"}}
            notify("turn/completed", terminal)
            notify("turn/started", progress)
        elif text.startswith("expect-"):
            assert request.get("serviceTier", "unset") == text[len("expect-"):], request
            notify("turn/completed", {"id": turn_id, "status": "completed"})
        reply = {"turn": progress}
    elif method == "turn/interrupt":
        send({"id": mid, "result": {}})
        # No completion until the client crosses an independent RPC barrier.
        continue
    elif method == "test/complete":
        notify("turn/completed", {"id": "turn-failure", "status": "completed"})
        notify("turn/completed", {"id": "turn-interrupt", "status": "interrupted"})
    send({"id": mid, "result": reply})
"""


class StubDaemon:
    def publish_event(self, event):
        pass

    def remove_pending_for_target(self, target):
        pass


class TestAdapter(CodexAppServerAdapter):
    def __init__(self, project: str, reported_tier: str = "flex"):
        super().__init__(StubDaemon(), "target-1", "codex", project, "Codex")
        self.reported_tier = reported_tier
        self.rpc_returned = threading.Event()

    def _spawn_cmd(self):
        return [sys.executable, "-u", "-c", MOCK, self.reported_tier]

    def _start_turn(self, text, client_msg_id, generation):
        try:
            super()._start_turn(text, client_msg_id, generation)
        finally:
            self.rpc_returned.set()


class CodexTurnLifecycleTests(unittest.TestCase):
    def setUp(self):
        project = tempfile.TemporaryDirectory()
        self.addCleanup(project.cleanup)
        self.adapter = TestAdapter(project.name)
        self.addCleanup(self.close_adapter)
        self.adapter.start()

    def close_adapter(self):
        self.close_peer(self.adapter)

    @staticmethod
    def close_peer(adapter):
        adapter.close()
        if adapter.proc:
            for fd in (adapter.proc.stdin, adapter.proc.stdout, adapter.proc.stderr):
                fd.close()

    def send(self, text, client_msg_id=""):
        self.adapter.rpc_returned.clear()
        self.assertTrue(self.adapter.send_prompt(text, client_msg_id)["accepted"])
        self.assertTrue(self.adapter.rpc_returned.wait(3), "The fake app server did not answer turn/start")

    def status(self):
        snap = self.adapter.to_snapshot_dto()
        return snap["status"], snap["status_message"]

    def test_failure_preceding_rpc_response_is_not_revived_or_lost(self):
        self.send("failure")
        self.assertEqual(("idle", "任务失败: rate limit"), self.status())
        with self.assertRaisesRegex(ValueError, "没有可取消"):
            self.adapter.cancel_turn()

    def test_interrupt_waits_for_terminal_event_and_ignores_stale_completion(self):
        self.send("failure")
        self.send("interrupt")
        self.adapter.cancel_turn()
        self.assertEqual("working", self.status()[0])
        rejected = self.adapter.send_prompt("expect-unset", "retry-me")
        self.assertEqual("busy", rejected["reason"])
        self.adapter._call_rpc("test/complete", {})
        self.assertEqual(("idle", "任务已中断"), self.status())
        self.send("expect-unset", "retry-me")
        self.assertEqual(("done", ""), self.status())

    def test_explicit_speed_uses_protocol_tiers_without_overriding_defaults(self):
        self.send("expect-unset")
        self.assertEqual(("done", ""), self.status())
        self.adapter.send_prompt("/model --speed=fast")
        self.send("expect-priority")
        self.assertEqual(("done", ""), self.status())
        self.adapter.send_prompt("/model --speed=standard")
        self.send("expect-default")
        self.assertEqual(("done", ""), self.status())

    def test_unacknowledged_prompt_stays_busy_until_late_completion(self):
        original_rpc = self.adapter._call_rpc

        def timeout_first(method, params, timeout=30):
            if method == "turn/start" and params["input"][0]["text"] == "uncertain":
                raise TimeoutError("simulated late acknowledgement")
            return original_rpc(method, params, timeout)

        self.adapter._call_rpc = timeout_first
        self.send("uncertain")
        self.assertEqual("working", self.status()[0])
        self.assertIn("结果未知", self.status()[1])
        self.assertFalse(self.adapter.send_prompt("expect-unset", "retry-later")["accepted"])
        for method, status in [("turn/started", "inProgress"), ("turn/completed", "completed")]:
            self.adapter._handle_server_notification(
                method, {"threadId": "thread-1", "turn": {"id": "late-turn", "status": status}}
            )
        self.assertEqual(("done", ""), self.status())
        self.send("expect-unset", "retry-later")
        self.assertEqual(("done", ""), self.status())

    def test_reset_blocks_while_busy_and_failed_reset_preserves_thread(self):
        self.send("interrupt")
        self.assertFalse(self.adapter.send_prompt("/new", "reset-retry")["accepted"])
        self.adapter.cancel_turn()
        self.adapter._call_rpc("test/complete", {})
        original_rpc = self.adapter._call_rpc
        entered, release, finished = threading.Event(), threading.Event(), threading.Event()
        original_publish = self.adapter.daemon.publish_event

        def failed_reset(method, params, timeout=30):
            if method == "thread/start":
                entered.set()
                if not release.wait(3):
                    raise AssertionError("Reset test did not release RPC")
                raise RuntimeError("reset failed")
            return original_rpc(method, params, timeout)

        def observe_reset(event):
            original_publish(event)
            if event["kind"] == "session_reset_error":
                finished.set()

        self.adapter._call_rpc = failed_reset
        self.adapter.daemon.publish_event = observe_reset
        self.assertTrue(self.adapter.send_prompt("/new", "reset-retry")["accepted"])
        self.assertTrue(entered.wait(3))
        try:
            self.assertFalse(self.adapter.send_prompt("expect-unset", "blocked")["accepted"])
            self.assertFalse(self.adapter.send_prompt("/reset", "duplicate-reset")["accepted"])
        finally:
            release.set()
        self.assertTrue(finished.wait(3))
        self.assertEqual("thread-1", self.adapter.native_session_id)
        self.assertEqual("interrupt", self.adapter.messages[0]["text"])
        self.assertIn("reset failed", self.status()[1])
        self.send("expect-unset", "blocked")
        self.assertEqual(("done", ""), self.status())

    def test_start_and_resume_normalize_reported_tiers_without_overriding_them(self):
        for wire_tier, ui_tier in (("priority", "fast"), ("default", "standard"), ("flex", "flex")):
            with self.subTest(tier=wire_tier), tempfile.TemporaryDirectory() as project:
                for resume_id in ("", "thread-1"):
                    adapter = TestAdapter(project, wire_tier)
                    try:
                        adapter.start(resume_session_id=resume_id)
                        self.assertEqual(ui_tier, adapter.context["service_tier"])
                        self.assertTrue(adapter.send_prompt("expect-unset")["accepted"])
                        self.assertTrue(adapter.rpc_returned.wait(3))
                        self.assertEqual("done", adapter.status)
                    finally:
                        self.close_peer(adapter)
