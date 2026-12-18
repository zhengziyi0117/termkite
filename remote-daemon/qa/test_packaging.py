"""Test bundle/installer gates with disposable directories, not real credentials or providers."""
import json
import os
from pathlib import Path
import shutil
import struct
import sys
import tempfile
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"packaging"))
import bundle
import install_source


def sample(key):
    data=bytearray(160)
    if key.startswith("linux-"):
        data[:7]=b"\x7fELF\x02\x01\x01"
        struct.pack_into("<HH",data,16,3,62 if key.endswith("x86_64") else 183)
        struct.pack_into("<Q",data,32,64); struct.pack_into("<HH",data,54,56,1)
        struct.pack_into("<IIQQQQQQ",data,64,1,5,0,0,0,len(data),len(data),4096)
    else:
        struct.pack_into("<IIII",data,0,0xfeedfacf,0x01000007 if key.endswith("x86_64") else 0x0100000c,0,2)
    return bytes(data)


class Packaging(unittest.TestCase):
    def test_stage_all_four_fails_closed_on_wrong_commit_missing_corruption_or_cpu(self):
        with tempfile.TemporaryDirectory() as t:
            root=Path(t); art=root/"art";art.mkdir(); rev="1"*40
            for key in bundle.TARGETS:
                d=art/("termkite-host-"+key); d.mkdir(); data=sample(key)
                (d/"binary").write_bytes(data)
                (d/"manifest.json").write_text(json.dumps(bundle.metadata(data,key,rev)))
            out=root/"ok"; bundle.stage(art,rev,out)
            self.assertEqual(len(list(out.iterdir())),8)
            self.assertEqual((out/"linux-aarch64.sha256").read_text().strip(),bundle.inspect(sample("linux-aarch64"),"linux-aarch64"))
            for data,commit in [(sample(key),"2"*40),(sample("linux-x86_64"),rev),(sample(key)+b"x",rev)]:
                (d/"binary").write_bytes(data)
                with self.assertRaises(ValueError):bundle.stage(art,commit,root/"bad")
                self.assertFalse((root/"bad").exists())
            shutil.rmtree(d)
            with self.assertRaises(ValueError):bundle.stage(art,rev,root/"bad")

    def test_private_content_addressed_first_install_never_replaces_or_starts(self):
        key="linux-x86_64"; data=sample(key)
        with tempfile.TemporaryDirectory() as t:
            root=Path(t)
            out=install_source.install(data,key,root)
            self.assertEqual(out,install_source.install(data,key,root))
            self.assertEqual(out.read_bytes(),data)
            self.assertEqual(out.stat().st_mode & 0o777,0o700)
            self.assertFalse((root/".cache").exists())
            out.write_bytes(b"old")
            with self.assertRaises(ValueError):install_source.install(data,key,root)
            self.assertEqual(out.read_bytes(),b"old")
            out.unlink();out.symlink_to(root/"absent")
            with self.assertRaises(OSError):install_source.install(data,key,root)
            self.assertFalse((root/"absent").exists())
        with tempfile.TemporaryDirectory() as t:
            root=Path(t);link=root/".local";link.symlink_to(root)
            with self.assertRaises(OSError):install_source.install(data,key,root)
            self.assertFalse((root/"lib").exists())
