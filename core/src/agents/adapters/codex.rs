use super::super::codex_status;
use super::*;
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum CodexEventSource {
    EventMsg,
    ResponseItem,
}

// A Codex turn can be reported once per channel in either order. Pair only
// opposite channels with the same role and content, never repeated user input.
#[derive(Default)]
struct Mirrors(Option<(CodexEventSource, bool, String)>);
impl Mirrors {
    fn message(&mut self, r: &mut Reducer, source: CodexEventSource, user: bool, text: &str) {
        let text = text.trim();
        if text.is_empty() {
            return;
        }
        if matches!(&self.0, Some((prev, role, s)) if *prev != source && *role == user && s == text)
        {
            self.0 = None;
            return;
        }
        self.0 = Some((source, user, text.into()));
        if user {
            r.apply(AgentEvent::User(text.into()));
        } else {
            r.assistant(text.into(), String::new(), vec![]);
        }
    }
}

pub(in crate::agents) fn parse(raw: &str) -> ParsedTranscript {
    let mut mirrors = Mirrors::default();
    let mut r = Reducer::new("x");
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for val in records(raw) {
        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        let payload = val.get("payload").unwrap_or(&val);

        if rec_type == "session_meta" {
            if let Some(id) = payload.get("id").and_then(Value::as_str) {
                ctx.session_id = id.to_owned();
            }
            if let Some(cwd) = payload.get("cwd").and_then(Value::as_str) {
                ctx.cwd = cwd.to_owned();
            }
        } else if rec_type == "turn_context" {
            codex_status::read_turn(&mut ctx, payload);
            if let Some(pol) = payload.get("approval_policy").and_then(Value::as_str) {
                ctx.permission_mode = pol.to_owned();
            }
            if let Some(cwd) = payload.get("cwd").and_then(Value::as_str) {
                if !cwd.is_empty() {
                    ctx.cwd = cwd.to_owned();
                }
            }
        } else if rec_type == "event_msg" {
            let ev = payload
                .get("type")
                .and_then(Value::as_str)
                .unwrap_or_default();
            match ev {
                "token_count" => {
                    if let Some(info) = payload.get("info").and_then(Value::as_object) {
                        if let Some(win) = info.get("model_context_window").and_then(Value::as_u64)
                        {
                            if win > 0 {
                                ctx.context_window = win;
                            }
                        }
                        if let Some(last) = info.get("last_token_usage").and_then(Value::as_object)
                        {
                            let inp = last
                                .get("input_tokens")
                                .and_then(Value::as_u64)
                                .unwrap_or(0);
                            if inp > 0 {
                                ctx.context_tokens = inp;
                            }
                        }
                        if let Some(tot) = info.get("total_token_usage").and_then(Value::as_object)
                        {
                            if let Some(o) = tot.get("output_tokens").and_then(Value::as_u64) {
                                ctx.output_tokens = o;
                            }
                        }
                    }
                }

                "user_message" | "agent_message" => {
                    if let Some(msg) = payload.get("message").and_then(Value::as_str) {
                        mirrors.message(
                            &mut r,
                            CodexEventSource::EventMsg,
                            ev == "user_message",
                            msg,
                        );
                    }
                }
                "agent_reasoning" => {
                    if let Some(msg) = payload.get("text").and_then(Value::as_str) {
                        r.assistant(String::new(), msg.trim().into(), vec![]);
                    }
                }
                _ => {}
            }
        } else if rec_type == "response_item" {
            let ptype = payload
                .get("type")
                .and_then(Value::as_str)
                .unwrap_or_default();
            match ptype {
                "message" => {
                    let role = payload
                        .get("role")
                        .and_then(Value::as_str)
                        .unwrap_or_default();
                    let mut texts = Vec::new();
                    if let Some(arr) = payload.get("content").and_then(Value::as_array) {
                        for part in arr {
                            if let Some(t) = part.get("text").and_then(Value::as_str) {
                                let c = t.trim();
                                if !c.is_empty() && !c.starts_with("<environment_context>") {
                                    texts.push(c.to_owned());
                                }
                            }
                        }
                    }
                    let joined = texts.join("\n\n");

                    if matches!(role, "user" | "assistant") {
                        mirrors.message(
                            &mut r,
                            CodexEventSource::ResponseItem,
                            role == "user",
                            &joined,
                        );
                    }
                }
                "function_call" | "custom_tool_call" => {
                    let call_id = payload
                        .get("call_id")
                        .or_else(|| payload.get("id"))
                        .and_then(Value::as_str)
                        .map(str::to_owned);
                    let name = payload
                        .get("name")
                        .and_then(Value::as_str)
                        .unwrap_or("Tool")
                        .to_owned();
                    let raw_arg_val = payload.get("arguments").or_else(|| payload.get("input"));
                    let parsed_arg = raw_arg_val
                        .and_then(Value::as_str)
                        .and_then(|s| serde_json::from_str::<Value>(s).ok());
                    let summary = if let Some(ref v) = parsed_arg {
                        summarize_tool_input(Some(v))
                    } else {
                        raw_arg_val
                            .and_then(Value::as_str)
                            .map(|s| truncate_chars(s, 80))
                            .unwrap_or_else(|| summarize_tool_input(raw_arg_val))
                    };
                    let input_detail = if let Some(ref v) = parsed_arg {
                        format_tool_input_detail(Some(v))
                    } else if let Some(s) = raw_arg_val.and_then(Value::as_str) {
                        truncate_detail(s, 6000)
                    } else {
                        format_tool_input_detail(raw_arg_val)
                    };
                    let lower_name = name.to_ascii_lowercase();
                    let ts = val
                        .get("timestamp")
                        .and_then(Value::as_str)
                        .map(compact_timestamp)
                        .unwrap_or_default();
                    if lower_name == "spawn_agent" {
                        let role = parsed_arg
                            .as_ref()
                            .and_then(|v| v.get("agent_type").or_else(|| v.get("role")))
                            .and_then(Value::as_str)
                            .unwrap_or("Subagent");
                        r.activities.upsert(BackgroundActivity {
                            id: call_id.clone().unwrap_or_default(),
                            kind: "subagent".to_owned(),
                            title: truncate_chars(role, 72),
                            status: "running".to_owned(),
                            subtitle: "Codex Subagent".to_owned(),
                            log_path: String::new(),
                            output_preview: summary.clone(),
                            updated_at: ts,
                        });
                    } else if lower_name == "close_agent" {
                        if let Some(aid) = parsed_arg
                            .as_ref()
                            .and_then(|v| v.get("id").or_else(|| v.get("agent_id")))
                            .and_then(Value::as_str)
                        {
                            r.activities.update_status(aid, "killed", None, &ts);
                        }
                    }

                    r.assistant(
                        String::new(),
                        String::new(),
                        vec![(
                            call_id,
                            ChatToolCall {
                                name,
                                summary,
                                input_detail,
                                ..Default::default()
                            },
                        )],
                    );
                }
                "function_call_output" | "custom_tool_call_output" => {
                    if let Some(cid) = payload.get("call_id").and_then(Value::as_str) {
                        let out_text = extract_tool_result_text(payload.get("output"));
                        let ts = val
                            .get("timestamp")
                            .and_then(Value::as_str)
                            .map(compact_timestamp)
                            .unwrap_or_default();

                        let failed = payload["is_error"].as_bool() == Some(true)
                            || matches!(payload["status"].as_str(), Some("error" | "failed"));
                        let code = ToolStatus::exit_code(payload);
                        let status = match ToolStatus::command(&out_text, code, failed) {
                            ToolStatus::Unknown => match payload["status"].as_str() {
                                Some("completed" | "done" | "success") => ToolStatus::Done,
                                Some("running" | "in_progress") => ToolStatus::Running,
                                _ => ToolStatus::Unknown,
                            },
                            known => known,
                        };
                        let running = out_text
                            .lines()
                            .take(6)
                            .take_while(|s| s.trim() != "Output:")
                            .find_map(|s| {
                                s.trim().strip_prefix("Process running with session ID ")
                            });
                        let status = if let (ToolStatus::Unknown, Some(session)) = (status, running)
                        {
                            let sid = session.split_whitespace().next().unwrap_or(cid);
                            r.activities.upsert(BackgroundActivity {
                                id: sid.to_owned(),
                                kind: "task".to_owned(),
                                title: format!("后台会话 #{sid}"),
                                status: "running".to_owned(),
                                subtitle: "Codex 后台进程".to_owned(),
                                log_path: String::new(),
                                output_preview: truncate_detail(&out_text, 400),
                                updated_at: ts.clone(),
                            });

                            ToolStatus::Running
                        } else {
                            r.activities.update_status(
                                cid,
                                status.label(),
                                Some(truncate_detail(&out_text, 400)),
                                &ts,
                            );
                            status
                        };
                        r.apply(AgentEvent::ToolResult {
                            id: cid.into(),
                            output: out_text,
                            status,
                        });
                    }
                }
                _ => {}
            }
        }
    }

    if ctx.context_tokens > 0 {
        if ctx.context_window == 0 {
            ctx.context_window = infer_context_window(&ctx.model, 272_000);
        }
        ctx.context_percent =
            ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window).min(100) as i32;
    }

    r.finish(ctx, false, false)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn result_formats_and_incomplete_records() {
        for (output, code, expected) in [
            ("Process exited with code 1", Value::Null, "error"),
            ("exit status 1", Value::Null, "error"),
            ("Process exited with code 0", json!("-9"), "error"),
            (
                "Output:\nProcess exited with code 0",
                Value::Null,
                "unknown",
            ),
            ("Output", json!(0), "done"),
        ] {
            let call = json!({"type":"response_item","payload":{"type":"function_call","name":"exec_command","call_id":"a","arguments":"{}"}});
            let result = json!({"type":"response_item","payload":{"type":"function_call_output","call_id":"a","output":output,"exit_code":code}});
            let raw = format!("noise\n{call}\n{{bad}}\n{result}\n{{\"type\":");
            assert_eq!(parse(&raw).messages[0].tools[0].status, expected);
        }
    }
}
