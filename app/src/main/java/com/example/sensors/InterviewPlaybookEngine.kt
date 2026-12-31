package com.example.sensors

import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class PlaybookStepType(val badge: String, val isControlClass: Boolean) {
    CONTROL_WARMUP("CONTROL", true),
    NEUTRAL_BASELINE("BASELINE", true),
    CRITICAL_PROBE("CRITICAL", false),
    REVERSE_CHRONOLOGY("REVERSE", false)
}

data class PlaybookStep(
    val id: String = UUID.randomUUID().toString(),
    val type: PlaybookStepType,
    val prompt: String,
    val guidanceNote: String = ""
)

data class InterviewPlaybook(
    val id: String,
    val title: String,
    val subtitle: String,
    val steps: List<PlaybookStep>
)

data class PlaybookStepResult(
    val stepIndex: Int,
    val stepType: PlaybookStepType,
    val questionText: String,
    val peakStressIndex: Int,
    val avgStressIndex: Int,
    val responseLatencyMs: Long?,
    val timestampLabel: String
)

data class PlaybookComparisonSummary(
    val playbookTitle: String,
    val controlAvgStress: Int,
    val criticalAvgStress: Int,
    val stressDelta: Int,
    val controlAvgLatencyMs: Long?,
    val criticalAvgLatencyMs: Long?,
    val latencyDeltaMs: Long?,
    val cqtVerdictLabel: String,
    val stepResults: List<PlaybookStepResult>
)

data class PlaybookRunnerState(
    val selectedPlaybook: InterviewPlaybook? = null,
    val activeStepIndex: Int = 0,
    val isActive: Boolean = false,
    val stepResults: List<PlaybookStepResult> = emptyList(),
    val comparisonSummary: PlaybookComparisonSummary? = null
) {
    val currentStep: PlaybookStep?
        get() = selectedPlaybook?.steps?.getOrNull(activeStepIndex)
}

/**
 * Control-vs.-Critical Interview Playbook Runner (Comparison Question Test engine).
 *
 * Provides structured investigative decks (Control Warm-Up -> Neutral Baseline ->
 * Critical Probe -> Reverse-Chronology Check), tracks per-step stress & latency,
 * and computes the real-time Control vs. Critical biometric reactivity delta.
 */
object InterviewPlaybookEngine {

