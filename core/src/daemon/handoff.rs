use std::time::{Duration, Instant};

use parking_lot::Mutex;
use russh::client::Handle;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

use super::{daemon_rpc, ClientHandler, DaemonLiveCache, RemoteDaemon};

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct HandoffRequest {
    target_id: String,
    target_session_id: String,
    target_agent: String,
    target_cwd: String,
    source_id: String,
    source_session_id: String,
    source_agent: String,
    source_cwd: String,
    message_id: String,
    quote: String,
    text: String,
    client_msg_id: String,
}

impl HandoffRequest {
    fn validate(&self) -> Result<(), String> {
        let fields = [
            &self.target_id,
            &self.target_session_id,
            &self.target_agent,
            &self.target_cwd,
            &self.source_id,
            &self.source_session_id,
            &self.source_agent,
            &self.source_cwd,
            &self.message_id,
            &self.quote,
            &self.text,
            &self.client_msg_id,
        ];
        if self.source_id == self.target_id
            || fields.iter().any(|s| s.chars().all(char::is_whitespace))
        {
            return Err("Invalid handoff request".into());
        }
        Ok(())
    }
}

pub(crate) async fn send_handoff(
    handle: &Handle<ClientHandler>,
    daemon: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    request: HandoffRequest,
) -> Result<(), String> {
    request.validate()?;
    let started = Instant::now();
    // The daemon verifies both session identities and the exact quote in one operation.
    // An unknown outcome must never trigger a second send or a regular prompt.
    let result: Value = daemon_rpc(
        handle,
        daemon,
        "daemon/send_handoff",
        json!(request),
        Duration::from_secs(20),
    )
    .await?;
    complete_handoff(live_cache, &request.target_id, started, &result)
}

fn complete_handoff(
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    started: Instant,
    result: &Value,
) -> Result<(), String> {
    if result.get("accepted").and_then(Value::as_bool) != Some(true) {
        return Err("Daemon did not confirm the handoff".into());
    }
    live_cache
        .lock()
        .invalidate_snapshot_if_older_than(target_id, started);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn handoff_wire_requires_exact_fields_and_preserves_whitespace() {
        let wire = json!({
            "target_id": "b", "target_session_id": "b1", "target_agent": "codex", "target_cwd": "/p",
            "source_id": "a", "source_session_id": "a1", "source_agent": "agy", "source_cwd": "/p",
            "message_id": "m", "quote": " 字\r\n🪁  ", "text": "[TermKite] t\n\n>  字\n> 🪁  ",
            "client_msg_id": "c",
        });
        let mut request: HandoffRequest = serde_json::from_value(wire.clone()).unwrap();
        request.validate().unwrap();
        assert_eq!(json!(request), wire);
        request.target_id.clone_from(&request.source_id);
        assert!(request.validate().is_err());
        for key in wire.as_object().unwrap().keys() {
            let mut bad = wire.clone();
            bad.as_object_mut().unwrap().remove(key);
            assert!(serde_json::from_value::<HandoffRequest>(bad.clone()).is_err());
            bad[key] = Value::Null;
            assert!(serde_json::from_value::<HandoffRequest>(bad.clone()).is_err());
            bad[key] = json!(" \n");
            let blank: HandoffRequest = serde_json::from_value(bad).unwrap();
            assert!(blank.validate().is_err());
        }
        let mut extra = wire;
        extra["command"] = json!("extra");
        assert!(serde_json::from_value::<HandoffRequest>(extra).is_err());
    }

    #[test]
    fn only_explicit_acceptance_invalidates_the_target_snapshot() {
        let mut cache = DaemonLiveCache::default();
        let before_updates = Instant::now();
        for id in ["a", "b"] {
            let event =
                json!({"kind":"session_update", "target_id":id, "snapshot":{"target_id":id}});
            assert!(cache.apply_event(serde_json::from_value(event).unwrap()));
        }
        let cache = Mutex::new(cache);
        let started = Instant::now() + Duration::from_millis(1);
        let fresh = |id| {
            cache
                .lock()
                .fresh_snapshot(id, Duration::from_secs(5))
                .is_some()
        };
        for response in [
            json!({}),
            json!({"accepted":false}),
            json!({"accepted":null}),
            json!({"accepted":"true"}),
        ] {
            assert!(complete_handoff(&cache, "b", started, &response).is_err());
            assert!(fresh("b"));
        }
        let replay = json!({"accepted":true,"deduplicated":true});
        complete_handoff(&cache, "b", before_updates, &replay).unwrap();
        assert!(fresh("b"));
        complete_handoff(&cache, "b", started, &json!({"accepted":true})).unwrap();
        assert!(fresh("a"));
        assert!(!fresh("b"));
    }
}
