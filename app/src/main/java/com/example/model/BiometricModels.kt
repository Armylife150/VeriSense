package com.example.model

import android.graphics.Bitmap
import android.net.Uri

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, pad: Float = 0f): Boolean {
        return x in (left - pad)..(right + pad) && y in (top - pad)..(bottom + pad)
    }
}

data class TrackedFaceSnapshot(
    val trackingId: Int,
    val bounds: NormalizedRect,
    val isLockedTarget: Boolean = false,
    val isPrimary: Boolean = false,
    val isSpeakingLikely: Boolean = false,
    val lipAperture: Float = 0f,
    val smileProbability: Float = 0f,
    val headYawDeg: Float = 0f
)

enum class ProbeAccentKind {
    CYAN,
    EMERALD,
    AMBER,
    CRIMSON,
    MAGENTA
}

data class AiVisionSpotProbe(
    val normX: Float,
    val normY: Float,
    val regionTitle: String,
    val primaryReading: String,
    val aiInterpretation: String,
    val confidenceLabel: String,
    val accentKind: ProbeAccentKind = ProbeAccentKind.CYAN,
    val tappedOtherFaceTrackingId: Int? = null,
    val tappedOtherFaceLabel: String? = null
)

data class FaceTraceContours(
    val faceOval: List<NormalizedPoint> = emptyList(),
    val leftEyebrow: List<NormalizedPoint> = emptyList(),
    val rightEyebrow: List<NormalizedPoint> = emptyList(),
    val noseBridge: List<NormalizedPoint> = emptyList(),
    val noseBottom: List<NormalizedPoint> = emptyList(),
    val upperLip: List<NormalizedPoint> = emptyList(),
    val lowerLip: List<NormalizedPoint> = emptyList(),
    val upperLipInner: List<NormalizedPoint> = emptyList(),
    val lowerLipInner: List<NormalizedPoint> = emptyList(),
    val leftCheek: List<NormalizedPoint> = emptyList(),
    val rightCheek: List<NormalizedPoint> = emptyList(),
    val browTensionHint: Float = 0f,
    val lipCompressionHint: Float = 0f,
    val lipApertureHint: Float = 0f,
    val visemeState: String = "NEUTRAL"
)

data class EyeTelemetry(
    val faceDetected: Boolean = false,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val faceBox: NormalizedRect? = null,
    val leftEyeBox: NormalizedRect? = null,
    val rightEyeBox: NormalizedRect? = null,
    val leftEyeContour: List<NormalizedPoint> = emptyList(),
    val rightEyeContour: List<NormalizedPoint> = emptyList(),
    val faceTrace: FaceTraceContours = FaceTraceContours(),
    val leftPupilCenter: NormalizedPoint? = null,
    val rightPupilCenter: NormalizedPoint? = null,
    val leftEyeOpenProb: Float = 1f,
    val rightEyeOpenProb: Float = 1f,
    val pupilDilationRatio: Float = 0.34f,
    val pupilBaselineDeltaPercent: Float = 0f,
    val ambientLuma: Float = 128f,
    val gazeOffsetX: Float = 0f,
    val gazeOffsetY: Float = 0f,
    val gazeZone: String = "Center",
    val blinkRatePerMin: Float = 0f,
    val totalBlinksInWindow: Int = 0,
    val saccadeVelocity: Float = 0f,
    val rapidSaccadeCount: Int = 0,
    val activeTrackingId: Int? = null,
    val isTargetLocked: Boolean = false,
    val isTargetOccluded: Boolean = false,
    val detectedFaces: List<TrackedFaceSnapshot> = emptyList(),
    val bystanderSpeakingDetected: Boolean = false,
    val lockedTargetSpeakingLikely: Boolean = false
)

data class FacialMicroTelemetry(
    val browTension: Float = 0f,
    val lipCompression: Float = 0f,
    val lipAperture: Float = 0f,
    val mouthAsymmetry: Float = 0f,
    val lipArticulationRate: Float = 0f,
    val visemeState: String = "NEUTRAL",
    val smileProbability: Float = 0f,
    val headPitchDeg: Float = 0f,
    val headYawDeg: Float = 0f,
    val headRollDeg: Float = 0f,
    val headMicroTremor: Float = 0f,
    val opticalBreathRateBpm: Float = 0f,
    val opticalBreathWave: Float = 0f,
    val activeMicroCues: List<String> = emptyList()
)

