use super::*;
use crate::api::Backend;

mod consult;
mod handoff;
#[test]
fn native_images_require_explicit_metadata_and_the_matching_prompt() {
    let path = "/tmp/termkite-uploads/img_123_fixture.png";
    let text = format!("[图片] {path}");
    let req = json!({"images":[path]});
    assert_eq!(
        uploaded_images(&req, &text, "codex", false).unwrap(),
        [path]
    );
    assert!(uploaded_images(&json!({}), &text, "codex", false)
        .unwrap()
        .is_empty());
    assert!(uploaded_images(&req, &text, "codex", true).is_err());
    assert!(uploaded_images(&req, &text, "claude", false).is_err());
    assert!(uploaded_images(&req, "plain", "codex", false).is_err());
    let traversal = "/tmp/termkite-uploads/img_x/../hidden";
    assert!(uploaded_images(
        &json!({"images":[traversal]}),
        &format!("[图片] {traversal}"),
        "codex",
        false
    )
    .is_err());
}

struct Dummy;
impl Backend for Dummy {
    fn prompt(&self, _: &str) -> Result<(), String> {
        Ok(())
    }
    fn respond(&self, _: &str, _: bool) -> Result<(), String> {
        Ok(())
    }
    fn cancel(&self) -> Result<(), String> {
        Ok(())
    }
    fn close(&self) {}
}
fn insert(h: &Hub, id: &str) {
    let mut i = h.inner.lock().unwrap();
    let mut s = Session::new(id.into(), "agy", "/fixture".into(), "fixture".into());
    s.backend = Some(Arc::new(Dummy));
    s.status = "idle";
    i.sessions.insert(id.into(), s);
    i.publish_snapshot(id, "session_created");
}
#[test]
fn filtered_replay_skips_other_targets_without_duplicate_head() {
    let h = Hub::new().unwrap();
    insert(&h, "one");
    insert(&h, "two");
    let (a, start) = h.attached(Some("one"), 0, Some(&h.instance));
    assert_eq!(a["items"].as_array().unwrap().len(), 1);
    assert_eq!(a["latest_seq"], 2);
    let (head, events) = h.batch(start, Some("one")).unwrap();
    assert_eq!(events.len(), 1);
    assert_eq!(head, 2);
    assert_eq!(
        serde_json::from_str::<Value>(&events[0]).unwrap()["target_id"],
        "one"
    );
    h.receive("one", Event::Finished);
    let (next, events) = h.batch(head, Some("one")).unwrap();
    assert_eq!((next, events.len()), (3, 1));
}
#[test]
fn previous_boot_or_evicted_cursor_requires_resnapshot() {
    let h = Hub::new().unwrap();
    insert(&h, "one");
    let (v, pos) = h.attached(None, 1, Some("different-boot"));
    assert_eq!(v["reset_required"], true);
    assert_eq!(pos, 1);
    for _ in 0..2100 {
        h.receive("one", Event::Finished)
    }
    assert!(h.batch(0, None).is_err());
    assert_eq!(h.attached(None, 0, None).0["reset_required"], true);
}
#[test]
fn only_actual_current_target_receives_decision() {
    let h = Hub::new().unwrap();
    insert(&h, "one");
    insert(&h, "two");
    h.receive(
        "one",
        Event::Approval(json!({"request_id":"id-one","expires_at_ms":u64::MAX})),
    );
    let p = json!({"target_id":"two","decision":"allow","request_id":"id-one"});
    assert_eq!(
        h.handle("daemon/respond_permission", &p).unwrap()["delivered"],
        false
    );
    assert!(h
        .handle(
            "daemon/respond_permission",
            &json!({"request_id":"id-one","decision":"allow"})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/respond_permission",
            &json!({"target_id":"one","request_id":"id-one","decision":"always"})
        )
        .is_err());
    assert_eq!(
        h.handle("daemon/get_snapshot", &json!({"target_id":"one"}))
            .unwrap()["pending_approval"]["request_id"],
        "id-one"
    );
}
#[test]
fn client_id_replay_does_not_send_a_second_prompt() {
    let h = Hub::new().unwrap();
    insert(&h, "one");
    let p = json!({"target_id":"one","text":"离线夹具","client_msg_id":"m1"});
    assert_eq!(
        h.handle("daemon/send_prompt", &p).unwrap()["accepted"],
        true
    );
    assert_eq!(
        h.handle("daemon/send_prompt", &p).unwrap()["deduplicated"],
        true
    );
    assert_eq!(
        h.handle("daemon/get_snapshot", &json!({"target_id":"one"}))
            .unwrap()["messages"]
            .as_array()
            .unwrap()
            .len(),
        2
    );
}
#[test]
fn reject_malformed_launch_before_spawning() {
    let h = Hub::new().unwrap();
    for (k, v) in [
        ("cwd", json!(3)),
        ("permission_mode", json!([])),
        ("permission_mode", json!("bad\nmode")),
        ("continue_last", json!("true")),
        ("command", json!("ignored")),
        ("session_options", json!([])),
        ("session_options", json!({"mode": "yolo"})),
        ("session_options", json!({"model": "x"})),
        ("session_options", json!({"bad key": "v"})),
        ("session_options", json!({"ok": 123})),
        ("session_options", json!({"ok": " lead"})),
    ] {
        let mut p = json!({"harness":"codex"});
        p[k] = v;
        assert!(h.handle("daemon/create_session", &p).is_err(), "{k}={p}");
    }
    let too_many: serde_json::Map<String, Value> =
        (0..17).map(|n| (format!("k{n}"), json!("v"))).collect();
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"agy","cwd":"/tmp","session_options":too_many})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"codex","cwd":"/tmp","session_options":{"effort":"high"}})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"acp:custom","cwd":"/tmp","permission_mode":"yolo"})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"acp:custom","cwd":"/tmp","permission_mode":"YOLO"})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"claude","cwd":"/tmp","session_options":{"effort":"high"}})
        )
        .is_err());
}

