"""Black-box tests for passive GC, explicit drain, and early-disconnect shutdown."""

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
        self.new_sha = hashlib.sha256(source.read_bytes()).hexdigest()
        rust_v1 = self.base / ".local/lib/termkite/managed/rust-v1"
        r1 = self.base / ".cache/termkite/managed/r1"
        self.new_exe = rust_v1 / self.new_sha / "termkite-daemon"
        self.new_root = r1 / self.new_sha[:24]
        if sys.platform.startswith("linux"):
            with source.open("rb") as stream:
                install = ["/bin/sh", "-c", INSTALLER, "termkite", "install", self.new_sha]
                subprocess.run(install, stdin=stream, env=self.env, check=True, timeout=45)
        else:
            # The APK installer only supports Linux. Recreate its private layout for socket QA.
            directory = self.base
            for part in self.new_exe.parent.relative_to(self.base).parts:
                directory = directory / part
                directory.mkdir(mode=0o700)
            shutil.copyfile(source, self.new_exe)
            self.new_exe.chmod(0o700)

        self.old_sha = ("a" if self.new_sha[0] != "a" else "b") * 64
        self.old_bin_dir = rust_v1 / self.old_sha
        self.old_bin_dir.mkdir(mode=0o700)
        self.old_exe = self.old_bin_dir / "termkite-daemon"
        shutil.copyfile(self.new_exe, self.old_exe)
        self.old_exe.chmod(0o700)
        self.old_root = r1 / self.old_sha[:24]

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

    def assert_live_sibling_preserved(self, proc):
        before = self.rpc(self.old_exe, self.old_root, "health")["result"]
        summary = self.retire_old()
        self.assertEqual(summary["skipped_busy"], [self.old_sha[:24]])
        for field in ("retired", "draining", "cleaned_roots", "cleaned_binaries"):
            self.assertEqual(summary[field], [], field)
        self.assertIsNone(proc.poll())
        self.assertTrue(self.old_exe.is_file())
        health = self.rpc(self.old_exe, self.old_root, "health")["result"]
        self.assertEqual(health["instance_id"], before["instance_id"])
        self.assertFalse(health["draining"])
        return health

    def assert_cleaned_after_exit(self, proc):
        self.assertEqual(proc.wait(timeout=6), 0)
        self.assertTrue((self.old_root / "rust-daemon.lock").is_file())
        self.assertTrue(self.old_exe.is_file())
        summary = self.retire_old()
        for field in ("retired", "draining", "skipped_busy"):
            self.assertEqual(summary[field], [], field)
        self.assertEqual(summary["cleaned_roots"], [self.old_sha[:24]])
        self.assertEqual(summary["cleaned_binaries"], [self.old_sha])
        self.assertFalse(self.old_root.exists())
        self.assertFalse(self.old_bin_dir.exists())
        self.assertFalse(self.new_root.exists())
        self.assertTrue(self.new_exe.is_file())

    def test_retire_old_preserves_subscriber_without_sessions(self):
        proc = self.start_old()
        with self.old_socket() as sock, sock.makefile("rb") as stream:
            sock.sendall(b'{"jsonrpc":"2.0","id":1,"method":"daemon/subscribe","params":{}}\n')
            attached = json.loads(stream.readline())
            self.assertEqual(attached["type"], "attached")
            health = self.assert_live_sibling_preserved(proc)
            self.assertEqual(health["instance_id"], attached["instance_id"])
            self.assertEqual(health["subscriber_count"], 1)
            self.assertEqual(health["session_count"], 0)

    def test_retire_old_preserves_finished_session_until_explicit_shutdown(self):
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
        health = self.assert_live_sibling_preserved(proc)
        self.assertEqual(health["session_count"], 1)
        self.assertEqual(health["busy_count"], 0)
        snapshot = self.rpc(self.old_exe, self.old_root, "get_snapshot", target_id=tid)["result"]
        self.assertEqual(snapshot["status"], "done")

        result = self.rpc(self.old_exe, self.old_root, "shutdown")["result"]
        self.assertTrue(result["shutting_down"])
        self.assert_cleaned_after_exit(proc)

    def test_retire_old_preserves_pending_approval_until_explicit_drain(self):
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

        health = self.assert_live_sibling_preserved(proc)
        self.assertEqual(health["pending_count"], 1)
        self.assertEqual(health["busy_count"], 1)
        result = self.rpc(self.old_exe, self.old_root, "drain")["result"]
        self.assertTrue(result["draining"])
        self.assertFalse(result["shutting_down"])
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
        self.assert_cleaned_after_exit(proc)

    def test_retire_old_preserves_install_before_first_lock(self):
        # A private r1 is required for the scanner to actually inspect this lockless root.
        self.old_root.parent.mkdir(mode=0o700, parents=True)
        self.assertFalse(self.old_root.exists())
        self.assertEqual(self.retire_old()["cleaned_binaries"], [])
        self.assertTrue(self.old_exe.is_file())

        self.old_root.mkdir(mode=0o700)
        summary = self.retire_old()
        self.assertEqual(summary["cleaned_roots"], [])
        self.assertEqual(summary["cleaned_binaries"], [])
        self.assertTrue(self.old_root.is_dir())
        self.assertTrue(self.old_exe.is_file())

    def test_retire_old_preserves_install_even_with_a_previous_exit(self):
        proc = self.start_old()
        self.rpc(self.old_exe, self.old_root, "shutdown")
        self.assertEqual(proc.wait(timeout=3), 0)
        incoming = self.old_bin_dir / ".incoming.fixture"
        incoming.write_bytes(b"partial")
        self.assertEqual(self.retire_old()["cleaned_binaries"], [])
        self.assertTrue(self.old_exe.is_file())
        self.assertEqual(incoming.read_bytes(), b"partial")

    def old_socket(self):
        # Use the basename so deep temporary roots fit the Unix socket address on macOS.
        s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        self.addCleanup(s.close)
        s.settimeout(3)
        prev = os.open(".", os.O_RDONLY | os.O_DIRECTORY)
        try:
            os.chdir(self.old_root)
            s.connect("rust-daemon.sock")
        finally:
            os.fchdir(prev)
            os.close(prev)
        return s

    def test_shutdown_completes_even_if_client_disconnects_immediately(self):
        proc = self.start_old()
        sock_path = self.old_root / "rust-daemon.sock"
        lock_path = self.old_root / "rust-daemon.lock"
        with self.old_socket() as s:
            # Wait for accept() before closing the read side on macOS.
            s.sendall(b'{"jsonrpc":"2.0","id":1,"method":"daemon/health","params":{}}\n')
            with s.makefile("rb") as stream:
                self.assertIn("result", json.loads(stream.readline()))
            s.shutdown(socket.SHUT_RD)
            s.sendall(b'{"jsonrpc":"2.0","id":2,"method":"daemon/shutdown","params":{}}\n')
            try:
                s.shutdown(socket.SHUT_WR)
            except OSError:
                pass

        self.assertIsNotNone(proc.wait(timeout=3))
        self.assertFalse(sock_path.exists())
        with lock_path.open("rb") as lf:
            fcntl.flock(lf.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)


if __name__ == "__main__":
    unittest.main()
