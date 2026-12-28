//! Deterministic native event transitions. "cat" is a byte echo, not a Codex install.
use super::*;
use std::{
    io::{BufRead, BufReader},
    process::{ChildStdout, Command},
    sync::Weak,
};

fn fixture(turn: Turn) -> (Codex, BufReader<ChildStdout>) {
    let (pipe, out) = {
        let _cwd = crate::retire::CWD_LOCK.lock().unwrap();
        Pipe::spawn(Command::new("cat"), Path::new("/")).unwrap()
    };
    let state = State {
        thread: "thread-a".into(),
        turn,
        ..State::default()
    };
    (
        Codex(Arc::new(Core {
            cwd: "/".into(),
            sink: Sink {
                target: "target-1".into(),
                hub: Weak::new(),
            },
            pipe: daemon::Link::Fixture(pipe),
            st: Mutex::new(state),
        })),
        BufReader::new(out),
    )
}
fn request(id: &str, thread: &str, turn: &str) -> Value {
    json!({"id":id,"method":"item/commandExecution/requestApproval","params":{"threadId":thread,"turnId":turn,"itemId":"item-a","command":"pwd"}})
}
fn read(r: &mut impl BufRead) -> Value {
    let mut s = String::new();
    r.read_line(&mut s).unwrap();
    serde_json::from_str(&s).unwrap()
}
fn key(c: &Codex) -> String {
    c.0.st
        .lock()
        .unwrap()
        .pending
        .keys()
        .next()
        .unwrap()
        .clone()
}
#[test]
fn approvals_are_bound_to_original_thread_turn_and_claimed_once() {
    let (cx, mut echo) = fixture(Turn::Active("turn-b".into()));
    for bad in [
        request("a", "thread-b", "turn-b"),
        request("b", "thread-a", "turn-a"),
        request("c", "thread-a", ""),
    ] {
        cx.0.receive(bad).unwrap();
        assert_eq!(read(&mut echo)["result"]["decision"], "decline");
    }
    cx.0.receive(request("ok", "thread-a", "turn-b")).unwrap();
    let k = key(&cx);
    assert!(cx.respond("wrong-target-key", true).is_err());
    cx.respond(&k, true).unwrap();
    let msg = read(&mut echo);
    assert_eq!(msg, json!({"id":"ok","result":{"decision":"accept"}}));
    assert!(cx.respond(&k, true).is_err());
}
#[test]
fn unknown_grants_never_become_plain_command_approvals_and_review_is_lossless() {
    let (cx, mut echo) = fixture(Turn::Active("t".into()));
    for (i, field) in [
        "additionalPermissions",
        "proposedExecpolicyAmendment",
        "proposedNetworkPolicyAmendments",
        "futureApprovalContext",
    ]
    .iter()
    .enumerate()
    {
        let mut m = request(&format!("deny{i}"), "thread-a", "t");
        m["params"][*field] = json!({"fixture":"new-scope"});
        cx.0.receive(m).unwrap();
        assert_eq!(read(&mut echo)["result"]["decision"], "decline");
        assert!(cx.0.st.lock().unwrap().pending.is_empty());
    }
    let mut m = request("n", "thread-a", "t");
    m["params"]["commandActions"] = json!([{"type":"unknown","command":"pwd"}]);
    m["params"]["environmentId"] = json!("fixture");
    m["params"]["startedAtMs"] = json!(123);
    assert!(
        wire::review("item/commandExecution/requestApproval", &m["params"])
            .1
            .is_some()
    );
    assert_eq!(
        serde_json::from_str::<Value>(&wire::details(&m["params"])).unwrap(),
        m["params"]
    );
}
#[test]
fn expired_and_resolved_native_requests_cannot_grant() {
    let (cx, mut echo) = fixture(Turn::Active("turn-a".into()));
    cx.0.receive(request("1", "thread-a", "turn-a")).unwrap();
    let k = key(&cx);
    cx.0.st.lock().unwrap().pending.get_mut(&k).unwrap().until = Instant::now();
    cx.tick();
    assert_eq!(read(&mut echo)["result"]["decision"], "decline");
    assert!(cx.respond(&k, true).is_err());
    cx.0.receive(request("2", "thread-a", "turn-a")).unwrap();
    let k = key(&cx);
    cx.0.receive(
        json!({"method":"serverRequest/resolved","params":{"threadId":"thread-a","requestId":"2"}}),
    )
    .unwrap();
    assert!(cx.respond(&k, true).is_err());
    cx.0.receive(
        json!({"id":"permissions","method":"item/permissions/requestApproval","params":{}}),
    )
    .unwrap();
    assert_eq!(
        read(&mut echo)["result"],
        json!({"permissions":{},"scope":"turn"})
    );
}
#[test]
fn early_and_foreign_notifications_cannot_revive_completed_turn() {
    let (cx, mut echo) = fixture(Turn::Starting {
        rpc: 42,
        since: Instant::now(),
        early: vec![],
        bytes: 0,
    });
    cx.0.receive(request("x", "thread-a", "stale-turn"))
        .unwrap();
    cx.0.receive(json!({"method":"turn/completed","params":{"threadId":"thread-a","turn":{"id":"turn-a","status":"completed"}}})).unwrap();
    assert!(matches!(
        &cx.0.st.lock().unwrap().turn,
        Turn::Starting { .. }
    ));
    cx.0.receive(json!({"id":42,"result":{"turn":{"id":"turn-a"}}}))
        .unwrap();
    assert_eq!(read(&mut echo)["result"]["decision"], "decline");
    assert!(matches!(&cx.0.st.lock().unwrap().turn, Turn::Idle));
    cx.0.receive(
        json!({"method":"turn/started","params":{"threadId":"thread-a","turn":{"id":"turn-a"}}}),
    )
    .unwrap();
    assert!(matches!(&cx.0.st.lock().unwrap().turn, Turn::Idle));
}

