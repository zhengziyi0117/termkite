#!/usr/bin/env python3
# TERMKITE_DAEMON_VERSION=2
"""TermKite lightweight remote AI daemon.

Exposes a unified local Unix domain socket (0600, zero TCP ports) speaking
JSON-RPC + monotonic seq event streams to TermKite over SSH, while keeping
child harness processes alive across SSH disconnects and normalizing:
  - Standard ACP CLIs (`agy acp`, `cursor-agent acp`, or any ACP server)
  - Codex App Server (`codex app-server proxy` / `codex app-server --stdio`)
  - Claude Code (`claude --print --input-format stream-json --output-format stream-json ...`)

Privacy & security:
  - Never listens on TCP/UDP.
  - Never modifies user CLI configs or injects hooks.
  - Never logs chat prompts, responses, or credentials.
"""

from __future__ import annotations

import argparse
import collections
import fcntl
import json
import os
import select
import shlex
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import uuid
from typing import Any, Callable, Dict, List, Optional, Tuple


DAEMON_VERSION = 2
RING_CAPACITY = 2000
DEFAULT_ROOT = os.path.join(os.path.expanduser("~"), ".cache", "termkite")
KNOWN_CONTEXT_WINDOWS = (
    ("claude", 200_000),
    ("gemini", 1_000_000),
    ("gpt-5", 400_000),
    ("gpt-4", 128_000),
    ("o3", 200_000),
    ("o4", 200_000),
)


def now_ms() -> int:
    return int(time.time() * 1000)


def expand_cwd(raw: str) -> str:
    val = (raw or "").strip()
    if not val or val == "~":
        return os.path.expanduser("~")
    if val.startswith("~/"):
        return os.path.expanduser(val)
    return val


def normalize_harness(raw: str) -> str:
    low = (raw or "").strip().lower()
    head = low.split()[0].rsplit("/", 1)[-1] if low else ""
    if head in ("agy", "antigravity", "antigravity-cli") or "antigravity" in low:
        return "agy"
    if head in ("cursor-agent", "cursor"):
        return "cursor"
    if head in ("codex", "codex-cli", "codex-raw") or low == "openai codex":
        return "codex"
    if head in ("claude", "claude-code", "claude_code") or low == "claude code":
        return "claude"
    return head or "agy"


def display_agent_name(harness: str) -> str:
    return {
        "agy": "Agy",
        "cursor": "Cursor",
        "codex": "Codex",
        "claude": "Claude",
    }.get(harness, harness.capitalize() if harness else "AI")


def infer_context_window(model: str, explicit: int = 0) -> int:
    if explicit > 0:
        return explicit
    low = (model or "").lower()
    for needle, win in KNOWN_CONTEXT_WINDOWS:
        if needle in low:
            return win
    return 0


def truncate_text(s: str, limit: int = 12_000) -> str:
    if len(s) <= limit:
        return s
    return s[:limit] + "\n… (内容过长已截断)"


def summarize_args(obj: Any) -> str:
    if isinstance(obj, dict):
        for key in (
            "toolSummary",
            "CommandLine",
            "command",
            "cmd",
            "Path",
            "file_path",
            "path",
            "pattern",
            "query",
            "url",
            "description",
        ):
            val = obj.get(key)
            if isinstance(val, str) and val.strip():
                one = " ".join(val.strip().splitlines())
                return one[:72] + ("…" if len(one) > 72 else "")
    return ""


def format_detail(obj: Any) -> str:
    if obj is None:
        return ""
    if isinstance(obj, str):
        return truncate_text(obj.strip(), 12_000)
    if isinstance(obj, list):
        parts: List[str] = []
        for item in obj:
            if isinstance(item, dict) and isinstance(item.get("text"), str):
                if item["text"].strip():
                    parts.append(item["text"].strip())
            elif isinstance(item, str) and item.strip():
                parts.append(item.strip())
        if parts:
            return truncate_text("\n".join(parts), 12_000)
    if isinstance(obj, dict):
        lines: List[str] = []
        for k, v in obj.items():
            if v is None:
                continue
            txt = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)
            txt = txt.strip()
            if not txt:
                continue
            bounded = truncate_text(txt, 4000)
            if "\n" in bounded:
                lines.append(f"{k}:\n{bounded}")
            else:
                lines.append(f"{k}: {bounded}")
        if lines:
            return truncate_text("\n".join(lines), 16_000)
    return truncate_text(json.dumps(obj, ensure_ascii=False, indent=2), 12_000)


def normalize_tool_status(raw: Any) -> str:
    low = str(raw or "").strip().lower()
    if low in ("running", "in_progress", "pending", "started"):
        return "running"
    if low in ("done", "completed", "ok", "success", "succeeded"):
        return "done"
    if low in ("error", "failed", "failure", "denied", "rejected", "cancelled", "canceled"):
        return "error"
    if low == "unknown":
        return "unknown"
    return "running" if not low else low


def _strip_recommended_prefix(label: str) -> Tuple[str, bool]:
    clean = label.strip()
    if clean.lower().startswith("(recommended)"):
        rest = clean[len("(recommended)"):].strip()
        return (rest or clean, True)
    return (clean, False)


def normalize_pending_question(
    request_id: str,
    harness: str,
    raw_questions: Any,
    title: str = "",
) -> Optional[Dict[str, Any]]:
    if not isinstance(raw_questions, list):
        return None
    items: List[Dict[str, Any]] = []
    for idx, q in enumerate(raw_questions):
        if not isinstance(q, dict):
            continue
        qtext = str(q.get("question") or "").strip()
        if not qtext:
            continue
        qid = str(q.get("id") or f"q{idx + 1}")
        header = str(q.get("header") or "").strip()
        norm_opts: List[Dict[str, Any]] = []
        raw_opts = q.get("options")
        if isinstance(raw_opts, list):
            for opt in raw_opts:
                if isinstance(opt, str):
                    lbl, rec = _strip_recommended_prefix(opt)
                    if lbl:
                        norm_opts.append({"label": lbl, "description": "", "recommended": rec})
                elif isinstance(opt, dict):
                    raw_lbl = str(opt.get("label") or opt.get("name") or "")
                    lbl, rec_prefix = _strip_recommended_prefix(raw_lbl)
                    if not lbl:
                        continue
                    desc = str(opt.get("description") or "").strip()
                    rec = bool(opt.get("recommended")) or rec_prefix
                    norm_opts.append({"label": lbl, "description": desc, "recommended": rec})
        multi_select = bool(
            q.get("is_multi_select") or q.get("multiSelect") or q.get("multi_select")
        )
        is_secret = bool(q.get("isSecret") or q.get("is_secret"))
        if harness == "codex":
            allow_other = bool(q.get("isOther") or q.get("is_other")) or len(norm_opts) == 0
        else:
            explicit_other = q.get("allow_other")
            if explicit_other is False and norm_opts:
                allow_other = False
            else:
                allow_other = True
        items.append(
            {
                "id": qid,
                "header": header,
                "question": qtext,
                "options": norm_opts,
                "multi_select": multi_select,
                "allow_other": allow_other,
                "is_secret": is_secret,
            }
        )
    if not items:
        return None
    return {
        "request_id": request_id,
        "harness": harness,
        "title": title or ("请回答以下问题" if len(items) > 1 else "请选择或输入回复"),
        "questions": items,
    }


def parse_question_answers(message: str, question_dto: Dict[str, Any]) -> Dict[str, List[str]]:
    raw = (message or "").strip()
    questions = question_dto.get("questions") or []
    out: Dict[str, List[str]] = {}
    if raw:
        try:
            parsed = json.loads(raw)
        except Exception:
            parsed = None
        if isinstance(parsed, dict):
            ans_obj = parsed.get("answers")
            if isinstance(ans_obj, dict):
                for k, v in ans_obj.items():
                    key = str(k)
                    if isinstance(v, list):
                        vals = [str(item).strip() for item in v if str(item).strip()]
                    elif isinstance(v, str) and v.strip():
                        vals = [v.strip()]
                    else:
                        vals = []
                    if vals:
                        out[key] = vals
            return out
        for q in questions:
            qid = str(q.get("id") or "")
            if qid:
                out[qid] = [raw]
    return out


def format_answers_for_prompt(answers_by_id: Dict[str, List[str]], question_dto: Dict[str, Any]) -> str:
    questions = question_dto.get("questions") or []
    if not questions:
        return ""
    if len(questions) == 1:
        qid = str(questions[0].get("id") or "")
        vals = [v.strip() for v in (answers_by_id.get(qid) or []) if v.strip()]
        return ", ".join(vals)
    lines: List[str] = []
    for idx, q in enumerate(questions):
        qid = str(q.get("id") or f"q{idx + 1}")
        vals = [v.strip() for v in (answers_by_id.get(qid) or []) if v.strip()]
        if vals:
            lines.append(f"Q{idx + 1}: {', '.join(vals)}")
    return "\n".join(lines)


def compute_tps(output_tokens: int, duration_ms: int) -> float:
    if output_tokens < 4 or duration_ms < 200 or duration_ms > 600_000:
        return 0.0
    return round(output_tokens / (duration_ms / 1000.0), 2)


def find_executable(names: Tuple[str, ...]) -> Optional[str]:
    extra = [
        "/usr/bin",
        "/usr/local/bin",
        "/opt/homebrew/bin",
        os.path.expanduser("~/.local/bin"),
        os.path.expanduser("~/.cargo/bin"),
        os.path.expanduser("~/bin"),
        os.path.expanduser("~/.nix-profile/bin"),
    ]
    path_env = os.environ.get("PATH", "")
    search_path = path_env + os.pathsep + os.pathsep.join(extra)
    for name in names:
        found = shutil.which(name, path=search_path)
        if found:
            return found
    return None


