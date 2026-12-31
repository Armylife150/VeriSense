package com.example

import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.audio.JarvisVoiceBriefingEngine
import com.example.firebase.AiMemoryRepository
import com.example.firebase.FaceDatabaseRepository
import com.example.firebase.InvestigationRepository
import com.example.firebase.ScanReportRepository
import com.example.firebase.SubjectBaselineRepository
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutGoogle
import com.example.model.ScanPhase
import com.example.sensors.AppPreferences
import com.example.sensors.BleBiometricSensorManager
import com.example.sensors.EvidenceMediaStore
import com.example.sensors.ScreenCaptureService
import com.example.sensors.ScreenCaptureStateHolder
import com.example.sensors.SubjectDossierStore
import com.example.ui.components.JarvisArcReactorEmblem
import com.example.ui.components.SettingsDialog
import com.example.ui.components.formatDurationClock
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.InvestigationsScreen
import com.example.ui.screens.PersonLookupScreen
import com.example.ui.screens.ReportScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.VideoImportScreen
import com.example.ui.theme.ActiveVeriSenseTheme
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateTextSecondary
import com.example.ui.theme.VeriSenseTheme
import com.example.viewmodel.AppTab
import com.example.viewmodel.VeriSenseViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels.
        configureAppCheck(this, intent)

        // Restore saved theme style before rendering any Compose UI.
        ActiveVeriSenseTheme.style = AppPreferences(applicationContext).getThemeStyle()

        // Ensure hardware volume buttons control STREAM_MUSIC (used by themed SFX & evidence playback).
        volumeControlStream = AudioManager.STREAM_MUSIC

        enableEdgeToEdge()

        setContent {
            VeriSenseTheme(themeStyle = ActiveVeriSenseTheme.style) {
                VeriSenseRoot()
            }
        }
    }
}

