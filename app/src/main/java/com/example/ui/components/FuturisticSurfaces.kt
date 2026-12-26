package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val HoloCardShape = CutCornerShape(
    topStart = 16.dp,
    topEnd = 4.dp,
    bottomEnd = 16.dp,
    bottomStart = 4.dp
)

val HoloButtonShape = CutCornerShape(
    topStart = 12.dp,
    topEnd = 3.dp,
    bottomEnd = 12.dp,
    bottomStart = 3.dp
)

/**
 * Animated J.A.R.V.I.S. / Stark-inspired holographic Arc-Reactor telemetry ring emblem.
 */
@Composable
fun JarvisArcReactorEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    primaryColor: Color = CyanPulse,
    secondaryColor: Color = CyberMagenta,
    animated: Boolean = true
) {
    val outerAngle: Float
    val innerAngle: Float
    val corePulse: Float
    if (animated) {
        val transition = rememberInfiniteTransition(label = "jarvis_arc_reactor")
        outerAngle = transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "arc_outer_rot"
        ).value
        innerAngle = transition.animateFloat(
            initialValue = 360f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 7_500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "arc_inner_rot"
        ).value
        corePulse = transition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "arc_core_pulse"
        ).value
    } else {
        outerAngle = 0f
        innerAngle = 0f
        corePulse = 0.9f
    }

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val center = Offset(cx, cy)
        val r = (this.size.minDimension / 2f) * 0.92f

        // Soft holographic outer bloom
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryColor.copy(alpha = 0.32f * corePulse), Color.Transparent),
                center = center,
                radius = r * 1.12f
            ),
            radius = r * 1.12f,
            center = center
        )

        // Outer rotating segmented arc-reactor ring
        rotate(degrees = outerAngle, pivot = center) {
            val outerStroke = Stroke(width = (r * 0.13f).coerceAtLeast(1.8f), cap = StrokeCap.Butt)
            val arcSize = Size(r * 1.84f, r * 1.84f)
            val topLeft = Offset(cx - r * 0.92f, cy - r * 0.92f)
            for (seg in 0 until 3) {
                drawArc(
                    color = primaryColor.copy(alpha = 0.92f),
                    startAngle = seg * 120f + 12f,
                    sweepAngle = 86f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = outerStroke
                )
            }
        }

        // Counter-rotating Stark gold telemetry ring
        rotate(degrees = innerAngle, pivot = center) {
            val midR = r * 0.64f
            drawCircle(
                color = secondaryColor.copy(alpha = 0.85f),
                radius = midR,
                center = center,
                style = Stroke(
                    width = (r * 0.09f).coerceAtLeast(1.4f),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.36f, r * 0.24f))
                )
            )
        }

        // Inner bright reactor core
        drawCircle(
            color = primaryColor.copy(alpha = 0.26f),
            radius = r * 0.38f,
            center = center
        )
        drawCircle(
            color = primaryColor.copy(alpha = 0.96f * corePulse),
            radius = r * 0.24f,
            center = center
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.92f),
            radius = r * 0.10f,
            center = center
        )
    }
}

/**
 * Full-screen J.A.R.V.I.S. holographic visor HUD backdrop with subtle rotating
 * concentric telemetry rings, compass degree ticks, precision grid, and side altitude rails.
 */
