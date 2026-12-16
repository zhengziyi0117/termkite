use super::adapters::{
    agy::parse as parse_agy_jsonl_full, claude::parse as parse_claude_jsonl_full,
    codex::parse as parse_codex_jsonl_full, cursor::parse as parse_cursor_jsonl_full,
};
use super::fallback::menu::{looks_like_shell_prompt_header, parse_interactive_prompt};
use super::session::{
    append_delta_window, resolve_transcript_locator, split_complete_lines_window,
    TranscriptLocator, TranscriptLocatorKind,
};
use super::*;

#[test]
fn parses_claude_jsonl_turns_and_context() {
    let sample = r#"
{"type":"user","cwd":"/repo","sessionId":"s-1","message":{"role":"user","content":"帮我检查一下 Cargo.toml"}}
{"type":"assistant","message":{"model":"claude-sonnet-4-6","usage":{"input_tokens":1200,"cache_read_input_tokens":38800,"output_tokens":320},"role":"assistant","content":[{"type":"thinking","thinking":"Checking manifest"},{"type":"tool_use","name":"Read","input":{"file_path":"Cargo.toml"}}]}}
{"type":"assistant","message":{"model":"claude-sonnet-4-6","usage":{"input_tokens":1500,"cache_read_input_tokens":38500,"output_tokens":180},"role":"assistant","content":[{"type":"text","text":"已经检查完毕，依赖正常。"}]}}
"#;
    let parsed = parse_claude_jsonl_full(sample);
    assert_eq!(parsed.messages.len(), 2);
    assert_eq!(parsed.messages[0].role, "user");
    assert_eq!(parsed.messages[1].tools[0].name, "Read");
    assert_eq!(parsed.context.model, "claude-sonnet-4-6");
    assert_eq!(parsed.context.context_tokens, 40_000);
    assert_eq!(parsed.context.context_percent, 20);
    assert_eq!(parsed.context.output_tokens, 500);
}

