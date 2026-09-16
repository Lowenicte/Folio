"""On-device OpenJDK/Audiveris corpus gate; never substitutes desktop execution."""
from pathlib import Path
import argparse, subprocess, json, time, hashlib

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554')
p.add_argument('--out',type=Path,required=True)
a=p.parse_args()
root=Path(__file__).resolve().parents[2]
adb=root.parent/'lifehub-android/.android-sdk/platform-tools/adb.exe'
base='/data/local/tmp/folio-omr'
command=(root/'.work/audiveris-alignment/mobile-jvm/run-shell.txt').read_text()
if a.out.exists():raise SystemExit('Refusing to overwrite a prior audit')
a.out.mkdir(parents=True)
def run(*args,**kw):return subprocess.run([str(adb),'-s',a.serial,*map(str,args)],check=True,**kw)
for name in ['railgun','beethoven28']:
    dest=a.out/name;dest.mkdir()
    source=root/'.work/omr-benchmark/inputs'/f'{name}.tiff'
    run('push',source,f'{base}/{name}.tiff')
    cmd=command.replace(f'{base}/page-01.png',f'{base}/{name}.tiff').replace(f'{base}/output',f'{base}/{name}-output').replace(f'{base}/trace',f'{base}/{name}-trace')
    start=time.monotonic()
    with (dest/'engine.log').open('wb') as log:
        result=subprocess.run([str(adb),'-s',a.serial,'shell',cmd],stdout=log,stderr=subprocess.STDOUT)
    metadata={'serial':a.serial,'inputSha256':hashlib.sha256(source.read_bytes()).hexdigest(),'exitCode':result.returncode,'seconds':time.monotonic()-start,'command':cmd}
    (dest/'run.json').write_text(json.dumps(metadata,indent=2))
    run('pull',f'{base}/{name}-trace',dest/'trace')
    run('pull',f'{base}/{name}-output',dest/'output')
    print(name,metadata['exitCode'],metadata['seconds'],flush=True)
    if result.returncode:raise SystemExit(result.returncode)
