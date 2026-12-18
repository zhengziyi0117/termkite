//! Foreground loopback relay for one SSH channel; no provider, persistence, config, or UDS.
//! TKRL v1: magic+u16 bound port, then big-endian u16 frames (1..=16384 raw payload).
//! OPEN and DONE delimit one client; zero half-closes the sender; ABORT rejects a client.
//! Peers are served sequentially. EOF of the SSH channel always closes the listener.
use std::{
    io::{self, Read, Write},
    net::{Ipv4Addr, Shutdown, TcpListener, TcpStream},
    os::fd::AsRawFd,
    time::Duration,
};
pub const MAGIC: &[u8; 5] = b"TKRL\x01";
pub const MAX: usize = 16384;
pub const OPEN: u16 = 65535;
pub const DONE: u16 = 65534;
pub const ABORT: u16 = 65533;
fn bad() -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, "invalid loopback frame")
}
fn header(out: &mut impl Write, n: u16) -> io::Result<()> {
    out.write_all(&n.to_be_bytes())?;
    out.flush()
}
fn poll_pair(fd: i32) -> io::Result<(bool, bool)> {
    let mut fds = [
        libc::pollfd {
            fd: 0,
            events: libc::POLLIN,
            revents: 0,
        },
        libc::pollfd {
            fd,
            events: libc::POLLIN,
            revents: 0,
        },
    ];
    loop {
        let n = unsafe { libc::poll(fds.as_mut_ptr(), 2, -1) };
        if n >= 0 {
            return Ok((fds[0].revents != 0, fds[1].revents != 0));
        }
        let e = io::Error::last_os_error();
        if e.kind() != io::ErrorKind::Interrupted {
            return Err(e);
        }
    }
}
fn peer(mut sock: TcpStream, input: &mut impl Read, output: &mut impl Write) -> io::Result<()> {
    sock.set_write_timeout(Some(Duration::from_secs(5)))?;
    header(output, OPEN)?;
    let (mut local_eof, mut ssh_eof) = (false, false);
    let mut buf = [0u8; MAX];
    while !(local_eof && ssh_eof) {
        let (ssh, net) = poll_pair(if local_eof { -1 } else { sock.as_raw_fd() })?;
        if ssh {
            let mut h = [0; 2];
            input.read_exact(&mut h)?;
            let n = u16::from_be_bytes(h);
            match n {
                ABORT => break,
                0 if !ssh_eof => {
                    ssh_eof = true;
                    sock.shutdown(Shutdown::Write)?;
                }
                1..=16384 if !ssh_eof => {
                    let data = &mut buf[..n as usize];
                    input.read_exact(data)?;
                    sock.write_all(data)?;
                }
                _ => return Err(bad()),
            }
        }
        if net && !local_eof {
            let n = sock.read(&mut buf)?;
            local_eof = n == 0;
            output.write_all(&(n as u16).to_be_bytes())?;
            output.write_all(&buf[..n])?;
            output.flush()?;
        }
    }
    header(output, DONE)
}
pub fn serve(port: u16) -> io::Result<()> {
    if port != 0 && port < 1024 {
        return Err(bad());
    }
    let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, port))?;
    // File handles, not buffered stdin: poll() must see all pending protocol bytes.
    let mut input = unsafe {
        std::fs::File::from(std::os::fd::BorrowedFd::borrow_raw(0).try_clone_to_owned()?)
    };
    let mut out = io::stdout().lock();
    out.write_all(MAGIC)?;
    out.write_all(&listener.local_addr()?.port().to_be_bytes())?;
    out.flush()?;
    loop {
        let (stdin_ready, net) = poll_pair(listener.as_raw_fd())?;
        if stdin_ready {
            let mut byte = [0];
            return if input.read(&mut byte)? == 0 {
                Ok(())
            } else {
                Err(bad())
            };
        }
        if net {
            let (sock, endpoint) = listener.accept()?;
            if endpoint.ip().is_loopback() {
                peer(sock, &mut input, &mut out)?;
            }
        }
    }
}
