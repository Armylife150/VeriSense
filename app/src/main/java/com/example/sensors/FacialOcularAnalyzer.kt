package com.example.sensors

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.model.EyeTelemetry
import com.example.model.FaceTraceContours
import com.example.model.FacialMicroTelemetry
import com.example.model.NormalizedPoint
import com.example.model.NormalizedRect
import com.example.model.TrackedFaceSnapshot
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val TAG = "FacialOcularAnalyzer"

data class VisionFrameOutput(
    val eyeTelemetry: EyeTelemetry,
    val facialTelemetry: FacialMicroTelemetry,
    val capturedFaceBitmap: Bitmap? = null,
    val capturedEyeStripBitmap: Bitmap? = null,
    val capturedMouthCropBitmap: Bitmap? = null,
    val liveFaceEmbedding: List<Float>? = null
)

class FacialOcularAnalyzer(
    @Volatile var isMirrored: Boolean = true,
    private val onFrameAnalyzed: (VisionFrameOutput) -> Unit
) : ImageAnalysis.Analyzer {

    private val detectorOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .enableTracking()
        .build()

    private val detectorLock = Any()
    @Volatile
    private var detector: FaceDetector? = null
    private val isProcessing = AtomicBoolean(false)

    private fun getOrCreateDetector(): FaceDetector {
        detector?.let { return it }
        return synchronized(detectorLock) {
            detector ?: FaceDetection.getClient(detectorOptions).also { detector = it }
        }
    }

    @Volatile
    private var baselinePupilRatio: Float = 0.34f

    @Volatile
    private var captureNextKeyframes: Boolean = false

    @Volatile
    private var captureNextLipOnly: Boolean = false

    @Volatile
    private var captureNextFaceOnly: Boolean = false

    @Volatile
    var enableLiveFaceRecognition: Boolean = false

    private val faceRecognitionEngine = FacialRecognitionEngine()
    @Volatile
    private var lastFaceEmbeddingAtMs = 0L

    // Multi-person Target Lock-On state
    private val targetLockSync = Any()
    @Volatile
    private var lockedTrackingId: Int? = null
    private var lockedAnchorX: Float = -1f
    private var lockedAnchorY: Float = -1f
    private var lastActiveTrackingId: Int? = null
    private var latestVisibleFaces: List<TrackedFaceSnapshot> = emptyList()
    private val faceLipApertureHistory = HashMap<Int, Float>()

    // Rolling blink, saccade, head tremor, lip articulation, and optical breathing state
    private val counterLock = Any()
    private var wasBlinking = false
    private val blinkTimestamps = ArrayDeque<Long>()
    private var prevGazeX = 0f
    private var prevGazeY = 0f
    private var prevFrameTimeMs = 0L
    private var rapidSaccadeCount = 0
    private var prevHeadYaw = 0f
    private var prevHeadPitch = 0f
    private var smoothedHeadTremor = 0f
    private var smoothedPupilRatio = 0.34f
    private var prevLipAperture = 0f
    private var prevLipWidthRatio = 0f
    private var smoothedLipVelocity = 0f

    // Optical breathing oscillation from subtle cyclic vertical motion of face base
    private val verticalMotionHistory = ArrayDeque<Pair<Long, Float>>()
    private val breathPeakTimes = ArrayDeque<Long>()
    private var lastBreathSlopePositive = false

    fun updateBaselinePupilRatio(ratio: Float) {
        if (ratio in 0.14f..0.68f) {
            baselinePupilRatio = ratio
        }
    }

    fun requestKeyframeCapture() {
        captureNextKeyframes = true
    }

    fun requestLipFrameCapture() {
        captureNextLipOnly = true
    }

    fun requestFaceFrameCapture() {
        captureNextFaceOnly = true
    }

    /**
     * Resets the live faceprint throttle so the very next detected camera frame runs
     * facial recognition immediately (used on app start, calibration, and live interview start).
     */
    fun requestImmediateFaceMatch() {
        lastFaceEmbeddingAtMs = 0L
    }

    fun isTargetLocked(): Boolean = lockedTrackingId != null

    fun getLockedTrackingId(): Int? = lockedTrackingId

    fun lockTargetByTrackingId(trackingId: Int): Boolean {
        synchronized(targetLockSync) {
            val match = latestVisibleFaces.firstOrNull { it.trackingId == trackingId }
            lockedTrackingId = trackingId
            if (match != null) {
                lockedAnchorX = match.bounds.centerX
                lockedAnchorY = match.bounds.centerY
            }
            if (lastActiveTrackingId != trackingId) {
                resetMotionTrackers()
                lastActiveTrackingId = trackingId
                requestImmediateFaceMatch()
            }
            return true
        }
    }

    fun lockCurrentPrimaryTarget(): Int? {
        synchronized(targetLockSync) {
            val target = latestVisibleFaces.firstOrNull { it.isPrimary }
                ?: latestVisibleFaces.firstOrNull()
                ?: return null
            lockedTrackingId = target.trackingId
            lockedAnchorX = target.bounds.centerX
            lockedAnchorY = target.bounds.centerY
            lastActiveTrackingId = target.trackingId
            return target.trackingId
        }
    }

    fun lockTargetAtNormalizedPoint(normX: Float, normY: Float): Int? {
        synchronized(targetLockSync) {
            val hit = latestVisibleFaces.firstOrNull { it.bounds.contains(normX, normY, pad = 0.05f) }
                ?: return null
            lockedTrackingId = hit.trackingId
            lockedAnchorX = hit.bounds.centerX
            lockedAnchorY = hit.bounds.centerY
            if (lastActiveTrackingId != hit.trackingId) {
                resetMotionTrackers()
                lastActiveTrackingId = hit.trackingId
                requestImmediateFaceMatch()
            }
            return hit.trackingId
        }
    }

    fun cycleLockedTarget(): Int? {
        synchronized(targetLockSync) {
            if (latestVisibleFaces.isEmpty()) return null
            val sorted = latestVisibleFaces.sortedBy { it.bounds.centerX }
            val currentId = lockedTrackingId ?: lastActiveTrackingId
            val idx = sorted.indexOfFirst { it.trackingId == currentId }
            val next = sorted[(idx + 1) % sorted.size]
            lockedTrackingId = next.trackingId
            lockedAnchorX = next.bounds.centerX
            lockedAnchorY = next.bounds.centerY
            if (lastActiveTrackingId != next.trackingId) {
                resetMotionTrackers()
                lastActiveTrackingId = next.trackingId
                requestImmediateFaceMatch()
            }
            return next.trackingId
        }
    }

    fun unlockTarget() {
        synchronized(targetLockSync) {
            lockedTrackingId = null
            lockedAnchorX = -1f
            lockedAnchorY = -1f
        }
    }

    private fun resetMotionTrackers() {
        synchronized(counterLock) {
            prevFrameTimeMs = 0L
            prevGazeX = 0f
            prevGazeY = 0f
            prevHeadYaw = 0f
            prevHeadPitch = 0f
            smoothedHeadTremor = 0f
            prevLipAperture = 0f
            prevLipWidthRatio = 0f
            smoothedLipVelocity = 0f
            verticalMotionHistory.clear()
            breathPeakTimes.clear()
        }
    }

    fun resetWindowCounters() {
        synchronized(counterLock) {
            rapidSaccadeCount = 0
            blinkTimestamps.clear()
        }
    }

    fun close() {
        synchronized(detectorLock) {
            try {
                detector?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing face detector", e)
            } finally {
                detector = null
            }
        }
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (!isProcessing.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            isProcessing.set(false)
            imageProxy.close()
            return
        }

        try {
            val rotation = imageProxy.imageInfo.rotationDegrees
            val rawW = imageProxy.width
            val rawH = imageProxy.height
            val uprightW = if (rotation == 90 || rotation == 270) rawH else rawW
            val uprightH = if (rotation == 90 || rotation == 270) rawW else rawH

            // Copy Y plane (and UV planes only if keyframe snapshot requested) before closing proxy
            val yPlane = imageProxy.planes[0]
            val yRowStride = yPlane.rowStride
            val yPixelStride = yPlane.pixelStride
            val yBytes = bufferToByteArray(yPlane.buffer)

            val needSnapshot = captureNextKeyframes
            val needLipCrop = captureNextLipOnly
            val needFaceOnly = captureNextFaceOnly
            val needUv = needSnapshot || needLipCrop || needFaceOnly
            val uBytes = if (needUv && imageProxy.planes.size > 1) bufferToByteArray(imageProxy.planes[1].buffer) else null
            val vBytes = if (needUv && imageProxy.planes.size > 2) bufferToByteArray(imageProxy.planes[2].buffer) else null
            val uvRowStride = if (imageProxy.planes.size > 1) imageProxy.planes[1].rowStride else 0
            val uvPixelStride = if (imageProxy.planes.size > 1) imageProxy.planes[1].pixelStride else 1

            val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
            getOrCreateDetector().process(inputImage)
                .addOnSuccessListener { faces ->
                    val fw = uprightW.toFloat().coerceAtLeast(1f)
                    val fh = uprightH.toFloat().coerceAtLeast(1f)
                    val selection = resolveMultiFaceTarget(faces, fw, fh)
                    val targetFace = selection.targetFace
                    if (targetFace == null) {
                        onFrameAnalyzed(
                            VisionFrameOutput(
                                eyeTelemetry = EyeTelemetry(
                                    faceDetected = false,
                                    frameWidth = uprightW,
                                    frameHeight = uprightH,
                                    activeTrackingId = selection.lockedId,
                                    isTargetLocked = selection.isLocked,
                                    isTargetOccluded = selection.isLocked,
                                    detectedFaces = selection.snapshots,
                                    bystanderSpeakingDetected = selection.bystanderSpeaking,
                                    lockedTargetSpeakingLikely = false
                                ),
                                facialTelemetry = FacialMicroTelemetry()
                            )
                        )
                    } else {
                        val output = extractBiometrics(
                            face = targetFace,
                            activeTrackingId = selection.activeTrackingId,
                            isTargetLocked = selection.isLocked,
                            detectedFaces = selection.snapshots,
                            bystanderSpeakingDetected = selection.bystanderSpeaking,
                            lockedTargetSpeakingLikely = selection.targetSpeaking,
                            uprightW = uprightW,
                            uprightH = uprightH,
                            rawW = rawW,
                            rawH = rawH,
                            rotation = rotation,
                            yBytes = yBytes,
                            yRowStride = yRowStride,
                            yPixelStride = yPixelStride,
                            uBytes = uBytes,
                            vBytes = vBytes,
                            uvRowStride = uvRowStride,
                            uvPixelStride = uvPixelStride,
                            shouldCaptureSnapshots = needSnapshot,
                            shouldCaptureLipCrop = needLipCrop || needSnapshot,
                            shouldCaptureFaceOnly = needFaceOnly
                        )
                        if (needSnapshot && output.capturedFaceBitmap != null) {
                            captureNextKeyframes = false
                        }
                        if (needLipCrop && output.capturedMouthCropBitmap != null) {
                            captureNextLipOnly = false
                        }
                        if (needFaceOnly && output.capturedFaceBitmap != null) {
                            captureNextFaceOnly = false
                        }
                        onFrameAnalyzed(output)
                    }
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "ML Kit face detection failed", e)
                }
                .addOnCompleteListener {
                    imageProxy.close()
                    isProcessing.set(false)
                }
        } catch (e: Exception) {
            Log.e(TAG, "Camera frame analysis setup failed", e)
            try {
                imageProxy.close()
            } catch (_: Exception) {
            }
            isProcessing.set(false)
        }
    }

    private data class MultiFaceSelection(
        val targetFace: Face?,
        val activeTrackingId: Int?,
        val lockedId: Int?,
        val isLocked: Boolean,
        val snapshots: List<TrackedFaceSnapshot>,
        val targetSpeaking: Boolean,
        val bystanderSpeaking: Boolean
    )

    private fun resolveMultiFaceTarget(
        faces: List<Face>,
        fw: Float,
        fh: Float
    ): MultiFaceSelection {
        synchronized(targetLockSync) {
            if (faces.isEmpty()) {
                latestVisibleFaces = emptyList()
                val lid = lockedTrackingId
                return MultiFaceSelection(
                    targetFace = null,
                    activeTrackingId = lid,
                    lockedId = lid,
                    isLocked = lid != null,
                    snapshots = emptyList(),
                    targetSpeaking = false,
                    bystanderSpeaking = false
                )
            }

            // Build per-face normalized bounds + lightweight speaking detection for EVERY face in frame
            val rawCandidates = faces.mapIndexed { idx, face ->
                val id = face.trackingId ?: (1000 + idx)
                val box = normalizeRect(face.boundingBox, fw, fh)
                val lipAp = computeQuickLipAperture(face)
                val prevAp = faceLipApertureHistory[id] ?: lipAp
                faceLipApertureHistory[id] = lipAp
                val speaking = lipAp >= 0.068f || abs(lipAp - prevAp) >= 0.030f
                TrackedFaceSnapshot(
                    trackingId = id,
                    bounds = box,
                    isLockedTarget = false,
                    isPrimary = false,
                    isSpeakingLikely = speaking,
                    lipAperture = lipAp,
                    smileProbability = face.smilingProbability ?: 0f,
                    headYawDeg = face.headEulerAngleY
                )
            }
            // Prune stale IDs from lip history
            val activeIds = rawCandidates.map { it.trackingId }.toSet()
            faceLipApertureHistory.keys.retainAll(activeIds)

            val selectedIdx = selectTargetFaceIndex(
                candidates = rawCandidates,
                lockedId = lockedTrackingId,
                anchorX = lockedAnchorX,
                anchorY = lockedAnchorY
            )

            val isLocked = lockedTrackingId != null
            val selectedFace = if (selectedIdx in faces.indices) faces[selectedIdx] else null
            val selectedId = if (selectedIdx in rawCandidates.indices) rawCandidates[selectedIdx].trackingId else null

            if (isLocked && selectedId != null && selectedIdx in rawCandidates.indices) {
                // Keep spatial anchor fresh and adopt new trackingId if re-acquired spatially
                lockedTrackingId = selectedId
                lockedAnchorX = rawCandidates[selectedIdx].bounds.centerX
                lockedAnchorY = rawCandidates[selectedIdx].bounds.centerY
            }

            if (selectedId != null && lastActiveTrackingId != null && lastActiveTrackingId != selectedId) {
                resetMotionTrackers()
                requestImmediateFaceMatch()
            }
            if (selectedId != null) {
                lastActiveTrackingId = selectedId
            }

            val finalSnapshots = rawCandidates.mapIndexed { idx, snap ->
                val isSelected = idx == selectedIdx
                snap.copy(
                    isLockedTarget = isLocked && isSelected,
                    isPrimary = isSelected
                )
            }
            latestVisibleFaces = finalSnapshots

            val targetSpeaking = if (selectedIdx in finalSnapshots.indices) {
                finalSnapshots[selectedIdx].isSpeakingLikely
            } else {
                false
            }
            val bystanderSpeaking = finalSnapshots.indices.any { idx ->
                idx != selectedIdx && finalSnapshots[idx].isSpeakingLikely
            }

            return MultiFaceSelection(
                targetFace = selectedFace,
                activeTrackingId = selectedId ?: lockedTrackingId,
                lockedId = lockedTrackingId,
                isLocked = isLocked,
                snapshots = finalSnapshots,
                targetSpeaking = targetSpeaking,
                bystanderSpeaking = bystanderSpeaking
            )
        }
    }

    private fun computeQuickLipAperture(face: Face): Float {
        val upperOuter = face.getContour(FaceContour.UPPER_LIP_TOP)?.points.orEmpty()
        val lowerOuter = face.getContour(FaceContour.LOWER_LIP_BOTTOM)?.points.orEmpty()
        val upperInner = face.getContour(FaceContour.UPPER_LIP_BOTTOM)?.points.orEmpty()
        val lowerInner = face.getContour(FaceContour.LOWER_LIP_TOP)?.points.orEmpty()
        if (upperOuter.isEmpty() || lowerOuter.isEmpty()) return 0f
        val leftX = min(upperOuter.minOf { it.x }, lowerOuter.minOf { it.x })
        val rightX = max(upperOuter.maxOf { it.x }, lowerOuter.maxOf { it.x })
        val width = (rightX - leftX).coerceAtLeast(1f)
        val innerGap = if (upperInner.isNotEmpty() && lowerInner.isNotEmpty()) {
            (lowerInner[lowerInner.size / 2].y - upperInner[upperInner.size / 2].y).coerceAtLeast(0f)
        } else {
            0f
        }
        return (innerGap / width).coerceIn(0f, 0.85f)
    }

    private fun extractBiometrics(
        face: Face,
        activeTrackingId: Int?,
        isTargetLocked: Boolean,
        detectedFaces: List<TrackedFaceSnapshot>,
        bystanderSpeakingDetected: Boolean,
        lockedTargetSpeakingLikely: Boolean,
        uprightW: Int,
        uprightH: Int,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        yBytes: ByteArray,
        yRowStride: Int,
        yPixelStride: Int,
        uBytes: ByteArray?,
        vBytes: ByteArray?,
        uvRowStride: Int,
        uvPixelStride: Int,
        shouldCaptureSnapshots: Boolean,
        shouldCaptureLipCrop: Boolean,
        shouldCaptureFaceOnly: Boolean
    ): VisionFrameOutput {
        val nowMs = System.currentTimeMillis()
        val fw = uprightW.toFloat().coerceAtLeast(1f)
        val fh = uprightH.toFloat().coerceAtLeast(1f)

        val faceBox = normalizeRect(face.boundingBox, fw, fh)

        val leftEyePoints = face.getContour(FaceContour.LEFT_EYE)?.points.orEmpty()
        val rightEyePoints = face.getContour(FaceContour.RIGHT_EYE)?.points.orEmpty()

        val leftEyeRectPx = contourBounds(leftEyePoints)
        val rightEyeRectPx = contourBounds(rightEyePoints)

        val leftOpen = face.leftEyeOpenProbability ?: 0.85f
        val rightOpen = face.rightEyeOpenProbability ?: 0.85f

        // Optical pupillometry on Y luma plane only when eye is open (avoids eyelid shadow spikes during blinks)
        val leftPupil = if (leftOpen >= 0.45f) {
            leftEyeRectPx?.let {
                measurePupilInRect(it, rawW, rawH, rotation, yBytes, yRowStride, yPixelStride)
            }
        } else {
            null
        }
        val rightPupil = if (rightOpen >= 0.45f) {
            rightEyeRectPx?.let {
                measurePupilInRect(it, rawW, rawH, rotation, yBytes, yRowStride, yPixelStride)
            }
        } else {
            null
        }

        val validPupils = listOfNotNull(leftPupil, rightPupil)
        val instantPupilRatio = if (validPupils.isNotEmpty()) {
            validPupils.map { it.dilationRatio }.average().toFloat()
        } else {
            smoothedPupilRatio
        }
        smoothedPupilRatio = (smoothedPupilRatio * 0.72f) + (instantPupilRatio * 0.28f)

        val ambientLuma = if (validPupils.isNotEmpty()) {
            validPupils.map { it.meanLuma }.average().toFloat()
        } else {
            128f
        }

        val pupilDeltaPercent = if (baselinePupilRatio > 0.05f) {
            ((smoothedPupilRatio - baselinePupilRatio) / baselinePupilRatio) * 100f
        } else {
            0f
        }

        // Gaze vector estimation from pupil dark-centroid offset within each eye bounding box
        val rawGazeX = if (validPupils.isNotEmpty()) {
            validPupils.map { it.offsetX }.average().toFloat()
        } else {
            0f
        }
        val rawGazeY = if (validPupils.isNotEmpty()) {
            validPupils.map { it.offsetY }.average().toFloat()
        } else {
            0f
        }
        val gazeX = if (isMirrored) -rawGazeX else rawGazeX
        val gazeY = rawGazeY

        val dtSec = ((nowMs - prevFrameTimeMs).coerceAtLeast(30L)) / 1000f
        val saccadeVelocity = if (prevFrameTimeMs > 0L) {
            (hypot((gazeX - prevGazeX).toDouble(), (gazeY - prevGazeY).toDouble()).toFloat() / dtSec)
                .coerceAtMost(12f)
        } else {
            0f
        }
        val currentSaccades: Int
        val totalBlinks: Int
        val blinkRatePerMin: Float
        synchronized(counterLock) {
            if (saccadeVelocity > 2.4f) {
                rapidSaccadeCount++
            }
            currentSaccades = rapidSaccadeCount
            prevGazeX = gazeX
            prevGazeY = gazeY
            prevFrameTimeMs = nowMs

            // Blink rate tracking
            val avgEyeOpen = (leftOpen + rightOpen) / 2f
            if (!wasBlinking && avgEyeOpen < 0.30f) {
                wasBlinking = true
                blinkTimestamps.addLast(nowMs)
            } else if (wasBlinking && avgEyeOpen > 0.62f) {
                wasBlinking = false
            }
            while (blinkTimestamps.isNotEmpty() && nowMs - blinkTimestamps.first() > 60_000L) {
                blinkTimestamps.removeFirst()
            }
            totalBlinks = blinkTimestamps.size
            blinkRatePerMin = if (totalBlinks >= 2) {
                val spanSec = ((nowMs - blinkTimestamps.first()) / 1000f).coerceAtLeast(10f)
                (totalBlinks / spanSec) * 60f
            } else {
                totalBlinks * 6f
            }.coerceIn(0f, 55f)
        }

        val adjustedHeadYaw = if (isMirrored) -face.headEulerAngleY else face.headEulerAngleY
        val gazeZone = classifyGazeZone(gazeX, gazeY, adjustedHeadYaw)

        // Facial micro-expressions & lip-reading kinematics: brow tension, lip compression, inner aperture, AU14 asymmetry, viseme state
        val browTension = computeBrowTension(face, leftEyeRectPx, rightEyeRectPx)
        val lipMetrics = computeLipKinematics(face)
        val lipCompression = lipMetrics.compression
        val lipAperture = lipMetrics.aperture
        val mouthAsymmetry = lipMetrics.asymmetry
        val smileProb = face.smilingProbability ?: 0f

        val lipDelta = abs(lipAperture - prevLipAperture) + abs(lipMetrics.widthRatio - prevLipWidthRatio)
        prevLipAperture = lipAperture
        prevLipWidthRatio = lipMetrics.widthRatio
        val instantLipVelocity = (lipDelta / dtSec).coerceAtMost(8f)
        smoothedLipVelocity = (smoothedLipVelocity * 0.68f) + (instantLipVelocity * 0.32f)
        val visemeState = classifyViseme(
            aperture = lipAperture,
            compression = lipCompression,
            widthRatio = lipMetrics.widthRatio,
            asymmetry = mouthAsymmetry
        )

        val yawDelta = abs(face.headEulerAngleY - prevHeadYaw)
        val pitchDelta = abs(face.headEulerAngleX - prevHeadPitch)
        prevHeadYaw = face.headEulerAngleY
        prevHeadPitch = face.headEulerAngleX
        smoothedHeadTremor = (smoothedHeadTremor * 0.80f) + ((yawDelta + pitchDelta).coerceAtMost(12f) * 0.20f)

        // Optical subtle breathing cadence from cyclic vertical motion of face bottom / chin contour
        val chinY = (face.boundingBox.bottom.toFloat() / fh).coerceIn(0f, 1f)
        val (opticalBreathBpm, opticalBreathWave) = trackOpticalBreathing(nowMs, chinY)

        val activeCues = buildList {
            if (pupilDeltaPercent > 6.5f) add("Pupil Dilation +${pupilDeltaPercent.toInt()}%")
            if (browTension > 0.62f) add("Brow Furrow (AU4)")
            if (lipCompression > 0.62f) add("Lip Press (AU23/24)")
            if (mouthAsymmetry > 0.16f) add("Asymmetric Smirk (AU14)")
            if (smoothedLipVelocity > 0.45f) add("Active Lip Articulation ($visemeState)")
            if (saccadeVelocity > 2.2f) add("Rapid Eye Saccade")
            if (gazeZone != "Center") add("Gaze Shift ($gazeZone)")
            if (blinkRatePerMin > 26f) add("Rapid Blinking")
            if (abs(face.headEulerAngleY) > 16f) add("Head Aversion")
        }

        // Capture compact upright face, binocular eye crop, and macro mouth/lip crop for Gemini multimodal analysis
        var faceBitmap: Bitmap? = null
        var eyeStripBitmap: Bitmap? = null
        var mouthCropBitmap: Bitmap? = null
        if ((shouldCaptureSnapshots || shouldCaptureFaceOnly) && uBytes != null && vBytes != null) {
            val paddedFaceRect = expandRect(face.boundingBox, 0.18f, uprightW, uprightH)
            faceBitmap = cropUprightRgbBitmap(
                rect = paddedFaceRect,
                targetMaxSide = 448,
                rawW = rawW,
                rawH = rawH,
                rotation = rotation,
                yBytes = yBytes,
                yRowStride = yRowStride,
                yPixelStride = yPixelStride,
                uBytes = uBytes,
                vBytes = vBytes,
                uvRowStride = uvRowStride,
                uvPixelStride = uvPixelStride
            )

            if (shouldCaptureSnapshots && leftEyeRectPx != null && rightEyeRectPx != null) {
                val combinedEyes = Rect(
                    min(leftEyeRectPx.left, rightEyeRectPx.left),
                    min(leftEyeRectPx.top, rightEyeRectPx.top),
                    max(leftEyeRectPx.right, rightEyeRectPx.right),
                    max(leftEyeRectPx.bottom, rightEyeRectPx.bottom)
                )
                val paddedEyes = expandRect(combinedEyes, 0.35f, uprightW, uprightH)
                eyeStripBitmap = cropUprightRgbBitmap(
                    rect = paddedEyes,
                    targetMaxSide = 420,
                    rawW = rawW,
                    rawH = rawH,
                    rotation = rotation,
                    yBytes = yBytes,
                    yRowStride = yRowStride,
                    yPixelStride = yPixelStride,
                    uBytes = uBytes,
                    vBytes = vBytes,
                    uvRowStride = uvRowStride,
                    uvPixelStride = uvPixelStride
                )
            }
        }

        if (shouldCaptureLipCrop && uBytes != null && vBytes != null && lipMetrics.bounds != null) {
            val paddedMouth = expandRect(lipMetrics.bounds, 0.55f, uprightW, uprightH)
            mouthCropBitmap = cropUprightRgbBitmap(
                rect = paddedMouth,
                targetMaxSide = 280,
                rawW = rawW,
                rawH = rawH,
                rotation = rotation,
                yBytes = yBytes,
                yRowStride = yRowStride,
                yPixelStride = yPixelStride,
                uBytes = uBytes,
                vBytes = vBytes,
                uvRowStride = uvRowStride,
                uvPixelStride = uvPixelStride
            )
        }

        fun contourToNormalized(contourType: Int): List<NormalizedPoint> {
            return face.getContour(contourType)?.points
                .orEmpty()
                .map { normalizePoint(it.x, it.y, fw, fh) }
        }

        val faceTrace = FaceTraceContours(
            faceOval = contourToNormalized(FaceContour.FACE),
            leftEyebrow = contourToNormalized(FaceContour.LEFT_EYEBROW_TOP),
            rightEyebrow = contourToNormalized(FaceContour.RIGHT_EYEBROW_TOP),
            noseBridge = contourToNormalized(FaceContour.NOSE_BRIDGE),
            noseBottom = contourToNormalized(FaceContour.NOSE_BOTTOM),
            upperLip = contourToNormalized(FaceContour.UPPER_LIP_TOP),
            lowerLip = contourToNormalized(FaceContour.LOWER_LIP_BOTTOM),
            upperLipInner = contourToNormalized(FaceContour.UPPER_LIP_BOTTOM),
            lowerLipInner = contourToNormalized(FaceContour.LOWER_LIP_TOP),
            leftCheek = contourToNormalized(FaceContour.LEFT_CHEEK),
            rightCheek = contourToNormalized(FaceContour.RIGHT_CHEEK),
            browTensionHint = browTension,
            lipCompressionHint = lipCompression,
            lipApertureHint = lipAperture,
            visemeState = visemeState
        )

        val eyeTelemetry = EyeTelemetry(
            faceDetected = true,
            frameWidth = uprightW,
            frameHeight = uprightH,
            faceBox = faceBox,
            leftEyeBox = leftEyeRectPx?.let { normalizeRect(it, fw, fh) },
            rightEyeBox = rightEyeRectPx?.let { normalizeRect(it, fw, fh) },
            leftEyeContour = leftEyePoints.map { normalizePoint(it.x, it.y, fw, fh) },
            rightEyeContour = rightEyePoints.map { normalizePoint(it.x, it.y, fw, fh) },
            faceTrace = faceTrace,
            leftPupilCenter = leftPupil?.let { normalizePoint(it.centerX, it.centerY, fw, fh) },
            rightPupilCenter = rightPupil?.let { normalizePoint(it.centerX, it.centerY, fw, fh) },
            leftEyeOpenProb = leftOpen,
            rightEyeOpenProb = rightOpen,
            pupilDilationRatio = smoothedPupilRatio,
            pupilBaselineDeltaPercent = pupilDeltaPercent,
            ambientLuma = ambientLuma,
            gazeOffsetX = gazeX,
            gazeOffsetY = gazeY,
            gazeZone = gazeZone,
            blinkRatePerMin = blinkRatePerMin,
            totalBlinksInWindow = totalBlinks,
            saccadeVelocity = saccadeVelocity,
            rapidSaccadeCount = currentSaccades,
            activeTrackingId = activeTrackingId,
            isTargetLocked = isTargetLocked,
            isTargetOccluded = false,
            detectedFaces = detectedFaces,
            bystanderSpeakingDetected = bystanderSpeakingDetected,
            lockedTargetSpeakingLikely = lockedTargetSpeakingLikely
        )

        val facialTelemetry = FacialMicroTelemetry(
            browTension = browTension,
            lipCompression = lipCompression,
            lipAperture = lipAperture,
            mouthAsymmetry = mouthAsymmetry,
            lipArticulationRate = smoothedLipVelocity,
            visemeState = visemeState,
            smileProbability = smileProb,
            headPitchDeg = face.headEulerAngleX,
            headYawDeg = face.headEulerAngleY,
            headRollDeg = face.headEulerAngleZ,
            headMicroTremor = smoothedHeadTremor,
            opticalBreathRateBpm = opticalBreathBpm,
            opticalBreathWave = opticalBreathWave,
            activeMicroCues = activeCues
        )

        val liveEmbedding = if (enableLiveFaceRecognition && (nowMs - lastFaceEmbeddingAtMs >= 1_200L)) {
            faceRecognitionEngine.extractFaceprintFromLiveLuma(
                face = face,
                uprightW = uprightW,
                uprightH = uprightH,
                rawW = rawW,
                rawH = rawH,
                rotation = rotation,
                yBytes = yBytes,
                yRowStride = yRowStride,
                yPixelStride = yPixelStride
            )?.also {
                lastFaceEmbeddingAtMs = nowMs
            }
        } else {
            null
        }

        return VisionFrameOutput(
            eyeTelemetry = eyeTelemetry,
            facialTelemetry = facialTelemetry,
            capturedFaceBitmap = faceBitmap,
            capturedEyeStripBitmap = eyeStripBitmap,
            capturedMouthCropBitmap = mouthCropBitmap,
            liveFaceEmbedding = liveEmbedding
        )
    }

    private data class PupilMeasurement(
        val centerX: Float,
        val centerY: Float,
        val dilationRatio: Float,
        val offsetX: Float,
        val offsetY: Float,
        val meanLuma: Float
    )

    private fun measurePupilInRect(
        eyeRect: Rect,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        yBytes: ByteArray,
        yRowStride: Int,
        yPixelStride: Int
    ): PupilMeasurement? {
        val w = eyeRect.width()
        val h = eyeRect.height()
        if (w < 8 || h < 4) return null

        // Focus on inner 72% width and 80% height to avoid eyelashes/corners
        val padX = (w * 0.14f).toInt()
        val padY = (h * 0.10f).toInt()
        val left = eyeRect.left + padX
        val right = (eyeRect.right - padX).coerceAtLeast(left + 2)
        val top = eyeRect.top + padY
        val bottom = (eyeRect.bottom - padY).coerceAtLeast(top + 2)

        val step = max(1, (right - left) / 24)
        var sumLuma = 0L
        var minLuma = 255
        var maxLuma = 0
        var count = 0

        val sampled = ArrayList<Triple<Int, Int, Int>>(400)
        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                val luma = sampleLumaAtUpright(x, y, rawW, rawH, rotation, yBytes, yRowStride, yPixelStride)
                if (luma >= 0) {
                    sampled.add(Triple(x, y, luma))
                    sumLuma += luma
                    if (luma < minLuma) minLuma = luma
                    if (luma > maxLuma) maxLuma = luma
                    count++
                }
                x += step
            }
            y += step
        }
        if (count < 6 || (maxLuma - minLuma) < 12) return null

        val meanLuma = sumLuma.toFloat() / count
        // Adaptive dark threshold for pupil core (lowest 28% of local dynamic range)
        val threshold = minLuma + ((maxLuma - minLuma) * 0.28f)
        var darkXSum = 0f
        var darkYSum = 0f
        var darkCount = 0
        for ((px, py, luma) in sampled) {
            if (luma <= threshold) {
                darkXSum += px
                darkYSum += py
                darkCount++
            }
        }
        if (darkCount == 0) return null

        val pupilCenterX = darkXSum / darkCount
        val pupilCenterY = darkYSum / darkCount

        // Equivalent dark cluster diameter relative to eye aperture width, softly normalized for ambient luma
        val pixelArea = darkCount.toFloat() * (step * step)
        val equivDiameter = (2f * sqrt(pixelArea / Math.PI.toFloat()))
        val rawRatio = (equivDiameter / w.toFloat()).coerceIn(0.14f, 0.65f)
        val lumaCompensation = ((meanLuma - 115f) / 1200f).coerceIn(-0.04f, 0.04f)
        val normalizedRatio = (rawRatio + lumaCompensation).coerceIn(0.16f, 0.62f)

        val offsetX = ((pupilCenterX - eyeRect.exactCenterX()) / (w * 0.5f)).coerceIn(-1f, 1f)
        val offsetY = ((pupilCenterY - eyeRect.exactCenterY()) / (h * 0.5f)).coerceIn(-1f, 1f)

        return PupilMeasurement(
            centerX = pupilCenterX,
            centerY = pupilCenterY,
            dilationRatio = normalizedRatio,
            offsetX = offsetX,
            offsetY = offsetY,
            meanLuma = meanLuma
        )
    }

    private fun computeBrowTension(face: Face, leftEye: Rect?, rightEye: Rect?): Float {
        val leftBrow = face.getContour(FaceContour.LEFT_EYEBROW_TOP)?.points.orEmpty()
        val rightBrow = face.getContour(FaceContour.RIGHT_EYEBROW_TOP)?.points.orEmpty()
        if (leftBrow.isEmpty() || rightBrow.isEmpty() || leftEye == null || rightEye == null) {
            return 0.2f
        }
        val faceH = face.boundingBox.height().toFloat().coerceAtLeast(1f)
        val leftBrowY = leftBrow.map { it.y }.average().toFloat()
        val rightBrowY = rightBrow.map { it.y }.average().toFloat()
        val avgEyeTop = (leftEye.top + rightEye.top) / 2f
        val avgBrowGap = (avgEyeTop - (leftBrowY + rightBrowY) / 2f) / faceH

        // Smaller brow-to-eye gap or strong asymmetry indicates brow furrowing / cognitive tension
        val gapTension = ((0.095f - avgBrowGap) / 0.065f).coerceIn(0f, 1f)
        val asymmetry = (abs(leftBrowY - rightBrowY) / faceH * 9f).coerceIn(0f, 0.6f)
        return (gapTension * 0.75f + asymmetry * 0.25f).coerceIn(0f, 1f)
    }

    private data class LipKinematics(
        val compression: Float,
        val aperture: Float,
        val widthRatio: Float,
        val asymmetry: Float,
        val bounds: Rect?
    )

    private fun computeLipKinematics(face: Face): LipKinematics {
        val upperOuter = face.getContour(FaceContour.UPPER_LIP_TOP)?.points.orEmpty()
        val lowerOuter = face.getContour(FaceContour.LOWER_LIP_BOTTOM)?.points.orEmpty()
        val upperInner = face.getContour(FaceContour.UPPER_LIP_BOTTOM)?.points.orEmpty()
        val lowerInner = face.getContour(FaceContour.LOWER_LIP_TOP)?.points.orEmpty()
        if (upperOuter.isEmpty() || lowerOuter.isEmpty()) {
            return LipKinematics(0.2f, 0f, 0.32f, 0f, null)
        }

        val topY = upperOuter.minOf { it.y }
        val bottomY = lowerOuter.maxOf { it.y }
        val leftX = min(upperOuter.minOf { it.x }, lowerOuter.minOf { it.x })
        val rightX = max(upperOuter.maxOf { it.x }, lowerOuter.maxOf { it.x })
        val width = (rightX - leftX).coerceAtLeast(1f)
        val height = (bottomY - topY).coerceAtLeast(1f)
        val outerRatio = height / width
        val compression = ((0.38f - outerRatio) / 0.24f).coerceIn(0f, 1f)

        val innerGap = if (upperInner.isNotEmpty() && lowerInner.isNotEmpty()) {
            val midUpper = upperInner[upperInner.size / 2].y
            val midLower = lowerInner[lowerInner.size / 2].y
            (midLower - midUpper).coerceAtLeast(0f)
        } else {
            0f
        }
        val aperture = (innerGap / width).coerceIn(0f, 0.85f)

        val faceW = face.boundingBox.width().toFloat().coerceAtLeast(1f)
        val widthRatio = (width / faceW).coerceIn(0.15f, 0.70f)

        // FACS AU14 unilateral mouth corner puller asymmetry
        val leftCornerY = upperOuter.minByOrNull { it.x }?.y ?: topY
        val rightCornerY = upperOuter.maxByOrNull { it.x }?.y ?: topY
        val asymmetry = (abs(leftCornerY - rightCornerY) / width).coerceIn(0f, 0.6f)

        val bounds = Rect(leftX.toInt(), topY.toInt(), rightX.toInt(), bottomY.toInt())
        return LipKinematics(compression, aperture, widthRatio, asymmetry, bounds)
    }

    internal fun classifyViseme(
        aperture: Float,
        compression: Float,
        widthRatio: Float,
        asymmetry: Float
    ): String {
        return when {
            asymmetry >= 0.16f -> "ASYM-PULL(AU14)"
            compression >= 0.66f && aperture < 0.04f -> "LIP-PRESS(AU24)"
            aperture >= 0.22f && widthRatio < 0.34f -> "ROUNDED(O/U)"
            aperture >= 0.20f -> "OPEN-VOWEL(A/E)"
            aperture >= 0.07f && widthRatio >= 0.40f -> "SPREAD(EE/I)"
            aperture >= 0.06f -> "LABIODENTAL(F/V)"
            compression >= 0.42f -> "BILABIAL(P/B/M)"
            else -> "NEUTRAL"
        }
    }

    private fun trackOpticalBreathing(nowMs: Long, chinNormY: Float): Pair<Float, Float> {
        verticalMotionHistory.addLast(nowMs to chinNormY)
        while (verticalMotionHistory.isNotEmpty() && nowMs - verticalMotionHistory.first().first > 12_000L) {
            verticalMotionHistory.removeFirst()
        }
        if (verticalMotionHistory.size < 8) return 0f to 0f

        val meanY = verticalMotionHistory.map { it.second }.average().toFloat()
        val wave = ((meanY - chinNormY) * 140f).coerceIn(-1f, 1f)

        val prev = verticalMotionHistory[verticalMotionHistory.size - 2].second
        val isRising = chinNormY < prev
        if (lastBreathSlopePositive && !isRising && abs(wave) > 0.12f) {
            val lastPeak = breathPeakTimes.lastOrNull()
            if (lastPeak == null || nowMs - lastPeak > 1_800L) {
                breathPeakTimes.addLast(nowMs)
            }
        }
        lastBreathSlopePositive = isRising

        while (breathPeakTimes.isNotEmpty() && nowMs - breathPeakTimes.first() > 35_000L) {
            breathPeakTimes.removeFirst()
        }
        if (breathPeakTimes.size < 2) return 0f to wave

        val spanSec = ((breathPeakTimes.last() - breathPeakTimes.first()) / 1000f).coerceAtLeast(3f)
        val bpm = (((breathPeakTimes.size - 1) / spanSec) * 60f).coerceIn(8f, 32f)
        return bpm to wave
    }

    internal fun classifyGazeZone(gazeX: Float, gazeY: Float, headYaw: Float): String {
        val combinedX = gazeX + (headYaw / 45f)
        return when {
            combinedX < -0.32f && gazeY < -0.25f -> "Upper-Left"
            combinedX > 0.32f && gazeY < -0.25f -> "Upper-Right"
            combinedX < -0.34f -> "Averted Left"
            combinedX > 0.34f -> "Averted Right"
            gazeY < -0.32f -> "Upward"
            gazeY > 0.32f -> "Downward"
            else -> "Center"
        }
    }

    private fun contourBounds(points: List<android.graphics.PointF>): Rect? {
        if (points.isEmpty()) return null
        val minX = points.minOf { it.x }.toInt()
        val maxX = points.maxOf { it.x }.toInt()
        val minY = points.minOf { it.y }.toInt()
        val maxY = points.maxOf { it.y }.toInt()
        return Rect(minX, minY, maxX, maxY)
    }

    private fun normalizePoint(x: Float, y: Float, fw: Float, fh: Float): NormalizedPoint {
        val nx = (x / fw).coerceIn(0f, 1f)
        val ny = (y / fh).coerceIn(0f, 1f)
        return NormalizedPoint(if (isMirrored) 1f - nx else nx, ny)
    }

    private fun normalizeRect(rect: Rect, fw: Float, fh: Float): NormalizedRect {
        val left = (rect.left / fw).coerceIn(0f, 1f)
        val right = (rect.right / fw).coerceIn(0f, 1f)
        val top = (rect.top / fh).coerceIn(0f, 1f)
        val bottom = (rect.bottom / fh).coerceIn(0f, 1f)
        return if (isMirrored) {
            NormalizedRect(left = 1f - right, top = top, right = 1f - left, bottom = bottom)
        } else {
            NormalizedRect(left = left, top = top, right = right, bottom = bottom)
        }
    }

    private fun expandRect(rect: Rect, padFraction: Float, maxW: Int, maxH: Int): Rect {
        val px = (rect.width() * padFraction).toInt()
        val py = (rect.height() * padFraction).toInt()
        return Rect(
            (rect.left - px).coerceIn(0, maxW - 1),
            (rect.top - py).coerceIn(0, maxH - 1),
            (rect.right + px).coerceIn(1, maxW),
            (rect.bottom + py).coerceIn(1, maxH)
        )
    }

    private fun mapUprightToRaw(
        ux: Int,
        uy: Int,
        rawW: Int,
        rawH: Int,
        rotation: Int
    ): Pair<Int, Int> {
        return when (rotation) {
            90 -> uy to (rawH - 1 - ux)
            180 -> (rawW - 1 - ux) to (rawH - 1 - uy)
            270 -> (rawW - 1 - uy) to ux
            else -> ux to uy
        }
    }

    private fun sampleLumaAtUpright(
        ux: Int,
        uy: Int,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        yBytes: ByteArray,
        yRowStride: Int,
        yPixelStride: Int
    ): Int {
        val (rx, ry) = mapUprightToRaw(ux, uy, rawW, rawH, rotation)
        if (rx !in 0 until rawW || ry !in 0 until rawH) return -1
        val idx = ry * yRowStride + rx * yPixelStride
        if (idx !in yBytes.indices) return -1
        return yBytes[idx].toInt() and 0xFF
    }

    private fun cropUprightRgbBitmap(
        rect: Rect,
        targetMaxSide: Int,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        yBytes: ByteArray,
        yRowStride: Int,
        yPixelStride: Int,
        uBytes: ByteArray,
        vBytes: ByteArray,
        uvRowStride: Int,
        uvPixelStride: Int
    ): Bitmap? {
        val srcW = rect.width()
        val srcH = rect.height()
        if (srcW < 8 || srcH < 8) return null

        val scale = min(1f, targetMaxSide.toFloat() / max(srcW, srcH).toFloat())
        val outW = (srcW * scale).toInt().coerceAtLeast(16)
        val outH = (srcH * scale).toInt().coerceAtLeast(16)
        val pixels = IntArray(outW * outH)

        for (oy in 0 until outH) {
            val uy = rect.top + (oy * srcH) / outH
            for (ox in 0 until outW) {
                val ux = rect.left + (ox * srcW) / outW
                val (rx, ry) = mapUprightToRaw(ux, uy, rawW, rawH, rotation)
                val cx = rx.coerceIn(0, rawW - 1)
                val cy = ry.coerceIn(0, rawH - 1)

                val yIdx = cy * yRowStride + cx * yPixelStride
                val uvIdx = (cy / 2) * uvRowStride + (cx / 2) * uvPixelStride

                val yVal = if (yIdx in yBytes.indices) (yBytes[yIdx].toInt() and 0xFF) else 128
                val uVal = if (uvIdx in uBytes.indices) (uBytes[uvIdx].toInt() and 0xFF) - 128 else 0
                val vVal = if (uvIdx in vBytes.indices) (vBytes[uvIdx].toInt() and 0xFF) - 128 else 0

                val r = (yVal + 1.370705f * vVal).toInt().coerceIn(0, 255)
                val g = (yVal - 0.337633f * uVal - 0.698001f * vVal).toInt().coerceIn(0, 255)
                val b = (yVal + 1.732446f * uVal).toInt().coerceIn(0, 255)
                pixels[oy * outW + ox] = Color.rgb(r, g, b)
            }
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun bufferToByteArray(buffer: ByteBuffer): ByteArray {
        val dup = buffer.duplicate()
        dup.rewind()
        val bytes = ByteArray(dup.remaining())
        dup.get(bytes)
        return bytes
    }

    companion object {
        /**
         * Pure target-lock selection logic (unit-testable without camera):
         * - When lockedId != null: matches exact trackingId first; if briefly dropped, re-acquires
         *   the nearest face within 0.16 normalized distance of the last anchor; otherwise returns -1
         *   so bystanders NEVER contaminate biometrics.
         * - When unlocked: selects the largest face in frame.
         */
        internal fun selectTargetFaceIndex(
            candidates: List<TrackedFaceSnapshot>,
            lockedId: Int?,
            anchorX: Float,
            anchorY: Float
        ): Int {
            if (candidates.isEmpty()) return -1
            if (lockedId != null) {
                val exactIdx = candidates.indexOfFirst { it.trackingId == lockedId }
                if (exactIdx >= 0) return exactIdx
                if (anchorX >= 0f && anchorY >= 0f) {
                    var bestIdx = -1
                    var bestDist = 0.16f
                    candidates.forEachIndexed { idx, snap ->
                        val dist = hypot(
                            (snap.bounds.centerX - anchorX).toDouble(),
                            (snap.bounds.centerY - anchorY).toDouble()
                        ).toFloat()
                        if (dist <= bestDist) {
                            bestDist = dist
                            bestIdx = idx
                        }
                    }
                    return bestIdx
                }
                return -1
            }
            return candidates.indices.maxByOrNull { idx ->
                val b = candidates[idx].bounds
                b.width * b.height
            } ?: 0
        }
    }
}
