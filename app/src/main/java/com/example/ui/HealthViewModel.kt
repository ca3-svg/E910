package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.DexcomCsvParser
import com.example.core.DexcomParseResult
import com.example.core.userFriendlyFirestoreError
import com.example.data.CoachMessage
import com.example.data.DueDiligenceQuestion
import com.example.data.DueDiligenceState
import com.example.data.DueDiligenceStatus
import com.example.data.HealthCategory
import com.example.data.HealthCoachAiService
import com.example.data.HealthRecord
import com.example.data.HealthRepository
import com.example.data.ImportBatch
import com.example.data.MessageRole
import com.example.data.SourceType
import com.example.data.VisitPrep
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

sealed interface CoachStreamingState {
    data object Idle : CoachStreamingState
    data object Thinking : CoachStreamingState
    data class Streaming(val partialText: String) : CoachStreamingState
    data class Error(val message: String) : CoachStreamingState
}

sealed interface VisitPrepGenState {
    data object Idle : VisitPrepGenState
    data object Generating : VisitPrepGenState
    data class Error(val message: String) : VisitPrepGenState
}

class HealthViewModel(
    private val repository: HealthRepository,
    private val aiService: HealthCoachAiService,
    val currentUserId: String
) : ViewModel() {

    private fun <T> Flow<List<T>>.asDataStateFlow(label: String): StateFlow<DataUiState<List<T>>> =
        this.map<List<T>, DataUiState<List<T>>> { DataUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing $label", rootError)
                emit(DataUiState.Error(userFriendlyFirestoreError(rootError, "Failed to load $label.")))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DataUiState.Loading
            )

    val healthRecords: StateFlow<DataUiState<List<HealthRecord>>> =
        repository.observeHealthRecords(currentUserId).asDataStateFlow("health records")

    val importBatches: StateFlow<DataUiState<List<ImportBatch>>> =
        repository.observeImportBatches(currentUserId).asDataStateFlow("import batches")

    val dueDiligence: StateFlow<DataUiState<List<DueDiligenceState>>> =
        repository.observeDueDiligence(currentUserId).asDataStateFlow("due-diligence items")

    val visitPreps: StateFlow<DataUiState<List<VisitPrep>>> =
        repository.observeVisitPreps(currentUserId).asDataStateFlow("visit prep briefs")

    val coachMessages: StateFlow<DataUiState<List<CoachMessage>>> =
        repository.observeCoachMessages(currentUserId).asDataStateFlow("coach messages")

    private val _coachStreaming = MutableStateFlow<CoachStreamingState>(CoachStreamingState.Idle)
    val coachStreaming: StateFlow<CoachStreamingState> = _coachStreaming.asStateFlow()

    private val _prepGenState = MutableStateFlow<VisitPrepGenState>(VisitPrepGenState.Idle)
    val prepGenState: StateFlow<VisitPrepGenState> = _prepGenState.asStateFlow()

    private val _pendingCsvPreview = MutableStateFlow<DexcomParseResult?>(null)
    val pendingCsvPreview: StateFlow<DexcomParseResult?> = _pendingCsvPreview.asStateFlow()

    private val _isImportingCsv = MutableStateFlow(false)
    val isImportingCsv: StateFlow<Boolean> = _isImportingCsv.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun addRecord(
        category: HealthCategory,
        sourceType: SourceType,
        sourceName: String,
        title: String,
        numericValue: Double?,
        textValue: String?,
        unit: String,
        recordedAtEpochMs: Long,
        notes: String?,
        qualityNote: String?,
        unvalidated: Boolean
    ) {
        viewModelScope.launch {
            val result = repository.addHealthRecord(
                userId = currentUserId,
                category = category,
                sourceType = sourceType,
                sourceName = sourceName,
                title = title,
                numericValue = numericValue,
                textValue = textValue,
                unit = unit,
                recordedAtEpochMs = recordedAtEpochMs,
                timezoneOffset = HealthRepository.currentTimezoneOffset(),
                notes = notes,
                qualityNote = qualityNote,
                unvalidated = unvalidated
            )
            _snackbarMessage.value = if (result.isSuccess) {
                "Saved ${category.label} entry"
            } else {
                userFriendlyFirestoreError(result.exceptionOrNull() ?: Exception(), "Failed to save entry.")
            }
        }
    }

    fun deleteRecord(recordId: String) {
        viewModelScope.launch {
            val result = repository.deleteHealthRecord(currentUserId, recordId)
            if (result.isFailure) {
                _snackbarMessage.value = userFriendlyFirestoreError(
                    result.exceptionOrNull() ?: Exception(),
                    "Could not delete record."
                )
            }
        }
    }

    fun parseDexcomCsv(fileName: String, content: String) {
        val tzOffset = HealthRepository.currentTimezoneOffset()
        val parsed = DexcomCsvParser.parse(fileName, content, tzOffset)
        _pendingCsvPreview.value = parsed
    }

    fun dismissCsvPreview() {
        _pendingCsvPreview.value = null
    }

    fun confirmCsvImport() {
        val preview = _pendingCsvPreview.value ?: return
        if (preview.readings.isEmpty() || _isImportingCsv.value) return
        viewModelScope.launch {
            _isImportingCsv.value = true
            val result = repository.importDexcomBatch(
                userId = currentUserId,
                fileName = preview.fileName,
                unit = preview.unit,
                timezoneNote = preview.timezoneNote,
                dateRangeLabel = preview.dateRangeLabel,
                readings = preview.readings
            )
            _isImportingCsv.value = false
            if (result.isSuccess) {
                _pendingCsvPreview.value = null
                _snackbarMessage.value = "Imported ${result.getOrDefault(0)} Dexcom G7 readings."
            } else {
                _snackbarMessage.value = userFriendlyFirestoreError(
                    result.exceptionOrNull() ?: Exception(),
                    "Failed to import CSV batch."
                )
            }
        }
    }

    fun updateDueDiligence(
        question: DueDiligenceQuestion,
        status: DueDiligenceStatus,
        answerNote: String,
        evidenceRef: String
    ) {
        val existingList = (dueDiligence.value as? DataUiState.Success)?.data.orEmpty()
        val existsInCloud = existingList.any { it.itemNumber.toInt() == question.number }
        viewModelScope.launch {
            val result = repository.upsertDueDiligenceItem(
                userId = currentUserId,
                question = question,
                status = status,
                answerNote = answerNote,
                evidenceRef = evidenceRef,
                existsInCloud = existsInCloud
            )
            _snackbarMessage.value = if (result.isSuccess) {
                "Updated checklist item #${question.number}"
            } else {
                userFriendlyFirestoreError(
                    result.exceptionOrNull() ?: Exception(),
                    "Could not save due-diligence status."
                )
            }
        }
    }

    fun sendCoachMessage(promptText: String) {
        val clean = promptText.trim()
        if (clean.isEmpty() || _coachStreaming.value is CoachStreamingState.Thinking || _coachStreaming.value is CoachStreamingState.Streaming) return

        val records = (healthRecords.value as? DataUiState.Success)?.data.orEmpty()
        val history = (coachMessages.value as? DataUiState.Success)?.data.orEmpty()
        val evidenceNote = if (records.isEmpty()) {
            "No stored health records yet — general guidance only"
        } else {
            "Context: ${minOf(records.size, 40)} of ${records.size} stored records (E910 excluded)"
        }

        viewModelScope.launch {
            _coachStreaming.value = CoachStreamingState.Thinking
            val userSave = repository.appendCoachMessage(currentUserId, MessageRole.USER, clean, evidenceNote)
            if (userSave.isFailure) {
                _coachStreaming.value = CoachStreamingState.Error(
                    userFriendlyFirestoreError(userSave.exceptionOrNull() ?: Exception(), "Failed to save message.")
                )
                return@launch
            }
            try {
                val finalReply = aiService.streamCoachReply(
                    userPrompt = clean,
                    records = records,
                    recentMessages = history,
                    onChunk = { partial ->
                        _coachStreaming.value = CoachStreamingState.Streaming(partial)
                    }
                )
                if (finalReply.isBlank()) {
                    _coachStreaming.value = CoachStreamingState.Error("The AI Coach returned an empty response. Please try again.")
                    return@launch
                }
                val coachSave = repository.appendCoachMessage(
                    userId = currentUserId,
                    role = MessageRole.COACH,
                    text = finalReply,
                    evidenceNote = evidenceNote
                )
                _coachStreaming.value = if (coachSave.isSuccess) {
                    CoachStreamingState.Idle
                } else {
                    CoachStreamingState.Error(
                        userFriendlyFirestoreError(coachSave.exceptionOrNull() ?: Exception(), "Reply received but could not save to history.")
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Coach streaming timed out", e)
                _coachStreaming.value = CoachStreamingState.Error("The coach request timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Coach AI error", e)
                _coachStreaming.value = CoachStreamingState.Error(
                    e.localizedMessage ?: "Unable to reach the AI Health Coach right now."
                )
            }
        }
    }

    fun clearCoachError() {
        if (_coachStreaming.value is CoachStreamingState.Error) {
            _coachStreaming.value = CoachStreamingState.Idle
        }
    }

    fun generateVisitPrepBrief(focusNote: String, timeWindowDays: Int) {
        if (_prepGenState.value is VisitPrepGenState.Generating) return
        val allRecords = (healthRecords.value as? DataUiState.Success)?.data.orEmpty()
        val cutoffMs = System.currentTimeMillis() - (timeWindowDays.toLong() * 86_400_000L)
        val filtered = allRecords.filter { it.recordedAtEpochMs >= cutoffMs }
        val windowLabel = "Last $timeWindowDays days"

        viewModelScope.launch {
            _prepGenState.value = VisitPrepGenState.Generating
            try {
                val generated = aiService.generateVisitPrep(
                    focusNote = focusNote,
                    timeWindow = windowLabel,
                    records = filtered
                )
                val saved = repository.saveVisitPrep(
                    userId = currentUserId,
                    title = generated.title,
                    timeWindow = windowLabel,
                    summary = generated.summary,
                    limitations = generated.limitations,
                    questions = generated.questions,
                    evidenceCount = filtered.size
                )
                if (saved.isSuccess) {
                    _prepGenState.value = VisitPrepGenState.Idle
                    _snackbarMessage.value = "Saved clinician visit prep brief."
                } else {
                    _prepGenState.value = VisitPrepGenState.Error(
                        userFriendlyFirestoreError(saved.exceptionOrNull() ?: Exception(), "Failed to save visit prep brief.")
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Visit prep timed out", e)
                _prepGenState.value = VisitPrepGenState.Error("Visit prep generation timed out. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Visit prep failed", e)
                _prepGenState.value = VisitPrepGenState.Error(
                    e.localizedMessage ?: "Failed to generate clinician visit prep."
                )
            }
        }
    }

    fun deleteVisitPrep(prepId: String) {
        viewModelScope.launch {
            repository.deleteVisitPrep(currentUserId, prepId)
        }
    }

    fun clearPrepError() {
        if (_prepGenState.value is VisitPrepGenState.Error) {
            _prepGenState.value = VisitPrepGenState.Idle
        }
    }

    private companion object {
        const val TAG = "HealthViewModel"
    }
}
