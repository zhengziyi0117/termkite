//! A handoff quotes one retained assistant message between two sessions in this Hub.
use super::{required, Inner, Session};
use serde_json::Value;

pub(super) fn matches_session(s: &Session, native_id: &str, agent: &str, cwd: &str) -> bool {
    (s.backend.is_some() || s.sleeping)
        && !native_id.trim().is_empty()
        && s.session_id() == native_id
        && s.harness == agent
        && s.cwd == cwd
        && (matches!(agent, "codex" | "claude" | "agy" | "cursor")
            || crate::catalog::is_provider(agent))
}

// The caller holds the Hub lock through duplicate detection and Session::begin.
pub(super) fn validate(inner: &Inner, target_id: &str, p: &Value) -> Result<(), String> {
    if p.as_object().is_none_or(|fields| fields.len() != 12)
        || required(p, "client_msg_id")?.trim().is_empty()
    {
        return Err("invalid handoff request".into());
    }
    let source_id = required(p, "source_id")?;
    let source = inner
        .sessions
        .get(source_id)
        .ok_or("unknown handoff source")?;
    let target = inner
        .sessions
        .get(target_id)
        .ok_or("unknown handoff target")?;
    if source_id == target_id
        || (source.harness == target.harness && source.session_id() == target.session_id())
    {
        return Err("handoff requires a different session".into());
    }
    if inner.draining
        || source.controlling
        || matches!(source.status, "starting" | "exited")
        || !matches_session(
            source,
            required(p, "source_session_id")?,
            required(p, "source_agent")?,
            required(p, "source_cwd")?,
        )
        || !matches_session(
            target,
            required(p, "target_session_id")?,
            required(p, "target_agent")?,
            required(p, "target_cwd")?,
        )
    {
        return Err("handoff session changed or unavailable".into());
    }
    let quote = required(p, "quote")?;
    if quote.trim().is_empty() || !source.matches_assistant_quote(required(p, "message_id")?, quote)
    {
        return Err("handoff reply changed or unavailable".into());
    }
    let text = required(p, "text")?;
    // Compare the original verbatim above. Only the displayed quote normalizes line endings.
    // In particular, a final newline in the reply contributes one final empty quoted line.
    let quoted = quote
        .replace("\r\n", "\n")
        .replace('\r', "\n")
        .replace('\n', "\n> ");
    if !text
        .strip_prefix("[TermKite] ")
        .and_then(|body| body.split_once('\n'))
        .is_some_and(|(title, _)| !title.trim().is_empty())
        || !text.ends_with(&format!("\n\n> {quoted}"))
    {
        return Err("invalid handoff title or quoted text".into());
    }
    Ok(())
}
