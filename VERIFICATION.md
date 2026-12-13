# Fedora foundation verification — 2026-12-06

F00 checks were performed on the local project at `/home/zikom/casatransit-project/casatransit`, using one Codex agent. This verifies the starter, not transport features or scientific results.

## Tested environment and changes

- Oracle JDK 25.0.3 compiled the backend with Java release 21. Execution on a Java 21 VM was not separately tested.
- Node 24.19.0 / npm 11.17.0; the existing lock resolves Angular core 21.2.27, Angular build 21.2.32 and TypeScript 5.9.3. Added `frontend/.nvmrc` for the tested Node version.
- Python 3.13.17 was installed in isolated temporary tooling, with an ignored engine virtual environment. Added `engine/.python-version` and the resolved 21-package `engine/requirements-test.lock`. This is a foundation test lock, not the scientific model runtime.
- Added official Maven wrapper 3.3.4, pinned to Maven 3.9.11, because no global Maven was available. The wrapper download/build was exercised with isolated caches under `/tmp`.
- Docker Engine 29.6.1 / Compose 5.2.0. Pinned the downloaded PostgreSQL 17 and MongoDB 8.0 images by repository digest in Compose. Local random passwords are in ignored `infra/.env`, mode 0600; no credential values are recorded here.
- Initialized local Git on `main`; no remote configured. README now uses the wrapper, clean npm install and pinned Python test environment.

## Results

| Check | Evidence / result |
| --- | --- |
| Frontend clean install | `npm ci --cache /tmp/casatransit-npm-cache --no-audit --no-fund`: passed, 402 packages. npm reported pending dependency install-script approvals; the build succeeded without changing those permissions. |
| Frontend production build | `npm run build`: passed; output in ignored `frontend/dist/casatransit`. |
| Backend compile/module boundary test | Maven `test`, then generated-wrapper `package`: passed; 1 test, 0 failures/errors/skips. Boot 3.5.16 / Modulith 1.4.14 resolved successfully. |
| Python health test | `uv pip sync --python .venv/bin/python requirements-test.lock`, then `.venv/bin/python -m pytest -q`: 1 passed. One Starlette/AnyIO deprecation warning remains. A sandboxed test invocation stalled; the same test passed outside the restrictive sandbox. |
| Isolated databases | Compose app containers healthy on loopback PostgreSQL 55432 and MongoDB 37017; application volumes belong to `casatransit-dev`. |
| Flyway startup migration | Backend startup succeeded against the empty app database. SQL read confirmed migration version 1 successful and all 11 module namespaces present. A second startup against the pinned images reported no migration necessary and returned health UP. This creates namespaces only, not business tables. |
| Backend runtime | `GET http://127.0.0.1:8080/actuator/health` returned 200 with `status=UP`. |
| Engine runtime | `GET http://127.0.0.1:8000/health` returned no computational capabilities, models not loaded, simulation not ready. `/docs` returned 404. |
| Frontend/proxy smoke check | Angular served `/` on 4200 and proxied `/actuator/health` to the backend, returning `UP`. Direct and proxied staff requests remained denied (401/403). This was an HTTP smoke check, not a browser interaction or visual review. |
| Research isolation | Existing `bus-mongo` container remained running on loopback 27017. Its database was not accessed, imported, modified or reset. |
| JSON syntax | All four JSON contract/schema/example files parsed. Full OpenAPI/JCS/semantic validation was not run in F00. |

The three application processes launched for smoke testing were stopped afterward. App database containers remain available with persistent volumes. Temporary tooling/caches and smoke logs are under `/tmp`; after cleanup or reboot, recreate the engine environment using the README rather than relying on the temporary Python executable. No system runtime was replaced.

## Remaining implementation and verification

No staff login, GTFS import, line catalogue/detail, SUMO execution, XGBoost inference or observed analytics exists yet. F01 needs concrete visual review; F02 needs actual feed/archive/model locations and qualification. Model compatibility, scientific parity, WebSocket behavior, recovery, permissions beyond the starter deny policy and end-to-end operator behavior remain future-ticket checks. No production deployment or readiness is claimed.

