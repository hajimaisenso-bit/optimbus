# CasaTransit — Technical architecture

**Version:** 0.1 · **Date:** 2026-12-06 · **Status:** proposed implementation baseline, subject to review

**Context:** academic simulation-based transportation management platform for Casablanca bus services, inspired by CasaBus; not an authorized operator deployment. This document is the engineering handoff from the functional and domain designs. No production software is implemented by this document.

## 1. Inputs, scope and architectural decisions

Read together with the existing `transport-functional-specification-v0.2.md` (AUTH–PUB and BR-01–16), `transport-use-case-specification-v0.1.md` (UC-01–13, SF-01–05), `transport-domain-model-v0.1.md`, `transport-open-source-reference-v0.1.md`, `transport-ui-ux-specification-v0.1.md` and `casatransit-ui-art-direction-v0.2.md`. These local source documents and the 73A/B/C Python source were inspected. Art direction remains open to refinement; functional screen responsibilities remain. The documents are not modified. No new public journey-planning, driver or physical command features are authorized.

| ADR | Decision | Why / alternatives |
|---|---|---|
| ADR-01 | One Spring Boot modular monolith; one Angular app; one privately reachable Python companion | Explicit user choice. Domain boundaries are packages, not network boundaries. |
| ADR-02 | Pragmatic ports/adapters; Spring Modulith verification | Separate business rules from external systems without a framework in every class. Start with one Maven module. |
| ADR-03 | PostgreSQL for transactional state; MongoDB for telemetry/evidence/GridFS | Preserve existing research assets, avoid two authorities for the same record. |
| ADR-04 | Private HTTP/JSON between Java and Python; HTTP batches from engine to Java | Easy local debugging, versioning, retries; no broker initially. |
| ADR-05 | Persist jobs in PostgreSQL; Python supervises local subprocesses; single active SUMO run | Prevent request blocking and cross-run leakage; one active run is a proposed default, not a confirmed operator rule. |
| ADR-06 | Durable per-run spool, idempotent ingestion, explicit archival reconciliation | No distributed transaction or exactly-once transport assumption. |
| ADR-07 | REST snapshots plus STOMP WebSocket updates, single-instance in-process broker | Live UI is disposable projection, not durable event log; snapshot repair after disconnect. |
| ADR-08 | Spring Security server-side sessions with staff identity in SQL, same-origin frontend | Simpler initial deployment than Keycloak. Reconsider OIDC if SSO or organization policy requires it. No custom JWT scheme. |
| ADR-09 | Fixed dispatch operational default, ETA advisory; CP-SAT planning and experimental terminal regulation | Preserve 72B policy and evidence. No real bus commands, intermediate holding disabled. |
| ADR-10 | MapLibre, Angular CDK/Tailwind/Lucide, ECharts + specialized SVG | One chart library initially; use D3 only if a specific implementation warrants it. Styling remains open. |
| ADR-11 | Docker Compose, single host, persistent volumes, no gateway/Eureka/Kafka/RabbitMQ/Redis/Kubernetes | Pilot-size workload, local development. Scale only after measured bottleneck. |
| ADR-12 | Preserve verified model/runtime versions initially; pin application dependency versions after compatibility spike | No unnecessary retraining or rewriting of scientific code. |

**Status:** ADR-01 and scope/policy boundaries reflect prior decisions; implementation details in ADR-02–08, 10–12 are proposed defaults to review. No arbitrary schedule generator or supported general-purpose optimizer is assumed to exist. Proposed default one organization, staff French, passenger French/Arabic RTL and anonymous public access/local favorites remain provisional as specified earlier.

## 2. Component and deployment architecture

```mermaid
flowchart TB
  B[Browser staff or passenger] -->|Same origin HTTPS| UI[Angular assets / reverse proxy]
  UI -->|REST and STOMP WebSocket| APP[Spring Boot modular monolith]
  APP -->|SQL| PG[(PostgreSQL)]
  APP -->|Mongo driver / GridFS| MG[(MongoDB application DB)]
  APP -->|Private HTTP job commands / artifact reads| PY[FastAPI engine supervisor]
  PY -->|Private HTTP batch upload| APP
  PY -->|spawn / monitor| WORK[Run or optimization worker]
  WORK -->|TraCI private local connection| SUMO[SUMO process]
  WORK --> ML[XGBoost model inference]
  WORK --> CP[OR-Tools CP-SAT]
  WORK --> SP[(Persistent engine spool)]
  PY --> SP
  MG -. explicit import .- RES[(Existing research archives)]
```

Only the frontend entrypoint is publicly reachable in deployment. Spring Boot, Python and database ports remain on the Compose private network; loopback-only mappings can be used for development. Browser never talks to Python, databases or TraCI. Reverse proxy forwards `/api`, `/ws` and static Angular assets under one origin; it is not a business API gateway. A development Angular CLI proxy serves the same URL layout. SUMO is headless; optional SUMO GUI is a local developer diagnostic, not a platform screen. Spring and Python use separate processes and health checks; Python can launch a local simulation runner and SUMO child process, or an optimization worker. They are not independently deployed business microservices.

| Runtime | Responsibility | Persistent storage |
|---|---|---|
| Angular | UI state, forms, map and charts; no authoritative business decisions | Local preferences only |
| Spring | Authentication, validation, plan lifecycle, orchestration, ingestion, API, read models | PostgreSQL, MongoDB |
| Python supervisor | Private job command endpoint, process registry, spool delivery, artifact access | Engine-owned work/spool volume |
| Simulation worker | SUMO stepping, passenger ledger, native control policy, feature collection | Run-local frozen inputs and durable journal |
| Optimization worker | CP-SAT model construction, solve, candidate/diagnostics | Job-local frozen inputs and result manifest |
| PostgreSQL | Authoritative mutable business/job/run state | Separate persistent volume |
| MongoDB | Observations and immutable artifacts | Separate persistent volume; research namespace retained |

