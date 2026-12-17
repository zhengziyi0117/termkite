pub mod probe;
pub mod protocol;

use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use russh::client::Handle;
use russh::ChannelMsg;
use serde::de::DeserializeOwned;
use serde_json::{json, Value};
use tokio::sync::{watch, Mutex as AsyncMutex};

use crate::agent_meta::HistorySessionItem;
use crate::agents::{AiChatSnapshot, AiDashboard, AiItem, ApprovalDecisionResult};
use crate::ssh::{exec_on_handle, exec_on_handle_with_stdin, ClientHandler};

use protocol::{
    DaemonAttachedFrame, DaemonDashboardDto, DaemonEventFrame, DaemonHealth, DaemonHistoryListDto,
    DaemonItemDto, DaemonLiveCache, DaemonRpcEnvelope, DaemonSnapshotDto, LaunchRequest,
};

pub const DAEMON_VERSION: u32 = 6;

fn daemon_bundle() -> Vec<u8> {
    serde_json::to_vec(&json!({
        "__main__.py": include_str!("script.py"),
        "tk_acp.py": include_str!("tk_acp.py"),
        "tk_acp_protocol.py": include_str!("tk_acp_protocol.py"),
        "tk_acp_providers.py": include_str!("tk_acp_providers.py"),
        "tk_claude.py": include_str!("tk_claude.py"),
        "tk_codex.py": include_str!("tk_codex.py"),
        "tk_common.py": include_str!("tk_common.py"),
        "tk_server.py": include_str!("tk_server.py"),
        "tk_session.py": include_str!("tk_session.py"),
    }))
    .expect("daemon sources are UTF-8")
}

const RPC_TIMEOUT: Duration = Duration::from_secs(35);
const LIVE_CACHE_MAX_AGE: Duration = Duration::from_secs(8);

pub(crate) fn daemon_path_prefix() -> &'static str {
    r#"PATH="$PATH:/usr/bin:/usr/local/bin:/opt/homebrew/bin:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.npm-global/bin:$HOME/bin:$HOME/.gemini/antigravity-cli/bin:$HOME/.nix-profile/bin:/run/current-system/sw/bin:/snap/bin""#
}

