package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ActiveIdentifiedSubject
import com.example.model.EnrolledFaceProfile
import com.example.model.FaceMatchCandidate
import com.example.model.FaceSearchResult
import com.example.model.FaceSearchUiState
import com.example.sensors.EvidenceMediaStore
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun FaceDatabaseSearchPanel(
    uiState: VeriSenseUiState,
    onPickPhoto: () -> Unit,
    onCaptureLiveCameraFace: () -> Unit,
    onPrefillFromLatestReport: () -> Unit,
    onClearReferenceFrame: () -> Unit,
    onRunFaceDbSearch: () -> Unit,
    onOpenEnrollDialog: () -> Unit,
    onToggleLiveFaceAutoMatch: () -> Unit,
    onPinEnrolledFace: (EnrolledFaceProfile, Int?) -> Unit,
    onCrossCheckFaceInSocial: (EnrolledFaceProfile) -> Unit,
    onDeleteFaceProfile: (String) -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Camera Auto-Recognition Toggle Banner
        HoloPanel(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("live_face_auto_match_card"),
            accent = if (uiState.liveFaceAutoMatchEnabled) EmeraldSignal else ObsidianBorder,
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FaceRetouchingNatural,
                        contentDescription = null,
                        tint = if (uiState.liveFaceAutoMatchEnabled) EmeraldSignal else CyanPulse,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto Facial Recognition (Start, Interview & Recordings)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (uiState.liveFaceAutoMatchEnabled) {
                                "Runs automatically on app start, live interviews, screen watch & recorded videos across ${uiState.enrolledFaceProfiles.size} enrolled profile${if (uiState.enrolledFaceProfiles.size == 1) "" else "s"}."
                            } else {
                                "Paused — manual Face Database searches remain available below."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = uiState.liveFaceAutoMatchEnabled,
                    onCheckedChange = { onToggleLiveFaceAutoMatch() },
                    modifier = Modifier.testTag("live_face_auto_match_toggle"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = EmeraldSignal,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = ObsidianElevated
                    )
                )
            }
        }

        // Status Feedback Banner (enrollment / update / delete confirmation)
        val statusMsg = uiState.faceDbStatusMessage
        if (!statusMsg.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("face_db_status_banner"),
                shape = RoundedCornerShape(12.dp),
                color = EmeraldSignal.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = statusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldSignal,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismissStatus,
                        modifier = Modifier.testTag("dismiss_face_db_status_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Dismiss status message",
                            tint = EmeraldSignal
                        )
                    }
                }
            }
        }

        // Biometric Query & Enrollment Console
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
                        imageVector = Icons.Filled.Fingerprint,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "On-Device 128-D Facial Recognition Search",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = "Attach a subject photo, grab the latest Live Camera frame, or pull from your last scan to search your private cloud-synced Face Database or enroll a new subject.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Source frame selectors (zero broad storage permissions: Photo Picker + internal cache)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickPhoto,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("face_db_pick_photo_button"),
                        shape = HoloButtonShape,
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.65f))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddPhotoAlternate,
                            contentDescription = null,
                            tint = CyanPulse,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.personLookupFrame != null) "Change Photo" else "Pick Photo",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPulse,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onCaptureLiveCameraFace,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("face_db_capture_live_button"),
                        shape = HoloButtonShape,
                        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.65f))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = EmeraldSignal,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Live Frame",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldSignal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (uiState.sessionReports.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onPrefillFromLatestReport,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("face_db_use_last_scan_button"),
                        shape = HoloButtonShape,
                        border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.65f))
                    ) {
                        Text(
                            text = "Load Frame from Last Scan Report",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyberMagenta
                        )
                    }
                }

                // Attached Face Preview
                val attachedFrame = uiState.personLookupFrame?.takeIf { !it.isRecycled }
                if (attachedFrame != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianVoid.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.55f)),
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
                                contentDescription = "Target face frame ready for biometric search or enrollment",
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Biometric Query Frame Ready",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyanPulse,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Ready to extract 128-D facial geometry + gradient faceprint.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onClearReferenceFrame,
                                modifier = Modifier.testTag("face_db_clear_frame_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Remove face frame",
                                    tint = CrimsonAlert
                                )
                            }
                        }
                    }
                }

                // Primary Search & Enroll Actions
                val isSearching = uiState.faceSearchState is FaceSearchUiState.Searching
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRunFaceDbSearch,
                        enabled = !isSearching && !uiState.isEnrollingFace && attachedFrame != null,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(50.dp)
                            .testTag("run_face_db_search_button"),
                        shape = HoloButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanPulse,
                            contentColor = ObsidianVoid
                        )
                    ) {
                        if (isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ObsidianVoid
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Scanning…",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Search Face DB",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = onOpenEnrollDialog,
                        enabled = !isSearching && !uiState.isEnrollingFace && attachedFrame != null,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("open_enroll_face_dialog_button"),
                        shape = HoloButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyberMagenta.copy(alpha = 0.24f),
                            contentColor = CyberMagenta
                        ),
                        border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.7f))
                    ) {
                        if (uiState.isEnrollingFace) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = CyberMagenta
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Enroll Face",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Biometric Search Results Area
        when (val searchState = uiState.faceSearchState) {
            is FaceSearchUiState.Idle -> Unit
            is FaceSearchUiState.Searching -> {
                HoloPanel(
                    modifier = Modifier.fillMaxWidth(),
                    accent = CyanPulse,
                    contentPadding = 16.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        JarvisArcReactorEmblem(size = 46.dp)
                        Text(
                            text = searchState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = CyanPulse,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            is FaceSearchUiState.Error -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("face_db_error_card"),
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
                            contentDescription = "Facial recognition error",
                            tint = CrimsonAlert,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = searchState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            is FaceSearchUiState.Success -> {
                FaceSearchResultsSection(
                    result = searchState.result,
                    pinnedSubject = uiState.activeIdentifiedSubject,
                    onPinMatch = onPinEnrolledFace,
                    onCrossCheckSocial = onCrossCheckFaceInSocial
                )
            }
        }

        // Enrolled Face Database Vault
        EnrolledFaceVaultSection(
            profiles = uiState.enrolledFaceProfiles,
            pinnedSubject = uiState.activeIdentifiedSubject,
            onPinProfile = { profile -> onPinEnrolledFace(profile, null) },
            onCrossCheckSocial = onCrossCheckFaceInSocial,
            onDeleteProfile = onDeleteFaceProfile
        )
    }
}

@Composable
private fun FaceSearchResultsSection(
    result: FaceSearchResult,
    pinnedSubject: ActiveIdentifiedSubject?,
    onPinMatch: (EnrolledFaceProfile, Int?) -> Unit,
    onCrossCheckSocial: (EnrolledFaceProfile) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HoloPanel(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("face_db_summary_card"),
            accent = if (result.matches.any { it.isStrongMatch }) EmeraldSignal else CyanPulse,
            contentPadding = 14.dp
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "BIOMETRIC MATCH REPORT",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = CyanPulse
                    )
                    if (result.qualityScore > 0) {
                        Text(
                            text = "FACE QUALITY ${result.qualityScore}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (result.qualityScore >= 75) EmeraldSignal else AmberCaution
                        )
                    }
                }
                Text(
                    text = result.querySummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (result.poseNote.isNotBlank()) {
                    Text(
                        text = result.poseNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        result.matches.forEachIndexed { idx, candidate ->
            FaceMatchCandidateCard(
                index = idx,
                candidate = candidate,
                isPinned = pinnedSubject?.fullName.equals(candidate.profile.fullName, ignoreCase = true),
                onPin = { onPinMatch(candidate.profile, candidate.matchPercent) },
                onCrossCheckSocial = { onCrossCheckSocial(candidate.profile) }
            )
        }
    }
}

@Composable
private fun FaceMatchCandidateCard(
    index: Int,
    candidate: FaceMatchCandidate,
    isPinned: Boolean,
    onPin: () -> Unit,
    onCrossCheckSocial: () -> Unit
) {
    val accentColor = when {
        candidate.isStrongMatch -> EmeraldSignal
        candidate.matchPercent >= 72 -> CyanPulse
        else -> AmberCaution
    }
    HoloPanel(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("face_db_match_card_$index"),
        accent = if (isPinned) EmeraldSignal else accentColor,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FaceProfileAvatar(
                    snapshotFileName = candidate.profile.snapshotFileName,
                    fullName = candidate.profile.fullName
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = candidate.profile.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = candidate.profile.compactSubline,
                        style = MaterialTheme.typography.bodySmall,
                        color = CyberMagenta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accentColor.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = "${candidate.matchPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = candidate.confidenceBand.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${candidate.profile.sampleCount} enrolled angle${if (candidate.profile.sampleCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LinearProgressIndicator(
                    progress = { (candidate.matchPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = accentColor,
                    trackColor = ObsidianElevated
                )
            }

            if (candidate.profile.notes.isNotBlank()) {
                Text(
                    text = candidate.profile.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPin,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("pin_face_match_button_$index"),
                    shape = HoloButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isPinned) EmeraldSignal else CyanPulse.copy(alpha = 0.22f),
                        contentColor = if (isPinned) ObsidianVoid else CyanPulse
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isPinned) "Pinned HUD" else "Pin to HUD",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onCrossCheckSocial,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("cross_check_social_match_button_$index"),
                    shape = HoloButtonShape,
                    border = BorderStroke(1.dp, CyberMagenta.copy(alpha = 0.7f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.PersonSearch,
                        contentDescription = null,
                        tint = CyberMagenta,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Social Intel",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyberMagenta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun EnrolledFaceVaultSection(
    profiles: List<EnrolledFaceProfile>,
    pinnedSubject: ActiveIdentifiedSubject?,
    onPinProfile: (EnrolledFaceProfile) -> Unit,
    onCrossCheckSocial: (EnrolledFaceProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("enrolled_face_vault_section"),
        accent = CyberMagenta,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ENROLLED FACE DATABASE (${profiles.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = CyberMagenta
                )
                Text(
                    text = "PRIVATE • SYNCED",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSignal
                )
            }

            if (profiles.isEmpty()) {
                Text(
                    text = "No faces enrolled yet. Pick a clear face photo or capture a live scan frame above and tap 'Enroll Face' to build your searchable subject database.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                profiles.forEachIndexed { idx, profile ->
                    val isPinned = pinnedSubject?.fullName.equals(profile.fullName, ignoreCase = true)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("enrolled_face_vault_item_$idx"),
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianVoid.copy(alpha = 0.78f),
                        border = BorderStroke(
                            1.dp,
                            if (isPinned) EmeraldSignal.copy(alpha = 0.7f) else ObsidianBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FaceProfileAvatar(
                                snapshotFileName = profile.snapshotFileName,
                                fullName = profile.fullName
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.fullName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = profile.compactSubline,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${profile.sampleCount} angle sample${if (profile.sampleCount == 1) "" else "s"} • 128-D faceprint",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanPulse
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onPinProfile(profile) },
                                    modifier = Modifier.testTag("vault_pin_face_button_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PushPin,
                                        contentDescription = "Pin ${profile.fullName} to live feed",
                                        tint = if (isPinned) EmeraldSignal else CyanPulse
                                    )
                                }
                                IconButton(
                                    onClick = { onCrossCheckSocial(profile) },
                                    modifier = Modifier.testTag("vault_social_face_button_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PersonSearch,
                                        contentDescription = "Cross-check ${profile.fullName} in social lookup",
                                        tint = CyberMagenta
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteProfile(profile.id) },
                                    modifier = Modifier.testTag("vault_delete_face_button_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Delete ${profile.fullName} from face database",
                                        tint = CrimsonAlert
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaceProfileAvatar(
    snapshotFileName: String,
    fullName: String
) {
    val context = LocalContext.current
    val mediaStore = remember(context) { EvidenceMediaStore(context.applicationContext) }
    val thumbBitmap by produceState<Bitmap?>(initialValue = null, key1 = snapshotFileName) {
        value = if (snapshotFileName.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    val file = mediaStore.resolveExistingFile(snapshotFileName) ?: return@withContext null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                    var sample = 1
                    while ((bounds.outWidth / sample) > 200 || (bounds.outHeight / sample) > 200) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    val safeThumb = thumbBitmap?.takeIf { !it.isRecycled }
    if (safeThumb != null) {
        Image(
            bitmap = safeThumb.asImageBitmap(),
            contentDescription = "Enrolled face thumbnail for $fullName",
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        val initials = fullName.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "ID" }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(CyanPulse.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = CyanPulse
            )
        }
    }
}

@Composable
fun EnrollFaceProfileDialog(
    initialName: String = "",
    initialRole: String = "",
    initialOrganization: String = "",
    initialHandle: String = "",
    onDismiss: () -> Unit,
    onConfirmEnroll: (fullName: String, roleOrTitle: String, organization: String, primaryHandle: String, notes: String) -> Unit
) {
    var fullName by remember(initialName) { mutableStateOf(initialName) }
    var roleOrTitle by remember(initialRole) { mutableStateOf(initialRole) }
    var organization by remember(initialOrganization) { mutableStateOf(initialOrganization) }
    var primaryHandle by remember(initialHandle) { mutableStateOf(initialHandle) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("enroll_face_dialog"),
        containerColor = ObsidianSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonAdd,
                    contentDescription = null,
                    tint = CyanPulse
                )
                Text(
                    text = "Enroll Subject Faceprint",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Enrolling an existing subject name blends this new angle into their 128-D faceprint for stronger live camera recognition.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it.take(100) },
                    label = { Text("Full Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_face_name_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPulse,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedLabelColor = CyanPulse
                    )
                )
                OutlinedTextField(
                    value = roleOrTitle,
                    onValueChange = { roleOrTitle = it.take(120) },
                    label = { Text("Role / Title (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_face_role_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPulse,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedLabelColor = CyanPulse
                    )
                )
                OutlinedTextField(
                    value = organization,
                    onValueChange = { organization = it.take(100) },
                    label = { Text("Organization / Channel (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_face_org_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPulse,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedLabelColor = CyanPulse
                    )
                )
                OutlinedTextField(
                    value = primaryHandle,
                    onValueChange = { primaryHandle = it.take(80) },
                    label = { Text("Social Handle (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_face_handle_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPulse,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedLabelColor = CyanPulse
                    )
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(400) },
                    label = { Text("Notes (optional)") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_face_notes_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPulse,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedLabelColor = CyanPulse
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (fullName.isNotBlank()) {
                        onConfirmEnroll(
                            fullName.trim(),
                            roleOrTitle.trim(),
                            organization.trim(),
                            primaryHandle.trim(),
                            notes.trim()
                        )
                    }
                },
                enabled = fullName.isNotBlank(),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_enroll_face_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPulse,
                    contentColor = ObsidianVoid
                )
            ) {
                Text(
                    text = "Save Faceprint",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("cancel_enroll_face_button")
            ) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
