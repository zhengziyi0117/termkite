//! Only dispatch events already matched to this native thread and turn.
use super::*;
use crate::activities::clip_utf8_bytes;
impl Core {
    pub(super) fn start_compact(&self, s: &mut State) -> Result<(), String> {
        let id = next();
        self.send(json!({"id":id,"method":"thread/compact/start","params":{"threadId":s.thread}}))?;
        s.compacting = true;
        s.interrupting = false;
        s.turn = Turn::Starting {
            rpc: id,
            since: Instant::now(),
            early: vec![],
            bytes: 0,
        };
        self.sink.emit(Event::CompactStarted);
        Ok(())
    }
    pub(super) fn stream_item(&self, s: &mut State, method: &str, p: &Value) {
        let item = &p["item"];
        match method {
            "item/agentMessage/delta" => {
                if let Some(text) = p["delta"].as_str().filter(|v| !v.is_empty()) {
                    if let Some(id) = p["itemId"]
                        .as_str()
                        .filter(|v| !v.is_empty() && v.len() <= 256)
                    {
                        self.sink.emit(Event::NativeText {
                            id: id.into(),
                            text: text.into(),
                            complete: false,
                            commentary: false,
                        });
                    } else {
                        self.sink.emit(Event::Text(text.into()));
                    }
                }
            }
            "item/plan/delta" => {
                if let Some(delta) = p["delta"].as_str() {
                    s.plan_text.push_str(delta);
                    s.plan_text = clip_utf8_bytes(&s.plan_text, 16384);
                    self.sink.emit(Event::Plan(s.plan_text.clone()));
                }
            }
            "turn/diff/updated" => {
                if let Some(diff) = p["diff"].as_str() {
                    s.last_diff = clip_utf8_bytes(diff, 4000);
                }
            }
            "item/completed" if item["type"] == "agentMessage" => {
                if let (Some(id), Some(text)) = (
                    item["id"]
                        .as_str()
                        .filter(|v| !v.is_empty() && v.len() <= 256),
                    item["text"].as_str(),
                ) {
                    self.sink.emit(Event::NativeText {
                        id: id.into(),
                        text: text.into(),
                        complete: true,
                        commentary: item["phase"] == "commentary",
                    });
                }
            }
            "item/completed" if item["type"] == "plan" => {
                if let Some(text) = item["text"].as_str() {
                    self.sink.emit(Event::Plan(text.into()));
                    s.plan_text.clear();
                }
            }
            "item/completed" if item["type"] == "contextCompaction" => s.compact_done = true,
            "item/started" | "item/completed" => {
                if item["type"] == "fileChange" {
                    if let Some(id) = item["id"]
                        .as_str()
                        .filter(|v| !v.is_empty() && v.len() <= 256)
                    {
                        if method == "item/completed" {
                            s.file_review.remove(id);
                        } else if s.file_review.len() < 16
                            && item["changes"].is_array()
                            && item["changes"].to_string().len() <= 8192
                        {
                            s.file_review.insert(id.into(), item["changes"].clone());
                        }
                    }
                }
                if let Some((tool, activity)) = wire::tool(method, item) {
                    self.sink.emit(Event::Tool { tool, activity });
                }
            }
            _ => (),
        }
    }
    pub(super) fn finish_turn(&self, s: &mut State, status: &str, error: &Value) {
        if !s.last_diff.is_empty() {
            let mut tool = json!({"id":format!("diff-{}",next()),"name":"Diff","summary":"Turn diff (preview)","input_detail":"","output_detail":std::mem::take(&mut s.last_diff),"status":"done"});
            crate::activities::fit_tool_wire(&mut tool);
            self.sink.emit(Event::Tool {
                tool,
                activity: None,
            });
        }
        s.plan_text.clear();
        let compact = std::mem::take(&mut s.compacting);
        let done = std::mem::take(&mut s.compact_done);
        // Only a fresh usage sample from this successful turn may trigger
        // compaction. Never recurse or let the next queued prompt race it.
        let usage = s.turn_usage.take();
        if status == "completed"
            && !compact
            && !done
            && !s.interrupting
            && usage
                .zip(s.compact_threshold)
                .is_some_and(|(pct, limit)| pct >= limit)
        {
            if self.start_compact(s).is_err() {
                self.sink
                    .emit(Event::TurnError("Codex compaction unconfirmed"));
            }
            return;
        }
        self.sink.emit(match status {
            "interrupted" => Event::Interrupted,
            "completed" if compact && !done => Event::TurnError("Codex compaction unconfirmed"),
            "completed" => {
                if done {
                    self.sink.emit(Event::Compacted);
                }
                Event::Finished
            }
            _ => Event::TurnError(turn_error(&error["codexErrorInfo"])),
        });
    }
}
fn turn_error(kind: &Value) -> &'static str {
    match kind
        .as_str()
        .or_else(|| kind.as_object()?.keys().next().map(String::as_str))
    {
        Some("contextWindowExceeded") => "Codex context full. Compact or start a new thread.",
        Some(
            "usageLimitExceeded"
            | "rateLimitExceeded"
            | "sessionBudgetExceeded"
            | "apiKeySpendLimitExceeded"
            | "projectSpendLimitExceeded"
            | "organizationSpendLimitExceeded",
        ) => "Codex limit reached. Check usage before retrying.",
        Some(
            "serverOverloaded"
            | "connectionFailed"
            | "responseStreamDisconnected"
            | "responseStreamConnectionFailed",
        ) => "Codex connection failed. Check the host and service.",
        Some("modelNotFound") => "Codex model unavailable. Select another model.",
        Some("unauthorized") => "Codex authentication failed. Check host sign-in.",
        _ => "Codex turn failed. Check the session before retrying.",
    }
}
