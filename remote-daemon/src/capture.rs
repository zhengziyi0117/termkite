//! Bounded output from fixed, trusted host utilities. Never forward their stderr.
use std::{
    io::{self, Read},
    os::unix::io::AsRawFd,
    process::{Child, Command, Stdio},
    time::{Duration, Instant},
};

const UNAVAILABLE: &str = "host utility unavailable";
pub(crate) const OVERSIZED: &str = "oversized host output";

struct Guard(Child);
impl Drop for Guard {
    fn drop(&mut self) {
        let _ = self.0.kill();
        let _ = self.0.wait();
    }
}
pub(crate) fn capture(
    cmd: &mut Command,
    max: usize,
    timeout: Duration,
) -> Result<Vec<u8>, &'static str> {
    let mut child = Guard(
        cmd.stdin(Stdio::null())
            .stderr(Stdio::null())
            .stdout(Stdio::piped())
            .spawn()
            .map_err(|_| UNAVAILABLE)?,
    );
    let mut out = child.0.stdout.take().ok_or(UNAVAILABLE)?;
    let fd = out.as_raw_fd();
    // SAFETY: stdout is exclusively owned here; preserve flags and stop even on a stalled child.
    let flags = unsafe { libc::fcntl(fd, libc::F_GETFL) };
    if flags < 0 || unsafe { libc::fcntl(fd, libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
        return Err(UNAVAILABLE);
    }
    let mut data = Vec::new();
    let mut buf = [0u8; 8192];
    let mut eof = false;
    let until = Instant::now() + timeout;
    while Instant::now() < until {
        if !eof {
            match out.read(&mut buf) {
                Ok(0) => eof = true,
                Ok(n) => {
                    if data.len() + n > max {
                        return Err(OVERSIZED);
                    }
                    data.extend_from_slice(&buf[..n]);
                    continue;
                }
                Err(e)
                    if matches!(
                        e.kind(),
                        io::ErrorKind::WouldBlock | io::ErrorKind::Interrupted
                    ) => {}
                _ => return Err(UNAVAILABLE),
            }
        }
        if eof {
            if let Some(status) = child.0.try_wait().map_err(|_| UNAVAILABLE)? {
                if !status.success() {
                    return Err(UNAVAILABLE);
                }
                return Ok(data);
            }
        }
        std::thread::sleep(Duration::from_millis(10));
    }
    Err(UNAVAILABLE)
}
