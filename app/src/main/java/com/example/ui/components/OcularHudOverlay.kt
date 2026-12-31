package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.model.ActiveIdentifiedSubject
import com.example.model.AiVisionSpotProbe
import com.example.model.BiometricHeatmapZones
import com.example.model.EyeTelemetry
import com.example.model.FaceTraceContours
import com.example.model.LiveTelemetryState
import com.example.model.NormalizedPoint
import com.example.model.NormalizedRect
import com.example.model.ProbeAccentKind
import com.example.model.ScanPhase
import com.example.model.TrackedFaceSnapshot
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianVoid
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun OcularHudOverlay(
    eyeTelemetry: EyeTelemetry,
    scanPhase: ScanPhase,
    showEyeReticle: Boolean,
    modifier: Modifier = Modifier,
    isFullScreen: Boolean = false,
    activeSpotProbe: AiVisionSpotProbe? = null,
    showBiometricHeatmap: Boolean = false,
    heatmapZones: BiometricHeatmapZones = BiometricHeatmapZones()
) {
    val infiniteTransition = rememberInfiniteTransition(label = "hud_anim")
    val isActiveScan = scanPhase == ScanPhase.SCANNING || scanPhase == ScanPhase.CALIBRATING
    val scanLineFraction by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActiveScan) 1500 else 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scan_line"
    )
    val tracePulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActiveScan) 1400 else 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "trace_pulse"
    )
    val reticleRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reticle_rotation"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        val frameAccent = when (scanPhase) {
            ScanPhase.CALIBRATING -> AmberCaution
            ScanPhase.SCANNING -> CyberMagenta
            ScanPhase.ANALYZING -> CyanPulse
            ScanPhase.READY -> CyanPulse.copy(alpha = 0.82f)
        }

        // Animated holographic sweep laser scanline across viewport
        val scanY = h * scanLineFraction
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    frameAccent.copy(alpha = if (scanPhase == ScanPhase.READY) 0.14f else 0.28f),
                    Color.Transparent
                ),
                startY = (scanY - 34f).coerceAtLeast(0f),
                endY = (scanY + 34f).coerceAtMost(h)
            ),
            topLeft = Offset(0f, (scanY - 34f).coerceAtLeast(0f)),
            size = Size(w, 68f)
        )
        drawLine(
            color = frameAccent.copy(alpha = if (scanPhase == ScanPhase.READY) 0.35f else 0.78f),
            start = Offset(w * 0.05f, scanY),
            end = Offset(w * 0.95f, scanY),
            strokeWidth = 1.6f
        )

        // Precision tactical corner brackets + edge ruler ticks
        drawCornerBrackets(
            marginX = w * 0.05f,
            marginY = h * 0.07f,
            bracketLen = w * 0.075f,
            color = frameAccent
        )
        drawEdgeTelemetryTicks(frameAccent.copy(alpha = 0.42f))

        val projection = computeFillCenterProjection(
            frameWidth = eyeTelemetry.frameWidth,
            frameHeight = eyeTelemetry.frameHeight,
            canvasW = w,
            canvasH = h
        )

        // Draw muted/amber dashed boxes on any non-target bystander faces so user sees multi-person filtering live
        if (showEyeReticle && eyeTelemetry.detectedFaces.isNotEmpty()) {
            eyeTelemetry.detectedFaces
                .filter { !it.isPrimary }
                .forEach { bystander ->
                    drawBystanderFaceFrame(
                        face = bystander,
                        projection = projection
                    )
                }
        }

        // Draw active Touch-to-Inspect crosshair reticle wherever the user tapped
        if (activeSpotProbe != null) {
            val probeCenter = projection.mapPoint(activeSpotProbe.normX, activeSpotProbe.normY)
            drawTouchProbeReticle(
                center = probeCenter,
                accent = probeAccentColor(activeSpotProbe.accentKind),
                rotationDeg = reticleRotation,
                pulse = tracePulseProgress
            )
        }

        if (!showEyeReticle || !eyeTelemetry.faceDetected) {
            return@Canvas
        }

        // Glowing J.A.R.V.I.S. tactical corner frame + radial HUD arcs + localized scan beam over face box
        eyeTelemetry.faceBox?.let { face ->
            drawFaceTargetFrame(
                face = face,
                projection = projection,
                accent = if (eyeTelemetry.isTargetLocked) EmeraldSignal else frameAccent,
                scanFraction = scanLineFraction,
                rotationDeg = reticleRotation,
                isActiveScan = isActiveScan,
                isTargetLocked = eyeTelemetry.isTargetLocked
            )
        }

        // Upgrade 1: Live Biometric Heatmap Visor Overlay — regional thermal/stress blooms mapped over live facial zones
        if (showBiometricHeatmap) {
            drawBiometricHeatmapOverlay(
                eyeTelemetry = eyeTelemetry,
                zones = heatmapZones,
                projection = projection,
                pulse = tracePulseProgress
            )
        }

        // Real-time cyberpunk AI face tracing mesh (oval, brows, nose, lips, cheeks & triangulated vectors)
        drawFaceTracingMesh(
            trace = eyeTelemetry.faceTrace,
            leftEyeBox = eyeTelemetry.leftEyeBox,
            rightEyeBox = eyeTelemetry.rightEyeBox,
            projection = projection,
            primaryAccent = CyanPulse,
            secondaryAccent = if (isActiveScan) CyberMagenta else EmeraldSignal,
            tracePulse = tracePulseProgress,
            isActiveScan = isActiveScan
        )

        val pupilColor = when {
            abs(eyeTelemetry.pupilBaselineDeltaPercent) >= 10f -> CrimsonAlert
            abs(eyeTelemetry.pupilBaselineDeltaPercent) >= 5.5f -> AmberCaution
            else -> CyanPulse
        }

        val leftCenter = drawEyeTrack(
            contour = eyeTelemetry.leftEyeContour,
            eyeBox = eyeTelemetry.leftEyeBox,
            pupilCenter = eyeTelemetry.leftPupilCenter,
            pupilRatio = eyeTelemetry.pupilDilationRatio,
            reticleColor = pupilColor,
            rotationDeg = reticleRotation,
            projection = projection
        )
        val rightCenter = drawEyeTrack(
            contour = eyeTelemetry.rightEyeContour,
            eyeBox = eyeTelemetry.rightEyeBox,
            pupilCenter = eyeTelemetry.rightPupilCenter,
            pupilRatio = eyeTelemetry.pupilDilationRatio,
            reticleColor = pupilColor,
            rotationDeg = -reticleRotation,
            projection = projection
        )

        // Binocular inter-pupillary baseline telemetry vector
        if (leftCenter != null && rightCenter != null) {
            drawLine(
                color = CyanPulse.copy(alpha = 0.50f),
                start = leftCenter,
                end = rightCenter,
                strokeWidth = 1.4f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            )
        }

        // Holographic gaze vector compass (safely below top floating HUD in full-screen mode)
        val compassTopY = if (isFullScreen) 134.dp.toPx() else 64.dp.toPx()
        drawGazeCompass(
            center = Offset(w - 48.dp.toPx(), compassTopY),
            radius = 28.dp.toPx(),
            gazeX = eyeTelemetry.gazeOffsetX,
            gazeY = eyeTelemetry.gazeOffsetY,
            accent = if (eyeTelemetry.gazeZone == "Center") EmeraldSignal else AmberCaution
        )
    }
}

