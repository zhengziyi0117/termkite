use super::{context::push_unique, ChatContextInfo};
use serde_json::Value;

fn effort(raw: &str) -> Option<String> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "none" | "default" => Some("default".into()),
        "minimal" | "low" | "medium" | "high" | "xhigh" | "max" | "ultra" => {
            Some(raw.trim().to_ascii_lowercase())
        }
        _ => None,
    }
}

fn tier(raw: &str) -> Option<String> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "priority" | "fast" => Some("fast".into()),
        "default" | "standard" => Some("standard".into()),
        "ultrafast" | "flex" => Some(raw.trim().to_ascii_lowercase()),
        _ => None,
    }
}

pub(super) fn read_turn(ctx: &mut ChatContextInfo, payload: &Value) {
    if let Some(model) = payload["model"].as_str().filter(|m| !m.is_empty()) {
        ctx.model = model.to_owned();
        push_unique(&mut ctx.available_models, model);
    }
    // A later turn may omit an option. Never carry its predecessor's speed over.
    ctx.reasoning_effort = payload["effort"]
        .as_str()
        .or_else(|| payload["reasoning_effort"].as_str())
        .or_else(|| {
            payload
                .pointer("/collaboration_mode/settings/reasoning_effort")?
                .as_str()
        })
        .and_then(effort);
    ctx.service_tier = payload["service_tier"].as_str().and_then(tier);
}

