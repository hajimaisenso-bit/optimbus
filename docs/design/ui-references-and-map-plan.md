# CasaTransit — UI references and map implementation direction

2026-12-06 · Working design direction. These images inform interaction and layout; they do not approve a final screen or establish operational data.

## User-supplied visual references

Original URLs and full authorship/licensing were not supplied. Copies below preserve the supplied bytes for internal design review. Do not ship their branding, screenshots or map imagery as application assets. Keep CasaTransit's graphite, warm-white and transit-yellow identity.

### Route workspace — FieldServicely-labelled image

![Route list beside a large geographic workspace](references/fieldservicely-route-workspace.webp)

Adopt the list/map relationship, readable route outline and controls beside the working surface. Avoid its oversized outer frame, unrelated management navigation and numerous pill buttons. CasaTransit selects a bus line and its exact pattern; field-service job optimization is a different workflow.

### Route analysis — Optibus-labelled image

![Ordered stops, geographic route and contextual analysis panel](references/optibus-route-analysis.png)

Adopt the synchronized stop ladder, quiet basemap, explicit direction and contextual inspector. Keep boarding/alighting and segment analysis for a later ticket with qualified inputs. Do not invent passenger demand, crowding or colored performance segments to reproduce the screenshot.

### Bus inspection — tablet map image, author unverified

![Selected bus, next-stop information and ordered stop inspector](references/bus-map-inspector.webp)

Adopt compact vehicle labels, a selected-bus inspector and a route-stop view linked to the map. Prefer the existing side inspector over multiple overlapping popups. Show vehicle identity, current line/direction, next stop, estimate source and observation age. Distinguish schedule deviation from prediction error and never calculate either without matching evidence.

## CasaTransit visual and interaction rules

- Start with the existing searchable directory and stop inspector. Add the map to line detail after qualified geometry is available; preserve the stop list when the map cannot load.
- On desktop, use a compact route/pattern selector, a large quiet map and one contextual inspector. On mobile, prioritize the selected line and ordered stops; switch to a map view without losing selection.
- Use Manrope, strong line-number blocks, thin separators, restrained corners and yellow for selection. Do not copy screenshot colors or vendor navigation. No filler charts, fake notification counts, decorative map streets or unimplemented toolbar buttons.
- Geographic route view and schematic stop view show the same selected occurrence. Live simulation and replay are separately labelled modes with separate contexts and clocks, never map-style choices.
- Initial basemap: light, low-detail cartography. Add a high-contrast/streets alternative from the same provider once attribution, font/sprite rights and Casablanca label coverage are checked. Dark and satellite views are later options, not required to make the first map work.
- Labels and route arrows must remain legible over the basemap. Use a contrasting route casing, round joins and a selected-route emphasis; fade other routes. Avoid using status colors as decorative route colors.

## Library assessment and decision

These are recommendations checked against primary documentation on 2026-12-06. Angular is installed; the mapping libraries below are not yet installed or locally qualified. Install and pin a package only in its implementation ticket.

