use std::time::Duration;

use russh::client::Handle;
use serde::Serialize;
use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt, BufReader};

use crate::herdr::{shell_quote, HerdrProbeResult};
use crate::ssh::ClientHandler;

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
    /// "working" | "waiting" | "blocked" | "done" | "idle" | "exited"
    pub status: String,
    pub status_message: String,
    pub progress: Option<u8>,
    pub exit_code: Option<i32>,
    pub created_ms: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct HerdrDashboard {
    pub backend: String,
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

pub async fn fetch_dashboard(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
) -> Result<HerdrDashboard, String> {
    if !probe.installed {
        return Ok(HerdrDashboard {
            backend: "none".to_owned(),
            version: String::new(),
            running: false,
            workspaces: Vec::new(),
            items: Vec::new(),
            note: "Herdr is not installed on this host.".to_owned(),
        });
    }

    match probe.backend.as_str() {
        "core" => fetch_core_dashboard(handle, probe).await,
        "legacy" => fetch_legacy_dashboard(handle, probe).await,
        _ => Err("Unsupported Herdr backend".to_owned()),
    }
}

pub async fn read_output(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    lines: u32,
) -> Result<HerdrOutput, String> {
    let lines = lines.clamp(20, 1000);
    match probe.backend.as_str() {
        "core" => {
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
        "legacy" => {
            let res = legacy_rpc(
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
            .await?;
            let raw = res
                .get("text")
                .or_else(|| res.get("content"))
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_owned();
            Ok(HerdrOutput {
                id: target_id.to_owned(),
                plain_text: strip_ansi(&raw),
                complete: true,
            })
        }
        _ => Err("Herdr is not installed".to_owned()),
    }
}

pub async fn send_input(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    text: &str,
    submit: bool,
) -> Result<(), String> {
    match probe.backend.as_str() {
        "core" => {
            if !text.is_empty() {
                core_rpc(
                    handle,
                    probe,
                    "terminal.send",
                    json!({ "terminal": target_id, "text": text, "force": true }),
                )
                .await?;
            }
            if submit {
                core_rpc(
                    handle,
                    probe,
                    "terminal.keys",
                    json!({ "terminal": target_id, "keys": ["Enter"] }),
                )
                .await?;
            }
            Ok(())
        }
        "legacy" => {
            if !text.is_empty() {
                legacy_rpc(
                    handle,
                    probe,
                    "pane.send_text",
                    json!({ "pane_id": target_id, "text": text }),
                )
                .await?;
            }
            if submit {
                legacy_rpc(
                    handle,
                    probe,
                    "pane.send_keys",
                    json!({ "pane_id": target_id, "keys": ["Enter"] }),
                )
                .await?;
            }
            Ok(())
        }
        _ => Err("Herdr is not installed".to_owned()),
    }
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
    match probe.backend.as_str() {
        "core" => {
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
        "legacy" => {
            legacy_rpc(
                handle,
                probe,
                "pane.send_keys",
                json!({ "pane_id": target_id, "keys": keys }),
            )
            .await?;
            Ok(())
        }
        _ => Err("Herdr is not installed".to_owned()),
    }
}

pub async fn run_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    name: &str,
    command: &str,
    cwd: &str,
) -> Result<String, String> {
    match probe.backend.as_str() {
        "core" => {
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
        "legacy" => {
            let mut params = serde_json::Map::new();
            if !name.trim().is_empty() {
                params.insert("label".to_owned(), json!(name.trim()));
            }
            if !cwd.trim().is_empty() {
                params.insert("cwd".to_owned(), json!(cwd.trim()));
            }
            params.insert("focus".to_owned(), json!(true));
            let res = legacy_rpc(handle, probe, "workspace.create", Value::Object(params)).await?;
            let pane_id = res
                .get("pane_id")
                .or_else(|| res.get("workspace_id"))
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_owned();
            if !command.trim().is_empty() && !pane_id.is_empty() {
                let _ = send_input(handle, probe, &pane_id, command.trim(), true).await;
            }
            Ok(pane_id)
        }
        _ => Err("Herdr is not installed".to_owned()),
    }
}

pub async fn kill_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
) -> Result<(), String> {
    match probe.backend.as_str() {
        "core" => {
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
        "legacy" => {
            legacy_rpc(
                handle,
                probe,
                "pane.close",
                json!({ "pane_id": target_id }),
            )
            .await?;
            Ok(())
        }
        _ => Err("Herdr is not installed".to_owned()),
    }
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
                backend: "core".to_owned(),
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
            let id = t
                .get("address")
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_owned();
            if id.is_empty() {
                continue;
            }
            let name = t
                .get("name")
                .and_then(Value::as_str)
                .unwrap_or(&id)
                .to_owned();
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

            let exit_code = t
                .get("exit_code")
                .and_then(Value::as_i64)
                .map(|v| v as i32);
            let finished = t.get("finished_ms").and_then(Value::as_u64).is_some()
                || exit_code.is_some();

            // Inspect OSC 7501 status records if present.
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

            let agent_kind = detect_agent_kind(&app_from_record, fg_name, &argv);
            let is_agent = !agent_kind.is_empty();
            if title.is_empty() {
                title = if is_agent {
                    format!("{agent_kind} · {name}")
                } else {
                    name.clone()
                };
            }

            let workspace = t
                .get("labels")
                .and_then(|l| l.get("workspace"))
                .and_then(Value::as_str)
                .map(str::to_owned)
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| folder_label(&cwd));
            if !workspaces.contains(&workspace) {
                workspaces.push(workspace.clone());
            }

            items.push(HerdrItem {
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
            });
        }
    }

    // Sort: active agents & working/waiting items first, exited last.
    items.sort_by_key(|item| {
        let priority = match item.status.as_str() {
            "blocked" | "waiting" => 0,
            "working" => 1,
            "done" => 2,
            "idle" => 3,
            _ => 4,
        };
        (priority, !item.is_agent, item.id.clone())
    });

    Ok(HerdrDashboard {
        backend: "core".to_owned(),
        version: probe.version.clone(),
        running: true,
        workspaces,
        items,
        note: String::new(),
    })
}

async fn fetch_legacy_dashboard(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
) -> Result<HerdrDashboard, String> {
    let result = legacy_rpc(handle, probe, "session.snapshot", json!({})).await;
    let value = match result {
        Ok(v) => v,
        Err(err) => {
            return Ok(HerdrDashboard {
                backend: "legacy".to_owned(),
                version: probe.version.clone(),
                running: false,
                workspaces: Vec::new(),
                items: Vec::new(),
                note: format!("Herdr Legacy 未运行或连接失败：{err}"),
            });
        }
    };

    let mut ws_names = std::collections::HashMap::<String, String>::new();
    let mut workspaces = Vec::new();
    if let Some(ws_arr) = value.get("workspaces").and_then(Value::as_array) {
        for ws in ws_arr {
            let id = ws
                .get("workspace_id")
                .and_then(Value::as_str)
                .unwrap_or_default();
            let label = ws
                .get("label")
                .and_then(Value::as_str)
                .unwrap_or("Workspace")
                .to_owned();
            if !id.is_empty() {
                ws_names.insert(id.to_owned(), label.clone());
            }
            if !workspaces.contains(&label) {
                workspaces.push(label);
            }
        }
    }

    let mut items = Vec::new();
    if let Some(panes) = value.get("panes").and_then(Value::as_array) {
        for p in panes {
            let id = p
                .get("pane_id")
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_owned();
            if id.is_empty() {
                continue;
            }
            let ws_id = p
                .get("workspace_id")
                .and_then(Value::as_str)
                .unwrap_or_default();
            let workspace = ws_names
                .get(ws_id)
                .cloned()
                .unwrap_or_else(|| "Default".to_owned());
            let cwd = p
                .get("foreground_cwd")
                .or_else(|| p.get("cwd"))
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_owned();
            let agent_raw = p
                .get("display_agent")
                .or_else(|| p.get("agent"))
                .and_then(Value::as_str)
                .unwrap_or_default();
            let is_agent = !agent_raw.is_empty();
            let title = p
                .get("label")
                .or_else(|| p.get("terminal_title_stripped"))
                .or_else(|| p.get("title"))
                .and_then(Value::as_str)
                .unwrap_or(&id)
                .to_owned();
            let st_raw = p
                .get("agent_status")
                .and_then(Value::as_str)
                .unwrap_or("idle");
            let status = normalize_status(st_raw, false);

            items.push(HerdrItem {
                id: id.clone(),
                name: title.clone(),
                title,
                workspace,
                command: if is_agent {
                    agent_raw.to_owned()
                } else {
                    "shell".to_owned()
                },
                cwd,
                pid: None,
                is_agent,
                agent_kind: agent_raw.to_owned(),
                status,
                status_message: String::new(),
                progress: None,
                exit_code: None,
                created_ms: 0,
            });
        }
    }

    Ok(HerdrDashboard {
        backend: "legacy".to_owned(),
        version: probe.version.clone(),
        running: true,
        workspaces,
        items,
        note: String::new(),
    })
}

async fn core_rpc(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    method: &str,
    params: Value,
) -> Result<Value, String> {
    tokio::time::timeout(RPC_TIMEOUT, async {
        // Prefer direct Unix socket forwarding; fall back to `hc connect` over SSH exec.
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
    // 1. Send generation-1 framed hello line.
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

    // 2. Send framed RPC request on channel 0 (kind = 0 Data).
    let req_payload = serde_json::to_vec(&json!({
        "jsonrpc": "2.0",
        "id": 1,
        "method": method,
        "params": params
    }))
    .map_err(|e| format!("Encode RPC failed: {e}"))?;

    let mut frame = Vec::with_capacity(9 + req_payload.len());
    frame.extend_from_slice(&0u32.to_le_bytes()); // channel 0
    frame.push(0u8); // Kind::Data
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

    // 3. Read framed responses until id == 1 arrives on channel 0.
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

async fn legacy_rpc(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    method: &str,
    params: Value,
) -> Result<Value, String> {
    if probe.socket_path.is_empty() {
        return Err("Legacy Herdr socket not found".to_owned());
    }
    tokio::time::timeout(RPC_TIMEOUT, async {
        let ch = handle
            .channel_open_direct_streamlocal(&probe.socket_path)
            .await
            .map_err(|e| format!("Cannot open legacy Herdr socket: {e}"))?;
        let mut reader = BufReader::new(ch.into_stream());
        let mut line = serde_json::to_vec(&json!({
            "id": "tk-1",
            "method": method,
            "params": params
        }))
        .map_err(|e| format!("Encode legacy RPC failed: {e}"))?;
        line.push(b'\n');

        reader
            .get_mut()
            .write_all(&line)
            .await
            .map_err(|e| format!("Legacy RPC write failed: {e}"))?;
        reader
            .get_mut()
            .flush()
            .await
            .map_err(|e| format!("Legacy RPC flush failed: {e}"))?;

        let mut resp_line = String::new();
        reader
            .read_line(&mut resp_line)
            .await
            .map_err(|e| format!("Legacy RPC read failed: {e}"))?;
        let msg: Value = serde_json::from_str(resp_line.trim())
            .map_err(|e| format!("Invalid legacy RPC JSON: {e}"))?;
        if let Some(err) = msg.get("error") {
            if !err.is_null() {
                let text = err
                    .get("message")
                    .and_then(Value::as_str)
                    .unwrap_or("Legacy Herdr error");
                return Err(text.to_owned());
            }
        }
        Ok(msg.get("result").cloned().unwrap_or(Value::Null))
    })
    .await
    .map_err(|_| format!("Legacy Herdr RPC `{method}` timed out"))?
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

fn detect_agent_kind(app: &str, fg_name: &str, argv: &[String]) -> String {
    let first_arg = argv.first().map(String::as_str).unwrap_or_default();
    for candidate in [app, fg_name, first_arg] {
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
        if lower == "agy" || lower.contains("antigravity") {
            return "Agy".to_owned();
        }
        if lower == "pi" || lower.ends_with("/pi") {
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
                    // CSI sequence: skip until 0x40..=0x7E
                    i += 1;
                    while i < bytes.len() && !(0x40..=0x7E).contains(&bytes[i]) {
                        i += 1;
                    }
                    if i < bytes.len() {
                        i += 1;
                    }
                }
                b']' => {
                    // OSC sequence: skip until BEL (0x07) or ST (ESC \)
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
            // Normalize CRLF -> LF cleanly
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
    fn strips_ansi_csi_and_osc_cleanly() {
        let raw = "\x1b[32m✓\x1b[0m Build \x1b]0;title\x07done\r\n中文输出\x1b[1;34m OK\x1b[0m";
        assert_eq!(strip_ansi(raw), "✓ Build done\n中文输出 OK");
    }

    #[test]
    fn detects_known_agents() {
        assert_eq!(detect_agent_kind("", "codex-raw", &[]), "Codex");
        assert_eq!(detect_agent_kind("claude", "node", &[]), "Claude");
        assert_eq!(detect_agent_kind("", "bash", &["bash".into()]), "");
    }
}
