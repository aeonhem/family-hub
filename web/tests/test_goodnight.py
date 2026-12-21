"""Goodnight lights scene, dinner favourites and the 2 pm dinner nudge."""
import asyncio
import os
import sys
import threading
import time as clock
from datetime import date, datetime
from pathlib import Path
from zoneinfo import ZoneInfo

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
os.environ.setdefault("FAMILY_CALENDAR_ID", "test")
import lights  # noqa: E402
import server  # noqa: E402
from server import cs  # noqa: E402
from test_server import FakeCalendar, run_client, subs  # noqa: E402

TZ = ZoneInfo("Australia/Brisbane")


def bulb(id_, name, online=True, dim="bright_value_v2"):
    return {"id": id_, "name": name, "online": online, "on": True, "dim": dim}


class Home(lights.Lights):
    """Lights with no Tuya behind it: a fixed list, and every set() recorded."""

    def __init__(self, found, fail=()):
        self.found, self.fail, self.sent = found, set(fail), []
        self.lock = threading.Lock()

    def list(self):
        return self.found

    def set(self, device_id, **change):
        if device_id in self.fail:
            raise lights.LightsError("Smart Life said: boom")
        self.sent.append((device_id, change))


HOUSE = [bulb("b", "Bedroom"), bulb("bl", "Bedroom lamp"), bulb("h", "Hallway"),
         bulb("k", "Kitchen"), bulb("s", "Shower")]


def test_is_goodnight_light():
    assert [lights.is_goodnight_light(n) for n in ("Bedroom", "bedroom LAMP", "Kitchen", "Shower", "Hallway", "Toilet")] == \
        [True, False, True, True, True, False]


def test_goodnight_turns_off_target_rooms_and_skips_bedroom_lamp():
    home = Home(HOUSE)
    r = home.goodnight()
    assert r == {"turned_off": ["Bedroom", "Hallway", "Kitchen", "Shower"], "fading": [], "failed": [],
                 "fade": False}
    assert home.sent == [(i, {"on": False}) for i in ("b", "h", "k", "s")]


def test_goodnight_reports_offline_and_failed_lights():
    home = Home([bulb("b", "Bedroom", online=False), bulb("k", "Kitchen"), bulb("s", "Shower")], fail={"k"})
    r = home.goodnight()
    assert r["turned_off"] == ["Shower"]
    assert r["failed"] == [{"name": "Bedroom", "reason": "offline"},
                           {"name": "Kitchen", "reason": "Smart Life said: boom"}]


def test_goodnight_fade_steps_down_then_off():
    home = Home([bulb("b", "Bedroom"), bulb("bl", "Bedroom lamp"), bulb("k", "Kitchen", dim=None)])
    sleeps = []
    r = home.goodnight(fade=True, sleep_fn=sleeps.append)
    assert r == {"turned_off": ["Kitchen"], "fading": ["Bedroom"], "failed": [], "fade": True}
    deadline = clock.time() + 3
    while (("b", {"on": False}) not in home.sent) and clock.time() < deadline:
        clock.sleep(0.01)
    assert [c for d, c in home.sent if d == "b"] == [{"brightness": 60}, {"brightness": 30},
                                                      {"brightness": 10}, {"on": False}]
    assert sleeps == [10, 10, 10]
    assert ("k", {"on": False}) in home.sent and not any(d == "bl" for d, _ in home.sent)


def test_goodnight_fade_failure_is_caught():
    home = Home([bulb("b", "Bedroom")], fail={"b"})
    assert home.goodnight(fade=True, sleep_fn=lambda s: None)["fading"] == ["Bedroom"]
    clock.sleep(0.1)  # the thread logs the failure and ends; nothing escapes
    assert home.sent == []


# ---------- POST /api/lights/goodnight ----------

def test_goodnight_api_for_family_and_voice_worker(tmp_path):
    home = Home(HOUSE)
    hub = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents", None, home,
                     voice_token="voice-secret")
    run_client(hub, lambda client: _goodnight_api(client, home))


