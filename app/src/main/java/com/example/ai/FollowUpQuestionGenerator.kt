package com.example.ai

import com.example.model.ActiveIdentifiedSubject
import com.example.model.AiCueAnalysisReport
import com.example.model.LiveTelemetryState
import com.example.sensors.SubjectDossierProfile
import kotlin.math.abs

data class TacticalFollowUp(
    val triggerTag: String,
    val question: String
)

/**
 * Generates sharp, real-time J.A.R.V.I.S. tactical follow-up questions during live scans
 * and grounded fallback follow-ups for reports based on active FACS, ocular, vocal, and
 * cross-session dossier cues.
 */
object FollowUpQuestionGenerator {

    fun generateLiveFollowUps(
        currentQuestion: String,
        telemetry: LiveTelemetryState,
        identifiedSubject: ActiveIdentifiedSubject? = null,
        dossier: SubjectDossierProfile? = null
    ): List<TacticalFollowUp> {
        val results = mutableListOf<TacticalFollowUp>()
        val eye = telemetry.eye
        val facial = telemetry.facial
        val voice = telemetry.voice
        val topicSnippet = extractTopicHint(currentQuestion)

        // 1. Cross-session contradiction probe when prior history exists
        val priorClaim = dossier?.statementHistory?.firstOrNull()
        if (identifiedSubject != null && priorClaim != null && priorClaim.question.isNotBlank()) {
            results += TacticalFollowUp(
                triggerTag = "PRIOR RECORD",
                question = "Earlier regarding \"${priorClaim.question.take(42)}\", your account differed — what changed since then?"
            )
        }

        // 2. Lip compression AU23/24 withholding probe
        if (facial.lipCompression >= 0.48f || facial.visemeState.contains("PRESS", ignoreCase = true)) {
            results += TacticalFollowUp(
                triggerTag = "AU24 WITHHOLD",
                question = if (topicSnippet.isNotBlank()) {
                    "You compressed your lips on $topicSnippet — what specific detail are you leaving out?"
                } else {
                    "You paused and pressed your lips together — what specific detail are you holding back?"
                }
            )
        }

        // 3. Pupil dilation spike + gaze escape probe (cognitive load / fabrication)
        if (abs(eye.pupilBaselineDeltaPercent) >= 7.0f || (eye.gazeZone != "Center" && eye.rapidSaccadeCount >= 2)) {
            results += TacticalFollowUp(
                triggerTag = "OCULAR LOAD",
                question = "Walk me back through that exact sequence of events in reverse chronological order."
            )
        }

        // 4. Vocal pitch/jitter tension probe
        if (abs(voice.pitchDeltaPercent) >= 8.0f || voice.vocalJitterPercent >= 3.2f || voice.spectralTension >= 0.52f) {
            results += TacticalFollowUp(
                triggerTag = "VOCAL STRAIN",
                question = "Give me the exact time, location, and who else can directly confirm that statement."
            )
        }

        // 5. Unilateral smirk AU14 / masked smile probe
        if (facial.mouthAsymmetry >= 0.14f || (facial.smileProbability >= 0.55f && facial.browTension >= 0.35f)) {
            results += TacticalFollowUp(
                triggerTag = "AU14 / MASK",
                question = "You reacted strongly to that question — why did that specific point stand out to you?"
            )
        }

        // 6. Brow furrow AU4 cognitive effort probe
        if (facial.browTension >= 0.52f) {
            results += TacticalFollowUp(
                triggerTag = "AU4 FURROW",
                question = "Take a moment — are you recalling a direct memory or estimating what probably happened?"
            )
        }

        // 7. Reliable forensic defaults so user always gets 2-3 high-value prompts even at calm baseline
        val defaults = listOf(
            TacticalFollowUp(
                triggerTag = "BASELINE CHECK",
                question = if (topicSnippet.isNotBlank()) {
                    "Can you state plainly, yes or no, what happened regarding $topicSnippet?"
                } else {
                    "Can you give me a direct yes-or-no answer before adding any extra context?"
                }
            ),
            TacticalFollowUp(
                triggerTag = "DETAIL VERIFY",
                question = "What happened immediately before and right after the moment you just described?"
            ),
            TacticalFollowUp(
                triggerTag = "CORROBORATE",
                question = "Is there a message, receipt, or witness that directly backs up that exact detail?"
            )
        )

        for (fallback in defaults) {
            if (results.size >= 3) break
            if (results.none { it.question == fallback.question }) {
                results += fallback
            }
        }
        return results.take(3)
    }

