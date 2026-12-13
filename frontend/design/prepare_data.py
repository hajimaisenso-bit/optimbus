"""Prepare a local-only design fixture from the separately filtered historical feed."""
import csv
import hashlib
import io
import json
from collections import defaultdict
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[2]
source = ROOT / 'engine/artifacts/casablanca-historical-filtered-v1.zip'
with zipfile.ZipFile(source) as archive:
    def table(name):
        return list(csv.DictReader(io.StringIO(archive.read(name).decode('utf-8-sig'))))
    routes, trips = table('routes.txt'), table('trips.txt')
    stops = {r['stop_id']: r for r in table('stops.txt')}
    times = defaultdict(list)
    for row in table('stop_times.txt'):
        times[row['trip_id']].append(row)
    patterns = defaultdict(list)
    seen = defaultdict(set)
    for trip in trips:
        ordered = sorted(times[trip['trip_id']], key=lambda r: int(r['stop_sequence']))
        key = (trip['direction_id'], trip['shape_id'], tuple(r['stop_id'] for r in ordered))
        route = trip['route_id']
        if len(ordered) < 2 or key in seen[route]:
            continue
        seen[route].add(key)
        patterns[route].append({
            'direction': trip['direction_id'], 'destination': trip['trip_headsign'],
            'sourceTripId': trip['trip_id'],
            'stops': [{'id': row['stop_id'], 'sequence': int(row['stop_sequence']),
                       'name': stops[row['stop_id']]['stop_name']} for row in ordered],
        })
    lines = [{'id': r['route_id'], 'name': r['route_long_name'], 'patterns': patterns[r['route_id']]}
             for r in routes if r['route_type'] == '3']
    result = {'sourceSha256': hashlib.sha256(source.read_bytes()).hexdigest(),
              'serviceStart': '2026-05-08', 'serviceEnd': '2026-06-29', 'lines': lines}
output = ROOT / 'frontend/design/data/catalogue.json'
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(result, ensure_ascii=False, separators=(',', ':')))
assert len(lines) == 62 and all(line['patterns'] for line in lines)
print(f"Prepared {len(lines)} historical lines with source-derived stop variants; local preview only.")