Use health/readiness checks rather than assuming Compose start order means readiness. Resource caps (CPU, memory, file sizes, solver threads) and restart policy to be established by measurements on the development laptop. Keep secrets out of repository, logs, notebooks copied into app, and client bundle. Default local data are not real passenger records.

## 3. Technology selection and compatibility gate

| Layer | Proposed choice | Gate |
|---|---|---|
| Backend | Java 21 LTS, Spring Boot supported release, Maven wrapper, Spring MVC, Bean Validation, Spring Security, Actuator | Pick compatible Boot + Modulith + Hibernate + Flyway BOM; do not mix arbitrary versions. |
| Module integrity | Spring Modulith core/test, optional named interfaces | `ApplicationModules.of(...).verify()` and module tests; no cycles. |
| Persistence | Spring Data JPA, Spring Data MongoDB, Flyway including PostgreSQL support | Test exact PostgreSQL/Mongo versions, migrations from empty DB, GridFS restore. |
| Geo | WGS84 route GeoJSON initially; PostGIS only if spatial server queries justify it | Do not install an extension merely for displaying markers. Coordinate conversion parity. |
| Frontend | Supported Angular standalone release, TypeScript, RxJS, signals, reactive forms, Angular CDK, Tailwind, Lucide Angular | Match Node/TS/RxJS to Angular matrix; lockfile. |
| Maps/charts | MapLibre GL JS, Apache ECharts, custom SVG for ladders or specialized timelines | Licensed tile provider and attribution; no fake geography; chart accessibility; license audit. |
| GTFS | MobilityData Validator CLI invoked as a bounded Java child process initially, OneBusAway GTFS parser behind adapters | Test validator exit/report semantics and parser dependencies under Java 21. No external SaaS required. |
| Python | FastAPI, Pydantic, Uvicorn single supervisor worker, NumPy; existing model and simulation libraries | Reproduce frozen 73A/B environment first, then lock compatible transitive versions. |
| Scientific | XGBoost 3.4.1, OR-Tools 9.15.6755, SUMO/TraCI 1.28.0 as recorded research versions | Verify actual archived manifests and binary availability on local Linux before freezing runtime; no claim of successful installation here. |
| Testing | JUnit, Spring Boot Test, Testcontainers, pytest, Playwright | Real DB integration; engine fixtures and replay; no external tile dependence in tests. |

73A source pins FastAPI 0.128.2, Pydantic 2.13.5, httpx 0.28.1 and XGBoost 3.4.1; Uvicorn/NumPy were unpinned. Treat these as reproducibility starting point, not final dependency lock. Build a clean virtual environment/container and compare archived predictions. Use exact versions in lockfiles and image tags/digests after the compatibility spike. Do not require Colab in runtime.

## 4. Backend organization and boundaries

```text
casatransit/
  docs/                        # versioned design, ADRs, future contracts
  backend/
    pom.xml
    src/main/java/ma/casatransit/
      CasaTransitApplication.java
      identity/
      transport/
      fleet/
      scheduling/
      optimization/
      simulation/
      telemetry/
      prediction/
      operations/
      incidents/
      analytics/
      replay/
      passenger/
      orchestration/           # technical cross-module workflows / engine adapters
      shared/                  # tiny stable identifiers, clock and error primitives
    src/main/resources/db/migration/
    src/test/java/ma/casatransit/
  engine/
    pyproject.toml
    app/                       # FastAPI, contracts, supervisor, delivery
    simulation/                # verified runner adapter, TraCI, passenger model
    prediction/                # 73A model service and causal observer
    optimization/              # planning and experimental regulation
    evidence/                  # manifest/hash utilities and import tooling
    tests/
  frontend/
    src/app/core/
    src/app/shared/
    src/app/features/
    src/app/public/
  infra/                       # Compose, Dockerfiles, proxy, environment example
  scripts/                     # local import/recovery/bootstrap commands
```

A domain module exposes stable public Java interfaces, DTOs and relevant events at package root (or named interfaces). Internal package example: `scheduling/internal/domain`, `internal/application`, `internal/persistence`, `internal/web`. Keep ordinary CRUD simple; use explicit domain policies for nontrivial scheduling, optimization and run lifecycle. No direct access to another module's repositories or JPA entity graph. IDs and immutable DTOs cross boundaries. Controllers translate HTTP and validate inputs; application services authorize/orchestrate transactions; domain policies implement invariants; persistence maps to DB. No Python client in domain objects. No shared global repository or giant generic `BaseService`. Avoid unnecessary DTO/entity duplication for trivial internal operations.

```mermaid
flowchart LR
  WEB[HTTP controller / message handler] --> USE[Application use case]
  USE --> DOMAIN[Domain invariants]
  USE --> PORT[Repository / external port]
  ADAPT[Persistence or engine adapter] -. implements .-> PORT
  ADAPT --> INFRA[(Database or private API)]
```

### 4.1 Dependency rules and ownership

Arrow means compile-time dependency on public API, not data-flow direction. A module can query lower-level modules; multi-module use cases are orchestrated above them. `shared` omitted from graph, no module-specific service in shared. Exposed APIs may contain DTOs such as RunReference or PublishedPlanSnapshot. Keep low-level observation ingestion and prediction ingestion independent; the technical coordinator routes related records to both.

