"""Private start receipts, process supervision and ordered delivery to Spring."""
from contextlib import closing
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import secrets
import signal
import sqlite3
import subprocess
import sys
import threading
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import build_opener, HTTPRedirectHandler, ProxyHandler, Request
from uuid import UUID

from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, ConfigDict, Field

router = APIRouter(prefix="/internal/v1/runs")
lock = threading.Lock()
workers = {}
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


opener = build_opener(ProxyHandler({}), NoRedirect())
ENGINE_ROOT = Path(__file__).resolve().parents[1]
PROFILE = ENGINE_ROOT.parent / "contracts/pilot-73b-profile.json"


class Artifact(BaseModel):
    model_config = ConfigDict(extra="forbid")
    artifactId: UUID
    sha256: str = Field(pattern=r"^[a-f0-9]{64}$")
    sizeBytes: int = Field(ge=1, le=262144)


class Command(BaseModel):
    model_config = ConfigDict(extra="forbid")
    commandId: UUID
    manifest: Artifact
    inputSha256: str = Field(pattern=r"^[a-f0-9]{64}$")


def utc_now():
    return datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def write_atomic(path, value):
    temporary = path.with_suffix(".tmp")
    with temporary.open("w", encoding="utf-8") as stream:
        json.dump(value, stream, allow_nan=False)
        stream.flush()
        os.fsync(stream.fileno())
    temporary.replace(path)
    directory = os.open(path.parent, os.O_RDONLY)
    try:
        os.fsync(directory)
    finally:
        os.close(directory)


def authenticate(authorization, attempt_token):
    key = os.environ.get("APP_SIMULATION_ENGINE_KEY", "")
    if len(key) < 32 or not secrets.compare_digest(("Bearer " + key).encode(), authorization.encode()):
        raise HTTPException(401, "Private service authentication required")
    if not 32 <= len(attempt_token) <= 128:
        raise HTTPException(403, "Execution token rejected")
    return hashlib.sha256(attempt_token.encode()).hexdigest()


def configuration():
    source = os.environ.get("APP_SIMULATION_RESEARCH_SOURCE")
    work = os.environ.get("APP_SIMULATION_WORK_ROOT")
    spring = os.environ.get("APP_SIMULATION_SPRING_URL", "")
    callback_key = os.environ.get("APP_SIMULATION_INGESTION_KEY", "")
    address = urlsplit(spring)
    if (not source or not work or len(callback_key) < 32 or address.scheme != "http"
            or address.hostname != "127.0.0.1" or not address.port or address.path
            or address.username or address.password or address.query or address.fragment):
        raise HTTPException(503, "Local scientific engine is not configured")
    return Path(source).resolve(), Path(work).resolve(), spring, callback_key


def spring_request(base, key, token, path, body=None):
    headers = {"Authorization": "Bearer " + key, "X-Execution-Token": token}
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = Request(base + path, data=body, headers=headers)
    # No redirects or proxy policy can send a private credential to a different host.
    with opener.open(request, timeout=10) as response:
        if response.geturl() != request.full_url:
            raise ValueError("Unexpected private response URL")
        contents = response.read(262145)
    if len(contents) > 262144:
        raise ValueError("Oversized private response")
    return contents


def read_record(directory, token_digest):
    path = directory / "execution.json"
    if not path.is_file():
        raise HTTPException(404, "Unknown execution attempt")
    record = json.loads(path.read_text())
    if not secrets.compare_digest(record["tokenDigest"], token_digest):
        raise HTTPException(403, "Execution token rejected")
    return record


