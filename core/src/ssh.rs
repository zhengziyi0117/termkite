use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use russh::client::{self, Handle};
use russh::keys::{decode_secret_key, HashAlg, PrivateKeyWithHashAlg};
use russh::{ChannelMsg, Disconnect};
use russh_sftp::client::SftpSession;
use serde::{Deserialize, Serialize};
use tokio::sync::{mpsc, watch};

use crate::agent_meta::{
    self, AgentCapabilities, GitDiffSnapshot, HarnessQueryResult, HistorySessionItem,
    OrchestratorConfig,
};
use crate::approval_bridge::{
    self, ApprovalBridgeStatus, ApprovalDecisionResult, PendingApproval,
};
use crate::daemon::{self, protocol::DaemonLiveCache};
use crate::herdr::{parse_probe_output, probe_script, HerdrProbeResult};
use crate::herdr_client::{self, HerdrDashboard, HerdrOutput};
use crate::sftp::{self, SftpDirListing, SftpFileContent, SftpWriteResult};
use crate::agents::{self, HerdrChatSnapshot, TranscriptCacheEntry};

const MAX_RAW_OUTPUT_BYTES: usize = 4 * 1024 * 1024;

pub(crate) fn push_bounded_bytes(buf: &mut VecDeque<u8>, data: &[u8], cap: usize) {
    if cap == 0 || data.is_empty() {
        return;
    }
    if data.len() >= cap {
        buf.clear();
        buf.extend(&data[data.len() - cap..]);
        return;
    }
    let needed = buf.len().saturating_add(data.len()).saturating_sub(cap);
    if needed > 0 {
        buf.drain(..needed);
    }
    buf.extend(data);
}

pub(crate) fn drain_bounded_bytes(buf: &mut VecDeque<u8>, max_bytes: usize) -> Vec<u8> {
    if buf.is_empty() || max_bytes == 0 {
        return Vec::new();
    }
    let count = buf.len().min(max_bytes);
    buf.drain(..count).collect()
}

#[derive(Debug, Deserialize)]
pub struct ConnectRequest {
    pub host: String,
    pub port: u16,
    pub username: String,
    /// "password" | "key"
    pub auth_mode: String,
    #[serde(default)]
    pub password: String,
    #[serde(default)]
    pub private_key: String,
    #[serde(default)]
    pub passphrase: String,
    #[serde(default = "default_rows")]
    pub rows: u16,
    #[serde(default = "default_cols")]
    pub cols: u16,
    #[serde(default)]
    pub initial_command: Option<String>,
    /// Previously trusted SHA-256 host key fingerprint (`SHA256:...`) for host:port.
    #[serde(default)]
    pub expected_host_key: Option<String>,
    /// Fingerprint explicitly approved by the user for this connection attempt (TOFU or key rotation).
    #[serde(default)]
    pub trusted_fingerprint: Option<String>,
}

fn default_rows() -> u16 {
    32
}

fn default_cols() -> u16 {
    80
}

