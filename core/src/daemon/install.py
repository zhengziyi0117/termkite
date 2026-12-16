"""Atomically install the embedded, dependency-free Python zip application."""
import json
import os
from pathlib import Path
import sys
import tempfile
import zipfile


target = Path(sys.argv[1])
target.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
sources = json.load(sys.stdin)
with tempfile.TemporaryDirectory(dir=target.parent) as staging:
    bundle = Path(staging) / target.name
    with zipfile.ZipFile(bundle, "w") as archive:
        for name, source in sources.items():
            archive.writestr(name, source)
    bundle.chmod(0o700)
    os.replace(bundle, target)
