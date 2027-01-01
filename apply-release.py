import base64,hashlib,struct,zlib
from pathlib import Path
a=Path("mobile.apk").read_bytes()
assert hashlib.sha256(a).hexdigest()=="bdaffa774f378235e2e63fb583e70c444729e514cc6e36aef140c14f3c8cf5bb"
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
assert hashlib.sha256(out).hexdigest()=="1629fd57b128df9ec0012dd1d34fa9b99b7c2ef328809b43d5d3e2c4a9a4a9e7"
Path("Paper-0.6.29-arm64.apk").write_bytes(out)