| Module | Owns | May depend on |
|---|---|---|
| identity | staff accounts, roles, permissions | shared |
| transport | network versions, import, line/stop/pattern | shared |
| fleet | vehicle inventory and availability | shared |
| scheduling | service plan versions, trips, blocks, assignments, approvals/publication | transport, fleet, identity |
| optimization | problem/job/candidate/solver status, recommendation review | scheduling, identity |
| simulation | scenario versions, run lifecycle, immutable input references, validation status | scheduling, identity |
| telemetry | normalized observations, stop/passenger events, latest observation projection | simulation |
| prediction | estimate qualification, model refs and ETA provenance | simulation, transport |
| operations | execution read model, headway and alert evaluation, regulation decision record | simulation, scheduling, telemetry, prediction, optimization |
| incidents | incident lifecycle and public alert publication | operations, identity |
| analytics | KPI read models and evidence comparison | simulation, scheduling, telemetry, prediction, operations |
| replay | archive playback/read-only snapshots | simulation, telemetry, prediction, scheduling, incidents |
| passenger | sanitized public information projection | transport, scheduling, operations, prediction, incidents |
| orchestration | job dispatch, ingestion coordination, finalization and reconciliation, endpoint composition | public APIs of above modules |

`simulation` does not depend on telemetry; orchestration checks persisted archive evidence and calls a simulation lifecycle method. `scheduling` does not depend on optimization; orchestration imports a validated candidate as a new draft through scheduling API. Operations generates alert evidence; incidents owns investigation lifecycle. Optimization does not depend on operations; orchestration freezes a typed regulation input when authorized. Cross-module authorization is checked server-side; a domain method that accepts an actor cannot rely on the controller alone. Use module tests to detect actual compile-time cycles, including events and named interfaces. These boundaries are proposed technical refinements, not new business modules.

## 5. Communication: REST, events and jobs

Use synchronous Java calls for bounded queries and commands requiring immediate response; application events for post-commit projections and notification. Ordinary Spring application events are not durable. For long-running work and necessary external delivery use SQL-backed durable job intent/outbox and retry workers, not in-memory-only events. Spring Modulith event registry is an option for durable cross-module event delivery; do not implement redundant outboxes for the same publication. Start with explicit job/command tables as the durable source of truth for engine actions. Keep all network calls outside open SQL transactions.

| Channel | Pattern | Examples |
|---|---|---|
| Angular -> Spring | REST JSON, request ID, pagination, optimistic revision | Save plan, validate, submit, start job, inspect result |
| Spring -> Angular | STOMP over WebSocket | Scoped run snapshot notifications, state deltas, alerts |
| Spring -> Python | Private HTTP JSON, stable job/command ID | Prepare/start, pause/resume/cancel, health, result/manifest fetch |
| Python -> Spring | Private HTTP bounded batches, durable spool/ack | Telemetry, stop/passenger events, estimates and progress |
| Java modules | Public interfaces, post-commit application events | Schedule published, run finalized, projection invalidated |

All names and message shapes here describe responsibilities; exact routes, OpenAPI schemas and WebSocket destination names are subsequent API-contract deliverables. Standardize error code, correlation ID, human-readable safe message and retryable vs non-retryable status. Use immutable request schemas with version fields and strict validation. Return `202 Accepted` with job ID for accepted long tasks; not completion. Never wait for an hours-long simulation on an HTTP response. Distinguish business lifecycle from computation status and archive completeness.

## 6. Simulation orchestration and process lifecycle

### 6.1 Create and start

Normal operational runs reference an approved published service plan. Experimental runs reference frozen scenario/candidate versions; must not update public operational context. One active simulation slot (including initializing/paused/finalizing) is reserved transactionally in SQL. One planning optimization worker may run when the slot is free initially; defer overlapping heavy tasks until measured safe. Small advisory ETA work may run in the simulation worker. Archive replay can coexist because it is read-only. Experiment runs execute sequentially; no undisclosed replacement of active service.

```mermaid
sequenceDiagram
  actor D as Dispatcher or planner
  participant J as Spring orchestration
  participant P as PostgreSQL
  participant E as Engine supervisor
  participant W as Runner and SUMO
  D->>J: Start permitted run (idempotency key)
  J->>P: Tx reserve slot and persist run plus start intent
  J-->>D: Accepted with run ID
  J->>E: Start frozen input with stable run ID and execution token
  E->>E: Persist local command receipt and manifest
  E->>W: Spawn isolated worker and SUMO
  E-->>J: Accepted / current status
  W-->>E: Ready after input checks
  E-->>J: Running status
  J->>P: Record acknowledged lifecycle transition
```

Run input snapshot: plan/network/scenario versions and hashes, service date, simulation start clock/horizon/step, seed and independent demand streams, exact fleet/block mappings, executable route files, traffic/disruption config, passenger model, engine build, model and feature schema hash, policy and solver version. Existing fixed pilot and expanded pilot are distinct presets; arbitrary imported schedules require conversion/validation first. No silent omission of unsupported patterns. Stable run IDs and per-attempt execution tokens distinguish stale workers. Java creates identity, Python retains durable manifest/receipt for that token. Duplicate start with identical payload returns existing status; same token with conflicting inputs rejected. A retry never blindly starts a second SUMO. On ambiguous process start, reconcile or mark interrupted and require explicit new run. Use private control endpoint, per-run local process group, no shell interpolation of user input. Limit archive sizes, paths and supported scenario parameters.

### 6.2 Simulation clock and controls

```mermaid
stateDiagram-v2
  [*] --> CREATED
  CREATED --> INITIALIZING
  INITIALIZING --> RUNNING
  RUNNING --> PAUSED
  PAUSED --> RUNNING
  RUNNING --> FINALIZING
  FINALIZING --> VALIDATING
  VALIDATING --> COMPLETED
  CREATED --> CANCELLED
  INITIALIZING --> FAILED
  RUNNING --> FAILED
  PAUSED --> FAILED
  FINALIZING --> FAILED
  VALIDATING --> FAILED
  RUNNING --> CANCELLED
  PAUSED --> CANCELLED
```

