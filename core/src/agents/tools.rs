use serde_json::Value;
pub(super) fn compact_timestamp(raw: &str) -> String {
    let trimmed = raw.trim();
    if let Some((_, time_part)) = trimmed.split_once('T') {
        if let Some(time) = time_part.get(..8) {
            return time.to_owned();
        }
    }
    String::new()
}

pub(super) fn clean_user_wrapper(text: &str) -> String {
    let trimmed = text.trim();
    if trimmed.starts_with("<system-reminder>") && trimmed.ends_with("</system-reminder>") {
        return String::new();
    }
    if trimmed.starts_with("<local-command-caveat>") {
        return String::new();
    }
    trimmed.to_owned()
}

pub(super) fn unquote_possible_json_string(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.starts_with('"') && trimmed.ends_with('"') && trimmed.len() >= 2 {
        if let Ok(unquoted) = serde_json::from_str::<String>(trimmed) {
            return unquoted;
        }
    }
    trimmed.to_owned()
}

pub(super) fn summarize_tool_input(input: Option<&Value>) -> String {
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
            let cleaned = unquote_possible_json_string(v);
            if !cleaned.trim().is_empty() {
                return truncate_chars(cleaned.trim(), 72);
            }
        }
    }
    String::new()
}

pub(super) fn format_tool_input_detail(input: Option<&Value>) -> String {
    let Some(val) = input else {
        return String::new();
    };
    if let Some(obj) = val.as_object() {
        if obj.is_empty() {
            return String::new();
        }
        let mut lines = Vec::new();
        // Priority keys first for clean readability
        let priority = [
            "CommandLine",
            "command",
            "cmd",
            "Path",
            "file_path",
            "path",
            "query",
            "pattern",
            "url",
            "Target",
            "old_string",
            "Replacement",
            "new_string",
            "Content",
            "content",
        ];
        for key in priority {
            if let Some(v) = obj.get(key) {
                append_formatted_arg(&mut lines, key, v);
            }
        }
        for (k, v) in obj {
            if priority.contains(&k.as_str())
                || k == "WaitMsBeforeAsync"
                || k == "NotificationTimeoutSeconds"
            {
                continue;
            }
            append_formatted_arg(&mut lines, k, v);
        }
        if !lines.is_empty() {
            return truncate_detail(&lines.join("\n"), 16_000);
        }
    }
    match serde_json::to_string_pretty(val) {
        Ok(pretty) => truncate_detail(&pretty, 16_000),
        Err(_) => String::new(),
    }
}

pub(super) fn append_formatted_arg(lines: &mut Vec<String>, key: &str, v: &Value) {
    let text = match v {
        Value::String(s) => unquote_possible_json_string(s),
        Value::Null => return,
        other => other.to_string(),
    };
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return;
    }
    let bounded = truncate_detail(trimmed, 6_000);
    if bounded.contains('\n') {
        lines.push(format!("{key}:\n{bounded}"));
    } else {
        lines.push(format!("{key}: {bounded}"));
    }
}

pub(super) fn extract_tool_result_text(content: Option<&Value>) -> String {
    let Some(val) = content else {
        return String::new();
    };
    match val {
        Value::String(s) => truncate_detail(s.trim(), 12_000),
        Value::Array(arr) => {
            let mut parts = Vec::new();
            for item in arr {
                if let Some(t) = item.get("text").and_then(Value::as_str) {
                    if !t.trim().is_empty() {
                        parts.push(t.trim().to_owned());
                    }
                } else if let Some(s) = item.as_str() {
                    if !s.trim().is_empty() {
                        parts.push(s.trim().to_owned());
                    }
                }
            }
            truncate_detail(&parts.join("\n"), 12_000)
        }
        other => truncate_detail(&other.to_string(), 12_000),
    }
}

pub(super) fn truncate_detail(s: &str, max_chars: usize) -> String {
    let mut out = String::new();
    for (idx, ch) in s.chars().enumerate() {
        if idx >= max_chars {
            out.push_str("\n… (内容过长已截断)");
            break;
        }
        out.push(ch);
    }
    out
}

pub(super) fn truncate_chars(s: &str, max_chars: usize) -> String {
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
