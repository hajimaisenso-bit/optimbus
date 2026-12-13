"""Compare archived pilot trips with a candidate GTFS revision without adopting it."""
import argparse
import csv
import io
import json
from collections import defaultdict
from zipfile import ZipFile


def check(feed, archive):
    with ZipFile(archive) as bundle:
        metadata = json.loads(bundle.read("run/trip_metadata.json"))
    source_trips = {trip["trip_id"] for trip in metadata.values()}
    candidate_stops = defaultdict(list)
    with ZipFile(feed) as bundle, bundle.open("stop_times.txt") as stream:
        for row in csv.DictReader(io.TextIOWrapper(stream, encoding="utf-8-sig")):
            if row["trip_id"] in source_trips:
                candidate_stops[row["trip_id"]].append((int(row["stop_sequence"]), row["stop_id"]))
    results = defaultdict(lambda: {"trips": 0, "exact_order": 0, "missing_trip": 0, "different_order": 0})
    for trip in metadata.values():
        result = results[trip["pattern_id"]]
        result["trips"] += 1
        rows = candidate_stops.get(trip["trip_id"])
        if not rows:
            result["missing_trip"] += 1
            continue
        observed = [str(stop["stop_id"]) for stop in trip["stops"]]
        candidate = [stop for _, stop in sorted(rows)]
        result["exact_order" if observed == candidate else "different_order"] += 1
    return dict(sorted(results.items()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("feed", help="Candidate GTFS ZIP")
    parser.add_argument("archive", help="Pilot observations ZIP")
    args = parser.parse_args()
    print(json.dumps(check(args.feed, args.archive), indent=2))
