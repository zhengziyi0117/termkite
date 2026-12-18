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
    text_value(v, 512).unwrap_or(def).to_string()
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
    pub fn context(&self) -> Value {
        let mut ctx = json!({"model":"","model_label":"","available_models":[],"model_choices":[],"session_options":[],
            "permission_mode":"default","reasoning_effort":null});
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
