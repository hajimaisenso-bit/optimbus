# F01 visual review

F01 is open for product and visual acceptance. Open [the preview](index.html) to review the expandable shell, 62-line catalogue, L033 detail and control center. The console design uses a graphite sidebar, white work surfaces, warm map colors and yellow for selection. The selected route, stop and vehicle guide the reading order. Use the panel controls or keyboard sliders to change the control center layout.

The prototype uses the imported historical GTFS and one recorded 73B frame. The earlier Google AI Studio prompt and art direction were available, along with the current Angular screenshots. The generated AI Studio application was unavailable in the project files. The L033 detail is the representative proposed flow. Durations in the catalogue are scheduled for a representative imported trip. Operator forecasts and qualified historical averages remain unavailable.

The operating patterns came from [MBTA Skate](https://tid.mbta.com/case-study-skate/) for route inspection, [Swiftly](https://www.goswift.ly/proactive-operations) for timely context and playback, and [Samsara](https://www.samsara.com/products/telematics/gps-fleet-tracking) for selection across a fleet list and map. The preview uses OpenStreetMap with attribution and a quieter color treatment. Production basemap selection remains part of the visual review.

| Existing screen | Proposal | Operator benefit |
| --- | --- | --- |
| Icon rail and wrapped labels | Grouped sidebar with keyboard collapse | Find a workspace by name and give the map more space when needed |
| Network catalogue dominated by map | Searchable table with a separate map view | Compare terminuses, planned durations and coverage before opening a line |
| Line navigation and inspection share one surface | Dedicated route header and six categorized tabs | Shift between route, timetable and operational evidence while retaining the selected line |
| Vehicle list and facts compete with map | Independently collapsible, keyboard-resizable panels | Keep the map legible while inspecting a vehicle |
| Vehicle movement in frequent updates | Preserve selection and interpolate only between nearby observations | Avoid jumps across runs and respect reduced motion |

## Service states for Angular implementation

| State | Context bar and workspace |
| --- | --- |
| Empty | Aucune simulation en cours. Keep the catalogue and recorded service accessible. |
| Running | Simulation en cours. Show simulated clock, observation freshness and active coverage. |
| Paused | Simulation en pause. Freeze clock and markers when the authoritative service reports a pause. |
| Stale | Positions anciennes. Keep last confirmed observations and stop follow animation. |
| Finalizing | Validation de l’enregistrement. Keep the last clock and make replay availability explicit. |
| Completed | Enregistrement validé. Open the recorded service in historical replay. |
| Failed | Simulation interrompue. Show the reason and any qualified partial evidence. |
