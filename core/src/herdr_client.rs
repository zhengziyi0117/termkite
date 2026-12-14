use std::collections::{BTreeMap, HashMap};
use std::time::Duration;

use russh::client::Handle;
use serde::Serialize;
use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt, BufReader};

use crate::herdr::{shell_quote, HerdrProbeResult};
use crate::ssh::{exec_on_handle, exec_on_handle_status, ClientHandler};

#[derive(Debug, Clone, PartialEq, Eq)]
enum RpcFailure {
    /// Failed before transmitting the request (e.g. streamlocal forwarding blocked / no socket).
    TransportBeforeSend(String),
    /// Server explicitly responded that this method/target is not supported by this RPC.
    UnsupportedMethod(String),
    /// Server explicitly rejected the request without executing it.
    ServerRejected(String),
    /// Request was transmitted (or partially transmitted) and then timed out / EOF'd;
    /// remote state is unknown and must NOT be blindly re-dispatched.
    AmbiguousAfterSend(String),
}

impl RpcFailure {
    fn into_user_error(self) -> String {
        match self {
            RpcFailure::TransportBeforeSend(m)
            | RpcFailure::UnsupportedMethod(m)
            | RpcFailure::ServerRejected(m) => m,
            RpcFailure::AmbiguousAfterSend(m) => format!("SEND_AMBIGUOUS:{m}"),
        }
    }

    fn can_fallback_to_cli(&self) -> bool {
        matches!(self, RpcFailure::TransportBeforeSend(_))
    }

    fn can_fallback_to_pane_send(&self) -> bool {
        matches!(self, RpcFailure::UnsupportedMethod(_))
    }
}

