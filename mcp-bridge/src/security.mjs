import crypto from "node:crypto";

const EMAIL_REGEX = /[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}/g;
const RAW_MAC_REGEX = /([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}/g;
const VALID_ID_REGEX = /^[a-zA-Z0-9_\-]{1,128}$/;

export function isValidDocId(id) {
  return typeof id === "string" && VALID_ID_REGEX.test(id);
}

export function scrubSensitiveText(input) {
  if (typeof input !== "string") return input;
  return input
    .replace(EMAIL_REGEX, "[REDACTED_EMAIL]")
    .replace(RAW_MAC_REGEX, (match) => {
      const tail = match.slice(-5).replace(":", "").toUpperCase();
      return `BLE-${tail}`;
    });
}

export function scrubDeep(value) {
  if (typeof value === "string") return scrubSensitiveText(value);
  if (Array.isArray(value)) return value.map(scrubDeep);
  if (value && typeof value === "object") {
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      out[k] = scrubDeep(v);
    }
    return out;
  }
  return value;
}

export function sha256Hex(bufferOrString) {
  return crypto.createHash("sha256").update(bufferOrString).digest("hex");
}

function b64urlEncode(input) {
  return Buffer.from(input).toString("base64url");
}

function b64urlDecode(str) {
  return Buffer.from(str, "base64url");
}

function signHmac(data, secret) {
  return crypto.createHmac("sha256", secret).update(data).digest("base64url");
}

export function signToken(payload, secret, ttlSec, nowSec = Math.floor(Date.now() / 1000)) {
  const header = b64urlEncode(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const body = b64urlEncode(
    JSON.stringify({
      ...payload,
      iat: nowSec,
      exp: nowSec + ttlSec,
    })
  );
  const signingInput = `${header}.${body}`;
  const sig = signHmac(signingInput, secret);
  return `${signingInput}.${sig}`;
}

export function verifyToken(token, secret, expected = {}, nowSec = Math.floor(Date.now() / 1000)) {
  if (typeof token !== "string") return { ok: false, reason: "missing_token" };
  const parts = token.split(".");
  if (parts.length !== 3) return { ok: false, reason: "malformed_token" };
  const [headerB64, bodyB64, sigB64] = parts;
  const expectedSig = signHmac(`${headerB64}.${bodyB64}`, secret);
  const actualBuf = Buffer.from(sigB64);
  const expectedBuf = Buffer.from(expectedSig);
  if (actualBuf.length !== expectedBuf.length || !crypto.timingSafeEqual(actualBuf, expectedBuf)) {
    return { ok: false, reason: "invalid_signature" };
  }
  let header;
  let payload;
  try {
    header = JSON.parse(b64urlDecode(headerB64).toString("utf8"));
    payload = JSON.parse(b64urlDecode(bodyB64).toString("utf8"));
  } catch {
    return { ok: false, reason: "invalid_json" };
  }
  if (header?.alg !== "HS256") return { ok: false, reason: "invalid_alg" };
  if (typeof payload.exp !== "number" || payload.exp <= nowSec) {
    return { ok: false, reason: "expired" };
  }
  if (expected.iss && payload.iss !== expected.iss) return { ok: false, reason: "invalid_iss" };
  if (expected.aud && payload.aud !== expected.aud) return { ok: false, reason: "invalid_aud" };
  if (expected.typ && payload.typ !== expected.typ) return { ok: false, reason: "invalid_typ" };
  return { ok: true, payload };
}

export function verifyPkceS256(codeVerifier, codeChallenge) {
  if (typeof codeVerifier !== "string" || codeVerifier.length < 43 || codeVerifier.length > 128) {
    return false;
  }
  if (typeof codeChallenge !== "string" || codeChallenge.length < 43) {
    return false;
  }
  const computed = crypto.createHash("sha256").update(codeVerifier, "ascii").digest("base64url");
  const a = Buffer.from(computed);
  const b = Buffer.from(codeChallenge);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

export function isAllowedRedirectUri(uriStr, allowLoopback = false) {
  if (typeof uriStr !== "string" || !uriStr) return false;
  let parsed;
  try {
    parsed = new URL(uriStr);
  } catch {
    return false;
  }
  if (parsed.hash) return false;
  if (parsed.protocol === "https:") return true;
  if (
    allowLoopback &&
    parsed.protocol === "http:" &&
    (parsed.hostname === "127.0.0.1" || parsed.hostname === "localhost")
  ) {
    return true;
  }
  return false;
}

export function readJsonBody(req, maxBytes = 65_536) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > maxBytes) {
        reject(Object.assign(new Error("Payload too large"), { statusCode: 413 }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      const raw = Buffer.concat(chunks).toString("utf8");
      if (!raw.trim()) return resolve({});
      try {
        resolve(JSON.parse(raw));
      } catch {
        reject(Object.assign(new Error("Invalid JSON body"), { statusCode: 400 }));
      }
    });
    req.on("error", reject);
  });
}

export function readRawBody(req, maxBytes = 65_536) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > maxBytes) {
        reject(Object.assign(new Error("Payload too large"), { statusCode: 413 }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

export function createSlidingRateLimiter(minIntervalMs) {
  let lastAcceptedMs = 0;
  return {
    tryAcquire(nowMs = Date.now()) {
      if (nowMs - lastAcceptedMs < minIntervalMs) {
        return {
          ok: false,
          retryAfterSec: Math.ceil((minIntervalMs - (nowMs - lastAcceptedMs)) / 1000),
        };
      }
      lastAcceptedMs = nowMs;
      return { ok: true, retryAfterSec: 0 };
    },
    reset() {
      lastAcceptedMs = 0;
    },
  };
}

export function setSecurityHeaders(res) {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Referrer-Policy", "no-referrer");
}

export function sendJson(res, statusCode, payload, extraHeaders = {}) {
  setSecurityHeaders(res);
  for (const [k, v] of Object.entries(extraHeaders)) {
    res.setHeader(k, v);
  }
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, { "Content-Type": "application/json; charset=utf-8" });
  res.end(body);
}
