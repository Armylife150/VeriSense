package com.example.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val TAG = "BleBiometricSensor"
private const val BLE_SCAN_TIMEOUT_MS = 18_000L
private const val KPA_TO_MMHG = 7.50062f

object BleBiometricUuids {
    val BLOOD_PRESSURE_SERVICE: UUID = UUID.fromString("00001810-0000-1000-8000-00805f9b34fb")
    val BLOOD_PRESSURE_MEASUREMENT: UUID = UUID.fromString("00002a35-0000-1000-8000-00805f9b34fb")
    val INTERMEDIATE_CUFF_PRESSURE: UUID = UUID.fromString("00002a36-0000-1000-8000-00805f9b34fb")

    val HEART_RATE_SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    val HEART_RATE_MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")

    val PULSE_OXIMETER_SERVICE: UUID = UUID.fromString("00001822-0000-1000-8000-00805f9b34fb")
    val PLX_SPOT_CHECK: UUID = UUID.fromString("00002a5e-0000-1000-8000-00805f9b34fb")
    val PLX_CONTINUOUS: UUID = UUID.fromString("00002a5f-0000-1000-8000-00805f9b34fb")

    val CCCD_DESCRIPTOR: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    val SUPPORTED_SERVICES: Set<UUID> = setOf(
        BLOOD_PRESSURE_SERVICE,
        HEART_RATE_SERVICE,
        PULSE_OXIMETER_SERVICE
    )
}

enum class BleSensorKind(val label: String) {
    BLOOD_PRESSURE("BP Cuff"),
    HEART_RATE("Heart Rate"),
    PULSE_OXIMETER("Pulse Ox"),
    MULTI_SENSOR("Biometric Hub"),
    UNKNOWN("BLE Sensor")
}

enum class BleConnectionStatus(val label: String) {
    DISCONNECTED("Disconnected"),
    SCANNING("Scanning BLE…"),
    CONNECTING("Connecting…"),
    CONNECTED("Connected"),
    ERROR("Sensor Error")
}

data class BleDiscoveredDevice(
    val address: String,
    val name: String,
    val rssiDbm: Int = 0,
    val sensorKind: BleSensorKind = BleSensorKind.UNKNOWN,
    val isBonded: Boolean = false
)

