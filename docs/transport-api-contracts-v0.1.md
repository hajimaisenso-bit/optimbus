# CasaTransit — API contract specification v0.1

**Status:** proposed design, 2026-12-06. No running application or endpoints are claimed. Scope follows `transport-functional-specification-v0.2.md`, `transport-use-case-specification-v0.1.md`, `transport-domain-model-v0.1.md`, `transport-technical-architecture-v0.1.md`, `transport-database-design-v0.1.md`, and the UI requirements. The frozen 73A service source is inspected, not changed. Companion OpenAPI documents cover the initial runtime vertical slice (not every route in the catalogue); JSON Schema covers raw telemetry and browser projection messages. The catalogue is a design backlog, not a complete executable API. Use the companion schema as authoritative for its covered operations; extend it alongside implementation. No new functional modules are introduced.

## 1. Boundaries and common rules

- Browser -> Spring: same-origin `/api/v1/auth`, `/api/v1/staff`, `/api/v1/public`; `/ws` STOMP for authenticated staff. Browser never accesses engine or database. Public arrivals use REST polling initially. Module-to-module Java calls/events, not HTTP.
- Spring -> Python: private `/internal/v1` HTTP commands, health, status, artifacts. Python -> Spring: private `/internal/v1` ingestion, heartbeat, completion evidence. Distinct hosts and direction-specific credentials; execution token is an additional fence for run attempts, not authentication. No public physical vehicle commands.
- REST JSON camelCase, UTF-8, UUID strings, lower-case SHA-256 hex, ISO dates and UTC offset timestamps, coordinates WGS84 longitude/latitude, speed m/s. Legacy 73A snake_case and seconds remain behind adapter. Service timetable `arrivalS`, `departureS` nonnegative integer seconds from service-day origin, >86400 permitted. Run `simTimeMs` integer >=0, bounded by horizon. `issuedClockMs`/`availableClockMs` govern causal availability; capture clock is not proof an event was available. Legacy missing real wall clock explicitly null. `Africa/Casablanca` local display; freeze time-zone rule and mapping, test DST before live use.
- JSON null means unknown, not zero. No NaN/Infinity. No private JPA/BSON objects in responses. Write DTOs reject unknown properties. Response clients tolerate additive fields; breaking change new major version. Schema versions on streams. Units in names or explicit unit. Use decimal-safe arithmetic for objective weights, integer-scaled CP-SAT coefficients. All sequence/revision integers <= JS safe integer for browser clients; reject overflow rather than truncate. Server timestamps authoritative.
- Staff sessions: HttpOnly secure cookie, same-origin, CSRF cookie/header token returned by GET /auth/csrf; CSRF on all unsafe methods including login and logout, refresh after login. Roles map to action permissions, never trust UI. 401 for absent/invalid auth, 403 forbidden; 404 for nonvisible resources where disclosure matters. Session expiry disconnects subscriptions. Staff access to experimental runs permission checked; public projection excludes experiment/history, passenger ledgers, credentials and internal diagnostics. No public staff registration.
- Paginated lists: `limit` default 50 max 200, opaque `cursor` bound to authorized filter/sort and context, stable ordering with ID tie-break; return `{items,nextCursor}` (`null` last). Snapshot-dependent list queries may expire cursor -> 409 CURSOR_EXPIRED, requery. Bounded date/clock windows, exports asynchronous. Never accept arbitrary SQL, Mongo filters, paths, shell flags, URLs or solver code.
- Synchronous create 201 + Location; bounded read/update 200; delete/logout 204; long job 202 + Location + resource identity/current status. Acceptance not completion. Failed job is retrieved with 200 and explicit FAILED status. No long HTTP request holds DB transaction or SUMO process.
- For mutable resource state, GET returns strong ETag `"r7"`; commands on existing resources use If-Match against the named aggregate (explicitly document parent aggregate for child edits); missing 428, stale 412. Plan child changes advance plan aggregate revision. SQL transaction checks revision and authorization; no lock across HTTP to Python. Freeze exact plan hash for submission, do not edit published versions. State conflict 409, business validation 422. PATCH only documented fields; no arbitrary JSON merge of immutable records.
- Stable `Idempotency-Key` required for long job starts, creation of commands, approval/publication and other irreversible POST actions. Persist scope (principal, operation, target, key), normalized request digest including relevant precondition, result pointer, status/Location. Identical retry returns stored acceptance (not a new action) before rechecking outdated revision; authenticate and authorize first. Same key different input -> 409 IDEMPOTENCY_CONFLICT. Proposed key lifetime at least 24h for ordinary creation, retain command/receipt IDs with evidence, do not repeat old ambiguous starts automatically. A missing response is not evidence of failure.
- Correlation ID `X-Request-Id` generated/sanitized by server and included in logs/problem; no stack trace or secrets. Retry 503/429 only with backoff/jitter and safe idempotency. 413 on payload limit. Request timeout doesn't cancel accepted work. Initial limits: 250 events or 256 KiB encoded body per batch, flush ~500ms; adjust after measured testing. An individual oversized event must be rejected/handled via verified artifact reference, never silently dropped.

