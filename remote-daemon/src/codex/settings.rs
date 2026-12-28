//! Client controls never pass arbitrary options, commands, or approval grants to Codex.
use serde_json::{json, Value};
#[derive(Default, Clone)]
pub(super) struct Settings {
    pub model: Option<String>,
    pub effort: Option<String>,
    pub tier: Option<String>,
    pub mode: String,
}
impl Settings {
    pub fn new(model: &str, mode: &str) -> Result<Self, String> {
        let mut s = Self::default();
        s.mode(mode)?;
        if !model.is_empty() {
            if !model_id(model) {
                return Err("invalid Codex model".into());
            }
            s.model = Some(model.into())
        }
        Ok(s)
    }
    pub fn mode(&mut self, m: &str) -> Result<(), String> {
        self.mode = match m {
            "" | "default" => "default",
            "plan" | "read-only" => "read-only",
            _ => return Err("unsupported Codex mode".into()),
        }
        .into();
        Ok(())
    }
    pub fn model(&mut self, arg: &str) -> Result<(), String> {
        let mut s = self.clone();
        let mut count = 0;
        let (mut name, mut effort, mut tier) = (false, false, false);
        for part in arg.split_whitespace() {
            count += 1;
            if let Some(v) = part.strip_prefix("--reasoning=") {
                if effort || !matches!(v, "none" | "minimal" | "low" | "medium" | "high" | "xhigh")
                {
                    return Err("invalid Codex reasoning effort".into());
                }
                effort = true;
                s.effort = Some(v.into());
            } else if let Some(v) = part.strip_prefix("--speed=") {
                if tier {
                    return Err("duplicate Codex speed".into());
                }
                tier = true;
                s.tier = Some(
                    match v {
                        "fast" => "priority",
                        "standard" => "default",
                        _ => return Err("invalid Codex service tier".into()),
                    }
                    .into(),
                );
            } else if !name && model_id(part) {
                name = true;
                s.model = Some(part.into());
            } else {
                return Err("invalid Codex model control".into());
            }
        }
        if count == 0 {
            return Err("missing Codex setting".into());
        }
        *self = s;
        Ok(())
    }
    pub fn startup(&self) -> Value {
        let mut p = json!({
            "approvalPolicy": "on-request",
            "approvalsReviewer": "user",
            "sandbox": if self.mode == "read-only" { "read-only" } else { "workspace-write" }
        });
        if let Some(id) = &self.model {
            p["model"] = json!(id);
        }
        p
    }
    pub fn turn(&self, thread: &str, text: &str) -> Value {
        let mut p = json!({"threadId":thread,"input":[{"type":"text","text":text}]});
        if let Some(v) = &self.model {
            p["model"] = json!(v);
        }
        if let Some(v) = &self.effort {
            p["effort"] = json!(v);
        }
        if let Some(v) = &self.tier {
            p["serviceTier"] = json!(v);
        }
        if self.mode == "read-only" {
            p["sandboxPolicy"] = json!({"type":"readOnly","networkAccess":false});
        }
        p
    }
    pub fn context(&self) -> Value {
        let mut c = json!({"supported_controls":["model","mode","effort","service_tier","history"],"permission_mode":if self.mode.is_empty(){"default"}else{&self.mode}});
        if let Some(m) = &self.model {
            c["model"] = json!(m);
        }
        if let Some(v) = &self.effort {
            c["reasoning_effort"] = json!(v);
        }
        if let Some(v) = &self.tier {
            c["service_tier"] = json!(if v == "priority" { "fast" } else { "standard" });
        }
        c
    }
}
fn model_id(s: &str) -> bool {
    !s.is_empty()
        && s.len() <= 160
        && s.bytes().next().is_some_and(|b| b.is_ascii_alphanumeric())
        && s.bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'/' | b':'))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn invalid_controls_preserve_options_and_default_tier() {
        let mut s = Settings::new("", "default").unwrap();
        assert!(s.turn("a", "b").get("serviceTier").is_none());
        s.model("fixture --speed=fast --reasoning=high").unwrap();
        assert_eq!(s.turn("a", "b")["serviceTier"], "priority");
        assert!(s.model("other --speed=expensive").is_err());
        assert_eq!(s.model.as_deref(), Some("fixture"));
        assert!(s.mode("yolo").is_err());
        s.mode("plan").unwrap();
        assert_eq!(s.turn("a", "b")["sandboxPolicy"]["type"], "readOnly");
    }
}

