"""Create runtime-source archives without optional demo/test fonts or Lucida overrides.

Original downloads remain private build inputs; these derived archives are the ones distributed.
No runtime implementation or Android code patch is removed.
"""
from pathlib import Path
import hashlib
import json
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def main():
    target = ROOT / 'omr-mobile/vendor/public-sources'
    target.mkdir(parents=True, exist_ok=True)
    lock = json.loads((ROOT / 'omr-mobile/RUNTIME-LOCK.json').read_text())
    records = []
    for name in ('openjdk21-source.zip', 'android-openjdk-build-source.zip'):
        source = ROOT / 'omr-mobile/vendor/inputs/source' / name
        original = next(x for x in lock['artifacts'] if x['path'] == 'source/' + name)
        if digest(source) != original['sha256']:
            raise ValueError('Source download changed: ' + name)
        destination = target / name
        removed = []
        with zipfile.ZipFile(source) as before, zipfile.ZipFile(destination, 'w', zipfile.ZIP_DEFLATED) as after:
            after.comment = before.comment
            for info in before.infolist():
                relative = info.filename.partition('/')[2]
                if (relative.startswith(('test/', 'src/demo/', 'jre_override/lib/fonts/'))
                        or relative.lower().endswith(('.ttf', '.otf', '.bfc'))):
                    if not info.is_dir(): removed.append(relative)
                    continue
                after.writestr(info, before.read(info))
        records.append(dict(path=name, originalUrl=original['url'], originalSha256=original['sha256'],
                            sha256=digest(destination), removed=removed))
    (target / 'SOURCE-MANIFEST.json').write_text(json.dumps(dict(
        policy=1, description='Runtime source unchanged; optional tests/demos and bundled legacy font assets excluded.',
        archives=records), indent=2) + '\n', encoding='utf-8')
    print(json.dumps([dict(path=x['path'], sha256=x['sha256'], removedFiles=len(x['removed'])) for x in records]))


if __name__ == '__main__':
    main()
