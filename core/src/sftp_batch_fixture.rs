//! Synthetic SFTP protocol peer over an in-memory duplex transport. No real host or credentials.
use super::*;
use russh_sftp::protocol::{Attrs, Data, Handle, OpenFlags, Status, StatusCode};
use std::{
    fs::OpenOptions,
    path::PathBuf,
    sync::{Arc, Mutex},
};
#[derive(Default)]
struct Peer {
    bytes: Vec<u8>,
    advertised: u64,
    on_stall: Option<tokio::sync::oneshot::Sender<()>>,
    calls: Arc<Mutex<Vec<String>>>,
}
impl Peer {
    fn attrs(&self, id: u32) -> Attrs {
        Attrs {
            id,
            attrs: FileAttributes {
                size: Some(self.advertised),
                mtime: Some(7),
                permissions: Some(0o100644),
                ..FileAttributes::empty()
            },
        }
    }
}
impl russh_sftp::server::Handler for Peer {
    type Error = StatusCode;
    fn unimplemented(&self) -> StatusCode {
        StatusCode::OpUnsupported
    }
    async fn lstat(&mut self, id: u32, path: String) -> Result<Attrs, StatusCode> {
        let mut a = self.attrs(id);
        a.attrs.permissions = Some(match path.as_str() {
            "/example" | "/file" => 0o100644,
            "/link" => 0o120777,
            "/nonempty" => 0o040755,
            _ => return Err(StatusCode::NoSuchFile),
        });
        Ok(a)
    }
    async fn open(
        &mut self,
        id: u32,
        name: String,
        flags: OpenFlags,
        _: FileAttributes,
    ) -> Result<Handle, StatusCode> {
        assert_eq!(name, "/example");
        assert_eq!(flags.bits(), OpenFlags::READ.bits());
        Ok(Handle {
            id,
            handle: "mock".into(),
        })
    }
    async fn fstat(&mut self, id: u32, h: String) -> Result<Attrs, StatusCode> {
        assert_eq!(h, "mock");
        Ok(self.attrs(id))
    }
    async fn read(
        &mut self,
        id: u32,
        h: String,
        offset: u64,
        len: u32,
    ) -> Result<Data, StatusCode> {
        assert_eq!(h, "mock");
        if let Some(stall) = self.on_stall.take() {
            let _ = stall.send(());
            return std::future::pending().await;
        }
        let start = offset as usize;
        if start >= self.bytes.len() {
            return Err(StatusCode::Eof);
        }
        let end = (start + (len as usize)).min(self.bytes.len());
        Ok(Data {
            id,
            data: self.bytes[start..end].to_vec(),
        })
    }
    async fn rmdir(&mut self, _: u32, path: String) -> Result<Status, StatusCode> {
        self.calls.lock().unwrap().push(format!("rmdir:{path}"));
        Err(StatusCode::Failure)
    }
    async fn remove(&mut self, id: u32, path: String) -> Result<Status, StatusCode> {
        self.calls.lock().unwrap().push(format!("unlink:{path}"));
        Ok(ok(id))
    }
    async fn close(&mut self, id: u32, _: String) -> Result<Status, StatusCode> {
        Ok(ok(id))
    }
}
fn ok(id: u32) -> Status {
    Status {
        id,
        status_code: StatusCode::Ok,
        error_message: String::new(),
        language_tag: String::new(),
    }
}
struct Scratch(PathBuf);
impl Scratch {
    fn new() -> Self {
        let p = std::env::temp_dir().join(format!(
            "termkite-batch-test-{:016x}",
            rand::random::<u64>()
        ));
        OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&p)
            .unwrap();
        Self(p)
    }
    fn path(&self) -> &str {
        self.0.to_str().unwrap()
    }
}
impl Drop for Scratch {
    fn drop(&mut self) {
        let _ = std::fs::remove_file(&self.0);
    }
}
async fn peer(bytes: Vec<u8>, advertised: u64) -> SftpSession {
    open_peer(Peer {
        bytes,
        advertised,
        ..Default::default()
    })
    .await
}
async fn open_peer(peer: Peer) -> SftpSession {
    let (a, b) = tokio::io::duplex(65_536);
    tokio::spawn(russh_sftp::server::run(b, peer));
    SftpSession::new(a).await.unwrap()
}
#[tokio::test]
async fn checked_download_over_sftp_preserves_bytes_and_detects_growing_source() {
    let file = Scratch::new();
    let data = vec![37u8; 65537];
    let c = peer(data.clone(), data.len() as u64).await;
    download(&c, "/example", file.path(), data.len() as u64, 7)
        .await
        .unwrap();
    assert_eq!(std::fs::read(file.path()).unwrap(), data);
    let changing = peer(vec![0; 4096], 1).await;
    assert!(download(&changing, "/example", file.path(), 1, 7)
        .await
        .is_err());
    assert!(std::fs::metadata(file.path()).unwrap().len() <= 2);
}
#[tokio::test]
async fn removing_only_this_transfer_lease_cancels_a_stalled_read() {
    let a = Scratch::new();
    let b = Scratch::new();
    let peer = b.0.clone();
    let (stall, wait) = tokio::sync::oneshot::channel();
    let client = open_peer(Peer {
        advertised: 100,
        on_stall: Some(stall),
        ..Default::default()
    })
    .await;
    let file = Scratch::new();
    tokio::spawn(async move {
        wait.await.unwrap();
        std::fs::remove_file(peer).unwrap();
    });
    let result = tokio::time::timeout(
        Duration::from_secs(2),
        leased(b.path(), download(&client, "/example", file.path(), 100, 7)),
    )
    .await
    .unwrap();
    assert_eq!(result.unwrap_err(), "cancelled");
    assert!(a.0.exists());
}

#[tokio::test]
async fn delete_only_exact_reviewed_entry_never_traverses_or_retries() {
    let calls = Arc::new(Mutex::new(Vec::new()));
    let client = open_peer(Peer {
        advertised: 3,
        calls: calls.clone(),
        ..Default::default()
    })
    .await;
    assert!(delete_checked(&client, "/file", 0, 3, 8).await.is_err());
    assert!(delete_checked(&client, "/link", 1, 3, 7).await.is_err());
    delete_checked(&client, "/link", 2, 3, 7).await.unwrap();
    assert!(delete_checked(&client, "/nonempty", 1, 3, 7).await.is_err());
    assert_eq!(
        *calls.lock().unwrap(),
        vec!["unlink:/link", "rmdir:/nonempty"]
    );
}