@router.post("/{run_id}/attempts/{attempt_id}/start", status_code=202)
def start(run_id: UUID, attempt_id: UUID, command: Command,
          authorization: str = Header(default=""), x_execution_token: str = Header(default="")):
    token_digest = authenticate(authorization, x_execution_token)
    source, work, spring, key = configuration()
    if command.manifest.artifactId != run_id or command.manifest.sha256 != command.inputSha256:
        raise HTTPException(422, "Manifest references disagree")
    directory = work / str(run_id) / str(attempt_id)
    payload = command.model_dump(mode="json")
    with lock:
        if (directory / "execution.json").exists():
            existing = read_record(directory, token_digest)
            if existing["command"] != payload:
                raise HTTPException(409, "Execution already received a different command")
            if directory not in workers and (directory / "worker-identity.json").is_file():
                recovery = threading.Thread(target=recover, args=(directory, existing, spring, key, x_execution_token),
                                            daemon=True, name=f"recover-{attempt_id}")
                workers[directory] = recovery
                recovery.start()
            return {"commandId": command.commandId, "receiptState": "ALREADY_ACCEPTED",
                    "receivedAtUtc": existing["receivedAtUtc"]}

        try:
            content = spring_request(spring, key, x_execution_token, f"/internal/v1/artifacts/{run_id}")
        except HTTPError as error:
            raise HTTPException(403 if error.code in (401, 403) else 503, "Execution manifest unavailable") from error
        except (URLError, TimeoutError, ValueError) as error:
            raise HTTPException(503, "Execution manifest unavailable") from error
        if len(content) != command.manifest.sizeBytes or hashlib.sha256(content).hexdigest() != command.inputSha256:
            raise HTTPException(422, "Execution manifest integrity check failed")
        manifest = json.loads(content)
        expected = json.loads(PROFILE.read_text())
        if manifest.get("profile") != expected or set(manifest.get("patternBindings", {})) != set(expected["trips"]):
            raise HTTPException(422, "Execution profile differs from the approved local pilot")
        if any(not (source / (label + "-" + sha[:16] + ".zip")).is_file()
               for label, sha in expected["artifacts"].items()) or not (source / "roads_targeted.net.xml").is_file():
            raise HTTPException(503, "Verified scientific artifacts must be staged on the engine")
        directory.mkdir(parents=True, mode=0o700, exist_ok=True)
        received = utc_now()
        record = {"runId": str(run_id), "attemptId": str(attempt_id), "receivedAtUtc": received,
                  "command": payload, "tokenDigest": token_digest, "manifest": manifest}
        write_atomic(directory / "execution.json", record)
        worker = threading.Thread(target=supervise, args=(source, directory, record, spring, key, x_execution_token),
                                  daemon=True, name=f"73B-{attempt_id}")
        workers[directory] = worker
        worker.start()
    return {"commandId": command.commandId, "receiptState": "ACCEPTED", "receivedAtUtc": received}


@router.get("/{run_id}/attempts/{attempt_id}")
def status(run_id: UUID, attempt_id: UUID, authorization: str = Header(default=""),
           x_execution_token: str = Header(default="")):
    token_digest = authenticate(authorization, x_execution_token)
    _, work, _, _ = configuration()
    directory = work / str(run_id) / str(attempt_id)
    record = read_record(directory, token_digest)
    if (directory / "status.json").exists():
        return json.loads((directory / "status.json").read_text())
    return status_body(1, "INITIALIZING", None, False, record["receivedAtUtc"])


def status_body(sequence, state, clock, terminated, heartbeat, outcome=None, failure=None):
    return {"statusSequence": sequence, "state": state, "simTimeMs": clock,
            "processTerminated": terminated, "heartbeatAtUtc": heartbeat, "commandOutcome": outcome, "failureCode": failure}


def next_events(directory, after):
    spool = directory / "journal.sqlite3"
    if not spool.exists():
        return None, []
    with closing(sqlite3.connect(spool.as_uri() + "?mode=ro", uri=True, timeout=5)) as connection:
        initialized = connection.execute("SELECT 1 FROM sqlite_master WHERE name='progress'").fetchone()
        if not initialized:
            return None, []
        progress = connection.execute("SELECT sim_time_ms FROM progress").fetchone()
        if progress is None:
            return None, []
        clock = progress[0]
        rows = connection.execute("SELECT body FROM events WHERE seq>? ORDER BY seq LIMIT 200", (after,)).fetchall()
    return clock, [json.loads(row[0]) for row in rows]


def publish_batch(directory, record, events, after, sender):
    import rfc8785

    path = directory / "pending-batch.json"
    if path.is_file():
        batch = json.loads(path.read_text())
    elif events:
        batch = {"schemaVersion": 1, "runId": record["runId"], "attemptId": record["attemptId"],
                 "firstSequence": events[0]["sequence"], "lastSequence": events[-1]["sequence"], "events": events}
        batch["batchSha256"] = hashlib.sha256(rfc8785.dumps(batch)).hexdigest()
        write_atomic(path, batch)
    else:
        return after
    ack = json.loads(sender("/event-batches", rfc8785.dumps(batch)))
    if (any(batch[field] != ack.get(field) for field in
            ("runId", "attemptId", "batchSha256", "firstSequence", "lastSequence"))
            or ack["ackThroughSequence"] < batch["lastSequence"]):
        raise ValueError("Batch receipt does not acknowledge the submitted events")
    write_atomic(directory / "ack.json", {"ackThroughSequence": batch["lastSequence"]})
    path.unlink()
    return batch["lastSequence"]