enum class VoiceprintStatus {
    IDLE,
    CALIBRATING,
    LOCKED,
    OFF_AXIS_HOLD,
    MISMATCH
}

data class VoiceprintState(
    val status: VoiceprintStatus = VoiceprintStatus.IDLE,
    val calibrationProgressPercent: Int = 0,
    val matchPercent: Int = 0,
    val isLocked: Boolean = false,
    val sampleFrames: Int = 0,
    val templateVector: List<Float> = emptyList(),
    val isOffAxisOverrideActive: Boolean = false
)

data class SubjectBaselineProfile(
    val id: String = "",
    val subjectKey: String = "",
    val subjectName: String = "",
    val restingPupilRatio: Float = 0.34f,
    val restingBlinkRatePerMin: Float = 14f,
    val restingBrowTension: Float = 0.25f,
    val restingLipCompression: Float = 0.25f,
    val restingVoicePitchHz: Float = 145f,
    val restingBreathRateBpm: Float = 14f,
    val voiceprintVector: List<Float> = emptyList(),
    val sampleSeconds: Int = 10,
    val calibratedAtMs: Long = System.currentTimeMillis()
) {
    fun toBaselineProfile(): BaselineProfile {
        return BaselineProfile(
            isCalibrated = true,
            calibratedAtMs = calibratedAtMs,
            restingPupilRatio = restingPupilRatio.takeIf { it.isFinite() && it > 0.05f } ?: 0.34f,
            restingBlinkRatePerMin = restingBlinkRatePerMin.takeIf { it.isFinite() && it >= 2f } ?: 14f,
            restingBrowTension = restingBrowTension.takeIf { it.isFinite() } ?: 0.25f,
            restingLipCompression = restingLipCompression.takeIf { it.isFinite() } ?: 0.25f,
            restingVoicePitchHz = restingVoicePitchHz.takeIf { it.isFinite() && it >= 60f } ?: 145f,
            restingBreathRateBpm = restingBreathRateBpm.takeIf { it.isFinite() && it >= 4f } ?: 14f,
            subjectName = subjectName,
            voiceprintVector = voiceprintVector,
            calibrationDurationSec = sampleSeconds.coerceIn(5, 30)
        )
    }
}

data class QuestionBookmark(
    val id: String,
    val elapsedSec: Int,
    val timestampLabel: String,
    val questionText: String,
    val isAutoPause: Boolean = false,
    val stressAtMark: Int = 0
)

data class ScanMomentSnapshot(
    val elapsedSec: Int,
    val timestampLabel: String,
    val stressIndex: Int,
    val pupilDeltaPercent: Float,
    val gazeZone: String = "Center",
    val blinkRatePerMin: Float = 14f,
    val browTension: Float = 0f,
    val lipCompression: Float = 0f,
    val visemeState: String = "NEUTRAL",
    val pitchHz: Float = 0f,
    val pitchDeltaPercent: Float = 0f,
    val vocalJitterPercent: Float = 0f,
    val breathBpm: Float = 0f,
    val activeCues: List<String> = emptyList(),
    val bookmarkLabel: String = "",
    val voiceprintMatchPercent: Int? = null
)

data class LiveCoachSuggestion(
    val triggerCluster: String,
    val discrepancySummary: String,
    val suggestedQuestion: String,
    val severity: Int = 55,
    val isAiRefined: Boolean = false,
    val triggeredAtMs: Long = System.currentTimeMillis()
)

sealed interface MomentComparisonUiState {
    data object Idle : MomentComparisonUiState
    data class Loading(val timestampLabel: String) : MomentComparisonUiState
    data class Success(
        val timestampLabel: String,
        val headline: String,
        val baselineComparison: String,
        val keyShiftBullets: List<String>
    ) : MomentComparisonUiState
    data class Error(val timestampLabel: String, val message: String) : MomentComparisonUiState
}

/**
 * Upgrade 1: Live regional thermal/stress intensities mapped directly onto facial zones
 * in the Biometric Heatmap Visor Overlay.
 */
