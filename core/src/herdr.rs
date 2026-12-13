use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct HerdrProbeResult {
    pub installed: bool,
    pub binary_path: String,
    pub version: String,
    pub running: bool,
    pub sessions: Vec<String>,
    pub attach_command: String,
    #[serde(default)]
    pub socket_path: String,
}

const PROBE_MARKER: &str = "TERMKITE_HC_PROBE_V3";
pub const HC_INSTALL_COMMAND: &str = "curl -fsSL https://releases.herdr.dev/core/install.sh | sh";

pub fn probe_script() -> &'static str {
    r#"/bin/sh -c '
PATH="$PATH:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.herdr/bin:$HOME/bin:/opt/homebrew/bin:/usr/local/bin:$HOME/.nix-profile/bin:/run/current-system/sw/bin:/snap/bin"
find_hc() {
  if found=$(command -v hc 2>/dev/null); then
    printf "%s" "$found"
    return 0
  fi
  for d in "$HOME/.local/bin" "$HOME/.cargo/bin" "$HOME/.herdr/bin" "$HOME/bin" /opt/homebrew/bin /usr/local/bin "$HOME/.nix-profile/bin" /run/current-system/sw/bin /snap/bin; do
    if [ -x "$d/hc" ]; then
      printf "%s" "$d/hc"
      return 0
    fi
  done
  return 1
}

hc_bin=$(find_hc || true)
ver=""
running="0"
sessions=""
socket_path=""

if [ -n "$hc_bin" ]; then
  ver=$("$hc_bin" --version 2>/dev/null | head -n 1 || true)
  if [ -n "${HC_SOCKET:-}" ]; then
    socket_path="$HC_SOCKET"
    [ -S "$socket_path" ] && running="1"
  fi
  state_root="${XDG_STATE_HOME:-$HOME/.local/state}/herdr-core"
  if [ -d "$state_root" ]; then
    for d in "$state_root"/*; do
      [ -d "$d" ] || continue
      sname=$(basename "$d")
      if [ -r "$d/core.lock" ]; then
        sock=$(cat "$d/core.lock" 2>/dev/null || true)
        if [ -S "$sock" ]; then
          running="1"
          [ -z "$socket_path" ] && socket_path="$sock"
        fi
      fi
      if [ -S "$d/$sname.sock" ]; then
        running="1"
        [ -z "$socket_path" ] && socket_path="$d/$sname.sock"
      fi
      sessions="${sessions}${sessions:+,}${sname}"
    done
  fi
  rt_dir="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}/herdr-core"
  if [ -d "$rt_dir" ]; then
    for s in "$rt_dir"/*.sock; do
      [ -S "$s" ] || continue
      running="1"
      [ -z "$socket_path" ] && socket_path="$s"
      sname=$(basename "$s" .sock)
      case ",$sessions," in
        *",$sname,"*) ;;
        *) sessions="${sessions}${sessions:+,}${sname}" ;;
      esac
    done
  fi
  if [ -z "$socket_path" ]; then
    if [ -n "${XDG_RUNTIME_DIR:-}" ]; then
      socket_path="$XDG_RUNTIME_DIR/herdr-core/default.sock"
    elif [ -d "/run/user/$(id -u)" ]; then
      socket_path="/run/user/$(id -u)/herdr-core/default.sock"
    else
      socket_path="$state_root/default/default.sock"
    fi
  fi
fi

printf "%s\nBIN=%s\nVER=%s\nRUNNING=%s\nSESSIONS=%s\nSOCKET=%s\n" "TERMKITE_HC_PROBE_V3" "$hc_bin" "$ver" "$running" "$sessions" "$socket_path"
'"#
}

pub fn parse_probe_output(stdout: &str) -> HerdrProbeResult {
    let mut in_block = false;
    let mut binary_path = String::new();
    let mut version = String::new();
    let mut running = false;
    let mut sessions = Vec::new();
    let mut socket_path = String::new();

    for line in stdout.lines() {
        let trimmed = line.trim();
        if trimmed == PROBE_MARKER {
            in_block = true;
            continue;
        }
        if !in_block {
            continue;
        }
        if let Some(v) = trimmed.strip_prefix("BIN=") {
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
    let attach_command = if installed {
        format!("{} attach", shell_quote(&binary_path))
    } else {
        HC_INSTALL_COMMAND.to_owned()
    };

    HerdrProbeResult {
        installed,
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
    fn parses_herdr_core_probe_output() {
        let out = "banner\nTERMKITE_HC_PROBE_V3\nBIN=/home/u/.cargo/bin/hc\nVER=hc 0.5.0\nRUNNING=1\nSESSIONS=default,work\nSOCKET=/run/user/1000/herdr-core/default.sock\n";
        let res = parse_probe_output(out);
        assert!(res.installed);
        assert_eq!(res.binary_path, "/home/u/.cargo/bin/hc");
        assert_eq!(res.version, "hc 0.5.0");
        assert!(res.running);
        assert_eq!(res.sessions, vec!["default", "work"]);
        assert_eq!(res.socket_path, "/run/user/1000/herdr-core/default.sock");
    }
}
