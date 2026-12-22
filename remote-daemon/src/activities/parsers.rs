//! Pure text/protocol parsers for ACP, Codex, and Claude activity metadata.
use super::{clip_utf8_bytes, truncate_ellipsis};
use serde_json::Value;

const MAX_EXTRACTED_TEXT_BYTES: usize = 16_384;

pub fn extract_content_text(v: &Value) -> String {
    let mut parts = Vec::new();
    collect_content_text(v, &mut parts, 0);
    let joined = parts.join("\n");
    clip_utf8_bytes(joined.trim(), MAX_EXTRACTED_TEXT_BYTES)
}

fn collect_content_text(v: &Value, parts: &mut Vec<String>, depth: usize) {
    if depth > 6 {
        return;
    }
    match v {
        Value::Null | Value::Bool(_) | Value::Number(_) => {}
        Value::String(s) => {
            let clean = s.trim();
            if !clean.is_empty() {
                parts.push(clean.to_owned());
            }
        }
        Value::Array(arr) => {
            for item in arr {
                collect_content_text(item, parts, depth + 1);
            }
        }
        Value::Object(map) => {
            if let Some(t) = map.get("text").and_then(Value::as_str) {
                let clean = t.trim();
                if !clean.is_empty() {
                    parts.push(clean.to_owned());
                    return;
                }
            }
            if map.get("type").and_then(Value::as_str) == Some("content") {
                if let Some(inner) = map.get("content") {
                    collect_content_text(inner, parts, depth + 1);
                    return;
                }
            }
            if let Some(inner) = map.get("content") {
                collect_content_text(inner, parts, depth + 1);
            } else if let Some(inner) = map.get("output") {
                collect_content_text(inner, parts, depth + 1);
            } else if let Some(inner) = map.get("message") {
                collect_content_text(inner, parts, depth + 1);
            }
        }
    }
}

fn is_hex_n(s: &str) -> bool {
    s.bytes().all(|b| b.is_ascii_hexdigit())
}

fn find_uuid_in(raw: &str) -> Option<&str> {
    let bytes = raw.as_bytes();
    if bytes.len() < 36 {
        return None;
    }
    let is_word = |b: u8| b.is_ascii_alphanumeric() || b == b'_';
    for i in 0..=bytes.len() - 36 {
        if i > 0 && is_word(bytes[i - 1]) {
            continue;
        }
        if i + 36 < bytes.len() && is_word(bytes[i + 36]) {
            continue;
        }
        let cand = &raw[i..i + 36];
        let cb = cand.as_bytes();
        if cb[8] == b'-'
            && cb[13] == b'-'
            && cb[18] == b'-'
            && cb[23] == b'-'
            && is_hex_n(&cand[0..8])
            && is_hex_n(&cand[9..13])
            && is_hex_n(&cand[14..18])
            && is_hex_n(&cand[19..23])
            && is_hex_n(&cand[24..36])
        {
            return Some(cand);
        }
    }
    None
}

fn is_valid_bg_task_id(id: &str) -> bool {
    let bytes = id.as_bytes();
    !bytes.is_empty()
        && bytes.len() <= 160
        && !id.contains("..")
        && bytes[0].is_ascii_alphanumeric()
        && bytes[bytes.len() - 1].is_ascii_alphanumeric()
        && bytes
            .iter()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-' | b'/' | b':' | b'.'))
}

fn unwrap_matching_quotes(raw: &str) -> &str {
    let s = raw.trim();
    if s.len() >= 2
        && ((s.starts_with('"') && s.ends_with('"')) || (s.starts_with('\'') && s.ends_with('\'')))
    {
        &s[1..s.len() - 1]
    } else {
        s
    }
}

pub fn extract_bg_task_info(raw: &str) -> Option<(String, String, String)> {
    if raw.is_empty() {
        return None;
    }
    const MARKER: &str = "background task with task id:";
    const BODY_BOUNDARIES: &[&str] = &[
        "command exited with code",
        "command output:",
        "log output:",
        "output:",
        "diff in ",
        "diff --git ",
        "@@",
    ];
    let mut found: Option<(usize, String)> = None;
    let mut non_empty = 0usize;
    for (line_idx, raw_line) in raw.lines().enumerate() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        let low = line.to_ascii_lowercase();
        if BODY_BOUNDARIES.iter().any(|p| low.starts_with(p)) {
            break;
        }
        if let Some(idx) = low.find(MARKER) {
            let prefix = &line[..idx];
            if !prefix.chars().all(|c| c.is_ascii_alphabetic() || c == ' ') {
                return None;
            }
            let raw_id = unwrap_matching_quotes(&line[idx + MARKER.len()..]);
            if !is_valid_bg_task_id(raw_id) {
                return None;
            }
            found = Some((line_idx, raw_id.to_owned()));
            break;
        }
        non_empty += 1;
        if non_empty >= 3 {
            break;
        }
    }
    let (matched_line_idx, task_id) = found?;
    let mut desc = String::new();
    let mut log_path = String::new();
    for raw_line in raw.lines().skip(matched_line_idx + 1) {
        let t = raw_line.trim();
        let low = t.to_ascii_lowercase();
        if low.starts_with("log output:")
            || low.starts_with("command output:")
            || low.starts_with("output:")
        {
            break;
        }
        if let Some(rest) = t.strip_prefix("Task Description:") {
            desc = truncate_ellipsis(rest.trim(), 96);
        } else if let Some(rest) = t.strip_prefix("Task logs are available at:") {
            let mut p = rest.trim();
            if let Some(stripped) = p.strip_prefix("file://") {
                p = stripped;
            }
            log_path = p.to_owned();
        }
    }
    Some((task_id, desc, log_path))
}

