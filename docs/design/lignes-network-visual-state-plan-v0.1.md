# Lignes & Réseau — visual and state refinement plan

Date: 2026-12-12  
Scope: the signed-in **Réseau / Carte du réseau** flow in the actual Angular app, plus the live-data boundary it shares with Poste de contrôle. This is a plan and code/spec review; no frontend or backend implementation is included here.

## Finding

The network logic is **partly aligned with the agreed specifications**. The app already loads a versioned 62-line catalogue, fetches ordered patterns and scheduled trips, draws qualified GTFS shapes with MapLibre, synchronizes stop selection between map and ladder, and keeps the live and replay workspaces separate. The existing O02/O03 backend and frontend already provide real run context, bus positions, freshness, stop progress and bounded movement between observations.

The visible line screen still misses the expected finish and map interaction. Its current terminal symbols are identical diamonds; there is no control to hide individual data overlays; the active stop can leave the map at a close zoom where the full route and both ends are no longer visible; and the list/details/map compete for a compact viewport. The current map menu selects a basemap, not the route, stop, terminal and vehicle layers. Satellite imagery is conditional on a configured provider URL.

The reported refresh behavior has two concrete contributors:

- Changing network revision calls `data.set(null)` in `NetworkCatalogueComponent.selectVersion()`. This removes the catalogue child, including its MapLibre instance and local selection, before new rows arrive.
- Selecting a line changes route data and currently auto-fits the map; activating a stop also zooms to that stop. These camera changes can feel like a workspace reload even though line selection does not trigger a full document navigation.

Keep the current application and MapLibre integration. Retire the rejected static HTML mockup as an acceptance reference; review future changes in the actual Angular app.

## Spec alignment

| Requirement | Current evidence | Status and remaining work |
| --- | --- | --- |
| Browse every line in an exact feed revision, search and reopen a selected line | `/network-versions`, paginated `/lines`, `reseau` and `ligne` URL parameters | Implemented; retain stable deep links and previous search on Back. |
| Choose a direction/pattern and inspect its ordered stop occurrences, schedule date and trip | `/patterns`, `/trips`, `CatalogueComponent` and `ChoicePickerComponent` | Core behavior implemented. `direction` is the source GTFS direction ID and may be null; do not render `0`/`1` as inbound/outbound. Show the GTFS destination/headsign and distinguish variants with meaningful evidence. |
| Draw only the qualified GTFS pattern, with terminal and stop identity | `RouteMapComponent` consumes `coordinates` and `stops`; missing geometry has a text state | Functional base exists. Distinguish departure and terminus markers, show route direction, and give the full route a useful initial camera. Never invent/smooth geometry. |
| Select the same stop occurrence on the map and ladder | `stopIndex`, map hit testing, ordered sequence and stop selection | Implemented for the static pattern. Keep occurrence index/identity in any shared live overlay, especially for repeated stops. |
| Offer multiple map styles and independent overlays | Existing Plan/Contraste/optional Satellite style menu | Partial. Add independent route, stops, termini, direction-arrow, comparison-line and supported-vehicle visibility; add a geographic/schematic representation switch. Keep basemap choices separate from data overlays. |
| Show moving vehicles from the selected operating context | Separate O02/O03 live control and MapLibre vehicle source | Correctly kept separate from static network browsing today. Add an optional live overlay only when a matching authorized run and exact pattern are active; movements must use observations, not animation fixtures. |
| Preserve useful state during selection and loading | Signals and in-memory response caches; current line is URL-backed | Partial. A network revision switch destroys the inner catalogue. Use Angular Router/query state and an atomic data swap; preserve map camera and unaffected state. |
| Support every line while clearly marking pilot limitations | Catalogue lists the imported lines; live context exposes active pattern coverage | Partial. A catalogue-wide coverage badge needs a revision-scoped backend read model; route number alone must never imply simulation support. |

## Proposed delivery tickets

Execute sequentially, one coherent ticket at a time. Reuse the components and APIs already present. Do not install a second map engine.

### F01-R — Approve the actual Lignes visual direction

**Goal:** agree on the screen composition in the signed-in Angular app before a broad visual rewrite.

