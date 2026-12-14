use std::time::Duration;

use russh::client::Handle;
use serde::Serialize;
use serde_json::Value;

use crate::herdr::{shell_quote, HerdrProbeResult};
use crate::herdr_client::{self, HerdrItem};
use crate::ssh::{exec_on_handle, ClientHandler};

#[derive(Debug, Clone, Serialize)]
pub struct ChatToolCall {
    pub name: String,
    pub summary: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct ChatMessage {
    pub id: String,
    /// "user" | "assistant" | "system"
    pub role: String,
    pub text: String,
    pub thinking: String,
    pub tools: Vec<ChatToolCall>,
}

#[derive(Debug, Clone, Serialize)]
pub struct HerdrChatSnapshot {
    pub target_id: String,
    /// "claude_jsonl" | "codex_jsonl" | "terminal_parsed"
    pub source: String,
    pub agent_kind: String,
    pub status: String,
    pub status_message: String,
    pub messages: Vec<ChatMessage>,
    pub raw_tail: String,
}

pub async fn fetch_chat_snapshot(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
) -> Result<HerdrChatSnapshot, String> {
    let item = herdr_client::get_item(handle, probe, target_id)
        .await
        .ok()
        .flatten();
    let raw_tail = herdr_client::read_output(handle, probe, target_id, 200)
        .await
        .map(|o| o.plain_text)
        .unwrap_or_default();

    let agent_kind = item
        .as_ref()
        .map(|i| i.agent_kind.clone())
        .unwrap_or_default();
    let status = item
        .as_ref()
        .map(|i| i.status.clone())
        .unwrap_or_else(|| "idle".to_owned());
    let status_message = item
        .as_ref()
        .map(|i| i.status_message.clone())
        .unwrap_or_default();

    // 1. Try reading authentic structured JSONL transcript (Claude Code / Codex) from remote host.
    if let Some(ref info) = item {
        if let Some((source, messages)) = try_read_jsonl_transcript(handle, info).await {
            if !messages.is_empty() {
                return Ok(HerdrChatSnapshot {
                    target_id: target_id.to_owned(),
                    source,
                    agent_kind,
                    status,
                    status_message,
                    messages,
                    raw_tail,
                });
            }
        }
    }

    // 2. Fallback: smart conversation parser from `hc terminal.read` so EVERY agent works out of the box!
    let messages = parse_terminal_into_chat(&raw_tail);
    Ok(HerdrChatSnapshot {
        target_id: target_id.to_owned(),
        source: "terminal_parsed".to_owned(),
        agent_kind,
        status,
        status_message,
        messages,
        raw_tail,
    })
}

async fn try_read_jsonl_transcript(
    handle: &Handle<ClientHandler>,
    item: &HerdrItem,
) -> Option<(String, Vec<ChatMessage>)> {
    let lower_agent = item.agent_kind.to_ascii_lowercase();
    let explicit_kind = item
        .labels
        .get("herdr.transcript.kind")
        .or_else(|| item.labels.get("whip.transcript.kind"))
        .map(String::as_str);
    let explicit_val = item
        .labels
        .get("herdr.transcript.value")
        .or_else(|| item.labels.get("whip.transcript.value"))
        .map(String::as_str);

    // Explicit transcript path label wins immediately.
    if explicit_kind == Some("path") {
        if let Some(path) = explicit_val {
            let cmd = format!("tail -c 400000 {} 2>/dev/null", shell_quote(path));
            if let Ok(raw) = exec_on_handle(handle, &cmd, Duration::from_secs(5)).await {
                if lower_agent.contains("codex") {
                    return Some(("codex_jsonl".to_owned(), parse_codex_jsonl(&raw)));
                }
                if lower_agent == "agy" || lower_agent.contains("antigravity") {
                    return Some(("agy_jsonl".to_owned(), parse_agy_jsonl(&raw)));
                }
                return Some(("claude_jsonl".to_owned(), parse_claude_jsonl(&raw)));
            }
        }
    }

    if lower_agent == "agy" || lower_agent.contains("antigravity") {
        let session_id = if explicit_kind == Some("id") {
            explicit_val.unwrap_or_default()
        } else {
            ""
        };
        let script = if !session_id.is_empty() {
            format!(
                "f=\"$HOME/.gemini/antigravity-cli/brain/{id}/.system_generated/logs/transcript.jsonl\"; \
                 [ -r \"$f\" ] && tail -c 400000 \"$f\"",
                id = session_id.replace('\'', "").replace('/', "")
            )
        } else {
            "f=$(ls -t \"$HOME/.gemini/antigravity-cli/brain\"/*/.system_generated/logs/transcript.jsonl 2>/dev/null | head -n 1); \
             [ -r \"$f\" ] && tail -c 400000 \"$f\"".to_owned()
        };
        if let Ok(raw) = exec_on_handle(handle, &format!("/bin/sh -c {}", shell_quote(&script)), Duration::from_secs(5)).await {
            let msgs = parse_agy_jsonl(&raw);
            if !msgs.is_empty() {
                return Some(("agy_jsonl".to_owned(), msgs));
            }
        }
    } else if lower_agent.contains("claude") {
        let encoded_cwd = encode_claude_project_dir(&item.cwd);
        let session_id = if explicit_kind == Some("id") {
            explicit_val.unwrap_or_default()
        } else {
            ""
        };
        let script = if !session_id.is_empty() {
            format!(
                "f=$(find \"$HOME/.claude/projects\" -maxdepth 3 -name {}.jsonl 2>/dev/null | head -n 1); [ -r \"$f\" ] && tail -c 400000 \"$f\"",
                shell_quote(session_id)
            )
        } else {
            format!(
                "dir=\"$HOME/.claude/projects/{enc}\"; \
                 f=$(ls -t \"$dir\"/*.jsonl 2>/dev/null | head -n 1); \
                 if [ -z \"$f\" ]; then f=$(ls -t \"$HOME/.claude/projects\"/*/*.jsonl 2>/dev/null | head -n 1); fi; \
                 [ -r \"$f\" ] && tail -c 400000 \"$f\"",
                enc = encoded_cwd
            )
        };
        if let Ok(raw) = exec_on_handle(handle, &format!("/bin/sh -c {}", shell_quote(&script)), Duration::from_secs(5)).await {
            let msgs = parse_claude_jsonl(&raw);
            if !msgs.is_empty() {
                return Some(("claude_jsonl".to_owned(), msgs));
            }
        }
    } else if lower_agent.contains("codex") {
        let session_id = if explicit_kind == Some("id") {
            explicit_val.unwrap_or_default()
        } else {
            ""
        };
        let script = if !session_id.is_empty() {
            format!(
                "f=$(find \"$HOME/.codex/sessions\" -type f -name '*{}*.jsonl' 2>/dev/null | head -n 1); [ -r \"$f\" ] && tail -c 400000 \"$f\"",
                session_id.replace('\'', "")
            )
        } else {
            "f=$(find \"$HOME/.codex/sessions\" -type f -name '*.jsonl' -printf '%T@ %p\n' 2>/dev/null | sort -rn | head -n 1 | cut -d' ' -f2-); \
             if [ -z \"$f\" ]; then f=$(ls -t \"$HOME/.codex/sessions\"/*/*/*/*.jsonl 2>/dev/null | head -n 1); fi; \
             [ -r \"$f\" ] && tail -c 400000 \"$f\"".to_owned()
        };
        if let Ok(raw) = exec_on_handle(handle, &format!("/bin/sh -c {}", shell_quote(&script)), Duration::from_secs(5)).await {
            let msgs = parse_codex_jsonl(&raw);
            if !msgs.is_empty() {
                return Some(("codex_jsonl".to_owned(), msgs));
            }
        }
    }

    None
}

fn encode_claude_project_dir(cwd: &str) -> String {
    cwd.chars()
        .map(|c| if c == '/' || c == '_' || c == ' ' { '-' } else { c })
        .collect()
}

pub fn parse_claude_jsonl(raw: &str) -> Vec<ChatMessage> {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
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
        let role = msg_obj
            .get("role")
            .and_then(Value::as_str)
            .unwrap_or(rec_type);
        let Some(content) = msg_obj.get("content") else {
            continue;
        };

        let mut text_parts = Vec::new();
        let mut thinking_parts = Vec::new();
        let mut tools = Vec::new();

        match content {
            Value::String(s) => {
                let cleaned = clean_user_wrapper(s);
                if !cleaned.is_empty() {
                    text_parts.push(cleaned);
                }
            }
            Value::Array(arr) => {
                for block in arr {
                    let btype = block.get("type").and_then(Value::as_str).unwrap_or_default();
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
                            let name = block
                                .get("name")
                                .and_then(Value::as_str)
                                .unwrap_or("Tool")
                                .to_owned();
                            let summary = summarize_tool_input(block.get("input"));
                            tools.push(ChatToolCall { name, summary });
                        }
                        _ => {}
                    }
                }
            }
            _ => {}
        }

        let text = text_parts.join("\n\n").trim().to_owned();
        let thinking = thinking_parts.join("\n").trim().to_owned();
        if text.is_empty() && thinking.is_empty() && tools.is_empty() {
            continue;
        }

        // Merge consecutive assistant chunks into a single ChatGPT-like turn.
        if role == "assistant" {
            if let Some(last) = out.last_mut().filter(|m| m.role == "assistant") {
                if !thinking.is_empty() {
                    if !last.thinking.is_empty() {
                        last.thinking.push('\n');
                    }
                    last.thinking.push_str(&thinking);
                }
                last.tools.extend(tools);
                if !text.is_empty() {
                    if !last.text.is_empty() {
                        last.text.push_str("\n\n");
                    }
                    last.text.push_str(&text);
                }
                continue;
            }
        }

        seq += 1;
        out.push(ChatMessage {
            id: format!("c-{seq}"),
            role: if role == "user" {
                "user".to_owned()
            } else {
                "assistant".to_owned()
            },
            text,
            thinking,
            tools,
        });
    }

    if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    }
}

