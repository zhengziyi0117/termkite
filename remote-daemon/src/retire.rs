//! Retire idle older Rust daemon instances, drain busy ones, and GC dead directories.
use crate::transport;
use serde_json::{json, Value};
use std::{
    collections::HashSet,
    env,
    fs::{self, File, OpenOptions},
    io,
    os::{
        fd::AsRawFd,
        unix::{
            fs::{FileTypeExt, MetadataExt, OpenOptionsExt},
            net::UnixStream,
        },
    },
    path::{Path, PathBuf},
    thread,
    time::{Duration, Instant},
};

const LOCK_FILE: &str = "rust-daemon.lock";
const MAX_SCAN_ENTRIES: usize = 64;
const RPC_TIMEOUT: Duration = Duration::from_millis(1500);
const EXIT_WAIT: Duration = Duration::from_millis(1500);
const EXIT_POLL: Duration = Duration::from_millis(50);

#[derive(Debug, Default)]
struct Summary {
    retired: Vec<String>,
    draining: Vec<String>,
    skipped_busy: Vec<String>,
    cleaned_roots: Vec<String>,
    cleaned_binaries: Vec<String>,
}

impl Summary {
    fn into_json(self) -> Value {
        json!({
            "retired": self.retired,
            "draining": self.draining,
            "skipped_busy": self.skipped_busy,
            "cleaned_roots": self.cleaned_roots,
            "cleaned_binaries": self.cleaned_binaries,
        })
    }
}

