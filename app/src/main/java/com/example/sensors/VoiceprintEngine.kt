package com.example.sensors

import com.example.model.VoiceprintState
import com.example.model.VoiceprintStatus
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

const val VOICEPRINT_DIM = 16
const val VOICEPRINT_MIN_CALIBRATION_FRAMES = 12
const val VOICEPRINT_MAX_ADAPT_FRAMES = 40
const val VOICEPRINT_VERIFY_THRESHOLD = 0.74f
const val VOICEPRINT_MISMATCH_THRESHOLD = 0.62f

/**
 * Lightweight on-device DSP acoustic voiceprint extractor & speaker verifier.
 *
 * Extracts a 16-dimensional L2-normalized vocal tract & pitch descriptor from 16 kHz PCM
 * audio frames using 8 log-spaced Goertzel formant filterbank bands (150 Hz – 3500 Hz)
 * plus normalized F0 pitch, spectral centroid, spectral rolloff, harmonic tilt,
 * spectral flatness, and zero-crossing density.
 *
 * Pairs with visual Target Lock-On lip-sync so VeriSense calibrates automatically on the
 * locked subject's first few seconds of confirmed speech and stays locked onto their voice
 * even if they turn briefly away from the camera.
 */
object VoiceprintEngine {

    private const val SAMPLE_RATE = 16_000.0
    private val FORMANT_BAND_FREQS_HZ = doubleArrayOf(
        150.0,
        280.0,
        450.0,
        720.0,
        1100.0,
        1650.0,
        2400.0,
        3500.0
    )

    fun extractFrameVoiceprint(
        samples: ShortArray,
        count: Int,
        pitchHz: Float,
        zcr: Float,
        spectralTension: Float
    ): List<Float> {
        val n = count.coerceAtMost(samples.size)
        if (n < 64 || !pitchHz.isFinite() || pitchHz < 65f || pitchHz > 420f) {
            return emptyList()
        }

        // Remove DC offset and apply Hann window for clean spectral band leakage control
        var mean = 0.0
        for (i in 0 until n) {
            mean += samples[i].toDouble()
        }
        mean /= n.toDouble()

        val windowed = DoubleArray(n)
        var totalEnergy = 0.0
        val denom = (n - 1).coerceAtLeast(1).toDouble()
        for (i in 0 until n) {
            val hann = 0.5 * (1.0 - cos((2.0 * PI * i) / denom))
            val norm = ((samples[i].toDouble() - mean) / 32768.0) * hann
            windowed[i] = norm
            totalEnergy += norm * norm
        }
        if (totalEnergy < 1e-7) return emptyList()

        // 8 log-spaced Goertzel vocal formant band magnitudes
        val bandPower = DoubleArray(FORMANT_BAND_FREQS_HZ.size)
        var bandPowerSum = 0.0
        var weightedFreqSum = 0.0
        var logPowerSum = 0.0
        for (b in FORMANT_BAND_FREQS_HZ.indices) {
            val p = goertzelPower(windowed, n, FORMANT_BAND_FREQS_HZ[b])
            bandPower[b] = p
            bandPowerSum += p
            weightedFreqSum += p * FORMANT_BAND_FREQS_HZ[b]
            logPowerSum += ln(p + 1e-12)
        }
        if (bandPowerSum < 1e-12) return emptyList()

        val raw = FloatArray(VOICEPRINT_DIM)
        // Indices 0..7: log-compressed relative formant band profile (captures F1/F2/F3 vocal tract timbre)
        for (b in 0 until 8) {
            val rel = bandPower[b] / bandPowerSum
            raw[b] = (ln(1.0 + rel * 24.0) / ln(25.0)).toFloat().coerceIn(0f, 1f)
        }

        // Index 8..9: Fundamental frequency F0 (log-scaled pitch + squared register emphasis)
        val pitchNorm = ((ln(pitchHz.toDouble()) - ln(70.0)) / (ln(380.0) - ln(70.0)))
            .toFloat()
            .coerceIn(0f, 1f)
        raw[8] = pitchNorm * 1.45f
        raw[9] = (1f - pitchNorm) * 1.25f

        // Index 10: Spectral centroid normalized across formant range
        val centroidHz = weightedFreqSum / bandPowerSum
        raw[10] = ((centroidHz - 150.0) / (3500.0 - 150.0)).toFloat().coerceIn(0f, 1f)

        // Index 11: Low-to-mid formant tilt (chest/warmth vs bright resonance)
        val lowBand = bandPower[0] + bandPower[1] + bandPower[2]
        val midBand = bandPower[3] + bandPower[4] + bandPower[5]
        val highBand = bandPower[6] + bandPower[7]
        raw[11] = ((lowBand - midBand) / (lowBand + midBand + 1e-12)).toFloat().coerceIn(-1f, 1f)

        // Index 12: Mid-to-high harmonic brightness ratio
        raw[12] = ((midBand - highBand) / (midBand + highBand + 1e-12)).toFloat().coerceIn(-1f, 1f)

        // Index 13: Spectral flatness (geometric mean / arithmetic mean across bands)
        val geoMean = kotlin.math.exp(logPowerSum / 8.0)
        val arithMean = bandPowerSum / 8.0
        raw[13] = (geoMean / (arithMean + 1e-12)).toFloat().coerceIn(0f, 1f)

        // Index 14: Zero-crossing vocal density
        raw[14] = (zcr.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 0.5f) * 2f

        // Index 15: Spectral tension proxy
        raw[15] = (spectralTension.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f)

        return l2Normalize(raw)
    }

