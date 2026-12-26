package com.example.ui.components

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ai.LocalAiConfig
import com.example.ai.LocalAiConnectionResult
import com.example.ai.LocalAiCoPilot
import com.example.ai.LocalAiMode
import com.example.audio.MechaSoundEffect
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AppThemeStyle
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateTextSecondary
import com.example.viewmodel.MAX_SCAN_DURATION_SEC
import com.example.viewmodel.MIN_SCAN_DURATION_SEC
import kotlin.math.roundToInt

private val DURATION_PRESETS = listOf(
    30 to "30s",
    60 to "1m",
    120 to "2m",
    180 to "3m",
    300 to "5m"
)

fun formatDurationHuman(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val mins = clamped / 60
    val secs = clamped % 60
    return when {
        mins == 0 -> "${secs}s"
        secs == 0 -> "${mins}m"
        else -> "${mins}m ${secs}s"
    }
}

fun formatDurationClock(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val mins = clamped / 60
    val secs = clamped % 60
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    liveScanDurationSec: Int,
    isScanRunning: Boolean,
    useFrontCamera: Boolean,
    showEyeReticle: Boolean,
    soundEnabled: Boolean,
    voiceBriefingsEnabled: Boolean = true,
    selectedTheme: AppThemeStyle = AppThemeStyle.JARVIS_HUD,
    showLiveFaceLabels: Boolean = true,
    localAiConfig: LocalAiConfig = LocalAiConfig(),
    isTestingLocalAi: Boolean = false,
    localAiTestResult: LocalAiConnectionResult? = null,
    onSelectTheme: (AppThemeStyle) -> Unit = {},
    onPreviewThemeSound: () -> Unit = {},
    onPlaySoundboardEffect: (MechaSoundEffect) -> Unit = { onPreviewThemeSound() },
    onToggleVoiceBriefings: () -> Unit = {},
    onPreviewVoiceBriefing: () -> Unit = {},
    onToggleLiveFaceLabels: () -> Unit = {},
    onUpdateLocalAiConfig: (LocalAiConfig) -> Unit = {},
    onTestLocalAi: () -> Unit = {},
    onUpdateDuration: (Int) -> Unit,
    onToggleCamera: () -> Unit,
    onToggleEyeReticle: () -> Unit,
    onToggleSoundEffects: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val safeDuration = liveScanDurationSec.coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
    var modelFileError by remember { mutableStateOf<String?>(null) }

    // Zero-permission SAF document picker for optional local model file attachment (.gguf / .task / .litertlm / .tflite)
    val modelFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var resolvedName = uri.lastPathSegment?.substringAfterLast('/') ?: "local_model.gguf"
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = c.getString(idx)
                            if (!name.isNullOrBlank()) resolvedName = name
                        }
                    }
                }
            } catch (_: Exception) {
            }
            if (!LocalAiCoPilot.isValidModelFileName(resolvedName)) {
                modelFileError = "Select a model data file (.gguf, .task, .litertlm, .tflite, .bin, or .onnx)."
            } else {
                modelFileError = null
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                onUpdateLocalAiConfig(
                    localAiConfig.copy(
                        enabled = true,
                        localModelFileName = resolvedName.take(180),
                        localModelUri = uri.toString().take(400)
                    )
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("settings_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.2.dp, CyanPulse.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = null,
                            tint = CyanPulse,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "J.A.R.V.I.S. HUD • SOUNDBOARD • LOCAL AI • TIMING",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanPulse
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_settings_icon_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.settings_close),
                            tint = SlateTextSecondary
                        )
                    }
                }

                // =============================================================
                // SECTION 1: HIGH-TECH J.A.R.V.I.S. SOUNDBOARD
                // =============================================================
                HoloPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("high_tech_soundboard_panel"),
                    accent = CyanPulse,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    tint = CyanPulse,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "High-Tech HUD Soundboard",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "TAP ANY PAD TO TRIGGER J.A.R.V.I.S. SFX",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanPulse
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onPreviewThemeSound,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("preview_theme_sound_button"),
                                shape = HoloButtonShape,
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.65f))
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Test high-tech soundboard audio",
                                    tint = CyanPulse,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Test",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyanPulse
                                )
                            }
                        }

                        // 2-column tactile high-tech soundboard pad grid
                        val soundEffects = MechaSoundEffect.entries
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            soundEffects.chunked(2).forEach { rowPair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowPair.forEach { effect ->
                                        val padAccent = when (effect) {
                                            MechaSoundEffect.VERDICT_TRUTH,
                                            MechaSoundEffect.CALIBRATION_LOCK -> EmeraldSignal
                                            MechaSoundEffect.VERDICT_LIE_ALERT -> CrimsonAlert
                                            MechaSoundEffect.TRANSFORM_EXPAND,
                                            MechaSoundEffect.ANALYZE_DEPLOY -> CyberMagenta
                                            else -> CyanPulse
                                        }
                                        OutlinedButton(
                                            onClick = { onPlaySoundboardEffect(effect) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("soundboard_pad_${effect.name.lowercase()}"),
                                            shape = HoloButtonShape,
                                            border = BorderStroke(1.dp, padAccent.copy(alpha = 0.65f)),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = padAccent.copy(alpha = 0.10f),
                                                contentColor = padAccent
                                            )
                                        ) {
                                            Text(
                                                text = effect.displayLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (rowPair.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // SECTION 2: VISUAL HUD INTERFACE THEME
                // =============================================================
                HoloPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("theme_selector_panel"),
                    accent = CyberMagenta,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = null,
                                tint = CyberMagenta,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "HUD Visual Interface",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppThemeStyle.entries.forEach { theme ->
                                val isSelected = theme == selectedTheme
                                val p = theme.palette
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) p.primaryContainer.copy(alpha = 0.72f) else ObsidianVoid.copy(alpha = 0.75f),
                                    border = BorderStroke(
                                        width = if (isSelected) 1.6.dp else 1.dp,
                                        color = if (isSelected) p.primaryAccent else ObsidianBorder.copy(alpha = 0.75f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("theme_card_${theme.id}")
                                        .clickable { onSelectTheme(theme) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // Color swatch trio previewing the theme's signature accents
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(CircleShape)
                                                    .background(p.primaryAccent)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(CircleShape)
                                                    .background(p.secondaryAccent)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(CircleShape)
                                                    .background(p.emeraldSignal)
                                            )
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = theme.displayName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isSelected) p.primaryAccent else MaterialTheme.colorScheme.onSurface
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = p.primaryAccent.copy(alpha = 0.16f)
                                                ) {
                                                    Text(
                                                        text = theme.badgeLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = p.primaryAccent,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = theme.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = "Selected theme",
                                                tint = p.primaryAccent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // SECTION 2: LOCAL AI CO-PILOT (HAND-IN-HAND WITH GEMINI)
                // =============================================================
                HoloPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("local_ai_settings_panel"),
                    accent = EmeraldSignal,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Memory,
                                    contentDescription = null,
                                    tint = EmeraldSignal,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "Local AI Co-Pilot (Dual-AI)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "WORKS HAND-IN-HAND WITH GEMINI",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldSignal
                                    )
                                }
                            }
                            Switch(
                                checked = localAiConfig.enabled,
                                onCheckedChange = { enabled ->
                                    onUpdateLocalAiConfig(localAiConfig.copy(enabled = enabled))
                                },
                                modifier = Modifier.testTag("local_ai_enable_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianVoid,
                                    checkedTrackColor = EmeraldSignal,
                                    uncheckedTrackColor = ObsidianElevated
                                )
                            )
                        }

                        Text(
                            text = "Pair a local AI model alongside VeriSense's cloud Gemini engine. Your local model independently evaluates eye, lip, and voice biometrics, then cross-checks with Gemini for a stronger Dual-AI verdict.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (localAiConfig.enabled) {
                            // Mode selector chips
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LocalAiMode.entries.forEach { mode ->
                                    val selected = localAiConfig.mode == mode
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onUpdateLocalAiConfig(localAiConfig.copy(mode = mode)) },
                                        modifier = Modifier.testTag("local_ai_mode_${mode.id}"),
                                        label = {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = EmeraldSignal.copy(alpha = 0.22f),
                                            selectedLabelColor = EmeraldSignal,
                                            containerColor = ObsidianElevated,
                                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }

                            if (localAiConfig.mode == LocalAiMode.ON_DEVICE_HYBRID) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ObsidianVoid.copy(alpha = 0.75f),
                                    border = BorderStroke(1.dp, ObsidianBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (localAiConfig.localModelFileName.isNotBlank()) {
                                                "Attached Model: ${localAiConfig.localModelFileName}"
                                            } else {
                                                "Built-in On-Device Biometric Co-Pilot active (optional: attach a .gguf, .task, .litertlm, or .tflite model file)."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (localAiConfig.localModelFileName.isNotBlank()) EmeraldSignal else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { modelFilePicker.launch(arrayOf("*/*")) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("attach_local_model_button"),
                                                shape = HoloButtonShape,
                                                border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.6f))
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.AttachFile,
                                                    contentDescription = null,
                                                    tint = EmeraldSignal,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (localAiConfig.localModelFileName.isBlank()) "Select Model File" else "Change File",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = EmeraldSignal
                                                )
                                            }
                                            if (localAiConfig.localModelFileName.isNotBlank()) {
                                                OutlinedButton(
                                                    onClick = {
                                                        onUpdateLocalAiConfig(
                                                            localAiConfig.copy(localModelFileName = "", localModelUri = "")
                                                        )
                                                    },
                                                    modifier = Modifier
                                                        .height(48.dp)
                                                        .testTag("clear_local_model_button"),
                                                    shape = HoloButtonShape,
                                                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f))
                                                ) {
                                                    Text(
                                                        text = "Remove",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = CrimsonAlert
                                                    )
                                                }
                                            }
                                        }
                                        val fileErrorText = modelFileError
                                        if (!fileErrorText.isNullOrBlank()) {
                                            Text(
                                                text = fileErrorText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = CrimsonAlert
                                            )
                                        }
                                    }
                                }
                            } else {
                                // Local Server (Ollama / LM Studio / LocalAI / OpenAI-compatible)
                                val urlError = LocalAiCoPilot.validateEndpointUrl(localAiConfig.endpointUrl)
                                OutlinedTextField(
                                    value = localAiConfig.endpointUrl,
                                    onValueChange = { url ->
                                        onUpdateLocalAiConfig(localAiConfig.copy(endpointUrl = url.take(300)))
                                    },
                                    label = { Text("Local AI Endpoint URL (Ollama / OpenAI)") },
                                    placeholder = { Text("http://127.0.0.1:11434/v1/chat/completions") },
                                    singleLine = true,
                                    isError = urlError != null,
                                    supportingText = if (urlError != null) {
                                        { Text(urlError, color = CrimsonAlert) }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("local_ai_endpoint_input"),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmeraldSignal,
                                        unfocusedBorderColor = ObsidianBorder,
                                        focusedLabelColor = EmeraldSignal
                                    )
                                )
                                OutlinedTextField(
                                    value = localAiConfig.modelName,
                                    onValueChange = { name ->
                                        onUpdateLocalAiConfig(localAiConfig.copy(modelName = name.take(80)))
                                    },
                                    label = { Text("Local Model Name") },
                                    placeholder = { Text("gemma3:4b or llama3.2:3b") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("local_ai_model_input"),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmeraldSignal,
                                        unfocusedBorderColor = ObsidianBorder,
                                        focusedLabelColor = EmeraldSignal
                                    )
                                )
                            }

                            Button(
                                onClick = onTestLocalAi,
                                enabled = !isTestingLocalAi,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("test_local_ai_button"),
                                shape = HoloButtonShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldSignal,
                                    contentColor = ObsidianVoid
                                )
                            ) {
                                if (isTestingLocalAi) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = ObsidianVoid
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Testing Local AI…", fontWeight = FontWeight.Bold)
                                } else {
                                    Text("Verify Local AI Co-Pilot", fontWeight = FontWeight.Bold)
                                }
                            }

                            if (localAiTestResult != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = (if (localAiTestResult.success) EmeraldSignal else AmberCaution).copy(alpha = 0.14f),
                                    border = BorderStroke(
                                        1.dp,
                                        (if (localAiTestResult.success) EmeraldSignal else AmberCaution).copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("local_ai_test_status")
                                ) {
                                    Text(
                                        text = localAiTestResult.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // SECTION 3: LIVE TEST DURATION (30s MIN TO 5m MAX)
                // =============================================================
                HoloPanel(
                    modifier = Modifier.fillMaxWidth(),
                    accent = CyanPulse,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = CyanPulse,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.settings_live_duration_label),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = CyanPulse.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = formatDurationHuman(safeDuration),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = CyanPulse,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("settings_duration_value")
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.settings_live_duration_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Slider(
                            value = safeDuration.toFloat(),
                            onValueChange = { raw ->
                                val snapped = ((raw / 15f).roundToInt() * 15)
                                    .coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
                                onUpdateDuration(snapped)
                            },
                            valueRange = MIN_SCAN_DURATION_SEC.toFloat()..MAX_SCAN_DURATION_SEC.toFloat(),
                            steps = ((MAX_SCAN_DURATION_SEC - MIN_SCAN_DURATION_SEC) / 15) - 1,
                            enabled = !isScanRunning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scan_duration_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = CyanPulse,
                                activeTrackColor = CyanPulse,
                                inactiveTrackColor = ObsidianElevated
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Min: 30s",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldSignal
                            )
                            Text(
                                text = "Max: 5m (300s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberMagenta
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DURATION_PRESETS.forEach { (sec, label) ->
                                val selected = safeDuration == sec
                                FilterChip(
                                    selected = selected,
                                    enabled = !isScanRunning,
                                    onClick = { onUpdateDuration(sec) },
                                    modifier = Modifier.testTag("duration_preset_$sec"),
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyanPulse.copy(alpha = 0.22f),
                                        selectedLabelColor = CyanPulse,
                                        containerColor = ObsidianElevated,
                                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }

                        if (isScanRunning) {
                            Text(
                                text = "Finish or cancel the active live scan to change duration.",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberCaution
                            )
                        }
                    }
                }

                HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))

                // =============================================================
                // SECTION 4: SCANNER, HUD & AUDIO PREFERENCES
                // =============================================================
                SettingsToggleRow(
                    icon = Icons.Filled.Cameraswitch,
                    title = "Interview Camera (Rear Lens)",
                    subtitle = if (!useFrontCamera) "Rear lens active — faces the person being interviewed" else "Front selfie lens active",
                    checked = !useFrontCamera,
                    onCheckedChange = { onToggleCamera() },
                    tag = "settings_rear_camera_switch"
                )

                SettingsToggleRow(
                    icon = Icons.Filled.Visibility,
                    title = "Live Face & Lip-Reading Mesh HUD",
                    subtitle = "Draws real-time face contours, pupil reticles, and inner-lip trace",
                    checked = showEyeReticle,
                    onCheckedChange = { onToggleEyeReticle() },
                    tag = "settings_hud_switch"
                )

                SettingsToggleRow(
                    icon = Icons.Filled.Psychology,
                    title = "Live \"AI Seeing\" & Outcome Labels",
                    subtitle = "Shows real-time cues and probable Truth/Lie estimate while scanning",
                    checked = showLiveFaceLabels,
                    onCheckedChange = { onToggleLiveFaceLabels() },
                    tag = "settings_live_labels_switch"
                )

                SettingsToggleRow(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    title = "High-Tech HUD Soundboard",
                    subtitle = "Futuristic J.A.R.V.I.S. scan lock, telemetry ping, and alert soundboard cues",
                    checked = soundEnabled,
                    onCheckedChange = { onToggleSoundEffects() },
                    tag = "settings_sound_switch"
                )

                SettingsToggleRow(
                    icon = Icons.Filled.GraphicEq,
                    title = "J.A.R.V.I.S. Spoken Voice Briefings",
                    subtitle = "Announces Flock-ID target locks, live deception spikes, and spoken AI verdicts",
                    checked = voiceBriefingsEnabled,
                    onCheckedChange = { onToggleVoiceBriefings() },
                    tag = "settings_voice_briefings_switch"
                )

                OutlinedButton(
                    onClick = onPreviewVoiceBriefing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("test_voice_briefing_button"),
                    shape = HoloButtonShape,
                    border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = EmeraldSignal.copy(alpha = 0.10f),
                        contentColor = EmeraldSignal
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Test J.A.R.V.I.S. spoken voice briefing",
                        tint = EmeraldSignal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Test J.A.R.V.I.S. Voice Briefing",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSignal
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("close_settings_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Text(
                        text = stringResource(R.string.settings_done),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) CyanPulse else SlateTextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianVoid,
                checkedTrackColor = CyanPulse,
                uncheckedTrackColor = ObsidianElevated
            )
        )
    }
}
