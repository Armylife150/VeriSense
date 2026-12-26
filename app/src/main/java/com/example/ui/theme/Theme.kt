package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

fun buildVeriSenseColorScheme(style: AppThemeStyle): ColorScheme {
    val p = style.palette
    return darkColorScheme(
        primary = p.primaryAccent,
        onPrimary = p.voidBg,
        primaryContainer = p.primaryContainer,
        onPrimaryContainer = p.primaryAccent,
        secondary = p.emeraldSignal,
        onSecondary = p.voidBg,
        secondaryContainer = p.emeraldContainer,
        onSecondaryContainer = p.emeraldSignal,
        tertiary = p.secondaryAccent,
        onTertiary = p.voidBg,
        tertiaryContainer = p.secondaryContainer,
        onTertiaryContainer = p.secondaryAccent,
        error = p.crimsonAlert,
        onError = p.textPrimary,
        errorContainer = p.crimsonContainer,
        onErrorContainer = p.crimsonAlert,
        background = p.voidBg,
        onBackground = p.textPrimary,
        surface = p.surfaceBg,
        onSurface = p.textPrimary,
        surfaceVariant = p.elevatedBg,
        onSurfaceVariant = p.textSecondary,
        outline = p.borderStroke,
        outlineVariant = p.textTertiary
    )
}

fun buildVeriSenseShapes(style: AppThemeStyle): Shapes {
    return when (style) {
        AppThemeStyle.JARVIS_HUD -> Shapes(
            small = CutCornerShape(6.dp),
            medium = CutCornerShape(10.dp),
            large = CutCornerShape(14.dp),
            extraLarge = CutCornerShape(18.dp)
        )
        AppThemeStyle.CYBERPUNK_MECHA -> Shapes(
            small = CutCornerShape(topStart = 8.dp, topEnd = 2.dp, bottomEnd = 8.dp, bottomStart = 2.dp),
            medium = CutCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomEnd = 14.dp, bottomStart = 4.dp),
            large = CutCornerShape(topStart = 20.dp, topEnd = 4.dp, bottomEnd = 20.dp, bottomStart = 4.dp),
            extraLarge = CutCornerShape(topStart = 24.dp, topEnd = 6.dp, bottomEnd = 24.dp, bottomStart = 6.dp)
        )
        AppThemeStyle.STAR_WARS -> Shapes(
            small = CutCornerShape(6.dp),
            medium = CutCornerShape(10.dp),
            large = CutCornerShape(14.dp),
            extraLarge = CutCornerShape(18.dp)
        )
        AppThemeStyle.STAR_TREK -> Shapes(
            small = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 6.dp, bottomEnd = 6.dp),
            medium = RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 8.dp, bottomEnd = 8.dp),
            large = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 10.dp, bottomEnd = 10.dp),
            extraLarge = RoundedCornerShape(32.dp)
        )
        AppThemeStyle.HACKER -> Shapes(
            small = RoundedCornerShape(2.dp),
            medium = RoundedCornerShape(3.dp),
            large = RoundedCornerShape(4.dp),
            extraLarge = RoundedCornerShape(4.dp)
        )
    }
}

@Composable
fun VeriSenseTheme(
    themeStyle: AppThemeStyle = ActiveVeriSenseTheme.style,
    content: @Composable () -> Unit
) {
    if (ActiveVeriSenseTheme.style != themeStyle) {
        ActiveVeriSenseTheme.style = themeStyle
    }
    MaterialTheme(
        colorScheme = buildVeriSenseColorScheme(themeStyle),
        typography = VeriSenseTypography,
        shapes = buildVeriSenseShapes(themeStyle),
        content = content
    )
}
