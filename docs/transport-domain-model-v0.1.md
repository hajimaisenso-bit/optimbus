# Intelligent Public Transport Management Platform — Domain model

| Field | Value |
|---|---|
| Version | 0.1 |
| Date | 2026-12-06 |
| Baselines | `transport-functional-specification-v0.2.md`, `transport-use-case-specification-v0.1.md` |
| Status | Proposed logical domain model for review; not implemented |
| Scope | Casablanca pilot: L033, L082, L139; simulated operational service and isolated experiments |

## 1. Purpose, boundaries and notation

This document translates the existing functional and use-case specifications into logical domain concepts, ownership, multiplicities, lifecycles, invariants and cross-module contracts. Both baseline Markdown documents were inspected. Their requirement and use-case identifiers remain unchanged. This is a design proposal, not a database migration, Java implementation, proof of solver effectiveness or a new functional specification.

**Agreed direction:** domain-organized modular monolith rather than distributed business microservices; realistic transport operations using SUMO as the initial vehicle environment; planning, CP-SAT, ETA and bus-bunching monitoring remain central. **Retained proposed technical direction:** Spring Boot, Angular, PostgreSQL plus MongoDB, one private Python computational companion (SUMO/TraCI, frozen XGBoost and OR-Tools), local Docker Compose. No physical vehicle commands. Fixed dispatch is the validated default. Predictive and no-ETA dispatch are experimental; intermediate holding is disabled. General timetable/frequency/block optimization, interactive lifecycle controls and historical fallback still require implementation or validation. Do not conflate the tested Colab prototype with an implemented application.

A domain entity has identity and a lifecycle. A value object represents a value and is replaced rather than individually identified. An aggregate is a consistency boundary; its root controls changes to its own invariants. An observation is an immutable fact about an execution; a projection is derived from owned records and may be rebuilt. A computational artifact is an immutable input/output file referenced by identity and integrity metadata. These distinctions do not imply a one-to-one mapping to database tables, collections, API DTOs or Java classes.

All Mermaid diagrams describe logical relationships. `1`, `0..1`, `0..*`, `1..*` express cardinality within the stated version/context, not a commitment to ORM relationships. A draft can temporarily be incomplete; required completeness is enforced at the appropriate validation/submission/start boundary. Cross-module references are IDs and query interfaces, not permission to mutate another module's aggregates.

## 2. Ubiquitous language and five layers of service

| Concept | Meaning / distinction |
|---|---|
| Line (ligne) | Public service identity such as L139; stable across timetable changes |
| Direction | A line-specific label/identifier; GTFS direction 0/1 does not universally mean outbound/inbound |
| Route pattern (parcours) | Ordered stop occurrences and route geometry for a variant of a line and direction |
| Stop occurrence | One position in a pattern. A physical stop can appear twice in a loop |
| Trip (course) | Planned journey on one route pattern with ordered scheduled stop times |
| Service calendar / service day | Operating dates, exceptions and local time basis; not a simulation clock |
| Vehicle block (graphicage) | Ordered compatible work for a vehicle, including recovery and repositioning as applicable |
| Assignment | Reservation/allocation of a physical vehicle to planned work for a service day or explicitly bounded interval |
| Trip execution | One instance of a scheduled trip during an identified operational or experimental run |
| Vehicle instance | A run-scoped simulated identity mapped to a fleet vehicle or explicitly hypothetical resource |
| Stop event | Actually observed arrival/departure at a particular trip execution and stop occurrence |
| ETA | Estimate issued at a particular clock for a particular trip execution and target stop occurrence |
| Headway | Interval between successive eligible services at a common reference point, not simply distance between buses |
| Scenario | Versioned experiment configuration, independent of a published plan |
| Run | One execution with a frozen input snapshot, explicit purpose and independent lifecycle |
| Replay | Read-only playback of an archived run, never an execution or source of new original observations |
| Evidence | Qualified solver result, offline screening or live simulation result; method and limitations must be explicit |

Keep five representations separate: planned (schedule), executed (observations), predicted (ETA/headway forecasts), proposed (optimization candidates), evaluated (validated KPIs/comparisons). A planned trip may run on many service dates and in multiple experiments; an observed event never edits the planned trip. An ETA is not an actual arrival; a candidate is not an approved plan; a validated simulation is not a deployment authorization.

## 3. Module ownership and aggregate catalogue

| Module | Proposed aggregate roots / owned concepts | Main references or projections |
|---|---|---|
| Identity | StaffUser, Role, Permission, AuditEntry | Authenticated actor and authorization context |
| Transport | NetworkVersion, version-scoped Line, Stop, RoutePattern, PatternStopOccurrence, ExecutabilityAssessment, ImportReport | Geometry artifact, external dataset IDs |
| Fleet | Vehicle, VehicleType, AvailabilityWindow | Vehicle inventory and resource availability view |
| Scheduling | ServicePlan, ServicePlanVersion, ServiceCalendar, Trip, VehicleBlock, Assignment, PlanReview, Publication | Network version, fleet IDs, linked optimization evidence |
| Optimization | OptimizationJob, CandidatePlan, Recommendation, Decision/Review, ProblemSnapshot, SolverResult | Plan version, evidence references, engine version |
| Simulation | Scenario, ScenarioVersion, SimulationRun, RunInputSnapshot, RunValidation, ArchiveReference | Plan version, policy, engine, resource manifest, run purpose |
| Operations | OperatingContext, TripExecution, SimulatedVehicleInstance, operational action/decision journal | Current state and headway projections; run-scoped work |
| Telemetry | VehicleObservation, StopEvent, PassengerServiceEvent, engine events, archival state | VehicleState projection, replay data feed |
| Prediction | EtaEstimate, ModelReference, prediction qualification; HeadwayForecast derived with Operations | Feature provenance, target occurrence, source and age |
| Incidents | Alert, Incident, IncidentAction, ServiceAlert | Affected entities and run/context |
| Replay | ReplaySession (ephemeral), replay snapshot projection | Immutable archived run and replay clock |
| Analytics | MetricDefinition/version, metric result, ExperimentComparison | Read models derived from validated observations/evidence |
| Passenger information | PublicServiceContext and public projections (no separate full network copy) | Published schedule, selected public demo run, authorized alerts/ETA |

