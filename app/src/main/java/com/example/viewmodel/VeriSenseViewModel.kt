package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ClaimContradictionRadar
import com.example.ai.ClaimRadarState
import com.example.ai.FollowUpQuestionGenerator
import com.example.ai.LocalAiConfig
import com.example.ai.LocalAiConnectionResult
import com.example.ai.LocalAiCoPilot
import com.example.ai.LocalAiSecondOpinion
import com.example.ai.PersonLookupRepository
import com.example.ai.TacticalFollowUp
import com.example.ai.VeriSenseAiRepository
import com.example.audio.MechaSoundEffect
import com.example.audio.MechaSoundEngine
import com.example.audio.SoundPlayer
import com.example.audio.VoiceBriefingSpeaker
import com.example.firebase.AiMemoryRepository
import com.example.firebase.FaceDatabaseRepository
import com.example.firebase.InvestigationRepository
import com.example.firebase.ScanReportRepository
import com.example.firebase.SubjectBaselineRepository
import com.example.model.ActiveIdentifiedSubject
import com.example.model.AiCueAnalysisReport
import com.example.model.AiFeedbackRule
import com.example.model.AiReportUiState
import com.example.model.AiVisionSpotProbe
import com.example.model.BaselineProfile
import com.example.model.BiometricHeatmapZones
import com.example.model.CrossInterviewComparisonState
import com.example.model.EnrolledFaceProfile
import com.example.model.EvidenceMediaType
import com.example.model.EyeTelemetry
import com.example.model.FaceSearchResult
import com.example.model.FaceSearchUiState
import com.example.model.FacialMicroTelemetry
import com.example.model.InvestigationStatus
import com.example.model.LiveCoachSuggestion
import com.example.model.LiveTelemetryState
import com.example.model.MomentComparisonUiState
import com.example.model.PersonLookupCandidate
import com.example.model.PersonLookupUiState
import com.example.model.QuestionBookmark
import com.example.model.SavedInvestigation
import com.example.model.ScanMomentSnapshot
import com.example.model.ScanPhase
import com.example.model.ScanWindowSummary
import com.example.model.SubjectBaselineProfile
import com.example.model.TelemetrySeriesPoint
import com.example.model.VideoImportMetadata
import com.example.model.VideoScanPayload
import com.example.model.VoiceBreathTelemetry
import com.example.model.VoiceprintState
import com.example.model.VoiceprintStatus
import java.util.Locale
import java.util.UUID
import com.example.sensors.BleBiometricSensorManager
import com.example.sensors.BleSensorUiState
import com.example.sensors.EvidenceMediaStore
import com.example.sensors.FACE_EMBEDDING_DIM
import com.example.sensors.FACE_EMBEDDING_VERSION
import com.example.sensors.FACE_LIVE_AUTO_LOCK_THRESHOLD
import com.example.sensors.FacialOcularAnalyzer
import com.example.sensors.FacialRecognitionEngine
import com.example.sensors.InterviewPlaybook
import com.example.sensors.InterviewPlaybookEngine
import com.example.sensors.PlaybookRunnerState
import com.example.sensors.PlaybookStepResult
import com.example.sensors.ResponseLatencyChronometer
import com.example.sensors.ResponseLatencyState
import com.example.sensors.ScreenCaptureStateHolder
import com.example.sensors.SubjectDossierProfile
import com.example.sensors.SubjectDossierStore
import com.example.sensors.VOICEPRINT_DIM
import com.example.sensors.VideoFileAnalyzer
import com.example.sensors.VisionFrameOutput
import com.example.sensors.VoiceBreathAnalyzer
import com.example.sensors.VoiceprintLockTracker
import com.example.ui.components.AiVisionSpotInspector
import com.example.ui.theme.ActiveVeriSenseTheme
import com.example.ui.theme.AppThemeStyle
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "VeriSenseViewModel"
private const val CALIBRATION_DURATION_SEC = 10
const val MIN_SCAN_DURATION_SEC = 30
const val MAX_SCAN_DURATION_SEC = 300
private const val MAX_QUESTION_LENGTH = 300
private const val AUTO_PAUSE_SILENCE_MS = 2_200L
private const val AUTO_BOOKMARK_MIN_GAP_MS = 6_000L

enum class AppTab {
    SCANNER,
    VIDEO_IMPORT,
    LOOKUP,
    REPORT,
    INVESTIGATIONS
}

data class VeriSenseUiState(
    val activeTab: AppTab = AppTab.SCANNER,
    val useFrontCamera: Boolean = false,
    val scanPhase: ScanPhase = ScanPhase.READY,
    val phaseSeconds: Int = 0,
    val liveScanDurationSec: Int = MIN_SCAN_DURATION_SEC,
    val questionText: String = "",
    val baseline: BaselineProfile = BaselineProfile(),
    val telemetry: LiveTelemetryState = LiveTelemetryState(),
    val aiReportState: AiReportUiState = AiReportUiState.Idle,
    val sessionReports: List<AiCueAnalysisReport> = emptyList(),
    val selectedReportId: String? = null,
    val savedInvestigations: List<SavedInvestigation> = emptyList(),
    val investigationStatusMessage: String? = null,
    val showEyeReticle: Boolean = true,
    val showLiveFaceLabels: Boolean = true,
    val isFullScreenScanner: Boolean = false,
    val importedVideo: VideoImportMetadata? = null,
    val videoQuestionContext: String = "",
    val isLoadingVideoMeta: Boolean = false,
    val cloudSyncError: String? = null,
    val soundEnabled: Boolean = true,
    val themeStyle: AppThemeStyle = AppThemeStyle.JARVIS_HUD,
    val localAiConfig: LocalAiConfig = LocalAiConfig(),
    val isTestingLocalAi: Boolean = false,
    val localAiTestResult: LocalAiConnectionResult? = null,
    val lastLocalCoPilotOpinion: LocalAiSecondOpinion? = null,
    val learnedAiRules: List<AiFeedbackRule> = emptyList(),
    val isCoachingAi: Boolean = false,
    val lastAiCoachReply: String? = null,
    val aiCoachError: String? = null,
    val personLookupQuery: String = "",
    val personLookupPlatform: String = "All Platforms",
    val personLookupFrame: Bitmap? = null,
    val personLookupState: PersonLookupUiState = PersonLookupUiState.Idle,
    val activeIdentifiedSubject: ActiveIdentifiedSubject? = null,
    val voiceBriefingsEnabled: Boolean = true,
    val activeSubjectDossier: SubjectDossierProfile? = null,
    val allSubjectDossiers: List<SubjectDossierProfile> = emptyList(),
    val liveFollowUps: List<TacticalFollowUp> = emptyList(),
    val enrolledFaceProfiles: List<EnrolledFaceProfile> = emptyList(),
    val faceSearchState: FaceSearchUiState = FaceSearchUiState.Idle,
    val faceDbStatusMessage: String? = null,
    val isEnrollingFace: Boolean = false,
    val liveFaceAutoMatchEnabled: Boolean = true,
    val activeSpotProbe: AiVisionSpotProbe? = null,
    val targetLockEnabled: Boolean = false,
    val lockedTargetTrackingId: Int? = null,
    val savedSubjectBaselines: List<SubjectBaselineProfile> = emptyList(),
    val baselineStatusMessage: String? = null,
    val liveQuestionBookmarks: List<QuestionBookmark> = emptyList(),
    val autoBookmarkPausesEnabled: Boolean = true,
    val liveCoachSuggestion: LiveCoachSuggestion? = null,
    val isSharpeningCoach: Boolean = false,
    val momentComparisonState: MomentComparisonUiState = MomentComparisonUiState.Idle,
    val showBiometricHeatmap: Boolean = false,
    val heatmapZones: BiometricHeatmapZones = BiometricHeatmapZones(),
    val latencyState: ResponseLatencyState = ResponseLatencyState(),
    val playbookRunnerState: PlaybookRunnerState = PlaybookRunnerState(),
    val claimRadarState: ClaimRadarState = ClaimRadarState(),
    val crossInterviewComparisonState: CrossInterviewComparisonState = CrossInterviewComparisonState.Idle,
    val bleSensorState: BleSensorUiState = BleSensorUiState()
)

private object NoOpVoiceBriefingSpeaker : VoiceBriefingSpeaker {
    override var isEnabled: Boolean = false
    override fun speak(text: String, urgent: Boolean, force: Boolean) = Unit
    override fun announceTargetLock(subjectName: String, roleOrTitle: String) = Unit
    override fun announceDeceptionSpike(liePercent: Int, primaryCue: String) = Unit
    override fun announceVerdictBriefing(report: AiCueAnalysisReport, subjectName: String?, force: Boolean) = Unit
    override fun previewBriefing() = Unit
    override fun stop() = Unit
    override fun release() = Unit
}