### Error contract (RFC 9457)

Content-Type `application/problem+json` (all JSON API failures including adapted FastAPI errors). Example:

```json
{"type":"about:blank","title":"Conflict","status":409,"detail":"The simulation slot is already reserved.","code":"EXECUTION_SLOT_BUSY","requestId":"req-6f9","retryable":false}
```

For validation add `violations` array of `{field,code,message}` with JSON Pointer field path; no raw input containing credentials. 401 login failures generic. 409 batch gap includes `expectedSequence`; 409 conflict same-ID/different digest quarantines, not acknowledged. Codes: INVALID_REQUEST, VALIDATION_FAILED, FORBIDDEN, NOT_FOUND, REVISION_REQUIRED, REVISION_CONFLICT, IDEMPOTENCY_CONFLICT, INVALID_TRANSITION, UNSUPPORTED_PATTERN, INCOMPATIBLE_SCENARIO, ASSIGNMENT_CONFLICT, EXECUTION_SLOT_BUSY, ATTEMPT_FENCED, BATCH_GAP, BATCH_CONFLICT, ARCHIVE_INCOMPLETE, RATE_LIMITED, ENGINE_UNAVAILABLE, STORAGE_UNAVAILABLE. Localized safe display text may vary; stable code not message is machine contract. Solver INFEASIBLE is a result, not an HTTP 500.

## 2. Endpoint catalogue and traceability

All paths in this table are relative to `/api/v1/staff` unless otherwise indicated. P planner, D dispatcher, M manager, A admin, R authorized read staff, PUB anonymous. Permissions below are intended action capabilities, not automatic role grants; approval and publication distinct. All collections paginated unless explicitly bounded. `:id` denotes UUID path parameter; GET details not necessarily identical to list DTO. Draft edit endpoints use aggregate If-Match, actions use idempotency. **Core** routes have schemas in companion OpenAPI; other rows are backlog contracts with operation-level intent and still need full DTO before coding.