- Base the screen on the actual selected line, exact direction, ordered stops, and a real Casablanca shape. Keep CasaTransit graphite, warm white, yellow selection and Manrope.
- Make the route and its termini legible at first view. Use custom, consistent SVG terminal symbols with explicit `Départ` and `Terminus` semantics; use Lucide only for general-purpose toolbar icons.
- Give the map the dominant workspace. Put line search, direction and stops in one compact, collapsible inspector. Reduce nested surfaces and redundant labels. Keep desktop navigation visible.
- Provide loading, unavailable-shape, no-schedule, tile failure, selected-stop and unsupported-live-coverage states using real data only.
- Review the actual Angular screen at desktop, 390px mobile and keyboard-only use. The rejected static mockup does not count as a comp or acceptance evidence.

**Accept when:** line number and destination scan first; the selected direction is unmistakable; both terminal icons and the ordered stops agree; controls have an intentional, consistent visual language; mobile still starts with the line/map task; no ETA or live bus is invented.

### N04-R — Refine the route map, layers and selection

**Goal:** add clear map views and user-controlled layers without losing route/stop identity.

- Keep separate controls for **representation** (`Carte`, `Schéma`), **basemap** (`Plan`, `Contraste`, `Satellite` only when configured), and **data layers** (selected/comparison routes, stops, termini, direction arrows, and live vehicles only when supported).
- Preserve a stable route color and text legend for each compared line. Cap simultaneous lines to the tested comparison limit, but let the operator choose each line's pattern/direction instead of silently selecting the first available shape.
- On first open, frame the entire chosen pattern with a contrasting route casing, start/finish markers and one restrained direction cue. Activating a stop can ease into its neighborhood, as the requested interaction expects; provide an obvious `Recentrer sur le parcours` action to restore the full route. Do not force a refit after unrelated telemetry, style or overlay changes. Manual pan exits follow mode.
- In schematic mode, draw the same ordered occurrence sequence from the same pattern response. Selecting an occurrence updates the schematic, map when active, and details together.
- Use MapLibre layer visibility/filter/paint operations for overlays; keep a single map instance and restore all application overlays after a basemap style change. Keep attribution and an explicit no-tiles fallback.
- Show a vehicle layer in Lignes only when the current live context has the same network revision and pattern. Label `Simulation en direct`, clock and stale/fresh state. Keep archive replay in its separate workspace and clock.

**Accept when:** overlay controls toggle only their own layers; repeated/overlapping stops remain selectable; line colors and labels remain understandable with color-vision differences; changing a layer or direction does not recreate the map; map failure leaves the stop sequence usable; live motion stops on stale/disconnected/paused data and honors reduced motion.

### N04-B — Complete the network-to-operations read contract

**Goal:** provide the exact backend evidence the refined screen needs; do not add endpoints for data already in existing contracts.

- Existing `/patterns` already returns `direction`, `destination`, `shapeId`, qualified `coordinates` and ordered stop rows. Existing `/trips` returns the dated schedule. These are sufficient for the static line map and need no replacement.
- Existing O02 active-context/snapshot contracts provide run/network identity, simulation clock, status/availability and observed vehicles with pattern/trip identity, WGS84 position, freshness, next pattern stop and qualified ETA status. Reuse them for an optional live layer; do not use direct browser SUMO access.
- Close the occurrence join gap before linking live buses to the network ladder: expose a stable application `patternStopId` for every ordered pattern stop (retaining source stop ID and sequence), or provide an equally explicit version/pattern/occurrence mapping. The snapshot's `nextPatternStopId` must resolve to exactly one occurrence, including repeated source stop IDs.
- If the catalogue must show which lines/patterns have validated replay or executable-pilot coverage, add a read-only revision-scoped coverage query owned by Spring's network/operations boundary. Return evidence keyed by `networkVersionId + patternId` and distinguish configured, executable, archived and currently active coverage. Do not derive coverage from a matching route number. Existing active-context alone describes the current run, not every line's historical support.
- Keep P01's causal eligibility/freshness gates authoritative. Until they pass, return/display `Indisponible` for model ETAs; separately show actual schedule data.