fn classify_rpc_error_response(
    code_num: Option<i64>,
    code_str: Option<&str>,
    message: &str,
) -> RpcFailure {
    let lower_msg = message.to_ascii_lowercase();
    let lower_code = code_str.unwrap_or_default().to_ascii_lowercase();
    if code_num == Some(-32601)
        || matches!(
            lower_code.as_str(),
            "agent_not_found" | "method_not_found" | "unsupported" | "unsupported_method"
        )
        || (lower_code == "invalid_request" && lower_msg.contains("unknown variant"))
        || lower_msg.contains("method not found")
        || lower_msg.contains("unknown method")
        || lower_msg.contains("unknown variant")
        || lower_msg.contains("unsupported method")
        || lower_msg.contains("not an agent")
        || (lower_msg.contains("agent target") && lower_msg.contains("not found"))
    {
        RpcFailure::UnsupportedMethod(message.to_owned())
    } else {
        RpcFailure::ServerRejected(message.to_owned())
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct HerdrItem {
    pub id: String,
    pub name: String,
    pub title: String,
    pub workspace: String,
    pub command: String,
    pub cwd: String,
    pub pid: Option<u32>,
    pub is_agent: bool,
    pub agent_kind: String,
    /// "working" | "waiting" | "done" | "idle" | "exited"
    pub status: String,
    pub status_message: String,
    pub progress: Option<u8>,
    pub exit_code: Option<i32>,
    pub created_ms: u64,
    #[serde(default)]
    pub labels: BTreeMap<String, String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct HerdrDashboard {
    pub version: String,
    pub running: bool,
    pub workspaces: Vec<String>,
    pub items: Vec<HerdrItem>,
    pub note: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct HerdrOutput {
    pub id: String,
    pub plain_text: String,
    pub complete: bool,
}

const RPC_TIMEOUT: Duration = Duration::from_secs(10);

fn is_herdr_server(probe: &HerdrProbeResult) -> bool {
    probe.backend == "herdr" || probe.binary_path.ends_with("/herdr") || probe.binary_path == "herdr"
}

fn herdr_bin(probe: &HerdrProbeResult) -> &str {
    if probe.binary_path.is_empty() {
        "herdr"
    } else {
        &probe.binary_path
    }
}

pub async fn fetch_dashboard(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
) -> Result<HerdrDashboard, String> {
    if !probe.installed {
        return Ok(HerdrDashboard {
            version: String::new(),
            running: false,
            workspaces: Vec::new(),
            items: Vec::new(),
            note: "当前主机尚未安装 Herdr (herdr / hc)。".to_owned(),
        });
    }

    if is_herdr_server(probe) {
        return fetch_herdr_server_dashboard(handle, probe).await;
    }

    fetch_core_dashboard(handle, probe).await
}

async fn fetch_herdr_server_dashboard(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
) -> Result<HerdrDashboard, String> {
    let result = match herdr_server_rpc(handle, probe, "session.snapshot", json!({})).await {
        Ok(v) => Ok(v),
        Err(sock_err) => {
            // Fallback to `herdr api snapshot` CLI when streamlocal forwarding is blocked.
            let cmd = format!("{} api snapshot", shell_quote(herdr_bin(probe)));
            match exec_on_handle(handle, &cmd, RPC_TIMEOUT).await {
                Ok(out) => serde_json::from_str::<Value>(out.trim())
                    .map_err(|e| format!("Invalid herdr snapshot JSON: {e}"))
                    .and_then(|v| {
                        if let Some(err) = v.get("error") {
                            Err(err
                                .get("message")
                                .and_then(Value::as_str)
                                .unwrap_or("herdr snapshot error")
                                .to_owned())
                        } else {
                            Ok(v.get("result").cloned().unwrap_or(v))
                        }
                    }),
                Err(_) => Err(sock_err),
            }
        }
    };

    let value = match result {
        Ok(v) => v,
        Err(err) => {
            return Ok(HerdrDashboard {
                version: probe.version.clone(),
                running: false,
                workspaces: Vec::new(),
                items: Vec::new(),
                note: format!("Herdr 服务未运行或连接失败：{err}"),
            });
        }
    };

    Ok(parse_herdr_server_snapshot(&value, &probe.version))
}

pub fn parse_herdr_server_snapshot(result_val: &Value, fallback_version: &str) -> HerdrDashboard {
    let snapshot = result_val.get("snapshot").unwrap_or(result_val);
    let version = snapshot
        .get("version")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(|v| format!("herdr {v}"))
        .unwrap_or_else(|| fallback_version.to_owned());

    let mut ws_labels: HashMap<String, String> = HashMap::new();
    let mut workspaces: Vec<String> = Vec::new();
    if let Some(ws_arr) = snapshot.get("workspaces").and_then(Value::as_array) {
        for ws in ws_arr {
            let ws_id = ws
                .get("workspace_id")
                .and_then(Value::as_str)
                .unwrap_or_default();
            let label = ws
                .get("label")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .unwrap_or(ws_id)
                .to_owned();
            if !ws_id.is_empty() {
                ws_labels.insert(ws_id.to_owned(), label.clone());
            }
            if !label.is_empty() && !workspaces.contains(&label) {
                workspaces.push(label);
            }
        }
    }

    let mut items: Vec<HerdrItem> = Vec::new();
    let panes = snapshot
        .get("panes")
        .and_then(Value::as_array)
        .or_else(|| snapshot.get("agents").and_then(Value::as_array));

    if let Some(pane_arr) = panes {
        for (idx, p) in pane_arr.iter().enumerate() {
            if let Some(item) = parse_herdr_pane(p, &ws_labels, idx) {
                if !workspaces.contains(&item.workspace) {
                    workspaces.push(item.workspace.clone());
                }
                items.push(item);
            }
        }
    }

    sort_herdr_items(&mut items);

    HerdrDashboard {
        version,
        running: true,
        workspaces,
        items,
        note: String::new(),
    }
}

fn parse_herdr_pane(
    p: &Value,
    ws_labels: &HashMap<String, String>,
    idx: usize,
) -> Option<HerdrItem> {
    let id = p.get("pane_id").and_then(Value::as_str)?.to_owned();
    if id.is_empty() {
        return None;
    }

    let fg_cwd = p
        .get("foreground_cwd")
        .and_then(Value::as_str)
        .unwrap_or_default();
    let cwd = if !fg_cwd.is_empty() {
        fg_cwd.to_owned()
    } else {
        p.get("cwd")
            .and_then(Value::as_str)
            .unwrap_or_default()
            .to_owned()
    };

    let ws_id = p
        .get("workspace_id")
        .and_then(Value::as_str)
        .unwrap_or_default();
    let workspace = ws_labels
        .get(ws_id)
        .cloned()
        .unwrap_or_else(|| folder_label(&cwd));

    let raw_agent = p
        .get("display_agent")
        .or_else(|| p.get("agent"))
        .and_then(Value::as_str)
        .unwrap_or_default();
    let agent_name = p
        .get("agent_name")
        .or_else(|| p.get("name"))
        .and_then(Value::as_str)
        .unwrap_or_default();
    let term_title = p
        .get("terminal_title_stripped")
        .or_else(|| p.get("terminal_title"))
        .and_then(Value::as_str)
        .unwrap_or_default();

    let mut labels = BTreeMap::new();
    if !ws_id.is_empty() {
        labels.insert("herdr.workspace_id".to_owned(), ws_id.to_owned());
    }
    if let Some(tab_id) = p.get("tab_id").and_then(Value::as_str) {
        labels.insert("herdr.tab_id".to_owned(), tab_id.to_owned());
    }

    let mut session_agent = String::new();
    if let Some(sess) = p.get("agent_session").and_then(Value::as_object) {
        if let Some(a) = sess.get("agent").and_then(Value::as_str) {
            session_agent = a.to_owned();
            labels.insert("herdr.transcript.agent".to_owned(), a.to_owned());
        }
        if let Some(k) = sess.get("kind").and_then(Value::as_str) {
            labels.insert("herdr.transcript.kind".to_owned(), k.to_owned());
        }
        if let Some(v) = sess.get("value").and_then(Value::as_str) {
            labels.insert("herdr.transcript.value".to_owned(), v.to_owned());
        }
        if let Some(src) = sess.get("source").and_then(Value::as_str) {
            labels.insert("herdr.transcript.source".to_owned(), src.to_owned());
        }
    }

    let agent_kind = detect_agent_kind(&session_agent, raw_agent, term_title, &[]);
    let is_agent = !agent_kind.is_empty();

    let raw_status = p
        .get("agent_status")
        .and_then(Value::as_str)
        .unwrap_or("idle");
    let status = normalize_status(raw_status, false);

    let custom_title = p
        .get("custom_name")
        .or_else(|| p.get("title"))
        .and_then(Value::as_str)
        .unwrap_or_default();

    let title = if !custom_title.is_empty() {
        custom_title.to_owned()
    } else if !agent_name.is_empty() {
        format!("{agent_name} · {workspace}")
    } else if is_agent {
        format!("{agent_kind} · {workspace}")
    } else if !term_title.is_empty() {
        term_title.to_owned()
    } else {
        format!("{workspace} ({id})")
    };

    let name = if !agent_name.is_empty() {
        agent_name.to_owned()
    } else {
        id.clone()
    };

    let command = if !term_title.is_empty() {
        term_title.to_owned()
    } else if !raw_agent.is_empty() {
        raw_agent.to_owned()
    } else {
        "shell".to_owned()
    };

    let status_message = p
        .get("metadata")
        .and_then(|m| m.get("status_text"))
        .and_then(Value::as_str)
        .unwrap_or_default()
        .to_owned();

    // Preserve focused pane ordering slightly via synthetic timestamp if no created_ms exists.
    let focused_bonus = if p.get("focused").and_then(Value::as_bool) == Some(true) {
        10_000u64
    } else {
        0u64
    };
    let seq = p
        .get("state_change_seq")
        .and_then(Value::as_u64)
        .unwrap_or(0);

    Some(HerdrItem {
        id,
        name,
        title,
        workspace,
        command,
        cwd,
        pid: p.get("pid").and_then(Value::as_u64).map(|v| v as u32),
        is_agent,
        agent_kind,
        status,
        status_message,
        progress: None,
        exit_code: None,
        created_ms: focused_bonus + seq + (1000u64.saturating_sub(idx as u64)),
        labels,
    })
}

async fn fetch_core_dashboard(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
) -> Result<HerdrDashboard, String> {
    let result = core_rpc(handle, probe, "terminal.list", json!({ "all": true })).await;
    let value = match result {
        Ok(v) => v,
        Err(err) => {
            return Ok(HerdrDashboard {
                version: probe.version.clone(),
                running: false,
                workspaces: Vec::new(),
                items: Vec::new(),
                note: format!("Herdr Core 未运行或连接失败：{err}"),
            });
        }
    };

    let mut items = Vec::new();
    let mut workspaces = Vec::new();

    if let Some(terminals) = value.get("terminals").and_then(Value::as_array) {
        for t in terminals {
            let Some(item) = parse_terminal_item(t) else {
                continue;
            };
            if !workspaces.contains(&item.workspace) {
                workspaces.push(item.workspace.clone());
            }
            items.push(item);
        }
    }

    sort_herdr_items(&mut items);

    Ok(HerdrDashboard {
        version: probe.version.clone(),
        running: true,
        workspaces,
        items,
        note: String::new(),
    })
}

fn sort_herdr_items(items: &mut [HerdrItem]) {
    items.sort_by_key(|item| {
        let priority = match item.status.as_str() {
            "waiting" => 0,
            "working" => 1,
            "done" => 2,
            "idle" => 3,
            _ => 4,
        };
        (priority, !item.is_agent, std::cmp::Reverse(item.created_ms))
    });
}

pub async fn get_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
) -> Result<Option<HerdrItem>, String> {
    if is_herdr_server(probe) {
        let dash = fetch_herdr_server_dashboard(handle, probe).await?;
        return Ok(dash.items.into_iter().find(|i| i.id == target_id));
    }
    let val = core_rpc(handle, probe, "terminal.get", json!({ "terminal": target_id })).await?;
    Ok(parse_terminal_item(&val))
}

pub async fn read_output(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    lines: u32,
) -> Result<HerdrOutput, String> {
    let lines = lines.clamp(20, 1000);
    if is_herdr_server(probe) {
        let rpc_res = herdr_server_rpc(
            handle,
            probe,
            "pane.read",
            json!({
                "pane_id": target_id,
                "source": "recent",
                "lines": lines,
                "format": "text",
                "strip_ansi": true
            }),
        )
        .await;

        if let Ok(res) = rpc_res {
            let read_obj = res.get("read").unwrap_or(&res);
            let raw = read_obj
                .get("text")
                .and_then(Value::as_str)
                .unwrap_or_default();
            let truncated = read_obj
                .get("truncated")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            return Ok(HerdrOutput {
                id: target_id.to_owned(),
                plain_text: strip_ansi(raw),
                complete: !truncated,
            });
        }

        // Fallback to CLI `herdr pane read`
        let cmd = format!(
            "{} pane read --source recent --lines {} --format text {}",
            shell_quote(herdr_bin(probe)),
            lines,
            shell_quote(target_id)
        );
        let raw = exec_on_handle(handle, &cmd, RPC_TIMEOUT).await?;
        return Ok(HerdrOutput {
            id: target_id.to_owned(),
            plain_text: strip_ansi(&raw),
            complete: true,
        });
    }

    let res = core_rpc(
        handle,
        probe,
        "terminal.read",
        json!({ "terminal": target_id, "lines": lines }),
    )
    .await?;
    let raw = res
        .get("text")
        .and_then(Value::as_str)
        .unwrap_or_default()
        .to_owned();
    let complete = res.get("complete").and_then(Value::as_bool).unwrap_or(true);
    Ok(HerdrOutput {
        id: target_id.to_owned(),
        plain_text: strip_ansi(&raw),
        complete,
    })
}

async fn exec_cli_checked(
    handle: &Handle<ClientHandler>,
    cmd: &str,
    label: &str,
) -> Result<String, String> {
    match exec_on_handle_status(handle, cmd, RPC_TIMEOUT).await {
        Ok(out) => match out.exit_code {
            Some(0) => Ok(out.stdout),
            Some(code) => {
                let detail = out.stderr.trim();
                if detail.is_empty() {
                    Err(format!("{label} exited with code {code}"))
                } else {
                    Err(format!("{label} failed (exit {code}): {detail}"))
                }
            }
            None => Err(format!(
                "SEND_AMBIGUOUS:{label} closed without exit status"
            )),
        },
        Err(e) if e.contains("timed out") => Err(format!("SEND_AMBIGUOUS:{label} timed out")),
        Err(e) => Err(e),
    }
}

pub async fn send_input(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    text: &str,
    submit: bool,
) -> Result<(), String> {
    if is_herdr_server(probe) {
        if submit && !text.is_empty() {
            // 1. Prefer `agent.prompt` (honors bracketed-paste & ordered Enter for AI CLIs).
            match herdr_server_rpc_typed(
                handle,
                probe,
                "agent.prompt",
                json!({ "target": target_id, "text": text }),
            )
            .await
            {
                Ok(_) => return Ok(()),
                Err(err) if err.can_fallback_to_pane_send() => {
                    // Explicitly unsupported by this target/method; safe to use pane.send_text + Enter.
                    herdr_server_rpc_typed(
                        handle,
                        probe,
                        "pane.send_text",
                        json!({ "pane_id": target_id, "text": text }),
                    )
                    .await
                    .map_err(RpcFailure::into_user_error)?;
                    tokio::time::sleep(Duration::from_millis(150)).await;
                    herdr_server_rpc_typed(
                        handle,
                        probe,
                        "pane.send_keys",
                        json!({ "pane_id": target_id, "keys": ["enter"] }),
                    )
                    .await
                    .map_err(RpcFailure::into_user_error)?;
                    return Ok(());
                }
                Err(err) if err.can_fallback_to_cli() => {
                    // Socket forwarding unavailable before sending anything; safe to execute CLI once.
                    let bin = shell_quote(herdr_bin(probe));
                    let tgt = shell_quote(target_id);
                    let txt = shell_quote(text);
                    // Only run pane send-text fallback when `herdr agent prompt` exits non-zero
                    // due to unsupported target; check final exit code strictly.
                    let cmd = format!(
                        "{bin} agent prompt {tgt} {txt} || ({bin} pane send-text {tgt} {txt} && sleep 0.15 && {bin} pane send-keys {tgt} enter)"
                    );
                    exec_cli_checked(handle, &cmd, "herdr prompt").await?;
                    return Ok(());
                }
                Err(err) => {
                    // ServerRejected or AmbiguousAfterSend: NEVER double-submit via another path.
                    return Err(err.into_user_error());
                }
            }
        }

        if !text.is_empty() {
            match herdr_server_rpc_typed(
                handle,
                probe,
                "pane.send_text",
                json!({ "pane_id": target_id, "text": text }),
            )
            .await
            {
                Ok(_) => {}
                Err(err) if err.can_fallback_to_cli() => {
                    let cmd = format!(
                        "{} pane send-text {} {}",
                        shell_quote(herdr_bin(probe)),
                        shell_quote(target_id),
                        shell_quote(text)
                    );
                    exec_cli_checked(handle, &cmd, "herdr pane send-text").await?;
                }
                Err(err) => return Err(err.into_user_error()),
            }
        }
        if submit {
            send_keys(handle, probe, target_id, &["enter".to_owned()]).await?;
        }
        return Ok(());
    }

    if !text.is_empty() {
        core_rpc(
            handle,
            probe,
            "terminal.send",
            json!({ "terminal": target_id, "text": text, "force": true }),
        )
        .await
        .map_err(|e| if e.contains("timed out") { format!("SEND_AMBIGUOUS:{e}") } else { e })?;
        if submit {
            tokio::time::sleep(Duration::from_millis(150)).await;
        }
    }
    if submit {
        core_rpc(
            handle,
            probe,
            "terminal.keys",
            json!({ "terminal": target_id, "keys": ["Enter"] }),
        )
        .await
        .map_err(|e| if e.contains("timed out") { format!("SEND_AMBIGUOUS:{e}") } else { e })?;
    }
    Ok(())
}

pub async fn send_keys(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    keys: &[String],
) -> Result<(), String> {
    if keys.is_empty() {
        return Ok(());
    }
    if is_herdr_server(probe) {
        let mapped: Vec<String> = keys.iter().map(|k| map_herdr_key(k)).collect();
        match herdr_server_rpc_typed(
            handle,
            probe,
            "pane.send_keys",
            json!({ "pane_id": target_id, "keys": mapped }),
        )
        .await
        {
            Ok(_) => return Ok(()),
            Err(err) if err.can_fallback_to_cli() => {
                let quoted_keys = mapped
                    .iter()
                    .map(|k| shell_quote(k))
                    .collect::<Vec<_>>()
                    .join(" ");
                let cmd = format!(
                    "{} pane send-keys {} {}",
                    shell_quote(herdr_bin(probe)),
                    shell_quote(target_id),
                    quoted_keys
                );
                exec_cli_checked(handle, &cmd, "herdr pane send-keys").await?;
                return Ok(());
            }
            Err(err) => return Err(err.into_user_error()),
        }
    }

    if keys.len() == 1 && (keys[0] == "C-c" || keys[0].eq_ignore_ascii_case("ctrl+c")) {
        core_rpc(
            handle,
            probe,
            "terminal.interrupt",
            json!({ "terminal": target_id }),
        )
        .await?;
    } else {
        core_rpc(
            handle,
            probe,
            "terminal.keys",
            json!({ "terminal": target_id, "keys": keys }),
        )
        .await?;
    }
    Ok(())
}

async fn send_pane_command(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    pane_id: &str,
    command: &str,
) -> Result<(), String> {
    match herdr_server_rpc_typed(
        handle,
        probe,
        "pane.send_text",
        json!({ "pane_id": pane_id, "text": command }),
    )
    .await
    {
        Ok(_) => {
            tokio::time::sleep(Duration::from_millis(150)).await;
            herdr_server_rpc_typed(
                handle,
                probe,
                "pane.send_keys",
                json!({ "pane_id": pane_id, "keys": ["enter"] }),
            )
            .await
            .map_err(RpcFailure::into_user_error)?;
            Ok(())
        }
        Err(err) if err.can_fallback_to_cli() => {
            let bin = shell_quote(herdr_bin(probe));
            let tgt = shell_quote(pane_id);
            let txt = shell_quote(command);
            let cmd = format!(
                "{bin} pane send-text {tgt} {txt} && sleep 0.15 && {bin} pane send-keys {tgt} enter"
            );
            exec_cli_checked(handle, &cmd, "herdr launch command").await?;
            Ok(())
        }
        Err(err) => Err(err.into_user_error()),
    }
}

async fn resolve_remote_cwd(handle: &Handle<ClientHandler>, raw_cwd: &str) -> String {
    let trimmed = raw_cwd.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if trimmed == "~" || trimmed.starts_with("~/") {
        if let Ok(home) = exec_on_handle(handle, "printf '%s' \"$HOME\"", Duration::from_secs(3)).await {
            let h = home.trim();
            if !h.is_empty() {
                return if trimmed == "~" {
                    h.to_owned()
                } else {
                    format!("{}/{}", h.trim_end_matches('/'), &trimmed[2..])
                };
            }
        }
    }
    trimmed.to_owned()
}

pub async fn run_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    name: &str,
    command: &str,
    cwd: &str,
) -> Result<String, String> {
    if is_herdr_server(probe) {
        let resolved_cwd = resolve_remote_cwd(handle, cwd).await;
        let mut params = serde_json::Map::new();
        if !resolved_cwd.is_empty() {
            params.insert("cwd".to_owned(), json!(resolved_cwd));
        }
        if !name.trim().is_empty() {
            params.insert("label".to_owned(), json!(name.trim()));
        }
        params.insert("focus".to_owned(), json!(true));

        let created = match herdr_server_rpc_typed(
            handle,
            probe,
            "tab.create",
            Value::Object(params.clone()),
        )
        .await
        {
            Ok(v) => v,
            Err(tab_err) if tab_err.can_fallback_to_cli() => {
                let mut cmd = format!("{} tab create --focus", shell_quote(herdr_bin(probe)));
                if !resolved_cwd.is_empty() {
                    cmd.push_str(&format!(" --cwd {}", shell_quote(&resolved_cwd)));
                }
                if !name.trim().is_empty() {
                    cmd.push_str(&format!(" --label {}", shell_quote(name.trim())));
                }
                let raw = exec_cli_checked(handle, &cmd, "herdr tab create").await?;
                let parsed: Value = serde_json::from_str(raw.trim())
                    .map_err(|e| format!("Failed to parse tab create response: {e}"))?;
                parsed.get("result").cloned().unwrap_or(parsed)
            }
            Err(_) => {
                // If no workspace exists yet, fall back to creating a workspace with its root pane.
                herdr_server_rpc(handle, probe, "workspace.create", Value::Object(params)).await?
            }
        };

        let pane_id = created
            .get("root_pane")
            .and_then(|p| p.get("pane_id"))
            .and_then(Value::as_str)
            .or_else(|| {
                created
                    .get("pane")
                    .and_then(|p| p.get("pane_id"))
                    .and_then(Value::as_str)
            })
            .unwrap_or_default()
            .to_owned();

        if pane_id.is_empty() {
            return Err("Herdr 创建会话成功但未返回有效的 pane_id".to_owned());
        }

        if !command.trim().is_empty() {
            // Yield so the fresh interactive shell prompt initializes cleanly before sending launch command.
            tokio::time::sleep(Duration::from_millis(350)).await;
            // Send directly to the shell pane (NEVER route initial shell launch via agent.prompt).
            send_pane_command(handle, probe, &pane_id, command.trim()).await?;
            tokio::time::sleep(Duration::from_millis(350)).await;
        }
        return Ok(pane_id);
    }

    let mut params = serde_json::Map::new();
    if !name.trim().is_empty() {
        params.insert("name".to_owned(), json!(name.trim()));
    }
    if !command.trim().is_empty() {
        params.insert("line".to_owned(), json!(command.trim()));
    }
    if !cwd.trim().is_empty() {
        params.insert("cwd".to_owned(), json!(cwd.trim()));
    }
    params.insert("keep".to_owned(), json!(true));
    let res = core_rpc(handle, probe, "terminal.run", Value::Object(params)).await?;
    Ok(res
        .get("address")
        .and_then(Value::as_str)
        .unwrap_or_default()
        .to_owned())
}

pub async fn kill_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
) -> Result<(), String> {
    if is_herdr_server(probe) {
        if herdr_server_rpc(handle, probe, "pane.close", json!({ "pane_id": target_id }))
            .await
            .is_ok()
        {
            return Ok(());
        }
        let cmd = format!(
            "{} pane close {}",
            shell_quote(herdr_bin(probe)),
            shell_quote(target_id)
        );
        exec_on_handle(handle, &cmd, RPC_TIMEOUT).await?;
        return Ok(());
    }

    let _ = core_rpc(
        handle,
        probe,
        "terminal.kill",
        json!({ "terminal": target_id }),
    )
    .await;
    let _ = core_rpc(
        handle,
        probe,
        "terminal.rm",
        json!({ "terminal": target_id }),
    )
    .await;
    Ok(())
}

fn map_herdr_key(key: &str) -> String {
    match key {
        "C-c" | "Ctrl+C" | "ctrl+c" => "ctrl+c".to_owned(),
        "C-d" | "Ctrl+D" | "ctrl+d" => "ctrl+d".to_owned(),
        "C-z" | "Ctrl+Z" | "ctrl+z" => "ctrl+z".to_owned(),
        "Enter" | "enter" | "Return" => "enter".to_owned(),
        "Escape" | "Esc" | "esc" => "esc".to_owned(),
        "Tab" | "tab" => "tab".to_owned(),
        "S-Tab" | "BTab" | "Shift+Tab" | "shift+tab" => "shift+tab".to_owned(),
        "Up" | "up" => "up".to_owned(),
        "Down" | "down" => "down".to_owned(),
        "Left" | "left" => "left".to_owned(),
        "Right" | "right" => "right".to_owned(),
        "Space" | "space" => "space".to_owned(),
        "Backspace" | "BSpace" | "backspace" => "backspace".to_owned(),
        other => other.to_owned(),
    }
}

async fn herdr_server_rpc(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    method: &str,
    params: Value,
) -> Result<Value, String> {
    herdr_server_rpc_typed(handle, probe, method, params)
        .await
        .map_err(RpcFailure::into_user_error)
}

async fn herdr_server_rpc_typed(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    method: &str,
    params: Value,
) -> Result<Value, RpcFailure> {
    if probe.socket_path.is_empty() {
        return Err(RpcFailure::TransportBeforeSend(
            "Herdr socket path unavailable".to_owned(),
        ));
    }
    let ch = tokio::time::timeout(
        RPC_TIMEOUT,
        handle.channel_open_direct_streamlocal(&probe.socket_path),
    )
    .await
    .map_err(|_| {
        RpcFailure::TransportBeforeSend(format!("Opening herdr.sock for `{method}` timed out"))
    })?
    .map_err(|e| RpcFailure::TransportBeforeSend(format!("Failed to open herdr.sock: {e}")))?;

    let mut req = serde_json::to_vec(&json!({
        "id": "tk1",
        "method": method,
        "params": params
    }))
    .map_err(|e| RpcFailure::TransportBeforeSend(format!("Encode herdr RPC failed: {e}")))?;
    req.push(b'\n');

    tokio::time::timeout(RPC_TIMEOUT, async {
        let mut stream = ch.into_stream();
        stream
            .write_all(&req)
            .await
            .map_err(|e| RpcFailure::AmbiguousAfterSend(format!("herdr.sock write failed: {e}")))?;
        stream
            .flush()
            .await
            .map_err(|e| RpcFailure::AmbiguousAfterSend(format!("herdr.sock flush failed: {e}")))?;

        let mut reader = BufReader::new(stream);
        let mut line = String::new();
        reader
            .read_line(&mut line)
            .await
            .map_err(|e| RpcFailure::AmbiguousAfterSend(format!("herdr.sock read failed: {e}")))?;
        if line.trim().is_empty() {
            return Err(RpcFailure::AmbiguousAfterSend(
                "herdr.sock returned empty response".to_owned(),
            ));
        }
        let resp: Value = serde_json::from_str(line.trim()).map_err(|e| {
            RpcFailure::AmbiguousAfterSend(format!("Invalid herdr.sock JSON: {e}"))
        })?;
        if let Some(err) = resp.get("error") {
            let code_num = err.get("code").and_then(Value::as_i64);
            let code_str = err.get("code").and_then(Value::as_str);
            let msg = err
                .get("message")
                .and_then(Value::as_str)
                .unwrap_or("herdr RPC error");
            return Err(classify_rpc_error_response(code_num, code_str, msg));
        }
        Ok(resp.get("result").cloned().unwrap_or(Value::Null))
    })
    .await
    .map_err(|_| RpcFailure::AmbiguousAfterSend(format!("Herdr RPC `{method}` timed out")))?
}

fn parse_terminal_item(t: &Value) -> Option<HerdrItem> {
    let id = t.get("address").and_then(Value::as_str)?.to_owned();
    if id.is_empty() {
        return None;
    }
    let name = t.get("name").and_then(Value::as_str).unwrap_or(&id).to_owned();
    let argv: Vec<String> = t
        .get("argv")
        .and_then(Value::as_array)
        .map(|arr| {
            arr.iter()
                .filter_map(Value::as_str)
                .map(str::to_owned)
                .collect()
        })
        .unwrap_or_default();
    let fg_name = t
        .get("foreground")
        .and_then(|f| f.get("name"))
        .and_then(Value::as_str)
        .unwrap_or_default();
    let fg_cwd = t
        .get("foreground")
        .and_then(|f| f.get("cwd"))
        .and_then(Value::as_str)
        .unwrap_or_default();
    let cwd = if !fg_cwd.is_empty() {
        fg_cwd.to_owned()
    } else {
        t.get("cwd")
            .and_then(Value::as_str)
            .unwrap_or_default()
            .to_owned()
    };
    let command = if !fg_name.is_empty() {
        fg_name.to_owned()
    } else if !argv.is_empty() {
        argv.join(" ")
    } else {
        "shell".to_owned()
    };

    let exit_code = t.get("exit_code").and_then(Value::as_i64).map(|v| v as i32);
    let finished = t.get("finished_ms").and_then(Value::as_u64).is_some() || exit_code.is_some();

    let mut status = if finished {
        "exited".to_owned()
    } else {
        "idle".to_owned()
    };
    let mut status_message = String::new();
    let mut progress: Option<u8> = None;
    let mut title = t
        .get("title")
        .and_then(Value::as_str)
        .unwrap_or_default()
        .to_owned();
    let mut app_from_record = String::new();

    if let Some(records) = t.get("records").and_then(Value::as_object) {
        for rec in records.values() {
            if let Some(app) = rec.get("app").and_then(Value::as_str) {
                if !app.is_empty() {
                    app_from_record = app.to_owned();
                }
            }
            if let Some(st) = rec.get("state").and_then(Value::as_str) {
                status = normalize_status(st, finished);
            }
            if let Some(msg) = rec.get("msg").and_then(Value::as_str) {
                if !msg.is_empty() {
                    status_message = msg.to_owned();
                }
            }
            if let Some(rt) = rec.get("title").and_then(Value::as_str) {
                if !rt.is_empty() {
                    title = rt.to_owned();
                }
            }
            if let Some(p) = rec.get("progress").and_then(Value::as_u64) {
                progress = Some(p.min(100) as u8);
            }
        }
    }

    let mut labels = BTreeMap::new();
    if let Some(obj) = t.get("labels").and_then(Value::as_object) {
        for (k, v) in obj {
            if let Some(s) = v.as_str() {
                labels.insert(k.clone(), s.to_owned());
            }
        }
    }

    let label_agent = labels
        .get("whip.transcript.agent")
        .or_else(|| labels.get("herdr.transcript.agent"))
        .map(String::as_str)
        .unwrap_or_default();
    let agent_kind = detect_agent_kind(label_agent, &app_from_record, fg_name, &argv);
    let is_agent = !agent_kind.is_empty();
    if title.is_empty() {
        title = if is_agent {
            format!("{agent_kind} · {}", folder_label(&cwd))
        } else {
            name.clone()
        };
    }

    let workspace = labels
        .get("workspace")
        .filter(|s| !s.is_empty())
        .cloned()
        .unwrap_or_else(|| folder_label(&cwd));

    Some(HerdrItem {
        id,
        name,
        title,
        workspace,
        command,
        cwd,
        pid: t.get("pid").and_then(Value::as_u64).map(|v| v as u32),
        is_agent,
        agent_kind,
        status,
        status_message,
        progress,
        exit_code,
        created_ms: t.get("created_ms").and_then(Value::as_u64).unwrap_or(0),
        labels,
    })
}

async fn core_rpc(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    method: &str,
    params: Value,
) -> Result<Value, String> {
    tokio::time::timeout(RPC_TIMEOUT, async {
        if !probe.socket_path.is_empty() {
            if let Ok(ch) = handle
                .channel_open_direct_streamlocal(&probe.socket_path)
                .await
            {
                let mut stream = ch.into_stream();
                if let Ok(val) = run_hc_framed_rpc(&mut stream, method, params.clone()).await {
                    return Ok(val);
                }
            }
        }
        let hc_bin = if probe.binary_path.is_empty() {
            "hc"
        } else {
            &probe.binary_path
        };
        let ch = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Failed to open hc exec channel: {e}"))?;
        let cmd = format!("{} connect", shell_quote(hc_bin));
        ch.exec(true, cmd)
            .await
            .map_err(|e| format!("Failed to launch hc connect: {e}"))?;
        let mut stream = ch.into_stream();
        run_hc_framed_rpc(&mut stream, method, params).await
    })
    .await
    .map_err(|_| format!("Herdr Core RPC `{method}` timed out"))?
}

async fn run_hc_framed_rpc<S: AsyncRead + AsyncWrite + Unpin>(
    stream: &mut S,
    method: &str,
    params: Value,
) -> Result<Value, String> {
    let mut reader = BufReader::new(stream);
    let hello = b"{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"hello\",\"params\":{\"generation\":1,\"framed\":true}}\n";
    reader
        .get_mut()
        .write_all(hello)
        .await
        .map_err(|e| format!("hc hello write failed: {e}"))?;
    reader
        .get_mut()
        .flush()
        .await
        .map_err(|e| format!("hc hello flush failed: {e}"))?;

    let mut hello_line = String::new();
    reader
        .read_line(&mut hello_line)
        .await
        .map_err(|e| format!("hc hello read failed: {e}"))?;
    if hello_line.trim().is_empty() {
        return Err("hc daemon closed connection during hello".to_owned());
    }
    let hello_json: Value =
        serde_json::from_str(hello_line.trim()).map_err(|e| format!("Invalid hc hello: {e}"))?;
    if let Some(err) = hello_json.get("error") {
        return Err(format!("hc hello error: {err}"));
    }

    let req_payload = serde_json::to_vec(&json!({
        "jsonrpc": "2.0",
        "id": 1,
        "method": method,
        "params": params
    }))
    .map_err(|e| format!("Encode RPC failed: {e}"))?;

    let mut frame = Vec::with_capacity(9 + req_payload.len());
    frame.extend_from_slice(&0u32.to_le_bytes());
    frame.push(0u8);
    frame.extend_from_slice(&(req_payload.len() as u32).to_le_bytes());
    frame.extend_from_slice(&req_payload);

    reader
        .get_mut()
        .write_all(&frame)
        .await
        .map_err(|e| format!("hc RPC write failed: {e}"))?;
    reader
        .get_mut()
        .flush()
        .await
        .map_err(|e| format!("hc RPC flush failed: {e}"))?;

    let mut hdr = [0u8; 9];
    for _ in 0..64 {
        reader
            .read_exact(&mut hdr)
            .await
            .map_err(|e| format!("hc RPC read header failed: {e}"))?;
        let channel = u32::from_le_bytes([hdr[0], hdr[1], hdr[2], hdr[3]]);
        let kind = hdr[4];
        let len = u32::from_le_bytes([hdr[5], hdr[6], hdr[7], hdr[8]]) as usize;
        if len > 8 * 1024 * 1024 {
            return Err("hc response frame too large".to_owned());
        }
        let mut payload = vec![0u8; len];
        if len > 0 {
            reader
                .read_exact(&mut payload)
                .await
                .map_err(|e| format!("hc RPC read payload failed: {e}"))?;
        }
        if channel == 0 && kind == 0 {
            let msg: Value = serde_json::from_slice(&payload)
                .map_err(|e| format!("Invalid hc RPC JSON: {e}"))?;
            if msg.get("id").and_then(Value::as_u64) == Some(1) {
                if let Some(err) = msg.get("error") {
                    let msg_text = err
                        .get("message")
                        .and_then(Value::as_str)
                        .unwrap_or("RPC error");
                    return Err(msg_text.to_owned());
                }
                return Ok(msg.get("result").cloned().unwrap_or(Value::Null));
            }
        }
    }
    Err("Did not receive matching hc RPC response".to_owned())
}

fn normalize_status(raw: &str, finished: bool) -> String {
    if finished {
        return "exited".to_owned();
    }
    match raw.to_ascii_lowercase().as_str() {
        "working" | "running" | "busy" | "active" => "working".to_owned(),
        "blocked" | "needs_input" | "waiting" | "approval" | "error" => "waiting".to_owned(),
        "done" | "completed" | "finished" => "done".to_owned(),
        _ => "idle".to_owned(),
    }
}

fn detect_agent_kind(label_agent: &str, app: &str, fg_name: &str, argv: &[String]) -> String {
    let first_arg = argv.first().map(String::as_str).unwrap_or_default();
    let joined = argv.join(" ");
    for candidate in [label_agent, app, fg_name, first_arg, &joined] {
        let lower = candidate.to_ascii_lowercase();
        if lower.contains("claude") {
            return "Claude".to_owned();
        }
        if lower.contains("codex") {
            return "Codex".to_owned();
        }
        if lower.contains("opencode") {
            return "OpenCode".to_owned();
        }
        if lower == "agy" || lower.starts_with("agy ") || lower.contains("antigravity") {
            return "Agy".to_owned();
        }
        if lower == "gemini" || lower.starts_with("gemini ") {
            return "Gemini".to_owned();
        }
        if lower == "cursor" || lower.starts_with("cursor ") {
            return "Cursor".to_owned();
        }
        if lower == "pi" || lower.ends_with("/pi") || lower.starts_with("pi ") {
            return "Pi".to_owned();
        }
    }
    String::new()
}

fn folder_label(cwd: &str) -> String {
    let trimmed = cwd.trim_end_matches('/');
    if trimmed.is_empty() {
        return "Default".to_owned();
    }
    trimmed
        .rsplit('/')
        .next()
        .filter(|s| !s.is_empty())
        .unwrap_or("Default")
        .to_owned()
}

pub fn strip_ansi(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == 0x1B {
            i += 1;
            if i >= bytes.len() {
                break;
            }
            match bytes[i] {
                b'[' => {
                    i += 1;
                    while i < bytes.len() && !(0x40..=0x7E).contains(&bytes[i]) {
                        i += 1;
                    }
                    if i < bytes.len() {
                        i += 1;
                    }
                }
                b']' => {
                    i += 1;
                    while i < bytes.len() {
                        if bytes[i] == 0x07 {
                            i += 1;
                            break;
                        }
                        if bytes[i] == 0x1B && i + 1 < bytes.len() && bytes[i + 1] == b'\\' {
                            i += 2;
                            break;
                        }
                        i += 1;
                    }
                }
                b'(' | b')' => {
                    i = (i + 2).min(bytes.len());
                }
                _ => {
                    i += 1;
                }
            }
        } else if bytes[i] == b'\r' {
            if i + 1 < bytes.len() && bytes[i + 1] == b'\n' {
                i += 1;
            } else {
                out.push(b'\n');
                i += 1;
            }
        } else {
            out.push(bytes[i]);
            i += 1;
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_ansi_cleanly() {
        let raw = "\x1b[32m✓\x1b[0m Done \x1b]0;title\x07\r\n中文";
        assert_eq!(strip_ansi(raw), "✓ Done \n中文");
    }

    #[test]
    fn detects_agents_across_sources() {
        assert_eq!(detect_agent_kind("", "", "codex-raw", &[]), "Codex");
        assert_eq!(detect_agent_kind("claude", "", "node", &[]), "Claude");
        assert_eq!(detect_agent_kind("", "agy", "agy --dangerously-skip-permissions", &[]), "Agy");
        assert_eq!(detect_agent_kind("", "", "zsh", &["zsh".into()]), "");
    }

    #[test]
    fn parses_real_herdr_095_snapshot() {
        let sample = json!({
            "type": "session_snapshot",
            "snapshot": {
                "version": "0.9.5",
                "workspaces": [
                    { "workspace_id": "w1", "label": "RustProject", "focused": true }
                ],
                "panes": [
                    {
                        "pane_id": "w1:p1",
                        "tab_id": "w1:t1",
                        "workspace_id": "w1",
                        "agent": "agy",
                        "agent_status": "working",
                        "cwd": "/home/zhengziyi/RustProject",
                        "foreground_cwd": "/home/zhengziyi/RustProject",
                        "focused": true,
                        "terminal_title_stripped": "agy --dangerously-skip-permissions",
                        "agent_session": {
                            "agent": "agy",
                            "kind": "id",
                            "source": "herdr:antigravity_cli",
                            "value": "337a3772-382f-40fe-b50e-3500b3d230cf"
                        }
                    }
                ]
            }
        });
        let dash = parse_herdr_server_snapshot(&sample, "herdr 0.9.5");
        assert!(dash.running);
        assert_eq!(dash.version, "herdr 0.9.5");
        assert_eq!(dash.workspaces, vec!["RustProject"]);
        assert_eq!(dash.items.len(), 1);
        let item = &dash.items[0];
        assert_eq!(item.id, "w1:p1");
        assert!(item.is_agent);
        assert_eq!(item.agent_kind, "Agy");
        assert_eq!(item.status, "working");
        assert_eq!(item.title, "Agy · RustProject");
        assert_eq!(
            item.labels.get("herdr.transcript.value").map(String::as_str),
            Some("337a3772-382f-40fe-b50e-3500b3d230cf")
        );
    }

    #[test]
    fn rpc_failure_classification_prevents_double_submit_on_timeout() {
        let timeout = RpcFailure::AmbiguousAfterSend("Herdr RPC `agent.prompt` timed out".into());
        assert!(!timeout.can_fallback_to_cli());
        assert!(!timeout.can_fallback_to_pane_send());
        assert!(timeout.into_user_error().starts_with("SEND_AMBIGUOUS:"));

        let unsupported = classify_rpc_error_response(Some(-32601), None, "Method not found");
        assert!(unsupported.can_fallback_to_pane_send());
        assert!(!unsupported.can_fallback_to_cli());

        // Real herdr 0.9.5 error when calling agent.prompt on a plain shell or freshly started pane
        let agent_not_found = classify_rpc_error_response(
            None,
            Some("agent_not_found"),
            "agent target w1:p6 not found",
        );
        assert!(agent_not_found.can_fallback_to_pane_send());
        assert!(!agent_not_found.can_fallback_to_cli());

        let unknown_variant = classify_rpc_error_response(
            None,
            Some("invalid_request"),
            "invalid request: unknown variant `foo.bar`",
        );
        assert!(unknown_variant.can_fallback_to_pane_send());

        let not_agent = classify_rpc_error_response(None, None, "pane is not an agent");
        assert!(not_agent.can_fallback_to_pane_send());

        let rejected = classify_rpc_error_response(Some(-32000), Some("pane_closed"), "pane closed");
        assert!(!rejected.can_fallback_to_pane_send());
        assert!(!rejected.can_fallback_to_cli());

        let pre_send = RpcFailure::TransportBeforeSend("streamlocal blocked".into());
        assert!(pre_send.can_fallback_to_cli());
        assert!(!pre_send.can_fallback_to_pane_send());
    }
}
