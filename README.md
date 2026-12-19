# StepBridge

Reads daily steps and walking distance from Android Health Connect (read-only), syncs them on demand to your own HTTPS server, which exposes them to Claude (MCP connector) and ChatGPT (Custom GPT Action).

- `app/`: Android app (Kotlin, Compose). Package `com.stepbridge.companion`, minSdk 28.
- `backend/`: FastAPI + MCP server, SQLite storage, pytest suite.
- `openapi.yaml`: contract for ChatGPT Actions.
- `.github/workflows/build-apk.yml`: builds and tests everything; publishes the APK as a GitHub Release.