Cancellation can also be accepted in other nonterminal phases where safe; full state transition table in future API schema. Status changes use compare-and-set revision, monotonic engine sequence, authenticated run/token match. Record desired command vs applied acknowledgement; UI displays pending until engine confirms. Pause at safe step boundary; resume same process, not a fresh seed; cancel requests cooperative stop and eventual process-tree termination with timeout. Python worker exclusively controls TraCI. Do not allow concurrent HTTP handlers to call TraCI. Use monotonic wall clock for pacing; sim clock advances only on actual steps. In fast experimental mode no real-time pacing; paced operational mode proposed 1x with optional speed controls only after test. Speed changes change pacing, not model clock or simulation step size. Paused observations are not new measurements. No restart-from-midpoint guarantee; existing runner does not prove full checkpoint resume. If process dies, mark interrupted/failed with reason, preserve partial artifacts and allow new run with same frozen inputs. Don't call a cancelled run completed.

### 6.3 Supervisor responsibilities

FastAPI handles small validation/status/control requests and private artifact serving, not heavy computation on its event loop or request thread. Single Uvicorn supervisor process owns registry, starts worker subprocesses with process isolation, monitors process health/exit and heartbeat, dispatches cooperative commands through local IPC (bounded command file/pipe; implementation spike), and delivers spool batches separately. Worker performs SUMO stepping and causal inference or CP-SAT solving. Run-local directory contains manifest, immutable inputs, spool, logs, output and validation reports. Persistent volume survives supervisor restart; process recovery must verify exact execution identity, not just a PID (PID reuse). If unable to prove worker ownership, fail closed and terminate only known children. Supervisor startup reconciles manifests; Spring periodically polls status if callbacks fail. No automatic restart of an interrupted simulation; new run ID for deliberate rerun. Separate CPU limits for solver and simulation to protect HTTP responsiveness.

## 7. Telemetry, prediction and live delivery

### 7.1 Scientific event pipeline

```mermaid
sequenceDiagram
  participant S as SUMO
  participant W as Python worker
  participant J as Engine spool / delivery
  participant A as Spring ingestion
  participant M as MongoDB
  participant O as Operations projection
  participant U as Angular
  loop Each simulation step
    W->>S: simulationStep / subscriptions
    S-->>W: Current observations
    W->>W: Capture stop/passenger events and causal features
    opt Eligible ETA
      W->>W: Frozen model inference and guard checks
    end
    W->>J: Append sequenced journal records
  end
  loop Bounded batch delivery
    J->>A: Batch (run/token/sequence/hash)
    A->>M: Idempotent writes and durable receipt
    M-->>A: Confirm receipt
    A-->>J: Ack contiguous committed batch
    A->>O: Update latest-state and headway projection
    O-->>U: Scoped WebSocket delta
  end
```

Preserve existing observer feature extraction and exact model semantics. 73B uses local HTTP to 73A; start by preserving this integration or expose the same tested `ModelService` call in the runner with parity tests. Do not make Java recompute its 21 next-stop or 24 terminal features. Do not block every SUMO step on a Java request. A journal record is either a valid observation/event/estimate or an explicit gap/rejection/progress record. Batch transfer is asynchronous relative to the step loop; inference itself follows the validated causal decision snapshot timing. If inference raises/timeout, record unavailable and continue baseline operation. Do not introduce future information by using later results as earlier state.

### 7.2 Event envelope (illustrative, not final contract)

```json
{
  "schemaVersion": 1,
  "runId": "RUN-example",
  "executionToken": "attempt-example",
  "source": "SUMO",
  "eventId": "RUN-example:attempt-example:1242",
  "sequence": 1242,
  "kind": "VEHICLE_OBSERVATION",
  "simulationTimeS": 3600,
  "capturedAtUtc": "2026-12-06T12:00:00Z",
  "payload": {
    "vehicleInstanceId": "V-example",
    "tripExecutionId": "TE-example",
    "patternId": "L139_dir1_p7",
    "position": {"longitude": -7.5898, "latitude": 33.5731},
    "speedMps": 6.8,
    "occupancy": 76,
    "capacity": 100,
    "nextStopSequence": 9
  }
}
```

Use stable event IDs and monotonic per-attempt journal sequence, time in simulation seconds (or integer milliseconds if subsecond precision required, settle contract), UTC wall timestamps with offset, explicit units, WGS84 longitude/latitude; convert SUMO XY through verified network projection. UI displays local `Africa/Casablanca` service date/time; service time can exceed 24h, never modulo 24 before business validation. ETA freshness in simulation uses simulation clock; transport lag, connection state and heartbeats use wall clock. Freeze run clock on pause and display paused status rather than pretending a running feed. Handle null/unknown not zero. Distinguish physical inventory vehicle from run instance, planned trip from trip execution, and repeated stop occurrences from physical stop ID. Validate source, context, payload ranges, version and foreign references. Duplicate identical IDs acknowledged; conflicting payload under same ID quarantined and flagged. Earlier valid observations retained historically but do not regress latest state. Terminal events and trip identity changes invalidate old ETA.

### 7.3 Durable spool and acknowledgement

