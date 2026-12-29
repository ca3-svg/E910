package com.example.core

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ParsedGlucoseReading(
    val recordedAtEpochMs: Long,
    val numericValue: Double?,
    val textValue: String?,
    val unit: String,
    val qualityNote: String,
    val rawTimestamp: String
)

data class DexcomParseResult(
    val fileName: String,
    val unit: String,
    val timezoneNote: String,
    val dateRangeLabel: String,
    val readings: List<ParsedGlucoseReading>,
    val skippedCount: Int,
    val errorMessage: String? = null
)

object DexcomCsvParser {

    private val isoFormats = listOf(
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "MM/dd/yyyy HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm"
    )

    fun parse(fileName: String, csvContent: String, timezoneOffsetLabel: String): DexcomParseResult {
        val lines = csvContent.removePrefix("\uFEFF").lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (lines.isEmpty()) {
            return DexcomParseResult(
                fileName = fileName,
                unit = "mmol/L",
                timezoneNote = timezoneOffsetLabel,
                dateRangeLabel = "",
                readings = emptyList(),
                skippedCount = 0,
                errorMessage = "The selected CSV file is empty."
            )
        }

        val headerIndex = lines.indexOfFirst { line ->
            val lower = line.lowercase(Locale.ROOT)
            lower.contains("timestamp") && lower.contains("glucose value")
        }

        if (headerIndex < 0) {
            return DexcomParseResult(
                fileName = fileName,
                unit = "mmol/L",
                timezoneNote = timezoneOffsetLabel,
                dateRangeLabel = "",
                readings = emptyList(),
                skippedCount = lines.size,
                errorMessage = "Could not locate Dexcom Clarity headers (Timestamp and Glucose Value)."
            )
        }

        val headers = parseCsvLine(lines[headerIndex]).map { it.trim() }
        val tsCol = headers.indexOfFirst { it.contains("Timestamp", ignoreCase = true) }
        val eventTypeCol = headers.indexOfFirst { it.contains("Event Type", ignoreCase = true) }
        val glucoseCol = headers.indexOfFirst { it.contains("Glucose Value", ignoreCase = true) }

        val unit = when {
            glucoseCol >= 0 && headers[glucoseCol].contains("mg/dL", ignoreCase = true) -> "mg/dL"
            glucoseCol >= 0 && headers[glucoseCol].contains("mmol", ignoreCase = true) -> "mmol/L"
            else -> "mmol/L"
        }

        val readings = mutableListOf<ParsedGlucoseReading>()
        var skipped = 0

        for (i in (headerIndex + 1) until lines.size) {
            val cols = parseCsvLine(lines[i])
            if (tsCol !in cols.indices || glucoseCol !in cols.indices) {
                skipped++
                continue
            }

            val eventType = if (eventTypeCol in cols.indices) cols[eventTypeCol].trim() else "EGV"
            if (eventType.isNotEmpty() && !eventType.equals("EGV", ignoreCase = true)) {
                continue
            }

            val rawTs = cols[tsCol].trim()
            val rawGlucose = cols[glucoseCol].trim()
            if (rawTs.isEmpty() || rawGlucose.isEmpty()) {
                skipped++
                continue
            }

            val epochMs = parseTimestamp(rawTs)
            if (epochMs == null) {
                skipped++
                continue
            }

            val numeric = rawGlucose.toDoubleOrNull()
            val qualityNote = when {
                numeric != null -> "Dexcom Clarity EGV export; verify sensor lag and calibration context."
                rawGlucose.equals("Low", ignoreCase = true) -> "Reported below sensor threshold ('Low')."
                rawGlucose.equals("High", ignoreCase = true) -> "Reported above sensor threshold ('High')."
                else -> "Non-numeric sensor entry: $rawGlucose"
            }

            readings.add(
                ParsedGlucoseReading(
                    recordedAtEpochMs = epochMs,
                    numericValue = numeric,
                    textValue = if (numeric == null) rawGlucose else null,
                    unit = unit,
                    qualityNote = qualityNote,
                    rawTimestamp = rawTs
                )
            )
        }

        val displayFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        val sorted = readings.sortedBy { it.recordedAtEpochMs }
        val rangeLabel = if (sorted.isNotEmpty()) {
            val start = displayFmt.format(sorted.first().recordedAtEpochMs)
            val end = displayFmt.format(sorted.last().recordedAtEpochMs)
            if (start == end) start else "$start – $end"
        } else {
            ""
        }

        return DexcomParseResult(
            fileName = fileName,
            unit = unit,
            timezoneNote = "$timezoneOffsetLabel (assumed local export clock)",
            dateRangeLabel = rangeLabel,
            readings = sorted,
            skippedCount = skipped,
            errorMessage = if (sorted.isEmpty()) "No valid EGV glucose rows found in file." else null
        )
    }

    private fun parseTimestamp(raw: String): Long? {
        val trimmed = raw.trim()
        val isUtc = trimmed.endsWith("Z", ignoreCase = true)
        val normalized = if (isUtc) trimmed.dropLast(1) else trimmed
        val targetTz = if (isUtc) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()
        for (pattern in isoFormats) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = targetTz
                }
                val parsed = fmt.parse(normalized)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString())
        return result
    }
}
