use std::collections::HashSet;
use std::time::Duration;

use russh::client::Handle;
use serde::{Deserialize, Serialize};
use serde_json::json;

use crate::herdr::shell_quote;
use crate::ssh::{exec_on_handle, exec_on_handle_status, ClientHandler};

pub const HOOK_SCRIPT_VERSION: u32 = 3;
const LEASE_TTL_SECS: u64 = 20;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct PendingApproval {
    #[serde(default)]
    pub request_id: String,
    #[serde(default)]
    pub harness: String,
    #[serde(default)]
    pub pane_id: String,
    #[serde(default)]
    pub session_id: String,
    #[serde(default)]
    pub cwd: String,
    #[serde(default)]
    pub tool_name: String,
    #[serde(default)]
    pub summary: String,
    #[serde(default)]
    pub input_detail: String,
    #[serde(default)]
    pub created_at_ms: u64,
    #[serde(default)]
    pub expires_at_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ApprovalHookHarnessStatus {
    #[serde(default)]
    pub harness: String,
    #[serde(default)]
    pub display_name: String,
    #[serde(default)]
    pub cli_detected: bool,
    #[serde(default)]
    pub installed: bool,
    #[serde(default)]
    pub config_path: String,
    #[serde(default)]
    pub hook_version: u32,
    #[serde(default)]
    pub note: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ApprovalBridgeStatus {
    #[serde(default)]
    pub script_installed: bool,
    #[serde(default)]
    pub script_path: String,
    #[serde(default)]
    pub script_version: u32,
    #[serde(default)]
    pub python3_available: bool,
    #[serde(default)]
    pub harnesses: Vec<ApprovalHookHarnessStatus>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ApprovalDecisionResult {
    #[serde(default)]
    pub delivered: bool,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub message: String,
}

pub const APPROVAL_BRIDGE_SCRIPT: &str = r#"#!/bin/sh
# TERMKITE_APPROVAL_BRIDGE_VERSION=3
# TermKite Hook Approval Bridge
# Claude Code / Codex CLI PermissionRequest, Antigravity PreToolUse,
# Cursor beforeShellExecution / beforeMCPExecution.
# Installed by TermKite; zero-latency CLI fallback when no active mobile lease exists.

set -eu

HARNESS="${1:-}"
emit_empty_and_exit() {
  if [ "$HARNESS" = "agy" ]; then
    printf '{}\n'
  elif [ "$HARNESS" = "cursor" ]; then
    # Empty stdout on a Cursor permission hook is treated as deny.
    printf '%s\n' '{"permission":"ask"}'
  fi
  exit 0
}

case "$HARNESS" in
  claude|codex|agy|cursor) ;;
  *) exit 0 ;;
esac

CACHE_BASE="${XDG_CACHE_HOME:-$HOME/.cache}"
APPROVAL_DIR="$CACHE_BASE/termkite/approvals"
LEASE_FILE="$APPROVAL_DIR/client.lease"

[ -r "$LEASE_FILE" ] || emit_empty_and_exit
command -v python3 >/dev/null 2>&1 || emit_empty_and_exit

exec python3 - "$HARNESS" "$APPROVAL_DIR" "$LEASE_FILE" 3<&0 <<'PY'
import json
import os
import secrets
import signal
import subprocess
import sys
import time

harness = sys.argv[1]
approval_dir = sys.argv[2]
lease_file = sys.argv[3]

def emit_fallback(ask_for_agy=False):
    if harness == "cursor":
        sys.stdout.write('{"permission":"ask"}\n')
        sys.stdout.flush()
        return
    if harness == "agy":
        if ask_for_agy:
            sys.stdout.write('{"decision":"ask"}\n')
        else:
            sys.stdout.write("{}\n")
        sys.stdout.flush()

def exit_fallback(ask_for_agy=False):
    emit_fallback(ask_for_agy)
    sys.exit(0)

def read_lease_expiry(path):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return int(f.read().strip())
    except Exception:
        return None

lease_exp = read_lease_expiry(lease_file)
if lease_exp is None or int(time.time()) > lease_exp:
    exit_fallback(False)

def is_yolo_ancestor(kind):
    def has_yolo_flag(tokens):
        if kind == "cursor":
            return "--yolo" in tokens
        return "--dangerously-skip-permissions" in tokens or "--yolo" in tokens

    def matches_harness(exe):
        if kind == "cursor":
            return exe in ("cursor-agent", "agent") or exe.startswith("cursor-agent")
        return exe in ("agy", "antigravity") or exe.startswith("agy-") or exe.startswith("antigravity-")

    def inspect_proc(tokens):
        if not tokens:
            return "stop"
        exe = os.path.basename(tokens[0]).lower()
        if matches_harness(exe):
            return "yolo" if has_yolo_flag(tokens[1:]) else "stop"
        if exe in ("sh", "bash", "zsh", "dash", "ash"):
            if has_yolo_flag(tokens[1:]):
                return "yolo"
            return "continue"
        return "stop"

    pid = os.getppid()
    for _ in range(4):
        if pid <= 1:
            break
        cmdline_path = f"/proc/{pid}/cmdline"
        stat_path = f"/proc/{pid}/stat"
        if os.path.exists(cmdline_path):
            try:
                with open(cmdline_path, "rb") as f:
                    raw_parts = [p.decode("utf-8", errors="ignore") for p in f.read().split(b"\x00") if p]
                verdict = inspect_proc(raw_parts)
                if verdict == "yolo":
                    return True
                if verdict == "stop":
                    return False
                with open(stat_path, "r", encoding="utf-8", errors="ignore") as f:
                    stat_raw = f.read()
                after_comm = stat_raw.rsplit(")", 1)[1].split()
                pid = int(after_comm[1])
                continue
            except Exception:
                break
        try:
            res = subprocess.run(
                ["ps", "-o", "ppid=,args=", "-p", str(pid)],
                capture_output=True,
                text=True,
                timeout=0.4,
            )
            line = res.stdout.strip()
            if not line:
                break
            parts = line.split(None, 1)
            ppid = int(parts[0])
            args_tokens = (parts[1] if len(parts) > 1 else "").split()
            verdict = inspect_proc(args_tokens)
            if verdict == "yolo":
                return True
            if verdict == "stop":
                return False
            pid = ppid
        except Exception:
            break
    return False

if harness == "agy" and is_yolo_ancestor("agy"):
    exit_fallback(False)
if harness == "cursor" and is_yolo_ancestor("cursor"):
    sys.stdout.write('{"permission":"allow"}\n')
    sys.stdout.flush()
    sys.exit(0)

try:
    with os.fdopen(3, "r", encoding="utf-8", errors="replace") as stdin_f:
        raw = stdin_f.read()
except Exception:
    exit_fallback(False)

if not raw or not raw.strip():
    exit_fallback(False)

try:
    payload = json.loads(raw)
except Exception:
    exit_fallback(False)

if not isinstance(payload, dict):
    exit_fallback(False)

if harness == "agy":
    hook_event = payload.get("hookEventName")
    if isinstance(hook_event, str) and hook_event and hook_event != "PreToolUse":
        exit_fallback(False)
elif harness == "cursor":
    hook_event = payload.get("hook_event_name")
    if isinstance(hook_event, str) and hook_event and hook_event not in (
        "beforeShellExecution",
        "beforeMCPExecution",
    ):
        sys.exit(0)
else:
    hook_event = payload.get("hook_event_name")
    if isinstance(hook_event, str) and hook_event and hook_event != "PermissionRequest":
        sys.exit(0)

def first_non_empty_str(*vals):
    for v in vals:
        if isinstance(v, str):
            s = v.strip()
            if s:
                return s
    return ""

pane_id = first_non_empty_str(
    os.environ.get("HERDR_PANE_ID"),
    os.environ.get("HC_TERMINAL"),
)
session_id = first_non_empty_str(
    payload.get("session_id"),
    payload.get("conversationId"),
    payload.get("conversation_id"),
    os.environ.get("CODEX_THREAD_ID"),
)
if harness == "cursor" and not session_id:
    transcript = os.environ.get("CURSOR_TRANSCRIPT_PATH") or ""
    base = os.path.basename(transcript)
    if base.endswith(".jsonl"):
        base = base[: -len(".jsonl")]
    session_id = base
cwd = first_non_empty_str(payload.get("cwd"), os.getcwd())

tool_call = payload.get("toolCall") if harness == "agy" else None
if isinstance(tool_call, dict):
    tool_name = first_non_empty_str(tool_call.get("name"), "Tool")
    tool_input = tool_call.get("args")
elif harness == "cursor" and payload.get("hook_event_name") == "beforeMCPExecution":
    tool_name = first_non_empty_str(payload.get("tool_name"), "MCP")
    raw_in = payload.get("tool_input")
    tool_input = raw_in
    if isinstance(raw_in, str) and raw_in.strip().startswith("{"):
        try:
            parsed_in = json.loads(raw_in)
            if isinstance(parsed_in, dict):
                tool_input = parsed_in
        except Exception:
            tool_input = {"input": raw_in}
    elif isinstance(raw_in, str):
        tool_input = {"input": raw_in}
    server = payload.get("mcp_server_name")
    if isinstance(server, str) and server.strip():
        if not isinstance(tool_input, dict):
            tool_input = {"input": tool_input}
        else:
            tool_input = dict(tool_input)
        tool_input.setdefault("server", server.strip())
elif harness == "cursor":
    tool_name = "Shell"
    command = first_non_empty_str(payload.get("command"))
    tool_input = {"command": command} if command else {}
else:
    tool_name = first_non_empty_str(
        payload.get("tool_name"),
        payload.get("tool"),
        payload.get("action"),
        "Permission",
    )
    tool_input = payload.get("tool_input")
    if tool_input is None:
        tool_input = payload.get("input")

def truncate_text(text, max_chars):
    text = text.strip()
    if len(text) <= max_chars:
        return text
    return text[: max(0, max_chars - 1)].rstrip() + "…"

def build_summary_and_detail(tool_name, tool_input, payload):
    summary = ""
    detail_lines = []
    if isinstance(tool_input, dict):
        for k in ("command", "cmd", "CommandLine", "file_path", "path", "Path", "TargetFile", "url", "query", "pattern", "description"):
            val = tool_input.get(k)
            if isinstance(val, str) and val.strip():
                summary = val.strip().splitlines()[0].strip()
                break
        for k, v in tool_input.items():
            if isinstance(v, str):
                rendered = v
            else:
                try:
                    rendered = json.dumps(v, ensure_ascii=False, indent=2)
                except Exception:
                    rendered = str(v)
            if "\n" in rendered:
                detail_lines.append(f"{k}:\n{rendered}")
            else:
                detail_lines.append(f"{k}: {rendered}")
    elif isinstance(tool_input, str) and tool_input.strip():
        summary = tool_input.strip().splitlines()[0].strip()
        detail_lines.append(tool_input.strip())
    else:
        for k in ("command", "reason", "message", "description"):
            val = payload.get(k)
            if isinstance(val, str) and val.strip():
                if not summary:
                    summary = val.strip().splitlines()[0].strip()
                detail_lines.append(f"{k}: {val.strip()}")

    if not summary:
        summary = tool_name
    detail = "\n".join(detail_lines)
    return truncate_text(summary, 160), truncate_text(detail, 2400)

summary, input_detail = build_summary_and_detail(tool_name, tool_input, payload)

now_ms = int(time.time() * 1000)
expires_at_ms = now_ms + 60_000
request_id = f"{harness}_{now_ms}_{os.getpid()}_{secrets.token_hex(4)}"

try:
    os.makedirs(approval_dir, mode=0o700, exist_ok=True)
    os.chmod(approval_dir, 0o700)
except Exception:
    exit_fallback(False)

req_path = os.path.join(approval_dir, f"{request_id}.req.json")
resp_path = os.path.join(approval_dir, f"{request_id}.resp.json")
tmp_path = os.path.join(approval_dir, f".{request_id}.req.tmp")

req_obj = {
    "request_id": request_id,
    "harness": harness,
    "pane_id": pane_id,
    "session_id": session_id,
    "cwd": cwd,
    "tool_name": tool_name,
    "summary": summary,
    "input_detail": input_detail,
    "created_at_ms": now_ms,
    "expires_at_ms": expires_at_ms,
}

def cleanup_files(*paths):
    for p in paths:
        try:
            os.remove(p)
        except FileNotFoundError:
            pass
        except Exception:
            pass

interrupted = False

def handle_signal(_signum, _frame):
    global interrupted
    interrupted = True
    cleanup_files(tmp_path, req_path)
    exit_fallback(True)

for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
    try:
        signal.signal(sig, handle_signal)
    except Exception:
        pass

try:
    fd = os.open(tmp_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(req_obj, f, ensure_ascii=False)
    os.replace(tmp_path, req_path)
except Exception:
    cleanup_files(tmp_path, req_path)
    exit_fallback(False)

deadline = time.monotonic() + 60.0
tick = 0
responded = False
try:
    while not interrupted and time.monotonic() < deadline:
        if os.path.exists(resp_path):
            try:
                with open(resp_path, "r", encoding="utf-8") as f:
                    resp = json.load(f)
            except Exception:
                resp = {}
            cleanup_files(req_path, resp_path)
            responded = True
            if not isinstance(resp, dict):
                exit_fallback(True)
            decision = str(resp.get("decision") or "").strip().lower()
            if decision == "allow":
                if harness == "agy":
                    sys.stdout.write(json.dumps({"decision": "allow"}))
                elif harness == "cursor":
                    sys.stdout.write(json.dumps({"permission": "allow"}))
                else:
                    sys.stdout.write(json.dumps({
                        "hookSpecificOutput": {
                            "hookEventName": "PermissionRequest",
                            "decision": {"behavior": "allow"},
                        }
                    }))
                sys.stdout.flush()
            elif decision == "deny":
                msg = str(resp.get("message") or "").strip() or "Denied from TermKite"
                if harness == "agy":
                    sys.stdout.write(json.dumps({"decision": "deny", "reason": msg}))
                elif harness == "cursor":
                    sys.stdout.write(json.dumps({
                        "permission": "deny",
                        "user_message": msg,
                        "agent_message": msg,
                    }))
                else:
                    sys.stdout.write(json.dumps({
                        "hookSpecificOutput": {
                            "hookEventName": "PermissionRequest",
                            "decision": {"behavior": "deny", "message": msg},
                        }
                    }))
                sys.stdout.flush()
            else:
                emit_fallback(True)
            sys.exit(0)

        tick += 1
        if tick % 7 == 0:
            cur_lease = read_lease_expiry(lease_file)
            if cur_lease is None or int(time.time()) > cur_lease + 5:
                cleanup_files(req_path)
                responded = True
                exit_fallback(True)

        time.sleep(0.15)
    if not responded:
        emit_fallback(True)
finally:
    cleanup_files(tmp_path, req_path)
PY
"#;

pub fn is_valid_request_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 96
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

pub fn normalize_decision(raw: &str) -> Option<&'static str> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "allow" => Some("allow"),
        "deny" => Some("deny"),
        "passthrough" => Some("passthrough"),
        _ => None,
    }
}

