package com.example.ui.components

import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HistoryEdu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.DetailedLogEntry
import com.example.model.EvidenceMediaType
import com.example.sensors.EvidenceMediaStore
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateTextSecondary
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay

private const val TAG = "EvidenceMediaPlayer"

@Composable
fun EvidenceMediaSection(
    mediaType: EvidenceMediaType,
    mediaFileName: String,
    snapshotFileName: String,
    modifier: Modifier = Modifier
) {
    if (mediaType == EvidenceMediaType.NONE && mediaFileName.isBlank() && snapshotFileName.isBlank()) {
        return
    }

    val context = LocalContext.current
    val mediaStore = remember(context) { EvidenceMediaStore(context.applicationContext) }
    val primaryFile = remember(mediaFileName) {
        if (mediaFileName.isNotBlank()) mediaStore.resolveExistingFile(mediaFileName) else null
    }
    val snapshotFile = remember(snapshotFileName) {
        if (snapshotFileName.isNotBlank()) mediaStore.resolveExistingFile(snapshotFileName) else null
    }

    when (mediaType) {
        EvidenceMediaType.VIDEO -> {
            if (primaryFile != null) {
                VideoEvidencePlayerCard(
                    videoFile = primaryFile,
                    modifier = modifier
                )
            } else {
                MissingMediaNoticeCard(
                    label = "VIDEO EVIDENCE RECORD",
                    body = "Original video clip is stored locally on the device that ran the scan. The full AI Q&A transcript and detailed log remain synced below.",
                    modifier = modifier
                )
            }
        }

        EvidenceMediaType.LIVE_SCAN -> {
            if (primaryFile != null || snapshotFile != null) {
                LiveCaptureReviewCard(
                    audioFile = primaryFile,
                    snapshotFile = snapshotFile,
                    modifier = modifier
                )
            } else {
                MissingMediaNoticeCard(
                    label = "LIVE SCAN EVIDENCE",
                    body = "Recorded audio and face snapshot stay private on the capturing device. The complete AI Q&A log is available below.",
                    modifier = modifier
                )
            }
        }

        EvidenceMediaType.NONE -> Unit
    }
}