async def _goodnight_api(client, home):
    assert (await client.post("/api/lights/goodnight", json={})).status == 401
    family = (await (await client.post("/api/login", json={"passcode": "family"})).json())["token"]
    resp = await client.post("/api/lights/goodnight", json={}, headers={"Authorization": f"Bearer {family}"})
    body = await resp.json()
    assert resp.status == 200 and body["turned_off"] == ["Bedroom", "Hallway", "Kitchen", "Shower"]
    assert body["fade"] is False
    # No body at all means no fade.
    resp = await client.post("/api/lights/goodnight", headers={"Authorization": "Bearer voice-secret"})
    assert resp.status == 200 and (await resp.json())["fade"] is False
    assert len(home.sent) == 8
    # The worker token reaches nothing else on the lights.
    assert (await client.get("/api/lights", headers={"Authorization": "Bearer voice-secret"})).status == 401


def test_goodnight_api_off_without_keys(tmp_path):
    hub = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents")

    async def check(client):
        family = (await (await client.post("/api/login", json={"passcode": "family"})).json())["token"]
        resp = await client.post("/api/lights/goodnight", json={}, headers={"Authorization": f"Bearer {family}"})
        assert resp.status == 503
    run_client(hub, check)


# ---------- dinner favourites ----------

def test_dinner_favourites_api(tmp_path):
    hub = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents")
    run_client(hub, lambda client: _favourites_api(client, tmp_path))


async def _favourites_api(client, tmp_path):
    family = (await (await client.post("/api/login", json={"passcode": "family"})).json())["token"]
    auth = {"Authorization": f"Bearer {family}"}
    got = (await (await client.get("/api/dinner/favourites", headers=auth)).json())["favourites"]
    assert got == server.DEFAULT_DINNER_FAVOURITES and 8 <= len(got) <= 10
    resp = await client.post("/api/dinner/favourites", json={"add": "  Lasagne "}, headers=auth)
    assert (await resp.json())["favourites"][-1] == "Lasagne"
    # Duplicates are ignored whatever the case.
    resp = await client.post("/api/dinner/favourites", json={"add": "lasagne"}, headers=auth)
    assert (await resp.json())["favourites"].count("Lasagne") == 1 and len((await resp.json())["favourites"]) == 11
    resp = await client.post("/api/dinner/favourites", json={"remove": "TACOS"}, headers=auth)
    assert "Tacos" not in (await resp.json())["favourites"]
    assert "Lasagne" in server.Store(tmp_path).read("dinner_favourites.json", [])
    assert (await client.post("/api/dinner/favourites", json={"add": "   "}, headers=auth)).status == 400
    assert (await client.post("/api/dinner/favourites", json={}, headers=auth)).status == 400
    # At most 20.
    for n in range(30):
        await client.post("/api/dinner/favourites", json={"add": f"Meal {n}"}, headers=auth)
    assert len(server.Store(tmp_path).read("dinner_favourites.json", [])) == 20
    assert (await client.get("/api/dinner/favourites")).status == 401


def test_dinner_favourites_return_and_save_ingredients(tmp_path):
    hub = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents")

    async def check(client):
        family = (await (await client.post("/api/login", json={"passcode": "family"})).json())["token"]
        auth = {"Authorization": f"Bearer {family}"}
        body = await (await client.get("/api/dinner/favourites", headers=auth)).json()
        assert body["favourites"] == server.DEFAULT_DINNER_FAVOURITES
        assert set(body["ingredients"]) == set(server.DEFAULT_DINNER_FAVOURITES)
        assert all(4 <= len(v) <= 6 for v in body["ingredients"].values())
        assert body["ingredients"]["Tacos"][0] == "Taco shells"
        resp = await client.post("/api/dinner/favourites",
                                 json={"add": "Lasagne", "ingredients": [" Pasta sheets ", "", "Mince"]}, headers=auth)
        assert (await resp.json())["ingredients"]["Lasagne"] == ["Pasta sheets", "Mince"]
        assert server.Store(tmp_path).read("dinner_ingredients.json", {}) == {"Lasagne": ["Pasta sheets", "Mince"]}
        body = await (await client.get("/api/dinner/favourites", headers=auth)).json()
        assert body["ingredients"]["Lasagne"] == ["Pasta sheets", "Mince"]
        # Custom ingredients replace the default ones for the same meal.
        await client.post("/api/dinner/favourites", json={"add": "tacos", "ingredients": ["Wraps"]}, headers=auth)
        body = await (await client.get("/api/dinner/favourites", headers=auth)).json()
        assert body["ingredients"]["Tacos"] == ["Wraps"]
        bad = await client.post("/api/dinner/favourites", json={"add": "Soup", "ingredients": "milk"}, headers=auth)
        assert bad.status == 400
    run_client(hub, check)


