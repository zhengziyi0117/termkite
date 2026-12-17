"""Exercise the daemon RPC boundary and real local stdio, without live agents or SSH."""
from contextlib import redirect_stdout
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

DAEMON_DIR = Path(__file__).resolve().parents[1] / "src" / "daemon"
sys.path.insert(0, str(DAEMON_DIR))

from tk_acp_providers import PRESETS, probe, provider_argv
from tk_common import normalize_harness
from tk_server import TermKiteDaemon


class AcpProviderTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.home = Path(tmp.name).resolve()
        self.bin = self.home / "bin"
        self.bin.mkdir()
        self.trace = self.home / "trace"
        self.agent = self.bin / "mock-acp"
        self.agent.write_text(f"#!{sys.executable}\n" + Path(__file__).with_name("acp_provider_mock.py").read_text())
        self.agent.chmod(0o700)
        self.config = self.home / ".config/termkite/acp.json"
        self.config.parent.mkdir(parents=True, mode=0o700)
        self.config.write_text(json.dumps({"example": ["mock-acp", "stdio"]}))
        env = patch.dict(os.environ, {"HOME": str(self.home), "PATH": str(self.bin),
                                     "ACP_MOCK_TRACE": str(self.trace), "ACP_MOCK_SCENARIO": "normal"})
        env.start()
        self.addCleanup(env.stop)
        self.daemon = TermKiteDaemon(str(self.home))
        self.addCleanup(self.close_all)

    def close_all(self):
        for target in list(self.daemon._sessions):
            self.rpc("close_session", target_id=target)

    def rpc(self, method, **params):
        return self.daemon.handle_rpc("daemon/" + method, params)

    def start(self, **params):
        return self.rpc("create_session", harness="acp:example", cwd=str(self.home), **params)["id"]

    def wait_for(self, target, condition):
        end = time.monotonic() + 4
        while time.monotonic() < end:
            snap = self.rpc("get_snapshot", target_id=target)
            if condition(snap):
                return snap
            time.sleep(0.01)
        self.fail("Timed out awaiting mock agent state")

    def test_probe_and_resolution_are_data_only(self):
        self.config.write_text(json.dumps({"example": [str(self.agent), "$(ignored)", "with spaces"]}))
        (self.bin / "gemini").symlink_to(self.agent)
        out = io.StringIO()
        with redirect_stdout(out):
            probe()
        self.assertEqual(out.getvalue().splitlines(), [
            "TERMKITE_AI_READY", "TERMKITE_ACP=acp:example", "TERMKITE_ACP=acp:gemini",
        ])
        self.assertFalse(self.trace.exists())
        self.assertEqual(provider_argv("acp:example"), [str(self.agent), "$(ignored)", "with spaces"])
        self.assertEqual(provider_argv("acp:gemini"), [str(self.bin / "gemini"), "--acp"])
        for key, argv in PRESETS.items():
            self.assertEqual(normalize_harness("acp:" + key), "acp:" + key)
            self.assertNotIn(argv[0], ("npx", "uvx", "npm", "sh"))
        self.assertEqual(normalize_harness("codex"), "codex")

    def test_rejects_bad_ids_unsafe_config_and_missing_executable(self):
        for bad in ("acp:../../codex", "acp:local --force", "acp:X", "acp:", "acp:" + "a" * 49):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                normalize_harness(bad)
        for bad in [
            '{"example":"mock-acp --stdio"}', '{"example":["./mock-acp"]}', '{"example":["mock-acp","--yolo"]}',
            '{"example":["npx","ignored"]}', '{"example":["/bin/sh","-c","ignored"]}', '{"example":[]}',
            '{"example":["mock-acp"],"example":["mock-acp"]}', '{"gemini":["mock-acp"]}',
            '[]', "{" * 3000, " " * 32769, json.dumps({"example": ["mock-acp"] * 33}),
        ]:
            self.config.write_text(bad)
            with self.assertRaisesRegex(ValueError, "acp.json"):
                provider_argv("acp:example")
        self.config.write_text('{"example":["mock-acp"]}')
        self.config.chmod(0o666)
        with self.assertRaisesRegex(ValueError, "acp.json"):
            provider_argv("acp:example")
        self.config.chmod(0o600)
        other = self.config.rename(self.home / "other")
        self.config.symlink_to(other)
        with self.assertRaisesRegex(ValueError, "acp.json"):
            provider_argv("acp:example")
        self.config.unlink()
        self.config.write_text('{"example":["not-installed"]}')
        with self.assertRaisesRegex(ValueError, "安装"):
            self.start()
        self.assertFalse(self.trace.exists())

    def test_start_failure_no_fallback_or_secret_leak(self):
        with self.assertRaisesRegex(ValueError, "默认权限"):
            self.start(permission_mode="yolo")
        self.assertFalse(self.trace.exists())
        for scenario, message in [("v2", "v1"), ("no-id", "标识"), ("auth", "登录")]:
            os.environ["ACP_MOCK_SCENARIO"] = scenario
            with self.subTest(scenario=scenario), self.assertRaisesRegex((RuntimeError, ValueError), message) as exc:
                self.start()
            self.assertNotIn("PRIVATE_ERROR_DATA", str(exc.exception))
            self.assertEqual(self.rpc("list_sessions")["items"], [])
        self.assertEqual(self.trace.read_text().splitlines(), [
            "initialize", "initialize", "session/new", "initialize", "session/new",
        ])

    def test_capabilities_gate_history_and_close(self):
        os.environ["ACP_MOCK_SCENARIO"] = "minimal"
        self.start()
        self.assertEqual(self.rpc("list_history", harness="acp:example", cwd=str(self.home))["sessions"], [])
        self.close_all()
        with self.assertRaisesRegex(ValueError, "不支持恢复"):
            self.start(resume_session_id="recent")
        self.assertEqual(self.trace.read_text().splitlines(), ["initialize", "session/new", "initialize"])

    def test_explicit_load_requires_project_provenance(self):
        os.environ["ACP_MOCK_SCENARIO"] = "load-only"
        with self.assertRaisesRegex(ValueError, "当前项目"):
            self.start(resume_session_id="unknown")
        self.assertEqual(self.trace.read_text().splitlines(), ["initialize"])

    def test_model_switch_must_be_confirmed_by_agent(self):
        for scenario in ("mismatch", "unconfirmed"):
            os.environ["ACP_MOCK_SCENARIO"] = scenario
            target = self.start()
            self.assertFalse(self.rpc("send_prompt", target_id=target, text="/model M-2")["accepted"])
            self.assertEqual(self.rpc("get_snapshot", target_id=target)["context"]["model"], "M-1")

    def test_history_stays_in_project_and_replays_expected_session(self):
        sessions = self.rpc("list_history", harness="acp:example", cwd=str(self.home))["sessions"]
        self.assertEqual([row["id"] for row in sessions], ["recent", "old"])
        with self.assertRaisesRegex(ValueError, "当前项目"):
            self.start(resume_session_id="other")
        target = self.start(continue_last=True)
        snap = self.rpc("get_snapshot", target_id=target)
        self.assertEqual(snap["context"]["session_id"], "recent")
        self.assertEqual([m["text"] for m in snap["messages"]], ["former input", "former output"])
        self.assertFalse(snap.get("pending_approval"))
        self.assertEqual(self.trace.read_text().count("session/load"), 1)

    def test_grouped_options_and_opaque_mode_ids(self):
        target = self.start()

        def send(text):
            return self.rpc("send_prompt", target_id=target, text=text)["accepted"]

        self.assertFalse(send("/model unknown"))
        self.assertFalse(send("/mode yolo"))
        self.assertFalse(send("/option permissionPolicy bad"))
        self.assertTrue(send("/model M-2"))
        self.assertTrue(send("/mode Review_Only"))
        ctx = self.rpc("get_snapshot", target_id=target)["context"]
        self.assertEqual(ctx["available_models"], ["M-1", "M-2"])
        self.assertEqual(ctx["model_label"], "Two")
        self.assertEqual(ctx["permission_mode"], "Review_Only")
        self.assertEqual(ctx["session_options"][0]["id"], "permissionPolicy")
        self.assertEqual(self.trace.read_text().count("session/set_config_option"), 2)

    def test_one_shot_approval_expiry_and_replay(self):
        for expire in (False, True):
            target = self.start()
            self.rpc("send_prompt", target_id=target, text="mock", client_msg_id="once")
            snap = self.wait_for(target, lambda s: s["pending_approval"])
            self.assertEqual(snap["agent_kind"], "acp:example")
            pending = snap["pending_approval"]
            self.assertEqual(pending["session_id"], "test-session")
            self.assertEqual(pending["target_id"], target)
            if expire:
                self.daemon._sessions[target]._active_approval["expires_at_ms"] = 0
            params = {"request_id": pending["request_id"], "decision": "allow"}
            self.assertEqual(self.rpc("respond_permission", **params)["delivered"], not expire)
            self.assertFalse(self.rpc("respond_permission", **params)["delivered"])
            snap = self.wait_for(target, lambda s: s["status"] == "done")
            self.assertEqual(snap["messages"][-1]["text"], "no" if expire else "one")
            self.assertEqual(snap["context"]["context_tokens"], 8)
            self.assertTrue(self.rpc("send_prompt", target_id=target, text="mock", client_msg_id="once")["deduplicated"])
            self.assertEqual(self.daemon._ring[-1]["snapshot"]["target_id"], target)

    def test_cancel_answers_every_pending_permission(self):
        os.environ["ACP_MOCK_SCENARIO"] = "cancel"
        target = self.start()
        self.rpc("send_prompt", target_id=target, text="mock")
        self.wait_for(target, lambda s: len(self.daemon._pending_permissions) == 2)
        adapter = self.daemon._sessions[target]
        self.assertFalse(adapter.send_prompt("/new")["accepted"])
        self.assertFalse(adapter.send_prompt("another turn")["accepted"])
        self.rpc("cancel_turn", target_id=target)
        self.wait_for(target, lambda s: s["status"] == "done")
        self.assertEqual(self.trace.read_text().splitlines()[-3:], ["session/cancel", "reply", "reply"])
        self.assertFalse(self.daemon._pending_permissions)
