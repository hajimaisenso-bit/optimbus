# Google AI Studio — CasaTransit frontend generation prompt

Copy everything below **START PROMPT** into Google AI Studio Build mode. If possible, attach `casatransit-ui-art-direction-v0.2.md` and selected screenshots from its reference links. The prompt is designed to work without the other project files, but those files provide additional detail. If generation is limited, prioritize the three flagship screens and keep the remaining screens accessible; iterate using the refinement prompts at the end of this file.

---

## START PROMPT

Act as a senior product designer specializing in public transport CAD/AVL, GIS and complex scheduling applications, and a senior frontend engineer. Build a high-fidelity, navigable, genuinely interactive web application prototype called **CasaTransit**, an independent academic intelligent bus operations, planning and decision-support platform inspired by CasaBus, the public bus network operated by Alsa in Casablanca, Morocco.

This is NOT a marketing site, UI portfolio page, generic SaaS admin dashboard or screenshot-only mockup. Deliver an actual responsive interface with reusable components and coherent deterministic local data. The goal is to evaluate the quality of the design and workflows before building our real application.

### 1. Architecture and scope

Our planned production system is Angular + Spring Boot modular monolith + Python companion (SUMO/TraCI, XGBoost, OR-Tools CP-SAT) + PostgreSQL (business data) + MongoDB (telemetry and archives). Do not replace that architecture. Generate a frontend-only prototype, preferably Angular/TypeScript if supported; if this environment defaults to React, use React/TypeScript for the design prototype only. Use local typed fixtures and a mock adapter layer so the UI can later be ported to Angular. Do not create unnecessary backend services, cloud databases, external writes, authentication integrations, AI chat or Gemini API calls. No secrets, paid API keys or real vehicle commands.

The app must distinguish planned service, observed simulated operations, predicted service, candidate plans and evaluated historical evidence. Staff roles: administrator, planner, dispatcher, operations manager. Public passengers use a separate mobile-first experience. A role preview switch is not real authentication. Driver app, payment, full journey routing/transfers, payroll and maintenance systems are outside scope. Use French for staff and French/Arabic RTL for public, with a working public language switch. The app must clearly say `Prototype académique · Simulation`; it is not official CasaBus software and has no actual operational authority.

### 2. Art direction — CasaBus identity, contemporary transit workbench

Study CasaBus yellow, black/graphite and white fleet branding:
- https://www.casabus.ma/
- https://www.casabus.ma/en/casabus-operated-by-alsa/
- https://www.casabus.ma/media/vtcbc1oi/scania750.jpg

Create an independent CasaTransit wordmark; do not copy an official logo or imply endorsement. Use a warm, clean, light drafting canvas and restrained charcoal rail. The overall feeling is a mature urban mobility control atlas with the information density and detail of professional transport software, and the visual craft of Linear and Figma. Not a generic blue AI dashboard. Yellow is used intentionally, not as a page-wide fill.

Proposed tokens (not an official brand guide): primary yellow #F5C400; hover #E2B500; selected tint #FFF6CD; ink #20252A; rail #20262B; canvas #F6F7F5; white surface #FFFFFF; muted surface #EEF0ED; border #DDE1DE; secondary text #626D71. Semantic normal #14765A, warning #A85A16, critical #B52D3D, info #286395, unknown #64748B. Use dark text on yellow, sufficient contrast and text/icon labels alongside status colors. Use distinct consistent route colors: illustrative L033 blue #2872AB, L082 teal #17836F, L139 plum #8153A6; do not confuse route colors with status colors. Light theme first; dark mode optional only after quality is achieved.

Use Inter or similar modern sans-serif, Noto Sans Arabic for Arabic, tabular numbers, 13–14px body, 12–13px data labels, 24–28px page headings, medium font weights. Use 8px spacing system, restrained 6–8px rounding, thin borders, compact 36–44px table rows, realistic controls. Lucide outline icons consistently, 18–20px navigation, 16px table actions, 1.75–2px stroke, accessible labels and tooltips. Use domain-specific icons: bus-front, route, map, radio-tower, calendar-days, chart-gantt, workflow, flask-conical, triangle-alert, history, chart-no-axes-combined, shield-check, settings, layers, search, play/pause, locate-fixed. Verify imports.

