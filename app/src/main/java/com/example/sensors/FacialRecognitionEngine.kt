package com.example.sensors

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import androidx.core.graphics.get
import com.example.model.EnrolledFaceProfile
import com.example.model.FaceMatchCandidate
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "FacialRecognitionEngine"

const val FACE_EMBEDDING_DIM = 128
const val FACE_EMBEDDING_VERSION = 1
const val FACE_HIGH_MATCH_THRESHOLD = 0.84f
const val FACE_PROBABLE_MATCH_THRESHOLD = 0.72f
const val FACE_POSSIBLE_MATCH_THRESHOLD = 0.60f
const val FACE_LIVE_AUTO_LOCK_THRESHOLD = 0.82f

data class FaceprintExtraction(
    val embedding: List<Float>,
    val alignedThumbnail: Bitmap?,
    val qualityScore: Int,
    val poseNote: String,
    val faceCount: Int
)

/**
 * On-device biometric facial recognition engine combining ML Kit dense facial contour geometry
 * (64 scale/rotation-invariant anatomical ratios) with illumination-normalized aligned face-crop
 * spatial gradient descriptors (64 photometric HOG features) into a 128-dim unit L2 faceprint.
 */
open class FacialRecognitionEngine {

    private val detectorOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
        .setMinFaceSize(0.08f)
        .build()

