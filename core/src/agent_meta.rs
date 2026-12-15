use std::time::Duration;

use russh::client::Handle;
use serde::{Deserialize, Serialize};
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
    pub credits_summary: String,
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

pub async fn discover_agent_capabilities(
    handle: &Handle<ClientHandler>,
    agent_kind: &str,
    cwd: &str,
) -> Result<AgentCapabilities, String> {
    let lower = crate::agents::Agent::identify(agent_kind)
        .and_then(|a| a.transcript_id())
        .unwrap_or_default();
    let mut caps = AgentCapabilities {
        agent_kind: agent_kind.trim().to_owned(),
        ..Default::default()
    };

    // 1. Discover real models + default settings per agent
    if lower == "agy" {
        discover_agy_models(handle, &mut caps).await;
    } else if lower == "claude" {
        discover_claude_models(handle, &mut caps).await;
    } else if lower == "codex" {
        discover_codex_models(handle, &mut caps).await;
    } else if lower == "cursor" {
        discover_cursor_models(handle, &mut caps).await;
    }

    // 2. Discover real remote custom commands & skills from project + user dirs
    discover_remote_commands_and_skills(handle, lower, cwd, &mut caps).await;

    Ok(caps)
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
        if effort.is_empty() || model.to_ascii_lowercase().ends_with(&format!("-{effort}")) {
            return model.to_owned();
        }
        return format!("{model}-{effort}");
    }
    String::new()
}

pub fn parse_agy_settings_json(raw: &str, caps: &mut AgentCapabilities) {
    let Ok(val) = serde_json::from_str::<Value>(raw.trim()) else {
        return;
    };
    if let Some(m) = val.get("model").and_then(Value::as_str) {
        caps.default_model = m.trim().to_owned();
    }
    if let Some(e) = val
        .get("effort")
        .or_else(|| val.get("reasoningEffort"))
        .and_then(Value::as_str)
    {
        caps.default_effort = normalize_effort_token(e);
    }
    if let Some(orch) = val.get("orchestrator").and_then(Value::as_object) {
        if let Some(p) = orch.get("planner") {
            caps.orchestrator.planner = extract_orchestrator_role_value(p);
        }
        if let Some(e) = orch.get("executor") {
            caps.orchestrator.executor = extract_orchestrator_role_value(e);
        }
    }
}

