pub(super) mod agy;
pub(super) mod claude;
pub(super) mod codex;
pub(super) mod cursor;

use super::{
    context::{infer_context_window, push_unique},
    events::{AgentEvent, ToolStatus},
    reducer::Reducer,
    tools::*,
    BackgroundActivity, ChatContextInfo, ChatToolCall, ParsedTranscript,
};
use serde_json::Value;

/// A bounded read may begin halfway through a line. Ignore malformed or future records.
fn records(raw: &str) -> impl Iterator<Item = Value> + '_ {
    raw.lines()
        .filter(|line| line.trim_start().starts_with('{'))
        .filter_map(|line| serde_json::from_str(line).ok())
}
