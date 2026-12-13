# CasaTransit implementation plan

Read [state.md](state.md) first. This plan sequences the existing product phases around the approved first operator workflow.

## First release

An operator searches all bus lines in the verified Casablanca GTFS feed. A line opens by direction and stop pattern. Its detail shows the actual route shape when available, every stop in order, and a timeline with scheduled times and measured durations. The operator can inspect active buses on supported pilot patterns and see their next stop, arrival estimate, source, and freshness. Routes outside simulation coverage remain browsable.

SUMO starts separately. Live simulation uses a running SUMO clock and incoming observations. Archived replay is a separate mode with its own clock. Blueprints for scheduling, optimization, incident management, and the passenger view continue through the existing phased handoff.

Revision 2026-12-06: preserve the original ticket IDs; add the prerequisites below. First-release completion requires the catalogue, scheduled detail, observed timing, live bus inspection and next-stop arrival workflow. Timing and live operations are independent branches after network/schedule import: missing historical inputs do not block live integration. Follow ready dependencies rather than treating phase numbers as a mandatory serial queue. Follow-on tickets retain the earlier terminal ETA and operational-intelligence requests.

The latest agreed operator/live-simulation decisions guide this sequence. Earlier fixture milestones and AI Studio prompts are design history, not instructions to build a standalone mockup or present fixtures as operational evidence. Preserve the functional business rules and machine-readable contracts; resolve conflicts explicitly before implementing the affected ticket.

## Next batch · From Lignes to a mapped timetable

**Starting point.** Staff can sign in and browse 62 lines from the imported historical Casablanca revision. Ordered stops currently appear in the design preview. The next operator task is to open a line, choose its exact variant and a historical trip, and locate a scheduled stop on the map.

| Order and tickets | Work and dependency | Observable acceptance |
| --- | --- | --- |
| 1 · F01 / N02 | Use the existing catalogue read contract to finish stable line URLs for the selected revision. Review the existing picker and parcours hover in the signed-in app. | Open a line by keyboard, reload its URL, then go Back to the previous search. The picker shows the current choice when closed. Hover stays subtle, focus has a visible outline, and the selected occurrence has a persistent marker. |
| 2 · F02 / N01 / S00 | Finish N01 staff upload, preview and confirmation. Qualify the filtered archive for historical schedule use and record exclusions and timing limitations. Extend the same importer to attach a schedule to an existing revision, including when its ZIP hash already exists. | Cancelled or invalid imports leave the active catalogue intact. Reimporting the same file fills missing schedule data once. Check calendar exceptions, a loop with a repeated stop, a missing time and a trip past 24:00 against a small fixture. |
| 3 · N03 | Once the revision and schedule are available, expose pattern, ordered occurrence, optional verified shape and trip times through the staff API. Check shape association for each displayed variant. | Two variants sharing a direction remain distinct. A repeated stop can be selected by occurrence. A historical service date yields the matching trip times, with explicit absence wherever data is missing. |
| 4 · F01 / N04 | Connect the existing inspector to N03. Review one basemap for Casablanca coverage, usage terms and attribution. Use MapLibre for the qualified shape, stop symbols and selection. | On desktop, choose a variant and read its stop ladder beside the map. On mobile, reach direction and stops before the map. Selecting from either view identifies the same occurrence, including overlapping loop stops. Switching trips clears incompatible times. The list remains usable if tiles fail. |

**Visual review throughout.** Use the three references in [the map design notes](docs/design/ui-references-and-map-plan.md). Give the route number and destination first priority. Keep street labels quiet enough to read the selected route, use a distinct outline for the selected stop, and align scheduled times with tabular digits. Show the historical service date beside the trip selector. Check the signed-in flow at desktop and phone widths and complete it by keyboard. Record the rendered result and remaining issues in the ledger at the navigation and map checkpoints.

**Batch exit.** Demonstrate one real historical trip end to end and one missing-data case. Run the focused import and API checks for changed behavior and the Angular production build after frontend changes. If a data gate fails, record the affected revision or pattern and continue eligible navigation, list and fallback work.

