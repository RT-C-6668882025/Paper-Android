import base64,hashlib,struct,zlib
from pathlib import Path
a=Path("mobile.apk").read_bytes()
assert hashlib.sha256(a).hexdigest()=="fcd1dd84233a56d757806df82cc045dbc868edbc0e3e41460bde69b251461c39"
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
assert hashlib.sha256(out).hexdigest()=="1bbf7b0053d11cc9c86c5f64aea3fdb996b035294a6680074ec14c987c6dbfb1"
Path("Paper-0.6.33-arm64.apk").write_bytes(out)
