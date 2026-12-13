"""Reproduce the checksum-pinned 73B run locally without Colab or MongoDB."""
import argparse
from contextlib import ExitStack
import hashlib
from importlib.metadata import version
import json
import os
from pathlib import Path
import shutil
import signal
import socket
import subprocess
import sys
import time
from urllib.error import URLError
from urllib.request import build_opener, ProxyHandler
from zipfile import ZipFile

from .probe_pilot import NETWORK_SHA, PILOT_SHA, digest
from .qualify_pilot import ARCHIVE_SHA

ARTIFACTS = {
    "73A": "046ad8b86640ac38300abfd9fd0f85b392a9d373a26c31a0d4b1546ea7196ac2",
    "73B": ARCHIVE_SHA,
    "pilot": PILOT_SHA,
    "fixed_engine": "57f0802c33242f622536348d0313d9af076d16d9b63a3fc888e4333059f460f0",
    "observer": "ca816d0d080fbdc6d339ddde57df22a481ed323994f4d37a96e77792ab4061a1",
    "baseline_52011": "6e7648bd09abb7d7ca9760f1a8385262faa061191a5e0f20fc1e52ffb6c46096",
}
MODEL_JOURNAL_SHA = "29827028f2f81ae3b5be8854464c8785d5a86231f960df6888c61e35b68a5db3"
SCIENTIFIC_PINS = {
    "eclipse-sumo": "1.28.0", "sumo-data": "1.28.0", "sumolib": "1.28.0", "traci": "1.28.0",
    "ortools": "9.15.6755",
}
MODEL_PINS = {"xgboost": "3.4.1", "fastapi": "0.128.2", "pydantic": "2.13.5", "httpx": "0.28.1"}
# The archived observer hashes this name with the trip key to select its GPS phase.
# The output directory isolates the rerun; this name is a scientific input, never an application run ID.
NAME = "73B_52011_858c6cddcbf0"
OVERLAY = ("prediction_integration.py", "control_core.py", "live_control.py", "stop_coords.csv")


def read_json(bundle, name):
    return json.loads(bundle.read(name))


def copy_member(bundle, name, root):
    path = root / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(bundle.read(name))


def unpack(bundle, root):
    root.mkdir()
    names = bundle.namelist()
    if len(set(names)) != len(names) or bundle.testzip() is not None:
        raise ValueError("Malformed verified bundle")
    for item in bundle.infolist():
        path = Path(item.filename)
        if path.is_absolute() or ".." in path.parts:
            raise ValueError("Unsafe member in verified bundle")
        if not item.is_dir():
            copy_member(bundle, item.filename, root)


def stage(root, bundles, network):
    model = bundles["73A"]
    pilot = bundles["pilot"]
    history = bundles["73B"]
    observer = bundles["observer"]
    fixed = bundles["fixed_engine"]
    for bundle in (model, pilot):
        manifest = read_json(bundle, "manifest.json")["files_sha256"]
        if set(bundle.namelist()) != set(manifest) | {"manifest.json"}:
            raise ValueError("Manifest membership differs")
        for name, expected in manifest.items():
            if hashlib.sha256(bundle.read(name)).hexdigest() != expected:
                raise ValueError(f"Manifest digest differs for {name}")

    expected_context = read_json(fixed, "context.json")
    expected_context["seed"] = 52011
    context = read_json(history, "engine/context.json")
    if context != expected_context or (context["horizon_s"], context["mode"], context["holding_enabled"]) != (10800, "fixed", False):
        raise ValueError("Archived scientific context does not match the pinned fixed engine")
    if read_json(history, "run/manifest.json")["run_id"] != NAME:
        raise ValueError("Archived observer sampling identifier differs")
    if hashlib.sha256(fixed.read("baseline_runner.py")).hexdigest() != "96d621dc2556d0ac98b8a93fb3a989ac0644671f90a497e0e8c48576723bf444":
        raise ValueError("Unexpected unpatched source revision")
    if observer.read("stop_coords.csv") != pilot.read("corrected_spec_stops.csv"):
        raise ValueError("Observer stop coordinates differ from the pilot")
    if history.read("engine/prediction_integration.py") != observer.read("prediction_integration.py"):
        raise ValueError("Archived feature implementation differs from observer source")

    engine = root / "engine"
    unpack(model, root / "backend")
    unpack(pilot, root / "executable_pilot_v1")
    unpack(fixed, engine)
    for name in OVERLAY:
        copy_member(observer, name, engine)
    for info in read_json(model, "data/features.json").values():
        path = info["file"]
        name = Path(path).name
        for member in (name, name.replace(".json", "_config.json")):
            if model.read("models/" + member) != observer.read(member):
                raise ValueError(f"Model or feature schema differs for {member}")
            copy_member(observer, member, engine)
    for name in ("context.json", "baseline_runner.py", "advisory_integration.py", "telemetry_client.py"):
        (engine / name).write_bytes(history.read("engine/" + name))
    shutil.copyfile(network, root / network.name)


