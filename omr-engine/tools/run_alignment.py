"""Run the unchanged binary and the source-built engine on identical inputs.
The reference classpath puts original audiveris.jar FIRST; candidate excludes it.
Each run uses its own APPDATA profile and output directory. No user preferences changed.
"""
from pathlib import Path
import argparse, hashlib, json, os, shutil, subprocess, time

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--mode',choices=['reference','candidate','headless'],required=True)
parser.add_argument('--score',choices=['beethoven28','railgun'],required=True)
parser.add_argument('--target',default='PAGE')
parser.add_argument('--pages',default=None,help='Optional Audiveris sheet selection, e.g. 1 or 1-2')
parser.add_argument('--out',type=Path,required=True)
parser.add_argument('--input',type=Path,help='Override the private benchmark TIFF input')
parser.add_argument('--distribution',type=Path,help='Audiveris 5.11.0 distribution root (app/ and runtime/)')
parser.add_argument('--ocr-data',type=Path,help='Pinned eng.traineddata file')
parser.add_argument('--engine',type=Path,help='Source-built engine JAR')
args=parser.parse_args()
root=Path(__file__).resolve().parents[2]
distribution=(args.distribution or root/'.work/omr-benchmark/audiveris/SourceDir/Audiveris').resolve()
engine=(args.engine or root/'omr-engine/build/libs/omr-engine.jar').resolve()
input_file=(args.input or root/'.work/omr-benchmark/inputs'/f'{args.score}.tiff').resolve()
out=args.out.resolve()/args.mode/args.score
if out.exists():raise SystemExit(f'Refusing to overwrite existing run: {out}')
out.mkdir(parents=True)
immutable_engine=out/'engine-under-test.jar'
shutil.copy2(engine,immutable_engine)
engine=immutable_engine
profile=out/'profile';profile.mkdir()
tess=profile/'AudiverisLtd/audiveris/config/tessdata';tess.mkdir(parents=True)
original_tess=(args.ocr_data or Path(os.environ['APPDATA'])/'AudiverisLtd/audiveris/config/tessdata/eng.traineddata').resolve()
if not original_tess.is_file():raise SystemExit('Install the benchmark English OCR data before running')
shutil.copy2(original_tess,tess/'eng.traineddata')
jars=sorted((distribution/'app').glob('*.jar'))
classpath=[str(p) for p in jars if p.name!='audiveris.jar']
if args.mode=='reference':classpath.insert(0,str(distribution/'app/audiveris.jar'))
classpath.insert(0 if args.mode!='reference' else len(classpath),str(engine))
trace=out/'trace';output=out/'output'
command=[str(distribution/'runtime/bin/java.exe'),'-Xmx3g','-Djava.awt.headless=true',
 f'-Dfolio.omr.trace={trace}',f'-Dfolio.omr.target={args.target}',
 '-cp',os.pathsep.join(classpath),'org.audiveris.omr.Main',
 '-batch','-output',str(output),'-run','org.folio.omr.engine.StagedRun','--',str(input_file)]
environment=os.environ.copy();environment['APPDATA']=str(profile)
if args.pages:
    separator=command.index('--');command[separator:separator]=['-sheets',args.pages]
if args.mode=='headless':
    command=[str(distribution/'runtime/bin/java.exe'),'-Xmx3g','-Djava.awt.headless=true',
        '-cp',os.pathsep.join(classpath),'org.folio.omr.engine.HeadlessEngine',str(input_file),str(output),str(trace)]
    if args.pages:command.append(args.pages)
metadata=dict(mode=args.mode,score=args.score,target=args.target,inputSha256=hashlib.sha256(input_file.read_bytes()).hexdigest(),
 engineSha256=hashlib.sha256(engine.read_bytes()).hexdigest(),referenceSha256=hashlib.sha256((distribution/'app/audiveris.jar').read_bytes()).hexdigest(),
 tessdataSha256=hashlib.sha256(original_tess.read_bytes()).hexdigest(),command=command)
(out/'run.json').write_text(json.dumps(metadata,indent=2),encoding='utf-8')
start=time.monotonic()
with (out/'engine.log').open('wb') as log:
    result=subprocess.run(command,env=environment,stdout=log,stderr=subprocess.STDOUT)
metadata.update(exitCode=result.returncode,seconds=time.monotonic()-start,completed=(trace/'COMPLETE').exists())
(out/'run.json').write_text(json.dumps(metadata,indent=2),encoding='utf-8')
print(args.mode,args.score,metadata['exitCode'],metadata['seconds'],metadata['completed'],flush=True)
if result.returncode or not metadata['completed']:raise SystemExit(1)
