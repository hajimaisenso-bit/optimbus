import json
from pathlib import Path

import pytest

from app.execution import publish_batch
from simulation.capture_73b import digest

ROOT = Path(__file__).resolve().parents[2]


def test_shared_event_checksums_and_lost_response(tmp_path):
    vector = json.loads((ROOT / "contracts/examples/event-batch.json").read_bytes())
    batch = dict(vector)
    assert digest({k: v for k, v in batch.items() if k != "batchSha256"}) == batch["batchSha256"]
    event = batch["events"][0]
    assert digest({k: v for k, v in event.items() if k != "payloadSha256"}) == event["payloadSha256"]

    submissions = []

    def send(endpoint, body):
        assert endpoint == "/event-batches"
        submissions.append(body)
        if len(submissions) == 1:
            raise TimeoutError("Response was lost")
        receipt = json.loads(body)
        receipt["ackThroughSequence"] = receipt["lastSequence"]
        return json.dumps(receipt).encode()

    with pytest.raises(TimeoutError):
        publish_batch(tmp_path, batch, [event], 0, send)
    assert (tmp_path / "pending-batch.json").is_file()
    assert not (tmp_path / "ack.json").exists()
    assert publish_batch(tmp_path, batch, [], 0, send) == 1
    assert submissions[0] == submissions[1]
    assert not (tmp_path / "pending-batch.json").exists()


def test_journal_read_during_initialization(tmp_path):
    import sqlite3
    from app.execution import next_events

    connection = sqlite3.connect(tmp_path / "journal.sqlite3")
    try:
        connection.execute("CREATE TABLE progress(sim_time_ms INTEGER NOT NULL)")
        assert next_events(tmp_path, 0) == (None, [])
    finally:
        connection.close()


def test_recovery_requires_proven_process_termination(tmp_path, monkeypatch):
    from app import execution

    record = {"runId": "run", "attemptId": "attempt"}
    status = execution.status_body(4, "RUNNING", 42000, False, execution.utc_now())
    execution.write_atomic(tmp_path / "status.json", status)
    execution.write_atomic(tmp_path / "worker-identity.json", {"bootId": "test", "processGroup": 42})
    sent = []

    def send(base, key, token, endpoint, payload):
        assert endpoint.endswith("/status")
        message = json.loads(payload)
        sent.append(message)
        return json.dumps({"acceptedStatusSequence": message["statusSequence"]}).encode()

    monkeypatch.setattr(execution, "spring_request", send)
    monkeypatch.setattr(execution, "group_is_alive", lambda _: True)
    execution.recover(tmp_path, record, "http://127.0.0.1", "key", "token")
    assert sent == []
    monkeypatch.setattr(execution, "group_is_alive", lambda _: False)
    execution.recover(tmp_path, record, "http://127.0.0.1", "key", "token")
    assert sent[0] == status
    assert sent[1]["statusSequence"] == 5
    assert sent[1]["processTerminated"]
    assert sent[1]["failureCode"] == "SUPERVISOR_INTERRUPTED"


def test_process_group_fence_checks_an_actual_child():
    import subprocess
    import sys
    from app.execution import boot_id, group_is_alive

    process = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(5)"], start_new_session=True)
    identity = {"bootId": boot_id(), "processGroup": process.pid}
    try:
        assert group_is_alive(identity)
    finally:
        process.terminate()
        process.wait(timeout=5)
    assert not group_is_alive(identity)
