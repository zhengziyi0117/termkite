use super::*;
fn strip_tag_block(input: &str, open_tag: &str, close_tag: &str) -> String {
    let mut current = input.to_owned();
    while let Some(start) = current.find(open_tag) {
        if let Some(end_rel) = current[start + open_tag.len()..].find(close_tag) {
            let end = start + open_tag.len() + end_rel + close_tag.len();
            current.replace_range(start..end, "\n");
        } else {
            break;
        }
    }
    current
}

fn clean_cursor_user_text(raw: &str) -> String {
    if let Some(start) = raw.find("<user_query>") {
        let rest = &raw[start + "<user_query>".len()..];
        if let Some(end) = rest.find("</user_query>") {
            return clean_user_wrapper(&rest[..end]);
        }
        return clean_user_wrapper(rest);
    }
    let without_ts = strip_tag_block(raw, "<timestamp>", "</timestamp>");
    let without_addr = strip_tag_block(&without_ts, "<message_address>", "</message_address>");
    clean_user_wrapper(&without_addr)
}

pub(in crate::agents) fn parse(raw: &str) -> ParsedTranscript {
    let mut r = Reducer::new("cur");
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
        let Some(msg_obj) = val.get("message") else {
            continue;
        };
        let role = val
            .get("role")
            .and_then(Value::as_str)
            .or_else(|| msg_obj.get("role").and_then(Value::as_str))
            .unwrap_or_default();
        if role != "user" && role != "assistant" {
            continue;
        }
        if let Some(model) = msg_obj.get("model").and_then(Value::as_str) {
            if !model.is_empty() {
                ctx.model = model.to_owned();
                push_unique(&mut ctx.available_models, model);
            }
        }
        let mut turn_usage = (0u64, 0u64, 0u64);
        if let Some(usage) = msg_obj.get("usage").and_then(Value::as_object) {
            let inp = usage
                .get("input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let cache_r = usage
                .get("cache_read_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let out_tok = usage
                .get("output_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            if inp.saturating_add(cache_r) > 0 {
                ctx.context_tokens = inp.saturating_add(cache_r);
            }
            if role == "assistant" {
                ctx.total_input_tokens = ctx.total_input_tokens.saturating_add(inp);
                ctx.cache_read_tokens = ctx.cache_read_tokens.saturating_add(cache_r);
                turn_usage = (inp, cache_r, out_tok);
            }
            ctx.output_tokens = ctx.output_tokens.saturating_add(out_tok);
        }

        let Some(content) = msg_obj.get("content") else {
            continue;
        };
        let mut text_parts = Vec::new();
        let mut thinking_parts = Vec::new();
        let mut tools: Vec<(Option<String>, ChatToolCall)> = Vec::new();

        match content {
            Value::String(s) => {
                let cleaned = if role == "user" {
                    clean_cursor_user_text(s)
                } else {
                    clean_user_wrapper(s)
                };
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
                                let cleaned = if role == "user" {
                                    clean_cursor_user_text(t)
                                } else {
                                    clean_user_wrapper(t)
                                };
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
                            tools.push((
                                id,
                                ChatToolCall {
                                    name,
                                    summary: summarize_tool_input(input),
                                    input_detail: format_tool_input_detail(input),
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

                                r.apply(AgentEvent::ToolResult {
                                    id: tid.into(),
                                    output: out_text,
                                    status: if is_err {
                                        ToolStatus::Error
                                    } else {
                                        ToolStatus::Done
                                    },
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
            "assistant" => {
                r.assistant(text, thinking, tools);
                r.record_usage(turn_usage.0, turn_usage.1, turn_usage.2);
            }
            "user" => r.apply(AgentEvent::User(text)),
            _ => continue,
        }
    }
    if ctx.context_tokens > 0 {
        if ctx.context_window == 0 {
            ctx.context_window = cursor_context_window(&ctx.model);
        }
        ctx.context_percent =
            ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window.max(1)).min(100) as i32;
    }
    r.finish(ctx, false, false)
}

fn cursor_context_window(model: &str) -> u64 {
    let lower = model.to_ascii_lowercase();
    if let Some(rest) = lower.split("context=").nth(1) {
        let token: String = rest
            .chars()
            .take_while(|c| c.is_ascii_alphanumeric())
            .collect();
        if let Some(win) = parse_context_size_token(&token) {
            return win;
        }
    }
    infer_context_window(model, 200_000)
}

fn parse_context_size_token(token: &str) -> Option<u64> {
    if let Some(n) = token.strip_suffix('m') {
        return n.parse::<u64>().ok().map(|v| v.saturating_mul(1_000_000));
    }
    if let Some(n) = token.strip_suffix('k') {
        return n.parse::<u64>().ok().map(|v| v.saturating_mul(1_000));
    }
    token.parse().ok()
}
