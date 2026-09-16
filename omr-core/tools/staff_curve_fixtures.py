"""Extract real original GRID control points for SplineReferenceProbe.

Usage: python staff_curve_fixtures.py <reference-root> <output.tsv>
reference-root contains <score>/trace/page-NN/GRID.json from StagedRun.
No resampling or curve fitting is performed here.
"""
from pathlib import Path
import argparse
import json

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("reference", type=Path)
parser.add_argument("output", type=Path)
args = parser.parse_args()
rows = []
for page in sorted(args.reference.glob("*/trace/page-*/GRID.json")):
    data = json.loads(page.read_text(encoding="utf-8"))
    for si, system in enumerate(data["systems"]):
        for ti, staff in enumerate(system["staves"]):
            for li, points in enumerate(staff["lines"]):
                identity = f"{page.parents[2].name}/{page.parent.name}/{si}/{ti}/{li}"
                rows.append(identity + "\t" + ";".join(f"{x},{y}" for x, y in points))
if not rows:
    raise SystemExit("No original GRID staff curves found")
args.output.parent.mkdir(parents=True, exist_ok=True)
args.output.write_text("\n".join(rows), encoding="utf-8")
print(f"{len(rows)} original staff curves -> {args.output}")
