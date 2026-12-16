use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct HerdrProbeResult {
    pub installed: bool,
    /// "herdr" (herdr 0.9+ server) | "core" (hc / Herdr Core) | ""
    #[serde(default)]
    pub backend: String,
    pub binary_path: String,
    pub version: String,
    pub running: bool,
    pub sessions: Vec<String>,
    pub attach_command: String,
    #[serde(default)]
    pub socket_path: String,
}

const PROBE_MARKER: &str = "TERMKITE_HERDR_PROBE_V5";
const LEGACY_PROBE_MARKER: &str = "TERMKITE_HERDR_PROBE_V4";
pub const HERDR_INSTALL_COMMAND: &str = "curl -fsSL https://herdr.dev/install.sh | sh";

pub fn probe_script() -> &'static str {
    r#"/bin/sh -c '
PATH="$PATH:/usr/bin:/usr/local/bin:/opt/homebrew/bin:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.herdr/bin:$HOME/bin:$HOME/.nix-profile/bin:/run/current-system/sw/bin:/snap/bin"

find_bin() {
  name="$1"
  if found=$(command -v "$name" 2>/dev/null); then
    printf "%s" "$found"
    return 0
  fi
  for d in /usr/bin /usr/local/bin /opt/homebrew/bin "$HOME/.local/bin" "$HOME/.cargo/bin" "$HOME/.herdr/bin" "$HOME/bin" "$HOME/.nix-profile/bin" /run/current-system/sw/bin /snap/bin; do
    if [ -x "$d/$name" ]; then
      printf "%s" "$d/$name"
      return 0
    fi
  done
  return 1
}

# --- 0. Probe TermKite Unified Daemon prerequisites (python3 + >=1 supported AI CLI) ---
py3_bin=$(find_bin python3 || true)
cli_list=""
for cli in agy cursor-agent codex claude; do
  if find_bin "$cli" >/dev/null 2>&1; then
    cli_list="${cli_list}${cli_list:+,}${cli}"
  fi
done
daemon_sock="$HOME/.cache/termkite/daemon.sock"
daemon_running="0"
if [ -S "$daemon_sock" ]; then
  daemon_running="1"
fi

# --- 1. Probe Herdr (herdr 0.9+ server) ---
herdr_bin=$(find_bin herdr || true)
herdr_ver=""
herdr_running="0"
herdr_sock=""
herdr_sessions=""
if [ -n "$herdr_bin" ]; then
  herdr_ver=$("$herdr_bin" --version 2>/dev/null | head -n 1 || true)
  for cand in \
    "${HERDR_SOCKET_PATH:-}" \
    "${XDG_CONFIG_HOME:-$HOME/.config}/herdr/herdr.sock" \
    "$HOME/.config/herdr/herdr.sock" \
    "$HOME/Library/Application Support/herdr/herdr.sock" \
    "${XDG_RUNTIME_DIR:-/run/user/$(id -u)}/herdr/herdr.sock"
  do
    if [ -n "$cand" ] && [ -S "$cand" ]; then
      herdr_sock="$cand"
      herdr_running="1"
      break
    fi
  done
  if [ "$herdr_running" = "0" ] && pgrep -f "herdr server" >/dev/null 2>&1; then
    herdr_running="1"
  fi
  if [ -z "$herdr_sock" ]; then
    herdr_sock="${XDG_CONFIG_HOME:-$HOME/.config}/herdr/herdr.sock"
  fi
  if [ "$herdr_running" = "1" ]; then
    herdr_sessions="default"
  fi
fi

