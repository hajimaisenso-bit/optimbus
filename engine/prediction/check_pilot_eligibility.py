"""Audit the frozen advisory output against its recorded observations and stop events."""
import argparse
from collections import Counter
import csv
import json
from pathlib import Path
from statistics import mean, median, quantiles


def audit(attempt: Path):
    scientific = attempt / "scientific"
    profile = json.loads((attempt / "execution.json").read_text())["manifest"]["profile"]
    run = scientific / "baseline_runs_v1" / profile["scientificExperimentId"]

    with (run / "stop_events.csv").open() as source:
        stops = {
            (row["trip_key"], int(row["stop_index"])): (
                float(row["actual_arrival_s"]), float(row["actual_departure_s"])
            )
            for row in csv.DictReader(source)
        }
    with (run / "telemetry.csv").open() as source:
        observations = {
            (row["trip_key"], row["physical_bus"], float(row["time_s"])): row
            for row in csv.DictReader(source)
        }

    counts = Counter()
    errors = {"next": [], "terminal": []}
    with (run / "api_eta_journal.jsonl").open() as source:
        for row in map(json.loads, source):
            counts[row["status"]] += 1
            if row["status"] != "accepted":
                continue

            trip_key = row["trip_key"]
            stop_index = row["segment_index"]
            clock = row["clock"]
            evaluation = row["evaluation_clock_s"]
            observation = observations.get((trip_key, row["physical_bus"], clock))
            trip = profile["trips"].get(trip_key)
            target = stops.get((trip_key, stop_index))
            previous = stops.get((trip_key, stop_index - 1))
            if (not trip or not observation or not target or not previous
                    or observation["pattern_id"] != row["pattern_id"]
                    or trip["vehicle"] != row["physical_bus"]):
                counts["unmatched"] += 1
                continue

            failures = [
                reason for reason, passes in (
                    ("outside_freshness", 1 <= evaluation - clock <= 60),
                    ("previous_departure_after_observation", previous[1] <= clock),
                    ("target_reached_before_or_at_evaluation", target[0] > evaluation),
                    ("observed_target_mismatch", int(observation["next_stop_index"]) == stop_index),
                ) if not passes
            ]
            if failures:
                counts.update(failures)
                counts["causally_ineligible"] += 1
                continue

            counts["eligible"] += 1
            errors["next"].append(abs(row["next_arrival_s"] - target[0]))
            terminal = len(profile["patternStops"][trip["scientificPattern"]]) - 1
            arrival = stops.get((trip_key, terminal))
            if arrival and arrival[0] > evaluation:
                errors["terminal"].append(abs(row["terminal_arrival_s"] - arrival[0]))

    return {
        "rows": dict(counts),
        "reference": profile["scientificExperimentId"],
        "evidence": "Single recorded scientific simulation; descriptive paired errors",
        "absolute_error_seconds": {
            role: {
                "samples": len(values),
                "mean": round(mean(values), 2),
                "median": round(median(values), 2),
                "p90": round(quantiles(values, n=10)[8], 2) if len(values) > 1 else None,
            }
            for role, values in errors.items() if values
        },
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("attempt", type=Path)
    args = parser.parse_args()
    print(json.dumps(audit(args.attempt), indent=2))