#[test]
fn interrupt_revokes_waiting_and_new_approvals_before_native_ack() {
    let (cx, mut echo) = fixture(Turn::Active("turn-a".into()));
    cx.0.receive(request("old", "thread-a", "turn-a")).unwrap();
    let k = key(&cx);
    std::thread::scope(|scope| {
        let interrupt = scope.spawn(|| cx.cancel());
        assert_eq!(
            read(&mut echo),
            json!({"id":"old","result":{"decision":"decline"}})
        );
        let req = read(&mut echo);
        assert_eq!(req["method"], "turn/interrupt");
        assert!(cx.respond(&k, true).is_err());
        cx.0.receive(request("racing", "thread-a", "turn-a"))
            .unwrap();
        assert_eq!(read(&mut echo)["result"]["decision"], "decline");
        cx.0.receive(json!({"id":req["id"],"result":{}})).unwrap();
        assert!(interrupt.join().unwrap().is_ok());
        assert!(matches!(cx.0.st.lock().unwrap().turn, Turn::Active(_)));
    });
}

static HISTORY_PEER_TEST: Mutex<()> = Mutex::new(());

fn history_peer(scenario: &str) -> Codex {
    let _cwd = crate::retire::CWD_LOCK.lock().unwrap();
    let mut cmd = Command::new("python3");
    cmd.args(["-u", "-c", include_str!("history_fixture.py"), scenario]);
    cmd.env_clear();
    let dir = Path::new(env!("CARGO_MANIFEST_DIR"))
        .canonicalize()
        .unwrap();
    connected(
        cmd,
        &dir,
        Sink {
            target: "history-test".into(),
            hub: Weak::new(),
        },
    )
    .unwrap()
}

#[test]
fn metadata_listing_never_creates_thread_or_exposes_foreign_row() {
    let c = history_peer("list");
    let v = history::list(&c.0).unwrap();
    assert_eq!(v["sessions"].as_array().unwrap().len(), 2);
    assert!(!v.to_string().contains("foreign"));
    let trace = c.0.call("test/methods", json!({})).unwrap();
    assert_eq!(
        trace["methods"],
        json!(["initialize", "initialized", "thread/list", "test/methods"])
    );
}

