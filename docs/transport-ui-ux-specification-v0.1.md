# CasaTransit — UI/UX and interaction specification

Version 0.1 | 2026-12-06 | Design draft, not application implementation

## 1. Baseline and scope

Companion to `transport-functional-specification-v0.2.md`, `transport-use-case-specification-v0.1.md`, `transport-domain-model-v0.1.md`, and `transport-open-source-reference-v0.1.md`. Preserve all requirements and use-case identifiers. This document proposes screen composition and interactions, not additional business features. `transport-ui-prototype-v0.1.html` is a standalone, offline prototype: fixtures, no real GIS, authentication, persistence, solver, SUMO connection, or live feeds. It is not Angular source and cannot approve or execute anything.

## 2. Experience principles

- One Angular application, separate staff and public layouts. Desktop-first staff workspace; mobile-first public workspace.
- Prioritize completing operational tasks rather than showing many disconnected KPIs. Keep current context visible: service day, active run, plan revision, mode, source, clock and connection freshness.
- Planning = intended future service; operations = current execution; experiments = isolated evaluation; replay = read-only historical execution. Never mix their records or clock values.
- Use concise status text plus icon/shape, not color alone. Distinguish current observations, schedule, historical estimates, valid model output and unavailable data.
- Dense tables, resizable/collapsible map and inspector panels, sticky filters and headers, keyboard-accessible controls. Include empty, loading, partial, stale, offline, forbidden, failed and invalid states. No infinite spinner for an interrupted run.
- French staff UI and French/Arabic public UI are proposed defaults, not finalized. Prototype uses English for shared review. Arabic layouts need actual RTL testing, not only text translation.
- Use MapLibre GL JS candidate for geographic maps, D3 or ECharts for diagrams, established GTFS tools for import. References: MBTA Skate, Optibus, GTFS-to-Chart, DoveBus, GTFS Express, MBTA LAMP. Evaluate licenses, compatibility and map tile provider later.

## 3. Information architecture and role entry points

| Navigation | Typical actor | Use case / requirement group | Primary purpose |
|---|---|---|---|
| Overview | Dispatcher, planner, manager | UC-07/12; OPS, ANA | Context-specific current service or plan summary |
| Live operations | Dispatcher; authorized readers | UC-06/07/08; OPS, TEL, ETA | Map, route ladder, stringline and vehicle inspector |
| Network | Planner | UC-01; NET | Import, validate, inspect and version lines, patterns, stops and geometry |
| Fleet | Planner, authorized staff | UC-02; FLT | Availability, capacity, assignments and history |
| Scheduling | Planner, manager review | UC-02/05; SCH | Plan editor, frequencies, timetable, blocks, conflicts and review |
| Incidents | Dispatcher | UC-09; INC | Acknowledge, investigate, manage, publish public alerts |
| Simulation lab | Planner / authorized staff | UC-04/06; SIM | Scenario setup, run lifecycle, validated comparison |
| Optimization | Planner, manager review | UC-03/05/08; OPT | CP-SAT problem, job, candidates, evidence and review |
| History | Authorized staff | UC-11; HIS | Run search, replay timeline, archived observations |
| Analytics | Manager, planner | UC-12; ANA | Reliability, passenger outcomes, performance and prediction evidence |
| Administration | Admin | UC-13; AUTH | Account, role, permissions, audit and health |
| Public workspace | Passenger | UC-10; PUB | Search, lines, stop arrivals, map, service alerts, favourites |

Proposed landing pages: dispatcher -> Live operations; planner -> Scheduling; manager -> Overview/Analytics; administrator -> Administration; passenger -> public home. Navigation filters actions by authorized permissions; server checks remain mandatory. A design role preview is not authentication. Publication authority remains unresolved. No driver workspace in v1.

## 4. Staff application shell

```text
+------------------+----------------------------------------------------------+
| CasaTransit      | Breadcrumb / selected service day / context + status   |
| Workspace menu   | Clock (simulation or wall time explicitly labeled)      |
| Overview         +----------------------------------------------------------+
| Live operations  | Page title       Primary permitted action               |
| Network          | Persistent contextual filters                            |
| Fleet            |                                                          |
| Scheduling       | Main workspace (map, timetable, Gantt, tables, charts)   |
| Optimization     |                            Contextual inspector          |
| Simulation lab   |                                                          |
| Incidents        +----------------------------------------------------------+
| History          | Feedback, validation, error or archive state              |
| Analytics        |                                                          |
| Administration   |                                                          |
+------------------+----------------------------------------------------------+
```

Desktop sidebar collapses; on small screens staff views use scrollable tables and drawers. Never hide mode or critical freshness badges. Keep details linked by run, trip execution, pattern and stop occurrence rather than ambiguous display names.

## 5. Core workflow A — planning, CP-SAT and service plan review

UC-02/03/04/05. Scheduling is the natural entry; optimization and simulation are linked subflows, not isolated dashboards.

### Screen A1 — Service plans list

