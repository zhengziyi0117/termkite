use std::collections::{BTreeMap, HashMap};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};

use crate::agent_meta::HistorySessionItem;
use crate::agents::{
    AiChatSnapshot, AiDashboard, AiItem, BackgroundActivity, ChatContextInfo, ChatMessage,
    ChatToolCall, ModelChoice, PendingApproval, PendingQuestion, SessionOption,
};

#[derive(Debug, Clone, Deserialize, Default)]
pub struct DaemonHealth {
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
    pub pid: Option<u32>,
    #[serde(default)]
    pub is_agent: bool,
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
            pid: d.pid,
            is_agent: d.is_agent,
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
pub struct DaemonSnapshotDto {
    #[serde(default)]
    pub target_id: String,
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
    pub context: DaemonContextDto,
    #[serde(default)]
    pub pending_approval: Option<PendingApproval>,
    #[serde(default)]
    pub pending_question: Option<PendingQuestion>,
    #[serde(default)]
    pub activities: Vec<DaemonActivityDto>,
}

impl From<DaemonSnapshotDto> for AiChatSnapshot {
    fn from(d: DaemonSnapshotDto) -> Self {
        Self {
            target_id: d.target_id,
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
            context: ChatContextInfo::from(d.context),
            pending_question: d.pending_question,
            pending_approval: d.pending_approval,
            activities: d
                .activities
                .into_iter()
                .map(BackgroundActivity::from)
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
    pub latest_seq: u64,
    #[serde(default)]
    pub items: Vec<DaemonItemDto>,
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
    pub permission_mode: PermissionMode,
    pub cwd: String,
    pub resume_session_id: String,
    pub continue_last: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum PermissionMode {
    Default,
    Plan,
    Auto,
    Yolo,
    Ask,
}

#[derive(Debug, Default)]
pub struct DaemonLiveCache {
    pub latest_seq: u64,
    pub dashboard: Option<(Instant, AiDashboard)>,
    pub snapshots: HashMap<String, (Instant, AiChatSnapshot)>,
    pub subscription_alive_at: Option<Instant>,
}

impl DaemonLiveCache {
    pub fn apply_attached(&mut self, frame: DaemonAttachedFrame) {
        let now = Instant::now();
        self.subscription_alive_at = Some(now);
        self.latest_seq = self.latest_seq.max(frame.latest_seq);
        let items: Vec<AiItem> = frame.items.into_iter().map(AiItem::from).collect();
        let workspaces = if items.is_empty() {
            Vec::new()
        } else {
            vec!["TermKite".to_owned()]
        };
        self.dashboard = Some((
            now,
            AiDashboard {
                version: format!("daemon-{}", super::DAEMON_VERSION),
                running: true,
                workspaces,
                items,
                note: String::new(),
            },
        ));
    }

    pub fn apply_event(&mut self, ev: DaemonEventFrame) -> bool {
        if ev.seq > 0 && ev.seq <= self.latest_seq {
            return false;
        }
        let now = Instant::now();
        self.subscription_alive_at = Some(now);
        if ev.seq > 0 {
            self.latest_seq = ev.seq;
        }

        if ev.kind == "session_closed" {
            self.snapshots.remove(&ev.target_id);
            if let Some((ts, dash)) = self.dashboard.as_mut() {
                dash.items.retain(|i| i.id != ev.target_id);
                *ts = now;
            }
            return true;
        }

        if let Some(item_dto) = ev.item {
            let item = AiItem::from(item_dto);
            let dash_entry = self.dashboard.get_or_insert_with(|| {
                (
                    now,
                    AiDashboard {
                        version: format!("daemon-{}", super::DAEMON_VERSION),
                        running: true,
                        workspaces: vec!["TermKite".to_owned()],
                        items: Vec::new(),
                        note: String::new(),
                    },
                )
            });
            dash_entry.0 = now;
            if let Some(existing) = dash_entry.1.items.iter_mut().find(|i| i.id == item.id) {
                *existing = item;
            } else {
                dash_entry.1.items.insert(0, item);
            }
            if dash_entry.1.workspaces.is_empty() {
                dash_entry.1.workspaces.push("TermKite".to_owned());
            }
        }

        if let Some(snap_dto) = ev.snapshot {
            let tid = if snap_dto.target_id.is_empty() {
                ev.target_id.clone()
            } else {
                snap_dto.target_id.clone()
            };
            if !tid.is_empty() {
                self.snapshots
                    .insert(tid, (now, AiChatSnapshot::from(snap_dto)));
            }
        }

        true
    }

    pub fn fresh_snapshot(&self, target_id: &str, max_age: Duration) -> Option<AiChatSnapshot> {
        let alive = self
            .subscription_alive_at
            .is_some_and(|ts| ts.elapsed() <= max_age);
        if !alive {
            return None;
        }
        self.snapshots
            .get(target_id)
            .filter(|(ts, _)| ts.elapsed() <= max_age)
            .map(|(_, s)| s.clone())
    }

    pub fn fresh_dashboard(&self, max_age: Duration) -> Option<AiDashboard> {
        let alive = self
            .subscription_alive_at
            .is_some_and(|ts| ts.elapsed() <= max_age);
        if !alive {
            return None;
        }
        self.dashboard
            .as_ref()
            .filter(|(ts, _)| ts.elapsed() <= max_age)
            .map(|(_, d)| d.clone())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn launch_request_preserves_opaque_ids() {
        let raw = r#"{"harness":"codex","cwd":"/work space","permission_mode":"plan",
            "resume_session_id":"abc --yolo","continue_last":false}"#;
        let launch: LaunchRequest = serde_json::from_str(raw).unwrap();
        assert_eq!(launch.permission_mode, PermissionMode::Plan);
        assert_eq!(launch.resume_session_id, "abc --yolo");
        assert_eq!(launch.cwd, "/work space");
    }

    #[test]
    fn launch_rejects_command_strings_and_unknown_modes() {
        let raw = r#"{"harness":"agy","cwd":"~","permission_mode":"always",
            "resume_session_id":"","continue_last":false}"#;
        assert!(serde_json::from_str::<LaunchRequest>(raw).is_err());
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
    }

    #[test]
    fn live_cache_enforces_monotonic_seq_and_close_eviction() {
        let mut cache = DaemonLiveCache::default();
        cache.apply_attached(DaemonAttachedFrame {
            latest_seq: 5,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                is_agent: true,
                status: "working".to_owned(),
                ..Default::default()
            }],
        });
        assert_eq!(cache.latest_seq, 5);
        assert_eq!(
            cache
                .fresh_dashboard(Duration::from_secs(5))
                .unwrap()
                .items
                .len(),
            1
        );

        // Stale seq <= 5 must be ignored
        assert!(!cache.apply_event(DaemonEventFrame {
            seq: 5,
            kind: "session_update".to_owned(),
            target_id: "agy-1".to_owned(),
            ..Default::default()
        }));

        // Newer seq = 6 updates snapshot & item
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 6,
            kind: "turn_completed".to_owned(),
            target_id: "agy-1".to_owned(),
            item: Some(DaemonItemDto {
                id: "agy-1".to_owned(),
                is_agent: true,
                status: "done".to_owned(),
                ..Default::default()
            }),
            snapshot: Some(DaemonSnapshotDto {
                target_id: "agy-1".to_owned(),
                status: "done".to_owned(),
                ..Default::default()
            }),
        }));
        assert_eq!(cache.latest_seq, 6);
        assert_eq!(
            cache
                .fresh_snapshot("agy-1", Duration::from_secs(5))
                .unwrap()
                .status,
            "done"
        );

        // Close removes snapshot & item
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 7,
            kind: "session_closed".to_owned(),
            target_id: "agy-1".to_owned(),
            ..Default::default()
        }));
        assert!(cache
            .fresh_snapshot("agy-1", Duration::from_secs(5))
            .is_none());
        assert!(cache
            .fresh_dashboard(Duration::from_secs(5))
            .unwrap()
            .items
            .is_empty());
    }
}
