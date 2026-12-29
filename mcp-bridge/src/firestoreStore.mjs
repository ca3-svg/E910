import { isValidDocId, sha256Hex } from "./security.mjs";

const METADATA_TOKEN_URL =
  "http://169.254.169.254/computeMetadata/v1/instance/service-accounts/default/token";

export function encodeFirestoreValue(val) {
  if (val === null || val === undefined) return { nullValue: null };
  if (val instanceof Date) return { timestampValue: val.toISOString() };
  if (typeof val === "boolean") return { booleanValue: val };
  if (typeof val === "number") {
    return Number.isInteger(val) ? { integerValue: String(val) } : { doubleValue: val };
  }
  if (typeof val === "string") return { stringValue: val };
  if (Array.isArray(val)) {
    return { arrayValue: { values: val.map(encodeFirestoreValue) } };
  }
  if (typeof val === "object") {
    const fields = {};
    for (const [k, v] of Object.entries(val)) {
      if (v !== undefined) fields[k] = encodeFirestoreValue(v);
    }
    return { mapValue: { fields } };
  }
  return { stringValue: String(val) };
}

export function decodeFirestoreValue(val) {
  if (!val || typeof val !== "object") return null;
  if ("nullValue" in val) return null;
  if ("booleanValue" in val) return Boolean(val.booleanValue);
  if ("integerValue" in val) return Number.parseInt(val.integerValue, 10);
  if ("doubleValue" in val) return Number(val.doubleValue);
  if ("timestampValue" in val) return val.timestampValue;
  if ("stringValue" in val) return val.stringValue;
  if ("arrayValue" in val) {
    return (val.arrayValue.values || []).map(decodeFirestoreValue);
  }
  if ("mapValue" in val) {
    return decodeFirestoreFields(val.mapValue.fields || {});
  }
  return null;
}

export function decodeFirestoreFields(fields = {}) {
  const out = {};
  for (const [k, v] of Object.entries(fields)) {
    out[k] = decodeFirestoreValue(v);
  }
  return out;
}

export function docFromRest(doc) {
  if (!doc || !doc.name) return null;
  const segments = doc.name.split("/");
  return {
    id: segments[segments.length - 1],
    ...decodeFirestoreFields(doc.fields || {}),
  };
}

export function reassembleChunks(chunks, expectedSha256 = "", expectedByteLength = -1) {
  const sorted = [...chunks].sort((a, b) => (a.chunkIndex ?? 0) - (b.chunkIndex ?? 0));
  const buffers = sorted.map((c) => {
    const b64 = typeof c.base64Data === "string" ? c.base64Data : "";
    return Buffer.from(b64, "base64");
  });
  const combined = Buffer.concat(buffers);
  const actualSha256 = sha256Hex(combined);
  if (expectedByteLength >= 0 && combined.length !== expectedByteLength) {
    throw new Error(
      `Chunked payload length mismatch: expected ${expectedByteLength} bytes, got ${combined.length}`
    );
  }
  if (expectedSha256 && actualSha256.toLowerCase() !== expectedSha256.toLowerCase()) {
    throw new Error(
      `Chunked payload SHA-256 mismatch: expected ${expectedSha256.slice(0, 12)}, got ${actualSha256.slice(0, 12)}`
    );
  }
  return {
    utf8Text: combined.toString("utf8"),
    byteLength: combined.length,
    sha256: actualSha256,
    chunkCount: sorted.length,
  };
}

