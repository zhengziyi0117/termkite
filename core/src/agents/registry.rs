#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Agent {
    Claude,
    Codex,
    Agy,
    Cursor,
    Acp,
}

impl Agent {
    pub(crate) fn is_acp_provider(raw: &str) -> bool {
        let Some(id) = raw.strip_prefix("acp:") else {
            return false;
        };
        let alnum = |c: u8| c.is_ascii_lowercase() || c.is_ascii_digit();
        (1..=48).contains(&id.len())
            && alnum(id.as_bytes()[0])
            && id.bytes().all(|c| alnum(c) || b"._-".contains(&c))
    }

    /// Only explicit metadata or an executable can identify an agent. Never search
    /// arbitrary arguments, project paths or descriptions for a brand substring.
    pub(crate) fn identify(raw: &str) -> Option<Self> {
        let lower = raw.trim().to_ascii_lowercase();
        if lower.starts_with("acp:") {
            return Self::is_acp_provider(raw).then_some(Self::Acp);
        }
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
            Self::Acp => "acp",
        }
    }
}

#[cfg(test)]
mod tests {
    use super::Agent;

    #[test]
    fn provider_ids_cannot_impersonate_native_agents() {
        assert_eq!(Agent::identify("acp:codex-acp"), Some(Agent::Acp));
        for invalid in [
            "acp:",
            "acp:../codex",
            "acp:hi --force",
            "acp:ABC",
            "acp:-x",
        ] {
            assert_eq!(Agent::identify(invalid), None);
        }
        assert!(!Agent::is_acp_provider(&format!("acp:{}", "x".repeat(49))));
    }
}