**Contract acceptance:** update OpenAPI and implementation together; permission-test the new read; verify wrong revision, repeated stops, unserved patterns, no active run, archive-only coverage and missing geometry. No synthetic movement or ETA fixtures in the operational app.

### F01-S — Stop unnecessary state resets

**Goal:** make line and direction changes feel local and predictable.

- Use Angular Router and `ActivatedRoute` query state for the existing revision, search and line URL state; keep browser Back/Forward reactive. Add pattern/date/trip/stop occurrence parameters only where the selection is stable and useful to reopen.
- Keep durable state (revision, query, line, direction/pattern, service date and trip) distinct from view state (visible layers, basemap, camera, panel size) and transient request state.
- When changing network revision, retain the old complete view under a clear loading state until the new revision's line data is ready, then swap revision and its data together. Do not set the required catalogue input to null and destroy the map during loading.
- On line/direction changes, reset only dependent state: stop occurrence and a trip that does not belong to the new pattern. Keep search, comparison, panel visibility and map instance. Preserve camera unless the operator requests a fit or the new route is outside the view.
- Key/abort detail requests by revision and pattern. Ignore stale responses; retain existing caches only within their exact network revision.

**Accept when:** changing line, direction, trip or layer produces no document reload; browser Back restores the prior line/search; map and list do not flash blank; changing revision shows the pending state then swaps atomically; repeated stops cannot retain an invalid selection.

### O03-R — Connect actual movement to the refined workspace

**Goal:** let operators open a selected line's supported buses and follow a bus using O02 data.

- Reuse the existing `LiveFleetService`, authorized snapshot/delta projection, vehicle detail and `RouteMapComponent` animation guard.
- Link line details to the dedicated vehicle route and keep one selected vehicle synchronized across list, map and inspector. Display measured speed, observed time/freshness, route progress and next stop. Display estimates only with their eligible source and issue clock.
- Keep live line coverage explicit; all imported lines remain browsable, while movement only appears for supported patterns. Keep `Historique et replay` separate.

**Accept when:** snapshot and stream agree; reconnect/stale/paused states do not jump; no interpolation crosses trip/pattern/run identities; map pan exits follow; vehicle detail can be reopened by its stable URL; the UI states why a line has no live vehicles.

## Library research and recommendation

Research checked against primary project documentation on 2026-12-12. Install only in the ticket that needs the package.

| Library | Fit for CasaTransit | Recommendation |
| --- | --- | --- |
| **MapLibre GL JS** (already installed, `maplibre-gl` 6.21 line) | Already supplies the map, GeoJSON route/stop/vehicle sources, style layers, filtering, camera transitions and user map gestures. Official examples include live GeoJSON updates, vector/raster layers, symbol/icon layers and route animation. | **Keep and improve it.** The weak points are our screen design, overlay controls, source/coverage contracts and state boundaries—not inability of the renderer. Use its layers for the requested choices. |
| **Angular Router** (`@angular/router`, same Angular major) | Official Angular navigation/query-param handling; prevents full-page navigation and provides reactive URL state. It is not currently listed in `frontend/package.json`; selection is hand-maintained with `history.pushState`/`popstate`. | **Adopt for the F01-S state fix**, after a small route integration. This is a first-party Angular package, not a global state framework. |
| **Lucide Angular** (`@lucide/angular`, ISC) | Consistent, named Angular SVG controls for zoom, layer menu, fullscreen, target/recenter, bus and navigation. The existing map uses hand-authored toolbar SVGs and a generated generic terminal diamond. | **Small optional UI dependency.** Verify its current package compatibility with Angular 21 before installing. Use custom CasaTransit SVGs for the start/end route markers; generic icon libraries do not supply those semantics. |
| **Turf selected modules** (`@turf/along`, `@turf/nearest-point-on-line`) | Can place a point at distance along a line or report a nearest point and progress/distance metrics. | **Do not add for the current user-visible map work.** We already receive measured coordinates and ordered stop identity. Use Turf only if a qualified future ticket needs route progress/bearing from an actual sample; nearest point alone is unsafe for loops and parallel streets. |
| **deck.gl `TripsLayer`** | Specialized GPU-backed animated path layer for large trip histories; its documentation warns that timestamps are float32 and must be bounded/relative. | **Defer.** Current MapLibre layer handles the pilot fleet and bounded observation interpolation. Reconsider only after measured volume/performance proves it insufficient. It would add a renderer integration, not improve icon design or backend evidence. |
| **OpenLayers `VectorLayer`** | Capable vector-layer rendering, visibility and styling; supports alternate rendering strategies for large vector sets. | **Do not replace MapLibre.** It can solve similar map rendering work, but would require replacing the current component and retesting the basemap, overlays, controls and event handling without closing a specific capability gap. |
| **Angular CDK** | Reusable overlay/focus/drag primitives for custom panels and menus. | Use only if the revised compact layer menu or inspector resizing cannot be built cleanly with existing semantic HTML and CSS. No need for a component-library migration. |

