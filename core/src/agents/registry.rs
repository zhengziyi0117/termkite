#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Agent {
    Claude,
    Codex,
    Agy,
    Cursor,
}

impl Agent {
    /// Only explicit metadata or an executable can identify an agent. Never search
    /// arbitrary arguments, project paths or descriptions for a brand substring.
    pub(crate) fn identify(raw: &str) -> Option<Self> {
        let lower = raw.trim().to_ascii_lowercase();
        match lower.as_str() {
            "claude code" | "claude-code" | "claude_code" => return Some(Self::Claude),
            "codex cli" | "codex-cli" | "openai codex" => return Some(Self::Codex),
            "cursor agent" => return Some(Self::Cursor),
            "antigravity cli" | "antigravity-cli" => return Some(Self::Agy),
            _ => {}
        }
        let token = lower.split_whitespace().next()?;
        let bin = token.rsplit('/').next()?;
        match bin {
            "claude" | "claude-code" => Some(Self::Claude),
            "codex" | "codex-raw" | "codex-cli" => Some(Self::Codex),
            "agy" | "antigravity" | "antigravity-cli" => Some(Self::Agy),
            "cursor-agent" => Some(Self::Cursor),
            "cursor" if token == bin => Some(Self::Cursor),
            _ => None,
        }
    }

    pub(crate) fn id(self) -> &'static str {
        match self {
            Self::Claude => "claude",
            Self::Codex => "codex",
            Self::Agy => "agy",
            Self::Cursor => "cursor",
        }
    }
}
