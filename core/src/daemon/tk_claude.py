from __future__ import annotations

import json
import os
import shlex
import signal
import subprocess
import threading
import uuid
from typing import Any, Dict, List, Optional
from tk_common import (
    project_dir,
    find_executable,
    format_detail,
    infer_context_window,
    normalize_pending_question,
    now_ms,
    parse_question_answers,
    summarize_args,
)
from tk_session import ManagedSession


class ClaudeStreamAdapter(ManagedSession):
    """Claude Code `--input-format stream-json --output-format stream-json` adapter."""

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
        super().__init__(daemon, target_id, "claude", cwd, title, permission_mode, model)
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
        eff_cwd = project_dir(self.cwd)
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
        if not self.proc or self.proc.poll() is not None:
            raise ValueError("Claude 会话已退出")
        self.proc.send_signal(signal.SIGINT)
        self.daemon.remove_pending_for_target(self.target_id)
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
        dec = decision
        if req_record.get("kind") == "claude_ask_question":
            q_dto = req_record.get("question") or {}
            if dec == "cancel":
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
        allow = dec == "allow"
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
            if self.native_session_id and ev["session_id"] != self.native_session_id:
                return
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
            req_id = str(ev.get("request_id") or "")
            req = ev.get("request") or {}
            if not req_id:
                return
            if req.get("subtype") != "can_use_tool":
                self._write_line({"type": "control_response", "response": {
                    "subtype": "error", "request_id": req_id, "error": "Unsupported request",
                }})
                return
            tool_name = str(req.get("tool_name") or "Tool")
            tool_input = req.get("input") or {}
            if (
                tool_name == "AskUserQuestion"
                and isinstance(tool_input, dict)
                and isinstance(tool_input.get("questions"), list)
            ):
                q_req_id = f"claude:q:{self.target_id}:{uuid.uuid4().hex}"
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
            self.request_approval(
                "claude", tool_name, summarize_args(tool_input) or tool_name, format_detail(tool_input),
                control_id=req_id, tool_input=tool_input,
            )
            return

        if etype == "result":
            self.daemon.remove_pending_for_target(self.target_id)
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
