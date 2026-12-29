package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalBufferDao {

    // Raw captures
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRawCapture(capture: LocalRawCaptureEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRawChunks(chunks: List<LocalRawChunkEntity>)

    @Query("SELECT * FROM local_raw_captures ORDER BY startedAtEpochMs DESC LIMIT 100")
    fun observeRawCaptures(): Flow<List<LocalRawCaptureEntity>>

    @Query("SELECT * FROM local_raw_captures WHERE synced = 0 ORDER BY startedAtEpochMs ASC")
    suspend fun getUnsyncedCaptures(): List<LocalRawCaptureEntity>

    @Query("SELECT * FROM local_raw_chunks WHERE captureId = :captureId ORDER BY chunkIndex ASC")
    suspend fun getChunksForCapture(captureId: String): List<LocalRawChunkEntity>

    @Query("UPDATE local_raw_captures SET synced = 1 WHERE captureId = :captureId")
    suspend fun markCaptureSynced(captureId: String)

    @Query("UPDATE local_raw_chunks SET synced = 1 WHERE captureId = :captureId")
    suspend fun markChunksSynced(captureId: String)

    // Pending parsed health records
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingRecords(records: List<LocalPendingRecordEntity>)

    @Query("SELECT * FROM local_pending_records WHERE synced = 0 ORDER BY recordedAtEpochMs ASC LIMIT 400")
    suspend fun getUnsyncedRecords(): List<LocalPendingRecordEntity>

    @Query("SELECT COUNT(*) FROM local_pending_records WHERE synced = 0")
    fun observeUnsyncedRecordCount(): Flow<Int>

    @Query("UPDATE local_pending_records SET synced = 1 WHERE localId IN (:ids)")
    suspend fun markRecordsSynced(ids: List<String>)

    @Query("SELECT * FROM local_pending_records ORDER BY recordedAtEpochMs DESC LIMIT 50")
    suspend fun getRecentRecordsSnapshot(): List<LocalPendingRecordEntity>

    // GATT snapshots
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGattSnapshot(snapshot: LocalGattSnapshotEntity)

    @Query("SELECT * FROM local_gatt_snapshots ORDER BY probedAtEpochMs DESC LIMIT 20")
    fun observeGattSnapshots(): Flow<List<LocalGattSnapshotEntity>>

    @Query("SELECT * FROM local_gatt_snapshots WHERE synced = 0 ORDER BY probedAtEpochMs ASC")
    suspend fun getUnsyncedSnapshots(): List<LocalGattSnapshotEntity>

    @Query("UPDATE local_gatt_snapshots SET synced = 1 WHERE snapshotId = :id")
    suspend fun markSnapshotSynced(id: String)

    // Diagnostic events
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDiagnosticEvent(event: LocalDiagnosticEventEntity)

    @Query("SELECT * FROM local_diagnostic_events ORDER BY occurredAtEpochMs DESC LIMIT 300")
    fun observeDiagnosticEvents(): Flow<List<LocalDiagnosticEventEntity>>

    @Query("SELECT * FROM local_diagnostic_events ORDER BY occurredAtEpochMs DESC LIMIT 150")
    suspend fun getRecentDiagnosticEvents(): List<LocalDiagnosticEventEntity>

    @Query("SELECT * FROM local_diagnostic_events WHERE synced = 0 ORDER BY occurredAtEpochMs ASC LIMIT 100")
    suspend fun getUnsyncedDiagnosticEvents(): List<LocalDiagnosticEventEntity>

    @Query("UPDATE local_diagnostic_events SET synced = 1 WHERE eventId IN (:ids)")
    suspend fun markDiagnosticEventsSynced(ids: List<String>)

    @Query("DELETE FROM local_diagnostic_events")
    suspend fun clearDiagnosticEvents()

    // Diagnostic reports
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDiagnosticReport(report: LocalDiagnosticReportEntity)

    @Query("SELECT * FROM local_diagnostic_reports ORDER BY generatedAtEpochMs DESC LIMIT 30")
    fun observeDiagnosticReports(): Flow<List<LocalDiagnosticReportEntity>>

    @Query("SELECT * FROM local_diagnostic_reports WHERE synced = 0 ORDER BY generatedAtEpochMs ASC")
    suspend fun getUnsyncedDiagnosticReports(): List<LocalDiagnosticReportEntity>

    @Query("UPDATE local_diagnostic_reports SET synced = 1 WHERE reportId = :id")
    suspend fun markDiagnosticReportSynced(id: String)

    // Cursors & SHA-256 dedupe
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCursor(cursor: LocalSyncCursorEntity)

    @Query("SELECT cursorValue FROM local_sync_cursors WHERE cursorKey = :key LIMIT 1")
    suspend fun getCursorValue(key: String): String?

    @Query("SELECT * FROM local_sync_cursors")
    fun observeAllCursors(): Flow<List<LocalSyncCursorEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedHash(entity: LocalImportedHashEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM local_imported_hashes WHERE sha256 = :hash)")
    suspend fun hasImportedHash(hash: String): Boolean

    @Query("SELECT COUNT(*) FROM local_raw_captures WHERE synced = 0")
    fun observeUnsyncedCaptureCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM local_diagnostic_events WHERE synced = 0")
    fun observeUnsyncedEventCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM local_gatt_snapshots WHERE synced = 0")
    fun observeUnsyncedSnapshotCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM local_diagnostic_reports WHERE synced = 0")
    fun observeUnsyncedReportCount(): Flow<Int>
}
