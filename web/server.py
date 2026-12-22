"""Family Hub as a web app, so Erlina can add it to her iPhone home screen.

The same Today / Dinner / Chores / Memos tabs as the Android app, plus memo
alerts and a 7am summary through Web Push (iOS 16.4+ once it's on the home
screen).

Runs on the same server as the Discord bot and shares its Google sign-in
(bot/token.json) and calendar code (bot/calendar_store.py), so everything
follows docs/calendar-conventions.md.
"""
from __future__ import annotations

import asyncio
import base64
import functools
import hashlib
import hmac
import json
import logging
import os
import secrets
import sys
import time as clock
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, time, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

from aiohttp import BasicAuth, web
from dotenv import load_dotenv

HERE = Path(__file__).resolve().parent
BOT_DIR = Path(os.getenv("BOT_DIR", HERE.parent / "bot"))
sys.path.insert(0, str(BOT_DIR))
import calendar_store as cs  # noqa: E402
import fcm  # noqa: E402
import lights  # noqa: E402
import location  # noqa: E402
import school_mail  # noqa: E402
import shopping  # noqa: E402
import voice  # noqa: E402

load_dotenv(HERE / ".env")  # local runs; on the server systemd passes /etc/familyhub-web.env
load_dotenv(BOT_DIR / ".env")  # calendar id, timezone and token file, shared with the bot

log = logging.getLogger("familyhub-web")

FAMILY = ["Julian", "Sally", "Erlina"]
KID = os.getenv("KID_NAME", "Erlina")
TZ = ZoneInfo(os.getenv("TIMEZONE", "Australia/Brisbane"))
MORNING = time.fromisoformat(os.getenv("MORNING_TIME", "07:00"))
MORNING_LATEST = time(11, 0)
DINNER_NUDGE = time(14, 0)  # a quiet push to Sally if dinner isn't set yet
DINNER_NUDGE_LATEST = time(14, 30)
DEFAULT_DINNER_FAVOURITES = ["Spaghetti bolognese", "Tacos", "Chicken stir fry", "Roast chicken",
                             "Chicken schnitzel", "Fried rice", "Curried sausages", "Homemade pizza",
                             "Butter chicken", "Fish and chips"]
DEFAULT_DINNER_INGREDIENTS: dict[str, list[str]] = {
    "Spaghetti bolognese": ["Spaghetti", "Beef mince", "Pasta sauce", "Onion", "Parmesan"],
    "Tacos": ["Taco shells", "Beef mince", "Lettuce", "Tomatoes", "Grated cheese", "Sour cream"],
    "Chicken stir fry": ["Chicken breast", "Stir fry vegetables", "Soy sauce", "Noodles", "Garlic"],
    "Roast chicken": ["Whole chicken", "Potatoes", "Pumpkin", "Carrots", "Gravy mix"],
    "Chicken schnitzel": ["Chicken schnitzel", "Breadcrumbs", "Eggs", "Lemon", "Salad mix"],
    "Fried rice": ["Rice", "Eggs", "Frozen peas and corn", "Bacon", "Soy sauce"],
    "Curried sausages": ["Sausages", "Curry powder", "Onion", "Frozen peas", "Rice"],
    "Homemade pizza": ["Pizza bases", "Pizza sauce", "Grated cheese", "Ham", "Pineapple"],
    "Butter chicken": ["Chicken thigh", "Butter chicken sauce", "Rice", "Naan bread", "Cream"],
    "Fish and chips": ["Fish fillets", "Frozen chips", "Lemon", "Tartare sauce", "Peas"],
}
MAX_DINNER_FAVOURITES = 20
STATE_DIR = Path(os.getenv("STATE_DIRECTORY", HERE / "state"))
STATIC = HERE / "static"
WATCH_EVERY = 30  # seconds between memo checks
MAX_LOGIN_FAILURES = 8  # per address, per LOCKOUT
LOCKOUT = 15 * 60
SCHOOL_NEW_DAYS = 7  # unseen school emails stay on the list this long
SCHOOL_SEEN_DAYS = 14  # and seen ones stay in the Seen list this long
# Weather for the house: Molendinar QLD, from Julian's map link. Open-Meteo is
# free and needs no key. Fetched at most once an hour, shared by every phone.
WEATHER_PLACE = os.getenv("WEATHER_PLACE", "Molendinar")
WEATHER_LAT = float(os.getenv("WEATHER_LAT", "-27.9744"))
WEATHER_LON = float(os.getenv("WEATHER_LON", "153.359"))
WEATHER_EVERY = 10 * 60
WEATHER_RETRY = 10 * 60  # after a failed fetch, keep showing the last weather this long before trying again
WEATHER_URL = "https://api.open-meteo.com/v1/forecast"
# Erlina's IEP goal (2027): she marks each school day Focused or Not focused.
FOCUS_START = date.fromisoformat(os.getenv("FOCUS_START", "2027-01-29"))  # first day of Year 11
FOCUS_BACK_DAYS = 7  # she can fix a day she forgot, up to a week back


# ---------- pure helpers (tested) ----------

def b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def session_token(secret: bytes, passcode: str) -> str:
    """What the browser keeps after the passcode is typed once. Changing the
    passcode signs everyone out."""
    return b64url(hmac.new(secret, passcode.encode(), hashlib.sha256).digest())


def focus_change(body: dict, d: date) -> tuple[str, bool | None]:
    """(day, focused) from the web app. focused None clears the day. Only
    school days (Mon-Fri) from FOCUS_START, up to a week back, never ahead."""
    try:
        day = date.fromisoformat(str(body.get("day", "")))
    except ValueError:
        raise web.HTTPBadRequest(text="day must be YYYY-MM-DD")
    focused = body.get("focused")
    if focused is not None and not isinstance(focused, bool):
        raise web.HTTPBadRequest(text="focused must be true, false or null")
    if day.weekday() > 4 or day < FOCUS_START or day > d or day < d - timedelta(days=FOCUS_BACK_DAYS):
        raise web.HTTPBadRequest(text="Only school days from this week can be marked")
    return day.isoformat(), focused


def item_json(i: cs.Item) -> dict:
    return {
        "id": i.event_id,
        "kind": i.kind,
        "title": i.title,
        "day": i.day.isoformat(),
        "end_day": (i.end_day or i.day).isoformat(),
        "time": i.start.strftime("%H:%M") if i.start else None,
        "start_at": int(i.start.timestamp() * 1000) if i.start else None,
        "ends_at": int(i.end.timestamp() * 1000) if i.end else None,
        "done": i.done,
        "for": i.for_who,
        "from": i.from_who,
        "cook": i.cook,
        "done_by": i.done_by,
        "repeats": i.repeats,
    }


