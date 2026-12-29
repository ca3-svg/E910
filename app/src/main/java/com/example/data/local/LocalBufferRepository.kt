package com.example.data.local

import android.os.Build
import com.example.core.RawChunker
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

class LocalBufferRepository(private val dao: LocalBufferDao) {

    val rawCaptures: Flow<List<LocalRawCaptureEntity>> = dao.observeRawCaptures()
    val gattSnapshots: Flow<List<LocalGattSnapshotEntity>> = dao.observeGattSnapshots()
    val diagnosticEvents: Flow<List<LocalDiagnosticEventEntity>> = dao.observeDiagnosticEvents()
    val diagnosticReports: Flow<List<LocalDiagnosticReportEntity>> = dao.observeDiagnosticReports()
    val allCursors: Flow<List<LocalSyncCursorEntity>> = dao.observeAllCursors()

    val pendingQueueTotal: Flow<Int> = combine(
        dao.observeUnsyncedCaptureCount(),
        dao.observeUnsyncedRecordCount(),
        dao.observeUnsyncedEventCount(),
        dao.observeUnsyncedSnapshotCount(),
        dao.observeUnsyncedReportCount()
    ) { captures, records, events, snapshots, reports ->
        captures + records + events + snapshots + reports
    }

    suspend fun archiveRawBytes(
        sourcePipeline: String,
        captureKind: String,
        deviceFingerprint: String,
        bytes: ByteArray,
        parserVersion: String,
        startedAtEpochMs: Long,
        endedAtEpochMs: Long,
        timezoneOffset: String,
        unvalidated: Boolean
    ): LocalRawCaptureEntity {
        val captureId = "cap_${startedAtEpochMs}_${UUID.randomUUID().toString().take(8)}"
        val fullHash = RawChunker.sha256Hex(bytes)
        val chunks = RawChunker.splitIntoChunks(bytes)
        val header = LocalRawCaptureEntity(
            captureId = captureId,
            sourcePipeline = sourcePipeline,
            captureKind = captureKind,
            deviceFingerprint = deviceFingerprint,
            byteLength = bytes.size.toLong(),
            chunkCount = chunks.size,
            sha256 = fullHash,
            parserVersion = parserVersion,
            startedAtEpochMs = startedAtEpochMs,
            endedAtEpochMs = endedAtEpochMs,
            timezoneOffset = timezoneOffset,
            unvalidated = unvalidated,
            synced = false
        )
        val chunkEntities = chunks.map { c ->
            LocalRawChunkEntity(
                chunkKey = "${captureId}_${c.index}",
                captureId = captureId,
                chunkIndex = c.index,
                rawByteLength = c.rawByteLength,
                base64Data = c.base64Data,
                sha256 = c.sha256,
                synced = false
            )
        }
        dao.insertRawCapture(header)
        dao.insertRawChunks(chunkEntities)
        return header
    }

    suspend fun enqueueRecords(records: List<LocalPendingRecordEntity>) {
        if (records.isNotEmpty()) {
            dao.insertPendingRecords(records)
        }
    }

    suspend fun saveGattSnapshot(
        deviceFingerprint: String,
        mtuNegotiated: Int,
        serviceCount: Int,
        characteristicCount: Int,
        summaryJson: String
    ): LocalGattSnapshotEntity {
        val now = System.currentTimeMillis()
        val snap = LocalGattSnapshotEntity(
            snapshotId = "gatt_${now}_${UUID.randomUUID().toString().take(6)}",
            deviceFingerprint = deviceFingerprint,
            mtuNegotiated = mtuNegotiated,
            serviceCount = serviceCount,
            characteristicCount = characteristicCount,
            summaryJson = summaryJson,
            probedAtEpochMs = now,
            synced = false
        )
        dao.insertGattSnapshot(snap)
        return snap
    }

