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
use crate::agents::HerdrChatSnapshot;
use crate::approval_bridge::ApprovalDecisionResult;
use crate::herdr_client::{HerdrDashboard, HerdrItem, HerdrOutput};
use crate::ssh::{exec_on_handle, exec_on_handle_with_stdin, ClientHandler};

use protocol::{
    parse_launch_command, DaemonAttachedFrame, DaemonDashboardDto, DaemonEventFrame, DaemonHealth,
    DaemonHistoryListDto, DaemonItemDto, DaemonLiveCache, DaemonRpcEnvelope, DaemonSnapshotDto,
};

pub const DAEMON_VERSION: u32 = 1;
pub const DAEMON_SCRIPT: &str = include_str!("script.py");

const RPC_TIMEOUT: Duration = Duration::from_secs(35);
const LIVE_CACHE_MAX_AGE: Duration = Duration::from_secs(8);

fn daemon_path_prefix() -> &'static str {
    r#"PATH="$PATH:/usr/bin:/usr/local/bin:/opt/homebrew/bin:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.npm-global/bin:$HOME/bin:/snap/bin""#
}

fn daemon_script_path_expr() -> &'static str {
    r#""$HOME/.cache/termkite/termkite_daemon.py""#
}

pub(crate) async fn ensure_daemon_running(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
) -> Result<(), String> {
    let mut guard = ensured_flag.lock().await;
    if guard.is_some_and(|ts| ts.elapsed() < Duration::from_secs(20)) {
        // Fast socket check only
        let check_cmd = format!(
            "/bin/sh -c '{} && [ -S \"$HOME/.cache/termkite/daemon.sock\" ] && python3 {} --health >/dev/null 2>&1'",
            daemon_path_prefix(),
            daemon_script_path_expr(),
        );
        if let Ok(out) = crate::ssh::exec_on_handle_status(handle, &check_cmd, Duration::from_secs(4)).await {
            if out.exit_code == Some(0) {
                return Ok(());
            }
        }
    }

    let inspect_cmd = format!(
        "/bin/sh -c 's={}; v=0; if [ -r \"$s\" ]; then v=$(sed -n \"s/^# TERMKITE_DAEMON_VERSION=//p\" \"$s\" | head -n 1); fi; printf \"VER=%s\\n\" \"${{v:-0}}\"'",
        daemon_script_path_expr()
    );
    let installed_ver: u32 = exec_on_handle(handle, &inspect_cmd, Duration::from_secs(5))
        .await
        .ok()
        .and_then(|out| {
            out.lines()
                .find_map(|l| l.trim().strip_prefix("VER="))
                .and_then(|v| v.trim().parse::<u32>().ok())
        })
        .unwrap_or(0);

    if installed_ver != DAEMON_VERSION {
        // Best-effort graceful shutdown of older daemon before overwriting
        if installed_ver > 0 {
            let stop_req = br#"{"jsonrpc":"2.0","id":1,"method":"daemon/shutdown","params":{}}"#;
            let stop_cmd = format!(
                "/bin/sh -c '{} && [ -S \"$HOME/.cache/termkite/daemon.sock\" ] && python3 {} --rpc >/dev/null 2>&1 || true'",
                daemon_path_prefix(),
                daemon_script_path_expr(),
            );
            let _ = exec_on_handle_with_stdin(handle, &stop_cmd, stop_req, Duration::from_secs(3)).await;
        }

        let install_cmd = concat!(
            r#"/bin/sh -c 'set -eu; "#,
            r#"mkdir -p "$HOME/.cache/termkite" && chmod 700 "$HOME/.cache/termkite" && "#,
            r#"umask 077 && tmp="$HOME/.cache/termkite/termkite_daemon.py.tmp.$$" && "#,
            r#"cat > "$tmp" && chmod 700 "$tmp" && mv -f "$tmp" "$HOME/.cache/termkite/termkite_daemon.py"'"#
        );
        let res = exec_on_handle_with_stdin(
            handle,
            install_cmd,
            DAEMON_SCRIPT.as_bytes(),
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
    let started = crate::ssh::exec_on_handle_status(handle, &start_cmd, Duration::from_secs(8)).await?;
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

            let mut buf = String::new();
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
                                buf.push_str(&String::from_utf8_lossy(&data));
                                while let Some(pos) = buf.find('\n') {
                                    let line = buf[..pos].trim().to_owned();
                                    buf.drain(..=pos);
                                    if line.is_empty() {
                                        continue;
                                    }
                                    apply_subscription_line(&live_cache, &line);
                                }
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
) -> Result<HerdrDashboard, String> {
    if let Some(cached) = live_cache.lock().fresh_dashboard(LIVE_CACHE_MAX_AGE) {
        return Ok(cached);
    }
    let dto: DaemonDashboardDto =
        daemon_rpc(handle, ensured_flag, "daemon/list_sessions", json!({}), Duration::from_secs(12))
            .await?;
    let dash = HerdrDashboard::from(dto);
    let now = Instant::now();
    live_cache.lock().dashboard = Some((now, dash.clone()));
    Ok(dash)
}

pub(crate) async fn fetch_chat_snapshot(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
) -> Result<HerdrChatSnapshot, String> {
    if let Some(cached) = live_cache.lock().fresh_snapshot(target_id, LIVE_CACHE_MAX_AGE) {
        return Ok(cached);
    }
    let dto: DaemonSnapshotDto = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/get_snapshot",
        json!({ "target_id": target_id }),
        Duration::from_secs(12),
    )
    .await?;
    let snap = HerdrChatSnapshot::from(dto);
    live_cache
        .lock()
        .snapshots
        .insert(target_id.to_owned(), (Instant::now(), snap.clone()));
    Ok(snap)
}

pub(crate) async fn create_session(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    name: &str,
    command: &str,
    cwd: &str,
) -> Result<String, String> {
    let spec = parse_launch_command(name, command);
    let dto: DaemonItemDto = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/create_session",
        json!({
            "harness": spec.harness,
            "permission_mode": spec.permission_mode,
            "model": spec.model,
            "resume_session_id": spec.resume_session_id,
            "continue_last": spec.continue_last,
            "name": name,
            "title": name,
            "command": command,
            "cwd": cwd,
        }),
        RPC_TIMEOUT,
    )
    .await?;
    let item = HerdrItem::from(dto);
    let created_id = item.id.clone();
    let now = Instant::now();
    let mut cache = live_cache.lock();
    let dash = cache.dashboard.get_or_insert_with(|| {
        (
            now,
            HerdrDashboard {
                version: format!("daemon-{DAEMON_VERSION}"),
                running: true,
                workspaces: vec!["Direct ACP".to_owned()],
                items: Vec::new(),
                note: String::new(),
            },
        )
    });
    dash.0 = now;
    dash.1.items.retain(|i| i.id != created_id);
    dash.1.items.insert(0, item);
    Ok(created_id)
}

