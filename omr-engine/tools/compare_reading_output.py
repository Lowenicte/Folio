"""Compare original stage layout and the existing Folio schema-2 export, exactly.

This deliberately complements, rather than replaces, compare_stages.py: symbol
graphs and inferred rhythms remain in the strict report even when layout agrees.
Usage: python compare_reading_output.py reference-root candidate-root report.json
Each root contains <score>/trace and <score>/output. Both runs must be complete.
"""
from pathlib import Path
import argparse
import importlib.util
import json


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    converter_path = Path(__file__).resolve().parents[2] / "tools/audiveris/export_structure.py"
    spec = importlib.util.spec_from_file_location("folio_structure", converter_path)
    converter = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(converter)
    report = {"passed": True, "scores": {}}
    for ref in sorted(args.reference.iterdir()):
        if not ref.is_dir() or not (ref / "trace").is_dir():
            continue
        candidate = args.candidate / ref.name
        result = {"complete": all((p / "trace/COMPLETE").is_file() for p in (ref, candidate)),
                  "pages": 0, "stageLayoutsCompared": 0, "stageLayoutsEqual": 0, "differences": []}
        for stage in sorted((ref / "trace").glob("page-*/*.json")):
            counterpart = candidate / "trace" / stage.relative_to(ref / "trace")
            if not counterpart.is_file():
                result["differences"].append(str(stage.relative_to(ref)) + ": missing")
                continue
            left, right = (json.loads(p.read_text(encoding="utf-8")) for p in (stage, counterpart))
            # All fields other than full symbol/relationship graphs are retained,
            # including exact control points, part membership, meter and bounds.
            for data in (left, right):
                for system in data.get("systems", []):
                    system.pop("symbols", None)
                    system.pop("relations", None)
            result["stageLayoutsCompared"] += 1
            if left == right:
                result["stageLayoutsEqual"] += 1
            else:
                result["differences"].append(str(stage.relative_to(ref)))
        if result["complete"]:
            exports = []
            for folder in (ref, candidate):
                files = list((folder / "output").rglob("*.omr"))
                if len(files) != 1:
                    raise ValueError(f"Expected one saved OMR in {folder}")
                exports.append(converter.convert(files[0]))
            result["pages"] = exports[0]["pageCount"]
            result["measures"] = [len(e["measures"]) for e in exports]
            result["folioSchema2Equal"] = exports[0] == exports[1]
            (candidate / "folio-structure.json").write_text(
                json.dumps(exports[1], ensure_ascii=False, indent=2), encoding="utf-8")
        result["passed"] = result["complete"] and not result["differences"] and result.get("folioSchema2Equal", False)
        report["passed"] &= result["passed"]
        report["scores"][ref.name] = result
    report["passed"] &= bool(report["scores"])
    args.report.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report, indent=2))
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
