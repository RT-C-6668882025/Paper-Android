#!/usr/bin/env python3
"""Verify all unsigned/signed APK entry payloads; ignore only recognized v1 signing metadata."""
import hashlib
import re
import sys
import zipfile

# APK v2/v3 signing blocks are outside ZIP entries. V1 adds only MANIFEST.MF
# and top-level signer entries; every other entry must match.
signature = re.compile(r"^META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)$", re.I)
def digest(path):
    out = {}
    with zipfile.ZipFile(path) as apk:
        for item in apk.infolist():
            if item.filename in out:
                raise SystemExit(f"Duplicate APK entry: {item.filename}")
            if item.is_dir():
                out[item.filename] = hashlib.sha256(b"").hexdigest()
                continue
            h = hashlib.sha256()
            with apk.open(item) as stream:
                for data in iter(lambda: stream.read(1024 * 1024), b""):
                    h.update(data)
            out[item.filename] = h.hexdigest()
    return out
unsigned, signed = map(digest, sys.argv[1:])
for name in list(signed):
    if name not in unsigned and signature.fullmatch(name):
        signed.pop(name)
if unsigned != signed:
    mismatch = sorted(k for k in unsigned.keys() | signed.keys() if unsigned.get(k) != signed.get(k))
    raise SystemExit("Payload mismatch: " + ", ".join(mismatch[:25]))
print("PAPER_SIGNED_PAYLOAD_OK", len(unsigned))