Basemaps are separate from map engines. Keep the existing low-detail OSM/MapLibre path until provider rights, tile limits, Casablanca labels, attribution, API-key configuration and offline/error behavior are verified. The configured MapTiler satellite URL remains optional; no map renderer supplies the underlying commercial imagery by itself.

### Direction marks and route effects

Use MapLibre's native line-placed symbol layer for sparse direction marks. With `symbol-placement: line` and `icon-rotation-alignment: map`, MapLibre aligns the icon's x-axis with the line; therefore the source icon must point right (`→`) along its x-axis. A vertical up-arrow rotated by its x-axis reads as a tick, as the rejected screenshot showed. Keep intermediate stops as the original colored circles; use Lucide `MapPin` at the origin and `MapPinCheck` at the terminus.

Keep the existing GTFS line stroke. Use MapLibre `line-pattern` only for a future tested line-texture treatment; it repeats a supplied sprite but does not calculate or validate transit routing. `@maplibre/maplibre-gl-directions` is an interactive route-planning control and would route user endpoints rather than render our already-qualified GTFS pattern, so it does not belong in this catalogue. A tiny experimental `ml-line-animation` package can reveal a path with a moving dash, but it adds motion, has little adoption and is not needed for static direction. For credible road snapping/progress, use the exact network/pattern contract and qualified geometry; Turf helpers or deck.gl do not replace that evidence. The immediate arrow fix uses the current MapLibre renderer and Lucide icon data, with no extra mapping dependency.

## Verification for the implementation batch

- Use the actual Angular app and recorded, validated data. Build the main app after its changes; no broad engine/scientific tests for this UI batch.
- Capture the same chosen line in full-route view, close stop focus, schematic view, each overlay combination, unavailable shape, no active run and stale live context.
- Check direction/terminal/order consistency, map-list occurrence synchronization, stable URL/Back behavior, no full component teardown during loading, and camera persistence.
- Inspect desktop and 390px layouts, keyboard-only operation, focus return, screen-reader control names, reduced motion, tile failure and attribution.
- Run only relevant frontend/backend focused checks for changed behavior. Update `state.md` with actual results; do not mark N04/O03/F01 complete until their acceptance conditions pass.

## Primary research references

- [MapLibre GL JS Map API](https://maplibre.org/maplibre-gl-js/docs/API/classes/Map/) — layers, sources, style updates and map controls.
- [MapLibre examples](https://maplibre.org/maplibre-gl-js/docs/examples/) and [animate a point along a route](https://maplibre.org/maplibre-gl-js/docs/examples/animate-a-point-along-a-route/) — data/layer animation patterns; use CasaTransit observations as the clock and source.
- [Angular Router](https://angular.dev/guide/routing) and [query navigation](https://angular.dev/guide/routing/navigate-to-routes) — single-page routing and query parameters.
- [Lucide Angular package](https://github.com/lucide-icons/lucide/tree/main/packages/angular) — current package name and ISC license.
- [Turf `along`](https://turfjs.org/docs/api/along) and [`nearestPointOnLine`](https://turfjs.org/docs/api/nearestPointOnLine) — selective geometry helpers and returned progress fields.
- [deck.gl TripsLayer](https://deck.gl/docs/api-reference/geo-layers/trips-layer) — animated trip paths and timestamp precision caveat.
- [OpenLayers VectorLayer](https://openlayers.org/en/latest/apidoc/module-ol_layer_Vector-VectorLayer.html) — reviewed alternative renderer capability.
