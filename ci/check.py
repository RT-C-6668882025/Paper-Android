"""Compare every unpacked APK entry before releasing the offline-signed file."""
import zipfile,hashlib
def entries(path):
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        if len(set(names))!=len(names): raise SystemExit("duplicate entry")
        return {k:hashlib.sha256(z.read(k)).hexdigest() for k in names}
a=entries('aligned.apk')
b=entries('release/Paper-0.4.0.apk')
for signature in ('META-INF/MANIFEST.MF','META-INF/WORKSPAC.RSA','META-INF/WORKSPAC.SF'): b.pop(signature,None)
if a!=b:
    raise SystemExit("Entries differ: "+str([(k,a.get(k),b.get(k)) for k in a.keys()|b.keys() if a.get(k)!=b.get(k)][:5]))
print("PAPER_PAYLOAD_OK",len(a))
