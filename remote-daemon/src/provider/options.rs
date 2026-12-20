//! Treat option values as opaque strings. No aliasing model names or promoting permission modes.
use super::text_value;
use serde_json::{json, Value};
use std::collections::HashSet;
#[derive(Clone, Copy, PartialEq)]
pub(super) enum Kind {
    Config,
    Model,
    Mode,
}
#[derive(Clone)]
pub(super) struct Opt {
    pub id: String,
    pub category: String,
    pub name: String,
    pub current: String,
    pub choices: Vec<(String, String)>,
    pub kind: Kind,
}
#[derive(Default)]
pub(super) struct Options(Vec<Opt>);

fn id(v: &Value) -> Option<&str> {
    text_value(v, 256)
}
fn named(v: &Value, def: &str) -> String {
    let raw = text_value(v, 512).unwrap_or(def);
    let cleaned = raw.replace('\u{200b}', "");
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        def.to_string()
    } else {
        trimmed.to_string()
    }
}

pub(super) fn parse_context_token_size(raw: &str) -> Option<u64> {
    let token = raw.split_whitespace().next()?.to_ascii_lowercase();
    if token.is_empty() || token.len() > 24 {
        return None;
    }
    let (num_str, mult) = if let Some(prefix) = token.strip_suffix('m') {
        (prefix, 1_000_000.0)
    } else if let Some(prefix) = token.strip_suffix('k') {
        (prefix, 1_000.0)
    } else {
        (token.as_str(), 1.0)
    };
    let value: f64 = num_str.parse().ok()?;
    if !value.is_finite() || value <= 0.0 {
        return None;
    }
    let tokens = (value * mult).round();
    if !(1_000.0..=100_000_000.0).contains(&tokens) {
        return None;
    }
    Some(tokens as u64)
}
fn items(v: &Value) -> impl Iterator<Item = &Value> {
    v.as_array().into_iter().flatten().take(128)
}
fn config(v: &Value) -> Option<Opt> {
    if v.get("type").is_some_and(|ty| ty != "select") {
        return None;
    }
    let oid = id(&v["id"])?;
    let mut vals = vec![];
    let mut seen = HashSet::new();
    for group in items(&v["options"]) {
        let mut add = |item: &Value| -> Option<()> {
            let key = id(&item["value"])?;
            if vals.len() >= 128 || !seen.insert(key.to_owned()) {
                return None;
            }
            vals.push((key.to_owned(), named(&item["name"], key)));
            Some(())
        };
        if group.get("group").is_some() {
            for item in items(&group["options"]) {
                add(item)?;
            }
        } else {
            add(group)?;
        }
    }
    if vals.is_empty() {
        return None;
    }
    Some(Opt {
        id: oid.into(),
        name: named(&v["name"], oid),
        category: id(&v["category"]).unwrap_or(oid).into(),
        current: id(&v["currentValue"]).unwrap_or_default().into(),
        choices: vals,
        kind: Kind::Config,
    })
}

