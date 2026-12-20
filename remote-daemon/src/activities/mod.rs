//! Tracks subagents, swarms, workflows, schedules, and background commands from protocol events.
mod dispatch;
mod parsers;
#[cfg(test)]
mod tests;

pub use dispatch::{track_tool_event, ActivityToolEvent};
pub use parsers::{extract_content_text, resolve_acp_tool_name};

use std::collections::{HashMap, HashSet};
use std::time::{SystemTime, UNIX_EPOCH};

use serde_json::{json, Value};

const MAX_STORED_ITEMS: usize = 256;
const MAX_ALIASES: usize = 512;
const MAX_SNAPSHOT_ITEMS: usize = 24;
const MAX_SNAPSHOT_COMPLETED: usize = 20;
const MAX_ID_BYTES: usize = 256;
const MAX_TITLE_CHARS: usize = 120;
const MAX_SUBTITLE_CHARS: usize = 160;
const MAX_LOG_PATH_BYTES: usize = 1024;
pub(crate) const MAX_PREVIEW_CHARS: usize = 1200;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ActivityItem {
    pub id: String,
    pub kind: String,
    pub title: String,
    pub status: String,
    pub subtitle: String,
    pub log_path: String,
    pub output_preview: String,
    pub updated_at: String,
}

impl ActivityItem {
    pub fn to_value(&self) -> Value {
        json!({
            "id": self.id,
            "kind": self.kind,
            "title": self.title,
            "status": self.status,
            "subtitle": self.subtitle,
            "log_path": self.log_path,
            "output_preview": self.output_preview,
            "updated_at": self.updated_at,
        })
    }
}

#[derive(Debug, Clone, Default)]
pub struct ActivityInput {
    pub id: String,
    pub kind: String,
    pub title: String,
    pub status: String,
    pub subtitle: String,
    pub log_path: String,
    pub output_preview: String,
    pub updated_at: String,
}

pub(crate) fn clip_utf8_bytes(s: &str, max_bytes: usize) -> String {
    if s.len() <= max_bytes {
        return s.to_owned();
    }
    let mut end = max_bytes;
    while end > 0 && !s.is_char_boundary(end) {
        end -= 1;
    }
    s[..end].to_owned()
}

/// Ensures a wire tool JSON object fits strictly under `session.rs`'s 8,192-byte cap
/// even after JSON escaping, shrinking `output_detail` first and then `input_detail`.
pub(crate) fn fit_tool_wire(out: &mut Value) {
    const TARGET: usize = 8000;
    for key in ["output_detail", "input_detail"] {
        while out.to_string().len() > TARGET {
            let Some(cur_len) = out.get(key).and_then(Value::as_str).map(str::len) else {
                break;
            };
            if cur_len == 0 {
                break;
            }
            let next_len = if cur_len <= 64 { 0 } else { cur_len / 2 };
            let trimmed = clip_utf8_bytes(out[key].as_str().unwrap_or(""), next_len);
            out[key] = json!(trimmed);
        }
    }
}

pub(crate) fn sanitize_control(s: &str) -> String {
    s.chars()
        .filter(|c| !c.is_control() || matches!(*c, '\n' | '\t'))
        .collect()
}

pub(crate) fn sanitize_id(s: &str) -> String {
    let clean: String = s.trim().chars().filter(|c| !c.is_control()).collect();
    clip_utf8_bytes(&clean, MAX_ID_BYTES)
}

pub(crate) fn sanitize_path(s: &str) -> String {
    let clean: String = s.trim().chars().filter(|c| !c.is_control()).collect();
    clip_utf8_bytes(&clean, MAX_LOG_PATH_BYTES)
}

pub(crate) fn truncate_ellipsis(text: &str, limit: usize) -> String {
    let clean = text.trim();
    if clean.chars().count() <= limit {
        return clean.to_owned();
    }
    let keep = limit.saturating_sub(1);
    let end = clean
        .char_indices()
        .nth(keep)
        .map(|(i, _)| i)
        .unwrap_or(clean.len());
    let prefix = clean[..end].trim_end();
    format!("{prefix}…")
}

pub(crate) fn one_line(text: &str, limit: usize) -> String {
    let joined = text.trim().lines().collect::<Vec<_>>().join(" ");
    truncate_ellipsis(&joined, limit)
}

pub(crate) fn value_as_bool(v: Option<&Value>) -> bool {
    match v {
        None | Some(Value::Null) => false,
        Some(Value::Bool(b)) => *b,
        Some(Value::Number(n)) => n
            .as_i64()
            .map(|x| x != 0)
            .or_else(|| n.as_f64().map(|x| x != 0.0))
            .unwrap_or(false),
        Some(Value::String(s)) => !s.is_empty(),
        Some(Value::Array(a)) => !a.is_empty(),
        Some(Value::Object(m)) => !m.is_empty(),
    }
}

