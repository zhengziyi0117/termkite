mod codex_status;

use std::collections::{HashMap, VecDeque};
use std::time::Duration;

use russh::client::Handle;
use serde::Serialize;
use serde_json::Value;

use crate::herdr::{shell_quote, HerdrProbeResult};
use crate::herdr_client::{self, HerdrItem};
use crate::ssh::{exec_on_handle, ClientHandler};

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
    /// "agy_jsonl" | "claude_jsonl" | "codex_jsonl" | "awaiting_transcript" | "terminal_parsed"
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

#[derive(Clone)]
pub struct TranscriptCacheEntry {
    locator_key: String,
    resolved_path: String,
    inode: String,
    offset: u64,
    mtime: String,
    partial_line: String,
    raw_window: String,
    parsed: ParsedTranscript,
    codex_config_model: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
enum TranscriptLocatorKind {
    ExactPath(String),
    AgySessionId(String),
    ClaudeSessionId(String),
    ClaudeSingleCwd(String),
    CodexSessionId(String),
    CursorSessionId(String),
}

#[derive(Debug, Clone, PartialEq, Eq)]
struct TranscriptLocator {
    source: &'static str,
    kind: TranscriptLocatorKind,
}

impl TranscriptLocator {
    fn cache_key(&self) -> String {
        match &self.kind {
            TranscriptLocatorKind::ExactPath(p) => format!("{}|path|{p}", self.source),
            TranscriptLocatorKind::AgySessionId(id) => format!("{}|id|{id}", self.source),
            TranscriptLocatorKind::ClaudeSessionId(id) => format!("{}|id|{id}", self.source),
            TranscriptLocatorKind::ClaudeSingleCwd(c) => format!("{}|cwd|{c}", self.source),
            TranscriptLocatorKind::CodexSessionId(id) => format!("{}|id|{id}", self.source),
            TranscriptLocatorKind::CursorSessionId(id) => format!("{}|id|{id}", self.source),
        }
    }
}

/// Returns true for agents that natively write structured JSONL transcripts
/// (`agy`/`antigravity`, `claude`, `codex`, `cursor`). For these agents we never scrape raw
/// terminal banners/shell prompts into fake chat bubbles before a real transcript exists.
pub fn is_structured_transcript_agent(agent_kind: &str) -> bool {
    let lower = agent_kind.trim().to_ascii_lowercase();
    lower == "agy"
        || lower.contains("antigravity")
        || lower.contains("claude")
        || lower.contains("codex")
        || lower.contains("cursor")
}

/// Strictly resolves a transcript source bound to this pane/session.
/// Never guesses a globally most-recently-modified log file across unrelated sessions/projects.
fn resolve_transcript_locator(item: &HerdrItem) -> Option<TranscriptLocator> {
    let lower_agent = item.agent_kind.to_ascii_lowercase();
    let explicit_kind = item
        .labels
        .get("herdr.transcript.kind")
        .or_else(|| item.labels.get("whip.transcript.kind"))
        .map(String::as_str);
    let explicit_val = item
        .labels
        .get("herdr.transcript.value")
        .or_else(|| item.labels.get("whip.transcript.value"))
        .map(|s| s.trim())
        .filter(|s| !s.is_empty());

    if explicit_kind == Some("path") {
        if let Some(path) = explicit_val {
            let source = if lower_agent.contains("codex") {
                "codex_jsonl"
            } else if lower_agent == "agy" || lower_agent.contains("antigravity") {
                "agy_jsonl"
            } else if lower_agent.contains("cursor") {
                "cursor_jsonl"
            } else {
                "claude_jsonl"
            };
            return Some(TranscriptLocator {
                source,
                kind: TranscriptLocatorKind::ExactPath(path.to_owned()),
            });
        }
    }

    let session_id = if explicit_kind == Some("id") {
        explicit_val
    } else {
        None
    };

    if lower_agent == "agy" || lower_agent.contains("antigravity") {
        return session_id.map(|id| TranscriptLocator {
            source: "agy_jsonl",
            kind: TranscriptLocatorKind::AgySessionId(id.to_owned()),
        });
    }

    if lower_agent.contains("codex") {
        return session_id.map(|id| TranscriptLocator {
            source: "codex_jsonl",
            kind: TranscriptLocatorKind::CodexSessionId(id.to_owned()),
        });
    }

    if lower_agent.contains("cursor") {
        return session_id.map(|id| TranscriptLocator {
            source: "cursor_jsonl",
            kind: TranscriptLocatorKind::CursorSessionId(id.to_owned()),
        });
    }

    if lower_agent.contains("claude") {
        if let Some(id) = session_id {
            return Some(TranscriptLocator {
                source: "claude_jsonl",
                kind: TranscriptLocatorKind::ClaudeSessionId(id.to_owned()),
            });
        }
        let cwd = item.cwd.trim();
        if !cwd.is_empty() {
            return Some(TranscriptLocator {
                source: "claude_jsonl",
                kind: TranscriptLocatorKind::ClaudeSingleCwd(encode_claude_project_dir(cwd)),
            });
        }
    }

    None
}

pub async fn fetch_chat_snapshot_cached(
    handle: &Handle<ClientHandler>,
    probe: &HerdrProbeResult,
    target_id: &str,
    cached_item: Option<HerdrItem>,
    cached_transcript: Option<TranscriptCacheEntry>,
) -> Result<(HerdrChatSnapshot, Option<TranscriptCacheEntry>), String> {
    let item = match cached_item {
        Some(i) => Some(i),
        None => herdr_client::get_item(handle, probe, target_id)
            .await
            .ok()
            .flatten(),
    };
    let raw_tail = herdr_client::read_output(handle, probe, target_id, 200)
        .await
        .map(|o| o.plain_text)
        .unwrap_or_default();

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
        .and_then(|i| {
            i.labels
                .get("herdr.transcript.value")
                .or_else(|| i.labels.get("whip.transcript.value"))
        })
        .cloned()
        .unwrap_or_default();
    let is_agent_pane = item.as_ref().map(|i| i.is_agent).unwrap_or(true);
    let interactive_prompt = if is_agent_pane {
        parse_interactive_prompt_for_status(&raw_tail, &status)
    } else {
        None
    };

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

    // 2. For structured JSONL agents (Agy / Claude / Codex), NEVER scrape the raw terminal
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

async fn try_read_jsonl_transcript_cached(
    handle: &Handle<ClientHandler>,
    item: &HerdrItem,
    cached: Option<TranscriptCacheEntry>,
) -> Option<(String, ParsedTranscript, TranscriptCacheEntry)> {
    let locator = resolve_transcript_locator(item)?;
    let locator_key = locator.cache_key();
    let valid_cache = cached.filter(|c| c.locator_key == locator_key);

    let script = build_incremental_read_script(&locator, valid_cache.as_ref());
    let output = exec_on_handle(
        handle,
        &format!("/bin/sh -c {}", shell_quote(&script)),
        Duration::from_secs(5),
    )
    .await
    .ok()?;

    let mut lines = output.splitn(2, '\n');
    let header = lines.next().unwrap_or_default().trim();
    let body = lines.next().unwrap_or_default();

    if header == "TK_UNCHANGED" {
        let entry = valid_cache?;
        return Some((locator.source.to_owned(), entry.parsed.clone(), entry));
    }

    let parts: Vec<&str> = header.split('|').collect();
    if parts.len() < 5 {
        return None;
    }
    let mode = parts[0];
    let resolved_path = parts[1].to_owned();
    let inode = parts[2].to_owned();
    let size: u64 = parts[3].parse().ok()?;
    let mtime = parts[4].to_owned();

    let prev_cached_model = valid_cache
        .as_ref()
        .map(|c| c.parsed.context.model.clone())
        .unwrap_or_default();

    let (raw_window, partial_line, codex_cfg_cache) = match mode {
        "TK_DELTA" => {
            let prev = valid_cache?;
            let (next_window, next_partial) =
                append_delta_window(&prev.raw_window, &prev.partial_line, body, 400_000);
            (next_window, next_partial, prev.codex_config_model)
        }
        "TK_FULL" => {
            let (win, partial) = split_complete_lines_window(body, 400_000);
            let prev_cfg = valid_cache.and_then(|c| c.codex_config_model);
            (win, partial, prev_cfg)
        }
        _ => return None,
    };

    let mut parsed = match locator.source {
        "codex_jsonl" => parse_codex_jsonl_full(&raw_window),
        "agy_jsonl" => parse_agy_jsonl_full(&raw_window),
        "cursor_jsonl" => parse_cursor_jsonl_full(&raw_window),
        _ => parse_claude_jsonl_full(&raw_window),
    };

    if locator.source == "agy_jsonl"
        && parsed.context.model.is_empty()
        && !prev_cached_model.is_empty()
        && !is_internal_agy_worker_model(&prev_cached_model)
    {
        parsed.context.model = prev_cached_model;
    }

    let mut codex_config_model = codex_cfg_cache;
    if locator.source == "codex_jsonl" {
        if codex_config_model.is_none() {
            if let Ok(cfg) = exec_on_handle(
                handle,
                "grep -E '^model[[:space:]]*=' \"$HOME/.codex/config.toml\" 2>/dev/null | head -n 1",
                Duration::from_secs(2),
            )
            .await
            {
                codex_config_model = extract_toml_string_value(&cfg);
            }
        }
        if let Some(ref m) = codex_config_model {
            push_unique(&mut parsed.context.available_models, m);
        }
    }

    if parsed.messages.is_empty() {
        return None;
    }

    let next_cache = TranscriptCacheEntry {
        locator_key,
        resolved_path,
        inode,
        offset: size,
        mtime,
        partial_line,
        raw_window,
        parsed: parsed.clone(),
        codex_config_model,
    };
    Some((locator.source.to_owned(), parsed, next_cache))
}

fn build_incremental_read_script(
    locator: &TranscriptLocator,
    cached: Option<&TranscriptCacheEntry>,
) -> String {
    let find_file_snippet = match &locator.kind {
        TranscriptLocatorKind::ExactPath(path) => format!("f={}", shell_quote(path)),
        TranscriptLocatorKind::AgySessionId(id) => {
            let safe_id = id.replace('\'', "").replace('/', "");
            format!(
                "f=\"$HOME/.gemini/antigravity-cli/brain/{safe_id}/.system_generated/logs/transcript.jsonl\""
            )
        }
        TranscriptLocatorKind::ClaudeSessionId(id) => {
            let safe_id = id.replace('\'', "").replace('/', "");
            format!(
                "f=$(find \"$HOME/.claude/projects\" -maxdepth 3 -type f -name {} 2>/dev/null | head -n 1)",
                shell_quote(&format!("{safe_id}.jsonl"))
            )
        }
        TranscriptLocatorKind::ClaudeSingleCwd(enc) => {
            // Only bind by project cwd when there is unambiguously a single transcript file in that project dir.
            format!(
                "dir=\"$HOME/.claude/projects/{enc}\"; \
                 cnt=$(find \"$dir\" -maxdepth 1 -type f -name '*.jsonl' 2>/dev/null | wc -l | tr -d ' '); \
                 if [ \"$cnt\" = \"1\" ]; then f=$(find \"$dir\" -maxdepth 1 -type f -name '*.jsonl' 2>/dev/null | head -n 1); else f=\"\"; fi"
            )
        }
        TranscriptLocatorKind::CodexSessionId(id) => {
            let safe_id = id.replace('\'', "").replace('/', "");
            format!(
                "f=$(find \"$HOME/.codex/sessions\" -type f -name '*{}*.jsonl' 2>/dev/null | head -n 1)",
                safe_id
            )
        }
        TranscriptLocatorKind::CursorSessionId(id) => {
            let safe_id = id.replace('\'', "").replace('/', "");
            format!(
                "f=$(find \"$HOME/.cursor/projects\" -maxdepth 4 -type f -name {} 2>/dev/null | head -n 1)",
                shell_quote(&format!("{safe_id}.jsonl"))
            )
        }
    };

    let cached_path = cached.map(|c| c.resolved_path.as_str()).unwrap_or("");
    let cached_inode = cached.map(|c| c.inode.as_str()).unwrap_or("");
    let cached_offset = cached.map(|c| c.offset).unwrap_or(0);
    let cached_mtime = cached.map(|c| c.mtime.as_str()).unwrap_or("");

    format!(
        "f={cpath}; \
         if [ -z \"$f\" ] || [ ! -r \"$f\" ]; then {find_file_snippet}; fi; \
         [ -n \"$f\" ] && [ -r \"$f\" ] || exit 0; \
         meta=$(stat -c '%i|%s|%Y' \"$f\" 2>/dev/null || stat -f '%i|%z|%m' \"$f\" 2>/dev/null); \
         [ -n \"$meta\" ] || exit 0; \
         ino=${{meta%%|*}}; rest=${{meta#*|}}; sz=${{rest%%|*}}; mt=${{rest#*|}}; \
         if [ \"$ino\" = {cino} ] && [ \"$sz\" = \"{coff}\" ] && [ \"$mt\" = {cmt} ]; then \
           printf 'TK_UNCHANGED\\n'; exit 0; \
         fi; \
         if [ \"$ino\" = {cino} ] && [ \"{coff}\" -gt 0 ] && [ \"$sz\" -gt \"{coff}\" ] && [ $((sz - {coff})) -le 400000 ]; then \
           printf 'TK_DELTA|%s|%s|%s|%s\\n' \"$f\" \"$ino\" \"$sz\" \"$mt\"; \
           tail -c +$(( {coff} + 1 )) \"$f\"; \
         else \
           printf 'TK_FULL|%s|%s|%s|%s\\n' \"$f\" \"$ino\" \"$sz\" \"$mt\"; \
           tail -c 400000 \"$f\"; \
         fi",
        cpath = shell_quote(cached_path),
        cino = shell_quote(cached_inode),
        coff = cached_offset,
        cmt = shell_quote(cached_mtime),
    )
}

fn split_complete_lines_window(raw: &str, max_bytes: usize) -> (String, String) {
    let trimmed = if raw.len() > max_bytes {
        // Align to a UTF-8 char boundary and drop leading partial line.
        let mut start = raw.len() - max_bytes;
        while start < raw.len() && !raw.is_char_boundary(start) {
            start += 1;
        }
        let slice = &raw[start..];
        if let Some(nl) = slice.find('\n') {
            &slice[nl + 1..]
        } else {
            slice
        }
    } else {
        raw
    };
    if let Some(last_nl) = trimmed.rfind('\n') {
        (
            trimmed[..=last_nl].to_owned(),
            trimmed[last_nl + 1..].to_owned(),
        )
    } else {
        // Single line without trailing newline: if valid JSON object, keep in window, else hold as partial.
        if serde_json::from_str::<Value>(trimmed.trim()).is_ok() {
            (trimmed.to_owned(), String::new())
        } else {
            (String::new(), trimmed.to_owned())
        }
    }
}

fn append_delta_window(
    prev_window: &str,
    prev_partial: &str,
    delta: &str,
    max_bytes: usize,
) -> (String, String) {
    let mut combined_delta = String::with_capacity(prev_partial.len() + delta.len());
    combined_delta.push_str(prev_partial);
    combined_delta.push_str(delta);

    let (complete_delta, next_partial) = split_complete_lines_window(&combined_delta, max_bytes);
    let mut merged = String::with_capacity(prev_window.len() + complete_delta.len());
    merged.push_str(prev_window);
    merged.push_str(&complete_delta);

    if merged.len() > max_bytes {
        let (clamped, _) = split_complete_lines_window(&merged, max_bytes);
        (clamped, next_partial)
    } else {
        (merged, next_partial)
    }
}

fn encode_claude_project_dir(cwd: &str) -> String {
    cwd.chars()
        .map(|c| if c == '/' || c == '_' || c == ' ' { '-' } else { c })
        .collect()
}

#[derive(Default)]
struct ActivityTracker {
    items: Vec<BackgroundActivity>,
    index_by_id: HashMap<String, usize>,
}

impl ActivityTracker {
    fn upsert(&mut self, mut item: BackgroundActivity) {
        if item.id.trim().is_empty() {
            item.id = format!("act-{}", self.items.len() + 1);
        }
        if let Some(&idx) = self.index_by_id.get(&item.id) {
            let slot = &mut self.items[idx];
            if !item.kind.is_empty() {
                slot.kind = item.kind;
            }
            if !item.title.is_empty() {
                slot.title = item.title;
            }
            if !item.status.is_empty() {
                slot.status = item.status;
            }
            if !item.subtitle.is_empty() {
                slot.subtitle = item.subtitle;
            }
            if !item.log_path.is_empty() {
                slot.log_path = item.log_path;
            }
            if !item.output_preview.is_empty() {
                slot.output_preview = item.output_preview;
            }
            if !item.updated_at.is_empty() {
                slot.updated_at = item.updated_at;
            }
        } else {
            let idx = self.items.len();
            self.index_by_id.insert(item.id.clone(), idx);
            self.items.push(item);
        }
    }

    fn rebind_id(&mut self, old_id: &str, new_id: String) {
        if new_id.trim().is_empty() || old_id == new_id {
            return;
        }
        if let Some(idx) = self.index_by_id.remove(old_id) {
            self.items[idx].id = new_id.clone();
            self.index_by_id.insert(new_id, idx);
        }
    }

    fn update_status(&mut self, id: &str, status: &str, output_preview: Option<String>, updated_at: &str) -> bool {
        let target_idx = self.index_by_id.get(id).copied().or_else(|| {
            // Also allow matching short suffix like `task-204` against `<conv>/task-204`
            self.items.iter().rposition(|a| {
                a.id == id || a.id.ends_with(&format!("/{id}")) || id.ends_with(&format!("/{}", a.id))
            })
        });
        let Some(idx) = target_idx else {
            return false;
        };
        let slot = &mut self.items[idx];
        slot.status = status.to_owned();
        if let Some(preview) = output_preview {
            if !preview.is_empty() {
                slot.output_preview = preview;
            }
        }
        if !updated_at.is_empty() {
            slot.updated_at = updated_at.to_owned();
        }
        true
    }

    fn mark_all_running_by_kind(&mut self, kind: &str, new_status: &str, updated_at: &str) {
        for item in &mut self.items {
            if item.kind == kind && item.status == "running" {
                item.status = new_status.to_owned();
                if !updated_at.is_empty() {
                    item.updated_at = updated_at.to_owned();
                }
            }
        }
    }

    fn finish(self) -> Vec<BackgroundActivity> {
        let mut running = Vec::new();
        let mut completed = Vec::new();
        for item in self.items.into_iter().rev() {
            if item.status == "running" {
                running.push(item);
            } else {
                completed.push(item);
            }
        }
        let mut out = Vec::with_capacity(running.len() + completed.len().min(20));
        out.extend(running);
        out.extend(completed);
        out.truncate(24);
        out
    }
}

fn compact_timestamp(raw: &str) -> String {
    let trimmed = raw.trim();
    if let Some((_, time_part)) = trimmed.split_once('T') {
        if time_part.len() >= 8 {
            return time_part[..8].to_owned();
        }
    }
    String::new()
}

fn extract_agy_bg_task_info(raw: &str) -> Option<(String, String, String)> {
    // Matches:
    // Tool is running as a background task with task id: <id>
    // Task Description: <desc> (optional)
    // Task logs are available at: file://<path> (optional)
    let marker = "background task with task id:";
    let lower = raw.to_ascii_lowercase();
    let idx = lower.find(marker)?;
    let after = raw[idx + marker.len()..].trim_start();
    let task_id = after
        .lines()
        .next()
        .unwrap_or_default()
        .trim()
        .trim_matches('"')
        .to_owned();
    if task_id.is_empty() {
        return None;
    }

    let mut desc = String::new();
    let mut log_path = String::new();
    for line in raw.lines() {
        let t = line.trim();
        if let Some(rest) = t.strip_prefix("Task Description:") {
            desc = truncate_chars(rest.trim(), 96);
        } else if let Some(rest) = t.strip_prefix("Task logs are available at:") {
            let p = rest.trim().strip_prefix("file://").unwrap_or(rest.trim());
            log_path = p.to_owned();
        }
    }
    Some((task_id, desc, log_path))
}

fn extract_conversation_id_from_output(raw: &str) -> Option<String> {
    // Look for UUID or explicit conversationId field in subagent launch output
    for token in raw.split(|c: char| c.is_whitespace() || matches!(c, '"' | '\'' | ',' | '{' | '}' | '(' | ')' | ':' | '=')) {
        let t = token.trim();
        if t.len() == 36
            && t.as_bytes().get(8) == Some(&b'-')
            && t.as_bytes().get(13) == Some(&b'-')
            && t.as_bytes().get(18) == Some(&b'-')
            && t.as_bytes().get(23) == Some(&b'-')
            && t.chars().all(|c| c.is_ascii_hexdigit() || c == '-')
        {
            return Some(t.to_owned());
        }
    }
    None
}

fn parse_agy_system_message(raw: &str) -> Option<(String, String)> {
    // Matches `[Message] timestamp=... sender=<id> priority=... content=<rest>`
    let sender_idx = raw.find("sender=")?;
    let after_sender = &raw[sender_idx + "sender=".len()..];
    let sender = after_sender
        .split_whitespace()
        .next()
        .unwrap_or_default()
        .trim()
        .to_owned();
    if sender.is_empty() {
        return None;
    }
    let body = raw
        .find("content=")
        .map(|i| raw[i + "content=".len()..].trim())
        .unwrap_or_default()
        .trim_end_matches("</SYSTEM_MESSAGE>")
        .trim()
        .to_owned();
    Some((sender, body))
}

fn summarize_bg_result(body: &str) -> (String, String) {
    let lower = body.to_ascii_lowercase();
    if lower.contains("still running") {
        return ("running".to_owned(), truncate_chars(body, 220));
    }
    let is_killed = lower.contains("was canceled") || lower.contains("was cancelled");
    let is_err = !is_killed
        && (lower.contains("exited with code ") && !lower.contains("exited with code 0")
            || lower.contains("timed out")
            || lower.contains("failed with"));
    let status = if is_killed {
        "killed"
    } else if is_err {
        "error"
    } else {
        "done"
    };
    // Strip verbose wrapper prefix `Task id "..." finished/was canceled with result:`
    let cleaned = if let Some(idx) = body.find("finished with result:") {
        body[idx + "finished with result:".len()..].trim()
    } else if let Some(idx) = body.find("was canceled with result:") {
        body[idx + "was canceled with result:".len()..].trim()
    } else {
        body.trim()
    };
    (status.to_owned(), truncate_detail(cleaned, 600))
}

fn parse_claude_jsonl_full(raw: &str) -> ParsedTranscript {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;
    let mut tool_index: HashMap<String, (usize, usize)> = HashMap::new();
    let mut activities = ActivityTracker::default();
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        if let Some(sid) = val.get("sessionId").and_then(Value::as_str) {
            if !sid.is_empty() {
                ctx.session_id = sid.to_owned();
            }
        }
        if let Some(cwd) = val.get("cwd").and_then(Value::as_str) {
            if !cwd.is_empty() {
                ctx.cwd = cwd.to_owned();
            }
        }

        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        if rec_type != "user" && rec_type != "assistant" {
            continue;
        }
        if val.get("isMeta").and_then(Value::as_bool) == Some(true) {
            continue;
        }
        let Some(msg_obj) = val.get("message") else {
            continue;
        };

        if let Some(model) = msg_obj.get("model").and_then(Value::as_str) {
            if !model.is_empty() {
                ctx.model = model.to_owned();
                push_unique(&mut ctx.available_models, model);
            }
        }
        if let Some(usage) = msg_obj.get("usage").and_then(Value::as_object) {
            let inp = usage.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
            let cache_r = usage
                .get("cache_read_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let cache_w = usage
                .get("cache_creation_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let out_tok = usage
                .get("output_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let total_in = inp + cache_r + cache_w;
            if total_in > 0 {
                ctx.context_tokens = total_in;
            }
            ctx.output_tokens = ctx.output_tokens.saturating_add(out_tok);
        }

        let role = msg_obj
            .get("role")
            .and_then(Value::as_str)
            .unwrap_or(rec_type);
        let Some(content) = msg_obj.get("content") else {
            continue;
        };

        let mut text_parts = Vec::new();
        let mut thinking_parts = Vec::new();
        let mut tools: Vec<(Option<String>, ChatToolCall)> = Vec::new();

        match content {
            Value::String(s) => {
                let cleaned = clean_user_wrapper(s);
                if !cleaned.is_empty() {
                    text_parts.push(cleaned);
                }
            }
            Value::Array(arr) => {
                for block in arr {
                    let btype = block.get("type").and_then(Value::as_str).unwrap_or_default();
                    match btype {
                        "text" => {
                            if let Some(t) = block.get("text").and_then(Value::as_str) {
                                let cleaned = clean_user_wrapper(t);
                                if !cleaned.is_empty() {
                                    text_parts.push(cleaned);
                                }
                            }
                        }
                        "thinking" => {
                            if let Some(t) = block.get("thinking").and_then(Value::as_str) {
                                if !t.trim().is_empty() {
                                    thinking_parts.push(t.trim().to_owned());
                                }
                            }
                        }
                        "tool_use" => {
                            let id = block.get("id").and_then(Value::as_str).map(str::to_owned);
                            let name = block
                                .get("name")
                                .and_then(Value::as_str)
                                .unwrap_or("Tool")
                                .to_owned();
                            let input = block.get("input");
                            let summary = summarize_tool_input(input);
                            let input_detail = format_tool_input_detail(input);
                            let ts = val
                                .get("timestamp")
                                .and_then(Value::as_str)
                                .map(compact_timestamp)
                                .unwrap_or_default();
                            let lower_name = name.to_ascii_lowercase();
                            if lower_name == "agent" || lower_name == "task" {
                                let title = input
                                    .and_then(|v| v.get("description").or_else(|| v.get("subagent_type")))
                                    .and_then(Value::as_str)
                                    .map(|s| truncate_chars(s, 72))
                                    .unwrap_or_else(|| summary.clone());
                                let sub_type = input
                                    .and_then(|v| v.get("subagent_type"))
                                    .and_then(Value::as_str)
                                    .unwrap_or("subagent");
                                let model = input
                                    .and_then(|v| v.get("model"))
                                    .and_then(Value::as_str)
                                    .unwrap_or_default();
                                let subtitle = if model.is_empty() {
                                    sub_type.to_owned()
                                } else {
                                    format!("{sub_type} · {model}")
                                };
                                activities.upsert(BackgroundActivity {
                                    id: id.clone().unwrap_or_default(),
                                    kind: "subagent".to_owned(),
                                    title: if title.is_empty() { "Subagent".to_owned() } else { title },
                                    status: "running".to_owned(),
                                    subtitle,
                                    log_path: String::new(),
                                    output_preview: input
                                        .and_then(|v| v.get("prompt"))
                                        .and_then(Value::as_str)
                                        .map(|s| truncate_chars(s, 180))
                                        .unwrap_or_default(),
                                    updated_at: ts,
                                });
                            } else if lower_name == "bash"
                                && input.and_then(|v| v.get("run_in_background")).and_then(Value::as_bool) == Some(true)
                            {
                                let title = input
                                    .and_then(|v| v.get("description").or_else(|| v.get("command")))
                                    .and_then(Value::as_str)
                                    .map(|s| truncate_chars(s, 72))
                                    .unwrap_or_else(|| summary.clone());
                                activities.upsert(BackgroundActivity {
                                    id: id.clone().unwrap_or_default(),
                                    kind: "task".to_owned(),
                                    title: if title.is_empty() { "后台命令".to_owned() } else { title },
                                    status: "running".to_owned(),
                                    subtitle: "Bash 后台任务".to_owned(),
                                    log_path: String::new(),
                                    output_preview: String::new(),
                                    updated_at: ts,
                                });
                            } else if lower_name == "taskstop" {
                                if let Some(tid) = input
                                    .and_then(|v| v.get("task_id").or_else(|| v.get("shell_id")))
                                    .and_then(Value::as_str)
                                {
                                    activities.update_status(tid, "killed", None, &ts);
                                }
                            }
                            tools.push((
                                id,
                                ChatToolCall {
                                    name,
                                    summary,
                                    input_detail,
                                    output_detail: String::new(),
                                    status: String::new(),
                                },
                            ));
                        }
                        "tool_result" => {
                            if let Some(tid) = block.get("tool_use_id").and_then(Value::as_str) {
                                let is_err = block.get("is_error").and_then(Value::as_bool) == Some(true);
                                let out_text = extract_tool_result_text(block.get("content"));
                                let ts = val
                                    .get("timestamp")
                                    .and_then(Value::as_str)
                                    .map(compact_timestamp)
                                    .unwrap_or_default();
                                let still_bg = out_text.to_ascii_lowercase().contains("running in background");
                                let act_status = if still_bg {
                                    "running"
                                } else if is_err {
                                    "error"
                                } else {
                                    "done"
                                };
                                activities.update_status(
                                    tid,
                                    act_status,
                                    Some(truncate_detail(&out_text, 400)),
                                    &ts,
                                );
                                if let Some(&(m_idx, t_idx)) = tool_index.get(tid) {
                                    if let Some(tc) = out.get_mut(m_idx).and_then(|m| m.tools.get_mut(t_idx)) {
                                        tc.output_detail = out_text;
                                        tc.status = act_status.to_owned();
                                    }
                                }
                            }
                        }
                        _ => {}
                    }
                }
            }
            _ => {}
        }

        let text = text_parts.join("\n\n").trim().to_owned();
        let thinking = thinking_parts.join("\n").trim().to_owned();
        if text.is_empty() && thinking.is_empty() && tools.is_empty() {
            continue;
        }

        if role == "assistant" {
            if let Some(last_idx) = out.len().checked_sub(1).filter(|&i| out[i].role == "assistant") {
                let last = &mut out[last_idx];
                if !thinking.is_empty() {
                    if !last.thinking.is_empty() {
                        last.thinking.push('\n');
                    }
                    last.thinking.push_str(&thinking);
                }
                for (tid, tc) in tools {
                    let t_idx = last.tools.len();
                    last.tools.push(tc);
                    if let Some(id) = tid {
                        tool_index.insert(id, (last_idx, t_idx));
                    }
                }
                if !text.is_empty() {
                    if !last.text.is_empty() {
                        last.text.push_str("\n\n");
                    }
                    last.text.push_str(&text);
                }
                continue;
            }
        }

        seq += 1;
        let m_idx = out.len();
        let mut msg_tools = Vec::with_capacity(tools.len());
        for (tid, tc) in tools {
            let t_idx = msg_tools.len();
            msg_tools.push(tc);
            if let Some(id) = tid {
                tool_index.insert(id, (m_idx, t_idx));
            }
        }
        out.push(ChatMessage {
            id: format!("c-{seq}"),
            role: if role == "user" {
                "user".to_owned()
            } else {
                "assistant".to_owned()
            },
            text,
            thinking,
            tools: msg_tools,
        });
    }

    if ctx.context_window == 0 && ctx.context_tokens > 0 {
        ctx.context_window = infer_context_window(&ctx.model, 200_000);
        ctx.context_percent = ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window)
            .min(100) as i32;
    }

    let messages = if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    };
    ctx.turn_count = messages.len() as u32;
    ParsedTranscript {
        messages,
        context: ctx,
        activities: activities.finish(),
        compacting: false,
        compacted_freshly: false,
    }
}

fn strip_tag_block(input: &str, open_tag: &str, close_tag: &str) -> String {
    let mut current = input.to_owned();
    while let Some(start) = current.find(open_tag) {
        if let Some(end_rel) = current[start + open_tag.len()..].find(close_tag) {
            let end = start + open_tag.len() + end_rel + close_tag.len();
            current.replace_range(start..end, "\n");
        } else {
            break;
        }
    }
    current
}

fn clean_cursor_user_text(raw: &str) -> String {
    if let Some(start) = raw.find("<user_query>") {
        let rest = &raw[start + "<user_query>".len()..];
        if let Some(end) = rest.find("</user_query>") {
            return clean_user_wrapper(&rest[..end]);
        }
        return clean_user_wrapper(rest);
    }
    let without_ts = strip_tag_block(raw, "<timestamp>", "</timestamp>");
    let without_addr = strip_tag_block(&without_ts, "<message_address>", "</message_address>");
    clean_user_wrapper(&without_addr)
}

fn parse_cursor_jsonl_full(raw: &str) -> ParsedTranscript {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;
    let mut tool_index: HashMap<String, (usize, usize)> = HashMap::new();
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        if let Some(sid) = val.get("sessionId").and_then(Value::as_str) {
            if !sid.is_empty() {
                ctx.session_id = sid.to_owned();
            }
        }
        if let Some(cwd) = val.get("cwd").and_then(Value::as_str) {
            if !cwd.is_empty() {
                ctx.cwd = cwd.to_owned();
            }
        }
        let Some(msg_obj) = val.get("message") else {
            continue;
        };
        let role = val
            .get("role")
            .and_then(Value::as_str)
            .or_else(|| msg_obj.get("role").and_then(Value::as_str))
            .unwrap_or_default();
        if role != "user" && role != "assistant" {
            continue;
        }
        if let Some(model) = msg_obj.get("model").and_then(Value::as_str) {
            if !model.is_empty() {
                ctx.model = model.to_owned();
                push_unique(&mut ctx.available_models, model);
            }
        }
        if let Some(usage) = msg_obj.get("usage").and_then(Value::as_object) {
            let inp = usage.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
            let cache_r = usage
                .get("cache_read_input_tokens")
                .and_then(Value::as_u64)
                .unwrap_or(0);
            let out_tok = usage.get("output_tokens").and_then(Value::as_u64).unwrap_or(0);
            if inp + cache_r > 0 {
                ctx.context_tokens = inp + cache_r;
            }
            ctx.output_tokens = ctx.output_tokens.saturating_add(out_tok);
        }

        let Some(content) = msg_obj.get("content") else {
            continue;
        };
        let mut text_parts = Vec::new();
        let mut thinking_parts = Vec::new();
        let mut tools: Vec<(Option<String>, ChatToolCall)> = Vec::new();

        match content {
            Value::String(s) => {
                let cleaned = if role == "user" {
                    clean_cursor_user_text(s)
                } else {
                    clean_user_wrapper(s)
                };
                if !cleaned.is_empty() {
                    text_parts.push(cleaned);
                }
            }
            Value::Array(arr) => {
                for block in arr {
                    let btype = block.get("type").and_then(Value::as_str).unwrap_or_default();
                    match btype {
                        "text" => {
                            if let Some(t) = block.get("text").and_then(Value::as_str) {
                                let cleaned = if role == "user" {
                                    clean_cursor_user_text(t)
                                } else {
                                    clean_user_wrapper(t)
                                };
                                if !cleaned.is_empty() {
                                    text_parts.push(cleaned);
                                }
                            }
                        }
                        "thinking" => {
                            if let Some(t) = block.get("thinking").and_then(Value::as_str) {
                                if !t.trim().is_empty() {
                                    thinking_parts.push(t.trim().to_owned());
                                }
                            }
                        }
                        "tool_use" => {
                            let id = block.get("id").and_then(Value::as_str).map(str::to_owned);
                            let name = block
                                .get("name")
                                .and_then(Value::as_str)
                                .unwrap_or("Tool")
                                .to_owned();
                            let input = block.get("input");
                            tools.push((
                                id,
                                ChatToolCall {
                                    name,
                                    summary: summarize_tool_input(input),
                                    input_detail: format_tool_input_detail(input),
                                    output_detail: String::new(),
                                    status: String::new(),
                                },
                            ));
                        }
                        "tool_result" => {
                            if let Some(tid) = block.get("tool_use_id").and_then(Value::as_str) {
                                let is_err =
                                    block.get("is_error").and_then(Value::as_bool) == Some(true);
                                let out_text = extract_tool_result_text(block.get("content"));
                                if let Some(&(m_idx, t_idx)) = tool_index.get(tid) {
                                    if let Some(tc) = out.get_mut(m_idx).and_then(|m| m.tools.get_mut(t_idx)) {
                                        tc.output_detail = out_text;
                                        tc.status = if is_err { "error" } else { "done" }.to_owned();
                                    }
                                }
                            }
                        }
                        _ => {}
                    }
                }
            }
            _ => {}
        }

        let text = text_parts.join("\n\n").trim().to_owned();
        let thinking = thinking_parts.join("\n").trim().to_owned();
        if text.is_empty() && thinking.is_empty() && tools.is_empty() {
            continue;
        }

        if role == "assistant" {
            if let Some(last_idx) = out.len().checked_sub(1).filter(|&i| out[i].role == "assistant") {
                let last = &mut out[last_idx];
                if !thinking.is_empty() {
                    if !last.thinking.is_empty() {
                        last.thinking.push('\n');
                    }
                    last.thinking.push_str(&thinking);
                }
                for (tid, tc) in tools {
                    let t_idx = last.tools.len();
                    last.tools.push(tc);
                    if let Some(id) = tid {
                        tool_index.insert(id, (last_idx, t_idx));
                    }
                }
                if !text.is_empty() {
                    if !last.text.is_empty() {
                        last.text.push_str("\n\n");
                    }
                    last.text.push_str(&text);
                }
                continue;
            }
        }

        seq += 1;
        let m_idx = out.len();
        let mut msg_tools = Vec::with_capacity(tools.len());
        for (tid, tc) in tools {
            let t_idx = msg_tools.len();
            msg_tools.push(tc);
            if let Some(id) = tid {
                tool_index.insert(id, (m_idx, t_idx));
            }
        }
        out.push(ChatMessage {
            id: format!("cur-{seq}"),
            role: role.to_owned(),
            text,
            thinking,
            tools: msg_tools,
        });
    }

    let messages = if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    };
    ctx.turn_count = messages.len() as u32;
    ParsedTranscript {
        messages,
        context: ctx,
        activities: Vec::new(),
        compacting: false,
        compacted_freshly: false,
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum CodexEventSource {
    EventMsg,
    ResponseItem,
}

fn parse_codex_jsonl_full(raw: &str) -> ParsedTranscript {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;
    let mut call_index: HashMap<String, (usize, usize)> = HashMap::new();
    let mut activities = ActivityTracker::default();
    // Track per-turn mirror dedup state so (event_msg <-> response_item) in EITHER order
    // collapses to a single message, while two genuine repeated user prompts are both preserved.
    let mut last_user_unpaired: Option<(CodexEventSource, String)> = None;
    let mut last_assistant_unpaired: Option<(CodexEventSource, String)> = None;
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        let payload = val.get("payload").unwrap_or(&val);

        if rec_type == "session_meta" {
            if let Some(id) = payload.get("id").and_then(Value::as_str) {
                ctx.session_id = id.to_owned();
            }
            if let Some(cwd) = payload.get("cwd").and_then(Value::as_str) {
                ctx.cwd = cwd.to_owned();
            }
        } else if rec_type == "turn_context" {
            codex_status::read_turn(&mut ctx, payload);
            if let Some(pol) = payload.get("approval_policy").and_then(Value::as_str) {
                ctx.permission_mode = pol.to_owned();
            }
            if let Some(cwd) = payload.get("cwd").and_then(Value::as_str) {
                if !cwd.is_empty() {
                    ctx.cwd = cwd.to_owned();
                }
            }
        } else if rec_type == "event_msg" {
            let ev = payload.get("type").and_then(Value::as_str).unwrap_or_default();
            match ev {
                "token_count" => {
                    if let Some(info) = payload.get("info").and_then(Value::as_object) {
                        if let Some(win) = info.get("model_context_window").and_then(Value::as_u64) {
                            if win > 0 {
                                ctx.context_window = win;
                            }
                        }
                        if let Some(last) = info.get("last_token_usage").and_then(Value::as_object) {
                            let inp = last.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
                            if inp > 0 {
                                ctx.context_tokens = inp;
                            }
                        }
                        if let Some(tot) = info.get("total_token_usage").and_then(Value::as_object) {
                            if let Some(o) = tot.get("output_tokens").and_then(Value::as_u64) {
                                ctx.output_tokens = o;
                            }
                        }
                    }
                }
                "user_message" => {
                    if let Some(msg) = payload.get("message").and_then(Value::as_str) {
                        let cleaned = msg.trim();
                        if !cleaned.is_empty() {
                            last_assistant_unpaired = None;
                            let is_mirror = matches!(
                                &last_user_unpaired,
                                Some((CodexEventSource::ResponseItem, prev)) if prev == cleaned
                            );
                            if is_mirror {
                                last_user_unpaired = None;
                            } else {
                                seq += 1;
                                out.push(ChatMessage {
                                    id: format!("x-{seq}"),
                                    role: "user".to_owned(),
                                    text: cleaned.to_owned(),
                                    thinking: String::new(),
                                    tools: Vec::new(),
                                });
                                last_user_unpaired =
                                    Some((CodexEventSource::EventMsg, cleaned.to_owned()));
                            }
                        }
                    }
                }
                "agent_message" => {
                    if let Some(msg) = payload.get("message").and_then(Value::as_str) {
                        let cleaned = msg.trim();
                        if !cleaned.is_empty() {
                            last_user_unpaired = None;
                            let is_mirror = matches!(
                                &last_assistant_unpaired,
                                Some((CodexEventSource::ResponseItem, prev)) if prev == cleaned
                            );
                            if is_mirror {
                                last_assistant_unpaired = None;
                            } else {
                                append_assistant_part(&mut out, &mut seq, cleaned, "", Vec::new());
                                last_assistant_unpaired =
                                    Some((CodexEventSource::EventMsg, cleaned.to_owned()));
                            }
                        }
                    }
                }
                "agent_reasoning" => {
                    if let Some(r) = payload.get("text").and_then(Value::as_str) {
                        last_user_unpaired = None;
                        append_assistant_part(&mut out, &mut seq, "", r.trim(), Vec::new());
                    }
                }
                _ => {}
            }
        } else if rec_type == "response_item" {
            let ptype = payload.get("type").and_then(Value::as_str).unwrap_or_default();
            match ptype {
                "message" => {
                    let role = payload.get("role").and_then(Value::as_str).unwrap_or_default();
                    let mut texts = Vec::new();
                    if let Some(arr) = payload.get("content").and_then(Value::as_array) {
                        for part in arr {
                            if let Some(t) = part.get("text").and_then(Value::as_str) {
                                let c = t.trim();
                                if !c.is_empty() && !c.starts_with("<environment_context>") {
                                    texts.push(c.to_owned());
                                }
                            }
                        }
                    }
                    let joined = texts.join("\n\n");
                    if joined.is_empty() {
                        continue;
                    }
                    if role == "user" {
                        last_assistant_unpaired = None;
                        let is_mirror = matches!(
                            &last_user_unpaired,
                            Some((CodexEventSource::EventMsg, prev)) if prev == &joined
                        );
                        if is_mirror {
                            last_user_unpaired = None;
                        } else {
                            seq += 1;
                            out.push(ChatMessage {
                                id: format!("x-{seq}"),
                                role: "user".to_owned(),
                                text: joined.clone(),
                                thinking: String::new(),
                                tools: Vec::new(),
                            });
                            last_user_unpaired = Some((CodexEventSource::ResponseItem, joined));
                        }
                    } else if role == "assistant" {
                        last_user_unpaired = None;
                        let is_mirror = matches!(
                            &last_assistant_unpaired,
                            Some((CodexEventSource::EventMsg, prev)) if prev == &joined
                        );
                        if is_mirror {
                            last_assistant_unpaired = None;
                        } else {
                            append_assistant_part(&mut out, &mut seq, &joined, "", Vec::new());
                            last_assistant_unpaired =
                                Some((CodexEventSource::ResponseItem, joined));
                        }
                    }
                }
                "function_call" | "custom_tool_call" => {
                    let call_id = payload
                        .get("call_id")
                        .or_else(|| payload.get("id"))
                        .and_then(Value::as_str)
                        .map(str::to_owned);
                    let name = payload
                        .get("name")
                        .and_then(Value::as_str)
                        .unwrap_or("Tool")
                        .to_owned();
                    let raw_arg_val = payload.get("arguments").or_else(|| payload.get("input"));
                    let parsed_arg = raw_arg_val
                        .and_then(Value::as_str)
                        .and_then(|s| serde_json::from_str::<Value>(s).ok());
                    let summary = if let Some(ref v) = parsed_arg {
                        summarize_tool_input(Some(v))
                    } else {
                        raw_arg_val
                            .and_then(Value::as_str)
                            .map(|s| truncate_chars(s, 80))
                            .unwrap_or_else(|| summarize_tool_input(raw_arg_val))
                    };
                    let input_detail = if let Some(ref v) = parsed_arg {
                        format_tool_input_detail(Some(v))
                    } else if let Some(s) = raw_arg_val.and_then(Value::as_str) {
                        truncate_detail(s, 6000)
                    } else {
                        format_tool_input_detail(raw_arg_val)
                    };
                    let lower_name = name.to_ascii_lowercase();
                    let ts = val
                        .get("timestamp")
                        .and_then(Value::as_str)
                        .map(compact_timestamp)
                        .unwrap_or_default();
                    if lower_name == "spawn_agent" {
                        let role = parsed_arg
                            .as_ref()
                            .and_then(|v| v.get("agent_type").or_else(|| v.get("role")))
                            .and_then(Value::as_str)
                            .unwrap_or("Subagent");
                        activities.upsert(BackgroundActivity {
                            id: call_id.clone().unwrap_or_default(),
                            kind: "subagent".to_owned(),
                            title: truncate_chars(role, 72),
                            status: "running".to_owned(),
                            subtitle: "Codex Subagent".to_owned(),
                            log_path: String::new(),
                            output_preview: summary.clone(),
                            updated_at: ts,
                        });
                    } else if lower_name == "close_agent" {
                        if let Some(aid) = parsed_arg
                            .as_ref()
                            .and_then(|v| v.get("id").or_else(|| v.get("agent_id")))
                            .and_then(Value::as_str)
                        {
                            activities.update_status(aid, "killed", None, &ts);
                        }
                    }
                    append_assistant_part(
                        &mut out,
                        &mut seq,
                        "",
                        "",
                        vec![ChatToolCall {
                            name,
                            summary,
                            input_detail,
                            output_detail: String::new(),
                            status: String::new(),
                        }],
                    );
                    if let (Some(cid), Some(m_idx)) = (call_id, out.len().checked_sub(1)) {
                        if let Some(t_idx) = out[m_idx].tools.len().checked_sub(1) {
                            call_index.insert(cid, (m_idx, t_idx));
                        }
                    }
                }
                "function_call_output" | "custom_tool_call_output" => {
                    if let Some(cid) = payload.get("call_id").and_then(Value::as_str) {
                        let out_text = extract_tool_result_text(payload.get("output"));
                        let ts = val
                            .get("timestamp")
                            .and_then(Value::as_str)
                            .map(compact_timestamp)
                            .unwrap_or_default();
                        if out_text.contains("Process running with session ID") {
                            let sid = out_text
                                .split("session ID")
                                .nth(1)
                                .and_then(|s| s.split_whitespace().next())
                                .unwrap_or(cid)
                                .trim_matches(|c: char| !c.is_ascii_alphanumeric() && c != '-' && c != '_');
                            activities.upsert(BackgroundActivity {
                                id: sid.to_owned(),
                                kind: "task".to_owned(),
                                title: format!("后台会话 #{sid}"),
                                status: "running".to_owned(),
                                subtitle: "Codex 后台进程".to_owned(),
                                log_path: String::new(),
                                output_preview: truncate_detail(&out_text, 400),
                                updated_at: ts.clone(),
                            });
                        } else {
                            let status = infer_tool_output_status(&out_text, false);
                            activities.update_status(cid, &status, Some(truncate_detail(&out_text, 400)), &ts);
                        }
                        if let Some(&(m_idx, t_idx)) = call_index.get(cid) {
                            if let Some(tc) = out.get_mut(m_idx).and_then(|m| m.tools.get_mut(t_idx)) {
                                tc.status = if out_text.contains("Process running with session ID") {
                                    "running".to_owned()
                                } else {
                                    infer_tool_output_status(&out_text, false)
                                };
                                tc.output_detail = out_text;
                            }
                        }
                    }
                }
                _ => {}
            }
        }
    }

    if ctx.context_tokens > 0 {
        if ctx.context_window == 0 {
            ctx.context_window = infer_context_window(&ctx.model, 272_000);
        }
        ctx.context_percent = ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window)
            .min(100) as i32;
    }

