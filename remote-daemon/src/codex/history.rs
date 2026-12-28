//! History is read via App Server. Never scan rollout files or pass a path/history from the phone.
use super::*;
use std::{collections::HashSet, sync::OnceLock};

const PAGE: usize = 40;
static OPEN: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();

/// Two phone sessions must not independently drive the same native thread.
pub(super) struct Reservation(String);
impl Reservation {
    pub(super) fn acquire(id: &str) -> Result<Self, String> {
        let mut open = OPEN.get_or_init(Default::default).lock().unwrap();
        if !open.insert(id.to_owned()) {
            return Err("Codex thread already open in TermKite".into());
        }
        Ok(Self(id.into()))
    }
}
impl Drop for Reservation {
    fn drop(&mut self) {
        OPEN.get().unwrap().lock().unwrap().remove(&self.0);
    }
}

fn native_id(s: &str) -> bool {
    !s.is_empty()
        && s.len() <= 256
        && s.bytes()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, b'-' | b'_'))
}
fn same_project(v: &Value, cwd: &str) -> bool {
    v["cwd"].as_str() == Some(cwd)
        && v["id"].as_str().is_some_and(native_id)
        && v["archived"] != true
        && v["ephemeral"] != true
}
fn busy(v: &Value) -> bool {
    v.pointer("/status/type").and_then(Value::as_str) == Some("active")
        || v["status"] == "active"
        || v["turns"]
            .as_array()
            .is_some_and(|a| a.iter().any(|t| t["status"] == "inProgress"))
}
fn project_rows(core: &Core, wanted: Option<&str>) -> Result<Vec<Value>, String> {
    let mut p = json!({"cwd":core.cwd,"archived":false,"limit":PAGE,"sortKey":"updated_at","sortDirection":"desc"});
    if let Some(id) = wanted {
        if !native_id(id) {
            return Err("invalid Codex thread id".into());
        }
        p["includedThreadIds"] = json!([id]);
    }
    let mut out = Vec::new();
    let mut cursors = HashSet::new();
    // Bound work if an older peer ignores cwd or id filters. A miss is never
    // permission to resume or search for a substitute in another directory.
    for _ in 0..3 {
        let result = core.call("thread/list", p.clone())?;
        let rows = result["data"]
            .as_array()
            .ok_or("invalid Codex thread list")?;
        for row in rows.iter().take(PAGE) {
            if !same_project(row, &core.cwd) || wanted.is_some_and(|v| row["id"] != v) {
                continue;
            }
            let id = row["id"].as_str().unwrap();
            if out.iter().any(|r: &Value| r["id"] == id) {
                continue;
            }
            out.push(row.clone());
            if wanted.is_some() || out.len() >= PAGE {
                return Ok(out);
            }
        }
        let Some(cur) = result["nextCursor"]
            .as_str()
            .filter(|v| !v.is_empty() && v.len() <= 1024)
        else {
            break;
        };
        if !cursors.insert(cur.to_owned()) {
            break;
        }
        p["cursor"] = json!(cur);
    }
    Ok(out)
}
pub(super) fn list(core: &Core) -> Result<Value, String> {
    let out=project_rows(core,None)?.into_iter().map(|r|{
        let title=r["name"].as_str().filter(|s|!s.is_empty()).or_else(||r["preview"].as_str()).unwrap_or("Codex");
        let updated=r["updatedAt"].as_u64().map(|n|n.to_string()).unwrap_or_default();
        json!({"id":r["id"],"cwd":core.cwd,"title":title.chars().take(80).collect::<String>(),"updated_at":updated,
            "step_count":r["turns"].as_array().map_or(0,Vec::len),"status":r.pointer("/status/type").and_then(Value::as_str).or(r["status"].as_str()).unwrap_or("")})
    }).collect::<Vec<_>>();
    Ok(json!({"sessions":out}))
}

pub(super) fn choose(
    core: &Core,
    wanted: Option<&str>,
    latest: bool,
) -> Result<Option<String>, String> {
    if wanted.is_some() && latest {
        return Err("choose either a thread id or continue_last".into());
    }
    if wanted.is_none() && !latest {
        return Ok(None);
    }
    let mut rows = project_rows(core, wanted)?;
    if rows.is_empty() {
        return Err("no matching Codex thread in this project".into());
    }
    if wanted.is_none() {
        // Verify ordering locally (older peers may not apply the requested sort).
        if rows.iter().any(|r| r["updatedAt"].as_u64().is_none()) {
            return Err("missing Codex history timestamp; select a thread".into());
        }
        rows.sort_by_key(|r| std::cmp::Reverse(r["updatedAt"].as_u64().unwrap()));
        if rows.len() > 1 && rows[0]["updatedAt"] == rows[1]["updatedAt"] {
            return Err("ambiguous latest Codex thread; select a thread".into());
        }
    }
    let row = &rows[0];
    if busy(row) {
        return Err("cannot resume a running Codex thread".into());
    }
    Ok(Some(row["id"].as_str().unwrap().into()))
}

