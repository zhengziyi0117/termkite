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

pub(in crate::agents) fn parse_iso8601_epoch_ms(raw: &str) -> Option<i64> {
    let s = raw.trim();
    let (date_part, rest) = s.split_once('T')?;
    let mut d_parts = date_part.split('-');
    let year: i64 = d_parts.next()?.parse().ok()?;
    let month: u32 = d_parts.next()?.parse().ok()?;
    let day: u32 = d_parts.next()?.parse().ok()?;
    if d_parts.next().is_some() || !(1..=12).contains(&month) || !(1..=31).contains(&day) {
        return None;
    }

    let (time_and_frac, tz_offset_secs): (&str, i64) = if let Some(stripped) = rest.strip_suffix('Z')
    {
        (stripped, 0)
    } else if let Some(idx) = rest.rfind(['+', '-']) {
        // Offset follows HH:MM:SS (index >= 8)
        if idx >= 8 {
            let off_str = &rest[idx..];
            let sign = if off_str.starts_with('-') { -1i64 } else { 1i64 };
            let digits = &off_str[1..];
            let (oh, om): (i64, i64) = if let Some((h, m)) = digits.split_once(':') {
                (h.parse().ok()?, m.parse().ok()?)
            } else if digits.len() == 4 {
                (digits[..2].parse().ok()?, digits[2..].parse().ok()?)
            } else if digits.len() == 2 {
                (digits.parse().ok()?, 0)
            } else {
                return None;
            };
            if !(0..=23).contains(&oh) || !(0..=59).contains(&om) {
                return None;
            }
            (&rest[..idx], sign * (oh * 3600 + om * 60))
        } else {
            (rest, 0)
        }
    } else {
        (rest, 0)
    };

    let (hms_part, frac_part) = match time_and_frac.split_once('.') {
        Some((h, f)) => (h, Some(f)),
        None => (time_and_frac, None),
    };
    let mut t_parts = hms_part.split(':');
    let hour: i64 = t_parts.next()?.parse().ok()?;
    let min: i64 = t_parts.next()?.parse().ok()?;
    let sec: i64 = t_parts.next()?.parse().ok()?;
    if t_parts.next().is_some()
        || !(0..=23).contains(&hour)
        || !(0..=59).contains(&min)
        || !(0..=60).contains(&sec)
    {
        return None;
    }

    let ms: i64 = match frac_part {
        Some(f) => {
            let digits: String = f.chars().take_while(|c| c.is_ascii_digit()).collect();
            if digits.is_empty() {
                return None;
            }
            let mut scaled = 0i64;
            let bytes = digits.as_bytes();
            for i in 0..3 {
                let d = bytes.get(i).map(|b| (b - b'0') as i64).unwrap_or(0);
                scaled = scaled * 10 + d;
            }
            scaled
        }
        None => 0,
    };

    let days = days_from_civil(year, month, day);
    let secs = days * 86_400 + hour * 3600 + min * 60 + sec - tz_offset_secs;
    Some(secs * 1000 + ms)
}

fn days_from_civil(year: i64, month: u32, day: u32) -> i64 {
    let m = month as i64;
    let d = day as i64;
    let y = year - i64::from(m <= 2);
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let doy = (153 * (m + if m > 2 { -3 } else { 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

pub(in crate::agents) fn compute_tps(
    output_tokens: u64,
    duration_ms: u64,
    min_duration_ms: u64,
    min_tokens: u64,
) -> f32 {
    if output_tokens < min_tokens || duration_ms < min_duration_ms {
        return 0.0;
    }
    let tps = (output_tokens as f64) * 1000.0 / (duration_ms as f64);
    if !tps.is_finite() || tps > 2000.0 {
        return 0.0;
    }
    ((tps * 10.0).round() / 10.0) as f32
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_iso8601_timestamps_and_computes_tps() {
        let t1 = parse_iso8601_epoch_ms("2026-12-15T16:45:03Z").unwrap();
        let t2 = parse_iso8601_epoch_ms("2026-12-15T16:45:05.500Z").unwrap();
        assert_eq!(t2 - t1, 2500);

        let tz = parse_iso8601_epoch_ms("2026-12-16T00:45:03+08:00").unwrap();
        assert_eq!(tz, t1);

        let micro = parse_iso8601_epoch_ms("2026-02-29T00:00:00.123456Z").unwrap();
        let micro_base = parse_iso8601_epoch_ms("2026-02-29T00:00:00Z").unwrap();
        assert_eq!(micro - micro_base, 123);

        assert!(parse_iso8601_epoch_ms("not-a-timestamp").is_none());
        assert!(parse_iso8601_epoch_ms("2026-13-01T00:00:00Z").is_none());

        assert_eq!(compute_tps(10, 2000, 1000, 20), 0.0);
        assert_eq!(compute_tps(100, 500, 1000, 20), 0.0);
        assert_eq!(compute_tps(5000, 1000, 1000, 20), 0.0);
        assert_eq!(compute_tps(250, 2500, 1000, 20), 100.0);
        assert_eq!(compute_tps(123, 2000, 1000, 20), 61.5);
    }
}