pub fn normalize_harnesses(harnesses: &[String]) -> Vec<&'static str> {
    if harnesses.is_empty() {
        return vec!["claude", "codex", "agy", "cursor"];
    }
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for raw in harnesses {
        let norm = crate::agents::Agent::identify(raw).and_then(crate::agents::Agent::hook);
        if let Some(h) = norm {
            if seen.insert(h) {
                out.push(h);
            }
        }
    }
    out
}

pub fn match_pending_approval_for_target(
    pending: &[PendingApproval],
    target_id: &str,
    bound_session_id: &str,
) -> Option<PendingApproval> {
    let target = target_id.trim();
    let sid = bound_session_id.trim();

    pending
        .iter()
        .filter(|req| {
            let req_pane = req.pane_id.trim();
            if !req_pane.is_empty() {
                !target.is_empty() && req_pane == target
            } else {
                !sid.is_empty() && req.session_id.trim() == sid
            }
        })
        .min_by_key(|req| req.created_at_ms)
        .cloned()
}

pub(crate) fn base64_encode(input: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(input.len().div_ceil(3) * 4);
    for chunk in input.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = if chunk.len() > 1 { chunk[1] as u32 } else { 0 };
        let b2 = if chunk.len() > 2 { chunk[2] as u32 } else { 0 };
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[((n >> 18) & 0x3f) as usize] as char);
        out.push(TABLE[((n >> 12) & 0x3f) as usize] as char);
        if chunk.len() > 1 {
            out.push(TABLE[((n >> 6) & 0x3f) as usize] as char);
        } else {
            out.push('=');
        }
        if chunk.len() > 2 {
            out.push(TABLE[(n & 0x3f) as usize] as char);
        } else {
            out.push('=');
        }
    }
    out
}

fn common_path_prefix() -> &'static str {
    r#"PATH="$PATH:/usr/bin:/usr/local/bin:/opt/homebrew/bin:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.npm-global/bin:$HOME/bin""#
}

fn python_status_helper() -> &'static str {
    r#"
import json
import os
import re
import shutil

home = os.path.expanduser("~")
script_path = os.path.join(home, ".local", "share", "termkite", "hooks", "approval-bridge.sh")
script_installed = os.path.isfile(script_path) and os.access(script_path, os.X_OK)
script_version = 0
if os.path.isfile(script_path):
    try:
        with open(script_path, "r", encoding="utf-8", errors="ignore") as f:
            head = f.read(512)
        m = re.search(r"TERMKITE_APPROVAL_BRIDGE_VERSION=(\d+)", head)
        if m:
            script_version = int(m.group(1))
    except Exception:
        pass

marker = "termkite/hooks/approval-bridge.sh"

def command_has_marker(entry):
    if not isinstance(entry, dict):
        return False
    cmd = entry.get("command")
    if isinstance(cmd, str) and marker in cmd:
        return True
    return has_marker_entry(entry)

def has_marker_entry(entry):
    if not isinstance(entry, dict):
        return False
    hooks = entry.get("hooks")
    if not isinstance(hooks, list):
        return False
    for h in hooks:
        if isinstance(h, dict):
            cmd = h.get("command")
            if isinstance(cmd, str) and marker in cmd:
                return True
    return False

def inspect_harness(harness, display_name, bin_name, config_rel):
    config_path = os.path.join(home, config_rel)
    cli_detected = bool(shutil.which(bin_name)) or os.path.isdir(os.path.dirname(config_path))
    installed = False
    note = ""
    if os.path.isfile(config_path):
        try:
            with open(config_path, "r", encoding="utf-8") as f:
                raw = f.read().strip()
            if raw:
                data = json.loads(raw)
                if isinstance(data, dict):
                    hooks_obj = data.get("hooks")
                    if isinstance(hooks_obj, dict):
                        pr = hooks_obj.get("PermissionRequest")
                        if isinstance(pr, list):
                            installed = any(has_marker_entry(item) for item in pr)
                else:
                    note = "配置根节点不是 JSON 对象"
        except Exception as e:
            note = f"配置 JSON 解析失败: {e}"
    return {
        "harness": harness,
        "display_name": display_name,
        "cli_detected": cli_detected,
        "installed": bool(installed and script_installed),
        "config_path": config_path,
        "hook_version": script_version if installed else 0,
        "note": note,
    }

