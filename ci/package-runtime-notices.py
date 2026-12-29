#!/usr/bin/env python3
"""Copy named upstream legal documents byte-for-byte; never read SDK model contents."""
import argparse, json, runpy, shutil
from pathlib import Path

audit = runpy.run_path(str(Path(__file__).with_name("dependency-audit.py")))


def package_notices(runtime, output):
    output = Path(output)
    output.mkdir(parents=True, exist_ok=True)
    # A dedicated generated directory: remove stale dependency licences after changes.
    dest = output / "notices" / "runtime"
    if dest.exists():
        shutil.rmtree(dest)
    index = []
    for source in sorted(runtime["artifacts"], key=lambda x: (x["coordinate"], x["artifact"])):
        for entry, data in sorted(audit["artifact_notices"](source["file"])):
            asset = audit["notice_asset"](source, entry).removeprefix("assets/")
            target = output / asset
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists() and target.read_bytes() != data:
                raise ValueError("Conflicting notice contents at " + asset)
            target.write_bytes(data)
            index.append({"coordinate": source["coordinate"], "artifact": source["artifact"],
                          "entry": entry, "asset": asset, "sha256": audit["digest"](data)})
    dest.mkdir(parents=True, exist_ok=True)
    (dest / "INDEX.json").write_text(json.dumps(index, indent=2, sort_keys=True) + "\n", "utf-8")
    return index


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--runtime", required=True)
    p.add_argument("--output", required=True)
    a = p.parse_args()
    print("Packaged exact runtime notices:", len(package_notices(json.loads(Path(a.runtime).read_text("utf-8")), a.output)))
