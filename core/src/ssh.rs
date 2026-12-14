use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use russh::client::{self, Handle};
use russh::keys::{decode_secret_key, HashAlg, PrivateKeyWithHashAlg};
use russh::{ChannelMsg, Disconnect};
use russh_sftp::client::SftpSession;
use serde::{Deserialize, Serialize};
use tokio::sync::mpsc;

use crate::agent_meta::{self, AgentCapabilities};
use crate::herdr::{parse_probe_output, probe_script, HerdrProbeResult};
use crate::herdr_client::{self, HerdrDashboard, HerdrOutput};
use crate::sftp::{self, SftpDirListing, SftpFileContent};
use crate::terminal::{TerminalEmulator, TerminalSnapshot};
use crate::transcript::{self, HerdrChatSnapshot};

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
}

enum ShellControl {
    Input(Vec<u8>),
    Resize { rows: u16, cols: u16 },
    Close,
}

pub(crate) struct ClientHandler;

impl client::Handler for ClientHandler {
    type Error = russh::Error;

    async fn check_server_key(
        &mut self,
        _server_public_key: &russh::keys::PublicKeyOrCertificate,
    ) -> Result<bool, Self::Error> {
        Ok(true)
    }
}

struct ActiveSession {
    handle: Arc<Handle<ClientHandler>>,
    emulator: Arc<Mutex<TerminalEmulator>>,
    control_tx: mpsc::UnboundedSender<ShellControl>,
    status: Arc<Mutex<SessionStatus>>,
    herdr_probe: Mutex<HerdrProbeResult>,
    sftp: tokio::sync::Mutex<Option<Arc<SftpSession>>>,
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

        let started = Instant::now();
        let mut handle = tokio::time::timeout(
            Duration::from_secs(15),
            client::connect(config, (host, port), ClientHandler),
        )
        .await
        .map_err(|_| format!("Connection timed out to {host}:{port}"))?
        .map_err(|e| format!("SSH connect failed: {e}"))?;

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
        let emulator = Arc::new(Mutex::new(TerminalEmulator::new(rows, cols)));
        let status = Arc::new(Mutex::new(SessionStatus {
            session_id,
            state: "connected".to_owned(),
            latency_ms: Some(latency_ms),
            error: None,
        }));
        let (control_tx, mut control_rx) = mpsc::unbounded_channel::<ShellControl>();

        let emu_clone = emulator.clone();
        let status_clone = status.clone();
        tokio::spawn(async move {
            let mut closed_reason: Option<String> = None;
            loop {
                tokio::select! {
                    msg = channel.wait() => {
                        match msg {
                            Some(ChannelMsg::Data { data }) => {
                                emu_clone.lock().process(&data);
                            }
                            Some(ChannelMsg::ExtendedData { data, .. }) => {
                                emu_clone.lock().process(&data);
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
                                emu_clone.lock().resize(rows, cols);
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
            emulator,
            control_tx,
            status,
            herdr_probe: Mutex::new(herdr.clone()),
            sftp: tokio::sync::Mutex::new(None),
        });
        self.sessions.lock().insert(session_id, session);

        Ok(ConnectResponse {
            session_id,
            latency_ms,
            herdr,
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

    pub fn set_scrollback(&self, session_id: u64, offset: usize) -> Result<(), String> {
        let session = self.get(session_id)?;
        session.emulator.lock().set_scrollback(offset);
        Ok(())
    }

    pub fn snapshot_if_changed(
        &self,
        session_id: u64,
        last_generation: u64,
    ) -> Result<Option<TerminalSnapshot>, String> {
        let session = self.get(session_id)?;
        let emu = session.emulator.lock();
        if emu.generation() == last_generation {
            return Ok(None);
        }
        Ok(Some(emu.snapshot()))
    }

    pub fn status(&self, session_id: u64) -> Option<SessionStatus> {
        self.sessions
            .lock()
            .get(&session_id)
            .map(|s| s.status.lock().clone())
    }

    pub async fn probe_herdr(&self, session_id: u64) -> Result<HerdrProbeResult, String> {
        let session = self.get(session_id)?;
        let started = Instant::now();
        let out = exec_on_handle(&session.handle, probe_script(), Duration::from_secs(8)).await?;
        let rtt = started.elapsed().as_millis() as u64;
        session.status.lock().latency_ms = Some(rtt);
        let probe = parse_probe_output(&out);
        *session.herdr_probe.lock() = probe.clone();
        Ok(probe)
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
        herdr_client::fetch_dashboard(&session.handle, &probe).await
    }

    pub async fn herdr_read_output(
        &self,
        session_id: u64,
        target_id: &str,
        lines: u32,
    ) -> Result<HerdrOutput, String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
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
        herdr_client::send_input(&session.handle, &probe, target_id, text, submit).await
    }

    pub async fn herdr_send_keys(
        &self,
        session_id: u64,
        target_id: &str,
        keys: &[String],
    ) -> Result<(), String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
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
        herdr_client::run_item(&session.handle, &probe, name, command, cwd).await
    }

    pub async fn herdr_kill_item(&self, session_id: u64, target_id: &str) -> Result<(), String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        herdr_client::kill_item(&session.handle, &probe, target_id).await
    }

    pub async fn herdr_chat_snapshot(
        &self,
        session_id: u64,
        target_id: &str,
    ) -> Result<HerdrChatSnapshot, String> {
        let session = self.get(session_id)?;
        let probe = session.herdr_probe.lock().clone();
        transcript::fetch_chat_snapshot(&session.handle, &probe, target_id).await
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
    ) -> Result<(), String> {
        let session = self.get(session_id)?;
        let client = self.get_sftp(&session).await?;
        sftp::write_text(&client, path, content).await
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
        let started = Instant::now();
        let _ = exec_on_handle(&session.handle, "true", Duration::from_secs(6)).await?;
        let rtt = started.elapsed().as_millis() as u64;
        session.status.lock().latency_ms = Some(rtt);
        Ok(rtt)
    }

    pub async fn disconnect(&self, session_id: u64) {
        let session = self.sessions.lock().remove(&session_id);
        if let Some(session) = session {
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

pub(crate) async fn exec_on_handle(
    handle: &Handle<ClientHandler>,
    command: &str,
    timeout: Duration,
) -> Result<String, String> {
    tokio::time::timeout(timeout, async {
        let mut channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Failed to open exec channel: {e}"))?;
        channel
            .exec(true, command)
            .await
            .map_err(|e| format!("Failed to exec command: {e}"))?;
        let mut stdout = Vec::new();
        while let Some(msg) = channel.wait().await {
            match msg {
                ChannelMsg::Data { data } => stdout.extend_from_slice(&data),
                ChannelMsg::Eof | ChannelMsg::Close => break,
                _ => {}
            }
        }
        Ok(String::from_utf8_lossy(&stdout).into_owned())
    })
    .await
    .map_err(|_| "Remote command timed out".to_owned())?
}