#[test]
fn parses_codex_jsonl_turns_and_context() {
    let sample = r#"
{"type":"turn_context","payload":{"model":"gpt-6.2-sol","approval_policy":"never","cwd":"/work"}}
{"type":"event_msg","payload":{"type":"token_count","info":{"model_context_window":200000,"last_token_usage":{"input_tokens":50000},"total_token_usage":{"output_tokens":900}}}}
{"type":"event_msg","payload":{"type":"user_message","message":"Run tests"}}
{"type":"response_item","payload":{"type":"function_call","name":"exec_command","arguments":"{\"cmd\":\"cargo test\"}"}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All 6 tests passed!"}}
"#;
    let parsed = parse_codex_jsonl_full(sample);
    assert_eq!(parsed.messages.len(), 2);
    assert_eq!(parsed.context.model, "gpt-6.2-sol");
    assert_eq!(parsed.context.permission_mode, "never");
    assert_eq!(parsed.context.context_tokens, 50_000);
    assert_eq!(parsed.context.context_percent, 25);
    assert_eq!(parsed.context.output_tokens, 900);
}

#[test]
fn parses_agy_jsonl_and_status_bar() {
    let sample = r#"
{"step_index":734,"source":"USER_EXPLICIT","type":"USER_INPUT","content":"<USER_REQUEST>\n我现在这个机器没有herdr core吗？\n</USER_REQUEST>\n<ADDITIONAL_METADATA>\nnow\n</ADDITIONAL_METADATA>"}
{"step_index":735,"source":"MODEL","type":"PLANNER_RESPONSE","model":"gemini-4-neon-high","input_tokens":2488,"cache_read_tokens":122643,"output_tokens":935,"thinking":"Inspecting host","tool_calls":[{"name":"run_command","args":{"CommandLine":"\"which herdr\"","toolSummary":"\"Check local herdr\""}}]}
{"step_index":736,"source":"MODEL","type":"GENERIC","status":"DONE","content":"Command exited with code 0.\n/usr/bin/herdr"}
{"step_index":737,"source":"MODEL","type":"PLANNER_RESPONSE","model":"gemini-4-neon-high","input_tokens":2500,"cache_read_tokens":123000,"output_tokens":400,"thinking":"Ready to answer","content":"查了一下，本机装的是 **herdr 0.9.5**。"}
"#;
    let mut parsed = parse_agy_jsonl_full(sample);
    enrich_context_from_status_bar(
        &mut parsed.context,
        "Gemini 4 Neon high · ~/RustProject · Context 12% used · (129k)",
        "agy",
    );
    assert_eq!(parsed.messages.len(), 2);
    assert_eq!(parsed.messages[1].tools[0].summary, "Check local herdr");
    assert!(parsed.messages[1].tools[0]
        .input_detail
        .contains("which herdr"));
    assert!(parsed.messages[1].tools[0]
        .output_detail
        .contains("/usr/bin/herdr"));
    assert_eq!(parsed.messages[1].tools[0].status, "done");
    assert_eq!(parsed.context.model, "gemini-4-neon-high");
    assert_eq!(parsed.context.context_tokens, 125_500);
    assert_eq!(parsed.context.context_percent, 12);
    assert_eq!(parsed.context.output_tokens, 1335);
}

#[test]
fn parses_tui_interactive_model_and_approval_menus() {
    let approval = "\
Do you want to run `cargo test`?
❯ 1. Yes, allow once
  2. Yes, allow for this session
  3. No, cancel
Use ↑/↓ to navigate, Enter to select, Esc to cancel";
    let prompt = parse_interactive_prompt(approval).expect("should detect approval menu");
    assert_eq!(prompt.title, "Do you want to run `cargo test`?");
    assert_eq!(prompt.selected_index, 0);
    assert_eq!(prompt.options.len(), 3);
    assert_eq!(prompt.options[0].number_key, "1");
    assert_eq!(prompt.options[1].label, "Yes, allow for this session");

    let model_menu = "\
Select model
  gemini-4-neon-high
❯ claude-opus-5-5-high
  claude-sonnet-5-5-high
Enter to confirm · Esc to cancel";
    let m_prompt = parse_interactive_prompt(model_menu).expect("should detect model menu");
    assert_eq!(m_prompt.selected_index, 1);
    assert_eq!(m_prompt.options.len(), 3);
    assert_eq!(m_prompt.options[1].label, "claude-opus-5-5-high");

    // Normal idle prompt bar must NOT false-trigger!
    let normal_idle = "\
● Done!
────────────────────────────────────────────────────────────
>
────────────────────────────────────────────────────────────
Gemini 4 Neon high · ~/RustProject · Context 12% used";
    assert!(parse_interactive_prompt(normal_idle).is_none());

    // Regression: fresh Agy startup screen with Starship zsh prompt + ASCII banner
    // MUST NEVER trigger an interactive selector menu (both with and without bottom prompt bar).
    let agy_startup_banner = "\
tester in 🌐 test-box in ~/RustProject
❯ agy --dangerously-skip-permissions

      ▄▀▀▄        Antigravity CLI 1.5.13
     ▀▀▀▀▀▀       dev@example.invalid (Google AI Ultra)
    ▀▀▀▀▀▀▀▀      Gemini 4 Neon (High)
   ▄▀▀    ▀▀▄     ~/RustProject
  ▄▀▀      ▀▀▄

⚠ Statusline Error
  ⎿  ⚠ Statusline error:
     command failed: exit status 127
────────────────────────────────────────────────────────────────────────────────
> Auto mode: edits & safe commands auto-approved (shift+tab to cycle)
────────────────────────────────────────────────────────────────────────────────";
    assert!(parse_interactive_prompt_for_status(agy_startup_banner, "idle").is_none());

    let agy_mid_startup = "\
tester in 🌐 test-box in ~/RustProject
❯ agy --dangerously-skip-permissions

      ▄▀▀▄        Antigravity CLI 1.5.13
     ▀▀▀▀▀▀       dev@example.invalid (Google AI Ultra)
    ▀▀▀▀▀▀▀▀      Gemini 4 Neon (High)
   ▄▀▀    ▀▀▄     ~/RustProject
  ▄▀▀      ▀▀▄";
    assert!(parse_interactive_prompt_for_status(agy_mid_startup, "idle").is_none());

    // Real Agy trust prompt MUST still be detected.
    let agy_trust = "\
Do you trust the contents of this project?
❯ Yes, I trust this folder
  No, exit
↑/↓ Navigate · enter Confirm";
    let trust = parse_interactive_prompt_for_status(agy_trust, "waiting")
        .expect("should detect real trust prompt");
    assert_eq!(trust.options.len(), 2);
    assert_eq!(trust.selected_index, 0);
    assert_eq!(trust.options[0].label, "Yes, I trust this folder");

    assert!(looks_like_shell_prompt_header("user@host:~/project$ "));
    assert!(looks_like_shell_prompt_header("[user@host project]$ "));
    assert!(looks_like_shell_prompt_header("tester@mini % "));
}

#[test]
fn structured_transcript_agent_classification_and_yolo_preservation() {
    assert!(is_structured_transcript_agent("agy"));
    assert!(is_structured_transcript_agent("Agy"));
    assert!(is_structured_transcript_agent("Antigravity"));
    assert!(is_structured_transcript_agent("Claude"));
    assert!(is_structured_transcript_agent("Codex"));
    assert!(!is_structured_transcript_agent(""));
    assert!(!is_structured_transcript_agent("shell"));

    let mut ctx = ChatContextInfo {
        permission_mode: detect_permission_mode_from_command("agy --dangerously-skip-permissions"),
        ..Default::default()
    };
    assert_eq!(ctx.permission_mode, "yolo");
    enrich_context_from_status_bar(
        &mut ctx,
        "> Auto mode: edits & safe commands auto-approved (shift+tab to cycle)",
        "agy",
    );
    assert_eq!(ctx.permission_mode, "yolo");
}

#[test]
fn detects_permission_modes_from_command() {
    assert_eq!(
        detect_permission_mode_from_command("agy --dangerously-skip-permissions"),
        "yolo"
    );
    assert_eq!(
        detect_permission_mode_from_command("codex --dangerously-bypass-approvals-and-sandbox"),
        "yolo"
    );
    assert_eq!(
        detect_permission_mode_from_command("claude --permission-mode plan"),
        "plan"
    );
    assert_eq!(
        detect_permission_mode_from_command("codex --full-auto"),
        "auto"
    );
    assert_eq!(
        detect_permission_mode_from_command("cursor-agent --yolo"),
        "yolo"
    );
    assert_eq!(
        detect_permission_mode_from_command("cursor-agent --auto-review"),
        "auto"
    );
    assert_eq!(
        detect_permission_mode_from_command("cursor-agent --plan"),
        "plan"
    );
}

#[test]
fn strict_transcript_binding_never_guesses_global_latest() {
    let mut codex_unbound = HerdrItem {
        id: "p1".into(),
        name: "codex".into(),
        title: "Codex".into(),
        summary: String::new(),
        workspace: "A".into(),
        command: "codex".into(),
        cwd: "/work/project-a".into(),
        pid: None,
        is_agent: true,
        agent_kind: "Codex".into(),
        status: "idle".into(),
        status_message: String::new(),
        progress: None,
        exit_code: None,
        created_ms: 0,
        labels: Default::default(),
        has_explicit_title: false,
    };
    // Without explicit session id or path, Codex & Agy must NOT guess globally newest log.
    assert_eq!(resolve_transcript_locator(&codex_unbound), None);

    let agy_unbound = HerdrItem {
        agent_kind: "Agy".into(),
        ..codex_unbound.clone()
    };
    assert_eq!(resolve_transcript_locator(&agy_unbound), None);

    // Even an explicit path cannot identify the format of a custom agent.
    for kind in ["ExampleCli", "Pi", "Gemini"] {
        let mut other = codex_unbound.clone();
        other.agent_kind = kind.into();
        other
            .labels
            .insert("herdr.transcript.kind".into(), "path".into());
        other.labels.insert(
            "herdr.transcript.value".into(),
            "/demo/example.jsonl".into(),
        );
        assert!(resolve_transcript_locator(&other).is_none());
    }
    // With explicit session id, Codex binds strictly to that id.
    codex_unbound
        .labels
        .insert("herdr.transcript.kind".into(), "id".into());
    for invalid in ["*", ".", "..", "../wrong", "a/b", "a'b", "a|b"] {
        codex_unbound
            .labels
            .insert("herdr.transcript.value".into(), invalid.into());
        assert!(resolve_transcript_locator(&codex_unbound).is_none());
    }
    codex_unbound
        .labels
        .insert("herdr.transcript.value".into(), "sess-a".into());
    assert_eq!(
        resolve_transcript_locator(&codex_unbound),
        Some(TranscriptLocator {
            agent: Agent::Codex,
            kind: TranscriptLocatorKind::SessionId("sess-a".into()),
        })
    );
}

#[test]
fn codex_deduplicates_both_event_orders_and_preserves_repeated_user_prompts() {
    // Case 1: response_item FIRST, then event_msg (regression case from v3.8 review)
    let reverse_order = r#"
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Check status"}]}}
{"type":"event_msg","payload":{"type":"user_message","message":"Check status"}}
{"type":"response_item","payload":{"type":"message","role":"assistant","content":[{"type":"output_text","text":"All green!"}]}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All green!"}}
"#;
    let p1 = parse_codex_jsonl_full(reverse_order);
    assert_eq!(p1.messages.len(), 2);
    assert_eq!(p1.messages[0].role, "user");
    assert_eq!(p1.messages[0].text, "Check status");
    assert_eq!(p1.messages[1].role, "assistant");
    assert_eq!(p1.messages[1].text, "All green!");

    // Case 2: event_msg FIRST, then response_item
    let normal_order = r#"
{"type":"event_msg","payload":{"type":"user_message","message":"Check status"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Check status"}]}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All green!"}}
{"type":"response_item","payload":{"type":"message","role":"assistant","content":[{"type":"output_text","text":"All green!"}]}}
"#;
    let p2 = parse_codex_jsonl_full(normal_order);
    assert_eq!(p2.messages.len(), 2);
    assert_eq!(p2.messages[0].text, "Check status");
    assert_eq!(p2.messages[1].text, "All green!");

    // Case 3: User intentionally sends the exact same prompt twice in a row -> keep BOTH!
    let repeated_user = r#"
{"type":"event_msg","payload":{"type":"user_message","message":"ping"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"ping"}]}}
{"type":"event_msg","payload":{"type":"user_message","message":"ping"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"ping"}]}}
"#;
    let p3 = parse_codex_jsonl_full(repeated_user);
    assert_eq!(p3.messages.len(), 2);
    assert_eq!(p3.messages[0].role, "user");
    assert_eq!(p3.messages[1].role, "user");
    assert_eq!(p3.messages[0].text, "ping");
    assert_eq!(p3.messages[1].text, "ping");
}

