"""Fetch build inputs with TLS and SHA-256 validation; never executed by the app."""
from pathlib import Path
import hashlib
import json
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
lock = json.loads((ROOT / 'omr-mobile/RUNTIME-LOCK.json').read_text(encoding='utf-8'))
artifacts = list(lock['artifacts'])
source_lock = ROOT / 'omr-engine/vendor/sources/SOURCE-LOCK.json'
if source_lock.is_file():
    for source in json.loads(source_lock.read_text(encoding='utf-8')):
        if 'sha256' in source:
            artifacts.append({'path': 'sources/' + source['name'], 'url': source['url'], 'sha256': source['sha256']})
for artifact in artifacts:
    relative = Path(artifact['path'])
    destination = (ROOT / 'omr-engine/vendor' / relative if relative.parts[0] in ('dependencies', 'sources')
                   else ROOT / 'omr-mobile/vendor/inputs' / relative)
    destination.parent.mkdir(parents=True, exist_ok=True)
    if destination.is_file() and hashlib.sha256(destination.read_bytes()).hexdigest() == artifact['sha256']:
        continue
    pending = destination.with_name(destination.name + '.download')
    try:
        with urllib.request.urlopen(artifact['url'], timeout=120) as response, pending.open('wb') as output:
            while block := response.read(1024 * 1024):
                output.write(block)
        if hashlib.sha256(pending.read_bytes()).hexdigest() != artifact['sha256']:
            raise ValueError('Checksum mismatch: ' + artifact['path'])
        pending.replace(destination)
        print(artifact['path'])
    finally:
        pending.unlink(missing_ok=True)
