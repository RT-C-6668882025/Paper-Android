import base64,hashlib,struct,zlib
from pathlib import Path
a=Path("mobile.apk").read_bytes()
assert hashlib.sha256(a).hexdigest()=="bf731fd11d5b4823e50b71260bfc45406fe8e4ae8af9c2ed5b696843155e46e6"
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
assert hashlib.sha256(out).hexdigest()=="f1eb7eb80e4333c163becb81998e0846a0b8f6d25edfabdd7130ad08cf9a701a"
Path("Paper-0.6.32-arm64.apk").write_bytes(out)