#[test]
fn incremental_delta_handles_partial_trailing_jsonl_line() {
    let chunk1 = "{\"type\":\"event_msg\",\"payload\":{\"type\":\"user_message\",\"message\":\"hi\"}}\n{\"type\":\"event_msg\",\"payload\":{\"type\":\"agent_mes";
    let (win1, partial1) = split_complete_lines_window(chunk1, 400_000);
    assert_eq!(parse_codex_jsonl_full(&win1).messages.len(), 1);
    assert!(!partial1.is_empty());

    let chunk2 = "sage\",\"message\":\"hello!\"}}\n";
    let (win2, partial2) = append_delta_window(&win1, &partial1, chunk2, 400_000);
    assert!(partial2.is_empty());
    let parsed = parse_codex_jsonl_full(&win2);
    assert_eq!(parsed.messages.len(), 2);
    assert_eq!(parsed.messages[1].text, "hello!");
}

#[test]
fn tracks_subagents_and_background_tasks_across_harnesses() {
    // 1. Agy background task + subagent + SYSTEM_MESSAGE completion
    let agy_raw = r#"
{"type":"USER_INPUT","content":"Build and inspect"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T09:50:00Z","content":"Launching...","tool_calls":[{"name":"run_command","arguments":{"CommandLine":"gh run watch","toolSummary":"Watch CI build"}},{"name":"invoke_subagent","arguments":{"TypeName":"research","Role":"Codebase Researcher","Prompt":"Survey UI components"}}]}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T09:50:05Z","content":"Tool is running as a background task with task id: conv-1/task-204\nTask Description: gh run watch\nTask logs are available at: file:///tmp/task-204.log"}
{"type":"GENERIC","status":"DONE","created_at":"2026-12-14T09:50:06Z","content":"Launched subagent conversationId=12345678-1234-1234-1234-1234567890ab"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T09:53:00Z","content":"<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-14T09:53:00Z sender=conv-1/task-204 priority=MESSAGE_PRIORITY_HIGH content=Task id \"conv-1/task-204\" finished with result:\nCommand exited with code 0.\nAll green!\n</SYSTEM_MESSAGE>"}
"#;
    let parsed = parse_agy_jsonl_full(agy_raw);
    assert_eq!(parsed.activities.len(), 2);
    // Running subagent sorts first ahead of completed background task!
    assert_eq!(parsed.activities[0].kind, "subagent");
    assert_eq!(parsed.activities[0].status, "running");
    assert_eq!(
        parsed.activities[0].id,
        "12345678-1234-1234-1234-1234567890ab"
    );
    assert_eq!(parsed.activities[0].title, "Codebase Researcher");
    assert_eq!(parsed.activities[1].kind, "task");
    assert_eq!(parsed.activities[1].status, "done");
    assert_eq!(parsed.activities[1].log_path, "/tmp/task-204.log");
    assert!(parsed.activities[1].output_preview.contains("All green!"));

    // 2. Claude Code Agent + background Bash
    let claude_raw = r#"
{"type":"assistant","timestamp":"2026-12-14T09:55:00Z","message":{"role":"assistant","content":[{"type":"tool_use","id":"tu_1","name":"Agent","input":{"description":"Explore API","subagent_type":"Explore","prompt":"Find routes"}},{"type":"tool_use","id":"tu_2","name":"Bash","input":{"description":"Run dev server","command":"npm run dev","run_in_background":true}}]}}
{"type":"user","timestamp":"2026-12-14T09:55:20Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"tu_1","content":"Found 12 routes"}]}}
"#;
    let claude_parsed = parse_claude_jsonl_full(claude_raw);
    assert_eq!(claude_parsed.activities.len(), 2);
    assert_eq!(claude_parsed.activities[0].kind, "task");
    assert_eq!(claude_parsed.activities[0].status, "running");
    assert_eq!(claude_parsed.activities[1].kind, "subagent");
    assert_eq!(claude_parsed.activities[1].status, "done");
    assert_eq!(claude_parsed.activities[1].title, "Explore API");
}

#[test]
fn parses_agy_compaction_checkpoint_and_updates_context_immediately() {
    // Phase 1: /compact sent, CHECKPOINT not written yet -> compacting = true
    let pending_raw = r#"
{"type":"PLANNER_RESPONSE","model":"gemini-4-neon-high","input_tokens":5000,"cache_read_tokens":305000,"output_tokens":400,"content":"Done"}
{"type":"USER_INPUT","content":"<USER_REQUEST>\n/compact\n</USER_REQUEST>"}
"#;
    let pending = parse_agy_jsonl_full(pending_raw);
    assert!(pending.compacting);
    assert!(!pending.compacted_freshly);
    assert_eq!(pending.context.context_percent, 31);

    // Phase 2: CHECKPOINT DONE written -> context drops immediately and summary message emitted
    let done_raw = format!(
        "{pending_raw}{}\n",
        r##"{"type":"CHECKPOINT","status":"DONE","input_tokens":312109,"output_tokens":4729,"content":"# Resuming from a compaction"}"##
    );
    let done = parse_agy_jsonl_full(&done_raw);
    assert!(!done.compacting);
    assert!(done.compacted_freshly);
    assert_eq!(done.context.context_tokens, 4729);
    assert_eq!(done.context.context_percent, 1);
    assert!(done.messages.last().unwrap().text.contains("上下文已压缩"));
}

#[test]
fn ignores_completed_file_reads_mentioning_bg_task_id_and_marks_canceled_tasks_killed() {
    let raw = r#"
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T10:50:00Z","tool_calls":[{"name":"read_file","arguments":{"Path":"/tmp/test.rs"}},{"name":"run_command","arguments":{"CommandLine":"gh run watch","toolSummary":"Watch CI"}}]}
{"type":"GENERIC","status":"DONE","created_at":"2026-12-14T10:50:01Z","content":"example: Tool is running as a background task with task id: fake/task-999\nTask Description: test"}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T10:50:02Z","content":"Tool is running as a background task with task id: conv-1/task-2841\nTask Description: gh run watch"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T10:52:00Z","content":"<SYSTEM_MESSAGE>\n[Message] sender=conv-1/task-2841 content=Task id \"conv-1/task-2841\" was canceled with result:\nTool execution was canceled\n</SYSTEM_MESSAGE>"}
"#;
    let parsed = parse_agy_jsonl_full(raw);
    assert_eq!(parsed.activities.len(), 1);
    assert_eq!(parsed.activities[0].id, "conv-1/task-2841");
    assert_eq!(parsed.activities[0].status, "killed");
}

