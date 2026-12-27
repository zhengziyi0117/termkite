"""Test the exact installer sent over SSH, against only a temporary local home."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = (Path(__file__).resolve().parents[1] / "src/daemon/deploy.sh").read_text()
DATA = b"fixture: never executed\n"
SHA = hashlib.sha256(DATA).hexdigest()

class Deployment(unittest.TestCase):
    def setUp(self):
        self.scratch = tempfile.TemporaryDirectory()
        self.addCleanup(self.scratch.cleanup)
        self.home = Path(self.scratch.name)
        self.lib = self.home / ".local/lib/termkite"
        self.file = self.lib / "managed/rust-v1" / SHA / "termkite-daemon"

    def call(self, op, data=b""):
        return subprocess.run(["/bin/sh", "-c", SCRIPT, "termkite", op, SHA],
                              input=data, env={"HOME": str(self.home)}, check=False).returncode

    def test_readonly_probe_is_side_effect_free(self):
        self.assertEqual(self.call("inspect"), 41)
        self.assertEqual(list(self.home.iterdir()), [])

    def test_matching_legacy_binary_is_not_reused(self):
        legacy = self.lib / "rust-v1" / SHA / "termkite-daemon"
        legacy.parent.mkdir(parents=True, mode=0o700)
        legacy.write_bytes(DATA)
        legacy.chmod(0o700)
        self.assertEqual(self.call("inspect"), 41)
        self.assertFalse((self.lib / "managed").exists())
        self.assertEqual(self.call("install", DATA), 0)
        self.assertEqual(self.call("inspect"), 0)
        self.assertFalse(self.file.samefile(legacy))
        self.assertEqual(legacy.read_bytes(), DATA)

    def test_managed_directory_cannot_redirect_install_to_legacy_tree(self):
        self.lib.mkdir(parents=True)
        (self.lib / "managed").symlink_to(self.lib)
        self.assertEqual(self.call("inspect"), 42)
        self.assertEqual(self.call("install", DATA), 42)
        self.assertFalse((self.lib / "rust-v1").exists())

    def test_atomic_verified_install_preserves_legacy_and_refuses_overwrite(self):
        old = self.home / ".cache/termkite/v7"
        old.mkdir(parents=True)
        marker = old / "fixture"
        marker.write_bytes(b"keep")
        self.assertEqual(self.call("install", b"truncated"), 42)
        self.assertFalse(self.file.exists())
        self.assertEqual(list(self.file.parent.iterdir()), [])
        self.assertEqual(self.call("install", DATA), 0)
        self.assertEqual(self.call("inspect"), 0)
        self.assertEqual(self.file.stat().st_mode & 0o777, 0o700)
        self.file.write_bytes(b"modified")
        self.assertEqual(self.call("install", DATA), 42)
        self.assertEqual(self.file.read_bytes(), b"modified")
        self.assertEqual(marker.read_bytes(), b"keep")

    def test_reject_symlinked_install_parent(self):
        target = self.home / "outside"
        target.mkdir()
        (self.home / ".local").symlink_to(target)
        self.assertEqual(self.call("install", DATA), 42)
        self.assertEqual(list(target.iterdir()), [])
