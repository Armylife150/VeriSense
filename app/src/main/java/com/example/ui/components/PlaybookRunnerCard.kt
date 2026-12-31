package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sensors.InterviewPlaybook
import com.example.sensors.InterviewPlaybookEngine
import com.example.sensors.LatencyClassification
import com.example.sensors.PlaybookComparisonSummary
import com.example.sensors.PlaybookRunnerState
import com.example.sensors.PlaybookStepType
import com.example.sensors.ResponseLatencyChronometer
import com.example.sensors.ResponseLatencyState
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid

/**
 * Upgrade 2: Live Response Latency & Cognitive Load Chronometer HUD Strip.
 */
@Composable
fun ResponseLatencyChronometerStrip(
    latencyState: ResponseLatencyState,
    onArmTimer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val last = latencyState.lastEvent
    val accent = when {
        latencyState.isAwaitingResponse && latencyState.currentElapsedMs >= 2_200L -> CrimsonAlert
        latencyState.isAwaitingResponse -> AmberCaution
        last == null -> CyanPulse
        last.classification == LatencyClassification.PROLONGED_HESITATION -> CrimsonAlert
        last.classification == LatencyClassification.DELAYED_COGNITIVE -> AmberCaution
        last.classification == LatencyClassification.REHEARSED_FAST -> CyberMagenta
        else -> EmeraldSignal
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("response_latency_chronometer_pill"),
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Timer,
                contentDescription = "Response latency chronometer",
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (latencyState.isAwaitingResponse) {
                        "AWAITING ONSET • ${ResponseLatencyChronometer.formatSeconds(latencyState.currentElapsedMs)} (BASE ${ResponseLatencyChronometer.formatSeconds(latencyState.baselineLatencyMs)})"
                    } else if (last != null) {
                        "ONSET ${ResponseLatencyChronometer.formatSeconds(last.latencyMs)} (${if (last.deltaMs >= 0) "+" else ""}${ResponseLatencyChronometer.formatSeconds(last.deltaMs)}) • ${last.classification.label.uppercase()}"
                    } else {
                        "LATENCY CHRONOMETER • BASE ${ResponseLatencyChronometer.formatSeconds(latencyState.baselineLatencyMs)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (latencyState.isAwaitingResponse) {
                        "Waiting for target voice or lip onset…"
                    } else if (last != null) {
                        "${last.triggerChannel} • ${last.questionTypeTag} • ${latencyState.events.size} measured"
                    } else {
                        "Auto-arms on Start Scan, Mark Q, or Playbook step"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onArmTimer,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("arm_latency_timer_button"),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = accent)
            ) {
                Text(
                    text = if (latencyState.isAwaitingResponse) "Re-Arm" else "Arm Q",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Upgrade 3: Control-vs.-Critical Interview Playbook Runner (CQT Teleprompter Card).
 */
@Composable
fun PlaybookRunnerCard(
    runnerState: PlaybookRunnerState,
    isScanning: Boolean,
    onSelectPlaybook: (InterviewPlaybook) -> Unit,
    onAdvanceStep: () -> Unit,
    onStopPlaybook: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePlaybook = runnerState.selectedPlaybook
    val currentStep = runnerState.currentStep
    val stepAccent = when (currentStep?.type) {
        PlaybookStepType.CONTROL_WARMUP -> EmeraldSignal
        PlaybookStepType.NEUTRAL_BASELINE -> CyanPulse
        PlaybookStepType.CRITICAL_PROBE -> CrimsonAlert
        PlaybookStepType.REVERSE_CHRONOLOGY -> CyberMagenta
        null -> CyanPulse
    }

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("playbook_runner_card"),
        accent = if (runnerState.isActive) stepAccent else CyanPulse,
        contentPadding = 12.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlaylistPlay,
                        contentDescription = null,
                        tint = if (runnerState.isActive) stepAccent else CyanPulse,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (runnerState.isActive && activePlaybook != null) {
                            "CQT PLAYBOOK • ${activePlaybook.title.uppercase()}"
                        } else {
                            "INTERVIEW PLAYBOOK RUNNER (CONTROL VS. CRITICAL)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (runnerState.isActive) stepAccent else CyanPulse,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (runnerState.isActive) {
                    IconButton(
                        onClick = onStopPlaybook,
                        modifier = Modifier.testTag("playbook_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Exit interview playbook",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (!runnerState.isActive || activePlaybook == null || currentStep == null) {
                Text(
                    text = "Launch a structured Control -> Critical teleprompter deck that auto-bookmarks each step and scores Control vs. Critical stress jump.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InterviewPlaybookEngine.builtInPlaybooks.forEachIndexed { idx, deck ->
                        FilterChip(
                            selected = false,
                            onClick = { onSelectPlaybook(deck) },
                            modifier = Modifier.testTag("playbook_deck_chip_$idx"),
                            label = {
                                Text(
                                    text = "${deck.title} (${deck.steps.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianElevated,
                                labelColor = CyanPulse
                            )
                        )
                    }
                }
            } else {
                // Active Teleprompter Step Strip
                val stepNum = runnerState.activeStepIndex + 1
                val totalSteps = activePlaybook.steps.size
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianElevated,
                    border = BorderStroke(1.dp, stepAccent.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = stepAccent.copy(alpha = 0.18f),
                                border = BorderStroke(1.dp, stepAccent.copy(alpha = 0.65f))
                            ) {
                                Text(
                                    text = "${currentStep.type.badge} • STEP $stepNum/$totalSteps",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = stepAccent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            runnerState.comparisonSummary?.let { cqt ->
                                val deltaColor = if (cqt.stressDelta >= 12) CrimsonAlert else EmeraldSignal
                                Text(
                                    text = "CQT Δ ${if (cqt.stressDelta >= 0) "+" else ""}${cqt.stressDelta} pts",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = deltaColor,
                                    modifier = Modifier.testTag("playbook_cqt_delta_label")
                                )
                            }
                        }
                        Text(
                            text = "“${currentStep.prompt}”",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        if (currentStep.guidanceNote.isNotBlank()) {
                            Text(
                                text = currentStep.guidanceNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                val isLastStep = runnerState.activeStepIndex >= totalSteps - 1
                Button(
                    onClick = onAdvanceStep,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("playbook_next_step_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = stepAccent,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            isLastStep -> "Complete Playbook & Score CQT Delta"
                            isScanning -> "Next Step & Mark Q (${stepNum + 1}/$totalSteps)"
                            else -> "Advance to Step ${stepNum + 1}/$totalSteps"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Report-screen summary card for CQT Control-vs.-Critical Playbook Results.
 */
@Composable
fun ReportPlaybookCqtSummaryCard(
    summary: PlaybookComparisonSummary,
    modifier: Modifier = Modifier
) {
    val deltaAccent = when {
        summary.stressDelta >= 16 -> CrimsonAlert
        summary.stressDelta >= 8 -> AmberCaution
        else -> EmeraldSignal
    }
    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_cqt_playbook_card"),
        accent = deltaAccent,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "CQT PLAYBOOK DELTA • ${summary.playbookTitle.uppercase()}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = deltaAccent
            )
            Text(
                text = summary.cqtVerdictLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CqtMetricChip(
                    title = "CONTROL AVG",
                    value = "${summary.controlAvgStress}/100",
                    accent = EmeraldSignal,
                    modifier = Modifier.weight(1f)
                )
                CqtMetricChip(
                    title = "CRITICAL AVG",
                    value = "${summary.criticalAvgStress}/100",
                    accent = CrimsonAlert,
                    modifier = Modifier.weight(1f)
                )
                CqtMetricChip(
                    title = "STRESS JUMP",
                    value = "${if (summary.stressDelta >= 0) "+" else ""}${summary.stressDelta} pts",
                    accent = deltaAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CqtMetricChip(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}