| Use case / module | Method + route | Actor | Purpose / response |
|---|---|---|---|
| AUTH / UC-13 | GET `/api/v1/auth/csrf` | Any | CSRF header name and token, no-store |
| AUTH | POST `/api/v1/auth/login` | Any | Credentials -> session cookie and current staff summary |
| AUTH | GET `/api/v1/auth/me` | Staff | Identity, permissions, display locale |
| AUTH | POST `/api/v1/auth/logout` | Staff | Invalidate session, 204 |
| AUTH | GET/POST `/users` | A | List/create staff |
| AUTH | PATCH `/users/:id` | A | Name, status, role assignment via permitted fields |
| AUTH | POST `/users/:id/password-reset` | A | Audited reset workflow; no plaintext log |
| AUTH | GET `/roles` | A | Roles and permission catalogue |
| AUTH | GET `/audit-entries` | A | Filter by actor, action, date |
| NET / UC-01 | POST `/network-imports` | P | Multipart GTFS ZIP; async validation preview, 202 |
| NET | GET `/network-imports/:id` | P | Status and canonical validator notice totals. SUMO compatibility is assessed separately. |
| NET | POST `/network-imports/:id/confirm` | P | Commit verified preview hash to version, 201 |
| NET | GET `/network-versions` | R | Paginated catalogue revisions, source hash and line count |
| NET | GET `/network-versions/:id/lines` | R | Paginated bus lines for the exact revision |
| NET | GET `/network-versions/:id/stops` | R | Search or bounded bbox |
| NET | GET `/network-versions/:id/patterns` | R | Filter by source route and return ordered occurrences plus optional geographic shape |
| SCH | GET `/network-versions/:id/patterns/:pattern/trips` | R | Paged schedule for a selected service date. Each arrival/departure pair is indexed by stop occurrence. |
| NET | GET `/patterns/:id` | R | Ordered stop occurrences and geometry provenance |
| NET | POST `/network-versions/:id/drafts` | P | Clone immutable version for editing |
| NET | PUT `/network-versions/:id/patterns/:patternId` | P | Draft-only ordered stops/geometry edits |
| NET | POST `/network-versions/:id/validate` | P | Standard/network checks; no inferred feasibility |
| FLT / SF-03 | GET/POST `/vehicles` | R/P | Inventory read/create |
| FLT | GET/PATCH `/vehicles/:id` | R/P | Physical vehicle details, administrative state |
| FLT | GET/POST `/vehicle-types` | R/P | Capacity/type reference data |
| FLT | GET/POST `/vehicles/:id/availability` | R/P | Date ranges; conflict validation |
| FLT | GET `/vehicles/:id/assignments` | R | Planned allocations |
| SCH / UC-02 | GET/POST `/service-plans` | R/P | Logical identity, initial draft |
| SCH | GET `/service-plans/:id/versions` | R | Version history |
| SCH | GET `/plan-versions/:id` | R | Lifecycle, revision, frozen hash, validation summary (core) |
| SCH | POST `/plan-versions/:id/drafts` | P | Clone version |
| SCH | PUT `/plan-versions/:id/calendars/:calendarId` | P | Draft calendar/exception edit |
| SCH | PUT `/plan-versions/:id/frequency-targets` | P | Atomic bounded list replacement |
| SCH | GET/POST `/plan-versions/:id/trips` | R/P | List/add scheduled trip |
| SCH | PUT `/plan-versions/:id/trips/:tripId` | P | Atomic trip and stop-time edit |
| SCH | GET/PUT `/plan-versions/:id/vehicle-blocks` | R/P | Block timeline read/atomic bounded edit |
| SCH | GET/POST `/plan-versions/:id/assignments` | R/P | Materialized day-specific allocation |
| SCH | DELETE `/plan-versions/:id/assignments/:assignmentId` | P | Release/delete draft only, history retained |
| SCH | POST `/plan-versions/:id/validate` | P | Feasibility report, bound to revision (core) |
| SCH / UC-05 | POST `/plan-versions/:id/submit` | P | Freeze validated revision and request review (core) |
| SCH | POST `/plan-versions/:id/reviews` | M | Approve/request changes exact hash (core) |
| SCH | POST `/plan-versions/:id/publications` | authorized publisher | Publish approved version for dates (core) |
| OPT / UC-03 | POST `/optimization-jobs` | P | Freeze problem, start CP-SAT (core) |
| OPT | GET `/optimization-jobs` | R | Filter jobs |
| OPT | GET `/optimization-jobs/:id` | R | Job status, solver result, candidates (core) |
| OPT | POST `/optimization-jobs/:id/cancel` | P | Cooperative cancellation |
| OPT | POST `/candidates/:id/drafts` | P | Independently validated candidate -> new draft |
| OPT | GET `/recommendations` | R | Planning/regulation advice |
| OPT | POST `/recommendations/:id/reviews` | authorized staff | Audit review; not applied command |
| SIM / UC-04 | GET/POST `/scenarios` | R/P | Scenario identity |
| SIM | GET/POST `/scenarios/:id/versions` | R/P | Immutable configuration and validation |
| SIM / UC-04/06 | POST `/runs` | P/D | Reserve slot, create frozen input, enqueue start (core) |
| SIM | GET `/runs` | R | Filter purpose/status |
| SIM | GET `/runs/:id` | R | Lifecycle, progress, archive validation (core) |
| SIM | POST `/runs/:id/commands` | P/D | PAUSE/RESUME/CANCEL (core) |
| SIM | GET `/runs/:id/commands/:commandId` | R | Pending/applied/failed status (core) |
| SIM | GET `/runs/:id/validation` | R | Evidence and report references |
| SIM | POST `/comparisons` | P | Match validated arms/seeds, calculate comparisons |
| SIM | GET `/comparisons/:id` | R | Compatibility, metric deltas, limitations |
| OPS / UC-07 | GET `/operations/active-context` | R | Authorized operational run or no active service (core) |
| OPS | GET `/runs/:id/snapshot` | R | Latest persisted projection, stream epoch/revision (core) |
| OPS | GET `/runs/:id/vehicles/:instanceId` | R | Vehicle state and trip detail |
| OPS | GET `/runs/:id/patterns/:patternId/ladder` | R | Ordered stops, vehicles, common-reference headways |
| OPS | GET `/runs/:id/patterns/:patternId/stringline` | R | Bounded observed/scheduled/qualified predicted trajectories |
| OPS / UC-08 | GET `/runs/:id/headways` | R | Observed/forecast evidence with reason/status |
| OPS | GET `/runs/:id/control-evaluations` | R | Experimental/no-action evidence |
| INC / UC-09 | GET `/alerts` | R | Filter context/severity/status |
| INC | POST `/alerts/:id/acknowledge` | D | Record acknowledgement |
| INC | GET/POST `/incidents` | R/D | Investigations, affected references |
| INC | GET `/incidents/:id` | R | Detail and history |
| INC | POST `/incidents/:id/actions` | D | Transition or note; supported actions only |
| INC | POST `/incidents/:id/service-alerts` | D | Draft/publish sanitized message with validity |
| HIS / UC-11 | GET `/runs/:id/replay/info` | R | Archive bounds, available fields and quality |
| HIS | GET `/runs/:id/replay/snapshot?clockMs=...` | R | Causal replay projection (core) |
| HIS | GET `/runs/:id/events` | R | Time-windowed event timeline, pagination |
| ANA / UC-12 | GET `/runs/:id/metrics` | R | Scope, method, units, denominator and validity |
| ANA | GET `/metric-definitions` | R | Versioned KPI definitions |
| ANA | POST `/exports` | R | Authorized bounded async export |
| ANA | GET `/exports/:id` | R | Status and protected download |
| PUB / UC-10 | GET `/api/v1/public/lines` | PUB | Published lines and demo label |
| PUB | GET `/api/v1/public/lines/:id/patterns` | PUB | Published variants |
| PUB | GET `/api/v1/public/stops` | PUB | Search/bbox published stops |
| PUB | GET `/api/v1/public/stops/:id/arrivals` | PUB | Scheduled and qualified arrival estimates (core) |
| PUB | GET `/api/v1/public/vehicles` | PUB | Sanitized active operational demo only |
| PUB | GET `/api/v1/public/service-alerts` | PUB | Published and currently applicable messages |