#[test]
fn explicit_resume_reads_matching_project_and_starts_additional_turns() {
    let _scope = HISTORY_PEER_TEST.lock().unwrap();
    let c = history_peer("explicit");
    configure(
        &c,
        Settings::new("", "default").unwrap(),
        Some("mine"),
        false,
    )
    .unwrap();
    let trace = c.0.call("test/methods", json!({})).unwrap();
    assert_eq!(
        trace["methods"],
        json!([
            "initialize",
            "initialized",
            "thread/list",
            "thread/resume",
            "thread/turns/list",
            "test/methods"
        ])
    );
    c.control("/model", "fixture-model --reasoning=high --speed=fast")
        .unwrap();
    c.control("/mode", "plan").unwrap();
    c.prompt("fixture prompt").unwrap();
    c.0.call("test/methods", json!({})).unwrap();
    assert!(matches!(&c.0.st.lock().unwrap().turn,Turn::Active(t) if t=="turn-sample"));
}

#[test]
fn no_foreign_or_ambiguous_or_active_resume_fallback() {
    let _scope = HISTORY_PEER_TEST.lock().unwrap();
    for (scenario, explicit, method) in [
        ("foreign", Some("foreign"), "thread/list"),
        ("ambiguous", None, "thread/list"),
        ("busy", Some("mine"), "thread/list"),
        ("changed", Some("mine"), "thread/resume"),
    ] {
        let c = history_peer(scenario);
        assert!(configure(
            &c,
            Settings::new("", "default").unwrap(),
            explicit,
            explicit.is_none()
        )
        .is_err());
        let v = c.0.call("test/methods", json!({})).unwrap();
        let methods = v["methods"].as_array().unwrap();
        assert!(methods.iter().any(|m| m == method));
        assert!(!methods.iter().any(|m| m == "thread/start"));
        if method == "thread/list" {
            assert!(!methods.iter().any(|m| m == "thread/resume"));
        }
    }
}

#[test]
fn reset_starts_a_new_native_thread_only_while_idle() {
    let c = history_peer("reset");
    configure(&c, Settings::new("", "default").unwrap(), None, false).unwrap();
    assert_eq!(c.0.st.lock().unwrap().thread, "new-1");
    setup::discover_access(&c.0, "new-1");
    assert_eq!(
        c.0.st.lock().unwrap().access.modes(),
        ["default", "approve-for-me", "full", "read-only"]
    );
    c.control("/mode", "full new-1").unwrap();
    c.control("/reset", "").unwrap();
    assert_eq!(c.0.st.lock().unwrap().thread, "new-2");
    assert_eq!(c.0.st.lock().unwrap().settings.mode, "default");
    assert!(c.control("/mode", "full new-1").is_err());
    setup::discover_access(&c.0, "new-2");
    setup::discover_access(&c.0, "new-1");
    assert_eq!(
        c.0.st.lock().unwrap().access.modes(),
        ["default", "full", "read-only"]
    );
    assert!(c.control("/mode", "approve-for-me").is_err());
    c.0.st.lock().unwrap().turn = Turn::Active("fixture".into());
    assert!(c.control("/new", "").is_err());
    let trace = c.0.call("test/methods", json!({})).unwrap();
    assert_eq!(
        trace["methods"]
            .as_array()
            .unwrap()
            .iter()
            .filter(|v| *v == "thread/start")
            .count(),
        2
    );
}

