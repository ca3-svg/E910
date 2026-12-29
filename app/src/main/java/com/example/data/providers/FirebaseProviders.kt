package com.example.data.providers

import com.example.data.HealthRepository
import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalDiagnosticReportEntity
import com.example.data.local.LocalGattSnapshotEntity
import com.example.data.local.LocalPendingRecordEntity
import com.example.data.local.LocalRawCaptureEntity
import com.example.data.local.LocalRawChunkEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class FirebaseAuthProvider(
    private val auth: FirebaseAuth = Firebase.auth
) : AuthProvider {
    override fun currentUserId(): String? = auth.currentUser?.uid
    override fun currentUserEmail(): String? = auth.currentUser?.email
}

class FirestoreCloudVaultAdapter(
    private val repository: HealthRepository
) : CloudVaultAdapter {
    override val backendLabel: String = "Firebase Firestore (Replaceable V1 Adapter)"

    override suspend fun pushRawCapture(
        userId: String,
        capture: LocalRawCaptureEntity,
        chunks: List<LocalRawChunkEntity>
    ): Result<Unit> = repository.uploadRawCaptureWithChunks(userId, capture, chunks)

    override suspend fun pushParsedRecords(
        userId: String,
        records: List<LocalPendingRecordEntity>
    ): Result<Unit> = repository.uploadPendingHealthRecords(userId, records)

    override suspend fun pushSyncStatus(
        userId: String,
        sourceKey: String,
        state: String,
        lastSyncedAtEpochMs: Long,
        lastSummary: String,
        pendingQueueCount: Int
    ): Result<Unit> = repository.upsertSyncStatus(
        userId = userId,
        sourceKey = sourceKey,
        state = state,
        lastSyncedAtEpochMs = lastSyncedAtEpochMs,
        lastSummary = lastSummary,
        pendingQueueCount = pendingQueueCount
    )

    override suspend fun pushGattSnapshot(
        userId: String,
        snapshot: LocalGattSnapshotEntity
    ): Result<Unit> = repository.uploadGattSnapshot(userId, snapshot)

    override suspend fun pushDiagnosticEvents(
        userId: String,
        events: List<LocalDiagnosticEventEntity>
    ): Result<Unit> = repository.uploadDiagnosticEvents(userId, events)

    override suspend fun pushDiagnosticReport(
        userId: String,
        report: LocalDiagnosticReportEntity
    ): Result<Unit> = repository.uploadDiagnosticReport(userId, report)
}
