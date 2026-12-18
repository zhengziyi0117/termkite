"""One explicit, local status call; raw peer keys and account metadata must stay on the host."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class TailnetInventory(unittest.TestCase):
    def test_one_fixed_command_only_projects_safe_fields(self):
        with tempfile.TemporaryDirectory() as td:
            home=Path(td).resolve(); bin=home/"bin";bin.mkdir(); trace=home/"trace"
            status={"BackendState":"Running","User":{"Email":"PRIVATE"},"Peer":{"PRIVATE-key":{"HostName":"lab-box","Online":True,"TailscaleIPs":["100.71.1.2"],"Endpoints":["PRIVATE"]}}}
            stub=bin/"tailscale"
            stub.write_text("#!"+sys.executable+"\nimport sys\nfrom pathlib import Path\n"
                +"assert sys.argv[1:]==['status','--json']\n"
                +"with Path("+repr(str(trace))+").open('a') as f: f.write('once\\n')\n"
                +"print("+repr(json.dumps(status))+")\n")
            stub.chmod(0o700)
            requests=[{"id":1,"method":"daemon/health","params":{}},
                      {"id":2,"method":"daemon/discover_tailscale_peers","params":{"command":"ignored"}},
                      {"id":3,"method":"daemon/discover_tailscale_peers","params":{}}]
            env=dict(os.environ,HOME=str(home),PATH=str(bin))
            proc=subprocess.run([os.environ["TERMKITE_QA_BIN"],"--stdio"],input="".join(json.dumps(dict(r,jsonrpc="2.0"))+"\n" for r in requests),text=True,env=env,capture_output=True,timeout=12,check=True)
            replies=list(map(json.loads,proc.stdout.splitlines()))
            self.assertIn("error",replies[1]);self.assertEqual(trace.read_text(),"once\n")
            self.assertEqual(replies[2]["result"],{"peers":[{"name":"lab-box","address":"100.71.1.2","online":True}]})
            self.assertNotIn("PRIVATE",proc.stdout+proc.stderr)
