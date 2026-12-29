import crypto from "node:crypto";
import { isValidDocId, scrubDeep } from "./security.mjs";

export const ALLOWED_PROBE_NAME = "full_read_only_probe";
export const ALLOWED_COMMAND_TYPE = "RUN_FULL_PROBE";
export const ALLOWED_REDACTION_LEVEL = "MASKED_SAMPLES";
export const MIN_LISTEN_WINDOW_SEC = 5;
export const MAX_LISTEN_WINDOW_SEC = 20;

export const MCP_TOOL_DEFINITIONS = [
  {
    name: "get_bridge_status",
    description:
      "Read metadata-only status and readiness of the Pixel 6 E910 remote bridge (heartbeat age, Diagnostics screen visibility, local toggle state, BLE permission/bond/connection state, active job).",
    inputSchema: {
      type: "object",
      properties: {},
      additionalProperties: false,
    },
  },
  {
    name: "run_device_diagnostic",
    description:
      "Queue a bounded, named, read-only E910 diagnostic probe (radio/bond/PHY/MTU, GATT services/characteristics/descriptors, capability matrix, and passive CCCD notification listen). Runs only while the Android Diagnostics screen is open and the local Remote MCP Bridge toggle is ON. Never performs arbitrary BLE writes, resets, unpairing, DFU, deletes, or setting changes.",
    inputSchema: {
      type: "object",
      properties: {
        probeName: {
          type: "string",
          enum: [ALLOWED_PROBE_NAME],
          description: "Named read-only diagnostic probe to execute.",
        },
        listenWindowSec: {
          type: "integer",
          minimum: MIN_LISTEN_WINDOW_SEC,
          maximum: MAX_LISTEN_WINDOW_SEC,
          default: 10,
          description: "Passive CCCD notification listen window in seconds (5-20).",
        },
      },
      required: ["probeName"],
      additionalProperties: false,
    },
  },
  {
    name: "get_diagnostic_command_status",
    description: "Check lifecycle status and result pointers for a queued diagnostic probe command.",
    inputSchema: {
      type: "object",
      properties: {
        commandId: {
          type: "string",
          pattern: "^[a-zA-Z0-9_-]{1,128}$",
          description: "Command ID returned by run_device_diagnostic.",
        },
      },
      required: ["commandId"],
      additionalProperties: false,
    },
  },
  {
    name: "get_latest_diagnostic_report",
    description:
      "Retrieve the newest MASKED_SAMPLES E910 diagnostic report with MAC/email scrubbed. Automatically reassembles chunked payloads (>45 KB) and verifies SHA-256 so nothing is truncated. E910 capabilities remain labeled TO BE DISCOVERED until proven.",
    inputSchema: {
      type: "object",
      properties: {},
      additionalProperties: false,
    },
  },
];

function rejectUnknownKeys(args, allowedKeys) {
  if (args === undefined || args === null) return null;
  if (typeof args !== "object" || Array.isArray(args)) {
    return "Arguments must be a JSON object.";
  }
  const extra = Object.keys(args).filter((k) => !allowedKeys.has(k));
  if (extra.length > 0) {
    return `Rejected disallowed parameter(s): ${extra.join(", ")}. Only bounded named read-only arguments are accepted.`;
  }
  return null;
}

function mcpTextResult(data, isError = false) {
  return {
    isError,
    content: [{ type: "text", text: JSON.stringify(scrubDeep(data), null, 2) }],
  };
}

