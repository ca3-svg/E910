package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class HealthCategory(
    val label: String,
    val defaultUnit: String,
    val defaultSourceType: SourceType
) {
    WEIGHT("Weight", "kg", SourceType.DEVICE_PROCESSED_ESTIMATE),
    GLUCOSE("Glucose", "mmol/L", SourceType.DEVICE_PROCESSED_ESTIMATE),
    ENERGY("Energy", "/10", SourceType.USER_OBSERVATION),
    MOOD("Mood", "/10", SourceType.USER_OBSERVATION),
    PAIN("Pain", "/10", SourceType.USER_OBSERVATION),
    INFLAMMATION("Perceived Inflammation", "/10", SourceType.USER_OBSERVATION),
    SLEEP("Sleep", "min", SourceType.USER_OBSERVATION),
    ACTIVITY("Activity", "min", SourceType.USER_OBSERVATION),
    FOOD_ALLERGY("Food / Allergy", "", SourceType.USER_OBSERVATION),
    LAB_RESULT("Lab Result", "", SourceType.CLINICAL_RECORD),
    MEDICATION_NOTE("Medication Note", "", SourceType.CLINICAL_RECORD),
    SYMPTOM("Symptom / Reaction", "", SourceType.USER_OBSERVATION);

    companion object {
        fun fromRaw(raw: String): HealthCategory =
            entries.firstOrNull { it.name == raw } ?: SYMPTOM
    }
}

enum class SourceType(
    val label: String,
    val shortLabel: String,
    val description: String
) {
    RAW_SIGNAL(
        "Raw Signal",
        "Raw",
        "Direct unprocessed sensor or waveform output before algorithm interpretation."
    ),
    DEVICE_PROCESSED_ESTIMATE(
        "Device Estimate",
        "Device Est.",
        "Algorithmically derived consumer wearable, CGM, or smart-scale estimate."
    ),
    USER_OBSERVATION(
        "User Observation",
        "Self-Report",
        "Subjective self-check-in, symptom, food, or environment note entered by you."
    ),
    CLINICAL_RECORD(
        "Clinical Record",
        "Clinical",
        "Blood test, clinician note, DNA report, or documented prescription record."
    );

    companion object {
        fun fromRaw(raw: String): SourceType =
            entries.firstOrNull { it.name == raw } ?: USER_OBSERVATION
    }
}

enum class DueDiligenceStatus(val label: String) {
    NOT_ASKED("Not asked"),
    ASKED("Asked"),
    ANSWERED("Answered"),
    VERIFIED("Verified"),
    BLOCKER("Blocker");

    companion object {
        fun fromRaw(raw: String): DueDiligenceStatus =
            entries.firstOrNull { it.name == raw } ?: NOT_ASKED
    }
}

enum class MessageRole {
    USER,
    COACH;

    companion object {
        fun fromRaw(raw: String): MessageRole =
            entries.firstOrNull { it.name == raw } ?: COACH
    }
}

@Keep
@IgnoreExtraProperties
data class HealthRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = HealthCategory.ENERGY.name,
    val sourceType: String = SourceType.USER_OBSERVATION.name,
    val sourceName: String = "Manual Entry",
    val title: String = "",
    val numericValue: Double? = null,
    val textValue: String? = null,
    val unit: String = "",
    val recordedAtEpochMs: Long = 0L,
    val timezoneOffset: String = "UTC",
    val notes: String? = null,
    val qualityNote: String? = null,
    val unvalidated: Boolean = false,
    val importBatchId: String? = null,
    val rawCaptureId: String? = null,
    val parserVersion: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val categoryEnum: HealthCategory get() = HealthCategory.fromRaw(category)
    val sourceTypeEnum: SourceType get() = SourceType.fromRaw(sourceType)
}

@Keep
@IgnoreExtraProperties
data class ImportBatch(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceName: String = "",
    val fileName: String = "",
    val recordCount: Long = 0L,
    val unit: String = "",
    val timezoneNote: String = "",
    val dateRangeLabel: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DueDiligenceState(
    @DocumentId val id: String = "",
    val userId: String = "",
    val itemNumber: Long = 0L,
    val category: String = "",
    val status: String = DueDiligenceStatus.NOT_ASKED.name,
    val answerNote: String = "",
    val evidenceRef: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: DueDiligenceStatus get() = DueDiligenceStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class VisitPrep(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val timeWindow: String = "",
    val summary: String = "",
    val limitations: String = "",
    val questions: List<String> = emptyList(),
    val evidenceCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CoachMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val text: String = "",
    val evidenceNote: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val roleEnum: MessageRole get() = MessageRole.fromRaw(role)
}

enum class RedactionLevel(val label: String, val summary: String) {
    METADATA_ONLY(
        "Structure & Telemetry Only",
        "UUIDs, GATT status codes, byte lengths, timing, parser errors, and masked device ID. Zero health readings, notes, or email."
    ),
    MASKED_SAMPLES(
        "Masked Payload Samples",
        "Adds truncated raw hex/CSV structural snippets for protocol debugging. Parsed health readings, notes, and email remain stripped."
    ),
    OPT_IN_READINGS(
        "Include Health Readings (Opt-In)",
        "Explicitly includes selected parsed reading summaries for this report only when debugging a data-mapping issue."
    );

    companion object {
        fun fromRaw(raw: String): RedactionLevel =
            entries.firstOrNull { it.name == raw } ?: METADATA_ONLY
    }
}

enum class DiagnosticSubsystem(val label: String) {
    BLE("BLE"),
    HC("Health Connect"),
    CSV("Dexcom CSV"),
    PARSER("Parser"),
    SYNC("Sync"),
    CLOUD("Cloud");

    companion object {
        fun fromRaw(raw: String): DiagnosticSubsystem =
            entries.firstOrNull { it.name == raw } ?: SYNC
    }
}

enum class DiagnosticSeverity(val label: String) {
    INFO("Info"),
    WARN("Warn"),
    ERROR("Error");

    companion object {
        fun fromRaw(raw: String): DiagnosticSeverity =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

@Keep
@IgnoreExtraProperties
data class RawCapture(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourcePipeline: String = "",
    val captureKind: String = "",
    val deviceFingerprint: String = "",
    val byteLength: Long = 0L,
    val chunkCount: Long = 0L,
    val sha256: String = "",
    val parserVersion: String = "v1",
    val startedAtEpochMs: Long = 0L,
    val endedAtEpochMs: Long = 0L,
    val timezoneOffset: String = "UTC",
    val unvalidated: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncStatusDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceKey: String = "",
    val state: String = "IDLE",
    val lastSyncedAtEpochMs: Long = 0L,
    val lastSummary: String = "",
    val pendingQueueCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GattSnapshot(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceFingerprint: String = "",
    val mtuNegotiated: Long = 0L,
    val serviceCount: Long = 0L,
    val characteristicCount: Long = 0L,
    val summaryJson: String = "",
    val probedAtEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DiagnosticEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val severity: String = DiagnosticSeverity.INFO.name,
    val subsystem: String = DiagnosticSubsystem.SYNC.name,
    val eventCode: String = "",
    val message: String = "",
    val durationMs: Long = 0L,
    val errorCode: String = "",
    val mappingField: String = "",
    val deviceFingerprint: String = "",
    val appVersion: String = "1.0",
    val osApi: Long = 0L,
    val occurredAtEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DiagnosticReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val redactionLevel: String = RedactionLevel.METADATA_ONLY.name,
    val bundleJson: String = "",
    val aiReviewText: String = "",
    val eventCount: Long = 0L,
    val generatedAtEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