data class BiometricHeatmapZones(
    val ocularHeat: Float = 0f,
    val browHeat: Float = 0f,
    val oralHeat: Float = 0f,
    val cranialStabilityHeat: Float = 0f,
    val dominantZone: String = "Balanced"
) {
    companion object {
        fun fromTelemetry(eye: EyeTelemetry, facial: FacialMicroTelemetry): BiometricHeatmapZones {
            if (!eye.faceDetected) return BiometricHeatmapZones()
            val pupilHeat = (kotlin.math.abs(eye.pupilBaselineDeltaPercent) / 14f).coerceIn(0f, 1f)
            val gazeHeat = if (!eye.gazeZone.equals("Center", ignoreCase = true)) 0.45f else 0f
            val saccadeHeat = (eye.rapidSaccadeCount / 4f).coerceIn(0f, 0.55f)
            val ocular = maxOf(pupilHeat, gazeHeat + saccadeHeat * 0.6f).coerceIn(0f, 1f)

            val brow = facial.browTension.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
            val lipPress = facial.lipCompression.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
            val mouthAsym = ((facial.mouthAsymmetry.takeIf { it.isFinite() } ?: 0f) * 3.8f).coerceIn(0f, 1f)
            val oral = maxOf(lipPress, mouthAsym).coerceIn(0f, 1f)

            val cranial = (facial.headMicroTremor.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f)

            val dominant = when {
                maxOf(ocular, brow, oral, cranial) < 0.32f -> "Calm Baseline"
                ocular >= brow && ocular >= oral && ocular >= cranial -> "Ocular / Pupils"
                brow >= ocular && brow >= oral && brow >= cranial -> "Brow AU4"
                oral >= ocular && oral >= brow && oral >= cranial -> "Oral / Lips AU24"
                else -> "Head Tremor"
            }
            return BiometricHeatmapZones(
                ocularHeat = ocular,
                browHeat = brow,
                oralHeat = oral,
                cranialStabilityHeat = cranial,
                dominantZone = dominant
            )
        }
    }
}

/**
 * Upgrade 5: Side-by-Side Cross-Interview Comparison Lab AI delta brief UI state.
 */
sealed interface CrossInterviewComparisonState {
    data object Idle : CrossInterviewComparisonState
    data object Loading : CrossInterviewComparisonState
    data class Success(
        val reportAId: String,
        val reportBId: String,
        val headline: String,
        val consistencyVerdict: String,
        val deltaSummary: String,
        val shiftedSignals: List<String>
    ) : CrossInterviewComparisonState
    data class Error(val message: String) : CrossInterviewComparisonState
}

data class VoiceBreathTelemetry(
    val isMicrophoneActive: Boolean = false,
    val isVoiceDetected: Boolean = false,
    val pitchHz: Float = 0f,
    val pitchDeltaPercent: Float = 0f,
    val vocalJitterPercent: Float = 0f,
    val energyDb: Float = -60f,
    val spectralTension: Float = 0f,
    val acousticBreathRateBpm: Float = 0f,
    val breathIrregularity: Float = 0f,
    val waveformSamples: List<Float> = List(36) { 0f },
    val voiceFrameVector: List<Float> = emptyList()
)

data class BaselineProfile(
    val isCalibrated: Boolean = false,
    val calibratedAtMs: Long = 0L,
    val restingPupilRatio: Float = 0.34f,
    val restingBlinkRatePerMin: Float = 14f,
    val restingBrowTension: Float = 0.25f,
    val restingLipCompression: Float = 0.25f,
    val restingVoicePitchHz: Float = 145f,
    val restingBreathRateBpm: Float = 14f,
    val baselineFaceFrame: Bitmap? = null,
    val subjectName: String = "",
    val voiceprintVector: List<Float> = emptyList(),
    val calibrationDurationSec: Int = 10
)

data class TelemetrySeriesPoint(
    val pupilDeltaNorm: Float,
    val voiceStrainNorm: Float,
    val breathWaveNorm: Float,
    val isBookmarked: Boolean = false
)

