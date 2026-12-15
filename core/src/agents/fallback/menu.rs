use super::super::{tools::truncate_chars, InteractiveOption, InteractivePrompt};
#[cfg(test)]
pub fn parse_interactive_prompt(raw_tail: &str) -> Option<InteractivePrompt> {
    parse_interactive_prompt_for_status(raw_tail, "idle")
}

pub(crate) fn accepts_input(status: &str) -> bool {
    !matches!(status, "done" | "exited" | "failed" | "error" | "killed")
}

pub fn parse_interactive_prompt_for_status(
    raw_tail: &str,
    status: &str,
) -> Option<InteractivePrompt> {
    if !accepts_input(status) {
        return None;
    }
    // Only consider the live suffix. A menu above or inside a code sample is scrollback.
    let mut fence = super::fence::Fence::default();
    let mut non_empty = Vec::new();
    for line in raw_tail.lines().map(str::trim_end) {
        if fence.contains(line) {
            non_empty.clear();
        } else if !line.is_empty() {
            non_empty.push(line);
        }
    }
    if non_empty.len() < 2 {
        return None;
    }

    let start = non_empty.len().saturating_sub(28);
    let window = &non_empty[start..];

    // Find the last line with a selector cursor marker (`❯`, `›`, `▸`, or `> ` with text)
    let mut cursor_pos: Option<usize> = None;
    for (idx, line) in window.iter().enumerate().rev() {
        if is_box_border(line) {
            continue;
        }
        if let Some((body, num_key)) = parse_cursor_option(line) {
            // Skip plain prompt box line like `> ` with nothing after it, or normal chat input lines between two `───` borders.
            let prev_border = idx > 0 && is_box_border(window[idx - 1]);
            let next_border = idx + 1 < window.len() && is_box_border(window[idx + 1]);
            if prev_border && next_border {
                continue;
            }
            // Skip unindented shell prompts (e.g. Starship `user in 🌐 host in ~/dir` followed by `❯ agy ...`)
            let leading_spaces = line.len() - line.trim_start().len();
            if num_key.is_empty() && leading_spaces == 0 {
                if looks_like_shell_launch_command(&body) {
                    continue;
                }
                if idx > 0 && looks_like_shell_prompt_header(window[idx - 1]) {
                    continue;
                }
            }
            cursor_pos = Some(idx);
            break;
        }
    }
    let cursor_idx = cursor_pos?;

    // Expand upwards & downwards around `cursor_idx` to gather contiguous menu options.
    let mut top = cursor_idx;
    while top > 0 {
        let prev = window[top - 1];
        if is_box_border(prev) || is_nav_hint(prev) {
            break;
        }
        if parse_unselected_option(prev).is_some() {
            top -= 1;
        } else {
            break;
        }
    }

    let mut bottom = cursor_idx;
    while bottom + 1 < window.len() {
        let next = window[bottom + 1];
        if is_box_border(next) || is_nav_hint(next) {
            break;
        }
        if parse_unselected_option(next).is_some() {
            bottom += 1;
        } else {
            break;
        }
    }

    let count = bottom - top + 1;
    if count < 2 || count > 18 {
        return None;
    }

    // If an active idle prompt box or idle agent footer sits BELOW the candidate menu,
    // this candidate is stale scrollback above the prompt, NOT an active interactive menu.
    if has_active_idle_prompt_below(&window[(bottom + 1)..]) {
        return None;
    }

    let mut options = Vec::with_capacity(count);
    let mut selected_index = 0usize;
    for (offset, line) in window[top..=bottom].iter().enumerate() {
        if let Some((label, num_key)) = parse_cursor_option(line) {
            selected_index = offset;
            options.push(InteractiveOption {
                index: offset,
                label,
                selected: true,
                number_key: num_key,
            });
        } else if let Some((label, num_key)) = parse_unselected_option(line) {
            options.push(InteractiveOption {
                index: offset,
                label,
                selected: false,
                number_key: num_key,
            });
        }
    }

    if options.len() != count || options.iter().filter(|o| o.selected).count() != 1 {
        return None;
    }

    // Grab title line directly above options (skipping box borders)
    let mut title = String::new();
    for line in window[..top].iter().rev() {
        let t = line.trim();
        if t.is_empty() || is_box_border(line) {
            continue;
        }
        title = truncate_chars(t, 88);
        break;
    }

    // Grab navigation hint below options if present
    let mut hint = String::new();
    for line in &window[(bottom + 1)..] {
        if is_nav_hint(line) {
            hint = truncate_chars(line.trim(), 80);
            break;
        }
    }

    // Strict guard against false positives (shell prompts, ASCII banners, Markdown lists):
    // Require genuine interactive menu evidence — never trigger on `❯` + indented lines alone.
    let has_strong_cursor = window[cursor_idx]
        .trim_start()
        .starts_with(|c| matches!(c, '❯' | '›' | '▸'));
    let has_numbers = options.iter().filter(|o| !o.number_key.is_empty()).count() >= 2;
    let has_hint = !hint.is_empty();
    let is_waiting = matches!(status, "waiting" | "blocked");
    let lower_title = title.to_ascii_lowercase();
    let title_is_prompt = title.ends_with('?')
        || title.ends_with('？')
        || lower_title.contains("select ")
        || lower_title.contains("choose ")
        || lower_title.contains("trust");

    // A numbered Markdown example, or an isolated "press Enter" in a reply, is not actionable.
    let trailing = &window[bottom + 1..];
    if trailing
        .iter()
        .any(|line| !is_nav_hint(line) && !is_box_border(line))
    {
        return None;
    }
    let valid_menu = (has_hint && has_strong_cursor)
        || (is_waiting && (has_strong_cursor || (has_numbers && (title_is_prompt || has_hint))));
    if !valid_menu {
        return None;
    }

    Some(InteractivePrompt {
        title: if title.is_empty() {
            "请选择一项".to_owned()
        } else {
            title
        },
        hint,
        selected_index,
        options,
    })
}

