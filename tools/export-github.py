"""Export Git-visible project files into a new, independent local repository.

Never copies the parent workspace's history. No remote, commit or push is performed.
"""
from pathlib import Path
import argparse
import json
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    target = args.out.resolve()
    if not target.is_relative_to(ROOT / 'dist'):
        raise ValueError('Export must be inside this project dist directory')
    if target.exists():
        raise ValueError('Refusing to overwrite an existing export')
    raw = subprocess.check_output(['git', 'ls-files', '-z', '--cached', '--others', '--exclude-standard', '--', '.'], cwd=ROOT)
    files = sorted(set(raw.decode('utf-8').split('\0')) - {''})
    target.mkdir(parents=True)
    for name in files:
        path = ROOT / name
        if not path.is_file(): continue
        if path.is_symlink() or not path.resolve().is_relative_to(ROOT):
            raise ValueError('Non-project file: ' + name)
        if name.split('/')[0] in ('res', '.work', 'dist', '.git'):
            raise ValueError('Private or generated directory: ' + name)
        if path.stat().st_size > 100 * 1024 * 1024:
            raise ValueError('Use Release attachments for large file: ' + name)
        destination = target / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, destination)
    subprocess.run(['git', 'init', '--initial-branch=codex/open-source', str(target)], check=True)
    print(json.dumps(dict(directory=str(target), files=len(files), remote=None, committed=False)))


if __name__ == '__main__':
    main()
