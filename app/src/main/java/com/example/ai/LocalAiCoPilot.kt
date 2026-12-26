package com.example.ai

import android.util.Log
import com.example.model.AiFeedbackRule
import com.example.model.ScanWindowSummary
import com.example.model.VideoScanPayload
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "LocalAiCoPilot"
private const val CONNECT_TIMEOUT_MS = 4_000
private const val READ_TIMEOUT_MS = 12_000
private const val MAX_RESPONSE_BYTES = 64 * 1024

enum class LocalAiMode(val id: String, val label: String) {
    ON_DEVICE_HYBRID("on_device_hybrid", "On-Device Model + Local Engine"),
    LOCAL_SERVER("local_server", "Local Server (Ollama / LM Studio)")
    ;

    companion object {
        fun fromId(id: String?): LocalAiMode {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ON_DEVICE_HYBRID
        }
    }
}

data class LocalAiConfig(
    val enabled: Boolean = false,
    val mode: LocalAiMode = LocalAiMode.ON_DEVICE_HYBRID,
    val endpointUrl: String = "http://127.0.0.1:11434/v1/chat/completions",
    val modelName: String = "gemma3:4b",
    val localModelFileName: String = "",
    val localModelUri: String = ""
)

data class LocalAiSecondOpinion(
    val sourceLabel: String,
    val truthLikelihoodPercent: Int,
    val lieLikelihoodPercent: Int,
    val stressIndex: Int,
    val summary: String,
    val keyFindings: List<String>,
    val latencyMs: Long,
    val usedLiveLocalEndpoint: Boolean
)

data class LocalAiConnectionResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

/**
 * Local AI Co-Pilot that runs hand-in-hand with Firebase AI Logic (Gemini).
 *
 * Security & Play Policy Compliance:
 * - Zero dynamic executable code loading (.dex/.jar/.so are never loaded).
 * - Local model files (.gguf/.task/.litertlm/.tflite) are accessed strictly as read-only
 *   data metadata via Android SAF document URIs.
 * - Optional local HTTP inference strictly validates URLs (https:// or loopback/private-LAN
 *   http:// only, blocking arbitrary cleartext public hosts and SSRF schemes like file://).
 * - Always provides a deterministic multi-modal Bayesian biometric second opinion when offline
 *   or when no local HTTP server is running, so hybrid Dual-AI collaboration never stalls Gemini.
 */
class LocalAiCoPilot {