Proposed consistency boundaries: network edits are draft-version scoped; each pattern owns its ordered stop occurrences. Service plan version is the approval/version boundary, not necessarily one huge in-memory aggregate containing all trips. Trips and blocks may be individually edited under the same draft revision gate; publication freezes a complete checked snapshot. Fleet owns availability; scheduling owns assignment conflict checks. Simulation owns run transitions; telemetry owns append-only history. Operations owns the running work identities, not copies of schedule/fleet master data. Identity owns permissions. Analytics owns metric definitions, not source observations.

No aggregate should load every telemetry record or every trip in a large network to perform a single update. Cross-aggregate constraints (e.g., conflicting assignments) require a transactional scheduling operation and concurrency protection. The implementation approach is deferred to architecture/database design.

## 4. Transport network model (UC-01)

```mermaid
classDiagram
    NetworkVersion "1" --> "0..*" LineDefinition
    NetworkVersion "1" --> "0..*" StopDefinition
    LineDefinition "1" --> "0..*" RoutePattern
    RoutePattern "1" *-- "2..*" PatternStopOccurrence : ordered when valid
    StopDefinition "1" <-- "0..*" PatternStopOccurrence : refers to
    RoutePattern "1" --> "0..*" ExecutabilityAssessment
    NetworkVersion "1" --> "0..*" ImportReport
    class NetworkVersion {
      id
      revision
      status
      sourceFingerprint
    }
    class LineDefinition {
      lineId
      publicCode
      name
    }
    class StopDefinition {
      stopId
      name
      coordinates
    }
    class RoutePattern {
      patternId
      directionCode
      headsign
      geometryRef
    }
    class PatternStopOccurrence {
      occurrenceId
      sequence
      stopId
    }
```

| Concept | Key logical properties | Invariants / behavior |
|---|---|---|
| NetworkVersion | version ID, source dataset ID/hash, revision, status, import time, geometry/mapping reference | Editing a frozen version creates a new draft; published and historical run references remain resolvable |
| LineDefinition | stable line identity, network version, external route ID, public code/name | External identifiers namespaced by source; no universal direction interpretation |
| StopDefinition | stable stop identity, network version, external stop ID, name, geographic coordinate, optional parent station | Valid coordinates; repeated reference allowed within patterns |
| RoutePattern | version-scoped ID, line reference, direction code/headsign, ordered occurrence IDs, shape/mapping reference | Valid pattern has >=2 occurrences; sequence unique and ordered; compatible references within network version |
| PatternStopOccurrence | pattern ID, occurrence ID or stable sequence key, referenced stop ID, boarding/alighting rules if supplied | Identity includes occurrence, not merely stop ID; preserve loops |
| ExecutabilityAssessment | pattern/version, engine network and mapping hash, status, reasons, checked time | GTFS validity, road mapping support and presence of scheduled executable trips are separate facts |
| ImportReport | import identity, source hash, counts, warnings, errors, created version reference | Partial/failed import not silently made usable; duplicate detection explicit |

A valid GTFS pattern is not necessarily executable in SUMO. A pattern may have valid geometry but no scheduled service, or be unexecutable because mapping or fleet feasibility is missing. Do not store a single ambiguous `active` flag to represent all these conditions. Preserve the research identifiers (e.g. `L139_dir1_p7`) through a mapping to application IDs; do not assume their strings are permanent globally unique identities.

## 5. Fleet and scheduling (UC-02, UC-05)

### 5.1 Fleet

| Concept | Key logical properties | Rules |
|---|---|---|
| VehicleType | type ID, capacity, descriptive characteristics | Capacity positive; versioned or snapshotted when needed for reproducibility |
| Vehicle | vehicle ID, external fleet identifier, type, capacity configuration, administrative status | Available/unavailable/maintenance/retired; do not infer current speed or location from this entity |
| AvailabilityWindow | vehicle ID, start/end, availability reason | Time-bounded; overlapping conflicting windows resolved explicitly |
| Capacity | value object, maximum allowed occupancy | Current simulated occupancy is an observed value, not administrative capacity |

Vehicle master identity does not change each time it executes a trip. Hypothetical extra vehicles in an experiment are scenario resources and must not silently create available physical vehicles in the inventory.

### 5.2 Scheduling relationships

```mermaid
classDiagram
    ServicePlan "1" *-- "1..*" ServicePlanVersion
    NetworkVersion "1" <-- "0..*" ServicePlanVersion : pins
    ServicePlanVersion "1" --> "1" ServiceCalendar
    ServicePlanVersion "1" --> "0..*" FrequencyTarget
    ServicePlanVersion "1" --> "0..*" Trip
    RoutePattern "1" <-- "0..*" Trip
    Trip "1" *-- "2..*" ScheduledStopTime : ordered when valid
    PatternStopOccurrence "1" <-- "0..*" ScheduledStopTime
    ServicePlanVersion "1" --> "0..*" VehicleBlock
    VehicleBlock "1" *-- "1..*" BlockActivity : ordered when valid
    Trip "0..1" <-- "0..*" BlockActivity : revenue trip when applicable
    VehicleBlock "1" <-- "0..*" Assignment
    Vehicle "1" <-- "0..*" Assignment
    ServicePlanVersion "1" --> "0..*" PlanReview
    ServicePlanVersion "1" --> "0..*" Publication
```