def child_env():
    # Deliberately exclude research DB credentials and cloud configuration.
    env = {name: os.environ[name] for name in ("HOME", "LANG", "LC_ALL", "LD_LIBRARY_PATH", "TMPDIR") if name in os.environ}
    return env | {"PATH": str(Path(sys.executable).parent) + os.pathsep + os.defpath,
                  "PYTHONUNBUFFERED": "1", "OMP_NUM_THREADS": "1", "OPENBLAS_NUM_THREADS": "1"}


def run_children(root, model_journal=None, *, capture=False):
    env = child_env()
    backend = root / "backend"
    selftest = [sys.executable, "selftest.py"]
    if model_journal is not None:
        selftest.append(str(model_journal))
    with (root / "selftest.log").open("w") as output:
        subprocess.run(selftest, cwd=backend, env=env, check=True,
                       stdout=output, stderr=subprocess.STDOUT, timeout=120)
    if model_journal is not None:
        return
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    url = f"http://127.0.0.1:{port}"
    opener = build_opener(ProxyHandler({}))
    with (root / "advisory.log").open("w") as service_log:
        server = subprocess.Popen(
            [sys.executable, "-m", "uvicorn", "service:create_app", "--factory", "--host", "127.0.0.1",
             "--port", str(port), "--no-access-log"],
            cwd=backend, env=env, stdout=service_log, stderr=subprocess.STDOUT,
        )
        try:
            for _ in range(120):
                if server.poll() is not None:
                    raise RuntimeError("Frozen advisory process exited. See advisory.log")
                try:
                    with opener.open(url + "/health", timeout=1) as response:
                        health = json.load(response)
                    if health["status"] == "ok" and health["environment"] == "simulation_only":
                        break
                except URLError:
                    time.sleep(.25)
            else:
                raise RuntimeError("Frozen advisory service did not become ready")
            with (root / "runner.log").open("w") as output:
                entry = Path(__file__).with_name("capture_73b.py") if capture else root / "engine/baseline_runner.py"
                runner = subprocess.Popen(
                    [sys.executable, "-u", str(entry), str(root), NAME],
                    cwd=root, env=env | {"BUS73B_API_URL": url}, stdout=output,
                    stderr=subprocess.STDOUT, start_new_session=not capture,
                )
                try:
                    status = runner.wait(timeout=3600)
                except BaseException:
                    if capture:
                        runner.kill()
                    else:
                        os.killpg(runner.pid, signal.SIGKILL)
                    runner.wait()
                    raise
                if status != 0:
                    raise RuntimeError(f"Scientific runner exited {status}. See runner.log")
        finally:
            server.terminate()
            try:
                server.wait(timeout=15)
            except subprocess.TimeoutExpired:
                server.kill()
                server.wait()


def compare(root, baseline, archive):
    import io
    import pandas as pd

    run = root / "baseline_runs_v1" / NAME
    validation = json.loads((run / "validation.json").read_text())
    reference_validation = read_json(archive, "run/validation.json")
    manifest = json.loads((run / "manifest.json").read_text())
    reference_manifest = read_json(baseline, "run/manifest.json")
    report = {
        "manifestDifferences": sorted(key for key in manifest.keys() | reference_manifest.keys()
                                      if key not in {"run_id", "sumo_config"} and manifest.get(key) != reference_manifest.get(key)),
        "validationDifferences": sorted(key for key in validation.keys() | reference_validation.keys()
                                        if key != "run_id" and validation.get(key) != reference_validation.get(key)),
        "validation": validation,
        "comparisons": {},
    }
    comparisons = {
        "passengers.csv": (baseline, ["passenger_id"]),
        "stop_events.csv": (baseline, ["trip_key", "stop_index"]),
        "passenger_services.csv": (archive, ["trip_key", "stop_index"]),
        "telemetry.csv": (archive, ["time_s", "physical_bus", "trip_key"]),
    }
    for name, (reference, keys) in comparisons.items():
        expected = pd.read_csv(io.BytesIO(reference.read("run/" + name)), float_precision="round_trip")
        actual = pd.read_csv(run / name, float_precision="round_trip")
        report["comparisons"][name] = compare_rows(expected, actual, keys)
    for name in ("live_predictions.jsonl", "api_eta_journal.jsonl"):
        expected = pd.json_normalize([json.loads(line) for line in archive.read("run/" + name).splitlines()])
        actual = pd.json_normalize([json.loads(line) for line in (run / name).read_bytes().splitlines()])
        eta = {"pred_next_s", "pred_terminal_s", "pred_terminal_arrival_s", "next_eta_s",
               "terminal_eta_s", "next_arrival_s", "terminal_arrival_s"}
        report["comparisons"][name] = compare_rows(
            expected, actual, ["trip_key", "physical_bus", "segment_index", "clock"],
            ignored=("inference_ms", "http_latency_ms"), approximate=eta, atol=1e-4, rtol=1e-6,
        )
    report["scientificParity"] = (validation["passed"] and not report["manifestDifferences"]
                                  and not report["validationDifferences"]
                                  and all(row["passed"] for row in report["comparisons"].values()))
    return report