The public line/stop IDs must be stable across versions or resolved against a published version, not ambiguous version-row IDs. No passenger account/favorites server initially. Staff locale and model/policy registry edits need separate DTOs when implemented. Use-case supporting flows SF-01–05 are fulfilled by internal APIs and module services below, not additional browser write routes.

## 3. Planning DTO semantics

`PlanVersionSummary`: id, planId, networkVersionId, versionNo, revision, status, snapshotSha256 (null draft), validationStatus. Validation report contains validatedRevision, status PASS/FAIL/INCOMPLETE, issues with code/severity/entityId/message; not a promise of passenger outcomes. `TripDraft`: calendarId, patternId, externalTripKey, headsign, ordered `{patternStopId,arrivalS,departureS,timepoint}`; validate repeated physical stop occurrence, route/network ownership, monotonic times and fully resolved executable times. `FrequencyTarget`: calendar, pattern, startS/endS/targetHeadwayS, optional bounds. `BlockActivity`: kind REVENUE/RECOVERY/DEADHEAD, sequence, times and references; revenue requires trip; check location/turnaround. `Assignment`: blockId, vehicleId, serviceDate; server derives start/end wall instants from plan calendar; no client bypass of overlap guard. Reservation conflict -> 409; draft hypothetical plans may overlap across alternatives but report within-plan conflicts. Draft child edits are aggregate-level atomic, never overwrite published plan.

Submit body `validatedRevision` and If-Match must match fresh validation; server freezes hash. Review `{decision:APPROVE|REQUEST_CHANGES,snapshotSha256,reason?}`; changes request reason required; review exact content and reject stale approval. Publish `{snapshotSha256,effectiveFrom,effectiveTo}`; half-open dates, nullable end only if allowed by publication policy, ensure assignment coverage and nonconflicting reservations under transaction; no active run mutation. `201 Location` points to published version representation (not a fabricated endpoint for review row). Simulation evidence optional unless applicable policy mandates it. Approval does not enable experimental regulation.

## 4. CP-SAT contract

Initial problem types PLANNING_TRIP_SELECTION and VEHICLE_BLOCKING, with fixed validated candidate trips, available resources and approved integer objective terms. Full frequency generation and arbitrary timetable synthesis later. `TERMINAL_REGULATION` belongs to qualified worker evaluation, not a general browser command. Body includes `planVersionId`, `planRevision`, `problemType`, `constraints` (fleetLimit, minimumTurnaroundS, preserveMinimumCoverage), `objective` (terms with integer weights and declared unit/scale), `solver` (timeLimitMs, randomSeed, workers). Server materializes exact trip matrix, required constraints, freeze input SHA and artifact; no user-supplied Python or arbitrary expressions. Reject unsupported objective/model family 422; proposed objective terms are configurable only once validated for that family. Mandatory no overlaps, availability, service compatibility and turnaround cannot be disabled. Constraint values must not weaken required service policy.

