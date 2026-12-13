# CasaTransit — CasaBus-inspired product design brief

**Version:** 0.2 · 2026-12-06  
**Status:** Proposed visual direction for review; replaces the rejected visual direction of the v0.1 HTML prototype, not the underlying functional specification.  
**Target:** High-fidelity, interactive frontend prototype for a Moroccan urban bus operations and planning platform. Academic demonstration; not an official CasaBus product.

## 1. Design mandate and source of truth

Design an exceptionally usable professional transport operating workspace, not a generic dashboard or landing page. It must look deliberately designed for the people who schedule and supervise Casablanca's buses. The user should recognize both the Moroccan CasaBus visual identity and the practical sophistication of a mature CAD/AVL and planning platform.

The existing project documents remain authoritative for functionality:

- `transport-functional-specification-v0.2.md`: functional requirements and business rules.
- `transport-use-case-specification-v0.1.md`: UC-01 through UC-13.
- `transport-domain-model-v0.1.md`: logical entities, ownership and lifecycles.
- `transport-open-source-reference-v0.1.md`: libraries and reference implementations.
- `transport-ui-ux-specification-v0.1.md`: interaction rules, role entry points and workflow structure. Its earlier visual direction is superseded by this brief.

Do not expand the domain model to match a competitor's features. Preserve the Spring Boot modular monolith, Angular production frontend, Python SUMO/TraCI + XGBoost + OR-Tools CP-SAT companion, PostgreSQL business data and MongoDB observations/archives. The design exercise is frontend-only. A React prototype is acceptable if the generator defaults to React; it does not replace the planned Angular architecture. No new microservices, authentication provider, database, LLM assistant or live transport integration is required for this exercise.

## 2. Brand research: Casablanca, not a generic SaaS company

The official CasaBus site identifies the bus network as operated by Alsa. Its official fleet photography shows yellow bodywork, dark upper surfaces/windows and white markings. This is our visual anchor, not the blue-purple palette of the previous prototype. The colors below are proposed design tokens, not sampled or approved corporate brand specifications. Use an independent CasaTransit wordmark and a discreet `Prototype académique · Simulation` disclosure. Do not invent an official partnership, reproduce an unauthorized logo or confuse CasaBus with CasaBusway.