struct CwdGuard(File);
impl CwdGuard {
    fn capture() -> io::Result<Self> {
        let dir = OpenOptions::new()
            .read(true)
            .custom_flags(libc::O_DIRECTORY | libc::O_CLOEXEC)
            .open(".")?;
        Ok(Self(dir))
    }
}
impl Drop for CwdGuard {
    fn drop(&mut self) {
        // SAFETY: self.0 is a live directory fd opened with O_DIRECTORY.
        unsafe {
            let _ = libc::fchdir(self.0.as_raw_fd());
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum RetireOutcome {
    Retired,
    Draining,
    SkippedBusy,
}

fn is_hex_len(s: &str, len: usize) -> bool {
    s.len() == len
        && s.bytes()
            .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

fn detect_installed_binary_parent(current_short: &str) -> Option<(PathBuf, String)> {
    let exe = env::current_exe().ok()?.canonicalize().ok()?;
    if exe.file_name()?.to_str()? != "termkite-daemon" {
        return None;
    }
    let sha_dir = exe.parent()?;
    let sha_name = sha_dir.file_name()?.to_str()?;
    if !is_hex_len(sha_name, 64) || !sha_name.starts_with(current_short) {
        return None;
    }
    let rust_v1 = sha_dir.parent()?;
    if rust_v1.file_name()?.to_str()? != "rust-v1" {
        return None;
    }
    Some((rust_v1.to_path_buf(), sha_name.to_owned()))
}

fn fchdir(dir: &File) -> io::Result<()> {
    // SAFETY: caller passes a verified live directory fd; --retire-old is single-threaded.
    if unsafe { libc::fchdir(dir.as_raw_fd()) } != 0 {
        return Err(io::Error::last_os_error());
    }
    Ok(())
}

fn try_lock_nonblock(file: &File) -> bool {
    // SAFETY: file is an open regular file descriptor.
    unsafe { libc::flock(file.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) == 0 }
}

fn is_legacy_busy(health: &Value, sessions: &Value) -> bool {
    if health["pending_count"].as_u64().unwrap_or(0) > 0 {
        return true;
    }
    let Some(items) = sessions["items"].as_array() else {
        return true;
    };
    if health["session_count"].as_u64().unwrap_or(0) > items.len() as u64 {
        return true;
    }
    items.iter().any(|item| {
        matches!(
            item["status"].as_str(),
            Some("starting" | "working" | "waiting")
        ) || item["running_activities"].as_u64().unwrap_or(0) > 0
    })
}

fn remove_socket_if_present() -> bool {
    match fs::symlink_metadata(transport::SOCKET) {
        Ok(md) if md.file_type().is_socket() => fs::remove_file(transport::SOCKET).is_ok(),
        Ok(_) => false,
        Err(e) if e.kind() == io::ErrorKind::NotFound => true,
        Err(_) => false,
    }
}

fn remove_lock_if_same(expected_dev: u64, expected_ino: u64) -> bool {
    match fs::symlink_metadata(LOCK_FILE) {
        Ok(md)
            if md.is_file()
                && md.dev() == expected_dev
                && md.ino() == expected_ino
                && md.nlink() == 1 =>
        {
            fs::remove_file(LOCK_FILE).is_ok()
        }
        Err(e) if e.kind() == io::ErrorKind::NotFound => true,
        _ => false,
    }
}

fn retire_live_sibling() -> RetireOutcome {
    let drain_req = transport::request("daemon/drain", json!({}));
    match transport::rpc_timeout(&drain_req, RPC_TIMEOUT) {
        Ok(resp) if resp.get("error").is_none_or(Value::is_null) => {
            if resp["result"]["shutting_down"] == true {
                RetireOutcome::Retired
            } else if resp["result"]["draining"] == true {
                RetireOutcome::Draining
            } else {
                RetireOutcome::SkippedBusy
            }
        }
        Ok(resp) if resp.get("error").is_some_and(Value::is_object) => retire_legacy_sibling(),
        _ => RetireOutcome::SkippedBusy,
    }
}

fn retire_legacy_sibling() -> RetireOutcome {
    let health = match transport::rpc_timeout(
        &transport::request("daemon/health", json!({})),
        RPC_TIMEOUT,
    ) {
        Ok(v) if v.get("error").is_none_or(Value::is_null) => v,
        _ => return RetireOutcome::SkippedBusy,
    };
    if health["result"]["implementation"] != "termkite-rust-preview" {
        return RetireOutcome::SkippedBusy;
    }
    let sessions = match transport::rpc_timeout(
        &transport::request("daemon/list_sessions", json!({})),
        RPC_TIMEOUT,
    ) {
        Ok(v) if v.get("error").is_none_or(Value::is_null) => v,
        _ => return RetireOutcome::SkippedBusy,
    };
    if !sessions["result"]["items"].is_array()
        || is_legacy_busy(&health["result"], &sessions["result"])
    {
        return RetireOutcome::SkippedBusy;
    }
    match transport::rpc_timeout(
        &transport::request("daemon/shutdown", json!({})),
        RPC_TIMEOUT,
    ) {
        Ok(v)
            if v.get("error").is_none_or(Value::is_null)
                && v["result"]["shutting_down"] == true =>
        {
            RetireOutcome::Retired
        }
        _ => RetireOutcome::SkippedBusy,
    }
}

fn wait_for_exit(lock: &File) -> bool {
    let deadline = Instant::now() + EXIT_WAIT;
    loop {
        if try_lock_nonblock(lock) {
            return true;
        }
        if Instant::now() >= deadline {
            return false;
        }
        thread::sleep(EXIT_POLL);
    }
}

fn sorted_matching_names(dir: &Path, expected_len: usize) -> Vec<String> {
    let Ok(rd) = fs::read_dir(dir) else {
        return Vec::new();
    };
    let mut names = Vec::new();
    for entry in rd.flatten() {
        if let Ok(name) = entry.file_name().into_string() {
            if is_hex_len(&name, expected_len) {
                names.push(name);
            }
        }
    }
    names.sort();
    names.truncate(MAX_SCAN_ENTRIES);
    names
}

fn is_cleanable_binary_file(name: &str) -> bool {
    name == "termkite-daemon" || name.starts_with(".incoming.") || name.starts_with(".install-")
}

fn clean_old_binary_dir(dir: &Path, euid: u32) -> bool {
    let Ok(rd) = fs::read_dir(dir) else {
        return false;
    };
    for entry in rd.flatten() {
        let Ok(name) = entry.file_name().into_string() else {
            return false;
        };
        if !is_cleanable_binary_file(&name) {
            return false;
        }
        let path = entry.path();
        let Ok(md) = fs::symlink_metadata(&path) else {
            return false;
        };
        if !md.is_file() || md.uid() != euid {
            return false;
        }
        if fs::remove_file(&path).is_err() {
            return false;
        }
    }
    fs::remove_dir(dir).is_ok()
}

pub fn run(current_root: &Path) -> io::Result<Value> {
    let short = current_root
        .file_name()
        .and_then(|n| n.to_str())
        .filter(|n| is_hex_len(n, 24));
    let layout = short.and_then(detect_installed_binary_parent);
    let layout_ref = layout
        .as_ref()
        .map(|(dir, sha)| (dir.as_path(), sha.as_str()));
    retire_in(current_root, layout_ref)
}

fn retire_in(current_root: &Path, binary_layout: Option<(&Path, &str)>) -> io::Result<Value> {
    let mut summary = Summary::default();
    if !current_root.is_absolute() {
        return Ok(summary.into_json());
    }
    let Some(current_short) = current_root
        .file_name()
        .and_then(|n| n.to_str())
        .filter(|n| is_hex_len(n, 24))
    else {
        return Ok(summary.into_json());
    };
    let Some(r1_dir) = current_root.parent() else {
        return Ok(summary.into_json());
    };
    if r1_dir.file_name().and_then(|n| n.to_str()) != Some("r1") {
        return Ok(summary.into_json());
    }

    let _cwd_guard = CwdGuard::capture()?;
    let euid = unsafe { libc::geteuid() };
    let mut live_prefixes = HashSet::new();
    let mut existing_r1_prefixes = HashSet::new();

    if fs::symlink_metadata(r1_dir).is_ok() {
        if let Ok(r1_dir_fd) = transport::secure_root(r1_dir, false) {
            for name in sorted_matching_names(r1_dir, 24) {
                if name == current_short {
                    continue;
                }
                existing_r1_prefixes.insert(name.clone());
                let sib_path = r1_dir.join(&name);
                let Ok(sib_dir_fd) = transport::secure_root(&sib_path, false) else {
                    live_prefixes.insert(name);
                    continue;
                };
                if fchdir(&sib_dir_fd).is_err() {
                    live_prefixes.insert(name);
                    continue;
                }
                let lock_res = OpenOptions::new()
                    .read(true)
                    .write(true)
                    .custom_flags(libc::O_NOFOLLOW | libc::O_NONBLOCK)
                    .open(LOCK_FILE);
                match lock_res {
                    Err(e) if e.kind() == io::ErrorKind::NotFound => {
                        let live_sock = fs::symlink_metadata(transport::SOCKET).is_ok_and(|m| {
                            m.file_type().is_socket()
                                && UnixStream::connect(transport::SOCKET).is_ok()
                        });
                        if live_sock {
                            live_prefixes.insert(name);
                        } else if remove_socket_if_present() {
                            drop(sib_dir_fd);
                            if fchdir(&r1_dir_fd).is_ok() && fs::remove_dir(&name).is_ok() {
                                existing_r1_prefixes.remove(&name);
                                summary.cleaned_roots.push(name);
                            }
                        } else {
                            live_prefixes.insert(name);
                        }
                    }
                    Err(_) => {
                        live_prefixes.insert(name);
                    }
                    Ok(lock) => {
                        let safe_lock = lock.metadata().ok().filter(|md| {
                            md.is_file()
                                && md.uid() == euid
                                && md.nlink() == 1
                                && md.mode() & 0o077 == 0
                        });
                        let Some(md) = safe_lock else {
                            live_prefixes.insert(name);
                            let _ = fchdir(&r1_dir_fd);
                            continue;
                        };
                        let (dev, ino) = (md.dev(), md.ino());
                        if try_lock_nonblock(&lock) {
                            let ok = remove_socket_if_present() && remove_lock_if_same(dev, ino);
                            drop(lock);
                            drop(sib_dir_fd);
                            if ok && fchdir(&r1_dir_fd).is_ok() && fs::remove_dir(&name).is_ok() {
                                existing_r1_prefixes.remove(&name);
                                summary.cleaned_roots.push(name);
                            }
                        } else {
                            live_prefixes.insert(name.clone());
                            match retire_live_sibling() {
                                RetireOutcome::Retired => {
                                    summary.retired.push(name.clone());
                                    if wait_for_exit(&lock) {
                                        let ok = remove_socket_if_present()
                                            && remove_lock_if_same(dev, ino);
                                        drop(lock);
                                        drop(sib_dir_fd);
                                        if ok
                                            && fchdir(&r1_dir_fd).is_ok()
                                            && fs::remove_dir(&name).is_ok()
                                        {
                                            live_prefixes.remove(&name);
                                            existing_r1_prefixes.remove(&name);
                                            summary.cleaned_roots.push(name);
                                        }
                                    }
                                }
                                RetireOutcome::Draining => summary.draining.push(name),
                                RetireOutcome::SkippedBusy => summary.skipped_busy.push(name),
                            }
                        }
                    }
                }
                let _ = fchdir(&r1_dir_fd);
            }
        }
    }

    if let Some((rust_v1_dir, current_sha)) = binary_layout {
        if fs::symlink_metadata(rust_v1_dir).is_ok()
            && transport::secure_root(rust_v1_dir, false).is_ok()
        {
            for sha in sorted_matching_names(rust_v1_dir, 64) {
                if sha == current_sha {
                    continue;
                }
                let short = &sha[..24];
                if live_prefixes.contains(short) || existing_r1_prefixes.contains(short) {
                    continue;
                }
                let old_dir = rust_v1_dir.join(&sha);
                if transport::secure_root(&old_dir, false).is_err() {
                    continue;
                }
                if clean_old_binary_dir(&old_dir, euid) {
                    summary.cleaned_binaries.push(sha);
                }
            }
        }
    }

    Ok(summary.into_json())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::wire;
    use std::{
        io::BufReader,
        os::unix::{
            fs::{DirBuilderExt, PermissionsExt},
            net::UnixListener,
        },
        sync::{
            atomic::{AtomicBool, Ordering},
            Arc, Mutex,
        },
    };

    static CWD_LOCK: Mutex<()> = Mutex::new(());

    fn make_base() -> PathBuf {
        let mut id = [0u8; 8];
        getrandom::fill(&mut id).unwrap();
        let dir = fs::canonicalize("/tmp")
            .unwrap()
            .join(format!("tk-retire-{}", u64::from_ne_bytes(id)));
        fs::DirBuilder::new().mode(0o700).create(&dir).unwrap();
        dir
    }

    fn mkdir_private(path: &Path) {
        fs::DirBuilder::new()
            .recursive(true)
            .mode(0o700)
            .create(path)
            .unwrap();
        fs::set_permissions(path, fs::Permissions::from_mode(0o700)).unwrap();
    }

    struct LegacyServer {
        lock: File,
        stop: Arc<AtomicBool>,
        join: Option<thread::JoinHandle<()>>,
    }

    impl LegacyServer {
        fn start(dir: &Path, items: Value, pending_count: u64) -> Self {
            let _cwd = CwdGuard::capture().unwrap();
            let lock = OpenOptions::new()
                .create(true)
                .truncate(false)
                .read(true)
                .write(true)
                .mode(0o600)
                .custom_flags(libc::O_NOFOLLOW)
                .open(dir.join(LOCK_FILE))
                .unwrap();
            assert!(try_lock_nonblock(&lock));
            let dir_fd = transport::secure_root(dir, false).unwrap();
            fchdir(&dir_fd).unwrap();
            let listener = UnixListener::bind(transport::SOCKET).unwrap();
            fs::set_permissions(transport::SOCKET, fs::Permissions::from_mode(0o600)).unwrap();
            listener.set_nonblocking(true).unwrap();
            let stop = Arc::new(AtomicBool::new(false));
            let stop_bg = stop.clone();
            let sock_dir = dir.to_path_buf();
            let session_count = items.as_array().map_or(0, Vec::len);
            let join = thread::spawn(move || {
                while !stop_bg.load(Ordering::Acquire) {
                    match listener.accept() {
                        Ok((mut stream, _)) => {
                            stream
                                .set_read_timeout(Some(Duration::from_secs(2)))
                                .unwrap();
                            let Ok(Some(line)) = wire::frame(
                                &mut BufReader::new(stream.try_clone().unwrap()),
                                65536,
                            ) else {
                                continue;
                            };
                            let Ok((id, method, _)) = wire::decode(&line) else {
                                continue;
                            };
                            let reply = match method.as_str() {
                                "daemon/drain" => wire::error(id, -32000, "unsupported method"),
                                "daemon/health" => json!({
                                    "jsonrpc": "2.0", "id": id,
                                    "result": {
                                        "implementation": "termkite-rust-preview",
                                        "version": 1,
                                        "session_count": session_count,
                                        "pending_count": pending_count
                                    }
                                }),
                                "daemon/list_sessions" => json!({
                                    "jsonrpc": "2.0", "id": id,
                                    "result": { "items": items }
                                }),
                                "daemon/shutdown" => {
                                    stop_bg.store(true, Ordering::Release);
                                    json!({
                                        "jsonrpc": "2.0", "id": id,
                                        "result": { "shutting_down": true }
                                    })
                                }
                                _ => wire::error(id, -32000, "unsupported method"),
                            };
                            let _ = wire::put(&mut stream, &reply);
                        }
                        Err(e) if e.kind() == io::ErrorKind::WouldBlock => {
                            thread::sleep(Duration::from_millis(10));
                        }
                        Err(_) => break,
                    }
                }
                let _ = fs::remove_file(sock_dir.join(transport::SOCKET));
            });
            Self {
                lock,
                stop,
                join: Some(join),
            }
        }

        fn wait_stopped(mut self) {
            self.stop.store(true, Ordering::Release);
            if let Some(j) = self.join.take() {
                let _ = j.join();
            }
            drop(self.lock);
        }
    }

    #[test]
    fn ignores_custom_roots_and_missing_dirs() {
        let _guard = CWD_LOCK.lock().unwrap();
        let base = make_base();
        let custom = base.join("custom-root");
        let empty = retire_in(&custom, None).unwrap();
        assert_eq!(empty["retired"], json!([]));
        assert!(!custom.exists());

        let cur_sha = "1".repeat(64);
        let missing_cur = base.join("r1").join(&cur_sha[..24]);
        let res = retire_in(&missing_cur, Some((&base.join("rust-v1"), &cur_sha))).unwrap();
        assert_eq!(res["cleaned_roots"], json!([]));
        assert!(!missing_cur.exists());
        fs::remove_dir_all(base).unwrap();
    }

    #[test]
    fn cleans_dead_dirs_and_preserves_current_symlinks_and_unexpected_files() {
        let _guard = CWD_LOCK.lock().unwrap();
        let base = make_base();
        let r1 = base.join("r1");
        let bin = base.join("rust-v1");
        let cur_sha = "1".repeat(64);
        let dead_sha = "2".repeat(64);
        let keep_extra_sha = "3".repeat(64);
        let non_hex_dir = r1.join("not-a-sha-dir");
        let cur_root = r1.join(&cur_sha[..24]);
        let dead_root = r1.join(&dead_sha[..24]);
        let dead_bin = bin.join(&dead_sha);
        let extra_bin = bin.join(&keep_extra_sha);
        let cur_bin = bin.join(&cur_sha);
        for d in [
            &r1,
            &bin,
            &cur_bin,
            &dead_root,
            &dead_bin,
            &extra_bin,
            &non_hex_dir,
        ] {
            mkdir_private(d);
        }
        fs::write(dead_root.join(LOCK_FILE), b"").unwrap();
        fs::set_permissions(dead_root.join(LOCK_FILE), fs::Permissions::from_mode(0o600)).unwrap();
        fs::write(dead_bin.join("termkite-daemon"), b"old").unwrap();
        fs::write(dead_bin.join(".incoming.abc"), b"tmp").unwrap();
        fs::write(extra_bin.join("termkite-daemon"), b"old").unwrap();
        fs::write(extra_bin.join("keep-me.txt"), b"user").unwrap();
        std::os::unix::fs::symlink(&dead_bin, bin.join("4".repeat(64))).unwrap();

        let out = retire_in(&cur_root, Some((&bin, &cur_sha))).unwrap();
        assert_eq!(out["cleaned_roots"], json!([&dead_sha[..24]]));
        assert_eq!(out["cleaned_binaries"], json!([&dead_sha]));
        assert!(!dead_root.exists());
        assert!(!dead_bin.exists());
        assert!(!cur_root.exists());
        assert!(cur_bin.exists());
        assert!(non_hex_dir.exists());
        assert!(extra_bin.join("keep-me.txt").exists());
        assert!(bin.join("4".repeat(64)).is_symlink());
        fs::remove_dir_all(base).unwrap();
    }

    #[test]
    fn retires_idle_legacy_daemon_and_skips_busy_legacy_daemon() {
        let _guard = CWD_LOCK.lock().unwrap();
        let base = make_base();
        let r1 = base.join("r1");
        let bin = base.join("rust-v1");
        let cur_sha = "1".repeat(64);
        let idle_sha = "a".repeat(64);
        let busy_sha = "b".repeat(64);
        let act_sha = "c".repeat(64);
        let pend_sha = "d".repeat(64);
        let cur_root = r1.join(&cur_sha[..24]);
        for sha in [&idle_sha, &busy_sha, &act_sha, &pend_sha] {
            mkdir_private(&r1.join(&sha[..24]));
            mkdir_private(&bin.join(sha));
            fs::write(bin.join(sha).join("termkite-daemon"), b"bin").unwrap();
        }
        let idle_srv = LegacyServer::start(
            &r1.join(&idle_sha[..24]),
            json!([{"status": "done", "running_activities": 0}]),
            0,
        );
        let busy_srv = LegacyServer::start(
            &r1.join(&busy_sha[..24]),
            json!([{"status": "working", "running_activities": 0}]),
            0,
        );
        let act_srv = LegacyServer::start(
            &r1.join(&act_sha[..24]),
            json!([{"status": "done", "running_activities": 1}]),
            0,
        );
        let pend_srv = LegacyServer::start(
            &r1.join(&pend_sha[..24]),
            json!([{"status": "idle", "running_activities": 0}]),
            1,
        );

        let out = retire_in(&cur_root, Some((&bin, &cur_sha))).unwrap();
        // Release the lock held by the test thread only for idle_srv by checking it was stopped.
        assert_eq!(out["retired"], json!([&idle_sha[..24]]));
        assert_eq!(
            out["skipped_busy"],
            json!([&busy_sha[..24], &act_sha[..24], &pend_sha[..24]])
        );
        assert!(idle_srv.stop.load(Ordering::Acquire));
        assert!(!busy_srv.stop.load(Ordering::Acquire));
        assert!(!act_srv.stop.load(Ordering::Acquire));
        assert!(!pend_srv.stop.load(Ordering::Acquire));

        // After the test thread releases the lock fd for idle_srv, a follow-up GC removes its dirs.
        idle_srv.wait_stopped();
        let out2 = retire_in(&cur_root, Some((&bin, &cur_sha))).unwrap();
        assert_eq!(out2["cleaned_roots"], json!([&idle_sha[..24]]));
        assert_eq!(out2["cleaned_binaries"], json!([&idle_sha]));
        assert!(!r1.join(&idle_sha[..24]).exists());
        assert!(!bin.join(&idle_sha).exists());
        assert!(r1.join(&busy_sha[..24]).exists());
        assert!(bin.join(&busy_sha).exists());

        busy_srv.wait_stopped();
        act_srv.wait_stopped();
        pend_srv.wait_stopped();
        fs::remove_dir_all(base).unwrap();
    }
}
