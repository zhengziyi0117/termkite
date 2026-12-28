//! AISW's machine interface owns the credential store. Only return display metadata.
use crate::{
    capture::capture,
    catalog::{aisw, Aisw},
};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::{sync::Mutex, time::Duration};

const TOOLS: &[&str] = &["agy", "codex", "claude", "gemini"];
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

#[derive(Serialize)]
struct Tool {
    tool: String,
    available: bool,
    active: String,
    applied: bool,
    profiles: Vec<Profile>,
}

#[derive(Serialize)]
struct Profile {
    name: String,
    label: String,
    oauth: bool,
}

fn valid_name(s: &str) -> bool {
    (1..=32).contains(&s.len())
        && !s.starts_with('-')
        && s.bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
}

fn valid_label(s: &str) -> bool {
    s.len() <= 160
        && !s.chars().any(|c| {
            c.is_control() || matches!(c, '\u{202a}'..='\u{202e}' | '\u{2066}'..='\u{2069}')
        })
}

/// Foreground PTY only. Installing software and interactive sign-in are never RPC actions.
pub(crate) fn terminal(args: &[String]) -> Result<(), String> {
    let mut cmd = match args {
        [install] if install == "install" => match aisw() {
            Aisw::Installable(cargo) => cargo,
            Aisw::Ready(_) => return Err("aisw is already installed. Refresh AI accounts.".into()),
            _ => return Err("Check Cargo and permissions on ~/.cargo/bin.".into()),
        },
        [login, tool, name, label]
            if login == "login"
                && valid_name(name)
                && valid_label(label)
                && !label.starts_with('-') =>
        {
            let cli = match tool.as_str() {
                "agy" => "antigravity",
                "codex" | "claude" => tool,
                _ => return Err(INVALID.into()),
            };
            let Aisw::Ready(mut cmd) = aisw() else {
                return Err("aisw unavailable. Refresh AI accounts.".into());
            };
            cmd.args(["add", cli, name, "--credential-backend", "system-keyring"]);
            if !label.is_empty() {
                cmd.args(["--label", label]);
            }
            cmd
        }
        _ => return Err(INVALID.into()),
    };
    if cmd.status().is_ok_and(|s| s.success()) {
        println!("Return to AI accounts and refresh.");
        Ok(())
    } else {
        Err("Check the terminal output before trying again.".into())
    }
}

fn run(args: &[&str], seconds: u64) -> Result<Value, &'static str> {
    let Aisw::Ready(mut cmd) = aisw() else {
        return Err("missing");
    };
    cmd.arg("--non-interactive").args(args).arg("--json");
    let bytes = capture(&mut cmd, 256 * 1024, Duration::from_secs(seconds))?;
    serde_json::from_slice(&bytes).map_err(|_| INVALID)
}

fn inventory(list: &Value, status: &Value) -> Result<Vec<Tool>, &'static str> {
    let rows = status.as_array().ok_or(INVALID)?;
    if !list.is_object()
        || !rows
            .iter()
            .any(|r| r["tool"].as_str().is_some_and(|id| TOOLS.contains(&id)))
    {
        return Err(INVALID);
    }
    let mut tools = Vec::new();
    for &id in TOOLS {
        let mut matching = rows.iter().filter(|s| s["tool"] == id);
        let Some(row) = matching.next() else { continue };
        let available = row["binary_found"].as_bool().ok_or(INVALID)?;
        let group = &list[id];
        let accounts = group["profiles"].as_array().ok_or(INVALID)?;
        if matching.next().is_some()
            || group.get("active").is_none()
            || group.get("active") != row.get("active_profile")
            || accounts.len() > 128
        {
            return Err(INVALID);
        }
        let mut profiles: Vec<Profile> = Vec::new();
        for p in accounts {
            let name = p["name"]
                .as_str()
                .filter(|n| valid_name(n))
                .ok_or(INVALID)?;
            let label = p["label"].as_str().unwrap_or_default();
            if !valid_label(label) || profiles.iter().any(|v| v.name == name) {
                return Err(INVALID);
            }
            profiles.push(Profile {
                name: name.into(),
                label: label.into(),
                oauth: p["auth"] == "oauth",
            });
        }
        let active = match &group["active"] {
            Value::Null => String::new(),
            Value::String(s) if profiles.iter().any(|p| &p.name == s) => s.clone(),
            _ => return Err(INVALID),
        };
        if available || !profiles.is_empty() {
            tools.push(Tool {
                tool: id.into(),
                available,
                applied: !active.is_empty()
                    && row["active_profile_applied"] == true
                    && row["credentials_present"] == true,
                active,
                profiles,
            });
        }
    }
    Ok(tools)
}