| Concept | Key logical properties | Behavior / invariant |
|---|---|---|
| ServicePlan | plan ID, label, purpose, version references | Stable family of alternative/revised plans |
| ServicePlanVersion | version ID, plan ID, networkVersionId, calendar, status, content fingerprint/revision, evidence links | Validation applies to exact revision/hash; frozen submission cannot be edited in place |
| ServiceCalendar | days of week, validity interval, date exceptions, time zone | Determine eligible service dates; versioned with plan |
| FrequencyTarget | pattern ID, period start/end, desired/min/max headway, provenance | Positive headways; conflicting overlapping policies handled explicitly |
| Trip | trip ID, planVersionId, pattern ID, calendar/service applicability, scheduled start/end | One scheduled journey template, not actual work; times nondecreasing and occurrence order valid |
| ScheduledStopTime | trip ID, occurrence ID, scheduled arrival/departure offsets | Arrival <= departure; successive times monotonic; matches pattern occurrence order |
| VehicleBlock | block ID, planVersionId, ordered activities | Revenue trips, turnaround/recovery, repositioning where applicable; time and location compatible |
| BlockActivity | sequence, kind, start/end, origin/destination, optional trip reference | Revenue activity requires trip; recovery/repositioning may not reference one; no incompatible overlaps |
| Assignment | assignment ID, block ID, vehicle ID, service date or bounded interval, status | Available vehicle; no overlapping incompatible work for same vehicle and day; capacity/compatibility rules |
| PlanReview | review ID, reviewed version/hash, actor, decision, timestamp, reason, evidence | Approval cannot apply to changed content; rejection recorded |
| Publication | publication ID, approved version, effective context/dates, publisher/time | Only approved valid version; no ambiguous simultaneous publication in same context/period |
| PlanValidation | checked revision/hash, rules, issues/severity, timestamp | Invalid or stale validation blocks submission/publication |

The service plan owns the offered timetable; vehicle blocking is a separate planning layer. A block is a reusable pattern of work. Assignment makes a particular vehicle responsible for that work on a service date. The same block may be assigned to different buses on different dates. Within a validated plan and applicable date, each required scheduled trip occurrence must be covered exactly once by an eligible block/activity; multiple appearances across disjoint dates or versions are possible. If partial coverage is supported in draft, it is explicit and cannot masquerade as a complete published plan. The exact publication policy for unsupported/unserved patterns remains a review decision.

**Example (illustrative):** T001 08:00–08:25 A→B, 5 min recovery B, T004 08:30–08:55 B→A, 5 min recovery A, T007 09:00–09:25 A→B. A block groups these activities; an assignment selects BUS-001 on a given day. A different vehicle may execute the same block tomorrow. Non-overlap is necessary but not sufficient: if consecutive trips end/start at different terminals, required deadhead and turnaround must fit the gap.

### 5.3 Plan lifecycle

```mermaid
stateDiagram-v2
    [*] --> Draft
    Draft --> UnderReview: submit validated frozen revision
    UnderReview --> Draft: request changes / new draft revision
    UnderReview --> Approved: authorized review of exact snapshot
    Approved --> Published: authorized publication
    Published --> Archived: superseded or retired
```

A revision after rejection, approval or publication must retain the original reviewed snapshot. Implementation can use separate revisions under a version or create a new version; never overwrite approved/reviewed content or its evidence. Draft validation becomes stale when relevant inputs change. Publication and approval are separate actions and permissions; designated publisher is still open. An active run pins its plan snapshot; publishing a new plan does not change that run.

## 6. Optimization: OR-Tools CP-SAT (UC-03, UC-08)

The optimization module manages mathematical problem definition, job execution, independently checked candidates and decision evidence. The Python companion performs the solver computation. The mathematical model is not the same as the application's relational domain model.

```mermaid
classDiagram
    OptimizationJob "1" *-- "1" ProblemSnapshot
    OptimizationJob "1" --> "0..1" SolverResult
    ProblemSnapshot "1" *-- "1" ConstraintSet
    ProblemSnapshot "1" *-- "1" ObjectiveDefinition
    ServicePlanVersion "1" <-- "0..*" ProblemSnapshot : baseline or draft
    OptimizationJob "1" --> "0..*" CandidatePlan
    CandidatePlan "1" --> "0..*" Recommendation
    Recommendation "1" --> "0..*" RecommendationReview
    CandidatePlan "1" --> "0..*" CandidateValidation
```

| Concept | Main properties and responsibility |
|---|---|
| OptimizationJob | job ID, actor, purpose/problem type, created/started/finished, execution status, frozen input ID, cancellation/error |
| ProblemSnapshot | baseline/version or operational context, demand provenance, resources, horizon, eligible variables, engine/solver version, time limit, seed, input hash |
| ConstraintSet | hard constraints and soft requirements, units, bounds, assumptions; mandatory rules cannot be toggled off by UI |
| ObjectiveDefinition | objective terms, weights/priorities, scaling, units, sign, baseline convention; distinguish mathematical proxy from measured outcome |
| SolverResult | CP-SAT status, incumbent availability, objective/bound/gap if meaningful, runtime, diagnostics, solver logs/reference |
| CandidatePlan | immutable proposed schedule/resource/assignment changes, input and output fingerprints, independent feasibility evidence |
| Recommendation | candidate or operational decision evidence, scope, expected impact, resource delta, limitations, review status |
| RecommendationReview | actor, permission, decision, reason, timestamp, reviewed evidence/version |