#[test]
fn reload_rejects_invalid_or_unsupported_yolo_permission_mode() {
    let h = Hub::new().unwrap();
    insert_with_backend(
        &h,
        "custom",
        "acp:custom",
        RecordingBackend::new(false, SteerResult::Unsupported),
    );
    h.receive("custom", Event::Context(json!({"session_id": "s1"})));
    assert!(h
        .handle(
            "daemon/reload_session",
            &json!({"target_id":"custom","permission_mode":"yolo"})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/reload_session",
            &json!({"target_id":"custom","permission_mode":123})
        )
        .is_err());
    assert!(h
        .handle(
            "daemon/reload_session",
            &json!({"target_id":"custom","permission_mode":"bad\nmode"})
        )
        .is_err());
}
#[test]
fn text_delta_event_framing_and_failed_turn_recovery() {
    let h = Hub::new().unwrap();
    insert(&h, "one");
    let (_, start) = h.attached(Some("one"), 0, Some(&h.instance));
    assert_eq!(
        h.handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"hello"})
        )
        .unwrap()["accepted"],
        true
    );
    h.receive("one", Event::Text("Hi ".into()));
    h.receive("one", Event::Text("there".into()));
    let (_, events) = h.batch(start, Some("one")).unwrap();
    assert_eq!(events.len(), 4);
    let e0: Value = serde_json::from_str(&events[0]).unwrap();
    let e1: Value = serde_json::from_str(&events[1]).unwrap();
    let e2: Value = serde_json::from_str(&events[2]).unwrap();
    let e3: Value = serde_json::from_str(&events[3]).unwrap();
    assert_eq!(e0["kind"], "session_created");
    assert_eq!(e1["kind"], "turn_started");
    assert_eq!(e2["kind"], "session_updated");
    assert_eq!(e3["kind"], "text_delta");
    assert_eq!(e3["delta"]["field"], "text");
    assert_eq!(e3["delta"]["offset"], 3);
    assert_eq!(e3["delta"]["chunk"], "there");

    // Failed turn stays recoverable while backend is alive, unlike exited.
    h.receive("one", Event::Failed);
    assert_eq!(
        h.handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"retry"})
        )
        .unwrap()["accepted"],
        true
    );
    h.receive("one", Event::Closed);
    assert!(h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"after-exit"})
        )
        .is_err());
}

