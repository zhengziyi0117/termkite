//! SSH executes a small CLI operation. Only the host process opens a user-private
//! local socket. No network listener and no access to Python daemon.sock or v7.
use crate::{state::Hub, wire, Args};
use serde_json::{json, Value};
use std::{
    env,
    fs::{self, DirBuilder, File, OpenOptions},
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
pub(crate) fn secure_root(root: &Path, create: bool) -> io::Result<File> {
    use std::path::Component;
    if !root.is_absolute() || root.components().any(|c| matches!(c, Component::ParentDir)) {
        return Err(err(
            "expected an absolute runtime directory without parent traversal",
        ));
    }
    let uid = unsafe { libc::geteuid() };
    let mut prefix = PathBuf::new();
    let mut verified = None;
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
        if prefix == root {
            if m.uid() != uid || m.mode() & 0o077 != 0 {
                return Err(err("runtime directory must be user-owned and private"));
            }
            verified = Some((m.dev(), m.ino()));
        }
    }
    // Pin the exact checked directory: do not chdir by pathname after the checks.
    let dir = OpenOptions::new()
        .read(true)
        .custom_flags(libc::O_NOFOLLOW | libc::O_DIRECTORY | libc::O_CLOEXEC)
        .open(root)?;
    let actual = dir.metadata()?;
    if verified != Some((actual.dev(), actual.ino()))
        || actual.uid() != uid
        || actual.mode() & 0o077 != 0
    {
        return Err(err("runtime directory changed during verification"));
    }
    Ok(dir)
}
pub(crate) const SOCKET: &str = "rust-daemon.sock";
pub(crate) const LOCK_FILE: &str = "rust-daemon.lock";
fn connect() -> io::Result<UnixStream> {
    let path = Path::new(SOCKET);
    let m = fs::symlink_metadata(path)?;
    if !m.file_type().is_socket() || m.uid() != unsafe { libc::geteuid() } || m.mode() & 0o077 != 0
    {
        return Err(err("refusing unsafe socket"));
    }
    let s = UnixStream::connect(path)?;
    s.set_write_timeout(Some(Duration::from_secs(5)))?;
    Ok(s)
}
fn rpc_timeout(req: &Value, timeout: Duration) -> io::Result<Value> {
    let mut s = connect()?;
    s.set_read_timeout(Some(timeout))?;
    wire::put(&mut s, req)?;
    let raw = wire::frame(&mut BufReader::new(s), wire::MAX_RESPONSE)?
        .ok_or_else(|| err("missing response"))?;
    Ok(serde_json::from_slice(&raw)?)
}
fn rpc(req: &Value) -> io::Result<Value> {
    rpc_timeout(req, Duration::from_secs(45))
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
    if args.mode == "--retire-old" {
        let summary = crate::retire::run(&root)?;
        return wire::put(&mut io::stdout().lock(), &summary);
    }
    // Each SSH operation has its own process. Enter once, before starting threads.
    // AF_UNIX then sees only SOCKET, not an arbitrarily long absolute home path.
    // All filesystem checks/locks/socket cleanup remain in the same private directory.
    let reexec = if args.mode == "--serve" && args.detach {
        Some(env::current_exe()?.canonicalize()?)
    } else {
        None
    };
    let dir = secure_root(&root, args.mode == "--serve")?;
    // SAFETY: the verified directory fd is live and no other thread changes the cwd.
    if unsafe { libc::fchdir(dir.as_raw_fd()) } != 0 {
        return Err(io::Error::last_os_error());
    }
    if let Some(exe) = reexec {
        return daemonize(&root, &exe);
    }
    match args.mode.as_str() {
        "--serve" => serve(),
        "--health" => wire::put(
            &mut io::stdout().lock(),
            &rpc(&request("daemon/health", json!({})))?,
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
            wire::put(&mut io::stdout().lock(), &rpc(&req)?)
        }
        "--subscribe" => {
            let mut s = connect()?;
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
fn daemonize(root: &Path, exe: &Path) -> io::Result<()> {
    let ready = || {
        rpc_timeout(
            &request("daemon/health", json!({})),
            Duration::from_millis(550),
        )
        .is_ok_and(|r| r["result"]["implementation"] == "termkite-rust-preview")
    };
    if ready() {
        return Ok(());
    }
    let mut cmd = Command::new(exe);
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
pub(crate) fn lock_runtime(create: bool) -> io::Result<File> {
    let lock = OpenOptions::new()
        .create(create)
        .truncate(false)
        .read(true)
        .write(true)
        .mode(0o600)
        .custom_flags(libc::O_NOFOLLOW | libc::O_NONBLOCK)
        .open(LOCK_FILE)?;
    let md = lock.metadata()?;
    if !md.is_file()
        || md.uid() != unsafe { libc::geteuid() }
        || md.nlink() != 1
        || md.mode() & 0o077 != 0
    {
        return Err(err("unsafe lock file"));
    }
    // SAFETY: lock holds an open file descriptor for the duration of the call.
    if unsafe { libc::flock(lock.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) } != 0 {
        return Err(err("preview already running or lock unavailable"));
    }
    // Cleanup may have unlinked an old lock between open and flock.
    let current = fs::symlink_metadata(LOCK_FILE)?;
    if current.dev() != md.dev() || current.ino() != md.ino() || current.nlink() != 1 {
        return Err(err("runtime lock changed"));
    }
    Ok(lock)
}

pub(crate) fn remove_stale_socket() -> io::Result<()> {
    let path = PathBuf::from(SOCKET);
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
    Ok(())
}

fn serve() -> io::Result<()> {
    let _lock = lock_runtime(true)?;
    remove_stale_socket()?;
    let path = PathBuf::from(SOCKET);
    let listener = UnixListener::bind(&path)?;
    let _cleanup = OwnedSocket(path.clone());
    fs::set_permissions(&path, fs::Permissions::from_mode(0o600))?;
    listener.set_nonblocking(true)?;
    let hub =
        Hub::with_policy(crate::state::LifecyclePolicy::persistent()).map_err(io::Error::other)?;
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
    // BSD/macOS inherits O_NONBLOCK from the listener onto accepted sockets.
    socket.set_nonblocking(false)?;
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
                let _sub_guard = hub.subscribe_guard();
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
        let write_res = wire::put(&mut socket, &reply);
        wire::after_reply(&hub, &reply);
        write_res?;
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
        let dir = fs::canonicalize("/tmp")
            .unwrap()
            .join(format!("tk-root-{}", u64::from_ne_bytes(id)));
        fs::DirBuilder::new().mode(0o700).create(&dir).unwrap();
        let good = dir.join("cache").join("r".repeat(120)).join("runtime");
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