Job lifecycle is separate from solver result: queued/running/succeeded/failed/cancelled describe execution; OPTIMAL/FEASIBLE/INFEASIBLE/UNKNOWN/MODEL_INVALID describe mathematical outcome. A job may finish normally with INFEASIBLE and no candidate. A feasible incumbent is not automatically optimal. MODEL_INVALID indicates a failed formulation. A candidate must pass independent application checks before adoption as a new draft. An approved recommendation cannot change an active service or enable unvalidated policies.

### 6.1 Planning problem families (proposed)

| Problem | Candidate decision variables | Typical constraints | Objective / measured evaluation |
|---|---|---|---|
| Fleet/frequency | integer buses and departures per pattern/time period | fleet limit, minimum coverage, capacity assumptions, resource availability | unmet-demand or waiting proxy, resource use; compare SUMO passenger outcomes |
| Timetable | integer departure times, trip selection | operating windows, stop order, headway limits, minimum service | deviation/regularity proxy; evaluate actual headways and demand |
| Vehicle blocking | assignment Boolean, ordered connections | trip coverage, no overlap, terminal/deadhead/recovery compatibility | fleet count, deadhead, utilization; validate execution |
| Terminal regulation | departure adjustment within allowed action set | readiness, vehicle reuse, clearances, policy and time limits | compare baseline/no-action to permitted alternatives |
| Intermediate holding | hypothetical hold at authorized stop | onboard cost, rear/front spacing, clearance and fresh causal features | experimental only; disabled for current validated policy |

Planning solvers are development targets, not already available just because terminal dispatch used CP-SAT. The prior additional-bus result came from offline screening then matched live SUMO tests; do not label it an optimal CP-SAT result. CP-SAT integer variables require explicit scaling for noninteger quantities. Objective weights and allowable bounds must be selected and tested before formulation. Do not promise that a waiting-time proxy minimizes actual passenger waiting.

### 6.2 Planning data flow

```mermaid
flowchart LR
    P[Draft or baseline] --> J[Freeze problem and constraints]
    J --> C[CP-SAT solve]
    C --> O{Feasible incumbent?}
    O -->|No| F[Record qualified outcome]
    O -->|Yes| V[Independent candidate validation]
    V -->|Invalid| F
    V -->|Valid| D[Candidate / new draft]
    D --> S[Optional matched SUMO evaluation]
    S --> R[Evidence / recommendation]
    D --> A[Manager review]
    R --> A
    A -->|Approved and published| N[Future operational plan]
```

For operational CP-SAT, the problem input is a frozen causal snapshot of the current run, not a mutable whole service plan. Model ETA can be advisory input when fresh and compatible. No command may be issued solely because solver returned a candidate; recheck policy, authority, expiry and current state. Fixed dispatch remains default, no physical control; no intermediate holding. Experimental regulation and future-bunching forecast availability remain limited by research evidence.

## 7. Simulation, execution and archive lifecycle (UC-04, UC-06)

```mermaid
classDiagram
    Scenario "1" *-- "1..*" ScenarioVersion
    ServicePlanVersion "1" <-- "0..*" ScenarioVersion : references
    ScenarioVersion "0..1" <-- "0..*" RunInputSnapshot : experimental source
    ServicePlanVersion "1" <-- "0..*" RunInputSnapshot : frozen reference
    SimulationRun "1" *-- "1" RunInputSnapshot
    SimulationRun "1" --> "0..*" TripExecution
    SimulationRun "1" --> "0..*" SimulatedVehicleInstance
    Trip "1" <-- "0..*" TripExecution : planned template
    SimulatedVehicleInstance "0..1" <-- "0..*" TripExecution : assigned work
    Vehicle "0..1" <-- "0..*" SimulatedVehicleInstance : mapped when physical
    SimulationRun "1" --> "0..*" RunValidation
    SimulationRun "1" --> "0..*" ArchiveReference
    OperatingContext "0..1" --> "0..1" SimulationRun : selected active run
```

| Concept | Properties / rules |
|---|---|
| Scenario / ScenarioVersion | scenario identity, immutable version, referenced plan, resource overrides, demand and traffic parameters, horizon, seed(s) and policy configuration; editable draft versions separate from runs |
| RunInputSnapshot | plan and network version/hash, mapping and resource manifest, hypothetical resources, demand/traffic definitions, simulation duration, clock mapping, seed, engine/model/policy versions, source/method and integrity references |
| SimulationRun | run ID, purpose OPERATIONAL or EXPERIMENTAL, source SUMO, input reference, requested/actual lifecycle, start/end wall time, simulation clock, failure reason, archive completeness and validation summary |
| OperatingContext | service context, selected published plan and service date, selected active operational run, permission/public-demo designation; never point to an experimental or replay run as active service |
| TripExecution | execution ID, run ID, planned trip ID, service occurrence/date, assigned vehicle instance, actual status and references to observed events |
| SimulatedVehicleInstance | run-scoped identity, resource reference, engine vehicle ID, physical master vehicle mapping optional, frozen capacity; extra hypothetical resource clearly labelled |
| RunValidation | run ID, criteria/version, counts, invariants, result, timestamp and evidence; invalid run excluded from validated comparisons |
| ArchiveReference | artifact ID, immutable content hash, size, schema/format, storage locator and verification status; no secrets embedded |

A run is a business record owned by Simulation. A SUMO process is an implementation resource that may fail or restart; its PID is not a domain identity. A trip execution may be scheduled but not yet assigned/inserted. At most one active vehicle instance executes a given trip execution at one time. A physical vehicle can execute multiple compatible trips; independent experimental runs may reuse the same master identity as an isolated simulated resource without reserving the physical fleet. A run-scoped mapping resolves SUMO engine IDs and vehicle rotations. No assumed global uniqueness of raw engine vehicle IDs across runs.