    private fun goertzelPower(samples: DoubleArray, count: Int, targetFreqHz: Double): Double {
        val omega = (2.0 * PI * targetFreqHz) / SAMPLE_RATE
        val coeff = 2.0 * cos(omega)
        var sPrev = 0.0
        var sPrev2 = 0.0
        for (i in 0 until count) {
            val s = samples[i] + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        val power = sPrev2 * sPrev2 + sPrev * sPrev - coeff * sPrev * sPrev2
        return max(0.0, power)
    }

    fun l2Normalize(values: FloatArray): List<Float> {
        var sumSq = 0.0
        for (v in values) {
            if (v.isFinite()) sumSq += v.toDouble() * v.toDouble()
        }
        if (sumSq <= 1e-12) return emptyList()
        val norm = sqrt(sumSq).toFloat()
        return List(values.size) { i ->
            val v = values[i]
            if (v.isFinite()) (v / norm).coerceIn(-1f, 1f) else 0f
        }
    }

    fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.size != VOICEPRINT_DIM || b.size != VOICEPRINT_DIM) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until VOICEPRINT_DIM) {
            val av = a[i].takeIf { it.isFinite() }?.toDouble() ?: 0.0
            val bv = b[i].takeIf { it.isFinite() }?.toDouble() ?: 0.0
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA * normB)
        if (denom <= 1e-9) return 0f
        return (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    fun similarityToPercent(cosine: Float): Int {
        if (!cosine.isFinite()) return 0
        // Acoustic L2 formant vectors typically span 0.35..0.99; map cleanly to 0..100%
        val scaled = ((cosine - 0.30f) / 0.68f).coerceIn(0f, 1f)
        return Math.round(scaled * 100f).coerceIn(0, 100)
    }

    fun blendTemplates(
        existing: List<Float>,
        existingFrames: Int,
        newFrame: List<Float>
    ): List<Float> {
        if (newFrame.size != VOICEPRINT_DIM) return existing
        if (existing.size != VOICEPRINT_DIM || existingFrames <= 0) {
            return l2Normalize(newFrame.toFloatArray())
        }
        val weight = existingFrames.coerceIn(1, VOICEPRINT_MAX_ADAPT_FRAMES).toFloat()
        val blended = FloatArray(VOICEPRINT_DIM) { i ->
            ((existing[i] * weight) + newFrame[i]) / (weight + 1f)
        }
        return l2Normalize(blended)
    }
}

/**
 * Thread-safe per-target runtime Voiceprint matcher used by VeriSenseViewModel
 * to calibrate from confirmed lip-synced target speech and keep vocal scoring locked
 * onto the right speaker even when they briefly turn away from the camera.
 */
class VoiceprintLockTracker {
    private val lock = Any()
    private var template: List<Float> = emptyList()
    private var sampleFrames: Int = 0
    private var smoothedCosine: Float = 0f
    private var lastVoiceEvalMs: Long = 0L

    fun reset() = synchronized(lock) {
        template = emptyList()
        sampleFrames = 0
        smoothedCosine = 0f
        lastVoiceEvalMs = 0L
    }

    fun loadSavedVoiceprint(vector: List<Float>) = synchronized(lock) {
        if (vector.size == VOICEPRINT_DIM && vector.any { abs(it) > 1e-4f }) {
            template = VoiceprintEngine.l2Normalize(vector.toFloatArray())
            sampleFrames = VOICEPRINT_MIN_CALIBRATION_FRAMES
            smoothedCosine = 0.85f
        }
    }

    fun currentTemplate(): List<Float> = synchronized(lock) { template }

    fun isLocked(): Boolean = synchronized(lock) {
        template.size == VOICEPRINT_DIM && sampleFrames >= VOICEPRINT_MIN_CALIBRATION_FRAMES
    }