**Following batch.** Qualify the fixed SUMO pilot inputs and their exact pattern mappings in F02, then implement run registration and FastAPI/SUMO ingestion (O00–O01), fleet delivery and inspection (O02–O03), and run recovery (O04). Predictions follow qualified observations and model checks in P01–P02. Historical averages have a separate stop-event dependency in H00.

## Current batch · Poste de contrôle en direct

The French menu names come from [the art direction](docs/casatransit-ui-art-direction-v0.2.md) and the workflows from [the UI/UX spec](docs/transport-ui-ux-specification-v0.1.md). **Réseau** opens a line and its exact direction. **Poste de contrôle** follows active buses in a running SUMO simulation. **Historique et replay** remains separate. The complete navigation also includes Vue d’ensemble, Incidents, Parc véhicules, Plans de service, Optimisation, Laboratoire de simulation, Performances and Administration as their workflows ship.

| Order | Tickets | Work and acceptance |
| --- | --- | --- |
| 1 | F02 / O00 | Run the checksum-pinned pilot configuration and archived road network with a pinned SUMO/TraCI version. Capture time, vehicle identity, coordinates and speed directly from a running process. Reconcile the pilot configuration clock with the archived research report before claiming parity. |
| 2 | O00 / O01 / O04 | Spring owns approval, run and attempt identity, and the single active slot. The external command requests the authorized run and FastAPI starts the pinned SUMO process. Ingest observations and stop events with ordered identities, freshness, retry and failure recovery. |
| 3 | O02 / O03 | Build Poste de contrôle with line and vehicle selection, map follow, current position on the route strip and stable vehicle detail URLs. The vehicle inspector shows speed, actual previous-stop and origin departures, next stop and source-labelled arrivals. Snapshot, reconnect and stale states must preserve the selected vehicle. |
| 4 | F01 / N04 / O03 | Refine the real Angular Lignes flow, route directions/terminal symbols, map overlays and local state transitions; keep live/replay context distinct. See [Lignes & Réseau visual/state plan](docs/design/lignes-network-visual-state-plan-v0.1.md). |
| 5 | P01 / P02 / L01 | Evaluate qualified ETA inputs. Show next-stop and terminal predictions when supported, with a matching timetable fallback and explicit unavailable states. Compare estimates against actual stop events before claiming model accuracy. |

**Lignes / Réseau follow-up.** F01 visual acceptance remains open. The static HTML in `docs/design/f01-preview/` was a rough design mockup and is not the actual app or an accepted visual reference. Work and review against the signed-in Angular app. The new plan records current spec alignment, state-reset causes, backend contract work and a primary-source library assessment before those tickets begin.

## Data and module boundaries

- **Network** owns feed revision, lines, directions, patterns and stop occurrences. A pattern is an ordered stop variant. A repeated stop ID can occur more than once. Use feed revision, pattern ID and occurrence index across the UI and read contracts.
- **Scheduling** owns imported calendars, calendar exceptions, trips and scheduled stop times in a plan version pinned to its network version. Imported schedules are not automatically approved or published. Compose line-detail DTOs through public module interfaces.
- **Simulation** owns authoritative run/attempt identity, frozen inputs, execution-slot reservation and lifecycle. **Telemetry** owns immutable observations, stop events and latest-observation projection. **Operations** owns execution identities and the composed vehicle read model. SUMO and TraCI provide observations. Keep ingestion and private engine interfaces behind the application backend.
- **Analytics** owns historical durations over verified stop events. For each adjacent pair, measure departure from the first stop to arrival at the next. For stop-to-terminus, measure departure at that occurrence to arrival at the terminus on the same trip. Whole trip is first departure to terminal arrival. The last two include intermediate dwell. Calculate each average over trips with both valid endpoints in the selected evidence scope. Show the sample count and scope beside each figure. Aggregate direct durations from matched trips. Reject incomplete pairs, duplicate events and mismatched patterns or revisions under the existing evidence rules.
- **Prediction** supplies qualified XGBoost arrivals keyed to the selected trip and next stop occurrence. Use the existing model feature and freshness rules. Fall back to a verified scheduled time for that same trip and stop, then show **Estimation indisponible**. Show the data timestamp and source. Only calculate a countdown when the estimates and displayed clock share a reference.
- **Frontend** keeps selection and clock consistent across the map, stop ladder, timeline and vehicle inspector. Consume typed application DTOs. Extend `contracts/application.openapi.yaml` where the existing API has no catalog or timing operation. Record new routes and response fields in the owning backend ticket.

