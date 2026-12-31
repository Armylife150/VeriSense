package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.LOOKUP_PLATFORMS
import com.example.ai.PersonLookupRepository
import com.example.model.ActiveIdentifiedSubject
import com.example.model.EnrolledFaceProfile
import com.example.model.FaceSearchUiState
import com.example.model.PersonLookupCandidate
import com.example.model.PersonLookupResult
import com.example.model.PersonLookupUiState
import com.example.ui.components.EnrollFaceProfileDialog
import com.example.ui.components.FaceDatabaseSearchPanel
import com.example.ui.components.FuturisticBackdrop
import com.example.ui.components.HoloButtonShape
import com.example.ui.components.HoloPanel
import com.example.ui.components.JarvisArcReactorEmblem
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.viewmodel.VeriSenseUiState

private enum class LookupScreenMode {
    FACE_DB,
    SOCIAL_WEB
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonLookupScreen(
    uiState: VeriSenseUiState,
    onQueryChange: (String) -> Unit,
    onSelectPlatform: (String) -> Unit,
    onAttachReferenceFrame: (Bitmap) -> Unit,
    onClearReferenceFrame: () -> Unit,
    onRunLookup: () -> Unit,
    onPrefillFromLatestReport: () -> Unit,
    onPinCandidateToFeed: (PersonLookupCandidate) -> Unit,
    onClearPinnedSubject: () -> Unit,
    onOpenLiveFeed: () -> Unit,
    modifier: Modifier = Modifier,
    onRunFaceDbSearch: () -> Unit = {},
    onEnrollFaceProfile: (fullName: String, roleOrTitle: String, organization: String, primaryHandle: String, notes: String) -> Unit = { _, _, _, _, _ -> },
    onDeleteFaceProfile: (String) -> Unit = {},
    onPinEnrolledFace: (EnrolledFaceProfile, Int?) -> Unit = { _, _ -> },
    onCrossCheckFaceInSocial: (EnrolledFaceProfile) -> Unit = {},
    onToggleLiveFaceAutoMatch: () -> Unit = {},
    onCaptureLiveCameraFace: () -> Unit = {},
    onDismissFaceDbStatus: () -> Unit = {}
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    val initialMode = remember {
        if (uiState.personLookupState !is PersonLookupUiState.Idle ||
            (uiState.personLookupQuery.isNotBlank() &&
                uiState.enrolledFaceProfiles.isEmpty() &&
                uiState.faceSearchState is FaceSearchUiState.Idle)
        ) {
            LookupScreenMode.SOCIAL_WEB
        } else {
            LookupScreenMode.FACE_DB
        }
    }
    var lookupMode by rememberSaveable { mutableStateOf(initialMode) }
    var showEnrollDialog by rememberSaveable { mutableStateOf(false) }
    var enrollPrefillName by rememberSaveable { mutableStateOf("") }
    var enrollPrefillRole by rememberSaveable { mutableStateOf("") }
    var enrollPrefillOrg by rememberSaveable { mutableStateOf("") }
    var enrollPrefillHandle by rememberSaveable { mutableStateOf("") }

    // Zero-permission Android Photo Picker for optional broadcast frame / screenshot / face photo
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    decodeSampledBitmapFromUri(context.contentResolver, uri, maxDim = 1080)
                }
                if (decoded != null) {
                    onAttachReferenceFrame(decoded)
                }
            }
        }
    }

    val openVerifiedUrl: (String) -> Unit = { rawUrl ->
        val safeUrl = PersonLookupRepository.sanitizeHttpsUrl(rawUrl)
        if (safeUrl != null) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, safeUrl.toUri()).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    if (showEnrollDialog) {
        EnrollFaceProfileDialog(
            initialName = enrollPrefillName,
            initialRole = enrollPrefillRole,
            initialOrganization = enrollPrefillOrg,
            initialHandle = enrollPrefillHandle,
            onDismiss = { showEnrollDialog = false },
            onConfirmEnroll = { name, role, org, handle, notes ->
                showEnrollDialog = false
                onEnrollFaceProfile(name, role, org, handle, notes)
                lookupMode = LookupScreenMode.FACE_DB
            }
        )
    }

    FuturisticBackdrop(modifier = modifier) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("person_lookup_screen"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header with J.A.R.V.I.S. Arc Reactor Emblem
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                JarvisArcReactorEmblem(size = 38.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "J.A.R.V.I.S. Subject Lookup",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "FACIAL RECOGNITION DB • PUBLIC SOCIAL INTEL • FLOCK ID",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPulse
                    )
                }
            }

            // 2-Mode Switcher: Facial Recognition Database vs AI Social & Web Lookup
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val faceSelected = lookupMode == LookupScreenMode.FACE_DB
                Button(
                    onClick = { lookupMode = LookupScreenMode.FACE_DB },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("lookup_mode_face_db"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (faceSelected) CyanPulse else ObsidianElevated,
                        contentColor = if (faceSelected) ObsidianVoid else CyanPulse
                    ),
                    border = if (faceSelected) null else BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Face DB (${uiState.enrolledFaceProfiles.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val socialSelected = lookupMode == LookupScreenMode.SOCIAL_WEB
                Button(
                    onClick = { lookupMode = LookupScreenMode.SOCIAL_WEB },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("lookup_mode_social_web"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (socialSelected) CyberMagenta else ObsidianElevated,
                        contentColor = if (socialSelected) ObsidianVoid else CyberMagenta
                    ),
                    border = if (socialSelected) null else BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.PersonSearch,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "AI Social & Web",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Active Flock-Style Live Feed ID Banner (when a person is locked onto the camera / screen feed)
            val activeSubject = uiState.activeIdentifiedSubject
            if (activeSubject != null) {
                ActiveFeedIdBanner(
                    subject = activeSubject,
                    onOpenLiveFeed = onOpenLiveFeed,
                    onClear = onClearPinnedSubject
                )
            }

            if (lookupMode == LookupScreenMode.FACE_DB) {
                FaceDatabaseSearchPanel(
                    uiState = uiState,
                    onPickPhoto = {
                        imagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onCaptureLiveCameraFace = onCaptureLiveCameraFace,
                    onPrefillFromLatestReport = onPrefillFromLatestReport,
                    onClearReferenceFrame = onClearReferenceFrame,
                    onRunFaceDbSearch = onRunFaceDbSearch,
                    onOpenEnrollDialog = {
                        enrollPrefillName = uiState.activeIdentifiedSubject?.fullName.orEmpty()
                        enrollPrefillRole = uiState.activeIdentifiedSubject?.roleOrTitle.orEmpty()
                        enrollPrefillOrg = ""
                        enrollPrefillHandle = uiState.activeIdentifiedSubject?.primaryHandle.orEmpty()
                        showEnrollDialog = true
                    },
                    onToggleLiveFaceAutoMatch = onToggleLiveFaceAutoMatch,
                    onPinEnrolledFace = onPinEnrolledFace,
                    onCrossCheckFaceInSocial = { profile ->
                        onCrossCheckFaceInSocial(profile)
                        lookupMode = LookupScreenMode.SOCIAL_WEB
                    },
                    onDeleteFaceProfile = onDeleteFaceProfile,
                    onDismissStatus = onDismissFaceDbStatus
                )
            } else {
            // Search Command Console Panel
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = CyanPulse,
                contentPadding = 16.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PersonSearch,
                            contentDescription = null,
                            tint = CyanPulse,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Identify Interviewee via Public Social & Web",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        text = "Enter any clues (partial name, handle, channel, show, organization, quote) or attach a broadcast frame with a lower-third nameplate. Identified names automatically tag onto your live camera & screen feeds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = uiState.personLookupQuery,
                        onValueChange = onQueryChange,
                        label = { Text("Clues, name, handle, show, or quote") },
                        placeholder = { Text("e.g., Guest on Tech Daily podcast discussing AI safety, @handle…") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("person_lookup_query_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanPulse,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = CyanPulse
                        )
                    )

                    // Social Platform Filter Chips
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LOOKUP_PLATFORMS.forEach { platform ->
                            val selected = uiState.personLookupPlatform == platform
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectPlatform(platform) },
                                modifier = Modifier.testTag("lookup_platform_${platform.lowercase().replace(Regex("[^a-z0-9]"), "_")}"),
                                label = {
                                    Text(
                                        text = platform,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyanPulse.copy(alpha = 0.22f),
                                    selectedLabelColor = CyanPulse,
                                    containerColor = ObsidianElevated,
                                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }

                    // Optional Frame Attachment & Latest Report Context Quick-Fill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("attach_lookup_frame_button"),
                            shape = HoloButtonShape,
                            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddPhotoAlternate,
                                contentDescription = null,
                                tint = CyanPulse,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (uiState.personLookupFrame != null) "Change Frame" else "Attach Frame",
                                style = MaterialTheme.typography.labelMedium,
                                color = CyanPulse,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (uiState.sessionReports.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onPrefillFromLatestReport,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("prefill_lookup_from_report_button"),
                                shape = HoloButtonShape,
                                border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = "Use Last Scan",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyberMagenta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Attached Reference Frame Preview
                    val attachedFrame = uiState.personLookupFrame?.takeIf { !it.isRecycled }
                    if (attachedFrame != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianVoid.copy(alpha = 0.8f),
                            border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    bitmap = attachedFrame.asImageBitmap(),
                                    contentDescription = "Attached broadcast frame for text and chyron lookup",
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Reference Frame Attached",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CyberMagenta,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "AI reads visible lower-thirds, nameplates, handles & logos.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onClearReferenceFrame,
                                    modifier = Modifier.testTag("clear_lookup_frame_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove attached frame",
                                        tint = CrimsonAlert
                                    )
                                }
                            }
                        }
                    }

                    val isSearching = uiState.personLookupState is PersonLookupUiState.Searching
                    val canSearch = !isSearching && (
                        uiState.personLookupQuery.isNotBlank() ||
                            uiState.personLookupFrame != null
                        )

                    Button(
                        onClick = onRunLookup,
                        enabled = canSearch,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("run_person_lookup_button"),
                        shape = HoloButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanPulse,
                            contentColor = ObsidianVoid
                        )
                    ) {
                        if (isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.2.dp,
                                color = ObsidianVoid
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Scanning Social Media & Public Web…",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Run AI Social & Person Lookup",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Results Display
            when (val state = uiState.personLookupState) {
                is PersonLookupUiState.Idle -> {
                    HoloPanel(
                        modifier = Modifier.fillMaxWidth(),
                        accent = CyberMagenta,
                        contentPadding = 14.dp
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                tint = CyberMagenta,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "How J.A.R.V.I.S. Subject Lookup Works",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CyberMagenta
                                )
                                Text(
                                    text = "Searches publicly indexed YouTube, X, LinkedIn, Instagram, Wikipedia, and news profiles using your clues or visible broadcast text. Once a match is found, its name is tagged right onto your Live Camera and Screen Watch feeds like a Flock plate.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                is PersonLookupUiState.Searching -> {
                    HoloPanel(
                        modifier = Modifier.fillMaxWidth(),
                        accent = CyanPulse,
                        contentPadding = 18.dp
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            JarvisArcReactorEmblem(size = 52.dp)
                            Text(
                                text = state.statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = CyanPulse,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                is PersonLookupUiState.Error -> {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("person_lookup_error_card"),
                        shape = RoundedCornerShape(14.dp),
                        color = CrimsonAlert.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "Lookup error",
                                tint = CrimsonAlert,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                is PersonLookupUiState.Success -> {
                    LookupResultSection(
                        result = state.result,
                        pinnedSubject = uiState.activeIdentifiedSubject,
                        hasAttachedFrame = uiState.personLookupFrame?.let { !it.isRecycled } == true,
                        onPinCandidate = onPinCandidateToFeed,
                        onSaveCandidateToFaceDb = { candidate ->
                            enrollPrefillName = candidate.fullName
                            enrollPrefillRole = candidate.roleOrTitle
                            enrollPrefillOrg = candidate.organization
                            enrollPrefillHandle = candidate.socialProfiles.firstOrNull()?.handleOrTitle.orEmpty()
                            showEnrollDialog = true
                        },
                        onOpenUrl = openVerifiedUrl
                    )
                }
            }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ActiveFeedIdBanner(
    subject: ActiveIdentifiedSubject,
    onOpenLiveFeed: () -> Unit,
    onClear: () -> Unit
) {
    HoloPanel(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_feed_id_banner"),
        accent = EmeraldSignal,
        contentPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = null,
                    tint = EmeraldSignal,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LIVE FEED ID LOCK // ${subject.fullName.uppercase()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = EmeraldSignal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subject.compactSubline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenLiveFeed,
                    modifier = Modifier.testTag("open_live_feed_from_lookup_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.CenterFocusStrong,
                        contentDescription = "Open live scanner feed with ID tag",
                        tint = CyanPulse
                    )
                }
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("clear_active_feed_id_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Remove subject ID tag from live feed",
                        tint = CrimsonAlert
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookupResultSection(
    result: PersonLookupResult,
    pinnedSubject: ActiveIdentifiedSubject?,
    hasAttachedFrame: Boolean,
    onPinCandidate: (PersonLookupCandidate) -> Unit,
    onSaveCandidateToFaceDb: (PersonLookupCandidate) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Summary + Visual Text Banner
        HoloPanel(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("person_lookup_summary_card"),
            accent = CyanPulse,
            contentPadding = 14.dp
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "INTEL SUMMARY",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = CyanPulse
                )
                Text(
                    text = result.querySummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (result.visualTextExtracted.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = CyberMagenta.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "Frame Text Detected: ${result.visualTextExtracted}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyberMagenta,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (result.candidates.isEmpty()) {
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = AmberCaution,
                contentPadding = 14.dp
            ) {
                Text(
                    text = "No verified public social profile matched those clues yet. Add a channel/show name, handle, organization, or a broadcast frame showing a lower-third nameplate and search again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberCaution
                )
            }
        } else {
            result.candidates.forEachIndexed { idx, candidate ->
                val isPinned = pinnedSubject?.fullName.equals(candidate.fullName, ignoreCase = true)
                val confidenceColor = when {
                    candidate.confidenceLevel.contains("High", ignoreCase = true) -> EmeraldSignal
                    candidate.confidenceLevel.contains("Likely", ignoreCase = true) -> CyanPulse
                    else -> AmberCaution
                }

                HoloPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("person_lookup_candidate_card_$idx"),
                    accent = if (isPinned) EmeraldSignal else CyanPulse,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.fullName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val subtitle = listOf(candidate.roleOrTitle, candidate.organization)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • ")
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CyberMagenta
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = confidenceColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, confidenceColor.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = candidate.confidenceLevel.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = confidenceColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (candidate.summary.isNotBlank()) {
                            Text(
                                text = candidate.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        if (candidate.matchRationale.isNotBlank()) {
                            Text(
                                text = "Match basis: ${candidate.matchRationale}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Social Media Profile Links
                        if (candidate.socialProfiles.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                candidate.socialProfiles.forEach { link ->
                                    AssistChip(
                                        onClick = { onOpenUrl(link.url) },
                                        label = {
                                            Text(
                                                text = "${link.platform}: ${link.handleOrTitle}",
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = "Open ${link.platform} profile",
                                                modifier = Modifier.size(14.dp)
                                            )
                                        },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = ObsidianElevated,
                                            labelColor = CyanPulse,
                                            trailingIconContentColor = CyanPulse
                                        )
                                    )
                                }
                            }
                        }

                        // Pin to Live Feed (Flock-Camera ID Plate) action button
                        Button(
                            onClick = { onPinCandidate(candidate) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("pin_candidate_to_feed_button_$idx"),
                            shape = HoloButtonShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isPinned) EmeraldSignal else CyanPulse.copy(alpha = 0.22f),
                                contentColor = if (isPinned) ObsidianVoid else CyanPulse
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isPinned) {
                                    "Pinned to Live Feed (Active Flock ID)"
                                } else {
                                    "Pin Name to Live Camera & Screen Feeds"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (hasAttachedFrame) {
                            OutlinedButton(
                                onClick = { onSaveCandidateToFaceDb(candidate) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("save_candidate_to_face_db_button_$idx"),
                                shape = HoloButtonShape,
                                border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.65f))
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = CyberMagenta,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Enroll Attached Frame in Face Database",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyberMagenta,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Grounded Public Web Sources
        if (result.groundedSources.isNotEmpty()) {
            HoloPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = ObsidianBorder,
                contentPadding = 12.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "GROUNDED WEB SOURCES (${result.groundedSources.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        result.groundedSources.forEach { source ->
                            AssistChip(
                                onClick = { onOpenUrl(source.url) },
                                label = {
                                    Text(
                                        text = "${source.platform} • ${source.handleOrTitle}",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = "Open web source",
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = ObsidianVoid.copy(alpha = 0.75f),
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    trailingIconContentColor = CyberMagenta
                                )
                            )
                        }
                    }
                }
            }
        }

        // Privacy / Public Data Notice
        Text(
            text = result.privacyNotice,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianVoid.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                .padding(10.dp)
        )
    }
}

private fun decodeSampledBitmapFromUri(
    resolver: android.content.ContentResolver,
    uri: Uri,
    maxDim: Int
): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val outW = bounds.outWidth
        val outH = bounds.outHeight
        if (outW <= 0 || outH <= 0) return null
        var sampleSize = 1
        var halfW = outW / 2
        var halfH = outH / 2
        while (halfW / sampleSize >= maxDim || halfH / sampleSize >= maxDim) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize.coerceAtLeast(1) }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    } catch (_: Exception) {
        null
    }
}

