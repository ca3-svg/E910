package com.example.data

import android.util.Log
import com.example.data.providers.DiagnosticAiReviewProvider
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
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

/**
 * Dedicated engineering-only AI reviewer for developer diagnostic bundles.
 * Strictly isolated from PersonalHealthCoach prompts, history, and records.
 */
class DiagnosticsAiService : DiagnosticAiReviewProvider {

    private val diagnosticsSystemInstruction = content {
        text(
            """
            You are a senior Android BLE & data-pipeline engineer reviewing a redacted developer diagnostic bundle for an unverified wearable integration (E910 smartband — all GATT and ECG capabilities are TO BE DISCOVERED, NOT CONFIRMED).
            STRICT BOUNDARIES:
            - Provide engineering, protocol-discovery, BLE GATT status, sync-reliability, and data-mapping feedback ONLY.
            - NEVER provide medical advice, health interpretations, diagnoses, or coaching tips, even if the user opted in to include sample health readings for mapping verification.
            - Treat all unconfirmed E910 capabilities strictly as "to be discovered". Never claim Veepoo compatibility unless directly proven by the attached GATT evidence.
            - Focus your review on:
              1. What the attached GATT / sync evidence actually proves vs. what remains unknown.
              2. Probable root causes for any error codes, GATT statuses, timeouts, MTU issues, or parser/mapping failures.
              3. Concrete, read-only next diagnostic tests to run safely on the phone.
              4. Suggested Kotlin parser / schema / adapter adjustments.
            - Keep the response crisp, structured, and easy to act on. Do NOT invent missing UUIDs, bytes, or readings.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = diagnosticsSystemInstruction
        )

    private val primaryModel by lazy {
        createModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || Regex("\\b(?:400|401|403)\\b").containsMatchIn(msg)) return false
            return Regex("\\b(?:429|503|504)\\b").containsMatchIn(msg) ||
                listOf("unavailable", "overloaded", "resource_exhausted", "quota", "rate limit", "deadline exceeded")
                    .any { it in msg }
        }
        return false
    }

    override suspend fun reviewDiagnosticBundle(
        bundleJson: String,
        redactionLevelLabel: String,
        focusQuestion: String
    ): Result<String> {
        val prompt = buildString {
            appendLine("## Engineering Diagnostic Review Request")
            appendLine("Redaction tier chosen by owner: $redactionLevelLabel")
            if (focusQuestion.isNotBlank()) {
                appendLine("Developer focus: ${focusQuestion.trim()}")
            }
            appendLine()
            appendLine("## Diagnostic Bundle JSON")
            appendLine(bundleJson.take(18000))
            appendLine()
            appendLine("Respond with engineering analysis only: (1) Verified Evidence vs. To Be Discovered, (2) Findings & Likely Causes, (3) Safe Read-Only Next Steps.")
        }

        return try {
            val text = try {
                withTimeout(PRIMARY_TIMEOUT_MS) { generate(primaryModel, prompt) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary diagnostics model timed out; trying fallback", e)
                withTimeout(FALLBACK_TIMEOUT_MS) { generate(fallbackModel, prompt) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientFailure(e)) throw e
                Log.w(TAG, "Primary diagnostics model transient failure; trying fallback", e)
                withTimeout(FALLBACK_TIMEOUT_MS) { generate(fallbackModel, prompt) }
            }
            if (text.isBlank()) {
                Result.failure(IllegalStateException("Diagnostic AI returned an empty review."))
            } else {
                Result.success(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Diagnostic AI review failed", e)
            Result.failure(e)
        }
    }

    private suspend fun generate(model: GenerativeModel, prompt: String): String {
        val sb = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) sb.append(delta)
        }
        return sb.toString().trim()
    }

    private companion object {
        const val TAG = "DiagnosticsAI"
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 35_000L
    }
}
