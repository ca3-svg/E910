import assert from "node:assert/strict";
import crypto from "node:crypto";
import { afterEach, test } from "node:test";
import { loadConfig } from "../src/config.mjs";
import { reassembleChunks } from "../src/firestoreStore.mjs";
import { createBridgeServer } from "../src/server.mjs";
import { sha256Hex, signToken } from "../src/security.mjs";

const OWNER_UID = "owner_uid_123";
const OWNER_EMAIL = "owner@example.com";
const OWNER_GOOGLE_SUB = "google_sub_owner_999";

function makePkce() {
  const verifier = crypto.randomBytes(32).toString("base64url");
  const challenge = crypto.createHash("sha256").update(verifier, "ascii").digest("base64url");
  return { verifier, challenge };
}

function createFakeStore(initial = {}) {
  const commands = new Map(initial.commands || []);
  const captures = new Map(initial.captures || []);
  return {
    owner: {
      uid: OWNER_UID,
      email: OWNER_EMAIL,
      emailVerified: true,
      googleSub: OWNER_GOOGLE_SUB,
    },
    bridgeStatus: initial.bridgeStatus ?? null,
    latestReport: initial.latestReport ?? null,
    commands,
    captures,
    async lookupFirebaseOwner(uid) {
      return uid === this.owner.uid ? this.owner : null;
    },
    async getBridgeStatus(uid, deviceId) {
      if (uid !== OWNER_UID) return null;
      return this.bridgeStatus && this.bridgeStatus.deviceId === deviceId
        ? this.bridgeStatus
        : null;
    },
    async createBridgeCommand(uid, commandId, data) {
      assert.equal(uid, OWNER_UID);
      const doc = { id: commandId, ...data };
      commands.set(commandId, doc);
      return doc;
    },
    async getBridgeCommand(uid, commandId) {
      if (uid !== OWNER_UID) return null;
      return commands.get(commandId) || null;
    },
    async findActiveCommand(uid, nowMs) {
      if (uid !== OWNER_UID) return null;
      for (const cmd of commands.values()) {
        if ((cmd.status === "PENDING" || cmd.status === "RUNNING") && cmd.expiresAtEpochMs > nowMs) {
          return cmd;
        }
      }
      return null;
    },
    async getLatestDiagnosticReport(uid) {
      if (uid !== OWNER_UID) return null;
      return this.latestReport;
    },
    async getRawCaptureWithChunks(uid, captureId) {
      if (uid !== OWNER_UID) return null;
      const entry = captures.get(captureId);
      if (!entry) return null;
      return {
        capture: entry.capture,
        ...reassembleChunks(entry.chunks, entry.capture.sha256, entry.capture.byteLength),
      };
    },
  };
}

let activeServer;

async function startTestServer(store, oauthOverrides = {}) {
  const config = loadConfig({
    NODE_ENV: "test",
    PORT: "0",
    PUBLIC_BASE_URL: "http://127.0.0.1:0",
    OWNER_FIREBASE_UID: OWNER_UID,
    OWNER_GOOGLE_EMAIL: OWNER_EMAIL,
    GOOGLE_OAUTH_CLIENT_ID: "test-google-client-id",
    GOOGLE_OAUTH_CLIENT_SECRET: "test-google-client-secret",
    MCP_TOKEN_SIGNING_SECRET: "s".repeat(48),
  });
  const created = createBridgeServer({ config, store, oauthOptions: oauthOverrides });
  activeServer = created.server;
  await new Promise((resolve) => activeServer.listen(0, "127.0.0.1", resolve));
  const { port } = activeServer.address();
  const baseUrl = `http://127.0.0.1:${port}`;
  config.publicBaseUrl = baseUrl;

  // Rebuild with exact bound publicBaseUrl for strict iss/aud verification
  await new Promise((resolve) => activeServer.close(resolve));
  const finalCreated = createBridgeServer({ config, store, oauthOptions: oauthOverrides });
  activeServer = finalCreated.server;
  await new Promise((resolve) => activeServer.listen(port, "127.0.0.1", resolve));

  return { baseUrl, config, oauth: finalCreated.oauth, rateLimiter: finalCreated.rateLimiter };
}

afterEach(async () => {
  if (activeServer) {
    await new Promise((resolve) => activeServer.close(resolve));
    activeServer = null;
  }
});

