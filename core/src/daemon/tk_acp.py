from __future__ import annotations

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
    format_answers_for_prompt,
    format_detail,
    infer_context_window,
    parse_context_token_size,
    normalize_pending_question,
    now_ms,
    parse_question_answers,
    summarize_args,
)
from tk_session import JsonRpcStdioMixin, ManagedSession


def cursor_mode_id(intent: str) -> str:
    """Map a TermKite permission intent onto cursor-agent ACP mode ids.

    The 2026.12 ACP server accepts only ``agent``, ``plan`` and ``ask``.
    """
    cand = (intent or "").strip().lower().replace("_", "-")
    return {
        "default": "agent",
        "code": "agent",
        "agent": "agent",
        "plan": "plan",
        "architect": "plan",
        "ask": "ask",
        "chat": "ask",
        "search": "ask",
    }.get(cand, cand)


def cursor_acp_argv(exe: str, permission_mode: str, model: str = "") -> List[str]:
    """Launch argv for `cursor-agent acp`.

    cursor-agent 2026.12's ACP server only honors the parent ``--force`` flag
    (Run Everything). ``--yolo`` is a separate option and still asks for every
    tool, including reads. Parent flags must come before the ``acp`` subcommand.
    In-session modes are ``agent`` / ``plan`` / ``ask``; ``--auto-review`` is
    accepted by the CLI but this ACP build does not read it.
    """
    cmd = [exe]
    mode = (permission_mode or "default").strip().lower().replace("_", "-")
    if mode == "yolo":
        cmd.append("--force")
    elif mode == "auto":
        cmd.append("--auto-review")
    elif mode == "plan":
        cmd.append("--plan")
    elif mode == "ask":
        cmd.extend(["--mode", "ask"])
    chosen = (model or "").strip()
    if chosen:
        cmd.extend(["--model", chosen])
    cmd.append("acp")
    return cmd


