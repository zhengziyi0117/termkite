import json, os, sys
from pathlib import Path

kind = Path(sys.argv[0]).name
trace = Path(os.environ["TK_QA_TRACE"])


def note(obj):
    with trace.open("a") as f:
        f.write(json.dumps(obj) + "\n")


def put(obj):
    print(json.dumps(obj), flush=True)


def ans(i, result):
    put({"jsonrpc": "2.0", "id": i, "result": result})


def notify(method, params):
    put({"jsonrpc": "2.0", "method": method, "params": params})


def request(i, method, params):
    put({"jsonrpc": "2.0", "id": i, "method": method, "params": params})


def update(kind, text):
    notify(
        "session/update",
        {
            "sessionId": "session-fixture",
            "update": {
                "sessionUpdate": kind,
                "content": {"type": "text", "text": text},
            },
        },
    )


note([kind, "spawn", sys.argv[1:]])
if kind == "agy" and sys.argv[1:] == ["--version"]:
    print("agy 1.5.30")
    sys.exit(0)
sid = "session-fixture"
turn = None
queued = {}
if kind == "claude":
    put(
        {
            "type": "system",
            "subtype": "init",
            "session_id": sid,
            "cwd": os.getcwd(),
            "model": "test",
            "permissionMode": "default",
        }
    )
