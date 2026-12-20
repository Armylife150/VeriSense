package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid

val HoloCardShape = CutCornerShape(
    topStart = 20.dp,
    topEnd = 4.dp,
    bottomEnd = 20.dp,
    bottomStart = 4.dp
)

val HoloButtonShape = CutCornerShape(
    topStart = 14.dp,
    topEnd = 3.dp,
    bottomEnd = 14.dp,
    bottomStart = 3.dp
)

@Composable
fun FuturisticBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .drawBehind {
                // Dual-tone Cyberpunk Night-City neon glow fields (Cyan + Hot Magenta)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(CyanPulse.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.08f),
                        radius = size.maxDimension * 0.62f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(CyberMagenta.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.84f),
                        radius = size.maxDimension * 0.62f
                    )
                )

                // Precision cyberpunk coordinate grid
                val step = 34.dp.toPx()
                val gridColor = ObsidianBorder.copy(alpha = 0.28f)
                var x = 0f
                while (x <= size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y <= size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }

                // Subtle horizontal CRT scanlines
                val scanStep = 6.dp.toPx()
                val scanColor = Color.Black.copy(alpha = 0.14f)
                var sy = 0f
                while (sy <= size.height) {
                    drawLine(scanColor, Offset(0f, sy), Offset(size.width, sy), strokeWidth = 1f)
                    sy += scanStep
                }

                // Outer edge cyber data-bus rails
                val railInset = 5.dp.toPx()
                drawLine(
                    color = CyanPulse.copy(alpha = 0.18f),
                    start = Offset(railInset, size.height * 0.08f),
                    end = Offset(railInset, size.height * 0.92f),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = CyberMagenta.copy(alpha = 0.18f),
                    start = Offset(size.width - railInset, size.height * 0.08f),
                    end = Offset(size.width - railInset, size.height * 0.92f),
                    strokeWidth = 1.5f
                )
            },
        content = content
    )
}

@Composable
fun HoloPanel(
    modifier: Modifier = Modifier,
    accent: Color = CyanPulse,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = HoloCardShape,
        color = ObsidianSurface.copy(alpha = 0.90f),
        border = BorderStroke(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.85f),
                    ObsidianBorder.copy(alpha = 0.65f),
                    CyberMagenta.copy(alpha = 0.55f)
                )
            )
        )
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.09f),
                            Color.Transparent,
                            CyberMagenta.copy(alpha = 0.05f)
                        )
                    )
                )
        ) {
            // Neon cyberpunk top header rail
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.9f),
                                accent.copy(alpha = 0.2f),
                                CyberMagenta.copy(alpha = 0.7f)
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