class ClientSubscriber:
    """Thread-safe socket client with atomic replay + live broadcast ordering."""

    def __init__(self, conn: socket.socket):
        self.conn = conn
        self.write_lock = threading.Lock()
        self.last_sent_seq = 0
        self.target_filter: Optional[str] = None
        self.closed = False

    def send_json_unlocked(self, payload: Dict[str, Any]) -> None:
        raw = (json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
        self.conn.sendall(raw)

    def send_event(self, event: Dict[str, Any]) -> bool:
        if self.closed:
            return False
        if self.target_filter and event.get("target_id") not in (None, "", self.target_filter):
            return True
        seq = int(event.get("seq", 0))
        with self.write_lock:
            if self.closed:
                return False
            if seq > 0 and seq <= self.last_sent_seq:
                return True
            try:
                self.send_json_unlocked(event)
                if seq > self.last_sent_seq:
                    self.last_sent_seq = seq
                return True
            except OSError:
                self.closed = True
                return False


class ManagedSession:
    """Base unified session state shared by all harness adapters."""

    def __init__(
        self,
        daemon: "TermKiteDaemon",
        target_id: str,
        harness: str,
        cwd: str,
        title: str,
        command: str,
        permission_mode: str = "default",
        model: str = "",
    ):
        self.daemon = daemon
        self.target_id = target_id
        self.harness = harness
        self.cwd = cwd
        self.title = title or display_agent_name(harness)
        self.summary = ""
        self.command = command
        self.permission_mode = permission_mode or "default"
        self.created_ms = now_ms()
        self.lock = threading.RLock()

        self.native_session_id = ""
        self.status = "idle"  # working | waiting | done | idle | exited
        self.status_message = ""
        self.exit_code: Optional[int] = None
        self.pid: Optional[int] = None

        self.messages: List[Dict[str, Any]] = []
        self.seen_client_msg_ids: collections.deque[str] = collections.deque(maxlen=64)
        self.tool_positions: Dict[str, Tuple[int, int]] = {}  # toolCallId -> (msg_idx, tool_idx)

        self.context: Dict[str, Any] = {
            "model": model or "",
            "session_id": "",
            "cwd": cwd,
            "context_tokens": 0,
            "context_window": infer_context_window(model or ""),
            "context_percent": -1,
            "output_tokens": 0,
            "total_input_tokens": 0,
            "cache_read_tokens": 0,
            "avg_tokens_per_second": 0.0,
            "last_tokens_per_second": 0.0,
            "total_cost_usd": 0.0,
            "turn_count": 0,
            "permission_mode": self.permission_mode,
            "available_models": [],
            "reasoning_effort": None,
            "service_tier": None,
        }
        self._timed_out = 0
        self._timed_ms = 0
        self._turn_started_ms: Optional[int] = None
        self._msg_seq = 0
        self._active_approval: Optional[Dict[str, Any]] = None
        self._active_question: Optional[Dict[str, Any]] = None

    def next_msg_id(self, prefix: str = "m") -> str:
        self._msg_seq += 1
        return f"{prefix}-{self.target_id}-{self._msg_seq}"

    def ensure_assistant_message(self) -> Dict[str, Any]:
        with self.lock:
            if not self.messages or self.messages[-1].get("role") != "assistant":
                self.messages.append(
                    {
                        "id": self.next_msg_id("a"),
                        "role": "assistant",
                        "text": "",
                        "thinking": "",
                        "tools": [],
                        "input_tokens": 0,
                        "cache_read_tokens": 0,
                        "output_tokens": 0,
                        "duration_ms": 0,
                        "tokens_per_second": 0.0,
                    }
                )
            return self.messages[-1]

    def append_user_message(self, text: str) -> None:
        clean = text.strip()
        if not clean:
            return
        with self.lock:
            self.messages.append(
                {
                    "id": self.next_msg_id("u"),
                    "role": "user",
                    "text": clean,
                    "thinking": "",
                    "tools": [],
                    "input_tokens": 0,
                    "cache_read_tokens": 0,
                    "output_tokens": 0,
                    "duration_ms": 0,
                    "tokens_per_second": 0.0,
                }
            )
            self.context["turn_count"] = int(self.context.get("turn_count", 0)) + 1

    def append_assistant_text(self, delta: str) -> None:
        if not delta:
            return
        with self.lock:
            msg = self.ensure_assistant_message()
            msg["text"] = msg["text"] + delta

    def append_assistant_thinking(self, delta: str) -> None:
        if not delta:
            return
        with self.lock:
            msg = self.ensure_assistant_message()
            msg["thinking"] = msg["thinking"] + delta

    def upsert_tool_call(
        self,
        call_id: str,
        name: str,
        summary: str = "",
        input_detail: str = "",
        output_detail: str = "",
        status: str = "running",
    ) -> None:
        with self.lock:
            pos = self.tool_positions.get(call_id) if call_id else None
            if pos is not None:
                m_idx, t_idx = pos
                if 0 <= m_idx < len(self.messages) and 0 <= t_idx < len(self.messages[m_idx]["tools"]):
                    tc = self.messages[m_idx]["tools"][t_idx]
                    if name and (not tc["name"] or tc["name"] == "Tool"):
                        tc["name"] = name
                    if summary:
                        tc["summary"] = summary
                    if input_detail:
                        tc["input_detail"] = input_detail
                    if output_detail:
                        tc["output_detail"] = output_detail
                    if status:
                        tc["status"] = normalize_tool_status(status)
                    return
            msg = self.ensure_assistant_message()
            idx = len(self.messages) - 1
            t_idx = len(msg["tools"])
            msg["tools"].append(
                {
                    "name": name or "Tool",
                    "summary": summary,
                    "input_detail": input_detail,
                    "output_detail": output_detail,
                    "status": normalize_tool_status(status),
                }
            )
            if call_id:
                self.tool_positions[call_id] = (idx, t_idx)

    def update_usage(
        self,
        context_tokens: Optional[int] = None,
        context_window: Optional[int] = None,
        turn_input: int = 0,
        turn_cache_read: int = 0,
        turn_output: int = 0,
        duration_ms: Optional[int] = None,
        cost_usd: Optional[float] = None,
    ) -> None:
        with self.lock:
            if context_window and context_window > 0:
                self.context["context_window"] = context_window
            elif not self.context.get("context_window"):
                self.context["context_window"] = infer_context_window(self.context.get("model", ""))

            if context_tokens is not None and context_tokens >= 0:
                self.context["context_tokens"] = context_tokens

            win = int(self.context.get("context_window") or 0)
            ctx_tok = int(self.context.get("context_tokens") or 0)
            if win > 0 and ctx_tok > 0:
                self.context["context_percent"] = max(0, min(100, round(ctx_tok * 100 / win)))

            if turn_input > 0:
                self.context["total_input_tokens"] = int(self.context["total_input_tokens"]) + turn_input
            if turn_cache_read > 0:
                self.context["cache_read_tokens"] = int(self.context["cache_read_tokens"]) + turn_cache_read
            if turn_output > 0:
                self.context["output_tokens"] = int(self.context["output_tokens"]) + turn_output
            if cost_usd is not None and cost_usd > 0:
                self.context["total_cost_usd"] = round(float(cost_usd), 6)

            if self.messages and self.messages[-1].get("role") == "assistant":
                m = self.messages[-1]
                if turn_input > 0:
                    m["input_tokens"] = turn_input
                if turn_cache_read > 0:
                    m["cache_read_tokens"] = turn_cache_read
                if turn_output > 0:
                    m["output_tokens"] = turn_output
                eff_dur = duration_ms if duration_ms is not None else (
                    max(0, now_ms() - self._turn_started_ms) if self._turn_started_ms else 0
                )
                if eff_dur > 0 and turn_output > 0:
                    m["duration_ms"] = eff_dur
                    tps = compute_tps(turn_output, eff_dur)
                    if tps > 0:
                        m["tokens_per_second"] = tps
                        self.context["last_tokens_per_second"] = tps
                        self._timed_out += turn_output
                        self._timed_ms += eff_dur
                        avg = compute_tps(self._timed_out, self._timed_ms)
                        if avg > 0:
                            self.context["avg_tokens_per_second"] = avg

    def _effective_status_unlocked(self) -> Tuple[str, str]:
        pending = self._active_approval
        question = self._active_question
        if pending:
            return "waiting", f"等待审批 · {pending.get('tool_name', 'Tool')}"
        if question:
            return "waiting", "等待回答问题"
        return self.status, self.status_message

    def to_item_dto(self) -> Dict[str, Any]:
        with self.lock:
            labels = {}
            if self.native_session_id:
                labels["termkite.native_session_id"] = self.native_session_id
            effective_status, effective_msg = self._effective_status_unlocked()
            return {
                "id": self.target_id,
                "name": self.harness,
                "title": self.title,
                "summary": self.summary,
                "workspace": "Direct ACP",
                "command": self.command,
                "cwd": self.cwd,
                "pid": self.pid,
                "is_agent": True,
                "agent_kind": display_agent_name(self.harness),
                "status": effective_status,
                "status_message": effective_msg,
                "progress": None,
                "exit_code": self.exit_code,
                "created_ms": self.created_ms,
                "labels": labels,
            }

    def to_snapshot_dto(self) -> Dict[str, Any]:
        with self.lock:
            pending = self._active_approval
            question = self._active_question
            effective_status, effective_msg = self._effective_status_unlocked()
            return {
                "target_id": self.target_id,
                "source": "acp_daemon",
                "agent_kind": display_agent_name(self.harness),
                "status": effective_status,
                "status_message": effective_msg,
                "session_title": self.title,
                "session_summary": self.summary,
                "messages": list(self.messages[-120:]),
                "raw_tail": "",
                "context": dict(self.context),
                "pending_approval": dict(pending) if pending else None,
                "pending_question": dict(question) if question else None,
                "activities": [],
            }

    def emit_update(self, kind: str = "session_updated") -> None:
        self.daemon.publish_event(
            {
                "type": "event",
                "kind": kind,
                "target_id": self.target_id,
                "item": self.to_item_dto(),
                "snapshot": self.to_snapshot_dto(),
            }
        )

    def start(self, resume_session_id: str = "", continue_last: bool = False) -> None:
        raise NotImplementedError

    def send_prompt(self, text: str, client_msg_id: str = "") -> Dict[str, Any]:
        raise NotImplementedError

    def cancel_turn(self) -> None:
        raise NotImplementedError

    def resolve_permission(
        self, req_record: Dict[str, Any], decision: str, message: str = ""
    ) -> Dict[str, Any]:
        raise NotImplementedError

    def close(self) -> None:
        raise NotImplementedError


class JsonRpcStdioMixin:
    """Line-delimited JSON-RPC transport over subprocess stdin/stdout."""

    def _init_rpc(self) -> None:
        self._rpc_id = 0
        self._rpc_lock = threading.Lock()
        self._pending_calls: Dict[str, Tuple[threading.Event, List[Dict[str, Any]]]] = {}
        self.proc: Optional[subprocess.Popen[bytes]] = None
        self._closed = False

    def _next_rpc_id(self) -> int:
        with self._rpc_lock:
            self._rpc_id += 1
            return self._rpc_id

    def _write_json_line(self, payload: Dict[str, Any]) -> None:
        proc = self.proc
        if proc is None or proc.stdin is None or proc.poll() is not None:
            raise RuntimeError("Adapter subprocess is not running")
        raw = (json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
        with self._rpc_lock:
            proc.stdin.write(raw)
            proc.stdin.flush()

    def _send_notification(self, method: str, params: Any) -> None:
        self._write_json_line({"jsonrpc": "2.0", "method": method, "params": params})

    def _send_response(self, rpc_id: Any, result: Any) -> None:
        self._write_json_line({"jsonrpc": "2.0", "id": rpc_id, "result": result})

    def _call_rpc(self, method: str, params: Any, timeout: float = 30.0) -> Dict[str, Any]:
        rid = self._next_rpc_id()
        key = str(rid)
        ev = threading.Event()
        holder: List[Dict[str, Any]] = []
        with self._rpc_lock:
            self._pending_calls[key] = (ev, holder)
        try:
            self._write_json_line({"jsonrpc": "2.0", "id": rid, "method": method, "params": params})
            if not ev.wait(timeout=timeout):
                raise TimeoutError(f"RPC {method} timed out after {timeout}s")
            msg = holder[0]
            if "error" in msg and msg["error"] is not None:
                err = msg["error"]
                raise RuntimeError(err.get("message") if isinstance(err, dict) else str(err))
            return msg.get("result") or {}
        finally:
            with self._rpc_lock:
                self._pending_calls.pop(key, None)

    def _dispatch_rpc_line(self, msg: Dict[str, Any]) -> bool:
        if "method" not in msg and "id" in msg:
            key = str(msg["id"])
            with self._rpc_lock:
                entry = self._pending_calls.get(key)
            if entry is not None:
                ev, holder = entry
                holder.append(msg)
                ev.set()
                return True
        return False

    def _fail_all_pending_calls(self, reason: str) -> None:
        with self._rpc_lock:
            items = list(self._pending_calls.values())
            self._pending_calls.clear()
        for ev, holder in items:
            holder.append({"error": {"code": -32000, "message": reason}})
            ev.set()


class AcpHarnessAdapter(ManagedSession, JsonRpcStdioMixin):
    """Standard ACP stdio adapter (agy acp, cursor-agent acp, and compatible CLIs)."""

    def __init__(
        self,
        daemon: "TermKiteDaemon",
        target_id: str,
        harness: str,
        cwd: str,
        title: str,
        command: str,
        permission_mode: str = "default",
        model: str = "",
    ):
        super().__init__(daemon, target_id, harness, cwd, title, command, permission_mode, model)
        self._init_rpc()
        self._requested_model = model
        self._agent_caps: Dict[str, Any] = {}
        self._available_modes: List[Dict[str, Any]] = []
        self._config_options: List[Dict[str, Any]] = []
        self._prompt_in_flight = False
        self._pending_ask_tool_id = ""
        self._tool_inputs: Dict[str, Any] = {}
        self._turn_saw_usage_update = False
        self._turn_tool_calls = 0
        self._yolo_process = (self.permission_mode == "yolo")

    def _clear_active_question(self) -> None:
        req_id = ""
        with self.lock:
            if self._active_question:
                req_id = str(self._active_question.get("request_id") or "")
            self._active_question = None
            self._pending_ask_tool_id = ""
        if req_id:
            self.daemon.remove_pending_by_id(req_id)

    def _spawn_cmd(self) -> List[str]:
        override_env = f"TERMKITE_ACP_CMD_{self.harness.upper()}"
        override = os.environ.get(override_env, "").strip()
        if override:
            return shlex.split(override)
        if self.harness == "agy":
            exe = find_executable(("agy", "antigravity")) or "agy"
            cmd = [exe, "acp", "--stdio"]
            if self.permission_mode == "yolo":
                cmd.append("--dangerously-skip-permissions")
            return cmd
        if self.harness == "cursor":
            exe = find_executable(("cursor-agent", "agent")) or "cursor-agent"
            cmd = [exe, "acp"]
            if self.permission_mode == "yolo":
                cmd.append("--yolo")
            return cmd
        exe = find_executable((self.harness,)) or self.harness
        return [exe, "acp"]

    def start(self, resume_session_id: str = "", continue_last: bool = False) -> None:
        cmd = self._spawn_cmd()
        eff_cwd = expand_cwd(self.cwd)
        if not os.path.isdir(eff_cwd):
            eff_cwd = os.path.expanduser("~")
        self.cwd = eff_cwd
        self.context["cwd"] = eff_cwd

        self.proc = subprocess.Popen(
            cmd,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            cwd=eff_cwd,
            bufsize=0,
        )
        self.pid = self.proc.pid
        threading.Thread(target=self._read_stdout_loop, daemon=True).start()
        threading.Thread(target=self._drain_stderr_loop, daemon=True).start()

        init_res = self._call_rpc(
            "initialize",
            {
                "protocolVersion": 1,
                "clientCapabilities": {},
                "clientInfo": {"name": "termkite-daemon", "version": str(DAEMON_VERSION)},
            },
            timeout=20.0,
        )
        self._agent_caps = init_res.get("agentCapabilities") or {}

        chosen_resume = resume_session_id.strip()
        if not chosen_resume and continue_last:
            chosen_resume = self._find_latest_session_for_cwd(eff_cwd)

        session_res: Optional[Dict[str, Any]] = None
        if chosen_resume:
            sess_caps = self._agent_caps.get("sessionCapabilities") or {}
            if isinstance(sess_caps, dict) and "resume" in sess_caps:
                try:
                    session_res = self._call_rpc(
                        "session/resume",
                        {"sessionId": chosen_resume, "cwd": eff_cwd, "mcpServers": []},
                        timeout=20.0,
                    )
                except Exception:
                    session_res = None
            if session_res is None and self._agent_caps.get("loadSession"):
                try:
                    session_res = self._call_rpc(
                        "session/load",
                        {"sessionId": chosen_resume, "cwd": eff_cwd, "mcpServers": []},
                        timeout=20.0,
                    )
                except Exception:
                    session_res = None

        if session_res is None:
            session_res = self._call_rpc(
                "session/new",
                {"cwd": eff_cwd, "mcpServers": []},
                timeout=25.0,
            )

        self._apply_session_metadata(session_res, fallback_sid=chosen_resume)
        self._apply_initial_settings()
        self.emit_update("session_ready")

    def _find_latest_session_for_cwd(self, eff_cwd: str) -> str:
        try:
            res = self._call_rpc("session/list", {"cwd": eff_cwd}, timeout=12.0)
            sessions = res.get("sessions") or []
            if not sessions:
                res = self._call_rpc("session/list", {}, timeout=12.0)
                sessions = res.get("sessions") or []
            for item in sessions:
                if item.get("cwd") == eff_cwd and item.get("sessionId"):
                    return str(item["sessionId"])
            if sessions and sessions[0].get("sessionId"):
                return str(sessions[0]["sessionId"])
        except Exception:
            pass
        return ""

    def _apply_session_metadata(self, res: Dict[str, Any], fallback_sid: str = "") -> None:
        with self.lock:
            sid = str(res.get("sessionId") or fallback_sid or "")
            if sid:
                self.native_session_id = sid
                self.context["session_id"] = sid
            models = res.get("models") or {}
            if isinstance(models, dict):
                cur_m = str(models.get("currentModelId") or "")
                if cur_m:
                    self.context["model"] = cur_m
                    self.context["context_window"] = infer_context_window(cur_m)
                avail = []
                for m in models.get("availableModels") or []:
                    mid = m.get("modelId") or m.get("id") or m.get("name")
                    if isinstance(mid, str) and mid:
                        avail.append(mid)
                if avail:
                    self.context["available_models"] = avail
            modes = res.get("modes") or {}
            if isinstance(modes, dict):
                self._available_modes = list(modes.get("availableModes") or [])
                cur_mode = str(modes.get("currentModeId") or "")
                if self._yolo_process:
                    self.context["permission_mode"] = "yolo"
                elif cur_mode:
                    self.context["permission_mode"] = cur_mode
            cfg = res.get("configOptions")
            if isinstance(cfg, list):
                self._config_options = cfg
                self._sync_config_options_into_context()

    def _sync_config_options_into_context(self) -> None:
        for opt in self._config_options:
            if not isinstance(opt, dict):
                continue
            oid = str(opt.get("id") or "").lower()
            cat = str(opt.get("category") or "").lower()
            val = opt.get("currentValue")
            if val is None:
                continue
            if cat == "model" or oid == "model":
                self.context["model"] = str(val)
                self.context["context_window"] = infer_context_window(str(val))
            elif cat in ("thought_level", "reasoning_effort") or "effort" in oid:
                self.context["reasoning_effort"] = str(val)
            elif cat == "mode" or oid == "mode":
                if self._yolo_process:
                    self.context["permission_mode"] = "yolo"
                else:
                    self.context["permission_mode"] = str(val)

    def _apply_initial_settings(self) -> None:
        if self._requested_model:
            self._try_set_model(self._requested_model)
        if self._yolo_process:
            with self.lock:
                self.context["permission_mode"] = "yolo"
        elif self.permission_mode and self.permission_mode != "default":
            self._try_set_mode_by_intent(self.permission_mode)

    def _try_set_model(self, model_id: str) -> bool:
        if not self.native_session_id:
            return False
        for method, params in (
            ("session/set_model", {"sessionId": self.native_session_id, "modelId": model_id}),
            ("session/set_config_option", {"sessionId": self.native_session_id, "configId": "model", "value": model_id}),
        ):
            try:
                self._call_rpc(method, params, timeout=10.0)
                with self.lock:
                    self.context["model"] = model_id
                    self.context["context_window"] = infer_context_window(model_id)
                self.emit_update()
                return True
            except Exception:
                continue
        return False

    def _try_set_mode_by_intent(self, intent: str) -> bool:
        if not self.native_session_id:
            return False
        low = intent.strip().lower().replace("_", "-")
        exact: List[str] = []
        partial: List[str] = []
        for m in self._available_modes:
            mid = str(m.get("id") or "")
            mname = str(m.get("name") or "").lower().replace("_", "-")
            mid_low = mid.lower()
            if mid_low == low:
                exact.append(mid)
            elif low in mid_low or low in mname:
                partial.append(mid)
            elif low == "yolo" and ("bypass" in mid_low or "skip" in mid_low or "yolo" in mname):
                partial.append(mid)
            elif low == "auto" and ("auto" in mid_low and "accept" not in mid_low):
                partial.append(mid)
        candidates = exact + [c for c in partial if c not in exact]
        if not candidates:
            candidates = [low]
        for cand in candidates:
            for method, params in (
                ("session/set_mode", {"sessionId": self.native_session_id, "modeId": cand}),
                ("session/set_config_option", {"sessionId": self.native_session_id, "configId": "mode", "value": cand}),
            ):
                try:
                    self._call_rpc(method, params, timeout=10.0)
                    with self.lock:
                        self.context["permission_mode"] = cand
                    self.emit_update()
                    return True
                except Exception:
                    continue
        return False

    def _try_set_effort(self, effort: str) -> bool:
        if not self.native_session_id:
            return False
        effort_opt = next(
            (
                opt.get("id")
                for opt in self._config_options
                if isinstance(opt, dict)
                and (
                    str(opt.get("category") or "").lower() in ("thought_level", "reasoning_effort")
                    or "effort" in str(opt.get("id") or "").lower()
                )
            ),
            "thought_level",
        )
        try:
            self._call_rpc(
                "session/set_config_option",
                {"sessionId": self.native_session_id, "configId": effort_opt, "value": effort},
                timeout=10.0,
            )
            with self.lock:
                self.context["reasoning_effort"] = effort
            self.emit_update()
            return True
        except Exception:
            return False

    def _reset_conversation(self) -> None:
        eff_cwd = self.cwd
        res = self._call_rpc("session/new", {"cwd": eff_cwd, "mcpServers": []}, timeout=20.0)
        self._clear_active_question()
        with self.lock:
            self.messages.clear()
            self.tool_positions.clear()
            self._tool_inputs.clear()
            self._turn_saw_usage_update = False
            self._turn_tool_calls = 0
            self._active_approval = None
            self.status = "idle"
            self.status_message = "已开启新会话"
            self.context["context_tokens"] = 0
            self.context["context_percent"] = -1
            self.context["output_tokens"] = 0
            self.context["total_input_tokens"] = 0
            self.context["cache_read_tokens"] = 0
            self.context["turn_count"] = 0
            self._timed_out = 0
            self._timed_ms = 0
        self._apply_session_metadata(res)
        self.emit_update("session_reset")

    def send_prompt(self, text: str, client_msg_id: str = "") -> Dict[str, Any]:
        clean = (text or "").strip()
        if not clean:
            return {"accepted": False, "reason": "empty"}

        with self.lock:
            if client_msg_id:
                if client_msg_id in self.seen_client_msg_ids:
                    return {"accepted": True, "deduplicated": True}
                self.seen_client_msg_ids.append(client_msg_id)

        # Handle silent ACP control commands without writing fake user bubbles
        parts = clean.split(None, 1)
        cmd = parts[0].lower()
        arg = parts[1].strip() if len(parts) > 1 else ""
        if cmd in ("/new", "/clear", "/reset"):
            threading.Thread(target=self._reset_conversation, daemon=True).start()
            return {"accepted": True, "control": "reset"}
        if cmd == "/model" and arg:
            threading.Thread(target=lambda: self._try_set_model(arg), daemon=True).start()
            return {"accepted": True, "control": "set_model"}
        if cmd == "/effort" and arg:
            threading.Thread(target=lambda: self._try_set_effort(arg.lower()), daemon=True).start()
            return {"accepted": True, "control": "set_effort"}
        if cmd == "/mode" and arg:
            threading.Thread(target=lambda: self._try_set_mode_by_intent(arg.lower()), daemon=True).start()
            return {"accepted": True, "control": "set_mode"}

        self._clear_active_question()
        with self.lock:
            self.append_user_message(clean)
            self.status = "working"
            self.status_message = "正在思考…"
            self._turn_started_ms = now_ms()
            self._prompt_in_flight = True
            self._turn_saw_usage_update = False
            self._turn_tool_calls = 0
        self.emit_update("prompt_accepted")

        threading.Thread(target=self._run_prompt_turn, args=(clean,), daemon=True).start()
        return {"accepted": True}

    def _run_prompt_turn(self, text: str) -> None:
        try:
            res = self._call_rpc(
                "session/prompt",
                {
                    "sessionId": self.native_session_id,
                    "prompt": [{"type": "text", "text": text}],
                },
                timeout=3600.0,
            )
            dur_ms = max(0, now_ms() - self._turn_started_ms) if self._turn_started_ms else 0
            usage = res.get("usage") if isinstance(res, dict) else None
            if isinstance(usage, dict):
                inp = int(usage.get("inputTokens") or 0)
                cr = int(usage.get("cachedReadTokens") or 0)
                cw = int(usage.get("cachedWriteTokens") or 0)
                out_tok = int(usage.get("outputTokens") or 0)
                thought = int(usage.get("thoughtTokens") or 0)
                total_tok = int(usage.get("totalTokens") or 0)
                eff_out = (
                    out_tok
                    if (total_tok > 0 and (inp + cr + cw + out_tok) == total_tok)
                    else (out_tok + thought)
                )
                total_ctx = inp + cr + cw
                with self.lock:
                    use_fallback_ctx = (
                        not self._turn_saw_usage_update
                        and self._turn_tool_calls == 0
                        and total_ctx > 0
                    )
                self.update_usage(
                    context_tokens=total_ctx if use_fallback_ctx else None,
                    turn_input=inp + cw,
                    turn_cache_read=cr,
                    turn_output=eff_out,
                    duration_ms=dur_ms,
                )
            with self.lock:
                self._prompt_in_flight = False
                self._turn_started_ms = None
                ask_pos = (
                    self.tool_positions.get(self._pending_ask_tool_id)
                    if self._pending_ask_tool_id
                    else None
                )
                msg_count = len(self.messages)
                start_m = max(0, msg_count - 2)
                for m_idx in range(start_m, msg_count):
                    for t_idx, tc in enumerate(self.messages[m_idx].get("tools", [])):
                        if (m_idx, t_idx) == ask_pos:
                            continue
                        if tc.get("status") == "running":
                            tc["status"] = "done"
                if self._active_question is not None:
                    self.status = "waiting"
                    self.status_message = "等待回答问题"
                else:
                    self.status = "done" if self.messages else "idle"
                    self.status_message = ""
            self.emit_update("turn_completed")
        except Exception as exc:
            with self.lock:
                self._prompt_in_flight = False
                self._turn_started_ms = None
                self.status = "idle"
                self.status_message = f"请求失败: {exc}"
            self.emit_update("turn_error")

    def cancel_turn(self) -> None:
        if not self.native_session_id:
            return
        try:
            self._send_notification("session/cancel", {"sessionId": self.native_session_id})
        except Exception:
            pass
        self._clear_active_question()
        with self.lock:
            self._prompt_in_flight = False
            self.status = "idle"
            self.status_message = "已发送中断"
        self.emit_update("turn_cancelled")

    def resolve_permission(
        self, req_record: Dict[str, Any], decision: str, message: str = ""
    ) -> Dict[str, Any]:
        if req_record.get("kind") == "acp_ask_question":
            dec = (decision or "answer").strip().lower()
            if dec in ("deny", "cancel", "reject", "dismiss"):
                with self.lock:
                    self._active_question = None
                    self._pending_ask_tool_id = ""
                    if not self._prompt_in_flight:
                        self.status = "done" if self.messages else "idle"
                        self.status_message = ""
                self.emit_update("question_dismissed")
                return {
                    "delivered": True,
                    "status": "delivered",
                    "message": "已关闭提问卡片，可在输入框回复",
                }
            q_dto = req_record.get("question") or {}
            answers_by_id = parse_question_answers(message, q_dto)
            prompt_text = format_answers_for_prompt(answers_by_id, q_dto)
            if not prompt_text:
                return {
                    "delivered": False,
                    "status": "invalid",
                    "message": "回答内容不能为空",
                }
            with self.lock:
                self._active_question = None
                self._pending_ask_tool_id = ""
            self.send_prompt(prompt_text)
            return {
                "delivered": True,
                "status": "delivered",
                "message": "已提交回答",
            }
        rpc_id = req_record["rpc_id"]
        options = req_record.get("options") or []
        dec = (decision or "allow").strip().lower()
        want_kinds = (
            ("allow_always", "allow_once")
            if dec in ("allow_always", "always")
            else ("allow_once", "allow_always")
            if dec in ("allow", "accept", "approve")
            else ("reject_once", "reject_always", "deny", "reject")
        )
        chosen_id = None
        for kind in want_kinds:
            for opt in options:
                if str(opt.get("kind") or "").lower() == kind and opt.get("optionId"):
                    chosen_id = opt["optionId"]
                    break
            if chosen_id is not None:
                break
        if chosen_id is None and options:
            chosen_id = options[0].get("optionId") if dec.startswith("allow") else options[-1].get("optionId")

        if chosen_id is None:
            result_payload: Dict[str, Any] = {"outcome": {"outcome": "cancelled"}}
        else:
            result_payload = {"outcome": {"outcome": "selected", "optionId": chosen_id}}

        self._send_response(rpc_id, result_payload)
        with self.lock:
            self._active_approval = None
            if self._prompt_in_flight:
                self.status = "working"
                self.status_message = "正在执行…"
        self.emit_update("permission_resolved")
        return {
            "delivered": True,
            "status": "delivered",
            "message": "已提交审批决定",
        }

    def list_history(self) -> List[Dict[str, Any]]:
        try:
            res = self._call_rpc("session/list", {"cwd": self.cwd}, timeout=12.0)
            sessions = res.get("sessions") or []
            if not sessions:
                res = self._call_rpc("session/list", {}, timeout=12.0)
                sessions = res.get("sessions") or []
            out = []
            for s in sessions[:50]:
                out.append(
                    {
                        "id": str(s.get("sessionId") or ""),
                        "title": str(s.get("title") or "未命名会话"),
                        "cwd": str(s.get("cwd") or ""),
                        "updated_at": str(s.get("updatedAt") or ""),
                        "step_count": 0,
                        "status": "history",
                    }
                )
            return out
        except Exception:
            return []

    def close(self) -> None:
        self._closed = True
        if self.native_session_id and self.proc and self.proc.poll() is None:
            try:
                self._call_rpc("session/close", {"sessionId": self.native_session_id}, timeout=3.0)
            except Exception:
                pass
        self._fail_all_pending_calls("session closed")
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        self._clear_active_question()
        with self.lock:
            self.status = "exited"
            self.exit_code = self.proc.returncode if self.proc else 0
        self.daemon.remove_pending_for_target(self.target_id)

    def _drain_stderr_loop(self) -> None:
        assert self.proc is not None and self.proc.stderr is not None
        for _ in iter(self.proc.stderr.readline, b""):
            pass

    def _read_stdout_loop(self) -> None:
        assert self.proc is not None and self.proc.stdout is not None
        for raw in iter(self.proc.stdout.readline, b""):
            text = raw.decode("utf-8", errors="replace").strip()
            if not text:
                continue
            try:
                msg = json.loads(text)
            except json.JSONDecodeError:
                continue
            if not isinstance(msg, dict):
                continue
            if self._dispatch_rpc_line(msg):
                continue
            method = msg.get("method")
            if method == "session/update":
                self._handle_session_update(msg.get("params") or {})
            elif "method" in msg and "id" in msg:
                self._handle_agent_request(msg)

        rc = self.proc.poll()
        self._fail_all_pending_calls(f"ACP process exited ({rc})")
        if not self._closed:
            self._clear_active_question()
            with self.lock:
                self.status = "exited"
                self.exit_code = rc
                self.status_message = f"进程已退出 ({rc})" if rc is not None else "进程已退出"
                self._active_approval = None
            self.daemon.remove_pending_for_target(self.target_id)
            self.emit_update("session_exited")

    def _handle_session_update(self, params: Dict[str, Any]) -> None:
        upd = params.get("update")
        if not isinstance(upd, dict):
            return
        kind = str(upd.get("sessionUpdate") or "")
        changed = False
        if kind == "agent_message_chunk":
            content = upd.get("content") or {}
            if isinstance(content, dict) and content.get("type") == "text":
                self.append_assistant_text(str(content.get("text") or ""))
                changed = True
        elif kind == "agent_thought_chunk":
            content = upd.get("content") or {}
            if isinstance(content, dict) and content.get("type") == "text":
                self.append_assistant_thinking(str(content.get("text") or ""))
                changed = True
        elif kind in ("tool_call", "tool_call_update"):
            cid = str(upd.get("toolCallId") or "")
            name = str(upd.get("name") or upd.get("kind") or upd.get("title") or "Tool")
            title_sum = str(upd.get("title") or "")
            raw_in = upd.get("rawInput") or upd.get("args")
            if kind == "tool_call":
                with self.lock:
                    self._turn_tool_calls += 1
            if cid and isinstance(raw_in, dict):
                with self.lock:
                    self._tool_inputs[cid] = raw_in
            summary = title_sum or summarize_args(raw_in)
            in_detail = format_detail(raw_in) if raw_in is not None else ""
            raw_out = upd.get("rawOutput") if "rawOutput" in upd else upd.get("content")
            out_detail = format_detail(raw_out) if raw_out is not None else ""
            status = str(upd.get("status") or ("running" if kind == "tool_call" else ""))
            self.upsert_tool_call(cid, name, summary, in_detail, out_detail, status)

            if name.strip().lower() in ("ask_question", "askuserquestion", "ask_user_question"):
                raw_status = status.strip().lower()
                if raw_status == "pending":
                    with self.lock:
                        q_source = raw_in if isinstance(raw_in, dict) else self._tool_inputs.get(cid)
                    raw_qs = q_source.get("questions") if isinstance(q_source, dict) else None
                    req_id = f"acp:q:{self.target_id}:{cid or uuid.uuid4().hex[:8]}"
                    q_dto = normalize_pending_question(req_id, self.harness, raw_qs)
                    if q_dto is not None:
                        self._clear_active_question()
                        with self.lock:
                            self._active_question = q_dto
                            self._pending_ask_tool_id = cid
                            self.status = "waiting"
                            self.status_message = "等待回答问题"
                        self.daemon.register_pending_permission(
                            req_id,
                            {
                                "target_id": self.target_id,
                                "kind": "acp_ask_question",
                                "tool_call_id": cid,
                                "question": q_dto,
                            },
                        )
                elif raw_status in ("completed", "done", "error", "failed", "cancelled", "canceled"):
                    with self.lock:
                        matches_active = self._active_question is not None and (
                            not cid or self._pending_ask_tool_id in ("", cid)
                        )
                    if matches_active:
                        self._clear_active_question()
            changed = True
        elif kind == "usage_update":
            used = upd.get("used")
            size = upd.get("size")
            cost = (upd.get("cost") or {}).get("amount") if isinstance(upd.get("cost"), dict) else None
            ctx_tok: Optional[int] = None
            if isinstance(used, (int, float)):
                used_int = int(used)
                if used_int > 0:
                    with self.lock:
                        self._turn_saw_usage_update = True
                    ctx_tok = used_int
                elif used_int == 0:
                    with self.lock:
                        if len(self.messages) == 0:
                            ctx_tok = 0
            self.update_usage(
                context_tokens=ctx_tok,
                context_window=int(size) if isinstance(size, (int, float)) and int(size) > 0 else None,
                cost_usd=float(cost) if isinstance(cost, (int, float)) else None,
            )
            changed = True
        elif kind == "session_info_update":
            t = str(upd.get("title") or "").strip()
            if t:
                with self.lock:
                    self.title = t
                changed = True
        elif kind == "current_mode_update":
            mid = str(upd.get("currentModeId") or "").strip()
            if mid and not self._yolo_process:
                with self.lock:
                    self.context["permission_mode"] = mid
                changed = True
        elif kind == "config_option_update":
            opts = upd.get("configOptions")
            if isinstance(opts, list):
                with self.lock:
                    self._config_options = opts
                    self._sync_config_options_into_context()
                changed = True

        if changed:
            self.emit_update("session_update")

    def _handle_agent_request(self, msg: Dict[str, Any]) -> None:
        method = str(msg.get("method") or "")
        rpc_id = msg["id"]
        if method != "session/request_permission":
            # Respond gracefully to unsupported optional client callbacks
            self._write_json_line(
                {
                    "jsonrpc": "2.0",
                    "id": rpc_id,
                    "error": {"code": -32601, "message": f"Unsupported client method: {method}"},
                }
            )
            return

        params = msg.get("params") or {}
        tc = params.get("toolCall") or {}
        tool_name = str(tc.get("name") or tc.get("kind") or "Tool")
        raw_in = tc.get("rawInput") or tc.get("args")
        summary = str(tc.get("title") or "") or summarize_args(raw_in) or tool_name
        input_detail = format_detail(raw_in)
        request_id = f"acp:{self.target_id}:{rpc_id}"
        now = now_ms()
        approval_dto = {
            "request_id": request_id,
            "harness": self.harness,
            "pane_id": self.target_id,
            "session_id": self.native_session_id,
            "cwd": self.cwd,
            "tool_name": tool_name,
            "summary": summary,
            "input_detail": input_detail,
            "created_at_ms": now,
            "expires_at_ms": now + 600_000,
        }
        with self.lock:
            self._active_approval = approval_dto
            self.status = "waiting"
            self.status_message = f"等待审批 · {tool_name}"
        self.daemon.register_pending_permission(
            request_id,
            {
                "target_id": self.target_id,
                "rpc_id": rpc_id,
                "options": params.get("options") or [],
                "approval": approval_dto,
            },
        )
        self.emit_update("permission_requested")


class CodexAppServerAdapter(ManagedSession, JsonRpcStdioMixin):
    """Codex App Server JSON-RPC adapter (`codex app-server --stdio` / `proxy`)."""

    def __init__(
        self,
        daemon: "TermKiteDaemon",
        target_id: str,
        harness: str,
        cwd: str,
        title: str,
        command: str,
        permission_mode: str = "default",
        model: str = "",
    ):
        super().__init__(daemon, target_id, "codex", cwd, title, command, permission_mode, model)
        self._init_rpc()
        self._requested_model = model
        self._active_turn_id = ""
        self._agent_item_ids: set[str] = set()

    def _clear_active_question(self) -> None:
        req_id = ""
        with self.lock:
            if self._active_question:
                req_id = str(self._active_question.get("request_id") or "")
            self._active_question = None
        if req_id:
            self.daemon.remove_pending_by_id(req_id)

    def _spawn_cmd(self) -> List[str]:
        override = os.environ.get("TERMKITE_CODEX_CMD", "").strip()
        if override:
            return shlex.split(override)
        exe = find_executable(("codex",)) or "codex"
        return [exe, "app-server", "--stdio"]

    def _approval_policy_for_mode(self) -> str:
        return {
            "yolo": "never",
            "auto": "on-request",
            "plan": "on-request",
        }.get(self.permission_mode, "on-request")

    def _sandbox_for_mode(self) -> str:
        return {
            "yolo": "danger-full-access",
            "plan": "read-only",
            "auto": "workspace-write",
        }.get(self.permission_mode, "workspace-write")

    def start(self, resume_session_id: str = "", continue_last: bool = False) -> None:
        cmd = self._spawn_cmd()
        eff_cwd = expand_cwd(self.cwd)
        if not os.path.isdir(eff_cwd):
            eff_cwd = os.path.expanduser("~")
        self.cwd = eff_cwd
        self.context["cwd"] = eff_cwd

        self.proc = subprocess.Popen(
            cmd,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            cwd=eff_cwd,
            bufsize=0,
        )
        self.pid = self.proc.pid
        threading.Thread(target=self._read_stdout_loop, daemon=True).start()
        threading.Thread(target=self._drain_stderr_loop, daemon=True).start()

        self._call_rpc(
            "initialize",
            {
                "clientInfo": {"name": "termkite-daemon", "version": str(DAEMON_VERSION)},
                "capabilities": {},
            },
            timeout=15.0,
        )
        self._send_notification("initialized", {})

        chosen_resume = resume_session_id.strip()
        if not chosen_resume and continue_last:
            hist = self.list_history()
            for item in hist:
                if item.get("cwd") == eff_cwd and item.get("id"):
                    chosen_resume = str(item["id"])
                    break
            if not chosen_resume and hist:
                chosen_resume = str(hist[0].get("id") or "")

        res: Optional[Dict[str, Any]] = None
        if chosen_resume:
            try:
                res = self._call_rpc(
                    "thread/resume",
                    {
                        "threadId": chosen_resume,
                        "cwd": eff_cwd,
                        "approvalPolicy": self._approval_policy_for_mode(),
                        "sandbox": self._sandbox_for_mode(),
                    },
                    timeout=20.0,
                )
            except Exception:
                res = None

        if res is None:
            start_params: Dict[str, Any] = {
                "cwd": eff_cwd,
                "approvalPolicy": self._approval_policy_for_mode(),
                "sandbox": self._sandbox_for_mode(),
            }
            if self._requested_model:
                start_params["model"] = self._requested_model
            res = self._call_rpc("thread/start", start_params, timeout=20.0)

        with self.lock:
            thread = res.get("thread") or {}
            tid = str(thread.get("id") or chosen_resume or "")
            self.native_session_id = tid
            self.context["session_id"] = tid
            model = str(res.get("model") or thread.get("model") or self._requested_model or "")
            if model:
                self.context["model"] = model
                self.context["context_window"] = infer_context_window(model)
            if res.get("reasoningEffort"):
                self.context["reasoning_effort"] = str(res["reasoningEffort"])
            if res.get("serviceTier"):
                self.context["service_tier"] = str(res["serviceTier"])
            if thread.get("name"):
                self.title = str(thread["name"])

        self.emit_update("session_ready")

    def send_prompt(self, text: str, client_msg_id: str = "") -> Dict[str, Any]:
        clean = (text or "").strip()
        if not clean:
            return {"accepted": False, "reason": "empty"}
        with self.lock:
            if client_msg_id:
                if client_msg_id in self.seen_client_msg_ids:
                    return {"accepted": True, "deduplicated": True}
                self.seen_client_msg_ids.append(client_msg_id)

        parts = clean.split(None, 1)
        cmd = parts[0].lower()
        arg = parts[1].strip() if len(parts) > 1 else ""
        if cmd in ("/new", "/clear", "/reset"):
            threading.Thread(target=self._reset_thread, daemon=True).start()
            return {"accepted": True, "control": "reset"}
        if cmd == "/model" and arg:
            with self.lock:
                for token in arg.split():
                    if token.startswith("--reasoning="):
                        self.context["reasoning_effort"] = token.split("=", 1)[1].strip()
                    elif token.startswith("--speed="):
                        spd = token.split("=", 1)[1].strip().lower()
                        self.context["service_tier"] = "fast" if spd == "fast" else "standard"
                    elif not token.startswith("-"):
                        self._requested_model = token
                        self.context["model"] = token
                        self.context["context_window"] = infer_context_window(token)
            self.emit_update()
            return {"accepted": True, "control": "set_model"}
        if cmd == "/mode" and arg:
            mode_val = arg.split()[0].strip().lower().replace("_", "-")
            if mode_val in ("default", "auto", "plan", "yolo"):
                with self.lock:
                    self.permission_mode = mode_val
                    self.context["permission_mode"] = mode_val
                self.emit_update()
            return {"accepted": True, "control": "set_mode"}

        self._clear_active_question()
        with self.lock:
            self.append_user_message(clean)
            self.status = "working"
            self.status_message = "正在思考…"
            self._turn_started_ms = now_ms()
        self.emit_update("prompt_accepted")

        threading.Thread(target=self._start_turn, args=(clean, client_msg_id), daemon=True).start()
        return {"accepted": True}

    def _reset_thread(self) -> None:
        res = self._call_rpc(
            "thread/start",
            {
                "cwd": self.cwd,
                "approvalPolicy": self._approval_policy_for_mode(),
                "sandbox": self._sandbox_for_mode(),
            },
            timeout=20.0,
        )
        self._clear_active_question()
        with self.lock:
            thread = res.get("thread") or {}
            tid = str(thread.get("id") or "")
            self.native_session_id = tid
            self.context["session_id"] = tid
            self.messages.clear()
            self.tool_positions.clear()
            self._active_approval = None
            self.status = "idle"
            self.status_message = "已开启新会话"
            self.context["context_tokens"] = 0
            self.context["context_percent"] = -1
            self.context["output_tokens"] = 0
            self.context["total_input_tokens"] = 0
            self.context["cache_read_tokens"] = 0
            self.context["turn_count"] = 0
        self.emit_update("session_reset")

    def _start_turn(self, text: str, client_msg_id: str) -> None:
        try:
            params: Dict[str, Any] = {
                "threadId": self.native_session_id,
                "input": [{"type": "text", "text": text}],
            }
            if self._requested_model:
                params["model"] = self._requested_model
            if self.context.get("reasoning_effort"):
                params["effort"] = self.context["reasoning_effort"]
            if client_msg_id:
                params["clientUserMessageId"] = client_msg_id
            res = self._call_rpc("turn/start", params, timeout=20.0)
            turn = res.get("turn") or {}
            with self.lock:
                self._active_turn_id = str(turn.get("id") or "")
        except Exception as exc:
            with self.lock:
                self.status = "idle"
                self.status_message = f"发送失败: {exc}"
            self.emit_update("turn_error")

    def cancel_turn(self) -> None:
        tid = self.native_session_id
        turn_id = self._active_turn_id
        if tid and turn_id:
            try:
                self._call_rpc("turn/interrupt", {"threadId": tid, "turnId": turn_id}, timeout=8.0)
            except Exception:
                pass
        self._clear_active_question()
        with self.lock:
            self.status = "idle"
            self.status_message = "已发送中断"
        self.emit_update("turn_cancelled")

    def resolve_permission(
        self, req_record: Dict[str, Any], decision: str, message: str = ""
    ) -> Dict[str, Any]:
        rpc_id = req_record["rpc_id"]
        if req_record.get("kind") == "codex_user_input":
            dec = (decision or "answer").strip().lower()
            q_dto = req_record.get("question") or {}
            if dec in ("deny", "cancel", "reject", "dismiss"):
                self._send_response(rpc_id, {"answers": {}})
            else:
                answers_by_id = parse_question_answers(message, q_dto)
                mapped = {
                    str(q.get("id") or ""): {"answers": answers_by_id.get(str(q.get("id") or ""), [])}
                    for q in (q_dto.get("questions") or [])
                    if q.get("id")
                }
                self._send_response(rpc_id, {"answers": mapped})
            with self.lock:
                self._active_question = None
                self.status = "working"
                self.status_message = "正在执行…"
            self.emit_update("question_resolved")
            return {"delivered": True, "status": "delivered", "message": "已提交回答"}

        dec = (decision or "allow").strip().lower()
        codex_dec = (
            "acceptForSession"
            if dec in ("allow_always", "always")
            else "accept"
            if dec in ("allow", "accept", "approve")
            else "decline"
        )
        self._send_response(rpc_id, {"decision": codex_dec})
        with self.lock:
            self._active_approval = None
            self.status = "working"
            self.status_message = "正在执行…"
        self.emit_update("permission_resolved")
        return {"delivered": True, "status": "delivered", "message": "已提交审批决定"}

    def list_history(self) -> List[Dict[str, Any]]:
        try:
            res = self._call_rpc("thread/list", {"limit": 40}, timeout=12.0)
            out = []
            for t in res.get("data") or []:
                out.append(
                    {
                        "id": str(t.get("id") or ""),
                        "title": str(t.get("name") or t.get("preview") or "Codex 会话")[:80],
                        "cwd": str(t.get("cwd") or ""),
                        "updated_at": str(t.get("updatedAt") or ""),
                        "step_count": len(t.get("turns") or []),
                        "status": str(t.get("status") or ""),
                    }
                )
            return out
        except Exception:
            return []

    def close(self) -> None:
        self._closed = True
        self._fail_all_pending_calls("session closed")
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        self._clear_active_question()
        with self.lock:
            self.status = "exited"
            self.exit_code = self.proc.returncode if self.proc else 0
        self.daemon.remove_pending_for_target(self.target_id)

    def _drain_stderr_loop(self) -> None:
        assert self.proc is not None and self.proc.stderr is not None
        for _ in iter(self.proc.stderr.readline, b""):
            pass

    def _read_stdout_loop(self) -> None:
        assert self.proc is not None and self.proc.stdout is not None
        for raw in iter(self.proc.stdout.readline, b""):
            text = raw.decode("utf-8", errors="replace").strip()
            if not text:
                continue
            try:
                msg = json.loads(text)
            except json.JSONDecodeError:
                continue
            if not isinstance(msg, dict):
                continue
            if self._dispatch_rpc_line(msg):
                continue
            method = str(msg.get("method") or "")
            params = msg.get("params") or {}
            if "id" in msg and method:
                self._handle_server_request(msg)
            elif method:
                self._handle_server_notification(method, params)

        rc = self.proc.poll()
        self._fail_all_pending_calls(f"Codex app-server exited ({rc})")
        if not self._closed:
            self._clear_active_question()
            with self.lock:
                self.status = "exited"
                self.exit_code = rc
                self.status_message = f"进程已退出 ({rc})" if rc is not None else "进程已退出"
                self._active_approval = None
            self.daemon.remove_pending_for_target(self.target_id)
            self.emit_update("session_exited")

    def _handle_server_notification(self, method: str, params: Dict[str, Any]) -> None:
        changed = False
        if method == "turn/started":
            turn = params.get("turn") or {}
            with self.lock:
                self._active_turn_id = str(turn.get("id") or self._active_turn_id)
                if not self._turn_started_ms:
                    self._turn_started_ms = now_ms()
                self.status = "working"
            changed = True
        elif method == "item/agentMessage/delta":
            self.append_assistant_text(str(params.get("delta") or ""))
            changed = True
        elif method in ("item/reasoning/summaryTextDelta", "item/reasoning/textDelta"):
            self.append_assistant_thinking(str(params.get("delta") or ""))
            changed = True
        elif method in ("item/started", "item/completed"):
            item = params.get("item") or {}
            itype = str(item.get("type") or "")
            iid = str(item.get("id") or "")
            if itype == "agentMessage":
                txt = str(item.get("text") or "")
                with self.lock:
                    if txt and iid not in self._agent_item_ids:
                        msg = self.ensure_assistant_message()
                        if not msg["text"]:
                            msg["text"] = txt
                    self._agent_item_ids.add(iid)
            elif itype in ("commandExecution", "fileChange", "mcpToolCall", "webSearch", "collabToolCall"):
                name = {
                    "commandExecution": "Bash",
                    "fileChange": "Edit",
                    "mcpToolCall": str(item.get("tool") or item.get("server") or "MCP"),
                    "webSearch": "Web",
                }.get(itype, itype)
                raw_cmd = item.get("command") or item.get("query") or ""
                summary = summarize_args({"command": raw_cmd}) or name
                in_detail = format_detail(
                    {k: item[k] for k in ("command", "cwd", "changes", "arguments", "query") if k in item}
                )
                out_detail = format_detail(item.get("aggregatedOutput") or item.get("result") or item.get("error"))
                st = "running" if method == "item/started" else (
                    "error" if (item.get("exitCode") not in (None, 0) or item.get("status") == "failed") else "done"
                )
                self.upsert_tool_call(iid, name, summary, in_detail, out_detail, st)
                changed = True
        elif method == "item/commandExecution/outputDelta":
            iid = str(params.get("itemId") or "")
            delta = str(params.get("delta") or "")
            if iid and delta:
                with self.lock:
                    pos = self.tool_positions.get(iid)
                    if pos is not None:
                        m_idx, t_idx = pos
                        tc = self.messages[m_idx]["tools"][t_idx]
                        tc["output_detail"] = truncate_text(tc["output_detail"] + delta, 12_000)
                        changed = True
        elif method == "thread/tokenUsage/updated":
            tu = params.get("tokenUsage") or {}
            last = tu.get("last") or {}
            win = int(tu.get("modelContextWindow") or 0)
            inp = int(last.get("inputTokens") or 0)
            cr = int(last.get("cachedInputTokens") or 0)
            out_tok = int(last.get("outputTokens") or 0) + int(last.get("reasoningOutputTokens") or 0)
            self.update_usage(
                context_tokens=inp if inp > 0 else None,
                context_window=win if win > 0 else None,
                turn_input=max(0, inp - cr),
                turn_cache_read=cr,
                turn_output=out_tok,
            )
            changed = True
        elif method == "turn/completed":
            self._clear_active_question()
            with self.lock:
                self._turn_started_ms = None
                self.status = "done" if self.messages else "idle"
                self.status_message = ""
            changed = True
        elif method == "serverRequest/resolved":
            self._clear_active_question()
            with self.lock:
                self._active_approval = None
            changed = True

        if changed:
            self.emit_update("session_update")

    def _handle_server_request(self, msg: Dict[str, Any]) -> None:
        method = str(msg.get("method") or "")
        rpc_id = msg["id"]
        params = msg.get("params") or {}
        if method in (
            "item/commandExecution/requestApproval",
            "item/fileChange/requestApproval",
            "item/permissions/requestApproval",
            "execCommandApproval",
            "applyPatchApproval",
        ):
            is_cmd = "command" in method.lower() or "exec" in method.lower()
            tool_name = "Bash" if is_cmd else "Edit"
            cmd_str = str(params.get("command") or "")
            summary = summarize_args({"command": cmd_str}) or str(params.get("reason") or tool_name)
            detail = format_detail(
                {k: params[k] for k in ("command", "cwd", "reason", "grantRoot") if k in params and params[k]}
            )
            request_id = f"codex:{self.target_id}:{rpc_id}"
            now = now_ms()
            approval_dto = {
                "request_id": request_id,
                "harness": "codex",
                "pane_id": self.target_id,
                "session_id": self.native_session_id,
                "cwd": str(params.get("cwd") or self.cwd),
                "tool_name": tool_name,
                "summary": summary,
                "input_detail": detail,
                "created_at_ms": now,
                "expires_at_ms": now + 600_000,
            }
            with self.lock:
                self._active_approval = approval_dto
                self.status = "waiting"
                self.status_message = f"等待审批 · {tool_name}"
            self.daemon.register_pending_permission(
                request_id,
                {
                    "target_id": self.target_id,
                    "rpc_id": rpc_id,
                    "approval": approval_dto,
                },
            )
            self.emit_update("permission_requested")
            return

        if method == "item/tool/requestUserInput":
            req_id = f"codex:q:{self.target_id}:{rpc_id}"
            q_dto = normalize_pending_question(req_id, "codex", params.get("questions"))
            if q_dto is None:
                self._send_response(rpc_id, {"answers": {}})
                return
            self._clear_active_question()
            with self.lock:
                self._active_question = q_dto
                self.status = "waiting"
                self.status_message = "等待回答问题"
            self.daemon.register_pending_permission(
                req_id,
                {
                    "target_id": self.target_id,
                    "kind": "codex_user_input",
                    "rpc_id": rpc_id,
                    "question": q_dto,
                },
            )
            self.emit_update("question_requested")
            return

        self._write_json_line(
            {
                "jsonrpc": "2.0",
                "id": rpc_id,
                "error": {"code": -32601, "message": f"Unsupported Codex server request: {method}"},
            }
        )


class ClaudeStreamAdapter(ManagedSession):
    """Claude Code `--input-format stream-json --output-format stream-json` adapter."""

    def __init__(
        self,
        daemon: "TermKiteDaemon",
        target_id: str,
        harness: str,
        cwd: str,
        title: str,
        command: str,
        permission_mode: str = "default",
        model: str = "",
    ):
        super().__init__(daemon, target_id, "claude", cwd, title, command, permission_mode, model)
        self._requested_model = model
        self._proc_lock = threading.Lock()
        self.proc: Optional[subprocess.Popen[bytes]] = None
        self._closed = False
        self._resume_sid = ""
        self._continue_last = False
        self._turn_last_step_ctx: Optional[int] = None

    def _clear_active_question(self) -> None:
        req_id = ""
        with self.lock:
            if self._active_question:
                req_id = str(self._active_question.get("request_id") or "")
            self._active_question = None
        if req_id:
            self.daemon.remove_pending_by_id(req_id)

    def _spawn_cmd(self) -> List[str]:
        override = os.environ.get("TERMKITE_CLAUDE_CMD", "").strip()
        if override:
            return shlex.split(override)
        exe = find_executable(("claude", "claude-code")) or "claude"
        cmd = [
            exe,
            "--print",
            "--input-format",
            "stream-json",
            "--output-format",
            "stream-json",
            "--verbose",
            "--include-partial-messages",
        ]
        if self.permission_mode == "yolo":
            cmd.append("--dangerously-skip-permissions")
        elif self.permission_mode in ("auto", "plan"):
            cmd.extend(["--permission-mode", self.permission_mode])
        else:
            cmd.extend(["--permission-prompt-tool", "stdio"])
        if self._requested_model:
            cmd.extend(["--model", self._requested_model])
        if self._resume_sid:
            cmd.extend(["--resume", self._resume_sid])
        elif self._continue_last:
            cmd.append("--continue")
        return cmd

    def _write_line(self, payload: Dict[str, Any]) -> None:
        proc = self.proc
        if proc is None or proc.stdin is None or proc.poll() is not None:
            raise RuntimeError("Claude stream process is not running")
        raw = (json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
        with self._proc_lock:
            proc.stdin.write(raw)
            proc.stdin.flush()

    def start(self, resume_session_id: str = "", continue_last: bool = False) -> None:
        self._resume_sid = resume_session_id.strip()
        self._continue_last = continue_last
        eff_cwd = expand_cwd(self.cwd)
        if not os.path.isdir(eff_cwd):
            eff_cwd = os.path.expanduser("~")
        self.cwd = eff_cwd
        self.context["cwd"] = eff_cwd

        self.proc = subprocess.Popen(
            self._spawn_cmd(),
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            cwd=eff_cwd,
            bufsize=0,
        )
        self.pid = self.proc.pid
        threading.Thread(target=self._read_stdout_loop, daemon=True).start()
        threading.Thread(target=self._drain_stderr_loop, daemon=True).start()
        self.emit_update("session_ready")

    def send_prompt(self, text: str, client_msg_id: str = "") -> Dict[str, Any]:
        clean = (text or "").strip()
        if not clean:
            return {"accepted": False, "reason": "empty"}
        with self.lock:
            if client_msg_id:
                if client_msg_id in self.seen_client_msg_ids:
                    return {"accepted": True, "deduplicated": True}
                self.seen_client_msg_ids.append(client_msg_id)

        cmd = clean.split(None, 1)[0].lower()
        if cmd in ("/new", "/clear", "/reset"):
            threading.Thread(target=self._restart_clean, daemon=True).start()
            return {"accepted": True, "control": "reset"}

        self._clear_active_question()
        with self.lock:
            self.append_user_message(clean)
            self.status = "working"
            self.status_message = "正在思考…"
            self._turn_started_ms = now_ms()
            self._turn_last_step_ctx = None
        self.emit_update("prompt_accepted")

        self._write_line({"type": "user", "message": {"role": "user", "content": clean}})
        return {"accepted": True}

    def _restart_clean(self) -> None:
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=2)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        self._clear_active_question()
        with self.lock:
            self.messages.clear()
            self.tool_positions.clear()
            self._active_approval = None
            self._turn_last_step_ctx = None
            self.native_session_id = ""
            self.context["session_id"] = ""
            self.status = "idle"
            self.status_message = "已开启新会话"
        self.start()

    def cancel_turn(self) -> None:
        if self.proc and self.proc.poll() is None:
            try:
                self.proc.send_signal(signal.SIGINT)
            except OSError:
                pass
        self._clear_active_question()
        with self.lock:
            self._turn_last_step_ctx = None
            self.status = "idle"
            self.status_message = "已发送中断"
        self.emit_update("turn_cancelled")

    def resolve_permission(
        self, req_record: Dict[str, Any], decision: str, message: str = ""
    ) -> Dict[str, Any]:
        req_id = req_record["control_id"]
        dec = (decision or "allow").strip().lower()
        if req_record.get("kind") == "claude_ask_question":
            q_dto = req_record.get("question") or {}
            if dec in ("deny", "cancel", "reject", "dismiss"):
                resp_body: Dict[str, Any] = {
                    "behavior": "deny",
                    "message": message or "User cancelled question",
                }
            else:
                answers_by_id = parse_question_answers(message, q_dto)
                answers_map: Dict[str, str] = {}
                for q in q_dto.get("questions") or []:
                    qid = str(q.get("id") or "")
                    qtext = str(q.get("question") or "")
                    vals = answers_by_id.get(qid) or []
                    if qtext and vals:
                        answers_map[qtext] = ", ".join(vals)
                updated_in = dict(req_record.get("tool_input") or {})
                updated_in["answers"] = answers_map
                resp_body = {"behavior": "allow", "updatedInput": updated_in}
            self._write_line(
                {
                    "type": "control_response",
                    "response": {
                        "subtype": "success",
                        "request_id": req_id,
                        "response": resp_body,
                    },
                }
            )
            with self.lock:
                self._active_question = None
                self.status = "working"
                self.status_message = "正在执行…"
            self.emit_update("question_resolved")
            return {"delivered": True, "status": "delivered", "message": "已提交回答"}
        allow = dec in ("allow", "allow_always", "accept", "approve", "always")
        payload = {
            "type": "control_response",
            "response": {
                "subtype": "success",
                "request_id": req_id,
                "response": (
                    {"behavior": "allow", "updatedInput": req_record.get("tool_input") or {}}
                    if allow
                    else {"behavior": "deny", "message": message or "Denied from TermKite"}
                ),
            },
        }
        self._write_line(payload)
        with self.lock:
            self._active_approval = None
            self.status = "working"
            self.status_message = "正在执行…"
        self.emit_update("permission_resolved")
        return {"delivered": True, "status": "delivered", "message": "已提交审批决定"}

    def close(self) -> None:
        self._closed = True
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        self._clear_active_question()
        with self.lock:
            self.status = "exited"
            self.exit_code = self.proc.returncode if self.proc else 0
        self.daemon.remove_pending_for_target(self.target_id)

    def _drain_stderr_loop(self) -> None:
        assert self.proc is not None and self.proc.stderr is not None
        for _ in iter(self.proc.stderr.readline, b""):
            pass

    def _read_stdout_loop(self) -> None:
        assert self.proc is not None and self.proc.stdout is not None
        for raw in iter(self.proc.stdout.readline, b""):
            text = raw.decode("utf-8", errors="replace").strip()
            if not text:
                continue
            try:
                ev = json.loads(text)
            except json.JSONDecodeError:
                continue
            if isinstance(ev, dict):
                self._handle_event(ev)

        rc = self.proc.poll()
        if not self._closed:
            self._clear_active_question()
            with self.lock:
                self.status = "exited"
                self.exit_code = rc
                self.status_message = f"进程已退出 ({rc})" if rc is not None else "进程已退出"
                self._active_approval = None
                self._turn_last_step_ctx = None
            self.daemon.remove_pending_for_target(self.target_id)
            self.emit_update("session_exited")

    def _handle_event(self, ev: Dict[str, Any]) -> None:
        etype = str(ev.get("type") or "")
        if ev.get("session_id"):
            with self.lock:
                self.native_session_id = str(ev["session_id"])
                self.context["session_id"] = self.native_session_id

        if etype == "system" and ev.get("subtype") == "init":
            with self.lock:
                if ev.get("model"):
                    m = str(ev["model"])
                    self.context["model"] = m
                    self.context["context_window"] = infer_context_window(m)
                if ev.get("permissionMode"):
                    self.context["permission_mode"] = str(ev["permissionMode"])
                if ev.get("cwd"):
                    self.cwd = str(ev["cwd"])
                    self.context["cwd"] = self.cwd
            self.emit_update("session_update")
            return

        if etype == "stream_event":
            inner = ev.get("event") or {}
            if inner.get("type") == "content_block_delta":
                delta = inner.get("delta") or {}
                dtype = delta.get("type")
                if dtype == "text_delta":
                    self.append_assistant_text(str(delta.get("text") or ""))
                    self.emit_update("session_update")
                elif dtype == "thinking_delta":
                    self.append_assistant_thinking(str(delta.get("thinking") or ""))
                    self.emit_update("session_update")
            return

        if etype == "assistant":
            msg = ev.get("message") or {}
            if isinstance(msg, dict):
                if msg.get("model"):
                    with self.lock:
                        m = str(msg["model"])
                        self.context["model"] = m
                        self.context["context_window"] = infer_context_window(m)
                usage = msg.get("usage")
                if isinstance(usage, dict):
                    step_ctx = (
                        int(usage.get("input_tokens") or 0)
                        + int(usage.get("cache_read_input_tokens") or 0)
                        + int(usage.get("cache_creation_input_tokens") or 0)
                    )
                    if step_ctx > 0:
                        with self.lock:
                            self._turn_last_step_ctx = step_ctx
                        self.update_usage(context_tokens=step_ctx)
                for block in msg.get("content") or []:
                    if not isinstance(block, dict):
                        continue
                    btype = block.get("type")
                    if btype == "tool_use":
                        cid = str(block.get("id") or "")
                        name = str(block.get("name") or "Tool")
                        inp = block.get("input")
                        self.upsert_tool_call(cid, name, summarize_args(inp), format_detail(inp), "", "running")
                    elif btype == "text" and block.get("text"):
                        with self.lock:
                            m = self.ensure_assistant_message()
                            if not m["text"]:
                                m["text"] = str(block["text"])
            self.emit_update("session_update")
            return

        if etype == "user":
            msg = ev.get("message") or {}
            for block in (msg.get("content") or []) if isinstance(msg, dict) else []:
                if isinstance(block, dict) and block.get("type") == "tool_result":
                    cid = str(block.get("tool_use_id") or "")
                    is_err = bool(block.get("is_error"))
                    self.upsert_tool_call(
                        cid,
                        "",
                        "",
                        "",
                        format_detail(block.get("content")),
                        "error" if is_err else "done",
                    )
            self.emit_update("session_update")
            return

        if etype == "control_request":
            req_id = str(ev.get("request_id") or uuid.uuid4().hex)
            req = ev.get("request") or {}
            tool_name = str(req.get("tool_name") or "Tool")
            tool_input = req.get("input") or {}
            if (
                tool_name == "AskUserQuestion"
                and isinstance(tool_input, dict)
                and isinstance(tool_input.get("questions"), list)
            ):
                q_req_id = f"claude:q:{self.target_id}:{req_id}"
                q_dto = normalize_pending_question(q_req_id, "claude", tool_input.get("questions"))
                if q_dto is not None:
                    self._clear_active_question()
                    with self.lock:
                        self._active_question = q_dto
                        self.status = "waiting"
                        self.status_message = "等待回答问题"
                    self.daemon.register_pending_permission(
                        q_req_id,
                        {
                            "target_id": self.target_id,
                            "kind": "claude_ask_question",
                            "control_id": req_id,
                            "tool_input": tool_input,
                            "question": q_dto,
                        },
                    )
                    self.emit_update("question_requested")
                    return
            request_id = f"claude:{self.target_id}:{req_id}"
            now = now_ms()
            approval_dto = {
                "request_id": request_id,
                "harness": "claude",
                "pane_id": self.target_id,
                "session_id": self.native_session_id,
                "cwd": self.cwd,
                "tool_name": tool_name,
                "summary": summarize_args(tool_input) or tool_name,
                "input_detail": format_detail(tool_input),
                "created_at_ms": now,
                "expires_at_ms": now + 600_000,
            }
            with self.lock:
                self._active_approval = approval_dto
                self.status = "waiting"
                self.status_message = f"等待审批 · {tool_name}"
            self.daemon.register_pending_permission(
                request_id,
                {
                    "target_id": self.target_id,
                    "control_id": req_id,
                    "tool_input": tool_input,
                    "approval": approval_dto,
                },
            )
            self.emit_update("permission_requested")
            return

        if etype == "result":
            usage = ev.get("usage") or {}
            inp = int(usage.get("input_tokens") or 0)
            cr = int(usage.get("cache_read_input_tokens") or 0)
            cw = int(usage.get("cache_creation_input_tokens") or 0)
            out_tok = int(usage.get("output_tokens") or 0)
            dur = int(ev.get("duration_ms") or 0) or (
                max(0, now_ms() - self._turn_started_ms) if self._turn_started_ms else 0
            )
            with self.lock:
                last_step_ctx = self._turn_last_step_ctx
                self._turn_last_step_ctx = None
            ctx_tok = (
                last_step_ctx
                if last_step_ctx is not None
                else ((inp + cr + cw) if (inp + cr + cw) > 0 else None)
            )
            self.update_usage(
                context_tokens=ctx_tok,
                turn_input=inp + cw,
                turn_cache_read=cr,
                turn_output=out_tok,
                duration_ms=dur,
                cost_usd=ev.get("total_cost_usd"),
            )
            self._clear_active_question()
            with self.lock:
                self._turn_started_ms = None
                self.status = "done" if self.messages else "idle"
                self.status_message = ""
            self.emit_update("turn_completed")


class TermKiteDaemon:
    """Central remote Unix-socket daemon hosting all active harness sessions."""

    def __init__(self, root_dir: str):
        self.root_dir = root_dir
        self.sock_path = os.path.join(root_dir, "daemon.sock")
        self.pid_path = os.path.join(root_dir, "daemon.pid")
        self.lock_path = os.path.join(root_dir, "daemon.lock")

        self._lock = threading.RLock()
        self._seq = 0
        self._ring: collections.deque[Dict[str, Any]] = collections.deque(maxlen=RING_CAPACITY)
        self._clients: List[ClientSubscriber] = []
        self._sessions: Dict[str, ManagedSession] = {}
        self._pending_permissions: Dict[str, Dict[str, Any]] = {}
        self._running = True
        self._session_counter = 0

    def publish_event(self, event: Dict[str, Any]) -> int:
        with self._lock:
            self._seq += 1
            seq = self._seq
            stamped = dict(event)
            stamped["seq"] = seq
            self._ring.append(stamped)
            clients = list(self._clients)

        dead: List[ClientSubscriber] = []
        for client in clients:
            if not client.send_event(stamped):
                dead.append(client)
        if dead:
            with self._lock:
                for c in dead:
                    if c in self._clients:
                        self._clients.remove(c)
        return seq

    def register_pending_permission(self, request_id: str, record: Dict[str, Any]) -> None:
        with self._lock:
            self._pending_permissions[request_id] = record

    def remove_pending_by_id(self, request_id: str) -> None:
        if not request_id:
            return
        with self._lock:
            self._pending_permissions.pop(request_id, None)

    def remove_pending_for_target(self, target_id: str) -> None:
        with self._lock:
            to_drop = [k for k, v in self._pending_permissions.items() if v.get("target_id") == target_id]
            for k in to_drop:
                self._pending_permissions.pop(k, None)

    def _adapter_cls(self, harness: str):
        if harness in ("agy", "cursor"):
            return AcpHarnessAdapter
        if harness == "codex":
            return CodexAppServerAdapter
        if harness == "claude":
            return ClaudeStreamAdapter
        return AcpHarnessAdapter

    def handle_rpc(self, method: str, params: Dict[str, Any]) -> Dict[str, Any]:
        if method == "daemon/health":
            with self._lock:
                return {
                    "version": DAEMON_VERSION,
                    "pid": os.getpid(),
                    "session_count": len(self._sessions),
                    "latest_seq": self._seq,
                    "pending_count": len(self._pending_permissions),
                }

        if method == "daemon/list_sessions":
            with self._lock:
                items = [s.to_item_dto() for s in self._sessions.values()]
                items.sort(key=lambda i: int(i.get("created_ms", 0)), reverse=True)
                return {
                    "version": f"daemon-{DAEMON_VERSION}",
                    "running": True,
                    "workspaces": ["Direct ACP"] if items else [],
                    "items": items,
                    "note": "",
                }

        if method == "daemon/create_session":
            harness = normalize_harness(str(params.get("harness") or params.get("name") or "agy"))
            cwd = str(params.get("cwd") or "~")
            perm = str(params.get("permission_mode") or "default").lower()
            model = str(params.get("model") or "")
            resume_id = str(params.get("resume_session_id") or "")
            cont = bool(params.get("continue_last", False))
            command = str(params.get("command") or harness)
            title = str(params.get("title") or display_agent_name(harness))

            with self._lock:
                self._session_counter += 1
                target_id = f"{harness}-{self._session_counter}-{uuid.uuid4().hex[:6]}"
                cls = self._adapter_cls(harness)
                sess = cls(self, target_id, harness, cwd, title, command, perm, model)
                self._sessions[target_id] = sess
            try:
                sess.start(resume_session_id=resume_id, continue_last=cont)
            except Exception:
                with self._lock:
                    self._sessions.pop(target_id, None)
                try:
                    sess.close()
                except Exception:
                    pass
                raise
            item = sess.to_item_dto()
            item["target_id"] = target_id
            return item

        if method == "daemon/get_snapshot":
            tid = str(params.get("target_id") or "")
            with self._lock:
                sess = self._sessions.get(tid)
            if sess is None:
                raise KeyError(f"Unknown target_id: {tid}")
            return sess.to_snapshot_dto()

        if method == "daemon/send_prompt":
            tid = str(params.get("target_id") or "")
            text = str(params.get("text") or "")
            cmsg = str(params.get("client_msg_id") or "")
            with self._lock:
                sess = self._sessions.get(tid)
            if sess is None:
                raise KeyError(f"Unknown target_id: {tid}")
            return sess.send_prompt(text, cmsg)

        if method == "daemon/cancel_turn":
            tid = str(params.get("target_id") or "")
            with self._lock:
                sess = self._sessions.get(tid)
            if sess is None:
                raise KeyError(f"Unknown target_id: {tid}")
            sess.cancel_turn()
            return {"cancelled": True}

        if method == "daemon/respond_permission":
            req_id = str(params.get("request_id") or "")
            decision = str(params.get("decision") or "allow")
            message = str(params.get("message") or "")
            if decision.strip().lower() == "passthrough":
                return {
                    "delivered": False,
                    "status": "unsupported",
                    "message": "直连会话无终端审批菜单，请直接选择允许或拒绝",
                }
            with self._lock:
                rec = self._pending_permissions.pop(req_id, None)
                sess = self._sessions.get(rec["target_id"]) if rec else None
            if rec is None or sess is None:
                return {
                    "delivered": False,
                    "status": "already_resolved",
                    "message": "审批请求已过期或已处理",
                }
            res = sess.resolve_permission(rec, decision, message)
            if res.get("status") == "invalid":
                with self._lock:
                    self._pending_permissions[req_id] = rec
            return res

        if method == "daemon/close_session":
            tid = str(params.get("target_id") or "")
            with self._lock:
                sess = self._sessions.pop(tid, None)
            if sess is None:
                return {"closed": False}
            sess.close()
            self.publish_event(
                {
                    "type": "event",
                    "kind": "session_closed",
                    "target_id": tid,
                    "item": sess.to_item_dto(),
                }
            )
            return {"closed": True}

        if method == "daemon/list_history":
            harness = normalize_harness(str(params.get("harness") or "agy"))
            cwd = expand_cwd(str(params.get("cwd") or "~"))
            with self._lock:
                live = next((s for s in self._sessions.values() if s.harness == harness), None)
            if live is not None and hasattr(live, "list_history"):
                return {"sessions": live.list_history()}
            return {"sessions": self._ephemeral_list_history(harness, cwd)}

        if method == "daemon/shutdown":
            self._running = False
            return {"shutting_down": True}

        raise ValueError(f"Method not found: {method}")

    def _ephemeral_list_history(self, harness: str, cwd: str) -> List[Dict[str, Any]]:
        if harness not in ("agy", "cursor", "codex"):
            return []
        cls = self._adapter_cls(harness)
        temp = cls(self, f"hist-{uuid.uuid4().hex[:6]}", harness, cwd, harness, harness)
        try:
            eff_cwd = cwd if os.path.isdir(cwd) else os.path.expanduser("~")
            cmd = temp._spawn_cmd()
            temp.proc = subprocess.Popen(
                cmd,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                cwd=eff_cwd,
                bufsize=0,
            )
            threading.Thread(target=temp._read_stdout_loop, daemon=True).start()
            threading.Thread(target=temp._drain_stderr_loop, daemon=True).start()
            if harness in ("agy", "cursor"):
                temp._call_rpc(
                    "initialize",
                    {"protocolVersion": 1, "clientCapabilities": {}, "clientInfo": {"name": "termkite", "version": "1"}},
                    timeout=10.0,
                )
            else:
                temp._call_rpc(
                    "initialize",
                    {"clientInfo": {"name": "termkite", "version": "1"}, "capabilities": {}},
                    timeout=10.0,
                )
                temp._send_notification("initialized", {})
            return temp.list_history()
        except Exception:
            return []
        finally:
            temp.close()

    def attach_subscriber(
        self, conn: socket.socket, since_seq: int, target_filter: Optional[str] = None
    ) -> ClientSubscriber:
        client = ClientSubscriber(conn)
        client.target_filter = target_filter or None
        with client.write_lock:
            with self._lock:
                replay = [ev for ev in self._ring if int(ev.get("seq", 0)) > since_seq]
                cur_seq = self._seq
                items = [s.to_item_dto() for s in self._sessions.values()]
                self._clients.append(client)

            client.send_json_unlocked(
                {
                    "type": "attached",
                    "version": DAEMON_VERSION,
                    "latest_seq": cur_seq,
                    "items": items,
                }
            )
            for ev in replay:
                if client.target_filter and ev.get("target_id") not in (None, "", client.target_filter):
                    continue
                ev_seq = int(ev.get("seq", 0))
                if ev_seq > client.last_sent_seq:
                    client.send_json_unlocked(ev)
                    client.last_sent_seq = ev_seq
        return client

    def _serve_client(self, conn: socket.socket) -> None:
        sub: Optional[ClientSubscriber] = None
        f = conn.makefile("r", encoding="utf-8", errors="replace")
        try:
            for raw_line in f:
                line = raw_line.strip()
                if not line:
                    continue
                try:
                    req = json.loads(line)
                except json.JSONDecodeError as exc:
                    conn.sendall(
                        (
                            json.dumps({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": str(exc)}})
                            + "\n"
                        ).encode("utf-8")
                    )
                    continue

                method = req.get("method")
                rid = req.get("id")
                params = req.get("params") or {}
                if method == "daemon/subscribe":
                    since = int(params.get("since_seq") or 0)
                    tfilter = params.get("target_id")
                    sub = self.attach_subscriber(conn, since, str(tfilter) if tfilter else None)
                    # Keep socket open until client disconnects or daemon exits
                    while self._running and not sub.closed:
                        readable, _, _ = select.select([conn], [], [], 0.5)
                        if readable:
                            try:
                                chunk = conn.recv(1)
                            except OSError:
                                break
                            if not chunk:
                                break
                    break

                try:
                    res = self.handle_rpc(str(method), params if isinstance(params, dict) else {})
                    resp = {"jsonrpc": "2.0", "id": rid, "result": res}
                except Exception as exc:
                    resp = {"jsonrpc": "2.0", "id": rid, "error": {"code": -32000, "message": str(exc)}}
                conn.sendall((json.dumps(resp, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8"))
                if not self._running:
                    break
        except OSError:
            pass
        finally:
            if sub is not None:
                sub.closed = True
                with self._lock:
                    if sub in self._clients:
                        self._clients.remove(sub)
            try:
                f.close()
            except OSError:
                pass
            try:
                conn.close()
            except OSError:
                pass

    def serve(self) -> None:
        os.makedirs(self.root_dir, mode=0o700, exist_ok=True)
        try:
            os.chmod(self.root_dir, 0o700)
        except OSError:
            pass

        lock_fd = open(self.lock_path, "w", encoding="utf-8")
        try:
            fcntl.flock(lock_fd.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            # Another healthy daemon already holds the lock
            return

        if os.path.exists(self.sock_path):
            try:
                os.unlink(self.sock_path)
            except OSError:
                pass

        with open(self.pid_path, "w", encoding="utf-8") as pf:
            pf.write(str(os.getpid()))

        srv = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        srv.bind(self.sock_path)
        os.chmod(self.sock_path, 0o600)
        srv.listen(16)
        srv.settimeout(0.4)

        def on_sig(_sig: int, _frame: Any) -> None:
            self._running = False

        signal.signal(signal.SIGTERM, on_sig)
        signal.signal(signal.SIGINT, on_sig)

        try:
            while self._running:
                try:
                    conn, _ = srv.accept()
                except socket.timeout:
                    continue
                threading.Thread(target=self._serve_client, args=(conn,), daemon=True).start()
        finally:
            try:
                srv.close()
            except OSError:
                pass
            with self._lock:
                sessions = list(self._sessions.values())
                self._sessions.clear()
            for s in sessions:
                try:
                    s.close()
                except Exception:
                    pass
            for p in (self.sock_path, self.pid_path):
                if os.path.exists(p):
                    try:
                        os.unlink(p)
                    except OSError:
                        pass
            try:
                fcntl.flock(lock_fd.fileno(), fcntl.LOCK_UN)
                lock_fd.close()
            except OSError:
                pass


def socket_rpc_call(sock_path: str, req: Dict[str, Any], timeout: float = 35.0) -> Dict[str, Any]:
    conn = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    conn.settimeout(timeout)
    conn.connect(sock_path)
    try:
        conn.sendall((json.dumps(req, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8"))
        f = conn.makefile("r", encoding="utf-8", errors="replace")
        line = f.readline()
        if not line:
            raise EOFError("Daemon closed socket without response")
        return json.loads(line)
    finally:
        conn.close()


def cli_daemonize(root_dir: str) -> int:
    sock_path = os.path.join(root_dir, "daemon.sock")
    try:
        res = socket_rpc_call(sock_path, {"jsonrpc": "2.0", "id": 1, "method": "daemon/health", "params": {}}, timeout=1.5)
        if res.get("result", {}).get("version") == DAEMON_VERSION:
            return 0
    except OSError:
        pass

    subprocess.Popen(
        [sys.executable, os.path.abspath(__file__), "--serve", "--root", root_dir],
        start_new_session=True,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        close_fds=True,
    )
    deadline = time.time() + 5.0
    while time.time() < deadline:
        if os.path.exists(sock_path):
            try:
                res = socket_rpc_call(
                    sock_path,
                    {"jsonrpc": "2.0", "id": 1, "method": "daemon/health", "params": {}},
                    timeout=1.5,
                )
                if "result" in res:
                    return 0
            except OSError:
                pass
        time.sleep(0.05)
    sys.stderr.write("Timed out waiting for daemon socket\n")
    return 1


def cli_subscribe(root_dir: str, since_seq: int, target_id: str) -> int:
    sock_path = os.path.join(root_dir, "daemon.sock")
    conn = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    conn.connect(sock_path)
    try:
        req = {
            "jsonrpc": "2.0",
            "id": 1,
            "method": "daemon/subscribe",
            "params": {"since_seq": since_seq, "target_id": target_id or None},
        }
        conn.sendall((json.dumps(req, separators=(",", ":")) + "\n").encode("utf-8"))
        f = conn.makefile("r", encoding="utf-8", errors="replace")
        for line in f:
            sys.stdout.write(line)
            sys.stdout.flush()
    except (OSError, BrokenPipeError):
        pass
    finally:
        conn.close()
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="TermKite lightweight remote AI daemon")
    parser.add_argument("--root", default=DEFAULT_ROOT, help="Daemon runtime directory")
    parser.add_argument("--serve", action="store_true", help="Run Unix socket daemon")
    parser.add_argument("--daemonize", action="store_true", help="Detach daemon in background")
    parser.add_argument("--rpc", action="store_true", help="Send one JSON-RPC request from stdin")
    parser.add_argument("--subscribe", action="store_true", help="Stream NDJSON events from daemon")
    parser.add_argument("--since", type=int, default=0, help="Replay events after seq")
    parser.add_argument("--target", default="", help="Optional target_id filter")
    parser.add_argument("--health", action="store_true", help="Query daemon health")
    args = parser.parse_args()

    root = os.path.expanduser(args.root)
    sock_path = os.path.join(root, "daemon.sock")

    if args.serve and args.daemonize:
        return cli_daemonize(root)
    if args.serve:
        TermKiteDaemon(root).serve()
        return 0
    if args.health:
        try:
            resp = socket_rpc_call(sock_path, {"jsonrpc": "2.0", "id": 1, "method": "daemon/health", "params": {}}, timeout=3.0)
            sys.stdout.write(json.dumps(resp, ensure_ascii=False) + "\n")
            return 0
        except Exception as exc:
            sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": 1, "error": {"code": -32000, "message": str(exc)}}) + "\n")
            return 1
    if args.subscribe:
        return cli_subscribe(root, args.since, args.target)
    if args.rpc:
        raw = sys.stdin.read().strip()
        if not raw:
            sys.stderr.write("Empty JSON-RPC input\n")
            return 1
        req = json.loads(raw)
        resp = socket_rpc_call(sock_path, req, timeout=45.0)
        sys.stdout.write(json.dumps(resp, ensure_ascii=False, separators=(",", ":")) + "\n")
        return 0

    parser.print_help()
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