    /**
     * Runs ML Kit face detection on a Bitmap (photo picker, scan snapshot, or camera capture),
     * aligns the primary face, extracts its 128-dim L2-normalized faceprint, and produces a
     * crisp 160x160 face thumbnail for the database vault.
     */
    open suspend fun extractFaceprintFromBitmap(sourceBitmap: Bitmap): FaceprintExtraction? =
        withContext(Dispatchers.Default) {
            if (sourceBitmap.isRecycled || sourceBitmap.width < 24 || sourceBitmap.height < 24) {
                return@withContext null
            }
            val detector = FaceDetection.getClient(detectorOptions)
            try {
                val inputImage = InputImage.fromBitmap(sourceBitmap, 0)
                val faces = detector.process(inputImage).await()
                if (faces.isEmpty()) return@withContext null

                val primaryFace = faces.maxByOrNull {
                    it.boundingBox.width() * it.boundingBox.height()
                } ?: return@withContext null

                val geo = extractGeometricDescriptor(primaryFace)
                val lumaGrid = sampleAlignedLumaGridFromBitmap(
                    bitmap = sourceBitmap,
                    faceBox = primaryFace.boundingBox,
                    rollDeg = primaryFace.headEulerAngleZ
                )
                val photo = computeSpatialGradientDescriptor(lumaGrid)
                val embedding = fuseAndNormalize(geo, photo)
                val thumbnail = cropFaceThumbnail(sourceBitmap, primaryFace.boundingBox, primaryFace.headEulerAngleZ)
                val (quality, poseNote) = scoreFaceQuality(primaryFace, sourceBitmap.width, sourceBitmap.height)

                FaceprintExtraction(
                    embedding = embedding,
                    alignedThumbnail = thumbnail,
                    qualityScore = quality,
                    poseNote = poseNote,
                    faceCount = faces.size
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Faceprint extraction failed", e)
                null
            } finally {
                try {
                    detector.close()
                } catch (_: Exception) {
                }
            }
        }

    /**
     * Lightweight faceprint extraction from an already-detected ML Kit Face and its upright RGB Bitmap
     * (used by live Screen Watch so zero duplicate ML Kit passes are needed).
     */
    fun extractFaceprintFromDetectedFace(face: Face, bitmap: Bitmap): List<Float>? {
        if (bitmap.isRecycled) return null
        val box = face.boundingBox
        if (box.width() < 32 || box.height() < 32) return null
        if (abs(face.headEulerAngleY) > 36f || abs(face.headEulerAngleX) > 30f) return null

        val geo = extractGeometricDescriptor(face)
        val lumaGrid = sampleAlignedLumaGridFromBitmap(
            bitmap = bitmap,
            faceBox = box,
            rollDeg = face.headEulerAngleZ
        )
        val photo = computeSpatialGradientDescriptor(lumaGrid)
        return fuseAndNormalize(geo, photo)
    }

    /**
     * Lightweight real-time faceprint extraction directly from an active CameraX ML Kit Face
     * and its Y-plane luminance buffer (zero extra ML Kit calls or RGB conversions).
     */
    fun extractFaceprintFromLiveLuma(
        face: Face,
        uprightW: Int,
        uprightH: Int,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        yBytes: ByteArray,
        yRowStride: Int,
        yPixelStride: Int
    ): List<Float>? {
        val box = face.boundingBox
        if (box.width() < 32 || box.height() < 32 || uprightW <= 0 || uprightH <= 0) return null
        if (abs(face.headEulerAngleY) > 36f || abs(face.headEulerAngleX) > 30f) return null

        val geo = extractGeometricDescriptor(face)
        val lumaGrid = sampleAlignedLumaGridFromYPlane(
            faceBox = box,
            rollDeg = face.headEulerAngleZ,
            uprightW = uprightW,
            uprightH = uprightH,
            rawW = rawW,
            rawH = rawH,
            rotation = rotation,
            yBytes = yBytes,
            yRowStride = yRowStride,
            yPixelStride = yPixelStride
        )
        val photo = computeSpatialGradientDescriptor(lumaGrid)
        return fuseAndNormalize(geo, photo)
    }

    /**
     * Extracts 64 scale-, translation-, and roll-invariant facial geometry measurements from
     * ML Kit contours & landmarks anchored to the eye line.
     */
    private fun extractGeometricDescriptor(face: Face): FloatArray {
        val out = FloatArray(64)
        val box = face.boundingBox
        val boxW = box.width().toFloat().coerceAtLeast(1f)
        val boxH = box.height().toFloat().coerceAtLeast(1f)

        val leftEyePts = face.getContour(FaceContour.LEFT_EYE)?.points.orEmpty()
        val rightEyePts = face.getContour(FaceContour.RIGHT_EYE)?.points.orEmpty()
        val leftBrowPts = face.getContour(FaceContour.LEFT_EYEBROW_TOP)?.points.orEmpty()
        val rightBrowPts = face.getContour(FaceContour.RIGHT_EYEBROW_TOP)?.points.orEmpty()
        val noseBridgePts = face.getContour(FaceContour.NOSE_BRIDGE)?.points.orEmpty()
        val noseBottomPts = face.getContour(FaceContour.NOSE_BOTTOM)?.points.orEmpty()
        val upperLipPts = face.getContour(FaceContour.UPPER_LIP_TOP)?.points.orEmpty()
        val lowerLipPts = face.getContour(FaceContour.LOWER_LIP_BOTTOM)?.points.orEmpty()
        val faceOvalPts = face.getContour(FaceContour.FACE)?.points.orEmpty()

        val leftEyeCenter = centroid(leftEyePts)
            ?: face.getLandmark(FaceLandmark.LEFT_EYE)?.position?.let { it.x to it.y }
            ?: (box.left + boxW * 0.32f to box.top + boxH * 0.38f)
        val rightEyeCenter = centroid(rightEyePts)
            ?: face.getLandmark(FaceLandmark.RIGHT_EYE)?.position?.let { it.x to it.y }
            ?: (box.left + boxW * 0.68f to box.top + boxH * 0.38f)

        val anchorX = (leftEyeCenter.first + rightEyeCenter.first) * 0.5f
        val anchorY = (leftEyeCenter.second + rightEyeCenter.second) * 0.5f
        val dxEye = rightEyeCenter.first - leftEyeCenter.first
        val dyEye = rightEyeCenter.second - leftEyeCenter.second
        val iod = hypot(dxEye.toDouble(), dyEye.toDouble()).toFloat().coerceAtLeast(boxW * 0.22f)
        val rollRad = atan2(dyEye.toDouble(), dxEye.toDouble())
        val cosR = cos(-rollRad).toFloat()
        val sinR = sin(-rollRad).toFloat()

        fun normPt(px: Float, py: Float): Pair<Float, Float> {
            val rx = (px - anchorX) / iod
            val ry = (py - anchorY) / iod
            val ux = (rx * cosR - ry * sinR).coerceIn(-2.5f, 2.5f)
            val uy = (rx * sinR + ry * cosR).coerceIn(-2.5f, 2.5f)
            return ux to uy
        }

        fun span(pts: List<android.graphics.PointF>): Pair<Float, Float> {
            if (pts.isEmpty()) return 0f to 0f
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (p in pts) {
                val (nx, ny) = normPt(p.x, p.y)
                if (nx < minX) minX = nx
                if (nx > maxX) maxX = nx
                if (ny < minY) minY = ny
                if (ny > maxY) maxY = ny
            }
            return (maxX - minX) to (maxY - minY)
        }

        fun samplePoint(pts: List<android.graphics.PointF>, fraction: Float, fallbackX: Float, fallbackY: Float): Pair<Float, Float> {
            if (pts.isEmpty()) return normPt(fallbackX, fallbackY)
            val idx = ((pts.size - 1) * fraction).roundToInt().coerceIn(0, pts.lastIndex)
            val p = pts[idx]
            return normPt(p.x, p.y)
        }

        var k = 0
        fun put(v: Float) {
            if (k < out.size) out[k++] = if (v.isFinite()) v.coerceIn(-3f, 3f) else 0f
        }

        // 0..7: Eye geometry & orbital aspect ratios
        val (lEyeW, lEyeH) = span(leftEyePts)
        val (rEyeW, rEyeH) = span(rightEyePts)
        put(lEyeW)
        put(lEyeH)
        put(rEyeW)
        put(rEyeH)
        put(if (lEyeW > 0.05f) lEyeH / lEyeW else 0.35f)
        put(if (rEyeW > 0.05f) rEyeH / rEyeW else 0.35f)
        put(boxW / iod)
        put(boxH / iod)

        // 8..19: Eyebrow geometry (inner, arch peak, outer on both sides)
        val lBrowInner = samplePoint(leftBrowPts, 0f, box.left + boxW * 0.42f, box.top + boxH * 0.28f)
        val lBrowMid = samplePoint(leftBrowPts, 0.5f, box.left + boxW * 0.30f, box.top + boxH * 0.25f)
        val lBrowOuter = samplePoint(leftBrowPts, 1f, box.left + boxW * 0.18f, box.top + boxH * 0.29f)
        val rBrowInner = samplePoint(rightBrowPts, 0f, box.left + boxW * 0.58f, box.top + boxH * 0.28f)
        val rBrowMid = samplePoint(rightBrowPts, 0.5f, box.left + boxW * 0.70f, box.top + boxH * 0.25f)
        val rBrowOuter = samplePoint(rightBrowPts, 1f, box.left + boxW * 0.82f, box.top + boxH * 0.29f)
        listOf(lBrowInner, lBrowMid, lBrowOuter, rBrowInner, rBrowMid, rBrowOuter).forEach { (x, y) ->
            put(x); put(y)
        }

        // 20..29: Nose bridge, tip, and alar width
        val noseTop = samplePoint(noseBridgePts, 0f, anchorX, anchorY)
        val noseTip = samplePoint(noseBridgePts, 1f, box.exactCenterX(), box.top + boxH * 0.60f)
        val noseLeft = samplePoint(noseBottomPts, 0f, box.left + boxW * 0.40f, box.top + boxH * 0.64f)
        val noseMid = samplePoint(noseBottomPts, 0.5f, box.exactCenterX(), box.top + boxH * 0.65f)
        val noseRight = samplePoint(noseBottomPts, 1f, box.left + boxW * 0.60f, box.top + boxH * 0.64f)
        listOf(noseTop, noseTip, noseLeft, noseMid, noseRight).forEach { (x, y) ->
            put(x); put(y)
        }

        // 30..41: Mouth & lip landmarks (corners, Cupid's bow, lower lip, width/philtrum ratios)
        val mouthLeft = samplePoint(upperLipPts, 0f, box.left + boxW * 0.35f, box.top + boxH * 0.76f)
        val mouthTopMid = samplePoint(upperLipPts, 0.5f, box.exactCenterX(), box.top + boxH * 0.74f)
        val mouthRight = samplePoint(upperLipPts, 1f, box.left + boxW * 0.65f, box.top + boxH * 0.76f)
        val mouthBotMid = samplePoint(lowerLipPts, 0.5f, box.exactCenterX(), box.top + boxH * 0.81f)
        val mouthW = abs(mouthRight.first - mouthLeft.first)
        val mouthH = abs(mouthBotMid.second - mouthTopMid.second)
        val philtrum = abs(mouthTopMid.second - noseMid.second)
        val noseW = abs(noseRight.first - noseLeft.first)
        listOf(mouthLeft, mouthTopMid, mouthRight, mouthBotMid).forEach { (x, y) ->
            put(x); put(y)
        }
        put(mouthW)
        put(mouthH)
        put(philtrum)
        put(noseW)

        // 42..63: Face oval / jaw / cheekbone / chin structural profile (11 sampled oval points = 22 dims)
        val ovalFractions = floatArrayOf(0.0f, 0.12f, 0.22f, 0.32f, 0.42f, 0.50f, 0.58f, 0.68f, 0.78f, 0.88f, 0.96f)
        for (f in ovalFractions) {
            val pt = samplePoint(
                faceOvalPts,
                f,
                box.exactCenterX() + cos(f * Math.PI * 2.0).toFloat() * boxW * 0.45f,
                box.exactCenterY() + sin(f * Math.PI * 2.0).toFloat() * boxH * 0.45f
            )
            put(pt.first)
            put(pt.second)
        }

        return out
    }

    private fun centroid(pts: List<android.graphics.PointF>): Pair<Float, Float>? {
        if (pts.isEmpty()) return null
        var sx = 0f
        var sy = 0f
        for (p in pts) {
            sx += p.x
            sy += p.y
        }
        return (sx / pts.size) to (sy / pts.size)
    }

    /**
     * Samples a 32x32 aligned & roll-corrected illumination-normalized luminance grid from a Bitmap.
     */
    private fun sampleAlignedLumaGridFromBitmap(
        bitmap: Bitmap,
        faceBox: Rect,
        rollDeg: Float
    ): FloatArray {
        val grid = FloatArray(32 * 32)
        val w = bitmap.width
        val h = bitmap.height
        val cx = faceBox.exactCenterX()
        val cy = faceBox.exactCenterY()
        val spanX = faceBox.width().toFloat().coerceAtLeast(16f) * 0.92f
        val spanY = faceBox.height().toFloat().coerceAtLeast(16f) * 0.96f
        val rad = Math.toRadians(rollDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        for (gy in 0 until 32) {
            val ny = ((gy + 0.5f) / 32f) - 0.5f
            for (gx in 0 until 32) {
                val nx = ((gx + 0.5f) / 32f) - 0.5f
                val dx = nx * spanX
                val dy = ny * spanY
                val sx = (cx + dx * cosR - dy * sinR).roundToInt().coerceIn(0, w - 1)
                val sy = (cy + dx * sinR + dy * cosR).roundToInt().coerceIn(0, h - 1)
                val px = bitmap[sx, sy]
                val luma = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
                grid[gy * 32 + gx] = luma
            }
        }
        return normalizeLumaGrid(grid)
    }

    /**
     * Samples a 32x32 aligned & roll-corrected illumination-normalized luminance grid from CameraX Y plane.
     */
    private fun sampleAlignedLumaGridFromYPlane(
        faceBox: Rect,
        rollDeg: Float,
        uprightW: Int,
        uprightH: Int,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        yBytes: ByteArray,
        yRowStride: Int,
        yPixelStride: Int
    ): FloatArray {
        val grid = FloatArray(32 * 32)
        val cx = faceBox.exactCenterX()
        val cy = faceBox.exactCenterY()
        val spanX = faceBox.width().toFloat().coerceAtLeast(16f) * 0.92f
        val spanY = faceBox.height().toFloat().coerceAtLeast(16f) * 0.96f
        val rad = Math.toRadians(rollDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        for (gy in 0 until 32) {
            val ny = ((gy + 0.5f) / 32f) - 0.5f
            for (gx in 0 until 32) {
                val nx = ((gx + 0.5f) / 32f) - 0.5f
                val dx = nx * spanX
                val dy = ny * spanY
                val ux = (cx + dx * cosR - dy * sinR).roundToInt().coerceIn(0, uprightW - 1)
                val uy = (cy + dx * sinR + dy * cosR).roundToInt().coerceIn(0, uprightH - 1)

                val (rx, ry) = when (rotation) {
                    90 -> uy to (rawH - 1 - ux)
                    180 -> (rawW - 1 - ux) to (rawH - 1 - uy)
                    270 -> (rawW - 1 - uy) to ux
                    else -> ux to uy
                }
                val crx = rx.coerceIn(0, rawW - 1)
                val cry = ry.coerceIn(0, rawH - 1)
                val idx = cry * yRowStride + crx * yPixelStride
                val luma = if (idx in yBytes.indices) (yBytes[idx].toInt() and 0xFF) / 255f else 0.5f
                grid[gy * 32 + gx] = luma
            }
        }
        return normalizeLumaGrid(grid)
    }

    private fun normalizeLumaGrid(grid: FloatArray): FloatArray {
        var mean = 0f
        for (v in grid) mean += v
        mean /= grid.size
        var variance = 0f
        for (v in grid) {
            val d = v - mean
            variance += d * d
        }
        val std = sqrt(variance / grid.size).coerceAtLeast(0.05f)
        return FloatArray(grid.size) { i -> ((grid[i] - mean) / std).coerceIn(-3f, 3f) }
    }

    /**
     * Computes a 64-dim spatial cell descriptor (4x4 grid of 8x8 cells, 4 features per cell:
     * mean intensity, horizontal gradient gx, vertical gradient gy, and gradient magnitude).
     */
    internal fun computeSpatialGradientDescriptor(lumaGrid32x32: FloatArray): FloatArray {
        val out = FloatArray(64)
        var k = 0
        for (cellY in 0 until 4) {
            for (cellX in 0 until 4) {
                var sumVal = 0f
                var sumGx = 0f
                var sumGy = 0f
                var sumMag = 0f
                val startY = cellY * 8
                val startX = cellX * 8
                for (y in startY until startY + 8) {
                    for (x in startX until startX + 8) {
                        val v = lumaGrid32x32[y * 32 + x]
                        val xL = max(0, x - 1)
                        val xR = min(31, x + 1)
                        val yU = max(0, y - 1)
                        val yD = min(31, y + 1)
                        val gx = lumaGrid32x32[y * 32 + xR] - lumaGrid32x32[y * 32 + xL]
                        val gy = lumaGrid32x32[yD * 32 + x] - lumaGrid32x32[yU * 32 + x]
                        sumVal += v
                        sumGx += gx
                        sumGy += gy
                        sumMag += sqrt(gx * gx + gy * gy)
                    }
                }
                val inv = 1f / 64f
                out[k++] = sumVal * inv
                out[k++] = sumGx * inv
                out[k++] = sumGy * inv
                out[k++] = sumMag * inv
            }
        }
        return out
    }

    private fun cropFaceThumbnail(source: Bitmap, box: Rect, rollDeg: Float): Bitmap? {
        return try {
            val padX = (box.width() * 0.24f).roundToInt()
            val padY = (box.height() * 0.28f).roundToInt()
            val left = (box.left - padX).coerceIn(0, source.width - 1)
            val top = (box.top - padY).coerceIn(0, source.height - 1)
            val right = (box.right + padX).coerceIn(left + 1, source.width)
            val bottom = (box.bottom + padY).coerceIn(top + 1, source.height)
            val cropW = (right - left).coerceAtLeast(1)
            val cropH = (bottom - top).coerceAtLeast(1)

            val matrix = Matrix()
            val scale = 160f / max(cropW, cropH).toFloat()
            matrix.postScale(scale, scale)
            if (abs(rollDeg) in 3f..35f) {
                matrix.postRotate(-rollDeg)
            }
            Bitmap.createBitmap(source, left, top, cropW, cropH, matrix, true)
        } catch (_: Exception) {
            null
        }
    }

    private fun scoreFaceQuality(face: Face, imgW: Int, imgH: Int): Pair<Int, String> {
        val box = face.boundingBox
        val sizeFrac = (box.width().toFloat() / imgW.coerceAtLeast(1)).coerceIn(0f, 1f)
        val yaw = abs(face.headEulerAngleY)
        val pitch = abs(face.headEulerAngleX)
        val roll = abs(face.headEulerAngleZ)

        var score = 100
        if (sizeFrac < 0.14f) score -= 24
        else if (sizeFrac < 0.22f) score -= 10
        if (yaw > 25f) score -= 28 else if (yaw > 14f) score -= 12
        if (pitch > 20f) score -= 18 else if (pitch > 12f) score -= 8
        if (roll > 18f) score -= 10
        val clamped = score.coerceIn(25, 100)

        val note = when {
            yaw > 25f -> "Strong side angle (${yaw.roundToInt()}° yaw) — frontal shot improves accuracy"
            sizeFrac < 0.14f -> "Distant face (${box.width()}×${box.height()}px) — closer crop recommended"
            clamped >= 85 -> "High-clarity frontal face lock (${box.width()}×${box.height()}px)"
            else -> "Usable biometric lock (${box.width()}×${box.height()}px)"
        }
        return clamped to note
    }

    companion object {
        fun fuseAndNormalize(geo64: FloatArray, photo64: FloatArray): List<Float> {
            val gNorm = l2Normalize(geo64)
            val pNorm = l2Normalize(photo64)
            val combined = FloatArray(FACE_EMBEDDING_DIM)
            for (i in 0 until 64) {
                combined[i] = gNorm[i] * 0.76f
                combined[64 + i] = pNorm[i] * 0.65f
            }
            val unit = l2Normalize(combined)
            return List(FACE_EMBEDDING_DIM) { idx ->
                val v = unit[idx]
                if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
            }
        }

        fun l2Normalize(vec: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vec) {
                if (v.isFinite()) sumSq += v.toDouble() * v.toDouble()
            }
            val norm = sqrt(sumSq).toFloat()
            if (norm < 1e-6f) return FloatArray(vec.size)
            return FloatArray(vec.size) { i ->
                val v = vec[i]
                if (v.isFinite()) (v / norm).coerceIn(-1f, 1f) else 0f
            }
        }

        /**
         * Cosine similarity in [-1.0, 1.0] between two 128-dim faceprint vectors.
         */
        fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
            if (a.size != FACE_EMBEDDING_DIM || b.size != FACE_EMBEDDING_DIM) return 0f
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in 0 until FACE_EMBEDDING_DIM) {
                val av = a[i].takeIf { it.isFinite() }?.toDouble() ?: 0.0
                val bv = b[i].takeIf { it.isFinite() }?.toDouble() ?: 0.0
                dot += av * bv
                normA += av * av
                normB += bv * bv
            }
            val denom = sqrt(normA * normB)
            if (denom < 1e-9) return 0f
            return (dot / denom).toFloat().coerceIn(-1f, 1f)
        }

        /**
         * Blends a newly captured angle/lighting faceprint into an existing enrolled template
         * and re-normalizes to unit length for higher multi-angle recognition accuracy.
         */
        fun blendEmbeddings(
            existing: List<Float>,
            existingSamples: Int,
            newSample: List<Float>
        ): List<Float> {
            if (existing.size != FACE_EMBEDDING_DIM) return newSample
            if (newSample.size != FACE_EMBEDDING_DIM) return existing
            val prevWeight = existingSamples.coerceIn(1, 19).toFloat()
            val merged = FloatArray(FACE_EMBEDDING_DIM) { i ->
                (existing[i] * prevWeight + newSample[i]) / (prevWeight + 1f)
            }
            val unit = l2Normalize(merged)
            return List(FACE_EMBEDDING_DIM) { idx -> unit[idx].coerceIn(-1f, 1f) }
        }

        /**
         * Searches a query faceprint against all enrolled database profiles, returning ranked matches.
         */
        fun searchDatabase(
            queryEmbedding: List<Float>,
            database: List<EnrolledFaceProfile>,
            minThreshold: Float = FACE_POSSIBLE_MATCH_THRESHOLD,
            maxResults: Int = 5
        ): List<FaceMatchCandidate> {
            if (queryEmbedding.size != FACE_EMBEDDING_DIM || database.isEmpty()) return emptyList()
            return database
                .asSequence()
                .filter { it.faceEmbedding.size == FACE_EMBEDDING_DIM }
                .map { profile ->
                    val sim = cosineSimilarity(queryEmbedding, profile.faceEmbedding)
                    val pct = (sim.coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(0, 100)
                    val band = when {
                        sim >= FACE_HIGH_MATCH_THRESHOLD -> "High Biometric Match"
                        sim >= FACE_PROBABLE_MATCH_THRESHOLD -> "Probable Match"
                        sim >= FACE_POSSIBLE_MATCH_THRESHOLD -> "Possible Match"
                        else -> "Low Similarity"
                    }
                    FaceMatchCandidate(
                        profile = profile,
                        similarity = sim,
                        matchPercent = pct,
                        confidenceBand = band,
                        isStrongMatch = sim >= FACE_HIGH_MATCH_THRESHOLD
                    )
                }
                .filter { it.similarity >= minThreshold }
                .sortedByDescending { it.similarity }
                .take(maxResults)
                .toList()
        }
    }
}
