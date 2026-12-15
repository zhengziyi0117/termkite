use super::BackgroundActivity;
use std::collections::HashMap;
#[derive(Default)]
pub(super) struct ActivityTracker {
    items: Vec<BackgroundActivity>,
    index_by_id: HashMap<String, usize>,
}

impl ActivityTracker {
    pub(super) fn upsert(&mut self, mut item: BackgroundActivity) {
        if item.id.trim().is_empty() {
            item.id = format!("act-{}", self.items.len() + 1);
        }
        if let Some(&idx) = self.index_by_id.get(&item.id) {
            let slot = &mut self.items[idx];
            if !item.kind.is_empty() {
                slot.kind = item.kind;
            }
            if !item.title.is_empty() {
                slot.title = item.title;
            }
            if !item.status.is_empty() {
                slot.status = item.status;
            }
            if !item.subtitle.is_empty() {
                slot.subtitle = item.subtitle;
            }
            if !item.log_path.is_empty() {
                slot.log_path = item.log_path;
            }
            if !item.output_preview.is_empty() {
                slot.output_preview = item.output_preview;
            }
            if !item.updated_at.is_empty() {
                slot.updated_at = item.updated_at;
            }
        } else {
            let idx = self.items.len();
            self.index_by_id.insert(item.id.clone(), idx);
            self.items.push(item);
        }
    }

    pub(super) fn rebind_id(&mut self, old_id: &str, new_id: String) {
        if new_id.trim().is_empty() || old_id == new_id {
            return;
        }
        if let Some(idx) = self.index_by_id.remove(old_id) {
            self.items[idx].id = new_id.clone();
            self.index_by_id.insert(new_id, idx);
        }
    }

    pub(super) fn update_status(
        &mut self,
        id: &str,
        status: &str,
        output_preview: Option<String>,
        updated_at: &str,
    ) -> bool {
        if id.is_empty() {
            return false;
        }
        let target_idx = self.index_by_id.get(id).copied().or_else(|| {
            // A short id may be reused by another conversation. Never guess which one.
            let mut matches = self.items.iter().enumerate().filter(|(_, a)| {
                a.id.ends_with(&format!("/{id}")) || id.ends_with(&format!("/{}", a.id))
            });
            let (idx, _) = matches.next()?;
            matches.next().is_none().then_some(idx)
        });
        let Some(idx) = target_idx else {
            return false;
        };
        let slot = &mut self.items[idx];
        slot.status = status.to_owned();
        if let Some(preview) = output_preview {
            if !preview.is_empty() {
                slot.output_preview = preview;
            }
        }
        if !updated_at.is_empty() {
            slot.updated_at = updated_at.to_owned();
        }
        true
    }

    pub(super) fn mark_all_running_by_kind(
        &mut self,
        kind: &str,
        new_status: &str,
        updated_at: &str,
    ) {
        for item in &mut self.items {
            if item.kind == kind && item.status == "running" {
                item.status = new_status.to_owned();
                if !updated_at.is_empty() {
                    item.updated_at = updated_at.to_owned();
                }
            }
        }
    }

    pub(super) fn finish(self) -> Vec<BackgroundActivity> {
        let mut running = Vec::new();
        let mut completed = Vec::new();
        for item in self.items.into_iter().rev() {
            if item.status == "running" {
                running.push(item);
            } else {
                completed.push(item);
            }
        }
        let mut out = Vec::with_capacity(running.len() + completed.len().min(20));
        out.extend(running);
        out.extend(completed);
        out.truncate(24);
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn shared_suffix_is_not_an_identity() {
        let mut tasks = ActivityTracker::default();
        for id in ["first/task-1", "second/task-1"] {
            tasks.upsert(BackgroundActivity {
                id: id.into(),
                status: "running".into(),
                ..Default::default()
            });
        }
        assert!(!tasks.update_status("task-1", "done", None, ""));
        assert!(tasks.update_status("second/task-1", "done", None, ""));
        assert_eq!(tasks.finish()[0].id, "first/task-1");
    }
}