| Tool | Decision | Concrete use and boundary |
| --- | --- | --- |
| [MapLibre GL JS](https://maplibre.org/maplibre-gl-js/docs/API/classes/Map/) | First map renderer, N04/O03 | Vector route/stop layers, clickable vehicle symbols, fit-to-route and optional vehicle-follow. Wrap the map lifecycle in one Angular component; dispose listeners and WebGL resources on teardown. No separate React mapping stack. |
| [Selected Turf utilities](https://turfjs.org/docs/api/nearestPointOnLine) | Add only needed functions | Distance/bearing, position along a qualified line and diagnostic nearest-point projection. Nearest-point alone is not route matching: loops, nearby parallel roads and repeated stops require pattern/occurrence and progress evidence. Preserve the raw observation. |
| [MapLibre route animation example](https://maplibre.org/maplibre-gl-js/docs/examples/animate-a-point-along-a-route/) | Study/adapt rendering, not its synthetic movement | Use the existing observation clock, not the example's arbitrary frame progression. Never copy old CDN dependency versions from an example into the app. |
| [MBTA Skate](https://github.com/mbta/skate) | Dispatcher interaction reference | Study route ladders, vehicle selection and operational inspection. Reuse our Angular/domain architecture; do not deploy its separate application stack. |
| [OpenMapTiles styles](https://openmaptiles.org/) | Basemap style candidates | Evaluate a light/low-detail style and a streets alternative. A style is not a hosted tile service or an unrestricted usage grant; choose provider, attribution and fallback before implementation. |
| [PMTiles / Protomaps](https://docs.protomaps.com/pmtiles/) | Optional later basemap delivery | Potential locally hosted Casablanca archive with HTTP Range support. Tile data, glyphs, sprites and their terms still need qualification. This is not a live-vehicle store. |
| [deck.gl TripsLayer](https://deck.gl/docs/api-reference/geo-layers/trips-layer) | Defer until measured need | Useful for large animated trajectory sets; unnecessary for the initial pilot. Its timestamps have float32 precision constraints: use bounded relative time if adopted. |
| [Valhalla Meili](https://valhalla.github.io/valhalla/contributing/architecture/meili/algorithms/) | Future noisy-GPS matching option | Consider only when actual GPS matching is required. Existing SUMO road/path identity and qualified GTFS shapes take priority for the pilot; no additional routing service now. |

Drawing the bus route, matching observations to that route, and calculating a new shortest driving route are different tasks. Do not replace a published bus pattern with a generic shortest-path result to make it look cleaner. Bad geometry must be flagged and qualified, not cosmetically smoothed across wrong streets.

## Movement and map acceptance checks

1. Feed/run/pattern/vehicle identity comes from Spring. Simulation observations originate in the existing SUMO/TraCI pipeline; the map library supplies no tracking data.
2. Render snapshot plus ordered updates through the existing O02 contract. Keep a single selected vehicle/stop shared by the map, list and inspector. Fit-to-route is explicit; following a bus must not fight deliberate user panning.
3. Animate only within a bounded pair of valid observations for the same vehicle/run/pattern. When route progress is unavailable, gaps are too large or the clock is paused, stop interpolation. Keep measured/interpolated positions distinguishable and never extrapolate a bus indefinitely.
4. Use the replay cursor for archived movement and the simulation clock for live simulated movement. Heartbeat age uses wall time. Seek, direction changes, reconnects and epoch changes clear incompatible state before restoring a snapshot.
5. Keep selection and application overlays when switching basemaps. MapLibre style changes can rebuild the style: restore sources/layers/icons through its documented lifecycle or style transformation and test repeated switches.
6. Test loops and repeated stops, overlapping routes, empty vehicle sets, stale/disconnected observations, unavailable geometry, tile failure, reduced motion, keyboard access and mobile inspection. No map connection must leave the stop list unusable.

## Delivery sequence

- **F01 now:** review the implemented local Lignes preview, these references and the identity in DESIGN.md. It uses source-derived historical labels/stop sequences, not fabricated buses. Review is still pending.
- **F02/N01:** finish the catalogue-specific source checks and import the versioned network. SUMO/model qualification remains separate.
- **N02/N03:** connect the reusable catalogue component to a reviewed backend view model and stable detail routing; expose exact stop occurrences and qualified geometry.
- **N04:** add MapLibre, a qualified basemap and synchronized route/stop selection. Prove one real historical pattern before adding map styles.
- **O02/O03:** connect verified observations and the bus inspector; add bounded movement, stale states and replay/live clock tests. No cosmetic live dots before this integration.

## Poste de contrôle handoff for O03

- Keep the sidebar navigation and use the full workspace height for MapLibre. Make lines and vehicles searchable beside the map. Collapse the list and the selected-item inspector independently. On narrow screens, open them over the map and restore keyboard focus when they close.
- Share the operating run, selected pattern, stop occurrence and vehicle across map symbols, results and inspectors. Keep the camera and selection stable when telemetry arrives or the basemap switches. Fit and follow are explicit actions. Panning exits follow.
- A line inspector links to the existing line detail. A vehicle inspector links to a dedicated vehicle detail with measured speed, the last observed stop departure, the observed terminus departure, and the next stop. Use actual stop occurrences for route progress, including repeated stops. Show estimates with their source and time when P01/P02 supply them.
- Use Google AI Studio only for interaction references. Begin O03 with Better Interface to audit the current screens, then use Impeccable to design the workspace and Emil Design Engineering to refine focus, panels and interaction motion.
