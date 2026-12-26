package com.example.ui.components

import android.graphics.Bitmap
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateTextSecondary
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val TAG = "EvidenceMediaPlayer"

data class TimelineSeekRequest(
    val targetMs: Int,
    val requestId: Long = System.nanoTime()
)

/**
 * Parses chronological AI log timestamp labels ("00:04", "1:25", "00:01:12", "12s", "4.5s")
 * into milliseconds for direct seek-to-flag replay.
 */
fun parseTimestampLabelToMs(label: String): Int? {
    val trimmed = label.trim()
    if (trimmed.isBlank()) return null
    val colonMatch = Regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?").find(trimmed)
    if (colonMatch != null) {
        val g1 = colonMatch.groupValues[1].toIntOrNull() ?: return null
        val g2 = colonMatch.groupValues[2].toIntOrNull() ?: return null
        val g3 = colonMatch.groupValues[3].toIntOrNull()
        val totalSec = if (g3 != null) (g1 * 3600) + (g2 * 60) + g3 else (g1 * 60) + g2
        return (totalSec * 1000).coerceAtLeast(0)
    }
    val secMatch = Regex("(\\d+(?:\\.\\d+)?)\\s*s\\b", RegexOption.IGNORE_CASE).find(trimmed)
    if (secMatch != null) {
        val sec = secMatch.groupValues[1].toDoubleOrNull() ?: return null
        return Math.round(sec * 1000.0).toInt().coerceAtLeast(0)
    }
    return null
}

@Composable
fun EvidenceMediaSection(
    mediaType: EvidenceMediaType,
    mediaFileName: String,
    snapshotFileName: String,
    modifier: Modifier = Modifier,
    detailedLog: List<DetailedLogEntry> = emptyList(),
    seekRequest: TimelineSeekRequest? = null,
    onSelectMarkerMs: ((Int) -> Unit)? = null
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
                    detailedLog = detailedLog,
                    seekRequest = seekRequest,
                    onSelectMarkerMs = onSelectMarkerMs,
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
                    detailedLog = detailedLog,
                    seekRequest = seekRequest,
                    onSelectMarkerMs = onSelectMarkerMs,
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
    modifier: Modifier = Modifier,
    detailedLog: List<DetailedLogEntry> = emptyList(),
    seekRequest: TimelineSeekRequest? = null,
    onSelectMarkerMs: ((Int) -> Unit)? = null
) {
    var videoViewRef by remember(videoFile.absolutePath) { mutableStateOf<VideoView?>(null) }
    var isPlaying by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var isPrepared by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var playbackError by remember(videoFile.absolutePath) { mutableStateOf<String?>(null) }
    var positionMs by remember(videoFile.absolutePath) { mutableIntStateOf(0) }
    var durationMs by remember(videoFile.absolutePath) { mutableIntStateOf(0) }

    LaunchedEffect(seekRequest?.requestId, isPrepared) {
        val req = seekRequest ?: return@LaunchedEffect
        val vv = videoViewRef ?: return@LaunchedEffect
        if (!isPrepared || playbackError != null) return@LaunchedEffect
        val target = if (durationMs > 0) req.targetMs.coerceIn(0, durationMs) else req.targetMs.coerceAtLeast(0)
        try {
            vv.seekTo(target)
            positionMs = target
            vv.start()
            isPlaying = true
        } catch (e: Exception) {
            Log.w(TAG, "Seek-to-flag failed on video", e)
        }
    }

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
                    key(videoFile.absolutePath) {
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

            if (detailedLog.isNotEmpty()) {
                InteractiveRedFlagTimelineBar(
                    detailedLog = detailedLog,
                    currentPositionMs = positionMs,
                    durationMs = durationMs,
                    onJumpToMs = { targetMs ->
                        val vv = videoViewRef
                        val clamped = if (durationMs > 0) targetMs.coerceIn(0, durationMs) else targetMs.coerceAtLeast(0)
                        positionMs = clamped
                        try {
                            vv?.seekTo(clamped)
                            vv?.start()
                            isPlaying = vv != null
                        } catch (_: Exception) {
                        }
                        onSelectMarkerMs?.invoke(clamped)
                    }
                )
            }
        }
    }
}

