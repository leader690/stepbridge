import contextlib
import hmac
import os
import sqlite3
import time
from datetime import date
from typing import List, Optional

from fastapi import FastAPI, Header, HTTPException, Query, Request
from mcp.server.fastmcp import FastMCP
from mcp.server.transport_security import TransportSecuritySettings
from pydantic import BaseModel, Field

DB_PATH = os.getenv("STEPBRIDGE_DB", "stepbridge.sqlite3")
DATABASE_URL = os.getenv("DATABASE_URL")
TOKEN = os.getenv("STEPBRIDGE_API_TOKEN")
MIN_TOKEN_LEN = 32
if TOKEN is not None and len(TOKEN) < MIN_TOKEN_LEN:
    raise RuntimeError(f"STEPBRIDGE_API_TOKEN must be at least {MIN_TOKEN_LEN} characters")


def db():
    # Vercel uses Neon Postgres; SQLite remains available for local development and tests.
    if DATABASE_URL:
        import psycopg
        conn = psycopg.connect(DATABASE_URL, connect_timeout=5)
        conn.execute("""CREATE TABLE IF NOT EXISTS public.daily_activity (
            activity_date DATE PRIMARY KEY,
            steps INTEGER NOT NULL CHECK (steps >= 0),
            walking_distance_m NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (walking_distance_m >= 0),
            source TEXT NOT NULL DEFAULT 'Health Connect',
            updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
        )""")
        return conn
    conn = sqlite3.connect(DB_PATH)
    conn.execute("""CREATE TABLE IF NOT EXISTS daily_activity (
        activity_date TEXT PRIMARY KEY,
        steps INTEGER NOT NULL CHECK (steps >= 0),
        walking_distance_m REAL NOT NULL DEFAULT 0 CHECK (walking_distance_m >= 0),
        source TEXT NOT NULL DEFAULT 'Health Connect',
        updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
    )""")
    return conn


class DailyActivity(BaseModel):
    date: date
    steps: int = Field(ge=0)
    walking_distance_m: float = Field(ge=0)
    source: str = "Health Connect"


def _token_ok(candidate: Optional[str]) -> bool:
    return bool(TOKEN) and bool(candidate) and hmac.compare_digest(candidate, TOKEN)


# Simple in-memory brute-force throttle: 20 failures / 10 min per client IP.
_FAILS: dict = {}
_WINDOW, _MAX_FAILS = 600, 20


def _throttled(ip: str) -> bool:
    now = time.time()
    hits = [t for t in _FAILS.get(ip, []) if now - t < _WINDOW]
    _FAILS[ip] = hits
    return len(hits) >= _MAX_FAILS


def _record_fail(ip: str):
    _FAILS.setdefault(ip, []).append(time.time())


def auth(request: Request, authorization: Optional[str]):
    if not TOKEN:
        raise HTTPException(503, "API token is not configured")
    ip = request.client.host if request.client else "?"
    if _throttled(ip):
        raise HTTPException(429, "Too many failed attempts")
    if not _token_ok((authorization or "").removeprefix("Bearer ")):
        _record_fail(ip)
        raise HTTPException(401, "Invalid bearer token")


def _upsert(conn, a: DailyActivity):
    placeholders = "%s,%s,%s,%s" if DATABASE_URL else "?,?,?,?"
    conn.execute(
        f"INSERT INTO daily_activity(activity_date,steps,walking_distance_m,source) VALUES({placeholders}) "
        "ON CONFLICT(activity_date) DO UPDATE SET steps=excluded.steps, "
        "walking_distance_m=excluded.walking_distance_m, source=excluded.source, updated_at=CURRENT_TIMESTAMP",
        (a.date.isoformat(), a.steps, a.walking_distance_m, a.source),
    )


def _query(from_date: date, to_date: date):
    if to_date < from_date or (to_date - from_date).days > 366:
        raise ValueError("Choose a valid range of up to 367 calendar days")
    with db() as conn:
        placeholders = "%s AND %s" if DATABASE_URL else "? AND ?"
        rows = conn.execute(
            "SELECT activity_date,steps,walking_distance_m,source FROM daily_activity "
            f"WHERE activity_date BETWEEN {placeholders} ORDER BY activity_date",
            (from_date.isoformat(), to_date.isoformat()),
        ).fetchall()
    return [
        {"date": r[0].isoformat() if hasattr(r[0], "isoformat") else r[0],
         "steps": r[1], "walking_distance_m": float(r[2]), "source": r[3]}
        for r in rows
    ]


# ---------- MCP server (for Claude custom connectors) ----------
mcp = FastMCP(
    "StepBridge",
    stateless_http=True,
    json_response=True,
    transport_security=TransportSecuritySettings(
        enable_dns_rebinding_protection=True,
        allowed_hosts=["*.vercel.app", "localhost:*", "127.0.0.1:*"],
        allowed_origins=["https://*.vercel.app", "http://localhost:*"],
    ),
)


