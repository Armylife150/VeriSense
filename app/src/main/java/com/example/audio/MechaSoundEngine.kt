package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.example.ui.theme.AppThemeStyle
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.tanh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "MechaSoundEngine"
internal const val SAMPLE_RATE_HZ = 44_100

/**
 * Unified High-Tech J.A.R.V.I.S. HUD Soundboard cues synthesized locally via crisp
 * harmonic PCM DSP with zero copyrighted audio assets.
 */
enum class MechaSoundEffect(
    val displayLabel: String,
    val shortCode: String
) {
    TRANSFORM_EXPAND("Arc Engage", "ARC-ON"),
    TRANSFORM_COLLAPSE("HUD Fold", "FOLD"),
    CALIBRATION_START("Core Calibrate", "CAL-INIT"),
    CALIBRATION_LOCK("Target Lock", "ID-LOCK"),
    SCAN_ENGAGE("Scan Pulse", "SCAN"),
    ANALYZE_DEPLOY("Data Uplink", "UPLINK"),
    VERDICT_TRUTH("Verified Chime", "TRUTH"),
    VERDICT_LIE_ALERT("Alert Pulse", "ALERT"),
    UI_SHIFT("HUD Tap", "CLICK"),
    POWER_DOWN("Standby", "STBY")
}

interface SoundPlayer {
    var isEnabled: Boolean
    fun setTheme(theme: AppThemeStyle) {}
    fun play(effect: MechaSoundEffect)
    fun release()
}

/**
 * Streaming USAGE_MEDIA / STREAM_MUSIC high-tech HUD soundboard engine.
 * Streams resampled 48kHz stereo PCM with exact ring-buffer drain timing so every cue plays
 * crisply and reliably across Android devices and emulators.
 */
class MechaSoundEngine(
    @Suppress("UNUSED_PARAMETER") initialTheme: AppThemeStyle = AppThemeStyle.JARVIS_HUD
) : SoundPlayer {
    @Volatile
    override var isEnabled: Boolean = true

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pcmCache = ConcurrentHashMap<MechaSoundEffect, ShortArray>()
    private val trackLock = Any()
    private val playbackMutex = Mutex()
    private var activeTrack: AudioTrack? = null
    private var playJob: Job? = null

    override fun setTheme(theme: AppThemeStyle) {
        // Soundboard uses a single unified high-tech HUD audio profile regardless of visual theme.
    }

    override fun play(effect: MechaSoundEffect) {
        if (!isEnabled) return

        playJob?.cancel()
        synchronized(trackLock) {
            interruptActiveTrackLocked()
        }

        playJob = scope.launch {
            val monoSamples = pcmCache.getOrPut(effect) {
                MechaSoundSynthesizer.synthesize(effect)
            }
            if (!isActive || !isEnabled || monoSamples.isEmpty()) return@launch
            playbackMutex.withLock {
                if (!isActive || !isEnabled) return@withLock
                playPcmStreaming(monoSamples)
            }
        }
    }

    private suspend fun playPcmStreaming(monoSamples: ShortArray) {
        val candidateConfigs = listOf(
            Triple(48_000, AudioFormat.CHANNEL_OUT_STEREO, true),
            Triple(SAMPLE_RATE_HZ, AudioFormat.CHANNEL_OUT_STEREO, true),
            Triple(SAMPLE_RATE_HZ, AudioFormat.CHANNEL_OUT_MONO, false)
        )

        var createdTrack: AudioTrack? = null
        var chosenRate = SAMPLE_RATE_HZ
        var chosenStereo = true
        var chosenBufferBytes = 8192

        for ((rate, channelMask, isStereo) in candidateConfigs) {
            val candidate = tryCreateStreamTrack(rate, channelMask)
            if (candidate != null) {
                createdTrack = candidate.first
                chosenBufferBytes = candidate.second
                chosenRate = rate
                chosenStereo = isStereo
                break
            }
        }

        val track = createdTrack ?: run {
            Log.w(TAG, "Unable to initialize AudioTrack on any audio HAL configuration")
            return
        }

        val outputPcm = if (chosenStereo) {
            prepareStereoPcmWithTail(monoSamples, SAMPLE_RATE_HZ, chosenRate, tailMs = 140)
        } else {
            prepareMonoPcmWithTail(monoSamples, SAMPLE_RATE_HZ, chosenRate, tailMs = 140)
        }

        var completedNormally = false
        try {
            val activeNow = currentCoroutineContext().isActive
            synchronized(trackLock) {
                if (!activeNow || !isEnabled) {
                    safeRelease(track, immediateFlush = true)
                    return
                }
                stopAndReleaseLocked(immediateFlush = true)
                activeTrack = track
            }

            try {
                track.setVolume(AudioTrack.getMaxVolume())
            } catch (_: Throwable) {
            }

            track.play()

            val chunkShorts = 2048
            var offset = 0
            while (offset < outputPcm.size && currentCoroutineContext().isActive && isEnabled) {
                val count = minOf(chunkShorts, outputPcm.size - offset)
                val written = track.write(outputPcm, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) {
                    Log.w(TAG, "AudioTrack.write returned $written; stopping cue playback")
                    break
                }
                offset += written
            }

            if (currentCoroutineContext().isActive && isEnabled && offset >= outputPcm.size) {
                completedNormally = true
                try {
                    track.stop()
                } catch (_: Throwable) {
                }
                val bytesPerSec = chosenRate.toLong() * (if (chosenStereo) 2L else 1L) * 2L
                val bufferDrainMs = ((chosenBufferBytes.toLong() * 1000L) / bytesPerSec.coerceAtLeast(1L)) + 120L
                delay(bufferDrainMs.coerceIn(180L, 450L))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "High-tech soundboard playback interrupted: ${t.message}")
        } finally {
            val immediateFlush = !completedNormally
            synchronized(trackLock) {
                if (activeTrack === track) {
                    stopAndReleaseLocked(immediateFlush = immediateFlush)
                } else {
                    safeRelease(track, immediateFlush = immediateFlush)
                }
            }
        }
    }

    private fun tryCreateStreamTrack(sampleRateHz: Int, channelMask: Int): Pair<AudioTrack, Int>? {
        return try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRateHz,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return null
            val bufferBytes = maxOf(minBuf * 2, 8192)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRateHz)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track to bufferBytes
            } else {
                safeRelease(track, immediateFlush = true)
                null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "AudioTrack config ($sampleRateHz Hz, mask=$channelMask) unavailable: ${t.message}")
            null
        }
    }

    override fun release() {
        isEnabled = false
        playJob?.cancel()
        synchronized(trackLock) {
            interruptActiveTrackLocked()
        }
        scope.cancel()
        pcmCache.clear()
    }

    private fun interruptActiveTrackLocked() {
        val track = activeTrack ?: return
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
                track.stop()
            }
        } catch (_: Throwable) {
        }
    }

    private fun stopAndReleaseLocked(immediateFlush: Boolean = true) {
        activeTrack?.let { safeRelease(it, immediateFlush) }
        activeTrack = null
    }

    private fun safeRelease(track: AudioTrack, immediateFlush: Boolean = true) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                if (immediateFlush) {
                    track.pause()
                    track.flush()
                }
                track.stop()
            }
        } catch (_: Throwable) {
        }
        try {
            track.release()
        } catch (_: Throwable) {
        }
    }
}

