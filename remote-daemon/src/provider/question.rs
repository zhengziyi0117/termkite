//! AGY/Cursor send a structured tool hint, followed by an ordinary end_turn.
//! Keep the native permission channel entirely separate: answers become a user prompt on the same session.
use super::*;
pub(super) struct Hint {
    call: String,
    sid: String,
    dto: Value,
    pending: bool,
    shown: bool,
    expires: Instant,
}
impl Inner {
    pub(super) fn question_update(&self, st: &mut State, u: &Value) {
        if !matches!(self.harness.as_str(), "agy" | "cursor")
            || !matches!(
                u["sessionUpdate"].as_str(),
                Some("tool_call" | "tool_call_update")
            )
        {
            return;
        }
        let Some(call) = text_value(&u["toolCallId"], 1024) else {
            return;
        };
        let names = ["ask_question", "askuserquestion", "ask_user_question"];
        if u["name"]
            .as_str()
            .is_some_and(|s| names.contains(&s.to_ascii_lowercase().as_str()))
        {
            if let Some(q) = u["rawInput"]
                .get("questions")
                .or_else(|| u["args"].get("questions"))
            {
                let key = format!("acp:q:{}:{}", self.sink.target(), st.next);
                st.next += 1;
                let Some(dto) = crate::questions::normalize(&key, &self.harness, q, "") else {
                    return;
                };
                if dto["questions"]
                    .as_array()
                    .unwrap()
                    .iter()
                    .any(|v| v["is_secret"] == true)
                {
                    return;
                }
                st.question = Some(Hint {
                    call: call.into(),
                    sid: st.sid.clone().unwrap(),
                    dto,
                    pending: false,
                    shown: false,
                    expires: Instant::now() + approval::TTL,
                });
            }
        }
        if let Some(q) = st.question.as_mut().filter(|q| q.call == call) {
            match u["status"].as_str() {
                Some("pending") => q.pending = true,
                Some("completed" | "done" | "failed" | "error" | "cancelled") => {
                    self.clear_question(st)
                }
                _ => {}
            }
        }
    }
    pub(super) fn clear_question(&self, st: &mut State) {
        if let Some(q) = st.question.take().filter(|q| q.shown) {
            self.sink.emit(Event::Resolved(
                q.dto["request_id"].as_str().unwrap().to_owned(),
            ));
        }
    }
    pub(super) fn offer_question(&self, st: &mut State) {
        if let Some(q) = st
            .question
            .as_mut()
            .filter(|q| q.pending && !q.shown && Instant::now() < q.expires)
        {
            q.shown = true;
            self.sink.emit(Event::Question(q.dto.clone()));
        } else {
            self.clear_question(st)
        }
    }
    pub(super) fn expire_question(&self, st: &mut State) {
        if st
            .question
            .as_ref()
            .is_some_and(|q| Instant::now() >= q.expires)
        {
            self.clear_question(st);
        }
    }
}
impl Acp {
    pub(super) fn answer_question(&self, key: &str, data: Option<&Value>) -> Result<(), String> {
        let mut st = self.0.state.lock().unwrap();
        self.0.expire_question(&mut st);
        let q = st
            .question
            .as_ref()
            .filter(|q| q.shown && q.dto["request_id"] == key && st.sid.as_deref() == Some(&q.sid))
            .ok_or("expired or stale question")?;
        if st.closed || st.turn.is_some() || !st.pending.is_empty() {
            return Err("session busy".into());
        }
        let reply = data
            .map(|ans| crate::questions::as_prompt(&q.dto, ans).ok_or("invalid answers"))
            .transpose()?;
        self.0.clear_question(&mut st);
        if let Some(txt) = reply {
            self.0.send_prompt(&mut st, &txt)?;
            self.0.sink.emit(Event::UserReply(txt));
        }
        Ok(())
    }
}
