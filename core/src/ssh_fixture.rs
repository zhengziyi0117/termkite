//! Integration-only regression for the TermKite SSH client + pinned host key + actual Rust daemon.
//! The SSH packet transport uses Tokio duplex; it does NOT validate a host Unix socket/physical Android.
//! No network listener, real account, credential file, profile, hook, or arbitrary shell command.
use super::*;
use russh::{
    server::{self, Msg, Session},
    Channel, ChannelId,
};
use serde_json::{json, Value};
use std::{
    io::Write,
    process::{Command, Stdio},
};

struct Fixture {
    bin: std::path::PathBuf,
    input: HashMap<ChannelId, Vec<u8>>,
}
impl server::Handler for Fixture {
    type Error = russh::Error;
    async fn auth_password(
        &mut self,
        user: &str,
        password: &str,
    ) -> Result<server::Auth, Self::Error> {
        Ok(if user == "fixture" && password == "fixture-only" {
            server::Auth::Accept
        } else {
            server::Auth::reject()
        })
    }
    async fn channel_open_session(
        &mut self,
        c: Channel<Msg>,
        reply: server::ChannelOpenHandle,
        _: &mut Session,
    ) -> Result<(), Self::Error> {
        self.input.insert(c.id(), vec![]);
        reply.accept().await;
        Ok(())
    }
    async fn exec_request(
        &mut self,
        id: ChannelId,
        cmd: &[u8],
        s: &mut Session,
    ) -> Result<(), Self::Error> {
        if cmd == b"fixture-health-only" {
            s.channel_success(id)
        } else {
            s.channel_failure(id)
        }
    }
    async fn data(&mut self, id: ChannelId, d: &[u8], _: &mut Session) -> Result<(), Self::Error> {
        let buf = self.input.get_mut(&id).unwrap();
        assert!(buf.len() + d.len() < 8192);
        buf.extend_from_slice(d);
        Ok(())
    }
    async fn channel_eof(&mut self, id: ChannelId, s: &mut Session) -> Result<(), Self::Error> {
        let frame = self.input.remove(&id).unwrap();
        let req: Value = serde_json::from_slice(&frame).unwrap();
        assert_eq!(req["method"], "daemon/health");
        let mut cmd = Command::new(&self.bin)
            .arg("--stdio")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()
            .unwrap();
        cmd.stdin.take().unwrap().write_all(&frame).unwrap();
        let r = cmd.wait_with_output().unwrap();
        s.data(id, r.stdout)?;
        s.exit_status_request(id, r.status.code().unwrap() as u32)?;
        s.eof(id)?;
        s.close(id)
    }
}

#[ignore = "requires a verified native TERMKITE_QA_BIN"]
#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn real_russh_pinned_key_stdio_health() {
    let bin = std::path::PathBuf::from(
        std::env::var("TERMKITE_QA_BIN").expect("set verified Rust binary"),
    );
    assert!(bin.is_absolute() && bin.is_file());
    let key =
        russh::keys::PrivateKey::random(&mut rand::rng(), russh::keys::Algorithm::Ed25519).unwrap();
    let fp = key.public_key().fingerprint(HashAlg::Sha256).to_string();
    let (server_io, client_io) = tokio::io::duplex(65536);
    let task = tokio::spawn(async move {
        let run = server::run_stream(
            Arc::new(server::Config {
                keys: vec![key],
                ..Default::default()
            }),
            server_io,
            Fixture {
                bin,
                input: HashMap::new(),
            },
        )
        .await
        .unwrap();
        let _ = run.await;
    });
    let state = Arc::new(Mutex::new(HostKeyCheckState {
        host: "qa.invalid".into(),
        port: 22,
        expected_fingerprint: Some(fp.clone()),
        ..Default::default()
    }));
    let mut handle = client::connect_stream(
        Arc::new(client::Config::default()),
        client_io,
        ClientHandler {
            host_key_state: state.clone(),
        },
    )
    .await
    .unwrap();
    assert!(handle
        .authenticate_password("fixture", "fixture-only")
        .await
        .unwrap()
        .success());
    assert_eq!(
        state.lock().verified_fingerprint.as_deref(),
        Some(fp.as_str())
    );
    let id = "手机-1";
    let line = format!(
        "{}\n",
        json!({"jsonrpc":"2.0","id":id,"method":"daemon/health","params":{}})
    );
    let r = exec_on_handle_with_stdin(
        &handle,
        "fixture-health-only",
        line.as_bytes(),
        Duration::from_secs(5),
    )
    .await
    .unwrap();
    assert_eq!(r.exit_code, Some(0));
    let v: Value = serde_json::from_str(r.stdout.trim()).unwrap();
    assert_eq!(v["id"], id);
    assert_eq!(v["result"]["implementation"], "termkite-rust-preview");
    assert!(v["result"]["instance_id"].is_string());
    handle
        .disconnect(Disconnect::ByApplication, "fixture complete", "en")
        .await
        .unwrap();
    drop(handle);
    let _ = tokio::time::timeout(Duration::from_secs(2), task).await;
}
