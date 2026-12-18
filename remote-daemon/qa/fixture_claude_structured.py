"""Synthetic native stream/control process. Never imports an SDK or uses an account."""
import json, os, sys, time

UUID = "aaaa0000-bbbb-4ccc-9ddd-eeeeeeeeeeee"
def send(**value):
    print(json.dumps(value), flush=True)

if sys.argv[1:2] == ["agents"]:
    if "--help" in sys.argv:
        print("agents --json --all --cwd DIRECTORY")
    else:
        assert sys.argv[1:] == ["agents","--json","--all","--cwd",os.getcwd()]
        row = {"cwd":os.getcwd(), "kind":"background", "state":"done","sessionId":UUID,
               "startedAt":123,"name":"fixture"}
        print(json.dumps([row, dict(row,cwd="/other",sessionId="bbbb0000-bbbb-4ccc-9ddd-eeeeeeeeeeee"),
                         dict(row,pid=999,sessionId="cccc0000-bbbb-4ccc-9ddd-eeeeeeeeeeee")]))
    sys.exit(0)

resumed = "--resume" in sys.argv
sid = sys.argv[sys.argv.index("--resume")+1] if resumed else "native-fixture-id"
if os.environ.get("BAD_SID") and resumed: sid = "not-the-selected-session"
assert sys.argv[sys.argv.index("--permission-prompt-tool")+1] == "stdio"
late_foreign = resumed and os.environ.get("ACK_THEN_FOREIGN")
if not late_foreign:
    send(type="system",subtype="init",session_id=sid,cwd=os.getcwd(),model="fixture-a",permissionMode="default")
for line in sys.stdin:
    event=json.loads(line)
    if event["type"]=="control_request":
        req=event["request"]; rid=event["request_id"]; subtype=req["subtype"]
        if subtype=="initialize":
            assert req.get("hooks") is None
            info={"models":[{"value":"fixture-a","displayName":"Fixture A"},{"value":"fixture-b","displayName":"Fixture B"}]}
        elif subtype=="set_model":
            assert req["model"] == "fixture-b";info={}
        else: raise ValueError("unexpected fixture control")
        send(type="control_response",session_id=sid,response={"request_id":rid,"subtype":"success","response":info})
        if late_foreign and subtype=="initialize":
            time.sleep(.15)
            send(type="system",subtype="init",session_id=sid,cwd="/different-project",model="fixture-a",permissionMode="default")
    elif event["type"]=="user":
        send(type="assistant",session_id=sid,message={"role":"assistant","model":"fixture-b","usage":{"input_tokens":12,"cache_read_input_tokens":7},"content":[]})
        send(type="control_request",request_id="native-q",request={"subtype":"can_use_tool","tool_name":"AskUserQuestion","input":{"questions":[{"question":"Choose example","options":[{"label":"Example A"},{"label":"Example B"}]}]}})
    elif event["type"]=="control_response":
        result=event["response"]["response"]
        if result["behavior"] == "allow": assert result["updatedInput"]["answers"] == {"Choose example":"Example A"}
        else: assert result["behavior"] == "deny"
        send(type="result",session_id=sid,subtype="success",result="done",total_cost_usd=.01,usage={"input_tokens":20,"cache_read_input_tokens":9,"cache_creation_input_tokens":1,"output_tokens":3})
