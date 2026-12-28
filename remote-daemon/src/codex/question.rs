//! Capture one native request_user_input callback, never a permission decision.
use super::*;
use std::collections::BTreeMap;

struct Field {
    other: bool,
    labels: BTreeMap<String, String>,
}
pub(super) struct Question(BTreeMap<String, Field>, Option<elicitation::Form>);
impl Question {
    fn prepare(key: &str, raw: &Value) -> Option<(Value, Self)> {
        let rows = raw.as_array()?;
        if rows.is_empty()
            || rows.len() > 8
            || rows
                .iter()
                .any(|q| q["isSecret"] == true || q["is_secret"] == true)
        {
            return None;
        }
        let dto = crate::questions::normalize(key, "codex", raw, "")?;
        let ui = dto["questions"].as_array()?;
        if ui.len() != rows.len() {
            return None;
        }
        let mut fields = BTreeMap::new();
        for (n, w) in rows.iter().zip(ui) {
            let id = n["id"]
                .as_str()
                .filter(|id| !id.is_empty() && id.len() <= 128 && w["id"] == *id)?;
            let mut labels = BTreeMap::new();
            let native = n["options"]
                .as_array()
                .map(Vec::as_slice)
                .unwrap_or_default();
            let shown = w["options"].as_array()?.as_slice();
            if native.len() != shown.len() {
                return None;
            }
            for (initial, display) in native.iter().zip(shown) {
                let underlying = initial["label"].as_str()?.to_owned();
                let label = display["label"].as_str()?.to_owned();
                if labels.insert(label, underlying).is_some() {
                    return None;
                }
            }
            let f = Field {
                other: n["isOther"] == true || labels.is_empty(),
                labels,
            };
            if fields.insert(id.into(), f).is_some() {
                return None;
            }
        }
        Some((dto, Self(fields, None)))
    }
    fn encode(&self, v: &Value) -> Result<Value, String> {
        let answers = v
            .as_object()
            .filter(|map| map.len() == self.0.len())
            .ok_or("incomplete Codex answers")?;
        let mut wire = serde_json::Map::new();
        for (id, f) in &self.0 {
            let input = answers
                .get(id)
                .and_then(Value::as_array)
                .filter(|a| a.len() == 1)
                .and_then(|a| a[0].as_str())
                .filter(|s| !s.trim().is_empty() && s.len() <= 4096)
                .ok_or("invalid Codex answer")?;
            let chosen = match f.labels.get(input) {
                Some(v) => v,
                None if f.other => input,
                _ => return Err("unknown Codex option".into()),
            };
            wire.insert(id.clone(), json!({"answers":[chosen]}));
        }
        let answers = json!({"answers":wire});
        if let Some(form) = &self.1 {
            return form.encode(&answers["answers"]);
        }
        Ok(answers)
    }
}
impl Core {
    pub(super) fn new_question(
        &self,
        s: &mut State,
        p: &Value,
        id: &Value,
        same_turn: bool,
        mcp: bool,
    ) -> Result<(), String> {
        let empty = || {
            self.send(
                json!({"id":id,"result":if mcp{elicitation::decline()}else{json!({"answers":{}})}}),
            )
        };
        if !same_turn
            || !mcp
                && !p["itemId"]
                    .as_str()
                    .is_some_and(|v| !v.is_empty() && v.len() <= 256)
        {
            return empty();
        }
        if s.pending.len() >= 32 || s.seen.len() >= 1024 {
            return Err("too many Codex callbacks".into());
        }
        if !s.seen.insert(id.to_string()) {
            return Err("reused Codex callback id".into());
        }
        let key = format!("codex:q:{}:{}", self.sink.target(), next());
        let prepared = if mcp {
            elicitation::Form::prepare(p).and_then(|(rows, form)| {
                let (dto, mut q) = Question::prepare(&key, &rows)?;
                q.1 = Some(form);
                Some((dto, q))
            })
        } else {
            Question::prepare(&key, &p["questions"])
        };
        let Some((mut dto, q)) = prepared else {
            return empty();
        };
        let turn = p["turnId"].as_str().unwrap().to_owned();
        let ttl = p["autoResolutionMs"]
            .as_u64()
            .map(Duration::from_millis)
            .unwrap_or(TTL)
            .min(TTL);
        if ttl.is_zero() {
            return empty();
        }
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_millis() as u64;
        dto["target_id"] = json!(self.sink.target());
        dto["session_id"] = json!(s.thread);
        dto["turn_id"] = json!(turn);
        dto["expires_at_ms"] = json!(now + ttl.as_millis() as u64);
        if dto.to_string().len() > 16384 {
            return empty();
        }
        s.pending.insert(
            key,
            Approval {
                rpc: id.clone(),
                turn,
                until: Instant::now() + ttl,
                question: Some(q),
                profile: None,
            },
        );
        self.sink.emit(Event::Question(dto));
        Ok(())
    }
    pub(super) fn claim_question(
        &self,
        s: &mut State,
        key: &str,
        answer: Option<&Value>,
    ) -> Result<(), String> {
        let p = s.pending.get(key).ok_or("unknown Codex question")?;
        let q = p.question.as_ref().ok_or("not a Codex question")?;
        let valid = !s.closed
            && !s.interrupting
            && Instant::now() < p.until
            && matches!(&s.turn,Turn::Active(t) if t==&p.turn);
        let result = match answer {
            Some(v) if valid => q.encode(v)?,
            _ if q.1.is_some() => elicitation::decline(),
            _ => json!({"answers":{}}),
        };
        let p = s.pending.remove(key).unwrap();
        self.sink.emit(Event::Resolved(key.into()));
        self.send(json!({"id":p.rpc,"result":result}))?;
        if valid {
            Ok(())
        } else {
            Err("expired Codex question".into())
        }
    }
    pub(super) fn reject_any(&self, s: &mut State, key: &str) {
        if s.pending.get(key).is_some_and(|p| p.question.is_some()) {
            let _ = self.claim_question(s, key, None);
        } else {
            let _ = self.claim(s, key, false);
        }
    }
}