fn ask(id: &str, secret: bool) -> Value {
    json!({"id":id,"method":"item/tool/requestUserInput","params":{"threadId":"thread-a","turnId":"turn-a","itemId":"ui","questions":[{"id":"q","header":"Pick","question":"Select a fixture","isSecret":secret,"isOther":false,"options":[{"label":"one","description":"synthetic"}]}]}})
}
#[test]
fn input_questions_are_not_approvals_and_native_response_is_one_shot() {
    let (cx, mut out) = fixture(Turn::Active("turn-a".into()));
    cx.0.receive(ask("secret", true)).unwrap();
    assert_eq!(read(&mut out)["result"], json!({"answers":{}}));
    cx.0.receive(ask("one", false)).unwrap();
    let k = key(&cx);
    assert!(cx.respond(&k, true).is_err());
    assert!(cx
        .answer(&k, Some(&json!({"q":["not-an-option"]})))
        .is_err());
    cx.answer(&k, Some(&json!({"q":["one"]}))).unwrap();
    assert_eq!(
        read(&mut out),
        json!({"id":"one","result":{"answers":{"q":{"answers":["one"]}}}})
    );
    assert!(cx.answer(&k, None).is_err());
    cx.0.receive(ask("expired", false)).unwrap();
    let k = key(&cx);
    cx.0.st.lock().unwrap().pending.get_mut(&k).unwrap().until = Instant::now();
    cx.tick();
    assert_eq!(
        read(&mut out),
        json!({"id":"expired","result":{"answers":{}}})
    );
    assert!(cx.answer(&k, Some(&json!({"q":["one"]}))).is_err());
}

fn workspace(cx: &Codex, requirements: Value) {
    let mut s = cx.0.st.lock().unwrap();
    s.settings = Settings::new("", "default").unwrap();
    s.access = access::Access::startup(
        &json!({
            "approvalPolicy":"on-request","approvalsReviewer":"user",
            "sandbox":{"type":"workspaceWrite","writableRoots":["/work"],"networkAccess":false}
        }),
        &mut s.settings,
    )
    .unwrap();
    s.access.requirements = Some(requirements);
    s.access.profiles = Some(vec![
        ":workspace".into(),
        ":read-only".into(),
        ":danger-full-access".into(),
    ]);
}

#[test]
fn full_is_confirmed_per_thread_and_both_policies_are_restored() {
    let (cx, mut out) = fixture(Turn::Idle);
    workspace(&cx, Value::Null);
    cx.0.st.lock().unwrap().access.auto_review = true;
    for bad in ["full", "full thread-b", "yolo", "never", "auto"] {
        assert!(cx.control("/mode", bad).is_err());
    }
    assert!(Settings::new("", "full").is_err());
    assert!(Settings::new("", "auto").is_err());
    for (mode, approval, kind) in [
        ("full thread-a", "never", "dangerFullAccess"),
        ("approve-for-me", "on-request", "workspaceWrite"),
        ("default", "on-request", "workspaceWrite"),
        ("read-only", "on-request", "readOnly"),
        ("default", "on-request", "workspaceWrite"),
    ] {
        cx.control("/mode", mode).unwrap();
        let v = settings::view(&cx.0.st.lock().unwrap());
        assert_ne!(
            v["permission_mode"],
            v["session_options"][0]["current_value"]
        );
        cx.prompt("test").unwrap();
        let req = read(&mut out);
        assert_eq!(req["params"]["approvalPolicy"], approval);
        assert_eq!(
            req["params"]["approvalsReviewer"],
            if mode == "approve-for-me" {
                "auto_review"
            } else {
                "user"
            }
        );
        let sandbox = &req["params"]["sandboxPolicy"];
        assert_eq!(sandbox["type"], kind);
        if kind == "workspaceWrite" {
            assert_eq!(sandbox["writableRoots"], json!(["/work"]));
        }
        assert!(cx.control("/mode", "full thread-a").is_err());
        cx.0.receive(json!({"id":req["id"],"result":{"turn":{"id":"t"}}}))
            .unwrap();
        let v = settings::view(&cx.0.st.lock().unwrap());
        assert_eq!(
            v["permission_mode"],
            v["session_options"][0]["current_value"]
        );
        cx.0.receive(json!({"method":"turn/completed","params":{"threadId":"thread-a","turn":{"id":"t","status":"completed"}}})).unwrap();
    }
}

