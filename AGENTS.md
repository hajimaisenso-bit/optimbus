# CasaTransit

- Read `state.md` first. Then read the assigned ticket in `implementation-plan.md` and its named specs. Update the ledger at the end of an implementation session.

- Read `DESIGN.md` before editing the frontend. The first milestone is the Lignes catalogue and line detail.
- Use the specifications under `docs/` and the OpenAPI contracts under `contracts/` for domain and integration decisions. See `docs/transport-lignes-milestone-v0.1.md` for the milestone plan and `docs/casatransit-implementation-handoff-v0.1.md` for dependency choices.
- Keep the Casablanca feed catalogue, SUMO pilot coverage, replay observations, and qualified ETA sources explicit in the interface.
- Project skills live under `.agents/skills/`. Use Impeccable for frontend design and review. Apply Ponytail to keep implementation small and Caveman to keep work updates concise.
- Run `npm ci` in `frontend/` for a clean install. Verify frontend changes with `npm run build`.