#[derive(Debug, Clone, Serialize)]
pub struct SessionStatus {
    pub session_id: u64,
    /// "connected" | "closed"
    pub state: String,
    pub latency_ms: Option<u64>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ConnectResponse {
    pub session_id: u64,
    pub latency_ms: u64,
    pub herdr: HerdrProbeResult,
    pub host_key_fingerprint: String,
    pub host_key_type: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct HostKeyVerifyPayload {
    /// "unknown" | "mismatch"
    pub status: String,
    pub host: String,
    pub port: u16,
    pub key_type: String,
    pub fingerprint: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub expected_fingerprint: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum HostKeyDecision {
    Trusted,
    Unknown,
    Mismatch,
}

pub(crate) fn evaluate_host_key(
    expected_fingerprint: Option<&str>,
    approved_fingerprint: Option<&str>,
    actual_fingerprint: &str,
) -> HostKeyDecision {
    let expected = expected_fingerprint.map(str::trim).filter(|s| !s.is_empty());
    let approved = approved_fingerprint.map(str::trim).filter(|s| !s.is_empty());
    if approved == Some(actual_fingerprint) {
        return HostKeyDecision::Trusted;
    }
    match expected {
        Some(exp) if exp == actual_fingerprint => HostKeyDecision::Trusted,
        Some(_) => HostKeyDecision::Mismatch,
        None => HostKeyDecision::Unknown,
    }
}

#[derive(Default)]
struct HostKeyCheckState {
    host: String,
    port: u16,
    expected_fingerprint: Option<String>,
    approved_fingerprint: Option<String>,
    verified_fingerprint: Option<String>,
    verified_key_type: Option<String>,
    rejection: Option<HostKeyVerifyPayload>,
}

enum ShellControl {
    Input(Vec<u8>),
    Resize { rows: u16, cols: u16 },
    Close,
}

pub(crate) struct ClientHandler {
    host_key_state: Arc<Mutex<HostKeyCheckState>>,
}

impl client::Handler for ClientHandler {
    type Error = russh::Error;

    async fn check_server_key(
        &mut self,
        server_public_key: &russh::keys::PublicKeyOrCertificate,
    ) -> Result<bool, Self::Error> {
        let pub_key = server_public_key.public_key();
        let actual_fp = pub_key.fingerprint(HashAlg::Sha256).to_string();
        let key_type = pub_key.algorithm().as_str().to_owned();

        let mut st = self.host_key_state.lock();
        let decision = evaluate_host_key(
            st.expected_fingerprint.as_deref(),
            st.approved_fingerprint.as_deref(),
            &actual_fp,
        );
        match decision {
            HostKeyDecision::Trusted => {
                st.verified_fingerprint = Some(actual_fp);
                st.verified_key_type = Some(key_type);
                st.rejection = None;
                Ok(true)
            }
            HostKeyDecision::Unknown => {
                st.rejection = Some(HostKeyVerifyPayload {
                    status: "unknown".to_owned(),
                    host: st.host.clone(),
                    port: st.port,
                    key_type,
                    fingerprint: actual_fp,
                    expected_fingerprint: None,
                });
                Ok(false)
            }
            HostKeyDecision::Mismatch => {
                let expected = st.expected_fingerprint.clone();
                st.rejection = Some(HostKeyVerifyPayload {
                    status: "mismatch".to_owned(),
                    host: st.host.clone(),
                    port: st.port,
                    key_type,
                    fingerprint: actual_fp,
                    expected_fingerprint: expected,
                });
                Ok(false)
            }
        }
    }
}

struct ActiveSession {
    handle: Arc<Handle<ClientHandler>>,
    raw_output: Arc<Mutex<VecDeque<u8>>>,
    control_tx: mpsc::UnboundedSender<ShellControl>,
    status: Arc<Mutex<SessionStatus>>,
    herdr_probe: Mutex<HerdrProbeResult>,
    herdr_dashboard_cache: Mutex<Option<(Instant, HerdrDashboard)>>,
    session_title_cache: Mutex<HashMap<String, (Instant, herdr_client::SessionTitleMeta)>>,
    transcript_cache: Mutex<HashMap<String, TranscriptCacheEntry>>,
    reset_fences: Mutex<HashMap<String, agents::TranscriptResetFence>>,
    approval_bridge_installed: Mutex<Option<(Instant, bool)>>,
    sftp: tokio::sync::Mutex<Option<Arc<SftpSession>>>,
    daemon_live: Arc<Mutex<DaemonLiveCache>>,
    daemon_ensured: Arc<tokio::sync::Mutex<Option<Instant>>>,
    daemon_sub_cancel: Mutex<Option<watch::Sender<bool>>>,
}

pub struct SessionRegistry {
    next_id: AtomicU64,
    sessions: Mutex<HashMap<u64, Arc<ActiveSession>>>,
}

impl SessionRegistry {
    pub fn new() -> Self {
        Self {
            next_id: AtomicU64::new(1),
            sessions: Mutex::new(HashMap::new()),
        }
    }

    pub async fn connect(&self, req: ConnectRequest) -> Result<ConnectResponse, String> {
        let host = req.host.trim();
        let username = req.username.trim();
        if host.is_empty() {
            return Err("Host cannot be empty".to_owned());
        }
        if username.is_empty() {
            return Err("Username cannot be empty".to_owned());
        }
        let port = if req.port == 0 { 22 } else { req.port };

        let config = Arc::new(client::Config {
            inactivity_timeout: Some(Duration::from_secs(3600)),
            keepalive_interval: Some(Duration::from_secs(20)),
            keepalive_max: 3,
            ..Default::default()
        });

        let host_key_state = Arc::new(Mutex::new(HostKeyCheckState {
            host: host.to_owned(),
            port,
            expected_fingerprint: req.expected_host_key.clone(),
            approved_fingerprint: req.trusted_fingerprint.clone(),
            verified_fingerprint: None,
            verified_key_type: None,
            rejection: None,
        }));
        let handler = ClientHandler {
            host_key_state: host_key_state.clone(),
        };

        let started = Instant::now();
        let connect_attempt = tokio::time::timeout(
            Duration::from_secs(15),
            client::connect(config, (host, port), handler),
        )
        .await;

        let mut handle = match connect_attempt {
            Ok(Ok(h)) => h,
            Ok(Err(e)) => {
                if let Some(rejection) = host_key_state.lock().rejection.clone() {
                    if let Ok(payload) = serde_json::to_string(&rejection) {
                        return Err(format!("HOST_KEY_VERIFY:{payload}"));
                    }
                }
                return Err(format!("SSH connect failed: {e}"));
            }
            Err(_) => return Err(format!("Connection timed out to {host}:{port}")),
        };

        let (verified_fingerprint, verified_key_type) = {
            let st = host_key_state.lock();
            (
                st.verified_fingerprint.clone().unwrap_or_default(),
                st.verified_key_type.clone().unwrap_or_default(),
            )
        };

        let authenticated = if req.auth_mode == "key" {
            let passphrase = if req.passphrase.is_empty() {
                None
            } else {
                Some(req.passphrase.as_str())
            };
            let key = decode_secret_key(&req.private_key, passphrase)
                .map_err(|e| format!("Invalid SSH private key: {e}"))?;
            let hash_alg = handle
                .best_supported_rsa_hash()
                .await
                .ok()
                .flatten()
                .flatten()
                .or(Some(HashAlg::Sha256));
            let key_with_alg = PrivateKeyWithHashAlg::new(Arc::new(key), hash_alg);
            handle
                .authenticate_publickey(username, key_with_alg)
                .await
                .map_err(|e| format!("SSH key authentication failed: {e}"))?
                .success()
        } else {
            handle
                .authenticate_password(username, &req.password)
                .await
                .map_err(|e| format!("SSH password authentication failed: {e}"))?
                .success()
        };

        if !authenticated {
            return Err("Authentication rejected by server".to_owned());
        }

        let latency_ms = started.elapsed().as_millis() as u64;
        let handle = Arc::new(handle);

        // Open interactive PTY shell channel.
        let mut channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Failed to open SSH session channel: {e}"))?;

        let rows = req.rows.max(8);
        let cols = req.cols.max(20);
        channel
            .request_pty(false, "xterm-256color", u32::from(cols), u32::from(rows), 0, 0, &[])
            .await
            .map_err(|e| format!("Failed to request PTY: {e}"))?;
        channel
            .request_shell(false)
            .await
            .map_err(|e| format!("Failed to start login shell: {e}"))?;

        if let Some(cmd) = req.initial_command.as_deref().map(str::trim).filter(|c| !c.is_empty()) {
            let line = format!("{cmd}\n");
            let _ = channel.data(line.as_bytes()).await;
        }

        let session_id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let raw_output = Arc::new(Mutex::new(VecDeque::with_capacity(16 * 1024)));
        let status = Arc::new(Mutex::new(SessionStatus {
            session_id,
            state: "connected".to_owned(),
            latency_ms: Some(latency_ms),
            error: None,
        }));
        let (control_tx, mut control_rx) = mpsc::unbounded_channel::<ShellControl>();

        let raw_output_clone = raw_output.clone();
        let status_clone = status.clone();
        tokio::spawn(async move {
            let mut closed_reason: Option<String> = None;
            loop {
                tokio::select! {
                    msg = channel.wait() => {
                        match msg {
                            Some(ChannelMsg::Data { data }) => {
                                let mut out = raw_output_clone.lock();
                                push_bounded_bytes(&mut out, &data, MAX_RAW_OUTPUT_BYTES);
                            }
                            Some(ChannelMsg::ExtendedData { data, .. }) => {
                                let mut out = raw_output_clone.lock();
                                push_bounded_bytes(&mut out, &data, MAX_RAW_OUTPUT_BYTES);
                            }
                            Some(ChannelMsg::Eof) | Some(ChannelMsg::Close) | None => {
                                break;
                            }
                            Some(ChannelMsg::ExitStatus { exit_status }) => {
                                if exit_status != 0 {
                                    closed_reason = Some(format!("Shell exited with status {exit_status}"));
                                }
                            }
                            _ => {}
                        }
                    }
                    ctrl = control_rx.recv() => {
                        match ctrl {
                            Some(ShellControl::Input(bytes)) => {
                                if let Err(e) = channel.data(&bytes[..]).await {
                                    closed_reason = Some(format!("Write failed: {e}"));
                                    break;
                                }
                            }
                            Some(ShellControl::Resize { rows, cols }) => {
                                let _ = channel.window_change(u32::from(cols), u32::from(rows), 0, 0).await;
                            }
                            Some(ShellControl::Close) | None => {
                                let _ = channel.eof().await;
                                let _ = channel.close().await;
                                break;
                            }
                        }
                    }
                }
            }
            let mut st = status_clone.lock();
            st.state = "closed".to_owned();
            if st.error.is_none() {
                st.error = closed_reason;
            }
        });

        // Probe Herdr right away over a separate exec channel (non-fatal if probe fails).
        let herdr = match exec_on_handle(&handle, probe_script(), Duration::from_secs(6)).await {
            Ok(out) => parse_probe_output(&out),
            Err(_) => parse_probe_output(""),
        };

        let session = Arc::new(ActiveSession {
            handle: handle.clone(),
            raw_output,
            control_tx,
            status,
            herdr_probe: Mutex::new(herdr.clone()),
            herdr_dashboard_cache: Mutex::new(None),
            session_title_cache: Mutex::new(HashMap::new()),
            transcript_cache: Mutex::new(HashMap::new()),
            reset_fences: Mutex::new(HashMap::new()),
            approval_bridge_installed: Mutex::new(None),
            sftp: tokio::sync::Mutex::new(None),
            daemon_live: Arc::new(Mutex::new(DaemonLiveCache::default())),
            daemon_ensured: Arc::new(tokio::sync::Mutex::new(None)),
            daemon_sub_cancel: Mutex::new(None),
        });
        if herdr.backend == "daemon" {
            self.ensure_daemon_subscriber(&session);
        }
        self.sessions.lock().insert(session_id, session);

        Ok(ConnectResponse {
            session_id,
            latency_ms,
            herdr,
            host_key_fingerprint: verified_fingerprint,
            host_key_type: verified_key_type,
        })
    }

    pub fn send_input(&self, session_id: u64, bytes: Vec<u8>) -> Result<(), String> {
        let session = self.get(session_id)?;
        session
            .control_tx
            .send(ShellControl::Input(bytes))
            .map_err(|_| "Session closed".to_owned())
    }

    pub fn resize(&self, session_id: u64, rows: u16, cols: u16) -> Result<(), String> {
        let session = self.get(session_id)?;
        session
            .control_tx
            .send(ShellControl::Resize { rows, cols })
            .map_err(|_| "Session closed".to_owned())
    }

    pub fn drain_output(&self, session_id: u64, max_bytes: usize) -> Result<Vec<u8>, String> {
        let session = self.get(session_id)?;
        let mut out = session.raw_output.lock();
        Ok(drain_bounded_bytes(&mut out, max_bytes))
    }

    pub fn status(&self, session_id: u64) -> Option<SessionStatus> {
        self.sessions.lock().get(&session_id).map(|s| {
            let mut st = s.status.lock();
            if s.handle.is_closed() && st.state != "closed" {
                st.state = "closed".to_owned();
                if st.error.is_none() {
                    st.error = Some("SSH transport closed".to_owned());
                }
            }
            st.clone()
        })
    }

    fn ensure_daemon_subscriber(&self, session: &ActiveSession) {
        let mut guard = session.daemon_sub_cancel.lock();
        if guard.is_some() {
            return;
        }
        let (tx, rx) = watch::channel(false);
        *guard = Some(tx);
        daemon::spawn_event_subscriber(
            session.handle.clone(),
            session.daemon_live.clone(),
            session.daemon_ensured.clone(),
            rx,
        );
    }

    pub async fn probe_herdr(&self, session_id: u64) -> Result<HerdrProbeResult, String> {
        let session = self.get(session_id)?;
        let started = Instant::now();
        let out = exec_on_handle(&session.handle, probe_script(), Duration::from_secs(8)).await?;
        let rtt = started.elapsed().as_millis() as u64;
        session.status.lock().latency_ms = Some(rtt);
        let probe = parse_probe_output(&out);
        *session.herdr_probe.lock() = probe.clone();
        if probe.backend == "daemon" {
            self.ensure_daemon_subscriber(&session);
        }
        Ok(probe)
    }

    async fn enrich_session_titles(
        &self,
        session: &ActiveSession,
        items: &mut [herdr_client::HerdrItem],
    ) {
        const TITLE_HIT_TTL: Duration = Duration::from_secs(60);
        const TITLE_MISS_TTL: Duration = Duration::from_secs(8);

        let item_fenced: Vec<bool> = {
            let mut fences = session.reset_fences.lock();
            items
                .iter()
                .map(|item| {
                    let Some(fence) = fences.get(&item.id) else {
                        return false;
                    };
                    if agents::locator_key_for_item(item).as_deref()
                        == Some(fence.locator_key.as_str())
                    {
                        true
                    } else {
                        fences.remove(&item.id);
                        false
                    }
                })
                .collect()
        };

        let mut pending_queries: Vec<herdr_client::SessionTitleQuery> = Vec::new();
        let mut seen_keys = std::collections::HashSet::new();
        let item_queries: Vec<Option<herdr_client::SessionTitleQuery>> = items
            .iter()
            .zip(item_fenced.iter())
            .map(|(item, &fenced)| {
                if fenced {
                    None
                } else {
                    herdr_client::session_title_query_for_item(item)
                }
            })
            .collect();

        {
            let cache = session.session_title_cache.lock();
            for q in item_queries.iter().flatten() {
                let fresh = cache.get(&q.cache_key).is_some_and(|(ts, meta)| {
                    let ttl = if !meta.title.is_empty() || !meta.summary.is_empty() {
                        TITLE_HIT_TTL
                    } else {
                        TITLE_MISS_TTL
                    };
                    ts.elapsed() < ttl
                });
                if !fresh && seen_keys.insert(q.cache_key.clone()) {
                    pending_queries.push(q.clone());
                }
            }
        }

        if !pending_queries.is_empty() {
            let fetched =
                herdr_client::fetch_session_titles_batch(&session.handle, &pending_queries).await;
            let now = Instant::now();
            let mut cache = session.session_title_cache.lock();
            for q in &pending_queries {
                let meta = fetched.get(&q.cache_key).cloned().unwrap_or_default();
                cache.insert(q.cache_key.clone(), (now, meta));
            }
        }

        let cache = session.session_title_cache.lock();
        for ((item, q_opt), &fenced) in items
            .iter_mut()
            .zip(item_queries.iter())
            .zip(item_fenced.iter())
        {
            if fenced {
                item.summary.clear();
                continue;
            }
            if let Some(q) = q_opt {
                if let Some((_, meta)) = cache.get(&q.cache_key) {
                    herdr_client::apply_session_title_meta(item, meta);
                }
            }
        }
    }

    async fn poll_pending_approvals_if_installed(
        &self,
        session: &ActiveSession,
    ) -> Vec<PendingApproval> {
        const NEGATIVE_CACHE_TTL: Duration = Duration::from_secs(30);
        if let Some((ts, false)) = *session.approval_bridge_installed.lock() {
            if ts.elapsed() < NEGATIVE_CACHE_TTL {
                return Vec::new();
            }
        }
        match approval_bridge::refresh_lease_and_list_pending(&session.handle).await {
            Ok((installed, list)) => {
                *session.approval_bridge_installed.lock() = Some((Instant::now(), installed));
                list
            }
            Err(_) => Vec::new(),
        }
    }

    pub async fn herdr_dashboard(&self, session_id: u64) -> Result<HerdrDashboard, String> {
        let session = self.get(session_id)?;
        let mut probe = session.herdr_probe.lock().clone();
        if !probe.installed {
            if let Ok(out) =
                exec_on_handle(&session.handle, probe_script(), Duration::from_secs(6)).await
            {
                probe = parse_probe_output(&out);
                *session.herdr_probe.lock() = probe.clone();
            }
        }
        if probe.backend == "daemon" {
            self.ensure_daemon_subscriber(&session);
            let dash = daemon::fetch_dashboard(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
            )
            .await?;
            *session.herdr_dashboard_cache.lock() = Some((Instant::now(), dash.clone()));
            return Ok(dash);
        }
        let mut dash = herdr_client::fetch_dashboard(&session.handle, &probe).await?;
        self.enrich_session_titles(&session, &mut dash.items).await;
        let pending = self.poll_pending_approvals_if_installed(&session).await;
        if !pending.is_empty() {
            for item in &mut dash.items {
                let bound_sid = item
                    .labels
                    .get("herdr.transcript.value")
                    .or_else(|| item.labels.get("whip.transcript.value"))
                    .map(String::as_str)
                    .unwrap_or_default();
                if let Some(req) =
                    approval_bridge::match_pending_approval_for_target(&pending, &item.id, bound_sid)
                {
                    item.status = "waiting".to_owned();
                    item.status_message = format!("等待审批 · {}", req.tool_name);
                }
            }
        }
        *session.herdr_dashboard_cache.lock() = Some((Instant::now(), dash.clone()));
        Ok(dash)
    }

    pub async fn herdr_read_output(
        &self,
        session_id: u64,
        target_id: &str,
        lines: u32,
    ) -> Result<HerdrOutput, String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            return daemon::read_output(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                target_id,
            )
            .await;
        }
        herdr_client::read_output(&session.handle, &probe, target_id, lines).await
    }

    pub async fn herdr_send_input(
        &self,
        session_id: u64,
        target_id: &str,
        text: &str,
        submit: bool,
    ) -> Result<(), String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            return daemon::send_input(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                target_id,
                text,
                submit,
            )
            .await;
        }
        let trimmed = text.trim();
        let is_reset = submit && is_session_reset_command(trimmed);
        let (pre_reset_fence, old_title_key) = if is_reset {
            let dash_item = session.herdr_dashboard_cache.lock().as_ref().and_then(|(_, d)| {
                d.items.iter().find(|i| i.id == target_id).cloned()
            });
            let fence = session
                .transcript_cache
                .lock()
                .get(target_id)
                .map(|e| e.to_reset_fence())
                .or_else(|| dash_item.as_ref().and_then(agents::reset_fence_from_item));
            let title_key = dash_item
                .as_ref()
                .and_then(herdr_client::session_title_query_for_item)
                .map(|q| q.cache_key);
            (fence, title_key)
        } else {
            (None, None)
        };

