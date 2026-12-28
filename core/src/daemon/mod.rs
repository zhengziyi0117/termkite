pub mod deployment;
mod handoff;
mod live_cache;
pub mod probe;
use deployment::RemoteDaemon;
pub(crate) use handoff::{send_consult, send_handoff, ConsultRequest, HandoffRequest};
pub mod protocol;

use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use russh::client::Handle;
use russh::ChannelMsg;
use serde::de::DeserializeOwned;
use serde_json::{json, Value};
use tokio::sync::watch;

use crate::agent_meta::HistorySessionItem;
use crate::agents::{AiChatSnapshot, AiDashboard, AiItem, ApprovalDecisionResult};
use crate::ssh::{exec_on_handle_status, exec_on_handle_with_stdin, ClientHandler};

use protocol::{
    CancelQueuedPromptResult, DaemonAttachedFrame, DaemonDashboardDto, DaemonEventFrame,
    DaemonHealth, DaemonHistoryListDto, DaemonItemDto, DaemonLiveCache, DaemonRpcEnvelope,
    DaemonSnapshotDto, LaunchRequest, ReloadSessionResult,
};

pub const DAEMON_VERSION: u32 = 1;

const RPC_TIMEOUT: Duration = Duration::from_secs(35);
const LIVE_CACHE_MAX_AGE: Duration = Duration::from_secs(8);

pub(crate) fn daemon_path_prefix() -> &'static str {
    r#"PATH="$PATH:/usr/bin:/usr/local/bin:/opt/homebrew/bin:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.npm-global/bin:$HOME/bin:$HOME/.gemini/antigravity-cli/bin:$HOME/.nix-profile/bin:/run/current-system/sw/bin:/snap/bin""#
}

fn valid_instance(id: &str) -> bool {
    id.len() == 32 && id.bytes().all(|b| b.is_ascii_hexdigit())
}
fn health(output: &str) -> Result<DaemonHealth, String> {
    let env: DaemonRpcEnvelope<DaemonHealth> =
        serde_json::from_str(output.trim()).map_err(|_| "Invalid Rust daemon health")?;
    let h = env
        .result
        .filter(|h| {
            env.error.is_none()
                && h.version == DAEMON_VERSION
                && h.implementation == "termkite-rust-preview"
                && valid_instance(&h.instance_id)
        })
        .ok_or("Unexpected Rust daemon identity or wire version")?;
    Ok(h)
}
pub(crate) async fn ensure_daemon_running(
    handle: &Handle<ClientHandler>,
    daemon: &RemoteDaemon,
) -> Result<(), String> {
    let mut guard = daemon.ensured.lock().await;
    if guard.is_some_and(|t| t.elapsed() < Duration::from_secs(20)) {
        let o = exec_on_handle_status(handle, &daemon.command("--health")?, Duration::from_secs(4))
            .await?;
        if o.exit_code == Some(0) && health(&o.stdout).is_ok() {
            return Ok(());
        }
    }
    // Only an explicit "refresh AI" provisions bytes. Opening a chat never replaces
    // binaries, switches protocols, or stops old Python processes.
    daemon.verify(handle, false).await?;
    let start = exec_on_handle_status(
        handle,
        &daemon.command("--serve --daemonize")?,
        Duration::from_secs(10),
    )
    .await?;
    if start.exit_code != Some(0) {
        return Err(
            "Rust daemon did not start (check private runtime path length and permissions)".into(),
        );
    }
    let o =
        exec_on_handle_status(handle, &daemon.command("--health")?, Duration::from_secs(5)).await?;
    if o.exit_code != Some(0) {
        return Err("Rust daemon did not answer health request".into());
    }
    health(&o.stdout)?;
    *guard = Some(Instant::now());
    Ok(())
}
pub(crate) async fn daemon_rpc<T: DeserializeOwned>(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    method: &str,
    params: Value,
    timeout: Duration,
) -> Result<T, String> {
    ensure_daemon_running(handle, ensured_flag).await?;
    let req_bytes = serde_json::to_vec(&json!({
        "jsonrpc": "2.0",
        "id": 1,
        "method": method,
        "params": params,
    }))
    .map_err(|e| format!("Failed to encode daemon RPC: {e}"))?;
    let mut stdin_payload = req_bytes;
    stdin_payload.push(b'\n');

    let cmd = ensured_flag.command("--rpc")?;
    let out = exec_on_handle_with_stdin(handle, &cmd, &stdin_payload, timeout).await?;
    if out.exit_code != Some(0) {
        return Err(format!("Rust daemon RPC {method} failed"));
    }
    let line = out
        .stdout
        .lines()
        .map(str::trim)
        .find(|l| l.starts_with('{'))
        .unwrap_or(out.stdout.trim());
    if line.is_empty() {
        return Err(format!(
            "Daemon RPC {method} returned empty output: {}",
            out.stderr.trim()
        ));
    }
    let env: DaemonRpcEnvelope<T> =
        serde_json::from_str(line).map_err(|e| format!("Invalid daemon JSON ({method}): {e}"))?;
    if let Some(err) = env.error {
        return Err(err.message);
    }
    env.result
        .ok_or_else(|| format!("Daemon RPC {method} missing result"))
}

