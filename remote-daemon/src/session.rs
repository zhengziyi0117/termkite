//! A bounded view for one target; no provider commands or process IO here.
use crate::activities::{track_tool_event, ActivityTracker};
use crate::api::{Backend, Event};
use serde_json::{json, Value};
use std::{collections::VecDeque, sync::Arc, time::Instant};

const ROW_TEXT_BYTES: usize = 16_384;
const COMPACTING: &str = "正在压缩上下文…";
const MAX_SESSION_MESSAGES: usize = 512;
const MESSAGE_FRAME_BUDGET: usize = 3 * 1024 * 1024;
const MAX_TITLE_CHARS: usize = 96;
const MAX_DERIVED_TITLE_CHARS: usize = 48;
pub const MAX_QUEUED_PROMPTS: usize = 16;
pub const MAX_QUEUED_BYTES: usize = 128 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct QueuedPrompt {
    pub id: String,
    pub text: String,
    pub images: Vec<String>,
    pub created_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum TitleSource {
    Initial,
    Explicit,
    DerivedPrompt,
    Protocol,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TextDelta {
    pub msg_id: String,
    pub field: &'static str,
    pub offset: usize,
    pub chunk: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Update {
    Noop,
    Snapshot(&'static str),
    Delta(TextDelta),
}

pub struct Session {
    pub backend: Option<Arc<dyn Backend>>,
    pub consult: Option<crate::state::consult::Consult>,
    pub incoming: Option<crate::state::consult::Incoming>,
    pub backend_gen: u64,
    pub sleeping: bool,
    pub last_interaction: Instant,
    pub id: String,
    pub created: u64,
    pub cwd: String,
    pub harness: String,
    pub title: String,
    default_title: String,
    title_source: TitleSource,
    status_message: &'static str,
    native_item: Option<(String, String)>,
    pub status: &'static str,
    pub questions: VecDeque<Value>,
    pub approvals: VecDeque<Value>,
    pub controlling: bool,
    context: Value,
    plan_id: Option<String>,
    published_msg_id: Option<String>,
    activities: ActivityTracker,
    pub seen: VecDeque<(String, Option<bool>)>,
    pub queued_prompts: VecDeque<QueuedPrompt>,
    next_queued: u64,
    omitted_messages: u64,
    messages: VecDeque<Value>,
    next_message: u64,
}
pub fn now_ms() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}
fn truncate(s: &mut String, max: usize) {
    if s.len() > max {
        let mut end = max;
        while !s.is_char_boundary(end) {
            end -= 1;
        }
        s.truncate(end);
    }
}
fn clean_title(raw: &str, max_chars: usize) -> Option<String> {
    if max_chars == 0 {
        return None;
    }
    let mut out = String::new();
    let mut prev_ws = false;
    for ch in raw.chars() {
        if ch == '\u{200b}' {
            continue;
        }
        if ch.is_control() || ch.is_whitespace() {
            if !prev_ws && !out.is_empty() {
                out.push(' ');
                prev_ws = true;
            }
        } else {
            out.push(ch);
            prev_ws = false;
        }
    }
    let trimmed = out.trim();
    if trimmed.is_empty() {
        return None;
    }
    if trimmed.chars().count() <= max_chars {
        return Some(trimmed.to_owned());
    }
    let mut clipped: String = trimmed.chars().take(max_chars.saturating_sub(1)).collect();
    clipped = clipped.trim_end().to_owned();
    clipped.push('…');
    Some(clipped)
}
fn derive_prompt_title(raw: &str) -> Option<String> {
    if raw.contains("[Message]") && raw.contains("sender=") {
        return None;
    }
    for line in raw.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty()
            || trimmed.starts_with('/')
            || trimmed == "请查看以下附件文件："
            || trimmed.starts_with("[图片]")
            || trimmed.starts_with("[附件]")
        {
            continue;
        }
        let body = trimmed.trim_start_matches(['#', '>', '-', '*', ' ']);
        if let Some(title) = clean_title(body, MAX_DERIVED_TITLE_CHARS) {
            return Some(title);
        }
    }
    None
}
fn initial_title_source(title: &str, harness: &str) -> TitleSource {
    if title.trim().is_empty() || title.eq_ignore_ascii_case(harness) {
        TitleSource::Initial
    } else {
        TitleSource::Explicit
    }
}
impl Session {
    pub fn new(id: String, harness: &str, cwd: String, title: String) -> Self {
        let title_source = initial_title_source(&title, harness);
        let default_title = title.clone();
        Self {
            backend: None,
            consult: None,
            incoming: None,
            backend_gen: 0,
            sleeping: false,
            last_interaction: Instant::now(),
            id,
            created: now_ms(),
            cwd: cwd.clone(),
            harness: harness.into(),
            title,
            default_title,
            title_source,
            status: "starting",
            status_message: "",
            native_item: None,
            approvals: VecDeque::new(),
            questions: VecDeque::new(),
            seen: VecDeque::new(),
            queued_prompts: VecDeque::new(),
            next_queued: 0,
            controlling: false,
            context: json!({"cwd":cwd}),
            plan_id: None,
            published_msg_id: None,
            activities: ActivityTracker::new(),
            messages: VecDeque::new(),
            next_message: 0,
            omitted_messages: 0,
        }
    }
    pub fn mark_snapshot_published(&mut self, kind: &str) {
        self.published_msg_id = match kind {
            "session_updated" => self
                .messages
                .back()
                .filter(|m| m["role"] == "assistant")
                .and_then(|m| m["id"].as_str())
                .map(str::to_owned),
            // Keep None on turn_started so the first non-empty token emits a full
            // snapshot after send_input invalidates the previous cached snapshot.
            _ => None,
        };
    }
    fn role(&mut self, role: &str, content: &str) {
        self.next_message += 1;
        if self.messages.len() == MAX_SESSION_MESSAGES {
            self.messages.pop_front();
            self.omitted_messages += 1;
        }
        self.messages.push_back(json!({"id":format!("{}:{}",self.id,self.next_message),"role":role,"text":content,"thinking":"","tools":[]}));
    }
    // Worst-case JSON escaping is 6 bytes per input byte. Every stored tool is
    // <= 8 KiB encoded. Reserve remaining frame space for independent approval,
    // question and control metadata; never evict or change their routing.
    fn enforce_frame_budget(&mut self) {
        fn tool_bound(tool: &Value) -> usize {
            let Some(obj) = tool.as_object() else {
                return 128;
            };
            let fields: usize = obj
                .iter()
                .map(|(k, v)| 8 + k.len() + v.as_str().map_or(32, |s| 6 * s.len()))
                .sum();
            (128 + fields).min(8192)
        }
        fn bound(row: &Value) -> usize {
            let text_bytes = ["text", "thinking"]
                .iter()
                .map(|k| row[*k].as_str().map_or(0, str::len))
                .sum::<usize>();
            let tool_bytes: usize = row["tools"]
                .as_array()
                .into_iter()
                .flatten()
                .map(tool_bound)
                .sum();
            256 + 6 * text_bytes + tool_bytes
        }
        let mut used: usize = self.messages.iter().map(bound).sum();
        while used > MESSAGE_FRAME_BUDGET && self.messages.len() > 1 {
            used -= bound(&self.messages.pop_front().unwrap());
            self.omitted_messages += 1;
        }
    }
    pub fn remember(&mut self, client: &str) {
        if !client.is_empty() {
            if self.seen.len() == 128 {
                self.seen.pop_front();
            }
            self.seen.push_back((client.into(), None));
        }
    }
    pub fn mark_delivered(&mut self, client: &str, ok: bool) {
        self.last_interaction = Instant::now();
        if !client.is_empty() {
            if let Some(entry) = self.seen.iter_mut().find(|(k, _)| k == client) {
                entry.1 = Some(ok);
            }
        }
    }
    pub fn record_steered(&mut self, text: &str) {
        self.maybe_derive_title(text);
        self.plan_id = None;
        self.published_msg_id = None;
        self.native_item = None;
        self.role("user", text);
        if self.status == "working" {
            self.role("assistant", "");
        }
        self.enforce_frame_budget();
    }
    #[cfg(test)]
    pub fn enqueue_prompt(&mut self, text: &str) -> Result<QueuedPrompt, String> {
        self.enqueue_input(text, vec![])
    }
    pub fn enqueue_input(
        &mut self,
        text: &str,
        images: Vec<String>,
    ) -> Result<QueuedPrompt, String> {
        let total_bytes: usize = self.queued_prompts.iter().map(|q| q.text.len()).sum();
        if self.queued_prompts.len() >= MAX_QUEUED_PROMPTS
            || total_bytes.saturating_add(text.len()) > MAX_QUEUED_BYTES
        {
            return Err("too many queued messages".into());
        }
        self.next_queued += 1;
        let q = QueuedPrompt {
            id: format!("q:{}:{}", self.id, self.next_queued),
            images,
            text: text.to_owned(),
            created_ms: now_ms(),
        };
        self.queued_prompts.push_back(q.clone());
        Ok(q)
    }
    pub fn remove_queued_prompt(&mut self, queued_id: &str) -> Option<QueuedPrompt> {
        let pos = self.queued_prompts.iter().position(|q| q.id == queued_id)?;
        self.last_interaction = Instant::now();
        self.queued_prompts.remove(pos)
    }
    fn queued_prompts_value(&self) -> Value {
        json!(self
            .queued_prompts
            .iter()
            .map(|q| json!({"id": q.id, "text": q.text, "created_ms": q.created_ms}))
            .collect::<Vec<_>>())
    }
    fn maybe_derive_title(&mut self, text: &str) {
        if self.title_source != TitleSource::Initial {
            return;
        }
        if let Some(title) = derive_prompt_title(text) {
            self.title = title;
            self.title_source = TitleSource::DerivedPrompt;
        }
    }
    pub fn begin(&mut self, text: &str, client: &str) {
        self.consult = None;
        self.incoming = None;
        self.last_interaction = Instant::now();
        self.remember(client);
        self.maybe_derive_title(text);
        self.plan_id = None;
        self.published_msg_id = None;
        self.role("user", text);
        self.role("assistant", "");
        self.status_message = "";
        self.native_item = None;
        self.status = "working";
    }
    pub fn running_activities(&self) -> usize {
        self.activities.counts().0
    }
    pub fn is_busy(&self) -> bool {
        if self.status == "exited" {
            return false;
        }
        matches!(self.status, "starting" | "working")
            || self.consulting()
            || self.controlling
            || !self.approvals.is_empty()
            || !self.questions.is_empty()
            || !self.queued_prompts.is_empty()
            || self.running_activities() > 0
    }
    #[cfg(test)]
    pub fn total_activities(&self) -> usize {
        self.activities.counts().1
    }
    pub fn session_id(&self) -> &str {
        self.context["session_id"].as_str().unwrap_or("")
    }
    pub fn matches_assistant_quote(&self, id: &str, quote: &str) -> bool {
        self.messages.iter().any(|row| {
            row["id"] == id
                && row["role"] == "assistant"
                && row["handoff_blocked"] != true
                && row["text_truncated"] != true
                && row["text"] == quote
        })
    }
    pub fn permission_mode(&self) -> &str {
        self.context["permission_mode"]
            .as_str()
            .unwrap_or("default")
    }
    pub fn model(&self) -> &str {
        self.context["model"].as_str().unwrap_or("")
    }
    pub fn extra_options(&self) -> Vec<(String, String)> {
        self.context["session_options"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|o| {
                let id = o["id"].as_str().filter(|s| !s.is_empty())?;
                let cat = o["category"].as_str().unwrap_or("");
                if id.eq_ignore_ascii_case("model")
                    || id.eq_ignore_ascii_case("mode")
                    || cat.eq_ignore_ascii_case("model")
                    || cat.eq_ignore_ascii_case("mode")
                {
                    return None;
                }
                let val = o["current_value"].as_str().filter(|s| !s.is_empty())?;
                Some((id.to_owned(), val.to_owned()))
            })
            .collect()
    }
    pub fn is_empty_messages(&self) -> bool {
        self.messages.is_empty()
    }
    fn summary(&self) -> &str {
        ["recap", "summary"]
            .into_iter()
            .find_map(|key| {
                self.context[key]
                    .as_str()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
            })
            .unwrap_or("")
    }
    pub fn item(&self) -> Value {
        let (running_activities, total_activities) = self.activities.counts();
        json!({"id":self.id,"name":self.harness,"agent_kind":self.harness,"title":self.title,"cwd":self.cwd,
         "session_id":self.context["session_id"].as_str().unwrap_or(""),"sleeping":self.sleeping,"summary":self.summary(),
         "running_activities":running_activities,"total_activities":total_activities,
         "is_agent":true,"status_message":self.status_message,"created_ms":self.created,"workspace":"TermKite","status":self.effective_status()})
    }
    fn effective_status(&self) -> &str {
        if self.approvals.is_empty() && self.questions.is_empty() {
            self.status
        } else {
            "waiting"
        }
    }
    // A locally derived title contains part of the user's first message.
    pub fn peer_name(&self) -> &str {
        if self.title_source == TitleSource::DerivedPrompt {
            &self.harness
        } else {
            &self.title
        }
    }
    pub fn can_consult(&self) -> bool {
        self.harness == "codex" && self.context["can_consult"] == true
    }
    pub fn snapshot(&self) -> Value {
        let source = match self.harness.as_str() {
            "codex" => "codex_app_server",
            "claude" => "claude_stream_json",
            _ => "acp_daemon",
        };
        json!({"target_id":self.id,"source":source,"agent_kind":self.harness,"status":self.effective_status(),"status_message":self.status_message,"session_title":self.title,"session_summary":self.summary(),
         "can_consult":self.can_consult(),"consult":self.consult.as_ref().map(|c|c.view()),
         "sleeping":self.sleeping,"messages":self.messages,"omitted_messages":self.omitted_messages,"pending_approval":self.approvals.front(),"pending_question":self.questions.front(),"context":self.context,"activities":self.activities.snapshot_values(),"queued_prompts":self.queued_prompts_value()})
    }
    pub fn apply(&mut self, event: Event) -> Update {
        self.observe_consult(&event);
        // Polled metadata, list reads and subscriptions do not renew a process lease.
        if matches!(
            event,
            Event::Finished
                | Event::Interrupted
                | Event::Failed
                | Event::Resolved(_)
                | Event::Reset
        ) {
            self.last_interaction = Instant::now();
        }
        match event {
            Event::Question(v) => {
                if v["request_id"].is_string()
                    && v.to_string().len() <= 16384
                    && self.questions.len() < 32
                    && !self
                        .questions
                        .iter()
                        .any(|q| q["request_id"] == v["request_id"])
                {
                    self.questions.push_back(v);
                }
            }
            Event::UserReply(t) => self.begin(&t, ""),
            Event::Context(v) => {
                if let Some(values) = v.as_object().filter(|v| v.len() <= 40) {
                    let mut ctx = self.context.clone();
                    let obj = ctx.as_object_mut().unwrap();
                    for (k, v) in values {
                        if k != "cwd" && k.len() <= 64 {
                            obj.insert(k.clone(), v.clone());
                        }
                    }
                    if ctx.to_string().len() <= 65_536 {
                        self.context = ctx;
                    }
                }
            }
            Event::Title(raw) => {
                let Some(clean) = clean_title(&raw, MAX_TITLE_CHARS) else {
                    return Update::Noop;
                };
                if self.title == clean && self.title_source == TitleSource::Protocol {
                    return Update::Noop;
                }
                self.title = clean;
                self.title_source = TitleSource::Protocol;
            }
            Event::Reset => {
                self.status_message = "";
                self.native_item = None;
                self.questions.clear();
                self.activities.clear();
                self.queued_prompts.clear();
                self.context = json!({"cwd":self.cwd});
                self.messages.clear();
                self.omitted_messages = 0;
                self.plan_id = None;
                self.published_msg_id = None;
                self.title = self.default_title.clone();
                self.title_source = initial_title_source(&self.default_title, &self.harness);
                self.status = "idle";
            }
            Event::Plan(mut text) => {
                truncate(&mut text, 16_384);
                if let Some(m) = self
                    .plan_id
                    .as_deref()
                    .and_then(|id| self.messages.iter_mut().find(|v| v["id"] == id))
                {
                    m["text"] = json!(text);
                } else {
                    self.role("assistant", &text);
                    self.plan_id = self
                        .messages
                        .back()
                        .and_then(|m| m["id"].as_str().map(str::to_owned));
                }
            }
            Event::HistoryMessage(v) => {
                let Some(role) = v["role"]
                    .as_str()
                    .filter(|v| matches!(*v, "assistant" | "user"))
                else {
                    return Update::Snapshot("session_updated");
                };
                if role == "user" {
                    if let Some(s) = v["text"].as_str() {
                        if s.contains("[Message]") && s.contains("sender=") {
                            if self.activities.apply_system_message(s) {
                                return Update::Snapshot("session_updated");
                            }
                        } else {
                            self.maybe_derive_title(s);
                        }
                    }
                }
                self.published_msg_id = None;
                self.role(role, "");
                let row = self.messages.back_mut().unwrap();
                if v["handoff_blocked"] == true {
                    row["handoff_blocked"] = json!(true);
                }
                for k in ["text", "thinking"] {
                    if let Some(s) = v[k].as_str() {
                        let mut s = s.to_string();
                        let lost = s.len() > 16_384;
                        truncate(&mut s, 16_384);
                        row[k] = json!(s);
                        let flag = format!("{k}_truncated");
                        if lost || v[&flag] == true {
                            row[flag] = json!(true);
                        }
                    }
                }
                if let Some(tools) = v["tools"].as_array() {
                    row["tools"] = json!(tools
                        .iter()
                        .take(8)
                        .filter(|t| t.is_object() && t.to_string().len() <= 8192)
                        .collect::<Vec<_>>());
                    if row["tools"].as_array().map_or(0, Vec::len) < tools.len()
                        || v["tools_truncated"] == true
                    {
                        row["tools_truncated"] = json!(true);
                    }
                }
            }

            Event::Text(delta) | Event::Thought(delta) if delta.is_empty() => return Update::Noop,
            Event::Text(delta) => {
                if let Some(td) = self.append_delta_if_eligible("text", &delta) {
                    return Update::Delta(td);
                }
            }
            Event::Thought(delta) => {
                if let Some(td) = self.append_delta_if_eligible("thinking", &delta) {
                    return Update::Delta(td);
                }
            }
            Event::Tool { tool, activity } => {
                if let Some(act) = activity {
                    track_tool_event(
                        &mut self.activities,
                        &act.call_id,
                        &act.name,
                        &act.title,
                        act.raw_input.as_ref(),
                        &act.output_text,
                        &act.status,
                    );
                }
                if tool.to_string().len() > 8192 {
                    if let Some(m) = self.messages.back_mut() {
                        m["tools_truncated"] = Value::Bool(true);
                    }
                } else {
                    let acp = self.is_acp();
                    let existing = self
                        .messages
                        .iter_mut()
                        .rev()
                        .take_while(|m| m["role"] == "assistant")
                        .filter_map(|m| m["tools"].as_array_mut())
                        .flatten()
                        .find(|v| tool["id"].is_string() && v["id"] == tool["id"]);
                    if let Some(existing) = existing {
                        let mut merged = existing.clone();
                        if let (Some(a), Some(b)) = (merged.as_object_mut(), tool.as_object()) {
                            a.extend(b.clone());
                        }
                        if merged.to_string().len() <= 8192 {
                            *existing = merged;
                        } else if let Some(m) = self.messages.back_mut() {
                            m["tools_truncated"] = json!(true);
                        }
                    } else {
                        if acp
                            && self.messages.back().is_some_and(|m| {
                                m["role"] == "assistant"
                                    && (m["text"] != ""
                                        || m["thinking"] != ""
                                        || m["tools"].as_array().is_some_and(|v| !v.is_empty()))
                            })
                        {
                            self.role("assistant", "");
                        }
                        if let Some(m) = self
                            .messages
                            .back_mut()
                            .filter(|m| m["role"] == "assistant")
                        {
                            let tools = m["tools"].as_array_mut().unwrap();
                            if tools.len() < 8 {
                                tools.push(tool);
                            } else {
                                m["tools_truncated"] = json!(true);
                            }
                        }
                    }
                }
            }
            Event::ActivityTool(act) => {
                if !track_tool_event(
                    &mut self.activities,
                    &act.call_id,
                    &act.name,
                    &act.title,
                    act.raw_input.as_ref(),
                    &act.output_text,
                    &act.status,
                ) {
                    return Update::Noop;
                }
                self.last_interaction = Instant::now();
            }
            Event::ActivitySystemMessage(raw) => {
                if !self.activities.apply_system_message(&raw) {
                    return Update::Noop;
                }
                self.last_interaction = Instant::now();
            }
            Event::Approval(v) => {
                if v["request_id"].as_str().is_some_and(|s| !s.is_empty())
                    && v["expires_at_ms"].as_u64().is_some()
                    && self.approvals.len() < 32
                    && v.to_string().len() <= 16384
                    && !self
                        .approvals
                        .iter()
                        .any(|a| a["request_id"] == v["request_id"])
                {
                    self.approvals.push_back(v);
                }
            }
            Event::Resolved(id) => {
                self.approvals.retain(|a| a["request_id"] != id);
                self.questions.retain(|q| q["request_id"] != id);
            }
            Event::FinalAnswer(_) => return Update::Noop,
            Event::NativeText {
                id,
                text,
                complete,
                commentary,
            } => {
                if let Some(delta) = self.native_text(id, &text, complete, commentary) {
                    return Update::Delta(delta);
                }
            }
            Event::CompactStarted => {
                self.status = "working";
                self.status_message = COMPACTING;
                self.published_msg_id = None;
            }
            Event::Compacted => {
                self.status_message = "";
                self.role("system", "Context compacted");
                let row = self.messages.back_mut().unwrap();
                row["id"] = json!(format!("a-compact-{}", self.next_message));
            }
            Event::Interrupted | Event::TurnError(_) => {
                let was_compacting = self.status_message == COMPACTING;
                (self.status, self.status_message) = match event {
                    Event::TurnError(reason) => ("error", reason),
                    _ => ("interrupted", "任务已中断"),
                };
                if self.status_message != "Codex compaction unconfirmed" && !was_compacting {
                    for row in self
                        .messages
                        .iter_mut()
                        .rev()
                        .take_while(|v| v["role"] == "assistant")
                    {
                        row["handoff_blocked"] = json!(true);
                    }
                }
                self.questions.clear();
                self.approvals.clear();
                self.published_msg_id = None;
                self.native_item = None;
                return Update::Snapshot("session_updated");
            }
            Event::Finished => {
                self.status_message = "";
                self.native_item = None;
                // ACP questions may outlive end_turn. Codex resolves its own callbacks.
                self.status = "done";
                self.approvals.clear();
                self.published_msg_id = None;
                return Update::Snapshot("turn_completed");
            }
            Event::Closed => {
                self.questions.clear();
                self.queued_prompts.clear();
                self.status = "exited";
                self.status_message = "";
                self.approvals.clear();
                self.published_msg_id = None;
                return Update::Snapshot("session_updated");
            }
            Event::Failed => {
                self.questions.clear();
                self.status = "error";
                self.status_message = "";
                self.approvals.clear();
                self.published_msg_id = None;
                return Update::Snapshot("session_updated");
            }
        }
        self.enforce_frame_budget();
        Update::Snapshot("session_updated")
    }
    // A Codex item can span multiple bounded transcript rows. Reconcile only
    // its own text at completion, leaving tools and previous messages intact.
    fn native_text(
        &mut self,
        id: String,
        text: &str,
        complete: bool,
        commentary: bool,
    ) -> Option<TextDelta> {
        let current = self
            .native_item
            .as_ref()
            .filter(|(key, _)| *key == id)
            .and_then(|(_, first)| self.messages.iter().position(|r| r["id"] == *first));
        if current.is_none() {
            if self.messages.back().is_none_or(|r| {
                r["role"] != "assistant"
                    || r["text"] != ""
                    || r["tools"].as_array().is_some_and(|v| !v.is_empty())
            }) {
                self.role("assistant", "");
            }
            self.native_item = Some((id, self.messages.back()?["id"].as_str()?.into()));
            self.published_msg_id = None;
        }
        if !complete {
            let before = self.messages.len().saturating_sub(1);
            let delta = self.append_delta_if_eligible("text", text);
            for row in self.messages.iter_mut().skip(before) {
                row["handoff_blocked"] = json!(true);
            }
            return delta;
        }
        let first = current.unwrap_or(self.messages.len() - 1);
        self.native_item = None;
        self.published_msg_id = None;
        let mut remaining = text;
        let plan_id = self.plan_id.as_deref();
        for row in self
            .messages
            .iter_mut()
            .skip(first)
            .take_while(|r| r["role"] == "assistant" && r["id"].as_str() != plan_id)
        {
            let mut end = remaining.len().min(ROW_TEXT_BYTES);
            while !remaining.is_char_boundary(end) {
                end -= 1;
            }
            row["text"] = json!(&remaining[..end]);
            row["handoff_blocked"] = json!(commentary || text.len() > ROW_TEXT_BYTES);
            remaining = &remaining[end..];
        }
        if !remaining.is_empty() {
            self.append("text", remaining);
            for row in self.messages.iter_mut().skip(first) {
                row["handoff_blocked"] = json!(true);
            }
        }
        None
    }
    fn append_delta_if_eligible(&mut self, key: &'static str, delta: &str) -> Option<TextDelta> {
        let trunc_key = if key == "text" {
            "text_truncated"
        } else {
            "thinking_truncated"
        };
        let is_acp = self.is_acp();
        let eligible = self.published_msg_id.as_deref().and_then(|pub_id| {
            let row = self.messages.back()?;
            if row["role"] != "assistant" || row["id"].as_str() != Some(pub_id) {
                return None;
            }
            if self.plan_id.as_deref() == Some(pub_id)
                || (is_acp && row["tools"].as_array().is_some_and(|t| !t.is_empty()))
                || row[trunc_key] == true
            {
                return None;
            }
            let existing = row[key].as_str()?;
            if existing.len().checked_add(delta.len())? > ROW_TEXT_BYTES {
                return None;
            }
            Some((pub_id.to_owned(), existing.chars().count()))
        });
        let Some((msg_id, offset)) = eligible else {
            self.append(key, delta);
            return None;
        };
        let omitted_before = self.omitted_messages;
        if let Some(row) = self.messages.back_mut() {
            if let Value::String(s) = &mut row[key] {
                s.push_str(delta);
            }
        }
        self.enforce_frame_budget();
        if self.omitted_messages != omitted_before {
            return None;
        }
        Some(TextDelta {
            msg_id,
            field: key,
            offset,
            chunk: delta.to_owned(),
        })
    }
    fn is_acp(&self) -> bool {
        self.harness != "claude" && self.harness != "codex"
    }
    fn append(&mut self, key: &str, delta: &str) {
        if self.messages.back().is_some_and(|m| {
            self.plan_id.as_deref().is_some_and(|id| m["id"] == id)
                || (self.is_acp() && m["tools"].as_array().is_some_and(|tools| !tools.is_empty()))
        }) {
            self.role("assistant", "");
        }
        if !self
            .messages
            .back()
            .is_some_and(|m| m["role"] == "assistant")
        {
            return;
        }
        // A native delta can contain several rows. Keep all in-order Unicode until
        // the documented bounded retention window advances; never stall a long reply.
        let mut rest = delta;
        while !rest.is_empty() {
            let row = self.messages.back_mut().unwrap();
            let text = row[key].as_str().map_or(0, str::len);
            let mut take = rest.len().min(ROW_TEXT_BYTES.saturating_sub(text));
            while take > 0 && !rest.is_char_boundary(take) {
                take -= 1;
            }
            if take == 0 {
                self.role("assistant", "");
                continue;
            }
            let Value::String(s) = &mut row[key] else {
                return;
            };
            s.push_str(&rest[..take]);
            rest = &rest[take..];
            if !rest.is_empty() {
                self.role("assistant", "");
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn long_multibyte_output_survives_chunk_boundaries_and_restores_active_request() {
        let mut s = Session::new("t".into(), "agy", "/fixture".into(), "t".into());
        s.begin("prompt", "");
        let text = format!("{}{}尾", "x".repeat(16_383), "💡".repeat(12_000));
        s.apply(Event::Text(text.clone()));
        // Simulate an ordinary reconnect that reads snapshots rather than deltas.
        let v = s.snapshot();
        let rows = v["messages"].as_array().unwrap();
        let joined = rows
            .iter()
            .filter(|r| r["role"] == "assistant")
            .map(|r| r["text"].as_str().unwrap())
            .collect::<String>();
        assert_eq!(joined, text);
        assert!(rows
            .iter()
            .all(|r| r["text"].as_str().unwrap().len() <= ROW_TEXT_BYTES));
        assert_eq!(v["omitted_messages"], 0);
        s.apply(Event::Approval(
            json!({"request_id":"current","session_id":"native","target_id":"t","expires_at_ms":now_ms()+60000}),
        ));
        s.apply(Event::Thought("💡".repeat(ROW_TEXT_BYTES * 10)));
        let snapshot = s.snapshot();
        assert!(snapshot["omitted_messages"].as_u64().unwrap() > 0);
        assert_eq!(snapshot["pending_approval"]["request_id"], "current");
        assert!(snapshot.to_string().len() < crate::wire::MAX_RESPONSE);
        assert!(snapshot["messages"]
            .as_array()
            .unwrap()
            .iter()
            .all(|r| r["thinking_truncated"] != true));
        assert_eq!(snapshot, s.snapshot());
    }
    #[test]
    fn escaped_output_stays_within_maximum_frame_and_omits_oldest() {
        let mut s = Session::new("t".into(), "codex", "/test".into(), "test".into());
        s.begin("prompt", "");
        for _ in 0..40 {
            s.apply(Event::Text("\u{0001}".repeat(ROW_TEXT_BYTES)));
            s.apply(Event::Thought("\u{0001}".repeat(ROW_TEXT_BYTES)));
        }
        let v = s.snapshot();
        assert!(v["omitted_messages"].as_u64().unwrap() > 0);
        assert!(v.to_string().len() < crate::wire::MAX_RESPONSE);
    }
    #[test]
    fn text_delta_emits_after_first_snapshot_with_scalar_offset_and_falls_back_on_splits() {
        let mut s = Session::new("t".into(), "agy", "/fixture".into(), "t".into());
        s.begin("hi", "");
        s.mark_snapshot_published("turn_started");
        // First token must publish a full snapshot (not delta) to seed cache after send_input.
        assert_eq!(
            s.apply(Event::Text("你好💡".into())),
            Update::Snapshot("session_updated")
        );
        s.mark_snapshot_published("session_updated");
        let msg_id = s.messages.back().unwrap()["id"]
            .as_str()
            .unwrap()
            .to_owned();

        // Subsequent tokens emit Update::Delta with Unicode scalar offset (3 chars, not 8 bytes).
        assert_eq!(
            s.apply(Event::Text("世界".into())),
            Update::Delta(TextDelta {
                msg_id: msg_id.clone(),
                field: "text",
                offset: 3,
                chunk: "世界".into(),
            })
        );
        assert_eq!(
            s.apply(Event::Thought("思".into())),
            Update::Delta(TextDelta {
                msg_id: msg_id.clone(),
                field: "thinking",
                offset: 0,
                chunk: "思".into(),
            })
        );
        assert_eq!(s.apply(Event::Text(String::new())), Update::Noop);

        // Overflowing ROW_TEXT_BYTES falls back to full Snapshot.
        assert_eq!(
            s.apply(Event::Text("a".repeat(ROW_TEXT_BYTES))),
            Update::Snapshot("session_updated")
        );
        s.mark_snapshot_published("session_updated");

        // ACP tool card splits next prose into a new row -> Snapshot fallback.
        assert_eq!(
            s.apply(Event::tool(
                json!({"id":"tc1","name":"Bash","status":"done"})
            )),
            Update::Snapshot("session_updated")
        );
        s.mark_snapshot_published("session_updated");
        assert_eq!(
            s.apply(Event::Text("after tool".into())),
            Update::Snapshot("session_updated")
        );
    }
    #[test]
    fn activities_track_oversized_tools_system_messages_and_clear_on_reset() {
        let mut s = Session::new("t".into(), "agy", "/fixture".into(), "t".into());
        s.begin("go", "");
        let huge_tool = json!({"id":"c1","name":"run_command","output_detail":"x".repeat(9000),"status":"done"});
        let act = crate::activities::ActivityToolEvent {
            call_id: "c1".into(),
            name: "run_command".into(),
            title: "dev".into(),
            raw_input: Some(json!({"CommandLine":"npm run dev","IsDaemon":true})),
            output_text: "Tool is running as a background task with task id: conv-1/task-9\nTask logs are available at: file:///tmp/t9.log".into(),
            status: "done".into(),
        };
        assert_eq!(
            s.apply(Event::Tool {
                tool: huge_tool,
                activity: Some(act)
            }),
            Update::Snapshot("session_updated")
        );
        let snap = s.snapshot();
        assert_eq!(snap["activities"].as_array().unwrap().len(), 1);
        assert_eq!(snap["activities"][0]["id"], "conv-1/task-9");
        assert_eq!(snap["activities"][0]["status"], "running");

        assert_eq!(
            s.apply(Event::ActivitySystemMessage("plain non-system text".into())),
            Update::Noop
        );
        assert_eq!(
            s.apply(Event::ActivitySystemMessage(
                "[Message] sender=conv-1/task-9 content=Task finished with result:\nOK".into()
            )),
            Update::Snapshot("session_updated")
        );
        assert_eq!(s.snapshot()["activities"][0]["status"], "done");
        assert_eq!(s.item()["running_activities"], 0);
        assert_eq!(s.item()["total_activities"], 1);

        // Post-turn ActivityTool updates activities without appending a chat message.
        let msgs_before = s.snapshot()["messages"].as_array().unwrap().len();
        assert_eq!(
            s.apply(Event::ActivityTool(crate::activities::ActivityToolEvent {
                call_id: "post-sub-1".into(),
                name: "invoke_subagent".into(),
                title: "Post Reviewer".into(),
                raw_input: Some(json!({"Role": "Post Reviewer", "TypeName": "research"})),
                output_text: String::new(),
                status: "running".into(),
            })),
            Update::Snapshot("session_updated")
        );
        assert_eq!(
            s.snapshot()["messages"].as_array().unwrap().len(),
            msgs_before
        );
        assert_eq!(s.running_activities(), 1);
        assert_eq!(s.total_activities(), 2);
        assert_eq!(s.item()["running_activities"], 1);
        assert_eq!(s.item()["total_activities"], 2);

        // History [Message] sender=... updates activities and does not add a fake user bubble.
        assert_eq!(
            s.apply(Event::HistoryMessage(json!({
                "role": "user",
                "text": "[Message] sender=post-sub-1 content=Task finished with result:\nAll good"
            }))),
            Update::Snapshot("session_updated")
        );
        assert_eq!(
            s.snapshot()["messages"].as_array().unwrap().len(),
            msgs_before
        );
        assert_eq!(s.running_activities(), 0);
        assert_eq!(s.total_activities(), 2);

        s.apply(Event::Reset);
        assert!(s.snapshot()["activities"].as_array().unwrap().is_empty());
        assert_eq!(s.item()["running_activities"], 0);
        assert_eq!(s.item()["total_activities"], 0);
    }
    #[test]
    fn title_derives_from_first_prompt_prefers_protocol_and_resets() {
        let mut s = Session::new("t".into(), "agy", "/fixture".into(), "agy".into());
        assert_eq!(s.title, "agy");

        // Attachment-only prefix lines are skipped; the user's real prompt line becomes fallback.
        s.begin(
            "请查看以下附件文件：\n[图片] /tmp/a.png\n# 排查 ACP 标题同步\n更多细节",
            "",
        );
        assert_eq!(s.title, "排查 ACP 标题同步");
        assert_eq!(s.snapshot()["session_title"], "排查 ACP 标题同步");
        assert_eq!(s.item()["title"], "排查 ACP 标题同步");

        // Subsequent prompts do not overwrite an already-derived title.
        s.begin("第二条消息不应覆盖标题", "");
        assert_eq!(s.title, "排查 ACP 标题同步");

        // Authoritative protocol title overrides derived title and sanitizes control/ZWSP chars.
        assert_eq!(
            s.apply(Event::Title("修复\u{200b}  自动标题\n同步\t问题".into())),
            Update::Snapshot("session_updated")
        );
        assert_eq!(s.title, "修复 自动标题 同步 问题");

        // Duplicate protocol title is a no-op; empty/control-only title is ignored.
        assert_eq!(
            s.apply(Event::Title("修复 自动标题 同步 问题".into())),
            Update::Noop
        );
        assert_eq!(s.apply(Event::Title(" \n\t\u{200b} ".into())), Update::Noop);
        assert_eq!(s.title, "修复 自动标题 同步 问题");

        // Reset clears old conversation title back to the default harness title.
        s.apply(Event::Reset);
        assert_eq!(s.title, "agy");
        s.begin("新对话第一句", "");
        assert_eq!(s.title, "新对话第一句");
    }
    #[test]
    fn explicit_title_is_preserved_over_prompt_but_updated_by_protocol() {
        let mut s = Session::new("t".into(), "codex", "/fixture".into(), "My Custom".into());
        s.begin("hello world", "");
        assert_eq!(s.title, "My Custom");
        assert_eq!(
            s.apply(Event::Title("协议汇总标题".into())),
            Update::Snapshot("session_updated")
        );
        assert_eq!(s.title, "协议汇总标题");
        s.apply(Event::Reset);
        assert_eq!(s.title, "My Custom");
    }
    #[test]
    fn retains_long_acp_tool_history_without_premature_omission() {
        let mut s = Session::new("t".into(), "agy", "/fixture".into(), "agy".into());
        for turn in 0..20 {
            s.begin(&format!("Turn {turn} prompt"), "");
            s.apply(Event::Thought(format!("Planning turn {turn}")));
            for tool_idx in 0..8 {
                s.apply(Event::tool(json!({
                    "id": format!("tc-{turn}-{tool_idx}"),
                    "name": "read_file",
                    "summary": format!("src/file_{tool_idx}.rs"),
                    "status": "done"
                })));
            }
            s.apply(Event::Text(format!("Completed turn {turn}")));
            s.apply(Event::Finished);
        }
        let snap = s.snapshot();
        assert_eq!(snap["omitted_messages"], 0);
        // 20 turns * (1 user + 1 thinking + 8 split tool rows + 1 reply) = 220 rows
        assert_eq!(snap["messages"].as_array().unwrap().len(), 220);
        assert!(snap.to_string().len() < crate::wire::MAX_RESPONSE);
    }
}