internal data class FillCenterProjection(
    val scaleX: Float,
    val scaleY: Float,
    val offsetX: Float,
    val offsetY: Float
) {
    fun mapPoint(normX: Float, normY: Float): Offset {
        return Offset(
            x = normX * scaleX + offsetX,
            y = normY * scaleY + offsetY
        )
    }

    fun mapPoint(point: NormalizedPoint): Offset = mapPoint(point.x, point.y)

    fun unmapPoint(canvasX: Float, canvasY: Float): NormalizedPoint {
        val nx = if (scaleX > 0f) ((canvasX - offsetX) / scaleX).coerceIn(0f, 1f) else 0.5f
        val ny = if (scaleY > 0f) ((canvasY - offsetY) / scaleY).coerceIn(0f, 1f) else 0.5f
        return NormalizedPoint(nx, ny)
    }
}

internal fun computeFillCenterProjection(
    frameWidth: Int,
    frameHeight: Int,
    canvasW: Float,
    canvasH: Float
): FillCenterProjection {
    if (frameWidth <= 0 || frameHeight <= 0 || canvasW <= 0f || canvasH <= 0f) {
        return FillCenterProjection(
            scaleX = canvasW,
            scaleY = canvasH,
            offsetX = 0f,
            offsetY = 0f
        )
    }
    val fw = frameWidth.toFloat()
    val fh = frameHeight.toFloat()
    val scale = maxOf(canvasW / fw, canvasH / fh)
    val drawnW = fw * scale
    val drawnH = fh * scale
    return FillCenterProjection(
        scaleX = drawnW,
        scaleY = drawnH,
        offsetX = (canvasW - drawnW) / 2f,
        offsetY = (canvasH - drawnH) / 2f
    )
}

private fun DrawScope.drawBystanderFaceFrame(
    face: TrackedFaceSnapshot,
    projection: FillCenterProjection
) {
    val topLeft = projection.mapPoint(face.bounds.left, face.bounds.top)
    val bottomRight = projection.mapPoint(face.bounds.right, face.bounds.bottom)
    val left = topLeft.x
    val top = topLeft.y
    val right = bottomRight.x
    val bottom = bottomRight.y
    val boxW = (right - left).coerceAtLeast(16f)
    val boxH = (bottom - top).coerceAtLeast(16f)
    val bystanderColor = if (face.isSpeakingLikely) AmberCaution.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.42f)

    drawRoundRect(
        color = bystanderColor,
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = CornerRadius(12f, 12f),
        style = Stroke(
            width = if (face.isSpeakingLikely) 2.0f else 1.4f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        )
    )
    // Subtle diagonal X-bypass corners to visually signify "ignored bystander"
    val mark = (boxW * 0.10f).coerceIn(8f, 18f)
    drawLine(bystanderColor, Offset(left + 6f, top + 6f), Offset(left + 6f + mark, top + 6f + mark), 1.6f)
    drawLine(bystanderColor, Offset(left + 6f + mark, top + 6f), Offset(left + 6f, top + 6f + mark), 1.6f)
}

private fun DrawScope.drawTouchProbeReticle(
    center: Offset,
    accent: Color,
    rotationDeg: Float,
    pulse: Float
) {
    val outerR = 24f + (pulse * 12f)
    drawCircle(
        color = accent.copy(alpha = (1f - pulse) * 0.45f),
        radius = outerR,
        center = center,
        style = Stroke(width = 2.0f)
    )
    rotate(degrees = rotationDeg, pivot = center) {
        drawCircle(
            color = accent.copy(alpha = 0.88f),
            radius = 18f,
            center = center,
            style = Stroke(
                width = 2.2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))
            )
        )
    }
    val arm = 12f
    drawLine(accent, Offset(center.x - 24f, center.y), Offset(center.x - arm, center.y), 2.0f)
    drawLine(accent, Offset(center.x + arm, center.y), Offset(center.x + 24f, center.y), 2.0f)
    drawLine(accent, Offset(center.x, center.y - 24f), Offset(center.x, center.y - arm), 2.0f)
    drawLine(accent, Offset(center.x, center.y + arm), Offset(center.x, center.y + 24f), 2.0f)
    drawCircle(color = ObsidianVoid.copy(alpha = 0.7f), radius = 6f, center = center)
    drawCircle(color = accent, radius = 3.8f, center = center)
}

