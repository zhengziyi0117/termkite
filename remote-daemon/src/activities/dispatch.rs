//! Dispatches normalized tool events into `ActivityTracker`.
use super::parsers::{
    extract_bg_task_info, extract_codex_bg_session, extract_conversation_id,
    summarize_manage_task_status,
};
use super::{hms_now, one_line, truncate_ellipsis, value_as_bool, ActivityInput, ActivityTracker};
use serde_json::{Map, Value};

pub const SUBAGENT_TOOL_NAMES: &[&str] = &[
    "invoke_subagent",
    "agent",
    "task",
    "dispatch_agent",
    "spawn_agent",
    "subagent",
];

pub const BG_COMMAND_TOOL_NAMES: &[&str] = &[
    "run_command",
    "bash",
    "run_terminal_cmd",
    "terminal",
    "exec_command",
    "shell",
];

#[derive(Debug, Clone)]
pub struct ActivityToolEvent {
    pub call_id: String,
    pub name: String,
    pub title: String,
    pub raw_input: Option<Value>,
    pub output_text: String,
    pub status: String,
}

fn pick_str(inp: &Map<String, Value>, keys: &[&str]) -> String {
    for key in keys {
        if let Some(s) = inp.get(*key).and_then(Value::as_str) {
            let trimmed = s.trim();
            if !trimmed.is_empty() {
                return trimmed.to_owned();
            }
        }
    }
    String::new()
}

fn subagent_looks_finished_in_output(out_text: &str) -> bool {
    let low = out_text.to_lowercase();
    let has_done_tok = ["status: completed", "status: done", "finished", "result:"]
        .iter()
        .any(|tok| low.contains(tok));
    has_done_tok && !low.contains("running")
}

#[allow(clippy::too_many_arguments)]
fn track_subagent(
    tracker: &mut ActivityTracker,
    call_id: &str,
    low: &str,
    title: &str,
    inp: &Map<String, Value>,
    out_text: &str,
    is_done: bool,
    is_err: bool,
    ts: &str,
) -> bool {
    let role = pick_str(
        inp,
        &[
            "Role",
            "description",
            "agent_type",
            "role",
            "subagent_type",
            "TypeName",
        ],
    );
    let clean_title = truncate_ellipsis(
        if !role.is_empty() {
            &role
        } else if !title.is_empty() {
            title
        } else {
            "Subagent"
        },
        72,
    );
    let tname = pick_str(inp, &["TypeName", "subagent_type", "agent_type"]);
    let model = pick_str(inp, &["Model", "model"]);
    let ws = pick_str(inp, &["Workspace", "workspace"]);
    let mut sub_parts: Vec<&str> = Vec::new();
    if !tname.is_empty() {
        sub_parts.push(&tname);
    }
    if !model.is_empty() && model != "inherit" {
        sub_parts.push(&model);
    }
    if !ws.is_empty() && ws != "inherit" {
        sub_parts.push(&ws);
    }
    let mut subtitle = sub_parts.join(" · ");
    if subtitle.is_empty() && low == "spawn_agent" {
        subtitle = "Codex Subagent".to_owned();
    }

    let conv_id = (!out_text.is_empty())
        .then(|| extract_conversation_id(out_text))
        .flatten();
    let bg_flag = value_as_bool(inp.get("run_in_background"))
        || value_as_bool(inp.get("background"))
        || value_as_bool(inp.get("is_background"));
    let out_low = out_text.to_lowercase();
    let launched_async = (low == "invoke_subagent"
        && (conv_id.is_some()
            || ["launched", "background", "started", "conversation"]
                .iter()
                .any(|tok| out_low.contains(tok)))
        && !subagent_looks_finished_in_output(out_text))
        || bg_flag;

    let act_status = if is_err {
        "error"
    } else if is_done && !launched_async {
        "done"
    } else {
        "running"
    };

    let aid = if !call_id.is_empty() {
        call_id.to_owned()
    } else {
        conv_id.clone().unwrap_or_default()
    };
    if let Some(existing) = tracker.get_item(&aid) {
        if !existing.subtitle.is_empty() && model.is_empty() && ws.is_empty() {
            subtitle = existing.subtitle;
        }
    }
    let prompt = pick_str(inp, &["Prompt", "prompt"]);
    let preview = if !out_text.is_empty() && (is_done || is_err) {
        truncate_ellipsis(out_text, super::MAX_PREVIEW_CHARS)
    } else {
        truncate_ellipsis(&prompt, 180)
    };
    let eff_id = tracker.upsert(ActivityInput {
        id: aid,
        kind: "subagent".to_owned(),
        title: clean_title,
        status: act_status.to_owned(),
        subtitle,
        log_path: String::new(),
        output_preview: preview,
        updated_at: ts.to_owned(),
    });
    if let Some(cid) = conv_id {
        if eff_id != cid {
            tracker.rebind_id(&eff_id, &cid);
        }
    }
    true
}