def compare_rows(expected, actual, keys, *, ignored=(), approximate=(), atol=0, rtol=0):
    import pandas as pd

    result = {"referenceRows": len(expected), "actualRows": len(actual), "passed": False}
    expected = expected.drop(columns=["run_id", *ignored], errors="ignore")
    actual = actual.drop(columns=["run_id", *ignored], errors="ignore")
    if set(expected.columns) != set(actual.columns) or not set(keys) <= set(actual.columns):
        result["difference"] = "Column schema differs"
        return result
    if expected.duplicated(keys).any() or actual.duplicated(keys).any():
        result["difference"] = "Non-unique row identities"
        return result
    expected = expected.sort_values(keys).reset_index(drop=True)
    actual = actual[expected.columns].sort_values(keys).reset_index(drop=True)
    numeric = [column for column in expected if column in approximate]
    exact = [column for column in expected if column not in approximate]
    try:
        pd.testing.assert_frame_equal(expected[exact], actual[exact], check_dtype=False, check_exact=True)
        result["maxAbsoluteError"] = {}
        for column in numeric:
            difference = (expected[column] - actual[column]).abs()
            if difference.notna().any():
                result["maxAbsoluteError"][column] = float(difference.max())
        pd.testing.assert_frame_equal(expected[numeric], actual[numeric], check_dtype=False,
                                      check_exact=False, atol=atol, rtol=rtol)
        result["passed"] = True
    except AssertionError as error:
        result["difference"] = str(error)[:1500]
    return result


def reproduce(source, output, model_only, *, capture=False):
    pins = MODEL_PINS if model_only else MODEL_PINS | SCIENTIFIC_PINS
    for package, expected in pins.items():
        if version(package) != expected:
            raise ValueError(f"Expected {package}=={expected}, found {version(package)}")
    names = ("73A",) if model_only else tuple(ARTIFACTS)
    network = source / "roads_targeted.net.xml"
    with ExitStack() as stack:
        bundles = {}
        for label in names:
            path = source / (label + "-" + ARTIFACTS[label][:16] + ".zip")
            if digest(path) != ARTIFACTS[label]:
                raise ValueError(f"Input digest differs for {label}")
            bundles[label] = stack.enter_context(ZipFile(path))
        if not model_only and digest(network) != NETWORK_SHA:
            raise ValueError("Road network digest differs")
        output.mkdir()
        if model_only:
            unpack(bundles["73A"], output / "backend")
            path = source / ("predictions_73A-" + MODEL_JOURNAL_SHA[:16] + ".zip")
            if digest(path) != MODEL_JOURNAL_SHA:
                raise ValueError("Frozen model journal digest differs")
            with ZipFile(path) as bundle:
                copy_member(bundle, "live_predictions.jsonl", output)
            run_children(output, output / "live_predictions.jsonl")
            return json.loads((output / "backend/test_report.json").read_text())
        else:
            stage(output, bundles, network)
        run_children(output, capture=capture)
        result = compare(output, bundles["baseline_52011"], bundles["73B"])
        result["runtimeVersions"] = {name: version(name) for name in (*pins, "pandas", "numpy", "uvicorn")}
        result["pythonVersion"] = sys.version.split()[0]
        (output / "comparison.json").write_text(json.dumps(result, indent=2) + "\n")
        return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--model-only", action="store_true")
    args = parser.parse_args()
    result = reproduce(args.source.resolve(), args.output.resolve(), args.model_only)
    print(json.dumps(result, indent=2))
    if not args.model_only and not result["scientificParity"]:
        sys.exit(1)
