package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.model.AiCueAnalysisReport
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val VOICE_TAG = "JarvisVoiceBriefing"
private const val SPIKE_COOLDOWN_MS = 12_000L

interface VoiceBriefingSpeaker {
    var isEnabled: Boolean
    fun speak(text: String, urgent: Boolean = false, force: Boolean = false)
    fun announceTargetLock(subjectName: String, roleOrTitle: String = "")
    fun announceDeceptionSpike(liePercent: Int, primaryCue: String)
    fun announceVerdictBriefing(report: AiCueAnalysisReport, subjectName: String? = null, force: Boolean = false)
    fun previewBriefing()
    fun stop()
    fun release()
}

/**
 * On-device J.A.R.V.I.S. spoken voice briefing engine powered by Android TextToSpeech.
 * Uses zero network calls and zero extra permissions, tuned for crisp, calm HUD delivery.
 */
class JarvisVoiceBriefingEngine(
    context: Context
) : VoiceBriefingSpeaker {

    @Volatile
    override var isEnabled: Boolean = true

    private val appContext = context.applicationContext
    private val isReady = AtomicBoolean(false)
    private val isReleased = AtomicBoolean(false)
    private val lastSpikeSpokenAtMs = AtomicLong(0L)
    private val lock = Any()
    private var tts: TextToSpeech? = null
    private var pendingUtterance: String? = null
    private var pendingUtteranceForced: Boolean = false

    init {
        try {
            tts = TextToSpeech(appContext) { status ->
                if (isReleased.get()) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    synchronized(lock) {
                        configureJarvisVoiceLocked(tts)
                        isReady.set(true)
                        val queued = pendingUtterance
                        val forced = pendingUtteranceForced
                        pendingUtterance = null
                        pendingUtteranceForced = false
                        if (!queued.isNullOrBlank() && (isEnabled || forced)) {
                            speakLocked(queued, urgent = true)
                        }
                    }
                } else {
                    Log.w(VOICE_TAG, "TTS initialization returned status=$status")
                }
            }
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "TTS unavailable in current environment", e)
        }
    }

    private fun configureJarvisVoiceLocked(engine: TextToSpeech?) {
        if (engine == null) return
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            // Prefer calm British English ("J.A.R.V.I.S." feel), gracefully falling back to US English
            val ukResult = engine.setLanguage(Locale.UK)
            if (ukResult == TextToSpeech.LANG_MISSING_DATA || ukResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
            val preferredVoice = engine.voices
                ?.filter { !it.isNetworkConnectionRequired }
                ?.firstOrNull { voice ->
                    val lang = voice.locale.toLanguageTag().lowercase(Locale.US)
                    val name = voice.name.lowercase(Locale.US)
                    lang.startsWith("en-gb") && ("male" in name || "rjs" in name || "gbd" in name || "gbb" in name)
                }
                ?: engine.voices
                    ?.filter { !it.isNetworkConnectionRequired }
                    ?.firstOrNull { it.locale.toLanguageTag().lowercase(Locale.US).startsWith("en-gb") }
            if (preferredVoice != null) {
                engine.voice = preferredVoice
            }
            engine.setPitch(0.92f)
            engine.setSpeechRate(1.03f)
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "Could not apply custom voice tuning", e)
        }
    }

    override fun speak(text: String, urgent: Boolean, force: Boolean) {
        if ((!isEnabled && !force) || isReleased.get()) return
        val cleaned = sanitizeForSpeech(text)
        if (cleaned.isBlank()) return
        synchronized(lock) {
            if (!isReady.get()) {
                pendingUtterance = cleaned
                pendingUtteranceForced = force
                return
            }
            speakLocked(cleaned, urgent)
        }
    }

    private fun speakLocked(cleanedText: String, urgent: Boolean) {
        val engine = tts ?: return
        try {
            val mode = if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(cleanedText, mode, null, "jarvis_${UUID.randomUUID()}")
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "TTS speak failed", e)
        }
    }

    override fun announceTargetLock(subjectName: String, roleOrTitle: String) {
        val line = buildTargetLockBriefing(subjectName, roleOrTitle)
        if (line.isNotBlank()) speak(line, urgent = true, force = false)
    }

    override fun announceDeceptionSpike(liePercent: Int, primaryCue: String) {
        if (!isEnabled || liePercent < 62) return
        val now = System.currentTimeMillis()
        val prev = lastSpikeSpokenAtMs.get()
        if (now - prev < SPIKE_COOLDOWN_MS) return
        if (!lastSpikeSpokenAtMs.compareAndSet(prev, now)) return
        speak(buildDeceptionSpikeBriefing(liePercent, primaryCue), urgent = false, force = false)
    }

    override fun announceVerdictBriefing(report: AiCueAnalysisReport, subjectName: String?, force: Boolean) {
        speak(buildVerdictBriefing(report, subjectName), urgent = true, force = force)
    }

    override fun previewBriefing() {
        speak(
            "Jarvis biometric briefing online. All ocular, micro-expression, and vocal deception channels are operating at full capacity.",
            urgent = true,
            force = true
        )
    }

    override fun stop() {
        synchronized(lock) {
            pendingUtterance = null
            pendingUtteranceForced = false
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
        }
    }

    override fun release() {
        isReleased.set(true)
        isEnabled = false
        synchronized(lock) {
            pendingUtterance = null
            pendingUtteranceForced = false
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
        }
    }

    companion object {
        fun sanitizeForSpeech(raw: String): String {
            return raw
                .replace("[Lip-Read]", "Lip read:")
                .replace(Regex("<[^>]*>"), " ")
                .replace("//", ", ")
                .replace("•", ", ")
                .replace(Regex("[<>`*_#|]"), " ")
                .replace(Regex("\\s+"), " ")
                .replace(Regex("\\s+([,.!?;:])"), "$1")
                .trim()
                .take(480)
        }

        fun buildTargetLockBriefing(subjectName: String, roleOrTitle: String = ""): String {
            val cleanName = sanitizeForSpeech(subjectName)
            if (cleanName.isBlank()) return ""
            val cleanRole = sanitizeForSpeech(roleOrTitle)
            return if (cleanRole.isNotBlank()) {
                "Target lock confirmed: $cleanName, $cleanRole. Name plate pinned to live feeds."
            } else {
                "Target lock confirmed: $cleanName. Name plate pinned to live feeds."
            }
        }

        fun buildDeceptionSpikeBriefing(liePercent: Int, primaryCue: String): String {
            val clamped = liePercent.coerceIn(0, 100)
            val cue = sanitizeForSpeech(primaryCue)
            return if (cue.isNotBlank()) {
                "Alert. Deception indicator spike at $clamped percent. $cue detected."
            } else {
                "Alert. Elevated deception indicators at $clamped percent."
            }
        }

        fun buildVerdictBriefing(report: AiCueAnalysisReport, subjectName: String? = null): String {
            val cleanSubject = sanitizeForSpeech(subjectName.orEmpty())
            val subjectPrefix = if (cleanSubject.isNotBlank()) "Subject $cleanSubject. " else ""
            val contradictionBit = if (report.contradictionAlert.isNotBlank()) {
                " Contradiction warning: ${sanitizeForSpeech(report.contradictionAlert)}."
            } else {
                ""
            }
            val summarySentence = sanitizeForSpeech(report.executiveSummary)
                .substringBefore(". ")
                .trim()
                .trimEnd('.')
            return buildString {
                append("Analysis complete. ")
                append(subjectPrefix)
                append("Verdict: ${sanitizeForSpeech(report.verdictBand)}. ")
                append("Estimated truth ${report.truthLikelihoodPercent} percent, lie ${report.lieLikelihoodPercent} percent. ")
                if (summarySentence.isNotBlank()) {
                    append("$summarySentence.")
                }
                append(contradictionBit)
            }.take(480)
        }
    }
}