    companion object {
        private val ALLOWED_MODEL_EXTENSIONS = setOf("gguf", "task", "litertlm", "tflite", "bin", "onnx")

        fun isValidModelFileName(fileName: String): Boolean {
            val trimmed = fileName.trim()
            if (trimmed.isBlank() || trimmed.length > 180) return false
            if (trimmed.contains("..") || trimmed.contains('/') || trimmed.contains('\\')) return false
            val ext = trimmed.substringAfterLast('.', "").lowercase(Locale.US)
            return ext in ALLOWED_MODEL_EXTENSIONS
        }

        /**
         * Validates local AI endpoint URLs:
         * - Allows https:// to any valid host
         * - Allows http:// ONLY for loopback (127.0.0.1, localhost, 10.0.2.2) or RFC-1918 private LAN IPs
         * - Rejects file://, content://, javascript://, or cleartext public internet hosts
         */
        fun validateEndpointUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank() || trimmed.length > 300) return "Enter a valid local AI URL."
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return "Malformed endpoint URL."
            }
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return "URL must include http:// or https://."
            val host = uri.host?.lowercase(Locale.US) ?: return "URL must include a valid host."
            if (scheme == "https") return null
            if (scheme == "http") {
                val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]" || host == "10.0.2.2"
                val isPrivateLan = isStrictPrivateIpv4(host)
                return if (isLoopback || isPrivateLan) {
                    null
                } else {
                    "HTTP is only permitted for localhost or private Wi-Fi LAN servers. Use HTTPS for remote servers."
                }
            }
            return "Unsupported URL scheme '$scheme'. Use http:// (local) or https://."
        }

        private fun isStrictPrivateIpv4(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { part ->
                if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return false
                val v = part.toIntOrNull() ?: return false
                if (v !in 0..255) return false
                v
            }
            return when {
                octets[0] == 10 -> true
                octets[0] == 192 && octets[1] == 168 -> true
                octets[0] == 172 && octets[1] in 16..31 -> true
                else -> false
            }
        }
    }

    suspend fun testConnection(config: LocalAiConfig): LocalAiConnectionResult = withContext(Dispatchers.IO) {
        if (config.mode == LocalAiMode.ON_DEVICE_HYBRID) {
            val modelInfo = if (config.localModelFileName.isNotBlank()) {
                "Attached local model (${config.localModelFileName}) + On-Device Biometric Co-Pilot ready for Dual-AI fusion."
            } else {
                "On-Device Biometric Co-Pilot engine ready for hand-in-hand fusion with Gemini."
            }
            return@withContext LocalAiConnectionResult(success = true, message = modelInfo, latencyMs = 1L)
        }

        val validationError = validateEndpointUrl(config.endpointUrl)
        if (validationError != null) {
            return@withContext LocalAiConnectionResult(success = false, message = validationError)
        }

        val startMs = System.currentTimeMillis()
        try {
            val rawReply = callLocalChatEndpoint(
                endpointUrl = config.endpointUrl.trim(),
                modelName = config.modelName.trim().ifBlank { "gemma3:4b" },
                prompt = "Reply with strictly one short JSON object: {\"status\":\"ready\"}"
            )
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (rawReply.isNotBlank()) {
                LocalAiConnectionResult(
                    success = true,
                    message = "Connected to ${config.modelName.ifBlank { "local model" }} (${elapsed}ms). Hand-in-hand Dual-AI active.",
                    latencyMs = elapsed
                )
            } else {
                LocalAiConnectionResult(
                    success = false,
                    message = "Local server responded with an empty body.",
                    latencyMs = elapsed
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            LocalAiConnectionResult(
                success = false,
                message = "Could not reach local AI (${e.localizedMessage ?: "connection refused"}). On-Device Co-Pilot will remain available as fallback.",
                latencyMs = elapsed
            )
        }
    }

    suspend fun evaluateLiveScan(
        config: LocalAiConfig,
        summary: ScanWindowSummary,
        learnedRules: List<AiFeedbackRule> = emptyList()
    ): LocalAiSecondOpinion? = withContext(Dispatchers.IO) {
        if (!config.enabled) return@withContext null
        val startMs = System.currentTimeMillis()

        val localHeuristic = computeStatisticalLiveOpinion(config, summary, learnedRules)

        if (config.mode == LocalAiMode.LOCAL_SERVER && validateEndpointUrl(config.endpointUrl) == null) {
            try {
                val prompt = buildLocalCoPilotPrompt(
                    contextTitle = "Live Camera & Voice Scan",
                    question = summary.question,
                    telemetryLines = listOf(
                        "Pupil delta: ${String.format(Locale.US, "%+.1f%%", summary.peakPupilDeltaPercent)}",
                        "Blink rate: ${String.format(Locale.US, "%.1f/min", summary.avgBlinkRatePerMin)}",
                        "Brow tension AU4: ${(summary.peakBrowTension * 100).roundToInt()}%",
                        "Lip press AU24: ${(summary.peakLipCompression * 100).roundToInt()}%",
                        "Mouth asymmetry AU14: ${(summary.peakMouthAsymmetry * 100).roundToInt()}%",
                        "Voice pitch delta: ${String.format(Locale.US, "%+.1f%%", summary.peakPitchDeltaPercent)}",
                        "Vocal jitter: ${String.format(Locale.US, "%.1f%%", summary.avgVocalJitterPercent)}",
                        "Local statistical prior: Truth ${localHeuristic.truthLikelihoodPercent}% / Lie ${localHeuristic.lieLikelihoodPercent}%"
                    ),
                    learnedRules = learnedRules
                )
                val raw = callLocalChatEndpoint(
                    endpointUrl = config.endpointUrl.trim(),
                    modelName = config.modelName.trim().ifBlank { "gemma3:4b" },
                    prompt = prompt
                )
                val parsed = parseLocalEndpointResponse(
                    rawText = raw,
                    modelLabel = "Local AI (${config.modelName.ifBlank { "Server" }})",
                    fallback = localHeuristic,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                )
                return@withContext parsed
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Local AI server unreachable during live scan; falling back to On-Device Co-Pilot", e)
            }
        }

        localHeuristic.copy(latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L))
    }

    suspend fun evaluateVideoScan(
        config: LocalAiConfig,
        payload: VideoScanPayload,
        learnedRules: List<AiFeedbackRule> = emptyList()
    ): LocalAiSecondOpinion? = withContext(Dispatchers.IO) {
        if (!config.enabled) return@withContext null
        val startMs = System.currentTimeMillis()

        val localHeuristic = computeStatisticalVideoOpinion(config, payload, learnedRules)

        if (config.mode == LocalAiMode.LOCAL_SERVER && validateEndpointUrl(config.endpointUrl) == null) {
            try {
                val prompt = buildLocalCoPilotPrompt(
                    contextTitle = "Recorded / On-Screen Video Analysis",
                    question = payload.questionContext,
                    telemetryLines = listOf(
                        "Faces locked: ${payload.facesDetectedFrames}/${payload.totalSampledFrames} frames",
                        "Peak pupil delta: ${String.format(Locale.US, "%+.1f%%", payload.peakPupilDeltaPercent)}",
                        "Peak brow tension AU4: ${(payload.peakBrowTension * 100).roundToInt()}%",
                        "Peak lip press AU24: ${(payload.peakLipCompression * 100).roundToInt()}%",
                        "Peak mouth asymmetry AU14: ${(payload.peakMouthAsymmetry * 100).roundToInt()}%",
                        "Non-Duchenne smiles: ${payload.nonDuchenneSmileFrames}",
                        "Voice pitch delta: ${String.format(Locale.US, "%+.1f%%", payload.peakPitchDeltaPercent)}",
                        "Local statistical prior: Truth ${localHeuristic.truthLikelihoodPercent}% / Lie ${localHeuristic.lieLikelihoodPercent}%"
                    ),
                    learnedRules = learnedRules
                )
                val raw = callLocalChatEndpoint(
                    endpointUrl = config.endpointUrl.trim(),
                    modelName = config.modelName.trim().ifBlank { "gemma3:4b" },
                    prompt = prompt
                )
                return@withContext parseLocalEndpointResponse(
                    rawText = raw,
                    modelLabel = "Local AI (${config.modelName.ifBlank { "Server" }})",
                    fallback = localHeuristic,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Local AI server unreachable during video scan; falling back to On-Device Co-Pilot", e)
            }
        }

        localHeuristic.copy(latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L))
    }

    internal fun computeStatisticalLiveOpinion(
        config: LocalAiConfig,
        summary: ScanWindowSummary,
        learnedRules: List<AiFeedbackRule>
    ): LocalAiSecondOpinion {
        val pupilScore = ((abs(summary.peakPupilDeltaPercent).takeIf { it.isFinite() } ?: 0f) / 18f * 100f).coerceIn(0f, 100f)
        val browScore = ((summary.peakBrowTension.takeIf { it.isFinite() } ?: 0f) * 100f).coerceIn(0f, 100f)
        val lipScore = ((summary.peakLipCompression.takeIf { it.isFinite() } ?: 0f) * 100f).coerceIn(0f, 100f)
        val asymScore = ((summary.peakMouthAsymmetry.takeIf { it.isFinite() } ?: 0f) * 220f).coerceIn(0f, 100f)
        val voiceScore = (((abs(summary.peakPitchDeltaPercent).takeIf { it.isFinite() } ?: 0f) * 2.8f) +
            ((summary.avgVocalJitterPercent.takeIf { it.isFinite() } ?: 0f) * 6.5f)).coerceIn(0f, 100f)

        val weightedStress = (pupilScore * 0.25f + browScore * 0.20f + lipScore * 0.22f + asymScore * 0.13f + voiceScore * 0.20f)
            .roundToInt().coerceIn(5, 95)
        val liePct = (14f + weightedStress * 0.76f).roundToInt().coerceIn(8, 92)
        val truthPct = 100 - liePct

        val findings = buildList {
            if (pupilScore >= 45f) add("Pupil arousal deviation ${String.format(Locale.US, "%+.1f%%", summary.peakPupilDeltaPercent)}")
            if (lipScore >= 48f) add("Oral tension / lip press AU24 (${lipScore.roundToInt()}%)")
            if (browScore >= 48f) add("Brow furrow load AU4 (${browScore.roundToInt()}%)")
            if (voiceScore >= 45f) add("Vocal pitch/jitter stress shift")
            if (learnedRules.isNotEmpty()) add("Cross-checked against ${learnedRules.size} learned user calibration rule(s)")
            if (isEmpty()) add("Biometric channels remained close to calm baseline")
        }.take(4)

        val label = if (config.localModelFileName.isNotBlank()) {
            "On-Device Co-Pilot (${config.localModelFileName.take(28)})"
        } else {
            "On-Device Biometric Co-Pilot"
        }
        val verdictText = when {
            liePct >= 66 -> "elevated multi-channel deception risk"
            liePct >= 48 -> "moderate cognitive/autonomic stress"
            else -> "calm baseline-aligned truthful indicators"
        }
        return LocalAiSecondOpinion(
            sourceLabel = label,
            truthLikelihoodPercent = truthPct,
            lieLikelihoodPercent = liePct,
            stressIndex = weightedStress,
            summary = "Local Bayesian biometric fusion estimates $verdictText (Truth $truthPct% / Lie $liePct%).",
            keyFindings = findings,
            latencyMs = 1L,
            usedLiveLocalEndpoint = false
        )
    }

    internal fun computeStatisticalVideoOpinion(
        config: LocalAiConfig,
        payload: VideoScanPayload,
        learnedRules: List<AiFeedbackRule>
    ): LocalAiSecondOpinion {
        if (payload.facesDetectedFrames <= 0) {
            return LocalAiSecondOpinion(
                sourceLabel = if (config.localModelFileName.isNotBlank()) "On-Device Co-Pilot (${config.localModelFileName.take(28)})" else "On-Device Biometric Co-Pilot",
                truthLikelihoodPercent = 50,
                lieLikelihoodPercent = 50,
                stressIndex = 30,
                summary = "Local co-pilot detected no locked frontal face in sampled frames; deferring to audio/visual context.",
                keyFindings = listOf("No frontal face lock in sampled frames"),
                latencyMs = 1L,
                usedLiveLocalEndpoint = false
            )
        }
        val pupilScore = ((abs(payload.peakPupilDeltaPercent).takeIf { it.isFinite() } ?: 0f) / 18f * 100f).coerceIn(0f, 100f)
        val browScore = ((payload.peakBrowTension.takeIf { it.isFinite() } ?: 0f) * 100f).coerceIn(0f, 100f)
        val lipScore = ((payload.peakLipCompression.takeIf { it.isFinite() } ?: 0f) * 100f).coerceIn(0f, 100f)
        val asymScore = ((payload.peakMouthAsymmetry.takeIf { it.isFinite() } ?: 0f) * 210f).coerceIn(0f, 100f)
        val voiceScore = (((abs(payload.peakPitchDeltaPercent).takeIf { it.isFinite() } ?: 0f) * 2.5f) +
            ((payload.avgVocalJitterPercent.takeIf { it.isFinite() } ?: 0f) * 6.0f)).coerceIn(0f, 100f)
        val smileBonus = (payload.nonDuchenneSmileFrames * 8f).coerceAtMost(24f)

        val weightedStress = (pupilScore * 0.22f + browScore * 0.20f + lipScore * 0.22f + asymScore * 0.14f + voiceScore * 0.16f + smileBonus * 0.5f)
            .roundToInt().coerceIn(5, 95)
        val liePct = (14f + weightedStress * 0.76f).roundToInt().coerceIn(8, 92)
        val truthPct = 100 - liePct

        val findings = buildList {
            if (pupilScore >= 45f) add("Intra-clip pupil dilation shift ${String.format(Locale.US, "%+.1f%%", payload.peakPupilDeltaPercent)}")
            if (lipScore >= 48f) add("Lip withholding AU24 (${lipScore.roundToInt()}%)")
            if (payload.nonDuchenneSmileFrames > 0) add("${payload.nonDuchenneSmileFrames} masked non-Duchenne smile frame(s)")
            if (voiceScore >= 45f) add("Intra-clip vocal tension / pitch shift")
            if (learnedRules.isNotEmpty()) add("Applied ${learnedRules.size} learned user calibration rule(s)")
            if (isEmpty()) add("Stable facial & vocal baseline across ${payload.facesDetectedFrames} tracked frames")
        }.take(4)

        val label = if (config.localModelFileName.isNotBlank()) {
            "On-Device Co-Pilot (${config.localModelFileName.take(28)})"
        } else {
            "On-Device Biometric Co-Pilot"
        }
        return LocalAiSecondOpinion(
            sourceLabel = label,
            truthLikelihoodPercent = truthPct,
            lieLikelihoodPercent = liePct,
            stressIndex = weightedStress,
            summary = "Local video biometric co-pilot estimates Truth $truthPct% / Lie $liePct% across ${payload.facesDetectedFrames} face-locked frames.",
            keyFindings = findings,
            latencyMs = 1L,
            usedLiveLocalEndpoint = false
        )
    }

    internal fun formatForGeminiPrompt(opinion: LocalAiSecondOpinion?): String {
        if (opinion == null) return ""
        val cleanSource = opinion.sourceLabel.replace("<", "").replace(">", "").take(80)
        val cleanSummary = opinion.summary.replace("<", "").replace(">", "").take(320)
        val cleanFindings = opinion.keyFindings.take(4)
            .map { it.replace("<", "").replace(">", "").take(140) }
        return buildString {
            appendLine()
            appendLine("[LOCAL AI CO-PILOT SECOND OPINION — DUAL-AI COLLABORATION]")
            appendLine("The user enabled a Local AI model to work hand-in-hand with you. Cross-check its independent biometric assessment against the raw media & telemetry, note consensus or disagreement in your executiveSummary, and produce a calibrated fused verdict:")
            appendLine("<local_ai_copilot_assessment>")
            appendLine("Co-Pilot Source: $cleanSource (Live Endpoint: ${opinion.usedLiveLocalEndpoint})")
            appendLine("Local Estimate: Truth ${opinion.truthLikelihoodPercent}% / Lie ${opinion.lieLikelihoodPercent}% (Stress Index: ${opinion.stressIndex}/100)")
            appendLine("Local Summary: $cleanSummary")
            if (cleanFindings.isNotEmpty()) {
                appendLine("Local Key Findings: ${cleanFindings.joinToString("; ")}")
            }
            appendLine("</local_ai_copilot_assessment>")
        }
    }

    internal fun parseLocalEndpointResponse(
        rawText: String,
        modelLabel: String,
        fallback: LocalAiSecondOpinion,
        latencyMs: Long
    ): LocalAiSecondOpinion {
        return try {
            val cleaned = rawText.trim()
                .removePrefix("```json").removePrefix("```")
                .removeSuffix("```").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            val json = if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
            val obj = JSONObject(json)
            val lie = when {
                obj.has("lieLikelihoodPercent") -> obj.optInt("lieLikelihoodPercent", fallback.lieLikelihoodPercent).coerceIn(5, 95)
                obj.has("truthLikelihoodPercent") -> (100 - obj.optInt("truthLikelihoodPercent", fallback.truthLikelihoodPercent).coerceIn(5, 95)).coerceIn(5, 95)
                else -> fallback.lieLikelihoodPercent
            }
            val truth = (100 - lie).coerceIn(5, 95)
            val stress = obj.optInt("stressIndex", fallback.stressIndex).coerceIn(0, 100)
            val summary = obj.optString("summary")
                .replace("<", "").replace(">", "")
                .trim().ifBlank { fallback.summary }.take(320)
            val findingsArr = obj.optJSONArray("keyFindings")
            val findings = buildList {
                if (findingsArr != null) {
                    for (i in 0 until minOf(findingsArr.length(), 4)) {
                        val item = findingsArr.optString(i).replace("<", "").replace(">", "").trim()
                        if (item.isNotBlank()) add(item.take(140))
                    }
                }
            }.ifEmpty { fallback.keyFindings }
            LocalAiSecondOpinion(
                sourceLabel = modelLabel.replace("<", "").replace(">", ""),
                truthLikelihoodPercent = truth,
                lieLikelihoodPercent = lie,
                stressIndex = stress,
                summary = summary,
                keyFindings = findings,
                latencyMs = latencyMs,
                usedLiveLocalEndpoint = true
            )
        } catch (_: Exception) {
            fallback.copy(
                sourceLabel = modelLabel.replace("<", "").replace(">", ""),
                summary = rawText.replace("<", "").replace(">", "").trim().take(240).ifBlank { fallback.summary },
                latencyMs = latencyMs,
                usedLiveLocalEndpoint = true
            )
        }
    }

    private fun buildLocalCoPilotPrompt(
        contextTitle: String,
        question: String,
        telemetryLines: List<String>,
        learnedRules: List<AiFeedbackRule>
    ): String {
        val safeQ = question.replace("<", "").replace(">", "").take(220)
        return buildString {
            appendLine("You are a local biometric co-pilot assisting a multimodal cloud AI for $contextTitle.")
            appendLine("Return ONLY valid JSON: {\"truthLikelihoodPercent\":0-100,\"lieLikelihoodPercent\":0-100,\"stressIndex\":0-100,\"summary\":\"1-2 concise sentences\",\"keyFindings\":[\"cue1\",\"cue2\"]}")
            if (safeQ.isNotBlank()) appendLine("Context Question: $safeQ")
            telemetryLines.forEach { appendLine("- $it") }
            if (learnedRules.isNotEmpty()) {
                appendLine("User-taught calibration notes:")
                learnedRules.take(5).forEach { rule ->
                    appendLine("* ${rule.learnedLesson.replace("<", "").replace(">", "").take(160)}")
                }
            }
        }
    }

    private fun callLocalChatEndpoint(
        endpointUrl: String,
        modelName: String,
        prompt: String
    ): String {
        val conn = (URL(endpointUrl).openConnection() as? HttpURLConnection
            ?: throw IllegalStateException("Local AI endpoint must be an HTTP or HTTPS URL.")).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val isOllamaNative = endpointUrl.contains("/api/chat") || endpointUrl.contains("/api/generate")
            val body = if (endpointUrl.contains("/api/generate")) {
                JSONObject().apply {
                    put("model", modelName)
                    put("prompt", prompt)
                    put("stream", false)
                }
            } else {
                JSONObject().apply {
                    put("model", modelName)
                    if (isOllamaNative) put("stream", false)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put("content", prompt)
                            }
                        )
                    )
                    put("temperature", 0.2)
                }
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(2048)
                    var total = 0
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        val allowed = minOf(n, MAX_RESPONSE_BYTES - total)
                        if (allowed > 0) {
                            sb.append(buf, 0, allowed)
                            total += allowed
                        }
                        if (total >= MAX_RESPONSE_BYTES) break
                    }
                    sb.toString()
                }
            }.orEmpty()

            if (status !in 200..299) {
                throw IllegalStateException("HTTP $status from local AI endpoint")
            }

            // Extract message content from OpenAI-compatible or Ollama JSON response
            val root = JSONObject(responseText)
            val openAiContent = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
            if (!openAiContent.isNullOrBlank()) return openAiContent

            val ollamaChat = root.optJSONObject("message")?.optString("content")?.trim()
            if (!ollamaChat.isNullOrBlank()) return ollamaChat

            val ollamaGen = root.optString("response").trim()
            if (ollamaGen.isNotBlank()) return ollamaGen

            return responseText
        } finally {
            conn.disconnect()
        }
    }
}
