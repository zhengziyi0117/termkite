"""Only the resume capability, with different timestamp offsets and optionally conflicting ownership."""
import json
import os
import sys

for line in sys.stdin:
    req = json.loads(line)
    mid, method, params = req["id"], req["method"], req["params"]
    with open(os.environ["ACP_MOCK_TRACE"],"a") as f:
        f.write(method+"\n")
    if method=="initialize":
        result={"protocolVersion":1,"agentCapabilities":{"sessionCapabilities":{"list":{},"resume":{}}}}
    elif method=="session/list":
        rows=[{"sessionId":"old","cwd":os.getcwd(),"updatedAt":"2026-12-18T12:10:00+08:00"},
              {"sessionId":"new","cwd":os.getcwd(),"updatedAt":"2026-12-18T06:00:00Z"}]
        if os.environ["ACP_MOCK_SCENARIO"]=="conflict":
            rows.append(dict(sessionId="new",cwd="/other-project"))
        result={"sessions":rows}
    elif method=="session/resume":
        assert params["sessionId"]=="new"
        result={"sessionId":"foreign" if os.environ["ACP_MOCK_SCENARIO"]=="wrong-reply" else "new"}
    else:
        raise ValueError("unexpected ACP method")
    print(json.dumps({"jsonrpc":"2.0","id":mid,"result":result}),flush=True)
