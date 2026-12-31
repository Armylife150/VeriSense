package com.example.sensors

import com.example.model.EyeTelemetry
import com.example.model.FacialMicroTelemetry
import com.example.model.VoiceBreathTelemetry
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

enum class LatencyClassification(val label: String) {
    REHEARSED_FAST("Rehearsed / Instant"),
    NORMAL_BASELINE("Natural Cadence"),
    DELAYED_COGNITIVE("Cognitive Delay"),
    PROLONGED_HESITATION("Prolonged Hesitation")
}

data class ResponseLatencyEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestampLabel: String,
    val questionText: String,
    val questionTypeTag: String = "PROBE",
    val latencyMs: Long,
    val baselineLatencyMs: Long,
    val deltaMs: Long,
    val classification: LatencyClassification,
    val triggerChannel: String
)

data class ResponseLatencyState(
    val isAwaitingResponse: Boolean = false,
    val armedAtMs: Long = 0L,
    val armedQuestion: String = "",
    val armedQuestionTypeTag: String = "PROBE",
    val currentElapsedMs: Long = 0L,
    val baselineLatencyMs: Long = DEFAULT_BASELINE_LATENCY_MS,
    val lastEvent: ResponseLatencyEvent? = null,
    val events: List<ResponseLatencyEvent> = emptyList()
)

const val DEFAULT_BASELINE_LATENCY_MS = 950L
private const val MIN_DEBOUNCE_ONSET_MS = 180L
private const val MAX_LATENCY_WAIT_MS = 15_000L
private const val MAX_LATENCY_EVENTS = 16

/**
 * Dual-channel Response Latency & Cognitive Load Chronometer.
 *
 * Arms when an interviewer marks/asks a question (or advances a Playbook step) and captures
 * the exact millisecond offset until the locked subject begins answering via verified voice
 * onset or lip articulation onset, compared against their personal calm baseline latency.
 */
class ResponseLatencyChronometer {
    private val lock = Any()
    private var isArmed: Boolean = false
    private var armedAtMs: Long = 0L
    private var armedQuestion: String = ""
    private var armedQuestionTypeTag: String = "PROBE"
    private var armedTimestampLabel: String = "00:00"
    private var baselineSamplesMs = mutableListOf<Long>()
    private var baselineLatencyMs: Long = DEFAULT_BASELINE_LATENCY_MS
    private val recordedEvents = mutableListOf<ResponseLatencyEvent>()

    fun resetSession(keepLearnedBaseline: Boolean = true) = synchronized(lock) {
        isArmed = false
        armedAtMs = 0L
        armedQuestion = ""
        armedQuestionTypeTag = "PROBE"
        armedTimestampLabel = "00:00"
        recordedEvents.clear()
        if (!keepLearnedBaseline) {
            baselineSamplesMs.clear()
            baselineLatencyMs = DEFAULT_BASELINE_LATENCY_MS
        }
    }

    fun armQuestion(
        questionText: String,
        timestampLabel: String,
        questionTypeTag: String = "PROBE",
        nowMs: Long = System.currentTimeMillis()
    ): ResponseLatencyState = synchronized(lock) {
        isArmed = true
        armedAtMs = nowMs
        armedQuestion = questionText.trim().take(160)
        armedQuestionTypeTag = questionTypeTag.trim().uppercase(Locale.US).ifBlank { "PROBE" }
        armedTimestampLabel = timestampLabel.ifBlank { "00:00" }
        snapshotLocked(nowMs)
    }

    fun disarm(nowMs: Long = System.currentTimeMillis()): ResponseLatencyState = synchronized(lock) {
        isArmed = false
        armedAtMs = 0L
        snapshotLocked(nowMs)
    }

