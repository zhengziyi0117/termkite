//! Decode remote sessions into the same stable snapshot consumed by JNI.
mod activities;
mod adapters;
mod codex_status;
mod context;
mod events;
mod fallback;
mod reducer;
mod registry;
mod session;
#[cfg(test)]
mod tests;
mod tools;
use crate::herdr::HerdrProbeResult;
use crate::herdr_client::{self, HerdrItem};
use crate::ssh::ClientHandler;
use context::{
    detect_permission_mode_from_command, enrich_context_from_status_bar, normalize_permission_mode,
    tail_indicates_compacting,
};
use fallback::terminal::parse_terminal_into_chat;
pub(crate) use registry::{is_structured_transcript_agent, Agent};
use russh::client::Handle;
use serde::{Deserialize, Serialize};
use session::{evaluate_reset_fence, try_read_jsonl_transcript_cached, ResetFenceOutcome};
pub(crate) use session::{
    locator_key_for_item, reset_fence_from_item, title_binding, TranscriptCacheEntry,
    TranscriptResetFence,
};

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
    /// "user" | "assistant" | "system"
    pub role: String,
    pub text: String,
    pub thinking: String,
    pub tools: Vec<ChatToolCall>,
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
    /// Active model name, e.g. "gemini-4-neon-high", "claude-sonnet-4-6", "gpt-6.2-sol"
    pub model: String,
    /// Per-session Codex settings. Missing values are unknown, not client defaults.
    pub reasoning_effort: Option<String>,
    pub service_tier: Option<String>,
    /// Transcript or agent session ID
    pub session_id: String,
    /// Active working directory
    pub cwd: String,
    /// Estimated current context window occupancy (tokens)
    pub context_tokens: u64,
    /// Model context window capacity (0 if unknown)
    pub context_window: u64,
    /// Percentage 0..=100 (-1 if unknown)
    pub context_percent: i32,
    /// Cumulative output tokens seen in transcript tail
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
    /// Number of parsed conversation turns
    pub turn_count: u32,
    /// Approval / permission mode if known
    pub permission_mode: String,
    /// Candidate models discovered from remote config or active session
    pub available_models: Vec<String>,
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
    /// "subagent" | "task" | "swarm" | "schedule" | "workflow"
    pub kind: String,
    pub title: String,
    /// "running" | "done" | "error" | "killed"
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

#[derive(Debug, Clone, Serialize)]
pub struct HerdrChatSnapshot {
    pub target_id: String,
    /// "cursor_jsonl" | "agy_jsonl" | "claude_jsonl" | "codex_jsonl" | "awaiting_transcript" | "terminal_parsed"
    pub source: String,
    pub agent_kind: String,
    pub status: String,
    pub status_message: String,
    #[serde(default)]
    pub session_title: String,
    #[serde(default)]
    pub session_summary: String,
    pub messages: Vec<ChatMessage>,
    pub raw_tail: String,
    pub context: ChatContextInfo,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pending_question: Option<PendingQuestion>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pending_approval: Option<crate::approval_bridge::PendingApproval>,
    #[serde(default)]
    pub activities: Vec<BackgroundActivity>,
}

#[derive(Clone)]
struct ParsedTranscript {
    messages: Vec<ChatMessage>,
    context: ChatContextInfo,
    activities: Vec<BackgroundActivity>,
    compacting: bool,
    compacted_freshly: bool,
}

pub async fn fetch_chat_snapshot_cached(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    cached_item: Option<HerdrItem>,
    cached_transcript: Option<TranscriptCacheEntry>,
    reset_fence: Option<TranscriptResetFence>,
) -> Result<
    (
        HerdrChatSnapshot,
        Option<TranscriptCacheEntry>,
        Option<TranscriptResetFence>,
    ),
    String,
