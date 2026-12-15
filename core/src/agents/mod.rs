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
use fallback::{menu::parse_interactive_prompt_for_status, terminal::parse_terminal_into_chat};
pub(crate) use registry::{is_structured_transcript_agent, Agent};
use russh::client::Handle;
use serde::Serialize;
use session::try_read_jsonl_transcript_cached;
pub(crate) use session::{title_binding, TranscriptCacheEntry};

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

#[derive(Debug, Clone, Serialize)]
pub struct ChatMessage {
    pub id: String,
    /// "user" | "assistant" | "system"
    pub role: String,
    pub text: String,
    pub thinking: String,
    pub tools: Vec<ChatToolCall>,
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
    /// Number of parsed conversation turns
    pub turn_count: u32,
    /// Approval / permission mode if known
    pub permission_mode: String,
    /// Candidate models discovered from remote config or active session
    pub available_models: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct InteractiveOption {
    pub index: usize,
    pub label: String,
    pub selected: bool,
    pub number_key: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct InteractivePrompt {
    pub title: String,
    pub hint: String,
    pub selected_index: usize,
    pub options: Vec<InteractiveOption>,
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
    pub interactive_prompt: Option<InteractivePrompt>,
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
) -> Result<(HerdrChatSnapshot, Option<TranscriptCacheEntry>), String> {
    let raw_tail = herdr_client::read_output(handle, probe, target_id, 200)
        .await
        .map(|o| o.plain_text)
        .unwrap_or_default();

    // A target can be reused within the dashboard TTL. Refresh its identity
    // whenever the live output could offer an actionable menu.
    let candidate = parse_interactive_prompt_for_status(&raw_tail, "idle");
    let item = match cached_item {
        Some(i) if candidate.is_none() => Some(i),
        _ => herdr_client::get_item(handle, probe, target_id)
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
    let base_session_id = item
        .as_ref()
        .and_then(title_binding)
        .map(|(_, _, id)| id)
        .unwrap_or_default();
    let interactive_prompt = candidate.filter(|_| {
        item.as_ref().is_some_and(|i| i.is_agent) && fallback::menu::accepts_input(&status)
    });

    // 1. Try reading strictly bound structured JSONL transcript (incrementally cached by path+offset).
    if let Some(ref info) = item {
        if let Some((source, mut parsed, next_cache)) =
            try_read_jsonl_transcript_cached(handle, info, cached_transcript).await
        {
            if !parsed.messages.is_empty() {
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
                        interactive_prompt,
                        pending_approval: None,
                        activities: parsed.activities,
                    },
                    Some(next_cache),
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
    let mut context = ChatContextInfo {
        cwd: base_cwd,
        session_id: base_session_id,
        context_percent: -1,
        turn_count: messages.len() as u32,
        permission_mode: detect_permission_mode_from_command(&base_cmd),
        ..Default::default()
    };
    enrich_context_from_status_bar(&mut context, &raw_tail, &agent_kind);

    let (session_title, session_summary) = item
        .as_ref()
        .map(|i| (i.title.clone(), i.summary.clone()))
        .unwrap_or_default();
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
            interactive_prompt,
            pending_approval: None,
            activities: Vec::new(),
        },
        None,
    ))
}
