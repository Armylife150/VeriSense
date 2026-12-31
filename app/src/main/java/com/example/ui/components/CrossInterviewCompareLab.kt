package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AiCueAnalysisReport
import com.example.model.CrossInterviewComparisonState
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Upgrade 5: Side-by-Side Cross-Interview Comparison Lab.
 * Allows comparing any two completed scans with overlaid Canvas stress curves,
 * a side-by-side 4-channel delta table, and a live Firebase AI cross-interview delta brief.
 */
@Composable
fun CrossInterviewCompareLab(
    reports: List<AiCueAnalysisReport>,
    primaryReportId: String,
    comparisonState: CrossInterviewComparisonState,
    onRunAiDeltaBrief: (AiCueAnalysisReport, AiCueAnalysisReport) -> Unit,
    modifier: Modifier = Modifier
) {
    if (reports.size < 2) {
        HoloPanel(
            modifier = modifier
                .fillMaxWidth()
                .testTag("comparison_lab_empty_card"),
            accent = CyanPulse,
            contentPadding = 14.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CompareArrows,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(22.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "CROSS-INTERVIEW COMPARISON LAB",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = CyanPulse
                    )
                    Text(
                        text = "Complete at least 2 scans to overlay stress waveforms side by side and run a Gemini AI cross-session delta brief.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val reportA = remember(reports, primaryReportId) {
        reports.firstOrNull { it.id == primaryReportId } ?: reports.first()
    }
    val candidatesForB = remember(reports, reportA.id) {
        val others = reports.filter { it.id != reportA.id }
        // Prioritize same-subject sessions first
        if (reportA.baselineSubjectName.isNotBlank()) {
            others.sortedByDescending {
                it.baselineSubjectName.equals(reportA.baselineSubjectName, ignoreCase = true)
            }
        } else {
            others
        }
    }
    var selectedBId by remember(reportA.id, candidatesForB.size) {
        mutableStateOf(candidatesForB.firstOrNull()?.id.orEmpty())
    }
    val reportB = candidatesForB.firstOrNull { it.id == selectedBId } ?: candidatesForB.first()
    val dateFmt = remember { SimpleDateFormat("MMM d HH:mm", Locale.US) }

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cross_interview_compare_lab"),
        accent = CyberMagenta,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CompareArrows,
                    contentDescription = null,
                    tint = CyberMagenta,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "SIDE-BY-SIDE CROSS-INTERVIEW COMPARISON LAB",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = CyberMagenta
                    )
                    Text(
                        text = "Compare waveforms, 4-channel stress deltas & consistency shifts across sessions",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Session B Selector Chips
            Text(
                text = "COMPARE ACTIVE SCAN (A) AGAINST SESSION (B):",
                style = MaterialTheme.typography.labelSmall,
                color = CyanPulse
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                candidatesForB.take(8).forEachIndexed { idx, candidate ->
                    val selected = candidate.id == reportB.id
                    FilterChip(
                        selected = selected,
                        onClick = { selectedBId = candidate.id },
                        modifier = Modifier.testTag("compare_lab_session_b_chip_$idx"),
                        label = {
                            Text(
                                text = "${dateFmt.format(Date(candidate.timestampMs))} • L${candidate.lieLikelihoodPercent}% • ${candidate.question.take(18)}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyberMagenta.copy(alpha = 0.24f),
                            selectedLabelColor = CyberMagenta,
                            containerColor = ObsidianElevated
                        )
                    )
                }
            }

            // Overlaid Dual-Session Stress Curve Canvas
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LegendDotLabel("Session A (Active)", CyanPulse)
                        LegendDotLabel("Session B (Compare)", CyberMagenta)
                    }
                    DualSessionStressOverlayChart(
                        seriesA = extractStressCurve(reportA),
                        seriesB = extractStressCurve(reportB),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .testTag("compare_lab_overlay_chart")
                    )
                }
            }

            // Side-by-Side 4-Channel & Verdict Delta Matrix
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DeltaMetricRow("Lie Likelihood", "${reportA.lieLikelihoodPercent}%", "${reportB.lieLikelihoodPercent}%", reportA.lieLikelihoodPercent - reportB.lieLikelihoodPercent, "%")
                DeltaMetricRow("Stress Index", "${reportA.stressDeceptionIndex}", "${reportB.stressDeceptionIndex}", reportA.stressDeceptionIndex - reportB.stressDeceptionIndex, " pts")
                DeltaMetricRow("Eye / Pupil", "${(reportA.eyeMovement.score + reportA.pupilDilation.score) / 2}", "${(reportB.eyeMovement.score + reportB.pupilDilation.score) / 2}", ((reportA.eyeMovement.score + reportA.pupilDilation.score) - (reportB.eyeMovement.score + reportB.pupilDilation.score)) / 2, " pts")
                DeltaMetricRow("Micro / Voice", "${(reportA.microExpressions.score + reportA.breathingAndVoice.score) / 2}", "${(reportB.microExpressions.score + reportB.breathingAndVoice.score) / 2}", ((reportA.microExpressions.score + reportA.breathingAndVoice.score) - (reportB.microExpressions.score + reportB.breathingAndVoice.score)) / 2, " pts")
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))

            // One-tap Gemini AI Cross-Interview Delta Brief
            Button(
                onClick = { onRunAiDeltaBrief(reportA, reportB) },
                enabled = comparisonState !is CrossInterviewComparisonState.Loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("compare_lab_ai_brief_button"),
                shape = HoloButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberMagenta.copy(alpha = 0.24f),
                    contentColor = CyberMagenta
                ),
                border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.7f))
            ) {
                if (comparisonState is CrossInterviewComparisonState.Loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = CyberMagenta)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generating Gemini Cross-Interview Delta Brief…")
                } else {
                    Icon(imageVector = Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("AI Cross-Interview Delta Brief", fontWeight = FontWeight.Bold)
                }
            }

            AnimatedVisibility(
                visible = comparisonState is CrossInterviewComparisonState.Success ||
                    comparisonState is CrossInterviewComparisonState.Error
            ) {
                when (comparisonState) {
                    is CrossInterviewComparisonState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CyberMagenta.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("compare_lab_ai_result")
                        ) {
                            Column(
                                modifier = Modifier.padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "${comparisonState.consistencyVerdict.uppercase()} • ${comparisonState.headline}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = CyberMagenta
                                )
                                Text(
                                    text = comparisonState.deltaSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White
                                )
                                comparisonState.shiftedSignals.forEach { bullet ->
                                    Row(verticalAlignment = Alignment.Top) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 6.dp)
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(CyanPulse)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = bullet,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    is CrossInterviewComparisonState.Error -> {
                        Text(
                            text = comparisonState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonAlert
                        )
                    }
                    else -> Unit
                }
            }
        }
    }
}

