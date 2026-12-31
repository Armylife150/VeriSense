package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.LocalAiSecondOpinion
import com.example.model.ActiveIdentifiedSubject
import com.example.model.AiCueAnalysisReport
import com.example.model.AiFeedbackRule
import com.example.model.AiReportUiState
import com.example.model.CrossInterviewComparisonState
import com.example.model.EvidenceMediaType
import com.example.model.FactualEstimateItem
import com.example.model.InvestigationStatus
import com.example.model.ModalityBreakdown
import com.example.model.MomentComparisonUiState
import com.example.model.ScanMomentSnapshot
import com.example.sensors.ForensicPdfExporter
import com.example.sensors.ResponseLatencyChronometer
import com.example.sensors.SubjectDossierProfile
import com.example.ui.components.AiCoachFeedbackCard
import com.example.ui.components.CrossInterviewCompareLab
import com.example.ui.components.DetailedInvestigationLogCard
import com.example.ui.components.EvidenceMediaSection
import com.example.ui.components.FuturisticBackdrop
import com.example.ui.components.HoloButtonShape
import com.example.ui.components.HoloCardShape
import com.example.ui.components.HoloPanel
import com.example.ui.components.PostScanMomentReplayCard
import com.example.ui.components.ReportBleBiometricCard
import com.example.ui.components.ReportClaimTimelineCard
import com.example.ui.components.ReportPlaybookCqtSummaryCard
import com.example.ui.components.StressIndexArcGauge
import com.example.ui.components.TimelineSeekRequest
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.viewmodel.VeriSenseUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ReportScreen(
    uiState: VeriSenseUiState,
    onSelectReport: (String) -> Unit,
    onDeleteReport: (String) -> Unit,
    onSaveInvestigation: (report: AiCueAnalysisReport, title: String, subjectName: String, notes: String, status: InvestigationStatus) -> Unit,
    onOpenInvestigations: () -> Unit,
    onDismissStatusMessage: () -> Unit,
    onNavigateToScanner: () -> Unit,
    modifier: Modifier = Modifier,
    onSubmitAiCorrection: (report: AiCueAnalysisReport?, correctionText: String) -> Unit = { _, _ -> },
    onDeleteLearnedRule: (String) -> Unit = {},
    onIdentifySubject: (AiCueAnalysisReport) -> Unit = {},
    onSpeakBriefing: (AiCueAnalysisReport) -> Unit = {},
    onAskFollowUp: (String) -> Unit = {},
    onCompareReportMoment: (AiCueAnalysisReport, ScanMomentSnapshot) -> Unit = { _, _ -> },
    onCompareTwoReports: (AiCueAnalysisReport, AiCueAnalysisReport) -> Unit = { _, _ -> }
) {
    FuturisticBackdrop(
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
        when (val reportState = uiState.aiReportState) {
            is AiReportUiState.Idle -> {
                EmptyReportView(
                    cloudSyncError = uiState.cloudSyncError,
                    learnedRules = uiState.learnedAiRules,
                    isCoachingAi = uiState.isCoachingAi,
                    lastAiCoachReply = uiState.lastAiCoachReply,
                    aiCoachError = uiState.aiCoachError,
                    onSubmitAiCorrection = { text -> onSubmitAiCorrection(null, text) },
                    onDeleteLearnedRule = onDeleteLearnedRule,
                    onNavigateToScanner = onNavigateToScanner
                )
            }

            is AiReportUiState.Loading -> {
                AnalyzingProgressView(statusText = "Uploading face, eye crop & voice audio to Gemini AI…")
            }

            is AiReportUiState.Streaming -> {
                AnalyzingProgressView(statusText = reportState.progressNote)
            }

            is AiReportUiState.Error -> {
                ErrorReportView(
                    message = reportState.message,
                    onBackToScanner = onNavigateToScanner
                )
            }

            is AiReportUiState.Success -> {
                ReportDetailContent(
                    report = reportState.report,
                    sessionReports = uiState.sessionReports,
                    selectedReportId = uiState.selectedReportId,
                    cloudSyncError = uiState.cloudSyncError,
                    statusMessage = uiState.investigationStatusMessage,
                    learnedRules = uiState.learnedAiRules,
                    localCoPilotOpinion = uiState.lastLocalCoPilotOpinion,
                    isCoachingAi = uiState.isCoachingAi,
                    lastAiCoachReply = uiState.lastAiCoachReply,
                    aiCoachError = uiState.aiCoachError,
                    activeIdentifiedSubject = uiState.activeIdentifiedSubject,
                    activeSubjectDossier = uiState.activeSubjectDossier,
                    momentComparisonState = uiState.momentComparisonState,
                    crossInterviewComparisonState = uiState.crossInterviewComparisonState,
                    onSelectReport = onSelectReport,
                    onDeleteReport = onDeleteReport,
                    onSaveInvestigation = onSaveInvestigation,
                    onOpenInvestigations = onOpenInvestigations,
                    onDismissStatusMessage = onDismissStatusMessage,
                    onSubmitAiCorrection = { text -> onSubmitAiCorrection(reportState.report, text) },
                    onDeleteLearnedRule = onDeleteLearnedRule,
                    onIdentifySubject = { onIdentifySubject(reportState.report) },
                    onSpeakBriefing = { onSpeakBriefing(reportState.report) },
                    onAskFollowUp = onAskFollowUp,
                    onCompareMoment = { moment -> onCompareReportMoment(reportState.report, moment) },
                    onCompareTwoReports = onCompareTwoReports,
                    onNewScan = onNavigateToScanner
                )
            }
        }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportDetailContent(
    report: AiCueAnalysisReport,
    sessionReports: List<AiCueAnalysisReport>,
    selectedReportId: String?,
    cloudSyncError: String?,
    statusMessage: String?,
    learnedRules: List<AiFeedbackRule>,
    localCoPilotOpinion: LocalAiSecondOpinion?,
    isCoachingAi: Boolean,
    lastAiCoachReply: String?,
    aiCoachError: String?,
    activeIdentifiedSubject: ActiveIdentifiedSubject? = null,
    activeSubjectDossier: SubjectDossierProfile? = null,
    momentComparisonState: MomentComparisonUiState = MomentComparisonUiState.Idle,
    crossInterviewComparisonState: CrossInterviewComparisonState = CrossInterviewComparisonState.Idle,
    onSelectReport: (String) -> Unit,
    onDeleteReport: (String) -> Unit,
    onSaveInvestigation: (report: AiCueAnalysisReport, title: String, subjectName: String, notes: String, status: InvestigationStatus) -> Unit,
    onOpenInvestigations: () -> Unit,
    onDismissStatusMessage: () -> Unit,
    onSubmitAiCorrection: (String) -> Unit,
    onDeleteLearnedRule: (String) -> Unit,
    onIdentifySubject: () -> Unit = {},
    onSpeakBriefing: () -> Unit = {},
    onAskFollowUp: (String) -> Unit = {},
    onCompareMoment: (ScanMomentSnapshot) -> Unit = {},
    onCompareTwoReports: (AiCueAnalysisReport, AiCueAnalysisReport) -> Unit = { _, _ -> },
    onNewScan: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    var showSaveDialog by rememberSaveable(report.id) { mutableStateOf(false) }
    var seekRequest by remember(report.id) { mutableStateOf<TimelineSeekRequest?>(null) }
    var isExportingPdf by remember(report.id) { mutableStateOf(false) }
    var pdfExportFeedback by remember(report.id) { mutableStateOf<String?>(null) }
    val hasSeekableMedia = report.mediaFileName.isNotBlank() && report.mediaType != EvidenceMediaType.NONE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (localCoPilotOpinion != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = EmeraldSignal.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dual_ai_copilot_banner")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "DUAL-AI COLLABORATION • ${localCoPilotOpinion.sourceLabel.uppercase()} + GEMINI",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSignal
                    )
                    Text(
                        text = "Local AI Estimate: Truth ${localCoPilotOpinion.truthLikelihoodPercent}% / Lie ${localCoPilotOpinion.lieLikelihoodPercent}% • ${localCoPilotOpinion.summary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        // Header + Session History Switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI Multimodal Report",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${timeFormat.format(Date(report.timestampMs))} • " +
                        if (report.calibrationUsed) "CALIBRATED BASELINE" else "UNSCALED BASELINE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (report.calibrationUsed) EmeraldSignal else AmberCaution
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { onDeleteReport(report.id) },
                    modifier = Modifier.testTag("delete_report_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.delete_report),
                        tint = CrimsonAlert
                    )
                }
                Button(
                    onClick = onNewScan,
                    modifier = Modifier.testTag("new_scan_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Scan", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Quick Actions: Save Dossier + AI Social/Person Lookup
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { showSaveDialog = true },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_investigation_button"),
                shape = HoloButtonShape,
                border = BorderStroke(1.2.dp, CyberMagenta.copy(alpha = 0.85f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CyberMagenta.copy(alpha = 0.12f),
                    contentColor = CyberMagenta
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.BookmarkAdd,
                    contentDescription = null,
                    tint = CyberMagenta,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Save Case",
                    style = MaterialTheme.typography.labelLarge,
                    color = CyberMagenta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onIdentifySubject,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("report_subject_lookup_button"),
                shape = HoloButtonShape,
                border = BorderStroke(1.2.dp, CyanPulse.copy(alpha = 0.85f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CyanPulse.copy(alpha = 0.12f),
                    contentColor = CyanPulse
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonSearch,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Find Person",
                    style = MaterialTheme.typography.labelLarge,
                    color = CyanPulse,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Row 2 Quick Actions: J.A.R.V.I.S. Spoken Voice Briefing + One-Tap Forensic PDF Dossier Export
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSpeakBriefing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("speak_verdict_briefing_button"),
                shape = HoloButtonShape,
                border = BorderStroke(1.2.dp, EmeraldSignal.copy(alpha = 0.8f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = EmeraldSignal.copy(alpha = 0.12f),
                    contentColor = EmeraldSignal
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = EmeraldSignal,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Speak Briefing",
                    style = MaterialTheme.typography.labelLarge,
                    color = EmeraldSignal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = {
                    if (!isExportingPdf) {
                        isExportingPdf = true
                        pdfExportFeedback = null
                        scope.launch {
                            try {
                                val pdfFile = withContext(Dispatchers.IO) {
                                    ForensicPdfExporter.generateDossierPdf(
                                        context = context,
                                        report = report,
                                        identifiedSubject = activeIdentifiedSubject,
                                        subjectDossier = activeSubjectDossier
                                    )
                                }
                                val shareIntent = ForensicPdfExporter.buildSharePdfIntent(
                                    context = context,
                                    pdfFile = pdfFile,
                                    reportTitle = activeIdentifiedSubject?.fullName ?: report.question
                                )
                                context.startActivity(shareIntent)
                                pdfExportFeedback = "PDF Dossier ready: ${pdfFile.name}"
                            } catch (e: Exception) {
                                pdfExportFeedback = "Unable to export PDF: ${e.localizedMessage ?: "share sheet unavailable"}"
                            } finally {
                                isExportingPdf = false
                            }
                        }
                    }
                },
                enabled = !isExportingPdf,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("export_pdf_dossier_button"),
                shape = HoloButtonShape,
                border = BorderStroke(1.2.dp, AmberCaution.copy(alpha = 0.85f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = AmberCaution.copy(alpha = 0.12f),
                    contentColor = AmberCaution
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.PictureAsPdf,
                    contentDescription = null,
                    tint = AmberCaution,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isExportingPdf) "Building PDF…" else "Export PDF",
                    style = MaterialTheme.typography.labelLarge,
                    color = AmberCaution,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val feedbackText = pdfExportFeedback
        if (!feedbackText.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pdf_export_status_banner"),
                shape = RoundedCornerShape(10.dp),
                color = CyanPulse.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f))
            ) {
                Text(
                    text = feedbackText,
                    style = MaterialTheme.typography.bodySmall,
                    color = CyanPulse,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (statusMessage != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = HoloCardShape,
                color = EmeraldSignal.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BookmarkAdded,
                            contentDescription = null,
                            tint = EmeraldSignal,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldSignal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = {
                            onDismissStatusMessage()
                            onOpenInvestigations()
                        }
                    ) {
                        Text("View Cases", style = MaterialTheme.typography.labelSmall, color = CyanPulse)
                    }
                }
            }
        }

        if (showSaveDialog) {
            SaveInvestigationDialog(
                dialogTitle = "Save Investigation Dossier",
                initialTitle = report.question.take(60),
                initialSubject = activeIdentifiedSubject?.fullName.orEmpty(),
                initialNotes = "",
                initialStatus = InvestigationStatus.OPEN,
                initialQuestion = report.question,
                showQuestionField = false,
                previewReport = report,
                onDismiss = { showSaveDialog = false },
                onConfirm = { title, subject, notes, status, _ ->
                    onSaveInvestigation(report, title, subject, notes, status)
                    showSaveDialog = false
                }
            )
        }

        if (cloudSyncError != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = AmberCaution.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = "Cloud sync notice",
                        tint = AmberCaution,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = cloudSyncError,
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberCaution
                    )
                }
            }
        }

        if (sessionReports.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sessionReports.forEachIndexed { idx, item ->
                    FilterChip(
                        selected = item.id == selectedReportId,
                        onClick = { onSelectReport(item.id) },
                        label = {
                            Text(
                                text = "Scan #${sessionReports.size - idx} (${item.truthLikelihoodPercent}% T / ${item.lieLikelihoodPercent}% L)",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPulse.copy(alpha = 0.2f),
                            selectedLabelColor = CyanPulse
                        )
                    )
                }
            }
        }

        // Question Context Banner
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianElevated,
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "EVALUATED QUESTION / STATEMENT",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "“${report.question}”",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Truth % vs. Lie % Primary Verdict Panel + Composite Arc Gauge
        HoloPanel(
            modifier = Modifier.fillMaxWidth(),
            accent = if (report.lieLikelihoodPercent >= 55) CrimsonAlert else EmeraldSignal,
            contentPadding = 18.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TruthVsLieSplitMeter(
                    truthPercent = report.truthLikelihoodPercent,
                    liePercent = report.lieLikelihoodPercent
                )

                HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))

                StressIndexArcGauge(
                    score = report.stressDeceptionIndex,
                    verdictBand = report.verdictBand
                )

                Text(
                    text = report.executiveSummary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianElevated,
                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Science,
                            contentDescription = null,
                            tint = CyanPulse,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = report.confidenceNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Cross-Session Contradiction Alert (if Gemini detected story drift vs prior scans)
        if (report.contradictionAlert.isNotBlank()) {
            HoloPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contradiction_alert_card"),
                accent = CrimsonAlert,
                contentPadding = 14.dp
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = "Cross-session contradiction warning",
                        tint = CrimsonAlert,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "CROSS-SESSION CONTRADICTION ALERT",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonAlert
                        )
                        Text(
                            text = report.contradictionAlert,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Archived Evidence Video / Live Scan Audio & Snapshot Replay + Interactive Red-Flag Timeline
        EvidenceMediaSection(
            mediaType = report.mediaType,
            mediaFileName = report.mediaFileName,
            snapshotFileName = report.snapshotFileName,
            detailedLog = report.detailedLog,
            seekRequest = seekRequest
        )

        // Idea 3: Interactive Post-Scan Moment Replay (synchronized spike timeline + Moment vs. Baseline AI compare)
        if (report.momentTimeline.isNotEmpty()) {
            PostScanMomentReplayCard(
                report = report,
                comparisonState = momentComparisonState,
                hasPlayableMedia = hasSeekableMedia,
                onSeekToMs = { targetMs -> seekRequest = TimelineSeekRequest(targetMs.coerceAtLeast(0L).toInt()) },
                onCompareMomentWithAi = onCompareMoment
            )
        }

        // Idea 2: Question-Synced Timeline Bookmarks strip
        if (report.questionBookmarks.isNotEmpty()) {
            HoloPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_question_bookmarks_card"),
                accent = AmberCaution,
                contentPadding = 12.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "QUESTION-SYNCED TIMELINE BOOKMARKS (${report.questionBookmarks.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = AmberCaution
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        report.questionBookmarks.forEachIndexed { idx, bm ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    if (hasSeekableMedia) {
                                        seekRequest = TimelineSeekRequest((bm.elapsedSec * 1_000).coerceAtLeast(0))
                                    }
                                },
                                modifier = Modifier.testTag("report_bookmark_chip_$idx"),
                                label = {
                                    Text(
                                        text = "${bm.timestampLabel} • ${bm.questionText.take(28)}${if (bm.isAutoPause) " (Auto)" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ObsidianElevated,
                                    labelColor = AmberCaution
                                )
                            )
                        }
                    }
                }
            }
        }

        // Hardware Bluetooth BLE Cardiovascular Telemetry (Blood Pressure / HR / HRV / SpO2)
        report.bleReading?.takeIf { it.hasAnyMeasurement }?.let { ble ->
            ReportBleBiometricCard(reading = ble)
        }

        // Upgrade 3: CQT Control-vs.-Critical Playbook Summary Card
        report.playbookSummary?.let { pbSummary ->
            ReportPlaybookCqtSummaryCard(summary = pbSummary)
        }

        // Upgrade 2: Response Latency & Cognitive Load Chronometer Summary
        if (report.latencyEvents.isNotEmpty()) {
            HoloPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_latency_summary_card"),
                accent = CyanPulse,
                contentPadding = 12.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val avgMs = report.latencyEvents.map { it.latencyMs }.average().toLong()
                    Text(
                        text = "RESPONSE LATENCY CHRONOMETER (${report.latencyEvents.size} EVENTS • AVG ${ResponseLatencyChronometer.formatSeconds(avgMs)})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = CyanPulse
                    )
                    report.latencyEvents.take(5).forEach { ev ->
                        Text(
                            text = "[${ev.timestampLabel}] ${ResponseLatencyChronometer.formatSeconds(ev.latencyMs)} (${ev.classification.label}) — ${ev.questionText.take(64)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Upgrade 4: Claim Timeline & Contradiction Graph
        if (report.extractedClaims.isNotEmpty() || report.claimClashes.isNotEmpty()) {
            ReportClaimTimelineCard(
                claims = report.extractedClaims,
                clashes = report.claimClashes
            )
        }

        // Detailed AI Q&A Investigation Log (with Jump-to-Timestamp buttons when media is present)
        DetailedInvestigationLogCard(
            questionAsked = report.question,
            subjectResponse = report.subjectResponse,
            detailedLog = report.detailedLog,
            onJumpToTimestampMs = if (hasSeekableMedia) {
                { targetMs -> seekRequest = TimelineSeekRequest(targetMs) }
            } else {
                null
            }
        )

        // J.A.R.V.I.S. Recommended Follow-Up Questions (one-tap load into Live Scanner)
        if (report.followUpQuestions.isNotEmpty()) {
            HoloPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_followup_questions_card"),
                accent = CyanPulse,
                contentPadding = 14.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CyanPulse,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "J.A.R.V.I.S. RECOMMENDED FOLLOW-UP QUESTIONS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CyanPulse
                        )
                    }
                    report.followUpQuestions.take(3).forEachIndexed { idx, followUp ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianElevated,
                            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}. $followUp",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { onAskFollowUp(followUp) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("ask_followup_button_$idx"),
                                    shape = HoloButtonShape,
                                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.7f))
                                ) {
                                    Text(
                                        text = "Ask Next",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = CyanPulse
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Cross-Session Subject Dossier & Personal Baseline History
        if (activeSubjectDossier != null && activeSubjectDossier.scanCount > 0) {
            HoloPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("subject_dossier_history_card"),
                accent = CyberMagenta,
                contentPadding = 14.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.History,
                                contentDescription = null,
                                tint = CyberMagenta,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "SUBJECT DOSSIER // ${activeSubjectDossier.fullName.uppercase(Locale.US)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CyberMagenta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CyberMagenta.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "${activeSubjectDossier.scanCount} SCANS",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberMagenta,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = String.format(
                            Locale.US,
                            "Personal Baseline: Pupil %.2f • Blink %.0f/m • Pitch %.0f Hz • Historical Avg %d%% Truth / %d%% Lie",
                            activeSubjectDossier.avgPupilRatio,
                            activeSubjectDossier.avgBlinkRatePerMin,
                            activeSubjectDossier.avgVoicePitchHz,
                            activeSubjectDossier.avgTruthPercent,
                            activeSubjectDossier.avgLiePercent
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    activeSubjectDossier.statementHistory.take(3).forEachIndexed { idx, rec ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ObsidianVoid.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Session #${activeSubjectDossier.scanCount - idx} • ${rec.verdictBand} (${rec.truthPercent}%T / ${rec.liePercent}%L)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (rec.liePercent >= 55) CrimsonAlert else EmeraldSignal
                                )
                                Text(
                                    text = "Q: ${rec.question}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Factual Estimates & Quantitative Evidence Breakdown
        if (report.factualEstimates.isNotEmpty()) {
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = CyanPulse,
                contentPadding = 16.dp
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Analytics,
                            contentDescription = null,
                            tint = CyanPulse,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "FACTUAL ESTIMATES & SIGNAL EVIDENCE",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPulse
                        )
                    }

                    report.factualEstimates.forEachIndexed { idx, item ->
                        FactualEstimateRow(item)
                        if (idx < report.factualEstimates.lastIndex) {
                            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))
                        }
                    }
                }
            }
        }

        // 4-Modality Deep Breakdown Cards
        Text(
            text = "BIOMETRIC CHANNEL BREAKDOWN",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        ModalityCard(
            title = "Eye Movement & Gaze Dynamics",
            icon = Icons.Filled.RemoveRedEye,
            breakdown = report.eyeMovement
        )
        ModalityCard(
            title = "Pupil Dilation (Optical Pupillometry)",
            icon = Icons.Filled.CenterFocusStrong,
            breakdown = report.pupilDilation
        )
        ModalityCard(
            title = "Minute Facial Micro-Expressions",
            icon = Icons.Filled.FaceRetouchingNatural,
            breakdown = report.microExpressions
        )
        ModalityCard(
            title = "Breathing Cadence & Voice Tone",
            icon = Icons.Filled.GraphicEq,
            breakdown = report.breathingAndVoice
        )

        // Key Cues Flow
        if (report.keyCues.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "OBSERVED KEY CUES",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPulse
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        report.keyCues.forEach { cue ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, ObsidianBorder)
                            ) {
                                Text(
                                    text = cue,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Upgrade 5: Side-by-Side Cross-Interview Comparison Lab
        CrossInterviewCompareLab(
            reports = sessionReports,
            primaryReportId = report.id,
            comparisonState = crossInterviewComparisonState,
            onRunAiDeltaBrief = onCompareTwoReports
        )

        // Interactive AI Coaching & Persistent Mistake Memory Card
        AiCoachFeedbackCard(
            learnedRules = learnedRules,
            isCoachingAi = isCoachingAi,
            lastAiReply = lastAiCoachReply,
            coachError = aiCoachError,
            onSubmitCorrection = onSubmitAiCorrection,
            onDeleteRule = onDeleteLearnedRule
        )

        // Scientific Disclaimer Footer
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.65f))
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.disclaimer_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun TruthVsLieSplitMeter(
    truthPercent: Int,
    liePercent: Int
) {
    val truthFraction by animateFloatAsState(
        targetValue = (truthPercent / 100f).coerceIn(0.04f, 0.96f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 200f),
        label = "truth_fraction"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column {
                Text(
                    text = "ESTIMATED TRUTH",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSignal
                )
                Text(
                    text = "$truthPercent%",
                    style = MaterialTheme.typography.displaySmall,
                    color = EmeraldSignal
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "ESTIMATED LIE",
                    style = MaterialTheme.typography.labelSmall,
                    color = CrimsonAlert
                )
                Text(
                    text = "$liePercent%",
                    style = MaterialTheme.typography.displaySmall,
                    color = CrimsonAlert
                )
            }
        }

        // Split horizontal bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(50))
                .background(ObsidianElevated)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(truthFraction)
                    .background(EmeraldSignal)
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight((1f - truthFraction).coerceAtLeast(0.04f))
                    .background(CrimsonAlert)
            )
        }
    }
}

