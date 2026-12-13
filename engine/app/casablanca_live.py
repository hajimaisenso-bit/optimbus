"""Real Eclipse SUMO 1.29.0 + TraCI Casablanca 62-line live simulation engine."""
from contextlib import redirect_stdout
from datetime import datetime, timezone
import hashlib
import json
import math
import os
import pathlib
import random
import shutil
import sys
import tempfile
import threading
import time
from urllib.request import Request, urlopen
from uuid import NAMESPACE_DNS, uuid3

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel

ENGINE_ROOT = pathlib.Path(__file__).resolve().parents[1]
REPO_ROOT = ENGINE_ROOT.parent
SUMO_DIR = ENGINE_ROOT / "artifacts/sumo"
TOPO_PATH = SUMO_DIR / "casablanca_topology.json"
NET_PATH = SUMO_DIR / "casablanca.net.xml"
ADD_PATH = SUMO_DIR / "casablanca_stops.add.xml"
SUMO_BIN = shutil.which("sumo") or "/opt/casatransit-engine/bin/sumo"
RUN_ID = "11111111-1111-4111-8111-111111111111"

SCENARIOS = {
    "morning_peak": {
        "id": "morning_peak",
        "label": "Pointe du matin (07:30)",
        "originSeconds": 27000,
        "congestionFactor": 0.74,
        "loadFactor": 1.26,
        "fleetScale": 1.0,
        "carsPerLine": 2,
    },
    "midday": {
        "id": "midday",
        "label": "Service journée (12:30)",
        "originSeconds": 45000,
        "congestionFactor": 1.0,
        "loadFactor": 0.78,
        "fleetScale": 0.75,
        "carsPerLine": 1,
    },
    "evening_peak": {
        "id": "evening_peak",
        "label": "Pointe du soir (18:00)",
        "originSeconds": 64800,
        "congestionFactor": 0.66,
        "loadFactor": 1.34,
        "fleetScale": 1.0,
        "carsPerLine": 3,
    },
}

router = APIRouter(prefix="/internal/v1/casablanca")


class ScenarioRequest(BaseModel):
    scenarioId: str = "morning_peak"
    seed: int = 52011


def stable_uuid(text: str) -> str:
    return str(uuid3(NAMESPACE_DNS, text))


def utc_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