## Original packaging report (historical)

The statements below describe the cloud package before these Fedora checks, not the current local verification status.

- Python health test: **1 passed** (installed FastAPI 0.128.2, Uvicorn 0.48.0; Python 3.13.5). Confirms that health does not advertise unimplemented simulation/model capability and those endpoints are absent.
- All included JSON/YAML files and Maven XML parse. Both contract JSON Schema examples pass Draft 2020-12 structural checks. Operation inventory: {'application.openapi.yaml': 19, 'ingestion.openapi.yaml': 5, 'engine.openapi.yaml': 9}. Full OpenAPI validation, JCS checks and semantic behavior not verified.
- All copied Markdown documents byte-identical to source files at packaging time. No notebook or research database dump copied.
- Java 21 and Node 22.16 are present in the authoring environment. Maven and Docker are not installed; npm dependencies were not installed. Maven dependency resolution, Java compilation and tests, Angular build/runtime, actual Flyway migration, database health, Docker image pulls and local integration are **not tested**. No actual project deployment or new MongoDB access occurred.
- The selection of Boot 3.5.16/Modulith 1.4.14 follows the documented 3.5/1.4 compatibility family; exact artifacts and dependencies need resolution on target. Angular 21 supports Node 22.12+ and TS 5.9; commit the generated package lock after successful local install. Compose images have major/minor tags, not verified digests.
- This is a scaffold with local-only health interfaces, no scientific or business endpoints. Existing scientific scripts and artifacts remain separate. Security policy beyond deny-by-default and health is not implemented. Initial Mongo credentials are dev-only and should be replaced by a scoped account before feature integration.


## F02 filtering and F03 staff access — 2026-12-06

- Historical filter: 2 pytest tests passed; source preserved, exclusions documented. Official validator 9.0.1 reports zero ERROR notices for the derived feed, with remaining quality/expiry warnings documented in engine/evidence/README.md.
- Backend `./mvnw package`: 6 tests passed (5 staff access integration tests using isolated PostgreSQL/Testcontainers plus Modulith boundaries). Tests cover anonymous/CSRF/unknown-field boundaries, session rotation, stale CSRF rejection, permission denial with valid CSRF, logout invalidation/audit, generic wrong/oversized-password errors, disabled session revocation and non-overwriting bootstrap without approval grants.
- Angular `npm run build`: passed. Real application Flyway V2 startup passed. HTTP through Angular proxy: anonymous me 401, CSRF 200, bootstrap login/profile 200, logout 204 and subsequent me 401.
- Browser reviewed desktop 1280px and mobile 390px after reload. Keyboard submitted invalid credentials; French error appeared, controls re-enabled and password cleared. Successful login/logout verified over real HTTP, not claimed as a successful browser interaction test.
- Local development only: sessions are in memory, no account management/reset UI or distributed session store. No WebSocket feature exists yet; subscription authorization must be tested in O02. No GTFS import, current schedule, SUMO/model execution or fully qualified geometry is claimed.

## F03 frontend organization — 2026-12-06

- `npm run build` passed after extracting the app shell, login component and session service. `git diff --check` passed. Authentication requests now exist only in the session service; the shell retains the health request. No packages, backend contracts, database migrations or styles changed in this refactor.
- Browser checks used the production build with a temporary loopback API fixture, not real application credentials. Required inputs prevented empty submission; keyboard login with invalid credentials displayed the existing French message and cleared the password. With a three-second login delay, repeated Enter produced one login request and disabled controls. Successful login survived reload; health feedback worked. Failed logout preserved the signed-in view and displayed an error; successful logout returned to login. Logging in again cleared the previous logout notice. Backend 503 responses on restoration and CSRF acquisition produced safe feedback and cleared the submitted password.
- Reviewed the rendered login at desktop 1280px and mobile 390px, including mobile error and signed-in views. The temporary fixture was stopped after checks. Real backend/database integration tests were not rerun because this work changes only frontend organization; their earlier F03 results remain recorded above. No catalogue implementation or new feed qualification is claimed.