struct RecordingBackend {
    prompts: Mutex<Vec<String>>,
    steers: Mutex<Vec<String>>,
    supports_steer: bool,
    steer_outcome: Mutex<SteerResult>,
}
impl RecordingBackend {
    fn new(supports_steer: bool, steer_outcome: SteerResult) -> Arc<Self> {
        Arc::new(Self {
            prompts: Mutex::new(Vec::new()),
            steers: Mutex::new(Vec::new()),
            supports_steer,
            steer_outcome: Mutex::new(steer_outcome),
        })
    }
}
impl Backend for RecordingBackend {
    fn supports_steer(&self) -> bool {
        self.supports_steer
    }
    fn steer(&self, text: &str) -> Result<SteerResult, String> {
        self.steers.lock().unwrap().push(text.to_owned());
        Ok(*self.steer_outcome.lock().unwrap())
    }
    fn prompt(&self, text: &str) -> Result<(), String> {
        self.prompts.lock().unwrap().push(text.to_owned());
        Ok(())
    }
    fn respond(&self, _: &str, _: bool) -> Result<(), String> {
        Ok(())
    }
    fn cancel(&self) -> Result<(), String> {
        Ok(())
    }
    fn close(&self) {}
}
fn insert_with_backend(h: &Hub, id: &str, harness: &str, b: Arc<dyn Backend>) {
    let mut i = h.inner.lock().unwrap();
    let mut s = Session::new(id.into(), harness, "/fixture".into(), "fixture".into());
    s.backend = Some(b);
    s.status = "idle";
    i.sessions.insert(id.into(), s);
    i.publish_snapshot(id, "session_created");
}

#[test]
fn mid_turn_queue_dedup_cancel_and_drain_lifecycle() {
    let h = Hub::new().unwrap();
    let b = RecordingBackend::new(false, SteerResult::Unsupported);
    insert_with_backend(&h, "one", "agy", b.clone());
    h.receive(
        "one",
        Event::Context(json!({"session_id": "native-sid-123"})),
    );
    assert_eq!(
        h.handle("daemon/list_sessions", &json!({})).unwrap()["items"][0]["session_id"],
        "native-sid-123"
    );

    assert_eq!(
        h.handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"first"})
        )
        .unwrap()["accepted"],
        true
    );
    let q1 = h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"second","client_msg_id":"m-q1"}),
        )
        .unwrap();
    assert_eq!(q1["accepted"], true);
    assert_eq!(q1["queued"], true);
    assert_eq!(q1["queue_len"], 1);
    let q1_id = q1["queued_id"].as_str().unwrap().to_owned();

    // Duplicate client_msg_id does not enqueue twice.
    assert_eq!(
        h.handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"second","client_msg_id":"m-q1"}),
        )
        .unwrap()["deduplicated"],
        true
    );

    let q2 = h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"third"}),
        )
        .unwrap();
    assert_eq!(q2["queue_len"], 2);
    let q2_id = q2["queued_id"].as_str().unwrap().to_owned();

    // Slash controls are still rejected while working.
    assert!(h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"/model other"})
        )
        .is_err());

    // Cancel first queued message and verify missing id returns removed=false.
    let removed = h
        .handle(
            "daemon/cancel_queued_prompt",
            &json!({"target_id":"one","queued_id":q1_id}),
        )
        .unwrap();
    assert_eq!(removed, json!({"removed": true, "text": "second"}));
    let missing = h
        .handle(
            "daemon/cancel_queued_prompt",
            &json!({"target_id":"one","queued_id":"missing"}),
        )
        .unwrap();
    assert_eq!(missing, json!({"removed": false, "text": ""}));

    // While pending approval or question exists, send_prompt rejects and drain waits.
    h.receive(
        "one",
        Event::Approval(json!({"request_id":"ap-1","expires_at_ms":u64::MAX})),
    );
    let err = h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"one","text":"blocked"}),
        )
        .unwrap_err();
    assert_eq!(err, "pending approval or question must be resolved first");
    h.receive("one", Event::Finished);
    h.receive(
        "one",
        Event::Question(json!({"request_id":"q-1","questions":[]})),
    );
    h.tick();
    assert_eq!(b.prompts.lock().unwrap().as_slice(), &["first"]);

    // Once resolved, tick() drains the next queued item FIFO.
    h.receive("one", Event::Resolved("q-1".into()));
    h.tick();
    assert_eq!(b.prompts.lock().unwrap().as_slice(), &["first", "third"]);
    let snap = h
        .handle("daemon/get_snapshot", &json!({"target_id":"one"}))
        .unwrap();
    assert!(snap["queued_prompts"].as_array().unwrap().is_empty());
    assert_eq!(snap["status"], "working");

    // Queue pauses on Event::Failed and clears on Event::Reset and Event::Closed.
    h.handle(
        "daemon/send_prompt",
        &json!({"target_id":"one","text":"kept"}),
    )
    .unwrap();
    h.receive("one", Event::Failed);
    h.tick();
    assert_eq!(b.prompts.lock().unwrap().len(), 2);
    assert_eq!(
        h.handle("daemon/get_snapshot", &json!({"target_id":"one"}))
            .unwrap()["queued_prompts"]
            .as_array()
            .unwrap()
            .len(),
        1
    );
    h.receive("one", Event::Reset);
    assert!(h
        .handle("daemon/get_snapshot", &json!({"target_id":"one"}))
        .unwrap()["queued_prompts"]
        .as_array()
        .unwrap()
        .is_empty());

    assert_ne!(q1_id, q2_id);
    h.handle(
        "daemon/send_prompt",
        &json!({"target_id":"one","text":"run"}),
    )
    .unwrap();
    h.handle(
        "daemon/send_prompt",
        &json!({"target_id":"one","text":"drop"}),
    )
    .unwrap();
    h.receive("one", Event::Closed);
    assert!(h
        .handle("daemon/get_snapshot", &json!({"target_id":"one"}))
        .unwrap()["queued_prompts"]
        .as_array()
        .unwrap()
        .is_empty());
}

