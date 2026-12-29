package com.example.core

import android.os.Build
import com.example.data.RedactionLevel
import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalGattSnapshotEntity
import com.example.data.local.LocalPendingRecordEntity
import com.example.data.local.LocalRawCaptureEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DiagnosticBundleOutput(
    val title: String,
    val redactionLevel: RedactionLevel,
    val eventCount: Int,
    val jsonText: String,
    val markdownText: String
)

/**
 * Pure Kotlin privacy redactor for diagnostic reports.
 * - METADATA_ONLY (default): UUIDs, GATT statuses, byte lengths, timing, error codes, masked IDs.
 *   Never includes health reading values, personal notes, account email, or unmasked BLE MACs.
 * - MASKED_SAMPLES: Adds truncated raw hex snippets for protocol inspection; health readings stay stripped.
 * - OPT_IN_READINGS: Explicitly includes selected parsed reading summaries for this single report only.
 */
object DiagnosticRedactor {

    private val EMAIL_REGEX = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val RAW_MAC_REGEX = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

    fun scrubSensitiveText(input: String): String {
        return input
            .replace(EMAIL_REGEX, "[REDACTED_EMAIL]")
            .replace(RAW_MAC_REGEX) { match ->
                val lastTwo = match.value.takeLast(5).replace(":", "").uppercase(Locale.US)
                "BLE-$lastTwo"
            }
    }