@Composable
fun FuturisticBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "jarvis_hud_backdrop")
    val ringRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 48_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "jarvis_ring_rot"
    )
    val counterRotation by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 34_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "jarvis_counter_rot"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .drawBehind {
                // J.A.R.V.I.S. holographic arc-cyan & Stark-gold radial visor glow fields
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(CyanPulse.copy(alpha = 0.15f), Color.Transparent),
                        center = Offset(size.width * 0.50f, size.height * 0.18f),
                        radius = size.maxDimension * 0.62f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(CyberMagenta.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.86f),
                        radius = size.maxDimension * 0.52f
                    )
                )

                // Precision J.A.R.V.I.S. holographic coordinate grid
                val step = 38.dp.toPx()
                val gridColor = ObsidianBorder.copy(alpha = 0.22f)
                var x = 0f
                while (x <= size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.9f)
                    x += step
                }
                var y = 0f
                while (y <= size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.9f)
                    y += step
                }

                // Concentric J.A.R.V.I.S. holographic HUD rings centered in upper-mid viewport
                val hudCenter = Offset(size.width * 0.5f, size.height * 0.30f)
                val baseRadius = size.minDimension * 0.44f

                rotate(degrees = ringRotation, pivot = hudCenter) {
                    // Outer segmented cyan telemetry arc
                    val outerR = baseRadius * 1.08f
                    val arcTopLeft = Offset(hudCenter.x - outerR, hudCenter.y - outerR)
                    val arcSize = Size(outerR * 2f, outerR * 2f)
                    for (seg in 0 until 4) {
                        drawArc(
                            color = CyanPulse.copy(alpha = 0.12f),
                            startAngle = seg * 90f + 10f,
                            sweepAngle = 56f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = 2.0f)
                        )
                    }
                    // Precision radial compass degree ticks (24 ticks)
                    for (t in 0 until 24) {
                        val rad = (t * 15.0) * PI / 180.0
                        val inner = baseRadius * (if (t % 3 == 0) 0.86f else 0.91f)
                        val outer = baseRadius * 0.96f
                        drawLine(
                            color = (if (t % 6 == 0) CyberMagenta else CyanPulse).copy(alpha = 0.14f),
                            start = Offset(
                                hudCenter.x + (cos(rad) * inner).toFloat(),
                                hudCenter.y + (sin(rad) * inner).toFloat()
                            ),
                            end = Offset(
                                hudCenter.x + (cos(rad) * outer).toFloat(),
                                hudCenter.y + (sin(rad) * outer).toFloat()
                            ),
                            strokeWidth = if (t % 3 == 0) 1.6f else 1.0f
                        )
                    }
                }

                rotate(degrees = counterRotation, pivot = hudCenter) {
                    drawCircle(
                        color = CyberMagenta.copy(alpha = 0.11f),
                        radius = baseRadius * 0.68f,
                        center = hudCenter,
                        style = Stroke(
                            width = 1.4f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f))
                        )
                    )
                    drawCircle(
                        color = CyanPulse.copy(alpha = 0.08f),
                        radius = baseRadius * 0.44f,
                        center = hudCenter,
                        style = Stroke(width = 1.0f)
                    )
                }

                // Side visor altitude/telemetry ticks (left Cyan, right Stark Gold)
                val railInset = 6.dp.toPx()
                val tickStep = 28.dp.toPx()
                var ty = size.height * 0.10f
                var idx = 0
                while (ty <= size.height * 0.90f) {
                    val len = if (idx % 3 == 0) 10.dp.toPx() else 5.dp.toPx()
                    drawLine(
                        color = CyanPulse.copy(alpha = 0.18f),
                        start = Offset(railInset, ty),
                        end = Offset(railInset + len, ty),
                        strokeWidth = 1.3f
                    )
                    drawLine(
                        color = CyberMagenta.copy(alpha = 0.16f),
                        start = Offset(size.width - railInset - len, ty),
                        end = Offset(size.width - railInset, ty),
                        strokeWidth = 1.3f
                    )
                    ty += tickStep
                    idx++
                }
            },
        content = content
    )
}

/**
 * Stark J.A.R.V.I.S. holographic glass telemetry panel with glowing corner L-brackets
 * and crisp upper/lower micro-accent hairlines.
 */
@Composable
fun HoloPanel(
    modifier: Modifier = Modifier,
    accent: Color = CyanPulse,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val bracketColor = accent.copy(alpha = 0.92f)
    val secondaryHighlight = CyberMagenta.copy(alpha = 0.55f)

    Surface(
        modifier = modifier.drawWithContent {
            drawContent()
            // Precision J.A.R.V.I.S. corner L-brackets
            val len = 14.dp.toPx()
            val stroke = 2.0.dp.toPx()
            val inset = 2.dp.toPx()
            // Top-right crisp bracket
            drawLine(bracketColor, Offset(size.width - len - inset, inset), Offset(size.width - inset, inset), stroke)
            drawLine(bracketColor, Offset(size.width - inset, inset), Offset(size.width - inset, len + inset), stroke)
            // Bottom-left crisp bracket
            drawLine(secondaryHighlight, Offset(inset, size.height - len - inset), Offset(inset, size.height - inset), stroke)
            drawLine(secondaryHighlight, Offset(inset, size.height - inset), Offset(len + inset, size.height - inset), stroke)
        },
        shape = HoloCardShape,
        color = ObsidianSurface.copy(alpha = 0.88f),
        border = BorderStroke(
            width = 1.1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.82f),
                    ObsidianBorder.copy(alpha = 0.55f),
                    CyberMagenta.copy(alpha = 0.52f)
                )
            )
        )
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.10f),
                            Color.Transparent,
                            CyberMagenta.copy(alpha = 0.04f)
                        )
                    )
                )
        ) {
            // Holographic upper telemetry hairline
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.95f),
                                accent.copy(alpha = 0.25f),
                                CyberMagenta.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}