#[test]
fn steer_capable_backend_handles_steered_not_active_and_unsupported_fallback() {
    let h = Hub::new().unwrap();
    let b = RecordingBackend::new(true, SteerResult::Steered);
    insert_with_backend(&h, "cx", "codex", b.clone());
    h.handle(
        "daemon/send_prompt",
        &json!({"target_id":"cx","text":"turn1"}),
    )
    .unwrap();

    // Active turn steers directly.
    let res = h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"cx","text":"redirect"}),
        )
        .unwrap();
    assert_eq!(res, json!({"accepted": true, "steered": true}));
    assert_eq!(b.steers.lock().unwrap().as_slice(), &["redirect"]);
    let snap = h
        .handle("daemon/get_snapshot", &json!({"target_id":"cx"}))
        .unwrap();
    assert!(snap["messages"]
        .as_array()
        .unwrap()
        .iter()
        .any(|m| m["role"] == "user" && m["text"] == "redirect"));

    // Unsupported falls back to FIFO queue.
    *b.steer_outcome.lock().unwrap() = SteerResult::Unsupported;
    let queued = h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"cx","text":"followup"}),
        )
        .unwrap();
    assert_eq!(queued["accepted"], true);
    assert_eq!(queued["queued"], true);
    assert_eq!(queued["queue_len"], 1);
    assert_eq!(b.prompts.lock().unwrap().as_slice(), &["turn1"]);

    // Drain after finish and test NotActive immediate start.
    h.receive("cx", Event::Finished);
    h.tick();
    assert_eq!(b.prompts.lock().unwrap().as_slice(), &["turn1", "followup"]);

    *b.steer_outcome.lock().unwrap() = SteerResult::NotActive;
    let fallback_q = h
        .handle(
            "daemon/send_prompt",
            &json!({"target_id":"cx","text":"still-working"}),
        )
        .unwrap();
    assert_eq!(fallback_q["queued"], true);
}

