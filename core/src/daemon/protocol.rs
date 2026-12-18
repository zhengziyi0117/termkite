use std::collections::{BTreeMap, HashMap, HashSet};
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
    pub text_truncated: bool,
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
    pub omitted_messages: u64,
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
            cache_revision: 0,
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
    pub instance_id: Option<String>,
    // Last consumed event, not the head announced before the replay.
    pub latest_seq: u64,
    attached_head_seq: u64,
    snapshot_revision: u64,
    pub snapshot_epoch: u64,
    replay_blocked: HashSet<String>,
    pub dashboard: Option<(Instant, AiDashboard)>,
    snapshots: HashMap<String, CachedChatSnapshot>,
    pub subscription_alive_at: Option<Instant>,
}

#[derive(Debug)]
struct CachedChatSnapshot {
    received: Instant,
    snapshot: AiChatSnapshot,
    from_rpc: bool,
    needs_refresh: bool,
}

impl DaemonLiveCache {
    pub fn apply_attached(&mut self, frame: DaemonAttachedFrame) {
        let now = Instant::now();
        self.subscription_alive_at = Some(now);
        if frame.reset_required
            || self
                .instance_id
                .as_ref()
                .zip(frame.instance_id.as_ref())
                .is_some_and(|(old, new)| old != new)
        {
            // Rust sent an authoritative baseline, not a replay for the old boot.
            self.latest_seq = frame.latest_seq;
            self.invalidate_all_snapshots();
            self.replay_blocked.clear();
        } else if frame.latest_seq < self.latest_seq {
            // A restarted daemon uses a new sequence space. An old --since cursor may
            // have suppressed this attachment's replay; allow its new live events.
            self.latest_seq = 0;
            self.invalidate_all_snapshots();
            self.replay_blocked.clear();
        }
        self.instance_id = frame.instance_id;
        self.attached_head_seq = frame.latest_seq;
        let items: Vec<AiItem> = frame.items.into_iter().map(AiItem::from).collect();
        self.snapshots
            .retain(|id, _| items.iter().any(|item| item.id == *id));
        self.replay_blocked
            .retain(|id| items.iter().any(|item| item.id == *id));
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
        let replay = ev.seq > 0 && ev.seq <= self.attached_head_seq;
        let now = Instant::now();
        self.subscription_alive_at = Some(now);
        if ev.seq > 0 {
            self.latest_seq = ev.seq;
        }

        if ev.kind == "session_closed" {
            if !replay {
                self.invalidate_snapshot(&ev.target_id);
                self.replay_blocked.remove(&ev.target_id);
                if let Some((ts, dash)) = self.dashboard.as_mut() {
                    dash.items.retain(|i| i.id != ev.target_id);
                    *ts = now;
                }
            }
            return true;
        }

        // The attached frame already contains the latest dashboard. Historical events
        // repair missing chat snapshots, but must not resurrect or roll back items.
        if let Some(item_dto) = ev.item.filter(|_| !replay) {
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
            if !tid.is_empty()
                && (ev.target_id.is_empty() || tid == ev.target_id)
                && (!replay
                    || self
                        .dashboard
                        .as_ref()
                        .is_some_and(|(_, dash)| dash.items.iter().any(|item| item.id == tid)))
            {
                let mut snapshot = AiChatSnapshot::from(snap_dto);
                snapshot.target_id = tid.clone();
                if replay {
                    if self.replay_blocked.contains(&tid) {
                        return true;
                    }
                    if let Some(current) = self.snapshots.get_mut(&tid).filter(|s| s.from_rpc) {
                        // A catch-up frame may predate an already displayed direct read.
                        // Ask the recovery path for a fresh view instead of flashing it.
                        current.needs_refresh = true;
                        return true;
                    }
                } else {
                    self.replay_blocked.remove(&tid);
                }
                self.stamp_snapshot(&mut snapshot);
                self.snapshots.insert(
                    tid,
                    CachedChatSnapshot {
                        received: now,
                        snapshot,
                        from_rpc: false,
                        needs_refresh: false,
                    },
                );
            }
        }

        true
    }

