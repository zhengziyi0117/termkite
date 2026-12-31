pub mod routes;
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
use crate::agents::{AiChatSnapshot, AiDashboard, ApprovalDecisionResult};
use crate::daemon::deployment::RemoteDaemon;
use crate::daemon::probe::AiProbeResult;
use crate::daemon::{self, protocol::DaemonLiveCache};
use crate::sftp::{self, SftpDirListing, SftpFileContent, SftpPreviewFile, SftpWriteResult};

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
    #[serde(default)]
    pub jump: Option<routes::JumpBinding>,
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
    #[serde(default)]
    pub account_terminal: Option<Vec<String>>,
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
    pub ai: AiProbeResult,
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
    let expected = expected_fingerprint
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let approved = approved_fingerprint
        .map(str::trim)
        .filter(|s| !s.is_empty());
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
    verified_fingerprint: String,
    route_depth: u8,
    forwards: Arc<routes::Forwards>,
    handle: Arc<Handle<ClientHandler>>,
    raw_output: Arc<Mutex<VecDeque<u8>>>,
    control_tx: mpsc::UnboundedSender<ShellControl>,
    status: Arc<Mutex<SessionStatus>>,
    ai_probe: Mutex<AiProbeResult>,
    sftp: tokio::sync::Mutex<Option<Arc<SftpSession>>>,
    daemon_live: Arc<Mutex<DaemonLiveCache>>,
    daemon_ensured: Arc<RemoteDaemon>,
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
        let (jump, route_depth) = self.jump_parent(req.jump.as_ref())?;
        // The destination handshake, fingerprint dialog and authentication are
        // identical in both cases. A rejected/missing hop is never retried directly.
        let connect_attempt = tokio::time::timeout(Duration::from_secs(15), async move {
            if let Some(hop) = jump {
                routes::through_hop(&hop.handle, host, port, config, handler).await
            } else {
                client::connect(config, (host, port), handler).await
            }
        })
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

        if verified_fingerprint.is_empty() {
            return Err("SSH server key was not verified".into());
        }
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
            .request_pty(
                false,
                "xterm-256color",
                u32::from(cols),
                u32::from(rows),
                0,
                0,
                &[],
            )
            .await
            .map_err(|e| format!("Failed to request PTY: {e}"))?;
        let account_daemon = if let Some(args) = &req.account_terminal {
            if req.initial_command.is_some()
                || req.trusted_fingerprint.is_some()
                || req.expected_host_key.as_deref() != Some(&verified_fingerprint)
            {
                return Err("Account terminal requires the original verified host".into());
            }
            let daemon = RemoteDaemon::detect(&handle).await;
            let command = daemon.account_terminal(args)?;
            daemon.verify(&handle, false).await?;
            channel
                .exec(true, command)
                .await
                .map_err(|e| format!("Failed to start account terminal: {e}"))?;
            Some(daemon)
        } else {
            channel
                .request_shell(false)
                .await
                .map_err(|e| format!("Failed to start login shell: {e}"))?;
            if let Some(cmd) = req
                .initial_command
                .as_deref()
                .map(str::trim)
                .filter(|c| !c.is_empty())
            {
                let line = format!("{cmd}\n");
                let _ = channel.data(line.as_bytes()).await;
            }
            None
        };

        let session_id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let raw_output = Arc::new(Mutex::new(VecDeque::with_capacity(16 * 1024)));
        let status = Arc::new(Mutex::new(SessionStatus {
            session_id,
            state: "connected".to_owned(),
            latency_ms: Some(latency_ms),
            error: None,
        }));
        let (control_tx, mut control_rx) = mpsc::unbounded_channel::<ShellControl>();

        let forwards = Arc::new(routes::Forwards::default());
        let teardown = forwards.clone();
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
            teardown.close();
            let mut st = status_clone.lock();
            st.state = "closed".to_owned();
            if st.error.is_none() {
                st.error = closed_reason;
            }
        });

        // Probe Ai right away over a separate exec channel (non-fatal if probe fails).
        let daemon_ensured = Arc::new(match account_daemon {
            Some(daemon) => daemon,
            None => RemoteDaemon::detect(&handle).await,
        });
        let ai = daemon_ensured.probe(&handle, false).await;
        let session = Arc::new(ActiveSession {
            verified_fingerprint: verified_fingerprint.clone(),
            route_depth,
            forwards,
            handle: handle.clone(),
            raw_output,
            control_tx,
            status,
            ai_probe: Mutex::new(ai.clone()),
            sftp: tokio::sync::Mutex::new(None),
            daemon_live: Arc::new(Mutex::new(DaemonLiveCache::default())),
            daemon_ensured,
            daemon_sub_cancel: Mutex::new(None),
        });
        if ai.installed {
            self.ensure_daemon_subscriber(&session);
        }
        self.sessions.lock().insert(session_id, session);

        Ok(ConnectResponse {
            session_id,
            latency_ms,
            ai,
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

    pub async fn probe_ai(&self, session_id: u64) -> Result<AiProbeResult, String> {
        let session = self.get(session_id)?;
        let started = Instant::now();
        let probe = session.daemon_ensured.probe(&session.handle, true).await;
        let rtt = started.elapsed().as_millis() as u64;
        session.status.lock().latency_ms = Some(rtt);
        *session.ai_probe.lock() = probe.clone();
        if probe.installed {
            self.ensure_daemon_subscriber(&session);
        }
        Ok(probe)
    }

    fn ai_session(&self, session_id: u64) -> Result<Arc<ActiveSession>, String> {
        let session = self.get(session_id)?;
        if !session.ai_probe.lock().installed {
            return Err("Rust AI 服务尚未就绪；在 AI 工作区刷新以部署或重新检测".into());
        }
        self.ensure_daemon_subscriber(&session);
        Ok(session)
    }

    pub async fn ai_accounts(
        &self,
        session_id: u64,
        params: serde_json::Value,
    ) -> Result<serde_json::Value, String> {
        let session = self.ai_session(session_id)?;
        daemon::daemon_rpc(
            &session.handle,
            &session.daemon_ensured,
            "daemon/aisw",
            params,
            Duration::from_secs(42),
        )
        .await
    }

    pub async fn discover_tailscale_peers(
        &self,
        session_id: u64,
    ) -> Result<serde_json::Value, String> {
        let session = self.get(session_id)?;
        daemon::daemon_rpc(
            &session.handle,
            &session.daemon_ensured,
            "daemon/discover_tailscale_peers",
            serde_json::json!({}),
            Duration::from_secs(8),
        )
        .await
    }

    pub async fn ai_dashboard(&self, session_id: u64) -> Result<AiDashboard, String> {
        let session = self.ai_session(session_id)?;
        daemon::fetch_dashboard(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
        )
        .await
    }

    pub async fn ai_send_input(
        &self,
        session_id: u64,
        target_id: &str,
        text: &str,
        images: &[String],
    ) -> Result<(), String> {
        let session = self.ai_session(session_id)?;
        daemon::send_input(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
            text,
            images,
        )
        .await
    }

    pub async fn ai_send_handoff(
        &self,
        session_id: u64,
        request: daemon::HandoffRequest,
    ) -> Result<(), String> {
        let session = self.ai_session(session_id)?;
        daemon::send_handoff(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            request,
        )
        .await
    }

    pub async fn ai_send_consult(
        &self,
        session_id: u64,
        request: daemon::ConsultRequest,
    ) -> Result<(), String> {
        let session = self.ai_session(session_id)?;
        daemon::send_consult(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            request,
        )
        .await
    }

    pub async fn ai_cancel_turn(&self, session_id: u64, target_id: &str) -> Result<(), String> {
        let session = self.ai_session(session_id)?;
        daemon::cancel_turn(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
        )
        .await
    }

    pub async fn ai_cancel_queued_prompt(
        &self,
        session_id: u64,
        target_id: &str,
        queued_id: &str,
    ) -> Result<daemon::protocol::CancelQueuedPromptResult, String> {
        let session = self.ai_session(session_id)?;
        daemon::cancel_queued_prompt(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
            queued_id,
        )
        .await
    }

    pub async fn ai_reload_session(
        &self,
        session_id: u64,
        target_id: &str,
        model: &str,
        permission_mode: &str,
    ) -> Result<daemon::protocol::ReloadSessionResult, String> {
        let session = self.ai_session(session_id)?;
        daemon::reload_session(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
            model,
            permission_mode,
        )
        .await
    }

    pub async fn create_ai_session(
        &self,
        session_id: u64,
        request: daemon::protocol::LaunchRequest,
    ) -> Result<crate::agents::AiItem, String> {
        let session = self.ai_session(session_id)?;
        daemon::create_session(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            request,
        )
        .await
    }

    pub async fn ai_kill_item(&self, session_id: u64, target_id: &str) -> Result<(), String> {
        let session = self.ai_session(session_id)?;
        daemon::kill_item(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
        )
        .await
    }

    pub async fn live_approval_review(
        &self,
        session_id: u64,
        target_id: &str,
    ) -> Result<AiChatSnapshot, String> {
        let session = self.ai_session(session_id)?;
        daemon::direct_chat_snapshot(&session.handle, &session.daemon_ensured, target_id).await
    }

    pub async fn ai_chat_snapshot(
        &self,
        session_id: u64,
        target_id: &str,
    ) -> Result<AiChatSnapshot, String> {
        let session = self.ai_session(session_id)?;
        daemon::fetch_chat_snapshot(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
        )
        .await
    }

    pub fn peek_ai_chat_snapshot(
        &self,
        session_id: u64,
        target_id: &str,
        after_revision: u64,
    ) -> Option<AiChatSnapshot> {
        let session = self.ai_session(session_id).ok()?;
        daemon::peek_chat_snapshot(&session.daemon_live, target_id, after_revision)
    }

    pub async fn ai_agent_capabilities(
        &self,
        session_id: u64,
        agent_kind: &str,
        cwd: &str,
    ) -> Result<AgentCapabilities, String> {
        let session = self.get(session_id)?;
        agent_meta::discover_agent_capabilities(&session.handle, agent_kind, cwd).await
    }

    pub async fn ai_set_agy_orchestrator(
        &self,
        session_id: u64,
        planner: &str,
        executor: &str,
    ) -> Result<OrchestratorConfig, String> {
        let session = self.get(session_id)?;
        agent_meta::update_agy_orchestrator_config(&session.handle, planner, executor).await
    }

    pub async fn ai_git_diff(&self, session_id: u64, cwd: &str) -> Result<GitDiffSnapshot, String> {
        let session = self.get(session_id)?;
        agent_meta::fetch_git_diff(&session.handle, cwd).await
    }

    pub async fn ai_list_history(
        &self,
        session_id: u64,
        agent_kind: &str,
        cwd: &str,
    ) -> Result<Vec<HistorySessionItem>, String> {
        let session = self.ai_session(session_id)?;
        daemon::list_history(&session.handle, &session.daemon_ensured, agent_kind, cwd).await
    }

    pub async fn ai_harness_query(
        &self,
        session_id: u64,
        agent_kind: &str,
        query_kind: &str,
        cwd: &str,
    ) -> Result<HarnessQueryResult, String> {
        let session = self.get(session_id)?;
        agent_meta::run_harness_query(&session.handle, agent_kind, query_kind, cwd).await
    }

    pub async fn ai_respond_approval(
        &self,
        session_id: u64,
        target_id: &str,
        request_id: &str,
        decision: &str,
        message: &str,
    ) -> Result<ApprovalDecisionResult, String> {
        let session = self.ai_session(session_id)?;
        daemon::respond_approval(
            &session.handle,
            &session.daemon_ensured,
            &session.daemon_live,
            target_id,
            request_id,
            decision,
            message,
        )
        .await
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

    pub(crate) async fn batch_sftp(&self, id: u64) -> Result<Arc<SftpSession>, String> {
        let session = self.get(id)?;
        self.get_sftp(&session).await
    }

    async fn reset_sftp(&self, session: &ActiveSession) {
        *session.sftp.lock().await = None;
    }

    pub async fn sftp_list_dir(
        &self,
        session_id: u64,
        path: &str,
    ) -> Result<SftpDirListing, String> {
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

    pub async fn sftp_download_preview(
        &self,
        session_id: u64,
        remote_path: &str,
        local_path: &str,
        max_bytes: u64,
    ) -> Result<SftpPreviewFile, String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::download_preview_file(&client, remote_path, local_path, max_bytes).await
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
            session.forwards.close();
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

async fn read_exec_channel_output(channel: &mut russh::Channel<russh::client::Msg>) -> ExecOutput {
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

pub fn shell_quote(value: &str) -> String {
    format!("'{}'", value.replace('\'', "'\"'\"'"))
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

#[cfg(test)]
#[path = "ssh_fixture.rs"]
mod ssh_fixture;
