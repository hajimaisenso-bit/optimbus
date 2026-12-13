# CasaTransit — Physical database design

**Version:** 0.1 | **Date:** 2026-12-06 | **Status:** proposed implementation baseline; not applied to any database.

## 1. Scope and source alignment

Companion to `transport-functional-specification-v0.2.md` (§7, §10–14), `transport-use-case-specification-v0.1.md` (UC-01–13, SF-01–05), `transport-domain-model-v0.1.md` (§3–14) and `transport-technical-architecture-v0.1.md` (ADR-03/05/06/07/08/09/11, §4–9, §12–15). The mounted originals were inspected; the 73B source and functional archive handoff were checked for migration semantics. No original specification is modified. This is a physical design with field types, keys, constraints and example queries/DDL, not a complete executable migration set. UI styling remains open.

Keep one Spring Boot modular monolith, one private Python computational companion, one Angular application, PostgreSQL and MongoDB. Spring owns business state and database writes; Python owns computation and durable delivery spool. No additional broker, distributed transaction, microservice or database is required. No physical vehicle commands, driver management, passenger accounts, payroll, payment or general multimodal journey planning. One organization and one active SUMO execution are provisional defaults. All examples are fictional unless explicitly identified as archived evidence.

## 2. Storage decisions and conventions

| Decision | Proposed implementation |
|---|---|
| SQL organization | One `casatransit` database; schemas identity, transport, fleet, scheduling, optimization, simulation, operations, prediction, incidents, analytics, integration. Flyway ordered migrations; Hibernate validate, not update/create-drop. |
| Mongo organization | Separate `casatransit_app` database; ordinary document collections with validators and unique deterministic event IDs; do not write to research collections. |
| IDs | Application-generated UUID (SQL uuid, Mongo canonical lowercase UUID string). External GTFS/SUMO identifiers are text and mapped, never the universal PK. Artifact content hash lowercase SHA-256 hex. |
| Time | SQL timestamptz for UTC instants, date for service date, integer seconds from service-day midnight (including >86400); run event elapsed time integer milliseconds (lossless for current whole-second observations). Store service zone `Africa/Casablanca`, explicitly pinned service-origin instant and clock mapping. Mongo BSON Date for captured/received instants; Int64 for run clock and sequence. Never compare sim and wall clocks directly. |
| Numeric values | SI speed m/s, distance meters, capacity integer; geography WGS84 longitude/latitude; SQL double precision for coords, finite-range checks; CP-SAT integer coefficients/units; exact counts bigint where aggregation warrants; solver objective values double only with scale/unit metadata. |
| Nullability | Every field required unless marked `?`; absence/unknown not zero. BSON optional fields omitted or explicitly null under schema. No fabricated measurements. |
| Versions | Mutable business roots have `revision bigint` starting 0 and optimistic concurrency; explicit version IDs and hashes for frozen content. Revisions are not release numbers. |
| Deletion | Archive/deactivate referenced records; FK RESTRICT by default, no broad cascades; draft cleanup explicitly transactional. Audit and immutable evidence append-only. |
| Structured configuration | SQL jsonb only for bounded versioned configs, diagnostics or extensible metadata; relational constraints/relationships stay typed. Large artifacts in GridFS. |
| Runtime state | In-memory projection keyed by context/run and vehicle instance. Recover from Mongo; no durable duplicate live vehicle master. |

SQL field notation: `u` uuid; `s` text; `i` integer; `l` bigint; `ts` timestamptz; `d` date; `f` double precision; `b` boolean; `j` jsonb; `h` char(64) SHA-256; `?` nullable. Every listed PK is non-null, unique; named references mean FK to named SQL table unless explicitly cross-store. `UQ` unique constraint. Index list includes FK lookup indexes where relevant, excluding duplicate PK/UQ indexes. `created_at`/`updated_at` and `revision` required on mutable aggregate roots unless not applicable; append-only records have creation/recorded time, never an update revision. All status codes stored as text with CHECK or controlled lookup; final allowed lists below. Application-level constraints run under correct locks and independent validations; DDL alone does not guarantee domain correctness. All index columns listed in query order.

## 3. Architecture and overall ERD

```mermaid
flowchart TB
  UI[Angular] --> J[Spring Boot]
  J --> P[(PostgreSQL business state)]
  J --> M[(MongoDB evidence and GridFS)]
  J --> E[Python supervisor]
  E --> W[SUMO or CP-SAT worker / XGBoost]
  W --> S[Durable spool]
  S --> J
  J --> UI
```

```mermaid
erDiagram
  NETWORK_VERSION ||--o{ ROUTE_PATTERN : contains
  ROUTE_PATTERN ||--|{ PATTERN_STOP : orders
  STOP_DEFINITION ||--o{ PATTERN_STOP : referenced_by
  SERVICE_PLAN ||--|{ PLAN_VERSION : versions
  NETWORK_VERSION ||--o{ PLAN_VERSION : pins
  PLAN_VERSION ||--o{ TRIP : defines
  ROUTE_PATTERN ||--o{ TRIP : follows
  TRIP ||--|{ SCHEDULED_STOP_TIME : contains
  PATTERN_STOP ||--o{ SCHEDULED_STOP_TIME : targets
  PLAN_VERSION ||--o{ VEHICLE_BLOCK : defines
  VEHICLE_BLOCK ||--|{ BLOCK_ACTIVITY : contains
  TRIP o|--o{ BLOCK_ACTIVITY : referenced_by
  VEHICLE_BLOCK ||--o{ ASSIGNMENT : allocated
  VEHICLE ||--o{ ASSIGNMENT : performs
  PLAN_VERSION ||--o{ SIMULATION_RUN : frozen_input
  SIMULATION_RUN ||--o{ VEHICLE_INSTANCE : contains
  SIMULATION_RUN ||--o{ TRIP_EXECUTION : contains
  TRIP ||--o{ TRIP_EXECUTION : planned_as
  VEHICLE_INSTANCE o|--o{ TRIP_EXECUTION : executes
```

Cardinalities depict valid plans/patterns. Drafts may have incomplete children; validate at submission/freeze. Explicitly non-cascading history. Mongo collections reference SQL IDs logically; diagram does not imply database-enforced cross-store FK.

## 4. PostgreSQL data dictionary

### 4.1 Identity — AUTH / UC-13

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `identity.staff_user` | `id u PK`, `username s`, `email s?`, `display_name s`, `password_hash s`, `status s`, `last_login_at ts?`, `locale s`, `created_at ts`, `updated_at ts`, `revision l` | UQ normalized username; email UQ if supplied/normalized; ACTIVE/DISABLED; adaptive password hash only. |
| `identity.role` | `id u PK`, `code s UQ`, `name s`, `description s?`, `revision l` | Seed ADMIN, PLANNER, DISPATCHER, MANAGER; no default manager rights for admin. |
| `identity.permission` | `id u PK`, `code s UQ`, `description s` | Fine-grained codes, e.g. PLAN_REVIEW, PLAN_PUBLISH, RUN_START; exact mapping pending. |
| `identity.user_role` | `user_id u FK staff_user`, `role_id u FK role`, `granted_at ts`, `granted_by u? FK staff_user`; composite PK user_id,role_id | Reverse index role_id,user_id. |
| `identity.role_permission` | `role_id u FK role`, `permission_id u FK permission`; composite PK | Reverse index permission_id,role_id. |
| `identity.audit_entry` | `id u PK`, `actor_kind s`, `actor_user_id u? FK staff_user`, `service_actor s?`, `action s`, `target_type s`, `target_id u?`, `target_revision l?`, `recorded_at ts`, `outcome s`, `request_id s`, `details j` | Exactly one actor reference consistent with HUMAN/SYSTEM; index target_type,target_id,recorded_at; actor_user_id,recorded_at. No password/session/token or raw sensitive payload. |

Initial sessions use Spring Security same-origin session cookies, CSRF and server-side permission checks. In-memory session store is acceptable for development (restart logs staff out); persistent JDBC sessions only if continuity becomes a requirement, using Spring Session's official schema. Account deactivation must revoke/invalidate active authorization. Anonymous public access does not create staff roles or stored passenger identities.

