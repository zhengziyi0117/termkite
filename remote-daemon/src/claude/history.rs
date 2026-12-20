//! Only the supported machine-readable Claude index; never inspect transcripts, jobs, or stdout logs.
use super::symbol;
use serde_json::{json, Value};
use std::{
    collections::{HashMap, HashSet},
    io::Read,
    os::unix::{io::AsRawFd, process::CommandExt},
    path::Path,
    process::Stdio,
    sync::{Mutex, OnceLock},
    thread,
    time::{Duration, Instant},
};

const CAP: usize = 1024 * 1024;
fn query(cwd: &Path, help: bool) -> Result<Vec<u8>, String> {
    let mut cmd = crate::catalog::native_command("claude")?;
    cmd.arg("agents");
    if help {
        cmd.arg("--help");
    } else {
        cmd.args(["--json", "--all", "--cwd"]).arg(cwd);
    }
    cmd.current_dir(cwd)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .process_group(0);
    let mut child = cmd
        .spawn()
        .map_err(|_| "Claude session index unavailable")?;
    let mut out = child.stdout.take().unwrap();
    let until = Instant::now() + Duration::from_secs(4);
    let result = (|| {
        let fd = out.as_raw_fd();
        let flags = unsafe { libc::fcntl(fd, libc::F_GETFL) };
        if flags < 0 || unsafe { libc::fcntl(fd, libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
            return Err("Claude index IO unavailable");
        }
        let mut answer = Vec::new();
        let mut buf = [0u8; 4096];
        loop {
            if Instant::now() >= until {
                return Err("Claude index timeout");
            }
            match out.read(&mut buf) {
                Ok(0) => break,
                Ok(n) if answer.len() + n <= CAP => answer.extend_from_slice(&buf[..n]),
                Ok(_) => return Err("Claude index too large"),
                Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
                Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                    let mut p = libc::pollfd {
                        fd,
                        events: libc::POLLIN,
                        revents: 0,
                    };
                    let ms = until.saturating_duration_since(Instant::now()).as_millis() as i32;
                    unsafe {
                        libc::poll(&mut p, 1, ms);
                    }
                }
                Err(_) => return Err("Claude index unavailable"),
            }
        }
        while Instant::now() < until {
            match child.try_wait() {
                Ok(Some(rc)) if rc.success() => return Ok(answer),
                Ok(Some(_)) => return Err("Claude index unavailable"),
                Ok(None) => thread::sleep(Duration::from_millis(10)),
                Err(_) => return Err("Claude index unavailable"),
            }
        }
        Err("Claude index timeout")
    })();
    if child.try_wait().ok().flatten().is_none() {
        // The unreaped child owns this fresh process group.
        unsafe {
            libc::kill(-(child.id() as i32), libc::SIGKILL);
        }
        let _ = child.kill();
        let _ = child.wait();
    }
    result.map_err(str::to_owned)
}