@Composable
private fun FactualEstimateRow(item: FactualEstimateItem) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.signalCategory,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CyanPulse.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f))
            ) {
                Text(
                    text = item.observedMeasurement,
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPulse,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = item.factualEstimate,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ModalityCard(
    title: String,
    icon: ImageVector,
    breakdown: ModalityBreakdown
) {
    val accent = when {
        breakdown.score >= 70 -> CrimsonAlert
        breakdown.score >= 45 -> AmberCaution
        else -> EmeraldSignal
    }
    HoloPanel(
        modifier = Modifier.fillMaxWidth(),
        accent = accent,
        contentPadding = 14.dp
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = "${breakdown.status.uppercase()} • ${breakdown.score}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { (breakdown.score / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
                color = accent,
                trackColor = ObsidianElevated,
                strokeCap = StrokeCap.Round
            )

            Text(
                text = breakdown.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AnalyzingProgressView(statusText: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CircularProgressIndicator(
                    color = CyanPulse,
                    trackColor = ObsidianElevated,
                    modifier = Modifier.size(52.dp)
                )
                Text(
                    text = "Analyzing Biometric Evidence",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ErrorReportView(
    message: String,
    onBackToScanner: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = "Analysis error",
                    tint = CrimsonAlert,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "AI Analysis Failed",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onBackToScanner,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("error_back_to_scanner_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Text("Return to Live Scanner", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun EmptyReportView(
    cloudSyncError: String?,
    learnedRules: List<AiFeedbackRule>,
    isCoachingAi: Boolean,
    lastAiCoachReply: String?,
    aiCoachError: String?,
    onSubmitAiCorrection: (String) -> Unit,
    onDeleteLearnedRule: (String) -> Unit,
    onNavigateToScanner: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 560.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        HoloPanel(
            modifier = Modifier.fillMaxWidth(),
            accent = CyanPulse,
            contentPadding = 20.dp
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (cloudSyncError != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = AmberCaution.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = cloudSyncError,
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberCaution,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                Image(
                    painter = painterResource(id = R.drawable.img_biometric_hero_1797699687567),
                    contentDescription = "VeriSense biometric analysis preview",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(HoloCardShape),
                    contentScale = ContentScale.Crop
                )
                Text(
                    text = stringResource(R.string.empty_report_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.empty_report_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onNavigateToScanner,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("open_scanner_button"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Text(
                        text = stringResource(R.string.go_to_scanner),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        AiCoachFeedbackCard(
            learnedRules = learnedRules,
            isCoachingAi = isCoachingAi,
            lastAiReply = lastAiCoachReply,
            coachError = aiCoachError,
            onSubmitCorrection = onSubmitAiCorrection,
            onDeleteRule = onDeleteLearnedRule
        )
    }
}
