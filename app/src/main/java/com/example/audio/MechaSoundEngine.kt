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
 * Original procedural sound cues synthesized locally via PCM DSP with zero copyrighted audio assets.
 * Automatically adapts to the active theme (Cyberpunk Mecha, Star Wars, Star Trek, or Hacker).
 */
enum class MechaSoundEffect {
    TRANSFORM_EXPAND,
    TRANSFORM_COLLAPSE,
    CALIBRATION_START,
    CALIBRATION_LOCK,
    SCAN_ENGAGE,
    ANALYZE_DEPLOY,
    VERDICT_TRUTH,
    VERDICT_LIE_ALERT,
    UI_SHIFT,
    POWER_DOWN
}

interface SoundPlayer {
    var isEnabled: Boolean
    fun setTheme(theme: AppThemeStyle) {}
    fun play(effect: MechaSoundEffect)
    fun release()
}

class MechaSoundEngine(
    initialTheme: AppThemeStyle = AppThemeStyle.CYBERPUNK_MECHA
) : SoundPlayer {
    @Volatile
    override var isEnabled: Boolean = true

    @Volatile
    private var currentTheme: AppThemeStyle = initialTheme

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pcmCache = ConcurrentHashMap<Pair<AppThemeStyle, MechaSoundEffect>, ShortArray>()
    private val trackLock = Any()
    private val playbackMutex = Mutex()
    private var activeTrack: AudioTrack? = null
    private var playJob: Job? = null

    override fun setTheme(theme: AppThemeStyle) {
        currentTheme = theme
    }

    override fun play(effect: MechaSoundEffect) {
        if (!isEnabled) return
        val theme = currentTheme

        // Immediately signal any active AudioTrack to stop unblocking WRITE_BLOCKING without releasing concurrently
        playJob?.cancel()
        synchronized(trackLock) {
            interruptActiveTrackLocked()
        }

        playJob = scope.launch {
            val monoSamples = pcmCache.getOrPut(theme to effect) {
                MechaSoundSynthesizer.synthesize(effect, theme)
            }
            if (!isActive || !isEnabled || monoSamples.isEmpty()) return@launch
            playbackMutex.withLock {
                if (!isActive || !isEnabled) return@withLock
                playPcmStreaming(monoSamples)
            }
        }
    }

    /**
     * Streams PCM audio via AudioTrack.MODE_STREAM on USAGE_MEDIA (STREAM_MUSIC) so SFX remain
     * clearly audible on Android devices & emulators (even in Vibrate mode or while AudioRecord is
     * active). Automatically falls back across Stereo 48kHz -> Stereo 44.1kHz -> Mono 44.1kHz to
     * match any Android audio HAL.
     */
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

            // Compute exact ring-buffer drain delay so the hardware/emulator mixer finishes playing before release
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
        } catch (t: Throwable) {
            Log.w(TAG, "Themed SFX playback interrupted: ${t.message}")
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
 * Pure Kotlin procedural DSP synthesizer generating 4 distinct themed sound packs:
 * 1. Cyberpunk Mecha (transforming metallic robotics)
 * 2. Star Wars (plasma saber ignite/retract, astromech droid chirps, holocron, hyperdrive, imperial alert)
 * 3. Star Trek (LCARS console chirps, tricorder dual-oscillator warble, comm-badge, transporter shimmer, red alert)
 * 4. Hacker (mechanical keystrokes, FSK modem handshake, hex-decrypt cascade, root chime, firewall alarm)
 */
object MechaSoundSynthesizer {

    fun synthesize(
        effect: MechaSoundEffect,
        theme: AppThemeStyle = AppThemeStyle.CYBERPUNK_MECHA
    ): ShortArray {
        val raw = when (theme) {
            AppThemeStyle.CYBERPUNK_MECHA -> synthesizeCyberpunkMecha(effect)
            AppThemeStyle.STAR_WARS -> synthesizeStarWars(effect)
            AppThemeStyle.STAR_TREK -> synthesizeStarTrek(effect)
            AppThemeStyle.HACKER -> synthesizeHacker(effect)
        }
        return normalizeToPcm16(raw, targetPeak = 0.90)
    }

    // =========================================================================
    // PACK 1: CYBERPUNK MECHA
    // =========================================================================

    private fun synthesizeCyberpunkMecha(effect: MechaSoundEffect): DoubleArray {
        return when (effect) {
            MechaSoundEffect.TRANSFORM_EXPAND -> synthesizeTransformSequence(expanding = true)
            MechaSoundEffect.TRANSFORM_COLLAPSE -> synthesizeTransformSequence(expanding = false)
            MechaSoundEffect.CALIBRATION_START -> synthesizeCalibrationStart()
            MechaSoundEffect.CALIBRATION_LOCK -> synthesizeCalibrationLock()
            MechaSoundEffect.SCAN_ENGAGE -> synthesizeScanEngage()
            MechaSoundEffect.ANALYZE_DEPLOY -> synthesizeAnalyzeDeploy()
            MechaSoundEffect.VERDICT_TRUTH -> synthesizeVerdictTruth()
            MechaSoundEffect.VERDICT_LIE_ALERT -> synthesizeVerdictLieAlert()
            MechaSoundEffect.UI_SHIFT -> synthesizeUiShift()
            MechaSoundEffect.POWER_DOWN -> synthesizePowerDown()
        }
    }

    private fun synthesizeTransformSequence(expanding: Boolean): DoubleArray {
        val durationSec = if (expanding) 0.62 else 0.56
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(if (expanding) 0x54524E53L else 0x434F4C4CL)

        val stepFreqs = if (expanding) {
            doubleArrayOf(360.0, 210.0, 540.0, 255.0, 740.0)
        } else {
            doubleArrayOf(710.0, 285.0, 510.0, 195.0, 118.0)
        }
        val stepCount = stepFreqs.size
        val stepDuration = (durationSec - 0.09) / stepCount

        var carrierPhase = 0.0
        var modPhase = 0.0
        var ringPhase = 0.0
        var servoPhase = 0.0
        var lastNoise = 0.0

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0

            val stepIdx = (t / stepDuration).toInt()
            if (stepIdx < stepCount) {
                val localT = t - stepIdx * stepDuration
                val stepProgress = (localT / stepDuration).coerceIn(0.0, 1.0)
                val baseFreq = stepFreqs[stepIdx]
                val sweepFactor = if (stepIdx % 2 == 0) 1.0 + 0.34 * stepProgress else 1.0 - 0.28 * stepProgress
                val freq = baseFreq * sweepFactor

                carrierPhase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                modPhase += 2.0 * PI * (freq * 2.71) / SAMPLE_RATE_HZ
                ringPhase += 2.0 * PI * (freq * 1.414) / SAMPLE_RATE_HZ

                val fmTone = sin(carrierPhase + 2.6 * sin(modPhase))
                val ringTone = fmTone * sin(ringPhase)
                val env = (1.0 - exp(-localT * 140.0)) * exp(-localT * 11.0)

                val white = rng.next()
                val hpNoise = white - 0.85 * lastNoise
                lastNoise = white
                val clickEnv = exp(-localT * 95.0)

                sample += (0.58 * ringTone + 0.34 * fmTone) * env + 0.55 * hpNoise * clickEnv
            }

            val overallProgress = (t / durationSec).coerceIn(0.0, 1.0)
            val servoFreq = if (expanding) 135.0 + 420.0 * overallProgress else 490.0 - 380.0 * overallProgress
            servoPhase += 2.0 * PI * servoFreq / SAMPLE_RATE_HZ
            val servoSaw = 2.0 * ((servoPhase / (2.0 * PI)) % 1.0) - 1.0
            sample += servoSaw * sin(PI * overallProgress) * 0.22

            val latchStart = durationSec - 0.10
            if (t >= latchStart) {
                val lt = t - latchStart
                val thumpFreq = 165.0 * exp(-lt * 16.0) + 52.0
                val thump = sin(2.0 * PI * thumpFreq * lt) * exp(-lt * 26.0)
                val clang = sin(2.0 * PI * 1480.0 * lt) * sin(2.0 * PI * 2130.0 * lt) * exp(-lt * 34.0)
                sample += 0.65 * thump + 0.35 * clang
            }

            out[i] = tanh(sample * 1.35)
        }
        return out
    }

    private fun synthesizeCalibrationStart(): DoubleArray {
        val durationSec = 0.44
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x43414C42L)
        var phase = 0.0
        var modPhase = 0.0

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val freq = 220.0 + 580.0 * p * p
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            modPhase += 2.0 * PI * (freq * 1.97) / SAMPLE_RATE_HZ
            val env = (1.0 - exp(-t * 45.0)) * exp(-t * 3.2)
            var sample = sin(phase + 1.4 * sin(modPhase)) * env * 0.65
            for (clickAt in doubleArrayOf(0.05, 0.17, 0.30)) {
                if (t >= clickAt) {
                    val ct = t - clickAt
                    sample += (rng.next() * 0.45 + sin(2.0 * PI * 1650.0 * ct) * 0.35) * exp(-ct * 110.0)
                }
            }
            out[i] = tanh(sample * 1.2)
        }
        return out
    }

    private fun synthesizeCalibrationLock(): DoubleArray {
        val durationSec = 0.38
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val notes = doubleArrayOf(587.33, 880.0, 1174.66)
        val noteLen = 0.085
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            notes.forEachIndexed { idx, freq ->
                val start = idx * noteLen
                if (t >= start) {
                    val nt = t - start
                    val env = (1.0 - exp(-nt * 160.0)) * exp(-nt * 13.0)
                    val tone = sin(2.0 * PI * freq * nt) + 0.35 * sin(2.0 * PI * freq * 2.0 * nt)
                    val shimmer = sin(2.0 * PI * (freq * 1.5) * nt) * 0.2
                    sample += (tone + shimmer) * env * 0.45
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    private fun synthesizeScanEngage(): DoubleArray {
        val durationSec = 0.48
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x5343414EL)
        var sonarPhase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (snapAt in doubleArrayOf(0.0, 0.075)) {
                if (t >= snapAt) {
                    val st = t - snapAt
                    val metal = sin(2.0 * PI * 420.0 * st) * sin(2.0 * PI * 1120.0 * st)
                    sample += (metal * 0.6 + rng.next() * 0.45) * exp(-st * 75.0)
                }
            }
            if (t >= 0.13) {
                val lt = t - 0.13
                val freq = if (lt < 0.14) 460.0 + (780.0 * (lt / 0.14)) else 1240.0 - (420.0 * ((lt - 0.14) / 0.21).coerceIn(0.0, 1.0))
                sonarPhase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                val env = (1.0 - exp(-lt * 90.0)) * exp(-lt * 8.5)
                sample += (sin(sonarPhase) + 0.3 * sin(sonarPhase * 2.5)) * env * 0.7
            }
            out[i] = tanh(sample * 1.25)
        }
        return out
    }

    private fun synthesizeAnalyzeDeploy(): DoubleArray {
        val durationSec = 0.58
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x414E414CL)
        val freqs = doubleArrayOf(280.0, 420.0, 310.0, 560.0, 390.0, 820.0)
        val stepDur = 0.068
        var phase = 0.0
        var subPhase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            val idx = (t / stepDur).toInt()
            if (idx < freqs.size) {
                val lt = t - idx * stepDur
                val f = freqs[idx]
                phase += 2.0 * PI * f / SAMPLE_RATE_HZ
                val mod = sin(2.0 * PI * (f * 2.41) * lt)
                val env = (1.0 - exp(-lt * 160.0)) * exp(-lt * 18.0)
                sample += (sin(phase + 2.0 * mod) * 0.65 + rng.next() * 0.35 * exp(-lt * 90.0)) * env
            }
            if (t >= 0.36) {
                val bt = t - 0.36
                val subFreq = 190.0 * exp(-bt * 7.5) + 58.0
                subPhase += 2.0 * PI * subFreq / SAMPLE_RATE_HZ
                val subEnv = (1.0 - exp(-bt * 80.0)) * exp(-bt * 11.0)
                sample += sin(subPhase) * subEnv * 0.78
            }
            out[i] = tanh(sample * 1.3)
        }
        return out
    }

    private fun synthesizeVerdictTruth(): DoubleArray {
        val durationSec = 0.56
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val chord = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            chord.forEachIndexed { idx, freq ->
                val onset = idx * 0.055
                if (t >= onset) {
                    val nt = t - onset
                    val env = (1.0 - exp(-nt * 95.0)) * exp(-nt * 5.2)
                    sample += (sin(2.0 * PI * freq * nt) + sin(2.0 * PI * freq * 2.0 * nt) * 0.25 * exp(-nt * 12.0)) * env * 0.34
                }
            }
            out[i] = tanh(sample * 1.1)
        }
        return out
    }

    private fun synthesizeVerdictLieAlert(): DoubleArray {
        val durationSec = 0.60
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x4C494521L)
        var carrierPhase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (burstStart in doubleArrayOf(0.0, 0.26)) {
                val bt = t - burstStart
                if (bt in 0.0..0.24) {
                    val p = bt / 0.24
                    val freq = 490.0 - 235.0 * p
                    carrierPhase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                    val ring = sin(2.0 * PI * (freq * 1.33) * bt)
                    val saw = 2.0 * ((carrierPhase / (2.0 * PI)) % 1.0) - 1.0
                    val env = (1.0 - exp(-bt * 120.0)) * exp(-bt * 7.5)
                    val crunch = rng.next() * 0.25 * exp(-bt * 35.0)
                    sample += ((saw * 0.55 + sin(carrierPhase) * ring * 0.55) * env) + crunch
                }
            }
            out[i] = tanh(sample * 1.45)
        }
        return out
    }

    private fun synthesizeUiShift(): DoubleArray {
        val durationSec = 0.095
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x55495348L)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val freq = 340.0 + 480.0 * (t / durationSec)
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val ring = sin(2.0 * PI * (freq * 1.62) * t)
            val env = (1.0 - exp(-t * 220.0)) * exp(-t * 32.0)
            val click = rng.next() * 0.45 * exp(-t * 140.0)
            out[i] = tanh((sin(phase) * ring * 0.65 * env + click) * 1.15)
        }
        return out
    }

    private fun synthesizePowerDown(): DoubleArray {
        val durationSec = 0.42
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x50575244L)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val freq = 520.0 * exp(-p * 1.95) + 75.0
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val mod = sin(2.0 * PI * (freq * 2.1) * t)
            val env = (1.0 - exp(-t * 80.0)) * (1.0 - p).coerceAtLeast(0.0)
            var sample = sin(phase + 1.5 * mod) * env * 0.7
            for (tickAt in doubleArrayOf(0.04, 0.13, 0.25)) {
                if (t >= tickAt) sample += rng.next() * 0.35 * exp(-(t - tickAt) * 120.0)
            }
            out[i] = tanh(sample * 1.2)
        }
        return out
    }

    // =========================================================================
    // PACK 2: STAR WARS (Plasma Saber, Astromech Droid, Holocron, Hyperdrive)
    // =========================================================================

    private fun synthesizeStarWars(effect: MechaSoundEffect): DoubleArray {
        return when (effect) {
            MechaSoundEffect.TRANSFORM_EXPAND,
            MechaSoundEffect.SCAN_ENGAGE -> synthesizePlasmaSaber(igniting = true)
            MechaSoundEffect.TRANSFORM_COLLAPSE,
            MechaSoundEffect.POWER_DOWN -> synthesizePlasmaSaber(igniting = false)
            MechaSoundEffect.CALIBRATION_START -> synthesizeDroidChirp(extended = true)
            MechaSoundEffect.UI_SHIFT -> synthesizeDroidChirp(extended = false)
            MechaSoundEffect.CALIBRATION_LOCK -> synthesizeHolocronResonance()
            MechaSoundEffect.ANALYZE_DEPLOY -> synthesizeHyperdriveSurge()
            MechaSoundEffect.VERDICT_TRUTH -> synthesizeGalacticFanfare()
            MechaSoundEffect.VERDICT_LIE_ALERT -> synthesizeImperialWarning()
        }
    }

    private fun synthesizePlasmaSaber(igniting: Boolean): DoubleArray {
        val durationSec = if (igniting) 0.68 else 0.50
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(if (igniting) 0x53414252L else 0x52455452L)
        var humPhase = 0.0
        var harmPhase = 0.0
        var lfoPhase = 0.0
        var lpNoise = 0.0

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            // Plasma snap-hiss burst + sweeping resonant dual-oscillator hum
            val pitchMult = if (igniting) {
                0.72 + 0.34 * (1.0 - exp(-t * 12.0)) + 0.06 * sin(2.0 * PI * 7.5 * t)
            } else {
                1.08 * (1.0 - 0.68 * p * p).coerceAtLeast(0.25)
            }
            val baseFreq = 96.0 * pitchMult
            humPhase += 2.0 * PI * baseFreq / SAMPLE_RATE_HZ
            harmPhase += 2.0 * PI * (baseFreq * 1.503) / SAMPLE_RATE_HZ
            lfoPhase += 2.0 * PI * 14.0 / SAMPLE_RATE_HZ

            val pulse = 0.62 + 0.38 * sin(lfoPhase)
            val hum = (sin(humPhase) * 0.55 + sin(harmPhase) * 0.35 + sin(humPhase * 3.0) * 0.22) * pulse
            val white = rng.next()
            lpNoise = 0.72 * lpNoise + 0.28 * white
            val snapHiss = if (igniting) {
                (white - lpNoise) * exp(-t * 14.0) * 0.95 + lpNoise * exp(-t * 4.5) * 0.45
            } else {
                (white - lpNoise) * (1.0 - exp(-t * 30.0)) * exp(-t * 6.5) * 0.72
            }
            val env = if (igniting) {
                (1.0 - exp(-t * 65.0)) * (1.0 - 0.45 * p * p)
            } else {
                (1.0 - exp(-t * 90.0)) * (1.0 - p).coerceAtLeast(0.0)
            }
            out[i] = tanh((hum * 0.85 + snapHiss) * env * 1.45)
        }
        return out
    }

    private fun synthesizeDroidChirp(extended: Boolean): DoubleArray {
        val durationSec = if (extended) 0.44 else 0.14
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        val segments = if (extended) {
            listOf(
                Triple(0.00, 0.11, 1480.0 to 2650.0),
                Triple(0.12, 0.23, 2240.0 to 1180.0),
                Triple(0.25, 0.42, 1320.0 to 2920.0)
            )
        } else {
            listOf(Triple(0.00, 0.13, 1650.0 to 2580.0))
        }
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for ((start, end, range) in segments) {
                if (t in start..end) {
                    val lt = t - start
                    val dur = (end - start).coerceAtLeast(0.01)
                    val p = lt / dur
                    val vibrato = 120.0 * sin(2.0 * PI * 38.0 * lt)
                    val freq = range.first + (range.second - range.first) * p + vibrato
                    phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                    val env = (1.0 - exp(-lt * 180.0)) * exp(-lt * 10.0)
                    val formant = sin(phase + 0.8 * sin(phase * 2.0))
                    sample += formant * env * 0.72
                }
            }
            out[i] = tanh(sample * 1.2)
        }
        return out
    }

    private fun synthesizeHolocronResonance(): DoubleArray {
        val durationSec = 0.50
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val freqs = doubleArrayOf(440.0, 659.25, 880.0, 1318.51)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            freqs.forEachIndexed { idx, f ->
                val onset = idx * 0.045
                if (t >= onset) {
                    val nt = t - onset
                    val env = (1.0 - exp(-nt * 65.0)) * exp(-nt * 5.0)
                    val shimmer = 1.0 + 0.12 * sin(2.0 * PI * 11.0 * nt)
                    sample += sin(2.0 * PI * f * nt * shimmer) * env * 0.34
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    private fun synthesizeHyperdriveSurge(): DoubleArray {
        val durationSec = 0.62
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x48595052L)
        var phase = 0.0
        var subPhase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val turbineFreq = 180.0 + 1650.0 * p * p * p
            phase += 2.0 * PI * turbineFreq / SAMPLE_RATE_HZ
            subPhase += 2.0 * PI * (65.0 + 95.0 * p) / SAMPLE_RATE_HZ
            val env = (1.0 - exp(-t * 35.0)) * exp(-((p - 0.85).coerceAtLeast(0.0)) * 16.0)
            val whoosh = rng.next() * 0.32 * p
            out[i] = tanh((sin(phase) * 0.55 + sin(subPhase) * 0.55 + whoosh) * env * 1.35)
        }
        return out
    }

    private fun synthesizeGalacticFanfare(): DoubleArray {
        val durationSec = 0.62
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        // Warm heroic fifth + octave brassy swell
        val notes = listOf(0.0 to 392.0, 0.12 to 587.33, 0.24 to 783.99)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for ((start, freq) in notes) {
                if (t >= start) {
                    val nt = t - start
                    val env = (1.0 - exp(-nt * 48.0)) * exp(-nt * 4.5)
                    val brass = sin(2.0 * PI * freq * nt) + 0.45 * sin(2.0 * PI * freq * 2.0 * nt) + 0.22 * sin(2.0 * PI * freq * 3.0 * nt)
                    sample += brass * env * 0.34
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    private fun synthesizeImperialWarning(): DoubleArray {
        val durationSec = 0.64
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (burst in doubleArrayOf(0.0, 0.31)) {
                val bt = t - burst
                if (bt in 0.0..0.26) {
                    val p = bt / 0.26
                    val freq = 310.0 - 95.0 * p
                    phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                    val saw = 2.0 * ((phase / (2.0 * PI)) % 1.0) - 1.0
                    val env = (1.0 - exp(-bt * 95.0)) * exp(-bt * 6.0)
                    sample += (saw * 0.65 + sin(phase * 0.5) * 0.45) * env
                }
            }
            out[i] = tanh(sample * 1.4)
        }
        return out
    }

    // =========================================================================
    // PACK 3: STAR TREK (LCARS Console, Tricorder Warble, Comm-Badge, Red Alert)
    // =========================================================================

    private fun synthesizeStarTrek(effect: MechaSoundEffect): DoubleArray {
        return when (effect) {
            MechaSoundEffect.UI_SHIFT -> synthesizeLcarsBeep(doubleArrayOf(1320.0, 1760.0), 0.048)
            MechaSoundEffect.TRANSFORM_EXPAND,
            MechaSoundEffect.CALIBRATION_START -> synthesizeTricorderWarble(durationSec = 0.52)
            MechaSoundEffect.SCAN_ENGAGE -> synthesizeTricorderWarble(durationSec = 0.42)
            MechaSoundEffect.CALIBRATION_LOCK -> synthesizeCommBadgeChirp()
            MechaSoundEffect.ANALYZE_DEPLOY -> synthesizeTransporterShimmer()
            MechaSoundEffect.VERDICT_TRUTH -> synthesizeLcarsBeep(doubleArrayOf(880.0, 1108.73, 1318.51, 1760.0), 0.095)
            MechaSoundEffect.VERDICT_LIE_ALERT -> synthesizeRedAlertKlaxon()
            MechaSoundEffect.TRANSFORM_COLLAPSE,
            MechaSoundEffect.POWER_DOWN -> synthesizeLcarsBeep(doubleArrayOf(1480.0, 1108.73, 740.0), 0.085)
        }
    }

    private fun synthesizeLcarsBeep(notes: DoubleArray, stepSec: Double): DoubleArray {
        val durationSec = notes.size * stepSec + 0.06
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val idx = (t / stepSec).toInt()
            if (idx < notes.size) {
                val lt = t - idx * stepSec
                val freq = notes[idx]
                val env = (1.0 - exp(-lt * 320.0)) * exp(-((lt - stepSec * 0.65).coerceAtLeast(0.0)) * 55.0)
                val pure = sin(2.0 * PI * freq * lt) + 0.12 * sin(2.0 * PI * freq * 2.0 * lt)
                out[i] = tanh(pure * env * 0.85)
            }
        }
        return out
    }

    private fun synthesizeTricorderWarble(durationSec: Double): DoubleArray {
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phaseA = 0.0
        var phaseB = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val lfo = sin(2.0 * PI * 14.5 * t)
            val freqA = 1420.0 + 380.0 * lfo
            val freqB = 2160.0 - 460.0 * lfo
            phaseA += 2.0 * PI * freqA / SAMPLE_RATE_HZ
            phaseB += 2.0 * PI * freqB / SAMPLE_RATE_HZ
            val gate = 0.55 + 0.45 * sin(2.0 * PI * 7.25 * t)
            val env = (1.0 - exp(-t * 95.0)) * (1.0 - (t / durationSec) * 0.35)
            out[i] = tanh((sin(phaseA) * 0.55 + sin(phaseB) * 0.42) * gate * env * 1.1)
        }
        return out
    }

    private fun synthesizeCommBadgeChirp(): DoubleArray {
        val durationSec = 0.30
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            // Signature two-part upward bridge comm chirp
            if (t in 0.0..0.11) {
                val p = t / 0.11
                val f = 1150.0 + 980.0 * p
                phase += 2.0 * PI * f / SAMPLE_RATE_HZ
                val env = (1.0 - exp(-t * 240.0)) * exp(-t * 16.0)
                sample += (sin(phase) + 0.2 * sin(phase * 2.0)) * env * 0.8
            } else if (t in 0.13..0.28) {
                val lt = t - 0.13
                val p = lt / 0.15
                val f = 1520.0 + 820.0 * p
                phase += 2.0 * PI * f / SAMPLE_RATE_HZ
                val env = (1.0 - exp(-lt * 220.0)) * exp(-lt * 14.0)
                sample += (sin(phase) + 0.2 * sin(phase * 2.0)) * env * 0.85
            }
            out[i] = tanh(sample * 1.1)
        }
        return out
    }

    private fun synthesizeTransporterShimmer(): DoubleArray {
        val durationSec = 0.64
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val bellHarmonics = doubleArrayOf(587.33, 880.0, 1174.66, 1760.0, 2349.32)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            var sample = 0.0
            bellHarmonics.forEachIndexed { idx, freq ->
                val sparkle = 0.5 + 0.5 * sin(2.0 * PI * (18.0 + idx * 7.3) * t)
                val drift = freq * (1.0 + 0.015 * sin(2.0 * PI * (4.0 + idx) * t))
                sample += sin(2.0 * PI * drift * t) * sparkle * (0.30 - idx * 0.03)
            }
            val env = sin(PI * p) * (1.0 - exp(-t * 25.0))
            out[i] = tanh(sample * env * 1.3)
        }
        return out
    }

    private fun synthesizeRedAlertKlaxon(): DoubleArray {
        val durationSec = 0.66
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (burst in doubleArrayOf(0.0, 0.33)) {
                val bt = t - burst
                if (bt in 0.0..0.28) {
                    val p = bt / 0.28
                    val freq = 420.0 + 540.0 * p * p
                    phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                    val env = (1.0 - exp(-bt * 120.0)) * exp(-((p - 0.8).coerceAtLeast(0.0)) * 18.0)
                    val tone = sin(phase) * 0.65 + sin(phase * 2.0) * 0.30 + sin(phase * 3.0) * 0.18
                    sample += tone * env
                }
            }
            out[i] = tanh(sample * 1.35)
        }
        return out
    }

    // =========================================================================
    // PACK 4: HACKER (Mechanical Keystrokes, FSK Modem, Hex Decrypt, Firewall)
    // =========================================================================

    private fun synthesizeHacker(effect: MechaSoundEffect): DoubleArray {
        return when (effect) {
            MechaSoundEffect.UI_SHIFT -> synthesizeHackerKeystrokeBurst(clicks = 2, durationSec = 0.09)
            MechaSoundEffect.TRANSFORM_EXPAND,
            MechaSoundEffect.CALIBRATION_START -> synthesizeModemHandshake()
            MechaSoundEffect.SCAN_ENGAGE -> synthesizeHackerKeystrokeBurst(clicks = 7, durationSec = 0.42)
            MechaSoundEffect.CALIBRATION_LOCK -> synthesizeTerminalChime(doubleArrayOf(987.77, 1318.51))
            MechaSoundEffect.ANALYZE_DEPLOY -> synthesizeHexDecryptCascade()
            MechaSoundEffect.VERDICT_TRUTH -> synthesizeTerminalChime(doubleArrayOf(659.25, 987.77, 1318.51, 1975.53))
            MechaSoundEffect.VERDICT_LIE_ALERT -> synthesizeFirewallIntrusionAlarm()
            MechaSoundEffect.TRANSFORM_COLLAPSE,
            MechaSoundEffect.POWER_DOWN -> synthesizeCrtPowerDown()
        }
    }

    private fun synthesizeHackerKeystrokeBurst(clicks: Int, durationSec: Double): DoubleArray {
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x4B455953L)
        val spacing = durationSec / clicks.coerceAtLeast(1)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (c in 0 until clicks) {
                val start = c * spacing
                if (t >= start) {
                    val ct = t - start
                    if (ct < 0.045) {
                        val keyClick = rng.next() * exp(-ct * 220.0) * 0.72
                        val pitch = 1800.0 + (c % 3) * 420.0
                        val bitTick = (if (sin(2.0 * PI * pitch * ct) >= 0.0) 1.0 else -1.0) * exp(-ct * 140.0) * 0.35
                        sample += keyClick + bitTick
                    }
                }
            }
            out[i] = tanh(sample * 1.25)
        }
        return out
    }

    private fun synthesizeModemHandshake(): DoubleArray {
        val durationSec = 0.48
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x4D4F4445L)
        var phase = 0.0
        val bitRate = 48.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val bitIdx = (t * bitRate).toInt()
            // Pseudo-random FSK dual-frequency carrier toggle (1200 Hz / 2200 Hz / 2800 Hz)
            val freq = when ((bitIdx * 7 + 3) % 4) {
                0 -> 1200.0
                1 -> 2200.0
                2 -> 1650.0
                else -> 2650.0
            }
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val rawTone = sin(phase)
            // Subtle 4-bit quantization crunch for retro packet feel
            val quant = round(rawTone * 6.0) / 6.0
            val env = (1.0 - exp(-t * 140.0)) * (1.0 - (t / durationSec) * 0.25)
            val dataStatic = if (t > 0.30) rng.next() * 0.22 * exp(-(t - 0.30) * 14.0) else 0.0
            out[i] = tanh((quant * 0.78 + dataStatic) * env * 1.25)
        }
        return out
    }

    private fun synthesizeHexDecryptCascade(): DoubleArray {
        val durationSec = 0.56
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val freqs = doubleArrayOf(520.0, 780.0, 620.0, 1040.0, 880.0, 1320.0, 1180.0, 1760.0)
        val stepSec = 0.056
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val idx = (t / stepSec).toInt().coerceAtMost(freqs.lastIndex)
            val lt = t - idx * stepSec
            val f = freqs[idx]
            phase += 2.0 * PI * f / SAMPLE_RATE_HZ
            val sq = if (sin(phase) >= 0.0) 1.0 else -1.0
            val env = (1.0 - exp(-lt * 240.0)) * exp(-lt * 20.0)
            out[i] = tanh((sq * 0.45 + sin(phase) * 0.55) * env * 1.2)
        }
        return out
    }

    private fun synthesizeTerminalChime(notes: DoubleArray): DoubleArray {
        val stepSec = 0.075
        val durationSec = notes.size * stepSec + 0.12
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            notes.forEachIndexed { idx, freq ->
                val onset = idx * stepSec
                if (t >= onset) {
                    val nt = t - onset
                    val env = (1.0 - exp(-nt * 220.0)) * exp(-nt * 12.0)
                    val sq = if (sin(2.0 * PI * freq * nt) >= 0.0) 1.0 else -1.0
                    sample += (sin(2.0 * PI * freq * nt) * 0.65 + sq * 0.25) * env * 0.48
                }
            }
            out[i] = tanh(sample * 1.15)
        }
        return out
    }

    private fun synthesizeFirewallIntrusionAlarm(): DoubleArray {
        val durationSec = 0.58
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x46495245L)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var sample = 0.0
            for (burst in doubleArrayOf(0.0, 0.21, 0.40)) {
                val bt = t - burst
                if (bt in 0.0..0.15) {
                    val freq = if (bt < 0.075) 880.0 else 440.0
                    phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                    val sq = if (sin(phase) >= 0.0) 1.0 else -1.0
                    val glitch = rng.next() * 0.28 * exp(-bt * 45.0)
                    val env = (1.0 - exp(-bt * 200.0)) * exp(-bt * 8.0)
                    sample += (sq * 0.62 + glitch) * env
                }
            }
            out[i] = tanh(sample * 1.35)
        }
        return out
    }

    private fun synthesizeCrtPowerDown(): DoubleArray {
        val durationSec = 0.36
        val totalSamples = (SAMPLE_RATE_HZ * durationSec).toInt()
        val out = DoubleArray(totalSamples)
        val rng = DeterministicNoise(0x43525430L)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val p = t / durationSec
            val freq = 2400.0 * exp(-p * 3.2) + 85.0
            phase += 2.0 * PI * freq / SAMPLE_RATE_HZ
            val quant = round(sin(phase) * 4.0) / 4.0
            val env = (1.0 - exp(-t * 120.0)) * (1.0 - p).coerceAtLeast(0.0)
            val staticPop = rng.next() * 0.25 * exp(-t * 25.0)
            out[i] = tanh((quant * 0.72 + staticPop) * env * 1.2)
        }
        return out
    }

    // =========================================================================
    // SHARED DSP HELPERS
    // =========================================================================

    private fun normalizeToPcm16(samples: DoubleArray, targetPeak: Double): ShortArray {
        var maxAbs = 0.0
        for (v in samples) {
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
        }
        val gain = if (maxAbs > 1e-6) (targetPeak / maxAbs) else 1.0
        val pcm = ShortArray(samples.size)
        val fadeSamples = (SAMPLE_RATE_HZ * 0.008).toInt().coerceAtMost(samples.size / 4)
        for (i in samples.indices) {
            var fade = 1.0
            if (i < fadeSamples) {
                fade = i.toDouble() / fadeSamples
            } else if (i >= samples.size - fadeSamples) {
                fade = (samples.size - 1 - i).toDouble() / fadeSamples
            }
            val scaled = (samples[i] * gain * fade).coerceIn(-1.0, 1.0)
            pcm[i] = (scaled * Short.MAX_VALUE).toInt().toShort()
        }
        return pcm
    }

    private class DeterministicNoise(private var state: Long) {
        fun next(): Double {
            var x = state
            x = x xor (x shl 13)
            x = x xor (x ushr 7)
            x = x xor (x shl 17)
            state = x
            val unit = ((x ushr 11) and 0x1FFFFFL).toDouble() / 0x1FFFFFL.toDouble()
            return (unit * 2.0) - 1.0
        }
    }
}