class VeriSenseViewModel(
    private val aiRepository: VeriSenseAiRepository = VeriSenseAiRepository(),
    private val personLookupRepository: PersonLookupRepository = PersonLookupRepository(),
    private val localAiCoPilot: LocalAiCoPilot = LocalAiCoPilot(),
    private val videoFileAnalyzer: VideoFileAnalyzer = VideoFileAnalyzer(),
    private val reportRepository: ScanReportRepository? = null,
    private val investigationRepository: InvestigationRepository? = null,
    private val aiMemoryRepository: AiMemoryRepository? = null,
    private val faceDatabaseRepository: FaceDatabaseRepository? = null,
    private val subjectBaselineRepository: SubjectBaselineRepository? = null,
    private val facialRecognitionEngine: FacialRecognitionEngine = FacialRecognitionEngine(),
    private val evidenceMediaStore: EvidenceMediaStore? = null,
    private val soundPlayer: SoundPlayer = MechaSoundEngine(),
    private val voiceBriefingSpeaker: VoiceBriefingSpeaker = NoOpVoiceBriefingSpeaker,
    private val subjectDossierStore: SubjectDossierStore? = null,
    initialScanDurationSec: Int = MIN_SCAN_DURATION_SEC,
    private val onSaveScanDuration: ((Int) -> Unit)? = null,
    initialLearnedRules: List<AiFeedbackRule> = emptyList(),
    private val onSaveLearnedRules: ((List<AiFeedbackRule>) -> Unit)? = null,
    initialThemeStyle: AppThemeStyle = AppThemeStyle.JARVIS_HUD,
    private val onSaveThemeStyle: ((AppThemeStyle) -> Unit)? = null,
    initialLocalAiConfig: LocalAiConfig = LocalAiConfig(),
    private val onSaveLocalAiConfig: ((LocalAiConfig) -> Unit)? = null,
    initialShowLiveFaceLabels: Boolean = true,
    private val onSaveShowLiveFaceLabels: ((Boolean) -> Unit)? = null,
    initialSoundEnabled: Boolean = true,
    private val onSaveSoundEnabled: ((Boolean) -> Unit)? = null,
    initialVoiceBriefingsEnabled: Boolean = true,
    private val onSaveVoiceBriefingsEnabled: ((Boolean) -> Unit)? = null,
    initialFaceProfiles: List<EnrolledFaceProfile> = emptyList(),
    private val onSaveFaceProfiles: ((List<EnrolledFaceProfile>) -> Unit)? = null,
    initialLiveFaceAutoMatch: Boolean = true,
    private val onSaveLiveFaceAutoMatch: ((Boolean) -> Unit)? = null,
    private val bleSensorManager: BleBiometricSensorManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VeriSenseUiState(
            liveScanDurationSec = initialScanDurationSec.coerceIn(
                MIN_SCAN_DURATION_SEC,
                MAX_SCAN_DURATION_SEC
            ),
            soundEnabled = initialSoundEnabled,
            voiceBriefingsEnabled = initialVoiceBriefingsEnabled,
            showLiveFaceLabels = initialShowLiveFaceLabels,
            themeStyle = initialThemeStyle,
            localAiConfig = initialLocalAiConfig,
            learnedAiRules = initialLearnedRules.take(25),
            allSubjectDossiers = subjectDossierStore?.getAllDossiers().orEmpty(),
            enrolledFaceProfiles = initialFaceProfiles.take(50),
            liveFaceAutoMatchEnabled = initialLiveFaceAutoMatch,
            liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                currentQuestion = "",
                telemetry = LiveTelemetryState()
            )
        )
    )
    val uiState: StateFlow<VeriSenseUiState> = _uiState.asStateFlow()

    val voiceAnalyzer = VoiceBreathAnalyzer(onTelemetry = ::onVoiceTelemetry)
    val facialAnalyzer = FacialOcularAnalyzer(
        isMirrored = false,
        onFrameAnalyzed = ::onVisionOutput
    )

    private var phaseJob: Job? = null
    private var analysisJob: Job? = null
    private var lookupJob: Job? = null
    private var faceSearchJob: Job? = null
    private var coachSharpenJob: Job? = null
    private var momentCompareJob: Job? = null
    private var claimRadarAiJob: Job? = null
    private var crossCompareJob: Job? = null
    private var lastSeriesPushMs = 0L
    private var lastFollowUpRefreshMs = 0L
    private var lastCoachEvalMs = 0L
    private var coachDismissedUntilMs = 0L
    private var lastLiveAutoMatchMs = 0L
    private var lastAutoMatchedProfileId: String? = null
    private var lastSpeechActiveMs = 0L
    private var hadSpeechBeforePause = false
    private var lastAutoBookmarkMs = 0L
    @Volatile private var pendingBookmarkPin = false
    @Volatile private var latestLiveFaceBitmap: Bitmap? = null
    internal val voiceprintTracker = VoiceprintLockTracker()
    internal val latencyChronometer = ResponseLatencyChronometer()
    private val playbookStepStressSamples = mutableListOf<Int>()

    init {
        ActiveVeriSenseTheme.style = initialThemeStyle
        soundPlayer.isEnabled = initialSoundEnabled
        soundPlayer.setTheme(initialThemeStyle)
        voiceBriefingSpeaker.isEnabled = initialVoiceBriefingsEnabled
        facialAnalyzer.enableLiveFaceRecognition =
            initialLiveFaceAutoMatch && initialFaceProfiles.isNotEmpty()
        facialAnalyzer.requestImmediateFaceMatch()
        if (reportRepository != null) {
            viewModelScope.launch {
                try {
                    reportRepository.observeReports().collect { cloudReports ->
                        _uiState.update { state ->
                            val currentSelected = state.selectedReportId
                            val resolvedSelected = when {
                                currentSelected != null && cloudReports.any { it.id == currentSelected } -> currentSelected
                                cloudReports.isNotEmpty() -> cloudReports.first().id
                                else -> null
                            }
                            val updatedReportState = when (val cur = state.aiReportState) {
                                is AiReportUiState.Loading, is AiReportUiState.Streaming, is AiReportUiState.Error -> cur
                                is AiReportUiState.Idle, is AiReportUiState.Success -> {
                                    val target = cloudReports.firstOrNull { it.id == resolvedSelected }
                                    if (target != null) AiReportUiState.Success(target) else AiReportUiState.Idle
                                }
                            }
                            state.copy(
                                sessionReports = cloudReports,
                                selectedReportId = resolvedSelected,
                                aiReportState = updatedReportState,
                                cloudSyncError = null
                            )
                        }
                    }
                } catch (e: Throwable) {
                    val firestoreError = generateSequence(e) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && e is CancellationException) throw e
                    val msg = firestoreError?.localizedMessage
                        ?: e.localizedMessage
                        ?: "Unable to sync scan reports with cloud storage."
                    Log.e(TAG, "Cloud report observation failed", e)
                    _uiState.update { it.copy(cloudSyncError = msg) }
                }
            }
        }
        if (investigationRepository != null) {
            viewModelScope.launch {
                try {
                    investigationRepository.observeInvestigations().collect { cloudCases ->
                        _uiState.update { state ->
                            state.copy(
                                savedInvestigations = cloudCases,
                                cloudSyncError = null
                            )
                        }
                    }
                } catch (e: Throwable) {
                    val firestoreError = generateSequence(e) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && e is CancellationException) throw e
                    val msg = firestoreError?.localizedMessage
                        ?: e.localizedMessage
                        ?: "Unable to sync saved investigations with cloud storage."
                    Log.e(TAG, "Cloud investigation observation failed", e)
                    _uiState.update { it.copy(cloudSyncError = msg) }
                }
            }
        }
        if (aiMemoryRepository != null) {
            viewModelScope.launch {
                try {
                    aiMemoryRepository.observeRules().collect { cloudRules ->
                        _uiState.update { state ->
                            state.copy(
                                learnedAiRules = cloudRules,
                                cloudSyncError = null
                            )
                        }
                        onSaveLearnedRules?.invoke(cloudRules)
                    }
                } catch (e: Throwable) {
                    val firestoreError = generateSequence(e) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && e is CancellationException) throw e
                    Log.e(TAG, "Cloud AI memory observation failed", e)
                }
            }
        }
        if (faceDatabaseRepository != null) {
            viewModelScope.launch {
                try {
                    faceDatabaseRepository.observeProfiles().collect { cloudProfiles ->
                        _uiState.update { state ->
                            state.copy(
                                enrolledFaceProfiles = cloudProfiles,
                                cloudSyncError = null
                            )
                        }
                        facialAnalyzer.enableLiveFaceRecognition =
                            _uiState.value.liveFaceAutoMatchEnabled && cloudProfiles.isNotEmpty()
                        onSaveFaceProfiles?.invoke(cloudProfiles)
                    }
                } catch (e: Throwable) {
                    val firestoreError = generateSequence(e) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && e is CancellationException) throw e
                    Log.e(TAG, "Cloud face database observation failed", e)
                }
            }
        }
        if (subjectBaselineRepository != null) {
            viewModelScope.launch {
                try {
                    subjectBaselineRepository.observeBaselines().collect { cloudBaselines ->
                        _uiState.update { state ->
                            state.copy(
                                savedSubjectBaselines = cloudBaselines,
                                cloudSyncError = null
                            )
                        }
                    }
                } catch (e: Throwable) {
                    val firestoreError = generateSequence(e) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && e is CancellationException) throw e
                    Log.e(TAG, "Cloud subject baseline observation failed", e)
                }
            }
        }
        viewModelScope.launch {
            ScreenCaptureStateHolder.completedPayload.collect { payload ->
                if (payload != null) {
                    val consumed = ScreenCaptureStateHolder.consumeCompletedPayload()
                    if (consumed != null) {
                        analyzeScreenCapturePayload(consumed)
                    }
                }
            }
        }
        viewModelScope.launch {
            ScreenCaptureStateHolder.identifiedSubject.collect { subject ->
                if (subject != null && _uiState.value.activeIdentifiedSubject != subject) {
                    val dossier = subjectDossierStore?.getDossierForName(subject.fullName)
                    _uiState.update { cur ->
                        cur.copy(
                            activeIdentifiedSubject = subject,
                            activeSubjectDossier = dossier ?: cur.activeSubjectDossier,
                            liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                                currentQuestion = cur.questionText,
                                telemetry = cur.telemetry,
                                identifiedSubject = subject,
                                dossier = dossier ?: cur.activeSubjectDossier
                            )
                        )
                    }
                }
            }
        }
        if (bleSensorManager != null) {
            viewModelScope.launch {
                bleSensorManager.state.collect { bleState ->
                    _uiState.update { it.copy(bleSensorState = bleState) }
                }
            }
        }
    }

    // Accumulators for calibration and active scan windows (guarded by accumulatorLock)
    private val accumulatorLock = Any()
    private val calPupilRatios = mutableListOf<Float>()
    private val calBlinkRates = mutableListOf<Float>()
    private val calBrowTensions = mutableListOf<Float>()
    private val calLipCompressions = mutableListOf<Float>()
    private val calVoicePitches = mutableListOf<Float>()
    private val calBreathRates = mutableListOf<Float>()
    @Volatile private var capturedBaselineFace: Bitmap? = null

    private val scanPupilRatios = mutableListOf<Float>()
    private var scanPeakPupilDelta = 0f
    private val scanBlinkRates = mutableListOf<Float>()
    private val scanGazeZones = linkedSetOf<String>()
    private var scanPeakBrow = 0f
    private var scanPeakLip = 0f
    private var scanPeakLipAperture = 0f
    private var scanPeakMouthAsymmetry = 0f
    private val scanLipArticulationRates = mutableListOf<Float>()
    private val scanVisemeSequence = mutableListOf<String>()
    private val scanMicroCues = linkedSetOf<String>()
    private val scanHeadTremors = mutableListOf<Float>()
    private val scanBreathRates = mutableListOf<Float>()
    private var scanPeakBreathIrreg = 0f
    private val scanVoicePitches = mutableListOf<Float>()
    private var scanPeakPitchDelta = 0f
    private val scanVocalJitters = mutableListOf<Float>()
    private var scanPeakSpectralTension = 0f
    @Volatile private var capturedResponseFace: Bitmap? = null
    @Volatile private var capturedEyeStrip: Bitmap? = null
    private val capturedLipCrops = mutableListOf<Bitmap>()
    private val scanMomentTimeline = mutableListOf<ScanMomentSnapshot>()
    @Volatile private var smoothedLiveStress: Float = -1f

    fun toggleSoundEffects() {
        val nextEnabled = !_uiState.value.soundEnabled
        soundPlayer.isEnabled = nextEnabled
        _uiState.update { it.copy(soundEnabled = nextEnabled) }
        onSaveSoundEnabled?.invoke(nextEnabled)
        if (nextEnabled) {
            soundPlayer.play(MechaSoundEffect.TRANSFORM_EXPAND)
        }
    }

    fun toggleVoiceBriefings() {
        val nextEnabled = !_uiState.value.voiceBriefingsEnabled
        voiceBriefingSpeaker.isEnabled = nextEnabled
        _uiState.update { it.copy(voiceBriefingsEnabled = nextEnabled) }
        onSaveVoiceBriefingsEnabled?.invoke(nextEnabled)
        if (nextEnabled) {
            soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
            voiceBriefingSpeaker.previewBriefing()
        } else {
            voiceBriefingSpeaker.stop()
            soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        }
    }

    fun previewVoiceBriefing() {
        voiceBriefingSpeaker.previewBriefing()
    }

    fun speakReportBriefing(report: AiCueAnalysisReport) {
        voiceBriefingSpeaker.announceVerdictBriefing(
            report = report,
            subjectName = _uiState.value.activeIdentifiedSubject?.fullName,
            force = true
        )
    }

    fun applyFollowUpQuestion(question: String, navigateToScanner: Boolean = false) {
        val trimmed = question.trim().take(MAX_QUESTION_LENGTH)
        if (trimmed.isBlank()) return
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { state ->
            state.copy(
                questionText = trimmed,
                activeTab = if (navigateToScanner) AppTab.SCANNER else state.activeTab,
                liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                    currentQuestion = trimmed,
                    telemetry = state.telemetry,
                    identifiedSubject = state.activeIdentifiedSubject,
                    dossier = state.activeSubjectDossier
                )
            )
        }
    }

    fun updateLiveScanDuration(seconds: Int) {
        if (_uiState.value.scanPhase == ScanPhase.SCANNING) return
        val clamped = seconds.coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
        if (clamped != _uiState.value.liveScanDurationSec) {
            soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        }
        _uiState.update { it.copy(liveScanDurationSec = clamped) }
        onSaveScanDuration?.invoke(clamped)
    }

    fun selectTheme(style: AppThemeStyle) {
        ActiveVeriSenseTheme.style = style
        soundPlayer.setTheme(style)
        _uiState.update { it.copy(themeStyle = style) }
        onSaveThemeStyle?.invoke(style)
        soundPlayer.play(MechaSoundEffect.TRANSFORM_EXPAND)
    }

    fun previewThemeSound() {
        playSoundboardEffect(MechaSoundEffect.ANALYZE_DEPLOY)
    }

    fun playSoundboardEffect(effect: MechaSoundEffect) {
        if (!_uiState.value.soundEnabled) {
            soundPlayer.isEnabled = true
            _uiState.update { it.copy(soundEnabled = true) }
            onSaveSoundEnabled?.invoke(true)
        }
        soundPlayer.play(effect)
    }

    fun updatePersonLookupQuery(query: String) {
        _uiState.update { it.copy(personLookupQuery = query.take(500)) }
    }

    fun selectPersonLookupPlatform(platform: String) {
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(personLookupPlatform = platform) }
    }

    fun attachPersonLookupFrame(bitmap: Bitmap) {
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        _uiState.update { it.copy(personLookupFrame = bitmap) }
    }

    fun clearPersonLookupFrame() {
        _uiState.update { it.copy(personLookupFrame = null) }
    }

    fun prefillPersonLookupFromReport(
        report: AiCueAnalysisReport?,
        navigateToLookup: Boolean = false
    ) {
        val target = report ?: _uiState.value.sessionReports.firstOrNull()
        val clues = buildList {
            target?.question?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            target?.subjectResponse?.trim()?.takeIf { it.isNotBlank() }?.let { add(it.take(220)) }
        }.joinToString(" — ").take(480)

        val snapshotFileName = target?.snapshotFileName?.trim().orEmpty()
        val fallbackFrame = capturedResponseFace ?: capturedBaselineFace

        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { state ->
            state.copy(
                personLookupQuery = clues.ifBlank { state.personLookupQuery },
                personLookupFrame = fallbackFrame ?: state.personLookupFrame,
                activeTab = if (navigateToLookup) AppTab.LOOKUP else state.activeTab,
                isFullScreenScanner = if (navigateToLookup) false else state.isFullScreenScanner
            )
        }

        if (snapshotFileName.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                val decoded = try {
                    evidenceMediaStore?.resolveExistingFile(snapshotFileName)?.let { file ->
                        decodeSampledBitmapFile(file.absolutePath, maxDim = 1080)
                    }
                } catch (_: Exception) {
                    null
                }
                if (decoded != null) {
                    _uiState.update { state -> state.copy(personLookupFrame = decoded) }
                }
            }
        }
    }

    private fun decodeSampledBitmapFile(path: String, maxDim: Int): Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        var sample = 1
        while ((rawW / sample) > maxDim || (rawH / sample) > maxDim) {
            sample *= 2
        }
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        return android.graphics.BitmapFactory.decodeFile(path, opts)
    }

    fun runPersonLookup() {
        val state = _uiState.value
        val clues = state.personLookupQuery.trim()
        val frame = state.personLookupFrame
        if (clues.isBlank() && frame == null) return

        val latestReport = state.sessionReports.firstOrNull { it.id == state.selectedReportId }
            ?: state.sessionReports.firstOrNull()
        val interviewContext = buildString {
            if (state.questionText.isNotBlank()) appendLine("Scanner question: ${state.questionText.trim()}")
            if (state.videoQuestionContext.isNotBlank()) appendLine("Video context: ${state.videoQuestionContext.trim()}")
            if (latestReport != null) {
                if (latestReport.question.isNotBlank()) appendLine("Report question: ${latestReport.question.trim()}")
                if (latestReport.subjectResponse.isNotBlank()) {
                    appendLine("Spoken/lip-read response: ${latestReport.subjectResponse.trim().take(300)}")
                }
            }
        }.trim()

        lookupJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update {
            it.copy(
                personLookupState = PersonLookupUiState.Searching(
                    "Scanning public social media & web indexes…"
                )
            )
        }

        lookupJob = viewModelScope.launch {
            try {
                val result = personLookupRepository.lookupPerson(
                    queryClues = clues,
                    interviewContext = interviewContext,
                    platformFilter = state.personLookupPlatform,
                    referenceFrame = frame,
                    onProgress = { msg ->
                        _uiState.update {
                            it.copy(personLookupState = PersonLookupUiState.Searching(msg))
                        }
                    }
                )
                val topCandidate = result.candidates.firstOrNull()
                val autoPinned = topCandidate?.let { candidateToFeedSubject(it) }
                val matchedDossier = autoPinned?.let { subjectDossierStore?.getDossierForName(it.fullName) }
                if (autoPinned != null) {
                    ScreenCaptureStateHolder.setIdentifiedSubject(autoPinned)
                    soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
                    voiceBriefingSpeaker.announceTargetLock(autoPinned.fullName, autoPinned.roleOrTitle)
                } else {
                    soundPlayer.play(MechaSoundEffect.UI_SHIFT)
                }
                _uiState.update { cur ->
                    val resolvedSubject = autoPinned ?: cur.activeIdentifiedSubject
                    val resolvedDossier = matchedDossier ?: cur.activeSubjectDossier
                    val seededBaseline = resolveSubjectBaseline(
                        currentBaseline = cur.baseline,
                        subjectName = resolvedSubject?.fullName,
                        dossier = resolvedDossier,
                        savedBaselines = cur.savedSubjectBaselines
                    )
                    cur.copy(
                        personLookupState = PersonLookupUiState.Success(result),
                        activeIdentifiedSubject = resolvedSubject,
                        activeSubjectDossier = resolvedDossier,
                        baseline = seededBaseline,
                        liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                            currentQuestion = cur.questionText,
                            telemetry = cur.telemetry,
                            identifiedSubject = resolvedSubject,
                            dossier = resolvedDossier
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Person Lookup failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        personLookupState = PersonLookupUiState.Error(
                            e.localizedMessage ?: "Unable to complete AI person lookup right now."
                        )
                    )
                }
            }
        }
    }

    fun pinCandidateToLiveFeed(candidate: PersonLookupCandidate) {
        val subject = candidateToFeedSubject(candidate)
        val dossier = subjectDossierStore?.getDossierForName(subject.fullName)
        ScreenCaptureStateHolder.setIdentifiedSubject(subject)
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        voiceBriefingSpeaker.announceTargetLock(subject.fullName, subject.roleOrTitle)
        _uiState.update { cur ->
            val seededBaseline = resolveSubjectBaseline(
                currentBaseline = cur.baseline,
                subjectName = subject.fullName,
                dossier = dossier,
                savedBaselines = cur.savedSubjectBaselines
            )
            cur.copy(
                activeIdentifiedSubject = subject,
                activeSubjectDossier = dossier,
                baseline = seededBaseline,
                liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                    currentQuestion = cur.questionText,
                    telemetry = cur.telemetry,
                    identifiedSubject = subject,
                    dossier = dossier
                )
            )
        }
    }

    fun clearActiveIdentifiedSubject() {
        ScreenCaptureStateHolder.setIdentifiedSubject(null)
        voiceprintTracker.reset()
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        _uiState.update { cur ->
            cur.copy(
                activeIdentifiedSubject = null,
                activeSubjectDossier = null,
                telemetry = cur.telemetry.copy(voiceprint = VoiceprintState()),
                liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                    currentQuestion = cur.questionText,
                    telemetry = cur.telemetry,
                    identifiedSubject = null,
                    dossier = null
                )
            )
        }
    }

    private fun candidateToFeedSubject(candidate: PersonLookupCandidate): ActiveIdentifiedSubject {
        val primaryProfile = candidate.socialProfiles.firstOrNull()
        val role = listOf(candidate.roleOrTitle, candidate.organization)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" @ ")
        return ActiveIdentifiedSubject(
            fullName = candidate.fullName.trim().take(80),
            roleOrTitle = role.take(90),
            primaryHandle = primaryProfile?.handleOrTitle?.trim().orEmpty().take(60),
            confidenceLevel = candidate.confidenceLevel.trim().ifBlank { "Match" },
            sourcePlatform = primaryProfile?.platform?.trim().orEmpty().ifBlank { "Public Web" }
        )
    }

    fun toggleLiveFaceAutoMatch() {
        val next = !_uiState.value.liveFaceAutoMatchEnabled
        soundPlayer.play(if (next) MechaSoundEffect.CALIBRATION_LOCK else MechaSoundEffect.UI_SHIFT)
        facialAnalyzer.enableLiveFaceRecognition = next && _uiState.value.enrolledFaceProfiles.isNotEmpty()
        _uiState.update { it.copy(liveFaceAutoMatchEnabled = next) }
        onSaveLiveFaceAutoMatch?.invoke(next)
    }

    fun clearFaceDbStatusMessage() {
        _uiState.update { it.copy(faceDbStatusMessage = null) }
    }

    fun captureLiveCameraFaceForLookup() {
        val cached = latestLiveFaceBitmap?.takeIf { !it.isRecycled }
            ?: capturedResponseFace?.takeIf { !it.isRecycled }
            ?: capturedBaselineFace?.takeIf { !it.isRecycled }
        if (cached != null) {
            attachPersonLookupFrame(cached)
            _uiState.update { it.copy(faceDbStatusMessage = "Loaded live camera face frame for search or enrollment.") }
        } else {
            facialAnalyzer.requestFaceFrameCapture()
            soundPlayer.play(MechaSoundEffect.UI_SHIFT)
            _uiState.update {
                it.copy(faceDbStatusMessage = "No live camera face frame cached yet — open Live Scanner with a visible face or pick a photo.")
            }
        }
    }

    fun runFaceDatabaseSearch(queryBitmap: Bitmap? = null) {
        val state = _uiState.value
        val frame = (queryBitmap ?: state.personLookupFrame ?: latestLiveFaceBitmap ?: capturedResponseFace ?: capturedBaselineFace)
            ?.takeIf { !it.isRecycled }
        if (frame == null) {
            _uiState.update {
                it.copy(
                    faceSearchState = FaceSearchUiState.Error(
                        "Attach a photo or capture a live scan frame first to run facial recognition."
                    )
                )
            }
            return
        }
        val db = state.enrolledFaceProfiles
        if (db.isEmpty()) {
            _uiState.update {
                it.copy(
                    faceSearchState = FaceSearchUiState.Success(
                        FaceSearchResult(
                            querySummary = "Your Face Database is empty. Tap 'Enroll Face' to add this subject first.",
                            faceDetected = true,
                            qualityScore = 0,
                            searchedCount = 0,
                            matches = emptyList()
                        )
                    )
                )
            }
            return
        }

        faceSearchJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update {
            it.copy(
                faceSearchState = FaceSearchUiState.Searching(
                    "Extracting 128-D biometric faceprint & scanning ${db.size} enrolled profile${if (db.size == 1) "" else "s"}…"
                )
            )
        }

        faceSearchJob = viewModelScope.launch {
            try {
                val extraction = facialRecognitionEngine.extractFaceprintFromBitmap(frame)
                if (extraction == null) {
                    soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                    _uiState.update {
                        it.copy(
                            faceSearchState = FaceSearchUiState.Error(
                                "No clear face detected in the attached frame. Choose a closer, front-facing photo."
                            )
                        )
                    }
                    return@launch
                }

                val currentDb = _uiState.value.enrolledFaceProfiles
                val matches = FacialRecognitionEngine.searchDatabase(
                    queryEmbedding = extraction.embedding,
                    database = currentDb
                )
                val top = matches.firstOrNull()
                val summary = when {
                    top != null && top.isStrongMatch ->
                        "Strong biometric lock: ${top.profile.fullName} (${top.matchPercent}% similarity across ${currentDb.size} enrolled profiles)."
                    top != null ->
                        "Closest biometric candidate: ${top.profile.fullName} (${top.matchPercent}% similarity). Add more angles to improve certainty."
                    else ->
                        "No matching face found across ${currentDb.size} enrolled profile${if (currentDb.size == 1) "" else "s"}. You can enroll this subject into your Face Database."
                }
                val result = FaceSearchResult(
                    querySummary = summary,
                    faceDetected = true,
                    qualityScore = extraction.qualityScore,
                    poseNote = extraction.poseNote,
                    searchedCount = currentDb.size,
                    matches = matches
                )
                _uiState.update { it.copy(faceSearchState = FaceSearchUiState.Success(result)) }

                if (top != null && top.isStrongMatch) {
                    pinEnrolledFaceToLiveFeed(top.profile, matchPercent = top.matchPercent)
                } else {
                    soundPlayer.play(MechaSoundEffect.UI_SHIFT)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Face database search failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        faceSearchState = FaceSearchUiState.Error(
                            e.localizedMessage ?: "Facial recognition search failed."
                        )
                    )
                }
            }
        }
    }

    fun enrollFaceProfile(
        fullName: String,
        roleOrTitle: String,
        organization: String,
        primaryHandle: String,
        notes: String,
        sourceBitmap: Bitmap? = null,
        sourceLabel: String = "Photo Import"
    ) {
        val cleanName = fullName.trim().take(100)
        if (cleanName.isBlank() || _uiState.value.isEnrollingFace) return
        val frame = (sourceBitmap ?: _uiState.value.personLookupFrame ?: latestLiveFaceBitmap ?: capturedResponseFace ?: capturedBaselineFace)
            ?.takeIf { !it.isRecycled }
        if (frame == null) {
            _uiState.update {
                it.copy(faceDbStatusMessage = "Attach a face photo or capture a live scan frame before enrolling.")
            }
            return
        }

        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(isEnrollingFace = true, faceDbStatusMessage = null) }

        viewModelScope.launch {
            try {
                val extraction = facialRecognitionEngine.extractFaceprintFromBitmap(frame)
                if (extraction == null) {
                    soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                    _uiState.update {
                        it.copy(
                            isEnrollingFace = false,
                            faceDbStatusMessage = "No clear face detected — use a front-facing photo with visible eyes and mouth."
                        )
                    }
                    return@launch
                }
                val archivedSnapshot = evidenceMediaStore?.archiveFaceSnapshot(
                    extraction.alignedThumbnail ?: frame
                ).orEmpty()

                enrollFaceProfileFromEmbedding(
                    fullName = cleanName,
                    roleOrTitle = roleOrTitle,
                    organization = organization,
                    primaryHandle = primaryHandle,
                    notes = notes,
                    embedding = extraction.embedding,
                    snapshotFileName = archivedSnapshot,
                    sourceLabel = sourceLabel
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Face enrollment failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        isEnrollingFace = false,
                        faceDbStatusMessage = e.localizedMessage ?: "Unable to enroll face profile."
                    )
                }
            }
        }
    }

    internal suspend fun enrollFaceProfileFromEmbedding(
        fullName: String,
        roleOrTitle: String = "",
        organization: String = "",
        primaryHandle: String = "",
        notes: String = "",
        embedding: List<Float>,
        snapshotFileName: String = "",
        sourceLabel: String = "Photo Import"
    ) {
        val cleanName = fullName.trim().take(100)
        if (cleanName.isBlank() || embedding.size != FACE_EMBEDDING_DIM) {
            _uiState.update { it.copy(isEnrollingFace = false) }
            return
        }
        val now = System.currentTimeMillis()
        val existing = _uiState.value.enrolledFaceProfiles.firstOrNull {
            it.fullName.trim().equals(cleanName, ignoreCase = true)
        }

        val repo = faceDatabaseRepository
        val savedProfile: EnrolledFaceProfile
        val statusText: String

        if (existing != null) {
            val blended = FacialRecognitionEngine.blendEmbeddings(
                existing = existing.faceEmbedding,
                existingSamples = existing.sampleCount,
                newSample = embedding
            )
            val nextSamples = (existing.sampleCount + 1).coerceAtMost(20)
            val merged = existing.copy(
                fullName = existing.fullName,
                roleOrTitle = roleOrTitle.trim().take(120).ifBlank { existing.roleOrTitle },
                organization = organization.trim().take(100).ifBlank { existing.organization },
                primaryHandle = primaryHandle.trim().take(80).ifBlank { existing.primaryHandle },
                notes = notes.trim().take(1000).ifBlank { existing.notes },
                snapshotFileName = snapshotFileName.ifBlank { existing.snapshotFileName },
                faceEmbedding = blended,
                embeddingVersion = FACE_EMBEDDING_VERSION,
                sampleCount = nextSamples,
                updatedAtMs = now
            )
            if (repo != null) {
                val res = repo.updateProfile(merged)
                if (res.isFailure) {
                    Log.w(TAG, "Cloud face profile update failed; kept local mirror", res.exceptionOrNull())
                }
            }
            savedProfile = merged
            statusText = "Updated ${existing.fullName} faceprint ($nextSamples blended angle samples)."
        } else {
            val draft = EnrolledFaceProfile(
                id = UUID.randomUUID().toString(),
                fullName = cleanName,
                roleOrTitle = roleOrTitle.trim().take(120),
                organization = organization.trim().take(100),
                primaryHandle = primaryHandle.trim().take(80),
                notes = notes.trim().take(1000),
                sourceLabel = sourceLabel.trim().ifBlank { "Photo Import" }.take(40),
                snapshotFileName = snapshotFileName,
                faceEmbedding = embedding,
                embeddingVersion = FACE_EMBEDDING_VERSION,
                sampleCount = 1,
                createdAtMs = now,
                updatedAtMs = now
            )
            val finalId = if (repo != null) {
                repo.saveProfile(draft).getOrNull()?.takeIf { it.isNotBlank() } ?: draft.id
            } else {
                draft.id
            }
            savedProfile = draft.copy(id = finalId)
            statusText = "Enrolled $cleanName into Face Database."
        }

        var updatedList: List<EnrolledFaceProfile> = emptyList()
        _uiState.update { state ->
            val withoutOld = state.enrolledFaceProfiles.filterNot { it.id == savedProfile.id }
            updatedList = (listOf(savedProfile) + withoutOld).take(50)
            state.copy(
                enrolledFaceProfiles = updatedList,
                isEnrollingFace = false,
                faceDbStatusMessage = statusText
            )
        }
        onSaveFaceProfiles?.invoke(updatedList)
        facialAnalyzer.enableLiveFaceRecognition =
            _uiState.value.liveFaceAutoMatchEnabled && updatedList.isNotEmpty()
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)

        if (_uiState.value.activeIdentifiedSubject == null) {
            pinEnrolledFaceToLiveFeed(savedProfile, matchPercent = null)
        }
    }

    fun deleteFaceProfile(profileId: String) {
        if (profileId.isBlank()) return
        val existing = _uiState.value.enrolledFaceProfiles.firstOrNull { it.id == profileId }
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)

        var updatedList: List<EnrolledFaceProfile> = emptyList()
        _uiState.update { state ->
            updatedList = state.enrolledFaceProfiles.filterNot { it.id == profileId }
            state.copy(
                enrolledFaceProfiles = updatedList,
                faceDbStatusMessage = existing?.let { "Removed ${it.fullName} from Face Database." }
            )
        }
        onSaveFaceProfiles?.invoke(updatedList)
        facialAnalyzer.enableLiveFaceRecognition =
            _uiState.value.liveFaceAutoMatchEnabled && updatedList.isNotEmpty()

        if (lastAutoMatchedProfileId == profileId) {
            lastAutoMatchedProfileId = null
        }

        viewModelScope.launch {
            existing?.snapshotFileName?.takeIf { it.isNotBlank() }?.let { fileName ->
                evidenceMediaStore?.deleteFile(fileName)
            }
            val repo = faceDatabaseRepository
            if (repo != null) {
                val res = repo.deleteProfile(profileId)
                if (res.isFailure) {
                    Log.w(TAG, "Cloud face profile deletion failed", res.exceptionOrNull())
                }
            }
        }
    }

    fun pinEnrolledFaceToLiveFeed(
        profile: EnrolledFaceProfile,
        matchPercent: Int? = null,
        announceVoice: Boolean = true
    ) {
        val subject = profile.toActiveIdentifiedSubject(matchPercent)
        val dossier = subjectDossierStore?.getDossierForName(subject.fullName)
        ScreenCaptureStateHolder.setIdentifiedSubject(subject)
        if (announceVoice) {
            soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
            voiceBriefingSpeaker.announceTargetLock(subject.fullName, subject.roleOrTitle)
        }
        _uiState.update { cur ->
            val seededBaseline = resolveSubjectBaseline(
                currentBaseline = cur.baseline,
                subjectName = subject.fullName,
                dossier = dossier,
                savedBaselines = cur.savedSubjectBaselines
            )
            cur.copy(
                activeIdentifiedSubject = subject,
                activeSubjectDossier = dossier,
                baseline = seededBaseline,
                telemetry = cur.telemetry.copy(voiceprint = voiceprintTracker.snapshotState()),
                liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                    currentQuestion = cur.questionText,
                    telemetry = cur.telemetry,
                    identifiedSubject = subject,
                    dossier = dossier
                )
            )
        }
    }

    fun crossCheckFaceMatchInSocialLookup(profile: EnrolledFaceProfile) {
        val clues = listOf(
            profile.fullName,
            profile.roleOrTitle,
            profile.organization,
            profile.primaryHandle
        ).map { it.trim() }.filter { it.isNotBlank() }.joinToString(" ").take(480)

        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(personLookupQuery = clues) }
    }

    /**
     * Runs on-device facial recognition across up to 3 sampled keyframes from a recorded video
     * or screen capture and auto-pins the highest-confidence enrolled match before Gemini analysis.
     */
    private suspend fun autoRecognizeSubjectFromFrames(frames: List<Bitmap>) {
        val state = _uiState.value
        val db = state.enrolledFaceProfiles
        if (!state.liveFaceAutoMatchEnabled || db.isEmpty() || frames.isEmpty()) return

        val candidates = frames.filter { !it.isRecycled }.let { valid ->
            when {
                valid.size <= 3 -> valid
                else -> listOf(valid.first(), valid[valid.size / 2], valid.last())
            }
        }
        var bestMatch: com.example.model.FaceMatchCandidate? = null
        for (frame in candidates) {
            val extraction = facialRecognitionEngine.extractFaceprintFromBitmap(frame) ?: continue
            val top = FacialRecognitionEngine.searchDatabase(
                queryEmbedding = extraction.embedding,
                database = db,
                minThreshold = FACE_LIVE_AUTO_LOCK_THRESHOLD,
                maxResults = 1
            ).firstOrNull()
            if (top != null && (bestMatch == null || top.similarity > bestMatch.similarity)) {
                bestMatch = top
                if (top.isStrongMatch) break
            }
        }
        if (bestMatch != null) {
            val isNewLock = !state.activeIdentifiedSubject?.fullName
                .equals(bestMatch.profile.fullName, ignoreCase = true)
            pinEnrolledFaceToLiveFeed(
                profile = bestMatch.profile,
                matchPercent = bestMatch.matchPercent,
                announceVoice = isNewLock
            )
        }
    }

    fun toggleLiveFaceLabels() {
        val next = !_uiState.value.showLiveFaceLabels
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(showLiveFaceLabels = next) }
        onSaveShowLiveFaceLabels?.invoke(next)
    }

    fun updateLocalAiConfig(config: LocalAiConfig) {
        _uiState.update { it.copy(localAiConfig = config, localAiTestResult = null) }
        onSaveLocalAiConfig?.invoke(config)
    }

    fun testLocalAiConnection() {
        val cfg = _uiState.value.localAiConfig
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingLocalAi = true, localAiTestResult = null) }
            val res = localAiCoPilot.testConnection(cfg)
            soundPlayer.play(if (res.success) MechaSoundEffect.CALIBRATION_LOCK else MechaSoundEffect.POWER_DOWN)
            _uiState.update {
                it.copy(
                    isTestingLocalAi = false,
                    localAiTestResult = res
                )
            }
        }
    }

    fun selectTab(tab: AppTab) {
        if (_uiState.value.activeTab != tab) {
            soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        }
        _uiState.update {
            it.copy(
                activeTab = tab,
                isFullScreenScanner = if (tab == AppTab.SCANNER) it.isFullScreenScanner else false
            )
        }
    }

    fun toggleFullScreenScanner() {
        val expanding = !_uiState.value.isFullScreenScanner
        soundPlayer.play(
            if (expanding) MechaSoundEffect.TRANSFORM_EXPAND else MechaSoundEffect.TRANSFORM_COLLAPSE
        )
        _uiState.update { it.copy(isFullScreenScanner = expanding) }
    }

    fun exitFullScreenScanner() {
        if (_uiState.value.isFullScreenScanner) {
            soundPlayer.play(MechaSoundEffect.TRANSFORM_COLLAPSE)
        }
        _uiState.update { it.copy(isFullScreenScanner = false) }
    }

    fun updateQuestionText(text: String) {
        val trimmed = text.take(MAX_QUESTION_LENGTH)
        _uiState.update { state ->
            state.copy(
                questionText = trimmed,
                liveFollowUps = FollowUpQuestionGenerator.generateLiveFollowUps(
                    currentQuestion = trimmed,
                    telemetry = state.telemetry,
                    identifiedSubject = state.activeIdentifiedSubject,
                    dossier = state.activeSubjectDossier
                )
            )
        }
    }

    fun updateVideoQuestionContext(text: String) {
        _uiState.update { it.copy(videoQuestionContext = text.take(MAX_QUESTION_LENGTH)) }
    }

    fun clearImportedVideo() {
        _uiState.update { it.copy(importedVideo = null) }
    }

    fun loadImportedVideo(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingVideoMeta = true) }
            try {
                val meta = videoFileAnalyzer.inspectVideoMetadata(context.applicationContext, uri)
                soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
                _uiState.update {
                    it.copy(
                        importedVideo = meta,
                        isLoadingVideoMeta = false
                    )
                }
                meta.thumbnail?.let { thumb ->
                    autoRecognizeSubjectFromFrames(listOf(thumb))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect imported video", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        isLoadingVideoMeta = false,
                        aiReportState = AiReportUiState.Error(
                            e.localizedMessage ?: "Unable to read the selected video."
                        )
                    )
                }
            }
        }
    }

    fun analyzeImportedVideo(context: Context) {
        val meta = _uiState.value.importedVideo ?: return
        val appContext = context.applicationContext
        val questionCtx = _uiState.value.videoQuestionContext

        analysisJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.ANALYZING,
                activeTab = AppTab.REPORT,
                aiReportState = AiReportUiState.Loading
            )
        }

        analysisJob = viewModelScope.launch {
            try {
                val payload = videoFileAnalyzer.extractVideoPayload(
                    context = appContext,
                    metadata = meta,
                    questionContext = questionCtx,
                    onProgress = { msg ->
                        _uiState.update { it.copy(aiReportState = AiReportUiState.Streaming(msg)) }
                    }
                )
                if (_uiState.value.liveFaceAutoMatchEnabled && _uiState.value.enrolledFaceProfiles.isNotEmpty()) {
                    _uiState.update {
                        it.copy(aiReportState = AiReportUiState.Streaming("Running automatic facial recognition on recording…"))
                    }
                    autoRecognizeSubjectFromFrames(payload.sampledKeyframes)
                }
                val localConfig = _uiState.value.localAiConfig
                val localOpinion = if (localConfig.enabled) {
                    _uiState.update {
                        it.copy(aiReportState = AiReportUiState.Streaming("Consulting Local AI Co-Pilot before Gemini fusion…"))
                    }
                    try {
                        localAiCoPilot.evaluateVideoScan(localConfig, payload, _uiState.value.learnedAiRules)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Local AI co-pilot failed on imported video; continuing with Gemini", e)
                        null
                    }
                } else {
                    null
                }
                _uiState.update { it.copy(lastLocalCoPilotOpinion = localOpinion) }
                val report = aiRepository.analyzeImportedVideo(
                    payload = payload,
                    learnedRules = _uiState.value.learnedAiRules,
                    localCoPilotOpinion = localOpinion,
                    subjectDossier = _uiState.value.activeSubjectDossier
                ) { msg ->
                    _uiState.update { it.copy(aiReportState = AiReportUiState.Streaming(msg)) }
                }
                val archivedVideoName = evidenceMediaStore?.archiveImportedVideo(
                    sourceUri = meta.uri,
                    mimeType = meta.mimeType
                ).orEmpty()
                val enrichedReport = if (archivedVideoName.isNotBlank()) {
                    report.copy(
                        mediaFileName = archivedVideoName,
                        mediaType = EvidenceMediaType.VIDEO
                    )
                } else {
                    report
                }
                persistAndDisplayReport(enrichedReport)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Imported video AI analysis timed out", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        scanPhase = ScanPhase.READY,
                        aiReportState = AiReportUiState.Error(
                            "Video analysis timed out. Try a shorter clip or retry."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Imported video AI analysis failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        scanPhase = ScanPhase.READY,
                        aiReportState = AiReportUiState.Error(
                            e.localizedMessage ?: "Failed to analyze the imported video."
                        )
                    )
                }
            }
        }
    }

    fun analyzeScreenCapturePayload(payload: VideoScanPayload) {
        analysisJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.ANALYZING,
                activeTab = AppTab.REPORT,
                isFullScreenScanner = false,
                aiReportState = AiReportUiState.Loading
            )
        }

        analysisJob = viewModelScope.launch {
            try {
                if (_uiState.value.liveFaceAutoMatchEnabled && _uiState.value.enrolledFaceProfiles.isNotEmpty()) {
                    _uiState.update {
                        it.copy(aiReportState = AiReportUiState.Streaming("Running automatic facial recognition on captured frames…"))
                    }
                    autoRecognizeSubjectFromFrames(payload.sampledKeyframes)
                }
                val localConfig = _uiState.value.localAiConfig
                val localOpinion = if (localConfig.enabled) {
                    _uiState.update {
                        it.copy(aiReportState = AiReportUiState.Streaming("Consulting Local AI Co-Pilot + Gemini on screen video…"))
                    }
                    try {
                        localAiCoPilot.evaluateVideoScan(localConfig, payload, _uiState.value.learnedAiRules)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Local AI co-pilot failed on screen video; continuing with Gemini", e)
                        null
                    }
                } else {
                    null
                }
                _uiState.update { it.copy(lastLocalCoPilotOpinion = localOpinion) }
                val report = aiRepository.analyzeImportedVideo(
                    payload = payload,
                    learnedRules = _uiState.value.learnedAiRules,
                    localCoPilotOpinion = localOpinion,
                    subjectDossier = _uiState.value.activeSubjectDossier
                ) { msg ->
                    _uiState.update { it.copy(aiReportState = AiReportUiState.Streaming(msg)) }
                }
                val archivedAudio = payload.extractedAudioWavBytes?.let {
                    evidenceMediaStore?.archiveLiveAudioWav(it)
                }.orEmpty()
                val archivedSnapshot = payload.sampledKeyframes.firstOrNull()?.let {
                    evidenceMediaStore?.archiveFaceSnapshot(it)
                }.orEmpty()
                val enrichedReport = if (archivedAudio.isNotBlank() || archivedSnapshot.isNotBlank()) {
                    report.copy(
                        mediaFileName = archivedAudio,
                        snapshotFileName = archivedSnapshot,
                        mediaType = EvidenceMediaType.LIVE_SCAN
                    )
                } else {
                    report
                }
                persistAndDisplayReport(enrichedReport)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Screen watch AI analysis timed out", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        scanPhase = ScanPhase.READY,
                        aiReportState = AiReportUiState.Error(
                            "Screen video analysis timed out. Try a shorter watch window."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Screen watch AI analysis failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        scanPhase = ScanPhase.READY,
                        aiReportState = AiReportUiState.Error(
                            e.localizedMessage ?: "Failed to analyze on-screen video."
                        )
                    )
                }
            }
        }
    }

    fun toggleCameraLens() {
        val nextFront = !_uiState.value.useFrontCamera
        facialAnalyzer.isMirrored = nextFront
        facialAnalyzer.unlockTarget()
        voiceprintTracker.reset()
        soundPlayer.play(MechaSoundEffect.TRANSFORM_EXPAND)
        _uiState.update {
            it.copy(
                useFrontCamera = nextFront,
                activeSpotProbe = null,
                targetLockEnabled = false,
                lockedTargetTrackingId = null,
                telemetry = it.telemetry.copy(voiceprint = VoiceprintState())
            )
        }
    }

    fun toggleEyeReticle() {
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(showEyeReticle = !it.showEyeReticle) }
    }

    fun inspectViewerSpot(normX: Float, normY: Float) {
        val state = _uiState.value
        val probe = AiVisionSpotInspector.inspectSpot(
            normX = normX,
            normY = normY,
            telemetry = state.telemetry,
            identifiedSubject = state.activeIdentifiedSubject
        )
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(activeSpotProbe = probe) }
    }

    fun dismissViewerSpotProbe() {
        _uiState.update { it.copy(activeSpotProbe = null) }
    }

    fun toggleTargetLockOn() {
        val current = _uiState.value
        if (current.targetLockEnabled || facialAnalyzer.isTargetLocked()) {
            facialAnalyzer.unlockTarget()
            soundPlayer.play(MechaSoundEffect.UI_SHIFT)
            _uiState.update { state ->
                state.copy(
                    targetLockEnabled = false,
                    lockedTargetTrackingId = null,
                    telemetry = state.telemetry.copy(
                        eye = state.telemetry.eye.copy(
                            isTargetLocked = false,
                            isTargetOccluded = false
                        )
                    )
                )
            }
        } else {
            val lockedId = facialAnalyzer.lockCurrentPrimaryTarget()
                ?: current.telemetry.eye.activeTrackingId
                ?: current.telemetry.eye.detectedFaces.firstOrNull()?.trackingId
            if (lockedId != null) {
                facialAnalyzer.lockTargetByTrackingId(lockedId)
                soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
                _uiState.update { state ->
                    state.copy(
                        targetLockEnabled = true,
                        lockedTargetTrackingId = lockedId,
                        telemetry = state.telemetry.copy(
                            eye = state.telemetry.eye.copy(
                                activeTrackingId = lockedId,
                                isTargetLocked = true,
                                detectedFaces = state.telemetry.eye.detectedFaces.map { snap ->
                                    snap.copy(
                                        isLockedTarget = snap.trackingId == lockedId,
                                        isPrimary = snap.trackingId == lockedId
                                    )
                                }
                            )
                        )
                    )
                }
            }
        }
    }

    fun lockTargetByTrackingId(trackingId: Int) {
        val prevId = _uiState.value.lockedTargetTrackingId ?: _uiState.value.telemetry.eye.activeTrackingId
        facialAnalyzer.lockTargetByTrackingId(trackingId)
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        val switchedPerson = prevId != null && prevId != trackingId
        if (switchedPerson) {
            lastAutoMatchedProfileId = null
            lastLiveAutoMatchMs = 0L
            voiceprintTracker.reset()
            facialAnalyzer.requestImmediateFaceMatch()
        }
        _uiState.update { state ->
            state.copy(
                targetLockEnabled = true,
                lockedTargetTrackingId = trackingId,
                activeSpotProbe = null,
                activeIdentifiedSubject = if (switchedPerson) null else state.activeIdentifiedSubject,
                telemetry = state.telemetry.copy(
                    eye = state.telemetry.eye.copy(
                        activeTrackingId = trackingId,
                        isTargetLocked = true,
                        isTargetOccluded = false,
                        detectedFaces = state.telemetry.eye.detectedFaces.map { snap ->
                            snap.copy(
                                isLockedTarget = snap.trackingId == trackingId,
                                isPrimary = snap.trackingId == trackingId
                            )
                        }
                    ),
                    voiceprint = if (switchedPerson) VoiceprintState() else state.telemetry.voiceprint
                )
            )
        }
    }

    fun cycleLockedTarget() {
        val currentState = _uiState.value
        val nextId = facialAnalyzer.cycleLockedTarget() ?: run {
            val faces = currentState.telemetry.eye.detectedFaces.sortedBy { it.bounds.centerX }
            if (faces.isEmpty()) return
            val curr = currentState.lockedTargetTrackingId ?: currentState.telemetry.eye.activeTrackingId
            val idx = faces.indexOfFirst { it.trackingId == curr }
            faces[(idx + 1) % faces.size].trackingId
        }
        lockTargetByTrackingId(nextId)
    }

    fun selectReport(reportId: String) {
        val target = _uiState.value.sessionReports.firstOrNull { it.id == reportId } ?: return
        val isLatest = _uiState.value.sessionReports.firstOrNull()?.id == reportId
        momentCompareJob?.cancel()
        _uiState.update {
            it.copy(
                selectedReportId = reportId,
                aiReportState = AiReportUiState.Success(target),
                lastLocalCoPilotOpinion = if (isLatest) it.lastLocalCoPilotOpinion else null,
                momentComparisonState = MomentComparisonUiState.Idle
            )
        }
    }

    // ===== IDEA 1: PER-SUBJECT BASELINE PROFILES (SAVE, LOAD, AUTO-APPLY) =====

    private fun resolveSubjectBaseline(
        currentBaseline: BaselineProfile,
        subjectName: String?,
        dossier: SubjectDossierProfile?,
        savedBaselines: List<SubjectBaselineProfile>
    ): BaselineProfile {
        val cleanName = subjectName?.trim().orEmpty()
        if (cleanName.isBlank()) return currentBaseline
        val key = SubjectDossierStore.normalizeSubjectKey(cleanName)
        val alreadyLoadedForSubject = currentBaseline.isCalibrated &&
            currentBaseline.subjectName.equals(cleanName, ignoreCase = true)
        if (alreadyLoadedForSubject) return currentBaseline

        val cloudMatch = savedBaselines.firstOrNull { it.subjectKey == key }
        if (cloudMatch != null) {
            val b = cloudMatch.toBaselineProfile()
            facialAnalyzer.updateBaselinePupilRatio(b.restingPupilRatio)
            voiceAnalyzer.updateBaselinePitch(b.restingVoicePitchHz)
            if (b.voiceprintVector.size == VOICEPRINT_DIM) {
                voiceprintTracker.loadSavedVoiceprint(b.voiceprintVector)
            }
            return b
        }
        if (dossier != null && (dossier.hasExplicitBaseline || dossier.scanCount > 0)) {
            val b = dossier.toBaselineProfile()
            facialAnalyzer.updateBaselinePupilRatio(b.restingPupilRatio)
            voiceAnalyzer.updateBaselinePitch(b.restingVoicePitchHz)
            if (b.voiceprintVector.size == VOICEPRINT_DIM) {
                voiceprintTracker.loadSavedVoiceprint(b.voiceprintVector)
            }
            return b
        }
        return currentBaseline
    }

    fun saveCurrentBaselineForSubject(subjectNameInput: String? = null) {
        val state = _uiState.value
        val targetName = (subjectNameInput?.trim()?.takeIf { it.isNotBlank() }
            ?: state.activeIdentifiedSubject?.fullName
            ?: state.baseline.subjectName)
            .trim()
            .take(80)
        if (targetName.isBlank() || !state.baseline.isCalibrated) return

        val vp = voiceprintTracker.currentTemplate().ifEmpty { state.baseline.voiceprintVector }
        val updatedBaseline = state.baseline.copy(
            subjectName = targetName,
            voiceprintVector = vp
        )
        val normalizedKey = SubjectDossierStore.normalizeSubjectKey(targetName)
        val now = System.currentTimeMillis()
        val subjectProfile = SubjectBaselineProfile(
            id = normalizedKey,
            subjectKey = normalizedKey,
            subjectName = targetName,
            restingPupilRatio = updatedBaseline.restingPupilRatio,
            restingBlinkRatePerMin = updatedBaseline.restingBlinkRatePerMin,
            restingBrowTension = updatedBaseline.restingBrowTension,
            restingLipCompression = updatedBaseline.restingLipCompression,
            restingVoicePitchHz = updatedBaseline.restingVoicePitchHz,
            restingBreathRateBpm = updatedBaseline.restingBreathRateBpm,
            voiceprintVector = vp,
            sampleSeconds = updatedBaseline.calibrationDurationSec,
            calibratedAtMs = updatedBaseline.calibratedAtMs.takeIf { it > 0L } ?: now
        )
        val updatedDossier = subjectDossierStore?.savePersonalBaseline(
            subjectName = targetName,
            baseline = updatedBaseline,
            roleOrTitle = state.activeIdentifiedSubject?.roleOrTitle.orEmpty(),
            primaryHandle = state.activeIdentifiedSubject?.primaryHandle.orEmpty()
        )
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        _uiState.update { cur ->
            val merged = (listOf(subjectProfile) + cur.savedSubjectBaselines.filterNot { it.subjectKey == normalizedKey }).take(50)
            cur.copy(
                baseline = updatedBaseline,
                savedSubjectBaselines = merged,
                activeSubjectDossier = updatedDossier ?: cur.activeSubjectDossier,
                allSubjectDossiers = subjectDossierStore?.getAllDossiers() ?: cur.allSubjectDossiers,
                baselineStatusMessage = "Saved 10s calm baseline for $targetName."
            )
        }
        val repo = subjectBaselineRepository
        if (repo != null) {
            viewModelScope.launch {
                val res = repo.upsertBaseline(subjectProfile)
                if (res.isFailure) {
                    Log.w(TAG, "Cloud subject baseline sync failed", res.exceptionOrNull())
                }
            }
        }
    }

    fun applySubjectBaseline(profile: SubjectBaselineProfile) {
        val b = profile.toBaselineProfile()
        facialAnalyzer.updateBaselinePupilRatio(b.restingPupilRatio)
        voiceAnalyzer.updateBaselinePitch(b.restingVoicePitchHz)
        if (b.voiceprintVector.size == VOICEPRINT_DIM) {
            voiceprintTracker.loadSavedVoiceprint(b.voiceprintVector)
        }
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        _uiState.update { cur ->
            cur.copy(
                baseline = b,
                telemetry = cur.telemetry.copy(voiceprint = voiceprintTracker.snapshotState()),
                baselineStatusMessage = "Loaded ${profile.subjectName}'s resting baseline."
            )
        }
    }

    fun clearBaselineStatusMessage() {
        _uiState.update { it.copy(baselineStatusMessage = null) }
    }

    // ===== IDEA 2: QUESTION-SYNCED TIMELINE BOOKMARKS =====

    fun markQuestionBookmark(customQuestion: String? = null, isAutoPause: Boolean = false) {
        val state = _uiState.value
        if (state.scanPhase != ScanPhase.SCANNING) return
        if (state.liveQuestionBookmarks.size >= 12) return
        val offsetSec = state.phaseSeconds.coerceAtLeast(0)
        val tsLabel = String.format(Locale.US, "%02d:%02d", offsetSec / 60, offsetSec % 60)
        val qNum = state.liveQuestionBookmarks.size + 1
        val qLabel = (customQuestion?.trim()?.takeIf { it.isNotBlank() }
            ?: state.questionText.trim().takeIf { it.isNotBlank() }
            ?: if (isAutoPause) "Speech Pause Segment #$qNum" else "Question #$qNum")
            .take(180)
        val bookmark = QuestionBookmark(
            id = UUID.randomUUID().toString(),
            elapsedSec = offsetSec,
            timestampLabel = tsLabel,
            questionText = qLabel,
            isAutoPause = isAutoPause,
            stressAtMark = state.telemetry.compositeStressIndex
        )
        pendingBookmarkPin = true
        if (!isAutoPause) {
            soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
            val activeStepType = state.playbookRunnerState.currentStep?.type?.badge ?: "PROBE"
            val nextLatency = latencyChronometer.armQuestion(
                questionText = qLabel,
                timestampLabel = tsLabel,
                questionTypeTag = activeStepType,
                nowMs = System.currentTimeMillis()
            )
            _uiState.update { cur ->
                cur.copy(
                    liveQuestionBookmarks = (cur.liveQuestionBookmarks + bookmark).take(12),
                    latencyState = nextLatency
                )
            }
        } else {
            _uiState.update { cur ->
                cur.copy(liveQuestionBookmarks = (cur.liveQuestionBookmarks + bookmark).take(12))
            }
        }
    }

    fun toggleAutoBookmarkPauses() {
        val next = !_uiState.value.autoBookmarkPausesEnabled
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(autoBookmarkPausesEnabled = next) }
    }

    // ===== UPGRADE 1: LIVE BIOMETRIC HEATMAP VISOR OVERLAY =====

    fun toggleBiometricHeatmap() {
        val next = !_uiState.value.showBiometricHeatmap
        soundPlayer.play(if (next) MechaSoundEffect.TRANSFORM_EXPAND else MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(showBiometricHeatmap = next) }
    }

    // ===== UPGRADE 2: RESPONSE LATENCY & COGNITIVE LOAD CHRONOMETER =====

    fun armQuestionLatencyTimer(customLabel: String? = null, stepType: String? = null) {
        val state = _uiState.value
        val qLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
            ?: state.playbookRunnerState.currentStep?.prompt
            ?: state.questionText.trim().ifBlank { "Question #${state.latencyState.events.size + 1}" }
        val resolvedStep = stepType ?: state.playbookRunnerState.currentStep?.type?.badge ?: "PROBE"
        val tsLabel = String.format(Locale.US, "%02d:%02d", state.phaseSeconds / 60, state.phaseSeconds % 60)
        val updated = latencyChronometer.armQuestion(
            questionText = qLabel,
            timestampLabel = tsLabel,
            questionTypeTag = resolvedStep,
            nowMs = System.currentTimeMillis()
        )
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(latencyState = updated) }
    }

    // ===== UPGRADE 3: CONTROL-VS.-CRITICAL INTERVIEW PLAYBOOK RUNNER (CQT) =====

    fun selectInterviewPlaybook(playbook: InterviewPlaybook) {
        val firstStep = playbook.steps.firstOrNull() ?: return
        synchronized(accumulatorLock) { playbookStepStressSamples.clear() }
        val state = _uiState.value
        val tsLabel = String.format(Locale.US, "%02d:%02d", state.phaseSeconds / 60, state.phaseSeconds % 60)
        val armedLatency = latencyChronometer.armQuestion(
            questionText = firstStep.prompt,
            timestampLabel = tsLabel,
            questionTypeTag = firstStep.type.badge,
            nowMs = System.currentTimeMillis()
        )
        soundPlayer.play(MechaSoundEffect.TRANSFORM_EXPAND)
        _uiState.update { cur ->
            cur.copy(
                questionText = firstStep.prompt.take(MAX_QUESTION_LENGTH),
                latencyState = armedLatency,
                playbookRunnerState = PlaybookRunnerState(
                    selectedPlaybook = playbook,
                    activeStepIndex = 0,
                    isActive = true,
                    stepResults = emptyList(),
                    comparisonSummary = null
                )
            )
        }
        if (_uiState.value.scanPhase == ScanPhase.SCANNING) {
            markQuestionBookmark(
                customQuestion = "[${firstStep.type.badge}] ${firstStep.prompt}",
                isAutoPause = false
            )
        }
    }

    fun selectInterviewPlaybook(playbookId: String) {
        val playbook = InterviewPlaybookEngine.builtInPlaybooks.firstOrNull { it.id == playbookId } ?: return
        selectInterviewPlaybook(playbook)
    }

    fun advancePlaybookStep() {
        val state = _uiState.value
        val runner = state.playbookRunnerState
        val playbook = runner.selectedPlaybook ?: return
        val currentStep = runner.currentStep ?: return

        val samples = synchronized(accumulatorLock) {
            val copy = playbookStepStressSamples.toList()
            playbookStepStressSamples.clear()
            copy
        }
        val avgStress = if (samples.isNotEmpty()) {
            samples.average().toInt().coerceIn(0, 100)
        } else {
            state.telemetry.compositeStressIndex
        }
        val peakStress = (samples.maxOrNull() ?: state.telemetry.compositeStressIndex).coerceIn(0, 100)
        val latestLatencyForStep = state.latencyState.events.lastOrNull()?.latencyMs
        val tsLabel = String.format(Locale.US, "%02d:%02d", state.phaseSeconds / 60, state.phaseSeconds % 60)
        val stepResult = PlaybookStepResult(
            stepIndex = runner.activeStepIndex,
            stepType = currentStep.type,
            questionText = currentStep.prompt,
            peakStressIndex = peakStress,
            avgStressIndex = avgStress,
            responseLatencyMs = latestLatencyForStep,
            timestampLabel = tsLabel
        )
        val updatedCompleted = runner.stepResults + stepResult
        val nextIndex = runner.activeStepIndex + 1
        val summary = InterviewPlaybookEngine.computeComparisonSummary(playbook.title, updatedCompleted)
        val nextStep = playbook.steps.getOrNull(nextIndex)

        val nextLatency = if (nextStep != null) {
            latencyChronometer.armQuestion(
                questionText = nextStep.prompt,
                timestampLabel = tsLabel,
                questionTypeTag = nextStep.type.badge,
                nowMs = System.currentTimeMillis()
            )
        } else {
            state.latencyState
        }

        soundPlayer.play(
            if (nextStep == null) MechaSoundEffect.CALIBRATION_LOCK else MechaSoundEffect.UI_SHIFT
        )

        _uiState.update { cur ->
            cur.copy(
                questionText = nextStep?.prompt?.take(MAX_QUESTION_LENGTH) ?: cur.questionText,
                latencyState = nextLatency,
                playbookRunnerState = runner.copy(
                    activeStepIndex = nextIndex,
                    isActive = nextStep != null,
                    stepResults = updatedCompleted,
                    comparisonSummary = summary
                )
            )
        }

        if (nextStep != null && _uiState.value.scanPhase == ScanPhase.SCANNING) {
            markQuestionBookmark(
                customQuestion = "[${nextStep.type.badge}] ${nextStep.prompt}",
                isAutoPause = false
            )
        }
    }

    fun stopInterviewPlaybook() {
        synchronized(accumulatorLock) { playbookStepStressSamples.clear() }
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        _uiState.update { it.copy(playbookRunnerState = PlaybookRunnerState()) }
    }

    // ===== UPGRADE 4: REAL-TIME CLAIM & CONTRADICTION RADAR =====

    fun logLiveClaimStatement(statement: String) {
        val clean = statement.trim().take(280)
        if (clean.isBlank()) return
        val state = _uiState.value
        val tsLabel = if (state.scanPhase == ScanPhase.SCANNING) {
            String.format(Locale.US, "%02d:%02d", state.phaseSeconds / 60, state.phaseSeconds % 60)
        } else {
            "Live"
        }
        val priorClaims = if (state.claimRadarState.claims.none { it.isFromPriorSession }) {
            ClaimContradictionRadar.seedPriorClaimsFromDossier(state.activeSubjectDossier)
        } else {
            emptyList()
        }
        val newlyExtracted = ClaimContradictionRadar.extractClaimsFromText(
            rawText = clean,
            timestampLabel = tsLabel,
            isFromPriorSession = false
        )
        val mergedClaims = (priorClaims + state.claimRadarState.claims + newlyExtracted)
            .distinctBy { "${it.category.name}|${it.normalizedValue}|${it.timestampLabel}|${it.isFromPriorSession}" }
            .take(24)
        val deterministicClashes = ClaimContradictionRadar.detectClashes(mergedClaims)
        val mergedClashes = (deterministicClashes + state.claimRadarState.clashes)
            .distinctBy { "${it.category.name}|${it.earlierClaim.normalizedValue}|${it.conflictingClaim.normalizedValue}" }
            .take(10)

        val hadNewClash = mergedClashes.size > state.claimRadarState.clashes.size
        soundPlayer.play(
            if (hadNewClash) MechaSoundEffect.VERDICT_LIE_ALERT else MechaSoundEffect.CALIBRATION_LOCK
        )
        _uiState.update { cur ->
            cur.copy(
                claimRadarState = cur.claimRadarState.copy(
                    claims = mergedClaims,
                    clashes = mergedClashes,
                    lastScanError = null
                )
            )
        }
    }

    fun runAiClaimRadarScan() {
        val state = _uiState.value
        val claims = state.claimRadarState.claims
        if (state.claimRadarState.isAiScanning) return
        if (claims.size < 2 && state.activeSubjectDossier == null) {
            _uiState.update { cur ->
                cur.copy(
                    claimRadarState = cur.claimRadarState.copy(
                        lastScanError = "Log at least 2 statements (or lock an identified dossier) before running AI Radar."
                    )
                )
            }
            return
        }
        claimRadarAiJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update { cur ->
            cur.copy(
                claimRadarState = cur.claimRadarState.copy(
                    isAiScanning = true,
                    lastScanError = null
                )
            )
        }
        claimRadarAiJob = viewModelScope.launch {
            try {
                val aiClash = aiRepository.analyzeClaimRadarWithAi(
                    claims = claims,
                    subjectDossier = state.activeSubjectDossier
                )
                if (aiClash != null) {
                    soundPlayer.play(MechaSoundEffect.VERDICT_LIE_ALERT)
                    _uiState.update { cur ->
                        cur.copy(
                            claimRadarState = cur.claimRadarState.copy(
                                isAiScanning = false,
                                clashes = (listOf(aiClash) + cur.claimRadarState.clashes).take(10),
                                lastScanError = null
                            )
                        )
                    }
                } else {
                    soundPlayer.play(MechaSoundEffect.VERDICT_TRUTH)
                    _uiState.update { cur ->
                        cur.copy(
                            claimRadarState = cur.claimRadarState.copy(
                                isAiScanning = false,
                                lastScanError = null
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "AI Claim Radar check failed", e)
                _uiState.update { cur ->
                    cur.copy(
                        claimRadarState = cur.claimRadarState.copy(
                            isAiScanning = false,
                            lastScanError = e.localizedMessage ?: "AI Claim Radar check failed."
                        )
                    )
                }
            }
        }
    }

    // ===== UPGRADE 5: SIDE-BY-SIDE CROSS-INTERVIEW COMPARISON LAB =====

    fun compareTwoReportsWithAi(reportA: AiCueAnalysisReport, reportB: AiCueAnalysisReport) {
        crossCompareJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update { it.copy(crossInterviewComparisonState = CrossInterviewComparisonState.Loading) }
        crossCompareJob = viewModelScope.launch {
            try {
                val result = aiRepository.compareTwoReportsWithAi(reportA, reportB)
                soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
                _uiState.update { it.copy(crossInterviewComparisonState = result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cross-interview AI comparison failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        crossInterviewComparisonState = CrossInterviewComparisonState.Error(
                            e.localizedMessage ?: "Unable to generate AI cross-interview brief."
                        )
                    )
                }
            }
        }
    }

    // ===== BLUETOOTH LOW ENERGY BIOMETRIC SENSORS (BP CUFF / HR / HRV / SpO2) =====

    fun startBleSensorScan() {
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        bleSensorManager?.startScan()
    }

    fun stopBleSensorScan() {
        bleSensorManager?.stopScan()
    }

    fun connectBleSensor(address: String) {
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        bleSensorManager?.connectToDevice(address)
    }

    fun disconnectBleSensor() {
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        bleSensorManager?.disconnect()
    }

    fun captureBleBaseline() {
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        bleSensorManager?.captureBaselineFromCurrentReading()
    }

    // ===== IDEA 4: LIVE FOLLOW-UP QUESTION COACH =====

    fun dismissLiveCoach() {
        coachDismissedUntilMs = System.currentTimeMillis() + 8_000L
        coachSharpenJob?.cancel()
        _uiState.update { it.copy(liveCoachSuggestion = null, isSharpeningCoach = false) }
    }

    fun useLiveCoachQuestion(overrideQuestion: String? = null) {
        val targetQuestion = overrideQuestion?.trim()?.takeIf { it.isNotBlank() }
            ?: _uiState.value.liveCoachSuggestion?.suggestedQuestion
            ?: return
        applyFollowUpQuestion(targetQuestion, navigateToScanner = false)
        if (_uiState.value.scanPhase == ScanPhase.SCANNING) {
            markQuestionBookmark(customQuestion = targetQuestion, isAutoPause = false)
        }
        coachDismissedUntilMs = System.currentTimeMillis() + 6_000L
        _uiState.update { it.copy(liveCoachSuggestion = null, isSharpeningCoach = false) }
    }

    fun sharpenLiveCoachWithAi() {
        val current = _uiState.value
        val active = current.liveCoachSuggestion ?: return
        if (current.isSharpeningCoach) return
        coachSharpenJob?.cancel()
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(isSharpeningCoach = true) }
        coachSharpenJob = viewModelScope.launch {
            try {
                val (sharpenedQ, sharpenedRationale) = aiRepository.generateLiveCoachQuestion(
                    currentQuestion = current.questionText,
                    triggerCluster = active.triggerCluster,
                    telemetry = current.telemetry
                )
                soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
                _uiState.update { state ->
                    val existing = state.liveCoachSuggestion ?: active
                    state.copy(
                        isSharpeningCoach = false,
                        liveCoachSuggestion = existing.copy(
                            suggestedQuestion = sharpenedQ,
                            discrepancySummary = sharpenedRationale,
                            isAiRefined = true
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Live coach AI sharpen failed", e)
                _uiState.update { it.copy(isSharpeningCoach = false) }
            }
        }
    }

    // ===== IDEA 3: POST-SCAN MOMENT VS. BASELINE AI COMPARISON =====

    fun compareReportMomentWithAi(report: AiCueAnalysisReport, moment: ScanMomentSnapshot) {
        momentCompareJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update {
            it.copy(momentComparisonState = MomentComparisonUiState.Loading(moment.timestampLabel))
        }
        momentCompareJob = viewModelScope.launch {
            try {
                val (headline, comparison, bullets) = aiRepository.compareMomentAgainstBaseline(
                    report = report,
                    moment = moment
                )
                soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
                _uiState.update {
                    it.copy(
                        momentComparisonState = MomentComparisonUiState.Success(
                            timestampLabel = moment.timestampLabel,
                            headline = headline,
                            baselineComparison = comparison,
                            keyShiftBullets = bullets
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Post-scan moment AI comparison failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        momentComparisonState = MomentComparisonUiState.Error(
                            timestampLabel = moment.timestampLabel,
                            message = e.localizedMessage ?: "Unable to compare this moment right now."
                        )
                    )
                }
            }
        }
    }

    fun clearMomentComparison() {
        momentCompareJob?.cancel()
        _uiState.update { it.copy(momentComparisonState = MomentComparisonUiState.Idle) }
    }

    fun deleteReport(reportId: String) {
        val repo = reportRepository
        if (repo == null) {
            _uiState.update { state ->
                val remaining = state.sessionReports.filterNot { it.id == reportId }
                val nextSelected = remaining.firstOrNull()?.id
                state.copy(
                    sessionReports = remaining,
                    selectedReportId = nextSelected,
                    aiReportState = remaining.firstOrNull()?.let { AiReportUiState.Success(it) }
                        ?: AiReportUiState.Idle
                )
            }
            return
        }
        viewModelScope.launch {
            val result = repo.deleteReport(reportId)
            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        cloudSyncError = result.exceptionOrNull()?.localizedMessage
                            ?: "Unable to delete report from cloud storage."
                    )
                }
            }
        }
    }

    fun clearInvestigationStatusMessage() {
        _uiState.update { it.copy(investigationStatusMessage = null) }
    }

    fun submitAiCorrection(report: AiCueAnalysisReport?, correctionText: String) {
        val cleaned = correctionText.trim().take(600)
        if (cleaned.isBlank() || _uiState.value.isCoachingAi) return

        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update {
            it.copy(
                isCoachingAi = true,
                aiCoachError = null,
                lastAiCoachReply = null
            )
        }

        viewModelScope.launch {
            try {
                val learnedRule = aiRepository.learnFromUserCorrection(
                    report = report,
                    userCorrection = cleaned,
                    existingRules = _uiState.value.learnedAiRules
                )
                persistLearnedRule(learnedRule)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI feedback coaching failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        isCoachingAi = false,
                        aiCoachError = e.localizedMessage
                            ?: "Unable to reach AI coach right now. Check connection and retry."
                    )
                }
            }
        }
    }

    private suspend fun persistLearnedRule(rule: AiFeedbackRule) {
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        val repo = aiMemoryRepository
        val finalRule = if (repo != null) {
            val res = repo.saveRule(rule)
            val savedId = res.getOrNull()
            if (!savedId.isNullOrBlank()) rule.copy(id = savedId) else rule
        } else {
            rule
        }

        var updatedList: List<AiFeedbackRule> = emptyList()
        _uiState.update { state ->
            val deduped = state.learnedAiRules.filterNot { it.id == finalRule.id }
            updatedList = (listOf(finalRule) + deduped).take(25)
            state.copy(
                learnedAiRules = updatedList,
                isCoachingAi = false,
                lastAiCoachReply = finalRule.aiAcknowledgement.ifBlank {
                    "Remembered: ${finalRule.learnedLesson}"
                },
                aiCoachError = null
            )
        }
        onSaveLearnedRules?.invoke(updatedList)
    }

    fun deleteLearnedRule(ruleId: String) {
        if (ruleId.isBlank()) return
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        var updatedList: List<AiFeedbackRule> = emptyList()
        _uiState.update { state ->
            updatedList = state.learnedAiRules.filterNot { it.id == ruleId }
            state.copy(learnedAiRules = updatedList)
        }
        onSaveLearnedRules?.invoke(updatedList)

        val repo = aiMemoryRepository
        if (repo != null) {
            viewModelScope.launch {
                val res = repo.deleteRule(ruleId)
                if (res.isFailure) {
                    Log.w(TAG, "Cloud AI rule deletion failed", res.exceptionOrNull())
                }
            }
        }
    }

    fun saveInvestigationFromReport(
        report: AiCueAnalysisReport,
        title: String,
        subjectName: String,
        notes: String,
        status: InvestigationStatus
    ) {
        val now = System.currentTimeMillis()
        val safeTitle = title.trim().ifBlank {
            report.question.take(60).ifBlank { "Investigation Case" }
        }.take(120)
        val normalizedTruth = report.truthLikelihoodPercent.coerceIn(0, 100)
        val draft = SavedInvestigation(
            id = UUID.randomUUID().toString(),
            title = safeTitle,
            subjectName = subjectName.trim().take(80),
            notes = notes.trim().take(2000),
            status = status,
            linkedReportId = report.id.take(128),
            question = report.question.trim().take(300),
            subjectResponse = report.subjectResponse.trim().take(1200),
            detailedLog = report.detailedLog.take(4),
            mediaFileName = report.mediaFileName.trim(),
            snapshotFileName = report.snapshotFileName.trim(),
            mediaType = report.mediaType,
            truthLikelihoodPercent = normalizedTruth,
            lieLikelihoodPercent = 100 - normalizedTruth,
            stressDeceptionIndex = report.stressDeceptionIndex.coerceIn(0, 100),
            verdictBand = report.verdictBand.trim().take(100),
            executiveSummary = report.executiveSummary.trim().take(2000),
            keyCues = report.keyCues.take(4),
            createdAtMs = now,
            updatedAtMs = now
        )
        persistNewInvestigation(draft)
    }

    fun createStandaloneInvestigation(
        title: String,
        subjectName: String,
        notes: String,
        status: InvestigationStatus,
        question: String
    ) {
        val now = System.currentTimeMillis()
        val safeTitle = title.trim().ifBlank { "New Investigation" }.take(120)
        val draft = SavedInvestigation(
            id = UUID.randomUUID().toString(),
            title = safeTitle,
            subjectName = subjectName.trim().take(80),
            notes = notes.trim().take(2000),
            status = status,
            linkedReportId = "",
            question = question.trim().take(300),
            truthLikelihoodPercent = 50,
            lieLikelihoodPercent = 50,
            stressDeceptionIndex = 0,
            verdictBand = "Pending Scan",
            executiveSummary = "",
            keyCues = emptyList(),
            createdAtMs = now,
            updatedAtMs = now
        )
        persistNewInvestigation(draft)
    }

    private fun persistNewInvestigation(draft: SavedInvestigation) {
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)
        val repo = investigationRepository
        if (repo == null) {
            _uiState.update { state ->
                state.copy(
                    savedInvestigations = listOf(draft) + state.savedInvestigations,
                    investigationStatusMessage = "Saved investigation: ${draft.title}"
                )
            }
            return
        }
        viewModelScope.launch {
            val result = repo.saveInvestigation(draft)
            val savedId = result.getOrNull()
            if (result.isSuccess) {
                val persisted = if (!savedId.isNullOrBlank()) draft.copy(id = savedId) else draft
                _uiState.update { state ->
                    val updated = if (state.savedInvestigations.any { it.id == persisted.id }) {
                        state.savedInvestigations
                    } else {
                        listOf(persisted) + state.savedInvestigations
                    }
                    state.copy(
                        savedInvestigations = updated,
                        investigationStatusMessage = "Saved to cloud: ${persisted.title}",
                        cloudSyncError = null
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(
                        cloudSyncError = result.exceptionOrNull()?.localizedMessage
                            ?: "Unable to save investigation to cloud storage."
                    )
                }
            }
        }
    }

    fun updateInvestigation(
        investigationId: String,
        title: String,
        subjectName: String,
        notes: String,
        status: InvestigationStatus
    ) {
        val safeTitle = title.trim().ifBlank { "Untitled Investigation" }.take(120)
        val safeSubject = subjectName.trim().take(80)
        val safeNotes = notes.trim().take(2000)
        val now = System.currentTimeMillis()
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)

        val repo = investigationRepository
        if (repo == null) {
            _uiState.update { state ->
                state.copy(
                    savedInvestigations = state.savedInvestigations.map { item ->
                        if (item.id == investigationId) {
                            item.copy(
                                title = safeTitle,
                                subjectName = safeSubject,
                                notes = safeNotes,
                                status = status,
                                updatedAtMs = now
                            )
                        } else {
                            item
                        }
                    },
                    investigationStatusMessage = "Updated case: $safeTitle"
                )
            }
            return
        }

        viewModelScope.launch {
            val result = repo.updateInvestigation(
                investigationId = investigationId,
                title = safeTitle,
                subjectName = safeSubject,
                notes = safeNotes,
                status = status
            )
            if (result.isSuccess) {
                _uiState.update { state ->
                    state.copy(
                        investigationStatusMessage = "Updated case: $safeTitle",
                        cloudSyncError = null
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(
                        cloudSyncError = result.exceptionOrNull()?.localizedMessage
                            ?: "Unable to update investigation in cloud storage."
                    )
                }
            }
        }
    }

    fun deleteInvestigation(investigationId: String) {
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        val repo = investigationRepository
        if (repo == null) {
            _uiState.update { state ->
                state.copy(
                    savedInvestigations = state.savedInvestigations.filterNot { it.id == investigationId },
                    investigationStatusMessage = "Investigation deleted."
                )
            }
            return
        }
        viewModelScope.launch {
            val result = repo.deleteInvestigation(investigationId)
            if (result.isSuccess) {
                _uiState.update { state ->
                    state.copy(
                        investigationStatusMessage = "Investigation deleted.",
                        cloudSyncError = null
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(
                        cloudSyncError = result.exceptionOrNull()?.localizedMessage
                            ?: "Unable to delete investigation from cloud storage."
                    )
                }
            }
        }
    }

    fun openLinkedReport(reportId: String) {
        if (reportId.isBlank()) return
        val target = _uiState.value.sessionReports.firstOrNull { it.id == reportId } ?: return
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update {
            it.copy(
                selectedReportId = reportId,
                aiReportState = AiReportUiState.Success(target),
                activeTab = AppTab.REPORT
            )
        }
    }

    private suspend fun persistAndDisplayReport(
        report: AiCueAnalysisReport,
        scanSummary: ScanWindowSummary? = null
    ) {
        soundPlayer.play(
            if (report.lieLikelihoodPercent >= 50) {
                MechaSoundEffect.VERDICT_LIE_ALERT
            } else {
                MechaSoundEffect.VERDICT_TRUTH
            }
        )
        val activeSubject = _uiState.value.activeIdentifiedSubject
        val updatedDossier = if (activeSubject != null && subjectDossierStore != null) {
            subjectDossierStore.recordSessionForSubject(
                subject = activeSubject,
                report = report,
                summary = scanSummary
            )
        } else {
            _uiState.value.activeSubjectDossier
        }
        val refreshedDossiers = subjectDossierStore?.getAllDossiers() ?: _uiState.value.allSubjectDossiers

        voiceBriefingSpeaker.announceVerdictBriefing(
            report = report,
            subjectName = activeSubject?.fullName
        )

        val repo = reportRepository
        if (repo == null) {
            _uiState.update { state ->
                state.copy(
                    scanPhase = ScanPhase.READY,
                    phaseSeconds = 0,
                    aiReportState = AiReportUiState.Success(report),
                    sessionReports = listOf(report) + state.sessionReports,
                    selectedReportId = report.id,
                    activeSubjectDossier = updatedDossier,
                    allSubjectDossiers = refreshedDossiers
                )
            }
            return
        }

        val saveResult = repo.saveReport(report)
        val savedId = saveResult.getOrNull()
        val finalReport = if (!savedId.isNullOrBlank()) report.copy(id = savedId) else report
        val syncErr = if (saveResult.isFailure) {
            saveResult.exceptionOrNull()?.localizedMessage ?: "Report ready, but cloud sync failed."
        } else {
            null
        }

        _uiState.update { state ->
            val updatedList = if (state.sessionReports.any { it.id == finalReport.id }) {
                state.sessionReports
            } else {
                listOf(finalReport) + state.sessionReports
            }
            state.copy(
                scanPhase = ScanPhase.READY,
                phaseSeconds = 0,
                aiReportState = AiReportUiState.Success(finalReport),
                sessionReports = updatedList,
                selectedReportId = finalReport.id,
                cloudSyncError = syncErr,
                activeSubjectDossier = updatedDossier,
                allSubjectDossiers = refreshedDossiers
            )
        }
    }

    fun startAudioCapture() {
        voiceAnalyzer.start(viewModelScope)
    }

    fun stopAudioCapture() {
        voiceAnalyzer.stop()
    }

    fun startCalibration() {
        if (_uiState.value.scanPhase != ScanPhase.READY) return
        phaseJob?.cancel()
        soundPlayer.play(MechaSoundEffect.CALIBRATION_START)
        synchronized(accumulatorLock) {
            calPupilRatios.clear()
            calBlinkRates.clear()
            calBrowTensions.clear()
            calLipCompressions.clear()
            calVoicePitches.clear()
            calBreathRates.clear()
            capturedBaselineFace = null
        }
        facialAnalyzer.resetWindowCounters()
        facialAnalyzer.requestKeyframeCapture()
        facialAnalyzer.enableLiveFaceRecognition =
            _uiState.value.liveFaceAutoMatchEnabled && _uiState.value.enrolledFaceProfiles.isNotEmpty()
        facialAnalyzer.requestImmediateFaceMatch()
        lastLiveAutoMatchMs = 0L

        _uiState.update {
            it.copy(scanPhase = ScanPhase.CALIBRATING, phaseSeconds = CALIBRATION_DURATION_SEC)
        }

        phaseJob = viewModelScope.launch {
            for (remaining in CALIBRATION_DURATION_SEC downTo 1) {
                _uiState.update { it.copy(phaseSeconds = remaining) }
                if (remaining == 3 && capturedBaselineFace == null) {
                    facialAnalyzer.requestKeyframeCapture()
                }
                delay(1_000L)
            }
            finishCalibration()
        }
    }

    private fun finishCalibration() {
        val restingPupil: Float
        val restingBlink: Float
        val restingBrow: Float
        val restingLip: Float
        val restingPitch: Float
        val restingBreath: Float
        synchronized(accumulatorLock) {
            restingPupil = calPupilRatios.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.34f
            restingBlink = calBlinkRates.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 14f
            restingBrow = calBrowTensions.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.24f
            restingLip = calLipCompressions.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.24f
            restingPitch = calVoicePitches.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 145f
            restingBreath = calBreathRates.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 14f
        }

        facialAnalyzer.updateBaselinePupilRatio(restingPupil)
        voiceAnalyzer.updateBaselinePitch(restingPitch)
        bleSensorManager?.captureBaselineFromCurrentReading()
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)

        val activeSubject = _uiState.value.activeIdentifiedSubject
        val capturedVoiceprint = voiceprintTracker.currentTemplate()
        val profile = BaselineProfile(
            isCalibrated = true,
            calibratedAtMs = System.currentTimeMillis(),
            restingPupilRatio = restingPupil,
            restingBlinkRatePerMin = restingBlink,
            restingBrowTension = restingBrow,
            restingLipCompression = restingLip,
            restingVoicePitchHz = restingPitch,
            restingBreathRateBpm = restingBreath,
            baselineFaceFrame = capturedBaselineFace,
            subjectName = activeSubject?.fullName.orEmpty(),
            voiceprintVector = capturedVoiceprint,
            calibrationDurationSec = CALIBRATION_DURATION_SEC
        )

        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.READY,
                phaseSeconds = 0,
                baseline = profile,
                baselineStatusMessage = if (activeSubject != null) {
                    "10s calm baseline locked & saved for ${activeSubject.fullName}."
                } else {
                    "10s calm baseline locked."
                }
            )
        }

        if (activeSubject != null) {
            saveCurrentBaselineForSubject(activeSubject.fullName)
        }
    }

    fun startLiveScan() {
        if (_uiState.value.scanPhase != ScanPhase.READY) return
        phaseJob?.cancel()
        soundPlayer.play(MechaSoundEffect.SCAN_ENGAGE)
        resetScanAccumulators()
        facialAnalyzer.resetWindowCounters()
        facialAnalyzer.enableLiveFaceRecognition =
            _uiState.value.liveFaceAutoMatchEnabled && _uiState.value.enrolledFaceProfiles.isNotEmpty()
        facialAnalyzer.requestImmediateFaceMatch()
        lastLiveAutoMatchMs = 0L
        lastSpeechActiveMs = 0L
        hadSpeechBeforePause = false
        lastAutoBookmarkMs = 0L
        voiceAnalyzer.startRecordingClip()

        val targetDuration = _uiState.value.liveScanDurationSec.coerceIn(
            MIN_SCAN_DURATION_SEC,
            MAX_SCAN_DURATION_SEC
        )
        val keyframeSeconds = setOf(
            5,
            (targetDuration * 0.35f).toInt().coerceAtLeast(8),
            (targetDuration * 0.70f).toInt().coerceAtLeast(15),
            (targetDuration - 2).coerceAtLeast(20)
        )
        val lipCaptureSeconds = setOf(
            (targetDuration * 0.12f).toInt().coerceAtLeast(3),
            (targetDuration * 0.28f).toInt().coerceAtLeast(7),
            (targetDuration * 0.45f).toInt().coerceAtLeast(12),
            (targetDuration * 0.62f).toInt().coerceAtLeast(17),
            (targetDuration * 0.78f).toInt().coerceAtLeast(22),
            (targetDuration * 0.90f).toInt().coerceAtLeast(26)
        )

        val initialBookmarks = _uiState.value.questionText.trim().takeIf { it.isNotBlank() }?.let { q ->
            listOf(
                QuestionBookmark(
                    id = UUID.randomUUID().toString(),
                    elapsedSec = 0,
                    timestampLabel = "00:00",
                    questionText = q.take(180),
                    isAutoPause = false,
                    stressAtMark = _uiState.value.telemetry.compositeStressIndex
                )
            )
        } ?: emptyList()

        latencyChronometer.resetSession(keepLearnedBaseline = true)
        synchronized(accumulatorLock) { playbookStepStressSamples.clear() }
        val seededPriorClaims = ClaimContradictionRadar.seedPriorClaimsFromDossier(
            _uiState.value.activeSubjectDossier
        )
        val initialLatencyState = if (_uiState.value.questionText.isNotBlank()) {
            latencyChronometer.armQuestion(
                questionText = _uiState.value.questionText.trim(),
                timestampLabel = "00:00",
                questionTypeTag = _uiState.value.playbookRunnerState.currentStep?.type?.badge ?: "PROBE",
                nowMs = System.currentTimeMillis()
            )
        } else {
            latencyChronometer.snapshot()
        }

        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.SCANNING,
                phaseSeconds = 0,
                liveQuestionBookmarks = initialBookmarks,
                latencyState = initialLatencyState,
                claimRadarState = ClaimRadarState(
                    claims = seededPriorClaims,
                    clashes = emptyList(),
                    isAiScanning = false,
                    lastScanError = null
                )
            )
        }

        phaseJob = viewModelScope.launch {
            for (sec in 1..targetDuration) {
                delay(1_000L)
                _uiState.update { it.copy(phaseSeconds = sec) }
                if (sec == 1 || sec % 2 == 0) {
                    recordLiveMomentSnapshot(sec)
                }
                if (sec in keyframeSeconds) {
                    facialAnalyzer.requestKeyframeCapture()
                }
                if (sec in lipCaptureSeconds) {
                    facialAnalyzer.requestLipFrameCapture()
                }
            }
            stopScanAndAnalyze(forceAutoComplete = true)
        }
    }

    private fun recordLiveMomentSnapshot(elapsedSec: Int) {
        val state = _uiState.value
        val eye = state.telemetry.eye
        val facial = state.telemetry.facial
        val voice = state.telemetry.voice
        val tsLabel = String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)
        val matchedBookmark = state.liveQuestionBookmarks.lastOrNull {
            kotlin.math.abs(it.elapsedSec - elapsedSec) <= 2
        }?.questionText.orEmpty()
        val snapshot = ScanMomentSnapshot(
            elapsedSec = elapsedSec,
            timestampLabel = tsLabel,
            stressIndex = state.telemetry.compositeStressIndex.coerceIn(0, 100),
            pupilDeltaPercent = eye.pupilBaselineDeltaPercent,
            gazeZone = eye.gazeZone,
            blinkRatePerMin = eye.blinkRatePerMin,
            browTension = facial.browTension,
            lipCompression = facial.lipCompression,
            visemeState = facial.visemeState,
            pitchHz = voice.pitchHz,
            pitchDeltaPercent = voice.pitchDeltaPercent,
            vocalJitterPercent = voice.vocalJitterPercent,
            breathBpm = state.telemetry.combinedBreathBpm,
            activeCues = state.telemetry.liveObservations.take(3),
            bookmarkLabel = matchedBookmark,
            voiceprintMatchPercent = state.telemetry.voiceprint.matchPercent.takeIf { state.telemetry.voiceprint.isLocked }
        )
        synchronized(accumulatorLock) {
            if (scanMomentTimeline.size < 180) {
                scanMomentTimeline.add(snapshot)
            }
        }
    }

    private fun downsampleMoments(raw: List<ScanMomentSnapshot>, maxCount: Int = 16): List<ScanMomentSnapshot> {
        if (raw.size <= maxCount) return raw
        val selectedIndices = linkedSetOf<Int>()
        selectedIndices += 0
        selectedIndices += raw.lastIndex
        // Preserve bookmarked moments first
        raw.forEachIndexed { idx, m ->
            if (m.bookmarkLabel.isNotBlank() && selectedIndices.size < maxCount) {
                selectedIndices += idx
            }
        }
        // Preserve top stress spikes
        raw.indices.sortedByDescending { raw[it].stressIndex }.forEach { idx ->
            if (selectedIndices.size < (maxCount * 2) / 3) {
                selectedIndices += idx
            }
        }
        // Fill remaining slots evenly across the scan timeline
        val step = (raw.size.toFloat() / maxCount.toFloat()).coerceAtLeast(1f)
        var cursor = 0f
        while (selectedIndices.size < maxCount && cursor < raw.size) {
            selectedIndices += cursor.toInt().coerceIn(0, raw.lastIndex)
            cursor += step
        }
        return selectedIndices.sorted().take(maxCount).map { raw[it] }
    }

    fun cancelActivePhase() {
        phaseJob?.cancel()
        voiceAnalyzer.stopAndExtractWavClip()
        smoothedLiveStress = -1f
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.READY,
                phaseSeconds = 0,
                liveQuestionBookmarks = emptyList()
            )
        }
    }

    fun stopScanAndAnalyze(forceAutoComplete: Boolean = false) {
        val current = _uiState.value
        if (current.scanPhase != ScanPhase.SCANNING) return
        if (!forceAutoComplete && current.phaseSeconds < MIN_SCAN_DURATION_SEC) return
        phaseJob?.cancel()

        val elapsedSec = current.phaseSeconds.coerceAtLeast(MIN_SCAN_DURATION_SEC)
        val wavClip = voiceAnalyzer.stopAndExtractWavClip()
        val currentState = _uiState.value
        val eye = currentState.telemetry.eye
        val facial = currentState.telemetry.facial
        val voice = currentState.telemetry.voice

        val summary = synchronized(accumulatorLock) {
            val packaged = ScanWindowSummary(
                question = currentState.questionText.trim(),
                durationSec = elapsedSec,
                baseline = currentState.baseline,
                avgPupilRatio = scanPupilRatios.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: eye.pupilDilationRatio,
                peakPupilDeltaPercent = if (abs(scanPeakPupilDelta) > abs(eye.pupilBaselineDeltaPercent)) {
                    scanPeakPupilDelta
                } else {
                    eye.pupilBaselineDeltaPercent
                },
                avgBlinkRatePerMin = scanBlinkRates.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: eye.blinkRatePerMin,
                rapidSaccadeCount = eye.rapidSaccadeCount,
                gazeZonesObserved = scanGazeZones.toList(),
                peakBrowTension = maxOf(scanPeakBrow, facial.browTension),
                peakLipCompression = maxOf(scanPeakLip, facial.lipCompression),
                peakLipAperture = maxOf(scanPeakLipAperture, facial.lipAperture),
                peakMouthAsymmetry = maxOf(scanPeakMouthAsymmetry, facial.mouthAsymmetry),
                avgLipArticulationRate = scanLipArticulationRates.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: facial.lipArticulationRate,
                visemeSequence = scanVisemeSequence.toList(),
                microCuesObserved = scanMicroCues.toList(),
                avgHeadMicroTremor = scanHeadTremors.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: facial.headMicroTremor,
                avgBreathRateBpm = scanBreathRates.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: currentState.telemetry.combinedBreathBpm,
                peakBreathIrregularity = maxOf(scanPeakBreathIrreg, voice.breathIrregularity),
                avgPitchHz = scanVoicePitches.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: voice.pitchHz,
                peakPitchDeltaPercent = if (abs(scanPeakPitchDelta) > abs(voice.pitchDeltaPercent)) {
                    scanPeakPitchDelta
                } else {
                    voice.pitchDeltaPercent
                },
                avgVocalJitterPercent = scanVocalJitters.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                    ?: voice.vocalJitterPercent,
                peakSpectralTension = maxOf(scanPeakSpectralTension, voice.spectralTension),
                responseFaceFrame = capturedResponseFace,
                closeUpEyeStrip = capturedEyeStrip,
                lipCropSequence = capturedLipCrops.toList(),
                recordedAudioWav = wavClip,
                questionBookmarks = currentState.liveQuestionBookmarks.take(12),
                momentTimeline = downsampleMoments(scanMomentTimeline.toList(), maxCount = 16),
                latencyEvents = latencyChronometer.snapshot().events.take(16),
                playbookSummary = currentState.playbookRunnerState.comparisonSummary
                    ?: currentState.playbookRunnerState.selectedPlaybook?.let { pb ->
                        val completed = currentState.playbookRunnerState.stepResults
                        if (completed.isNotEmpty()) {
                            InterviewPlaybookEngine.computeComparisonSummary(pb.title, completed)
                        } else {
                            null
                        }
                    },
                extractedClaims = currentState.claimRadarState.claims.take(24),
                claimClashes = currentState.claimRadarState.clashes.take(10),
                bleReading = currentState.bleSensorState.reading.takeIf { it.hasAnyMeasurement }
            )
            // Release references from ViewModel accumulators once packaged for analysis
            capturedResponseFace = null
            capturedEyeStrip = null
            capturedLipCrops.clear()
            scanMomentTimeline.clear()
            packaged
        }

        runAiAnalysis(summary)
    }

    private fun runAiAnalysis(summary: ScanWindowSummary) {
        analysisJob?.cancel()
        soundPlayer.play(MechaSoundEffect.ANALYZE_DEPLOY)
        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.ANALYZING,
                activeTab = AppTab.REPORT,
                isFullScreenScanner = false,
                aiReportState = AiReportUiState.Loading
            )
        }

        analysisJob = viewModelScope.launch {
            try {
                val localConfig = _uiState.value.localAiConfig
                val localOpinion = if (localConfig.enabled) {
                    _uiState.update {
                        it.copy(aiReportState = AiReportUiState.Streaming("Consulting Local AI Co-Pilot + Gemini (Dual-AI Fusion)…"))
                    }
                    try {
                        localAiCoPilot.evaluateLiveScan(localConfig, summary, _uiState.value.learnedAiRules)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Local AI co-pilot failed on live scan; continuing with Gemini", e)
                        null
                    }
                } else {
                    null
                }
                _uiState.update { it.copy(lastLocalCoPilotOpinion = localOpinion) }
                val report = aiRepository.analyzeScan(
                    summary = summary,
                    learnedRules = _uiState.value.learnedAiRules,
                    localCoPilotOpinion = localOpinion,
                    subjectDossier = _uiState.value.activeSubjectDossier
                ) { note ->
                    _uiState.update { it.copy(aiReportState = AiReportUiState.Streaming(note)) }
                }
                val archivedAudio = summary.recordedAudioWav?.let {
                    evidenceMediaStore?.archiveLiveAudioWav(it)
                }.orEmpty()
                val archivedSnapshot = summary.responseFaceFrame?.let {
                    evidenceMediaStore?.archiveFaceSnapshot(it)
                }.orEmpty()
                val enrichedReport = if (archivedAudio.isNotBlank() || archivedSnapshot.isNotBlank()) {
                    report.copy(
                        mediaFileName = archivedAudio,
                        snapshotFileName = archivedSnapshot,
                        mediaType = EvidenceMediaType.LIVE_SCAN
                    )
                } else {
                    report
                }
                persistAndDisplayReport(enrichedReport, scanSummary = summary)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI analysis timed out after failover", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        scanPhase = ScanPhase.READY,
                        phaseSeconds = 0,
                        aiReportState = AiReportUiState.Error(
                            "Analysis timed out. Check your connection and run a new scan."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI cue analysis failed", e)
                soundPlayer.play(MechaSoundEffect.POWER_DOWN)
                _uiState.update {
                    it.copy(
                        scanPhase = ScanPhase.READY,
                        phaseSeconds = 0,
                        aiReportState = AiReportUiState.Error(
                            e.localizedMessage ?: "Multimodal AI analysis failed."
                        )
                    )
                }
            }
        }
    }

    private fun resetScanAccumulators() {
        synchronized(accumulatorLock) {
            scanPupilRatios.clear()
            scanPeakPupilDelta = 0f
            scanBlinkRates.clear()
            scanGazeZones.clear()
            scanPeakBrow = 0f
            scanPeakLip = 0f
            scanPeakLipAperture = 0f
            scanPeakMouthAsymmetry = 0f
            scanLipArticulationRates.clear()
            scanVisemeSequence.clear()
            scanMicroCues.clear()
            scanHeadTremors.clear()
            scanBreathRates.clear()
            scanPeakBreathIrreg = 0f
            scanVoicePitches.clear()
            scanPeakPitchDelta = 0f
            scanVocalJitters.clear()
            scanPeakSpectralTension = 0f
            capturedResponseFace = null
            capturedEyeStrip = null
            capturedLipCrops.clear()
            scanMomentTimeline.clear()
            smoothedLiveStress = -1f
        }
    }

    internal fun onVisionOutput(output: VisionFrameOutput) {
        val eye = output.eyeTelemetry
        val facial = output.facialTelemetry
        val phase = _uiState.value.scanPhase

        synchronized(accumulatorLock) {
            if (phase == ScanPhase.CALIBRATING && eye.faceDetected) {
                calPupilRatios.add(eye.pupilDilationRatio)
                if (eye.blinkRatePerMin > 0f) calBlinkRates.add(eye.blinkRatePerMin)
                calBrowTensions.add(facial.browTension)
                calLipCompressions.add(facial.lipCompression)
                if (facial.opticalBreathRateBpm > 0f) calBreathRates.add(facial.opticalBreathRateBpm)
                output.capturedFaceBitmap?.let { capturedBaselineFace = it }
            } else if (phase == ScanPhase.SCANNING && eye.faceDetected) {
                scanPupilRatios.add(eye.pupilDilationRatio)
                if (abs(eye.pupilBaselineDeltaPercent) > abs(scanPeakPupilDelta)) {
                    scanPeakPupilDelta = eye.pupilBaselineDeltaPercent
                }
                if (eye.blinkRatePerMin > 0f) scanBlinkRates.add(eye.blinkRatePerMin)
                scanGazeZones.add(eye.gazeZone)
                if (facial.browTension > scanPeakBrow) scanPeakBrow = facial.browTension
                if (facial.lipCompression > scanPeakLip) scanPeakLip = facial.lipCompression
                if (facial.lipAperture > scanPeakLipAperture) scanPeakLipAperture = facial.lipAperture
                if (facial.mouthAsymmetry > scanPeakMouthAsymmetry) scanPeakMouthAsymmetry = facial.mouthAsymmetry
                if (facial.lipArticulationRate > 0f) scanLipArticulationRates.add(facial.lipArticulationRate)
                val vis = facial.visemeState
                if (vis.isNotBlank() && scanVisemeSequence.size < 12 && scanVisemeSequence.lastOrNull() != vis) {
                    scanVisemeSequence.add(vis)
                }
                scanMicroCues.addAll(facial.activeMicroCues)
                scanHeadTremors.add(facial.headMicroTremor)
                if (facial.opticalBreathRateBpm > 0f) scanBreathRates.add(facial.opticalBreathRateBpm)
                output.capturedFaceBitmap?.let { capturedResponseFace = it }
                output.capturedEyeStripBitmap?.let { capturedEyeStrip = it }
                output.capturedMouthCropBitmap?.let { mouthBmp ->
                    if (capturedLipCrops.size < 6) {
                        capturedLipCrops.add(mouthBmp)
                    }
                }
            }
        }

        output.capturedFaceBitmap?.let { latestLiveFaceBitmap = it }

        // Real-time on-device facial recognition against the user's enrolled Face Database
        val liveVec = output.liveFaceEmbedding
        if (liveVec != null && eye.faceDetected) {
            val snapshotState = _uiState.value
            if (snapshotState.liveFaceAutoMatchEnabled && snapshotState.enrolledFaceProfiles.isNotEmpty()) {
                val topMatch = FacialRecognitionEngine.searchDatabase(
                    queryEmbedding = liveVec,
                    database = snapshotState.enrolledFaceProfiles,
                    minThreshold = FACE_LIVE_AUTO_LOCK_THRESHOLD,
                    maxResults = 1
                ).firstOrNull()
                if (topMatch != null) {
                    val nowAutoMs = System.currentTimeMillis()
                    val isNewLock = topMatch.profile.id != lastAutoMatchedProfileId ||
                        snapshotState.activeIdentifiedSubject?.fullName.equals(topMatch.profile.fullName, ignoreCase = true).not()
                    if (isNewLock || (nowAutoMs - lastLiveAutoMatchMs >= 8_000L)) {
                        lastLiveAutoMatchMs = nowAutoMs
                        lastAutoMatchedProfileId = topMatch.profile.id
                        pinEnrolledFaceToLiveFeed(
                            profile = topMatch.profile,
                            matchPercent = topMatch.matchPercent,
                            announceVoice = isNewLock
                        )
                    }
                }
            }
        }

        _uiState.update { state ->
            val combinedBreath = fuseBreathRate(
                opticalBpm = facial.opticalBreathRateBpm,
                acousticBpm = state.telemetry.voice.acousticBreathRateBpm
            )
            val vpState = state.telemetry.voiceprint
            val gateDecision = evaluateAudioGate(eye, state.telemetry.voice, vpState)
            val bystanderSuppressed = gateDecision.first
            val effectiveVoice = if (bystanderSuppressed) {
                state.telemetry.voice.copy(
                    isVoiceDetected = false,
                    pitchDeltaPercent = 0f,
                    vocalJitterPercent = 0f,
                    spectralTension = 0f
                )
            } else {
                state.telemetry.voice
            }
            val bleBonus = state.bleSensorState.reading.computeAutonomicStressBonus()
            val stressIdx = (
                computeLiveStressIndex(
                    pupilDelta = eye.pupilBaselineDeltaPercent,
                    saccadeVel = eye.saccadeVelocity,
                    browTension = facial.browTension,
                    lipCompression = facial.lipCompression,
                    voice = effectiveVoice
                ) + bleBonus
                ).coerceIn(0, 100)
            if (state.playbookRunnerState.isActive && eye.faceDetected) {
                synchronized(accumulatorLock) {
                    if (playbookStepStressSamples.size < 240) {
                        playbookStepStressSamples.add(stressIdx)
                    }
                }
            }
            val effectiveStress = updateSmoothedStress(stressIdx, state.scanPhase, eye.faceDetected)
            val observations = buildLiveAiObservations(eye, facial, effectiveVoice)
            val probable = computeProbableOutcome(effectiveStress, eye.faceDetected, state.scanPhase)
            val updatedSeries = maybeAppendSeries(
                current = state.telemetry.series,
                pupilDelta = eye.pupilBaselineDeltaPercent,
                voice = effectiveVoice,
                opticalWave = facial.opticalBreathWave
            )
            val updatedTelemetry = state.telemetry.copy(
                eye = eye,
                facial = facial,
                combinedBreathBpm = combinedBreath,
                compositeStressIndex = stressIdx,
                liveObservations = observations,
                probableOutcomeLabel = probable.label,
                probableTruthPercent = probable.truthPercent,
                probableLiePercent = probable.liePercent,
                bystanderAudioSuppressed = bystanderSuppressed,
                audioGateReason = gateDecision.second,
                series = updatedSeries
            )
            if (state.scanPhase == ScanPhase.SCANNING && eye.faceDetected && probable.liePercent >= 66) {
                voiceBriefingSpeaker.announceDeceptionSpike(
                    liePercent = probable.liePercent,
                    primaryCue = observations.firstOrNull().orEmpty()
                )
            }
            val nowMs = System.currentTimeMillis()
            val updatedLatency = latencyChronometer.onTelemetryTick(
                eye = eye,
                facial = facial,
                voice = effectiveVoice,
                bystanderAudioSuppressed = bystanderSuppressed,
                nowMs = nowMs
            )
            val updatedHeatmap = BiometricHeatmapZones.fromTelemetry(eye, facial)
            val updatedFollowUps = if (nowMs - lastFollowUpRefreshMs >= 1_500L) {
                lastFollowUpRefreshMs = nowMs
                FollowUpQuestionGenerator.generateLiveFollowUps(
                    currentQuestion = state.questionText,
                    telemetry = updatedTelemetry,
                    identifiedSubject = state.activeIdentifiedSubject,
                    dossier = state.activeSubjectDossier
                )
            } else {
                state.liveFollowUps
            }
            val updatedCoach = if (
                !state.isSharpeningCoach &&
                nowMs >= coachDismissedUntilMs &&
                nowMs - lastCoachEvalMs >= 2_500L &&
                state.scanPhase != ScanPhase.CALIBRATING
            ) {
                lastCoachEvalMs = nowMs
                val detected = FollowUpQuestionGenerator.detectDiscrepancyCoachSuggestion(
                    currentQuestion = state.questionText,
                    telemetry = updatedTelemetry,
                    identifiedSubject = state.activeIdentifiedSubject,
                    dossier = state.activeSubjectDossier,
                    isBaselineCalibrated = state.baseline.isCalibrated
                )
                detected ?: state.liveCoachSuggestion?.takeIf { nowMs - it.triggeredAtMs < 7_000L }
            } else {
                state.liveCoachSuggestion
            }
            val refreshedProbe = state.activeSpotProbe?.let { existingProbe ->
                AiVisionSpotInspector.inspectSpot(
                    normX = existingProbe.normX,
                    normY = existingProbe.normY,
                    telemetry = updatedTelemetry,
                    identifiedSubject = state.activeIdentifiedSubject
                )
            }
            state.copy(
                telemetry = updatedTelemetry,
                heatmapZones = updatedHeatmap,
                latencyState = updatedLatency,
                liveFollowUps = updatedFollowUps,
                liveCoachSuggestion = updatedCoach,
                activeSpotProbe = refreshedProbe,
                targetLockEnabled = eye.isTargetLocked || state.targetLockEnabled,
                lockedTargetTrackingId = if (eye.isTargetLocked) eye.activeTrackingId else state.lockedTargetTrackingId
            )
        }
    }

    internal fun onVoiceTelemetry(voice: VoiceBreathTelemetry) {
        val currentState = _uiState.value
        val phase = currentState.scanPhase
        val curEye = currentState.telemetry.eye
        val curFacial = currentState.telemetry.facial

        // Idea 5: Voiceprint Lock + Lip-Sync Speaker Verification
        val targetLipsActive = curEye.faceDetected &&
            !curEye.isTargetOccluded &&
            (curEye.lockedTargetSpeakingLikely ||
                (curEye.detectedFaces.size <= 1 &&
                    (curFacial.lipArticulationRate >= 0.45f || curFacial.lipAperture >= 0.14f)))

        val nowVoiceMs = System.currentTimeMillis()
        val vpState = voiceprintTracker.processAudioFrame(
            frameVector = voice.voiceFrameVector,
            isVoiceActive = voice.isVoiceDetected,
            isTargetLocked = curEye.isTargetLocked || currentState.targetLockEnabled,
            lockedTargetSpeakingLikely = targetLipsActive,
            bystanderSpeakingDetected = curEye.bystanderSpeakingDetected,
            isTargetOccluded = curEye.isTargetOccluded,
            nowMs = nowVoiceMs
        )

        val gateDecision = evaluateAudioGate(curEye, voice, vpState)
        val bystanderSuppressed = gateDecision.first

        // Idea 2: Automatic speech-pause segmentation bookmark during active scan
        if (phase == ScanPhase.SCANNING && !bystanderSuppressed) {
            if (voice.isVoiceDetected) {
                if (currentState.autoBookmarkPausesEnabled &&
                    hadSpeechBeforePause &&
                    lastSpeechActiveMs > 0L &&
                    (nowVoiceMs - lastSpeechActiveMs) >= AUTO_PAUSE_SILENCE_MS &&
                    (nowVoiceMs - lastAutoBookmarkMs) >= AUTO_BOOKMARK_MIN_GAP_MS
                ) {
                    lastAutoBookmarkMs = nowVoiceMs
                    markQuestionBookmark(isAutoPause = true)
                }
                lastSpeechActiveMs = nowVoiceMs
                hadSpeechBeforePause = true
            }
        }

        if (!bystanderSuppressed) {
            synchronized(accumulatorLock) {
                if (phase == ScanPhase.CALIBRATING) {
                    if (voice.pitchHz > 60f) calVoicePitches.add(voice.pitchHz)
                    if (voice.acousticBreathRateBpm > 0f) calBreathRates.add(voice.acousticBreathRateBpm)
                } else if (phase == ScanPhase.SCANNING) {
                    if (voice.pitchHz > 60f) scanVoicePitches.add(voice.pitchHz)
                    if (abs(voice.pitchDeltaPercent) > abs(scanPeakPitchDelta)) {
                        scanPeakPitchDelta = voice.pitchDeltaPercent
                    }
                    if (voice.vocalJitterPercent > 0f) scanVocalJitters.add(voice.vocalJitterPercent)
                    if (voice.spectralTension > scanPeakSpectralTension) {
                        scanPeakSpectralTension = voice.spectralTension
                    }
                    if (voice.acousticBreathRateBpm > 0f) scanBreathRates.add(voice.acousticBreathRateBpm)
                    if (voice.breathIrregularity > scanPeakBreathIrreg) {
                        scanPeakBreathIrreg = voice.breathIrregularity
                    }
                }
            }
        }

        _uiState.update { state ->
            val eye = state.telemetry.eye
            val facial = state.telemetry.facial
            val decision = evaluateAudioGate(eye, voice, vpState)
            val gated = decision.first
            val effectiveVoice = if (gated) {
                voice.copy(
                    isVoiceDetected = false,
                    pitchDeltaPercent = 0f,
                    vocalJitterPercent = 0f,
                    spectralTension = 0f
                )
            } else {
                voice
            }
            val combinedBreath = fuseBreathRate(
                opticalBpm = facial.opticalBreathRateBpm,
                acousticBpm = effectiveVoice.acousticBreathRateBpm
            )
            val bleBonus = state.bleSensorState.reading.computeAutonomicStressBonus()
            val stressIdx = (
                computeLiveStressIndex(
                    pupilDelta = eye.pupilBaselineDeltaPercent,
                    saccadeVel = eye.saccadeVelocity,
                    browTension = facial.browTension,
                    lipCompression = facial.lipCompression,
                    voice = effectiveVoice
                ) + bleBonus
                ).coerceIn(0, 100)
            val effectiveStress = updateSmoothedStress(stressIdx, state.scanPhase, eye.faceDetected)
            val observations = buildLiveAiObservations(eye, facial, effectiveVoice)
            val probable = computeProbableOutcome(effectiveStress, eye.faceDetected, state.scanPhase)
            val updatedSeries = maybeAppendSeries(
                current = state.telemetry.series,
                pupilDelta = eye.pupilBaselineDeltaPercent,
                voice = effectiveVoice,
                opticalWave = facial.opticalBreathWave
            )
            val updatedLatency = latencyChronometer.onTelemetryTick(
                eye = eye,
                facial = facial,
                voice = effectiveVoice,
                bystanderAudioSuppressed = gated,
                nowMs = nowVoiceMs
            )
            state.copy(
                latencyState = updatedLatency,
                telemetry = state.telemetry.copy(
                    voice = voice,
                    voiceprint = vpState,
                    combinedBreathBpm = combinedBreath,
                    compositeStressIndex = stressIdx,
                    liveObservations = observations,
                    probableOutcomeLabel = probable.label,
                    probableTruthPercent = probable.truthPercent,
                    probableLiePercent = probable.liePercent,
                    bystanderAudioSuppressed = gated,
                    audioGateReason = decision.second,
                    series = updatedSeries
                )
            )
        }
    }

    internal fun shouldSuppressBystanderAudio(
        eye: EyeTelemetry,
        voice: VoiceBreathTelemetry
    ): Boolean = shouldSuppressBystanderAudio(eye, voice, VoiceprintState())

    internal fun shouldSuppressBystanderAudio(
        eye: EyeTelemetry,
        voice: VoiceBreathTelemetry,
        voiceprint: VoiceprintState
    ): Boolean = evaluateAudioGate(eye, voice, voiceprint).first

    private fun evaluateAudioGate(
        eye: EyeTelemetry,
        voice: VoiceBreathTelemetry,
        voiceprint: VoiceprintState
    ): Pair<Boolean, String> {
        if (!voice.isVoiceDetected) return false to ""
        if (voiceprint.isLocked && voiceprint.status == VoiceprintStatus.MISMATCH) {
            return true to "Voiceprint mismatch (${voiceprint.matchPercent}%) — non-target speaker gated"
        }
        if (eye.isTargetOccluded) {
            if (voiceprint.isLocked && voiceprint.status == VoiceprintStatus.OFF_AXIS_HOLD) {
                return false to "Voiceprint hold (${voiceprint.matchPercent}%) — target speaking off-axis"
            }
            return true to "Locked target occluded — audio muted"
        }
        val multiFaceBystander = eye.detectedFaces.size > 1 &&
            eye.bystanderSpeakingDetected &&
            !eye.lockedTargetSpeakingLikely &&
            eye.isTargetLocked
        if (multiFaceBystander) {
            if (voiceprint.isLocked && voiceprint.status == VoiceprintStatus.LOCKED && voiceprint.matchPercent >= 80) {
                return false to "Voiceprint verified (${voiceprint.matchPercent}%) override"
            }
            return true to "Bystander lip-motion detected — audio gated"
        }
        return false to ""
    }

    private fun updateSmoothedStress(
        rawStress: Int,
        scanPhase: ScanPhase,
        faceDetected: Boolean
    ): Int {
        if (!faceDetected) return rawStress.coerceIn(0, 100)
        val clamped = rawStress.coerceIn(0, 100).toFloat()
        val alpha = if (scanPhase == ScanPhase.SCANNING) 0.14f else 0.28f
        val prev = smoothedLiveStress
        val next = if (prev < 0f) clamped else (prev * (1f - alpha) + clamped * alpha)
        smoothedLiveStress = next
        return next.toInt().coerceIn(0, 100)
    }

    private fun fuseBreathRate(opticalBpm: Float, acousticBpm: Float): Float {
        return when {
            opticalBpm > 0f && acousticBpm > 0f -> (opticalBpm * 0.55f) + (acousticBpm * 0.45f)
            opticalBpm > 0f -> opticalBpm
            acousticBpm > 0f -> acousticBpm
            else -> 0f
        }
    }

    internal fun computeLiveStressIndex(
        pupilDelta: Float,
        saccadeVel: Float,
        browTension: Float,
        lipCompression: Float,
        voice: VoiceBreathTelemetry
    ): Int {
        val pupilScore = (abs(pupilDelta) / 18f).coerceIn(0f, 1f) * 30f
        val gazeScore = (saccadeVel / 5.5f).coerceIn(0f, 1f) * 18f
        val microScore = ((browTension + lipCompression) / 2f).coerceIn(0f, 1f) * 22f
        val voiceScore = (
            (abs(voice.pitchDeltaPercent) / 22f).coerceIn(0f, 1f) * 0.5f +
                (voice.vocalJitterPercent / 12f).coerceIn(0f, 1f) * 0.3f +
                voice.spectralTension * 0.2f
            ) * 30f
        return (pupilScore + gazeScore + microScore + voiceScore).toInt().coerceIn(0, 100)
    }

    private fun maybeAppendSeries(
        current: List<TelemetrySeriesPoint>,
        pupilDelta: Float,
        voice: VoiceBreathTelemetry,
        opticalWave: Float
    ): List<TelemetrySeriesPoint> {
        val now = System.currentTimeMillis()
        if (!pendingBookmarkPin && now - lastSeriesPushMs < 110L) return current
        lastSeriesPushMs = now
        val pinHere = pendingBookmarkPin
        if (pinHere) pendingBookmarkPin = false

        val pupilNorm = (pupilDelta / 20f).coerceIn(-1f, 1f)
        val voiceNorm = if (voice.isVoiceDetected) {
            ((voice.spectralTension * 1.4f) - 0.2f).coerceIn(-1f, 1f)
        } else {
            ((voice.energyDb + 65f) / 65f - 0.5f).coerceIn(-0.4f, 0.4f)
        }
        val breathNorm = if (abs(opticalWave) > 0.02f) {
            opticalWave.coerceIn(-1f, 1f)
        } else {
            (voice.breathIrregularity * 2f - 0.4f).coerceIn(-1f, 1f)
        }

        val next = current.drop(1) + TelemetrySeriesPoint(
            pupilDeltaNorm = pupilNorm,
            voiceStrainNorm = voiceNorm,
            breathWaveNorm = breathNorm,
            isBookmarked = pinHere
        )
        return next
    }

    override fun onCleared() {
        super.onCleared()
        phaseJob?.cancel()
        analysisJob?.cancel()
        lookupJob?.cancel()
        faceSearchJob?.cancel()
        coachSharpenJob?.cancel()
        momentCompareJob?.cancel()
        claimRadarAiJob?.cancel()
        crossCompareJob?.cancel()
        bleSensorManager?.release()
        voiceAnalyzer.stop()
        facialAnalyzer.close()
        soundPlayer.release()
        voiceBriefingSpeaker.release()
        synchronized(accumulatorLock) {
            capturedBaselineFace = null
            capturedResponseFace = null
            capturedEyeStrip = null
            capturedLipCrops.clear()
            scanMomentTimeline.clear()
            playbookStepStressSamples.clear()
        }
        latestLiveFaceBitmap = null
    }
}

