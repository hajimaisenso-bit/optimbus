"""Derive a historical feed by excluding contradictory trips, never repairing times."""
import argparse
import csv
import hashlib
import io
import json
from pathlib import Path
import zipfile


def read_table(raw):
    return list(csv.DictReader(io.StringIO(raw.decode('utf-8-sig'))))


def write_table(rows, original):
    fields = next(csv.reader(io.StringIO(original.decode('utf-8-sig'))))
    output = io.StringIO(newline='')
    writer = csv.DictWriter(output, fieldnames=fields, lineterminator='\n')
    writer.writeheader()
    writer.writerows(rows)
    return output.getvalue().encode('utf-8')


def seconds(value):
    if not value:
        return None
    hours, minutes, secs = map(int, value.split(':'))
    if hours < 0 or not 0 <= minutes < 60 or not 0 <= secs < 60:
        raise ValueError('Invalid GTFS time')
    return hours * 3600 + minutes * 60 + secs


def filter_feed(source, output, report):
    source, output, report = map(Path, (source, output, report))
    if output.exists() or report.exists():
        raise FileExistsError('Choose new output/report paths; existing files are preserved')
    raw = source.read_bytes()
    if len(raw) > 64 * 1024**2:
        raise ValueError('Compressed feed exceeds 64 MiB')
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        members = archive.infolist()
        if len(members) > 64 or sum(m.file_size for m in members) > 256 * 1024**2:
            raise ValueError('Feed exceeds member/expanded-size limit')
        names = [m.filename for m in members]
        if len(set(names)) != len(names) or any('/' in n or '\\' in n or ':' in n for n in names):
            raise ValueError('Expected unique root-level GTFS files')
        if {'frequencies.txt', 'transfers.txt'} & set(names):
            raise ValueError('Trip-referencing optional tables require explicit filtering support')
        files = {m.filename: archive.read(m) for m in members}
    trips = read_table(files['trips.txt'])
    stop_times = read_table(files['stop_times.txt'])
    by_trip = {}
    for row in stop_times:
        by_trip.setdefault(row['trip_id'], []).append(row)
    excluded = {}
    for trip in trips:
        rows = sorted(by_trip.get(trip['trip_id'], []), key=lambda r: int(r['stop_sequence']))
        previous_departure = None
        for row in rows:
            arrival, departure = seconds(row['arrival_time']), seconds(row['departure_time'])
            if ((arrival is not None and departure is not None and arrival > departure)
                    or (arrival is not None and previous_departure is not None and arrival < previous_departure)):
                excluded[trip['trip_id']] = {'route_id': trip['route_id'], 'reason': 'CONTRADICTORY_STOP_TIMES'}
                break
            previous_departure = departure
    kept_trips = [r for r in trips if r['trip_id'] not in excluded]
    kept_ids = {r['trip_id'] for r in kept_trips}
    kept_routes = {r['route_id'] for r in kept_trips}
    tables = {
        'trips.txt': kept_trips,
        'stop_times.txt': [r for r in stop_times if r['trip_id'] in kept_ids],
        'routes.txt': [r for r in read_table(files['routes.txt']) if r['route_id'] in kept_routes],
    }
    output.parent.mkdir(parents=True, exist_ok=True)
    report.parent.mkdir(parents=True, exist_ok=True)
    with output.open('xb') as handle, zipfile.ZipFile(handle, 'w', zipfile.ZIP_DEFLATED) as archive:
        for name in sorted(files):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, write_table(tables[name], files[name]) if name in tables else files[name])
    result = {
        'source_sha256': hashlib.sha256(raw).hexdigest(),
        'derived_sha256': hashlib.sha256(output.read_bytes()).hexdigest(),
        'historical_only': True, 'times_modified': False,
        'input_trips': len(trips), 'retained_trips': len(kept_trips),
        'retained_routes': len(kept_routes), 'excluded_trips': excluded,
    }
    with report.open('x') as handle:
        json.dump(result, handle, indent=2, sort_keys=True)
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--report', type=Path, required=True)
    args = parser.parse_args()
    result = filter_feed(args.source, args.output, args.report)
    print(json.dumps({k: v for k, v in result.items() if k != 'excluded_trips'}))
    print(f"Excluded {len(result['excluded_trips'])} contradictory trips; full reasons in report.")
