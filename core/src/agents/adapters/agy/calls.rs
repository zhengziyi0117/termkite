use super::*;
use crate::agents::activities::ActivityTracker;
pub(super) fn track_start(
    activities: &mut ActivityTracker,
    name: &str,
    parsed_args: Option<&Value>,
    act_seq: &mut usize,
    ts: &str,
) -> Option<String> {
    let mut linked_act_id: Option<String> = None;
    let lower_name = name.to_ascii_lowercase();
    if let Some(v) = parsed_args {
        match lower_name.as_str() {
            "invoke_subagent" => {
                *act_seq += 1;
                let aid = format!("subagent-{act_seq}");
                let role = v.get("Role").and_then(Value::as_str).unwrap_or_default();
                let tname = v
                    .get("TypeName")
                    .and_then(Value::as_str)
                    .unwrap_or("subagent");
                let model = v.get("Model").and_then(Value::as_str).unwrap_or_default();
                let ws = v
                    .get("Workspace")
                    .and_then(Value::as_str)
                    .unwrap_or_default();
                let prompt = v.get("Prompt").and_then(Value::as_str).unwrap_or_default();
                let mut sub_parts = vec![tname];
                if !model.is_empty() && model != "inherit" {
                    sub_parts.push(model);
                }
                if !ws.is_empty() && ws != "inherit" {
                    sub_parts.push(ws);
                }
                activities.upsert(BackgroundActivity {
                    id: aid.clone(),
                    kind: "subagent".to_owned(),
                    title: if role.is_empty() {
                        tname.to_owned()
                    } else {
                        truncate_chars(role, 72)
                    },
                    status: "running".to_owned(),
                    subtitle: sub_parts.join(" · "),
                    log_path: String::new(),
                    output_preview: truncate_chars(prompt, 180),
                    updated_at: ts.to_owned(),
                });
                linked_act_id = Some(aid);
            }
            "swarm" => {
                let action = v.get("action").and_then(Value::as_str).unwrap_or_default();
                let wname = v.get("name").and_then(Value::as_str).unwrap_or("worker");
                let aid = format!("swarm:{wname}");
                if action == "add" {
                    let brief = v.get("brief").and_then(Value::as_str).unwrap_or_default();
                    let model = v.get("model").and_then(Value::as_str).unwrap_or_default();
                    activities.upsert(BackgroundActivity {
                        id: aid.clone(),
                        kind: "swarm".to_owned(),
                        title: format!("@{wname}"),
                        status: "running".to_owned(),
                        subtitle: if model.is_empty() {
                            "Swarm Worker".to_owned()
                        } else {
                            model.to_owned()
                        },
                        log_path: String::new(),
                        output_preview: truncate_chars(brief, 180),
                        updated_at: ts.to_owned(),
                    });
                    linked_act_id = Some(aid);
                } else if action == "kill" {
                    activities.update_status(&aid, "killed", None, ts);
                }
            }
            "schedule" => {
                *act_seq += 1;
                let aid = format!("schedule-{act_seq}");
                let cron = v
                    .get("CronExpression")
                    .and_then(Value::as_str)
                    .unwrap_or_default();
                let dur = v.get("DurationSeconds").and_then(Value::as_u64);
                let prompt = v.get("Prompt").and_then(Value::as_str).unwrap_or_default();
                let title = if !cron.is_empty() {
                    format!("Cron {cron}")
                } else if let Some(d) = dur {
                    format!("定时 {d}s")
                } else {
                    "定时任务".to_owned()
                };
                activities.upsert(BackgroundActivity {
                    id: aid.clone(),
                    kind: "schedule".to_owned(),
                    title,
                    status: "running".to_owned(),
                    subtitle: truncate_chars(prompt, 72),
                    log_path: String::new(),
                    output_preview: String::new(),
                    updated_at: ts.to_owned(),
                });
                linked_act_id = Some(aid);
            }
            "run_workflow" => {
                *act_seq += 1;
                let aid = format!("workflow-{act_seq}");
                let desc = v
                    .get("Description")
                    .and_then(Value::as_str)
                    .unwrap_or("Workflow");
                activities.upsert(BackgroundActivity {
                    id: aid.clone(),
                    kind: "workflow".to_owned(),
                    title: truncate_chars(desc, 72),
                    status: "running".to_owned(),
                    subtitle: "Python Workflow".to_owned(),
                    log_path: String::new(),
                    output_preview: String::new(),
                    updated_at: ts.to_owned(),
                });
                linked_act_id = Some(aid);
            }
            "manage_task" => {
                if v.get("Action").and_then(Value::as_str) == Some("kill") {
                    if let Some(tid) = v.get("TaskId").and_then(Value::as_str) {
                        activities.update_status(tid, "killed", None, ts);
                    }
                }
            }
            "manage_subagents" => {
                match v.get("Action").and_then(Value::as_str).unwrap_or_default() {
                    "kill_all" => activities.mark_all_running_by_kind("subagent", "killed", ts),
                    "kill" => {
                        if let Some(arr) = v.get("ConversationIds").and_then(Value::as_array) {
                            for cid in arr.iter().filter_map(Value::as_str) {
                                activities.update_status(cid, "killed", None, ts);
                            }
                        }
                    }
                    _ => {}
                }
            }
            _ => {}
        }
    }

    linked_act_id
}

