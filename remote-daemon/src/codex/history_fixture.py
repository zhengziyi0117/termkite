"""Deterministic native peer used only by the Rust tests. Never reads accounts or model APIs."""
import json
import os
import sys

scenario = sys.argv[1]
cwd = os.getcwd()
active = None
methods = []
def row(i, path, updated, busy=False):
    return {"id":i,"cwd":path,"name":i, "updatedAt":updated,
            "status":{"type": "active" if busy else "idle"}, "turns":[]}
def send(i, v):
    print(json.dumps({"id":i,"result":v}),flush=True)
for line in sys.stdin:
    msg=json.loads(line)
    m, p, i = msg.get("method"), msg.get("params",{}), msg.get("id")
    methods.append(m)
    if m=="initialize": send(i,{"userAgent":"history-fixture"})
    elif m=="initialized": pass
    elif m=="thread/list":
        assert p["cwd"]==cwd and p["archived"] is False
        if scenario=="explicit":
            assert p.get("includedThreadIds")==["mine"]
        data=[row("foreign","/unrelated-project",999),row("mine",cwd,12),row("old",cwd,5)]
        if scenario=="ambiguous":data.append(row("twin",cwd,12))
        if scenario=="busy":data=[row("mine",cwd,12,True)]
        send(i,{"data":data, "nextCursor":None})
    elif m=="configRequirements/read":
        assert p is None
        send(i,{"requirements":None})
    elif m=="permissionProfile/list":
        assert p["cwd"]==cwd
        send(i,{"data":[{"id":v,"allowed":True} for v in [":workspace",":read-only",":danger-full-access"]]})
    elif m=="experimentalFeature/list":
        assert p["threadId"] in ("new-1","new-2","mine")
        if "cursor" not in p: send(i,{"data":[],"nextCursor":"more"})
        else:
            assert p["cursor"]=="more"
            send(i,{"data":[{"name":"guardian_approval","enabled":p["threadId"]!="new-2"}]})
    elif m=="collaborationMode/list": send(i,{"data":[{"mode":"plan"},{"mode":"default"}]})
    elif m=="model/list":
        send(i,{"data":[{"id":"fixture-model","displayName":"Fixture","supportedReasoningEfforts":[{"reasoningEffort":"high"}],"serviceTiers":[{"id":"priority","name":"Fast"}]}]})
    elif m=="thread/start":
        assert scenario=="reset" and p["cwd"]==cwd
        assert p["approvalPolicy"]=="on-request" and p["sandbox"]=="workspace-write"
        suffix=str(sum(x=="thread/start" for x in methods));send(i,{"cwd":cwd,"thread":row("new-"+suffix,cwd,12),"sandbox":{"type":"workspaceWrite"},"approvalPolicy":"on-request","approvalsReviewer":"user"})
    elif m=="thread/resume":
        assert p["threadId"]=="mine" and "cwd" not in p and "history" not in p and "path" not in p
        assert p["approvalPolicy"]=="on-request" and p["approvalsReviewer"]=="user"
        if scenario=="changed": send(i,{"cwd":cwd,"thread":row("mine","/changed-project",15)})
        else:send(i,{"cwd":cwd,"thread":row("mine",cwd,12),"model":"fixture-model","sandbox":{"type":"workspaceWrite"},"approvalPolicy":"on-request","approvalsReviewer":"user"})
    elif m=="thread/turns/list":
        assert p["threadId"]=="mine" and p["itemsView"]=="full"
        send(i,{"data":[{"items":[{"type":"agentMessage","text":"answer"}],"status":"completed"},{"items":[{"type":"userMessage","content":[{"type":"text","text":"question"}]}],"status":"completed"}]})
    elif m=="turn/start":
        assert p["threadId"]=="mine" and p.get("model")=="fixture-model" and p.get("serviceTier")=="priority"
        assert p.get("effort")=="high" and p["sandboxPolicy"]["type"]=="readOnly"
        send(i,{"turn":{"id":"turn-sample"}})
        if scenario=="cli":
            print(json.dumps({"id":"fixture-question","method":"item/tool/requestUserInput","params":{"threadId":"mine","turnId":"turn-sample","itemId":"fixture-item","questions":[{"id":"q","question":"Pick one","isOther":False,"isSecret":False,"options":[{"label":"one"}]}]}}), flush=True)
    elif m is None and i=="fixture-question":
        assert msg["result"]=={"answers":{"q":{"answers":["one"]}}}
        for method,fields in [("item/agentMessage/delta",{"delta":"native reply"}),("turn/plan/updated",{"plan":[{"step":"fixture step","status":"completed"}]}),("thread/tokenUsage/updated",{"tokenUsage":{"modelContextWindow":100,"last":{"inputTokens":25,"outputTokens":4},"total":{"inputTokens":25,"cachedInputTokens":5}}}),("turn/completed",{"turn":{"id":"turn-sample","status":"completed"}}),("thread/name/updated",{"threadName":"Summarized Codex thread"})]:
            print(json.dumps({"method":method,"params":{"threadId":"mine","turnId":"turn-sample",**fields}}),flush=True)
    elif m=="test/methods":send(i,{"methods":methods})
    else:print(json.dumps({"id":i,"error":{"code":-32601,"message":"unsupported"}}),flush=True)
