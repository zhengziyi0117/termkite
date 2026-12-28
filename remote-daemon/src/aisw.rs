//! Only display metadata crosses SSH. The host account library owns all credentials.
mod worker;
pub(crate) use worker::{run_worker, terminal};

use crate::capture::capture;
use serde::{de::DeserializeOwned, Deserialize, Serialize};
use serde_json::{json, Value};
use std::{env, process::Command, sync::Mutex, time::Duration};

const INVALID: &str = "invalid AISW data";
static LOCK: Mutex<()> = Mutex::new(());

pub fn matches_harness(tool: &str, harness: &str) -> bool {
    tool == harness
        || matches!(
            (tool, harness),
            ("agy", "acp:antigravity-acp")
                | ("claude", "acp:claude-acp")
                | ("gemini", "acp:gemini")
        )
}

#[derive(Deserialize)]
#[serde(tag = "action", rename_all = "snake_case", deny_unknown_fields)]
enum Request {
    List {},
    Switch {
        tool: String,
        name: String,
        label: String,
        previous: String,
    },
    Import {
        tool: String,
        name: String,
        label: String,
    },
}

#[derive(Serialize, Deserialize)]
struct Tool {
    tool: String,
    available: bool,
    active: String,
    applied: bool,
    profiles: Vec<Profile>,
}

#[derive(Serialize, Deserialize)]
struct Profile {
    name: String,
    label: String,
    oauth: bool,
}

fn valid_name(s: &str) -> bool {
    !s.starts_with('-') && aisw_core::profile::validate_profile_name(s).is_ok()
}

fn valid_label(s: &str) -> bool {
    s.len() <= 160
        && !s.chars().any(|c| {
            c.is_control() || matches!(c, '\u{202a}'..='\u{202e}' | '\u{2066}'..='\u{2069}')
        })
}

fn run<T: DeserializeOwned>(args: &[&str], seconds: u64) -> Result<T, &'static str> {
    let mut cmd = Command::new(env::current_exe().map_err(|_| INVALID)?);
    cmd.arg("--account-worker").args(args);
    if args != ["list"] {
        // Status otherwise runs every installed provider with --version, even on a refresh.
        cmd.env("PATH", "/dev/null");
    }
    let bytes = capture(&mut cmd, 256 * 1024, Duration::from_secs(seconds))?;
    serde_json::from_slice(&bytes).map_err(|_| INVALID)
}

fn apply_status(tools: &mut [Tool], rows: &[Value]) -> Result<(), &'static str> {
    for tool in tools {
        let mut matching = rows.iter().filter(|row| row["tool"] == tool.tool);
        let row = matching.next().ok_or(INVALID)?;
        let expected = if tool.active.is_empty() {
            Value::Null
        } else {
            json!(tool.active)
        };
        if matching.next().is_some() || row.get("active_profile") != Some(&expected) {
            return Err(INVALID);
        }
        tool.applied = !tool.active.is_empty()
            && row["active_profile_applied"] == true
            && row["credentials_present"] == true;
    }
    Ok(())
}

fn read() -> Result<Vec<Tool>, &'static str> {
    let mut tools: Vec<Tool> = run(&["list"], 4)?;
    if tools.iter().any(|t| !t.active.is_empty()) {
        apply_status(&mut tools, &run::<Vec<Value>>(&["status"], 12)?)?;
    }
    Ok(tools)
}

fn acknowledged(v: &Value, tool: &str, name: &str, switch: bool) -> bool {
    if v["ok"] != true {
        return false;
    }
    let result = &v["result"];
    if switch {
        v["command"] == "use"
            && result["active"][tool] == name
            && result["live_match"][tool] == true
    } else {
        v["command"] == "add"
            && result["tool"] == tool
            && result["profile"] == name
            && result["credential_backend"] == "system_keyring"
            && result["active"] == true
    }
}

pub fn handle(params: &Value, busy: impl FnOnce(&str) -> bool) -> Result<Value, String> {
    let req: Request = serde_json::from_value(params.clone()).map_err(|_| INVALID)?;
    let Ok(_lock) = LOCK.try_lock() else {
        return Ok(json!({"state":"busy"}));
    };
    let (tool, name, label, previous) = match req {
        Request::List {} => return Ok(json!({"state":"ok", "tools":read()?})),
        Request::Switch {
            tool,
            name,
            label,
            previous,
        } => (tool, name, label, Some(previous)),
        Request::Import { tool, name, label } => (tool, name, label, None),
    };
    if worker::client(&tool).is_err()
        || !valid_name(&name)
        || !valid_label(&label)
        || (previous.is_none() && (tool == "gemini" || label.starts_with('-')))
    {
        return Err(INVALID.into());
    }
    // Recheck the user's confirmation against the current host before touching shared auth.
    let tools: Vec<Tool> = run(&["list"], 4)?;
    let Some(group) = tools.iter().find(|t| t.tool == tool && t.available) else {
        return Ok(json!({"state":"changed"}));
    };
    let target = group.profiles.iter().find(|p| p.name == name);
    let confirmed = match &previous {
        Some(old) => group.active == *old && target.is_some_and(|p| p.oauth && p.label == label),
        None => target.is_none(),
    };
    if !confirmed {
        return Ok(json!({"state":"changed"}));
    }
    if busy(&tool) {
        return Ok(json!({"state":"busy"}));
    }
    let reply = if previous.is_some() {
        run::<Value>(&["use", &tool, &name], 15)
    } else {
        run::<Value>(&["import", &tool, &name, &label], 10)
    };
    // Always re-read on a lost acknowledgement, never repeat a write.
    let tools = read()?;
    let verified = reply.is_ok_and(|v| acknowledged(&v, &tool, &name, previous.is_some()))
        && tools
            .iter()
            .any(|t| t.tool == tool && t.active == name && t.applied);
    Ok(json!({"state":if verified {"ok"} else {"unverified"}, "tools":tools}))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_unverified_defaults_and_ambiguous_inventory() {
        let mut tools = [Tool {
            tool: "agy".into(),
            available: true,
            active: "a".into(),
            applied: false,
            profiles: vec![],
        }];
        let mut row = json!({"tool":"agy","active_profile":"a","credentials_present":true});
        apply_status(&mut tools, &[row.clone()]).unwrap();
        assert!(!tools[0].applied);
        row["active_profile_applied"] = json!(true);
        apply_status(&mut tools, &[row.clone()]).unwrap();
        assert!(tools[0].applied);
        assert!(apply_status(&mut tools, &[row.clone(), row.clone()]).is_err());
        row["active_profile"] = json!("b");
        assert!(apply_status(&mut tools, &[row]).is_err());
        assert!(matches_harness("agy", "acp:antigravity-acp"));
        assert!(!matches_harness("agy", "acp:unrelated"));
    }

    #[test]
    fn requires_matching_acknowledgement_and_secure_storage() {
        let mut add = json!({"ok":true,"command":"add","result":{"tool":"agy","profile":"a","credential_backend":"system_keyring","active":true}});
        assert!(acknowledged(&add, "agy", "a", false));
        assert!(!acknowledged(&add, "agy", "other", false));
        add["result"]["credential_backend"] = json!("file");
        assert!(!acknowledged(&add, "agy", "a", false));
        let mut switch = json!({"ok":true,"command":"use","result":{"active":{"agy":"a"},"live_match":{"agy":true}}});
        assert!(acknowledged(&switch, "agy", "a", true));
        switch["result"]["live_match"]["agy"] = json!(false);
        assert!(!acknowledged(&switch, "agy", "a", true));
        assert!(!acknowledged(&Value::Null, "agy", "a", true));
    }
}