## Ticket workflow

Each ticket delivers one observable capability within one layer. A backend ticket is done when its API or engine behavior can be exercised against evidence. A frontend ticket is done when the operator interaction works against that contract. Build sequentially by default. A fresh session claims one ready ticket in `state.md`; one owner records evidence and the next action before handing off.

### Maintainability and working agreement

- Before implementation, name the ticket, observable result, existing code to reuse and completion checks. Continue through implementation and verification without asking after each command; report a real blocker when one prevents progress.
- Read the ledger and relevant files rather than repeatedly loading the complete history. Use one agent. Keep progress updates short and describe outcomes instead of tool activity.
- Keep Angular browser code in `frontend/`, Spring application and business rules in `backend/`, scientific adapters and execution in `engine/`, and service configuration in `infra/`. Keep research archives read-only and generated evidence out of source control.
- Extend the owning backend module. Controllers handle HTTP, application services enforce use cases, and persistence stays internal to that module. Cross-module calls use explicit public interfaces; do not access another module's internal classes or tables directly.
- Login/session extraction completed on 2026-12-06: `frontend/src/main.ts` contains bootstrap only, the app component owns the shell/health check, and the auth feature owns the form and typed session service. Keep catalogue and line-detail behavior in their own feature components; share code only when multiple actual callers need it.
- Search existing code, contracts and installed dependencies before adding a helper or library. Prefer framework facilities. Add a dependency only for an implemented requirement, recording its purpose and license. Do not add speculative abstractions, empty services or unused runtime code; existing package markers are architectural scaffolding, not completed features.
- Validate external inputs, enforce permissions on the backend, preserve source provenance and expose safe failures. Use descriptive names, small cohesive functions, typed boundary models and versioned database migrations. Keep credentials out of tracked files.
- Finish each ticket with relevant checks, a diff review for duplication/dead code, and a ledger update naming changed behavior, checks and remaining limits. Keep Git checkpoints focused on one concern; inspect secrets and generated files before committing. Do not mark planned modules as implemented.

For every frontend ticket, read **UI baseline** — `DESIGN.md`, `docs/transport-ui-ux-specification-v0.1.md`, `docs/casatransit-ui-art-direction-v0.2.md`, and the approved reference images indexed by F01. Match the relevant reference for layout and interaction. The old fixture UI is interaction history. Record desktop, mobile and keyboard validation; use Impeccable for review.

For dependency decisions, read `docs/transport-open-source-reference-v0.1.md` and `docs/casatransit-implementation-handoff-v0.1.md`. Verify compatibility and license when introducing a package. Pin selected versions. Reference applications stay references. Optional utilities need a concrete gap before adoption.

### Reuse before implementation