/**
 * Resamples mono PCM16 to target rate, interleaves L=R stereo frames, and appends a short silence
 * tail so Android audio HAL hardware buffers drain completely without clipping the final milliseconds.
 */
internal fun prepareStereoPcmWithTail(
    monoSamples: ShortArray,
    srcRateHz: Int,
    dstRateHz: Int,
    tailMs: Int = 140
): ShortArray {
    val resampled = resampleMonoPcm(monoSamples, srcRateHz, dstRateHz)
    val tailFrames = (dstRateHz * tailMs.coerceAtLeast(0)) / 1000
    val totalFrames = resampled.size + tailFrames
    val stereo = ShortArray(totalFrames * 2)
    for (i in resampled.indices) {
        val sample = resampled[i]
        stereo[i * 2] = sample
        stereo[i * 2 + 1] = sample
    }
    return stereo
}

internal fun prepareMonoPcmWithTail(
    monoSamples: ShortArray,
    srcRateHz: Int,
    dstRateHz: Int,
    tailMs: Int = 140
): ShortArray {
    val resampled = resampleMonoPcm(monoSamples, srcRateHz, dstRateHz)
    val tailFrames = (dstRateHz * tailMs.coerceAtLeast(0)) / 1000
    val out = ShortArray(resampled.size + tailFrames)
    resampled.copyInto(out)
    return out
}

