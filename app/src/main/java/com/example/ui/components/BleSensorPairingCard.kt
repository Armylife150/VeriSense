package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sensors.BleBiometricReading
import com.example.sensors.BleConnectionStatus
import com.example.sensors.BleDiscoveredDevice
import com.example.sensors.BleSensorUiState
import com.example.ui.theme.ActiveVeriSenseTheme
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import java.util.Locale

private fun requiredBlePermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}

@Composable
fun BleSensorPairingCard(
    bleState: BleSensorUiState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectDevice: (String) -> Unit,
    onDisconnect: () -> Unit,
    onCaptureBaseline: () -> Unit,
    modifier: Modifier = Modifier
) {
    var permissionDeniedNote by remember { mutableStateOf<String?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = grants.values.isNotEmpty() && grants.values.all { it }
        if (allGranted) {
            permissionDeniedNote = null
            onStartScan()
        } else {
            permissionDeniedNote = "Bluetooth permission was denied. Grant Nearby Devices permission to pair BP cuffs or HR monitors."
        }
    }

    val isConnected = bleState.status == BleConnectionStatus.CONNECTED && bleState.connectedDevice != null
    val isScanning = bleState.status == BleConnectionStatus.SCANNING
    val accent = when {
        isConnected -> EmeraldSignal
        bleState.status == BleConnectionStatus.ERROR -> CrimsonAlert
        isScanning -> AmberCaution
        else -> ActiveVeriSenseTheme.palette.primaryAccent
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ble_sensor_pairing_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = when {
                            isConnected -> Icons.Rounded.BluetoothConnected
                            isScanning -> Icons.Rounded.BluetoothSearching
                            !bleState.isBluetoothSupported -> Icons.Rounded.BluetoothDisabled
                            else -> Icons.Rounded.Bluetooth
                        },
                        contentDescription = "Bluetooth Biometric Sensors",
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Bluetooth Biometric Sensors",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "BP Cuff (0x1810) • HR/HRV (0x180D) • Pulse Ox (0x1822)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = bleState.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = permissionDeniedNote ?: bleState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Live connected telemetry grid
            if (isConnected) {
                BleLiveReadoutStrip(
                    reading = bleState.reading,
                    onCaptureBaseline = onCaptureBaseline
                )
            }

            // Primary controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isScanning) {
                    OutlinedButton(
                        onClick = onStopScan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ble_stop_scan_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.7f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothSearching,
                            contentDescription = "Stop BLE scan",
                            tint = AmberCaution,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Stop Scan", color = AmberCaution, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = {
                            permissionLauncher.launch(requiredBlePermissions())
                        },
                        enabled = bleState.isBluetoothSupported,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ble_scan_sensors_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ActiveVeriSenseTheme.palette.primaryAccent,
                            contentColor = Color.Black
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = "Scan for Bluetooth sensors",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isConnected) "Rescan Sensors" else "Scan BP / HR Sensors",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (isConnected) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier.testTag("ble_disconnect_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.65f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = "Disconnect Bluetooth sensor",
                            tint = CrimsonAlert,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Disconnect", color = CrimsonAlert, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Discovered / already-paired devices
            if (bleState.discoveredDevices.isNotEmpty() && !isConnected) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "AVAILABLE & PAIRED SENSORS (${bleState.discoveredDevices.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = CyanPulse
                    )
                    bleState.discoveredDevices.take(6).forEachIndexed { idx, device ->
                        BleDeviceRow(
                            device = device,
                            index = idx,
                            onConnect = { onConnectDevice(device.address) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BleDeviceRow(
    device: BleDiscoveredDevice,
    index: Int,
    onConnect: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ble_device_row_$index"),
        shape = RoundedCornerShape(12.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val badge = buildString {
                    append(device.sensorKind.label)
                    if (device.isBonded) append(" • Paired")
                    if (device.rssiDbm != 0) append(" • ${device.rssiDbm} dBm")
                }
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onConnect,
                modifier = Modifier.testTag("ble_connect_device_$index"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.65f))
            ) {
                Text("Connect", color = EmeraldSignal, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun BleLiveReadoutStrip(
    reading: BleBiometricReading,
    onCaptureBaseline: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ble_live_readout_strip"),
        shape = RoundedCornerShape(12.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BleMetricTile(
                    label = "BLOOD PRESSURE",
                    value = when {
                        reading.systolicMmHg != null && reading.diastolicMmHg != null ->
                            "${reading.systolicMmHg}/${reading.diastolicMmHg}"
                        reading.intermediateCuffMmHg != null ->
                            "${reading.intermediateCuffMmHg}…"
                        else -> "--/--"
                    },
                    unit = reading.systolicDeltaMmHg?.let {
                        String.format(Locale.US, "mmHg (%+d)", it)
                    } ?: "mmHg",
                    accent = if ((reading.systolicDeltaMmHg ?: 0) >= 10 || (reading.systolicMmHg ?: 0) >= 140) {
                        CrimsonAlert
                    } else {
                        CyanPulse
                    },
                    modifier = Modifier.weight(1f)
                )
                BleMetricTile(
                    label = "HEART RATE",
                    value = reading.pulseBpm?.toString() ?: "--",
                    unit = reading.pulseDeltaBpm?.let {
                        String.format(Locale.US, "BPM (%+d)", it)
                    } ?: "BPM",
                    accent = if ((reading.pulseDeltaBpm ?: 0) >= 10 || (reading.pulseBpm ?: 0) >= 100) {
                        AmberCaution
                    } else {
                        EmeraldSignal
                    },
                    modifier = Modifier.weight(1f)
                )
                BleMetricTile(
                    label = if (reading.spo2Percent != null) "SpO₂ / HRV" else "HRV RMSSD",
                    value = when {
                        reading.spo2Percent != null -> "${reading.spo2Percent}%"
                        reading.hrvRmssdMs != null -> String.format(Locale.US, "%.0f", reading.hrvRmssdMs)
                        else -> "--"
                    },
                    unit = when {
                        reading.spo2Percent != null -> reading.hrvRmssdMs?.let {
                            String.format(Locale.US, "HRV %.0fms", it)
                        } ?: "O₂ Sat"
                        else -> "ms"
                    },
                    accent = CyanPulse,
                    modifier = Modifier.weight(1f)
                )
            }
            if (reading.hasAnyMeasurement) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Autonomic BLE Stress Bonus: +${reading.computeAutonomicStressBonus()} pts",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberCaution,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(
                        onClick = onCaptureBaseline,
                        modifier = Modifier.testTag("ble_set_baseline_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f))
                    ) {
                        Text("Set Rest Baseline", color = CyanPulse, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BleMetricTile(
    label: String,
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = accent,
            maxLines = 1
        )
        Text(
            text = unit,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact HUD overlay pill rendered over the live camera preview when a BLE sensor is linked.
 */
@Composable
fun BleHudLivePill(
    reading: BleBiometricReading,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag("ble_hud_live_pill"),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xCC0A111D),
        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MonitorHeart,
                contentDescription = "Live Bluetooth biometric sensor",
                tint = EmeraldSignal,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "BLE: ${reading.formatCompactHudSummary()}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Forensic Report card displaying Bluetooth Blood Pressure, Heart Rate, HRV, and SpO2
 * measurements captured during the analyzed session.
 */
@Composable
fun ReportBleBiometricCard(
    reading: BleBiometricReading,
    modifier: Modifier = Modifier
) {
    if (!reading.hasAnyMeasurement) return
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_ble_biometric_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = "Bluetooth Hardware Biometrics",
                    tint = EmeraldSignal,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Hardware BLE Cardiovascular Telemetry",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${reading.deviceName.ifBlank { reading.sensorKind.label }} • ${reading.sensorKind.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (reading.systolicMmHg != null && reading.diastolicMmHg != null) {
                    BleMetricTile(
                        label = "BLOOD PRESSURE",
                        value = "${reading.systolicMmHg}/${reading.diastolicMmHg}",
                        unit = reading.systolicDeltaMmHg?.let {
                            String.format(Locale.US, "mmHg (%+d vs rest)", it)
                        } ?: "mmHg",
                        accent = CyanPulse,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (reading.pulseBpm != null) {
                    BleMetricTile(
                        label = "HEART RATE",
                        value = "${reading.pulseBpm}",
                        unit = reading.pulseDeltaBpm?.let {
                            String.format(Locale.US, "BPM (%+d vs rest)", it)
                        } ?: "BPM",
                        accent = EmeraldSignal,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (reading.hrvRmssdMs != null) {
                    BleMetricTile(
                        label = "HRV RMSSD",
                        value = String.format(Locale.US, "%.0f", reading.hrvRmssdMs),
                        unit = "ms",
                        accent = AmberCaution,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (reading.spo2Percent != null) {
                    BleMetricTile(
                        label = "SpO₂",
                        value = "${reading.spo2Percent}%",
                        unit = "Oxygen",
                        accent = CyanPulse,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
