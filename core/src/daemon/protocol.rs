use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

pub use super::live_cache::DaemonLiveCache;

use crate::agent_meta::HistorySessionItem;
use crate::agents::{
    AiChatSnapshot, AiConsult, AiDashboard, AiItem, BackgroundActivity, ChatContextInfo,
    ChatMessage, ChatToolCall, ModelChoice, PendingApproval, PendingQuestion, QueuedPrompt,
    SessionOption,
};

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonHealth {
    #[serde(default)]
    pub implementation: String,
    #[serde(default)]
    pub instance_id: String,
    #[serde(default)]
    pub version: u32,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonItemDto {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub summary: String,
    #[serde(default)]
    pub workspace: String,
    #[serde(default)]
    pub cwd: String,
    #[serde(default)]
    pub session_id: String,
    #[serde(default)]
    pub running_activities: u32,
    #[serde(default)]
    pub total_activities: u32,
    #[serde(default)]
    pub pid: Option<u32>,
    #[serde(default)]
    pub is_agent: bool,
    #[serde(default)]
    pub sleeping: bool,
    #[serde(default)]
    pub agent_kind: String,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub status_message: String,
    #[serde(default)]
    pub progress: Option<u8>,
    #[serde(default)]
    pub exit_code: Option<i32>,
    #[serde(default)]
    pub created_ms: u64,
    #[serde(default)]
    pub labels: BTreeMap<String, String>,
}

impl From<DaemonItemDto> for AiItem {
    fn from(d: DaemonItemDto) -> Self {
        Self {
            id: d.id,
            name: d.name,
            title: d.title,
            summary: d.summary,
            workspace: if d.workspace.is_empty() {
                "TermKite".to_owned()
            } else {
                d.workspace
            },
            cwd: d.cwd,
            session_id: d.session_id,
            running_activities: d.running_activities,
            total_activities: d.total_activities,
            pid: d.pid,
            is_agent: d.is_agent,
            sleeping: d.sleeping,
            agent_kind: d.agent_kind,
            status: if d.status.is_empty() {
                "idle".to_owned()
            } else {
                d.status
            },
            status_message: d.status_message,
            progress: d.progress,
            exit_code: d.exit_code,
            created_ms: d.created_ms,
            labels: d.labels,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonDashboardDto {
    #[serde(default)]
    pub version: String,
    #[serde(default)]
    pub running: bool,
    #[serde(default)]
    pub workspaces: Vec<String>,
    #[serde(default)]
    pub items: Vec<DaemonItemDto>,
    #[serde(default)]
    pub note: String,
}

impl From<DaemonDashboardDto> for AiDashboard {
    fn from(d: DaemonDashboardDto) -> Self {
        Self {
            version: d.version,
            running: d.running,
            workspaces: d.workspaces,
            items: d.items.into_iter().map(AiItem::from).collect(),
            note: d.note,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonToolCallDto {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub summary: String,
    #[serde(default)]
    pub input_detail: String,
    #[serde(default)]
    pub output_detail: String,
    #[serde(default)]
    pub status: String,
}

impl From<DaemonToolCallDto> for ChatToolCall {
    fn from(d: DaemonToolCallDto) -> Self {
        Self {
            name: d.name,
            summary: d.summary,
            input_detail: d.input_detail,
            output_detail: d.output_detail,
            status: d.status,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonMessageDto {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub role: String,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub thinking: String,
    #[serde(default)]
    pub tools: Vec<DaemonToolCallDto>,
    #[serde(default)]
    pub text_truncated: bool,
    #[serde(default)]
    pub handoff_blocked: bool,
    #[serde(default)]
    pub thinking_truncated: bool,
    #[serde(default)]
    pub tools_truncated: bool,
    #[serde(default)]
    pub input_tokens: u64,
    #[serde(default)]
    pub cache_read_tokens: u64,
    #[serde(default)]
    pub output_tokens: u64,
    #[serde(default)]
    pub duration_ms: u64,
    #[serde(default)]
    pub tokens_per_second: f32,
}

impl From<DaemonMessageDto> for ChatMessage {
    fn from(d: DaemonMessageDto) -> Self {
        Self {
            id: d.id,
            role: if d.role.is_empty() {
                "assistant".to_owned()
            } else {
                d.role
            },
            text: d.text,
            thinking: d.thinking,
            tools: d.tools.into_iter().map(ChatToolCall::from).collect(),
            text_truncated: d.text_truncated,
            handoff_blocked: d.handoff_blocked,
            thinking_truncated: d.thinking_truncated,
            tools_truncated: d.tools_truncated,
            input_tokens: d.input_tokens,
            cache_read_tokens: d.cache_read_tokens,
            output_tokens: d.output_tokens,
            duration_ms: d.duration_ms,
            tokens_per_second: d.tokens_per_second,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonContextDto {
    #[serde(default)]
    pub model: String,
    #[serde(default)]
    pub reasoning_effort: Option<String>,
    #[serde(default)]
    pub service_tier: Option<String>,
    #[serde(default)]
    pub session_id: String,
    #[serde(default)]
    pub agent_version: String,
    #[serde(default)]
    pub cwd: String,
    #[serde(default)]
    pub context_tokens: u64,
    #[serde(default)]
    pub context_window: u64,
    #[serde(default = "default_neg_one")]
    pub context_percent: i32,
    #[serde(default)]
    pub output_tokens: u64,
    #[serde(default)]
    pub total_input_tokens: u64,
    #[serde(default)]
    pub cache_read_tokens: u64,
    #[serde(default)]
    pub avg_tokens_per_second: f32,
    #[serde(default)]
    pub last_tokens_per_second: f32,
    #[serde(default)]
    pub total_cost_usd: f64,
    #[serde(default)]
    pub turn_count: u32,
    #[serde(default)]
    pub permission_mode: String,
    #[serde(default)]
    pub available_models: Vec<String>,
    #[serde(default)]
    pub model_label: String,
    #[serde(default)]
    pub fast_mode: bool,
    #[serde(default)]
    pub model_choices: Vec<ModelChoice>,
    #[serde(default)]
    pub supported_controls: Vec<String>,
    #[serde(default)]
    pub session_options: Vec<SessionOption>,
}

fn default_neg_one() -> i32 {
    -1
}

impl From<DaemonContextDto> for ChatContextInfo {
    fn from(d: DaemonContextDto) -> Self {
        Self {
            model: d.model,
            reasoning_effort: d.reasoning_effort,
            service_tier: d.service_tier,
            session_id: d.session_id,
            agent_version: d.agent_version,
            cwd: d.cwd,
            context_tokens: d.context_tokens,
            context_window: d.context_window,
            context_percent: d.context_percent,
            output_tokens: d.output_tokens,
            total_input_tokens: d.total_input_tokens,
            cache_read_tokens: d.cache_read_tokens,
            avg_tokens_per_second: d.avg_tokens_per_second,
            last_tokens_per_second: d.last_tokens_per_second,
            total_cost_usd: d.total_cost_usd,
            turn_count: d.turn_count,
            permission_mode: d.permission_mode,
            available_models: d.available_models,
            model_label: d.model_label,
            fast_mode: d.fast_mode,
            model_choices: d.model_choices,
            supported_controls: d.supported_controls,
            session_options: d.session_options,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonActivityDto {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub subtitle: String,
    #[serde(default)]
    pub log_path: String,
    #[serde(default)]
    pub output_preview: String,
    #[serde(default)]
    pub updated_at: String,
}

impl From<DaemonActivityDto> for BackgroundActivity {
    fn from(d: DaemonActivityDto) -> Self {
        Self {
            id: d.id,
            kind: d.kind,
            title: d.title,
            status: d.status,
            subtitle: d.subtitle,
            log_path: d.log_path,
            output_preview: d.output_preview,
            updated_at: d.updated_at,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonQueuedPromptDto {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub created_ms: u64,
}

impl From<DaemonQueuedPromptDto> for QueuedPrompt {
    fn from(d: DaemonQueuedPromptDto) -> Self {
        Self {
            id: d.id,
            text: d.text,
            created_ms: d.created_ms,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct CancelQueuedPromptResult {
    #[serde(default)]
    pub removed: bool,
    #[serde(default)]
    pub text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ReloadSessionResult {
    #[serde(default)]
    pub reloaded: bool,
    #[serde(default)]
    pub session_id: String,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonSnapshotDto {
    #[serde(default)]
    pub target_id: String,
    #[serde(default)]
    pub sleeping: bool,
    #[serde(default)]
    pub can_consult: bool,
    #[serde(default)]
    pub consult: Option<AiConsult>,
    #[serde(default)]
    pub source: String,
    #[serde(default)]
    pub agent_kind: String,
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub status_message: String,
    #[serde(default)]
    pub session_title: String,
    #[serde(default)]
    pub session_summary: String,
    #[serde(default)]
    pub messages: Vec<DaemonMessageDto>,
    #[serde(default)]
    pub omitted_messages: u64,
    #[serde(default)]
    pub context: DaemonContextDto,
    #[serde(default)]
    pub pending_approval: Option<PendingApproval>,
    #[serde(default)]
    pub pending_question: Option<PendingQuestion>,
    #[serde(default)]
    pub activities: Vec<DaemonActivityDto>,
    #[serde(default)]
    pub queued_prompts: Vec<DaemonQueuedPromptDto>,
}

impl From<DaemonSnapshotDto> for AiChatSnapshot {
    fn from(d: DaemonSnapshotDto) -> Self {
        Self {
            target_id: d.target_id,
            cache_revision: 0,
            sleeping: d.sleeping,
            can_consult: d.can_consult,
            consult: d.consult,
            source: d.source,
            agent_kind: d.agent_kind,
            status: if d.status.is_empty() {
                "idle".to_owned()
            } else {
                d.status
            },
            status_message: d.status_message,
            session_title: d.session_title,
            session_summary: d.session_summary,
            messages: d.messages.into_iter().map(ChatMessage::from).collect(),
            omitted_messages: d.omitted_messages,
            context: ChatContextInfo::from(d.context),
            pending_question: d.pending_question,
            pending_approval: d.pending_approval,
            activities: d
                .activities
                .into_iter()
                .map(BackgroundActivity::from)
                .collect(),
            queued_prompts: d
                .queued_prompts
                .into_iter()
                .map(QueuedPrompt::from)
                .collect(),
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonHistoryItemDto {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub cwd: String,
    #[serde(default)]
    pub updated_at: String,
    #[serde(default)]
    pub step_count: u32,
    #[serde(default)]
    pub status: String,
}

impl From<DaemonHistoryItemDto> for HistorySessionItem {
    fn from(d: DaemonHistoryItemDto) -> Self {
        Self {
            id: d.id,
            title: d.title,
            cwd: d.cwd,
            updated_at: d.updated_at,
            step_count: d.step_count,
            status: d.status,
        }
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonHistoryListDto {
    #[serde(default)]
    pub sessions: Vec<DaemonHistoryItemDto>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonAttachedFrame {
    #[serde(default)]
    pub instance_id: Option<String>,
    #[serde(default)]
    pub reset_required: bool,
    #[serde(default)]
    pub latest_seq: u64,
    #[serde(default)]
    pub items: Vec<DaemonItemDto>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonTextDeltaDto {
    #[serde(default)]
    pub msg_id: String,
    #[serde(default)]
    pub field: String,
    #[serde(default)]
    pub offset: Option<usize>,
    #[serde(default)]
    pub chunk: String,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonEventFrame {
    #[serde(default)]
    pub seq: u64,
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub target_id: String,
    #[serde(default)]
    pub item: Option<DaemonItemDto>,
    #[serde(default)]
    pub snapshot: Option<DaemonSnapshotDto>,
    #[serde(default)]
    pub delta: Option<DaemonTextDeltaDto>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonRpcEnvelope<T> {
    pub result: Option<T>,
    pub error: Option<DaemonRpcError>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonRpcError {
    #[serde(default)]
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(deny_unknown_fields)]
pub struct LaunchRequest {
    pub harness: String,
    pub permission_mode: String,
    pub cwd: String,
    pub resume_session_id: String,
    pub continue_last: bool,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub model: String,
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub session_options: BTreeMap<String, String>,
}

impl LaunchRequest {
    pub fn validate(&self) -> Result<(), String> {
        let harness = self.harness.as_str();
        let is_native = matches!(harness, "agy" | "claude" | "codex" | "cursor");
        let is_acp_provider = crate::agents::Agent::is_acp_provider(harness);
        if !is_native && !is_acp_provider {
            return Err("不支持该 AI 客户端".into());
        }
        if self.continue_last && !self.resume_session_id.trim().is_empty() {
            return Err("不能同时指定续接上次会话和 Session ID".into());
        }
        let mode = self.permission_mode.as_str();
        if mode != mode.trim()
            || mode.len() > 256
            || mode.chars().any(char::is_control)
            || mode.starts_with('-')
        {
            return Err("无效的权限模式".into());
        }
        match harness {
            "claude" if !matches!(mode, "" | "default") => {
                return Err("Claude 暂不支持在启动时切换该权限模式".into());
            }
            "codex" if !matches!(mode, "" | "default" | "plan" | "read-only") => {
                return Err("Codex 不支持在启动时使用该权限模式".into());
            }
            _ if is_acp_provider && mode.eq_ignore_ascii_case("yolo") => {
                return Err("通用 ACP 客户端不支持启动危险模式".into());
            }
            _ => {}
        }
        if !self.model.is_empty()
            && (self.model != self.model.trim()
                || self.model.len() > 256
                || self.model.chars().any(char::is_control)
                || self.model.starts_with('-'))
        {
            return Err("无效的模型 ID".into());
        }
        if self.session_options.len() > 16 {
            return Err("会话选项数量超出上限".into());
        }
        if !self.session_options.is_empty() && matches!(harness, "claude" | "codex") {
            return Err("当前客户端不支持启动时传递会话选项".into());
        }
        for (k, v) in &self.session_options {
            if k.is_empty()
                || k.len() > 256
                || k.chars().any(|c| c.is_whitespace() || c.is_control())
                || k.eq_ignore_ascii_case("model")
                || k.eq_ignore_ascii_case("mode")
                || v.is_empty()
                || v.len() > 256
                || v != v.trim()
                || v.chars().any(char::is_control)
            {
                return Err("无效的会话选项".into());
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn history_loss_survives_host_to_jni_and_only_marks_reported_fields() {
        let raw = serde_json::json!({"omitted_messages":u64::MAX, "messages":[
            {"id":"t:9", "text":"开🪁", "text_truncated":true, "tools_truncated":true},
            {"id":"t:10", "thinking":"设想🌍", "thinking_truncated":true}, {"id":"t:11"}
        ]});
        let value = serde_json::to_value(AiChatSnapshot::from(
            serde_json::from_value::<DaemonSnapshotDto>(raw).unwrap(),
        ))
        .unwrap();
        assert_eq!(value["omitted_messages"].as_u64(), Some(u64::MAX));
        let rows = value["messages"].as_array().unwrap();
        assert_eq!(rows[0]["id"], "t:9");
        assert_eq!(rows[0]["text"], "开🪁");
        assert_eq!(rows[1]["thinking"], "设想🌍");
        for (row, flags) in rows
            .iter()
            .zip([[true, false, true], [false, true, false], [false; 3]])
        {
            for (k, f) in ["text_truncated", "thinking_truncated", "tools_truncated"]
                .iter()
                .zip(flags)
            {
                assert_eq!(row[k].as_bool(), Some(f));
            }
        }
        assert_eq!(
            AiChatSnapshot::from(DaemonSnapshotDto::default()).omitted_messages,
            0
        );
    }

    #[test]
    fn launch_request_preserves_opaque_ids() {
        let raw = r#"{"harness":"codex","cwd":"/work space","permission_mode":"plan",
            "resume_session_id":"abc --yolo","continue_last":false}"#;
        let launch: LaunchRequest = serde_json::from_str(raw).unwrap();
        assert_eq!(launch.permission_mode, "plan");
        assert_eq!(launch.resume_session_id, "abc --yolo");
        assert_eq!(launch.cwd, "/work space");
        assert!(launch.validate().is_ok());
        let encoded = serde_json::to_value(&launch).unwrap();
        assert!(encoded.get("model").is_none());
        assert!(encoded.get("session_options").is_none());
    }

    #[test]
    fn launch_request_validates_acp_options_and_yolo_boundaries() {
        let raw = r#"{"harness":"agy","cwd":"/work","permission_mode":"accept-edits",
            "resume_session_id":"","continue_last":false,
            "model":"Gemini Neon (High)","session_options":{"thought_level":"Extra High"}}"#;
        let req: LaunchRequest = serde_json::from_str(raw).unwrap();
        assert!(req.validate().is_ok());
        let encoded = serde_json::to_value(&req).unwrap();
        assert_eq!(encoded["model"], "Gemini Neon (High)");
        assert_eq!(encoded["session_options"]["thought_level"], "Extra High");

        for ok in [
            r#"{"harness":"agy","cwd":"~","permission_mode":"yolo","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"cursor","cwd":"~","permission_mode":"yolo","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"acp:custom","cwd":"~","permission_mode":"Review_Only","resume_session_id":"","continue_last":false}"#,
        ] {
            assert!(
                serde_json::from_str::<LaunchRequest>(ok)
                    .unwrap()
                    .validate()
                    .is_ok(),
                "{ok}"
            );
        }

        for bad in [
            r#"{"harness":"acp:custom","cwd":"~","permission_mode":"yolo","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"acp:custom","cwd":"~","permission_mode":"YOLO","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"codex","cwd":"~","permission_mode":"yolo","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"claude","cwd":"~","permission_mode":"plan","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"agy","cwd":"~","permission_mode":"--flag","resume_session_id":"","continue_last":false}"#,
            r#"{"harness":"agy","cwd":"~","permission_mode":"default","resume_session_id":"","continue_last":false,"model":"--bad"}"#,
            r#"{"harness":"agy","cwd":"~","permission_mode":"default","resume_session_id":"","continue_last":false,"session_options":{"mode":"yolo"}}"#,
            r#"{"harness":"agy","cwd":"~","permission_mode":"default","resume_session_id":"","continue_last":false,"session_options":{"bad key":"v"}}"#,
        ] {
            let parsed: LaunchRequest = serde_json::from_str(bad).unwrap();
            assert!(parsed.validate().is_err(), "{bad}");
        }
    }

    #[test]
    fn launch_rejects_command_strings_and_unknown_modes() {
        let raw = r#"{"harness":"agy","cwd":"~","permission_mode":"always",
            "resume_session_id":"","continue_last":false}"#;
        let parsed: LaunchRequest = serde_json::from_str(raw).unwrap();
        assert_eq!(parsed.permission_mode, "always");
        assert!(parsed.validate().is_ok()); // opaque ACP mode IDs are validated against advertised choices on the daemon
        let bad_ctrl = r#"{"harness":"agy","cwd":"~","permission_mode":"bad\nmode",
            "resume_session_id":"","continue_last":false}"#;
        assert!(serde_json::from_str::<LaunchRequest>(bad_ctrl)
            .unwrap()
            .validate()
            .is_err());
        assert!(serde_json::from_str::<LaunchRequest>(r#"{"command":"agy --yolo"}"#).is_err());
    }

    #[test]
    fn snapshot_and_dashboard_tolerate_missing_and_unknown_fields() {
        let raw_snap = r#"{
            "target_id": "agy-1",
            "unknown_top": 123,
            "messages": [{"role": "assistant", "text": "ok", "extra": true}],
            "context": {"model": "gemini-4", "unknown_ctx": "x"}
        }"#;
        let snap_dto: DaemonSnapshotDto = serde_json::from_str(raw_snap).unwrap();
        let snap = AiChatSnapshot::from(snap_dto);
        assert_eq!(snap.target_id, "agy-1");
        assert!(snap.source.is_empty());
        assert_eq!(snap.status, "idle");
        assert_eq!(snap.messages.len(), 1);
        assert_eq!(snap.context.model, "gemini-4");
        assert_eq!(snap.context.context_percent, -1);
        assert!(snap.pending_question.is_none());
        assert!(!snap.sleeping && !snap.can_consult && snap.consult.is_none());

        let raw_q_snap = r#"{
            "target_id": "agy-1",
            "status": "waiting",
            "pending_question": {
                "request_id": "acp:q:agy-1:c1",
                "harness": "agy",
                "title": "请回答以下问题",
                "questions": [
                    {
                        "id": "q1",
                        "question": "Pick one",
                        "options": [{"label": "Opt A", "recommended": true}, {"label": "Opt B"}],
                        "multi_select": false,
                        "allow_other": true
                    },
                    {
                        "id": "q2",
                        "header": "Features",
                        "question": "Pick many",
                        "options": [{"label": "F1"}, {"label": "F2"}],
                        "multi_select": true,
                        "allow_other": true
                    }
                ]
            }
        }"#;
        let q_dto: DaemonSnapshotDto = serde_json::from_str(raw_q_snap).unwrap();
        let q_snap = AiChatSnapshot::from(q_dto);
        let pq = q_snap
            .pending_question
            .expect("pending_question should decode");
        assert_eq!(pq.request_id, "acp:q:agy-1:c1");
        assert_eq!(pq.questions.len(), 2);
        assert!(pq.questions[0].options[0].recommended);
        assert!(pq.questions[1].multi_select);

        let raw_dash = r#"{"running": true, "items": [{"id": "agy-1", "is_agent": true}]}"#;
        let dash_dto: DaemonDashboardDto = serde_json::from_str(raw_dash).unwrap();
        let dash = AiDashboard::from(dash_dto);
        assert!(dash.running);
        assert_eq!(dash.items[0].workspace, "TermKite");
        assert_eq!(dash.items[0].status, "idle");
        assert_eq!(dash.items[0].session_id, "");
        assert!(snap.queued_prompts.is_empty());

        let raw_with_queue = r#"{
            "running": true,
            "items": [{"id": "agy-2", "session_id": "native-2", "is_agent": true}]
        }"#;
        let dash2 =
            AiDashboard::from(serde_json::from_str::<DaemonDashboardDto>(raw_with_queue).unwrap());
        assert_eq!(dash2.items[0].session_id, "native-2");

        let snap_q = AiChatSnapshot::from(
            serde_json::from_str::<DaemonSnapshotDto>(
                r#"{"target_id":"agy-2","queued_prompts":[{"id":"q:1","text":"next","created_ms":42}]}"#,
            )
            .unwrap(),
        );
        assert_eq!(snap_q.queued_prompts.len(), 1);
        assert_eq!(snap_q.queued_prompts[0].id, "q:1");
        assert_eq!(snap_q.queued_prompts[0].text, "next");
        assert_eq!(snap_q.queued_prompts[0].created_ms, 42);

        let cancel_res: CancelQueuedPromptResult =
            serde_json::from_str(r#"{"removed":true}"#).unwrap();
        assert!(cancel_res.removed);
        assert_eq!(cancel_res.text, "");

        let raw_meta = r#"{
            "running": true,
            "items": [{"id": "agy-3", "running_activities": 2, "total_activities": 5}]
        }"#;
        let dash3 =
            AiDashboard::from(serde_json::from_str::<DaemonDashboardDto>(raw_meta).unwrap());
        assert_eq!(dash3.items[0].running_activities, 2);
        assert_eq!(dash3.items[0].total_activities, 5);

        let snap_ver = AiChatSnapshot::from(
            serde_json::from_str::<DaemonSnapshotDto>(
                r#"{"target_id":"agy-3","context":{"agent_version":"1.6.0"}}"#,
            )
            .unwrap(),
        );
        assert_eq!(snap_ver.context.agent_version, "1.6.0");

        let reload_res: ReloadSessionResult =
            serde_json::from_str(r#"{"reloaded":true,"session_id":"sess-9"}"#).unwrap();
        assert!(reload_res.reloaded);
        assert_eq!(reload_res.session_id, "sess-9");
    }
}

#[cfg(test)]
mod negotiated_controls {
    use super::*;

    #[test]
    fn missing_capabilities_remain_unknown_and_advertised_controls_reach_android() {
        let empty: DaemonContextDto = serde_json::from_str("{}").unwrap();
        assert!(ChatContextInfo::from(empty).supported_controls.is_empty());
        let dto = serde_json::from_value::<DaemonContextDto>(serde_json::json!({
            "supported_controls": ["model", "history"]
        }))
        .unwrap();
        let outgoing = serde_json::to_value(ChatContextInfo::from(dto)).unwrap();
        assert_eq!(
            outgoing["supported_controls"],
            serde_json::json!(["model", "history"])
        );
    }
}