pub(crate) fn spawn_event_subscriber(
    handle: Arc<Handle<ClientHandler>>,
    live_cache: Arc<Mutex<DaemonLiveCache>>,
    ensured_flag: Arc<RemoteDaemon>,
    mut cancel_rx: watch::Receiver<bool>,
) {
    tokio::spawn(async move {
        loop {
            if *cancel_rx.borrow() || handle.is_closed() {
                break;
            }
            if ensure_daemon_running(&handle, &ensured_flag).await.is_err() {
                tokio::select! {
                    _ = cancel_rx.changed() => break,
                    _ = tokio::time::sleep(Duration::from_secs(3)) => continue,
                }
            }
            if !ensured_flag
                .retire_started
                .swap(true, std::sync::atomic::Ordering::AcqRel)
            {
                let h = handle.clone();
                let d = ensured_flag.clone();
                let cancel = cancel_rx.clone();
                tokio::spawn(async move {
                    if !*cancel.borrow() && !h.is_closed() {
                        d.retire_old(&h).await;
                    }
                });
            }

            let args = {
                let cache = live_cache.lock();
                let mut a = format!("--subscribe --since {}", cache.latest_seq);
                // Never interpolate arbitrary event data in an SSH exec command.
                if let Some(id) = cache.instance_id.as_deref().filter(|id| valid_instance(id)) {
                    a.push_str(" --instance ");
                    a.push_str(id);
                }
                a
            };
            let Ok(cmd) = ensured_flag.command(&args) else {
                break;
            };
            let Ok(mut channel) = handle.channel_open_session().await else {
                tokio::select! {
                    _ = cancel_rx.changed() => break,
                    _ = tokio::time::sleep(Duration::from_secs(2)) => continue,
                }
            };
            if channel.exec(true, cmd).await.is_err() {
                tokio::select! {
                    _ = cancel_rx.changed() => break,
                    _ = tokio::time::sleep(Duration::from_secs(2)) => continue,
                }
            }

            let mut buf = Vec::new();
            let mut attached = false;
            loop {
                tokio::select! {
                    _ = cancel_rx.changed() => {
                        let _ = channel.eof().await;
                        let _ = channel.close().await;
                        return;
                    }
                    msg = channel.wait() => {
                        match msg {
                            Some(ChannelMsg::Data { data }) => {
                                if !apply_subscription_bytes(&live_cache, &mut attached, &mut buf, &data) { let _=channel.close().await; break; }
                            }
                            Some(ChannelMsg::Eof) | Some(ChannelMsg::Close) | None => break,
                            _ => {}
                        }
                    }
                }
            }

            if *cancel_rx.borrow() || handle.is_closed() {
                break;
            }
            tokio::select! {
                _ = cancel_rx.changed() => break,
                _ = tokio::time::sleep(Duration::from_millis(800)) => {}
            }
        }
    });
}