export function createFirestoreRestStore(config) {
  let cachedToken = null;
  let cachedTokenExpiryMs = 0;

  const baseUrl = `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(
    config.firebaseProjectId
  )}/databases/${encodeURIComponent(config.firestoreDatabaseId)}/documents`;

  async function getAccessToken() {
    if (process.env.FIRESTORE_ACCESS_TOKEN) {
      return process.env.FIRESTORE_ACCESS_TOKEN;
    }
    const now = Date.now();
    if (cachedToken && now < cachedTokenExpiryMs - 60_000) {
      return cachedToken;
    }
    const res = await fetch(METADATA_TOKEN_URL, {
      headers: { "Metadata-Flavor": "Google" },
    });
    if (!res.ok) {
      throw new Error(`Unable to fetch Cloud Run service-account token (HTTP ${res.status})`);
    }
    const json = await res.json();
    cachedToken = json.access_token;
    cachedTokenExpiryMs = now + (Number(json.expires_in) || 300) * 1000;
    return cachedToken;
  }

  async function apiFetch(url, options = {}) {
    const token = await getAccessToken();
    const res = await fetch(url, {
      ...options,
      headers: {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
        ...(options.headers || {}),
      },
    });
    if (res.status === 404) return null;
    if (!res.ok) {
      const text = await res.text().catch(() => "");
      throw new Error(`Firestore REST error HTTP ${res.status}: ${text.slice(0, 200)}`);
    }
    return res.json();
  }

  async function lookupFirebaseOwner(ownerUid) {
    if (!isValidDocId(ownerUid)) throw new Error("Invalid owner UID format");
    const token = await getAccessToken();
    const url = `https://identitytoolkit.googleapis.com/v1/projects/${encodeURIComponent(
      config.firebaseProjectId
    )}/accounts:lookup`;
    const res = await fetch(url, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ localId: [ownerUid] }),
    });
    if (!res.ok) {
      throw new Error(`Firebase Auth owner lookup failed (HTTP ${res.status})`);
    }
    const json = await res.json();
    const user = (json.users || []).find((u) => u.localId === ownerUid);
    if (!user) return null;
    const googleProvider = (user.providerUserInfo || []).find(
      (p) => p.providerId === "google.com"
    );
    return {
      uid: user.localId,
      email: (user.email || "").toLowerCase(),
      emailVerified: Boolean(user.emailVerified),
      googleSub: googleProvider?.rawId || null,
    };
  }

  async function getBridgeStatus(ownerUid, deviceId) {
    if (!isValidDocId(ownerUid) || !isValidDocId(deviceId)) return null;
    const doc = await apiFetch(
      `${baseUrl}/users/${encodeURIComponent(ownerUid)}/bridge_status/${encodeURIComponent(deviceId)}`
    );
    return docFromRest(doc);
  }

  async function createBridgeCommand(ownerUid, commandId, commandData) {
    if (!isValidDocId(ownerUid) || !isValidDocId(commandId)) {
      throw new Error("Invalid owner UID or command ID");
    }
    const url = `${baseUrl}/users/${encodeURIComponent(
      ownerUid
    )}/bridge_commands?documentId=${encodeURIComponent(commandId)}`;
    const fields = {};
    for (const [k, v] of Object.entries(commandData)) {
      fields[k] = encodeFirestoreValue(v);
    }
    const doc = await apiFetch(url, {
      method: "POST",
      body: JSON.stringify({ fields }),
    });
    return docFromRest(doc);
  }

  async function getBridgeCommand(ownerUid, commandId) {
    if (!isValidDocId(ownerUid) || !isValidDocId(commandId)) return null;
    const doc = await apiFetch(
      `${baseUrl}/users/${encodeURIComponent(ownerUid)}/bridge_commands/${encodeURIComponent(commandId)}`
    );
    return docFromRest(doc);
  }

  async function findActiveCommand(ownerUid, nowEpochMs = Date.now()) {
    if (!isValidDocId(ownerUid)) return null;
    const queryUrl = `${baseUrl}/users/${encodeURIComponent(ownerUid)}:runQuery`;
    const rows = await apiFetch(queryUrl, {
      method: "POST",
      body: JSON.stringify({
        structuredQuery: {
          from: [{ collectionId: "bridge_commands" }],
          where: {
            fieldFilter: {
              field: { fieldPath: "status" },
              op: "IN",
              value: {
                arrayValue: {
                  values: [{ stringValue: "PENDING" }, { stringValue: "RUNNING" }],
                },
              },
            },
          },
          limit: 5,
        },
      }),
    });
    const docs = (rows || [])
      .map((r) => docFromRest(r.document))
      .filter((d) => d && (d.expiresAtEpochMs || 0) > nowEpochMs);
    return docs[0] || null;
  }

  async function getLatestDiagnosticReport(ownerUid) {
    if (!isValidDocId(ownerUid)) return null;
    const queryUrl = `${baseUrl}/users/${encodeURIComponent(ownerUid)}:runQuery`;
    const rows = await apiFetch(queryUrl, {
      method: "POST",
      body: JSON.stringify({
        structuredQuery: {
          from: [{ collectionId: "diagnostic_reports" }],
          orderBy: [{ field: { fieldPath: "generatedAtEpochMs" }, direction: "DESCENDING" }],
          limit: 1,
        },
      }),
    });
    const first = (rows || []).map((r) => docFromRest(r.document)).find(Boolean);
    return first || null;
  }

  async function getRawCaptureWithChunks(ownerUid, captureId) {
    if (!isValidDocId(ownerUid) || !isValidDocId(captureId)) return null;
    const capDoc = await apiFetch(
      `${baseUrl}/users/${encodeURIComponent(ownerUid)}/raw_captures/${encodeURIComponent(captureId)}`
    );
    const capture = docFromRest(capDoc);
    if (!capture) return null;

    const queryUrl = `${baseUrl}/users/${encodeURIComponent(ownerUid)}/raw_captures/${encodeURIComponent(
      captureId
    )}:runQuery`;
    const rows = await apiFetch(queryUrl, {
      method: "POST",
      body: JSON.stringify({
        structuredQuery: {
          from: [{ collectionId: "chunks" }],
          orderBy: [{ field: { fieldPath: "chunkIndex" }, direction: "ASCENDING" }],
          limit: 512,
        },
      }),
    });
    const chunks = (rows || []).map((r) => docFromRest(r.document)).filter(Boolean);
    const reassembled = reassembleChunks(
      chunks,
      capture.sha256 || "",
      typeof capture.byteLength === "number" ? capture.byteLength : -1
    );
    return { capture, ...reassembled };
  }

  return {
    lookupFirebaseOwner,
    getBridgeStatus,
    createBridgeCommand,
    getBridgeCommand,
    findActiveCommand,
    getLatestDiagnosticReport,
    getRawCaptureWithChunks,
  };
}