    val builtInPlaybooks: List<InterviewPlaybook> = listOf(
        InterviewPlaybook(
            id = "cqt_standard",
            title = "Standard CQT Verification",
            subtitle = "5-step Control vs. Critical comparison deck",
            steps = listOf(
                PlaybookStep(
                    id = "std_1",
                    type = PlaybookStepType.CONTROL_WARMUP,
                    prompt = "State your full name and what city we are currently in.",
                    guidanceNote = "Establishes calm truthful baseline voice & ocular cadence."
                ),
                PlaybookStep(
                    id = "std_2",
                    type = PlaybookStepType.NEUTRAL_BASELINE,
                    prompt = "Briefly describe what you had for breakfast or your morning routine today.",
                    guidanceNote = "Normal narrative recall without emotional threat."
                ),
                PlaybookStep(
                    id = "std_3",
                    type = PlaybookStepType.CRITICAL_PROBE,
                    prompt = "Directly answer yes or no: were you personally involved in the incident in question?",
                    guidanceNote = "Primary critical probe — watch pupil dilation, AU24, and onset delay."
                ),
                PlaybookStep(
                    id = "std_4",
                    type = PlaybookStepType.REVERSE_CHRONOLOGY,
                    prompt = "Walk me backward step by step from the end of that evening to when it started.",
                    guidanceNote = "Reverse-order recall elevates cognitive load on fabricated timelines."
                ),
                PlaybookStep(
                    id = "std_5",
                    type = PlaybookStepType.CONTROL_WARMUP,
                    prompt = "Have you ever told a minor white lie to avoid hurting someone's feelings?",
                    guidanceNote = "Closing comparison control to calibrate baseline emotional arousal."
                )
            )
        ),
        InterviewPlaybook(
            id = "alibi_timeline",
            title = "Alibi & Timeline Check",
            subtitle = "5-step time, location & witness verification",
            steps = listOf(
                PlaybookStep(
                    id = "alb_1",
                    type = PlaybookStepType.CONTROL_WARMUP,
                    prompt = "What day of the week is it today and roughly what time is it?",
                    guidanceNote = "Zero-stress temporal baseline."
                ),
                PlaybookStep(
                    id = "alb_2",
                    type = PlaybookStepType.NEUTRAL_BASELINE,
                    prompt = "Where do you normally spend your evenings during the week?",
                    guidanceNote = "Routine memory benchmark."
                ),
                PlaybookStep(
                    id = "alb_3",
                    type = PlaybookStepType.CRITICAL_PROBE,
                    prompt = "State the exact time you arrived, the exact address, and who can confirm seeing you there.",
                    guidanceNote = "Tests concrete verifiable claims (Claim Radar active)."
                ),
                PlaybookStep(
                    id = "alb_4",
                    type = PlaybookStepType.REVERSE_CHRONOLOGY,
                    prompt = "Start from when you got home and walk backward minute by minute to leaving that location.",
                    guidanceNote = "Surfaces timeline gaps and chronological contradictions."
                ),
                PlaybookStep(
                    id = "alb_5",
                    type = PlaybookStepType.CRITICAL_PROBE,
                    prompt = "Is there any detail about who you were with or when you left that you want to correct right now?",
                    guidanceNote = "Second-chance probe — watch AU24 lip compression & gaze shift."
                )
            )
        ),
        InterviewPlaybook(
            id = "financial_trust",
            title = "Financial / Trust Inquiry",
            subtitle = "4-step authorization & discrepancy check",
            steps = listOf(
                PlaybookStep(
                    id = "fin_1",
                    type = PlaybookStepType.CONTROL_WARMUP,
                    prompt = "Confirm your current role and how long you have held access to these records.",
                    guidanceNote = "Calm factual orientation."
                ),
                PlaybookStep(
                    id = "fin_2",
                    type = PlaybookStepType.NEUTRAL_BASELINE,
                    prompt = "Walk through the normal approval steps for a standard transaction.",
                    guidanceNote = "Baseline procedural recall."
                ),
                PlaybookStep(
                    id = "fin_3",
                    type = PlaybookStepType.CRITICAL_PROBE,
                    prompt = "Did you authorize, alter, or transfer any funds or records without documented approval?",
                    guidanceNote = "Core critical probe."
                ),
                PlaybookStep(
                    id = "fin_4",
                    type = PlaybookStepType.REVERSE_CHRONOLOGY,
                    prompt = "Trace the exact amounts and approvals backward from the final entry to the first request.",
                    guidanceNote = "Checks consistency of figures and named individuals."
                )
            )
        ),
        InterviewPlaybook(
            id = "quick_screen",
            title = "Quick 3-Step Screening",
            subtitle = "Fast Control -> Critical -> Detail Re-Check",
            steps = listOf(
                PlaybookStep(
                    id = "qck_1",
                    type = PlaybookStepType.CONTROL_WARMUP,
                    prompt = "Confirm today's date and that you understand the topic we are discussing.",
                    guidanceNote = "Fast calm anchor."
                ),
                PlaybookStep(
                    id = "qck_2",
                    type = PlaybookStepType.CRITICAL_PROBE,
                    prompt = "Give me a direct yes or no answer to the core question we are reviewing.",
                    guidanceNote = "Primary reactivity spike check."
                ),
                PlaybookStep(
                    id = "qck_3",
                    type = PlaybookStepType.REVERSE_CHRONOLOGY,
                    prompt = "Repeat the one most important fact from your answer with the exact time and witness.",
                    guidanceNote = "Immediate consistency verification."
                )
            )
        )
    )

