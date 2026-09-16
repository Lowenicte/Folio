"""Compare port candidates to existing independently derived Railgun vector reference.
Usage: python evaluate_port.py desktop.json prior-results.json metrics.json
No PDFs, trained model weights or private score images are distributed here.
"""
import json
from pathlib import Path
import sys

prediction=json.loads(Path(sys.argv[1]).read_text())
reference=json.loads(Path(sys.argv[2]).read_text())
pages=[]
for pred,ref in zip(prediction[17:],reference['railgun']):
    candidates=[]
    boxes=[m[1:] for m in pred['measures']]
    truth=ref['vector_reference']['boxes']
    for i,p in enumerate(boxes):
        for j,g in enumerate(truth):
            intersection=max(0,min(p[2],g[2])-max(p[0],g[0]))
            iou=intersection/(p[2]-p[0]+g[2]-g[0]-intersection) if intersection else 0
            coverage=max(0,min(p[3],g[3])-max(p[1],g[1]))/(g[3]-g[1])
            if iou>=.8 and coverage>=.9:candidates.append((iou,i,j))
    usedp=set();usedg=set()
    for _,i,j in sorted(candidates,reverse=True):
        if i not in usedp and j not in usedg:usedp.add(i);usedg.add(j)
    pages.append(dict(page=ref['page'],tp=len(usedp),fp=len(boxes)-len(usedp),fn=len(truth)-len(usedg)))
totals={key:sum(p[key] for p in pages) for key in ['tp','fp','fn']}
totals.update(precision=totals['tp']/(totals['tp']+totals['fp']),recall=totals['tp']/(totals['tp']+totals['fn']),pages=pages)
totals['binaryDifferences']=sum(p['binaryDifferences'] for p in prediction)
totals['pixelsCompared']=sum(p['width']*p['height'] for p in prediction)
Path(sys.argv[3]).write_text(json.dumps(totals,indent=2),encoding='utf-8')
print(json.dumps(totals,indent=2))