pub fn parse_codex_jsonl(raw: &str) -> Vec<ChatMessage> {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        let payload = val.get("payload").unwrap_or(&val);

        if rec_type == "event_msg" {
            let ev = payload.get("type").and_then(Value::as_str).unwrap_or_default();
            match ev {
                "user_message" => {
                    if let Some(msg) = payload.get("message").and_then(Value::as_str) {
                        let cleaned = msg.trim();
                        if !cleaned.is_empty() {
                            seq += 1;
                            out.push(ChatMessage {
                                id: format!("x-{seq}"),
                                role: "user".to_owned(),
                                text: cleaned.to_owned(),
                                thinking: String::new(),
                                tools: Vec::new(),
                            });
                        }
                    }
                }
                "agent_message" => {
                    if let Some(msg) = payload.get("message").and_then(Value::as_str) {
                        append_assistant_part(&mut out, &mut seq, msg.trim(), "", Vec::new());
                    }
                }
                "agent_reasoning" => {
                    if let Some(r) = payload.get("text").and_then(Value::as_str) {
                        append_assistant_part(&mut out, &mut seq, "", r.trim(), Vec::new());
                    }
                }
                _ => {}
            }
        } else if rec_type == "response_item" {
            let ptype = payload.get("type").and_then(Value::as_str).unwrap_or_default();
            match ptype {
                "message" => {
                    let role = payload.get("role").and_then(Value::as_str).unwrap_or_default();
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
                    if joined.is_empty() {
                        continue;
                    }
                    if role == "user" {
                        // Avoid duplicate if event_msg already captured identical user message
                        if out.last().map(|m| m.role == "user" && m.text == joined) != Some(true) {
                            seq += 1;
                            out.push(ChatMessage {
                                id: format!("x-{seq}"),
                                role: "user".to_owned(),
                                text: joined,
                                thinking: String::new(),
                                tools: Vec::new(),
                            });
                        }
                    } else if role == "assistant" {
                        if out.last().map(|m| m.role == "assistant" && m.text.ends_with(&joined)) != Some(true) {
                            append_assistant_part(&mut out, &mut seq, &joined, "", Vec::new());
                        }
                    }
                }
                "function_call" | "custom_tool_call" => {
                    let name = payload
                        .get("name")
                        .and_then(Value::as_str)
                        .unwrap_or("Tool")
                        .to_owned();
                    let summary = payload
                        .get("arguments")
                        .or_else(|| payload.get("input"))
                        .and_then(Value::as_str)
                        .map(|s| {
                            serde_json::from_str::<Value>(s)
                                .ok()
                                .map(|v| summarize_tool_input(Some(&v)))
                                .unwrap_or_else(|| truncate_chars(s, 80))
                        })
                        .unwrap_or_default();
                    append_assistant_part(
                        &mut out,
                        &mut seq,
                        "",
                        "",
                        vec![ChatToolCall { name, summary }],
                    );
                }
                _ => {}
            }
        }
    }

    if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    }
}