fn apply_subscription_bytes(
    live_cache: &Mutex<DaemonLiveCache>,
    attached: &mut bool,
    partial: &mut Vec<u8>,
    data: &[u8],
) -> bool {
    // An SSH ChannelMsg boundary can split a UTF-8 code point, even within JSON text.
    for chunk in data.split_inclusive(|byte| *byte == b'\n') {
        if partial.len().saturating_add(chunk.len()) > 4 * 1024 * 1024 {
            return false;
        }
        partial.extend_from_slice(chunk);
        if chunk.last() == Some(&b'\n') {
            if let Ok(line) = std::str::from_utf8(partial) {
                if !apply_subscription_line(live_cache, attached, line.trim()) {
                    return false;
                }
            } else {
                return false;
            }
            partial.clear();
        }
    }
    true
}

fn apply_subscription_line(
    live_cache: &Mutex<DaemonLiveCache>,
    attached: &mut bool,
    line: &str,
) -> bool {
    let Ok(v) = serde_json::from_str::<Value>(line) else {
        return false;
    };
    match v["type"].as_str() {
        Some("attached")
            if !*attached
                && v["version"] == DAEMON_VERSION
                && v["instance_id"].as_str().is_some_and(valid_instance)
                && v["reset_required"].is_boolean() =>
        {
            let Ok(f) = serde_json::from_value::<DaemonAttachedFrame>(v) else {
                return false;
            };
            live_cache.lock().apply_attached(f);
            *attached = true;
            true
        }
        Some("event") if *attached => {
            let Ok(f) = serde_json::from_value::<DaemonEventFrame>(v) else {
                return false;
            };
            if f.seq == 0
                || f.target_id.is_empty()
                || f.snapshot
                    .as_ref()
                    .is_some_and(|s| s.target_id != f.target_id)
                || f.item.as_ref().is_some_and(|i| i.id != f.target_id)
                || f.delta.as_ref().is_some_and(|d| {
                    f.kind != "text_delta"
                        || f.snapshot.is_some()
                        || d.msg_id.is_empty()
                        || !matches!(d.field.as_str(), "text" | "thinking")
                })
            {
                return false;
            }
            live_cache.lock().apply_event(f);
            true
        }
        _ => false,
    }
}

pub(crate) async fn fetch_dashboard(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
) -> Result<AiDashboard, String> {
    if let Some(cached) = live_cache.lock().fresh_dashboard(LIVE_CACHE_MAX_AGE) {
        return Ok(cached);
    }
    let dto: DaemonDashboardDto = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/list_sessions",
        json!({}),
        Duration::from_secs(12),
    )
    .await?;
    let dash = AiDashboard::from(dto);
    let now = Instant::now();
    live_cache.lock().dashboard = Some((now, dash.clone()));
    Ok(dash)
}

/// One direct host RPC for a sensitive decision. No subscription or cached fallback.
pub(crate) async fn direct_chat_snapshot(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    target_id: &str,
) -> Result<AiChatSnapshot, String> {
    let dto: DaemonSnapshotDto = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/get_snapshot",
        json!({ "target_id": target_id }),
        Duration::from_secs(12),
    )
    .await?;
    if dto.target_id != target_id {
        return Err("Daemon snapshot does not match the requested session".to_owned());
    }
    Ok(AiChatSnapshot::from(dto))
}

pub(crate) async fn fetch_chat_snapshot(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
) -> Result<AiChatSnapshot, String> {
    let started = Instant::now();
    let started_epoch = {
        let cache = live_cache.lock();
        if let Some(cached) = cache.fresh_snapshot(target_id, LIVE_CACHE_MAX_AGE) {
            return Ok(cached);
        }
        cache.snapshot_epoch
    };
    let snapshot = direct_chat_snapshot(handle, ensured_flag, target_id).await?;
    live_cache
        .lock()
        .complete_snapshot_rpc(target_id, started, started_epoch, snapshot)
        .ok_or_else(|| "Chat changed while refreshing".to_owned())
}