## F01 Lignes design preview — 2026-12-06

- `npm run build` and `npm run build:design` passed. The default bundle has no design-data fetch and does not copy the fixture; authentication code was not changed by this preview work. No new npm dependency was installed.
- Local fixture checks passed for 62 unique bus routes, ordered stop occurrence sequences and L033 reverse-direction departure. Source JSON remains ignored; generated content is historical and not qualified for current schedules, geometry, pilot compatibility or publication.
- Browser review at desktop 1440px and mobile 390px: search by L033 and L082, accent-insensitive airport search, no-results/clear recovery, itinerary sorting, line selection, stop selection, reverse-variant stop reset and mobile detail-heading focus. Mobile had no horizontal page overflow. Source/expiry and unavailable arrivals remain visible.
- MapLibre, Turf, deck.gl, basemap alternatives and tracking behavior were documented against primary upstream references, not installed or executed. The three supplied screenshots are internal inspiration, not shipped UI assets. Preview instructions and font licensing are in frontend/design/README.md.

## N01 catalogue backend

The focused PostgreSQL integration test and Spring Modulith boundary test passed. The integration test runs the local MobilityData 9.0.1 CLI against a tiny synthetic feed. It verifies bus-only catalogue results, rejection of contradictory stop times, idempotent reimport, stable line IDs across revisions and preservation of earlier revisions. It also checks pagination and anonymous, forbidden, bad-request and missing-revision responses. The final backend package and OpenAPI YAML checks passed.

Rerun the focused tests from backend/ with `./mvnw -Dtest=NetworkCatalogueTest,ModuleStructureTest -Dgtfs.validator.jar=/absolute/path/to/gtfs-validator-9.0.1-cli.jar test`. Set DOCKER_HOST if your Docker installation uses a custom socket. OneBusAway GTFS 1.4.18 is pinned, uses Apache-2.0 and runs with the application logging provider. The Casablanca feed remained in evidence staging.


## Signed-in catalogue integration and control refinement

Both Angular builds passed. Browser checks with an isolated API fixture covered successful login, imported line rendering, absence of invented patterns/dates, custom picker arrow navigation and logout. Actual local backend import reran the canonical validator and OneBusAway reader on the supplied filtered archive. An authenticated HTTP check returned all 62 unique Casablanca route IDs. Current local frontend at 4201 uses a temporary proxy file targeting backend 8081. No end-to-end SUMO or model execution was performed.

## Historical route and timetable — 2026-12-07

- The focused Java suite passed `NetworkCatalogueTest` and `ModuleStructureTest`. It verified preview before confirmation, checksum mismatch rejection, confirmation retry, fixed revision identity, exception-only service, repeated stop occurrences, and a 24:10 service-day arrival.
- The real Casablanca revision retained its ID and 62 lines after timetable and pattern import. Authenticated requests returned L005 with two patterns, including one with 792 shape points, 23 stops and 25 departures on the first page for 2026-05-08. The current date returned no trips. L001 exercised the missing-shape response.
- A locked `npm ci` and Angular production build passed. Browser checks with real API responses and fixture sign-in verified reload and Back, L005's street map and route, the selected stop's 05:31 arrival, the missing-shape view, and a 390px viewport without horizontal overflow. The worker and street map rendered with the worker served by Angular. A deliberate tile outage and overlapping map-stop selection remain open.
- The [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/) was checked for the local interactive basemap. Tiles load directly from the provider, use normal browser caching, and show attribution in the map caption.
- The authenticated multipart upload of the same Casablanca archive returned a validation preview before committing. Confirmation and its retry returned the original revision ID and left the revision list unchanged.
