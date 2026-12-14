use std::time::Duration;

use russh::client::Handle;
use serde::Serialize;
use serde_json::Value;

use crate::herdr::shell_quote;
use crate::ssh::{exec_on_handle, ClientHandler};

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

#[derive(Debug, Clone, Serialize, Default)]
pub struct AgentCapabilities {
    pub agent_kind: String,
    pub default_model: String,
    pub default_permission_mode: String,
    pub models: Vec<DiscoveredModel>,
    pub commands: Vec<DiscoveredCommand>,
    pub quotas: Vec<QuotaBucket>,
}

pub async fn discover_agent_capabilities(
    handle: &Handle<ClientHandler>,
    agent_kind: &str,
    cwd: &str,
) -> Result<AgentCapabilities, String> {
    let lower = agent_kind.trim().to_ascii_lowercase();
    let mut caps = AgentCapabilities {
        agent_kind: agent_kind.trim().to_owned(),
        ..Default::default()
    };

    // 1. Discover real models + default settings per agent
    if lower == "agy" || lower.contains("antigravity") {
        discover_agy_models(handle, &mut caps).await;
    } else if lower.contains("claude") {
        discover_claude_models(handle, &mut caps).await;
    } else if lower.contains("codex") {
        discover_codex_models(handle, &mut caps).await;
    }

    // 2. Discover real remote custom commands & skills from project + user dirs
    discover_remote_commands_and_skills(handle, &lower, cwd, &mut caps).await;

    Ok(caps)
}

async fn discover_agy_models(handle: &Handle<ClientHandler>, caps: &mut AgentCapabilities) {
    // Read default model from ~/.gemini/antigravity-cli/settings.json
    if let Ok(settings_raw) = exec_on_handle(
        handle,
        "cat \"$HOME/.gemini/antigravity-cli/settings.json\" 2>/dev/null",
        Duration::from_secs(3),
    )
    .await
    {
        if let Ok(val) = serde_json::from_str::<Value>(settings_raw.trim()) {
            if let Some(m) = val.get("model").and_then(Value::as_str) {
                caps.default_model = m.trim().to_owned();
            }
        }
    }

    // Run native `agy models` and `agy -p /usage` (with PATH augmentation for non-interactive shells)
    let models_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy models 2>/dev/null'"#;
    let usage_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy -p "/usage" 2>/dev/null'"#;
    let (models_res, usage_res) = tokio::join!(
        exec_on_handle(handle, models_cmd, Duration::from_secs(12)),
        exec_on_handle(handle, usage_cmd, Duration::from_secs(12)),
    );
    if let Ok(raw) = models_res {
        caps.models = parse_agy_models_output(&raw);
    }
    if let Ok(raw) = usage_res {
        caps.quotas = parse_agy_usage_output(&raw);
    }
}

pub fn parse_agy_usage_output(raw: &str) -> Vec<QuotaBucket> {
    let mut quotas = Vec::new();
    let cleaned = crate::herdr_client::strip_ansi(raw);
    for line in cleaned.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("quota:") {
            continue;
        }
        // Expected format from `agy -p "/usage"`:
        // Gemini Models          Weekly Limit Remaining     90%   2026-12-20 13:14 CST
        // Gemini Models          Five Hour Limit Remaining  92%   2026-12-14 14:35 CST
        let Some(pct_idx) = trimmed.find('%') else {
            continue;
        };
        let before_pct = trimmed[..pct_idx].trim_end();
        let after_pct = trimmed[pct_idx + 1..].trim();
        let num_start = before_pct
            .rfind(|c: char| !c.is_ascii_digit())
            .map(|i| i + 1)
            .unwrap_or(0);
        let Ok(pct) = before_pct[num_start..].parse::<i32>() else {
            continue;
        };
        let head = before_pct[..num_start].trim();
        let lower_head = head.to_ascii_lowercase();

        let (group_raw, window) = if let Some(idx) = lower_head.find("five hour") {
            (&head[..idx], "5h")
        } else if let Some(idx) = lower_head.find("5 hour") {
            (&head[..idx], "5h")
        } else if let Some(idx) = lower_head.find("weekly") {
            (&head[..idx], "weekly")
        } else if let Some(idx) = lower_head.find("daily") {
            (&head[..idx], "daily")
        } else {
            (head, "limit")
        };

        let group = normalize_quota_group(group_raw.trim());
        let reset_at = if after_pct.starts_with("1970-01-01") || after_pct.is_empty() {
            String::new()
        } else {
            // Trim leading year `2026-` and trailing timezone if present for compact display
            let compact = after_pct
                .strip_prefix("20")
                .and_then(|s| s.get(3..))
                .unwrap_or(after_pct);
            compact
                .split_whitespace()
                .take(2)
                .collect::<Vec<_>>()
                .join(" ")
        };

        quotas.push(QuotaBucket {
            group,
            window: window.to_owned(),
            remaining_percent: pct.clamp(0, 100),
            reset_at,
        });
    }
    quotas
}