def email_json(e: school_mail.Email, seen: bool) -> dict:
    return {
        "id": e.id,
        "from": e.sender,
        "subject": e.subject,
        "day": e.received.date().isoformat(),
        "time": e.received.strftime("%H:%M"),
        "summary": e.summary,
        "body": e.body,
        "seen": seen,
        "link": f"https://mail.google.com/mail/u/0/#all/{e.thread_id}",
    }


def school_lists(emails: list[school_mail.Email], seen: dict[str, str], d: date) -> tuple[list, list]:
    """(new, seen) for the parents' list: unseen emails from the last week,
    and the ones swiped away in the last fortnight. Newest first."""
    new = [email_json(e, False) for e in emails
           if e.id not in seen and e.received.date() > d - timedelta(days=SCHOOL_NEW_DAYS)]
    old = [email_json(e, True) for e in emails
           if e.id in seen and e.received.date() > d - timedelta(days=SCHOOL_SEEN_DAYS)]
    return new, old


def memo_recipients(memo: cs.Item, subs: list[dict]) -> list[dict]:
    """Subscriptions (or Android phones) that should buzz for [memo]: addressed
    to that person (or everyone), and not the person who sent it."""
    sender = (memo.from_who or "").lower()
    return [s for s in subs if memo.is_for(s["person"]) and s["person"].lower() != sender]


def phone_alert(memo: cs.Item) -> dict[str, str]:
    """What the Android app gets. [begin] (epoch seconds) lets it skip a memo
    its own calendar check already showed."""
    return {
        "title": f"Memo from {memo.from_who or 'the family'}",
        "body": memo.title,
        "memo": memo.event_id,
        "begin": str(int(memo.start.timestamp())) if memo.start else "",
    }


def morning_text(items: list[cs.Item], d: date, name: str) -> str:
    dinner = next((i for i in items if i.kind == "dinner" and i.covers(d)), None)
    chores = [i for i in items if i.kind == "chore" and not i.done and i.covers(d) and i.is_for(name)]
    events = [i for i in items if i.kind == "event" and i.covers(d)]
    parts = [f"Dinner: {dinner.title}" if dinner else "Dinner not planned yet"]
    parts.append(f"{len(chores)} chore{'s' if len(chores) != 1 else ''} today" if chores else "No chores today")
    if events:
        parts.append(f"{len(events)} event{'s' if len(events) != 1 else ''}")
    return " · ".join(parts)


# WMO weather codes, as Open-Meteo reports them. Same as the Android app's Weather.kt.
def weather_label(code: int) -> str:
    return WEATHER_LABELS.get(code, "Unknown")


WEATHER_LABELS = {
    0: "Clear", 1: "Mostly clear", 2: "Partly cloudy", 3: "Cloudy", 45: "Fog", 48: "Fog",
    **dict.fromkeys((51, 53, 55, 56, 57), "Drizzle"), 61: "Light rain", 66: "Light rain", 63: "Rain",
    65: "Heavy rain", 67: "Heavy rain", **dict.fromkeys((71, 73, 75, 77, 85, 86), "Snow"),
    80: "Showers", 81: "Heavy showers", 82: "Heavy showers", 95: "Thunderstorms",
    96: "Storms with hail", 99: "Storms with hail",
}


def weather_icon(code: int, is_day: bool) -> str:
    if code == 0:
        return "☀️" if is_day else "🌙"
    if code == 1:
        return "🌤️" if is_day else "🌙"
    groups = [((2,), "⛅"), ((3,), "☁️"), ((45, 48), "🌫️"), ((51, 53, 55, 56, 57, 80, 81, 82), "🌦️"),
              ((61, 63, 65, 66, 67), "🌧️"), ((71, 73, 75, 77, 85, 86), "❄️"), ((95, 96, 99), "⛈️")]
    return next((icon for codes, icon in groups if code in codes), "🌡️")


def weather_json(data: dict, fetched_at: float) -> dict:
    """Open-Meteo's reply, cut down to what the Today card shows."""
    cur, daily = data["current"], data["daily"]
    code, is_day = int(cur["weather_code"]), cur.get("is_day", 1) == 1
    rain = (daily.get("precipitation_probability_max") or [None])[0]
    return {
        "place": WEATHER_PLACE,
        "temp": cur["temperature_2m"],
        "feels": cur.get("apparent_temperature", cur["temperature_2m"]),
        "label": weather_label(code),
        "icon": weather_icon(code, is_day),
        "high": daily["temperature_2m_max"][0],
        "low": daily["temperature_2m_min"][0],
        "rain": rain,
        "fetched_at": int(fetched_at * 1000),
    }


def light_change(body: dict) -> dict:
    """The parts of a Lights tab change the server accepts, checked. One of
    colour, white (temp) or scene at a time; on and brightness can go with any."""
    def whole(key, lo, hi):
        v = body.get(key)
        if v is None:
            return None
        if isinstance(v, bool) or not isinstance(v, int) or not lo <= v <= hi:
            raise web.HTTPBadRequest(text=f"{key} must be {lo} to {hi}")
        return v

    on = body.get("on")
    if on is not None and not isinstance(on, bool):
        raise web.HTTPBadRequest(text="on must be true or false")
    change = {"on": on, "brightness": whole("brightness", 1, 100), "temp": whole("temp", 0, 100)}
    color, scene = body.get("color"), body.get("scene")
    if color is not None and not lights.valid_hex(color):
        raise web.HTTPBadRequest(text="color must look like #ff8800")
    if scene is not None and scene not in lights.SCENES:
        raise web.HTTPBadRequest(text="No such scene")
    change.update(color=color, scene=scene)
    if sum(v is not None for v in (color, scene, change["temp"])) > 1:
        raise web.HTTPBadRequest(text="Pick one of color, temp or scene")
    return {k: v for k, v in change.items() if v is not None}


