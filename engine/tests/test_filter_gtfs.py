import csv
import hashlib
import io
import zipfile

import pytest

from evidence.filter_gtfs import filter_feed


def test_filter_removes_only_bad_trip_and_preserves_original(tmp_path):
    source, output, report = (tmp_path / n for n in ('source.zip', 'derived.zip', 'report.json'))
    with zipfile.ZipFile(source, 'w') as z:
        z.writestr('routes.txt', 'route_id,route_short_name\nL139,L139\n')
        z.writestr('trips.txt', 'route_id,service_id,trip_id\nL139,S,good\nL139,S,bad\n')
        z.writestr('stop_times.txt', 'trip_id,arrival_time,departure_time,stop_id,stop_sequence\n'
                   'good,25:00:00,25:01:00,A,1\ngood,25:05:00,25:05:00,A,2\n'
                   'bad,08:00:00,08:10:00,A,1\nbad,08:05:00,08:06:00,B,2\n')
    original = source.read_bytes()
    result = filter_feed(source, output, report)
    assert source.read_bytes() == original
    assert result['source_sha256'] == hashlib.sha256(original).hexdigest()
    assert result['retained_routes'] == 1 and result['retained_trips'] == 1
    assert set(result['excluded_trips']) == {'bad'}
    with zipfile.ZipFile(output) as z:
        rows = list(csv.DictReader(io.StringIO(z.read('stop_times.txt').decode())))
        assert [r['arrival_time'] for r in rows] == ['25:00:00', '25:05:00']
        assert [r['stop_id'] for r in rows] == ['A', 'A']
    with pytest.raises(FileExistsError):
        filter_feed(source, output, report)


def test_filter_refuses_unhandled_trip_references(tmp_path):
    source = tmp_path / 'source.zip'
    with zipfile.ZipFile(source, 'w') as z:
        z.writestr('frequencies.txt', 'trip_id\nbad\n')
    with pytest.raises(ValueError, match='optional tables'):
        filter_feed(source, tmp_path / 'out.zip', tmp_path / 'report.json')
