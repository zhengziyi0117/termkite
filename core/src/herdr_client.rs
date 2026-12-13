use std::collections::BTreeMap;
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
            note: "当前主机尚未安装 Herdr Core (hc)。".to_owned(),
        });
    }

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

    // Sort: waiting/approval first -> working -> done -> idle -> exited; AI agents before raw shells.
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

    Ok(HerdrDashboard {
        version: probe.version.clone(),
        running: true,
        workspaces,
        items,
        note: String::new(),
    })
}

pub async fn get_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
) -> Result<Option<HerdrItem>, String> {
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

pub async fn send_input(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    text: &str,
    submit: bool,
) -> Result<(), String> {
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

pub async fn send_keys(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    keys: &[String],
) -> Result<(), String> {
    if keys.is_empty() {
        return Ok(());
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

pub async fn run_item(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    name: &str,
    command: &str,
    cwd: &str,
) -> Result<String, String> {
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
        assert_eq!(detect_agent_kind("", "", "zsh", &["zsh".into()]), "");
    }
}