fn track_swarm(
    tracker: &mut ActivityTracker,
    inp: &Map<String, Value>,
    out_text: &str,
    is_err: bool,
    ts: &str,
) -> bool {
    let action = inp
        .get("action")
        .and_then(Value::as_str)
        .map(|s| s.trim().to_lowercase())
        .unwrap_or_default();
    let wname = inp
        .get("name")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("worker");
    if action == "add" {
        let tasks = inp.get("tasks").and_then(Value::as_array);
        let raw_n = inp.get("n").and_then(Value::as_i64).unwrap_or(0);
        let n = if raw_n > 0 {
            (raw_n as usize).min(32)
        } else {
            1
        };
        let names: Vec<String> = if let Some(t) = tasks {
            if !t.is_empty() {
                (1..=t.len().min(32))
                    .map(|i| format!("{wname}-{i}"))
                    .collect()
            } else if n > 1 {
                (1..=n).map(|i| format!("{wname}-{i}")).collect()
            } else {
                vec![wname.to_owned()]
            }
        } else if n > 1 {
            (1..=n).map(|i| format!("{wname}-{i}")).collect()
        } else {
            vec![wname.to_owned()]
        };
        let model = pick_str(inp, &["model"]);
        let brief = pick_str(inp, &["brief"]);
        let preview = if is_err && !out_text.is_empty() {
            truncate_ellipsis(out_text, 240)
        } else {
            truncate_ellipsis(&brief, 180)
        };
        for wn in names {
            tracker.upsert(ActivityInput {
                id: format!("swarm:{wn}"),
                kind: "swarm".to_owned(),
                title: format!("@{wn}"),
                status: if is_err { "error" } else { "running" }.to_owned(),
                subtitle: if model.is_empty() {
                    "Swarm Worker".to_owned()
                } else {
                    model.clone()
                },
                log_path: String::new(),
                output_preview: preview.clone(),
                updated_at: ts.to_owned(),
            });
        }
        return true;
    }
    if action == "kill" {
        return tracker.update_status(&format!("swarm:{wname}"), "killed", None, ts);
    }
    false
}

#[allow(clippy::too_many_arguments)]
fn track_schedule_or_workflow(
    tracker: &mut ActivityTracker,
    call_id: &str,
    kind: &str,
    title: &str,
    inp: &Map<String, Value>,
    out_text: &str,
    is_done: bool,
    is_err: bool,
    ts: &str,
) -> bool {
    let (act_title, subtitle) = if kind == "schedule" {
        let cron = pick_str(inp, &["CronExpression"]);
        let dur = inp.get("DurationSeconds").and_then(Value::as_i64);
        let t = if !cron.is_empty() {
            format!("Cron {cron}")
        } else if let Some(d) = dur {
            format!("定时 {d}s")
        } else if !title.is_empty() {
            title.to_owned()
        } else {
            "定时任务".to_owned()
        };
        (t, "定时调度")
    } else {
        let desc = pick_str(inp, &["Description"]);
        let spath = pick_str(inp, &["ScriptPath"]);
        let fallback = if !spath.is_empty() {
            spath.rsplit('/').next().unwrap_or("")
        } else {
            ""
        };
        let raw_t = if !desc.is_empty() {
            desc.as_str()
        } else if !fallback.is_empty() {
            fallback
        } else if !title.is_empty() {
            title
        } else {
            "工作流"
        };
        (truncate_ellipsis(raw_t, 72), "Workflow")
    };

    let bg = (!out_text.is_empty())
        .then(|| extract_bg_task_info(out_text))
        .flatten();
    let preview = if !out_text.is_empty() && (is_done || is_err) {
        truncate_ellipsis(out_text, super::MAX_PREVIEW_CHARS)
    } else {
        truncate_ellipsis(&pick_str(inp, &["Prompt", "Description"]), 180)
    };

    if let Some((task_id, desc, log_path)) = bg {
        let aid = tracker.upsert(ActivityInput {
            id: if call_id.is_empty() {
                task_id.clone()
            } else {
                call_id.to_owned()
            },
            kind: kind.to_owned(),
            title: act_title,
            status: if is_err { "error" } else { "running" }.to_owned(),
            subtitle: if desc.is_empty() {
                subtitle.to_owned()
            } else {
                desc
            },
            log_path,
            output_preview: preview,
            updated_at: ts.to_owned(),
        });
        if aid != task_id {
            tracker.rebind_id(&aid, &task_id);
        }
        return true;
    }

    tracker.upsert(ActivityInput {
        id: call_id.to_owned(),
        kind: kind.to_owned(),
        title: act_title,
        status: if is_err {
            "error"
        } else if is_done {
            "done"
        } else {
            "running"
        }
        .to_owned(),
        subtitle: subtitle.to_owned(),
        log_path: String::new(),
        output_preview: preview,
        updated_at: ts.to_owned(),
    });
    true
}

