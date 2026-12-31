package com.example.ui.components

import com.example.model.ActiveIdentifiedSubject
import com.example.model.AiVisionSpotProbe
import com.example.model.LiveTelemetryState
import com.example.model.NormalizedPoint
import com.example.model.NormalizedRect
import com.example.model.ProbeAccentKind
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure, deterministic inspector that translates any normalized viewport tap `(normX, normY)`
 * into an instant explanation of what the AI & ML Kit vision pipeline sees at that exact spot.
 */
object AiVisionSpotInspector {

    fun inspectSpot(
        normX: Float,
        normY: Float,
        telemetry: LiveTelemetryState,
        identifiedSubject: ActiveIdentifiedSubject? = null
    ): AiVisionSpotProbe {
        val x = normX.coerceIn(0f, 1f)
        val y = normY.coerceIn(0f, 1f)
        val eye = telemetry.eye
        val facial = telemetry.facial
        val voice = telemetry.voice

        // 1. Check if user tapped another person (non-primary / bystander face) in the frame
        val otherFaces = eye.detectedFaces.filter { !it.isPrimary }
        val tappedOtherIdx = otherFaces.indexOfFirst { it.bounds.contains(x, y, pad = 0.04f) }
        if (tappedOtherIdx >= 0) {
            val bystander = otherFaces[tappedOtherIdx]
            val speechStatus = if (bystander.isSpeakingLikely) {
                "Lips moving (speech gated out)"
            } else {
                "Silent / inactive"
            }
            val label = "Subject #${tappedOtherIdx + 2} (ID ${bystander.trackingId})"
            return AiVisionSpotProbe(
                normX = x,
                normY = y,
                regionTitle = "BYSTANDER DETECTED • IGNORED",
                primaryReading = "$label • $speechStatus",
                aiInterpretation = if (eye.isTargetLocked) {
                    "Excluded from eye, micro-expression, and vocal stress analysis while Target Lock is active."
                } else {
                    "Secondary person in frame. Tap Lock Target Here to check only this person."
                },
                confidenceLabel = String.format(Locale.US, "YAW %+.0f°", bystander.headYawDeg),
                accentKind = if (bystander.isSpeakingLikely) ProbeAccentKind.AMBER else ProbeAccentKind.MAGENTA,
                tappedOtherFaceTrackingId = bystander.trackingId,
                tappedOtherFaceLabel = label
            )
        }

        // If the locked target is currently occluded, inform the user cleanly
        if (!eye.faceDetected) {
            val lumaNote = classifyAmbientLuma(eye.ambientLuma)
            return AiVisionSpotProbe(
                normX = x,
                normY = y,
                regionTitle = if (eye.isTargetOccluded) "LOCKED TARGET OCCLUDED" else "VIEWPORT BACKGROUND",
                primaryReading = if (eye.isTargetOccluded) {
                    "Waiting for locked subject (ID ${eye.activeTrackingId ?: "—"}) to re-enter frame"
                } else {
                    String.format(Locale.US, "Ambient Luma %.0f • %s", eye.ambientLuma, lumaNote)
                },
                aiInterpretation = if (eye.isTargetOccluded) {
                    "Target Lock is protecting the scan — bystanders will not replace your subject. Tap Unlock or tap another face to switch."
                } else {
                    "No facial landmarks detected at this spot. Center the subject's face for pupil, gaze, and lip-reading lock."
                },
                confidenceLabel = String.format(Locale.US, "POS %.0f%%, %.0f%%", x * 100f, y * 100f),
                accentKind = ProbeAccentKind.AMBER
            )
        }

        // 2. Left Eye / Pupil / Iris hit-test (generous finger padding)
        if (eye.leftEyeBox?.contains(x, y, pad = 0.045f) == true) {
            return buildEyeProbe(
                normX = x,
                normY = y,
                sideLabel = "LEFT EYE • PUPIL & GAZE",
                openProb = eye.leftEyeOpenProb,
                pupilRatio = eye.pupilDilationRatio,
                pupilDeltaPct = eye.pupilBaselineDeltaPercent,
                gazeZone = eye.gazeZone,
                saccadeVel = eye.saccadeVelocity,
                blinkRate = eye.blinkRatePerMin
            )
        }

        // 3. Right Eye / Pupil / Iris hit-test
        if (eye.rightEyeBox?.contains(x, y, pad = 0.045f) == true) {
            return buildEyeProbe(
                normX = x,
                normY = y,
                sideLabel = "RIGHT EYE • PUPIL & GAZE",
                openProb = eye.rightEyeOpenProb,
                pupilRatio = eye.pupilDilationRatio,
                pupilDeltaPct = eye.pupilBaselineDeltaPercent,
                gazeZone = eye.gazeZone,
                saccadeVel = eye.saccadeVelocity,
                blinkRate = eye.blinkRatePerMin
            )
        }

        // 4. Eyebrows / Forehead (FACS AU4)
        val browRect = boundsOfPoints(eye.faceTrace.leftEyebrow + eye.faceTrace.rightEyebrow)
        if (browRect?.contains(x, y, pad = 0.045f) == true) {
            val browPct = (facial.browTension * 100f).roundToInt().coerceIn(0, 100)
            val accent = when {
                browPct >= 62 -> ProbeAccentKind.CRIMSON
                browPct >= 42 -> ProbeAccentKind.AMBER
                else -> ProbeAccentKind.EMERALD
            }
            val interp = when {
                browPct >= 62 -> "Elevated brow furrow (AU4) — strong cognitive load, concentration, or defensive tension."
                browPct >= 42 -> "Moderate brow tightening detected — mild analytical strain or concern."
                else -> "Relaxed brow bridge — low upper-face tension relative to baseline."
            }
            return AiVisionSpotProbe(
                normX = x,
                normY = y,
                regionTitle = "BROW & FOREHEAD (AU4)",
                primaryReading = "Brow Tension $browPct% • Gaze ${eye.gazeZone}",
                aiInterpretation = interp,
                confidenceLabel = if (browPct >= 62) "HIGH TENSION" else "STEADY",
                accentKind = accent
            )
        }

        // 5. Lips / Mouth / Oral Kinematics (Lip-Reading & FACS AU24/AU14)
        val lipRect = boundsOfPoints(eye.faceTrace.upperLip + eye.faceTrace.lowerLip)
        if (lipRect?.contains(x, y, pad = 0.055f) == true) {
            val pressPct = (facial.lipCompression * 100f).roundToInt().coerceIn(0, 100)
            val asymPct = (facial.mouthAsymmetry * 100f).roundToInt().coerceIn(0, 100)
            val accent = when {
                pressPct >= 62 || asymPct >= 18 -> ProbeAccentKind.MAGENTA
                eye.lockedTargetSpeakingLikely -> ProbeAccentKind.CYAN
                else -> ProbeAccentKind.EMERALD
            }
            val speechNote = when {
                telemetry.bystanderAudioSuppressed -> "Target lips still — bystander voice muted from vocal score."
                eye.lockedTargetSpeakingLikely && voice.isVoiceDetected -> String.format(
                    Locale.US,
                    "Target actively speaking (%.0f Hz, shift %+.0f%%).",
                    voice.pitchHz,
                    voice.pitchDeltaPercent
                )
                pressPct >= 62 -> "Tight lip press (AU24) — often appears during withholding or self-restraint."
                asymPct >= 18 -> "Unilateral corner pull (AU14) — asymmetric smirk or contempt micro-cue."
                else -> "Neutral oral posture (${facial.visemeState}) — no lip withholding detected."
            }
            return AiVisionSpotProbe(
                normX = x,
                normY = y,
                regionTitle = "LIPS & ORAL KINEMATICS",
                primaryReading = "Viseme ${facial.visemeState} • Press $pressPct% • Asym $asymPct%",
                aiInterpretation = speechNote,
                confidenceLabel = if (eye.lockedTargetSpeakingLikely) "SPEAKING" else "QUIET",
                accentKind = accent
            )
        }

        // 6. General Face Core (Nose, Cheeks, Jaw, Head Pose & Identity)
        if (eye.faceBox?.contains(x, y, pad = 0.03f) == true) {
            val namePrefix = identifiedSubject?.fullName?.let { "$it • " }.orEmpty()
            val lockStatus = if (eye.isTargetLocked) "TARGET LOCKED" else "AUTO-TRACK"
            val tremorPct = (facial.headMicroTremor * 25f).roundToInt().coerceIn(0, 100)
            val breathText = if (telemetry.combinedBreathBpm > 0f) {
                String.format(Locale.US, "%.0f BPM", telemetry.combinedBreathBpm)
            } else {
                "Measuring"
            }
            val accent = when {
                telemetry.compositeStressIndex >= 68 -> ProbeAccentKind.CRIMSON
                telemetry.compositeStressIndex >= 42 -> ProbeAccentKind.AMBER
                else -> ProbeAccentKind.CYAN
            }
            return AiVisionSpotProbe(
                normX = x,
                normY = y,
                regionTitle = "${namePrefix}HEAD POSE & CORE ($lockStatus)",
                primaryReading = String.format(
                    Locale.US,
                    "Yaw %+.0f° • Pitch %+.0f° • Breath %s • Load %d%%",
                    facial.headYawDeg,
                    facial.headPitchDeg,
                    breathText,
                    telemetry.compositeStressIndex
                ),
                aiInterpretation = when {
                    abs(facial.headYawDeg) > 16f -> "Head turned away from camera — partial aversion cue; eye/lip accuracy improves when frontal."
                    tremorPct >= 45 -> "Micro-tremor spike detected ($tremorPct%) alongside ${telemetry.probableOutcomeLabel.lowercase(Locale.US)}."
                    else -> "Stable frontal face lock — AI is tracking pupils, brow, lips, and breathing (${telemetry.probableTruthPercent}%T / ${telemetry.probableLiePercent}%L)."
                },
                confidenceLabel = eye.activeTrackingId?.let { "ID #$it" } ?: "LOCKED",
                accentKind = accent
            )
        }

        // 7. Outside all faces -> Viewport Background / Lighting Inspection
        val lumaNote = classifyAmbientLuma(eye.ambientLuma)
        val faceCount = eye.detectedFaces.size.coerceAtLeast(if (eye.faceDetected) 1 else 0)
        return AiVisionSpotProbe(
            normX = x,
            normY = y,
            regionTitle = "BACKGROUND • SCENE OPTICS",
            primaryReading = String.format(
                Locale.US,
                "Luma %.0f (%s) • %d Face%s in Frame",
                eye.ambientLuma,
                lumaNote,
                faceCount,
                if (faceCount == 1) "" else "s"
            ),
            aiInterpretation = "No biometric landmarks at this background spot. Tap the subject's eyes, brow, lips, or another person to inspect what the AI reads there.",
            confidenceLabel = if (eye.isTargetLocked) "LOCK ACTIVE" else "SCENE OK",
            accentKind = ProbeAccentKind.CYAN
        )
    }

