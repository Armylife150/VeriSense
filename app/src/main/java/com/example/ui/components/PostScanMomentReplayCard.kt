package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AiCueAnalysisReport
import com.example.model.MomentComparisonUiState
import com.example.model.ScanMomentSnapshot
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import java.util.Locale
import kotlin.math.abs

/**
 * Idea 3: Interactive Post-Scan Moment Replay Card.
 * Renders a tappable stress-spike bar timeline synchronized with the evidence media player,
 * displays a side-by-side 4-channel comparison (Tapped Moment vs. Subject Resting Baseline),
 * and offers a live Gemini AI comparison via Firebase AI Logic.
 */
@Composable
fun PostScanMomentReplayCard(
    report: AiCueAnalysisReport,
    comparisonState: MomentComparisonUiState,
    hasPlayableMedia: Boolean,
    onSeekToMs: (Long) -> Unit,
    onCompareMomentWithAi: (ScanMomentSnapshot) -> Unit,
    modifier: Modifier = Modifier
) {
    val moments = report.momentTimeline
    if (moments.isEmpty()) return

    val peakIndex = remember(report.id, moments) {
        moments.indices.maxByOrNull { moments[it].stressIndex } ?: 0
    }
    var selectedIdx by remember(report.id) { mutableIntStateOf(peakIndex) }
    val safeIdx = selectedIdx.coerceIn(0, moments.lastIndex)
    val selected = moments[safeIdx]

    val peakMoments = remember(moments) {
        moments.indices.filter { moments[it].stressIndex >= 50 }
            .ifEmpty { listOf(peakIndex) }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("post_scan_moment_replay_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + Jump to Next Spike button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Timeline,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text(
                            text = "INTERACTIVE MOMENT REPLAY",
                            style = MaterialTheme.typography.labelLarge,
                            color = CyanPulse,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tap any spike to compare vs. resting baseline${if (hasPlayableMedia) " & jump replay" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        val nextPeak = peakMoments.firstOrNull { it > safeIdx } ?: peakMoments.first()
                        selectedIdx = nextPeak
                        if (hasPlayableMedia) {
                            onSeekToMs(moments[nextPeak].elapsedSec * 1_000L)
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("moment_next_spike_button"),
                    border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberCaution)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Jump to next stress spike",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Next Spike", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Tappable chronological stress bar strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                moments.forEachIndexed { idx, m ->
                    val isSelected = idx == safeIdx
                    val barColor = when {
                        m.stressIndex >= 65 -> CrimsonAlert
                        m.stressIndex >= 42 -> AmberCaution
                        else -> EmeraldSignal
                    }
                    val barHeight = (18 + ((m.stressIndex.coerceIn(0, 100) / 100f) * 44f)).dp
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) barColor.copy(alpha = 0.18f) else ObsidianElevated.copy(alpha = 0.55f)
                            )
                            .clickable {
                                selectedIdx = idx
                                if (hasPlayableMedia) {
                                    onSeekToMs(m.elapsedSec * 1_000L)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("moment_bar_$idx")
                    ) {
                        if (m.bookmarkLabel.isNotBlank()) {
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = "Bookmarked question",
                                tint = AmberCaution,
                                modifier = Modifier.size(12.dp)
                            )
                        } else {
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        Box(
                            modifier = Modifier
                                .height(64.dp)
                                .width(22.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(if (isSelected) 16.dp else 12.dp)
                                    .height(barHeight)
                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                    .background(if (isSelected) barColor else barColor.copy(alpha = 0.65f))
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = m.timestampLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            // Selected moment header + jump to audio/video playback
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianElevated,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MOMENT ${selected.timestampLabel}  •  STRESS ${selected.stressIndex}/100",
                                style = MaterialTheme.typography.labelLarge,
                                color = when {
                                    selected.stressIndex >= 65 -> CrimsonAlert
                                    selected.stressIndex >= 42 -> AmberCaution
                                    else -> EmeraldSignal
                                },
                                fontWeight = FontWeight.Bold
                            )
                            val cueSummaryText = selected.activeCues.joinToString(" • ")
                            if (selected.bookmarkLabel.isNotBlank()) {
                                Text(
                                    text = "Pinned Q: ${selected.bookmarkLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmberCaution,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (cueSummaryText.isNotBlank()) {
                                Text(
                                    text = cueSummaryText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (hasPlayableMedia) {
                            OutlinedButton(
                                onClick = { onSeekToMs(selected.elapsedSec * 1_000L) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("moment_replay_seek_button"),
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Play from ${selected.timestampLabel}",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("Play", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))

                    // Side-by-side 4-channel comparison: Tapped Moment vs. Subject Resting Baseline
                    val baselineLabel = report.baselineSubjectName.ifBlank { "Session" }
                    Text(
                        text = "MOMENT VS. ${baselineLabel.uppercase(Locale.US)} RESTING BASELINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPulse
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MomentCompareMetricTile(
                            title = "Pupil / Gaze",
                            momentValue = String.format(Locale.US, "%+.1f%% • %s", selected.pupilDeltaPercent, selected.gazeZone),
                            baselineValue = String.format(Locale.US, "Base %.2f • %.0f/m", report.baselinePupilRatio, report.baselineBlinkRatePerMin),
                            isElevated = abs(selected.pupilDeltaPercent) >= 7f || !selected.gazeZone.equals("Center", ignoreCase = true),
                            modifier = Modifier.weight(1f)
                        )
                        MomentCompareMetricTile(
                            title = "FACS AU4 / AU24",
                            momentValue = String.format(Locale.US, "%.2f / %.2f", selected.browTension, selected.lipCompression),
                            baselineValue = String.format(Locale.US, "Base %.2f / %.2f", report.baselineBrowTension, report.baselineLipCompression),
                            isElevated = selected.browTension >= 0.48f || selected.lipCompression >= 0.48f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MomentCompareMetricTile(
                            title = "Vocal Pitch / Jitter",
                            momentValue = if (selected.pitchHz > 0f) {
                                String.format(Locale.US, "%.0fHz (%+.0f%%) • %.1f%%", selected.pitchHz, selected.pitchDeltaPercent, selected.vocalJitterPercent)
                            } else {
                                "Silent / Off-Voice"
                            },
                            baselineValue = String.format(Locale.US, "Base %.0f Hz", report.baselineVoicePitchHz),
                            isElevated = abs(selected.pitchDeltaPercent) >= 8f || selected.vocalJitterPercent >= 3.2f,
                            modifier = Modifier.weight(1f)
                        )
                        MomentCompareMetricTile(
                            title = "Breath / Viseme",
                            momentValue = if (selected.breathBpm > 0f) {
                                String.format(Locale.US, "%.0f BPM • %s", selected.breathBpm, selected.visemeState)
                            } else {
                                "Viseme: ${selected.visemeState}"
                            },
                            baselineValue = String.format(Locale.US, "Base %.0f BPM", report.baselineBreathRateBpm),
                            isElevated = selected.visemeState.contains("PRESS", ignoreCase = true) ||
                                (selected.breathBpm > 0f && abs(selected.breathBpm - report.baselineBreathRateBpm) >= 4f),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Live Firebase AI Logic "Compare vs. Baseline" action
                    Button(
                        onClick = { onCompareMomentWithAi(selected) },
                        enabled = comparisonState !is MomentComparisonUiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("moment_ai_compare_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanPulse.copy(alpha = 0.2f),
                            contentColor = CyanPulse
                        ),
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.65f))
                    ) {
                        if (comparisonState is MomentComparisonUiState.Loading &&
                            comparisonState.timestampLabel == selected.timestampLabel
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = CyanPulse
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Comparing ${selected.timestampLabel} vs. baseline…")
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI Compare ${selected.timestampLabel} vs. Baseline")
                        }
                    }

                    AnimatedVisibility(
                        visible = comparisonState is MomentComparisonUiState.Success ||
                            comparisonState is MomentComparisonUiState.Error
                    ) {
                        when (comparisonState) {
                            is MomentComparisonUiState.Success -> {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = CyanPulse.copy(alpha = 0.08f),
                                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("moment_ai_comparison_result")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.GraphicEq,
                                                contentDescription = null,
                                                tint = CyanPulse,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "[${comparisonState.timestampLabel}] ${comparisonState.headline}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = CyanPulse,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = comparisonState.baselineComparison,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        comparisonState.keyShiftBullets.forEach { bullet ->
                                            Row(verticalAlignment = Alignment.Top) {
                                                Box(
                                                    modifier = Modifier
                                                        .padding(top = 6.dp)
                                                        .size(5.dp)
                                                        .clip(CircleShape)
                                                        .background(AmberCaution)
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
                            is MomentComparisonUiState.Error -> {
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
    }
}

@Composable
private fun MomentCompareMetricTile(
    title: String,
    momentValue: String,
    baselineValue: String,
    isElevated: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (isElevated) AmberCaution else EmeraldSignal
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (isElevated) 0.55f else 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = momentValue,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = baselineValue,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
