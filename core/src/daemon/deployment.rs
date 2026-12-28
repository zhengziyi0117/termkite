use super::{
    daemon_path_prefix,
    probe::{parse_probe_output, AiProbeResult},
};
use crate::ssh::{exec_on_handle_status, exec_on_handle_with_stdin, shell_quote, ClientHandler};
use russh::client::Handle;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};
use tokio::sync::Mutex;
pub struct Asset {
    pub platform: &'static str,
    pub sha: &'static str,
    pub bytes: &'static [u8],
}
include!(concat!(env!("OUT_DIR"), "/host_assets.rs"));

pub struct RemoteDaemon {
    asset: Result<&'static Asset, &'static str>,
    pub ensured: Mutex<Option<Instant>>,
    pub retire_started: AtomicBool,
}
fn platform(s: &str) -> Option<&'static str> {
    let mut it = s.trim().lines().map(str::trim);
    let key = match (it.next()?, it.next()?) {
        ("Linux", "x86_64" | "amd64") => "linux-x86_64",
        ("Linux", "aarch64" | "arm64") => "linux-aarch64",
        _ => return None,
    };
    it.next().is_none().then_some(key)
}
fn inspect_cmd(op: &str, asset: &Asset) -> String {
    format!(
        "/bin/sh -c {} termkite {} {}",
        shell_quote(include_str!("deploy.sh")),
        op,
        asset.sha
    )
}
impl RemoteDaemon {
    pub async fn detect(h: &Handle<ClientHandler>) -> Self {
        let res = exec_on_handle_status(
            h,
            "PATH=/usr/bin:/bin; export PATH; uname -s && uname -m",
            Duration::from_secs(5),
        )
        .await;
        let asset = res
            .ok()
            .filter(|r| r.exit_code == Some(0))
            .ok_or("probe_failed")
            .and_then(|r| platform(&r.stdout).ok_or("unsupported_platform"))
            .and_then(|id| {
                ASSETS
                    .iter()
                    .find(|v| v.platform == id)
                    .ok_or("bundle_unavailable")
            });
        Self {
            asset,
            ensured: Mutex::new(None),
            retire_started: AtomicBool::new(false),
        }
    }
    pub fn command(&self, arg: &str) -> Result<String, String> {
        let asset = self.asset?;
        let sha = asset.sha;
        let short = &sha[..24]; // generated and validated by the local build, never remotely supplied.
        Ok(format!(
            r#"{}; export PATH; exec "$HOME/.local/lib/termkite/managed/rust-v1/{sha}/termkite-daemon" {arg} --root "$HOME/.cache/termkite/managed/r1/{short}""#,
            daemon_path_prefix()
        ))
    }
    pub(crate) fn account_terminal(&self, args: &[String]) -> Result<String, String> {
        match args {
            [action] if action == "install" => {}
            [action, tool, name, label]
                if action == "login"
                    && matches!(tool.as_str(), "agy" | "claude" | "codex")
                    && name.strip_prefix("account-").is_some_and(|id| {
                        (1..=5).contains(&id.len()) && id.bytes().all(|b| b.is_ascii_digit())
                    })
                    && label.len() <= 160
                    && !label.starts_with('-')
                    && label
                        .chars()
                        .all(|c| c.is_alphanumeric() || "._+@-".contains(c)) => {}
            _ => return Err("Invalid account terminal action".into()),
        }
        let argv = args
            .iter()
            .map(|s| shell_quote(s))
            .collect::<Vec<_>>()
            .join(" ");
        let command = self.command(&format!("--aisw-terminal {argv}"))?;
        // Keep the PTY open for diagnostics. Neither PATH nor umask leaks into the login shell.
        Ok(format!(
            r#"(umask 077; {command}); exec "${{SHELL:-/bin/sh}}" -l"#
        ))
    }
    pub async fn retire_old(&self, h: &Handle<ClientHandler>) {
        if let Ok(cmd) = self.command("--retire-old") {
            let _ = exec_on_handle_status(h, &cmd, Duration::from_secs(10)).await;
        }
    }
    pub async fn verify(&self, h: &Handle<ClientHandler>, install: bool) -> Result<(), String> {
        let a = self.asset?;
        let out = exec_on_handle_status(h, &inspect_cmd("inspect", a), Duration::from_secs(10))
            .await
            .map_err(|_| "probe_failed")?;
        match out.exit_code {
            Some(0) => Ok(()),
            Some(41) if install => {
                let out = exec_on_handle_with_stdin(
                    h,
                    &inspect_cmd("install", a),
                    a.bytes,
                    Duration::from_secs(150),
                )
                .await
                .map_err(|_| "probe_failed")?;
                if out.exit_code == Some(0) {
                    self.retire_started.store(true, Ordering::Release);
                    self.retire_old(h).await;
                    Ok(())
                } else {
                    Err("untrusted_install".into())
                }
            }
            Some(41) => Err("needs_deploy".into()),
            Some(42) => Err("untrusted_install".into()),
            _ => Err("probe_failed".into()),
        }
    }
    pub async fn probe(&self, h: &Handle<ClientHandler>, install: bool) -> AiProbeResult {
        let mut result = match self.try_probe(h, install).await {
            Ok(v) => v,
            Err(e) => AiProbeResult {
                probe_error: e,
                ..Default::default()
            },
        };
        result.host_platform = self.asset.as_ref().map_or("unknown", |a| a.platform).into();
        result
    }
    async fn try_probe(
        &self,
        h: &Handle<ClientHandler>,
        install: bool,
    ) -> Result<AiProbeResult, String> {
        self.verify(h, install).await?;
        let out = exec_on_handle_status(h, &self.command("--probe")?, Duration::from_secs(10))
            .await
            .map_err(|_| "probe_failed")?;
        if out.exit_code != Some(0) {
            return Err("probe_failed".into());
        }
        parse_probe_output(&out.stdout).ok_or_else(|| "probe_failed".into())
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn strict_architecture_mapping() {
        for (s, id) in [
            ("Linux\nx86_64\n", "linux-x86_64"),
            ("Linux\naarch64", "linux-aarch64"),
        ] {
            assert_eq!(platform(s), Some(id));
        }
        for s in [
            "Linux\narmv7",
            "Linux\nx86_64\nextra",
            "Darwin\narm64",
            "Darwin\nx86_64",
            "WinNT\nx86_64",
        ] {
            assert!(platform(s).is_none())
        }
    }
    fn fixture_daemon() -> RemoteDaemon {
        static ASSET: Asset = Asset {
            platform: "linux-x86_64",
            sha: "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            bytes: b"",
        };
        RemoteDaemon {
            asset: Ok(&ASSET),
            ensured: Mutex::new(None),
            retire_started: AtomicBool::new(false),
        }
    }
    #[test]
    fn account_terminal_uses_pinned_binary_and_fixed_actions() {
        let daemon = fixture_daemon();
        let run = |args: &[&str]| {
            daemon.account_terminal(&args.iter().map(|s| s.to_string()).collect::<Vec<_>>())
        };
        let login = run(&["login", "agy", "account-1", "示例+1@example.org"]).unwrap();
        assert!(login.contains(r#"/termkite-daemon" --aisw-terminal 'login' 'agy' 'account-1' '示例+1@example.org' --root "#));
        assert!(login.contains("$HOME/.cargo/bin"));
        assert!(run(&["login", "codex", "account-2", ""])
            .unwrap()
            .contains("'account-2' '' --root"));
        assert!(run(&["install"])
            .unwrap()
            .contains("--aisw-terminal 'install' --root"));
        assert!(run(&["install", "--force"]).is_err());
        assert!(run(&["login", "sh", "account-1", ""]).is_err());
        assert!(run(&["login", "agy", "../a", ""]).is_err());
        assert!(run(&["login", "claude", "account-1", "$(id)"]).is_err());
    }
    #[test]
    fn retire_old_command_uses_pinned_binary_and_root() {
        let cmd = fixture_daemon().command("--retire-old").unwrap();
        assert!(cmd.ends_with(concat!(
            r#"exec "$HOME/.local/lib/termkite/managed/rust-v1/"#,
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            r#"/termkite-daemon" --retire-old --root "$HOME/.cache/termkite/managed/r1/0123456789abcdef01234567""#,
        )));
    }
}
