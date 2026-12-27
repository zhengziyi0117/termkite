use super::*;

const METHOD: &str = "daemon/send_handoff";
const QUOTE: &str = "\r\n/new\r[附件] /fixture/test\n检查结果  \r\n";
const TEXT: &str =
    "[TermKite] Agy · 请它检查\n核对接口\n\n> \n> /new\n> [附件] /fixture/test\n> 检查结果  \n> ";

fn fixture() -> (Arc<Hub>, Arc<RecordingBackend>, Value) {
    let h = Hub::new().unwrap();
    let mut source = Session::new("from".into(), "agy", "/server".into(), "source".into());
    source.backend = Some(Arc::new(Dummy));
    source.status = "done";
    source.apply(Event::Context(json!({"session_id":"native-a"})));
    source.apply(Event::HistoryMessage(json!({"role":"user","text":QUOTE})));
    source.apply(Event::HistoryMessage(json!({
        "role":"assistant","text":QUOTE,"thinking":"private","tools":[{"name":"hidden"}]
    })));
    source.apply(Event::HistoryMessage(json!({
        "role":"assistant","text":QUOTE,"text_truncated":true
    })));
    h.inner
        .lock()
        .unwrap()
        .sessions
        .insert("from".into(), source);
    let backend = RecordingBackend::new(true, SteerResult::Steered);
    insert_with_backend(&h, "to", "codex", backend.clone());
    h.receive("to", Event::Context(json!({"session_id":"native-b"})));
    let p = json!({
        "source_id":"from","source_session_id":"native-a","source_agent":"agy","source_cwd":"/server",
        "target_id":"to","target_session_id":"native-b","target_agent":"codex","target_cwd":"/fixture",
        "message_id":"from:2","quote":QUOTE,"text":TEXT,"client_msg_id":"handoff-1"
    });
    (h, backend, p)
}

#[test]
fn exact_quote_is_delivered_once_as_plain_text_across_projects_and_harnesses() {
    let (h, backend, p) = fixture();
    assert_eq!(h.handle(METHOD, &p).unwrap(), json!({"accepted":true}));
    assert_eq!(h.handle(METHOD, &p).unwrap()["deduplicated"], true);
    assert_eq!(*backend.prompts.lock().unwrap(), [TEXT]);
    let inner = h.inner.lock().unwrap();
    assert_eq!(inner.sessions["from"].status, "done");
    assert_eq!(inner.sessions["to"].status, "working");
    assert_eq!(inner.sessions["to"].snapshot()["messages"][0]["text"], TEXT);
}

#[test]
fn handoff_requires_exact_live_bindings_and_a_retained_complete_assistant_message() {
    let (h, backend, p) = fixture();
    for key in p.as_object().unwrap().keys() {
        let mut missing = p.clone();
        missing.as_object_mut().unwrap().remove(key);
        assert!(h.handle(METHOD, &missing).is_err(), "missing {key}");
    }
    for (key, value) in [
        ("source_id", "to"),
        ("source_session_id", "stale"),
        ("source_agent", "codex"),
        ("source_cwd", "/fixture"),
        ("target_id", "from"),
        ("target_session_id", "stale"),
        ("target_agent", "agy"),
        ("target_cwd", "/server"),
        ("message_id", "from:1"), // user text
        ("message_id", "from:3"), // truncated assistant text
        ("message_id", "from:4"), // missing
        ("quote", "changed"),
        ("client_msg_id", " \n"),
        ("text", TEXT.trim_end()),
    ] {
        let mut bad = p.clone();
        bad[key] = json!(value);
        assert!(h.handle(METHOD, &bad).is_err(), "{key}");
    }
    for bad_text in [
        TEXT.replace("[TermKite] Agy · 请它检查", "  /reset"),
        TEXT.replace("[TermKite] Agy · 请它检查", "[TermKite] "),
        TEXT.replace("> /new", "/new"),
        TEXT.replace("检查结果", "伪造"),
        format!("{TEXT}\ntrailing"),
        TEXT.replace("核对接口", &"文".repeat(6000)),
    ] {
        let mut bad = p.clone();
        bad["text"] = json!(bad_text);
        assert!(h.handle(METHOD, &bad).is_err());
    }
    let mut forged = p.clone();
    forged["quote"] = json!("changed");
    forged["text"] = json!("[TermKite] Agy · 请它检查\n核对接口\n\n> changed");
    assert!(h.handle(METHOD, &forged).is_err());
    h.receive("from", Event::Reset);
    h.receive("from", Event::Context(json!({"session_id":"native-a"})));
    assert!(h.handle(METHOD, &p).is_err());
    assert!(backend.prompts.lock().unwrap().is_empty());
}