private fun extractStressCurve(report: AiCueAnalysisReport): List<Float> {
    if (report.momentTimeline.size >= 2) {
        return report.momentTimeline.map { (it.stressIndex / 100f).coerceIn(0.05f, 1f) }
    }
    return listOf(
        (report.eyeMovement.score / 100f).coerceIn(0.05f, 1f),
        (report.pupilDilation.score / 100f).coerceIn(0.05f, 1f),
        (report.microExpressions.score / 100f).coerceIn(0.05f, 1f),
        (report.breathingAndVoice.score / 100f).coerceIn(0.05f, 1f),
        (report.stressDeceptionIndex / 100f).coerceIn(0.05f, 1f)
    )
}

@Composable
private fun DualSessionStressOverlayChart(
    seriesA: List<Float>,
    seriesB: List<Float>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Reference grid lines
        listOf(0.25f, 0.50f, 0.75f).forEach { frac ->
            val y = h * frac
            drawLine(
                color = ObsidianBorder.copy(alpha = 0.55f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
        }

        fun drawCurve(points: List<Float>, color: Color) {
            if (points.size < 2) return
            val path = Path()
            val stepX = w / (points.size - 1).coerceAtLeast(1)
            points.forEachIndexed { idx, v ->
                val x = idx * stepX
                val y = h - (v.coerceIn(0.04f, 0.96f) * (h - 12f)) - 6f
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = color.copy(alpha = 0.22f),
                style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        drawCurve(seriesB, CyberMagenta)
        drawCurve(seriesA, CyanPulse)
    }
}

@Composable
private fun LegendDotLabel(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun DeltaMetricRow(
    label: String,
    valA: String,
    valB: String,
    delta: Int,
    unit: String
) {
    val deltaColor = when {
        delta >= 10 -> CrimsonAlert
        delta <= -10 -> EmeraldSignal
        else -> AmberCaution
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.weight(1.2f))
            Text("A: $valA", style = MaterialTheme.typography.labelSmall, color = CyanPulse, modifier = Modifier.weight(0.9f))
            Text("B: $valB", style = MaterialTheme.typography.labelSmall, color = CyberMagenta, modifier = Modifier.weight(0.9f))
            Text(
                text = "Δ ${if (delta >= 0) "+" else ""}$delta$unit",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = deltaColor,
                maxLines = 1
            )
        }
    }
}
