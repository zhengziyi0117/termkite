"""Run the same fake-provider contracts after installing the REAL host executable.

Uses Android core's exact stdin-driven shell installer and SHA-addressed binary path.
This is local shell+stdio, not a claim about physical Android or a real SSH connection.
"""
import hashlib
import json
import subprocess
from pathlib import Path

import test_native

INSTALLER = (Path(__file__).resolve().parents[2] / "core/src/daemon/deploy.sh").read_text()


class InstalledPipes(test_native.RustPipes):
    def launch(self):
        source = Path(self.exe)
        with source.open("rb") as stream:
            digest = hashlib.sha256(stream.read()).hexdigest()
            stream.seek(0)
            install = ["/bin/sh", "-c", INSTALLER, "termkite", "install", digest]
            subprocess.run(install, stdin=stream, env=self.env, check=True, timeout=45)
        self.exe = str(self.base / ".local/lib/termkite/rust-v1" / digest / "termkite-daemon")
        self.root = self.base / ".cache/termkite/r1" / digest[:24]
        # --probe does not start agents or create the runtime directory.
        reported = subprocess.run(self.argv("--probe"), env=self.env, text=True,
                                  capture_output=True, check=True, timeout=8)
        v = json.loads(reported.stdout)
        self.assertEqual(v["implementation"], "termkite-rust-preview")
        self.assertEqual(v["version"], 1)
        self.assertEqual(set(v["installed"]), {"codex", "claude", "agy"})
        self.assertFalse(self.root.exists())
        self.assertEqual(self.rows(), [])
        super().launch()
