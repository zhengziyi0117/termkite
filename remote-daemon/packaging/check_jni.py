"""Gate the actual APK's packaged JNI library, not only Cargo's build log."""
import sys
from pathlib import Path
from bundle import MAX, TARGETS, inspect, read, require
so, inputs=map(Path,sys.argv[1:])
require(so.stat().st_size <= MAX*5, "implausible JNI library size")
image=so.read_bytes()
for key in TARGETS:
    raw=read(inputs/key,MAX)
    require(inspect(raw,key)==(inputs/(key+".sha256")).read_text().strip(), "unexpected payload SHA")
    copies = image.count(raw)
    require(copies == 1, f"expected one {key} payload in packaged JNI, found {copies}")
print("Verified all Linux host payloads inside the APK's actual JNI library.")