#[allow(clippy::too_many_arguments)]
fn track_bg_command(
    tracker: &mut ActivityTracker,
    call_id: &str,
    title: &str,
    inp: &Map<String, Value>,
    out_text: &str,
    is_done: bool,
    is_err: bool,
    ts: &str,
) -> bool {
    let is_bg_input = value_as_bool(inp.get("IsDaemon"))
        || value_as_bool(inp.get("run_in_background"))
        || value_as_bool(inp.get("is_background"))
        || value_as_bool(inp.get("background"));
    let bg = (!out_text.is_empty())
        .then(|| extract_bg_task_info(out_text))
        .flatten();
    let codex_sid = (!out_text.is_empty())
        .then(|| extract_codex_bg_session(out_text))
        .flatten();
    let tracked = tracker.has_id(call_id);
    if !(is_bg_input || bg.is_some() || codex_sid.is_some() || tracked) {
        return false;
    }

    let raw_cmd = pick_str(
        inp,
        &[
            "toolSummary",
            "description",
            "CommandLine",
            "command",
            "cmd",
        ],
    );
    let cmd_title = one_line(
        if !raw_cmd.is_empty() {
            &raw_cmd
        } else if !title.is_empty() {
            title
        } else {
            "后台命令"
        },
        72,
    );

    if let Some((task_id, desc, log_path)) = bg {
        let aid = tracker.upsert(ActivityInput {
            id: if call_id.is_empty() {
                task_id.clone()
            } else {
                call_id.to_owned()
            },
            kind: "task".to_owned(),
            title: cmd_title,
            status: if is_err { "error" } else { "running" }.to_owned(),
            subtitle: if desc.is_empty() {
                "后台命令".to_owned()
            } else {
                desc
            },
            log_path,
            output_preview: if is_err {
                truncate_ellipsis(out_text, super::MAX_PREVIEW_CHARS)
            } else {
                String::new()
            },
            updated_at: ts.to_owned(),
        });
        if aid != task_id {
            tracker.rebind_id(&aid, &task_id);
        }
        return true;
    }

    if let Some(sid) = codex_sid {
        let aid = tracker.upsert(ActivityInput {
            id: if call_id.is_empty() {
                sid.clone()
            } else {
                call_id.to_owned()
            },
            kind: "task".to_owned(),
            title: format!("后台会话 #{sid}"),
            status: if is_err { "error" } else { "running" }.to_owned(),
            subtitle: "Codex 后台进程".to_owned(),
            log_path: String::new(),
            output_preview: truncate_ellipsis(out_text, super::MAX_PREVIEW_CHARS),
            updated_at: ts.to_owned(),
        });
        if aid != sid {
            tracker.rebind_id(&aid, &sid);
        }
        return true;
    }

    tracker.upsert(ActivityInput {
        id: call_id.to_owned(),
        kind: "task".to_owned(),
        title: cmd_title,
        status: if is_err {
            "error"
        } else if is_done && !is_bg_input {
            "done"
        } else {
            "running"
        }
        .to_owned(),
        subtitle: "后台命令".to_owned(),
        log_path: String::new(),
        output_preview: if !out_text.is_empty() && (is_done || is_err) {
            truncate_ellipsis(out_text, super::MAX_PREVIEW_CHARS)
        } else {
            String::new()
        },
        updated_at: ts.to_owned(),
    });
    true
}

