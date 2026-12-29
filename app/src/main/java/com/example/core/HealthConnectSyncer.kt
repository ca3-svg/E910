package com.example.core

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.HealthCategory
import com.example.data.HealthRepository
import com.example.data.SourceType
import com.example.data.local.LocalBufferRepository
import com.example.data.local.LocalPendingRecordEntity
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.reflect.KClass

data class HealthConnectStatus(
    val available: Boolean,
    val statusMessage: String,
    val hasPermissions: Boolean
)

/**
 * Read-only Health Connect differential syncer (Vitafit scale & vitals).
 * Guarded for API 26+ to preserve project minSdk = 24 safely.
 */
class HealthConnectSyncer(
    private val context: Context,
    private val localBuffer: LocalBufferRepository
) {
    private val appContext = context.applicationContext

    private val recordClasses: Set<KClass<out Record>> = setOf(
        WeightRecord::class,
        BodyFatRecord::class,
        HeartRateRecord::class,
        SleepSessionRecord::class,
        StepsRecord::class,
        OxygenSaturationRecord::class,
        BodyTemperatureRecord::class,
        BloodGlucoseRecord::class
    )

    val readPermissions: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            emptySet()
        } else {
            recordClasses.mapNotNull {
                runCatching { HealthPermission.getReadPermission(it) }.getOrNull()
            }.toSet()
        }
    }

    suspend fun getStatus(): HealthConnectStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return HealthConnectStatus(false, "Requires Android 8.0+ (API 26+).", false)
        }
        return try {
            val sdkStatus = HealthConnectClient.getSdkStatus(appContext)
            when (sdkStatus) {
                HealthConnectClient.SDK_AVAILABLE -> {
                    val client = HealthConnectClient.getOrCreate(appContext)
                    val perms = readPermissions
                    val granted = runCatching { client.permissionController.getGrantedPermissions() }
                        .getOrDefault(emptySet())
                    val hasAny = granted.any { it in perms }
                    HealthConnectStatus(
                        available = true,
                        statusMessage = if (hasAny) "Connected (${granted.count { it in perms }}/${perms.size} types)" else "Ready — grant read access",
                        hasPermissions = hasAny
                    )
                }
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                    HealthConnectStatus(false, "Health Connect update required.", false)
                else ->
                    HealthConnectStatus(false, "Health Connect not available on this device.", false)
            }
        } catch (e: Exception) {
            HealthConnectStatus(false, "Health Connect unavailable: ${e.javaClass.simpleName}", false)
        }
    }

    suspend fun syncNow(): Result<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return Result.success(0)
        }
        val startMs = System.currentTimeMillis()
        val status = getStatus()
        if (!status.available) {
            return Result.success(0)
        }
        if (!status.hasPermissions) {
            localBuffer.logEvent(
                severity = DiagnosticSeverity.WARN,
                subsystem = DiagnosticSubsystem.HC,
                eventCode = "HC_NO_PERM",
                message = "Health Connect permissions not granted; skipped sync."
            )
            return Result.success(0)
        }

        return try {
            val client = HealthConnectClient.getOrCreate(appContext)
            val tzOffset = HealthRepository.currentTimezoneOffset()
            val savedToken = localBuffer.getCursor(LocalBufferRepository.CURSOR_HC_CHANGE_TOKEN)
            val pending = mutableListOf<LocalPendingRecordEntity>()

            if (!savedToken.isNullOrBlank()) {
                var token: String = savedToken
                var hasMore = true
                var tokenExpired = false
                while (hasMore) {
                    val response = client.getChanges(token)
                    if (response.changesTokenExpired) {
                        tokenExpired = true
                        break
                    }
                    response.changes.filterIsInstance<UpsertionChange>().forEach { change ->
                        mapRecord(change.record, tzOffset)?.let { pending.add(it) }
                    }
                    token = response.nextChangesToken
                    hasMore = response.hasMore
                }
                if (tokenExpired) {
                    readRecentLookback(client, tzOffset, pending)
                    val freshToken = client.getChangesToken(ChangesTokenRequest(recordTypes = recordClasses))
                    localBuffer.setCursor(LocalBufferRepository.CURSOR_HC_CHANGE_TOKEN, freshToken)
                } else {
                    localBuffer.setCursor(LocalBufferRepository.CURSOR_HC_CHANGE_TOKEN, token)
                }
            } else {
                readRecentLookback(client, tzOffset, pending)
                val freshToken = client.getChangesToken(ChangesTokenRequest(recordTypes = recordClasses))
                localBuffer.setCursor(LocalBufferRepository.CURSOR_HC_CHANGE_TOKEN, freshToken)
            }

            if (pending.isNotEmpty()) {
                localBuffer.enqueueRecords(pending)
            }
            localBuffer.logEvent(
                severity = DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.HC,
                eventCode = "HC_SYNC_OK",
                message = "Health Connect sync queued ${pending.size} record(s).",
                durationMs = System.currentTimeMillis() - startMs
            )
            Result.success(pending.size)
        } catch (e: Exception) {
            localBuffer.logEvent(
                severity = DiagnosticSeverity.ERROR,
                subsystem = DiagnosticSubsystem.HC,
                eventCode = "HC_SYNC_ERR",
                message = "Health Connect sync failed: ${e.message ?: e::class.simpleName}",
                durationMs = System.currentTimeMillis() - startMs,
                errorCode = e::class.simpleName.orEmpty()
            )
            Result.failure(e)
        }
    }

    private suspend fun readRecentLookback(
        client: HealthConnectClient,
        tzOffset: String,
        out: MutableList<LocalPendingRecordEntity>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val end = Instant.now()
        val start = end.minus(14, ChronoUnit.DAYS)
        val filter = TimeRangeFilter.between(start, end)
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

        for (kClass in recordClasses) {
            val perm = HealthPermission.getReadPermission(kClass)
            if (perm !in granted) continue
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(recordType = kClass, timeRangeFilter = filter))
                res.records.forEach { rec -> mapRecord(rec, tzOffset)?.let { out.add(it) } }
            }.onFailure { e ->
                localBuffer.logEvent(
                    severity = DiagnosticSeverity.WARN,
                    subsystem = DiagnosticSubsystem.HC,
                    eventCode = "HC_TYPE_ERR",
                    message = "Skipped ${kClass.simpleName}: ${e.message}",
                    mappingField = kClass.simpleName.orEmpty()
                )
            }
        }
    }

    private fun mapRecord(record: Record, tzOffset: String): LocalPendingRecordEntity? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val origin = record.metadata.dataOrigin.packageName.trim().ifBlank { "health_connect" }
        val recId = "hc_${record.metadata.id.ifBlank { "${record::class.simpleName}_${System.nanoTime()}" }}"
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .take(120)
        val sourceLabel = "HC: $origin".take(100)

        return when (record) {
            is WeightRecord -> LocalPendingRecordEntity(
                localId = recId,
                category = HealthCategory.WEIGHT.name,
                sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                sourceName = sourceLabel,
                title = "Scale Weight",
                numericValue = record.weight.inKilograms,
                textValue = null,
                unit = "kg",
                recordedAtEpochMs = record.time.toEpochMilli(),
                timezoneOffset = tzOffset,
                notes = null,
                qualityNote = "Health Connect origin: $origin",
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
            is BodyFatRecord -> LocalPendingRecordEntity(
                localId = recId,
                category = HealthCategory.WEIGHT.name,
                sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                sourceName = sourceLabel,
                title = "Body Fat %",
                numericValue = record.percentage.value,
                textValue = null,
                unit = "%",
                recordedAtEpochMs = record.time.toEpochMilli(),
                timezoneOffset = tzOffset,
                notes = null,
                qualityNote = "BIA scale estimate via Health Connect ($origin)",
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
            is HeartRateRecord -> {
                val avg = record.samples.map { it.beatsPerMinute }.average().takeIf { it.isFinite() } ?: return null
                LocalPendingRecordEntity(
                    localId = recId,
                    category = HealthCategory.ACTIVITY.name,
                    sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                    sourceName = sourceLabel,
                    title = "Heart Rate (${record.samples.size} samples)",
                    numericValue = avg,
                    textValue = null,
                    unit = "bpm",
                    recordedAtEpochMs = record.endTime.toEpochMilli(),
                    timezoneOffset = tzOffset,
                    notes = null,
                    qualityNote = "Health Connect origin: $origin",
                    unvalidated = false,
                    rawCaptureId = null,
                    parserVersion = "hc_v1"
                )
            }
            is SleepSessionRecord -> {
                val minutes = ChronoUnit.MINUTES.between(record.startTime, record.endTime).toDouble()
                LocalPendingRecordEntity(
                    localId = recId,
                    category = HealthCategory.SLEEP.name,
                    sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                    sourceName = sourceLabel,
                    title = record.title?.trim()?.takeIf { it.isNotEmpty() }?.take(80) ?: "Sleep Session",
                    numericValue = minutes,
                    textValue = null,
                    unit = "min",
                    recordedAtEpochMs = record.endTime.toEpochMilli(),
                    timezoneOffset = tzOffset,
                    notes = record.notes?.take(200),
                    qualityNote = "Health Connect origin: $origin",
                    unvalidated = false,
                    rawCaptureId = null,
                    parserVersion = "hc_v1"
                )
            }
            is StepsRecord -> LocalPendingRecordEntity(
                localId = recId,
                category = HealthCategory.ACTIVITY.name,
                sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                sourceName = sourceLabel,
                title = "Steps",
                numericValue = record.count.toDouble(),
                textValue = null,
                unit = "steps",
                recordedAtEpochMs = record.endTime.toEpochMilli(),
                timezoneOffset = tzOffset,
                notes = null,
                qualityNote = "Health Connect origin: $origin",
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
            is OxygenSaturationRecord -> LocalPendingRecordEntity(
                localId = recId,
                category = HealthCategory.SYMPTOM.name,
                sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                sourceName = sourceLabel,
                title = "SpO2",
                numericValue = record.percentage.value,
                textValue = null,
                unit = "%",
                recordedAtEpochMs = record.time.toEpochMilli(),
                timezoneOffset = tzOffset,
                notes = null,
                qualityNote = "Health Connect origin: $origin",
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
            is BodyTemperatureRecord -> LocalPendingRecordEntity(
                localId = recId,
                category = HealthCategory.SYMPTOM.name,
                sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                sourceName = sourceLabel,
                title = "Body Temperature",
                numericValue = record.temperature.inCelsius,
                textValue = null,
                unit = "°C",
                recordedAtEpochMs = record.time.toEpochMilli(),
                timezoneOffset = tzOffset,
                notes = null,
                qualityNote = "Health Connect origin: $origin",
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
            is BloodGlucoseRecord -> LocalPendingRecordEntity(
                localId = recId,
                category = HealthCategory.GLUCOSE.name,
                sourceType = SourceType.DEVICE_PROCESSED_ESTIMATE.name,
                sourceName = sourceLabel,
                title = "Blood Glucose",
                numericValue = record.level.inMillimolesPerLiter,
                textValue = null,
                unit = "mmol/L",
                recordedAtEpochMs = record.time.toEpochMilli(),
                timezoneOffset = tzOffset,
                notes = null,
                qualityNote = "Health Connect origin: $origin",
                unvalidated = false,
                rawCaptureId = null,
                parserVersion = "hc_v1"
            )
            else -> null
        }
    }
}