pub fn extract_conversation_id(raw: &str) -> Option<String> {
    if raw.is_empty() {
        return None;
    }
    let low = raw.to_lowercase();
    let mut search_from = 0;
    while let Some(pos) = low[search_from..].find("conversation") {
        let start = search_from + pos;
        let rest_low = &low[start + "conversation".len()..];
        let id_offset = if rest_low.starts_with("_id") || rest_low.starts_with(" id") {
            Some("conversation_id".len())
        } else if rest_low.starts_with("id") {
            Some("conversationid".len())
        } else {
            None
        };
        if let Some(len) = id_offset {
            let mut after = &raw[start + len..];
            let sep_trimmed = after.trim_start_matches(|c: char| {
                matches!(c, '"' | '\'' | ':' | '=') || c.is_whitespace()
            });
            if sep_trimmed.len() < after.len() {
                after = sep_trimmed;
                if let Some(u) = find_uuid_in(after) {
                    if after.starts_with(u) {
                        return Some(u.to_owned());
                    }
                }
                let tok_len = after
                    .bytes()
                    .take_while(|b| b.is_ascii_alphanumeric() || *b == b'_' || *b == b'-')
                    .count();
                if tok_len >= 8 {
                    return Some(after[..tok_len].to_owned());
                }
            }
        }
        search_from = start + 1;
    }
    find_uuid_in(raw).map(str::to_owned)
}

pub fn extract_codex_bg_session(raw: &str) -> Option<String> {
    if raw.is_empty() {
        return None;
    }
    for line in raw.lines().take(6) {
        let s = line.trim();
        if s == "Output:" {
            break;
        }
        if let Some(rest) = s.strip_prefix("Process running with session ID ") {
            if let Some(sid) = rest.split_whitespace().next() {
                if !sid.is_empty() {
                    return Some(sid.to_owned());
                }
            }
        }
    }
    None
}

pub fn parse_system_message(raw: &str) -> Option<(String, String)> {
    let idx = raw.find("sender=")?;
    let after = &raw[idx + "sender=".len()..];
    let sender = after.split_whitespace().next()?.trim();
    if sender.is_empty() {
        return None;
    }
    let mut body = match raw.find("content=") {
        Some(cidx) => raw[cidx + "content=".len()..].trim(),
        None => "",
    };
    if let Some(stripped) = body.strip_suffix("</SYSTEM_MESSAGE>") {
        body = stripped.trim();
    }
    Some((sender.to_owned(), body.to_owned()))
}

fn find_exit_code(raw: &str) -> Option<String> {
    let low = raw.to_lowercase();
    let needle = "exited with code";
    let mut search = 0;
    while let Some(pos) = low[search..].find(needle) {
        let start = search + pos + needle.len();
        let after = raw[start..].trim_start();
        if after.len() < raw[start..].len() {
            let mut chars = after.char_indices();
            if let Some((i, c)) = chars.next() {
                if c == '-' || c.is_ascii_digit() {
                    let mut has_digit = c.is_ascii_digit();
                    let mut end = i + c.len_utf8();
                    for (j, ch) in chars {
                        if ch.is_ascii_digit() {
                            has_digit = true;
                            end = j + ch.len_utf8();
                        } else {
                            break;
                        }
                    }
                    if has_digit {
                        return Some(after[..end].to_owned());
                    }
                }
            }
        }
        search = start;
    }
    None
}

pub fn summarize_bg_result(body: &str) -> (String, String) {
    let low = body.to_lowercase();
    if low.contains("still running") {
        return ("running".to_owned(), truncate_ellipsis(body, 220));
    }
    let is_killed = low.contains("was canceled") || low.contains("was cancelled");
    let nonzero_exit = find_exit_code(&low).is_some_and(|code| code != "0");
    let is_err =
        !is_killed && (nonzero_exit || low.contains("timed out") || low.contains("failed with"));
    let status = if is_killed {
        "killed"
    } else if is_err {
        "error"
    } else {
        "done"
    };

    let mut preview = body.trim();
    let prev_low = preview.to_lowercase();
    for sep in [
        "finished with result:\n",
        "was canceled with result:\n",
        "was cancelled with result:\n",
    ] {
        if let Some(pos) = prev_low.find(sep) {
            preview = preview[pos + sep.len()..].trim();
            break;
        }
    }
    (
        status.to_owned(),
        truncate_ellipsis(preview, super::MAX_PREVIEW_CHARS),
    )
}