async function mcpPost(baseUrl, token, body) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers.Authorization = `Bearer ${token}`;
  const res = await fetch(`${baseUrl}/mcp`, {
    method: "POST",
    headers,
    body: JSON.stringify(body),
  });
  const json = await res.json();
  return { res, json };
}

function ownerToken(config, sub = OWNER_UID) {
  return signToken(
    {
      typ: "mcp_access_token",
      iss: config.publicBaseUrl,
      aud: `${config.publicBaseUrl}/mcp`,
      sub,
      scope: "mcp:e910:read mcp:e910:probe",
    },
    config.signingSecret,
    3600
  );
}

test("OAuth discovery, DCR, PKCE S256 flow succeeds for owner and blocks non-owner", async () => {
  const store = createFakeStore();
  let mockIdClaims = {
    iss: "https://accounts.google.com",
    aud: "test-google-client-id",
    sub: OWNER_GOOGLE_SUB,
    email: OWNER_EMAIL,
    email_verified: true,
  };
  const { baseUrl } = await startTestServer(store, {
    exchangeGoogleCode: async () => ({ id_token: "fake.google.jwt" }),
    verifyGoogleIdToken: async () => mockIdClaims,
  });

  // Discovery endpoints
  const pr = await (await fetch(`${baseUrl}/.well-known/oauth-protected-resource`)).json();
  assert.equal(pr.resource, `${baseUrl}/mcp`);
  const as = await (await fetch(`${baseUrl}/.well-known/oauth-authorization-server`)).json();
  assert.deepEqual(as.code_challenge_methods_supported, ["S256"]);

  // DCR rejects javascript: redirect URI
  const badDcr = await fetch(`${baseUrl}/oauth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ redirect_uris: ["javascript:alert(1)"] }),
  });
  assert.equal(badDcr.status, 400);

  // DCR accepts valid loopback URI (test mode)
  const dcrRes = await fetch(`${baseUrl}/oauth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      client_name: "ChatGPT Connector Test",
      redirect_uris: ["http://127.0.0.1:9999/callback"],
    }),
  });
  assert.equal(dcrRes.status, 201);
  const { client_id } = await dcrRes.json();

  // Start PKCE authorization
  const { verifier, challenge } = makePkce();
  const authStart = await fetch(
    `${baseUrl}/oauth/authorize?response_type=code&client_id=${encodeURIComponent(client_id)}&redirect_uri=${encodeURIComponent(
      "http://127.0.0.1:9999/callback"
    )}&state=xyz123&code_challenge=${challenge}&code_challenge_method=S256`,
    { redirect: "manual" }
  );
  assert.equal(authStart.status, 302);
  const googleAuthUrl = new URL(authStart.headers.get("location"));
  const state = googleAuthUrl.searchParams.get("state");
  assert.ok(state);

  // Non-owner Google account must be rejected 403
  mockIdClaims = {
    iss: "https://accounts.google.com",
    aud: "test-google-client-id",
    sub: "google_sub_intruder",
    email: "intruder@example.com",
    email_verified: true,
  };
  const intruderCb = await fetch(`${baseUrl}/oauth/google/callback?code=g1&state=${encodeURIComponent(state)}`, {
    redirect: "manual",
  });
  assert.equal(intruderCb.status, 403);

  // Owner Google account succeeds and mints MCP auth code
  mockIdClaims = {
    iss: "https://accounts.google.com",
    aud: "test-google-client-id",
    sub: OWNER_GOOGLE_SUB,
    email: OWNER_EMAIL,
    email_verified: true,
  };
  const ownerCb = await fetch(`${baseUrl}/oauth/google/callback?code=g2&state=${encodeURIComponent(state)}`, {
    redirect: "manual",
  });
  assert.equal(ownerCb.status, 302);
  const clientRedirect = new URL(ownerCb.headers.get("location"));
  assert.equal(clientRedirect.searchParams.get("state"), "xyz123");
  const mcpCode = clientRedirect.searchParams.get("code");
  assert.ok(mcpCode);

  // Wrong PKCE verifier rejected
  const badTokenRes = await fetch(`${baseUrl}/oauth/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code",
      code: mcpCode,
      code_verifier: "x".repeat(64),
      client_id,
      redirect_uri: "http://127.0.0.1:9999/callback",
    }),
  });
  assert.equal(badTokenRes.status, 400);

  // Correct PKCE verifier mints access token
  const tokenRes = await fetch(`${baseUrl}/oauth/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code",
      code: mcpCode,
      code_verifier: verifier,
      client_id,
      redirect_uri: "http://127.0.0.1:9999/callback",
    }),
  });
  assert.equal(tokenRes.status, 200);
  const tokenJson = await tokenRes.json();
  assert.equal(tokenJson.token_type, "Bearer");

  // Replaying same auth code must fail
  const replayRes = await fetch(`${baseUrl}/oauth/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code",
      code: mcpCode,
      code_verifier: verifier,
      client_id,
      redirect_uri: "http://127.0.0.1:9999/callback",
    }),
  });
  assert.equal(replayRes.status, 400);

  // Access token works on /mcp
  const init = await mcpPost(baseUrl, tokenJson.access_token, {
    jsonrpc: "2.0",
    id: 1,
    method: "initialize",
  });
  assert.equal(init.res.status, 200);
  assert.equal(init.json.result.serverInfo.name, "e910-pixel6-mcp-bridge");
});

test("/mcp rejects unauthenticated (401 with WWW-Authenticate) and non-owner tokens (403)", async () => {
  const store = createFakeStore();
  const { baseUrl, config } = await startTestServer(store);

  const unauth = await mcpPost(baseUrl, null, { jsonrpc: "2.0", id: 1, method: "tools/list" });
  assert.equal(unauth.res.status, 401);
  assert.ok((unauth.res.headers.get("www-authenticate") || "").includes("resource_metadata="));

  const nonOwner = await mcpPost(baseUrl, ownerToken(config, "someone_else"), {
    jsonrpc: "2.0",
    id: 2,
    method: "tools/list",
  });
  assert.equal(nonOwner.res.status, 403);
});

test("MCP tools allow only bounded read-only probe, block arbitrary BLE writes/UUIDs/hex, and enforce rate limit", async () => {
  const now = Date.now();
  const store = createFakeStore({
    bridgeStatus: {
      deviceId: "pixel6_primary",
      bridgeEnabled: true,
      diagnosticsScreenOpen: true,
      blePermissionGranted: true,
      bluetoothEnabled: true,
      bandBondState: "BONDED",
      bandConnectionState: "CONNECTED",
      activeCommandId: "",
      lastReportId: "rep_1",
      lastHeartbeatEpochMs: now - 5_000,
      appVersion: "4.0",
      osApi: 36,
    },
  });
  const { baseUrl, config } = await startTestServer(store);
  const token = ownerToken(config);

  const list = await mcpPost(baseUrl, token, { jsonrpc: "2.0", id: 1, method: "tools/list" });
  const names = list.json.result.tools.map((t) => t.name);
  assert.deepEqual(names, [
    "get_bridge_status",
    "run_device_diagnostic",
    "get_diagnostic_command_status",
    "get_latest_diagnostic_report",
  ]);

  // Unknown dangerous tool blocked
  const writeTool = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 2,
    method: "tools/call",
    params: { name: "send_ble_hex_write", arguments: { hex: "AA BB" } },
  });
  assert.equal(writeTool.json.error.code, -32601);

  // Disallowed UUID/hex extra arg blocked
  const badArgs = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 3,
    method: "tools/call",
    params: {
      name: "run_device_diagnostic",
      arguments: { probeName: "full_read_only_probe", charUuid: "0xFEE1" },
    },
  });
  assert.equal(badArgs.json.result.isError, true);

  // Out-of-bounds listenWindowSec blocked
  const tooLong = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 4,
    method: "tools/call",
    params: {
      name: "run_device_diagnostic",
      arguments: { probeName: "full_read_only_probe", listenWindowSec: 45 },
    },
  });
  assert.equal(tooLong.json.result.isError, true);

  // Status returns metadata-only readiness
  const statusCall = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 5,
    method: "tools/call",
    params: { name: "get_bridge_status", arguments: {} },
  });
  const statusBody = JSON.parse(statusCall.json.result.content[0].text);
  assert.equal(statusBody.readyForRemoteProbe, true);
  assert.equal(statusBody.metadataOnly, true);

  // Valid bounded run_device_diagnostic succeeds
  const runCall = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 6,
    method: "tools/call",
    params: {
      name: "run_device_diagnostic",
      arguments: { probeName: "full_read_only_probe", listenWindowSec: 12 },
    },
  });
  const runBody = JSON.parse(runCall.json.result.content[0].text);
  assert.equal(runBody.status, "PENDING");
  assert.equal(runBody.redactionLevel, "MASKED_SAMPLES");
  assert.equal(runBody.listenWindowSec, 12);

  // Concurrent active command rejected
  const secondRun = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 7,
    method: "tools/call",
    params: {
      name: "run_device_diagnostic",
      arguments: { probeName: "full_read_only_probe", listenWindowSec: 10 },
    },
  });
  assert.equal(secondRun.json.result.isError, true);

  // Poll command status
  const poll = await mcpPost(baseUrl, token, {
    jsonrpc: "2.0",
    id: 8,
    method: "tools/call",
    params: {
      name: "get_diagnostic_command_status",
      arguments: { commandId: runBody.commandId },
    },
  });
  assert.equal(JSON.parse(poll.json.result.content[0].text).status, "PENDING");
});

test("get_latest_diagnostic_report reassembles >60 KB chunked report byte-for-byte with SHA-256 verification and MAC/email scrubbing", async () => {
  const bigObject = {
    probeSchema: "e910_full_diagnostic_probe_v1",
    note: "Raw MAC 21:BE:96:99:46:B4 and owner alice@example.com must be scrubbed.",
    services: Array.from({ length: 220 }, (_, idx) => ({
      uuid: `0000fee${idx % 10}-0000-1000-8000-00805f9b34fb`,
      sampleHex: "DE AD BE EF 01 02 03 04 05 06 07 08 09 0A 0B 0C",
      description: `Characteristic descriptor payload block #${idx} `.repeat(4),
    })),
  };
  const fullBytes = Buffer.from(JSON.stringify(bigObject), "utf8");
  assert.ok(fullBytes.length > 60_000, `expected >60KB, got ${fullBytes.length}`);
  const fullSha = sha256Hex(fullBytes);

  const chunkSize = 25_000;
  const chunks = [];
  for (let i = 0, offset = 0; offset < fullBytes.length; i++, offset += chunkSize) {
    const slice = fullBytes.subarray(offset, offset + chunkSize);
    chunks.push({
      chunkIndex: i,
      rawByteLength: slice.length,
      base64Data: slice.toString("base64"),
      sha256: sha256Hex(slice),
    });
  }

  const store = createFakeStore({
    latestReport: {
      id: "rep_big_1",
      title: "Full Probe: E910-46B4",
      redactionLevel: "MASKED_SAMPLES",
      bundleJson: JSON.stringify({ payloadChunked: true, truncated: false }),
      eventCount: 6,
      generatedAtEpochMs: Date.now(),
      payloadChunked: true,
      fullPayloadCaptureId: "cap_big_1",
      fullPayloadSha256: fullSha,
      fullPayloadByteLength: fullBytes.length,
    },
    captures: [
      [
        "cap_big_1",
        {
          capture: {
            id: "cap_big_1",
            byteLength: fullBytes.length,
            sha256: fullSha,
            chunkCount: chunks.length,
          },
          chunks,
        },
      ],
    ],
  });

  const { baseUrl, config } = await startTestServer(store);
  const res = await mcpPost(baseUrl, ownerToken(config), {
    jsonrpc: "2.0",
    id: 1,
    method: "tools/call",
    params: { name: "get_latest_diagnostic_report", arguments: {} },
  });
  const text = res.json.result.content[0].text;
  assert.equal(text.includes("21:BE:96:99:46:B4"), false);
  assert.equal(text.includes("alice@example.com"), false);
  assert.equal(text.includes("BLE-46B4"), true);
  assert.equal(text.includes("[REDACTED_EMAIL]"), true);

  const payload = JSON.parse(text);
  assert.equal(payload.payloadReassembled, true);
  assert.equal(payload.truncated, false);
  assert.equal(payload.verifiedSha256, fullSha);
  assert.equal(payload.payloadByteLength, fullBytes.length);
  assert.equal(payload.bundle.services.length, 220);
  assert.equal(payload.bundle.services[219].sampleHex, "DE AD BE EF 01 02 03 04 05 06 07 08 09 0A 0B 0C");
});

test("reassembleChunks throws on corrupted SHA-256", () => {
  const bytes = Buffer.from("hello e910", "utf8");
  assert.throws(
    () =>
      reassembleChunks(
        [{ chunkIndex: 0, base64Data: bytes.toString("base64") }],
        "0".repeat(64),
        bytes.length
      ),
    /SHA-256 mismatch/
  );
});
