"""ACP v1 handshakes, guarded history and controls through the real daemon stdin entry point.
Run with TERMKITE_QA_BIN=<built binary> python3 -m unittest discover -s qa.
Every subprocess is a deterministic local fixture; no installed provider/account is used.
"""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest


class AcpContract(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.home = Path(temp.name).resolve()
        commands = self.home / "bin"
        commands.mkdir()
        script = Path(__file__).with_name("fixture_acp_standard.py")
        mock = commands / "agy"
        mock.write_text("#!" + sys.executable + "\n" + script.read_text())
        mock.chmod(0o700)
        self.trace = self.home / "trace"
        self.argv_log = self.home / "argv.ndjson"
        self.env = dict(HOME=str(self.home), PATH=str(commands),
                        ACP_MOCK_TRACE=str(self.trace),
                        ACP_MOCK_ARGV=str(self.argv_log))
        self.exe = str(Path(os.environ["TERMKITE_QA_BIN"]).resolve())
        self.seq = 0

    def start(self, scenario="normal"):
        self.proc = subprocess.Popen([self.exe, "--stdio"], stdin=subprocess.PIPE,
                                     stdout=subprocess.PIPE, text=True,
                                     env={**self.env, "ACP_MOCK_SCENARIO": scenario})
        self.addCleanup(self.stop)

    def stop(self):
        self.proc.stdin.close()
        self.proc.wait(timeout=5)
        self.proc.stdout.close()

    def req(self, name, **params):
        self.seq += 1
        self.proc.stdin.write(json.dumps(dict(jsonrpc="2.0", method="daemon/"+name,
                                              id=self.seq, params=params))+"\n")
        self.proc.stdin.flush()
        res = json.loads(self.proc.stdout.readline())
        self.assertEqual(res["id"], self.seq)
        return res

    def ok(self, name, **params):
        resp = self.req(name, **params)
        self.assertIn("result", resp)
        return resp["result"]

    def create(self, **extras):
        return self.ok("create_session", harness="agy", cwd=str(self.home), **extras)["target_id"]

    def test_project_history_and_replay(self):
        self.start()
        rows = self.ok("list_history", harness="agy", cwd=str(self.home))["sessions"]
        self.assertEqual([r["id"] for r in rows], ["recent", "old"])
        bad = self.req("create_session", harness="agy", cwd=str(self.home), resume_session_id="other")
        self.assertIn("error", bad)
        self.assertNotIn("session/load", self.trace.read_text())
        tid = self.create(continue_last=True)
        snap = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap["context"]["session_id"], "recent")
        self.assertEqual(snap["session_title"], "Recent session title")
        self.assertEqual([(m["role"], m["text"]) for m in snap["messages"]],
                         [("user","former input"), ("assistant","former output")])
        self.assertIsNone(snap["pending_approval"])
        self.assertEqual(self.trace.read_text().count("session/load"), 1)

    def test_no_listing_means_no_unverified_load(self):
        self.start("load-only")
        self.assertEqual(self.ok("list_history", harness="agy", cwd=str(self.home)), {"sessions":[]})
        bad = self.req("create_session",harness="agy",cwd=str(self.home),resume_session_id="guess")
        self.assertIn("error", bad)
        self.assertNotIn("session/load",self.trace.read_text())
        self.assertNotIn("session/new",self.trace.read_text())

    def resume_fixture(self):
        mock=self.home/"bin"/"agy"
        mock.write_text("#!"+sys.executable+"\n"+Path(__file__).with_name("fixture_acp_resume.py").read_text())

    def test_resume_only_checks_absolute_instants_and_exact_returned_identity(self):
        self.resume_fixture()
        self.start("resume")
        tid=self.create(continue_last=True)
        snap=self.ok("get_snapshot",target_id=tid)
        self.assertEqual(snap["context"]["session_id"],"new")
        self.assertEqual(snap["messages"],[])
        self.assertNotIn("session/load",self.trace.read_text())

    def test_conflicting_directory_for_same_native_id(self):
        self.resume_fixture()
        self.start("conflict")
        bad=self.req("create_session",harness="agy",cwd=str(self.home),resume_session_id="new")
        self.assertIn("error",bad)
        self.assertNotIn("session/resume",self.trace.read_text())

    def test_wrong_resumed_identity_stops_without_creating_fallback(self):
        self.resume_fixture()
        self.start("wrong-reply")
        self.assertIn("error",self.req("create_session",harness="agy",cwd=str(self.home),continue_last=True))
        self.assertNotIn("session/new",self.trace.read_text())
        self.assertEqual(self.ok("list_sessions")["items"],[])

    def test_grouped_options_exact_ids_and_no_fake_chat(self):
        self.start()
        tid = self.create(model="M-2")
        snap = lambda: self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap()["context"]["model_label"],"Two")
        self.assertIn("history",snap()["context"]["supported_controls"])
        for text in ["/model absent","/mode yolo","/option permissionPolicy missing"]:
            self.assertIn("error",self.req("send_prompt",target_id=tid,text=text))
        self.assertTrue(self.ok("send_prompt",target_id=tid,text="/mode Review_Only")["accepted"])
        self.assertEqual(snap()["context"]["permission_mode"],"Review_Only")
        self.assertEqual(snap()["messages"],[])
        self.assertEqual(self.trace.read_text().count("session/set_config_option"),2)

    def test_mismatched_option_confirmation(self):
        self.start("mismatch")
        tid = self.create()
        self.assertIn("error",self.req("send_prompt",target_id=tid,text="/model M-2"))
        self.assertEqual(self.ok("get_snapshot",target_id=tid)["context"]["model"],"M-1")

    def until(self,tid,pred):
        deadline=time.monotonic()+4
        while time.monotonic()<deadline:
            snap=self.ok("get_snapshot",target_id=tid)
            if pred(snap):return snap
            time.sleep(.02)
        self.fail("mock target did not reach expected state")

    def test_question_is_not_a_grant_requires_valid_answers_and_is_one_shot(self):
        self.start("questions")
        tid=self.create()
        self.ok("send_prompt",target_id=tid,text="ask")
        snap=self.until(tid,lambda s:s.get("pending_question"))
        q=snap["pending_question"];self.assertEqual(snap["status"],"waiting")
        self.assertTrue(q["questions"][0]["options"][0]["recommended"])
        r={"target_id":tid,"request_id":q["request_id"]}
        self.assertFalse(self.ok("respond_permission",decision="allow",**r)["delivered"])
        self.assertFalse(self.ok("respond_permission",decision="answer",message='{}',**r)["delivered"])
        reply=json.dumps({"answers":{"q1":["Alpha"],"q2":["One","Two"]}})
        self.assertTrue(self.ok("respond_permission",decision="answer",message=reply,**r)["delivered"])
        self.assertFalse(self.ok("respond_permission",decision="answer",message=reply,**r)["delivered"])
        snap=self.until(tid,lambda s:s["status"]=="done")
        self.assertEqual(snap["messages"][-1]["text"],"answer accepted")
        self.assertIsNone(snap["pending_question"])

    def test_plan_and_tools_order_survives_incremental_updates_and_reset(self):
        self.start("plan");tid=self.create()
        self.ok("send_prompt",target_id=tid,text="do")
        snap=self.until(tid,lambda s:s["status"]=="done")
        rows=[m for m in snap["messages"] if m["text"] or m["tools"]]
        self.assertEqual([r["text"] for r in rows],["do","- [x] Example","","","done"])
        self.assertEqual([r["tools"][0]["status"] for r in rows if r["tools"]],["done","done"])
        self.ok("send_prompt",target_id=tid,text="/new")
        snap=self.ok("get_snapshot",target_id=tid)
        self.assertEqual(snap["messages"],[]);self.assertEqual(snap["context"]["session_id"],"fresh-session-2")

    def test_session_info_update_overrides_derived_title_and_resets_on_new(self):
        self.start("titles")
        tid = self.create()
        self.assertEqual(self.ok("get_snapshot", target_id=tid)["session_title"], "agy")
        self.assertTrue(self.ok("send_prompt", target_id=tid, text="Check title sync")["accepted"])
        snap = self.until(tid, lambda s: s["status"] == "done" and s["session_title"] == "Auto summarized title")
        self.assertEqual(snap["session_title"], "Auto summarized title")
        items = self.ok("list_sessions")["items"]
        self.assertEqual(items[0]["title"], "Auto summarized title")
        self.assertTrue(self.ok("send_prompt", target_id=tid, text="/new")["accepted"])
        reset_snap = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(reset_snap["session_title"], "agy")

    def spawned_argvs(self):
        return [json.loads(line) for line in self.argv_log.read_text().splitlines() if line.strip()]

    def test_create_session_applies_options_and_reset_preserves_them(self):
        self.start("inherit")
        tid = self.create(
            model="M-2",
            permission_mode="Review_Only",
            session_options={"thought_level": "high", "stale_opt": "gone"},
        )
        snap = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap["context"]["model"], "M-2")
        self.assertEqual(snap["context"]["permission_mode"], "Review_Only")
        self.assertEqual(snap["context"]["reasoning_effort"], "high")
        self.assertEqual(self.spawned_argvs()[-1]["argv"], ["acp", "--stdio"])

        self.assertTrue(self.ok("send_prompt", target_id=tid, text="/new")["accepted"])
        after = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(after["context"]["session_id"], "fresh-session-2")
        self.assertEqual(after["context"]["model"], "M-2")
        self.assertEqual(after["context"]["permission_mode"], "Review_Only")
        self.assertEqual(after["context"]["reasoning_effort"], "high")

    def test_agy_yolo_launch_reload_toggle_and_reset(self):
        self.start("inherit")
        tid = self.create(
            model="M-2",
            permission_mode="yolo",
            session_options={"thought_level": "high"},
        )
        snap = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap["context"]["permission_mode"], "yolo")
        self.assertEqual(snap["context"]["model"], "M-2")
        self.assertEqual(snap["context"]["reasoning_effort"], "high")
        self.assertIn("reload", snap["context"]["supported_controls"])
        self.assertIn("yolo", snap["context"]["supported_controls"])
        self.assertEqual(
            self.spawned_argvs()[-1]["argv"],
            ["acp", "--stdio", "--dangerously-skip-permissions"],
        )
        # Cannot change mode in-place without reloading away from the YOLO process flag.
        self.assertIn("error", self.req("send_prompt", target_id=tid, text="/mode Review_Only"))

        self.ok("send_prompt", target_id=tid, text="keep me")
        self.until(tid, lambda s: s["status"] == "done")
        msg_count = len(self.ok("get_snapshot", target_id=tid)["messages"])

        reloaded_off = self.ok("reload_session", target_id=tid, permission_mode="Review_Only")
        self.assertTrue(reloaded_off["reloaded"])
        self.assertEqual(self.spawned_argvs()[-1]["argv"], ["acp", "--stdio"])
        self.assertNotEqual(self.spawned_argvs()[-1]["pid"], self.spawned_argvs()[-2]["pid"])
        snap_off = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap_off["context"]["permission_mode"], "Review_Only")
        self.assertEqual(snap_off["context"]["model"], "M-2")
        self.assertEqual(snap_off["context"]["reasoning_effort"], "high")
        self.assertEqual(len(snap_off["messages"]), msg_count)

        reloaded_on = self.ok("reload_session", target_id=tid, permission_mode="yolo")
        self.assertTrue(reloaded_on["reloaded"])
        self.assertEqual(
            self.spawned_argvs()[-1]["argv"],
            ["acp", "--stdio", "--dangerously-skip-permissions"],
        )
        snap_on = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap_on["context"]["permission_mode"], "yolo")
        self.assertEqual(len(snap_on["messages"]), msg_count)

        # /new from a YOLO session must respawn without --dangerously-skip-permissions while keeping model/options.
        self.assertTrue(self.ok("send_prompt", target_id=tid, text="/new")["accepted"])
        snap_reset = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(self.spawned_argvs()[-1]["argv"], ["acp", "--stdio"])
        self.assertEqual(snap_reset["context"]["permission_mode"], "Default")
        self.assertEqual(snap_reset["context"]["model"], "M-2")
        self.assertEqual(snap_reset["context"]["reasoning_effort"], "high")
        self.assertEqual(snap_reset["messages"], [])

    def test_cursor_yolo_places_force_before_acp(self):
        script = Path(__file__).with_name("fixture_acp_standard.py")
        cursor_bin = self.home / "bin" / "cursor-agent"
        cursor_bin.write_text("#!" + sys.executable + "\n" + script.read_text())
        cursor_bin.chmod(0o700)
        self.start("inherit")
        tid = self.ok(
            "create_session",
            harness="cursor",
            cwd=str(self.home),
            permission_mode="yolo",
        )["target_id"]
        self.assertEqual(self.spawned_argvs()[-1]["argv"], ["--force", "acp"])
        snap = self.ok("get_snapshot", target_id=tid)
        self.assertEqual(snap["context"]["permission_mode"], "yolo")
