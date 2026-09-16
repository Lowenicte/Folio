"""Inventory actual font metadata and verify existing locked inputs; no downloads.

This verifies integrity and provenance evidence, not legal permission.
Run: python tools/audit-open-source-inputs.py --output docs/open-source-inputs.json
"""
import argparse
import hashlib
import json
from pathlib import Path
import struct
import tarfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def font_metadata(data):
    names = {}
    count = struct.unpack_from('>H', data, 4)[0]
    for index in range(count):
        tag, _, offset, _ = struct.unpack_from('>4sIII', data, 12 + index * 16)
        if tag != b'name':
            continue
        _, records, strings = struct.unpack_from('>HHH', data, offset)
        for i in range(records):
            platform, _, _, name, size, start = struct.unpack_from('>HHHHHH', data, offset + 6 + i * 12)
            if name not in (0, 1, 5, 13, 14):
                continue
            raw = data[offset + strings + start:offset + strings + start + size]
            value = raw.decode('utf-16-be' if platform in (0, 3) else 'mac_roman', errors='replace')
            values = names.setdefault(str(name), [])
            if value not in values:
                values.append(value)
    return {'sha256': hashlib.sha256(data).hexdigest(), 'nameTable': names}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    lock = json.loads((ROOT / 'omr-mobile/RUNTIME-LOCK.json').read_text(encoding='utf-8'))
    sources = json.loads((ROOT / 'omr-engine/vendor/sources/SOURCE-LOCK.json').read_text(encoding='utf-8'))
    artifacts = list(lock['artifacts']) + [dict(path='sources/' + s['name'], url=s['url'], sha256=s['sha256']) for s in sources]
    results = []
    for item in artifacts:
        name = Path(item['path'])
        base = 'omr-engine/vendor' if name.parts[0] in ('dependencies', 'sources') else 'omr-mobile/vendor/inputs'
        path = ROOT / base / name
        actual = sha(path) if path.is_file() else None
        results.append(dict(path=path.relative_to(ROOT).as_posix(), url=item['url'], expected=item['sha256'], actual=actual, match=actual == item['sha256']))
    fonts = {}
    for path in sorted((ROOT / 'omr-engine/src/upstream/resources/res').iterdir()):
        if path.suffix.lower() in ('.otf', '.ttf'):
            fonts[path.relative_to(ROOT).as_posix()] = font_metadata(path.read_bytes())
    with tarfile.open(ROOT / 'omr-mobile/vendor/inputs/jre21/universal.tar.xz') as archive:
        for member in archive.getmembers():
            if member.isfile() and member.name.endswith('.ttf'):
                fonts['runtime-universal/' + member.name] = font_metadata(archive.extractfile(member).read())
    with zipfile.ZipFile(ROOT / 'omr-mobile/vendor/inputs/source/openjdk21-source.zip') as archive:
        source_commit = archive.comment.decode('ascii', errors='replace')
    report = dict(scope='Integrity and embedded metadata only; not a legal clearance',
                  lockedInputs=results, allInputsMatch=all(x['match'] for x in results),
                  openjdkSourceZipComment=source_commit, fonts=fonts)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(dict(inputs=len(results), allInputsMatch=report['allInputsMatch'], fonts=len(fonts), openjdkSourceZipComment=source_commit)))
    if not report['allInputsMatch']:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
