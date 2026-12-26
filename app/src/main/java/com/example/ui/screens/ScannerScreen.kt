package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.ScanPhase
import com.example.sensors.FacialOcularAnalyzer
import com.example.ui.components.FuturisticBackdrop
import com.example.ui.components.HoloButtonShape
import com.example.ui.components.HoloCardShape
import com.example.ui.components.HoloPanel
import com.example.ui.components.LiveFaceDiagnosisOverlay
import com.example.ui.components.OcularHudOverlay
import com.example.ui.components.PolygraphOscilloscope
import com.example.ui.components.VoiceWaveformStrip
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.components.formatDurationClock
import com.example.ui.components.formatDurationHuman
import com.example.ui.theme.ObsidianVoid
import com.example.viewmodel.MIN_SCAN_DURATION_SEC
import com.example.viewmodel.VeriSenseUiState
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

private const val TAG = "ScannerScreen"

private val PRESET_QUESTIONS = listOf(
    "Did you tell the complete truth today?",
    "Are you hiding anything important right now?",
    "Did you really keep your promise?"
)

@Composable
fun ScannerScreen(
    uiState: VeriSenseUiState,
    facialAnalyzer: FacialOcularAnalyzer,
    onStartAudio: () -> Unit,
    onStopAudio: () -> Unit,
    onToggleCamera: () -> Unit,
    onToggleEyeReticle: () -> Unit,
    onToggleFullScreen: () -> Unit,
    onQuestionChange: (String) -> Unit,
    onStartCalibration: () -> Unit,
    onStartScan: () -> Unit,
    onStopAndAnalyze: () -> Unit,
    onCancelPhase: () -> Unit,
    modifier: Modifier = Modifier,
    onClearIdentifiedSubject: () -> Unit = {},
    onSelectFollowUpQuestion: (String) -> Unit = onQuestionChange
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true || hasCameraPermission
        hasAudioPermission = results[Manifest.permission.RECORD_AUDIO] == true || hasAudioPermission
    }

    DisposableEffect(hasAudioPermission) {
        if (hasAudioPermission) {
            onStartAudio()
        }
        onDispose {
            onStopAudio()
        }
    }

    if (!hasCameraPermission || !hasAudioPermission) {
        PermissionOnboardingView(
            hasCamera = hasCameraPermission,
            hasAudio = hasAudioPermission,
            onRequestPermissions = {
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                )
            },
            modifier = modifier
        )
        return
    }

    val eye = uiState.telemetry.eye
    val facial = uiState.telemetry.facial
    val voice = uiState.telemetry.voice

    if (uiState.isFullScreenScanner) {
        FullScreenScannerView(
            uiState = uiState,
            facialAnalyzer = facialAnalyzer,
            onToggleCamera = onToggleCamera,
            onToggleEyeReticle = onToggleEyeReticle,
            onExitFullScreen = onToggleFullScreen,
            onStartCalibration = onStartCalibration,
            onStartScan = onStartScan,
            onStopAndAnalyze = onStopAndAnalyze,
            onCancelPhase = onCancelPhase,
            onClearIdentifiedSubject = onClearIdentifiedSubject,
            modifier = modifier
        )
        return
    }

    val scrollState = rememberScrollState()

    FuturisticBackdrop(
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header status bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (uiState.baseline.isCalibrated) {
                            "J.A.R.V.I.S. HUD • BASELINE LOCKED • OCULAR + VOICE"
                        } else {
                            "J.A.R.V.I.S. HUD • CALIBRATE BASELINE FOR PRECISION"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.baseline.isCalibrated) EmeraldSignal else AmberCaution
                    )
                }

                // Live composite stress badge
                val stress = uiState.telemetry.compositeStressIndex
                val stressColor = when {
                    stress >= 68 -> CrimsonAlert
                    stress >= 42 -> AmberCaution
                    else -> EmeraldSignal
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = stressColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, stressColor.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "LIVE LOAD",
                            style = MaterialTheme.typography.labelSmall,
                            color = stressColor
                        )
                        Text(
                            text = "$stress%",
                            style = MaterialTheme.typography.titleMedium,
                            color = stressColor
                        )
                    }
                }
            }

            // Live CameraX Viewfinder + Ocular Pupil Reticle HUD
            val borderColor = when (uiState.scanPhase) {
                ScanPhase.CALIBRATING -> AmberCaution
                ScanPhase.SCANNING -> CrimsonAlert
                ScanPhase.ANALYZING -> CyanPulse
                ScanPhase.READY -> ObsidianBorder
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .clip(HoloCardShape)
                    .border(1.5.dp, borderColor, HoloCardShape)
                    .background(ObsidianSurface)
            ) {
                CameraPreviewSurface(
                    useFrontCamera = uiState.useFrontCamera,
                    analyzer = facialAnalyzer,
                    modifier = Modifier.fillMaxSize()
                )

                OcularHudOverlay(
                    eyeTelemetry = eye,
                    scanPhase = uiState.scanPhase,
                    showEyeReticle = uiState.showEyeReticle,
                    modifier = Modifier.fillMaxSize()
                )

                if (uiState.showLiveFaceLabels || uiState.activeIdentifiedSubject != null) {
                    LiveFaceDiagnosisOverlay(
                        telemetry = uiState.telemetry,
                        scanPhase = uiState.scanPhase,
                        isFullScreen = false,
                        identifiedSubject = uiState.activeIdentifiedSubject,
                        onClearIdentifiedSubject = onClearIdentifiedSubject,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Top-left live status pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val lockColor = if (eye.faceDetected) EmeraldSignal else AmberCaution
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ObsidianVoid.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, lockColor.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(lockColor)
                            )
                            Text(
                                text = when (uiState.scanPhase) {
                                    ScanPhase.CALIBRATING -> "CALIBRATING ${uiState.phaseSeconds}s"
                                    ScanPhase.SCANNING -> "REC ${formatDurationClock(uiState.phaseSeconds)} / ${formatDurationClock(uiState.liveScanDurationSec)}"
                                    ScanPhase.ANALYZING -> "AI ANALYZING…"
                                    ScanPhase.READY -> if (eye.faceDetected) "OCULAR LOCK" else "ALIGN FACE"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ObsidianVoid.copy(alpha = 0.78f),
                        border = BorderStroke(
                            1.dp,
                            (if (uiState.useFrontCamera) AmberCaution else CyanPulse).copy(alpha = 0.65f)
                        ),
                        modifier = Modifier.testTag("camera_lens_mode_badge")
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.useFrontCamera) R.string.camera_mode_selfie else R.string.camera_mode_interview
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.useFrontCamera) AmberCaution else CyanPulse,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }

                // Bottom-left active micro-cue, lip-reading viseme & pupil badge
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ObsidianVoid.copy(alpha = 0.85f))
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (eye.faceDetected) {
                                String.format(
                                    Locale.US,
                                    "PUPIL %+.1f%% • GAZE %s • LIP %s",
                                    eye.pupilBaselineDeltaPercent,
                                    eye.gazeZone.uppercase(),
                                    facial.visemeState
                                )
                            } else {
                                if (uiState.useFrontCamera) {
                                    "POSITION YOUR FACE IN FRAME"
                                } else {
                                    "POINT REAR CAMERA AT INTERVIEWEE FACE"
                                }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPulse,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (facial.activeMicroCues.isNotEmpty()) {
                            Text(
                                text = facial.activeMicroCues.take(3).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberCaution,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Camera Controls (unsized M3 IconButton preserves >= 48.dp touch target)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleEyeReticle,
                            modifier = Modifier.testTag("toggle_reticle_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.showEyeReticle) {
                                    Icons.Filled.Visibility
                                } else {
                                    Icons.Outlined.VisibilityOff
                                },
                                contentDescription = "Toggle ocular tracking overlay",
                                tint = CyanPulse,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = onToggleCamera,
                            modifier = Modifier.testTag("flip_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cameraswitch,
                                contentDescription = "Switch front and rear camera",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = onToggleFullScreen,
                            modifier = Modifier.testTag("toggle_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fullscreen,
                                contentDescription = stringResource(R.string.enter_fullscreen_scanner),
                                tint = CyanPulse,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            // Primary Action Deck (Calibrate / Live Scan / Analyze with AI)
            ScanControlDeck(
                scanPhase = uiState.scanPhase,
                phaseSeconds = uiState.phaseSeconds,
                targetDurationSec = uiState.liveScanDurationSec,
                isCalibrated = uiState.baseline.isCalibrated,
                onStartCalibration = onStartCalibration,
                onStartScan = onStartScan,
                onStopAndAnalyze = onStopAndAnalyze,
                onCancelPhase = onCancelPhase
            )

            // 4-Channel Real-Time Sensor Telemetry Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val pupilAccent = when {
                    abs(eye.pupilBaselineDeltaPercent) >= 10f -> CrimsonAlert
                    abs(eye.pupilBaselineDeltaPercent) >= 5.5f -> AmberCaution
                    else -> CyanPulse
                }
                TelemetryCard(
                    icon = Icons.Filled.CenterFocusStrong,
                    title = "PUPIL DILATION",
                    primaryValue = if (eye.faceDetected) {
                        String.format(Locale.US, "%+.1f%%", eye.pupilBaselineDeltaPercent)
                    } else {
                        "—"
                    },
                    secondaryValue = if (eye.faceDetected) {
                        String.format(Locale.US, "Ratio %.2f • Luma %.0f", eye.pupilDilationRatio, eye.ambientLuma)
                    } else {
                        "Awaiting eye lock"
                    },
                    accent = pupilAccent,
                    modifier = Modifier.weight(1f)
                )
                TelemetryCard(
                    icon = Icons.Filled.RemoveRedEye,
                    title = "EYE MOVEMENT",
                    primaryValue = if (eye.faceDetected) eye.gazeZone else "—",
                    secondaryValue = if (eye.faceDetected) {
                        String.format(Locale.US, "%.0f blinks/m • %d saccades", eye.blinkRatePerMin, eye.rapidSaccadeCount)
                    } else {
                        "Tracking iris vectors"
                    },
                    accent = if (eye.gazeZone == "Center") EmeraldSignal else AmberCaution,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val breathBpm = uiState.telemetry.combinedBreathBpm
                TelemetryCard(
                    icon = Icons.Filled.Air,
                    title = "BREATHING",
                    primaryValue = if (breathBpm > 0f) {
                        String.format(Locale.US, "%.1f BPM", breathBpm)
                    } else {
                        "Measuring"
                    },
                    secondaryValue = String.format(
                        Locale.US,
                        "Brow %.0f%% • Lip %.0f%%",
                        facial.browTension * 100f,
                        facial.lipCompression * 100f
                    ),
                    accent = if (breathBpm > 20f || voice.breathIrregularity > 0.45f) AmberCaution else CyanPulse,
                    modifier = Modifier.weight(1f)
                )
                TelemetryCard(
                    icon = Icons.Filled.GraphicEq,
                    title = "VOICE TONE",
                    primaryValue = if (voice.pitchHz > 0f) {
                        String.format(Locale.US, "%.0f Hz", voice.pitchHz)
                    } else {
                        "Silent"
                    },
                    secondaryValue = String.format(
                        Locale.US,
                        "Shift %+.0f%% • Jitter %.1f%%",
                        voice.pitchDeltaPercent,
                        voice.vocalJitterPercent
                    ),
                    accent = if (abs(voice.pitchDeltaPercent) > 12f || voice.vocalJitterPercent > 6f) {
                        CrimsonAlert
                    } else {
                        EmeraldSignal
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Live Polygraph Oscilloscope + Voice Waveform Panel
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = CyanPulse
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PolygraphOscilloscope(series = uiState.telemetry.series)
                    VoiceWaveformStrip(
                        samples = voice.waveformSamples,
                        isVoiceActive = voice.isVoiceDetected
                    )
                }
            }

            // Question Input & Quick Presets for Contextual AI Evaluation
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = EmeraldSignal
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "QUESTION CONTEXT",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPulse
                    )
                    OutlinedTextField(
                        value = uiState.questionText,
                        onValueChange = onQuestionChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.question_hint),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("question_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanPulse,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedContainerColor = ObsidianElevated,
                            unfocusedContainerColor = ObsidianElevated
                        )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PRESET_QUESTIONS.forEach { preset ->
                            FilterChip(
                                selected = uiState.questionText == preset,
                                onClick = { onQuestionChange(preset) },
                                label = {
                                    Text(
                                        text = preset,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyanPulse.copy(alpha = 0.2f),
                                    selectedLabelColor = CyanPulse
                                )
                            )
                        }
                    }
                }
            }

            // Live J.A.R.V.I.S. Tactical Follow-Up Question Prompter
            if (uiState.liveFollowUps.isNotEmpty()) {
                HoloPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("live_followup_prompter_card"),
                    accent = CyanPulse,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = CyanPulse,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "J.A.R.V.I.S. TACTICAL FOLLOW-UP PROMPTER",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CyanPulse
                                )
                            }
                            if (uiState.activeSubjectDossier != null && uiState.activeSubjectDossier.scanCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = EmeraldSignal.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.5f)),
                                    modifier = Modifier.testTag("scanner_dossier_badge")
                                ) {
                                    Text(
                                        text = "DOSSIER • ${uiState.activeSubjectDossier.scanCount} SCANS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldSignal,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Tap any reactive probe below to load it directly as your next interview question:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        uiState.liveFollowUps.forEachIndexed { idx, prompt ->
                            val tagColor = when {
                                prompt.triggerTag.contains("PRIOR", ignoreCase = true) ||
                                    prompt.triggerTag.contains("WITHHOLD", ignoreCase = true) -> CrimsonAlert
                                prompt.triggerTag.contains("OCULAR", ignoreCase = true) ||
                                    prompt.triggerTag.contains("VOCAL", ignoreCase = true) -> AmberCaution
                                else -> CyanPulse
                            }
                            OutlinedButton(
                                onClick = { onSelectFollowUpQuestion(prompt.question) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("live_followup_chip_$idx"),
                                shape = HoloButtonShape,
                                border = BorderStroke(1.dp, tagColor.copy(alpha = 0.55f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = prompt.triggerTag,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = tagColor
                                    )
                                    Text(
                                        text = prompt.question,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun FullScreenScannerView(
    uiState: VeriSenseUiState,
    facialAnalyzer: FacialOcularAnalyzer,
    onToggleCamera: () -> Unit,
    onToggleEyeReticle: () -> Unit,
    onExitFullScreen: () -> Unit,
    onStartCalibration: () -> Unit,
    onStartScan: () -> Unit,
    onStopAndAnalyze: () -> Unit,
    onCancelPhase: () -> Unit,
    modifier: Modifier = Modifier,
    onClearIdentifiedSubject: () -> Unit = {}
) {
    val eye = uiState.telemetry.eye
    val facial = uiState.telemetry.facial
    val voice = uiState.telemetry.voice
    val stress = uiState.telemetry.compositeStressIndex
    val stressColor = when {
        stress >= 68 -> CrimsonAlert
        stress >= 42 -> AmberCaution
        else -> EmeraldSignal
    }
    val lockColor = if (eye.faceDetected) EmeraldSignal else AmberCaution

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        CameraPreviewSurface(
            useFrontCamera = uiState.useFrontCamera,
            analyzer = facialAnalyzer,
            modifier = Modifier.fillMaxSize()
        )

        OcularHudOverlay(
            eyeTelemetry = eye,
            scanPhase = uiState.scanPhase,
            showEyeReticle = uiState.showEyeReticle,
            isFullScreen = true,
            modifier = Modifier.fillMaxSize()
        )

        if (uiState.showLiveFaceLabels || uiState.activeIdentifiedSubject != null) {
            LiveFaceDiagnosisOverlay(
                telemetry = uiState.telemetry,
                scanPhase = uiState.scanPhase,
                isFullScreen = true,
                identifiedSubject = uiState.activeIdentifiedSubject,
                onClearIdentifiedSubject = onClearIdentifiedSubject,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top floating status + camera/exit controls
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(ObsidianVoid.copy(alpha = 0.82f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ObsidianVoid.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, lockColor.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(lockColor)
                            )
                            Text(
                                text = when (uiState.scanPhase) {
                                    ScanPhase.CALIBRATING -> "CALIBRATING ${uiState.phaseSeconds}s"
                                    ScanPhase.SCANNING -> "REC ${formatDurationClock(uiState.phaseSeconds)} / ${formatDurationClock(uiState.liveScanDurationSec)}"
                                    ScanPhase.ANALYZING -> "AI ANALYZING…"
                                    ScanPhase.READY -> if (eye.faceDetected) "OCULAR LOCK" else "ALIGN FACE"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ObsidianVoid.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, stressColor.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "LOAD $stress%",
                            style = MaterialTheme.typography.labelSmall,
                            color = stressColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = ObsidianVoid.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f))
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleEyeReticle,
                            modifier = Modifier.testTag("toggle_reticle_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.showEyeReticle) {
                                    Icons.Filled.Visibility
                                } else {
                                    Icons.Outlined.VisibilityOff
                                },
                                contentDescription = "Toggle ocular tracking overlay",
                                tint = CyanPulse,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = onToggleCamera,
                            modifier = Modifier.testTag("flip_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cameraswitch,
                                contentDescription = "Switch front and rear camera",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = onExitFullScreen,
                            modifier = Modifier.testTag("toggle_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FullscreenExit,
                                contentDescription = stringResource(R.string.exit_fullscreen_scanner),
                                tint = CyanPulse,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom floating telemetry strip + scan control deck
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, ObsidianVoid.copy(alpha = 0.90f))
                    )
                )
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FullScreenMetricChip(
                    label = "PUPIL",
                    value = if (eye.faceDetected) {
                        String.format(Locale.US, "%+.1f%%", eye.pupilBaselineDeltaPercent)
                    } else {
                        "—"
                    },
                    accent = if (abs(eye.pupilBaselineDeltaPercent) >= 10f) CrimsonAlert else CyanPulse,
                    modifier = Modifier.weight(1f)
                )
                FullScreenMetricChip(
                    label = "GAZE",
                    value = if (eye.faceDetected) eye.gazeZone else "—",
                    accent = if (eye.gazeZone == "Center") EmeraldSignal else AmberCaution,
                    modifier = Modifier.weight(1f)
                )
                FullScreenMetricChip(
                    label = "BREATH",
                    value = if (uiState.telemetry.combinedBreathBpm > 0f) {
                        String.format(Locale.US, "%.0f BPM", uiState.telemetry.combinedBreathBpm)
                    } else {
                        "—"
                    },
                    accent = CyanPulse,
                    modifier = Modifier.weight(1f)
                )
                FullScreenMetricChip(
                    label = "VOICE",
                    value = if (voice.pitchHz > 0f) {
                        String.format(Locale.US, "%.0f Hz", voice.pitchHz)
                    } else {
                        "Silent"
                    },
                    accent = if (abs(voice.pitchDeltaPercent) > 12f) CrimsonAlert else EmeraldSignal,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (eye.faceDetected) {
                        "LIP-READ: ${facial.visemeState}"
                    } else if (uiState.useFrontCamera) {
                        "SELFIE CAM • ALIGN FACE"
                    } else {
                        "INTERVIEW CAM • POINT AT SUBJECT"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (facial.activeMicroCues.isNotEmpty()) {
                    Text(
                        text = facial.activeMicroCues.take(2).joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberCaution,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            ScanControlDeck(
                scanPhase = uiState.scanPhase,
                phaseSeconds = uiState.phaseSeconds,
                targetDurationSec = uiState.liveScanDurationSec,
                isCalibrated = uiState.baseline.isCalibrated,
                onStartCalibration = onStartCalibration,
                onStartScan = onStartScan,
                onStopAndAnalyze = onStopAndAnalyze,
                onCancelPhase = onCancelPhase
            )
        }
    }
}

@Composable
private fun FullScreenMetricChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ObsidianVoid.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ScanControlDeck(
    scanPhase: ScanPhase,
    phaseSeconds: Int,
    targetDurationSec: Int,
    isCalibrated: Boolean,
    onStartCalibration: () -> Unit,
    onStartScan: () -> Unit,
    onStopAndAnalyze: () -> Unit,
    onCancelPhase: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (scanPhase) {
            ScanPhase.READY -> {
                OutlinedButton(
                    onClick = onStartCalibration,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("calibrate_button"),
                    shape = HoloButtonShape,
                    border = BorderStroke(1.2.dp, if (isCalibrated) EmeraldSignal else AmberCaution),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = if (isCalibrated) Icons.Filled.CheckCircle else Icons.Filled.Tune,
                        contentDescription = null,
                        tint = if (isCalibrated) EmeraldSignal else AmberCaution,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (isCalibrated) R.string.recalibrate_baseline else R.string.calibrate_baseline
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isCalibrated) EmeraldSignal else AmberCaution,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onStartScan,
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp)
                        .testTag("scan_action_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Start Scan (${formatDurationHuman(targetDurationSec)})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            ScanPhase.CALIBRATING -> {
                OutlinedButton(
                    onClick = onCancelPhase,
                    modifier = Modifier
                        .weight(0.9f)
                        .height(52.dp)
                        .testTag("cancel_phase_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.cancel_scan))
                }
                Surface(
                    modifier = Modifier
                        .weight(1.4f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = AmberCaution.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, AmberCaution)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "HOLD NEUTRAL FACE • ${phaseSeconds}s",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmberCaution
                        )
                    }
                }
            }

            ScanPhase.SCANNING -> {
                val minReached = phaseSeconds >= MIN_SCAN_DURATION_SEC
                val minRemaining = (MIN_SCAN_DURATION_SEC - phaseSeconds).coerceAtLeast(0)
                OutlinedButton(
                    onClick = onCancelPhase,
                    modifier = Modifier
                        .weight(0.75f)
                        .height(52.dp)
                        .testTag("cancel_phase_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.cancel_scan))
                }

                Button(
                    onClick = onStopAndAnalyze,
                    enabled = minReached,
                    modifier = Modifier
                        .weight(1.55f)
                        .height(52.dp)
                        .testTag("scan_action_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonAlert,
                        contentColor = Color.White,
                        disabledContainerColor = AmberCaution.copy(alpha = 0.22f),
                        disabledContentColor = AmberCaution
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (minReached) {
                            "${stringResource(R.string.stop_and_analyze)} (${formatDurationClock(phaseSeconds)})"
                        } else {
                            "Min 30s (${minRemaining}s left)"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }

            ScanPhase.ANALYZING -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = CyanPulse.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CyanPulse)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "GEMINI MULTIMODAL ANALYSIS IN PROGRESS…",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPulse
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryCard(
    icon: ImageVector,
    title: String,
    primaryValue: String,
    secondaryValue: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    HoloPanel(
        modifier = modifier,
        accent = accent,
        contentPadding = 12.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.titleLarge,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = secondaryValue,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CameraPreviewSurface(
    useFrontCamera: Boolean,
    analyzer: FacialOcularAnalyzer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(useFrontCamera, lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var cameraProvider: ProcessCameraProvider? = null

        val listener = Runnable {
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        it.setAnalyzer(executor, analyzer)
                    }

                val preferredSelector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                val fallbackSelector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                val selector = when {
                    provider.hasCamera(preferredSelector) -> preferredSelector
                    provider.hasCamera(fallbackSelector) -> fallbackSelector
                    else -> preferredSelector
                }
                analyzer.isMirrored = (selector == CameraSelector.DEFAULT_FRONT_CAMERA)

                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            } catch (e: Exception) {
                Log.e(TAG, "CameraX binding failed", e)
            }
        }

        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            try {
                cameraProvider?.unbindAll()
            } catch (_: Exception) {
            }
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}

@Composable
private fun PermissionOnboardingView(
    hasCamera: Boolean,
    hasAudio: Boolean,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    FuturisticBackdrop(
        modifier = modifier
    ) {
        HoloPanel(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(20.dp)
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            accent = CyanPulse,
            contentPadding = 20.dp
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_biometric_hero_1797699687567),
                    contentDescription = "VeriSense ocular iris and voice waveform illustration",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .clip(HoloCardShape),
                    contentScale = ContentScale.Crop
                )

                Text(
                    text = stringResource(R.string.permission_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = stringResource(R.string.permission_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PermissionStatusBadge("CAMERA (PUPIL/FACE)", hasCamera, Modifier.weight(1f))
                    PermissionStatusBadge("MIC (VOICE/BREATH)", hasAudio, Modifier.weight(1f))
                }

                Button(
                    onClick = onRequestPermissions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("grant_permissions_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Text(
                        text = stringResource(R.string.permission_cta),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusBadge(label: String, granted: Boolean, modifier: Modifier = Modifier) {
    val color = if (granted) EmeraldSignal else AmberCaution
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = if (granted) "✓ $label" else "• $label",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