Proposed initial targets: collect at validated runner cadence; flush browser projection at up to 1 Hz in paced mode; batch transfer by count/bytes/time (start 250 records or 256 KiB or 500 ms, whichever first; measure). Critical stop/passenger/control events are never sampled away. Use append-only segments with fsync and atomic rename/manifest, monotonic sequence, checksum, and bounded disk quota; do not confuse queued in RAM with durable. A delivery worker retries with bounded exponential backoff and jitter. On Spring/Mongo outage, spool continues while quota allows. If quota exhausted or durable writes fail, pause/fail explicitly at safe boundary and mark evidence incomplete, not silently discard; display degradation. Spool bytes and lag observable. Retain unacknowledged segments across restarts. Java authenticates run/token, validates whole batch envelope, writes idempotently to collections with unique IDs, verifies persisted contents, then records durable batch receipt. Retry after partial bulk write fills missing documents; a receipt exists only when required records are confirmed. Only contiguous acknowledged sequences may be deleted per retention policy. No cross-collection transaction assumed; use idempotent writes and reconciliation, acknowledge after configured durable write concern. If receiving batch with gap, keep pending or return expected sequence for retry; bounded reordering. Quarantine malformed batch and expose error to operator; never acknowledge silently lost critical data. Backpressure does not alter sim time/seed; measure effect of pacing on scientific parity. Completed-run validation checks final expected sequence and counts, gaps, hash of immutable result manifest and research invariants. Projection failures after ack repaired from MongoDB; acknowledgement is evidence persistence, not browser delivery.

### 7.4 Angular snapshot and delta synchronization

Spring builds a thread-safe current-state projection per active run (bounded memory; invalidate/rebuild on restart). REST returns snapshot with run ID, stream epoch and projection revision. STOMP WebSocket uses authorized destination subscriptions, no browser-to-engine commands. For gap-free initialization: subscribe first and buffer deltas, fetch snapshot, discard buffered revisions <= snapshot revision, apply contiguous newer deltas; on gap, stream epoch change, unknown run, reconnect or buffer overflow re-fetch snapshot. Server may coalesce frequent position updates; sequence applies to emitted projection revisions, not raw telemetry journal sequence. Slow clients get resync signal or disconnect rather than unbounded queue. Keep alerts and command results durable via REST read model; do not rely on UI message receipt. Staff/public endpoints differ and redact sensitive fields. UI labels stale data, no extrapolation displayed as a measurement. Public feed uses selected active operational demo run only, never arbitrary experimental topic. If no active run, serve published timetable with appropriate label.

### 7.5 Prediction and bunching

Prediction module records target stop occurrence, model version/schema, input capture clock, generated clock, estimate time and source (`MODEL`, `HISTORICAL`, `SCHEDULE`, `UNAVAILABLE`), validity/failure reason; separate actual arrival. Keep existing model guard thresholds and eligible targets from 73A, not invented new thresholds. Model outputs are not a general all-stop forecast. Historical fallback needs separate validated causal implementation; 73C source provides a candidate read-only replay implementation, not a confirmed live fallback. Until validation, display labelled timetable or unavailable. Forecast headway compares fresh, compatible target arrival predictions at the same reference stop/occurrence and direction/service group; record both estimate IDs, forecast horizon and uncertainty policy. Observed headway uses actual comparable stop arrivals/departures, not geographic marker distances. Threshold policy configurable and versioned; no universally correct threshold implied. Detect gap/bunching without ML; predictions enhance advisory context only. Operations evaluates existing policy; default fixed, no_eta/predictive experimental, holding disabled. Never send physical commands. Store recommendation and explicit no-action reason separately from a command acknowledgement. Scientific coverage and error statistics have denominators and qualified comparison sets.

## 8. CP-SAT architecture: planning versus regulation

```mermaid
flowchart LR
  A[Planner: draft and objectives] --> B[Spring frozen problem snapshot]
  B --> C[Private solver job]
  C --> D[OR-Tools CP-SAT worker]
  D --> E[Solver result and candidate]
  E --> F[Spring independent feasibility validation]
  F --> G[New candidate draft]
  G --> H[Matched SUMO scenarios if requested]
  H --> I[Evidence comparison and review]
  G --> I
  I --> J[Authorized approval and publication]
```

Planning solver is a future implementation, not the already validated controller. Start with supported fixed-network, fixed travel-time and finite candidate trips/blocks; use CP-SAT for discrete selection/assignment and turnaround constraints. Expand to frequency/time variables only after the baseline reproduces known feasible work. Use integer time/units; explicitly scale objective coefficients and document objective priorities. Hard constraints (no overlap, capacity/availability feasibility, terminal compatibility, turnaround, required service constraints) cannot silently relax. Passenger waiting and unmet-demand objectives may use proxies/estimated demand, not claim simulation measured result. Candidate contains immutable input and result fingerprints, variable assignments, objective/bound/gap when defined, status, timing, version/seed/workers, and diagnostics. OPTIMAL means optimal for formulated problem only. FEASIBLE usable for independent checks; INFEASIBLE, UNKNOWN, MODEL_INVALID never presented as successful plan. Timeout/cancel with incumbent labelled accordingly; policy decides whether candidate can be retained. Limit solve time, worker count, problem size. No SQL write by solver. Spring validates independently and maps candidate into new draft, never edits published version. Manager reviews according to approved workflow; simulation optional for ordinary draft, required evidence where policy dictates. No real costs without inputs. Multiple candidate strategies compared under matched demand seeds and network/traffic contexts; changing fleet resource count is explicit.

Operational regulation is a separate problem family under same optimization module: 70A/70B/71 research, bounded current state, allowed terminal dispatch alternatives, no future labels. Fixed dispatch always default in current policy. Do not put planning solver in real-time critical step path; experimental controller stays close to SUMO runner to preserve timing and reproducibility. No new holding or automatically authorized adjustments. A solver failure cannot halt fixed service. Both planning and regulation expose diagnostics but have different authority, objective and evaluation semantics.

