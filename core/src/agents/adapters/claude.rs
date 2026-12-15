use super::*;
pub(in crate::agents) fn parse(raw: &str) -> ParsedTranscript {
    let mut r = Reducer::new("c");
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for val in records(raw) {
        if let Some(sid) = val.get("sessionId").and_then(Value::as_str) {
            if !sid.is_empty() {
                ctx.session_id = sid.to_owned();
            }
        }
        if let Some(cwd) = val.get("cwd").and_then(Value::as_str) {
            if !cwd.is_empty() {
                ctx.cwd = cwd.to_owned();
            }
        }

        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        if rec_type != "user" && rec_type != "assistant" {
            continue;
        }
        if val.get("isMeta").and_then(Value::as_bool) == Some(true) {
            continue;
        }
        let Some(msg_obj) = val.get("message") else {
            continue;
        };

        if let Some(model) = msg_obj.get("model").and_then(Value::as_str) {
            if !model.is_empty() {
                ctx.model = model.to_owned();
                push_unique(&mut ctx.available_models, model);
            }
        }
        if let Some(usage) = msg_obj.get("usage").and_then(Value::as_object) {
            let inp = usage
                .get("input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let cache_r = usage
                .get("cache_read_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let cache_w = usage
                .get("cache_creation_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let out_tok = usage
                .get("output_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let total_in = inp.saturating_add(cache_r).saturating_add(cache_w);
            if total_in > 0 {
                ctx.context_tokens = total_in;
            }
            ctx.output_tokens = ctx.output_tokens.saturating_add(out_tok);
        }

        let role = msg_obj
            .get("role")
            .and_then(Value::as_str)
            .unwrap_or(rec_type);
        let Some(content) = msg_obj.get("content") else {
            continue;
        };

        let mut text_parts = Vec::new();
        let mut thinking_parts = Vec::new();
        let mut tools: Vec<(Option<String>, ChatToolCall)> = Vec::new();

        match content {
            Value::String(s) => {
                let cleaned = clean_user_wrapper(s);
                if !cleaned.is_empty() {
                    text_parts.push(cleaned);
                }
            }
            Value::Array(arr) => {
                for block in arr {
                    let btype = block
                        .get("type")
                        .and_then(Value::as_str)
                        .unwrap_or_default();
                    match btype {
                        "text" => {
                            if let Some(t) = block.get("text").and_then(Value::as_str) {
                                let cleaned = clean_user_wrapper(t);
                                if !cleaned.is_empty() {
                                    text_parts.push(cleaned);
                                }
                            }
                        }
                        "thinking" => {
                            if let Some(t) = block.get("thinking").and_then(Value::as_str) {
                                if !t.trim().is_empty() {
                                    thinking_parts.push(t.trim().to_owned());
                                }
                            }
                        }
                        "tool_use" => {
                            let id = block.get("id").and_then(Value::as_str).map(str::to_owned);
                            let name = block
                                .get("name")
                                .and_then(Value::as_str)
                                .unwrap_or("Tool")
                                .to_owned();
                            let input = block.get("input");
                            let summary = summarize_tool_input(input);
                            let input_detail = format_tool_input_detail(input);
                            let ts = val
                                .get("timestamp")
                                .and_then(Value::as_str)
                                .map(compact_timestamp)
                                .unwrap_or_default();
                            let lower_name = name.to_ascii_lowercase();
                            if lower_name == "agent" || lower_name == "task" {
                                let title = input
                                    .and_then(|v| {
                                        v.get("description").or_else(|| v.get("subagent_type"))
                                    })
                                    .and_then(Value::as_str)
                                    .map(|s| truncate_chars(s, 72))
                                    .unwrap_or_else(|| summary.clone());
                                let sub_type = input
                                    .and_then(|v| v.get("subagent_type"))
                                    .and_then(Value::as_str)
                                    .unwrap_or("subagent");
                                let model = input
                                    .and_then(|v| v.get("model"))
                                    .and_then(Value::as_str)
                                    .unwrap_or_default();
                                let subtitle = if model.is_empty() {
                                    sub_type.to_owned()
                                } else {
                                    format!("{sub_type} · {model}")
                                };
                                r.activities.upsert(BackgroundActivity {
                                    id: id.clone().unwrap_or_default(),
                                    kind: "subagent".to_owned(),
                                    title: if title.is_empty() {
                                        "Subagent".to_owned()
                                    } else {
                                        title
                                    },
                                    status: "running".to_owned(),
                                    subtitle,
                                    log_path: String::new(),
                                    output_preview: input
                                        .and_then(|v| v.get("prompt"))
                                        .and_then(Value::as_str)
                                        .map(|s| truncate_chars(s, 180))
                                        .unwrap_or_default(),
                                    updated_at: ts,
                                });
                            } else if lower_name == "bash"
                                && input
                                    .and_then(|v| v.get("run_in_background"))
                                    .and_then(Value::as_bool)
                                    == Some(true)
                            {
                                let title = input
                                    .and_then(|v| v.get("description").or_else(|| v.get("command")))
                                    .and_then(Value::as_str)
                                    .map(|s| truncate_chars(s, 72))
                                    .unwrap_or_else(|| summary.clone());
                                r.activities.upsert(BackgroundActivity {
                                    id: id.clone().unwrap_or_default(),
                                    kind: "task".to_owned(),
                                    title: if title.is_empty() {
                                        "后台命令".to_owned()
                                    } else {
                                        title
                                    },
                                    status: "running".to_owned(),
                                    subtitle: "Bash 后台任务".to_owned(),
                                    log_path: String::new(),
                                    output_preview: String::new(),
                                    updated_at: ts,
                                });
                            } else if lower_name == "taskstop" {
                                if let Some(tid) = input
                                    .and_then(|v| v.get("task_id").or_else(|| v.get("shell_id")))
                                    .and_then(Value::as_str)
                                {
                                    r.activities.update_status(tid, "killed", None, &ts);
                                }
                            }
                            tools.push((
                                id,
                                ChatToolCall {
                                    name,
                                    summary,
                                    input_detail,
                                    output_detail: String::new(),
                                    status: String::new(),
                                },
                            ));
                        }
                        "tool_result" => {
                            if let Some(tid) = block.get("tool_use_id").and_then(Value::as_str) {
                                let is_err =
                                    block.get("is_error").and_then(Value::as_bool) == Some(true);
                                let out_text = extract_tool_result_text(block.get("content"));
                                let ts = val
                                    .get("timestamp")
                                    .and_then(Value::as_str)
                                    .map(compact_timestamp)
                                    .unwrap_or_default();
                                let still_bg = out_text
                                    .to_ascii_lowercase()
                                    .contains("running in background");

                                let status = if is_err {
                                    ToolStatus::Error
                                } else if still_bg {
                                    ToolStatus::Running
                                } else {
                                    ToolStatus::Done
                                };
                                r.activities.update_status(
                                    tid,
                                    status.label(),
                                    Some(truncate_detail(&out_text, 400)),
                                    &ts,
                                );
                                r.apply(AgentEvent::ToolResult {
                                    id: tid.into(),
                                    output: out_text,
                                    status,
                                });
                            }
                        }
                        _ => {}
                    }
                }
            }
            _ => {}
        }

        let text = text_parts.join("\n\n").trim().to_owned();
        let thinking = thinking_parts.join("\n").trim().to_owned();
        match role {
            "assistant" => r.assistant(text, thinking, tools),
            "user" => r.apply(AgentEvent::User(text)),
            _ => continue,
        }
    }

    if ctx.context_window == 0 && ctx.context_tokens > 0 {
        ctx.context_window = infer_context_window(&ctx.model, 200_000);
        ctx.context_percent =
            ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window).min(100) as i32;
    }

    r.finish(ctx, false, false)
}