class SumoCasablancaEngine:
    def __init__(self) -> None:
        self._lock = threading.RLock()
        self._stop_event = threading.Event()
        self._wake_event = threading.Event()
        self._thread: threading.Thread | None = None
        self._traci_conn = None
        self._traci_label = "casablanca-live"
        self._tmp_dir: tempfile.TemporaryDirectory | None = None

        self.scenario_id = "morning_peak"
        self.seed = 52011
        self.stream_epoch = stable_uuid(f"epoch:{self.scenario_id}:{self.seed}")
        self.revision = 0
        self.sim_time_ms = 0
        self.traci_connected = False
        self.active_vehicle_count = 0
        self.last_error: str | None = None

        self._topology: dict = {}
        self._bus_meta: dict[str, dict] = {}
        self._car_routes: list[str] = []
        self._recorded_stops: set[tuple[str, str]] = set()
        self._pending_restart: tuple[str, int] | None = None

    def ensure_topology(self) -> dict:
        if not self._topology:
            if not (TOPO_PATH.is_file() and NET_PATH.is_file() and ADD_PATH.is_file()):
                raise RuntimeError("Casablanca SUMO network artifacts not found")
            self._topology = json.loads(TOPO_PATH.read_text("utf-8"))
        return self._topology

    def start(self) -> None:
        if self._thread and self._thread.is_alive():
            return
        self.ensure_topology()
        self._stop_event.clear()
        self._thread = threading.Thread(target=self._run_loop, daemon=True, name="sumo-casablanca")
        self._thread.start()

    def stop(self) -> None:
        self._stop_event.set()
        self._wake_event.set()
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=5)
        self._close_traci()

    def switch_scenario(self, scenario_id: str, seed: int) -> dict:
        if scenario_id not in SCENARIOS:
            scenario_id = "morning_peak"
        clean_seed = max(1, int(seed))
        with self._lock:
            self._pending_restart = (scenario_id, clean_seed)
            self.scenario_id = scenario_id
            self.seed = clean_seed
            self.stream_epoch = stable_uuid(f"epoch:{scenario_id}:{clean_seed}:{time.time_ns()}")
        self._wake_event.set()
        return {
            "scenarioId": self.scenario_id,
            "seed": self.seed,
            "streamEpoch": self.stream_epoch,
            "queued": True,
        }

    def status(self) -> dict:
        return {
            "sumoBinary": SUMO_BIN,
            "sumoVersion": "1.29.0",
            "traciConnected": self.traci_connected,
            "scenarioId": self.scenario_id,
            "seed": self.seed,
            "streamEpoch": self.stream_epoch,
            "revision": self.revision,
            "simTimeMs": self.sim_time_ms,
            "activeVehicles": self.active_vehicle_count,
            "lastError": self.last_error,
        }

    def _close_traci(self) -> None:
        if self._traci_conn is not None:
            try:
                self._traci_conn.close()
            except Exception:
                pass
            self._traci_conn = None
        self.traci_connected = False
        if self._tmp_dir is not None:
            try:
                self._tmp_dir.cleanup()
            except Exception:
                pass
            self._tmp_dir = None

    def _boot_sumo_session(self, scenario_id: str, seed: int) -> None:
        import traci

        self._close_traci()
        topo = self.ensure_topology()
        sc = SCENARIOS[scenario_id]
        rng = random.Random(seed ^ int(hashlib.md5(scenario_id.encode()).hexdigest()[:8], 16))

        tmp = tempfile.TemporaryDirectory(prefix="casatransit-sumo-")
        self._tmp_dir = tmp
        td = pathlib.Path(tmp.name)

        routes_lines = ["<routes>"]
        bus_specs = []
        car_specs = []
        self._bus_meta = {}
        self._car_routes = []
        self._recorded_stops = set()

        for line_info in topo["lines"]:
            code = line_info["line"]
            pats = [topo["patterns"][pid] for pid in line_info["patternIds"]]
            if not pats:
                continue
            total_trips = sum(p["tripCount"] for p in pats)
            base_count = 4 if total_trips >= 480 else 3 if total_trips >= 240 else 1 if total_trips < 70 else 2
            bus_count = max(1, round(base_count * sc["fleetScale"]))

            for p in pats:
                pk = p["patternId"][:12].replace("-", "")
                edges = p["edgeIds"]
                routes_lines.append(f'  <route id="rf_{pk}" edges="{" ".join(edges)}"/>')
                self._car_routes.append(f"rf_{pk}")
                for k in range(len(edges)):
                    routes_lines.append(f'  <route id="rs_{pk}_{k}" edges="{" ".join(edges[k:])}"/>')

            for b in range(bus_count):
                p = pats[b % len(pats)]
                pk = p["patternId"][:12].replace("-", "")
                edges = p["edgeIds"]
                e_idx = min(len(edges) - 1, int(((b + 0.15 + rng.random() * 0.65) / bus_count) * len(edges)))
                vid = f"BUS_{code}_{b + 1:02d}"
                occ = max(4, min(98, round((28 + rng.random() * 44) * sc["loadFactor"])))
                delay_bias = round((45 + rng.random() * 155) if sc["congestionFactor"] < 0.8 else (rng.random() - 0.35) * 90)
                bus_specs.append((vid, p, pk, e_idx))
                self._bus_meta[vid] = {
                    "vehicleInstanceId": stable_uuid(f"vehicle:{vid}:{scenario_id}"),
                    "tripExecutionId": stable_uuid(f"trip:{code}:{p['patternId']}:{b}:{seed}"),
                    "physicalBus": vid,
                    "line": code,
                    "pattern": p,
                    "patternKey": pk,
                    "occupancy": occ,
                    "capacity": 100,
                    "delayS": delay_bias,
                    "startEdgeIdx": e_idx,
                    "originDepMs": 1440_000 - round((e_idx / max(1, len(edges))) * p["durationSec"] * 1000),
                    "lastDepMs": 1440_000,
                    "lastStopId": p["stops"][0]["patternStopId"] if p["stops"] else None,
                    "progressIndex": 0,
                }

            # Seeded background passenger traffic on line corridor
            for c in range(sc["carsPerLine"]):
                p = pats[c % len(pats)]
                pk = p["patternId"][:12].replace("-", "")
                e_idx = rng.randrange(0, max(1, len(p["edgeIds"])))
                car_specs.append((f"CAR_{code}_{c + 1}", f"rs_{pk}_{e_idx}"))

        routes_lines.append("</routes>")
        rou_path = td / "casablanca_routes.rou.xml"
        rou_path.write_text("\n".join(routes_lines), "utf-8")

        cfg_path = td / "casablanca.sumocfg"
        cfg_path.write_text(
            f"""<configuration>
  <input>
    <net-file value="{NET_PATH}"/>
    <route-files value="{rou_path}"/>
    <additional-files value="{ADD_PATH}"/>
  </input>
  <time>
    <begin value="0"/>
    <step-length value="1.0"/>
  </time>
</configuration>""",
            "utf-8",
        )

        self._traci_label = f"casa-{seed}-{int(time.time() * 1000) % 100000}"
        with redirect_stdout(sys.stderr):
            traci.start(
                [
                    SUMO_BIN,
                    "-c",
                    str(cfg_path),
                    "--seed",
                    str(seed),
                    "--no-step-log",
                    "true",
                    "--no-warnings",
                    "true",
                    "--ignore-route-errors",
                    "true",
                    "--time-to-teleport",
                    "120",
                ],
                label=self._traci_label,
                doSwitch=False,
                stdout=sys.stderr,
            )
        conn = traci.getConnection(self._traci_label)
        self._traci_conn = conn
        self.traci_connected = True
        self.last_error = None

        # Apply seeded edge max-speed congestion per corridor segment
        for p in topo["patterns"].values():
            target_avg = max(4.5, min(14.5, p["totalMeters"] / max(600, p["durationSec"])))
            for eid in p["edgeIds"]:
                friction = (0.55 + rng.random() * 0.65) * sc["congestionFactor"]
                conn.edge.setMaxSpeed(eid, max(3.5, min(16.0, target_avg * 1.45 * friction)))

        # Spawn all CasaBus buses + background urban traffic
        for vid, p, pk, e_idx in bus_specs:
            conn.vehicle.add(vid, f"rs_{pk}_{e_idx}", typeID="casabus", depart="0", departLane="0", departPos="10")
            for st in p["stops"]:
                if st["edgeIndex"] > e_idx:
                    try:
                        conn.vehicle.setBusStop(vid, st["busStopId"], duration=6.0)
                    except Exception:
                        pass

        for cid, r_id in car_specs:
            try:
                conn.vehicle.add(cid, r_id, typeID="traffic_car", depart="0", departLane="free", departPos="free")
            except Exception:
                pass

        # Warm up SUMO & emit 16 initial historical ticks (spaced 20s) for Replay DB
        for w in range(16):
            for _ in range(3):
                conn.simulationStep()
                self._respawn_arrived(conn)
            self._emit_telemetry_batch(conn, sim_offset_ms=1380_000 + w * 20_000, is_resync=(w == 0))

        self.traci_connected = True
        self.last_error = None

    def _respawn_arrived(self, conn) -> None:
        arrived = conn.simulation.getArrivedIDList()
        if not arrived:
            return
        for vid in arrived:
            if vid in self._bus_meta:
                meta = self._bus_meta[vid]
                p = meta["pattern"]
                pk = meta["patternKey"]
                try:
                    conn.vehicle.add(vid, f"rf_{pk}", typeID="casabus", depart="now", departLane="0")
                    meta["originDepMs"] = self.sim_time_ms
                    meta["progressIndex"] = 0
                    for st in p["stops"]:
                        try:
                            conn.vehicle.setBusStop(vid, st["busStopId"], duration=6.0)
                        except Exception:
                            pass
                except Exception:
                    pass
            elif vid.startswith("CAR_") and self._car_routes:
                try:
                    conn.vehicle.add(vid, random.choice(self._car_routes), typeID="traffic_car", depart="now", departLane="free")
                except Exception:
                    pass

    def _emit_telemetry_batch(self, conn, sim_offset_ms: int | None = None, is_resync: bool = False) -> None:
        sumo_sec = conn.simulation.getTime()
        if sim_offset_ms is not None:
            self.sim_time_ms = sim_offset_ms
        else:
            self.sim_time_ms = 1700_000 + round(sumo_sec * 1000)

        self.revision += 1
        now_utc = utc_iso()
        active_ids = set(conn.vehicle.getIDList())
        vehicles = []
        stop_passages = []

        for vid, meta in self._bus_meta.items():
            if vid not in active_ids:
                continue
            try:
                x, y = conn.vehicle.getPosition(vid)
                lon, lat = conn.simulation.convertGeo(x, y)
                if not (-180 <= lon <= 180 and -90 <= lat <= 90 and math.isfinite(lon) and math.isfinite(lat)):
                    continue
                speed_mps = max(0.0, float(conn.vehicle.getSpeed(vid)))
                bearing = round(float(conn.vehicle.getAngle(vid))) % 360
                road_id = conn.vehicle.getRoadID(vid)
                upcoming = conn.vehicle.getStops(vid, 1)
                completed = conn.vehicle.getStops(vid, -1)
            except Exception:
                continue

            p = meta["pattern"]
            stops = p["stops"]
            stop_by_bs = {s["busStopId"]: s for s in stops}

            next_pattern_stop_id = None
            if upcoming:
                ns = stop_by_bs.get(upcoming[0].stoppingPlaceID)
                if ns:
                    next_pattern_stop_id = ns["patternStopId"]
                    meta["progressIndex"] = max(meta["progressIndex"], max(0, ns["index"] - 1))

            if completed:
                for cs in completed:
                    st_meta = stop_by_bs.get(cs.stoppingPlaceID)
                    if not st_meta:
                        continue
                    key = (vid, st_meta["patternStopId"])
                    if key not in self._recorded_stops:
                        self._recorded_stops.add(key)
                        arr_ms = self.sim_time_ms - 6000
                        dep_ms = self.sim_time_ms
                        meta["lastDepMs"] = dep_ms
                        meta["lastStopId"] = st_meta["patternStopId"]
                        meta["progressIndex"] = max(meta["progressIndex"], st_meta["index"])
                        stop_passages.append(
                            {
                                "vehicleInstanceId": meta["vehicleInstanceId"],
                                "patternStopId": st_meta["patternStopId"],
                                "stopIndex": st_meta["index"],
                                "observedArrivalSimTimeMs": arr_ms,
                                "observedDepartureSimTimeMs": dep_ms,
                                "deviationS": meta["delayS"],
                            }
                        )

            # Fallback next stop from road edge when no stop list returned
            if next_pattern_stop_id is None and stops:
                idx = min(len(stops) - 1, meta["progressIndex"] + 1)
                next_pattern_stop_id = stops[idx]["patternStopId"]

            # Adjust delay dynamically when SUMO speed drops in congestion
            if speed_mps < 4.5 and meta["delayS"] < 380:
                meta["delayS"] += 1
            elif speed_mps > 10.5 and meta["delayS"] > -35:
                meta["delayS"] -= 1

            vehicles.append(
                {
                    "vehicleInstanceId": meta["vehicleInstanceId"],
                    "tripExecutionId": meta["tripExecutionId"],
                    "patternId": p["patternId"],
                    "physicalBus": meta["physicalBus"],
                    "line": meta["line"],
                    "direction": p["direction"],
                    "position": {"longitude": round(lon, 6), "latitude": round(lat, 6)},
                    "bearing": bearing,
                    "speedMps": round(speed_mps, 2),
                    "occupancy": meta["occupancy"],
                    "capacity": meta["capacity"],
                    "delayS": meta["delayS"],
                    "observedSimTimeMs": self.sim_time_ms,
                    "capturedAtUtc": now_utc,
                    "stale": False,
                    "nextPatternStopId": next_pattern_stop_id,
                    "roadId": road_id,
                    "progressIndex": meta["progressIndex"],
                    "originDepartureSimTimeMs": meta["originDepMs"],
                    "lastDepartureSimTimeMs": meta["lastDepMs"],
                    "lastDepartedPatternStopId": meta["lastStopId"],
                }
            )

        self.active_vehicle_count = len(vehicles)
        backend_url = os.environ.get("CASATRANSIT_BACKEND_URL", "http://127.0.0.1:3000").rstrip("/")
        engine_key = os.environ.get("CASATRANSIT_ENGINE_KEY", "casatransit-local-sumo-key")

        payload = json.dumps(
            {
                "schemaVersion": 1,
                "runId": RUN_ID,
                "streamEpoch": self.stream_epoch,
                "scenarioId": self.scenario_id,
                "seed": self.seed,
                "revision": self.revision,
                "simTimeMs": self.sim_time_ms,
                "capturedAtUtc": now_utc,
                "resyncRequired": is_resync,
                "engineVersion": "Eclipse SUMO 1.29.0",
                "vehicles": vehicles,
                "stopPassages": stop_passages,
            }
        ).encode("utf-8")

        req = Request(
            f"{backend_url}/internal/v1/telemetry/batches",
            data=payload,
            method="POST",
            headers={
                "Content-Type": "application/json",
                "X-Engine-Key": engine_key,
            },
        )
        try:
            with urlopen(req, timeout=4) as resp:
                resp.read()
        except Exception as err:
            self.last_error = f"Backend delivery retry: {err}"

    def _run_loop(self) -> None:
        while not self._stop_event.is_set():
            try:
                with self._lock:
                    pending = self._pending_restart
                    self._pending_restart = None

                if pending is not None or self._traci_conn is None:
                    sc_id, sd = pending if pending is not None else (self.scenario_id, self.seed)
                    self._boot_sumo_session(sc_id, sd)

                t_start = time.monotonic()
                conn = self._traci_conn
                if conn is not None:
                    for _ in range(2):
                        conn.simulationStep()
                        self._respawn_arrived(conn)
                    self._emit_telemetry_batch(conn)

                elapsed = time.monotonic() - t_start
                sleep_for = max(0.25, 2.0 - elapsed)
                self._wake_event.wait(sleep_for)
                self._wake_event.clear()
            except Exception as err:
                self.last_error = f"{type(err).__name__}: {err}"
                self._close_traci()
                self._wake_event.wait(2.0)
                self._wake_event.clear()


engine = SumoCasablancaEngine()


@router.get("/status")
def status():
    return engine.status()


@router.post("/scenario")
def set_scenario(body: ScenarioRequest):
    if body.scenarioId not in SCENARIOS:
        raise HTTPException(400, f"Unknown scenarioId: {body.scenarioId}")
    return engine.switch_scenario(body.scenarioId, body.seed)