#[test]
fn native_review_requires_the_feature_and_a_permitted_reviewer() {
    let (cx, _) = fixture(Turn::Idle);
    workspace(&cx, Value::Null);
    assert!(cx.control("/mode", "approve-for-me").is_err());
    for req in [
        json!({"allowedApprovalsReviewers":["user"]}),
        json!({"featureRequirements":{"guardian_approval":false}}),
        json!({"allowedPermissionProfiles":{":workspace":false}}),
    ] {
        workspace(&cx, req);
        cx.0.st.lock().unwrap().access.auto_review = true;
        assert!(cx.control("/mode", "approve-for-me").is_err());
    }
    workspace(&cx, Value::Null);
    let mut s = cx.0.st.lock().unwrap();
    s.access.profiles = Some(vec![":workspace".into()]);
    s.access.auto_review = true;
    assert_eq!(s.access.modes(), ["default", "approve-for-me"]);
    let mut event = json!({"sandboxPolicy":{"type":"workspaceWrite"},"approvalPolicy":"on-request","approvalsReviewer":"auto_review"});
    assert!(s.settings_updated(&event).is_err());
    s.select_access("approve-for-me").unwrap();
    s.settings_updated(&event).unwrap();
    assert_eq!(s.access.applied, "approve-for-me");
    event["approvalsReviewer"] = json!("user");
    s.settings_updated(&event).unwrap();
    assert_eq!(s.access.applied, "default");
    event["approvalPolicy"] = json!("never");
    assert!(s.settings_updated(&event).is_err());
}

#[test]
fn managed_or_unknown_access_cannot_enable_full() {
    let (cx, _) = fixture(Turn::Idle);
    for req in [
        json!({"allowedApprovalPolicies":["on-request"]}),
        json!({"allowedSandboxModes":["workspace-write"]}),
        json!({"allowedPermissionProfiles":{":workspace":true,":danger-full-access":false}}),
    ] {
        workspace(&cx, req);
        assert!(cx.control("/mode", "full thread-a").is_err());
        assert!(!cx.0.st.lock().unwrap().access.modes().contains(&"full"));
    }
    workspace(&cx, Value::Null);
    cx.0.st.lock().unwrap().access.profiles = None;
    assert!(cx.control("/mode", "full thread-a").is_err());
    workspace(&cx, Value::Null);
    cx.0.st.lock().unwrap().access.requirements = None;
    assert!(cx.control("/mode", "full thread-a").is_err());
    let mut settings = Settings::new("", "default").unwrap();
    for sandbox in ["dangerFullAccess", "externalSandbox"] {
        assert!(access::Access::startup(&json!({"approvalPolicy":"on-request","approvalsReviewer":"user","sandbox":{"type":sandbox}}), &mut settings).is_err());
    }
}

#[test]
fn rejected_escalation_and_actual_settings_update_the_visible_mode() {
    let (cx, mut out) = fixture(Turn::Idle);
    workspace(&cx, Value::Null);
    cx.control("/mode", "full thread-a").unwrap();
    cx.prompt("test").unwrap();
    let req = read(&mut out);
    cx.0.receive(json!({"id":req["id"],"error":{"code":-32602}}))
        .unwrap();
    assert_eq!(cx.0.st.lock().unwrap().settings.mode, "default");
    let notify = |id: &str| json!({"method":"thread/settings/updated","params":{"threadId":id,"threadSettings":{"approvalsReviewer":"user","approvalPolicy":"on-request","sandboxPolicy":{"type":"readOnly"}}}});
    cx.0.receive(notify("other")).unwrap();
    assert_eq!(cx.0.st.lock().unwrap().access.applied, "default");
    cx.0.receive(notify("thread-a")).unwrap();
    assert_eq!(cx.0.st.lock().unwrap().access.applied, "read-only");
}