pub fn parse_agy_version_output(raw: &str) -> String {
    let cleaned = crate::herdr_client::strip_ansi(raw);
    for token in cleaned.split_whitespace() {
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

pub fn agy_version_supports_orchestrator_roles(version: &str) -> bool {
    parse_semver_triplet(version).is_some_and(|triplet| triplet >= (1, 5, 14))
}

fn sanitize_orchestrator_model_arg(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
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
    Ok(format!(
        r#"python3 - {q_planner} {q_executor} <<'PY'
import json, os, stat, sys

planner = sys.argv[1].strip()
executor = sys.argv[2].strip()
cfg_dir = os.path.expanduser("~/.gemini/antigravity-cli")
cfg_path = os.path.join(cfg_dir, "settings.json")
os.makedirs(cfg_dir, exist_ok=True)

data = {{}}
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
    orch = {{}}
orch["planner"] = planner
orch["executor"] = executor
data["orchestrator"] = orch

tmp_path = f"{{cfg_path}}.termkite.{{os.getpid()}}.tmp"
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

print(f"TK_OK\t{{planner}}\t{{executor}}")
PY"#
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

async fn discover_agy_models(handle: &Handle<ClientHandler>, caps: &mut AgentCapabilities) {
    // Read default model / effort / orchestrator overrides from ~/.gemini/antigravity-cli/settings.json
    if let Ok(settings_raw) = exec_on_handle(
        handle,
        "cat \"$HOME/.gemini/antigravity-cli/settings.json\" 2>/dev/null",
        Duration::from_secs(3),
    )
    .await
    {
        parse_agy_settings_json(&settings_raw, caps);
    }

    // Run native `agy models`, `agy -p /usage`, `agy -p /credits`, `agy -p /effort`, and `agy --version` in parallel
    let models_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy models 2>/dev/null'"#;
    let usage_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy -p "/usage" 2>/dev/null'"#;
    let credits_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy -p "/credits" 2>/dev/null'"#;
    let effort_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy -p "/effort" 2>/dev/null'"#;
    let version_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; command -v agy >/dev/null 2>&1 && agy --version 2>/dev/null'"#;
    let (models_res, usage_res, credits_res, effort_res, version_res) = tokio::join!(
        exec_on_handle(handle, models_cmd, Duration::from_secs(12)),
        exec_on_handle(handle, usage_cmd, Duration::from_secs(12)),
        exec_on_handle(handle, credits_cmd, Duration::from_secs(10)),
        exec_on_handle(handle, effort_cmd, Duration::from_secs(10)),
        exec_on_handle(handle, version_cmd, Duration::from_secs(4)),
    );
    if let Ok(raw) = models_res {
        caps.models = parse_agy_models_output(&raw);
    }
    if let Ok(raw) = usage_res {
        caps.quotas = parse_agy_usage_output(&raw);
    }
    if let Ok(raw) = credits_res {
        caps.credits_summary = parse_agy_credits_output(&raw);
    }
    if let Ok(raw) = effort_res {
        let parsed = parse_agy_effort_output(&raw);
        if !parsed.is_empty() {
            caps.default_effort = parsed;
        }
    }
    if let Ok(raw) = version_res {
        caps.cli_version = parse_agy_version_output(&raw);
    }
    caps.orchestrator.supports_role_config =
        agy_version_supports_orchestrator_roles(&caps.cli_version)
            || !caps.orchestrator.planner.is_empty()
            || !caps.orchestrator.executor.is_empty();
}

pub fn normalize_effort_token(raw: &str) -> String {
    match raw.trim().to_ascii_lowercase().as_str() {
        "low" | "minimal" => "low".to_owned(),
        "medium" | "med" => "medium".to_owned(),
        "high" => "high".to_owned(),
        "xhigh" | "extra_high" | "extra-high" => "xhigh".to_owned(),
        "max" => "max".to_owned(),
        _ => String::new(),
    }
}

pub fn parse_agy_effort_output(raw: &str) -> String {
    let cleaned = crate::herdr_client::strip_ansi(raw);
    for line in cleaned.lines().rev() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let direct = normalize_effort_token(trimmed);
        if !direct.is_empty() {
            return direct;
        }
        if let Some((_, rhs)) = trimmed.split_once('\t').or_else(|| trimmed.split_once(':')) {
            let token = normalize_effort_token(rhs);
            if !token.is_empty() {
                return token;
            }
        }
    }
    String::new()
}

pub fn parse_agy_credits_output(raw: &str) -> String {
    let cleaned = crate::herdr_client::strip_ansi(raw);
    for line in cleaned.lines() {
        let trimmed = line.trim();
        let lower = trimmed.to_ascii_lowercase();
        if lower.starts_with("remaining credits") {
            let val = trimmed
                .split('\t')
                .nth(1)
                .or_else(|| trimmed.split_whitespace().last())
                .unwrap_or_default()
                .trim();
            if !val.is_empty() {
                return val.to_owned();
            }
        }
    }
    String::new()
}

pub fn parse_agy_usage_output(raw: &str) -> Vec<QuotaBucket> {
    let mut quotas = Vec::new();
    let cleaned = crate::herdr_client::strip_ansi(raw);
    for line in cleaned.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("quota:") {
            continue;
        }
        // Expected formats from `agy -p "/usage"`:
        // Tab-separated ISO-8601: Gemini Models\tWeekly Limit Remaining\t82%\t2026-12-20T05:14:19Z
        // Space-aligned local:    Gemini Models          Weekly Limit Remaining     90%   2026-12-20 13:14 CST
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
        let reset_at = format_usage_reset_time(after_pct);

        quotas.push(QuotaBucket {
            group,
            window: window.to_owned(),
            remaining_percent: pct.clamp(0, 100),
            reset_at,
        });
    }
    quotas
}

fn format_usage_reset_time(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.starts_with("1970-01-01") {
        return String::new();
    }
    // ISO-8601 UTC: `2026-12-20T05:14:19Z` -> `12-20 05:14 UTC`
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
            let hm = &time_part[..5];
            let suffix = if trimmed.ends_with('Z') { " UTC" } else { "" };
            return format!("{md} {hm}{suffix}");
        }
    }
    // Space-separated: `2026-12-20 13:14 CST` -> `12-20 13:14`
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
    if let Some(e) = val
        .get("effortLevel")
        .or_else(|| val.get("reasoningEffort"))
        .or_else(|| val.get("effort"))
        .and_then(Value::as_str)
    {
        caps.default_effort = normalize_effort_token(e);
    }
    if val.get("fastMode").and_then(Value::as_bool) == Some(true) {
        caps.fast_mode = true;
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
effort = find_str(\"model_reasoning_effort\")
service_tier = find_str(\"service_tier\")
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
print(json.dumps({\"model\": model, \"approval\": approval, \"sandbox\": sandbox, \"effort\": effort, \"service_tier\": service_tier, \"models\": models}))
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
            if let Some(e) = val.get("effort").and_then(Value::as_str) {
                caps.default_effort = normalize_effort_token(e);
            }
            if let Some(tier) = val.get("service_tier").and_then(Value::as_str) {
                let lt = tier.trim().to_ascii_lowercase();
                caps.fast_mode = lt == "fast" || lt == "priority" || lt == "ultrafast";
            }
            if let Some(arr) = val.get("models").and_then(Value::as_array) {
                for m in arr.iter().filter_map(Value::as_str) {
                    push_model(&mut caps.models, m, m, "codex_catalog");
                }
            }
        }
    }
}

async fn discover_cursor_models(handle: &Handle<ClientHandler>, caps: &mut AgentCapabilities) {
    let config_cmd = r#"cat "$HOME/.cursor/cli-config.json" 2>/dev/null"#;
    let models_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.local/bin:/usr/local/bin"; if command -v cursor-agent >/dev/null 2>&1; then cursor-agent models 2>/dev/null; elif command -v agent >/dev/null 2>&1; then agent models 2>/dev/null; fi'"#;
    let version_cmd = r#"/bin/sh -c 'PATH="$PATH:$HOME/.local/bin:/usr/local/bin"; if command -v cursor-agent >/dev/null 2>&1; then cursor-agent --version 2>/dev/null; elif command -v agent >/dev/null 2>&1; then agent --version 2>/dev/null; fi'"#;
    let acp_cmd = cursor_acp_catalog_cmd();
    let usage_cmd = cursor_usage_cmd();

    let (config_res, models_res, version_res, acp_res, usage_res) = tokio::join!(
        exec_on_handle(handle, config_cmd, Duration::from_secs(3)),
        exec_on_handle(handle, models_cmd, Duration::from_secs(5)),
        exec_on_handle(handle, version_cmd, Duration::from_secs(3)),
        exec_on_handle(handle, &acp_cmd, Duration::from_secs(12)),
        exec_on_handle(handle, &usage_cmd, Duration::from_secs(8)),
    );

    if let Ok(raw) = config_res {
        parse_cursor_cli_config_json(&raw, caps);
    }
    let text_models = models_res
        .as_deref()
        .map(parse_cursor_models_output)
        .unwrap_or_default();
    let acp_models = acp_res
        .as_deref()
        .map(parse_cursor_acp_models)
        .unwrap_or_default();
    // `cursor-agent models` often prints only `auto`. The account catalog comes from ACP.
    caps.models = if acp_models.len() > 1 || (acp_models.len() == 1 && text_models.is_empty()) {
        acp_models
    } else if !acp_models.is_empty() && text_models.iter().all(|m| is_cursor_auto_id(&m.id)) {
        acp_models
    } else {
        text_models
    };
    if let Ok(raw) = usage_res {
        caps.quotas = parse_cursor_usage_summary(&raw);
    }
    if let Ok(raw) = version_res {
        let ver = crate::herdr_client::strip_ansi(&raw)
            .lines()
            .map(str::trim)
            .find(|l| !l.is_empty())
            .unwrap_or_default()
            .to_owned();
        caps.cli_version = ver;
    }
    if !caps.default_model.is_empty()
        && !caps
            .models
            .iter()
            .any(|m| m.id.eq_ignore_ascii_case(&caps.default_model))
    {
        caps.models.insert(
            0,
            DiscoveredModel {
                id: caps.default_model.clone(),
                label: caps.default_model.clone(),
                source: "cursor_cli".to_owned(),
            },
        );
    }
}

pub fn parse_cursor_cli_config_json(raw: &str, caps: &mut AgentCapabilities) {
    let Ok(val) = serde_json::from_str::<Value>(raw.trim()) else {
        return;
    };
    let model_id = val
        .get("model")
        .and_then(Value::as_str)
        .or_else(|| {
            val.get("model").and_then(|m| {
                m.get("modelId")
                    .or_else(|| m.get("displayModelId"))
                    .and_then(Value::as_str)
            })
        })
        .or_else(|| {
            val.get("selectedModel").and_then(|s| {
                s.as_str().or_else(|| {
                    s.get("modelId")
                        .or_else(|| s.get("id"))
                        .and_then(Value::as_str)
                })
            })
        })
        .map(str::trim)
        .filter(|s| !s.is_empty());
    if let Some(m) = model_id {
        caps.default_model = m.to_owned();
    }
    if let Some(mode) = val
        .get("approvalMode")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        caps.default_permission_mode = mode.to_owned();
    }
}

pub fn parse_cursor_models_output(raw: &str) -> Vec<DiscoveredModel> {
    let mut models = Vec::new();
    let stripped = crate::herdr_client::strip_ansi(raw);
    let cleaned: String = stripped
        .chars()
        .filter(|c| !matches!(c, '\u{200b}' | '\u{200c}' | '\u{200d}' | '\u{feff}'))
        .collect();
    for line in cleaned.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty()
            || trimmed.eq_ignore_ascii_case("Available models")
            || trimmed.starts_with("Loading")
            || trimmed.starts_with("Error")
        {
            continue;
        }
        let (id, label) = if let Some((left, right)) = trimmed.split_once(" - ") {
            (left.trim(), right.trim())
        } else {
            let mut parts = trimmed.split_whitespace();
            let Some(first) = parts.next() else {
                continue;
            };
            (first, first)
        };
        if !is_cursor_model_id(id) {
            continue;
        }
        push_model(&mut models, id, label, "cursor_cli");
    }
    models
}

fn is_cursor_auto_id(id: &str) -> bool {
    let lower = id.trim().to_ascii_lowercase();
    lower == "auto" || lower == "default"
}

fn is_cursor_model_id(id: &str) -> bool {
    let id = id.trim();
    if id.len() < 2 || id.len() > 180 {
        return false;
    }
    if !id.chars().all(|c| {
        c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.' | ':' | '[' | ']' | '=' | ',')
    }) {
        return false;
    }
    if is_cursor_auto_id(id) {
        return true;
    }
    id.contains(|c: char| c.is_ascii_digit() || c == '-' || c == '.')
}

fn parse_cursor_acp_models(raw: &str) -> Vec<DiscoveredModel> {
    let mut models = Vec::new();
    let Some(val) = first_json_value(raw) else {
        return models;
    };
    collect_cursor_acp_models(&val, &mut models);
    models
}

fn first_json_value(raw: &str) -> Option<Value> {
    let start = raw.find(['{', '['])?;
    let mut de = serde_json::Deserializer::from_str(&raw[start..]);
    Value::deserialize(&mut de).ok()
}

fn collect_cursor_acp_models(val: &Value, out: &mut Vec<DiscoveredModel>) {
    match val {
        Value::Array(items) => {
            for item in items {
                collect_cursor_acp_models(item, out);
            }
        }
        Value::Object(map) => {
            let id = map
                .get("modelId")
                .and_then(Value::as_str)
                .or_else(|| {
                    map.get("id").and_then(Value::as_str).filter(|_| {
                        map.contains_key("name")
                            || map.contains_key("displayName")
                            || map.contains_key("label")
                    })
                })
                .map(str::trim)
                .filter(|s| is_cursor_model_id(s));
            if let Some(id) = id {
                let label = map
                    .get("name")
                    .or_else(|| map.get("displayName"))
                    .or_else(|| map.get("label"))
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .unwrap_or(id);
                push_model(out, id, label, "cursor_acp");
            }
            for (key, child) in map {
                if key == "modelId"
                    || key == "id"
                    || key == "name"
                    || key == "displayName"
                    || key == "label"
                {
                    continue;
                }
                collect_cursor_acp_models(child, out);
            }
        }
        _ => {}
    }
}

pub fn parse_cursor_usage_summary(raw: &str) -> Vec<QuotaBucket> {
    let Some(val) = first_json_value(raw) else {
        return Vec::new();
    };
    let plan = val
        .get("plan")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("Included");
    let reset_at = val
        .get("reset_at")
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("")
        .to_owned();
    let mut quotas = Vec::new();
    for (key, group) in [
        ("included_used", plan),
        ("auto_used", "Auto"),
        ("api_used", "API"),
    ] {
        let Some(used) = val.get(key).and_then(json_number_f64) else {
            continue;
        };
        let remaining = (100.0 - used).round().clamp(0.0, 100.0) as i32;
        quotas.push(QuotaBucket {
            group: group.to_owned(),
            window: "cycle".to_owned(),
            remaining_percent: remaining,
            reset_at: reset_at.clone(),
        });
    }
    quotas
}

fn json_number_f64(val: &Value) -> Option<f64> {
    val.as_f64()
        .or_else(|| val.as_str().and_then(|s| s.parse().ok()))
}

fn cursor_acp_catalog_cmd() -> String {
    r##"/bin/sh -c 'PATH="$PATH:$HOME/.local/bin:/usr/local/bin"; if command -v cursor-agent >/dev/null 2>&1; then BIN=cursor-agent; elif command -v agent >/dev/null 2>&1; then BIN=agent; else exit 0; fi; python3 - "$BIN" <<'"'"'PY'"'"'
import json, os, select, signal, subprocess, sys, time
bin_name = sys.argv[1]
proc = subprocess.Popen([bin_name, "acp"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, start_new_session=True)
def stop():
    try:
        os.killpg(proc.pid, signal.SIGKILL)
    except Exception:
        try:
            proc.kill()
        except Exception:
            pass
def send(obj):
    proc.stdin.write(json.dumps(obj, ensure_ascii=False) + "\n")
    proc.stdin.flush()
def read_line(timeout):
    buf = []
    deadline = time.time() + timeout
    while time.time() < deadline:
        ready, _, _ = select.select([proc.stdout], [], [], 0.2)
        if not ready:
            if proc.poll() is not None:
                return None
            continue
        ch = proc.stdout.read(1)
        if not ch:
            return None
        if ch == "\n":
            return "".join(buf)
        buf.append(ch)
        if len(buf) > 2000000:
            return "".join(buf)
    return None
def rpc(method, params, req_id, timeout):
    send({"jsonrpc": "2.0", "id": req_id, "method": method, "params": params})
    deadline = time.time() + timeout
    while time.time() < deadline:
        line = read_line(max(0.2, deadline - time.time()))
        if not line:
            return None
        line = line.strip()
        if not line.startswith("{"):
            continue
        try:
            msg = json.loads(line)
        except Exception:
            continue
        if msg.get("id") == req_id:
            return msg
        if "method" in msg and "id" in msg:
            send({"jsonrpc": "2.0", "id": msg["id"], "result": {"outcome": {"outcome": "cancelled"}}})
    return None
try:
    rpc("initialize", {
        "protocolVersion": 1,
        "clientInfo": {"name": "termkite", "version": "1"},
        "clientCapabilities": {
            "fs": {"readTextFile": False, "writeTextFile": False},
            "terminal": False,
            "_meta": {"parameterizedModelPicker": True},
        },
    }, 1, 5)
    rpc("authenticate", {"methodId": "cursor_login"}, 2, 4)
    listed = rpc("cursor/list_available_models", {}, 3, 6)
    result = listed.get("result") if isinstance(listed, dict) else None
    if result is None:
        result = {}
    sys.stdout.write(json.dumps(result, ensure_ascii=False) + "\n")
finally:
    stop()
PY'"##
        .to_owned()
}

fn cursor_usage_cmd() -> String {
    r##"/bin/sh -c 'python3 - <<'"'"'PY'"'"'
import json, os, sys, time, urllib.request
def dig_token(obj, depth=0):
    if depth > 5 or not isinstance(obj, dict):
        return ""
    for key in ("accessToken", "access_token", "token"):
        val = obj.get(key)
        if isinstance(val, str) and len(val) > 20:
            return val
    for val in obj.values():
        if isinstance(val, dict):
            found = dig_token(val, depth + 1)
            if found:
                return found
    return ""
def load_token():
    for key in ("CURSOR_ACCESS_TOKEN", "CURSOR_AUTH_TOKEN"):
        val = os.environ.get(key, "").strip()
        if len(val) > 20:
            return val
    for path in (os.path.expanduser("~/.cursor/auth.json"), os.path.expanduser("~/.config/cursor/auth.json")):
        try:
            with open(path, encoding="utf-8") as f:
                found = dig_token(json.load(f))
            if found:
                return found
        except Exception:
            continue
    return ""
def post(token, method):
    req = urllib.request.Request(
        "https://api2.cursor.sh/aiserver.v1.DashboardService/" + method,
        data=b"{}",
        headers={
            "Authorization": "Bearer " + token,
            "Content-Type": "application/json",
            "connect-protocol-version": "1",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=6) as resp:
        return json.loads(resp.read().decode("utf-8", "replace"))
def used(obj, *keys):
    if not isinstance(obj, dict):
        return None
    for key in keys:
        val = obj.get(key)
        if isinstance(val, bool) or val is None:
            continue
        if isinstance(val, (int, float)):
            num = float(val)
        elif isinstance(val, str):
            try:
                num = float(val)
            except Exception:
                continue
        else:
            continue
        if 0 < num <= 1:
            num *= 100.0
        if 0 <= num <= 100:
            return num
    return None
def reset_ms(obj):
    if not isinstance(obj, dict):
        return None
    for key in ("billingCycleEnd", "resetAt", "cycleEnd"):
        val = obj.get(key)
        if isinstance(val, (int, float)) and val > 1000000000000:
            return int(val)
        if isinstance(val, str) and val.isdigit() and len(val) >= 13:
            return int(val)
    return None
token = load_token()
summary = {}
if token:
    try:
        usage = post(token, "GetCurrentPeriodUsage")
        plan_usage = usage.get("planUsage") if isinstance(usage, dict) else None
        sources = [usage]
        if isinstance(plan_usage, dict):
            sources.append(plan_usage)
        for src in sources:
            if summary.get("included_used") is None:
                summary["included_used"] = used(src, "totalPercentUsed", "includedPercentUsed", "percentUsed")
            if summary.get("auto_used") is None:
                summary["auto_used"] = used(src, "autoPercentUsed")
            if summary.get("api_used") is None:
                summary["api_used"] = used(src, "apiPercentUsed")
            if summary.get("reset_ms") is None:
                summary["reset_ms"] = reset_ms(src)
    except Exception:
        pass
    try:
        info = post(token, "GetPlanInfo")
        name = ""
        if isinstance(info, dict):
            for key in ("planName", "displayName", "name", "plan"):
                val = info.get(key)
                if isinstance(val, str) and val.strip():
                    name = val.strip()
                    break
                if isinstance(val, dict):
                    nested = val.get("name") or val.get("displayName")
                    if isinstance(nested, str) and nested.strip():
                        name = nested.strip()
                        break
        if name:
            summary["plan"] = name[:48]
    except Exception:
        pass
ms = summary.get("reset_ms")
if isinstance(ms, int) and ms > 0:
    summary["reset_at"] = time.strftime("%m-%d %H:%M UTC", time.gmtime(ms / 1000))
summary.pop("reset_ms", None)
clean = {k: v for k, v in summary.items() if v is not None and v != ""}
sys.stdout.write(json.dumps(clean, ensure_ascii=False) + "\n")
PY'"##
        .to_owned()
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
        r#"/bin/sh -c '
cd {dir_q} 2>/dev/null || {{ printf "TK_NOT_REPO\n"; exit 0; }}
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
'"#
    );

    let out = exec_on_handle(handle, &script, Duration::from_secs(8)).await?;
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

/// Native `/resume` query: lists recent resumable conversations by harness (`agy` / `claude` / `codex`).
pub async fn list_history_sessions(
    handle: &Handle<ClientHandler>,
    agent_kind: &str,
    cwd: &str,
) -> Result<Vec<HistorySessionItem>, String> {
    let lower = crate::agents::Agent::identify(agent_kind)
        .and_then(|a| a.transcript_id())
        .unwrap_or_default();
    let script = if lower == "agy" {
        // Read Agy's native SQLite index `conversation_summaries.db` read-only.
        r#"/bin/sh -c '
db="$HOME/.gemini/antigravity-cli/conversation_summaries.db"
if [ -r "$db" ] && command -v python3 >/dev/null 2>&1; then
  python3 -c "
import json, os, sqlite3, urllib.parse
db = os.path.expanduser(\"~/.gemini/antigravity-cli/conversation_summaries.db\")
con = sqlite3.connect(f\"file:{db}?mode=ro\", uri=True, timeout=2.0)
cur = con.cursor()
rows = cur.execute(\"\"\"
  SELECT conversation_id, title, preview, step_count, last_modified_time, workspace_uris, status
  FROM conversation_summaries
  WHERE nesting_depth = 0 AND (killed = 0 OR killed IS NULL)
  ORDER BY last_modified_time DESC
  LIMIT 30
\"\"\").fetchall()
out = []
for cid, title, preview, steps, lmt, uris, status in rows:
    ws = \"\"
    try:
        arr = json.loads(uris or \"[]\")
        if arr and isinstance(arr[0], str):
            u = arr[0]
            ws = urllib.parse.unquote(u[7:]) if u.startswith(\"file://\") else u
    except Exception:
        pass
    out.append({
        \"id\": cid or \"\",
        \"title\": (title or preview or cid or \"\")[:120],
        \"cwd\": ws,
        \"updated_at\": str(lmt or \"\")[:19].replace(\"T\", \" \"),
        \"step_count\": int(steps or 0),
        \"status\": (status or \"\").replace(\"CASCADE_RUN_STATUS_\", \"\").lower(),
    })
print(json.dumps(out, ensure_ascii=False))
" 2>/dev/null
fi
'"#
        .to_owned()
    } else if lower == "claude" {
        let _ = cwd;
        r#"/bin/sh -c '
if command -v python3 >/dev/null 2>&1; then
  python3 -c "
import glob, json, os, time
base = os.path.expanduser(\"~/.claude/projects\")
files = glob.glob(os.path.join(base, \"*\", \"*.jsonl\"))
files.sort(key=lambda p: os.path.getmtime(p), reverse=True)
out = []
for fp in files[:25]:
    sid = os.path.splitext(os.path.basename(fp))[0]
    title = sid
    ws = \"\"
    steps = 0
    try:
        with open(fp, encoding=\"utf-8\", errors=\"ignore\") as f:
            for line in f:
                steps += 1
                if steps > 60 and title != sid and ws:
                    continue
                try:
                    d = json.loads(line)
                except Exception:
                    continue
                if not ws and isinstance(d.get(\"cwd\"), str):
                    ws = d[\"cwd\"]
                if title == sid and d.get(\"type\") == \"user\":
                    msg = d.get(\"message\", {})
                    c = msg.get(\"content\") if isinstance(msg, dict) else \"\"
                    if isinstance(c, str) and c.strip() and not c.strip().startswith(\"<\"):
                        title = c.strip().splitlines()[0][:100]
    except Exception:
        pass
    mt = time.strftime(\"%Y-%m-%d %H:%M\", time.localtime(os.path.getmtime(fp)))
    out.append({\"id\": sid, \"title\": title, \"cwd\": ws, \"updated_at\": mt, \"step_count\": steps, \"status\": \"idle\"})
print(json.dumps(out, ensure_ascii=False))
" 2>/dev/null
fi
'"#
        .to_owned()
    } else if lower == "codex" {
        r#"/bin/sh -c '
if command -v python3 >/dev/null 2>&1; then
  python3 -c "
import glob, json, os, time
base = os.path.expanduser(\"~/.codex/sessions\")
files = glob.glob(os.path.join(base, \"**\", \"*.jsonl\"), recursive=True)
files.sort(key=lambda p: os.path.getmtime(p), reverse=True)
out = []
for fp in files[:25]:
    sid = os.path.splitext(os.path.basename(fp))[0]
    title = sid
    ws = \"\"
    steps = 0
    try:
        with open(fp, encoding=\"utf-8\", errors=\"ignore\") as f:
            for line in f:
                steps += 1
                if steps > 80 and title != sid and ws:
                    continue
                try:
                    d = json.loads(line)
                except Exception:
                    continue
                p = d.get(\"payload\", {})
                if d.get(\"type\") == \"session_meta\" and isinstance(p, dict):
                    if p.get(\"id\"): sid = p[\"id\"]
                    if p.get(\"cwd\"): ws = p[\"cwd\"]
                if title == sid and d.get(\"type\") == \"event_msg\" and isinstance(p, dict) and p.get(\"type\") == \"user_message\":
                    m = (p.get(\"message\") or \"\").strip()
                    if m: title = m.splitlines()[0][:100]
    except Exception:
        pass
    mt = time.strftime(\"%Y-%m-%d %H:%M\", time.localtime(os.path.getmtime(fp)))
    out.append({\"id\": sid, \"title\": title, \"cwd\": ws, \"updated_at\": mt, \"step_count\": steps, \"status\": \"idle\"})
print(json.dumps(out, ensure_ascii=False))
" 2>/dev/null
fi
'"#
        .to_owned()
    } else if lower == "cursor" {
        let _ = cwd;
        r#"/bin/sh -c '
if command -v python3 >/dev/null 2>&1; then
  python3 -c "
import glob, json, os, re, time
base = os.path.expanduser(\"~/.cursor/projects\")
raw_files = glob.glob(os.path.join(base, \"*\", \"agent-transcripts\", \"*\", \"*.jsonl\")) + glob.glob(os.path.join(base, \"*\", \"agent-transcripts\", \"*.jsonl\"))
files = list(dict.fromkeys(raw_files))
files.sort(key=lambda p: os.path.getmtime(p), reverse=True)
def extract_title(t):
    m = re.search(r\"<user_query>(.*?)</user_query>\", t, re.S)
    body = m.group(1) if m else re.sub(r\"<(?:timestamp|message_address)>.*?</(?:timestamp|message_address)>\", \" \", t, flags=re.S)
    body = re.sub(r\"</?[a-zA-Z0-9_:-]+>\", \" \", body)
    s = \" \".join(body.strip().split())
    return s[:100]
out = []
for fp in files[:25]:
    sid = os.path.splitext(os.path.basename(fp))[0]
    title = sid
    steps = 0
    try:
        with open(fp, encoding=\"utf-8\", errors=\"ignore\") as f:
            for line in f:
                steps += 1
                if steps > 80 and title != sid:
                    continue
                try:
                    d = json.loads(line)
                except Exception:
                    continue
                if title == sid and d.get(\"role\") == \"user\":
                    msg = d.get(\"message\", {})
                    c = msg.get(\"content\") if isinstance(msg, dict) else \"\"
                    if isinstance(c, str):
                        cand = extract_title(c)
                        if cand: title = cand
                    elif isinstance(c, list):
                        for blk in c:
                            if isinstance(blk, dict) and blk.get(\"type\") == \"text\":
                                cand = extract_title(blk.get(\"text\") or \"\")
                                if cand:
                                    title = cand
                                    break
    except Exception:
        pass
    mt = time.strftime(\"%Y-%m-%d %H:%M\", time.localtime(os.path.getmtime(fp)))
    out.append({\"id\": sid, \"title\": title, \"cwd\": \"\", \"updated_at\": mt, \"step_count\": steps, \"status\": \"idle\"})
print(json.dumps(out, ensure_ascii=False))
" 2>/dev/null
fi
'"#
        .to_owned()
    } else {
        return Ok(Vec::new());
    };

    let raw = exec_on_handle(handle, &script, Duration::from_secs(6)).await?;
    Ok(parse_history_sessions_json(&raw))
}

pub fn parse_history_sessions_json(raw: &str) -> Vec<HistorySessionItem> {
    let Ok(val) = serde_json::from_str::<Value>(raw.trim()) else {
        return Vec::new();
    };
    let Some(arr) = val.as_array() else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|item| {
            let id = item.get("id").and_then(Value::as_str)?.trim().to_owned();
            if id.is_empty() {
                return None;
            }
            Some(HistorySessionItem {
                id,
                title: item
                    .get("title")
                    .and_then(Value::as_str)
                    .unwrap_or_default()
                    .trim()
                    .to_owned(),
                cwd: item
                    .get("cwd")
                    .and_then(Value::as_str)
                    .unwrap_or_default()
                    .trim()
                    .to_owned(),
                updated_at: item
                    .get("updated_at")
                    .and_then(Value::as_str)
                    .unwrap_or_default()
                    .trim()
                    .to_owned(),
                step_count: item.get("step_count").and_then(Value::as_u64).unwrap_or(0) as u32,
                status: item
                    .get("status")
                    .and_then(Value::as_str)
                    .unwrap_or_default()
                    .trim()
                    .to_owned(),
            })
        })
        .collect()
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
        .and_then(|a| a.transcript_id())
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
        (true, "config") => (
            "Agy 配置",
            "~/.gemini/antigravity-cli/settings.json",
            r#"/bin/sh -c 'cat "$HOME/.gemini/antigravity-cli/settings.json" 2>/dev/null || printf "{}\n"'"#,
            true,
            "json",
        ),
        (true, "changelog") => (
            "Agy 更新日志",
            "agy changelog",
            r#"/bin/sh -c 'PATH="$PATH:$HOME/.gemini/antigravity-cli/bin:$HOME/.local/bin:/usr/local/bin"; agy changelog 2>&1 | head -n 120'"#,
            false,
            "",
        ),
        (false, "config") if lower_agent == "claude" => (
            "Claude 配置",
            "~/.claude/settings.json",
            r#"/bin/sh -c 'python3 -c "
import json, os
p = os.path.expanduser(\"~/.claude/settings.json\")
d = json.load(open(p)) if os.path.exists(p) else {}
if isinstance(d.get(\"env\"), dict):
    d[\"env\"] = {k: (\"***\" if any(s in k.upper() for s in (\"TOKEN\",\"KEY\",\"SECRET\")) else v) for k, v in d[\"env\"].items()}
print(json.dumps(d, indent=2, ensure_ascii=False))
" 2>/dev/null || printf "{}\n"'"#,
            true,
            "json",
        ),
        (false, "config") if lower_agent == "codex" => (
            "Codex 配置",
            "~/.codex/config.toml",
            r##"/bin/sh -c 'sed -E "s/(token|key|secret)([[:space:]]*=[[:space:]]*).*/\1\2\"***\"/Ig" "$HOME/.codex/config.toml" 2>/dev/null || printf "(empty)\n"'"##,
            true,
            "toml",
        ),
        (false, "config") if lower_agent == "cursor" => (
            "Cursor 配置",
            "~/.cursor/cli-config.json",
            r#"/bin/sh -c 'python3 -c "
import json, os
p = os.path.expanduser(\"~/.cursor/cli-config.json\")
d = json.load(open(p)) if os.path.exists(p) else {}
def redact(obj):
    if isinstance(obj, dict):
        out = {}
        for k, v in obj.items():
            ku = str(k).upper()
            if k == \"authInfo\" or any(s in ku for s in (\"TOKEN\", \"KEY\", \"SECRET\", \"COOKIE\")):
                out[k] = \"***\"
            else:
                out[k] = redact(v)
        return out
    if isinstance(obj, list):
        return [redact(x) for x in obj]
    return obj
print(json.dumps(redact(d), indent=2, ensure_ascii=False))
" 2>/dev/null || printf "{}\n"'"#,
            true,
            "json",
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

    let raw = exec_on_handle(handle, cmd, Duration::from_secs(10)).await?;
    let cleaned = crate::herdr_client::strip_ansi(&raw).trim().to_owned();
    Ok(HarnessQueryResult {
        kind: lower_query,
        title: title.to_owned(),
        subtitle: subtitle.to_owned(),
        content: if cleaned.is_empty() {
            "（无输出）".to_owned()
        } else {
            truncate_bytes_utf8(&cleaned, 24_000)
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

        // Tab-separated ISO-8601 format emitted by Agy CLI 1.5.x
        let iso_sample = "Gemini Models\tWeekly Limit Remaining\t82%\t2026-12-20T05:14:19Z\nClaude and GPT models\tFive Hour Limit Remaining\t100%\t1970-01-01T00:00:00Z\n";
        let iso_quotas = parse_agy_usage_output(iso_sample);
        assert_eq!(iso_quotas.len(), 2);
        assert_eq!(iso_quotas[0].remaining_percent, 82);
        assert_eq!(iso_quotas[0].reset_at, "12-20 05:14 UTC");
        assert!(iso_quotas[1].reset_at.is_empty());

        assert_eq!(
            parse_agy_credits_output("Remaining credits\t42\nUpgrade\thttps://example.com\n"),
            "42"
        );
        assert_eq!(parse_agy_effort_output("Reasoning effort\nhigh\n"), "high");
        assert_eq!(
            parse_agy_effort_output("Reasoning effort\txhigh\n"),
            "xhigh"
        );
    }

    #[test]
    fn parses_git_diff_snapshot_and_history_json() {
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

        let history_raw = r#"[{"id":"uuid-1","title":"Termkite Fix","cwd":"/work","updated_at":"2026-12-14 07:22:30","step_count":42,"status":"idle"}]"#;
        let history = parse_history_sessions_json(history_raw);
        assert_eq!(history.len(), 1);
        assert_eq!(history[0].id, "uuid-1");
        assert_eq!(history[0].title, "Termkite Fix");
        assert_eq!(history[0].step_count, 42);
    }

    #[test]
    fn parses_agy_version_and_orchestrator_settings() {
        assert_eq!(parse_agy_version_output("1.5.13\n"), "1.5.13");
        assert_eq!(
            parse_agy_version_output("agy v1.5.30-rc.1\n"),
            "1.5.30-rc.1"
        );
        assert!(!agy_version_supports_orchestrator_roles("1.5.13"));
        assert!(agy_version_supports_orchestrator_roles("1.5.14"));
        assert!(agy_version_supports_orchestrator_roles("1.5.30"));
        assert!(agy_version_supports_orchestrator_roles("2.0.0"));
        assert!(!agy_version_supports_orchestrator_roles(""));

        let mut caps = AgentCapabilities::default();
        parse_agy_settings_json(
            r#"{
                "model": "Orchestrator (Neon)",
                "orchestrator": {
                    "planner": "claude-opus-5-5-high",
                    "executor": "gemini-4-hydrogen-medium"
                }
            }"#,
            &mut caps,
        );
        assert_eq!(caps.default_model, "Orchestrator (Neon)");
        assert_eq!(caps.orchestrator.planner, "claude-opus-5-5-high");
        assert_eq!(caps.orchestrator.executor, "gemini-4-hydrogen-medium");

        let mut obj_caps = AgentCapabilities::default();
        parse_agy_settings_json(
            r#"{
                "orchestrator": {
                    "planner": { "model": "gemini-4-neon", "effort": "xhigh" },
                    "executor": { "model": "gemini-4-hydrogen-low", "effort": "low" }
                }
            }"#,
            &mut obj_caps,
        );
        assert_eq!(obj_caps.orchestrator.planner, "gemini-4-neon-xhigh");
        assert_eq!(obj_caps.orchestrator.executor, "gemini-4-hydrogen-low");
    }

    #[test]
    fn validates_and_parses_agy_orchestrator_update() {
        assert!(build_update_agy_orchestrator_script(
            "claude-opus-5-5-high",
            "gemini-4-hydrogen-high"
        )
        .is_ok());
        assert!(
            build_update_agy_orchestrator_script("bad\nmodel", "gemini-4-hydrogen-high").is_err()
        );

        let parsed = parse_update_agy_orchestrator_output(
            "TK_OK\tclaude-opus-5-5-high\tgemini-4-hydrogen-medium\n",
        )
        .expect("should parse ok marker");
        assert_eq!(parsed.planner, "claude-opus-5-5-high");
        assert_eq!(parsed.executor, "gemini-4-hydrogen-medium");
        assert!(parsed.supports_role_config);

        assert!(
            parse_update_agy_orchestrator_output("settings.json root is not a JSON object")
                .is_err()
        );
    }

    #[test]
    fn parses_cursor_models_output_and_strips_zero_width_chars() {
        let sample = "Available models\n\nauto - Auto (default)\ngrok-4.7-low-fast - Grok 4.7 Low Fast\u{200b}\u{200b}\ncomposer-2.5 - Composer 2.5\n";
        let models = parse_cursor_models_output(sample);
        assert_eq!(models.len(), 3);
        assert_eq!(models[0].id, "auto");
        assert_eq!(models[0].label, "Auto (default)");
        assert_eq!(models[0].source, "cursor_cli");
        assert_eq!(models[1].id, "grok-4.7-low-fast");
        assert_eq!(models[1].label, "Grok 4.7 Low Fast");
        assert_eq!(models[2].id, "composer-2.5");
    }

    #[test]
    fn parses_cursor_cli_config_json() {
        let mut caps = AgentCapabilities::default();
        parse_cursor_cli_config_json(
            r#"{
                "approvalMode": "auto-review",
                "model": {
                    "modelId": "grok-4.7",
                    "displayName": "Grok 4.7 500K High Fast"
                }
            }"#,
            &mut caps,
        );
        assert_eq!(caps.default_model, "grok-4.7");
        assert_eq!(caps.default_permission_mode, "auto-review");

        let mut string_caps = AgentCapabilities::default();
        parse_cursor_cli_config_json(r#"{"model":"composer-2.5"}"#, &mut string_caps);
        assert_eq!(string_caps.default_model, "composer-2.5");
    }

    #[test]
    fn parses_cursor_acp_catalog_and_usage_without_parameter_noise() {
        let raw = r#"noise
{"models":[
  {"modelId":"grok-4.6","name":"Cursor Grok 4.6","parameters":[{"id":"effort","name":"Effort","values":["low","high"]}]},
  {"modelId":"composer-2.5","displayName":"Composer 2.5"},
  {"id":"auto","name":"Auto"}
]}"#;
        let models = parse_cursor_acp_models(raw);
        assert_eq!(models.len(), 3);
        assert_eq!(models[0].id, "grok-4.6");
        assert_eq!(models[0].label, "Cursor Grok 4.6");
        assert_eq!(models[0].source, "cursor_acp");
        assert_eq!(models[2].id, "auto");
        assert!(models
            .iter()
            .all(|m| m.id != "effort" && m.id != "low" && m.id != "high"));

        let quotas = parse_cursor_usage_summary(
            r#"{"plan":"Pro","included_used":16,"auto_used":17.2,"api_used":0,"reset_at":"12-19 00:00 UTC"}"#,
        );
        assert_eq!(quotas.len(), 3);
        assert_eq!(quotas[0].group, "Pro");
        assert_eq!(quotas[0].remaining_percent, 84);
        assert_eq!(quotas[0].reset_at, "12-19 00:00 UTC");
        assert_eq!(quotas[1].group, "Auto");
        assert_eq!(quotas[1].remaining_percent, 83);
        assert_eq!(quotas[2].remaining_percent, 100);
    }

    #[test]
    fn parses_parameterized_cursor_model_lines() {
        let models = parse_cursor_models_output(
            "grok-4.7[effort=high,fast=true] - Grok 4.7\nTip: use /model\n",
        );
        assert_eq!(models.len(), 1);
        assert_eq!(models[0].id, "grok-4.7[effort=high,fast=true]");
        assert_eq!(models[0].label, "Grok 4.7");
    }
}