    fun buildBundle(
        redactionLevel: RedactionLevel,
        gattSnapshot: LocalGattSnapshotEntity?,
        events: List<LocalDiagnosticEventEntity>,
        rawCaptures: List<LocalRawCaptureEntity>,
        optInRecords: List<LocalPendingRecordEntity>,
        includeRawCaptureMeta: Boolean = true,
        fullProbeJson: String? = null
    ): DiagnosticBundleOutput {
        val nowMs = System.currentTimeMillis()
        val isoUtc = formatUtcIso(nowMs)

        val root = JSONObject().apply {
            put("schema", "health_coach_diagnostic_bundle_v1")
            put("generatedAtUtc", isoUtc)
            put("redactionLevel", redactionLevel.name)
            put("redactionLabel", redactionLevel.label)
            put("e910CapabilityStatus", "TO_BE_DISCOVERED_NOT_CONFIRMED")
            put("appVersion", com.example.BuildConfig.VERSION_NAME)
            put("osApi", Build.VERSION.SDK_INT)
            put("containsPersonalHealthReadings", redactionLevel == RedactionLevel.OPT_IN_READINGS && optInRecords.isNotEmpty())
            put("containsEmail", false)
            put("containsRawMac", false)
        }

        if (!fullProbeJson.isNullOrBlank()) {
            root.put("fullProbeReport", sanitizeFullProbeJson(fullProbeJson, redactionLevel))
        }

        if (gattSnapshot != null) {
            val gattObj = JSONObject().apply {
                put("deviceFingerprint", scrubSensitiveText(gattSnapshot.deviceFingerprint))
                put("mtuNegotiated", gattSnapshot.mtuNegotiated)
                put("serviceCount", gattSnapshot.serviceCount)
                put("characteristicCount", gattSnapshot.characteristicCount)
                put("probedAtUtc", formatUtcIso(gattSnapshot.probedAtEpochMs))
                put("services", sanitizeGattSummary(gattSnapshot.summaryJson, redactionLevel))
            }
            root.put("gattSnapshot", gattObj)
        } else {
            root.put("gattSnapshot", JSONObject.NULL)
        }

        if (includeRawCaptureMeta) {
            val capArr = JSONArray()
            rawCaptures.take(15).forEach { cap ->
                capArr.put(
                    JSONObject().apply {
                        put("sourcePipeline", cap.sourcePipeline)
                        put("captureKind", cap.captureKind)
                        put("deviceFingerprint", scrubSensitiveText(cap.deviceFingerprint))
                        put("byteLength", cap.byteLength)
                        put("chunkCount", cap.chunkCount)
                        put("parserVersion", cap.parserVersion)
                        put("unvalidated", cap.unvalidated)
                        put("sha256Prefix", cap.sha256.take(16))
                        put("startedAtUtc", formatUtcIso(cap.startedAtEpochMs))
                    }
                )
            }
            root.put("rawCaptureSummary", capArr)
        }

        val evtArr = JSONArray()
        events.take(80).forEach { evt ->
            val obj = JSONObject().apply {
                put("severity", evt.severity)
                put("subsystem", evt.subsystem)
                put("eventCode", evt.eventCode)
                put("message", scrubSensitiveText(evt.message))
                put("durationMs", evt.durationMs)
                if (evt.errorCode.isNotBlank()) put("errorCode", evt.errorCode)
                if (evt.mappingField.isNotBlank()) put("mappingField", evt.mappingField)
                if (evt.deviceFingerprint.isNotBlank()) {
                    put("deviceFingerprint", scrubSensitiveText(evt.deviceFingerprint))
                }
                put("occurredAtUtc", formatUtcIso(evt.occurredAtEpochMs))
                if (redactionLevel != RedactionLevel.METADATA_ONLY && evt.sampleHex.isNotBlank()) {
                    put("sampleHexTruncated", evt.sampleHex.take(72))
                }
            }
            evtArr.put(obj)
        }
        root.put("diagnosticEvents", evtArr)

        if (redactionLevel == RedactionLevel.OPT_IN_READINGS && optInRecords.isNotEmpty()) {
            val recArr = JSONArray()
            optInRecords.take(25).forEach { rec ->
                recArr.put(
                    JSONObject().apply {
                        put("category", rec.category)
                        put("sourceType", rec.sourceType)
                        put("sourceName", scrubSensitiveText(rec.sourceName))
                        put("numericValue", rec.numericValue?.takeIf { it.isFinite() } ?: JSONObject.NULL)
                        put("textValue", rec.textValue?.let { scrubSensitiveText(it).take(40) } ?: JSONObject.NULL)
                        put("unit", rec.unit)
                        put("recordedAtUtc", formatUtcIso(rec.recordedAtEpochMs))
                        put("timezoneOffset", rec.timezoneOffset)
                        put("unvalidated", rec.unvalidated)
                        // Personal notes intentionally omitted even on opt-in readings.
                    }
                )
            }
            root.put("optInHealthReadings", recArr)
        }

        val prettyJson = root.toString(2)
        val title = "E910 Diag (${redactionLevel.name}, ${events.take(80).size} events)"
        val markdown = buildMarkdown(title, redactionLevel, gattSnapshot, events.take(80), rawCaptures.take(15), optInRecords, prettyJson)

        return DiagnosticBundleOutput(
            title = title,
            redactionLevel = redactionLevel,
            eventCount = events.take(80).size,
            jsonText = prettyJson,
            markdownText = markdown
        )
    }

