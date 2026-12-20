use std::time::Duration;

use russh::client::Handle;
use serde::Serialize;
use serde_json::Value;

use crate::ssh::{exec_on_handle, shell_quote, ClientHandler};

#[derive(Debug, Clone, Serialize, Default)]
pub struct DiscoveredModel {
    pub id: String,
    pub label: String,
    /// "agy_cli" | "codex_catalog" | "claude_settings" | "proxy_api"
    pub source: String,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct DiscoveredCommand {
    pub command: String,
    pub title: String,
    pub description: String,
    /// "project_command" | "user_command" | "project_skill" | "user_skill" | "builtin_skill"
    pub source: String,
    pub immediate: bool,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct QuotaBucket {
    /// Model family / pool name, e.g. "Gemini", "Claude & GPT"
    pub group: String,
    /// Window label, e.g. "5h" | "weekly"
    pub window: String,
    /// Remaining percentage 0..=100 (-1 if unknown)
    pub remaining_percent: i32,
    /// Human-readable reset timestamp (empty if full / 1970 epoch)
    pub reset_at: String,
}

#[derive(Debug, Clone, Serialize, Default, PartialEq, Eq)]
pub struct OrchestratorConfig {
    #[serde(default)]
    pub planner: String,
    #[serde(default)]
    pub executor: String,
    #[serde(default)]
    pub supports_role_config: bool,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct AgentCapabilities {
    pub agent_kind: String,
    pub default_model: String,
    pub default_permission_mode: String,
    #[serde(default)]
    pub default_effort: String,
    #[serde(default)]
    pub fast_mode: bool,
    #[serde(default)]
    pub cli_version: String,
    #[serde(default)]
    pub orchestrator: OrchestratorConfig,
    pub models: Vec<DiscoveredModel>,
    pub commands: Vec<DiscoveredCommand>,
    pub quotas: Vec<QuotaBucket>,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct GitDiffFile {
    pub path: String,
    /// "M" | "A" | "D" | "R" | "??"
    pub status: String,
    pub additions: u32,
    pub deletions: u32,
    pub diff: String,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct GitDiffSnapshot {
    pub branch: String,
    pub is_repo: bool,
    pub clean: bool,
    pub summary: String,
    pub files: Vec<GitDiffFile>,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct HistorySessionItem {
    pub id: String,
    pub title: String,
    pub cwd: String,
    pub updated_at: String,
    pub step_count: u32,
    pub status: String,
}

#[derive(Debug, Clone, Serialize, Default)]
pub struct HarnessQueryResult {
    pub kind: String,
    pub title: String,
    pub subtitle: String,
    pub content: String,
    pub is_code: bool,
    pub language: String,
}

// Session models, permissions and options come from the daemon's negotiated snapshot.
// By-harness structured CLI endpoints (such as `agy usage --json`) supplement account
// quota and version metadata without scraping terminal output or account config files.
pub async fn discover_agent_capabilities(
    handle: &Handle<ClientHandler>,
    agent_kind: &str,
    cwd: &str,
) -> Result<AgentCapabilities, String> {
    let agent = crate::agents::Agent::identify(agent_kind).ok_or("Unknown provider")?;
    let mut caps = AgentCapabilities {
        agent_kind: agent_kind.into(),
        default_permission_mode: "default".into(),
        ..Default::default()
    };
    if matches!(agent, crate::agents::Agent::Agy)
        || agent_kind
            .trim()
            .eq_ignore_ascii_case("acp:antigravity-acp")
    {
        let mut agy_quotas = Vec::new();
        let mut agy_version = String::new();
        let mut agy_orchestrator = OrchestratorConfig::default();
        tokio::join!(
            discover_remote_commands_and_skills(handle, agent_kind, cwd, &mut caps),
            discover_agy_metadata(
                handle,
                &mut agy_quotas,
                &mut agy_version,
                &mut agy_orchestrator
            ),
        );
        caps.quotas = agy_quotas;
        caps.cli_version = agy_version;
        caps.orchestrator = agy_orchestrator;
    } else {
        discover_remote_commands_and_skills(handle, agent_kind, cwd, &mut caps).await;
    }
    Ok(caps)
}

async fn discover_agy_metadata(
    handle: &Handle<ClientHandler>,
    quotas: &mut Vec<QuotaBucket>,
    cli_version: &mut String,
    orchestrator: &mut OrchestratorConfig,
) {
    let prefix = crate::daemon::daemon_path_prefix();
    let usage_cmd = format!(
        "/bin/sh -c {}",
        shell_quote(&format!("{prefix}; agy usage --json 2>/dev/null"))
    );
    let version_cmd = format!(
        "/bin/sh -c {}",
        shell_quote(&format!("{prefix}; agy --version 2>/dev/null"))
    );
    let settings_cmd =
        r#"/bin/sh -c 'cat "$HOME/.gemini/antigravity-cli/settings.json" 2>/dev/null'"#;
    let (usage_res, version_res, settings_res) = tokio::join!(
        exec_on_handle(handle, &usage_cmd, Duration::from_secs(12)),
        exec_on_handle(handle, &version_cmd, Duration::from_secs(4)),
        exec_on_handle(handle, settings_cmd, Duration::from_secs(3)),
    );
    if let Ok(raw) = usage_res {
        *quotas = parse_agy_usage_json(&raw);
    }
    if let Ok(raw) = version_res {
        *cli_version = parse_agy_version_output(&raw);
    }
    if let Ok(raw) = settings_res {
        parse_agy_orchestrator_settings_json(&raw, orchestrator);
    }
    orchestrator.supports_role_config = agy_version_supports_orchestrator_roles(cli_version)
        || !orchestrator.planner.is_empty()
        || !orchestrator.executor.is_empty();
}

pub fn parse_agy_version_output(raw: &str) -> String {
    for token in raw.split_whitespace() {
        let trimmed =
            token.trim_matches(|c: char| !c.is_ascii_alphanumeric() && c != '.' && c != '-');
        let cand = trimmed
            .strip_prefix('v')
            .or_else(|| trimmed.strip_prefix('V'))
            .unwrap_or(trimmed);
        if parse_semver_triplet(cand).is_some() {
            return cand.to_owned();
        }
    }
    String::new()
}

fn parse_semver_triplet(raw: &str) -> Option<(u32, u32, u32)> {
    let core = raw.split('-').next()?.trim();
    let mut parts = core.split('.');
    let major = parts.next()?.parse::<u32>().ok()?;
    let minor = parts.next()?.parse::<u32>().ok()?;
    let patch = parts.next().unwrap_or("0").parse::<u32>().ok()?;
    Some((major, minor, patch))
}

pub fn parse_agy_usage_json(raw: &str) -> Vec<QuotaBucket> {
    let Ok(data) = serde_json::from_str::<Value>(raw.trim()) else {
        return vec![];
    };
    let Some(groups) = data
        .pointer("/command/data/groups")
        .and_then(Value::as_array)
    else {
        return vec![];
    };
    let mut quotas = Vec::new();
    for group in groups {
        let Some(name) = group["name"].as_str() else {
            continue;
        };
        let Some(buckets) = group["buckets"].as_array() else {
            continue;
        };
        for bucket in buckets {
            let Some(fraction) = bucket["remaining_fraction"].as_f64() else {
                continue;
            };
            if !(0.0..=1.0).contains(&fraction) {
                continue;
            }
            quotas.push(QuotaBucket {
                group: name.to_owned(),
                window: bucket["window"].as_str().unwrap_or_default().to_owned(),
                remaining_percent: (fraction * 100.0).round() as i32,
                reset_at: format_usage_reset_time(
                    bucket["reset_time"].as_str().unwrap_or_default(),
                ),
            });
        }
    }
    quotas
}

fn format_usage_reset_time(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.starts_with("1970-01-01") {
        return String::new();
    }
    if let Some((date_part, time_part)) = trimmed.split_once('T') {
        if date_part.len() == 10
            && date_part.as_bytes().get(4) == Some(&b'-')
            && date_part.as_bytes().get(7) == Some(&b'-')
            && time_part.len() >= 5
            && time_part.as_bytes().get(2) == Some(&b':')
        {
            let md = date_part
                .strip_prefix("20")
                .and_then(|s| s.get(3..))
                .unwrap_or(date_part);
            let Some(hm) = time_part.get(..5) else {
                return String::new();
            };
            let suffix = if trimmed.ends_with('Z') { " UTC" } else { "" };
            return format!("{md} {hm}{suffix}");
        }
    }
    let compact = trimmed
        .strip_prefix("20")
        .and_then(|s| s.get(3..))
        .unwrap_or(trimmed);
    compact
        .split_whitespace()
        .take(2)
        .collect::<Vec<_>>()
        .join(" ")
}
pub fn agy_version_supports_orchestrator_roles(version: &str) -> bool {
    parse_semver_triplet(version).is_some_and(|triplet| triplet >= (1, 5, 14))
}

fn normalize_effort_token(raw: &str) -> String {
    match raw.trim().to_ascii_lowercase().as_str() {
        "none" => "none".to_owned(),
        "low" | "minimal" => "low".to_owned(),
        "medium" | "med" => "medium".to_owned(),
        "high" => "high".to_owned(),
        "xhigh" | "extra" | "extra high" | "extra_high" | "extra-high" => "xhigh".to_owned(),
        "max" => "max".to_owned(),
        _ => String::new(),
    }
}

fn extract_orchestrator_role_value(val: &Value) -> String {
    if let Some(s) = val.as_str() {
        return s.trim().to_owned();
    }
    if let Some(obj) = val.as_object() {
        let model = obj
            .get("model")
            .and_then(Value::as_str)
            .map(str::trim)
            .unwrap_or_default();
        if model.is_empty() {
            return String::new();
        }
        let effort = obj
            .get("effort")
            .and_then(Value::as_str)
            .map(normalize_effort_token)
            .unwrap_or_default();
        if effort.is_empty()
            || model.to_ascii_lowercase().ends_with(&format!("-{effort}"))
            || model.to_ascii_lowercase().ends_with(&format!("({effort})"))
        {
            return model.to_owned();
        }
        return format!("{model}-{effort}");
    }
    String::new()
}

pub fn parse_agy_orchestrator_settings_json(raw: &str, orchestrator: &mut OrchestratorConfig) {
    let Ok(val) = serde_json::from_str::<Value>(raw.trim()) else {
        return;
    };
    if let Some(orch) = val.get("orchestrator").and_then(Value::as_object) {
        if let Some(p) = orch.get("planner") {
            orchestrator.planner = extract_orchestrator_role_value(p);
        }
        if let Some(e) = orch.get("executor") {
            orchestrator.executor = extract_orchestrator_role_value(e);
        }
    }
}

fn sanitize_orchestrator_model_arg(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err("Model identifier cannot be empty".to_owned());
    }
    if trimmed.len() > 160 {
        return Err("Model identifier is too long".to_owned());
    }
    if trimmed.chars().any(|c| c.is_control()) {
        return Err("Model identifier contains control characters".to_owned());
    }
    Ok(trimmed.to_owned())
}

pub fn build_update_agy_orchestrator_script(
    planner: &str,
    executor: &str,
) -> Result<String, String> {
    let p = sanitize_orchestrator_model_arg(planner)?;
    let e = sanitize_orchestrator_model_arg(executor)?;
    let q_planner = shell_quote(&p);
    let q_executor = shell_quote(&e);
    let sh_script = r#"python3 - "$1" "$2" <<'PY'
import json, os, stat, sys

planner = sys.argv[1].strip()
executor = sys.argv[2].strip()
cfg_dir = os.path.expanduser("~/.gemini/antigravity-cli")
cfg_path = os.path.join(cfg_dir, "settings.json")
os.makedirs(cfg_dir, exist_ok=True)

data = {}
mode = 0o600
if os.path.exists(cfg_path):
    try:
        mode = stat.S_IMODE(os.stat(cfg_path).st_mode)
    except OSError:
        pass
    with open(cfg_path, "r", encoding="utf-8") as f:
        raw = f.read().strip()
    if raw:
        parsed = json.loads(raw)
        if not isinstance(parsed, dict):
            sys.stderr.write("settings.json root is not a JSON object\n")
            sys.exit(2)
        data = parsed

orch = data.get("orchestrator")
if not isinstance(orch, dict):
    orch = {}
orch["planner"] = planner
orch["executor"] = executor
data["orchestrator"] = orch

tmp_path = f"{cfg_path}.termkite.{os.getpid()}.tmp"
fd = os.open(tmp_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, mode)
try:
    with os.fdopen(fd, "w", encoding="utf-8") as out:
        json.dump(data, out, indent=2, ensure_ascii=False)
        out.write("\n")
        out.flush()
        os.fsync(out.fileno())
    try:
        os.chmod(tmp_path, mode)
    except OSError:
        pass
    os.replace(tmp_path, cfg_path)
except Exception:
    try:
        os.unlink(tmp_path)
    except OSError:
        pass
    raise

print(f"TK_OK\t{planner}\t{executor}")
PY"#;
    Ok(format!(
        "/bin/sh -c {} termkite {q_planner} {q_executor}",
        shell_quote(sh_script)
    ))
}

pub fn parse_update_agy_orchestrator_output(raw: &str) -> Result<OrchestratorConfig, String> {
    for line in raw.lines().rev() {
        let trimmed = line.trim();
        if let Some(rest) = trimmed.strip_prefix("TK_OK\t") {
            let mut parts = rest.splitn(2, '\t');
            let planner = parts.next().unwrap_or_default().trim().to_owned();
            let executor = parts.next().unwrap_or_default().trim().to_owned();
            return Ok(OrchestratorConfig {
                planner,
                executor,
                supports_role_config: true,
            });
        }
    }
    let detail = raw.trim();
    if detail.is_empty() {
        Err("Failed to update ~/.gemini/antigravity-cli/settings.json".to_owned())
    } else {
        Err(format!(
            "Failed to update Agy orchestrator settings: {detail}"
        ))
    }
}

pub async fn update_agy_orchestrator_config(
    handle: &Handle<ClientHandler>,
    planner: &str,
    executor: &str,
) -> Result<OrchestratorConfig, String> {
    let script = build_update_agy_orchestrator_script(planner, executor)?;
    let out = exec_on_handle(handle, &script, Duration::from_secs(8)).await?;
    parse_update_agy_orchestrator_output(&out)
}

async fn discover_remote_commands_and_skills(
    handle: &Handle<ClientHandler>,
    lower_agent: &str,
    cwd: &str,
    caps: &mut AgentCapabilities,
) {
    let script = format!(
        r#"CWD="$1"
scan_md_dir() {{
  dir="$1"
  src="$2"
  [ -d "$dir" ] || return 0
  for f in "$dir"/*.md; do
    [ -r "$f" ] || continue
    base=$(basename "$f" .md)
    desc=$(awk "
      NR==1 && /^---$/ {{ fm=1; next }}
      fm && /^---$/ {{ fm=0; next }}
      fm && /^description:/ {{ sub(/^description:[[:space:]]*/, \"\"); gsub(/^[\"\x27]|[\"\x27]$/, \"\"); print; exit }}
      !fm && /^# / {{ sub(/^# +/, \"\"); print; exit }}
    " "$f" 2>/dev/null | head -n 1)
    printf "CMD\t%s\t/%s\t%s\n" "$src" "$base" "$desc"
  done
}}
scan_skill_dir() {{
  dir="$1"
  src="$2"
  [ -d "$dir" ] || return 0
  for f in "$dir"/*/SKILL.md; do
    [ -r "$f" ] || continue
    folder=$(basename "$(dirname "$f")")
    name=$(awk "
      NR==1 && /^---$/ {{ fm=1; next }}
      fm && /^---$/ {{ exit }}
      fm && /^name:/ {{ sub(/^name:[[:space:]]*/, \"\"); gsub(/^[\"\x27]|[\"\x27]$/, \"\"); print; exit }}
    " "$f" 2>/dev/null | head -n 1)
    [ -z "$name" ] && name="$folder"
    desc=$(awk "
      NR==1 && /^---$/ {{ fm=1; next }}
      fm && /^---$/ {{ exit }}
      fm && /^description:/ {{ sub(/^description:[[:space:]]*/, \"\"); gsub(/^[\"\x27]|[\"\x27]$/, \"\"); print; exit }}
    " "$f" 2>/dev/null | head -n 1)
    printf "CMD\t%s\t/%s\t%s\n" "$src" "$name" "$desc"
  done
}}

if [ -n "$CWD" ] && [ -d "$CWD" ]; then
  scan_md_dir "$CWD/.claude/commands" "project_command"
  scan_md_dir "$CWD/.codex/prompts" "project_command"
  scan_md_dir "$CWD/.cursor/commands" "project_command"
  scan_skill_dir "$CWD/.claude/skills" "project_skill"
  scan_skill_dir "$CWD/.cursor/skills" "project_skill"
  scan_skill_dir "$CWD/.agents/skills" "project_skill"
  scan_skill_dir "$CWD/.gemini/skills" "project_skill"
fi

scan_md_dir "$HOME/.claude/commands" "user_command"
scan_md_dir "$HOME/.codex/prompts" "user_command"
scan_md_dir "$HOME/.cursor/commands" "user_command"
scan_skill_dir "$HOME/.claude/skills" "user_skill"
scan_skill_dir "$HOME/.codex/skills" "user_skill"
scan_skill_dir "$HOME/.cursor/skills" "user_skill"
scan_skill_dir "$HOME/.gemini/antigravity-cli/skills" "user_skill"
scan_skill_dir "$HOME/.gemini/antigravity-cli/builtin/skills" "builtin_skill"
"#
    );

    let cmd = format!(
        "/bin/sh -c {} termkite {}",
        shell_quote(&script),
        shell_quote(cwd)
    );
    if let Ok(raw) = exec_on_handle(handle, &cmd, Duration::from_secs(4)).await {
        caps.commands = parse_discovered_commands(&raw, lower_agent);
    }
}

pub fn parse_discovered_commands(raw: &str, lower_agent: &str) -> Vec<DiscoveredCommand> {
    let mut out = Vec::new();
    for line in raw.lines() {
        let Some(rest) = line.strip_prefix("CMD\t") else {
            continue;
        };
        let mut cols = rest.splitn(3, '\t');
        let source = cols.next().unwrap_or_default().trim();
        let cmd = cols.next().unwrap_or_default().trim();
        let desc = cols.next().unwrap_or_default().trim();
        if cmd.is_empty() || !cmd.starts_with('/') {
            continue;
        }
        // Only show agy builtin skills for Agy sessions to avoid cluttering Claude/Codex lists.
        if source == "builtin_skill" && lower_agent != "agy" {
            continue;
        }
        if out.iter().any(|c: &DiscoveredCommand| c.command == cmd) {
            continue;
        }
        let title = cmd.trim_start_matches('/').to_owned();
        let description = if desc.is_empty() {
            match source {
                "project_command" => "项目自定义斜杠命令".to_owned(),
                "project_skill" => "项目自定义 Skill".to_owned(),
                "user_command" => "用户自定义命令".to_owned(),
                "user_skill" => "用户自定义 Skill".to_owned(),
                _ => "内置 Skill".to_owned(),
            }
        } else {
            truncate_chars(desc, 72)
        };
        out.push(DiscoveredCommand {
            command: cmd.to_owned(),
            title,
            description,
            source: source.to_owned(),
            immediate: false,
        });
    }
    out
}

/// Native `/diff` query: inspects Git status & unified diff in `cwd` directly over SSH,
/// without touching or scraping the interactive AI terminal.
pub async fn fetch_git_diff(
    handle: &Handle<ClientHandler>,
    cwd: &str,
) -> Result<GitDiffSnapshot, String> {
    let dir = cwd.trim();
    let dir_q = if dir.is_empty() {
        "\"$HOME\"".to_owned()
    } else if dir == "~" {
        "\"$HOME\"".to_owned()
    } else if let Some(rest) = dir.strip_prefix("~/") {
        format!("\"$HOME\"/{}", shell_quote(rest))
    } else {
        shell_quote(dir)
    };

    let script = format!(
        r#"cd "$1" 2>/dev/null || {{ printf "TK_NOT_REPO\n"; exit 0; }}
if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  printf "TK_NOT_REPO\n"; exit 0
fi
branch=$(git branch --show-current 2>/dev/null || git rev-parse --short HEAD 2>/dev/null || printf "HEAD")
printf "TK_BRANCH:%s\n" "$branch"
printf "TK_STATUS_START\n"
git status --porcelain=v1 2>/dev/null
printf "TK_DIFF_START\n"
if git rev-parse --verify HEAD >/dev/null 2>&1; then
  git diff --no-color -U3 HEAD 2>/dev/null | head -c 180000
else
  git diff --no-color -U3 --cached 2>/dev/null | head -c 90000
  git diff --no-color -U3 2>/dev/null | head -c 90000
fi
"#
    );
    let cmd = format!("/bin/sh -c {} termkite {}", shell_quote(&script), dir_q);
    let out = exec_on_handle(handle, &cmd, Duration::from_secs(8)).await?;
    Ok(parse_git_diff_output(&out))
}

pub fn parse_git_diff_output(raw: &str) -> GitDiffSnapshot {
    if raw.trim_start().starts_with("TK_NOT_REPO") {
        return GitDiffSnapshot {
            is_repo: false,
            clean: true,
            summary: "当前目录不是 Git 仓库".to_owned(),
            ..Default::default()
        };
    }

    let mut branch = String::new();
    let mut status_lines = Vec::new();
    let mut diff_section = String::new();
    let mut section = 0u8; // 0=header, 1=status, 2=diff

    for line in raw.lines() {
        if let Some(b) = line.strip_prefix("TK_BRANCH:") {
            branch = b.trim().to_owned();
            continue;
        }
        if line == "TK_STATUS_START" {
            section = 1;
            continue;
        }
        if line == "TK_DIFF_START" {
            section = 2;
            continue;
        }
        match section {
            1 => {
                if !line.trim().is_empty() {
                    status_lines.push(line);
                }
            }
            2 => {
                diff_section.push_str(line);
                diff_section.push('\n');
            }
            _ => {}
        }
    }

    // Parse status entries first so untracked/new files are always listed even if not in `git diff HEAD`.
    let mut files: Vec<GitDiffFile> = Vec::new();
    for sl in status_lines {
        if sl.len() < 4 {
            continue;
        }
        let code = sl[..2].trim();
        let path_part = sl[3..].trim();
        let path = path_part
            .rsplit(" -> ")
            .next()
            .unwrap_or(path_part)
            .trim_matches('"')
            .to_owned();
        if path.is_empty() {
            continue;
        }
        let norm_status = if code == "??" {
            "??"
        } else if code.contains('A') {
            "A"
        } else if code.contains('D') {
            "D"
        } else if code.contains('R') {
            "R"
        } else {
            "M"
        };
        if !files.iter().any(|f| f.path == path) {
            files.push(GitDiffFile {
                path,
                status: norm_status.to_owned(),
                additions: 0,
                deletions: 0,
                diff: String::new(),
            });
        }
    }

    // Split unified diff into per-file chunks on `diff --git a/... b/...`.
    let mut current_path: Option<String> = None;
    let mut current_buf = String::new();
    let flush_chunk =
        |path_opt: &mut Option<String>, buf: &mut String, list: &mut Vec<GitDiffFile>| {
            if let Some(p) = path_opt.take() {
                let chunk = std::mem::take(buf);
                let mut adds = 0u32;
                let mut dels = 0u32;
                for l in chunk.lines() {
                    if l.starts_with('+') && !l.starts_with("+++") {
                        adds += 1;
                    } else if l.starts_with('-') && !l.starts_with("---") {
                        dels += 1;
                    }
                }
                let bounded = truncate_bytes_utf8(&chunk, 24_000);
                if let Some(existing) = list.iter_mut().find(|f| f.path == p) {
                    existing.additions = adds;
                    existing.deletions = dels;
                    existing.diff = bounded;
                } else {
                    list.push(GitDiffFile {
                        path: p,
                        status: "M".to_owned(),
                        additions: adds,
                        deletions: dels,
                        diff: bounded,
                    });
                }
            } else {
                buf.clear();
            }
        };

    for line in diff_section.lines() {
        if let Some(rest) = line.strip_prefix("diff --git ") {
            flush_chunk(&mut current_path, &mut current_buf, &mut files);
            // Parse `a/foo b/foo`
            let path = rest
                .split(" b/")
                .nth(1)
                .map(|s| s.trim().trim_matches('"').to_owned())
                .unwrap_or_default();
            current_path = if path.is_empty() { None } else { Some(path) };
            current_buf.push_str(line);
            current_buf.push('\n');
        } else if current_path.is_some() {
            current_buf.push_str(line);
            current_buf.push('\n');
        }
    }
    flush_chunk(&mut current_path, &mut current_buf, &mut files);

    let total_adds: u32 = files.iter().map(|f| f.additions).sum();
    let total_dels: u32 = files.iter().map(|f| f.deletions).sum();
    let clean = files.is_empty();
    let summary = if clean {
        "工作区干净，无未提交改动".to_owned()
    } else {
        format!(
            "{} 个文件变动 · +{} / -{}",
            files.len(),
            total_adds,
            total_dels
        )
    };

    GitDiffSnapshot {
        branch,
        is_repo: true,
        clean,
        summary,
        files,
    }
}

/// Native harness-specific query panels (currently specialized for Agy CLI:
/// `agents`, `mcp`, `plugins`, `config`, `changelog`).
pub async fn run_harness_query(
    handle: &Handle<ClientHandler>,
    agent_kind: &str,
    query_kind: &str,
    _cwd: &str,
) -> Result<HarnessQueryResult, String> {
    let lower_agent = crate::agents::Agent::identify(agent_kind)
        .map(|a| a.id())
        .unwrap_or_default();
    let lower_query = query_kind.trim().to_ascii_lowercase();
    let is_agy = lower_agent == "agy";

    let (title, subtitle, cmd, is_code, language) = match (is_agy, lower_query.as_str()) {
        (true, "mcp") => (
            "MCP 服务器",
            "agy mcp list",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; agy mcp list 2>&1'"#,
            false,
            "",
        ),
        (true, "plugins") => (
            "已安装插件",
            "agy plugins list",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; agy plugins list 2>&1'"#,
            false,
            "",
        ),
        (true, "agents") => (
            "自定义 Agents",
            "agy agents",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; agy agents 2>&1'"#,
            false,
            "",
        ),
        (true, "changelog") => (
            "Agy 更新日志",
            "agy changelog",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; agy changelog 2>&1 | head -n 120'"#,
            false,
            "",
        ),
        (false, "mcp") if lower_agent == "cursor" => (
            "MCP 服务器",
            "cursor-agent mcp list",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.local/bin:/usr/local/bin"; if command -v cursor-agent >/dev/null 2>&1; then cursor-agent mcp list 2>&1; else agent mcp list 2>&1; fi'"#,
            false,
            "",
        ),
        (false, "plugins") | (false, "plugin") if lower_agent == "cursor" => (
            "已安装插件",
            "cursor-agent plugin list",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.local/bin:/usr/local/bin"; if command -v cursor-agent >/dev/null 2>&1; then cursor-agent plugin list 2>&1; else agent plugin list 2>&1; fi'"#,
            false,
            "",
        ),
        _ => {
            return Ok(HarnessQueryResult {
                kind: lower_query,
                title: "暂不支持".to_owned(),
                subtitle: agent_kind.to_owned(),
                content: "当前 Agent 暂未适配该查询命令。".to_owned(),
                is_code: false,
                language: String::new(),
            });
        }
    };

    let raw = exec_on_handle(
        handle,
        &format!("NO_COLOR=1 {cmd}"),
        Duration::from_secs(10),
    )
    .await?;
    let cleaned = raw.trim();
    Ok(HarnessQueryResult {
        kind: lower_query,
        title: title.to_owned(),
        subtitle: subtitle.to_owned(),
        content: if cleaned.is_empty() {
            "（无输出）".to_owned()
        } else {
            truncate_bytes_utf8(cleaned, 24_000)
        },
        is_code,
        language: language.to_owned(),
    })
}

fn truncate_bytes_utf8(s: &str, max_bytes: usize) -> String {
    if s.len() <= max_bytes {
        return s.to_owned();
    }
    let mut end = max_bytes;
    while end > 0 && !s.is_char_boundary(end) {
        end -= 1;
    }
    format!("{}\n…（内容过长已截断）", &s[..end])
}

fn truncate_chars(s: &str, max_chars: usize) -> String {
    let mut out = String::new();
    for (idx, ch) in s.chars().enumerate() {
        if idx >= max_chars {
            out.push('…');
            break;
        }
        out.push(if ch == '\n' { ' ' } else { ch });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_discovered_commands_and_filters_builtin_skills() {
        let raw = "CMD\tproject_command\t/deploy\tDeploy to staging\nCMD\tbuiltin_skill\t/run-workflow\tRun workflow\n";
        let for_claude = parse_discovered_commands(raw, "claude");
        assert_eq!(for_claude.len(), 1);
        assert_eq!(for_claude[0].command, "/deploy");

        let for_agy = parse_discovered_commands(raw, "agy");
        assert_eq!(for_agy.len(), 2);
        assert_eq!(for_agy[1].command, "/run-workflow");
    }

    #[test]
    fn agy_usage_requires_structured_quota_data() {
        let raw = r#"{"command":{"data":{"groups":[{"name":"Gemini","buckets":[
            {"window":"5h","remaining_fraction":0.425,"reset_time":"2026-12-20T05:14:19Z"},
            {"remaining_fraction":2}, {"name":"absent"}
        ]}]}}}"#;
        let quotas = parse_agy_usage_json(raw);
        assert_eq!(quotas.len(), 1);
        assert_eq!(quotas[0].group, "Gemini");
        assert_eq!(quotas[0].window, "5h");
        assert_eq!(quotas[0].remaining_percent, 43);
        assert_eq!(quotas[0].reset_at, "12-20 05:14 UTC");
        assert!(parse_agy_usage_json("Gemini 5h 99%").is_empty());
        assert_eq!(parse_agy_version_output("agy v1.5.30\n"), "1.5.30");
        assert_eq!(parse_agy_version_output("1.6.0\n"), "1.6.0");
    }

    #[test]
    fn parses_agy_orchestrator_settings_and_update_output() {
        assert!(!agy_version_supports_orchestrator_roles("1.5.13"));
        assert!(agy_version_supports_orchestrator_roles("1.5.14"));
        assert!(agy_version_supports_orchestrator_roles("1.6.0"));
        assert!(!agy_version_supports_orchestrator_roles(""));

        let mut orch = OrchestratorConfig::default();
        parse_agy_orchestrator_settings_json(
            r#"{
                "orchestrator": {
                    "planner": "Gemini Neon (XHigh)",
                    "executor": "Gemini Hydrogen (Medium)"
                }
            }"#,
            &mut orch,
        );
        assert_eq!(orch.planner, "Gemini Neon (XHigh)");
        assert_eq!(orch.executor, "Gemini Hydrogen (Medium)");

        let mut obj_orch = OrchestratorConfig::default();
        parse_agy_orchestrator_settings_json(
            r#"{
                "orchestrator": {
                    "planner": { "model": "gemini-4-neon", "effort": "xhigh" },
                    "executor": { "model": "gemini-4-hydrogen-low", "effort": "low" }
                }
            }"#,
            &mut obj_orch,
        );
        assert_eq!(obj_orch.planner, "gemini-4-neon-xhigh");
        assert_eq!(obj_orch.executor, "gemini-4-hydrogen-low");

        let script =
            build_update_agy_orchestrator_script("Gemini Neon (High)", "Gemini Hydrogen (Medium)")
                .expect("script should build");
        assert!(script.starts_with("/bin/sh -c "));
        assert!(script.contains("termkite 'Gemini Neon (High)' 'Gemini Hydrogen (Medium)'"));
        assert_eq!(normalize_effort_token("none"), "none");
        assert_eq!(normalize_effort_token("Extra"), "xhigh");
        assert_eq!(normalize_effort_token("Extra High"), "xhigh");
        assert!(build_update_agy_orchestrator_script("", "Gemini Hydrogen (Medium)").is_err());
        assert!(
            build_update_agy_orchestrator_script("bad\nmodel", "Gemini Hydrogen (Medium)").is_err()
        );

        let parsed = parse_update_agy_orchestrator_output(
            "TK_OK\tGemini Neon (XHigh)\tGemini Hydrogen (Medium)\n",
        )
        .expect("should parse ok marker");
        assert_eq!(parsed.planner, "Gemini Neon (XHigh)");
        assert_eq!(parsed.executor, "Gemini Hydrogen (Medium)");
        assert!(parsed.supports_role_config);

        assert!(
            parse_update_agy_orchestrator_output("settings.json root is not a JSON object")
                .is_err()
        );
    }

    #[test]
    fn parses_git_diff_snapshot() {
        let raw_diff = "\
TK_BRANCH:main
TK_STATUS_START
 M src/main.rs
?? notes.md
TK_DIFF_START
diff --git a/src/main.rs b/src/main.rs
--- a/src/main.rs
+++ b/src/main.rs
@@ -1,2 +1,3 @@
 fn main() {
-    println!(\"old\");
+    println!(\"new\");
+    println!(\"more\");
 }
";
        let snap = parse_git_diff_output(raw_diff);
        assert!(snap.is_repo);
        assert!(!snap.clean);
        assert_eq!(snap.branch, "main");
        assert_eq!(snap.files.len(), 2);
        assert_eq!(snap.files[0].path, "src/main.rs");
        assert_eq!(snap.files[0].additions, 2);
        assert_eq!(snap.files[0].deletions, 1);
        assert_eq!(snap.files[1].path, "notes.md");
        assert_eq!(snap.files[1].status, "??");
    }
}
