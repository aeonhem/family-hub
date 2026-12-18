"""In-memory queue for Sally's voice assistant.

A parent's phone posts what was said; the laptop worker polls for the oldest
pending job, answers it, and posts the reply. Nothing is saved to disk.
"""
from __future__ import annotations

import time as clock
import uuid
from datetime import date
from typing import Callable

PEOPLE = ("Sally", "Julian")
MAX_TEXT = 500
COOLDOWN = 3.0          # seconds between asks
DAILY_LIMIT = 40
KEEP_JOBS = 30
PROCESSING_TIMEOUT = 45.0
TIMEOUT_REPLY = "Timed out waiting for the assistant."


class VoiceError(Exception):
    def __init__(self, message: str, status: int):
        super().__init__(message)
        self.message = message
        self.status = status


class VoiceQueue:
    def __init__(self, today: Callable[[], date], now: Callable[[], float] = clock.time,
                 mono: Callable[[], float] = clock.monotonic):
        self.today = today
        self.now = now
        self.mono = mono
        self.jobs: list[dict] = []
        self.stop_seq = 0
        self._last_ask: float | None = None
        self._day: date | None = None
        self._asks_today = 0

    def ask(self, text, person) -> dict:
        if person not in PEOPLE:
            raise VoiceError("Bad person", 400)
        if not isinstance(text, str) or not 1 <= len(text.strip()) <= MAX_TEXT:
            raise VoiceError(f"Text must be 1 to {MAX_TEXT} characters", 400)
        text = text.strip()
        mono = self.mono()
        if self._last_ask is not None and mono - self._last_ask < COOLDOWN:
            raise VoiceError("Please wait a moment before asking again.", 429)
        day = self.today()
        if day != self._day:
            self._day, self._asks_today = day, 0
        if self._asks_today >= DAILY_LIMIT:
            raise VoiceError(f"Daily voice limit reached ({DAILY_LIMIT}).", 429)
        self._last_ask = mono
        self._asks_today += 1
        job = {"id": uuid.uuid4().hex[:12], "text": text, "person": person, "status": "pending",
               "created_at": self.now(), "started_at": None, "reply": None, "action_summary": None}
        self.jobs.append(job)
        del self.jobs[:-KEEP_JOBS]
        return job

    def find(self, job_id) -> dict | None:
        return next((j for j in self.jobs if j["id"] == job_id), None)

    def status(self, job_id) -> dict | None:
        job = self.find(job_id)
        if not job:
            return None
        return {"id": job["id"], "status": job["status"], "reply": job["reply"],
                "action_summary": job["action_summary"]}

    def stop(self) -> int:
        self.stop_seq += 1
        return self.stop_seq

    def next(self) -> dict:
        now = self.now()
        for job in self.jobs:
            if job["status"] == "processing" and now - (job["started_at"] or now) > PROCESSING_TIMEOUT:
                job["status"], job["reply"] = "error", TIMEOUT_REPLY
        job = next((j for j in self.jobs if j["status"] == "pending"), None)
        if job:
            job["status"], job["started_at"] = "processing", now
        return {"job": {"id": job["id"], "text": job["text"], "person": job["person"]} if job else None,
                "stop_seq": self.stop_seq}

    def reply(self, job_id, status, reply, action_summary) -> bool:
        job = self.find(job_id)
        if not job:
            return False
        job["status"] = status
        job["reply"] = str(reply)[:2000] if reply is not None else None
        job["action_summary"] = str(action_summary)[:500] if action_summary else None
        return True
