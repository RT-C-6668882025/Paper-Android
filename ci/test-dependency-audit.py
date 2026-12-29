#!/usr/bin/env python3
"""In-memory checks for the audit collector; not APK/device evidence."""
import io
from pathlib import Path
import runpy
import zipfile

audit = runpy.run_path(str(Path(__file__).with_name("dependency-audit.py")))
buf = io.BytesIO()
with zipfile.ZipFile(buf, "w") as z:
    z.writestr("META-INF/LICENSE", "sample text")
    z.writestr("assets/models/example.tflite", b"do-not-read")
    z.writestr("assets/fonts/OFL-NotoSansSC.txt", "SIL OPEN FONT LICENSE")
with zipfile.ZipFile(buf) as z:
    n = audit["archive_notices"](z)
    assert [x[0] for x in n] == ["META-INF/LICENSE", "assets/fonts/OFL-NotoSansSC.txt"], n
assert audit["category"]("lib/arm64-v8a/libmodel.so") == "native/arm64-v8a"
assert audit["category"]("assets/models/example.tflite") == "named_model_assets"
assert audit["category"]("assets/fonts/PaperSansSC-Regular.ttf") == "font_assets"
assert audit["normalize_notice"](b"a\r\n b") == "a b"
print("Audit helper in-memory checks: PASS")

import tempfile
pack = runpy.run_path(str(Path(__file__).with_name("package-runtime-notices.py")))
with tempfile.TemporaryDirectory() as tmp:
    tmp = Path(tmp)
    artifacts = []
    for coord, content in (("g:a:1", b"notice A\r\n"), ("g:b:1", b"notice B\n")):
        artifact = tmp / (coord.split(":")[1] + ".aar")
        with zipfile.ZipFile(artifact, "w") as z:
            z.writestr("third_party_licenses.json", content)
            z.writestr("org/bouncycastle/LICENSE.class", b"\xca\xfe\xba\xbe")
        artifacts.append({"coordinate": coord, "artifact": artifact.name, "file": str(artifact)})
    output = tmp / "out"
    index = pack["package_notices"]({"artifacts": artifacts}, output)
    assert len(index) == 2
    assert len({row["asset"] for row in index}) == 2
    assert (output / index[0]["asset"]).read_bytes() == b"notice A\r\n"
    assert audit["digest"]((output / index[1]["asset"]).read_bytes()) == index[1]["sha256"]
    with zipfile.ZipFile(tmp / "apk.zip", "w") as z:
        for row in index:
            z.write(output / row["asset"], "assets/" + row["asset"])
    with zipfile.ZipFile(tmp / "apk.zip") as z:
        assert len(audit["archive_notices"](z)) == 2
    pack["package_notices"]({"artifacts": artifacts[:1]}, output)
    assert not (output / index[1]["asset"]).exists()
print("Runtime notice namespace/exact-byte/stale removal tests: PASS")
