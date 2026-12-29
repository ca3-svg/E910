package com.example.core

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ProbeStepStatus(val label: String) {
    PASS("PASS"),
    WARN("WARN"),
    FAIL("FAIL"),
    INFO("INFO"),
    SKIPPED("SKIP")
}

data class DiscoveredDescriptor(
    val uuid: String,
    val shortUuid: String,
    val label: String,
    val readStatus: String,
    val valueHex: String,
    val valueText: String
)

data class DiagnosticTestStep(
    val id: String,
    val title: String,
    val status: ProbeStepStatus,
    val durationMs: Long,
    val detail: String,
    val evidence: String = ""
)

data class CapabilityProbeRow(
    val capability: String,
    val sigUuidHint: String,
    val statusLabel: String,
    val evidence: String
)

data class NotificationProbeResult(
    val serviceUuid: String,
    val charUuid: String,
    val shortUuid: String,
    val label: String,
    val mode: String,
    val cccdWriteStatus: String,
    val packetsReceived: Int,
    val bytesReceived: Int,
    val minPacketBytes: Int,
    val maxPacketBytes: Int,
    val avgIntervalMs: Long,
    val sampleHexFrames: List<String>
)

data class FullProbeProgress(
    val stepIndex: Int,
    val totalSteps: Int,
    val currentLabel: String
)

data class FullProbeReport(
    val runId: String,
    val deviceName: String,
    val deviceFingerprint: String,
    val startedAtEpochMs: Long,
    val completedAtEpochMs: Long,
    val bondStateLabel: String,
    val deviceTypeLabel: String,
    val rssiDbm: Int?,
    val txPhyLabel: String,
    val rxPhyLabel: String,
    val mtuNegotiated: Int,
    val advertisedServiceUuids: List<String>,
    val advertisedManufacturerHex: List<String>,
    val serviceCount: Int,
    val characteristicCount: Int,
    val descriptorCount: Int,
    val readableCharCount: Int,
    val readSuccessCount: Int,
    val notifiableCharCount: Int,
    val writableCharCount: Int,
    val vendorUuidCount: Int,
    val passiveListenSeconds: Int,
    val totalRawBytesCaptured: Int,
    val archivedCaptureId: String?,
    val steps: List<DiagnosticTestStep>,
    val capabilities: List<CapabilityProbeRow>,
    val notificationProbes: List<NotificationProbeResult>,
    val services: List<DiscoveredService>,
    val rawJson: String,
    val summaryMarkdown: String
)

object BleProbeSerializer {

