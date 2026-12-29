import crypto from "node:crypto";

export const DEFAULT_PROJECT_ID = "ai-studio-applet-webapp-a9de4";
export const DEFAULT_DATABASE_ID =
  "ai-studio-android-healthco-4f5cc8ab-dd4a-4f8c-a660-0fd56cf6a779";
export const DEFAULT_DEVICE_ID = "pixel6_primary";

export function loadConfig(env = process.env) {
  const isProd = env.NODE_ENV === "production";
  const port = Number.parseInt(env.PORT || "8080", 10);
  const publicBaseUrl = (env.PUBLIC_BASE_URL || `http://localhost:${port}`).replace(/\/+$/, "");
  const firebaseProjectId = (env.FIREBASE_PROJECT_ID || DEFAULT_PROJECT_ID).trim();
  const firestoreDatabaseId = (env.FIRESTORE_DATABASE_ID || DEFAULT_DATABASE_ID).trim();
  const ownerFirebaseUid = (env.OWNER_FIREBASE_UID || "").trim();
  const ownerGoogleEmail = (env.OWNER_GOOGLE_EMAIL || "").trim().toLowerCase();
  const googleClientId = (env.GOOGLE_OAUTH_CLIENT_ID || "").trim();
  const googleClientSecret = (env.GOOGLE_OAUTH_CLIENT_SECRET || "").trim();
  const deviceId = (env.BRIDGE_DEVICE_ID || DEFAULT_DEVICE_ID).trim();
  const signingSecret =
    (env.MCP_TOKEN_SIGNING_SECRET || "").trim() ||
    (isProd ? "" : crypto.randomBytes(32).toString("base64url"));

  const config = {
    isProd,
    port: Number.isFinite(port) && port > 0 ? port : 8080,
    publicBaseUrl,
    firebaseProjectId,
    firestoreDatabaseId,
    ownerFirebaseUid,
    ownerGoogleEmail,
    googleClientId,
    googleClientSecret,
    signingSecret,
    deviceId,
    accessTokenTtlSec: 3600,
    authCodeTtlSec: 120,
    commandTtlMs: 180_000,
    heartbeatStaleMs: 90_000,
    minRunIntervalMs: 60_000,
    maxBodyBytes: 65_536,
  };

  if (isProd) {
    const missing = [];
    if (!config.publicBaseUrl.startsWith("https://")) missing.push("PUBLIC_BASE_URL (must be https://)");
    if (!config.ownerFirebaseUid) missing.push("OWNER_FIREBASE_UID");
    if (!config.googleClientId) missing.push("GOOGLE_OAUTH_CLIENT_ID");
    if (!config.googleClientSecret) missing.push("GOOGLE_OAUTH_CLIENT_SECRET");
    if (!config.signingSecret || config.signingSecret.length < 32) {
      missing.push("MCP_TOKEN_SIGNING_SECRET (min 32 chars)");
    }
    if (missing.length > 0) {
      throw new Error(`Missing required production config: ${missing.join(", ")}`);
    }
  }

  return config;
}
