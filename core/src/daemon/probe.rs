use crate::agents::Agent;
use crate::ssh::shell_quote;
use serde::Serialize;

#[derive(Debug, Clone, Serialize, Default)]
pub struct AiProbeResult {
    pub installed: bool,
    pub acp_providers: Vec<String>,
    pub acp_config_error: bool,
}

pub fn probe_script() -> String {
    // The probe is the daemon's registry, not a second list of guessed aliases.
    // Isolated mode prevents importing Python modules from a project directory.
    let script = format!(
        "{}\npython3 -I -S -c {} 2>/dev/null",
        super::daemon_path_prefix(),
        shell_quote(include_str!("tk_acp_providers.py"))
    );
    format!("/bin/sh -c {}", shell_quote(&script))
}

pub fn parse_probe_output(raw: &str) -> AiProbeResult {
    let mut result = AiProbeResult::default();
    for line in raw.lines().map(str::trim) {
        match line {
            "TERMKITE_AI_READY" => result.installed = true,
            "TERMKITE_ACP_CONFIG_ERROR" => result.acp_config_error = true,
            _ => {
                if let Some(id) = line.strip_prefix("TERMKITE_ACP=") {
                    if Agent::is_acp_provider(id)
                        && result.acp_providers.len() < 96
                        && !result.acp_providers.iter().any(|p| p == id)
                    {
                        result.acp_providers.push(id.to_owned());
                    }
                }
            }
        }
    }
    if !result.installed {
        result.acp_providers.clear();
    }
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn requires_explicit_readiness() {
        assert!(!parse_probe_output("welcome\nrunning=1").installed);
        assert!(parse_probe_output("welcome\nTERMKITE_AI_READY\r\n").installed);
        assert!(parse_probe_output("TERMKITE_ACP=acp:x")
            .acp_providers
            .is_empty());
    }

    #[cfg(unix)]
    #[test]
    fn probe_finds_installed_argv_without_running_it() {
        use std::fs;
        use std::os::unix::fs::PermissionsExt;
        use std::process::Command;

        if Command::new("python3").arg("--version").output().is_err() {
            return;
        }
        let root = std::env::temp_dir().join(format!("termkite-acp-{}", std::process::id()));
        fs::create_dir(&root).unwrap();
        let bin = root.join("bin");
        let config = root.join(".config/termkite");
        fs::create_dir_all(&bin).unwrap();
        fs::create_dir_all(&config).unwrap();
        let exe = bin.join("pi-acp");
        fs::write(&exe, "#!/bin/sh\ntouch \"$HOME/ran\"\n").unwrap();
        fs::set_permissions(&exe, fs::Permissions::from_mode(0o700)).unwrap();
        fs::write(config.join("acp.json"), r#"{"fixture":["pi-acp"]}"#).unwrap();
        let output = Command::new("/bin/sh")
            .args(["-c", &probe_script()])
            .env("HOME", &root)
            .env("PATH", &bin)
            .output()
            .unwrap();
        let result = parse_probe_output(&String::from_utf8_lossy(&output.stdout));
        assert!(result.installed);
        assert!(result.acp_providers.iter().any(|p| p == "acp:pi-acp"));
        assert!(result.acp_providers.iter().any(|p| p == "acp:fixture"));
        assert!(!root.join("ran").exists());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn only_accepts_distinct_opaque_ids() {
        let result = parse_probe_output(
            "TERMKITE_AI_READY\nTERMKITE_ACP_CONFIG_ERROR\nTERMKITE_ACP=acp:pi-acp\r\n\
             TERMKITE_ACP=acp:pi-acp\nTERMKITE_ACP=acp:../codex\nTERMKITE_ACP=claude\n\
             TERMKITE_ACP=acp:custom-2.1\nTERMKITE_ACP=acp:test run",
        );
        assert_eq!(result.acp_providers, ["acp:pi-acp", "acp:custom-2.1"]);
        assert!(result.acp_config_error);
    }
}
