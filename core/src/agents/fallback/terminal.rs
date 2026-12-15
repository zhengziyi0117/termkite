use super::super::{events::AgentEvent, reducer::Reducer, ChatContextInfo, ChatMessage};
use super::fence::Fence;

/// Unknown agents have no transcript schema. Preserve ambiguous Markdown as output.
pub(in crate::agents) fn parse_terminal_into_chat(plain_text: &str) -> Vec<ChatMessage> {
    let mut r = Reducer::new("t");
    let mut lines = Vec::new();
    let mut fence = Fence::default();
    for raw in plain_text.lines() {
        if fence.contains(raw) {
            lines.push(raw);
            continue;
        }
        let line = raw.trim_end();
        let trimmed = line.trim_start();
        if !trimmed.is_empty() && trimmed.chars().all(|c| "─━═╭╮╰╯│┃┌┐└┘├┤┬┴┼ ".contains(c))
        {
            continue;
        }
        // An ASCII '>' is indistinguishable from a quote without a known dialect.
        if let Some(body) = line.strip_prefix("❯ ").or_else(|| line.strip_prefix("› ")) {
            r.assistant(lines.join("\n").trim().into(), String::new(), vec![]);
            lines.clear();
            r.apply(AgentEvent::User(body.trim().into()));
            continue;
        }
        lines.push(
            trimmed
                .strip_prefix("⏺ ")
                .or_else(|| trimmed.strip_prefix("● "))
                .unwrap_or(line),
        );
    }
    r.assistant(lines.join("\n").trim().into(), String::new(), vec![]);
    r.finish(ChatContextInfo::default(), false, false).messages
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn quotes_and_example_prompts_are_not_user_turns() {
        let raw = "❯ Explain\n● Here:\n> 引用\n```sh\n❯ sample\n```\n› Follow up";
        let m = parse_terminal_into_chat(raw);
        assert_eq!(m.len(), 3);
        assert_eq!(m[0].role, "user");
        assert_eq!(m[1].role, "assistant");
        assert!(m[1].text.contains("> 引用"));
        assert!(m[1].text.contains("❯ sample"));
        assert_eq!(m[2].text, "Follow up");
    }
}
