use super::*;
use std::collections::HashMap;

fn flush_claude_timing(r: &mut Reducer, timing: &mut Option<(String, i64, i64, u64)>) {
    if let Some((_, start_ms, end_ms, out_tok)) = timing.take() {
        if out_tok > 0 && end_ms > start_ms {
            let dt = (end_ms - start_ms) as u64;
            if (300..=600_000).contains(&dt) {
                r.record_timed_step(out_tok, dt);
            }
        }
    }
}

pub(in crate::agents) fn parse(raw: &str) -> ParsedTranscript {
    let mut r = Reducer::new("c");
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };
    let mut last_user_ts_ms: Option<i64> = None;
    let mut seen_usage_by_msg_id: HashMap<String, (u64, u64, u64)> = HashMap::new();
    let mut active_timing: Option<(String, i64, i64, u64)> = None;
    let mut cost_api_duration_ms: u64 = 0;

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
        if rec_type == "cost-state" {
            if let Some(c) = val.get("totalCostUSD").and_then(Value::as_f64) {
                if c > 0.0 {
                    ctx.total_cost_usd = c;
                }
            }
            if let Some(d) = val.get("totalAPIDuration").and_then(Value::as_u64) {
                if d > 0 {
                    cost_api_duration_ms = d;
                }
            }
            continue;
        }
        if rec_type != "user" && rec_type != "assistant" {
            continue;
        }
        if val.get("isMeta").and_then(Value::as_bool) == Some(true) {
            continue;
        }
        let rec_ts_ms = val
            .get("timestamp")
            .and_then(Value::as_str)
            .and_then(parse_iso8601_epoch_ms);
        if rec_type == "user" {
            flush_claude_timing(&mut r, &mut active_timing);
            if let Some(ts_ms) = rec_ts_ms {
                last_user_ts_ms = Some(ts_ms);
            }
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
        let msg_id = msg_obj
            .get("id")
            .and_then(Value::as_str)
            .unwrap_or_default();
        let mut raw_out_tok = 0u64;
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
            let cache_w = usage
                .get("cache_creation_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let out_tok = usage
                .get("output_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            raw_out_tok = out_tok;
            let total_in = inp.saturating_add(cache_r).saturating_add(cache_w);
            if total_in > 0 {
                ctx.context_tokens = total_in;
            }
            let uncached_in = inp.saturating_add(cache_w);
            let (delta_in, delta_cache_r, delta_out) = if !msg_id.is_empty() {
                let prev = seen_usage_by_msg_id
                    .get(msg_id)
                    .copied()
                    .unwrap_or((0, 0, 0));
                let d_in = uncached_in.saturating_sub(prev.0);
                let d_cr = cache_r.saturating_sub(prev.1);
                let d_out = out_tok.saturating_sub(prev.2);
                seen_usage_by_msg_id.insert(
                    msg_id.to_owned(),
                    (
                        prev.0.max(uncached_in),
                        prev.1.max(cache_r),
                        prev.2.max(out_tok),
                    ),
                );
                (d_in, d_cr, d_out)
            } else {
                (uncached_in, cache_r, out_tok)
            };
            ctx.total_input_tokens = ctx.total_input_tokens.saturating_add(delta_in);
            ctx.cache_read_tokens = ctx.cache_read_tokens.saturating_add(delta_cache_r);
            ctx.output_tokens = ctx.output_tokens.saturating_add(delta_out);
            turn_usage = (delta_in, delta_cache_r, delta_out);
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
            "assistant" => {
                r.assistant(text, thinking, tools);
                r.record_usage(turn_usage.0, turn_usage.1, turn_usage.2);
                if let Some(end_ms) = rec_ts_ms {
                    if !msg_id.is_empty() {
                        if let Some((ref cur_id, _, ref mut prev_end, ref mut prev_out)) =
                            active_timing
                        {
                            if cur_id == msg_id {
                                *prev_end = (*prev_end).max(end_ms);
                                *prev_out = (*prev_out).max(raw_out_tok);
                            } else {
                                flush_claude_timing(&mut r, &mut active_timing);
                                active_timing = last_user_ts_ms
                                    .map(|s| (msg_id.to_owned(), s, end_ms, raw_out_tok));
                            }
                        } else {
                            active_timing = last_user_ts_ms
                                .map(|s| (msg_id.to_owned(), s, end_ms, raw_out_tok));
                        }
                    } else if let Some(start_ms) = last_user_ts_ms {
                        if turn_usage.2 > 0 && end_ms > start_ms {
                            let dt = (end_ms - start_ms) as u64;
                            if (300..=600_000).contains(&dt) {
                                r.record_timed_step(turn_usage.2, dt);
                            }
                        }
                        last_user_ts_ms = Some(end_ms);
                    }
                }
            }
            "user" => r.apply(AgentEvent::User(text)),
            _ => continue,
        }
    }

    flush_claude_timing(&mut r, &mut active_timing);

    if ctx.context_window == 0 && ctx.context_tokens > 0 {
        ctx.context_window = infer_context_window(&ctx.model, 200_000);
        ctx.context_percent =
            ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window).min(100) as i32;
    }

    let mut parsed = r.finish(ctx, false, false);
    if parsed.context.avg_tokens_per_second <= 0.0
        && cost_api_duration_ms >= 1_000
        && parsed.context.output_tokens >= 20
    {
        parsed.context.avg_tokens_per_second =
            compute_tps(parsed.context.output_tokens, cost_api_duration_ms, 1_000, 20);
    }
    parsed
}
