package com.example.sensors

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.example.model.VoiceBreathTelemetry
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "VoiceBreathAnalyzer"
private const val SAMPLE_RATE = 16_000
private const val FRAME_SIZE = 1024 // ~64ms per analysis window
private const val MAX_RECORD_SECONDS = 300
private const val MAX_PCM_BYTES = SAMPLE_RATE * 2 * MAX_RECORD_SECONDS

class VoiceBreathAnalyzer(
    private val onTelemetry: (VoiceBreathTelemetry) -> Unit
) {
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null

    @Volatile
    private var baselinePitchHz: Float = 0f

    @Volatile
    private var isRecordingClip: Boolean = false
    private val clipLock = Any()
    private val dspLock = Any()
    private val pcmBuffer = ByteArrayOutputStream()

    // Rolling trackers for pitch jitter & breath pause cadence (guarded by dspLock)
    private var previousPitchHz = 0f
    private var smoothedJitter = 0f
    private var envelopeWindow = FloatArray(160) // ~10s of envelope energy
    private var envelopeIdx = 0
    private var envelopeFilled = 0
    private var breathCycleTimestamps = ArrayDeque<Long>()
    private var wasInBreathTrough = false

    fun updateBaselinePitch(pitchHz: Float) {
        if (pitchHz in 65f..420f) {
            baselinePitchHz = pitchHz
        }
    }

    fun startRecordingClip() {
        synchronized(clipLock) {
            pcmBuffer.reset()
            isRecordingClip = true
        }
    }

    fun stopAndExtractWavClip(): ByteArray? {
        val rawPcm = synchronized(clipLock) {
            isRecordingClip = false
            val extracted = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            extracted
        }
        if (rawPcm.size < SAMPLE_RATE) {
            return null
        }
        return encodePcmToWav(rawPcm, SAMPLE_RATE, channels = 1, bitsPerSample = 16)
    }

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (captureJob?.isActive == true) return

        captureJob = scope.launch(Dispatchers.Default) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SIZE * 4)

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            } catch (e: Exception) {
                Log.e(TAG, "Unable to initialize AudioRecord", e)
                onTelemetry(VoiceBreathTelemetry(isMicrophoneActive = false))
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize")
                recorder.release()
                onTelemetry(VoiceBreathTelemetry(isMicrophoneActive = false))
                return@launch
            }

            audioRecord = recorder
            val samples = ShortArray(FRAME_SIZE)

            try {
                recorder.startRecording()
                while (isActive) {
                    val readCount = recorder.read(samples, 0, FRAME_SIZE)
                    if (readCount <= 0) continue

                    if (isRecordingClip) {
                        appendPcmSamples(samples, readCount)
                    }

                    val telemetry = synchronized(dspLock) { analyzeFrame(samples, readCount) }
                    onTelemetry(telemetry)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio capture loop error", e)
            } finally {
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                try {
                    recorder.release()
                } catch (_: Exception) {
                }
                if (audioRecord === recorder) {
                    audioRecord = null
                }
            }
        }
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        synchronized(clipLock) {
            isRecordingClip = false
            pcmBuffer.reset()
        }
        synchronized(dspLock) {
            previousPitchHz = 0f
            smoothedJitter = 0f
            envelopeIdx = 0
            envelopeFilled = 0
            breathCycleTimestamps.clear()
            wasInBreathTrough = false
        }
    }

    private fun appendPcmSamples(samples: ShortArray, count: Int) {
        synchronized(clipLock) {
            if (!isRecordingClip) return
            if (pcmBuffer.size() >= MAX_PCM_BYTES) return
            val bytes = ByteArray(count * 2)
            for (i in 0 until count) {
                val v = samples[i].toInt()
                bytes[i * 2] = (v and 0xFF).toByte()
                bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            pcmBuffer.write(bytes)
        }
    }

    private fun analyzeFrame(samples: ShortArray, count: Int): VoiceBreathTelemetry {
        var sumSquares = 0.0
        var zeroCrossings = 0
        var prevSign = samples[0] >= 0

        for (i in 0 until count) {
            val norm = samples[i] / 32768.0
            sumSquares += norm * norm
            val sign = samples[i] >= 0
            if (sign != prevSign) {
                zeroCrossings++
                prevSign = sign
            }
        }

        val rms = sqrt(sumSquares / count).toFloat()
        val energyDb = if (rms > 1e-6f) (20f * log10(rms)).coerceIn(-65f, 0f) else -65f
        val zcr = zeroCrossings.toFloat() / count.toFloat()
        val isVoiceActive = energyDb > -38f

        // Autocorrelation pitch F0 estimation (75Hz .. 400Hz)
        val pitchHz = if (isVoiceActive) estimatePitchAutocorrelation(samples, count) else 0f

        if (pitchHz > 0f && previousPitchHz > 0f) {
            val instantJitter = (abs(pitchHz - previousPitchHz) / previousPitchHz) * 100f
            smoothedJitter = (smoothedJitter * 0.78f) + (instantJitter.coerceAtMost(25f) * 0.22f)
        } else if (!isVoiceActive) {
            smoothedJitter *= 0.94f
        }
        if (pitchHz > 0f) {
            previousPitchHz = pitchHz
        }

        val pitchDeltaPercent = if (pitchHz > 0f && baselinePitchHz > 50f) {
            ((pitchHz - baselinePitchHz) / baselinePitchHz) * 100f
        } else {
            0f
        }

        // Spectral tension proxy from higher zero-crossing ratio + elevated vocal energy
        val spectralTension = if (isVoiceActive) {
            ((zcr * 3.2f) + ((energyDb + 38f) / 60f) * 0.45f).coerceIn(0f, 1f)
        } else {
            0f
        }

        // Low-frequency respiratory envelope & inter-phrase inhalation cadence
        val nowMs = System.currentTimeMillis()
        envelopeWindow[envelopeIdx] = rms
        envelopeIdx = (envelopeIdx + 1) % envelopeWindow.size
        envelopeFilled = (envelopeFilled + 1).coerceAtMost(envelopeWindow.size)

        val breathStats = estimateBreathCadence(rms, nowMs)

        // Downsampled 36-bar waveform for UI oscilloscope
        val barCount = 36
        val step = max(1, count / barCount)
        val bars = List(barCount) { b ->
            var peak = 0f
            val start = b * step
            val end = (start + step).coerceAtMost(count)
            for (i in start until end) {
                val a = abs(samples[i] / 32768f)
                if (a > peak) peak = a
            }
            (peak * 2.8f).coerceIn(0f, 1f)
        }

        val voiceFrameVector = if (isVoiceActive && pitchHz in 65f..420f) {
            VoiceprintEngine.extractFrameVoiceprint(
                samples = samples,
                count = count,
                pitchHz = pitchHz,
                zcr = zcr,
                spectralTension = spectralTension
            )
        } else {
            emptyList()
        }

        return VoiceBreathTelemetry(
            isMicrophoneActive = true,
            isVoiceDetected = isVoiceActive,
            pitchHz = pitchHz,
            pitchDeltaPercent = pitchDeltaPercent,
            vocalJitterPercent = smoothedJitter,
            energyDb = energyDb,
            spectralTension = spectralTension,
            acousticBreathRateBpm = breathStats.first,
            breathIrregularity = breathStats.second,
            waveformSamples = bars,
            voiceFrameVector = voiceFrameVector
        )
    }

    internal fun estimatePitchAutocorrelation(samples: ShortArray, count: Int): Float {
        val minLag = SAMPLE_RATE / 400 // 400 Hz
        val maxLag = (SAMPLE_RATE / 75).coerceAtMost(count / 2) // 75 Hz
        val windowLen = count - maxLag
        if (windowLen <= minLag || maxLag <= minLag + 2) return 0f

        // Remove DC offset so microphone bias cannot skew autocorrelation peaks
        var mean = 0.0
        for (i in 0 until count) {
            mean += samples[i].toDouble()
        }
        mean /= count.toDouble()

        val centered = DoubleArray(count) { i -> samples[i].toDouble() - mean }

        var energy0 = 0.0
        for (i in 0 until windowLen) {
            val v = centered[i]
            energy0 += v * v
        }
        if (energy0 < 1e4) return 0f

        val correlations = DoubleArray(maxLag + 1)
        var maxCorr = 0.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            var energyLag = 0.0
            for (i in 0 until windowLen) {
                val a = centered[i]
                val b = centered[i + lag]
                corr += a * b
                energyLag += b * b
            }
            val denom = sqrt(energy0 * energyLag)
            val normalized = if (denom > 1e-6) corr / denom else 0.0
            correlations[lag] = normalized
            if (normalized > maxCorr) {
                maxCorr = normalized
            }
        }

        if (maxCorr < 0.35) return 0f

        // Select the earliest local peak within 92% of global max to prevent octave-halving (2*T0 lock)
        val peakThreshold = max(0.35, maxCorr * 0.92)
        var bestLag = -1
        for (lag in (minLag + 1) until maxLag) {
            val c = correlations[lag]
            if (c >= peakThreshold && c >= correlations[lag - 1] && c >= correlations[lag + 1]) {
                bestLag = lag
                break
            }
        }
        if (bestLag < 0) {
            for (lag in minLag..maxLag) {
                if (correlations[lag] >= maxCorr - 1e-9) {
                    bestLag = lag
                    break
                }
            }
        }
        if (bestLag <= 0) return 0f

        // Parabolic interpolation around bestLag for sub-sample frequency accuracy
        val refinedLag = if (bestLag in (minLag + 1) until maxLag) {
            val y0 = correlations[bestLag - 1]
            val y1 = correlations[bestLag]
            val y2 = correlations[bestLag + 1]
            val denom = (2.0 * y1 - y0 - y2)
            val shift = if (abs(denom) > 1e-6) ((y2 - y0) / (2.0 * denom)).coerceIn(-0.5, 0.5) else 0.0
            bestLag.toDouble() + shift
        } else {
            bestLag.toDouble()
        }

        return (SAMPLE_RATE.toDouble() / refinedLag).toFloat()
    }

    private fun estimateBreathCadence(currentRms: Float, nowMs: Long): Pair<Float, Float> {
        // Compute local moving mean of RMS envelope to detect soft breath cycles / pauses
        var mean = 0f
        for (i in 0 until envelopeFilled) {
            mean += envelopeWindow[i]
        }
        mean = if (envelopeFilled > 0) mean / envelopeFilled else 0.01f

        val isBreathDip = currentRms < (mean * 0.55f).coerceAtLeast(0.008f)
        if (!wasInBreathTrough && isBreathDip) {
            val last = breathCycleTimestamps.lastOrNull()
            if (last == null || (nowMs - last) >= 1_600L) {
                breathCycleTimestamps.addLast(nowMs)
                while (breathCycleTimestamps.size > 10) {
                    breathCycleTimestamps.removeFirst()
                }
            }
        }
        wasInBreathTrough = isBreathDip

        // Remove stale breath timestamps older than 35 seconds
        while (breathCycleTimestamps.isNotEmpty() && nowMs - breathCycleTimestamps.first() > 35_000L) {
            breathCycleTimestamps.removeFirst()
        }

        if (breathCycleTimestamps.size < 2) {
            return 0f to 0f
        }

        val intervalsSec = mutableListOf<Float>()
        for (i in 1 until breathCycleTimestamps.size) {
            val dt = (breathCycleTimestamps[i] - breathCycleTimestamps[i - 1]) / 1000f
            if (dt in 1.5f..9.0f) {
                intervalsSec.add(dt)
            }
        }
        if (intervalsSec.isEmpty()) return 0f to 0f

        val avgInterval = intervalsSec.average().toFloat()
        val bpm = (60f / avgInterval).coerceIn(7f, 34f)
        val variance = intervalsSec.map { (it - avgInterval) * (it - avgInterval) }.average().toFloat()
        val stdDev = sqrt(variance)
        val irregularity = (stdDev / avgInterval).coerceIn(0f, 1f)
        return bpm to irregularity
    }

    private fun encodePcmToWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = pcmData.size
        val totalDataLen = dataSize + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        return ByteArray(header.size + pcmData.size).also { out ->
            System.arraycopy(header, 0, out, 0, header.size)
            System.arraycopy(pcmData, 0, out, header.size, pcmData.size)
        }
    }
}