pub(super) fn finish(r: &mut Reducer, pending: PendingTool, val: &Value, ts: &str) {
    let PendingTool {
        id,
        name,
        summary,
        activity: linked_act_id,
    } = pending;
    let step_status = val
        .get("status")
        .and_then(Value::as_str)
        .unwrap_or_default();
    let step_is_err =
        step_status.eq_ignore_ascii_case("error") || step_status.eq_ignore_ascii_case("failed");
    let step_is_running = step_status.eq_ignore_ascii_case("running");
    let raw_out = val
        .get("content")
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or_default();

    let status = if step_is_running {
        ToolStatus::Running
    } else {
        match ToolStatus::command(raw_out, ToolStatus::exit_code(val), step_is_err) {
            ToolStatus::Unknown if step_status.eq_ignore_ascii_case("done") => ToolStatus::Done,
            status => status,
        }
    };
    let step_is_err = status == ToolStatus::Error;
    if step_is_running {
        if let Some((task_id, desc, log_path)) = extract_agy_bg_task_info(raw_out) {
            let rebound = if let Some(ref aid) = linked_act_id {
                r.activities.rebind_id(aid, task_id.clone());
                true
            } else {
                false
            };
            let title = if rebound {
                String::new()
            } else if !summary.is_empty() {
                summary.clone()
            } else if !desc.is_empty() {
                desc.clone()
            } else {
                task_id.rsplit('/').next().unwrap_or(&task_id).to_owned()
            };
            r.activities.upsert(BackgroundActivity {
                id: task_id,
                kind: if linked_act_id
                    .as_deref()
                    .map(|s| s.starts_with("schedule-"))
                    .unwrap_or(false)
                {
                    "schedule".to_owned()
                } else if linked_act_id
                    .as_deref()
                    .map(|s| s.starts_with("workflow-"))
                    .unwrap_or(false)
                {
                    "workflow".to_owned()
                } else if linked_act_id
                    .as_deref()
                    .map(|s| s.starts_with("subagent-"))
                    .unwrap_or(false)
                {
                    "subagent".to_owned()
                } else {
                    "task".to_owned()
                },
                title,
                status: "running".to_owned(),
                subtitle: if rebound { String::new() } else { desc },
                log_path,
                output_preview: String::new(),
                updated_at: ts.to_owned(),
            });
        }
    } else {
        if let Some(aid) = linked_act_id {
            if name.eq_ignore_ascii_case("invoke_subagent") {
                let effective_id =
                    if let Some(conv_id) = extract_conversation_id_from_output(raw_out) {
                        r.activities.rebind_id(&aid, conv_id.clone());
                        conv_id
                    } else {
                        aid
                    };
                if step_is_err {
                    r.activities.update_status(
                        &effective_id,
                        "error",
                        Some(truncate_detail(raw_out, 400)),
                        ts,
                    );
                }
            } else if name.eq_ignore_ascii_case("run_workflow")
                || name.eq_ignore_ascii_case("schedule")
            {
                if let Some((task_id, _, _)) = extract_agy_bg_task_info(raw_out) {
                    r.activities.rebind_id(&aid, task_id.clone());
                    if step_is_err {
                        r.activities.update_status(
                            &task_id,
                            "error",
                            Some(truncate_detail(raw_out, 400)),
                            ts,
                        );
                    }
                } else {
                    let st = if step_is_err { "error" } else { "done" };
                    r.activities
                        .update_status(&aid, st, Some(truncate_detail(raw_out, 400)), ts);
                }
            }
        }
    }

    r.apply(AgentEvent::ToolResult {
        id,
        output: truncate_detail(raw_out, 8000),
        status,
    });
}
