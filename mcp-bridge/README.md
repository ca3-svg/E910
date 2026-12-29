# E910 Remote MCP Bridge (Cloud Run — Phase 1)

Standalone, zero-dependency Node.js 22 service bridging a ChatGPT Remote MCP Connector to the owner's Pixel 6 Health Coach app through Firebase Firestore.

This folder is intentionally **not** part of the Android Gradle build (`settings.gradle.kts`).

## Exposed MCP Tools (Strict Allow-List)
- `get_bridge_status` — metadata-only Pixel 6 heartbeat, Diagnostics-tab visibility, toggle state, BLE permission/bond/connection state, active job.
- `run_device_diagnostic` — queues `RUN_FULL_PROBE` (`probeName: "full_read_only_probe"`, `listenWindowSec: 5..20`, `redactionLevel: "MASKED_SAMPLES"`, 3-minute TTL, rate-limited).
- `get_diagnostic_command_status` — checks lifecycle status and result pointers for a `commandId`.
- `get_latest_diagnostic_report` — returns the newest `MASKED_SAMPLES` report, transparently reassembling chunked `raw_captures` payloads (>45 KB) and verifying SHA-256 integrity.

Unreachable by design: arbitrary BLE writes/UUIDs/hex payloads, pairing resets, firmware/DFU, record deletion, and remote settings changes.

## Local Tests
```bash
cd mcp-bridge
npm test
```

## Owner Deployment Steps (Not Automated by AI Studio)
1. Enable Cloud Run, Cloud Build, Artifact Registry, and Secret Manager in GCP project `ai-studio-applet-webapp-a9de4`.
2. Create a least-privilege runtime service account (e.g., `e910-mcp-bridge-sa`) with:
   - `roles/datastore.user`
   - `roles/secretmanager.secretAccessor`
   - No service-account JSON keys should ever be created or committed.
3. Create a Google OAuth 2.0 Web Client with authorized redirect URI:
   - `https://<your-cloud-run-url>/oauth/google/callback`
4. Store secrets in Google Secret Manager:
   - `GOOGLE_OAUTH_CLIENT_ID`
   - `GOOGLE_OAUTH_CLIENT_SECRET`
   - `MCP_TOKEN_SIGNING_SECRET` (random 32+ byte secret)
5. Deploy `mcp-bridge/` to Cloud Run (`--allow-unauthenticated` so ChatGPT can reach `/mcp` and `/.well-known/*`; every `/mcp` call enforces OAuth Bearer + single `OWNER_FIREBASE_UID` match) with non-secret env vars from `.env.example` and Secret Manager bindings.
6. Deploy updated `firestore.rules` to database `ai-studio-android-healthco-4f5cc8ab-dd4a-4f8c-a660-0fd56cf6a779`.
7. In ChatGPT → Settings → Connectors/Apps, add `https://<your-cloud-run-url>/mcp` with OAuth authentication and sign in once with your owner Google account.
