//! SSH executes a small CLI operation. Only the host process opens a user-private
//! local socket. No network listener and no access to Python daemon.sock or v7.
use crate::{state::Hub, wire, Args};
use serde_json::{json, Value};
use std::{
    env,
    fs::{self, DirBuilder, OpenOptions},
    io::{self, BufReader, Write},
    os::{
        fd::AsRawFd,
        unix::{
            fs::{DirBuilderExt, FileTypeExt, MetadataExt, OpenOptionsExt, PermissionsExt},
            net::{UnixListener, UnixStream},
            process::CommandExt,
        },
    },
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::{
        atomic::{AtomicBool, AtomicUsize, Ordering},
        Arc,
    },
    thread,
    time::{Duration, Instant},
};

fn err(msg: &'static str) -> io::Error {
    io::Error::other(msg)
}
fn secure_root(root: &Path, create: bool) -> io::Result<()> {
    use std::os::unix::ffi::OsStrExt;
    use std::path::Component;
    if !root.is_absolute() || root.components().any(|c| matches!(c, Component::ParentDir)) {
        return Err(err(
            "expected an absolute runtime directory without parent traversal",
        ));
    }
    // Reserve the trailing NUL on both Darwin and Linux.
    let sockaddr: libc::sockaddr_un = unsafe { std::mem::zeroed() };
    if socket(root).as_os_str().as_bytes().len() >= sockaddr.sun_path.len() {
        return Err(err(
            "runtime socket path is too long for this operating system",
        ));
    }
    let uid = unsafe { libc::geteuid() };
    let mut prefix = PathBuf::new();
    for part in root.components() {
        prefix.push(part.as_os_str());
        let read = || fs::symlink_metadata(&prefix);
        let mut m = match read() {
            Ok(m) => m,
            Err(e) if create && e.kind() == io::ErrorKind::NotFound => {
                // All ancestors were verified before any write, including after a competing mkdir.
                match DirBuilder::new().mode(0o700).create(&prefix) {
                    Ok(()) => (),
                    Err(e) if e.kind() == io::ErrorKind::AlreadyExists => (),
                    Err(e) => return Err(e),
                }
                read()?
            }
            Err(e) => return Err(e),
        };
        if m.file_type().is_symlink() {
            // macOS ships exactly these aliases under the root-owned filesystem.
            if !cfg!(target_os = "macos")
                || m.uid() != 0
                || !matches!(prefix.to_str(), Some("/tmp" | "/var"))
                || prefix == root
            {
                return Err(err("symlink in runtime directory path"));
            }
            m = fs::metadata(&prefix)?;
        }
        let safe_owner = m.uid() == 0 || m.uid() == uid;
        let protected_temp = m.uid() == 0 && m.mode() & 0o1000 != 0;
        if !m.is_dir() || !safe_owner || (m.mode() & 0o022 != 0 && !protected_temp) {
            return Err(err("untrusted owner or writable ancestor in runtime path"));
        }
        if prefix == root && (m.uid() != uid || m.mode() & 0o077 != 0) {
            return Err(err("runtime directory must be user-owned and private"));
        }
    }
    Ok(())
}
fn socket(root: &Path) -> PathBuf {
    root.join("rust-daemon.sock")
}
fn connect(root: &Path) -> io::Result<UnixStream> {
    secure_root(root, false)?;
    let path = socket(root);
    let m = fs::symlink_metadata(&path)?;
    if !m.file_type().is_socket() || m.uid() != unsafe { libc::geteuid() } || m.mode() & 0o077 != 0
    {
        return Err(err("refusing unsafe socket"));
    }
    let s = UnixStream::connect(path)?;
    s.set_write_timeout(Some(Duration::from_secs(5)))?;
    Ok(s)
}
fn rpc_timeout(root: &Path, req: &Value, timeout: Duration) -> io::Result<Value> {
    let mut s = connect(root)?;
    s.set_read_timeout(Some(timeout))?;
    wire::put(&mut s, req)?;
    let raw = wire::frame(&mut BufReader::new(s), wire::MAX_RESPONSE)?
        .ok_or_else(|| err("missing response"))?;
    Ok(serde_json::from_slice(&raw)?)
}
fn rpc(root: &Path, req: &Value) -> io::Result<Value> {
    rpc_timeout(root, req, Duration::from_secs(45))
}
fn request(method: &str, params: Value) -> Value {
    json!({"jsonrpc":"2.0","id":1,"method":method,"params":params})
}

