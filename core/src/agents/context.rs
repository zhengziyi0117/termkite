use super::{codex_status, Agent, ChatContextInfo};
pub(in crate::agents) fn tail_indicates_compacting(raw_tail: &str) -> bool {
    raw_tail.lines().rev().take(12).any(|line| {
        let lower = line.to_ascii_lowercase();
        if lower.contains("complete")
            || lower.contains("done")
            || lower.contains("finished")
            || lower.contains("已压缩")
            || lower.contains("压缩完成")
        {
            return false;
        }
        lower.contains("compacting")
            || lower.contains("summarizing conversation")
            || lower.contains("正在压缩上下文")
    })
}

/// Extract live Context % and model name hints from bottom terminal status lines
/// (e.g. `Gemini 4 Neon high · ~/RustProject · Context 12% used`).
pub(in crate::agents) fn enrich_context_from_status_bar(
    ctx: &mut ChatContextInfo,
    raw_tail: &str,
    agent_kind: &str,
) {
    let is_codex = Agent::identify(agent_kind) == Some(Agent::Codex);
    if is_codex {
        codex_status::read_footer(ctx, raw_tail);
    }
    let lines: Vec<&str> = raw_tail.lines().rev().take(10).collect();
    for line in lines {
        let lower = line.to_ascii_lowercase();
        if let Some(idx) = lower.find("context ") {
            let after = &line[idx + "context ".len()..];
            if let Some(pct) = parse_leading_percent(after) {
                ctx.context_percent = pct.min(100) as i32;
                if ctx.context_window == 0 && ctx.context_tokens > 0 && pct > 0 {
                    ctx.context_window = ctx.context_tokens.saturating_mul(100) / u64::from(pct);
                }
            }
        } else if let Some(idx) = lower.find("% left") {
            let before = &line[..idx];
            if let Some(left) = parse_trailing_number(before) {
                ctx.context_percent = (100u32.saturating_sub(left.min(100))) as i32;
            }
        }

        // Detect active permission / collaboration mode from status bar text.
        if lower.contains("bypass permissions")
            || lower.contains("danger-full-access")
            || lower.contains("full access")
            || lower.contains("yolo")
        {
            ctx.permission_mode = "yolo".to_owned();
        } else if lower.contains("plan mode") {
            ctx.permission_mode = "plan".to_owned();
        } else if lower.contains("accept edits") {
            ctx.permission_mode = "accept_edits".to_owned();
        } else if lower.contains("auto-approve") || lower.contains("full-auto") {
            if ctx.permission_mode != "yolo" {
                ctx.permission_mode = "auto".to_owned();
            }
        }

        // Extract model segment from `ModelName · ~/dir · Context ...`.
        // When the live status bar explicitly indicates Orchestrator mode, prefer that over an
        // underlying executor model recorded on the last transcript turn (e.g. `gemini-4-hydrogen-high`).
        if !is_codex && line.contains(" · ") {
            if let Some(first) = line.split(" · ").next() {
                let cand = first.trim();
                let cand_lower = cand.to_ascii_lowercase();
                let is_status_bar_line = lower.contains("context ")
                    || lower.contains("% left")
                    || lower.contains("ctx ")
                    || line.contains(" · ~/")
                    || line.contains(" · /");
                if !cand.is_empty() && cand.len() <= 56 {
                    if is_status_bar_line && cand_lower.starts_with("orchestrator") {
                        ctx.model = cand.to_owned();
                    } else if ctx.model.is_empty()
                        && (cand_lower.contains("orchestrator")
                            || cand_lower.contains("gemini")
                            || cand_lower.contains("claude")
                            || cand_lower.contains("gpt")
                            || cand_lower.contains("sonnet")
                            || cand_lower.contains("opus")
                            || cand_lower.contains("o3")
                            || cand_lower.contains("codex"))
                    {
                        ctx.model = cand.to_owned();
                    }
                }
            }
        }
    }
}

pub fn detect_permission_mode_from_command(cmd: &str) -> String {
    let lower = cmd.to_ascii_lowercase();
    let has_force_short_flag = lower.split_whitespace().any(|tok| tok == "-f");
    if lower.contains("--dangerously-skip-permissions")
        || lower.contains("--dangerously-bypass-approvals-and-sandbox")
        || lower.contains("--yolo")
        || lower.contains("--force")
        || has_force_short_flag
        || lower.contains("bypasspermissions")
        || lower.contains("danger-full-access")
    {
        return "yolo".to_owned();
    }
    if lower.contains("--full-auto")
        || lower.contains("--permission-mode auto")
        || lower.contains("--auto-review")
    {
        return "auto".to_owned();
    }
    if lower.contains("--permission-mode plan")
        || lower.contains("--mode=plan")
        || lower.contains("--mode plan")
        || lower.split_whitespace().any(|tok| tok == "--plan")
    {
        return "plan".to_owned();
    }
    if lower.contains("--permission-mode acceptedits") {
        return "accept_edits".to_owned();
    }
    String::new()
}

pub fn normalize_permission_mode(raw: &str) -> String {
    let lower = raw.trim().to_ascii_lowercase();
    match lower.as_str() {
        "never" | "yolo" | "bypass" | "bypasspermissions" | "danger-full-access" => {
            "yolo".to_owned()
        }
        "auto" | "full-auto" | "on-request" => "auto".to_owned(),
        "plan" => "plan".to_owned(),
        "acceptedits" | "accept_edits" => "accept_edits".to_owned(),
        "" => String::new(),
        other => other.to_owned(),
    }
}
fn parse_leading_percent(s: &str) -> Option<u32> {
    let trimmed = s.trim_start();
    let digits: String = trimmed.chars().take_while(|c| c.is_ascii_digit()).collect();
    if digits.is_empty() {
        return None;
    }
    let rest = &trimmed[digits.len()..];
    if rest.starts_with('%') {
        digits.parse::<u32>().ok()
    } else {
        None
    }
}

fn parse_trailing_number(s: &str) -> Option<u32> {
    let trimmed = s.trim_end();
    let digits_rev: String = trimmed
        .chars()
        .rev()
        .take_while(|c| c.is_ascii_digit())
        .collect();
    if digits_rev.is_empty() {
        return None;
    }
    let digits: String = digits_rev.chars().rev().collect();
    digits.parse::<u32>().ok()
}

pub(in crate::agents) fn infer_context_window(model: &str, default_window: u64) -> u64 {
    let lower = model.to_ascii_lowercase();
    if lower.contains("1m") || lower.contains("gemini") {
        1_000_000
    } else if lower.contains("claude") {
        200_000
    } else if lower.contains("gpt-") || lower.contains("codex") {
        272_000
    } else {
        default_window
    }
}

pub(in crate::agents) fn extract_toml_string_value(line: &str) -> Option<String> {
    let (_, rhs) = line.split_once('=')?;
    let trimmed = rhs.trim();
    if let Some(inner) = trimmed.strip_prefix('"').and_then(|s| s.strip_suffix('"')) {
        if !inner.is_empty() {
            return Some(inner.to_owned());
        }
    }
    if let Some(inner) = trimmed
        .strip_prefix('\'')
        .and_then(|s| s.strip_suffix('\''))
    {
        if !inner.is_empty() {
            return Some(inner.to_owned());
        }
    }
    None
}

pub(in crate::agents) fn push_unique(list: &mut Vec<String>, item: &str) {
    if !item.is_empty() && !list.iter().any(|x| x == item) {
        list.push(item.to_owned());
    }
}