#[test]
fn stale_generation_events_are_ignored_and_non_reloadable_backend_is_safe() {
    let h = Hub::new().unwrap();
    let b = RecordingBackend::new(false, SteerResult::Unsupported);
    insert_with_backend(&h, "one", "agy", b);
    h.receive("one", Event::Context(json!({"session_id": "sid-gen-1"})));
    {
        let mut i = h.inner.lock().unwrap();
        let s = i.sessions.get_mut("one").unwrap();
        s.backend_gen = 2;
    }
    // Stale Closed from generation 1 must not exit the session on generation 2.
    h.receive_for_gen("one", 1, Event::Closed);
    let snap = h
        .handle("daemon/get_snapshot", &json!({"target_id":"one"}))
        .unwrap();
    assert_eq!(snap["status"], "idle");

    // Non-reloadable backend returns reloaded=false without disturbing the session.
    let res = h
        .handle(
            "daemon/reload_session",
            &json!({"target_id":"one","model":"Orchestrator (Neon)"}),
        )
        .unwrap();
    assert_eq!(res, json!({"reloaded": false, "session_id": "sid-gen-1"}));
    assert!(h
        .handle(
            "daemon/reload_session",
            &json!({"target_id":"one","model":123})
        )
        .is_err());

    // Current generation Closed takes effect.
    h.receive_for_gen("one", 2, Event::Closed);
    let after = h
        .handle("daemon/get_snapshot", &json!({"target_id":"one"}))
        .unwrap();
    assert_eq!(after["status"], "exited");
}

#[test]
fn session_is_busy_covers_all_active_states_and_exited_clears_busy() {
    let mut s = Session::new("s1".into(), "agy", "/fixture".into(), "s1".into());
    assert!(s.is_busy()); // starting
    s.status = "idle";
    assert!(!s.is_busy());
    s.status = "done";
    assert!(!s.is_busy());
    s.status = "error";
    assert!(!s.is_busy());

    s.status = "working";
    assert!(s.is_busy());
    s.status = "done";
    s.controlling = true;
    assert!(s.is_busy());
    s.controlling = false;

    s.apply(Event::Approval(
        json!({"request_id":"a1","expires_at_ms":u64::MAX}),
    ));
    assert!(s.is_busy());
    s.apply(Event::Resolved("a1".into()));
    assert!(!s.is_busy());

    s.apply(Event::Question(json!({"request_id":"q1"})));
    assert!(s.is_busy());
    s.apply(Event::Resolved("q1".into()));
    assert!(!s.is_busy());

    s.enqueue_prompt("queued").unwrap();
    assert!(s.is_busy());
    s.queued_prompts.clear();
    assert!(!s.is_busy());

    s.apply(Event::ActivityTool(crate::activities::ActivityToolEvent {
        call_id: "c1".into(),
        name: "run_command".into(),
        title: "bg".into(),
        raw_input: Some(json!({"CommandLine":"sleep 10","IsDaemon":true})),
        output_text: "Tool is running as a background task with task id: conv/task-1".into(),
        status: "done".into(),
    }));
    assert!(s.is_busy());
    assert_eq!(s.running_activities(), 1);
    s.status = "exited";
    assert!(!s.is_busy());
}