pub(crate) fn hms_now() -> String {
    #[cfg(unix)]
    unsafe {
        let now = libc::time(std::ptr::null_mut());
        let mut tm = std::mem::zeroed::<libc::tm>();
        if !libc::localtime_r(&now, &mut tm).is_null() {
            return format!("{:02}:{:02}:{:02}", tm.tm_hour, tm.tm_min, tm.tm_sec);
        }
    }
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
        % 86_400;
    format!(
        "{:02}:{:02}:{:02}",
        secs / 3600,
        (secs % 3600) / 60,
        secs % 60
    )
}

#[derive(Debug, Default)]
pub struct ActivityTracker {
    items: Vec<ActivityItem>,
    index_by_id: HashMap<String, usize>,
    aliases: HashMap<String, String>,
    seq: u64,
}

impl ActivityTracker {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn clear(&mut self) {
        self.items.clear();
        self.index_by_id.clear();
        self.aliases.clear();
        self.seq = 0;
    }

    fn resolve_alias(&self, act_id: &str) -> String {
        let mut seen = HashSet::new();
        let mut cur = act_id;
        while let Some(next) = self.aliases.get(cur) {
            if !seen.insert(cur) {
                break;
            }
            cur = next;
        }
        cur.to_owned()
    }

    pub fn get_item(&self, act_id: &str) -> Option<ActivityItem> {
        let idx = self.find_index(act_id)?;
        Some(self.items[idx].clone())
    }

    pub fn has_id(&self, act_id: &str) -> bool {
        if act_id.is_empty() {
            return false;
        }
        let resolved = self.resolve_alias(act_id);
        self.index_by_id.contains_key(&resolved)
    }

    fn rebuild_index(&mut self) {
        self.index_by_id.clear();
        for (i, item) in self.items.iter().enumerate() {
            self.index_by_id.insert(item.id.clone(), i);
        }
    }

    fn evict_if_full(&mut self) {
        while self.items.len() >= MAX_STORED_ITEMS {
            let victim = self
                .items
                .iter()
                .position(|i| i.status != "running")
                .unwrap_or(0);
            let removed = self.items.remove(victim);
            self.aliases
                .retain(|k, v| k != &removed.id && v != &removed.id);
            self.rebuild_index();
        }
    }

    fn insert_alias(&mut self, from: String, to: String) {
        if from.is_empty() || to.is_empty() || from == to {
            return;
        }
        if self.aliases.len() >= MAX_ALIASES && !self.aliases.contains_key(&from) {
            if let Some(old_key) = self.aliases.keys().next().cloned() {
                self.aliases.remove(&old_key);
            }
        }
        self.aliases.insert(from, to);
    }

    pub fn upsert(&mut self, item: ActivityInput) -> String {
        let mut aid = sanitize_id(&item.id);
        if aid.is_empty() {
            self.seq += 1;
            aid = format!("act-{}", self.seq);
        } else {
            aid = self.resolve_alias(&aid);
        }
        let norm = ActivityItem {
            id: aid.clone(),
            kind: if item.kind.is_empty() {
                "task".to_owned()
            } else {
                sanitize_id(&item.kind)
            },
            title: truncate_ellipsis(&sanitize_control(&item.title), MAX_TITLE_CHARS),
            status: if item.status.is_empty() {
                "running".to_owned()
            } else {
                sanitize_id(&item.status)
            },
            subtitle: truncate_ellipsis(&sanitize_control(&item.subtitle), MAX_SUBTITLE_CHARS),
            log_path: sanitize_path(&item.log_path),
            output_preview: truncate_ellipsis(
                &sanitize_control(&item.output_preview),
                MAX_PREVIEW_CHARS,
            ),
            updated_at: if item.updated_at.is_empty() {
                hms_now()
            } else {
                sanitize_id(&item.updated_at)
            },
        };
        if let Some(&idx) = self.index_by_id.get(&aid) {
            let slot = &mut self.items[idx];
            if !norm.kind.is_empty() {
                slot.kind = norm.kind;
            }
            if !norm.title.is_empty() {
                slot.title = norm.title;
            }
            if !norm.status.is_empty() {
                slot.status = norm.status;
            }
            if !norm.subtitle.is_empty() {
                slot.subtitle = norm.subtitle;
            }
            if !norm.log_path.is_empty() {
                slot.log_path = norm.log_path;
            }
            if !norm.output_preview.is_empty() {
                slot.output_preview = norm.output_preview;
            }
            if !norm.updated_at.is_empty() {
                slot.updated_at = norm.updated_at;
            }
        } else {
            self.evict_if_full();
            self.index_by_id.insert(aid.clone(), self.items.len());
            self.items.push(norm);
        }
        aid
    }