If scenario changes introduce trips not already present in a published plan, materialize the exact effective candidate plan snapshot (including additional trip definitions) before running; refer to those trip definitions, not nonexistent master trips. Do not silently edit the baseline plan. The choice of representing such scenario-only plans as draft plan versions or immutable effective run-plan artifacts is a technical modeling decision; either must retain the full input and traceable IDs.

### Run lifecycle

```mermaid
stateDiagram-v2
    [*] --> Created
    Created --> Initializing: start accepted
    Initializing --> Running: engine confirms ready
    Running --> Paused: pause confirmed
    Paused --> Running: resume confirmed
    Running --> Finalizing: natural end
    Paused --> Finalizing: supported normal finalization
    Finalizing --> Completed: validation and archive checks pass
    Created --> Cancelled: cancel before start
    Initializing --> Failed: startup error
    Initializing --> Cancelled: confirmed cancellation
    Running --> Failed: execution error
    Running --> Cancelled: confirmed abort
    Paused --> Failed: engine lost
    Paused --> Cancelled: confirmed abort
    Finalizing --> Failed: required checks fail
```

Distinguish requested command from acknowledged engine state, and process exit from validated completion. A failed archive can be reconciled by a controlled recovery/finalization attempt preserving the original run/evidence; do not relabel arbitrary failed runs as successful. Pause/stop/cancel semantics and recovery transitions must be specified at integration design. One active engine execution is a provisional default; queue/reject if busy, do not silently interrupt live service. No real-world run control in scope. Historical replay is not a run status.

## 8. Telemetry, prediction and operational regulation (UC-07, UC-08, UC-10)

### 8.1 Observation versus state

```mermaid
classDiagram
    SimulationRun "1" --> "0..*" VehicleObservation
    SimulatedVehicleInstance "1" <-- "0..*" VehicleObservation
    TripExecution "0..1" <-- "0..*" VehicleObservation
    TripExecution "1" --> "0..*" StopEvent
    PatternStopOccurrence "1" <-- "0..*" StopEvent
    StopEvent "1" --> "0..*" PassengerServiceEvent
    TripExecution "1" --> "0..*" EtaEstimate
    PatternStopOccurrence "1" <-- "0..*" EtaEstimate : target
    ModelReference "0..1" <-- "0..*" EtaEstimate
    VehicleObservation ..> VehicleState : derives
    StopEvent ..> ObservedHeadway : derives
    EtaEstimate ..> HeadwayForecast : derives
```

| Concept | Logical record / rules |
|---|---|
| VehicleObservation | observation ID, source and context/run, vehicle instance, optional trip execution (e.g. repositioning), simulation time, ingestion wall time, sequence, coordinates/CRS, speed with units, occupancy if known, route progress and quality flags |
| StopEvent | run/trip execution/stop occurrence, ARRIVAL or DEPARTURE (or normalized service-event representation), occurrence clock, identity/sequence, provenance; do not infer actual stop passage solely from scheduled time |
| PassengerServiceEvent | service event reference, counts boarded/alighted/denied where observed, occupancy before/after, demand provenance; optional anonymized synthetic passenger ledger for experiment conservation/analytics |
| VehicleState | current-state projection keyed by context/run and vehicle instance, latest observation, freshness/last-seen, active trip/next stop, derived schedule deviation and optional latest eligible ETA; rebuilt or marked unavailable after restart |
| EtaEstimate | estimate ID, target trip execution and occurrence, issued clock, expected arrival/remaining seconds, method (XGBOOST/HISTORICAL), model or estimator version, feature/reference provenance, validity/expiry and reason; store rejected attempts as qualified prediction records without displaying invalid numeric forecasts |
| ModelReference | model artifact/hash, feature schema and order, target (next/terminal), version, runtime and qualification metadata; frozen trained models not retrained by operations |
| ObservedHeadway | derived record/measurement at a common stop occurrence or explicitly compatible common service reference, ordered actual arrivals, interval, policy and quality |
| HeadwayForecast | derived evidence from compatible causal estimates, target reference, involved executions, forecast interval and issue clocks, validity/expiry, uncertainty where supported, model/source provenance |
| OperationalAction | run/context, trigger and evidence, policy/version, action/no-action outcome, requested/acknowledged execution status, actor/authority and clocks, expiry, failure reason |

Observations are immutable. Ingestion accepts an idempotent identity (source + context/run + observation/event identity); duplicate retries do not double count. Late records can enrich history but cannot replace newer current state. Distinguish observation time from ingestion time and from replay cursor. Missing coordinates, occupancy or ETA mean unknown, not zero. Mark a vehicle stale/inactive when warranted by clock/engine evidence; do not mistake a paused simulation for elapsed simulated time. Occupancy checks use frozen vehicle capacity and nonnegative counts; passenger event reconciliation uses run-specific demand and horizon. For real GPS in the future, passenger events and occupancy may be unavailable.

Current state is a derived projection, not a second Fleet entity. Speed, position and occupancy belong to the observation. Vehicle administrative availability belongs to Fleet; active execution status belongs to Operations. The UI joins these using identifiers. The TraCI collector retains source-specific causal feature extraction in Python rather than reimplementing it independently in Java. Prediction owns meaning, eligibility and display policy; it consumes eligible feature records and references to history. Telemetry owns storage/distribution of observations, not solver decisions.

### 8.2 Time and ETA rules

