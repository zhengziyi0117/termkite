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

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct ConsultRequest {
    target_id: String,
    target_session_id: String,
    target_agent: String,
    target_cwd: String,
    peer_id: String,
    peer_session_id: String,
    peer_agent: String,
    peer_cwd: String,
    role: String,
    text: String,
    client_msg_id: String,
}

impl ConsultRequest {
    fn validate(&self) -> Result<(), String> {
        let required = [
            &self.target_id,
            &self.target_session_id,
            &self.target_cwd,
            &self.peer_id,
            &self.peer_session_id,
            &self.peer_agent,
            &self.peer_cwd,
            &self.client_msg_id,
            &self.text,
        ];
        if self.target_agent != "codex"
            || self.target_id == self.peer_id
            || (self.target_agent == self.peer_agent
                && self.target_session_id == self.peer_session_id)
            || required.iter().any(|s| s.trim().is_empty())
            || self.client_msg_id.len() > 256
            || self.role.len() > 256
            || self
                .role
                .chars()
                .any(|c| c.is_control() || matches!(c, '\u{2028}' | '\u{2029}'))
            || self.text.len() > 16_384
            || self.text.trim_start().starts_with('/')
        {
            return Err("Invalid consultation request".into());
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
    send_once(
        handle,
        daemon,
        live_cache,
        "daemon/send_handoff",
        &request.target_id,
        json!(request),
    )
    .await
}

pub(crate) async fn send_consult(
    handle: &Handle<ClientHandler>,
    daemon: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    request: ConsultRequest,
) -> Result<(), String> {
    request.validate()?;
    // The original Codex session owns this turn, including any call to the peer.
    send_once(
        handle,
        daemon,
        live_cache,
        "daemon/send_consult",
        &request.target_id,
        json!(request),
    )
    .await
}

async fn send_once(
    handle: &Handle<ClientHandler>,
    daemon: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    method: &str,
    target_id: &str,
    params: Value,
) -> Result<(), String> {
    let started = Instant::now();
    // The daemon verifies both sessions atomically. Never retry an uncertain write as a prompt.
    let result: Value = daemon_rpc(handle, daemon, method, params, Duration::from_secs(20)).await?;
    complete_send(live_cache, target_id, started, &result)
}

fn complete_send(
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    started: Instant,
    result: &Value,
) -> Result<(), String> {
    if result.get("accepted").and_then(Value::as_bool) != Some(true) {
        return Err("Daemon did not confirm delivery".into());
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
    fn consult_wire_preserves_instruction_and_requires_bound_peers() {
        let wire = json!({
            "target_id":"a", "target_session_id":"s1", "target_agent":"codex", "target_cwd":"/one",
            "peer_id":"b", "peer_session_id":"s2", "peer_agent":"agy", "peer_cwd":"/two",
            "role":"", "text":" 字\r\n🪁  ", "client_msg_id":"c",
        });
        let mut req: ConsultRequest = serde_json::from_value(wire.clone()).unwrap();
        req.validate().unwrap();
        assert_eq!(json!(req), wire);
        for key in wire.as_object().unwrap().keys() {
            let mut bad = wire.clone();
            bad.as_object_mut().unwrap().remove(key);
            assert!(serde_json::from_value::<ConsultRequest>(bad.clone()).is_err());
            bad[key] = Value::Null;
            assert!(serde_json::from_value::<ConsultRequest>(bad.clone()).is_err());
            if key != "role" {
                bad[key] = json!(" ");
                let blank: ConsultRequest = serde_json::from_value(bad).unwrap();
                assert!(blank.validate().is_err());
            }
        }
        let mut extra = wire;
        extra["command"] = json!("x");
        assert!(serde_json::from_value::<ConsultRequest>(extra).is_err());
        req.role = "界".repeat(85) + "a";
        req.text = "界".repeat(5461) + "a";
        req.validate().unwrap();
        req.role.push('x');
        assert!(req.validate().is_err());
        req.role = "a\nb".into();
        assert!(req.validate().is_err());
        req.role.clear();
        req.text.push('x');
        assert!(req.validate().is_err());
        req.text = " \n/reset".into();
        assert!(req.validate().is_err());
        req.text = "x".into();
        req.peer_agent.clone_from(&req.target_agent);
        req.validate().unwrap();
        req.peer_session_id.clone_from(&req.target_session_id);
        assert!(req.validate().is_err());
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
            assert!(complete_send(&cache, "b", started, &response).is_err());
            assert!(fresh("b"));
        }
        let replay = json!({"accepted":true,"deduplicated":true});
        complete_send(&cache, "b", before_updates, &replay).unwrap();
        assert!(fresh("b"));
        complete_send(&cache, "b", started, &json!({"accepted":true})).unwrap();
        assert!(fresh("a"));
        assert!(!fresh("b"));
    }
}
