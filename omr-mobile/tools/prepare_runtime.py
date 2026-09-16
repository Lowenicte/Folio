"""Build offline payload from pinned inputs and the source-built recognition engine."""
from pathlib import Path, PurePosixPath
import argparse, hashlib, json, platform, subprocess, tarfile, zipfile

ROOT = Path(__file__).resolve().parents[2]

def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--inputs', type=Path, default=ROOT / 'omr-mobile/vendor/inputs')
    parser.add_argument('--dependencies', type=Path, default=ROOT / 'omr-engine/vendor/dependencies')
    parser.add_argument('--ndk', type=Path, required=True, help='Android NDK 27.2.12479018')
    args = parser.parse_args()
    lock = json.loads((ROOT / 'omr-mobile/RUNTIME-LOCK.json').read_text(encoding='utf-8'))
    for item in lock['artifacts']:
        if item['path'].startswith('source/'):
            continue
        path = (args.dependencies / Path(item['path']).name if item['path'].startswith('dependencies/')
                else args.inputs / item['path'])
        if digest(path) != item['sha256']:
            raise ValueError(f'Pinned input changed: {path}')
    if '27.2.12479018' not in (args.ndk / 'source.properties').read_text():
        raise ValueError('Use the pinned NDK 27.2.12479018')
    host = {'Windows': 'windows-x86_64', 'Linux': 'linux-x86_64', 'Darwin': 'darwin-x86_64'}[platform.system()]
    toolchain = args.ndk / 'toolchains/llvm/prebuilt' / host
    generated = ROOT / 'omr-mobile/build/generated/runtime'
    assets = generated / 'assets/omr-mobile'
    assets.mkdir(parents=True, exist_ok=True)
    records = {}
    font_root = ROOT / 'omr-mobile/vendor/fonts'
    font_lock = json.loads((font_root / 'PROVENANCE.json').read_text(encoding='utf-8'))
    for item in font_lock['files']:
        if digest(font_root / item['path']) != item['sha256']:
            raise ValueError('Unverified replacement font: ' + item['path'])

    def put(archive, namespace, name, data):
        records[namespace + '/' + name] = hashlib.sha256(data).hexdigest()
        item = zipfile.ZipInfo(name, (2026, 9, 15, 0, 0, 0))
        item.compress_type = zipfile.ZIP_DEFLATED
        archive.writestr(item, data)

    def jre_entries(arch):
        entries = {}
        for name in ('universal.tar.xz', f'bin-{arch}.tar.xz'):
            with tarfile.open(args.inputs / 'jre21' / name) as tar:
                for item in tar:
                    if not item.isfile():
                        continue
                    path = PurePosixPath(item.name)
                    if path.is_absolute() or '..' in path.parts:
                        raise ValueError('Invalid JRE path')
                    entries[str(path)] = tar.extractfile(item).read()
        return entries

    with zipfile.ZipFile(assets / 'common.zip', 'w') as archive:
        for name, data in sorted(jre_entries('x86_64').items()):
            # Never redistribute upstream Lucida or its binary font configurations.
            if name.startswith(('lib/fonts/', 'lib/fontconfig')):
                continue
            if '.so' not in Path(name).name and not name.startswith('bin/') and name != 'release':
                put(archive, 'common', 'jre/' + name, data)
        for item in font_lock['files']:
            name = item['path']
            prefix = 'jre/lib/fonts/' if name.endswith('.ttf') else 'jre/legal/folio-fonts/'
            put(archive, 'common', prefix + name, (font_root / name).read_bytes())
        put(archive, 'common', 'jre/lib/fontconfig.properties',
            (ROOT / 'omr-mobile/src/main/resources/fontconfig.properties').read_bytes())
        for path in sorted(args.dependencies.glob('*.jar')):
            # Legacy non-free JAI is no longer referenced by 5.11 recognition; omit it.
            if path.name in ('audiveris.jar', 'jai-core-1.1.3.jar') or '-windows-' in path.name:
                continue
            put(archive, 'common', 'app/' + path.name, path.read_bytes())
        put(archive, 'common', 'app/omr-engine.jar', (ROOT / 'omr-engine/build/libs/omr-engine.jar').read_bytes())
        put(archive, 'common', 'tessdata/eng.traineddata', (args.inputs / 'tessdata/eng.traineddata').read_bytes())
    for arch, abi, triple in [('x86_64', 'x86_64', 'x86_64-linux-android'), ('arm64', 'arm64-v8a', 'aarch64-linux-android')]:
        native = generated / 'jniLibs' / abi
        native.mkdir(parents=True, exist_ok=True)
        compiler = toolchain / 'bin' / ('clang.exe' if platform.system() == 'Windows' else 'clang')
        executable = native / 'libfoliojava.so'
        subprocess.run([str(compiler), '--target=' + triple + '26', '-O2', '-fPIE', '-pie',
                        '-Wl,-z,max-page-size=16384', str(ROOT / 'omr-mobile/src/main/cpp/launcher.c'),
                        '-ldl', '-o', str(executable)], check=True)
        records[f'jni/{abi}/libfoliojava.so'] = digest(executable)
        with zipfile.ZipFile(assets / (abi + '.zip'), 'w') as archive:
            for name, data in sorted(jre_entries(arch).items()):
                if '.so' in Path(name).name or name == 'release':
                    put(archive, abi, 'jre/' + name, data)
            for path in sorted((args.inputs / 'natives').glob('*-android-' + arch + '.jar')):
                with zipfile.ZipFile(path) as jar:
                    for name in jar.namelist():
                        if name.startswith('lib/') and name.endswith('.so'):
                            put(archive, abi, 'ocr-libs/' + Path(name).name, jar.read(name))
            cpp = toolchain / 'sysroot/usr/lib' / triple / 'libc++_shared.so'
            put(archive, abi, 'ocr-libs/libc++_shared.so', cpp.read_bytes())
    archives = {path.name: digest(path) for path in sorted(assets.glob('*.zip'))}
    manifest = {'format': 1, 'distributionPolicy': 1, 'engine': 'Audiveris 5.11.0', 'runtime': 'OpenJDK 21.0.1 Android',
                'archives': archives, 'files': records}
    manifest['id'] = hashlib.sha256(json.dumps({'archives': archives, 'launchers': {
        key: value for key, value in records.items() if key.startswith('jni/')}}, sort_keys=True).encode()).hexdigest()
    (assets / 'manifest.json').write_text(json.dumps(manifest, indent=2), encoding='utf-8')
    print(json.dumps({'id': manifest['id'], 'bytes': sum(p.stat().st_size for p in assets.glob('*')),
                      'files': len(records)}, indent=2))

if __name__ == '__main__':
    main()