#[test]
fn permission_profile_never_outlives_the_native_request_or_turn() {
    let (cx, mut out) = fixture(Turn::Active("t".into()));
    let profile = json!({"network":{"enabled":true},"fileSystem":{"entries":[{"path":{"type":"path","path":"/work/a"},"access":"write"}],"read":["/work/b"]}});
    let request = |id: &str| json!({"method":"item/permissions/requestApproval","id":id,"params":{"threadId":"thread-a","turnId":"t","itemId":"i","cwd":"/work","permissions":profile}});
    for id in ["yes", "no", "expired"] {
        cx.0.receive(request(id)).unwrap();
        let k = key(&cx);
        assert!(cx.answer(&k, None).is_err());
        if id == "expired" {
            cx.0.st.lock().unwrap().pending.get_mut(&k).unwrap().until = Instant::now();
            cx.tick();
        } else {
            cx.respond(&k, id == "yes").unwrap();
        }
        assert!(cx.respond(&k, true).is_err());
        let response = read(&mut out);
        assert_eq!(response["result"]["scope"], "turn");
        assert_eq!(
            response["result"]["permissions"],
            if id == "yes" {
                profile.clone()
            } else {
                json!({})
            }
        );
    }
    for (k, v) in [
        ("threadId", json!("other")),
        ("turnId", json!("old")),
        (
            "permissions",
            json!({"network":{"enabled":true},"unknown":true}),
        ),
        ("permissions", json!({"fileSystem":{"write":["relative"]}})),
        (
            "permissions",
            json!({"fileSystem":{"entries":[{"access":"write","path":{"type":"special","value":{"kind":"root"}}}]}}),
        ),
    ] {
        let mut m = request("other");
        m["params"][k] = v;
        cx.0.receive(m).unwrap();
        assert_eq!(
            read(&mut out)["result"],
            json!({"permissions":{},"scope":"turn"})
        );
        assert!(cx.0.st.lock().unwrap().pending.is_empty());
    }
}

#[test]
fn current_subagent_events_share_child_identity() {
    let (_,spawn)=wire::tool("item/completed",&json!({"type":"collabAgentToolCall","id":"s","tool":"spawnAgent","receiverThreadIds":["child"]})).unwrap();
    let (_,done)=wire::tool("item/completed",&json!({"type":"subAgentActivity","id":"d","kind":"completed","agentThreadId":"child","agentPath":"worker"})).unwrap();
    let (spawn, done) = (spawn.unwrap(), done.unwrap());
    assert_eq!(spawn.call_id, done.call_id);
    assert_eq!(spawn.status, "running");
    assert_eq!(done.status, "done");
}

#[test]
fn image_input_uses_the_native_local_image_variant() {
    let (cx, mut out) = fixture(Turn::Idle);
    // A synthetic local file is enough to inspect the wire payload. No model runs.
    let path = std::fs::canonicalize(Path::new(env!("CARGO_MANIFEST_DIR")).join("Cargo.toml"))
        .unwrap()
        .to_string_lossy()
        .into_owned();
    cx.prompt_with_images("synthetic", std::slice::from_ref(&path))
        .unwrap();
    let req = read(&mut out);
    assert_eq!(
        req["params"]["input"][1],
        json!({"type":"localImage","path":path})
    );
}

#[test]
fn unconfirmed_steer_is_not_authorization_to_send_again() {
    let (cx, mut out) = fixture(Turn::Active("t".into()));
    let err = cx.steer("synthetic").unwrap_err();
    assert!(err.starts_with("SEND_AMBIGUOUS:"));
    let req = read(&mut out);
    assert_eq!(req["method"], "turn/steer");
    cx.0.receive(json!({"id":req["id"],"result":{"turnId":"t"}}))
        .unwrap();
    let s = cx.0.st.lock().unwrap();
    assert!(s.calls.is_empty());
    assert!(matches!(&s.turn,Turn::Active(t) if t=="t"));
}
#[test]
fn elicitation_is_typed_scoped_and_single_use() {
    let (cx, mut out) = fixture(Turn::Active("t".into()));
    let mut msg = json!({"id":"e","method":"mcpServer/elicitation/request","params":{
        "threadId":"thread-a","turnId":"other","mode":"form","serverName":"fixture","message":"Choose",
        "requestedSchema":{"type":"object","properties":{"count":{"type":"integer","minimum":2},"flag":{"type":"boolean"}},"required":["count","flag"]}}});
    cx.0.receive(msg.clone()).unwrap();
    assert_eq!(read(&mut out)["result"]["action"], "decline");
    msg["params"]["turnId"] = json!("t");
    cx.0.receive(msg).unwrap();
    let k = key(&cx);
    assert!(cx.respond(&k, true).is_err());
    assert!(cx
        .answer(&k, Some(&json!({"count":["1"],"flag":["true"]})))
        .is_err());
    cx.answer(&k, Some(&json!({"count":["2"],"flag":["false"]})))
        .unwrap();
    let reply = read(&mut out);
    assert_eq!(reply["result"]["content"], json!({"count":2,"flag":false}));
    assert_eq!(reply["result"]["action"], "accept");
    assert!(cx.answer(&k, None).is_err());
    let mut url = json!({"id":42,"method":"mcpServer/elicitation/request","params":{"threadId":"thread-a","turnId":"t","mode":"url","serverName":"fixture","url":"file:///fixture","message":"Confirm"}});
    cx.0.receive(url.clone()).unwrap();
    assert_eq!(read(&mut out)["result"]["action"], "decline");
    url["id"] = json!(43);
    url["params"]["url"] = json!("https://example.invalid/confirm");
    cx.0.receive(url).unwrap();
    cx.answer(&key(&cx), None).unwrap();
    assert_eq!(read(&mut out)["result"]["action"], "decline");
}

