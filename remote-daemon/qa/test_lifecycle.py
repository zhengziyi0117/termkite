"""Black-box lifecycle tests for --retire-old, daemon/drain, GC, and early-disconnect shutdown."""

import fcntl
import hashlib
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

INSTALLER = (Path(__file__).resolve().parents[2] / "core/src/daemon/deploy.sh").read_text()


class DaemonLifecycleQA(unittest.TestCase):
    def setUp(self):
        self.base = Path(tempfile.mkdtemp(prefix="tk-lifecycle-qa-")).resolve()
        self.addCleanup(shutil.rmtree, self.base, True)
        self.bin_dir = self.base / "bin"
        self.bin_dir.mkdir(mode=0o700)
        self.cwd = self.base / "project"
        self.cwd.mkdir(mode=0o700)
        self.trace = self.base / "trace.ndjson"
        self.trace.touch()
        self.env = dict(
            os.environ,
            PATH=str(self.bin_dir),
            HOME=str(self.base),
            TK_QA_TRACE=str(self.trace),
        )
        for name in ("agy", "codex", "claude"):
            tool = self.bin_dir / name
            tool.write_text(
                "#!"
                + sys.executable
                + "\n"
                + Path(__file__).with_name("fixture_native.py").read_text()
            )
            tool.chmod(0o700)

        source = Path(os.environ["TERMKITE_QA_BIN"]).resolve()
        raw = source.read_bytes()
        self.new_sha = hashlib.sha256(raw).hexdigest()
        with source.open("rb") as stream:
            install = ["/bin/sh", "-c", INSTALLER, "termkite", "install", self.new_sha]
            subprocess.run(install, stdin=stream, env=self.env, check=True, timeout=45)

        rust_v1 = self.base / ".local/lib/termkite/rust-v1"
        self.new_exe = rust_v1 / self.new_sha / "termkite-daemon"
        self.new_root = self.base / ".cache/termkite/r1" / self.new_sha[:24]

        self.old_sha = "a" * 64 if self.new_sha != "a" * 64 else "b" * 64
        self.old_bin_dir = rust_v1 / self.old_sha
        self.old_bin_dir.mkdir(mode=0o700)
        self.old_exe = self.old_bin_dir / "termkite-daemon"
        shutil.copy2(self.new_exe, self.old_exe)
        self.old_exe.chmod(0o700)
        self.old_root = self.base / ".cache/termkite/r1" / self.old_sha[:24]
        self.old_root.mkdir(parents=True, mode=0o700)
        for p in (
            self.base / ".cache",
            self.base / ".cache/termkite",
            self.base / ".cache/termkite/r1",
            self.old_root,
        ):
            p.chmod(0o700)

    def start_old(self):
        proc = subprocess.Popen(
            [str(self.old_exe), "--serve", "--root", str(self.old_root)],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            env=self.env,
        )
        self.addCleanup(self.stop_proc, proc, self.old_exe, self.old_root)
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            if proc.poll() is not None:
                self.fail(
                    "Old daemon exited before ready: "
                    + proc.stderr.read().decode("utf-8", "replace")[:300]
                )
            res = subprocess.run(
                [str(self.old_exe), "--health", "--root", str(self.old_root)],
                env=self.env,
                capture_output=True,
                text=True,
                timeout=2,
            )
            if res.returncode == 0:
                return proc
            time.sleep(0.025)
        self.fail("Old daemon health did not become ready within 5s")

    def stop_proc(self, proc, exe, root):
        if proc.poll() is None:
            try:
                subprocess.run(
                    [str(exe), "--rpc", "--root", str(root)],
                    env=self.env,
                    input=json.dumps(
                        {"jsonrpc": "2.0", "id": 1, "method": "daemon/shutdown", "params": {}}
                    )
                    + "\n",
                    capture_output=True,
                    text=True,
                    timeout=3,
                )
            except Exception:
                pass
        if proc.poll() is None:
            try:
                proc.wait(timeout=2)
            except subprocess.TimeoutExpired:
                proc.terminate()
                proc.wait(timeout=3)
        if proc.stderr:
            proc.stderr.close()

    def rpc(self, exe, root, method, **params):
        js = {
            "jsonrpc": "2.0",
            "id": "lc-1",
            "method": "daemon/" + method,
            "params": params,
        }
        p = subprocess.run(
            [str(exe), "--rpc", "--root", str(root)],
            env=self.env,
            input=json.dumps(js) + "\n",
            capture_output=True,
            text=True,
            timeout=8,
        )
        self.assertEqual(p.returncode, 0, p.stderr)
        return json.loads(p.stdout)

    def retire_old(self):
        p = subprocess.run(
            [str(self.new_exe), "--retire-old", "--root", str(self.new_root)],
            env=self.env,
            capture_output=True,
            text=True,
            timeout=10,
        )
        self.assertEqual(p.returncode, 0, p.stderr)
        return json.loads(p.stdout)

    def wait_snapshot(self, exe, root, tid, check):
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            res = self.rpc(exe, root, "get_snapshot", target_id=tid)["result"]
            if check(res):
                return res
            time.sleep(0.03)
        self.fail("Timed out waiting for snapshot condition on " + tid)

    def test_retire_old_shuts_down_idle_sibling_with_finished_session_and_cleans_dirs(self):
        proc = self.start_old()
        tid = self.rpc(
            self.old_exe,
            self.old_root,
            "create_session",
            harness="agy",
            cwd=str(self.cwd),
            permission_mode="default",
        )["result"]["id"]
        self.assertTrue(
            self.rpc(
                self.old_exe,
                self.old_root,
                "send_prompt",
                target_id=tid,
                text="hello",
                client_msg_id="lc-idle-1",
            )["result"]["accepted"]
        )
        self.wait_snapshot(self.old_exe, self.old_root, tid, lambda s: s["status"] == "done")
        health = self.rpc(self.old_exe, self.old_root, "health")["result"]
        self.assertEqual(health["session_count"], 1)
        self.assertEqual(health["busy_count"], 0)

        summary = self.retire_old()
        self.assertFalse(self.new_root.exists())
        self.assertEqual(summary["retired"], [self.old_sha[:24]])
        self.assertEqual(summary["cleaned_roots"], [self.old_sha[:24]])
        self.assertEqual(summary["cleaned_binaries"], [self.old_sha])
        self.assertIsNotNone(proc.wait(timeout=3))
        self.assertFalse(self.old_root.exists())
        self.assertFalse(self.old_bin_dir.exists())
        self.assertTrue(self.new_exe.is_file())

    def test_retire_old_drains_busy_sibling_until_turn_completes_then_gcs(self):
        proc = self.start_old()
        tid = self.rpc(
            self.old_exe,
            self.old_root,
            "create_session",
            harness="agy",
            cwd=str(self.cwd),
            permission_mode="default",
        )["result"]["id"]
        self.rpc(
            self.old_exe,
            self.old_root,
            "send_prompt",
            target_id=tid,
            text="permission",
            client_msg_id="lc-busy-1",
        )
        snap = self.wait_snapshot(
            self.old_exe, self.old_root, tid, lambda s: bool(s.get("pending_approval"))
        )
        req_id = snap["pending_approval"]["request_id"]

        summary = self.retire_old()
        self.assertEqual(summary["draining"], [self.old_sha[:24]])
        self.assertEqual(summary["retired"], [])
        self.assertIsNone(proc.poll())
        self.assertTrue(self.old_root.exists())
        self.assertTrue(self.old_bin_dir.exists())

        health = self.rpc(self.old_exe, self.old_root, "health")["result"]
        self.assertTrue(health["draining"])
        self.assertEqual(health["busy_count"], 1)
        rejected = self.rpc(
            self.old_exe,
            self.old_root,
            "create_session",
            harness="agy",
            cwd=str(self.cwd),
            permission_mode="default",
        )
        self.assertIn("draining", rejected["error"]["message"])

        self.assertTrue(
            self.rpc(
                self.old_exe,
                self.old_root,
                "respond_permission",
                target_id=tid,
                request_id=req_id,
                decision="deny",
            )["result"]["delivered"]
        )
        self.wait_snapshot(self.old_exe, self.old_root, tid, lambda s: s["status"] == "done")
        # With 0 subscribers, the drained daemon exits after the 2s grace period.
        self.assertIsNotNone(proc.wait(timeout=6))

        summary2 = self.retire_old()
        self.assertEqual(summary2["cleaned_roots"], [self.old_sha[:24]])
        self.assertEqual(summary2["cleaned_binaries"], [self.old_sha])
        self.assertFalse(self.old_root.exists())
        self.assertFalse(self.old_bin_dir.exists())
        self.assertTrue(self.new_exe.is_file())

    def test_shutdown_completes_even_if_client_disconnects_immediately(self):
        proc = self.start_old()
        sock_path = self.old_root / "rust-daemon.sock"
        lock_path = self.old_root / "rust-daemon.lock"
        fd = os.open(self.old_root, os.O_RDONLY | os.O_DIRECTORY)
        prev = os.open(".", os.O_RDONLY | os.O_DIRECTORY)
        try:
            os.fchdir(fd)
            s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            try:
                s.settimeout(3)
                s.connect("rust-daemon.sock")
                # Ensure accept() completed and handle() is live before closing
                # the read side, avoiding the macOS unaccepted-close race.
                s.sendall(
                    b'{"jsonrpc":"2.0","id":1,"method":"daemon/health","params":{}}\n'
                )
                reply = b""
                while b"\n" not in reply:
                    chunk = s.recv(4096)
                    self.assertTrue(chunk, "daemon closed socket before health reply")
                    reply += chunk
                self.assertIn(b'"result"', reply)
                s.shutdown(socket.SHUT_RD)
                s.sendall(
                    b'{"jsonrpc":"2.0","id":2,"method":"daemon/shutdown","params":{}}\n'
                )
            finally:
                try:
                    s.shutdown(socket.SHUT_WR)
                except OSError:
                    pass
                s.close()
        finally:
            os.fchdir(prev)
            os.close(prev)
            os.close(fd)

        self.assertIsNotNone(proc.wait(timeout=3))
        self.assertFalse(sock_path.exists())
        with lock_path.open("rb") as lf:
            fcntl.flock(lf.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)


if __name__ == "__main__":
    unittest.main()
