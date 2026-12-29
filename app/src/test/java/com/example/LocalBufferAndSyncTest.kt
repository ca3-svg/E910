package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.RawChunker
import com.example.core.SyncCoordinator
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.local.AppDatabase
import com.example.data.local.LocalBufferRepository
import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalDiagnosticReportEntity
import com.example.data.local.LocalGattSnapshotEntity
import com.example.data.local.LocalPendingRecordEntity
import com.example.data.local.LocalRawCaptureEntity
import com.example.data.local.LocalRawChunkEntity
import com.example.data.providers.AuthProvider
import com.example.data.providers.CloudVaultAdapter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalBufferAndSyncTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var buffer: LocalBufferRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        buffer = LocalBufferRepository(db.localBufferDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun pendingQueueTotalCountsCapturesRecordsEventsSnapshotsAndReports() = runBlocking {
        assertEquals(0, buffer.pendingQueueTotal.first())

        buffer.archiveRawBytes(
            sourcePipeline = "BLE_OPEN_GATT",
            captureKind = "ECG_CAPTURE",
            deviceFingerprint = "E910-1234",
            bytes = ByteArray(16) { it.toByte() },
            parserVersion = "raw_v1",
            startedAtEpochMs = 1_700_000_000_000L,
            endedAtEpochMs = 1_700_000_005_000L,
            timezoneOffset = "UTC",
            unvalidated = true
        )
        buffer.enqueueRecords(
            listOf(
                LocalPendingRecordEntity(
                    localId = "rec_test_1",
                    category = "GLUCOSE",
                    sourceType = "DEVICE_PROCESSED_ESTIMATE",
                    sourceName = "Dexcom G7 CSV",
                    title = "CGM Glucose",
                    numericValue = 6.2,
                    textValue = null,
                    unit = "mmol/L",
                    recordedAtEpochMs = 1_700_000_001_000L,
                    timezoneOffset = "UTC",
                    notes = null,
                    qualityNote = null,
                    unvalidated = false,
                    rawCaptureId = null,
                    parserVersion = "v1"
                )
            )
        )
        buffer.logEvent(
            severity = DiagnosticSeverity.INFO,
            subsystem = DiagnosticSubsystem.BLE,
            eventCode = "TEST_EVT",
            message = "Test event"
        )
        buffer.saveGattSnapshot(
            deviceFingerprint = "E910-1234",
            mtuNegotiated = 247,
            serviceCount = 2,
            characteristicCount = 5,
            summaryJson = "[]"
        )
        buffer.saveDiagnosticReport(
            title = "Test Diag",
            redactionLevel = "METADATA_ONLY",
            bundleJson = "{}",
            aiReviewText = "",
            eventCount = 1
        )

        assertEquals(5, buffer.pendingQueueTotal.first())
    }

    @Test
    fun syncCoordinatorReportsCloudFailureAndLeavesFailedItemsQueued() = runBlocking {
        val cap = buffer.archiveRawBytes(
            sourcePipeline = "BLE_OPEN_GATT",
            captureKind = "ECG_CAPTURE",
            deviceFingerprint = "E910-ABCD",
            bytes = ByteArray(1024) { 7 },
            parserVersion = "raw_v1",
            startedAtEpochMs = 1_700_000_000_000L,
            endedAtEpochMs = 1_700_000_002_000L,
            timezoneOffset = "UTC",
            unvalidated = true
        )

        val fakeAuth = object : AuthProvider {
            override fun currentUserId(): String = "user_1"
            override fun currentUserEmail(): String = "test@example.com"
        }
        val failingVault = object : CloudVaultAdapter {
            override val backendLabel = "Fake Failing Vault"
            override suspend fun pushRawCapture(
                userId: String,
                capture: LocalRawCaptureEntity,
                chunks: List<LocalRawChunkEntity>
            ): Result<Unit> = Result.failure(IllegalStateException("Network unavailable"))

            override suspend fun pushParsedRecords(
                userId: String,
                records: List<LocalPendingRecordEntity>
            ): Result<Unit> = Result.success(Unit)

            override suspend fun pushSyncStatus(
                userId: String,
                sourceKey: String,
                state: String,
                lastSyncedAtEpochMs: Long,
                lastSummary: String,
                pendingQueueCount: Int
            ): Result<Unit> = Result.success(Unit)

            override suspend fun pushGattSnapshot(
                userId: String,
                snapshot: LocalGattSnapshotEntity
            ): Result<Unit> = Result.success(Unit)

            override suspend fun pushDiagnosticEvents(
                userId: String,
                events: List<LocalDiagnosticEventEntity>
            ): Result<Unit> = Result.success(Unit)

            override suspend fun pushDiagnosticReport(
                userId: String,
                report: LocalDiagnosticReportEntity
            ): Result<Unit> = Result.success(Unit)
        }

        val coordinator = SyncCoordinator(context, buffer, fakeAuth, failingVault)
        val report = coordinator.runFullSync("test")

        assertEquals(0, report.cloudCapturesPushed)
        assertTrue("Expected failure info in summary, got: ${report.summary}", report.summary.contains("err"))
        assertFalse(buffer.getUnsyncedCaptures().none { it.captureId == cap.captureId })

        val events = buffer.getRecentDiagnosticEvents()
        assertTrue(events.any { it.eventCode == "CLOUD_RAW_ERR" })
    }

    @Test
    fun sha256DedupePreventsDuplicateHashRegistration() = runBlocking {
        val hash = RawChunker.sha256Hex("sample".toByteArray())
        assertFalse(buffer.hasImportedHash(hash))
        buffer.markHashImported(hash, "file1.csv", "cap_1")
        assertTrue(buffer.hasImportedHash(hash))
    }
}
