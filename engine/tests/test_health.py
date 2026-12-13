from fastapi.testclient import TestClient
from app.main import app

def test_foundation_is_not_ready_for_computation():
    c = TestClient(app)
    data = c.get('/health').json()
    assert data['phase'] == 'foundation'
    assert not data['simulationReady'] and not data['modelsLoaded']
    assert not data['realVehicleCommandsEnabled']
    assert c.post('/v1/eta', json={}).status_code == 404
    assert c.get('/docs').status_code == 404