#[test]
fn agy_checkpoint_includes_cache_read_tokens_in_compact_summary() {
    let raw = r##"
{"type":"USER_INPUT","content":"<USER_REQUEST>\n/compact\n</USER_REQUEST>"}
{"type":"CHECKPOINT","status":"DONE","input_tokens":2519,"cache_read_tokens":327426,"output_tokens":5220,"content":"# Resuming from a compaction"}
"##;
    let parsed = parse_agy_jsonl_full(raw);
    let msg = parsed.messages.last().expect("checkpoint summary message");
    assert_eq!(msg.text, "✦ 上下文已压缩（329.9K → 5.2K）");
    assert_eq!(parsed.context.context_tokens, 5220);
    assert_eq!(parsed.context.context_percent, 1);
}

#[test]
fn tail_compacting_detects_active_and_ignores_completed_lines() {
    assert!(tail_indicates_compacting(
        "line 1\nCompacting conversation...\n"
    ));
    assert!(tail_indicates_compacting("正在压缩上下文…\n"));
    assert!(!tail_indicates_compacting("Compacting complete.\n> "));
    assert!(!tail_indicates_compacting(
        "✦ 上下文已压缩（329.9K → 5.2K）\n"
    ));
    assert!(!tail_indicates_compacting("上下文压缩完成\n"));
}