    pub fn fresh_snapshot(&self, target_id: &str, max_age: Duration) -> Option<AiChatSnapshot> {
        self.fresh_snapshot_after(target_id, max_age, 0)
    }

    pub fn fresh_snapshot_after(
        &self,
        target_id: &str,
        max_age: Duration,
        after_revision: u64,
    ) -> Option<AiChatSnapshot> {
        let alive = self
            .subscription_alive_at
            .is_some_and(|ts| ts.elapsed() <= max_age);
        if !alive {
            return None;
        }
        self.snapshots
            .get(target_id)
            .filter(|cached| {
                !cached.needs_refresh
                    && cached.received.elapsed() <= max_age
                    && cached.snapshot.cache_revision > after_revision
            })
            .map(|cached| cached.snapshot.clone())
    }

    fn stamp_snapshot(&mut self, snapshot: &mut AiChatSnapshot) {
        self.snapshot_revision += 1;
        snapshot.cache_revision = self.snapshot_revision;
    }

    pub fn invalidate_snapshot(&mut self, target_id: &str) {
        self.snapshot_epoch += 1;
        self.snapshots.remove(target_id);
        self.replay_blocked.insert(target_id.to_owned());
    }

    pub fn invalidate_all_snapshots(&mut self) {
        self.snapshot_epoch += 1;
        self.replay_blocked.extend(self.snapshots.keys().cloned());
        self.snapshots.clear();
    }

