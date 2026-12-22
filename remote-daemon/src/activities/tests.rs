use super::*;
use serde_json::json;

#[test]
fn extract_content_text_unwraps_acp_nested_content_blocks() {
    let raw = json!([
        {"type": "content", "content": {"type": "text", "text": "Task logs are available at: file:///tmp/t1.log"}},
        {"type": "text", "text": "Extra"}
    ]);
    let detail = extract_content_text(&raw);
    assert!(detail.contains("file:///tmp/t1.log"));
    assert!(detail.contains("Extra"));
}

#[test]
fn resolve_acp_tool_name_infers_generic_other_calls() {
    assert_eq!(
        resolve_acp_tool_name(
            &json!({"kind": "other", "title": "Run tool"}),
            Some(&json!({"Role": "Codebase Researcher", "TypeName": "research", "Prompt": "Look"})),
        ),
        "invoke_subagent"
    );
    assert_eq!(
        resolve_acp_tool_name(
            &json!({"kind": "other", "title": "Check task"}),
            Some(&json!({"Action": "status", "TaskId": "task-1"})),
        ),
        "manage_task"
    );
    assert_eq!(
        resolve_acp_tool_name(
            &json!({"kind": "other"}),
            Some(&json!({"Action": "kill", "ConversationIds": ["abc"]})),
        ),
        "manage_subagents"
    );
    assert_eq!(
        resolve_acp_tool_name(
            &json!({"kind": "execute", "_meta": {"claudeCode": {"toolName": "Bash"}}}),
            Some(&json!({"command": "sleep 5", "run_in_background": true})),
        ),
        "Bash"
    );
    assert_eq!(
        resolve_acp_tool_name(
            &json!({"kind": "other"}),
            Some(&json!({"CommandLine": "npm run dev", "IsDaemon": true})),
        ),
        "run_command"
    );
}

#[test]
fn agy_subagent_and_background_command_lifecycle() {
    let mut tr = ActivityTracker::new();
    let conv_uuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

    assert!(track_tool_event(
        &mut tr,
        "call-1",
        "invoke_subagent",
        "Run invoke_subagent",
        Some(
            &json!({"Role": "UI Designer", "TypeName": "research", "Model": "pro", "Prompt": "Audit screens"})
        ),
        "",
        "running",
    ));
    let out_sub = format!("Subagent conversationId: {conv_uuid}");
    assert!(track_tool_event(
        &mut tr,
        "call-1",
        "invoke_subagent",
        "Run invoke_subagent",
        Some(
            &json!({"Role": "UI Designer", "TypeName": "research", "Model": "pro", "Prompt": "Audit screens"})
        ),
        &out_sub,
        "done",
    ));
    assert!(track_tool_event(
        &mut tr,
        "call-1",
        "invoke_subagent",
        "Run invoke_subagent",
        Some(&json!({"Role": "UI Designer", "TypeName": "research"})),
        &out_sub,
        "done",
    ));

    // Synchronous command is ignored
    assert!(!track_tool_event(
        &mut tr,
        "call-sync",
        "run_command",
        "Run ls",
        Some(&json!({"CommandLine": "ls -la"})),
        "README.md\n",
        "done",
    ));

    // Background command captures task_id and log_path
    assert!(track_tool_event(
        &mut tr,
        "call-bg",
        "run_command",
        "Run dev server",
        Some(&json!({"CommandLine": "npm run dev", "IsDaemon": true})),
        "Tool is running as a background task with task id: conv-1/task-22\nTask Description: Dev server\nTask logs are available at: file:///tmp/task-22.log",
        "done",
    ));

    let snap = tr.snapshot();
    assert_eq!(snap.len(), 2);
    let sub = snap.iter().find(|i| i.id == conv_uuid).unwrap();
    assert_eq!(sub.kind, "subagent");
    assert_eq!(sub.title, "UI Designer");
    assert_eq!(sub.subtitle, "research · pro");
    assert_eq!(sub.status, "running");

    let task = snap.iter().find(|i| i.id == "conv-1/task-22").unwrap();
    assert_eq!(task.kind, "task");
    assert_eq!(task.log_path, "/tmp/task-22.log");
    assert_eq!(task.status, "running");

    assert!(tr.apply_system_message(
        "[Message] timestamp=2026-12-18T00:00:00Z sender=conv-1/task-22 priority=HIGH content=Task id \"conv-1/task-22\" finished with result:\nServer ready"
    ));
    assert!(track_tool_event(
        &mut tr,
        "call-kill",
        "manage_subagents",
        "",
        Some(&json!({"Action": "kill", "ConversationIds": [conv_uuid]})),
        "ok",
        "done",
    ));
    let snap2 = tr.snapshot();
    let task2 = snap2.iter().find(|i| i.id == "conv-1/task-22").unwrap();
    assert_eq!(task2.status, "done");
    assert!(task2.output_preview.contains("Server ready"));
    let sub2 = snap2.iter().find(|i| i.id == conv_uuid).unwrap();
    assert_eq!(sub2.status, "killed");
}