for line in sys.stdin:
    m = json.loads(line)
    i = m.get("id")
    method = m.get("method")
    p = m.get("params", {})
    if method is not None:
        note([kind, "method", method])
    if kind == "agy":
        if method == "initialize":
            ans(
                i,
                {
                    "protocolVersion": 1,
                    "agentCapabilities": {"sessionCapabilities": {"close": {}}},
                },
            )
        elif method == "session/new":
            ans(i, {"sessionId": sid})
        elif method == "session/prompt":
            turn = i
            txt = p["prompt"][0]["text"]
            note([kind, "prompt", txt])
            if txt == "parallel":
                for n in (51, 52):
                    queued[n] = True
                    request(
                        n,
                        "session/request_permission",
                        {
                            "sessionId": sid,
                            "toolCall": {
                                "toolCallId": str(n),
                                "kind": "read",
                                "title": "fixture " + str(n),
                            },
                            "options": [
                                {
                                    "kind": "allow_once",
                                    "optionId": "yes",
                                    "name": "Once",
                                },
                                {
                                    "kind": "reject_once",
                                    "optionId": "no",
                                    "name": "Reject",
                                },
                            ],
                        },
                    )
            elif txt.startswith("permission") or (txt.startswith("[TermKite] Codex · ") and txt.endswith("inspect fixture")):
                update("agent_thought_chunk", "visible test summary")
                opts = [
                    {"optionId": "once", "kind": "allow_once", "name": "Once"},
                    {"optionId": "decline", "kind": "reject_once", "name": "Reject"},
                    {"optionId": "always", "kind": "allow_always", "name": "Always"},
                ]
                request(
                    99,
                    "session/request_permission",
                    {
                        "sessionId": sid,
                        "toolCall": {
                            "toolCallId": "fixture-id",
                            "kind": "read",
                            "title": "synthetic read",
                        },
                        "options": opts,
                    },
                )
            else:
                update("agent_message_chunk", "fixture text")
                ans(i, {"stopReason": "end_turn"})
        elif method == "session/cancel":
            ans(turn, {"stopReason": "cancelled"})
        elif method == "session/close":
            ans(i, {})
            break
        elif not method and i in (51, 52):
            assert i in queued
            queued.pop(i)
            note([kind, "queue-response", i, m["result"]["outcome"]])
            if not queued:
                ans(turn, {"stopReason": "end_turn"})
        elif not method and i == 99:
            result = m.get("result", {})
            oc = result.get("outcome", {})
            note([kind, "response", oc])
            update(
                "agent_message_chunk",
                "choice:" + oc.get("optionId", oc.get("outcome", "?")),
            )
            ans(turn, {"stopReason": "end_turn"})
    elif kind == "codex":
        if method == "initialize":
            ans(i, {"userAgent": "termkite-ci"})
        elif method == "configRequirements/read":
            ans(i, {"requirements": None})
        elif method == "permissionProfile/list":
            ans(i, {"data": [{"id": key, "allowed": True} for key in (":workspace", ":read-only", ":danger-full-access")]})
        elif method == "experimentalFeature/list":
            ans(i, {"data": [{"name": "guardian_approval", "enabled": False}]})
        elif method == "model/list":
            ans(i, {"data": []})
        elif method == "collaborationMode/list":
            ans(i, {"data": [{"mode": "plan"}, {"mode": "default"}]})
        elif method == "thread/compact/start":
            ans(i, {})
            t = {"threadId":p["threadId"], "turnId":"compact-1"}
            notify("turn/started", {**t, "turn":{"id":"compact-1","status":"inProgress"}})
            notify("item/completed", {**t, "item":{"id":"compact", "type":"contextCompaction"}})
            notify("thread/tokenUsage/updated", {**t, "tokenUsage":{"modelContextWindow":100, "last":{"totalTokens":90}}})
            notify("turn/completed", {**t, "turn":{"id":"compact-1","status":"completed"}})
        elif method == "thread/start":
            tools = [tool["name"] for tool in p.get("dynamicTools", [])]
            ans(
                i,
                {
                    "thread": {"id": "thread-fixture" if p["cwd"]==os.getcwd() else "thread-other", "cwd": p["cwd"]},
                    "model": "test",
                    "modelProvider": "test",
                    "approvalPolicy":"on-request", "approvalsReviewer":"user", "sandbox":{"type":"workspaceWrite"},
                },
            )
        elif method == "turn/start":
            turn = "turn-fixture"
            tid = p["threadId"]
            note([kind, "prompt", "codex"])
            ans(i, {"turn": {"id": turn, "status": "inProgress", "items": []}})
            notify(
                "turn/started",
                {
                    "threadId": tid,
                    "turn": {"id": turn, "status": "inProgress", "items": []},
                },
            )
            notify(
                "item/agentMessage/delta",
                {
                    "threadId": tid,
                    "turnId": turn,
                    "itemId": "ci-item",
                    "delta": "native",
                },
            )
            t = {"threadId":tid, "turnId":turn}
            msg = p["input"][0]["text"]
            if msg == "stream":
                assert p["collaborationMode"]["mode"] == "plan"
                def done(**item):
                    notify("item/completed", {**t, "item":item})
                done(type="agentMessage", id="ci-item", text="progress", phase="commentary")
                notify("item/plan/delta", {**t, "delta":"partial"})
                done(type="plan", id="plan", text="final plan")
                done(type="agentMessage", id="final", text="final answer", phase="final_answer")
                done(type="commandExecution", id="cmd", status="declined")
                notify("turn/diff/updated", {**t, "diff":"-old\n+new"})
                notify("thread/tokenUsage/updated", {**t,"tokenUsage":{"modelContextWindow":100, "last":{"totalTokens":80}}})
                notify("turn/completed", {**t, "turn":{"id":turn,"status":"completed"}})
                continue
            if msg == "file approval":
                request(99, "item/fileChange/requestApproval", {**t,"itemId":"file","reason":None,"startedAtMs":7})
                continue
            if msg == "pause":
                continue
            if msg == "failed":
                notify("turn/completed", {**t, "turn":{"id":turn,"status":"failed","error":{"codexErrorInfo":"contextWindowExceeded","message":"DO_NOT_ECHO"}}})
                continue
            if p["input"][0]["text"] == "consult fixture":
                assert "termkite_consult" in tools
                granted = len(p["input"]) == 2
                note([kind, "grant", granted, granted and "fixture-role" in p["input"][1]["text"]])
                params = dict(threadId=tid, turnId=turn, callId="call-fixture",
                              tool="termkite_consult", arguments={"task": "inspect fixture"})
                request(70, "item/tool/call", dict(params, turnId="other"))
                request(71, "item/tool/call", params)
                request(72, "item/tool/call", dict(params, callId="second"))
                continue
            params = {
                "threadId": tid,
                "turnId": turn,
                "itemId": "ci-item",
                "command": "pwd",
                "environmentId": "fixture-env",
                "startedAtMs": 7,
                "availableDecisions": ["accept", "decline"],
            }
            if any(v.get("text") == "extra grant fixture" for v in p.get("input", [])):
                params["additionalPermissions"] = {"futureFixtureScope": True}
            request(99, "item/commandExecution/requestApproval", params)
        elif not method and i in (70, 71, 72):
            result = m["result"]
            note([kind, "tool", i, result["success"]])
            if i == 71:
                notify("item/agentMessage/delta", {
                    "threadId": tid, "turnId": turn, "itemId": "ci-item",
                    "delta": result["contentItems"][0]["text"],
                })
                notify("turn/completed", {"threadId": tid, "turn": {"id": turn, "status": "completed"}})
        elif not method and i == 99:
            notify("item/completed", {"threadId":tid,"turnId":turn,
                "item":{"id":"ci-item","type":"agentMessage","phase":"final_answer","text":"native"}})
            d = m.get("result", {}).get("decision")
            note([kind, "response", d])
            notify(
                "turn/completed",
                {
                    "threadId": tid,
                    "turn": {"id": turn, "status": "completed", "items": []},
                },
            )
        elif method == "turn/steer":
            put({"id":i,"error":{"code":-32601,"message":"unsupported"}})
        elif method == "turn/interrupt":
            ans(i, {})
            notify("turn/completed", {"threadId":tid, "turn":{"id":turn,"status":"interrupted"}})
        elif method == "thread/unsubscribe":
            ans(i, {"status": "unsubscribed"})

    elif kind == "claude" and m.get("type") == "user":
        note([kind, "prompt", "claude"])
        put(
            {
                "type": "control_request",
                "request_id": "fixture-claude",
                "request": {
                    "subtype": "can_use_tool",
                    "tool_name": "Read",
                    "input": {"file_path": "fixture.txt"},
                    "tool_use_id": "c-fixture",
                },
            }
        )
    elif kind == "claude" and m.get("type") == "control_response":
        result = m["response"]["response"]
        note([kind, "response", result.get("behavior")])
        put(
            {
                "type": "result",
                "subtype": "success",
                "is_error": False,
                "session_id": sid,
                "result": "ok",
                "duration_ms": 1,
            }
        )