    fun buildFallbackReportFollowUps(report: AiCueAnalysisReport): List<String> {
        val prompts = mutableListOf<String>()
        if (report.contradictionAlert.isNotBlank()) {
            prompts += "Can you directly reconcile the discrepancy between your current answer and your earlier statement?"
        }
        if (report.microExpressions.score >= 50) {
            prompts += "There was visible facial tension when answering — what part of that topic feels hardest to explain?"
        }
        if (report.pupilDilation.score >= 50 || report.eyeMovement.score >= 50) {
            prompts += "Walk through the exact timeline of events again in reverse order, starting from the end."
        }
        if (report.breathingAndVoice.score >= 50) {
            prompts += "Who else was physically present, and what exact wording was used at that moment?"
        }
        val topic = extractTopicHint(report.question)
        val defaults = listOf(
            if (topic.isNotBlank()) {
                "Can you give a direct yes-or-no answer about $topic without qualifiers?"
            } else {
                "Can you state the core fact in one direct sentence with no hedging?"
            },
            "What independent evidence, record, or witness can immediately verify that account?",
            "What happened during the five minutes immediately before and after the moment you described?"
        )
        for (d in defaults) {
            if (prompts.size >= 3) break
            if (d !in prompts) prompts += d
        }
        return prompts.take(3)
    }