#[derive(Clone)]
pub(super) struct Model {
    id: String,
    label: String,
    effort: Vec<String>,
    tiers: Vec<String>,
}
pub(super) fn catalog(v: &Value) -> Vec<Model> {
    let mut models = Vec::new();
    for r in v["data"].as_array().into_iter().flatten().take(32) {
        let Some(id) = r["model"]
            .as_str()
            .or(r["id"].as_str())
            .filter(|s| model_id(s))
        else {
            continue;
        };
        if r["hidden"] == true || models.iter().any(|m: &Model| m.id == id) {
            continue;
        }
        let mut effort = Vec::new();
        for e in r["supportedReasoningEfforts"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|e| e["reasoningEffort"].as_str())
        {
            if matches!(e, "none" | "minimal" | "low" | "medium" | "high" | "xhigh")
                && !effort.iter().any(|s| s == e)
            {
                effort.push(e.to_owned());
            }
        }
        let mut tiers = Vec::new();
        for t in r["serviceTiers"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|t| t["id"].as_str())
            .chain(
                r["additionalSpeedTiers"]
                    .as_array()
                    .into_iter()
                    .flatten()
                    .filter_map(Value::as_str),
            )
        {
            let t = match t {
                "priority" | "fast" => "fast",
                "default" | "standard" => "standard",
                _ => continue,
            };
            if !tiers.iter().any(|s| s == t) {
                tiers.push(t.to_owned());
            }
        }
        models.push(Model {
            id: id.into(),
            label: r["displayName"]
                .as_str()
                .filter(|n| !n.is_empty())
                .unwrap_or(id)
                .chars()
                .take(80)
                .collect(),
            effort,
            tiers,
        });
    }
    models
}
fn option(
    id: &str,
    name: &str,
    current: Option<&str>,
    choices: impl Iterator<Item = String>,
) -> Value {
    json!({"id":id,"name":name,"category":id,"current_value":current.unwrap_or(""),
        "choices":choices.map(|v|json!({"value":v,"name":v})).collect::<Vec<_>>()})
}
pub(super) fn view(s: &super::State) -> Value {
    let mut c = s.reported.clone();
    if !c.is_object() {
        c = json!({});
    }
    for (k, v) in s.settings.context().as_object().unwrap() {
        c[k] = v.clone();
    }
    let modes = s.access.modes();
    c["permission_mode"] = json!(s.access.applied);
    let mut opts = vec![option(
        "mode",
        "Permission mode",
        Some(&s.settings.mode),
        modes.into_iter().map(String::from),
    )];
    let mut controls = vec![
        "model",
        "mode",
        "history",
        "reset",
        "compact",
        "local_image",
    ];
    if s.plan_available {
        controls.push("plan");
        if s.plan == Some(true) {
            controls.push("plan_active");
        }
    }
    if let Some(model) = s
        .catalog
        .iter()
        .find(|m| Some(m.id.as_str()) == c["model"].as_str())
    {
        if !model.effort.is_empty() {
            controls.push("effort");
            opts.push(option(
                "effort",
                "Reasoning effort",
                c["reasoning_effort"].as_str(),
                model.effort.iter().cloned(),
            ));
        }
        if !model.tiers.is_empty() {
            controls.push("service_tier");
            opts.push(option(
                "service_tier",
                "Service tier",
                c["service_tier"].as_str(),
                model.tiers.iter().cloned(),
            ));
        }
    }
    c["model_choices"] = json!(s
        .catalog
        .iter()
        .map(|m| json!({"id":m.id,"label":m.label}))
        .collect::<Vec<_>>());
    c["available_models"] = json!(s.catalog.iter().map(|m| m.id.as_str()).collect::<Vec<_>>());
    c["session_options"] = json!(opts);
    c["supported_controls"] = json!(controls);
    c
}
#[cfg(test)]
mod discovery_tests {
    use super::*;
    #[test]
    fn choices_are_scoped_to_selected_visible_model() {
        let cat = catalog(
            &json!({"data":[{"id":"hidden","hidden":true},{"model":"one","serviceTiers":[{"id":"priority"}],"supportedReasoningEfforts":[{"reasoningEffort":"high"}]},{"model":"two"}]}),
        );
        let mut s = super::super::State {
            settings: Settings::new("one", "default").unwrap(),
            catalog: cat,
            ..Default::default()
        };
        let v = view(&s);
        assert_eq!(v["available_models"], json!(["one", "two"]));
        assert!(v["supported_controls"]
            .as_array()
            .unwrap()
            .contains(&json!("effort")));
        s.settings.model("two").unwrap();
        let v = view(&s);
        assert!(!v["supported_controls"]
            .as_array()
            .unwrap()
            .contains(&json!("effort")));
    }
}