#[test]
fn rebinds_schedule_and_workflow_placeholder_ids_when_backgrounded() {
    let raw = r#"
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T11:53:30Z","tool_calls":[{"name":"schedule","arguments":{"DurationSeconds":10,"Prompt":"Check CI runs"}},{"name":"run_workflow","arguments":{"Description":"Batch audit"}}]}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T11:53:30Z","content":"Tool is running as a background task with task id: conv-1/task-207\nTask Description: Timer: 10s, Prompt: Check CI runs\nTask logs are available at: file:///tmp/task-207.log"}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T11:53:31Z","content":"Tool is running as a background task with task id: conv-1/task-208\nTask Description: Batch audit\nTask logs are available at: file:///tmp/task-208.log"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T11:53:40Z","content":"<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-14T11:53:40Z sender=conv-1/task-207 priority=HIGH content=Check CI runs\n</SYSTEM_MESSAGE>"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T11:53:45Z","content":"<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-14T11:53:45Z sender=conv-1/task-208 priority=NORMAL content=Task id \"conv-1/task-208\" finished with result:\nAudit complete\n</SYSTEM_MESSAGE>"}
"#;
    let parsed = parse_agy_jsonl_full(raw);
    assert_eq!(parsed.activities.len(), 2);
    assert!(parsed.activities.iter().all(|a| a.status == "done"));
    let sched = parsed
        .activities
        .iter()
        .find(|a| a.id == "conv-1/task-207")
        .expect("schedule rebound to task-207");
    assert_eq!(sched.kind, "schedule");
    assert_eq!(sched.title, "定时 10s");
    assert_eq!(sched.log_path, "/tmp/task-207.log");

    let wf = parsed
        .activities
        .iter()
        .find(|a| a.id == "conv-1/task-208")
        .expect("workflow rebound to task-208");
    assert_eq!(wf.kind, "workflow");
    assert_eq!(wf.title, "Batch audit");
}