        let res = herdr_client::send_input(&session.handle, &probe, target_id, text, submit).await;
        if res.is_ok() {
            if is_reset {
                *session.herdr_dashboard_cache.lock() = None;
                if let Some(key) = old_title_key {
                    session.session_title_cache.lock().remove(&key);
                }
                if let Some(fence) = pre_reset_fence {
                    session.reset_fences.lock().insert(target_id.to_owned(), fence);
                } else {
                    session.transcript_cache.lock().remove(target_id);
                }
            } else if should_invalidate_transcript_cache(trimmed) {
                session.transcript_cache.lock().remove(target_id);
            }
        }
        res
    }

    pub async fn herdr_send_keys(
        &self,
        session_id: u64,
        target_id: &str,
        keys: &[String],
    ) -> Result<(), String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            return daemon::send_keys(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                target_id,
                keys,
            )
            .await;
        }
        herdr_client::send_keys(&session.handle, &probe, target_id, keys).await
    }

    pub async fn herdr_run_item(
        &self,
        session_id: u64,
        name: &str,
        command: &str,
        cwd: &str,
    ) -> Result<String, String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            self.ensure_daemon_subscriber(&session);
            return daemon::create_session(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                name,
                command,
                cwd,
            )
            .await;
        }
        herdr_client::run_item(&session.handle, &probe, name, command, cwd).await
    }

    pub async fn herdr_kill_item(&self, session_id: u64, target_id: &str) -> Result<(), String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            let res = daemon::kill_item(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                target_id,
            )
            .await;
            if res.is_ok() {
                *session.herdr_dashboard_cache.lock() = None;
            }
            return res;
        }
        let res = herdr_client::kill_item(&session.handle, &probe, target_id).await;
        if res.is_ok() {
            session.transcript_cache.lock().remove(target_id);
            session.reset_fences.lock().remove(target_id);
            *session.herdr_dashboard_cache.lock() = None;
        }
        res
    }

    pub async fn herdr_chat_snapshot(
        &self,
        session_id: u64,
        target_id: &str,
    ) -> Result<HerdrChatSnapshot, String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            self.ensure_daemon_subscriber(&session);
            return daemon::fetch_chat_snapshot(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                target_id,
            )
            .await;
        }
        let current_fence = session.reset_fences.lock().get(target_id).cloned();
        // Reuse recent dashboard item (<= 4s) to avoid redundant full session.snapshot RPCs,
        // EXCEPT when a reset fence is active or a structured agent hasn't bound its `agent_session` yet —
        // always query fresh metadata so session rotation or first turn picks up immediately.
        let cached_item = if current_fence.is_some() {
            None
        } else {
            session.herdr_dashboard_cache.lock().as_ref().and_then(|(ts, dash)| {
                if ts.elapsed() <= Duration::from_secs(4) {
                    dash.items
                        .iter()
                        .find(|i| i.id == target_id)
                        .filter(|i| {
                            !agents::is_structured_transcript_agent(&i.agent_kind)
                                || i.labels.contains_key("herdr.transcript.value")
                                || i.labels.contains_key("whip.transcript.value")
                        })
                        .cloned()
                } else {
                    None
                }
            })
        };
        let cached_transcript = session.transcript_cache.lock().get(target_id).cloned();
        let (mut snapshot, updated_cache, updated_fence) = agents::fetch_chat_snapshot_cached(
            &session.handle,
            &probe,
            target_id,
            cached_item.clone(),
            cached_transcript,
            current_fence,
        )
        .await?;
        if let Some(entry) = updated_cache {
            session
                .transcript_cache
                .lock()
                .insert(target_id.to_owned(), entry);
        } else {
            session.transcript_cache.lock().remove(target_id);
        }
        let is_fenced = updated_fence.is_some();
        if let Some(fence) = updated_fence {
            session.reset_fences.lock().insert(target_id.to_owned(), fence);
        } else {
            session.reset_fences.lock().remove(target_id);
        }

        // Enrich open chat snapshot with exact bound session title/summary (TTL-cached).
        let live_query = if is_fenced {
            None
        } else {
            cached_item
                .as_ref()
                .filter(|_| snapshot.interactive_prompt.is_none())
                .and_then(herdr_client::session_title_query_for_item)
                .or_else(|| {
                    let sid = snapshot.context.session_id.trim();
                    if sid.is_empty() {
                        return None;
                    }
                    let agent = agents::Agent::identify(&snapshot.agent_kind)?.transcript_id()?;
                    let kind = if sid.contains('/') { "path" } else { "id" };
                    Some(herdr_client::SessionTitleQuery {
                        cache_key: format!("{agent}|{kind}|{sid}"),
                        agent: agent.to_owned(),
                        kind: kind.to_owned(),
                        value: sid.to_owned(),
                    })
                })
        };
        if let Some(q) = live_query {
            const TITLE_HIT_TTL: Duration = Duration::from_secs(60);
            const TITLE_MISS_TTL: Duration = Duration::from_secs(8);
            let cached_meta = {
                let cache = session.session_title_cache.lock();
                cache.get(&q.cache_key).and_then(|(ts, meta)| {
                    let ttl = if !meta.title.is_empty() || !meta.summary.is_empty() {
                        TITLE_HIT_TTL
                    } else {
                        TITLE_MISS_TTL
                    };
                    if ts.elapsed() < ttl {
                        Some(meta.clone())
                    } else {
                        None
                    }
                })
            };
            let meta = match cached_meta {
                Some(m) => m,
                None => {
                    let fetched = herdr_client::fetch_session_titles_batch(
                        &session.handle,
                        std::slice::from_ref(&q),
                    )
                    .await;
                    let m = fetched.get(&q.cache_key).cloned().unwrap_or_default();
                    session
                        .session_title_cache
                        .lock()
                        .insert(q.cache_key.clone(), (Instant::now(), m.clone()));
                    m
                }
            };
            let explicit = cached_item.as_ref().is_some_and(|i| i.has_explicit_title);
            if !explicit && !meta.title.is_empty() {
                snapshot.session_title = meta.title.clone();
                snapshot.session_summary = if !meta.summary.is_empty() && meta.summary != meta.title {
                    meta.summary
                } else {
                    String::new()
                };
            } else if explicit {
                if !meta.title.is_empty() && meta.title != snapshot.session_title {
                    snapshot.session_summary = meta.title;
                } else if !meta.summary.is_empty() && meta.summary != snapshot.session_title {
                    snapshot.session_summary = meta.summary;
                }
            }
        }

        let pending = self.poll_pending_approvals_if_installed(&session).await;
        if let Some(req) = approval_bridge::match_pending_approval_for_target(
            &pending,
            target_id,
            &snapshot.context.session_id,
        ) {
            snapshot.status = "waiting".to_owned();
            snapshot.status_message = format!("等待审批 · {}", req.tool_name);
            snapshot.interactive_prompt = None;
            snapshot.pending_approval = Some(req);
        }

        Ok(snapshot)
    }

    pub async fn herdr_agent_capabilities(
        &self,
        session_id: u64,
        agent_kind: &str,
        cwd: &str,
    ) -> Result<AgentCapabilities, String> {
        let session = self.get(session_id)?;
        agent_meta::discover_agent_capabilities(&session.handle, agent_kind, cwd).await
    }

    pub async fn herdr_set_agy_orchestrator(
        &self,
        session_id: u64,
        planner: &str,
        executor: &str,
    ) -> Result<OrchestratorConfig, String> {
        let session = self.get(session_id)?;
        agent_meta::update_agy_orchestrator_config(&session.handle, planner, executor).await
    }

    pub async fn herdr_git_diff(
        &self,
        session_id: u64,
        cwd: &str,
    ) -> Result<GitDiffSnapshot, String> {
        let session = self.get(session_id)?;
        agent_meta::fetch_git_diff(&session.handle, cwd).await
    }

    pub async fn herdr_list_history(
        &self,
        session_id: u64,
        agent_kind: &str,
        cwd: &str,
    ) -> Result<Vec<HistorySessionItem>, String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        if probe.backend == "daemon" {
            return daemon::list_history(&session.handle, &session.daemon_ensured, agent_kind, cwd)
                .await;
        }
        agent_meta::list_history_sessions(&session.handle, agent_kind, cwd).await
    }

    pub async fn herdr_harness_query(
        &self,
        session_id: u64,
        agent_kind: &str,
        query_kind: &str,
        cwd: &str,
    ) -> Result<HarnessQueryResult, String> {
        let session = self.get(session_id)?;
        agent_meta::run_harness_query(&session.handle, agent_kind, query_kind, cwd).await
    }

    pub async fn herdr_approval_bridge_status(
        &self,
        session_id: u64,
    ) -> Result<ApprovalBridgeStatus, String> {
        let session = self.get(session_id)?;
        let st = approval_bridge::get_bridge_status(&session.handle).await?;
        *session.approval_bridge_installed.lock() = Some((Instant::now(), st.script_installed));
        Ok(st)
    }

    pub async fn herdr_install_approval_bridge(
        &self,
        session_id: u64,
        harnesses: &[String],
    ) -> Result<ApprovalBridgeStatus, String> {
        let session = self.get(session_id)?;
        let st = approval_bridge::install_bridge(&session.handle, harnesses).await?;
        *session.approval_bridge_installed.lock() = Some((Instant::now(), st.script_installed));
        Ok(st)
    }

    pub async fn herdr_uninstall_approval_bridge(
        &self,
        session_id: u64,
        harnesses: &[String],
    ) -> Result<ApprovalBridgeStatus, String> {
        let session = self.get(session_id)?;
        let st = approval_bridge::uninstall_bridge(&session.handle, harnesses).await?;
        *session.approval_bridge_installed.lock() = Some((Instant::now(), st.script_installed));
        Ok(st)
    }

    pub async fn herdr_respond_approval(
        &self,
        session_id: u64,
        request_id: &str,
        decision: &str,
        message: &str,
    ) -> Result<ApprovalDecisionResult, String> {
        let session = self.get(session_id)?;
        let is_daemon = session.herdr_probe.lock().backend == "daemon"
            || daemon::is_daemon_request_id(request_id);
        if is_daemon {
            return daemon::respond_approval(
                &session.handle,
                &session.daemon_ensured,
                &session.daemon_live,
                request_id,
                decision,
                message,
            )
            .await;
        }
        approval_bridge::respond_approval(&session.handle, request_id, decision, message).await
    }

    async fn get_sftp(&self, session: &ActiveSession) -> Result<Arc<SftpSession>, String> {
        let mut guard = session.sftp.lock().await;
        if let Some(existing) = guard.as_ref() {
            return Ok(existing.clone());
        }
        let opened = sftp::open_sftp(&session.handle).await?;
        *guard = Some(opened.clone());
        Ok(opened)
    }

    async fn reset_sftp(&self, session: &ActiveSession) {
        *session.sftp.lock().await = None;
    }

    pub async fn sftp_list_dir(&self, session_id: u64, path: &str) -> Result<SftpDirListing, String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        match sftp::list_dir(&client, path).await {
            Ok(res) => Ok(res),
            Err(_) => {
                self.reset_sftp(&session).await;
                let fresh = self.get_sftp(&session).await?;
                sftp::list_dir(&fresh, path).await
            }
        }
    }

    pub async fn sftp_read_text(
        &self,
        session_id: u64,
        path: &str,
        max_bytes: usize,
    ) -> Result<SftpFileContent, String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::read_text(&client, path, max_bytes).await
    }

    pub async fn sftp_write_text(
        &self,
        session_id: u64,
        path: &str,
        content: &str,
        expected_mtime: Option<u64>,
        expected_size: Option<u64>,
    ) -> Result<SftpWriteResult, String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::write_text_safe(
            &session.handle,
            &client,
            path,
            content,
            expected_mtime,
            expected_size,
        )
        .await
    }

    pub async fn sftp_download_file(
        &self,
        session_id: u64,
        remote_path: &str,
        local_path: &str,
    ) -> Result<u64, String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::download_file(&client, remote_path, local_path).await
    }

    pub async fn sftp_upload_file(
        &self,
        session_id: u64,
        local_path: &str,
        remote_path: &str,
    ) -> Result<u64, String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::upload_file(&client, local_path, remote_path).await
    }

    pub async fn sftp_mkdir(&self, session_id: u64, path: &str) -> Result<(), String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::mkdir(&client, path).await
    }

    pub async fn sftp_rename(
        &self,
        session_id: u64,
        old_path: &str,
        new_path: &str,
    ) -> Result<(), String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::rename(&client, old_path, new_path).await
    }

    pub async fn sftp_delete(
        &self,
        session_id: u64,
        path: &str,
        is_dir: bool,
    ) -> Result<(), String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::delete(&client, path, is_dir).await
    }

    pub async fn ping(&self, session_id: u64) -> Result<u64, String> {
        let session = self.get(session_id)?;
        if session.handle.is_closed() {
            let mut st = session.status.lock();
            st.state = "closed".to_owned();
            if st.error.is_none() {
                st.error = Some("SSH transport closed".to_owned());
            }
            return Err("SSH transport closed".to_owned());
        }
        let started = Instant::now();
        match exec_on_handle(&session.handle, "true", Duration::from_secs(4)).await {
            Ok(_) => {
                let rtt = started.elapsed().as_millis() as u64;
                session.status.lock().latency_ms = Some(rtt);
                Ok(rtt)
            }
            Err(err) => {
                let lower = err.to_ascii_lowercase();
                if session.handle.is_closed()
                    || lower.contains("timed out")
                    || lower.contains("closed")
                    || lower.contains("disconnect")
                    || lower.contains("eof")
                    || lower.contains("channel")
                    || lower.contains("broken pipe")
                    || lower.contains("reset")
                {
                    let mut st = session.status.lock();
                    st.state = "closed".to_owned();
                    st.error = Some(err.clone());
                }
                Err(err)
            }
        }
    }

    pub async fn disconnect(&self, session_id: u64) {
        let session = self.sessions.lock().remove(&session_id);
        if let Some(session) = session {
            if let Some(tx) = session.daemon_sub_cancel.lock().take() {
                let _ = tx.send(true);
            }
            let _ = session.control_tx.send(ShellControl::Close);
            let _ = session
                .handle
                .disconnect(Disconnect::ByApplication, "User disconnected", "en")
                .await;
            session.status.lock().state = "closed".to_owned();
        }
    }

    fn get(&self, session_id: u64) -> Result<Arc<ActiveSession>, String> {
        self.sessions
            .lock()
            .get(&session_id)
            .cloned()
            .ok_or_else(|| format!("Unknown session {session_id}"))
    }
}

