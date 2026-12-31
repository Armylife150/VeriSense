package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.model.TelemetrySeriesPoint
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun PolygraphOscilloscope(
    series: List<TelemetrySeriesPoint>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "NEURAL POLYGRAPH TRACE",
                style = MaterialTheme.typography.labelSmall,
                color = CyanPulse
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot("PUPIL", CyanPulse)
                LegendDot("VOICE", EmeraldSignal)
                LegendDot("BREATH", AmberCaution)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
        ) {
            val w = size.width
            val h = size.height
            val midY = h / 2f

            // Precision illuminated grid lines
            for (row in 1..3) {
                val y = (h / 4f) * row
                drawLine(
                    color = ObsidianBorder.copy(alpha = if (row == 2) 0.7f else 0.35f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = if (row == 2) 1.4f else 1f
                )
            }
            for (col in 1..7) {
                val x = (w / 8f) * col
                drawLine(
                    color = ObsidianBorder.copy(alpha = 0.25f),
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = 1f
                )
            }

            if (series.size < 2) return@Canvas
            val stepX = (w - 8f) / (series.size - 1).toFloat()

            fun drawGlowingTrace(color: Color, strokeWidth: Float, selector: (TelemetrySeriesPoint) -> Float) {
                val path = Path()
                var lastOffset = Offset.Zero
                series.forEachIndexed { idx, pt ->
                    val x = idx * stepX
                    val y = (midY - (selector(pt).coerceIn(-1f, 1f) * (h * 0.42f))).coerceIn(6f, h - 6f)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    lastOffset = Offset(x, y)
                }
                // Outer holographic bloom pass
                drawPath(
                    path = path,
                    color = color.copy(alpha = 0.22f),
                    style = Stroke(width = strokeWidth * 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Crisp core trace
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Glowing live telemetry lead cursor
                drawCircle(color = color.copy(alpha = 0.35f), radius = 7f, center = lastOffset)
                drawCircle(color = color, radius = 3.2f, center = lastOffset)
            }

            drawGlowingTrace(AmberCaution.copy(alpha = 0.85f), 2.0f) { it.breathWaveNorm }
            drawGlowingTrace(EmeraldSignal.copy(alpha = 0.92f), 2.4f) { it.voiceStrainNorm }
            drawGlowingTrace(CyanPulse, 2.8f) { it.pupilDeltaNorm }

            // Idea 2: Question-Synced Timeline Bookmark pins directly on the oscilloscope trace
            series.forEachIndexed { idx, pt ->
                if (pt.isBookmarked) {
                    val x = idx * stepX
                    drawLine(
                        color = AmberCaution.copy(alpha = 0.9f),
                        start = Offset(x, 4f),
                        end = Offset(x, h - 4f),
                        strokeWidth = 2.2f
                    )
                    drawCircle(
                        color = AmberCaution.copy(alpha = 0.32f),
                        radius = 8f,
                        center = Offset(x, 8f)
                    )
                    drawCircle(
                        color = AmberCaution,
                        radius = 4f,
                        center = Offset(x, 8f)
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier = Modifier.size(7.dp)) {
            drawCircle(color = color)
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

@Composable
fun VoiceWaveformStrip(
    samples: List<Float>,
    isVoiceActive: Boolean,
    modifier: Modifier = Modifier
) {
    val barColor = if (isVoiceActive) EmeraldSignal else CyanPulse.copy(alpha = 0.5f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        if (samples.isEmpty()) return@Canvas
        val barWidth = (size.width / samples.size) * 0.58f
        val gap = size.width / samples.size
        val midY = size.height / 2f

        samples.forEachIndexed { index, amp ->
            val halfH = ((amp.coerceIn(0.06f, 1f)) * midY * 0.92f).coerceAtLeast(2f)
            val x = index * gap + (gap - barWidth) / 2f
            drawLine(
                color = barColor.copy(alpha = 0.25f),
                start = Offset(x, midY - halfH),
                end = Offset(x, midY + halfH),
                strokeWidth = (barWidth * 2.1f).coerceAtLeast(3f),
                cap = StrokeCap.Round
            )
            drawLine(
                color = barColor,
                start = Offset(x, midY - halfH),
                end = Offset(x, midY + halfH),
                strokeWidth = barWidth.coerceAtLeast(2f),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun StressIndexArcGauge(
    score: Int,
    verdictBand: String,
    modifier: Modifier = Modifier
) {
    val clamped = score.coerceIn(0, 100)
    val animatedSweep by animateFloatAsState(
        targetValue = (clamped / 100f) * 240f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 220f),
        label = "stress_gauge_sweep"
    )
    val scoreColor = when {
        clamped >= 70 -> CrimsonAlert
        clamped >= 45 -> AmberCaution
        else -> EmeraldSignal
    }

    Box(
        modifier = modifier.size(204.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(196.dp)) {
            val strokePx = 14.dp.toPx()
            val inset = 18.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerTickR = size.width / 2f - 2.dp.toPx()
            val innerTickR = size.width / 2f - 9.dp.toPx()

            // Radial futuristic calibration tick marks along 240-deg arc
            for (i in 0..32) {
                val deg = 150.0 + (240.0 * i / 32.0)
                val rad = Math.toRadians(deg)
                val isMajor = i % 4 == 0
                val r0 = if (isMajor) innerTickR - 2.dp.toPx() else innerTickR + 1.dp.toPx()
                drawLine(
                    color = if (isMajor) CyanPulse.copy(alpha = 0.6f) else ObsidianBorder.copy(alpha = 0.65f),
                    start = Offset(center.x + (cos(rad) * r0).toFloat(), center.y + (sin(rad) * r0).toFloat()),
                    end = Offset(center.x + (cos(rad) * outerTickR).toFloat(), center.y + (sin(rad) * outerTickR).toFloat()),
                    strokeWidth = if (isMajor) 2.2f else 1.2f
                )
            }

            // Track arc
            drawArc(
                color = ObsidianBorder.copy(alpha = 0.55f),
                startAngle = 150f,
                sweepAngle = 240f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Outer bloom glow arc
            drawArc(
                color = scoreColor.copy(alpha = 0.22f),
                startAngle = 150f,
                sweepAngle = animatedSweep.coerceAtLeast(4f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx * 1.9f, cap = StrokeCap.Round)
            )

            // Crisp active seamless cyberpunk gradient arc (left=low to right=high)
            drawArc(
                brush = Brush.horizontalGradient(
                    colors = listOf(EmeraldSignal, CyanPulse, AmberCaution, CyberMagenta, CrimsonAlert)
                ),
                startAngle = 150f,
                sweepAngle = animatedSweep.coerceAtLeast(4f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$clamped",
                style = MaterialTheme.typography.displaySmall,
                color = scoreColor
            )
            Text(
                text = "STRESS INDEX / 100",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = verdictBand.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = scoreColor
            )
        }
    }
}
