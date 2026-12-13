# Pilot runtime qualification

The probe runs the recovered pilot directly through SUMO and observes the process with TraCI. It checks the archive, member and road-network hashes and stages the original configuration layout in a temporary directory. It leaves the evidence files intact.

Use a separate environment for the pinned runtime:

```bash
python3 -m venv /tmp/casatransit-sumo-runtime
/tmp/casatransit-sumo-runtime/bin/pip install -r engine/requirements-sumo.txt
/tmp/casatransit-sumo-runtime/bin/python engine/simulation/probe_pilot.py \
  engine/artifacts/research-source/pilot-0d0238338b170003.zip \
  engine/artifacts/research-source/roads_targeted.net.xml \
  --sumo /tmp/casatransit-sumo-runtime/bin/sumo --seconds 120
```

The JSON report contains speed in m/s, WGS84 position, native stop identifiers and actual native-stop departure time on the simulation clock. Native stops can include dwell and rotation boundaries. Associate them with exact trip executions and service occurrences before using them in the operator inspector.

The recovered configuration specifies seed 51002, a one-second step and an end at 8,340 seconds. The separate 73B validation report ends at 10,800 seconds and its observation file ends at 5,525 seconds. This probe runs the recovered configuration and establishes executable inputs and readable observations.

## Verify clock and occurrence mappings

From the repository root, run:

```bash
PYTHONPATH=engine python3 -m simulation.qualify_pilot \
  engine/artifacts/research-source/pilot-0d0238338b170003.zip \
  engine/artifacts/research-source/roads_targeted.net.xml \
  engine/artifacts/research-source/73B-8e9caa1c9980075b.zip \
  engine/artifacts/casablanca-historical-filtered-v1.zip
```

Pass `--sumo /tmp/casatransit-sumo-runtime/bin/sumo` to run the native configuration through its full horizon, or pass `--native-stops` with its previously captured stop-output XML. Check the report for missing or ambiguous stops before approving a release. See [the evidence runbook](../evidence/README.md) for the recorded checks and differences.

Spring reserves the run, attempt, slot and pending start command in a single transaction for an explicitly reviewed pilot release. No release is seeded. Engine dispatch and receipt of real observations belong to O01.

## Reproduce the archived scientific run

From the repository root, create an isolated Python 3.14 environment. Stage the verified 73A, 73B, pilot, fixed engine, observer and seed-52011 baseline ZIPs alongside `roads_targeted.net.xml` in `engine/artifacts/research-source/`. The full hashes are pinned in `reproduce_73b.py`. The independent model check also requires the verified `predictions_73A` ZIP.

```bash
python3.14 -m venv /tmp/casatransit-scientific
/tmp/casatransit-scientific/bin/pip install -r engine/requirements-scientific.txt
PYTHONPATH=engine /tmp/casatransit-scientific/bin/python -m simulation.reproduce_73b \
  engine/artifacts/research-source engine/artifacts/local-73b-52011
PYTHONPATH=engine /tmp/casatransit-scientific/bin/python -m simulation.reproduce_73b \
  engine/artifacts/research-source engine/artifacts/local-73a-parity --model-only
```

Each output directory must be new. The script stages and runs the checksum-pinned patched `baseline_runner.py`, fixed-engine modules and frozen advisory service. The service binds to an ephemeral loopback port. The script invokes neither Colab packaging nor MongoDB. Logs and generated evidence stay in the output directory. `comparison.json` records the scientific comparison and a nonzero exit signals a discrepancy. Stop, passenger and telemetry records use exact identity and field comparisons. Only advisory prediction values use the frozen self-test tolerances of 1e-4 seconds absolute and 1e-6 relative. Execution IDs, installation paths and wall-clock durations are excluded where applicable. The model-only command reruns the original self-test against its own archived journal.

## Run the approved local pilot through Spring

Start the application databases from `infra/compose.yaml` and configure Spring as shown in the repository README. Application telemetry uses `casatransit_app` on loopback MongoDB port 37017. Keep the research database on its existing separate endpoint. Set the private variables listed in `infra/.env.example`, including three independent secrets of at least 32 characters and a stable attempt-token key. Enable local release publication explicitly.

Run FastAPI with the scientific virtual environment from `engine/`:

```bash
/tmp/casatransit-scientific/bin/python -m uvicorn app.main:app --host 127.0.0.1 --port 8187
```

Use one Uvicorn process. The engine verifies the Spring manifest digest and the staged ZIP and network hashes, then starts a supervised process group in an attempt-specific directory. Each directory retains the command receipt, scientific results, SQLite journal, latest committed acknowledgement and status. SQLite caps the event journal at 64 MiB. Files retain partial evidence when a worker fails. Local runs use FAST execution with the original fixed scenario.

Grant `RUN_RELEASE` to the explicitly authorized staff account through its local role. Publication requires a signed-in session and CSRF token. Call `POST /api/v1/staff/runs/releases/73b` with the imported historical `planVersionId`. Spring verifies the pinned feed and exact trip, direction and stop ordering before writing an immutable release and an approval audit entry. Then use `POST /api/v1/staff/runs` with that plan and scenario ID, purpose `EXPERIMENTAL`, date `2026-05-11`, seed `52011`, horizon `10800000`, `fixed` policy, `FAST` pace and a stable `Idempotency-Key`. Spring reserves and dispatches the run.

The private command receipt marks acceptance. Spring records the start as applied only after the worker observes the first TraCI tick. A drained run that passes the scientific comparison reports `FINALIZING` with confirmed process termination. Archive finalization and restart reconciliation are O04. Frozen advisory output stays in the scientific attempt evidence. Operator estimates require P01 qualification.