Response 202 `OptimizationJob` with job ID and QUEUED status, then GET status. Solver status distinct: OPTIMAL, FEASIBLE, INFEASIBLE, UNKNOWN, MODEL_INVALID. Job status QUEUED/RUNNING/COMPLETED/FAILED/CANCELLED. Only feasible results with independently valid candidate may materialize a draft. Objective value/bound are mathematical proxy, not measured passenger waiting time. Result includes candidate IDs, input/result hash, solver build, diagnostics, wallDurationMs; null objective if none. Cancel command waits for actual worker termination. Initial heavy jobs share execution capacity with simulation, reject busy rather than silently queue active-service interruption. Multi-seed scenario comparisons execute separate runs sequentially; comparison records intentional differences, matched seeds, metric method, resource costs only if real cost input available.

## 5. Simulation lifecycle and commands

`POST /runs` chooses OPERATIONAL or EXPERIMENTAL, exact planVersionId, scenarioVersionId (required experimental), serviceDate, seed, horizonMs, policyVersion, pace mode. Validate known executable combinations before reserving. New operational run must reference applicable published version; fixed dispatch default, validated policy only; experimental policies no_eta/predictive explicitly experimental, intermediate holding false, physical commands false. Freeze service origin, all inputs and identity maps. New legacy imported history created by importer only. New arbitrary schedule unsupported until conversion validation. Create run+attempt+slot+command in one SQL transaction; no call to engine in transaction. 202 points to run. If busy 409 EXECUTION_SLOT_BUSY. A rerun requires new run ID; pause/resume same process; no transparent checkpoint restart. `GET /runs/:id` returns status, revision, active attempt, clock, archive status, validation status, pending command, failureCode, source, policy. Unknown clock null until acknowledged. Use If-Match for controls; command creates durable intent, status remains unchanged until acknowledgement.

| Current state | PAUSE | RESUME | CANCEL |
|---|---|---|---|
| CREATED/INITIALIZING | no | no | yes (if safe) |
| RUNNING | yes | no | yes |
| PAUSED | no | yes | yes |
| FINALIZING/VALIDATING | no | no | only if safe before completion commit |
| COMPLETED/FAILED/CANCELLED | no | no | no |

One pending state-changing command per attempt; repeat same idempotency key returns original acceptance. Invalid transition 409; return applied status only after worker ack. No commands to imported history or physical buses. Command status PENDING/DELIVERING/ACKNOWLEDGED/FAILED/CANCELLED refers to durable command delivery; acknowledgement must record actual applied outcome, not just engine receipt. Distinguish `deliveryState` from `applicationState` PENDING/APPLIED/REJECTED; rejected -> FAILED or CANCELLED with reason. Engine may receive command before actual process applies it. Heartbeat not sufficient to mark completed or release slot. State changes guarded by attempt token, engine status sequence and revision. Cancellation retains partial evidence and slot until process termination/fencing confirmed. Completion requires expected sequences, hashes, counts and independent checks.

## 6. Private HTTP interface

Two hosts, both use `/internal/v1`; service credentials separate. Browser gateway denies `/internal/**`. `Authorization: Bearer <service-secret>` and `X-Execution-Token` for attempt-specific routes (except launch receives new token in private header); credentials not persisted raw in command logs. Token hashes retained, constant-time check; transport TLS outside local network. Stable command IDs, input digest and attempt IDs. Never use raw path passed by user. Artifact transfer via authenticated ID and SHA, range/stream support subject to size limits; verify ZIP path safety and checksums.

| Direction | Method + route | Contract |
|---|---|---|
| Spring -> Python | GET `/health` | readiness, build, supported contracts, no secrets |
| Spring -> Python | POST `/internal/v1/runs/{runId}/attempts/{attemptId}/start` | Start command ID, frozen manifest reference/hash, execution token; 202 stable receipt |
| Spring -> Python | GET `/internal/v1/runs/{runId}/attempts/{attemptId}` | Worker status, heartbeat, process state and last command outcome |
| Spring -> Python | POST `/internal/v1/runs/{runId}/attempts/{attemptId}/commands` | Command ID, kind, expected attempt; 202 receipt |
| Spring -> Python | POST `/internal/v1/optimization-jobs/{jobId}/start` | Frozen problem reference/hash, command ID; 202 |
| Spring -> Python | GET `/internal/v1/optimization-jobs/{jobId}` | Status, outcome and evidence manifest ref |
| Spring -> Python | POST `/internal/v1/optimization-jobs/{jobId}/cancel` | Stable command ID; 202 |
| Python -> Spring | GET `/internal/v1/artifacts/{artifactId}` | Authorized input artifact bytes, hash |
| Spring -> Python | GET `/internal/v1/runs/{runId}/attempts/{attemptId}/artifacts/{artifactId}` | Output manifest-scoped bytes; no arbitrary filesystem path |
| Spring -> Python | GET `/internal/v1/optimization-jobs/{jobId}/artifacts/{artifactId}` | Job result bytes, bounded by frozen manifest |
| Python -> Spring | POST `/internal/v1/runs/{runId}/attempts/{attemptId}/event-batches` | Contiguous immutable journal; 200 durable receipt |
| Python -> Spring | POST `/internal/v1/runs/{runId}/attempts/{attemptId}/status` | Monotonic status sequence + applied command results; 200 acknowledged |
| Python -> Spring | POST `/internal/v1/runs/{runId}/attempts/{attemptId}/finalization` | Final sequence, counts, manifest refs, exit code, process termination; 202 validation pending |
| Python -> Spring | POST `/internal/v1/optimization-jobs/{jobId}/result` | Idempotent result metadata, manifest reference, solver outcome; 202 evidence verification |