> {
    let raw_tail = herdr_client::read_output(handle, probe, target_id, 200)
        .await
        .map(|o| o.plain_text)
        .unwrap_or_default();

    let item = match cached_item {
        Some(i) => Some(i),
        None => herdr_client::get_item(handle, probe, target_id)
            .await
            .ok()
            .flatten(),
    };

    let agent_kind = item
        .as_ref()
        .map(|i| i.agent_kind.clone())
        .unwrap_or_default();
    let mut status = item
        .as_ref()
        .map(|i| i.status.clone())
        .unwrap_or_else(|| "idle".to_owned());
    let mut status_message = item
        .as_ref()
        .map(|i| i.status_message.clone())
        .unwrap_or_default();
    let base_cwd = item.as_ref().map(|i| i.cwd.clone()).unwrap_or_default();
    let base_cmd = item.as_ref().map(|i| i.command.clone()).unwrap_or_default();
    let mut base_session_id = item
        .as_ref()
        .and_then(title_binding)
        .map(|(_, _, id)| id)
        .unwrap_or_default();

    let current_locator_key = item.as_ref().and_then(locator_key_for_item);
    let active_fence = reset_fence.filter(|f| {
        current_locator_key
            .as_deref()
            .is_some_and(|k| k == f.locator_key.as_str())
    });

    // 1. Try reading strictly bound structured JSONL transcript (incrementally cached by path+offset).
    if let Some(ref info) = item {
        if let Some((source, mut parsed, next_cache)) =
            try_read_jsonl_transcript_cached(handle, info, cached_transcript).await
        {
            if !parsed.messages.is_empty() {
                if let Some(ref fence) = active_fence {
                    if let ResetFenceOutcome::KeepSuppressed(updated_fence) =
                        evaluate_reset_fence(fence, &next_cache)
                    {
                        let mut fenced_context = ChatContextInfo {
                            cwd: base_cwd,
                            session_id: String::new(),
                            context_percent: -1,
                            turn_count: 0,
                            permission_mode: detect_permission_mode_from_command(&base_cmd),
                            model: parsed.context.model.clone(),
                            reasoning_effort: parsed.context.reasoning_effort.clone(),
                            service_tier: parsed.context.service_tier.clone(),
                            context_window: parsed.context.context_window,
                            available_models: parsed.context.available_models.clone(),
                            ..Default::default()
                        };
                        enrich_context_from_status_bar(&mut fenced_context, &raw_tail, &agent_kind);
                        return Ok((
                            HerdrChatSnapshot {
                                target_id: target_id.to_owned(),
                                source: "awaiting_transcript".to_owned(),
                                agent_kind,
                                status,
                                status_message,
                                session_title: String::new(),
                                session_summary: String::new(),
                                messages: Vec::new(),
                                raw_tail,
                                context: fenced_context,
                                pending_question: None,
                                pending_approval: None,
                                activities: Vec::new(),
                            },
                            Some(next_cache),
                            Some(updated_fence),
                        ));
                    }
                }

                if parsed.context.cwd.is_empty() {
                    parsed.context.cwd = base_cwd;
                }
                if parsed.context.session_id.is_empty() {
                    parsed.context.session_id = base_session_id;
                }
                if parsed.context.permission_mode.is_empty() {
                    parsed.context.permission_mode = detect_permission_mode_from_command(&base_cmd);
                } else {
                    parsed.context.permission_mode =
                        normalize_permission_mode(&parsed.context.permission_mode);
                }
                let fresh_compact_pct = if parsed.compacted_freshly {
                    Some(parsed.context.context_percent)
                } else {
                    None
                };
                enrich_context_from_status_bar(&mut parsed.context, &raw_tail, &agent_kind);
                if let Some(pct) = fresh_compact_pct {
                    if pct >= 0 {
                        parsed.context.context_percent = pct;
                    }
                }
                let tail_compacting =
                    !parsed.compacted_freshly && tail_indicates_compacting(&raw_tail);
                if parsed.compacting || tail_compacting {
                    status = "working".to_owned();
                    status_message = "正在压缩上下文…".to_owned();
                }
                parsed.context.turn_count = parsed.messages.len() as u32;
                let (session_title, session_summary) = item
                    .as_ref()
                    .map(|i| (i.title.clone(), i.summary.clone()))
                    .unwrap_or_default();
                return Ok((
                    HerdrChatSnapshot {
                        target_id: target_id.to_owned(),
                        source,
                        agent_kind,
                        status,
                        status_message,
                        session_title,
                        session_summary,
                        messages: parsed.messages,
                        raw_tail,
                        context: parsed.context,
                        pending_question: None,
                        pending_approval: None,
                        activities: parsed.activities,
                    },
                    Some(next_cache),
                    None,
                ));
            }
        }
    }

    // 2. For structured JSONL agents (including Cursor), NEVER scrape the raw terminal
    // splash banner / shell prompt into fake chat bubbles before a real conversation turn exists.
    let (source, messages) = if is_structured_transcript_agent(&agent_kind) {
        ("awaiting_transcript".to_owned(), Vec::new())
    } else {
        (
            "terminal_parsed".to_owned(),
            parse_terminal_into_chat(&raw_tail),
        )
    };
    let (session_title, session_summary) = if active_fence.is_some() {
        base_session_id.clear();
        (String::new(), String::new())
    } else {
        item.as_ref()
            .map(|i| (i.title.clone(), i.summary.clone()))
            .unwrap_or_default()
    };
    let mut context = ChatContextInfo {
        cwd: base_cwd,
        session_id: base_session_id,
        context_percent: -1,
        turn_count: messages.len() as u32,
        permission_mode: detect_permission_mode_from_command(&base_cmd),
        ..Default::default()
    };
    enrich_context_from_status_bar(&mut context, &raw_tail, &agent_kind);

    Ok((
        HerdrChatSnapshot {
            target_id: target_id.to_owned(),
            source,
            agent_kind,
            status,
            status_message,
            session_title,
            session_summary,
            messages,
            raw_tail,
            context,
            pending_question: None,
            pending_approval: None,
            activities: Vec::new(),
        },
        None,
        active_fence,
    ))
}