internal data class LiveProbableOutcome(
    val label: String,
    val truthPercent: Int,
    val liePercent: Int
)

internal fun buildLiveAiObservations(
    eye: EyeTelemetry,
    facial: FacialMicroTelemetry,
    voice: VoiceBreathTelemetry
): List<String> {
    if (!eye.faceDetected) {
        return listOf("Scanning for subject face…")
    }
    val items = mutableListOf<String>()
    val pupilDelta = eye.pupilBaselineDeltaPercent.takeIf { it.isFinite() } ?: 0f
    val saccadeVel = eye.saccadeVelocity.takeIf { it.isFinite() } ?: 0f
    val brow = facial.browTension.takeIf { it.isFinite() } ?: 0f
    val lipComp = facial.lipCompression.takeIf { it.isFinite() } ?: 0f
    val mouthAsym = facial.mouthAsymmetry.takeIf { it.isFinite() } ?: 0f
    val headTremor = facial.headMicroTremor.takeIf { it.isFinite() } ?: 0f
    val pitchDelta = voice.pitchDeltaPercent.takeIf { it.isFinite() } ?: 0f
    val jitter = voice.vocalJitterPercent.takeIf { it.isFinite() } ?: 0f

    if (pupilDelta >= 7f) {
        items.add("Pupil Dilation +${pupilDelta.toInt()}%")
    } else if (pupilDelta <= -7f) {
        items.add("Pupil Constriction ${pupilDelta.toInt()}%")
    }
    if (eye.gazeZone.isNotBlank() && !eye.gazeZone.equals("Center", ignoreCase = true)) {
        items.add("Gaze Averted ${eye.gazeZone}")
    }
    if (saccadeVel >= 2.2f) {
        items.add("Rapid Eye Shifts")
    }
    if (brow >= 0.48f) {
        items.add("Brow Furrow (AU4)")
    }
    if (lipComp >= 0.48f) {
        items.add("Lip Press (AU24)")
    }
    if (mouthAsym >= 0.22f) {
        items.add("Asymmetric Mouth (AU14)")
    }
    if (headTremor >= 0.35f) {
        items.add("Head Micro-Tremor")
    }
    if (abs(pitchDelta) >= 10f && voice.isVoiceDetected) {
        val sign = if (pitchDelta > 0f) "+" else ""
        items.add("Voice Pitch $sign${pitchDelta.toInt()}%")
    }
    if (jitter >= 5.5f && voice.isVoiceDetected) {
        items.add("Vocal Tremor")
    }
    if (items.isEmpty()) {
        items.add("Steady Gaze")
        items.add("Calm Baseline")
    }
    val viseme = facial.visemeState.trim()
    if (viseme.isNotBlank() && !viseme.equals("REST", ignoreCase = true) && items.size < 4) {
        items.add("Lips: $viseme")
    }
    return items.take(4)
}

internal fun computeProbableOutcome(
    stressIndex: Int,
    faceDetected: Boolean,
    scanPhase: ScanPhase
): LiveProbableOutcome {
    if (!faceDetected) {
        return LiveProbableOutcome(
            label = "Awaiting Face Lock",
            truthPercent = 50,
            liePercent = 50
        )
    }
    if (scanPhase == ScanPhase.CALIBRATING) {
        return LiveProbableOutcome(
            label = "Calibrating Baseline",
            truthPercent = 50,
            liePercent = 50
        )
    }
    val clampedStress = stressIndex.coerceIn(0, 100)
    val liePct = (12f + clampedStress * 0.78f).toInt().coerceIn(8, 92)
    val truthPct = 100 - liePct
    val label = when {
        liePct >= 66 -> "Likely Deceptive"
        liePct >= 50 -> "Elevated Stress"
        liePct >= 34 -> "Mild Cognitive Load"
        else -> "Likely Truthful"
    }
    return LiveProbableOutcome(
        label = label,
        truthPercent = truthPct,
        liePercent = liePct
    )
}
