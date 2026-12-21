import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import server  # noqa: E402
from test_server import run_client  # noqa: E402


class Clock:
    def __init__(self):
        self.t = 1000.0

    def __call__(self):
        return self.t


def make_hub(tmp_path, voice_token="worker-secret"):
    hub = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents",
                     voice_token=voice_token)
    hub.voice_clock = Clock()
    hub.voice.now = hub.voice_clock
    hub.voice.mono = hub.voice_clock
    return hub


def bearer(token):
    return {"Authorization": f"Bearer {token}"}


async def parent_headers(client):
    token = (await (await client.post("/api/school/login", json={"passcode": "parents"})).json())["token"]
    return bearer(token)


ASK = {"text": "What is for dinner?", "person": "Sally"}


def test_auth_separation(tmp_path):
    hub = make_hub(tmp_path)

    async def check(client):
        parent = await parent_headers(client)
        worker = bearer("worker-secret")
        # Parent token: ask/status/stop yes, next/reply no.
        resp = await client.post("/api/voice/ask", json=ASK, headers=parent)
        assert resp.status == 200
        job_id = (await resp.json())["id"]
        assert (await client.get(f"/api/voice/status/{job_id}", headers=parent)).status == 200
        assert (await client.post("/api/voice/stop", headers=parent)).status == 200
        assert (await client.get("/api/voice/next", headers=parent)).status == 401
        assert (await client.post("/api/voice/reply", json={}, headers=parent)).status == 401
        # Voice token: next/reply and a few read/add calls, nothing else.
        assert (await client.get("/api/voice/next", headers=worker)).status == 200
        reply = {"id": job_id, "status": "done", "reply": "Pasta"}
        assert (await client.post("/api/voice/reply", json=reply, headers=worker)).status == 200
        for method, path in [("GET", "/api/items"), ("GET", "/api/weather"), ("POST", "/api/dinner"),
                             ("POST", "/api/chores"), ("POST", "/api/memos"), ("POST", "/api/shopping"),
                             ("POST", "/api/lights/goodnight")]:
            resp = await client.request(method, path, headers=worker, json={} if method == "POST" else None)
            assert resp.status != 401, path
        for method, path in [("GET", "/api/school"), ("POST", "/api/phone/register"),
                             ("POST", "/api/location"), ("GET", "/api/locations"),
                             ("GET", "/api/lights"), ("GET", "/api/shopping"),
                             ("POST", "/api/focus"), ("GET", "/api/push/key"),
                             ("POST", "/api/chores/abc/done"),
                             ("POST", "/api/voice/ask"), ("POST", "/api/voice/stop"),
                             ("GET", f"/api/voice/status/{job_id}")]:
            resp = await client.request(method, path, headers=worker, json={} if method == "POST" else None)
            assert resp.status == 401, path
        # No token at all.
        assert (await client.get("/api/voice/next")).status == 401
    run_client(hub, check)


def test_unset_voice_token_returns_503(tmp_path):
    hub = make_hub(tmp_path, voice_token="")

    async def check(client):
        for resp in (await client.get("/api/voice/next", headers=bearer("anything")),
                     await client.post("/api/voice/reply", json={}, headers=bearer("anything"))):
            assert resp.status == 503
        # An empty token must not unlock the worker-only calls either.
        assert (await client.get("/api/items", headers=bearer(""))).status == 401
    run_client(hub, check)


def test_validation(tmp_path):
    hub = make_hub(tmp_path)

    async def check(client):
        parent = await parent_headers(client)
        for body in ({"text": "hi", "person": "Erlina"}, {"text": "hi"},
                     {"text": "", "person": "Sally"}, {"text": "   ", "person": "Sally"},
                     {"text": "x" * 501, "person": "Sally"}, {"text": 5, "person": "Sally"}):
            hub.voice_clock.t += 10
            assert (await client.post("/api/voice/ask", json=body, headers=parent)).status == 400, body
        hub.voice_clock.t += 10
        assert (await client.post("/api/voice/ask", json={"text": "x" * 500, "person": "Julian"},
                                  headers=parent)).status == 200
        assert (await client.get("/api/voice/status/nope", headers=parent)).status == 404
        assert (await client.post("/api/voice/reply", json={"id": "nope", "status": "done"},
                                  headers=bearer("worker-secret"))).status == 404
    run_client(hub, check)


def test_cooldown_and_daily_limit(tmp_path):
    hub = make_hub(tmp_path)

    async def check(client):
        parent = await parent_headers(client)
        assert (await client.post("/api/voice/ask", json=ASK, headers=parent)).status == 200
        hub.voice_clock.t += 1
        resp = await client.post("/api/voice/ask", json=ASK, headers=parent)
        assert resp.status == 429
        assert (await resp.json())["error"] == "Please wait a moment before asking again."
        for _ in range(39):
            hub.voice_clock.t += 4
            assert (await client.post("/api/voice/ask", json=ASK, headers=parent)).status == 200
        hub.voice_clock.t += 4
        resp = await client.post("/api/voice/ask", json=ASK, headers=parent)
        assert resp.status == 429
        assert (await resp.json())["error"] == "Daily voice limit reached (40)."
        assert len(hub.voice.jobs) == 30
    run_client(hub, check)


def test_lifecycle_stop_and_timeout(tmp_path):
    hub = make_hub(tmp_path)

    async def check(client):
        parent = await parent_headers(client)
        worker = bearer("worker-secret")
        assert (await (await client.get("/api/voice/next", headers=worker)).json()) == {"job": None, "stop_seq": 0}
        job_id = (await (await client.post("/api/voice/ask", json=ASK, headers=parent)).json())["id"]
        nxt = await (await client.get("/api/voice/next", headers=worker)).json()
        assert nxt["job"] == {"id": job_id, "text": ASK["text"], "person": "Sally"}
        status = await (await client.get(f"/api/voice/status/{job_id}", headers=parent)).json()
        assert status["status"] == "processing"
        assert (await (await client.get("/api/voice/next", headers=worker)).json())["job"] is None
        reply = {"id": job_id, "status": "done", "reply": "Pasta.", "action_summary": "Added dinner"}
        assert (await (await client.post("/api/voice/reply", json=reply, headers=worker)).json()) == {"ok": True}
        status = await (await client.get(f"/api/voice/status/{job_id}", headers=parent)).json()
        assert status == {"id": job_id, "status": "done", "reply": "Pasta.", "action_summary": "Added dinner"}
        # Stop counter.
        assert (await (await client.post("/api/voice/stop", headers=parent)).json()) == {"ok": True, "stop_seq": 1}
        assert (await (await client.get("/api/voice/next", headers=worker)).json())["stop_seq"] == 1
        # A job stuck in processing for over 45 s becomes an error.
        hub.voice_clock.t += 10
        stuck = (await (await client.post("/api/voice/ask", json=ASK, headers=parent)).json())["id"]
        await client.get("/api/voice/next", headers=worker)
        hub.voice_clock.t += 46
        await client.get("/api/voice/next", headers=worker)
        status = await (await client.get(f"/api/voice/status/{stuck}", headers=parent)).json()
        assert status["status"] == "error"
        assert status["reply"] == "Timed out waiting for the assistant."
    run_client(hub, check)
