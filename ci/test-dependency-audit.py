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
