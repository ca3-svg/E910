package com.example.core

import com.example.data.RedactionLevel
import org.json.JSONObject

data class RemoteBridgeCommand(
    val commandId: String,
    val userId: String,
    val commandType: String,
    val probeName: String,
    val listenWindowSec: Int,
    val redactionLevel: String,
    val status: String,
    val requestedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val hasDisallowedFields: Boolean = false
)

sealed interface RemoteBridgeValidation {
    data object Accepted : RemoteBridgeValidation
    data class Rejected(val code: String, val reason: String) : RemoteBridgeValidation
}

data class PreparedReportUpload(
    val title: String,
    val redactionLevel: RedactionLevel,
    val inlineBundleJson: String,
    val shouldChunk: Boolean,
    val fullUtf8Bytes: ByteArray,
    val fullSha256: String,
    val fullByteLength: Long
)

/**
 * Pure policy & overflow-preparation helpers for the Phase 1 remote MCP bridge.
 * Enforces strict read-only command allow-listing and prevents silent Firestore truncation.
 */
object RemoteBridgePolicy {
    const val DEFAULT_DEVICE_ID = "pixel6_primary"
    const val ALLOWED_COMMAND_TYPE = "RUN_FULL_PROBE"
    const val ALLOWED_PROBE_NAME = "full_read_only_probe"
    const val ALLOWED_REDACTION_LEVEL = "MASKED_SAMPLES"
    const val MIN_LISTEN_WINDOW_SEC = 5
    const val MAX_LISTEN_WINDOW_SEC = 20
    const val REPORT_INLINE_LIMIT_CHARS = 45_000
    const val HEARTBEAT_INTERVAL_MS = 30_000L

    private val ALLOWED_DOC_FIELDS = setOf(
        "userId", "commandType", "probeName", "listenWindowSec", "redactionLevel",
        "status", "requestedAtEpochMs", "expiresAtEpochMs", "startedAtEpochMs",
        "completedAtEpochMs", "resultReportId", "resultCaptureId",
        "errorCode", "errorMessage", "createdAt", "updatedAt"
    )

    fun hasDisallowedFieldNames(keys: Set<String>): Boolean =
        keys.any { it !in ALLOWED_DOC_FIELDS }

    fun validateCommand(
        cmd: RemoteBridgeCommand,
        ownerUid: String?,
        isDiagnosticsScreenVisible: Boolean,
        isRemoteBridgeEnabled: Boolean,
        activeCommandId: String?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): RemoteBridgeValidation {
        if (ownerUid.isNullOrBlank()) {
            return RemoteBridgeValidation.Rejected("SIGNED_OUT", "Owner must be signed in.")
        }
        if (cmd.userId != ownerUid) {
            return RemoteBridgeValidation.Rejected("OWNER_MISMATCH", "Command owner UID mismatch.")
        }
        if (!isRemoteBridgeEnabled) {
            return RemoteBridgeValidation.Rejected("BRIDGE_DISABLED", "Local Remote MCP Bridge toggle is OFF.")
        }
        if (!isDiagnosticsScreenVisible) {
            return RemoteBridgeValidation.Rejected("SCREEN_NOT_VISIBLE", "Diagnostics screen is not currently open.")
        }
        if (cmd.hasDisallowedFields) {
            return RemoteBridgeValidation.Rejected("DISALLOWED_FIELDS", "Command contains unexpected fields.")
        }
        if (cmd.status != "PENDING") {
            return RemoteBridgeValidation.Rejected("NOT_PENDING", "Command status is ${cmd.status}.")
        }
        if (nowEpochMs > cmd.expiresAtEpochMs) {
            return RemoteBridgeValidation.Rejected("EXPIRED", "Command TTL expired before execution.")
        }
        if (cmd.commandType != ALLOWED_COMMAND_TYPE) {
            return RemoteBridgeValidation.Rejected("COMMAND_NOT_ALLOWED", "Disallowed commandType: ${cmd.commandType}.")
        }
        if (cmd.probeName != ALLOWED_PROBE_NAME) {
            return RemoteBridgeValidation.Rejected("PROBE_NOT_ALLOWED", "Disallowed probeName: ${cmd.probeName}.")
        }
        if (cmd.listenWindowSec !in MIN_LISTEN_WINDOW_SEC..MAX_LISTEN_WINDOW_SEC) {
            return RemoteBridgeValidation.Rejected(
                "WINDOW_OUT_OF_BOUNDS",
                "listenWindowSec must be $MIN_LISTEN_WINDOW_SEC..$MAX_LISTEN_WINDOW_SEC."
            )
        }
        if (cmd.redactionLevel != ALLOWED_REDACTION_LEVEL) {
            return RemoteBridgeValidation.Rejected(
                "REDACTION_NOT_ALLOWED",
                "Remote probes require $ALLOWED_REDACTION_LEVEL redaction."
            )
        }
        if (!activeCommandId.isNullOrBlank()) {
            return RemoteBridgeValidation.Rejected("BUSY", "Another diagnostic probe is already running.")
        }
        return RemoteBridgeValidation.Accepted
    }

    /**
     * Prepares a redacted report JSON payload for Firestore storage.
     * - Always scrubs emails & raw MACs before serialization.
     * - If the JSON fits cleanly under [REPORT_INLINE_LIMIT_CHARS], stores it inline.
     * - If larger, spills full UTF-8 bytes to raw_captures chunks and returns a compact summary
     *   JSON with `payloadChunked: true, truncated: false` so zero data is lost.
     */
    fun prepareReportUpload(
        title: String,
        redactionLevel: RedactionLevel,
        rawBundleJson: String,
        deviceFingerprint: String,
        serviceCount: Int,
        characteristicCount: Int,
        descriptorCount: Int,
        eventCount: Int
    ): PreparedReportUpload {
        val scrubbed = DiagnosticRedactor.scrubSensitiveText(rawBundleJson)
        val fullBytes = scrubbed.toByteArray(Charsets.UTF_8)
        val fullSha = RawChunker.sha256Hex(fullBytes)
        val fitsInline = scrubbed.length <= REPORT_INLINE_LIMIT_CHARS && fullBytes.size <= REPORT_INLINE_LIMIT_CHARS

        val inlineJson = if (fitsInline) {
            scrubbed
        } else {
            JSONObject().apply {
                put("payloadChunked", true)
                put("truncated", false)
                put("deviceFingerprint", DiagnosticRedactor.scrubSensitiveText(deviceFingerprint))
                put("redactionLevel", redactionLevel.name)
                put("e910CapabilityStatus", "TO_BE_DISCOVERED_NOT_CONFIRMED")
                put("serviceCount", serviceCount)
                put("characteristicCount", characteristicCount)
                put("descriptorCount", descriptorCount)
                put("eventCount", eventCount)
                put("fullPayloadByteLength", fullBytes.size)
                put("fullPayloadSha256", fullSha)
                put("note", "Full non-truncated JSON stored in linked raw_captures chunks.")
            }.toString(2)
        }

        return PreparedReportUpload(
            title = DiagnosticRedactor.scrubSensitiveText(title).take(120),
            redactionLevel = redactionLevel,
            inlineBundleJson = inlineJson,
            shouldChunk = !fitsInline,
            fullUtf8Bytes = fullBytes,
            fullSha256 = fullSha,
            fullByteLength = fullBytes.size.toLong()
        )
    }
}
