"""Audiveris 5.11 .omr -> Folio schema 2. Standard library only; never uses rhythm Slots."""
import argparse
import hashlib
import json
import math
import re
import zipfile
from fractions import Fraction
from pathlib import Path
import xml.etree.ElementTree as ET


def xml(archive, name):
    if archive.getinfo(name).file_size > 32 * 1024 * 1024:
        raise ValueError("OMR XML exceeds 32 MiB")
    raw = archive.read(name)
    if b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper():
        raise ValueError("XML entities are not supported")
    return ET.fromstring(raw)


def convert(omr, source=None):
    measures, warnings = [], []
    with zipfile.ZipFile(omr) as archive:
        book = xml(archive, "book.xml")
        sheets = book.findall("sheet")
        if not sheets or len(sheets) > 1000:
            raise ValueError("OMR must contain 1–1000 pages")
        numbers = [int(s.get("number")) for s in sheets]
        if numbers != list(range(1, len(sheets) + 1)):
            raise ValueError("Export the complete book, not a selected page subset")
        for page in numbers:
            name = f"sheet#{page}/sheet#{page}.xml"
            if name not in archive.namelist():
                raise ValueError(f"Page {page} has not been analyzed")
            root = xml(archive, name)
            picture = root.find("picture")
            w, h = float(picture.get("width")), float(picture.get("height"))
            if not (w > 0 and h > 0 and math.isfinite(w + h)):
                raise ValueError("Invalid image size")
            count = 0
            for system in root.findall("./page/system"):
                points = system.findall("./part/staff/lines/line/point")
                if not points:
                    continue
                top = min(float(p.get("y")) for p in points) / h
                bottom = max(float(p.get("y")) for p in points) / h
                for stack in system.findall("stack"):
                    if stack.get("special") == "CAUTIONARY":
                        continue
                    left, right = float(stack.get("left")) / w, float(stack.get("right")) / w
                    if not (0 <= left < right <= 1 and 0 <= top < bottom <= 1):
                        raise ValueError(f"Invalid geometry on page {page}")
                    # Expected meter only: 'duration' and 'slot' are inferred rhythm and often wrong.
                    expected = stack.get("expected")
                    quarters = float(Fraction(expected) * 4) if expected else -1
                    if quarters != -1 and not .125 <= quarters <= 128:
                        quarters = -1
                    measures.append([page - 1, int(system.get("id")), left, top, right, bottom, quarters, 0, []])
                    count += 1
            if not count:
                warnings.append(f"Page {page}: no measure candidates; check title/blank pages or failed recognition")
        if not measures or len(measures) > 10000:
            raise ValueError("Expected 1–10000 measure candidates")
        result = dict(schema=2, method="audiveris-" + book.get("software-version", "unknown"),
                      coordinateSpace="original-normalized", pageCount=len(sheets),
                      numerator=4, denominator=4, tempoUnit=1, turnLeadBeats=1,
                      reviewed=False, enabled=False, autoTurn=True, path="", measures=measures,
                      warnings=warnings)
        meter = book.find("./sheet/page/last-time-rational")
        if meter is not None:
            n, d = int(meter.get("num")), int(meter.get("den"))
            if 1 <= n <= 32 and d in (1, 2, 4, 8, 16):
                result.update(numerator=n, denominator=d)
        if source:
            with Path(source).open("rb") as stream:
                result["sourceSha256"] = hashlib.file_digest(stream, "sha256").hexdigest() if hasattr(hashlib, "file_digest") else digest(stream)
        return result


def digest(stream):
    value = hashlib.sha256()
    for block in iter(lambda: stream.read(1024 * 1024), b""):
        value.update(block)
    return value.hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("omr", type=Path)
    parser.add_argument("--source", type=Path, help="Original PDF, for exact import identity checking")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    result = convert(args.omr, args.source)
    raw = json.dumps(result, ensure_ascii=False, indent=2, allow_nan=False).encode("utf-8")
    if len(raw) > 2 * 1024 * 1024:
        raise ValueError("Folio import limit is 2 MiB")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    temp = args.out.with_suffix(args.out.suffix + ".tmp")
    temp.write_bytes(raw)
    temp.replace(args.out)
    print(f"{result['pageCount']} pages / {len(result['measures'])} measures -> {args.out}")
    for warning in result["warnings"]:
        print(warning)


if __name__ == "__main__":
    main()
