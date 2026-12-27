"""Developer-only offline first install from an explicitly trusted full Git commit.
No URL, binary path, arbitrary install root, sudo or running service is accepted.
"""
import argparse
import os
from pathlib import Path
import secrets
import stat
import subprocess
import tempfile
from bundle import MAX, TARGETS, git, host, inspect, read, require, revision, verify_probe


def install(data, key, home):
    digest = inspect(data, key)
    flags = os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW
    require(home.is_absolute(), "HOME must be absolute")
    fd = os.open(home, flags)
    try:
        names = [".local", "lib", "termkite", "managed", "rust-v1", digest]
        for part in [None, *names]:
            if part is not None:
                try: os.mkdir(part, 0o700, dir_fd=fd)
                except FileExistsError: pass
                child = os.open(part, flags, dir_fd=fd)
                os.close(fd); fd = child
            m = os.fstat(fd)
            mask = 0o077 if part in ("termkite", "managed", "rust-v1", digest) else 0o022
            require(m.st_uid == os.getuid() and not (m.st_mode & mask), "unsafe installation directory")
        tmp = ".install-" + secrets.token_hex(12)
        newfd = os.open(tmp,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o700,dir_fd=fd)
        try:
            with os.fdopen(newfd,"wb") as fp:
                fp.write(data); fp.flush(); os.fchmod(fp.fileno(),0o700); os.fsync(fp.fileno())
            try: os.link(tmp,"termkite-daemon",src_dir_fd=fd,dst_dir_fd=fd,follow_symlinks=False)
            except FileExistsError: pass
            existing = os.open("termkite-daemon",os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd)
            with os.fdopen(existing,"rb") as fp:
                m = os.fstat(fp.fileno())
                require(stat.S_ISREG(m.st_mode) and m.st_uid == os.getuid() and stat.S_IMODE(m.st_mode)==0o700
                        and m.st_size == len(data) and fp.read(MAX+1)==data,"unsafe or different existing binary; not replaced")
        finally:
            os.unlink(tmp,dir_fd=fd)
    finally: os.close(fd)
    return home.joinpath(*names,"termkite-daemon")


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--commit",required=True,help="trusted full SHA from an independent source")
    commit=revision(parser.parse_args().commit)
    repo=Path(__file__).resolve().parents[2]
    require(git(repo,"rev-parse",commit+"^{commit}").decode().strip()==commit,"unknown revision")
    key=host(); target=TARGETS[key]
    with tempfile.TemporaryDirectory(prefix="termkite-host-build-") as td:
        tmp=Path(td)
        # Materialize only ordinary daemon files from the exact Git object (never checkout files,
        # untracked build scripts, .cargo configs, symlinks, gitlinks or a pre-existing target).
        for line in git(repo,"ls-tree","-rz",commit,"remote-daemon").split(b"\0"):
            if not line: continue
            meta, raw=line.split(b"\t",1); mode, typ, oid=meta.split()
            path=Path(os.fsdecode(raw))
            require(mode in (b"100644",b"100755") and typ==b"blob" and not path.is_absolute()
                    and path.parts[0]=="remote-daemon" and ".." not in path.parts,"unexpected source entry")
            out=tmp/path; out.parent.mkdir(parents=True,exist_ok=True)
            out.write_bytes(git(repo,"cat-file","blob",oid.decode()))
        crate=tmp/"remote-daemon"
        subprocess.run(["cargo","build","--release","--frozen","--target",target,"--target-dir",str(tmp/"target")],cwd=crate,check=True)
        binary=tmp/"target"/target/"release/termkite-daemon"
        verify_probe(binary)
        installed=install(read(binary,MAX),key,Path(os.environ["HOME"]))
        print(installed)


if __name__=="__main__": main()