pub(super) fn supported(cwd: &Path) -> bool {
    query(cwd, true)
        .ok()
        .and_then(|v| String::from_utf8(v).ok())
        .is_some_and(|s| {
            ["--json", "--all", "--cwd"].iter().all(|k| {
                s.split(|c: char| c.is_whitespace() || c == ',' || c == '=')
                    .any(|v| v == *k)
            })
        })
}
fn uuid(id: &str) -> bool {
    id.len() == 36
        && id.bytes().enumerate().all(|(i, b)| {
            if [8, 13, 18, 23].contains(&i) {
                b == b'-'
            } else {
                b.is_ascii_hexdigit()
            }
        })
}
struct Entry {
    id: String,
    title: Option<String>,
    state: String,
}
fn entries(cwd: &Path, arr: &Value) -> Result<Vec<Entry>, String> {
    let a = arr
        .as_array()
        .filter(|a| a.len() <= 2048)
        .ok_or("invalid Claude index")?;
    let mut counts = HashMap::new();
    for row in a {
        if let Some(id) = row["sessionId"].as_str() {
            *counts.entry(id).or_insert(0) += 1;
        }
    }
    let mut out = Vec::new();
    for row in a {
        let Some(id) =
            symbol(&row["sessionId"], 36).filter(|v| uuid(v) && counts.get(*v) == Some(&1))
        else {
            continue;
        };
        if row["kind"] != "background"
            || row["cwd"].as_str() != cwd.to_str()
            || !matches!(row["state"].as_str(), Some("done" | "stopped" | "failed"))
            || !row["pid"].is_null()
            || !row["status"].is_null()
            || !row["waitingFor"].is_null()
        {
            continue;
        }
        let Some(start) = row["startedAt"].as_u64() else {
            continue;
        };
        let state = row["state"].as_str().unwrap_or_default().to_owned();
        let title = symbol(&row["name"], 200).map(str::to_owned);
        out.push((
            start,
            Entry {
                id: id.to_owned(),
                title,
                state,
            },
        ));
    }
    out.sort_by_key(|(started, _)| std::cmp::Reverse(*started));
    out.truncate(128);
    Ok(out.into_iter().map(|(_, entry)| entry).collect())
}
fn rows(cwd: &Path, arr: &Value) -> Result<Vec<Value>, String> {
    Ok(entries(cwd, arr)?
        .into_iter()
        .map(|entry| {
            json!({
                "id": entry.id,
                "title": entry.title.as_deref().unwrap_or("Claude Code"),
                "cwd": cwd,
                "status": entry.state,
            })
        })
        .collect())
}
pub(super) fn list(cwd: &Path) -> Result<Value, String> {
    if !supported(cwd) {
        return Err("installed Claude CLI does not advertise a scoped session index".into());
    }
    let v =
        serde_json::from_slice(&query(cwd, false)?).map_err(|_| "invalid Claude session index")?;
    Ok(json!({"sessions":rows(cwd,&v)?}))
}
pub(super) struct Claim(String);
fn claims() -> &'static Mutex<HashSet<String>> {
    static ACTIVE: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();
    ACTIVE.get_or_init(Default::default)
}
impl Drop for Claim {
    fn drop(&mut self) {
        claims().lock().unwrap().remove(&self.0);
    }
}
pub(super) fn claim(cwd: &Path, id: &str) -> Result<(Claim, Option<String>), String> {
    if !uuid(id) {
        return Err("expected a full Claude session UUID".into());
    }
    if !supported(cwd) {
        return Err("installed Claude CLI does not advertise a scoped session index".into());
    }
    let v =
        serde_json::from_slice(&query(cwd, false)?).map_err(|_| "invalid Claude session index")?;
    let entry = entries(cwd, &v)?
        .into_iter()
        .find(|entry| entry.id == id)
        .ok_or_else(|| "no confirmed, stopped Claude session in this project".to_owned())?;
    if !claims().lock().unwrap().insert(id.to_owned()) {
        return Err("Claude session already in use".into());
    }
    Ok((Claim(id.into()), entry.title))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_exact_stopped_unique_project_sessions() {
        let cwd = Path::new("/demo");
        let id = "deadbeef-aaaa-4444-9999-aaaaaaaaaaaa";
        let base =
            json!({"cwd":"/demo","kind":"background","sessionId":id,"state":"done","startedAt":1});
        assert_eq!(rows(cwd, &json!([base])).unwrap().len(), 1);
        for (k, v) in [
            ("cwd", json!("/other")),
            ("kind", json!("interactive")),
            ("state", json!("working")),
            ("pid", json!(30)),
            ("status", json!("idle")),
            ("sessionId", json!("short")),
        ] {
            let mut wrong = base.clone();
            wrong[k] = v;
            assert!(rows(cwd, &json!([wrong])).unwrap().is_empty());
        }
        assert!(rows(cwd, &json!([base, base])).unwrap().is_empty());
    }
}
