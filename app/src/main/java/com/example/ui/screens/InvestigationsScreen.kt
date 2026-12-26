package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HistoryEdu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AiCueAnalysisReport
import com.example.model.EvidenceMediaType
import com.example.model.InvestigationStatus
import com.example.model.SavedInvestigation
import com.example.ui.components.DetailedInvestigationLogCard
import com.example.ui.components.EvidenceMediaSection
import com.example.ui.components.FuturisticBackdrop
import com.example.ui.components.HoloButtonShape
import com.example.ui.components.HoloCardShape
import com.example.ui.components.HoloPanel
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
import com.example.ui.theme.SlateTextSecondary
import com.example.viewmodel.VeriSenseUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun InvestigationsScreen(
    uiState: VeriSenseUiState,
    isSignedIn: Boolean,
    onCreateInvestigation: (title: String, subjectName: String, notes: String, status: InvestigationStatus, question: String) -> Unit,
    onUpdateInvestigation: (id: String, title: String, subjectName: String, notes: String, status: InvestigationStatus) -> Unit,
    onDeleteInvestigation: (String) -> Unit,
    onOpenLinkedReport: (String) -> Unit,
    onDismissStatusMessage: () -> Unit,
    onNavigateToScanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf<InvestigationStatus?>(null) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var editingCase by remember { mutableStateOf<SavedInvestigation?>(null) }
    var inspectedCaseId by rememberSaveable { mutableStateOf<String?>(null) }

    val dateFormatter = remember { SimpleDateFormat("MMM d • HH:mm", Locale.getDefault()) }

    val inspectedCase = remember(uiState.savedInvestigations, inspectedCaseId) {
        inspectedCaseId?.let { id -> uiState.savedInvestigations.firstOrNull { it.id == id } }
    }

    BackHandler(enabled = inspectedCase != null) {
        inspectedCaseId = null
    }

    val filteredCases = remember(uiState.savedInvestigations, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        uiState.savedInvestigations.filter { item ->
            val matchesStatus = selectedFilter == null || item.status == selectedFilter
            val matchesQuery = q.isEmpty() ||
                item.title.lowercase(Locale.getDefault()).contains(q) ||
                item.subjectName.lowercase(Locale.getDefault()).contains(q) ||
                item.question.lowercase(Locale.getDefault()).contains(q) ||
                item.subjectResponse.lowercase(Locale.getDefault()).contains(q) ||
                item.notes.lowercase(Locale.getDefault()).contains(q)
            matchesStatus && matchesQuery
        }
    }

    FuturisticBackdrop(modifier = modifier) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            if (inspectedCase != null) {
                val hasLinkedReport = inspectedCase.linkedReportId.isNotBlank() &&
                    uiState.sessionReports.any { it.id == inspectedCase.linkedReportId }
                InvestigationDossierDetailView(
                    item = inspectedCase,
                    formattedTime = dateFormatter.format(Date(inspectedCase.updatedAtMs)),
                    hasLinkedReport = hasLinkedReport,
                    onBack = { inspectedCaseId = null },
                    onEdit = { editingCase = inspectedCase },
                    onDelete = {
                        onDeleteInvestigation(inspectedCase.id)
                        inspectedCaseId = null
                    },
                    onOpenLinkedReport = { onOpenLinkedReport(inspectedCase.linkedReportId) }
                )
            } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.investigations_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "${uiState.savedInvestigations.size} CASE FILES • " +
                                if (isSignedIn) "CLOUD VAULT ACTIVE" else "LOCAL SESSION",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSignedIn) EmeraldSignal else AmberCaution
                        )
                    }
                    Button(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.testTag("new_investigation_button"),
                        shape = HoloButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyberMagenta,
                            contentColor = ObsidianVoid
                        )
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.new_investigation_cta),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                // Status confirmation or cloud error banner
                uiState.investigationStatusMessage?.let { msg ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = HoloCardShape,
                        color = EmeraldSignal.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.BookmarkAdded,
                                    contentDescription = null,
                                    tint = EmeraldSignal,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldSignal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = onDismissStatusMessage) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss notification",
                                    tint = EmeraldSignal,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                uiState.cloudSyncError?.let { err ->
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
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberCaution
                            )
                        }
                    }
                }

                if (uiState.savedInvestigations.isNotEmpty()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(100) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("investigation_search_input"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.investigation_search_hint),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = CyanPulse
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear search",
                                        tint = SlateTextSecondary
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = HoloButtonShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanPulse,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedContainerColor = ObsidianSurface.copy(alpha = 0.85f),
                            unfocusedContainerColor = ObsidianSurface.copy(alpha = 0.72f)
                        )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedFilter == null,
                            onClick = { selectedFilter = null },
                            label = { Text("All (${uiState.savedInvestigations.size})", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanPulse.copy(alpha = 0.22f),
                                selectedLabelColor = CyanPulse
                            )
                        )
                        InvestigationStatus.entries.forEach { st ->
                            val count = uiState.savedInvestigations.count { it.status == st }
                            FilterChip(
                                selected = selectedFilter == st,
                                onClick = { selectedFilter = if (selectedFilter == st) null else st },
                                label = { Text("${st.label} ($count)", style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyberMagenta.copy(alpha = 0.22f),
                                    selectedLabelColor = CyberMagenta
                                )
                            )
                        }
                    }
                }

                if (uiState.savedInvestigations.isEmpty()) {
                    EmptyInvestigationsCard(
                        onNewCase = { showCreateDialog = true },
                        onGoToScanner = onNavigateToScanner
                    )
                } else if (filteredCases.isEmpty()) {
                    HoloPanel(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "No matching investigations",
                                style = MaterialTheme.typography.titleSmall,
                                color = CyanPulse
                            )
                            Text(
                                text = "Try clearing your search or selecting another status filter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredCases, key = { it.id }) { item ->
                            val hasLinkedReport = item.linkedReportId.isNotBlank() &&
                                uiState.sessionReports.any { it.id == item.linkedReportId }
                            InvestigationCaseCard(
                                item = item,
                                formattedTime = dateFormatter.format(Date(item.updatedAtMs)),
                                hasLinkedReport = hasLinkedReport,
                                onInspectDossier = { inspectedCaseId = item.id },
                                onEdit = { editingCase = item },
                                onDelete = { onDeleteInvestigation(item.id) },
                                onOpenLinkedReport = { onOpenLinkedReport(item.linkedReportId) }
                            )
                        }
                        item { Spacer(modifier = Modifier.height(12.dp)) }
                    }
                }
            }
            }
        }
    }

    if (showCreateDialog) {
        SaveInvestigationDialog(
            dialogTitle = "New Investigation Dossier",
            initialTitle = "",
            initialSubject = "",
            initialNotes = "",
            initialStatus = InvestigationStatus.OPEN,
            initialQuestion = "",
            showQuestionField = true,
            previewReport = null,
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, subject, notes, status, question ->
                onCreateInvestigation(title, subject, notes, status, question)
                showCreateDialog = false
            }
        )
    }

    editingCase?.let { current ->
        SaveInvestigationDialog(
            dialogTitle = "Edit Investigation Dossier",
            initialTitle = current.title,
            initialSubject = current.subjectName,
            initialNotes = current.notes,
            initialStatus = current.status,
            initialQuestion = current.question,
            showQuestionField = false,
            previewReport = null,
            onDismiss = { editingCase = null },
            onConfirm = { title, subject, notes, status, _ ->
                onUpdateInvestigation(current.id, title, subject, notes, status)
                editingCase = null
            }
        )
    }
}

