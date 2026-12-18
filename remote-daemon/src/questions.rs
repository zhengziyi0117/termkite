//! Structured user input. This is not a permission decision; answers cannot authorize a tool.
use serde_json::{json, Map, Value};
use std::collections::HashSet;
fn text(v: &Value, max: usize) -> Option<&str> {
    v.as_str()
        .map(str::trim)
        .filter(|t| !t.is_empty() && t.len() <= max)
}
fn flag(q: &Value, keys: &[&str]) -> bool {
    keys.iter().any(|k| q[k] == true)
}
pub fn normalize(request_id: &str, harness: &str, raw: &Value, title: &str) -> Option<Value> {
    let a = raw.as_array().filter(|v| !v.is_empty() && v.len() <= 16)?;
    let mut ids = HashSet::new();
    let mut qs = Vec::new();
    for (i, q) in a.iter().enumerate() {
        let id = match q.get("id") {
            Some(v) => text(v, 128)?.to_owned(),
            None => format!("q{}", i + 1),
        };
        if !ids.insert(id.clone()) {
            return None;
        }
        let question = text(&q["question"], 2048)?;
        let header = q["header"].as_str().unwrap_or("");
        if header.len() > 256 {
            return None;
        }
        let mut options = vec![];
        let mut labels = HashSet::new();
        if let Some(v) = q.get("options").filter(|v| !v.is_null()) {
            for opt in v.as_array().filter(|v| v.len() <= 32)? {
                let raw = text(opt, 512)
                    .or_else(|| text(&opt["label"], 512))
                    .or_else(|| text(&opt["name"], 512))?;
                let (label, rec) = raw
                    .get(..13)
                    .filter(|p| p.eq_ignore_ascii_case("(recommended)"))
                    .map(|_| (raw[13..].trim(), true))
                    .unwrap_or((raw, false));
                if label.is_empty() || !labels.insert(label.to_owned()) {
                    return None;
                }
                let desc = opt["description"].as_str().unwrap_or("");
                if desc.len() > 2048 {
                    return None;
                }
                options.push(json!({"label":label,"description":desc,"recommended":rec||opt["recommended"]==true}));
            }
        }
        let allow_other = options.is_empty()
            || if harness == "codex" {
                flag(q, &["isOther", "is_other"])
            } else {
                q["allow_other"] != false
            };
        qs.push(json!({"id":id,"header":header,"question":question,"options":options,
            "allow_other":allow_other,"multi_select":flag(q,&["is_multi_select","multiSelect","multi_select"]),
            "is_secret":flag(q,&["isSecret","is_secret"])}));
    }
    let title = if title.is_empty() {
        if qs.len() > 1 {
            "请回答以下问题"
        } else {
            "请选择或输入回复"
        }
    } else {
        title
    };
    let dto = json!({"request_id":request_id,"harness":harness,"questions":qs,"title":title});
    (dto.to_string().len() <= 16_384).then_some(dto)
}
pub fn answers(dto: &Value, msg: &str) -> Option<Value> {
    if msg.len() > 16_384 {
        return None;
    }
    let obj: Value = serde_json::from_str(msg).ok()?;
    let supplied = obj["answers"].as_object()?;
    let qs = dto["questions"].as_array()?;
    if qs.is_empty() || supplied.len() != qs.len() {
        return None;
    }
    let mut result = Map::new();
    for q in qs {
        let id = q["id"].as_str()?;
        let vals = supplied
            .get(id)?
            .as_array()
            .filter(|v| !v.is_empty() && v.len() <= 32)?;
        if q["multi_select"] != true && vals.len() != 1 {
            return None;
        }
        let mut seen = HashSet::new();
        let mut normalized = vec![];
        for v in vals {
            let t = text(v, 2048)?;
            if !seen.insert(t)
                || (q["allow_other"] != true
                    && !q["options"].as_array()?.iter().any(|o| o["label"] == t))
            {
                return None;
            }
            normalized.push(t);
        }
        result.insert(id.to_owned(), json!(normalized));
    }
    Some(Value::Object(result))
}
pub fn as_prompt(dto: &Value, answers: &Value) -> Option<String> {
    let qs = dto["questions"].as_array()?;
    let mut parts = vec![];
    for (i, q) in qs.iter().enumerate() {
        if q["is_secret"] == true {
            return None;
        } // Never turn a masked answer into a visible chat prompt.
        let values: Vec<_> = answers[q["id"].as_str()?]
            .as_array()?
            .iter()
            .map(|v| v.as_str())
            .collect::<Option<_>>()?;
        let s = values.join(", ");
        parts.push(if qs.len() == 1 {
            s
        } else {
            format!("Q{}: {s}", i + 1)
        });
    }
    Some(parts.join("\n"))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn no_ambiguous_choices_or_unauthorized_other_answers() {
        let dto = normalize(
            "q",
            "codex",
            &json!([{"id":"one","question":"Choose","options":["(Recommended) Alpha","Beta"]}]),
            "",
        )
        .unwrap();
        assert_eq!(dto["questions"][0]["options"][0]["recommended"], true);
        for s in [
            r#"{"answers":{"one":["Gamma"]}}"#,
            r#"{"answers":{"one":["Alpha","Beta"]}}"#,
            r#"{"answers":{"one":["Alpha"],"more":["Beta"]}}"#,
        ] {
            assert!(answers(&dto, s).is_none());
        }
        assert_eq!(
            answers(&dto, r#"{"answers":{"one":["Beta"]}}"#).unwrap()["one"][0],
            "Beta"
        );
    }
}
