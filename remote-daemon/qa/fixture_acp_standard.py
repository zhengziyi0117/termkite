"""Deterministic stdio fixture. Copied into an isolated PATH, never installed."""
import json
import os
import sys


def emit(**kwargs):
    print(json.dumps({"jsonrpc": "2.0", **kwargs}), flush=True)


def update(sid, kind, **payload):
    emit(method="session/update", params={"sessionId": sid, "update": {"sessionUpdate": kind, **payload}})


def line():
    msg = json.loads(sys.stdin.readline())
    with open(os.environ["ACP_MOCK_TRACE"], "a") as trace:
        trace.write((msg.get("method") or "reply") + "\n")
    return msg


def options(model):
    return [
        {"id": "engine", "type": "select", "category": "model", "name": "Engine", "currentValue": model,
         "options": [{"group": "test", "name": "Test", "options": [
             {"value": "M-1", "name": "One"}, {"value": "M-2", "name": "Two"}]}]},
        {"id": "permissionPolicy", "category": "mode", "currentValue": "Default",
         "options": [{"value": "Default", "name": "Default"}, {"value": "Review_Only", "name": "Review"}]},
    ]


def request(sid, rpc_id):
    emit(id=rpc_id, method="session/request_permission", params={
        "sessionId": sid,
        "toolCall": {"toolCallId": "tool", "title": "Mock action", "kind": "read"},
        "options": [{"optionId": "always", "kind": "allow_always"},
                    {"optionId": "one", "kind": "allow_once"}, {"optionId": "no", "kind": "reject_once"}],
    })


scenario = os.environ.get("ACP_MOCK_SCENARIO", "normal")
sid = "test-session"
new_count = 0
while True:
    try:
        msg = line()
    except json.JSONDecodeError:
        break
    mid = msg.get("id")
    method = msg["method"]
    params = msg.get("params") or {}
    if method == "initialize":
        assert params["clientCapabilities"] == {}
        assert params["protocolVersion"] == 1
        caps = {} if scenario == "minimal" else {"loadSession": True, "sessionCapabilities": {"list": {}, "close": {}}}
        if scenario == "load-only":
            caps = {"loadSession": True}
        emit(id=mid, result={"protocolVersion": 2 if scenario == "v2" else 1, "agentCapabilities": caps,
                            "authMethods": [{"id": "example-login"}]})
    elif method == "session/new":
        new_count += 1
        if new_count > 1:
            sid = "fresh-session-" + str(new_count)
        assert params == {"cwd": os.getcwd(), "mcpServers": []}
        if scenario == "auth":
            emit(id=mid, error={"code": -32000, "message": "PRIVATE_ERROR_DATA"})
        elif scenario == "no-id":
            emit(id=mid, result={})
        else:
            emit(id=mid, result={"sessionId": sid, "configOptions": options("M-1")})
    elif method == "session/list":
        if "cursor" not in params:
            emit(id=mid, result={"sessions": [
                {"sessionId": "other", "title": "Wrong project", "cwd": "/not-here"},
                {"sessionId": "old", "cwd": os.getcwd(), "updatedAt": "2026-01-01T01:00:00Z"},
            ], "nextCursor": "second"})
        else:
            emit(id=mid, result={"sessions": [
                {"sessionId": "recent", "title": "Recent session title", "cwd": os.getcwd(), "updatedAt": "2026-01-02T01:00:00Z"},
            ], "nextCursor": "second"})
    elif method == "session/load":
        sid = params["sessionId"]
        update("other", "agent_message_chunk", content={"type": "text", "text": "wrong"})
        update(sid, "user_message_chunk", content={"type": "text", "text": "former input"})
        update(sid, "agent_message_chunk", content={"type": "text", "text": "former output"})
        request(sid, 48)
        assert line()["result"]["outcome"]["outcome"] == "cancelled"
        emit(id=mid, result={})
    elif method == "session/set_config_option":
        if scenario == "mismatch":
            emit(id=mid, result={"configOptions": options("M-1")})
        elif scenario == "unconfirmed":
            emit(id=mid, result={})
        elif params["configId"] == "engine":
            assert params["value"] == "M-2"
            emit(id=mid, result={"configOptions": options("M-2")})
        else:
            assert params["configId"] == "permissionPolicy" and params["value"] == "Review_Only"
            opts = options("M-2")
            opts[1]["currentValue"] = params["value"]
            emit(id=mid, result={"configOptions": opts})
    elif method == "session/prompt":
        assert params["sessionId"] == sid
        if scenario == "questions":
            text=params["prompt"][0]["text"]
            if text=="ask":
                qs=[{"question":"Pick one","options":["(Recommended) Alpha","Beta"],"allow_other":False},
                    {"question":"Pick many","options":["One","Two"],"is_multi_select":True}]
                update(sid,"tool_call",toolCallId="question-tool",name="ask_question",status="in_progress",rawInput={"questions":qs})
                update(sid,"tool_call_update",toolCallId="question-tool",status="pending")
            else:
                assert text=="Q1: Alpha\nQ2: One, Two"
                update(sid,"agent_message_chunk",content={"type":"text","text":"answer accepted"})
            emit(id=mid,result={"stopReason":"end_turn"})
            continue
        if scenario=="plan":
            for status in ["in_progress","completed"]:
                update(sid,"plan",entries=[dict(status=status,content="Example")])
            for i in range(2):
                update(sid,"tool_call",toolCallId=str(i),title="mock",status="in_progress")
                update(sid,"tool_call_update",toolCallId=str(i),status="completed")
            update(sid,"agent_message_chunk",content={"type":"text","text":"done"})
            emit(id=mid,result={"stopReason":"end_turn"})
            continue
        if scenario=="titles":
            update(sid,"agent_message_chunk",content={"type":"text","text":"ok"})
            emit(id=mid,result={"stopReason":"end_turn"})
            update(sid,"session_info_update",title="Auto summarized title")
            continue
        emit(id="fs", method="fs/read_text_file", params={"sessionId": sid, "path": "/unused"})
        assert line()["error"]["code"] == -32601
        request("stale", 49)
        assert line()["result"]["outcome"]["outcome"] == "cancelled"
        request(sid, 50)
        if scenario == "cancel":
            request(sid, 51)
            assert line()["method"] == "session/cancel"
            for rpc_id in (50, 51):
                response = line()
                assert response["id"] == rpc_id and response["result"]["outcome"]["outcome"] == "cancelled"
            emit(id=mid, result={"stopReason": "cancelled"})
        else:
            choice = line()["result"]["outcome"]["optionId"]
            update(sid, "agent_message_chunk", content={"type": "text", "text": choice})
            update(sid, "usage_update", used=8, size=80)
            emit(id=mid, result={"stopReason": "end_turn"})
    elif method == "session/close":
        emit(id=mid, result={})
        break
    else:
        emit(id=mid, error={"code": -32601, "message": "unsupported"})