#[derive(Debug, Clone)]
pub(crate) struct ExecOutput {
    pub stdout: String,
    pub stderr: String,
    pub exit_code: Option<u32>,
}

#[derive(Default)]
struct ExecChannelAccumulator {
    stdout: Vec<u8>,
    stderr: Vec<u8>,
    exit_code: Option<u32>,
    eof_seen: bool,
}

impl ExecChannelAccumulator {
    /// Returns `true` when the channel is closed and reading should stop.
    fn push(&mut self, msg: ChannelMsg) -> bool {
        match msg {
            ChannelMsg::Data { data } => self.stdout.extend_from_slice(&data),
            ChannelMsg::ExtendedData { data, ext } if ext == 1 => {
                self.stderr.extend_from_slice(&data)
            }
            ChannelMsg::ExitStatus { exit_status } => self.exit_code = Some(exit_status),
            ChannelMsg::Eof => self.eof_seen = true,
            ChannelMsg::Close => return true,
            _ => {}
        }
        false
    }

    fn finish(self) -> ExecOutput {
        ExecOutput {
            stdout: String::from_utf8_lossy(&self.stdout).into_owned(),
            stderr: String::from_utf8_lossy(&self.stderr).into_owned(),
            exit_code: self.exit_code,
        }
    }
}

