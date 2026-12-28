"""Real daemon --stdio, synthetic Codex native subprocess. No accounts or network."""
import json
import os
from pathlib import Path
import selectors
import subprocess
import sys
import tempfile
import time
import unittest

class CodexRoutes(unittest.TestCase):
    def setUp(self):
        td = tempfile.TemporaryDirectory(prefix="tk-codex-routes-")
        self.addCleanup(td.cleanup)
        root=Path(td.name); self.cwd=str(root/"project")
        os.mkdir(self.cwd,0o700)
        bin=root/"bin";bin.mkdir(mode=0o700); script=bin/"codex"
        src=Path(__file__).resolve().parents[1]/"src/codex/history_fixture.py"
        script.write_text("#!"+sys.executable+"\n"+src.read_text()); script.chmod(0o700)
        from fixture_codex_socket import serve_codex
        env={"PATH":str(bin),"HOME":str(root)}
        self.server=serve_codex(self, env, self.cwd)
        self.proc=subprocess.Popen([os.environ["TERMKITE_QA_BIN"],"--stdio"],stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,text=True,env=env)
        self.addCleanup(self.stop)

    def stop(self):
        self.proc.stdin.close()
        try:self.proc.wait(3)
        except subprocess.TimeoutExpired:self.proc.kill();self.proc.wait(3)
        self.proc.stdout.close()

    def rpc(self,method,**p):
        self.proc.stdin.write(json.dumps({"jsonrpc":"2.0","id":1,"method":"daemon/"+method,"params":p})+"\n")
        self.proc.stdin.flush()
        with selectors.DefaultSelector() as sel:
            sel.register(self.proc.stdout,selectors.EVENT_READ)
            self.assertTrue(sel.select(6),"daemon RPC timed out")
        return json.loads(self.proc.stdout.readline())

    def ok(self,method,**p):
        v=self.rpc(method,**p); self.assertIn("result",v,v); return v["result"]

    def test_missing_daemon_never_falls_back_to_another_transport(self):
        path = Path(self.server.server_address)
        path.unlink()
        root = path.parents[2]
        cli = root / "bin/codex"
        cli.write_text("#!" + sys.executable + "\nimport os,sys\n"
                       "with open(os.environ['HOME']+'/calls','a') as f: print(' '.join(sys.argv[1:]),file=f)\n"
                       "sys.exit(2)\n")
        reply = self.rpc("list_history", harness="codex", cwd=self.cwd)
        self.assertIn("Codex Daemon", reply["error"]["message"])
        self.assertEqual((root / "calls").read_text().splitlines(), ["app-server daemon start"])

    def test_list_and_explicit_foreign_resume(self):
        cfg={"harness":"codex","cwd":self.cwd}
        self.assertEqual([v["id"] for v in self.ok("list_history",**cfg)["sessions"]],["mine","old"])
        self.assertEqual(self.ok("list_sessions")["items"],[])
        self.assertIn("error",self.rpc("create_session",resume_session_id="foreign",**cfg))
        self.assertEqual(self.ok("list_sessions")["items"],[])

    def test_resume_controls_question_and_exact_turn(self):
        tid=self.ok("create_session",harness="codex",cwd=self.cwd,continue_last=True)["target_id"]
        def wait_for(f):
            until=time.monotonic()+3
            while time.monotonic()<until:
                s=self.ok("get_snapshot",target_id=tid)
                if f(s):return s
                time.sleep(.01)
            self.fail("no matching native update")
        def mode(s):
            return next(o for o in s["context"]["session_options"] if o["id"] == "mode")
        def choices(s):
            return [c["value"] for c in mode(s)["choices"]]
        s=wait_for(lambda s:s["context"].get("model_choices") and "approve-for-me" in choices(s))
        self.assertEqual(choices(s), ["default", "approve-for-me", "full", "read-only"])
        self.assertTrue(self.ok("send_prompt",target_id=tid,text="/mode approve-for-me")["accepted"])
        pending=wait_for(lambda s:mode(s)["current_value"]=="approve-for-me")
        self.assertEqual(pending["context"]["permission_mode"], "default")
        self.assertEqual(s["source"],"codex_app_server")
        self.assertEqual(s["session_title"],"mine")
        self.assertEqual([m["text"] for m in s["messages"]],["question","answer"])
        self.assertIn("effort",s["context"]["supported_controls"])
        for input in ("/model fixture-model --reasoning=high --speed=fast","/mode plan","fixture prompt"):
            self.assertTrue(self.ok("send_prompt",target_id=tid,text=input)["accepted"])
        s=wait_for(lambda s:s.get("pending_question"))
        key=s["pending_question"]["request_id"]
        self.assertFalse(self.ok("respond_permission",target_id=tid,request_id=key,decision="allow")["delivered"])
        args={"target_id":tid,"request_id":key,"decision":"answer","message":json.dumps({"answers":{"q":["one"]}})}
        self.assertTrue(self.ok("respond_permission",**args)["delivered"])
        self.assertFalse(self.ok("respond_permission",**args)["delivered"])
        s=wait_for(lambda s:s["status"]=="done" and s["session_title"]=="Summarized Codex thread")
        self.assertEqual(s["context"]["context_percent"],25)
        self.assertTrue(any("native reply" in m["text"] for m in s["messages"]))
        self.assertTrue(any("fixture step" in m["text"] for m in s["messages"]))
