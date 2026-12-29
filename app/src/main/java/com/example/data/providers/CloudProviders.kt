package com.example.data.providers

import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalDiagnosticReportEntity
import com.example.data.local.LocalGattSnapshotEntity
import com.example.data.local.LocalPendingRecordEntity
import com.example.data.local.LocalRawCaptureEntity
import com.example.data.local.LocalRawChunkEntity

/**
 * Vendor-neutral provider boundaries so the app can run on Google/Firebase services for V1
 * and swap to a self-hosted API, Supabase, Postgres/S3, or another LLM later without touching
 * core capture pipelines, Room entities, parsers, or diagnostics UI.
 */
interface AuthProvider {
    fun currentUserId(): String?
    fun currentUserEmail(): String?
}

interface CloudVaultAdapter {
    val backendLabel: String
    suspend fun pushRawCapture(
        userId: String,
        capture: LocalRawCaptureEntity,
        chunks: List<LocalRawChunkEntity>
    ): Result<Unit>

    suspend fun pushParsedRecords(
        userId: String,
        records: List<LocalPendingRecordEntity>
    ): Result<Unit>

    suspend fun pushSyncStatus(
        userId: String,
        sourceKey: String,
        state: String,
        lastSyncedAtEpochMs: Long,
        lastSummary: String,
        pendingQueueCount: Int
    ): Result<Unit>

    suspend fun pushGattSnapshot(
        userId: String,
        snapshot: LocalGattSnapshotEntity
    ): Result<Unit>

    suspend fun pushDiagnosticEvents(
        userId: String,
        events: List<LocalDiagnosticEventEntity>
    ): Result<Unit>

    suspend fun pushDiagnosticReport(
        userId: String,
        report: LocalDiagnosticReportEntity
    ): Result<Unit>
}

interface DiagnosticAiReviewProvider {
    suspend fun reviewDiagnosticBundle(
        bundleJson: String,
        redactionLevelLabel: String,
        focusQuestion: String
    ): Result<String>
}
