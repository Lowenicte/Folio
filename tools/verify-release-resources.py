"""Fail closed on legacy fonts, private files and ML Kit in public ZIP/APK artifacts.

Checks nested ZIP/JAR/APK archives (including the embedded JVM payload).
This is a release integrity gate, not a blanket legal opinion.
"""
import argparse
import hashlib
import io
import json
import re
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
HISTORY = json.loads((ROOT / 'docs/open-source-inputs-20260916.json').read_text(encoding='utf-8'))
BLOCKED = {x['sha256'] for p, x in HISTORY['fonts'].items()
           if not p.endswith(('/Bravura.otf', '/Leland.otf'))}
APPROVED = {x['sha256'] for x in json.loads((ROOT / 'docs/APPROVED-FONTS.json').read_text())}
FORBIDDEN_NAMES = {'jazzperc.ttf', 'primus.ttf', 'musicalsymbols.ttf', 'finalejazz.otf', 'finalejazztext.otf'}


def scan_archive(path):
    findings, fonts = [], []
    def scan(stream, label, depth=0):
        if depth > 6:
            findings.append(label + ': archive nesting limit'); return
        with zipfile.ZipFile(stream) as archive:
            for info in archive.infolist():
                if info.is_dir(): continue
                name = info.filename
                leaf = name.rsplit('/', 1)[-1].lower()
                location = label + '!' + name
                if (name.startswith(('folio-android/res/', 'folio-android/.work/', 'folio-android/.git/'))
                        or leaf.endswith(('.jks', '.keystore', '.p12')) or leaf.startswith('folio-diagnostics-')
                        or leaf in ('.env', 'signing.json', 'keystore.properties', 'local.properties')
                        or (leaf.startswith('.env.') and leaf != '.env.example')):
                    findings.append(location + ': private file')
                if info.file_size < 4 * 1024 * 1024 and leaf.endswith(('.txt', '.md', '.json', '.yaml', '.yml', '.properties', '.pem', '.java', '.py', '.ps1')):
                    data = archive.read(info)
                    # A marker mentioned in a public parser comment is not a private key:
                    # require an encoded payload after it (including JSON-escaped line breaks).
                    if re.search(rb'-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----[\s\\nr"]+[A-Za-z0-9+/=]{40,}|\bgh[pousr]_[A-Za-z0-9]{30,}\b|\bgithub_pat_[A-Za-z0-9_]{40,}\b|\bAIza[0-9A-Za-z_-]{35}\b', data):
                        findings.append(location + ': secret pattern (value not logged)')
                if leaf.endswith(('.ttf', '.otf')):
                    value = hashlib.sha256(archive.read(info)).hexdigest()
                    fonts.append(dict(path=location, sha256=value))
                    if value not in APPROVED or value in BLOCKED or leaf in FORBIDDEN_NAMES or leaf.startswith('lucida'):
                        findings.append(location + ': unapproved font')
                elif leaf.endswith(('.zip', '.jar', '.apk')):
                    scan(io.BytesIO(archive.read(info)), location, depth + 1)
                elif leaf.endswith(('.tar.xz', '.tar.gz')):
                    # Public packages must not contain the original, unfiltered upstream runtimes.
                    findings.append(location + ': unfiltered input archive')
                elif leaf.endswith('.dex') and b'Lcom/google/mlkit/' in archive.read(info):
                    findings.append(location + ': proprietary ML Kit classes')
                if name == 'assets/omr-mobile/manifest.json':
                    if json.loads(archive.read(info)).get('distributionPolicy') != 1:
                        findings.append(location + ': legacy runtime policy')
    scan(path, path.name)
    return dict(artifact=path.name, passed=not findings, findings=findings, fonts=fonts)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('artifacts', type=Path, nargs='+')
    parser.add_argument('--report', type=Path)
    args = parser.parse_args()
    results = [scan_archive(path) for path in args.artifacts]
    output = json.dumps(results, ensure_ascii=False, indent=2) + '\n'
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(output, encoding='utf-8')
    print(json.dumps([dict(artifact=r['artifact'], passed=r['passed'], fonts=len(r['fonts']), findings=r['findings']) for r in results]))
    if any(not r['passed'] for r in results): raise SystemExit(1)
