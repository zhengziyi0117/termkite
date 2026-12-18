use super::*;
use crate::api::Backend;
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
    i.publish(id, "session_created");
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
    for _ in 0..300 {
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
        ("continue_last", json!("true")),
        ("command", json!("ignored")),
    ] {
        let mut p = json!({"harness":"codex"});
        p[k] = v;
        assert!(h.handle("daemon/create_session", &p).is_err());
    }
}
