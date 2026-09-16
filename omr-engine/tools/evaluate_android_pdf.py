"""Compare reader schema-2 output with the existing vector-reference measure benchmark.

The caller supplies private fixtures; no score files are distributed with the source.
Matching uses horizontal IoU >= 0.8 and reference vertical coverage >= 0.9.
"""
import argparse
import json
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('reference', type=Path)
parser.add_argument('result', type=Path)
parser.add_argument('output', type=Path)
parser.add_argument('--score', default='railgun')
args = parser.parse_args()
reference = json.loads(args.reference.read_text(encoding='utf-8'))[args.score]
result = json.loads(args.result.read_text(encoding='utf-8'))
pages = []
for page in reference:
    truth = page['vector_reference']['boxes']
    predicted = [m[2:6] for m in result['measures'] if m[0] + 1 == page['page']]
    candidates = []
    for i, p in enumerate(predicted):
        for j, g in enumerate(truth):
            overlap = max(0, min(p[2], g[2]) - max(p[0], g[0]))
            iou = overlap / (p[2] - p[0] + g[2] - g[0] - overlap)
            coverage = max(0, min(p[3], g[3]) - max(p[1], g[1])) / (g[3] - g[1])
            if iou >= .8 and coverage >= .9:
                candidates.append((iou, i, j))
    used_p, used_g = set(), set()
    for _, i, j in sorted(candidates, reverse=True):
        if i not in used_p and j not in used_g:
            used_p.add(i)
            used_g.add(j)
    pages.append({'page': page['page'], 'tp': len(used_p), 'fp': len(predicted) - len(used_p),
                  'fn': len(truth) - len(used_g)})
summary = {key: sum(p[key] for p in pages) for key in ('tp', 'fp', 'fn')}
summary.update(precision=summary['tp'] / max(1, summary['tp'] + summary['fp']),
               recall=summary['tp'] / max(1, summary['tp'] + summary['fn']), pages=pages,
               criteria='horizontal IoU >= .8; vertical coverage >= .9; one-to-one greedy match')
args.output.write_text(json.dumps(summary, indent=2), encoding='utf-8')
print(json.dumps(summary, indent=2))