![Official CasaBus fleet reference: yellow and charcoal vehicle](https://www.casabus.ma/media/vtcbc1oi/scania750.jpg)

**Reference pages:** [CasaBus official site](https://www.casabus.ma/), [CasaBus official fleet imagery](https://www.casabus.ma/en/casabus-operated-by-alsa/), [CasaBus logo reference on Wikimedia](https://commons.wikimedia.org/wiki/File:Logo-casabus.png), [CasaBus timetable interface](https://www.casabus.ma/roulez-avec-nous/horaires-et-frequences/).

### 2.1 Visual concept: urban mobility control atlas

Use a warm-white drafting canvas, crisp graphite typography, thin architectural separators and saturated transit-yellow as a functional accent. The design should evoke a well-designed transport interchange sign and a contemporary GIS workbench, not a flashy fintech dashboard. A restrained charcoal navigation rail, route-number blocks, directional arrows, ordered-stop dots and schematic transit lines create local visual identity. Keep maps and complex timelines legible, not decorative. Light is the default for planning and office work; optional dark operations mode is secondary, after light is excellent. Do not introduce Moroccan decorative motifs merely to signal location.

### 2.2 Proposed light-theme tokens

| Token | Hex | Usage |
|---|---|---|
| Brand yellow | `#F5C400` | Primary actions, selected rail marker, limited emphasis |
| Brand yellow hover | `#E2B500` | Hover/pressed primary action |
| Brand pale | `#FFF6CD` | Selected items or highlights, not every panel |
| Ink | `#20252A` | Main text, brand contrast |
| Rail | `#20262B` | Navigation rail, optional dark shell |
| Canvas | `#F6F7F5` | Workspace background |
| Surface | `#FFFFFF` | Data and tool surfaces |
| Muted surface | `#EEF0ED` | Secondary controls, disabled backgrounds |
| Border | `#DDE1DE` | Grids, panel dividers |
| Muted text | `#626D71` | Secondary labels |
| Normal | `#14765A` | On time, valid, completed |
| Warning | `#A85A16` | Delayed, degraded, investigation needed |
| Critical | `#B52D3D` | Critical issue, failed, severe delay |
| Info | `#286395` | Informational and qualified prediction accents |
| Unknown | `#64748B` | Offline, unavailable, stale |

Use dark text on yellow (not white on yellow). Test all foreground/background pairs for WCAG AA; decorative route colors are not text colors. Yellow is brand, not a universal warning state; label warnings explicitly. A separate route palette can use L033 `#2872AB`, L082 `#17836F`, L139 `#8153A6` as illustrative assignments; these are not official route colors. For the same route always use the same color in all views, with an alternative status-color mode in live operations. In charts, encode scheduled/observed/predicted with line styles and legends as well as color. Baseline vs candidate comparisons use neutral gray vs teal/blue, not red vs green unless the meaning is truly negative/positive.

Optional dark theme: background `#171B1E`, surface `#22282C`, border `#394149`, text `#F0F2F0`, muted `#ABB4B7`, yellow `#F5C400`. Adapt contrast and chart colors, do not simply invert the map. Do not prioritize dark mode over working screens.

### 2.3 Typography, icons, layout and interaction

- One UI font, Inter or a comparable neutral sans-serif; Noto Sans Arabic for Arabic. Use available fallbacks, no decorative fonts. Use tabular numerals for timetable times, ETAs and KPIs. Main headings 24–28 px / 600–650; section headings 15–18 px / 600; body 13–14 px; data labels 12–13 px. Large 28–32 px numbers only when needed for decision-making. Avoid huge headlines, all-caps everywhere or microscopic labels.
- Use Lucide consistently: 18–20 px navigation/action icons, 16 px table icons, ~1.75–2 px stroke. Modern outline iconography, no emoji, no random colored icon containers. Use bus-front, route, map, radio-tower, calendar-days, gantt-chart-square (or chart-gantt), workflow, flask-conical, triangle-alert, history, chart-no-axes-combined, settings, shield-check, layers, locate-fixed, search, chevron-down, panel-right, play, pause, square, clock, circle-help, filter, arrow-up-right. Verify the chosen package's actual icon names; give icon-only buttons accessible names/tooltips. Direction-aware navigation arrows must mirror in RTL. See [Lucide icon catalogue](https://lucide.dev/icons) and [Angular guide](https://lucide.dev/guide/angular).
- Desktop design target 1440×900, with usable 1280×720 layout and support for wider control-room displays. Rail 64 px collapsed / 216–232 px expanded, top bar 52–56 px, toolbars 40–48 px, table rows 36–44 px. Use an 8 px spacing grid with 4 px substeps. Gaps 12–20 px where relevant. Panel rounding 6–8 px, button rounding 6 px, thin borders; shadows only for floating menus or overlays. No excessive border-radius or nested cards.
- Use native browser scrolling, sticky table headers, sticky labels on timelines, resizable split panes, collapsible inspectors and clear keyboard focus. Preserve scroll, filters and selections when navigating within a workspace. A rail can collapse but critical context must stay visible. At narrow staff widths use drawers/scroll regions, not squeezed dashboards; public mobile targets 360–430 px with 44 px touch controls.
- Motion: ~120–180 ms contextual transitions, no gratuitous animation. Marker interpolation only between known observations; do not extrapolate missing live positions or misrepresent time. Respect reduced-motion preferences. Use skeletons matched to the actual layout, explicit empty/error/stale states and concise inline validation.

## 3. Anti-AI-slop rules (non-negotiable)

Reject the following: a generic sidebar + four equal KPI cards + two generic charts on every page; oversized rounded rectangles, bento grids without purpose, purple/blue gradients, glassmorphism, glowing borders, neon backgrounds, decorative blobs, giant headings, fake AI sparkles, marketing copy, stock photography in control screens, huge unused gutters, repeated filler cards, random pie charts, fake maps with criss-cross SVG streets, fake AI chatbot buttons, arbitrary lorem ipsum, emoji icons, and indiscriminate pill badges.

Every page must have one clear working surface appropriate to its task: geographic canvas, timetable grid, vehicle-block timeline, incident queue, historical playback or analytical chart. Use a small number of genuinely useful metrics close to the task. No card merely to fill space. Product-specific labels and data relationships must drive layout. Use consistent UI primitives without making every page look the same. Do not clone another vendor's branding or screenshot: derive patterns, not pixels. Build actual components, not screenshots of UI. No nonfunctional controls masquerading as features. Do not add artificial 3D, animation, excessive shadows or pseudo-technical decorative visualizations.

## 4. Shared shell and information architecture

Staff shell: collapsible graphite rail, modest CasaTransit wordmark, group labels `Exploitation`, `Planification`, `Analyse`, `Administration`; compact white workspace. Top bar: breadcrumb, service day/selected context, connection state, explicit simulation clock, user/role menu. Keep active run and data source visible on every run-specific view. Include quick route/vehicle search where useful. Simulation speed and run controls belong to operational/simulation views, not the global top bar. Alerts and notification counts must be grounded in fixtures, never random.

| Nav group | Page label (French) | Actor / use case |
|---|---|---|
| Exploitation | Vue d'ensemble | Dispatcher/manager, UC-07/12 |
| Exploitation | Poste de contrôle | Dispatcher, UC-06/07/08 |
| Exploitation | Incidents | Dispatcher, UC-09 |
| Planification | Réseau | Planner, UC-01 |
| Planification | Parc véhicules | Planner, UC-02 |
| Planification | Plans de service | Planner/manager, UC-02/05 |
| Planification | Optimisation | Planner/manager, UC-03/05/08 |
| Planification | Laboratoire de simulation | Planner, UC-04/06 |
| Analyse | Historique et replay | Staff, UC-11 |
| Analyse | Performances | Manager/planner, UC-12 |
| Administration | Administration | Admin, UC-13 |

Public workspace separate, responsive: Accueil, Carte, Lignes, Départs, Alertes, Favoris (UC-10). Use French staff copy and French/Arabic public copy as proposed defaults, with a demo language switch. Prototype role selector must be clearly labelled a preview; it is not actual authentication. In production, role permissions are enforced by backend, not UI visibility. Role landing: dispatcher -> control, planner -> plans, manager -> overview/performance, admin -> administration. Driver role remains deferred.

## 5. Page-by-page visual specification and references

The URLs and Markdown images below are research references, not assets to embed in the finished application. External images may move or fail due to hosting; open the associated source pages or capture screenshots for the design generator if needed. Images are for design study only. Some products expose public help and marketing screenshots, not their full private interface. All layouts are our proposals, not assertions about private CasaBus software.

### 5.1 Overview / Vue d'ensemble — operational briefing

**Reference:** [Swiftly Proactive Operations](https://www.goswift.ly/proactive-operations), [Swiftly operations teams](https://www.goswift.ly/solution-operations), [MBTA Skate](https://tid.mbta.com/case-study-skate/).

![Swiftly operational map with real-time status summary](https://swiftly.zendesk.com/hc/article_attachments/42640775910797)

Design a shift briefing: header with service day and mode; compact single-row figures (active vehicles, executed/scheduled trips, service irregularities, fresh telemetry coverage); main route health table with line color, completion, delay/headway and issues; adjacent prioritized incident queue; narrow lower reliability trend chart and recent operational activity. No invented KPIs. Archived-only overview when no run active; don't show historical buses as live. Select a route to enter control with its filters; select alert to open investigation. Manager sees aggregate performance and pending plan reviews. No oversized welcome message or decorative graph.

### 5.2 Poste de contrôle — flagship live operational workspace

**References:** [Swiftly Live Map](https://swiftly.zendesk.com/hc/en-us/articles/360019100791-Live-Map-View), [Swiftly operations](https://www.goswift.ly/solution-operations), [MBTA Skate source and recording](https://github.com/mbta/skate), [IVU fleet management](https://www.ivu.com/en/solutions/fleet-management), [DoveBus](https://github.com/Kin39/DoveBus).

![Swiftly route ladder reference](https://uploads-ssl.webflow.com/5eb0ffaab3c195381d58daec/5ecda1244cd837fe8cdc7948_live-operations2ui-dark.png)

Full-height canvas, not a map in a small card. Left 240 px collapsible route/vehicle explorer, center flexible real geographic map, right ~320 px contextual inspector. Bottom ~220–260 px resizable analytical drawer with ladder/stringline/stop events tabs. Header controls run selector, service clock, data freshness, route filter, status filter and map layer legend. Map controls zoom, fit route, follow bus, layers and stop labels. Route and direction selectors preserve selected pattern. Vehicle markers show ID/direction and current status, selected vehicle clearly stands out; avoid clutter at broad zoom. Real MapLibre map of Casablanca, not hand-drawn random streets. Use an approved basemap source with attribution; if actual route geometries are unavailable, use explicitly demo GeoJSON layers or a clearly labelled route schematic separate from the geographic map. Never call a fabricated route real.

Inspector: selected vehicle/trip execution, pattern, last observation and age, speed, occupancy/capacity, scheduled vs actual deviation, next stop, next-stop and terminal ETA with source and freshness, route progress, recent alerts, permitted actions. No live commands for physical vehicles. Incident details open in inspector. Selection synchronizes route explorer, map, ladder, stringline and inspector.

Ladder: actual relative route progress, stop names/sequence, travel direction, ordered bus markers; measured time gap at a common reference stop shown separately from distance between markers. No headway derived from pixel spacing. Stringline: time on x, stop sequence or along-route distance on y (explicit axis); scheduled dashed, observed solid, valid future estimate dotted with as-of boundary. Show arrival/departure dwell when data supports it. A separate chart may show headway history vs target. Never extend two-point ETA to all remaining stops without a qualified method. Missing forecast = unavailable, not 0. Show observed and forecast alerts as distinct evidence types. If XGBoost fails the rest of control still works. Use 1× paced demonstration or historical playback, explicitly labelled; fixed dispatch default, intermediate holding disabled, no real commands.

### 5.3 Réseau — network studio

**References:** [Remix Route Drawing 2.0](https://ridewithvia.com/remix-route-drawing), [Remix GTFS editing](https://ridewithvia.com/resources/3-ways-remix-makes-gtfs-simple), [GTFS Express](https://gtfsexpress.com), [IBI Data Tools](https://github.com/ibi-group/datatools-ui).

![Remix route drawing with stop list](https://39563058.fs1.hubspotusercontent-na1.net/hubfs/39563058/Imported_Blog_Media/Screen-Shot-2022-12-07-at-12_51_10-PM-1.png)

Map-first editor: left searchable line tree with pattern/direction children and network version, middle geographic canvas with stop labels and colored route geometries, right stop/route inspector with ordered stop list and coordinates, draft changes and validation panel. Route search, fit selection, toggle layers, select stop, add/reorder in demo draft. GTFS import stepper: upload/select file, standard validation report, simulation feasibility report, review changes, save new version. Warnings link to affected record. GTFS validity is not SUMO feasibility. Show L139_dir0_p5 and L139_dir1_p6 as unserved/unsupported in the archived pilot, not invalid by default. Snap-to-road, demand heatmaps, isochrones and real route geometry editing require additional integration; only mock if explicitly marked, otherwise keep as deferred. Do not publish arbitrary draft route changes.

### 5.4 Parc véhicules — fleet inventory

**References:** [Samsara dashboard help](https://kb.samsara.com/hc/en-us/articles/4410663027981-Access-the-Samsara-Dashboard) (direct page could not be opened during this review; screenshot located through image search), [IVU fleet management](https://www.ivu.com/en/solutions/fleet-management).

![Asset list, filters and map reference](https://kb.samsara.com/hc/article_attachments/34589951774221)

Compact inventory table (ID, type, capacity, administrative availability, assigned block, current trip, operational state and last observation), sticky search and filters, selected-vehicle drawer with identity and service history, optional small map when active. Distinguish available/maintenance/out of service from running/terminal/offline. Hypothetical vehicles in experiments never modify real fleet inventory. Do not add fuel, payroll, battery charging or driver management. Bulk changes only with confirmation and appropriate permission. Useful empty state when no assignments.

### 5.5 Plans de service — timetable and graphicage studio

**References:** [Actual Remix scheduling redesign case study](https://www.adamfishercox.com/portfolio/via-remix-scheduling-redesign/), [Optibus scheduling](https://optibus.com/product/scheduling/), [Optibus Gantt example](https://blog.optibus.com/transportation/public-transit-suffering-from-a-driver-shortage-apply-some-scheduling-magic).

![Optibus vehicle-duty timeline visual reference](https://blog.optibus.com/hubfs/Imported_Blog_Media/after_optimization_with_global_constraint_1-1.png)

Start with plans list: name, revision, calendar/period, network version, required fleet, validation, state, last update. Editor is a workbench with tabs `Demande & couverture`, `Fréquences`, `Horaires`, `Graphicage`, `Validation`, `Approbation`. Header shows draft status and exact revision; actions save draft, validate, optimize, evaluate, submit when allowed. No permanent map taking space from grid. Use direction/pattern filter, service day, horizon and frequency periods. Timetable grid rows stop occurrences, columns trips, sticky stop names/time headers, tabular time values, keyboard editing and inline errors. Actual departure and dwell/arrival remain separate; allow service-day times beyond midnight.

Graphicage timeline: time axis across width, one row per block (not automatically vehicle), colored trip bars labelled route/direction and trip ID, distinct recovery and reposition activities, actual duration proportional to time, zoom, sticky row headers, unassigned trips tray, block detail inspector, validation conflicts with reason. Assign physical vehicles separately for selected service day. Do not promise valid drag-drop optimization; prototype edits should run local overlap/time checks and clearly identify incomplete validation. Review screen summarizes exact revision, feasibility, scenario evidence and approval/publication authority. Published revisions are read-only. Rejection returns to draft; publishing new revision does not mutate running sessions. A mathematical solution does not authorize publication.

### 5.6 Optimisation — CP-SAT workspace

**References:** [Optibus scheduling](https://optibus.com/product/scheduling/), [OR-Tools CP-SAT](https://developers.google.com/optimization/cp/cp_solver).

Use a two-column configuration-and-evidence workspace, with tabs `Problème`, `Contraintes`, `Objectifs`, `Exécution`, `Candidats`. Left configure exact plan revision, scope, demand/running-time inputs, fleet limit, minimum service and turnaround; hard constraints locked where mandatory, soft goals explicitly prioritized or weighted only with defined scale. Right context/summary and validation. Results view prioritizes candidate table, solver status, objective, bound/gap if available, runtime, changes and independent validation. Explicit statuses OPTIMAL, FEASIBLE, INFEASIBLE, UNKNOWN, MODEL_INVALID; no fake solution when infeasible. Baseline vs candidate timetable/blocks, review evidence, optionally evaluate with SUMO, create new draft. Keep historical 72D evidence separate from new solver output; it was fleet expansion, not a general CP-SAT optimum. Local prototype job state machine and fixture outcomes only, labelled `Démonstration — solveur non connecté`. No hallucinated operating cost or immediate measured benefits on slider movement. Show theoretical fleet requirement or clearly labelled modeled proxy if inputs permit.

### 5.7 Laboratoire de simulation — scenario comparison

**References:** [Conveyal scenario editing](https://docs.conveyal.com/edit-scenario), [Conveyal example](https://docs.conveyal.com/edit-scenario/example), [Conveyal Analysis UI source](https://github.com/conveyal/analysis-ui), [Québec RTC simulation case study](https://www.anylogic.com/resources/case-studies/high-frequency-bus-route-optimization-to-avoid-bus-bunching/).

Three coherent views: scenario library and configuration (version, fleet, demand, road disruption, seed, duration, policy); run monitoring (lifecycle, clock, progress, pause/resume/cancel preview, validation status); results comparison (matched baseline/candidate, seed consistency, metrics table, route/stop differences, report/evidence). Use side-by-side maps only if geography is relevant and available. Research evidence section distinguishes offline screening (72C) vs live SUMO validation (72D). Show failures/cancelled separately, missing artifacts not silently passed. Experiments isolated from public/live operations. Initial one-active-run limit provisional. Fixed dispatch default, no_eta and predictive experimental, no intermediate holding. For mock execution no actual SUMO, no live network call, no made-up validation evidence. Managers review results; planners configure experiments.

### 5.8 Incidents — investigation inbox

**Reference:** [Swiftly Service Adjustments](https://www.goswift.ly/blog/introducing-service-adjustments), [IVU fleet](https://www.ivu.com/en/solutions/fleet-management).

Issue inbox with severity, type, line/affected services, observed or forecast evidence, detection time, owner, state. Select issue to show chronological timeline, affected trips, context map/ladder, investigation notes, acknowledge/resolve/close actions, evidence freshness. Separate `Note interne` from `Message voyageurs`; publication preview and confirmation. Keep unsupported actions visibly disabled and explain policy. Do not claim real detour control, stop skipping or driving instructions. Alerts can be linked to incidents; don't make every alert an incident automatically.

### 5.9 Historique et replay — historical workspace

**References:** [Swiftly GPS Playback](https://swiftly.zendesk.com/hc/en-us/articles/360018793432-GPS-Playback) (image search verified screenshot; direct article unavailable in this review), [Swiftly playback case study](https://www.goswift.ly/blog/combining-anecdotes-with-data-for-a-complete-picture-of-transit-operations).

![GPS playback map with scrubber](https://swiftly.zendesk.com/hc/article_attachments/44635347370509)

Run library: date, scenario, seed, archived/validation status, duration, completeness, model and plan version. Selecting opens same map and inspector components as live control, in read-only historical context. Full-width bottom timeline with play/pause, seek, speed, elapsed service time, event markers for alerts/stop/decisions if available; filter by vehicle/pattern. Seeking reconstructs state from observations at or before selected clock; never show future positions or predictions. At end show final state, not continuing fake movement. Archived runs cannot be edited or issue commands. Replay uses archive, not another SUMO execution. Show gaps and stale observations.

### 5.10 Performances — analytical workbench

**References:** [Swiftly Run-Times Analysis](https://swiftly.zendesk.com/hc/en-us/articles/360044908152-Run-Times-Analysis-View), [Swiftly performance insights](https://www.goswift.ly/performance-insights), [MBTA LAMP](https://performancedata.mbta.com/), [GTFS-to-Chart stringline example](https://github.com/BlinkTagInc/gtfs-to-chart), [VTA bottleneck analysis](https://github.com/vta/fastest-bus-analysis-in-the-west).

![Runtime breakdown reference](https://cdn.prod.website-files.com/5eb0ffaab3c195381d58daec/5ecd9045119dba85f5c1994b_run-times-screenshot.png)

![Headway reliability reference](https://cdn.prod.website-files.com/5eb0ffaab3c195381d58daec/5ecda0aa82ea94bc54c2e9a7_headways-dark.png)

![Schedule stringline reference from GTFS-to-Chart](https://user-images.githubusercontent.com/96217/87837133-6753cd80-c847-11ea-9df6-5807dbec9b20.png)

Persistent run/baseline/date/line/pattern filters. Tabs `Régularité`, `Ponctualité`, `Temps de parcours`, `Capacité & demande`, `Prédictions`, `Comparaisons`. Use transportation-specific charts: headway distribution and stacked bunch/gap/expected bars with threshold definition, time-space diagrams, schedule deviation heatmap, stop-to-stop running/dwell time, occupancy by stop/time, unmet demand ranked by pattern, waiting/riding distributions, ETA MAE with prediction coverage and source comparison. Separate missing data from zero. Show sample count, denominator, units, provenance, horizon and metric definitions. No generic pie charts or randomly generated trend lines. Click row/bar to drill to same pattern/trip/stop in appropriate workspace. If live passenger counts are not available, do not compute real-world waiting metrics from GPS alone. GTFS-to-Chart is primarily schedule-based, not a live prediction engine; implement equivalent views using qualified application observations.

### 5.11 Administration — settings workbench

**Reference:** [Linear members and roles](https://linear.app/docs/members-roles).

Quiet settings navigation on left: accounts, roles/permissions, model registry, import/engine status, system health, audit history. Main compact searchable tables and row action menus, descriptive settings, confirmation for destructive actions, empty/error/access-denied states. Model versions and validation status separate from UI settings. No invented authentication or live health claims. Demo role preview does not enforce production authorization. Do not add billing, subscription or CRM screens.

### 5.12 Public passenger workspace — mobile first

**References:** [CasaBus official public service](https://www.casabus.ma/), [CasaBus schedules](https://www.casabus.ma/roulez-avec-nous/horaires-et-frequences/), [Transit nearby departures](https://help.transitapp.com/article/93-how-to-use-transit), [Transit departures and source distinctions](https://help.transitapp.com/article/445-how-to-track-departures-on-your-transit-line), [DoveBus](https://dovebus.it).

![Transit mobile departure-board hierarchy reference](https://d33v4339jhl8k0.cloudfront.net/docs/assets/58e5529add8c8e5c5731278e/images/6914fb3561fb08148712817d/file-Tml9meoqRT.png)

Design a distinct consumer experience: yellow/graphite header, simple search `Rechercher un arrêt ou une ligne`, nearby list (use demo location or manually selected stop), large readable departure times, route-number blocks, direction/destination, map with bottom sheet and route stop sequence, alert messages, favourites saved locally, French/Arabic RTL toggle. Bottom navigation 4–5 destinations (combine arrivals/lines where helpful). Predicted, historical, scheduled, unavailable and stale labels must remain understandable. Clearly label `Service simulé — données de démonstration` on every public screen. No experimental run leaks into public view. No claims of actual Casabus departures. Full A-to-B transfers, payment, tickets, push notifications and driver app are deferred. Don't copy consumer reference colors; apply the CasaBus-inspired identity.

## 6. Interaction contract and mock-data boundaries

Use one deterministic, typed fixture store, not independent random numbers in each component. Model separate `ServicePlanVersion`, `Trip`, `VehicleBlock`, `Assignment`, `SimulationRun`, `TripExecution`, `VehicleObservation`, `VehicleState`, `EtaEstimate`, `Alert`, `Incident`, `OptimizationJob`. Identity/selection by run + trip execution + pattern/stop occurrence; preserve timestamps, source and version. Prototype-only state stored locally if needed. Map, chart and table views must agree on same selected records. Reset demo button must restore baseline. No production API keys, credentials, external writes or Gemini API calls. UI does not directly control SUMO or call a fabricated backend. Make API adapter boundary clear for later Angular work.

**Verified archived research fixture (72D):** 3 matched validation seeds 52011, 52012, 52013; three-hour horizon 10800 s each; 29,334 generated passengers across all three. Original fleet 52 vehicles/55 scheduled trips per run vs expanded 54/57. Completed journeys 27,599 vs 28,442; unfinished 1,735 vs 892; completion 94.08% vs 96.96% (rounded); +843 completions, -48.59% unfinished, mean accrued waiting-time savings 250.19 s (~4.17 min), mean total accrued passenger-time savings 225.63 s (~3.76 min). Averages are macro averages across seeds. Pattern L139_dir1_p7: 5,648 generated, unfinished 972 -> 129. Two added dedicated buses; this is not an equal-resource dispatch comparison or proof of real-world improvement. Offline 72C screening and live 72D validation are separate. Do not mix counts across single-run and three-seed aggregate views. Existing predictive-dispatch ablation did not demonstrate consistent substantial benefit; intermediate holding disabled. XGBoost predicts next-stop and terminal only; no general downstream ETA coverage claim. 73A/B validated model serving and simulation telemetry, not the production Java backend. 73C not confirmed complete at this point.

For live-looking UI demonstration create a separate, explicitly synthetic small fixture set (e.g. 8–12 vehicles across L033/L082/L139, fictional stop labels if actual ones absent). A mock clock can advance along deterministic recorded paths; filters, selection, pause/play, seek, alerts and metric calculations must work on these fixtures. Do not derive fictitious real network service claims. Actual geographic basemap may be real while overlays are demo. Source labels: `Observé (simulation)`, `Prévu (XGBoost)`, `Estimation historique`, `Horaire`, `Indisponible`; prediction examples remain simulated fixtures, not model output. Missing/expired ETA not counted as on-time. No future leakage in playback. No invented actual incident, passenger or operational cost data.

## 7. Technical design recommendations for prototype and later Angular port

- Prefer Angular if the build environment supports it; otherwise React/TypeScript preview is allowed, reusable typed interfaces and component boundaries are mandatory. Do not change production decision. Use Tailwind or scoped CSS plus CSS custom properties, headless accessible primitives; avoid default theme aesthetics. Use Lucide's framework-specific package; verify imports.
- MapLibre GL JS with a legitimate demo/approved style source; observe basemap attribution and usage terms. MapLibre renders maps, it does not itself supply route geometry or commercial tiles. Avoid paid services/API keys in design prototype; if maps fail, show an explicit error and switch to a clearly marked schematic rather than fake streets. Use real Casablanca map extent (approximate center 33.5731, -7.5898); don't imply exact route alignments without supplied data.
- D3 or ECharts for time-space/analytics; a purpose-built timeline component for graphicage with sticky labels and proper time scales. Use semantic HTML, accessible tables, keyboard navigation, screen-reader labels and text status indicators. Responsive charts; avoid chart redraw on every unrelated change.
- Organize by feature: `shell`, `design-system`, `network`, `fleet`, `scheduling`, `optimization`, `operations`, `simulation`, `incidents`, `replay`, `analytics`, `admin`, `public`, `mock-data`, `contracts`. Do not build everything in one enormous file. Centralized theme, reusable map/route ladder/vehicle inspector, reusable data table and filter components, immutable fixture inputs and derived selectors.
- All buttons should perform a meaningful mock interaction or be explicitly disabled with reason. Use working role-preview navigation, editable draft fields, valid filtering/sorting, local validation, deterministic scenario results, and real error/empty/loading states. Avoid placeholder toasts claiming production actions. Do not build a Gemini chat widget, generate imagery with AI inside the app or create a real backend.

## 8. Design review and delivery order

First visual milestone: finish Poste de contrôle, Plans de service/Graphicage, and Réseau to high fidelity before spreading styles across the other modules. Then apply the design system to optimization/simulation, analytics/history/incidents, fleet/admin, and public. For an all-pages prototype, build coherent navigation and complete representative flows rather than half-finished placeholder views. Review screenshots at 1440×900, 1280×720 and public 390×844, plus Arabic RTL. Inspect visual balance, density, labels and keyboard access. Fix clipping, chart axes, selection synchronization, actual map loading, missing states and contrast before declaring it complete.

### Acceptance checklist

- [ ] Brand reads as CasaBus-inspired yellow/graphite/white, independent academic product.
- [ ] No generic AI dashboard aesthetic; no gradients, decorative cards, random icons or fake maps.
- [ ] Each page has a distinctive primary work surface appropriate to its use case.
- [ ] Navigation across all 11 staff areas and public workspace works; no dead links.
- [ ] Selected vehicle/route synchronizes map, ladder, stringline and details.
- [ ] Timetable and block timeline are readable and time-correct; draft edit/conflict preview works.
- [ ] CP-SAT configuration and solver-state preview clearly labelled mock; results and simulation evidence separate.
- [ ] Simulation run preview, baseline/candidate comparison and historical scrubber work locally.
- [ ] Archive metrics are exact and separate from synthetic current-state fixtures.
- [ ] Source, mode, freshness, unavailable estimates and policy restrictions always visible.
- [ ] Public interface mobile and Arabic RTL usable; no private staff data leaks.
- [ ] No fake real-world operations, unapproved actions or claims of official affiliation.
- [ ] Layout remains legible with no horizontal page overflow (intentional data-grid/timeline scrolling is allowed).
- [ ] Visual screenshots reviewed; keyboard focus, contrast and map attribution checked.

## 9. Reference index and practical handoff

Primary brand: [CasaBus](https://www.casabus.ma/). Professional workflow examples: [Remix](https://ridewithvia.com/products/remix), [Remix scheduling case study](https://www.adamfishercox.com/portfolio/via-remix-scheduling-redesign/), [Optibus](https://optibus.com/product/scheduling/), [Swiftly](https://www.goswift.ly/solution-operations), [MBTA Skate](https://tid.mbta.com/case-study-skate/), [IVU](https://www.ivu.com/en/solutions/fleet-management), [Conveyal](https://docs.conveyal.com/edit-scenario), [MBTA LAMP](https://performancedata.mbta.com/), [Transit](https://help.transitapp.com/article/93-how-to-use-transit), [Linear](https://linear.app/docs/members-roles). Implementation: [MapLibre](https://maplibre.org/maplibre-gl-js/docs/), [Lucide](https://lucide.dev/icons), [D3](https://d3js.org/), [ECharts](https://echarts.apache.org/), [Google AI Studio Build documentation](https://ai.google.dev/gemini-api/docs/aistudio-build-mode).

Companion prompt: `casatransit-google-ai-studio-prompt.md`. Attach this design brief if the build interface supports attachments; otherwise paste the prompt and relevant sections, with actual screenshot references if possible. URLs in a prompt do not guarantee the builder can access them. Use images as inspiration, not as an app background or exact clone. This is a proposed design brief, not an official CasaBus brand manual, implemented software, or verified accessibility audit. The previous HTML prototype is rejected as a visual baseline. No change to functional requirements, use cases or UML is made by this document.