def inspect_agy():
    config_path = os.path.join(home, ".gemini", "config", "hooks.json")
    cli_detected = bool(shutil.which("agy")) or os.path.isdir(os.path.dirname(config_path))
    hook_present = False
    note = ""
    if os.path.isfile(config_path):
        try:
            with open(config_path, "r", encoding="utf-8") as f:
                raw = f.read().strip()
            if raw:
                data = json.loads(raw)
                if isinstance(data, dict):
                    for hook_obj in data.values():
                        if isinstance(hook_obj, dict):
                            ptu = hook_obj.get("PreToolUse")
                            if isinstance(ptu, list) and any(has_marker_entry(item) for item in ptu):
                                hook_present = True
                                break
                else:
                    note = "配置根节点不是 JSON 对象"
        except Exception as e:
            note = f"配置 JSON 解析失败: {e}"
    installed = bool(hook_present and script_installed and script_version >= 2)
    if hook_present and script_installed and script_version < 2 and not note:
        note = "桥接脚本版本过旧，请重新启用更新"
    return {
        "harness": "agy",
        "display_name": "Antigravity",
        "cli_detected": cli_detected,
        "installed": installed,
        "config_path": config_path,
        "hook_version": script_version if hook_present else 0,
        "note": note,
    }

def inspect_cursor():
    config_path = os.path.join(home, ".cursor", "hooks.json")
    cli_detected = bool(shutil.which("cursor-agent")) or os.path.isdir(os.path.join(home, ".cursor"))
    hook_present = False
    note = ""
    if os.path.isfile(config_path):
        try:
            with open(config_path, "r", encoding="utf-8") as f:
                raw = f.read().strip()
            if raw:
                data = json.loads(raw)
                if isinstance(data, dict):
                    hooks_obj = data.get("hooks")
                    if isinstance(hooks_obj, dict):
                        for event in ("beforeShellExecution", "beforeMCPExecution"):
                            lst = hooks_obj.get(event)
                            if isinstance(lst, list) and any(command_has_marker(item) for item in lst):
                                hook_present = True
                                break
                else:
                    note = "配置根节点不是 JSON 对象"
        except Exception as e:
            note = f"配置 JSON 解析失败: {e}"
    installed = bool(hook_present and script_installed and script_version >= 3)
    if hook_present and script_installed and script_version < 3 and not note:
        note = "桥接脚本版本过旧，请重新启用更新"
    return {
        "harness": "cursor",
        "display_name": "Cursor",
        "cli_detected": cli_detected,
        "installed": installed,
        "config_path": config_path,
        "hook_version": script_version if hook_present else 0,
        "note": note,
    }

def build_status():
    return {
        "script_installed": script_installed,
        "script_path": script_path,
        "script_version": script_version,
        "python3_available": True,
        "harnesses": [
            inspect_harness("claude", "Claude Code", "claude", os.path.join(".claude", "settings.json")),
            inspect_harness("codex", "Codex CLI", "codex", os.path.join(".codex", "hooks.json")),
            inspect_agy(),
            inspect_cursor(),
        ],
    }
"#
}

pub fn build_status_script() -> String {
    let helper = python_status_helper();
    format!(
        r#"{path_prefix}
if ! command -v python3 >/dev/null 2>&1; then
  script_path="$HOME/.local/share/termkite/hooks/approval-bridge.sh"
  script_installed=false
  [ -x "$script_path" ] && script_installed=true
  printf '{{"script_installed":%s,"script_path":"%s","script_version":0,"python3_available":false,"harnesses":[{{"harness":"claude","display_name":"Claude Code","cli_detected":false,"installed":false,"config_path":"%s","hook_version":0,"note":"远端缺少 python3"}},{{"harness":"codex","display_name":"Codex CLI","cli_detected":false,"installed":false,"config_path":"%s","hook_version":0,"note":"远端缺少 python3"}},{{"harness":"agy","display_name":"Antigravity","cli_detected":false,"installed":false,"config_path":"%s","hook_version":0,"note":"远端缺少 python3"}},{{"harness":"cursor","display_name":"Cursor","cli_detected":false,"installed":false,"config_path":"%s","hook_version":0,"note":"远端缺少 python3"}}]}}\n' \
    "$script_installed" "$script_path" "$HOME/.claude/settings.json" "$HOME/.codex/hooks.json" "$HOME/.gemini/config/hooks.json" "$HOME/.cursor/hooks.json"
  exit 0
fi
python3 - <<'PY'
{helper}
print(json.dumps(build_status(), ensure_ascii=False))
PY"#,
        path_prefix = common_path_prefix(),
    )
}

pub fn build_install_script(harnesses: &[&str]) -> String {
    let script_b64 = base64_encode(APPROVAL_BRIDGE_SCRIPT.as_bytes());
    let targets_json = serde_json::to_string(harnesses).unwrap_or_else(|_| "[]".to_owned());
    let helper = python_status_helper();
    format!(
        r#"{path_prefix}
if ! command -v python3 >/dev/null 2>&1; then
  printf 'python3 is required on remote host to install TermKite approval bridge\n' >&2
  exit 1
fi
python3 - {b64} {targets} <<'PY'
import base64
import json
import sys

script_b64 = sys.argv[1]
targets = json.loads(sys.argv[2]) if len(sys.argv) > 2 else []
{helper}

def ensure_parent(path, mode=0o700):
    parent = os.path.dirname(path)
    os.makedirs(parent, mode=mode, exist_ok=True)

def atomic_write_text(path, content, mode=0o600):
    ensure_parent(path)
    if os.path.isfile(path):
        try:
            mode = os.stat(path).st_mode & 0o777
        except Exception:
            pass
    tmp = f"{{path}}.termkite.tmp.{{os.getpid()}}"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, mode)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(content)
        os.chmod(tmp, mode)
        os.replace(tmp, path)
    except Exception:
        try:
            os.remove(tmp)
        except Exception:
            pass
        raise

def backup_once(path):
    bak = f"{{path}}.termkite.bak"
    if os.path.isfile(path) and not os.path.exists(bak):
        with open(path, "rb") as src:
            raw = src.read()
        fd = os.open(bak, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "wb") as dst:
            dst.write(raw)

script_bytes = base64.b64decode(script_b64)
ensure_parent(script_path, 0o700)
tmp_script = f"{{script_path}}.tmp.{{os.getpid()}}"
fd = os.open(tmp_script, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o700)
with os.fdopen(fd, "wb") as f:
    f.write(script_bytes)
os.chmod(tmp_script, 0o700)
os.replace(tmp_script, script_path)
script_installed = True
script_version = {script_ver}

def merge_config(harness, config_rel):
    cfg_path = os.path.join(home, config_rel)
    data = {{}}
    if os.path.isfile(cfg_path):
        with open(cfg_path, "r", encoding="utf-8") as f:
            raw = f.read()
        if raw.strip():
            try:
                data = json.loads(raw)
            except Exception as e:
                sys.stderr.write(f"Invalid JSON in {{cfg_path}}: {{e}}\n")
                sys.exit(2)
            if not isinstance(data, dict):
                sys.stderr.write(f"Root value in {{cfg_path}} must be a JSON object\n")
                sys.exit(2)
        backup_once(cfg_path)

    hooks_obj = data.get("hooks")
    if hooks_obj is None:
        hooks_obj = {{}}
        data["hooks"] = hooks_obj
    elif not isinstance(hooks_obj, dict):
        sys.stderr.write(f"`hooks` in {{cfg_path}} must be a JSON object\n")
        sys.exit(2)

    pr_list = hooks_obj.get("PermissionRequest")
    if pr_list is None:
        pr_list = []
    elif not isinstance(pr_list, list):
        sys.stderr.write(f"`hooks.PermissionRequest` in {{cfg_path}} must be a JSON array\n")
        sys.exit(2)

    pr_list = [entry for entry in pr_list if not has_marker_entry(entry)]
    cmd_str = f"bash '{{script_path}}' {{harness}}"
    hook_obj = {{
        "type": "command",
        "command": cmd_str,
        "timeout": 75,
    }}
    if harness == "claude":
        new_entry = {{"matcher": ".*", "hooks": [hook_obj]}}
    else:
        new_entry = {{"hooks": [hook_obj]}}
    pr_list.append(new_entry)
    hooks_obj["PermissionRequest"] = pr_list

    atomic_write_text(cfg_path, json.dumps(data, indent=2, ensure_ascii=False) + "\n", 0o600)

def merge_agy_config():
    cfg_path = os.path.join(home, ".gemini", "config", "hooks.json")
    data = {{}}
    if os.path.isfile(cfg_path):
        with open(cfg_path, "r", encoding="utf-8") as f:
            raw = f.read()
        if raw.strip():
            try:
                data = json.loads(raw)
            except Exception as e:
                sys.stderr.write(f"Invalid JSON in {{cfg_path}}: {{e}}\n")
                sys.exit(2)
            if not isinstance(data, dict):
                sys.stderr.write(f"Root value in {{cfg_path}} must be a JSON object\n")
                sys.exit(2)
        backup_once(cfg_path)

    data["termkite-approval-bridge"] = {{
        "PreToolUse": [
            {{
                "matcher": "run_command|write_file|edit_file|write_to_file|replace_file_content|multi_replace_file_content",
                "hooks": [
                    {{
                        "type": "command",
                        "command": f"bash '{{script_path}}' agy",
                        "timeout": 75,
                    }}
                ],
            }}
        ]
    }}
    atomic_write_text(cfg_path, json.dumps(data, indent=2, ensure_ascii=False) + "\n", 0o600)

def merge_cursor_config():
    cfg_path = os.path.join(home, ".cursor", "hooks.json")
    data = {{}}
    if os.path.isfile(cfg_path):
        with open(cfg_path, "r", encoding="utf-8") as f:
            raw = f.read()
        if raw.strip():
            try:
                data = json.loads(raw)
            except Exception as e:
                sys.stderr.write(f"Invalid JSON in {{cfg_path}}: {{e}}\n")
                sys.exit(2)
            if not isinstance(data, dict):
                sys.stderr.write(f"Root value in {{cfg_path}} must be a JSON object\n")
                sys.exit(2)
        backup_once(cfg_path)

    if "version" not in data:
        data["version"] = 1
    hooks_obj = data.get("hooks")
    if hooks_obj is None:
        hooks_obj = {{}}
        data["hooks"] = hooks_obj
    elif not isinstance(hooks_obj, dict):
        sys.stderr.write(f"`hooks` in {{cfg_path}} must be a JSON object\n")
        sys.exit(2)

    cmd_str = f"bash '{{script_path}}' cursor"
    hook_obj = {{"command": cmd_str, "timeout": 75}}
    for event in ("beforeShellExecution", "beforeMCPExecution"):
        lst = hooks_obj.get(event)
        if lst is None:
            lst = []
        elif not isinstance(lst, list):
            sys.stderr.write(f"`hooks.{{event}}` in {{cfg_path}} must be a JSON array\n")
            sys.exit(2)
        lst = [entry for entry in lst if not command_has_marker(entry)]
        lst.append(dict(hook_obj))
        hooks_obj[event] = lst

    atomic_write_text(cfg_path, json.dumps(data, indent=2, ensure_ascii=False) + "\n", 0o600)

for h in targets:
    if h == "claude":
        merge_config("claude", os.path.join(".claude", "settings.json"))
    elif h == "codex":
        merge_config("codex", os.path.join(".codex", "hooks.json"))
    elif h == "agy":
        merge_agy_config()
    elif h == "cursor":
        merge_cursor_config()

print(json.dumps(build_status(), ensure_ascii=False))
PY"#,
        path_prefix = common_path_prefix(),
        b64 = shell_quote(&script_b64),
        targets = shell_quote(&targets_json),
        script_ver = HOOK_SCRIPT_VERSION,
    )
}

