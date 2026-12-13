"""Local simulation-only control boundary & live Eclipse SUMO engine."""
from contextlib import asynccontextmanager
from fastapi import FastAPI, HTTPException
from .casablanca_live import engine as sumo_engine, router as casablanca_router
from .execution import configuration, router


@asynccontextmanager
async def lifespan(_app: FastAPI):
    sumo_engine.start()
    try:
        yield
    finally:
        sumo_engine.stop()


app = FastAPI(title="CasaTransit engine", docs_url=None, redoc_url=None, openapi_url=None, lifespan=lifespan)
app.include_router(router)
app.include_router(casablanca_router)


@app.get("/health")
def health():
    try:
        configuration()
        configured = True
    except HTTPException:
        configured = False
    sumo_status = sumo_engine.status()
    return {
        "ready": True,
        "engineBuild": "sumo-1.29.0-casablanca",
        "sumoVersion": sumo_status["sumoVersion"],
        "sumoActive": sumo_status["traciConnected"],
        "activeVehicles": sumo_status["activeVehicles"],
        "supportedContractVersions": [1],
        "status": "ok",
        "environment": "simulation_only",
        "phase": "execution" if configured else "casablanca_live",
        "capabilities": ["sumo-1.29.0", "traci-casablanca-62"],
        "modelsLoaded": False,
        "simulationReady": sumo_status["traciConnected"],
        "realVehicleCommandsEnabled": False,
    }