def test_voice_worker_can_add_to_shopping(tmp_path):
    from test_server import FakeShopping
    fake = FakeShopping()
    hub = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents", home_shopping=fake,
                     voice_token="voice-secret")
    off = server.Hub(None, server.Store(tmp_path), "family", "https://x", None, "parents", voice_token="voice-secret")
    voice = {"Authorization": "Bearer voice-secret"}

    async def check(client):
        resp = await client.post("/api/shopping", json={"name": "Nappies", "urgent": True}, headers=voice)
        assert resp.status == 200
        assert fake.added == [("Nappies", "", True)]
        # The worker token reaches nothing else on the list.
        assert (await client.get("/api/shopping", headers=voice)).status == 401

    async def check_off(client):
        resp = await client.post("/api/shopping", json={"name": "Milk"}, headers=voice)
        assert resp.status == 503
    run_client(hub, check)
    run_client(off, check_off)


# ---------- the 2 pm dinner nudge ----------

def dinner_item(day):
    start = datetime(day.year, day.month, day.day, 18, 0, tzinfo=TZ)
    return cs.Item("e1", "dinner", "Tacos", day, start, False, {})


def nudge_hub(tmp_path, items):
    store = server.Store(tmp_path)
    hub = server.Hub(FakeCalendar(items), store, "family", "https://x")
    hub.subs = subs("Julian", "Sally", "Erlina")
    hub.phones = [{"person": "Julian", "token": "j"}, {"person": "Sally", "token": "s"}]
    web, phone = [], []

    async def push(targets, payload):
        web.append(([t["person"] for t in targets], payload))

    async def push_phones(targets, data):
        phone.append(([t["person"] for t in targets], data))
    hub.push, hub.push_phones = push, push_phones
    return hub, web, phone


DAY = date(2026, 12, 21)


def at(h, m):
    return datetime(2026, 12, 21, h, m, tzinfo=TZ)


def test_nudge_outside_the_window_does_nothing(tmp_path):
    hub, web, phone = nudge_hub(tmp_path, [])
    for when in (at(13, 59), at(14, 30), at(18, 0)):
        assert asyncio.run(hub.dinner_nudge(when)) is False
    assert web == [] and phone == []


def test_nudge_goes_to_sally_only_and_only_once(tmp_path):
    hub, web, phone = nudge_hub(tmp_path, [])
    assert asyncio.run(hub.dinner_nudge(at(14, 5))) is True
    assert web == [(["Sally"], {"title": "Dinner not set", "body": "Dinner not set. Pick from favourites?",
                                "tag": "dinner-nudge", "url": "/?tab=dinner"})]
    assert phone == [(["Sally"], {"title": "Dinner not set", "body": "Dinner not set. Pick from favourites?",
                                  "tag": "dinner-nudge", "tab": "dinner"})]
    assert server.Store(tmp_path).read("state.json", {})["dinner_nudge_sent"] == "2026-12-21"
    assert asyncio.run(hub.dinner_nudge(at(14, 10))) is False
    assert len(web) == 1 and len(phone) == 1


def test_nudge_skips_when_dinner_is_set(tmp_path):
    hub, web, phone = nudge_hub(tmp_path, [dinner_item(DAY)])
    assert asyncio.run(hub.dinner_nudge(at(14, 5))) is False
    assert web == [] and phone == []
    assert hub.state["dinner_nudge_sent"] == "2026-12-21"