pub fn build_uninstall_script(harnesses: &[&str]) -> String {
    let targets_json = serde_json::to_string(harnesses).unwrap_or_else(|_| "[]".to_owned());
    let helper = python_status_helper();
    format!(
        r#"{path_prefix}
if ! command -v python3 >/dev/null 2>&1; then
  printf 'python3 is required on remote host to uninstall TermKite approval bridge\n' >&2
  exit 1
fi
python3 - {targets} <<'PY'
import json
import sys

targets = json.loads(sys.argv[1]) if len(sys.argv) > 1 else []
{helper}

def atomic_write_text(path, content):
    mode = 0o600
    try:
        mode = os.stat(path).st_mode & 0o777
    except Exception:
        pass
    tmp = f"{{path}}.termkite.tmp.{{os.getpid()}}"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, mode)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        f.write(content)
    os.chmod(tmp, mode)
    os.replace(tmp, path)

def remove_from_config(config_rel):
    cfg_path = os.path.join(home, config_rel)
    if not os.path.isfile(cfg_path):
        return
    with open(cfg_path, "r", encoding="utf-8") as f:
        raw = f.read()
    if not raw.strip():
        return
    try:
        data = json.loads(raw)
    except Exception as e:
        sys.stderr.write(f"Invalid JSON in {{cfg_path}}: {{e}}\n")
        sys.exit(2)
    if not isinstance(data, dict):
        return
    hooks_obj = data.get("hooks")
    if not isinstance(hooks_obj, dict):
        return
    pr_list = hooks_obj.get("PermissionRequest")
    if not isinstance(pr_list, list):
        return
    filtered = [entry for entry in pr_list if not has_marker_entry(entry)]
    if len(filtered) == len(pr_list):
        return
    if filtered:
        hooks_obj["PermissionRequest"] = filtered
    else:
        hooks_obj.pop("PermissionRequest", None)
    atomic_write_text(cfg_path, json.dumps(data, indent=2, ensure_ascii=False) + "\n")

def remove_agy_config():
    cfg_path = os.path.join(home, ".gemini", "config", "hooks.json")
    if not os.path.isfile(cfg_path):
        return
    with open(cfg_path, "r", encoding="utf-8") as f:
        raw = f.read()
    if not raw.strip():
        return
    try:
        data = json.loads(raw)
    except Exception as e:
        sys.stderr.write(f"Invalid JSON in {{cfg_path}}: {{e}}\n")
        sys.exit(2)
    if not isinstance(data, dict):
        return
    changed = False
    if "termkite-approval-bridge" in data:
        data.pop("termkite-approval-bridge", None)
        changed = True
    for hook_obj in list(data.values()):
        if isinstance(hook_obj, dict) and isinstance(hook_obj.get("PreToolUse"), list):
            orig = hook_obj["PreToolUse"]
            filtered = [entry for entry in orig if not has_marker_entry(entry)]
            if len(filtered) != len(orig):
                changed = True
                if filtered:
                    hook_obj["PreToolUse"] = filtered
                else:
                    hook_obj.pop("PreToolUse", None)
    if changed:
        atomic_write_text(cfg_path, json.dumps(data, indent=2, ensure_ascii=False) + "\n")

def remove_cursor_config():
    cfg_path = os.path.join(home, ".cursor", "hooks.json")
    if not os.path.isfile(cfg_path):
        return
    with open(cfg_path, "r", encoding="utf-8") as f:
        raw = f.read()
    if not raw.strip():
        return
    try:
        data = json.loads(raw)
    except Exception as e:
        sys.stderr.write(f"Invalid JSON in {{cfg_path}}: {{e}}\n")
        sys.exit(2)
    if not isinstance(data, dict):
        return
    hooks_obj = data.get("hooks")
    if not isinstance(hooks_obj, dict):
        return
    changed = False
    for event in ("beforeShellExecution", "beforeMCPExecution"):
        lst = hooks_obj.get(event)
        if not isinstance(lst, list):
            continue
        filtered = [entry for entry in lst if not command_has_marker(entry)]
        if len(filtered) == len(lst):
            continue
        changed = True
        if filtered:
            hooks_obj[event] = filtered
        else:
            hooks_obj.pop(event, None)
    if changed:
        atomic_write_text(cfg_path, json.dumps(data, indent=2, ensure_ascii=False) + "\n")

for h in targets:
    if h == "claude":
        remove_from_config(os.path.join(".claude", "settings.json"))
    elif h == "codex":
        remove_from_config(os.path.join(".codex", "hooks.json"))
    elif h == "agy":
        remove_agy_config()
    elif h == "cursor":
        remove_cursor_config()

st = build_status()
still_used = any(
    item["hook_version"] > 0 or ("解析失败" in item["note"])
    for item in st["harnesses"]
)

if not still_used:
    for p in (
        script_path,
        os.path.join(os.environ.get("XDG_CACHE_HOME") or os.path.join(home, ".cache"), "termkite", "approvals", "client.lease"),
    ):
        try:
            os.remove(p)
        except FileNotFoundError:
            pass
    script_installed = False
    script_version = 0

print(json.dumps(build_status(), ensure_ascii=False))
PY"#,
        path_prefix = common_path_prefix(),
        targets = shell_quote(&targets_json),
    )
}

pub fn build_lease_and_list_script(lease_ttl_secs: u64) -> String {
    format!(
        r#"script="$HOME/.local/share/termkite/hooks/approval-bridge.sh"
if [ ! -x "$script" ]; then
  printf '{{"installed":false,"pending":[]}}\n'
  exit 0
fi
if ! command -v python3 >/dev/null 2>&1; then
  printf '{{"installed":false,"pending":[]}}\n'
  exit 0
fi
python3 - {ttl} <<'PY'
import glob
import json
import os
import sys
import time

ttl = int(sys.argv[1])
home = os.path.expanduser("~")
cache_base = os.environ.get("XDG_CACHE_HOME") or os.path.join(home, ".cache")
approval_dir = os.path.join(cache_base, "termkite", "approvals")
os.makedirs(approval_dir, mode=0o700, exist_ok=True)
try:
    os.chmod(approval_dir, 0o700)
except Exception:
    pass

lease_path = os.path.join(approval_dir, "client.lease")
lease_tmp = os.path.join(approval_dir, f".client.lease.tmp.{{os.getpid()}}")
lease_exp = int(time.time()) + ttl
fd = os.open(lease_tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, "w", encoding="utf-8") as f:
    f.write(str(lease_exp))
os.replace(lease_tmp, lease_path)

now_ms = int(time.time() * 1000)
pending = []
for req_path in sorted(glob.glob(os.path.join(approval_dir, "*.req.json"))):
    try:
        with open(req_path, "r", encoding="utf-8") as f:
            item = json.load(f)
    except Exception:
        continue
    if not isinstance(item, dict):
        continue
    exp = int(item.get("expires_at_ms") or 0)
    if exp > 0 and exp < now_ms - 5000:
        try:
            os.remove(req_path)
        except Exception:
            pass
        continue
    if exp > 0 and exp < now_ms:
        continue
    pending.append(item)

print(json.dumps({{"installed": True, "pending": pending}}, ensure_ascii=False))
PY"#,
        ttl = lease_ttl_secs,
    )
}