fn contains_banner_or_block_art(s: &str) -> bool {
    s.chars().any(|c| {
        matches!(
            c,
            '\u{2580}'
                ..='\u{259F}' // Unicode Block Elements (▀ ▄ █ ▌ ▐ ░ ▒ ▓ etc.)
                | '■'
                | '□'
                | '▪'
                | '▫'
        )
    })
}

pub(in crate::agents) fn looks_like_shell_prompt_header(line: &str) -> bool {
    let t = line.trim();
    if t.is_empty() {
        return false;
    }
    // Starship / Powerlevel10k / standard bash/zsh/fish shell headers:
    // `user in 🌐 host in ~/dir`, `user@host:~/dir`, `[user@host dir]$`, or unindented prompt ending with `$ ` / `% ` / `# `
    (t.contains(" in ") && (t.contains("~/") || t.contains(" /") || t.contains('🌐')))
        || (t.contains('@')
            && (t.contains(":~") || t.contains(":/") || (t.starts_with('[') && t.contains(']'))))
        || t.ends_with('$')
        || t.ends_with('%')
        || (t.ends_with('#') && !t.starts_with('#'))
        || t.contains("$ ")
        || t.contains("% ")
}

fn looks_like_shell_launch_command(body: &str) -> bool {
    let lower = body.trim().to_ascii_lowercase();
    for prefix in [
        "agy ",
        "claude ",
        "codex ",
        "cursor ",
        "cursor-agent ",
        "herdr ",
        "cd ",
        "export ",
        "sudo ",
        "ssh ",
        "git ",
        "cargo ",
        "npm ",
        "pnpm ",
        "python ",
        "python3 ",
    ] {
        if lower.starts_with(prefix) {
            return true;
        }
    }
    matches!(
        lower.as_str(),
        "agy" | "claude" | "codex" | "cursor" | "cursor-agent"
    )
}

fn has_active_idle_prompt_below(trailing: &[&str]) -> bool {
    for (idx, line) in trailing.iter().enumerate() {
        let lower = line.to_ascii_lowercase();
        if lower.contains("? for shortcuts")
            || lower.contains("shift+tab to cycle")
            || lower.contains("auto mode:")
        {
            return true;
        }
        // Check for standard bottom input bar: `───` + `> ...` / `❯` / `›` + `───`
        let trimmed = line.trim_start();
        let is_prompt_bar = trimmed == ">"
            || trimmed == "❯"
            || trimmed == "›"
            || trimmed.starts_with("> ")
            || trimmed.starts_with("❯ ")
            || trimmed.starts_with("› ");
        if is_prompt_bar {
            let prev_border = idx > 0 && is_box_border(trailing[idx - 1]);
            let next_border = idx + 1 < trailing.len() && is_box_border(trailing[idx + 1]);
            if prev_border && next_border {
                return true;
            }
        }
    }
    false
}