@Composable
private fun LiveCaptureReviewCard(
    audioFile: File?,
    snapshotFile: File?,
    modifier: Modifier = Modifier,
    detailedLog: List<DetailedLogEntry> = emptyList(),
    seekRequest: TimelineSeekRequest? = null,
    onSelectMarkerMs: ((Int) -> Unit)? = null
) {
    val snapshotBitmap by produceState<Bitmap?>(initialValue = null, key1 = snapshotFile?.absolutePath) {
        value = snapshotFile?.let { file ->
            withContext(Dispatchers.IO) {
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val rawW = bounds.outWidth
                    val rawH = bounds.outHeight
                    if (rawW <= 0 || rawH <= 0) {
                        null
                    } else {
                        var sample = 1
                        while ((rawW / sample) > 960 || (rawH / sample) > 960) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeFile(file.absolutePath, opts)
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    var mediaPlayer by remember(audioFile?.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember(audioFile?.absolutePath) { mutableStateOf(false) }
    var positionMs by remember(audioFile?.absolutePath) { mutableIntStateOf(0) }
    var durationMs by remember(audioFile?.absolutePath) { mutableIntStateOf(0) }

    fun seekAndPlayAudio(targetMs: Int) {
        val file = audioFile ?: return
        try {
            val mp = mediaPlayer ?: MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                durationMs = duration.coerceAtLeast(0)
                setOnCompletionListener {
                    isPlaying = false
                    positionMs = durationMs
                }
                mediaPlayer = this
            }
            val clamped = if (durationMs > 0) targetMs.coerceIn(0, durationMs) else targetMs.coerceAtLeast(0)
            mp.seekTo(clamped)
            positionMs = clamped
            mp.start()
            isPlaying = true
        } catch (e: Exception) {
            Log.w(TAG, "Audio seek-to-flag failed", e)
            isPlaying = false
        }
    }

    LaunchedEffect(seekRequest?.requestId) {
        val req = seekRequest ?: return@LaunchedEffect
        if (audioFile != null) {
            seekAndPlayAudio(req.targetMs)
        }
    }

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

            val validSnapshot = snapshotBitmap?.takeIf { !it.isRecycled }
            if (validSnapshot != null) {
                Image(
                    bitmap = validSnapshot.asImageBitmap(),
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
                            Slider(
                                value = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                                onValueChange = { fraction ->
                                    val target = (fraction * durationMs).toInt().coerceIn(0, durationMs)
                                    positionMs = target
                                    try {
                                        mediaPlayer?.seekTo(target)
                                    } catch (_: Exception) {
                                    }
                                },
                                enabled = durationMs > 0,
                                modifier = Modifier.fillMaxWidth(),
                                colors = SliderDefaults.colors(
                                    thumbColor = CyberMagenta,
                                    activeTrackColor = CyanPulse,
                                    inactiveTrackColor = ObsidianElevated
                                )
                            )
                        }
                    }
                }

                if (detailedLog.isNotEmpty()) {
                    InteractiveRedFlagTimelineBar(
                        detailedLog = detailedLog,
                        currentPositionMs = positionMs,
                        durationMs = durationMs,
                        onJumpToMs = { targetMs ->
                            seekAndPlayAudio(targetMs)
                            onSelectMarkerMs?.invoke(targetMs)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun InteractiveRedFlagTimelineBar(
    detailedLog: List<DetailedLogEntry>,
    currentPositionMs: Int,
    durationMs: Int,
    onJumpToMs: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val markers = remember(detailedLog) {
        detailedLog.mapIndexedNotNull { idx, entry ->
            val ms = parseTimestampLabelToMs(entry.timestampLabel) ?: (idx * 4000)
            Triple(idx, ms, entry)
        }
    }
    if (markers.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_red_flag_timeline"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Flag,
                contentDescription = null,
                tint = CrimsonAlert,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "RED-FLAG TIMELINE • TAP ANY MARKER TO JUMP",
                style = MaterialTheme.typography.labelSmall,
                color = CyanPulse
            )
        }

        // Visual proportion heat-bar showing where flags fall along the clip
        val spanMs = maxOf(durationMs, markers.maxOf { it.second }, 1000)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(ObsidianElevated),
            verticalAlignment = Alignment.CenterVertically
        ) {
            markers.forEachIndexed { idx, (_, ms, entry) ->
                val accent = cueFlagAccentColor(entry.cueFlag)
                val segWeight = if (markers.size == 1) 1f else {
                    val nextMs = markers.getOrNull(idx + 1)?.second ?: spanMs
                    ((nextMs - ms).coerceAtLeast(1000).toFloat() / spanMs.toFloat()).coerceIn(0.12f, 1f)
                }
                Box(
                    modifier = Modifier
                        .weight(segWeight)
                        .fillMaxHeight()
                        .padding(horizontal = 1.dp)
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = 0.85f))
                )
            }
        }

        // Tappable high-precision timestamp marker chips (>= 48.dp touch height)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            markers.forEach { (idx, ms, entry) ->
                val accent = cueFlagAccentColor(entry.cueFlag)
                val isNearCurrent = kotlin.math.abs(currentPositionMs - ms) <= 2200 && currentPositionMs > 0
                val label = entry.cueFlag.ifBlank { "Step ${idx + 1}" }
                OutlinedButton(
                    onClick = { onJumpToMs(ms) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("red_flag_marker_$idx"),
                    shape = HoloButtonShape,
                    border = BorderStroke(
                        if (isNearCurrent) 1.5.dp else 1.dp,
                        accent.copy(alpha = if (isNearCurrent) 1f else 0.72f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = accent.copy(alpha = if (isNearCurrent) 0.22f else 0.10f),
                        contentColor = accent
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${entry.timestampLabel} • $label",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun cueFlagAccentColor(cueFlag: String) = when {
    cueFlag.contains("calm", ignoreCase = true) ||
        cueFlag.contains("steady", ignoreCase = true) ||
        cueFlag.contains("truth", ignoreCase = true) ||
        cueFlag.contains("match", ignoreCase = true) -> EmeraldSignal
    cueFlag.contains("spike", ignoreCase = true) ||
        cueFlag.contains("strain", ignoreCase = true) ||
        cueFlag.contains("press", ignoreCase = true) ||
        cueFlag.contains("delight", ignoreCase = true) ||
        cueFlag.contains("contradict", ignoreCase = true) ||
        cueFlag.contains("lie", ignoreCase = true) -> CrimsonAlert
    cueFlag.isNotBlank() -> AmberCaution
    else -> CyanPulse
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
    modifier: Modifier = Modifier,
    onJumpToTimestampMs: ((Int) -> Unit)? = null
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
                            isLast = index == detailedLog.lastIndex,
                            onJumpToTimestampMs = onJumpToTimestampMs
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
    isLast: Boolean,
    onJumpToTimestampMs: ((Int) -> Unit)? = null
) {
    val cueAccent = cueFlagAccentColor(entry.cueFlag)
    val jumpMs = remember(entry.timestampLabel, index) {
        parseTimestampLabelToMs(entry.timestampLabel) ?: ((index - 1) * 4000)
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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

                    if (onJumpToTimestampMs != null) {
                        OutlinedButton(
                            onClick = { onJumpToTimestampMs(jumpMs) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("jump_to_timestamp_${index - 1}"),
                            shape = HoloButtonShape,
                            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Jump replay to ${entry.timestampLabel}",
                                tint = CyanPulse,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Jump",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanPulse
                            )
                        }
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