    let messages = if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    };
    ctx.turn_count = messages.len() as u32;
    ParsedTranscript {
        messages,
        context: ctx,
        activities: activities.finish(),
        compacting: false,
        compacted_freshly: false,
    }
}

fn parse_agy_jsonl_full(raw: &str) -> ParsedTranscript {
    let mut out: Vec<ChatMessage> = Vec::new();
    let mut seq = 0usize;
    let mut pending_tools: VecDeque<(usize, usize, Option<String>)> = VecDeque::new();
    let mut activities = ActivityTracker::default();
    let mut act_seq = 0usize;
    let mut compacting = false;
    let mut compacted_freshly = false;
    let mut in_execution_phase = false;
    let mut ctx = ChatContextInfo {
        context_percent: -1,
        ..Default::default()
    };

    for line in raw.lines() {
        let trimmed = line.trim();
        if !trimmed.starts_with('{') {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        let rec_type = val.get("type").and_then(Value::as_str).unwrap_or_default();
        let ts = val
            .get("created_at")
            .and_then(Value::as_str)
            .map(compact_timestamp)
            .unwrap_or_default();
        match rec_type {
            "USER_INPUT" => {
                pending_tools.clear();
                compacted_freshly = false;
                in_execution_phase = false;
                if let Some(content) = val.get("content").and_then(Value::as_str) {
                    if let Some(selected) = extract_agy_user_settings_model(content) {
                        ctx.model = selected;
                    }
                    let cleaned = extract_agy_user_request(content);
                    let trimmed_cmd = cleaned.trim();
                    compacting = trimmed_cmd == "/compact" || trimmed_cmd.starts_with("/compact ");
                    if !cleaned.is_empty() {
                        seq += 1;
                        out.push(ChatMessage {
                            id: format!("a-{seq}"),
                            role: "user".to_owned(),
                            text: cleaned,
                            thinking: String::new(),
                            tools: Vec::new(),
                        });
                    }
                }
            }
            "PLANNER_RESPONSE" => {
                compacting = false;
                compacted_freshly = false;
                if let Some(model) = val.get("model").and_then(Value::as_str) {
                    let trimmed_model = model.trim();
                    if !trimmed_model.is_empty() && !is_internal_agy_worker_model(trimmed_model) {
                        if !in_execution_phase || ctx.model.is_empty() {
                            ctx.model = trimmed_model.to_owned();
                        }
                        push_unique(&mut ctx.available_models, trimmed_model);
                    }
                }
                let inp = val.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
                let cache_r = val
                    .get("cache_read_tokens")
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let out_tok = val.get("output_tokens").and_then(Value::as_u64).unwrap_or(0);
                let total_in = inp + cache_r;
                if total_in > 0 {
                    ctx.context_tokens = total_in;
                }
                ctx.output_tokens = ctx.output_tokens.saturating_add(out_tok);

                let text = val
                    .get("content")
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .unwrap_or_default();
                let thinking = val
                    .get("thinking")
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .unwrap_or_default();
                let mut tools = Vec::new();
                let mut tool_activity_ids: Vec<Option<String>> = Vec::new();
                if let Some(arr) = val.get("tool_calls").and_then(Value::as_array) {
                    for tc in arr {
                        let name = tc
                            .get("name")
                            .and_then(Value::as_str)
                            .unwrap_or("Tool")
                            .to_owned();
                        let args = tc.get("arguments").or_else(|| tc.get("args"));
                        let parsed_args: Option<Value> = match args {
                            Some(Value::String(s)) => serde_json::from_str::<Value>(s).ok(),
                            Some(v) => Some(v.clone()),
                            None => None,
                        };
                        let (summary, input_detail) = match (&parsed_args, args) {
                            (Some(v), _) => (summarize_tool_input(Some(v)), format_tool_input_detail(Some(v))),
                            (None, Some(Value::String(s))) => (truncate_chars(s, 72), truncate_detail(s, 6000)),
                            (None, other) => (summarize_tool_input(other), format_tool_input_detail(other)),
                        };

                        let mut linked_act_id: Option<String> = None;
                        let lower_name = name.to_ascii_lowercase();
                        if let Some(ref v) = parsed_args {
                            match lower_name.as_str() {
                                "invoke_subagent" => {
                                    act_seq += 1;
                                    let aid = format!("subagent-{act_seq}");
                                    let role = v.get("Role").and_then(Value::as_str).unwrap_or_default();
                                    let tname = v.get("TypeName").and_then(Value::as_str).unwrap_or("subagent");
                                    let model = v.get("Model").and_then(Value::as_str).unwrap_or_default();
                                    let ws = v.get("Workspace").and_then(Value::as_str).unwrap_or_default();
                                    let prompt = v.get("Prompt").and_then(Value::as_str).unwrap_or_default();
                                    let mut sub_parts = vec![tname];
                                    if !model.is_empty() && model != "inherit" {
                                        sub_parts.push(model);
                                    }
                                    if !ws.is_empty() && ws != "inherit" {
                                        sub_parts.push(ws);
                                    }
                                    activities.upsert(BackgroundActivity {
                                        id: aid.clone(),
                                        kind: "subagent".to_owned(),
                                        title: if role.is_empty() { tname.to_owned() } else { truncate_chars(role, 72) },
                                        status: "running".to_owned(),
                                        subtitle: sub_parts.join(" · "),
                                        log_path: String::new(),
                                        output_preview: truncate_chars(prompt, 180),
                                        updated_at: ts.clone(),
                                    });
                                    linked_act_id = Some(aid);
                                }
                                "swarm" => {
                                    let action = v.get("action").and_then(Value::as_str).unwrap_or_default();
                                    let wname = v.get("name").and_then(Value::as_str).unwrap_or("worker");
                                    let aid = format!("swarm:{wname}");
                                    if action == "add" {
                                        let brief = v.get("brief").and_then(Value::as_str).unwrap_or_default();
                                        let model = v.get("model").and_then(Value::as_str).unwrap_or_default();
                                        activities.upsert(BackgroundActivity {
                                            id: aid.clone(),
                                            kind: "swarm".to_owned(),
                                            title: format!("@{wname}"),
                                            status: "running".to_owned(),
                                            subtitle: if model.is_empty() { "Swarm Worker".to_owned() } else { model.to_owned() },
                                            log_path: String::new(),
                                            output_preview: truncate_chars(brief, 180),
                                            updated_at: ts.clone(),
                                        });
                                        linked_act_id = Some(aid);
                                    } else if action == "kill" {
                                        activities.update_status(&aid, "killed", None, &ts);
                                    }
                                }
                                "schedule" => {
                                    act_seq += 1;
                                    let aid = format!("schedule-{act_seq}");
                                    let cron = v.get("CronExpression").and_then(Value::as_str).unwrap_or_default();
                                    let dur = v.get("DurationSeconds").and_then(Value::as_u64);
                                    let prompt = v.get("Prompt").and_then(Value::as_str).unwrap_or_default();
                                    let title = if !cron.is_empty() {
                                        format!("Cron {cron}")
                                    } else if let Some(d) = dur {
                                        format!("定时 {d}s")
                                    } else {
                                        "定时任务".to_owned()
                                    };
                                    activities.upsert(BackgroundActivity {
                                        id: aid.clone(),
                                        kind: "schedule".to_owned(),
                                        title,
                                        status: "running".to_owned(),
                                        subtitle: truncate_chars(prompt, 72),
                                        log_path: String::new(),
                                        output_preview: String::new(),
                                        updated_at: ts.clone(),
                                    });
                                    linked_act_id = Some(aid);
                                }
                                "run_workflow" => {
                                    act_seq += 1;
                                    let aid = format!("workflow-{act_seq}");
                                    let desc = v.get("Description").and_then(Value::as_str).unwrap_or("Workflow");
                                    activities.upsert(BackgroundActivity {
                                        id: aid.clone(),
                                        kind: "workflow".to_owned(),
                                        title: truncate_chars(desc, 72),
                                        status: "running".to_owned(),
                                        subtitle: "Python Workflow".to_owned(),
                                        log_path: String::new(),
                                        output_preview: String::new(),
                                        updated_at: ts.clone(),
                                    });
                                    linked_act_id = Some(aid);
                                }
                                "manage_task" => {
                                    if v.get("Action").and_then(Value::as_str) == Some("kill") {
                                        if let Some(tid) = v.get("TaskId").and_then(Value::as_str) {
                                            activities.update_status(tid, "killed", None, &ts);
                                        }
                                    }
                                }
                                "manage_subagents" => {
                                    match v.get("Action").and_then(Value::as_str).unwrap_or_default() {
                                        "kill_all" => activities.mark_all_running_by_kind("subagent", "killed", &ts),
                                        "kill" => {
                                            if let Some(arr) = v.get("ConversationIds").and_then(Value::as_array) {
                                                for cid in arr.iter().filter_map(Value::as_str) {
                                                    activities.update_status(cid, "killed", None, &ts);
                                                }
                                            }
                                        }
                                        _ => {}
                                    }
                                }
                                _ => {}
                            }
                        }

                        tools.push(ChatToolCall {
                            name,
                            summary,
                            input_detail,
                            output_detail: String::new(),
                            status: String::new(),
                        });
                        tool_activity_ids.push(linked_act_id);
                    }
                }
                let added_count = tools.len();
                append_assistant_part(&mut out, &mut seq, text, thinking, tools);
                if added_count > 0 {
                    if let Some(m_idx) = out.len().checked_sub(1) {
                        let total_tools = out[m_idx].tools.len();
                        let start_idx = total_tools.saturating_sub(added_count);
                        for (offset, t_idx) in (start_idx..total_tools).enumerate() {
                            let aid = tool_activity_ids.get(offset).cloned().flatten();
                            pending_tools.push_back((m_idx, t_idx, aid));
                        }
                    }
                }
            }
            "GENERIC" | "TOOL_RESULT" | "TOOL_RESPONSE" => {
                if let Some((m_idx, t_idx, linked_act_id)) = pending_tools.pop_front() {
                    if let Some(tc) = out.get_mut(m_idx).and_then(|m| m.tools.get_mut(t_idx)) {
                        let step_status = val.get("status").and_then(Value::as_str).unwrap_or_default();
                        let step_is_err = step_status.eq_ignore_ascii_case("error")
                            || step_status.eq_ignore_ascii_case("failed");
                        let step_is_running = step_status.eq_ignore_ascii_case("running");
                        let raw_out = val
                            .get("content")
                            .and_then(Value::as_str)
                            .map(str::trim)
                            .unwrap_or_default();
                        tc.output_detail = truncate_detail(raw_out, 8000);

                        if step_is_running {
                            if let Some((task_id, desc, log_path)) = extract_agy_bg_task_info(raw_out) {
                                tc.status = "running".to_owned();
                                let rebound = if let Some(ref aid) = linked_act_id {
                                    activities.rebind_id(aid, task_id.clone());
                                    true
                                } else {
                                    false
                                };
                                let title = if rebound {
                                    String::new()
                                } else if !tc.summary.is_empty() {
                                    tc.summary.clone()
                                } else if !desc.is_empty() {
                                    desc.clone()
                                } else {
                                    task_id.rsplit('/').next().unwrap_or(&task_id).to_owned()
                                };
                                activities.upsert(BackgroundActivity {
                                    id: task_id,
                                    kind: if linked_act_id.as_deref().map(|s| s.starts_with("schedule-")).unwrap_or(false) {
                                        "schedule".to_owned()
                                    } else if linked_act_id.as_deref().map(|s| s.starts_with("workflow-")).unwrap_or(false) {
                                        "workflow".to_owned()
                                    } else if linked_act_id.as_deref().map(|s| s.starts_with("subagent-")).unwrap_or(false) {
                                        "subagent".to_owned()
                                    } else {
                                        "task".to_owned()
                                    },
                                    title,
                                    status: "running".to_owned(),
                                    subtitle: if rebound { String::new() } else { desc },
                                    log_path,
                                    output_preview: String::new(),
                                    updated_at: ts.clone(),
                                });
                            } else {
                                tc.status = "running".to_owned();
                            }
                        } else {
                            tc.status = infer_tool_output_status(&tc.output_detail, step_is_err);
                            if let Some(aid) = linked_act_id {
                                if tc.name.eq_ignore_ascii_case("invoke_subagent") {
                                    let effective_id = if let Some(conv_id) = extract_conversation_id_from_output(raw_out) {
                                        activities.rebind_id(&aid, conv_id.clone());
                                        conv_id
                                    } else {
                                        aid
                                    };
                                    if step_is_err {
                                        activities.update_status(&effective_id, "error", Some(truncate_detail(raw_out, 400)), &ts);
                                    }
                                } else if tc.name.eq_ignore_ascii_case("run_workflow")
                                    || tc.name.eq_ignore_ascii_case("schedule")
                                {
                                    if let Some((task_id, _, _)) = extract_agy_bg_task_info(raw_out) {
                                        activities.rebind_id(&aid, task_id.clone());
                                        if step_is_err {
                                            activities.update_status(&task_id, "error", Some(truncate_detail(raw_out, 400)), &ts);
                                        }
                                    } else {
                                        let st = if step_is_err { "error" } else { "done" };
                                        activities.update_status(&aid, st, Some(truncate_detail(raw_out, 400)), &ts);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "SYSTEM_MESSAGE" => {
                if let Some(content) = val.get("content").and_then(Value::as_str) {
                    let lower = content.to_ascii_lowercase();
                    if lower.contains("plan mode is off: this turn runs on the execution model") {
                        in_execution_phase = true;
                    } else if lower.contains("[plan review") {
                        in_execution_phase = false;
                    }
                    if let Some((sender, body)) = parse_agy_system_message(content) {
                        let (status, preview) = summarize_bg_result(&body);
                        if !activities.update_status(&sender, &status, Some(preview.clone()), &ts) {
                            let is_task = sender.contains("/task-") || sender.starts_with("task-");
                            let kind = if is_task { "task" } else { "subagent" };
                            let short_id = sender.rsplit('/').next().unwrap_or(&sender);
                            let fallback_title = if is_task {
                                format!("后台任务 {short_id}")
                            } else {
                                format!("Subagent {}", &short_id[..short_id.len().min(8)])
                            };
                            activities.upsert(BackgroundActivity {
                                id: sender,
                                kind: kind.to_owned(),
                                title: fallback_title,
                                status,
                                subtitle: String::new(),
                                log_path: String::new(),
                                output_preview: preview,
                                updated_at: ts,
                            });
                        }
                    }
                }
            }
            "CHECKPOINT" => {
                pending_tools.clear();
                let step_status = val.get("status").and_then(Value::as_str).unwrap_or_default();
                let uncached_in = val.get("input_tokens").and_then(Value::as_u64).unwrap_or(0);
                let cache_read_in = val
                    .get("cache_read_tokens")
                    .or_else(|| val.get("cache_read_input_tokens"))
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let cache_create_in = val
                    .get("cache_creation_tokens")
                    .or_else(|| val.get("cache_creation_input_tokens"))
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                let raw_total_in = uncached_in
                    .saturating_add(cache_read_in)
                    .saturating_add(cache_create_in);
                // Prefer the larger of CHECKPOINT's full prompt tokens (uncached + cache_read)
                // and the last known pre-compact context size so cached prompts never look tiny.
                let pre_tok = if raw_total_in > 0 {
                    raw_total_in.max(ctx.context_tokens)
                } else {
                    ctx.context_tokens
                };
                let out_tok = val.get("output_tokens").and_then(Value::as_u64).unwrap_or(0);
                if step_status.eq_ignore_ascii_case("RUNNING") {
                    compacting = true;
                    compacted_freshly = false;
                } else {
                    compacting = false;
                    compacted_freshly = true;
                    if out_tok > 0 {
                        ctx.context_tokens = out_tok;
                    } else if pre_tok > 0 {
                        ctx.context_tokens = (pre_tok / 10).max(1024);
                    }
                    seq += 1;
                    let summary_text = if pre_tok > 0 && out_tok > 0 && pre_tok > out_tok {
                        format!(
                            "✦ 上下文已压缩（{} → {}）",
                            format_compact_tokens(pre_tok),
                            format_compact_tokens(out_tok)
                        )
                    } else if out_tok > 0 {
                        format!("✦ 上下文已压缩（当前 {}）", format_compact_tokens(out_tok))
                    } else {
                        "✦ 上下文已压缩".to_owned()
                    };
                    out.push(ChatMessage {
                        id: format!("a-compact-{seq}"),
                        role: "assistant".to_owned(),
                        text: summary_text,
                        thinking: String::new(),
                        tools: Vec::new(),
                    });
                }
            }
            _ => {}
        }
    }

    if ctx.context_tokens > 0 {
        if ctx.context_window == 0 {
            ctx.context_window = infer_context_window(&ctx.model, 1_000_000);
        }
        ctx.context_percent = ((ctx.context_tokens.saturating_mul(100)) / ctx.context_window.max(1))
            .clamp(1, 100) as i32;
    }

    let messages = if out.len() > 80 {
        out.split_off(out.len() - 80)
    } else {
        out
    };
    ctx.turn_count = messages.len() as u32;
    ParsedTranscript {
        messages,
        context: ctx,
        activities: activities.finish(),
        compacting,
        compacted_freshly,
    }
}

fn format_compact_tokens(tokens: u64) -> String {
    if tokens >= 1_000_000 {
        format!("{:.1}M", tokens as f64 / 1_000_000.0)
    } else if tokens >= 1_000 {
        format!("{:.1}K", tokens as f64 / 1_000.0)
    } else {
        format!("{tokens}")
    }
}

fn tail_indicates_compacting(raw_tail: &str) -> bool {
    raw_tail.lines().rev().take(12).any(|line| {
        let lower = line.to_ascii_lowercase();
        if lower.contains("complete")
            || lower.contains("done")
            || lower.contains("finished")
            || lower.contains("已压缩")
            || lower.contains("压缩完成")
        {
            return false;
        }
        lower.contains("compacting")
            || lower.contains("summarizing conversation")
            || lower.contains("正在压缩上下文")
    })
}

/// Extract live Context % and model name hints from bottom terminal status lines
/// (e.g. `Gemini 4 Neon high · ~/RustProject · Context 12% used`).
fn enrich_context_from_status_bar(ctx: &mut ChatContextInfo, raw_tail: &str, agent_kind: &str) {
    let is_codex = agent_kind.to_ascii_lowercase().contains("codex");
    if is_codex {
        codex_status::read_footer(ctx, raw_tail);
    }
    let lines: Vec<&str> = raw_tail.lines().rev().take(10).collect();
    for line in lines {
        let lower = line.to_ascii_lowercase();
        if let Some(idx) = lower.find("context ") {
            let after = &line[idx + "context ".len()..];
            if let Some(pct) = parse_leading_percent(after) {
                ctx.context_percent = pct.min(100) as i32;
                if ctx.context_window == 0 && ctx.context_tokens > 0 && pct > 0 {
                    ctx.context_window = ctx.context_tokens.saturating_mul(100) / u64::from(pct);
                }
            }
        } else if let Some(idx) = lower.find("% left") {
            let before = &line[..idx];
            if let Some(left) = parse_trailing_number(before) {
                ctx.context_percent = (100u32.saturating_sub(left.min(100))) as i32;
            }
        }

        // Detect active permission / collaboration mode from status bar text.
        if lower.contains("bypass permissions")
            || lower.contains("danger-full-access")
            || lower.contains("full access")
            || lower.contains("yolo")
        {
            ctx.permission_mode = "yolo".to_owned();
        } else if lower.contains("plan mode") {
            ctx.permission_mode = "plan".to_owned();
        } else if lower.contains("accept edits") {
            ctx.permission_mode = "accept_edits".to_owned();
        } else if lower.contains("auto-approve") || lower.contains("full-auto") {
            if ctx.permission_mode != "yolo" {
                ctx.permission_mode = "auto".to_owned();
            }
        }

        // Extract model segment from `ModelName · ~/dir · Context ...`.
        // When the live status bar explicitly indicates Orchestrator mode, prefer that over an
        // underlying executor model recorded on the last transcript turn (e.g. `gemini-4-hydrogen-high`).
        if !is_codex && line.contains(" · ") {
            if let Some(first) = line.split(" · ").next() {
                let cand = first.trim();
                let cand_lower = cand.to_ascii_lowercase();
                let is_status_bar_line = lower.contains("context ")
                    || lower.contains("% left")
                    || lower.contains("ctx ")
                    || line.contains(" · ~/")
                    || line.contains(" · /");
                if !cand.is_empty() && cand.len() <= 56 {
                    if is_status_bar_line && cand_lower.starts_with("orchestrator") {
                        ctx.model = cand.to_owned();
                    } else if ctx.model.is_empty()
                        && (cand_lower.contains("orchestrator")
                            || cand_lower.contains("gemini")
                            || cand_lower.contains("claude")
                            || cand_lower.contains("gpt")
                            || cand_lower.contains("sonnet")
                            || cand_lower.contains("opus")
                            || cand_lower.contains("o3")
                            || cand_lower.contains("codex"))
                    {
                        ctx.model = cand.to_owned();
                    }
                }
            }
        }
    }
}

pub fn detect_permission_mode_from_command(cmd: &str) -> String {
    let lower = cmd.to_ascii_lowercase();
    let has_force_short_flag = lower.split_whitespace().any(|tok| tok == "-f");
    if lower.contains("--dangerously-skip-permissions")
        || lower.contains("--dangerously-bypass-approvals-and-sandbox")
        || lower.contains("--yolo")
        || lower.contains("--force")
        || has_force_short_flag
        || lower.contains("bypasspermissions")
        || lower.contains("danger-full-access")
    {
        return "yolo".to_owned();
    }
    if lower.contains("--full-auto")
        || lower.contains("--permission-mode auto")
        || lower.contains("--auto-review")
    {
        return "auto".to_owned();
    }
    if lower.contains("--permission-mode plan")
        || lower.contains("--mode=plan")
        || lower.contains("--mode plan")
        || lower.split_whitespace().any(|tok| tok == "--plan")
    {
        return "plan".to_owned();
    }
    if lower.contains("--permission-mode acceptedits") {
        return "accept_edits".to_owned();
    }
    String::new()
}

pub fn normalize_permission_mode(raw: &str) -> String {
    let lower = raw.trim().to_ascii_lowercase();
    match lower.as_str() {
        "never" | "yolo" | "bypass" | "bypasspermissions" | "danger-full-access" => "yolo".to_owned(),
        "auto" | "full-auto" | "on-request" => "auto".to_owned(),
        "plan" => "plan".to_owned(),
        "acceptedits" | "accept_edits" => "accept_edits".to_owned(),
        "" => String::new(),
        other => other.to_owned(),
    }
}

/// Detect active interactive TUI selector menus (e.g. `/model` picker, `/resume`,
/// `ask_question`, or tool approval dialogs) in the bottom viewport of `raw_tail`.
#[cfg(test)]
pub fn parse_interactive_prompt(raw_tail: &str) -> Option<InteractivePrompt> {
    parse_interactive_prompt_for_status(raw_tail, "idle")
}

pub fn parse_interactive_prompt_for_status(raw_tail: &str, status: &str) -> Option<InteractivePrompt> {
    let non_empty: Vec<&str> = raw_tail
        .lines()
        .map(str::trim_end)
        .filter(|l| !l.trim().is_empty())
        .collect();
    if non_empty.len() < 2 {
        return None;
    }

    let start = non_empty.len().saturating_sub(28);
    let window = &non_empty[start..];

    // Find the last line with a selector cursor marker (`❯`, `›`, `▸`, or `> ` with text)
    let mut cursor_pos: Option<usize> = None;
    for (idx, line) in window.iter().enumerate().rev() {
        if is_box_border(line) {
            continue;
        }
        if let Some((body, num_key)) = parse_cursor_option(line) {
            // Skip plain prompt box line like `> ` with nothing after it, or normal chat input lines between two `───` borders.
            let prev_border = idx > 0 && is_box_border(window[idx - 1]);
            let next_border = idx + 1 < window.len() && is_box_border(window[idx + 1]);
            if prev_border && next_border {
                continue;
            }
            // Skip unindented shell prompts (e.g. Starship `user in 🌐 host in ~/dir` followed by `❯ agy ...`)
            let leading_spaces = line.len() - line.trim_start().len();
            if num_key.is_empty() && leading_spaces == 0 {
                if looks_like_shell_launch_command(&body) {
                    continue;
                }
                if idx > 0 && looks_like_shell_prompt_header(window[idx - 1]) {
                    continue;
                }
            }
            cursor_pos = Some(idx);
            break;
        }
    }
    let cursor_idx = cursor_pos?;

    // Expand upwards & downwards around `cursor_idx` to gather contiguous menu options.
    let mut top = cursor_idx;
    while top > 0 {
        let prev = window[top - 1];
        if is_box_border(prev) || is_nav_hint(prev) {
            break;
        }
        if parse_unselected_option(prev).is_some() {
            top -= 1;
        } else {
            break;
        }
    }

    let mut bottom = cursor_idx;
    while bottom + 1 < window.len() {
        let next = window[bottom + 1];
        if is_box_border(next) || is_nav_hint(next) {
            break;
        }
        if parse_unselected_option(next).is_some() {
            bottom += 1;
        } else {
            break;
        }
    }

    let count = bottom - top + 1;
    if count < 2 || count > 18 {
        return None;
    }

    // If an active idle prompt box or idle agent footer sits BELOW the candidate menu,
    // this candidate is stale scrollback above the prompt, NOT an active interactive menu.
    if has_active_idle_prompt_below(&window[(bottom + 1)..]) {
        return None;
    }

    let mut options = Vec::with_capacity(count);
    let mut selected_index = 0usize;
    for (offset, line) in window[top..=bottom].iter().enumerate() {
        if let Some((label, num_key)) = parse_cursor_option(line) {
            selected_index = offset;
            options.push(InteractiveOption {
                index: offset,
                label,
                selected: true,
                number_key: num_key,
            });
        } else if let Some((label, num_key)) = parse_unselected_option(line) {
            options.push(InteractiveOption {
                index: offset,
                label,
                selected: false,
                number_key: num_key,
            });
        }
    }

    if options.len() < 2 {
        return None;
    }

    // Grab title line directly above options (skipping box borders)
    let mut title = String::new();
    for line in window[..top].iter().rev() {
        let t = line.trim();
        if t.is_empty() || is_box_border(line) {
            continue;
        }
        title = truncate_chars(t, 88);
        break;
    }

    // Grab navigation hint below options if present
    let mut hint = String::new();
    for line in &window[(bottom + 1)..] {
        if is_nav_hint(line) {
            hint = truncate_chars(line.trim(), 80);
            break;
        }
    }

    // Strict guard against false positives (shell prompts, ASCII banners, Markdown lists):
    // Require genuine interactive menu evidence — never trigger on `❯` + indented lines alone.
    let has_strong_cursor = window[cursor_idx]
        .trim_start()
        .starts_with(|c| matches!(c, '❯' | '›' | '▸'));
    let has_numbers = options.iter().filter(|o| !o.number_key.is_empty()).count() >= 2;
    let has_hint = !hint.is_empty();
    let is_waiting = matches!(status, "waiting" | "blocked");
    let lower_title = title.to_ascii_lowercase();
    let title_is_prompt = title.ends_with('?')
        || title.ends_with('？')
        || lower_title.contains("select ")
        || lower_title.contains("choose ")
        || lower_title.contains("trust");

    let valid_menu = has_hint
        || (has_numbers && (is_waiting || has_strong_cursor || title_is_prompt))
        || (is_waiting && has_strong_cursor);
    if !valid_menu {
        return None;
    }

    Some(InteractivePrompt {
        title: if title.is_empty() {
            "请选择一项".to_owned()
        } else {
            title
        },
        hint,
        selected_index,
        options,
    })
}

fn contains_banner_or_block_art(s: &str) -> bool {
    s.chars().any(|c| {
        matches!(
            c,
            '\u{2580}'..='\u{259F}' // Unicode Block Elements (▀ ▄ █ ▌ ▐ ░ ▒ ▓ etc.)
                | '■'
                | '□'
                | '▪'
                | '▫'
        )
    })
}

fn looks_like_shell_prompt_header(line: &str) -> bool {
    let t = line.trim();
    if t.is_empty() {
        return false;
    }
    // Starship / Powerlevel10k / standard bash/zsh/fish shell headers:
    // `user in 🌐 host in ~/dir`, `user@host:~/dir`, `[user@host dir]$`, or unindented prompt ending with `$ ` / `% ` / `# `
    (t.contains(" in ") && (t.contains("~/") || t.contains(" /") || t.contains('🌐')))
        || (t.contains('@') && (t.contains(":~") || t.contains(":/") || (t.starts_with('[') && t.contains(']'))))
        || t.ends_with('$')
        || t.ends_with('%')
        || (t.ends_with('#') && !t.starts_with('#'))
        || t.contains("$ ")
        || t.contains("% ")
}

fn looks_like_shell_launch_command(body: &str) -> bool {
    let lower = body.trim().to_ascii_lowercase();
    for prefix in [
        "agy ",
        "claude ",
        "codex ",
        "cursor ",
        "cursor-agent ",
        "herdr ",
        "cd ",
        "export ",
        "sudo ",
        "ssh ",
        "git ",
        "cargo ",
        "npm ",
        "pnpm ",
        "python ",
        "python3 ",
    ] {
        if lower.starts_with(prefix) {
            return true;
        }
    }
    matches!(lower.as_str(), "agy" | "claude" | "codex" | "cursor" | "cursor-agent")
}

fn has_active_idle_prompt_below(trailing: &[&str]) -> bool {
    for (idx, line) in trailing.iter().enumerate() {
        let lower = line.to_ascii_lowercase();
        if lower.contains("? for shortcuts")
            || lower.contains("shift+tab to cycle")
            || lower.contains("auto mode:")
        {
            return true;
        }
        // Check for standard bottom input bar: `───` + `> ...` / `❯` / `›` + `───`
        let trimmed = line.trim_start();
        let is_prompt_bar = trimmed == ">"
            || trimmed == "❯"
            || trimmed == "›"
            || trimmed.starts_with("> ")
            || trimmed.starts_with("❯ ")
            || trimmed.starts_with("› ");
        if is_prompt_bar {
            let prev_border = idx > 0 && is_box_border(trailing[idx - 1]);
            let next_border = idx + 1 < trailing.len() && is_box_border(trailing[idx + 1]);
            if prev_border && next_border {
                return true;
            }
        }
    }
    false
}

fn is_box_border(line: &str) -> bool {
    let t = line.trim();
    !t.is_empty() && t.chars().all(|c| "─━═╭╮╰╯│┃┌┐└┘├┤┬┴┼ ".contains(c))
}

fn is_nav_hint(line: &str) -> bool {
    let lower = line.to_ascii_lowercase();
    lower.contains("to navigate")
        || lower.contains("↑/↓ navigate")
        || lower.contains("enter to select")
        || lower.contains("enter to confirm")
        || lower.contains("enter confirm")
        || lower.contains("enter select")
        || lower.contains("enter continue")
        || lower.contains("enter to submit")
        || lower.contains("esc to cancel")
        || lower.contains("esc skip")
        || lower.contains("tab amend")
        || lower.contains("tab complete")
        || lower.contains("↑/↓")
        || lower.contains("↑↓")
        || lower.contains("use arrow")
        || lower.contains("press enter")
}

fn parse_cursor_option(line: &str) -> Option<(String, String)> {
    let trimmed = line.trim_start();
    let rest = trimmed
        .strip_prefix("❯ ")
        .or_else(|| trimmed.strip_prefix("› "))
        .or_else(|| trimmed.strip_prefix("▸ "))
        .or_else(|| trimmed.strip_prefix("> "))?;
    let body = rest.trim();
    if body.is_empty() || body.len() > 140 || contains_banner_or_block_art(body) {
        return None;
    }
    Some(split_option_number(body))
}

fn parse_unselected_option(line: &str) -> Option<(String, String)> {
    // Must not start with cursor marker; usually indented OR numbered (`1. `, `2. `, `[ ] `)
    let trimmed = line.trim_start();
    if trimmed.is_empty() || trimmed.len() > 140 || contains_banner_or_block_art(trimmed) {
        return None;
    }
    if trimmed.starts_with("❯ ")
        || trimmed.starts_with("› ")
        || trimmed.starts_with("▸ ")
        || trimmed.starts_with("● ")
        || trimmed.starts_with("○ ")
        || trimmed.starts_with("└ ")
        || trimmed.starts_with("⎿ ")
        || trimmed.starts_with("⚠ ")
        || trimmed.starts_with("Tip:")
        || trimmed.contains("Context ")
    {
        return None;
    }
    let leading_spaces = line.len() - trimmed.len();
    let (label, num_key) = split_option_number(trimmed);
    if !num_key.is_empty() {
        return Some((label, num_key));
    }
    if leading_spaces >= 2 {
        return Some((label, String::new()));
    }
    None
}

fn split_option_number(body: &str) -> (String, String) {
    let bytes = body.as_bytes();
    let mut digits = 0;
    while digits < bytes.len() && bytes[digits].is_ascii_digit() && digits < 2 {
        digits += 1;
    }
    if digits > 0
        && digits + 1 < bytes.len()
        && (bytes[digits] == b'.' || bytes[digits] == b')')
        && bytes[digits + 1] == b' '
    {
        let key = body[..digits].to_owned();
        let rest = body[digits + 2..].trim().to_owned();
        if !rest.is_empty() {
            return (rest, key);
        }
    }
    (body.to_owned(), String::new())
}

fn parse_leading_percent(s: &str) -> Option<u32> {
    let trimmed = s.trim_start();
    let digits: String = trimmed.chars().take_while(|c| c.is_ascii_digit()).collect();
    if digits.is_empty() {
        return None;
    }
    let rest = &trimmed[digits.len()..];
    if rest.starts_with('%') {
        digits.parse::<u32>().ok()
    } else {
        None
    }
}

fn parse_trailing_number(s: &str) -> Option<u32> {
    let trimmed = s.trim_end();
    let digits_rev: String = trimmed
        .chars()
        .rev()
        .take_while(|c| c.is_ascii_digit())
        .collect();
    if digits_rev.is_empty() {
        return None;
    }
    let digits: String = digits_rev.chars().rev().collect();
    digits.parse::<u32>().ok()
}

fn infer_context_window(model: &str, default_window: u64) -> u64 {
    let lower = model.to_ascii_lowercase();
    if lower.contains("1m") || lower.contains("gemini") {
        1_000_000
    } else if lower.contains("claude") {
        200_000
    } else if lower.contains("gpt-") || lower.contains("codex") {
        272_000
    } else {
        default_window
    }
}

fn extract_toml_string_value(line: &str) -> Option<String> {
    let (_, rhs) = line.split_once('=')?;
    let trimmed = rhs.trim();
    if let Some(inner) = trimmed.strip_prefix('"').and_then(|s| s.strip_suffix('"')) {
        if !inner.is_empty() {
            return Some(inner.to_owned());
        }
    }
    if let Some(inner) = trimmed.strip_prefix('\'').and_then(|s| s.strip_suffix('\'')) {
        if !inner.is_empty() {
            return Some(inner.to_owned());
        }
    }
    None
}

fn push_unique(list: &mut Vec<String>, item: &str) {
    if !item.is_empty() && !list.iter().any(|x| x == item) {
        list.push(item.to_owned());
    }
}

fn append_assistant_part(
    out: &mut Vec<ChatMessage>,
    seq: &mut usize,
    text: &str,
    thinking: &str,
    tools: Vec<ChatToolCall>,
) {
    if text.is_empty() && thinking.is_empty() && tools.is_empty() {
        return;
    }
    if let Some(last) = out.last_mut().filter(|m| m.role == "assistant") {
        if !thinking.is_empty() {
            if !last.thinking.is_empty() {
                last.thinking.push('\n');
            }
            last.thinking.push_str(thinking);
        }
        last.tools.extend(tools);
        if !text.is_empty() {
            if !last.text.is_empty() {
                last.text.push_str("\n\n");
            }
            last.text.push_str(text);
        }
        return;
    }
    *seq += 1;
    out.push(ChatMessage {
        id: format!("x-{}", *seq),
        role: "assistant".to_owned(),
        text: text.to_owned(),
        thinking: thinking.to_owned(),
        tools,
    });
}

pub fn parse_terminal_into_chat(plain_text: &str) -> Vec<ChatMessage> {
    let mut messages: Vec<ChatMessage> = Vec::new();
    let mut current_role = "assistant";
    let mut current_lines: Vec<String> = Vec::new();
    let mut seq = 0usize;

    let flush = |msgs: &mut Vec<ChatMessage>, role: &str, lines: &mut Vec<String>, seq: &mut usize| {
        let body = lines.join("\n").trim().to_owned();
        lines.clear();
        if !body.is_empty() {
            *seq += 1;
            msgs.push(ChatMessage {
                id: format!("t-{}", *seq),
                role: role.to_owned(),
                text: body,
                thinking: String::new(),
                tools: Vec::new(),
            });
        }
    };

    for raw_line in plain_text.lines() {
        let line = raw_line.trim_end();
        let trimmed = line.trim_start();
        if trimmed.chars().all(|c| "─━═╭╮╰╯│┃┌┐└┘├┤┬┴┼ ".contains(c)) && !trimmed.is_empty() {
            continue;
        }
        if let Some(prompt_body) = trimmed
            .strip_prefix("❯ ")
            .or_else(|| trimmed.strip_prefix("› "))
            .or_else(|| trimmed.strip_prefix("> "))
        {
            let p = prompt_body.trim();
            if !p.is_empty() {
                flush(&mut messages, current_role, &mut current_lines, &mut seq);
                seq += 1;
                messages.push(ChatMessage {
                    id: format!("t-{seq}"),
                    role: "user".to_owned(),
                    text: p.to_owned(),
                    thinking: String::new(),
                    tools: Vec::new(),
                });
                current_role = "assistant";
                continue;
            }
        }
        let cleaned = trimmed
            .strip_prefix("⏺ ")
            .or_else(|| trimmed.strip_prefix("● "))
            .unwrap_or(line);
        current_lines.push(cleaned.to_owned());
    }
    flush(&mut messages, current_role, &mut current_lines, &mut seq);
    messages
}

fn clean_user_wrapper(text: &str) -> String {
    let trimmed = text.trim();
    if trimmed.starts_with("<system-reminder>") && trimmed.ends_with("</system-reminder>") {
        return String::new();
    }
    if trimmed.starts_with("<local-command-caveat>") {
        return String::new();
    }
    trimmed.to_owned()
}

fn is_internal_agy_worker_model(model: &str) -> bool {
    let lower = model.trim().to_ascii_lowercase();
    if lower.is_empty() {
        return true;
    }
    lower.contains("-worker") || lower.contains("_worker") || lower.ends_with("worker")
}

fn extract_agy_user_settings_model(content: &str) -> Option<String> {
    let after_request = if let Some(end_req) = content.find("</USER_REQUEST>") {
        &content[end_req + "</USER_REQUEST>".len()..]
    } else {
        content
    };
    let start = after_request.find("<USER_SETTINGS_CHANGE>")?;
    let rest = &after_request[start + "<USER_SETTINGS_CHANGE>".len()..];
    let block = rest.split("</USER_SETTINGS_CHANGE>").next().unwrap_or(rest);
    let needle = "changed setting `Model Selection` from ";
    for line in block.lines() {
        if let Some(idx) = line.find(needle) {
            let after_from = &line[idx + needle.len()..];
            if let Some((_, rhs)) = after_from.split_once(" to ") {
                let candidate = rhs
                    .split(". ")
                    .next()
                    .unwrap_or(rhs)
                    .trim()
                    .trim_end_matches('.');
                if !candidate.is_empty()
                    && !candidate.eq_ignore_ascii_case("None")
                    && !is_internal_agy_worker_model(candidate)
                {
                    return Some(candidate.to_owned());
                }
            }
        }
    }
    None
}

fn extract_agy_user_request(content: &str) -> String {
    if let Some(start) = content.find("<USER_REQUEST>") {
        let rest = &content[start + "<USER_REQUEST>".len()..];
        if let Some(end) = rest.find("</USER_REQUEST>") {
            return rest[..end].trim().to_owned();
        }
        return rest.trim().to_owned();
    }
    let trimmed = content.trim();
    if trimmed.starts_with("<CONTEXT_SUMMARY>") || trimmed.starts_with("<ADDITIONAL_METADATA>") {
        return String::new();
    }
    trimmed.to_owned()
}

fn unquote_possible_json_string(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.starts_with('"') && trimmed.ends_with('"') && trimmed.len() >= 2 {
        if let Ok(unquoted) = serde_json::from_str::<String>(trimmed) {
            return unquoted;
        }
    }
    trimmed.to_owned()
}

fn summarize_tool_input(input: Option<&Value>) -> String {
    let Some(obj) = input.and_then(Value::as_object) else {
        return String::new();
    };
    for key in [
        "toolSummary",
        "CommandLine",
        "Path",
        "command",
        "cmd",
        "file_path",
        "path",
        "pattern",
        "query",
        "url",
        "description",
    ] {
        if let Some(v) = obj.get(key).and_then(Value::as_str) {
            let cleaned = unquote_possible_json_string(v);
            if !cleaned.trim().is_empty() {
                return truncate_chars(cleaned.trim(), 72);
            }
        }
    }
    String::new()
}

fn format_tool_input_detail(input: Option<&Value>) -> String {
    let Some(val) = input else {
        return String::new();
    };
    if let Some(obj) = val.as_object() {
        if obj.is_empty() {
            return String::new();
        }
        let mut lines = Vec::new();
        // Priority keys first for clean readability
        let priority = [
            "CommandLine",
            "command",
            "cmd",
            "Path",
            "file_path",
            "path",
            "query",
            "pattern",
            "url",
            "Target",
            "old_string",
            "Replacement",
            "new_string",
            "Content",
            "content",
        ];
        for key in priority {
            if let Some(v) = obj.get(key) {
                append_formatted_arg(&mut lines, key, v);
            }
        }
        for (k, v) in obj {
            if priority.contains(&k.as_str()) || k == "WaitMsBeforeAsync" || k == "NotificationTimeoutSeconds" {
                continue;
            }
            append_formatted_arg(&mut lines, k, v);
        }
        if !lines.is_empty() {
            return truncate_detail(&lines.join("\n"), 16_000);
        }
    }
    match serde_json::to_string_pretty(val) {
        Ok(pretty) => truncate_detail(&pretty, 16_000),
        Err(_) => String::new(),
    }
}

fn append_formatted_arg(lines: &mut Vec<String>, key: &str, v: &Value) {
    let text = match v {
        Value::String(s) => unquote_possible_json_string(s),
        Value::Null => return,
        other => other.to_string(),
    };
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return;
    }
    let bounded = truncate_detail(trimmed, 6_000);
    if bounded.contains('\n') {
        lines.push(format!("{key}:\n{bounded}"));
    } else {
        lines.push(format!("{key}: {bounded}"));
    }
}

fn extract_tool_result_text(content: Option<&Value>) -> String {
    let Some(val) = content else {
        return String::new();
    };
    match val {
        Value::String(s) => truncate_detail(s.trim(), 12_000),
        Value::Array(arr) => {
            let mut parts = Vec::new();
            for item in arr {
                if let Some(t) = item.get("text").and_then(Value::as_str) {
                    if !t.trim().is_empty() {
                        parts.push(t.trim().to_owned());
                    }
                } else if let Some(s) = item.as_str() {
                    if !s.trim().is_empty() {
                        parts.push(s.trim().to_owned());
                    }
                }
            }
            truncate_detail(&parts.join("\n"), 12_000)
        }
        other => truncate_detail(&other.to_string(), 12_000),
    }
}

fn infer_tool_output_status(output: &str, explicit_err: bool) -> String {
    if explicit_err {
        return "error".to_owned();
    }
    if let Some(pos) = output.find("Command exited with code ") {
        let rest = &output[pos + "Command exited with code ".len()..];
        let code: String = rest.chars().take_while(|c| c.is_ascii_digit() || *c == '-').collect();
        if !code.is_empty() && code != "0" {
            return "error".to_owned();
        }
    }
    if output.is_empty() {
        String::new()
    } else {
        "done".to_owned()
    }
}

fn truncate_detail(s: &str, max_chars: usize) -> String {
    let mut out = String::new();
    for (idx, ch) in s.chars().enumerate() {
        if idx >= max_chars {
            out.push_str("\n… (内容过长已截断)");
            break;
        }
        out.push(ch);
    }
    out
}

fn truncate_chars(s: &str, max_chars: usize) -> String {
    let mut out = String::new();
    for (idx, ch) in s.chars().enumerate() {
        if idx >= max_chars {
            out.push('…');
            break;
        }
        out.push(if ch == '\n' { ' ' } else { ch });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_claude_jsonl_turns_and_context() {
        let sample = r#"
{"type":"user","cwd":"/repo","sessionId":"s-1","message":{"role":"user","content":"帮我检查一下 Cargo.toml"}}
{"type":"assistant","message":{"model":"claude-sonnet-4-6","usage":{"input_tokens":1200,"cache_read_input_tokens":38800,"output_tokens":320},"role":"assistant","content":[{"type":"thinking","thinking":"Checking manifest"},{"type":"tool_use","name":"Read","input":{"file_path":"Cargo.toml"}}]}}
{"type":"assistant","message":{"model":"claude-sonnet-4-6","usage":{"input_tokens":1500,"cache_read_input_tokens":38500,"output_tokens":180},"role":"assistant","content":[{"type":"text","text":"已经检查完毕，依赖正常。"}]}}
"#;
        let parsed = parse_claude_jsonl_full(sample);
        assert_eq!(parsed.messages.len(), 2);
        assert_eq!(parsed.messages[0].role, "user");
        assert_eq!(parsed.messages[1].tools[0].name, "Read");
        assert_eq!(parsed.context.model, "claude-sonnet-4-6");
        assert_eq!(parsed.context.context_tokens, 40_000);
        assert_eq!(parsed.context.context_percent, 20);
        assert_eq!(parsed.context.output_tokens, 500);
    }

    #[test]
    fn parses_codex_jsonl_turns_and_context() {
        let sample = r#"
{"type":"turn_context","payload":{"model":"gpt-6.2-sol","approval_policy":"never","cwd":"/work"}}
{"type":"event_msg","payload":{"type":"token_count","info":{"model_context_window":200000,"last_token_usage":{"input_tokens":50000},"total_token_usage":{"output_tokens":900}}}}
{"type":"event_msg","payload":{"type":"user_message","message":"Run tests"}}
{"type":"response_item","payload":{"type":"function_call","name":"exec_command","arguments":"{\"cmd\":\"cargo test\"}"}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All 6 tests passed!"}}
"#;
        let parsed = parse_codex_jsonl_full(sample);
        assert_eq!(parsed.messages.len(), 2);
        assert_eq!(parsed.context.model, "gpt-6.2-sol");
        assert_eq!(parsed.context.permission_mode, "never");
        assert_eq!(parsed.context.context_tokens, 50_000);
        assert_eq!(parsed.context.context_percent, 25);
        assert_eq!(parsed.context.output_tokens, 900);
    }

    #[test]
    fn parses_agy_jsonl_and_status_bar() {
        let sample = r#"
{"step_index":734,"source":"USER_EXPLICIT","type":"USER_INPUT","content":"<USER_REQUEST>\n我现在这个机器没有herdr core吗？\n</USER_REQUEST>\n<ADDITIONAL_METADATA>\nnow\n</ADDITIONAL_METADATA>"}
{"step_index":735,"source":"MODEL","type":"PLANNER_RESPONSE","model":"gemini-4-neon-high","input_tokens":2488,"cache_read_tokens":122643,"output_tokens":935,"thinking":"Inspecting host","tool_calls":[{"name":"run_command","args":{"CommandLine":"\"which herdr\"","toolSummary":"\"Check local herdr\""}}]}
{"step_index":736,"source":"MODEL","type":"GENERIC","status":"DONE","content":"Command exited with code 0.\n/usr/bin/herdr"}
{"step_index":737,"source":"MODEL","type":"PLANNER_RESPONSE","model":"gemini-4-neon-high","input_tokens":2500,"cache_read_tokens":123000,"output_tokens":400,"thinking":"Ready to answer","content":"查了一下，本机装的是 **herdr 0.9.5**。"}
"#;
        let mut parsed = parse_agy_jsonl_full(sample);
        enrich_context_from_status_bar(
            &mut parsed.context,
            "Gemini 4 Neon high · ~/RustProject · Context 12% used · (129k)",
            "agy",
        );
        assert_eq!(parsed.messages.len(), 2);
        assert_eq!(parsed.messages[1].tools[0].summary, "Check local herdr");
        assert!(parsed.messages[1].tools[0].input_detail.contains("which herdr"));
        assert!(parsed.messages[1].tools[0].output_detail.contains("/usr/bin/herdr"));
        assert_eq!(parsed.messages[1].tools[0].status, "done");
        assert_eq!(parsed.context.model, "gemini-4-neon-high");
        assert_eq!(parsed.context.context_tokens, 125_500);
        assert_eq!(parsed.context.context_percent, 12);
        assert_eq!(parsed.context.output_tokens, 1335);
    }

    #[test]
    fn parses_tui_interactive_model_and_approval_menus() {
        let approval = "\
Do you want to run `cargo test`?
❯ 1. Yes, allow once
  2. Yes, allow for this session
  3. No, cancel
Use ↑/↓ to navigate, Enter to select, Esc to cancel";
        let prompt = parse_interactive_prompt(approval).expect("should detect approval menu");
        assert_eq!(prompt.title, "Do you want to run `cargo test`?");
        assert_eq!(prompt.selected_index, 0);
        assert_eq!(prompt.options.len(), 3);
        assert_eq!(prompt.options[0].number_key, "1");
        assert_eq!(prompt.options[1].label, "Yes, allow for this session");

        let model_menu = "\
Select model
  gemini-4-neon-high
❯ claude-opus-5-5-high
  claude-sonnet-5-5-high
Enter to confirm · Esc to cancel";
        let m_prompt = parse_interactive_prompt(model_menu).expect("should detect model menu");
        assert_eq!(m_prompt.selected_index, 1);
        assert_eq!(m_prompt.options.len(), 3);
        assert_eq!(m_prompt.options[1].label, "claude-opus-5-5-high");

        // Normal idle prompt bar must NOT false-trigger!
        let normal_idle = "\
● Done!
────────────────────────────────────────────────────────────
> 
────────────────────────────────────────────────────────────
Gemini 4 Neon high · ~/RustProject · Context 12% used";
        assert!(parse_interactive_prompt(normal_idle).is_none());

        // Regression: fresh Agy startup screen with Starship zsh prompt + ASCII banner
        // MUST NEVER trigger an interactive selector menu (both with and without bottom prompt bar).
        let agy_startup_banner = "\
zhengziyi in 🌐 zhengziyi-mini in ~/RustProject
❯ agy --dangerously-skip-permissions

      ▄▀▀▄        Antigravity CLI 1.5.13
     ▀▀▀▀▀▀       yizizheng0117@gmail.com (Google AI Ultra)
    ▀▀▀▀▀▀▀▀      Gemini 4 Neon (High)
   ▄▀▀    ▀▀▄     ~/RustProject
  ▄▀▀      ▀▀▄

⚠ Statusline Error
  ⎿  ⚠ Statusline error:
     command failed: exit status 127
────────────────────────────────────────────────────────────────────────────────
> Auto mode: edits & safe commands auto-approved (shift+tab to cycle)
────────────────────────────────────────────────────────────────────────────────";
        assert!(parse_interactive_prompt_for_status(agy_startup_banner, "idle").is_none());

        let agy_mid_startup = "\
zhengziyi in 🌐 zhengziyi-mini in ~/RustProject
❯ agy --dangerously-skip-permissions

      ▄▀▀▄        Antigravity CLI 1.5.13
     ▀▀▀▀▀▀       yizizheng0117@gmail.com (Google AI Ultra)
    ▀▀▀▀▀▀▀▀      Gemini 4 Neon (High)
   ▄▀▀    ▀▀▄     ~/RustProject
  ▄▀▀      ▀▀▄";
        assert!(parse_interactive_prompt_for_status(agy_mid_startup, "idle").is_none());

        // Real Agy trust prompt MUST still be detected.
        let agy_trust = "\
Do you trust the contents of this project?
❯ Yes, I trust this folder
  No, exit
↑/↓ Navigate · enter Confirm";
        let trust = parse_interactive_prompt_for_status(agy_trust, "waiting")
            .expect("should detect real trust prompt");
        assert_eq!(trust.options.len(), 2);
        assert_eq!(trust.selected_index, 0);
        assert_eq!(trust.options[0].label, "Yes, I trust this folder");

        assert!(looks_like_shell_prompt_header("user@host:~/project$ "));
        assert!(looks_like_shell_prompt_header("[user@host project]$ "));
        assert!(looks_like_shell_prompt_header("zhengziyi@mini % "));
    }

    #[test]
    fn structured_transcript_agent_classification_and_yolo_preservation() {
        assert!(is_structured_transcript_agent("agy"));
        assert!(is_structured_transcript_agent("Agy"));
        assert!(is_structured_transcript_agent("Antigravity"));
        assert!(is_structured_transcript_agent("Claude"));
        assert!(is_structured_transcript_agent("Codex"));
        assert!(!is_structured_transcript_agent(""));
        assert!(!is_structured_transcript_agent("shell"));

        let mut ctx = ChatContextInfo {
            permission_mode: detect_permission_mode_from_command(
                "agy --dangerously-skip-permissions",
            ),
            ..Default::default()
        };
        assert_eq!(ctx.permission_mode, "yolo");
        enrich_context_from_status_bar(
            &mut ctx,
            "> Auto mode: edits & safe commands auto-approved (shift+tab to cycle)",
            "agy",
        );
        assert_eq!(ctx.permission_mode, "yolo");
    }

    #[test]
    fn detects_permission_modes_from_command() {
        assert_eq!(
            detect_permission_mode_from_command("agy --dangerously-skip-permissions"),
            "yolo"
        );
        assert_eq!(
            detect_permission_mode_from_command("codex --dangerously-bypass-approvals-and-sandbox"),
            "yolo"
        );
        assert_eq!(
            detect_permission_mode_from_command("claude --permission-mode plan"),
            "plan"
        );
        assert_eq!(
            detect_permission_mode_from_command("codex --full-auto"),
            "auto"
        );
        assert_eq!(
            detect_permission_mode_from_command("cursor-agent --yolo"),
            "yolo"
        );
        assert_eq!(
            detect_permission_mode_from_command("cursor-agent --auto-review"),
            "auto"
        );
        assert_eq!(
            detect_permission_mode_from_command("cursor-agent --plan"),
            "plan"
        );
    }

    #[test]
    fn strict_transcript_binding_never_guesses_global_latest() {
        let mut codex_unbound = HerdrItem {
            id: "p1".into(),
            name: "codex".into(),
            title: "Codex".into(),
            summary: String::new(),
            workspace: "A".into(),
            command: "codex".into(),
            cwd: "/work/project-a".into(),
            pid: None,
            is_agent: true,
            agent_kind: "Codex".into(),
            status: "idle".into(),
            status_message: String::new(),
            progress: None,
            exit_code: None,
            created_ms: 0,
            labels: Default::default(),
            has_explicit_title: false,
        };
        // Without explicit session id or path, Codex & Agy must NOT guess globally newest log.
        assert_eq!(resolve_transcript_locator(&codex_unbound), None);

        let agy_unbound = HerdrItem {
            agent_kind: "Agy".into(),
            ..codex_unbound.clone()
        };
        assert_eq!(resolve_transcript_locator(&agy_unbound), None);

        // With explicit session id, Codex binds strictly to that id.
        codex_unbound
            .labels
            .insert("herdr.transcript.kind".into(), "id".into());
        codex_unbound
            .labels
            .insert("herdr.transcript.value".into(), "sess-a".into());
        assert_eq!(
            resolve_transcript_locator(&codex_unbound),
            Some(TranscriptLocator {
                source: "codex_jsonl",
                kind: TranscriptLocatorKind::CodexSessionId("sess-a".into()),
            })
        );
    }

    #[test]
    fn codex_deduplicates_both_event_orders_and_preserves_repeated_user_prompts() {
        // Case 1: response_item FIRST, then event_msg (regression case from v3.8 review)
        let reverse_order = r#"
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Check status"}]}}
{"type":"event_msg","payload":{"type":"user_message","message":"Check status"}}
{"type":"response_item","payload":{"type":"message","role":"assistant","content":[{"type":"output_text","text":"All green!"}]}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All green!"}}
"#;
        let p1 = parse_codex_jsonl_full(reverse_order);
        assert_eq!(p1.messages.len(), 2);
        assert_eq!(p1.messages[0].role, "user");
        assert_eq!(p1.messages[0].text, "Check status");
        assert_eq!(p1.messages[1].role, "assistant");
        assert_eq!(p1.messages[1].text, "All green!");

        // Case 2: event_msg FIRST, then response_item
        let normal_order = r#"
{"type":"event_msg","payload":{"type":"user_message","message":"Check status"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Check status"}]}}
{"type":"event_msg","payload":{"type":"agent_message","message":"All green!"}}
{"type":"response_item","payload":{"type":"message","role":"assistant","content":[{"type":"output_text","text":"All green!"}]}}
"#;
        let p2 = parse_codex_jsonl_full(normal_order);
        assert_eq!(p2.messages.len(), 2);
        assert_eq!(p2.messages[0].text, "Check status");
        assert_eq!(p2.messages[1].text, "All green!");

        // Case 3: User intentionally sends the exact same prompt twice in a row -> keep BOTH!
        let repeated_user = r#"
{"type":"event_msg","payload":{"type":"user_message","message":"ping"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"ping"}]}}
{"type":"event_msg","payload":{"type":"user_message","message":"ping"}}
{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"ping"}]}}
"#;
        let p3 = parse_codex_jsonl_full(repeated_user);
        assert_eq!(p3.messages.len(), 2);
        assert_eq!(p3.messages[0].role, "user");
        assert_eq!(p3.messages[1].role, "user");
        assert_eq!(p3.messages[0].text, "ping");
        assert_eq!(p3.messages[1].text, "ping");
    }

    #[test]
    fn incremental_delta_handles_partial_trailing_jsonl_line() {
        let chunk1 = "{\"type\":\"event_msg\",\"payload\":{\"type\":\"user_message\",\"message\":\"hi\"}}\n{\"type\":\"event_msg\",\"payload\":{\"type\":\"agent_mes";
        let (win1, partial1) = split_complete_lines_window(chunk1, 400_000);
        assert_eq!(parse_codex_jsonl_full(&win1).messages.len(), 1);
        assert!(!partial1.is_empty());

        let chunk2 = "sage\",\"message\":\"hello!\"}}\n";
        let (win2, partial2) = append_delta_window(&win1, &partial1, chunk2, 400_000);
        assert!(partial2.is_empty());
        let parsed = parse_codex_jsonl_full(&win2);
        assert_eq!(parsed.messages.len(), 2);
        assert_eq!(parsed.messages[1].text, "hello!");
    }

    #[test]
    fn tracks_subagents_and_background_tasks_across_harnesses() {
        // 1. Agy background task + subagent + SYSTEM_MESSAGE completion
        let agy_raw = r#"
{"type":"USER_INPUT","content":"Build and inspect"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T09:50:00Z","content":"Launching...","tool_calls":[{"name":"run_command","arguments":{"CommandLine":"gh run watch","toolSummary":"Watch CI build"}},{"name":"invoke_subagent","arguments":{"TypeName":"research","Role":"Codebase Researcher","Prompt":"Survey UI components"}}]}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T09:50:05Z","content":"Tool is running as a background task with task id: conv-1/task-204\nTask Description: gh run watch\nTask logs are available at: file:///tmp/task-204.log"}
{"type":"GENERIC","status":"DONE","created_at":"2026-12-14T09:50:06Z","content":"Launched subagent conversationId=12345678-1234-1234-1234-1234567890ab"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T09:53:00Z","content":"<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-14T09:53:00Z sender=conv-1/task-204 priority=MESSAGE_PRIORITY_HIGH content=Task id \"conv-1/task-204\" finished with result:\nCommand exited with code 0.\nAll green!\n</SYSTEM_MESSAGE>"}
"#;
        let parsed = parse_agy_jsonl_full(agy_raw);
        assert_eq!(parsed.activities.len(), 2);
        // Running subagent sorts first ahead of completed background task!
        assert_eq!(parsed.activities[0].kind, "subagent");
        assert_eq!(parsed.activities[0].status, "running");
        assert_eq!(parsed.activities[0].id, "12345678-1234-1234-1234-1234567890ab");
        assert_eq!(parsed.activities[0].title, "Codebase Researcher");
        assert_eq!(parsed.activities[1].kind, "task");
        assert_eq!(parsed.activities[1].status, "done");
        assert_eq!(parsed.activities[1].log_path, "/tmp/task-204.log");
        assert!(parsed.activities[1].output_preview.contains("All green!"));

        // 2. Claude Code Agent + background Bash
        let claude_raw = r#"
{"type":"assistant","timestamp":"2026-12-14T09:55:00Z","message":{"role":"assistant","content":[{"type":"tool_use","id":"tu_1","name":"Agent","input":{"description":"Explore API","subagent_type":"Explore","prompt":"Find routes"}},{"type":"tool_use","id":"tu_2","name":"Bash","input":{"description":"Run dev server","command":"npm run dev","run_in_background":true}}]}}
{"type":"user","timestamp":"2026-12-14T09:55:20Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"tu_1","content":"Found 12 routes"}]}}
"#;
        let claude_parsed = parse_claude_jsonl_full(claude_raw);
        assert_eq!(claude_parsed.activities.len(), 2);
        assert_eq!(claude_parsed.activities[0].kind, "task");
        assert_eq!(claude_parsed.activities[0].status, "running");
        assert_eq!(claude_parsed.activities[1].kind, "subagent");
        assert_eq!(claude_parsed.activities[1].status, "done");
        assert_eq!(claude_parsed.activities[1].title, "Explore API");
    }

    #[test]
    fn parses_agy_compaction_checkpoint_and_updates_context_immediately() {
        // Phase 1: /compact sent, CHECKPOINT not written yet -> compacting = true
        let pending_raw = r#"
{"type":"PLANNER_RESPONSE","model":"gemini-4-neon-high","input_tokens":5000,"cache_read_tokens":305000,"output_tokens":400,"content":"Done"}
{"type":"USER_INPUT","content":"<USER_REQUEST>\n/compact\n</USER_REQUEST>"}
"#;
        let pending = parse_agy_jsonl_full(pending_raw);
        assert!(pending.compacting);
        assert!(!pending.compacted_freshly);
        assert_eq!(pending.context.context_percent, 31);

        // Phase 2: CHECKPOINT DONE written -> context drops immediately and summary message emitted
        let done_raw = format!(
            "{pending_raw}{}\n",
            r##"{"type":"CHECKPOINT","status":"DONE","input_tokens":312109,"output_tokens":4729,"content":"# Resuming from a compaction"}"##
        );
        let done = parse_agy_jsonl_full(&done_raw);
        assert!(!done.compacting);
        assert!(done.compacted_freshly);
        assert_eq!(done.context.context_tokens, 4729);
        assert_eq!(done.context.context_percent, 1);
        assert!(done.messages.last().unwrap().text.contains("上下文已压缩"));
    }

    #[test]
    fn ignores_completed_file_reads_mentioning_bg_task_id_and_marks_canceled_tasks_killed() {
        let raw = r#"
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T10:50:00Z","tool_calls":[{"name":"read_file","arguments":{"Path":"/tmp/test.rs"}},{"name":"run_command","arguments":{"CommandLine":"gh run watch","toolSummary":"Watch CI"}}]}
{"type":"GENERIC","status":"DONE","created_at":"2026-12-14T10:50:01Z","content":"example: Tool is running as a background task with task id: fake/task-999\nTask Description: test"}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T10:50:02Z","content":"Tool is running as a background task with task id: conv-1/task-2841\nTask Description: gh run watch"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T10:52:00Z","content":"<SYSTEM_MESSAGE>\n[Message] sender=conv-1/task-2841 content=Task id \"conv-1/task-2841\" was canceled with result:\nTool execution was canceled\n</SYSTEM_MESSAGE>"}
"#;
        let parsed = parse_agy_jsonl_full(raw);
        assert_eq!(parsed.activities.len(), 1);
        assert_eq!(parsed.activities[0].id, "conv-1/task-2841");
        assert_eq!(parsed.activities[0].status, "killed");
    }

    #[test]
    fn agy_checkpoint_includes_cache_read_tokens_in_compact_summary() {
        let raw = r##"
{"type":"USER_INPUT","content":"<USER_REQUEST>\n/compact\n</USER_REQUEST>"}
{"type":"CHECKPOINT","status":"DONE","input_tokens":2519,"cache_read_tokens":327426,"output_tokens":5220,"content":"# Resuming from a compaction"}
"##;
        let parsed = parse_agy_jsonl_full(raw);
        let msg = parsed.messages.last().expect("checkpoint summary message");
        assert_eq!(msg.text, "✦ 上下文已压缩（329.9K → 5.2K）");
        assert_eq!(parsed.context.context_tokens, 5220);
        assert_eq!(parsed.context.context_percent, 1);
    }

    #[test]
    fn tail_compacting_detects_active_and_ignores_completed_lines() {
        assert!(tail_indicates_compacting("line 1\nCompacting conversation...\n"));
        assert!(tail_indicates_compacting("正在压缩上下文…\n"));
        assert!(!tail_indicates_compacting("Compacting complete.\n> "));
        assert!(!tail_indicates_compacting("✦ 上下文已压缩（329.9K → 5.2K）\n"));
        assert!(!tail_indicates_compacting("上下文压缩完成\n"));
    }

    #[test]
    fn rebinds_schedule_and_workflow_placeholder_ids_when_backgrounded() {
        let raw = r#"
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T11:53:30Z","tool_calls":[{"name":"schedule","arguments":{"DurationSeconds":10,"Prompt":"Check CI runs"}},{"name":"run_workflow","arguments":{"Description":"Batch audit"}}]}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T11:53:30Z","content":"Tool is running as a background task with task id: conv-1/task-207\nTask Description: Timer: 10s, Prompt: Check CI runs\nTask logs are available at: file:///tmp/task-207.log"}
{"type":"GENERIC","status":"RUNNING","created_at":"2026-12-14T11:53:31Z","content":"Tool is running as a background task with task id: conv-1/task-208\nTask Description: Batch audit\nTask logs are available at: file:///tmp/task-208.log"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T11:53:40Z","content":"<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-14T11:53:40Z sender=conv-1/task-207 priority=HIGH content=Check CI runs\n</SYSTEM_MESSAGE>"}
{"type":"SYSTEM_MESSAGE","status":"DONE","created_at":"2026-12-14T11:53:45Z","content":"<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-14T11:53:45Z sender=conv-1/task-208 priority=NORMAL content=Task id \"conv-1/task-208\" finished with result:\nAudit complete\n</SYSTEM_MESSAGE>"}
"#;
        let parsed = parse_agy_jsonl_full(raw);
        assert_eq!(parsed.activities.len(), 2);
        assert!(parsed.activities.iter().all(|a| a.status == "done"));
        let sched = parsed
            .activities
            .iter()
            .find(|a| a.id == "conv-1/task-207")
            .expect("schedule rebound to task-207");
        assert_eq!(sched.kind, "schedule");
        assert_eq!(sched.title, "定时 10s");
        assert_eq!(sched.log_path, "/tmp/task-207.log");

        let wf = parsed
            .activities
            .iter()
            .find(|a| a.id == "conv-1/task-208")
            .expect("workflow rebound to task-208");
        assert_eq!(wf.kind, "workflow");
        assert_eq!(wf.title, "Batch audit");
    }

    #[test]
    fn marks_failed_schedule_call_as_error_without_orphan_running_entry() {
        let raw = r#"
{"type":"PLANNER_RESPONSE","created_at":"2026-12-14T11:55:00Z","tool_calls":[{"name":"schedule","arguments":{"DurationSeconds":10,"Prompt":"Bad timer"}}]}
{"type":"GENERIC","status":"ERROR","created_at":"2026-12-14T11:55:00Z","content":"Invalid schedule arguments"}
"#;
        let parsed = parse_agy_jsonl_full(raw);
        assert_eq!(parsed.activities.len(), 1);
        assert_eq!(parsed.activities[0].status, "error");
    }

    #[test]
    fn status_bar_orchestrator_overrides_raw_executor_model() {
        let mut ctx = ChatContextInfo {
            model: "gemini-4-hydrogen-high".to_owned(),
            ..Default::default()
        };
        enrich_context_from_status_bar(
            &mut ctx,
            "Orchestrator (Gemini 4 Neon) · ~/RustProject/termkite · Context 18% used\n",
            "agy",
        );
        assert_eq!(ctx.model, "Orchestrator (Gemini 4 Neon)");
        assert_eq!(ctx.context_percent, 18);
    }

    #[test]
    fn parses_cursor_jsonl_turns_and_tools() {
        let raw = r#"
{"role":"user","message":{"content":[{"type":"text","text":"<timestamp>2026-12-15 09:00</timestamp>\n<user_query>\nCheck build status\n</user_query>"}]}}
{"role":"assistant","message":{"content":[{"type":"text","text":"Checking now."},{"type":"tool_use","id":"tu1","name":"Shell","input":{"command":"cargo test"}}]}}
{"role":"assistant","message":{"content":[{"type":"text","text":"All tests passed."}]}}
"#;
        let parsed = parse_cursor_jsonl_full(raw);
        assert!(is_structured_transcript_agent("Cursor"));
        assert_eq!(parsed.messages.len(), 2);
        assert_eq!(parsed.messages[0].role, "user");
        assert_eq!(parsed.messages[0].text, "Check build status");
        assert_eq!(parsed.messages[1].role, "assistant");
        assert_eq!(parsed.messages[1].tools.len(), 1);
        assert_eq!(parsed.messages[1].tools[0].name, "Shell");
        assert!(parsed.messages[1].text.contains("Checking now."));
        assert!(parsed.messages[1].text.contains("All tests passed."));
    }

    #[test]
    fn resolves_cursor_transcript_locator_strictly() {
        let mut cursor_item = HerdrItem {
            id: "p9".into(),
            name: "cursor".into(),
            title: "Cursor".into(),
            summary: String::new(),
            workspace: "A".into(),
            command: "cursor-agent".into(),
            cwd: "/work/project-a".into(),
            pid: None,
            is_agent: true,
            agent_kind: "Cursor".into(),
            status: "idle".into(),
            status_message: String::new(),
            progress: None,
            exit_code: None,
            created_ms: 0,
            labels: Default::default(),
            has_explicit_title: false,
        };
        assert_eq!(resolve_transcript_locator(&cursor_item), None);

        cursor_item
            .labels
            .insert("herdr.transcript.kind".into(), "id".into());
        cursor_item
            .labels
            .insert("herdr.transcript.value".into(), "cur-uuid-123".into());
        assert_eq!(
            resolve_transcript_locator(&cursor_item),
            Some(TranscriptLocator {
                source: "cursor_jsonl",
                kind: TranscriptLocatorKind::CursorSessionId("cur-uuid-123".into()),
            })
        );
    }

    #[test]
    fn agy_orchestrator_ignores_internal_worker_model_during_execution() {
        let raw = r#"
{"type":"USER_INPUT","created_at":"2026-12-15T01:00:00Z","content":"<USER_REQUEST>\nFix UI\n</USER_REQUEST>\n<USER_SETTINGS_CHANGE>\nThe user changed setting `Model Selection` from None to Orchestrator (Neon). No need to comment on this change.\n</USER_SETTINGS_CHANGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:05Z","model":"gemini-pro-orchestrator-neon","input_tokens":1000,"cache_read_tokens":2000,"output_tokens":200,"content":"Plan ready."}
{"type":"SYSTEM_MESSAGE","created_at":"2026-12-15T01:00:10Z","content":"<SYSTEM_MESSAGE>\nPlan mode is off: this turn runs on the execution model.\n</SYSTEM_MESSAGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:15Z","model":"gemini-flash-worker-agy","input_tokens":1500,"cache_read_tokens":2500,"output_tokens":180,"content":"Executed edits."}
"#;
        let parsed = parse_agy_jsonl_full(raw);
        assert_eq!(parsed.context.model, "gemini-pro-orchestrator-neon");
        assert!(
            !parsed
                .context
                .available_models
                .iter()
                .any(|m| m.contains("worker")),
            "internal worker model should never enter available_models: {:?}",
            parsed.context.available_models
        );
    }

    #[test]
    fn agy_plan_execution_preserves_selected_model_and_parses_dotted_settings_model() {
        let raw = r#"
{"type":"USER_INPUT","created_at":"2026-12-15T01:00:00Z","content":"<USER_REQUEST>\nPlan work\n</USER_REQUEST>\n<USER_SETTINGS_CHANGE>\nThe user changed setting `Model Selection` from None to Claude Opus 5.5 (High). No need to comment on this change.\n</USER_SETTINGS_CHANGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:05Z","model":"gemini-4-neon-high","input_tokens":1000,"cache_read_tokens":2000,"output_tokens":200,"content":"Planning."}
{"type":"SYSTEM_MESSAGE","created_at":"2026-12-15T01:00:10Z","content":"<SYSTEM_MESSAGE>\nPlan mode is off: this turn runs on the execution model.\n</SYSTEM_MESSAGE>"}
{"type":"PLANNER_RESPONSE","created_at":"2026-12-15T01:00:15Z","model":"gemini-4-hydrogen-high","input_tokens":1500,"cache_read_tokens":2500,"output_tokens":180,"content":"Executed step."}
"#;
        let execution_parsed = parse_agy_jsonl_full(raw);
        assert_eq!(execution_parsed.context.model, "gemini-4-neon-high");

        let with_settings_change = format!(
            "{raw}\n{}",
            r#"{"type":"USER_INPUT","created_at":"2026-12-15T01:01:00Z","content":"<USER_REQUEST>\nNext task\n</USER_REQUEST>\n<USER_SETTINGS_CHANGE>\nThe user changed setting `Model Selection` from Gemini 4 Neon (High) to Claude Opus 5.5 (High). No need to comment on this change.\n</USER_SETTINGS_CHANGE>"}"#
        );
        let updated_parsed = parse_agy_jsonl_full(&with_settings_change);
        assert_eq!(updated_parsed.context.model, "Claude Opus 5.5 (High)");
    }
}