export function createMcpToolHandler({ config, store, rateLimiter }) {
  async function handleToolCall(toolName, rawArgs, ownerUid, nowEpochMs = Date.now()) {
    const args = rawArgs && typeof rawArgs === "object" ? rawArgs : {};

    if (toolName === "get_bridge_status") {
      const err = rejectUnknownKeys(rawArgs, new Set());
      if (err) return mcpTextResult({ error: err }, true);

      const status = await store.getBridgeStatus(ownerUid, config.deviceId);
      if (!status) {
        return mcpTextResult({
          status: "NO_HEARTBEAT_YET",
          deviceId: config.deviceId,
          metadataOnly: true,
          readyForRemoteProbe: false,
          note: "Open the Health Coach Diagnostics tab on the Pixel 6 and enable Remote MCP Bridge.",
        });
      }
      const heartbeatAgeMs = Math.max(0, nowEpochMs - (status.lastHeartbeatEpochMs || 0));
      const isFresh = heartbeatAgeMs <= config.heartbeatStaleMs;
      return mcpTextResult({
        deviceId: status.deviceId,
        metadataOnly: true,
        bridgeEnabled: Boolean(status.bridgeEnabled),
        diagnosticsScreenOpen: Boolean(status.diagnosticsScreenOpen),
        isHeartbeatFresh: isFresh,
        heartbeatAgeSec: Math.round(heartbeatAgeMs / 1000),
        readyForRemoteProbe:
          isFresh &&
          Boolean(status.bridgeEnabled) &&
          Boolean(status.diagnosticsScreenOpen) &&
          Boolean(status.blePermissionGranted) &&
          Boolean(status.bluetoothEnabled),
        blePermissionGranted: Boolean(status.blePermissionGranted),
        bluetoothEnabled: Boolean(status.bluetoothEnabled),
        bandBondState: status.bandBondState || "UNKNOWN",
        bandConnectionState: status.bandConnectionState || "UNKNOWN",
        activeCommandId: status.activeCommandId || "",
        lastReportId: status.lastReportId || "",
        appVersion: status.appVersion || "",
        osApi: status.osApi || 0,
        lastHeartbeatEpochMs: status.lastHeartbeatEpochMs || 0,
        e910CapabilityStatus: "TO_BE_DISCOVERED_NOT_CONFIRMED",
      });
    }

    if (toolName === "run_device_diagnostic") {
      const err = rejectUnknownKeys(rawArgs, new Set(["probeName", "listenWindowSec"]));
      if (err) return mcpTextResult({ error: err }, true);

      if (args.probeName !== ALLOWED_PROBE_NAME) {
        return mcpTextResult(
          {
            error: `Unsupported probeName. Only "${ALLOWED_PROBE_NAME}" is allowed.`,
          },
          true
        );
      }
      const listenWindowSec =
        args.listenWindowSec === undefined ? 10 : Number(args.listenWindowSec);
      if (
        !Number.isInteger(listenWindowSec) ||
        listenWindowSec < MIN_LISTEN_WINDOW_SEC ||
        listenWindowSec > MAX_LISTEN_WINDOW_SEC
      ) {
        return mcpTextResult(
          {
            error: `listenWindowSec must be an integer between ${MIN_LISTEN_WINDOW_SEC} and ${MAX_LISTEN_WINDOW_SEC}.`,
          },
          true
        );
      }

      const active = await store.findActiveCommand(ownerUid, nowEpochMs);
      if (active) {
        return mcpTextResult(
          {
            error: "Another diagnostic probe command is already active.",
            activeCommandId: active.id,
            activeStatus: active.status,
          },
          true
        );
      }

      const rate = rateLimiter.tryAcquire(nowEpochMs);
      if (!rate.ok) {
        return mcpTextResult(
          {
            error: `Rate limit active. Retry in ${rate.retryAfterSec}s.`,
            retryAfterSec: rate.retryAfterSec,
          },
          true
        );
      }

      const commandId = `cmd_${nowEpochMs}_${crypto.randomBytes(4).toString("hex")}`;
      const expiresAtEpochMs = nowEpochMs + config.commandTtlMs;
      const nowDate = new Date(nowEpochMs);
      await store.createBridgeCommand(ownerUid, commandId, {
        userId: ownerUid,
        commandType: ALLOWED_COMMAND_TYPE,
        probeName: ALLOWED_PROBE_NAME,
        listenWindowSec,
        redactionLevel: ALLOWED_REDACTION_LEVEL,
        status: "PENDING",
        requestedAtEpochMs: nowEpochMs,
        expiresAtEpochMs,
        startedAtEpochMs: 0,
        completedAtEpochMs: 0,
        resultReportId: "",
        resultCaptureId: "",
        errorCode: "",
        errorMessage: "",
        createdAt: nowDate,
        updatedAt: nowDate,
      });

      return mcpTextResult({
        commandId,
        status: "PENDING",
        commandType: ALLOWED_COMMAND_TYPE,
        probeName: ALLOWED_PROBE_NAME,
        listenWindowSec,
        redactionLevel: ALLOWED_REDACTION_LEVEL,
        expiresAtEpochMs,
        note: "Command queued. It runs only while the Pixel 6 Diagnostics screen is visible and Remote MCP Bridge is toggled ON.",
      });
    }

    if (toolName === "get_diagnostic_command_status") {
      const err = rejectUnknownKeys(rawArgs, new Set(["commandId"]));
      if (err) return mcpTextResult({ error: err }, true);

      if (!isValidDocId(args.commandId)) {
        return mcpTextResult({ error: "Invalid commandId format." }, true);
      }
      const cmd = await store.getBridgeCommand(ownerUid, args.commandId);
      if (!cmd) {
        return mcpTextResult({ error: "Command not found." }, true);
      }
      const effectiveStatus =
        cmd.status === "PENDING" && nowEpochMs > (cmd.expiresAtEpochMs || 0)
          ? "EXPIRED"
          : cmd.status;
      return mcpTextResult({
        commandId: cmd.id,
        status: effectiveStatus,
        commandType: cmd.commandType,
        probeName: cmd.probeName,
        listenWindowSec: cmd.listenWindowSec,
        redactionLevel: cmd.redactionLevel,
        requestedAtEpochMs: cmd.requestedAtEpochMs,
        expiresAtEpochMs: cmd.expiresAtEpochMs,
        startedAtEpochMs: cmd.startedAtEpochMs,
        completedAtEpochMs: cmd.completedAtEpochMs,
        resultReportId: cmd.resultReportId || "",
        resultCaptureId: cmd.resultCaptureId || "",
        errorCode: cmd.errorCode || "",
        errorMessage: cmd.errorMessage || "",
      });
    }

    if (toolName === "get_latest_diagnostic_report") {
      const err = rejectUnknownKeys(rawArgs, new Set());
      if (err) return mcpTextResult({ error: err }, true);

      const report = await store.getLatestDiagnosticReport(ownerUid);
      if (!report) {
        return mcpTextResult({
          status: "NO_REPORT_YET",
          e910CapabilityStatus: "TO_BE_DISCOVERED_NOT_CONFIRMED",
        });
      }

      let rawJsonString = report.bundleJson || "{}";
      let payloadReassembled = false;
      let verifiedSha256 = report.fullPayloadSha256 || null;
      let payloadByteLength = Buffer.byteLength(rawJsonString, "utf8");

      if (report.payloadChunked && report.fullPayloadCaptureId) {
        const reassembled = await store.getRawCaptureWithChunks(
          ownerUid,
          report.fullPayloadCaptureId
        );
        if (!reassembled) {
          return mcpTextResult(
            {
              error: `Chunked report capture ${report.fullPayloadCaptureId} not found.`,
              reportId: report.id,
            },
            true
          );
        }
        rawJsonString = reassembled.utf8Text;
        payloadReassembled = true;
        verifiedSha256 = reassembled.sha256;
        payloadByteLength = reassembled.byteLength;
      }

      let parsedBundle;
      try {
        parsedBundle = JSON.parse(rawJsonString);
      } catch {
        parsedBundle = { rawText: rawJsonString };
      }

      return mcpTextResult({
        reportId: report.id,
        title: report.title,
        redactionLevel: report.redactionLevel,
        eventCount: report.eventCount,
        generatedAtEpochMs: report.generatedAtEpochMs,
        payloadChunked: Boolean(report.payloadChunked),
        payloadReassembled,
        payloadByteLength,
        verifiedSha256,
        truncated: false,
        e910CapabilityStatus: "TO_BE_DISCOVERED_NOT_CONFIRMED",
        bundle: parsedBundle,
      });
    }

    return mcpTextResult({ error: `Unknown tool: ${toolName}` }, true);
  }

  return { handleToolCall };
}