    pub fn complete_snapshot_rpc(
        &mut self,
        target_id: &str,
        started: Instant,
        started_epoch: u64,
        mut snapshot: AiChatSnapshot,
    ) -> Option<AiChatSnapshot> {
        // Don't roll back a live snapshot while the fallback SSH RPC is in flight.
        if let Some(fresh) = self
            .snapshots
            .get(target_id)
            .filter(|cached| cached.received >= started)
        {
            return (!fresh.needs_refresh).then(|| fresh.snapshot.clone());
        }
        if self.snapshot_epoch != started_epoch {
            return None;
        }
        self.stamp_snapshot(&mut snapshot);
        self.snapshots.insert(
            target_id.to_owned(),
            CachedChatSnapshot {
                received: Instant::now(),
                snapshot: snapshot.clone(),
                from_rpc: true,
                needs_refresh: false,
            },
        );
        Some(snapshot)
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
        let mut cache = DaemonLiveCache {
            latest_seq: 5,
            ..Default::default()
        };
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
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

    fn thought_event(seq: u64, id: &str, status: &str, thinking: &str) -> DaemonEventFrame {
        DaemonEventFrame {
            seq,
            kind: "session_update".to_owned(),
            target_id: id.to_owned(),
            item: Some(DaemonItemDto {
                id: id.to_owned(),
                is_agent: true,
                status: status.to_owned(),
                ..Default::default()
            }),
            snapshot: Some(DaemonSnapshotDto {
                target_id: id.to_owned(),
                status: status.to_owned(),
                messages: vec![DaemonMessageDto {
                    id: "assistant-fixture".to_owned(),
                    role: "assistant".to_owned(),
                    thinking: thinking.to_owned(),
                    ..Default::default()
                }],
                ..Default::default()
            }),
        }
    }

    #[test]
    fn attachment_replays_new_thought_without_rolling_back_dashboard() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(5, "agy-1", "working", "A"));
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 8,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                status: "done".to_owned(),
                ..Default::default()
            }],
        });

        assert_eq!(cache.latest_seq, 5);
        assert!(cache.apply_event(thought_event(6, "agy-1", "working", "AB")));
        assert!(cache.apply_event(thought_event(7, "closed-target", "working", "old")));
        assert!(cache.fresh_snapshot("closed-target", age).is_none());
        assert_eq!(cache.fresh_dashboard(age).unwrap().items[0].status, "done");
        assert!(cache.apply_event(thought_event(8, "agy-1", "done", "ABC")));
        assert!(!cache.apply_event(thought_event(8, "agy-1", "working", "stale")));
        assert_eq!(
            cache.fresh_snapshot("agy-1", age).unwrap().messages[0].thinking,
            "ABC"
        );
        assert_eq!(cache.latest_seq, 8);
        assert!(cache.apply_event(thought_event(9, "agy-1", "working", "next")));
        assert_eq!(
            cache.fresh_dashboard(age).unwrap().items[0].status,
            "working"
        );
    }

    #[test]
    fn attachment_discards_old_cache_if_daemon_sequence_restarts() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(123, "agy-1", "working", "old"));
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 1,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                ..Default::default()
            }],
        });

        assert_eq!(cache.latest_seq, 0);
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
        assert!(cache.apply_event(thought_event(2, "agy-1", "working", "new")));
        assert_eq!(
            cache.fresh_snapshot("agy-1", age).unwrap().messages[0].thinking,
            "new"
        );
    }

    #[test]
    fn local_peek_delivers_only_new_versions_of_the_requested_chat() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(1, "agy-1", "working", "A"));
        let first = cache.fresh_snapshot_after("agy-1", age, 0).unwrap();
        assert_eq!(first.messages[0].thinking, "A");
        cache.apply_event(thought_event(2, "other-conversation", "working", "other"));
        assert!(cache
            .fresh_snapshot_after("agy-1", age, first.cache_revision)
            .is_none());

        let fallback_started = Instant::now();
        cache.apply_event(thought_event(3, "agy-1", "working", "AB"));
        let latest = cache
            .fresh_snapshot_after("agy-1", age, first.cache_revision)
            .unwrap();
        let recovered = cache
            .complete_snapshot_rpc("agy-1", fallback_started, cache.snapshot_epoch, first)
            .unwrap();
        assert_eq!(recovered.cache_revision, latest.cache_revision);
        assert_eq!(recovered.messages[0].thinking, "AB");
        assert!(cache
            .fresh_snapshot_after("agy-1", age, latest.cache_revision)
            .is_none());
    }

    #[test]
    fn replay_never_replaces_an_already_visible_direct_read() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(1, "agy-1", "working", "A"));
        let old_request_started = Instant::now();
        let newer =
            AiChatSnapshot::from(thought_event(4, "agy-1", "done", "ABC").snapshot.unwrap());
        let actual = cache
            .complete_snapshot_rpc("agy-1", Instant::now(), cache.snapshot_epoch, newer.clone())
            .unwrap();
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 3,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                status: "done".to_owned(),
                ..Default::default()
            }],
        });
        cache.apply_event(thought_event(2, "agy-1", "working", "AB"));
        assert!(cache
            .fresh_snapshot_after("agy-1", age, actual.cache_revision)
            .is_none());
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
        let older =
            AiChatSnapshot::from(thought_event(2, "agy-1", "working", "AB").snapshot.unwrap());
        assert!(cache
            .complete_snapshot_rpc("agy-1", old_request_started, cache.snapshot_epoch, older)
            .is_none());
        let rechecked = cache
            .complete_snapshot_rpc("agy-1", Instant::now(), cache.snapshot_epoch, newer)
            .unwrap();
        assert_eq!(rechecked.messages[0].thinking, "ABC");
    }

    #[test]
    fn invalidation_rejects_in_flight_rpc_and_replay_until_new_live_state() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(1, "agy-1", "working", "old"));
        let started = Instant::now();
        let epoch = cache.snapshot_epoch;
        let old = cache.fresh_snapshot("agy-1", age).unwrap();
        cache.invalidate_snapshot("agy-1");
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 2,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                ..Default::default()
            }],
        });
        cache.apply_event(thought_event(2, "agy-1", "working", "old replay"));
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
        assert!(cache
            .complete_snapshot_rpc("agy-1", started, epoch, old)
            .is_none());
        cache.apply_event(thought_event(3, "agy-1", "working", "new"));
        assert_eq!(
            cache.fresh_snapshot("agy-1", age).unwrap().messages[0].thinking,
            "new"
        );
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