data class BleBiometricReading(
    val deviceName: String = "",
    val deviceAddress: String = "",
    val sensorKind: BleSensorKind = BleSensorKind.UNKNOWN,
    val systolicMmHg: Int? = null,
    val diastolicMmHg: Int? = null,
    val meanArterialMmHg: Int? = null,
    val intermediateCuffMmHg: Int? = null,
    val pulseBpm: Int? = null,
    val hrvRmssdMs: Float? = null,
    val spo2Percent: Int? = null,
    val baselineSystolicMmHg: Int? = null,
    val baselinePulseBpm: Int? = null,
    val lastUpdatedMs: Long = 0L
) {
    val hasAnyMeasurement: Boolean
        get() = systolicMmHg != null ||
            intermediateCuffMmHg != null ||
            pulseBpm != null ||
            spo2Percent != null

    val systolicDeltaMmHg: Int?
        get() = if (systolicMmHg != null && baselineSystolicMmHg != null) {
            systolicMmHg - baselineSystolicMmHg
        } else {
            null
        }

    val pulseDeltaBpm: Int?
        get() = if (pulseBpm != null && baselinePulseBpm != null) {
            pulseBpm - baselinePulseBpm
        } else {
            null
        }

    /**
     * Converts acute sympathetic elevation from paired Bluetooth BP cuff / HR / HRV / SpO2
     * into a bounded stress contribution (0..22 pts) for VeriSense's multimodal stress index.
     */
    fun computeAutonomicStressBonus(): Int {
        var bonus = 0
        val sys = systolicMmHg
        val sysDelta = systolicDeltaMmHg
        if (sysDelta != null && sysDelta >= 8) {
            bonus += ((sysDelta - 6) * 0.8f).roundToInt().coerceIn(0, 12)
        } else if (sys != null && sys >= 140) {
            bonus += ((sys - 135) * 0.45f).roundToInt().coerceIn(0, 10)
        }

        val hrDelta = pulseDeltaBpm
        val hr = pulseBpm
        if (hrDelta != null && hrDelta >= 8) {
            bonus += ((hrDelta - 6) * 0.65f).roundToInt().coerceIn(0, 10)
        } else if (hr != null && hr >= 100) {
            bonus += ((hr - 95) * 0.4f).roundToInt().coerceIn(0, 8)
        }

        val hrv = hrvRmssdMs
        if (hrv != null && hrv in 1f..22f) {
            // Very low HRV RMSSD indicates sympathetic dominance / acute cognitive load
            bonus += 4
        }

        return bonus.coerceIn(0, 22)
    }

    fun formatCompactHudSummary(): String {
        val parts = mutableListOf<String>()
        if (systolicMmHg != null && diastolicMmHg != null) {
            parts += "${systolicMmHg}/${diastolicMmHg} mmHg"
        } else if (intermediateCuffMmHg != null) {
            parts += "Cuff ${intermediateCuffMmHg} mmHg"
        }
        if (pulseBpm != null) {
            parts += "${pulseBpm} BPM"
        }
        if (hrvRmssdMs != null) {
            parts += String.format(Locale.US, "HRV %.0fms", hrvRmssdMs)
        }
        if (spo2Percent != null) {
            parts += "SpO₂ ${spo2Percent}%"
        }
        return parts.joinToString(" • ").ifBlank { "Sensor Connected — Awaiting Reading" }
    }

    fun formatForGeminiPrompt(): String {
        if (!hasAnyMeasurement) return ""
        return buildString {
            appendLine()
            appendLine("[BLUETOOTH BIOMETRIC SENSOR TELEMETRY (HARDWARE BLE)]")
            val safeName = deviceName.replace(Regex("[<>\\r\\n]"), " ").trim().take(60)
                .ifBlank { sensorKind.label }
            appendLine("- Paired Hardware Device: $safeName (${sensorKind.label})")
            if (systolicMmHg != null && diastolicMmHg != null) {
                val mapPart = meanArterialMmHg?.let { " (MAP $it mmHg)" }.orEmpty()
                val deltaPart = systolicDeltaMmHg?.let { String.format(Locale.US, " | ΔSystolic vs Baseline: %+d mmHg", it) }.orEmpty()
                appendLine("- Blood Pressure: $systolicMmHg / $diastolicMmHg mmHg$mapPart$deltaPart")
            }
            if (pulseBpm != null) {
                val deltaPart = pulseDeltaBpm?.let { String.format(Locale.US, " (Δ vs Baseline: %+d BPM)", it) }.orEmpty()
                appendLine("- Hardware Heart Rate: $pulseBpm BPM$deltaPart")
            }
            if (hrvRmssdMs != null) {
                appendLine(String.format(Locale.US, "- Heart Rate Variability (HRV RMSSD): %.1f ms (lower = higher sympathetic arousal)", hrvRmssdMs))
            }
            if (spo2Percent != null) {
                appendLine("- Blood Oxygen Saturation (SpO₂): $spo2Percent%")
            }
            appendLine("- Integrate these objective cardiovascular readings directly into breathingAndVoice & autonomic arousal synthesis without claiming medical diagnosis.")
        }
    }
}

data class BleSensorUiState(
    val isBluetoothSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = false,
    val status: BleConnectionStatus = BleConnectionStatus.DISCONNECTED,
    val statusMessage: String = "Pair a BLE Blood Pressure cuff, Heart Rate strap, or Pulse Oximeter.",
    val discoveredDevices: List<BleDiscoveredDevice> = emptyList(),
    val connectedDevice: BleDiscoveredDevice? = null,
    val reading: BleBiometricReading = BleBiometricReading()
)

data class ParsedBloodPressure(
    val systolicMmHg: Int,
    val diastolicMmHg: Int,
    val meanArterialMmHg: Int?,
    val pulseBpm: Int?
)

data class ParsedHeartRate(
    val bpm: Int,
    val rrIntervalsMs: List<Float>,
    val hrvRmssdMs: Float?
)

data class ParsedPulseOximeter(
    val spo2Percent: Int,
    val pulseBpm: Int
)

/**
 * Pure, deterministic Bluetooth SIG GATT binary payload parsers.
 * Fully unit-tested on JVM without requiring hardware Bluetooth adapters.
 */
object BleGattParsers {

