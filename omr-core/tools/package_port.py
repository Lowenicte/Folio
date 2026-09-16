"""Package the two experimental modules as a standalone AGPL source project.
Run after :omr-lab:assembleDebug. Does not modify/package the production app.
"""
from pathlib import Path
import hashlib
import json
import shutil
import zipfile

root = Path(__file__).resolve().parents[2]
core = root / 'omr-core'
manifest = json.loads((core / 'UPSTREAM.json').read_text())
for entry in manifest:
    entry['modifiedSha256'] = hashlib.sha256((core / entry['file']).read_bytes()).hexdigest()
(core / 'UPSTREAM.json').write_text(json.dumps(manifest, indent=2), encoding='utf-8')
dist = root / 'dist'
dist.mkdir(exist_ok=True)
apk = dist / 'folio-omr-lab-0.1.apk'
shutil.copy2(root / 'omr-lab/build/outputs/apk/debug/omr-lab-debug.apk', apk)
archive = dist / 'folio-omr-lab-0.1-source.zip'
settings = (root / 'settings.gradle').read_text()
settings = settings.replace("rootProject.name = 'Folio'", "rootProject.name = 'FolioOmrLab'")
settings = settings.replace("include ':app'", '')
with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED) as out:
    out.writestr('settings.gradle', settings)
    out.write(core / 'LICENSE', 'LICENSE')
    out.write(core / 'NOTICE', 'NOTICE')
    out.writestr('README.md', '# Folio OMR Lab 0.1\n\nIndependent experimental Android project. See omr-core/README.md for scope, licenses, build and tests. Requires JDK 17 and Android SDK 36. Configure ANDROID_HOME or local.properties.\n')
    for name in ['build.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat']:
        out.write(root / name, name)
    for folder in ['gradle', 'omr-core', 'omr-lab']:
        for path in sorted((root / folder).rglob('*')):
            relative = path.relative_to(root)
            if not path.is_file() or any(part in {'build', '.gradle', '__pycache__'} for part in relative.parts):
                continue
            out.write(path, relative.as_posix())
    out.write(root / 'docs/AUDIVERIS-ANDROID.md', 'docs/AUDIVERIS-ANDROID.md')
for path in [apk, archive]:
    print(path.name, path.stat().st_size, hashlib.sha256(path.read_bytes()).hexdigest())
