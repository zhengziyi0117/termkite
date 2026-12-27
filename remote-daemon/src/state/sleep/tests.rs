use super::*;
use serde_json::{json, Value};
use std::{
    sync::{atomic::AtomicUsize, Mutex},
    thread,
};

const AGENT: &str = "acp:termkite-sleep-fixture";
const DIR: &str = "/fixture/../fixture";

#[derive(Default, Clone)]
struct Mock {
    closed: Arc<AtomicUsize>,
    prompts: Arc<Mutex<Vec<String>>>,
}
impl Backend for Mock {
    fn supports_reload(&self) -> bool {
        true
    }
    fn prompt(&self, text: &str) -> Result<(), String> {
        self.prompts.lock().unwrap().push(text.into());
        Ok(())
    }
    fn cancel(&self) -> Result<(), String> {
        unreachable!()
    }
    fn respond(&self, _: &str, _: bool) -> Result<(), String> {
        unreachable!()
    }
    fn close(&self) {
        self.closed.fetch_add(1, Ordering::SeqCst);
    }
}

fn insert(h: &Hub, id: &str) -> (Mock, Instant) {
    let backend = Mock::default();
    let mut s = Session::new(id.into(), AGENT, DIR.into(), "Fixture title".into());
    s.backend = Some(Arc::new(backend.clone()));
    s.apply(Event::Context(json!({
        "session_id":format!("native-{id}"),"model":"m","permission_mode":"review","summary":"fixture recap"
    })));
    s.begin("fixture input", "sent");
    s.mark_delivered("sent", true);
    s.apply(Event::Text("fixture output".into()));
    s.apply(Event::Finished);
    let end = s.last_interaction;
    h.inner.lock().unwrap().sessions.insert(id.into(), s);
    (backend, end)
}

fn snapshot(h: &Arc<Hub>, id: &str) -> Value {
    h.handle("daemon/get_snapshot", &json!({"target_id":id}))
        .unwrap()
}

#[test]
fn one_hour_from_completion_preserves_reads_history_and_dedup() {
    let h = Hub::new().unwrap();
    let (b, end) = insert(&h, "a");
    let _sub = h.subscribe_guard();
    h.sleep_idle_sessions(end + Duration::from_secs(59 * 60));
    assert_eq!(b.closed.load(Ordering::SeqCst), 0);
    h.receive_for_gen("a", 0, Event::Context(json!({"context_tokens":1})));
    let mut original = snapshot(&h, "a");
    assert_eq!(original["sleeping"], false);
    h.handle("daemon/list_sessions", &json!({})).unwrap();
    h.handle("daemon/health", &json!({})).unwrap();
    h.sleep_idle_sessions(end + IDLE);
    h.sleep_idle_sessions(end + IDLE * 2);
    assert_eq!(b.closed.load(Ordering::SeqCst), 1);
    h.receive_for_gen("a", 0, Event::Closed);
    h.receive_for_gen("a", 0, Event::Reset);
    original["sleeping"] = json!(true);
    assert_eq!(snapshot(&h, "a"), original);
    let item = &h.attached(None, 0, None).0["items"][0];
    assert_eq!(item["session_id"], "native-a");
    assert_eq!(item["sleeping"], true);
    let duplicate = json!({"target_id":"a","text":"fixture input","client_msg_id":"sent"});
    assert_eq!(
        h.handle("daemon/send_prompt", &duplicate).unwrap()["deduplicated"],
        true
    );
    assert_eq!(snapshot(&h, "a"), original);
}