Filter by operating period, status, network version; columns name, revision, period, fleet/blocks, validation summary, status, last editor. Open exact revision; create or duplicate draft; published versions read-only. Empty: explain prerequisite network/import. Do not make draft edits retroactive.

### Screen A2 — Service plan editor

Header: plan name, revision, network version, service calendar, status, editability. Tabs:

| Tab | Content and interactions |
|---|---|
| Demand & coverage | Demand source and provenance, pattern coverage, unmet demand by period; simulation metrics labelled synthetic |
| Frequencies | Pattern/direction + service interval rows, target/minimum headway, available buses, indicative cycle estimate; infeasible requirements shown |
| Timetable | Stop-occurrence rows, trip columns, scheduled arrival/departure, trip creation/editing; preserve GTFS service-day times beyond midnight |
| Vehicle blocks | Horizontal Gantt, rows = blocks, not necessarily assigned buses; activity type labels trip/recovery/reposition; assignment for service day; click opens details |
| Validation | Violations by severity and location, jump to affected trip/block, terminal/recovery constraints, coverage, feasibility |
| Review | Revision diff, approval history, evidence, review comments, authorized submission/publication |

Example flow: edit frequency target -> generate or edit timetable -> construct blocks -> assign vehicles -> validate -> optionally optimize or test -> submit exact revision. Do not imply automatic timetable generation is already implemented. Hard constraints remain mandatory. Distinguish warning vs blocking error; warn before discarding edits.

### Screen A3 — CP-SAT configuration and results

Choose baseline plan revision, problem family (fleet allocation, frequency, timetable, blocking), applicable scope, demand/travel-time inputs, maximum fleet, minimum coverage/headway, turnaround rules, locked work and objective/weights. Show explicit hard constraints in a non-editable summary. Review input provenance and supported variables before submit. Display job states queued/running/succeeded/failed/cancelled independently of solver status OPTIMAL/FEASIBLE/INFEASIBLE/UNKNOWN/MODEL_INVALID. Present best bound, runtime, objective and independent validation where available. Never interpret UNKNOWN as infeasible. A candidate opens a diff vs baseline and may become a new draft; no silent publication. General-purpose solver remains development work.

### Screen A4 — Scenario laboratory

Select base plan + hypothetical resource adjustments, demand profile, traffic disruption, seed(s), duration, policy, engine versions. Review input immutability. Supported configurations only; fixed dispatch default, other policies experimental; no real commands or intermediate holding. One-active-run proposal: show occupied engine and queue/reject explanation; no concurrency claim. Lifecycle progress, elapsed wall time and simulation time distinct. End state includes validation, archive completion and failure/cancellation reason. Compare compatible experiments only; show per-seed outcomes and method, baseline, resources and cost limitations. Do not mix offline screening and live SUMO as equivalent evidence.

### Screen A5 — Manager review

Read-only candidate vs original timetable, resource and coverage deltas, validation, evidence provenance, known risks, review history. Approval/rejection applies to exact revision, with reasons. Publication is distinct and permission-gated; changes create new versions. If additional vehicles are hypothetical, show unmet real resource confirmation. Approval never modifies current simulation or approves real vehicle control. Simulation may be optional; distinguish unavailable evidence from failed evidence.

## 6. Core workflow B — live control room and bunching

UC-06/07/08/09. Header shows operational simulation mode, clock, active plan/run, feed freshness, pause/running/ended status. Initial snapshot then incremental observations; reconnect resynchronizes current state. The public workspace cannot receive experimental data.

```text
+--------------------------------------------------------------------------------+
| Operational simulation · Run ID · Sim clock · Feed status                      |
| Pattern / vehicle search / status / alerts                                     |
+-------------------------------------------------------+------------------------+
| Map | Route ladder | Stringline                       | Selected vehicle       |
| Geographic roads, route geometry, stops, markers      | Trip and block         |
| or linear progress at ordered stop occurrences        | Speed / load / delay   |
| or time-space schedule/actual/predicted points         | Next stop / terminal   |
|                                                       | ETA provenance & age   |
+-------------------------------------------------------+------------------------+
| Alerts / incident list · Observed vs forecast evidence · action policy         |
+--------------------------------------------------------------------------------+
```

Map: actual geographic coordinates, selected line/pattern, vehicle markers, stops and optionally incidents. Use actual route polylines if available; don't mislabel stop-to-stop straight lines as road paths. Interpolate markers visually if desired; preserve actual sample time. Stale position displayed as last known or hidden with explanation. Never use no telemetry = stopped. Inspector: physical and run-specific IDs, current trip, next stop, last seen, speed, occupancy source, schedule deviation with reference stop, qualified ETA and source. Unavailable occupancy distinct from zero. Forecast shown only for model-supported targets.

Route ladder: one direction/pattern, ordered stop occurrences, relative progress (not geographic distance unless specified). Headway annotation references same stop/time semantics and compatible trips; no gap inferred from pixel spacing.

Stringline: time on horizontal axis; stop sequence or distance on vertical axis. Planned dashed, observed solid, predicted dotted points/segments only where valid; mark as-of time and future prediction boundary. Never draw invented full downstream trajectories from next-stop/terminal-only model. Filter trips, time window, sources and target stop. Use same common-stop headway definition and uncertainty as policy. Add accessible tabular view.

