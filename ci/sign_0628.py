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
    if len(__import__("sys").argv)==1:
        return gui()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=Path, help="arm64-unsigned.zip")
    parser.add_argument("previous", type=Path, help="来自可信来源的 0.6.27 正式 APK")
    parser.add_argument("signed", type=Path, help="待验证的已签名 APK，或指定 --ks 时的新文件")
    parser.add_argument("--ks", type=Path)
    parser.add_argument("--alias")
    args = parser.parse_args()
    run(args)


def run(args, passwords=None):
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
            opts = {}
            if passwords:
                cmd.extend(["--ks-pass", "stdin", "--key-pass", "stdin"])
                opts = {"input": ("\n".join(passwords)+"\n").encode(), "capture_output": True}
            subprocess.run([*cmd, "--out", str(target), str(src)], check=True, **opts)
        require(inspect(target, "0.6.28", 38) == cert, "签名证书与 0.6.27 不一致")
        require(payload(src) == payload(target), "签名后 APK 内容发生变化")
        if args.ks:
            with target.open("rb") as data, args.signed.open("xb") as out:
                shutil.copyfileobj(data, out)
        with args.signed.open("rb") as f:
            print("APK SHA-256", digest(f))
        print("Certificate SHA-256", cert)


def gui():
    import tkinter as tk
    from tkinter import ttk, filedialog, messagebox
    import threading
    import queue
    root = tk.Tk()
    root.title("Paper  ·  本地签名")
    frame = ttk.Frame(root, padding=22)
    frame.pack(fill="both", expand=True)
    frame.columnconfigure(1, weight=1)
    ttk.Label(frame, text="Paper 0.6.28   /   ARM64 #36",font=("",16,"bold")).grid(row=0,columnspan=3,sticky="w")
    ttk.Label(frame,text="离线签名与证书核对。密码仅通过本机标准输入传给 apksigner。").grid(row=1,columnspan=3,pady=12,sticky="w")
    fields = {}
    def choose(k):
        if k=="sdk":
            name=filedialog.askdirectory(title="选择含 apksigner 的 build-tools 版本目录")
        elif k=="signed":
            name=filedialog.asksaveasfilename(initialfile="Paper-0.6.28.apk",defaultextension=".apk")
        else:
            name=filedialog.askopenfilename()
        if name:
            fields[k].set(name)
    for i,(k,label) in enumerate([("artifact","构建原包 ZIP"),("previous","0.6.27 正式 APK"),("ks","原密钥库"),("alias","别名（可选）"),("storepass","密钥库密码"),("keypass","密钥密码（同上可空）"),("sdk","Build Tools 目录"),("signed","新 APK 保存位置")],2):
        fields[k]=tk.StringVar()
        ttk.Label(frame,text=label).grid(row=i,column=0,sticky="w")
        ttk.Entry(frame,textvariable=fields[k],width=43,show="*" if k.endswith("pass") else "").grid(row=i,column=1,padx=9,pady=5,sticky="ew")
        if k not in ("alias","storepass","keypass"):
            ttk.Button(frame,text="选择…",command=lambda key=k:choose(key)).grid(row=i,column=2)
    for base in [os.getenv("ANDROID_HOME"),os.getenv("ANDROID_SDK_ROOT"),Path.home()/"AppData/Local/Android/Sdk",Path.home()/"Library/Android/sdk",Path.home()/"Android/Sdk"]:
        if base and (Path(base)/"build-tools/35.0.0").is_dir():
            fields["sdk"].set(str(Path(base)/"build-tools/35.0.0"))
            break
    results=queue.Queue()
    original=os.environ.get("PATH","")
    def work(args, passwords):
        try:
            run(args,passwords)
        except (Exception,SystemExit) as e:
            msg="请检查 Java、Build Tools、证书、别名和密码。" if isinstance(e,subprocess.CalledProcessError) else str(e)
            results.put((False,msg))
        else:
            results.put((True,"签名和校验通过。文件已保存到\n"+str(args.signed)))
    def poll():
        if results.empty():
            root.after(150,poll)
            return
        ok,msg=results.get()
        button.configure(state="normal",text="签名并校验")
        root.protocol("WM_DELETE_WINDOW",root.destroy)
        (messagebox.showinfo if ok else messagebox.showerror)("Paper",msg)
    def start():
        vals={k:v.get() for k,v in fields.items()}
        if any(not vals[k] for k in ("artifact","previous","ks","storepass","signed")):
            return messagebox.showwarning("Paper","请选择完整文件并填写密钥库密码。")
        args=argparse.Namespace(**{k:Path(vals[k]).absolute() for k in ("artifact","previous","ks","signed")},alias=vals["alias"])
        os.environ["PATH"]=(vals["sdk"]+os.pathsep if vals["sdk"] else "")+original
        passwords=(vals["storepass"],vals["keypass"] or vals["storepass"])
        fields["storepass"].set("")
        fields["keypass"].set("")
        button.configure(state="disabled",text="正在校验并签名…")
        root.protocol("WM_DELETE_WINDOW",lambda:None)
        threading.Thread(target=work,args=(args,passwords)).start()
        root.after(150,poll)
    button=ttk.Button(frame,text="签名并校验",command=start)
    button.grid(row=10,columnspan=3,sticky="ew",pady=12)
    root.mainloop()


if __name__ == "__main__":
    main()