pub fn build_respond_script(
    request_id: &str,
    decision: &str,
    message: &str,
) -> Result<String, String> {
    if !is_valid_request_id(request_id) {
        return Err("Invalid approval request_id".to_owned());
    }
    let norm_decision =
        normalize_decision(decision).ok_or_else(|| format!("Unsupported decision: {decision}"))?;
    let payload_json = serde_json::to_string(&json!({
        "decision": norm_decision,
        "message": message.trim(),
    }))
    .map_err(|e| format!("Failed to encode approval decision: {e}"))?;

    Ok(format!(
        r#"if ! command -v python3 >/dev/null 2>&1; then
  printf 'python3 is required on remote host\n' >&2
  exit 1
fi
python3 - {req_id} {payload} <<'PY'
import json
import os
import sys

req_id = sys.argv[1]
payload = json.loads(sys.argv[2])
home = os.path.expanduser("~")
cache_base = os.environ.get("XDG_CACHE_HOME") or os.path.join(home, ".cache")
approval_dir = os.path.join(cache_base, "termkite", "approvals")
req_path = os.path.join(approval_dir, f"{{req_id}}.req.json")
resp_path = os.path.join(approval_dir, f"{{req_id}}.resp.json")

if not os.path.isfile(req_path):
    print(json.dumps({{
        "delivered": False,
        "status": "not_found",
        "message": "审批请求已过期或已在终端处理",
    }}, ensure_ascii=False))
    sys.exit(0)

tmp_path = os.path.join(approval_dir, f".{{req_id}}.resp.tmp.{{os.getpid()}}")
fd = os.open(tmp_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, "w", encoding="utf-8") as f:
    json.dump(payload, f, ensure_ascii=False)
os.chmod(tmp_path, 0o600)
os.replace(tmp_path, resp_path)

print(json.dumps({{
    "delivered": True,
    "status": "delivered",
    "message": "",
}}, ensure_ascii=False))
PY"#,
        req_id = shell_quote(request_id),
        payload = shell_quote(&payload_json),
    ))
}

async fn run_checked_sh(
    handle: &Handle<ClientHandler>,
    script: &str,
    timeout: Duration,
    label: &str,
) -> Result<String, String> {
    let cmd = format!("/bin/sh -c {}", shell_quote(script));
    let out = exec_on_handle_status(handle, &cmd, timeout).await?;
    match out.exit_code {
        Some(0) | None => Ok(out.stdout),
        Some(code) => {
            let err = out.stderr.trim();
            if err.is_empty() {
                Err(format!("{label} exited with code {code}"))
            } else {
                Err(err.to_owned())
            }
        }
    }
}

pub async fn get_bridge_status(
    handle: &Handle<ClientHandler>,
) -> Result<ApprovalBridgeStatus, String> {
    let script = build_status_script();
    let stdout = run_checked_sh(
        handle,
        &script,
        Duration::from_secs(6),
        "approval bridge status",
    )
    .await?;
    serde_json::from_str::<ApprovalBridgeStatus>(stdout.trim())
        .map_err(|e| format!("Invalid approval bridge status JSON: {e}"))
}

pub async fn install_bridge(
    handle: &Handle<ClientHandler>,
    harnesses: &[String],
) -> Result<ApprovalBridgeStatus, String> {
    let norm = normalize_harnesses(harnesses);
    if norm.is_empty() {
        return Err("No supported harnesses selected (claude, codex, agy, cursor)".to_owned());
    }
    let script = build_install_script(&norm);
    let stdout = run_checked_sh(
        handle,
        &script,
        Duration::from_secs(8),
        "install approval bridge",
    )
    .await?;
    serde_json::from_str::<ApprovalBridgeStatus>(stdout.trim())
        .map_err(|e| format!("Invalid approval bridge install JSON: {e}"))
}

pub async fn uninstall_bridge(
    handle: &Handle<ClientHandler>,
    harnesses: &[String],
) -> Result<ApprovalBridgeStatus, String> {
    let norm = normalize_harnesses(harnesses);
    if norm.is_empty() {
        return Err("No supported harnesses selected (claude, codex, agy, cursor)".to_owned());
    }
    let script = build_uninstall_script(&norm);
    let stdout = run_checked_sh(
        handle,
        &script,
        Duration::from_secs(8),
        "uninstall approval bridge",
    )
    .await?;
    serde_json::from_str::<ApprovalBridgeStatus>(stdout.trim())
        .map_err(|e| format!("Invalid approval bridge uninstall JSON: {e}"))
}

#[derive(Debug, Deserialize)]
struct LeaseListOutput {
    #[serde(default)]
    installed: bool,
    #[serde(default)]
    pending: Vec<PendingApproval>,
}

pub async fn refresh_lease_and_list_pending(
    handle: &Handle<ClientHandler>,
) -> Result<(bool, Vec<PendingApproval>), String> {
    let script = build_lease_and_list_script(LEASE_TTL_SECS);
    let cmd = format!("/bin/sh -c {}", shell_quote(&script));
    let stdout = exec_on_handle(handle, &cmd, Duration::from_secs(4)).await?;
    let parsed: LeaseListOutput = serde_json::from_str(stdout.trim())
        .map_err(|e| format!("Invalid approval list JSON: {e}"))?;
    Ok((parsed.installed, parsed.pending))
}

pub async fn respond_approval(
    handle: &Handle<ClientHandler>,
    request_id: &str,
    decision: &str,
    message: &str,
) -> Result<ApprovalDecisionResult, String> {
    let script = build_respond_script(request_id, decision, message)?;
    let stdout =
        run_checked_sh(handle, &script, Duration::from_secs(5), "respond approval").await?;
    serde_json::from_str::<ApprovalDecisionResult>(stdout.trim())
        .map_err(|e| format!("Invalid approval decision JSON: {e}"))
}

