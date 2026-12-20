//! Thread defaults are the ceiling for ordinary switches. Full access requires
//! a fresh, explicit selection for this thread and compatible host requirements.
use super::*;

#[derive(Default)]
pub(super) struct Access {
    workspace: Option<Value>,
    approval: String,
    pub applied: String,
    pub requirements: Option<Value>,
    pub override_turn: bool,
}

fn allows(list: &Value, name: &str) -> bool {
    list.is_null()
        || list
            .as_array()
            .is_some_and(|xs| xs.iter().any(|x| x == name))
}

impl Access {
    pub fn startup(v: &Value, settings: &mut Settings) -> Result<Self, String> {
        let approval = v["approvalPolicy"]
            .as_str()
            .ok_or("missing Codex approval policy")?;
        let sandbox = &v["sandbox"];
        let mode = match (sandbox["type"].as_str(), approval) {
            (Some("readOnly"), "on-request" | "untrusted") => "read-only",
            (Some("workspaceWrite"), "on-request" | "untrusted")
                if settings.mode != "read-only" =>
            {
                "default"
            }
            (Some("workspaceWrite"), "never") if settings.mode == "auto" => "auto",
            _ => return Err("incompatible Codex access policy".into()),
        };
        if v["approvalsReviewer"] != "user" {
            return Err("incompatible Codex approvals reviewer".into());
        }
        settings.mode = mode.into();
        Ok(Self {
            workspace: (mode != "read-only").then(|| sandbox.clone()),
            approval: if approval == "never" {
                "on-request"
            } else {
                approval
            }
            .into(),
            applied: mode.into(),
            ..Self::default()
        })
    }

    pub fn modes(&self) -> Vec<&'static str> {
        let mut modes = vec![];
        let constraints = self.requirements.as_ref().unwrap_or(&Value::Null);
        let allowed = |sandbox: &str, approval: &str| {
            let profiles = &constraints["allowedPermissionProfiles"];
            let profile = match sandbox {
                "workspace-write" => ":workspace",
                "read-only" => ":read-only",
                "danger-full-access" => ":danger-full-access",
                _ => return false,
            };
            allows(&constraints["allowedSandboxModes"], sandbox)
                && allows(&constraints["allowedApprovalPolicies"], approval)
                && (profiles.is_null() || profiles[profile] == true)
        };
        if allowed("read-only", &self.approval) {
            modes.push("read-only");
        }
        if self.workspace.is_some() {
            if allowed("workspace-write", &self.approval) {
                modes.push("default");
            }
            if self.requirements.is_some()
                && self.approval == "on-request"
                && modes.contains(&"default")
            {
                if allowed("workspace-write", "never") {
                    modes.push("auto");
                }
                if allowed("danger-full-access", "never") {
                    modes.push("full");
                }
            }
        }
        modes
    }

    pub fn apply(&self, mode: &str, params: &mut Value) -> Result<(), String> {
        if !self.override_turn {
            return Ok(());
        }
        params["sandboxPolicy"] = match mode {
            "read-only" => json!({"type":"readOnly","networkAccess":false}),
            "default" | "auto" => self
                .workspace
                .clone()
                .ok_or("missing original Codex workspace")?,
            "full" => json!({"type":"dangerFullAccess"}),
            _ => return Err("unsupported Codex mode".into()),
        };
        params["approvalPolicy"] = json!(if matches!(mode, "full" | "auto") {
            "never"
        } else {
            &self.approval
        });
        params["approvalsReviewer"] = json!("user");
        Ok(())
    }
}

impl State {
    pub(super) fn select_access(&mut self, arg: &str) -> Result<(), String> {
        let mode = match arg {
            "plan" => "read-only", // Legacy command was always sandbox-only.
            _ if arg.strip_prefix("full ") == Some(self.thread.as_str())
                && !self.thread.is_empty() =>
            {
                "full"
            }
            "full" => return Err("confirm Full Access for this Codex thread".into()),
            _ => arg,
        };
        if !self.access.modes().contains(&mode) {
            return Err("Codex access mode unavailable".into());
        }
        self.settings.mode = mode.into();
        self.access.override_turn = true;
        Ok(())
    }

    pub(super) fn settings_updated(&mut self, v: &Value) -> Result<(), String> {
        let actual = match (
            v["sandboxPolicy"]["type"].as_str(),
            v["approvalPolicy"].as_str().unwrap_or_default(),
        ) {
            (Some("workspaceWrite"), "on-request" | "untrusted") => "default",
            (Some("readOnly"), "on-request" | "untrusted") => "read-only",
            (Some("workspaceWrite"), "never") => "auto",
            (Some("dangerFullAccess"), "never") => "full",
            _ => return Err("unexpected Codex access policy".into()),
        };
        if v["approvalsReviewer"] != "user"
            || (matches!(actual, "full" | "auto")
                && self.settings.mode != actual
                && self.access.applied != actual)
        {
            return Err("unexpected Codex permission change".into());
        }
        // An idle notification must not consume a pending downgrade or escalation.
        if !matches!(self.turn, Turn::Idle) || self.settings.mode == self.access.applied {
            self.settings.mode = actual.into();
        }
        self.access.applied = actual.into();
        if v["approvalPolicy"] == "untrusted" {
            if matches!(self.settings.mode.as_str(), "full" | "auto") {
                self.settings.mode = actual.into();
            }
            self.access.approval = "untrusted".into();
        }
        Ok(())
    }
}
