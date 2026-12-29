import http from "node:http";
import { loadConfig } from "./config.mjs";
import { createFirestoreRestStore } from "./firestoreStore.mjs";
import { MCP_TOOL_DEFINITIONS, createMcpToolHandler } from "./mcpTools.mjs";
import { createOAuthController } from "./oauth.mjs";
import {
  createSlidingRateLimiter,
  readJsonBody,
  sendJson,
  setSecurityHeaders,
} from "./security.mjs";

const MCP_PROTOCOL_VERSION = "2025-03-26";

export function createBridgeServer({
  config = loadConfig(),
  store = createFirestoreRestStore(config),
  oauthOptions = {},
} = {}) {
  const oauth = createOAuthController({ config, store, ...oauthOptions });
  const rateLimiter = createSlidingRateLimiter(config.minRunIntervalMs);
  const tools = createMcpToolHandler({ config, store, rateLimiter });

  async function handleMcpPost(req, res) {
    const auth = oauth.verifyBearerRequest(req);
    if (!auth.ok) {
      const headers = auth.wwwAuthenticate ? { "WWW-Authenticate": auth.wwwAuthenticate } : {};
      return sendJson(res, auth.status, { error: auth.error }, headers);
    }

    let rpc;
    try {
      rpc = await readJsonBody(req, config.maxBodyBytes);
    } catch (err) {
      return sendJson(res, err.statusCode || 400, {
        jsonrpc: "2.0",
        id: null,
        error: { code: -32700, message: err.message },
      });
    }

    if (!rpc || rpc.jsonrpc !== "2.0" || typeof rpc.method !== "string") {
      return sendJson(res, 400, {
        jsonrpc: "2.0",
        id: rpc?.id ?? null,
        error: { code: -32600, message: "Invalid JSON-RPC 2.0 request" },
      });
    }

    const id = rpc.id ?? null;

    if (rpc.method === "notifications/initialized") {
      setSecurityHeaders(res);
      res.writeHead(202);
      res.end();
      return;
    }

    if (rpc.method === "initialize") {
      return sendJson(res, 200, {
        jsonrpc: "2.0",
        id,
        result: {
          protocolVersion: MCP_PROTOCOL_VERSION,
          capabilities: { tools: {} },
          serverInfo: {
            name: "e910-pixel6-mcp-bridge",
            version: "1.0.0",
          },
        },
      });
    }

    if (rpc.method === "ping") {
      return sendJson(res, 200, { jsonrpc: "2.0", id, result: {} });
    }

    if (rpc.method === "tools/list") {
      return sendJson(res, 200, {
        jsonrpc: "2.0",
        id,
        result: { tools: MCP_TOOL_DEFINITIONS },
      });
    }

    if (rpc.method === "tools/call") {
      const toolName = rpc.params?.name;
      const toolArgs = rpc.params?.arguments;
      if (typeof toolName !== "string") {
        return sendJson(res, 400, {
          jsonrpc: "2.0",
          id,
          error: { code: -32602, message: "Missing tool name" },
        });
      }
      const allowed = MCP_TOOL_DEFINITIONS.some((t) => t.name === toolName);
      if (!allowed) {
        return sendJson(res, 200, {
          jsonrpc: "2.0",
          id,
          error: { code: -32601, message: `Disallowed or unknown tool: ${toolName}` },
        });
      }
      try {
        const result = await tools.handleToolCall(toolName, toolArgs, auth.uid);
        return sendJson(res, 200, { jsonrpc: "2.0", id, result });
      } catch (err) {
        return sendJson(res, 200, {
          jsonrpc: "2.0",
          id,
          result: {
            isError: true,
            content: [{ type: "text", text: JSON.stringify({ error: err.message || "Internal bridge error" }) }],
          },
        });
      }
    }

    return sendJson(res, 200, {
      jsonrpc: "2.0",
      id,
      error: { code: -32601, message: `Method not found: ${rpc.method}` },
    });
  }

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url || "/", config.publicBaseUrl);
    const { pathname } = url;
    const method = req.method || "GET";

    try {
      if (pathname === "/healthz" && method === "GET") {
        return sendJson(res, 200, { ok: true, service: "e910-mcp-bridge" });
      }
      if (pathname === "/.well-known/oauth-protected-resource" && method === "GET") {
        return oauth.handleProtectedResourceMetadata(res);
      }
      if (pathname === "/.well-known/oauth-authorization-server" && method === "GET") {
        return oauth.handleAuthServerMetadata(res);
      }
      if (pathname === "/oauth/register" && method === "POST") {
        return await oauth.handleRegister(req, res);
      }
      if (pathname === "/oauth/authorize" && method === "GET") {
        return oauth.handleAuthorize(url, res);
      }
      if (pathname === "/oauth/google/callback" && method === "GET") {
        return await oauth.handleGoogleCallback(url, res);
      }
      if (pathname === "/oauth/token" && method === "POST") {
        return await oauth.handleToken(req, res);
      }
      if (pathname === "/mcp") {
        if (method === "POST") return await handleMcpPost(req, res);
        if (method === "DELETE") {
          setSecurityHeaders(res);
          res.writeHead(204);
          res.end();
          return;
        }
        return sendJson(res, 405, { error: "method_not_allowed" });
      }
      return sendJson(res, 404, { error: "not_found" });
    } catch (err) {
      return sendJson(res, 500, { error: "internal_error", message: err.message || "Unexpected failure" });
    }
  });

  return { server, oauth, rateLimiter };
}

const isMain = process.argv[1] && new URL(import.meta.url).pathname === process.argv[1];
if (isMain) {
  const config = loadConfig();
  const { server } = createBridgeServer({ config });
  server.listen(config.port, "0.0.0.0", () => {
    console.log(`e910-mcp-bridge listening on :${config.port}`);
  });
}