fn track_management(
    tracker: &mut ActivityTracker,
    low: &str,
    inp: &Map<String, Value>,
    out_text: &str,
    ts: &str,
) -> bool {
    let action = inp
        .get("Action")
        .or_else(|| inp.get("action"))
        .and_then(Value::as_str)
        .map(|s| s.trim().to_lowercase())
        .unwrap_or_default();

    if low == "manage_task" {
        let tid = pick_str(inp, &["TaskId", "task_id"]);
        if action == "kill" && !tid.is_empty() {
            return tracker.update_status(&tid, "killed", None, ts);
        }
        if action == "status" && !tid.is_empty() && !out_text.is_empty() {
            if let Some((st, preview)) = summarize_manage_task_status(out_text) {
                return tracker.update_status(&tid, &st, Some(&preview), ts);
            }
        }
        return false;
    }

    if low == "manage_subagents" {
        if action == "kill_all" {
            return tracker.mark_all_running_by_kind("subagent", "killed", ts);
        }
        if action == "kill" {
            let cids = inp
                .get("ConversationIds")
                .or_else(|| inp.get("conversation_ids"))
                .and_then(Value::as_array);
            let mut changed = false;
            if let Some(arr) = cids {
                for cid in arr {
                    if let Some(s) = cid.as_str() {
                        let clean = s.trim();
                        if !clean.is_empty() && tracker.update_status(clean, "killed", None, ts) {
                            changed = true;
                        }
                    }
                }
            }
            return changed;
        }
        if action == "list" && !out_text.is_empty() {
            let mut changed = false;
            let snap = tracker.snapshot();
            for line in out_text.lines() {
                let llow = line.to_lowercase();
                for item in &snap {
                    let aid = &item.id;
                    if !line.contains(aid.as_str()) {
                        continue;
                    }
                    let line_prev = truncate_ellipsis(line, 240);
                    if llow.contains("completed") || llow.contains("done") {
                        changed |= tracker.update_status(aid, "done", Some(&line_prev), ts);
                    } else if llow.contains("failed") || llow.contains("error") {
                        changed |= tracker.update_status(aid, "error", Some(&line_prev), ts);
                    } else if ["killed", "stopped", "cancelled", "canceled"]
                        .iter()
                        .any(|tok| llow.contains(tok))
                    {
                        changed |= tracker.update_status(aid, "killed", Some(&line_prev), ts);
                    }
                }
            }
            return changed;
        }
        return false;
    }

    if low == "taskstop" {
        let tid = pick_str(inp, &["task_id", "shell_id"]);
        return if !tid.is_empty() {
            tracker.update_status(&tid, "killed", None, ts)
        } else {
            false
        };
    }

    if low == "close_agent" {
        let aid = pick_str(inp, &["id", "agent_id"]);
        return if !aid.is_empty() {
            tracker.update_status(&aid, "killed", None, ts)
        } else {
            false
        };
    }

    false
}

pub fn track_tool_event(
    tracker: &mut ActivityTracker,
    call_id: &str,
    name: &str,
    title: &str,
    raw_in: Option<&Value>,
    out_text: &str,
    status: &str,
) -> bool {
    let low = name.trim().to_lowercase();
    let st = status.trim().to_lowercase();
    let empty_map = Map::new();
    let inp = raw_in.and_then(Value::as_object).unwrap_or(&empty_map);
    let is_err = matches!(
        st.as_str(),
        "error" | "failed" | "failure" | "denied" | "rejected" | "cancelled" | "canceled"
    );
    let is_done = matches!(
        st.as_str(),
        "done" | "completed" | "ok" | "success" | "succeeded"
    );
    let ts = hms_now();

    if SUBAGENT_TOOL_NAMES.contains(&low.as_str()) {
        return track_subagent(
            tracker, call_id, &low, title, inp, out_text, is_done, is_err, &ts,
        );
    }
    if low == "swarm" {
        return track_swarm(tracker, inp, out_text, is_err, &ts);
    }
    if low == "schedule" {
        return track_schedule_or_workflow(
            tracker, call_id, "schedule", title, inp, out_text, is_done, is_err, &ts,
        );
    }
    if low == "run_workflow" {
        return track_schedule_or_workflow(
            tracker, call_id, "workflow", title, inp, out_text, is_done, is_err, &ts,
        );
    }
    if BG_COMMAND_TOOL_NAMES.contains(&low.as_str()) {
        return track_bg_command(tracker, call_id, title, inp, out_text, is_done, is_err, &ts);
    }
    if matches!(
        low.as_str(),
        "manage_task" | "manage_subagents" | "taskstop" | "close_agent"
    ) {
        return track_management(tracker, &low, inp, out_text, &ts);
    }
    false
}
