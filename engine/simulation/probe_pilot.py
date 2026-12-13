"""Run a bounded TraCI qualification probe against the preserved SUMO pilot."""
import argparse
import hashlib
import json
import math
import shutil
import sys
from contextlib import redirect_stdout
from collections import defaultdict
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZipFile

PILOT_SHA = "0d0238338b170003121dbd769a22a99f7b8059e0e5cfe2b8aee5a233e1335d3e"
NETWORK_SHA = "2cbd6c69e30e4a4f58691f910b686970ac734f5f54c0dec86d5fe02a0e6fc338"
CONFIG = "fleet_corrected.sumocfg"
MEMBERS = (CONFIG, "fleet_buses.rou.xml", "background_1.rou.xml", "additional_0.add.xml",
           "assignments.json", "trip_metadata.json")


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def stage_pilot(pilot, network, root):
    if digest(pilot) != PILOT_SHA or digest(network) != NETWORK_SHA:
        raise ValueError("Pilot package or network checksum does not match the recovered evidence")
    inputs = root / "pilot"
    inputs.mkdir()
    # Use the configuration's original relative input layout.
    (root / "roads_targeted.net.xml").symlink_to(network.resolve())
    with ZipFile(pilot) as bundle:
        manifest = json.loads(bundle.read("manifest.json"))
        for name in MEMBERS:
            contents = bundle.read(name)
            if hashlib.sha256(contents).hexdigest() != manifest["files_sha256"][name]:
                raise ValueError(f"Unexpected checksum for {name}")
            (inputs / name).write_bytes(contents)
    cfg = ElementTree.parse(inputs / CONFIG)
    end = float(cfg.find("time/end").get("value"))
    step = float(cfg.find("time/step-length").get("value"))
    if end <= 0 or step <= 0:
        raise ValueError("Invalid simulation clock")
    assignments = json.loads((inputs / "assignments.json").read_text())
    trips = json.loads((inputs / "trip_metadata.json").read_text())
    lines_by_bus = defaultdict(set)
    for key, assignment in assignments.items():
        lines_by_bus[assignment["physical_bus"]].add(trips[key]["line"])
    if any(len(lines) != 1 for lines in lines_by_bus.values()):
        raise ValueError("Physical bus spans multiple lines; a trip-execution cursor is required")
    return inputs / CONFIG, end, step, manifest["seed"], {bus: lines.pop() for bus, lines in lines_by_bus.items()}


def observe(connection, lines):
    vehicles = []
    for vehicle_id in connection.vehicle.getIDList():
        line = lines.get(vehicle_id)
        if line is None:
            continue
        x, y = connection.vehicle.getPosition(vehicle_id)
        lon, lat = connection.simulation.convertGeo(x, y)
        speed = connection.vehicle.getSpeed(vehicle_id)
        if not (-180 <= lon <= 180 and -90 <= lat <= 90 and math.isfinite(speed) and speed >= 0):
            raise ValueError(f"Invalid observation for {vehicle_id}")
        upcoming = connection.vehicle.getStops(vehicle_id, 1)
        completed = connection.vehicle.getStops(vehicle_id, -1)
        next_stop = upcoming[0] if upcoming else None
        last_stop = completed[0] if completed else None
        vehicles.append({
            "id": vehicle_id, "line": line, "longitude": lon, "latitude": lat, "speedMps": speed,
            "nextNativeStopId": next_stop.stoppingPlaceID if next_stop else None,
            "lastNativeStopId": last_stop.stoppingPlaceID if last_stop else None,
            "lastNativeStopDepartureSeconds": last_stop.depart if last_stop and last_stop.depart >= 0 else None,
        })
    return {"simulationSeconds": connection.simulation.getTime(), "vehicles": vehicles}


def probe(pilot, network, seconds, binary):
    import traci

    if not shutil.which(binary):
        raise ValueError("SUMO executable unavailable")
    with TemporaryDirectory(prefix="casatransit-pilot-") as work:
        config, end, step, seed, lines = stage_pilot(pilot, network, Path(work))
        if not step <= seconds <= end:
            raise ValueError(f"Probe must be between {step:g} and {end:g} simulated seconds")
        with redirect_stdout(sys.stderr):
            version = traci.start([binary, "-c", str(config), "--seed", str(seed),
                                   "--no-step-log", "true", "--no-warnings", "true"],
                                  label="casatransit-pilot", doSwitch=False, stdout=sys.stderr)
        # traci.start returns version information; the labeled connection owns simulation access.
        connection = traci.getConnection("casatransit-pilot")
        try:
            first_moving = None
            while connection.simulation.getTime() < seconds and connection.simulation.getMinExpectedNumber() > 0:
                connection.simulationStep()
                sample = observe(connection, lines)
                if first_moving is None and any(vehicle["speedMps"] > 0 for vehicle in sample["vehicles"]):
                    first_moving = sample
            return {"sumoVersion": version[1], "seed": seed, "configuredEndSeconds": end,
                    "stepSeconds": step, "firstMoving": first_moving, "last": observe(connection, lines)}
        finally:
            connection.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pilot", type=Path)
    parser.add_argument("network", type=Path)
    parser.add_argument("--seconds", type=float, default=60)
    parser.add_argument("--sumo", default="sumo")
    args = parser.parse_args()
    print(json.dumps(probe(args.pilot, args.network, args.seconds, args.sumo), indent=2))
