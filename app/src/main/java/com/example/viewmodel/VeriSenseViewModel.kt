package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.VeriSenseAiRepository
import com.example.audio.MechaSoundEffect
import com.example.audio.MechaSoundEngine
import com.example.audio.SoundPlayer
import com.example.firebase.InvestigationRepository
import com.example.firebase.ScanReportRepository
import com.example.model.AiCueAnalysisReport
import com.example.model.AiReportUiState
import com.example.model.BaselineProfile
import com.example.model.EvidenceMediaType
import com.example.model.InvestigationStatus
import com.example.model.LiveTelemetryState
import com.example.model.SavedInvestigation
import com.example.model.ScanPhase
import com.example.model.ScanWindowSummary
import com.example.model.TelemetrySeriesPoint
import com.example.model.VideoImportMetadata
import com.example.model.VoiceBreathTelemetry
import java.util.UUID
import com.example.sensors.EvidenceMediaStore
import com.example.sensors.FacialOcularAnalyzer
import com.example.sensors.VideoFileAnalyzer
import com.example.sensors.VisionFrameOutput
import com.example.sensors.VoiceBreathAnalyzer
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "VeriSenseViewModel"
private const val CALIBRATION_DURATION_SEC = 5
private const val MAX_SCAN_DURATION_SEC = 10
private const val MAX_QUESTION_LENGTH = 300

enum class AppTab {
    SCANNER,
    VIDEO_IMPORT,
    REPORT,
    INVESTIGATIONS
}

data class VeriSenseUiState(
    val activeTab: AppTab = AppTab.SCANNER,
    val useFrontCamera: Boolean = false,
    val scanPhase: ScanPhase = ScanPhase.READY,
    val phaseSeconds: Int = 0,
    val questionText: String = "",
    val baseline: BaselineProfile = BaselineProfile(),
    val telemetry: LiveTelemetryState = LiveTelemetryState(),
    val aiReportState: AiReportUiState = AiReportUiState.Idle,
    val sessionReports: List<AiCueAnalysisReport> = emptyList(),
    val selectedReportId: String? = null,
    val savedInvestigations: List<SavedInvestigation> = emptyList(),
    val investigationStatusMessage: String? = null,
    val showEyeReticle: Boolean = true,
    val isFullScreenScanner: Boolean = false,
    val importedVideo: VideoImportMetadata? = null,
    val videoQuestionContext: String = "",
    val isLoadingVideoMeta: Boolean = false,
    val cloudSyncError: String? = null,
    val soundEnabled: Boolean = true
)