For starts: same command+input+attempt returns existing receipt; mismatch 409. Persist command receipts before spawning; reconcile unknown outcome rather than blindly retry process creation. Optimization uses analogous stable job/command fencing (job single attempt v0.1). Result callbacks do not confer authority: Spring validates and records lifecycle, candidate/archives independently. Status payload has `statusSequence`, `state`, `simTimeMs`, `processTerminated`, `heartbeatAtUtc`, optional `commandOutcome`; process exit and applied status separately. Poll status for reconciliation, no automatic success inferred from stale heartbeat.

### 6.1 Compatibility with 73A XGBoost

Keep frozen `POST /v1/eta` internal to the Python companion; not a new browser API. Actual source request fields: `scenario` original/expanded, `source` simulation, `trip_key`, `physical_bus`, `segment_index >=1`, `feature_clock_s`, `evaluation_clock_s`, `running_segment: true`, `features` exact feature names (finite numeric or null). Existing response: `mode: advisory_only`, `source: xgboost`, scenario/trip/bus/segment, feature/evaluation clocks, `next_eta_s`, `terminal_eta_s`, `next_arrival_s`, `terminal_arrival_s`, `real_vehicle_commands_enabled:false`. The 73A code accepts only 1–60 seconds feature age, horizon <=10800s, known scenario/trip/bus assignment, running segment and validated geometry/immobilization. Model accepts exact union of declared feature names; don't guess names or duplicate Java extraction. Preserve raw float seconds in evidence; map to integer ms with declared rounding (nearest ms, deterministic ties-to-even); guard/eligibility and positive remaining time evaluated on original seconds, recheck rounded future clock. Map legacy keys and segment to application trip execution and pattern-stop occurrence via frozen manifest. No new arbitrary route model inference or live historical fallback implied. 73C replay source exists, execution not established. Schedule reference labelled separately, not passed as model estimate. No physical dispatch endpoint. Original 73A errors 422 detail; adapt into application reason code and unavailable estimate, not fatal service stop. Preserve tests/feature hashes and run parity before enabling.

## 7. Telemetry delivery contract (SF-01)

Raw event JSON schema `schemas/event-batch.schema.json` represents live engine source only; imported historical normalization follows separate importer. `schemaVersion=1`, `runId`, `attemptId`, `firstSequence`, `lastSequence`, `batchSha256`, `events` 1..250; each event stable `eventId=runId:attemptId:sequence`, event kind, capture/availability clocks, source SUMO, `payloadSha256`, typed payload. `availableClockMs` records when known, >= simTimeMs, may be one step later; at final horizon events with later availability stay excluded from causal replay at earlier cursor. Received wall time assigned by Java. Add explicit availableClockMs to Mongo raw envelope/derived query indexes (database design refinement; existing example used only event clock). Preserve digest and provenance. SHA-256 proposed RFC 8785 JCS canonicalization of normalized JSON: per-event digest over event excluding payloadSha256; batch digest over full batch excluding batchSha256, including event digests. Forbid non-finite, unsafe integers, duplicate JSON keys; test Python/Java canonicalization golden vectors, do not substitute language-dependent serialization. Header token not hashed in payload. Strict batch envelope/path identity and contiguous order; no accepting unknown kinds.

Event kinds: VEHICLE_OBSERVATION, STOP_EVENT, PASSENGER_SERVICE_EVENT, ETA_ESTIMATE, CONTROL_EVALUATION, ENGINE_EVENT. Derived headway evidence generated by Java, separate namespace, not raw sequence. Details in JSON Schema; business invariants not expressible by schema validated by Java (range/cross-record references, clock causality, occupancy <= capacity, departure after arrival, count reconciliation, target identity, guard validity). Live observation projection selects latest valid observation by clock then sequence, not arrival order; a future-available event cannot enter earlier snapshot. ETA accepted source must be MODEL with verified model/schema and feature clock; rejected/unavailable remain evidence, not valid estimates. Historical accepted only after validation and with provenance. Source SCHEDULE belongs to public schedule reference separately. No all-stop forecast or probability invented.

