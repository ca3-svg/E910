package com.example.core

import android.content.Context
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.local.LocalBufferRepository
import com.example.data.providers.AuthProvider
import com.example.data.providers.CloudVaultAdapter
import kotlinx.coroutines.flow.first

data class SyncRunReport(
    val hcRecordsQueued: Int,
    val csvRecordsQueued: Int,
    val cloudCapturesPushed: Int,
    val cloudRecordsPushed: Int,
    val cloudDiagnosticsPushed: Int,
    val summary: String
)

/**
 * Coordinates local collection across Health Connect & Dexcom CSV SAF folder, then flushes
 * pending raw captures, chunks, parsed records, GATT snapshots, and diagnostics through
 * the vendor-neutral CloudVaultAdapter.
 */
class SyncCoordinator(
    context: Context,
    private val localBuffer: LocalBufferRepository,
    private val authProvider: AuthProvider,
    private val cloudVault: CloudVaultAdapter
) {
    private val hcSyncer = HealthConnectSyncer(context, localBuffer)
    private val csvImporter = DexcomFolderImporter(context, localBuffer)

    suspend fun runFullSync(trigger: String = "manual"): SyncRunReport {
        val startMs = System.currentTimeMillis()
        localBuffer.logEvent(
            severity = DiagnosticSeverity.INFO,
            subsystem = DiagnosticSubsystem.SYNC,
            eventCode = "SYNC_START",
            message = "Starting $trigger sync pipeline."
        )

        val hcResult = hcSyncer.syncNow()
        val hcQueued = hcResult.getOrDefault(0)
        val csvResult = csvImporter.importNewFilesFromSavedFolder()
        val csvQueued = csvResult.getOrDefault(0)
        var errorCount = 0
        if (hcResult.isFailure) errorCount++
        if (csvResult.isFailure) errorCount++

        var capPushed = 0
        var recPushed = 0
        var diagPushed = 0
        val uid = authProvider.currentUserId()

        if (uid != null) {
            // 1. Raw captures + ordered base64 chunks
            for (cap in localBuffer.getUnsyncedCaptures()) {
                val chunks = localBuffer.getChunksForCapture(cap.captureId)
                val res = cloudVault.pushRawCapture(uid, cap, chunks)
                if (res.isSuccess) {
                    localBuffer.markCaptureSynced(cap.captureId)
                    capPushed++
                } else {
                    errorCount++
                    localBuffer.logEvent(
                        severity = DiagnosticSeverity.ERROR,
                        subsystem = DiagnosticSubsystem.CLOUD,
                        eventCode = "CLOUD_RAW_ERR",
                        message = "Failed uploading capture ${cap.captureId}: ${res.exceptionOrNull()?.message ?: "unknown"}",
                        errorCode = res.exceptionOrNull()?.let { it::class.simpleName }.orEmpty()
                    )
                }
            }

            // 2. Parsed records
            val unsyncedRecords = localBuffer.getUnsyncedRecords()
            if (unsyncedRecords.isNotEmpty()) {
                val res = cloudVault.pushParsedRecords(uid, unsyncedRecords)
                if (res.isSuccess) {
                    localBuffer.markRecordsSynced(unsyncedRecords.map { it.localId })
                    recPushed = unsyncedRecords.size
                } else {
                    errorCount++
                    localBuffer.logEvent(
                        severity = DiagnosticSeverity.ERROR,
                        subsystem = DiagnosticSubsystem.CLOUD,
                        eventCode = "CLOUD_REC_ERR",
                        message = "Failed uploading ${unsyncedRecords.size} record(s): ${res.exceptionOrNull()?.message ?: "unknown"}",
                        errorCode = res.exceptionOrNull()?.let { it::class.simpleName }.orEmpty()
                    )
                }
            }

            // 3. GATT snapshots
            for (snap in localBuffer.getUnsyncedSnapshots()) {
                val res = cloudVault.pushGattSnapshot(uid, snap)
                if (res.isSuccess) {
                    localBuffer.markSnapshotSynced(snap.snapshotId)
                    diagPushed++
                } else {
                    errorCount++
                    localBuffer.logEvent(
                        severity = DiagnosticSeverity.WARN,
                        subsystem = DiagnosticSubsystem.CLOUD,
                        eventCode = "CLOUD_GATT_ERR",
                        message = "Failed uploading GATT snapshot ${snap.snapshotId}: ${res.exceptionOrNull()?.message ?: "unknown"}",
                        errorCode = res.exceptionOrNull()?.let { it::class.simpleName }.orEmpty()
                    )
                }
            }

            // 4. Diagnostic events
            val unsyncedEvents = localBuffer.getUnsyncedDiagnosticEvents()
            if (unsyncedEvents.isNotEmpty()) {
                val res = cloudVault.pushDiagnosticEvents(uid, unsyncedEvents)
                if (res.isSuccess) {
                    localBuffer.markDiagnosticEventsSynced(unsyncedEvents.map { it.eventId })
                    diagPushed += unsyncedEvents.size
                } else {
                    errorCount++
                }
            }

            // 5. Diagnostic reports
            for (rep in localBuffer.getUnsyncedDiagnosticReports()) {
                val res = cloudVault.pushDiagnosticReport(uid, rep)
                if (res.isSuccess) {
                    localBuffer.markDiagnosticReportSynced(rep.reportId)
                    diagPushed++
                } else {
                    errorCount++
                }
            }

            val remaining = localBuffer.pendingQueueTotal.first()
            val errSuffix = if (errorCount > 0) " • $errorCount err(s)" else ""
            val summary = "HC +$hcQueued, CSV +$csvQueued • Cloud: $capPushed raw, $recPushed rec, $diagPushed diag$errSuffix"
            cloudVault.pushSyncStatus(
                userId = uid,
                sourceKey = "all_pipelines",
                state = when {
                    errorCount > 0 && remaining > 0 -> "ERROR"
                    remaining == 0 -> "IDLE"
                    else -> "QUEUED_OFFLINE"
                },
                lastSyncedAtEpochMs = System.currentTimeMillis(),
                lastSummary = summary,
                pendingQueueCount = remaining
            )
            localBuffer.setCursor(LocalBufferRepository.CURSOR_LAST_SYNC_MS, System.currentTimeMillis().toString())
            localBuffer.setCursor(LocalBufferRepository.CURSOR_LAST_SYNC_SUMMARY, summary)
            localBuffer.logEvent(
                severity = if (errorCount > 0) DiagnosticSeverity.WARN else DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.SYNC,
                eventCode = "SYNC_DONE",
                message = "Completed $trigger sync: $summary",
                durationMs = System.currentTimeMillis() - startMs
            )
            return SyncRunReport(hcQueued, csvQueued, capPushed, recPushed, diagPushed, summary)
        } else {
            val errSuffix = if (errorCount > 0) " • $errorCount err(s)" else ""
            val summary = "Queued locally (sign in to cloud sync): HC +$hcQueued, CSV +$csvQueued$errSuffix"
            localBuffer.setCursor(LocalBufferRepository.CURSOR_LAST_SYNC_MS, System.currentTimeMillis().toString())
            localBuffer.setCursor(LocalBufferRepository.CURSOR_LAST_SYNC_SUMMARY, summary)
            return SyncRunReport(hcQueued, csvQueued, 0, 0, 0, summary)
        }
    }
}
