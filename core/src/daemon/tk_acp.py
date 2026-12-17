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
from tk_acp_protocol import config_by_category, config_choices, project_history, supports
from tk_acp_providers import is_provider, provider_argv, provider_env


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


def format_plan_entries(entries: Any) -> str:
    """Render an ACP ``plan`` update as a Markdown task list."""
    if not isinstance(entries, list):
        return ""
    lines: List[str] = []
    for entry in entries:
        if not isinstance(entry, dict):
            continue
        content = str(entry.get("content") or entry.get("title") or "").strip()
        if not content:
            continue
        status = str(entry.get("status") or "pending").strip().lower().replace("-", "_")
        if status in ("completed", "complete", "done"):
            lines.append(f"- [x] {content}")
        elif status in ("in_progress", "inprogress", "running"):
            lines.append(f"- [ ] **{content}**")
        else:
            lines.append(f"- [ ] {content}")
    return "\n".join(lines)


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
        self._registered = is_provider(harness)
        self._loading_id = ""
        self._cancelling = False
        self._submission = threading.Lock()
        self._permission_gate = threading.Lock()
        self._readers = []
        self._requested_model = model
        self._agent_caps: Dict[str, Any] = {}
        self._available_modes: List[Dict[str, Any]] = []
        self._config_options: List[Dict[str, Any]] = []
        self._prompt_in_flight = False
        self._pending_ask_tool_id = ""
        self._tool_inputs: Dict[str, Any] = {}
        self._turn_saw_usage_update = False
        self._turn_tool_calls = 0
        self._card_kind = ""
        self._plan_msg_index: Optional[int] = None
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

    def _rpc_error(self, error: Any) -> RuntimeError:
        if not self._registered:
            return super()._rpc_error(error)
        # Agent errors may include private argv, credentials or OAuth URLs.
        code = error.get("code") if isinstance(error, dict) else None
        if code == -32000:
            return RuntimeError("ACP 需要认证，请先在远端终端登录此客户端")
        return RuntimeError(f"ACP 请求失败 ({code})" if type(code) is int else "ACP 请求失败")

    def _spawn_cmd(self) -> List[str]:
        if self._registered:
            return provider_argv(self.harness)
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

    def _initialize(self, eff_cwd: str, timeout: float = 20.0) -> None:
        cmd = self._spawn_cmd()
        self.cwd = eff_cwd
        self.context["cwd"] = eff_cwd

        self.proc = subprocess.Popen(
            cmd,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            cwd=eff_cwd,
            env=provider_env(self.harness),
            bufsize=0,
        )
        self.pid = self.proc.pid
        for reader in (self._read_stdout_loop, self._drain_stderr_loop):
            thread = threading.Thread(target=reader, daemon=True)
            self._readers.append(thread)
            thread.start()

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
            timeout=timeout,
        )
        if (not isinstance(init_res, dict) or type(init_res.get("protocolVersion")) is not int
                or init_res["protocolVersion"] != 1):
            raise ValueError("此客户端不支持 ACP v1")
        caps = init_res.get("agentCapabilities", {})
        if not isinstance(caps, dict):
            raise ValueError("ACP 能力声明无效")
        self._agent_caps = caps

    def start(self, resume_session_id: str = "", continue_last: bool = False) -> None:
        eff_cwd = project_dir(self.cwd)
        self._initialize(eff_cwd, timeout=11.0 if self._registered else 20.0)
        chosen_resume = resume_session_id.strip()
        if not chosen_resume and continue_last:
            chosen_resume = self._find_latest_session_for_cwd(eff_cwd)

            if not chosen_resume:
                raise ValueError("当前项目没有可继续的会话")
        if chosen_resume:
            resume = supports(self._agent_caps, "resume")
            if self._agent_caps.get("loadSession") is True and (self._registered or not resume):
                method = "session/load"  # Prefer replay on newly registered providers.
            elif resume:
                method = "session/resume"
            else:
                raise ValueError("此工具不支持恢复会话")
            if not continue_last and self._registered:
                if not any(s["id"] == chosen_resume for s in self.list_history()):
                    raise ValueError("无法确认此会话属于当前项目")
            self._loading_id = chosen_resume
            try:
                session_res = self._call_rpc(method, {
                    "sessionId": chosen_resume, "cwd": eff_cwd, "mcpServers": [],
                }, timeout=12.0 if self._registered else 20.0)
            finally:
                self._loading_id = ""
        else:
            session_res = self._call_rpc(
                "session/new", {"cwd": eff_cwd, "mcpServers": []}, timeout=17.0 if self._registered else 25.0,
            )

        self._apply_session_metadata(session_res, fallback_sid=chosen_resume)
        self._apply_initial_settings()
        self.emit_update("session_ready")

    def _find_latest_session_for_cwd(self, eff_cwd: str) -> str:
        return next((s["id"] for s in self.list_history()
                     if s["cwd"] == eff_cwd and s["id"]), "")

    def _apply_session_metadata(self, res: Dict[str, Any], fallback_sid: str = "") -> None:
        sid = res.get("sessionId", fallback_sid) if isinstance(res, dict) else None
        if not isinstance(sid, str) or not sid.strip() or (fallback_sid and sid != fallback_sid):
            raise ValueError("ACP 返回的会话标识无效")
        with self.lock:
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
            if isinstance(cfg, list) or self._registered:
                self._config_options = cfg if isinstance(cfg, list) else []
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
            if not oid:
                continue
            choices = config_choices(opt)
            if opt is config_by_category(self._config_options, "model"):
                if choices:
                    self.context["available_models"] = [c["value"] for c in choices]
                    self.context["model_choices"] = [{"id": c["value"], "label": c["name"]} for c in choices]
                continue
            if self._registered and not choices:
                continue
            options.append({
                "id": oid,
                "name": str(opt.get("name") or oid).strip() or oid,
                "category": str(opt.get("category") or "").strip(),
                "current_value": "" if opt.get("currentValue") is None else str(opt.get("currentValue")),
                "choices": choices,
            })
        if self._registered and not config_by_category(self._config_options, "mode"):
            # Legacy mode selectors still use session/set_mode, not config options.
            choices = [{"value": m["id"], "name": str(m.get("name") or m["id"])}
                       for m in self._available_modes if isinstance(m, dict) and isinstance(m.get("id"), str)]
            if choices:
                options.append({"id": "mode", "name": "Mode", "category": "mode",
                                "current_value": self.context["permission_mode"], "choices": choices})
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
            if not self._try_set_model(self._requested_model) and self._registered:
                raise ValueError("ACP 客户端未确认所选模型")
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
        if self._registered:
            with self.lock:
                opt = next((o for o in self._config_options if isinstance(o, dict) and o.get("id") == config_id), None)
                if not opt or value not in [c["value"] for c in config_choices(opt)]:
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
        if self._registered:
            options = res.get("configOptions") if isinstance(res, dict) else None
            return isinstance(options, list) and any(
                isinstance(o, dict) and o.get("id") == config_id and o.get("currentValue") == value
                for o in options
            )
        return True

    def _try_set_model(self, model_id: str) -> bool:
        if not self.native_session_id:
            return False
        with self.lock:
            model_opt = config_by_category(self._config_options, "model")
            if self._registered and model_id not in self.context["available_models"]:
                return False
        if model_opt:
            if not self._try_set_config_value(str(model_opt.get("id") or ""), model_id):
                return False
            if self._registered:
                return True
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
        cand = intent.strip() if self._registered else intent.strip().lower().replace("_", "-")
        if self._registered:
            with self.lock:
                opt = config_by_category(self._config_options, "mode")
                modes = [m.get("id") for m in self._available_modes if isinstance(m, dict)]
            if opt:
                return self._try_set_config_value(str(opt.get("id") or ""), cand)
            if cand not in modes:
                return False
        if self.harness == "cursor":
            cand = cursor_mode_id(cand)
        for method, params in (
            ("session/set_mode", {"sessionId": self.native_session_id, "modeId": cand}),
            ("session/set_config_option", {"sessionId": self.native_session_id, "configId": "mode", "value": cand}),
        ):
            if self._registered and method != "session/set_mode":
                continue
            try:
                res = self._call_rpc(method, params, timeout=12.0)
            except Exception:
                continue
            if method == "session/set_config_option":
                self._apply_config_result(res)
            with self.lock:
                if not (self._yolo_process and self.context.get("permission_mode") == "yolo"):
                    self.context["permission_mode"] = cand
                    if self._registered:
                        self._publish_session_options_locked()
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
        if self._registered and (not isinstance(res, dict) or not isinstance(res.get("sessionId"), str)
                                 or not res["sessionId"].strip()):
            raise ValueError("ACP 返回的会话标识无效")
        self._clear_active_question()
        with self.lock:
            if self._registered:
                self._available_modes = []
                self._config_options = []
                self.context.update(model="", model_label="", available_models=[], model_choices=[],
                                    session_options=[], permission_mode="default", reasoning_effort=None,
                                    context_window=0, fast_mode=False)
            self.messages.clear()
            self.tool_positions.clear()
            self._tool_inputs.clear()
            self._turn_saw_usage_update = False
            self._turn_tool_calls = 0
            self._card_kind = ""
            self._plan_msg_index = None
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
        # Do not queue a second RPC behind a reset: its session identity may change.
        if not self._registered:
            return self._submit(text, client_msg_id)
        if not self._submission.acquire(blocking=False):
            return self._control_rejected("请等待当前操作结束")
        try:
            if not self.native_session_id or self._closed:
                return self._control_rejected("ACP 会话尚未就绪")
            return self._submit(text, client_msg_id)
        finally:
            self._submission.release()

    def _submit(self, text: str, client_msg_id: str) -> Dict[str, Any]:
        clean = (text or "").strip()
        if not clean:
            return {"accepted": False, "reason": "empty"}

        with self.lock:
            if client_msg_id and client_msg_id in self.seen_client_msg_ids:
                return {"accepted": True, "deduplicated": True}
            if self._registered and self._prompt_in_flight:
                return self._control_rejected("请等待本轮结束")
            if client_msg_id:
                self.seen_client_msg_ids.append(client_msg_id)

        # Handle silent ACP control commands without writing fake user bubbles
        parts = clean.split(None, 1)
        cmd = parts[0].lower()
        arg = parts[1].strip() if len(parts) > 1 else ""
        if cmd in ("/new", "/clear", "/reset"):
            if self._registered:
                self._reset_conversation()
            else:
                threading.Thread(target=self._reset_conversation, daemon=True).start()
            return {"accepted": True, "control": "reset"}
        if cmd == "/model" and arg:
            if self._try_set_model(arg):
                return {"accepted": True, "control": "set_model"}
            return self._control_rejected("模型没有切换，请从列表里重选")
        if cmd == "/effort" and arg:
            if self._try_set_effort(arg if self._registered else arg.lower()):
                return {"accepted": True, "control": "set_effort"}
            return self._control_rejected("推理强度没有切换")
        if cmd == "/mode" and arg:
            if self._try_set_mode_by_intent(arg):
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
            self._cancelling = False
            self._turn_saw_usage_update = False
            self._turn_tool_calls = 0
            self._card_kind = ""
            self._plan_msg_index = None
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
        with self._permission_gate:
            self._cancel_turn()

    def _cancel_turn(self) -> None:
        if not self.native_session_id:
            raise ValueError("当前没有可取消的会话")
        with self.lock:
            self._cancelling = True
        pending = self.daemon.remove_pending_for_target(self.target_id)
        self._send_notification("session/cancel", {"sessionId": self.native_session_id})
        for record in pending:
            if "rpc_id" in record:
                self._send_response(record["rpc_id"], {"outcome": {"outcome": "cancelled"}})
        self._clear_active_question()
        with self.lock:
            if not self._registered:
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
        if not supports(self._agent_caps, "list"):
            return []
        try:
            return project_history(self._call_rpc, self.cwd, strict=self._registered)
        except (RuntimeError, OSError, ValueError):
            return []

    def close(self) -> None:
        self._closed = True
        if self.native_session_id and self.proc and self.proc.poll() is None and supports(self._agent_caps, "close"):
            try:
                self._call_rpc("session/close", {"sessionId": self.native_session_id}, timeout=3.0)
            except Exception:
                pass
        self._fail_all_pending_calls("session closed")
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=1)
            except subprocess.TimeoutExpired:
                self.proc.kill()
                self.proc.wait(timeout=1.0)
        for reader in self._readers:
            reader.join(timeout=0.25)
        if self.proc:
            for pipe in (self.proc.stdin, self.proc.stdout, self.proc.stderr):
                if pipe:
                    pipe.close()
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

    def _blank_assistant(self) -> Dict[str, Any]:
        return {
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

    def _continue_card(self, kind: str) -> None:
        """Keep contiguous prose on one card. Each new tool call opens its own card."""
        with self.lock:
            last = self.messages[-1] if self.messages else None
            same = (
                isinstance(last, dict)
                and last.get("role") == "assistant"
                and self._card_kind == kind
                and not (kind == "tool" and last.get("tools"))
                and not (kind == "prose" and last.get("tools"))
            )
            if same:
                return
            if (
                isinstance(last, dict)
                and last.get("role") == "assistant"
                and not last.get("text")
                and not last.get("thinking")
                and not last.get("tools")
            ):
                self._card_kind = kind
                return
            self.messages.append(self._blank_assistant())
            self._card_kind = kind

    def _upsert_plan_card(self, text: str) -> None:
        with self.lock:
            idx = self._plan_msg_index
            if (
                isinstance(idx, int)
                and 0 <= idx < len(self.messages)
                and self.messages[idx].get("role") == "assistant"
                and not self.messages[idx].get("tools")
            ):
                self.messages[idx]["text"] = text
                if idx == len(self.messages) - 1:
                    self._card_kind = "plan"
                return
            self.messages.append(self._blank_assistant())
            self.messages[-1]["text"] = text
            self._plan_msg_index = len(self.messages) - 1
            self._card_kind = "plan"

    def _handle_session_update(self, params: Dict[str, Any]) -> None:
        expected = self.native_session_id or self._loading_id
        if not isinstance(params, dict) or not expected or params.get("sessionId") != expected:
            return
        upd = params.get("update")
        if not isinstance(upd, dict):
            return
        kind = str(upd.get("sessionUpdate") or "")
        changed = False
        if kind == "user_message_chunk" and self._loading_id:
            content = upd.get("content")
            if isinstance(content, dict) and content.get("type") == "text":
                text = str(content.get("text") or "")
                if text.strip():
                    with self.lock:
                        self._card_kind = ""
                        self._plan_msg_index = None
                        self.append_user_message(text)
                    changed = True
        elif kind == "agent_message_chunk":
            content = upd.get("content") or {}
            if isinstance(content, dict) and content.get("type") == "text":
                text = str(content.get("text") or "")
                if text:
                    self._continue_card("prose")
                    self.append_assistant_text(text)
                    changed = True
        elif kind == "agent_thought_chunk":
            content = upd.get("content") or {}
            if isinstance(content, dict) and content.get("type") == "text":
                text = str(content.get("text") or "")
                if text:
                    self._continue_card("prose")
                    self.append_assistant_thinking(text)
                    changed = True
        elif kind == "plan":
            plan_text = format_plan_entries(upd.get("entries"))
            if plan_text:
                self._upsert_plan_card(plan_text)
                changed = True
        elif kind in ("tool_call", "tool_call_update"):
            if kind == "tool_call":
                self._continue_card("tool")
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

            if not self._registered and not self._loading_id and name.strip().lower() in ("ask_question", "askuserquestion", "ask_user_question"):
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
                    if self._registered:
                        self._publish_session_options_locked()
                changed = True
        elif kind == "config_option_update":
            opts = upd.get("configOptions")
            if isinstance(opts, list):
                with self.lock:
                    self._config_options = opts
                    self._publish_session_options_locked()
                    self._sync_config_options_into_context()
                changed = True

        if changed and not self._loading_id:
            self.emit_update("session_update")

    def _handle_agent_request(self, msg: Dict[str, Any]) -> None:
        with self._permission_gate:
            self._handle_agent_request_locked(msg)

    def _handle_agent_request_locked(self, msg: Dict[str, Any]) -> None:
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
        if (not isinstance(params, dict)
                or (self.native_session_id and params.get("sessionId") != self.native_session_id)
                or (self._registered and (not self.native_session_id or not self._prompt_in_flight))
                or self._cancelling or self._loading_id):
            self._send_response(rpc_id, {"outcome": {"outcome": "cancelled"}})
            return
        tc = params.get("toolCall") or {}
        if not isinstance(tc, dict) or not isinstance(params.get("options"), list):
            self._send_response(rpc_id, {"outcome": {"outcome": "cancelled"}})
            return
        tool_name = str(tc.get("name") or tc.get("kind") or "Tool")
        raw_in = tc.get("rawInput") or tc.get("args")
        summary = str(tc.get("title") or "") or summarize_args(raw_in) or tool_name
        input_detail = format_detail(raw_in)
        self.request_approval(
            "acp", tool_name, summary, input_detail,
            rpc_id=rpc_id, options=params.get("options") or [],
        )