    fun toJson(
        runId: String,
        deviceName: String,
        deviceFingerprint: String,
        startedAtEpochMs: Long,
        completedAtEpochMs: Long,
        bondStateLabel: String,
        deviceTypeLabel: String,
        rssiDbm: Int?,
        txPhyLabel: String,
        rxPhyLabel: String,
        mtuNegotiated: Int,
        advertisedServiceUuids: List<String>,
        advertisedManufacturerHex: List<String>,
        passiveListenSeconds: Int,
        totalRawBytesCaptured: Int,
        archivedCaptureId: String?,
        steps: List<DiagnosticTestStep>,
        capabilities: List<CapabilityProbeRow>,
        notificationProbes: List<NotificationProbeResult>,
        services: List<DiscoveredService>
    ): String {
        val allChars = services.flatMap { it.characteristics }
        val allDescs = allChars.flatMap { it.descriptors }
        val root = JSONObject().apply {
            put("probeSchema", "e910_full_diagnostic_probe_v1")
            put("runId", runId)
            put("deviceName", deviceName)
            put("deviceFingerprint", deviceFingerprint)
            put("capabilityStatus", "TO_BE_DISCOVERED_NOT_CONFIRMED")
            put("startedAtUtc", formatUtc(startedAtEpochMs))
            put("completedAtUtc", formatUtc(completedAtEpochMs))
            put("totalDurationMs", (completedAtEpochMs - startedAtEpochMs).coerceAtLeast(0L))
            put("radio", JSONObject().apply {
                put("bondState", bondStateLabel)
                put("deviceType", deviceTypeLabel)
                put("rssiDbm", rssiDbm ?: JSONObject.NULL)
                put("txPhy", txPhyLabel)
                put("rxPhy", rxPhyLabel)
                put("mtuNegotiated", mtuNegotiated)
                put("advertisedServiceUuids", JSONArray(advertisedServiceUuids))
                put("advertisedManufacturerData", JSONArray(advertisedManufacturerHex))
            })
            put("counts", JSONObject().apply {
                put("services", services.size)
                put("characteristics", allChars.size)
                put("descriptors", allDescs.size)
                put("readableCharacteristics", allChars.count { it.canRead })
                put("readSuccesses", allChars.count { it.readStatus.startsWith("GATT_SUCCESS") })
                put("notifiableOrIndicatable", allChars.count { it.canNotify || it.canIndicate })
                put("writable", allChars.count { it.canWrite })
                put("vendorServicesOrChars", services.count { !it.isStandardSig } + allChars.count { !it.isStandardSig })
                put("passiveListenSeconds", passiveListenSeconds)
                put("totalRawBytesCaptured", totalRawBytesCaptured)
                put("archivedCaptureId", archivedCaptureId ?: JSONObject.NULL)
            })
            put("steps", JSONArray().apply {
                steps.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("title", s.title)
                        put("status", s.status.label)
                        put("durationMs", s.durationMs)
                        put("detail", s.detail)
                        if (s.evidence.isNotBlank()) put("evidence", s.evidence)
                    })
                }
            })
            put("capabilityMatrix", JSONArray().apply {
                capabilities.forEach { c ->
                    put(JSONObject().apply {
                        put("capability", c.capability)
                        put("sigUuidHint", c.sigUuidHint)
                        put("status", c.statusLabel)
                        put("evidence", c.evidence)
                    })
                }
            })
            put("notificationProbes", JSONArray().apply {
                notificationProbes.forEach { n ->
                    put(JSONObject().apply {
                        put("serviceUuid", n.serviceUuid)
                        put("charUuid", n.charUuid)
                        put("shortUuid", n.shortUuid)
                        put("label", n.label)
                        put("mode", n.mode)
                        put("cccdWriteStatus", n.cccdWriteStatus)
                        put("packetsReceived", n.packetsReceived)
                        put("bytesReceived", n.bytesReceived)
                        put("minPacketBytes", n.minPacketBytes)
                        put("maxPacketBytes", n.maxPacketBytes)
                        put("avgIntervalMs", n.avgIntervalMs)
                        put("sampleHexFrames", JSONArray(n.sampleHexFrames))
                    })
                }
            })
            put("gattInventory", JSONArray().apply {
                services.forEach { s ->
                    put(JSONObject().apply {
                        put("uuid", s.uuid)
                        put("shortUuid", s.shortUuid)
                        put("label", s.label)
                        put("isStandardSig", s.isStandardSig)
                        put("characteristics", JSONArray().apply {
                            s.characteristics.forEach { ch ->
                                put(JSONObject().apply {
                                    put("uuid", ch.uuid)
                                    put("shortUuid", ch.shortUuid)
                                    put("label", ch.label)
                                    put("isStandardSig", ch.isStandardSig)
                                    put("properties", ch.propertiesText)
                                    put("hasCccd", ch.hasCccd)
                                    put("readStatus", ch.readStatus)
                                    put("byteLength", ch.byteLength)
                                    put("sampleHex", ch.sampleHex)
                                    put("decodedHint", ch.decodedHint)
                                    put("descriptors", JSONArray().apply {
                                        ch.descriptors.forEach { d ->
                                            put(JSONObject().apply {
                                                put("uuid", d.uuid)
                                                put("shortUuid", d.shortUuid)
                                                put("label", d.label)
                                                put("readStatus", d.readStatus)
                                                put("valueHex", d.valueHex)
                                                put("valueText", d.valueText)
                                            })
                                        }
                                    })
                                })
                            }
                        })
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun toMarkdown(report: FullProbeReport): String = buildString {
        appendLine("# Full BLE Device Diagnostic Probe — ${report.deviceFingerprint}")
        appendLine("- **Advertised Name**: ${report.deviceName}")
        appendLine("- **E910 Capability Status**: To be discovered (not confirmed)")
        appendLine("- **Duration**: ${((report.completedAtEpochMs - report.startedAtEpochMs).coerceAtLeast(0L))} ms")
        appendLine("- **Bond State**: ${report.bondStateLabel} | **Type**: ${report.deviceTypeLabel}")
        appendLine("- **RSSI**: ${report.rssiDbm?.let { "$it dBm" } ?: "N/A"} | **MTU**: ${report.mtuNegotiated} | **PHY**: TX=${report.txPhyLabel} / RX=${report.rxPhyLabel}")
        appendLine("- **Inventory**: ${report.serviceCount} services, ${report.characteristicCount} chars (${report.readableCharCount} readable / ${report.readSuccessCount} ok, ${report.notifiableCharCount} notify/ind, ${report.writableCharCount} write), ${report.descriptorCount} descriptors, ${report.vendorUuidCount} vendor UUIDs")
        if (report.advertisedManufacturerHex.isNotEmpty()) {
            appendLine("- **Advertised Manufacturer Data**: ${report.advertisedManufacturerHex.joinToString(" | ")}")
        }
        if (report.advertisedServiceUuids.isNotEmpty()) {
            appendLine("- **Advertised Service UUIDs**: ${report.advertisedServiceUuids.joinToString(", ")}")
        }
        appendLine("- **Passive Notify Listen**: ${report.passiveListenSeconds}s • ${report.totalRawBytesCaptured} raw byte(s) captured")
        appendLine()
        appendLine("## Test Steps (${report.steps.size})")
        report.steps.forEach { s ->
            appendLine("- **[${s.status.label}] ${s.title}** (${s.durationMs} ms): ${s.detail}${if (s.evidence.isNotBlank()) " — `${s.evidence}`" else ""}")
        }
        appendLine()
        appendLine("## Capability & Sensor Matrix")
        report.capabilities.forEach { c ->
            appendLine("- **${c.capability}** (${c.sigUuidHint}): **${c.statusLabel}** — ${c.evidence}")
        }
        if (report.notificationProbes.isNotEmpty()) {
            appendLine()
            appendLine("## Notification / Streaming Probe")
            report.notificationProbes.forEach { n ->
                appendLine("- `${n.shortUuid}` (${n.label}, ${n.mode}): CCCD=${n.cccdWriteStatus}, packets=${n.packetsReceived}, bytes=${n.bytesReceived}, avgInterval=${n.avgIntervalMs}ms")
                if (n.sampleHexFrames.isNotEmpty()) {
                    appendLine("  - samples: ${n.sampleHexFrames.joinToString(" | ")}")
                }
            }
        }
        appendLine()
        appendLine("## Full GATT Inventory")
        report.services.forEach { s ->
            val tag = if (s.isStandardSig) "SIG" else "VENDOR"
            appendLine("### ${s.shortUuid} — ${s.label} [$tag]")
            s.characteristics.forEach { ch ->
                appendLine("- `${ch.shortUuid}` ${ch.label} [${ch.propertiesText}] status=`${ch.readStatus}` (${ch.byteLength}B)${if (ch.decodedHint.isNotBlank()) " → ${ch.decodedHint}" else ""}")
                if (ch.sampleHex.isNotBlank()) appendLine("  - hex: `${ch.sampleHex}`")
                ch.descriptors.forEach { d ->
                    appendLine("  - desc `${d.shortUuid}` ${d.label}: ${d.readStatus}${if (d.valueHex.isNotBlank()) " hex=`${d.valueHex}`" else ""}${if (d.valueText.isNotBlank()) " text=`${d.valueText}`" else ""}")
                }
            }
        }
    }

    private fun formatUtc(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(epochMs))
    }
}
