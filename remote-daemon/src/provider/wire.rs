//! Bounded ACP JSON lines over a directly launched child. No shell, terminal or TCP listener.
use serde_json::Value;
use std::{
    io::{self, BufRead, BufReader, Read, Write},
    os::unix::{io::AsRawFd, process::CommandExt},
    path::Path,
    process::{Child, ChildStdin, ChildStdout, Command, Stdio},
    sync::Mutex,
    time::{Duration, Instant},
};

pub(super) const FRAME_LIMIT: usize = 1024 * 1024;
pub(crate) struct Pipe {
    input: Mutex<ChildStdin>,
    child: Mutex<Option<Child>>,
}

impl Pipe {
    /// Receives a command constructed by a trusted provider catalog, not a wire client.
    pub(crate) fn spawn(mut cmd: Command, cwd: &Path) -> Result<(Self, ChildStdout), String> {
        cmd.current_dir(cwd)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .process_group(0);
        let mut child = cmd
            .spawn()
            .map_err(|_| "could not launch provider executable")?;
        let input = child.stdin.take().unwrap();
        let out = child.stdout.take().unwrap();
        let pipe = Pipe {
            input: Mutex::new(input),
            child: Mutex::new(Some(child)),
        };
        let fd = pipe.input.lock().unwrap().as_raw_fd();
        // Pipe/file descriptors are owned by this object; preserve all unrelated flags.
        let flags = unsafe { libc::fcntl(fd, libc::F_GETFL) };
        if flags < 0 || unsafe { libc::fcntl(fd, libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
            return Err("failed to configure provider pipe".into());
        }
        Ok((pipe, out))
    }

    pub fn send(&self, msg: &Value) -> Result<(), String> {
        let mut bytes = serde_json::to_vec(msg).map_err(|_| "invalid provider message")?;
        if bytes.len() > FRAME_LIMIT {
            return Err("provider message too large".into());
        }
        bytes.push(b'\n');
        let mut input = self.input.lock().unwrap();
        let deadline = Instant::now() + Duration::from_secs(2);
        let mut rest = bytes.as_slice();
        while !rest.is_empty() && Instant::now() < deadline {
            match input.write(rest) {
                Ok(0) => break,
                Ok(n) => {
                    rest = &rest[n..];
                    continue;
                }
                Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
                Err(e) if e.kind() == io::ErrorKind::WouldBlock => {
                    let ms = deadline
                        .saturating_duration_since(Instant::now())
                        .as_millis() as i32;
                    let mut p = libc::pollfd {
                        fd: input.as_raw_fd(),
                        events: libc::POLLOUT,
                        revents: 0,
                    };
                    if unsafe { libc::poll(&mut p, 1, ms) } < 0
                        && io::Error::last_os_error().kind() != io::ErrorKind::Interrupted
                    {
                        break;
                    }
                }
                Err(_) => break,
            }
        }
        if !rest.is_empty() {
            // Never retry an ambiguous/partial request, or parse the next line as its suffix.
            self.stop();
            return Err("provider transport closed".into());
        }
        Ok(())
    }

    pub fn stop(&self) {
        if let Some(mut child) = self.child.lock().unwrap().take() {
            // Own a fresh child process group. Reap only after signalling to prevent PID reuse.
            unsafe {
                libc::kill(-(child.id() as i32), libc::SIGKILL);
            }
            let _ = child.kill();
            let _ = child.wait();
        }
    }
}
impl Drop for Pipe {
    fn drop(&mut self) {
        self.stop();
    }
}

pub(super) fn frame<R: BufRead>(r: &mut R) -> Option<Value> {
    let mut bytes = Vec::new();
    let n = r
        .take((FRAME_LIMIT + 2) as u64)
        .read_until(b'\n', &mut bytes)
        .ok()?;
    if n == 0 || n > FRAME_LIMIT + 1 || bytes.last() != Some(&b'\n') {
        return None;
    }
    let v: Value = serde_json::from_slice(&bytes).ok()?;
    v.is_object().then_some(v)
}
pub(crate) fn receive_object(out: ChildStdout, mut message: impl FnMut(Value) -> bool) {
    let mut r = BufReader::new(out);
    while let Some(v) = frame(&mut r) {
        if !message(v) {
            break;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;
    #[test]
    fn complete_bounded_objects_only() {
        let mut r = Cursor::new(b"{\"a\":1}\n{\"b\":2}\n");
        assert_eq!(frame(&mut r).unwrap()["a"], 1);
        assert_eq!(frame(&mut r).unwrap()["b"], 2);
        assert!(frame(&mut r).is_none());
        for bad in [&b"{}"[..], b"null\n", b"[]\n", b"{bad}\n"] {
            assert!(frame(&mut Cursor::new(bad)).is_none())
        }
        let huge = vec![b'x'; FRAME_LIMIT + 2];
        assert!(frame(&mut Cursor::new(huge)).is_none());
    }
}