    /**
     * Decodes a Bluetooth SIG IEEE-11073 16-bit SFLOAT (little-endian).
     * Bits 0..11: signed 12-bit mantissa; bits 12..15: signed 4-bit base-10 exponent.
     */
    fun parseSfloat16(bytes: ByteArray, offset: Int): Float? {
        if (offset < 0 || offset + 1 >= bytes.size) return null
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val raw = b0 or (b1 shl 8)
        // Reserved IEEE-11073 special values: NaN, NRes, +INF, -INF, RFU
        if (raw == 0x07FF || raw == 0x0800 || raw == 0x07FE || raw == 0x0802 || raw == 0x0801) {
            return null
        }
        var mantissa = raw and 0x0FFF
        if (mantissa >= 0x0800) mantissa -= 0x1000
        var exponent = (raw ushr 12) and 0x0F
        if (exponent >= 0x08) exponent -= 0x10
        val value = (mantissa * 10.0.pow(exponent.toDouble())).toFloat()
        return value.takeIf { it.isFinite() }
    }

    /**
     * Parses Bluetooth SIG Blood Pressure Measurement characteristic (UUID 0x2A35).
     */
    fun parseBloodPressureMeasurement(bytes: ByteArray): ParsedBloodPressure? {
        if (bytes.size < 7) return null
        val flags = bytes[0].toInt() and 0xFF
        val isKpa = (flags and 0x01) != 0
        val hasTimestamp = (flags and 0x02) != 0
        val hasPulseRate = (flags and 0x04) != 0

        val rawSys = parseSfloat16(bytes, 1) ?: return null
        val rawDia = parseSfloat16(bytes, 3) ?: return null
        val rawMap = parseSfloat16(bytes, 5)

        val scale = if (isKpa) KPA_TO_MMHG else 1f
        val sysMmHg = (rawSys * scale).roundToInt().coerceIn(40, 300)
        val diaMmHg = (rawDia * scale).roundToInt().coerceIn(25, 220)
        val mapMmHg = rawMap?.let { (it * scale).roundToInt().coerceIn(30, 260) }

        var cursor = 7
        if (hasTimestamp) cursor += 7
        val pulseBpm = if (hasPulseRate) {
            parseSfloat16(bytes, cursor)?.roundToInt()?.coerceIn(25, 240)
        } else {
            null
        }
        return ParsedBloodPressure(
            systolicMmHg = sysMmHg,
            diastolicMmHg = diaMmHg,
            meanArterialMmHg = mapMmHg,
            pulseBpm = pulseBpm
        )
    }

    /**
     * Parses Bluetooth SIG Intermediate Cuff Pressure characteristic (UUID 0x2A36).
     */
    fun parseIntermediateCuffPressure(bytes: ByteArray): Int? {
        if (bytes.size < 3) return null
        val flags = bytes[0].toInt() and 0xFF
        val isKpa = (flags and 0x01) != 0
        val rawPressure = parseSfloat16(bytes, 1) ?: return null
        val mmHg = (rawPressure * if (isKpa) KPA_TO_MMHG else 1f).roundToInt()
        return mmHg.takeIf { it in 10..320 }
    }

    /**
     * Parses Bluetooth SIG Heart Rate Measurement characteristic (UUID 0x2A37),
     * including optional 1/1024s RR-intervals to compute HRV RMSSD.
     */
    fun parseHeartRateMeasurement(bytes: ByteArray): ParsedHeartRate? {
        if (bytes.size < 2) return null
        val flags = bytes[0].toInt() and 0xFF
        val isUint16Hr = (flags and 0x01) != 0
        val hasEnergyExpended = (flags and 0x08) != 0
        val hasRrIntervals = (flags and 0x10) != 0

        var cursor = 1
        val bpm = if (isUint16Hr) {
            if (bytes.size < 3) return null
            val lo = bytes[1].toInt() and 0xFF
            val hi = bytes[2].toInt() and 0xFF
            cursor = 3
            lo or (hi shl 8)
        } else {
            cursor = 2
            bytes[1].toInt() and 0xFF
        }
        if (bpm !in 25..240) return null

        if (hasEnergyExpended) cursor += 2

        val rrList = mutableListOf<Float>()
        if (hasRrIntervals) {
            while (cursor + 1 < bytes.size) {
                val lo = bytes[cursor].toInt() and 0xFF
                val hi = bytes[cursor + 1].toInt() and 0xFF
                val rrRaw = lo or (hi shl 8)
                val rrMs = (rrRaw * 1000f) / 1024f
                if (rrMs in 250f..2200f) {
                    rrList += rrMs
                }
                cursor += 2
            }
        }
        return ParsedHeartRate(
            bpm = bpm,
            rrIntervalsMs = rrList,
            hrvRmssdMs = computeRmssd(rrList)
        )
    }

