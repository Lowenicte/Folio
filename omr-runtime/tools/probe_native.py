"""Development gate for the relocated original engine, before Android packaging.
Windows workspace bootstrap; input is byte gray, not a desktop-rendered image API.
"""
from pathlib import Path
import argparse, os, subprocess

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--build',action='store_true')
parser.add_argument('--forbid-desktop',action='store_true')
parser.add_argument('--input',type=Path,required=True)
parser.add_argument('--width',type=int,required=True)
parser.add_argument('--height',type=int,required=True)
parser.add_argument('--out',type=Path,required=True)
args=parser.parse_args()
root=Path(__file__).resolve().parents[2];workspace=root.parent
jdk=workspace/'lifehub-android/.build-tools/jdk-17.0.20+8'
engine_jdk=root/'.work/audiveris-alignment/jdk/jdk-25.0.4.1+1'
distribution=root/'.work/omr-benchmark/audiveris/SourceDir/Audiveris'
args.out=args.out.resolve();args.out.mkdir(parents=True,exist_ok=True)
if args.build:
    env=os.environ.copy();env['JAVA_HOME']=str(jdk);env['GRADLE_USER_HOME']=str(workspace/'lifehub-android/.gradle')
    command=[str(workspace/'lifehub-android/.build-tools/gradle-9.4.1/bin/gradle.bat'),'-p',str(root),'-PwithNativeAudiveris=true',f'-PengineJdk={engine_jdk}',':omr-runtime:jar',':omr-engine:jar']
    with (args.out/'build.log').open('wb') as log:
        result=subprocess.run(command,env=env,stdout=log,stderr=subprocess.STDOUT)
    if result.returncode:print((args.out/'build.log').read_text(errors='replace')[-5000:]);raise SystemExit(result.returncode)
    asm=workspace/'lifehub-android/.gradle/caches/modules-2/files-2.1/org.ow2.asm'
    cp=os.pathsep.join(str(next((asm/name/'9.9').rglob('*.jar'))) for name in ['asm','asm-commons','asm-tree'])
    classes=root/'omr-runtime/build/tools';classes.mkdir(parents=True,exist_ok=True)
    subprocess.run([str(jdk/'bin/javac.exe'),'-cp',cp,'-d',str(classes),str(root/'omr-runtime/tools/PortableJar.java'),str(root/'omr-runtime/tools/ForbiddenDesktopLauncher.java')],check=True)
    subprocess.run([str(jdk/'bin/java.exe'),'-cp',str(classes)+os.pathsep+cp,'PortableJar',str(root/'omr-runtime/build/portable.jar'),str(jdk/'jmods/java.desktop.jmod'),str(root/'omr-engine/build/libs/omr-engine.jar'),str(distribution/'app/ij-1.54p.jar'),str(root/'omr-runtime/build/libs/omr-runtime.jar')],check=True)
cp=[root/'omr-runtime/build/portable.jar',root/'omr-core/build/classes/java/main']
cp.append(root/'.work/audiveris-alignment/native/slf4j-simple-2.0.17.jar')
cp += [p for p in sorted((distribution/'app').glob('*.jar')) if p.name not in ['audiveris.jar','ij-1.54p.jar'] and not p.name.startswith('logback-')]
command=[str(distribution/'runtime/bin/java.exe'),'-Djava.awt.headless=true','-cp',os.pathsep.join(map(str,cp)),'org.folio.omr.runtime.NativeGridEngine',str(args.input.resolve()),str(args.width),str(args.height),str(args.out/'profile'),str(args.out/'trace')]
if args.forbid_desktop:
    command=[command[0],command[1],'-cp',str(root/'omr-runtime/build/tools'),'ForbiddenDesktopLauncher',os.pathsep.join(map(str,cp))]+command[4:]
with (args.out/'run.log').open('wb') as log:
    result=subprocess.run(command,stdout=log,stderr=subprocess.STDOUT)
print((args.out/'run.log').read_text(errors='replace')[-6500:])
raise SystemExit(result.returncode)
