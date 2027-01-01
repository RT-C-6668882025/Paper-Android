import base64,hashlib,struct,zlib
from pathlib import Path
a=Path("mobile.apk").read_bytes()
assert hashlib.sha256(a).hexdigest()=="762229f4ac713f3f97860e669504097095f64105fd8d358ee0a8699f448fb136"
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
assert hashlib.sha256(out).hexdigest()=="da15463762077eaa22e9854f2cf532b3d5da8b8513c7a2602301e66c5d31d40f"
Path("Paper-0.6.28-arm64.apk").write_bytes(out)
