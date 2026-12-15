use super::{
    activities::ActivityTracker,
    events::{AgentEvent, Call},
    ChatContextInfo, ChatMessage, ParsedTranscript,
};
use std::collections::HashMap;

/// Local to one bound transcript and one replay. Never key calls across panes.
#[derive(Default)]
pub(super) struct Reducer {
    prefix: &'static str,
    messages: Vec<ChatMessage>,
    calls: HashMap<String, Option<(usize, usize)>>,
    pub activities: ActivityTracker,
}

impl Reducer {
    pub fn new(prefix: &'static str) -> Self {
        Self {
            prefix,
            ..Self::default()
        }
    }

    pub fn apply(&mut self, event: AgentEvent) {
        match event {
            AgentEvent::User(text) => {
                if !text.is_empty() {
                    self.push(self.prefix, "user", text);
                }
            }
            AgentEvent::Compaction(text) => self.push("a-compact", "assistant", text),
            AgentEvent::Assistant {
                text,
                thinking,
                tools,
            } => {
                if text.is_empty() && thinking.is_empty() && tools.is_empty() {
                    return;
                }
                if !self.messages.last().is_some_and(|m| m.role == "assistant") {
                    self.push(self.prefix, "assistant", String::new());
                }
                let idx = self.messages.len() - 1;
                let msg = &mut self.messages[idx];
                append(&mut msg.text, &text, "\n\n");
                append(&mut msg.thinking, &thinking, "\n");
                for (id, tool) in tools {
                    if let Some(id) = id.filter(|id| !id.is_empty()) {
                        // Reused IDs are ambiguous. A late result must not move to a different call.
                        self.calls
                            .entry(id)
                            .and_modify(|slot| *slot = None)
                            .or_insert(Some((idx, msg.tools.len())));
                    }
                    msg.tools.push(tool);
                }
            }
            AgentEvent::ToolResult { id, output, status } => {
                // A bounded tail can start with the result of a call outside the window.
                if let Some(&(msg, tool)) = self.calls.get(&id).and_then(Option::as_ref) {
                    let call = &mut self.messages[msg].tools[tool];
                    call.output_detail = output;
                    call.status = status.label().into();
                }
            }
        }
    }

    pub fn assistant(&mut self, text: String, thinking: String, tools: Vec<Call>) {
        self.apply(AgentEvent::Assistant {
            text,
            thinking,
            tools,
        });
    }

    fn push(&mut self, prefix: &str, role: &str, text: String) {
        self.messages.push(ChatMessage {
            id: format!("{prefix}-{}", self.messages.len() + 1),
            role: role.into(),
            text,
            thinking: String::new(),
            tools: Vec::new(),
        });
    }

    pub fn finish(
        mut self,
        mut context: ChatContextInfo,
        compacting: bool,
        compacted_freshly: bool,
    ) -> ParsedTranscript {
        let keep = self.messages.len().saturating_sub(80);
        self.messages.drain(..keep);
        context.turn_count = self.messages.len() as u32;
        ParsedTranscript {
            messages: self.messages,
            context,
            activities: self.activities.finish(),
            compacting,
            compacted_freshly,
        }
    }
}

fn append(buf: &mut String, part: &str, separator: &str) {
    if !part.is_empty() {
        if !buf.is_empty() {
            buf.push_str(separator);
        }
        buf.push_str(part);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::agents::{events::ToolStatus, ChatToolCall};

    #[test]
    fn routes_out_of_order_results_by_call_id_and_ignores_unknown_ids() {
        let mut r = Reducer::new("test");
        for id in ["a", "b"] {
            r.assistant(
                id.into(),
                String::new(),
                vec![(Some(id.into()), ChatToolCall::default())],
            );
        }
        for id in ["b", "unknown", "a"] {
            r.apply(AgentEvent::ToolResult {
                id: id.into(),
                output: id.into(),
                status: ToolStatus::Done,
            });
        }
        let parsed = r.finish(ChatContextInfo::default(), false, false);
        assert_eq!(parsed.messages.len(), 1);
        let msg = &parsed.messages[0];
        assert_eq!(msg.text, "a\n\nb");
        assert_eq!(msg.tools[0].output_detail, "a");
        assert_eq!(msg.tools[1].output_detail, "b");
    }

    #[test]
    fn reused_ids_are_ambiguous_only_within_one_snapshot() {
        for count in [2, 1] {
            let mut r = Reducer::new("x");
            for _ in 0..count {
                r.assistant(
                    String::new(),
                    String::new(),
                    vec![(Some("same".into()), ChatToolCall::default())],
                );
            }
            r.apply(AgentEvent::ToolResult {
                id: "same".into(),
                output: "late".into(),
                status: ToolStatus::Done,
            });
            assert!(r.messages[0]
                .tools
                .iter()
                .all(|t| t.output_detail.is_empty() == (count == 2)));
        }
    }

    #[test]
    fn tail_limit_preserves_real_repeated_turns() {
        let mut r = Reducer::new("c");
        for _ in 0..82 {
            r.apply(AgentEvent::User("repeat".into()));
        }
        let parsed = r.finish(ChatContextInfo::default(), false, false);
        assert_eq!(parsed.context.turn_count, 80);
        assert_eq!(parsed.messages[0].id, "c-3");
    }
}
