package com.example.sensors

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.model.ActiveIdentifiedSubject
import com.example.model.AiCueAnalysisReport
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates a J.A.R.V.I.S.-styled multi-page Forensic Dossier PDF in app-private cache
 * and exports it via FileProvider share sheet with zero external storage permissions.
 */
object ForensicPdfExporter {

    private const val PAGE_WIDTH = 612
    private const val PAGE_HEIGHT = 792
    private const val MARGIN_X = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

    fun generateDossierPdf(
        context: Context,
        report: AiCueAnalysisReport,
        identifiedSubject: ActiveIdentifiedSubject? = null,
        subjectDossier: SubjectDossierProfile? = null
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        pruneOldExports(exportDir)
        val safeId = report.id.replace(Regex("[^a-zA-Z0-9_-]"), "").take(16).ifBlank { "case" }
        val baseCanonical = exportDir.canonicalFile
        val outFile = File(baseCanonical, "verisense_dossier_${safeId}.pdf").canonicalFile
        require(outFile.parentFile == baseCanonical) { "Export path must stay inside cache/exports." }

        return try {
            generateStyledAndroidPdf(context, outFile, safeId, report, identifiedSubject, subjectDossier)
        } catch (_: Throwable) {
            // Fallback pure-Kotlin PDF 1.4 writer if native Skia PdfDocument is unavailable
            writeFallbackStandardPdf(outFile, safeId, report, identifiedSubject, subjectDossier)
        }
    }

