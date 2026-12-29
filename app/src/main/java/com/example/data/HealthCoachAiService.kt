package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class GeneratedVisitPrep(
    val title: String,
    val summary: String,
    val limitations: String,
    val questions: List<String>
)

class HealthCoachAiService {

    private val coachSystemInstruction = content {
        text(
            """
            You are a calm, practical, evidence-first personal health coach supporting a single 55-year-old user managing weight, fitness, energy, mood, pain, perceived inflammation, and possible food/environment reactions.
            STRICT SAFETY & PROVENANCE RULES:
            - Never diagnose medical conditions, prescribe treatments, or recommend changing/stopping medications.
            - Always distinguish between: Raw Signals, Device-Processed Estimates (e.g., Dexcom G7 CSV, Vitafit scale), User Observations (self-reports), and Clinical Records (labs, blood tests, doctor notes).
            - Never imply causation from correlation. Frame patterns cautiously as "possible associations worth watching or discussing with your clinician."
            - Clearly call out missing data, small sample sizes, timezone/unit ambiguities, and unvalidated sources.
            - Note explicitly that the E910 smartband integration is UNVERIFIED AND OFF; do not cite or invent E910 readings.
            - If the user's records are empty, say so plainly and suggest gentle, practical next steps for logging or preparing clinician questions. Never invent readings.
            - Keep answers well-structured, concise, respectful, and easy to scan.
            """.trimIndent()
        )
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = coachSystemInstruction
        )

    private val visitPrepSchema = Schema.obj(
        mapOf(
            "title" to Schema.string("Short appointment prep title, max 80 characters."),
            "summary" to Schema.string("Concise plain-language summary of logged observations, distinguishing source types and avoiding diagnosis or causal claims."),
            "limitations" to Schema.string("Explicit statement of data gaps, unvalidated sources, small sample sizes, timezone/unit caveats, and that E910 is unverified and excluded."),
            "questions" to Schema.array(
                Schema.string("A concrete, practical question the user can ask their clinician."),
                description = "3 to 7 prioritized questions for the clinician visit."
            )
        )
    )

    private fun createVisitPrepModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = visitPrepSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = coachSystemInstruction
        )

    private val primaryChatModel by lazy {
        createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackChatModel by lazy {
        createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val primaryPrepModel by lazy {
        createVisitPrepModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackPrepModel by lazy {
        createVisitPrepModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; trying fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; trying fallback", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamCoachReply(
        userPrompt: String,
        records: List<HealthRecord>,
        recentMessages: List<CoachMessage>,
        onChunk: (String) -> Unit
    ): String {
        val contextSummary = buildRecordsContext(records)
        val conversationContext = recentMessages.takeLast(6).joinToString("\n") {
            val speaker = if (it.roleEnum == MessageRole.USER) "User" else "Coach"
            "$speaker: ${it.text.take(500)}"
        }

        val fullPrompt = buildString {
            appendLine("## User's Actual Stored Records (newest first, up to 40)")
            appendLine(contextSummary)
            if (conversationContext.isNotBlank()) {
                appendLine()
                appendLine("## Recent Conversation Context")
                appendLine(conversationContext)
            }
            appendLine()
            appendLine("## Current User Question")
            appendLine(userPrompt.trim())
        }

        return runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(fullPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString().trim()
        }
    }

    suspend fun generateVisitPrep(
        focusNote: String,
        timeWindow: String,
        records: List<HealthRecord>
    ): GeneratedVisitPrep {
        val contextSummary = buildRecordsContext(records)
        val prompt = buildString {
            appendLine("Prepare a structured clinician appointment brief for time window: $timeWindow.")
            if (focusNote.isNotBlank()) {
                appendLine("User's appointment focus: ${focusNote.trim()}")
            }
            appendLine()
            appendLine("## Actual Stored Health Records")
            appendLine(contextSummary)
            appendLine()
            appendLine("Summarize only facts present above. Highlight provenance types, missing context, and uncertainties. Generate 3 to 6 practical clinician questions.")
        }

        val jsonText = runWithFallback(primaryPrepModel, fallbackPrepModel) { model ->
            val builder = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    builder.append(delta)
                }
            }
            builder.toString().trim()
        }

        require(jsonText.isNotBlank()) { "Model returned an empty visit prep response." }
        val obj = JSONObject(jsonText)
        val title = obj.optString("title", "Clinician Visit Prep ($timeWindow)").take(140)
        val summary = obj.optString("summary", "").take(6000)
        val limitations = obj.optString(
            "limitations",
            "E910 band integration is unverified and excluded. Confirm all readings with your clinician."
        ).take(2000)
        val questionsArray = obj.optJSONArray("questions")
        val questions = buildList {
            if (questionsArray != null) {
                for (i in 0 until questionsArray.length()) {
                    val q = questionsArray.optString(i).trim()
                    if (q.isNotEmpty()) add(q)
                }
            }
        }
        require(summary.isNotBlank()) { "Generated summary was blank. Please retry." }
        return GeneratedVisitPrep(
            title = title,
            summary = summary,
            limitations = limitations,
            questions = questions
        )
    }

    private fun buildRecordsContext(records: List<HealthRecord>): String {
        if (records.isEmpty()) {
            return "NO records are stored yet. Do NOT fabricate or assume any measurements."
        }
        val slice = records.take(40)
        val lines = slice.map { r ->
            val valueStr = when {
                r.numericValue != null -> "${r.numericValue} ${r.unit}".trim()
                !r.textValue.isNullOrBlank() -> "${r.textValue} ${r.unit}".trim()
                else -> "note only"
            }
            val dateStr = HealthRepository.formatEpoch(r.recordedAtEpochMs)
            val flag = if (r.unvalidated) " [UNVALIDATED]" else ""
            val notePart = r.notes?.take(120)?.let { " | note: $it" } ?: ""
            "- [$dateStr ${r.timezoneOffset}] ${r.categoryEnum.label}: $valueStr | Source: ${r.sourceName} (${r.sourceTypeEnum.label})$flag$notePart"
        }
        val header = "Showing ${slice.size} of ${records.size} total stored record(s)."
        return "$header\n${lines.joinToString("\n")}"
    }

    private companion object {
        const val TAG = "HealthCoachAI"
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 35_000L
        val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
        val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
        val TRANSIENT_PHRASES = listOf(
            "unavailable", "overloaded", "high demand",
            "resource exhausted", "resource_exhausted",
            "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }
}
