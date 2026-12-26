package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.ActiveIdentifiedSubject
import com.example.model.ScanPhase
import com.example.sensors.ScreenCaptureLiveState
import com.example.sensors.ScreenCaptureService
import com.example.sensors.ScreenCaptureStateHolder
import com.example.ui.components.FuturisticBackdrop
import com.example.ui.components.HoloButtonShape
import com.example.ui.components.HoloPanel
import com.example.ui.components.formatDurationClock
import com.example.ui.components.formatDurationHuman
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.viewmodel.VeriSenseUiState
import java.util.Locale

@Composable
fun VideoImportScreen(
    uiState: VeriSenseUiState,
    onVideoSelected: (android.content.Context, android.net.Uri) -> Unit,
    onClearVideo: () -> Unit,
    onQuestionContextChange: (String) -> Unit,
    onAnalyzeVideo: (android.content.Context) -> Unit,
    modifier: Modifier = Modifier,
    screenWatchState: ScreenCaptureLiveState = ScreenCaptureLiveState()
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var canDrawOverlay by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }

    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        canDrawOverlay = Settings.canDrawOverlays(context)
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            canDrawOverlay = Settings.canDrawOverlays(context)
            val startIntent = ScreenCaptureService.createStartIntent(
                context = context,
                resultCode = result.resultCode,
                resultData = data,
                durationSec = uiState.liveScanDurationSec,
                questionContext = uiState.videoQuestionContext,
                enableFloatingHud = canDrawOverlay
            )
            ContextCompat.startForegroundService(context, startIntent)
        }
    }

    val launchProjectionPrompt = {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr != null) {
            ScreenCaptureStateHolder.clearError()
            projectionLauncher.launch(mgr.createScreenCaptureIntent())
        }
    }

    val screenWatchPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Proceed with MediaProjection regardless; audio & notification features degrade gracefully if denied
        launchProjectionPrompt()
    }

    val startScreenWatch = {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            screenWatchPermLauncher.launch(needed.toTypedArray())
        } else {
            launchProjectionPrompt()
        }
    }

    // Zero-permission Android Photo Picker (Play Policy compliant)
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onVideoSelected(context, uri)
        }
    }

    val launchPicker = {
        videoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    FuturisticBackdrop(
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    text = "Video & Screen Lie Analyzer",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "WATCH YOUTUBE / NEWS ON SCREEN OR IMPORT ANY RECORDED CLIP",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse
                )
            }

            // Live Screen Video Watch Panel (YouTube, News, Live Streams)
            LiveScreenWatchPanel(
                screenWatchState = screenWatchState,
                identifiedSubject = uiState.activeIdentifiedSubject ?: screenWatchState.identifiedSubject,
                targetDurationSec = uiState.liveScanDurationSec,
                canDrawOverlay = canDrawOverlay,
                isAnalyzing = uiState.scanPhase == ScanPhase.ANALYZING,
                onStartWatch = startScreenWatch,
                onStopAndAnalyze = {
                    context.startService(ScreenCaptureService.createStopAndAnalyzeIntent(context))
                },
                onCancelWatch = {
                    context.startService(ScreenCaptureService.createCancelIntent(context))
                },
                onRequestOverlayPermission = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        "package:${context.packageName}".toUri()
                    )
                    overlaySettingsLauncher.launch(intent)
                }
            )

            // Video Preview or Picker Hero Panel
            val video = uiState.importedVideo
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = if (video != null) EmeraldSignal else CyanPulse,
                contentPadding = 16.dp
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (uiState.isLoadingVideoMeta) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = CyanPulse)
                                Text(
                                    text = "Inspecting video stream…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (video == null) {
                        Image(
                            painter = painterResource(id = R.drawable.img_biometric_hero_1797699687567),
                            contentDescription = "Import video biometric preview",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(175.dp)
                                .clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Crop
                        )

                        Text(
                            text = stringResource(R.string.video_import_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.video_import_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = launchPicker,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("pick_video_button"),
                            shape = HoloButtonShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanPulse,
                                contentColor = ObsidianVoid
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.select_video_cta),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(ObsidianElevated)
                        ) {
                            if (video.thumbnail != null && !video.thumbnail.isRecycled) {
                                Image(
                                    bitmap = video.thumbnail.asImageBitmap(),
                                    contentDescription = "Selected video thumbnail",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Movie,
                                    contentDescription = "Video file",
                                    tint = CyanPulse,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .align(Alignment.Center)
                                )
                            }

                            IconButton(
                                onClick = onClearVideo,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .testTag("clear_video_button")
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = ObsidianVoid.copy(alpha = 0.78f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove selected video",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .padding(6.dp)
                                            .size(20.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val durationSec = video.durationMs / 1000.0
                                val sizeMb = video.sizeBytes / (1024.0 * 1024.0)
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.1fs • %dx%d • %.1f MB",
                                        durationSec,
                                        video.width,
                                        video.height,
                                        sizeMb
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            val modeColor = if (video.supportsFullVideoUpload) EmeraldSignal else AmberCaution
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = modeColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, modeColor.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = modeColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (video.supportsFullVideoUpload) "FULL A/V AI" else "12-FRAME + VOICE AI",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = modeColor
                                    )
                                }
                            }
                        }

                        if (!video.supportsFullVideoUpload) {
                            Text(
                                text = "Clip exceeds 16 MB inline video cap; VeriSense extracts the full voice audio track + 12 chronological keyframes, binocular eye crops, and macro lip-reading frames.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberCaution
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = launchPicker,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("replace_video_button"),
                                shape = HoloButtonShape,
                                border = BorderStroke(1.dp, ObsidianBorder)
                            ) {
                                Text("Change Clip", style = MaterialTheme.typography.labelLarge)
                            }

                            Button(
                                onClick = { onAnalyzeVideo(context) },
                                enabled = uiState.scanPhase != ScanPhase.ANALYZING,
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(50.dp)
                                    .testTag("analyze_video_button"),
                                shape = HoloButtonShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CyanPulse,
                                    contentColor = ObsidianVoid
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.analyze_video_cta),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Optional Context / Question Panel
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = CyanPulse
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "STATEMENT / QUESTION CONTEXT (OPTIONAL)",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPulse
                    )
                    OutlinedTextField(
                        value = uiState.videoQuestionContext,
                        onValueChange = onQuestionContextChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.video_context_hint),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_context_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanPulse,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedContainerColor = ObsidianElevated,
                            unfocusedContainerColor = ObsidianElevated
                        )
                    )
                }
            }

            // How Imported Video Analysis Works Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "For highest recorded-video accuracy, use a well-lit clip with the speaker's face, eyes, and lips clearly visible. VeriSense analyzes frame-by-frame pupil shifts, gaze aversion, FACS micro-expressions, viseme lip-reading, and voice pitch/jitter, then generates a Truth % vs. Lie % estimate and timestamped Q&A log.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun LiveScreenWatchPanel(
    screenWatchState: ScreenCaptureLiveState,
    identifiedSubject: ActiveIdentifiedSubject? = screenWatchState.identifiedSubject,
    targetDurationSec: Int,
    canDrawOverlay: Boolean,
    isAnalyzing: Boolean,
    onStartWatch: () -> Unit,
    onStopAndAnalyze: () -> Unit,
    onCancelWatch: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val accent = if (screenWatchState.isActive) CyberMagenta else CyanPulse
    HoloPanel(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_screen_watch_card"),
        accent = accent,
        contentPadding = 16.dp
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
                        imageVector = if (screenWatchState.isActive) {
                            Icons.Filled.CastConnected
                        } else {
                            Icons.Filled.LiveTv
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.screen_watch_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (screenWatchState.isActive) {
                                "LIVE • ${formatDurationClock(screenWatchState.elapsedSec)} / ${formatDurationClock(screenWatchState.targetDurationSec)} • ${screenWatchState.audioSourceLabel.uppercase()}"
                            } else {
                                "YOUTUBE • NEWS • LIVESTREAMS (${formatDurationHuman(targetDurationSec)} WINDOW)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = accent
                        )
                    }
                }
            }

            if (identifiedSubject != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CyanPulse.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("screen_watch_flock_id_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(CyanPulse)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ID LOCK // ${identifiedSubject.fullName.uppercase()}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CyanPulse,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = identifiedSubject.compactSubline.ifBlank { "Flock-ID tag pinned to live tracking feed" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (screenWatchState.isActive) {
                val livePreviewBitmap by ScreenCaptureStateHolder.liveTrackingPreview.collectAsStateWithLifecycle()
                val outcomeAccent = when {
                    !screenWatchState.faceDetected -> CyanPulse
                    screenWatchState.probableLiePercent >= 66 -> CrimsonAlert
                    screenWatchState.probableLiePercent >= 50 -> CyberMagenta
                    screenWatchState.probableLiePercent >= 34 -> AmberCaution
                    else -> EmeraldSignal
                }

                // Live AI Vision Window — shows WHO and WHAT the AI is currently seeing & tracking on screen
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianVoid,
                    border = BorderStroke(1.2.dp, outcomeAccent.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("screen_watch_tracking_window")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(152.dp)
                                .background(ObsidianVoid)
                        ) {
                            val safePreviewBitmap = livePreviewBitmap?.takeIf { !it.isRecycled }
                            if (safePreviewBitmap != null) {
                                Image(
                                    bitmap = safePreviewBitmap.asImageBitmap(),
                                    contentDescription = "Live preview of who and what the AI is tracking on screen",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CastConnected,
                                        contentDescription = null,
                                        tint = CyanPulse,
                                        modifier = Modifier.size(30.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "AI VISION WINDOW ACTIVE",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = CyanPulse
                                    )
                                    Text(
                                        text = "Open YouTube or News — tracked face, eyes & lips appear live here and in the floating HUD.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Top-left live lock badge inside the preview window
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = ObsidianVoid.copy(alpha = 0.82f),
                                border = BorderStroke(1.dp, outcomeAccent.copy(alpha = 0.75f)),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = if (screenWatchState.faceDetected) {
                                        "LOCKED • ${screenWatchState.trackedSubjectLabel}"
                                    } else {
                                        "AI VISION • SCANNING SCREEN"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = outcomeAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianElevated.copy(alpha = 0.85f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "WHO: ${screenWatchState.trackedSubjectLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = CyanPulse,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "TRACKING: ${screenWatchState.trackedTargetsSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianVoid.copy(alpha = 0.8f),
                    border = BorderStroke(1.dp, outcomeAccent.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("screen_watch_live_status")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(outcomeAccent)
                                )
                                Text(
                                    text = screenWatchState.probableOutcomeLabel.uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = outcomeAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "T ${screenWatchState.probableTruthPercent}% / L ${screenWatchState.probableLiePercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }

                        val truthWeight = screenWatchState.probableTruthPercent.coerceIn(5, 95) / 100f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.12f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(truthWeight)
                                    .fillMaxHeight()
                                    .background(EmeraldSignal)
                            )
                            Box(
                                modifier = Modifier
                                    .weight((1f - truthWeight).coerceAtLeast(0.05f))
                                    .fillMaxHeight()
                                    .background(CrimsonAlert)
                            )
                        }

                        Text(
                            text = "AI SEEING: " + screenWatchState.liveObservations
                                .ifEmpty { listOf("Switch to YouTube or News video…") }
                                .joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancelWatch,
                        modifier = Modifier
                            .weight(0.85f)
                            .height(50.dp)
                            .testTag("cancel_screen_watch_button"),
                        shape = HoloButtonShape,
                        border = BorderStroke(1.dp, ObsidianBorder)
                    ) {
                        Text(text = stringResource(R.string.cancel_scan))
                    }
                    Button(
                        onClick = onStopAndAnalyze,
                        modifier = Modifier
                            .weight(1.4f)
                            .height(50.dp)
                            .testTag("stop_screen_watch_button"),
                        shape = HoloButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyberMagenta,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.screen_watch_stop_analyze),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.screen_watch_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!screenWatchState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = screenWatchState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberCaution
                    )
                }

                // Optional floating HUD permission toggle row (gives live pill right on top of YouTube/News)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianElevated,
                    border = BorderStroke(
                        1.dp,
                        if (canDrawOverlay) EmeraldSignal.copy(alpha = 0.45f) else ObsidianBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Layers,
                                contentDescription = null,
                                tint = if (canDrawOverlay) EmeraldSignal else AmberCaution,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.screen_watch_floating_hud_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (canDrawOverlay) {
                                        stringResource(R.string.screen_watch_floating_hud_enabled)
                                    } else {
                                        stringResource(R.string.screen_watch_floating_hud_optional)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!canDrawOverlay) {
                            OutlinedButton(
                                onClick = onRequestOverlayPermission,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("enable_floating_hud_button"),
                                shape = HoloButtonShape,
                                border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = "Enable",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmberCaution
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Floating HUD ready",
                                tint = EmeraldSignal,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Button(
                    onClick = onStartWatch,
                    enabled = !isAnalyzing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_screen_watch_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberMagenta,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.LiveTv,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.screen_watch_start_cta),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
