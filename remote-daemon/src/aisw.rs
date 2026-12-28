//! Only display metadata crosses SSH. The host account library owns all credentials.
mod vault;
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

// aisw probes every tool on PATH when it verifies a switch. Only expose the
// trusted Agy binary, and only when its unified-login marker needs a version.
fn agy_probe(args: &[&str]) -> Result<Option<tempfile::TempDir>, &'static str> {
    use std::os::unix::fs::{symlink, PermissionsExt};
    if !matches!(args, ["use" | "import", "agy", ..] | ["status-agy"])
        || !aisw_core::runtime::user_home()
            .is_some_and(|home| home.join(".gemini/antigravity-unified-session").is_file())
    {
        return Ok(None);
    }
    let exe = crate::catalog::account_executable("agy").ok_or(INVALID)?;
    let dir = tempfile::Builder::new()
        .permissions(std::fs::Permissions::from_mode(0o700))
        .tempdir_in("/tmp")
        .map_err(|_| INVALID)?;
    symlink(exe, dir.path().join("agy")).map_err(|_| INVALID)?;
    Ok(Some(dir))
}

fn run<T: DeserializeOwned>(args: &[&str], seconds: u64) -> Result<T, &'static str> {
    let mut cmd = Command::new(env::current_exe().map_err(|_| INVALID)?);
    cmd.arg("--account-worker").args(args);
    let probe = agy_probe(args)?;
    if args != ["list"] {
        cmd.env(
            "PATH",
            probe
                .as_ref()
                .map_or(std::path::Path::new("/dev/null"), |p| p.path()),
        );
    }
    let bytes = capture(&mut cmd, 256 * 1024, Duration::from_secs(seconds))?;
    serde_json::from_slice(&bytes).map_err(|_| INVALID)
}

fn read(verify_agy: bool) -> Result<Vec<Tool>, &'static str> {
    let mut tools: Vec<Tool> = run(&["list"], 4)?;
    if tools.iter().any(|t| !t.active.is_empty()) {
        // A locked account must not make the rest of the inventory disappear.
        let op = if verify_agy { "status-agy" } else { "status" };
        if let Ok(rows) = run::<Vec<Value>>(&[op], 12) {
            apply_status(&mut tools, &rows)?;
        }
    }
    Ok(tools)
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
            && result["source"] == "from_live"
    }
}

pub fn handle(params: &Value, busy: impl FnOnce(&str) -> bool) -> Result<Value, String> {
    let req: Request = serde_json::from_value(params.clone()).map_err(|_| INVALID)?;
    let Ok(_lock) = LOCK.try_lock() else {
        return Ok(json!({"state":"busy"}));
    };
    let (tool, name, label, previous) = match req {
        Request::List {} => return Ok(json!({"state":"ok", "tools":read(false)?})),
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
        None => target.is_none() && group.profiles.len() < 128,
    };
    if !confirmed {
        return Ok(json!({"state":"changed"}));
    }
    if busy(&tool) {
        return Ok(json!({"state":"busy"}));
    }
    let switching = previous.is_some();
    let reply = if switching {
        run::<Value>(&["use", &tool, &name], 15)
    } else {
        run::<Value>(&["import", &tool, &name, &label], 13)
    };
    // Always re-read on a lost acknowledgement, never repeat a write.
    let tools = read(tool == "agy")?;
    let group = tools.iter().find(|t| t.tool == tool);
    let state = outcome(reply.as_ref().ok(), group, &name, &label, switching);
    Ok(json!({"state":state, "tools":tools}))
}

fn outcome<'a>(
    reply: Option<&'a Value>,
    group: Option<&Tool>,
    name: &str,
    label: &str,
    switching: bool,
) -> &'a str {
    let (Some(v), Some(t)) = (reply, group) else {
        return "unverified";
    };
    let recorded = t
        .profiles
        .iter()
        .any(|p| p.name == name && p.label == label && p.oauth);
    if !switching && recorded && acknowledged(v, &t.tool, name, false) {
        return "saved";
    }
    if switching
        && recorded
        && t.active == name
        && t.applied
        && acknowledged(v, &t.tool, name, true)
    {
        return "ok";
    }
    if !switching && recorded {
        return "partial";
    }
    match v["failure"].as_str() {
        Some(
            code @ ("busy"
            | "changed"
            | "already_saved"
            | "no_login"
            | "unsupported_login"
            | "unreadable"
            | "storage_unavailable"
            | "locked"
            | "save_failed"
            | "switch_failed"
            | "unsupported_switch"),
        ) => code,
        _ => "unverified",
    }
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
    fn a_saved_account_does_not_require_a_verified_default_but_switching_does() {
        let mut group = Tool {
            tool: "codex".into(),
            available: true,
            active: "other".into(),
            applied: false,
            profiles: vec![Profile {
                name: "a".into(),
                label: "Sample".into(),
                oauth: true,
            }],
        };
        let add = json!({"ok":true,"command":"add","result":{"tool":"codex","profile":"a","source":"from_live","credential_backend":"system_keyring"}});
        assert_eq!(
            outcome(Some(&add), Some(&group), "a", "Sample", false),
            "saved"
        );
        assert_eq!(
            outcome(Some(&add), Some(&group), "a", "old", false),
            "unverified"
        );
        assert_eq!(
            outcome(None, Some(&group), "a", "Sample", false),
            "unverified"
        );
        let reply = json!({"ok":true,"command":"use","result":{"active":{"codex":"a"},"live_match":{"codex":true}}});
        group.active = "a".into();
        assert_eq!(
            outcome(Some(&reply), Some(&group), "a", "Sample", true),
            "unverified"
        );
        group.applied = true;
        assert_eq!(
            outcome(Some(&reply), Some(&group), "a", "Sample", true),
            "ok"
        );
        let unknown = json!({"failure":"untrusted diagnostic"});
        assert_eq!(
            outcome(Some(&unknown), Some(&group), "b", "", false),
            "unverified"
        );
    }

    #[test]
    fn requires_matching_acknowledgement_and_secure_storage() {
        let mut add = json!({"ok":true,"command":"add","result":{"tool":"agy","profile":"a","credential_backend":"system_keyring","source":"from_live","active":true}});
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