async fn read_exec_channel_output(
    channel: &mut russh::Channel<russh::client::Msg>,
) -> ExecOutput {
    let mut acc = ExecChannelAccumulator::default();
    loop {
        let next = if acc.eof_seen {
            // OpenSSH sends Eof before ExitStatus and Close; wait briefly past Eof so exit_code is captured.
            match tokio::time::timeout(Duration::from_millis(300), channel.wait()).await {
                Ok(msg) => msg,
                Err(_) => break,
            }
        } else {
            channel.wait().await
        };
        let Some(msg) = next else {
            break;
        };
        if acc.push(msg) {
            break;
        }
    }
    acc.finish()
}

pub(crate) async fn exec_on_handle_status(
    handle: &Handle<ClientHandler>,
    command: &str,
    timeout: Duration,
) -> Result<ExecOutput, String> {
    tokio::time::timeout(timeout, async {
        let mut channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Failed to open exec channel: {e}"))?;
        channel
            .exec(true, command)
            .await
            .map_err(|e| format!("Failed to exec command: {e}"))?;
        Ok(read_exec_channel_output(&mut channel).await)
    })
    .await
    .map_err(|_| "Remote command timed out".to_owned())?
}

pub(crate) async fn exec_on_handle_with_stdin(
    handle: &Handle<ClientHandler>,
    command: &str,
    stdin_bytes: &[u8],
    timeout: Duration,
) -> Result<ExecOutput, String> {
    tokio::time::timeout(timeout, async {
        let mut channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Failed to open exec channel: {e}"))?;
        channel
            .exec(true, command)
            .await
            .map_err(|e| format!("Failed to exec command: {e}"))?;
        if !stdin_bytes.is_empty() {
            for chunk in stdin_bytes.chunks(16 * 1024) {
                channel
                    .data(chunk)
                    .await
                    .map_err(|e| format!("Failed to write stdin: {e}"))?;
            }
        }
        channel
            .eof()
            .await
            .map_err(|e| format!("Failed to send stdin EOF: {e}"))?;
        Ok(read_exec_channel_output(&mut channel).await)
    })
    .await
    .map_err(|_| "Remote command timed out".to_owned())?
}