@Composable
private fun EmptyInvestigationsCard(
    onNewCase: () -> Unit,
    onGoToScanner: () -> Unit
) {
    HoloPanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.FolderSpecial,
                contentDescription = null,
                tint = CyberMagenta,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.investigations_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.investigations_empty_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onNewCase,
                    modifier = Modifier.weight(1f),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberMagenta,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Text(stringResource(R.string.new_investigation_cta))
                }
                OutlinedButton(
                    onClick = onGoToScanner,
                    modifier = Modifier.weight(1f),
                    shape = HoloButtonShape,
                    border = BorderStroke(1.dp, CyanPulse)
                ) {
                    Text(stringResource(R.string.go_to_scanner), color = CyanPulse)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvestigationCaseCard(
    item: SavedInvestigation,
    formattedTime: String,
    hasLinkedReport: Boolean,
    onInspectDossier: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenLinkedReport: () -> Unit
) {
    val statusColor = when (item.status) {
        InvestigationStatus.OPEN -> CyanPulse
        InvestigationStatus.REVIEWING -> AmberCaution
        InvestigationStatus.CLOSED -> EmeraldSignal
    }
    val hasScanVerdict = item.verdictBand.isNotBlank() && item.verdictBand != "Pending Scan"
    val hasMedia = item.mediaType != EvidenceMediaType.NONE ||
        item.mediaFileName.isNotBlank() ||
        item.snapshotFileName.isNotBlank()
    val hasDetailedLog = item.detailedLog.isNotEmpty() || item.subjectResponse.isNotBlank()

    HoloPanel(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("investigation_card_${item.id}"),
        accent = statusColor,
        contentPadding = 14.dp
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.65f))
                        ) {
                            Text(
                                text = item.status.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (item.mediaType == EvidenceMediaType.VIDEO) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CyberMagenta.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = "VIDEO",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberMagenta,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        } else if (item.mediaType == EvidenceMediaType.LIVE_SCAN) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CyanPulse.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = "AUDIO + FACE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanPulse,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = formattedTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateTextSecondary
                        )
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.subjectName.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonOutline,
                                contentDescription = null,
                                tint = CyberMagenta,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Subject: ${item.subjectName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CyberMagenta
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("edit_investigation_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.edit_investigation),
                            tint = CyanPulse
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_investigation_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.delete_investigation),
                            tint = CrimsonAlert
                        )
                    }
                }
            }

            if (item.question.isNotBlank()) {
                Text(
                    text = "Asked: \"${item.question}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (item.subjectResponse.isNotBlank()) {
                Text(
                    text = "Response: \"${item.subjectResponse}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = CyanPulse.copy(alpha = 0.92f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (hasScanVerdict) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "TRUTH ${item.truthLikelihoodPercent}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = EmeraldSignal
                        )
                        Text(
                            text = item.verdictBand,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.lieLikelihoodPercent >= 50) CyberMagenta else CyanPulse
                        )
                        Text(
                            text = "LIE ${item.lieLikelihoodPercent}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = CrimsonAlert
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ObsidianElevated)
                    ) {
                        if (item.truthLikelihoodPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.truthLikelihoodPercent.toFloat())
                                    .fillMaxHeight()
                                    .background(EmeraldSignal)
                            )
                        }
                        if (item.lieLikelihoodPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.lieLikelihoodPercent.toFloat())
                                    .fillMaxHeight()
                                    .background(CrimsonAlert)
                            )
                        }
                    }
                }
            }

            if (item.notes.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = ObsidianVoid.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Text(
                        text = item.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (item.keyCues.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item.keyCues.take(4).forEach { cue ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = CyanPulse.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = cue,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanPulse,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Primary dossier inspection button: replay archived video/audio + read Q&A log
            if (hasMedia || hasDetailedLog || item.question.isNotBlank()) {
                val ctaIcon = when (item.mediaType) {
                    EvidenceMediaType.VIDEO -> Icons.Filled.Movie
                    EvidenceMediaType.LIVE_SCAN -> Icons.Filled.GraphicEq
                    EvidenceMediaType.NONE -> Icons.Filled.HistoryEdu
                }
                val ctaLabel = when (item.mediaType) {
                    EvidenceMediaType.VIDEO -> stringResource(R.string.open_dossier_video_log)
                    EvidenceMediaType.LIVE_SCAN -> stringResource(R.string.open_dossier_audio_log)
                    EvidenceMediaType.NONE -> stringResource(R.string.open_dossier_log_only)
                }
                Button(
                    onClick = onInspectDossier,
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_dossier_detail_${item.id}")
                ) {
                    Icon(
                        imageVector = ctaIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (item.detailedLog.isNotEmpty()) {
                            "$ctaLabel (${item.detailedLog.size})"
                        } else {
                            ctaLabel
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            if (hasLinkedReport) {
                OutlinedButton(
                    onClick = onOpenLinkedReport,
                    shape = HoloButtonShape,
                    border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Analytics,
                        contentDescription = null,
                        tint = CyberMagenta,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Full AI Report", color = CyberMagenta, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvestigationDossierDetailView(
    item: SavedInvestigation,
    formattedTime: String,
    hasLinkedReport: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenLinkedReport: () -> Unit
) {
    val statusColor = when (item.status) {
        InvestigationStatus.OPEN -> CyanPulse
        InvestigationStatus.REVIEWING -> AmberCaution
        InvestigationStatus.CLOSED -> EmeraldSignal
    }
    val hasScanVerdict = item.verdictBand.isNotBlank() && item.verdictBand != "Pending Scan"
    var seekRequest by remember(item.id) { mutableStateOf<TimelineSeekRequest?>(null) }
    var seekNonce by remember(item.id) { mutableLongStateOf(0L) }
    val hasSeekableMedia = item.mediaType != EvidenceMediaType.NONE && item.mediaFileName.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("investigation_dossier_detail_view"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("back_from_dossier_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back_to_investigations),
                        tint = CyanPulse
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.status.label.uppercase()} • $formattedTime" +
                            if (item.subjectName.isNotBlank()) " • ${item.subjectName}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.edit_investigation),
                        tint = CyanPulse
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.delete_investigation),
                        tint = CrimsonAlert
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        // Archived Video or Live Scan Audio + Face Snapshot Replay (with interactive Red-Flag Timeline)
        EvidenceMediaSection(
            mediaType = item.mediaType,
            mediaFileName = item.mediaFileName,
            snapshotFileName = item.snapshotFileName,
            detailedLog = item.detailedLog,
            seekRequest = seekRequest
        )

        // Truth / Lie Summary Snapshot
        if (hasScanVerdict) {
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = if (item.lieLikelihoodPercent >= 50) CrimsonAlert else EmeraldSignal,
                contentPadding = 14.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TRUTH ${item.truthLikelihoodPercent}%",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = EmeraldSignal
                        )
                        Text(
                            text = item.verdictBand,
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPulse
                        )
                        Text(
                            text = "LIE ${item.lieLikelihoodPercent}%",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = CrimsonAlert
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(ObsidianElevated)
                    ) {
                        if (item.truthLikelihoodPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.truthLikelihoodPercent.toFloat())
                                    .fillMaxHeight()
                                    .background(EmeraldSignal)
                            )
                        }
                        if (item.lieLikelihoodPercent > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(item.lieLikelihoodPercent.toFloat())
                                    .fillMaxHeight()
                                    .background(CrimsonAlert)
                            )
                        }
                    }
                    if (item.executiveSummary.isNotBlank()) {
                        Text(
                            text = item.executiveSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Detailed AI Q&A Investigation Log (clickable timestamps seek evidence media)
        DetailedInvestigationLogCard(
            questionAsked = item.question,
            subjectResponse = item.subjectResponse,
            detailedLog = item.detailedLog,
            onJumpToTimestampMs = if (hasSeekableMedia) {
                { targetMs ->
                    seekNonce += 1L
                    seekRequest = TimelineSeekRequest(targetMs = targetMs, requestId = seekNonce)
                }
            } else {
                null
            }
        )

        // Investigator Notes
        if (item.notes.isNotBlank()) {
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = CyberMagenta,
                contentPadding = 14.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "INVESTIGATOR FIELD NOTES",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyberMagenta
                    )
                    Text(
                        text = item.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        if (item.keyCues.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item.keyCues.take(4).forEach { cue ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = CyanPulse.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = cue,
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanPulse,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (hasLinkedReport) {
            OutlinedButton(
                onClick = onOpenLinkedReport,
                shape = HoloButtonShape,
                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.75f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.Analytics,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Full AI Report", color = CyanPulse, style = MaterialTheme.typography.labelLarge)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
fun SaveInvestigationDialog(
    dialogTitle: String,
    initialTitle: String,
    initialSubject: String,
    initialNotes: String,
    initialStatus: InvestigationStatus,
    initialQuestion: String,
    showQuestionField: Boolean,
    previewReport: AiCueAnalysisReport?,
    onDismiss: () -> Unit,
    onConfirm: (title: String, subjectName: String, notes: String, status: InvestigationStatus, question: String) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var subject by rememberSaveable { mutableStateOf(initialSubject) }
    var notes by rememberSaveable { mutableStateOf(initialNotes) }
    var status by rememberSaveable { mutableStateOf(initialStatus) }
    var question by rememberSaveable { mutableStateOf(initialQuestion) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        titleContentColor = CyanPulse,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.FolderSpecial,
                    contentDescription = null,
                    tint = CyberMagenta
                )
                Text(dialogTitle, style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                previewReport?.let { rep ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = ObsidianVoid,
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "TRUTH ${rep.truthLikelihoodPercent}% • LIE ${rep.lieLikelihoodPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (rep.lieLikelihoodPercent >= 50) CrimsonAlert else EmeraldSignal
                            )
                            Text(
                                text = rep.verdictBand,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanPulse,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("Case Title") },
                    placeholder = { Text("e.g., Case #014 — Statement Review") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("investigation_title_input")
                )

                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it.take(80) },
                    label = { Text("Subject Name / Alias (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("investigation_subject_input")
                )

                if (showQuestionField) {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it.take(300) },
                        label = { Text("Key Claim / Question (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "CASE STATUS",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateTextSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InvestigationStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyberMagenta.copy(alpha = 0.25f),
                                selectedLabelColor = CyberMagenta
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(2000) },
                    label = { Text("Investigator Notes") },
                    placeholder = { Text("Record timeline, observations, or follow-up questions…") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("investigation_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, subject, notes, status, question) },
                modifier = Modifier.testTag("confirm_save_investigation_button"),
                shape = HoloButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPulse,
                    contentColor = ObsidianVoid
                )
            ) {
                Text(stringResource(R.string.save_investigation_cta))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SlateTextSecondary)
            }
        }
    )
}
