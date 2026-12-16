use super::{
    adapters::agy::is_internal_agy_worker_model,
    context::{extract_toml_string_value, push_unique},
    Agent, ClientHandler, Handle, HerdrItem, ParsedTranscript,
};
use crate::{herdr::shell_quote, ssh::exec_on_handle};
use serde_json::Value;
use std::time::Duration;
#[derive(Clone)]
pub struct TranscriptCacheEntry {
    locator_key: String,
    resolved_path: String,
    inode: String,
    offset: u64,
    mtime: String,
    partial_line: String,
    raw_window: String,
    parsed: ParsedTranscript,
    codex_config_model: Option<String>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub(crate) struct TranscriptResetFence {
    pub locator_key: String,
    pub resolved_path: String,
    pub inode: String,
    pub offset: u64,
    pub message_count: usize,
    pub last_message_sig: String,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub(super) enum ResetFenceOutcome {
    KeepSuppressed(TranscriptResetFence),
    Lift,
}

pub(super) fn message_tail_signature(messages: &[super::ChatMessage]) -> String {
    let Some(last) = messages.last() else {
        return String::new();
    };
    let head: String = last.text.chars().take(64).collect();
    format!(
        "{}:{}:{}:{}",
        last.role,
        last.text.len(),
        last.tools.len(),
        head
    )
}

impl TranscriptCacheEntry {
    pub(crate) fn to_reset_fence(&self) -> TranscriptResetFence {
        TranscriptResetFence {
            locator_key: self.locator_key.clone(),
            resolved_path: self.resolved_path.clone(),
            inode: self.inode.clone(),
            offset: self.offset,
            message_count: self.parsed.messages.len(),
            last_message_sig: message_tail_signature(&self.parsed.messages),
        }
    }
}

pub(crate) fn locator_key_for_item(item: &HerdrItem) -> Option<String> {
    resolve_transcript_locator(item).map(|l| l.cache_key())
}

pub(crate) fn reset_fence_from_item(item: &HerdrItem) -> Option<TranscriptResetFence> {
    let locator_key = locator_key_for_item(item)?;
    Some(TranscriptResetFence {
        locator_key,
        resolved_path: String::new(),
        inode: String::new(),
        offset: 0,
        message_count: 0,
        last_message_sig: String::new(),
    })
}

pub(super) fn evaluate_reset_fence(
    fence: &TranscriptResetFence,
    entry: &TranscriptCacheEntry,
) -> ResetFenceOutcome {
    if fence.locator_key != entry.locator_key {
        return ResetFenceOutcome::Lift;
    }
    if fence.resolved_path.is_empty() {
        return ResetFenceOutcome::KeepSuppressed(entry.to_reset_fence());
    }
    if entry.resolved_path != fence.resolved_path || entry.inode != fence.inode {
        return ResetFenceOutcome::Lift;
    }
    let next_sig = message_tail_signature(&entry.parsed.messages);
    if entry.offset > fence.offset
        && (entry.parsed.messages.len() > fence.message_count || next_sig != fence.last_message_sig)
    {
        return ResetFenceOutcome::Lift;
    }
    ResetFenceOutcome::KeepSuppressed(TranscriptResetFence {
        locator_key: fence.locator_key.clone(),
        resolved_path: fence.resolved_path.clone(),
        inode: fence.inode.clone(),
        offset: fence.offset.max(entry.offset),
        message_count: fence.message_count,
        last_message_sig: fence.last_message_sig.clone(),
    })
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) enum TranscriptLocatorKind {
    ExactPath(String),
    SessionId(String),
    ClaudeSingleCwd(String),
}
#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) struct TranscriptLocator {
    pub agent: Agent,
    pub kind: TranscriptLocatorKind,
}
impl TranscriptLocator {
    fn cache_key(&self) -> String {
        let (kind, value) = match &self.kind {
            TranscriptLocatorKind::ExactPath(p) => ("path", p),
            TranscriptLocatorKind::SessionId(id) => ("id", id),
            TranscriptLocatorKind::ClaudeSingleCwd(c) => ("cwd", c),
        };
        format!("{}|{kind}|{value}", self.agent.display())
    }
}

pub(super) fn resolve_transcript_locator(item: &HerdrItem) -> Option<TranscriptLocator> {
    let agent = Agent::identify(&item.agent_kind)?;
    agent.adapter()?;
    let label = |key: &str| {
        item.labels
            .get(&format!("herdr.transcript.{key}"))
            .or_else(|| item.labels.get(&format!("whip.transcript.{key}")))
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
    };
    if let Some(explicit) = label("agent") {
        if Agent::identify(explicit) != Some(agent) {
            return None;
        }
    }
    let kind = match (label("kind"), label("value")) {
        (Some("path"), Some(path)) if !path.contains(['\n', '\r', '|']) => {
            TranscriptLocatorKind::ExactPath(path.into())
        }
        (Some("id"), Some(id))
            if id.len() <= 256
                && id
                    .bytes()
                    .all(|c| c.is_ascii_alphanumeric() || matches!(c, b'-' | b'_' | b'.'))
                && id != "."
                && id != ".." =>
        {
            TranscriptLocatorKind::SessionId(id.into())
        }
        (None, None) if agent == Agent::Claude && !item.cwd.trim().is_empty() => {
            TranscriptLocatorKind::ClaudeSingleCwd(encode_claude_project_dir(item.cwd.trim()))
        }
        _ => return None,
    };
    Some(TranscriptLocator { agent, kind })
}

pub(crate) fn title_binding(item: &HerdrItem) -> Option<(&'static str, &'static str, String)> {
    let locator = resolve_transcript_locator(item)?;
    let (kind, value) = match locator.kind {
        TranscriptLocatorKind::ExactPath(path) => ("path", path),
        TranscriptLocatorKind::SessionId(id) => ("id", id),
        TranscriptLocatorKind::ClaudeSingleCwd(_) => return None,
    };
    Some((locator.agent.transcript_id()?, kind, value))
}

pub(super) async fn try_read_jsonl_transcript_cached(
    handle: &Handle<ClientHandler>,
    item: &HerdrItem,
    cached: Option<TranscriptCacheEntry>,
) -> Option<(String, ParsedTranscript, TranscriptCacheEntry)> {
    let locator = resolve_transcript_locator(item)?;
    let adapter = locator.agent.adapter()?;
    let locator_key = locator.cache_key();
    let valid_cache = cached.filter(|c| c.locator_key == locator_key);

    let script = build_incremental_read_script(&locator, valid_cache.as_ref());
    let output = exec_on_handle(
        handle,
        &format!("/bin/sh -c {}", shell_quote(&script)),
        Duration::from_secs(5),
    )
    .await
    .ok()?;

    let mut lines = output.splitn(2, '\n');
    let header = lines.next().unwrap_or_default().trim();
    let body = lines.next().unwrap_or_default();

    if header == "TK_UNCHANGED" {
        let entry = valid_cache?;
        return Some((adapter.source.to_owned(), entry.parsed.clone(), entry));
    }

    let parts: Vec<&str> = header.split('|').collect();
    if parts.len() < 5 {
        return None;
    }
    let mode = parts[0];
    let resolved_path = parts[1].to_owned();
    let inode = parts[2].to_owned();
    let size: u64 = parts[3].parse().ok()?;
    let mtime = parts[4].to_owned();

    let prev_cached_model = valid_cache
        .as_ref()
        .map(|c| c.parsed.context.model.clone())
        .unwrap_or_default();

    let (raw_window, partial_line, codex_cfg_cache) = match mode {
        "TK_DELTA" => {
            let prev = valid_cache?;
            let (next_window, next_partial) =
                append_delta_window(&prev.raw_window, &prev.partial_line, body, 400_000);
            (next_window, next_partial, prev.codex_config_model)
        }
        "TK_FULL" => {
            let (win, partial) = split_complete_lines_window(body, 400_000);
            let prev_cfg = valid_cache.and_then(|c| c.codex_config_model);
            (win, partial, prev_cfg)
        }
        _ => return None,
    };

    let mut parsed = (adapter.parse)(&raw_window);
    if let TranscriptLocatorKind::SessionId(expected) = &locator.kind {
        if !parsed.context.session_id.is_empty() && &parsed.context.session_id != expected {
            return None;
        }
    }
    if locator.agent == Agent::Agy
        && parsed.context.model.is_empty()
        && !prev_cached_model.is_empty()
        && !is_internal_agy_worker_model(&prev_cached_model)
    {
        parsed.context.model = prev_cached_model;
    }

    let mut codex_config_model = codex_cfg_cache;
    if locator.agent == Agent::Codex {
        if codex_config_model.is_none() {
            if let Ok(cfg) = exec_on_handle(
                handle,
                "grep -E '^model[[:space:]]*=' \"$HOME/.codex/config.toml\" 2>/dev/null | head -n 1",
                Duration::from_secs(2),
            )
            .await
            {
                codex_config_model = extract_toml_string_value(&cfg);
            }
        }
        if let Some(ref m) = codex_config_model {
            push_unique(&mut parsed.context.available_models, m);
        }
    }

    if parsed.messages.is_empty() {
        return None;
    }

    let next_cache = TranscriptCacheEntry {
        locator_key,
        resolved_path,
        inode,
        offset: size,
        mtime,
        partial_line,
        raw_window,
        parsed: parsed.clone(),
        codex_config_model,
    };
    Some((adapter.source.to_owned(), parsed, next_cache))
}

// Multiple matches are ambiguous even if one of them is more recent.
fn lookup_script(locator: &TranscriptLocator) -> String {
    let find = match &locator.kind {
        TranscriptLocatorKind::ExactPath(path) => return format!("f={}", shell_quote(path)),
        TranscriptLocatorKind::SessionId(id) => match locator.agent {
            Agent::Agy => return format!(
                "f=\"$HOME/.gemini/antigravity-cli/brain/{id}/.system_generated/logs/transcript.jsonl\""
            ),
            Agent::Claude => format!("find \"$HOME/.claude/projects\" -type f -name '{id}.jsonl'"),
            Agent::Codex => format!(
                "find \"$HOME/.codex/sessions\" -type f \\( -name '{id}.jsonl' -o -name 'rollout-*-{id}.jsonl' \\)"
            ),
            Agent::Cursor => format!("find \"$HOME/.cursor/projects\" -type f -name '{id}.jsonl'"),
            _ => return "exit 0".into(),
        },
        TranscriptLocatorKind::ClaudeSingleCwd(enc) => format!(
            "find \"$HOME/.claude/projects/\"{} -maxdepth 1 -type f -name '*.jsonl'",
            shell_quote(enc)
        ),
    };
    format!("f=$({find} 2>/dev/null | head -n 2); case \"$f\" in *'\n'*) exit 0;; esac")
}

fn build_incremental_read_script(
    locator: &TranscriptLocator,
    cached: Option<&TranscriptCacheEntry>,
) -> String {
    // A second Claude session may have started since the last read.
    let lookup = lookup_script(locator);
    let lookup = if matches!(locator.kind, TranscriptLocatorKind::ClaudeSingleCwd(_)) {
        lookup
    } else {
        format!("if [ -z \"$f\" ] || [ ! -r \"$f\" ]; then {lookup}; fi")
    };
    let cached_path = cached.map(|c| c.resolved_path.as_str()).unwrap_or("");
    let cached_inode = cached.map(|c| c.inode.as_str()).unwrap_or("");
    let cached_offset = cached.map(|c| c.offset).unwrap_or(0);
    let cached_mtime = cached.map(|c| c.mtime.as_str()).unwrap_or("");

    format!(
        "f={cpath}; \
         {lookup}; \
         [ -n \"$f\" ] && [ -r \"$f\" ] || exit 0; \
         meta=$(stat -c '%i|%s|%Y' \"$f\" 2>/dev/null || stat -f '%i|%z|%m' \"$f\" 2>/dev/null); \
         [ -n \"$meta\" ] || exit 0; \
         ino=${{meta%%|*}}; rest=${{meta#*|}}; sz=${{rest%%|*}}; mt=${{rest#*|}}; \
         if [ \"$f\" = {cpath} ] && [ \"$ino\" = {cino} ] && [ \"$sz\" = \"{coff}\" ] && [ \"$mt\" = {cmt} ]; then \
           printf 'TK_UNCHANGED\\n'; exit 0; \
         fi; \
         if [ \"$f\" = {cpath} ] && [ \"$ino\" = {cino} ] && [ \"{coff}\" -gt 0 ] && [ \"$sz\" -gt \"{coff}\" ] && [ $((sz - {coff})) -le 400000 ]; then \
           printf 'TK_DELTA|%s|%s|%s|%s\\n' \"$f\" \"$ino\" \"$sz\" \"$mt\"; \
           tail -c +$(( {coff} + 1 )) \"$f\"; \
         else \
           printf 'TK_FULL|%s|%s|%s|%s\\n' \"$f\" \"$ino\" \"$sz\" \"$mt\"; \
           tail -c 400000 \"$f\"; \
         fi",
        cpath = shell_quote(cached_path),
        cino = shell_quote(cached_inode),
        coff = cached_offset,
        cmt = shell_quote(cached_mtime),
    )
}

pub(super) fn split_complete_lines_window(raw: &str, max_bytes: usize) -> (String, String) {
    let trimmed = if raw.len() > max_bytes {
        // Align to a UTF-8 char boundary and drop leading partial line.
        let mut start = raw.len() - max_bytes;
        while start < raw.len() && !raw.is_char_boundary(start) {
            start += 1;
        }
        let slice = &raw[start..];
        if let Some(nl) = slice.find('\n') {
            &slice[nl + 1..]
        } else {
            slice
        }
    } else {
        raw
    };
    if let Some(last_nl) = trimmed.rfind('\n') {
        (
            trimmed[..=last_nl].to_owned(),
            trimmed[last_nl + 1..].to_owned(),
        )
    } else {
        // Single line without trailing newline: if valid JSON object, keep in window, else hold as partial.
        if serde_json::from_str::<Value>(trimmed.trim()).is_ok() {
            (trimmed.to_owned(), String::new())
        } else {
            (String::new(), trimmed.to_owned())
        }
    }
}

pub(super) fn append_delta_window(
    prev_window: &str,
    prev_partial: &str,
    delta: &str,
    max_bytes: usize,
) -> (String, String) {
    let mut combined_delta = String::with_capacity(prev_partial.len() + delta.len());
    combined_delta.push_str(prev_partial);
    combined_delta.push_str(delta);

    let (complete_delta, next_partial) = split_complete_lines_window(&combined_delta, max_bytes);
    let mut merged = String::with_capacity(prev_window.len() + complete_delta.len());
    merged.push_str(prev_window);
    merged.push_str(&complete_delta);

    if merged.len() > max_bytes {
        let (clamped, _) = split_complete_lines_window(&merged, max_bytes);
        (clamped, next_partial)
    } else {
        (merged, next_partial)
    }
}

fn encode_claude_project_dir(cwd: &str) -> String {
    cwd.chars()
        .map(|c| {
            if c == '/' || c == '_' || c == ' ' {
                '-'
            } else {
                c
            }
        })
        .collect()
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;
    use std::{fs, process::Command, time::SystemTime};

    #[test]
    fn remote_lookup_rejects_ambiguous_ids_and_rechecks_claude_directory() {
        let stamp = SystemTime::now()
            .duration_since(SystemTime::UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let home = std::env::temp_dir().join(format!("termkite-{}-{stamp}", std::process::id()));
        fs::create_dir(&home).unwrap();
        let run = |script: String| {
            let out = Command::new("/bin/sh")
                .arg("-c")
                .arg(script)
                .env("HOME", &home)
                .output()
                .unwrap();
            assert!(
                out.status.success(),
                "{}",
                String::from_utf8_lossy(&out.stderr)
            );
            String::from_utf8(out.stdout).unwrap()
        };
        let codex = TranscriptLocator {
            agent: Agent::Codex,
            kind: TranscriptLocatorKind::SessionId("sess-a".into()),
        };
        let lookup = || run(format!("{}; printf '%s' \"$f\"", lookup_script(&codex)));
        let root = home.join(".codex/sessions");
        fs::create_dir_all(root.join("a")).unwrap();
        fs::create_dir_all(root.join("b")).unwrap();
        fs::write(root.join("b/other-sess-a.jsonl"), "").unwrap();
        assert_eq!(lookup(), "");
        let file = root.join("a/rollout-2026-sess-a.jsonl");
        fs::write(&file, "").unwrap();
        assert_eq!(lookup(), file.to_str().unwrap());
        fs::write(root.join("b/sess-a.jsonl"), "").unwrap();
        assert_eq!(lookup(), "");

        let dir = home.join(".claude/projects/-tmp-example");
        fs::create_dir_all(&dir).unwrap();
        let claude = TranscriptLocator {
            agent: Agent::Claude,
            kind: TranscriptLocatorKind::ClaudeSingleCwd("-tmp-example".into()),
        };
        let original = dir.join("first.jsonl");
        fs::write(&original, "{}\n").unwrap();
        let cached = TranscriptCacheEntry {
            locator_key: claude.cache_key(),
            resolved_path: original.to_str().unwrap().to_string(),
            inode: String::new(),
            offset: 0,
            mtime: String::new(),
            partial_line: String::new(),
            raw_window: String::new(),
            parsed: (Agent::Claude.adapter().unwrap().parse)(""),
            codex_config_model: None,
        };
        fs::write(dir.join("second.jsonl"), "{}\n").unwrap();
        assert_eq!(
            run(build_incremental_read_script(&claude, Some(&cached))),
            ""
        );
        fs::remove_dir_all(home).unwrap();
    }

    #[test]
    fn reset_fence_suppresses_stale_transcript_and_lifts_on_rotation_or_new_turn() {
        let make_entry = |locator_key: &str,
                          path: &str,
                          inode: &str,
                          offset: u64,
                          messages: Vec<super::super::ChatMessage>| {
            TranscriptCacheEntry {
                locator_key: locator_key.to_owned(),
                resolved_path: path.to_owned(),
                inode: inode.to_owned(),
                offset,
                mtime: "100".to_owned(),
                partial_line: String::new(),
                raw_window: String::new(),
                parsed: ParsedTranscript {
                    messages,
                    context: super::super::ChatContextInfo::default(),
                    activities: Vec::new(),
                    compacting: false,
                    compacted_freshly: false,
                },
                codex_config_model: None,
            }
        };
        let msg = |id: &str, role: &str, text: &str| super::super::ChatMessage {
            id: id.to_owned(),
            role: role.to_owned(),
            text: text.to_owned(),
            thinking: String::new(),
            tools: Vec::new(),
            ..Default::default()
        };

        // 1. Cold fence hydrates on first poll while keeping stale history suppressed.
        let cold = TranscriptResetFence {
            locator_key: "Codex|id|sess-1".to_owned(),
            resolved_path: String::new(),
            inode: String::new(),
            offset: 0,
            message_count: 0,
            last_message_sig: String::new(),
        };
        let entry1 = make_entry(
            "Codex|id|sess-1",
            "/tmp/sess-1.jsonl",
            "101",
            512,
            vec![msg("u1", "user", "old prompt")],
        );
        let hydrated = match evaluate_reset_fence(&cold, &entry1) {
            ResetFenceOutcome::KeepSuppressed(f) => f,
            ResetFenceOutcome::Lift => panic!("cold fence should hydrate and suppress"),
        };
        assert_eq!(hydrated.resolved_path, "/tmp/sess-1.jsonl");
        assert_eq!(hydrated.offset, 512);
        assert_eq!(hydrated.message_count, 1);

        // 2. Unchanged file remains suppressed.
        assert_eq!(
            evaluate_reset_fence(&hydrated, &entry1),
            ResetFenceOutcome::KeepSuppressed(hydrated.clone())
        );

        // 3. Trailing metadata growth without adding/changing messages stays suppressed & advances offset.
        let entry_meta = make_entry(
            "Codex|id|sess-1",
            "/tmp/sess-1.jsonl",
            "101",
            640,
            vec![msg("u1", "user", "old prompt")],
        );
        match evaluate_reset_fence(&hydrated, &entry_meta) {
            ResetFenceOutcome::KeepSuppressed(f) => assert_eq!(f.offset, 640),
            ResetFenceOutcome::Lift => panic!("metadata-only growth must remain suppressed"),
        }

        // 4. Real new conversation turn in same file lifts fence so chat never stays stuck blank.
        let entry_new_turn = make_entry(
            "Codex|id|sess-1",
            "/tmp/sess-1.jsonl",
            "101",
            900,
            vec![
                msg("u1", "user", "old prompt"),
                msg("u2", "user", "new prompt"),
            ],
        );
        assert_eq!(
            evaluate_reset_fence(&hydrated, &entry_new_turn),
            ResetFenceOutcome::Lift
        );

        // 5. Different locator_key, resolved_path, or inode lifts fence immediately.
        let diff_loc = make_entry(
            "Codex|id|sess-2",
            "/tmp/sess-1.jsonl",
            "101",
            512,
            vec![msg("u1", "user", "new session")],
        );
        assert_eq!(
            evaluate_reset_fence(&hydrated, &diff_loc),
            ResetFenceOutcome::Lift
        );

        let diff_path = make_entry(
            "Codex|id|sess-1",
            "/tmp/sess-1-new.jsonl",
            "101",
            512,
            vec![msg("u1", "user", "new file")],
        );
        assert_eq!(
            evaluate_reset_fence(&hydrated, &diff_path),
            ResetFenceOutcome::Lift
        );

        let diff_inode = make_entry(
            "Codex|id|sess-1",
            "/tmp/sess-1.jsonl",
            "202",
            512,
            vec![msg("u1", "user", "replaced inode")],
        );
        assert_eq!(
            evaluate_reset_fence(&hydrated, &diff_inode),
            ResetFenceOutcome::Lift
        );
    }
}