## 9. Persistence architecture and recovery

### 9.1 Single ownership

| Data class | Authority | Notes |
|---|---|---|
| Staff accounts/roles, network/fleet, plan versions and trips/blocks, assignments | PostgreSQL | Constraints, revision/immutable publication, referential integrity |
| Optimization/scenario/run IDs, lifecycle, approvals, incidents/public alerts, audit | PostgreSQL | Transactions, stable application IDs, status transitions |
| Observations, stop/passenger events, predictions, detailed controls, metrics evidence | MongoDB | Immutable event IDs, run/token keys, time indexes; no second run-status authority |
| Model files, frozen experiment bundles, result manifest artifacts | MongoDB GridFS + verified registry | Content hash and provenance; SQL reference when needed |
| Live map state | Disposable Java projection | Rebuild from verified history or mark unavailable |
| Engine work/spool | Engine volume | Transfer staging and local execution evidence, not canonical business storage |

No cross-database foreign key or distributed ACID transaction. Cross-store links use application-issued UUIDs/immutable external IDs and context validation. All persistent data access from Java modules via repositories; offline research import tool gets explicitly scoped credentials; runtime Python does not write application DBs directly. Keep research collections and `control_artifacts` unchanged; application uses separate namespace/credentials, verified import/mapping. Do not erase archived assets during Compose reset. Exact tables/collections/constraints/indexes in next phase. Flyway SQL migrations checked in, `ddl-auto=validate` after migration (no auto create/drop in shared environments). MongoDB schema version, idempotent index/data migration tool, no uncontrolled destructive changes. PostgreSQL uses DB constraints as backstop for uniqueness/overlap, service layer checks semantic consistency. Use optimistic revision for concurrent plan edits, transaction lock/unique active-run reservation. No lazy-loading across module boundaries.

### 9.2 Finalization protocol

```mermaid
sequenceDiagram
  participant E as Engine
  participant J as Spring orchestration
  participant M as MongoDB
  participant P as PostgreSQL
  E-->>J: Worker exit and result manifest (expected last sequence)
  J->>P: Transition FINALIZING
  J->>M: Check contiguous committed event receipts
  J->>E: Fetch immutable result archive
  J->>J: Verify SHA-256 and validation evidence
  J->>M: Store/verify content-addressed archive
  J->>P: Tx link archive and transition VALIDATING
  J->>J: Verify lifecycle and conservation / feasibility checks
  J->>P: Tx mark COMPLETED or FAILED with report
```

An engine process exit code 0 alone is insufficient. Finalization waits for acknowledged required events and verified result manifest. If archive persisted but SQL transaction fails, retry by content hash and run ID, not duplicate artifact; orphan artifacts tracked for review rather than immediately deleted. If SQL references missing archive, mark evidence unavailable/incomplete and reconcile. If Spring restarts, scan nonterminal jobs and uncompleted intents; query supervisor status; if alive, resume ingestion/polling, if lost/unknown reconcile before terminal status. If MongoDB unavailable, run may continue spooling within limits; finalization cannot be completed. If Python crashes, preserve partial journal and logs, no fabricated completion. Only `COMPLETED` with required validation evidence counts as validated experiment. Audit sensitive transitions and actor, reason, correlation ID. Back up PostgreSQL and MongoDB separately with a manifest linking captured versions; test restore and cross-store reference integrity. Define retention and disk quotas before repeated large runs; never TTL-delete evidence needed for a retained run. Protect partial data and explicit archive status. Replay reads recorded state at requested time; does not launch SUMO or modify originals. Future predictions must not leak into replay before their creation clock.

## 10. Frontend technical architecture

Single Angular application with separate staff shell and public shell, feature-lazy routes, reusable UI primitives and feature-specific layouts. Suggested feature paths align with 11 staff workspaces plus public routes. Functional screen content retained; visual references and CasaBus palette not finalized. Use Angular signals for local derived state and RxJS for asynchronous HTTP/stream pipelines, shared run context in operations feature, no mandatory NgRx until complexity requires. Reactive forms and typed API adapters. Separate view models from raw persistence DTOs. Use one scoped live connection per active context, teardown on navigation/run change; snapshot recovery described above. Avoid global mutable singleton stores for all data. Store no credentials or private archives in localStorage; local favorites/preferences are non-sensitive only. Route guards UX only, server authorization is authoritative. French and Arabic RTL with locale-aware date/number formatting; design keyboard accessible inputs, labels and non-color warning indicators. MapLibre real geography; separate map source layers for route geometry, stops, latest observations, selection/alerts; tile source policy/attribution/offline degradation. Charts use schedule and stop-event data; forecast traces only qualified points. Gantt time axes allow >24h and zoom/pan; virtualize long tables/lists. Keep map movement smooth but never misrepresent interpolation as telemetry. Public view no private operator details. ECharts/SVG component behavior must be tested independently of visual theme. React AI Studio prototype is design experiment only, not a switch of production framework.

## 11. Security, access and configuration

Initial identity proposal: staff account and permissions owned by identity module in PostgreSQL; Spring Security with vetted adaptive password hashing (e.g. Argon2id/bcrypt via supported encoder), secure HttpOnly cookie, SameSite policy and HTTPS outside localhost, session fixation protection, CSRF on state-changing requests, rate limiting login and public routes, logout/invalidation and deactivated-account access rejection. Same-origin proxy avoids broad CORS. In-memory sessions on single node may be invalidated on restart; persistent sessions only if needed. No self-registration for staff unless approved. No real credentials in UI mock or repository. Bootstrap administrator via one-time protected setup, not hardcoded default password. Review separation of planner/manager/publisher permission; user may have multiple roles but must pass action-level authorization. Audit plan approvals, role changes, commands and model/policy changes; no password/token or private payload dumps. No unauthenticated internal API.