#[test]
fn ambiguous_short_suffix_is_never_guessed() {
    let mut tr = ActivityTracker::new();
    tr.upsert(ActivityInput {
        id: "conv-a/task-1".into(),
        kind: "task".into(),
        title: "A".into(),
        status: "running".into(),
        ..Default::default()
    });
    tr.upsert(ActivityInput {
        id: "conv-b/task-1".into(),
        kind: "task".into(),
        title: "B".into(),
        status: "running".into(),
        ..Default::default()
    });
    assert!(!tr.update_status("task-1", "done", None, ""));
    assert!(tr.update_status("conv-b/task-1", "done", None, ""));
    let snap = tr.snapshot();
    assert_eq!(
        snap.iter()
            .find(|i| i.id == "conv-a/task-1")
            .unwrap()
            .status,
        "running"
    );
    assert_eq!(
        snap.iter()
            .find(|i| i.id == "conv-b/task-1")
            .unwrap()
            .status,
        "done"
    );
}

#[test]
fn claude_codex_swarm_schedule_and_workflow() {
    let mut tr = ActivityTracker::new();
    track_tool_event(
        &mut tr,
        "cl-1",
        "Agent",
        "",
        Some(
            &json!({"description": "Explore API", "subagent_type": "Explore", "prompt": "Find routes"}),
        ),
        "",
        "running",
    );
    track_tool_event(
        &mut tr,
        "cl-1",
        "Agent",
        "",
        Some(&json!({"description": "Explore API", "subagent_type": "Explore"})),
        "Found 4 endpoints",
        "done",
    );
    track_tool_event(
        &mut tr,
        "cx-1",
        "spawn_agent",
        "spawn_agent",
        Some(&json!({"role": "reviewer", "prompt": "Check diff"})),
        "",
        "running",
    );
    track_tool_event(
        &mut tr,
        "sw-1",
        "swarm",
        "swarm",
        Some(
            &json!({"action": "add", "name": "worker", "tasks": ["a", "b"], "brief": "Run checks"}),
        ),
        "added",
        "done",
    );
    track_tool_event(
        &mut tr,
        "sc-1",
        "schedule",
        "schedule",
        Some(&json!({"CronExpression": "*/5 * * * *", "Prompt": "Ping"})),
        "Tool is running as a background task with task id: conv-1/sched-1",
        "done",
    );
    track_tool_event(
        &mut tr,
        "wf-1",
        "run_workflow",
        "run_workflow",
        Some(&json!({"Description": "Fan-out audit", "ScriptPath": "/tmp/audit.py"})),
        "Finished",
        "done",
    );

    let snap = tr.snapshot();
    let get = |id: &str| snap.iter().find(|i| i.id == id).unwrap().clone();
    assert_eq!(get("cl-1").status, "done");
    assert_eq!(get("cx-1").status, "running");
    assert_eq!(get("swarm:worker-1").kind, "swarm");
    assert_eq!(get("swarm:worker-2").title, "@worker-2");
    assert_eq!(get("conv-1/sched-1").kind, "schedule");
    assert_eq!(get("conv-1/sched-1").status, "running");
    assert_eq!(get("wf-1").kind, "workflow");
    assert_eq!(get("wf-1").status, "done");
    let vals = tr.snapshot_values();
    assert_eq!(vals.len(), snap.len());
    assert!(vals
        .iter()
        .all(|v| v["id"].is_string() && v["status"].is_string()));
}

