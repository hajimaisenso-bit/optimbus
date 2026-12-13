"""Qualify the recovered pilot's identities and clocks without approving a launch."""
import argparse
import csv
import io
import json
import subprocess
from collections import Counter, defaultdict
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree as ET
from zipfile import ZipFile

from .probe_pilot import NETWORK_SHA, PILOT_SHA, digest, stage_pilot

ARCHIVE_SHA = "8e9caa1c9980075bad4a37d73da39cb186616d11ce16a1c6cf836627cc631023"


def read_json(bundle, path):
    return json.loads(bundle.read(path))


def read_csv(bundle, path):
    with bundle.open(path) as stream:
        yield from csv.DictReader(io.TextIOWrapper(stream, encoding="utf-8-sig"))


def require(condition, message):
    if not condition:
        raise ValueError(message)


def native_occurrences(pilot, trips, assignments):
    blocks = read_json(pilot, "fleet_plan.json")["blocks"]
    fleet = ET.fromstring(pilot.read("fleet_buses.rou.xml"))
    vehicles = {vehicle.get("id"): vehicle for vehicle in fleet.findall("vehicle")}
    stops = {stop.get("id") for stop in ET.fromstring(pilot.read("additional_0.add.xml")).findall("busStop")}
    configured_patterns = set(read_json(pilot, "passenger_config.json")["directions"])
    served_patterns = {trip["pattern_id"] for trip in trips.values()}
    require(served_patterns <= configured_patterns, "Trip uses an unconfigured pattern")
    require(set(vehicles) == set(blocks), "Native vehicle IDs differ from the fleet plan")
    require(set(assignments) == set(trips), "Assignment and trip keys differ")
    seen = set()
    occurrences = {}
    for bus, block in blocks.items():
        ordered = []
        for rotation, trip_key in enumerate(block["trip_keys"]):
            require(trip_key not in seen, f"Repeated trip execution {trip_key}")
            seen.add(trip_key)
            assignment = assignments[trip_key]
            predecessor = block["trip_keys"][rotation - 1] if rotation else None
            require((assignment["physical_bus"], assignment["rotation_index"], assignment["previous_trip"])
                    == (bus, rotation, predecessor), f"Rotation identity mismatch for {trip_key}")
            trip = trips[trip_key]
            require(trip["line"] == block["line"] == vehicles[bus].get("line"), f"Line mismatch for {trip_key}")
            for index, stop in enumerate(trip["stops"]):
                native_stop = stop["sumo_stop_id"]
                require(native_stop in stops, f"Unknown native stop {native_stop}")
                ordered.append((trip_key, index, native_stop))
        native = [stop.get("busStop") for stop in vehicles[bus].findall("stop")
                  if stop.get("actType") == "passenger_service"]
        require(native == [stop for _, _, stop in ordered], f"Native service stop order differs for {bus}")
        occurrences[bus] = ordered
    require(seen == set(trips), "A trip is missing from the vehicle rotations")
    return occurrences, configured_patterns - served_patterns


def verify_feed(feed, trips):
    by_source = {trip["trip_id"]: trip for trip in trips.values()}
    require(len(by_source) == len(trips), "Pilot GTFS trip IDs are ambiguous")
    with ZipFile(feed) as bundle:
        identities = {row["trip_id"]: (row["route_id"], row["direction_id"])
                      for row in read_csv(bundle, "trips.txt") if row["trip_id"] in by_source}
        occurrences = defaultdict(list)
        for row in read_csv(bundle, "stop_times.txt"):
            if row["trip_id"] in by_source:
                occurrences[row["trip_id"]].append((int(row["stop_sequence"]), row["stop_id"]))
    for source_id, trip in by_source.items():
        require(identities.get(source_id) == (trip["line"], trip["direction"]), f"GTFS route/direction mismatch for {source_id}")
        require([stop for _, stop in sorted(occurrences[source_id])] == [str(stop["stop_id"]) for stop in trip["stops"]],
                f"GTFS occurrence order differs for {source_id}")


def verify_archive(archive, trips, assignments, occurrences):
    context = read_json(archive, "engine/context.json")
    manifest = read_json(archive, "run/manifest.json")
    validation = read_json(archive, "run/validation.json")
    require(context["pilot_id"] == PILOT_SHA and context["network_sha256"] == NETWORK_SHA,
            "Archive references different scientific inputs")
    require(read_json(archive, "run/trip_metadata.json") == trips, "Archived stop metadata differs")
    origin = manifest["passenger_config"]["time_reference_s"]
    end = validation["simulation_end_s"]
    require(context["seed"] == manifest["seed"] and context["horizon_s"] == end
            and context["service_date"] == manifest["service_date"]
            and context["passenger_config"]["time_reference_s"] == origin,
            "Archive configuration and result clocks disagree")
    expected = {(trip, index) for ordered in occurrences.values() for trip, index, _ in ordered}
    archived_stops = {}
    for row in read_csv(archive, "run/stop_events.csv"):
        key = row["trip_key"], int(row["stop_index"])
        arrive, depart = float(row["actual_arrival_s"]), float(row["actual_departure_s"])
        require(key in expected and key not in archived_stops and 0 <= arrive <= depart <= end,
                f"Invalid archived stop event {key}")
        archived_stops[key] = (arrive, depart)
    require(archived_stops.keys() == expected, "Archive is missing service occurrences")
    for trip, trip_data in trips.items():
        ordered = [archived_stops[trip, index] for index in range(len(trip_data["stops"]))]
        require(all(first[1] <= second[0] for first, second in zip(ordered, ordered[1:])),
                f"Archive stop clock moves backwards for {trip}")
    telemetry = 0
    first, last = end, 0
    for row in read_csv(archive, "run/telemetry.csv"):
        time = int(row["time_s"])
        trip_key = row["trip_key"]
        trip = trips[trip_key]
        require(row["run_id"] == manifest["run_id"] and 0 <= time <= end and int(row["service_time_s"]) == origin + time,
                "Archived telemetry clock or run ID mismatch")
        require(row["physical_bus"] == assignments[trip_key]["physical_bus"]
                and (row["line"], row["direction"], row["pattern_id"]) == (trip["line"], trip["direction"], trip["pattern_id"])
                and 0 <= int(row["next_stop_index"]) < len(trip["stops"]), "Archived telemetry identity mismatch")
        first, last = min(first, time), max(last, time)
        telemetry += 1
    require(telemetry > 0, "Archive contains no telemetry")
    return {
        "runId": manifest["run_id"], "seed": context["seed"], "sumoVersion": context["sumo_version"],
        "serviceDate": context["service_date"], "serviceOriginSeconds": origin, "endSeconds": end,
        "firstTelemetrySeconds": first, "lastTelemetrySeconds": last,
        "telemetryRows": telemetry, "serviceOccurrences": len(archived_stops),
    }, archived_stops