@Composable
fun VeriSenseRoot() {
    val auth = remember { Firebase.auth }
    var currentUser by remember { mutableStateOf<FirebaseUser?>(auth.currentUser) }
    var continueAsGuest by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
            if (firebaseAuth.currentUser != null) {
                continueAsGuest = false
            }
        }
        auth.addAuthStateListener(listener)
        onDispose {
            auth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    if (signedInUser == null && !continueAsGuest) {
        AuthScreen(
            onAuthSuccess = {
                continueAsGuest = false
                currentUser = auth.currentUser
            },
            onContinueAsGuest = {
                continueAsGuest = true
            }
        )
    } else if (signedInUser != null) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val credentialManager = remember(context) { CredentialManager.create(context) }

        key(signedInUser.uid) {
            val viewModel: VeriSenseViewModel = viewModel(
                key = signedInUser.uid,
                factory = viewModelFactory {
                    initializer {
                        val prefs = AppPreferences(context.applicationContext)
                        VeriSenseViewModel(
                            reportRepository = ScanReportRepository(context.applicationContext),
                            investigationRepository = InvestigationRepository(context.applicationContext),
                            aiMemoryRepository = AiMemoryRepository(context.applicationContext),
                            faceDatabaseRepository = FaceDatabaseRepository(context.applicationContext),
                            subjectBaselineRepository = SubjectBaselineRepository(context.applicationContext),
                            evidenceMediaStore = EvidenceMediaStore(context.applicationContext),
                            voiceBriefingSpeaker = JarvisVoiceBriefingEngine(context.applicationContext),
                            subjectDossierStore = SubjectDossierStore(context.applicationContext),
                            initialScanDurationSec = prefs.getLiveScanDurationSec(),
                            onSaveScanDuration = prefs::setLiveScanDurationSec,
                            initialLearnedRules = prefs.getAiFeedbackRules(),
                            onSaveLearnedRules = prefs::saveAiFeedbackRules,
                            initialThemeStyle = prefs.getThemeStyle(),
                            onSaveThemeStyle = prefs::setThemeStyle,
                            initialLocalAiConfig = prefs.getLocalAiConfig(),
                            onSaveLocalAiConfig = prefs::setLocalAiConfig,
                            initialShowLiveFaceLabels = prefs.getShowLiveFaceLabels(),
                            onSaveShowLiveFaceLabels = prefs::setShowLiveFaceLabels,
                            initialSoundEnabled = prefs.getSoundEnabled(),
                            onSaveSoundEnabled = prefs::setSoundEnabled,
                            initialVoiceBriefingsEnabled = prefs.getVoiceBriefingsEnabled(),
                            onSaveVoiceBriefingsEnabled = prefs::setVoiceBriefingsEnabled,
                            initialFaceProfiles = prefs.getEnrolledFaceProfiles(),
                            onSaveFaceProfiles = prefs::saveEnrolledFaceProfiles,
                            initialLiveFaceAutoMatch = prefs.getLiveFaceAutoMatchEnabled(),
                            onSaveLiveFaceAutoMatch = prefs::setLiveFaceAutoMatchEnabled,
                            bleSensorManager = BleBiometricSensorManager(context.applicationContext)
                        )
                    }
                }
            )
            VeriSenseApp(
                viewModel = viewModel,
                isSignedIn = true,
                userDisplayName = signedInUser.displayName?.takeIf { it.isNotBlank() }
                    ?: signedInUser.email?.takeIf { it.isNotBlank() }
                    ?: "Verified Operator",
                onAuthAction = {
                    continueAsGuest = false
                    signOutGoogle(
                        credentialManager = credentialManager,
                        scope = scope
                    )
                }
            )
        }
    } else {
        // Guest mode: strictly local in-memory reports, zero Firestore reads/writes.
        val context = LocalContext.current
        key("guest_session") {
            val viewModel: VeriSenseViewModel = viewModel(
                key = "guest_session",
                factory = viewModelFactory {
                    initializer {
                        val prefs = AppPreferences(context.applicationContext)
                        VeriSenseViewModel(
                            reportRepository = null,
                            investigationRepository = null,
                            aiMemoryRepository = null,
                            faceDatabaseRepository = null,
                            subjectBaselineRepository = null,
                            evidenceMediaStore = EvidenceMediaStore(context.applicationContext),
                            voiceBriefingSpeaker = JarvisVoiceBriefingEngine(context.applicationContext),
                            subjectDossierStore = SubjectDossierStore(context.applicationContext),
                            initialScanDurationSec = prefs.getLiveScanDurationSec(),
                            onSaveScanDuration = prefs::setLiveScanDurationSec,
                            initialLearnedRules = prefs.getAiFeedbackRules(),
                            onSaveLearnedRules = prefs::saveAiFeedbackRules,
                            initialThemeStyle = prefs.getThemeStyle(),
                            onSaveThemeStyle = prefs::setThemeStyle,
                            initialLocalAiConfig = prefs.getLocalAiConfig(),
                            onSaveLocalAiConfig = prefs::setLocalAiConfig,
                            initialShowLiveFaceLabels = prefs.getShowLiveFaceLabels(),
                            onSaveShowLiveFaceLabels = prefs::setShowLiveFaceLabels,
                            initialSoundEnabled = prefs.getSoundEnabled(),
                            onSaveSoundEnabled = prefs::setSoundEnabled,
                            initialVoiceBriefingsEnabled = prefs.getVoiceBriefingsEnabled(),
                            onSaveVoiceBriefingsEnabled = prefs::setVoiceBriefingsEnabled,
                            initialFaceProfiles = prefs.getEnrolledFaceProfiles(),
                            onSaveFaceProfiles = prefs::saveEnrolledFaceProfiles,
                            initialLiveFaceAutoMatch = prefs.getLiveFaceAutoMatchEnabled(),
                            onSaveLiveFaceAutoMatch = prefs::setLiveFaceAutoMatchEnabled,
                            bleSensorManager = BleBiometricSensorManager(context.applicationContext)
                        )
                    }
                }
            )
            VeriSenseApp(
                viewModel = viewModel,
                isSignedIn = false,
                userDisplayName = stringResource(R.string.guest_mode_label),
                onAuthAction = {
                    continueAsGuest = false
                }
            )
        }
    }
}

