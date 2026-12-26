package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * Selectable visual HUD themes for VeriSense.
 * Defaults to the signature J.A.R.V.I.S. holographic cyan & Stark gold HUD.
 */
enum class AppThemeStyle(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val badgeLabel: String
) {
    JARVIS_HUD(
        id = "jarvis_hud",
        displayName = "J.A.R.V.I.S. HUD",
        subtitle = "Holographic arc-reactor cyan, Stark gold & sapphire visor HUD",
        badgeLabel = "MARK VII"
    ),
    CYBERPUNK_MECHA(
        id = "cyberpunk_mecha",
        displayName = "Cyberpunk Mecha",
        subtitle = "Neon obsidian HUD with cyan & magenta accents",
        badgeLabel = "MECHA"
    ),
    STAR_WARS(
        id = "star_wars",
        displayName = "Galactic Blue",
        subtitle = "Kyber plasma blue & crimson tactical palette",
        badgeLabel = "GALACTIC"
    ),
    STAR_TREK(
        id = "star_trek",
        displayName = "Starship LCARS",
        subtitle = "Starship amber, lavender & telemetry teal console",
        badgeLabel = "LCARS"
    ),
    HACKER(
        id = "hacker",
        displayName = "Matrix Terminal",
        subtitle = "Phosphor green CRT command console palette",
        badgeLabel = "ROOT://"
    );

    val palette: VeriSensePalette
        get() = when (this) {
            JARVIS_HUD -> JarvisHudPalette
            CYBERPUNK_MECHA -> CyberpunkMechaPalette
            STAR_WARS -> StarWarsPalette
            STAR_TREK -> StarTrekPalette
            HACKER -> HackerTerminalPalette
        }

    companion object {
        fun fromId(id: String?): AppThemeStyle {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: JARVIS_HUD
        }
    }
}

data class VeriSensePalette(
    val voidBg: Color,
    val surfaceBg: Color,
    val elevatedBg: Color,
    val borderStroke: Color,
    val primaryAccent: Color,
    val primaryMuted: Color,
    val primaryContainer: Color,
    val secondaryAccent: Color,
    val secondaryContainer: Color,
    val emeraldSignal: Color,
    val emeraldContainer: Color,
    val amberCaution: Color,
    val amberContainer: Color,
    val crimsonAlert: Color,
    val crimsonContainer: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color
) {
    val voidBgArgb: Int get() = voidBg.toArgb()
    val primaryArgb: Int get() = primaryAccent.toArgb()
    val secondaryArgb: Int get() = secondaryAccent.toArgb()
    val emeraldArgb: Int get() = emeraldSignal.toArgb()
    val amberArgb: Int get() = amberCaution.toArgb()
    val crimsonArgb: Int get() = crimsonAlert.toArgb()
}

/**
 * Signature J.A.R.V.I.S. (Iron Man HUD) palette: deep Stark visor sapphire void,
 * glowing holographic arc-reactor cyan, warm titanium-gold secondary accents,
 * and razor-sharp telemetry ice-white typography.
 */
val JarvisHudPalette = VeriSensePalette(
    voidBg = Color(0xFF020812),
    surfaceBg = Color(0xFF071626),
    elevatedBg = Color(0xFF0C223A),
    borderStroke = Color(0xFF174F73),
    primaryAccent = Color(0xFF00E5FF),
    primaryMuted = Color(0xFF00A3C4),
    primaryContainer = Color(0xFF062C42),
    secondaryAccent = Color(0xFFFFB300),
    secondaryContainer = Color(0xFF332304),
    emeraldSignal = Color(0xFF18F2A6),
    emeraldContainer = Color(0xFF063326),
    amberCaution = Color(0xFFFFD54F),
    amberContainer = Color(0xFF362C08),
    crimsonAlert = Color(0xFFFF3B5C),
    crimsonContainer = Color(0xFF3D0C1B),
    textPrimary = Color(0xFFEAF8FF),
    textSecondary = Color(0xFF8AB9D6),
    textTertiary = Color(0xFF4F7B9A)
)

val CyberpunkMechaPalette = VeriSensePalette(
    voidBg = Color(0xFF06050E),
    surfaceBg = Color(0xFF0E0C1D),
    elevatedBg = Color(0xFF17142E),
    borderStroke = Color(0xFF332859),
    primaryAccent = Color(0xFF00F0FF),
    primaryMuted = Color(0xFF0099B8),
    primaryContainer = Color(0xFF072B3B),
    secondaryAccent = Color(0xFFFF2A85),
    secondaryContainer = Color(0xFF3A0B26),
    emeraldSignal = Color(0xFF00FF9D),
    emeraldContainer = Color(0xFF063425),
    amberCaution = Color(0xFFFCEE09),
    amberContainer = Color(0xFF363106),
    crimsonAlert = Color(0xFFFF2A6D),
    crimsonContainer = Color(0xFF3E0A21),
    textPrimary = Color(0xFFF2F6FF),
    textSecondary = Color(0xFFA5B0D6),
    textTertiary = Color(0xFF667099)
)