    /**
     * Idea 4: Real-time discrepancy coach detector. Fires only when 2+ independent channels
     * show a meaningful converging discrepancy cluster (or a severe single-channel spike with
     * active voice/viseme), returning a crisp, targeted follow-up question for the live HUD.
     */
    fun detectDiscrepancyCoachSuggestion(
        currentQuestion: String,
        telemetry: LiveTelemetryState,
        identifiedSubject: ActiveIdentifiedSubject? = null,
        dossier: SubjectDossierProfile? = null,
        isBaselineCalibrated: Boolean = false
    ): com.example.model.LiveCoachSuggestion? {
        if (!telemetry.eye.faceDetected) return null
        val eye = telemetry.eye
        val facial = telemetry.facial
        val voice = telemetry.voice
        val topicSnippet = extractTopicHint(currentQuestion)

        val gazeShift = eye.gazeZone != "Center" || eye.rapidSaccadeCount >= 2
        val pupilSpike = abs(eye.pupilBaselineDeltaPercent) >= 6.5f
        val blinkAnomaly = eye.blinkRatePerMin >= 26f || (eye.blinkRatePerMin in 0.5f..5.5f && isBaselineCalibrated)
        val lipPress = facial.lipCompression >= 0.46f || facial.visemeState.contains("PRESS", ignoreCase = true)
        val browFurrow = facial.browTension >= 0.48f
        val smirkOrMask = facial.mouthAsymmetry >= 0.13f || (facial.smileProbability >= 0.55f && facial.browTension >= 0.34f)
        val vocalStress = voice.isVoiceDetected && (abs(voice.pitchDeltaPercent) >= 7.5f || voice.vocalJitterPercent >= 3.0f || voice.spectralTension >= 0.48f)
        val breathShift = voice.breathIrregularity >= 0.45f || telemetry.combinedBreathBpm >= 21f || voice.acousticBreathRateBpm >= 21f

        val cues = mutableListOf<String>()
        if (gazeShift) cues += "Gaze Shift (${eye.gazeZone})"
        if (pupilSpike) cues += String.format(java.util.Locale.US, "Pupil %+.0f%%", eye.pupilBaselineDeltaPercent)
        if (blinkAnomaly) cues += "Blink Shift"
        if (lipPress) cues += "AU24 Lip Press"
        if (browFurrow) cues += "AU4 Brow Furrow"
        if (smirkOrMask) cues += "AU14 Asymmetry"
        if (vocalStress) cues += String.format(java.util.Locale.US, "Vocal %+.0f%% / Jitter %.1f%%", voice.pitchDeltaPercent, voice.vocalJitterPercent)
        if (breathShift) cues += "Breath Spike"

        // Require at least 2 independent cues converging so the coach stays subtle and high-signal
        if (cues.size < 2) return null

        val clusterLabel: String
        val question: String
        val rationale: String

        when {
            gazeShift && vocalStress -> {
                clusterLabel = "GAZE SHIFT + VOCAL JITTER"
                question = if (topicSnippet.isNotBlank()) {
                    "Your gaze shifted and voice tightened on $topicSnippet — walk me through that exact minute step by step."
                } else {
                    "Your gaze shifted right as your voice tightened — walk me through that exact minute in reverse order."
                }
                rationale = "Gaze averted (${eye.gazeZone}) simultaneously with vocal tension (${String.format(java.util.Locale.US, "%+.0f%% F0, %.1f%% jitter", voice.pitchDeltaPercent, voice.vocalJitterPercent)})."
            }
            pupilSpike && lipPress -> {
                clusterLabel = "PUPIL SPIKE + AU24 LIP PRESS"
                question = if (topicSnippet.isNotBlank()) {
                    "You pressed your lips on $topicSnippet — what specific detail did you decide not to say?"
                } else {
                    "You paused and pressed your lips together — what specific detail are you holding back?"
                }
                rationale = "Pupil dilated ${String.format(java.util.Locale.US, "%+.1f%%", eye.pupilBaselineDeltaPercent)} alongside AU24 lip compression (${String.format(java.util.Locale.US, "%.2f", facial.lipCompression)})."
            }
            browFurrow && vocalStress -> {
                clusterLabel = "AU4 FURROW + VOCAL STRAIN"
                question = "Give me the exact time, place, and one person or record that directly confirms that statement."
                rationale = "Cognitive brow knit (AU4 ${String.format(java.util.Locale.US, "%.2f", facial.browTension)}) converged with vocal strain."
            }
            smirkOrMask && (pupilSpike || gazeShift || vocalStress) -> {
                clusterLabel = "AU14 MASK + AUTONOMIC SPIKE"
                question = "You reacted right at that point — why did that specific detail stand out to you?"
                rationale = "Unilateral mouth asymmetry (AU14) paired with autonomic ocular/vocal shift."
            }
            lipPress && (gazeShift || breathShift) -> {
                clusterLabel = "WITHHOLDING + BREATH SHIFT"
                question = if (topicSnippet.isNotBlank()) {
                    "Before moving on from $topicSnippet, is there any part of that account you want to correct right now?"
                } else {
                    "Before we move on, is there any part of what you just said that you want to clarify or correct?"
                }
                rationale = "AU24 lip press combined with respiratory/ocular tension."
            }
            else -> {
                val priorClaim = dossier?.statementHistory?.firstOrNull()
                if (identifiedSubject != null && priorClaim != null && priorClaim.question.isNotBlank()) {
                    clusterLabel = "MULTI-CUE + PRIOR HISTORY"
                    question = "Earlier regarding \"${priorClaim.question.take(40)}\" your response differed — what changed?"
                    rationale = "${cues.take(2).joinToString(" + ")} on a returning subject."
                } else {
                    clusterLabel = cues.take(2).joinToString(" + ").uppercase(java.util.Locale.US)
                    question = "State plainly, yes or no, what happened immediately before and after that moment."
                    rationale = "Converging multi-channel spike: ${cues.take(3).joinToString(", ")}."
                }
            }
        }

        val severity = (cues.size * 25).coerceIn(45, 100)
        return com.example.model.LiveCoachSuggestion(
            triggerCluster = clusterLabel,
            discrepancySummary = rationale,
            suggestedQuestion = question,
            severity = severity,
            isAiRefined = false,
            triggeredAtMs = System.currentTimeMillis()
        )
    }

    private fun extractTopicHint(question: String): String {
        val cleaned = question
            .replace(Regex("[\\p{Cntrl}<>?\"']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.length < 6) return ""
        return if (cleaned.length <= 36) "\"$cleaned\"" else "\"${cleaned.take(34).trim()}…\""
    }
}
