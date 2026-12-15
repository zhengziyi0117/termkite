//! The single list of CLI names, supported log formats and approval bridges.
use super::{adapters, ParsedTranscript};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Agent {
    Claude,
    Codex,
    Agy,
    Cursor,
    Gemini,
    Pi,
}
pub(super) struct TranscriptAdapter {
    pub source: &'static str,
    pub parse: fn(&str) -> ParsedTranscript,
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
            "gemini" => Some(Self::Gemini),
            "pi" => Some(Self::Pi),
            _ => None,
        }
    }

    pub(crate) fn display(self) -> &'static str {
        match self {
            Self::Claude => "Claude",
            Self::Codex => "Codex",
            Self::Agy => "Agy",
            Self::Cursor => "Cursor",
            Self::Gemini => "Gemini",
            Self::Pi => "Pi",
        }
    }

    pub(crate) fn transcript_id(self) -> Option<&'static str> {
        match self {
            Self::Claude => Some("claude"),
            Self::Codex => Some("codex"),
            Self::Agy => Some("agy"),
            Self::Cursor => Some("cursor"),
            Self::Gemini | Self::Pi => None,
        }
    }

    pub(crate) fn hook(self) -> Option<&'static str> {
        match self {
            Self::Claude | Self::Codex | Self::Agy | Self::Cursor => self.transcript_id(),
            _ => None,
        }
    }

    pub(super) fn adapter(self) -> Option<TranscriptAdapter> {
        let (source, parse): (_, fn(&str) -> ParsedTranscript) = match self {
            Self::Claude => ("claude_jsonl", adapters::claude::parse),
            Self::Cursor => ("cursor_jsonl", adapters::cursor::parse),
            Self::Codex => ("codex_jsonl", adapters::codex::parse),
            Self::Agy => ("agy_jsonl", adapters::agy::parse),
            Self::Gemini | Self::Pi => return None,
        };
        Some(TranscriptAdapter { source, parse })
    }
}

pub(crate) fn is_structured_transcript_agent(kind: &str) -> bool {
    Agent::identify(kind).and_then(Agent::adapter).is_some()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_supported_formats_get_parsers_and_hooks() {
        for a in [
            Agent::Claude,
            Agent::Codex,
            Agent::Agy,
            Agent::Cursor,
            Agent::Gemini,
            Agent::Pi,
        ] {
            assert_eq!(Agent::identify(a.display()), Some(a));
            assert_eq!(a.transcript_id().is_some(), a.adapter().is_some());
            if let Some(adapter) = a.adapter() {
                assert_eq!(
                    adapter.source,
                    format!("{}_jsonl", a.transcript_id().unwrap())
                );
            }
        }
        assert_eq!(Agent::Cursor.hook(), Some("cursor"));
        assert!(Agent::Gemini.adapter().is_none());
        assert!(Agent::identify("not-codex").is_none());
    }
}
