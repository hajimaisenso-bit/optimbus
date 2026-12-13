"""Convert the local 73B SUMO telemetry archive to an authenticated replay input."""
import argparse
import csv
import io
import json
from collections import defaultdict
from pathlib import Path
from zipfile import ZipFile


def export(archive, output, pilot=None):
    names = {}
    if pilot is not None:
        with ZipFile(pilot) as bundle, bundle.open("corrected_spec_stops.csv") as stops:
            names = {row["stop_id"]: row["stop_name"] for row in csv.DictReader(io.TextIOWrapper(stops, encoding="utf-8-sig"))}

    frames = defaultdict(list)
    run_ids = set()
    stop_names = {}
    with ZipFile(archive) as zip_file:
        metadata = json.loads(zip_file.read("run/trip_metadata.json"))
        with zip_file.open("run/telemetry.csv") as stream:
            for row in csv.DictReader(io.TextIOWrapper(stream, encoding="utf-8-sig")):
                lon, lat = float(row["longitude"]), float(row["latitude"])
                if not (-180 <= lon <= 180 and -90 <= lat <= 90):
                    raise ValueError("Invalid archived coordinate")
                run_ids.add(row["run_id"])
                trip = metadata[row["trip_key"]]
                index = int(row["next_stop_index"])
                next_stop = str(trip["stops"][index]["stop_id"]) if 0 <= index < len(trip["stops"]) else None
                if next_stop in names:
                    stop_names[next_stop] = names[next_stop]
                frames[int(row["time_s"])].append({
                    "id": row["physical_bus"], "line": row["line"], "lon": round(lon, 6), "lat": round(lat, 6),
                    "speedKmh": round(float(row["speed_kmh"]), 1), "passengers": int(row["passengers_onboard"]),
                    "nextStop": next_stop, "nextStopMeters": round(float(row["remaining_next_stop_m"])),
                })
    if len(run_ids) != 1 or not frames:
        raise ValueError("Expected one archived run with observations")
    replay = {"run": run_ids.pop(), "stopNames": stop_names, "frames": [{"seconds": key, "vehicles": frames[key]} for key in sorted(frames)]}
    with output.open("x", encoding="utf-8") as stream:
        json.dump(replay, stream, separators=(",", ":"))
    return sum(map(len, frames.values()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--pilot", type=Path, help="Pilot bundle containing the archived stop names")
    args = parser.parse_args()
    print(f"Exported {export(args.archive, args.output, args.pilot)} recorded observations")