pub(crate) async fn send_input(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    text: &str,
    submit: bool,
) -> Result<(), String> {
    if !submit {
        return Ok(());
    }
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
    let _: Value = daemon_rpc(
        handle,
        ensured_flag,
        "daemon/send_prompt",
        json!({
            "target_id": target_id,
            "text": trimmed,
            "client_msg_id": client_msg_id,
        }),
        Duration::from_secs(15),
    )
    .await?;
    live_cache.lock().snapshots.remove(target_id);
    Ok(())
}

pub(crate) async fn send_keys(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
    keys: &[String],
) -> Result<(), String> {
    let wants_cancel = keys
        .iter()
        .any(|k| matches!(k.as_str(), "C-c" | "SIGINT" | "Escape" | "Esc"));
    if wants_cancel {
        let _: Value = daemon_rpc(
            handle,
            ensured_flag,
            "daemon/cancel_turn",
            json!({ "target_id": target_id }),
            Duration::from_secs(8),
        )
        .await?;
        live_cache.lock().snapshots.remove(target_id);
    }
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
    cache.snapshots.remove(target_id);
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
    live_cache.lock().snapshots.clear();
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

pub(crate) async fn read_output(
    handle: &Handle<ClientHandler>,
    ensured_flag: &AsyncMutex<Option<Instant>>,
    live_cache: &Mutex<DaemonLiveCache>,
    target_id: &str,
) -> Result<HerdrOutput, String> {
    let snap = fetch_chat_snapshot(handle, ensured_flag, live_cache, target_id).await?;
    let plain_text = snap
        .messages
        .iter()
        .rev()
        .find(|m| !m.text.is_empty())
        .map(|m| m.text.clone())
        .unwrap_or(snap.raw_tail);
    Ok(HerdrOutput {
        id: target_id.to_owned(),
        plain_text,
        complete: snap.status != "working",
    })
}

pub(crate) fn is_daemon_request_id(request_id: &str) -> bool {
    request_id.starts_with("acp:")
        || request_id.starts_with("codex:")
        || request_id.starts_with("claude:")
}
