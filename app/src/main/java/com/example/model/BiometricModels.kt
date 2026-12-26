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
}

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
    val rapidSaccadeCount: Int = 0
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
    val waveformSamples: List<Float> = List(36) { 0f }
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
    val baselineFaceFrame: Bitmap? = null
)

data class TelemetrySeriesPoint(
    val pupilDeltaNorm: Float,
    val voiceStrainNorm: Float,
    val breathWaveNorm: Float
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
    val recordedAudioWav: ByteArray?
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
    val contradictionAlert: String = ""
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