pub(crate) fn peek_chat_snapshot(
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    after_revision: u64,
) -> Option<AiChatSnapshot> {
    live_cache
        .lock()
        .fresh_snapshot_after(target_id, LIVE_CACHE_MAX_AGE, after_revision)
}

pub(crate) async fn create_session(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    request: LaunchRequest,
) -> Result<AiItem, String> {
    request.validate()?;
    let had_options = !request.session_options.is_empty();
    let dto: DaemonItemDto = match daemon_rpc(
        handle,
        ensured_flag,
        "daemon/create_session",
        json!(request),
        RPC_TIMEOUT,
    )
    .await
    {
        Ok(res) => res,
        Err(e) if had_options && e.contains("unsupported launch field") => {
            let mut fallback = request;
            fallback.session_options.clear();
            daemon_rpc(
                handle,
                ensured_flag,
                "daemon/create_session",
                json!(fallback),
                RPC_TIMEOUT,
            )
            .await?
        }
        Err(e) => return Err(e),
    };
    let item = AiItem::from(dto);
    if item.id.is_empty() {
        return Err("会话缺少 ID".into());
    }
    let now = Instant::now();
    let mut cache = live_cache.lock();
    let dash = cache.dashboard.get_or_insert_with(|| {
        (
            now,
            AiDashboard {
                version: format!("daemon-{DAEMON_VERSION}"),
                running: true,
                workspaces: vec!["TermKite".to_owned()],
                items: Vec::new(),
                note: String::new(),
            },
        )
    });
    dash.0 = now;
    dash.1.items.retain(|i| i.id != item.id);
    dash.1.items.insert(0, item.clone());
    Ok(item)
}

pub(crate) async fn send_input(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    text: &str,
    images: &[String],
) -> Result<(), String> {
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return Ok(());
    }
    let client_msg_id = format!(
        "tk-{}",
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0)
    );
    let started = Instant::now();
    let value: Value = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/send_prompt",
        json!({
            "target_id": target_id,
            "text": trimmed,
            "images":images,
            "client_msg_id": client_msg_id,
        }),
        Duration::from_secs(20),
    )
    .await?;
    if value.get("accepted").and_then(Value::as_bool) == Some(false) {
        let message = value
            .get("message")
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("当前工具没有确认这项设置");
        return Err(message.to_owned());
    }
    live_cache
        .lock()
        .invalidate_snapshot_if_older_than(target_id, started);
    Ok(())
}

pub(crate) async fn cancel_turn(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
) -> Result<(), String> {
    let started = Instant::now();
    let _: Value = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/cancel_turn",
        json!({ "target_id": target_id }),
        Duration::from_secs(8),
    )
    .await?;
    live_cache
        .lock()
        .invalidate_snapshot_if_older_than(target_id, started);
    Ok(())
}

pub(crate) async fn cancel_queued_prompt(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    queued_id: &str,
) -> Result<CancelQueuedPromptResult, String> {
    let started = Instant::now();
    let res: CancelQueuedPromptResult = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/cancel_queued_prompt",
        json!({ "target_id": target_id, "queued_id": queued_id }),
        Duration::from_secs(8),
    )
    .await?;
    live_cache
        .lock()
        .invalidate_snapshot_if_older_than(target_id, started);
    Ok(res)
}

pub(crate) async fn reload_session(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    model: &str,
    permission_mode: &str,
) -> Result<ReloadSessionResult, String> {
    let started = Instant::now();
    let mut params = json!({ "target_id": target_id, "model": model });
    if !permission_mode.is_empty() {
        params["permission_mode"] = json!(permission_mode);
    }
    let res: ReloadSessionResult = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/reload_session",
        params,
        Duration::from_secs(20),
    )
    .await?;
    live_cache
        .lock()
        .invalidate_snapshot_if_older_than(target_id, started);
    Ok(res)
}

