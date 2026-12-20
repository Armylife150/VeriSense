package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ScanPhase
import com.example.ui.components.FuturisticBackdrop
import com.example.ui.components.HoloButtonShape
import com.example.ui.components.HoloCardShape
import com.example.ui.components.HoloPanel
import com.example.ui.theme.AmberCaution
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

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
                    text = "Video Lie Analyzer",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "IMPORT ANY RECORDED CLIP • AI LIP-READING, EYES, FACS & VOICE DECEPTION",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse
                )
            }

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
                            if (video.thumbnail != null) {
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