def terminate_group(process):
    if process is None:
        return
    try:
        os.killpg(process.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    process.wait(timeout=10)


def boot_id():
    return Path("/proc/sys/kernel/random/boot_id").read_text().strip()


def group_is_alive(identity):
    if identity["bootId"] != boot_id():
        return False
    group = identity["processGroup"]
    try:
        os.killpg(group, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True


def seal_archive(directory):
    from simulation.finalize_73b import seal

    try:
        seal(directory)
    except Exception as error:
        (directory / "archive-error.log").write_text(str(error))


def recover(directory, record, spring, key, token):
    prefix = f"/internal/v1/runs/{record['runId']}/attempts/{record['attemptId']}"

    def send_status(value):
        payload = json.dumps(value).encode()
        receipt = json.loads(spring_request(spring, key, token, prefix + "/status", payload))
        if receipt.get("acceptedStatusSequence") != value["statusSequence"]:
            raise ValueError("Invalid recovery receipt")

    try:
        identity = json.loads((directory / "worker-identity.json").read_text())
        if group_is_alive(identity):
            return
        path = directory / "status.json"
        previous = json.loads(path.read_text()) if path.is_file() else None
        if previous:
            if previous["state"] == "FINALIZING" and not (directory / "final-manifest.json").is_file():
                seal_archive(directory)
            send_status(previous)
            if previous["processTerminated"]:
                return
        failed = status_body(previous["statusSequence"] + 1 if previous else 1, "FAILED",
                             previous["simTimeMs"] if previous else None, True, utc_now(),
                             failure="SUPERVISOR_INTERRUPTED")
        write_atomic(path, failed)
        send_status(failed)
    except (OSError, ValueError) as error:
        (directory / "recovery-error.log").write_text(type(error).__name__ + ": " + str(error))
    finally:
        with lock:
            workers.pop(directory, None)


def supervise(source, directory, record, spring, key, token):
    def send(endpoint, body):
        prefix = f"/internal/v1/runs/{record['runId']}/attempts/{record['attemptId']}"
        return spring_request(spring, key, token, prefix + endpoint, body)

    def notify(state, clock, terminated, outcome=None, failure_code=None):
        nonlocal sequence, pending_status
        if pending_status is None:
            pending_status = status_body(sequence, state, clock, terminated, utc_now(), outcome, failure_code)
            write_atomic(directory / "status.json", pending_status)
            if state == "FINALIZING":
                seal_archive(directory)
        reply = json.loads(send("/status", json.dumps(pending_status).encode()))
        if reply.get("acceptedStatusSequence") != sequence:
            raise ValueError("Invalid worker status receipt")
        sent = pending_status
        sequence += 1
        pending_status = None
        return sent

    process = None
    sequence = 1
    pending_status = None
    clock = None
    failure = "WORKER_FAILED"
    applied = False
    after = 0
    command_id = record["command"]["commandId"]
    try:
        from simulation.reproduce_73b import child_env

        env = child_env() | {"PYTHONPATH": str(ENGINE_ROOT)}
        with (directory / "worker.log").open("w") as output:
            process = subprocess.Popen([sys.executable, "-m", "simulation.worker", str(source), str(directory)],
                                       cwd=ENGINE_ROOT, env=env, stdout=output, stderr=subprocess.STDOUT,
                                       start_new_session=True)
        startup_deadline = time.monotonic() + 180
        run_deadline = time.monotonic() + 3900
        next_status = 0
        delivery_deadline = None
        while time.monotonic() < run_deadline:
            done = process.poll() is not None
            if done and delivery_deadline is None:
                terminate_group(process)
                delivery_deadline = time.monotonic() + 120
            clock, events = next_events(directory, after)
            running = clock is not None and clock > 0
            if not running and (done or time.monotonic() > startup_deadline):
                failure = "WORKER_START_FAILED"
                break
            if done and time.monotonic() > delivery_deadline:
                failure = "TELEMETRY_DRAIN_TIMEOUT"
                break
            try:
                if pending_status or time.monotonic() >= next_status or (running and not applied):
                    outcome = {"commandId": command_id, "applicationState": "APPLIED",
                               "reason": "SUMO first tick observed"} if running and not applied else None
                    sent = notify("RUNNING" if running else "INITIALIZING", clock, False, outcome)
                    applied |= sent["commandOutcome"] is not None
                    next_status = time.monotonic() + 5
                if applied and (events or (directory / "pending-batch.json").exists()):
                    after = publish_batch(directory, record, events, after, send)
                    continue
                if done:
                    if process.returncode != 0:
                        failure = "SCIENTIFIC_PARITY_FAILED" if process.returncode == 2 else "WORKER_INTERRUPTED"
                        break
                    if applied:
                        notify("FINALIZING", clock, True)
                        return
            except HTTPError as error:
                if 400 <= error.code < 500 and error.code not in (408, 429):
                    failure = "DELIVERY_REJECTED"
                    break
            except (URLError, TimeoutError):
                pass
            time.sleep(.25)
        else:
            failure = "WORKER_TIMEOUT"
    except Exception as error:
        (directory / "supervisor-error.log").write_text(type(error).__name__ + ": " + str(error))
    finally:
        terminate_group(process)
        with lock:
            workers.pop(directory, None)

    # Retry any in-flight status unchanged before recording termination.
    outcome = None if applied else {"commandId": command_id, "applicationState": "REJECTED", "reason": failure}
    for _ in range(120):
        try:
            if pending_status:
                notify("FAILED", clock, True, outcome, failure)
            notify("FAILED", clock, True, outcome, failure)
            return
        except (HTTPError, URLError, TimeoutError, ValueError):
            time.sleep(.5)