    pub fn rebind_id(&mut self, old_id: &str, new_id: &str) -> bool {
        let clean_old = sanitize_id(old_id);
        let raw_new = sanitize_id(new_id);
        let clean_new = self.resolve_alias(&raw_new);
        if clean_old.is_empty() || clean_new.is_empty() || clean_old == clean_new {
            return false;
        }
        let resolved_old = self.resolve_alias(&clean_old);
        let Some(&old_idx) = self.index_by_id.get(&resolved_old) else {
            return false;
        };
        if let Some(&existing_idx) = self.index_by_id.get(&clean_new) {
            let old_slot = self.items[old_idx].clone();
            let dst = &mut self.items[existing_idx];
            if !old_slot.kind.is_empty() && dst.kind.is_empty() {
                dst.kind = old_slot.kind;
            }
            if !old_slot.title.is_empty() && dst.title.is_empty() {
                dst.title = old_slot.title;
            }
            if !old_slot.subtitle.is_empty() && dst.subtitle.is_empty() {
                dst.subtitle = old_slot.subtitle;
            }
            if !old_slot.log_path.is_empty() && dst.log_path.is_empty() {
                dst.log_path = old_slot.log_path;
            }
            if !old_slot.output_preview.is_empty() && dst.output_preview.is_empty() {
                dst.output_preview = old_slot.output_preview;
            }
            if !old_slot.updated_at.is_empty() && dst.updated_at.is_empty() {
                dst.updated_at = old_slot.updated_at;
            }
            if !old_slot.status.is_empty() {
                dst.status = old_slot.status;
            }
            self.items.remove(old_idx);
            self.rebuild_index();
            self.insert_alias(clean_old, clean_new.clone());
            self.insert_alias(resolved_old, clean_new);
            return true;
        }
        self.index_by_id.remove(&resolved_old);
        self.items[old_idx].id = clean_new.clone();
        self.index_by_id.insert(clean_new.clone(), old_idx);
        self.insert_alias(clean_old, clean_new.clone());
        self.insert_alias(resolved_old, clean_new);
        true
    }

    fn find_index(&self, act_id: &str) -> Option<usize> {
        if act_id.is_empty() {
            return None;
        }
        let resolved = self.resolve_alias(act_id);
        if let Some(&idx) = self.index_by_id.get(&resolved) {
            return Some(idx);
        }
        let suffix = format!("/{resolved}");
        let matches: Vec<usize> = self
            .items
            .iter()
            .enumerate()
            .filter_map(|(i, item)| {
                let item_suffix = format!("/{}", item.id);
                if item.id.ends_with(&suffix) || resolved.ends_with(&item_suffix) {
                    Some(i)
                } else {
                    None
                }
            })
            .collect();
        if matches.len() == 1 {
            Some(matches[0])
        } else {
            None
        }
    }

    pub fn update_status(
        &mut self,
        act_id: &str,
        status: &str,
        output_preview: Option<&str>,
        updated_at: &str,
    ) -> bool {
        let Some(idx) = self.find_index(act_id) else {
            return false;
        };
        let slot = &mut self.items[idx];
        slot.status = sanitize_id(status);
        if let Some(prev) = output_preview {
            let clean = truncate_ellipsis(&sanitize_control(prev), MAX_PREVIEW_CHARS);
            if !clean.is_empty() {
                slot.output_preview = clean;
            }
        }
        slot.updated_at = if updated_at.is_empty() {
            hms_now()
        } else {
            sanitize_id(updated_at)
        };
        true
    }

    pub fn mark_all_running_by_kind(
        &mut self,
        kind: &str,
        new_status: &str,
        updated_at: &str,
    ) -> bool {
        let ts = if updated_at.is_empty() {
            hms_now()
        } else {
            sanitize_id(updated_at)
        };
        let mut changed = false;
        for item in &mut self.items {
            if item.kind == kind && item.status == "running" {
                item.status = sanitize_id(new_status);
                item.updated_at = ts.clone();
                changed = true;
            }
        }
        changed
    }

    pub fn apply_system_message(&mut self, raw_text: &str) -> bool {
        let Some((sender, body)) = parsers::parse_system_message(raw_text) else {
            return false;
        };
        let (status, preview) = parsers::summarize_bg_result(&body);
        let ts = hms_now();
        let opt_prev = (!preview.is_empty()).then_some(preview.as_str());
        if self.update_status(&sender, &status, opt_prev, &ts) {
            return true;
        }
        let is_task = sender.contains("/task-") || sender.starts_with("task-");
        let short_id = sender.rsplit('/').next().unwrap_or(&sender);
        let title = if is_task {
            format!("后台任务 {short_id}")
        } else {
            let short8: String = short_id.chars().take(8).collect();
            format!("Subagent {short8}")
        };
        self.upsert(ActivityInput {
            id: sender,
            kind: if is_task { "task" } else { "subagent" }.to_owned(),
            title,
            status,
            subtitle: String::new(),
            log_path: String::new(),
            output_preview: preview,
            updated_at: ts,
        });
        true
    }

    pub fn snapshot(&self) -> Vec<ActivityItem> {
        let mut running = Vec::new();
        let mut completed = Vec::new();
        for item in self.items.iter().rev() {
            if item.status == "running" {
                running.push(item.clone());
            } else if completed.len() < MAX_SNAPSHOT_COMPLETED {
                completed.push(item.clone());
            }
        }
        running.extend(completed);
        running.truncate(MAX_SNAPSHOT_ITEMS);
        running
    }

    pub fn counts(&self) -> (usize, usize) {
        let running = self.items.iter().filter(|i| i.status == "running").count();
        (running, self.items.len())
    }

    pub fn snapshot_values(&self) -> Vec<Value> {
        self.snapshot().into_iter().map(|i| i.to_value()).collect()
    }
}
