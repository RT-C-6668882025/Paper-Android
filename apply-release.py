import base64,hashlib,struct,zlib
from pathlib import Path
a=Path("mobile.apk").read_bytes()
assert hashlib.sha256(a).hexdigest()=="a866786baae5b124a2559f822e0cce91c1a4d47feedff5a4235425ab36cd316b"
data=zlib.decompress(base64.b64decode(Path("public.apkdelta").read_bytes()))
p=0
out=bytearray()
for _ in range(980):
    n,i,size=struct.unpack_from("<III",data,p)
    p+=12
    out.extend(data[p:p+n])
    p+=n
    out.extend(a[i:i+size])
out.extend(data[p:])
assert hashlib.sha256(out).hexdigest()=="a8a36efa323ddf5766108e3a133700b7b3e9e79824ee372a0a39b0e6058201e8"
Path("Paper-0.6.34-arm64.apk").write_bytes(out)