fn append_assistant_part(
    out: &mut Vec<ChatMessage>,
    seq: &mut usize,
    text: &str,
    thinking: &str,
    tools: Vec<ChatToolCall>,
) {
    if text.is_empty() && thinking.is_empty() && tools.is_empty() {
        return;
    }
    if let Some(last) = out.last_mut().filter(|m| m.role == "assistant") {
        if !thinking.is_empty() {
            if !last.thinking.is_empty() {
                last.thinking.push('\n');
            }
            last.thinking.push_str(thinking);
        }
        last.tools.extend(tools);
        if !text.is_empty() {
            if !last.text.is_empty() {
                last.text.push_str("\n\n");
            }
            last.text.push_str(text);
        }
        return;
    }
    *seq += 1;
    out.push(ChatMessage {
        id: format!("x-{}", *seq),
        role: "assistant".to_owned(),
        text: text.to_owned(),
        thinking: thinking.to_owned(),
        tools,
    });
}

pub fn parse_terminal_into_chat(plain_text: &str) -> Vec<ChatMessage> {
    let mut messages: Vec<ChatMessage> = Vec::new();
    let mut current_role = "assistant";
    let mut current_lines: Vec<String> = Vec::new();
    let mut seq = 0usize;

    let flush = |msgs: &mut Vec<ChatMessage>, role: &str, lines: &mut Vec<String>, seq: &mut usize| {
        let body = lines.join("\n").trim().to_owned();
        lines.clear();
        if !body.is_empty() {
            *seq += 1;
            msgs.push(ChatMessage {
                id: format!("t-{}", *seq),
                role: role.to_owned(),
                text: body,
                thinking: String::new(),
                tools: Vec::new(),
            });
        }
    };

    for raw_line in plain_text.lines() {
        let line = raw_line.trim_end();
        let trimmed = line.trim_start();
        // Skip decorative TUI box borders
        if trimmed.chars().all(|c| "─━═╭╮╰╯│┃┌┐└┘├┤┬┴┼ ".contains(c)) && !trimmed.is_empty() {
            continue;
        }
        if let Some(prompt_body) = trimmed
            .strip_prefix("❯ ")
            .or_else(|| trimmed.strip_prefix("› "))
            .or_else(|| trimmed.strip_prefix("> "))
        {
            let p = prompt_body.trim();
            if !p.is_empty() {
                flush(&mut messages, current_role, &mut current_lines, &mut seq);
                seq += 1;
                messages.push(ChatMessage {
                    id: format!("t-{seq}"),
                    role: "user".to_owned(),
                    text: p.to_owned(),
                    thinking: String::new(),
                    tools: Vec::new(),
                });
                current_role = "assistant";
                continue;
            }
        }
        let cleaned = trimmed.strip_prefix("⏺ ").or_else(|| trimmed.strip_prefix("● ")).unwrap_or(line);
        current_lines.push(cleaned.to_owned());
    }
    flush(&mut messages, current_role, &mut current_lines, &mut seq);
    messages
}

