//! Limits and projections at the native Codex wire boundary.
use crate::activities::{clip_utf8_bytes, extract_content_text, fit_tool_wire, ActivityToolEvent};
use serde_json::{json, Value};
/// Never make an unfamiliar grant look like an ordinary one-shot action. Preserve the complete
/// accepted native request for in-app review; the socket frame and card already have size limits.
fn known_shape(cmd: bool, p: &Value) -> bool {
    let Some(obj) = p.as_object() else {
        return false;
    };
    obj.iter().all(|(k, v)| match k.as_str() {
        "threadId" | "turnId" | "itemId" => v.is_string(),
        "startedAtMs" => v.is_u64(),
        "reason" => v.is_null() || v.is_string(),
        "availableDecisions" => v.as_array().is_some_and(|items| {
            items.iter().any(|d| d == "accept") && items.iter().any(|d| d == "decline")
        }),
        "kind" if cmd => v == "command",
        "approvalId" | "environmentId" | "cwd" | "command" if cmd => v.is_null() || v.is_string(),
        // These are descriptive hints only, and the complete native args are retained for review.
        "commandActions" if cmd => v.is_null() || v.is_array(),
        "networkApprovalContext"
        | "proposedExecpolicyAmendment"
        | "proposedNetworkPolicyAmendments"
            if cmd =>
        {
            v.is_null()
        }
        "grantRoot" if !cmd => v.is_null(),
        _ => false,
    })
}
pub(super) fn review<'a>(method: &str, p: &'a Value) -> (&'static str, Option<&'a str>) {
    let cmd = method == "item/commandExecution/requestApproval";
    let text = if cmd {
        p["command"].as_str()
    } else {
        p["reason"]
            .as_str()
            .filter(|v| !v.trim().is_empty())
            .or(Some("Apply the proposed file change once"))
    };
    let item_ok = p["itemId"].as_str().is_some_and(|s| !s.is_empty());
    let printable = text.filter(|s| !s.trim().is_empty() && s.len() <= 8192 && !s.contains('\0'));
    (
        if cmd { "Bash" } else { "Edit" },
        if item_ok && known_shape(cmd, p) {
            printable
        } else {
            None
        },
    )
}
pub(super) fn details(p: &Value) -> String {
    p.to_string()
}
pub(super) fn tool(method: &str, item: &Value) -> Option<(Value, Option<ActivityToolEvent>)> {
    let id = item["id"].as_str().filter(|s| !s.is_empty())?;
    let kind = item["type"].as_str()?;
    let name = match kind {
        "commandExecution" => "Bash".to_owned(),
        "fileChange" => "Edit".to_owned(),
        "mcpToolCall" => item["tool"]
            .as_str()
            .or_else(|| item["server"].as_str())
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("MCP")
            .to_owned(),
        "webSearch" => "Web".to_owned(),
        "subAgentActivity" => "subagent".to_owned(),
        "collabAgentToolCall" | "collabToolCall" if item["tool"] == "spawnAgent" => {
            "spawn_agent".to_owned()
        }
        "collabAgentToolCall" | "collabToolCall" => item["tool"]
            .as_str()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("collabToolCall")
            .to_owned(),
        _ => return None,
    };
    let state = if kind == "subAgentActivity" {
        match item["kind"].as_str()? {
            "started" | "interacted" => "running",
            "interrupted" => "error",
            "completed" => "done",
            _ => return None,
        }
    } else if method == "item/started" {
        "running"
    } else if item["status"] == "declined" {
        "declined"
    } else if item["status"] == "failed" || item["exitCode"].as_i64().is_some_and(|v| v != 0) {
        "error"
    } else {
        "done"
    };
    let summary = item["command"]
        .as_str()
        .or_else(|| item.pointer("/changes/0/path").and_then(Value::as_str))
        .or_else(|| item["query"].as_str())
        .or_else(|| item["prompt"].as_str())
        .or_else(|| item["agentPath"].as_str())
        .or_else(|| item["role"].as_str())
        .unwrap_or(name.as_str());
    let out_text = item
        .get("aggregatedOutput")
        .or_else(|| item.get("result"))
        .or_else(|| item.get("error"))
        .map(extract_content_text)
        .unwrap_or_default();
    let raw_input = match kind {
        "commandExecution" => item["command"].as_str().map(|c| json!({"command": c})),
        "mcpToolCall" => item.get("arguments").filter(|v| v.is_object()).cloned(),
        "subAgentActivity" | "collabAgentToolCall" | "collabToolCall" => item
            .get("arguments")
            .filter(|v| v.is_object())
            .cloned()
            .or_else(|| item.is_object().then(|| item.clone())),
        _ => None,
    };
    let title = clip_utf8_bytes(summary, 128);
    let mut tool = json!({
        "id": id,
        "name": clip_utf8_bytes(&name, 256),
        "summary": clip_utf8_bytes(summary, 256),
        "input_detail": clip_utf8_bytes(summary, 1500),
        "output_detail": clip_utf8_bytes(&out_text, 4096),
        "status": state,
    });
    fit_tool_wire(&mut tool);
    let child = if kind == "subAgentActivity" {
        Some(item["agentThreadId"].as_str().filter(|id| !id.is_empty())?)
    } else if kind == "collabAgentToolCall" && name == "spawn_agent" {
        item["receiverThreadIds"][0]
            .as_str()
            .filter(|id| !id.is_empty())
    } else {
        None
    };
    let activity = (!(kind == "collabAgentToolCall" && name == "spawn_agent" && child.is_none())
        && matches!(
            kind,
            "commandExecution"
                | "collabToolCall"
                | "collabAgentToolCall"
                | "subAgentActivity"
                | "mcpToolCall"
        ))
    .then(|| ActivityToolEvent {
        call_id: child
            .map(|v| format!("codex-agent-{v}"))
            .unwrap_or_else(|| id.to_owned()),
        name: name.clone(),
        title,
        raw_input,
        output_text: out_text,
        status: if kind == "collabAgentToolCall" && name == "spawn_agent" && state == "done" {
            "running".into()
        } else {
            state.to_owned()
        },
    });
    Some((tool, activity))
}

