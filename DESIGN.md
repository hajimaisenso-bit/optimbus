# CasaTransit design direction

## First task

Find a Casablanca bus line, choose its direction, locate an upcoming stop, and explain the source of its arrival estimate. The first usable flow is **Lignes → Fiche de ligne**. The previous fixture demo is a reference for interactions only. The signed-in catalogue uses the imported historical network. Its line detail includes scheduled departures and a geographic view when the GTFS shape passes the stop-order check.

## Screen structure

- **Lignes** uses a searchable directory with line number, destination or termini where available, and a clear indicator for lines with replay coverage. Its scope is the verified feed that we actually import.
- **Fiche de ligne** makes the geographic map the main surface. The line directory, direction controls and ordered stops sit in a compact inspector. The map shows the chosen direction as one solid GTFS trace per line. Where no trace qualifies, show the source stop markers and its trace status. Keep comparison colors in the legend and open stop details through activation on the map or ordered stop list. The navigation rail remains visible on desktop. Keep the map toolbar in view on desktop, with Plan and Contraste available locally. Put stop details in the side inspector, above the stop ladder.
- The stop detail displays the expected arrival, reference time, and source. Use clear states for scheduled, historical, model forecast, and unavailable. Keep the simulated context visible when playing a SUMO archive.
- On smaller screens, show the map first and stack the line and stop inspector below it. Keyboard users can reach the same controls and details from the list.

## Visual direction

Use a transit information system as the reference. Line numbers and destination names carry the hierarchy. Use graphite text on warm white, with transit yellow for selection and actions. Give route colors a readable text or shape cue. Use tabular digits for times. Give the map and stop diagram the space they need.

## Review criteria

| Cut | Use in CasaTransit |
| --- | --- |
| Identical rounded cards, nested panels, and large KPI tiles | Directory rows and a single route workspace organized around the operator's task |
| Decorative eyebrow labels, redundant pills, numbered sections and glow effects | Plain headings and labels only where they carry navigation, status, or data provenance |
| Gradient text, glass panels, accent stripes and low-contrast captions | Solid surfaces, readable typography and a visible focus or selection state |
| Synthetic map detail, moving dots without valid positions, and impressive-looking ETA values | Verified geometry, replay controls tied to observations and source-labelled arrivals |
| Generic AI sparkle, chatbot or analytics widgets | The next-stop prediction in context, with a timestamp and an unavailable state |

Review at desktop and mobile widths. Follow the complete task with a keyboard. Check that changing direction updates stops, map, and estimates together, and that replay can pause or seek without stale positions. Review the actual render before accepting any visual pass.

Research references: [Impeccable craft floor](https://github.com/pbakaus/impeccable/blob/2c8eadfe116fd49e53ac8bc7e0b90495758335e5/.agents/skills/impeccable/reference/craft-floor.md) and [Nielsen Norman Group, State of UX in 2026](https://www.nngroup.com/articles/state-of-ux-2026/).


## Identity implemented in the first preview

The identity is a contemporary transport atlas: information-dense where the task needs it, calm elsewhere. Its signature is the shared selection between line-number rows and an ordered stop ladder; the map will extend the same selection when geometry qualifies. It is an operator workspace, not a marketing dashboard.

| Element | Decision |
| --- | --- |
| Typography | Self-hosted Manrope variable font for the preview; tabular route numbers. License is retained with the font. |
| Palette | Graphite #20262B, warm canvas #F6F7F5, white surfaces, transit yellow #F5C400 for selection; pale yellow #FFF7D5 for the selected row. |
| Hierarchy | Compact wordmark/context bar, 28–32px page title, strong route-number blocks, one directory and one inspector. No KPI-card row. |
| Controls | Native search and buttons with a shared styled disclosure picker for sorting and direction. Use a visible selected option, keyboard focus and 44px option targets. |
| Density | Thin separators, restrained 4–7px corners, no decorative shadows. Scoped catalogue styles; no global theme rewrite of authentication. |
| Motion | Short selection transitions, reduced-motion support. Bus motion waits for verified observation integration. |
| Responsive behavior | Side-by-side directory/inspector on desktop; stacked sections below 900px, no rail below 540px. Selecting a line on narrow screens moves keyboard focus to its detail heading. |

Working implementation: `frontend/src/app/catalogue/`. Preview instructions and font attribution: [frontend/design/README.md](frontend/design/README.md). Preview at http://127.0.0.1:4300 when started locally. Its source-derived fixture stays out of Git and out of the default application build. The Archives du réseau disclosure shows the feed dates and explains expired schedules and unavailable arrivals.

## Reference index and map direction

See [UI references and map plan](docs/design/ui-references-and-map-plan.md) for the three images supplied by the user, the details to adopt/avoid, and the MapLibre/Turf/Skate assessment. Images are kept in `docs/design/references/` as internal inspiration, not product assets or approved third-party branding. These references supplement the CasaTransit identity; they do not authorize copying the screenshots or inventing their analytics.

The current preview covers catalogue search, sorting, line/variant selection and ordered stops. Geographic maps, timeline playback, live bus inspection and ETA source evaluation remain later acceptance checks. A functioning preview is not approval of the finished design.

## Poste de contrôle

The staff operations workspace extends the existing transit map. The map fills the central pane, with a searchable directory and one independently collapsible inspector. The full catalogue remains accessible, and live coverage follows the active Spring simulation. On narrow viewports the map precedes the directory and vehicle details. A dedicated vehicle URL preserves selection and shows confirmed departures, measured speed, modeled occupancy and ordered stop progress. Vehicle transitions interpolate only between nearby observations for the same trip and stop when the feed becomes stale or the operator requests reduced motion. The control center labels arrival estimates as unavailable until model qualification.