    fun computeComparisonSummary(
        playbookTitle: String,
        results: List<PlaybookStepResult>
    ): PlaybookComparisonSummary? {
        if (results.isEmpty()) return null
        val controlSteps = results.filter { it.stepType.isControlClass }
        val criticalSteps = results.filter { !it.stepType.isControlClass }
        val controlAvg = controlSteps.takeIf { it.isNotEmpty() }
            ?.map { it.peakStressIndex }?.average()?.roundToInt() ?: 0
        val criticalAvg = criticalSteps.takeIf { it.isNotEmpty() }
            ?.map { it.peakStressIndex }?.average()?.roundToInt() ?: 0
        val stressDelta = if (controlSteps.isNotEmpty() && criticalSteps.isNotEmpty()) {
            criticalAvg - controlAvg
        } else {
            0
        }

        val controlLat = controlSteps.mapNotNull { it.responseLatencyMs }.takeIf { it.isNotEmpty() }?.average()?.toLong()
        val criticalLat = criticalSteps.mapNotNull { it.responseLatencyMs }.takeIf { it.isNotEmpty() }?.average()?.toLong()
        val latDelta = if (controlLat != null && criticalLat != null) criticalLat - controlLat else null

        val verdict = when {
            controlSteps.isEmpty() || criticalSteps.isEmpty() -> "Collecting Control & Critical Steps"
            stressDelta >= 18 -> String.format(Locale.US, "Strong Critical Reactivity (+%d pts vs. Control)", stressDelta)
            stressDelta >= 9 -> String.format(Locale.US, "Moderate Critical Elevation (+%d pts vs. Control)", stressDelta)
            stressDelta <= -6 -> String.format(Locale.US, "Control Exceeded Critical (%d pts — Low Critical Reactivity)", stressDelta)
            else -> String.format(Locale.US, "Balanced Reactivity (%+d pts vs. Control)", stressDelta)
        }

        return PlaybookComparisonSummary(
            playbookTitle = playbookTitle,
            controlAvgStress = controlAvg,
            criticalAvgStress = criticalAvg,
            stressDelta = stressDelta,
            controlAvgLatencyMs = controlLat,
            criticalAvgLatencyMs = criticalLat,
            latencyDeltaMs = latDelta,
            cqtVerdictLabel = verdict,
            stepResults = results.toList()
        )
    }

    fun formatForGeminiPrompt(summary: PlaybookComparisonSummary?): String {
        if (summary == null || summary.stepResults.isEmpty()) return ""
        return buildString {
            appendLine()
            appendLine("[CONTROL-VS.-CRITICAL PLAYBOOK (CQT) SUMMARY]")
            appendLine("Playbook: ${summary.playbookTitle} | Verdict: ${summary.cqtVerdictLabel}")
            appendLine("Control Avg Peak Stress: ${summary.controlAvgStress}/100 | Critical Avg Peak Stress: ${summary.criticalAvgStress}/100 | Delta: ${if (summary.stressDelta >= 0) "+" else ""}${summary.stressDelta} pts")
            if (summary.controlAvgLatencyMs != null && summary.criticalAvgLatencyMs != null) {
                appendLine("Control Avg Latency: ${ResponseLatencyChronometer.formatSeconds(summary.controlAvgLatencyMs)} | Critical Avg Latency: ${ResponseLatencyChronometer.formatSeconds(summary.criticalAvgLatencyMs)}")
            }
            summary.stepResults.take(8).forEach { step ->
                val latStr = step.responseLatencyMs?.let { " | onset=${ResponseLatencyChronometer.formatSeconds(it)}" }.orEmpty()
                appendLine("- [${step.timestampLabel}] (${step.stepType.badge}) peakStress=${step.peakStressIndex}/100$latStr: ${step.questionText.replace(Regex("[<>\\p{Cntrl}]"), " ").take(120)}")
            }
        }
    }
}
