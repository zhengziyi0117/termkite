//! Deterministic native event transitions. "cat" is a byte echo, not a Codex install.
use super::*;
use std::{
    io::{BufRead, BufReader},
    process::{ChildStdout, Command},
    sync::Weak,
};

fn fixture(turn: Turn) -> (Codex, BufReader<ChildStdout>) {
    let (pipe, out) = Pipe::spawn(Command::new("cat"), Path::new("/")).unwrap();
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
            pipe,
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
    let mut cmd = Command::new("python3");
    cmd.args(["-u", "-c", include_str!("history_fixture.py"), scenario]);
    cmd.env_clear();
    let dir = std::env::current_dir().unwrap().canonicalize().unwrap();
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
    c.control("/reset", "").unwrap();
    assert_eq!(c.0.st.lock().unwrap().thread, "new-2");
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
