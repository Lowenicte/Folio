"""Create a portable source release with offline OMR inputs and corresponding source."""
from pathlib import Path
import hashlib
import json
import os
import re
import shutil
import zipfile
import argparse
import subprocess
import sys

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--suffix', default='', help='e.g. -open-source; keeps older delivered archives intact')
parser.add_argument('--out', type=Path, help='Artifact directory inside project dist')
args = parser.parse_args()
if not re.fullmatch(r'[a-zA-Z0-9-]*', args.suffix):
    raise ValueError('Invalid artifact suffix')

root = Path(__file__).resolve().parent.parent
out = args.out.resolve() if args.out else root / "dist"
if out != root / 'dist' and not out.is_relative_to(root / 'dist'):
    raise ValueError('Output must stay inside project dist')
out.mkdir(parents=True, exist_ok=True)
excluded = {".git", ".gradle", ".work", ".kotlin", "build", "dist", "__pycache__"}
version = re.search(r"versionName = '([^']+)'", (root / "app/build.gradle").read_text()).group(1)
runtime = root / "omr-mobile/build/generated/runtime"
if not runtime.is_dir():
    runtime = root / "omr-mobile/vendor/runtime"
manifest_path = runtime / "assets/omr-mobile/manifest.json"
manifest = json.loads(manifest_path.read_text(encoding="utf-8"))

def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()

for name, expected in manifest["archives"].items():
    if sha(manifest_path.parent / name) != expected:
        raise ValueError("Runtime archive changed: " + name)
for abi in ("arm64-v8a", "x86_64"):
    if sha(runtime / "jniLibs" / abi / "libfoliojava.so") != manifest["files"][f"jni/{abi}/libfoliojava.so"]:
        raise ValueError("Launcher changed: " + abi)
source_root = root / "omr-mobile/vendor/public-sources"
sources = json.loads((source_root / 'SOURCE-MANIFEST.json').read_text(encoding='utf-8'))
for item in sources['archives']:
    if sha(source_root / item['path']) != item['sha256']:
        raise ValueError("Corresponding OpenJDK source changed: " + item['path'])
target = out / f"folio-{version}{args.suffix}-source.zip"
pending = target.with_suffix('.zip.pending')
count = 0
with zipfile.ZipFile(pending, "w", zipfile.ZIP_DEFLATED) as archive:
    def add(path, relative):
        global count
        info = zipfile.ZipInfo(f"folio-android/{relative}")
        info.date_time = (2026, 9, 15, 0, 0, 0)
        info.create_system = 3
        info.external_attr = (0o100755 if path.name == "gradlew" or path.suffix == ".sh" else 0o100644) << 16
        info.compress_type = zipfile.ZIP_STORED if path.suffix in {".zip", ".jar", ".xz"} else zipfile.ZIP_DEFLATED
        with path.open("rb") as source, archive.open(info, "w", force_zip64=True) as destination:
            shutil.copyfileobj(source, destination, length=1024 * 1024)
        count += 1
    for directory, folders, files in os.walk(root):
        folders[:] = sorted(f for f in folders if f not in excluded)
        if Path(directory) == root:
            folders[:] = [f for f in folders if f != 'res']  # Private incoming diagnostic reports.
        for name in sorted(files):
            path = Path(directory) / name
            relative = path.relative_to(root).as_posix()
            if relative.startswith(("omr-mobile/vendor/runtime/", "omr-mobile/vendor/inputs/")):
                continue
            if path.is_symlink() or name in {"local.properties", "signing.json", "keystore.properties"} or path.suffix in {".jks", ".keystore", ".log", ".download"}:
                continue
            if name == '.env' or (name.startswith('.env.') and name != '.env.example') or name.startswith('folio-diagnostics-'):
                continue
            add(path, relative)
    for path in sorted(runtime.rglob("*")):
        if path.is_file():
            add(path, "omr-mobile/vendor/runtime/" + path.relative_to(runtime).as_posix())
subprocess.run([sys.executable, str(root / 'tools/verify-release-resources.py'), str(pending)], check=True)
pending.replace(target)
lines = []
for path in sorted(out.iterdir()):
    if path.suffix in {".apk", ".aab", ".zip"}:
        lines.append(f"{sha(path)}  {path.name}")
(out / "SHA256SUMS.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
print(json.dumps({"archive": str(target), "files": count, "bytes": target.stat().st_size,
                  "sha256": sha(target)}, indent=2))