fn clean_user_wrapper(text: &str) -> String {
    let trimmed = text.trim();
    if trimmed.starts_with("<system-reminder>") && trimmed.ends_with("</system-reminder>") {
        return String::new();
    }
    if trimmed.starts_with("<local-command-caveat>") {
        return String::new();
    }
    trimmed.to_owned()
}

pub fn parse_agy_jsonl(raw: &str) -> Vec<ChatMessage> {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        match rec_type {
            "USER_INPUT" => {
                if let Some(content) = val.get("content").and_then(Value::as_str) {
                    let cleaned = extract_agy_user_request(content);
                    if !cleaned.is_empty() {
                        seq += 1;
                        out.push(ChatMessage {
                            id: format!("a-{seq}"),
                            role: "user".to_owned(),
                            text: cleaned,
                            thinking: String::new(),
                            tools: Vec::new(),
                        });
                    }
                }
            }
            "PLANNER_RESPONSE" => {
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
                        let summary = match args {
                            Some(Value::String(s)) => serde_json::from_str::<Value>(s)
                                .ok()
                                .map(|v| summarize_tool_input(Some(&v)))
                                .unwrap_or_else(|| truncate_chars(s, 72)),
                            other => summarize_tool_input(other),
                        };
                        tools.push(ChatToolCall { name, summary });
                    }
                }
                append_assistant_part(&mut out, &mut seq, text, thinking, tools);
            }
            _ => {}
        }
    }

    if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    }
}

