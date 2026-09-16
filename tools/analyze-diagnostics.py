"""Summarize an explicitly exported Folio diagnostic ZIP, without extracting files."""
import argparse
from collections import Counter
import json
import statistics
import zipfile


def percentile(values, q):
    values = sorted(values)
    return round(values[min(len(values) - 1, int((len(values) - 1) * q))], 2) if values else None


def analyze(path):
    events = []
    from pathlib import Path
    location = Path(path)
    if location.is_dir():
        for name in ['events-3.jsonl', 'events-2.jsonl', 'events-1.jsonl', 'events-0.jsonl']:
            file = location / name
            if not file.is_file():
                continue
            if file.stat().st_size > 3 * 1024 * 1024:
                raise ValueError('Unexpected oversized journal')
            events.extend(json.loads(line) for line in file.read_text(encoding='utf-8').splitlines() if line)
        meta = json.loads((location / 'metadata.json').read_text(encoding='utf-8'))
    else:
        with zipfile.ZipFile(location) as archive:
            for name in ['events-3.jsonl', 'events-2.jsonl', 'events-1.jsonl', 'events-0.jsonl']:
                if name not in archive.namelist():
                    continue
                if archive.getinfo(name).file_size > 3 * 1024 * 1024:
                    raise ValueError('Unexpected oversized journal')
                events.extend(json.loads(line) for line in archive.read(name).decode('utf-8').splitlines() if line)
            meta = json.loads(archive.read('metadata.json'))
    result = {'version': meta.get('version'), 'device': meta.get('model'), 'event_count': len(events),
              'recording_at_export': meta.get('recording'), 'write_error': meta.get('write_error'),
              'pending_dropped': meta.get('pending_dropped'), 'events': dict(Counter(e.get('event') for e in events))}
    for kind in ['wink_frame', 'wave_frame', 'camera_frame', 'input_decision', 'midi_decision']:
        samples = [e for e in events if e.get('event') == kind]
        result[kind] = {'count': len(samples), 'reasons': dict(Counter(e.get('reason', e.get('reader_gate')) for e in samples))}
        if kind == 'camera_frame':
            result[kind]['sizes'] = dict(Counter(f"{e.get('source_width', '?')}x{e.get('source_height', '?')} -> {e.get('width')}x{e.get('height')}" for e in samples))
        if kind == 'wink_frame':
            result[kind]['face_reasons'] = dict(Counter(e.get('face_reason') for e in samples))
        for key in ['left', 'right', 'left_ear', 'right_ear', 'interval_ms', 'inference_ms', 'total_ms', 'preprocessing_ms', 'closure_left', 'closure_right', 'travel']:
            values = [e[key] for e in samples if isinstance(e.get(key), (int, float)) and e[key] >= 0]
            if values:
                result[kind][key] = {'median': round(statistics.median(values), 3), 'p95': percentile(values, .95), 'max': round(max(values), 3)}
    result['markers'] = [{k: e.get(k) for k in ['session', 'utc_ms', 'uptime_ms', 'category']} for e in events if e.get('event') == 'user_marker']
    result['page_turns'] = [{k: e.get(k) for k in ['session', 'uptime_ms', 'source', 'command', 'before', 'after', 'changed']} for e in events if e.get('event') == 'page_turn']
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('zip', help='Exported ZIP or its extracted directory')
    args = parser.parse_args()
    print(json.dumps(analyze(args.zip), ensure_ascii=False, indent=2))
