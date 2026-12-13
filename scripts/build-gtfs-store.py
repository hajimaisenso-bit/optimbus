#!/usr/bin/env python3
"""Build a CasaTransit GTFS store JSON from a standard GTFS ZIP archive.

Mirrors the Java backend's GtfsCatalogueReader, LinePatterns, and ImportedTimetables logic:
- Filters standard bus routes (route_type == 3)
- Excludes trips with contradictory stop-time chronology (without modifying times)
- Builds deterministic UUIDv3 pattern and patternStopId identifiers
- Qualifies shapes.txt against ordered stop coordinates using LinePatterns.checkedCoordinates (100m threshold)
- Indexes real calendars, exceptions, and stop_times for dated trip queries
"""
import argparse
import csv
import hashlib
import io
import json
import math
import uuid
import zipfile
from collections import defaultdict
from pathlib import Path


def uuid_v3(text: str) -> str:
    # Matches Java UUID.nameUUIDFromBytes(text.getBytes(UTF_8))
    h = bytearray(hashlib.md5(text.encode('utf-8')).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(h)))


def parse_gtfs_seconds(value: str | None) -> int | None:
    if not value:
        return None
    parts = value.strip().split(':')
    if len(parts) != 3:
        return None
    hours, minutes, secs = map(int, parts)
    if hours < 0 or not (0 <= minutes < 60) or not (0 <= secs < 60):
        return None
    return hours * 3600 + minutes * 60 + secs


def format_iso_date(yyyymmdd: str | None) -> str | None:
    if not yyyymmdd or len(yyyymmdd) != 8:
        return None
    return f'{yyyymmdd[:4]}-{yyyymmdd[4:6]}-{yyyymmdd[6:8]}'


def checked_coordinates(stops: list[dict], points: list[list[float]] | None) -> list[list[float]] | None:
    if not points or len(points) < 2:
        return None
    segment = 0
    fraction = 0.0
    for stop in stops:
        lat = stop['lat']
        lon = stop['lon']
        if lat is None or lon is None:
            return None
        lon_scale = math.cos(math.radians(lat))
        while segment < len(points) - 1:
            start_lon, start_lat = points[segment]
            end_lon, end_lat = points[segment + 1]
            x = (start_lon - lon) * lon_scale
            y = start_lat - lat
            dx = (end_lon - start_lon) * lon_scale
            dy = end_lat - start_lat
            squared_length = dx * dx + dy * dy
            projected = fraction if squared_length == 0 else -(x * dx + y * dy) / squared_length
            candidate = max(fraction, min(1.0, projected))
            if 111320.0 * math.hypot(x + candidate * dx, y + candidate * dy) <= 100.0:
                fraction = candidate
                break
            segment += 1
            fraction = 0.0
        if segment == len(points) - 1:
            return None
    return points


