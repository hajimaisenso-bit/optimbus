"""Seal the actual journal and its replay projection after scientific validation."""
import hashlib
import json
from pathlib import Path
import sqlite3
from contextlib import closing

from app.execution import write_atomic
from .probe_pilot import digest
from .capture_73b import derived_id, digest as event_digest

COUNTS = {"VEHICLE_OBSERVATION": 21213, "STOP_EVENT": 2652, "PASSENGER_SERVICE_EVENT": 1326}


def seal(attempt: Path):
    record = json.loads((attempt / "execution.json").read_bytes())
    run_id, attempt_id = record["runId"], record["attemptId"]
    status = json.loads((attempt / "status.json").read_bytes())
    if status["state"] != "FINALIZING" or not status["processTerminated"]:
        raise ValueError("Worker termination has not been recorded")
    comparison = attempt / "scientific/comparison.json"
    result = json.loads(comparison.read_bytes())
    if not result["scientificParity"] or not all(item["passed"] for item in result["comparisons"].values()):
        raise ValueError("Scientific comparison failed")
    profile = record["manifest"]["profile"]
    ack = json.loads((attempt / "ack.json").read_bytes())["ackThroughSequence"]
    by_trip = {}
    for key, trip in profile["trips"].items():
        by_trip[derived_id(run_id, attempt_id, "trip", key)] = trip
    scientific = attempt / "scientific"
    metadata = json.loads((scientific / "executable_pilot_v1/trip_metadata.json").read_bytes())
    stop_by_id = {}
    for key, trip in metadata.items():
        pattern = record["manifest"]["patternBindings"][key]
        for index, stop in enumerate(trip["stops"]):
            stop_by_id[derived_id(pattern, index)] = str(stop["stop_id"])
    from csv import DictReader
    with (scientific / "engine/stop_coords.csv").open() as stream:
        names = {str(row["stop_id"]): row.get("stop_name") or row["stop_id"] for row in DictReader(stream)}
    counts = dict.fromkeys(COUNTS, 0)
    frames = {}
    stream_hash = hashlib.sha256()
    with closing(sqlite3.connect(f"{(attempt / 'journal.sqlite3').as_uri()}?mode=ro", uri=True)) as db:
        for expected, (sequence, text) in enumerate(db.execute("SELECT seq,body FROM events ORDER BY seq"), 1):
            event = json.loads(text)
            reported = event.pop("payloadSha256")
            if (sequence != expected or event["sequence"] != sequence or event["runId"] != run_id
                    or event["attemptId"] != attempt_id or reported != event_digest(event)):
                raise ValueError("Invalid journal event")
            stream_hash.update(bytes.fromhex(reported))
            kind = event["kind"]
            counts[kind] += 1
            if kind != "VEHICLE_OBSERVATION":
                continue
            payload = event["payload"]
            trip = by_trip[payload["tripExecutionId"]]
            available = max(event["simTimeMs"], event["availableClockMs"])
            frames.setdefault(available, []).append({
                "id": payload["vehicleInstanceId"], "displayId": trip["vehicle"], "line": trip["line"],
                "tripExecutionId": payload["tripExecutionId"], "patternId": payload["patternId"],
                "lon": payload["position"]["longitude"], "lat": payload["position"]["latitude"],
                "speedKmh": payload["speedMps"] * 3.6, "passengers": payload["occupancy"],
                "nextStop": stop_by_id[payload["nextPatternStopId"]],
            })
    if counts != COUNTS or sum(counts.values()) != ack:
        raise ValueError("Journal and acknowledgment coverage differ")
    frames[profile["horizonMs"]] = []
    replay = attempt / "final-replay.json"
    write_atomic(replay, {"run": run_id, "serviceDate": profile["serviceDate"],
        "serviceOriginSeconds": profile["serviceOriginSeconds"], "stopNames": names,
        "frames": [{"seconds": tick / 1000, "vehicles": vehicles} for tick, vehicles in sorted(frames.items())]})
    write_atomic(attempt / "final-manifest.json", {
        "runId": run_id, "attemptId": attempt_id, "inputSha256": record["command"]["inputSha256"],
        "finalSequence": ack, "counts": counts, "eventStreamSha256": stream_hash.hexdigest(),
        "comparisonSha256": digest(comparison), "replaySha256": digest(replay),
    })


if __name__ == "__main__":
    import sys

    seal(Path(sys.argv[1]).resolve())
