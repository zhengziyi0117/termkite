//! Show only grants we can describe completely. Keep the exact validated profile
//! on the daemon; mobile decisions cannot add paths or change the lifetime.
use super::*;

fn known(v: &Value, keys: &[&str]) -> bool {
    v.as_object()
        .is_some_and(|o| o.keys().all(|k| keys.contains(&k.as_str())))
}

fn path(v: &Value) -> Option<&str> {
    v.as_str().filter(|p| {
        p.starts_with('/')
            && p.len() <= 1024
            && !p.chars().any(|c| {
                c.is_control() || matches!(c, '\u{202a}'..='\u{202e}' | '\u{2066}'..='\u{2069}')
            })
    })
}

pub(super) fn summary(p: &Value) -> Option<String> {
    let profile = &p["permissions"];
    if !known(
        p,
        &[
            "threadId",
            "turnId",
            "itemId",
            "cwd",
            "environmentId",
            "reason",
            "startedAtMs",
            "permissions",
        ],
    ) || !known(profile, &["network", "fileSystem"])
        || !p["itemId"].as_str().is_some_and(|v| !v.is_empty())
        || path(&p["cwd"]).is_none()
    {
        return None;
    }
    let mut lines = Vec::new();
    if !profile["network"].is_null() {
        if profile["network"] != json!({"enabled":true}) {
            return None;
        }
        lines.push("Network".to_owned());
    }
    let fs = &profile["fileSystem"];
    if !fs.is_null() {
        if !known(fs, &["read", "write", "entries", "globScanMaxDepth"])
            || !fs["globScanMaxDepth"].is_null()
        {
            return None;
        }
        for access in ["read", "write"] {
            if !fs[access].is_null() {
                for entry in fs[access].as_array()? {
                    lines.push(format!("{access} {}", path(entry)?));
                }
            }
        }
        if !fs["entries"].is_null() {
            for e in fs["entries"].as_array()? {
                let dest = &e["path"];
                let access = e["access"].as_str()?;
                if !known(e, &["access", "path"])
                    || !matches!(access, "read" | "write")
                    || !known(dest, &["type", "path"])
                    || dest["type"] != "path"
                {
                    return None;
                }
                lines.push(format!("{access} {}", path(&dest["path"])?));
            }
        }
    }
    if lines.is_empty() || lines.len() > 32 {
        return None;
    }
    let summary = lines.join("\n");
    (summary.len() <= 4096).then_some(summary)
}

pub(super) fn decision(profile: Option<&Value>, allow: bool) -> Value {
    match profile {
        Some(grant) if allow => json!({"permissions":grant,"scope":"turn"}),
        Some(_) => json!({"permissions":{},"scope":"turn"}),
        None => json!({"decision":if allow {"accept"}else{"decline"}}),
    }
}