### 4.2 Transport — NET / UC-01

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `transport.source_dataset` | `id u PK`, `source_key s UQ`, `name s`, `origin_uri s?`, `license_note s?`, `created_at ts` | External ID namespace; don't assume global uniqueness. |
| `transport.network_version` | `id u PK`, `dataset_id u FK source_dataset`, `version_no i`, `parent_id u? FK network_version`, `status s`, `source_sha h`, `snapshot_sha h?`, `geometry_artifact_id u? FK integration.artifact`, `created_at ts`, `frozen_at ts?`, `revision l` | UQ dataset_id,version_no; DRAFT/FROZEN/ARCHIVED; parent same dataset, hash required when frozen. |
| `transport.line_identity` | `id u PK`, `dataset_id u FK source_dataset`, `external_route_id s` | UQ dataset_id,external_route_id. |
| `transport.stop_identity` | `id u PK`, `dataset_id u FK source_dataset`, `external_stop_id s` | UQ dataset_id,external_stop_id. |
| `transport.line_definition` | `id u PK`, `network_version_id u FK network_version`, `line_id u FK line_identity`, `public_code s`, `name s`, `color_hex s?` | UQ network_version_id,line_id; UQ id,network_version_id for composite FK. Index network_version_id,public_code. |
| `transport.stop_definition` | `id u PK`, `network_version_id u FK network_version`, `stop_id u FK stop_identity`, `name s`, `lon f`, `lat f`, `parent_stop_definition_id u?`, `location_type s?` | UQ network_version_id,stop_id; UQ id,network_version_id; composite self FK same version; lon [-180,180], lat [-90,90], finite. Index network_version_id,name. |
| `transport.route_pattern` | `id u PK`, `network_version_id u`, `line_definition_id u`, `external_pattern_key s`, `direction_code s?`, `headsign s?`, `geometry_ref s?`, `geometry_sha h?` | FK (line_definition_id,network_version_id) to line_definition; UQ network_version_id,external_pattern_key and id,network_version_id; shape reference pins immutable geometry. |
| `transport.pattern_stop` | `id u PK`, `network_version_id u`, `pattern_id u`, `stop_definition_id u`, `sequence i`, `pickup_rule s?`, `dropoff_rule s?`, `distance_from_start_m f?` | composite FKs to pattern and stop version; UQ pattern_id,sequence and id,pattern_id; sequence >=0; repeated physical stops legal. Index stop_definition_id,pattern_id. |
| `transport.executability_assessment` | `id u PK`, `pattern_id u FK route_pattern`, `engine_network_sha h`, `mapping_sha h`, `status s`, `reasons j`, `checked_at ts`, `validator_version s` | SUPPORTED/UNSUPPORTED/UNKNOWN; index pattern_id,checked_at DESC; no implication of scheduled service. |
| `transport.import_report` | `id u PK`, `dataset_id u FK source_dataset`, `network_version_id u? FK network_version`, `source_sha h`, `status s`, `counts j`, `warnings j`, `errors j`, `report_artifact_id u? FK integration.artifact`, `created_at ts` | Index dataset_id,source_sha; repeated imports can have distinct report records; only valid complete version can freeze. |

All definition/identity rows must match dataset namespace via composite FKs or transactional validator; no editing frozen definitions. Copy or construct new version before modification. At least two ordered occurrences for a usable pattern. Geometry may be small bounded GeoJSON in an immutable artifact; large road network/mapping files remain content-addressed artifacts. No need for PostGIS initially: 3 lines/8 patterns and simple bounding-box queries. Evaluate PostGIS if spatial joins, snapping or coverage analysis are implemented; a real map still works with GeoJSON without PostGIS. GTFS validator validates feed, separate SUMO executability assessment validates road connectivity. Unsupported and unserved are different facts.

### 4.3 Fleet — FLT / UC-02

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `fleet.vehicle_type` | `id u PK`, `code s UQ`, `name s`, `capacity i`, `description s?`, `revision l` | capacity >0; type changes do not alter frozen run capacities. |
| `fleet.vehicle` | `id u PK`, `fleet_code s UQ`, `vehicle_type_id u FK vehicle_type`, `capacity_override i?`, `administrative_status s`, `created_at ts`, `updated_at ts`, `revision l` | positive override, AVAILABLE/UNAVAILABLE/MAINTENANCE/RETIRED; index status,type. |
| `fleet.availability_window` | `id u PK`, `vehicle_id u FK vehicle`, `start_at ts`, `end_at ts`, `status s`, `reason s?`, `created_at ts`, `revision l` | start<end; non-overlapping override windows per vehicle (or explicit conflict rejection); index vehicle_id,start_at,end_at. |

Inventory is not live GPS. No new physical fleet rows for hypothetical scenario resources. Fleet availability and capacity rechecked at assignment, publication and launch; frozen snapshots retain capacity and availability assumptions.

### 4.4 Scheduling — SCH / UC-02, UC-05

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `scheduling.service_plan` | `id u PK`, `name s`, `description s?`, `created_by u FK identity.staff_user`, `created_at ts`, `revision l` | Logical plan identity; not a single mutable timetable. |
| `scheduling.plan_version` | `id u PK`, `plan_id u FK service_plan`, `network_version_id u FK transport.network_version`, `version_no i`, `parent_id u? FK plan_version`, `status s`, `snapshot_sha h?`, `created_by u FK identity.staff_user`, `created_at ts`, `frozen_at ts?`, `revision l` | UQ plan_id,version_no and id,network_version_id; parent same plan; DRAFT/UNDER_REVIEW/APPROVED/PUBLISHED/ARCHIVED; frozen hash pins all planning contents. |
| `scheduling.service_calendar` | `id u PK`, `plan_version_id u FK plan_version`, `external_service_id s`, `start_date d?`, `end_date d?`, `weekday_mask i`, `timezone s` | UQ plan_version_id,external_service_id and id,plan_version_id; mask 0..127; date pair both null or both present and ordered; supports exception-only GTFS. |
| `scheduling.calendar_exception` | `calendar_id u FK service_calendar`, `service_date d`, `exception_type s`; composite PK | ADDED/REMOVED; exception overrides base calendar. |
| `scheduling.frequency_target` | `id u PK`, `plan_version_id u`, `calendar_id u`, `network_version_id u`, `pattern_id u`, `start_s i`, `end_s i`, `target_headway_s i`, `minimum_headway_s i?`, `maximum_headway_s i?` | FK plan/version, calendar/version and pattern/network; end>start>=0; positive headways and coherent bounds; validate conflicting bands per calendar/pattern. |
| `scheduling.trip` | `id u PK`, `plan_version_id u`, `network_version_id u`, `pattern_id u`, `calendar_id u`, `external_trip_key s`, `headsign s?`, `start_s i`, `end_s i` | composite FKs plan/version, pattern/network, calendar/version; UQ plan_version_id,external_trip_key; UQ id,plan_version_id,pattern_id; UQ id,plan_version_id; end>=start>=0; indexes plan_version_id,pattern_id,start_s and calendar_id,start_s. |
| `scheduling.scheduled_stop_time` | `id u PK`, `trip_id u`, `plan_version_id u`, `pattern_id u`, `pattern_stop_id u`, `arrival_s i?`, `departure_s i?`, `timepoint b` | composite FKs trip/plan/pattern and pattern_stop/pattern; UQ trip_id,pattern_stop_id; nonnegative when supplied, departure>=arrival; index pattern_stop_id,departure_s; usable executable trip requires fully resolved times. |
| `scheduling.vehicle_block` | `id u PK`, `plan_version_id u FK plan_version`, `block_code s`, `calendar_id u`, `required_type_id u? FK fleet.vehicle_type`, `minimum_capacity i?` | composite calendar/plan FK; UQ plan_version_id,block_code; UQ id,plan_version_id. |
| `scheduling.block_activity` | `id u PK`, `block_id u`, `plan_version_id u`, `sequence i`, `kind s`, `trip_id u?`, `start_s i`, `end_s i`, `origin_stop_id u? FK transport.stop_definition`, `destination_stop_id u? FK transport.stop_definition` | composite block/plan and trip/plan FK; UQ block_id,sequence; REVENUE/RECOVERY/DEADHEAD; revenue requires trip; others forbid trip; positive interval (zero recovery omitted); validate trip assigned at most once on applicable date, matched calendar, locations and times. |
| `scheduling.assignment` | `id u PK`, `plan_version_id u`, `block_id u`, `vehicle_id u FK fleet.vehicle`, `service_date d`, `start_at ts`, `end_at ts`, `status s`, `created_at ts`, `revision l` | FK block/plan; interval [start,end); DRAFT/RESERVED/RELEASED; partial UQ plan_version_id,block_id,service_date WHERE status IN (DRAFT,RESERVED) for initial unsplit model; index vehicle_id,start_at; active reservation overlap guard below. |
| `scheduling.plan_review` | `id u PK`, `plan_version_id u FK plan_version`, `reviewed_revision l`, `snapshot_sha h`, `reviewer_id u FK identity.staff_user`, `decision s`, `reason s?`, `created_at ts` | APPROVE/REQUEST_CHANGES; index plan_version_id,created_at; exact reviewed content; no approval inherited by changed draft. |
| `scheduling.publication` | `id u PK`, `plan_version_id u FK plan_version`, `plan_id u FK service_plan`, `effective_from d`, `effective_to d?`, `status s`, `published_by u FK identity.staff_user`, `published_at ts`, `snapshot_sha h` | effective date range half-open; ACTIVE/SUPERSEDED/WITHDRAWN; UQ plan_version_id for initial publication policy; plan ownership and overlapping published coverage checked transactionally; index plan_id,effective_from. |

