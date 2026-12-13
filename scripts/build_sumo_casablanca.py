#!/usr/bin/env python3
"""Generate a georeferenced Eclipse SUMO network and bus stop topology from Casablanca GTFS."""
import json
import math
import pathlib
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
GTFS_STORE = ROOT / "engine/artifacts/casablanca-gtfs-store.json"
OUT_DIR = ROOT / "engine/artifacts/sumo"
NETCONVERT = "/opt/casatransit-engine/bin/netconvert"


def haversine_m(lon1: float, lat1: float, lon2: float, lat2: float) -> float:
    lat_mid = math.radians((lat1 + lat2) * 0.5)
    dx = (lon2 - lon1) * 111320.0 * math.cos(lat_mid)
    dy = (lat2 - lat1) * 111320.0
    return math.hypot(dx, dy)


def dedupe_coords(coords: list[list[float]]) -> list[tuple[float, float]]:
    out: list[tuple[float, float]] = []
    for lon, lat in coords:
        if not out or haversine_m(out[-1][0], out[-1][1], lon, lat) >= 4.0:
            out.append((float(lon), float(lat)))
    if len(out) == 1 and len(coords) >= 2:
        out.append((float(coords[-1][0]), float(coords[-1][1])))
    return out


def split_polyline_segments(coords: list[tuple[float, float]], max_segments: int = 8) -> list[list[tuple[float, float]]]:
    cum = [0.0]
    for i in range(1, len(coords)):
        cum.append(cum[-1] + haversine_m(coords[i - 1][0], coords[i - 1][1], coords[i][0], coords[i][1]))
    total = cum[-1]
    if total < 80.0:
        return [coords]

    # Ensure each edge is at least ~220m long so netconvert + bus stops stay well-formed
    seg_count = max(2, min(max_segments, int(total // 250)))
    targets = [(total * k) / seg_count for k in range(1, seg_count)]

    segments: list[list[tuple[float, float]]] = []
    current: list[tuple[float, float]] = [coords[0]]
    t_idx = 0
    for i in range(1, len(coords)):
        d0, d1 = cum[i - 1], cum[i]
        p0, p1 = coords[i - 1], coords[i]
        while t_idx < len(targets) and d1 >= targets[t_idx] - 1e-6:
            frac = 0.0 if d1 == d0 else max(0.0, min(1.0, (targets[t_idx] - d0) / (d1 - d0)))
            pt = (round(p0[0] + (p1[0] - p0[0]) * frac, 6), round(p0[1] + (p1[1] - p0[1]) * frac, 6))
            if haversine_m(current[-1][0], current[-1][1], pt[0], pt[1]) >= 2.0:
                current.append(pt)
            if len(current) >= 2:
                segments.append(current)
                current = [current[-1]]
            t_idx += 1
        if haversine_m(current[-1][0], current[-1][1], p1[0], p1[1]) >= 2.0:
            current.append(p1)
    if len(current) >= 2:
        segments.append(current)
    elif segments:
        segments[-1].extend(current[1:])
    return segments if segments else [coords]


def project_stop_distance(coords: list[tuple[float, float]], cum: list[float], lon: float, lat: float, min_dist: float) -> float:
    best_dist = min_dist
    best_err = float("inf")
    for i in range(1, len(coords)):
        x1, y1 = coords[i - 1]
        x2, y2 = coords[i]
        dx = x2 - x1
        dy = y2 - y1
        denom = dx * dx + dy * dy
        t = 0.0 if denom == 0 else max(0.0, min(1.0, ((lon - x1) * dx + (lat - y1) * dy) / denom))
        px = x1 + t * dx
        py = y1 + t * dy
        err = haversine_m(lon, lat, px, py)
        cand_dist = cum[i - 1] + t * (cum[i] - cum[i - 1])
        if cand_dist >= min_dist - 15.0 and err < best_err:
            best_err = err
            best_dist = max(min_dist, cand_dist)
    return best_dist


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    store = json.loads(GTFS_STORE.read_text("utf-8"))

    nodes_root = ET.Element("nodes")
    edges_root = ET.Element("edges")
    add_root = ET.Element("additional")

    ET.SubElement(
        add_root,
        "vType",
        {
            "id": "casabus",
            "vClass": "bus",
            "length": "12.0",
            "width": "2.55",
            "maxSpeed": "15.0",
            "accel": "1.2",
            "decel": "2.8",
            "sigma": "0.35",
            "personCapacity": "100",
            "guiShape": "bus",
        },
    )
    ET.SubElement(
        add_root,
        "vType",
        {
            "id": "traffic_car",
            "vClass": "passenger",
            "length": "4.5",
            "maxSpeed": "15.5",
            "accel": "2.4",
            "decel": "4.2",
            "sigma": "0.5",
        },
    )

    topology = {"patterns": {}, "lines": []}
    used_nodes = set()

    for line in store["lines"]:
        code = line["sourceRouteId"]
        pats = store["patternsByRoute"].get(code, [])
        if not pats:
            continue
        dir0 = next((p for p in pats if p.get("direction") == "0" and p.get("coordinates")), None) or next(
            (p for p in pats if p.get("direction") == "0"), pats[0]
        )
        dir1 = next((p for p in pats if p.get("direction") == "1" and p.get("coordinates")), None) or next(
            (p for p in pats if p.get("direction") == "1"), pats[1] if len(pats) > 1 else None
        )
        active_pats = [dir0] + ([dir1] if dir1 and dir1["id"] != dir0["id"] else [])

        line_pat_ids = []
        for p in active_pats:
            raw_coords = p.get("coordinates") or [[s["lon"], s["lat"]] for s in p["stops"] if s.get("lon") is not None]
            if not raw_coords and dir0.get("coordinates"):
                raw_coords = list(reversed(dir0["coordinates"]))
            coords = dedupe_coords(raw_coords)
            if len(coords) < 2:
                continue

            segments = split_polyline_segments(coords)
            pat_key = p["id"].replace("-", "")[:12]
            edge_ids = []
            edge_lengths = []
            edge_cum = [0.0]

            for s_idx, seg in enumerate(segments):
                n_from = f"n_{pat_key}_{s_idx}"
                n_to = f"n_{pat_key}_{s_idx + 1}"
                if n_from not in used_nodes:
                    ET.SubElement(nodes_root, "node", {"id": n_from, "x": f"{seg[0][0]:.6f}", "y": f"{seg[0][1]:.6f}"})
                    used_nodes.add(n_from)
                if n_to not in used_nodes:
                    ET.SubElement(nodes_root, "node", {"id": n_to, "x": f"{seg[-1][0]:.6f}", "y": f"{seg[-1][1]:.6f}"})
                    used_nodes.add(n_to)

                seg_len = sum(haversine_m(seg[i - 1][0], seg[i - 1][1], seg[i][0], seg[i][1]) for i in range(1, len(seg)))
                seg_len = max(40.0, seg_len)
                eid = f"e_{pat_key}_{s_idx}"
                shape_str = " ".join(f"{pt[0]:.6f},{pt[1]:.6f}" for pt in seg)
                ET.SubElement(
                    edges_root,
                    "edge",
                    {
                        "id": eid,
                        "from": n_from,
                        "to": n_to,
                        "numLanes": "2",
                        "speed": "13.89",
                        "shape": shape_str,
                    },
                )
                edge_ids.append(eid)
                edge_lengths.append(seg_len)
                edge_cum.append(edge_cum[-1] + seg_len)

            total_len = edge_cum[-1]

            # Scheduled trip duration from GTFS
            trips = store.get("patternTrips", {}).get(p["id"], [])
            duration_sec = 2700
            if trips:
                times = trips[0].get("times") or []
                first_s = times[0][1] if times and times[0][1] is not None else (times[0][0] if times else None)
                last_s = times[-1][0] if times and times[-1][0] is not None else (times[-1][1] if times else None)
                if first_s is not None and last_s is not None and last_s > first_s:
                    duration_sec = last_s - first_s

            # Map GTFS stops onto edges as SUMO <busStop>
            flat_coords = [pt for seg in segments for pt in seg]
            flat_cum = [0.0]
            for i in range(1, len(flat_coords)):
                flat_cum.append(
                    flat_cum[-1] + haversine_m(flat_coords[i - 1][0], flat_coords[i - 1][1], flat_coords[i][0], flat_coords[i][1])
                )

            stops_meta = []
            last_dist = 15.0
            n_stops = len(p["stops"])
            for idx, st in enumerate(p["stops"]):
                if st.get("lon") is not None and st.get("lat") is not None:
                    d = project_stop_distance(flat_coords, flat_cum, st["lon"], st["lat"], last_dist)
                else:
                    d = last_dist + (total_len - 30.0) / max(1, n_stops)
                d = min(total_len - 18.0, max(last_dist, d))
                last_dist = min(total_len - 20.0, d + 12.0)

                # Find edge containing d
                e_idx = 0
                while e_idx < len(edge_ids) - 1 and d > edge_cum[e_idx + 1]:
                    e_idx += 1
                local_pos = max(14.0, min(edge_lengths[e_idx] - 6.0, d - edge_cum[e_idx]))
                bs_id = f"bs_{pat_key}_{idx}"
                ET.SubElement(
                    add_root,
                    "busStop",
                    {
                        "id": bs_id,
                        "lane": f"{edge_ids[e_idx]}_0",
                        "startPos": f"{max(2.0, local_pos - 12.0):.2f}",
                        "endPos": f"{local_pos:.2f}",
                        "friendlyPos": "true",
                    },
                )
                stops_meta.append(
                    {
                        "index": idx,
                        "busStopId": bs_id,
                        "patternStopId": st["patternStopId"],
                        "sourceStopId": st["id"],
                        "name": st["name"],
                        "edgeIndex": e_idx,
                        "distanceM": round(d, 1),
                    }
                )

            topology["patterns"][p["id"]] = {
                "patternId": p["id"],
                "line": code,
                "direction": p.get("direction"),
                "destination": p.get("destination"),
                "edgeIds": edge_ids,
                "edgeLengths": [round(x, 2) for x in edge_lengths],
                "totalMeters": round(total_len, 1),
                "durationSec": duration_sec,
                "tripCount": len(trips),
                "stops": stops_meta,
            }
            line_pat_ids.append(p["id"])

        if line_pat_ids:
            topology["lines"].append({"line": code, "name": line["name"], "patternIds": line_pat_ids})

    nod_path = OUT_DIR / "casablanca.nod.xml"
    edg_path = OUT_DIR / "casablanca.edg.xml"
    net_path = OUT_DIR / "casablanca.net.xml"
    add_path = OUT_DIR / "casablanca_stops.add.xml"
    topo_path = OUT_DIR / "casablanca_topology.json"

    ET.ElementTree(nodes_root).write(nod_path, encoding="utf-8", xml_declaration=True)
    ET.ElementTree(edges_root).write(edg_path, encoding="utf-8", xml_declaration=True)
    ET.ElementTree(add_root).write(add_path, encoding="utf-8", xml_declaration=True)
    topo_path.write_text(json.dumps(topology, ensure_ascii=False), encoding="utf-8")

    subprocess.run(
        [
            NETCONVERT,
            "-n",
            str(nod_path),
            "-e",
            str(edg_path),
            "-o",
            str(net_path),
            "--proj.utm",
            "true",
            "--no-turnarounds",
            "true",
            "--no-warnings",
            "true",
        ],
        check=True,
    )
    print(
        f"Built SUMO Casablanca network: {len(topology['lines'])} lines, "
        f"{len(topology['patterns'])} patterns, {len(edges_root)} edges -> {net_path}"
    )


if __name__ == "__main__":
    main()