fn daemon_script_path_expr() -> String {
    format!(r#""$HOME/.cache/termkite/v{DAEMON_VERSION}/daemon.pyz""#)
}

pub(crate) async fn ensure_daemon_running(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
) -> Result<(), String> {
    let mut guard = ensured_flag.lock().await;
    if guard.is_some_and(|ts| ts.elapsed() < Duration::from_secs(20)) {
        // Fast socket check only
        let check_cmd = format!(
            "/bin/sh -c '{} && python3 {} --health >/dev/null 2>&1'",
            daemon_path_prefix(),
            daemon_script_path_expr(),
        );
        if let Ok(out) =
            crate::ssh::exec_on_handle_status(handle, &check_cmd, Duration::from_secs(4)).await
        {
            if out.exit_code == Some(0) {
                return Ok(());
            }
        }
    }

    let inspect_cmd = format!("test -r {}", daemon_script_path_expr());
    let installed =
        crate::ssh::exec_on_handle_status(handle, &inspect_cmd, Duration::from_secs(5)).await?;
    if installed.exit_code != Some(0) {
        let install_cmd = format!(
            "{} && python3 -c {} {}",
            daemon_path_prefix(),
            crate::ssh::shell_quote(include_str!("install.py")),
            daemon_script_path_expr()
        );
        let res = exec_on_handle_with_stdin(
            handle,
            &install_cmd,
            &daemon_bundle(),
            Duration::from_secs(12),
        )
        .await?;
        if let Some(code) = res.exit_code {
            if code != 0 {
                return Err(format!(
                    "Failed to install TermKite daemon (exit {code}): {}",
                    res.stderr.trim()
                ));
            }
        }
    }

    let start_cmd = format!(
        "/bin/sh -c '{} && python3 {} --serve --daemonize'",
        daemon_path_prefix(),
        daemon_script_path_expr(),
    );
    let started =
        crate::ssh::exec_on_handle_status(handle, &start_cmd, Duration::from_secs(8)).await?;
    if let Some(code) = started.exit_code {
        if code != 0 {
            return Err(format!(
                "Failed to start TermKite daemon (exit {code}): {}",
                started.stderr.trim().if_empty(&started.stdout)
            ));
        }
    }

    // Confirm health & version
    let health_cmd = format!(
        "/bin/sh -c '{} && python3 {} --health'",
        daemon_path_prefix(),
        daemon_script_path_expr(),
    );
    let out = exec_on_handle(handle, &health_cmd, Duration::from_secs(5)).await?;
    let env: DaemonRpcEnvelope<DaemonHealth> =
        serde_json::from_str(out.trim()).map_err(|e| format!("Daemon health parse failed: {e}"))?;
    if let Some(err) = env.error {
        return Err(format!("Daemon health error: {}", err.message));
    }
    if let Some(health) = env.result {
        if health.version != DAEMON_VERSION {
            return Err(format!(
                "Daemon version mismatch: expected {}, got {}",
                DAEMON_VERSION, health.version
            ));
        }
    }
    *guard = Some(Instant::now());
    Ok(())
}

trait StrExt {
    fn if_empty<'a>(&'a self, fallback: &'a str) -> &'a str;
}

impl StrExt for str {
    fn if_empty<'a>(&'a self, fallback: &'a str) -> &'a str {
        if self.trim().is_empty() {
            fallback
        } else {
            self
        }
    }
}

pub(crate) async fn daemon_rpc<T: DeserializeOwned>(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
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

    let cmd = format!(
        "/bin/sh -c '{} && python3 {} --rpc'",
        daemon_path_prefix(),
        daemon_script_path_expr(),
    );
    let out = exec_on_handle_with_stdin(handle, &cmd, &stdin_payload, timeout).await?;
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
    ensured_flag: Arc<AsyncMutex<Option<Instant>>>,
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

            let since_seq = live_cache.lock().latest_seq;
            let cmd = format!(
                "/bin/sh -c '{} && exec python3 {} --subscribe --since {}'",
                daemon_path_prefix(),
                daemon_script_path_expr(),
                since_seq,
            );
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
                                apply_subscription_bytes(&live_cache, &mut buf, &data);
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
    partial: &mut Vec<u8>,
    data: &[u8],
) {
    // An SSH ChannelMsg boundary can split a UTF-8 code point, even within JSON text.
    for chunk in data.split_inclusive(|byte| *byte == b'\n') {
        partial.extend_from_slice(chunk);
        if chunk.last() == Some(&b'\n') {
            if let Ok(line) = std::str::from_utf8(partial) {
                apply_subscription_line(live_cache, line.trim());
            }
            partial.clear();
        }
    }
}

fn apply_subscription_line(live_cache: &Mutex<DaemonLiveCache>, line: &str) {
    let Ok(val) = serde_json::from_str::<Value>(line) else {
        return;
    };
    let kind = val.get("type").and_then(Value::as_str).unwrap_or_default();
    if kind == "attached" {
        if let Ok(frame) = serde_json::from_value::<DaemonAttachedFrame>(val) {
            live_cache.lock().apply_attached(frame);
        }
    } else if kind == "event" {
        if let Ok(frame) = serde_json::from_value::<DaemonEventFrame>(val) {
            live_cache.lock().apply_event(frame);
        }
    }
}

pub(crate) async fn fetch_dashboard(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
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

pub(crate) async fn fetch_chat_snapshot(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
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
    live_cache
        .lock()
        .complete_snapshot_rpc(target_id, started, started_epoch, AiChatSnapshot::from(dto))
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
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    request: LaunchRequest,
) -> Result<AiItem, String> {
    if !matches!(
        request.harness.as_str(),
        "agy" | "claude" | "codex" | "cursor"
    ) && !crate::agents::Agent::is_acp_provider(&request.harness)
    {
        return Err("不支持该 AI 客户端".into());
    }
    let dto: DaemonItemDto = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/create_session",
        json!(request),
        RPC_TIMEOUT,
    )
    .await?;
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
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    text: &str,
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
    let value: Value = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/send_prompt",
        json!({
            "target_id": target_id,
            "text": trimmed,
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
    live_cache.lock().invalidate_snapshot(target_id);
    Ok(())
}

pub(crate) async fn cancel_turn(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
) -> Result<(), String> {
    let _: Value = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/cancel_turn",
        json!({ "target_id": target_id }),
        Duration::from_secs(8),
    )
    .await?;
    live_cache.lock().invalidate_snapshot(target_id);
    Ok(())
}

pub(crate) async fn kill_item(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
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
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    request_id: &str,
    decision: &str,
    message: &str,
) -> Result<ApprovalDecisionResult, String> {
    let res: ApprovalDecisionResult = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/respond_permission",
        json!({
            "request_id": request_id,
            "decision": decision,
            "message": message,
        }),
        Duration::from_secs(10),
    )
    .await?;
    live_cache.lock().invalidate_all_snapshots();
    Ok(res)
}

pub(crate) async fn list_history(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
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
            "{\"type\":\"attached\",\"latest_seq\":0}\n".to_owned(),
            format!(
                "{{\"type\":\"event\",\"kind\":\"session_update\",\"seq\":1,\"target_id\":\"agy\",\"snapshot\":{{\"target_id\":\"agy\",\"messages\":[{{\"thinking\":\"{expected}\"}}]}}}}\n"
            ),
        ]
        .concat();
        let middle = updates.find(expected).unwrap();
        let bytes = updates.as_bytes();
        let mut partial = Vec::new();
        apply_subscription_bytes(&cache, &mut partial, &bytes[..middle + 1]);
        apply_subscription_bytes(&cache, &mut partial, &bytes[middle + 1..middle + 5]);
        assert_eq!(cache.lock().latest_seq, 0);
        apply_subscription_bytes(&cache, &mut partial, &bytes[middle + 5..]);
        assert!(partial.is_empty());
        let snapshot = cache.lock().fresh_snapshot("agy", Duration::from_secs(1)).unwrap();
        assert_eq!(snapshot.messages[0].thinking, expected);
    }

    #[test]
    fn embedded_daemon_includes_all_modules_and_matches_runtime_version() {
        let bundle: Value = serde_json::from_slice(&daemon_bundle()).unwrap();
        assert!(bundle["__main__.py"].is_string());
        assert!(bundle["tk_common.py"]
            .as_str()
            .unwrap()
            .lines()
            .any(|line| line == format!("DAEMON_VERSION = {DAEMON_VERSION}")));
        for file in std::fs::read_dir(concat!(env!("CARGO_MANIFEST_DIR"), "/src/daemon")).unwrap() {
            let name = file.unwrap().file_name();
            let name = name.to_string_lossy();
            if name.starts_with("tk_") && name.ends_with(".py") {
                assert!(bundle[name.as_ref()].is_string(), "Missing module: {name}");
            }
        }
    }
}