class VeriSenseViewModel(
    private val aiRepository: VeriSenseAiRepository = VeriSenseAiRepository(),
    private val videoFileAnalyzer: VideoFileAnalyzer = VideoFileAnalyzer(),
    private val reportRepository: ScanReportRepository? = null,
    private val investigationRepository: InvestigationRepository? = null,
    private val evidenceMediaStore: EvidenceMediaStore? = null,
    private val soundPlayer: SoundPlayer = MechaSoundEngine()
) : ViewModel() {

    private val _uiState = MutableStateFlow(VeriSenseUiState())
    val uiState: StateFlow<VeriSenseUiState> = _uiState.asStateFlow()

    val voiceAnalyzer = VoiceBreathAnalyzer(onTelemetry = ::onVoiceTelemetry)
    val facialAnalyzer = FacialOcularAnalyzer(
        isMirrored = false,
        onFrameAnalyzed = ::onVisionOutput
    )

    private var phaseJob: Job? = null
    private var analysisJob: Job? = null
    private var lastSeriesPushMs = 0L

    init {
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
    }

    // Accumulators for calibration and active scan windows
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

    fun toggleSoundEffects() {
        val nextEnabled = !_uiState.value.soundEnabled
        soundPlayer.isEnabled = nextEnabled
        _uiState.update { it.copy(soundEnabled = nextEnabled) }
        if (nextEnabled) {
            soundPlayer.play(MechaSoundEffect.TRANSFORM_EXPAND)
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
        _uiState.update { it.copy(questionText = text.take(MAX_QUESTION_LENGTH)) }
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
                val report = aiRepository.analyzeImportedVideo(payload) { msg ->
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

    fun toggleCameraLens() {
        val nextFront = !_uiState.value.useFrontCamera
        facialAnalyzer.isMirrored = nextFront
        soundPlayer.play(MechaSoundEffect.TRANSFORM_EXPAND)
        _uiState.update { it.copy(useFrontCamera = nextFront) }
    }

    fun toggleEyeReticle() {
        soundPlayer.play(MechaSoundEffect.UI_SHIFT)
        _uiState.update { it.copy(showEyeReticle = !it.showEyeReticle) }
    }

    fun selectReport(reportId: String) {
        val target = _uiState.value.sessionReports.firstOrNull { it.id == reportId } ?: return
        _uiState.update {
            it.copy(
                selectedReportId = reportId,
                aiReportState = AiReportUiState.Success(target)
            )
        }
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

    private suspend fun persistAndDisplayReport(report: AiCueAnalysisReport) {
        soundPlayer.play(
            if (report.lieLikelihoodPercent >= 50) {
                MechaSoundEffect.VERDICT_LIE_ALERT
            } else {
                MechaSoundEffect.VERDICT_TRUTH
            }
        )
        val repo = reportRepository
        if (repo == null) {
            _uiState.update { state ->
                state.copy(
                    scanPhase = ScanPhase.READY,
                    phaseSeconds = 0,
                    aiReportState = AiReportUiState.Success(report),
                    sessionReports = listOf(report) + state.sessionReports,
                    selectedReportId = report.id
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
                cloudSyncError = syncErr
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
        calPupilRatios.clear()
        calBlinkRates.clear()
        calBrowTensions.clear()
        calLipCompressions.clear()
        calVoicePitches.clear()
        calBreathRates.clear()
        capturedBaselineFace = null
        facialAnalyzer.resetWindowCounters()
        facialAnalyzer.requestKeyframeCapture()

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
        val restingPupil = calPupilRatios.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.34f
        val restingBlink = calBlinkRates.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 14f
        val restingBrow = calBrowTensions.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.24f
        val restingLip = calLipCompressions.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.24f
        val restingPitch = calVoicePitches.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 145f
        val restingBreath = calBreathRates.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 14f

        facialAnalyzer.updateBaselinePupilRatio(restingPupil)
        voiceAnalyzer.updateBaselinePitch(restingPitch)
        soundPlayer.play(MechaSoundEffect.CALIBRATION_LOCK)

        val profile = BaselineProfile(
            isCalibrated = true,
            calibratedAtMs = System.currentTimeMillis(),
            restingPupilRatio = restingPupil,
            restingBlinkRatePerMin = restingBlink,
            restingBrowTension = restingBrow,
            restingLipCompression = restingLip,
            restingVoicePitchHz = restingPitch,
            restingBreathRateBpm = restingBreath,
            baselineFaceFrame = capturedBaselineFace
        )

        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.READY,
                phaseSeconds = 0,
                baseline = profile
            )
        }
    }

    fun startLiveScan() {
        if (_uiState.value.scanPhase != ScanPhase.READY) return
        phaseJob?.cancel()
        soundPlayer.play(MechaSoundEffect.SCAN_ENGAGE)
        resetScanAccumulators()
        facialAnalyzer.resetWindowCounters()
        voiceAnalyzer.startRecordingClip()

        _uiState.update {
            it.copy(
                scanPhase = ScanPhase.SCANNING,
                phaseSeconds = 0
            )
        }

        phaseJob = viewModelScope.launch {
            for (sec in 1..MAX_SCAN_DURATION_SEC) {
                delay(1_000L)
                _uiState.update { it.copy(phaseSeconds = sec) }
                // Capture crisp mid-response & late-response face + binocular eye keyframes
                if (sec == 3 || sec == 6) {
                    facialAnalyzer.requestKeyframeCapture()
                }
                // Capture chronological macro lip-reading mouth crops during speech
                if (sec == 1 || sec == 2 || sec == 4 || sec == 5 || sec == 7 || sec == 8) {
                    facialAnalyzer.requestLipFrameCapture()
                }
            }
            stopScanAndAnalyze()
        }
    }

    fun cancelActivePhase() {
        phaseJob?.cancel()
        voiceAnalyzer.stopAndExtractWavClip()
        soundPlayer.play(MechaSoundEffect.POWER_DOWN)
        _uiState.update {
            it.copy(scanPhase = ScanPhase.READY, phaseSeconds = 0)
        }
    }

    fun stopScanAndAnalyze() {
        if (_uiState.value.scanPhase != ScanPhase.SCANNING) return
        phaseJob?.cancel()

        val elapsedSec = _uiState.value.phaseSeconds.coerceAtLeast(1)
        val wavClip = voiceAnalyzer.stopAndExtractWavClip()
        val currentState = _uiState.value
        val eye = currentState.telemetry.eye
        val facial = currentState.telemetry.facial
        val voice = currentState.telemetry.voice

        val summary = ScanWindowSummary(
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
            visemeSequence = synchronized(scanVisemeSequence) { scanVisemeSequence.toList() },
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
            lipCropSequence = synchronized(capturedLipCrops) { capturedLipCrops.toList() },
            recordedAudioWav = wavClip
        )

        // Release references from ViewModel accumulators once packaged for analysis
        capturedResponseFace = null
        capturedEyeStrip = null
        synchronized(capturedLipCrops) { capturedLipCrops.clear() }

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
                val report = aiRepository.analyzeScan(summary) { note ->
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
                persistAndDisplayReport(enrichedReport)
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
        scanPupilRatios.clear()
        scanPeakPupilDelta = 0f
        scanBlinkRates.clear()
        scanGazeZones.clear()
        scanPeakBrow = 0f
        scanPeakLip = 0f
        scanPeakLipAperture = 0f
        scanPeakMouthAsymmetry = 0f
        scanLipArticulationRates.clear()
        synchronized(scanVisemeSequence) { scanVisemeSequence.clear() }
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
        synchronized(capturedLipCrops) { capturedLipCrops.clear() }
    }

    private fun onVisionOutput(output: VisionFrameOutput) {
        val eye = output.eyeTelemetry
        val facial = output.facialTelemetry
        val phase = _uiState.value.scanPhase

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
            synchronized(scanVisemeSequence) {
                val vis = facial.visemeState
                if (vis.isNotBlank() && scanVisemeSequence.size < 12 && scanVisemeSequence.lastOrNull() != vis) {
                    scanVisemeSequence.add(vis)
                }
            }
            scanMicroCues.addAll(facial.activeMicroCues)
            scanHeadTremors.add(facial.headMicroTremor)
            if (facial.opticalBreathRateBpm > 0f) scanBreathRates.add(facial.opticalBreathRateBpm)
            output.capturedFaceBitmap?.let { capturedResponseFace = it }
            output.capturedEyeStripBitmap?.let { capturedEyeStrip = it }
            output.capturedMouthCropBitmap?.let { mouthBmp ->
                synchronized(capturedLipCrops) {
                    if (capturedLipCrops.size < 4) {
                        capturedLipCrops.add(mouthBmp)
                    }
                }
            }
        }

        _uiState.update { state ->
            val combinedBreath = fuseBreathRate(
                opticalBpm = facial.opticalBreathRateBpm,
                acousticBpm = state.telemetry.voice.acousticBreathRateBpm
            )
            val stressIdx = computeLiveStressIndex(
                pupilDelta = eye.pupilBaselineDeltaPercent,
                saccadeVel = eye.saccadeVelocity,
                browTension = facial.browTension,
                lipCompression = facial.lipCompression,
                voice = state.telemetry.voice
            )
            val updatedSeries = maybeAppendSeries(
                current = state.telemetry.series,
                pupilDelta = eye.pupilBaselineDeltaPercent,
                voice = state.telemetry.voice,
                opticalWave = facial.opticalBreathWave
            )
            state.copy(
                telemetry = state.telemetry.copy(
                    eye = eye,
                    facial = facial,
                    combinedBreathBpm = combinedBreath,
                    compositeStressIndex = stressIdx,
                    series = updatedSeries
                )
            )
        }
    }

    private fun onVoiceTelemetry(voice: VoiceBreathTelemetry) {
        val phase = _uiState.value.scanPhase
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

        _uiState.update { state ->
            val eye = state.telemetry.eye
            val facial = state.telemetry.facial
            val combinedBreath = fuseBreathRate(
                opticalBpm = facial.opticalBreathRateBpm,
                acousticBpm = voice.acousticBreathRateBpm
            )
            val stressIdx = computeLiveStressIndex(
                pupilDelta = eye.pupilBaselineDeltaPercent,
                saccadeVel = eye.saccadeVelocity,
                browTension = facial.browTension,
                lipCompression = facial.lipCompression,
                voice = voice
            )
            val updatedSeries = maybeAppendSeries(
                current = state.telemetry.series,
                pupilDelta = eye.pupilBaselineDeltaPercent,
                voice = voice,
                opticalWave = facial.opticalBreathWave
            )
            state.copy(
                telemetry = state.telemetry.copy(
                    voice = voice,
                    combinedBreathBpm = combinedBreath,
                    compositeStressIndex = stressIdx,
                    series = updatedSeries
                )
            )
        }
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
        if (now - lastSeriesPushMs < 110L) return current
        lastSeriesPushMs = now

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
            breathWaveNorm = breathNorm
        )
        return next
    }

    override fun onCleared() {
        super.onCleared()
        phaseJob?.cancel()
        analysisJob?.cancel()
        voiceAnalyzer.stop()
        facialAnalyzer.close()
        soundPlayer.release()
        capturedBaselineFace = null
        capturedResponseFace = null
        capturedEyeStrip = null
        synchronized(capturedLipCrops) { capturedLipCrops.clear() }
    }
}