pub(crate) async fn exec_on_handle(
    handle: &Handle<ClientHandler>,
    command: &str,
    timeout: Duration,
) -> Result<String, String> {
    exec_on_handle_status(handle, command, timeout)
        .await
        .map(|o| o.stdout)
}

pub(crate) fn is_session_reset_command(trimmed: &str) -> bool {
    let Some(cmd) = trimmed.split_whitespace().next() else {
        return false;
    };
    cmd.eq_ignore_ascii_case("/new")
        || cmd.eq_ignore_ascii_case("/clear")
        || cmd.eq_ignore_ascii_case("/reset")
}

pub(crate) fn should_invalidate_transcript_cache(trimmed: &str) -> bool {
    if is_session_reset_command(trimmed) {
        return true;
    }
    let Some(cmd) = trimmed.split_whitespace().next() else {
        return false;
    };
    cmd.eq_ignore_ascii_case("/compact")
        || cmd.eq_ignore_ascii_case("/compress")
        || cmd.eq_ignore_ascii_case("/fast")
        || cmd.eq_ignore_ascii_case("/model")
        || cmd.eq_ignore_ascii_case("/effort")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn host_key_tofu_and_mismatch_decisions() {
        // First connection without expected or approved fingerprint -> Unknown (TOFU prompt)
        assert_eq!(
            evaluate_host_key(None, None, "SHA256:abc"),
            HostKeyDecision::Unknown
        );
        // First connection after user explicitly approves SHA256:abc -> Trusted
        assert_eq!(
            evaluate_host_key(None, Some("SHA256:abc"), "SHA256:abc"),
            HostKeyDecision::Trusted
        );
        // Reconnect with matching saved fingerprint -> Trusted
        assert_eq!(
            evaluate_host_key(Some("SHA256:abc"), None, "SHA256:abc"),
            HostKeyDecision::Trusted
        );
        // Reconnect when server key changed -> Mismatch (blocks before auth!)
        assert_eq!(
            evaluate_host_key(Some("SHA256:abc"), None, "SHA256:evil"),
            HostKeyDecision::Mismatch
        );
        // Reconnect after user explicitly re-verified new rotated key -> Trusted
        assert_eq!(
            evaluate_host_key(Some("SHA256:abc"), Some("SHA256:new"), "SHA256:new"),
            HostKeyDecision::Trusted
        );
        // Approving one fingerprint must not accept a different MITM fingerprint
        assert_eq!(
            evaluate_host_key(Some("SHA256:abc"), Some("SHA256:new"), "SHA256:evil"),
            HostKeyDecision::Mismatch
        );
    }

    #[test]
    fn bounded_raw_output_appends_drains_and_drops_oldest_on_overflow() {
        let mut buf = VecDeque::new();
        assert!(drain_bounded_bytes(&mut buf, 16).is_empty());

        push_bounded_bytes(&mut buf, b"hello ", 10);
        push_bounded_bytes(&mut buf, b"world!", 10);
        // Total 12 bytes with cap 10 -> keeps newest 10 bytes: "llo world!"
        assert_eq!(drain_bounded_bytes(&mut buf, 4), b"llo ");
        assert_eq!(drain_bounded_bytes(&mut buf, 16), b"world!");
        assert!(drain_bounded_bytes(&mut buf, 16).is_empty());

        // Single oversized chunk > cap keeps only tail cap bytes
        push_bounded_bytes(&mut buf, b"0123456789abcdef", 6);
        assert_eq!(drain_bounded_bytes(&mut buf, 16), b"abcdef");
    }

    #[test]
    fn reset_and_cache_invalidation_commands_match_with_or_without_args() {
        for reset_cmd in ["/new", "/NEW", "/new bug-bash", "/clear", "/clear prep", "/reset"] {
            assert!(is_session_reset_command(reset_cmd), "expected reset: {reset_cmd}");
            assert!(
                should_invalidate_transcript_cache(reset_cmd),
                "expected invalidation: {reset_cmd}"
            );
        }
        for other_invalidate in ["/compact", "/compact focus", "/compress", "/fast", "/fast on", "/model gpt-5.4", "/effort high"] {
            assert!(!is_session_reset_command(other_invalidate));
            assert!(should_invalidate_transcript_cache(other_invalidate));
        }
        for normal in ["/new-feature", "/clearing", "hello /new", "/plan fix bug", ""] {
            assert!(!is_session_reset_command(normal), "unexpected reset: {normal}");
            assert!(!should_invalidate_transcript_cache(normal), "unexpected invalidation: {normal}");
        }
    }

    #[test]
    fn exec_accumulator_captures_exit_status_after_eof() {
        let mut acc = ExecChannelAccumulator::default();
        assert!(!acc.push(ChannelMsg::Data {
            data: b"ok\n".as_slice().into(),
        }));
        assert!(!acc.push(ChannelMsg::Eof));
        assert!(!acc.push(ChannelMsg::ExitStatus { exit_status: 0 }));
        assert!(acc.push(ChannelMsg::Close));
        let out = acc.finish();
        assert_eq!(out.stdout, "ok\n");
        assert_eq!(out.exit_code, Some(0));

        let mut acc2 = ExecChannelAccumulator::default();
        assert!(!acc2.push(ChannelMsg::ExtendedData {
            data: b"boom\n".as_slice().into(),
            ext: 1,
        }));
        assert!(!acc2.push(ChannelMsg::Eof));
        assert!(!acc2.push(ChannelMsg::ExitStatus { exit_status: 2 }));
        assert!(acc2.push(ChannelMsg::Close));
        let out2 = acc2.finish();
        assert_eq!(out2.stderr, "boom\n");
        assert_eq!(out2.exit_code, Some(2));
    }
}
