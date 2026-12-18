"""Build-side tooling only. Runtime installation requires SSH and signed APK bytes, not Python."""
import argparse
import hashlib
import json
from pathlib import Path
import platform
import re
import struct
import subprocess

TARGETS = {
    "linux-x86_64": "x86_64-unknown-linux-musl", "linux-aarch64": "aarch64-unknown-linux-musl",
    "darwin-x86_64": "x86_64-apple-darwin", "darwin-aarch64": "aarch64-apple-darwin",
}
MAX = 64 * 1024 * 1024
WIRE = 1
IMPL = "termkite-rust-preview"


def require(ok, why):
    if not ok:
        raise ValueError(why)


def host():
    cpu = platform.machine().lower()
    key = platform.system().lower() + "-" + {"arm64": "aarch64", "amd64": "x86_64"}.get(cpu, cpu)
    require(key in TARGETS, "unsupported host OS/CPU")
    return key


def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args])


def revision(rev):
    require(re.fullmatch(r"[0-9a-f]{40}", rev), "a trusted full Git commit ID is required")
    return rev


def read(p, limit):
    require(not p.is_symlink() and p.is_file() and p.stat().st_size <= limit, "invalid artifact file")
    with p.open("rb") as f:
        data = f.read(limit+1)
    require(0 < len(data) <= limit, "invalid artifact size")
    return data


def inspect(data, key):
    require(key in TARGETS and 64 <= len(data) <= MAX, "unsupported artifact")
    if key.startswith("linux-"):
        require(data[:7] == b"\x7fELF\x02\x01\x01", "expected 64-bit little-endian ELF")
        kind, cpu = struct.unpack_from("<HH", data, 16)
        require(kind in (2, 3) and cpu == (62 if key.endswith("x86_64") else 183), "incorrect ELF architecture")
        phoff = struct.unpack_from("<Q", data, 32)[0]
        stride, count = struct.unpack_from("<HH", data, 54)
        require(stride == 56 and 0 < count <= 1024 and phoff + count * stride <= len(data), "invalid ELF headers")
        executable = False
        for i in range(count):
            typ, flags, pos, _, _, size, _, _ = struct.unpack_from("<IIQQQQQQ", data, phoff + i*stride)
            require(typ != 3, "host bundle requires static Linux ELF without interpreter")
            if typ in (1, 2):
                require(pos + size <= len(data), "invalid ELF segment")
            if typ == 1 and size and flags & 1:
                executable = True
            if typ == 2:
                require(size % 16 == 0, "invalid ELF dynamic section")
                require(not any(struct.unpack_from("<q",data,n)[0] == 1 for n in range(pos,pos+size,16)), "dynamic Linux dependency")
        require(executable, "no executable segment")
    else:
        magic, cpu, _, kind = struct.unpack_from("<IIII", data)
        require((magic, kind) == (0xfeedfacf, 2) and cpu == (0x01000007 if key.endswith("x86_64") else 0x0100000c), "incorrect Mach-O architecture or file type")
    return hashlib.sha256(data).hexdigest()


def verify_probe(binary):
    out = subprocess.run([str(binary.resolve()), "--probe"], check=True, capture_output=True, timeout=15)
    p = json.loads(out.stdout)
    require(p.get("implementation") == IMPL and type(p.get("version")) is int and p["version"] == WIRE
            and isinstance(p.get("installed"), list) and isinstance(p.get("acp_providers"), list)
            and type(p.get("acp_config_error")) is bool, "unexpected offline host handshake")


def metadata(data, key, commit):
    return dict(schema=1, wire=WIRE, implementation=IMPL, key=key, target=TARGETS[key],
                source_commit=revision(commit), size=len(data), sha256=inspect(data, key))


def pack(binary, key, commit, out):
    require(host() == key, "package on matching native OS/CPU only")
    data = read(binary, MAX)
    manifest = metadata(data,key,commit)
    verify_probe(binary)
    out.mkdir(parents=True, exist_ok=False)
    (out/"binary").write_bytes(data)
    (out/"manifest.json").write_text(json.dumps(manifest,sort_keys=True)+"\n")


def stage(artifacts, commit, out):
    require(not artifacts.is_symlink(), "unexpected artifact directory")
    expected = {"termkite-host-"+k for k in TARGETS}
    require({p.name for p in artifacts.iterdir()} == expected, "expected exactly four same-run target artifacts")
    verified = []
    for k in TARGETS:
        base = artifacts/("termkite-host-"+k)
        require(not base.is_symlink() and {p.name for p in base.iterdir()} == {"binary","manifest.json"}, "unexpected artifact members")
        data=read(base/"binary", MAX)
        manifest=json.loads(read(base/"manifest.json", 4096))
        require(manifest == metadata(data,k,commit), "artifact commit/architecture/size/checksum mismatch")
        verified.append((k, data, manifest["sha256"]))
    out.mkdir(parents=True, exist_ok=False)
    for k, data, digest in verified:
        (out/k).write_bytes(data)
        (out/(k+".sha256")).write_text(digest+"\n",encoding="ascii")


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest="action",required=True)
    p=sub.add_parser("pack")
    p.add_argument("--key",choices=TARGETS,required=True)
    s=sub.add_parser("stage"); s.add_argument("--artifacts",type=Path,required=True)
    for cmd in [p,s]:
        cmd.add_argument("--commit",required=True); cmd.add_argument("--out",type=Path,required=True)
    args=parser.parse_args()
    repo=Path(__file__).resolve().parents[2]
    if git(repo,"rev-parse","HEAD").decode().strip() != revision(args.commit):
        raise SystemExit("checkout and requested Git commit differ")
    if args.action == "pack":
        binary = repo/"remote-daemon"/"target"/TARGETS[args.key]/"release"/"termkite-daemon"
        pack(binary,args.key,args.commit,args.out)
    else:
        stage(args.artifacts,args.commit,args.out)


if __name__ == "__main__":
    main()