Multiple GTFS service calendars can exist in one plan version. Day-specific assignment must match the block calendar; publication reserves physical vehicles only for materialized assignment days. Draft/candidate overlaps are allowed to investigate alternatives, but within one draft/date conflicts are reported. Publishing requires full assignments for executable selected operating dates (or explicit limited demo scope), valid route and block feasibility, approved exact hash, authorized publisher. Lock plan revision while editing child records; compute canonical hash over ordered, normalized children at submission; on return to draft clear prior approval eligibility and bump revision. Freeze approved/published content. Never edit the published schedule to reflect actual departures. Future trip generation and arbitrary timetable optimization are not existing capabilities.

```mermaid
erDiagram
  SERVICE_PLAN ||--|{ PLAN_VERSION : versions
  PLAN_VERSION ||--o{ SERVICE_CALENDAR : calendars
  SERVICE_CALENDAR ||--o{ CALENDAR_EXCEPTION : exceptions
  SERVICE_CALENDAR ||--o{ TRIP : operates
  PLAN_VERSION ||--o{ VEHICLE_BLOCK : work
  VEHICLE_BLOCK ||--|{ BLOCK_ACTIVITY : activities
  TRIP o|--o{ BLOCK_ACTIVITY : revenue
  TRIP ||--|{ SCHEDULED_STOP_TIME : schedule
  VEHICLE_BLOCK ||--o{ ASSIGNMENT : dates
  VEHICLE ||--o{ ASSIGNMENT : resources
  PLAN_VERSION ||--o{ PLAN_REVIEW : decisions
  PLAN_VERSION ||--o{ PUBLICATION : releases
```

#### Critical database constraint example (not full migration)

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE scheduling.assignment
  ADD CONSTRAINT assignment_valid_interval CHECK (start_at < end_at),
  ADD CONSTRAINT reserved_vehicle_no_overlap
  EXCLUDE USING gist (
    vehicle_id WITH =,
    tstzrange(start_at, end_at, '[)') WITH &&
  ) WHERE (status = 'RESERVED');