pub fn run(args: Args) -> io::Result<()> {
    let root = match args.root {
        Some(v) => v,
        None => PathBuf::from(env::var_os("HOME").ok_or_else(|| err("HOME unavailable"))?)
            .join(".cache/termkite/rust-preview-1"),
    };
    match args.mode.as_str() {
        "--serve" if args.detach => daemonize(&root),
        "--serve" => serve(&root),
        "--health" => wire::put(
            &mut io::stdout().lock(),
            &rpc(&root, &request("daemon/health", json!({})))?,
        ),
        "--rpc" => {
            let mut line = Vec::new();
            // SSH exec sends a single JSON document and EOF (a newline is optional at this CLI boundary).
            use std::io::Read;
            io::stdin()
                .lock()
                .take(wire::MAX_REQUEST as u64 + 1)
                .read_to_end(&mut line)?;
            if line.len() > wire::MAX_REQUEST {
                return Err(err("request too large"));
            }
            let req = serde_json::from_slice(&line)?;
            wire::put(&mut io::stdout().lock(), &rpc(&root, &req)?)
        }
        "--subscribe" => {
            let mut s = connect(&root)?;
            wire::put(
                &mut s,
                &request(
                    "daemon/subscribe",
                    json!({"since_seq":args.since,"target_id":args.target,"instance_id":args.instance}),
                ),
            )?;
            let mut reader = BufReader::new(s);
            let mut out = io::stdout().lock();
            while let Some(line) = wire::frame(&mut reader, wire::MAX_RESPONSE)? {
                out.write_all(&line)?;
                out.flush()?;
            }
            Ok(())
        }
        _ => Err(err("invalid mode")),
    }
}
fn daemonize(root: &Path) -> io::Result<()> {
    secure_root(root, true)?;
    let ready = || {
        rpc_timeout(
            root,
            &request("daemon/health", json!({})),
            Duration::from_millis(550),
        )
        .is_ok_and(|r| r["result"]["implementation"] == "termkite-rust-preview")
    };
    if ready() {
        return Ok(());
    }
    let mut cmd = Command::new(env::current_exe()?);
    cmd.arg("--serve")
        .arg("--root")
        .arg(root)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    // SAFETY: setsid is async-signal-safe; no allocation or Rust locks in child.
    unsafe {
        cmd.pre_exec(|| {
            if libc::setsid() < 0 {
                Err(io::Error::last_os_error())
            } else {
                Ok(())
            }
        });
    }
    let mut child = cmd.spawn()?;
    let end = Instant::now() + Duration::from_secs(5);
    while Instant::now() < end {
        if ready() {
            return Ok(());
        }
        if child.try_wait()?.is_some() && ready() {
            return Ok(());
        }
        thread::sleep(Duration::from_millis(50));
    }
    // A concurrent launcher may own the lock; only stop the child we created.
    if child.try_wait()?.is_none() {
        let _ = child.kill();
        let _ = child.wait();
    }
    Err(err("preview did not become ready"))
}
struct OwnedSocket(PathBuf);
impl Drop for OwnedSocket {
    fn drop(&mut self) {
        let _ = fs::remove_file(&self.0);
    }
}
fn serve(root: &Path) -> io::Result<()> {
    secure_root(root, true)?;
    let lock = OpenOptions::new()
        .create(true)
        .truncate(false)
        .read(true)
        .write(true)
        .mode(0o600)
        .custom_flags(libc::O_NOFOLLOW | libc::O_NONBLOCK)
        .open(root.join("rust-daemon.lock"))?;
    let md = lock.metadata()?;
    if !md.is_file()
        || md.uid() != unsafe { libc::geteuid() }
        || md.nlink() != 1
        || md.mode() & 0o077 != 0
    {
        return Err(err("unsafe lock file"));
    }
    // A lock held across the lifetime of the listener, including stale-socket cleanup.
    if unsafe { libc::flock(lock.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) } != 0 {
        return Err(err("preview already running or lock unavailable"));
    }
    let path = socket(root);
    match fs::symlink_metadata(&path) {
        Ok(md) if md.file_type().is_socket() && md.uid() == unsafe { libc::geteuid() } => {
            match UnixStream::connect(&path) {
                Err(e) if e.kind() == io::ErrorKind::ConnectionRefused => fs::remove_file(&path)?,
                _ => return Err(err("socket already active or inaccessible")),
            }
        }
        Ok(_) => return Err(err("refusing to replace non-socket runtime entry")),
        Err(e) if e.kind() == io::ErrorKind::NotFound => (),
        Err(e) => return Err(e),
    }
    let listener = UnixListener::bind(&path)?;
    let _cleanup = OwnedSocket(path.clone());
    fs::set_permissions(&path, fs::Permissions::from_mode(0o600))?;
    listener.set_nonblocking(true)?;
    let hub = Hub::new().map_err(io::Error::other)?;
    crate::tick_loop(&hub);
    let signal = Arc::new(AtomicBool::new(false));
    signal_hook::flag::register(signal_hook::consts::SIGTERM, signal.clone())?;
    signal_hook::flag::register(signal_hook::consts::SIGINT, signal.clone())?;
    let clients = Arc::new(AtomicUsize::new(0));
    let result = (|| loop {
        if hub.stop.load(Ordering::Acquire) || signal.load(Ordering::Acquire) {
            return Ok(());
        }
        match listener.accept() {
            Ok((s, _)) => {
                if clients.load(Ordering::Acquire) >= 32 {
                    drop(s);
                    continue;
                }
                let hub = hub.clone();
                let count = clients.clone();
                count.fetch_add(1, Ordering::AcqRel);
                thread::Builder::new()
                    .name("termkite-rpc".into())
                    .spawn(move || {
                        let _ = handle(s, hub);
                        count.fetch_sub(1, Ordering::AcqRel);
                    })?;
            }
            Err(e) if e.kind() == io::ErrorKind::WouldBlock => {
                thread::sleep(Duration::from_millis(25))
            }
            Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
            Err(e) => return Err(e),
        }
    })();
    hub.shutdown();
    result
}
fn handle(mut socket: UnixStream, hub: Arc<Hub>) -> io::Result<()> {
    socket.set_read_timeout(Some(Duration::from_secs(10)))?;
    socket.set_write_timeout(Some(Duration::from_secs(5)))?;
    let mut input = BufReader::new(socket.try_clone()?);
    while let Some(line) = wire::frame(&mut input, wire::MAX_REQUEST)? {
        if let Ok((id, method, p)) = wire::decode(&line) {
            if method == "daemon/subscribe" {
                let bad = p.get("since_seq").is_some_and(|v| !v.is_u64())
                    || ["target_id", "instance_id"]
                        .iter()
                        .any(|key| p.get(*key).is_some_and(|v| !v.is_null() && !v.is_string()));
                if bad {
                    return wire::put(
                        &mut socket,
                        &wire::error(id, -32602, "invalid cursor or target"),
                    );
                }
                let target = p["target_id"].as_str().filter(|v| !v.is_empty());
                let (attached, mut cursor) = hub.attached(
                    target,
                    p["since_seq"].as_u64().unwrap_or(0),
                    p["instance_id"].as_str(),
                );
                wire::put(&mut socket, &attached)?;
                while !hub.stop.load(Ordering::Acquire) {
                    // Observe a disconnected SSH relay even when the event ring is quiet.
                    let mut poll = libc::pollfd {
                        fd: socket.as_raw_fd(),
                        events: libc::POLLIN,
                        revents: 0,
                    };
                    if unsafe { libc::poll(&mut poll, 1, 0) } > 0 {
                        break;
                    }
                    let Ok((next, batch)) = hub.batch(cursor, target) else {
                        break;
                    };
                    for ev in batch {
                        socket.write_all(ev.as_bytes())?;
                        socket.write_all(b"\n")?;
                    }
                    cursor = next;
                }
                return Ok(());
            }
        }
        let reply = wire::dispatch(&hub, &line);
        wire::put(&mut socket, &reply)?;
        wire::after_reply(&hub, &reply);
        if hub.stop.load(Ordering::Acquire) {
            break;
        }
    }
    Ok(())
}

#[cfg(test)]
mod root_tests {
    use super::*;
    #[test]
    fn directory_chain_is_verified_before_creation() {
        let mut id = [0u8; 8];
        getrandom::fill(&mut id).unwrap();
        let dir = std::env::temp_dir().join(format!("tk-root-{}", u64::from_ne_bytes(id)));
        fs::DirBuilder::new().mode(0o700).create(&dir).unwrap();
        let good = dir.join("cache/termkite/runtime");
        assert!(secure_root(&good, false).is_err() && !good.exists());
        secure_root(&good, true).unwrap();
        secure_root(&good, false).unwrap();
        std::os::unix::fs::symlink(&good, dir.join("link")).unwrap();
        assert!(secure_root(&dir.join("link/new"), true).is_err());
        assert!(!good.join("new").exists());
        assert!(secure_root(&dir.join("cache/../escaped"), true).is_err());
        assert!(!dir.join("escaped").exists());
        fs::set_permissions(&good, fs::Permissions::from_mode(0o777)).unwrap();
        assert!(secure_root(&good.join("untrusted"), true).is_err());
        assert!(!good.join("untrusted").exists());
        fs::remove_dir_all(dir).unwrap();
    }
}
