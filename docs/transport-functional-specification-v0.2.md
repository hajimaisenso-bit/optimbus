# Intelligent Public Transport Management Platform

**Functional specification — Cahier des charges fonctionnel**

| Document field | Value |
|---|---|
| Version | 0.2 |
| Date | 2026-12-06 |
| Status | Working functional baseline; pending detailed design and outstanding scope decisions |
| Geography | Casablanca, Morocco — initial research network L033, L082, L139 |
| Working name | CasaTransit (provisional) |
| Language | English, with French domain terminology where useful |

> This document consolidates the functional specification v0.1 and the subsequent clarification of planning, scheduling, optimization, bus bunching and real-world operational workflows. It does not imply that new application modules have been implemented or that a transport authority has approved the requirements. Preserve the requirement identifiers in subsequent revisions. Changes to agreed scope require explicit review.

## Contents

1. [Purpose and scope](#1-purpose-and-scope)
2. [Industry framework and vocabulary](#2-industry-framework-and-vocabulary)
3. [Actors and permissions](#3-actors-and-permissions)
4. [Operating modes and service lifecycle](#4-operating-modes-and-service-lifecycle)
5. [Planning, scheduling and optimization](#5-planning-scheduling-and-optimization)
6. [Operational monitoring, prediction and bus bunching](#6-operational-monitoring-prediction-and-bus-bunching)
7. [Functional requirements](#7-functional-requirements)
8. [Principal use cases](#8-principal-use-cases)
9. [UI and information architecture](#9-ui-and-information-architecture)
10. [Architecture and data ownership](#10-architecture-and-data-ownership)
11. [Global business rules](#11-global-business-rules)
12. [Non-functional requirements](#12-non-functional-requirements)
13. [Research assets, evidence and limitations](#13-research-assets-evidence-and-limitations)
14. [Acceptance scenarios](#14-acceptance-scenarios)
15. [Delivery roadmap and open decisions](#15-delivery-roadmap-and-open-decisions)
16. [Industry references](#16-industry-references)

## 1. Purpose and scope

Build an intelligent public transport operations and decision-support platform (*Plateforme intelligente de supervision, de prévision et d'optimisation du transport public urbain*). It combines the capabilities of a CAD/AVL or SAEIV system with a simulation laboratory and mathematical optimization. The application manages what should happen (planning), what is happening (operations), what may happen (predictions), what could improve (optimization), and whether the improvement works (evaluation).

The platform must resemble real public transport operations rather than merely visualize SUMO. SUMO replaces physical traffic, buses and passenger demand for the initial implementation; it is not the business application. The business workflows should be reusable with future real-world sources. The experimental simulator remains useful even if real vehicle data is later integrated.

### Objectives

| Objective | Functional response |
|---|---|
| Improve reliability and service regularity | Track actual service, monitor headways, detect gaps and bunching, investigate corrective actions |
| Improve passenger information | Clearly labelled next-stop and terminal ETA, timetables, alerts, crowding where known |
| Improve resource allocation | Frequency planning, trip building, vehicle blocking, capacity analysis, optimization |
| Test proposed changes | Reproducible SUMO scenarios and matched comparisons |
| Preserve operational evidence | Telemetry history, event archives, replay and analytics |
| Support accountable decisions | Feasibility validation, human review, versioned plans and audit history |

**In scope:** bus network management, fleet and service planning, simulation lifecycle, operational supervision, telemetry, prediction, alerts, optimization, archives, analytics, staff access control, public information.

**Deferred:** driver-facing application, physical GPS/AVL integration, multimodal journey planning, push notifications, advanced driver rostering. **Outside initial scope:** ticket payment, payroll, accounting, full maintenance ERP, autonomous control of physical vehicles.

## 2. Industry framework and vocabulary

Transmodel (EN 12896) provides the conceptual reference for network, timing, vehicle scheduling and operations monitoring. GTFS Schedule provides an exchange reference for stops, routes, trips and scheduled stop times; GTFS Realtime distinguishes trip updates, vehicle positions and service alerts. NeTEx and SIRI are additional reference standards, not initial compliance requirements. Individual agencies differ in organization, tools and approval procedures; the following workflow is a proposed adaptation, not a claim of exact industry-wide practice.

| Concept | Meaning |
|---|---|
| Transport organization | Entity responsible for operating or managing the network |
| Line (*ligne*) | Publicly identified transport service, e.g. L139 |
| Direction | Direction of a service; direction IDs do not intrinsically mean inbound/outbound |
| Route pattern | Ordered stop sequence and associated path for a particular service variant |
| Stop | Location where passengers may board or alight |
| Trip (*course*) | Scheduled execution of a pattern at a specified time |
| Stop time | Planned arrival/departure of a trip at an ordered stop occurrence |
| Service day | Operational date/calendar context for trips, potentially spanning midnight |
| Timetable (*horaire*) | Collection of scheduled trips and stop times |
| Headway (*intervalle*) | Time between successive compatible services at a common reference point |
| Vehicle | Identified physical or simulated bus with capacity and availability |
| Vehicle block (*graphicage*) | Compatible sequence of trips and non-service movements assigned to one vehicle |
| Recovery/turnaround | Time required between trips, including operational recovery and repositioning where needed |
| Service plan | Versioned combination of network, frequencies, timetable and vehicle-block requirements/assignments |
| Scenario | Immutable-at-execution configuration of plan, fleet, demand, traffic and policies |
| Simulation run | One execution of a scenario with a seed and run ID |
| Telemetry | Timestamped vehicle observations, separate from planned data |
| ETA | Estimated arrival at a specified target stop for a particular trip |
| Alert / incident | Warning about an abnormal condition / managed operational disruption |
| Recommendation | Proposed action or plan change with supporting evidence and review status |

## 3. Actors and permissions

Staff members may hold multiple roles. The first release does not require one separate role for every industry job. The planner also performs scheduling duties. Driver is deferred; SUMO executes simulated driving behavior.

| Actor | Responsibility | Principal functionality |
|---|---|---|
| Administrator (*administrateur*) | Platform administration | Staff accounts, roles, settings, audit and system health |
| Dispatcher (*régulateur/exploitant*) | Active service supervision | Live fleet, schedule deviations, headways, incidents, ETA, permitted operational commands |
| Planner (*planificateur*) | Future services | Network, frequencies, timetables, blocks, allocation, optimization and experimental scenarios |
| Operations manager (*responsable d'exploitation*) | Service performance and approval | Review plans, recommendations, comparative evidence and historical reports; approve/reject |
| Passenger (*voyageur*) | Public information | Lines, stops, schedules, arrivals, public alerts and available occupancy |
| Driver (*conducteur*, deferred) | Execute assigned service | Assignments, instructions, acknowledgement and incident reporting |

Secondary system actors: SUMO, TraCI collector, XGBoost engine, OR-Tools engine, future GPS/AVL adapters.

### Proposed permission matrix

`R` = read; `W` = create/edit/execute where applicable; `A` = approve; `—` = no permission by default. Public views are restricted projections; read access never implies access to internal details.

| Capability | Admin | Dispatcher | Planner | Manager | Passenger |
|---|---|---|---|---|---|
| Accounts, roles, settings | W | — | — | — | — |
| Network and fleet | W | R | W | R | Public R (network only) |
| Service plan drafting | — | R | W | R | Published R |
| Service plan approval | — | — | Submit | A | — |
| Live operations | R | W | R | R | Public R |
| Incident management | — | W | R | R | Public alerts R |
| Experimental scenarios/optimization | Configure platform | R / permitted operation | W | R / A proposals | — |
| Replay and analytics | System health | R | R | R | — |
| Arrival information | R | R | R | R | Public R |

The exact authorization matrix is a design baseline; server-side permissions must be enforced independently of UI visibility. A manager's approval is not authorization to control real vehicles.

## 4. Operating modes and service lifecycle

| Mode | Source and clock | Purpose | Permitted behavior |
|---|---|---|---|
| Operational simulation | Active SUMO run; simulation clock, optionally paced | Reproduce an operating service day | Monitor and use supported simulated operational controls; public demo view may follow explicitly selected run |
| Experimental simulation | Separate SUMO run; accelerated where feasible | Test candidate plans, demand, disruptions and policies | Configure, execute, validate and compare; cannot affect active service |
| Historical replay | Recorded observations; independent playback clock | Inspect past operations | Play/pause/seek/read only; no new commands or rewriting records |
| Real operations (future) | Physical GPS/AVL and passenger data where available; actual clock | Real service management | Not implemented or approved by current project |

All observations have source/environment identity and, for simulation, a run ID. Experimental data must never be published as real service information. Replay controls do not control SUMO. The initial deployment may run only one active SUMO execution at a time; operational and experimental runs are conceptually distinct even if sequential.

```mermaid
flowchart TD
    A[Historical performance and demand] --> B[Strategic and tactical planning]
    B --> C[Frequency plan and trip building]
    C --> D[Vehicle scheduling and feasibility]
    D --> E[Optional scenario simulation and comparison]
    E --> F{Manager review}
    F -->|Revise| B
    F -->|Approve| G[Publish versioned service plan]
    G --> H[Prepare and execute operating service]
    H --> I[Telemetry, prediction, monitoring and incidents]
    I --> J[Archive and evaluate performance]
    J --> A
```

Simulation is a decision-support step for relevant investigations, not necessarily mandatory for every routine timetable change in real organizations. The planner prepares investigations; the manager reviews evidence; the dispatcher supervises service execution.

## 5. Planning, scheduling and optimization

### 5.1 Levels of planning

| Level | Question | Application responsibility |
|---|---|---|
| Strategic | Where should service operate? | Network coverage and long-term resource investigation |
| Tactical | How frequent should service be by period? | Frequency and capacity plans |
| Scheduling | Which trips and vehicle blocks are feasible? | Timetables, turnaround, assignments and optimization |
| Daily preparation | Which available vehicles execute the approved plan? | Availability checks and operational assignments |
| Real-time regulation | What should happen when a service becomes irregular? | Dispatcher monitoring and permitted control recommendations |
| Evaluation | What did passengers experience and what should change next? | Analytics and planning feedback |

### 5.2 Planning workflow

1. Inspect existing performance by line, pattern and period: waiting, occupancy, unfinished trips, service gaps and demand.
2. Define the planning horizon, target service levels, allowed resources, running-time estimates and operational constraints.
3. Prepare or revise a frequency plan by route pattern and period.
4. Build scheduled trips and stop times (trip building).
5. Construct compatible vehicle blocks, then assign available vehicles (vehicle scheduling/graphicage).
6. Validate the plan and identify conflicting assignments, missing coverage or infeasible turnaround.
7. Generate candidate improvements using supported optimization methods. Preserve a no-change baseline.
8. Where appropriate, execute comparable SUMO scenarios with matched demand, traffic and seeds; inspect failures and limitations.
9. Submit the candidate plan and evidence for manager review. Approval/rejection is recorded; publish an approved version for subsequent operation.
10. Monitor actual execution and feed historical performance back into future planning.

A planner can manually prepare and revise plans without requiring an optimizer. Candidate generation and service-plan publication are distinct actions. A solver result marked feasible does not establish that passenger performance will improve in traffic.

### 5.3 Optimization inputs and outputs

| Inputs | Examples |
|---|---|
| Demand | Expected boarding and origin–destination demand by pattern, stop and time; simulated or measured provenance |
| Resources | Available vehicles, capacity, allowed extra fleet, depot and terminal constraints |
| Network | Supported patterns, stop sequences, road/terminal geometry |
| Running times | Scheduled/historical estimates and turnaround allowances |
| Service targets | Minimum coverage, frequency/headway targets, acceptable delays |
| Objectives | Reduce unmet demand, passenger waiting and travel time; improve regularity; limit fleet use and operating cost where defined |

Hard constraints include valid patterns, chronological stop times, no overlapping incompatible vehicle trips, capacity rules, compatible terminal locations/repositioning and minimum turnaround. Soft objectives may penalize irregular intervals, excess waiting or excessive resource use. Objective weights and any cost assumptions must be explicit. Infeasible and interrupted solver outcomes must not be presented as feasible plans; a feasible solution is not automatically optimal.

A simple cyclic fleet estimate is `ceil(round_trip_cycle_time / target_headway)`. Example: 25 minutes each direction plus 5 minutes recovery at each terminal yields a 60-minute cycle. A 10-minute target headway requires at least 6 buses in this idealized cycle; 7.5 minutes requires 8. Actual scheduling adds deadheading, variable travel times, resource constraints and potentially driver availability.

Three distinct optimization responsibilities:

- **Planning/scheduling:** construct frequencies, trips and blocks under constraints. General-purpose CP-SAT timetable/block generation is a new development requirement, not an already validated capability.
- **Fleet allocation:** evaluate resource changes to address insufficient service. Existing +1/+2/+3 offline screening and +2 live evidence are reusable, not proof of a universal economic optimum.
- **Operational dispatch:** compare no intervention with permitted alternatives for ongoing service. Existing CP-SAT dispatch arms remain experimental; intermediate holding is disabled by the validated application policy.

### 5.4 What the planner sees

The planning workspace contains linked views rather than a single Optimize button:

| View | Information and action |
|---|---|
| Demand and service analysis | Historical capacity, unmet demand, waiting and coverage by period |
| Frequency plan | Pattern/period, target headway, estimated fleet requirement, edit targets |
| Timetable | Stop-by-trip matrix; edit departures and stop times; inspect running time |
| Vehicle blocks | Gantt chart of trips, recovery, repositioning and gaps for each block/vehicle |
| Validation | Conflicts, missing resources, unsupported patterns and solver status |
| Candidate comparison | Baseline vs proposal, resources, passenger KPIs, method and uncertainty |
| Review and publication | Draft history, approval, rejection reason and publish action |

Illustrative timetable (not output of the existing solver):

| Stop | T001 | T002 | T003 | T004 |
|---|---|---|---|---|
| Terminal A | 08:00 | 08:10 | 08:20 | 08:30 |
| Stop 2 | 08:05 | 08:15 | 08:25 | 08:35 |
| Stop 3 | 08:12 | 08:22 | 08:32 | 08:42 |
| Terminal B | 08:25 | 08:35 | 08:45 | 08:55 |

```mermaid
gantt
    title Illustrative vehicle block — compatible consecutive trips
    dateFormat HH:mm
    axisFormat %H:%M
    section BUS-001
    A to B          :a1, 08:00, 25m
    Recovery at B   :a2, after a1, 5m
    B to A          :a3, after a2, 25m
    Recovery at A   :a4, after a3, 5m
    A to B          :a5, after a4, 25m
```

Plan lifecycle: `DRAFT → UNDER_REVIEW → APPROVED → PUBLISHED → ARCHIVED`. Rejection returns the proposal for revision. Published versions are immutable for existing runs; subsequent modifications create a new version. Details such as supersession and validity calendars will be refined during domain modeling.

## 6. Operational monitoring, prediction and bus bunching

### 6.1 Monitoring versus prediction

**Detection:** actual arrival/departure observations at a common stop can establish a short headway or large gap without machine learning. For target 10 minutes, actual arrivals 08:00, 08:17, 08:19 give headways of 17 and 2 minutes.

**Forecast:** compare valid arrival estimates for compatible successive vehicles at the same upcoming reference stop and aligned observation time. Forecast arrivals 08:30, 08:46, 08:48 imply predicted headways of 16 and 2 minutes. These values illustrate the concept, not observed Casablanca data. A next-stop estimate for one vehicle and a different target for another cannot be subtracted directly. Missing or incompatible predictions mean unavailable forecast, not no risk.

Bunching arises when delays, passenger accumulation and variable dwell/running times cause a following bus to catch a preceding bus. Headway thresholds depend on service frequency/policy and need calibration. For low-frequency services timetable adherence may be more relevant than uniform spacing. No universal fixed bunching threshold is imposed by this specification.

For random arrivals, repeated service intervals `h_i` and sufficient boarding capacity, expected waiting is `sum(h_i^2) / (2 * sum(h_i))`. Two regular 10-minute intervals yield 5 minutes mean waiting; intervals of 2 and 18 minutes yield 8.2 minutes. This simplified illustration excludes capacity denial and other effects.

### 6.2 Operational flow

```mermaid
flowchart TD
    A[Live SUMO / TraCI observations] --> B[Telemetry validation and current vehicle state]
    B --> C[Observed headways, deviations and occupancy]
    B --> D[Causal feature extraction and XGBoost ETA]
    D --> E[Comparable common-stop forecast, if available]
    C --> F[Service irregularity monitoring]
    E --> F
    F --> G[Alert / dispatcher investigation]
    G --> H[Evaluate permitted alternatives versus no action]
    H --> I{Safe, feasible and justified?}
    I -->|No| J[Continue normal service]
    I -->|Yes| K[Recommendation and authorized simulated action only]
    J --> L[Record decision and outcome]
    K --> L
```

The dispatcher sees a geographic map and a route ladder; the latter conveys progress along an ordered pattern. Headways are measured or forecast time differences at common points, not inferred simply from marker distance. Vehicle details include assigned trip, latest position/time, speed, occupancy, schedule deviation, next-stop and terminal ETA, freshness and estimate source. Observed and predicted irregularities must be clearly distinguished.

Possible industry regulation strategies include terminal dispatch adjustment, holding, extra service, recovery allowance, short turning and stop skipping. This is a conceptual list, **not an implementation commitment**. Only supported and validated simulation commands may execute. Holding can increase onboard passenger time and worsen downstream spacing; compare passenger impacts, safety, resource availability and uncertainty before recommending any action. Fixed dispatch remains the operational baseline, ETA advisory-only, intermediate holding disabled. Short turning and stop skipping are not established supported controls.

### 6.3 Prediction availability and provenance

1. Use the frozen next-stop (21 features) and terminal (24 features) XGBoost models only with valid causal feature inputs and fresh observations.
2. Validate trip and target-stop association, prediction timestamp, age and output plausibility.
3. If invalid or unavailable, consider a separately labelled historical estimate only when sufficient causally available history exists; otherwise mark unavailable.
4. Timetable times remain separate scheduled references, not disguised predictions.
5. Archive model version, target, issue time, source, validity and subsequent actual arrival for evaluation.

No model failure may interrupt normal service. Existing models are not proven to provide reliable multi-stop forecasts for every downstream stop. Historical fallback is a proposed/partially prepared capability whose accuracy and actual archive-level validation remain unresolved. Common-stop bunching forecasting requires its own coverage and accuracy evaluation; a valid HTTP response is not proof of useful forecast accuracy.

## 7. Functional requirements

The following requirement identifiers are retained from v0.1. The planning and regulation clarifications in sections 5–6 specify how these requirements should be interpreted, not a new unrelated scope. Unless explicitly deferred, these are intended capabilities, not claims of completed implementation.

### 7.1 Identity and access (AUTH)

| ID | Requirement |
|---|---|
| AUTH-01 | Secure staff authentication. |
| AUTH-02 | Create, modify and deactivate staff accounts. |
| AUTH-03 | Assign roles and permissions. |
| AUTH-04 | Enforce permission checks at application and API boundaries. |
| AUTH-05 | Audit sensitive actions with identity and timestamp. |
| AUTH-06 | Manage profile and password. |
| AUTH-07 | Provide public transport information without staff authentication. |

Deactivated users cannot authenticate; unauthorized direct API requests are rejected.

### 7.2 Transport network (NET)

| ID | Requirement |
|---|---|
| NET-01 | Consult transportation lines. |
| NET-02 | Create and modify line definitions. |
| NET-03 | Manage geographical bus stops. |
| NET-04 | Manage directions and route patterns. |
| NET-05 | Define ordered stop occurrences for each pattern. |
| NET-06 | Display routes and stops geographically. |
| NET-07 | Import and validate GTFS datasets. |
| NET-08 | Maintain network configuration versions. |
| NET-09 | Identify patterns without executable services. |
| NET-10 | Search and filter network entities. |

A valid pattern contains at least two ordered stop occurrences. Imported schedule data and executable SUMO geometry are not interchangeable; report unsupported mappings. Network modifications cannot retroactively change a historical run.

### 7.3 Fleet (FLT)

| ID | Requirement |
|---|---|
| FLT-01 | Register uniquely identified vehicles. |
| FLT-02 | Define vehicle types and capacity. |
| FLT-03 | Manage vehicle availability. |
| FLT-04 | Consult assigned and unassigned vehicles. |
| FLT-05 | Consult trip history by vehicle. |
| FLT-06 | Mark vehicles unavailable or out of service. |
| FLT-07 | Display operational state when telemetry exists. |
| FLT-08 | Calculate available fleet capacity. |

Administrative status (available, unavailable, maintenance, retired) is distinct from observed operational state (at terminal, in service, returning, offline, breakdown). An available vehicle is not necessarily currently free for assignment. Capacity is enforced under the simulated passenger policy; observations outside bounds are flagged rather than silently changed.

### 7.4 Scheduling and vehicle assignments (SCH)

| ID | Requirement |
|---|---|
| SCH-01 | Create timetables for an operating period or service day. |
| SCH-02 | Generate scheduled trips from route patterns. |
| SCH-03 | Define scheduled arrival and departure times. |
| SCH-04 | Configure desired frequencies by pattern and time period. |
| SCH-05 | Assign vehicles to trips. |
| SCH-06 | Group consecutive compatible trips into vehicle blocks. |
| SCH-07 | Validate assignment feasibility. |
| SCH-08 | Detect overlapping trips and insufficient turnaround/repositioning time. |
| SCH-09 | Submit service plans for approval. |
| SCH-10 | Publish approved timetable versions. |
| SCH-11 | Consult planned versus executed trips. |

Frequency plan, stop-by-trip timetable and vehicle-block Gantt chart are complementary planning views. Validity of a block requires both time and location compatibility. Example: A→B 08:00–08:25 followed by B→A 08:30–08:55 is potentially feasible with five minutes recovery; a trip starting at 08:15 on the same vehicle conflicts.

### 7.5 Operational supervision (OPS)

| ID | Requirement |
|---|---|
| OPS-01 | Display buses on a geographical map. |
| OPS-02 | Filter by line, direction, pattern and operational status. |
| OPS-03 | Display a linear route ladder. |
| OPS-04 | Display vehicle details, assigned trip, progress and next stop. |
| OPS-05 | Compare service execution against the timetable. |
| OPS-06 | Detect early and late services. |
| OPS-07 | Detect observed headway gaps/bunching; display forecast risks only from valid comparable ETAs. |
| OPS-08 | Detect overcrowding and capacity saturation. |
| OPS-09 | Identify stale or missing telemetry. |
| OPS-10 | Display valid next-stop and terminal predictions. |
| OPS-11 | Display operational alerts. |
| OPS-12 | Consult authorized recommendations and execution status. |

A current or forecast alert does not automatically authorize intervention. Live data, predicted values and schedules must be visually distinguishable. The default simulated service remains fixed dispatch.

### 7.6 Telemetry (TEL)

| ID | Requirement |
|---|---|
| TEL-01 | Receive observations from the SUMO/TraCI adapter. |
| TEL-02 | Validate run, vehicle and trip identifiers. |
| TEL-03 | Validate timestamps, coordinates and numerical values. |
| TEL-04 | Maintain the latest known state per active vehicle and environment. |
| TEL-05 | Archive historical observations. |
| TEL-06 | Collect actual stop arrivals/departures. |
| TEL-07 | Collect available boarding/alighting events. |
| TEL-08 | Publish updates to authorized clients. |
| TEL-09 | Detect duplicate, stale and out-of-order observations. |
| TEL-10 | Distinguish simulated, replayed and real data. |
| TEL-11 | Recover historical information after restart. |
| TEL-12 | Detect incomplete archival operations. |

An old observation may be archived but cannot overwrite newer current state. Distinguish simulation time, observation time and ingestion time. Missing data becomes stale/unavailable rather than remaining indefinitely active. Collection and persistence cadence may differ from SUMO step cadence. Archive critical stop/passenger events without losing them due to GPS downsampling. Completion must not hide archive failures.

### 7.7 Arrival prediction (ETA)

| ID | Requirement |
|---|---|
| ETA-01 | Generate next-stop ETA using the validated XGBoost inference implementation. |
| ETA-02 | Generate terminal ETA using the terminal model. |
| ETA-03 | Validate causal inputs and feature freshness. |
| ETA-04 | Identify target stop occurrence and trip of each estimate. |
| ETA-05 | Record issue time and model version. |
| ETA-06 | Provide labelled historical fallback when sufficient valid history is available. |
| ETA-07 | Keep scheduled times separate from estimates. |
| ETA-08 | Mark estimates unavailable when no valid estimate exists. |
| ETA-09 | Archive prediction records. |
| ETA-10 | Compare predictions with subsequently observed arrival times. |
| ETA-11 | Report accuracy and prediction coverage with eligibility denominators. |

Prediction failures do not stop operations. Multi-stop forecast expansion requires separate validation. See section 6 for guards, fallback limitations and headway compatibility.

### 7.8 Incidents and alerts (INC)

| ID | Requirement |
|---|---|
| INC-01 | Create incidents with type, severity, time and location. |
| INC-02 | Associate affected vehicles/patterns. |
| INC-03 | Generate alerts from detected abnormalities. |
| INC-04 | Acknowledge alerts. |
| INC-05 | Record investigation notes and actions. |
| INC-06 | Track resolution. |
| INC-07 | Publish relevant public service alerts. |
| INC-08 | Consult historical incidents. |
| INC-09 | Configure supported road disruptions in scenarios. |

Lifecycle: detected → acknowledged → investigating → resolved → closed. Initial categories include congestion, speed restriction, breakdown, crowding, severe delay, bunching and service gap. Incident logging is distinct from execution of a simulator control. Only supported controls change SUMO behavior; internal notes remain private.

### 7.9 Simulation and scenarios (SIM)

| ID | Requirement |
|---|---|
| SIM-01 | Create and duplicate scenarios. |
| SIM-02 | Select network and timetable versions. |
| SIM-03 | Configure available fleet and passenger demand. |
| SIM-04 | Configure supported traffic disruptions. |
| SIM-05 | Configure duration and random seed. |
| SIM-06 | Select an available dispatch policy. |
| SIM-07 | Start a run from the application. |
| SIM-08 | Pause, resume and stop an active run. |
| SIM-09 | Display simulation clock and progress. |
| SIM-10 | Monitor active simulation through operational UI. |
| SIM-11 | Archive inputs, outputs and execution metadata. |
| SIM-12 | Validate completed simulation results. |
| SIM-13 | Compare compatible simulation runs. |
| SIM-14 | Reproduce a previously configured experiment. |
| SIM-15 | Record failures and incomplete runs. |

```mermaid
stateDiagram-v2
    [*] --> Created
    Created --> Initializing
    Initializing --> Running
    Running --> Paused
    Paused --> Running
    Running --> Finalizing
    Finalizing --> Completed: validation and archive successful
    Initializing --> Failed
    Running --> Failed
    Paused --> Failed
    Finalizing --> Failed
    Created --> Cancelled
    Initializing --> Cancelled
    Running --> Cancelled
    Paused --> Cancelled
    Finalizing --> Cancelled
```

Each run has immutable inputs and unique identity. A run's result must record whether it actually passed validation; partial or cancelled runs remain inspectable but cannot count as validated evidence. Users should not need to manually edit SUMO XML or run Colab cells for supported scenarios. Arbitrary newly configured plans require executable route mapping and validation. Current validated scenarios use a three-hour horizon; arbitrary horizons and live pause/resume are implementation targets, not established current capabilities.

### 7.10 Optimization and decision support (OPT)

| ID | Requirement |
|---|---|
| OPT-01 | Define optimization inputs, objectives and constraints. |
| OPT-02 | Execute supported CP-SAT problems. |
| OPT-03 | Report feasible, infeasible, optimal (only when established) and interrupted/unknown outcomes. |
| OPT-04 | Generate candidate service plans. |
| OPT-05 | Evaluate additional fleet allocation scenarios. |
| OPT-06 | Present recommendations with evidence and limitations. |
| OPT-07 | Compare candidates against a baseline. |
| OPT-08 | Allow authorized review, approval or rejection. |
| OPT-09 | Record solver inputs, outputs and decisions. |
| OPT-10 | Distinguish validated simulation configurations from unvalidated policies/proposals. |

See section 5 for the planning optimizer and section 6 for operational regulation. The user must be able to choose no change. Recommendations must disclose extra resources, objective definitions and constraints; comparisons with different resources must not be presented as equal-resource algorithm gains. Approval creates or selects an authorized plan/version; it does not silently mutate an active run.

### 7.11 History and replay (HIS)

| ID | Requirement |
|---|---|
| HIS-01 | List historical sessions and simulation runs. |
| HIS-02 | Filter by scenario, seed, date and status. |
| HIS-03 | Display configuration and validation status. |
| HIS-04 | Reconstruct recorded vehicle movements. |
| HIS-05 | Support play/pause/seek and playback speed. |
| HIS-06 | Consult stop and passenger events. |
| HIS-07 | Consult historical predictions and incidents. |
| HIS-08 | Consult recommendation and approval history. |
| HIS-09 | Export authorized reports. |
| HIS-10 | Retain relevant historical network and timetable versions. |

Replay uses archived data, not a new SUMO run, and must not modify the original records or use future observations to represent what was known at an earlier clock.

### 7.12 Analytics (ANA)

| ID | Requirement |
|---|---|
| ANA-01 | Calculate scheduled/completed trip counts. |
| ANA-02 | Analyze schedule deviations. |
| ANA-03 | Calculate service intervals, bunching and gap indicators. |
| ANA-04 | Analyze waiting and riding time. |
| ANA-05 | Analyze occupancy and capacity utilization. |
| ANA-06 | Identify unfinished/unserved journeys. |
| ANA-07 | Compare route-pattern performance. |
| ANA-08 | Compare compatible simulation configurations. |
| ANA-09 | Evaluate ETA accuracy and coverage. |
| ANA-10 | Filter by run, line, pattern and time range. |
| ANA-11 | Export performance reports. |

| KPI | Definition / interpretation |
|---|---|
| Trip completion rate | Completed trips / scheduled trips in scope |
| Passenger completion rate | Completed journeys / generated passengers in scope |
| Waiting and riding time | Explicit cohort, horizon and censoring convention; unfinished waiting must not disappear from analysis |
| Total accrued passenger time | Waiting + riding accumulated within the evaluation horizon |
| Schedule adherence | Observed minus scheduled time at comparable stop occurrences |
| Headway regularity | Distribution/variation of intervals at comparable service points |
| Occupancy | Onboard passengers / configured vehicle capacity |
| MAE | Mean absolute ETA error against actual arrival for matched valid cases |
| Forecast coverage | Valid estimates / defined eligible opportunities; distinguish HTTP acceptance from operational coverage |

Simulation provides synthetic passenger-level outcomes that GPS alone cannot measure in real service. Report provenance, time window, weighting, eligibility and data completeness for every comparison.

### 7.13 Passenger information (PUB)

| ID | Requirement |
|---|---|
| PUB-01 | Search lines and stops. |
| PUB-02 | Consult published timetables. |
| PUB-03 | View patterns and ordered stops. |
| PUB-04 | Display available arrival information for a selected stop. |
| PUB-05 | Label predicted, historical, scheduled and unavailable information. |
| PUB-06 | Display public service disruptions. |
| PUB-07 | Display permitted vehicle positions. |
| PUB-08 | Display occupancy where supported. |
| PUB-09 | Support French and Arabic interfaces. |
| PUB-10 | Clearly identify simulation/demo data. |
| PUB-11 | Save favourite lines and stops. |

Public access is a restricted projection of an explicitly selected public operating context, not arbitrary access to experimental runs. No staff-only notes, controls or optimization records. Initial favourites may be local without login; optional registered passenger accounts remain an open scope decision. Full journey planning is deferred.

## 8. Principal use cases

These summaries establish the major end-to-end workflows; detailed exception cases and UML specifications are the next deliverable.

| Use case | Primary actor | Preconditions | Main flow | Expected result / alternate flow |
|---|---|---|---|---|
| UC-01 Import network | Planner | Valid source dataset and permission | Import → validate → inspect mapping → create version | Valid network available; report invalid/unsupported entries without silently treating them as executable |
| UC-02 Prepare service plan | Planner | Network and resources available | Set frequencies → build trips → blocks → validate | Draft plan; conflicts require revision |
| UC-03 Optimize service plan | Planner | Baseline, constraints and demand defined | Run optimizer → inspect status → review candidates | Candidate or explicit infeasible/unknown result; no automatic publication |
| UC-04 Compare scenarios | Planner | Candidate configurations executable | Run matched baseline/candidate → validate → compare | Evidence linked to inputs/seeds; failed or incomparable runs marked |
| UC-05 Approve and publish plan | Manager / authorized publisher | Valid draft submitted | Review evidence and constraints → approve/reject → publish version | Approved immutable version; rejection reason recorded |
| UC-06 Start operational simulation | Dispatcher | Published supported plan, engine available | Start → initialize → observe progress | Active identified run; errors/cancellation recorded |
| UC-07 Supervise vehicle service | Dispatcher | Active operational run | Load snapshot → subscribe → filter → inspect vehicle/route | Current state and labelled ETA; stale observations visible |
| UC-08 Investigate bunching | Dispatcher | Valid observed or forecast evidence | Inspect headway/occupancy → evaluate permitted actions → record decision | No action or supported simulated recommendation/execution; unavailable forecast explicitly marked |
| UC-09 Manage incident | Dispatcher | Report/alert or observed abnormality | Acknowledge → investigate → record actions → resolve/close | Auditable incident; public alert if applicable |
| UC-10 Consult arrivals | Passenger | Published/demo context and selected stop | Search → select → read scheduled and available estimated arrivals | Public information with source/freshness labels; no fabricated downstream ETA |
| UC-11 Replay archived operation | Dispatcher / planner / manager | Accessible recorded run | Select → play/seek → inspect events | Read-only reconstruction; no SUMO control or new predictions using future records |
| UC-12 Evaluate performance | Manager / planner | Compatible verified data | Filter → compute/compare → export → identify planning problem | Reconciled indicators and limitations; feeds next planning cycle |
| UC-13 Manage accounts | Administrator | Administrator authenticated | Create/edit/deactivate account and assign roles | Permission change enforced and audited |

## 9. UI and information architecture

One Angular application with separate staff and responsive public workspaces. Detailed wireframes and visual design are not yet implemented. Reference professional tools for workflow, not wholesale copying.

### Staff navigation

| Page | Main components | Users |
|---|---|---|
| Overview | Service situation, active vehicles, trip progress, alerts, capacity and reliability | Dispatcher, manager, planner |
| Live operations | Geographic map, route ladder, fleet filters, vehicle inspector, ETA, headways, incident and recommendation panel | Dispatcher primarily |
| Network | Line/pattern/stop editor, map, GTFS import and validation | Planner |
| Fleet | Vehicle inventory, status, capacity, assignments and history | Planner / authorized staff |
| Scheduling | Demand analysis, frequencies, stop-by-trip timetable, vehicle-block Gantt, validation, version review | Planner, manager |
| Incidents | List/map, severity, impacted services, acknowledgement, actions, public alert | Dispatcher |
| Simulation lab | Scenario configuration, seeds, demand/disruption, supported policies, execution controls and comparisons | Planner / authorized dispatcher |
| Optimization | Objectives, constraints, solver status, candidate plans, comparative evidence and approval | Planner, manager |
| History | Run list, map replay, timeline, archived events and prediction history | Staff with permissions |
| Analytics | Performance by pattern/time, reliability, capacity, unmet demand, ETA accuracy and comparisons | Manager, planner |
| Administration | Accounts, roles, settings, audit and system health | Administrator |

Planning may link directly to optimization and simulation lab; these need not be independent disjoint workflows or excessive navigation layers.

### Concept wireframes

```text
STAFF / SCHEDULING                         Service plan: Morning [DRAFT]
+----------------+------------------------------------------------------+
| Overview       | Frequencies | Timetable | Vehicle blocks | Validate |
| Live operations| Pattern / service period / fleet limit              |
| Network        |------------------------------------------------------|
| Fleet          | BUS-001  [Trip A→B] [Recovery] [Trip B→A]             |
| Scheduling     | BUS-002     [Trip A→B] [Recovery] [Trip B→A]          |
| Incidents      | BUS-003        [Trip A→B] [Recovery] [Trip B→A]       |
| Simulation lab |          08:00     08:30     09:00     09:30         |
| Optimization   |------------------------------------------------------|
| History        | Fleet required | Conflicts | Unserved patterns      |
| Analytics      | [Generate candidate] [Validate] [Test in simulation] |
| Administration | [Submit for review]                                 |
+----------------+------------------------------------------------------+

STAFF / LIVE OPERATIONS                   Operational simulation | Clock
+----------------+----------------------------------+-------------------+
| Navigation     | Map / route ladder               | Vehicle inspector |
|                | Filter: Line / Pattern / Status  | Trip / next stop  |
|                | Actual vehicle positions         | Speed / occupancy |
|                | Stops, affected road segments    | Delay / ETA source|
|                |                                  | Freshness         |
|                | Headways at common stop          | Alert details     |
|                | Observed gap / forecast risk     | Permitted actions |
+----------------+----------------------------------+-------------------+

STAFF / SCENARIO COMPARISON
+--------------------------+----------------+----------------+-----------+
| KPI / resource           | Baseline       | Candidate      | Change    |
| Fleet / trips            |                |                |           |
| Passenger completions    |                |                |           |
| Waiting / total time     |                |                |           |
| Headway reliability      |                |                |           |
| Validation and method    |                |                |           |
+--------------------------+----------------+----------------+-----------+
| Matched demand, seeds, constraints, limitations and approval history |
+------------------------------------------------------------------------+
```

### Public navigation

Home/search, map, lines, stop arrivals, public alerts, favourites. Mobile-friendly design; French and Arabic/RTL support as proposed. Each arrival has its source and freshness; no claim of actual live Casablanca arrivals while using simulated data. Public interface should stay simple and separate from staff controls.

## 10. Architecture and data ownership

### 10.1 Deployment approach

**User decision: use a modular monolith, not distributed business microservices.** One Spring Boot application with domain packages and in-process Java interfaces/events. One Angular frontend. One Python computational companion process integrating existing SUMO/TraCI, XGBoost and OR-Tools components; avoid separate deployments for each domain. Its exact control/transport protocol is a later technical design decision. No initial API gateway, Eureka, Kafka, RabbitMQ, Redis or Kubernetes. Docker Compose is the proposed local infrastructure.

```mermaid
flowchart TD
    UI[Angular staff and passenger workspaces] <-->|REST / WebSocket| APP[Spring Boot modular monolith]
    APP <-->|Private engine adapter| PY[Python companion: SUMO / TraCI / XGBoost / OR-Tools]
    APP <--> PG[(PostgreSQL: transactional domain)]
    APP <--> MG[(MongoDB: observations and artifacts)]
    PY --> TEL[Normalized telemetry ingestion]
    TEL --> APP
    GPS[Future GPS / AVL adapter] -.-> TEL
```

Proposed domain packages: identity, transport, fleet, scheduling, operations, simulation, telemetry, prediction, optimization, incidents, replay, analytics, passenger information and shared infrastructure. Package boundaries are not network boundaries. Some related packages may be grouped during design.

### 10.2 Telemetry ownership

SUMO produces movement and passenger observations; the Python TraCI adapter collects them and extracts source-specific causal features. Simulation module owns scenario and run lifecycle and delegates engine control. Telemetry module owns validation, normalization, latest-state management, archival and distribution. Prediction module owns ETA semantics and availability, using the Python models. Analytics consumes observations and results; frontend renders read models. Do not duplicate the feature extraction algorithm independently in Java.

```mermaid
flowchart LR
    S[SUMO / TraCI] --> T[Telemetry ingestion]
    T --> C[Current state cache]
    T --> H[(MongoDB history)]
    T --> P[Prediction adapter]
    P --> H
    P --> C
    C --> W[REST snapshot / WebSocket updates]
    W --> UI[Angular map]
    H --> R[Replay and analytics]
    R --> UI
```

Initial snapshot via REST followed by incremental WebSocket updates is proposed; reconnect/resync, ordering, bounded queues and persistence failure behavior must be designed. Spring application events are not durable delivery by themselves. A thread-safe in-process cache may suffice initially; MongoDB provides durable observations. Archive batching must not silently drop critical records. Current state can be reconstructed or explicitly invalidated on restart.

Illustrative normalized telemetry record (field names provisional):

```json
{
  "runId": "SIM-001",
  "source": "SUMO",
  "vehicleId": "BUS-029",
  "tripId": "TRIP-001",
  "patternId": "L139_dir1_p7",
  "simulationTimeS": 3600,
  "position": {"latitude": 33.5731, "longitude": -7.5898},
  "speedKmh": 24.5,
  "occupancy": 76,
  "capacity": 100,
  "nextStopIndex": 9,
  "status": "IN_SERVICE"
}
```

This is an example, not an actual telemetry observation. Production schema must define observation identity, clock/units, coordinate system, source, version, and ingestion timestamp.

### 10.3 PostgreSQL and MongoDB

Retain both in the proposed architecture, with a single authoritative owner of each kind of record. PostgreSQL manages business integrity; MongoDB retains existing research archives and observation history. Exact schemas and indexes are deferred.

| PostgreSQL: proposed relational ownership | MongoDB: proposed observational ownership |
|---|---|
| users, roles, user_roles | vehicle_telemetry |
| lines, route_patterns, stops, pattern_stops | stop_events |
| vehicles, vehicle_types, depots | passenger_service_events |
| timetables, trips, stop_times, blocks, assignments | eta_predictions |
| scenarios, scenario_versions, simulation_runs | simulation_events |
| incidents, incident_actions, public service alerts | control_decisions (detailed evaluation records) |
| optimization_jobs, recommendations, approvals | performance_snapshots |
| business audit records | GridFS: model files, SUMO configs and verified experiment bundles |

Use stable application-managed identifiers across databases. PostgreSQL owns business run lifecycle; MongoDB owns observations and evidence, not a second mutable lifecycle authority. Cross-database foreign keys/atomic transactions are not assumed. Define idempotency, reconciliation, reference validation and archival failure recovery. Existing research collections must be preserved; migrate/import explicitly into application-specific structures. Do not embed credentials in project artifacts.

## 11. Global business rules

| ID | Rule |
|---|---|
| BR-01 | Unique identities for vehicles, trips, patterns and runs; service-date/run context disambiguates execution instances. |
| BR-02 | No incompatible overlapping vehicle assignments. |
| BR-03 | Only approved plans are published for normal operational execution. |
| BR-04 | Historical runs retain immutable input configurations. |
| BR-05 | Real, simulated and replayed data remain distinguishable. |
| BR-06 | Missing data is not evidence of normal service. |
| BR-07 | No future-observation leakage in predictions or causal replay. |
| BR-08 | Prediction failure cannot interrupt normal operation. |
| BR-09 | Experimental optimization policies cannot automatically become operational defaults. |
| BR-10 | Unsupported/unserved patterns are explicitly identified. |
| BR-11 | Failed simulations cannot be presented as validated evidence. |
| BR-12 | Sensitive changes and approvals are auditable. |
| BR-13 | Replay cannot modify original observations. |
| BR-14 | Public information is separated from private operational data. |
| BR-15 | Scheduled, observed and predicted times are separate concepts. |
| BR-16 | No physical vehicle commands in current scope. |

## 12. Non-functional requirements

Targets below are proposed, not benchmark results.

| Category | Requirement / initial target |
|---|---|
| Performance | Normally show telemetry within two seconds of ingestion in paced operational simulation; routine application queries target <500 ms under initial workload. Define workload and measure before claiming compliance. |
| Security | Server-side authentication/authorization, password protection, input validation, private engine interface and protected secrets. |
| Reliability | ETA or dashboard disconnection does not crash the simulation; failures visible to operators. |
| Persistence | Completed metadata and historical observations survive restart; critical evidence retained. |
| Recovery | Interrupted runs identified, not falsely completed; reconnect resync and archive reconciliation. |
| Maintainability | Domain-oriented modular monolith and clear Python integration contract; versioned schemas and migrations. |
| Usability | Clear actions, contextual details, readable maps, meaningful status and error messages. |
| Localization | Proposed French staff interface and French/Arabic public interface; RTL support. Final language scope to be confirmed. |
| Reproducibility | Record scenario/network/plan/model/engine versions, seeds, data provenance and archive integrity. |
| Integrity | Validate references and assignment constraints, deduplicate observations, prevent out-of-order state regression. |
| Observability | Structured logs, engine/service health, run progress, failures and archival status. |
| Deployment | Docker Compose on local development host with persistent database volumes; no production readiness claim. |

## 13. Research assets, evidence and limitations

This section preserves the handoff from the Colab research phase. The Spring Boot application, Angular UI and application database schemas have **not** yet been built. Tested Python artifacts are prototypes/reusable intelligence components, not a completed application backend.

| Asset | Established status |
|---|---|
| Network and pilot | Casablanca subset L033/L082/L139; 8 patterns configured, 6 executable in original pilot; L139_dir0_p5 and L139_dir1_p6 remain unserved |
| Original simulation | 55 trips, 52 physical buses, 3 reuses; 100 capacity per bus in tested configuration; 10,800-second horizon |
| XGBoost | Next-stop 21 features and terminal 24 features, frozen model artifacts |
| Dispatch | Fixed baseline, no-ETA and predictive CP-SAT experimental arms; no consistent substantial predictive advantage established |
| Intermediate holding | Tested causal capacity controller chose no interventions; disabled in validated application policy |
| 72C | Offline service-allocation screening for +0/+1/+2/+3 dedicated buses on L139_dir1_p7 |
| 72D | +2 buses validated in live SUMO on all 3 previously evaluated seeds; 57 trips, 54 buses |
| 73A | Frozen inference served through FastAPI; 2,481 archived rows with exact raw parity; 20 HTTP checks passed |
| 73B | Live SUMO → localhost FastAPI advisory integration; exact baseline passenger/stop parity, 2,444 requests, 2,430 accepted, 14 guard rejections, 21,213 GPS records, mean localhost API latency 3.68 ms |
| 73C | Replay and historical fallback script supplied; archive-level execution not confirmed in this conversation |

### 13.1 Live fleet expansion evidence (72D)

Matched validation seeds: 52011, 52012, 52013; synthetic demand; fixed dispatch in both fleet configurations.

| Seed | Passengers | Baseline completed | Expanded completed | Gain | Mean wait saving (s) | Mean total accrued time saving (s) |
|---|---:|---:|---:|---:|---:|---:|
| 52011 | 9,658 | 9,134 | 9,400 | 266 | 242.93 | 218.22 |
| 52012 | 9,740 | 9,195 | 9,445 | 250 | 232.32 | 212.20 |
| 52013 | 9,936 | 9,270 | 9,597 | 327 | 275.30 | 246.46 |
| Total / macro mean | 29,334 | 27,599 | 28,442 | 843 | 250.19 | 225.63 |

Completion rose from 94.08% to 96.96%; unfinished journeys fell from 1,735 to 892 (48.59% reduction). L139 pattern 7 unfinished journeys fell from 972 to 129. Extra buses were dedicated to that pattern with origin readiness at 600 and 3,600 seconds (scheduled departure at 612 and 3,612 seconds). The gains are simulation evidence for additional capacity, not ML-only effects or proof of real-world profitability.

The offline +2 screen projected +901 completions and mean total saving 223.21 s. It is not the same method as the live +2 result; do not combine offline and live values as if equally validated. Validation seeds were previously examined, not blind fresh tests. Additional fleet availability, costs, real demand and real terminal capacity are unresolved. No actual transport authority endorsement or real deployment certification.

### 13.2 Policy and archive handoff

Existing policy: `72B_application_policy_v1`, environment `simulation_only`, default dispatch `fixed`, available arms `fixed`, `no_eta`, `predictive`; latter two experimental. ETA advisory only with valid fresh features. Historical/schedule references labelled distinctly. Intermediate holding disabled, real vehicle commands disabled and production dispatch not approved.

Verified archive IDs from prior Colab outputs (MongoDB `control_artifact_registry` / GridFS `control_artifacts`):

| Archive | SHA-256 identifier |
|---|---|
| Original pilot | `0d0238338b170003121dbd769a22a99f7b8059e0e5cfe2b8aee5a233e1335d3e` |
| Frozen models | `79339fb5b7c2d58bdc76d343f4e875fe0221033f27f90f760c0cafac78d1883d` |
| 72A consolidated evaluation | `03cf69f8d830638e94d12f432b44b915b348945868701ddf959badd14f9b5782` |
| 72B application policy and service audit | `7b5abfbdaa6beb49a4eadca8cc0ae6928eddf8c03ac734f63945f664e2a14d55` |
| 72C offline expansion | `af62ea5b2c28076c4a16aec9e2f47a95c1f7adb551881525ef79057a4ec9cceb` |
| 72D expanded pilot | `a3d575fa12d39efd6a9c0aead54733d5784fc04be72a66d714b6947bff121f50` |
| 72D final live expansion report | `c85292e1f38574a51be89356a08f5493dc1c1b45c3bf9f1943e139fabaa5b945` |
| 73A Python backend prototype | `046ad8b86640ac38300abfd9fd0f85b392a9d373a26c31a0d4b1546ea7196ac2` |
| 73B live integration | `8e9caa1c9980075bad4a37d73da39cb186616d11ce16a1c6cf836627cc631023` |

These identifiers record previous user-reported verified checkpoints; this document creation does not re-query MongoDB. Restore and hash-verify required artifacts when integrating them. Do not retrain models or repeat prior experiments without a new reason.

## 14. Acceptance scenarios

Acceptance requires observable end-to-end behavior, not just successful individual API requests. Use controlled fixtures and validated reference archives where relevant. These tests are planned, not yet passed by the application.

| ID | Scenario | Expected outcome | Requirements |
|---|---|---|---|
| AT-01 | Unauthorized access | Public user cannot invoke staff actions; dispatcher without approval permission cannot approve a plan. | AUTH-04, PUB-10 |
| AT-02 | Network import | L033/L082/L139 and valid ordered patterns imported; unsupported patterns explicitly flagged. | NET-05, NET-07, NET-09 |
| AT-03 | Assignment conflict | Reject overlapping or location-incompatible assignments; show reason. | SCH-07, SCH-08 |
| AT-04 | Service approval | Authorized manager approves valid submitted plan; published version is retained. | SCH-09, SCH-10, AUTH-05 |
| AT-05 | Simulation execution | Dispatcher starts a supported approved plan from UI; lifecycle and failure status accurate. | SIM-07–SIM-10, SIM-15 |
| AT-06 | Live tracking | Map and route ladder reflect actual simulated observations; reconnect restores consistent state. | OPS-01–OPS-04, TEL-04, TEL-08 |
| AT-07 | Persistence | Archived observations and configuration remain queryable after application restart. | TEL-05, TEL-11, SIM-11 |
| AT-08 | Prediction failure | Rejected/stale estimate labelled unavailable or valid historical fallback; scheduled reference distinct; simulation continues. | ETA-03, ETA-06–ETA-08, BR-08 |
| AT-09 | Incident lifecycle | Dispatcher acknowledges, investigates, records actions and closes an incident; public alert is restricted. | INC-01–INC-08 |
| AT-10 | Scenario comparison | Compatible original/expanded scenarios compared under matched conditions; extra resources and evaluation method explicit. | SIM-13, OPT-05–OPT-07 |
| AT-11 | Replay | Archived run can be played and sought without starting SUMO; records unchanged. | HIS-04, HIS-05, BR-13 |
| AT-12 | Analytics consistency | Reconstructed KPIs reconcile with verified passenger/stop ledgers, including incomplete journeys. | ANA-01–ANA-11 |
| AT-13 | Passenger arrivals | Public user selects a stop and sees valid, source-labelled information in the selected demo context. | PUB-01–PUB-10 |
| AT-14 | Isolation | Experimental or historical data cannot overwrite active service state or appear as real live information. | TEL-10, BR-05, BR-14 |

### Clarification checks for planning and regulation

The following derived checks make the existing requirements testable without introducing new functional modules:

- For SCH-04/06/07, a planner can inspect frequency targets, a stop-by-trip matrix and compatible vehicle blocks, with explicit conflicts and required resources.
- For OPT-01–04, solver input constraints and objective are recorded; infeasible/unknown outcomes are not presented as approved plans.
- For OPS-07, measured headways of 17 and 2 minutes at a common stop can be identified as irregular under a suitable configured policy; no inference is required for detection.
- For ETA-03/04 and OPS-07, comparing incompatible target-stop predictions must not produce a forecast headway. Missing forecasts must not imply zero risk.
- For OPS-12, OPT-08/10 and BR-09/16, an observed or predicted bunching alert does not automatically issue a command. No physical control endpoint is authorized; intermediate holding remains disabled in the validated default policy.
- For TEL-09, replay at clock `t` cannot use observations issued after `t` to represent what the operator knew then.
- For SIM-12 and TEL-12, validation or archive failure cannot be silently recorded as successful validated completion.

## 15. Delivery roadmap and open decisions

### 15.1 Development sequence

| Stage | Deliverable | Current status |
|---|---|---|
| Research and benchmarking | Public transport domain and comparison of existing platforms | Completed initial research |
| Functional specification | Requirements, actors, planning and operating workflows | Current baseline v0.2 |
| Detailed use-case specifications | Preconditions, main and alternative flows, permissions, postconditions and acceptance criteria | Next |
| Domain modeling | UML class diagrams, entity lifecycles, boundaries and invariants | Pending |
| UI/UX design | Staff/public wireframes, timetable and vehicle-block workflows, live operations and comparison screens | Pending; conceptual examples only |
| Technical architecture | Domain packages, PostgreSQL/MongoDB schemas, engine and archive integration, security | Pending |
| API contracts | REST/OpenAPI, WebSocket messages, simulator lifecycle, telemetry and prediction semantics | Pending |
| Project initialization | Git, Spring Boot, Angular, Docker Compose, local persistent databases | Pending |
| Incremental implementation | Foundation, operations, intelligence, replay/analytics and public information | Pending |
| End-to-end validation | Functional, security, recovery and performance tests | Pending |

Suggested implementation increments:

1. Foundation: identity, network import, fleet, timetable and assignments.
2. Operational core: supported simulation lifecycle, telemetry, persistence, live map and route ladder.
3. Intelligence: prediction and availability, incidents, scheduling and optimization candidates, scenario comparison.
4. Complete initial platform: replay, analytics, manager review and public information.
5. Optional extensions: driver app, physical GPS integration, multimodal routing and notifications.

### 15.2 Agreed direction versus provisional defaults

**Explicitly agreed:** domain-organized modular monolith instead of business microservices; realistic public transport workflows with SUMO supplying the simulated operating environment; retain planning/optimization, prediction and bus-bunching functionality; preserve the existing functional scope and use clarifications as interpretation.

**Proposed architecture retained from earlier discussion:** Spring Boot, Angular, PostgreSQL plus MongoDB, one Python companion process, local Docker Compose deployment. Technical contracts and schemas remain to be designed.

**Open decisions (not silently approved):**

| Decision | Proposed starting default | To confirm |
|---|---|---|
| Organization scope | One transport organization | Multi-operator tenancy if required |
| Public accounts | Anonymous access; local favourites | Optional registered passenger accounts |
| Simulation concurrency | One running SUMO execution at a time | Resource isolation and multiple runs later |
| Decision authority | Human review for important changes; fixed dispatch baseline | Which validated simulated commands are permitted and by whom |
| Languages | French staff UI; French/Arabic public UI | Full bilingual staff support or English-first development |
| Product emphasis | Operations and intelligent planning primary; public information included | Depth of public functionality |
| Planning solver | General-purpose timetable/block generation to be developed incrementally | Objective weights, constraints, available resources and solver acceptance criteria |
| Operational thresholds | Configurable service policies | Headway, crowding, lateness, freshness and alert calibration |
| Fallback ETA | Labelled causal historical estimate if supported | Validate 73C and estimator accuracy before adoption |
| Data governance | Preserve research archives; separate application datasets | Retention, migration, reconciliation, privacy and backups |

## 16. Industry references

References retained from the preceding research discussion; links are provided for further study, not newly verified during this document consolidation. Supplier case studies describe particular deployments and do not establish universal agency practice. Private Casabus operating procedures and requirements have not been inspected.

| Reference | Relevance |
|---|---|
| [Transmodel — European reference data model](https://transmodel-cen.eu/index.php/about/) | Transport terminology and conceptual framework |
| [Transmodel — Vehicle scheduling tutorial](https://transmodel-cen.eu/index.php/vehicle-scheduling-tutorial/) | Vehicle journeys, blocks and assignments |
| [Transmodel — Operations monitoring and control](https://transmodel-cen.eu/index.php/oper/) | Operational monitoring and regulation |
| [GTFS documentation](https://gtfs.org/documentation/overview/) | Schedule and realtime data structures |
| [TransLink — Managing the transit network](https://www.translink.ca/plans-and-projects/strategies-plans-and-guidelines/managing-the-transit-network) | Service planning, evaluation and service guidelines |
| [Optibus — Scheduling](https://optibus.com/product/scheduling/) | Professional planning and scheduling interface inspiration |
| [MBTA Skate](https://tid.mbta.com/case-study-skate/) | Dispatcher workflow, live map and route ladder |
| [MBTA Public API](https://api-v3.mbta.com/docs/swagger/index.html) | Public transport API concepts |
| [MBTA LAMP](https://performancedata.mbta.com/) | Historical performance data |
| [MBTA Transit Performance](https://github.com/mbta/transit-performance) | Open-source performance calculations |
| [Transport for London bus performance](https://tfl.gov.uk/forms/14144.aspx) | Reliability, punctuality and service interval evaluation |
| [Singapore LTA Bus Contracting Model](https://www.lta.gov.sg/content/ltagov/en/who_we_are/our_work/public_transport_system/bus/bus_contracting_model.html) | Service reliability standards |
| [UK Bus Open Data implementation guide](https://www.gov.uk/government/publications/bus-open-data-implementation-guide/bus-open-data-implementation-guide) | Public transport information exchange |
| [Dakar BRT NAVINEO case study](https://systrans.com/the-systrans-navineo-cad-avl-system-at-the-heart-of-dakars-brt-operations/) | CAD/AVL in an African transport network |
| [Québec RTC bus route optimization case study](https://www.anylogic.com/resources/case-studies/high-frequency-bus-route-optimization-to-avoid-bus-bunching/) | Simulation-based planning and bus-bunching investigation |
| [Bus bunching research review](https://www.tandfonline.com/doi/full/10.1080/01441647.2024.2313969) | Detection and regulation strategies |
| [Esri Transit On-Time Performance](https://doc.arcgis.com/en/arcgis-solutions/latest/reference/use-transit-on-time-performance.htm) | GIS operational and performance interfaces |
| [Conveyal Analysis](https://conveyal.com/learn) | Scenario-based planning |
| [OpenTripPlanner](https://github.com/opentripplanner/OpenTripPlanner) | Future journey planning |
| [Casabus](https://www.casabus.ma/) | Existing local passenger-facing service |

---

**Handoff instruction for future development sessions:** Retrieve this Markdown file as the functional baseline before designing or implementing the application. Use the existing Colab artifacts as reusable computational assets, distinguish verified results from planned features, preserve requirement identifiers, and record proposed scope changes as explicit revisions. Next task: detailed use-case specifications and domain modeling, followed by wireframes and technical contracts. Do not mistake this document for a completed software implementation or approval for physical operations.
