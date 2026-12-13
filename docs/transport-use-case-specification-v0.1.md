# CasaTransit — Detailed use-case specification

| Field | Value |
|---|---|
| Version | 0.1 |
| Date | 2026-12-06 |
| Baseline | `transport-functional-specification-v0.2.md` |
| Status | Proposed detailed design for review; not implemented |
| Scope | Initial Casablanca pilot; L033, L082, L139; simulated operations |

This companion document elaborates the existing 13 principal use cases and their supporting flows without modifying the functional specification or its requirement IDs. It is written from the actor's perspective, independently of HTTP routes, Java classes and database schemas. The modular monolith, two databases and one Python companion engine are retained as proposed architecture. No physical vehicle commands are authorized. Fixed dispatch is the validated baseline; optimized dispatch remains experimental and intermediate holding remains disabled. General planning optimization, interactive simulation controls and historical ETA fallback are implementation/validation targets, not established capabilities.

## 1. Actors, scope and conventions

- **Planner (planificateur):** network, fleet, timetables, assignments, optimization and experiments.
- **Operations manager (responsable d'exploitation):** review evidence and approve or reject service plans and recommendations.
- **Dispatcher (régulateur):** start and supervise published simulated services, investigate alerts and use explicitly supported simulated controls.
- **Passenger (voyageur):** public information, no staff privileges.
- **Administrator:** manage accounts, permissions and platform settings. Network/fleet write access is permitted by the baseline matrix, not a blanket operational approval privilege.
- **Supporting systems:** SUMO/TraCI, XGBoost, OR-Tools CP-SAT; future GPS/AVL is outside initial integration.

A staff member may hold multiple roles. Authorization is checked at the server for each action and context. A proposal, a feasible mathematical plan, a validated simulated result and an approved published plan are not interchangeable. A use case's success postcondition describes business success, not simply an HTTP success response. An alternate flow may be a valid business outcome (e.g. no intervention, infeasibility, unavailable ETA). Requirement references refer to the original v0.2 document.

Provisional defaults retained from v0.2: one organization, anonymous public access with local favourites, at most one active SUMO execution, human review for important changes, French staff UI/French and Arabic public UI. These are not silently confirmed. For cases requiring a specific publisher permission, the designated role must be confirmed; no automatic assignment is assumed.

## 2. Use-case catalogue and relationships

| ID | Primary actor | Goal | Principal output |
|---|---|---|---|
| UC-01 | Planner | Import network | Version and import/mapping report |
| UC-02 | Planner | Prepare service plan | Validated draft or conflict report |
| UC-03 | Planner | Optimize service plan | Solver result and optional candidate |
| UC-04 | Planner | Compare scenarios | Matched simulation evidence |
| UC-05 | Manager / authorized publisher | Approve and publish | Reviewed, versioned plan |
| UC-06 | Dispatcher | Start operational simulation | Identified active run or explicit failure |
| UC-07 | Dispatcher | Supervise vehicle service | Current fleet state, ETA and alerts |
| UC-08 | Dispatcher | Investigate bunching | Evidence and action/no-action record |
| UC-09 | Dispatcher | Manage incident | Auditable incident and optional public alert |
| UC-10 | Passenger | Consult arrivals | Source-labelled public information |
| UC-11 | Dispatcher / planner / manager | Replay operation | Read-only historical view |
| UC-12 | Manager / planner | Evaluate performance | Reconciled metrics and findings |
| UC-13 | Administrator | Manage accounts | Audited permission/account change |

```mermaid
flowchart TD
  A[UC-01 Network import] --> B[UC-02 Prepare draft service plan]
  K[UC-12 Evaluate previous service] --> B
  B --> C{Need optimization?}
  C -->|Yes| D[UC-03 CP-SAT candidate]
  C -->|No| E{Need scenario evidence?}
  D --> E
  E -->|Yes| F[UC-04 Compare scenarios]
  E -->|No| G[UC-05 Manager review]
  F --> G
  G -->|Revise| B
  G -->|Approve and publish| H[UC-06 Start operational run]
  H --> I[UC-07 Supervise service]
  I --> J[UC-08 Investigate bunching]
  I --> L[UC-09 Manage incident]
  I --> M[UC-10 Public arrivals]
  I --> N[Finalize and archive]
  N --> O[UC-11 Replay]
  N --> K
```

This is a business workflow, not a UML `include`/`extend` diagram. UC-03 and UC-04 are optional planning branches, not mandatory prerequisites for every timetable. UC-08 and UC-09 are conditional operational workflows. UC-13 supports access across all staff cases. The same run cannot be both an experimental and an operational run.

## 3. Detailed principal use cases

### UC-01 — Import transportation network (*Importer le réseau*)

**Actor:** planner; administrator where authorized. **Trigger:** new or revised GTFS dataset. **References:** NET-01–10, BR-01/04/10, AT-02.

**Preconditions:** staff authenticated with network-write permission; readable input dataset; existing versions remain protected.

**Main success flow**
1. Actor selects the source dataset and import context.
2. System validates required files, identifiers, references, coordinates, ordered stop occurrences and scheduled times.
3. System derives line/direction/pattern relationships without interpreting direction ID as an intrinsic inbound/outbound meaning.
4. System checks known mapping to executable SUMO network geometry and distinguishes schedule validity from simulation feasibility.
5. Actor inspects counts, map preview and diagnostics, including unsupported or unserved patterns.
6. Actor confirms import. System creates a new network version and retains the source provenance and report.
7. Version becomes available for planning, subject to execution support.

**Alternate/error flows:** malformed dataset or missing references → report and reject invalid import; valid schedule with missing road mapping → retain explicitly unsupported status, block use in unsupported simulation; duplicate import → avoid silent overwrite, offer existing version or explicit new version; failed write → no partially published version. Manual editing uses a new version and repeats applicable checks.

**Postconditions:** identifiable version, valid stop ordering, provenance, mapping report; older plans/runs unchanged. **Acceptance:** import pilot lines and patterns; identify unsupported patterns such as the two unserved L139 variants in the research pilot; do not treat an imported route as executable just because its GTFS records exist.

**UI:** Network → Import / validation report / map and pattern details. **Domain candidates:** NetworkVersion, Line, Stop, RoutePattern, PatternStopOccurrence, ImportReport, ExecutabilityAssessment.

### UC-02 — Prepare a service plan (*Préparer le plan de service*)

**Actor:** planner. **Trigger:** new operating period, changed demand/resources or identified service problem. **References:** FLT-01–08, SCH-01–11, NET-05/08/09, BR-01/02/03/04/15, AT-03/04.

**Preconditions:** network version selected; service period/calendar, valid running-time assumptions and fleet inventory available; planner authorized.

**Main success flow**
1. Planner opens a new draft or copies an existing version, naming the service period and reference network.
2. Planner reviews historical demand and performance, chooses patterns and frequency targets by time interval.
3. System estimates resource requirements using the running and turnaround assumptions; shows assumptions and any shortage.
4. Planner builds scheduled trips with ordered stop arrival/departure times, manually or through supported generation.
5. Planner constructs vehicle blocks (graphicage), including recovery and repositioning where relevant.
6. Planner assigns compatible available vehicles to blocks/trips and reviews the timetable matrix and vehicle-block Gantt chart.
7. System checks chronological stop times, trip coverage, capacity rules, availability, time overlap, location compatibility and turnaround.
8. Planner corrects reported conflicts and saves a validated draft.
9. Planner may invoke UC-03 to generate alternatives or UC-04 to test the draft, then submit it via UC-05.

**Alternate/error flows:** unavailable fleet → revise frequency/resources or leave explicitly incomplete draft; unsupported pattern → block execution, show mapping or coverage issue; overlap → reject conflicting assignment, retain other valid draft edits; insufficient turnaround/deadhead time → show minimum required and actual gap; edit a published version → create a new draft; unavailable demand data → label assumptions, avoid unsupported claims of demand optimization.

**Postconditions:** saved draft with validation result and version references. No operational or public schedule changes. **Acceptance:** reject overlapping trips even if vehicle capacity is adequate; reject a non-overlapping trip if terminal/repositioning constraints cannot be met; verify historical versions unchanged.

**UI:** Planning → Plan details → Frequency / Timetable / Vehicle blocks / Validation. **Domain candidates:** ServicePlanVersion, ServiceCalendar, FrequencyTarget, Trip, ScheduledStopTime, VehicleBlock, Assignment, Vehicle, Availability, ValidationReport.

### UC-03 — Optimize a service plan (*Optimiser le plan de service*)

**Actor:** planner. **Supporting system:** OR-Tools CP-SAT. **Trigger:** request to improve a draft or investigate a baseline. **References:** OPT-01–10, SCH-04–08, BR-02/09, AT-10 and v0.2 planning/solver clarification checks.

**Preconditions:** identified baseline or draft, supported problem formulation, valid inputs and an authorized planning context. General-purpose timetable/block optimization is still to be developed.

**Main success flow**
1. Planner chooses a problem type: frequency/resource allocation, trip timing or vehicle blocking, as supported by the implemented solver.
2. Planner specifies planning horizon, demand provenance, available/extra fleet limits, running times, required service coverage and objective priorities.
3. System separates hard constraints from soft objectives; previews inputs, objective terms, assumptions, allowed runtime and baseline.
4. Planner submits optimization job; system freezes inputs and invokes the solver.
5. Solver returns its termination status, objective value and candidate when available. System stores solver version, inputs, time limit and outputs, and bound/gap where supported.
6. System independently checks candidate feasibility against application constraints. It does not accept a solver candidate solely because a value was returned.
7. Planner inspects candidate departures, resource changes, assignments, objective terms and differences from baseline.
8. Planner chooses a candidate for a new draft or retains the baseline; where relevant invokes UC-04 for matched simulation.

**Alternate/error flows:** invalid input → no job execution, actionable validation report; infeasible → no candidate plan, show available diagnostic information without claiming a unique root cause; unknown/time limit without solution → no feasible candidate; timeout with feasible incumbent → show feasible, not proven optimal; solver error/model invalid → mark failed; cancellation → retain status and only validated incumbent if explicitly supported; candidate fails independent checks → reject candidate; no predicted improvement → retain baseline; extra buses required → disclose resource increase and cost assumptions.

**Postconditions:** reproducible optimization record; optional feasible candidate; no publication or mutation of active run. **Acceptance:** impossible fleet limit returns infeasible or an explicitly qualified solver outcome; a feasible result is not labelled optimal absent proof; no silent constraint relaxation; a candidate with two extra buses is not presented as an equal-resource algorithm gain.

**UI:** Planning → Optimize / problem configuration / running status / candidate comparison. **Domain candidates:** OptimizationJob, ProblemSnapshot, ConstraintSet, ObjectiveDefinition, SolverResult, CandidatePlan, Recommendation.

### UC-04 — Simulate and compare scenarios (*Comparer les scénarios*)

**Actor:** planner; manager reviews evidence. **Supporting system:** SUMO/TraCI. **References:** SIM-01–15, OPT-05–07/10, ANA-08, BR-04/05/11, AT-10/14.

**Preconditions:** baseline and candidate configurations exist; executable mapping and supported policy; resources available under the provisional concurrency limit.

**Main success flow**
1. Planner creates a scenario from a plan version and defines demand, fleet, traffic disruptions, horizon, seed and allowed dispatch policy.
2. System displays configuration and unsupported combinations, then freezes an input snapshot for each run.
3. Planner selects baseline/candidate and seeds; system checks comparability of network, demand, traffic, evaluation horizon and measurement conventions; intentional differences are listed.
4. System schedules and starts the runs, displaying progress and actual state. With one-active-run policy, execute sequentially; do not interrupt operational service silently.
5. Engine collects telemetry and events using the experimental environment identity; archives records under run IDs.
6. System finalizes runs, checks expected service/passenger invariants and archive completeness; records validation status.
7. System compares only valid compatible results, showing resource changes, matched passenger demand where available, metrics, variation across seeds and limitations.
8. Planner links evidence to a recommendation or service-plan draft for UC-05.

**Alternate/error flows:** operational run active → queue or reject according to confirmed execution policy; invalid scenario → do not launch; engine fails → record failure and partial evidence; cancellation → retain incomplete state; comparison inputs differ unexpectedly → flag incomparable rather than compute misleading improvement; archive incomplete → do not mark validated completion; offline replay results → label distinct method, not live SUMO evidence.

**Postconditions:** immutable scenario/run inputs, valid or failed result metadata and traceable comparisons; active/public context unchanged. **Acceptance:** compare original 52-bus and expanded 54-bus scenarios on matched seeds; report extra resources; historical 72D evidence can be imported as evidence, not portrayed as a new execution.

**UI:** Simulation lab → Configure → Run monitor → Comparison. **Domain candidates:** ScenarioVersion, SimulationRun, RunInputSnapshot, ExperimentComparison, ValidationReport, ArchiveReference.

### UC-05 — Review, approve and publish a plan (*Valider et publier*)

**Actor:** manager approves/rejects; authorized publisher publishes. Planner submits. **References:** SCH-07/09/10, OPT-06/08–10, AUTH-04/05, BR-03/04/09/12, AT-04.

**Preconditions:** draft saved and validated; submitting actor authorized; applicable evidence linked. Simulation is optional unless a particular policy requires it.

**Main success flow**
1. Planner submits the specific draft version for review.
2. System freezes the reviewed version and records submitter/time; shows timetable, fleet/block checks, coverage issues and available comparison evidence.
3. Manager evaluates feasibility, demand benefits, resource requirements, limitations and operational restrictions.
4. Manager approves the version with an audit record, or rejects with reason.
5. Authorized publisher selects the approved version and its applicable operating period/public context; system rechecks relevant validity and permissions.
6. System publishes that version for subsequent execution and exposes only permitted public schedule data.

**Alternate/error flows:** incomplete or invalid plan → reject submission; manager requests changes → return for draft revision without changing reviewed evidence; competing edit/version → require renewed review; unauthorized approval/publication → reject; unvalidated policy → remain experimental and cannot become default by approval alone; active run exists → published future version does not mutate its frozen configuration.

**Postconditions:** approved/published version or explicit rejection; audit history retained. **Acceptance:** dispatcher without approval permission cannot approve even via direct request; modifying a published schedule creates a new version; manager approval does not enable physical commands.

**UI:** Review queue → Plan review → Approve/Reject → Publish. **Domain candidates:** PlanSubmission, PlanReview, Approval, Publication, AuditEntry.

```mermaid
stateDiagram-v2
    [*] --> Draft
    Draft --> UnderReview: submit valid version
    UnderReview --> Draft: reject / revise
    UnderReview --> Approved: authorized approval
    Approved --> Published: authorized publication
    Published --> Archived: superseded / retired
```

Editing after approval/publication creates a separate draft version; this diagram does not authorize modifying the reviewed snapshot in place.

### UC-06 — Start operational simulation (*Démarrer l'exploitation simulée*)

**Actor:** dispatcher. **Supporting system:** SUMO engine. **References:** SIM-02–12/15, TEL-10/12, BR-03–05/11/16, AT-05/07/14.

**Preconditions:** published supported plan, eligible fleet, engine available, authorized operational context; provisional one-run limit not exceeded. Fixed dispatch is default.

**Main success flow**
1. Dispatcher selects published plan and operating period; verifies availability and supported operational configuration.
2. System creates a unique operational run with immutable plan/network/engine/policy/demand inputs, seed and start metadata.
3. System initializes SUMO and validates readiness; displays initializing state until acknowledged by engine.
4. Engine starts advancing simulation clock; system marks running after confirmation and opens the live operations workspace.
5. TraCI collector streams timestamped observations and events; UC-07 consumes them.
6. Dispatcher may pause/resume/stop using supported controls. Display state only after engine acknowledgment; distinguish simulation clock from wall time.
7. At normal end, system finalizes, archives, reconciles and validates results; marks completed only if required checks succeed.

**Alternate/error flows:** unsupported plan/geometry or conflicting resources → block startup; another run active → explicit busy/queue response; process startup failure → failed with reason; telemetry interrupted → mark stale and reconcile; pause not acknowledged → show pending/failure, do not claim paused; cancelled/aborted → archive partial results and mark cancelled/failed; application restart → reconcile actual engine/process state, not assume running/completed.

**Postconditions:** identified run and authoritative state, or explicit error; archived evidence after finalization. **Acceptance:** dispatcher starts supported pilot from UI, monitors clock and actual state; a failed archive or process is not reported as successful completion. No experimental run automatically becomes public.

**UI:** Operations → Start service / status controls / live view. **Domain candidates:** OperatingContext, SimulationRun, RunState, EngineCommand, CommandAcknowledgment, ArchiveStatus.

### UC-07 — Supervise active vehicle service (*Superviser les véhicules*)

**Actor:** dispatcher; authorized staff read. **Supporting systems:** TraCI and XGBoost. **References:** OPS-01–12, TEL-01–12, ETA-01–11, SCH-11, BR-05–08/15, AT-06/07/08/14.

**Preconditions:** accessible active operational run (or clearly selected experimental monitor); telemetry source registered to correct run/environment.

**Main success flow**
1. Dispatcher opens current fleet snapshot and map/route ladder with run identity and clock.
2. System subscribes to updates after snapshot with sequence/resync semantics; no silent gap between snapshot and stream.
3. System processes telemetry (supporting flow SF-01), updates current positions, trip progress, speed, occupancy and freshness.
4. Dispatcher filters line/direction/pattern/status and selects a vehicle.
5. System displays planned versus observed service, next stop, schedule deviation and measured headways at common reference points.
6. System obtains valid next-stop/terminal ETA (SF-02) and displays source, target and issue time; missing estimates explicitly unavailable.
7. System evaluates policy thresholds and generates alerts for eligible abnormalities; dispatcher may invoke UC-08 or UC-09.
8. System archives relevant observations and exposes authorized updates to public information projection.

**Alternate/error flows:** no active run → show no service and optional published timetable, not fake live buses; stale/missing GPS → mark last-known/stale, exclude from current prediction when required; out-of-order record → never regress current state; lost browser connection → reconnect and resync; invalid ETA → fallback if valid or unavailable, schedule separate; run change → clear old context and subscribe to new one only after authorization.

**Postconditions:** current view reflects correct environment and clock, with honest availability; monitoring never changes vehicle movements by itself. **Acceptance:** old observation does not overwrite newer state; final passenger/stop event counts reconcile; accepted model output not equated with forecast accuracy; UI reconnect restores consistent fleet state.

**UI:** Live operations → Map / route ladder / vehicle panel / alerts. **Domain candidates:** VehicleObservation, VehicleState, StopEvent, PassengerServiceEvent, EtaEstimate, ServiceIrregularity, Alert.

### UC-08 — Investigate bus bunching (*Analyser le regroupement des bus*)

**Actor:** dispatcher. **Supporting systems:** XGBoost; supported CP-SAT regulation engine. **References:** OPS-05–12, ETA-03/04/08, OPT-01–03/06–10, INC-03/04, BR-06–09/15/16, AT-08/09 and v0.2 regulation checks.

**Preconditions:** identified operating context, compatible services and reference stop, configured service policy; observed or valid forecast evidence. No control permitted solely because a warning exists.

**Main success flow**
1. System detects measured headway irregularity at a common stop, or forecast risk based on compatible fresh arrival estimates aligned to a decision clock. It records which type of evidence triggered the alert.
2. Dispatcher opens alert and reviews affected vehicles, service pattern, common target stop, scheduled headway, actual/predicted headways, occupancy, source and freshness.
3. System checks available intervention policy, vehicle readiness, capacity and relevant safety/operational constraints.
4. If evaluation is supported, system compares no action with permitted candidate adjustments; for experimental CP-SAT evaluation, stores solver status and assumptions without granting command authority.
5. System presents benefit/cost proxy, uncertainty, constraints, recommendation status and reasons. Dispatcher reviews the result.
6. Under the current fixed-dispatch policy, continue service and record the finding/no action. If a later explicitly authorized simulation policy permits a command, validate it again at execution time, record authorization and wait for engine acknowledgement; never command physical vehicles.
7. System archives alert, decision and subsequent observable outcome for evaluation.

**Alternate/error flows:** incompatible target stops/patterns or stale estimates → no predicted headway; keep any valid observed alert; possible overtaking/order uncertainty → flag and do not assume a valid positive headway; missing telemetry → unknown, not normal; solver infeasible/unknown or no robust benefit → no intervention; intermediate holding disabled → no holding command; authorization denied or command stale → reject; engine failure/timeout → mark unconfirmed/failed, do not retry blindly; no significant irregularity → close or continue monitoring according to policy.

**Postconditions:** traceable evidence and recorded decision (including no action), with command status only if permitted; unchanged service in default mode. **Acceptance:** 08:00, 08:17, 08:19 at one common stop gives 17 and 2 minute observed headways; 08:30, 08:46, 08:48 valid forecasts give 16 and 2 minutes; incompatible target estimates must not be subtracted; an alert never automatically sends a holding command.

**UI:** Live operations → Bunching alert → Route ladder / evidence / alternatives / decision history. **Domain candidates:** HeadwayObservation, HeadwayForecast, ServicePolicy, RegulationEvaluation, Recommendation, Decision, CommandAcknowledgment.

### UC-09 — Manage incident (*Gérer un incident*)

**Actor:** dispatcher. **References:** INC-01–09, OPS-11/12, AUTH-05, BR-12/14/16, AT-09.

**Preconditions:** staff authorized, operational context identified; report or alert exists or manual creation requested.

**Main success flow**
1. Dispatcher reviews detected alert or creates incident with type, time, location, severity and affected services.
2. System checks context, references and possible duplicate incidents; creates or links a record.
3. Dispatcher acknowledges and investigates, adds notes and records permitted actions.
4. If appropriate, dispatcher publishes a restricted passenger-facing alert describing affected services and known disruption.
5. Dispatcher updates status and evidence as situation changes, resolves incident and closes it after review.
6. System archives state transitions, notes, action status and public alert history.

**Alternate/error flows:** false alarm → record reason and resolve/close; duplicate alert → link to existing incident; unsupported simulator control → log incident without changing SUMO; unauthorized command → reject; uncertain recovery → keep investigating; publication failure → distinguish internal incident from public alert status; experimental incident → isolate from operational/public context.

**Postconditions:** audited incident and optional public projection; no implicit engine control. **Acceptance:** an incident can be acknowledged, investigated, resolved and closed; internal notes never appear in public API; road speed restriction only changes simulator when a supported, authorized command is executed.

**UI:** Incidents → Queue / detail / action history / public alert. **Domain candidates:** Incident, IncidentTransition, IncidentAction, Alert, PublicServiceAlert.

### UC-10 — Consult bus arrivals (*Consulter les prochains passages*)

**Actor:** passenger. **References:** PUB-01–11, AUTH-07, ETA-04/06–08, BR-05/06/14/15, AT-13/14.

**Preconditions:** public network/timetable available or explicitly selected public demonstration context; no staff login required.

**Main success flow**
1. Passenger searches a line or stop and chooses a direction/pattern where relevant.
2. System lists upcoming scheduled arrivals from the published plan.
3. System associates only fresh valid ETA estimates with the selected stop occurrence and compatible trips, using restricted public context.
4. System displays predicted/historical/scheduled/unavailable labels, available bus positions and occupancy, and relevant public alerts.
5. Passenger may consult ordered stops or save favourite lines/stops (initially local storage if confirmed).
6. System refreshes available information while retaining context and clear simulation/demo label.

**Alternate/error flows:** no active public service → schedule only or no available information; stale ETA → unavailable or valid labelled fallback; no model for a downstream stop → schedule reference only, not invented forecast; no occupancy data → unknown; experimental or staff-only access request → reject; no trips serving stop in selected period → explicit no scheduled service; network error → show stale/offline condition and last update if appropriate.

**Postconditions:** passenger sees only permitted information with provenance, no operational changes. **Acceptance:** selected stop receives correctly targeted estimates only; public cannot access private incidents, run controls or arbitrary experiments. Simulation data is not represented as real Casablanca arrivals.

**UI:** Public home → search → stop arrivals / line details / alerts / favourites. **Domain candidates:** PublicOperatingContext, PublishedTimetableView, StopArrivalView, PublicVehicleView; these may be projections rather than persistent entities.

### UC-11 — Replay archived operation (*Rejouer une exploitation*)

**Actor:** dispatcher, planner or manager. **References:** HIS-01–10, TEL-05/11, BR-04/05/07/13, AT-07/11.

**Preconditions:** archived run and its version references accessible; replay permission.

**Main success flow**
1. Actor filters historical runs by scenario, date, seed, status or other supported attributes.
2. System displays run inputs, source, validation and archive completeness.
3. Actor opens replay; system uses archived network/timetable version and independent playback clock.
4. Actor plays, pauses, seeks or changes playback speed.
5. System reconstructs available vehicle states, stop/passenger events, predictions and incident/decision history as known by selected clock.
6. Actor inspects details and exports authorized report if required.

**Alternate/error flows:** failed/partial run → show partial data and warning, no validated badge; missing archive/version → report unavailable component, no substitution with current plan; telemetry gap → display unknown/stale rather than interpolate a claimed observation; future prediction issue time → exclude from past view; replay command attempt → controls playback only, never SUMO.

**Postconditions:** no source records altered, no simulation launched; report records run and scope. **Acceptance:** replay at t uses observations/predictions issued by t only; seek backwards yields same known state; opening archive does not change active operation.

**UI:** History → Run detail → Replay timeline / map / events. **Domain candidates:** ReplaySession, ArchiveReference, HistoricalSnapshot (derived), ReportExport.

### UC-12 — Evaluate service performance (*Évaluer la performance*)

**Actor:** manager or planner; dispatcher read as authorized. **References:** ANA-01–11, ETA-10/11, OPT-06/07, BR-05/06/11/15, AT-12.

**Preconditions:** accessible data and defined reporting scope; comparison method and metric definitions available.

**Main success flow**
1. Actor selects run(s), line/pattern, service period and evaluation cohort.
2. System shows data provenance, validation/completeness and comparison compatibility.
3. System computes trip completion, schedule adherence, headway distribution/gaps, occupancy, passenger completion, accrued waiting/riding time and eligible ETA accuracy/coverage.
4. System presents denominators, time horizon, censoring/weighting and relevant missing data.
5. Actor compares patterns or scenarios; system distinguishes resource changes, offline screening versus live simulation and performance differences.
6. Actor identifies issue(s), exports report and optionally opens planning workflow UC-02/03 with evidence reference.

**Alternate/error flows:** incomplete data → show only defensible metrics and mark unavailable; incompatible cohorts/seeds → no misleading aggregate improvement; no observed matched ETA outcomes → report no accuracy estimate; unknown passenger counts → no synthetic claim of real ridership; unauthorized export → deny; invalid run → diagnostic-only or exclude from validated aggregate.

**Postconditions:** reproducible metrics/report, source references and optional planning finding; no automatic plan change. **Acceptance:** 72D archived results reconcile to 29,334 generated passengers, 27,599 baseline and 28,442 expanded completions, +843; three-seed mean accrued total gain 225.63 s and waiting gain 250.19 s; label extra two buses and synthetic demand. Distinguish macro averages from pooled passenger-weighted means.

**UI:** Analytics → KPI filters / line comparisons / forecast quality / report. **Domain candidates:** MetricDefinition, EvaluationScope, PerformanceReport, ComparisonResult, PlanningFinding.

### UC-13 — Manage staff accounts and permissions (*Administrer les accès*)

**Actor:** administrator. **References:** AUTH-01–07, BR-12/14, AT-01.

**Preconditions:** authenticated active administrator with relevant permissions.

**Main success flow**
1. Administrator searches existing accounts or initiates account creation.
2. System displays account state and assigned roles; administrator sets account details and roles.
3. System validates unique identity and role eligibility, stores changes and audit record.
4. User completes secure authentication/profile workflow; permissions enforced on staff actions independent of frontend visibility.
5. Administrator can modify/deactivate accounts; access is revoked according to defined session/token policy.

**Alternate/error flows:** duplicate account → reject; unauthorized role assignment → deny; invalid credentials → safe generic error; deactivated account → reject sign-in and revoke access according to policy; write/audit failure → do not claim successful change; self-lockout/last administrator safeguard → proposed implementation check for review, not existing specified capability.

**Postconditions:** consistent account state and audited role change. **Acceptance:** public user cannot call staff action, dispatcher cannot approve without permission, deactivated account denied, changes auditable. Public information remains accessible without staff authentication.

**UI:** Administration → Users / roles / audit; staff login/profile. **Domain candidates:** StaffUser, Role, Permission, RoleAssignment, AuditEntry. Authentication mechanism remains technical design work.

## 4. Supporting system flows (not additional principal use-case IDs)

### SF-01 — Collect, process, distribute and archive telemetry

Supports UC-04/06/07/11/12; TEL-01–12. Trigger: engine observation or event batch. Validate source/run, vehicle/trip, sequence/time, coordinate/value bounds; distinguish observation, simulation and ingestion clocks. Deduplicate via stable identity. Store or queue historical observation under run; update current state only if newer. Critical stop/passenger events must survive GPS downsampling. Publish authorized current-state update with sequence. Maintain archive progress and failure status. Out-of-order legitimate observations may be archived, not overwrite current state. On persistence failure, record pending/failure and reconcile before declaring validated completion. Exact buffer, retry, idempotency and recovery implementation are technical design decisions. On restart, recover state from durable records and reconcile run lifecycle. Success does not imply every UI subscriber received every update; reconnect uses snapshot/resync.

### SF-02 — Generate and qualify ETA

Supports UC-07/08/10/12; ETA-01–11. On eligible current observation, build causal ordered feature inputs using only data available at issue clock. Validate target stop occurrence, trip, feature freshness, finite values and model version. Invoke frozen next-stop (21 features) or terminal (24 features) model; apply advisory guards. Archive raw/accepted result, status and issue time as appropriate. If model unusable, use a labelled causal historical estimate only when sufficient valid history and validated estimator policy allow; otherwise unavailable. Preserve separate scheduled time. Match later actual arrival to evaluate error, never use it to generate earlier prediction. API failure does not stop bus service. Archived 73A/73B parity establishes inference preservation, not actual ETA accuracy. Cell 73C fallback remains to be validated before adoption.

### SF-03 — Maintain fleet and network reference data

Supports UC-01/02; NET-01–10, FLT-01–08. Authorized staff create/edit reference records, inspect map and history, record capacity/type and administrative availability. Check unique identifiers, ordered stop occurrences, dependent assignments and version impact. A status change cannot silently cancel a running trip or rewrite prior observation. An available bus is not necessarily free. Derive operational state from assignment/telemetry separately. Flag invalid occupancy under current simulation capacity policy; never repair an observation silently. Specific deletion/retirement policy to be determined during domain modeling.

### SF-04 — Simulation lifecycle, cancellation and finalization

Supports UC-04/06; SIM-01–15. Freeze run inputs; create run ID; initialize; acknowledge running/paused state; process supported commands; record progress. On stop/end, distinguish cancellation from successful normal completion. Finalize input/output artifact archive and reconcile expected service and passenger ledger checks, collision/teleport/readiness criteria as applicable to supported engine. Mark failed/incomplete when validation or archive fails. Store diagnostics and allow inspection; replay does not launch another simulation. Reproduction creates a new run referencing the original configuration and versions, not an overwrite.

### SF-05 — Authorization, auditing and public projection

Supports all cases; AUTH-01–07, PUB-01–11, BR-12/14/16. Staff authenticate; server validates active identity and required permissions for every operation, including run/source scope. Audit sensitive state changes and decisions. Public projection contains only published schedules, explicitly exposed simulated operational context and authorized alerts/observations; no experiments or private fields. A planner/manager with multiple roles may exercise only granted permissions. Exact role-to-action matrix and publisher authority remain to be finalized.

## 5. Three core sequence diagrams

### Planning and CP-SAT candidate generation (UC-02/03/04/05)

```mermaid
sequenceDiagram
    actor P as Planner
    participant A as Application
    participant C as CP-SAT engine
    participant S as SUMO engine
    actor M as Manager
    P->>A: Save draft, frequencies, trips and constraints
    A-->>P: Feasibility diagnostics
    opt Optimization requested
        P->>A: Submit frozen problem
        A->>C: Solve supported problem
        C-->>A: Status, candidate if available, objective evidence
        A->>A: Validate candidate independently
        A-->>P: Candidate or explicit no-solution result
    end
    opt Scenario evidence required
        P->>A: Request matched baseline and candidate runs
        A->>S: Execute isolated scenario snapshots
        S-->>A: Events and run results
        A->>A: Validate archives and comparability
        A-->>P: Matched comparison and limitations
    end
    P->>A: Submit selected validated draft
    M->>A: Review and approve or reject
    A-->>M: Recorded decision
    Note over A,M: Separate authorized publication; no active-run mutation
```

### Live telemetry and ETA (UC-06/07/10)

```mermaid
sequenceDiagram
    actor D as Dispatcher
    participant A as Application
    participant S as SUMO/TraCI
    participant X as XGBoost
    participant H as Historical archive
    actor P as Passenger
    D->>A: Start published supported plan
    A->>S: Initialize identified operational run
    S-->>A: Readiness acknowledged
    loop During simulation
        S-->>A: Observations, stop and passenger events
        A->>A: Validate and update latest state
        A->>H: Archive observation/event batch
        opt Eligible prediction
            A->>X: Causal ordered features
            X-->>A: Prediction or rejection/failure
            A->>A: Qualify result or fallback/unavailable
            A->>H: Archive prediction status
        end
        A-->>D: Current state, alerts and ETA
        P->>A: Query selected public stop
        A-->>P: Restricted source-labelled arrivals
    end
    S-->>A: Normal end or failure
    A->>H: Finalize and reconcile
    A-->>D: Validated completion or explicit failure
```

### Bunching investigation (UC-08)

```mermaid
sequenceDiagram
    participant T as Telemetry and ETA
    participant A as Application
    actor D as Dispatcher
    participant C as Experimental CP-SAT
    T-->>A: Observed headways or compatible forecasts
    A-->>D: Alert with evidence and uncertainty
    D->>A: Inspect permitted alternatives
    opt Supported experimental evaluation
        A->>C: Evaluate no-action vs alternatives
        C-->>A: Feasibility, proxy benefit and status
    end
    A-->>D: Recommendation or no-action reason
    D->>A: Record decision
    Note over A,D: Fixed dispatch remains default; holding disabled
    A->>A: Archive decision and subsequent outcome
```

## 6. Cross-cutting acceptance and traceability

| Existing acceptance ID | Use cases / flows |
|---|---|
| AT-01 Unauthorized access | UC-05, UC-10, UC-13, SF-05 |
| AT-02 Network import | UC-01, SF-03 |
| AT-03 Assignment conflict | UC-02, UC-03 |
| AT-04 Service approval | UC-05, UC-13 |
| AT-05 Simulation execution | UC-06, SF-04 |
| AT-06 Live tracking | UC-07, SF-01 |
| AT-07 Persistence | UC-06/07/11, SF-01/04 |
| AT-08 Prediction failure | UC-07/08/10, SF-02 |
| AT-09 Incident lifecycle | UC-08/09 |
| AT-10 Scenario comparison | UC-03/04/12 |
| AT-11 Replay | UC-11 |
| AT-12 Analytics consistency | UC-12 |
| AT-13 Passenger arrivals | UC-10 |
| AT-14 Context isolation | UC-04/06/07/09/10/11, SF-01/05 |

These are proposed application acceptance tests, not completed implementation tests. Additional detailed assertions above refine the existing requirements and do not change the project scope.

## 7. Domain modeling handoff

The next phase will decide which candidates are entities, value objects, aggregates, domain events, projections or services. The following relationships must be explored (not final schema/cardinality claims):

- Network versions, route patterns and ordered stop occurrences; scheduled trips reference patterns and stop occurrences.
- Service-plan versions, calendars, frequency targets, trips, stop times, vehicle blocks, assignments and vehicle availability.
- Optimization jobs capture problem snapshots and results; feasible candidates become draft plans only by explicit selection.
- Scenarios reference immutable plan/network inputs; runs have unique IDs and explicit environment; observations and predictions are run-scoped.
- ETA targets include trip and stop occurrence, issue time and provenance; headway evidence connects comparable service events or forecasts.
- Alerts, incidents, regulation evaluations, recommendations, decisions and optional command acknowledgements have independent lifecycles.
- Review, approval and publication bind to a particular plan version; archives preserve relevant versions and evidence.
- Current-state and public-arrival views are derived projections, not necessarily persistent business entities.
- PostgreSQL remains proposed owner of business identities and lifecycle; MongoDB remains proposed owner of telemetry, predictions, historical observations and research artifacts. Do not infer database constraints across stores.

## 8. Open decisions and limitations

No change to v0.2 scope or IDs. Confirm role-to-action matrix (especially publisher), exact simulation concurrency/queue policy, operational command authority, supported CP-SAT planning problem and objective weights, service thresholds, fallback validation, retention/recovery and language/account defaults. The one-active-run proposal means experimental comparisons may execute sequentially while an operational run is not active. No real transport organization has validated these workflows. Existing research assets support the tested pilot, not arbitrary timetables, guaranteed optimization benefits or production control. Detailed UI, schemas and API contracts are subsequent deliverables.