**STRICT ANTI-SLOP RULES:** No generic four KPI cards repeated on every page, meaningless bento layout, purple gradients, glassmorphism, neon, glowing cards, floating blobs, oversized pill badges, oversized rounded panels, decorative colored icon backgrounds, emojis, huge welcome headlines, marketing filler, stock photos in control screens, random pie charts, fake map streets drawn as criss-cross SVGs, fake AI sparkles, filler charts or dead buttons. Do not copy reference screenshots literally, embed them as UI or render the whole screen as an image. Every page needs a distinct functional work surface. Make the layout feel hand-designed and domain-specific; density, whitespace and hierarchy must support the task.

### 3. Real design references (use patterns, not branding)

If available, inspect the attached design brief and screenshots. If links cannot be accessed, follow the written visual requirements.
- Remix map editing: https://ridewithvia.com/remix-route-drawing ; https://39563058.fs1.hubspotusercontent-na1.net/hubfs/39563058/Imported_Blog_Media/Screen-Shot-2022-12-07-at-12_51_10-PM-1.png
- Remix timetable design case study: https://www.adamfishercox.com/portfolio/via-remix-scheduling-redesign/
- Optibus scheduling: https://optibus.com/product/scheduling/ ; https://blog.optibus.com/hubfs/Imported_Blog_Media/after_optimization_with_global_constraint_1-1.png
- Swiftly live control: https://swiftly.zendesk.com/hc/en-us/articles/360019100791-Live-Map-View ; https://swiftly.zendesk.com/hc/article_attachments/42640775910797
- Swiftly route ladder: https://www.goswift.ly/solution-operations ; https://uploads-ssl.webflow.com/5eb0ffaab3c195381d58daec/5ecda1244cd837fe8cdc7948_live-operations2ui-dark.png
- MBTA Skate: https://tid.mbta.com/case-study-skate/ ; https://github.com/mbta/skate
- Stringline: https://github.com/BlinkTagInc/gtfs-to-chart
- Swiftly runtime analytics: https://www.goswift.ly/performance-insights ; https://cdn.prod.website-files.com/5eb0ffaab3c195381d58daec/5ecd9045119dba85f5c1994b_run-times-screenshot.png
- Replay: https://swiftly.zendesk.com/hc/article_attachments/44635347370509
- Scenario comparison: https://docs.conveyal.com/edit-scenario
- Incidents: https://www.goswift.ly/blog/introducing-service-adjustments
- Fleet: https://kb.samsara.com/hc/article_attachments/34589951774221
- Administration: https://linear.app/docs/members-roles
- Passenger UI: https://help.transitapp.com/article/93-how-to-use-transit ; https://www.casabus.ma/

### 4. Staff shell

