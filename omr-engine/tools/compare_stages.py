"""Compare canonical stage output; IDs/timing/profile paths are outside snapshots.
Usage: python compare_stages.py experiment-root report.json
Requires complete reference and candidate runs for every discovered score.
"""
from pathlib import Path
import argparse, json, sys

STAGES=['LOAD','BINARY','SCALE','GRID','HEADERS','STEM_SEEDS','BEAMS','LEDGERS','HEADS','STEMS','REDUCTION','CUE_BEAMS','TEXTS','MEASURES','CHORDS','CURVES','SYMBOLS','LINKS','RHYTHMS','PAGE']
def differences(a,b,path='$'):
    if isinstance(a,(int,float)) and not isinstance(a,bool) and isinstance(b,(int,float)) and not isinstance(b,bool):
        return [] if a==b else [(path,a,b)]
    if type(a)!=type(b):return [(path,a,b)]
    if isinstance(a,dict):
        result=[]
        for key in sorted(a.keys()|b.keys()):
            result+=differences(a.get(key),b.get(key),path+'.'+key)
            if len(result)>=12:return result[:12]
        return result
    if isinstance(a,list):
        if len(a)!=len(b):return [(path+'.length',len(a),len(b))]
        result=[]
        for i,(left,right) in enumerate(zip(a,b)):
            result+=differences(left,right,f'{path}[{i}]')
            if len(result)>=12:return result[:12]
        return result
    return [] if a==b else [(path,a,b)]

def compare(root, candidate_root=None):
    result=dict(complete=True,compared=0,identical=0,scores={},divergences=[])
    for reference in sorted((root/'reference').iterdir()):
        if not reference.is_dir():continue
        candidate=(candidate_root or root/'candidate')/reference.name
        complete=all((p/'trace/COMPLETE').is_file() for p in [reference,candidate])
        result['complete'] &= complete
        summary=dict(complete=complete,stages=0,identical=0,firstDivergence=None)
        expected_files=list((reference/'trace').glob('page-*/*.json'))
        files=sorted(expected_files,key=lambda p:(p.parent.name,STAGES.index(p.stem)))
        for ref in files:
            rel=ref.relative_to(reference/'trace');other=candidate/'trace'/rel
            if not other.is_file():
                result['complete']=False;continue
            left=json.loads(ref.read_text());right=json.loads(other.read_text())
            diff=differences(left,right)
            summary['stages']+=1;result['compared']+=1
            if not diff:summary['identical']+=1;result['identical']+=1
            else:
                entry=dict(score=reference.name,stage=str(rel),differences=diff)
                if summary['firstDivergence'] is None:summary['firstDivergence']=entry
                result['divergences'].append(entry)
        result['scores'][reference.name]=summary
    result['passed']=result['complete'] and result['compared']>0 and result['compared']==result['identical']
    return result
if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root',type=Path)
    parser.add_argument('report',type=Path)
    parser.add_argument('--candidate-root',type=Path)
    args=parser.parse_args()
    report=compare(args.root,args.candidate_root);args.report.write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in report.items() if k!='divergences'},indent=2))
    if not report['passed']:sys.exit(1)
