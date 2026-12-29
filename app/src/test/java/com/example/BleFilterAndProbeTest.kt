package com.example

import com.example.core.BleCapabilityAnalyzer
import com.example.core.BleFilterHelper
import com.example.core.BleProbeSerializer
import com.example.core.BleScanFilterMode
import com.example.core.DiagnosticRedactor
import com.example.core.DiagnosticTestStep
import com.example.core.DiscoveredCharacteristic
import com.example.core.DiscoveredDescriptor
import com.example.core.DiscoveredService
import com.example.core.FullProbeReport
import com.example.core.NotificationProbeResult
import com.example.core.ProbeStepStatus
import com.example.core.ScannedBleDevice
import com.example.data.RedactionLevel
import com.example.data.local.LocalDiagnosticEventEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BleFilterAndProbeTest {

    private val targetMac = BleFilterHelper.DEFAULT_TARGET_MAC // 21:BE:96:99:46:B4

    private fun device(
        name: String,
        address: String,
        rssi: Int = -80,
        isBonded: Boolean = false,
        uuids: List<String> = emptyList()
    ) = ScannedBleDevice(
        name = name,
        address = address,
        maskedFingerprint = "BLE-${address.takeLast(5).replace(":", "")}",
        rssi = rssi,
        isBonded = isBonded,
        bondStateLabel = if (isBonded) "BONDED" else "UNPAIRED",
        advertisedServiceUuids = uuids
    )

    @Test
    fun `mac normalization validation and matching handle colons and case`() {
        assertEquals("21:BE:96:99:46:B4", BleFilterHelper.normalizeMac("21be969946b4"))
        assertEquals("21:BE:96:99:46:B4", BleFilterHelper.normalizeMac("21:be:96:99:46:b4"))
        assertEquals("21:BE:96:99:46:B4", BleFilterHelper.normalizeMac(" 21-BE-96-99-46-B4 "))

        assertTrue(BleFilterHelper.isValidMac("21:BE:96:99:46:B4"))
        assertTrue(BleFilterHelper.isValidMac("21be969946b4"))
        assertFalse(BleFilterHelper.isValidMac("21:BE:96:99"))
        assertFalse(BleFilterHelper.isValidMac("ZZ:BE:96:99:46:B4"))

        assertTrue(BleFilterHelper.isTargetMacMatch("21:be:96:99:46:b4", "21be969946b4"))
        assertFalse(BleFilterHelper.isTargetMacMatch("AA:BB:CC:DD:EE:FF", targetMac))
    }

    @Test
    fun `filter modes separate target mac, likely bands, strong signals, and noisy beacons`() {
        val target = device("Unnamed BLE Device", "21:BE:96:99:46:B4", rssi = -95)
        val bandByName = device("E910 Band", "AA:BB:CC:11:22:33", rssi = -88)
        val bandByUuid = device(
            "Unnamed BLE Device",
            "AA:BB:CC:44:55:66",
            rssi = -89,
            uuids = listOf("0000180d-0000-1000-8000-00805f9b34fb")
        )
        val strongTv = device("Living Room TV", "DD:EE:FF:00:11:22", rssi = -60)
        val weakBeacon = device("Shop Beacon", "11:22:33:44:55:66", rssi = -92)

        // TARGET_MAC only matches the target device (even with weak RSSI)
        assertTrue(BleFilterHelper.matchesFilter(target, BleScanFilterMode.TARGET_MAC, targetMac))
        assertFalse(BleFilterHelper.matchesFilter(bandByName, BleScanFilterMode.TARGET_MAC, targetMac))
        assertFalse(BleFilterHelper.matchesFilter(strongTv, BleScanFilterMode.TARGET_MAC, targetMac))

        // BAND_LIKELY matches target, band name hints, and health SIG UUIDs — excludes TV/beacons
        assertTrue(BleFilterHelper.matchesFilter(target, BleScanFilterMode.BAND_LIKELY, targetMac))
        assertTrue(BleFilterHelper.matchesFilter(bandByName, BleScanFilterMode.BAND_LIKELY, targetMac))
        assertTrue(BleFilterHelper.matchesFilter(bandByUuid, BleScanFilterMode.BAND_LIKELY, targetMac))
        assertFalse(BleFilterHelper.matchesFilter(strongTv, BleScanFilterMode.BAND_LIKELY, targetMac))
        assertFalse(BleFilterHelper.matchesFilter(weakBeacon, BleScanFilterMode.BAND_LIKELY, targetMac))

        // STRONG_SIGNAL always pins target MAC and keeps strong RSSI only
        assertTrue(BleFilterHelper.matchesFilter(target, BleScanFilterMode.STRONG_SIGNAL, targetMac))
        assertTrue(BleFilterHelper.matchesFilter(strongTv, BleScanFilterMode.STRONG_SIGNAL, targetMac))
        assertFalse(BleFilterHelper.matchesFilter(weakBeacon, BleScanFilterMode.STRONG_SIGNAL, targetMac))

        // ALL keeps everything
        assertTrue(BleFilterHelper.matchesFilter(weakBeacon, BleScanFilterMode.ALL, targetMac))
    }

    @Test
    fun `sortDevices prioritizes target mac, then bonded, then band likely, then rssi`() {
        val target = device("Unnamed BLE Device", "21:BE:96:99:46:B4", rssi = -95, isBonded = false)
        val bondedOther = device("Headphones", "10:00:00:00:00:01", rssi = -80, isBonded = true)
        val bandWeak = device("E910-Alt", "10:00:00:00:00:02", rssi = -85, isBonded = false)
        val beaconStrong = device("Beacon", "10:00:00:00:00:03", rssi = -45, isBonded = false)
        val beaconWeak = device("Beacon 2", "10:00:00:00:00:04", rssi = -90, isBonded = false)

        val sorted = BleFilterHelper.sortDevices(
            listOf(beaconWeak, beaconStrong, bandWeak, bondedOther, target),
            targetMac
        )
        assertEquals(
            listOf(target.address, bondedOther.address, bandWeak.address, beaconStrong.address, beaconWeak.address),
            sorted.map { it.address }
        )
    }

    @Test
    fun `capability analyzer decodes sig values descriptors and keeps vendor ecg unconfirmed`() {
        assertEquals("Battery: 87%", BleCapabilityAnalyzer.decodeStandardHint("00002a19-0000-1000-8000-00805f9b34fb", byteArrayOf(87)))
        assertEquals("E910", BleCapabilityAnalyzer.decodeStandardHint("00002a24-0000-1000-8000-00805f9b34fb", "E910".toByteArray()))
        assertEquals(
            "PnP src=1 VID=0x004C PID=0x0102 VER=0x0304",
            BleCapabilityAnalyzer.decodeStandardHint(
                "00002a50-0000-1000-8000-00805f9b34fb",
                byteArrayOf(0x01, 0x4C, 0x00, 0x02, 0x01, 0x04, 0x03)
            )
        )
        assertEquals("Notifications ON (0x0001)", BleCapabilityAnalyzer.decodeDescriptorValue("00002902-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01, 0x00)))
        assertEquals("Raw PPG", BleCapabilityAnalyzer.decodeDescriptorValue("00002901-0000-1000-8000-00805f9b34fb", "Raw PPG".toByteArray()))

        val batteryService = DiscoveredService(
            uuid = "0000180f-0000-1000-8000-00805f9b34fb",
            shortUuid = "0x180F",
            label = "Battery Service",
            isStandardSig = true,
            characteristics = listOf(
                DiscoveredCharacteristic(
                    serviceUuid = "0000180f-0000-1000-8000-00805f9b34fb",
                    uuid = "00002a19-0000-1000-8000-00805f9b34fb",
                    shortUuid = "0x2A19",
                    label = "Battery Level",
                    isStandardSig = true,
                    propertiesText = "READ",
                    canRead = true,
                    canNotify = false,
                    canIndicate = false,
                    canWrite = false,
                    hasCccd = false,
                    readStatus = "GATT_SUCCESS (0)",
                    byteLength = 1,
                    sampleHex = "57",
                    decodedHint = "Battery: 87%"
                )
            )
        )
        val vendorService = DiscoveredService(
            uuid = "0000feea-0000-1000-8000-00805f9b34fb",
            shortUuid = "0xFEEA",
            label = "Vendor Service (Unverified)",
            isStandardSig = false,
            characteristics = listOf(
                DiscoveredCharacteristic(
                    serviceUuid = "0000feea-0000-1000-8000-00805f9b34fb",
                    uuid = "0000fee1-0000-1000-8000-00805f9b34fb",
                    shortUuid = "0xFEE1",
                    label = "Vendor Notify",
                    isStandardSig = false,
                    propertiesText = "NOTIFY",
                    canRead = false,
                    canNotify = true,
                    canIndicate = false,
                    canWrite = false,
                    hasCccd = true
                )
            )
        )

        val matrix = BleCapabilityAnalyzer.buildCapabilityMatrix(listOf(batteryService, vendorService))
        val batteryRow = matrix.first { it.sigUuidHint == "0x180F" }
        val ecgRow = matrix.first { it.sigUuidHint == "Vendor Custom" }
        val hrRow = matrix.first { it.sigUuidHint == "0x180D" }

        assertEquals("EXPOSED (SIG)", batteryRow.statusLabel)
        assertEquals("NOT IN SIG", hrRow.statusLabel)
        assertEquals("TO BE DISCOVERED", ecgRow.statusLabel)
        assertTrue(ecgRow.evidence.contains("1 vendor service(s)"))
        assertTrue(ecgRow.evidence.contains("1 vendor notify/ind char(s)"))
    }

    @Test
    fun `diagnostic redactor includes fullProbeReport, strips hex in metadata-only, keeps in masked-samples, and scrubs mac and email`() {
        val svc = DiscoveredService(
            uuid = "0000feea-0000-1000-8000-00805f9b34fb",
            shortUuid = "0xFEEA",
            label = "Vendor Service",
            isStandardSig = false,
            characteristics = listOf(
                DiscoveredCharacteristic(
                    serviceUuid = "0000feea-0000-1000-8000-00805f9b34fb",
                    uuid = "0000fee1-0000-1000-8000-00805f9b34fb",
                    shortUuid = "0xFEE1",
                    label = "Vendor Char",
                    isStandardSig = false,
                    propertiesText = "READ | NOTIFY",
                    canRead = true,
                    canNotify = true,
                    canIndicate = false,
                    canWrite = false,
                    hasCccd = true,
                    readStatus = "GATT_SUCCESS (0)",
                    byteLength = 4,
                    sampleHex = "DE AD BE EF",
                    decodedHint = "note for alice@example.com on 21:BE:96:99:46:B4",
                    descriptors = listOf(
                        DiscoveredDescriptor(
                            uuid = "00002902-0000-1000-8000-00805f9b34fb",
                            shortUuid = "0x2902",
                            label = "CCCD",
                            readStatus = "GATT_SUCCESS (0)",
                            valueHex = "01 00",
                            valueText = "Notifications ON (0x0001)"
                        )
                    )
                )
            )
        )
        val probeJson = BleProbeSerializer.toJson(
            runId = "probe_test_1",
            deviceName = "E910 Band",
            deviceFingerprint = "E910-46B4",
            startedAtEpochMs = 1_700_000_000_000L,
            completedAtEpochMs = 1_700_000_005_000L,
            bondStateLabel = "BONDED",
            deviceTypeLabel = "LE",
            rssiDbm = -64,
            txPhyLabel = "LE 1M",
            rxPhyLabel = "LE 1M",
            mtuNegotiated = 247,
            advertisedServiceUuids = listOf("0000feea-0000-1000-8000-00805f9b34fb"),
            advertisedManufacturerHex = listOf("0xFFFF: AA BB CC DD"),
            passiveListenSeconds = 10,
            totalRawBytesCaptured = 6,
            archivedCaptureId = "cap_1",
            steps = listOf(
                DiagnosticTestStep(
                    id = "radio_baseline",
                    title = "Radio",
                    status = ProbeStepStatus.PASS,
                    durationMs = 120L,
                    detail = "Saw 21:BE:96:99:46:B4 owner alice@example.com"
                )
            ),
            capabilities = BleCapabilityAnalyzer.buildCapabilityMatrix(listOf(svc)),
            notificationProbes = listOf(
                NotificationProbeResult(
                    serviceUuid = svc.uuid,
                    charUuid = svc.characteristics.first().uuid,
                    shortUuid = "0xFEE1",
                    label = "Vendor Char",
                    mode = "NOTIFY",
                    cccdWriteStatus = "GATT_SUCCESS (0)",
                    packetsReceived = 1,
                    bytesReceived = 6,
                    minPacketBytes = 6,
                    maxPacketBytes = 6,
                    avgIntervalMs = 0L,
                    sampleHexFrames = listOf("01 02 03 04 05 06")
                )
            ),
            services = listOf(svc)
        )

        val events = listOf(
            LocalDiagnosticEventEntity(
                eventId = "evt_test_1",
                severity = "INFO",
                subsystem = "BLE",
                eventCode = "TEST",
                message = "Probed 21:BE:96:99:46:B4 for alice@example.com",
                durationMs = 45L,
                errorCode = "",
                mappingField = "",
                deviceFingerprint = "E910-46B4",
                sampleHex = "",
                osApi = 36,
                occurredAtEpochMs = 1_700_000_001_000L
            )
        )

        // METADATA_ONLY strips raw hex fields and manufacturer data, scrubs email & raw MAC
        val metaBundle = DiagnosticRedactor.buildBundle(
            redactionLevel = RedactionLevel.METADATA_ONLY,
            gattSnapshot = null,
            events = events,
            rawCaptures = emptyList(),
            optInRecords = emptyList(),
            fullProbeJson = probeJson
        )
        assertFalse(metaBundle.jsonText.contains("alice@example.com"))
        assertFalse(metaBundle.jsonText.contains("21:BE:96:99:46:B4"))
        assertTrue(metaBundle.markdownText.contains("Includes Full Diagnostic Probe"))

        val metaRoot = JSONObject(metaBundle.jsonText)
        val metaProbe = metaRoot.optJSONObject("fullProbeReport")
        assertNotNull(metaProbe)
        assertFalse(metaProbe!!.getJSONObject("radio").has("advertisedManufacturerData"))
        val metaChar = metaProbe.getJSONArray("gattInventory").getJSONObject(0)
            .getJSONArray("characteristics").getJSONObject(0)
        assertFalse(metaChar.has("sampleHex"))
        assertFalse(metaChar.getJSONArray("descriptors").getJSONObject(0).has("valueHex"))
        assertFalse(metaProbe.getJSONArray("notificationProbes").getJSONObject(0).has("sampleHexFrames"))

        // MASKED_SAMPLES preserves hex snippets while still scrubbing email & raw MAC
        val maskedBundle = DiagnosticRedactor.buildBundle(
            redactionLevel = RedactionLevel.MASKED_SAMPLES,
            gattSnapshot = null,
            events = events,
            rawCaptures = emptyList(),
            optInRecords = emptyList(),
            fullProbeJson = probeJson
        )
        assertFalse(maskedBundle.jsonText.contains("alice@example.com"))
        assertFalse(maskedBundle.jsonText.contains("21:BE:96:99:46:B4"))
        val maskedProbe = JSONObject(maskedBundle.jsonText).getJSONObject("fullProbeReport")
        assertTrue(maskedProbe.getJSONObject("radio").has("advertisedManufacturerData"))
        val maskedChar = maskedProbe.getJSONArray("gattInventory").getJSONObject(0)
            .getJSONArray("characteristics").getJSONObject(0)
        assertEquals("DE AD BE EF", maskedChar.getString("sampleHex"))
        assertEquals("01 00", maskedChar.getJSONArray("descriptors").getJSONObject(0).getString("valueHex"))
        assertEquals(
            "01 02 03 04 05 06",
            maskedProbe.getJSONArray("notificationProbes").getJSONObject(0).getJSONArray("sampleHexFrames").getString(0)
        )

        // Markdown serializer keeps E910 wording as to be discovered
        val md = BleProbeSerializer.toMarkdown(
            FullProbeReport(
                runId = "probe_test_1",
                deviceName = "E910 Band",
                deviceFingerprint = "E910-46B4",
                startedAtEpochMs = 1_700_000_000_000L,
                completedAtEpochMs = 1_700_000_005_000L,
                bondStateLabel = "BONDED",
                deviceTypeLabel = "LE",
                rssiDbm = -64,
                txPhyLabel = "LE 1M",
                rxPhyLabel = "LE 1M",
                mtuNegotiated = 247,
                advertisedServiceUuids = listOf("0xFEEA"),
                advertisedManufacturerHex = listOf("0xFFFF: AA BB"),
                serviceCount = 1,
                characteristicCount = 1,
                descriptorCount = 1,
                readableCharCount = 1,
                readSuccessCount = 1,
                notifiableCharCount = 1,
                writableCharCount = 0,
                vendorUuidCount = 2,
                passiveListenSeconds = 10,
                totalRawBytesCaptured = 6,
                archivedCaptureId = "cap_1",
                steps = emptyList(),
                capabilities = BleCapabilityAnalyzer.buildCapabilityMatrix(listOf(svc)),
                notificationProbes = emptyList(),
                services = listOf(svc),
                rawJson = probeJson,
                summaryMarkdown = ""
            )
        )
        assertTrue(md.contains("To be discovered (not confirmed)"))
        assertTrue(md.contains("E910-46B4"))
    }
}