Desktop-first at 1440×900, also usable at 1280×720 and wider. Collapsible graphite rail (64px/220px), compact 54px top bar, contextual toolbars, fluid workspace. Group navigation: Exploitation (Vue d'ensemble, Poste de contrôle, Incidents), Planification (Réseau, Parc véhicules, Plans de service, Optimisation, Laboratoire de simulation), Analyse (Historique et replay, Performances), Administration. Every run-specific page shows service day, run ID or label, simulation clock and freshness. Provide breadcrumbs, role preview menu, public workspace link and working context filters. No permanent map on non-spatial pages. Use resizable panels, sticky headers and compact rows. Keep a consistent shell but individual page layouts.

### 5. Build the flagship screens first

**Poste de contrôle:** the default flagship screen. Full-height real map of Casablanca centered approx. 33.5731,-7.5898. MapLibre GL JS with a permitted demo/approved basemap style and attribution, no paid keys. Left 240px collapsible searchable route/vehicle explorer, large center map, right ~320px vehicle/incident inspector, resizable lower analytical drawer with route ladder/stringline/stop events tabs. Route layers and moving markers from deterministic demo observations, selected marker distinct. Filters for L033/L082/L139, pattern, status, map layers, fit route, zoom, follow bus, simulation play/pause. If actual route data is absent, clearly label demo overlays; if map fails show explicit error and a separate schematic, never fabricate geographic streets. Inspector displays vehicle/trip ID, direction, next stop, speed, occupancy, last observation age, schedule deviation, next-stop and terminal ETA, source and alert history. Synchronize selection across map, list, ladder and charts. Ladder represents route progress; show measured headway separately at common stop, not inferred from marker distance. Stringline: x=time, y=stop sequence or distance, dashed scheduled, solid observed, dotted qualified predicted with as-of boundary; no fabricated all-stop forecasts. Detect simulated headway issues using deterministic events and labelled thresholds. Observed alerts vs forecast risk are separate. Fixed dispatch default; holding disabled; no real commands.

**Plans de service:** list of plans and versions, open editable draft with tabs Demande & couverture, Fréquences, Horaires, Graphicage, Validation, Approbation. Show network version, calendar, exact revision, approval status. Full-width timetable grid, rows stop occurrences and columns trips, sticky headers, time editing, direction/pattern filter and meaningful local validation. Full-width Gantt with sticky block rows, proportional trip bars, route/direction, recovery and repositioning, zoom, unassigned trips and selected block inspector. A block defines work; vehicle assignment is separate for a day. Local mock assignment validation checks incompatible overlap and turnaround. Published plans read-only; create a draft version to edit. Approval/publication preview with permission restrictions; never mutate active run. Do not use a small timeline squeezed inside KPI cards.

**Réseau:** Remix-inspired map editor. Left searchable line/direction/pattern tree and network version; central map, route polylines and stop markers, floating map tools; right ordered-stop/route inspector and validation drawer. Provide GTFS import preview with separate standard validation and simulation feasibility report, draft editing/reorder and explicit save. The two archived unserved patterns L139_dir0_p5 and L139_dir1_p6 are labelled as such, not automatically invalid GTFS. No actual snap-to-road, isochrone or coverage calculations unless real data supports them. Demo edits remain local.

### 6. Complete the remaining pages

- **Vue d'ensemble:** shift briefing, compact meaningful metric row, route health table, prioritized issues, recent activity and reliability trend. Select items to open contextual control view. No active session means archived/empty state, not fake live data.
- **Parc véhicules:** searchable inventory table, administrative availability vs observed operational state, capacity, assigned block, trip, freshness, vehicle detail drawer/history. Hypothetical fleet resources separate from physical inventory.
- **Optimisation:** CP-SAT workspace with problem, constraints, objectives, execution and candidate views. Mandatory constraints cannot silently be relaxed. Configure scope, exact draft revision, fleet limit, headway targets, turnaround and objective priorities. Local mocked job lifecycle and solver outcome examples OPTIMAL/FEASIBLE/INFEASIBLE/UNKNOWN/MODEL_INVALID, labelled `Démonstration — solveur non connecté`. Display candidate vs baseline changes, objective/bound if available, validation, create candidate draft, optional scenario evaluation. No fake optimization or instant measured savings. No real-world costs without inputs.
- **Laboratoire de simulation:** scenario list, versions, fleet, demand, seed, duration, traffic disruption, fixed/no_eta/predictive policy, progress/lifecycle preview, validation and matched baseline/candidate comparison. Experimental arms labelled. Compare real archived 72D results separately from demo execution. No actual SUMO run. Pause/resume/cancel preview must change local state. No simulation command to real service.
- **Incidents:** issue inbox, severity/type/status, affected line/trip, observed vs forecast evidence, age; timeline, notes, local acknowledge/resolve/close; separate public alert preview and confirm. Unsupported controls disabled with reasons.
- **Historique et replay:** archived run selection, map/inspector reused from control, read-only timeline with play/pause/speed/seek/event markers. State reconstruction only from observations at or before replay clock. No fabricated missing positions. Never rewrite archives.
- **Performances:** filters by run/pattern/time; route headway reliability stacked bars, stringline, waiting/riding distribution, running/dwell time by segment, occupancy heatmap, unmet demand rankings, ETA accuracy AND coverage, comparison. Label units, denominators, threshold, source and sample size. Only render supported metrics. Distinguish illustrative charts from archived data.
- **Administration:** Linear-like member list, roles, model registry, system status and audit screens. Search/filter/role preview, confirmation dialogs and access-denied example. No real auth or fabricated health claims.
- **Public passenger:** independent mobile-first yellow/white/graphite design; search stop/line, nearby departure list, large ETAs, direction/destination, route map and expandable bottom sheet, stop details, alerts, local favourites, French/Arabic RTL. Clearly label simulated/demo arrivals on every screen; distinguish forecast/historical/scheduled/unavailable. No real CasaBus arrival claims or private staff data. Do not add payments or transfers.

### 7. Data truth and scientific boundaries

Use deterministic typed fixtures for interactive demo with a common store: 8–12 demo vehicles across L033, L082, L139; synthetic stop identifiers if actual names not supplied; shared trips, observations, alerts and timestamps. Keep run context explicit. Do not confuse the small illustrative fleet with the following archived research results.

**Actual archived SUMO fleet expansion (72D):** 3 matched validation seeds 52011/52012/52013, 10800-second horizon per seed, 29,334 generated passengers combined. Original fleet 52 vehicles, 55 trips per run; expanded 54 vehicles, 57 trips. Completed journeys 27,599 → 28,442; unfinished 1,735 → 892; completion 94.08% → 96.96%; +843 completions; mean accrued waiting reduction 250.19 seconds (~4.17 min); mean total accrued time reduction 225.63 seconds (~3.76 min). Time means are macro averages across seeds. Target L139_dir1_p7: 5,648 passengers, 972 → 129 unfinished. Two additional buses, not equal-resource comparison and not real Casablanca results. Offline screening (72C) is not equivalent to live SUMO validation (72D). Do not describe the expansion as a general CP-SAT optimum. Our experimental dispatch did not prove consistent improvement; intermediate holding disabled. XGBoost only established next-stop and terminal models, advisory estimates; historical and timetable labels separate; if unavailable show unavailable. Prediction failure never stops vehicle tracking. No random live ridership, cost or forecast claims.

### 8. Engineering and quality bar

Use TypeScript, reusable feature-based components, centralized theme variables, MapLibre, Lucide, D3 or ECharts for appropriate charts, accessible semantic HTML, a dedicated time-scaled Gantt component. Map tiles need attribution; do not require location permission or API keys for the demo. Build consistent selected/hover/focus/loading/empty/stale/error/disabled states. Buttons perform meaningful local behavior or are visibly disabled with an explanation. No dead menus or fake toasts. Persist local favourites and demo edits if appropriate, provide reset. No generated backend or external AI runtime.

Review the rendered app at 1440×900 and 1280×720; public at 390×844 and Arabic RTL. Check that maps load, timelines do not clip, filters work, selections synchronize, labels are readable and contrast/focus is sufficient. Finish the flagship control center, scheduling and network studio before extending the design to other modules. Keep all other navigation accessible, with actual representative flows rather than blank templates. If the build cannot implement everything in one pass, state what is unfinished; never silently fake integrations. Deliver the working application preview and maintainable source, not an essay about the design.

## END PROMPT

---

## Optional refinement prompts (send after inspecting the first output)

**Visual correction:**

> Audit the current rendered interface at 1440×900 against the CasaTransit art-direction brief. Do not change scope or data contracts. Identify generic AI-dashboard patterns, oversized cards, wasted space, weak typography, inconsistent icons and broken hierarchy. Redesign the visual composition of the actual screens, not just colors. Keep CasaBus yellow/graphite/white and the distinctive task-oriented workspaces. Fix layout and verify the result in preview.

**Control-center improvement:**

> Focus only on Poste de contrôle. Make the actual map, route explorer, inspector and resizable lower ladder/stringline panel feel like one professional GIS operating workspace. Synchronize route and vehicle selection, status and timestamps. Use a real attributed map or clear schematic fallback. Preserve the rest of the app. Compare the result with the Swiftly and MBTA Skate references and remove all unrelated decoration.

**Planning improvement:**

> Focus only on Plans de service and Optimisation. Refine the full-width timetable, vehicle-block Gantt, constraint validation and candidate review. Use the Remix scheduling redesign and Optibus references. Keep proportional time scales, sticky row/column labels, unassigned work and clear conflicts. Preserve CP-SAT/SUMO boundaries and never claim mocked computations are actual results.

**Quality and consistency pass:**

> Review every implemented workspace at desktop and public mobile sizes. Fix dead controls, chart clipping, mismatched source labels, accessibility issues and inconsistent typography. Test public Arabic RTL. Keep page-specific layouts and do not regress the flagship screens. Report which interactions are mock, unavailable or unfinished.