The upstream discovery index is [MobilityData awesome-transit](https://github.com/MobilityData/awesome-transit). It is a catalogue of independent projects, not an installable library or a shared license. Use its transit tools alongside the framework libraries already selected in the handoff.

| Tickets | Reuse | What it saves / boundary |
| --- | --- | --- |
| F00, F03 and backend slices | Spring Modulith, Flyway, Spring Security, JUnit/Testcontainers | Module checks, migrations, sessions/CSRF and real database tests; implement only each slice's tables and permissions. |
| N01, S00 | [OneBusAway GTFS Modules](https://github.com/OneBusAway/onebusaway-gtfs-modules), [MobilityData GTFS Validator](https://github.com/MobilityData/gtfs-validator) | Reuse parsing and standard feed checks. Map parsed objects into our entities; retain HTML/JSON validator reports. Select a release compatible with Java 21, not upstream main by default. |
| F01, N02, N04, O03 | Angular CDK and Lucide Angular | Accessible overlays/focus tools where needed and consistent icons. Add Angular Router for stable detail URLs; use scoped CSS/design tokens, adding Tailwind only if it earns its setup cost. |
| N04, O03 | MapLibre GL JS and selective Turf packages | Geographic rendering, fit/selection and geometry operations. Adapt the [route animation example](https://maplibre.org/maplibre-gl-js/docs/examples/animate-a-point-along-a-route/) to qualified observation clocks; its example path/speed is not telemetry. |
| F01, O03, L03, L04 | [MBTA Skate](https://github.com/mbta/skate), All Transit | Study route ladders, selection and animation. Implement Angular equivalents; assess small code excerpts individually for fit and license rather than importing another app stack. |
| T02, L02, L03; later scheduling | Apache ECharts and semantic HTML/SVG | Chart axes, zoom, tooltips and time-series rendering. Start the stop ladder/timing rows with HTML/SVG; install ECharts when the first chart needs it. |
| S00, L03 | [GTFS-to-Chart](https://github.com/BlinkTagInc/gtfs-to-chart) | Optional independent scheduled-stringline check, not live inference. Its current README requires Node 24.22.3+ and warns about loops/variant omissions; use an isolated compatible utility or skip, without changing the app runtime just for this. |
| T01; later planning | GTFS Kit, MBTA LAMP, VTA speed analysis | Optional schedule sanity checks and metric-method references. Observed averages still come from our verified stop events. |
| O00, O01, P01 | Existing 73B runner/observer, SUMO/TraCI, 73A XGBoost service | Preserve tested simulation and inference instead of rewriting scientific logic. SUMO gtfs2pt is for later network expansion, after parity against the pilot. |

Before incorporating third-party source, record its upstream URL, release/commit, license and required notices, adapted paths, compatibility check and one representative validation. Prefer a maintained package or a small attributed example over a copied application. Catalogue licensing does not license listed code. Current upstream pages were checked on 2026-12-06; no package was installed or proven compatible during this plan revision. Exact versions remain adoption-ticket outputs. Deck.gl, additional readers and a second chart library remain conditional on a measured need.

## Phase 0 · Foundation and evidence

### F00 — Verify the starter on Fedora · Foundation
- **Blocked by** access to the local project or a synced checkout.
- **Read** `AGENTS.md`, `README.md`, `VERIFICATION.md`, `docs/transport-technical-architecture-v0.1.md`.
- **Build** use the existing Angular, Spring, Python and Compose structure. Establish a local Git baseline after reviewing ignores/secrets, or record a reproducible archive baseline if Git setup is unavailable. Check runtime compatibility, `npm ci`, `npm run build`, Maven tests/module verification, Python tests and isolated application database health/migration. Check the Angular proxy to the backend.
- **Accept** record the baseline, commands and actual results per component. List missing runtimes and inputs with paths. Confirm checks target local application services, never research data. Mark a component blocked when its required checks fail; partial availability may unblock independent work but does not make F00 fully done.

### F01 — Approve visual references for the operator flow · Frontend design
- **Blocked by** F00 for checking files into the working project.
- **Read** `DESIGN.md`, UI/UX specification and art direction named above, plus the milestone file `docs/transport-lignes-milestone-v0.1.md`.
- **Build** maintain the local working catalogue/stop-inspector preview and the user-supplied reference index, then review the concrete first-flow design with the user. Timeline and vehicle inspector references guide later capabilities; do not invent those data in the preview. Index paths, source and intended interaction in `DESIGN.md`. Use MBTA Skate as a workflow reference and the existing CasaTransit art direction for visual language. Select a tile/style source with documented usage conditions, attribution and failure behavior before N04.
- **Accept** the operator flow has reference images available to fresh sessions and review notes for desktop and mobile. The approved hierarchy names the stop ladder, timing breakdown, map and bus inspector. Record approval in the ledger.

### F02 — Qualify the network, history and pilot inputs · Engine/data
- **Blocked by** F00 and access to the Casablanca GTFS export, archived stop events and SUMO/model artifacts. Qualify and record each independently so completed inputs can unblock their own tickets.
- **Read** `engine/evidence/README.md`, handoff and open-source reference named above, `docs/transport-domain-model-v0.1.md`.
- **Build** identify feed provenance/revision and coverage, archive schema and run scope, SUMO network/scenario and the qualified model bundle. Verify IDs and clocks across inputs. Keep original research archives read-only.
- **Accept** identify data location, checksums, provenance, usage conditions and version for each input; record feed validity dates, which pilot patterns actually join, and missing fields. Check source archive/manifest integrity before extraction. A newer feed must not inherit old pilot support from a matching route number: preserve the pinned pilot revision and require explicit pattern/occurrence mappings. Feed coverage, observed service and prediction eligibility have distinct evidence. Record every still-missing input and qualification result independently.

F02 filtering decision (2026-12-06): exclude contradictory trips with a source-hashed manifest; remove an entire route only if no retained trips remain. The derived feed keeps 62 routes/26,148 trips and passes blocking validator checks, but remains partial and expired. Preserve warnings and provenance on import; zero ERROR notices do not approve timing, geometry or simulation use. Feed terms and historical import capability still need explicit qualification before N01.

### F03 — Establish minimum staff access · Backend/frontend
- **Blocked by** F00 backend/frontend and application PostgreSQL checks.
- **Read** identity/security sections of technical architecture, database design, API contracts and auth operations in application OpenAPI.
- **Build** implement the existing session login/me/logout/CSRF contract, minimal login screen and protected operator routes. Provision a local staff account through protected configuration with explicit read/import/run grants; use no shipped password. Use Spring Security and action-level permissions, including private ingestion credentials separately.
- **Accept** unauthenticated/forbidden requests fail, valid login reaches permitted staff reads, unsafe requests require CSRF, logout and disabled accounts lose access, and WebSocket subscriptions enforce session/run permissions when added in O02. Full account-management screens are later work.

## Phase 1 · Network and fleet

### N01 — Import and list the verified bus lines · Backend
- **Blocked by** F00 and F03 for implementation against a synthetic fixture. Local historical catalogue adoption is verified. Public distribution requires resolution of the recorded data terms. Schedule and geometry qualification remain separate.
- **Read** network and import sections of `docs/transport-functional-specification-v0.2.md`, domain model, `docs/transport-api-contracts-v0.1.md`, application OpenAPI.
- **Build** validate and import a versioned GTFS feed. Expose staff catalogue reads for revisions and lines. The initial local startup import exercises this path against a synthetic feed. Staff upload, preview and confirmation remain separate steps in this ticket. Use OneBusAway GTFS Modules for parsing and evaluate the MobilityData validator CLI on valid and invalid fixtures.
- **Accept** the read endpoint returns every bus route in that feed once, including lines outside SUMO coverage. An invalid import cannot activate a revision. Repeat import preserves stable references and avoids duplicates.

### S00 — Import calendars, trips and scheduled stop times · Backend
- **Blocked by** N01 and the feed portion of F02.
- **Read** Scheduling ownership and service-day rules in domain model, database design and API contracts.
- **Build** reuse OneBusAway parsed feed data to persist calendars/exceptions, trips and stop times in an imported plan version tied to the exact network revision. Preserve source identity and unresolved times explicitly. Expose the bounded pattern/date/trip schedule read contract consumed by N03; no timetable editor or optimizer yet.
- **Accept** known fixture counts and times match; calendar exceptions, exception-only service, repeated occurrences and times beyond 24:00 work. Browsing an expired feed uses a clearly selected source service date, never a claim of today's service. Import retry creates no duplicate trips; historical runs keep their original revision. Import does not publish or approve a plan.

### N02 — Find and open a line · Frontend
- **Blocked by** F01 and N01 contract and test response.
- **Read** UI baseline, application OpenAPI and `docs/transport-lignes-milestone-v0.1.md`.
- **Build** searchable directory and navigation to a stable line detail URL.
- **Accept** search works by line number and available destination text. Clear search recovers the catalog. Loading, empty, unavailable feed and no-results states are distinct. Keyboard navigation and browser back restore the expected selection or query.

### N03 — Read a line’s patterns, stops, geometry and schedule · Backend
- **Blocked by** N01 and S00.
- **Read** domain model, `docs/transport-database-design-v0.1.md`, API contracts and application OpenAPI.
- **Build** expose detail records for one line and its patterns with ordered stop occurrences, schedule identity and optional verified shapes. Carry units and source metadata.
- **Accept** branched and looping patterns retain exact order and duplicate stop occurrences. Direction alone cannot merge variants. Missing shapes and stop times have explicit absence. GTFS times past midnight preserve service-day semantics.

### N04 — Inspect a line and its stop timeline · Frontend
- **Blocked by** N02, N03 and F01.
- **Read** UI baseline, API contracts and application OpenAPI.
- **Build** direction and pattern controls, ordered stop ladder, scheduled trip timeline and MapLibre route view. Share selected occurrence between list and map.
- **Accept** changing pattern, service date or trip keeps stops, map and schedule consistent and clears incompatible selections. Selecting a stop highlights the same occurrence. With no shape or map connection, stops and schedules remain usable. Show the feed/version, service date, coverage and scheduled-time source; distinguish expired feed, no scheduled service and unavailable schedule.

## Phase 2 · Timetables and observed line timing

### H00 — Import verified historical stop events · Engine/backend
- **Blocked by** N01, S00 and the archive portion of F02.
- **Read** database design research migration section, API clock rules and evidence handoff.
- **Build** import verified archive bytes through a read-only source into isolated application artifacts and historical run/attempt identities. Map source trips, vehicle instances and stop occurrences to the pinned historical network/plan; normalize observed arrivals/departures with deterministic IDs and retain provenance. Do not require historical records to match a newer feed. Do not launch SUMO or mark imported plans published.
- **Accept** dry-run reports counts, rejected/ambiguous rows and mappings; actual import matches qualified source counts and survives retry without duplicates. Splitting a combined stop row does not duplicate passenger counts. Unknown wall/availability clocks remain qualified unknowns, not invented causal evidence. Source files/database remain unchanged. Only verified event pairs become eligible for T01.

### T01 — Query observed travel times for one pattern · Backend
- **Blocked by** N03 and H00.
- **Read** API contracts, domain model, database design and analytics sections of the handoff. Apply timing definitions above.
- **Build** expose adjacent-stop averages, each stop to terminus, and first departure to terminal arrival. Preserve sample count, archive/run scope and units. GTFS Kit is optional for independent schedule checks; MBTA LAMP is a metrics reference.
- **Accept** a hand-calculated fixture confirms all three metrics. Incomplete trips and repeated stops exercise timestamp pairing. The endpoint returns absent values and count zero for unsupported scope. Scheduled times stay in their scheduled fields.

### T02 — Read travel times on the stop timeline · Frontend
- **Blocked by** N04, T01 and F01.
- **Read** UI baseline, application OpenAPI and timing definitions above.
- **Build** show segment averages between adjacent rows, remaining average to terminus for each occurrence, and whole-trip average. Use formatted times and source/sample scope. Use Apache ECharts when a useful stringline or scheduled/observed comparison is ready.
- **Accept** operators can locate all three metrics without leaving the line detail. Averages and individual scheduled times use distinct labels. Missing samples and unsupported patterns show an unavailable state. Keyboard and narrow-screen layouts preserve access to every value.

## Phase 3 · Operational simulation

### O00 — Prepare the fixed pilot and external launch contract · Backend
- **Blocked by** F03, N01, S00 and the SUMO portion of F02.
- **Read** simulation lifecycle and plan-review rules in technical architecture, database design and application/engine OpenAPI.
- **Build** materialize the known pilot's exact trips, resource capacities, vehicle rotations, executable patterns, model/policy references and frozen clock mapping. Preserve all configured patterns and explicit unserved reasons. Provide minimal permission-checked validation, review and publication commands for the exact local pilot plan; imported evidence alone never counts as approval. Full planning screens remain later work.
- **Build** define external startup as a local command using an authenticated staff session to request existing Spring `POST /api/v1/staff/runs`; Spring reserves the slot, issues run/attempt identity and token, and delegates to the private engine start contract implemented in O01. Thus startup is outside the UI while Spring remains lifecycle authority. Do not attach an unidentified already-running process or add a second registration API. Document this refinement of the earlier external-start wording in the handoff.
- **Accept** an unreviewed/unsupported plan cannot start; the approved exact snapshot and intended service date are pinned. Busy requests cannot reserve a second slot; repeat launch intent is idempotent. Hypothetical/legacy simulated resources do not become physical fleet inventory. Only explicitly granted reviewer/publisher permissions authorize local review; no automatically approved seed. Where the pilot lacks required provenance, keep launch blocked with the missing input recorded.

### O01 — Register a separately started SUMO run and ingest positions · Engine/backend
- **Blocked by** O00 and verified SUMO inputs from F02.
- **Read** handoff operations slice, `docs/transport-technical-architecture-v0.1.md`, ingestion/engine OpenAPI, event-batch schema and examples.
- **Build** implement the external-launch flow from O00 with the verified 73B runner/observer, SUMO/TraCI, durable journal/spool and authenticated ingestion. Persist observations and critical stop events under the issued run/attempt with availability clocks and strict schemas. Apply the handoff's availability-clock and command delivery/application refinements in migrations. Share Java/Python digest golden vectors; extend all affected contracts together before adding geometry fields.
- **Accept** a known fixed pilot run produces verified WGS84 observations and stop events with correct identities/clocks. Exact duplicate batches and lost acknowledgements retry once logically; conflicting digests, sequence gaps and stale tokens fail explicitly. Partial Mongo writes or SQL receipt failure never acknowledge missing events; spool quota failure is visible. Run/attempt isolation and stationary/missing observations are tested. Record matched baseline parity evidence; fixture sample tests alone do not qualify the adapted runner.

### O02 — Serve the live fleet for a selected line · Backend
- **Blocked by** O01 and N03.
- **Read** API contracts, application OpenAPI snapshot and active-context operations, projection-delta schema, and handoff animation design.
- **Build** expose current line-filtered vehicles and detail fields supported by observations, including trip, pattern, position, observed time, freshness, next stop where qualified, and speed or occupancy only when present.
- **Accept** snapshot and updates agree for the same context. Subscribe/buffer/snapshot initialization, missing revision, epoch change and reconnect recover consistently. Staff/session/run authorization is enforced on subscriptions. Distinguish unsupported coverage, no active run, unavailable/stale feed and a healthy empty vehicle set; missing state never becomes zero active service. Heartbeat wall time distinguishes disconnect from a paused simulation clock.

### O03 — Follow and inspect a live bus · Frontend
- **Blocked by** N04, O02 and F01.
- **Read** UI baseline, application OpenAPI, delta schema, and handoff animation design.
- **Build** render active buses in the line map and accessible list; select one to inspect supported fields. Keep its movement and selected stop tied to the active simulation clock. MapLibre owns the render layer. Use selective Turf functions only when qualified geometry supports route interpolation.
- **Accept** list and map select the same bus. Pause/stale/disconnect and invalid samples stop motion. Reconnect replaces stale context. No future extrapolation or cross-pattern interpolation. The simulation status and last update stay visible on narrow screens.

### O04 — Finalize and recover an observed run · Engine/backend
- **Blocked by** O01.
- **Read** finalization/reconciliation sections of technical architecture, ingestion OpenAPI and handoff.
- **Build** persist status/heartbeat and finalization evidence, verify contiguous receipts and archive manifests, reconcile interrupted state on backend/supervisor restart, and retain partial failures. Record process termination separately from validated completion; release the execution slot only after termination or verified fencing. Keep external cancellation and any pause/resume command pending until actually applied.
- **Accept** normal known-pilot completion reconciles required counts/hashes and retained observations survive restart. Worker death, archive failure and missing final events cannot become validated completion. A lost heartbeat alone cannot free a slot or cause a duplicate SUMO launch. Backend restart repairs or explicitly invalidates the current projection. No automatic midpoint restart or physical commands.

## Phase 4 · Prediction

### P01 — Publish the best available next-stop arrival · Backend
- **Blocked by** O02 and verified model bundle and qualified observations from F02. The schedule fallback may be tested with N03 data before model connection.
- **Read** API contracts, `engine/prediction/README.md`, domain model and handoff intelligence slice.
- **Build** reuse verified XGBoost inference and qualification. Publish target stop occurrence, forecast/scheduled/unavailable source, arrival and reference times and applicable freshness. Resolve scheduled fallback only for the same verified trip, service day and stop occurrence.
- **Accept** run the available frozen 73A parity fixture/self-test, including accepted and rejected cases; a single matching prediction is only a smoke check. Preserve exact feature ordering and qualification, including the recorded 1–60 simulated-second age guard. Invalid/stale features or model failure trigger a valid labelled schedule or unavailable while tracking continues. Midnight, repeated stops and mismatched trip identity are tested. An ETA source change remains visible in the read model.

### P02 — Explain the selected bus’s next arrival · Frontend
- **Blocked by** O03, P01 and F01.
- **Read** UI baseline, application OpenAPI and prediction rules above.
- **Build** show next stop, estimate, source and time reference inside the vehicle inspector. Indicate **Prévision**, **Horaire prévu**, or **Estimation indisponible**.
- **Accept** all three states render with accurate labels. Countdown follows the simulation clock when the reference is valid. Switching bus, pattern or run clears the prior estimate. Integrate an operator check from catalog search through vehicle selection and ETA for a verified run.

## First-release acceptance

After N04, T02, O03, O04 and P02 pass, run the integrated operator flow against a qualified pilot: login, find any imported line, inspect direction/pattern/date/trip/stops, view supported measured durations, select a live simulated bus and explain its next arrival source. Check an unsupported line, model failure, map failure, disconnect/reconnect and completed/failed run states. Verify desktop, narrow-screen, keyboard and reduced-motion behavior. Use Playwright for the critical flow and record actual pilot identity, commands and results in the ledger. Network/schema/permission checks belong to their tickets; this gate confirms they work together. No frontend build or fixture-only test establishes scientific parity.

## Named follow-on milestones

These retain earlier requirements without delaying the agreed next-stop workflow. Create detailed contracts and acceptance fixtures in the named ticket before implementation.

- **L01 — Terminal arrival · Backend/frontend.** Depends on P02 and qualified terminal-model evidence from F02. Preserve the independent terminal target and 24-feature model, show source/freshness/unavailable and test parity and trip changes.
- **L02 — Prediction versus actual arrival · Analytics/frontend.** Depends on P01 and verified matched stop events from H00 or a finalized O04 run. Join predictions to the exact target occurrence and subsequent actual arrival; show schedule, forecast, actual, error and eligible sample/coverage definitions. Use ECharts only for a useful comparison, with a table alternative.
- **L03 — Scheduled and observed stringline · Backend/frontend.** Depends on N04 and H00 or O04. Use ECharts with bounded time windows and explicit axes; scheduled, observed and qualified forecast points remain distinct. Include loops/repeated occurrences and an accessible table; GTFS-to-Chart is an optional independent schedule check with documented limitations.
- **L04 — Headway investigation · Operations/frontend.** Depends on O02 and qualified common-stop events; forecast evidence additionally requires compatible P01/L01 targets. Show observed intervals and forecast risks separately, using versioned thresholds explicitly selected before alerting. Missing forecasts remain unknown; no pixel-distance headways or automatic regulation. Use Skate and MBTA LAMP as workflow/method references.

Archived replay and validated historical ETA fallback remain separately qualified work under the original handoff; H00 does not declare 73C validated or provide replay controls.

## Remaining phases from the handoff

Continue scheduling and fleet blocks, planning and optimization, replay/analytics/public, and hardening under the original architecture and acceptance gates. The ordering above prioritizes catalogue, timing and live operations for first release. Open new tickets from the handoff as scope is approved. Use OR-Tools for planning optimization as previously proposed, ECharts for later timelines and comparison when useful, and existing archive projections for replay. No external suite is a prerequisite for this first operator workflow.
