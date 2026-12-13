# Local Lignes design preview

This separate Angular entry point exercises reusable catalogue components without changing the authenticated application or pretending the backend import exists. It is a review artifact for F01, not completed N01/N02/N04 work.

From the repository root:

```bash
python3 frontend/design/prepare_data.py
cd frontend
npm run preview:design
```

Open http://127.0.0.1:4300. `npm run build:design` checks the preview; `npm run build` checks the actual application. No additional npm dependency is required. Default builds do not serve the preview or copy its historical fixture.

The preparation script reads the separately filtered, local historical ZIP under engine/artifacts. It preserves route names and ordered repeated stop occurrences and derives variants by direction, shape identity and stop sequence. It skips trips with fewer than two stops when choosing variant examples. Counts and identity reflect this local fixture, not today's service or qualified simulation support. Generated JSON is ignored by Git because data reuse terms remain unresolved. Do not publish the preview/data until those terms are qualified.

The catalogue component takes typed view data through an Angular input; its local design model is not an implemented backend DTO. Production integration should adapt the reviewed backend contract once, rather than copy the component or create another authentication/data stack.

Manrope is self-hosted for this preview. Source: Google Fonts, https://github.com/google/fonts/tree/main/ofl/manrope, retrieved 2026-12-06. SIL Open Font License 1.1 is included beside the font in assets/fonts/OFL.txt. Unmodified font SHA-256: `3ae11c49db0455a3cc33e37d380f20fdb8c7f8b41dc07625c177e3d87a9d6ae6`. No vendor logo or map image was copied into the UI.