#[test]
fn marks_failed_schedule_call_as_error_without_orphan_running_entry() {
    let raw = r#"
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T11:55:00Z","tool_calls":[{"name":"schedule","arguments":{"DurationSeconds":10,"Prompt":"Bad timer"}}]}
{"type":"GENERIC","status":"ERROR","created_at":"2026-12-14T11:55:00Z","content":"Invalid schedule arguments"}
"#;
    let parsed = parse_agy_jsonl_full(raw);
    assert_eq!(parsed.activities.len(), 1);
    assert_eq!(parsed.activities[0].status, "error");
}

#[test]
fn status_bar_orchestrator_overrides_raw_executor_model() {
    let mut ctx = ChatContextInfo {
        model: "gemini-4-hydrogen-high".to_owned(),
        ..Default::default()
    };
    enrich_context_from_status_bar(
        &mut ctx,
        "Orchestrator (Gemini 4 Neon) · ~/RustProject/termkite · Context 18% used\n",
        "agy",
    );
    assert_eq!(ctx.model, "Orchestrator (Gemini 4 Neon)");
    assert_eq!(ctx.context_percent, 18);
}

#[test]
fn parses_cursor_jsonl_turns_and_tools() {
    let raw = r#"
{"role":"user","message":{"content":[{"type":"text","text":"<timestamp>2026-12-15 09:00</timestamp>\n<user_query>\nCheck build status\n</user_query>"}]}}
{"role":"assistant","message":{"content":[{"type":"text","text":"Checking now."},{"type":"tool_use","id":"tu1","name":"Shell","input":{"command":"cargo test"}}]}}
{"role":"assistant","message":{"content":[{"type":"text","text":"All tests passed."}]}}
"#;
    let parsed = parse_cursor_jsonl_full(raw);
    assert!(is_structured_transcript_agent("Cursor"));
    assert_eq!(parsed.messages.len(), 2);
    assert_eq!(parsed.messages[0].role, "user");
    assert_eq!(parsed.messages[0].text, "Check build status");
    assert_eq!(parsed.messages[1].role, "assistant");
    assert_eq!(parsed.messages[1].tools.len(), 1);
    assert_eq!(parsed.messages[1].tools[0].name, "Shell");
    assert!(parsed.messages[1].text.contains("Checking now."));
    assert!(parsed.messages[1].text.contains("All tests passed."));
}

#[test]
fn cursor_transcript_reports_context_percent_from_usage() {
    let raw = r#"
{"role":"assistant","message":{"model":"grok-4.7[context=256k,effort=high]","usage":{"input_tokens":25600,"cache_read_input_tokens":0,"output_tokens":100},"content":[{"type":"text","text":"done"}]}}
"#;
    let parsed = parse_cursor_jsonl_full(raw);
    assert_eq!(parsed.context.context_tokens, 25600);
    assert_eq!(parsed.context.context_window, 256_000);
    assert_eq!(parsed.context.context_percent, 10);
}

