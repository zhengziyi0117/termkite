"""Rust host to native Claude wire, deterministic synthetic data only."""
import json,os,selectors,subprocess,sys,tempfile,time,unittest
from pathlib import Path

UUID = "aaaa0000-bbbb-4ccc-9ddd-eeeeeeeeeeee"

class ClaudeNative(unittest.TestCase):
    def setup_host(self, bad_identity=False, late_foreign=False):
        tmp=tempfile.TemporaryDirectory(prefix="tk-claude-native-"); self.addCleanup(tmp.cleanup)
        root=Path(tmp.name);directory=root/"project";directory.mkdir();self.cwd=str(directory)
        binary=root/"bin";binary.mkdir()
        fixture=binary/"claude";fixture.write_text("#!"+sys.executable+"\n"+Path(__file__).with_name("fixture_claude_structured.py").read_text());fixture.chmod(0o700)
        self.proc=subprocess.Popen([os.environ["TERMKITE_QA_BIN"],"--stdio"],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,
                        env={"PATH":str(binary),"HOME":str(root),"BAD_SID":"1" if bad_identity else "", "ACK_THEN_FOREIGN":"1" if late_foreign else ""})
        self.addCleanup(self.stop)

    def stop(self):
        self.proc.stdin.close()
        try:self.proc.wait(4)
        except subprocess.TimeoutExpired:self.proc.kill();self.proc.wait(3)
        self.proc.stdout.close()

    def rpc(self,name,**args):
        self.proc.stdin.write(json.dumps({"jsonrpc":"2.0","id":"mock","method":"daemon/"+name,"params":args})+"\n");self.proc.stdin.flush()
        with selectors.DefaultSelector() as s:
            s.register(self.proc.stdout,selectors.EVENT_READ);self.assertTrue(s.select(10),"timeout")
        return json.loads(self.proc.stdout.readline())

    def ok(self,name,**args):
        r=self.rpc(name,**args);self.assertNotIn("error",r);return r["result"]

    def until(self,tid,pred):
        deadline=time.monotonic()+4
        while time.monotonic()<deadline:
            s=self.ok("get_snapshot",target_id=tid)
            if pred(s): return s
            time.sleep(.015)
        self.fail("missing fixture event")

    def test_history_claims_are_exclusive_and_project_bound(self):
        self.setup_host()
        cfg={"harness":"claude","cwd":self.cwd}
        self.assertEqual([v["id"] for v in self.ok("list_history",**cfg)["sessions"]],[UUID])
        self.assertIn("error",self.rpc("create_session",**cfg,resume_session_id="bbbb0000-bbbb-4ccc-9ddd-eeeeeeeeeeee"))
        self.assertIn("error",self.rpc("create_session",**cfg,continue_last=True))
        tid=self.ok("create_session",**cfg,resume_session_id=UUID)["id"]
        self.assertIn("error",self.rpc("create_session",**cfg,resume_session_id=UUID))
        self.assertTrue(self.ok("close_session",target_id=tid)["closed"])
        self.ok("create_session",**cfg,resume_session_id=UUID)

    def test_mismatched_native_resume_identity_rejected_before_prompt(self):
        self.setup_host(True)
        self.assertIn("error",self.rpc("create_session",harness="claude",cwd=self.cwd,resume_session_id=UUID))
        self.assertEqual(self.ok("list_sessions")["items"],[])

    def test_ack_with_matching_uuid_does_not_unlock_a_foreign_project(self):
        self.setup_host(late_foreign=True)
        self.assertIn("error",self.rpc("create_session",harness="claude",cwd=self.cwd,resume_session_id=UUID))
        self.assertEqual(self.ok("list_sessions")["items"],[])

    def test_one_shot_typed_question_models_and_usage(self):
        self.setup_host()
        tid=self.ok("create_session",harness="claude",cwd=self.cwd)["id"]
        s=self.until(tid,lambda s: set(s["context"].get("supported_controls",[]))=={"model","history"})
        self.assertEqual(s["source"],"claude_stream_json")
        self.assertIn("error",self.rpc("send_prompt",target_id=tid,text="/model unknown"))
        self.ok("send_prompt",target_id=tid,text="/model fixture-b")
        s=self.until(tid,lambda s:s["context"]["model"]=="fixture-b")
        for decision in ("answer","cancel"):
            self.ok("send_prompt",target_id=tid,text="fixture prompt")
            q=self.until(tid,lambda s:s.get("pending_question"))["pending_question"];key=q["request_id"]
            self.assertFalse(self.ok("respond_permission",target_id=tid,request_id=key,decision="allow")["delivered"])
            msg=json.dumps({"answers":{"q1":["Example A"]}}) if decision=="answer" else ""
            self.assertTrue(self.ok("respond_permission",target_id=tid,request_id=key,decision=decision,message=msg)["delivered"])
            self.assertFalse(self.ok("respond_permission",target_id=tid,request_id=key,decision=decision,message=msg)["delivered"])
            s=self.until(tid,lambda s:s["status"]=="done");self.assertEqual(s["context"]["context_tokens"],19)
        self.assertEqual(s["context"]["total_input_tokens"],42)
        self.assertEqual(s["context"]["output_tokens"],6)
        self.assertEqual(s["context"]["total_cost_usd"],.01)

if __name__=="__main__":unittest.main()