pub fn summarize_manage_task_status(raw: &str) -> Option<(String, String)> {
    if raw.is_empty() {
        return None;
    }
    let mut status_word = String::new();
    for line in raw.lines() {
        let trimmed = line.trim_start();
        if trimmed.len() >= 6 && trimmed[..6].eq_ignore_ascii_case("status") {
            let after = trimmed[6..].trim_start();
            if let Some(after_colon) = after.strip_prefix(':') {
                let after_ws = after_colon.trim_start();
                let word: String = after_ws
                    .chars()
                    .take_while(|c| c.is_ascii_alphabetic() || *c == '_' || *c == '-')
                    .collect();
                if !word.is_empty() {
                    status_word = word.to_lowercase();
                    break;
                }
            }
        }
    }
    let mapped = match status_word.as_str() {
        "running" | "in_progress" | "pending" => Some("running"),
        "done" | "completed" | "finished" | "success" | "succeeded" => Some("done"),
        "killed" | "cancelled" | "canceled" | "stopped" => Some("killed"),
        "failed" | "error" | "timed_out" | "timeout" => Some("error"),
        _ => None,
    };
    if let Some(st) = mapped {
        return Some((
            st.to_owned(),
            truncate_ellipsis(raw, super::MAX_PREVIEW_CHARS),
        ));
    }
    if let Some(code) = find_exit_code(raw) {
        let st = if code == "0" { "done" } else { "error" };
        return Some((
            st.to_owned(),
            truncate_ellipsis(raw, super::MAX_PREVIEW_CHARS),
        ));
    }
    None
}

pub fn resolve_acp_tool_name(upd: &Value, raw_in: Option<&Value>) -> String {
    if let Some(explicit) = upd.get("name").and_then(Value::as_str) {
        let clean = explicit.trim();
        if !clean.is_empty() {
            return clean.to_owned();
        }
    }

    if let Some(meta) = upd.get("_meta").and_then(Value::as_object) {
        for key in ["toolName", "tool_name"] {
            if let Some(val) = meta.get(key).and_then(Value::as_str) {
                let clean = val.trim();
                if !clean.is_empty() {
                    return clean.to_owned();
                }
            }
        }
        if let Some(claude_meta) = meta.get("claudeCode").and_then(Value::as_object) {
            if let Some(val) = claude_meta.get("toolName").and_then(Value::as_str) {
                let clean = val.trim();
                if !clean.is_empty() {
                    return clean.to_owned();
                }
            }
        }
    }

    let kind = upd
        .get("kind")
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("");
    let title = upd
        .get("title")
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("");
    let kind_low = kind.to_lowercase();

    if let Some(in_map) = raw_in.and_then(Value::as_object) {
        if matches!(kind_low.as_str(), "" | "other" | "execute" | "think") {
            if in_map.contains_key("Role")
                && (in_map.contains_key("TypeName") || in_map.contains_key("Prompt"))
            {
                return "invoke_subagent".to_owned();
            }
            if in_map.contains_key("TaskId") && in_map.contains_key("Action") {
                return "manage_task".to_owned();
            }
            let action_matches_sub = in_map
                .get("Action")
                .and_then(Value::as_str)
                .is_some_and(|a| matches!(a, "list" | "kill" | "kill_all"))
                && !in_map.contains_key("TaskId");
            if in_map.contains_key("ConversationIds") || action_matches_sub {
                return "manage_subagents".to_owned();
            }
            if in_map.contains_key("DurationSeconds") || in_map.contains_key("CronExpression") {
                return "schedule".to_owned();
            }
            if in_map.contains_key("ScriptPath")
                || (in_map.contains_key("Script") && in_map.contains_key("Description"))
            {
                return "run_workflow".to_owned();
            }
            if in_map.contains_key("action")
                && (in_map.contains_key("brief") || in_map.contains_key("name"))
            {
                return "swarm".to_owned();
            }
            if in_map.contains_key("CommandLine") {
                return "run_command".to_owned();
            }
            if in_map.contains_key("subagent_type") {
                return "Agent".to_owned();
            }
        }
    }

    if matches!(kind_low.as_str(), "" | "other") {
        if !title.is_empty() {
            return title.to_owned();
        }
        if !kind.is_empty() {
            return kind.to_owned();
        }
        return "Tool".to_owned();
    }
    if !kind.is_empty() {
        return kind.to_owned();
    }
    if !title.is_empty() {
        return title.to_owned();
    }
    "Tool".to_owned()
}