    private fun buildEyeProbe(
        normX: Float,
        normY: Float,
        sideLabel: String,
        openProb: Float,
        pupilRatio: Float,
        pupilDeltaPct: Float,
        gazeZone: String,
        saccadeVel: Float,
        blinkRate: Float
    ): AiVisionSpotProbe {
        val openPct = (openProb * 100f).roundToInt().coerceIn(0, 100)
        val accent = when {
            abs(pupilDeltaPct) >= 10f -> ProbeAccentKind.CRIMSON
            abs(pupilDeltaPct) >= 5.5f || gazeZone != "Center" -> ProbeAccentKind.AMBER
            else -> ProbeAccentKind.CYAN
        }
        val interp = when {
            openPct < 35 -> "Eye closing / blinking — optical pupil sampling paused to prevent eyelid shadow spikes."
            pupilDeltaPct >= 8f -> "Significant pupil dilation (+${pupilDeltaPct.roundToInt()}%) — autonomic arousal or elevated cognitive load."
            pupilDeltaPct <= -8f -> "Pupil constriction (${pupilDeltaPct.roundToInt()}%) — bright glare or sympathetic shift."
            saccadeVel >= 2.2f -> "Rapid eye shift (saccade) toward $gazeZone — active recall or visual evasion."
            gazeZone != "Center" -> "Gaze shifted to $gazeZone with ${blinkRate.roundToInt()} blinks/min."
            else -> "Steady center fixation (${blinkRate.roundToInt()} blinks/min) — calm baseline pupil diameter."
        }
        return AiVisionSpotProbe(
            normX = normX,
            normY = normY,
            regionTitle = sideLabel,
            primaryReading = String.format(
                Locale.US,
                "Pupil %+.1f%% (%.2f) • Open %d%% • Gaze %s",
                pupilDeltaPct,
                pupilRatio,
                openPct,
                gazeZone
            ),
            aiInterpretation = interp,
            confidenceLabel = if (openPct >= 45) "IRIS LOCK" else "BLINK",
            accentKind = accent
        )
    }

    private fun boundsOfPoints(points: List<NormalizedPoint>): NormalizedRect? {
        if (points.isEmpty()) return null
        return NormalizedRect(
            left = points.minOf { it.x },
            top = points.minOf { it.y },
            right = points.maxOf { it.x },
            bottom = points.maxOf { it.y }
        )
    }

    private fun classifyAmbientLuma(luma: Float): String = when {
        luma < 55f -> "Dim Light"
        luma > 215f -> "High Glare"
        else -> "Optimal Lighting"
    }
}
