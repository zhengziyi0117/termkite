//! A history lookup is a fresh read-only protocol connection. Never infer project from a title
//! or derive a session identifier from filesystem logs. Load only an ID confirmed by this peer.
use super::*;
use std::collections::{HashMap, HashSet};
use time::{format_description::well_known::Rfc3339, OffsetDateTime};

pub(super) struct Row {
    id: String,
    title: Option<String>,
    updated: String,
    ts: Option<OffsetDateTime>,
}
pub(super) struct Selected {
    pub id: String,
    pub title: Option<String>,
}
pub(super) fn rows(acp: &Acp) -> Result<Vec<Row>, String> {
    let a = &acp.0;
    if !a.state.lock().unwrap().caps["sessionCapabilities"]["list"].is_object() {
        return Err("provider does not advertise project history".into());
    }
    let dir = a.cwd.to_str().ok_or("non-UTF8 project directory")?;
    let mut p = json!({"cwd":dir});
    let mut cursors = HashSet::new();
    let deadline = Instant::now() + Duration::from_secs(5);
    let mut records: HashMap<String, Row> = HashMap::new();
    let mut foreign = HashSet::new();
    for _ in 0..4 {
        let left = deadline
            .checked_duration_since(Instant::now())
            .ok_or("history timed out")?;
        let page = a.call("session/list", p, left)?;
        let page_rows = page["sessions"]
            .as_array()
            .filter(|a| a.len() <= 1024)
            .ok_or("invalid ACP history")?;
        for s in page_rows {
            let Some(id) = text_value(&s["sessionId"], 1024) else {
                continue;
            };
            if s["cwd"].as_str() != Some(dir) {
                foreign.insert(id.to_owned());
                continue;
            }
            let updated = s["updatedAt"]
                .as_str()
                .filter(|v| v.len() <= 64)
                .unwrap_or_default();
            let ts = OffsetDateTime::parse(updated, &Rfc3339).ok();
            records.entry(id.into()).or_insert_with(|| Row {
                id: id.into(),
                title: text_value(&s["title"], 512)
                    .filter(|t| *t != "未命名会话")
                    .map(str::to_owned),
                updated: updated.into(),
                ts,
            });
        }
        let Some(cursor) = text_value(&page["nextCursor"], 2048) else {
            break;
        };
        if !cursors.insert(cursor.to_owned()) {
            break;
        }
        p = json!({"cwd":dir,"cursor":cursor});
    }
    let mut rows: Vec<_> = records
        .into_values()
        .filter(|r| !foreign.contains(&r.id))
        .collect();
    rows.sort_by(|a, b| b.ts.cmp(&a.ts).then_with(|| a.id.cmp(&b.id)));
    rows.truncate(50);
    Ok(rows)
}
pub(super) fn choose(acp: &Acp, resume: Option<&str>) -> Result<Selected, String> {
    let rows = rows(acp)?;
    if let Some(id) = resume {
        return rows
            .into_iter()
            .find(|r| r.id == id)
            .map(|r| Selected {
                id: r.id,
                title: r.title,
            })
            .ok_or_else(|| "cannot confirm session belongs to this project".into());
    }
    let first = rows.first().ok_or("no session in this project")?;
    if rows.len() > 1 && (first.ts.is_none() || rows[1].ts == first.ts) {
        return Err("no unambiguous latest session; select a history entry".into());
    }
    Ok(Selected {
        id: first.id.clone(),
        title: first.title.clone(),
    })
}
pub fn list(harness: &str, cwd: &Path) -> Result<Value, String> {
    let acp = connect(
        harness,
        cwd,
        Sink {
            hub: std::sync::Weak::new(),
            target: String::new(),
        },
    )?;
    if !acp.0.state.lock().unwrap().caps["sessionCapabilities"]["list"].is_object() {
        return Ok(json!({"sessions":[]}));
    }
    Ok(
        json!({"sessions":rows(&acp)?.into_iter().map(|r|json!({"id":r.id,"title":r.title.as_deref().unwrap_or("未命名会话"),
        "cwd":cwd,"updated_at":r.updated,"step_count":0,"status":"history"})).collect::<Vec<_>>()}),
    )
}