Internal Java/Python authentication: separate service credential(s) mounted as secrets, scope by direction/action, private network, rotate; TLS if across hosts. Validate callback identity and run/token, idempotency and replay protection; execution token fences stale workers, not a substitute for authentication. No browser access to internal routes or raw archives. WebSocket authenticated handshake, origin allowlist, CSRF on STOMP connect as applicable, server-side destination subscription authorization; reject arbitrary client send destinations. Public subscriptions scoped to sanitized read model or use public REST polling initially. File upload: safe ZIP extraction (path traversal, symlinks, entry count/uncompressed limits), schema validation, no user-supplied executable command paths, restrict artifact download to authorized IDs and verify hash. Avoid publishing simulated feeds as real service. No external API keys required except chosen map tiles if applicable; protect tile token according to provider policy.

## 12. Research integration: preserve evidence, do not retrain

Source files inspected: `Cell_73A_Verified_Model_Service.py`, `Cell_73B_Live_Advisory_Integration.py`, `Cell_73C_Dashboard_Replay_Service.py`. These are Colab packaging scripts, not the deployable app. Extract embedded assets and restore from verified archives explicitly; do not execute whole notebook or copy its secrets. Existing research archive IDs and policy are recorded in functional spec §13.2. Restoration uses GridFS `control_artifacts` and registry `control_artifact_registry`; compare SHA-256, ZIP integrity, member path safety, manifest checksums and expected schema. Never regenerate IDs or overwrite source artifacts.

| Asset | Reuse plan | Gate |
|---|---|---|
| Original pilot/network and fixed engine | Import network/patterns/blocks, preserve executable mapping and validated runner | Reproduce original 55 trips/52 buses and expected stop/passenger parity for matched seed |
| 72B policy | Immutable policy reference, expose allowed arms and restrictions | Fixed default, advisory ETA, experimental arms, no holding/real commands |
| 72C/72D expansion | Evidence comparison and two extra hypothetical buses in scenario | Preserve 52 vs 54 resource distinction, three matched seeds; no production claim |
| 73A | `service.py` / `ModelService` and `/v1/eta` request validation, selftest, model files | Archive parity (2481 raw rows, prior max error 0), guard behavior, exact target/feature schema |
| 73B | `TelemetryClient`, `Integration` adapter, fixed runner observer and event output | Previously validated one seed 52011, 21213 telemetry rows, 2444 observer HTTP rows / 2430 accepted; reproduce after adapting |
| 73C | `dashboard_service.py`, `Replay`, `/v1/replay/info`, `/v1/replay/routes`, `/v1/replay/snapshot` as candidate replay reference | Source exists; no successful execution established here. Validate causal fallback and snapshot parity before adoption |
| Existing CP-SAT experimental dispatch | Keep deterministic decision snapshots and no-ETA/predictive matched variants | Prior results no consistent substantial benefit; regression tests not promotional claims |

73A endpoints actually defined in source: `/health`, `/v1/policy`, `/v1/scenarios`, `/v1/metrics`, `/v1/features`, POST `/v1/eta`. Reuse internally through engine adapter; existing prototype exposes no application authentication, run management or Java telemetry persistence. 73B source explicitly attaches unchanged observer to fixed runner, not control feedback. 73C is not live streaming. Application endpoints need separate contracts. Engine build plan: restore one verified pilot, expose read-only archive/replay first for UI and import debugging, then run live baseline, then general planning CP-SAT. No repeated Colab research unless new evidence needed. Archive availability on actual host must be verified; not reconnected to user's MongoDB during document preparation.

## 13. GTFS import and data validation

UC-01: upload -> stage securely -> bounded MobilityData validator -> structured report -> OneBusAway read -> canonical external ID mapping and derive route patterns from ordered stop occurrences/directions/geometry as appropriate -> validate domain and calendars -> create immutable version -> executable feasibility audit via engine. Domain imports must not use library JPA entities. GTFS conformance and SUMO road/stop connectivity are distinct. Existing unsupported L139_dir0_p5 and L139_dir1_p6 remain explicit; imported valid data does not mean executable. Preserve original feed checksum and report reference. Preview validation before commit; atomic SQL import for version metadata/data; evidence artifact staged and reconciled. GTFS Kit optional analysis utility after demonstrating benefit; use existing validated calculations first. GTFS-RT export and OpenTripPlanner/MOTIS deferred. MBTA Skate/DoveBus/GTFS-to-Chart/TransitClock references not runtime dependencies. License review and compatibility test before code reuse, particularly AGPL/GPL projects. See open-source reference for links.

## 14. Deployment, observability and performance

Compose proposed services: `web` (Angular assets and proxy), `backend`, `engine`, `postgres`, `mongo`; optional dev-only tooling. Named volumes for PostgreSQL, MongoDB and engine work/spool; research MongoDB host access via explicit secure config during import, not hard-coded network addresses. `docker compose down` must not delete volumes; destructive reset separately documented. Health endpoints distinguish liveness from readiness; engine model and SUMO availability can be degraded without taking down planning read API. Readiness/feature status exposes unavailable dependencies. Startup: database healthy -> migrate -> backend -> engine readiness; callbacks retried while backend unavailable. No automatic real-world dispatch or deployment. Production requires TLS, backups, operations and security review.