    fun computeRmssd(rrIntervalsMs: List<Float>): Float? {
        if (rrIntervalsMs.size < 2) return null
        var sumSq = 0.0
        var count = 0
        for (i in 1 until rrIntervalsMs.size) {
            val diff = (rrIntervalsMs[i] - rrIntervalsMs[i - 1]).toDouble()
            sumSq += diff * diff
            count++
        }
        if (count == 0) return null
        val rmssd = sqrt(sumSq / count).toFloat()
        return rmssd.takeIf { it.isFinite() }?.coerceIn(0f, 300f)
    }

    /**
     * Parses Bluetooth SIG PLX Spot-Check (0x2A5E) or PLX Continuous (0x2A5F).
     * Layout: flags (1 byte), SpO2 SFLOAT (2 bytes), PR SFLOAT (2 bytes).
     */
    fun parsePlxMeasurement(bytes: ByteArray): ParsedPulseOximeter? {
        if (bytes.size < 5) return null
        val spo2 = parseSfloat16(bytes, 1)?.roundToInt() ?: return null
        val pr = parseSfloat16(bytes, 3)?.roundToInt() ?: return null
        if (spo2 !in 50..100 || pr !in 25..240) return null
        return ParsedPulseOximeter(spo2Percent = spo2, pulseBpm = pr)
    }

    fun inferSensorKindFromName(name: String): BleSensorKind {
        val lower = name.lowercase(Locale.US)
        return when {
            lower.contains("bp") || lower.contains("omron") || lower.contains("cuff") ||
                lower.contains("blood") || lower.contains("beurer") || lower.contains("hem-") ||
                lower.contains("qardio") || lower.contains("withings") || lower.contains("ihealth") ->
                BleSensorKind.BLOOD_PRESSURE
            lower.contains("ox") || lower.contains("spo2") || lower.contains("nonin") ||
                lower.contains("wellue") || lower.contains("masimo") ->
                BleSensorKind.PULSE_OXIMETER
            lower.contains("polar") || lower.contains("hrm") || lower.contains("heart") ||
                lower.contains("garmin") || lower.contains("wahoo") || lower.contains("coospo") ||
                lower.contains("tickr") || lower.contains("h10") || lower.contains("verity") ->
                BleSensorKind.HEART_RATE
            else -> BleSensorKind.UNKNOWN
        }
    }
}