```

This guards overlapping real reservations across versions and dates, including trips after midnight. Release superseded reservations and reserve replacement in one SQL transaction; failed insert rolls everything back. Keep old assignment rows for evidence. Use row locks in stable vehicle-ID order to protect availability changes and assignment operations. Adjacent intervals allowed only if location, deadhead and minimum turnaround are satisfied by separate validation. SQL range exclusion does not establish physical feasibility. If extension unavailable, use serialized vehicle locks and explicit overlap query until installed/tested. See PostgreSQL range documentation [R1].

### 4.5 Optimization — OPT / UC-03, UC-08

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `optimization.problem_snapshot` | `id u PK`, `problem_type s`, `plan_version_id u FK scheduling.plan_version`, `plan_revision l`, `input_sha h`, `snapshot_artifact_id u FK integration.artifact`, `constraint_set j`, `objective_definition j`, `schema_version i`, `created_at ts` | immutable; PLANNING_TRIP_SELECTION / VEHICLE_BLOCKING / TERMINAL_REGULATION; additional families after validation; bounded configs with integer units/weights, limits, required constraints, solver seed/workers; index input_sha. Operational problem references run context in snapshot and job. |
| `optimization.job` | `id u PK`, `problem_id u FK problem_snapshot`, `requested_by u? FK identity.staff_user`, `run_id u? FK simulation.run`, `status s`, `created_at ts`, `started_at ts?`, `finished_at ts?`, `error_code s?`, `revision l` | QUEUED/RUNNING/COMPLETED/FAILED/CANCELLED; lifecycle distinct from solver status; index status,created_at and problem_id. |
| `optimization.solver_result` | `id u PK`, `job_id u FK job UQ`, `solver_status s`, `solver_version s`, `objective_value f?`, `best_bound f?`, `objective_scale s?`, `wall_duration_ms l`, `diagnostics j`, `result_artifact_id u? FK integration.artifact`, `created_at ts` | OPTIMAL/FEASIBLE/INFEASIBLE/UNKNOWN/MODEL_INVALID; cancellation recorded in job; finite metrics, no candidate automatically on unsuccessful outcome. |
| `optimization.candidate_plan` | `id u PK`, `job_id u FK job`, `candidate_no i`, `candidate_sha h`, `candidate_artifact_id u FK integration.artifact`, `validation_status s`, `validation_artifact_id u? FK integration.artifact`, `draft_plan_version_id u? FK scheduling.plan_version`, `created_at ts`, `revision l` | UQ job_id,candidate_no; independent validation; new draft only, cannot mutate source plan. |
| `optimization.recommendation` | `id u PK`, `job_id u? FK job`, `candidate_id u? FK candidate_plan`, `context_id u? FK operations.operating_context`, `kind s`, `policy_version s`, `status s`, `evidence_artifact_id u? FK integration.artifact`, `evidence_event_ids j`, `expires_sim_ms l?`, `created_at ts`, `revision l` | kind PLANNING/REGULATION; require proper candidate/context; no physical command, no automatic promotion. |
| `optimization.recommendation_review` | `id u PK`, `recommendation_id u FK recommendation`, `reviewer_id u FK identity.staff_user`, `decision s`, `reason s?`, `created_at ts` | index recommendation_id,created_at; review not equivalent to command applied or plan published. |

Candidate solution artifact stores variable assignments, integer time basis, objective terms, bounds and diagnostics. SQL stores the lifecycle and authoritative candidate metadata. Mongo stores detailed solver/control evidence; no second mutable job status. Fleet expansion 72D is live simulation evidence, not proof a general planning CP-SAT solver already exists. Hard constraints never silently relaxed. Objective proxies cannot be displayed as simulated wait savings.

### 4.6 Simulation — SIM / UC-04, UC-06

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `simulation.scenario` | `id u PK`, `name s`, `description s?`, `created_by u FK identity.staff_user`, `created_at ts`, `revision l` | Logical experiment identity. |
| `simulation.scenario_version` | `id u PK`, `scenario_id u FK scenario`, `version_no i`, `plan_version_id u FK scheduling.plan_version`, `configuration j`, `config_sha h`, `input_artifact_id u FK integration.artifact`, `created_at ts` | UQ scenario_id,version_no; immutable; demand, incident config, resource delta, dispatch policy and horizon pinned. |
| `simulation.run` | `id u PK`, `purpose s`, `plan_version_id u FK scheduling.plan_version`, `scenario_version_id u? FK scenario_version`, `status s`, `seed l`, `service_date d`, `timezone s`, `service_origin_at ts?`, `horizon_ms l`, `policy_version s`, `requested_by u? FK identity.staff_user`, `created_at ts`, `started_at ts?`, `finished_at ts?`, `failure_code s?`, `revision l` | OPERATIONAL/EXPERIMENTAL/IMPORTED_HISTORY (imported non-live); status CREATED/INITIALIZING/RUNNING/PAUSED/FINALIZING/VALIDATING/COMPLETED/FAILED/CANCELLED; positive horizon; index purpose,status,created_at. Imported history cannot become live. |
| `simulation.run_input_snapshot` | `run_id u PK FK run`, `snapshot_sha h`, `manifest_artifact_id u FK integration.artifact`, `plan_snapshot_sha h`, `network_sha h`, `demand_sha h`, `engine_build s`, `engine_versions j`, `clock_mapping j`, `resource_manifest j`, `created_at ts` | frozen before start; exact plan/calendar/vehicle instances and constraints; pin model/policy hashes in manifest. Large manifests referenced. |
| `simulation.execution_attempt` | `id u PK`, `run_id u FK run`, `attempt_no i`, `token_digest h`, `engine_instance s?`, `state s`, `last_heartbeat_at ts?`, `last_ack_sequence l`, `final_sequence l?`, `created_at ts`, `finished_at ts?`, `revision l` | UQ run_id,attempt_no and id,run_id; sequences start 1, ack 0 initially; one active attempt per run; token secret not stored raw; no transparent midpoint resume. Failed execution rerun is a new run. |
| `simulation.execution_slot` | `slot_key s PK`, `run_id u? FK run UQ`, `attempt_id u? FK execution_attempt`, `reserved_at ts?`, `revision l` | Seed SUMO slot; SQL row lock before reserve; release only after process termination or fenced reconciliation; one active initial. Never release merely because heartbeat missing. |
| `simulation.run_validation` | `id u PK`, `run_id u FK run`, `attempt_id u FK execution_attempt`, `validator_version s`, `status s`, `check_summary j`, `report_artifact_id u? FK integration.artifact`, `checked_at ts` | PASS/FAIL/INCOMPLETE; index run_id,checked_at; no completed validation before archive verification. |
| `simulation.run_archive` | `id u PK`, `run_id u FK run`, `attempt_id u FK execution_attempt`, `artifact_id u FK integration.artifact`, `kind s`, `manifest_sha h`, `verified_at ts`, `expected_counts j`, `final_sequence l` | UQ run_id,attempt_id,kind; distinguish COMPLETE/PARTIAL archive kinds. FK attempt belongs to run. |

Imported history uses source-derived frozen identities and explicit provenance, not an active supervisor slot. Exact service origin mapping handles service days beyond midnight and timezone offsets; no reconstructed times if original service origin is unknown (import metadata marked unavailable; do not assign invented wall times; for such legacy runs service_origin_at is nullable, with a reason in clock_mapping). For current new runs service_origin_at required. Freeze run-specific simulated capacities even if fleet changes. One execution slot retained until termination confirmed; CPU limits for concurrent planning jobs. State transitions compare-and-set expected revision and authenticated attempt. Cancelled/failed runs cannot count as completed evidence.

### 4.7 Operations — OPS / UC-06–08

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `operations.operating_context` | `id u PK`, `run_id u FK simulation.run UQ`, `kind s`, `created_at ts` | context kind matches run purpose; no extra run lifecycle truth. |
| `operations.vehicle_instance` | `id u PK`, `run_id u FK simulation.run`, `vehicle_id u? FK fleet.vehicle`, `external_engine_vehicle_id s`, `resource_kind s`, `capacity i`, `resource_code s` | UQ run_id,external_engine_vehicle_id and id,run_id; PHYSICAL_REFERENCE requires fleet ID; HYPOTHETICAL or LEGACY_SIMULATED may omit; capacity>0. |
| `operations.trip_execution` | `id u PK`, `run_id u FK simulation.run`, `trip_id u FK scheduling.trip`, `vehicle_instance_id u?`, `external_trip_key s`, `execution_no i`, `initial_assignment_id u? FK scheduling.assignment`, `status s`, `revision l` | UQ run_id,trip_id,execution_no and id,run_id; composite vehicle/run FK; trip belongs to pinned plan; NOT_STARTED/IN_SERVICE/COMPLETED/UNSERVED/CANCELLED/UNKNOWN; transitions based on validated events, reconcile on restart. |
| `operations.action_decision` | `id u PK`, `context_id u FK operating_context`, `recommendation_id u? FK optimization.recommendation`, `actor_user_id u? FK identity.staff_user`, `actor_kind s`, `policy_version s`, `sim_ms l`, `kind s`, `decision s`, `reason s`, `evidence_event_ids j`, `command_id u? FK integration.engine_command`, `created_at ts`, `revision l` | Record no-action explicitly; only supported simulation commands; command acknowledgement via authoritative command row, no invented success. Index context_id,sim_ms. |
| `operations.public_service_context` | `context_key s PK`, `publication_id u? FK scheduling.publication`, `operating_context_id u? FK operating_context`, `selected_at ts`, `revision l` | singleton initial public context; only allowed operational demo context, never experiment/history; if none show published schedule. Selection audited; public ETA only eligible. |

Observed arrivals, passenger counts and GPS are Mongo events. Trip execution status is SQL operational business projection with reconciliation, not the raw observation. No extra physical vehicle inserted for 72D extra simulated resources. Bus bunching is a derived measurement, not a fixed vehicle attribute.

### 4.8 Prediction and incidents — ETA / INC / PUB

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `prediction.model_reference` | `id u PK`, `artifact_id u FK integration.artifact`, `model_sha h`, `target s`, `model_version s`, `feature_schema_version s`, `ordered_features j`, `runtime_versions j`, `qualification_status s`, `created_at ts` | UQ model_sha,target,feature_schema_version; NEXT_STOP/TERMINAL; 21/24 ordered features for frozen models; no runtime retraining. |
| `incidents.alert` | `id u PK`, `context_id u FK operations.operating_context`, `type s`, `severity s`, `dedupe_key s`, `status s`, `detected_sim_ms l?`, `detected_at ts`, `evidence_event_ids j`, `incident_id u? FK incident`, `acknowledged_by u? FK identity.staff_user`, `revision l` | UQ context_id,dedupe_key (include episode key); index context_id,status,severity; evidence only, not a command. |
| `incidents.incident` | `id u PK`, `context_id u FK operations.operating_context`, `type s`, `severity s`, `title s`, `description s?`, `lon f?`, `lat f?`, `status s`, `owner_id u? FK identity.staff_user`, `created_at ts`, `resolved_at ts?`, `revision l` | DETECTED/ACKNOWLEDGED/INVESTIGATING/RESOLVED/CLOSED; paired coords; index context_id,status,created_at. |
| `incidents.affected_service` | `id u PK`, `incident_id u FK incident`, `target_kind s`, `vehicle_instance_id u? FK operations.vehicle_instance`, `trip_execution_id u? FK operations.trip_execution`, `pattern_id u? FK transport.route_pattern`, `stop_definition_id u? FK transport.stop_definition`, `section_ref s?` | exactly one target consistent with kind; validate same run/network; index incident_id. |
| `incidents.incident_action` | `id u PK`, `incident_id u FK incident`, `actor_kind s`, `actor_user_id u? FK identity.staff_user`, `action s`, `previous_status s?`, `new_status s?`, `note s?`, `command_id u? FK integration.engine_command`, `created_at ts` | append-only; index incident_id,created_at. |
| `incidents.service_alert` | `id u PK`, `incident_id u? FK incident`, `context_id u FK operations.operating_context`, `public_message_fr s`, `public_message_ar s?`, `valid_from_sim_ms l`, `valid_to_sim_ms l?`, `status s`, `published_by u? FK identity.staff_user`, `published_at ts?`, `revision l` | DRAFT/PUBLISHED/WITHDRAWN/EXPIRED; validity based on run clock, not wall time; public context match; affected services filtered from authorized references. |

Public alerts are separate sanitized messages. Never expose internal notes or predictions from arbitrary experiment. No requirement to turn every alert into an incident. For future real operations a different wall-clock context is needed, not implicitly supported here.

### 4.9 Analytics and integration — ANA / HIS / SF-01–05

| Table | Fields and keys | Constraints / access paths |
|---|---|---|
| `analytics.metric_definition` | `id u PK`, `code s`, `version i`, `unit s`, `definition j`, `created_at ts` | UQ code,version; denominator/horizon/missing convention immutable. |
| `analytics.experiment_comparison` | `id u PK`, `name s`, `protocol_sha h`, `protocol_artifact_id u FK integration.artifact`, `status s`, `result_artifact_id u? FK integration.artifact`, `created_at ts`, `revision l` | compatible matched seeds; explicit intended differences and method (offline/live); no equal-resource claim for expanded fleet. |
| `analytics.comparison_run` | `comparison_id u FK experiment_comparison`, `run_id u FK simulation.run`, `arm s`, `seed l`; composite PK comparison_id,run_id | UQ comparison_id,arm,seed; seed equals run seed; compare qualified runs only. |
| `integration.artifact` | `id u PK`, `sha256 h UQ`, `size_bytes l`, `media_type s`, `bucket s`, `gridfs_file_id s`, `storage_namespace s`, `verification_status s`, `verified_at ts?`, `created_at ts` | bytes >=0; SQL references only verified objects for new frozen inputs; bytes in Mongo; unique namespace,bucket,gridfs_file_id. Multiple uses via FK; SHA verified by streaming. |
| `integration.engine_command` | `id u PK`, `run_id u? FK simulation.run`, `job_id u? FK optimization.job`, `attempt_id u? FK simulation.execution_attempt`, `kind s`, `request_sha h`, `payload j`, `status s`, `next_attempt_at ts`, `attempt_count i`, `last_error s?`, `acknowledged_at ts?`, `created_at ts`, `revision l` | exactly one target run/job; durable intent in same SQL tx as business request; PENDING/DELIVERING/ACKNOWLEDGED/FAILED/CANCELLED; stable ID retry; worker claim with lease (add `lease_owner s?`, `lease_until ts?`); index status,next_attempt_at. |
| `integration.batch_receipt` | `id u PK`, `run_id u`, `attempt_id u`, `first_sequence l`, `last_sequence l`, `batch_sha h`, `event_count i`, `persisted_at ts` | composite attempt/run FK; UQ attempt_id,first_sequence,last_sequence; reject overlapping non-identical receipt ranges; event_count=last-first+1 for contiguous batch; immutable. Advance ack only contiguous verified ranges. |
| `integration.research_import` | `id u PK`, `source_namespace s`, `source_sha h`, `mapping_version s`, `status s`, `report_artifact_id u? FK artifact`, `target_run_id u? FK simulation.run`, `created_at ts`, `revision l` | UQ source_namespace,source_sha,mapping_version; resumable deterministic mapping; no overwrite research. |
| `integration.external_id_map` | `id u PK`, `import_id u FK research_import`, `entity_kind s`, `external_key s`, `target_id u`, `scope_key s` | UQ import_id,entity_kind,scope_key,external_key; validate polymorphic reference at import; not public ID. |

Cross-schema FKs can be created in a later migration to avoid migration order cycles. SQL schema references do not authorize Java modules to access another module's private repositories. Integration is the orchestration boundary; analytics reads evidence. No separate persisted replay cursor or passenger account for initial scope. Session-local playback speed/seek and local favorites are UI state.

## 5. Key invariants and concurrency

1. **Version gate:** edit children only under locked DRAFT parent revision. Freeze network before publishing plan; lock version during snapshot hashing. Every trip/stop/block/assignment relation validated inside same version; composite unique keys referenced by composite FKs. Drafts may be incomplete, published version cannot be changed. Publication effective dates do not overlap for competing plan versions; define plan/calendar coverage and reject overlaps under a publication lock (global lock for initial single organization if needed).
2. **Service-day handling:** GTFS calendar plus exceptions; trip times >24:00 retained. Convert to absolute half-open reservation using service-origin mapping, including timezone/DST rule; test ambiguous/skipped hours explicitly. End may cross midnight. Validate chronological stop times and stop sequence. Recovery and deadhead compatibility are domain checks, not mere SQL CHECK constraints.
3. **Fleet concurrency:** use reservation exclusion constraint, row locks around availability and assignment. Draft alternatives never reserve live fleet. On publish, replacement is atomic. A physical bus can serve consecutive compatible trips, never conflicting work. An experimental run uses isolated hypothetical resources, not global reservations.
4. **Run identity:** single active SUMO slot in SQL plus Python exclusive execution guard. Immutable run input references. Fencing attempts and token checks for events/commands; stale attempt data cannot mutate active state. Run lifecycle only Spring. Imported history read-only/non-live.
5. **Approval:** reviewer and publisher permissions checked; approval ties exact revision/hash, not plan ID only. Do not count obsolete review as approval. State transition compare-and-set. All destructive/privileged actions audit.
6. **Archive:** completed and validated only if verified required counts, sequence, hashes and domain tests. Distinct incomplete/failed/cancelled evidence. No auto-promotion of CP-SAT policy. Fixed dispatch default, XGBoost advisory, intermediate holding and real commands disabled.

## 6. MongoDB collections and document contracts

Use ordinary Mongo collections initially (not Mongo time-series collections): unique idempotency keys and collection JSON Schema validation matter more than bucket compression at pilot scale. MongoDB time-series limitations include lack of unique indexes and schema-validation rules in documented versions [R2]. Reassess only after measured workload and a deduplication design. Use strict validation with error action and explicit `schemaVersion`. Unit validation in Java additionally checks finite numbers, cross-field relationships, frozen run mappings, target semantics and policy. BSON types below: `str`, `int` (32-bit), `long` (64-bit), `dbl`, `date`, `bool`, `obj`, `array`. Optional `?`. UUID references strings except GridFS ObjectId. Numeric examples are readable JSON; driver codecs must emit declared BSON types. All event collections share envelope:

| Field | Type / meaning |
|---|---|
| `_id` | str, stable event ID, e.g. run:attempt:sequence; globally unique across source stream by contract |
| `schemaVersion` | int, 1 |
| `runId`, `attemptId` | str UUID; validated against SQL |
| `source`, `kind` | str, controlled values; SUMO or explicitly imported research source, event family |
| `sequence` | long, monotonic per-attempt journal sequence starting 1 |
| `simTimeMs` | long, nonnegative run clock |
| `capturedAtUtc` | date? original wall capture (unknown permitted only for imported historical records) |
| `receivedAtUtc` | date, actual ingestion time |
| `payloadSha256` | str, canonical normalized source payload/envelope digest excluding receive time; duplicate conflict detector |
| `payload` | obj, family-specific fields below |

`event_registry` is the cross-family canonical sequence ledger: `_id = runId:attemptId:sequence`, `runId`, `attemptId`, `sequence`, `kind`, `payloadSha256`, `targetCollection`, `state` (PENDING/PERSISTED), `receivedAtUtc`. Unique `_id`, index runId,attemptId,sequence. Reserve by insert/set-on-insert; verify same kind/hash on duplicate. Store payload event in target collection with same `_id`; mark registry PERSISTED only after verification. A pending record is not acknowledged. No cross-collection transaction assumed. Registry state is delivery evidence, not run lifecycle. Registry entry plus immutable event is a deliberate small index/receipt overhead, not a duplicate of payload. Detect cross-collection ID conflict even when kind changes. Reconcile pending entries by retry from spool. Do not acknowledge missing payload. All event collections index `{runId:1,attemptId:1,simTimeMs:1,sequence:1}` for playback and finalization (add `{runId:1,attemptId:1,sequence:1}` only where needed; registry already handles sequence scans).

| Collection / owner | Payload fields (in addition to envelope) | Additional indexes (prefix `runId,attemptId` unless noted) |
|---|---|---|
| `vehicle_observations` / telemetry | `vehicleInstanceId str`, `tripExecutionId str?`, `patternId str?`, `position obj?` GeoJSON Point [lon,lat], `speedMps dbl?`, `occupancy int?`, `capacity int`, `nextPatternStopId str?`, `routeProgressM dbl?`, `qualityFlags array` | vehicleInstanceId,simTimeMs DESC,sequence DESC; tripExecutionId,simTimeMs; optional 2dsphere only for geo query requirement |
| `stop_events` / telemetry | `tripExecutionId str`, `vehicleInstanceId str`, `patternStopId str`, `patternId str`, `eventType str` ARRIVAL/DEPARTURE, `sourceStopIndex int`, `scheduledTimeS int?`, `qualityFlags array` | tripExecutionId,patternStopId,eventType,simTimeMs; patternId,patternStopId,eventType,simTimeMs. Unique natural key only if one true arrival/departure per occurrence validated; initial synthetic service event semantics enforce at import. |
| `passenger_service_events` / telemetry | `stopEventId str?`, `tripExecutionId str`, `patternStopId str`, `vehicleInstanceId str`, `boarded int`, `alighted int`, `denied int?`, `occupancyBefore int?`, `occupancyAfter int?`, `demandSource str`, `serviceOrdinal int` | tripExecutionId,patternStopId,simTimeMs; vehicleInstanceId,simTimeMs. Legacy combined stop service row can link both arrival/departure IDs via provenance rather than duplicate counts. |
| `eta_estimates` / prediction | `tripExecutionId str`, `vehicleInstanceId str`, `patternStopId str`, `targetRole str`, `modelReferenceId str?`, `sourceMethod str`, `featureClockMs long?`, `issuedClockMs long`, `estimatedArrivalMs long?`, `expiresAtSimMs long?`, `status str`, `reason str?`, `featureSchemaVersion str?`, `featureArtifactRef str?`, `rawPredictionS dbl?`, `uncertaintyMs long?` | tripExecutionId,patternStopId,issuedClockMs DESC,sequence DESC; status,issuedClockMs. Accepted model requires verified feature and model refs; rejected estimates never displayed as valid. |
| `engine_events` / simulation | `eventType str`, `severity str`, `engineState str?`, `progress obj?`, `code str?`, `details obj?` | eventType,simTimeMs; bounded diagnostic fields, no secrets. |
| `control_evaluations` / operations | `policyVersion str`, `trigger str`, `tripExecutionId str?`, `eligible bool`, `reason str?`, `evidenceEventIds array`, `solverStatus str?`, `objectiveProxy dbl?`, `proposedHoldMs long?`, `decision str`, `applied bool`, `appliedCommandId str?`, `evaluationVersion str` | tripExecutionId,simTimeMs; decision,simTimeMs. Default fixed; proposed hold != applied, intermediate holding disabled. |
| `headway_evidence` / operations | `measurementType str` OBSERVED/FORECAST, `commonReference obj`, `leaderTripExecutionId str`, `followerTripExecutionId str`, `evidenceEventIds array`, `headwayMs long?`, `policyVersion str`, `validUntilMs long?`, `qualityStatus str`, `reason str?` | commonReference.patternId,simTimeMs; followerTripExecutionId,simTimeMs. Derived records written under a separate deterministic derived namespace (not raw engine sequence; see below). |

Derived headway documents are not assigned a fake engine sequence: use `_id = sha256(run,attempt,algorithmVersion,policyVersion,orderedEvidenceIDs)` and common run/time/source/digest fields with `derivationVersion`, `derivedAtUtc`, no sequence unless copied as a source pointer. Separate validator and `{runId,attemptId,simTimeMs}` index, never count in raw delivery receipts. A valid headway requires compatible service group, common stop occurrence/reference, matching clock and causal availability. Leader/follower order at the reference, not simply geographical spacing. Forecast may signal risk; no unsupported uncertainty probability invented. Negative or incompatible intervals flagged/re-evaluated rather than labelled normal. Store issue times and evidence IDs. Threshold policy versioned; thresholds not selected here.

Other collections (not raw engine sequence):

| Collection | Required fields / identity | Indexes |
|---|---|---|
| `synthetic_passenger_ledger` | `_id` deterministic run/attempt/passenger key; runId,attemptId,passengerKey,patternId,originPatternStopId,destinationPatternStopId,arrivalMs,state,boardedMs?,completedMs?,vehicleInstanceId?,horizonMs,sourceArtifactSha; immutable finalized ledger | runId,attemptId,patternId,state; runId,attemptId,originPatternStopId,state |
| `metric_results` | `_id` deterministic run/attempt/metricVersion/scope/inputFingerprint; runId,attemptId,metricDefinitionId,scopeKey,scope obj,windowStartMs,windowEndMs,value?,unit,numerator?,denominator?,sampleCount,method,status,reason?,computedAtUtc,inputSha | runId,metricDefinitionId,scopeKey; scope must include window and method in ID. Unknown/incomplete cannot become zero. |
| `comparison_results` | `_id` comparisonId + calculation version + input hash; comparisonId,protocolSha,runIds,matchedSeeds,intentionalDifferences,compatibility,metrics,limitations,computedAtUtc | comparisonId,computedAtUtc DESC; unbounded details in GridFS, no giant arrays |
| `solver_evidence` | `_id` jobId + result digest; jobId,inputSha,solverVersion,resultSha,status,diagnostics,artifactRefs,createdAtUtc | jobId; evidence snapshot only |
| `artifact_registry` | `_id` sha256; bucket,fileId ObjectId,sizeBytes,mediaType,createdAtUtc,verifiedAtUtc,sourceProvenance obj | unique bucket,fileId; object immutable, verify before referencing SQL; handle upload orphan |
| `ingestion_quarantine` | `_id` deterministic conflict hash; runId?,attemptId?,eventId?,reason,receivedAtUtc,safeDiagnostics,rawArtifactRef? | runId,receivedAtUtc; restrict access, redact secrets, bounded storage, no auto-delete critical evidence |

No single document embeds every position for a bus or run. Use GridFS `app_artifacts.files`/`app_artifacts.chunks` for model files, SUMO configurations, ZIPs and large result files, driver-managed chunk indexes. Stream SHA-256 and verify length/hash; don't assume a GridFS upload is an atomic business transaction [R3]. No TTL for validated run telemetry, artifacts or research initially. Set disk budgets, review retention with user; future explicit archive/delete operation with referential checks and manifest. Mongo write concern journaled and acknowledged; replica-set majority when available, measure actual durability; no dependence on Mongo multi-document transactions for initial local standalone. Backups need both stores, spool and consistent manifest. Encrypt storage/transport appropriately in deployment, private credentials, least privilege.

### 6.1 Example raw observation and ETA document

Illustrative simplified Extended JSON-style values (UUID aliases below are explanatory, real IDs UUIDs):

```json
{
  "_id": "run-A:attempt-A:1242", "schemaVersion": 1,
  "runId": "run-A", "attemptId": "attempt-A", "source": "SUMO",
  "kind": "VEHICLE_OBSERVATION", "sequence": 1242, "simTimeMs": 3600000,
  "capturedAtUtc": "2026-12-06T12:00:00Z", "receivedAtUtc": "2026-12-06T12:00:00.2Z",
  "payloadSha256": "<computed-sha256>",
  "payload": {"vehicleInstanceId":"vehicle-A", "tripExecutionId":"execution-A",
    "patternId":"pattern-A", "position":{"type":"Point","coordinates":[-7.5898,33.5731]},
    "speedMps":6.8,"occupancy":76,"capacity":100,"nextPatternStopId":"stop-occurrence-9","qualityFlags":[]}
}
```

ETA payload example: `tripExecutionId=execution-A`, `patternStopId=stop-occurrence-9`, `targetRole=NEXT_STOP`, `featureClockMs=3600000`, `issuedClockMs=3601000`, `estimatedArrivalMs=3636000`, `sourceMethod=MODEL`, `status=ACCEPTED`; remaining at issue =35s; expires according to frozen guard, not arbitrary TTL. For rejected attempt retain reason and omit estimate/expiry if invalid. Schedule is separately obtained from SQL, never mislabeled as a model forecast. Use target role and stop occurrence, not physical stop ID alone. 73B logs pair of next/terminal predictions in one source row; normalization splits into deterministic events with separate target identities/sequence at import, retaining source row reference. No live fallback claim for 73C until tested.

### 6.2 Example index and validator fragment (mongosh design sketch)

```javascript
// Only a fragment: full validators generated after API contract is finalized.
db.vehicle_observations.createIndex({runId:1,attemptId:1,simTimeMs:1,sequence:1});
db.vehicle_observations.createIndex({runId:1,attemptId:1,"payload.vehicleInstanceId":1,simTimeMs:-1,sequence:-1});
db.eta_estimates.createIndex({runId:1,attemptId:1,"payload.tripExecutionId":1,"payload.patternStopId":1,"payload.issuedClockMs":-1});
// _id uniqueness is inherent. Never use unconditional replaceOne to overwrite an event.
```

Example validator rules: required envelope fields, schemaVersion enum [1], bsonType long for sequence/simTimeMs, minimum 1/0 respectively, UUID format checked by adapter, GeoJSON coordinates exactly 2 finite doubles with geographic bounds, capacity positive, occupancy null or 0..capacity; source and event kind controlled. `$jsonSchema` plus business validation; unique indexes do not validate clock, context or same-ID changed payload [R4]. Do not create indexes by running this fragment against research DB.

## 7. Reliable ingestion and cross-store reconciliation

```mermaid
sequenceDiagram
  participant E as Python spool
  participant J as Spring ingestion
  participant P as PostgreSQL
  participant M as MongoDB
  E->>J: Batch with attempt, contiguous sequence and checksum
  J->>P: Verify run, attempt, token and expected sequence
  J->>M: Reserve event registry IDs, compare existing digests
  J->>M: Insert missing immutable events, verify and mark persisted
  J->>P: Lock attempt, insert receipt, advance contiguous ack
  J-->>E: Durable acknowledgement
  J-->>J: Update projection and notify browser
