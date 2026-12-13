use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct HerdrProbeResult {
    pub installed: bool,
    /// "core" | "legacy" | "none"
    pub backend: String,
    pub binary_path: String,
    pub version: String,
    pub running: bool,
    pub sessions: Vec<String>,
    pub attach_command: String,
    #[serde(default)]
    pub socket_path: String,
}

const PROBE_MARKER: &str = "TERMKITE_HERDR_PROBE_V2";

pub fn probe_script() -> &'static str {
    r#"/bin/sh -c '
PATH="$PATH:$HOME/.local/bin:$HOME/.cargo/bin:$HOME/.herdr/bin:$HOME/bin:/opt/homebrew/bin:/usr/local/bin:$HOME/.nix-profile/bin:/run/current-system/sw/bin:/snap/bin"
find_bin() {
  name="$1"
  if found=$(command -v "$name" 2>/dev/null); then
    printf "%s" "$found"
    return 0
  fi
  for d in "$HOME/.local/bin" "$HOME/.cargo/bin" "$HOME/.herdr/bin" "$HOME/bin" /opt/homebrew/bin /usr/local/bin "$HOME/.nix-profile/bin" /run/current-system/sw/bin; do
    if [ -x "$d/$name" ]; then
      printf "%s" "$d/$name"
      return 0
    fi
  done
  return 1
}

hc_bin=$(find_bin hc || true)
herdr_bin=$(find_bin herdr || true)

backend="none"
bin=""
ver=""
running="0"
sessions=""
socket_path=""

if [ -n "$hc_bin" ]; then
  backend="core"
  bin="$hc_bin"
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
elif [ -n "$herdr_bin" ]; then
  backend="legacy"
  bin="$herdr_bin"
  ver=$("$herdr_bin" --version 2>/dev/null | head -n 1 || true)
  if [ -S "$HOME/.config/herdr/herdr.sock" ]; then
    running="1"
    socket_path="$HOME/.config/herdr/herdr.sock"
    sessions="default"
  fi
  if [ -d "$HOME/.config/herdr/sessions" ]; then
    for d in "$HOME/.config/herdr/sessions"/*; do
      [ -d "$d" ] || continue
      sname=$(basename "$d")
      if [ -S "$d/herdr.sock" ]; then
        running="1"
        [ -z "$socket_path" ] && socket_path="$d/herdr.sock"
      fi
      sessions="${sessions}${sessions:+,}${sname}"
    done
  fi
  [ -z "$socket_path" ] && socket_path="$HOME/.config/herdr/herdr.sock"
fi

printf "%s\nBACKEND=%s\nBIN=%s\nVER=%s\nRUNNING=%s\nSESSIONS=%s\nSOCKET=%s\n" "TERMKITE_HERDR_PROBE_V2" "$backend" "$bin" "$ver" "$running" "$sessions" "$socket_path"
'"#
}

pub fn parse_probe_output(stdout: &str) -> HerdrProbeResult {
    let mut in_block = false;
    let mut backend = "none".to_owned();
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

    let installed = backend != "none" && !binary_path.is_empty();
    let attach_command = match backend.as_str() {
        "core" => {
            let quoted = shell_quote(&binary_path);
            if let Some(first) = sessions.first() {
                format!("{quoted} attach --session {}", shell_quote(first))
            } else {
                format!("{quoted} attach")
            }
        }
        "legacy" => shell_quote(&binary_path),
        _ => "curl -fsSL https://releases.herdr.dev/core/install.sh | sh".to_owned(),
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
    fn parses_core_and_legacy_probe_outputs() {
        let out = "motd noise\nTERMKITE_HERDR_PROBE_V2\nBACKEND=core\nBIN=/home/u/.cargo/bin/hc\nVER=hc 0.4.2\nRUNNING=1\nSESSIONS=default,work\nSOCKET=/run/user/1000/herdr-core/default.sock\n";
        let res = parse_probe_output(out);
        assert!(res.installed);
        assert_eq!(res.backend, "core");
        assert_eq!(res.binary_path, "/home/u/.cargo/bin/hc");
        assert_eq!(res.version, "hc 0.4.2");
        assert!(res.running);
        assert_eq!(res.sessions, vec!["default", "work"]);
        assert_eq!(res.socket_path, "/run/user/1000/herdr-core/default.sock");
    }
}