Bunching investigation: select alert -> inspect observed common-stop intervals or fresh comparable forecast -> compare target headway and uncertainty -> show source and coverage -> check regulation policy -> eligible experimental evaluation or continue monitoring -> archive decision. No claim that CP-SAT improves every observed bunching event. Disabled intermediate holding and real-world controls are explained, not offered as actions. Thresholds are provisional until validated.

Incident panel: alert vs incident distinction; acknowledge, investigate, notes, affected entities, resolve/close; optional public alert preview/publication with permission. Only supported simulated disruption commands executable in future. Command lifecycle and result recorded, never show success on submission alone.

## 7. Core workflow C — history and analytics

UC-11/12. History lists exact run, seed, configuration version, status, validation and archive health. Select -> reuse map, ladder and inspector with read-only replay clock, timeline and seek; jump to incident/stop event; missing history represented as gaps. Original observations immutable. No new prediction or command silently generated. Replay speed separate from operational pacing.

Analytics: overview -> pattern/period drill-down -> segment delays, headway, capacity, passenger outcomes, ETA accuracy and coverage. Provide denominators and time window; distinguish completion fraction from actual count, waiting censored at horizon, riding time definition and macro vs pooled average. Baseline vs candidate compare matched demand/seeds and equal or unequal resources explicitly. Actual 72D evidence: 52 -> 54 buses, 55 -> 57 trips, 27,599 -> 28,442 completed of 29,334 generated, +843 completions, mean waiting saving 250.1856s, total 225.6282s across three seeds. Extra buses require resources; real costs unknown. L139 p5/p6 remain unserved. No real-world ridership claim.

## 8. Public workspace

UC-10. Responsive search/home -> line detail -> pattern/direction -> ordered stops -> stop arrivals. Map optional secondary view; readable stop board primary. Display line/headsign/direction, absolute arrival and countdown only against correct operational demo clock, source label XGBoost/historical/scheduled/unavailable, freshness and occupancy availability. Display public alerts and favourites stored locally if anonymous scope confirmed. No staff notes, experimental sessions, commands, private identifiers or approval links. Always identify simulated service; if active demo expires, show schedules/availability rather than stale countdown. No multimodal journey routing in current scope.

## 9. Network, fleet and administration detail

Network: import staged feed -> standard validator report -> mapping and domain validation -> SUMO executability report -> publish network revision when permitted. Map, pattern and ordered stop editor; distinguish validated GTFS and executable SUMO. Explicit unsupported patterns and reason. Fleet: table with vehicle type/capacity/admin status/assignment; view operational state in separate field, history link, unavailable reason; hypothetical experimental buses kept separate. Administration: staff roles and permissions, deactivate, audit history, application health/model registry visibility (no arbitrary model training); role scope preview and server-side authorization. Changes that affect identity/access require explicit feedback and audit.

## 10. Reusable frontend design system (proposed)

App shell, context bar, role-aware nav, searchable table, filter chips, status label, source/freshness indicator, detail inspector, route map, route ladder, time-space chart, vehicle-block Gantt, timetable matrix, validation list, scenario comparison, timeline player, review history, public stop arrival card. Components consume display DTOs, not database objects. Use semantic HTML, keyboard focus, accessible labels, text alternatives to map/chart, reduced-motion support, no color-only encoding. Table rows and chart items cross-highlight only in the same context. Prefer a single chart library if feasible. Map provider/tiles, exact Angular version, typography, languages, contrast checks and responsiveness testing remain technical/design decisions.

## 11. UX acceptance checklist

| Use case | Review task |
|---|---|
| UC-01 | Planner can locate invalid feed and separate SUMO feasibility findings. |
| UC-02 | Locate conflicting vehicle work from validation and inspect exact plan revision. |
| UC-03 | Distinguish hard constraints, objective, solver result and candidate from approval. |
| UC-04 | Compare matched scenarios with provenance, resource differences and validity. |
| UC-05 | Review exact revision, know approval vs publication and permission. |
| UC-06 | Start supported operational service with correct context; know failure/queue state. |
| UC-07 | Find vehicle, inspect current state and distinguish stale telemetry/ETA. |
| UC-08 | Investigate observed versus predicted bunching at same stop; see restrictions. |
| UC-09 | Acknowledge/investigate incident and preview separate public alert. |
| UC-10 | Find stop and identify source of each arrival; simulation clearly marked. |
| UC-11 | Replay archived run and seek with no engine execution or data mutation. |
| UC-12 | Explain denominators, comparison method and limitations of performance metrics. |
| UC-13 | Distinguish permissions from navigation; forbidden operations rejected by backend. |

Review prototype for layout and task flow only. Actual acceptance tests require integrated application and validated data. The next phase is technical architecture: module interfaces, worker lifecycle, API/telemetry contracts, persistence schemas, dependency versions and integration tests. No existing UML or functional requirements are replaced by this UI draft.