#[test]
fn handoff_rejects_missing_or_aliasing_native_identity() {
    let (h, backend, mut p) = fixture();
    insert_with_backend(&h, "to", "agy", backend.clone());
    p["target_agent"] = json!("agy");
    p["target_session_id"] = json!("");
    assert!(h.handle(METHOD, &p).is_err());
    h.receive("to", Event::Context(json!({"session_id":"native-a"})));
    p["target_session_id"] = json!("native-a");
    assert!(h.handle(METHOD, &p).is_err());
    assert!(backend.prompts.lock().unwrap().is_empty());
}

#[test]
fn handoff_never_steers_or_queues_when_the_target_is_busy() {
    let (h, backend, p) = fixture();
    for status in ["starting", "working", "exited"] {
        h.inner
            .lock()
            .unwrap()
            .sessions
            .get_mut("to")
            .unwrap()
            .status = status;
        assert!(h.handle(METHOD, &p).is_err(), "{status}");
    }
    h.receive("to", Event::Finished);
    h.receive(
        "to",
        Event::Approval(json!({"request_id":"a","expires_at_ms":u64::MAX})),
    );
    assert!(h.handle(METHOD, &p).is_err());
    h.receive("to", Event::Resolved("a".into()));
    h.receive("to", Event::Question(json!({"request_id":"q"})));
    assert!(h.handle(METHOD, &p).is_err());
    h.receive("to", Event::Resolved("q".into()));
    let queued = h
        .inner
        .lock()
        .unwrap()
        .sessions
        .get_mut("to")
        .unwrap()
        .enqueue_prompt("waiting")
        .unwrap();
    assert!(h.handle(METHOD, &p).is_err());
    h.handle(
        "daemon/cancel_queued_prompt",
        &json!({"target_id":"to","queued_id":queued.id}),
    )
    .unwrap();
    h.receive(
        "to",
        Event::ActivityTool(crate::activities::ActivityToolEvent {
            call_id: "background".into(),
            name: "invoke_subagent".into(),
            title: "Review".into(),
            raw_input: Some(json!({"Role":"Reviewer","TypeName":"research"})),
            output_text: String::new(),
            status: "running".into(),
        }),
    );
    assert!(h.handle(METHOD, &p).is_err());
    let inner = h.inner.lock().unwrap();
    assert!(inner.sessions["to"].queued_prompts.is_empty());
    assert!(inner.sessions["to"].seen.is_empty());
    assert!(backend.prompts.lock().unwrap().is_empty());
    assert!(backend.steers.lock().unwrap().is_empty());
}

#[test]
fn racing_handoffs_can_only_start_one_turn() {
    let (h, backend, p) = fixture();
    let gate = std::sync::Barrier::new(2);
    std::thread::scope(|scope| {
        let first = scope.spawn(|| {
            gate.wait();
            h.handle(METHOD, &p)
        });
        let mut other = p.clone();
        other["client_msg_id"] = json!("handoff-2");
        gate.wait();
        let second = h.handle(METHOD, &other);
        assert_ne!(first.join().unwrap().is_ok(), second.is_ok());
    });
    assert_eq!(*backend.prompts.lock().unwrap(), [TEXT]);
    assert!(backend.steers.lock().unwrap().is_empty());
    assert!(h.inner.lock().unwrap().sessions["to"]
        .queued_prompts
        .is_empty());
}
