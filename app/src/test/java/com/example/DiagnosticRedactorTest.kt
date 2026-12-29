package com.example

import com.example.core.DiagnosticRedactor
import com.example.core.RawChunker
import com.example.data.RedactionLevel
import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalGattSnapshotEntity
import com.example.data.local.LocalPendingRecordEntity
import com.example.data.local.LocalRawCaptureEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiagnosticRedactorTest {

    @Test
    fun metadataOnlyBundleExcludesHealthValuesNotesEmailAndRawMac() {
        val gatt = LocalGattSnapshotEntity(
            snapshotId = "gatt_1",
            deviceFingerprint = "E910-EEFF",
            mtuNegotiated = 247,
            serviceCount = 1,
            characteristicCount = 1,
            summaryJson = """[{"uuid":"0000180f-0000-1000-8000-00805f9b34fb","label":"Battery Service","isStandardSig":true,"characteristics":[{"uuid":"00002a19-0000-1000-8000-00805f9b34fb","label":"Battery Level","isStandardSig":true,"properties":"READ","hasCccd":false,"readStatus":"GATT_SUCCESS (0)","byteLength":1,"sampleHex":"5F"}]}]""",
            probedAtEpochMs = 1_700_000_000_000L
        )
        val events = listOf(
            LocalDiagnosticEventEntity(
                eventId = "evt_1",
                severity = "WARN",
                subsystem = "BLE",
                eventCode = "CONNECT_FAILED",
                message = "Failed on AA:BB:CC:DD:EE:FF for user shaun@example.com",
                durationMs = 310L,
                errorCode = "GATT_ERROR (133)",
                mappingField = "",
                deviceFingerprint = "E910-EEFF",
                sampleHex = "DE AD BE EF",
                osApi = 35,
                occurredAtEpochMs = 1_700_000_005_000L
            )
        )
        val sensitiveRecords = listOf(
            LocalPendingRecordEntity(
                localId = "rec_1",
                category = "GLUCOSE",
                sourceType = "DEVICE_PROCESSED_ESTIMATE",
                sourceName = "Dexcom G7 CSV",
                title = "CGM Glucose",
                numericValue = 6.7,
                textValue = null,
                unit = "mmol/L",
                recordedAtEpochMs = 1_700_000_006_000L,
                timezoneOffset = "UTC-08:00",
                notes = "Secret personal symptom note",
                qualityNote = null,
                unvalidated = false,
                rawCaptureId = "cap_1",
                parserVersion = "v1"
            )
        )
        val captures = listOf(
            LocalRawCaptureEntity(
                captureId = "cap_1",
                sourcePipeline = "BLE_OPEN_GATT",
                captureKind = "ECG_CAPTURE",
                deviceFingerprint = "E910-EEFF",
                byteLength = 42,
                chunkCount = 1,
                sha256 = "b".repeat(64),
                parserVersion = "raw_v1",
                startedAtEpochMs = 1_700_000_000_000L,
                endedAtEpochMs = 1_700_000_010_000L,
                timezoneOffset = "UTC-08:00",
                unvalidated = true
            )
        )

        val bundle = DiagnosticRedactor.buildBundle(
            redactionLevel = RedactionLevel.METADATA_ONLY,
            gattSnapshot = gatt,
            events = events,
            rawCaptures = captures,
            optInRecords = sensitiveRecords
        )

        assertFalse("Must not leak raw MAC", bundle.jsonText.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse("Must not leak email", bundle.jsonText.contains("shaun@example.com"))
        assertFalse("Must not leak health reading value", bundle.jsonText.contains("6.7"))
        assertFalse("Must not leak personal note", bundle.jsonText.contains("Secret personal symptom note"))
        assertFalse("Must not leak raw hex sample in METADATA_ONLY", bundle.jsonText.contains("DE AD BE EF"))
        assertTrue("Must state TO_BE_DISCOVERED status", bundle.jsonText.contains("TO_BE_DISCOVERED_NOT_CONFIRMED"))
        assertTrue("Must include masked MAC", bundle.jsonText.contains("BLE-EEFF"))
        assertTrue("Must redact email token", bundle.jsonText.contains("[REDACTED_EMAIL]"))
    }

    @Test
    fun rawChunkerRoundTripsBytesAndRespectsChunkBound() {
        val original = ByteArray(RawChunker.MAX_CHUNK_RAW_BYTES + 1234) { idx -> (idx % 251).toByte() }
        val chunks = RawChunker.splitIntoChunks(original)
        assertEquals(2, chunks.size)
        assertTrue(chunks.all { it.rawByteLength <= RawChunker.MAX_CHUNK_RAW_BYTES })

        val reassembled = chunks.flatMap { RawChunker.fromBase64(it.base64Data).toList() }.toByteArray()
        assertArrayEquals(original, reassembled)
        assertEquals(RawChunker.sha256Hex(original), RawChunker.sha256Hex(reassembled))
    }

    @Test
    fun maskDeviceFingerprintReturnsMaskedSuffixOnly() {
        assertEquals("E910-EEFF", RawChunker.maskDeviceFingerprint("AA:BB:CC:DD:EE:FF", "E910"))
    }

    @Test
    fun maskedSamplesIncludesTruncatedHexWithoutHealthReadings() {
        val events = listOf(
            LocalDiagnosticEventEntity(
                eventId = "evt_2",
                severity = "INFO",
                subsystem = "BLE",
                eventCode = "NOTIFY_RX",
                message = "Incoming packet",
                durationMs = 12L,
                errorCode = "",
                mappingField = "",
                deviceFingerprint = "E910-1234",
                sampleHex = "01 02 03 04 05 06",
                osApi = 36,
                occurredAtEpochMs = 1_700_000_005_000L
            )
        )
        val records = listOf(
            LocalPendingRecordEntity(
                localId = "rec_2",
                category = "WEIGHT",
                sourceType = "DEVICE_PROCESSED_ESTIMATE",
                sourceName = "Vitafit",
                title = "Weight",
                numericValue = 82.4,
                textValue = null,
                unit = "kg",
                recordedAtEpochMs = 1_700_000_006_000L,
                timezoneOffset = "UTC",
                notes = "Private note",
                qualityNote = null,
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
        )
        val bundle = DiagnosticRedactor.buildBundle(
            redactionLevel = RedactionLevel.MASKED_SAMPLES,
            gattSnapshot = null,
            events = events,
            rawCaptures = emptyList(),
            optInRecords = records
        )
        assertTrue(bundle.jsonText.contains("01 02 03 04"))
        assertFalse(bundle.jsonText.contains("82.4"))
        assertFalse(bundle.jsonText.contains("Private note"))
    }

    @Test
    fun optInReadingsScrubsEmailAndMacAndOmitsPersonalNotes() {
        val records = listOf(
            LocalPendingRecordEntity(
                localId = "rec_3",
                category = "SYMPTOM",
                sourceType = "USER_OBSERVATION",
                sourceName = "Email shaun@example.com",
                title = "Note",
                numericValue = null,
                textValue = "Device AA:BB:CC:DD:EE:FF flare",
                unit = "",
                recordedAtEpochMs = 1_700_000_006_000L,
                timezoneOffset = "UTC",
                notes = "Must never appear",
                qualityNote = null,
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "v1"
            )
        )
        val bundle = DiagnosticRedactor.buildBundle(
            redactionLevel = RedactionLevel.OPT_IN_READINGS,
            gattSnapshot = null,
            events = emptyList(),
            rawCaptures = emptyList(),
            optInRecords = records
        )
        assertFalse(bundle.jsonText.contains("shaun@example.com"))
        assertFalse(bundle.jsonText.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse(bundle.jsonText.contains("Must never appear"))
        assertTrue(bundle.jsonText.contains("[REDACTED_EMAIL]"))
        assertTrue(bundle.jsonText.contains("BLE-EEFF"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun fromBase64RejectsCorruptedCharacters() {
        RawChunker.fromBase64("!!!!")
    }
}
