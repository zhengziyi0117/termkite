use serde::Serialize;

#[derive(Debug, Clone, Serialize, Default)]
pub struct AiProbeResult {
    pub installed: bool,
}

pub fn probe_script() -> String {
    format!(
        r#"/bin/sh -c '
{}
python3 -c "import sys, zipfile; sys.exit(sys.version_info < (3, 8))" 2>/dev/null || exit 1
for cli in agy cursor-agent claude codex; do
  if command -v "$cli" >/dev/null 2>&1; then
    echo TERMKITE_AI_READY
    exit 0
  fi
done'"#,
        super::daemon_path_prefix()
    )
}

pub fn parse_probe_output(raw: &str) -> AiProbeResult {
    AiProbeResult {
        installed: raw.lines().any(|line| line.trim() == "TERMKITE_AI_READY"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn requires_explicit_readiness() {
        assert!(!parse_probe_output("welcome\nrunning=1").installed);
        assert!(parse_probe_output("welcome\nTERMKITE_AI_READY\r\n").installed);
    }
}
