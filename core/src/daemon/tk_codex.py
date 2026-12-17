from __future__ import annotations

from collections import deque
import json
import os
import shlex
import subprocess
import threading
import uuid
from typing import Any, Dict, List, Optional
from tk_common import (
    DAEMON_VERSION,
    project_dir,
    find_executable,
    format_detail,
    infer_context_window,
    normalize_pending_question,
    now_ms,
    parse_question_answers,
    summarize_args,
    truncate_text,
)
from tk_session import JsonRpcStdioMixin, ManagedSession


class CodexAppServerAdapter(ManagedSession, JsonRpcStdioMixin):
    """Codex App Server JSON-RPC adapter (`codex app-server --stdio` / `proxy`)."""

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
        super().__init__(daemon, target_id, "codex", cwd, title, permission_mode, model)
        self._init_rpc()
        self._requested_model = model
        self._active_turn_id = ""
        self._turn_generation = 0
        self._resetting = False
        self._finished_turn_ids: deque[str] = deque(maxlen=64)
        self._requested_service_tier: Optional[str] = None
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
        eff_cwd = project_dir(self.cwd)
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
            if not chosen_resume:
                raise ValueError("当前项目没有可继续的会话")

        if chosen_resume:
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
        else:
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
                tier = str(res["serviceTier"])
                self.context["service_tier"] = {"priority": "fast", "default": "standard"}.get(tier, tier)
            if thread.get("name"):
                self.title = str(thread["name"])

        self.emit_update("session_ready")

    def send_prompt(self, text: str, client_msg_id: str = "") -> Dict[str, Any]:
        clean = (text or "").strip()
        if not clean:
            return {"accepted": False, "reason": "empty"}
        parts = clean.split(None, 1)
        cmd = parts[0].lower()
        arg = parts[1].strip() if len(parts) > 1 else ""
        is_reset = cmd in ("/new", "/clear", "/reset")
        is_setting = cmd in ("/model", "/mode") and bool(arg)
        with self.lock:
            if client_msg_id and client_msg_id in self.seen_client_msg_ids:
                return {"accepted": True, "deduplicated": True}
            if self._resetting:
                return {"accepted": False, "reason": "busy", "message": "正在切换 Codex 会话，请稍后再试"}
            if (not is_setting and self._turn_started_ms is not None) or (
                is_reset and (self._active_approval or self._active_question)
            ):
                return {"accepted": False, "reason": "busy", "message": "请等待当前 Codex 任务结束或中断后再试"}
            if is_reset:
                self._resetting = True
            if client_msg_id:
                self.seen_client_msg_ids.append(client_msg_id)
            if not is_reset and not is_setting:
                self.append_user_message(clean)
                self.status = "working"
                self.status_message = "正在思考…"
                self._turn_started_ms = now_ms()
                self._turn_generation += 1
                generation = self._turn_generation

        if is_reset:
            threading.Thread(target=self._reset_thread, daemon=True).start()
            return {"accepted": True, "control": "reset"}
        if cmd == "/model" and arg:
            with self.lock:
                for token in arg.split():
                    if token.startswith("--reasoning="):
                        self.context["reasoning_effort"] = token.split("=", 1)[1].strip()
                    elif token.startswith("--speed="):
                        spd = token.split("=", 1)[1].strip().lower()
                        if spd in ("fast", "standard"):
                            self._requested_service_tier = "priority" if spd == "fast" else "default"
                            self.context["service_tier"] = spd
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

        self.emit_update("prompt_accepted")

        threading.Thread(target=self._start_turn, args=(clean, client_msg_id, generation), daemon=True).start()
        return {"accepted": True}

    def _reset_thread(self) -> None:
        try:
            res = self._call_rpc(
                "thread/start",
                {
                    "cwd": self.cwd,
                    "approvalPolicy": self._approval_policy_for_mode(),
                    "sandbox": self._sandbox_for_mode(),
                },
                timeout=20.0,
            )
            tid = str((res.get("thread") or {}).get("id") or "")
            if not tid:
                raise RuntimeError("Codex did not return a thread ID")
        except Exception as exc:
            with self.lock:
                self._resetting = False
                if self._closed or self.status == "exited":
                    return
                self.status_message = f"切换会话失败: {exc}"
            self.emit_update("session_reset_error")
            return
        with self.lock:
            self._resetting = False
            if self._closed or self.status == "exited":
                return
            self.native_session_id = tid
            self._turn_generation += 1
            self._active_turn_id = ""
            self._finished_turn_ids.clear()
            self._agent_item_ids.clear()
            self._turn_started_ms = None
            self.context["session_id"] = tid
            self.messages.clear()
            self.tool_positions.clear()
            self.status = "idle"
            self.status_message = "已开启新会话"
            self.context["context_tokens"] = 0
            self.context["context_percent"] = -1
            self.context["output_tokens"] = 0
            self.context["total_input_tokens"] = 0
            self.context["cache_read_tokens"] = 0
            self.context["turn_count"] = 0
        self.emit_update("session_reset")

    def _start_turn(self, text: str, client_msg_id: str, generation: int) -> None:
        try:
            with self.lock:
                if generation != self._turn_generation:
                    return
                params: Dict[str, Any] = {
                    "threadId": self.native_session_id,
                    "input": [{"type": "text", "text": text}],
                }
                if self._requested_model:
                    params["model"] = self._requested_model
                if self.context.get("reasoning_effort"):
                    params["effort"] = self.context["reasoning_effort"]
                if self._requested_service_tier is not None:
                    params["serviceTier"] = self._requested_service_tier
                if client_msg_id:
                    params["clientUserMessageId"] = client_msg_id
            res = self._call_rpc("turn/start", params, timeout=20.0)
            turn_id = str((res.get("turn") or {}).get("id") or "")
            with self.lock:
                # A notification can finish the turn before this request receives its response.
                if (
                    generation == self._turn_generation
                    and self._turn_started_ms is not None
                    and turn_id
                    and turn_id not in self._finished_turn_ids
                    and self._active_turn_id in ("", turn_id)
                ):
                    self._active_turn_id = turn_id
        except TimeoutError:
            with self.lock:
                if generation != self._turn_generation or self._turn_started_ms is None or self._active_turn_id:
                    return
                # The request may have reached Codex. Without its turn ID, accepting
                # another prompt could attribute a late notification to the wrong prompt.
                self.status_message = "Codex 启动结果未知，请勿重发；若一直无响应，请关闭后重新打开会话"
            self.emit_update("turn_start_uncertain")
        except Exception as exc:
            with self.lock:
                if generation != self._turn_generation or self._turn_started_ms is None or self._active_turn_id:
                    return
                self._turn_started_ms = None
                self.status = "idle"
                self.status_message = f"发送失败: {exc}"
            self.emit_update("turn_error")

    def cancel_turn(self) -> None:
        with self.lock:
            tid = self.native_session_id
            turn_id = self._active_turn_id
        if not tid or not turn_id:
            raise ValueError("当前没有可取消的任务")
        self._call_rpc("turn/interrupt", {"threadId": tid, "turnId": turn_id}, timeout=8.0)
        # The acknowledgement is not the outcome. Only turn/completed can finalize it.

    def resolve_permission(
        self, req_record: Dict[str, Any], decision: str, message: str = ""
    ) -> Dict[str, Any]:
        rpc_id = req_record["rpc_id"]
        if req_record.get("kind") == "codex_user_input":
            dec = decision
            q_dto = req_record.get("question") or {}
            if dec == "cancel":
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

        codex_dec = "accept" if decision == "allow" else "decline"
        self._send_response(rpc_id, {"decision": codex_dec})
        with self.lock:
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
            self._turn_generation += 1
            self._turn_started_ms = None
            self._active_turn_id = ""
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
                self._turn_generation += 1
                self._turn_started_ms = None
                self._active_turn_id = ""
                self.status = "exited"
                self.exit_code = rc
                self.status_message = f"进程已退出 ({rc})" if rc is not None else "进程已退出"
                self._active_approval = None
            self.daemon.remove_pending_for_target(self.target_id)
            self.emit_update("session_exited")

    def _handle_server_notification(self, method: str, params: Dict[str, Any]) -> None:
        if params.get("threadId") and self.native_session_id and params["threadId"] != self.native_session_id:
            return
        changed = False
        if method == "turn/started":
            turn = params.get("turn") or {}
            turn_id = str(turn.get("id") or "")
            with self.lock:
                if turn_id and (turn_id in self._finished_turn_ids or self._active_turn_id not in ("", turn_id)):
                    return
                self._active_turn_id = turn_id or self._active_turn_id
                self.status_message = "正在执行…"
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
            turn = params.get("turn") or {}
            turn_id = str(turn.get("id") or "")
            outcome = turn.get("status")
            with self.lock:
                if not turn_id or turn_id in self._finished_turn_ids or self._active_turn_id not in ("", turn_id):
                    return
                if outcome == "inProgress":
                    return
                self._finished_turn_ids.append(turn_id)
                self._turn_generation += 1
                generation = self._turn_generation
                self._active_turn_id = ""
                # Keep the launch gate closed until its pending requests are cleared.
                self._turn_started_ms = self._turn_started_ms or now_ms()
                if outcome == "completed":
                    self.status = "done" if self.messages else "idle"
                    self.status_message = ""
                elif outcome == "interrupted":
                    self.status = "idle"
                    self.status_message = "任务已中断"
                elif outcome == "failed":
                    self.status = "idle"
                    error = turn.get("error") or {}
                    detail = truncate_text(str(error.get("message") or ""), 500) if isinstance(error, dict) else ""
                    self.status_message = f"任务失败: {detail}" if detail else "任务失败"
                else:
                    self.status = "idle"
                    self.status_message = "任务已结束，结果未知"
            self.daemon.remove_pending_for_target(self.target_id)
            self._clear_active_question()
            with self.lock:
                if generation == self._turn_generation:
                    self._turn_started_ms = None
            changed = True
        elif method == "serverRequest/resolved":
            changed = self.daemon.resolve_native_request(self.target_id, params.get("requestId"))

        if changed:
            self.emit_update("session_update")

    def _handle_server_request(self, msg: Dict[str, Any]) -> None:
        method = str(msg.get("method") or "")
        rpc_id = msg["id"]
        params = msg.get("params") or {}
        if params.get("threadId") and self.native_session_id and params["threadId"] != self.native_session_id:
            self._write_json_line({"jsonrpc": "2.0", "id": rpc_id,
                                   "error": {"code": -32602, "message": "Unknown thread"}})
            return
        if method == "item/permissions/requestApproval":
            # Permission profiles cannot be represented by a binary command approval.
            self._send_response(rpc_id, {"permissions": {}, "scope": "turn"})
            return
        if method in (
            "item/commandExecution/requestApproval",
            "item/fileChange/requestApproval",
        ):
            is_cmd = "command" in method.lower() or "exec" in method.lower()
            tool_name = "Bash" if is_cmd else "Edit"
            cmd_str = str(params.get("command") or "")
            summary = summarize_args({"command": cmd_str}) or str(params.get("reason") or tool_name)
            detail = format_detail(
                {k: params[k] for k in ("command", "cwd", "reason", "grantRoot") if k in params and params[k]}
            )
            self.request_approval(
                "codex", tool_name, summary, detail, cwd=str(params.get("cwd") or self.cwd),
                rpc_id=rpc_id,
            )
            return

        if method == "item/tool/requestUserInput":
            req_id = f"codex:q:{self.target_id}:{uuid.uuid4().hex}"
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