# --- 2. Probe Herdr Core (hc) ---
hc_bin=$(find_bin hc || true)
hc_ver=""
hc_running="0"
hc_sock=""
hc_sessions=""
if [ -n "$hc_bin" ]; then
  hc_ver=$("$hc_bin" --version 2>/dev/null | head -n 1 || true)
  if [ -n "${HC_SOCKET:-}" ]; then
    hc_sock="$HC_SOCKET"
    [ -S "$hc_sock" ] && hc_running="1"
  fi
  state_root="${XDG_STATE_HOME:-$HOME/.local/state}/herdr-core"
  if [ -d "$state_root" ]; then
    for d in "$state_root"/*; do
      [ -d "$d" ] || continue
      sname=$(basename "$d")
      if [ -r "$d/core.lock" ]; then
        sock=$(cat "$d/core.lock" 2>/dev/null || true)
        if [ -S "$sock" ]; then
          hc_running="1"
          [ -z "$hc_sock" ] && hc_sock="$sock"
        fi
      fi
      if [ -S "$d/$sname.sock" ]; then
        hc_running="1"
        [ -z "$hc_sock" ] && hc_sock="$d/$sname.sock"
      fi
      hc_sessions="${hc_sessions}${hc_sessions:+,}${sname}"
    done
  fi
  rt_dir="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}/herdr-core"
  if [ -d "$rt_dir" ]; then
    for s in "$rt_dir"/*.sock; do
      [ -S "$s" ] || continue
      hc_running="1"
      [ -z "$hc_sock" ] && hc_sock="$s"
      sname=$(basename "$s" .sock)
      case ",$hc_sessions," in
        *",$sname,"*) ;;
        *) hc_sessions="${hc_sessions}${hc_sessions:+,}${sname}" ;;
      esac
    done
  fi
  if [ -z "$hc_sock" ]; then
    if [ -n "${XDG_RUNTIME_DIR:-}" ]; then
      hc_sock="$XDG_RUNTIME_DIR/herdr-core/default.sock"
    elif [ -d "/run/user/$(id -u)" ]; then
      hc_sock="/run/user/$(id -u)/herdr-core/default.sock"
    else
      hc_sock="$state_root/default/default.sock"
    fi
  fi
fi

# --- 3. Pick active backend (unified ACP daemon wins when python3 + CLI exist) ---
backend=""
bin=""
ver=""
running="0"
sessions=""
socket_path=""

if [ -n "$py3_bin" ] && [ -n "$cli_list" ]; then
  backend="daemon"
  bin="$py3_bin"
  ver="daemon-1 ($cli_list)"
  running="$daemon_running"
  sessions="$cli_list"
  socket_path="$daemon_sock"
elif [ "$herdr_running" = "1" ]; then
  backend="herdr"
  bin="$herdr_bin"
  ver="$herdr_ver"
  running="1"
  sessions="$herdr_sessions"
  socket_path="$herdr_sock"
elif [ "$hc_running" = "1" ]; then
  backend="core"
  bin="$hc_bin"
  ver="$hc_ver"
  running="1"
  sessions="$hc_sessions"
  socket_path="$hc_sock"
elif [ -n "$herdr_bin" ]; then
  backend="herdr"
  bin="$herdr_bin"
  ver="$herdr_ver"
  running="0"
  sessions="$herdr_sessions"
  socket_path="$herdr_sock"
elif [ -n "$hc_bin" ]; then
  backend="core"
  bin="$hc_bin"
  ver="$hc_ver"
  running="0"
  sessions="$hc_sessions"
  socket_path="$hc_sock"
fi

printf "%s\nBACKEND=%s\nBIN=%s\nVER=%s\nRUNNING=%s\nSESSIONS=%s\nSOCKET=%s\n" "TERMKITE_HERDR_PROBE_V5" "$backend" "$bin" "$ver" "$running" "$sessions" "$socket_path"
'"#
}

pub fn parse_probe_output(stdout: &str) -> HerdrProbeResult {
    let mut in_block = false;
    let mut backend = String::new();
    let mut binary_path = String::new();
    let mut version = String::new();
    let mut running = false;
    let mut sessions = Vec::new();
    let mut socket_path = String::new();

    for line in stdout.lines() {
        let trimmed = line.trim();
        if trimmed == PROBE_MARKER || trimmed == LEGACY_PROBE_MARKER {
            in_block = true;
            continue;
        }
        if !in_block {
            continue;
        }
        if let Some(v) = trimmed.strip_prefix("BACKEND=") {
            backend = v.trim().to_owned();
        } else if let Some(v) = trimmed.strip_prefix("BIN=") {
            binary_path = v.trim().to_owned();
        } else if let Some(v) = trimmed.strip_prefix("VER=") {
            version = v.trim().to_owned();
        } else if let Some(v) = trimmed.strip_prefix("RUNNING=") {
            running = v.trim() == "1";
        } else if let Some(v) = trimmed.strip_prefix("SESSIONS=") {
            sessions = v
                .split(',')
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_owned)
                .collect();
        } else if let Some(v) = trimmed.strip_prefix("SOCKET=") {
            socket_path = v.trim().to_owned();
        }
    }

    let installed = !binary_path.is_empty();
    let attach_command = if !installed {
        HERDR_INSTALL_COMMAND.to_owned()
    } else if backend == "daemon" {
        String::new()
    } else if backend == "herdr" {
        shell_quote(&binary_path)
    } else {
        format!("{} attach", shell_quote(&binary_path))
    };

    HerdrProbeResult {
        installed,
        backend,
        binary_path,
        version,
        running,
        sessions,
        attach_command,
        socket_path,
    }
}

pub fn shell_quote(value: &str) -> String {
    format!("'{}'", value.replace('\'', "'\"'\"'"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_daemon_probe_running_and_stopped() {
        let running = "TERMKITE_HERDR_PROBE_V5\nBACKEND=daemon\nBIN=/usr/bin/python3\nVER=daemon-1 (agy,codex)\nRUNNING=1\nSESSIONS=agy,codex\nSOCKET=/home/u/.cache/termkite/daemon.sock\n";
        let r = parse_probe_output(running);
        assert!(r.installed);
        assert_eq!(r.backend, "daemon");
        assert!(r.running);
        assert_eq!(r.sessions, vec!["agy", "codex"]);
        assert_eq!(r.attach_command, "");

        let stopped = "TERMKITE_HERDR_PROBE_V5\nBACKEND=daemon\nBIN=/usr/bin/python3\nVER=daemon-1 (claude)\nRUNNING=0\nSESSIONS=claude\nSOCKET=/home/u/.cache/termkite/daemon.sock\n";
        let s = parse_probe_output(stopped);
        assert!(s.installed);
        assert_eq!(s.backend, "daemon");
        assert!(!s.running);
        assert_eq!(s.sessions, vec!["claude"]);
    }

    #[test]
    fn parses_herdr_server_probe_output() {
        let out = "banner\nTERMKITE_HERDR_PROBE_V4\nBACKEND=herdr\nBIN=/usr/bin/herdr\nVER=herdr 0.9.5\nRUNNING=1\nSESSIONS=default\nSOCKET=/home/u/.config/herdr/herdr.sock\n";
        let res = parse_probe_output(out);
        assert!(res.installed);
        assert_eq!(res.backend, "herdr");
        assert_eq!(res.binary_path, "/usr/bin/herdr");
        assert_eq!(res.version, "herdr 0.9.5");
        assert!(res.running);
        assert_eq!(res.sessions, vec!["default"]);
        assert_eq!(res.socket_path, "/home/u/.config/herdr/herdr.sock");
        assert_eq!(res.attach_command, "'/usr/bin/herdr'");
    }

    #[test]
    fn parses_herdr_core_probe_output() {
        let out = "TERMKITE_HERDR_PROBE_V4\nBACKEND=core\nBIN=/home/u/.cargo/bin/hc\nVER=hc 0.5.0\nRUNNING=1\nSESSIONS=default,work\nSOCKET=/run/user/1000/herdr-core/default.sock\n";
        let res = parse_probe_output(out);
        assert!(res.installed);
        assert_eq!(res.backend, "core");
        assert_eq!(res.binary_path, "/home/u/.cargo/bin/hc");
        assert_eq!(res.attach_command, "'/home/u/.cargo/bin/hc' attach");
    }
}
