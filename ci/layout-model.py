"""Bundle a verified PP-DocLayout-S export for offline Android inference."""
import hashlib, pathlib, subprocess, sys
target = pathlib.Path(sys.argv[1])
target.mkdir(parents=True, exist_ok=True)
name = 'pp_doclayout_s.onnx'
digest = '33688dbee1c23e34b81777e97cb428eb40f24b242c02b5f623484959e830aec8'
file = target / name
if not file.exists() or hashlib.sha256(file.read_bytes()).hexdigest() != digest:
    data = subprocess.check_output(['curl', '-fsSL', '--retry', '3', '--max-time', '120',
        'https://huggingface.co/stefanj0/PP-DocLayout-S-ONNX/resolve/main/' + name])
    if len(data) != 4917852 or hashlib.sha256(data).hexdigest() != digest:
        raise ValueError('Unexpected PP-DocLayout-S export')
    file.write_bytes(data)