**Receipt:** `{runId,attemptId,firstSequence,lastSequence,batchSha256,eventCount,ackThroughSequence,persistedAtUtc}`. Acknowledge only after Mongo event registry and payloads verified and SQL receipt committed. Duplicate exact batch returns same receipt and current contiguous ack watermark (may be larger); gap or incompatible overlapping batch -> 409 with expectedSequence; conflicting event digest quarantined and blocks progress. Receipt does not imply browser delivery. On partial writes retry identical batch, fill missing records; on SQL failure after Mongo commit retry and verify; after lost response return receipt. Python deletes only acknowledged spool segments. Quota failure pauses/fails explicitly. Initial contiguous seq 1, ack 0. No long SQL transaction spans Mongo writes; serialized per attempt, recheck token/lease before receipt commit. Never advance watermark for failed or fenced attempt. Finalization compares final sequence, counts by kind, manifest hash, passenger conservation and trip checks; no release before confirmed termination. Replay uses availability AND event time, not only latest event clock.

## 8. Browser live messaging (SF-05)

STOMP endpoint `/ws`, authenticated session and CSRF CONNECT, origin allowlist, action-level subscription checks. Proposed destinations `/topic/staff/runs/{runId}/projection`, `/user/queue/job-updates` (authorized per user notifications only). No client SEND to broker or engine commands; all commands via REST. Job notification just invalidates REST status, not authoritative. Run stream schema `schemas/projection-delta.schema.json`: runId, streamEpoch UUID, previousRevision, revision, simTimeMs, full replacement upserts, removedVehicleIds, resyncRequired. Revision increments per emitted projection (not raw journal sequence), epoch changes on reset/rebuild. Snapshot returns same projection fields and full vehicle list; atomic snapshot revision at state read. Stale flags and actual capture time explicitly exposed. Subscribe and buffer first, fetch snapshot, discard <= snapshot revision, apply contiguous deltas where previousRevision=current revision. On epoch mismatch, gap, buffer overflow, reconnect, resync flag, stale context or unknown ID reload snapshot. No guaranteed broker replay. Heartbeat wall time distinguishes stalled transport from paused simulated clock. Up to 1Hz wall-time coalesced live projection, tune measured. Slow subscriber disconnected or resync; no unbounded queues. Alert and command evidence loaded via REST, not lost if websocket missed. Public passenger polls sanitized arrivals, never subscribes arbitrary experimental topics.

## 9. Public information, replay and analytics

Public arrivals body includes `mode: SIMULATION_DEMO|SCHEDULE_ONLY`, stopId, generatedAtUtc, serviceDate, nullable `simTimeMs`, arrivals. Each arrival has public route code, destination, scheduledServiceTimeS, nullable estimatedArrivalSimMs, method MODEL/HISTORICAL/SCHEDULE/UNAVAILABLE, freshness/qualification and explicit reason. Simulation estimated time uses current demo clock, not wall time. If active context unavailable, only valid published timetable, no fabricated countdown. Unknown passenger occupancy not zero. Service date query bounded and validated; future schedule separate. Exclude experimental run IDs, private evidence and staff metadata.

Replay `clockMs` 0..horizon inclusive; authorized run/attempt, snapshot selects available evidence <= cursor (both event and availability clocks), hide stale observations according to recorded rule, no writes or SUMO start. Archived partial runs labelled incomplete, cannot validate comparison. Geometry may be stop-only, label not road polyline. Cursor and playback speed local UI state. Use stored qualified ETA at cursor; no future fallback data. KPIs include metricVersion, method, scope/window, value nullable, unit, numerator/denominator/sampleCount and reason/status; comparisons require compatible demand seeds and metric definitions. Include wait horizon censoring; do not conflate completed-only wait with all-passenger accrued wait. Baseline 52 buses vs expanded 54 is unequal resource comparison, not proof of economic optimum.

## 10. Implementation and verification gates