internal fun probeAccentColor(kind: ProbeAccentKind): Color = when (kind) {
    ProbeAccentKind.CYAN -> CyanPulse
    ProbeAccentKind.EMERALD -> EmeraldSignal
    ProbeAccentKind.AMBER -> AmberCaution
    ProbeAccentKind.CRIMSON -> CrimsonAlert
    ProbeAccentKind.MAGENTA -> CyberMagenta
}

internal fun heatmapZoneColor(intensity: Float): Color {
    val t = intensity.coerceIn(0f, 1f)
    return when {
        t >= 0.70f -> CrimsonAlert
        t >= 0.45f -> CyberMagenta
        t >= 0.25f -> AmberCaution
        else -> EmeraldSignal
    }
}

private fun DrawScope.drawBiometricHeatmapOverlay(
    eyeTelemetry: EyeTelemetry,
    zones: BiometricHeatmapZones,
    projection: FillCenterProjection,
    pulse: Float
) {
    val face = eyeTelemetry.faceBox ?: return
    val topLeft = projection.mapPoint(face.left, face.top)
    val bottomRight = projection.mapPoint(face.right, face.bottom)
    val faceW = (bottomRight.x - topLeft.x).coerceAtLeast(48f)
    val faceH = (bottomRight.y - topLeft.y).coerceAtLeast(48f)
    val breathScale = 0.94f + 0.12f * kotlin.math.sin(pulse * 2.0 * kotlin.math.PI).toFloat()

    fun drawThermalBloom(center: Offset, baseRadius: Float, intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        val radius = (baseRadius * (0.85f + clamped * 0.45f) * breathScale).coerceAtLeast(18f)
        val coreColor = heatmapZoneColor(clamped)
        val coreAlpha = (0.14f + clamped * 0.42f).coerceIn(0.12f, 0.56f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = coreAlpha),
                    coreColor.copy(alpha = coreAlpha * 0.45f),
                    Color.Transparent
                ),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )
        if (clamped >= 0.42f) {
            drawCircle(
                color = coreColor.copy(alpha = 0.48f),
                radius = radius * 0.56f,
                center = center,
                style = Stroke(
                    width = 1.4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                )
            )
        }
    }

    // 1. Cranial / head-stability thermal halo around the face center
    if (zones.cranialStabilityHeat >= 0.22f) {
        val faceCenter = Offset((topLeft.x + bottomRight.x) / 2f, (topLeft.y + bottomRight.y) / 2f)
        drawThermalBloom(
            center = faceCenter,
            baseRadius = maxOf(faceW, faceH) * 0.58f,
            intensity = zones.cranialStabilityHeat * 0.85f
        )
    }

    // 2. Ocular thermal zones over left & right eyes (driven by pupil dilation + gaze/saccades)
    val leftEyeCenter = eyeTelemetry.leftEyeBox?.let { projection.mapPoint(it.centerX, it.centerY) }
        ?: Offset(topLeft.x + faceW * 0.34f, topLeft.y + faceH * 0.38f)
    val rightEyeCenter = eyeTelemetry.rightEyeBox?.let { projection.mapPoint(it.centerX, it.centerY) }
        ?: Offset(topLeft.x + faceW * 0.66f, topLeft.y + faceH * 0.38f)
    drawThermalBloom(leftEyeCenter, faceW * 0.20f, zones.ocularHeat)
    drawThermalBloom(rightEyeCenter, faceW * 0.20f, zones.ocularHeat)

    // 3. Brow / glabella AU4 furrow zone
    val browPts = (eyeTelemetry.faceTrace.leftEyebrow + eyeTelemetry.faceTrace.rightEyebrow)
        .map { projection.mapPoint(it) }
    val browCenter = if (browPts.isNotEmpty()) {
        Offset(
            x = browPts.map { it.x }.average().toFloat(),
            y = browPts.map { it.y }.average().toFloat()
        )
    } else {
        Offset(topLeft.x + faceW * 0.50f, topLeft.y + faceH * 0.27f)
    }
    drawThermalBloom(browCenter, faceW * 0.28f, zones.browHeat)

    // 4. Oral / AU24 lip compression & AU14 asymmetry zone
    val lipPts = (eyeTelemetry.faceTrace.upperLip + eyeTelemetry.faceTrace.lowerLip)
        .map { projection.mapPoint(it) }
    val oralCenter = if (lipPts.isNotEmpty()) {
        Offset(
            x = lipPts.map { it.x }.average().toFloat(),
            y = lipPts.map { it.y }.average().toFloat()
        )
    } else {
        Offset(topLeft.x + faceW * 0.50f, topLeft.y + faceH * 0.72f)
    }
    drawThermalBloom(oralCenter, faceW * 0.25f, zones.oralHeat)
}

