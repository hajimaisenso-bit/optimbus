# Implementation Plan - Fix Dev Server and Angular Build

## Steps
1. **Fix package.json build scripts**: Update root `package.json` build scripts to correctly invoke Angular CLI from `frontend/node_modules/.bin/ng`.
2. **Install Frontend Dependencies**: Run `install_applet_dependencies` to ensure Angular build tools are fully available.
3. **Verify Applet Compilation & Server Start**: Run `compile_applet` and test the dev server startup.
