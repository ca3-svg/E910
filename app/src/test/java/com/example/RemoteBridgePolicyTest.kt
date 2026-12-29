package com.example

import com.example.core.RemoteBridgeCommand
import com.example.core.RemoteBridgePolicy
import com.example.core.RemoteBridgeValidation
import com.example.data.RedactionLevel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RemoteBridgePolicyTest {

    private val ownerUid = "owner_uid_123"
    private val now = 1_750_000_000_000L

    private fun validCmd(overrides: (RemoteBridgeCommand) -> RemoteBridgeCommand = { it }) =
        overrides(
            RemoteBridgeCommand(
                commandId = "cmd_1",
                userId = ownerUid,
                commandType = RemoteBridgePolicy.ALLOWED_COMMAND_TYPE,
                probeName = RemoteBridgePolicy.ALLOWED_PROBE_NAME,
                listenWindowSec = 10,
                redactionLevel = RemoteBridgePolicy.ALLOWED_REDACTION_LEVEL,
                status = "PENDING",
                requestedAtEpochMs = now - 5_000L,
                expiresAtEpochMs = now + 120_000L,
                hasDisallowedFields = false
            )
        )

    @Test
    fun `accepts bounded read-only probe only when signed in, diag visible, toggle on, and idle`() {
        val result = RemoteBridgePolicy.validateCommand(
            cmd = validCmd(),
            ownerUid = ownerUid,
            isDiagnosticsScreenVisible = true,
            isRemoteBridgeEnabled = true,
            activeCommandId = null,
            nowEpochMs = now
        )
        assertEquals(RemoteBridgeValidation.Accepted, result)
    }

    @Test
    fun `rejects command when diagnostics screen hidden, toggle off, signed out, or busy`() {
        val hidden = RemoteBridgePolicy.validateCommand(
            validCmd(), ownerUid, isDiagnosticsScreenVisible = false, isRemoteBridgeEnabled = true, activeCommandId = null, nowEpochMs = now
        )
        assertEquals("SCREEN_NOT_VISIBLE", (hidden as RemoteBridgeValidation.Rejected).code)

        val disabled = RemoteBridgePolicy.validateCommand(
            validCmd(), ownerUid, isDiagnosticsScreenVisible = true, isRemoteBridgeEnabled = false, activeCommandId = null, nowEpochMs = now
        )
        assertEquals("BRIDGE_DISABLED", (disabled as RemoteBridgeValidation.Rejected).code)

        val signedOut = RemoteBridgePolicy.validateCommand(
            validCmd(), null, isDiagnosticsScreenVisible = true, isRemoteBridgeEnabled = true, activeCommandId = null, nowEpochMs = now
        )
        assertEquals("SIGNED_OUT", (signedOut as RemoteBridgeValidation.Rejected).code)

        val busy = RemoteBridgePolicy.validateCommand(
            validCmd(), ownerUid, isDiagnosticsScreenVisible = true, isRemoteBridgeEnabled = true, activeCommandId = "cmd_other", nowEpochMs = now
        )
        assertEquals("BUSY", (busy as RemoteBridgeValidation.Rejected).code)
    }

    @Test
    fun `rejects arbitrary writes, bad probe names, disallowed fields, invalid window, bad redaction, owner mismatch, and expired TTL`() {
        assertEquals(
            "OWNER_MISMATCH",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(userId = "bob") }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertEquals(
            "DISALLOWED_FIELDS",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(hasDisallowedFields = true) }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertEquals(
            "EXPIRED",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(expiresAtEpochMs = now - 1L) }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertEquals(
            "COMMAND_NOT_ALLOWED",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(commandType = "BLE_WRITE") }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertEquals(
            "PROBE_NOT_ALLOWED",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(probeName = "dfu_update") }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertEquals(
            "WINDOW_OUT_OF_BOUNDS",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(listenWindowSec = 45) }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertEquals(
            "REDACTION_NOT_ALLOWED",
            (RemoteBridgePolicy.validateCommand(validCmd { it.copy(redactionLevel = "OPT_IN_READINGS") }, ownerUid, true, true, null, now) as RemoteBridgeValidation.Rejected).code
        )
        assertTrue(RemoteBridgePolicy.hasDisallowedFieldNames(setOf("userId", "charUuid")))
        assertFalse(RemoteBridgePolicy.hasDisallowedFieldNames(setOf("userId", "commandType", "probeName")))
    }

    @Test
    fun `prepareReportUpload keeps small report inline and spills large report to chunks with zero truncation and scrubbing`() {
        val small = RemoteBridgePolicy.prepareReportUpload(
            title = "Probe for 21:BE:96:99:46:B4",
            redactionLevel = RedactionLevel.MASKED_SAMPLES,
            rawBundleJson = """{"owner":"alice@example.com","mac":"21:BE:96:99:46:B4","sampleHex":"AA BB"}""",
            deviceFingerprint = "E910-46B4",
            serviceCount = 2,
            characteristicCount = 5,
            descriptorCount = 3,
            eventCount = 6
        )
        assertFalse(small.shouldChunk)
        assertFalse(small.inlineBundleJson.contains("alice@example.com"))
        assertFalse(small.inlineBundleJson.contains("21:BE:96:99:46:B4"))
        assertTrue(small.inlineBundleJson.contains("BLE-46B4"))
        assertTrue(small.inlineBundleJson.contains("AA BB"))

        val bigPayload = buildString {
            append("""{"owner":"alice@example.com","mac":"21:BE:96:99:46:B4","data":"""")
            append("X".repeat(60_000))
            append(""""}""")
        }
        val big = RemoteBridgePolicy.prepareReportUpload(
            title = "Large Probe",
            redactionLevel = RedactionLevel.MASKED_SAMPLES,
            rawBundleJson = bigPayload,
            deviceFingerprint = "E910-46B4",
            serviceCount = 12,
            characteristicCount = 48,
            descriptorCount = 30,
            eventCount = 6
        )
        assertTrue(big.shouldChunk)
        assertTrue(big.fullByteLength > 60_000L)
        assertEquals(64, big.fullSha256.length)
        val fullText = big.fullUtf8Bytes.toString(Charsets.UTF_8)
        assertFalse(fullText.contains("alice@example.com"))
        assertFalse(fullText.contains("21:BE:96:99:46:B4"))
        val summaryObj = JSONObject(big.inlineBundleJson)
        assertTrue(summaryObj.getBoolean("payloadChunked"))
        assertFalse(summaryObj.getBoolean("truncated"))
        assertEquals(big.fullSha256, summaryObj.getString("fullPayloadSha256"))
    }
}