private fun DrawScope.drawFaceTargetFrame(
    face: NormalizedRect,
    projection: FillCenterProjection,
    accent: Color,
    scanFraction: Float,
    rotationDeg: Float,
    isActiveScan: Boolean,
    isTargetLocked: Boolean = false
) {
    val topLeft = projection.mapPoint(face.left, face.top)
    val bottomRight = projection.mapPoint(face.right, face.bottom)
    val left = topLeft.x
    val top = topLeft.y
    val right = bottomRight.x
    val bottom = bottomRight.y
    val boxW = (right - left).coerceAtLeast(16f)
    val boxH = (bottom - top).coerceAtLeast(16f)

    // J.A.R.V.I.S. concentric rotating outer targeting arcs around the tracked face
    val faceCenter = Offset((left + right) / 2f, (top + bottom) / 2f)
    val hudRadius = (maxOf(boxW, boxH) * 0.62f).coerceAtLeast(36f)
    val arcTopLeft = Offset(faceCenter.x - hudRadius, faceCenter.y - hudRadius)
    val arcSize = Size(hudRadius * 2f, hudRadius * 2f)
    rotate(degrees = rotationDeg * 0.6f, pivot = faceCenter) {
        drawArc(
            color = (if (isTargetLocked) EmeraldSignal else CyanPulse).copy(alpha = 0.50f),
            startAngle = -35f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = if (isTargetLocked) 2.6f else 2.0f)
        )
        drawArc(
            color = (if (isTargetLocked) CyanPulse else CyberMagenta).copy(alpha = 0.48f),
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = if (isTargetLocked) 2.6f else 2.0f)
        )
    }

    // Subtle dashed outer lock border (or double-solid highlight when Target Lock-On is active)
    drawRoundRect(
        color = accent.copy(alpha = if (isTargetLocked) 0.55f else 0.28f),
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = CornerRadius(14f, 14f),
        style = if (isTargetLocked) {
            Stroke(width = 2.0f)
        } else {
            Stroke(
                width = 1.4f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
            )
        }
    )

    // Sharp J.A.R.V.I.S. corner brackets hugging the face target
    val corner = (boxW * 0.14f).coerceIn(14f, 34f)
    val stroke = if (isTargetLocked) 3.4f else 2.8f
    drawLine(accent, Offset(left, top), Offset(left + corner, top), stroke)
    drawLine(accent, Offset(left, top), Offset(left, top + corner), stroke)
    drawLine(accent, Offset(right, top), Offset(right - corner, top), stroke)
    drawLine(accent, Offset(right, top), Offset(right, top + corner), stroke)
    drawLine(accent, Offset(left, bottom), Offset(left + corner, bottom), stroke)
    drawLine(accent, Offset(left, bottom), Offset(left, bottom - corner), stroke)
    drawLine(accent, Offset(right, bottom), Offset(right - corner, bottom), stroke)
    drawLine(accent, Offset(right, bottom), Offset(right, bottom - corner), stroke)

    // Localized AI facial laser sweep bar crossing the face
    val beamY = top + (boxH * scanFraction)
    val bandHalf = if (isActiveScan) 22f else 14f
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                CyanPulse.copy(alpha = if (isActiveScan) 0.24f else 0.12f),
                CyberMagenta.copy(alpha = if (isActiveScan) 0.30f else 0.14f),
                Color.Transparent
            ),
            startY = (beamY - bandHalf).coerceAtLeast(top),
            endY = (beamY + bandHalf).coerceAtMost(bottom)
        ),
        topLeft = Offset(left, (beamY - bandHalf).coerceAtLeast(top)),
        size = Size(boxW, (bandHalf * 2f).coerceAtMost(boxH))
    )
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, CyanPulse, CyberMagenta, Color.Transparent),
            startX = left,
            endX = right
        ),
        start = Offset(left + 4f, beamY),
        end = Offset(right - 4f, beamY),
        strokeWidth = if (isActiveScan) 2.4f else 1.5f
    )
}