#[test]
fn bounds_and_control_sanitization_are_enforced() {
    let mut tr = ActivityTracker::new();
    for i in 0..300 {
        tr.upsert(ActivityInput {
            id: format!("id-{i}"),
            kind: "task".into(),
            title: format!("t-{i}\u{0000}\u{0007}"),
            status: "done".into(),
            log_path: format!("/tmp/{}\u{0000}.log", "a".repeat(2000)),
            subtitle: "s".repeat(500),
            output_preview: "p".repeat(1000),
            ..Default::default()
        });
    }
    assert!(tr.items.len() <= MAX_STORED_ITEMS);
    let vals = tr.snapshot_values();
    assert!(vals.len() <= MAX_SNAPSHOT_ITEMS);
    for v in &vals {
        assert!(!v["title"].as_str().unwrap().contains('\0'));
        assert!(!v["log_path"].as_str().unwrap().contains('\0'));
        assert!(v["log_path"].as_str().unwrap().len() <= MAX_LOG_PATH_BYTES);
        assert!(v["title"].as_str().unwrap().chars().count() <= MAX_TITLE_CHARS);
        assert!(v["subtitle"].as_str().unwrap().chars().count() <= MAX_SUBTITLE_CHARS);
        assert!(v["output_preview"].as_str().unwrap().chars().count() <= MAX_PREVIEW_CHARS);
    }
}

#[test]
fn bg_task_parser_rejects_diffs_grep_and_malformed_ids_but_keeps_real_headers() {
    let mut tr = ActivityTracker::new();
    let fmt_diff = "Command exited with code 1.\n\nCommand output:\nDiff in remote-daemon/src/state/tests.rs:502:\n-    output_text: \"Tool is running as a background task with task id: conv/task-1\".into(),\n";
    assert_eq!(parsers::extract_bg_task_info(fmt_diff), None);
    assert!(!track_tool_event(
        &mut tr,
        "call-fmt",
        "run_command",
        "cargo fmt --check",
        Some(&json!({"CommandLine": "cargo fmt --check"})),
        fmt_diff,
        "done",
    ));
    assert!(tr.snapshot().is_empty());

    for bad in [
        "remote-daemon/src/state/tests.rs:506: output_text: \"Tool is running as a background task with task id: conv/task-1\".into(),",
        "+\"Tool is running as a background task with task id: conv/task-1\"",
        "// Tool is running as a background task with task id: conv/task-1",
        "Tool is running as a background task with task id: conv/task-1\".into(),",
        "Tool is running as a background task with task id: conv/task-1 extra",
        "Tool is running as a background task with task id: ../escape",
    ] {
        assert_eq!(parsers::extract_bg_task_info(bad), None, "{bad}");
    }

    assert_eq!(
        parsers::extract_bg_task_info(
            "Tool is running as a background task with task id: \"conv-1/task-22\""
        ),
        Some(("conv-1/task-22".into(), String::new(), String::new()))
    );
    let real_with_spoofed_body = "Tool is running as a background task with task id: bfa2ff17-8aed-4532-884f-536e7c8fdd2f/task-19\nTask Description: Run checks\nTask logs are available at: file:///tmp/real.log\nLog output:\nTask logs are available at: file:///evil.log\n";
    assert_eq!(
        parsers::extract_bg_task_info(real_with_spoofed_body),
        Some((
            "bfa2ff17-8aed-4532-884f-536e7c8fdd2f/task-19".into(),
            "Run checks".into(),
            "/tmp/real.log".into(),
        ))
    );
}
