from __future__ import annotations

import collections
import json
import subprocess
import threading
import uuid
from typing import Any, Dict, List, Optional, Tuple
from tk_common import (
    compute_tps,
    display_agent_name,
    infer_context_window,
    normalize_tool_status,
    now_ms,
)


class ManagedSession:
    """Base unified session state shared by all harness adapters."""

    def __init__(
        self,
        daemon: "TermKiteDaemon",
        target_id: str,
        harness: str,
        cwd: str,
        title: str,
        permission_mode: str = "default",
        model: str = "",
    ):
        self.daemon = daemon
        self.target_id = target_id
        self.harness = harness
        self.cwd = cwd
        self.title = title or display_agent_name(harness)
        self.summary = ""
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
            "model_label": model or "",
            "fast_mode": False,
            "model_choices": [],
            "session_options": [],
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

    def request_approval(self, provider: str, tool: str, summary: str, detail: str,
                         *, cwd: str = "", **protocol_fields: Any) -> None:
        # Provider request IDs may be reused after reconnect or a new turn.
        request_id = f"{provider}:{self.target_id}:{uuid.uuid4().hex}"
        now = now_ms()
        approval = {
            "request_id": request_id,
            "harness": self.harness,
            "target_id": self.target_id,
            "session_id": self.native_session_id,
            "cwd": cwd or self.cwd,
            "tool_name": tool,
            "summary": summary,
            "input_detail": detail,
            "created_at_ms": now,
            "expires_at_ms": now + 600_000,
        }
        self.daemon.register_pending_permission(request_id, {
            "target_id": self.target_id, "approval": approval, **protocol_fields,
        })
        self.emit_update("permission_requested")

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
                "workspace": "TermKite",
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
                "source": {"codex": "codex_app_server", "claude": "claude_stream_json"}.get(self.harness, "acp_daemon"),
                "agent_kind": display_agent_name(self.harness),
                "status": effective_status,
                "status_message": effective_msg,
                "session_title": self.title,
                "session_summary": self.summary,
                "messages": list(self.messages[-120:]),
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

    def _rpc_error(self, error: Any) -> RuntimeError:
        return RuntimeError(error.get("message") if isinstance(error, dict) else str(error))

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
                raise self._rpc_error(msg["error"])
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