    fun onTelemetryTick(
        eye: EyeTelemetry,
        facial: FacialMicroTelemetry,
        voice: VoiceBreathTelemetry,
        bystanderAudioSuppressed: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): ResponseLatencyState = synchronized(lock) {
        if (!isArmed || armedAtMs <= 0L) {
            return snapshotLocked(nowMs)
        }
        val elapsed = (nowMs - armedAtMs).coerceAtLeast(0L)
        if (elapsed > MAX_LATENCY_WAIT_MS) {
            // Timed out with no subject response — record as prolonged hesitation / silence
            val event = buildEvent(
                latencyMs = MAX_LATENCY_WAIT_MS,
                triggerChannel = "Silence Timeout"
            )
            appendEvent(event)
            isArmed = false
            armedAtMs = 0L
            return snapshotLocked(nowMs)
        }
        if (elapsed < MIN_DEBOUNCE_ONSET_MS) {
            return snapshotLocked(nowMs)
        }

        val voiceOnset = voice.isVoiceDetected && !bystanderAudioSuppressed
        val lipOnset = eye.faceDetected &&
            !eye.isTargetOccluded &&
            (eye.lockedTargetSpeakingLikely ||
                facial.lipArticulationRate >= 0.50f ||
                facial.lipAperture >= 0.16f)

        if (voiceOnset || lipOnset) {
            val channel = when {
                voiceOnset && lipOnset -> "Voice + Lip-Sync"
                voiceOnset -> "Voiceprint Onset"
                else -> "Lip Articulation"
            }
            val event = buildEvent(
                latencyMs = elapsed,
                triggerChannel = channel
            )
            // Auto-adapt personal calm baseline from CONTROL / BASELINE responses
            if (armedQuestionTypeTag == "CONTROL" || armedQuestionTypeTag == "BASELINE") {
                baselineSamplesMs.add(elapsed.coerceIn(300L, 3_500L))
                if (baselineSamplesMs.size > 12) baselineSamplesMs.removeAt(0)
                baselineLatencyMs = baselineSamplesMs.average().roundToLong().coerceIn(450L, 2_400L)
            }
            appendEvent(event)
            isArmed = false
            armedAtMs = 0L
        }

        snapshotLocked(nowMs)
    }

    fun snapshot(nowMs: Long = System.currentTimeMillis()): ResponseLatencyState = synchronized(lock) {
        snapshotLocked(nowMs)
    }

    private fun buildEvent(latencyMs: Long, triggerChannel: String): ResponseLatencyEvent {
        val base = baselineLatencyMs.coerceAtLeast(400L)
        val delta = latencyMs - base
        val ratio = latencyMs.toFloat() / base.toFloat()
        val classification = classifyLatency(latencyMs, base, ratio)
        return ResponseLatencyEvent(
            timestampLabel = armedTimestampLabel,
            questionText = armedQuestion.ifBlank { "Question @ $armedTimestampLabel" },
            questionTypeTag = armedQuestionTypeTag,
            latencyMs = latencyMs,
            baselineLatencyMs = base,
            deltaMs = delta,
            classification = classification,
            triggerChannel = triggerChannel
        )
    }

    private fun appendEvent(event: ResponseLatencyEvent) {
        if (recordedEvents.size >= MAX_LATENCY_EVENTS) {
            recordedEvents.removeAt(0)
        }
        recordedEvents.add(event)
    }

    private fun snapshotLocked(nowMs: Long): ResponseLatencyState {
        val elapsed = if (isArmed && armedAtMs > 0L) (nowMs - armedAtMs).coerceAtLeast(0L) else 0L
        return ResponseLatencyState(
            isAwaitingResponse = isArmed,
            armedAtMs = armedAtMs,
            armedQuestion = armedQuestion,
            armedQuestionTypeTag = armedQuestionTypeTag,
            currentElapsedMs = elapsed,
            baselineLatencyMs = baselineLatencyMs,
            lastEvent = recordedEvents.lastOrNull(),
            events = recordedEvents.toList()
        )
    }

    companion object {
        fun classifyLatency(latencyMs: Long, baselineMs: Long, ratio: Float = latencyMs.toFloat() / baselineMs.coerceAtLeast(400L)): LatencyClassification {
            return when {
                latencyMs < 480L && ratio < 0.55f -> LatencyClassification.REHEARSED_FAST
                latencyMs >= 2_400L || ratio >= 2.40f -> LatencyClassification.PROLONGED_HESITATION
                ratio >= 1.55f -> LatencyClassification.DELAYED_COGNITIVE
                else -> LatencyClassification.NORMAL_BASELINE
            }
        }

        fun formatSeconds(ms: Long): String {
            return String.format(Locale.US, "%.2fs", ms.coerceAtLeast(0L) / 1000.0)
        }
    }
}
