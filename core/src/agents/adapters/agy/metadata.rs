use super::*;
pub(super) fn extract_agy_bg_task_info(raw: &str) -> Option<(String, String, String)> {
    // Matches:
    // Tool is running as a background task with task id: <id>
    // Task Description: <desc> (optional)
    // Task logs are available at: file://<path> (optional)
    let marker = "background task with task id:";
    let lower = raw.to_ascii_lowercase();
    let idx = lower.find(marker)?;
    let after = raw[idx + marker.len()..].trim_start();
    let task_id = after
        .lines()
        .next()
        .unwrap_or_default()
        .trim()
        .trim_matches('"')
        .to_owned();
    if task_id.is_empty() {
        return None;
    }

    let mut desc = String::new();
    let mut log_path = String::new();
    for line in raw.lines() {
        let t = line.trim();
        if let Some(rest) = t.strip_prefix("Task Description:") {
            desc = truncate_chars(rest.trim(), 96);
        } else if let Some(rest) = t.strip_prefix("Task logs are available at:") {
            let p = rest.trim().strip_prefix("file://").unwrap_or(rest.trim());
            log_path = p.to_owned();
        }
    }
    Some((task_id, desc, log_path))
}

pub(super) fn extract_conversation_id_from_output(raw: &str) -> Option<String> {
    // Look for UUID or explicit conversationId field in subagent launch output
    for token in raw.split(|c: char| {
        c.is_whitespace() || matches!(c, '"' | '\'' | ',' | '{' | '}' | '(' | ')' | ':' | '=')
    }) {
        let t = token.trim();
        if t.len() == 36
            && t.as_bytes().get(8) == Some(&b'-')
            && t.as_bytes().get(13) == Some(&b'-')
            && t.as_bytes().get(18) == Some(&b'-')
            && t.as_bytes().get(23) == Some(&b'-')
            && t.chars().all(|c| c.is_ascii_hexdigit() || c == '-')
        {
            return Some(t.to_owned());
        }
    }
    None
}

pub(super) fn parse_agy_system_message(raw: &str) -> Option<(String, String)> {
    // Matches `[Message] timestamp=... sender=<id> priority=... content=<rest>`
    let sender_idx = raw.find("sender=")?;
    let after_sender = &raw[sender_idx + "sender=".len()..];
    let sender = after_sender
        .split_whitespace()
        .next()
        .unwrap_or_default()
        .trim()
        .to_owned();
    if sender.is_empty() {
        return None;
    }
    let body = raw
        .find("content=")
        .map(|i| raw[i + "content=".len()..].trim())
        .unwrap_or_default()
        .trim_end_matches("</SYSTEM_MESSAGE>")
        .trim()
        .to_owned();
    Some((sender, body))
}

pub(super) fn summarize_bg_result(body: &str) -> (String, String) {
    let lower = body.to_ascii_lowercase();
    if lower.contains("still running") {
        return ("running".to_owned(), truncate_chars(body, 220));
    }
    let is_killed = lower.contains("was canceled") || lower.contains("was cancelled");
    let is_err = !is_killed
        && (lower.contains("exited with code ") && !lower.contains("exited with code 0")
            || lower.contains("timed out")
            || lower.contains("failed with"));
    let status = if is_killed {
        "killed"
    } else if is_err {
        "error"
    } else {
        "done"
    };
    // Strip verbose wrapper prefix `Task id "..." finished/was canceled with result:`
    let cleaned = if let Some(idx) = body.find("finished with result:") {
        body[idx + "finished with result:".len()..].trim()
    } else if let Some(idx) = body.find("was canceled with result:") {
        body[idx + "was canceled with result:".len()..].trim()
    } else {
        body.trim()
    };
    (status.to_owned(), truncate_detail(cleaned, 600))
}

pub(super) fn format_compact_tokens(tokens: u64) -> String {
    if tokens >= 1_000_000 {
        format!("{:.1}M", tokens as f64 / 1_000_000.0)
    } else if tokens >= 1_000 {
        format!("{:.1}K", tokens as f64 / 1_000.0)
    } else {
        format!("{tokens}")
    }
}

pub(in crate::agents) fn is_internal_agy_worker_model(model: &str) -> bool {
    let lower = model.trim().to_ascii_lowercase();
    if lower.is_empty() {
        return true;
    }
    lower.contains("-worker") || lower.contains("_worker") || lower.ends_with("worker")
}

pub(super) fn extract_agy_user_settings_model(content: &str) -> Option<String> {
    let after_request = if let Some(end_req) = content.find("</USER_REQUEST>") {
        &content[end_req + "</USER_REQUEST>".len()..]
    } else {
        content
    };
    let start = after_request.find("<USER_SETTINGS_CHANGE>")?;
    let rest = &after_request[start + "<USER_SETTINGS_CHANGE>".len()..];
    let block = rest.split("</USER_SETTINGS_CHANGE>").next().unwrap_or(rest);
    let needle = "changed setting `Model Selection` from ";
    for line in block.lines() {
        if let Some(idx) = line.find(needle) {
            let after_from = &line[idx + needle.len()..];
            if let Some((_, rhs)) = after_from.split_once(" to ") {
                let candidate = rhs
                    .split(". ")
                    .next()
                    .unwrap_or(rhs)
                    .trim()
                    .trim_end_matches('.');
                if !candidate.is_empty()
                    && !candidate.eq_ignore_ascii_case("None")
                    && !is_internal_agy_worker_model(candidate)
                {
                    return Some(candidate.to_owned());
                }
            }
        }
    }
    None
}

pub(super) fn extract_agy_user_request(content: &str) -> String {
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