    private fun sanitizeGattSummary(summaryJson: String, level: RedactionLevel): Any {
        return try {
            val arr = JSONArray(summaryJson)
            val cleaned = JSONArray()
            for (i in 0 until arr.length()) {
                val svc = arr.getJSONObject(i)
                val charsOut = JSONArray()
                val charsIn = svc.optJSONArray("characteristics") ?: JSONArray()
                for (j in 0 until charsIn.length()) {
                    val c = charsIn.getJSONObject(j)
                    val out = JSONObject().apply {
                        put("uuid", c.optString("uuid"))
                        put("label", c.optString("label"))
                        put("isStandardSig", c.optBoolean("isStandardSig"))
                        put("properties", c.optString("properties"))
                        put("hasCccd", c.optBoolean("hasCccd"))
                        put("readStatus", c.optString("readStatus"))
                        put("byteLength", c.optInt("byteLength", 0))
                        if (level != RedactionLevel.METADATA_ONLY) {
                            val hex = c.optString("sampleHex")
                            if (hex.isNotBlank()) put("sampleHexTruncated", hex.take(64))
                        }
                    }
                    charsOut.put(out)
                }
                cleaned.put(
                    JSONObject().apply {
                        put("uuid", svc.optString("uuid"))
                        put("label", svc.optString("label"))
                        put("isStandardSig", svc.optBoolean("isStandardSig"))
                        put("characteristics", charsOut)
                    }
                )
            }
            cleaned
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun buildMarkdown(
        title: String,
        level: RedactionLevel,
        gatt: LocalGattSnapshotEntity?,
        events: List<LocalDiagnosticEventEntity>,
        captures: List<LocalRawCaptureEntity>,
        optInRecords: List<LocalPendingRecordEntity>,
        jsonFallback: String
    ): String = buildString {
        appendLine("# $title")
        appendLine("- **Redaction Tier**: ${level.label}")
        appendLine("- **E910 Capabilities**: To be discovered (not confirmed)")
        appendLine("- **Contains Personal Health Readings**: ${level == RedactionLevel.OPT_IN_READINGS && optInRecords.isNotEmpty()}")
        appendLine("- **Contains Email / Raw MAC**: No")
        if (jsonFallback.contains("\"fullProbeReport\"")) {
            appendLine("- **Includes Full Diagnostic Probe**: Yes (radio, PHY, RSSI, descriptors, capability matrix & passive notify probe in JSON below)")
        }
        appendLine()
        if (gatt != null) {
            appendLine("## Latest GATT Snapshot (${scrubSensitiveText(gatt.deviceFingerprint)})")
            appendLine("- MTU: ${gatt.mtuNegotiated} | Services: ${gatt.serviceCount} | Characteristics: ${gatt.characteristicCount}")
            appendLine()
        }
        if (captures.isNotEmpty()) {
            appendLine("## Raw Capture Summary (${captures.size})")
            captures.forEach { c ->
                appendLine("- `${c.captureKind}` (${c.sourcePipeline}): ${c.byteLength} bytes, ${c.chunkCount} chunk(s), sha256=${c.sha256.take(12)}…, unvalidated=${c.unvalidated}")
            }
            appendLine()
        }
        appendLine("## Diagnostic Timeline (${events.size} event(s))")
        events.take(40).forEach { e ->
            appendLine("- [${e.severity}] `${e.subsystem}/${e.eventCode}`: ${scrubSensitiveText(e.message)}${if (e.errorCode.isNotBlank()) " (err=${e.errorCode})" else ""}")
        }
        appendLine()
        appendLine("## Full JSON Bundle")
        appendLine("```json")
        appendLine(jsonFallback)
        appendLine("```")
    }

    private fun sanitizeFullProbeJson(rawJson: String, level: RedactionLevel): Any {
        return try {
            val scrubbed = scrubSensitiveText(rawJson)
            val obj = JSONObject(scrubbed)
            if (level == RedactionLevel.METADATA_ONLY) {
                obj.optJSONArray("notificationProbes")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.remove("sampleHexFrames")
                    }
                }
                obj.optJSONObject("radio")?.remove("advertisedManufacturerData")
                obj.optJSONArray("gattInventory")?.let { svcs ->
                    for (i in 0 until svcs.length()) {
                        val chars = svcs.optJSONObject(i)?.optJSONArray("characteristics") ?: continue
                        for (j in 0 until chars.length()) {
                            val ch = chars.optJSONObject(j) ?: continue
                            ch.remove("sampleHex")
                            ch.optJSONArray("descriptors")?.let { descs ->
                                for (k in 0 until descs.length()) {
                                    descs.optJSONObject(k)?.remove("valueHex")
                                }
                            }
                        }
                    }
                }
            }
            obj
        } catch (_: Exception) {
            JSONObject.NULL
        }
    }

    private fun formatUtcIso(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(epochMs))
    }
}