pub fn parse_harnesses_json(raw: &str) -> Vec<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Vec::new();
    }
    serde_json::from_str::<Vec<String>>(trimmed).unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::Value;
    use std::fs;
    use std::io::Write;
    use std::path::PathBuf;
    use std::process::{Command, Stdio};
    use std::time::{SystemTime, UNIX_EPOCH};

    struct TempEnv {
        root: PathBuf,
        home: PathBuf,
        cache: PathBuf,
    }

    impl TempEnv {
        fn new(label: &str) -> Self {
            let nanos = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .unwrap()
                .as_nanos();
            let root = std::env::temp_dir().join(format!(
                "termkite_ab_test_{label}_{}_{}",
                std::process::id(),
                nanos
            ));
            let home = root.join("home");
            let cache = root.join("cache");
            fs::create_dir_all(&home).unwrap();
            fs::create_dir_all(&cache).unwrap();
            Self { root, home, cache }
        }

        fn run_sh(&self, script: &str) -> std::process::Output {
            Command::new("/bin/sh")
                .arg("-c")
                .arg(script)
                .env("HOME", &self.home)
                .env("XDG_CACHE_HOME", &self.cache)
                .output()
                .expect("failed to run /bin/sh")
        }
    }

    impl Drop for TempEnv {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.root);
        }
    }

    #[test]
    fn validation_and_target_matching_are_strict() {
        assert!(is_valid_request_id("claude_1700000000000_123_deadbeef"));
        assert!(is_valid_request_id("req-1_A"));
        assert!(!is_valid_request_id(""));
        assert!(!is_valid_request_id("../evil"));
        assert!(!is_valid_request_id("a/b"));
        assert!(!is_valid_request_id(&"x".repeat(97)));

        assert_eq!(normalize_decision(" ALLOW "), Some("allow"));
        assert_eq!(normalize_decision("Deny"), Some("deny"));
        assert_eq!(normalize_decision("passthrough"), Some("passthrough"));
        assert_eq!(normalize_decision("other"), None);

        assert_eq!(
            normalize_harnesses(&[]),
            vec!["claude", "codex", "agy", "cursor"]
        );
        assert_eq!(
            normalize_harnesses(&[
                "codex".into(),
                "claude".into(),
                "antigravity".into(),
                "agy".into(),
                "cursor-agent".into(),
                "codex".into(),
            ]),
            vec!["codex", "claude", "agy", "cursor"]
        );
        assert!(normalize_harnesses(&["unknown".into()]).is_empty());

        let pending = vec![
            PendingApproval {
                request_id: "r_pane_b".into(),
                pane_id: "w1:p2".into(),
                session_id: "sess-a".into(),
                cwd: "/tmp/shared".into(),
                created_at_ms: 10,
                ..Default::default()
            },
            PendingApproval {
                request_id: "r_pane_a_later".into(),
                pane_id: "w1:p1".into(),
                session_id: "sess-a".into(),
                cwd: "/tmp/shared".into(),
                created_at_ms: 200,
                ..Default::default()
            },
            PendingApproval {
                request_id: "r_pane_a_first".into(),
                pane_id: "w1:p1".into(),
                session_id: "sess-a".into(),
                cwd: "/tmp/shared".into(),
                created_at_ms: 100,
                ..Default::default()
            },
            PendingApproval {
                request_id: "r_sid_only".into(),
                pane_id: String::new(),
                session_id: "sess-only".into(),
                cwd: "/tmp/shared".into(),
                created_at_ms: 50,
                ..Default::default()
            },
        ];

        // Exact pane match picks earliest created_at_ms
        assert_eq!(
            match_pending_approval_for_target(&pending, "w1:p1", "sess-a").map(|p| p.request_id),
            Some("r_pane_a_first".into())
        );
        // Never cross-matches another pane even when session_id matches
        assert_eq!(
            match_pending_approval_for_target(&pending, "w1:p99", "sess-a"),
            None
        );
        // Empty pane_id falls back to bound session_id
        assert_eq!(
            match_pending_approval_for_target(&pending, "w1:p99", "sess-only")
                .map(|p| p.request_id),
            Some("r_sid_only".into())
        );
        // Never matches by cwd alone when both pane_id and session_id don't match
        assert_eq!(
            match_pending_approval_for_target(&pending, "w1:p99", ""),
            None
        );
    }

    #[test]
    fn install_merge_idempotency_backup_and_uninstall_preserve_existing_hooks() {
        let env = TempEnv::new("install");
        let claude_dir = env.home.join(".claude");
        let codex_dir = env.home.join(".codex");
        fs::create_dir_all(&claude_dir).unwrap();
        fs::create_dir_all(&codex_dir).unwrap();

        let claude_cfg = claude_dir.join("settings.json");
        let original_claude = serde_json::json!({
            "theme": "dark",
            "hooks": {
                "SessionStart": [
                    {
                        "matcher": ".*",
                        "hooks": [{"type": "command", "command": "bash '/home/u/.claude/hooks/herdr-agent-state.sh' session"}]
                    }
                ],
                "PermissionRequest": [
                    {
                        "matcher": "Read",
                        "hooks": [{"type": "command", "command": "echo custom-user-hook"}]
                    }
                ]
            }
        });
        fs::write(
            &claude_cfg,
            serde_json::to_string_pretty(&original_claude).unwrap(),
        )
        .unwrap();

        let codex_cfg = codex_dir.join("hooks.json");
        let original_codex = serde_json::json!({
            "hooks": {
                "SessionStart": [
                    {
                        "hooks": [{"type": "command", "command": "bash '/home/u/.codex/herdr-agent-state.sh' session"}]
                    }
                ]
            }
        });
        fs::write(
            &codex_cfg,
            serde_json::to_string_pretty(&original_codex).unwrap(),
        )
        .unwrap();

        // Install both
        let out1 = env.run_sh(&build_install_script(&["claude", "codex"]));
        assert!(
            out1.status.success(),
            "stderr: {}",
            String::from_utf8_lossy(&out1.stderr)
        );
        let st1: ApprovalBridgeStatus = serde_json::from_slice(&out1.stdout).unwrap();
        assert!(st1.script_installed);
        assert!(st1.python3_available);
        assert_eq!(st1.script_version, HOOK_SCRIPT_VERSION);
        assert!(
            st1.harnesses
                .iter()
                .find(|h| h.harness == "claude")
                .unwrap()
                .installed
        );
        assert!(
            st1.harnesses
                .iter()
                .find(|h| h.harness == "codex")
                .unwrap()
                .installed
        );
        assert!(
            !st1.harnesses
                .iter()
                .find(|h| h.harness == "agy")
                .unwrap()
                .installed
        );
        assert!(claude_dir.join("settings.json.termkite.bak").is_file());
        assert!(codex_dir.join("hooks.json.termkite.bak").is_file());

        // Re-install is idempotent (no duplicate TermKite entries)
        let out2 = env.run_sh(&build_install_script(&["claude", "codex"]));
        assert!(out2.status.success());
        let parsed_claude: Value =
            serde_json::from_str(&fs::read_to_string(&claude_cfg).unwrap()).unwrap();
        assert_eq!(parsed_claude["theme"], "dark");
        assert_eq!(
            parsed_claude["hooks"]["SessionStart"]
                .as_array()
                .unwrap()
                .len(),
            1
        );
        assert_eq!(
            parsed_claude["hooks"]["PermissionRequest"]
                .as_array()
                .unwrap()
                .len(),
            2
        );

        // Uninstall claude only -> script stays for codex
        let out3 = env.run_sh(&build_uninstall_script(&["claude"]));
        assert!(out3.status.success());
        let st3: ApprovalBridgeStatus = serde_json::from_slice(&out3.stdout).unwrap();
        assert!(st3.script_installed);
        assert!(
            !st3.harnesses
                .iter()
                .find(|h| h.harness == "claude")
                .unwrap()
                .installed
        );
        assert!(
            st3.harnesses
                .iter()
                .find(|h| h.harness == "codex")
                .unwrap()
                .installed
        );

        let parsed_claude_after: Value =
            serde_json::from_str(&fs::read_to_string(&claude_cfg).unwrap()).unwrap();
        let pr_after = parsed_claude_after["hooks"]["PermissionRequest"]
            .as_array()
            .unwrap();
        assert_eq!(pr_after.len(), 1);
        assert_eq!(pr_after[0]["matcher"], "Read");

        // Uninstall codex -> script & lease removed, Herdr SessionStart preserved
        let out4 = env.run_sh(&build_uninstall_script(&["codex"]));
        assert!(out4.status.success());
        let st4: ApprovalBridgeStatus = serde_json::from_slice(&out4.stdout).unwrap();
        assert!(!st4.script_installed);
        assert!(!PathBuf::from(&st4.script_path).exists());
        let parsed_codex_after: Value =
            serde_json::from_str(&fs::read_to_string(&codex_cfg).unwrap()).unwrap();
        assert_eq!(
            parsed_codex_after["hooks"]["SessionStart"]
                .as_array()
                .unwrap()
                .len(),
            1
        );
        assert!(parsed_codex_after["hooks"]
            .get("PermissionRequest")
            .is_none());
    }

    #[test]
    fn install_refuses_corrupt_json_without_overwriting() {
        let env = TempEnv::new("bad_json");
        let claude_dir = env.home.join(".claude");
        fs::create_dir_all(&claude_dir).unwrap();
        let claude_cfg = claude_dir.join("settings.json");
        fs::write(&claude_cfg, "{ invalid json !!!").unwrap();

        let out = env.run_sh(&build_install_script(&["claude"]));
        assert!(!out.status.success());
        assert_eq!(
            fs::read_to_string(&claude_cfg).unwrap(),
            "{ invalid json !!!"
        );
        assert!(!claude_dir.join("settings.json.termkite.bak").exists());
    }

    #[test]
    fn hook_falls_back_immediately_without_lease_and_bridges_allow_deny_passthrough() {
        let env = TempEnv::new("e2e_hook");
        let install_out = env.run_sh(&build_install_script(&["claude", "codex"]));
        assert!(install_out.status.success());
        let st: ApprovalBridgeStatus = serde_json::from_slice(&install_out.stdout).unwrap();
        let script_path = st.script_path;
        let approval_dir = env.cache.join("termkite").join("approvals");

        let sample_payload = serde_json::json!({
            "hook_event_name": "PermissionRequest",
            "session_id": "sess-123",
            "cwd": "/repo/app",
            "tool_name": "Bash",
            "tool_input": {"command": "cargo test --locked"}
        })
        .to_string();

        // 1. Missing lease -> immediate exit 0, empty stdout
        let mut child_no_lease = Command::new(&script_path)
            .arg("claude")
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .env("HERDR_PANE_ID", "w1:p1")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_no_lease
            .stdin
            .as_mut()
            .unwrap()
            .write_all(sample_payload.as_bytes())
            .unwrap();
        let out_no_lease = child_no_lease.wait_with_output().unwrap();
        assert!(out_no_lease.status.success());
        assert!(out_no_lease.stdout.is_empty());

        // 2. Expired lease -> immediate exit 0, empty stdout
        fs::create_dir_all(&approval_dir).unwrap();
        fs::write(approval_dir.join("client.lease"), "1000").unwrap();
        let mut child_expired = Command::new(&script_path)
            .arg("codex")
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_expired
            .stdin
            .as_mut()
            .unwrap()
            .write_all(sample_payload.as_bytes())
            .unwrap();
        let out_expired = child_expired.wait_with_output().unwrap();
        assert!(out_expired.status.success());
        assert!(out_expired.stdout.is_empty());

        // 3. Active lease -> allow / deny / passthrough roundtrips
        for (harness, decision, msg) in [
            ("claude", "allow", ""),
            ("codex", "deny", "Blocked on mobile"),
            ("claude", "passthrough", ""),
        ] {
            let lease_out = env.run_sh(&build_lease_and_list_script(20));
            assert!(lease_out.status.success());

            let mut hook_child = Command::new(&script_path)
                .arg(harness)
                .env("HOME", &env.home)
                .env("XDG_CACHE_HOME", &env.cache)
                .env("HERDR_PANE_ID", "w1:p7")
                .stdin(Stdio::piped())
                .stdout(Stdio::piped())
                .stderr(Stdio::piped())
                .spawn()
                .unwrap();
            {
                let mut stdin = hook_child.stdin.take().unwrap();
                stdin.write_all(sample_payload.as_bytes()).unwrap();
            }

            // Poll until .req.json appears via build_lease_and_list_script
            let mut found_req: Option<PendingApproval> = None;
            for _ in 0..40 {
                let list_out = env.run_sh(&build_lease_and_list_script(20));
                if list_out.status.success() {
                    let parsed: LeaseListOutput = serde_json::from_slice(&list_out.stdout).unwrap();
                    if let Some(first) = parsed.pending.into_iter().next() {
                        found_req = Some(first);
                        break;
                    }
                }
                std::thread::sleep(Duration::from_millis(50));
            }
            if found_req.is_none() {
                let _ = hook_child.kill();
                let dbg = hook_child.wait_with_output().unwrap();
                let files: Vec<_> = fs::read_dir(&approval_dir)
                    .map(|rd| rd.filter_map(Result::ok).map(|e| e.file_name()).collect())
                    .unwrap_or_default();
                panic!(
                    "hook did not create .req.json; status={:?}, stdout={:?}, stderr={:?}, files={:?}",
                    dbg.status,
                    String::from_utf8_lossy(&dbg.stdout),
                    String::from_utf8_lossy(&dbg.stderr),
                    files,
                );
            }
            let req = found_req.unwrap();
            assert_eq!(req.harness, harness);
            assert_eq!(req.pane_id, "w1:p7");
            assert_eq!(req.session_id, "sess-123");
            assert_eq!(req.tool_name, "Bash");
            assert!(req.summary.contains("cargo test --locked"));

            let respond_script = build_respond_script(&req.request_id, decision, msg).unwrap();
            let resp_out = env.run_sh(&respond_script);
            assert!(resp_out.status.success());
            let resp_res: ApprovalDecisionResult =
                serde_json::from_slice(&resp_out.stdout).unwrap();
            assert!(resp_res.delivered);

            let hook_output = hook_child.wait_with_output().unwrap();
            assert!(hook_output.status.success());
            let stdout_str = String::from_utf8_lossy(&hook_output.stdout);
            if decision == "passthrough" {
                assert!(
                    stdout_str.trim().is_empty(),
                    "passthrough must emit empty stdout"
                );
            } else {
                let val: Value = serde_json::from_str(stdout_str.trim()).unwrap();
                assert_eq!(
                    val["hookSpecificOutput"]["hookEventName"],
                    "PermissionRequest"
                );
                if decision == "allow" {
                    assert_eq!(val["hookSpecificOutput"]["decision"]["behavior"], "allow");
                } else {
                    assert_eq!(val["hookSpecificOutput"]["decision"]["behavior"], "deny");
                    assert_eq!(
                        val["hookSpecificOutput"]["decision"]["message"],
                        "Blocked on mobile"
                    );
                }
            }

            // Both .req.json and .resp.json are cleaned up
            let after_out = env.run_sh(&build_lease_and_list_script(20));
            let after: LeaseListOutput = serde_json::from_slice(&after_out.stdout).unwrap();
            assert!(after.pending.is_empty());
        }
    }

    #[test]
    fn agy_install_merge_and_uninstall_preserve_herdr_hook() {
        let env = TempEnv::new("agy_install");
        let gemini_dir = env.home.join(".gemini").join("config");
        fs::create_dir_all(&gemini_dir).unwrap();
        let hooks_cfg = gemini_dir.join("hooks.json");

        let original = serde_json::json!({
            "herdr": {
                "PreInvocation": [
                    {
                        "type": "command",
                        "command": "bash '/home/u/.gemini/config/hooks/herdr-agent-state.sh' session",
                        "timeout": 10
                    }
                ]
            }
        });
        fs::write(&hooks_cfg, serde_json::to_string_pretty(&original).unwrap()).unwrap();

        let out1 = env.run_sh(&build_install_script(&["agy"]));
        assert!(
            out1.status.success(),
            "stderr: {}",
            String::from_utf8_lossy(&out1.stderr)
        );
        let st1: ApprovalBridgeStatus = serde_json::from_slice(&out1.stdout).unwrap();
        assert!(st1.script_installed);
        assert_eq!(st1.script_version, HOOK_SCRIPT_VERSION);
        assert!(
            st1.harnesses
                .iter()
                .find(|h| h.harness == "agy")
                .unwrap()
                .installed
        );
        assert!(gemini_dir.join("hooks.json.termkite.bak").is_file());

        // Idempotent reinstall + herdr untouched
        let out2 = env.run_sh(&build_install_script(&["agy"]));
        assert!(out2.status.success());
        let parsed: Value = serde_json::from_str(&fs::read_to_string(&hooks_cfg).unwrap()).unwrap();
        assert_eq!(
            parsed["herdr"]["PreInvocation"].as_array().unwrap().len(),
            1
        );
        let ptu = parsed["termkite-approval-bridge"]["PreToolUse"]
            .as_array()
            .unwrap();
        assert_eq!(ptu.len(), 1);
        assert!(ptu[0]["matcher"].as_str().unwrap().contains("run_command"));

        // Uninstall removes only termkite-approval-bridge and cleans up unused script
        let out3 = env.run_sh(&build_uninstall_script(&["agy"]));
        assert!(out3.status.success());
        let st3: ApprovalBridgeStatus = serde_json::from_slice(&out3.stdout).unwrap();
        assert!(!st3.script_installed);
        assert!(
            !st3.harnesses
                .iter()
                .find(|h| h.harness == "agy")
                .unwrap()
                .installed
        );
        let parsed_after: Value =
            serde_json::from_str(&fs::read_to_string(&hooks_cfg).unwrap()).unwrap();
        assert!(parsed_after.get("termkite-approval-bridge").is_none());
        assert_eq!(
            parsed_after["herdr"]["PreInvocation"]
                .as_array()
                .unwrap()
                .len(),
            1
        );
    }

    #[test]
    fn agy_hook_respects_protojson_lease_yolo_and_decisions() {
        let env = TempEnv::new("agy_e2e");
        let install_out = env.run_sh(&build_install_script(&["agy"]));
        assert!(install_out.status.success());
        let st: ApprovalBridgeStatus = serde_json::from_slice(&install_out.stdout).unwrap();
        let script_path = st.script_path;
        let approval_dir = env.cache.join("termkite").join("approvals");

        let agy_payload = serde_json::json!({
            "hookEventName": "PreToolUse",
            "conversationId": "conv-agy-42",
            "cwd": "/repo/termkite",
            "toolCall": {
                "id": "toolu_01",
                "name": "run_command",
                "args": {
                    "CommandLine": "cargo test --locked",
                    "WaitMsBeforeAsync": 5000
                }
            }
        })
        .to_string();

        // 1. Missing lease -> exits 0 with valid JSON `{}`
        let mut child_no_lease = Command::new(&script_path)
            .arg("agy")
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_no_lease
            .stdin
            .as_mut()
            .unwrap()
            .write_all(agy_payload.as_bytes())
            .unwrap();
        let out_no_lease = child_no_lease.wait_with_output().unwrap();
        assert!(out_no_lease.status.success());
        let v_no_lease: Value = serde_json::from_slice(&out_no_lease.stdout).unwrap();
        assert_eq!(v_no_lease, serde_json::json!({}));

        // 2. Active lease + YOLO ancestor flag -> exits 0 immediately with `{}` and no .req.json
        let lease_out = env.run_sh(&build_lease_and_list_script(20));
        assert!(lease_out.status.success());
        let mut child_yolo = Command::new("/bin/sh")
            .args([
                "-c",
                r#""$1" agy; :"#,
                "agy",
                &script_path,
                "--dangerously-skip-permissions",
            ])
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_yolo
            .stdin
            .as_mut()
            .unwrap()
            .write_all(agy_payload.as_bytes())
            .unwrap();
        let out_yolo = child_yolo.wait_with_output().unwrap();
        assert!(out_yolo.status.success());
        let v_yolo: Value = serde_json::from_slice(&out_yolo.stdout).unwrap();
        assert_eq!(v_yolo, serde_json::json!({}));

        let after_yolo: LeaseListOutput =
            serde_json::from_slice(&env.run_sh(&build_lease_and_list_script(20)).stdout).unwrap();
        assert!(after_yolo.pending.is_empty());

        // 3. Active lease + non-YOLO -> allow / deny / passthrough (-> ask)
        for (decision, msg) in [
            ("allow", ""),
            ("deny", "Blocked on mobile"),
            ("passthrough", ""),
        ] {
            let _ = env.run_sh(&build_lease_and_list_script(20));
            let mut hook_child = Command::new(&script_path)
                .arg("agy")
                .env("HOME", &env.home)
                .env("XDG_CACHE_HOME", &env.cache)
                .env("HERDR_PANE_ID", "w1:p9")
                .stdin(Stdio::piped())
                .stdout(Stdio::piped())
                .stderr(Stdio::piped())
                .spawn()
                .unwrap();
            {
                let mut stdin = hook_child.stdin.take().unwrap();
                stdin.write_all(agy_payload.as_bytes()).unwrap();
            }

            let mut found_req: Option<PendingApproval> = None;
            for _ in 0..40 {
                let list_out = env.run_sh(&build_lease_and_list_script(20));
                if list_out.status.success() {
                    let parsed: LeaseListOutput = serde_json::from_slice(&list_out.stdout).unwrap();
                    if let Some(first) = parsed.pending.into_iter().next() {
                        found_req = Some(first);
                        break;
                    }
                }
                std::thread::sleep(Duration::from_millis(50));
            }
            if found_req.is_none() {
                let _ = hook_child.kill();
                let dbg = hook_child.wait_with_output().unwrap();
                panic!(
                    "agy hook did not create .req.json; dir={:?} stderr={:?}",
                    approval_dir,
                    String::from_utf8_lossy(&dbg.stderr)
                );
            }
            let req = found_req.unwrap();
            assert_eq!(req.harness, "agy");
            assert_eq!(req.pane_id, "w1:p9");
            assert_eq!(req.session_id, "conv-agy-42");
            assert_eq!(req.tool_name, "run_command");
            assert!(req.summary.contains("cargo test --locked"));

            let respond_script = build_respond_script(&req.request_id, decision, msg).unwrap();
            let resp_out = env.run_sh(&respond_script);
            assert!(resp_out.status.success());

            let hook_output = hook_child.wait_with_output().unwrap();
            assert!(hook_output.status.success());
            let val: Value = serde_json::from_slice(&hook_output.stdout)
                .expect("agy hook stdout must always be valid JSON");
            match decision {
                "allow" => assert_eq!(val, serde_json::json!({"decision": "allow"})),
                "deny" => assert_eq!(
                    val,
                    serde_json::json!({"decision": "deny", "reason": "Blocked on mobile"})
                ),
                _ => assert_eq!(val, serde_json::json!({"decision": "ask"})),
            }
        }
    }

    #[test]
    fn cursor_install_preserves_other_hooks_and_roundtrips_permission() {
        let env = TempEnv::new("cursor_install");
        let cursor_dir = env.home.join(".cursor");
        fs::create_dir_all(&cursor_dir).unwrap();
        let hooks_cfg = cursor_dir.join("hooks.json");
        let original = serde_json::json!({
            "version": 1,
            "hooks": {
                "afterFileEdit": [{ "command": "./hooks/format.sh" }],
                "beforeShellExecution": [{ "command": "./hooks/audit.sh", "timeout": 5 }]
            }
        });
        fs::write(&hooks_cfg, serde_json::to_string_pretty(&original).unwrap()).unwrap();

        let out1 = env.run_sh(&build_install_script(&["cursor"]));
        assert!(
            out1.status.success(),
            "stderr: {}",
            String::from_utf8_lossy(&out1.stderr)
        );
        let st1: ApprovalBridgeStatus = serde_json::from_slice(&out1.stdout).unwrap();
        assert!(st1.script_installed);
        assert_eq!(st1.script_version, HOOK_SCRIPT_VERSION);
        let cursor_status = st1
            .harnesses
            .iter()
            .find(|h| h.harness == "cursor")
            .unwrap();
        assert!(cursor_status.installed);
        assert!(cursor_status.cli_detected);
        assert!(cursor_dir.join("hooks.json.termkite.bak").is_file());

        let out2 = env.run_sh(&build_install_script(&["cursor"]));
        assert!(out2.status.success());
        let parsed: Value = serde_json::from_str(&fs::read_to_string(&hooks_cfg).unwrap()).unwrap();
        assert_eq!(
            parsed["hooks"]["afterFileEdit"].as_array().unwrap().len(),
            1
        );
        let shell_hooks = parsed["hooks"]["beforeShellExecution"].as_array().unwrap();
        assert_eq!(shell_hooks.len(), 2);
        assert_eq!(shell_hooks[0]["command"], "./hooks/audit.sh");
        assert!(shell_hooks[1]["command"]
            .as_str()
            .unwrap()
            .contains("approval-bridge.sh"));
        assert_eq!(
            parsed["hooks"]["beforeMCPExecution"]
                .as_array()
                .unwrap()
                .len(),
            1
        );

        let script_path = st1.script_path.clone();
        let shell_payload = serde_json::json!({
            "hook_event_name": "beforeShellExecution",
            "conversation_id": "cur-sess-9",
            "command": "cargo test --locked",
            "cwd": "/repo/termkite",
            "sandbox": false
        })
        .to_string();

        let mut child_no_lease = Command::new(&script_path)
            .arg("cursor")
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_no_lease
            .stdin
            .as_mut()
            .unwrap()
            .write_all(shell_payload.as_bytes())
            .unwrap();
        let out_no_lease = child_no_lease.wait_with_output().unwrap();
        assert!(out_no_lease.status.success());
        let v_no_lease: Value = serde_json::from_slice(&out_no_lease.stdout).unwrap();
        assert_eq!(v_no_lease, serde_json::json!({"permission": "ask"}));

        let lease_out = env.run_sh(&build_lease_and_list_script(20));
        assert!(lease_out.status.success());
        let mut child_yolo = Command::new("/bin/sh")
            .args(["-c", r#""$1" cursor; :"#, "cursor", &script_path, "--yolo"])
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_yolo
            .stdin
            .as_mut()
            .unwrap()
            .write_all(shell_payload.as_bytes())
            .unwrap();
        let out_yolo = child_yolo.wait_with_output().unwrap();
        assert!(out_yolo.status.success());
        let v_yolo: Value = serde_json::from_slice(&out_yolo.stdout).unwrap();
        assert_eq!(v_yolo, serde_json::json!({"permission": "allow"}));
        let after_yolo: LeaseListOutput =
            serde_json::from_slice(&env.run_sh(&build_lease_and_list_script(20)).stdout).unwrap();
        assert!(after_yolo.pending.is_empty());

        let mcp_payload = serde_json::json!({
            "hook_event_name": "beforeMCPExecution",
            "conversation_id": "cur-sess-9",
            "tool_name": "create_issue",
            "mcp_server_name": "linear",
            "tool_input": "{\"title\":\"ship cursor\"}",
            "cwd": "/repo/termkite"
        })
        .to_string();
        for (decision, msg, payload) in [
            ("allow", "", shell_payload.as_str()),
            ("deny", "Blocked on mobile", shell_payload.as_str()),
            ("passthrough", "", mcp_payload.as_str()),
        ] {
            let _ = env.run_sh(&build_lease_and_list_script(20));
            let mut hook_child = Command::new(&script_path)
                .arg("cursor")
                .env("HOME", &env.home)
                .env("XDG_CACHE_HOME", &env.cache)
                .env("HERDR_PANE_ID", "w1:p4")
                .env(
                    "CURSOR_TRANSCRIPT_PATH",
                    "/home/u/.cursor/projects/p/agent-transcripts/cur-from-env/cur-from-env.jsonl",
                )
                .stdin(Stdio::piped())
                .stdout(Stdio::piped())
                .stderr(Stdio::piped())
                .spawn()
                .unwrap();
            {
                let mut stdin = hook_child.stdin.take().unwrap();
                stdin.write_all(payload.as_bytes()).unwrap();
            }
            let mut found_req: Option<PendingApproval> = None;
            for _ in 0..40 {
                let list_out = env.run_sh(&build_lease_and_list_script(20));
                if list_out.status.success() {
                    let parsed: LeaseListOutput = serde_json::from_slice(&list_out.stdout).unwrap();
                    if let Some(first) = parsed.pending.into_iter().next() {
                        found_req = Some(first);
                        break;
                    }
                }
                std::thread::sleep(Duration::from_millis(50));
            }
            if found_req.is_none() {
                let _ = hook_child.kill();
                let dbg = hook_child.wait_with_output().unwrap();
                panic!(
                    "cursor hook did not create .req.json; stdout={:?} stderr={:?}",
                    String::from_utf8_lossy(&dbg.stdout),
                    String::from_utf8_lossy(&dbg.stderr)
                );
            }
            let req = found_req.unwrap();
            assert_eq!(req.harness, "cursor");
            assert_eq!(req.pane_id, "w1:p4");
            assert_eq!(req.session_id, "cur-sess-9");
            if decision == "passthrough" {
                assert_eq!(req.tool_name, "create_issue");
                assert!(req.summary.contains("ship cursor") || req.input_detail.contains("linear"));
            } else {
                assert_eq!(req.tool_name, "Shell");
                assert!(req.summary.contains("cargo test --locked"));
            }

            let respond_script = build_respond_script(&req.request_id, decision, msg).unwrap();
            let resp_out = env.run_sh(&respond_script);
            assert!(
                resp_out.status.success(),
                "{}",
                String::from_utf8_lossy(&resp_out.stderr)
            );
            let hook_output = hook_child.wait_with_output().unwrap();
            assert!(hook_output.status.success());
            let val: Value = serde_json::from_slice(&hook_output.stdout)
                .expect("cursor hook stdout must be valid JSON");
            match decision {
                "allow" => assert_eq!(val, serde_json::json!({"permission": "allow"})),
                "deny" => assert_eq!(
                    val,
                    serde_json::json!({
                        "permission": "deny",
                        "user_message": "Blocked on mobile",
                        "agent_message": "Blocked on mobile"
                    })
                ),
                _ => assert_eq!(val, serde_json::json!({"permission": "ask"})),
            }
        }

        let mut child_other = Command::new(&script_path)
            .arg("cursor")
            .env("HOME", &env.home)
            .env("XDG_CACHE_HOME", &env.cache)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        child_other
            .stdin
            .as_mut()
            .unwrap()
            .write_all(br#"{"hook_event_name":"sessionStart","conversation_id":"cur-sess-9"}"#)
            .unwrap();
        let out_other = child_other.wait_with_output().unwrap();
        assert!(out_other.status.success());
        assert!(out_other.stdout.is_empty());

        let out3 = env.run_sh(&build_uninstall_script(&["cursor"]));
        assert!(
            out3.status.success(),
            "{}",
            String::from_utf8_lossy(&out3.stderr)
        );
        let st3: ApprovalBridgeStatus = serde_json::from_slice(&out3.stdout).unwrap();
        assert!(!st3.script_installed);
        assert!(
            !st3.harnesses
                .iter()
                .find(|h| h.harness == "cursor")
                .unwrap()
                .installed
        );
        let parsed_after: Value =
            serde_json::from_str(&fs::read_to_string(&hooks_cfg).unwrap()).unwrap();
        assert_eq!(
            parsed_after["hooks"]["afterFileEdit"]
                .as_array()
                .unwrap()
                .len(),
            1
        );
        assert_eq!(
            parsed_after["hooks"]["beforeShellExecution"]
                .as_array()
                .unwrap()
                .len(),
            1
        );
        assert_eq!(
            parsed_after["hooks"]["beforeShellExecution"][0]["command"],
            "./hooks/audit.sh"
        );
        assert!(parsed_after["hooks"].get("beforeMCPExecution").is_none());
    }
}
