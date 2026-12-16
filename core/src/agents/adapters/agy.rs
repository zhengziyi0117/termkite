use super::*;
mod calls;
mod metadata;
pub(in crate::agents) use metadata::is_internal_agy_worker_model;
use metadata::*;
use std::collections::VecDeque;

fn call_id(record: &Value) -> Option<&str> {
    ["tool_call_id", "call_id"]
        .iter()
        .find_map(|key| record[*key].as_str().filter(|s| !s.is_empty()))
}

struct PendingTool {
    id: String,
    name: String,
    summary: String,
    activity: Option<String>,
}
pub(in crate::agents) fn parse(raw: &str) -> ParsedTranscript {
    let mut tool_seq = 0usize;
    let mut pending_tools = VecDeque::new();
    let mut act_seq = 0usize;
    let mut compacting = false;
    let mut compacted_freshly = false;
    let mut in_execution_phase = false;
    let mut r = Reducer::new("a").with_tps_thresholds(2_000, 30);
    let mut pending_planner_step: Option<(i64, u64)> = None;
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for val in records(raw) {
        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        let ts = val
            .get("created_at")
            .and_then(Value::as_str)
            .map(compact_timestamp)
            .unwrap_or_default();
        match rec_type {
            "USER_INPUT" => {
                pending_tools.clear();
                pending_planner_step = None;
                compacted_freshly = false;
                in_execution_phase = false;
                if let Some(content) = val.get("content").and_then(Value::as_str) {
                    if let Some(selected) = extract_agy_user_settings_model(content) {
                        ctx.model = selected;
                    }
                    let cleaned = extract_agy_user_request(content);
                    let trimmed_cmd = cleaned.trim();
                    compacting = trimmed_cmd == "/compact" || trimmed_cmd.starts_with("/compact ");
                    if !cleaned.is_empty() {
                        r.apply(AgentEvent::User(cleaned));
                    }
                }
            }
            "PLANNER_RESPONSE" => {
                compacting = false;
                compacted_freshly = false;
                if let Some(model) = val.get("model").and_then(Value::as_str) {
                    let trimmed_model = model.trim();
                    if !trimmed_model.is_empty() && !is_internal_agy_worker_model(trimmed_model) {
                        if !in_execution_phase || ctx.model.is_empty() {
                            ctx.model = trimmed_model.to_owned();
                        }
                        push_unique(&mut ctx.available_models, trimmed_model);
                    }
                }
                let inp = val.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
                let cache_r = val
                    .get("cache_read_tokens")
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let out_tok = val
                    .get("output_tokens")
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let total_in = inp.saturating_add(cache_r);
                if total_in > 0 {
                    ctx.context_tokens = total_in;
                }
                ctx.total_input_tokens = ctx.total_input_tokens.saturating_add(inp);
                ctx.cache_read_tokens = ctx.cache_read_tokens.saturating_add(cache_r);
                ctx.output_tokens = ctx.output_tokens.saturating_add(out_tok);

                let text = val
                    .get("content")
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .unwrap_or_default();
                let thinking = val
                    .get("thinking")
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .unwrap_or_default();
                let mut tools = Vec::new();
                if let Some(arr) = val.get("tool_calls").and_then(Value::as_array) {
                    for tc in arr {
                        let name = tc
                            .get("name")
                            .and_then(Value::as_str)
                            .unwrap_or("Tool")
                            .to_owned();
                        let args = tc.get("arguments").or_else(|| tc.get("args"));
                        let parsed_args: Option<Value> = match args {
                            Some(Value::String(s)) => serde_json::from_str::<Value>(s).ok(),
                            Some(v) => Some(v.clone()),
                            None => None,
                        };
                        let (summary, input_detail) = match (&parsed_args, args) {
                            (Some(v), _) => (
                                summarize_tool_input(Some(v)),
                                format_tool_input_detail(Some(v)),
                            ),
                            (None, Some(Value::String(s))) => {
                                (truncate_chars(s, 72), truncate_detail(s, 6000))
                            }
                            (None, other) => {
                                (summarize_tool_input(other), format_tool_input_detail(other))
                            }
                        };

                        let linked_act_id = calls::track_start(
                            &mut r.activities,
                            &name,
                            parsed_args.as_ref(),
                            &mut act_seq,
                            &ts,
                        );
                        tool_seq += 1;
                        let id = call_id(tc)
                            .or_else(|| tc["id"].as_str().filter(|s| !s.is_empty()))
                            .map(|s| format!("call:{s}"))
                            .unwrap_or_else(|| format!("agy-{tool_seq}"));
                        pending_tools.push_back(PendingTool {
                            id: id.clone(),
                            name: name.clone(),
                            summary: summary.clone(),
                            activity: linked_act_id,
                        });
                        tools.push((
                            Some(id),
                            ChatToolCall {
                                name,
                                summary,
                                input_detail,
                                ..Default::default()
                            },
                        ));
                    }
                }
                let has_tools = !tools.is_empty();
                r.assistant(text.into(), thinking.into(), tools);
                r.record_usage(inp, cache_r, out_tok);
                pending_planner_step = if has_tools && out_tok > 0 {
                    val.get("created_at")
                        .and_then(Value::as_str)
                        .and_then(parse_iso8601_epoch_ms)
                        .map(|ms| (ms, out_tok))
                } else {
                    None
                };
            }
            "GENERIC" | "TOOL_RESULT" | "TOOL_RESPONSE" => {
                if let Some((start_ms, out_tok)) = pending_planner_step.take() {
                    if let Some(end_ms) = val
                        .get("created_at")
                        .and_then(Value::as_str)
                        .and_then(parse_iso8601_epoch_ms)
                    {
                        if end_ms > start_ms {
                            let dt = (end_ms - start_ms) as u64;
                            if (2_000..=600_000).contains(&dt) {
                                r.record_timed_step(out_tok, dt);
                            }
                        }
                    }
                }
                // Older transcripts have no call IDs and emit results in order.
                // A labelled result must never consume a different pending call.
                let pending = if let Some(id) = call_id(&val) {
                    let key = format!("call:{id}");
                    pending_tools
                        .iter()
                        .position(|p| p.id == key)
                        .and_then(|i| pending_tools.remove(i))
                } else {
                    pending_tools.pop_front()
                };
                if let Some(pending) = pending {
                    calls::finish(&mut r, pending, &val, &ts);
                }
            }
            "SYSTEM_MESSAGE" => {
                if let Some(content) = val.get("content").and_then(Value::as_str) {
                    let lower = content.to_ascii_lowercase();
                    if lower.contains("plan mode is off: this turn runs on the execution model") {
                        in_execution_phase = true;
                    } else if lower.contains("[plan review") {
                        in_execution_phase = false;
                    }
                    if let Some((sender, body)) = parse_agy_system_message(content) {
                        let (status, preview) = summarize_bg_result(&body);
                        if !r
                            .activities
                            .update_status(&sender, &status, Some(preview.clone()), &ts)
                        {
                            let is_task = sender.contains("/task-") || sender.starts_with("task-");
                            let kind = if is_task { "task" } else { "subagent" };
                            let short_id = sender.rsplit('/').next().unwrap_or(&sender);
                            let fallback_title = if is_task {
                                format!("后台任务 {short_id}")
                            } else {
                                format!("Subagent {}", &short_id[..short_id.len().min(8)])
                            };
                            r.activities.upsert(BackgroundActivity {
                                id: sender,
                                kind: kind.to_owned(),
                                title: fallback_title,
                                status,
                                subtitle: String::new(),
                                log_path: String::new(),
                                output_preview: preview,
                                updated_at: ts,
                            });
                        }
                    }
                }
            }
            "CHECKPOINT" => {
                pending_tools.clear();
                pending_planner_step = None;
                let step_status = val
                    .get("status")
                    .and_then(Value::as_str)
                    .unwrap_or_default();
                let uncached_in = val.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
                let cache_read_in = val
                    .get("cache_read_tokens")
                    .or_else(|| val.get("cache_read_input_tokens"))
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let cache_create_in = val
                    .get("cache_creation_tokens")
                    .or_else(|| val.get("cache_creation_input_tokens"))
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let raw_total_in = uncached_in
                    .saturating_add(cache_read_in)
                    .saturating_add(cache_create_in);
                // Prefer the larger of CHECKPOINT's full prompt tokens (uncached + cache_read)
                // and the last known pre-compact context size so cached prompts never look tiny.
                let pre_tok = if raw_total_in > 0 {
                    raw_total_in.max(ctx.context_tokens)
                } else {
                    ctx.context_tokens
                };
                let out_tok = val
                    .get("output_tokens")
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                if step_status.eq_ignore_ascii_case("RUNNING") {
                    compacting = true;
                    compacted_freshly = false;
                } else {
                    compacting = false;
                    compacted_freshly = true;
                    if out_tok > 0 {
                        ctx.context_tokens = out_tok;
                    } else if pre_tok > 0 {
                        ctx.context_tokens = (pre_tok / 10).max(1024);
                    }
                    let summary_text = if pre_tok > 0 && out_tok > 0 && pre_tok > out_tok {
                        format!(
                            "✦ 上下文已压缩（{} → {}）",
                            format_compact_tokens(pre_tok),
                            format_compact_tokens(out_tok)
                        )
                    } else if out_tok > 0 {
                        format!("✦ 上下文已压缩（当前 {}）", format_compact_tokens(out_tok))
                    } else {
                        "✦ 上下文已压缩".to_owned()
                    };

                    r.apply(AgentEvent::Compaction(summary_text));
                }
            }
            _ => {}
        }
    }

    if ctx.context_tokens > 0 {
        if ctx.context_window == 0 {
            ctx.context_window = infer_context_window(&ctx.model, 1_000_000);
        }
        ctx.context_percent = ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window.max(1))
            .clamp(1, 100) as i32;
    }

    r.finish(ctx, compacting, compacted_freshly)
}

#[cfg(test)]
mod tests {
    #[test]
    fn labelled_results_do_not_consume_the_wrong_pending_tool() {
        let parsed = super::parse(
            r#"
{"type":"PLANNER_RESPONSE","tool_calls":[{"name":"A","id":"a"},{"name":"B","call_id":"b"}]}
{"type":"TOOL_RESULT","tool_call_id":"other","content":"ignore"}
{"type":"TOOL_RESULT","tool_call_id":"b","content":"second","exit_code":1}
{"type":"TOOL_RESULT","call_id":"a","content":"first","exit_code":0}
"#,
        );
        let tools = &parsed.messages[0].tools;
        assert_eq!(tools[0].output_detail, "first");
        assert_eq!(tools[0].status, "done");
        assert_eq!(tools[1].output_detail, "second");
        assert_eq!(tools[1].status, "error");
    }
}
