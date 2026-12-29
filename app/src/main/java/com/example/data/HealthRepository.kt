package com.example.data

import com.example.BuildConfig
import com.example.core.OperationType
import com.example.core.ParsedGlucoseReading
import com.example.core.RemoteBridgeCommand
import com.example.core.RemoteBridgePolicy
import com.example.core.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class HealthRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUid(expectedUid: String): String {
        val current = auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google before accessing cloud records.")
        check(current == expectedUid) { "Signed-in account changed; refusing cross-user operation." }
        return current
    }

    private fun userDoc(userId: String) = db.collection("users").document(userId)

    fun observeHealthRecords(userId: String): Flow<List<HealthRecord>> =
        userDoc(userId).collection("health_records")
            .orderBy("recordedAtEpochMs", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    HealthRecord::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    fun observeImportBatches(userId: String): Flow<List<ImportBatch>> =
        userDoc(userId).collection("import_batches")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    ImportBatch::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    fun observeDueDiligence(userId: String): Flow<List<DueDiligenceState>> =
        userDoc(userId).collection("due_diligence")
            .orderBy("itemNumber", Query.Direction.ASCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    DueDiligenceState::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    fun observeVisitPreps(userId: String): Flow<List<VisitPrep>> =
        userDoc(userId).collection("visit_preps")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    VisitPrep::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    fun observeCoachMessages(userId: String): Flow<List<CoachMessage>> =
        userDoc(userId).collection("coach_messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    CoachMessage::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    suspend fun addHealthRecord(
        userId: String,
        category: HealthCategory,
        sourceType: SourceType,
        sourceName: String,
        title: String,
        numericValue: Double?,
        textValue: String?,
        unit: String,
        recordedAtEpochMs: Long,
        timezoneOffset: String,
        notes: String?,
        qualityNote: String?,
        unvalidated: Boolean
    ): Result<Unit> {
        val colPath = "users/$userId/health_records"
        return try {
            val uid = requireUid(userId)
            val safeTitle = title.trim().ifEmpty { category.label }.take(120)
            val safeSource = sourceName.trim().ifEmpty { "Manual Entry" }.take(100)
            val safeUnit = unit.trim().take(40)
            val safeTz = timezoneOffset.trim().ifEmpty { currentTimezoneOffset() }.take(16)
            val docRef = userDoc(uid).collection("health_records").document()
            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "category" to category.name,
                "sourceType" to sourceType.name,
                "sourceName" to safeSource,
                "title" to safeTitle,
                "numericValue" to numericValue?.takeIf { it.isFinite() }?.coerceIn(-100000.0, 100000.0),
                "textValue" to textValue?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                "unit" to safeUnit,
                "recordedAtEpochMs" to recordedAtEpochMs.coerceIn(1L, 4102444800000L),
                "timezoneOffset" to safeTz,
                "notes" to notes?.trim()?.takeIf { it.isNotEmpty() }?.take(2000),
                "qualityNote" to qualityNote?.trim()?.takeIf { it.isNotEmpty() }?.take(300),
                "unvalidated" to unvalidated,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, colPath)
            Result.failure(e)
        }
    }

    suspend fun deleteHealthRecord(userId: String, recordId: String): Result<Unit> {
        val docPath = "users/$userId/health_records/$recordId"
        return try {
            val uid = requireUid(userId)
            require(recordId.isNotBlank())
            userDoc(uid).collection("health_records").document(recordId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun importDexcomBatch(
        userId: String,
        fileName: String,
        unit: String,
        timezoneNote: String,
        dateRangeLabel: String,
        readings: List<ParsedGlucoseReading>
    ): Result<Int> {
        val batchPath = "users/$userId/import_batches"
        return try {
            val uid = requireUid(userId)
            val batchDoc = userDoc(uid).collection("import_batches").document()
            val batchId = batchDoc.id
            val tzOffset = currentTimezoneOffset()

            batchDoc.set(
                mapOf(
                    "userId" to uid,
                    "sourceName" to "Dexcom G7 CSV",
                    "fileName" to fileName.trim().ifEmpty { "Clarity_Export.csv" }.take(200),
                    "recordCount" to readings.size.coerceAtMost(50000),
                    "unit" to unit.take(40),
                    "timezoneNote" to timezoneNote.take(120),
                    "dateRangeLabel" to dateRangeLabel.take(120),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Commit in safe Firestore write-batch chunks (max 400 per batch)
            val chunks = readings.chunked(400)
            for (chunk in chunks) {
                val writeBatch = db.batch()
                for (r in chunk) {
                    val recDoc = userDoc(uid).collection("health_records").document()
                    val payload = mutableMapOf<String, Any?>(
                        "userId" to uid,
                        "category" to HealthCategory.GLUCOSE.name,
                        "sourceType" to SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                        "sourceName" to "Dexcom G7 CSV",
                        "title" to "CGM Glucose (${r.unit})",
                        "numericValue" to r.numericValue?.takeIf { it.isFinite() }?.coerceIn(-100000.0, 100000.0),
                        "textValue" to r.textValue?.take(500),
                        "unit" to r.unit.take(40),
                        "recordedAtEpochMs" to r.recordedAtEpochMs.coerceIn(1L, 4102444800000L),
                        "timezoneOffset" to tzOffset,
                        "qualityNote" to r.qualityNote.take(300),
                        "unvalidated" to false,
                        "importBatchId" to batchId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                    writeBatch.set(recDoc, payload)
                }
                writeBatch.commit().await()
            }
            Result.success(readings.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, batchPath)
            Result.failure(e)
        }
    }

    suspend fun upsertDueDiligenceItem(
        userId: String,
        question: DueDiligenceQuestion,
        status: DueDiligenceStatus,
        answerNote: String,
        evidenceRef: String,
        existsInCloud: Boolean
    ): Result<Unit> {
        val docId = "item_${question.number}"
        val docPath = "users/$userId/due_diligence/$docId"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("due_diligence").document(docId)
            if (existsInCloud) {
                docRef.update(
                    mapOf(
                        "status" to status.name,
                        "answerNote" to answerNote.trim().take(2000),
                        "evidenceRef" to evidenceRef.trim().take(300),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "itemNumber" to question.number,
                        "category" to question.category.take(80),
                        "status" to status.name,
                        "answerNote" to answerNote.trim().take(2000),
                        "evidenceRef" to evidenceRef.trim().take(300),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveVisitPrep(
        userId: String,
        title: String,
        timeWindow: String,
        summary: String,
        limitations: String,
        questions: List<String>,
        evidenceCount: Int
    ): Result<Unit> {
        val colPath = "users/$userId/visit_preps"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("visit_preps").document()
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "title" to title.trim().ifEmpty { "Clinician Visit Prep" }.take(140),
                    "timeWindow" to timeWindow.trim().ifEmpty { "Recent records" }.take(60),
                    "summary" to summary.trim().take(6000),
                    "limitations" to limitations.trim().ifEmpty { "Review records and limitations with your clinician." }.take(2000),
                    "questions" to questions.map { it.trim() }.filter { it.isNotEmpty() }.take(20),
                    "evidenceCount" to evidenceCount.coerceIn(0, 10000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, colPath)
            Result.failure(e)
        }
    }

    suspend fun deleteVisitPrep(userId: String, prepId: String): Result<Unit> {
        val docPath = "users/$userId/visit_preps/$prepId"
        return try {
            val uid = requireUid(userId)
            userDoc(uid).collection("visit_preps").document(prepId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendCoachMessage(
        userId: String,
        role: MessageRole,
        text: String,
        evidenceNote: String
    ): Result<Unit> {
        val colPath = "users/$userId/coach_messages"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("coach_messages").document()
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "role" to role.name,
                    "text" to text.trim().ifEmpty { " " }.take(10000),
                    "evidenceNote" to evidenceNote.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, colPath)
            Result.failure(e)
        }
    }

    suspend fun uploadRawCaptureWithChunks(
        userId: String,
        capture: com.example.data.local.LocalRawCaptureEntity,
        chunks: List<com.example.data.local.LocalRawChunkEntity>
    ): Result<Unit> {
        val docPath = "users/$userId/raw_captures/${capture.captureId}"
        return try {
            val uid = requireUid(userId)
            val capRef = userDoc(uid).collection("raw_captures").document(capture.captureId)
            if (!capRef.get().await().exists()) {
                capRef.set(
                    mapOf(
                        "userId" to uid,
                        "sourcePipeline" to capture.sourcePipeline.take(40),
                        "captureKind" to capture.captureKind.take(40),
                        "deviceFingerprint" to capture.deviceFingerprint.take(40),
                        "byteLength" to capture.byteLength.coerceAtLeast(0L),
                        "chunkCount" to capture.chunkCount.coerceAtLeast(0),
                        "sha256" to capture.sha256.take(64),
                        "parserVersion" to capture.parserVersion.take(30),
                        "startedAtEpochMs" to capture.startedAtEpochMs.coerceIn(1L, 4102444800000L),
                        "endedAtEpochMs" to capture.endedAtEpochMs.coerceIn(1L, 4102444800000L),
                        "timezoneOffset" to capture.timezoneOffset.take(16),
                        "unvalidated" to capture.unvalidated,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            for (chunk in chunks) {
                val chunkRef = capRef.collection("chunks").document("chunk_${chunk.chunkIndex}")
                if (!chunkRef.get().await().exists()) {
                    chunkRef.set(
                        mapOf(
                            "userId" to uid,
                            "chunkIndex" to chunk.chunkIndex,
                            "rawByteLength" to chunk.rawByteLength.coerceIn(0, 131072),
                            "base64Data" to chunk.base64Data,
                            "sha256" to chunk.sha256.take(64),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun uploadPendingHealthRecords(
        userId: String,
        records: List<com.example.data.local.LocalPendingRecordEntity>
    ): Result<Unit> {
        val colPath = "users/$userId/health_records"
        return try {
            val uid = requireUid(userId)
            val safeBatches = records.chunked(350)
            for (batchSlice in safeBatches) {
                val batch = db.batch()
                for (r in batchSlice) {
                    val safeDocId = r.localId
                        .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        .take(120)
                        .ifEmpty { "rec_${r.recordedAtEpochMs}" }
                    val docRef = userDoc(uid).collection("health_records").document(safeDocId)
                    val safeNumeric = r.numericValue?.takeIf { it.isFinite() }?.coerceIn(-100000.0, 100000.0)
                    val exists = docRef.get().await().exists()
                    if (exists) {
                        val updatePayload = mutableMapOf<String, Any?>(
                            "category" to r.category,
                            "sourceType" to r.sourceType,
                            "sourceName" to r.sourceName.take(100),
                            "title" to r.title.take(120),
                            "numericValue" to safeNumeric,
                            "textValue" to r.textValue?.take(500),
                            "unit" to r.unit.take(40),
                            "recordedAtEpochMs" to r.recordedAtEpochMs.coerceIn(1L, 4102444800000L),
                            "timezoneOffset" to r.timezoneOffset.take(16),
                            "notes" to r.notes?.take(2000),
                            "qualityNote" to r.qualityNote?.take(300),
                            "unvalidated" to r.unvalidated,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ).filterValues { it != null }
                        batch.update(docRef, updatePayload)
                    } else {
                        val createPayload = mutableMapOf<String, Any?>(
                            "userId" to uid,
                            "category" to r.category,
                            "sourceType" to r.sourceType,
                            "sourceName" to r.sourceName.take(100),
                            "title" to r.title.take(120),
                            "numericValue" to safeNumeric,
                            "textValue" to r.textValue?.take(500),
                            "unit" to r.unit.take(40),
                            "recordedAtEpochMs" to r.recordedAtEpochMs.coerceIn(1L, 4102444800000L),
                            "timezoneOffset" to r.timezoneOffset.take(16),
                            "notes" to r.notes?.take(2000),
                            "qualityNote" to r.qualityNote?.take(300),
                            "unvalidated" to r.unvalidated,
                            "rawCaptureId" to r.rawCaptureId?.take(128),
                            "parserVersion" to r.parserVersion?.take(30),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ).filterValues { it != null }
                        batch.set(docRef, createPayload)
                    }
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, colPath)
            Result.failure(e)
        }
    }

    suspend fun upsertSyncStatus(
        userId: String,
        sourceKey: String,
        state: String,
        lastSyncedAtEpochMs: Long,
        lastSummary: String,
        pendingQueueCount: Int
    ): Result<Unit> {
        val docId = sourceKey.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(60)
        val docPath = "users/$userId/sync_status/$docId"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("sync_status").document(docId)
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "sourceKey" to docId,
                    "state" to state.take(40),
                    "lastSyncedAtEpochMs" to lastSyncedAtEpochMs.coerceIn(0L, 4102444800000L),
                    "lastSummary" to lastSummary.take(300),
                    "pendingQueueCount" to pendingQueueCount.coerceAtLeast(0),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun uploadGattSnapshot(
        userId: String,
        snapshot: com.example.data.local.LocalGattSnapshotEntity
    ): Result<Unit> {
        val docPath = "users/$userId/gatt_snapshots/${snapshot.snapshotId}"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("gatt_snapshots").document(snapshot.snapshotId)
            if (!docRef.get().await().exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "deviceFingerprint" to snapshot.deviceFingerprint.take(40),
                        "mtuNegotiated" to snapshot.mtuNegotiated.coerceIn(0, 1024),
                        "serviceCount" to snapshot.serviceCount.coerceIn(0, 200),
                        "characteristicCount" to snapshot.characteristicCount.coerceIn(0, 1000),
                        "summaryJson" to snapshot.summaryJson.take(45000),
                        "probedAtEpochMs" to snapshot.probedAtEpochMs.coerceIn(1L, 4102444800000L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun uploadDiagnosticEvents(
        userId: String,
        events: List<com.example.data.local.LocalDiagnosticEventEntity>
    ): Result<Unit> {
        val colPath = "users/$userId/diagnostic_events"
        return try {
            val uid = requireUid(userId)
            for (slice in events.chunked(200)) {
                val batch = db.batch()
                var writesInBatch = 0
                for (evt in slice) {
                    val docRef = userDoc(uid).collection("diagnostic_events").document(evt.eventId)
                    if (!docRef.get().await().exists()) {
                        batch.set(
                            docRef,
                            mapOf(
                                "userId" to uid,
                                "severity" to evt.severity,
                                "subsystem" to evt.subsystem,
                                "eventCode" to evt.eventCode.take(60),
                                "message" to evt.message.take(500),
                                "durationMs" to evt.durationMs.coerceIn(0L, 86400000L),
                                "errorCode" to evt.errorCode.take(80),
                                "mappingField" to evt.mappingField.take(80),
                                "deviceFingerprint" to evt.deviceFingerprint.take(40),
                                "appVersion" to BuildConfig.VERSION_NAME.take(30),
                                "osApi" to evt.osApi.coerceIn(0, 100),
                                "occurredAtEpochMs" to evt.occurredAtEpochMs.coerceIn(1L, 4102444800000L),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        writesInBatch++
                    }
                }
                if (writesInBatch > 0) {
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, colPath)
            Result.failure(e)
        }
    }

    suspend fun uploadDiagnosticReport(
        userId: String,
        report: com.example.data.local.LocalDiagnosticReportEntity,
        fullPayloadCaptureId: String? = null,
        fullPayloadSha256: String? = null,
        fullPayloadByteLength: Long? = null,
        payloadChunked: Boolean = false
    ): Result<Unit> {
        val docPath = "users/$userId/diagnostic_reports/${report.reportId}"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("diagnostic_reports").document(report.reportId)
            if (!docRef.get().await().exists()) {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "title" to report.title.take(120),
                    "redactionLevel" to report.redactionLevel,
                    "bundleJson" to report.bundleJson.take(48000),
                    "aiReviewText" to report.aiReviewText.take(10000),
                    "eventCount" to report.eventCount.coerceIn(0, 500),
                    "generatedAtEpochMs" to report.generatedAtEpochMs.coerceIn(1L, 4102444800000L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!fullPayloadCaptureId.isNullOrBlank()) {
                    payload["fullPayloadCaptureId"] = fullPayloadCaptureId.take(128)
                }
                if (!fullPayloadSha256.isNullOrBlank() && fullPayloadSha256.length == 64) {
                    payload["fullPayloadSha256"] = fullPayloadSha256
                }
                if (fullPayloadByteLength != null && fullPayloadByteLength >= 0L) {
                    payload["fullPayloadByteLength"] = fullPayloadByteLength.coerceAtMost(52_428_800L)
                }
                if (payloadChunked || !fullPayloadCaptureId.isNullOrBlank()) {
                    payload["payloadChunked"] = payloadChunked
                }
                docRef.set(payload.filterValues { it != null }).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertBridgeStatus(
        userId: String,
        deviceId: String,
        bridgeEnabled: Boolean,
        diagnosticsScreenOpen: Boolean,
        blePermissionGranted: Boolean,
        bluetoothEnabled: Boolean,
        bandBondState: String,
        bandConnectionState: String,
        activeCommandId: String,
        lastReportId: String,
        lastHeartbeatEpochMs: Long,
        appVersion: String,
        osApi: Int
    ): Result<Unit> {
        val safeDeviceId = deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
        val docPath = "users/$userId/bridge_status/$safeDeviceId"
        return try {
            val uid = requireUid(userId)
            val docRef = userDoc(uid).collection("bridge_status").document(safeDeviceId)
            val exists = docRef.get().await().exists()
            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "deviceId" to safeDeviceId,
                "bridgeEnabled" to bridgeEnabled,
                "diagnosticsScreenOpen" to diagnosticsScreenOpen,
                "blePermissionGranted" to blePermissionGranted,
                "bluetoothEnabled" to bluetoothEnabled,
                "bandBondState" to bandBondState.take(32),
                "bandConnectionState" to bandConnectionState.take(40),
                "activeCommandId" to activeCommandId.take(128),
                "lastReportId" to lastReportId.take(128),
                "lastHeartbeatEpochMs" to lastHeartbeatEpochMs.coerceIn(0L, 4102444800000L),
                "appVersion" to appVersion.take(30),
                "osApi" to osApi.coerceIn(0, 100),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (exists) {
                docRef.update(fields).await()
            } else {
                fields["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(fields).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observePendingBridgeCommands(userId: String): Flow<List<RemoteBridgeCommand>> =
        userDoc(userId).collection("bridge_commands")
            .whereEqualTo("status", "PENDING")
            .limit(5)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    RemoteBridgeCommand(
                        commandId = doc.id,
                        userId = data["userId"] as? String ?: "",
                        commandType = data["commandType"] as? String ?: "",
                        probeName = data["probeName"] as? String ?: "",
                        listenWindowSec = (data["listenWindowSec"] as? Number)?.toInt() ?: 0,
                        redactionLevel = data["redactionLevel"] as? String ?: "",
                        status = data["status"] as? String ?: "",
                        requestedAtEpochMs = (data["requestedAtEpochMs"] as? Number)?.toLong() ?: 0L,
                        expiresAtEpochMs = (data["expiresAtEpochMs"] as? Number)?.toLong() ?: 0L,
                        hasDisallowedFields = RemoteBridgePolicy.hasDisallowedFieldNames(data.keys)
                    )
                }
            }

    suspend fun updateBridgeCommandStatus(
        userId: String,
        commandId: String,
        status: String,
        startedAtEpochMs: Long? = null,
        completedAtEpochMs: Long? = null,
        resultReportId: String? = null,
        resultCaptureId: String? = null,
        errorCode: String? = null,
        errorMessage: String? = null
    ): Result<Unit> {
        val docPath = "users/$userId/bridge_commands/$commandId"
        return try {
            val uid = requireUid(userId)
            val updates = mutableMapOf<String, Any>(
                "status" to status,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (startedAtEpochMs != null) updates["startedAtEpochMs"] = startedAtEpochMs.coerceIn(0L, 4102444800000L)
            if (completedAtEpochMs != null) updates["completedAtEpochMs"] = completedAtEpochMs.coerceIn(0L, 4102444800000L)
            if (resultReportId != null) updates["resultReportId"] = resultReportId.take(128)
            if (resultCaptureId != null) updates["resultCaptureId"] = resultCaptureId.take(128)
            if (errorCode != null) updates["errorCode"] = errorCode.take(60)
            if (errorMessage != null) updates["errorMessage"] = errorMessage.take(300)
            userDoc(uid).collection("bridge_commands").document(commandId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        fun currentTimezoneOffset(): String {
            val tz = TimeZone.getDefault()
            val offsetMs = tz.getOffset(System.currentTimeMillis())
            val sign = if (offsetMs >= 0) "+" else "-"
            val absMin = kotlin.math.abs(offsetMs) / 60000
            val hours = absMin / 60
            val mins = absMin % 60
            return String.format(Locale.US, "UTC%s%02d:%02d", sign, hours, mins)
        }

        fun formatEpoch(epochMs: Long): String {
            val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            return fmt.format(Date(epochMs))
        }
    }
}