val StarWarsPalette = VeriSensePalette(
    voidBg = Color(0xFF050810),
    surfaceBg = Color(0xFF0B111F),
    elevatedBg = Color(0xFF131D32),
    borderStroke = Color(0xFF2B436E),
    primaryAccent = Color(0xFF38B6FF),
    primaryMuted = Color(0xFF1E7FB8),
    primaryContainer = Color(0xFF0A2740),
    secondaryAccent = Color(0xFFFF3333),
    secondaryContainer = Color(0xFF3F0C0F),
    emeraldSignal = Color(0xFF3CFF8F),
    emeraldContainer = Color(0xFF093320),
    amberCaution = Color(0xFFFFE81F),
    amberContainer = Color(0xFF383207),
    crimsonAlert = Color(0xFFFF2E2E),
    crimsonContainer = Color(0xFF420A0A),
    textPrimary = Color(0xFFF4F8FF),
    textSecondary = Color(0xFF9DB5DA),
    textTertiary = Color(0xFF647CA3)
)

val StarTrekPalette = VeriSensePalette(
    voidBg = Color(0xFF06060D),
    surfaceBg = Color(0xFF111120),
    elevatedBg = Color(0xFF1C1A32),
    borderStroke = Color(0xFF53437D),
    primaryAccent = Color(0xFFFF9E3D),
    primaryMuted = Color(0xFFC97324),
    primaryContainer = Color(0xFF3A230B),
    secondaryAccent = Color(0xFFB58CFF),
    secondaryContainer = Color(0xFF2B1C4D),
    emeraldSignal = Color(0xFF33E6CC),
    emeraldContainer = Color(0xFF0A332D),
    amberCaution = Color(0xFFFFD166),
    amberContainer = Color(0xFF3B2E0D),
    crimsonAlert = Color(0xFFFF4D5E),
    crimsonContainer = Color(0xFF42101A),
    textPrimary = Color(0xFFFFF8EE),
    textSecondary = Color(0xFFC5B9E0),
    textTertiary = Color(0xFF8375A8)
)

val HackerTerminalPalette = VeriSensePalette(
    voidBg = Color(0xFF020603),
    surfaceBg = Color(0xFF061108),
    elevatedBg = Color(0xFF0C1E10),
    borderStroke = Color(0xFF1D522B),
    primaryAccent = Color(0xFF00FF66),
    primaryMuted = Color(0xFF00B347),
    primaryContainer = Color(0xFF063317),
    secondaryAccent = Color(0xFF7BFF00),
    secondaryContainer = Color(0xFF1C3806),
    emeraldSignal = Color(0xFF00FF9C),
    emeraldContainer = Color(0xFF063623),
    amberCaution = Color(0xFFD9FF00),
    amberContainer = Color(0xFF303805),
    crimsonAlert = Color(0xFFFF3B30),
    crimsonContainer = Color(0xFF3F0D0B),
    textPrimary = Color(0xFFE5FFEA),
    textSecondary = Color(0xFF7FD193),
    textTertiary = Color(0xFF448555)
)

/**
 * Snapshot-backed active theme holder so every screen, overlay, and HUD canvas
 * immediately recomposes when the user switches themes.
 */
object ActiveVeriSenseTheme {
    var style by mutableStateOf(AppThemeStyle.JARVIS_HUD)
    val palette: VeriSensePalette
        get() = style.palette
}

// Dynamic semantic tokens backed by ActiveVeriSenseTheme.palette
val ObsidianVoid: Color get() = ActiveVeriSenseTheme.palette.voidBg
val ObsidianSurface: Color get() = ActiveVeriSenseTheme.palette.surfaceBg
val ObsidianElevated: Color get() = ActiveVeriSenseTheme.palette.elevatedBg
val ObsidianBorder: Color get() = ActiveVeriSenseTheme.palette.borderStroke

val CyanPulse: Color get() = ActiveVeriSenseTheme.palette.primaryAccent
val CyanMuted: Color get() = ActiveVeriSenseTheme.palette.primaryMuted
val CyanContainer: Color get() = ActiveVeriSenseTheme.palette.primaryContainer

val CyberMagenta: Color get() = ActiveVeriSenseTheme.palette.secondaryAccent
val CyberMagentaContainer: Color get() = ActiveVeriSenseTheme.palette.secondaryContainer

val EmeraldSignal: Color get() = ActiveVeriSenseTheme.palette.emeraldSignal
val EmeraldContainer: Color get() = ActiveVeriSenseTheme.palette.emeraldContainer

val AmberCaution: Color get() = ActiveVeriSenseTheme.palette.amberCaution
val AmberContainer: Color get() = ActiveVeriSenseTheme.palette.amberContainer

val CrimsonAlert: Color get() = ActiveVeriSenseTheme.palette.crimsonAlert
val CrimsonContainer: Color get() = ActiveVeriSenseTheme.palette.crimsonContainer

val SlateTextPrimary: Color get() = ActiveVeriSenseTheme.palette.textPrimary
val SlateTextSecondary: Color get() = ActiveVeriSenseTheme.palette.textSecondary
val SlateTextTertiary: Color get() = ActiveVeriSenseTheme.palette.textTertiary