fn normalize_quota_group(raw: &str) -> String {
    let lower = raw.to_ascii_lowercase();
    if lower.contains("gemini") {
        "Gemini".to_owned()
    } else if lower.contains("claude") && lower.contains("gpt") {
        "Claude & GPT".to_owned()
    } else if lower.contains("claude") {
        "Claude".to_owned()
    } else if lower.contains("gpt") || lower.contains("codex") {
        "GPT / Codex".to_owned()
    } else if raw.is_empty() {
        "额度".to_owned()
    } else {
        raw.to_owned()
    }
}

pub fn parse_agy_models_output(raw: &str) -> Vec<DiscoveredModel> {
    let mut models = Vec::new();
    let cleaned = crate::herdr_client::strip_ansi(raw);
    for line in cleaned.lines() {
        // Spinner frames get split into lines on `\r`; skip spinner lines.
        let trimmed = line.trim();
        if trimmed.is_empty()
            || trimmed.contains("Fetching available models")
            || trimmed.starts_with("Available")
            || trimmed.starts_with("Error")
        {
            continue;
        }
        let mut parts = trimmed.split_whitespace();
        let Some(id) = parts.next() else {
            continue;
        };
        // Model IDs look like `gemini-4-neon-high`, `claude-opus-5-5-high`, etc.
        if id.len() < 3
            || !id
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_' || c == '.' || c == ':')
            || !id.contains('-')
        {
            continue;
        }
        let label_rest: Vec<&str> = parts.collect();
        let label = if label_rest.is_empty() {
            id.to_owned()
        } else {
            label_rest.join(" ")
        };
        push_model(&mut models, id, &label, "agy_cli");
    }
    models
}

