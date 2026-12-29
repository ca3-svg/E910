package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "local_raw_captures")
data class LocalRawCaptureEntity(
    @PrimaryKey val captureId: String,
    val sourcePipeline: String,
    val captureKind: String,
    val deviceFingerprint: String,
    val byteLength: Long,
    val chunkCount: Int,
    val sha256: String,
    val parserVersion: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val timezoneOffset: String,
    val unvalidated: Boolean,
    val synced: Boolean = false
)

@Entity(tableName = "local_raw_chunks")
data class LocalRawChunkEntity(
    @PrimaryKey val chunkKey: String,
    val captureId: String,
    val chunkIndex: Int,
    val rawByteLength: Int,
    val base64Data: String,
    val sha256: String,
    val synced: Boolean = false
)

@Entity(tableName = "local_pending_records")
data class LocalPendingRecordEntity(
    @PrimaryKey val localId: String,
    val category: String,
    val sourceType: String,
    val sourceName: String,
    val title: String,
    val numericValue: Double?,
    val textValue: String?,
    val unit: String,
    val recordedAtEpochMs: Long,
    val timezoneOffset: String,
    val notes: String?,
    val qualityNote: String?,
    val unvalidated: Boolean,
    val rawCaptureId: String?,
    val parserVersion: String?,
    val synced: Boolean = false
)

@Entity(tableName = "local_gatt_snapshots")
data class LocalGattSnapshotEntity(
    @PrimaryKey val snapshotId: String,
    val deviceFingerprint: String,
    val mtuNegotiated: Int,
    val serviceCount: Int,
    val characteristicCount: Int,
    val summaryJson: String,
    val probedAtEpochMs: Long,
    val synced: Boolean = false
)

@Entity(tableName = "local_diagnostic_events")
data class LocalDiagnosticEventEntity(
    @PrimaryKey val eventId: String,
    val severity: String,
    val subsystem: String,
    val eventCode: String,
    val message: String,
    val durationMs: Long,
    val errorCode: String,
    val mappingField: String,
    val deviceFingerprint: String,
    val sampleHex: String,
    val osApi: Int,
    val occurredAtEpochMs: Long,
    val synced: Boolean = false
)

@Entity(tableName = "local_diagnostic_reports")
data class LocalDiagnosticReportEntity(
    @PrimaryKey val reportId: String,
    val title: String,
    val redactionLevel: String,
    val bundleJson: String,
    val aiReviewText: String,
    val eventCount: Int,
    val generatedAtEpochMs: Long,
    val synced: Boolean = false
)

@Entity(tableName = "local_sync_cursors")
data class LocalSyncCursorEntity(
    @PrimaryKey val cursorKey: String,
    val cursorValue: String,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "local_imported_hashes")
data class LocalImportedHashEntity(
    @PrimaryKey val sha256: String,
    val fileName: String,
    val captureId: String,
    val importedAtEpochMs: Long
)
