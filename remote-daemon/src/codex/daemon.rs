//! The official daemon owns the process. Each TermKite target owns only its
//! authenticated local WebSocket and its own RPC / approval namespace.
use super::*;
use std::{
    io::{self, ErrorKind},
    net::Shutdown,
    os::unix::{io::AsRawFd, net::UnixStream},
    path::PathBuf,
    process::Stdio,
};
use tungstenite::{client::client_with_config, protocol::WebSocketConfig, Message, WebSocket};

const UNAVAILABLE: &str =
    "Codex Daemon unavailable. Check codex app-server daemon start and CODEX_HOME on the host.";
static START: Mutex<()> = Mutex::new(());

fn socket_path() -> Result<PathBuf, String> {
    let home = std::env::var_os("CODEX_HOME")
        .filter(|v| !v.is_empty())
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|v| PathBuf::from(v).join(".codex")))
        .filter(|p| p.is_absolute())
        .ok_or("Missing absolute Codex home")?;
    Ok(home.join("app-server-control/app-server-control.sock"))
}

fn socket() -> Result<UnixStream, String> {
    let path = socket_path()?;
    let _guard = START.lock().unwrap();
    match UnixStream::connect(&path) {
        Ok(s) => return Ok(s),
        Err(e) if matches!(e.kind(), ErrorKind::NotFound | ErrorKind::ConnectionRefused) => (),
        Err(_) => return Err(UNAVAILABLE.into()),
    }
    // Never bootstrap, update, restart or stop another client's daemon.
    let mut child = crate::catalog::native_command("codex")?
        .args(["app-server", "daemon", "start"])
        .current_dir("/")
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
        .map_err(|_| UNAVAILABLE)?;
    let deadline = Instant::now() + Duration::from_secs(10);
    loop {
        match child.try_wait() {
            Ok(Some(status)) if status.success() => break,
            Ok(Some(_)) => return Err(UNAVAILABLE.into()),
            Ok(None) if Instant::now() < deadline => thread::sleep(Duration::from_millis(40)),
            _ => {
                let _ = child.kill();
                let _ = child.wait();
                return Err(UNAVAILABLE.into());
            }
        }
    }
    loop {
        if let Ok(s) = UnixStream::connect(&path) {
            return Ok(s);
        }
        if Instant::now() >= deadline {
            return Err(UNAVAILABLE.into());
        }
        thread::sleep(Duration::from_millis(40));
    }
}

fn same_user(stream: &UnixStream) -> bool {
    // Verify the peer, including when Codex uses a rendezvous symlink.
    #[cfg(target_os = "linux")]
    unsafe {
        let mut cred: libc::ucred = std::mem::zeroed();
        let mut size = std::mem::size_of_val(&cred) as libc::socklen_t;
        libc::getsockopt(
            stream.as_raw_fd(),
            libc::SOL_SOCKET,
            libc::SO_PEERCRED,
            (&mut cred as *mut libc::ucred).cast(),
            &mut size,
        ) == 0
            && cred.uid == libc::geteuid()
    }
    #[cfg(not(target_os = "linux"))]
    unsafe {
        let (mut uid, mut gid) = (0, 0);
        libc::getpeereid(stream.as_raw_fd(), &mut uid, &mut gid) == 0 && uid == libc::geteuid()
    }
}

pub(super) enum Link {
    Socket(Box<Mutex<WebSocket<UnixStream>>>),
    #[cfg(test)]
    Fixture(Pipe),
}
impl Link {
    pub fn connect() -> Result<Self, String> {
        let stream = socket()?;
        if !same_user(&stream) {
            return Err("Unexpected Codex daemon owner".into());
        }
        Self::handshake(stream)
    }
    fn handshake(stream: UnixStream) -> Result<Self, String> {
        let timeout = Some(Duration::from_secs(2));
        stream.set_write_timeout(timeout).map_err(|_| UNAVAILABLE)?;
        stream.set_read_timeout(timeout).map_err(|_| UNAVAILABLE)?;
        let config = WebSocketConfig::default()
            .max_message_size(Some(MAX_FRAME))
            .max_frame_size(Some(MAX_FRAME));
        let (ws, _) =
            client_with_config("ws://localhost/", stream, Some(config)).map_err(|_| UNAVAILABLE)?;
        ws.get_ref()
            .set_read_timeout(Some(Duration::from_millis(15)))
            .map_err(|_| UNAVAILABLE)?;
        Ok(Self::Socket(Box::new(Mutex::new(ws))))
    }
    pub fn send(&self, value: &Value) -> Result<(), String> {
        match self {
            Self::Socket(s) => {
                let msg = value.to_string();
                if msg.len() > MAX_FRAME {
                    return Err("Codex message too large".into());
                }
                let mut ws = s.lock().unwrap();
                ws.send(Message::text(msg)).map_err(|_| {
                    let _ = ws.get_ref().shutdown(Shutdown::Both);
                    "Codex daemon write unconfirmed".into()
                })
            }
            #[cfg(test)]
            Self::Fixture(p) => p.send(value),
        }
    }
    pub fn stop(&self) {
        match self {
            Self::Socket(s) => {
                let _ = s.lock().unwrap().get_ref().shutdown(Shutdown::Both);
            }
            #[cfg(test)]
            Self::Fixture(p) => p.stop(),
        }
    }
    pub fn read(&self, mut receive: impl FnMut(Value) -> bool) {
        let ws = match self {
            Self::Socket(ws) => ws,
            #[cfg(test)]
            Self::Fixture(_) => unreachable!(),
        };
        let fd = ws.lock().unwrap().get_ref().as_raw_fd();
        loop {
            // Drain buffered frames first. Wait outside the mutex while idle so
            // a prompt, decision or shutdown can wake an otherwise quiet session.
            let frame = ws.lock().unwrap().read();
            match frame {
                Ok(Message::Text(text)) => {
                    let Ok(v) = serde_json::from_str::<Value>(&text) else {
                        break;
                    };
                    if !v.is_object() || !receive(v) {
                        break;
                    }
                }
                Ok(Message::Ping(_)) => {
                    if ws.lock().unwrap().flush().is_err() {
                        break;
                    }
                }
                Ok(Message::Pong(_)) => (),
                Err(tungstenite::Error::Io(e))
                    if matches!(e.kind(), ErrorKind::TimedOut | ErrorKind::WouldBlock) =>
                {
                    let mut p = libc::pollfd {
                        fd,
                        events: libc::POLLIN,
                        revents: 0,
                    };
                    if unsafe { libc::poll(&mut p, 1, -1) } < 0
                        && io::Error::last_os_error().kind() != ErrorKind::Interrupted
                    {
                        break;
                    }
                }
                _ => break,
            }
        }
    }
}
