//! Provider-to-host boundary: the host constructs the sink, never a remote client.
use crate::activities::ActivityToolEvent;
use crate::state::Hub;
use serde_json::Value;
use std::sync::Weak;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SteerResult {
    Steered,
    Unsupported,
    NotActive,
}

pub trait Backend: Send + Sync {
    fn control(&self, _cmd: &str, _arg: &str) -> Result<(), String> {
        Err("provider does not support this control".into())
    }
    fn answer(&self, _key: &str, _answers: Option<&Value>) -> Result<(), String> {
        Err("provider does not accept user input".into())
    }
    fn supports_steer(&self) -> bool {
        false
    }
    fn supports_reload(&self) -> bool {
        false
    }
    fn steer(&self, _text: &str) -> Result<SteerResult, String> {
        Ok(SteerResult::Unsupported)
    }
    fn prompt(&self, text: &str) -> Result<(), String>;
    fn prompt_with_images(&self, text: &str, images: &[String]) -> Result<(), String> {
        if !images.is_empty() {
            return Err("Unsupported image input".into());
        }
        self.prompt(text)
    }
    fn cancel(&self) -> Result<(), String>;
    fn respond(&self, request_id: &str, allow: bool) -> Result<(), String>;
    fn close(&self);
    fn tick(&self) {}
}

pub enum Event {
    Question(Value),
    UserReply(String),
    Context(Value),
    Title(String),
    HistoryMessage(Value),
    Reset,
    Plan(String),
    Text(String),
    Thought(String),
    Tool {
        tool: Value,
        activity: Option<ActivityToolEvent>,
    },
    ActivityTool(ActivityToolEvent),
    ActivitySystemMessage(String),
    NativeText {
        id: String,
        text: String,
        complete: bool,
        commentary: bool,
    },
    CompactStarted,
    Compacted,
    Interrupted,
    TurnError(&'static str),
    FinalAnswer(String),
    Finished,
    Failed,
    Closed,
    Approval(Value),
    Resolved(String),
}
impl Event {
    #[cfg(test)]
    pub fn tool(tool: Value) -> Self {
        Self::Tool {
            tool,
            activity: None,
        }
    }
}

#[derive(Clone)]
pub struct Sink {
    pub(crate) hub: Weak<Hub>,
    pub(crate) target: String,
}
impl Sink {
    pub fn target(&self) -> &str {
        &self.target
    }
    pub fn emit(&self, event: Event) {
        if let Some(hub) = self.hub.upgrade() {
            hub.receive(&self.target, event);
        }
    }
    pub fn emit_gen(&self, generation: u64, event: Event) {
        if let Some(hub) = self.hub.upgrade() {
            hub.receive_for_gen(&self.target, generation, event);
        }
    }
}
