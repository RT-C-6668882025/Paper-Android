#!/usr/bin/env python3
"""Offline signing or verification for ARM64 #36. Requires Android build-tools on PATH."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

ARTIFACT = "1682fde042485b86fe97aa6dc1641989304bcfe8fd545b8c89932f6e7367192b"
PACKAGE = "studio.paper.workspace"


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def digest(stream):
    result = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        result.update(chunk)
    return result.hexdigest()


def tool(name, *args):
    path = shutil.which(name)
    require(path, f"请将 Android SDK build-tools 加入 PATH，缺少 {name}")
    return [path, *map(str, args)]


def inspect(apk, version, code=None):
    info = subprocess.check_output(tool("aapt", "dump", "badging", apk)).decode("utf8", "replace")
    package = info.splitlines()[0]
    require(package.startswith(f"package: name='{PACKAGE}' ") and
            f"versionName='{version}'" in package, "包名或版本不符")
    if code:
        require(f"versionCode='{code}'" in package and
                "native-code: 'arm64-v8a'" in info.splitlines(), "版本代码或架构不符")
        subprocess.run(tool("zipalign", "-c", "4", apk), check=True)
    certs = subprocess.check_output(tool("apksigner", "verify", "--print-certs", apk)).decode()
    ids = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", certs, re.M)
    require(len(ids) == 1, "无法确认唯一签名证书")
    return ids[0].lower()


def payload(apk):
    with zipfile.ZipFile(apk) as z:
        result = {}
        require(len(set(z.namelist())) == len(z.namelist()), "APK 存在重复条目")
        for entry in z.infolist():
            if re.fullmatch(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))", entry.filename, re.I):
                continue
            with z.open(entry) as f:
                result[entry.filename] = (entry.compress_type, digest(f))
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=Path, help="arm64-unsigned.zip")
    parser.add_argument("previous", type=Path, help="来自可信来源的 0.6.27 正式 APK")
    parser.add_argument("signed", type=Path, help="待验证的已签名 APK，或指定 --ks 时的新文件")
    parser.add_argument("--ks", type=Path)
    parser.add_argument("--alias")
    args = parser.parse_args()
    with args.artifact.open("rb") as f:
        require(digest(f) == ARTIFACT, "压缩包与 ARM64 #36 不符，请使用原始下载文件")
    cert = inspect(args.previous, "0.6.27")
    with tempfile.TemporaryDirectory(dir=args.signed.absolute().parent) as tmp:
        src = Path(tmp) / "mobile.apk"
        with zipfile.ZipFile(args.artifact) as z:
            require(z.namelist() == ["mobile.apk"], "压缩包内容异常")
            with z.open("mobile.apk") as data, src.open("xb") as out:
                shutil.copyfileobj(data, out)
        target = args.signed
        if args.ks:
            require(not os.path.lexists(args.signed), "输出路径已存在，拒绝覆盖")
            target = Path(tmp) / "signed.apk"
            cmd = tool("apksigner", "sign", "--ks", args.ks)
            if args.alias:
                cmd.extend(["--ks-key-alias", args.alias])
            subprocess.run([*cmd, "--out", str(target), str(src)], check=True)
        require(inspect(target, "0.6.28", 38) == cert, "签名证书与 0.6.27 不一致")
        require(payload(src) == payload(target), "签名后 APK 内容发生变化")
        if args.ks:
            with target.open("rb") as data, args.signed.open("xb") as out:
                shutil.copyfileobj(data, out)
        with args.signed.open("rb") as f:
            print("APK SHA-256", digest(f))
        print("Certificate SHA-256", cert)


if __name__ == "__main__":
    main()