def match_service_stops(planned, observed):
    """Return unique forward matches, with repeated IDs resolved by both sequence ends."""
    def walk(expected, actual):
        indexes = []
        cursor = iter(expected)
        for stop_id in actual:
            match = next((index for index, stop in cursor if stop == stop_id), None)
            require(match is not None, "Runtime contains an out-of-order or unknown service stop")
            indexes.append(match)
        return indexes

    ordered = [(index, native) for index, (_, _, native) in enumerate(planned)]
    forward = walk(ordered, observed)
    backward = list(reversed(walk(reversed(ordered), reversed(observed))))
    require(forward == backward, "Repeated native stop makes occurrence mapping ambiguous")
    return forward


def verify_runtime(path, occurrences, archived_stops, end):
    by_bus = defaultdict(list)
    for _, stop in ET.iterparse(path, events=("end",)):
        if stop.tag == "stopinfo" and stop.get("actType") == "passenger_service":
            bus = stop.get("id")
            times = float(stop.get("started")), float(stop.get("ended"))
            require(bus in occurrences and 0 <= times[0] <= times[1] <= end, f"Invalid runtime stop or clock for {bus}")
            events = by_bus[bus]
            require(not events or events[-1][1][1] <= times[0], f"Native stop clock moves backwards for {bus}")
            events.append((stop.get("busStop"), times))
        stop.clear()
    require(bool(by_bus), "Native run returned no service stop events")
    differences = 0
    missed = []
    ambiguous = []
    mapped = 0
    for bus, planned in occurrences.items():
        observed = by_bus[bus]
        try:
            matched = match_service_stops(planned, [native for native, _ in observed])
        except ValueError as error:
            ambiguous.append({"vehicle": bus, "reason": str(error)})
            continue
        present = set(matched)
        for offset, (_, times) in zip(matched, observed):
            trip, index, _ = planned[offset]
            differences += times != archived_stops[trip, index]
        mapped += len(matched)
        missed.extend({"vehicle": bus, "trip": trip, "stopIndex": index, "nativeStop": native}
                      for offset, (trip, index, native) in enumerate(planned) if offset not in present)
    return {"recordedServiceEvents": sum(map(len, by_bus.values())), "mappedServiceEvents": mapped,
            "missingServiceOccurrences": missed, "unresolvedVehicles": ambiguous,
            "serviceEventTimesDifferingFromArchive": differences}


def qualify(pilot, network, archive, feed, native_stops=None, sumo=None):
    require(digest(archive) == ARCHIVE_SHA, "Research archive checksum differs")
    with ZipFile(pilot) as source, ZipFile(archive) as history:
        trips = read_json(source, "trip_metadata.json")
        assignments = read_json(source, "assignments.json")
        occurrences, unserved = native_occurrences(source, trips, assignments)
        archive_report, archived_stops = verify_archive(history, trips, assignments, occurrences)
    verify_feed(feed, trips)
    runtime_report = None
    with TemporaryDirectory(prefix="casatransit-qualification-") as directory:
        config, end, step, seed, _ = stage_pilot(pilot, network, Path(directory))
        if sumo:
            native_stops = Path(directory) / "native-stops.xml"
            subprocess.run(
                [sumo, "-c", str(config), "--seed", str(seed), "--no-step-log", "true",
                 "--stop-output", str(native_stops)],
                check=True, stdout=subprocess.DEVNULL, timeout=600, text=True,
            )
        if native_stops:
            runtime_report = verify_runtime(native_stops, occurrences, archived_stops, end)
    return {
        "nativeConfig": {"seed": seed, "stepSeconds": step, "endSeconds": end,
                         "serviceOrigin": None, "pilotSha256": PILOT_SHA, "networkSha256": NETWORK_SHA},
        "archive": archive_report,
        "catalogueFeedSha256": digest(feed),
        "mappedTripCount": len(trips), "mappedVehicleCount": len(occurrences),
        "mappedServiceOccurrenceCount": sum(map(len, occurrences.values())),
        "unservedConfiguredPatterns": sorted(unserved),
        "nativeRuntime": runtime_report,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("pilot", "network", "archive", "feed"):
        parser.add_argument(name, type=Path)
    runtime = parser.add_mutually_exclusive_group()
    runtime.add_argument("--native-stops", type=Path, help="Previously captured stop output from the original native config")
    runtime.add_argument("--sumo", help="Run the original native configuration with this SUMO executable")
    arguments = parser.parse_args()
    print(json.dumps(qualify(**vars(arguments)), indent=2))
