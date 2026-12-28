//! Reclaim stopped runtimes. A sibling hash says nothing about release order.
use crate::transport::{self, LOCK_FILE};
use serde_json::{json, Value};
use std::{
    env,
    fs::{self, File, OpenOptions},
    io,
    os::{
        fd::AsRawFd,
        unix::fs::{MetadataExt, OpenOptionsExt},
    },
    path::{Path, PathBuf},
};

const MAX_SCAN_ENTRIES: usize = 64;

#[derive(Debug, Default)]
struct Summary {
    skipped_busy: Vec<String>,
    cleaned_roots: Vec<String>,
    cleaned_binaries: Vec<String>,
}

impl Summary {
    fn into_json(self) -> Value {
        json!({
            "retired": [],
            "draining": [],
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

fn is_hex_len(s: &str, len: usize) -> bool {
    s.len() == len
        && s.bytes()
            .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

fn installed_binary_parent(home: &Path, exe: &Path, root: &Path) -> Option<PathBuf> {
    let sha = exe.parent()?.file_name()?.to_str()?;
    if !is_hex_len(sha, 64) || root != home.join(".cache/termkite/managed/r1").join(&sha[..24]) {
        return None;
    }
    let bin = home.join(".local/lib/termkite/managed/rust-v1");
    if exe != bin.join(sha).join("termkite-daemon").canonicalize().ok()? {
        return None;
    }
    Some(bin)
}

fn fchdir(dir: &File) -> io::Result<()> {
    // SAFETY: caller passes a verified live directory fd; --retire-old is single-threaded.
    if unsafe { libc::fchdir(dir.as_raw_fd()) } != 0 {
        return Err(io::Error::last_os_error());
    }
    Ok(())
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

fn contains_only(dir: &Path, expected: &str) -> bool {
    let Ok(mut entries) = fs::read_dir(dir) else {
        return false;
    };
    matches!(entries.next(), Some(Ok(entry)) if entry.file_name() == expected)
        && entries.next().is_none()
}

fn clean_old_binary_dir(dir: &Path) -> io::Result<()> {
    let _pinned = transport::secure_root(dir, false)?;
    // In-progress installs, hard links and unrecognized files must all survive cleanup.
    let path = dir.join("termkite-daemon");
    let md = fs::symlink_metadata(&path)?;
    if !md.is_file()
        || md.uid() != unsafe { libc::geteuid() }
        || md.nlink() != 1
        || !contains_only(dir, "termkite-daemon")
    {
        return Err(io::Error::other("installation in use or unrecognized"));
    }
    fs::remove_file(path)?;
    fs::remove_dir(dir)
}

pub fn run(current_root: &Path) -> io::Result<Value> {
    let exe = env::current_exe()?.canonicalize()?;
    let layout = env::var_os("HOME")
        .and_then(|home| installed_binary_parent(Path::new(&home), &exe, current_root));
    let Some(bin_dir) = layout else {
        return Ok(Summary::default().into_json());
    };
    retire_in(current_root, &bin_dir)
}

fn retire_in(current_root: &Path, bin_dir: &Path) -> io::Result<Value> {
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

    let Ok(parent) = transport::secure_root(r1_dir, false) else {
        return Ok(summary.into_json());
    };
    let Ok(_bin) = transport::secure_root(bin_dir, false) else {
        return Ok(summary.into_json());
    };
    let binaries = sorted_matching_names(bin_dir, 64);
    let _cwd_guard = CwdGuard::capture()?;
    for name in sorted_matching_names(r1_dir, 24) {
        if name == current_short {
            continue;
        }
        let Ok(dir) = transport::secure_root(&r1_dir.join(&name), false) else {
            continue;
        };
        fchdir(&dir)?;
        // A missing lock may be a first launch. Never create one or send a lifecycle RPC.
        let lock = match transport::lock_runtime(false) {
            Ok(lock) => lock,
            Err(e) if e.kind() == io::ErrorKind::NotFound => continue,
            Err(_) => {
                summary.skipped_busy.push(name);
                continue;
            }
        };
        if transport::remove_stale_socket().is_err() || !contains_only(Path::new("."), LOCK_FILE) {
            continue;
        }

        // Keep the runtime locked until its binary has been handled. An installation
        // without a matching stopped runtime may still be between upload and launch.
        let mut matches = binaries.iter().filter(|sha| sha.starts_with(&name));
        if let Some(sha) = matches.next() {
            if matches.next().is_some() || clean_old_binary_dir(&bin_dir.join(sha)).is_err() {
                continue;
            }
            summary.cleaned_binaries.push(sha.clone());
        }
        let md = lock.metadata()?;
        if remove_lock_if_same(md.dev(), md.ino()) {
            fchdir(&parent)?;
            if fs::remove_dir(&name).is_ok() {
                summary.cleaned_roots.push(name);
            }
        }
    }

    Ok(summary.into_json())
}

// Test subprocesses must not inherit the temporary working directory or a
// runtime lock while a cleanup test is between fchdir and restoration.
#[cfg(test)]
pub(crate) static CWD_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

#[cfg(test)]
mod tests {
    use super::*;
    use std::os::unix::fs::{DirBuilderExt, PermissionsExt};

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

    #[test]
    fn ignores_custom_roots_and_missing_dirs() {
        let _guard = CWD_LOCK.lock().unwrap();
        let base = make_base();
        let custom = base.join("custom-root");
        let empty = run(&custom).unwrap();
        assert_eq!(empty["retired"], json!([]));
        assert!(!custom.exists());

        let cur_sha = "1".repeat(64);
        let missing_cur = base.join("r1").join(&cur_sha[..24]);
        let res = retire_in(&missing_cur, &base.join("rust-v1")).unwrap();
        assert_eq!(res["cleaned_roots"], json!([]));
        assert!(!missing_cur.exists());
        fs::remove_dir_all(base).unwrap();
    }

    #[test]
    fn refuses_to_pair_an_unrelated_root_with_installed_binaries() {
        let base = make_base();
        let sha = "9".repeat(64);
        let bin = base.join(".local/lib/termkite/managed/rust-v1");
        let exe = bin.join(&sha).join("termkite-daemon");
        mkdir_private(exe.parent().unwrap());
        fs::write(&exe, b"fixture").unwrap();
        let root = base.join(".cache/termkite/managed/r1").join(&sha[..24]);
        let legacy = base.join(".cache/termkite/r1").join(&sha[..24]);
        assert_eq!(installed_binary_parent(&base, &exe, &root), Some(bin));
        assert!(installed_binary_parent(&base, &exe, &legacy).is_none());
        assert!(
            installed_binary_parent(&base, &exe, &root.with_file_name("1".repeat(24))).is_none()
        );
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
        fs::write(extra_bin.join(".incoming.abc"), b"tmp").unwrap();
        fs::write(extra_bin.join("termkite-daemon"), b"old").unwrap();
        fs::write(extra_bin.join("keep-me.txt"), b"user").unwrap();
        std::os::unix::fs::symlink(&dead_bin, bin.join("4".repeat(64))).unwrap();

        let out = retire_in(&cur_root, &bin).unwrap();
        assert_eq!(out["cleaned_roots"], json!([&dead_sha[..24]]));
        assert_eq!(out["cleaned_binaries"], json!([&dead_sha]));
        assert!(!dead_root.exists());
        assert!(!dead_bin.exists());
        assert!(!cur_root.exists());
        assert!(cur_bin.exists());
        assert!(non_hex_dir.exists());
        assert!(extra_bin.join("keep-me.txt").exists());
        assert!(extra_bin.join("termkite-daemon").exists());
        assert!(extra_bin.join(".incoming.abc").exists());
        assert!(bin.join("4".repeat(64)).is_symlink());
        fs::remove_dir_all(base).unwrap();
    }

    #[test]
    fn skips_held_locks_and_incomplete_installs_then_reclaims_a_stopped_runtime() {
        let _guard = CWD_LOCK.lock().unwrap();
        let base = make_base();
        let r1 = base.join("r1");
        let bin = base.join("rust-v1");
        let current = "1".repeat(64);
        let sibling = "2".repeat(64);
        let short = &sibling[..24];
        let root = r1.join(short);
        let install = bin.join(&sibling);
        mkdir_private(&root);
        mkdir_private(&install);
        let exe = install.join("termkite-daemon");
        let upload = install.join(".incoming.abc");
        fs::write(&exe, b"bin").unwrap();
        let scan = || retire_in(&r1.join(&current[..24]), &bin).unwrap();
        assert_eq!(scan()["cleaned_roots"], json!([]));
        let lock = {
            let _cwd = CwdGuard::capture().unwrap();
            fchdir(&transport::secure_root(&root, false).unwrap()).unwrap();
            transport::lock_runtime(true).unwrap()
        };
        assert_eq!(scan()["skipped_busy"], json!([short]));
        assert!(exe.is_file());
        drop(lock);
        fs::write(&upload, b"tmp").unwrap();
        assert_eq!(scan()["cleaned_binaries"], json!([]));
        assert!(exe.is_file() && upload.is_file());
        fs::remove_file(upload).unwrap();
        let out = scan();
        assert_eq!(out["cleaned_roots"], json!([short]));
        assert_eq!(out["cleaned_binaries"], json!([sibling]));
        fs::remove_dir_all(base).unwrap();
    }
}
