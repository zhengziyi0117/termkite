//! Typed AI session data shared by the daemon transport and JNI.
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

mod registry;
pub(crate) use registry::Agent;

#[derive(Debug, Clone, Serialize, Default)]
pub struct ChatToolCall {
    pub name: String,
    pub summary: String,
    #[serde(default)]
    pub input_detail: String,
    #[serde(default)]
    pub output_detail: String,
    #[serde(default)]
    pub status: String,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct ChatMessage {
    pub id: String,
    pub role: String,
    pub text: String,
    pub thinking: String,
    pub tools: Vec<ChatToolCall>,
    pub text_truncated: bool,
    pub handoff_blocked: bool,
    pub thinking_truncated: bool,
    pub tools_truncated: bool,
    #[serde(default)]
    pub input_tokens: u64,
    #[serde(default)]
    pub cache_read_tokens: u64,
    #[serde(default)]
    pub output_tokens: u64,
    #[serde(default)]
    pub duration_ms: u64,
    #[serde(default)]
    pub tokens_per_second: f32,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct ChatContextInfo {
    pub supported_controls: Vec<String>,
    pub model: String,
    pub reasoning_effort: Option<String>,
    pub service_tier: Option<String>,
    pub session_id: String,
    #[serde(default)]
    pub agent_version: String,
    pub cwd: String,
    pub context_tokens: u64,
    pub context_window: u64,
    pub context_percent: i32,
    pub output_tokens: u64,
    #[serde(default)]
    pub total_input_tokens: u64,
    #[serde(default)]
    pub cache_read_tokens: u64,
    #[serde(default)]
    pub avg_tokens_per_second: f32,
    #[serde(default)]
    pub last_tokens_per_second: f32,
    #[serde(default)]
    pub total_cost_usd: f64,
    pub turn_count: u32,
    pub permission_mode: String,
    pub available_models: Vec<String>,
    #[serde(default)]
    pub model_label: String,
    #[serde(default)]
    pub fast_mode: bool,
    #[serde(default)]
    pub model_choices: Vec<ModelChoice>,
    #[serde(default)]
    pub session_options: Vec<SessionOption>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ModelChoice {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct SessionChoice {
    #[serde(default)]
    pub value: String,
    #[serde(default)]
    pub name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct SessionOption {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub category: String,
    #[serde(default)]
    pub current_value: String,
    #[serde(default)]
    pub choices: Vec<SessionChoice>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct QuestionOption {
    #[serde(default)]
    pub label: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub recommended: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct QuestionItem {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub header: String,
    #[serde(default)]
    pub question: String,
    #[serde(default)]
    pub options: Vec<QuestionOption>,
    #[serde(default)]
    pub multi_select: bool,
    #[serde(default)]
    pub allow_other: bool,
    #[serde(default)]
    pub is_secret: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct PendingQuestion {
    #[serde(default)]
    pub request_id: String,
    #[serde(default)]
    pub harness: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub questions: Vec<QuestionItem>,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct BackgroundActivity {
    pub id: String,
    pub kind: String,
    pub title: String,
    pub status: String,
    #[serde(default)]
    pub subtitle: String,
    #[serde(default)]
    pub log_path: String,
    #[serde(default)]
    pub output_preview: String,
    #[serde(default)]
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct QueuedPrompt {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub created_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AiConsult {
    pub id: String,
    pub peer_id: String,
    pub status: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct AiChatSnapshot {
    pub target_id: String,
    /// Monotonic in the local SSH connection; not supplied by the remote agent.
    pub cache_revision: u64,
    pub sleeping: bool,
    pub can_consult: bool,
    pub consult: Option<AiConsult>,
    pub source: String,
    pub agent_kind: String,
    pub status: String,
    pub status_message: String,
    #[serde(default)]
    pub session_title: String,
    #[serde(default)]
    pub session_summary: String,
    pub messages: Vec<ChatMessage>,
    pub omitted_messages: u64,
    pub context: ChatContextInfo,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pending_question: Option<PendingQuestion>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pending_approval: Option<PendingApproval>,
    #[serde(default)]
    pub activities: Vec<BackgroundActivity>,
    #[serde(default)]
    pub queued_prompts: Vec<QueuedPrompt>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct PendingApproval {
    #[serde(default)]
    pub request_id: String,
    #[serde(default)]
    pub harness: String,
    #[serde(default)]
    pub target_id: String,
    #[serde(default)]
    pub session_id: String,
    #[serde(default)]
    pub cwd: String,
    #[serde(default)]
    pub tool_name: String,
    #[serde(default)]
    pub summary: String,
    #[serde(default)]
    pub input_detail: String,
    #[serde(default)]
    pub created_at_ms: u64,
    #[serde(default)]
    pub expires_at_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ApprovalDecisionResult {
    #[serde(default)]
    pub delivered: bool,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub message: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct AiDashboard {
    pub version: String,
    pub running: bool,
    pub workspaces: Vec<String>,
    pub items: Vec<AiItem>,
    pub note: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct AiItem {
    pub id: String,
    pub name: String,
    pub title: String,
    #[serde(default)]
    pub summary: String,
    pub workspace: String,
    pub cwd: String,
    #[serde(default)]
    pub session_id: String,
    #[serde(default)]
    pub running_activities: u32,
    #[serde(default)]
    pub total_activities: u32,
    pub pid: Option<u32>,
    pub is_agent: bool,
    pub sleeping: bool,
    pub agent_kind: String,
    pub status: String,
    pub status_message: String,
    pub progress: Option<u8>,
    pub exit_code: Option<i32>,
    pub created_ms: u64,
    #[serde(default)]
    pub labels: BTreeMap<String, String>,
}