    suspend fun logEvent(
        severity: DiagnosticSeverity,
        subsystem: DiagnosticSubsystem,
        eventCode: String,
        message: String,
        durationMs: Long = 0L,
        errorCode: String = "",
        mappingField: String = "",
        deviceFingerprint: String = "",
        sampleHex: String = ""
    ) {
        val now = System.currentTimeMillis()
        val evt = LocalDiagnosticEventEntity(
            eventId = "evt_${now}_${UUID.randomUUID().toString().take(6)}",
            severity = severity.name,
            subsystem = subsystem.name,
            eventCode = eventCode.take(60),
            message = message.take(500),
            durationMs = durationMs.coerceAtLeast(0L),
            errorCode = errorCode.take(80),
            mappingField = mappingField.take(80),
            deviceFingerprint = deviceFingerprint.take(32),
            sampleHex = sampleHex.take(180),
            osApi = Build.VERSION.SDK_INT,
            occurredAtEpochMs = now,
            synced = false
        )
        dao.insertDiagnosticEvent(evt)
    }

    suspend fun saveDiagnosticReport(
        title: String,
        redactionLevel: String,
        bundleJson: String,
        aiReviewText: String,
        eventCount: Int
    ): LocalDiagnosticReportEntity {
        val now = System.currentTimeMillis()
        val report = LocalDiagnosticReportEntity(
            reportId = "rep_${now}_${UUID.randomUUID().toString().take(6)}",
            title = title.take(120),
            redactionLevel = redactionLevel,
            bundleJson = bundleJson,
            aiReviewText = aiReviewText,
            eventCount = eventCount,
            generatedAtEpochMs = now,
            synced = false
        )
        dao.insertDiagnosticReport(report)
        return report
    }

    suspend fun getCursor(key: String): String? = dao.getCursorValue(key)

    suspend fun setCursor(key: String, value: String) {
        dao.upsertCursor(LocalSyncCursorEntity(key, value, System.currentTimeMillis()))
    }

    suspend fun hasImportedHash(hash: String): Boolean = dao.hasImportedHash(hash)

    suspend fun markHashImported(hash: String, fileName: String, captureId: String) {
        dao.insertImportedHash(LocalImportedHashEntity(hash, fileName, captureId, System.currentTimeMillis()))
    }

    suspend fun getUnsyncedCaptures() = dao.getUnsyncedCaptures()
    suspend fun getChunksForCapture(captureId: String) = dao.getChunksForCapture(captureId)
    suspend fun markCaptureSynced(captureId: String) {
        dao.markCaptureSynced(captureId)
        dao.markChunksSynced(captureId)
    }

    suspend fun getUnsyncedRecords() = dao.getUnsyncedRecords()
    suspend fun markRecordsSynced(ids: List<String>) {
        if (ids.isNotEmpty()) dao.markRecordsSynced(ids)
    }

    suspend fun getRecentRecordsSnapshot() = dao.getRecentRecordsSnapshot()
    suspend fun getRecentDiagnosticEvents() = dao.getRecentDiagnosticEvents()
    suspend fun getUnsyncedSnapshots() = dao.getUnsyncedSnapshots()
    suspend fun markSnapshotSynced(id: String) = dao.markSnapshotSynced(id)
    suspend fun getUnsyncedDiagnosticEvents() = dao.getUnsyncedDiagnosticEvents()
    suspend fun markDiagnosticEventsSynced(ids: List<String>) {
        if (ids.isNotEmpty()) dao.markDiagnosticEventsSynced(ids)
    }
    suspend fun getUnsyncedDiagnosticReports() = dao.getUnsyncedDiagnosticReports()
    suspend fun markDiagnosticReportSynced(id: String) = dao.markDiagnosticReportSynced(id)
    suspend fun clearDiagnosticEvents() = dao.clearDiagnosticEvents()

    companion object {
        const val CURSOR_BLE_ADDRESS = "ble_saved_address"
        const val CURSOR_BLE_NAME = "ble_saved_name"
        const val CURSOR_HC_CHANGE_TOKEN = "hc_change_token"
        const val CURSOR_SAF_TREE_URI = "saf_tree_uri"
        const val CURSOR_SYNC_INTERVAL_HOURS = "sync_interval_hours"
        const val CURSOR_LAST_SYNC_MS = "last_sync_epoch_ms"
        const val CURSOR_LAST_SYNC_SUMMARY = "last_sync_summary"
        const val CURSOR_REMOTE_BRIDGE_ENABLED = "remote_bridge_enabled"
    }
}