@Composable
fun VeriSenseApp(
    viewModel: VeriSenseViewModel,
    isSignedIn: Boolean,
    userDisplayName: String,
    onAuthAction: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val screenWatchState by ScreenCaptureStateHolder.liveState.collectAsStateWithLifecycle()
    val appContext = LocalContext.current
    val isFullScreen = uiState.activeTab == AppTab.SCANNER && uiState.isFullScreenScanner
    var showSettingsDialog by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = isFullScreen) {
        viewModel.exitFullScreenScanner()
    }

    BackHandler(enabled = !isFullScreen && uiState.activeTab != AppTab.SCANNER) {
        viewModel.selectTab(AppTab.SCANNER)
    }

    if (showSettingsDialog) {
        SettingsDialog(
            liveScanDurationSec = uiState.liveScanDurationSec,
            isScanRunning = uiState.scanPhase == ScanPhase.SCANNING,
            useFrontCamera = uiState.useFrontCamera,
            showEyeReticle = uiState.showEyeReticle,
            soundEnabled = uiState.soundEnabled,
            voiceBriefingsEnabled = uiState.voiceBriefingsEnabled,
            selectedTheme = uiState.themeStyle,
            showLiveFaceLabels = uiState.showLiveFaceLabels,
            localAiConfig = uiState.localAiConfig,
            isTestingLocalAi = uiState.isTestingLocalAi,
            localAiTestResult = uiState.localAiTestResult,
            onSelectTheme = viewModel::selectTheme,
            onPreviewThemeSound = viewModel::previewThemeSound,
            onPlaySoundboardEffect = viewModel::playSoundboardEffect,
            onToggleVoiceBriefings = viewModel::toggleVoiceBriefings,
            onPreviewVoiceBriefing = viewModel::previewVoiceBriefing,
            onToggleLiveFaceLabels = viewModel::toggleLiveFaceLabels,
            onUpdateLocalAiConfig = viewModel::updateLocalAiConfig,
            onTestLocalAi = viewModel::testLocalAiConnection,
            onUpdateDuration = viewModel::updateLiveScanDuration,
            onToggleCamera = viewModel::toggleCameraLens,
            onToggleEyeReticle = viewModel::toggleEyeReticle,
            onToggleSoundEffects = viewModel::toggleSoundEffects,
            onDismiss = { showSettingsDialog = false }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianVoid,
            contentWindowInsets = if (isFullScreen) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            topBar = {
                if (!isFullScreen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianSurface)
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            JarvisArcReactorEmblem(
                                size = 24.dp,
                                modifier = Modifier.testTag("topbar_jarvis_emblem")
                            )
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "${stringResource(R.string.app_name).uppercase()} // J.A.R.V.I.S.",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = CyanPulse,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (isSignedIn) EmeraldSignal else AmberCaution)
                                    )
                                }
                                Text(
                                    text = uiState.activeIdentifiedSubject?.let {
                                        "ID LOCK: ${it.fullName}"
                                    } ?: userDisplayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (uiState.activeIdentifiedSubject != null) {
                                        CyberMagenta
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showSettingsDialog = true },
                                modifier = Modifier.testTag("settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = stringResource(R.string.settings_open),
                                    tint = CyanPulse
                                )
                            }

                            IconButton(
                                onClick = { viewModel.toggleSoundEffects() },
                                modifier = Modifier.testTag("sound_fx_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (uiState.soundEnabled) {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    },
                                    contentDescription = stringResource(
                                        if (uiState.soundEnabled) {
                                            R.string.sound_fx_mute
                                        } else {
                                            R.string.sound_fx_enable
                                        }
                                    ),
                                    tint = if (uiState.soundEnabled) CyberMagenta else SlateTextSecondary
                                )
                            }

                            if (isSignedIn) {
                                Text(
                                    text = stringResource(R.string.cloud_sync_active),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldSignal
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                IconButton(
                                    onClick = onAuthAction,
                                    modifier = Modifier.testTag("sign_out_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = stringResource(R.string.sign_out),
                                        tint = CyanPulse
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = onAuthAction,
                                    modifier = Modifier.testTag("guest_sign_in_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Login,
                                        contentDescription = null,
                                        tint = CyanPulse,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.sign_in_action),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = CyanPulse
                                    )
                                }
                            }
                        }
                    }
                    if (screenWatchState.isActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(CyberMagenta.copy(alpha = 0.16f))
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .testTag("screen_watch_active_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "SCREEN WATCH • ${formatDurationClock(screenWatchState.elapsedSec)} • ${screenWatchState.probableOutcomeLabel.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberMagenta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "T ${screenWatchState.probableTruthPercent}% / L ${screenWatchState.probableLiePercent}% • " +
                                        screenWatchState.liveObservations.take(2).joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = {
                                    appContext.startService(
                                        ScreenCaptureService.createStopAndAnalyzeIntent(appContext)
                                    )
                                },
                                modifier = Modifier.testTag("banner_analyze_screen_button")
                            ) {
                                Text(
                                    text = "Analyze",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = CyanPulse
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        CyanPulse.copy(alpha = 0.85f),
                                        CyberMagenta.copy(alpha = 0.75f),
                                        CyanPulse.copy(alpha = 0.45f)
                                    )
                                )
                            )
                    )
                }
                }
            },
            bottomBar = {
                if (!useRail && !isFullScreen) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            CyberMagenta.copy(alpha = 0.7f),
                                            CyanPulse.copy(alpha = 0.9f),
                                            CyberMagenta.copy(alpha = 0.7f)
                                        )
                                    )
                                )
                        )
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = uiState.activeTab == AppTab.SCANNER,
                                onClick = { viewModel.selectTab(AppTab.SCANNER) },
                                modifier = Modifier.testTag("nav_scanner_tab"),
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == AppTab.SCANNER) {
                                            Icons.Filled.CenterFocusStrong
                                        } else {
                                            Icons.Outlined.CenterFocusStrong
                                        },
                                        contentDescription = stringResource(R.string.nav_live_scanner)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.nav_live_scanner),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPulse,
                                    selectedTextColor = CyanPulse,
                                    indicatorColor = CyanContainer,
                                    unselectedIconColor = SlateTextSecondary,
                                    unselectedTextColor = SlateTextSecondary
                                )
                            )
                            NavigationBarItem(
                                selected = uiState.activeTab == AppTab.VIDEO_IMPORT,
                                onClick = { viewModel.selectTab(AppTab.VIDEO_IMPORT) },
                                modifier = Modifier.testTag("nav_video_import_tab"),
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == AppTab.VIDEO_IMPORT) {
                                            Icons.Filled.VideoFile
                                        } else {
                                            Icons.Outlined.VideoFile
                                        },
                                        contentDescription = stringResource(R.string.nav_import_video)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.nav_import_video),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPulse,
                                    selectedTextColor = CyanPulse,
                                    indicatorColor = CyanContainer,
                                    unselectedIconColor = SlateTextSecondary,
                                    unselectedTextColor = SlateTextSecondary
                                )
                            )
                            NavigationBarItem(
                                selected = uiState.activeTab == AppTab.LOOKUP,
                                onClick = { viewModel.selectTab(AppTab.LOOKUP) },
                                modifier = Modifier.testTag("nav_lookup_tab"),
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == AppTab.LOOKUP) {
                                            Icons.Filled.PersonSearch
                                        } else {
                                            Icons.Outlined.PersonSearch
                                        },
                                        contentDescription = stringResource(R.string.nav_person_lookup)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.nav_person_lookup),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyberMagenta,
                                    selectedTextColor = CyberMagenta,
                                    indicatorColor = CyberMagenta.copy(alpha = 0.22f),
                                    unselectedIconColor = SlateTextSecondary,
                                    unselectedTextColor = SlateTextSecondary
                                )
                            )
                            NavigationBarItem(
                                selected = uiState.activeTab == AppTab.REPORT,
                                onClick = { viewModel.selectTab(AppTab.REPORT) },
                                modifier = Modifier.testTag("nav_report_tab"),
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == AppTab.REPORT) {
                                            Icons.Filled.Analytics
                                        } else {
                                            Icons.Outlined.Analytics
                                        },
                                        contentDescription = stringResource(R.string.nav_ai_report)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.nav_ai_report),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPulse,
                                    selectedTextColor = CyanPulse,
                                    indicatorColor = CyanContainer,
                                    unselectedIconColor = SlateTextSecondary,
                                    unselectedTextColor = SlateTextSecondary
                                )
                            )
                            NavigationBarItem(
                                selected = uiState.activeTab == AppTab.INVESTIGATIONS,
                                onClick = { viewModel.selectTab(AppTab.INVESTIGATIONS) },
                                modifier = Modifier.testTag("nav_investigations_tab"),
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == AppTab.INVESTIGATIONS) {
                                            Icons.Filled.FolderSpecial
                                        } else {
                                            Icons.Outlined.FolderSpecial
                                        },
                                        contentDescription = stringResource(R.string.nav_investigations)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(R.string.nav_investigations),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyberMagenta,
                                    selectedTextColor = CyberMagenta,
                                    indicatorColor = CyberMagenta.copy(alpha = 0.22f),
                                    unselectedIconColor = SlateTextSecondary,
                                    unselectedTextColor = SlateTextSecondary
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !isFullScreen) {
                    NavigationRail(containerColor = ObsidianSurface) {
                        NavigationRailItem(
                            selected = uiState.activeTab == AppTab.SCANNER,
                            onClick = { viewModel.selectTab(AppTab.SCANNER) },
                            modifier = Modifier.testTag("nav_scanner_rail"),
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeTab == AppTab.SCANNER) {
                                        Icons.Filled.CenterFocusStrong
                                    } else {
                                        Icons.Outlined.CenterFocusStrong
                                    },
                                    contentDescription = stringResource(R.string.nav_live_scanner)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_live_scanner)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CyanPulse,
                                selectedTextColor = CyanPulse,
                                indicatorColor = CyanContainer,
                                unselectedIconColor = SlateTextSecondary,
                                unselectedTextColor = SlateTextSecondary
                            )
                        )
                        NavigationRailItem(
                            selected = uiState.activeTab == AppTab.VIDEO_IMPORT,
                            onClick = { viewModel.selectTab(AppTab.VIDEO_IMPORT) },
                            modifier = Modifier.testTag("nav_video_import_rail"),
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeTab == AppTab.VIDEO_IMPORT) {
                                        Icons.Filled.VideoFile
                                    } else {
                                        Icons.Outlined.VideoFile
                                    },
                                    contentDescription = stringResource(R.string.nav_import_video)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_import_video)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CyanPulse,
                                selectedTextColor = CyanPulse,
                                indicatorColor = CyanContainer,
                                unselectedIconColor = SlateTextSecondary,
                                unselectedTextColor = SlateTextSecondary
                            )
                        )
                        NavigationRailItem(
                            selected = uiState.activeTab == AppTab.LOOKUP,
                            onClick = { viewModel.selectTab(AppTab.LOOKUP) },
                            modifier = Modifier.testTag("nav_lookup_rail"),
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeTab == AppTab.LOOKUP) {
                                        Icons.Filled.PersonSearch
                                    } else {
                                        Icons.Outlined.PersonSearch
                                    },
                                    contentDescription = stringResource(R.string.nav_person_lookup)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_person_lookup)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CyberMagenta,
                                selectedTextColor = CyberMagenta,
                                indicatorColor = CyberMagenta.copy(alpha = 0.22f),
                                unselectedIconColor = SlateTextSecondary,
                                unselectedTextColor = SlateTextSecondary
                            )
                        )
                        NavigationRailItem(
                            selected = uiState.activeTab == AppTab.REPORT,
                            onClick = { viewModel.selectTab(AppTab.REPORT) },
                            modifier = Modifier.testTag("nav_report_rail"),
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeTab == AppTab.REPORT) {
                                        Icons.Filled.Analytics
                                    } else {
                                        Icons.Outlined.Analytics
                                    },
                                    contentDescription = stringResource(R.string.nav_ai_report)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_ai_report)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CyanPulse,
                                selectedTextColor = CyanPulse,
                                indicatorColor = CyanContainer,
                                unselectedIconColor = SlateTextSecondary,
                                unselectedTextColor = SlateTextSecondary
                            )
                        )
                        NavigationRailItem(
                            selected = uiState.activeTab == AppTab.INVESTIGATIONS,
                            onClick = { viewModel.selectTab(AppTab.INVESTIGATIONS) },
                            modifier = Modifier.testTag("nav_investigations_rail"),
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeTab == AppTab.INVESTIGATIONS) {
                                        Icons.Filled.FolderSpecial
                                    } else {
                                        Icons.Outlined.FolderSpecial
                                    },
                                    contentDescription = stringResource(R.string.nav_investigations)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_investigations)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CyberMagenta,
                                selectedTextColor = CyberMagenta,
                                indicatorColor = CyberMagenta.copy(alpha = 0.22f),
                                unselectedIconColor = SlateTextSecondary,
                                unselectedTextColor = SlateTextSecondary
                            )
                        )
                    }
                }

                when (uiState.activeTab) {
                    AppTab.SCANNER -> ScannerScreen(
                        uiState = uiState,
                        facialAnalyzer = viewModel.facialAnalyzer,
                        onStartAudio = viewModel::startAudioCapture,
                        onStopAudio = viewModel::stopAudioCapture,
                        onToggleCamera = viewModel::toggleCameraLens,
                        onToggleEyeReticle = viewModel::toggleEyeReticle,
                        onToggleFullScreen = viewModel::toggleFullScreenScanner,
                        onQuestionChange = viewModel::updateQuestionText,
                        onStartCalibration = viewModel::startCalibration,
                        onStartScan = viewModel::startLiveScan,
                        onStopAndAnalyze = { viewModel.stopScanAndAnalyze() },
                        onCancelPhase = viewModel::cancelActivePhase,
                        onClearIdentifiedSubject = viewModel::clearActiveIdentifiedSubject,
                        onSelectFollowUpQuestion = { q ->
                            viewModel.applyFollowUpQuestion(q, navigateToScanner = false)
                        },
                        onInspectViewerSpot = viewModel::inspectViewerSpot,
                        onDismissSpotProbe = viewModel::dismissViewerSpotProbe,
                        onToggleTargetLock = viewModel::toggleTargetLockOn,
                        onLockTargetById = viewModel::lockTargetByTrackingId,
                        onCycleLockedTarget = viewModel::cycleLockedTarget,
                        onSaveSubjectBaseline = { viewModel.saveCurrentBaselineForSubject() },
                        onApplySubjectBaseline = viewModel::applySubjectBaseline,
                        onDismissBaselineStatus = viewModel::clearBaselineStatusMessage,
                        onMarkQuestionBookmark = { viewModel.markQuestionBookmark() },
                        onToggleAutoBookmarkPauses = viewModel::toggleAutoBookmarkPauses,
                        onUseLiveCoachQuestion = viewModel::useLiveCoachQuestion,
                        onSharpenLiveCoachWithAi = viewModel::sharpenLiveCoachWithAi,
                        onDismissLiveCoach = viewModel::dismissLiveCoach,
                        onToggleBiometricHeatmap = viewModel::toggleBiometricHeatmap,
                        onArmLatencyTimer = { viewModel.armQuestionLatencyTimer() },
                        onSelectPlaybook = { pb -> viewModel.selectInterviewPlaybook(pb) },
                        onAdvancePlaybookStep = viewModel::advancePlaybookStep,
                        onStopPlaybook = viewModel::stopInterviewPlaybook,
                        onLogClaimStatement = viewModel::logLiveClaimStatement,
                        onRunAiClaimRadar = viewModel::runAiClaimRadarScan,
                        onStartBleScan = viewModel::startBleSensorScan,
                        onStopBleScan = viewModel::stopBleSensorScan,
                        onConnectBleDevice = viewModel::connectBleSensor,
                        onDisconnectBleDevice = viewModel::disconnectBleSensor,
                        onCaptureBleBaseline = viewModel::captureBleBaseline,
                        modifier = Modifier.weight(1f)
                    )

                    AppTab.VIDEO_IMPORT -> VideoImportScreen(
                        uiState = uiState,
                        onVideoSelected = viewModel::loadImportedVideo,
                        onClearVideo = viewModel::clearImportedVideo,
                        onQuestionContextChange = viewModel::updateVideoQuestionContext,
                        onAnalyzeVideo = viewModel::analyzeImportedVideo,
                        screenWatchState = screenWatchState,
                        modifier = Modifier.weight(1f)
                    )

                    AppTab.LOOKUP -> PersonLookupScreen(
                        uiState = uiState,
                        onQueryChange = viewModel::updatePersonLookupQuery,
                        onSelectPlatform = viewModel::selectPersonLookupPlatform,
                        onAttachReferenceFrame = viewModel::attachPersonLookupFrame,
                        onClearReferenceFrame = viewModel::clearPersonLookupFrame,
                        onRunLookup = viewModel::runPersonLookup,
                        onPrefillFromLatestReport = {
                            viewModel.prefillPersonLookupFromReport(null, navigateToLookup = false)
                        },
                        onPinCandidateToFeed = viewModel::pinCandidateToLiveFeed,
                        onClearPinnedSubject = viewModel::clearActiveIdentifiedSubject,
                        onOpenLiveFeed = { viewModel.selectTab(AppTab.SCANNER) },
                        onRunFaceDbSearch = { viewModel.runFaceDatabaseSearch() },
                        onEnrollFaceProfile = { name, role, org, handle, notes ->
                            viewModel.enrollFaceProfile(
                                fullName = name,
                                roleOrTitle = role,
                                organization = org,
                                primaryHandle = handle,
                                notes = notes
                            )
                        },
                        onDeleteFaceProfile = viewModel::deleteFaceProfile,
                        onPinEnrolledFace = { profile, pct ->
                            viewModel.pinEnrolledFaceToLiveFeed(profile, matchPercent = pct)
                        },
                        onCrossCheckFaceInSocial = viewModel::crossCheckFaceMatchInSocialLookup,
                        onToggleLiveFaceAutoMatch = viewModel::toggleLiveFaceAutoMatch,
                        onCaptureLiveCameraFace = viewModel::captureLiveCameraFaceForLookup,
                        onDismissFaceDbStatus = viewModel::clearFaceDbStatusMessage,
                        modifier = Modifier.weight(1f)
                    )

                    AppTab.REPORT -> ReportScreen(
                        uiState = uiState,
                        onSelectReport = viewModel::selectReport,
                        onDeleteReport = viewModel::deleteReport,
                        onSaveInvestigation = viewModel::saveInvestigationFromReport,
                        onOpenInvestigations = { viewModel.selectTab(AppTab.INVESTIGATIONS) },
                        onDismissStatusMessage = viewModel::clearInvestigationStatusMessage,
                        onNavigateToScanner = { viewModel.selectTab(AppTab.SCANNER) },
                        onSubmitAiCorrection = viewModel::submitAiCorrection,
                        onDeleteLearnedRule = viewModel::deleteLearnedRule,
                        onIdentifySubject = { report ->
                            viewModel.prefillPersonLookupFromReport(report, navigateToLookup = true)
                        },
                        onSpeakBriefing = viewModel::speakReportBriefing,
                        onAskFollowUp = { q ->
                            viewModel.applyFollowUpQuestion(q, navigateToScanner = true)
                        },
                        onCompareReportMoment = viewModel::compareReportMomentWithAi,
                        onCompareTwoReports = viewModel::compareTwoReportsWithAi,
                        modifier = Modifier.weight(1f)
                    )

                    AppTab.INVESTIGATIONS -> InvestigationsScreen(
                        uiState = uiState,
                        isSignedIn = isSignedIn,
                        onCreateInvestigation = viewModel::createStandaloneInvestigation,
                        onUpdateInvestigation = viewModel::updateInvestigation,
                        onDeleteInvestigation = viewModel::deleteInvestigation,
                        onOpenLinkedReport = viewModel::openLinkedReport,
                        onDismissStatusMessage = viewModel::clearInvestigationStatusMessage,
                        onNavigateToScanner = { viewModel.selectTab(AppTab.SCANNER) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