#[test]
fn refuses_busy_unconfirmed_and_unrecoverable_sessions() {
    let h = Hub::new().unwrap();
    let (backend, end) = insert(&h, "a");
    let then = end + IDLE * 2;
    h.receive_for_gen(
        "a",
        0,
        Event::Approval(json!({"request_id":"q","expires_at_ms":u64::MAX})),
    );
    h.sleep_idle_sessions(then);
    assert_eq!(backend.closed.load(Ordering::SeqCst), 0);
    h.receive_for_gen("a", 0, Event::Resolved("q".into()));
    let mut inner = h.inner.lock().unwrap();
    let s = inner.sessions.get_mut("a").unwrap();
    assert!(eligible(s, then));
    s.status = "working";
    assert!(!eligible(s, then));
    s.status = "done";
    s.controlling = true;
    assert!(!eligible(s, then));
    s.controlling = false;
    s.apply(Event::Question(json!({"request_id":"q2"})));
    assert!(!eligible(s, then));
    s.apply(Event::Resolved("q2".into()));
    let q = s.enqueue_prompt("queued").unwrap();
    assert!(!eligible(s, then));
    s.remove_queued_prompt(&q.id);
    s.remember("in-flight");
    assert!(!eligible(s, then));
    s.mark_delivered("in-flight", false);
    assert!(!eligible(s, then));
    s.mark_delivered("in-flight", true);
    assert!(eligible(s, then));
    s.harness = "codex".into();
    assert!(!eligible(s, then));
    s.harness = AGENT.into();
    s.apply(Event::Context(json!({"session_id":""})));
    assert!(!eligible(s, then));
    s.apply(Event::Context(json!({"session_id":"native-a"})));
    s.apply(Event::ActivityTool(crate::activities::ActivityToolEvent {
        call_id: "worker".into(),
        name: "invoke_subagent".into(),
        title: "Review".into(),
        raw_input: Some(json!({"Role":"Reviewer","TypeName":"research"})),
        output_text: String::new(),
        status: "running".into(),
    }));
    assert_eq!(s.running_activities(), 1);
    assert!(!eligible(s, then));
}

// Hold a mock resume open until every sender has joined that exact attempt.
// No process or CLI is started. The non-canonical fixture directory also
// prevents a mistaken production launch if a future change breaks the join.
fn wait_for_senders(h: &Hub, id: &str, count: usize) {
    let deadline = Instant::now() + Duration::from_secs(3);
    while Arc::strong_count(&h.inner.lock().unwrap().waking[id].result) < count + 1 {
        assert!(Instant::now() < deadline, "senders failed to join one wake");
        thread::yield_now();
    }
}

#[test]
fn two_senders_share_failure_and_retry_once_without_losing_the_original() {
    let h = Hub::new().unwrap();
    let (_, end) = insert(&h, "a");
    h.sleep_idle_sessions(end + IDLE);
    let before = snapshot(&h, "a");
    let backend = Mock::default();
    for fail in [true, false] {
        let mut replies = vec![];
        let result = h.wake_with("a", |r| {
            assert_eq!(
                (&*r.native_id, &*r.harness, &*r.cwd),
                ("native-a", AGENT, DIR)
            );
            assert_eq!((&*r.model, &*r.mode), ("m", "review"));
            for _ in 0..2 {
                let h = h.clone();
                replies.push(thread::spawn(move || {
                    h.handle(
                        "daemon/send_prompt",
                        &json!({
                            "target_id":"a","text":"next","client_msg_id":"same"
                        }),
                    )
                }));
            }
            wait_for_senders(&h, "a", 2);
            h.receive_for_gen("a", r.generation - 1, Event::Closed);
            h.receive_for_gen(
                "a",
                r.generation,
                Event::Context(json!({"model":"changed"})),
            );
            assert_eq!(snapshot(&h, "a"), before);
            if fail {
                h.receive_for_gen("a", r.generation, Event::Closed);
                return Err("fixture resume failed".into());
            }
            Ok((Box::new(backend.clone()), r.native_id.clone()))
        });
        assert_eq!(result.is_err(), fail);
        for reply in replies {
            let reply = reply.join().unwrap();
            if fail {
                assert_eq!(reply.unwrap_err(), "fixture resume failed");
            } else {
                // A duplicate may see either the pending write or its committed receipt.
                assert!(
                    reply.as_ref().is_ok_and(|v| v["accepted"] == true)
                        || reply.unwrap_err().contains("previous submission pending")
                );
            }
        }
        if fail {
            assert_eq!(snapshot(&h, "a"), before);
            assert!(h.inner.lock().unwrap().sessions["a"]
                .seen
                .iter()
                .all(|(id, _)| id != "same"));
        }
    }
    assert_eq!(*backend.prompts.lock().unwrap(), ["next"]);
    let after = snapshot(&h, "a");
    assert_eq!(after["sleeping"], false);
    assert_eq!(after["context"]["session_id"], "native-a");
    assert_eq!(after["context"]["summary"], "fixture recap");
    assert_eq!(after["messages"][1], before["messages"][1]);
}

