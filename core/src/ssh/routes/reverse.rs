//! Peer of the foreground TKRL/1 helper. Only a stopped-or-live verified SSH session can own a listener.
use super::*;
use crate::daemon::deployment::RemoteDaemon;
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::sync::mpsc;
const MAX: usize = 16384;
const OPEN: u16 = 65535;
const DONE: u16 = 65534;
const ABORT: u16 = 65533;
enum Frame {
    Open,
    Done,
    Eof,
    Data(Vec<u8>),
}
async fn read_frame(r: &mut (impl AsyncRead + Unpin)) -> std::io::Result<Frame> {
    match r.read_u16().await? {
        OPEN => Ok(Frame::Open),
        DONE => Ok(Frame::Done),
        0 => Ok(Frame::Eof),
        n @ 1..=16384 => {
            let mut buf = vec![0; n as usize];
            r.read_exact(&mut buf).await?;
            Ok(Frame::Data(buf))
        }
        _ => Err(std::io::ErrorKind::InvalidData.into()),
    }
}
async fn marker(w: &mut (impl AsyncWrite + Unpin), n: u16) -> std::io::Result<()> {
    w.write_u16(n).await?;
    w.flush().await
}
async fn ready(r: &mut (impl AsyncRead + Unpin), requested: u16) -> Result<u16, String> {
    let mut buf = [0; 7];
    tokio::time::timeout(Duration::from_secs(8), r.read_exact(&mut buf))
        .await
        .map_err(|_| "remote loopback startup timed out")?
        .map_err(|_| "foreground loopback helper not ready")?;
    let actual = u16::from_be_bytes([buf[5], buf[6]]);
    if &buf[..5] != b"TKRL\x01" || actual < 1024 || (requested != 0 && requested != actual) {
        return Err("invalid remote loopback response".into());
    }
    Ok(actual)
}
async fn relay<R: AsyncRead + Unpin + Send + 'static, W: AsyncWrite + Unpin>(
    mut r: R,
    mut w: W,
    to: u16,
) -> std::io::Result<()> {
    let (tx, mut rx) = mpsc::channel(4);
    let mut worker = JoinSet::new();
    worker.spawn(async move {
        while let Ok(frame) = read_frame(&mut r).await {
            if tx.send(frame).await.is_err() {
                break;
            }
        }
    });
    // Serial clients intentionally share neither buffers nor destinations; each OPEN
    // must be matched by a DONE before any new connection can be accepted.
    let mut buf = [0; MAX];
    while let Some(frame) = rx.recv().await {
        if !matches!(frame, Frame::Open) {
            return Err(std::io::ErrorKind::InvalidData.into());
        }
        let mut sock = match tokio::time::timeout(
            Duration::from_secs(3),
            tokio::net::TcpStream::connect((Ipv4Addr::LOCALHOST, to)),
        )
        .await
        {
            Ok(Ok(s)) => Some(s),
            _ => None,
        };
        let mut aborted = sock.is_none();
        if aborted {
            marker(&mut w, ABORT).await?;
        }
        let (mut remote_eof, mut device_eof) = (false, false);
        loop {
            enum Work {
                Net(std::io::Result<usize>),
                Ssh(Option<Frame>),
            }
            let work = if let Some(s) = sock.as_mut().filter(|_| !device_eof && !aborted) {
                tokio::select! {v=rx.recv()=>Work::Ssh(v),n=s.read(&mut buf)=>Work::Net(n)}
            } else {
                Work::Ssh(rx.recv().await)
            };
            match work {
                Work::Ssh(None) => return Ok(()),
                Work::Ssh(Some(Frame::Done)) if aborted || remote_eof && device_eof => break,
                Work::Ssh(Some(Frame::Eof)) if !remote_eof => {
                    remote_eof = true;
                    if let Some(s) = sock.as_mut() {
                        s.shutdown().await?;
                    }
                }
                Work::Ssh(Some(Frame::Data(_))) if aborted => {}
                Work::Ssh(Some(Frame::Data(v))) if !remote_eof => {
                    if let Some(s) = sock.as_mut() {
                        if !matches!(
                            tokio::time::timeout(Duration::from_secs(5), s.write_all(&v)).await,
                            Ok(Ok(()))
                        ) {
                            sock = None;
                            aborted = true;
                            marker(&mut w, ABORT).await?;
                        }
                    }
                }
                Work::Ssh(Some(_)) => return Err(std::io::ErrorKind::InvalidData.into()),
                Work::Net(Ok(0)) => {
                    device_eof = true;
                    marker(&mut w, 0).await?;
                }
                Work::Net(Ok(n)) => {
                    w.write_u16(n as u16).await?;
                    w.write_all(&buf[..n]).await?;
                    w.flush().await?;
                }
                Work::Net(Err(_)) => {
                    sock = None;
                    aborted = true;
                    marker(&mut w, ABORT).await?;
                }
            }
        }
    }
    Ok(())
}
impl Forwards {
    pub(super) async fn start_remote(
        &self,
        h: Arc<Handle<ClientHandler>>,
        daemon: &RemoteDaemon,
        listen: i32,
        dest: i32,
    ) -> Result<Forward, String> {
        let (listen, dest) = ports(listen, dest)?;
        {
            let st = self.0.lock();
            if st.closed || st.routes.len() >= 8 {
                return Err("SSH session closed or forward limit reached".into());
            }
        }
        // Only the already installed, integrity-checked binary embedded in this app.
        // This action never installs a dependency and never creates a TCP listener in sshd.
        daemon.verify(&h, false).await.map_err(|_| {
            "matching TermKite host helper is not installed; use the explicit host setup first"
        })?;
        let command = daemon.command(&format!("--forward-loopback {listen}"))?;
        let ch = tokio::time::timeout(Duration::from_secs(5), h.channel_open_session())
            .await
            .map_err(|_| "SSH channel timed out")?
            .map_err(|e| e.to_string())?;
        tokio::time::timeout(Duration::from_secs(5), ch.exec(true, command.as_bytes()))
            .await
            .map_err(|_| "helper invocation timed out")?
            .map_err(|e| e.to_string())?;
        let (mut r, w) = tokio::io::split(ch.into_stream());
        let bound = ready(&mut r, listen).await?;
        let mut st = self.0.lock();
        st.routes.retain(|_, e| !e.task.is_finished());
        if st.closed || h.is_closed() || st.routes.len() >= 8 {
            return Err("SSH session closed or forward limit reached".into());
        }
        let id = NEXT.fetch_add(1, Ordering::Relaxed);
        let route = Forward {
            id,
            direction: "remote",
            listen_port: bound,
            destination_port: dest,
        };
        let task = tokio::spawn(async move {
            let _ = relay(r, w, dest).await;
        });
        st.routes.insert(
            id,
            Entry {
                route: route.clone(),
                task,
            },
        );
        Ok(route)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[tokio::test]
    async fn false_helper_identity_or_wrong_port_is_rejected() {
        for bytes in [*b"other\x05\x00", *b"TKRL\x01\x05\x00"] {
            assert!(ready(&mut &bytes[..], 12345).await.is_err());
        }
    }
    #[tokio::test]
    async fn client_relays_only_the_explicit_local_endpoint_and_preserves_half_close() {
        tokio::time::timeout(Duration::from_secs(3), async {
            let echo = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.unwrap();
            let dest = echo.local_addr().unwrap().port();
            let server = tokio::spawn(async move {
                let (mut sock, _) = echo.accept().await.unwrap();
                let mut b = Vec::new();
                sock.read_to_end(&mut b).await.unwrap();
                assert_eq!(b, b"fixture");
                sock.write_all(b"reply").await.unwrap();
                sock.shutdown().await.unwrap();
            });
            let (mut fixture, phone) = tokio::io::duplex(2048);
            let (r, w) = tokio::io::split(phone);
            let job = tokio::spawn(relay(r, w, dest));
            marker(&mut fixture, OPEN).await.unwrap();
            fixture.write_u16(7).await.unwrap();
            fixture.write_all(b"fixture").await.unwrap();
            marker(&mut fixture, 0).await.unwrap();
            assert_eq!(fixture.read_u16().await.unwrap(), 5);
            let mut out = [0; 5];
            fixture.read_exact(&mut out).await.unwrap();
            assert_eq!(&out, b"reply");
            assert_eq!(fixture.read_u16().await.unwrap(), 0);
            marker(&mut fixture, DONE).await.unwrap();
            drop(fixture);
            server.await.unwrap();
            job.await.unwrap().unwrap();
        })
        .await
        .unwrap();
    }
}

#[cfg(test)]
mod paired {
    use super::*;
    use std::{
        os::fd::OwnedFd,
        process::{Command, Stdio},
    };
    /// Run with TERMKITE_LOOPBACK_TEST_BIN pointing to this checkout's built host executable.
    #[tokio::test]
    #[ignore = "requires separately built host executable"]
    async fn actual_host_binary_relays_two_loopback_clients_then_unbinds() {
        let path =
            std::env::var_os("TERMKITE_LOOPBACK_TEST_BIN").expect("set TERMKITE_LOOPBACK_TEST_BIN");
        let mut child = Command::new(path)
            .args(["--forward-loopback", "0"])
            .env_clear()
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()
            .unwrap();
        let to = tokio::fs::File::from_std(std::fs::File::from(OwnedFd::from(
            child.stdin.take().unwrap(),
        )));
        let mut from = tokio::fs::File::from_std(std::fs::File::from(OwnedFd::from(
            child.stdout.take().unwrap(),
        )));
        let result = tokio::time::timeout(Duration::from_secs(6), async {
            let endpoint = ready(&mut from, 0).await.unwrap();
            let listen = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.unwrap();
            let target = listen.local_addr().unwrap().port();
            let echos = tokio::spawn(async move {
                for _ in 0..2 {
                    let (mut sock, _) = listen.accept().await.unwrap();
                    let mut b = Vec::new();
                    sock.read_to_end(&mut b).await.unwrap();
                    b.extend_from_slice(b"!");
                    sock.write_all(&b).await.unwrap();
                    sock.shutdown().await.unwrap();
                }
            });
            let job = tokio::spawn(relay(from, to, target));
            for text in ["first", "second"] {
                let mut client = tokio::net::TcpStream::connect((Ipv4Addr::LOCALHOST, endpoint))
                    .await
                    .unwrap();
                client.write_all(text.as_bytes()).await.unwrap();
                client.shutdown().await.unwrap();
                let mut answer = String::new();
                client.read_to_string(&mut answer).await.unwrap();
                assert_eq!(answer, format!("{text}!"));
            }
            echos.await.unwrap();
            job.abort();
            let _ = job.await;
            while child.try_wait().unwrap().is_none() {
                tokio::time::sleep(Duration::from_millis(10)).await;
            }
            assert!(
                tokio::net::TcpStream::connect((Ipv4Addr::LOCALHOST, endpoint))
                    .await
                    .is_err()
            );
        })
        .await;
        if child.try_wait().unwrap().is_none() {
            let _ = child.kill();
            let _ = child.wait();
        }
        result.unwrap();
    }
}