private fun resampleMonoPcm(
    samples: ShortArray,
    srcRateHz: Int,
    dstRateHz: Int
): ShortArray {
    if (samples.isEmpty() || srcRateHz <= 0 || dstRateHz <= 0 || srcRateHz == dstRateHz) {
        return samples
    }
    val ratio = srcRateHz.toDouble() / dstRateHz.toDouble()
    val dstLen = ((samples.size.toLong() * dstRateHz.toLong()) / srcRateHz.toLong()).toInt().coerceAtLeast(1)
    val out = ShortArray(dstLen)
    for (i in 0 until dstLen) {
        val srcPos = i * ratio
        val idx0 = srcPos.toInt().coerceIn(0, samples.lastIndex)
        val idx1 = (idx0 + 1).coerceAtMost(samples.lastIndex)
        val frac = srcPos - idx0
        val interp = samples[idx0] * (1.0 - frac) + samples[idx1] * frac
        out[i] = round(interp).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
    return out
}

/**
 * Pure Kotlin High-Tech J.A.R.V.I.S. HUD Soundboard Synthesizer.
 * Generates 10 clean, futuristic holographic HUD soundboard cues (crystalline telemetry pings,
 * arc-reactor core engage, optical fold, radar scan pulse, data uplink, verification chord,
 * tactical warning pulse, micro-glass click, and standby tone).
 */
object MechaSoundSynthesizer {

    fun synthesize(
        effect: MechaSoundEffect,
        @Suppress("UNUSED_PARAMETER") theme: AppThemeStyle = AppThemeStyle.JARVIS_HUD
    ): ShortArray {
        val raw = when (effect) {
            MechaSoundEffect.TRANSFORM_EXPAND -> synthesizeArcEngage()
            MechaSoundEffect.TRANSFORM_COLLAPSE -> synthesizeHudFold()
            MechaSoundEffect.CALIBRATION_START -> synthesizeCoreCalibrate()
            MechaSoundEffect.CALIBRATION_LOCK -> synthesizeTargetLock()
            MechaSoundEffect.SCAN_ENGAGE -> synthesizeScanPulse()
            MechaSoundEffect.ANALYZE_DEPLOY -> synthesizeDataUplink()
            MechaSoundEffect.VERDICT_TRUTH -> synthesizeVerifiedChime()
            MechaSoundEffect.VERDICT_LIE_ALERT -> synthesizeAlertPulse()
            MechaSoundEffect.UI_SHIFT -> synthesizeHudTap()
            MechaSoundEffect.POWER_DOWN -> synthesizeStandby()
        }
        return normalizeToPcm16(raw, targetPeak = 0.90)
    }

    /** Crystalline arc-reactor power-up sweep + sub-harmonic resonance + bright lock sparkle. */
    private fun synthesizeArcEngage(): DoubleArray {
        val durationSec = 0.54
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var corePhase = 0.0
        var shimmerPhase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val coreFreq = 160.0 + 720.0 * p * p
            val shimmerFreq = 880.0 + 1320.0 * p
            corePhase += 2.0 * PI * coreFreq / SAMPLE_RATE_HZ
            shimmerPhase += 2.0 * PI * shimmerFreq / SAMPLE_RATE_HZ
            val env = (1.0 - exp(-t * 55.0)) * (1.0 - 0.55 * p * p)
            var sample = (sin(corePhase) * 0.52 + sin(corePhase * 2.0) * 0.22 + sin(shimmerPhase) * 0.28) * env
            if (t >= 0.36) {
                val lt = t - 0.36
                val bellEnv = (1.0 - exp(-lt * 180.0)) * exp(-lt * 14.0)
                sample += (sin(2.0 * PI * 1567.98 * lt) + 0.45 * sin(2.0 * PI * 2349.32 * lt)) * bellEnv * 0.45
            }
            out[i] = tanh(sample * 1.18)
        }
        return out
    }

    /** Sleek downward holographic glass shutter fold. */
    private fun synthesizeHudFold(): DoubleArray {
        val durationSec = 0.36
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val freq = 1480.0 * exp(-p * 2.15) + 180.0
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val env = (1.0 - exp(-t * 140.0)) * (1.0 - p).coerceAtLeast(0.0)
            val tone = sin(phase) * 0.68 + sin(phase * 1.5) * 0.25
            out[i] = tanh(tone * env * 1.15)
        }
        return out
    }

    /** Triple ascending precision HUD calibration telemetry pings. */
    private fun synthesizeCoreCalibrate(): DoubleArray {
        val notes = doubleArrayOf(783.99, 1046.50, 1318.51)
        val stepSec = 0.115
        val durationSec = 0.44
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            notes.forEachIndexed { idx, freq ->
                val start = idx * stepSec
                if (t >= start) {
                    val lt = t - start
                    val env = (1.0 - exp(-lt * 220.0)) * exp(-lt * 16.0)
                    val tone = sin(2.0 * PI * freq * lt) + 0.28 * sin(2.0 * PI * freq * 2.0 * lt)
                    sample += tone * env * 0.55
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    /** Crisp dual-harmonic J.A.R.V.I.S. target/ID acquisition lock. */
    private fun synthesizeTargetLock(): DoubleArray {
        val durationSec = 0.36
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val notes = listOf(0.0 to 1174.66, 0.09 to 1760.0)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for ((onset, freq) in notes) {
                if (t >= onset) {
                    val lt = t - onset
                    val env = (1.0 - exp(-lt * 240.0)) * exp(-lt * 13.5)
                    val glass = sin(2.0 * PI * freq * lt) +
                        0.32 * sin(2.0 * PI * (freq * 1.5) * lt) +
                        0.18 * sin(2.0 * PI * (freq * 2.0) * lt)
                    sample += glass * env * 0.48
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    /** High-tech biometric holographic sonar sweep. */
    private fun synthesizeScanPulse(): DoubleArray {
        val durationSec = 0.46
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val freq = 520.0 + 1180.0 * sin(PI * p)
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val lfo = 0.65 + 0.35 * sin(2.0 * PI * 18.0 * t)
            val env = (1.0 - exp(-t * 90.0)) * exp(-t * 4.2)
            val tone = (sin(phase) * 0.62 + sin(phase * 2.0) * 0.25) * lfo
            out[i] = tanh(tone * env * 1.25)
        }
        return out
    }

    /** Rapid futuristic telemetry data-uplink packet arpeggio. */
    private fun synthesizeDataUplink(): DoubleArray {
        val freqs = doubleArrayOf(659.25, 880.0, 1174.66, 1318.51, 1760.0, 2093.0)
        val stepSec = 0.058
        val durationSec = 0.48
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            freqs.forEachIndexed { idx, freq ->
                val onset = idx * stepSec
                if (t >= onset) {
                    val lt = t - onset
                    val env = (1.0 - exp(-lt * 260.0)) * exp(-lt * 19.0)
                    val chime = sin(2.0 * PI * freq * lt) + 0.24 * sin(2.0 * PI * freq * 2.0 * lt)
                    sample += chime * env * 0.44
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    /** Warm futuristic major-9th holographic verification chime. */
    private fun synthesizeVerifiedChime(): DoubleArray {
        val durationSec = 0.56
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val chord = doubleArrayOf(523.25, 659.25, 783.99, 1174.66)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            chord.forEachIndexed { idx, freq ->
                val onset = idx * 0.052
                if (t >= onset) {
                    val lt = t - onset
                    val env = (1.0 - exp(-lt * 110.0)) * exp(-lt * 5.2)
                    val tone = sin(2.0 * PI * freq * lt) + 0.22 * sin(2.0 * PI * freq * 2.0 * lt) * exp(-lt * 10.0)
                    sample += tone * env * 0.34
                }
            }
            out[i] = tanh(sample * 1.12)
        }
        return out
    }

    /** Clean, urgent dual-pulse high-tech tactical warning cue. */
    private fun synthesizeAlertPulse(): DoubleArray {
        val durationSec = 0.56
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (burst in doubleArrayOf(0.0, 0.26)) {
                val bt = t - burst
                if (bt in 0.0..0.22) {
                    val p = bt / 0.22
                    val freq = 740.0 - 260.0 * p
                    phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                    val env = (1.0 - exp(-bt * 160.0)) * exp(-bt * 7.5)
                    val tone = sin(phase) * 0.62 + sin(phase * 2.0) * 0.28 + sin(phase * 1.5) * 0.18
                    sample += tone * env
                }
            }
            out[i] = tanh(sample * 1.32)
        }
        return out
    }

    /** Ultra-crisp micro-crystalline HUD tap click. */
    private fun synthesizeHudTap(): DoubleArray {
        val durationSec = 0.085
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val freq = 1480.0 + 760.0 * (t / durationSec)
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val env = (1.0 - exp(-t * 320.0)) * exp(-t * 42.0)
            val tone = sin(phase) * 0.72 + sin(phase * 2.0) * 0.22
            out[i] = tanh(tone * env * 1.15)
        }
        return out
    }

    /** Smooth descending holographic standby tone. */
    private fun synthesizeStandby(): DoubleArray {
        val durationSec = 0.40
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val freq = 820.0 * exp(-p * 1.85) + 120.0
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val env = (1.0 - exp(-t * 90.0)) * (1.0 - p).coerceAtLeast(0.0)
            val tone = sin(phase) * 0.70 + sin(phase * 2.0) * 0.20
            out[i] = tanh(tone * env * 1.15)
        }
        return out
    }

    private fun normalizeToPcm16(samples: DoubleArray, targetPeak: Double): ShortArray {
        var maxAmp = 0.0
        for (v in samples) {
            val a = abs(v)
            if (a > maxAmp) maxAmp = a
        }
        val gain = if (maxAmp > 1e-6) (targetPeak / maxAmp).coerceAtMost(2.5) else 1.0
        return ShortArray(samples.size) { idx ->
            val scaled = (samples[idx] * gain).coerceIn(-1.0, 1.0)
            (scaled * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