#[test]
fn resolves_cursor_transcript_locator_strictly() {
    let mut cursor_item = HerdrItem {
        id: "p9".into(),
        name: "cursor".into(),
        title: "Cursor".into(),
        summary: String::new(),
        workspace: "A".into(),
        command: "cursor-agent".into(),
        cwd: "/work/project-a".into(),
        pid: None,
        is_agent: true,
        agent_kind: "Cursor".into(),
        status: "idle".into(),
        status_message: String::new(),
        progress: None,
        exit_code: None,
        created_ms: 0,
        labels: Default::default(),
        has_explicit_title: false,
    };
    assert_eq!(resolve_transcript_locator(&cursor_item), None);

    cursor_item
        .labels
        .insert("herdr.transcript.kind".into(), "id".into());
    cursor_item
        .labels
        .insert("herdr.transcript.value".into(), "cur-uuid-123".into());
    assert_eq!(
        resolve_transcript_locator(&cursor_item),
        Some(TranscriptLocator {
            agent: Agent::Cursor,
            kind: TranscriptLocatorKind::SessionId("cur-uuid-123".into()),
        })
    );
}

#[test]
fn agy_orchestrator_ignores_internal_worker_model_during_execution() {
    let raw = r#"
{"type":"USER_INPUT","created_at":"2026-12-15T01:00:00Z","content":"<USER_REQUEST>\nFix UI\n</USER_REQUEST>\n<USER_SETTINGS_CHANGE>\nThe user changed setting `Model Selection` from None to Orchestrator (Neon). No need to comment on this change.\n</USER_SETTINGS_CHANGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:05Z","model":"gemini-pro-orchestrator-neon","input_tokens":1000,"cache_read_tokens":2000,"output_tokens":200,"content":"Plan ready."}
{"type":"SYSTEM_MESSAGE","created_at":"2026-12-15T01:00:10Z","content":"<SYSTEM_MESSAGE>\nPlan mode is off: this turn runs on the execution model.\n</SYSTEM_MESSAGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:15Z","model":"gemini-flash-worker-agy","input_tokens":1500,"cache_read_tokens":2500,"output_tokens":180,"content":"Executed edits."}
"#;
    let parsed = parse_agy_jsonl_full(raw);
    assert_eq!(parsed.context.model, "gemini-pro-orchestrator-neon");
    assert!(
        !parsed
            .context
            .available_models
            .iter()
            .any(|m| m.contains("worker")),
        "internal worker model should never enter available_models: {:?}",
        parsed.context.available_models
    );
}

#[test]
fn agy_plan_execution_preserves_selected_model_and_parses_dotted_settings_model() {
    let raw = r#"
{"type":"USER_INPUT","created_at":"2026-12-15T01:00:00Z","content":"<USER_REQUEST>\nPlan work\n</USER_REQUEST>\n<USER_SETTINGS_CHANGE>\nThe user changed setting `Model Selection` from None to Claude Opus 5.5 (High). No need to comment on this change.\n</USER_SETTINGS_CHANGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:05Z","model":"gemini-4-neon-high","input_tokens":1000,"cache_read_tokens":2000,"output_tokens":200,"content":"Planning."}
{"type":"SYSTEM_MESSAGE","created_at":"2026-12-15T01:00:10Z","content":"<SYSTEM_MESSAGE>\nPlan mode is off: this turn runs on the execution model.\n</SYSTEM_MESSAGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:15Z","model":"gemini-4-hydrogen-high","input_tokens":1500,"cache_read_tokens":2500,"output_tokens":180,"content":"Executed step."}
"#;
    let execution_parsed = parse_agy_jsonl_full(raw);
    assert_eq!(execution_parsed.context.model, "gemini-4-neon-high");

    let with_settings_change = format!(
        "{raw}\n{}",
        r#"{"type":"USER_INPUT","created_at":"2026-12-15T01:01:00Z","content":"<USER_REQUEST>\nNext task\n</USER_REQUEST>\n<USER_SETTINGS_CHANGE>\nThe user changed setting `Model Selection` from Gemini 4 Neon (High) to Claude Opus 5.5 (High). No need to comment on this change.\n</USER_SETTINGS_CHANGE>"}"#
    );
    let updated_parsed = parse_agy_jsonl_full(&with_settings_change);
    assert_eq!(updated_parsed.context.model, "Claude Opus 5.5 (High)");
}

