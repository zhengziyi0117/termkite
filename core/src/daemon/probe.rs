use crate::agents::Agent;
use serde::{Deserialize, Serialize};
#[derive(Debug, Clone, Serialize, Default)]
pub struct AiProbeResult {
    pub host_platform: String,
    pub installed: bool,
    pub acp_providers: Vec<String>,
    pub acp_config_error: bool,
    pub installed_harnesses: Vec<String>,
    pub probe_error: String,
}
#[derive(Deserialize)]
struct Wire {
    implementation: String,
    version: u32,
    installed: Vec<String>,
    acp_providers: Vec<String>,
    acp_config_error: bool,
}
pub fn parse_probe_output(raw: &str) -> Option<AiProbeResult> {
    if raw.len() > 32 * 1024 {
        return None;
    }
    let w: Wire = serde_json::from_str(raw.trim()).ok()?;
    if w.version != super::DAEMON_VERSION || w.implementation != "termkite-rust-preview" {
        return None;
    }
    let mut r = AiProbeResult {
        acp_config_error: w.acp_config_error,
        ..Default::default()
    };
    for id in w.installed {
        if matches!(id.as_str(), "agy" | "cursor" | "claude" | "codex")
            && !r.installed_harnesses.contains(&id)
        {
            r.installed_harnesses.push(id);
        }
    }
    for id in w.acp_providers {
        if Agent::is_acp_provider(&id)
            && !r.acp_providers.contains(&id)
            && r.acp_providers.len() < 96
        {
            r.acp_providers.push(id);
        }
    }
    r.installed = !r.installed_harnesses.is_empty() || !r.acp_providers.is_empty();
    if !r.installed {
        r.probe_error = "no_agents".into();
    }
    Some(r)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn require_identity_and_filter_opaque_ids() {
        let data = r#"{"version":1,"implementation":"termkite-rust-preview","installed":["codex","other","codex"],"acp_providers":["acp:test","acp:../../same","codex"],"acp_config_error":false}"#;
        let r = parse_probe_output(data).unwrap();
        assert_eq!(r.installed_harnesses, ["codex"]);
        assert_eq!(r.acp_providers, ["acp:test"]);
        assert!(parse_probe_output(&data.replace("preview", "other")).is_none());
        assert!(parse_probe_output("TERMKITE_AI_READY").is_none());
    }
}