def build_store(zip_path: Path, output_path: Path) -> dict:
    raw_bytes = zip_path.read_bytes()
    source_sha256 = hashlib.sha256(raw_bytes).hexdigest()

    with zipfile.ZipFile(io.BytesIO(raw_bytes)) as archive:
        names = set(archive.namelist())

        def read_csv(name: str) -> list[dict]:
            if name not in names:
                return []
            return list(csv.DictReader(io.StringIO(archive.read(name).decode('utf-8-sig'))))

        feed_info = read_csv('feed_info.txt')
        routes_rows = [r for r in read_csv('routes.txt') if r.get('route_type') == '3']
        route_ids = {r['route_id'] for r in routes_rows}
        stops_map = {s['stop_id']: s for s in read_csv('stops.txt')}

        shapes_raw = defaultdict(list)
        for sp in read_csv('shapes.txt'):
            shapes_raw[sp['shape_id']].append(
                (int(sp['shape_pt_sequence']), round(float(sp['shape_pt_lon']), 6), round(float(sp['shape_pt_lat']), 6))
            )
        shapes = {sid: [[lon, lat] for _, lon, lat in sorted(pts)] for sid, pts in shapes_raw.items()}

        calendars = {}
        start_dates = []
        end_dates = []
        for c in read_csv('calendar.txt'):
            days = (
                int(c.get('monday', 0))
                + 2 * int(c.get('tuesday', 0))
                + 4 * int(c.get('wednesday', 0))
                + 8 * int(c.get('thursday', 0))
                + 16 * int(c.get('friday', 0))
                + 32 * int(c.get('saturday', 0))
                + 64 * int(c.get('sunday', 0))
            )
            start_iso = format_iso_date(c.get('start_date'))
            end_iso = format_iso_date(c.get('end_date'))
            if start_iso:
                start_dates.append(start_iso)
            if end_iso:
                end_dates.append(end_iso)
            calendars[c['service_id']] = {
                'start': start_iso,
                'end': end_iso,
                'weekdays': days,
            }

        exceptions = defaultdict(dict)
        for ex in read_csv('calendar_dates.txt'):
            d = format_iso_date(ex.get('date'))
            if not d:
                continue
            start_dates.append(d)
            end_dates.append(d)
            exceptions[ex['service_id']][d] = ex.get('exception_type') == '1'

        trips_rows = [t for t in read_csv('trips.txt') if t.get('route_id') in route_ids]
        valid_trip_ids = {t['trip_id'] for t in trips_rows}

        stop_times_by_trip = defaultdict(list)
        for st in read_csv('stop_times.txt'):
            if st['trip_id'] in valid_trip_ids:
                stop_times_by_trip[st['trip_id']].append(st)

    lines = []
    for r in routes_rows:
        rid = r['route_id']
        code = (r.get('route_short_name') or '').strip() or rid
        name = (r.get('route_long_name') or '').strip() or code
        lines.append({
            'id': uuid_v3(f'line:{rid}'),
            'sourceRouteId': rid,
            'publicCode': code,
            'name': name,
        })

    patterns_by_key = {}
    patterns_by_id = {}
    pattern_trips = defaultdict(list)
    stop_to_lines = defaultdict(dict)
    line_lookup = {l['sourceRouteId']: l for l in lines}

    for trip in trips_rows:
        tid = trip['trip_id']
        rows = sorted(stop_times_by_trip.get(tid, []), key=lambda r: int(r['stop_sequence']))
        if len(rows) < 2:
            continue

        # Check chronological validity (matching filter_gtfs.py)
        prev_dep = None
        valid_chronology = True
        parsed_times = []
        for row in rows:
            arr = parse_gtfs_seconds(row.get('arrival_time'))
            dep = parse_gtfs_seconds(row.get('departure_time'))
            if (arr is not None and dep is not None and arr > dep) or (
                arr is not None and prev_dep is not None and arr < prev_dep
            ):
                valid_chronology = False
                break
            prev_dep = dep
            parsed_times.append([arr, dep])
        if not valid_chronology:
            continue

        stop_ids = tuple(row['stop_id'] for row in rows)
        direction = trip.get('direction_id') or ''
        destination = trip.get('trip_headsign') or ''
        shape_id = trip.get('shape_id') or None
        route_id = trip['route_id']
        key = (route_id, direction, destination, shape_id, stop_ids)

        if key not in patterns_by_key:
            pattern_id = uuid_v3(
                f"pattern:{route_id}|{direction}|{destination}|{shape_id or ''}|{','.join(stop_ids)}"
            )
            occurrences = []
            for idx, sid in enumerate(stop_ids):
                s = stops_map.get(sid, {})
                lat = round(float(s['stop_lat']), 6) if s.get('stop_lat') else None
                lon = round(float(s['stop_lon']), 6) if s.get('stop_lon') else None
                occurrences.append({
                    'id': sid,
                    'patternStopId': uuid_v3(f'{pattern_id}/{idx}'),
                    'sequence': idx + 1,
                    'name': s.get('stop_name') or sid,
                    'lat': lat,
                    'lon': lon,
                })
                line_obj = line_lookup[route_id]
                stop_to_lines[sid][route_id] = {
                    'sourceRouteId': line_obj['sourceRouteId'],
                    'publicCode': line_obj['publicCode'],
                    'name': line_obj['name'],
                }

            raw_pts = shapes.get(shape_id) if shape_id else None
            geom = checked_coordinates(occurrences, raw_pts)
            pattern_obj = {
                'id': pattern_id,
                'routeId': route_id,
                'direction': direction,
                'destination': destination,
                'shapeId': shape_id,
                'stops': occurrences,
                'coordinates': geom,
            }
            patterns_by_key[key] = pattern_id
            patterns_by_id[pattern_id] = pattern_obj
        else:
            pattern_id = patterns_by_key[key]

        first_dep = parsed_times[0][1] if parsed_times[0][1] is not None else (parsed_times[0][0] or 0)
        pattern_trips[pattern_id].append({
            'id': tid,
            'serviceId': trip['service_id'],
            'firstDep': first_dep,
            'times': parsed_times,
        })

    for pid in pattern_trips:
        pattern_trips[pid].sort(key=lambda t: (t['firstDep'], t['id']))

    patterns_by_route = defaultdict(list)
    for p in patterns_by_id.values():
        patterns_by_route[p['routeId']].append(p)
    for rid in patterns_by_route:
        patterns_by_route[rid].sort(
            key=lambda p: (p['direction'] or '', p['destination'] or '', p['shapeId'] or '', p['id'])
        )

    service_start = (
        format_iso_date(feed_info[0].get('feed_start_date')) if feed_info else None
    ) or (min(start_dates) if start_dates else None)
    service_end = (
        format_iso_date(feed_info[0].get('feed_end_date')) if feed_info else None
    ) or (max(end_dates) if end_dates else None)

    stop_lines_sorted = {
        sid: sorted(entries.values(), key=lambda x: (x['publicCode'], x['sourceRouteId']))
        for sid, entries in stop_to_lines.items()
    }

    store = {
        'sourceSha256': source_sha256,
        'serviceStart': service_start,
        'serviceEnd': service_end,
        'calendars': calendars,
        'exceptions': dict(exceptions),
        'lines': lines,
        'patternsByRoute': dict(patterns_by_route),
        'patternTrips': {
            pid: [{'id': t['id'], 'serviceId': t['serviceId'], 'times': t['times']} for t in tlist]
            for pid, tlist in pattern_trips.items()
        },
        'stopLines': stop_lines_sorted,
    }

    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(store, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
    return {
        'sourceSha256': source_sha256,
        'lines': len(lines),
        'patterns': len(patterns_by_id),
        'qualifiedShapes': sum(1 for p in patterns_by_id.values() if p['coordinates'] is not None),
        'trips': sum(len(v) for v in pattern_trips.values()),
        'stopsWithLines': len(stop_lines_sorted),
        'outputBytes': output_path.stat().st_size,
    }


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('zip', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    summary = build_store(args.zip, args.output)
    print(json.dumps(summary))
