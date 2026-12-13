"""Attach an append-only observer at the archived runner's own advisory hooks."""
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import runpy
import sqlite3
import sys
from uuid import UUID

import rfc8785


def derived_id(*parts):
    return str(UUID(bytes=hashlib.md5("/".join(map(str, parts)).encode(), usedforsecurity=False).digest(), version=3))


def utc_now():
    return datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def digest(value):
    return hashlib.sha256(rfc8785.dumps(value)).hexdigest()


def capture(root, name):
    execution = json.loads((root.parent / "execution.json").read_text())
    manifest = execution["manifest"]
    profile = manifest["profile"]
    run_id, attempt_id = execution["runId"], execution["attemptId"]
    if name != profile["scientificExperimentId"]:
        raise ValueError("Scientific sampling identifier differs")

    sys.path.insert(0, str(root / "engine"))
    import advisory_integration

    class JournalIntegration(advisory_integration.Integration):
        def __init__(self, run, context, meta, plan, engine):
            super().__init__(run, context, meta, plan, engine)
            self.events_seen = 0
            self.services_seen = 0
            self.sequence = 0
            self.db = sqlite3.connect(root.parent / "journal.sqlite3", timeout=10)
            self.db.execute("PRAGMA journal_mode=WAL")
            self.db.execute("PRAGMA synchronous=FULL")
            self.db.execute("PRAGMA max_page_count=16384")
            self.db.execute("BEGIN IMMEDIATE")
            self.db.execute("CREATE TABLE events(seq INTEGER PRIMARY KEY, body TEXT NOT NULL)")
            self.db.execute("CREATE TABLE progress(sim_time_ms INTEGER NOT NULL)")
            self.db.execute("INSERT INTO progress VALUES (0)")
            self.db.commit()

        def identities(self, trip, vehicle):
            mapping = profile["trips"][trip]
            if mapping["vehicle"] != vehicle:
                raise ValueError("Unexpected scientific vehicle-to-trip mapping")
            return {
                "vehicleInstanceId": derived_id(run_id, attempt_id, "vehicle", vehicle),
                "tripExecutionId": derived_id(run_id, attempt_id, "trip", trip),
            }

        def append(self, kind, sec, payload):
            self.sequence += 1
            event_id = f"{run_id}:{attempt_id}:{self.sequence}"
            event = {"schemaVersion": 1, "runId": run_id, "attemptId": attempt_id, "eventId": event_id,
                     "source": "SUMO", "sequence": self.sequence, "simTimeMs": int(sec * 1000),
                     "availableClockMs": int(sec * 1000), "capturedAtUtc": utc_now(),
                     "kind": kind, "payload": payload}
            event["payloadSha256"] = digest(event)
            self.db.execute("INSERT INTO events VALUES (?,?)", (self.sequence, rfc8785.dumps(event).decode()))
            return event_id

        def step(self, conn, sec, controller, ledger, rows):
            # Record native events after the scientific controller processes the tick.
            arrivals = {}
            for event in controller.events[self.events_seen:]:
                if event["role"] != "service":
                    continue
                trip, index = event["trip_key"], event["stop_index"]
                pattern = manifest["patternBindings"][trip]
                stop = self.meta[trip]["stops"][index]
                arrival = event["event"] == "start"
                scheduled = stop["scheduled_arrival_s" if arrival else "scheduled_departure_s"]
                payload = self.identities(trip, event["physical_vehicle_id"]) | {
                    "patternStopId": derived_id(pattern, index), "patternId": pattern,
                    "eventType": "ARRIVAL" if arrival else "DEPARTURE", "sourceStopIndex": index,
                    "scheduledTimeS": profile["serviceOriginSeconds"] + int(scheduled), "qualityFlags": [],
                }
                identity = self.append("STOP_EVENT", event["time_s"], payload)
                if arrival:
                    arrivals[trip, index] = identity
            self.events_seen = len(controller.events)

            for service in ledger.services[self.services_seen:]:
                trip, index = service["trip_key"], service["stop_index"]
                pattern = manifest["patternBindings"][trip]
                payload = self.identities(trip, service["physical_vehicle_id"]) | {
                    "patternStopId": derived_id(pattern, index), "stopEventId": arrivals[trip, index],
                    "boarded": service["boarded"], "alighted": service["alighted"], "denied": None,
                    "occupancyBefore": service["load_before"], "occupancyAfter": service["load_after"],
                    "demandSource": "SYNTHETIC", "serviceOrdinal": self.services_seen,
                }
                self.append("PASSENGER_SERVICE_EVENT", service["service_snapshot_s"], payload)
                self.services_seen += 1

            if sec == 1 or sec % 5 == 0:
                self.db.execute("UPDATE progress SET sim_time_ms=?", (sec * 1000,))
            self.db.commit()
            super().step(conn, sec, controller, ledger, rows)

        def observation(self, row):
            super().observation(row)
            trip = row["trip_key"]
            pattern = manifest["patternBindings"][trip]
            payload = self.identities(trip, row["physical_bus"]) | {
                "patternId": pattern, "position": {"longitude": row["longitude"], "latitude": row["latitude"]},
                "speedMps": row["speed_kmh"] / 3.6, "occupancy": row["passengers_onboard"],
                "capacity": capacity,
                "nextPatternStopId": derived_id(pattern, row["next_stop_index"]),
                "operationalState": "IN_SERVICE", "qualityFlags": [],
            }
            self.append("VEHICLE_OBSERVATION", row["time_s"], payload)
            self.db.commit()

        def close(self):
            try:
                super().close()
            finally:
                self.db.close()

    # The runner stores maximum capacity in its pinned passenger configuration.
    capacity = json.loads((root / "engine/context.json").read_text())["passenger_config"]["maximum_capacity"]
    advisory_integration.Integration = JournalIntegration
    runner = root / "engine/baseline_runner.py"
    sys.argv = [str(runner), str(root), name]
    runpy.run_path(str(runner), run_name="__main__")


if __name__ == "__main__":
    capture(Path(sys.argv[1]), sys.argv[2])
