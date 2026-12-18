//! Native SDK control messages. Keep discovery metadata, never account/hook contents.
use super::{denied, response, symbol, Permit, Session};
use crate::api::Event;
use serde_json::{json, Map, Value};
use std::collections::HashSet;
use std::sync::mpsc;
use std::time::Instant;

#[derive(Default)]
pub(super) struct Native {
    pub init: String,
    pub history: bool,
    pub models: Vec<Value>,
    pub change: Option<(String, String, mpsc::SyncSender<bool>)>,
    input: u64,
    cache: u64,
    output: u64,
    turns: u64,
}
impl Native {
    pub fn controls(&self) -> Value {
        let mut controls = Vec::new();
        if self.history {
            controls.push("history")
        }
        if !self.models.is_empty() {
            controls.push("model")
        }
        json!({"supported_controls":controls,"model_choices":self.models})
    }

    pub fn receive(&mut self, v: &Value, emit: impl Fn(Event)) {
        let r = &v["response"];
        let id = r["request_id"].as_str().unwrap_or("");
        if id.is_empty() {
            return;
        }
        if id == self.init {
            self.init.clear();
            if r["subtype"] != "success" {
                return;
            }
            let rows = &r["response"]["models"];
            let Some(models) = rows.as_array().filter(|v| v.len() <= 128) else {
                return;
            };
            let mut seen = HashSet::new();
            self.models = models
                .iter()
                .filter_map(|entry| {
                    let id = symbol(&entry["value"], 128)?;
                    if id.starts_with('-')
                        || id.chars().any(char::is_whitespace)
                        || !seen.insert(id)
                    {
                        return None;
                    }
                    Some(json!({"id":id,"label":symbol(&entry["displayName"],128).unwrap_or(id)}))
                })
                .collect();
            emit(Event::Context(self.controls()));
        } else if self.change.as_ref().is_some_and(|(key, ..)| key == id) {
            let (_, model, waiter) = self.change.take().unwrap();
            let ok = r["subtype"] == "success";
            if ok {
                emit(Event::Context(json!({"model": model})))
            }
            let _ = waiter.send(ok);
        }
    }
    pub fn usage(&mut self, v: &Value, last: Option<u64>) -> Value {
        let usage = &v["usage"];
        let input = usage["input_tokens"].as_u64().unwrap_or(0);
        let cw = usage["cache_creation_input_tokens"].as_u64().unwrap_or(0);
        let cr = usage["cache_read_input_tokens"].as_u64().unwrap_or(0);
        self.input = self.input.saturating_add(input).saturating_add(cw);
        self.cache = self.cache.saturating_add(cr);
        self.output = self
            .output
            .saturating_add(usage["output_tokens"].as_u64().unwrap_or(0));
        self.turns += 1;
        let mut dto = json!({"total_input_tokens":self.input,"cache_read_tokens":self.cache,"output_tokens":self.output,"turn_count":self.turns});
        if let Some(n) = last.or_else(|| context_tokens(usage)) {
            dto["context_tokens"] = json!(n)
        }
        if let Some(cost) = v["total_cost_usd"]
            .as_f64()
            .filter(|v| *v >= 0.0 && v.is_finite())
        {
            dto["total_cost_usd"] = json!(cost)
        }
        dto
    }
}
pub(super) fn context_tokens(usage: &Value) -> Option<u64> {
    let n = [
        "input_tokens",
        "cache_read_input_tokens",
        "cache_creation_input_tokens",
    ]
    .iter()
    .filter_map(|k| usage[k].as_u64())
    .fold(0u64, u64::saturating_add);
    (n > 0).then_some(n)
}

pub(super) fn question(
    id: &str,
    target: &str,
    s: &Session,
    input: &Value,
    now: Instant,
) -> Option<(Permit, Value)> {
    let raw = input["questions"].as_array()?;
    // Restore answers by native question text. Duplicate text cannot be addressed unambiguously.
    let mut texts = HashSet::new();
    if !raw.iter().all(|q| {
        q["question"]
            .as_str()
            .is_some_and(|v| !v.trim().is_empty() && texts.insert(v.trim()))
    }) {
        return None;
    }
    if input.to_string().len() > 16384 || s.turn.questions.len() >= 32 {
        return None;
    }
    let key = super::unique(target).ok()?;
    let dto = crate::questions::normalize(&key, "claude", &input["questions"], "")?;
    Some((
        Permit {
            key,
            native: id.into(),
            input: input.clone(),
            expires: now + super::TTL,
        },
        dto,
    ))
}

pub(super) fn answer(p: &Permit, dto: &Value, ans: Option<&Value>) -> Option<Value> {
    let Some(answers) = ans else {
        return Some(denied(&p.native));
    };
    let accepted = crate::questions::answers(dto, &json!({"answers":answers}).to_string())?;
    let mut map = Map::new();
    for (q, raw) in dto["questions"]
        .as_array()?
        .iter()
        .zip(p.input["questions"].as_array()?)
    {
        let vals = accepted
            .get(q["id"].as_str()?)?
            .as_array()?
            .iter()
            .map(Value::as_str)
            .collect::<Option<Vec<_>>>()?;
        map.insert(raw["question"].as_str()?.to_owned(), json!(vals.join(", ")));
    }
    let mut input = p.input.clone();
    input["answers"] = Value::Object(map);
    Some(response(
        &p.native,
        json!({"behavior":"allow","updatedInput":input}),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn negotiated_models_ignore_unknown_response_ids_and_never_leak_account_fields() {
        let mut n = Native {
            init: "issued".into(),
            ..Default::default()
        };
        let make = |id: &str| json!({"response":{"request_id":id,"subtype":"success","response":{"models":[{"value":"m","displayName":"M"},{"value":"--flag"},{"value":"m"}],"account":{"email":"example.invalid"}}}});
        n.receive(&make("other"), |_| panic!("unmatched response"));
        assert!(n.models.is_empty());
        n.receive(&make("issued"), |v| {
            if let Event::Context(ctx) = v {
                assert_eq!(
                    ctx,
                    json!({"supported_controls":["model"],"model_choices":[{"id":"m","label":"M"}]})
                )
            } else {
                panic!()
            }
        });
        let (tx, rx) = mpsc::sync_channel(1);
        n.change = Some(("select".into(), "m".into(), tx));
        n.receive(
            &json!({"response":{"request_id":"select","subtype":"error"}}),
            |_| panic!("error is not applied"),
        );
        assert!(!rx.try_recv().unwrap());
    }
    #[test]
    fn no_duplicate_question_text_and_no_unreviewed_answer_fields() {
        let now = Instant::now();
        let s = Session::default();
        let q = json!({"question":"Pick","options":[{"label":"Example"}],"allow_other":false});
        assert!(question("native", "tk", &s, &json!({"questions":[q,q]}), now).is_none());
        let (p, dto) = question("native", "tk", &s, &json!({"questions":[q]}), now).unwrap();
        assert!(answer(&p, &dto, Some(&json!({"q1":["Example"],"unknown":["x"]}))).is_none());
        assert_eq!(answer(&p, &dto, None).unwrap(), denied("native"));
    }
}