pub(crate) async fn kill_item(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
) -> Result<(), String> {
    let _: Value = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/close_session",
        json!({ "target_id": target_id }),
        Duration::from_secs(10),
    )
    .await?;
    let mut cache = live_cache.lock();
    cache.invalidate_snapshot(target_id);
    if let Some((_, dash)) = cache.dashboard.as_mut() {
        dash.items.retain(|i| i.id != target_id);
    }
    Ok(())
}

pub(crate) async fn respond_approval(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    request_id: &str,
    decision: &str,
    message: &str,
) -> Result<ApprovalDecisionResult, String> {
    if target_id.is_empty() || request_id.is_empty() {
        return Err("Missing approval target or request ID".into());
    }
    let started = Instant::now();
    let res: ApprovalDecisionResult = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/respond_permission",
        json!({
            "target_id": target_id,
            "request_id": request_id,
            "decision": decision,
            "message": message,
        }),
        Duration::from_secs(10),
    )
    .await?;
    live_cache
        .lock()
        .invalidate_snapshot_if_older_than(target_id, started);
    Ok(res)
}

pub(crate) async fn list_history(
    handle: &Handle<ClientHandler>,
    ensured_flag: &RemoteDaemon,
    agent_kind: &str,
    cwd: &str,
) -> Result<Vec<HistorySessionItem>, String> {
    let list: DaemonHistoryListDto = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/list_history",
        json!({
            "harness": agent_kind,
            "cwd": cwd,
        }),
        Duration::from_secs(15),
    )
    .await?;
    Ok(list
        .sessions
        .into_iter()
        .map(HistorySessionItem::from)
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn subscribed_thought_survives_ssh_frames_splitting_cjk_and_emoji() {
        let cache = Mutex::new(DaemonLiveCache::default());
        let expected = "中📚";
        let updates = [
            "{\"type\":\"attached\",\"latest_seq\":0,\"version\":1,\"instance_id\":\"0123456789abcdef0123456789abcdef\",\"reset_required\":false}\n".to_owned(),
            format!(
                "{{\"type\":\"event\",\"kind\":\"session_update\",\"seq\":1,\"target_id\":\"agy\",\"snapshot\":{{\"target_id\":\"agy\",\"messages\":[{{\"thinking\":\"{expected}\"}}]}}}}\n"
            ),
        ]
        .concat();
        let middle = updates.find(expected).unwrap();
        let bytes = updates.as_bytes();
        let mut partial = Vec::new();
        let mut attached = false;
        apply_subscription_bytes(&cache, &mut attached, &mut partial, &bytes[..middle + 1]);
        apply_subscription_bytes(
            &cache,
            &mut attached,
            &mut partial,
            &bytes[middle + 1..middle + 5],
        );
        assert_eq!(cache.lock().latest_seq, 0);
        apply_subscription_bytes(&cache, &mut attached, &mut partial, &bytes[middle + 5..]);
        assert!(partial.is_empty());
        let snapshot = cache
            .lock()
            .fresh_snapshot("agy", Duration::from_secs(1))
            .unwrap();
        assert_eq!(snapshot.messages[0].thinking, expected);
    }

    #[test]
    fn subscription_preserves_sleep_and_consult_state_across_deltas() {
        let cache = Mutex::new(DaemonLiveCache::default());
        let mut attached = false;
        let mut apply = |frame: Value| {
            assert!(apply_subscription_line(
                &cache,
                &mut attached,
                &frame.to_string()
            ));
        };
        apply(json!({
            "type":"attached", "version":1, "latest_seq":0, "reset_required":false,
            "instance_id":"0123456789abcdef0123456789abcdef",
            "items":[{"id":"a","sleeping":true},{"id":"b"}]
        }));
        let dash = cache.lock().fresh_dashboard(LIVE_CACHE_MAX_AGE).unwrap();
        assert!(dash.items[0].sleeping);
        assert!(!dash.items[1].sleeping);
        apply(json!({
            "type":"event", "seq":1, "target_id":"a", "kind":"session_update",
            "snapshot":{"target_id":"a","sleeping":true,"can_consult":true,"consult":null}
        }));
        let asleep = peek_chat_snapshot(&cache, "a", 0).unwrap();
        assert!(asleep.sleeping && asleep.can_consult && asleep.consult.is_none());
        let consult = json!({"id":"c","peer_id":"b","status":"waiting"});
        apply(json!({
            "type":"event","seq":2,"target_id":"a","kind":"session_update",
            "item":{"id":"a","sleeping":false},
            "snapshot":{"target_id":"a","sleeping":false,"can_consult":true,
                        "consult":consult,"messages":[{"id":"m","role":"assistant","text":"x"}]}
        }));
        let awake = peek_chat_snapshot(&cache, "a", asleep.cache_revision).unwrap();
        assert!(
            !cache
                .lock()
                .fresh_dashboard(LIVE_CACHE_MAX_AGE)
                .unwrap()
                .items[0]
                .sleeping
        );
        apply(json!({
            "type":"event","seq":3,"target_id":"a","kind":"text_delta",
            "delta":{"msg_id":"m","field":"text","chunk":"y","offset":1}
        }));
        let snapshot = json!(peek_chat_snapshot(&cache, "a", awake.cache_revision).unwrap());
        assert_eq!(snapshot["messages"][0]["text"], "xy");
        assert_eq!(snapshot["consult"], consult);
        assert_eq!(snapshot["can_consult"], true);
        assert_eq!(snapshot["sleeping"], false);
    }

    #[test]
    fn never_accept_legacy_or_absent_health_identity() {
        assert!(health(r#"{"result":{"version":7}}"#).is_err());
        assert!(health("{}").is_err());
        assert!(health(r#"{"result":{"version":1,"implementation":"termkite-rust-preview","instance_id":"0000000000000000000000000000000a"}}"#).is_ok());
        assert!(!valid_instance("'; echo not-allowed; '"));
    }

    #[test]
    fn subscription_applies_valid_text_delta_and_rejects_malformed_frames() {
        let cache = Mutex::new(DaemonLiveCache::default());
        let mut partial = Vec::new();
        let mut attached = false;
        let stream = [
            "{\"type\":\"attached\",\"latest_seq\":0,\"version\":1,\"instance_id\":\"0123456789abcdef0123456789abcdef\",\"reset_required\":false}\n",
            "{\"type\":\"event\",\"kind\":\"session_update\",\"seq\":1,\"target_id\":\"agy\",\"snapshot\":{\"target_id\":\"agy\",\"messages\":[{\"id\":\"m1\",\"role\":\"assistant\",\"text\":\"你好💡\"}]}}\n",
            "{\"type\":\"event\",\"kind\":\"text_delta\",\"seq\":2,\"target_id\":\"agy\",\"delta\":{\"msg_id\":\"m1\",\"field\":\"text\",\"offset\":3,\"chunk\":\"世界\"}}\n",
        ]
        .concat();
        assert!(apply_subscription_bytes(
            &cache,
            &mut attached,
            &mut partial,
            stream.as_bytes()
        ));
        assert_eq!(
            cache
                .lock()
                .fresh_snapshot("agy", Duration::from_secs(1))
                .unwrap()
                .messages[0]
                .text,
            "你好💡世界"
        );
        for bad in [
            r#"{"type":"event","kind":"session_update","seq":3,"target_id":"agy","delta":{"msg_id":"m1","field":"text","offset":5,"chunk":"x"}}"#,
            r#"{"type":"event","kind":"text_delta","seq":3,"target_id":"agy","snapshot":{"target_id":"agy"},"delta":{"msg_id":"m1","field":"text","offset":5,"chunk":"x"}}"#,
            r#"{"type":"event","kind":"text_delta","seq":3,"target_id":"agy","delta":{"msg_id":"","field":"text","offset":5,"chunk":"x"}}"#,
            r#"{"type":"event","kind":"text_delta","seq":3,"target_id":"agy","delta":{"msg_id":"m1","field":"summary","offset":5,"chunk":"x"}}"#,
        ] {
            assert!(
                !apply_subscription_line(&cache, &mut attached, bad),
                "{bad}"
            );
        }
    }
}
