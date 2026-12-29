package com.example.core

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.HealthCategory
import com.example.data.HealthRepository
import com.example.data.SourceType
import com.example.data.local.LocalBufferRepository
import com.example.data.local.LocalPendingRecordEntity

/**
 * Watches a user-selected SAF folder (zero broad storage permissions) for Dexcom G7 Clarity CSV files.
 * Archives untouched raw bytes in chunked Room storage first, deduplicates via SHA-256, and enqueues
 * parsed glucose records linked to rawCaptureId and parserVersion.
 */
class DexcomFolderImporter(
    context: Context,
    private val localBuffer: LocalBufferRepository
) {
    private val appContext = context.applicationContext

    suspend fun importNewFilesFromSavedFolder(): Result<Int> {
        val startMs = System.currentTimeMillis()
        val uriString = localBuffer.getCursor(LocalBufferRepository.CURSOR_SAF_TREE_URI)
        if (uriString.isNullOrBlank()) return Result.success(0)

        return try {
            val treeUri = Uri.parse(uriString)
            val root = DocumentFile.fromTreeUri(appContext, treeUri)
            if (root == null || !root.canRead()) {
                localBuffer.logEvent(
                    severity = DiagnosticSeverity.WARN,
                    subsystem = DiagnosticSubsystem.CSV,
                    eventCode = "CSV_FOLDER_UNREADABLE",
                    message = "Persisted Dexcom CSV folder is no longer readable; re-select folder."
                )
                return Result.success(0)
            }

            val csvFiles = root.listFiles().filter { file ->
                file.isFile && (file.name.orEmpty().endsWith(".csv", ignoreCase = true))
            }

            var totalReadings = 0
            var filesImported = 0
            val tzOffset = HealthRepository.currentTimezoneOffset()

            for (file in csvFiles) {
                val fileName = file.name ?: "clarity_export.csv"
                val bytes = appContext.contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
                    ?: continue
                val hash = RawChunker.sha256Hex(bytes)
                if (localBuffer.hasImportedHash(hash)) continue

                val csvText = bytes.toString(Charsets.UTF_8)
                val parsed = DexcomCsvParser.parse(fileName, csvText, tzOffset)
                val now = System.currentTimeMillis()
                val capture = localBuffer.archiveRawBytes(
                    sourcePipeline = "DEXCOM_CSV_SAF",
                    captureKind = "DEXCOM_G7_CSV",
                    deviceFingerprint = "DEXCOM-G7",
                    bytes = bytes,
                    parserVersion = "dexcom_csv_v1",
                    startedAtEpochMs = now,
                    endedAtEpochMs = now,
                    timezoneOffset = tzOffset,
                    unvalidated = false
                )

                if (parsed.errorMessage != null && parsed.readings.isEmpty()) {
                    localBuffer.logEvent(
                        severity = DiagnosticSeverity.WARN,
                        subsystem = DiagnosticSubsystem.PARSER,
                        eventCode = "CSV_PARSE_FAILED",
                        message = "Archived $fileName (${bytes.size}B) but parser skipped: ${parsed.errorMessage}",
                        mappingField = "Timestamp/Glucose Value"
                    )
                } else {
                    val entities = parsed.readings.mapIndexed { idx, r ->
                        LocalPendingRecordEntity(
                            localId = "csv_${hash.take(10)}_$idx",
                            category = HealthCategory.GLUCOSE.name,
                            sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                            sourceName = "Dexcom G7 CSV",
                            title = "CGM Glucose (${r.unit})",
                            numericValue = r.numericValue,
                            textValue = r.textValue,
                            unit = r.unit,
                            recordedAtEpochMs = r.recordedAtEpochMs,
                            timezoneOffset = tzOffset,
                            notes = null,
                            qualityNote = r.qualityNote,
                            unvalidated = false,
                            rawCaptureId = capture.captureId,
                            parserVersion = "dexcom_csv_v1"
                        )
                    }
                    localBuffer.enqueueRecords(entities)
                    totalReadings += entities.size
                    filesImported++
                    if (parsed.skippedCount > 0) {
                        localBuffer.logEvent(
                            severity = DiagnosticSeverity.WARN,
                            subsystem = DiagnosticSubsystem.PARSER,
                            eventCode = "CSV_ROWS_SKIPPED",
                            message = "$fileName: imported ${entities.size}, skipped ${parsed.skippedCount} row(s).",
                            mappingField = "EGV"
                        )
                    }
                }
                localBuffer.markHashImported(hash, fileName, capture.captureId)
            }

            localBuffer.logEvent(
                severity = DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.CSV,
                eventCode = "CSV_SCAN_OK",
                message = "Checked ${csvFiles.size} CSV(s); imported $filesImported new file(s) ($totalReadings readings).",
                durationMs = System.currentTimeMillis() - startMs
            )
            Result.success(totalReadings)
        } catch (e: Exception) {
            localBuffer.logEvent(
                severity = DiagnosticSeverity.ERROR,
                subsystem = DiagnosticSubsystem.CSV,
                eventCode = "CSV_SCAN_ERR",
                message = "Dexcom folder scan failed: ${e.message}",
                durationMs = System.currentTimeMillis() - startMs,
                errorCode = e::class.simpleName.orEmpty()
            )
            Result.failure(e)
        }
    }
}
