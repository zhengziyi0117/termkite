//! A small, explicit subset of MCP elicitation. Never launch a URL or submit
//! a default value. Unsupported and unscoped requests fail closed.
use super::*;
use std::collections::BTreeMap;
pub(super) struct Form {
    fields: BTreeMap<String, (Value, bool)>,
    url: bool,
}
pub(super) fn decline() -> Value {
    json!({"action":"decline","content":null,"_meta":null})
}
impl Form {
    pub fn prepare(p: &Value) -> Option<(Value, Self)> {
        let server = p["serverName"].as_str()?.trim();
        let message = p["message"].as_str()?.trim();
        if server.is_empty()
            || server.len() > 160
            || server.chars().any(char::is_control)
            || message.is_empty()
        {
            return None;
        }
        let mut fields = BTreeMap::new();
        let mut rows = vec![];
        let url = p["mode"] == "url";
        let header = format!("MCP · {server}");
        let message = format!("{header}\n{message}");
        let prefix = if url {
            let url = p["url"].as_str()?.strip_prefix("https://")?;
            if url.is_empty()
                || url.starts_with('/')
                || url.contains('@')
                || url
                    .chars()
                    .any(|c| c.is_control() || c.is_whitespace() || !c.is_ascii())
            {
                return None;
            }
            format!("{message}\nhttps://{url}\nConfirm only after completing this step.")
        } else {
            if p["mode"] != "form" {
                return None;
            }
            let schema = &p["requestedSchema"];
            if schema["type"] != "object"
                || schema
                    .as_object()?
                    .keys()
                    .any(|k| !matches!(k.as_str(), "type" | "properties" | "required" | "$schema"))
            {
                return None;
            }
            let props = schema["properties"].as_object()?;
            let required = match schema.get("required") {
                None => &[][..],
                Some(v) => v.as_array()?.as_slice(),
            };
            if props.len() > 8
                || required
                    .iter()
                    .any(|id| !id.as_str().is_some_and(|k| props.contains_key(k)))
            {
                return None;
            }
            for (key, f) in props {
                if key.trim() != key
                    || key.is_empty()
                    || key.chars().any(char::is_control)
                    || [
                        "password",
                        "secret",
                        "token",
                        "api_key",
                        "apikey",
                        "credential",
                    ]
                    .iter()
                    .any(|w| key.to_ascii_lowercase().contains(w))
                    || f.as_object()?.keys().any(|k| {
                        !matches!(
                            k.as_str(),
                            "type"
                                | "title"
                                | "description"
                                | "enum"
                                | "minLength"
                                | "maxLength"
                                | "minimum"
                                | "maximum"
                                | "default"
                        )
                    })
                {
                    return None;
                }
                let mut opts = match f["type"].as_str()? {
                    "boolean" => vec![json!({"label":"true"}), json!({"label":"false"})],
                    "integer" | "number" => vec![],
                    "string" => match f.get("enum") {
                        None => vec![],
                        Some(v) => v
                            .as_array()?
                            .iter()
                            .map(|v| Some(json!({"label":v.as_str()?})))
                            .collect::<Option<Vec<_>>>()?,
                    },
                    _ => return None,
                };
                let optional = !required.iter().any(|k| k == key);
                let free_text = opts.is_empty();
                if optional {
                    if opts.iter().any(|o| o["label"] == "Skip this field") {
                        return None;
                    }
                    opts.push(json!({"label":"Skip this field"}));
                }
                let title = f["title"].as_str().unwrap_or(key);
                let desc = f["description"].as_str().unwrap_or("");
                let question = format!("{message}\n{title} ({key})\n{desc}");
                rows.push(json!({"id":key,"question":question,"header":header,"isOther":free_text,"options":opts}));
                fields.insert(key.clone(), (f.clone(), optional));
            }
            message
        };
        if rows.is_empty() {
            rows.push(json!({"id":"confirm","question":prefix,"header":header,"options":[{"label":"Decline"},{"label":"Confirm"}]}));
        }
        Some((Value::Array(rows), Self { fields, url }))
    }
    pub fn encode(&self, answers: &Value) -> Result<Value, String> {
        let mut obj = serde_json::Map::new();
        if self.fields.is_empty() && answers["confirm"]["answers"][0] != "Confirm" {
            return Ok(decline());
        }
        for (key, (f, optional)) in &self.fields {
            let invalid = "Invalid MCP form value";
            let input = answers[key]["answers"][0].as_str().ok_or(invalid)?;
            if *optional && input == "Skip this field" {
                continue;
            }
            let value = match f["type"].as_str() {
                Some("integer") => json!(input.parse::<i64>().map_err(|_| invalid)?),
                Some("number") => json!(input
                    .parse::<f64>()
                    .ok()
                    .filter(|v| v.is_finite())
                    .ok_or(invalid)?),
                Some("boolean") => json!(input.parse::<bool>().map_err(|_| invalid)?),
                _ => json!(input),
            };
            let len = input.chars().count() as u64;
            if f["minLength"].as_u64().is_some_and(|v| len < v)
                || f["maxLength"].as_u64().is_some_and(|v| len > v)
                || f["enum"]
                    .as_array()
                    .is_some_and(|opts| !opts.contains(&value))
                || value.as_f64().is_some_and(|n| {
                    f["minimum"].as_f64().is_some_and(|m| n < m)
                        || f["maximum"].as_f64().is_some_and(|m| n > m)
                })
            {
                return Err(invalid.into());
            }
            obj.insert(key.clone(), value);
        }
        Ok(
            json!({"action":"accept","content":if self.url{Value::Null}else{Value::Object(obj)},"_meta":null}),
        )
    }
}
