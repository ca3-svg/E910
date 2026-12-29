import crypto from "node:crypto";
import {
  isAllowedRedirectUri,
  readJsonBody,
  readRawBody,
  sendJson,
  setSecurityHeaders,
  signToken,
  verifyPkceS256,
  verifyToken,
} from "./security.mjs";

const OAUTH_SCOPE = "mcp:e910:read mcp:e910:probe";

export function createOAuthController({
  config,
  store,
  exchangeGoogleCode = null,
  verifyGoogleIdToken = null,
}) {
  const registeredClients = new Map();
  const usedAuthCodes = new Set();

  const issuer = config.publicBaseUrl;
  const resourceUrl = `${config.publicBaseUrl}/mcp`;
  const protectedResourceMetadataUrl = `${config.publicBaseUrl}/.well-known/oauth-protected-resource`;

  const doExchangeGoogleCode =
    exchangeGoogleCode ||
    (async (code, redirectUri) => {
      const body = new URLSearchParams({
        code,
        client_id: config.googleClientId,
        client_secret: config.googleClientSecret,
        redirect_uri: redirectUri,
        grant_type: "authorization_code",
      });
      const res = await fetch("https://oauth2.googleapis.com/token", {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: body.toString(),
      });
      if (!res.ok) {
        throw new Error(`Google token exchange failed (HTTP ${res.status})`);
      }
      return res.json();
    });

  const doVerifyGoogleIdToken =
    verifyGoogleIdToken ||
    (async (idToken) => {
      const url = `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`;
      const res = await fetch(url);
      if (!res.ok) {
        throw new Error(`Google ID token verification failed (HTTP ${res.status})`);
      }
      return res.json();
    });

  function handleProtectedResourceMetadata(res) {
    sendJson(res, 200, {
      resource: resourceUrl,
      authorization_servers: [issuer],
      scopes_supported: ["mcp:e910:read", "mcp:e910:probe"],
      bearer_methods_supported: ["header"],
    });
  }

  function handleAuthServerMetadata(res) {
    sendJson(res, 200, {
      issuer,
      authorization_endpoint: `${issuer}/oauth/authorize`,
      token_endpoint: `${issuer}/oauth/token`,
      registration_endpoint: `${issuer}/oauth/register`,
      response_types_supported: ["code"],
      grant_types_supported: ["authorization_code"],
      code_challenge_methods_supported: ["S256"],
      token_endpoint_auth_methods_supported: ["none"],
      scopes_supported: ["mcp:e910:read", "mcp:e910:probe"],
    });
  }

  async function handleRegister(req, res) {
    let body;
    try {
      body = await readJsonBody(req, config.maxBodyBytes);
    } catch (err) {
      return sendJson(res, err.statusCode || 400, { error: "invalid_request", error_description: err.message });
    }
    const redirectUris = Array.isArray(body.redirect_uris) ? body.redirect_uris : [];
    if (redirectUris.length === 0 || redirectUris.length > 5) {
      return sendJson(res, 400, {
        error: "invalid_redirect_uri",
        error_description: "Provide 1 to 5 valid redirect_uris.",
      });
    }
    for (const uri of redirectUris) {
      if (!isAllowedRedirectUri(uri, !config.isProd)) {
        return sendJson(res, 400, {
          error: "invalid_redirect_uri",
          error_description: "Only https:// redirect URIs are allowed.",
        });
      }
    }
    if (registeredClients.size >= 50) {
      const oldestKey = registeredClients.keys().next().value;
      registeredClients.delete(oldestKey);
    }
    const clientId = `mcp_${crypto.randomBytes(16).toString("base64url")}`;
    registeredClients.set(clientId, {
      client_id: clientId,
      client_name: typeof body.client_name === "string" ? body.client_name.slice(0, 80) : "MCP Client",
      redirect_uris: redirectUris,
      created_at: Math.floor(Date.now() / 1000),
    });
    return sendJson(res, 201, {
      client_id: clientId,
      client_name: registeredClients.get(clientId).client_name,
      redirect_uris: redirectUris,
      grant_types: ["authorization_code"],
      response_types: ["code"],
      token_endpoint_auth_method: "none",
    });
  }

  function validateRegisteredClient(clientId, redirectUri) {
    const client = registeredClients.get(clientId);
    if (!client) return false;
    return client.redirect_uris.includes(redirectUri);
  }

  function handleAuthorize(url, res) {
    const clientId = url.searchParams.get("client_id") || "";
    const redirectUri = url.searchParams.get("redirect_uri") || "";
    const responseType = url.searchParams.get("response_type") || "";
    const state = url.searchParams.get("state") || "";
    const codeChallenge = url.searchParams.get("code_challenge") || "";
    const codeChallengeMethod = url.searchParams.get("code_challenge_method") || "";

    if (responseType !== "code") {
      return sendJson(res, 400, { error: "unsupported_response_type" });
    }
    if (!validateRegisteredClient(clientId, redirectUri)) {
      return sendJson(res, 400, { error: "invalid_client", error_description: "Unknown client_id or redirect_uri." });
    }
    if (codeChallengeMethod !== "S256" || codeChallenge.length < 43) {
      return sendJson(res, 400, { error: "invalid_request", error_description: "PKCE S256 is required." });
    }
    if (!config.googleClientId) {
      return sendJson(res, 503, { error: "server_error", error_description: "Google OAuth client not configured." });
    }

    const signedState = signToken(
      {
        typ: "oauth_state",
        iss: issuer,
        aud: issuer,
        cid: clientId,
        ruri: redirectUri,
        cstate: state.slice(0, 512),
        chal: codeChallenge,
        nonce: crypto.randomBytes(16).toString("base64url"),
      },
      config.signingSecret,
      300
    );

    const googleCallbackUri = `${issuer}/oauth/google/callback`;
    const authUrl = new URL("https://accounts.google.com/o/oauth2/v2/auth");
    authUrl.searchParams.set("client_id", config.googleClientId);
    authUrl.searchParams.set("redirect_uri", googleCallbackUri);
    authUrl.searchParams.set("response_type", "code");
    authUrl.searchParams.set("scope", "openid email profile");
    authUrl.searchParams.set("state", signedState);
    authUrl.searchParams.set("prompt", "select_account");

    setSecurityHeaders(res);
    res.writeHead(302, { Location: authUrl.toString() });
    res.end();
  }

  async function handleGoogleCallback(url, res) {
    const error = url.searchParams.get("error");
    if (error) {
      return sendJson(res, 403, { error: "access_denied", error_description: "Google sign-in was cancelled or denied." });
    }
    const code = url.searchParams.get("code") || "";
    const stateParam = url.searchParams.get("state") || "";
    const stateCheck = verifyToken(stateParam, config.signingSecret, {
      iss: issuer,
      aud: issuer,
      typ: "oauth_state",
    });
    if (!stateCheck.ok) {
      return sendJson(res, 400, { error: "invalid_state", error_description: stateCheck.reason });
    }
    if (!code) {
      return sendJson(res, 400, { error: "invalid_request", error_description: "Missing Google authorization code." });
    }

    const { cid, ruri, cstate, chal } = stateCheck.payload;
    if (!validateRegisteredClient(cid, ruri)) {
      return sendJson(res, 400, { error: "invalid_client" });
    }

    let tokenResp;
    let idClaims;
    try {
      tokenResp = await doExchangeGoogleCode(code, `${issuer}/oauth/google/callback`);
      if (!tokenResp?.id_token) throw new Error("Missing id_token");
      idClaims = await doVerifyGoogleIdToken(tokenResp.id_token);
    } catch {
      return sendJson(res, 401, { error: "invalid_grant", error_description: "Unable to verify Google identity." });
    }

    const emailVerified = idClaims.email_verified === true || idClaims.email_verified === "true";
    const googleSub = typeof idClaims.sub === "string" ? idClaims.sub : "";
    const googleEmail = typeof idClaims.email === "string" ? idClaims.email.toLowerCase() : "";
    const validGoogleIss =
      idClaims.iss === "https://accounts.google.com" || idClaims.iss === "accounts.google.com";
    if (!emailVerified || !googleSub || !validGoogleIss || idClaims.aud !== config.googleClientId) {
      return sendJson(res, 403, { error: "access_denied", error_description: "Google account verification failed." });
    }

    // Strict single-owner check against Firebase Auth UID & linked Google subject
    let owner;
    try {
      owner = await store.lookupFirebaseOwner(config.ownerFirebaseUid);
    } catch {
      return sendJson(res, 503, { error: "server_error", error_description: "Owner identity lookup unavailable." });
    }
    const matchesSub = owner?.googleSub && owner.googleSub === googleSub;
    const matchesOptionalEmail =
      !config.ownerGoogleEmail || googleEmail === config.ownerGoogleEmail;
    if (!owner || !matchesSub || !matchesOptionalEmail) {
      return sendJson(res, 403, {
        error: "access_denied",
        error_description: "Only the configured single Firebase owner UID may access this E910 bridge.",
      });
    }

    const jti = crypto.randomBytes(16).toString("base64url");
    const mcpAuthCode = signToken(
      {
        typ: "mcp_auth_code",
        iss: issuer,
        aud: resourceUrl,
        sub: owner.uid,
        cid,
        ruri,
        chal,
        scope: OAUTH_SCOPE,
        jti,
      },
      config.signingSecret,
      config.authCodeTtlSec
    );

    const redirect = new URL(ruri);
    redirect.searchParams.set("code", mcpAuthCode);
    if (cstate) redirect.searchParams.set("state", cstate);
    setSecurityHeaders(res);
    res.writeHead(302, { Location: redirect.toString() });
    res.end();
  }

  async function handleToken(req, res) {
    let raw;
    try {
      raw = await readRawBody(req, config.maxBodyBytes);
    } catch (err) {
      return sendJson(res, err.statusCode || 400, { error: "invalid_request", error_description: err.message });
    }
    const ct = (req.headers["content-type"] || "").toLowerCase();
    let params;
    if (ct.includes("application/json")) {
      try {
        params = new URLSearchParams(JSON.parse(raw || "{}"));
      } catch {
        return sendJson(res, 400, { error: "invalid_request" });
      }
    } else {
      params = new URLSearchParams(raw);
    }

    if (params.get("grant_type") !== "authorization_code") {
      return sendJson(res, 400, { error: "unsupported_grant_type" });
    }
    const code = params.get("code") || "";
    const codeVerifier = params.get("code_verifier") || "";
    const clientId = params.get("client_id") || "";
    const redirectUri = params.get("redirect_uri") || "";

    const verified = verifyToken(code, config.signingSecret, {
      iss: issuer,
      aud: resourceUrl,
      typ: "mcp_auth_code",
    });
    if (!verified.ok) {
      return sendJson(res, 400, { error: "invalid_grant", error_description: verified.reason });
    }
    const { jti, cid, ruri, chal, sub, scope } = verified.payload;
    if (usedAuthCodes.has(jti)) {
      return sendJson(res, 400, { error: "invalid_grant", error_description: "Authorization code already used." });
    }
    if (clientId !== cid || redirectUri !== ruri) {
      return sendJson(res, 400, { error: "invalid_grant", error_description: "Client or redirect_uri mismatch." });
    }
    if (!verifyPkceS256(codeVerifier, chal)) {
      return sendJson(res, 400, { error: "invalid_grant", error_description: "PKCE verification failed." });
    }
    if (!config.ownerFirebaseUid || sub !== config.ownerFirebaseUid) {
      return sendJson(res, 403, { error: "access_denied" });
    }

    if (usedAuthCodes.size > 500) usedAuthCodes.clear();
    usedAuthCodes.add(jti);

    const accessToken = signToken(
      {
        typ: "mcp_access_token",
        iss: issuer,
        aud: resourceUrl,
        sub,
        scope,
      },
      config.signingSecret,
      config.accessTokenTtlSec
    );

    return sendJson(res, 200, {
      access_token: accessToken,
      token_type: "Bearer",
      expires_in: config.accessTokenTtlSec,
      scope,
    });
  }

  function verifyBearerRequest(req) {
    const authHeader = req.headers.authorization || "";
    const match = /^Bearer\s+(.+)$/i.exec(authHeader);
    if (!match) {
      return {
        ok: false,
        status: 401,
        wwwAuthenticate: `Bearer resource_metadata="${protectedResourceMetadataUrl}"`,
        error: "unauthorized",
      };
    }
    const check = verifyToken(match[1].trim(), config.signingSecret, {
      iss: issuer,
      aud: resourceUrl,
      typ: "mcp_access_token",
    });
    if (!check.ok) {
      return {
        ok: false,
        status: 401,
        wwwAuthenticate: `Bearer error="invalid_token", resource_metadata="${protectedResourceMetadataUrl}"`,
        error: check.reason,
      };
    }
    if (!config.ownerFirebaseUid || check.payload.sub !== config.ownerFirebaseUid) {
      return {
        ok: false,
        status: 403,
        error: "forbidden_non_owner",
      };
    }
    return { ok: true, uid: check.payload.sub, scope: check.payload.scope || "" };
  }

  // Helper only for unit tests verifying registered client flow without mocking internal map
  function _registerClientForTest(clientId, redirectUri) {
    if (config.isProd) throw new Error("Forbidden in production");
    registeredClients.set(clientId, {
      client_id: clientId,
      client_name: "Test Client",
      redirect_uris: [redirectUri],
      created_at: Math.floor(Date.now() / 1000),
    });
  }

  return {
    handleProtectedResourceMetadata,
    handleAuthServerMetadata,
    handleRegister,
    handleAuthorize,
    handleGoogleCallback,
    handleToken,
    verifyBearerRequest,
    _registerClientForTest,
  };
}