#[test]
fn steer_sends_turn_steer_and_falls_back_gracefully() {
    // 1. Idle turn -> NotActive without emitting RPC.
    let (cx_idle, _) = fixture(Turn::Idle);
    assert_eq!(cx_idle.steer("follow up").unwrap(), SteerResult::NotActive);

    // 2. Starting turn -> Unsupported without emitting RPC.
    let (cx_start, _) = fixture(Turn::Starting {
        rpc: 1,
        since: Instant::now(),
        early: vec![],
        bytes: 0,
    });
    assert_eq!(
        cx_start.steer("follow up").unwrap(),
        SteerResult::Unsupported
    );

    // 3. Pending approval -> Unsupported without emitting RPC.
    let (cx_pending, _) = fixture(Turn::Active("turn-p".into()));
    cx_pending.0.st.lock().unwrap().pending.insert(
        "k".into(),
        Approval {
            question: None,
            profile: None,
            rpc: json!(9),
            turn: "turn-p".into(),
            until: Instant::now() + TTL,
        },
    );
    assert_eq!(
        cx_pending.steer("follow up").unwrap(),
        SteerResult::Unsupported
    );

    // 4. Active turn with successful RPC -> Steered and exact JSON-RPC payload.
    let (cx_ok, mut out_ok) = fixture(Turn::Active("turn-1".into()));
    let (tx, rx) = mpsc::sync_channel(1);
    let worker = thread::spawn(move || {
        let req = read(&mut out_ok);
        tx.send(req).unwrap();
    });
    let cx_reply = Arc::clone(&cx_ok.0);
    let responder = thread::spawn(move || {
        let req = rx.recv().unwrap();
        assert_eq!(req["method"], "turn/steer");
        assert_eq!(req["params"]["threadId"], "thread-a");
        assert_eq!(req["params"]["expectedTurnId"], "turn-1");
        assert_eq!(
            req["params"]["input"],
            json!([{"type":"text","text":"redirect"}])
        );
        let id = req["id"].as_u64().unwrap();
        cx_reply
            .receive(json!({"id": id, "result": {"turnId": "turn-1"}}))
            .unwrap();
    });
    assert_eq!(cx_ok.steer("redirect").unwrap(), SteerResult::Steered);
    worker.join().unwrap();
    responder.join().unwrap();

    // 5. Active turn with RPC error -> Unsupported (falls back to daemon FIFO queue).
    let (cx_err, mut out_err) = fixture(Turn::Active("turn-2".into()));
    let (tx2, rx2) = mpsc::sync_channel(1);
    let worker2 = thread::spawn(move || {
        let req = read(&mut out_err);
        tx2.send(req).unwrap();
    });
    let cx_reply2 = Arc::clone(&cx_err.0);
    let responder2 = thread::spawn(move || {
        let req = rx2.recv().unwrap();
        let id = req["id"].as_u64().unwrap();
        cx_reply2
            .receive(json!({"id": id, "error": {"code": -32601, "message": "not supported"}}))
            .unwrap();
    });
    assert_eq!(cx_err.steer("redirect").unwrap(), SteerResult::Unsupported);
    worker2.join().unwrap();
    responder2.join().unwrap();
}