fn is_box_border(line: &str) -> bool {
    let t = line.trim();
    !t.is_empty() && t.chars().all(|c| "─━═╭╮╰╯│┃┌┐└┘├┤┬┴┼ ".contains(c))
}

fn is_nav_hint(line: &str) -> bool {
    let lower = line.to_ascii_lowercase();
    lower.contains("to navigate")
        || lower.contains("↑/↓ navigate")
        || lower.contains("enter to select")
        || lower.contains("enter to confirm")
        || lower.contains("enter confirm")
        || lower.contains("enter select")
        || lower.contains("enter continue")
        || lower.contains("enter to submit")
        || lower.contains("esc to cancel")
        || lower.contains("esc skip")
        || lower.contains("tab amend")
        || lower.contains("tab complete")
        || lower.contains("↑/↓")
        || lower.contains("↑↓")
        || lower.contains("use arrow")
        || lower.contains("press enter")
}

fn parse_cursor_option(line: &str) -> Option<(String, String)> {
    let trimmed = line.trim_start();
    let rest = trimmed
        .strip_prefix("❯ ")
        .or_else(|| trimmed.strip_prefix("› "))
        .or_else(|| trimmed.strip_prefix("▸ "))
        .or_else(|| trimmed.strip_prefix("> "))?;
    let body = rest.trim();
    if body.is_empty() || body.len() > 140 || contains_banner_or_block_art(body) {
        return None;
    }
    Some(split_option_number(body))
}

fn parse_unselected_option(line: &str) -> Option<(String, String)> {
    // Must not start with cursor marker; usually indented OR numbered (`1. `, `2. `, `[ ] `)
    let trimmed = line.trim_start();
    if trimmed.is_empty() || trimmed.len() > 140 || contains_banner_or_block_art(trimmed) {
        return None;
    }
    if trimmed.starts_with("❯ ")
        || trimmed.starts_with("› ")
        || trimmed.starts_with("▸ ")
        || trimmed.starts_with("● ")
        || trimmed.starts_with("○ ")
        || trimmed.starts_with("└ ")
        || trimmed.starts_with("⎿ ")
        || trimmed.starts_with("⚠ ")
        || trimmed.starts_with("Tip:")
        || trimmed.contains("Context ")
    {
        return None;
    }
    let leading_spaces = line.len() - trimmed.len();
    let (label, num_key) = split_option_number(trimmed);
    if !num_key.is_empty() {
        return Some((label, num_key));
    }
    if leading_spaces >= 2 {
        return Some((label, String::new()));
    }
    None
}

fn split_option_number(body: &str) -> (String, String) {
    let bytes = body.as_bytes();
    let mut digits = 0;
    while digits < bytes.len() && bytes[digits].is_ascii_digit() && digits < 2 {
        digits += 1;
    }
    if digits > 0
        && digits + 1 < bytes.len()
        && (bytes[digits] == b'.' || bytes[digits] == b')')
        && bytes[digits + 1] == b' '
    {
        let key = body[..digits].to_owned();
        let rest = body[digits + 2..].trim().to_owned();
        if !rest.is_empty() {
            return (rest, key);
        }
    }
    (body.to_owned(), String::new())
}

#[cfg(test)]
mod tests {
    use super::parse_interactive_prompt_for_status as parse;

    #[test]
    fn rejects_documented_and_stale_prompts() {
        let menu = "Allow edits?\n❯ 1. Yes\n  2. No";
        let live = format!("{menu}\nEnter to confirm · Esc to cancel");
        assert!(parse(menu, "idle").is_none());
        assert!(parse(menu, "waiting").is_some());
        assert!(parse(&live, "idle").is_some());
        for example in [
            format!("Example\n```text\n{live}\n```"),
            format!("~~~\n{live}"),
            format!("{live}\nFinished, waiting for next command"),
            format!("{live}\n❯"),
        ] {
            assert!(parse(&example, "waiting").is_none(), "{example}");
        }
        assert!(parse(&live, "exited").is_none());
        assert!(parse("> Read this\n  quoted line\npress Enter", "idle").is_none());
    }
}
