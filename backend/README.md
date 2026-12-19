# StepBridge API

REST (for ChatGPT Actions) + MCP (for Claude) in one FastAPI app.

## Run locally
```bash
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
export STEPBRIDGE_API_TOKEN="$(python -c 'import secrets;print(secrets.token_urlsafe(48))')"
uvicorn main:app --port 8000 --no-access-log
```

## Endpoints
- `GET /health`
- `POST /v1/activity/daily`, `POST /v1/activity/daily/batch`, `GET /v1/activity/daily?from=&to=` (Bearer token)
- `/mcp` (Bearer header) or `/t/<token>/mcp` (token in path). Tools: `get_daily_activity`, `get_latest_activity`.

## Security notes
- Token must be at least 32 chars or the server refuses to start.
- 20 failed auth attempts per IP per 10 minutes returns 429.
- Run with `--no-access-log` (the Dockerfile does) so a token in a URL path is not logged.
- API docs and OpenAPI schema endpoints are disabled.

## Deploy
Any host with HTTPS (Render, Railway, Fly.io) using the included `Dockerfile`. Set `STEPBRIDGE_API_TOKEN` as a secret and attach a persistent disk mounted at `/data`, otherwise SQLite is wiped on every redeploy.