#[test]
fn telemetry_computes_pure_llm_tokens_and_tps_across_harnesses() {
    // 1. Agy: measures PLANNER_RESPONSE -> GENERIC tool step (ignores user gap & sub-2s final step)
    let agy_raw = r#"
{"type":"USER_INPUT","created_at":"2026-12-15T16:57:08Z","content":"<USER_REQUEST>\nInspect\n</USER_REQUEST>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T16:57:08Z","model":"gemini-4-neon-high","input_tokens":4000,"cache_read_tokens":300000,"output_tokens":1600,"tool_calls":[{"name":"run_command","id":"t1","args":{"CommandLine":"ls"}}]}
{"type":"GENERIC","created_at":"2026-12-15T16:57:24Z","tool_call_id":"t1","content":"ok","exit_code":0}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T16:57:25Z","model":"gemini-4-neon-high","input_tokens":4500,"cache_read_tokens":304000,"output_tokens":200,"content":"Done."}
{"type":"USER_INPUT","created_at":"2026-12-15T17:10:00Z","content":"<USER_REQUEST>\nLater\n</USER_REQUEST>"}
"#;
    let agy = parse_agy_jsonl_full(agy_raw);
    assert_eq!(agy.context.total_input_tokens, 8500);
    assert_eq!(agy.context.cache_read_tokens, 604000);
    assert_eq!(agy.context.output_tokens, 1800);
    assert_eq!(agy.context.avg_tokens_per_second, 100.0);
    assert_eq!(agy.messages[1].input_tokens, 8500);
    assert_eq!(agy.messages[1].output_tokens, 1800);
    assert_eq!(agy.messages[1].duration_ms, 16000);
    assert_eq!(agy.messages[1].tokens_per_second, 100.0);

    // 2. Claude: deduplicates multi-block message.id usage, computes ms TPS, parses cost-state
    let claude_raw = r#"
{"type":"user","timestamp":"2026-12-15T10:00:00.000Z","message":{"role":"user","content":"Check"}}
{"type":"assistant","timestamp":"2026-12-15T10:00:02.500Z","message":{"id":"msg_1","model":"claude-sonnet-4-6","usage":{"input_tokens":10,"cache_read_input_tokens":50000,"output_tokens":250},"role":"assistant","content":[{"type":"thinking","thinking":"Plan"}]}}
{"type":"assistant","timestamp":"2026-12-15T10:00:02.500Z","message":{"id":"msg_1","model":"claude-sonnet-4-6","usage":{"input_tokens":10,"cache_read_input_tokens":50000,"output_tokens":250},"role":"assistant","content":[{"type":"text","text":"All good."}]}}
{"type":"cost-state","totalAPIDuration":2500,"totalCostUSD":0.42}
"#;
    let claude = parse_claude_jsonl_full(claude_raw);
    assert_eq!(claude.context.total_input_tokens, 10);
    assert_eq!(claude.context.cache_read_tokens, 50000);
    assert_eq!(claude.context.output_tokens, 250);
    assert!((claude.context.total_cost_usd - 0.42).abs() < 1e-6);
    assert_eq!(claude.context.avg_tokens_per_second, 100.0);
    assert_eq!(claude.messages[1].output_tokens, 250);
    assert_eq!(claude.messages[1].tokens_per_second, 100.0);

    // 3. Codex: token_usage_record computes step TPS & avoids double-counting token_count
    let codex_raw = r#"
{"type":"event_msg","timestamp":"2026-12-15T02:05:00.000Z","payload":{"type":"user_message","message":"Run test"}}
{"type":"response_item","timestamp":"2026-12-15T02:05:04.000Z","payload":{"type":"message","role":"assistant","content":[{"type":"output_text","text":"Running."}]}}
{"type":"token_usage_record","timestamp":"2026-12-15T02:05:04.000Z","payload":{"usage":{"input_tokens":10000,"cached_input_tokens":9500,"output_tokens":400}}}
{"type":"event_msg","timestamp":"2026-12-15T02:05:04.100Z","payload":{"type":"token_count","info":{"model_context_window":272000,"last_token_usage":{"input_tokens":10000},"total_token_usage":{"input_tokens":10000,"cached_input_tokens":9500,"output_tokens":400}}}}
"#;
    let codex = parse_codex_jsonl_full(codex_raw);
    assert_eq!(codex.context.total_input_tokens, 500);
    assert_eq!(codex.context.cache_read_tokens, 9500);
    assert_eq!(codex.context.output_tokens, 400);
    assert_eq!(codex.context.avg_tokens_per_second, 100.0);
    assert_eq!(codex.messages[1].output_tokens, 400);
    assert_eq!(codex.messages[1].tokens_per_second, 100.0);

    // 4. Cursor: tracks tokens without fabricating TPS
    let cursor_raw = r#"
{"role":"user","message":{"content":[{"type":"text","text":"Hi"}]}}
{"role":"assistant","message":{"model":"claude-sonnet-5","usage":{"input_tokens":120,"cache_read_input_tokens":8000,"output_tokens":340},"content":[{"type":"text","text":"Hello"}]}}
"#;
    let cursor = parse_cursor_jsonl_full(cursor_raw);
    assert_eq!(cursor.context.total_input_tokens, 120);
    assert_eq!(cursor.context.cache_read_tokens, 8000);
    assert_eq!(cursor.context.output_tokens, 340);
    assert_eq!(cursor.context.avg_tokens_per_second, 0.0);
    assert_eq!(cursor.messages[1].output_tokens, 340);
    assert_eq!(cursor.messages[1].tokens_per_second, 0.0);
}