Use a service date and service-day offsets for planned service (GTFS may exceed 24:00); a separate run-local elapsed simulation clock in seconds; UTC instants for ingestion/audit wall time; and a separate replay cursor. A run snapshot records the service-day mapping if a UI displays time of day. Never subtract wall clock from simulation elapsed time. Each clock comparison is within a compatible context and basis. Store units explicitly and use one canonical convention for seconds, distance, speed and coordinates. Convert for presentation. A plan may define travel times but these are assumptions, not observed outcomes.

Valid ETA must target a known future stop occurrence on the current trip, with fresh and causal features and compatible clock. Keep scheduled arrival independent. Historical estimator only uses observations available at issue time; validate sufficiency and applicability. When unsupported, return unavailable. The prepared 73C script is not a confirmed validated fallback. No downstream all-stop ML promise. Store expiry policies and reasons so replay can reproduce what was known at a chosen time. Predicted arrival must be distinguishable from actual arrival; raw model inference parity does not prove forecast accuracy.

### 8.3 Bunching domain flow

```mermaid
flowchart TD
    A[Observed stop events] --> B[Observed headway measurement]
    C[Fresh compatible ETA records] --> D[Forecast headway]
    B --> E[Versioned regulation threshold policy]
    D --> E
    E --> F{Evidence indicates irregularity?}
    F -->|No or insufficient evidence| G[Normal or unknown, distinguish states]
    F -->|Yes| H[Alert with evidence and source]
    H --> I[Dispatcher investigation]
    I --> J{Policy permits evaluation?}
    J -->|No| K[Record no-action decision]
    J -->|Yes| L[Evaluate eligible CP-SAT alternatives]
    L --> M{Beneficial, authorized and still feasible?}
    M -->|No| K
    M -->|Yes| N[Permitted simulated recommendation / command]
    N --> O[Record acknowledged outcome]
    K --> O
```

For an observed headway, compare consecutive arrivals at the same compatible service reference. For a forecast, compare only estimates for the same reference/compatible pattern and clock with applicable validity. If overtaking changes predicted order, treat ordering explicitly, not negative headway as a valid interval. Never compare arbitrary next-stop ETA values from different target stops. Gap and bunching thresholds, uncertainty calibration, minimum forecast coverage and alert deduplication are policy decisions, not hard-coded in the domain. An alert can be raised with observed evidence only; missing forecast is unknown, not low risk. Neither observed nor predicted irregularity automatically authorizes a command. Fixed dispatch is default; terminal experimental regulation remains experimental; intermediate holding and physical commands disabled. Record no-intervention outcomes as meaningful decisions.

## 9. Incidents, alerts and public information (UC-09, UC-10)

```mermaid
classDiagram
    OperatingContext "1" --> "0..*" Alert
    OperatingContext "1" --> "0..*" Incident
    Incident "0..1" <-- "0..*" Alert : linked after investigation
    Incident "1" *-- "0..*" IncidentAction
    Incident "1" --> "0..*" ServiceAlert : optional public projection
    Incident "1" --> "0..*" AffectedServiceReference
    PublicServiceContext "1" --> "0..*" ServiceAlert : authorized display
```

| Concept | Definition |
|---|---|
| Alert | detected/reported warning, type, severity, evidence references, context, detected/acknowledged state; may never become an incident |
| Incident | managed operational problem, context/run, type/severity, location if known, affected service references, state, owner and timestamps |
| IncidentAction | immutable action or investigation note, actor, timestamp, previous/new state, rationale, optional linked command/result |
| AffectedServiceReference | typed ID referring to vehicle, trip execution, pattern, stop or network section in correct version/context |
| ServiceAlert | separate public message, affected service and validity interval, publication status, visibility, optional incident reference; excludes private staff notes |
| PublicServiceContext | published schedule/version, explicit permitted operational demo context and source labels; no arbitrary experiment selection by public user |

Incident lifecycle: detected/reported -> acknowledged -> investigating -> resolved -> closed. Reopening/escalation rules to confirm. Public alert publication is separate from incident lifecycle; not every internal warning becomes public. Manual incident reporting does not imply a traffic change in SUMO; only supported and authorized simulator commands can alter its environment. Public passenger queries are read-only projections: line/stop search, timetable, valid arrival estimate and occupancy if supported, public alerts. Anonymous access and local favourites remain proposed defaults. Do not persist a passenger profile or real passenger identity without a confirmed requirement. Simulated passenger ledgers are synthetic and remain private research/analytics data. All public simulated data clearly labelled.

## 10. Replay, analytics and evidence (UC-04, UC-11, UC-12)

| Concept | Definition / ownership |
|---|---|
| ReplaySession | ephemeral client/session selection of archived run and playback clock, pause/speed/seek; no new SUMO run and no commands |
| ReplaySnapshot | derived state at a selected clock from archived observations; distinguish exact observations from interpolation if used; ETA/history only from then-available data |
| MetricDefinition | metric name, version, units, population/denominator, time horizon, treatment of incomplete/missing records and calculation rules |
| MetricResult | run/reference, metric definition, scope (system/line/pattern/time), value or unavailable reason, counts, validation and computation provenance |
| ExperimentComparison | baseline and candidate run sets, matched seeds and comparison protocol, intentional differences, compatibility result, metrics, limits and evidence references |
| EvidenceReference | typed reference to immutable solver, offline replay or validated live SUMO result; method, input hashes and limitations preserved |

Analytics consumes authoritative data without mutating it. Comparing runs requires matched network, demand, traffic, horizon and measurement conventions except explicitly declared experimental differences. Include resource delta and seed variation. A partial or failed run is available for diagnostics but not labelled validated. The existing passenger time convention uses horizon-censored accrued waiting/riding; do not confuse it with completed-trip-only mean travel time. Prediction error (MAE) must join valid predictions to subsequently observed target stop events; report coverage denominator and method, not only accuracy on accepted predictions. Real GPS alone cannot establish synthetic passenger-demand KPIs.