data class LiveTelemetryState(
    val eye: EyeTelemetry = EyeTelemetry(),
    val facial: FacialMicroTelemetry = FacialMicroTelemetry(),
    val voice: VoiceBreathTelemetry = VoiceBreathTelemetry(),
    val combinedBreathBpm: Float = 0f,
    val compositeStressIndex: Int = 0,
    val liveObservations: List<String> = emptyList(),
    val probableOutcomeLabel: String = "Awaiting Face Lock",
    val probableTruthPercent: Int = 50,
    val probableLiePercent: Int = 50,
    val bystanderAudioSuppressed: Boolean = false,
    val audioGateReason: String = "",
    val voiceprint: VoiceprintState = VoiceprintState(),
    val series: List<TelemetrySeriesPoint> = List(60) { TelemetrySeriesPoint(0f, 0f, 0f) }
)

data class ScanWindowSummary(
    val question: String,
    val durationSec: Int,
    val baseline: BaselineProfile,
    val avgPupilRatio: Float,
    val peakPupilDeltaPercent: Float,
    val avgBlinkRatePerMin: Float,
    val rapidSaccadeCount: Int,
    val gazeZonesObserved: List<String>,
    val peakBrowTension: Float,
    val peakLipCompression: Float,
    val peakLipAperture: Float = 0f,
    val peakMouthAsymmetry: Float = 0f,
    val avgLipArticulationRate: Float = 0f,
    val visemeSequence: List<String> = emptyList(),
    val microCuesObserved: List<String>,
    val avgHeadMicroTremor: Float,
    val avgBreathRateBpm: Float,
    val peakBreathIrregularity: Float,
    val avgPitchHz: Float,
    val peakPitchDeltaPercent: Float,
    val avgVocalJitterPercent: Float,
    val peakSpectralTension: Float,
    val responseFaceFrame: Bitmap?,
    val closeUpEyeStrip: Bitmap?,
    val lipCropSequence: List<Bitmap> = emptyList(),
    val recordedAudioWav: ByteArray?,
    val questionBookmarks: List<QuestionBookmark> = emptyList(),
    val momentTimeline: List<ScanMomentSnapshot> = emptyList(),
    val latencyEvents: List<com.example.sensors.ResponseLatencyEvent> = emptyList(),
    val playbookSummary: com.example.sensors.PlaybookComparisonSummary? = null,
    val extractedClaims: List<com.example.ai.ExtractedClaim> = emptyList(),
    val claimClashes: List<com.example.ai.ClaimClashAlert> = emptyList(),
    val bleReading: com.example.sensors.BleBiometricReading? = null
)

data class ModalityBreakdown(
    val score: Int,
    val status: String,
    val detail: String
)

data class FactualEstimateItem(
    val signalCategory: String,
    val observedMeasurement: String,
    val factualEstimate: String
)

data class DetailedLogEntry(
    val timestampLabel: String,
    val questionAsked: String,
    val responseGiven: String,
    val aiObservation: String,
    val cueFlag: String = ""
)

enum class EvidenceMediaType(val label: String) {
    NONE("No Media"),
    VIDEO("Video Clip"),
    LIVE_SCAN("Live Capture");

    companion object {
        fun fromWire(raw: String?): EvidenceMediaType {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
        }
    }
}

data class AiCueAnalysisReport(
    val id: String,
    val timestampMs: Long,
    val question: String,
    val subjectResponse: String = "",
    val detailedLog: List<DetailedLogEntry> = emptyList(),
    val mediaFileName: String = "",
    val snapshotFileName: String = "",
    val mediaType: EvidenceMediaType = EvidenceMediaType.NONE,
    val truthLikelihoodPercent: Int,
    val lieLikelihoodPercent: Int,
    val stressDeceptionIndex: Int,
    val verdictBand: String,
    val executiveSummary: String,
    val confidenceNote: String,
    val factualEstimates: List<FactualEstimateItem>,
    val eyeMovement: ModalityBreakdown,
    val pupilDilation: ModalityBreakdown,
    val microExpressions: ModalityBreakdown,
    val breathingAndVoice: ModalityBreakdown,
    val keyCues: List<String>,
    val calibrationUsed: Boolean,
    val followUpQuestions: List<String> = emptyList(),
    val contradictionAlert: String = "",
    val questionBookmarks: List<QuestionBookmark> = emptyList(),
    val momentTimeline: List<ScanMomentSnapshot> = emptyList(),
    val baselinePupilRatio: Float = 0.34f,
    val baselineBlinkRatePerMin: Float = 14f,
    val baselineBrowTension: Float = 0.25f,
    val baselineLipCompression: Float = 0.25f,
    val baselineVoicePitchHz: Float = 145f,
    val baselineBreathRateBpm: Float = 14f,
    val baselineSubjectName: String = "",
    val latencyEvents: List<com.example.sensors.ResponseLatencyEvent> = emptyList(),
    val playbookSummary: com.example.sensors.PlaybookComparisonSummary? = null,
    val extractedClaims: List<com.example.ai.ExtractedClaim> = emptyList(),
    val claimClashes: List<com.example.ai.ClaimClashAlert> = emptyList(),
    val bleReading: com.example.sensors.BleBiometricReading? = null
)