```

- Authenticate service and attempt; validate entire envelope, size limits, stable digest, run ID mapping and source. Use per-attempt serialized ingest/lease and recheck attempt before receipt commit. No long SQL transaction during Mongo writes; no cross-store atomicity. Late old attempt writes, if any, remain isolated; never mutate current state or acknowledge unauthorized attempt. Same-ID same-hash retry success, mismatch quarantined and not acknowledged. Handle partial Mongo writes by verifying and inserting missing events. Non-contiguous batch returns expected sequence; resend exact batch or compatible verified retry, do not accept overlapping receipts blindly.
- If Mongo persists but SQL receipt fails, retry fills/validates already existing events then inserts receipt. If receipt committed but HTTP lost, return existing receipt on retry. Advance contiguous watermark only; Python removes only acknowledged segments. Browser projection is rebuildable after ack, not proof of archiving. Bounded storage; on spool failure/full pause or fail explicitly.
- Finalization: receive final sequence/counts/manifest, confirm no gaps and correct expected counts; verify archive SHA and GridFS reference; run independent validation (trip completion, stop counts, passenger conservation, policy/clock checks); transaction records archive and validation, marks COMPLETED only after required evidence. If incomplete, retry/reconcile or fail, retain partial. Do not release slot before process termination. On startup inspect nonterminal jobs, receipts, pending registry, spool/engine and artifact refs; reconcile or mark degraded/failed, no unproven restart-from-midpoint.
- SQL identity ownership and no cross-db FK: referenced run, attempt, trip, instance, occurrence checked against frozen mappings. Public active context SQL gate. Mongo query filters run+attempt; no public arbitrary archive access.

## 8. Query access patterns and indexing strategy

| Screen/use case | Query path |
|---|---|
| Network studio | SQL network version → line → pattern → ordered occurrences → stop definition, geometry artifact; index version and sequence. |
| Timetable | SQL plan version + pattern + calendar/day → trips ordered start_s → stop times; departure board uses pattern_stop → trip and active calendar. |
| Vehicle-block timeline | SQL plan version → blocks → activities sequence → assignments for service date. |
| CP-SAT job | SQL job/problem/solver/candidate → verified artifacts + evaluation results; no Mongo scan for job status. |
| Live map | In-memory latest valid by run/attempt/vehicle; bootstrap from Mongo latest sorted simTimeMs/sequence; mark unavailable if no data. |
| Bunching | stop events or eligible ETA target + service-group policy; derive adjacent comparable arrivals; evidence indexed by reference. |
| Replay | run/attempt + cursor, query latest observation per vehicle at/before cursor, then window; never use future captures; ETA issued <= cursor, target still valid and unarrived, expiry; use observed exact values or explicitly interpolated display. |
| Analytics | validated metric results by run/definition/scope; raw events for recomputation; compare matched seeds and input hashes. |
| Public arrivals | SQL selected public context + published plan + eligible ETA; separate scheduled/model/historical labels; sanitize. |

Example replay query: `find({runId,attemptId,'payload.vehicleInstanceId': vehicleId,simTimeMs: {$lte: cursorMs}}).sort({simTimeMs:-1,sequence:-1}).limit(1)`. Use matching composite index; batch all vehicles efficiently via aggregation or cached snapshots after measuring. Never query by latest ingestion timestamp for replay. If sequence and time differ, event validity and order determine projection (late records cannot regress latest state). Cursor must not be beyond run horizon; if exact point missing do not fabricate a position. For SQL list pagination use keyset by stable sort and ID; query plan EXPLAIN ANALYZE on representative data. Initial normal indexes, no sharding or partitioning until workload measured. PostgreSQL FK indexes added explicitly where query/join requires; avoid redundant indexes. Map coordinates in WGS84; PostGIS optional later. Retain small projection snapshot if profiling warrants, rebuildable, no separate business authority.

### Capacity estimate (not benchmark)

54 vehicles active continuously × 3h × 1/5s = 116,640 GPS documents, plus stop, passenger, ETA, control and registry records. At hypothetical 0.8–1.5 KiB raw per GPS doc, ~91–171 MiB raw before indexes, compression, replication, ledger and archives; measured BSON size and storage stats required. Existing 73B reported 21,213 telemetry rows for actual pilot, because actual activity/cadence differs. Fast simulation multiplies events per wall second; initial architecture target batches by count/bytes/time, up to 250 records or 256 KiB or 500ms, verify using actual runs. No indiscriminate TTL or index explosion.

## 9. Research data migration and provenance

Existing Fedora research MongoDB is a read-only source for import. Use separate app database/user; do not point Flyway or test teardown at research. Source registry `control_artifact_registry`, GridFS bucket `control_artifacts`; verify archive SHA via bytes and safe ZIP extraction, manifest and file hashes, no blind imports. Existing verified IDs from functional spec §13.2 (reported previous run results, not freshly queried):

| Asset | SHA-256 source |
|---|---|
| Original pilot | `0d0238338b170003121dbd769a22a99f7b8059e0e5cfe2b8aee5a233e1335d3e` |
| Frozen models | `79339fb5b7c2d58bdc76d343f4e875fe0221033f27f90f760c0cafac78d1883d` |
| 72A evidence | `03cf69f8d830638e94d12f432b44b915b348945868701ddf959badd14f9b5782` |
| 72B policy | `7b5abfbdaa6beb49a4eadca8cc0ae6928eddf8c03ac734f63945f664e2a14d55` |
| 72C screening | `af62ea5b2c28076c4a16aec9e2f47a95c1f7adb551881525ef79057a4ec9cceb` |
| 72D expanded pilot | `a3d575fa12d39efd6a9c0aead54733d5784fc04be72a66d714b6947bff121f50` |
| 72D report | `c85292e1f38574a51be89356a08f5493dc1c1b45c3bf9f1943e139fabaa5b945` |
| 73A service | `046ad8b86640ac38300abfd9fd0f85b392a9d373a26c31a0d4b1546ea7196ac2` |
| 73B integration | `8e9caa1c9980075bad4a37d73da39cb186616d11ce16a1c6cf836627cc631023` |

Migration order: (1) dry-run inventory and verify hashes/schema versions; (2) stage verified artifacts in app bucket/registry; (3) import actual GTFS/network mappings into draft/frozen network; retain 8 configured patterns and 6 served; p5/p6 explicitly unserved, not arbitrarily deleted; (4) create imported plan version/trips/blocks with original source offsets and exact service calendar where available; do not label research plan as approved/published; (5) import run identities as historical, freeze resources and policy, map source trip_key, physical_bus, pattern_id, stop_index to run-scoped IDs; (6) normalize events and ledger, deterministic IDs and hashes, report rejected/missing/ambiguous records; (7) import model references with ordered features/version, verify model parity; (8) verify source counts and passenger conservation, compare archived KPIs, store validation and completeness; (9) import matched comparison metadata. If source lacks raw trajectories, mark replay partial/unavailable, don't fabricate GPS. Historical import uses imported source event ordering stable by documented deterministic row/key order and records capture/issue semantics; don't claim original journal sequence existed. No operator approval invented.

| Research file/field | Destination |
|---|---|
| `trip_metadata.json` trip ID, pattern, ordered stops, scheduled arrival/departure | trip, scheduled_stop_time, external ID map |
| `fleet_plan.json`, assignments and route geometry | block/activity where source semantics establish it; frozen run instance and artifact refs; no fake physical inventory |
| `stop_events.csv` trip_key/stop_index/actual_arrival_s/actual_departure_s | separate ARRIVAL and DEPARTURE event where observed; preserve original row |
| `passenger_services.csv` | service counts; do not duplicate counts when splitting stop events |
| `passengers.csv` passenger_id,direction_id,origin_index,destination_index,arrival_s,state,bus_id,boarded_s,completed_s | synthetic ledger; map direction_id as pattern identifier when archived semantics establish it |
| `telemetry.csv` | map exact original columns after inspecting source CSV; GPS WGS84 conversion verification, unknown fields null |
| `api_eta_journal.jsonl`, `live_predictions.jsonl` | source-specific accepted/rejected prediction evidence; avoid counting observer parity rows twice as independent predictions |
| `manifest.json`, `validation.json`, `fleet_validation.json` | artifact, run_input_snapshot, run_validation, run_archive |

72D archived result: 52→54 buses, 55→57 scheduled trips, 27,599→28,442 completed across 29,334 synthetic passengers in 3 matched seeds; 843 extra completions. 73B single baseline validation seed 52011; 2,444 advisory journal rows, 2,430 accepted, 14 rejected, 21,213 GPS rows. Counts are previous reported evidence, not freshly recomputed. 73C unconfirmed execution; do not create successful replay archive from script alone. No retraining or rerun required merely to design DB.

## 10. Migration and test plan

Flyway design (not generated migrations): V001 schemas + identity + artifact registry refs; V002 transport; V003 fleet; V004 scheduling and constraints; V005 simulation/operations; V006 optimization/prediction; V007 incidents/analytics; V008 integration commands/receipts/import maps and deferred cross-schema FKs; V009 seeds permissions/policy registry/slot and indexes. Resolve cross-references by adding FKs after both target tables exist; no deferred integrity gap at application start. Mongo versioned migration runner (application startup/admin task) creates validators and indexes idempotently; version records in dedicated migration metadata; fail startup/readiness when incompatible. Use test DBs/containers separate from research; keep SQL DDL in Git, no `ddl-auto=update`. Backup before data import; restore drill. No production passwords in scripts.

| Test | Expected result | Traceability |
|---|---|---|
| Repeated stop in loop, version mismatch | Repeated occurrences allowed; wrong version FK/validator rejects | NET-05, BR-01, UC-01 |
| Calendar exception and 25:15 stop time | Correct service day and reservation interval | SCH-01/04, UC-02 |
| Concurrent overlapping reservations | One commits, other rejected; adjacent require turnaround check | BR-02, AT-03 |
| Edit after approval | Reject frozen update or new draft; old approval invalid for changed content | BR-03/04, AT-04 |
| Publish new plan during existing run | Existing pinned snapshot unchanged | BR-04, UC-05/06 |
| Two simultaneous starts | One slot acquired, other rejected/queued; no orphan worker | SIM-08, ADR-05 |
| CP-SAT infeasible/unknown | Explicit status, no fabricated approved candidate | OPT-03/04, UC-03 |
| Duplicate/conflicting event ID | Exact retry acknowledged once; changed digest quarantine | TEL-09, SF-01 |
| Partial batch and SQL receipt failure | Retry reconstructs, contiguous ack only | TEL-12, ADR-06 |
| Old attempt / old clock | Reject unauthorized, retain valid late history without regression | TEL-09, OPS-09 |
| Missing/rejected ETA | Normal service; unavailable or labelled schedule | ETA-08, AT-08 |
| Forecast wrong target / future leakage | Exclude evidence; compare compatible issued estimates only | ETA-03, BR-07 |
| Archive mismatch, cancellation | Never validated completed; diagnostic archive retained | BR-11, SIM-12/15 |
| Experimental data requested by passenger | No access; correct sanitized public context | BR-05/14, AT-14 |
| Replay at historical cursor | No SUMO start, no future observations, no mutation | HIS-04/05, AT-11 |
| Reimport same archive | Stable IDs/no duplication; source untouched | TEL-11/12 |
| Passenger conservation and comparison | Denominators and seeds reconciled; resource delta explicit | ANA-08/09, AT-10/12 |
| Deactivated staff | Access blocked, audit preserved | AUTH-02/05 |

Integration tests: Testcontainers PostgreSQL/Mongo with actual migrations, concurrency and retries; pytest source importer/normalization/clock parity; test backup/restore and process kill; load test paced/accelerated telemetry. No tests claimed executed in this design phase.

## 11. Open decisions and API handoff

Proposals made without explicit final approval: SQL namespace split, UUID string mapping, ms run clocks, ordinary Mongo collections, event registry, reservation exclusion, one active slot, session store, no PostGIS initially, retention without TTL, separate app Mongo database and explicit import identity. Confirm publication coverage/role, assignment materialization horizon, service-origin/DST rule (nullable legacy origin allowed with explicit reason), simulation controls, exact supported planning solver families, headway thresholds, fallback and capacity/retention. Physical schema refinements may be needed after inspecting actual archived CSV/ZIPs, framework compatibility and query plans. Some references (e.g. artifact metadata polymorphic external map, run/attempt checks, same-plan publication) require service validators or additional composite FKs; exact DDL is deferred. This document is not an executable SQL migration or tested deployment.

Next deliverable: `transport-api-contracts-v0.1.md` and OpenAPI/JSON schemas. Define REST DTOs, pagination, errors, command idempotency, revisions, Spring↔Python internal routes, authenticated batch/receipt format, event kind schemas, WebSocket snapshot/delta and public projection, compatibility with 73A `/v1/eta`. Do not expose persistence objects directly. Then initialize repository, write and run Flyway and Mongo migration scripts, integrate and validate first vertical slice.

## 12. Technical references

- [R1] PostgreSQL range types and exclusion constraints: https://www.postgresql.org/docs/18/rangetypes.html ; https://www.postgresql.org/docs/18/btree-gist.html
- [R2] MongoDB time series limitations: https://www.mongodb.com/docs/manual/core/timeseries/timeseries-limitations/
- [R3] MongoDB GridFS: https://www.mongodb.com/docs/manual/core/gridfs/
- [R4] MongoDB uniqueness and schema validation: https://www.mongodb.com/docs/manual/tutorial/unique-indexes-schema-validation/
- GTFS schedule reference: https://gtfs.org/documentation/schedule/reference/

These references support physical design choices; no claim of compliance certification. Previous project documents remain the functional authority.