    fun snapshotState(nowMs: Long = System.currentTimeMillis()): VoiceprintState = synchronized(lock) {
        val lockedNow = template.size == VOICEPRINT_DIM && sampleFrames >= VOICEPRINT_MIN_CALIBRATION_FRAMES
        val progress = ((sampleFrames.toFloat() / VOICEPRINT_MIN_CALIBRATION_FRAMES) * 100f)
            .toInt()
            .coerceIn(0, 100)
        VoiceprintState(
            status = when {
                lockedNow -> VoiceprintStatus.LOCKED
                sampleFrames > 0 -> VoiceprintStatus.CALIBRATING
                else -> VoiceprintStatus.IDLE
            },
            calibrationProgressPercent = progress,
            matchPercent = if (lockedNow && (lastVoiceEvalMs == 0L || (nowMs - lastVoiceEvalMs) < 3_500L)) {
                VoiceprintEngine.similarityToPercent(smoothedCosine)
            } else {
                0
            },
            isLocked = lockedNow,
            sampleFrames = sampleFrames,
            templateVector = template,
            isOffAxisOverrideActive = false
        )
    }

    fun processAudioFrame(
        frameVector: List<Float>,
        isVoiceActive: Boolean,
        isTargetLocked: Boolean,
        lockedTargetSpeakingLikely: Boolean,
        bystanderSpeakingDetected: Boolean,
        isTargetOccluded: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): VoiceprintState = synchronized(lock) {
        if (!isVoiceActive || frameVector.size != VOICEPRINT_DIM) {
            val lockedNow = template.size == VOICEPRINT_DIM && sampleFrames >= VOICEPRINT_MIN_CALIBRATION_FRAMES
            val progress = ((sampleFrames.toFloat() / VOICEPRINT_MIN_CALIBRATION_FRAMES) * 100f)
                .toInt()
                .coerceIn(0, 100)
            return VoiceprintState(
                status = when {
                    lockedNow -> VoiceprintStatus.LOCKED
                    sampleFrames > 0 -> VoiceprintStatus.CALIBRATING
                    else -> VoiceprintStatus.IDLE
                },
                calibrationProgressPercent = progress,
                matchPercent = if (lockedNow && (nowMs - lastVoiceEvalMs) < 3_500L) {
                    VoiceprintEngine.similarityToPercent(smoothedCosine)
                } else {
                    0
                },
                isLocked = lockedNow,
                sampleFrames = sampleFrames,
                templateVector = template,
                isOffAxisOverrideActive = false
            )
        }

        // Enroll confirmed target speech frames when the target's lips are moving and no bystander is speaking
        val canEnrollFrame = (lockedTargetSpeakingLikely && !bystanderSpeakingDetected && !isTargetOccluded)
        if (canEnrollFrame && sampleFrames < VOICEPRINT_MAX_ADAPT_FRAMES) {
            if (sampleFrames < VOICEPRINT_MIN_CALIBRATION_FRAMES) {
                template = VoiceprintEngine.blendTemplates(template, sampleFrames, frameVector)
                sampleFrames++
            } else {
                // Only adapt locked template if frame reasonably matches existing template (prevents drift)
                val sim = VoiceprintEngine.cosineSimilarity(template, frameVector)
                if (sim >= VOICEPRINT_VERIFY_THRESHOLD) {
                    template = VoiceprintEngine.blendTemplates(template, sampleFrames, frameVector)
                    sampleFrames++
                }
            }
        }

        val lockedNow = template.size == VOICEPRINT_DIM && sampleFrames >= VOICEPRINT_MIN_CALIBRATION_FRAMES
        val progress = ((sampleFrames.toFloat() / VOICEPRINT_MIN_CALIBRATION_FRAMES) * 100f)
            .toInt()
            .coerceIn(0, 100)

        if (!lockedNow) {
            return VoiceprintState(
                status = if (sampleFrames > 0 || isTargetLocked) VoiceprintStatus.CALIBRATING else VoiceprintStatus.IDLE,
                calibrationProgressPercent = progress,
                matchPercent = 0,
                isLocked = false,
                sampleFrames = sampleFrames,
                templateVector = template,
                isOffAxisOverrideActive = false
            )
        }

        val rawCosine = VoiceprintEngine.cosineSimilarity(template, frameVector)
        smoothedCosine = if (lastVoiceEvalMs == 0L || (nowMs - lastVoiceEvalMs) > 2_500L) {
            rawCosine
        } else {
            (smoothedCosine * 0.65f) + (rawCosine * 0.35f)
        }
        lastVoiceEvalMs = nowMs
        val matchPct = VoiceprintEngine.similarityToPercent(smoothedCosine)

        val isVerified = smoothedCosine >= VOICEPRINT_VERIFY_THRESHOLD
        val isMismatch = smoothedCosine < VOICEPRINT_MISMATCH_THRESHOLD
        val offAxisOverride = isVerified && (isTargetOccluded || !lockedTargetSpeakingLikely)

        val status = when {
            isMismatch -> VoiceprintStatus.MISMATCH
            offAxisOverride -> VoiceprintStatus.OFF_AXIS_HOLD
            else -> VoiceprintStatus.LOCKED
        }

        VoiceprintState(
            status = status,
            calibrationProgressPercent = 100,
            matchPercent = matchPct,
            isLocked = true,
            sampleFrames = sampleFrames,
            templateVector = template,
            isOffAxisOverrideActive = offAxisOverride
        )
    }
}