private fun DrawScope.drawFaceTracingMesh(
    trace: FaceTraceContours,
    leftEyeBox: NormalizedRect?,
    rightEyeBox: NormalizedRect?,
    projection: FillCenterProjection,
    primaryAccent: Color,
    secondaryAccent: Color,
    tracePulse: Float,
    isActiveScan: Boolean
) {
    val ovalPts = trace.faceOval.map { projection.mapPoint(it) }
    val leftBrowPts = trace.leftEyebrow.map { projection.mapPoint(it) }
    val rightBrowPts = trace.rightEyebrow.map { projection.mapPoint(it) }
    val noseBridgePts = trace.noseBridge.map { projection.mapPoint(it) }
    val noseBottomPts = trace.noseBottom.map { projection.mapPoint(it) }
    val upperLipPts = trace.upperLip.map { projection.mapPoint(it) }
    val lowerLipPts = trace.lowerLip.map { projection.mapPoint(it) }
    val leftCheekPts = trace.leftCheek.map { projection.mapPoint(it) }
    val rightCheekPts = trace.rightCheek.map { projection.mapPoint(it) }

    val meshAlpha = if (isActiveScan) 0.38f else 0.24f
    val meshColor = primaryAccent.copy(alpha = meshAlpha)

    // 1. Triangulated cybernetic wireframe linking facial biometric anchors
    val noseTop = noseBridgePts.firstOrNull()
    val noseTip = noseBridgePts.lastOrNull() ?: noseBottomPts.getOrNull(noseBottomPts.size / 2)
    val leftCheek = leftCheekPts.firstOrNull()
    val rightCheek = rightCheekPts.firstOrNull()
    val leftEyeCenter = leftEyeBox?.let { projection.mapPoint(it.centerX, it.centerY) }
    val rightEyeCenter = rightEyeBox?.let { projection.mapPoint(it.centerX, it.centerY) }
    val lipLeft = upperLipPts.firstOrNull()
    val lipRight = upperLipPts.lastOrNull()
    val chinPoint = ovalPts.maxByOrNull { it.y }
    val foreheadPoint = ovalPts.minByOrNull { it.y }
    val leftTemple = ovalPts.minByOrNull { it.x }
    val rightTemple = ovalPts.maxByOrNull { it.x }

    fun drawMeshEdge(a: Offset?, b: Offset?, color: Color = meshColor, width: Float = 1.2f) {
        if (a != null && b != null) {
            drawLine(color = color, start = a, end = b, strokeWidth = width)
        }
    }

    // Forehead & brow triangulation
    drawMeshEdge(foreheadPoint, leftBrowPts.firstOrNull())
    drawMeshEdge(foreheadPoint, rightBrowPts.lastOrNull())
    drawMeshEdge(foreheadPoint, noseTop, secondaryAccent.copy(alpha = meshAlpha))
    drawMeshEdge(leftBrowPts.lastOrNull(), noseTop)
    drawMeshEdge(rightBrowPts.firstOrNull(), noseTop)
    drawMeshEdge(leftBrowPts.firstOrNull(), leftTemple)
    drawMeshEdge(rightBrowPts.lastOrNull(), rightTemple)

    // Mid-face ocular-cheek-nasal lattice
    drawMeshEdge(noseTop, leftEyeCenter)
    drawMeshEdge(noseTop, rightEyeCenter)
    drawMeshEdge(noseTip, leftCheek, secondaryAccent.copy(alpha = meshAlpha))
    drawMeshEdge(noseTip, rightCheek, secondaryAccent.copy(alpha = meshAlpha))
    drawMeshEdge(leftEyeCenter, leftCheek)
    drawMeshEdge(rightEyeCenter, rightCheek)
    drawMeshEdge(leftTemple, leftCheek)
    drawMeshEdge(rightTemple, rightCheek)

    // Lower-face oral-jawline lattice
    drawMeshEdge(leftCheek, lipLeft)
    drawMeshEdge(rightCheek, lipRight)
    drawMeshEdge(noseTip, lipLeft)
    drawMeshEdge(noseTip, lipRight)
    drawMeshEdge(lipLeft, chinPoint, secondaryAccent.copy(alpha = meshAlpha))
    drawMeshEdge(lipRight, chinPoint, secondaryAccent.copy(alpha = meshAlpha))
    drawMeshEdge(leftCheek, chinPoint)
    drawMeshEdge(rightCheek, chinPoint)

    // 2. Glowing full-face perimeter trace + animated traveling AI scanner pulse
    if (ovalPts.size >= 6) {
        val ovalPath = buildPolylinePath(ovalPts, closed = true)
        drawPath(
            path = ovalPath,
            color = primaryAccent.copy(alpha = if (isActiveScan) 0.24f else 0.14f),
            style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = ovalPath,
            brush = Brush.verticalGradient(
                colors = listOf(primaryAccent.copy(alpha = 0.85f), secondaryAccent.copy(alpha = 0.85f))
            ),
            style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Animated neon tracer comet gliding around the face perimeter nodes
        val headIdx = (tracePulse * ovalPts.size).toInt() % ovalPts.size
        val trailLen = (ovalPts.size / 5).coerceIn(3, 8)
        for (step in 0 until trailLen) {
            val i1 = (headIdx - step + ovalPts.size) % ovalPts.size
            val i2 = (i1 - 1 + ovalPts.size) % ovalPts.size
            val fade = 1f - (step.toFloat() / trailLen.toFloat())
            drawLine(
                color = CyberMagenta.copy(alpha = fade * 0.95f),
                start = ovalPts[i1],
                end = ovalPts[i2],
                strokeWidth = 2.4f + fade * 2.2f,
                cap = StrokeCap.Round
            )
        }
        val leadPt = ovalPts[headIdx]
        drawCircle(color = CyberMagenta.copy(alpha = 0.35f), radius = 9f, center = leadPt)
        drawCircle(color = CyanPulse, radius = 3.5f, center = leadPt)

        // Subtle telemetry nodes every 3rd perimeter point
        for (i in ovalPts.indices step 3) {
            drawCircle(
                color = primaryAccent.copy(alpha = 0.72f),
                radius = 2.2f,
                center = ovalPts[i]
            )
        }
    }

    // 3. Micro-expression reactive eyebrow traces
    val browColor = when {
        trace.browTensionHint >= 0.62f -> CyberMagenta
        trace.browTensionHint >= 0.42f -> AmberCaution
        else -> CyanPulse
    }
    drawTracedFeature(leftBrowPts, closed = false, color = browColor, strokeWidth = 2.4f, drawNodes = true)
    drawTracedFeature(rightBrowPts, closed = false, color = browColor, strokeWidth = 2.4f, drawNodes = true)

    // 4. Nose bridge axis + nasal base trace
    drawTracedFeature(noseBridgePts, closed = false, color = primaryAccent.copy(alpha = 0.85f), strokeWidth = 2.0f, drawNodes = true)
    drawTracedFeature(noseBottomPts, closed = false, color = primaryAccent.copy(alpha = 0.75f), strokeWidth = 1.8f, drawNodes = false)

    // 5. Micro-expression & lip-reading reactive outer + inner lip contours + viseme lock brackets
    val upperLipInnerPts = trace.upperLipInner.map { projection.mapPoint(it) }
    val lowerLipInnerPts = trace.lowerLipInner.map { projection.mapPoint(it) }
    val lipColor = when {
        trace.lipCompressionHint >= 0.62f -> CyberMagenta
        trace.lipApertureHint >= 0.10f -> CyanPulse
        trace.lipCompressionHint >= 0.42f -> AmberCaution
        else -> EmeraldSignal
    }
    drawTracedFeature(upperLipPts, closed = false, color = lipColor.copy(alpha = 0.90f), strokeWidth = 2.1f, drawNodes = true)
    drawTracedFeature(lowerLipPts, closed = false, color = lipColor.copy(alpha = 0.85f), strokeWidth = 2.1f, drawNodes = false)
    drawTracedFeature(upperLipInnerPts, closed = false, color = CyberMagenta.copy(alpha = 0.78f), strokeWidth = 1.4f, drawNodes = false)
    drawTracedFeature(lowerLipInnerPts, closed = false, color = CyberMagenta.copy(alpha = 0.78f), strokeWidth = 1.4f, drawNodes = false)

    val allLipPts = upperLipPts + lowerLipPts
    if (allLipPts.size >= 4 && (isActiveScan || trace.lipApertureHint >= 0.06f || trace.lipCompressionHint >= 0.55f)) {
        val mLeft = allLipPts.minOf { it.x } - 10f
        val mRight = allLipPts.maxOf { it.x } + 10f
        val mTop = allLipPts.minOf { it.y } - 7f
        val mBottom = allLipPts.maxOf { it.y } + 7f
        val tick = 9f
        val oralColor = if (trace.lipApertureHint >= 0.08f) CyanPulse.copy(alpha = 0.85f) else CyberMagenta.copy(alpha = 0.78f)
        drawLine(oralColor, Offset(mLeft, mTop), Offset(mLeft + tick, mTop), 1.8f)
        drawLine(oralColor, Offset(mLeft, mTop), Offset(mLeft, mTop + tick), 1.8f)
        drawLine(oralColor, Offset(mRight, mTop), Offset(mRight - tick, mTop), 1.8f)
        drawLine(oralColor, Offset(mRight, mTop), Offset(mRight, mTop + tick), 1.8f)
        drawLine(oralColor, Offset(mLeft, mBottom), Offset(mLeft + tick, mBottom), 1.8f)
        drawLine(oralColor, Offset(mLeft, mBottom), Offset(mLeft, mBottom - tick), 1.8f)
        drawLine(oralColor, Offset(mRight, mBottom), Offset(mRight - tick, mBottom), 1.8f)
        drawLine(oralColor, Offset(mRight, mBottom), Offset(mRight, mBottom - tick), 1.8f)
    }

    // 6. Cheekbone diamond telemetry markers
    listOfNotNull(leftCheek, rightCheek).forEach { pt ->
        val d = 5.5f
        val diamond = Path().apply {
            moveTo(pt.x, pt.y - d)
            lineTo(pt.x + d, pt.y)
            lineTo(pt.x, pt.y + d)
            lineTo(pt.x - d, pt.y)
            close()
        }
        drawPath(diamond, color = secondaryAccent.copy(alpha = 0.85f), style = Stroke(width = 1.5f))
        drawCircle(color = primaryAccent, radius = 2.0f, center = pt)
    }
}

private fun DrawScope.drawTracedFeature(
    points: List<Offset>,
    closed: Boolean,
    color: Color,
    strokeWidth: Float,
    drawNodes: Boolean
) {
    if (points.size < 2) return
    val path = buildPolylinePath(points, closed = closed)
    drawPath(
        path = path,
        color = color.copy(alpha = 0.24f),
        style = Stroke(width = strokeWidth * 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    if (drawNodes) {
        points.forEachIndexed { idx, pt ->
            if (idx == 0 || idx == points.lastIndex || idx == points.size / 2) {
                drawCircle(color = color, radius = 2.6f, center = pt)
            }
        }
    }
}

private fun buildPolylinePath(points: List<Offset>, closed: Boolean): Path {
    return Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            lineTo(points[i].x, points[i].y)
        }
        if (closed) close()
    }
}

private fun DrawScope.drawEdgeTelemetryTicks(color: Color) {
    val leftX = size.width * 0.025f
    val rightX = size.width * 0.975f
    val stepY = size.height / 14f
    for (i in 3..11) {
        val y = i * stepY
        val len = if (i % 2 == 0) 11f else 6f
        drawLine(color, Offset(leftX, y), Offset(leftX + len, y), 1.4f)
        drawLine(color, Offset(rightX - len, y), Offset(rightX, y), 1.4f)
    }
}

private fun DrawScope.drawCornerBrackets(
    marginX: Float,
    marginY: Float,
    bracketLen: Float,
    color: Color
) {
    val stroke = 3.5f
    val right = size.width - marginX
    val bottom = size.height - marginY

    drawLine(color, Offset(marginX, marginY), Offset(marginX + bracketLen, marginY), stroke)
    drawLine(color, Offset(marginX, marginY), Offset(marginX, marginY + bracketLen), stroke)
    drawLine(color, Offset(right, marginY), Offset(right - bracketLen, marginY), stroke)
    drawLine(color, Offset(right, marginY), Offset(right, marginY + bracketLen), stroke)
    drawLine(color, Offset(marginX, bottom), Offset(marginX + bracketLen, bottom), stroke)
    drawLine(color, Offset(marginX, bottom), Offset(marginX, bottom - bracketLen), stroke)
    drawLine(color, Offset(right, bottom), Offset(right - bracketLen, bottom), stroke)
    drawLine(color, Offset(right, bottom), Offset(right, bottom - bracketLen), stroke)
}

private fun DrawScope.drawEyeTrack(
    contour: List<NormalizedPoint>,
    eyeBox: NormalizedRect?,
    pupilCenter: NormalizedPoint?,
    pupilRatio: Float,
    reticleColor: Color,
    rotationDeg: Float,
    projection: FillCenterProjection
): Offset? {
    if (contour.size >= 3) {
        val mapped = contour.map { projection.mapPoint(it) }
        val path = buildPolylinePath(mapped, closed = true)
        drawPath(
            path = path,
            color = CyanPulse.copy(alpha = 0.85f),
            style = Stroke(width = 2.2f)
        )
    }

    if (eyeBox == null) return null

    val pad = 10f
    val boxTopLeft = projection.mapPoint(eyeBox.left, eyeBox.top)
    val boxBottomRight = projection.mapPoint(eyeBox.right, eyeBox.bottom)
    val eyeW = (boxBottomRight.x - boxTopLeft.x).coerceAtLeast(12f)
    val eyeH = (boxBottomRight.y - boxTopLeft.y).coerceAtLeast(8f)
    val left = (boxTopLeft.x - pad).coerceAtLeast(0f)
    val top = (boxTopLeft.y - pad).coerceAtLeast(0f)
    val rectW = (eyeW + pad * 2f).coerceAtLeast(16f)
    val rectH = (eyeH + pad * 2f).coerceAtLeast(12f)
    drawRoundRect(
        color = reticleColor.copy(alpha = 0.45f),
        topLeft = Offset(left, top),
        size = Size(rectW, rectH),
        cornerRadius = CornerRadius(6f, 6f),
        style = Stroke(width = 1.6f)
    )

    val center = if (pupilCenter != null) {
        projection.mapPoint(pupilCenter)
    } else {
        projection.mapPoint(eyeBox.centerX, eyeBox.centerY)
    }
    val radius = (eyeW * pupilRatio * 0.54f).coerceIn(6f, 25f)

    // Rotating dashed outer cyberpunk iris telemetry ring with magenta accent
    rotate(degrees = rotationDeg, pivot = center) {
        drawCircle(
            color = CyberMagenta.copy(alpha = 0.55f),
            radius = radius * 1.72f,
            center = center,
            style = Stroke(
                width = 1.8f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            )
        )
    }

    // Soft neon glow + crisp inner pupil ring + crosshair ticks
    drawCircle(
        color = reticleColor.copy(alpha = 0.22f),
        radius = radius * 1.2f,
        center = center,
        style = Stroke(width = 5f)
    )
    drawCircle(
        color = reticleColor,
        radius = radius,
        center = center,
        style = Stroke(width = 2.4f)
    )
    val tick = radius * 0.65f
    drawLine(reticleColor, Offset(center.x - radius - tick, center.y), Offset(center.x - radius + 2f, center.y), 1.6f)
    drawLine(reticleColor, Offset(center.x + radius - 2f, center.y), Offset(center.x + radius + tick, center.y), 1.6f)
    drawLine(reticleColor, Offset(center.x, center.y - radius - tick), Offset(center.x, center.y - radius + 2f), 1.6f)
    drawLine(reticleColor, Offset(center.x, center.y + radius - 2f), Offset(center.x, center.y + radius + tick), 1.6f)
    drawCircle(
        color = EmeraldSignal,
        radius = 3.2f,
        center = center
    )
    return center
}

private fun DrawScope.drawGazeCompass(
    center: Offset,
    radius: Float,
    gazeX: Float,
    gazeY: Float,
    accent: Color
) {
    drawCircle(color = ObsidianVoid.copy(alpha = 0.82f), radius = radius, center = center)
    drawCircle(
        color = CyanPulse.copy(alpha = 0.55f),
        radius = radius,
        center = center,
        style = Stroke(width = 1.8f)
    )
    drawCircle(
        color = CyanPulse.copy(alpha = 0.25f),
        radius = radius * 0.55f,
        center = center,
        style = Stroke(width = 1f)
    )
    drawLine(
        color = CyanPulse.copy(alpha = 0.28f),
        start = Offset(center.x - radius + 4f, center.y),
        end = Offset(center.x + radius - 4f, center.y),
        strokeWidth = 1f
    )
    drawLine(
        color = CyanPulse.copy(alpha = 0.28f),
        start = Offset(center.x, center.y - radius + 4f),
        end = Offset(center.x, center.y + radius - 4f),
        strokeWidth = 1f
    )
    val dotOffset = Offset(
        x = center.x + (gazeX.coerceIn(-1f, 1f) * (radius - 6f)),
        y = center.y + (gazeY.coerceIn(-1f, 1f) * (radius - 6f))
    )
    drawLine(color = accent.copy(alpha = 0.8f), start = center, end = dotOffset, strokeWidth = 2.2f)
    drawCircle(color = accent.copy(alpha = 0.35f), radius = 8f, center = dotOffset)
    drawCircle(color = accent, radius = 4.2f, center = dotOffset)
}

@Composable
fun LiveFaceDiagnosisOverlay(
    telemetry: LiveTelemetryState,
    scanPhase: ScanPhase,
    modifier: Modifier = Modifier,
    isFullScreen: Boolean = false,
    identifiedSubject: ActiveIdentifiedSubject? = null,
    onClearIdentifiedSubject: (() -> Unit)? = null
) {
    val eye = telemetry.eye
    if (!eye.faceDetected && identifiedSubject == null) return

    val observations = telemetry.liveObservations.ifEmpty { listOf("Steady Gaze", "Calm Baseline") }
    val outcomeAccent = when {
        scanPhase == ScanPhase.CALIBRATING -> AmberCaution
        telemetry.probableLiePercent >= 66 -> CrimsonAlert
        telemetry.probableLiePercent >= 50 -> CyberMagenta
        telemetry.probableLiePercent >= 34 -> AmberCaution
        else -> EmeraldSignal
    }
    val observationAccent = when {
        observations.any {
            it.contains("Dilation", ignoreCase = true) ||
                it.contains("Averted", ignoreCase = true) ||
                it.contains("Lip Press", ignoreCase = true) ||
                it.contains("Brow Furrow", ignoreCase = true) ||
                it.contains("Asymmetric", ignoreCase = true) ||
                it.contains("Pitch", ignoreCase = true) ||
                it.contains("Tremor", ignoreCase = true)
        } -> AmberCaution
        else -> CyanPulse
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val topSafePx = with(density) { (if (isFullScreen) 96.dp else 46.dp).toPx() }
        val bottomSafePx = with(density) { (if (isFullScreen) 232.dp else 118.dp).toPx() }
        val sidePadPx = with(density) { 12.dp.toPx() }

        // Anchor "FLOCK ID + AI SEEING" callout cleanly above (or near) the tracked face bounding box
        val faceBox = eye.faceBox
        val labelOffsetPx = if (eye.faceDetected && faceBox != null && widthPx > 0f && heightPx > 0f) {
            val projection = computeFillCenterProjection(
                frameWidth = eye.frameWidth,
                frameHeight = eye.frameHeight,
                canvasW = widthPx,
                canvasH = heightPx
            )
            val faceTopLeft = projection.mapPoint(faceBox.left, faceBox.top)
            val estLabelW = with(density) { 236.dp.toPx() }
            val estLabelH = with(density) { (if (identifiedSubject != null) 88.dp else 46.dp).toPx() }
            val clampedX = faceTopLeft.x.coerceIn(
                sidePadPx,
                (widthPx - estLabelW - sidePadPx).coerceAtLeast(sidePadPx)
            )
            val preferredY = faceTopLeft.y - estLabelH - with(density) { 6.dp.toPx() }
            val clampedY = preferredY.coerceIn(
                topSafePx,
                (heightPx - bottomSafePx - estLabelH).coerceAtLeast(topSafePx)
            )
            IntOffset(clampedX.roundToInt(), clampedY.roundToInt())
        } else {
            IntOffset(sidePadPx.roundToInt(), topSafePx.roundToInt())
        }

        // 1. Flock-Camera Tactical Subject Identification Plate + "AI SEEING" callout anchored to subject
        Column(
            modifier = Modifier
                .offset { labelOffsetPx }
                .widthIn(max = 270.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (identifiedSubject != null) {
                Surface(
                    modifier = Modifier.testTag("flock_subject_id_plate"),
                    shape = HoloButtonShape,
                    color = ObsidianVoid.copy(alpha = 0.90f),
                    border = BorderStroke(1.3.dp, CyanPulse.copy(alpha = 0.88f))
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Identified subject tag",
                            tint = CyberMagenta,
                            modifier = Modifier.size(15.dp)
                        )
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = "ID LOCK // ${identifiedSubject.fullName.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = CyanPulse,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = identifiedSubject.compactSubline,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberMagenta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (onClearIdentifiedSubject != null) {
                            IconButton(
                                onClick = onClearIdentifiedSubject,
                                modifier = Modifier.testTag("clear_feed_subject_id_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear subject ID tag from feed",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (eye.faceDetected) {
                Surface(
                    modifier = Modifier.testTag("live_ai_seeing_label"),
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianVoid.copy(alpha = 0.84f),
                    border = BorderStroke(1.dp, observationAccent.copy(alpha = 0.72f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(observationAccent)
                            )
                            Text(
                                text = "J.A.R.V.I.S. SEEING",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = observationAccent,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = observations.take(3).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (!eye.faceDetected) return@BoxWithConstraints

        // 2. Live "PROBABLE OUTCOME" pre-verdict HUD pill (visible while scanning before finishing)
        val outcomeBottomPad = if (isFullScreen) 186.dp else 56.dp
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp)
                .padding(bottom = outcomeBottomPad)
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("live_probable_outcome_badge"),
            shape = RoundedCornerShape(12.dp),
            color = ObsidianVoid.copy(alpha = 0.86f),
            border = BorderStroke(
                width = if (scanPhase == ScanPhase.SCANNING) 1.4.dp else 1.dp,
                color = outcomeAccent.copy(alpha = 0.78f)
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(outcomeAccent)
                        )
                        Text(
                            text = if (scanPhase == ScanPhase.SCANNING) {
                                "PROBABLE OUTCOME: ${telemetry.probableOutcomeLabel.uppercase()}"
                            } else {
                                "LIVE ESTIMATE: ${telemetry.probableOutcomeLabel.uppercase()}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = outcomeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "T ${telemetry.probableTruthPercent}% / L ${telemetry.probableLiePercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }

                // Dual-color Truth vs Lie split bar
                val truthWeight = telemetry.probableTruthPercent.coerceIn(5, 95) / 100f
                val lieWeight = (1f - truthWeight).coerceAtLeast(0.05f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.12f))
                ) {
                    Box(
                        modifier = Modifier
                            .weight(truthWeight)
                            .fillMaxHeight()
                            .background(EmeraldSignal)
                    )
                    Box(
                        modifier = Modifier
                            .weight(lieWeight)
                            .fillMaxHeight()
                            .background(CrimsonAlert)
                    )
                }
            }
        }
    }
}

@Composable
fun AiVisionSpotProbeOverlay(
    probe: AiVisionSpotProbe,
    frameWidth: Int,
    frameHeight: Int,
    isFullScreen: Boolean,
    onDismiss: () -> Unit,
    onLockTappedFace: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = probeAccentColor(probe.accentKind)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val sidePadPx = with(density) { 10.dp.toPx() }
        val topSafePx = with(density) { (if (isFullScreen) 92.dp else 46.dp).toPx() }
        val bottomSafePx = with(density) { (if (isFullScreen) 210.dp else 62.dp).toPx() }
        val cardEstW = with(density) { 276.dp.toPx() }
        val cardEstH = with(density) { (if (probe.tappedOtherFaceTrackingId != null) 148.dp else 112.dp).toPx() }

        val projection = computeFillCenterProjection(
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            canvasW = widthPx,
            canvasH = heightPx
        )
        val anchorPx = projection.mapPoint(probe.normX, probe.normY)
        val preferAbove = anchorPx.y > (heightPx * 0.56f)
        val rawY = if (preferAbove) {
            anchorPx.y - cardEstH - with(density) { 26.dp.toPx() }
        } else {
            anchorPx.y + with(density) { 26.dp.toPx() }
        }
        val clampedX = (anchorPx.x - cardEstW / 2f).coerceIn(
            sidePadPx,
            (widthPx - cardEstW - sidePadPx).coerceAtLeast(sidePadPx)
        )
        val clampedY = rawY.coerceIn(
            topSafePx,
            (heightPx - bottomSafePx - cardEstH).coerceAtLeast(topSafePx)
        )

        Surface(
            modifier = Modifier
                .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                .widthIn(min = 220.dp, max = 286.dp)
                .testTag("ai_vision_probe_card"),
            shape = RoundedCornerShape(14.dp),
            color = ObsidianVoid.copy(alpha = 0.94f),
            border = BorderStroke(1.4.dp, accent.copy(alpha = 0.90f))
        ) {
            Column(
                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.TouchApp,
                            contentDescription = "AI vision touch probe",
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = probe.regionTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("dismiss_vision_probe_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close AI vision spot inspector",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = probe.primaryReading,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 6.dp)
                )

                Text(
                    text = probe.aiInterpretation,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 6.dp)
                )

                val otherId = probe.tappedOtherFaceTrackingId
                if (otherId != null) {
                    FilledTonalButton(
                        onClick = { onLockTappedFace(otherId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, end = 6.dp)
                            .testTag("lock_tapped_face_button"),
                        shape = HoloButtonShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = EmeraldSignal.copy(alpha = 0.24f),
                            contentColor = EmeraldSignal
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GpsFixed,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = " Lock Target Here",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

