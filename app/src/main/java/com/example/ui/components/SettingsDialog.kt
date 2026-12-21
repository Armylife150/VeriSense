package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.theme.AmberCaution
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
    onUpdateDuration: (Int) -> Unit,
    onToggleCamera: () -> Unit,
    onToggleEyeReticle: () -> Unit,
    onToggleSoundEffects: () -> Unit,
    onDismiss: () -> Unit
) {
    val safeDuration = liveScanDurationSec.coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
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
                                text = "SCANNER TIMING & BIOMETRIC PREFERENCES",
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

                // Live Test Duration Section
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

                        // Slider: 30s to 300s (5 minutes) in 15-second increments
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

                // Quick Scanner Preferences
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
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    title = "Cybernetic Sound Effects",
                    subtitle = "Procedural scan lock, alert, and UI transition audio",
                    checked = soundEnabled,
                    onCheckedChange = { onToggleSoundEffects() },
                    tag = "settings_sound_switch"
                )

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
