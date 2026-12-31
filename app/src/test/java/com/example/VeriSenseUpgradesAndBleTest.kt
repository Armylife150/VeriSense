package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ClaimCategory
import com.example.ai.ClaimClashAlert
import com.example.ai.ClaimContradictionRadar
import com.example.ai.ClaimRadarState
import com.example.ai.ExtractedClaim
import com.example.ai.VeriSenseAiRepository
import com.example.model.AiCueAnalysisReport
import com.example.model.BaselineProfile
import com.example.model.BiometricHeatmapZones
import com.example.model.CrossInterviewComparisonState
import com.example.model.EyeTelemetry
import com.example.model.FacialMicroTelemetry
import com.example.model.ModalityBreakdown
import com.example.model.ScanMomentSnapshot
import com.example.model.ScanWindowSummary
import com.example.model.VoiceBreathTelemetry
import com.example.sensors.BleBiometricReading
import com.example.sensors.BleConnectionStatus
import com.example.sensors.BleDiscoveredDevice
import com.example.sensors.BleGattParsers
import com.example.sensors.BleSensorKind
import com.example.sensors.BleSensorUiState
import com.example.sensors.ForensicPdfExporter
import com.example.sensors.InterviewPlaybookEngine
import com.example.sensors.LatencyClassification
import com.example.sensors.PlaybookRunnerState
import com.example.sensors.PlaybookStepResult
import com.example.sensors.PlaybookStepType
import com.example.sensors.ResponseLatencyChronometer
import com.example.sensors.ResponseLatencyEvent
import com.example.sensors.ResponseLatencyState
import com.example.sensors.SubjectDossierProfile
import com.example.sensors.SubjectStatementRecord
import com.example.ui.components.BleHudLivePill
import com.example.ui.components.BleSensorPairingCard
import com.example.ui.components.CrossInterviewCompareLab
import com.example.ui.components.LiveClaimRadarCard
import com.example.ui.components.PlaybookRunnerCard
import com.example.ui.components.ReportBleBiometricCard
import com.example.ui.components.ReportClaimTimelineCard
import com.example.ui.components.ReportPlaybookCqtSummaryCard
import com.example.ui.components.ResponseLatencyChronometerStrip
import com.example.ui.theme.VeriSenseTheme
import com.example.viewmodel.VeriSenseViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VeriSenseUpgradesAndBleTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // UPGRADE 1: Live Biometric Heatmap Visor Overlay
    // =========================================================================

    @Test
    fun `heatmap zones compute low heat on calm face and high blooms on stressed regions`() {
        val calmEye = EyeTelemetry(
            faceDetected = true,
            pupilDilationRatio = 0.33f,
            pupilBaselineDeltaPercent = 2f,
            blinkRatePerMin = 14f,
            saccadeVelocity = 0.1f
        )
        val calmFacial = FacialMicroTelemetry(
            browTension = 0.15f,
            lipCompression = 0.12f,
            mouthAsymmetry = 0.08f,
            headMicroTremor = 0.08f
        )
        val calmZones = BiometricHeatmapZones.fromTelemetry(calmEye, calmFacial)
        assertTrue(calmZones.ocularHeat < 0.35f)
        assertTrue(calmZones.browHeat < 0.35f)
        assertTrue(calmZones.oralHeat < 0.35f)
        assertTrue(calmZones.cranialStabilityHeat < 0.35f)
        assertEquals("Calm Baseline", calmZones.dominantZone)

        val stressedEye = EyeTelemetry(
            faceDetected = true,
            pupilDilationRatio = 0.62f,
            pupilBaselineDeltaPercent = 28f,
            blinkRatePerMin = 34f,
            saccadeVelocity = 0.85f
        )
        val stressedFacial = FacialMicroTelemetry(
            browTension = 0.86f,
            lipCompression = 0.88f,
            mouthAsymmetry = 0.74f,
            headMicroTremor = 0.78f
        )
        val hotZones = BiometricHeatmapZones.fromTelemetry(stressedEye, stressedFacial)
        assertTrue("Expected high ocular heat, got ${hotZones.ocularHeat}", hotZones.ocularHeat > 0.60f)
        assertTrue("Expected high brow heat, got ${hotZones.browHeat}", hotZones.browHeat > 0.75f)
        assertTrue("Expected high oral heat, got ${hotZones.oralHeat}", hotZones.oralHeat > 0.75f)
        assertTrue("Expected high cranial heat, got ${hotZones.cranialStabilityHeat}", hotZones.cranialStabilityHeat > 0.65f)

        val noFace = BiometricHeatmapZones.fromTelemetry(EyeTelemetry(faceDetected = false), calmFacial)
        assertEquals(0f, noFace.ocularHeat, 0.001f)
        assertEquals(0f, noFace.browHeat, 0.001f)
    }

    @Test
    fun `viewmodel toggles biometric heatmap visor state`() {
        val vm = VeriSenseViewModel(aiRepository = VeriSenseAiRepository())
        assertFalse(vm.uiState.value.showBiometricHeatmap)
        vm.toggleBiometricHeatmap()
        assertTrue(vm.uiState.value.showBiometricHeatmap)
        vm.toggleBiometricHeatmap()
        assertFalse(vm.uiState.value.showBiometricHeatmap)
    }

    // =========================================================================
    // UPGRADE 2: Response Latency & Cognitive Load Chronometer
    // =========================================================================

    @Test
    fun `response latency chronometer ignores debounce, adapts control baseline, and classifies bands`() {
        val chronometer = ResponseLatencyChronometer()
        val t0 = 10_000L

        // Arm a CONTROL question and send voice inside 180ms debounce — must NOT trigger
        chronometer.armQuestion(
            questionText = "State your full name.",
            timestampLabel = "00:05",
            questionTypeTag = "CONTROL",
            nowMs = t0
        )
        val debounced = chronometer.onTelemetryTick(
            eye = EyeTelemetry(faceDetected = true),
            facial = FacialMicroTelemetry(),
            voice = VoiceBreathTelemetry(isVoiceDetected = true),
            bystanderAudioSuppressed = false,
            nowMs = t0 + 100L
        )
        assertTrue("Should remain armed during 180ms debounce", debounced.isAwaitingResponse)

        // Trigger at 900ms — captures CONTROL baseline
        val controlCaptured = chronometer.onTelemetryTick(
            eye = EyeTelemetry(faceDetected = true, lockedTargetSpeakingLikely = true),
            facial = FacialMicroTelemetry(lipArticulationRate = 0.65f),
            voice = VoiceBreathTelemetry(isVoiceDetected = true),
            bystanderAudioSuppressed = false,
            nowMs = t0 + 900L
        )
        assertFalse(controlCaptured.isAwaitingResponse)
        assertEquals(900L, controlCaptured.lastEvent?.latencyMs)
        assertEquals("Voice + Lip-Sync", controlCaptured.lastEvent?.triggerChannel)
        assertEquals(900L, controlCaptured.baselineLatencyMs)

        // Bystander speech suppressed must NOT trigger voice onset when lips are still
        chronometer.armQuestion(
            questionText = "Were you at the warehouse?",
            timestampLabel = "00:18",
            questionTypeTag = "CRITICAL",
            nowMs = t0 + 5_000L
        )
        val suppressedState = chronometer.onTelemetryTick(
            eye = EyeTelemetry(faceDetected = true, lockedTargetSpeakingLikely = false),
            facial = FacialMicroTelemetry(lipArticulationRate = 0.05f, lipAperture = 0.04f),
            voice = VoiceBreathTelemetry(isVoiceDetected = true),
            bystanderAudioSuppressed = true,
            nowMs = t0 + 6_200L
        )
        assertTrue("Bystander speech must not trigger subject onset", suppressedState.isAwaitingResponse)

        // Subject answers at +3,400ms via lip articulation -> PROLONGED_HESITATION
        val prolonged = chronometer.onTelemetryTick(
            eye = EyeTelemetry(faceDetected = true, lockedTargetSpeakingLikely = true),
            facial = FacialMicroTelemetry(lipArticulationRate = 0.60f),
            voice = VoiceBreathTelemetry(isVoiceDetected = false),
            bystanderAudioSuppressed = false,
            nowMs = t0 + 8_400L
        )
        assertFalse(prolonged.isAwaitingResponse)
        assertEquals(3_400L, prolonged.lastEvent?.latencyMs)
        assertEquals(LatencyClassification.PROLONGED_HESITATION, prolonged.lastEvent?.classification)
        assertEquals("Lip Articulation", prolonged.lastEvent?.triggerChannel)

        assertEquals(LatencyClassification.REHEARSED_FAST, ResponseLatencyChronometer.classifyLatency(280L, 1_000L))
        assertEquals(LatencyClassification.NORMAL_BASELINE, ResponseLatencyChronometer.classifyLatency(1_050L, 1_000L))
        assertEquals(LatencyClassification.DELAYED_COGNITIVE, ResponseLatencyChronometer.classifyLatency(2_000L, 1_000L))
        assertEquals(LatencyClassification.PROLONGED_HESITATION, ResponseLatencyChronometer.classifyLatency(3_200L, 1_000L))
    }

    // =========================================================================
    // UPGRADE 3: Control-vs.-Critical Interview Playbook Runner (CQT Deck)
    // =========================================================================

    @Test
    fun `playbook engine computes control vs critical stress delta and formats prompt`() {
        assertEquals(4, InterviewPlaybookEngine.builtInPlaybooks.size)
        val deck = InterviewPlaybookEngine.builtInPlaybooks.first()
        val results = listOf(
            PlaybookStepResult(0, PlaybookStepType.CONTROL_WARMUP, "Name?", 24, 20, 820L, "00:05"),
            PlaybookStepResult(1, PlaybookStepType.NEUTRAL_BASELINE, "Morning?", 28, 24, 900L, "00:15"),
            PlaybookStepResult(2, PlaybookStepType.CRITICAL_PROBE, "Involved?", 76, 68, 2_350L, "00:28"),
            PlaybookStepResult(3, PlaybookStepType.REVERSE_CHRONOLOGY, "Walk backward", 82, 72, 2_850L, "00:42")
        )
        val summary = InterviewPlaybookEngine.computeComparisonSummary(deck.title, results)
        assertNotNull(summary)
        assertEquals(26, summary!!.controlAvgStress)
        assertEquals(79, summary.criticalAvgStress)
        assertEquals(53, summary.stressDelta)
        assertEquals(860L, summary.controlAvgLatencyMs)
        assertEquals(2_600L, summary.criticalAvgLatencyMs)
        assertEquals(1_740L, summary.latencyDeltaMs)
        assertTrue(summary.cqtVerdictLabel.contains("Strong Critical Reactivity", ignoreCase = true))

        val promptBlock = InterviewPlaybookEngine.formatForGeminiPrompt(summary)
        assertTrue(promptBlock.contains("CONTROL-VS.-CRITICAL"))
        assertTrue(promptBlock.contains("+53"))
    }

    @Test
    fun `viewmodel selects, advances, and stops CQT playbook with latency arming`() {
        val vm = VeriSenseViewModel(aiRepository = VeriSenseAiRepository())
        val deck = InterviewPlaybookEngine.builtInPlaybooks.first()
        vm.selectInterviewPlaybook(deck.id)
        assertTrue(vm.uiState.value.playbookRunnerState.isActive)
        assertEquals(0, vm.uiState.value.playbookRunnerState.activeStepIndex)
        assertTrue(vm.uiState.value.latencyState.isAwaitingResponse)

        vm.advancePlaybookStep()
        assertEquals(1, vm.uiState.value.playbookRunnerState.activeStepIndex)
        assertEquals(1, vm.uiState.value.playbookRunnerState.stepResults.size)

        vm.stopInterviewPlaybook()
        assertFalse(vm.uiState.value.playbookRunnerState.isActive)
    }

    // =========================================================================
    // UPGRADE 4: Real-Time Claim & Contradiction Radar
    // =========================================================================

    @Test
    fun `claim radar extracts entities, detects time, person and polarity clashes, and seeds dossier`() {
        val dossier = SubjectDossierProfile(
            normalizedKey = "alex_mercer",
            fullName = "Alex Mercer",
            statementHistory = listOf(
                SubjectStatementRecord(
                    timestampMs = 1_000L,
                    question = "Where were you at 9pm?",
                    responseSummary = "I was completely alone at the office at 9:00 pm and paid $200.",
                    truthPercent = 70,
                    liePercent = 30,
                    verdictBand = "Mostly Consistent"
                )
            )
        )
        val seeded = ClaimContradictionRadar.seedPriorClaimsFromDossier(dossier)
        assertTrue("Expected seeded claims from dossier", seeded.isNotEmpty())
        assertTrue(seeded.all { it.isFromPriorSession })

        val live1 = ClaimContradictionRadar.extractClaimsFromText(
            rawText = "I left with Sarah from the hotel at 11:30 pm and I never took $500.",
            timestampLabel = "00:22"
        )
        val live2 = ClaimContradictionRadar.extractClaimsFromText(
            rawText = "Actually yes I admit I saw Mark at 10:15 pm.",
            timestampLabel = "00:45"
        )
        val allClaims = seeded + live1 + live2
        val clashes = ClaimContradictionRadar.detectClashes(allClaims)
        assertTrue("Expected multiple clashes, got $clashes", clashes.size >= 2)
        assertTrue(clashes.any { it.category == ClaimCategory.TIME })
        assertTrue(clashes.any { it.category == ClaimCategory.PERSON })
        assertTrue(clashes.any { it.category == ClaimCategory.POLARITY })

        val promptXml = ClaimContradictionRadar.formatForGeminiPrompt(allClaims, clashes)
        assertTrue(promptXml.contains("<claim_radar>"))
    }

    @Test
    fun `viewmodel live claim logger updates claims and triggers clash alert`() {
        val vm = VeriSenseViewModel(aiRepository = VeriSenseAiRepository())
        vm.logLiveClaimStatement("I arrived at 8:00 pm completely alone.")
        assertTrue(vm.uiState.value.claimRadarState.claims.isNotEmpty())
        assertTrue(vm.uiState.value.claimRadarState.clashes.isEmpty())

        vm.logLiveClaimStatement("I got there at 10:30 pm with David.")
        assertTrue(
            "Expected live contradiction alerts",
            vm.uiState.value.claimRadarState.clashes.isNotEmpty()
        )
    }

    // =========================================================================
    // UPGRADE 5 + REPORT & PDF INTEGRATION
    // =========================================================================

    @Test
    fun `ai repository parseReportJson preserves latency, playbook, claims, clashes, BLE, and PDF export succeeds`() {
        val repo = VeriSenseAiRepository()
        val bleReading = BleBiometricReading(
            deviceName = "Omron Evolv",
            deviceAddress = "AA:BB:CC:DD:EE:01",
            sensorKind = BleSensorKind.BLOOD_PRESSURE,
            systolicMmHg = 148,
            diastolicMmHg = 92,
            meanArterialMmHg = 111,
            pulseBpm = 98,
            hrvRmssdMs = 19.5f,
            spo2Percent = 98,
            baselineSystolicMmHg = 122,
            baselinePulseBpm = 72
        )
        val latencyEvent = ResponseLatencyEvent(
            timestampLabel = "00:14",
            questionText = "Did you transfer the funds?",
            questionTypeTag = "CRITICAL",
            latencyMs = 2_450L,
            baselineLatencyMs = 880L,
            deltaMs = 1_570L,
            classification = LatencyClassification.DELAYED_COGNITIVE,
            triggerChannel = "Voice + Lip-Sync"
        )
        val playbookSummary = InterviewPlaybookEngine.computeComparisonSummary(
            playbookTitle = "Financial / Trust Inquiry",
            results = listOf(
                PlaybookStepResult(0, PlaybookStepType.CONTROL_WARMUP, "Role?", 22, 18, 820L, "00:05"),
                PlaybookStepResult(1, PlaybookStepType.CRITICAL_PROBE, "Transfer?", 74, 66, 2_450L, "00:14")
            )
        )
        val claims = ClaimContradictionRadar.extractClaimsFromText("I left at 8:00 pm alone.", "00:10") +
            ClaimContradictionRadar.extractClaimsFromText("I left at 11:00 pm with Sam.", "00:35")
        val clashes = ClaimContradictionRadar.detectClashes(claims)

        val summary = ScanWindowSummary(
            question = "Did you transfer the funds?",
            durationSec = 45,
            baseline = BaselineProfile(isCalibrated = true, subjectName = "Jordan Vance"),
            avgPupilRatio = 0.44f,
            peakPupilDeltaPercent = 24f,
            avgBlinkRatePerMin = 24f,
            rapidSaccadeCount = 6,
            gazeZonesObserved = listOf("Center", "Upper-Right"),
            peakBrowTension = 0.62f,
            peakLipCompression = 0.71f,
            microCuesObserved = listOf("AU24 Lip Press", "AU4 Brow Furrow"),
            avgHeadMicroTremor = 0.30f,
            avgBreathRateBpm = 20f,
            peakBreathIrregularity = 0.45f,
            avgPitchHz = 188f,
            peakPitchDeltaPercent = 18f,
            avgVocalJitterPercent = 3.4f,
            peakSpectralTension = 0.62f,
            responseFaceFrame = null,
            closeUpEyeStrip = null,
            recordedAudioWav = null,
            latencyEvents = listOf(latencyEvent),
            playbookSummary = playbookSummary,
            extractedClaims = claims,
            claimClashes = clashes,
            bleReading = bleReading
        )

        val rawJson = """
            {
              "truthLikelihoodPercent": 34,
              "lieLikelihoodPercent": 66,
              "stressDeceptionIndex": 68,
              "verdictBand": "Elevated Stress & Tension",
              "executiveSummary": "Cardiovascular and facial tension surged during the critical probe.",
              "confidenceNote": "High multimodal convergence across BP cuff, latency, and ocular cues.",
              "keyCues": ["+26 mmHg systolic jump on critical probe", "2.45s delayed onset"]
            }
        """.trimIndent()

        val report = repo.parseReportJson(rawJson, summary)
        assertEquals(1, report.latencyEvents.size)
        assertEquals(2_450L, report.latencyEvents.first().latencyMs)
        assertNotNull(report.playbookSummary)
        assertEquals(52, report.playbookSummary?.stressDelta)
        assertTrue(report.extractedClaims.isNotEmpty())
        assertTrue(report.claimClashes.isNotEmpty())
        assertEquals(148, report.bleReading?.systolicMmHg)
        assertEquals(92, report.bleReading?.diastolicMmHg)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val pdfFile = ForensicPdfExporter.generateDossierPdf(context, report)
        assertTrue("Expected generated PDF file to exist", pdfFile.exists())
        assertTrue("Expected non-empty PDF bytes", pdfFile.length() > 400L)
        pdfFile.delete()
    }

    // =========================================================================
    // BLUETOOTH BLE BIOMETRIC SENSOR PARSERS (BP CUFF / HR+HRV / SPO2)
    // =========================================================================

    @Test
    fun `BLE IEEE-11073 SFLOAT-16 decodes positive, fractional, negative-exponent, and NaN values`() {
        assertEquals(120f, BleGattParsers.parseSfloat16(byteArrayOf(0x78, 0x00), 0)!!, 0.01f)
        assertEquals(16.0f, BleGattParsers.parseSfloat16(byteArrayOf(0xA0.toByte(), 0xF0.toByte()), 0)!!, 0.01f)
        assertNull(BleGattParsers.parseSfloat16(byteArrayOf(0xFF.toByte(), 0x07), 0))
    }

    @Test
    fun `BLE 0x2A35 Blood Pressure parser decodes mmHg with pulse and kPa with timestamp`() {
        val mmHgPayload = byteArrayOf(
            0x04,
            0x8A.toByte(), 0x00,
            0x58, 0x00,
            0x69, 0x00,
            0x54, 0x00
        )
        val parsedMmHg = BleGattParsers.parseBloodPressureMeasurement(mmHgPayload)
        assertNotNull(parsedMmHg)
        assertEquals(138, parsedMmHg!!.systolicMmHg)
        assertEquals(88, parsedMmHg.diastolicMmHg)
        assertEquals(105, parsedMmHg.meanArterialMmHg)
        assertEquals(84, parsedMmHg.pulseBpm)

        val kpaPayload = byteArrayOf(
            0x07,
            0xA0.toByte(), 0xF0.toByte(),
            0x6A, 0xF0.toByte(),
            0x7C, 0xF0.toByte(),
            0xEA.toByte(), 0x07, 0x05, 0x01, 0x0C, 0x00, 0x00,
            0x48, 0x00
        )
        val parsedKpa = BleGattParsers.parseBloodPressureMeasurement(kpaPayload)
        assertNotNull(parsedKpa)
        assertEquals(120, parsedKpa!!.systolicMmHg)
        assertEquals(80, parsedKpa.diastolicMmHg)
        assertEquals(93, parsedKpa.meanArterialMmHg)
        assertEquals(72, parsedKpa.pulseBpm)

        val cuffMmHg = BleGattParsers.parseIntermediateCuffPressure(byteArrayOf(0x00, 0x9C.toByte(), 0x00))
        assertEquals(156, cuffMmHg)
    }

    @Test
    fun `BLE 0x2A37 Heart Rate parser decodes 8-bit, 16-bit BPM, and RR-interval HRV RMSSD`() {
        val hr8WithRr = byteArrayOf(
            0x10,
            78,
            0x20, 0x03,
            0x48, 0x03,
            0x2A, 0x03
        )
        val parsed8 = BleGattParsers.parseHeartRateMeasurement(hr8WithRr)
        assertNotNull(parsed8)
        assertEquals(78, parsed8!!.bpm)
        assertEquals(3, parsed8.rrIntervalsMs.size)
        assertNotNull(parsed8.hrvRmssdMs)
        assertTrue("Expected RMSSD near 34.5ms, got ${parsed8.hrvRmssdMs}", parsed8.hrvRmssdMs!! in 30f..40f)

        val hr16 = byteArrayOf(0x01, 0x84.toByte(), 0x00)
        val parsed16 = BleGattParsers.parseHeartRateMeasurement(hr16)
        assertNotNull(parsed16)
        assertEquals(132, parsed16!!.bpm)
        assertNull(parsed16.hrvRmssdMs)
    }

    @Test
    fun `BLE 0x2A5E Pulse Oximeter parser and autonomic stress bonus compute accurately`() {
        val plx = BleGattParsers.parsePlxMeasurement(byteArrayOf(0x00, 0x62, 0x00, 0x58, 0x00))
        assertNotNull(plx)
        assertEquals(98, plx!!.spo2Percent)
        assertEquals(88, plx.pulseBpm)

        assertEquals(BleSensorKind.BLOOD_PRESSURE, BleGattParsers.inferSensorKindFromName("OMRON HEM-7600T"))
        assertEquals(BleSensorKind.HEART_RATE, BleGattParsers.inferSensorKindFromName("Polar H10 9A2B"))
        assertEquals(BleSensorKind.PULSE_OXIMETER, BleGattParsers.inferSensorKindFromName("Wellue O2Ring SpO2"))

        val calmReading = BleBiometricReading(
            deviceName = "Omron BP",
            sensorKind = BleSensorKind.BLOOD_PRESSURE,
            systolicMmHg = 118,
            diastolicMmHg = 76,
            pulseBpm = 68,
            hrvRmssdMs = 52f,
            baselineSystolicMmHg = 116,
            baselinePulseBpm = 66
        )
        assertEquals(0, calmReading.computeAutonomicStressBonus())

        val spikedReading = BleBiometricReading(
            deviceName = "Omron BP",
            sensorKind = BleSensorKind.BLOOD_PRESSURE,
            systolicMmHg = 152,
            diastolicMmHg = 96,
            pulseBpm = 104,
            hrvRmssdMs = 16f,
            spo2Percent = 97,
            baselineSystolicMmHg = 120,
            baselinePulseBpm = 72
        )
        val bonus = spikedReading.computeAutonomicStressBonus()
        assertTrue("Expected significant BLE stress bonus (>=16), got $bonus", bonus >= 16)
        assertTrue(spikedReading.formatCompactHudSummary().contains("152/96 mmHg"))
        assertTrue(spikedReading.formatForGeminiPrompt().contains("BLUETOOTH BIOMETRIC SENSOR TELEMETRY"))
    }

    // =========================================================================
    // ROBOLECTRIC COMPOSE UI TESTS FOR NEW UPGRADES & BLE CARDS
    // =========================================================================

    @Test
    fun `BLE sensor pairing card, HUD pill, and Report BLE card render and dispatch callbacks`() {
        var baselineCaptured = false
        val device = BleDiscoveredDevice(
            address = "11:22:33:44:55:66",
            name = "Omron Blood Pressure Cuff",
            rssiDbm = -54,
            sensorKind = BleSensorKind.BLOOD_PRESSURE,
            isBonded = true
        )
        val reading = BleBiometricReading(
            deviceName = device.name,
            deviceAddress = device.address,
            sensorKind = BleSensorKind.BLOOD_PRESSURE,
            systolicMmHg = 144,
            diastolicMmHg = 90,
            pulseBpm = 94,
            hrvRmssdMs = 21f,
            spo2Percent = 98,
            baselineSystolicMmHg = 120,
            baselinePulseBpm = 70
        )

        composeRule.setContent {
            VeriSenseTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    BleHudLivePill(reading = reading)
                    BleSensorPairingCard(
                        bleState = BleSensorUiState(
                            isBluetoothSupported = true,
                            isBluetoothEnabled = true,
                            status = BleConnectionStatus.CONNECTED,
                            statusMessage = "Connected to Omron Blood Pressure Cuff",
                            discoveredDevices = listOf(device),
                            connectedDevice = device,
                            reading = reading
                        ),
                        onStartScan = {},
                        onStopScan = {},
                        onConnectDevice = {},
                        onDisconnect = {},
                        onCaptureBaseline = { baselineCaptured = true }
                    )
                    ReportBleBiometricCard(reading = reading)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ble_hud_live_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("ble_sensor_pairing_card").assertIsDisplayed()
        composeRule.onNodeWithTag("ble_set_baseline_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(baselineCaptured)

        composeRule.onNodeWithTag("report_ble_biometric_card").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("144/90", substring = true).assertCountEquals(3)
    }

    @Test
    fun `playbook runner, latency chronometer, claim radar, and cross-interview compare lab render cleanly`() {
        var armedClicked = false
        var loggedStatement: String? = null
        var comparedPair: Pair<String, String>? = null

        val reportA = sampleReport(
            id = "rep_a",
            truth = 76,
            lie = 24,
            stress = 28,
            verdict = "Consistent Baseline",
            timeline = listOf(22, 26, 30, 28, 34, 27)
        )
        val reportB = sampleReport(
            id = "rep_b",
            truth = 31,
            lie = 69,
            stress = 71,
            verdict = "Elevated Stress & Tension",
            timeline = listOf(35, 58, 74, 88, 79, 68)
        )
        val deck = InterviewPlaybookEngine.builtInPlaybooks.first()
        val summary = InterviewPlaybookEngine.computeComparisonSummary(
            playbookTitle = deck.title,
            results = listOf(
                PlaybookStepResult(0, PlaybookStepType.CONTROL_WARMUP, "Name?", 24, 22, 850L, "00:05"),
                PlaybookStepResult(1, PlaybookStepType.CRITICAL_PROBE, "Involved?", 76, 68, 2_400L, "00:22")
            )
        )!!
        val claims = listOf(
            ExtractedClaim(timestampLabel = "00:10", category = ClaimCategory.TIME, normalizedValue = "8:00 pm", rawExcerpt = "I left at 8:00 pm"),
            ExtractedClaim(timestampLabel = "00:30", category = ClaimCategory.TIME, normalizedValue = "10:30 pm", rawExcerpt = "I left at 10:30 pm")
        )
        val clashes = listOf(
            ClaimClashAlert(
                category = ClaimCategory.TIME,
                earlierClaim = claims[0],
                conflictingClaim = claims[1],
                explanation = "Time shifted from 8:00 pm to 10:30 pm."
            )
        )

        composeRule.setContent {
            VeriSenseTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ResponseLatencyChronometerStrip(
                        latencyState = ResponseLatencyState(
                            isAwaitingResponse = false,
                            baselineLatencyMs = 920L
                        ),
                        onArmTimer = { armedClicked = true }
                    )
                    PlaybookRunnerCard(
                        runnerState = PlaybookRunnerState(
                            selectedPlaybook = deck,
                            activeStepIndex = 0,
                            isActive = true,
                            comparisonSummary = summary
                        ),
                        isScanning = true,
                        onSelectPlaybook = {},
                        onAdvanceStep = {},
                        onStopPlaybook = {}
                    )
                    LiveClaimRadarCard(
                        radarState = ClaimRadarState(claims = claims, clashes = clashes),
                        onLogStatement = { loggedStatement = it },
                        onRunAiRadarScan = {}
                    )
                    ReportPlaybookCqtSummaryCard(summary = summary)
                    ReportClaimTimelineCard(claims = claims, clashes = clashes)
                    CrossInterviewCompareLab(
                        reports = listOf(reportA, reportB),
                        primaryReportId = "rep_a",
                        comparisonState = CrossInterviewComparisonState.Success(
                            reportAId = "rep_a",
                            reportBId = "rep_b",
                            headline = "Significant autonomic escalation in Session B",
                            consistencyVerdict = "Divergent Stress Profile",
                            deltaSummary = "Session B showed a +43 pt stress surge compared to Session A.",
                            shiftedSignals = listOf("Pupil dilation +22%", "Vocal pitch +18%")
                        ),
                        onRunAiDeltaBrief = { a, b -> comparedPair = a.id to b.id }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("arm_latency_timer_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(armedClicked)

        composeRule.onNodeWithTag("playbook_runner_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("live_claim_input").performScrollTo().performTextInput("I was at the office")
        composeRule.onNodeWithTag("log_live_claim_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("I was at the office", loggedStatement)

        composeRule.onNodeWithTag("report_cqt_playbook_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("report_claim_radar_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cross_interview_compare_lab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("compare_lab_ai_result").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("compare_lab_ai_brief_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("rep_a" to "rep_b", comparedPair)
    }

    private fun sampleReport(
        id: String,
        truth: Int,
        lie: Int,
        stress: Int,
        verdict: String,
        timeline: List<Int>
    ): AiCueAnalysisReport {
        val moments = timeline.mapIndexed { idx, s ->
            ScanMomentSnapshot(
                elapsedSec = idx * 5,
                timestampLabel = "00:${(idx * 5).toString().padStart(2, '0')}",
                stressIndex = s,
                pupilDeltaPercent = s * 0.25f,
                blinkRatePerMin = 14f + s * 0.15f,
                browTension = s / 100f,
                lipCompression = s / 100f,
                pitchHz = 140f + s * 0.6f,
                breathBpm = 14f + s * 0.1f,
                gazeZone = "Center"
            )
        }
        return AiCueAnalysisReport(
            id = id,
            timestampMs = 1_700_000_000_000L,
            question = "Were you at the location?",
            truthLikelihoodPercent = truth,
            lieLikelihoodPercent = lie,
            stressDeceptionIndex = stress,
            verdictBand = verdict,
            executiveSummary = "Summary for $id",
            confidenceNote = "Calibrated baseline used.",
            factualEstimates = emptyList(),
            eyeMovement = ModalityBreakdown(score = stress, status = "Active", detail = "Ocular trace"),
            pupilDilation = ModalityBreakdown(score = stress, status = "Active", detail = "Pupil trace"),
            microExpressions = ModalityBreakdown(score = stress, status = "Active", detail = "AU4/AU24"),
            breathingAndVoice = ModalityBreakdown(score = stress, status = "Active", detail = "Voice/breath"),
            keyCues = listOf("Cue 1"),
            calibrationUsed = true,
            momentTimeline = moments,
            baselineSubjectName = "Jordan Vance"
        )
    }
}
