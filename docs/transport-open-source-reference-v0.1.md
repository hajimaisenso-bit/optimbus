# CasaTransit — Open-source adoption and reference catalogue

Version 0.1 | 2026-12-06 | Design decision record, not a dependency lockfile

## Baseline and decision

Source: [MobilityData awesome-transit](https://github.com/MobilityData/awesome-transit), repository README and selected upstream documentation reviewed in the preceding discussion. Companion to `transport-functional-specification-v0.2.md`, `transport-use-case-specification-v0.1.md`, `transport-domain-model-v0.1.md`.

Use libraries for standard processing, utilities for validation and analysis, reference applications for workflows, and optional integrations only when required. Keep Spring Boot modular monolith, one Python computational engine (SUMO/TraCI, XGBoost, OR-Tools CP-SAT), Angular, PostgreSQL for business data, MongoDB for observations and archives. No extra transit backend, database, or microservice merely to reuse a feature. None of these dependencies has been installed or compatibility-tested here.

## Adoption shortlist

| Tool and upstream | Category | CasaTransit use | Conditions / limitations |
|---|---|---|---|
| [OneBusAway GTFS Modules](https://github.com/OneBusAway/onebusaway-gtfs-modules) | Dependency candidate | Java GTFS import (NET-07, UC-01); parse static feed objects | Map into our own versioned domain; do not adopt library persistence entities. Verify Maven/JDK compatibility and license. |
| [MobilityData GTFS Validator](https://github.com/MobilityData/gtfs-validator) | Dependency or CLI candidate | GTFS conformance report before import | Apache 2.0; choose local invocation strategy after testing. Does not prove SUMO executability. |
| [MapLibre GL JS](https://github.com/maplibre/maplibre-gl-js) | Frontend dependency candidate | Staff/public maps, route and stop layers, vehicle positions | BSD-3-Clause; select compatible Angular integration, separately licensed tile source, attribution and offline behavior. |
| [D3](https://d3js.org/) / [Apache ECharts](https://echarts.apache.org/) | Frontend dependency candidates | Stringline, vehicle-block Gantt, KPI charts | Evaluate whether one library suffices; do not automatically include both. Preserve accessibility and performance. |
| [GTFS Kit](https://github.com/mrcagney/gtfs_kit) | Optional analytical utility | Static timetable, headway and route analysis in Python | Compare with existing validated calculations; upstream package/license/version to verify. |
| [partridge](https://github.com/remix/partridge) | Alternative utility | Read GTFS into pandas | Do not install redundant readers without a concrete need. |
| [SUMO gtfs2pt.py](https://eclipse.dev/sumo/docs/Tutorials/GTFS.html) | Utility / reference | GTFS-to-SUMO conversion for new networks | Preserve verified Casablanca pipeline; compare route coverage and executable stops. |
| [GTFS.guru](https://gtfs.guru/) | Alternative validator | Optional external feed validation | No second validation engine unless a specific need arises. |
| [MBTA Skate](https://github.com/mbta/skate) | Priority reference | Dispatcher map, route ladder, vehicle inspector and operational workflows (UC-07/08) | Elixir/Erlang/Node/Postgres application. Do not deploy it as another backend. |
| [GTFS-to-Chart](https://github.com/BlinkTagInc/gtfs-to-chart) | Priority reference / standalone utility | Scheduled stringline visualization | Current README describes GTFS Schedule generation, not continuously refreshed real-time observations. Build our live/forecast chart from internal events. |
| [DoveBus](https://github.com/Kin39/DoveBus) | Priority reference | Vehicle freshness, stale markers, public live-map interaction | AGPL-3.0-or-later; region-specific Tuscany assumptions; reference, not direct code adoption. |
| [All Transit](https://github.com/kylebarron/all-transit) | Reference | Animation, geographic layers | Scheduled animation is not actual vehicle observation. No initial need for Deck.gl at pilot scale. |
| [MBTA LAMP](https://github.com/mbta/lamp) / [Transit Performance](https://github.com/mbta/transit-performance) | Reference | Historical service metrics and data pipeline | Reuse our verified passenger metrics first; distinguish observable real GPS metrics from simulated passenger outcomes. |
| [Transit Vis](https://github.com/zackAemmer/transit_vis) | Reference | Performance metrics from real-time data | Study aggregation and visualization, not another platform. |
| [VTA Fastest Bus Analysis](https://github.com/vta/fastest-bus-analysis-in-the-west) | Reference | Segment-level speed, dwell, bottleneck analysis | Requires appropriate observation and ridership inputs. |
| [TransitClock](https://thetransitclock.github.io/) | Algorithm reference | Trip matching, ETA baseline, historical estimation and missing-data handling | Do not replace XGBoost or add another prediction server. |
| [GTFS Express](https://gtfsexpress.com), [IBI Data Tools](https://github.com/ibi-group/datatools-ui) | UI reference | Network editing and validation workflows | License audit required before code reuse; GTFS Express listed as AGPL. |
| [YourStop](http://yourstop.info), [haltestelle.net](https://haltestelle.net) | Public UX reference | Stop arrivals, mobile departure boards, data freshness | Catalogue lists these as closed-source web apps; visual references, not reusable source. |
| [GTFS Realtime bindings](https://github.com/MobilityData/gtfs-realtime-bindings) | Deferred interoperability | Export VehiclePosition, TripUpdate, Alert | Optional adapter. Never publish simulated arrivals as real service. Match static feed IDs and valid time semantics. |
| [GTFS RT Inspector](https://github.com/public-transport/gtfs-rt-inspector), [GTFS Zone RT Viewer](https://github.com/gtfs-zone/gtfs-zone-rt-viewer) | Deferred debugging utility | Validate/inspect exported feeds | Relevant only after GTFS-RT is implemented. |
| [OpenTripPlanner](https://github.com/opentripplanner/OpenTripPlanner) or [MOTIS](https://github.com/motis-project/motis) | Deferred integration | Multimodal passenger journey routing | Compare one engine later; outside initial scope. Passenger path routing differs from service scheduling. |
| Full OneBusAway server, Navitia, Veodyn, standalone GTFS archival systems | Do not deploy initially | Duplicate backend/telemetry responsibilities | Study if useful; only reconsider with a demonstrated gap. |
| Optibus, Remix, PTV Lines and other commercial platforms | Workflow benchmark | Frequency, timetable, blocking and approval UX | No proprietary deployment or copying required. |

## Integration boundaries and impact on UML

No change to principal use cases, business entities or cardinalities simply because a library is selected. Technical class/component/sequence/deployment models gain adapters; optional new features require a formal scope and domain review. E.g. `GtfsReader`, `GtfsValidationPort`, `NetworkImportService`, `GtfsDomainMapper` are proposed technical classes, not new business entities. A validation report may need import provenance details if not already captured; resolve during technical design rather than silently modifying domain semantics.

GTFS import: upload -> safe staged validation -> parse -> map external identifiers, calendars, route/stop occurrences and block IDs -> application invariants -> network/plan versions -> SUMO feasibility audit. Preserve unserved patterns L139_dir0_p5 and L139_dir1_p6 as explicitly unsupported until resolved. Validation success alone cannot prove road connectivity or executable service. Do not persist partially accepted network versions silently.

Visualization: MapLibre consumes qualified current state and route geometry from Spring; stringline uses scheduled stop times, actual stop events and qualified comparable predictions (not inferred future points). Timestamp and mode labels are mandatory. Keep replay separate. Smooth visual interpolation must not masquerade as a fresh measurement. Stop-to-stop ETA is limited by actual model targets and availability; no fabricated downstream predictions.

Analytics: existing validated metrics remain the baseline. CP-SAT is our planning and regulation solver; SUMO tests candidates, XGBoost provides advisory arrival estimates. General planning solvers still require implementation. Fixed dispatch remains default; predictive dispatch experimental; intermediate holding and real commands disabled. A library cannot override this policy.

## Adoption gate

Before implementing each dependency: verify upstream maintenance, release/version and license; check compatibility with project runtime and actual Casablanca data; prototype one small task; record reproducible tests, resource footprint and migration path. Avoid importing GPL/AGPL code into differently licensed code without reviewing obligations. A reference screenshot is not a license to reproduce branding or UI assets. Pin versions after tests. No dependency choices are installed or irrevocably approved by this document.

## Implementation review — 2026-12-06

The ticket-level adoption table now lives in `../implementation-plan.md`. Keep this catalogue for source links and technical boundaries; record actual selected versions, copied excerpts and notices with the owning implementation ticket.

Re-read the [awesome-transit index](https://github.com/MobilityData/awesome-transit), [OneBusAway README](https://github.com/OneBusAway/onebusaway-gtfs-modules), [canonical validator README](https://github.com/MobilityData/gtfs-validator), [MapLibre route-animation example](https://maplibre.org/maplibre-gl-js/docs/examples/animate-a-point-along-a-route/), [Skate README](https://github.com/mbta/skate) and [GTFS-to-Chart README](https://github.com/BlinkTagInc/gtfs-to-chart). This verifies documented roles, not local execution or compatibility.

- OneBusAway supplies a Java GTFS reader/writer; select and test a release on the project's Java runtime. The validator supports local CLI operation and HTML/JSON reports. Reuse these components instead of implementing GTFS parsing and standard rules ourselves.
- MapLibre's example uses Turf for route animation. Adapt rendering and geometry operations to actual observed endpoints and simulation clocks; the example's generated path and progression do not provide bus observations.
- Skate is a dispatch application with its own Elixir/Erlang/Node setup. It provides useful workflows and source to inspect; it is not a drop-in Angular component library. Inspect any proposed excerpt and its license before adapting it.
- GTFS-to-Chart's current README requires Node 24.22.3+, generates Schedule charts rather than refreshing Realtime feeds, and warns that circular routes, repeated stops and variant trips may be omitted or rendered poorly. Keep it an optional isolated schedule QA utility, not the source of truth for CasaTransit patterns or the live chart implementation.

The catalogue's CC0 license applies to the list, not to the separately licensed projects. Reusing a package, adapting a licensed code excerpt and studying a workflow are distinct adoption choices. Keep source attribution and required notices for actual reuse; there is no need to clone or install the entire catalogue.


## Map and tracking follow-up — 2026-12-06

See [UI references and map plan](design/ui-references-and-map-plan.md) for the user-supplied reference images, current MapLibre/Turf recommendation, optional basemap styles/PMTiles and deferred deck.gl/Valhalla decisions. That document separates rendering, observation-based movement, pattern matching and new route calculation. Mapping packages remain candidates; the validator CLI has since been executed under F02, as recorded in engine/evidence/README.md. Use the working local Angular catalogue preview as reusable presentation code rather than importing a second frontend stack.