#[test]
fn drain_shuts_down_quiescent_and_waits_for_busy_with_grace() {
    let policy = LifecyclePolicy {
        empty_idle_ttl: None,
        quiescent_idle_ttl: None,
        drain_grace_no_subscribers: Duration::from_secs(2),
        drain_grace_with_subscribers: Duration::from_secs(30),
    };
    let h = Hub::with_policy(policy).unwrap();
    insert(&h, "one");
    let drain_idle = h.handle("daemon/drain", &json!({})).unwrap();
    assert_eq!(
        drain_idle,
        json!({"draining": true, "shutting_down": true, "busy_count": 0})
    );
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"agy","cwd":"/tmp"})
        )
        .unwrap_err()
        .contains("draining"));

    let h = Hub::with_policy(policy).unwrap();
    let b = RecordingBackend::new(false, SteerResult::Unsupported);
    insert_with_backend(&h, "one", "agy", b);
    h.handle(
        "daemon/send_prompt",
        &json!({"target_id":"one","text":"work"}),
    )
    .unwrap();
    h.handle(
        "daemon/send_prompt",
        &json!({"target_id":"one","text":"queued-next"}),
    )
    .unwrap();
    let drain_busy = h.handle("daemon/drain", &json!({})).unwrap();
    assert_eq!(
        drain_busy,
        json!({"draining": true, "shutting_down": false, "busy_count": 1})
    );
    let health = h.handle("daemon/health", &json!({})).unwrap();
    assert_eq!(health["busy_count"], 1);
    assert_eq!(health["draining"], true);
    assert_eq!(health["subscriber_count"], 0);
    assert!(h
        .handle(
            "daemon/create_session",
            &json!({"harness":"agy","cwd":"/tmp"})
        )
        .unwrap_err()
        .contains("draining"));

    let t0 = Instant::now();
    assert!(!h.evaluate_lifecycle(t0));
    h.receive("one", Event::Finished);
    // Queued prompt keeps session busy until drained and finished.
    assert!(!h.evaluate_lifecycle(t0 + Duration::from_secs(60)));
    h.drain_queued();
    assert!(!h.evaluate_lifecycle(t0 + Duration::from_secs(61)));
    h.receive("one", Event::Finished);

    let sub = h.subscribe_guard();
    assert_eq!(
        h.handle("daemon/health", &json!({})).unwrap()["subscriber_count"],
        1
    );
    let q0 = t0 + Duration::from_secs(62);
    assert!(!h.evaluate_lifecycle(q0));
    assert!(!h.evaluate_lifecycle(q0 + Duration::from_secs(5)));
    drop(sub);
    assert!(h.evaluate_lifecycle(q0 + Duration::from_secs(2)));
    assert!(h.stop.load(Ordering::Acquire));

    let h = Hub::with_policy(policy).unwrap();
    insert(&h, "one");
    h.receive("one", Event::UserReply("run".into()));
    assert_eq!(
        h.handle("daemon/drain", &json!({})).unwrap()["shutting_down"],
        false
    );
    h.receive("one", Event::Finished);
    let sub = h.subscribe_guard();
    let q0 = Instant::now();
    assert!(!h.evaluate_lifecycle(q0));
    assert!(!h.evaluate_lifecycle(q0 + Duration::from_secs(29)));
    assert!(h.evaluate_lifecycle(q0 + Duration::from_secs(30)));
    drop(sub);
}

#[test]
fn idle_auto_exit_respects_subscribers_busy_state_and_non_health_rpcs() {
    let policy = LifecyclePolicy {
        empty_idle_ttl: Some(Duration::from_secs(10)),
        quiescent_idle_ttl: Some(Duration::from_secs(100)),
        drain_grace_no_subscribers: Duration::from_secs(2),
        drain_grace_with_subscribers: Duration::from_secs(30),
    };
    let h = Hub::with_policy(policy).unwrap();
    let start = Instant::now();
    assert!(!h.evaluate_lifecycle(start));
    let sub = h.subscribe_guard();
    assert!(!h.evaluate_lifecycle(start + Duration::from_secs(20)));
    drop(sub);

    // Health must NOT reset last_activity.
    let before = h.inner.lock().unwrap().last_activity;
    let _ = h.handle("daemon/health", &json!({})).unwrap();
    assert_eq!(h.inner.lock().unwrap().last_activity, before);

    // Non-health RPC resets last_activity.
    let earlier = Instant::now() - Duration::from_secs(5);
    h.inner.lock().unwrap().last_activity = earlier;
    let _ = h.handle("daemon/list_sessions", &json!({})).unwrap();
    assert!(h.inner.lock().unwrap().last_activity > earlier);

    let after_rpc = h.inner.lock().unwrap().last_activity;
    h.inner.lock().unwrap().quiescent_since = Some(after_rpc);
    assert!(!h.evaluate_lifecycle(after_rpc + Duration::from_secs(9)));
    assert!(h.evaluate_lifecycle(after_rpc + Duration::from_secs(10)));

    // Quiescent session uses longer TTL and stays alive if busy.
    let h = Hub::with_policy(policy).unwrap();
    insert(&h, "one");
    let t0 = Instant::now();
    assert!(!h.evaluate_lifecycle(t0));
    h.inner.lock().unwrap().last_activity = t0;
    h.inner.lock().unwrap().quiescent_since = Some(t0);
    assert!(!h.evaluate_lifecycle(t0 + Duration::from_secs(50)));
    assert!(h.evaluate_lifecycle(t0 + Duration::from_secs(100)));

    let h = Hub::with_policy(policy).unwrap();
    insert(&h, "one");
    h.receive("one", Event::UserReply("busy".into()));
    assert!(!h.evaluate_lifecycle(Instant::now() + Duration::from_secs(500)));
}
