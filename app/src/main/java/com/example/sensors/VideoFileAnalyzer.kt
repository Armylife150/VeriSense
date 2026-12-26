package com.example.sensors

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.example.model.VideoFrameTelemetry
import com.example.model.VideoImportMetadata
import com.example.model.VideoScanPayload
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val TAG = "VideoFileAnalyzer"
private const val MAX_INLINE_VIDEO_BYTES = 16 * 1024 * 1024 // 16 MB safety margin under 20 MB limit
private const val MAX_EXTRACTED_AUDIO_SECONDS = 45
private const val TARGET_AUDIO_SAMPLE_RATE = 16_000
private const val MAX_EXTRACTED_WAV_BYTES = 5 * 1024 * 1024 // 5 MB compact 16kHz mono WAV cap
private const val MAX_DISPLAY_NAME_LEN = 120
private val ALLOWED_VIDEO_MIME_TYPES = setOf(
    "video/mp4",
    "video/webm",
    "video/quicktime",
    "video/3gpp",
    "video/3gpp2",
    "video/x-matroska",
    "video/mpeg",
    "video/x-msvideo",
    "video/avi"
)

internal data class VideoVoiceMetrics(
    val avgPitchHz: Float = 0f,
    val peakPitchDeltaPercent: Float = 0f,
    val avgVocalJitterPercent: Float = 0f,
    val peakSpectralTension: Float = 0f,
    val wavBytes: ByteArray? = null
)

class VideoFileAnalyzer {

    private val detectorOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .build()

    suspend fun inspectVideoMetadata(context: Context, uri: Uri): VideoImportMetadata =
        withContext(Dispatchers.IO) {
            require(uri.scheme.equals("content", ignoreCase = true)) {
                "Unsupported video URI scheme. Please select a video through the system picker."
            }

            val resolver = context.contentResolver
            val rawMimeType = resolver.getType(uri)?.lowercase()?.trim()
            val mimeType = when {
                rawMimeType == null -> "video/mp4"
                rawMimeType in ALLOWED_VIDEO_MIME_TYPES -> rawMimeType
                rawMimeType.startsWith("video/") -> "video/mp4"
                else -> throw IllegalArgumentException("Selected file is not a supported video format.")
            }

            var displayName = "Imported Video"
            var sizeBytes = 0L

            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) {
                        displayName = sanitizeDisplayName(cursor.getString(nameIdx))
                    }
                    if (sizeIdx >= 0) {
                        sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }

            // Fallback when content provider omits OpenableColumns.SIZE
            if (sizeBytes <= 0L) {
                try {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length > 0L) sizeBytes = afd.length
                    }
                } catch (_: Exception) {
                }
            }

            val retriever = MediaMetadataRetriever()
            var durationMs = 0L
            var width = 0
            var height = 0
            var thumbnail: Bitmap? = null

            try {
                retriever.setDataSource(context, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull()?.coerceAtLeast(0) ?: 0

                val firstFrame = retriever.getFrameAtTime(
                    (durationMs * 1000L / 5L).coerceAtMost(1_500_000L),
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                ) ?: retriever.getFrameAtTime(0L)
                thumbnail = firstFrame?.let { raw ->
                    val scaled = scaleBitmapMaxSide(raw, 640)
                    if (scaled !== raw) raw.recycle()
                    scaled
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect video metadata", e)
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }

            VideoImportMetadata(
                uri = uri,
                displayName = displayName,
                mimeType = mimeType,
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                width = width,
                height = height,
                thumbnail = thumbnail,
                supportsFullVideoUpload = sizeBytes in 1..MAX_INLINE_VIDEO_BYTES
            )
        }

    suspend fun extractVideoPayload(
        context: Context,
        metadata: VideoImportMetadata,
        questionContext: String,
        onProgress: (String) -> Unit
    ): VideoScanPayload = withContext(Dispatchers.IO) {
        require(metadata.uri.scheme.equals("content", ignoreCase = true)) {
            "Unsupported video URI scheme."
        }
        onProgress("Scanning video frames for pupil shifts, lip visemes & FACS micro-cues…")

        val retriever = MediaMetadataRetriever()
        val sampledFrames = mutableListOf<Bitmap>()
        val eyeCropCandidates = mutableListOf<Pair<Float, Bitmap>>()
        val mouthCropCandidates = mutableListOf<Pair<Float, Bitmap>>()

        data class RawFrameMeasurement(
            val timestampLabel: String,
            val pupilRatio: Float?,
            val gazeZone: String,
            val headYawDeg: Float,
            val headPitchDeg: Float,
            val browTension: Float,
            val lipCompression: Float,
            val lipAperture: Float,
            val mouthAsymmetry: Float,
            val viseme: String,
            val smileProb: Float,
            val eyeOpenAvg: Float
        )

        val rawMeasurements = mutableListOf<RawFrameMeasurement>()
        val observedCues = linkedSetOf<String>()
        var blinkClosureFrames = 0
        var nonDuchenneSmileFrames = 0

        val detector = FaceDetection.getClient(detectorOptions)
        try {
            retriever.setDataSource(context, metadata.uri)
            val durationUs = (metadata.durationMs * 1000L).coerceAtLeast(1_000_000L)
            // Dense sampling so micro-expressions, blinks, and viseme shifts are captured accurately
            val sampleCount = if (metadata.supportsFullVideoUpload) 8 else 12

            for (i in 0 until sampleCount) {
                val fraction = (i + 0.5) / sampleCount.toDouble()
                val timeUs = (durationUs * fraction).toLong()
                val timeLabel = formatVideoTimestamp(timeUs / 1000L)
                // OPTION_CLOSEST avoids I-frame duplication; falls back to OPTION_CLOSEST_SYNC if needed
                val rawFrame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val scaled = scaleBitmapMaxSide(rawFrame, 640)
                if (scaled !== rawFrame) rawFrame.recycle()
                sampledFrames.add(scaled)

                val faces = detectFacesSuspend(detector, scaled)
                val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                if (face != null) {
                    val leftOpen = face.leftEyeOpenProbability ?: 0.85f
                    val rightOpen = face.rightEyeOpenProbability ?: 0.85f
                    val eyeOpenAvg = (leftOpen + rightOpen) / 2f
                    val smileProb = face.smilingProbability ?: 0f

                    val leftEyeRect = contourBounds(face.getContour(FaceContour.LEFT_EYE)?.points.orEmpty())
                    val rightEyeRect = contourBounds(face.getContour(FaceContour.RIGHT_EYE)?.points.orEmpty())

                    val leftPupil = if (leftOpen >= 0.45f) {
                        leftEyeRect?.let { estimatePupilFromBitmap(scaled, it) }
                    } else {
                        null
                    }
                    val rightPupil = if (rightOpen >= 0.45f) {
                        rightEyeRect?.let { estimatePupilFromBitmap(scaled, it) }
                    } else {
                        null
                    }
                    val validPupils = listOfNotNull(leftPupil, rightPupil)
                    val avgPupil = validPupils.takeIf { it.isNotEmpty() }?.map { it.dilationRatio }?.average()?.toFloat()
                    val avgGazeX = validPupils.takeIf { it.isNotEmpty() }?.map { it.offsetX }?.average()?.toFloat() ?: 0f
                    val avgGazeY = validPupils.takeIf { it.isNotEmpty() }?.map { it.offsetY }?.average()?.toFloat() ?: 0f
                    val gazeZone = classifyVideoGazeZone(avgGazeX, avgGazeY, face.headEulerAngleY)

                    val brow = computeBrowTension(face, leftEyeRect, rightEyeRect)
                    val lipInfo = computeVideoLipInfo(face)

                    rawMeasurements.add(
                        RawFrameMeasurement(
                            timestampLabel = timeLabel,
                            pupilRatio = avgPupil,
                            gazeZone = gazeZone,
                            headYawDeg = face.headEulerAngleY,
                            headPitchDeg = face.headEulerAngleX,
                            browTension = brow,
                            lipCompression = lipInfo.compression,
                            lipAperture = lipInfo.aperture,
                            mouthAsymmetry = lipInfo.asymmetry,
                            viseme = lipInfo.viseme,
                            smileProb = smileProb,
                            eyeOpenAvg = eyeOpenAvg
                        )
                    )

                    if (brow > 0.62f) observedCues.add("Brow Furrow (AU4)")
                    if (lipInfo.compression > 0.62f) observedCues.add("Lip Press (AU23/24)")
                    if (lipInfo.asymmetry > 0.16f) observedCues.add("Asymmetric Smirk (AU14)")
                    if (gazeZone != "Center" || abs(face.headEulerAngleY) > 15f) {
                        observedCues.add("Gaze/Head Aversion ($gazeZone)")
                    }
                    if (eyeOpenAvg < 0.38f) {
                        blinkClosureFrames++
                        observedCues.add("Eye Closure / Blink Cluster")
                    }
                    // Non-Duchenne (forced/masked) smile: mouth smiling strongly without orbicularis oculi eye narrowing
                    if (smileProb >= 0.58f && eyeOpenAvg >= 0.78f && brow >= 0.35f) {
                        nonDuchenneSmileFrames++
                        observedCues.add("Masked / Non-Duchenne Smile (AU12 w/o AU6)")
                    }

                    // Candidate binocular eye crop ranked by ocular salience
                    if (leftEyeRect != null && rightEyeRect != null) {
                        val combined = Rect(
                            min(leftEyeRect.left, rightEyeRect.left),
                            min(leftEyeRect.top, rightEyeRect.top),
                            max(leftEyeRect.right, rightEyeRect.right),
                            max(leftEyeRect.bottom, rightEyeRect.bottom)
                        )
                        val eyeSalience = (if (eyeCropCandidates.isEmpty()) 10f else 0f) +
                            abs(avgGazeX) * 2f + brow * 1.5f + (avgPupil ?: 0.34f)
                        cropPaddedBitmap(scaled, combined, 0.38f)?.let { crop ->
                            eyeCropCandidates.add(eyeSalience to crop)
                        }
                    }

                    // Candidate macro mouth crop ranked by lip-reading & FACS oral tension salience
                    if (lipInfo.bounds != null) {
                        val mouthSalience = (if (mouthCropCandidates.isEmpty()) 8f else 0f) +
                            lipInfo.compression * 2f + lipInfo.asymmetry * 4f + lipInfo.aperture * 2f +
                            if (lipInfo.viseme != "NEUTRAL") 1.2f else 0f
                        cropPaddedBitmap(scaled, lipInfo.bounds, 0.58f)?.let { crop ->
                            mouthCropCandidates.add(mouthSalience to crop)
                        }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            sampledFrames.forEach { if (!it.isRecycled) it.recycle() }
            eyeCropCandidates.forEach { if (!it.second.isRecycled) it.second.recycle() }
            mouthCropCandidates.forEach { if (!it.second.isRecycled) it.second.recycle() }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting video keyframes", e)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
            try {
                detector.close()
            } catch (_: Exception) {
            }
        }

        // Select top 2 binocular eye crops and top 6 macro mouth crops, recycling unneeded temporary bitmaps
        val selectedEyeCrops = selectTopCrops(eyeCropCandidates, maxCount = 2)
        val selectedMouthCrops = selectTopCrops(mouthCropCandidates, maxCount = 6)

        // Read full raw video bytes if within 16 MB inline cap so Gemini watches motion & hears voice directly
        var inlineVideoBytes: ByteArray? = null
        if (metadata.sizeBytes in 1..MAX_INLINE_VIDEO_BYTES || metadata.sizeBytes == 0L) {
            onProgress("Loading video stream for multimodal AI inspection…")
            inlineVideoBytes = readBytesBounded(context, metadata.uri, MAX_INLINE_VIDEO_BYTES)
        }

        // Extract and analyze recorded audio track for vocal pitch F0, jitter, and tension;
        // also keep compact WAV when full video exceeded 16 MB so Gemini STILL hears the subject's voice!
        onProgress("Analyzing recorded voice pitch, vocal tremor & speech cadence…")
        val voiceMetrics = extractAndAnalyzeVideoAudio(
            context = context,
            uri = metadata.uri,
            includeWavForGemini = inlineVideoBytes == null
        )
        if (abs(voiceMetrics.peakPitchDeltaPercent) >= 12f) {
            observedCues.add("Vocal Pitch Spike (${String.format(Locale.US, "%+.0f%%", voiceMetrics.peakPitchDeltaPercent)})")
        }
        if (voiceMetrics.avgVocalJitterPercent >= 2.2f) {
            observedCues.add("Elevated Vocal Jitter")
        }

        // Compute robust median intra-clip baseline pupil ratio across opening third (or all valid samples)
        val validPupilRatios = rawMeasurements.mapNotNull { it.pupilRatio }
        val baselineSlice = if (validPupilRatios.size >= 4) {
            validPupilRatios.take((validPupilRatios.size / 3).coerceAtLeast(2))
        } else {
            validPupilRatios
        }
        val baselinePupil = computeMedian(baselineSlice) ?: 0.34f

        val timeline = rawMeasurements.map { m ->
            val deltaPct = if (m.pupilRatio != null && baselinePupil > 0.05f) {
                (((m.pupilRatio - baselinePupil) / baselinePupil) * 100f).coerceIn(-45f, 65f)
            } else {
                0f
            }
            VideoFrameTelemetry(
                timestampLabel = m.timestampLabel,
                pupilDeltaPercent = deltaPct,
                gazeZone = m.gazeZone,
                headYawDeg = m.headYawDeg,
                browTension = m.browTension,
                lipCompression = m.lipCompression,
                mouthAsymmetry = m.mouthAsymmetry,
                viseme = m.viseme,
                smileProbability = m.smileProb,
                eyeOpenAvg = m.eyeOpenAvg
            )
        }

        val maxAbsPupilDelta = timeline.maxByOrNull { abs(it.pupilDeltaPercent) }?.pupilDeltaPercent ?: 0f

        // Compute frame-to-frame head micro-tremor and lip articulation velocity
        var headDeltaSum = 0f
        var lipDeltaSum = 0f
        if (rawMeasurements.size >= 2) {
            for (idx in 1 until rawMeasurements.size) {
                val prev = rawMeasurements[idx - 1]
                val curr = rawMeasurements[idx]
                headDeltaSum += abs(curr.headYawDeg - prev.headYawDeg) + abs(curr.headPitchDeg - prev.headPitchDeg)
                lipDeltaSum += abs(curr.lipAperture - prev.lipAperture)
            }
        }
        val transitions = (rawMeasurements.size - 1).coerceAtLeast(1)
        val avgHeadMicroTremor = if (rawMeasurements.size >= 2) {
            (headDeltaSum / transitions / 12f).coerceIn(0f, 1f)
        } else {
            0f
        }
        val avgLipArticulationRate = if (rawMeasurements.size >= 2) {
            val secPerStep = (metadata.durationMs / 1000f / rawMeasurements.size.coerceAtLeast(1)).coerceAtLeast(0.25f)
            (lipDeltaSum / transitions / secPerStep * 4f).coerceIn(0f, 12f)
        } else {
            0f
        }

        val gazeZones = rawMeasurements.map { it.gazeZone }.distinct()
        val visemeSequence = rawMeasurements.map { it.viseme }.take(12)

        VideoScanPayload(
            metadata = metadata.copy(supportsFullVideoUpload = inlineVideoBytes != null),
            questionContext = questionContext.trim(),
            inlineVideoBytes = inlineVideoBytes,
            extractedAudioWavBytes = voiceMetrics.wavBytes,
            sampledKeyframes = sampledFrames,
            binocularEyeCrops = selectedEyeCrops,
            mouthCrops = selectedMouthCrops,
            facesDetectedFrames = rawMeasurements.size,
            totalSampledFrames = sampledFrames.size,
            baselinePupilRatio = baselinePupil,
            peakPupilDeltaPercent = maxAbsPupilDelta,
            peakBrowTension = rawMeasurements.maxOfOrNull { it.browTension } ?: 0f,
            peakLipCompression = rawMeasurements.maxOfOrNull { it.lipCompression } ?: 0f,
            peakMouthAsymmetry = rawMeasurements.maxOfOrNull { it.mouthAsymmetry } ?: 0f,
            visemeStates = visemeSequence,
            gazeZonesObserved = gazeZones,
            blinkClosureFrames = blinkClosureFrames,
            avgHeadMicroTremor = avgHeadMicroTremor,
            avgLipArticulationRate = avgLipArticulationRate,
            nonDuchenneSmileFrames = nonDuchenneSmileFrames,
            avgVoicePitchHz = voiceMetrics.avgPitchHz,
            peakPitchDeltaPercent = voiceMetrics.peakPitchDeltaPercent,
            avgVocalJitterPercent = voiceMetrics.avgVocalJitterPercent,
            peakSpectralTension = voiceMetrics.peakSpectralTension,
            maxHeadYawDeg = rawMeasurements.maxOfOrNull { abs(it.headYawDeg) } ?: 0f,
            frameTimeline = timeline,
            observedCues = observedCues.toList()
        )
    }

    private fun selectTopCrops(candidates: List<Pair<Float, Bitmap>>, maxCount: Int): List<Bitmap> {
        if (candidates.size <= maxCount) return candidates.map { it.second }
        val indexed = candidates.mapIndexed { idx, pair -> Triple(idx, pair.first, pair.second) }
        val chosenIndices = indexed
            .sortedByDescending { it.second }
            .take(maxCount)
            .map { it.first }
            .toSet()
        val selected = mutableListOf<Bitmap>()
        indexed.forEach { (idx, _, bmp) ->
            if (idx in chosenIndices) {
                selected.add(bmp)
            } else {
                try {
                    bmp.recycle()
                } catch (_: Exception) {
                }
            }
        }
        return selected
    }

    private fun extractAndAnalyzeVideoAudio(
        context: Context,
        uri: Uri,
        includeWavForGemini: Boolean
    ): VideoVoiceMetrics {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                return VideoVoiceMetrics()
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return VideoVoiceMetrics()
            var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                44_100
            }
            var channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else {
                1
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val maxOutputSamples = TARGET_AUDIO_SAMPLE_RATE * MAX_EXTRACTED_AUDIO_SECONDS
            val downsampledPcm = ShortArray(maxOutputSamples)
            var outSampleCount = 0
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var iterations = 0
            val maxIterations = 8000

            while (!outputDone && outSampleCount < maxOutputSamples && iterations++ < maxIterations) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val frameCount = totalShorts / channelCount
                            val stride = max(1, Math.round(sampleRate.toFloat() / TARGET_AUDIO_SAMPLE_RATE))
                            var f = 0
                            while (f < frameCount && outSampleCount < maxOutputSamples) {
                                var monoSum = 0
                                val base = f * channelCount
                                for (c in 0 until channelCount) {
                                    monoSum += shortBuf.get(base + c).toInt()
                                }
                                downsampledPcm[outSampleCount++] = (monoSum / channelCount).toShort()
                                f += stride
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (outSampleCount < TARGET_AUDIO_SAMPLE_RATE / 4) {
                return VideoVoiceMetrics()
            }

            val trimmedPcm = downsampledPcm.copyOf(outSampleCount)
            val metrics = analyzePcmVoiceMetrics(trimmedPcm, TARGET_AUDIO_SAMPLE_RATE)
            val wavBytes = if (includeWavForGemini) {
                val wav = encodeMono16BitWav(trimmedPcm, TARGET_AUDIO_SAMPLE_RATE)
                if (wav.size <= MAX_EXTRACTED_WAV_BYTES) wav else null
            } else {
                null
            }
            return metrics.copy(wavBytes = wavBytes)
        } catch (e: Exception) {
            Log.w(TAG, "Skipping video audio decode (video may have no audio track or unsupported codec)", e)
            return VideoVoiceMetrics()
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    internal fun analyzePcmVoiceMetrics(pcm: ShortArray, sampleRate: Int): VideoVoiceMetrics {
        if (pcm.size < 1024 || sampleRate < 8000) return VideoVoiceMetrics()
        val windowSize = (sampleRate / 10).coerceIn(512, 2048) // 100 ms windows
        val pitchSamples = mutableListOf<Float>()
        val zcrTensionSamples = mutableListOf<Float>()

        var offset = 0
        while (offset + windowSize <= pcm.size) {
            var sumSq = 0.0
            var zeroCrossings = 0
            for (i in 0 until windowSize) {
                val s = pcm[offset + i] / 32768.0
                sumSq += s * s
                if (i > 0) {
                    val prev = pcm[offset + i - 1].toInt()
                    val curr = pcm[offset + i].toInt()
                    if ((prev >= 0 && curr < 0) || (prev < 0 && curr >= 0)) zeroCrossings++
                }
            }
            val rms = sqrt(sumSq / windowSize).toFloat()
            if (rms >= 0.015f) {
                val f0 = estimateWindowPitchHz(pcm, offset, windowSize, sampleRate)
                if (f0 in 75f..380f) {
                    pitchSamples.add(f0)
                }
                val zcrRatio = zeroCrossings.toFloat() / windowSize.toFloat()
                val tension = ((zcrRatio - 0.04f) / 0.18f).coerceIn(0f, 1f)
                zcrTensionSamples.add(tension)
            }
            offset += windowSize
        }

        if (pitchSamples.isEmpty()) {
            return VideoVoiceMetrics(
                peakSpectralTension = zcrTensionSamples.maxOrNull() ?: 0f
            )
        }

        val avgPitch = pitchSamples.average().toFloat()
        val baselinePitch = computeMedian(
            pitchSamples.take((pitchSamples.size / 3).coerceAtLeast(1))
        ) ?: avgPitch
        val peakPitchDelta = if (baselinePitch > 50f) {
            pitchSamples.maxByOrNull { abs(it - baselinePitch) }?.let { peak ->
                (((peak - baselinePitch) / baselinePitch) * 100f).coerceIn(-45f, 65f)
            } ?: 0f
        } else {
            0f
        }

        var jitterSum = 0f
        if (pitchSamples.size >= 2) {
            for (i in 1 until pitchSamples.size) {
                val prev = pitchSamples[i - 1].coerceAtLeast(1f)
                jitterSum += (abs(pitchSamples[i] - prev) / prev) * 100f
            }
        }
        val avgJitter = if (pitchSamples.size >= 2) {
            (jitterSum / (pitchSamples.size - 1)).coerceIn(0f, 15f)
        } else {
            0f
        }

        return VideoVoiceMetrics(
            avgPitchHz = avgPitch,
            peakPitchDeltaPercent = peakPitchDelta,
            avgVocalJitterPercent = avgJitter,
            peakSpectralTension = zcrTensionSamples.maxOrNull() ?: 0f
        )
    }

    private fun estimateWindowPitchHz(
        pcm: ShortArray,
        offset: Int,
        length: Int,
        sampleRate: Int
    ): Float {
        val minLag = (sampleRate / 380).coerceAtLeast(16)
        val maxLag = (sampleRate / 75).coerceAtMost(length / 2)
        if (maxLag <= minLag) return 0f

        var zeroLagEnergy = 0.0
        for (i in 0 until length) {
            val v = pcm[offset + i].toDouble()
            zeroLagEnergy += v * v
        }
        if (zeroLagEnergy <= 1.0) return 0f

        var bestLag = -1
        var bestCorr = 0.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            val end = length - lag
            var i = 0
            while (i < end) {
                corr += pcm[offset + i].toDouble() * pcm[offset + i + lag].toDouble()
                i += 2
            }
            val norm = (corr * 2.0) / zeroLagEnergy
            if (norm > bestCorr) {
                bestCorr = norm
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr >= 0.32) sampleRate.toFloat() / bestLag.toFloat() else 0f
    }

    internal fun encodeMono16BitWav(pcm: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = pcm.size * 2
        val totalSize = 36 + dataSize
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(totalSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // PCM chunk size
        buffer.putShort(1) // PCM format
        buffer.putShort(1) // Mono
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2) // Byte rate
        buffer.putShort(2) // Block align
        buffer.putShort(16) // Bits per sample
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        for (sample in pcm) {
            buffer.putShort(sample)
        }
        return buffer.array()
    }

    internal fun computeMedian(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2f
    }

    internal fun classifyVideoGazeZone(gazeX: Float, gazeY: Float, headYaw: Float): String {
        val combinedX = gazeX + (headYaw / 45f)
        return when {
            combinedX < -0.32f && gazeY < -0.25f -> "Upper-Left"
            combinedX > 0.32f && gazeY < -0.25f -> "Upper-Right"
            combinedX < -0.34f -> "Averted Left"
            combinedX > 0.34f -> "Averted Right"
            gazeY < -0.32f -> "Upward"
            else -> "Center"
        }
    }

    internal fun formatVideoTimestamp(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    private suspend fun detectFacesSuspend(
        detector: com.google.mlkit.vision.face.FaceDetector,
        bitmap: Bitmap
    ): List<Face> = suspendCancellableCoroutine { cont ->
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { faces ->
                if (cont.isActive) cont.resume(faces)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private fun readBytesBounded(context: Context, uri: Uri, maxBytes: Int): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        return null
                    }
                    out.write(buf, 0, read)
                }
                if (total <= 0) null else out.toByteArray()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading imported video bytes", e)
            null
        }
    }

    internal data class VideoPupilSample(
        val dilationRatio: Float,
        val offsetX: Float,
        val offsetY: Float
    )

    internal fun estimatePupilFromBitmap(bitmap: Bitmap, eyeRect: Rect): VideoPupilSample? {
        val left = (eyeRect.left + eyeRect.width() * 0.14f).toInt().coerceIn(0, bitmap.width - 1)
        val right = (eyeRect.right - eyeRect.width() * 0.14f).toInt().coerceIn(left + 1, bitmap.width)
        val top = (eyeRect.top + eyeRect.height() * 0.10f).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (eyeRect.bottom - eyeRect.height() * 0.10f).toInt().coerceIn(top + 1, bitmap.height)
        val w = right - left
        val h = bottom - top
        if (w < 4 || h < 3) return null

        val xs = IntArray(w * h)
        val ys = IntArray(w * h)
        val lumas = IntArray(w * h)
        var count = 0
        var sumLuma = 0L
        var minL = 255
        var maxL = 0
        for (y in top until bottom) {
            for (x in left until right) {
                val c = bitmap[x, y]
                val luma = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)).toInt()
                xs[count] = x
                ys[count] = y
                lumas[count] = luma
                count++
                sumLuma += luma
                if (luma < minL) minL = luma
                if (luma > maxL) maxL = luma
            }
        }
        if (count == 0 || (maxL - minL) < 12) return null
        val meanLuma = sumLuma.toFloat() / count.toFloat()
        val threshold = minL + ((maxL - minL) * 0.28f)
        var darkCount = 0
        var darkX = 0f
        var darkY = 0f
        for (i in 0 until count) {
            if (lumas[i] <= threshold) {
                darkCount++
                darkX += xs[i]
                darkY += ys[i]
            }
        }
        if (darkCount == 0) return null
        val equivDiam = 2f * sqrt(darkCount.toFloat() / Math.PI.toFloat())
        val rawRatio = (equivDiam / eyeRect.width().toFloat().coerceAtLeast(1f)).coerceIn(0.14f, 0.65f)
        val lumaComp = ((meanLuma - 115f) / 1200f).coerceIn(-0.04f, 0.04f)
        val normalizedRatio = (rawRatio + lumaComp).coerceIn(0.16f, 0.62f)
        val centerX = darkX / darkCount
        val centerY = darkY / darkCount
        val offsetX = ((centerX - eyeRect.exactCenterX()) / (eyeRect.width() * 0.5f).coerceAtLeast(1f)).coerceIn(-1f, 1f)
        val offsetY = ((centerY - eyeRect.exactCenterY()) / (eyeRect.height() * 0.5f).coerceAtLeast(1f)).coerceIn(-1f, 1f)
        return VideoPupilSample(normalizedRatio, offsetX, offsetY)
    }

    internal fun computeBrowTension(face: Face, leftEye: Rect?, rightEye: Rect?): Float {
        val leftBrow = face.getContour(FaceContour.LEFT_EYEBROW_TOP)?.points.orEmpty()
        val rightBrow = face.getContour(FaceContour.RIGHT_EYEBROW_TOP)?.points.orEmpty()
        if (leftBrow.isEmpty() || rightBrow.isEmpty() || leftEye == null || rightEye == null) return 0.2f
        val faceH = face.boundingBox.height().toFloat().coerceAtLeast(1f)
        val leftBrowY = leftBrow.map { it.y }.average().toFloat()
        val rightBrowY = rightBrow.map { it.y }.average().toFloat()
        val avgBrowY = (leftBrowY + rightBrowY) / 2f
        val avgEyeTop = (leftEye.top + rightEye.top) / 2f
        val gap = (avgEyeTop - avgBrowY) / faceH
        val gapTension = ((0.095f - gap) / 0.065f).coerceIn(0f, 1f)
        val asymmetry = (abs(leftBrowY - rightBrowY) / faceH * 9f).coerceIn(0f, 0.6f)
        return (gapTension * 0.75f + asymmetry * 0.25f).coerceIn(0f, 1f)
    }

    internal data class VideoLipInfo(
        val compression: Float,
        val aperture: Float,
        val asymmetry: Float,
        val viseme: String,
        val bounds: Rect?
    )

    internal fun computeVideoLipInfo(face: Face): VideoLipInfo {
        val upper = face.getContour(FaceContour.UPPER_LIP_TOP)?.points.orEmpty()
        val lower = face.getContour(FaceContour.LOWER_LIP_BOTTOM)?.points.orEmpty()
        val upperIn = face.getContour(FaceContour.UPPER_LIP_BOTTOM)?.points.orEmpty()
        val lowerIn = face.getContour(FaceContour.LOWER_LIP_TOP)?.points.orEmpty()
        if (upper.isEmpty() || lower.isEmpty()) return VideoLipInfo(0.2f, 0f, 0f, "NEUTRAL", null)
        val topY = upper.minOf { it.y }
        val bottomY = lower.maxOf { it.y }
        val leftX = min(upper.minOf { it.x }, lower.minOf { it.x })
        val rightX = max(upper.maxOf { it.x }, lower.maxOf { it.x })
        val width = (rightX - leftX).coerceAtLeast(1f)
        val height = (bottomY - topY).coerceAtLeast(1f)
        val compression = ((0.38f - (height / width)) / 0.24f).coerceIn(0f, 1f)
        val innerGap = if (upperIn.isNotEmpty() && lowerIn.isNotEmpty()) {
            (lowerIn[lowerIn.size / 2].y - upperIn[upperIn.size / 2].y).coerceAtLeast(0f)
        } else {
            0f
        }
        val aperture = (innerGap / width).coerceIn(0f, 0.85f)
        val faceW = face.boundingBox.width().toFloat().coerceAtLeast(1f)
        val widthRatio = (width / faceW).coerceIn(0.15f, 0.70f)
        val leftCornerY = upper.minByOrNull { it.x }?.y ?: topY
        val rightCornerY = upper.maxByOrNull { it.x }?.y ?: topY
        val asymmetry = (abs(leftCornerY - rightCornerY) / width).coerceIn(0f, 0.6f)
        val viseme = when {
            asymmetry >= 0.16f -> "ASYM-PULL(AU14)"
            compression >= 0.66f && aperture < 0.04f -> "LIP-PRESS(AU24)"
            aperture >= 0.22f && widthRatio < 0.34f -> "ROUNDED(O/U)"
            aperture >= 0.20f -> "OPEN-VOWEL(A/E)"
            aperture >= 0.07f && widthRatio >= 0.40f -> "SPREAD(EE/I)"
            aperture >= 0.06f -> "LABIODENTAL(F/V)"
            compression >= 0.42f -> "BILABIAL(P/B/M)"
            else -> "NEUTRAL"
        }
        val bounds = Rect(leftX.toInt(), topY.toInt(), rightX.toInt(), bottomY.toInt())
        return VideoLipInfo(compression, aperture, asymmetry, viseme, bounds)
    }

    internal fun contourBounds(points: List<android.graphics.PointF>): Rect? {
        if (points.isEmpty()) return null
        return Rect(
            points.minOf { it.x }.toInt(),
            points.minOf { it.y }.toInt(),
            points.maxOf { it.x }.toInt(),
            points.maxOf { it.y }.toInt()
        )
    }

    internal fun cropPaddedBitmap(source: Bitmap, rect: Rect, padFraction: Float): Bitmap? {
        val px = (rect.width() * padFraction).toInt()
        val py = (rect.height() * padFraction).toInt()
        val l = (rect.left - px).coerceIn(0, source.width - 1)
        val t = (rect.top - py).coerceIn(0, source.height - 1)
        val r = (rect.right + px).coerceIn(l + 1, source.width)
        val b = (rect.bottom + py).coerceIn(t + 1, source.height)
        val w = r - l
        val h = b - t
        if (w < 8 || h < 8) return null
        return Bitmap.createBitmap(source, l, t, w, h)
    }

    internal fun scaleBitmapMaxSide(source: Bitmap, maxSide: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxSide) return source
        val scale = maxSide.toFloat() / longest.toFloat()
        val outW = (source.width * scale).toInt().coerceAtLeast(16)
        val outH = (source.height * scale).toInt().coerceAtLeast(16)
        return source.scale(outW, outH)
    }

    private fun sanitizeDisplayName(raw: String?): String {
        if (raw.isNullOrBlank()) return "Imported Video"
        val cleaned = raw
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("..", "")
            .replace(Regex("[\\p{Cntrl}<>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_DISPLAY_NAME_LEN)
        return cleaned.ifBlank { "Imported Video" }
    }
}