def shopping_item(body: dict) -> tuple[str, str, bool]:
    """A new shopping list item's name, note and urgency, checked."""
    name, note, urgent = body.get("name"), body.get("note", ""), body.get("urgent", False)
    if not isinstance(name, str) or not name.strip() or len(name.strip()) > shopping.MAX_NAME:
        raise web.HTTPBadRequest(text=f"name must be 1 to {shopping.MAX_NAME} characters")
    if not isinstance(note, str) or len(note.strip()) > shopping.MAX_NOTE:
        raise web.HTTPBadRequest(text=f"note must be up to {shopping.MAX_NOTE} characters")
    if not isinstance(urgent, bool):
        raise web.HTTPBadRequest(text="urgent must be true or false")
    return name.strip(), note.strip(), urgent


def name_or_none(value) -> str | None:
    return value if value in FAMILY else None


def owntracks_friends(people: list[dict], me: str) -> list[dict]:
    """Everyone else's last position as OwnTracks objects. In HTTP mode the
    topic tells friends apart, and the card gives each one a name."""
    out = []
    for p in people:
        if p["person"] == me:
            continue
        topic = f"owntracks/{p['person'].lower()}/phone"
        out.append({"_type": "card", "name": p["person"], "topic": topic})
        loc = {"_type": "location", "tid": p["person"][:2].upper(), "topic": topic,
               "lat": p["lat"], "lon": p["lon"], "tst": p["at"] // 1000}
        if p.get("acc") is not None:
            loc["acc"] = round(p["acc"])
        if p.get("battery") is not None:
            loc["batt"] = p["battery"]
        out.append(loc)
    return out


# ---------- files on disk ----------

class Store:
    """Small JSON files in STATE_DIR: push subscriptions, memos already
    pushed, and the keys this server made for itself."""

    def __init__(self, folder: Path):
        self.folder = folder
        folder.mkdir(parents=True, exist_ok=True)

    def read(self, name: str, default):
        try:
            return json.loads((self.folder / name).read_text())
        except (FileNotFoundError, json.JSONDecodeError):
            return default

    def write(self, name: str, value) -> None:
        tmp = self.folder / (name + ".tmp")
        tmp.write_text(json.dumps(value))
        tmp.replace(self.folder / name)

    def secret(self) -> bytes:
        path = self.folder / "session_secret"
        if not path.exists():
            path.write_bytes(secrets.token_bytes(32))
            path.chmod(0o600)
        return path.read_bytes()

    def vapid(self) -> tuple[Path, str]:
        """Web Push signing key: (private key file, public key for the browser)."""
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import ec

        path = self.folder / "vapid_private.pem"
        if not path.exists():
            key = ec.generate_private_key(ec.SECP256R1())
            path.write_bytes(key.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
            path.chmod(0o600)
        key = serialization.load_pem_private_key(path.read_bytes(), password=None)
        public = key.public_key().public_bytes(serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint)
        return path, b64url(public)


# ---------- Google and push calls (blocking libraries, run off the event loop) ----------

# The Google client's HTTP layer isn't thread-safe, so every call uses this one thread.
_google = ThreadPoolExecutor(max_workers=1, thread_name_prefix="google")
_push = ThreadPoolExecutor(max_workers=2, thread_name_prefix="push")


async def gcal(fn, *args):
    return await asyncio.get_running_loop().run_in_executor(_google, functools.partial(fn, *args))


def _calendar() -> cs.FamilyCalendar:
    from google.oauth2.credentials import Credentials
    from googleapiclient.discovery import build

    token = Path(os.getenv("GOOGLE_TOKEN_FILE", "token.json"))
    if not token.is_absolute():
        token = BOT_DIR / token
    creds = Credentials.from_authorized_user_file(str(token))
    service = build("calendar", "v3", credentials=creds, cache_discovery=False)
    return cs.FamilyCalendar(service, os.environ["FAMILY_CALENDAR_ID"], TZ, os.getenv("CHORES_CALENDAR_ID"))


def _mailbox() -> school_mail.Mailbox | None:
    """Julian's Gmail, read-only, if he has signed it in (gmail_token.json)."""
    from google.oauth2.credentials import Credentials
    from googleapiclient.discovery import build

    token = Path(os.getenv("GMAIL_TOKEN_FILE", STATE_DIR / "gmail_token.json"))
    if not token.exists():
        log.info("no %s, so school emails are off", token)
        return None
    creds = Credentials.from_authorized_user_file(str(token), school_mail.SCOPES)
    return school_mail.Mailbox(build("gmail", "v1", credentials=creds, cache_discovery=False), TZ)


def _send_push(sub: dict, payload: dict, key_file: Path, contact: str) -> int | None:
    """Sends one notification. Returns the push service's status when it
    says the subscription is gone (404/410), else None."""
    from pywebpush import WebPushException, webpush

    try:
        webpush(sub, json.dumps(payload), vapid_private_key=str(key_file),
                vapid_claims={"sub": contact}, ttl=12 * 3600, headers={"Urgency": "high"})
    except WebPushException as e:
        status = getattr(e.response, "status_code", None)
        if status in (404, 410):
            return status
        raise
    return None


async def fetch_weather() -> dict:
    from aiohttp import ClientSession, ClientTimeout

    params = {
        "latitude": WEATHER_LAT, "longitude": WEATHER_LON,
        "current": "temperature_2m,apparent_temperature,weather_code,is_day",
        "daily": "temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        "timezone": str(TZ), "forecast_days": 1,
    }
    async with ClientSession(timeout=ClientTimeout(total=10)) as session:
        async with session.get(WEATHER_URL, params=params) as resp:
            resp.raise_for_status()
            return weather_json(await resp.json(), clock.time())


# ---------- the app ----------

def today() -> date:
    return datetime.now(TZ).date()


# The only calls the voice worker's token may make besides /api/voice/next and /reply.
VOICE_WORKER_CALLS = {("GET", "/api/items"), ("GET", "/api/weather"), ("POST", "/api/dinner"),
                      ("POST", "/api/chores"), ("POST", "/api/memos"), ("POST", "/api/lights/goodnight"),
                      ("POST", "/api/shopping")}


class Hub:
    def __init__(self, cal: cs.FamilyCalendar, store: Store, passcode: str, contact: str,
                 mailbox: school_mail.Mailbox | None = None, parent_passcode: str = "",
                 phones_sender: fcm.Sender | None = None, home_lights: lights.Lights | None = None,
                 home_shopping: shopping.Shopping | None = None,
                 locations: location.Locations | None = None, voice_token: str = ""):
        self.cal = cal
        # Sally's voice assistant: the laptop worker polls with its own token.
        self.voice_token = voice_token
        self.voice = voice.VoiceQueue(today)
        self.store = store
        self.passcode = passcode
        self.token = session_token(store.secret(), passcode)
        # School emails are for Julian and Sally only, so they sit behind a
        # second passcode that only the parents' phones know.
        self.mailbox = mailbox
        self.parent_passcode = parent_passcode
        self.parent_token = session_token(store.secret(), "parents:" + parent_passcode) if parent_passcode else None
        self.vapid_key, self.vapid_public = store.vapid()
        self.contact = contact
        self.failures: dict[str, list[float]] = {}
        self.subs: list[dict] = store.read("subscriptions.json", [])
        # Android phones (Julian's and Sally's) for memo alerts through FCM.
        self.fcm = phones_sender
        self.phones: list[dict] = store.read("phones.json", [])
        # Smart Life lights, switched from the parents' phones.
        self.lights = home_lights
        # The family's Bring! shopping list, for everyone.
        self.shopping = home_shopping
        # Each person's last shared position (no history), on this server only.
        self.locations = locations or location.Locations(store.folder / "location.db")
        # Place alerts ("Sally left work"): places.json is set on the server by hand.
        self.places = location.parse_places(store.read("places.json", []))
        self.presence = location.Presence(store.read("presence.json", {}))
        # Lights that follow a person to and from a place, also set on the server by hand.
        self.place_lights = location.parse_place_lights(store.read("place_lights.json", []), lights.SCENES)
        self.state: dict = store.read("state.json", {})
        self.weather_cache: dict | None = None
        self.weather_retry_at = 0.0
        self.weather_lock = asyncio.Lock()

    # --- auth ---

    @web.middleware
    async def auth(self, request: web.Request, handler):
        # OwnTracks (Erlina's iPhone) can only send HTTP Basic auth; owntracks() checks it.
        if request.path.startswith("/api/") and request.path not in ("/api/login", "/api/school/login", "/api/owntracks"):
            given = request.headers.get("Authorization", "").removeprefix("Bearer ")
            # The Android app is only on the parents' phones, so it uses their passcode.
            parents_only = request.path.startswith(("/api/school", "/api/phone", "/api/voice/status/")) \
                or request.path in ("/api/voice/ask", "/api/voice/stop")
            # The lights and shopping list are for everyone: Erlina's web app and the parents' Android app.
            need = [self.parent_token] if parents_only else [self.token]
            # Only the Android app shares a position for now (Julian and Sally), so
            # POST /api/location wants their passcode; everyone sees the map.
            if request.path == "/api/location":
                need = [self.parent_token]
            if request.path.startswith(("/api/lights", "/api/shopping")) or request.path in ("/api/locations", "/api/dinner/favourites"):
                need = [self.token, self.parent_token]
            # The laptop worker: its own token, for the voice queue and a few read/add calls only.
            if request.path in ("/api/voice/next", "/api/voice/reply"):
                if not self.voice_token:
                    return web.json_response({"error": "Voice assistant worker is not configured"}, status=503)
                need = [self.voice_token]
            elif self.voice_token and (request.method, request.path) in VOICE_WORKER_CALLS:
                need = need + [self.voice_token]
            if not any(n and hmac.compare_digest(given.encode(), n.encode()) for n in need):
                raise web.HTTPUnauthorized(text="Passcode needed")
        return await handler(request)

    async def _check_passcode(self, request: web.Request, passcode: str, token: str) -> web.Response:
        ip = request.headers.get("X-Forwarded-For", request.remote or "").split(",")[0].strip()
        now = clock.monotonic()
        recent = [t for t in self.failures.get(ip, []) if now - t < LOCKOUT]
        if len(recent) >= MAX_LOGIN_FAILURES:
            return web.json_response({"error": "Too many tries. Wait 15 minutes."}, status=429)
        body = await request.json()
        if hmac.compare_digest(str(body.get("passcode", "")).strip().encode(), passcode.encode()):
            self.failures.pop(ip, None)
            return web.json_response({"token": token})
        self.failures[ip] = recent + [now]
        await asyncio.sleep(1)
        return web.json_response({"error": "That's not the passcode."}, status=403)

    async def login(self, request: web.Request) -> web.Response:
        return await self._check_passcode(request, self.passcode, self.token)

    async def school_login(self, request: web.Request) -> web.Response:
        if not self.parent_token:
            return web.json_response({"error": "School emails aren't set up on the server yet."}, status=503)
        return await self._check_passcode(request, self.parent_passcode, self.parent_token)

    # --- school emails (parents only) ---

    def _school_seen(self) -> dict[str, str]:
        return self.state.setdefault("school_seen", {})

    async def school(self, request: web.Request) -> web.Response:
        if not self.mailbox:
            return web.json_response({"error": "Gmail isn't signed in on the server yet."}, status=503)
        d = today()
        emails = await gcal(self.mailbox.recent, SCHOOL_SEEN_DAYS)
        new, seen = school_lists(emails, self._school_seen(), d)
        return web.json_response({"today": d.isoformat(), "new": new, "seen": seen})

    async def school_seen(self, request: web.Request) -> web.Response:
        body = await request.json()
        seen = self._school_seen()
        if body.get("seen", True):
            seen[request.match_info["id"]] = today().isoformat()
        else:
            seen.pop(request.match_info["id"], None)
        # Forget swipes once the email has dropped off both lists.
        cutoff = (today() - timedelta(days=SCHOOL_SEEN_DAYS + 7)).isoformat()
        self.state["school_seen"] = {k: v for k, v in seen.items() if v >= cutoff}
        self.store.write("state.json", self.state)
        return web.json_response({"ok": True})

    # --- Smart Life lights ---

    async def _lights_call(self, method: str, *args, **kwargs):
        if not self.lights:
            raise web.HTTPServiceUnavailable(text="Smart Life isn't set up on the server yet.")
        fn = functools.partial(getattr(self.lights, method), *args, **kwargs)
        return await asyncio.get_running_loop().run_in_executor(_push, fn)

    async def lights_list(self, request: web.Request) -> web.Response:
        found = await self._lights_call("list")
        return web.json_response({
            "lights": [lights.public(j) for j in found],
            "scenes": [{"id": k, "label": label} for k, (label, _) in lights.SCENES.items()],
        })

    async def lights_goodnight(self, request: web.Request) -> web.Response:
        try:
            body = await request.json()
        except ValueError:
            body = {}
        fade = body.get("fade") is True if isinstance(body, dict) else False
        return web.json_response(await self._lights_call("goodnight", fade=fade))

    async def light_set(self, request: web.Request) -> web.Response:
        change = light_change(await request.json())
        try:
            await self._lights_call("set", request.match_info["id"], **change)
        except KeyError:
            raise web.HTTPNotFound(text="No such light")
        return web.json_response({"ok": True})

    # --- Bring! shopping list ---

    def _shop(self) -> shopping.Shopping:
        if not self.shopping:
            raise web.HTTPServiceUnavailable(text="Bring! isn't set up on the server yet.")
        return self.shopping

    async def shopping_list(self, request: web.Request) -> web.Response:
        return web.json_response(await self._shop().items())

    async def shopping_add(self, request: web.Request) -> web.Response:
        name, note, urgent = shopping_item(await request.json())
        await self._shop().add(name, note, urgent)
        return web.json_response({"ok": True})

    async def shopping_urgent(self, request: web.Request) -> web.Response:
        urgent = (await request.json()).get("urgent")
        if not isinstance(urgent, bool):
            raise web.HTTPBadRequest(text="urgent must be true or false")
        try:
            await self._shop().set_urgent(request.match_info["id"], urgent)
        except KeyError:
            raise web.HTTPNotFound(text="That's not on the list any more")
        return web.json_response({"ok": True})

    async def shopping_done(self, request: web.Request) -> web.Response:
        try:
            await self._shop().done(request.match_info["id"])
        except KeyError:
            raise web.HTTPNotFound(text="That's not on the list any more")
        return web.json_response({"ok": True})

    # --- reading ---

    async def items(self, request: web.Request) -> web.Response:
        d = today()
        week_start = d - timedelta(days=d.weekday())
        items = await gcal(self.cal.items, week_start - timedelta(days=14), d + timedelta(days=14))
        return web.json_response({"today": d.isoformat(), "items": [item_json(i) for i in items],
                                  "focus": self.store.read("focus.json", {}),
                                  "focus_start": FOCUS_START.isoformat()})

    async def weather(self, request: web.Request) -> web.Response:
        async with self.weather_lock:
            now = clock.time()
            fresh = self.weather_cache and now - self.weather_cache["fetched_at"] / 1000 < WEATHER_EVERY
            if not fresh and now >= self.weather_retry_at:
                try:
                    self.weather_cache = await fetch_weather()
                except Exception:
                    log.exception("weather fetch failed")
                    self.weather_retry_at = now + WEATHER_RETRY
                    if not self.weather_cache:
                        return web.json_response({"error": "Can't get the weather right now"}, status=502)
        return web.json_response(self.weather_cache)

    # --- writing ---

    async def toggle_chore(self, request: web.Request) -> web.Response:
        body = await request.json()
        try:
            item = await gcal(self.cal.get, request.match_info["id"])
        except LookupError:
            return web.json_response({"error": "That chore was from an earlier day and has been cleared"}, status=410)
        if item.kind != "chore":
            raise web.HTTPBadRequest(text="Not a chore")
        await gcal(self.cal.set_chore_done, item, bool(body.get("done")), name_or_none(body.get("by")) or "")
        return web.json_response({"ok": True})

    async def set_focus(self, request: web.Request) -> web.Response:
        """Erlina's daily focus mark, kept on this server only (focus.json)."""
        day, focused = focus_change(await request.json(), today())
        focus = self.store.read("focus.json", {})
        if focused is None:
            focus.pop(day, None)
        else:
            focus[day] = focused
        self.store.write("focus.json", focus)
        return web.json_response({"ok": True})

    async def add_chore(self, request: web.Request) -> web.Response:
        body = await request.json()
        title = str(body.get("title", "")).strip()[:200]
        if not title:
            raise web.HTTPBadRequest(text="Chore needs a name")
        day = date.fromisoformat(body["day"])
        await gcal(self.cal.add_chore, day, title, name_or_none(body.get("for")), name_or_none(body.get("from")))
        return web.json_response({"ok": True})

    async def save_dinner(self, request: web.Request) -> web.Response:
        body = await request.json()
        meal = str(body.get("meal", "")).strip()[:200]
        if not meal:
            raise web.HTTPBadRequest(text="Dinner needs a name")
        existing = None
        if body.get("id"):
            existing = await gcal(self.cal.get, body["id"])
            if existing.kind != "dinner":
                raise web.HTTPBadRequest(text="Not a dinner")
        cook = body.get("cook")
        cook = cook if cook in FAMILY + ["Takeaway"] else None
        await gcal(self.cal.save_dinner, existing, date.fromisoformat(body["day"]),
                   time.fromisoformat(body["time"]), meal, cook)
        return web.json_response({"ok": True})

    async def dinner_favourites(self, request: web.Request) -> web.Response:
        favs = [str(f) for f in self.store.read("dinner_favourites.json", list(DEFAULT_DINNER_FAVOURITES))]
        return web.json_response({"favourites": favs, "ingredients": self._dinner_ingredients(favs)})

    def _dinner_ingredients(self, favs: list[str]) -> dict[str, list[str]]:
        """Default ingredients merged with saved ones (saved wins), for the current favourites only."""
        saved = self.store.read("dinner_ingredients.json", {})
        if not isinstance(saved, dict):
            saved = {}
        by_lower = {k.lower(): v for k, v in DEFAULT_DINNER_INGREDIENTS.items()}
        by_lower.update({str(k).lower(): v for k, v in saved.items() if isinstance(v, list)})
        return {meal: [str(i) for i in by_lower[meal.lower()]] for meal in favs if meal.lower() in by_lower}

    async def save_dinner_favourites(self, request: web.Request) -> web.Response:
        body = await request.json()
        favs = [str(f) for f in self.store.read("dinner_favourites.json", list(DEFAULT_DINNER_FAVOURITES))]
        if body.get("add") is not None:
            meal = str(body["add"]).strip()[:200]
            if not meal:
                raise web.HTTPBadRequest(text="Favourite needs a name")
            ingredients = body.get("ingredients")
            if ingredients is not None:
                if not isinstance(ingredients, list) or not all(isinstance(i, str) for i in ingredients):
                    raise web.HTTPBadRequest(text="Ingredients must be a list of words")
                ingredients = [i.strip() for i in ingredients if i.strip()]
            if meal.lower() not in (f.lower() for f in favs):
                if len(favs) >= MAX_DINNER_FAVOURITES:
                    raise web.HTTPBadRequest(text=f"Only {MAX_DINNER_FAVOURITES} favourites fit. Remove one first.")
                favs.append(meal)
            if ingredients:
                saved = self.store.read("dinner_ingredients.json", {})
                saved = {k: v for k, v in saved.items() if k.lower() != meal.lower()} if isinstance(saved, dict) else {}
                saved[meal] = ingredients
                self.store.write("dinner_ingredients.json", saved)
        elif body.get("remove") is not None:
            gone = str(body["remove"]).strip().lower()
            favs = [f for f in favs if f.lower() != gone]
        else:
            raise web.HTTPBadRequest(text="Say add or remove")
        self.store.write("dinner_favourites.json", favs)
        return web.json_response({"favourites": favs, "ingredients": self._dinner_ingredients(favs)})

    async def send_memo(self, request: web.Request) -> web.Response:
        body = await request.json()
        text = str(body.get("body", "")).strip()[:1000]
        if not text:
            raise web.HTTPBadRequest(text="Memo is empty")
        to = body.get("to") if body.get("to") in FAMILY else "Everyone"
        await gcal(self.cal.send_memo, text, name_or_none(body.get("from")) or "Someone", to)
        return web.json_response({"ok": True})

    # --- voice assistant ---

    async def _json_body(self, request: web.Request) -> dict:
        try:
            body = await request.json()
        except ValueError:
            raise web.HTTPBadRequest(text="Bad JSON")
        if not isinstance(body, dict):
            raise web.HTTPBadRequest(text="Bad JSON")
        return body

    async def voice_ask(self, request: web.Request) -> web.Response:
        body = await self._json_body(request)
        try:
            job = self.voice.ask(body.get("text"), body.get("person"))
        except voice.VoiceError as e:
            return web.json_response({"error": e.message}, status=e.status)
        return web.json_response({"id": job["id"], "status": "pending"})

    async def voice_status(self, request: web.Request) -> web.Response:
        found = self.voice.status(request.match_info["id"])
        if not found:
            return web.json_response({"error": "Unknown request"}, status=404)
        return web.json_response(found)

    async def voice_stop(self, request: web.Request) -> web.Response:
        return web.json_response({"ok": True, "stop_seq": self.voice.stop()})

    async def voice_next(self, request: web.Request) -> web.Response:
        return web.json_response(self.voice.next())

    async def voice_reply(self, request: web.Request) -> web.Response:
        body = await self._json_body(request)
        if body.get("status") not in ("done", "error"):
            raise web.HTTPBadRequest(text="Bad status")
        if not self.voice.reply(body.get("id"), body["status"], body.get("reply"), body.get("action_summary")):
            return web.json_response({"error": "Unknown request"}, status=404)
        return web.json_response({"ok": True})

    # --- push ---

    async def vapid(self, request: web.Request) -> web.Response:
        return web.json_response({"key": self.vapid_public})

    async def subscribe(self, request: web.Request) -> web.Response:
        body = await request.json()
        person, sub = name_or_none(body.get("person")), body.get("subscription") or {}
        if not person or not str(sub.get("endpoint", "")).startswith("https://"):
            raise web.HTTPBadRequest(text="Bad subscription")
        self.subs = [s for s in self.subs if s["sub"]["endpoint"] != sub["endpoint"]]
        self.subs.append({"person": person, "sub": sub})
        self.store.write("subscriptions.json", self.subs)
        return web.json_response({"ok": True})

    async def unsubscribe(self, request: web.Request) -> web.Response:
        endpoint = (await request.json()).get("endpoint")
        self.subs = [s for s in self.subs if s["sub"]["endpoint"] != endpoint]
        self.store.write("subscriptions.json", self.subs)
        return web.json_response({"ok": True})

    # --- Android phones (FCM) ---

    async def phone_register(self, request: web.Request) -> web.Response:
        body = await request.json()
        person, token = name_or_none(body.get("person")), str(body.get("token") or "").strip()
        if not person or not token or len(token) > 4096:
            raise web.HTTPBadRequest(text="Bad phone")
        self.phones = [p for p in self.phones if p["token"] != token] + [{"person": person, "token": token}]
        self.store.write("phones.json", self.phones)
        return web.json_response({"ok": True, "push": self.fcm is not None})

    # --- where everyone is (last position only) ---

    async def location_share(self, request: web.Request) -> web.Response:
        """A phone sends {person, points: [{lat, lon, t, acc?, battery?}]}, or
        {person, sharing: false} to stop sharing, which deletes its position."""
        body = await request.json()
        person = name_or_none(body.get("person") if isinstance(body, dict) else None)
        if not person:
            raise web.HTTPBadRequest(text="Bad person")
        if body.get("sharing") is False:
            self.locations.forget(person)
            return web.json_response({"ok": True, "kept": False})
        try:
            point = location.newest(body.get("points"), int(clock.time() * 1000))
        except ValueError as e:
            raise web.HTTPBadRequest(text=str(e))
        kept = self.locations.put(person, point)
        if kept:
            await self.moved(person, point)
        return web.json_response({"ok": True, "kept": kept})

    async def locations_list(self, request: web.Request) -> web.Response:
        return web.json_response({"people": self.locations.everyone(), "now": int(clock.time() * 1000)})

    async def _owntracks_person(self, request: web.Request) -> str:
        """OwnTracks' Basic auth: user = the kid's name in lower case ("erlina"),
        password = the family passcode. Only the kid: the parents share from the
        Android app with their own passcode, so the family passcode cannot move
        a parent on the map. Wrong tries count toward the same lockout as login."""
        ip = request.headers.get("X-Forwarded-For", request.remote or "").split(",")[0].strip()
        now = clock.monotonic()
        recent = [t for t in self.failures.get(ip, []) if now - t < LOCKOUT]
        if len(recent) >= MAX_LOGIN_FAILURES:
            raise web.HTTPTooManyRequests(text="Too many tries. Wait 15 minutes.")
        try:
            creds = BasicAuth.decode(request.headers.get("Authorization", ""))
        except ValueError:
            creds = None
        if creds and creds.login.strip().lower() == KID.lower() and \
                hmac.compare_digest(creds.password.strip().encode(), self.passcode.encode()):
            self.failures.pop(ip, None)
            return KID
        if creds:  # a missing header is OwnTracks asking for the realm, not a guess
            self.failures[ip] = recent + [now]
            await asyncio.sleep(1)
        raise web.HTTPUnauthorized(text="Passcode needed", headers={"WWW-Authenticate": 'Basic realm="Family Hub"'})

    async def owntracks(self, request: web.Request) -> web.Response:
        """OwnTracks in HTTP mode POSTs {_type: location, lat, lon, acc, batt, tst}.
        The reply holds the others' last positions, so OwnTracks shows them on its map.
        Other message types (and empty pings) store nothing but still get the reply."""
        person = await self._owntracks_person(request)
        raw = await request.text()
        try:
            body = json.loads(raw) if raw.strip() else {}
        except ValueError:
            raise web.HTTPBadRequest(text="Bad JSON")
        if isinstance(body, dict) and body.get("_type") == "location":
            tst = body.get("tst")
            raw_point = {"lat": body.get("lat"), "lon": body.get("lon"), "acc": body.get("acc"),
                         "battery": body.get("batt"),
                         "t": tst * 1000 if isinstance(tst, int) and not isinstance(tst, bool) else None}
            if raw_point["battery"] == -1:  # OwnTracks' "unknown"
                raw_point["battery"] = None
            try:
                point = location.parse_point(raw_point, int(clock.time() * 1000))
            except ValueError as e:
                raise web.HTTPBadRequest(text=str(e))
            if self.locations.put(person, point):
                await self.moved(person, point)
        return web.json_response(owntracks_friends(self.locations.everyone(), person))

    async def moved(self, person: str, point: location.Point) -> None:
        """A new position: on leaving or reaching a place, tell everyone else."""
        events, changed = self.presence.update(person, self.places, point)
        if changed:
            self.store.write("presence.json", self.presence.state)
        when = datetime.fromtimestamp(point.at / 1000, TZ).strftime("%I:%M %p").lstrip("0").lower()
        for kind, place in events:
            title = f"{person} left {place}" if kind == "left" else f"{person} got to {place}"
            log.info("place alert: %s %s", person, kind)
            await self.push([s for s in self.subs if s["person"] != person],
                            {"title": title, "body": f"at {when}", "tag": f"place-{person}", "url": "/"})
            await self.push_phones([p for p in self.phones if p["person"] != person],
                                   {"title": title, "body": f"at {when}", "begin": str(point.at // 1000)})
        for name, change in location.light_actions(self.place_lights, person, events):
            await self.place_light(name, change)

    async def place_light(self, name: str, change: dict) -> None:
        """Switches a light for a place rule. A failure is logged, never raised:
        the position upload that caused it must still succeed."""
        try:
            found = await self._lights_call("list")
            light = next((j for j in found if j["name"].lower() == name.lower()), None)
            if not light:
                log.warning("place light %r not found in Smart Life", name)
                return
            await self._lights_call("set", light["id"], **change)
            log.info("place light: %s %s", name, "on" if change.get("on") else "off")
        except Exception:
            log.exception("place light %r failed", name)

    async def phone_unregister(self, request: web.Request) -> web.Response:
        token = (await request.json()).get("token")
        self.phones = [p for p in self.phones if p["token"] != token]
        self.store.write("phones.json", self.phones)
        return web.json_response({"ok": True})

    async def push_phones(self, phones: list[dict], data: dict[str, str]) -> None:
        if not self.fcm:
            return
        loop = asyncio.get_running_loop()
        for p in phones:
            try:
                await loop.run_in_executor(_push, self.fcm.send, p["token"], data)
            except fcm.Gone:
                log.info("dropping %s's old phone token", p["person"])
                self.phones = [q for q in self.phones if q["token"] != p["token"]]
                self.store.write("phones.json", self.phones)
            except Exception:
                log.exception("phone alert to %s failed", p["person"])

    async def push(self, subs: list[dict], payload: dict) -> None:
        loop = asyncio.get_running_loop()
        for s in subs:
            try:
                gone = await loop.run_in_executor(
                    _push, _send_push, s["sub"], payload, self.vapid_key, self.contact)
            except Exception:
                log.exception("push to %s failed", s["person"])
                continue
            if gone:
                log.info("dropping %s's expired subscription", s["person"])
                self.subs = [x for x in self.subs if x["sub"]["endpoint"] != s["sub"]["endpoint"]]
                self.store.write("subscriptions.json", self.subs)

    async def deliver_memos(self) -> None:
        first_run = "seen_memos" not in self.state
        seen = set(self.state.get("seen_memos", []))
        d = today()
        memos = [i for i in await gcal(self.cal.items, d - timedelta(days=1), d + timedelta(days=1))
                 if i.kind == "memo"]
        new = [m for m in memos if m.event_id not in seen]
        if not new:
            return
        if not first_run:  # don't push old memos the first time the server starts
            for m in new:
                await self.push(memo_recipients(m, self.subs), {
                    "title": f"Memo from {m.from_who or 'the family'}",
                    "body": m.title, "tag": m.event_id, "url": "/?tab=memos",
                })
                await self.push_phones(memo_recipients(m, self.phones), phone_alert(m))
        self.state["seen_memos"] = (self.state.get("seen_memos", []) + [m.event_id for m in new])[-500:]
        self.store.write("state.json", self.state)

    async def morning(self) -> None:
        now = datetime.now(TZ)
        if not (MORNING <= now.time() < MORNING_LATEST) or self.state.get("morning_sent") == now.date().isoformat():
            return
        kid_subs = [s for s in self.subs if s["person"] == KID]
        if kid_subs:
            items = await gcal(self.cal.items, now.date(), now.date())
            await self.push(kid_subs, {"title": f"Good morning {KID}", "body": morning_text(items, now.date(), KID),
                                       "tag": "morning", "url": "/"})
        self.state["morning_sent"] = now.date().isoformat()
        self.store.write("state.json", self.state)

    async def dinner_nudge(self, now: datetime | None = None) -> bool:
        """One quiet push to Sally at about 2 pm if today has no dinner yet."""
        now = now or datetime.now(TZ)
        day = now.date().isoformat()
        if not (DINNER_NUDGE <= now.time() < DINNER_NUDGE_LATEST) or self.state.get("dinner_nudge_sent") == day:
            return False
        items = await gcal(self.cal.items, now.date(), now.date())
        if any(i.kind == "dinner" and i.covers(now.date()) for i in items):
            self.state["dinner_nudge_sent"] = day
            self.store.write("state.json", self.state)
            return False
        text = "Dinner not set. Pick from favourites?"
        await self.push([s for s in self.subs if s["person"] == "Sally"],
                        {"title": "Dinner not set", "body": text, "tag": "dinner-nudge", "url": "/?tab=dinner"})
        await self.push_phones([p for p in self.phones if p["person"] == "Sally"],
                               {"title": "Dinner not set", "body": text, "tag": "dinner-nudge", "tab": "dinner"})
        self.state["dinner_nudge_sent"] = day
        self.store.write("state.json", self.state)
        return True

    async def watch(self, app: web.Application):
        async def loop():
            while True:
                try:
                    await self.deliver_memos()
                    await self.morning()
                    await self.dinner_nudge()
                except Exception:
                    log.exception("memo check failed; will retry")
                await asyncio.sleep(WATCH_EVERY)

        task = asyncio.create_task(loop())
        yield
        task.cancel()


@web.middleware
async def errors(request: web.Request, handler):
    """Calendar problems come back as a short message the page can show."""
    try:
        resp = await handler(request)
    except web.HTTPException:
        raise
    except Exception as e:
        log.exception("%s %s failed", request.method, request.path)
        if isinstance(e, (lights.LightsError, shopping.ShoppingError)):
            return web.json_response({"error": str(e.args[0])}, status=502)
        where = "Gmail" if request.path.startswith("/api/school") else "the Family calendar"
        return web.json_response({"error": f"Couldn't reach {where} ({type(e).__name__})"}, status=502)
    if isinstance(resp, web.FileResponse) or request.path == "/":
        # Small app; always check for a newer version.
        resp.headers["Cache-Control"] = "no-cache"
    resp.headers["X-Content-Type-Options"] = "nosniff"
    resp.headers["Referrer-Policy"] = "no-referrer"
    resp.headers["Content-Security-Policy"] = (
        "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; frame-ancestors 'none'")
    return resp


def make_app(hub: Hub) -> web.Application:
    app = web.Application(middlewares=[errors, hub.auth], client_max_size=64 * 1024)
    app.router.add_post("/api/login", hub.login)
    app.router.add_get("/api/items", hub.items)
    app.router.add_get("/api/weather", hub.weather)
    app.router.add_post("/api/chores", hub.add_chore)
    app.router.add_post("/api/chores/{id}/done", hub.toggle_chore)
    app.router.add_post("/api/dinner", hub.save_dinner)
    app.router.add_post("/api/focus", hub.set_focus)
    app.router.add_post("/api/memos", hub.send_memo)
    app.router.add_get("/api/push/key", hub.vapid)
    app.router.add_post("/api/push/subscribe", hub.subscribe)
    app.router.add_post("/api/push/unsubscribe", hub.unsubscribe)
    app.router.add_post("/api/phone/register", hub.phone_register)
    app.router.add_post("/api/phone/unregister", hub.phone_unregister)
    app.router.add_post("/api/school/login", hub.school_login)
    app.router.add_get("/api/school", hub.school)
    app.router.add_post("/api/school/{id}/seen", hub.school_seen)
    app.router.add_get("/api/lights", hub.lights_list)
    app.router.add_post("/api/lights/goodnight", hub.lights_goodnight)  # before the {id} route
    app.router.add_post("/api/lights/{id}", hub.light_set)
    app.router.add_get("/api/dinner/favourites", hub.dinner_favourites)
    app.router.add_post("/api/dinner/favourites", hub.save_dinner_favourites)
    app.router.add_get("/api/shopping", hub.shopping_list)
    app.router.add_post("/api/shopping", hub.shopping_add)
    app.router.add_post("/api/shopping/{id}/done", hub.shopping_done)
    app.router.add_post("/api/shopping/{id}/urgent", hub.shopping_urgent)
    app.router.add_post("/api/location", hub.location_share)
    app.router.add_get("/api/locations", hub.locations_list)
    app.router.add_post("/api/owntracks", hub.owntracks)
    app.router.add_post("/api/voice/ask", hub.voice_ask)
    app.router.add_get("/api/voice/status/{id}", hub.voice_status)
    app.router.add_post("/api/voice/stop", hub.voice_stop)
    app.router.add_get("/api/voice/next", hub.voice_next)
    app.router.add_post("/api/voice/reply", hub.voice_reply)

    async def index(request):
        return web.FileResponse(STATIC / "index.html")

    async def worker(request):
        # Served from the root so it can handle the whole site.
        return web.FileResponse(STATIC / "sw.js", headers={"Content-Type": "text/javascript"})

    app.router.add_get("/", index)
    app.router.add_get("/sw.js", worker)
    app.router.add_static("/", STATIC)
    app.cleanup_ctx.append(hub.watch)
    if hub.shopping:
        app.on_cleanup.append(lambda _: hub.shopping.close())

    async def close_locations(_):
        hub.locations.close()
    app.on_cleanup.append(close_locations)
    return app


def _phones_sender() -> fcm.Sender | None:
    """Firebase, if its service account key has been put on the server."""
    key = Path(os.getenv("FCM_SERVICE_ACCOUNT", STATE_DIR / "fcm_service_account.json"))
    if not key.exists():
        log.info("no %s, so Android memo alerts are off", key)
        return None
    return fcm.Sender(key)


def _home_lights() -> lights.Lights | None:
    """Smart Life, if the Tuya project's keys have been put on the server."""
    keys = Path(os.getenv("TUYA_KEYS", STATE_DIR / "tuya.json"))
    if not keys.exists():
        log.info("no %s, so lights are off", keys)
        return None
    return lights.Lights(keys)


def _home_shopping() -> shopping.Shopping | None:
    """Bring!, if the helper account's sign-in has been put on the server."""
    keys = Path(os.getenv("BRING_KEYS", STATE_DIR / "bring.json"))
    if not keys.exists():
        log.info("no %s, so the shopping list is off", keys)
        return None
    return shopping.Shopping(keys)


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    passcode = os.getenv("WEB_PASSCODE", "").strip()
    if not passcode:
        raise SystemExit("Set WEB_PASSCODE")
    host = os.getenv("WEB_HOST", "localhost")
    hub = Hub(_calendar(), Store(STATE_DIR), passcode, os.getenv("WEB_CONTACT") or f"https://{host}",
              _mailbox(), os.getenv("PARENT_PASSCODE", "").strip(), _phones_sender(), _home_lights(),
              _home_shopping(), voice_token=os.getenv("VOICE_WORKER_TOKEN", "").strip())
    web.run_app(make_app(hub), host=os.getenv("WEB_BIND", "127.0.0.1"), port=int(os.getenv("WEB_PORT", "8080")))


if __name__ == "__main__":
    main()
