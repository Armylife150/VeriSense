package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "MechaSoundEngine"
internal const val SAMPLE_RATE_HZ = 44_100

/**
 * Original procedural cyber-mecha sound cues inspired by transforming robotics.
 * Synthesized locally via PCM DSP with zero copyrighted audio assets and zero permissions.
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
    fun play(effect: MechaSoundEffect)
    fun release()
}

class MechaSoundEngine : SoundPlayer {
    @Volatile
    override var isEnabled: Boolean = true

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pcmCache = ConcurrentHashMap<MechaSoundEffect, ShortArray>()
    private val trackLock = Any()
    private var activeTrack: AudioTrack? = null
    private var playJob: Job? = null

    override fun play(effect: MechaSoundEffect) {
        if (!isEnabled) return

        playJob?.cancel()
        playJob = scope.launch {
            val samples = pcmCache.getOrPut(effect) {
                MechaSoundSynthesizer.synthesize(effect)
            }
            if (!isActive || !isEnabled || samples.isEmpty()) return@launch
            playPcmBlocking(samples)
        }
    }

    private suspend fun playPcmBlocking(samples: ShortArray) {
        val byteCount = samples.size * 2
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteCount)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (t: Throwable) {
            Log.w(TAG, "AudioTrack unavailable on this runtime: ${t.message}")
            return
        }

        try {
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return
            }
            val written = track.write(samples, 0, samples.size)
            if (written <= 0) {
                track.release()
                return
            }

            synchronized(trackLock) {
                stopAndReleaseLocked()
                activeTrack = track
            }

            track.play()
            val durationMs = (samples.size * 1000L / SAMPLE_RATE_HZ) + 40L
            delay(durationMs)
        } catch (t: Throwable) {
            Log.w(TAG, "Mecha SFX playback interrupted: ${t.message}")
        } finally {
            synchronized(trackLock) {
                if (activeTrack === track) {
                    stopAndReleaseLocked()
                } else {
                    safeRelease(track)
                }
            }
        }
    }

    override fun release() {
        isEnabled = false
        playJob?.cancel()
        synchronized(trackLock) {
            stopAndReleaseLocked()
        }
        scope.cancel()
        pcmCache.clear()
    }

    private fun stopAndReleaseLocked() {
        activeTrack?.let { safeRelease(it) }
        activeTrack = null
    }

    private fun safeRelease(track: AudioTrack) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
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
 * Pure Kotlin procedural DSP synthesizer generating metallic transforming-robotic waveforms.
 */
object MechaSoundSynthesizer {

    fun synthesize(effect: MechaSoundEffect): ShortArray {
        val raw = when (effect) {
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
        return normalizeToPcm16(raw, targetPeak = 0.72)
    }

    /**
     * Iconic 5-step quantized metallic shifting cadence ("err-chk-chka-krrk-chng")
     * built from FM + ring-modulated formants, metallic gear clicks, servo glide, and latch thump.
     */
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
                // Rapid metallic formant sweep inside each transforming step
                val sweepFactor = if (stepIdx % 2 == 0) {
                    1.0 + 0.34 * stepProgress
                } else {
                    1.0 - 0.28 * stepProgress
                }
                val freq = baseFreq * sweepFactor

                carrierPhase += 2.0 * PI * freq / SAMPLE_RATE_HZ
                modPhase += 2.0 * PI * (freq * 2.71) / SAMPLE_RATE_HZ
                ringPhase += 2.0 * PI * (freq * 1.414) / SAMPLE_RATE_HZ

                val fmTone = sin(carrierPhase + 2.6 * sin(modPhase))
                val ringTone = fmTone * sin(ringPhase)
                val env = (1.0 - exp(-localT * 140.0)) * exp(-localT * 11.0)

                // Sharp metallic gear-tooth transient at the start of every step
                val white = rng.next()
                val hpNoise = white - 0.85 * lastNoise
                lastNoise = white
                val clickEnv = exp(-localT * 95.0)

                sample += (0.58 * ringTone + 0.34 * fmTone) * env + 0.55 * hpNoise * clickEnv
            }

            // Continuous underlying mechanical servo gear whine
            val overallProgress = (t / durationSec).coerceIn(0.0, 1.0)
            val servoFreq = if (expanding) {
                135.0 + 420.0 * overallProgress
            } else {
                490.0 - 380.0 * overallProgress
            }
            servoPhase += 2.0 * PI * servoFreq / SAMPLE_RATE_HZ
            val servoSaw = 2.0 * ((servoPhase / (2.0 * PI)) % 1.0) - 1.0
            val servoEnv = sin(PI * overallProgress) * 0.22
            sample += servoSaw * servoEnv

            // Final pneumatic armor latch thump + metallic ring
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

            // Three crisp optical aperture clicks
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

            // Dual metallic visor snap
            for (snapAt in doubleArrayOf(0.0, 0.075)) {
                if (t >= snapAt) {
                    val st = t - snapAt
                    val metal = sin(2.0 * PI * 420.0 * st) * sin(2.0 * PI * 1120.0 * st)
                    sample += (metal * 0.6 + rng.next() * 0.45) * exp(-st * 75.0)
                }
            }

            // High-tech cyber optical lock sweep
            if (t >= 0.13) {
                val lt = t - 0.13
                val freq = if (lt < 0.14) {
                    460.0 + (780.0 * (lt / 0.14))
                } else {
                    1240.0 - (420.0 * ((lt - 0.14) / 0.21).coerceIn(0.0, 1.0))
                }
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

            // Deep cybernetic bass drop when analysis deploys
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
                    val fundamental = sin(2.0 * PI * freq * nt)
                    val metallic = sin(2.0 * PI * freq * 2.0 * nt) * 0.25 * exp(-nt * 12.0)
                    sample += (fundamental + metallic) * env * 0.34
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

            // Two menacing industrial mecha klaxon bursts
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
            val p = t / durationSec
            val freq = 340.0 + 480.0 * p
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

            // Decelerating mechanical ticks
            for (tickAt in doubleArrayOf(0.04, 0.13, 0.25)) {
                if (t >= tickAt) {
                    val dt = t - tickAt
                    sample += rng.next() * 0.35 * exp(-dt * 120.0)
                }
            }
            out[i] = tanh(sample * 1.2)
        }
        return out
    }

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