class BleBiometricSensorManager(
    private val context: Context
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<BleSensorUiState> = _state.asStateFlow()

    private val discoveredMap = linkedMapOf<String, BleDiscoveredDevice>()
    private val rrRollingWindow = ArrayDeque<Float>()
    private val descriptorQueue = ArrayDeque<Pair<BluetoothGattCharacteristic, ByteArray>>()
    private var activeGatt: BluetoothGatt? = null
    private var isScanning = false
    private var stopScanRunnable: Runnable? = null

    private fun initialState(): BleSensorUiState {
        val hasBleFeature = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val adapter = bluetoothAdapter
        val supported = hasBleFeature && adapter != null
        val enabled = supported && adapter?.isEnabled == true
        return BleSensorUiState(
            isBluetoothSupported = supported,
            isBluetoothEnabled = enabled,
            status = BleConnectionStatus.DISCONNECTED,
            statusMessage = when {
                !supported -> "Bluetooth Low Energy is not supported on this device."
                !enabled -> "Enable Bluetooth to pair a Blood Pressure cuff, Heart Rate strap, or Pulse Ox."
                else -> "Ready — tap Scan Sensors to pair a BLE Blood Pressure cuff, HR strap, or Pulse Ox."
            }
        )
    }

    fun hasRequiredScanPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun refreshBluetoothAvailability() {
        val hasBle = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val adapter = bluetoothAdapter
        val supported = hasBle && adapter != null
        val enabled = supported && adapter?.isEnabled == true
        _state.update { cur ->
            cur.copy(
                isBluetoothSupported = supported,
                isBluetoothEnabled = enabled
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        refreshBluetoothAvailability()
        val adapter = bluetoothAdapter
        if (adapter == null || !appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            _state.update {
                it.copy(
                    isBluetoothSupported = false,
                    status = BleConnectionStatus.ERROR,
                    statusMessage = "Bluetooth Low Energy hardware is unavailable on this device."
                )
            }
            return
        }
        if (!adapter.isEnabled) {
            _state.update {
                it.copy(
                    isBluetoothEnabled = false,
                    status = BleConnectionStatus.ERROR,
                    statusMessage = "Bluetooth is turned off. Enable Bluetooth in system settings first."
                )
            }
            return
        }
        if (!hasRequiredScanPermissions()) {
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    statusMessage = "Grant Bluetooth permissions to scan and pair biometric sensors."
                )
            }
            return
        }

        stopScanInternal(updateStatus = false)
        discoveredMap.clear()

        // Seed already-bonded biometric sensors so previously paired BP cuffs & HR straps appear immediately
        try {
            adapter.bondedDevices?.forEach { bonded ->
                val name = bonded.name?.trim().orEmpty()
                if (name.isNotBlank()) {
                    val kind = BleGattParsers.inferSensorKindFromName(name)
                    if (kind != BleSensorKind.UNKNOWN || bonded.type == BluetoothDevice.DEVICE_TYPE_LE || bonded.type == BluetoothDevice.DEVICE_TYPE_DUAL) {
                        discoveredMap[bonded.address] = BleDiscoveredDevice(
                            address = bonded.address,
                            name = name,
                            rssiDbm = -55,
                            sensorKind = kind,
                            isBonded = true
                        )
                    }
                }
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Unable to read bonded devices", se)
        }

        val scanner: BluetoothLeScanner? = adapter.bluetoothLeScanner
        if (scanner == null) {
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    discoveredDevices = sortedDiscoveredDevices(),
                    statusMessage = "BLE scanner unavailable; select an already-paired device below if shown."
                )
            }
            return
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            // Scan broadly without restrictive hardware UUID filters so cuffs that only advertise
            // services post-connection (common on Omron/Beurer cuffs) are still discovered cleanly.
            scanner.startScan(null, settings, bleScanCallback)
            isScanning = true
            _state.update {
                it.copy(
                    status = if (it.connectedDevice != null) BleConnectionStatus.CONNECTED else BleConnectionStatus.SCANNING,
                    discoveredDevices = sortedDiscoveredDevices(),
                    statusMessage = "Scanning for BLE Blood Pressure cuffs, Heart Rate straps & Pulse Oximeters…"
                )
            }
            val stopper = Runnable { stopScan() }
            stopScanRunnable = stopper
            mainHandler.postDelayed(stopper, BLE_SCAN_TIMEOUT_MS)
        } catch (e: Exception) {
            Log.e(TAG, "BLE startScan failed", e)
            isScanning = false
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    statusMessage = e.localizedMessage ?: "Failed to start BLE scan."
                )
            }
        }
    }

    fun stopScan() {
        stopScanInternal(updateStatus = true)
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal(updateStatus: Boolean) {
        stopScanRunnable?.let { mainHandler.removeCallbacks(it) }
        stopScanRunnable = null
        if (isScanning) {
            isScanning = false
            try {
                if (hasRequiredScanPermissions()) {
                    bluetoothAdapter?.bluetoothLeScanner?.stopScan(bleScanCallback)
                }
            } catch (e: Exception) {
                Log.w(TAG, "BLE stopScan failed", e)
            }
        }
        if (updateStatus) {
            _state.update { cur ->
                val nextStatus = if (cur.connectedDevice != null) {
                    BleConnectionStatus.CONNECTED
                } else {
                    BleConnectionStatus.DISCONNECTED
                }
                val msg = when {
                    cur.connectedDevice != null -> "Connected to ${cur.connectedDevice.name}"
                    cur.discoveredDevices.isNotEmpty() -> "Found ${cur.discoveredDevices.size} BLE device(s). Tap one to connect."
                    else -> "No BLE biometric sensors found nearby. Put your BP cuff or HR strap in pairing mode and retry."
                }
                cur.copy(status = nextStatus, statusMessage = msg)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String) {
        val adapter = bluetoothAdapter ?: return
        if (!hasConnectPermission()) {
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    statusMessage = "Bluetooth Connect permission is required to pair this sensor."
                )
            }
            return
        }
        stopScanInternal(updateStatus = false)
        disconnectInternal(updateUi = false)

        val device = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    statusMessage = "Invalid Bluetooth device address."
                )
            }
            return
        }

        val known = discoveredMap[address] ?: BleDiscoveredDevice(
            address = address,
            name = device.name?.trim().orEmpty().ifBlank { "BLE Sensor" },
            sensorKind = BleGattParsers.inferSensorKindFromName(device.name.orEmpty()),
            isBonded = device.bondState == BluetoothDevice.BOND_BONDED
        )

        _state.update {
            it.copy(
                status = BleConnectionStatus.CONNECTING,
                connectedDevice = null,
                statusMessage = "Connecting to ${known.name}…"
            )
        }

        try {
            activeGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(appContext, false, gattCallback)
            }
        } catch (e: Exception) {
            Log.e(TAG, "connectGatt failed", e)
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    statusMessage = e.localizedMessage ?: "Failed to connect to ${known.name}."
                )
            }
        }
    }

    fun disconnect() {
        disconnectInternal(updateUi = true)
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(updateUi: Boolean) {
        synchronized(descriptorQueue) { descriptorQueue.clear() }
        synchronized(rrRollingWindow) { rrRollingWindow.clear() }
        val gatt = activeGatt
        activeGatt = null
        if (gatt != null) {
            try {
                if (hasConnectPermission()) {
                    gatt.disconnect()
                }
                gatt.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing GATT", e)
            }
        }
        if (updateUi) {
            _state.update {
                it.copy(
                    status = BleConnectionStatus.DISCONNECTED,
                    connectedDevice = null,
                    reading = BleBiometricReading(),
                    statusMessage = "Sensor disconnected."
                )
            }
        }
    }

    fun captureBaselineFromCurrentReading() {
        _state.update { cur ->
            val r = cur.reading
            if (!r.hasAnyMeasurement) cur
            else cur.copy(
                reading = r.copy(
                    baselineSystolicMmHg = r.systolicMmHg ?: r.baselineSystolicMmHg,
                    baselinePulseBpm = r.pulseBpm ?: r.baselinePulseBpm
                )
            )
        }
    }

    fun release() {
        stopScanInternal(updateStatus = false)
        disconnectInternal(updateUi = false)
    }

    private fun sortedDiscoveredDevices(): List<BleDiscoveredDevice> {
        return discoveredMap.values.sortedWith(
            compareByDescending<BleDiscoveredDevice> { it.sensorKind != BleSensorKind.UNKNOWN }
                .thenByDescending { it.isBonded }
                .thenByDescending { it.rssiDbm }
        ).take(16)
    }

    private val bleScanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val serviceUuids = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty().toSet()
            val name = result.scanRecord?.deviceName?.trim()
                ?: runCatching { if (hasConnectPermission()) device.name?.trim() else null }.getOrNull()
                ?: ""

            val uuidKind = when {
                serviceUuids.contains(BleBiometricUuids.BLOOD_PRESSURE_SERVICE) &&
                    serviceUuids.contains(BleBiometricUuids.HEART_RATE_SERVICE) -> BleSensorKind.MULTI_SENSOR
                serviceUuids.contains(BleBiometricUuids.BLOOD_PRESSURE_SERVICE) -> BleSensorKind.BLOOD_PRESSURE
                serviceUuids.contains(BleBiometricUuids.PULSE_OXIMETER_SERVICE) -> BleSensorKind.PULSE_OXIMETER
                serviceUuids.contains(BleBiometricUuids.HEART_RATE_SERVICE) -> BleSensorKind.HEART_RATE
                else -> BleSensorKind.UNKNOWN
            }
            val resolvedKind = if (uuidKind != BleSensorKind.UNKNOWN) {
                uuidKind
            } else {
                BleGattParsers.inferSensorKindFromName(name)
            }

            // Skip unnamed non-biometric beacons so the pairing list stays clean and focused
            if (resolvedKind == BleSensorKind.UNKNOWN && name.isBlank()) return

            val displayName = name.ifBlank { "${resolvedKind.label} (${address.takeLast(5)})" }
            val isBonded = runCatching {
                hasConnectPermission() && device.bondState == BluetoothDevice.BOND_BONDED
            }.getOrDefault(false)

            discoveredMap[address] = BleDiscoveredDevice(
                address = address,
                name = displayName,
                rssiDbm = result.rssi,
                sensorKind = resolvedKind,
                isBonded = isBonded
            )
            _state.update { cur ->
                cur.copy(discoveredDevices = sortedDiscoveredDevices())
            }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            _state.update {
                it.copy(
                    status = BleConnectionStatus.ERROR,
                    statusMessage = "BLE scan failed (code $errorCode). Ensure Bluetooth is on and retry."
                )
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt != activeGatt) {
                runCatching { gatt.close() }
                return
            }
            if (status != BluetoothGatt.GATT_SUCCESS && newState != BluetoothProfile.STATE_CONNECTED) {
                disconnectInternal(updateUi = false)
                _state.update {
                    it.copy(
                        status = BleConnectionStatus.ERROR,
                        connectedDevice = null,
                        statusMessage = "Bluetooth sensor link dropped (status $status). Tap device to reconnect."
                    )
                }
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    val addr = gatt.device?.address.orEmpty()
                    val name = discoveredMap[addr]?.name
                        ?: runCatching { if (hasConnectPermission()) gatt.device?.name else null }.getOrNull()
                        ?: "BLE Sensor"
                    val kind = discoveredMap[addr]?.sensorKind ?: BleGattParsers.inferSensorKindFromName(name)
                    val dev = BleDiscoveredDevice(
                        address = addr,
                        name = name,
                        sensorKind = kind,
                        isBonded = true
                    )
                    _state.update {
                        it.copy(
                            status = BleConnectionStatus.CONNECTED,
                            connectedDevice = dev,
                            reading = it.reading.copy(
                                deviceName = name,
                                deviceAddress = addr,
                                sensorKind = kind
                            ),
                            statusMessage = "Connected to $name — discovering biometric services…"
                        )
                    }
                    if (hasConnectPermission()) {
                        gatt.discoverServices()
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    disconnectInternal(updateUi = true)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt != activeGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _state.update {
                    it.copy(statusMessage = "Connected, but service discovery failed (status $status).")
                }
                return
            }
            val foundKinds = linkedSetOf<BleSensorKind>()
            synchronized(descriptorQueue) {
                descriptorQueue.clear()
                gatt.getService(BleBiometricUuids.BLOOD_PRESSURE_SERVICE)?.let { svc ->
                    foundKinds += BleSensorKind.BLOOD_PRESSURE
                    svc.getCharacteristic(BleBiometricUuids.BLOOD_PRESSURE_MEASUREMENT)?.let { ch ->
                        descriptorQueue.addLast(ch to BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                    }
                    svc.getCharacteristic(BleBiometricUuids.INTERMEDIATE_CUFF_PRESSURE)?.let { ch ->
                        descriptorQueue.addLast(ch to BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    }
                }
                gatt.getService(BleBiometricUuids.HEART_RATE_SERVICE)?.let { svc ->
                    foundKinds += BleSensorKind.HEART_RATE
                    svc.getCharacteristic(BleBiometricUuids.HEART_RATE_MEASUREMENT)?.let { ch ->
                        descriptorQueue.addLast(ch to BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    }
                }
                gatt.getService(BleBiometricUuids.PULSE_OXIMETER_SERVICE)?.let { svc ->
                    foundKinds += BleSensorKind.PULSE_OXIMETER
                    svc.getCharacteristic(BleBiometricUuids.PLX_SPOT_CHECK)?.let { ch ->
                        descriptorQueue.addLast(ch to BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                    }
                    svc.getCharacteristic(BleBiometricUuids.PLX_CONTINUOUS)?.let { ch ->
                        descriptorQueue.addLast(ch to BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    }
                }
            }

            val resolvedKind = when {
                foundKinds.size > 1 -> BleSensorKind.MULTI_SENSOR
                foundKinds.size == 1 -> foundKinds.first()
                else -> _state.value.connectedDevice?.sensorKind ?: BleSensorKind.UNKNOWN
            }

            _state.update { cur ->
                val updatedDev = cur.connectedDevice?.copy(sensorKind = resolvedKind)
                val msg = if (foundKinds.isEmpty()) {
                    "Connected to ${updatedDev?.name ?: "device"}, but no standard BP (0x1810), HR (0x180D), or SpO₂ (0x1822) service was exposed."
                } else {
                    val channels = foundKinds.joinToString(" + ") { it.label }
                    "Live $channels link active — start a cuff measurement or wear sensor to stream readings."
                }
                cur.copy(
                    connectedDevice = updatedDev,
                    reading = cur.reading.copy(sensorKind = resolvedKind),
                    statusMessage = msg
                )
            }
            writeNextDescriptor(gatt)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (gatt != activeGatt) return
            writeNextDescriptor(gatt)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleCharacteristicBytes(characteristic.uuid, value)
        }

        @Deprecated("Deprecated in Android 13; kept for API 24-32 compatibility")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                characteristic.value?.let { handleCharacteristicBytes(characteristic.uuid, it) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeNextDescriptor(gatt: BluetoothGatt) {
        if (!hasConnectPermission()) return
        val next = synchronized(descriptorQueue) {
            if (descriptorQueue.isEmpty()) null else descriptorQueue.removeFirst()
        } ?: return

        val (characteristic, enableBytes) = next
        try {
            gatt.setCharacteristicNotification(characteristic, true)
            val cccd = characteristic.getDescriptor(BleBiometricUuids.CCCD_DESCRIPTOR)
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(cccd, enableBytes)
                } else {
                    cccd.value = enableBytes
                    gatt.writeDescriptor(cccd)
                }
            } else {
                writeNextDescriptor(gatt)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to subscribe to ${characteristic.uuid}", e)
            writeNextDescriptor(gatt)
        }
    }

    private fun handleCharacteristicBytes(uuid: UUID, bytes: ByteArray) {
        val now = System.currentTimeMillis()
        when (uuid) {
            BleBiometricUuids.BLOOD_PRESSURE_MEASUREMENT -> {
                val parsed = BleGattParsers.parseBloodPressureMeasurement(bytes) ?: return
                _state.update { cur ->
                    val prev = cur.reading
                    cur.copy(
                        reading = prev.copy(
                            systolicMmHg = parsed.systolicMmHg,
                            diastolicMmHg = parsed.diastolicMmHg,
                            meanArterialMmHg = parsed.meanArterialMmHg,
                            intermediateCuffMmHg = null,
                            pulseBpm = parsed.pulseBpm ?: prev.pulseBpm,
                            baselineSystolicMmHg = prev.baselineSystolicMmHg ?: parsed.systolicMmHg,
                            baselinePulseBpm = prev.baselinePulseBpm ?: parsed.pulseBpm,
                            lastUpdatedMs = now
                        ),
                        statusMessage = "BP Reading: ${parsed.systolicMmHg}/${parsed.diastolicMmHg} mmHg" +
                            (parsed.pulseBpm?.let { " • $it BPM" }.orEmpty())
                    )
                }
            }
            BleBiometricUuids.INTERMEDIATE_CUFF_PRESSURE -> {
                val mmHg = BleGattParsers.parseIntermediateCuffPressure(bytes) ?: return
                _state.update { cur ->
                    cur.copy(
                        reading = cur.reading.copy(
                            intermediateCuffMmHg = mmHg,
                            lastUpdatedMs = now
                        ),
                        statusMessage = "Cuff inflating: $mmHg mmHg…"
                    )
                }
            }
            BleBiometricUuids.HEART_RATE_MEASUREMENT -> {
                val parsed = BleGattParsers.parseHeartRateMeasurement(bytes) ?: return
                val rmssd = synchronized(rrRollingWindow) {
                    parsed.rrIntervalsMs.forEach { rr ->
                        rrRollingWindow.addLast(rr)
                        while (rrRollingWindow.size > 20) rrRollingWindow.removeFirst()
                    }
                    BleGattParsers.computeRmssd(rrRollingWindow.toList()) ?: parsed.hrvRmssdMs
                }
                _state.update { cur ->
                    val prev = cur.reading
                    cur.copy(
                        reading = prev.copy(
                            pulseBpm = parsed.bpm,
                            hrvRmssdMs = rmssd ?: prev.hrvRmssdMs,
                            baselinePulseBpm = prev.baselinePulseBpm ?: parsed.bpm,
                            lastUpdatedMs = now
                        ),
                        statusMessage = "Live Heart Rate: ${parsed.bpm} BPM" +
                            (rmssd?.let { String.format(Locale.US, " • HRV %.0f ms", it) }.orEmpty())
                    )
                }
            }
            BleBiometricUuids.PLX_SPOT_CHECK,
            BleBiometricUuids.PLX_CONTINUOUS -> {
                val parsed = BleGattParsers.parsePlxMeasurement(bytes) ?: return
                _state.update { cur ->
                    val prev = cur.reading
                    cur.copy(
                        reading = prev.copy(
                            spo2Percent = parsed.spo2Percent,
                            pulseBpm = parsed.pulseBpm,
                            baselinePulseBpm = prev.baselinePulseBpm ?: parsed.pulseBpm,
                            lastUpdatedMs = now
                        ),
                        statusMessage = "Pulse Ox: SpO₂ ${parsed.spo2Percent}% • ${parsed.pulseBpm} BPM"
                    )
                }
            }
        }
    }
}
