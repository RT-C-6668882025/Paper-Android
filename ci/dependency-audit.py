#!/usr/bin/env python3
"""Report resolved runtime artifacts and APK packaging without examining code/models."""
import argparse
import collections
import hashlib
import io
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET
import zipfile

REQUIRED_COORDINATES = {
    "com.tom-roush:pdfbox-android:2.0.27.0",
    "com.google.mlkit:text-recognition:16.0.1",
    "com.google.mlkit:text-recognition-chinese:16.0.1",
}
EXACT_ASSETS = [
    "notices/PDFBox-Android-2.0.27.0-LICENSE.txt",
    "notices/PDFBox-Android-2.0.27.0-NOTICE.txt",
    "notices/THIRD-PARTY-DEPENDENCIES.txt",
    "notices/BouncyCastle-1.72-LICENSE.txt",
    "notices/Guava-listenablefuture-1.0-LICENSE.txt",
    "notices/Guava-listenablefuture-1.0-NOTICE.txt",
]
PINNED_NOTICE_SHA256 = {
    "notices/PDFBox-Android-2.0.27.0-LICENSE.txt": "8ceed6051cbd7f6d5d56bad8ca5e73f0414fb13cbe0c4170f7c4c9beaa1a7679",
    "notices/PDFBox-Android-2.0.27.0-NOTICE.txt": "8191c60848b9e5666a1ee50a65a7f6eab7339dc1ea20b52092f3eac5ef10d0cd",
}
TEXT_ASSETS = {
    "assets/fonts/OFL-NotoSansSC.txt": ("SIL OPEN FONT LICENSE",),
    "assets/fonts/FONT-SOURCE.txt": ("Paper Sans SC", "SIL Open Font License"),
}
NOTICE_LIMIT = 2_000_000


def sha_file(path):
    h = hashlib.sha256()
    with Path(path).open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def digest(data):
    return hashlib.sha256(data).hexdigest()


def normalize_notice(data):
    try:
        return re.sub(r"\s+", " ", data.decode("utf-8-sig")).strip()
    except UnicodeDecodeError:
        return None


def legal_filename(path):
    name = path.rstrip("/").split("/")[-1].upper()
    if name.endswith((".CLASS", ".DEX", ".SO", ".JAR")):
        return False
    return (
        name in {"OFL.TXT", "FONT-SOURCE.TXT"} or name.startswith("OFL-")
        or name.endswith(("-LICENSE.TXT", "-NOTICE.TXT"))
        or re.fullmatch(r"(LICENSE|LICENCE|COPYING|NOTICE|DEPENDENCIES|THIRD[-_ ]?PARTY(?:[-_ ]?NOTICES?)?)(?:[._-][A-Z0-9_.-]+)?", name) is not None
    )


def archive_notices(z, prefix="", allow_nested=True):
    """Read named legal text entries only. No inspection of ML model assets or DEX."""
    result = []
    for item in z.infolist():
        if item.is_dir():
            continue
        if (legal_filename(item.filename) or (item.filename.startswith("assets/notices/runtime/") and item.filename.rsplit("/", 1)[-1] != "INDEX.json")) and item.file_size <= NOTICE_LIMIT:
            data = z.read(item)
            if normalize_notice(data) is not None and b"\x00" not in data:
                result.append((prefix + item.filename, data))
        elif allow_nested and (item.filename == "classes.jar" or
                (item.filename.startswith("libs/") and item.filename.endswith(".jar"))):
            # Inspect only the nested JAR's named legal entries.
            if item.file_size <= 64 * 1024 * 1024:
                try:
                    with zipfile.ZipFile(io.BytesIO(z.read(item))) as child:
                        result += archive_notices(child, prefix + item.filename + "!/", False)
                except zipfile.BadZipFile:
                    pass
    return result


def notice_asset(source, entry):
    # Fixed namespaces and safe components prevent path traversal or collisions.
    parts = source["coordinate"].split(":") + [source["artifact"]]
    safe = lambda value: re.sub(r"[^A-Za-z0-9_.-]", "_", value).strip(".") or "_"
    key = digest(entry.encode("utf-8"))
    return "assets/notices/runtime/" + "/".join(map(safe, parts)) + "/" + key + "-" + safe(entry.split("/")[-1])


def artifact_notices(path):
    try:
        with zipfile.ZipFile(path) as z:
            return archive_notices(z)
    except zipfile.BadZipFile:
        return []