Research handoff: the 72D live experiment is evidence of 843 additional passenger completions across three matched synthetic-demand seeds, 52 -> 54 buses, 225.63 seconds mean total accrued time reduction. It is not an equal-resource dispatch gain or proof of economic optimality. Preserve the archived results and method; do not fabricate results for additional scenarios. 73A verified exact frozen-model inference parity over 2,481 archived records; 73B verified live localhost prediction integration and baseline ledger parity for one seed. 73C remains not confirmed executed. See functional specification section 13 for archive IDs and limitations. Application data imports must be explicit, versioned and isolated from research collections.

## 11. Identity and authorization (UC-13)

```mermaid
classDiagram
    StaffUser "0..*" -- "0..*" Role : granted
    Role "0..*" -- "0..*" Permission : permits
    StaffUser "0..1" <-- "0..*" AuditEntry : actor
    StaffUser "1" <-- "0..*" PlanReview : reviewer
    StaffUser "1" <-- "0..*" Publication : publisher
    StaffUser "1" <-- "0..*" IncidentAction : human actor when applicable
```

StaffUser owns identity and account state; Role groups permissions; permissions gate operations server-side and may be context-specific. System actions may have a service identity rather than a human user, so actor references must support typed system actors (the final association above applies to human incident actions). Audit entries record actor, action, target type/ID, timestamp, outcome and relevant revision; avoid logging secrets. Staff deactivation blocks access without deleting historical audit identity. Administrator is not automatically an authorized timetable approver. The exact publisher role is unresolved. Password/auth provider, sessions, security implementation and permission schema are technical design decisions. Passenger access is read-only and anonymous by default, not a staff role granted to every visitor.

## 12. Cross-module interaction and data ownership

```mermaid
flowchart TD
    I[Identity permissions] --> S[Scheduling]
    N[Transport network] --> S
    F[Fleet] --> S
    S --> O[Optimization jobs and candidates]
    S --> R[Simulation lifecycle]
    O --> R
    R --> E[Python engine: SUMO / TraCI / XGBoost / CP-SAT]
    E --> T[Telemetry ingestion and archive]
    T --> V[Current vehicle state]
    T --> P[Prediction qualification]
    P --> L[Operations monitoring]
    V --> L
    L --> C[Incidents and regulation decisions]
    T --> A[Replay and analytics]
    P --> A
    R --> A
    S --> U[Public information projection]
    L --> U
    C --> U
    A --> O
```

Arrows represent logical information/workflow flow, not compile-time Java imports. No distributed service per module. A later module dependency graph must avoid cycles by defining public query/command interfaces and event contracts; e.g. Optimization reads a Scheduling snapshot and returns a candidate, Scheduling adopts it explicitly rather than both modules mutating the same plan. Operations may request a qualified optimization evaluation through a port; Simulation owns engine lifecycle. Use an application orchestrator for multi-module workflows where needed. Shared infrastructure contains generic IDs/time/error handling, not a giant shared domain model. Do not directly access another module's repository. Synchronous operations are ordinary Java calls; internal events can support decoupled projections. Durable archival requires retry/reconciliation, not just Spring events.

### Proposed authoritative storage boundary (not physical schema)

| Data | Authority |
|---|---|
| Staff accounts, roles, permissions and business audit | PostgreSQL / Identity |
| Network versions, line/stop/pattern definitions and ordered occurrences | PostgreSQL / Transport; large geometry artifacts referenced where appropriate |
| Fleet and availability | PostgreSQL / Fleet |
| Plans, versions, calendars, frequency targets, trips, blocks, assignments and review/publication | PostgreSQL / Scheduling |
| Optimization job lifecycle, candidate metadata, recommendations and approvals | PostgreSQL / Optimization; detailed solver artifacts in MongoDB/GridFS |
| Scenario and run lifecycle, pinned inputs and validation summary | PostgreSQL / Simulation; immutable artifacts and detailed evidence in MongoDB/GridFS |
| Operating context, execution identities and authoritative business action state | PostgreSQL / Operations (proposed); detailed execution observations in MongoDB |
| Vehicle telemetry, observed stop/passenger events, prediction records, detailed engine/control evaluations | MongoDB / Telemetry, Prediction, Simulation and Operations by logical ownership |
| Incident lifecycle, business actions and public service alerts | PostgreSQL / Incidents |
| Models, research bundles, SUMO inputs/outputs and archive references | MongoDB GridFS artifact bytes; PostgreSQL business reference when linked to a run/job |
| Metrics, historical snapshots and comparison detail | MongoDB-derived evidence / Analytics; business comparison metadata placement to finalize |
| Latest vehicle state, forecast/route-ladder views, replay cursor | In-process or rebuildable read projections; not independent truth |

Use stable IDs across both databases; no cross-database foreign keys or assumed atomic commits. On ingestion, validate context and references against frozen run mappings. On finalization, verify archive manifest/hash/completeness and only then mark the run completed/validated in PostgreSQL. Persist an explicit intermediate/failure state when one store fails. Retry idempotently; reconcile interrupted finalization from durable metadata. Preserve critical records; bounded queues must expose dropped/incomplete data. PostgreSQL owns lifecycle even if MongoDB stores a snapshot of it as evidence. Retention and indexing strategies belong to technical architecture. No Redis/Kafka/Eureka/API gateway introduced without a concrete need.

## 13. Global invariants and traceability