Start with auth/network/plan fixture -> start fixed baseline run -> event batches -> snapshot -> live map -> archive and replay. Extend planning solver after baseline parity. Public, alerts and analytics build incrementally. Contract-first tests: auth/CSRF and permission isolation; revision and concurrent reserve; idempotency on retry and different request; unsupported plan rejected; Python timeout after accepted start does not spawn twice; pause pending vs applied; stale attempt rejected; gap and conflict rejection; partial Mongo and lost response retry; slot not released early; finalization incomplete; projection resync; future replay exclusion; valid ETA and rejection parity; public demo separation; CP-SAT infeasible no candidate; exact reviewed hash; failed job HTTP read 200; partial evidence not promoted. Add Postman collection and mock endpoints when project repository exists; no live server tests possible now. Build tests in JUnit/Testcontainers, pytest and Playwright. Use OpenAPI schema generation/validation in CI; machine-readable core scope is marked draft and cannot guarantee running implementation. No secrets in example files.

## 11. Decisions and consistency review

Retain prior functional and logical design. New technical defaults: route naming, HTTP semantics, 428/412 optimistic concurrency, idempotency contract, public REST polling, strict live schema, JCS digest, separate availability clock, explicit command application acknowledgement, initial busy rejection. Availability-clock addition and command application-state persistence must be reflected in physical migrations; no existing files changed. Revisit publication role/scope, service calendar DST, retention, optimization coefficient calibration, hard vs soft constraint definitions, mapping of public stable identifiers, exact worker readiness, fallback validation, compatibility versions. OpenAPI files cover only core routes; catalogue routes without detailed DTO must be completed before implementation. Verify one missing/unsupported field never silently coerced. No running service, DB, Postman workspace, or archived model tests executed by this deliverable. Postman CLI not installed here; static artifacts ready to import into Postman later. No external deployment or production authorization.

References: [OpenAPI 3.1.1](https://spec.openapis.org/oas/v3.1.1.html), [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html), [RFC 9110](https://www.rfc-editor.org/rfc/rfc9110.html), [RFC 8785](https://www.rfc-editor.org/rfc/rfc8785.html), [Spring WebSocket security](https://docs.spring.io/spring-security/reference/servlet/integrations/websocket.html), [Spring STOMP authentication](https://docs.spring.io/spring/reference/web/websocket/stomp/authentication.html). Next: cross-document consistency gate and runnable local repository initialization, not another major conceptual phase.

### Local fixed-pilot reservation

`POST /api/v1/staff/runs` requires `RUN_START`, session CSRF and an idempotency key. The implementation accepts only fixed experimental requests that exactly match a reviewed `simulation.pilot_release` for the plan, scenario, service date, seed and horizon. Migration V7 seeds the exclusive SUMO slot and leaves the release table empty.

An accepted response represents a durable `CREATED` reservation. Its attempt and start-command IDs persist across identical retries. The engine start remains pending until O01 dispatch and acknowledgement. PostgreSQL freezes the reviewed manifest in the run row and verifies the release hash over the stored JSONB text. This hash serves the local snapshot boundary. O01 event batches use their separate canonical digest contract.

Set `APP_SIMULATION_ATTEMPT_TOKEN_KEY` to a deployment-local secret with at least 32 bytes before reserving runs. Keep it stable while attempts are pending. The database stores the attempt credential digest. Expected conflicts use `IDEMPOTENCY_CONFLICT` and `ENGINE_BUSY`. `GET /api/v1/staff/runs/{id}` requires `RUN_READ` and returns the reserved identity and revision.

### Local 73B execution and live fleet implementation

The local release API pins the approved profile and matching historic plan. Spring dispatches the durable start command using the frozen artifact and attempt token. The worker posts progress independently from command receipt. The engine keeps the original scientific sampling identifier while Spring issues unique run and attempt IDs. The raw journal retains only observed simulation events and passenger-service rows. Advisory journals stay in scientific evidence until model qualification.

The active-context API exposes exact live coverage by source route, direction and pattern ID. Staff snapshots and STOMP deltas share a stream epoch and projection revision. The projector reads only acknowledged MongoDB records. Stale and unavailable sources retain explicitly marked last-known observations. The vehicle endpoint resolves the next stop occurrence and observed departures without inferring travel times. WebSocket CONNECT uses the staff session and CSRF token, and only the active run topic accepts subscriptions. Snapshot recovery on reconnect, revision gaps and epoch changes replaces incompatible state.

### Local finalized replay

The application seals validated 73B attempts through the configured local execution directory. Spring checks persisted event and receipt continuity before returning `COMPLETED`, `archiveStatus=COMPLETE`, and `validationStatus=PASS`. The existing authenticated `GET /api/v1/staff/replay/pilot` returns the most recent validated run when available. The response retains application vehicle, trip execution and pattern IDs, and includes the service date and simulation clock origin. A replay checksum mismatch returns service unavailable. The private HTTP finalization endpoint remains proposed.