enum class ScanPhase {
    READY,
    CALIBRATING,
    SCANNING,
    ANALYZING
}

sealed interface AiReportUiState {
    data object Idle : AiReportUiState
    data object Loading : AiReportUiState
    data class Streaming(val progressNote: String) : AiReportUiState
    data class Success(val report: AiCueAnalysisReport) : AiReportUiState
    data class Error(val message: String) : AiReportUiState
}

data class VideoImportMetadata(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val thumbnail: Bitmap?,
    val supportsFullVideoUpload: Boolean
)

data class VideoFrameTelemetry(
    val timestampLabel: String,
    val pupilDeltaPercent: Float,
    val gazeZone: String,
    val headYawDeg: Float,
    val browTension: Float,
    val lipCompression: Float,
    val mouthAsymmetry: Float,
    val viseme: String,
    val smileProbability: Float,
    val eyeOpenAvg: Float
)

data class VideoScanPayload(
    val metadata: VideoImportMetadata,
    val questionContext: String,
    val inlineVideoBytes: ByteArray?,
    val extractedAudioWavBytes: ByteArray? = null,
    val sampledKeyframes: List<Bitmap>,
    val binocularEyeCrops: List<Bitmap>,
    val mouthCrops: List<Bitmap> = emptyList(),
    val facesDetectedFrames: Int,
    val totalSampledFrames: Int,
    val baselinePupilRatio: Float,
    val peakPupilDeltaPercent: Float,
    val peakBrowTension: Float,
    val peakLipCompression: Float,
    val peakMouthAsymmetry: Float = 0f,
    val visemeStates: List<String> = emptyList(),
    val gazeZonesObserved: List<String> = emptyList(),
    val blinkClosureFrames: Int = 0,
    val avgHeadMicroTremor: Float = 0f,
    val avgLipArticulationRate: Float = 0f,
    val nonDuchenneSmileFrames: Int = 0,
    val avgVoicePitchHz: Float = 0f,
    val peakPitchDeltaPercent: Float = 0f,
    val avgVocalJitterPercent: Float = 0f,
    val peakSpectralTension: Float = 0f,
    val maxHeadYawDeg: Float,
    val frameTimeline: List<VideoFrameTelemetry> = emptyList(),
    val observedCues: List<String>
)

enum class InvestigationStatus(val label: String) {
    OPEN("Open Case"),
    REVIEWING("Under Review"),
    CLOSED("Closed");

    companion object {
        fun fromWire(raw: String?): InvestigationStatus {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OPEN
        }
    }
}

data class SavedInvestigation(
    val id: String,
    val title: String,
    val subjectName: String = "",
    val notes: String = "",
    val status: InvestigationStatus = InvestigationStatus.OPEN,
    val linkedReportId: String = "",
    val question: String = "",
    val subjectResponse: String = "",
    val detailedLog: List<DetailedLogEntry> = emptyList(),
    val mediaFileName: String = "",
    val snapshotFileName: String = "",
    val mediaType: EvidenceMediaType = EvidenceMediaType.NONE,
    val truthLikelihoodPercent: Int = 50,
    val lieLikelihoodPercent: Int = 50,
    val stressDeceptionIndex: Int = 50,
    val verdictBand: String = "",
    val executiveSummary: String = "",
    val keyCues: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class AiFeedbackRule(
    val id: String,
    val reportId: String = "",
    val originalVerdict: String = "",
    val userCorrection: String,
    val learnedLesson: String,
    val aiAcknowledgement: String = "",
    val category: String = "General",
    val createdAtMs: Long = System.currentTimeMillis()
)