Structured logs with request ID/run ID/job ID/event sequence, engine exit and error codes, not full secrets. Actuator health/metrics protected; measure HTTP latency, ingest ack latency, spool bytes/lag/retries, projection lag, WS clients/resync, simulation step speed, ETA validity/coverage/latency, solver time/outcomes, archive failures and DB resource usage. Proposed NFR: normally <=2 s from ingestion to display in paced operation; routine query p95 <500 ms on defined pilot workload. Targets not tested. At 54 active vehicles and illustrative one observation per 5 simulation seconds over 3h, upper-bound 116,640 position observations if all active throughout; real prior 73B archive 21,213. Stop/passenger/ETA events additional, accelerated mode higher wall-time throughput. Use measured runner cadence and actual counts; no claim this is current traffic. Batch and index by run/time; bound memory and avoid one REST call per bus per step. Load-test replay/live ingestion, record host/versions/seed/throughput and lag. No distributed caching/broker before measured need.

## 15. Verification and delivery plan

| Gate | Tests / evidence | Requirements and use cases |
|---|---|---|
| G0 runtime spike | Build compatible Java/Angular/Python environments, test parser/validator and verified artifact restore; pin dependencies | NET-07, TEL, ETA |
| G1 foundation | Migrations, login/roles/CSRF, module verification, import version, fleet CRUD and assignment conflict | UC-01/02/05/13, AUTH/NET/FLT/SCH |
| G2 first vertical slice | Published known pilot -> start job -> SUMO -> durable event batch -> live map -> valid completion/replay | UC-06/07/11, SIM/TEL/OPS/HIS |
| G3 reliability | Duplicate/reordered batches, dropped ACK, partial Mongo write, backend restart, Python death, stale token, disk quota, pause/resume, cancel, WS reconnect; no evidence loss disguised | BR-04/05/06/08/11/13 |
| G4 intelligence | 73A parity, 73B matched baseline parity, ETA failover, qualified headways, alert and incident lifecycle, no unauthorized controls | UC-07/08/09/10, ETA/OPS/INC/PUB |
| G5 optimization | Small known CP-SAT feasible/infeasible examples, timeout with/without incumbent, independent constraints, candidate draft + matched run comparison + approval | UC-03/04/05, OPT/SCH/SIM |
| G6 analytics/public | KPI reconciliation, horizon-censored waiting, coverage/MAE, replay no future leakage, public data isolation, FR/AR UI | UC-10/11/12, ANA/HIS/PUB |

Unit tests: scheduling invariants, clocks, source qualification, headway grouping, policy and solver request mapping. Module tests: verify dependencies, public APIs, transaction boundaries. Integration: Testcontainers PostgreSQL/Mongo, real migrations/unique constraints, HTTP engine stub and exact schema tests; integration against actual engine with known pilot. Python tests: deterministic fixture, solver small cases, manifest verification, worker lifecycle/spool and causal parity. End-to-end: Playwright flows with mock/actual controlled data, staff vs passenger, failure states and reconnect, accessibility. Avoid tests asserting merely that HTTP 200 means business validation passed. Test coverage targets follow risk; record actual measured results. No claim these tests have been run now.

## 16. Remaining decisions and next deliverables

Before implementation confirm role/publisher authorization, single organization/one active simulation policy, language/account defaults, staff session vs future OIDC, service thresholds and supported regulation commands, initial planning mathematical formulation/objective weights, live fallback qualification, retention/disk budgets, tile provider, exact runtime versions. These defaults are proposals and may be refined without changing core requirements; changes to scope/policy require explicit revision. No real operator validation or production control approval. No architecture dependency installed or performance-tested in this phase. Mermaid diagrams are source and not independently rendered.

**Next:** PostgreSQL ERD and MongoDB collection schemas (fields, relationships, constraints, indexes, versioning and data migration/import mappings). Then REST/OpenAPI and private engine/telemetry contracts, state transitions/error formats and WebSocket topics; only then scaffold repo and first vertical slice. Do not start by building every page or a generic microservice system. Priority is one real end-to-end pipeline from known pilot to live map and archive. Improve visual design later in parallel, not as a blocker for scientific integration.

## 17. Technical references (checked during design where noted)

- Spring Modulith [fundamentals](https://docs.spring.io/spring-modulith/reference/fundamentals.html), [module verification](https://docs.spring.io/spring-modulith/reference/verification.html), [events](https://docs.spring.io/spring-modulith/reference/events.html), [Boot compatibility](https://docs.spring.io/spring-modulith/reference/index.html). Supports module boundary and event registry decisions; does not itself guarantee reliable external delivery.
- [Spring Boot system requirements](https://docs.spring.io/spring-boot/system-requirements.html); [Angular compatibility matrix](https://angular.dev/reference/versions); pin supported compatible releases at G0.
- [Spring STOMP WebSocket overview](https://docs.spring.io/spring-framework/reference/web/websocket/stomp/overview.html); in-process broker proposed, not a persistent queue.
- [FastAPI Background Tasks](https://fastapi.tiangolo.com/tutorial/background-tasks/): heavy computation may need separate processes; our local supervisor avoids external queue infrastructure for this pilot.
- [SUMO TraCI](https://sumo.dlr.de/docs/TraCI/), [TraCI protocol](https://sumo.dlr.de/docs/TraCI/Protocol.html), [Python interface](https://sumo.dlr.de/docs/TraCI/Interfacing_TraCI_from_Python.html): step and subscription semantics, coordinate conversion. Exact pinned runtime docs to consult during integration.
- [OR-Tools CP-SAT](https://developers.google.com/optimization/cp/cp_solver), [GTFS Validator](https://github.com/MobilityData/gtfs-validator), [OneBusAway GTFS](https://github.com/OneBusAway/onebusaway-gtfs-modules), [MapLibre](https://maplibre.org/maplibre-gl-js/docs/), [Apache ECharts](https://echarts.apache.org/). Existing dependency candidates, not newly tested.
