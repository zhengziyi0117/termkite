use super::*;
use std::time::{Duration, Instant};

fn pair() -> (Arc<Hub>, Value) {
    let hub = Hub::new().unwrap();
    for (id, agent) in [("a", "codex"), ("b", "agy")] {
        let mut s = Session::new(id.into(), agent, format!("/{id}"), agent.into());
        s.backend = Some(Arc::new(Dummy));
        s.apply(Event::Context(json!({"session_id":id,"can_consult":true})));
        s.begin("private fixture", "");
        s.apply(Event::Text("old fixture".into()));
        s.apply(Event::Finished);
        hub.inner.lock().unwrap().sessions.insert(id.into(), s);
    }
    let p = json!({"target_id":"a","target_session_id":"a","target_agent":"codex","target_cwd":"/a",
        "peer_id":"b","peer_agent":"agy","peer_cwd":"/b","peer_session_id":"b",
        "client_msg_id":"client","role":"","text":"task"});
    (hub, p)
}

fn dispatch() -> (Arc<Hub>, String) {
    let (hub, p) = pair();
    assert!(hub.authorized_peer("a", "a").is_none());
    hub.handle("daemon/send_consult", &p).unwrap();
    let metadata = hub.authorized_peer("a", "a").unwrap();
    assert_eq!(metadata["name"], "agy");
    assert!(!metadata.to_string().contains("private"));
    assert!(hub.ask_peer("a", "wrong", "task").is_none());
    let grant = hub.ask_peer("a", "a", "task").unwrap();
    assert!(hub.ask_peer("a", "a", "again").is_none());
    let (lock, timeout) = hub
        .changed
        .wait_timeout_while(hub.inner.lock().unwrap(), Duration::from_secs(2), |i| {
            !i.sessions["b"]
                .seen
                .iter()
                .any(|(key, ok)| key == &grant && *ok == Some(true))
        })
        .unwrap();
    assert!(!timeout.timed_out());
    drop(lock);
    assert!(hub.ask_peer("b", "b", "nested").is_none());
    assert!(hub
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"b","text":"steer"})
        )
        .is_err());
    (hub, grant)
}

#[test]
fn only_this_peers_complete_answer_can_return() {
    for (event, reason) in [
        (Event::Interrupted, "cancelled"),
        (Event::Failed, "failed"),
        (Event::Closed, "failed"),
        (Event::Finished, "incomplete"),
    ] {
        let (h, grant) = dispatch();
        if reason != "incomplete" {
            h.receive("b", Event::Text("partial".into()));
        }
        h.receive("b", event);
        assert_eq!(
            h.poll_consult("a", &grant, Instant::now()),
            Some(Err(reason))
        );
    }
    let (h, grant) = dispatch();
    h.receive("b", Event::Text("界".repeat(6000)));
    h.receive("b", Event::Finished);
    assert_eq!(
        h.poll_consult("a", &grant, Instant::now()),
        Some(Err("incomplete"))
    );
}

#[test]
fn expiry_and_cancellation_revoke_return_even_if_peer_finishes_late() {
    for status in ["timeout", "cancelled"] {
        let (h, grant) = dispatch();
        if status == "timeout" {
            assert_eq!(
                h.poll_consult("a", &grant, Instant::now() - Duration::from_secs(600)),
                Some(Err("timeout"))
            );
        }
        h.finish_consult("a", &grant, status);
        h.receive("b", Event::Text("late".into()));
        h.receive("b", Event::Finished);
        assert!(matches!(
            h.poll_consult("a", &grant, Instant::now()),
            Some(Err(_))
        ));
        let snap = h
            .handle("daemon/get_snapshot", &json!({"target_id":"a"}))
            .unwrap();
        assert_eq!(snap["consult"]["status"], status);
        assert!(!h.inner.lock().unwrap().sessions["b"].is_busy());
    }
}

#[test]
fn a_different_project_or_newly_busy_peer_cannot_be_called() {
    for reset in [true, false] {
        let (h, p) = pair();
        h.handle("daemon/send_consult", &p).unwrap();
        if reset {
            h.receive("b", Event::Context(json!({"session_id":"new"})));
        } else {
            h.handle(
                "daemon/send_prompt",
                &json!({"target_id":"b","text":"independent"}),
            )
            .unwrap();
        }
        let grant = h.ask_peer("a", "a", "task").unwrap();
        let (lock, timeout) = h
            .changed
            .wait_timeout_while(h.inner.lock().unwrap(), Duration::from_secs(2), |i| {
                i.sessions["a"].snapshot()["consult"]["status"] == "working"
            })
            .unwrap();
        assert!(!timeout.timed_out());
        assert!(lock.sessions["b"].incoming.is_none());
        assert_eq!(lock.sessions["a"].snapshot()["consult"]["status"], "failed");
        drop(lock);
        assert_eq!(
            h.poll_consult("a", &grant, Instant::now()),
            Some(Err("failed"))
        );
    }
}

#[test]
fn acp_question_at_end_turn_never_returns_the_users_follow_up() {
    let (h, grant) = dispatch();
    h.receive("b", Event::Text("partial".into()));
    h.receive("b", Event::Question(json!({"request_id":"q"})));
    h.receive("b", Event::Finished);
    assert_eq!(h.poll_consult("a", &grant, Instant::now()), None);
    let snap = h
        .handle("daemon/get_snapshot", &json!({"target_id":"a"}))
        .unwrap();
    assert_eq!(snap["consult"]["status"], "question");
    h.receive("b", Event::Resolved("q".into()));
    h.receive("b", Event::UserReply("answer".into()));
    h.receive("b", Event::Text("unrelated turn".into()));
    h.receive("b", Event::Finished);
    assert_eq!(
        h.poll_consult("a", &grant, Instant::now()),
        Some(Err("incomplete"))
    );
}