/// Native error messages may contain paths, credentials or prompt fragments. Keep the
/// category actionable without echoing upstream text, payload, cwd, or arbitrary data.
pub(super) fn native_error(e: &Value) -> &'static str {
    match e["code"].as_i64() {
        Some(-32601) => "this native Codex version does not support that method",
        Some(-32602) => "native Codex rejected the request parameters",
        Some(-32603)
            if e["message"]
                .as_str()
                .is_some_and(|s| s.contains("fs sandbox helper failed")) =>
        {
            "native Codex sandbox startup failed; check the host’s private runtime directory"
        }
        Some(-32603) => "native Codex runtime failed to complete the request",
        Some(401 | 403) => "native Codex access denied; check the host account",
        _ => "Codex RPC rejected",
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn native_errors_never_echo_sensitive_payloads() {
        let m = "sensitive-fixture: fs sandbox helper failed in /private/fixture";
        let err = native_error(&json!({"code":-32603,"message":m,"data":m}));
        assert!(err.contains("sandbox"));
        assert!(!err.contains("fixture"));
        assert_eq!(
            native_error(&json!({"code":-999,"message":m})),
            "Codex RPC rejected"
        );
    }
    #[test]
    fn only_render_explicit_safe_single_use_actions() {
        let cmd = "item/commandExecution/requestApproval";
        let file = "item/fileChange/requestApproval";
        assert!(review(cmd, &json!({"itemId":"i","command":"pwd"}))
            .1
            .is_some());
        for extra in [
            json!({"kind":"writeStdin"}),
            json!({"networkApprovalContext":{"host":"x"}}),
            json!({"availableDecisions":["acceptForSession","decline"]}),
        ] {
            let mut p = json!({"itemId":"i","command":"pwd"});
            p.as_object_mut()
                .unwrap()
                .extend(extra.as_object().unwrap().clone());
            assert!(review(cmd, &p).1.is_none());
        }
        assert!(review(
            file,
            &json!({"itemId":"i","reason":"write file","grantRoot":"/"})
        )
        .1
        .is_none());
    }
}