| Check | Requirements / use case | Domain responsibility |
|---|---|---|
| Unique, version/context-aware identity | BR-01, NET-05, TEL-02; UC-01/06 | Transport, Scheduling, Simulation, Telemetry |
| No incompatible overlapping assignments; location/recovery feasible | BR-02, SCH-07/08, AT-03; UC-02 | Scheduling + Fleet availability contract |
| Approval before publication; review exact snapshot | BR-03/12, SCH-09/10, AUTH-05, AT-04; UC-05 | Scheduling + Identity |
| Historical inputs frozen | BR-04, SIM-11/14, HIS-10; UC-04/06/11 | Simulation + versioned plan/network references |
| Operational/experimental/replay isolation | BR-05/13/14, TEL-10, AT-14; UC-04/06/10/11 | Simulation, Operations, Public projection, Replay |
| Missing information is unknown | BR-06, OPS-09, ETA-08; UC-07/10 | Telemetry + Prediction |
| Causal feature and historical replay validity | BR-07, ETA-03, TEL-09; UC-07/08/11 | Prediction + Telemetry/Replay |
| Prediction failure independent of execution | BR-08, AT-08; UC-07 | Prediction + Simulation |
| Experimental policy never auto-promoted | BR-09/16, OPT-10, OPS-12; UC-03/08 | Optimization + Operations + policy gate |
| Unsupported/unserved patterns explicit | BR-10, NET-09, AT-02; UC-01/02 | Transport + Scheduling |
| Failed/incomplete run not validated | BR-11, SIM-12/15, TEL-12; UC-04/06 | Simulation + Telemetry |
| Scheduled/actual/predicted separate | BR-15, ETA-07; UC-07/10 | Scheduling + Telemetry + Prediction |
| No physical command | BR-16; UC-06/08/09 | Simulation/Operations policy and permissions |
| Replay leaves original observations unchanged | BR-13, HIS-04/05, AT-11; UC-11 | Replay |
| Private operations excluded from public projection | BR-14, PUB-10, AT-01/13; UC-10/13 | Public information + Identity |
| Solver outcome and independent validation explicit | OPT-01–10; UC-03 | Optimization |
| Matched evidence, resource delta and denominators | ANA-08/09, AT-10/12; UC-04/12 | Analytics |

Minimum domain tests (planned): repeated stops in a loop; service-day offsets past midnight; same trip on two dates and two runs; same vehicle used across compatible sequential trips; overlapping or terminal-incompatible blocks rejected; availability changed before launch; draft revised after review; concurrent publication conflict; hypothetical extra fleet isolated from master inventory; infeasible/unknown solver has no approved candidate; candidate fails independent checks; simulation startup/cancel/archive failures; late/duplicate observation does not regress state or counts; paused clock vs wall time; same-stop compatible forecast versus mismatched-target estimates; missing ETA does not disrupt service; experimental observation cannot enter public operational context; no holding/physical commands; replay uses no future observations; comparison rejects unmatched demand unless explicitly qualified; staff deactivation preserves audit. These complement AT-01–14, not evidence of executed tests.

## 14. Open decisions and implementation handoff

| Topic | Proposed starting assumption / unresolved question |
|---|---|
| Organization | One organization; multi-tenancy not implemented or approved |
| Version model | Stable business IDs plus version-scoped definitions; precise revision/approval mechanics and effective-date overlap rules to finalize |
| Calendar | GTFS service-day semantics and local time zone; initial demo run-to-day mapping and exceptional dates to define |
| Assignment | Block-level day/interval assignment; support split/reassignment only after precise operational rules |
| Unserved patterns | Retain explicit coverage/mapping reasons; define when a partially served plan may be published |
| Simulation capacity | One active execution provisional; queue vs reject, pacing, restart and pause/stop semantics to design |
| Public context | Anonymous demo, local favourites; define selection and expiration of public run and language scope |
| Optimization | General planning solver not built; objective weights, supported decision variables, feasibility/acceptance and resource costs to specify |
| Bunching | Thresholds, common reference eligibility, uncertainty, alert hysteresis/deduplication to validate |
| Prediction | Frozen 21/24-feature models; fallback accuracy and 73C execution not confirmed; no universal downstream ETA |
| Command policy | Fixed default, experimental dispatch; no intermediate holding or real commands; exact permitted simulated commands and authority to confirm |
| Persistence | Physical PostgreSQL/MongoDB schemas, ID format, transaction boundary, indexing, storage retention, backup/reconciliation to design |
| Security | Exact approval/publication permissions, authentication provider and authorization contracts to confirm |
| UX | Staff planning matrix and block Gantt, dispatcher map/route ladder, simulation comparison, replay timeline, passenger stop arrivals; wireframes next |

### Next deliverable: UI/UX and interaction design

Use domain model to produce screens and user journeys, not one page per entity. Planning uses frequency targets, timetable matrix, blocks, conflict details, CP-SAT objective/constraint inputs and candidate comparisons. Dispatcher uses current fleet state, route ladder, same-target headway evidence, alerts and qualified ETA. Manager uses reviewed plan version, approval, resource deltas and matched evidence. Public users see only authorized service projections. Replay shares map components but uses separate read-only context. After UI/UX, finalize technical architecture, database schemas and contracts; initialize repository and implement incrementally. No application code has been created by this phase.

### Baseline sources and design status

The functional and use-case documents are the normative project references. Their industry references (Transmodel, GTFS, MBTA Skate, TfL, TransLink and others) inform terminology; this document is not a new standards-compliance assessment. All class diagrams, aggregate boundaries, field lists, versioning mechanics and storage suggestions are proposed logical designs derived from those requirements. They remain subject to review; do not silently change the baseline or claim production deployment. No external standards verification or software implementation was performed in this modeling phase.