def pom_licenses(path):
    if not path:
        return []
    try:
        root = ET.parse(path).getroot()
        return [{key: element.findtext("{*}" + key) or ""
                 for key in ("name", "url", "distribution", "comments")}
                for element in root.findall("{*}licenses/{*}license")]
    except (OSError, ET.ParseError):
        return []


def category(name):
    """Name-based attribution, not size deltas of individual dependencies."""
    if re.fullmatch(r"classes(?:\d+)?\.dex", name):
        return "dex"
    if name.startswith("lib/") and name.endswith(".so"):
        return "native/" + name.split("/")[1]
    if legal_filename(name) or name.startswith("assets/notices/"):
        return "legal_notices"
    if name.startswith("assets/fonts/"):
        return "font_assets"
    if name.startswith("assets/") and (
        "mlkit" in name.lower() or "model" in name.lower() or name.lower().endswith(".tflite")
    ):
        return "named_model_assets"
    if name.startswith("assets/"):
        return "other_assets"
    if name.startswith("res/") or name == "resources.arsc":
        return "android_resources"
    if name.startswith("META-INF/"):
        return "other_metadata"
    return "other"


def audit(args):
    runtime = json.loads(Path(args.runtime).read_text("utf-8"))
    apk = Path(args.apk)
    required_checks = {}
    issues = []
    review = []
    with zipfile.ZipFile(apk) as package:
        names = set(package.namelist())
        if len(names) != len(package.namelist()):
            issues.append("APK contains duplicate ZIP paths")
        totals = collections.defaultdict(lambda: {"files": 0, "compressed_bytes": 0, "uncompressed_bytes": 0})
        for info in package.infolist():
            if info.is_dir():
                continue
            row = totals[category(info.filename)]
            row["files"] += 1
            row["compressed_bytes"] += info.compress_size
            row["uncompressed_bytes"] += info.file_size
        apk_notices = archive_notices(package, allow_nested=False)
        apk_notice_bytes = dict(apk_notices)
        notice_docs = [normalize_notice(data) for _, data in apk_notices]
        merged_text = "\n".join(x for x in notice_docs if x)
        for filename in EXACT_ASSETS:
            path = "assets/" + filename
            expected = Path("src/assets") / filename
            ok = path in names and expected.is_file() and package.read(path) == expected.read_bytes()
            if filename in PINNED_NOTICE_SHA256:
                ok = ok and digest(package.read(path)) == PINNED_NOTICE_SHA256[filename]
            required_checks[path] = ok
        for path, terms in TEXT_ASSETS.items():
            ok = path in names and all(t.casefold() in package.read(path).decode("utf-8", errors="replace").casefold() for t in terms)
            if path == "assets/fonts/OFL-NotoSansSC.txt":
                ok = ok and digest(package.read(path)) == "1c05c68c34f9708415aada51f17e1b0092d2cea709bf4a94cd38114f9e73d7d9"
            required_checks[path] = ok
        font_path = "assets/fonts/PaperSansSC-Regular.ttf"
        required_checks[font_path] = font_path in names and package.getinfo(font_path).file_size > 0
        for path, okay in required_checks.items():
            if not okay:
                issues.append("Missing or mismatched required notice/asset: " + path)

    coordinates = set(runtime["coordinates"])
    for coordinate in sorted(REQUIRED_COORDINATES - coordinates):
        issues.append("Resolved releaseRuntimeClasspath mismatch: missing " + coordinate)
    if any(d.get("unresolved") for d in runtime["dependencies"]):
        issues.append("Unresolved release runtime dependency")

    artifacts = []
    notices_by_coordinate = collections.defaultdict(int)
    for source in runtime["artifacts"]:
        path = Path(source["file"])
        notices = []
        for name, data in artifact_notices(path):
            normalized = normalize_notice(data)
            asset = notice_asset(source, name)
            exact = apk_notice_bytes.get(asset) == data
            covered = exact or bool(normalized and (normalized in merged_text))
            if not exact:
                issues.append("Missing byte-exact runtime notice: " + asset)
            notices.append({"entry": name, "sha256": digest(data), "bytes": len(data), "text_found_in_apk_notices": covered, "exact_asset": asset, "exact_asset_verified": exact})
            if not covered:
                review.append({"coordinate": source["coordinate"], "notice": name, "reason": "Notice text not located in APK; manual redistribution review required"})
        notices_by_coordinate[source["coordinate"]] += len(notices)
        artifacts.append({k: source[k] for k in ("coordinate", "artifact", "extension")} |
                         {"bytes": path.stat().st_size, "sha256": sha_file(path), "embedded_notices": notices})
    modules = []
    for coordinate in sorted(coordinates):
        licenses = pom_licenses(runtime.get("poms", {}).get(coordinate))
        modules.append({"coordinate": coordinate, "pom_licenses": licenses,
                        "embedded_notice_count": notices_by_coordinate[coordinate]})
        pinned_source = coordinate == "com.google.guava:listenablefuture:1.0" and all(required_checks.get("assets/notices/Guava-listenablefuture-1.0-" + name + ".txt") for name in ("LICENSE","NOTICE"))
        if pinned_source:
            modules[-1]["additional_license_evidence"] = "Apache-2.0 and original source copyright header, upstream b62d52926b904a8def90fd427acad53d79fa0e9f; not a direct POM claim"
        if not licenses and not notices_by_coordinate[coordinate] and not pinned_source:
            review.append({"coordinate": coordinate, "reason": "No direct POM licence declaration or archive notice; inspect upstream/parent POM"})
    for error in runtime.get("pomErrors", []):
        review.append({"coordinate": error, "reason": "Maven metadata unresolved; do not assume a licence"})

    lock = json.loads(Path(args.gateway_lock).read_text("utf-8"))
    gateway = [{"module": name.removeprefix("node_modules/"), "version": info.get("version"), "declared_license": info.get("license")}
               for name, info in sorted(lock["packages"].items()) if name]
    gateway_review = [row["module"] for row in gateway if not row["declared_license"]]
    out = Path(args.output)
    out.mkdir(parents=True, exist_ok=True)
    report = {
        "status": "failed" if issues else ("manual_review_required" if review or gateway_review else "mechanical_checks_passed"),
        "apk": {"file": apk.name, "bytes": apk.stat().st_size, "sha256": sha_file(apk),
                "zip_overhead_bytes": apk.stat().st_size - sum(x["compressed_bytes"] for x in totals.values()),
                "size_groups": dict(sorted(totals.items())),
                "notice_entries": [{"entry": name, "bytes": len(data), "sha256": digest(data)} for name, data in apk_notices]},
        "checks": required_checks, "issues": issues,
        "runtime_configuration": runtime["configuration"], "runtime_modules": modules,
        "resolved_artifacts": artifacts, "dependency_edges": runtime["dependencies"],
        "manual_review": review, "separate_gateway_lock": gateway,
        "gateway_license_metadata_missing": gateway_review,
        "limits": [
            "Storage categories are name-based; model/code bytes inside native libraries and DEX cannot be separated reliably.",
            "POM/archive evidence is not legal clearance. Inherited/absent metadata and SDK terms require review.",
            "No model contents were examined; ML Kit terms apply.",
            "Latency, cold start, memory and offline execution are not measured by this script.",
            "Gateway npm lock is separate from APK and lists declared licence metadata only."
        ]
    }
    (out / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", "utf-8")
    md = ["# Paper dependency and APK audit", "", f"Status: **{report['status']}**", "",
          f"APK: {apk.name}; bytes={apk.stat().st_size}; SHA-256={report['apk']['sha256']}", "",
          "| Storage group | Files | Compressed bytes | Uncompressed bytes |", "|---|---:|---:|---:|"]
    for name, row in sorted(totals.items()):
        md.append(f"| {name} | {row['files']} | {row['compressed_bytes']} | {row['uncompressed_bytes']} |")
    md += ["", f"Zip overhead bytes: {report['apk']['zip_overhead_bytes']}", "",
           f"Resolved runtime modules: {len(modules)}; artifact files: {len(artifacts)}; separate gateway packages: {len(gateway)}.",
           "", "## Mandatory checks"]
    md += [f"- {'PASS' if status else 'FAIL'}: {path}" for path, status in required_checks.items()]
    md += ["", f"Manual review findings: **{len(review)}**. See report.json for all coordinates, hashes, licence strings and notice fingerprints.",
           "", "Before release resolve missing notices or unsupported licences; no claim of legal or runtime certification.", ""]
    (out / "summary.md").write_text("\n".join(md), "utf-8")
    print("Paper dependency audit:", report["status"], "modules:", len(modules), "review:", len(review), "APK bytes:", apk.stat().st_size)
    if issues:
        raise SystemExit("\n".join(issues))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True)
    parser.add_argument("--runtime", required=True)
    parser.add_argument("--gateway-lock", required=True)
    parser.add_argument("--output", required=True)
    audit(parser.parse_args())