fn extract_agy_user_request(content: &str) -> String {
    if let Some(start) = content.find("<USER_REQUEST>") {
        let rest = &content[start + "<USER_REQUEST>".len()..];
        if let Some(end) = rest.find("</USER_REQUEST>") {
            return rest[..end].trim().to_owned();
        }
        return rest.trim().to_owned();
    }
    let trimmed = content.trim();
    if trimmed.starts_with("<CONTEXT_SUMMARY>") || trimmed.starts_with("<ADDITIONAL_METADATA>") {
        return String::new();
    }
    trimmed.to_owned()
}

fn summarize_tool_input(input: Option<&Value>) -> String {
    let Some(obj) = input.and_then(Value::as_object) else {
        return String::new();
    };
    for key in [
        "toolSummary",
        "CommandLine",
        "Path",
        "command",
        "cmd",
        "file_path",
        "path",
        "pattern",
        "query",
        "url",
        "description",
    ] {
        if let Some(v) = obj.get(key).and_then(Value::as_str) {
            if !v.trim().is_empty() {
                return truncate_chars(v.trim(), 72);
            }
        }
    }
    String::new()
}

fn truncate_chars(s: &str, max_chars: usize) -> String {
    let mut out = String::new();
    for (idx, ch) in s.chars().enumerate() {
        if idx >= max_chars {
            out.push('…');
            break;
        }
        out.push(if ch == '\n' { ' ' } else { ch });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_claude_jsonl_turns_and_tools() {
        let sample = r#"
{"type":"user","message":{"role":"user","content":"帮我检查一下 Cargo.toml"}}
{"type":"assistant","message":{"role":"assistant","content":[{"type":"thinking","thinking":"Checking manifest"},{"type":"tool_use","name":"Read","input":{"file_path":"Cargo.toml"}}]}}
{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"已经检查完毕，依赖正常。"}]}}
"#;
        let msgs = parse_claude_jsonl(sample);
        assert_eq!(msgs.len(), 2);
        assert_eq!(msgs[0].role, "user");
        assert_eq!(msgs[0].text, "帮我检查一下 Cargo.toml");
        assert_eq!(msgs[1].role, "assistant");
        assert_eq!(msgs[1].thinking, "Checking manifest");
        assert_eq!(msgs[1].tools.len(), 1);
        assert_eq!(msgs[1].tools[0].name, "Read");
        assert_eq!(msgs[1].text, "已经检查完毕，依赖正常。");
    }

    #[test]
    fn parses_codex_jsonl_turns() {
        let sample = r#"
{"type":"event_msg","payload":{"type":"user_message","message":"Run tests"}}
{"type":"response_item","payload":{"type":"function_call","name":"exec_command","arguments":"{\"cmd\":\"cargo test\"}"}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All 6 tests passed!"}}
"#;
        let msgs = parse_codex_jsonl(sample);
        assert_eq!(msgs.len(), 2);
        assert_eq!(msgs[0].text, "Run tests");
        assert_eq!(msgs[1].tools[0].name, "exec_command");
        assert_eq!(msgs[1].tools[0].summary, "cargo test");
        assert_eq!(msgs[1].text, "All 6 tests passed!");
    }

    #[test]
    fn parses_agy_jsonl_turns() {
        let sample = r#"
{"step_index":734,"source":"USER_EXPLICIT","type":"USER_INPUT","content":"<USER_REQUEST>\n我现在这个机器没有herdr core吗？\n</USER_REQUEST>\n<ADDITIONAL_METADATA>\nnow\n</ADDITIONAL_METADATA>"}
{"step_index":735,"source":"MODEL","type":"PLANNER_RESPONSE","thinking":"Inspecting host","tool_calls":[{"name":"run_command","arguments":{"toolSummary":"Check local herdr"}}]}
{"step_index":737,"source":"MODEL","type":"PLANNER_RESPONSE","thinking":"Ready to answer","content":"查了一下，本机装的是 **herdr 0.9.5**。"}
"#;
        let msgs = parse_agy_jsonl(sample);
        assert_eq!(msgs.len(), 2);
        assert_eq!(msgs[0].role, "user");
        assert_eq!(msgs[0].text, "我现在这个机器没有herdr core吗？");
        assert_eq!(msgs[1].role, "assistant");
        assert_eq!(msgs[1].tools.len(), 1);
        assert_eq!(msgs[1].tools[0].name, "run_command");
        assert_eq!(msgs[1].tools[0].summary, "Check local herdr");
        assert_eq!(msgs[1].text, "查了一下，本机装的是 **herdr 0.9.5**。");
    }
}