#[test]
fn wrong_identity_policy_closed_child_or_manual_close_cannot_replace_session() {
    let h = Hub::new().unwrap();
    let (_, end) = insert(&h, "a");
    h.sleep_idle_sessions(end + IDLE);
    let before = snapshot(&h, "a");
    for scenario in ["wrong-id", "wrong-mode", "closed", "removed"] {
        let backend = Mock::default();
        let result = h.wake_with("a", |r| {
            match scenario {
                "wrong-id" => return Ok((Box::new(backend.clone()), "other".into())),
                "wrong-mode" => h.receive_for_gen(
                    "a",
                    r.generation,
                    Event::Context(json!({"permission_mode":"other"})),
                ),
                "closed" => h.receive_for_gen("a", r.generation, Event::Closed),
                _ => {
                    h.handle("daemon/close_session", &json!({"target_id":"a"}))
                        .unwrap();
                }
            }
            Ok((Box::new(backend.clone()), r.native_id.clone()))
        });
        assert!(result.is_err());
        assert_eq!(backend.closed.load(Ordering::SeqCst), 1);
        if scenario == "removed" {
            assert!(h.inner.lock().unwrap().sessions.is_empty());
        } else {
            assert_eq!(snapshot(&h, "a"), before);
        }
    }
}

#[test]
fn handoff_wakes_only_target_and_rechecks_source_after_resume() {
    for remove_source in [false, true] {
        let h = Hub::new().unwrap();
        insert(&h, "a");
        let (_, end) = insert(&h, "b");
        h.sleep_idle_sessions(end + IDLE);
        let backend = Mock::default();
        let mut sender = None;
        h.wake_with("b",|r|{
            let hub=h.clone();
            sender=Some(thread::spawn(move|| hub.handle("daemon/send_handoff", &json!({
                "source_id":"a","source_agent":AGENT,"source_cwd":DIR,"source_session_id":"native-a",
                "target_id":"b","target_agent":AGENT,"target_cwd":DIR,"target_session_id":"native-b",
                "message_id":"a:2","quote":"fixture output","client_msg_id":"handoff",
                "text":"[TermKite] Fixture\nreview\n\n> fixture output"
            }))));
            wait_for_senders(&h,"b",1);
            assert_eq!(snapshot(&h,"a")["sleeping"],true);
            if remove_source {
                h.handle("daemon/close_session",&json!({"target_id":"a"})).unwrap();
            }
            Ok((Box::new(backend.clone()),r.native_id.clone()))
        }).unwrap();
        assert_eq!(sender.unwrap().join().unwrap().is_err(), remove_source);
        assert_eq!(
            backend.prompts.lock().unwrap().len(),
            usize::from(!remove_source)
        );
    }
}

#[test]
fn optional_acp_recap_takes_priority_without_using_chat_or_waking_the_session() {
    let mut s = Session::new("a".into(), AGENT, DIR.into(), "title".into());
    s.apply(Event::HistoryMessage(
        json!({"role":"assistant","text":"not a recap"}),
    ));
    assert_eq!(s.snapshot()["session_summary"], "");
    assert_eq!(s.item()["summary"], "");
    assert!(crate::provider::session_summary_update(&json!({"recap":12,"summary":[]})).is_none());
    s.apply(
        crate::provider::session_summary_update(&json!({
            "recap":"  ", "summary":"fallback"
        }))
        .unwrap(),
    );
    assert_eq!(s.snapshot()["session_summary"], "fallback");
    let recap = "纸".repeat(800);
    s.apply(crate::provider::session_summary_update(&json!({"recap":recap})).unwrap());
    s.sleeping = true;
    let snapshot = s.snapshot();
    assert_eq!(snapshot["session_summary"], "纸".repeat(682));
    assert_eq!(snapshot["context"]["recap"], snapshot["session_summary"]);
    assert_eq!(s.item()["summary"], snapshot["session_summary"]);
    assert_eq!(s.item()["sleeping"], true);
    s.apply(Event::Reset);
    assert_eq!(s.snapshot()["session_summary"], "");
}