@mcp.tool()
def get_daily_activity(from_date: str, to_date: str) -> dict:
    """Daily step counts and walking distance (metres) between two ISO dates (YYYY-MM-DD), inclusive. Max 367 days."""
    try:
        return {"activities": _query(date.fromisoformat(from_date), date.fromisoformat(to_date))}
    except ValueError as e:
        return {"error": str(e)}


@mcp.tool()
def get_latest_activity(days: int = 7) -> dict:
    """Most recent N days (1-90) of steps and walking distance that have been synced from the phone."""
    days = max(1, min(days, 90))
    with db() as conn:
        limit_placeholder = "%s" if DATABASE_URL else "?"
        rows = conn.execute(
            "SELECT activity_date,steps,walking_distance_m,source FROM daily_activity "
            f"ORDER BY activity_date DESC LIMIT {limit_placeholder}",
            (days,),
        ).fetchall()
    return {
        "activities": [
            {"date": r[0].isoformat() if hasattr(r[0], "isoformat") else r[0],
             "steps": r[1], "walking_distance_m": float(r[2]), "source": r[3]}
            for r in reversed(rows)
        ]
    }


_mcp_app = mcp.streamable_http_app()


@contextlib.asynccontextmanager
async def lifespan(_: FastAPI):
    async with mcp.session_manager.run():
        yield


app = FastAPI(title="StepBridge Activity API", version="0.2.0", lifespan=lifespan,
              docs_url=None, redoc_url=None, openapi_url=None)


@app.get("/health")
def health():
    return {"ok": True, "service": "StepBridge"}


@app.post("/v1/activity/daily")
def upsert_activity(request: Request, payload: DailyActivity, authorization: Optional[str] = Header(None)):
    auth(request, authorization)
    with db() as conn:
        _upsert(conn, payload)
    return {"saved": True, "date": payload.date.isoformat()}


@app.post("/v1/activity/daily/batch")
def upsert_batch(request: Request, payload: List[DailyActivity], authorization: Optional[str] = Header(None)):
    auth(request, authorization)
    if len(payload) > 400:
        raise HTTPException(400, "Max 400 days per batch")
    with db() as conn:
        for a in payload:
            _upsert(conn, a)
    return {"saved": len(payload)}


@app.get("/v1/activity/daily")
def get_activity(
    request: Request,
    from_date: date = Query(..., alias="from"),
    to_date: date = Query(..., alias="to"),
    authorization: Optional[str] = Header(None),
):
    auth(request, authorization)
    try:
        return {"activities": _query(from_date, to_date)}
    except ValueError as e:
        raise HTTPException(400, str(e))


# ---------- MCP mounting with auth ----------
# Claude's custom-connector dialog supports OAuth, no auth, or (beta, limited orgs) a fixed header.
# So /mcp accepts EITHER "Authorization: Bearer <token>" OR the token in the path:
#   https://host/t/<token>/mcp   (use this URL in Claude if you have no header option)
class McpAuth:
    def __init__(self, inner):
        self.inner = inner

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            return await self.inner(scope, receive, send)
        path = scope["path"]
        client = scope.get("client")
        ip = client[0] if client else "?"
        ok = False
        if (path.startswith("/t/") or path.startswith("/mcp")) and _throttled(ip):
            body = b'{"error":"too many failed attempts"}'
            await send({"type": "http.response.start", "status": 429,
                        "headers": [(b"content-type", b"application/json"),
                                    (b"content-length", str(len(body)).encode())]})
            await send({"type": "http.response.body", "body": body})
            return
        if path.startswith("/t/"):
            parts = path.split("/", 3)  # ['', 't', token, 'mcp...']
            if len(parts) == 4 and _token_ok(parts[2]):
                ok = True
                scope = dict(scope, path="/" + parts[3], raw_path=("/" + parts[3]).encode())
        elif path.startswith("/mcp"):
            hdrs = {k.decode().lower(): v.decode() for k, v in scope["headers"]}
            ok = _token_ok(hdrs.get("authorization", "").removeprefix("Bearer "))
        else:
            return await self.inner(scope, receive, send)
        if not ok:
            _record_fail(ip)
            body = b'{"error":"unauthorized"}'
            await send({"type": "http.response.start", "status": 401,
                        "headers": [(b"content-type", b"application/json"),
                                    (b"content-length", str(len(body)).encode())]})
            await send({"type": "http.response.body", "body": body})
            return
        # Starlette sub-app serves /mcp itself
        await _mcp_app(scope, receive, send)


app.add_middleware(McpAuth)
