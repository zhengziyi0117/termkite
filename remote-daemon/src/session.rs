//! A bounded view for one target; no provider commands or process IO here.
use crate::api::{Backend, Event};
use serde_json::{json, Value};
use std::{collections::VecDeque, sync::Arc};

const ROW_TEXT_BYTES: usize = 16_384;
const MESSAGE_FRAME_BUDGET: usize = 3 * 1024 * 1024;

pub struct Session {
    pub backend: Option<Arc<dyn Backend>>,
    pub id: String,
    pub created: u64,
    pub cwd: String,
    pub harness: String,
    pub title: String,
    pub status: &'static str,
    pub questions: VecDeque<Value>,
    pub approvals: VecDeque<Value>,
    pub controlling: bool,
    context: Value,
    plan_id: Option<String>,
    pub seen: VecDeque<(String, Option<bool>)>,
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
impl Session {
    pub fn new(id: String, harness: &str, cwd: String, title: String) -> Self {
        Self {
            backend: None,
            id,
            created: now_ms(),
            cwd: cwd.clone(),
            harness: harness.into(),
            title,
            status: "starting",
            approvals: VecDeque::new(),
            questions: VecDeque::new(),
            seen: VecDeque::new(),
            controlling: false,
            context: json!({"cwd":cwd}),
            plan_id: None,
            messages: VecDeque::new(),
            next_message: 0,
            omitted_messages: 0,
        }
    }
    fn role(&mut self, role: &str, content: &str) {
        self.next_message += 1;
        if self.messages.len() == 32 {
            self.messages.pop_front();
            self.omitted_messages += 1;
        }
        self.messages.push_back(json!({"id":format!("{}:{}",self.id,self.next_message),"role":role,"text":content,"thinking":"","tools":[]}));
    }
    // Worst-case JSON escaping is 6 bytes per input byte. Every stored tool is
    // <= 8 KiB encoded. Reserve remaining frame space for independent approval,
    // question and control metadata; never evict or change their routing.
    fn enforce_frame_budget(&mut self) {
        fn bound(row: &Value) -> usize {
            let text_bytes = ["text", "thinking"]
                .iter()
                .map(|k| row[*k].as_str().map_or(0, str::len))
                .sum::<usize>();
            256 + 6 * text_bytes + 8192 * row["tools"].as_array().map_or(0, Vec::len)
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
    pub fn begin(&mut self, text: &str, client: &str) {
        self.remember(client);
        self.plan_id = None;
        self.role("user", text);
        self.role("assistant", "");
        self.status = "working";
    }
    pub fn item(&self) -> Value {
        json!({"id":self.id,"name":self.harness,"agent_kind":self.harness,"title":self.title,"cwd":self.cwd,
         "is_agent":true,"created_ms":self.created,"workspace":"TermKite","status":self.effective_status()})
    }
    fn effective_status(&self) -> &str {
        if self.approvals.is_empty() && self.questions.is_empty() {
            self.status
        } else {
            "waiting"
        }
    }
    pub fn snapshot(&self) -> Value {
        let source = match self.harness.as_str() {
            "codex" => "codex_app_server",
            "claude" => "claude_stream_json",
            _ => "acp_daemon",
        };
        json!({"target_id":self.id,"source":source,"agent_kind":self.harness,"status":self.effective_status(),"session_title":self.title,
         "messages":self.messages,"omitted_messages":self.omitted_messages,"pending_approval":self.approvals.front(),"pending_question":self.questions.front(),"context":self.context,"activities":[]})
    }
    pub fn apply(&mut self, event: Event) -> &'static str {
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
            Event::Reset => {
                self.questions.clear();
                self.context = json!({"cwd":self.cwd});
                self.messages.clear();
                self.omitted_messages = 0;
                self.plan_id = None;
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
                    return "session_updated";
                };
                self.role(role, "");
                let row = self.messages.back_mut().unwrap();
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

            Event::Text(delta) | Event::Thought(delta) if delta.is_empty() => {}
            Event::Text(delta) => self.append("text", &delta),
            Event::Thought(delta) => self.append("thinking", &delta),
            Event::Tool(tool) => {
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
            Event::Finished => {
                self.status = "done";
                self.approvals.clear();
                return "turn_completed";
            }
            Event::Closed => {
                self.questions.clear();
                self.status = "exited";
                self.approvals.clear();
                return "session_updated";
            }
            Event::Failed => {
                self.questions.clear();
                self.status = "error";
                self.approvals.clear();
                return "session_updated";
            }
        }
        self.enforce_frame_budget();
        "session_updated"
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
}