pub(super) fn verify_resume(v: &Value, cwd: &str, id: &str) -> Result<(), String> {
    let t = &v["thread"];
    if t["id"] != id || !same_project(t, cwd) || busy(t) || v["cwd"].as_str() != Some(cwd) {
        return Err("Codex resume did not confirm idle thread and project".into());
    }
    Ok(())
}

/// Keep only historical user/assistant UI text. No reasoning, credentials,
/// tool inputs/outputs or untrusted approval cards reconstructed from history.
pub(super) fn messages(v: &Value) -> Vec<Value> {
    let mut out = std::collections::VecDeque::new();
    for turn in v
        .pointer("/thread/turns")
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
    {
        for item in turn["items"].as_array().into_iter().flatten() {
            let (role, content) = match item["type"].as_str() {
                Some("agentMessage") => (
                    "assistant",
                    item["text"]
                        .as_str()
                        .unwrap_or("")
                        .chars()
                        .take(4096)
                        .collect::<String>(),
                ),
                Some("userMessage") => (
                    "user",
                    item["content"]
                        .as_array()
                        .into_iter()
                        .flatten()
                        .filter(|c| c["type"] == "text")
                        .filter_map(|c| c["text"].as_str())
                        .flat_map(str::chars)
                        .take(4096)
                        .collect(),
                ),
                _ => continue,
            };
            if content.is_empty() {
                continue;
            }
            if out.len() == 24 {
                out.pop_front();
            }
            // A clipped history preview cannot stand in for a complete reply in a handoff.
            let mut message = json!({"role":role,"text":content});
            if role == "assistant"
                && item["text"]
                    .as_str()
                    .is_some_and(|s| s.len() > content.len())
            {
                message["text_truncated"] = json!(true);
            }
            if role == "assistant"
                && (item["phase"] == "commentary"
                    || matches!(turn["status"].as_str(), Some("interrupted" | "failed")))
            {
                message["handoff_blocked"] = json!(true);
            }
            out.push_back(message);
        }
    }
    out.into()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn native_reservation_released_only_on_drop() {
        let k = "stage2-test-reserved";
        let token = Reservation::acquire(k).unwrap();
        assert!(Reservation::acquire(k).is_err());
        drop(token);
        assert!(Reservation::acquire(k).is_ok());
    }
    #[test]
    fn resume_response_must_confirm_same_thread_and_project() {
        let base =
            json!({"cwd":"/a","thread":{"id":"fixture","cwd":"/a","status":{"type":"idle"}}});
        assert!(verify_resume(&base, "/a", "fixture").is_ok());
        for (path, value) in [
            ("/cwd", json!("/b")),
            ("/thread/cwd", json!("/b")),
            ("/thread/id", json!("wrong")),
            ("/thread/status", json!({"type":"active"})),
        ] {
            let mut bad = base.clone();
            *bad.pointer_mut(path).unwrap() = value;
            assert!(verify_resume(&bad, "/a", "fixture").is_err());
        }
    }
    #[test]
    fn history_keeps_only_visible_text() {
        let value = json!({"thread":{"turns":[{"items":[{"type":"userMessage","content":[{"type":"text","text":"hello"}]},
        {"type":"agentMessage","text":"answer"},{"type":"reasoning","text":"omit"},{"type":"commandExecution","aggregatedOutput":"omit2"}]}]}});
        assert_eq!(
            messages(&value),
            vec![
                json!({"role":"user","text":"hello"}),
                json!({"role":"assistant","text":"answer"})
            ]
        );
    }

    #[test]
    fn clipped_assistant_history_is_marked_before_it_can_be_quoted() {
        let exact = "文".repeat(4096);
        let rows = messages(&json!({"thread":{"turns":[{"items":[
            {"type":"agentMessage","text":exact},
            {"type":"agentMessage","text":format!("{exact}余")}
        ]}]}}));
        assert_eq!(rows[0]["text"], exact);
        assert_ne!(rows[0]["text_truncated"], true);
        assert_eq!(rows[1]["text"], exact);
        assert_eq!(rows[1]["text_truncated"], true);
    }
}

pub(super) fn load_messages(core: &Core, v: &Value, id: &str) -> Result<Vec<Value>, String> {
    if v.pointer("/thread/turns")
        .and_then(Value::as_array)
        .is_some_and(|r| !r.is_empty())
    {
        return Ok(messages(v));
    }
    // Prefer the bounded modern history API. A peer that cannot return the requested
    // transcript reports an error rather than silently pretending this is a blank thread.
    let mut page = core.call(
        "thread/turns/list",
        json!({"threadId":id,"limit":8,"sortDirection":"desc","itemsView":"full"}),
    )?;
    let turns = page["data"]
        .as_array_mut()
        .ok_or("invalid Codex turns page")?;
    if turns.len() > 8
        || turns
            .iter()
            .any(|r| !r["items"].is_array() || r["status"] == "inProgress")
    {
        return Err("invalid or active Codex history".into());
    }
    turns.reverse();
    Ok(messages(&json!({"thread":{"turns":turns}})))
}