class AcpHarnessAdapter(ManagedSession, JsonRpcStdioMixin):
    """Standard ACP stdio adapter (agy acp, cursor-agent acp, and compatible CLIs)."""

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
        super().__init__(daemon, target_id, harness, cwd, title, permission_mode, model)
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
        self._context_size_from_usage = False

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
            return cursor_acp_argv(exe, self.permission_mode, self._requested_model)
        raise ValueError(f"Unknown ACP harness: {self.harness}")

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

        client_caps: Dict[str, Any] = {}
        if self.harness == "cursor":
            # Ask for base models plus Effort / Context / Fast, not one row per variant.
            client_caps = {"_meta": {"parameterizedModelPicker": True}}
        init_res = self._call_rpc(
            "initialize",
            {
                "protocolVersion": 1,
                "clientCapabilities": client_caps,
                "clientInfo": {"name": "termkite-daemon", "version": str(DAEMON_VERSION)},
            },
            timeout=20.0,
        )
        self._agent_caps = init_res.get("agentCapabilities") or {}

        chosen_resume = resume_session_id.strip()
        if not chosen_resume and continue_last:
            chosen_resume = self._find_latest_session_for_cwd(eff_cwd)

            if not chosen_resume:
                raise ValueError("当前项目没有可继续的会话")
        if chosen_resume:
            caps = self._agent_caps.get("sessionCapabilities") or {}
            if "resume" in caps:
                method = "session/resume"
            elif self._agent_caps.get("loadSession"):
                method = "session/load"
            else:
                raise ValueError("此工具不支持恢复会话")
            session_res = self._call_rpc(method, {
                "sessionId": chosen_resume, "cwd": eff_cwd, "mcpServers": [],
            }, timeout=20.0)
        else:
            session_res = self._call_rpc(
                "session/new", {"cwd": eff_cwd, "mcpServers": []}, timeout=25.0,
            )

        self._apply_session_metadata(session_res, fallback_sid=chosen_resume)
        self._apply_initial_settings()
        self.emit_update("session_ready")

    def _find_latest_session_for_cwd(self, eff_cwd: str) -> str:
        return next((s["id"] for s in self.list_history()
                     if s["cwd"] == eff_cwd and s["id"]), "")

    def _apply_session_metadata(self, res: Dict[str, Any], fallback_sid: str = "") -> None:
        with self.lock:
            sid = str(res.get("sessionId") or fallback_sid or "")
            if sid:
                self.native_session_id = sid
                self.context["session_id"] = sid
            models = res.get("models") or {}
            if isinstance(models, dict):
                cur_m = str(models.get("currentModelId") or "")
                choices = []
                avail = []
                for m in models.get("availableModels") or []:
                    if isinstance(m, dict):
                        mid = str(m.get("modelId") or m.get("id") or "").strip()
                        label = str(m.get("name") or m.get("displayName") or mid).strip()
                    elif isinstance(m, str):
                        mid = label = m.strip()
                    else:
                        continue
                    if not mid:
                        continue
                    avail.append(mid)
                    choices.append({"id": mid, "label": label or mid})
                if cur_m:
                    self.context["model"] = cur_m
                    if not self._context_size_from_usage:
                        inferred = infer_context_window(cur_m)
                        if inferred > 0:
                            self.context["context_window"] = inferred
                if avail:
                    self.context["available_models"] = avail
                if choices:
                    self.context["model_choices"] = choices
                self._refresh_model_label_locked()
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
                self._publish_session_options_locked()
                self._sync_config_options_into_context()

    def _refresh_model_label_locked(self) -> None:
        current = str(self.context.get("model") or "")
        label = ""
        for choice in self.context.get("model_choices") or []:
            if not isinstance(choice, dict):
                continue
            if str(choice.get("id") or "").lower() == current.lower():
                label = str(choice.get("label") or "").strip()
                break
        self.context["model_label"] = label or current

    def _publish_session_options_locked(self) -> None:
        options: List[Dict[str, Any]] = []
        for opt in self._config_options:
            if not isinstance(opt, dict):
                continue
            oid = str(opt.get("id") or "").strip()
            if not oid or oid == "model":
                continue
            choices = []
            for item in opt.get("options") or []:
                if not isinstance(item, dict):
                    continue
                value = str(item.get("value") or "").strip()
                if not value:
                    continue
                name = str(item.get("name") or value).replace("\u200b", "").strip() or value
                choices.append({"value": value, "name": name})
            options.append({
                "id": oid,
                "name": str(opt.get("name") or oid).strip() or oid,
                "category": str(opt.get("category") or "").strip(),
                "current_value": "" if opt.get("currentValue") is None else str(opt.get("currentValue")),
                "choices": choices,
            })
        self.context["session_options"] = options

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
                self._refresh_model_label_locked()
                if not self._context_size_from_usage:
                    inferred = infer_context_window(str(val))
                    if inferred > 0:
                        self.context["context_window"] = inferred
            elif cat in ("thought_level", "reasoning_effort") or "effort" in oid:
                self.context["reasoning_effort"] = str(val)
            elif oid == "fast":
                self.context["fast_mode"] = str(val).strip().lower() in ("true", "on", "1", "fast")
            elif oid == "context" or (cat == "model_config" and "context" in oid):
                size = parse_context_token_size(str(val))
                if size > 0 and not self._context_size_from_usage:
                    self.context["context_window"] = size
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
            if not self._try_set_mode_by_intent(self.permission_mode):
                raise ValueError("当前工具未确认所选权限模式")

    def _has_config(self, config_id: str) -> bool:
        with self.lock:
            return any(
                isinstance(opt, dict) and str(opt.get("id") or "") == config_id
                for opt in self._config_options
            )

    def _apply_config_result(self, res: Any) -> None:
        if not isinstance(res, dict) or not isinstance(res.get("configOptions"), list):
            return
        with self.lock:
            self._config_options = res["configOptions"]
            self._publish_session_options_locked()
            self._sync_config_options_into_context()

    def _try_set_config_value(self, config_id: str, value: str) -> bool:
        if not self.native_session_id or not config_id:
            return False
        try:
            res = self._call_rpc(
                "session/set_config_option",
                {"sessionId": self.native_session_id, "configId": config_id, "value": value},
                timeout=12.0,
            )
        except Exception:
            return False
        self._apply_config_result(res)
        self.emit_update()
        return True

    def _try_set_model(self, model_id: str) -> bool:
        if not self.native_session_id:
            return False
        if self._has_config("model") and self._try_set_config_value("model", model_id):
            with self.lock:
                self.context["model"] = model_id
                self._refresh_model_label_locked()
                self._infer_window_if_unset_locked(model_id)
            self.emit_update()
            return True
        try:
            self._call_rpc(
                "session/set_model",
                {"sessionId": self.native_session_id, "modelId": model_id},
                timeout=12.0,
            )
        except Exception:
            return False
        with self.lock:
            self.context["model"] = model_id
            self._refresh_model_label_locked()
            self._infer_window_if_unset_locked(model_id)
        self.emit_update()
        return True

    def _infer_window_if_unset_locked(self, model_id: str) -> None:
        if self._context_size_from_usage or int(self.context.get("context_window") or 0) > 0:
            return
        inferred = infer_context_window(model_id)
        if inferred > 0:
            self.context["context_window"] = inferred

    def _try_set_mode_by_intent(self, intent: str) -> bool:
        if not self.native_session_id:
            return False
        cand = intent.strip().lower().replace("_", "-")
        if self.harness == "cursor":
            cand = cursor_mode_id(cand)
        for method, params in (
            ("session/set_mode", {"sessionId": self.native_session_id, "modeId": cand}),
            ("session/set_config_option", {"sessionId": self.native_session_id, "configId": "mode", "value": cand}),
        ):
            try:
                res = self._call_rpc(method, params, timeout=12.0)
            except Exception:
                continue
            if method == "session/set_config_option":
                self._apply_config_result(res)
            with self.lock:
                if not (self._yolo_process and self.context.get("permission_mode") == "yolo"):
                    self.context["permission_mode"] = cand
            self.emit_update()
            return True
        return False

    def _try_set_effort(self, effort: str) -> bool:
        if not self.native_session_id:
            return False
        with self.lock:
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
                "",
            )
        if not effort_opt:
            return False
        if not self._try_set_config_value(str(effort_opt), effort):
            return False
        with self.lock:
            self.context["reasoning_effort"] = effort
        self.emit_update()
        return True

    def _control_rejected(self, message: str) -> Dict[str, Any]:
        return {"accepted": False, "message": message}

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
            self._context_size_from_usage = False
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
            if self._try_set_model(arg):
                return {"accepted": True, "control": "set_model"}
            return self._control_rejected("模型没有切换，请从列表里重选")
        if cmd == "/effort" and arg:
            if self._try_set_effort(arg.lower()):
                return {"accepted": True, "control": "set_effort"}
            return self._control_rejected("推理强度没有切换")
        if cmd == "/mode" and arg:
            if self._try_set_mode_by_intent(arg.lower()):
                return {"accepted": True, "control": "set_mode"}
            return self._control_rejected("当前会话不能切换到这个模式")
        if cmd == "/option":
            parts = arg.split(None, 1)
            if len(parts) == 2 and self._has_config(parts[0]) and self._try_set_config_value(parts[0], parts[1]):
                return {"accepted": True, "control": "set_option"}
            return self._control_rejected("这项设置没有生效")
        if cmd == "/fast" and self._has_config("fast"):
            enabled = arg.lower() not in ("off", "false", "0", "disable")
            if self._try_set_config_value("fast", "true" if enabled else "false"):
                return {"accepted": True, "control": "set_fast"}
            return self._control_rejected("Fast 模式没有切换")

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
            raise ValueError("当前没有可取消的会话")
        self._send_notification("session/cancel", {"sessionId": self.native_session_id})
        self.daemon.remove_pending_for_target(self.target_id)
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
            dec = decision
            if dec == "cancel":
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
        # Never infer approval from option order or promote a single grant to a permanent one.
        kind = {"allow": "allow_once", "deny": "reject_once"}.get(decision)
        ids = [o.get("optionId") for o in options if isinstance(o, dict)]
        matches = [o.get("optionId") for o in options if isinstance(o, dict) and o.get("kind") == kind]
        chosen_id = matches[0] if kind and len(matches) == 1 else None
        if not isinstance(chosen_id, str) or not chosen_id.strip() or ids.count(chosen_id) != 1:
            chosen_id = None

        if chosen_id is None:
            result_payload: Dict[str, Any] = {"outcome": {"outcome": "cancelled"}}
        else:
            result_payload = {"outcome": {"outcome": "selected", "optionId": chosen_id}}

        self._send_response(rpc_id, result_payload)
        with self.lock:
            if self._prompt_in_flight:
                self.status = "working"
                self.status_message = "正在执行…"
        self.emit_update("permission_resolved")
        if chosen_id is None:
            return {"delivered": False, "status": "cancelled", "message": "没有匹配的单次选项，已取消请求"}
        return {
            "delivered": True,
            "status": "delivered",
            "message": "已提交审批决定",
        }

    def list_history(self) -> List[Dict[str, Any]]:
        try:
            res = self._call_rpc("session/list", {"cwd": self.cwd}, timeout=12.0)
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
        if self.native_session_id and params.get("sessionId") != self.native_session_id:
            return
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
                    req_id = f"acp:q:{self.target_id}:{uuid.uuid4().hex}"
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
            window = int(size) if isinstance(size, (int, float)) and int(size) > 0 else None
            if window:
                self._context_size_from_usage = True
            self.update_usage(
                context_tokens=ctx_tok,
                context_window=window,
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
        if self.native_session_id and params.get("sessionId") != self.native_session_id:
            self._send_response(rpc_id, {"outcome": {"outcome": "cancelled"}})
            return
        tc = params.get("toolCall") or {}
        tool_name = str(tc.get("name") or tc.get("kind") or "Tool")
        raw_in = tc.get("rawInput") or tc.get("args")
        summary = str(tc.get("title") or "") or summarize_args(raw_in) or tool_name
        input_detail = format_detail(raw_in)
        self.request_approval(
            "acp", tool_name, summary, input_detail,
            rpc_id=rpc_id, options=params.get("options") or [],
        )