@Composable
private fun VideoEvidencePlayerCard(
    videoFile: File,
    modifier: Modifier = Modifier
) {
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isPrepared by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPlaying, isPrepared) {
        while (isPlaying && isPrepared) {
            val vv = videoViewRef
            if (vv != null) {
                try {
                    positionMs = vv.currentPosition.coerceAtLeast(0)
                    val d = vv.duration
                    if (d > 0) durationMs = d
                    if (!vv.isPlaying && positionMs >= (durationMs - 150).coerceAtLeast(0) && durationMs > 0) {
                        isPlaying = false
                    }
                } catch (_: Exception) {
                }
            }
            delay(200L)
        }
    }

    DisposableEffect(videoFile.absolutePath) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Exception) {
            }
            videoViewRef = null
        }
    }

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_evidence_player_card"),
        accent = CyberMagenta,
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
                        imageVector = Icons.Filled.Movie,
                        contentDescription = null,
                        tint = CyberMagenta,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "VIDEO EVIDENCE PLAYBACK",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyberMagenta
                    )
                }
                Text(
                    text = "${formatDurationMs(positionMs)} / ${formatDurationMs(durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianVoid),
                contentAlignment = Alignment.Center
            ) {
                if (playbackError != null) {
                    Text(
                        text = playbackError ?: "Unable to play video clip.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberCaution,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(Uri.fromFile(videoFile))
                                setOnPreparedListener { mp ->
                                    isPrepared = true
                                    durationMs = mp.duration.coerceAtLeast(0)
                                    // Show first frame cleanly before user hits play
                                    seekTo(1)
                                }
                                setOnCompletionListener {
                                    isPlaying = false
                                    positionMs = durationMs
                                }
                                setOnErrorListener { _, what, extra ->
                                    Log.w(TAG, "VideoView playback error what=$what extra=$extra")
                                    isPlaying = false
                                    playbackError = "Video codec preview unavailable on this device."
                                    true
                                }
                                videoViewRef = this
                            }
                        }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = {
                        val vv = videoViewRef ?: return@IconButton
                        if (playbackError != null) return@IconButton
                        try {
                            if (isPlaying) {
                                vv.pause()
                                isPlaying = false
                            } else {
                                if (durationMs > 0 && positionMs >= durationMs - 200) {
                                    vv.seekTo(0)
                                    positionMs = 0
                                }
                                vv.start()
                                isPlaying = true
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Video toggle failed", e)
                        }
                    },
                    modifier = Modifier.testTag("video_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause video evidence" else "Play video evidence",
                        tint = CyanPulse,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Slider(
                    value = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                    onValueChange = { fraction ->
                        val target = (fraction * durationMs).toInt().coerceIn(0, durationMs)
                        positionMs = target
                        try {
                            videoViewRef?.seekTo(target)
                        } catch (_: Exception) {
                        }
                    },
                    enabled = isPrepared && durationMs > 0,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = CyberMagenta,
                        activeTrackColor = CyanPulse,
                        inactiveTrackColor = ObsidianElevated
                    )
                )

                IconButton(
                    onClick = {
                        val vv = videoViewRef ?: return@IconButton
                        try {
                            vv.seekTo(0)
                            positionMs = 0
                            vv.start()
                            isPlaying = true
                        } catch (_: Exception) {
                        }
                    },
                    modifier = Modifier.testTag("video_replay_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Replay,
                        contentDescription = "Replay video from start",
                        tint = CyberMagenta,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveCaptureReviewCard(
    audioFile: File?,
    snapshotFile: File?,
    modifier: Modifier = Modifier
) {
    val snapshotBitmap = remember(snapshotFile?.absolutePath) {
        snapshotFile?.let { file ->
            try {
                BitmapFactory.decodeFile(file.absolutePath)
            } catch (_: Exception) {
                null
            }
        }
    }

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            val mp = mediaPlayer
            if (mp != null) {
                try {
                    if (mp.isPlaying) {
                        positionMs = mp.currentPosition.coerceAtLeast(0)
                        durationMs = mp.duration.coerceAtLeast(0)
                    } else {
                        isPlaying = false
                    }
                } catch (_: Exception) {
                    isPlaying = false
                }
            }
            delay(150L)
        }
    }

    DisposableEffect(audioFile?.absolutePath) {
        onDispose {
            try {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            } catch (_: Exception) {
            }
            mediaPlayer = null
        }
    }

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_evidence_review_card"),
        accent = CyanPulse,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "CAPTURED SCAN EVIDENCE",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanPulse
                )
            }

            if (snapshotBitmap != null) {
                Image(
                    bitmap = snapshotBitmap.asImageBitmap(),
                    contentDescription = "Captured response face frame",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
            }

            if (audioFile != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianVoid.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = {
                                try {
                                    if (isPlaying) {
                                        mediaPlayer?.pause()
                                        isPlaying = false
                                    } else {
                                        val mp = mediaPlayer ?: MediaPlayer().apply {
                                            setAudioAttributes(
                                                AudioAttributes.Builder()
                                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                                    .build()
                                            )
                                            setDataSource(audioFile.absolutePath)
                                            prepare()
                                            durationMs = duration.coerceAtLeast(0)
                                            setOnCompletionListener {
                                                isPlaying = false
                                                positionMs = durationMs
                                            }
                                            mediaPlayer = this
                                        }
                                        if (durationMs > 0 && positionMs >= durationMs - 150) {
                                            mp.seekTo(0)
                                            positionMs = 0
                                        }
                                        mp.start()
                                        isPlaying = true
                                    }
                                } catch (e: Exception) {
                                    Log.w(TAG, "Audio evidence playback failed", e)
                                    isPlaying = false
                                }
                            },
                            modifier = Modifier.testTag("audio_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause response audio" else "Play response audio",
                                tint = CyanPulse
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Recorded Subject Response Audio",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${formatDurationMs(positionMs)} / ${formatDurationMs(durationMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanPulse
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = CyberMagenta,
                                trackColor = ObsidianElevated,
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MissingMediaNoticeCard(
    label: String,
    body: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = HoloCardShape,
        color = ObsidianElevated,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.VideocamOff,
                contentDescription = null,
                tint = SlateTextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DetailedInvestigationLogCard(
    questionAsked: String,
    subjectResponse: String,
    detailedLog: List<DetailedLogEntry>,
    modifier: Modifier = Modifier
) {
    if (questionAsked.isBlank() && subjectResponse.isBlank() && detailedLog.isEmpty()) {
        return
    }

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("detailed_ai_log_card"),
        accent = CyanPulse,
        contentPadding = 16.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Clean header row with compact exchange counter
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
                        imageVector = Icons.Filled.HistoryEdu,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "AI DETAILED Q&A INVESTIGATION LOG",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = CyanPulse,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (detailedLog.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = CyanPulse.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "${detailedLog.size} ${if (detailedLog.size == 1) "ENTRY" else "ENTRIES"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanPulse,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Single unified, uncluttered Q&A executive summary block with slim left accent rails
            if (questionAsked.isNotBlank() || subjectResponse.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianVoid.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.75f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (questionAsked.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(CyanPulse)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "QUESTION ASKED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanPulse
                                    )
                                    Text(
                                        text = "“$questionAsked”",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (questionAsked.isNotBlank() && subjectResponse.isNotBlank()) {
                            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))
                        }

                        if (subjectResponse.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(CyberMagenta)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "RESPONSE GIVEN",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyberMagenta
                                    )
                                    Text(
                                        text = "“$subjectResponse”",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Sleek chronological vertical timeline rail
            if (detailedLog.isNotEmpty()) {
                Text(
                    text = "TIMELINE & AI OBSERVATIONS",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateTextSecondary
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    detailedLog.forEachIndexed { index, entry ->
                        DetailedLogEntryRow(
                            index = index + 1,
                            entry = entry,
                            isLast = index == detailedLog.lastIndex
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailedLogEntryRow(
    index: Int,
    entry: DetailedLogEntry,
    isLast: Boolean
) {
    val cueAccent = when {
        entry.cueFlag.contains("calm", ignoreCase = true) ||
            entry.cueFlag.contains("steady", ignoreCase = true) ||
            entry.cueFlag.contains("truth", ignoreCase = true) ||
            entry.cueFlag.contains("match", ignoreCase = true) -> EmeraldSignal
        entry.cueFlag.contains("spike", ignoreCase = true) ||
            entry.cueFlag.contains("strain", ignoreCase = true) ||
            entry.cueFlag.contains("press", ignoreCase = true) ||
            entry.cueFlag.contains("delight", ignoreCase = true) ||
            entry.cueFlag.contains("lie", ignoreCase = true) -> CyberMagenta
        entry.cueFlag.isNotBlank() -> AmberCaution
        else -> CyanPulse
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Vertical timeline indicator column
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(14.dp)
        ) {
            Spacer(modifier = Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(cueAccent)
            )
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .padding(top = 4.dp)
                        .background(ObsidianBorder.copy(alpha = 0.65f))
                )
            }
        }

        // Clean right-hand content column
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 2.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.timestampLabel}  •  Step $index",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = CyanPulse
                )

                if (entry.cueFlag.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = cueAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, cueAccent.copy(alpha = 0.42f))
                    ) {
                        Text(
                            text = entry.cueFlag,
                            style = MaterialTheme.typography.labelSmall,
                            color = cueAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (entry.questionAsked.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "Asked",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateTextSecondary
                    )
                    Text(
                        text = entry.questionAsked,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (entry.responseGiven.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "Response",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyberMagenta
                    )
                    Text(
                        text = "“${entry.responseGiven}”",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (entry.aiObservation.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ObsidianElevated.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = entry.aiObservation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            if (!isLast) {
                HorizontalDivider(
                    color = ObsidianBorder.copy(alpha = 0.35f),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

internal fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