// The model-with-reasoning footer is newer than the last turn after /model.
// Look only at the current footer, never arbitrary GPT mentions in scrollback.
pub(super) fn read_footer(ctx: &mut ChatContextInfo, raw: &str) {
    let Some(line) = raw
        .lines()
        .rev()
        .map(str::trim)
        .find(|line| !line.is_empty() && !line.starts_with("? for shortcuts"))
    else {
        return;
    };
    let segments = line.split(" · ").map(str::trim);
    for segment in segments.clone() {
        if segment.is_empty() || segment.len() > 128 {
            continue;
        }
        let mut words = segment.split_whitespace().collect::<Vec<_>>();
        let speed = words
            .last()
            .filter(|w| !w.eq_ignore_ascii_case("default"))
            .and_then(|w| tier(w));
        if speed.is_some() {
            words.pop();
        }
        let level = words.last().and_then(|w| effort(w));
        if level.is_some() {
            words.pop();
        }
        // A standalone model name without other footer fields could just be text.
        if words.is_empty() || (level.is_none() && !line.contains(" · ")) {
            continue;
        }
        let slug = words.join("-").to_ascii_lowercase();
        let known = ctx
            .available_models
            .iter()
            .find(|id| id.eq_ignore_ascii_case(&slug));
        let gpt = slug
            .strip_prefix("gpt-")
            .is_some_and(|rest| rest.starts_with(|c: char| c.is_ascii_digit()));
        if known.is_none() && !gpt && !matches!(slug.as_str(), "o1" | "o3" | "o4-mini") {
            continue;
        }
        if !slug
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"-._/".contains(&b))
        {
            continue;
        }
        let model = known.cloned().unwrap_or(slug);
        if ctx.model != model {
            ctx.reasoning_effort = None;
            ctx.service_tier = None;
        }
        ctx.model = model;
        // With model-with-reasoning a missing suffix means Standard. The separate
        // model-name item alone says nothing about speed or reasoning.
        if let Some(level) = level {
            ctx.reasoning_effort = Some(level);
            ctx.service_tier = Some(speed.unwrap_or_else(|| "standard".into()));
        } else {
            if let Some(level) = segments.clone().find_map(effort) {
                ctx.reasoning_effort = Some(level);
            }
            if let Some(speed) = speed.or_else(|| segments.clone().find_map(tier)) {
                ctx.service_tier = Some(speed);
            }
        }
        return;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::agents::{
        adapters::codex::parse as parse_codex_jsonl_full, enrich_context_from_status_bar,
    };

    #[test]
    fn live_model_and_speed_override_the_last_turn_without_polluting_ids() {
        let mut ctx = parse_codex_jsonl_full(
            r#"{"type":"turn_context","payload":{"model":"gpt-6.2-sol","effort":"medium","service_tier":"default"}}"#,
        ).context;
        assert_eq!(ctx.reasoning_effort.as_deref(), Some("medium"));
        assert_eq!(ctx.service_tier.as_deref(), Some("standard"));
        let footer =
            "  GPT 6.3 Astra xhigh fast · ~/project · Context 12% used\n  ? for shortcuts\n";
        enrich_context_from_status_bar(&mut ctx, footer, "Codex");
        assert_eq!(ctx.model, "gpt-6.3-astra");
        assert_eq!(ctx.context_percent, 12);
        let json = serde_json::to_value(&ctx).unwrap();
        assert_eq!(json["reasoning_effort"], "xhigh");
        assert_eq!(json["service_tier"], "fast");
        assert_eq!(ctx.available_models, ["gpt-6.2-sol"]);

        read_footer(
            &mut ctx,
            "GPT 6.3 Astra xhigh fast · ~/project\ngpt-6.3-astra high · ~/project",
        );
        assert_eq!(ctx.reasoning_effort.as_deref(), Some("high"));
        assert_eq!(ctx.service_tier.as_deref(), Some("standard"));
    }

    #[test]
    fn missing_fields_and_non_status_text_do_not_invent_session_settings() {
        let mut ctx = parse_codex_jsonl_full(
            r#"
{"type":"turn_context","payload":{"model":"gpt-6.2-sol","effort":"high","service_tier":"priority"}}
{"type":"turn_context","payload":{"model":"gpt-6.3-astra","effort":null,"extra":true}}
"#,
        )
        .context;
        enrich_context_from_status_bar(
            &mut ctx,
            "GPT 6.2 Sol high fast · ~/old\n› gpt-5 high · text",
            "codex",
        );
        assert_eq!(ctx.model, "gpt-6.3-astra");
        assert_eq!(ctx.reasoning_effort, None);
        assert_eq!(ctx.service_tier, None);
        let mut other = ChatContextInfo::default();
        enrich_context_from_status_bar(
            &mut other,
            "GPT 6.3 Astra xhigh fast · ~/project",
            "Cursor",
        );
        assert_eq!(other.reasoning_effort, None);
        assert_eq!(other.service_tier, None);
    }

    #[test]
    fn separate_status_items_preserve_unknown_settings() {
        let mut ctx = ChatContextInfo::default();
        read_footer(&mut ctx, "GPT 6.3 Astra · ~/project · xhigh · Fast");
        assert_eq!(ctx.model, "gpt-6.3-astra");
        assert_eq!(ctx.reasoning_effort.as_deref(), Some("xhigh"));
        assert_eq!(ctx.service_tier.as_deref(), Some("fast"));
        read_footer(&mut ctx, "GPT 6.2 Sol · Context 8% used");
        assert_eq!(ctx.model, "gpt-6.2-sol");
        assert_eq!(ctx.reasoning_effort, None);
        assert_eq!(ctx.service_tier, None);
    }

    #[test]
    fn before_transcript_and_different_footer_orders() {
        let mut ctx = ChatContextInfo::default();
        read_footer(
            &mut ctx,
            "Context 100% left · gpt-5.4 xhigh ultrafast · /tmp/project",
        );
        assert_eq!(ctx.model, "gpt-5.4");
        assert_eq!(ctx.service_tier.as_deref(), Some("ultrafast"));
        read_footer(&mut ctx, "GPT 6.3 Astra default\n? for shortcuts");
        assert_eq!(ctx.model, "gpt-6.3-astra");
        assert_eq!(ctx.reasoning_effort.as_deref(), Some("default"));
        assert_eq!(ctx.service_tier.as_deref(), Some("standard"));
    }
}