async fn discover_claude_models(handle: &Handle<ClientHandler>, caps: &mut AgentCapabilities) {
    let raw = match exec_on_handle(
        handle,
        "cat \"$HOME/.claude/settings.json\" 2>/dev/null",
        Duration::from_secs(3),
    )
    .await
    {
        Ok(s) => s,
        Err(_) => return,
    };

    let Ok(val) = serde_json::from_str::<Value>(raw.trim()) else {
        return;
    };

    if let Some(m) = val.get("model").and_then(Value::as_str) {
        caps.default_model = m.trim().to_owned();
    }
    if val
        .get("skipDangerousModePermissionPrompt")
        .and_then(Value::as_bool)
        == Some(true)
    {
        caps.default_permission_mode = "yolo".to_owned();
    }

    let env = val.get("env").and_then(Value::as_object);
    let opus_real = env
        .and_then(|e| e.get("ANTHROPIC_DEFAULT_OPUS_MODEL"))
        .and_then(Value::as_str)
        .unwrap_or_default();
    let sonnet_real = env
        .and_then(|e| e.get("ANTHROPIC_DEFAULT_SONNET_MODEL"))
        .and_then(Value::as_str)
        .unwrap_or_default();
    let haiku_real = env
        .and_then(|e| e.get("ANTHROPIC_DEFAULT_HAIKU_MODEL"))
        .and_then(Value::as_str)
        .unwrap_or_default();

    if !opus_real.is_empty() {
        push_model(
            &mut caps.models,
            "opus",
            &format!("Opus · {opus_real}"),
            "claude_settings",
        );
    }
    if !sonnet_real.is_empty() {
        push_model(
            &mut caps.models,
            "sonnet",
            &format!("Sonnet · {sonnet_real}"),
            "claude_settings",
        );
    }
    if !haiku_real.is_empty() {
        push_model(
            &mut caps.models,
            "haiku",
            &format!("Haiku · {haiku_real}"),
            "claude_settings",
        );
    }

    // Also probe configured proxy `/v1/models` strictly on the remote host (credentials stay on host!)
    let script = r#"/bin/sh -c '
cfg="$HOME/.claude/settings.json"
[ -r "$cfg" ] || exit 0
if command -v python3 >/dev/null 2>&1; then
  python3 -c "
import json, os, urllib.request
d = json.load(open(os.path.expanduser(\"~/.claude/settings.json\")))
env = d.get(\"env\", {})
base = (env.get(\"ANTHROPIC_BASE_URL\") or \"\").rstrip(\"/\")
tok = env.get(\"ANTHROPIC_AUTH_TOKEN\") or env.get(\"ANTHROPIC_API_KEY\") or \"\"
if not base: raise SystemExit(0)
url = base + \"/v1/models\" if not base.endswith(\"/v1\") else base + \"/models\"
req = urllib.request.Request(url, headers={\"Authorization\": \"Bearer \" + tok, \"x-api-key\": tok})
with urllib.request.urlopen(req, timeout=2.5) as r:
    print(r.read().decode(\"utf-8\", \"ignore\"))
" 2>/dev/null
fi
'"#;
    if let Ok(models_json) = exec_on_handle(handle, script, Duration::from_secs(4)).await {
        for mid in parse_openai_models_json(&models_json) {
            push_model(&mut caps.models, &mid, &mid, "proxy_api");
        }
    }
}

async fn discover_codex_models(handle: &Handle<ClientHandler>, caps: &mut AgentCapabilities) {
    // Parse ~/.codex/config.toml & fetch model catalog directly on remote host so bearer token never leaves host.
    let script = r#"/bin/sh -c '
cfg="$HOME/.codex/config.toml"
[ -r "$cfg" ] || exit 0
if command -v python3 >/dev/null 2>&1; then
  python3 -c "
import json, os, re, urllib.request
txt = open(os.path.expanduser(\"~/.codex/config.toml\"), encoding=\"utf-8\", errors=\"ignore\").read()
def find_str(key):
    m = re.search(r\"^\" + key + r\"\s*=\s*[\x27\\\"]([^\x27\\\"]+)[\x27\\\"]\", txt, re.M)
    return m.group(1) if m else \"\"
model = find_str(\"model\")
approval = find_str(\"approval_policy\")
sandbox = find_str(\"sandbox_mode\")
catalog = find_str(\"model_catalog_url\")
base = find_str(\"base_url\")
tok = find_str(\"experimental_bearer_token\")
url = catalog or (base.rstrip(\"/\") + \"/models\" if base else \"\")
models = []
if url:
    try:
        headers = {\"Authorization\": \"Bearer \" + tok} if tok else {}
        req = urllib.request.Request(url, headers=headers)
        with urllib.request.urlopen(req, timeout=2.5) as r:
            body = json.loads(r.read().decode(\"utf-8\", \"ignore\"))
            for item in body.get(\"data\", []):
                mid = item.get(\"id\")
                if mid: models.append(mid)
    except Exception:
        pass
print(json.dumps({\"model\": model, \"approval\": approval, \"sandbox\": sandbox, \"models\": models}))
" 2>/dev/null
fi
'"#;

    if let Ok(raw) = exec_on_handle(handle, script, Duration::from_secs(5)).await {
        if let Ok(val) = serde_json::from_str::<Value>(raw.trim()) {
            if let Some(m) = val.get("model").and_then(Value::as_str) {
                caps.default_model = m.trim().to_owned();
                if !caps.default_model.is_empty() {
                    push_model(
                        &mut caps.models,
                        &caps.default_model,
                        &format!("{} (默认)", caps.default_model),
                        "codex_catalog",
                    );
                }
            }
            let approval = val
                .get("approval")
                .and_then(Value::as_str)
                .unwrap_or_default();
            let sandbox = val
                .get("sandbox")
                .and_then(Value::as_str)
                .unwrap_or_default();
            if approval == "never" || sandbox == "danger-full-access" {
                caps.default_permission_mode = "yolo".to_owned();
            } else if approval == "on-request" || approval == "auto" {
                caps.default_permission_mode = "auto".to_owned();
            }
            if let Some(arr) = val.get("models").and_then(Value::as_array) {
                for m in arr.iter().filter_map(Value::as_str) {
                    push_model(&mut caps.models, m, m, "codex_catalog");
                }
            }
        }
    }
}

async fn discover_remote_commands_and_skills(
    handle: &Handle<ClientHandler>,
    lower_agent: &str,
    cwd: &str,
    caps: &mut AgentCapabilities,
) {
    let cwd_q = shell_quote(cwd);
    let script = format!(
        r#"/bin/sh -c '
CWD={cwd_q}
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
  scan_skill_dir "$CWD/.claude/skills" "project_skill"
  scan_skill_dir "$CWD/.agents/skills" "project_skill"
  scan_skill_dir "$CWD/.gemini/skills" "project_skill"
fi

scan_md_dir "$HOME/.claude/commands" "user_command"
scan_md_dir "$HOME/.codex/prompts" "user_command"
scan_skill_dir "$HOME/.claude/skills" "user_skill"
scan_skill_dir "$HOME/.codex/skills" "user_skill"
scan_skill_dir "$HOME/.gemini/antigravity-cli/skills" "user_skill"
scan_skill_dir "$HOME/.gemini/antigravity-cli/builtin/skills" "builtin_skill"
'"#
    );

    if let Ok(raw) = exec_on_handle(handle, &script, Duration::from_secs(4)).await {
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
        if source == "builtin_skill"
            && !(lower_agent == "agy" || lower_agent.contains("antigravity"))
        {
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

pub fn parse_openai_models_json(raw: &str) -> Vec<String> {
    let Ok(val) = serde_json::from_str::<Value>(raw.trim()) else {
        return Vec::new();
    };
    val.get("data")
        .and_then(Value::as_array)
        .map(|arr| {
            arr.iter()
                .filter_map(|item| item.get("id").and_then(Value::as_str))
                .map(str::to_owned)
                .collect()
        })
        .unwrap_or_default()
}

fn push_model(list: &mut Vec<DiscoveredModel>, id: &str, label: &str, source: &str) {
    let clean_id = id.trim();
    if clean_id.is_empty() {
        return;
    }
    if list.iter().any(|m| m.id.eq_ignore_ascii_case(clean_id)) {
        return;
    }
    list.push(DiscoveredModel {
        id: clean_id.to_owned(),
        label: if label.trim().is_empty() {
            clean_id.to_owned()
        } else {
            label.trim().to_owned()
        },
        source: source.to_owned(),
    });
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
    fn parses_real_agy_models_output() {
        let sample = "\r⠋ Fetching available models...\r⠙ Fetching available models...\rgemini-4-neon-high             Gemini 4 Neon (High)\ngemini-4-neon-xhigh            Gemini 4 Neon (XHigh)\nclaude-opus-5-5-high           Claude Opus 5.5 (High)\n";
        let models = parse_agy_models_output(sample);
        assert_eq!(models.len(), 3);
        assert_eq!(models[0].id, "gemini-4-neon-high");
        assert_eq!(models[0].label, "Gemini 4 Neon (High)");
        assert_eq!(models[2].id, "claude-opus-5-5-high");
    }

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
    fn parses_real_agy_usage_output() {
        let sample = "Quota:\nGemini Models          Weekly Limit Remaining     90%   2026-12-20 13:14 CST\nGemini Models          Five Hour Limit Remaining  92%   2026-12-14 14:35 CST\nClaude and GPT models  Weekly Limit Remaining     100%  1970-01-01 08:00 CST\nClaude and GPT models  Five Hour Limit Remaining  100%  1970-01-01 08:00 CST\n";
        let quotas = parse_agy_usage_output(sample);
        assert_eq!(quotas.len(), 4);
        assert_eq!(quotas[0].group, "Gemini");
        assert_eq!(quotas[0].window, "weekly");
        assert_eq!(quotas[0].remaining_percent, 90);
        assert_eq!(quotas[0].reset_at, "12-20 13:14");
        assert_eq!(quotas[1].window, "5h");
        assert_eq!(quotas[1].remaining_percent, 92);
        assert_eq!(quotas[1].reset_at, "12-14 14:35");
        assert_eq!(quotas[2].group, "Claude & GPT");
        assert_eq!(quotas[2].remaining_percent, 100);
        assert!(quotas[2].reset_at.is_empty());
    }
}