fn read() -> Result<Vec<Tool>, &'static str> {
    inventory(&run(&["list"], 4)?, &run(&["status"], 12)?)
}

pub fn handle(params: &Value, busy: impl FnOnce(&str) -> bool) -> Result<Value, String> {
    let req: Request = serde_json::from_value(params.clone()).map_err(|_| INVALID)?;
    let Ok(_lock) = LOCK.try_lock() else {
        return Ok(json!({"state":"busy"}));
    };
    match aisw() {
        Aisw::Ready(_) => {}
        Aisw::Installable(_) => return Ok(json!({"state":"installable"})),
        Aisw::Missing => return Ok(json!({"state":"missing"})),
        Aisw::Unsafe => return Ok(json!({"state":"unsafe"})),
    }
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
    if !TOOLS.contains(&tool.as_str()) || !valid_name(&name) || !valid_label(&label) {
        return Err(INVALID.into());
    }
    let cli = if tool == "agy" { "antigravity" } else { &tool };
    let result = if let Some(previous) = previous {
        // Check the confirmation against a fresh inventory before touching shared auth.
        let list = run(&["list"], 4)?;
        let group = &list[&tool];
        let current = if previous.is_empty() {
            Value::Null
        } else {
            json!(previous)
        };
        let mut targets = group["profiles"]
            .as_array()
            .ok_or(INVALID)?
            .iter()
            .filter(|p| p["name"] == name);
        let Some(p) = targets.next() else {
            return Ok(json!({"state":"changed"}));
        };
        if targets.next().is_some()
            || group.get("active") != Some(&current)
            || p["auth"] != "oauth"
            || p["label"].as_str().unwrap_or_default() != label
        {
            return Ok(json!({"state":"changed"}));
        }
        if busy(&tool) {
            return Ok(json!({"state":"busy"}));
        }
        run(&["use", cli, &name], 15).is_ok_and(|v| {
            v["ok"] == true
                && v["command"] == "use"
                && v["result"]["active"][&tool] == name
                && v["result"]["live_match"][&tool] == true
        })
    } else {
        // Never accept AISW's default file backend or allow overwrite on import.
        if tool == "gemini" {
            return Err(INVALID.into());
        }
        if busy(&tool) {
            return Ok(json!({"state":"busy"}));
        }
        run(
            &[
                "add",
                cli,
                &name,
                "--from-live",
                "--credential-backend",
                "system-keyring",
                "--label",
                &label,
            ],
            10,
        )
        .is_ok_and(|v| {
            v["ok"] == true
                && v["command"] == "add"
                && v["result"]["tool"] == tool
                && v["result"]["profile"] == name
                && v["result"]["credential_backend"] == "system_keyring"
                && v["result"]["active"] == true
        })
    };
    // A failed or lost acknowledgement must not trigger another write.
    let tools = read()?;
    let verified = result
        && tools
            .iter()
            .any(|t| t.tool == tool && t.active == name && t.applied);
    Ok(json!({"state":if verified {"ok"} else {"unverified"}, "tools":tools}))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reports_only_verified_defaults_and_rejects_ambiguous_inventory() {
        let mut list =
            json!({"agy":{"active":"a","profiles":[{"name":"a","auth":"oauth","label":null}]}});
        let mut status = json!([{"tool":"agy","binary_found":true,"active_profile":"a","credentials_present":true}]);
        assert!(!inventory(&list, &status).unwrap()[0].applied);
        status[0]["active_profile_applied"] = json!(true);
        assert!(inventory(&list, &status).unwrap()[0].applied);
        status[0]["active_profile"] = json!("b");
        assert!(inventory(&list, &status).is_err());
        status[0]["active_profile"] = json!("a");
        list["agy"]["profiles"][0]["label"] = json!("spoof\u{202e}abc");
        assert!(inventory(&list, &status).is_err());
        list["agy"]["profiles"] = json!([{"name":"a"}, {"name":"a"}]);
        assert!(inventory(&list, &status).is_err());
        assert!(matches_harness("agy", "acp:antigravity-acp"));
        assert!(!matches_harness("agy", "acp:unrelated"));
    }
}