    private fun pruneOldExports(exportDir: File) {
        try {
            val files = exportDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            files.drop(15).forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun generateStyledAndroidPdf(
        context: Context,
        outFile: File,
        safeId: String,
        report: AiCueAnalysisReport,
        identifiedSubject: ActiveIdentifiedSubject?,
        subjectDossier: SubjectDossierProfile?
    ): File {
        val pdf = PdfDocument()
        try {
            var pageNum = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            var canvas = page.canvas
            var y = 0f

            fun startNextPage() {
                drawPageFooter(canvas, pageNum)
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                y = 42f
            }

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > PAGE_HEIGHT - 54f) {
                    startNextPage()
                }
            }

            // Paint definitions
            val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(4, 15, 32) }
            val cyanAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 195, 235) }
            val goldAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 166, 0) }
            val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 178, 118) }
            val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(220, 48, 80) }
            val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(244, 247, 252) }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(206, 218, 232)
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 18f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(0, 229, 255)
                textSize = 9.5f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val sectionHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(6, 40, 82)
                textSize = 11.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(28, 36, 48)
                textSize = 10f
            }
            val bodyBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(16, 24, 38)
                textSize = 10f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(92, 106, 124)
                textSize = 8.8f
            }

            // ===== PAGE 1 HEADER BANNER =====
            canvas.drawColor(Color.WHITE)
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 94f, headerBgPaint)
            canvas.drawRect(0f, 91f, PAGE_WIDTH.toFloat(), 94f, cyanAccentPaint)

            val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(report.timestampMs))
            canvas.drawText("VERISENSE // J.A.R.V.I.S. FORENSIC CASE BRIEF", MARGIN_X, 34f, subHeaderPaint)
            canvas.drawText("Multimodal Deception & Lip-Reading Dossier", MARGIN_X, 58f, titlePaint)
            val metaLine = buildString {
                append("CASE #${safeId.uppercase(Locale.US)}  •  $dateStr  •  ")
                append(if (report.calibrationUsed) "CALIBRATED BASELINE" else "UNSCALED BASELINE")
            }
            canvas.drawText(metaLine, MARGIN_X, 78f, Paint(subHeaderPaint).apply { color = Color.rgb(190, 216, 240) })

            y = 112f

            // ===== IDENTIFIED SUBJECT FLOCK-ID PLATE (IF PRESENT) =====
            if (identifiedSubject != null) {
                val plateRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 48f)
                canvas.drawRoundRect(plateRect, 8f, 8f, headerBgPaint)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + 4f, y + 48f, goldAccentPaint)
                canvas.drawText(
                    "ID LOCK // ${identifiedSubject.fullName.uppercase(Locale.US)}",
                    MARGIN_X + 14f,
                    y + 20f,
                    Paint(subHeaderPaint).apply { textSize = 11.5f }
                )
                val dossierSub = buildString {
                    append(identifiedSubject.compactSubline)
                    if (subjectDossier != null && subjectDossier.scanCount > 1) {
                        append("  •  ${subjectDossier.scanCount} Sessions Logged (Hist Avg ${subjectDossier.avgTruthPercent}%T / ${subjectDossier.avgLiePercent}%L)")
                    }
                }
                canvas.drawText(
                    dossierSub.take(92),
                    MARGIN_X + 14f,
                    y + 37f,
                    Paint(mutedPaint).apply { color = Color.rgb(220, 232, 245) }
                )
                y += 60f
            }

            // ===== VERDICT & TRUTH/LIE SPLIT METER =====
            val verdictRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 92f)
            canvas.drawRoundRect(verdictRect, 8f, 8f, cardBgPaint)
            canvas.drawRoundRect(verdictRect, 8f, 8f, borderPaint)

            canvas.drawText("PRIMARY VERDICT: ${report.verdictBand.uppercase(Locale.US)}", MARGIN_X + 14f, y + 22f, sectionHeaderPaint)
            canvas.drawText(
                "ESTIMATED TRUTH: ${report.truthLikelihoodPercent}%",
                MARGIN_X + 14f,
                y + 44f,
                Paint(bodyBoldPaint).apply { color = Color.rgb(0, 145, 95); textSize = 12f }
            )
            val lieText = "ESTIMATED LIE: ${report.lieLikelihoodPercent}%  |  STRESS INDEX: ${report.stressDeceptionIndex}/100"
            canvas.drawText(
                lieText,
                MARGIN_X + 215f,
                y + 44f,
                Paint(bodyBoldPaint).apply { color = Color.rgb(200, 35, 65); textSize = 11f }
            )

            // Horizontal split bar
            val barLeft = MARGIN_X + 14f
            val barRight = PAGE_WIDTH - MARGIN_X - 14f
            val barWidth = barRight - barLeft
            val truthW = (barWidth * (report.truthLikelihoodPercent.coerceIn(2, 98) / 100f))
            val barTop = y + 56f
            val barBottom = y + 72f
            canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + truthW, barBottom), 5f, 5f, greenPaint)
            canvas.drawRoundRect(RectF(barLeft + truthW + 2f, barTop, barRight, barBottom), 5f, 5f, redPaint)

            y += 106f

            // ===== OPTIONAL EVIDENCE SNAPSHOT + QUESTION & SUMMARY =====
            val snapshotFile = if (report.snapshotFileName.isNotBlank()) {
                EvidenceMediaStore(context.applicationContext).resolveExistingFile(report.snapshotFileName)
            } else {
                null
            }
            val snapBmp = snapshotFile?.let {
                decodeSampledSnapshot(it.absolutePath, maxDim = 540)
            }
            if (snapBmp != null) {
                try {
                    ensureSpace(120f)
                    val imgW = 135f
                    val imgH = 100f
                    val dst = RectF(MARGIN_X, y, MARGIN_X + imgW, y + imgH)
                    canvas.drawBitmap(snapBmp, Rect(0, 0, snapBmp.width, snapBmp.height), dst, null)
                    canvas.drawRect(dst, borderPaint)

                    val textX = MARGIN_X + imgW + 14f
                    val textW = (PAGE_WIDTH - MARGIN_X) - textX
                    var textY = y + 12f
                    canvas.drawText("EVALUATED QUESTION", textX, textY, sectionHeaderPaint)
                    textY += 14f
                    textY = drawWrappedText(canvas, "“${report.question}”", textX, textY, textW, bodyBoldPaint, 13f, maxLines = 3)
                    textY += 6f
                    canvas.drawText("EXECUTIVE SYNTHESIS", textX, textY, sectionHeaderPaint)
                    textY += 14f
                    textY = drawWrappedText(canvas, report.executiveSummary, textX, textY, textW, bodyPaint, 13f, maxLines = 4)
                    y = maxOf(y + imgH + 14f, textY + 10f)
                } finally {
                    if (!snapBmp.isRecycled) snapBmp.recycle()
                }
            } else {
                ensureSpace(80f)
                canvas.drawText("EVALUATED QUESTION", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 24f
                y = drawWrappedText(canvas, "“${report.question}”", MARGIN_X, y, CONTENT_WIDTH, bodyBoldPaint, 14f)
                y += 8f
                canvas.drawText("EXECUTIVE SYNTHESIS", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 24f
                y = drawWrappedText(canvas, report.executiveSummary, MARGIN_X, y, CONTENT_WIDTH, bodyPaint, 14f)
                y += 10f
            }

            // ===== CONTRADICTION ALERT (IF ANY) =====
            if (report.contradictionAlert.isNotBlank()) {
                val alertLines = wrapLines(report.contradictionAlert, CONTENT_WIDTH - 24f, bodyBoldPaint)
                val alertH = 26f + (alertLines.size * 13f)
                ensureSpace(alertH + 16f)
                val alertRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + alertH)
                canvas.drawRoundRect(alertRect, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 238, 241) })
                canvas.drawRoundRect(alertRect, 6f, 6f, Paint(borderPaint).apply { color = Color.rgb(220, 48, 80) })
                canvas.drawText("CROSS-SESSION CONTRADICTION ALERT", MARGIN_X + 12f, y + 16f, Paint(sectionHeaderPaint).apply { color = Color.rgb(190, 24, 52) })
                var ay = y + 30f
                alertLines.forEach { line ->
                    canvas.drawText(line, MARGIN_X + 12f, ay, bodyBoldPaint)
                    ay += 13f
                }
                y += alertH + 12f
            }

            // ===== 4-CHANNEL BIOMETRIC BREAKDOWN =====
            ensureSpace(140f)
            canvas.drawText("BIOMETRIC CHANNEL BREAKDOWN", MARGIN_X, y + 10f, sectionHeaderPaint)
            y += 20f
            val modalities = listOf(
                "Eye Movement & Gaze" to report.eyeMovement,
                "Optical Pupillometry" to report.pupilDilation,
                "FACS Micro-Expressions" to report.microExpressions,
                "Breathing & Voice Tone" to report.breathingAndVoice
            )
            modalities.forEach { (label, mod) ->
                ensureSpace(44f)
                canvas.drawText("$label — ${mod.status.uppercase(Locale.US)} (${mod.score}/100)", MARGIN_X, y + 12f, bodyBoldPaint)
                y += 24f
                y = drawWrappedText(canvas, mod.detail, MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 3)
                y += 6f
            }

            // ===== CHRONOLOGICAL Q&A INVESTIGATION LOG =====
            if (report.detailedLog.isNotEmpty()) {
                y += 6f
                ensureSpace(50f)
                canvas.drawText("CHRONOLOGICAL Q&A INVESTIGATION LOG", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 22f
                report.detailedLog.forEachIndexed { idx, entry ->
                    ensureSpace(72f)
                    val flag = if (entry.cueFlag.isNotBlank()) "  [${entry.cueFlag}]" else ""
                    canvas.drawText("${entry.timestampLabel} • Step ${idx + 1}$flag", MARGIN_X, y + 11f, bodyBoldPaint)
                    y += 22f
                    y = drawWrappedText(canvas, "Q: ${entry.questionAsked}", MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 2)
                    y = drawWrappedText(canvas, "A: “${entry.responseGiven}”", MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyBoldPaint, 13f, maxLines = 3)
                    y = drawWrappedText(canvas, "AI Note: ${entry.aiObservation}", MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, mutedPaint, 12.5f, maxLines = 3)
                    y += 8f
                }
            }

            // ===== QUESTION-SYNCED TIMELINE BOOKMARKS =====
            if (report.questionBookmarks.isNotEmpty()) {
                y += 4f
                ensureSpace(64f)
                canvas.drawText("QUESTION-SYNCED TIMELINE BOOKMARKS", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 22f
                report.questionBookmarks.take(8).forEachIndexed { idx, bm ->
                    ensureSpace(28f)
                    val tag = if (bm.isAutoPause) "AUTO-PAUSE" else "PINNED"
                    val line = "${idx + 1}. [${bm.timestampLabel}] ($tag • Stress ${bm.stressAtMark}/100): ${bm.questionText}"
                    y = drawWrappedText(canvas, line, MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 2)
                    y += 4f
                }
            }

            // ===== HARDWARE BLE CARDIOVASCULAR TELEMETRY (IF CAPTURED) =====
            report.bleReading?.takeIf { it.hasAnyMeasurement }?.let { ble ->
                y += 4f
                ensureSpace(46f)
                canvas.drawText("HARDWARE BLUETOOTH BIOMETRIC SENSOR TELEMETRY", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 22f
                val line = "${ble.deviceName.ifBlank { ble.sensorKind.label }} (${ble.sensorKind.label}): ${ble.formatCompactHudSummary()}"
                y = drawWrappedText(canvas, line, MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyBoldPaint, 13f, maxLines = 2)
                y += 4f
            }

            // ===== CQT PLAYBOOK & LATENCY CHRONOMETER SUMMARY =====
            report.playbookSummary?.let { pb ->
                y += 4f
                ensureSpace(48f)
                canvas.drawText("CONTROL-VS.-CRITICAL PLAYBOOK (CQT) DELTA", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 22f
                val line = "${pb.playbookTitle}: Control ${pb.controlAvgStress}/100 vs. Critical ${pb.criticalAvgStress}/100 (Delta ${if (pb.stressDelta >= 0) "+" else ""}${pb.stressDelta} pts) — ${pb.cqtVerdictLabel}"
                y = drawWrappedText(canvas, line, MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 2)
                y += 4f
            }
            if (report.latencyEvents.isNotEmpty()) {
                val avgLat = report.latencyEvents.map { it.latencyMs }.average().toLong()
                ensureSpace(34f)
                val line = "Response Latency Chronometer: ${report.latencyEvents.size} event(s), Avg ${ResponseLatencyChronometer.formatSeconds(avgLat)}."
                y = drawWrappedText(canvas, line, MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 2)
                y += 4f
            }
            if (report.claimClashes.isNotEmpty()) {
                y += 4f
                ensureSpace(48f)
                canvas.drawText("CLAIM RADAR CONTRADICTIONS (${report.claimClashes.size})", MARGIN_X, y + 10f, Paint(sectionHeaderPaint).apply { color = Color.rgb(190, 24, 52) })
                y += 22f
                report.claimClashes.take(4).forEachIndexed { idx, clash ->
                    ensureSpace(26f)
                    y = drawWrappedText(canvas, "${idx + 1}. [${clash.category.label}] ${clash.explanation}", MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 2)
                    y += 4f
                }
            }

            // ===== RECOMMENDED FOLLOW-UP QUESTIONS =====
            if (report.followUpQuestions.isNotEmpty()) {
                y += 4f
                ensureSpace(64f)
                canvas.drawText("J.A.R.V.I.S. RECOMMENDED FOLLOW-UP QUESTIONS", MARGIN_X, y + 10f, sectionHeaderPaint)
                y += 22f
                report.followUpQuestions.take(3).forEachIndexed { idx, q ->
                    ensureSpace(28f)
                    y = drawWrappedText(canvas, "${idx + 1}. $q", MARGIN_X + 8f, y, CONTENT_WIDTH - 8f, bodyPaint, 13f, maxLines = 2)
                    y += 4f
                }
            }

            // ===== CONFIDENCE & SCIENTIFIC DISCLAIMER =====
            y += 8f
            ensureSpace(56f)
            canvas.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, borderPaint)
            y += 14f
            y = drawWrappedText(canvas, "Confidence Note: ${report.confidenceNote}", MARGIN_X, y, CONTENT_WIDTH, mutedPaint, 12f, maxLines = 3)
            y += 4f
            drawWrappedText(
                canvas,
                "Disclaimer: Behavioral, ocular, FACS, and vocal deception indicators are probabilistic estimates reflecting cognitive load and autonomic arousal, not definitive legal or courtroom proof.",
                MARGIN_X,
                y,
                CONTENT_WIDTH,
                mutedPaint,
                11.5f,
                maxLines = 3
            )

            drawPageFooter(canvas, pageNum)
            pdf.finishPage(page)

            FileOutputStream(outFile).use { fos ->
                pdf.writeTo(fos)
                fos.flush()
            }
            return outFile
        } finally {
            pdf.close()
        }
    }

    fun buildSharePdfIntent(context: Context, pdfFile: File, reportTitle: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "VeriSense Forensic Dossier: ${reportTitle.take(60)}")
            clipData = ClipData.newRawUri("VeriSense Forensic Dossier", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Export J.A.R.V.I.S. Forensic Dossier PDF").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    private fun writeFallbackStandardPdf(
        outFile: File,
        safeId: String,
        report: AiCueAnalysisReport,
        identifiedSubject: ActiveIdentifiedSubject?,
        subjectDossier: SubjectDossierProfile?
    ): File {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(report.timestampMs))
        val lines = mutableListOf<String>()
        lines += "VERISENSE // J.A.R.V.I.S. FORENSIC CASE BRIEF"
        lines += "CASE #${safeId.uppercase(Locale.US)} | $dateStr | ${if (report.calibrationUsed) "CALIBRATED" else "UNSCALED"}"
        if (identifiedSubject != null) {
            lines += "ID LOCK: ${identifiedSubject.fullName} (${identifiedSubject.compactSubline})"
        }
        if (subjectDossier != null && subjectDossier.scanCount > 1) {
            lines += "SUBJECT HISTORY: ${subjectDossier.scanCount} scans | Hist Avg ${subjectDossier.avgTruthPercent}%T / ${subjectDossier.avgLiePercent}%L"
        }
        lines += "VERDICT: ${report.verdictBand} | TRUTH ${report.truthLikelihoodPercent}% | LIE ${report.lieLikelihoodPercent}% | STRESS ${report.stressDeceptionIndex}/100"
        lines += "QUESTION: ${report.question}"
        lines += "SUMMARY: ${report.executiveSummary}"
        if (report.contradictionAlert.isNotBlank()) {
            lines += "CONTRADICTION ALERT: ${report.contradictionAlert}"
        }
        lines += "EYE MOVEMENT (${report.eyeMovement.score}/100 ${report.eyeMovement.status}): ${report.eyeMovement.detail}"
        lines += "PUPIL DILATION (${report.pupilDilation.score}/100 ${report.pupilDilation.status}): ${report.pupilDilation.detail}"
        lines += "MICRO-EXPRESSIONS (${report.microExpressions.score}/100 ${report.microExpressions.status}): ${report.microExpressions.detail}"
        lines += "VOICE & BREATH (${report.breathingAndVoice.score}/100 ${report.breathingAndVoice.status}): ${report.breathingAndVoice.detail}"
        report.detailedLog.take(6).forEachIndexed { idx, e ->
            lines += "LOG #${idx + 1} [${e.timestampLabel}]: Q=${e.questionAsked} | A=${e.responseGiven} | Note=${e.aiObservation}"
        }
        report.questionBookmarks.take(6).forEachIndexed { idx, bm ->
            val tag = if (bm.isAutoPause) "AUTO" else "PIN"
            lines += "BOOKMARK #${idx + 1} [${bm.timestampLabel}] ($tag Stress ${bm.stressAtMark}): ${bm.questionText}"
        }
        report.bleReading?.takeIf { it.hasAnyMeasurement }?.let { ble ->
            lines += "BLE SENSOR (${ble.sensorKind.label}): ${ble.formatCompactHudSummary()}"
        }
        report.playbookSummary?.let { pb ->
            lines += "CQT PLAYBOOK (${pb.playbookTitle}): Control ${pb.controlAvgStress} vs Critical ${pb.criticalAvgStress} (Delta ${pb.stressDelta})"
        }
        if (report.latencyEvents.isNotEmpty()) {
            val avgLat = report.latencyEvents.map { it.latencyMs }.average().toLong()
            lines += "RESPONSE LATENCY: ${report.latencyEvents.size} events | Avg ${ResponseLatencyChronometer.formatSeconds(avgLat)}"
        }
        report.claimClashes.take(3).forEachIndexed { idx, clash ->
            lines += "CLAIM CLASH #${idx + 1} [${clash.category.label}]: ${clash.explanation}"
        }
        report.followUpQuestions.take(3).forEachIndexed { idx, q ->
            lines += "FOLLOW-UP #${idx + 1}: $q"
        }
        lines += "DISCLAIMER: Behavioral deception indicators are probabilistic estimates, not legal proof."

        fun escapePdfText(raw: String): String = raw
            .replace(Regex("[^\\x20-\\x7E]"), " ")
            .replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)")
            .take(94)

        val contentStream = buildString {
            appendLine("BT")
            appendLine("/F1 10 Tf")
            appendLine("36 756 Td")
            appendLine("14 TL")
            lines.take(48).forEachIndexed { idx, line ->
                val esc = escapePdfText(line)
                if (idx == 0) appendLine("($esc) Tj") else appendLine("T* ($esc) Tj")
            }
            appendLine("ET")
        }
        val streamBytes = contentStream.toByteArray(Charsets.US_ASCII)

        val objects = listOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
            "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n",
            "5 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n$contentStream\nendstream\nendobj\n"
        )

        val sb = StringBuilder()
        sb.append("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        for (obj in objects) {
            offsets += sb.length
            sb.append(obj)
        }
        val xrefStart = sb.length
        sb.append("xref\n0 ${objects.size + 1}\n")
        sb.append("0000000000 65535 f \n")
        for (off in offsets) {
            sb.append(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        sb.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")

        FileOutputStream(outFile).use { fos ->
            fos.write(sb.toString().toByteArray(Charsets.US_ASCII))
            fos.flush()
        }
        return outFile
    }

    private fun drawPageFooter(canvas: Canvas, pageNum: Int) {
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 134, 152)
            textSize = 8.5f
        }
        canvas.drawText("VERISENSE // J.A.R.V.I.S. BIOMETRIC INTELLIGENCE", MARGIN_X, PAGE_HEIGHT - 22f, footerPaint)
        canvas.drawText("Page $pageNum", PAGE_WIDTH - MARGIN_X - 38f, PAGE_HEIGHT - 22f, footerPaint)
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        paint: Paint,
        lineHeight: Float,
        maxLines: Int = 10
    ): Float {
        val lines = wrapLines(text, maxWidth, paint).take(maxLines)
        var y = startY
        for (line in lines) {
            canvas.drawText(line, x, y, paint)
            y += lineHeight
        }
        return y
    }

    internal fun wrapLines(text: String, maxWidth: Float, paint: Paint): List<String> {
        val words = text.replace(Regex("\\s+"), " ").trim().split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "${current} $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                lines += current.toString()
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines
    }

    private fun decodeSampledSnapshot(path: String, maxDim: Int): android.graphics.Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) return null
            var sample = 1
            while ((rawW / sample) > maxDim || (rawH / sample) > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Exception) {
            null
        }
    }
}
