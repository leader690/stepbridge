import importlib
import json
import os
import sys

import pytest

TOKEN = "t" * 40
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))


@pytest.fixture()
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("STEPBRIDGE_API_TOKEN", TOKEN)
    monkeypatch.setenv("STEPBRIDGE_DB", str(tmp_path / "t.sqlite3"))
    import main
    importlib.reload(main)
    from fastapi.testclient import TestClient
    with TestClient(main.app) as c:
        yield c


H = {"Authorization": f"Bearer {TOKEN}"}
ROW = {"date": "2026-12-18", "steps": 8000, "walking_distance_m": 5600.5, "source": "Health Connect"}


def test_health_open(client):
    assert client.get("/health").json()["ok"] is True


def test_docs_disabled(client):
    assert client.get("/docs").status_code == 404
    assert client.get("/openapi.json").status_code == 404


def test_auth_required(client):
    assert client.post("/v1/activity/daily/batch", json=[ROW]).status_code == 401
    assert client.post("/v1/activity/daily/batch", json=[ROW], headers={"Authorization": "Bearer wrong"}).status_code == 401
    assert client.get("/v1/activity/daily?from=2026-12-01&to=2026-12-31").status_code == 401


def test_batch_roundtrip_and_upsert(client):
    assert client.post("/v1/activity/daily/batch", json=[ROW], headers=H).json() == {"saved": 1}
    updated = dict(ROW, steps=9000)
    client.post("/v1/activity/daily/batch", json=[updated], headers=H)
    r = client.get("/v1/activity/daily?from=2026-12-01&to=2026-12-31", headers=H).json()
    assert r["activities"] == [updated]


def test_validation(client):
    bad = dict(ROW, steps=-1)
    assert client.post("/v1/activity/daily/batch", json=[bad], headers=H).status_code == 422
    assert client.get("/v1/activity/daily?from=2026-12-31&to=2026-12-01", headers=H).status_code == 400
    assert client.post("/v1/activity/daily/batch", json=[ROW] * 401, headers=H).status_code == 400


def test_kotlin_json_format_accepted(client):
    # exact compact shape produced by Uploader.toJson in the app
    body = '[{"date":"2026-12-19","steps":3200,"walking_distance_m":2.0,"source":"Health Connect"}]'
    r = client.post("/v1/activity/daily/batch", content=body, headers={**H, "Content-Type": "application/json"})
    assert r.status_code == 200


def _mcp(client, path, payload, headers=None):
    h = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"}
    h.update(headers or {})
    return client.post(path, content=json.dumps(payload), headers=h)


INIT = {"jsonrpc": "2.0", "id": 1, "method": "initialize",
        "params": {"protocolVersion": "2025-03-26", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}}}


def test_mcp_auth_and_tools(client):
    client.post("/v1/activity/daily/batch", json=[ROW], headers=H)
    assert _mcp(client, "/mcp", INIT).status_code == 401
    assert _mcp(client, "/t/wrong/mcp", INIT).status_code == 401
    assert _mcp(client, "/mcp", INIT, H).status_code == 200
    r = _mcp(client, f"/t/{TOKEN}/mcp", {"jsonrpc": "2.0", "id": 2, "method": "tools/list"})
    names = {t["name"] for t in r.json()["result"]["tools"]}
    assert names == {"get_daily_activity", "get_latest_activity"}
    r = _mcp(client, f"/t/{TOKEN}/mcp", {"jsonrpc": "2.0", "id": 3, "method": "tools/call",
             "params": {"name": "get_daily_activity", "arguments": {"from_date": "2026-12-01", "to_date": "2026-12-31"}}})
    text = r.json()["result"]["content"][0]["text"]
    assert json.loads(text)["activities"][0]["steps"] == 8000


def test_throttle(client):
    for _ in range(20):
        client.get("/v1/activity/daily?from=2026-12-01&to=2026-12-31", headers={"Authorization": "Bearer x"})
    assert client.get("/v1/activity/daily?from=2026-12-01&to=2026-12-31", headers=H).status_code == 429


def test_weak_token_rejected(monkeypatch):
    monkeypatch.setenv("STEPBRIDGE_API_TOKEN", "short")
    import main
    with pytest.raises(RuntimeError):
        importlib.reload(main)
    monkeypatch.setenv("STEPBRIDGE_API_TOKEN", TOKEN)
    importlib.reload(main)