impl Options {
    pub fn initial(meta: &Value) -> Self {
        let mut opts = Self::default();
        for (field, all, cur, idkey, cat, kind) in [
            (
                "models",
                "availableModels",
                "currentModelId",
                "modelId",
                "model",
                Kind::Model,
            ),
            (
                "modes",
                "availableModes",
                "currentModeId",
                "id",
                "mode",
                Kind::Mode,
            ),
        ] {
            let v = &meta[field];
            let mut seen = HashSet::new();
            let choices: Vec<_> = items(&v[all])
                .filter_map(|o| {
                    let k = id(o).or_else(|| id(&o[idkey])).or_else(|| id(&o["id"]))?;
                    if !seen.insert(k.to_owned()) {
                        return None;
                    }
                    Some((k.to_owned(), named(&o["name"], k)))
                })
                .collect();
            if !choices.is_empty() {
                opts.0.push(Opt {
                    id: cat.into(),
                    name: cat.into(),
                    category: cat.into(),
                    current: id(&v[cur]).unwrap_or_default().into(),
                    choices,
                    kind,
                })
            }
        }
        opts.replace_config(&meta["configOptions"]);
        opts
    }
    pub fn replace_config(&mut self, v: &Value) {
        self.0.retain(|o| o.kind != Kind::Config);
        let opts: Vec<_> = items(v).take(32).filter_map(config).collect();
        for o in &opts {
            if opts.iter().filter(|x| x.id == o.id).count() == 1 {
                self.0.push(o.clone());
            }
        }
        // Do not retain a pathological SDK payload; absent choices are non-actionable.
        if self.context().to_string().len() > 48 * 1024 {
            self.0.clear();
        }
    }
    pub fn by_category(&self, cat: &str) -> Option<&Opt> {
        let mut cfg = self
            .0
            .iter()
            .filter(|o| o.kind == Kind::Config && o.category == cat);
        if let Some(o) = cfg.next() {
            return cfg.next().is_none().then_some(o);
        }
        self.0
            .iter()
            .find(|o| o.kind != Kind::Config && o.category == cat)
    }
    pub fn by_id(&self, id: &str) -> Option<&Opt> {
        self.0
            .iter()
            .find(|o| o.kind == Kind::Config && o.id == id)
            .or_else(|| self.by_category(id))
    }
    pub fn set_legacy(&mut self, kind: Kind, value: &str) {
        if let Some(o) = self.0.iter_mut().find(|o| o.kind == kind) {
            o.current = value.into();
        }
    }
    pub fn configured_context_window(&self) -> Option<u64> {
        self.0
            .iter()
            .find(|o| {
                o.kind == Kind::Config
                    && (o.id == "context"
                        || (o.category == "model_config"
                            && o.id.to_ascii_lowercase().contains("context")))
            })
            .and_then(|o| parse_context_token_size(&o.current))
    }
    pub fn context(&self) -> Value {
        let mut ctx = json!({"model":"","model_label":"","available_models":[],"model_choices":[],"session_options":[],
            "permission_mode":"default","reasoning_effort":null,"fast_mode":false});
        if let Some(opt) = self.by_category("model") {
            ctx["model"] = json!(opt.current);
            ctx["model_label"] = json!(opt
                .choices
                .iter()
                .find(|c| c.0 == opt.current)
                .map(|c| &c.1)
                .unwrap_or(&opt.current));
            ctx["available_models"] = json!(opt.choices.iter().map(|v| &v.0).collect::<Vec<_>>());
            ctx["model_choices"] = json!(opt
                .choices
                .iter()
                .map(|v| json!({"id":v.0,"label":v.1}))
                .collect::<Vec<_>>());
        }
        if let Some(o) = self.by_category("mode") {
            ctx["permission_mode"] = json!(o.current);
        }
        for cat in ["thought_level", "reasoning_effort"] {
            if let Some(o) = self.by_category(cat) {
                ctx["reasoning_effort"] = json!(o.current);
            }
        }
        if ctx["reasoning_effort"].is_null() {
            if let Some(o) = self.by_id("effort") {
                ctx["reasoning_effort"] = json!(o.current);
            }
        }
        if let Some(o) = self.by_id("fast") {
            ctx["fast_mode"] = json!(matches!(
                o.current.trim().to_ascii_lowercase().as_str(),
                "true" | "on" | "1" | "fast"
            ));
        }
        if let Some(size) = self.configured_context_window() {
            ctx["context_window"] = json!(size);
        }
        let mut opts = vec![];
        for o in &self.0 {
            if o.category == "model"
                || (o.kind != Kind::Config
                    && self
                        .by_category(&o.category)
                        .is_none_or(|opt| opt.kind != o.kind))
            {
                continue;
            }
            opts.push(json!({"id":o.id,"name":o.name,"category":o.category,"current_value":o.current,
                "choices":o.choices.iter().map(|v|json!({"value":v.0,"name":v.1})).collect::<Vec<_>>() }));
        }
        ctx["session_options"] = json!(opts);
        ctx
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_context_token_sizes() {
        assert_eq!(parse_context_token_size("200k"), Some(200_000));
        assert_eq!(parse_context_token_size("1M"), Some(1_000_000));
        assert_eq!(parse_context_token_size("1.5m context"), Some(1_500_000));
        assert_eq!(parse_context_token_size("128000"), Some(128_000));
        assert_eq!(parse_context_token_size("auto"), None);
        assert_eq!(parse_context_token_size("0"), None);
    }

    #[test]
    fn extracts_fast_mode_context_window_and_cleans_zwsp() {
        let meta = json!({
            "configOptions": [
                {
                    "id": "model",
                    "name": "Model",
                    "category": "model",
                    "currentValue": "claude-4.5",
                    "options": [{"value": "claude-4.5", "name": "Claude\u{200b} 4.5"}]
                },
                {
                    "id": "context",
                    "name": "Context",
                    "category": "model_config",
                    "currentValue": "1m",
                    "options": [
                        {"value": "200k", "name": "200k"},
                        {"value": "1m", "name": "1M"}
                    ]
                },
                {
                    "id": "fast",
                    "name": "Fast",
                    "category": "model_config",
                    "currentValue": "true",
                    "options": [
                        {"value": "false", "name": "Off"},
                        {"value": "true", "name": "On"}
                    ]
                }
            ]
        });
        let opts = Options::initial(&meta);
        let ctx = opts.context();
        assert_eq!(ctx["model_label"], "Claude 4.5");
        assert_eq!(ctx["fast_mode"], true);
        assert_eq!(ctx["context_window"], 1_000_000);
    }
}
