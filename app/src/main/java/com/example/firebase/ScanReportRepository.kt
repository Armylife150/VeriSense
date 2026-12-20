package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.AiCueAnalysisReport
import com.example.model.DetailedLogEntry
import com.example.model.EvidenceMediaType
import com.example.model.FactualEstimateItem
import com.example.model.ModalityBreakdown
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class FirestoreScanReportDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val question: String = "",
    val subjectResponse: String = "",
    val detailedLog: List<Map<String, Any>> = emptyList(),
    val mediaFileName: String = "",
    val snapshotFileName: String = "",
    val mediaType: String = EvidenceMediaType.NONE.name,
    val truthLikelihoodPercent: Long = 50L,
    val lieLikelihoodPercent: Long = 50L,
    val stressDeceptionIndex: Long = 50L,
    val verdictBand: String = "",
    val executiveSummary: String = "",
    val confidenceNote: String = "",
    val eyeMovementScore: Long = 0L,
    val eyeMovementStatus: String = "",
    val eyeMovementDetail: String = "",
    val pupilDilationScore: Long = 0L,
    val pupilDilationStatus: String = "",
    val pupilDilationDetail: String = "",
    val microExpressionsScore: Long = 0L,
    val microExpressionsStatus: String = "",
    val microExpressionsDetail: String = "",
    val breathingVoiceScore: Long = 0L,
    val breathingVoiceStatus: String = "",
    val breathingVoiceDetail: String = "",
    val keyCues: List<String> = emptyList(),
    val factualEstimates: List<Map<String, Any>> = emptyList(),
    val calibrationUsed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

class ScanReportRepository(private val db: FirebaseFirestore) {

    // CRITICAL: Always resolve custom database ID from R.string.firestore_database_id.
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        return uid
    }

    fun observeReports(): Flow<List<AiCueAnalysisReport>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/scanReports"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("scanReports")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val model = doc.toObject(
                            FirestoreScanReportDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: return@mapNotNull null
                        model.toDomainReport()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveReport(report: AiCueAnalysisReport): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scanReports"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users")
                .document(uid)
                .collection("scanReports")
                .document()
            docPath = docRef.path

            // Align strictly with firestore.rules keyset, types, and length limits (never write "id").
            val boundedCues = report.keyCues
                .map { it.trim().take(160) }
                .filter { it.isNotEmpty() }
                .take(4)

            val boundedEstimates = report.factualEstimates
                .take(4)
                .map { item ->
                    mapOf(
                        "signalCategory" to item.signalCategory.trim().ifBlank { "Signal" }.take(80),
                        "observedMeasurement" to item.observedMeasurement.trim().ifBlank { "Observed" }.take(120),
                        "factualEstimate" to item.factualEstimate.trim().ifBlank { "Analyzed" }.take(400)
                    )
                }

            val boundedLog = report.detailedLog
                .take(4)
                .map { entry ->
                    mapOf(
                        "timestampLabel" to entry.timestampLabel.trim().ifBlank { "00:00" }.take(24),
                        "questionAsked" to entry.questionAsked.trim().take(300),
                        "responseGiven" to entry.responseGiven.trim().take(600),
                        "aiObservation" to entry.aiObservation.trim().ifBlank { "Analyzed." }.take(500),
                        "cueFlag" to entry.cueFlag.trim().take(48)
                    )
                }

            val safeMediaFile = report.mediaFileName.trim().takeIf { MEDIA_FILE_REGEX.matches(it) } ?: ""
            val safeSnapshotFile = report.snapshotFileName.trim().takeIf { SNAPSHOT_FILE_REGEX.matches(it) } ?: ""

            val normalizedTruth = report.truthLikelihoodPercent.coerceIn(0, 100)
            val normalizedLie = 100 - normalizedTruth

            val payload = mapOf(
                "userId" to uid,
                "question" to report.question.trim().ifBlank { "Open Statement Scan" }.take(300),
                "subjectResponse" to report.subjectResponse.trim().take(1200),
                "detailedLog" to boundedLog,
                "mediaFileName" to safeMediaFile,
                "snapshotFileName" to safeSnapshotFile,
                "mediaType" to report.mediaType.name,
                "truthLikelihoodPercent" to normalizedTruth,
                "lieLikelihoodPercent" to normalizedLie,
                "stressDeceptionIndex" to report.stressDeceptionIndex.coerceIn(0, 100),
                "verdictBand" to report.verdictBand.trim().ifBlank { "Evaluated" }.take(100),
                "executiveSummary" to report.executiveSummary.trim().ifBlank { "Scan completed." }.take(2000),
                "confidenceNote" to report.confidenceNote.trim().ifBlank { "Probabilistic estimate." }.take(600),
                "eyeMovementScore" to report.eyeMovement.score.coerceIn(0, 100),
                "eyeMovementStatus" to report.eyeMovement.status.trim().ifBlank { "Evaluated" }.take(60),
                "eyeMovementDetail" to report.eyeMovement.detail.trim().ifBlank { "Observed." }.take(1000),
                "pupilDilationScore" to report.pupilDilation.score.coerceIn(0, 100),
                "pupilDilationStatus" to report.pupilDilation.status.trim().ifBlank { "Evaluated" }.take(60),
                "pupilDilationDetail" to report.pupilDilation.detail.trim().ifBlank { "Observed." }.take(1000),
                "microExpressionsScore" to report.microExpressions.score.coerceIn(0, 100),
                "microExpressionsStatus" to report.microExpressions.status.trim().ifBlank { "Evaluated" }.take(60),
                "microExpressionsDetail" to report.microExpressions.detail.trim().ifBlank { "Observed." }.take(1000),
                "breathingVoiceScore" to report.breathingAndVoice.score.coerceIn(0, 100),
                "breathingVoiceStatus" to report.breathingAndVoice.status.trim().ifBlank { "Evaluated" }.take(60),
                "breathingVoiceDetail" to report.breathingAndVoice.detail.trim().ifBlank { "Observed." }.take(1000),
                "keyCues" to boundedCues,
                "factualEstimates" to boundedEstimates,
                "calibrationUsed" to report.calibrationUsed,
                "createdAt" to FieldValue.serverTimestamp()
            )

            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReport(reportId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scanReports/$reportId"
        return try {
            val uid = requireUserId()
            require(REPORT_ID_REGEX.matches(reportId)) {
                "Invalid report ID format."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("scanReports")
                .document(reportId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun FirestoreScanReportDoc.toDomainReport(): AiCueAnalysisReport {
        val estimates = factualEstimates.mapNotNull { entry ->
            val cat = (entry["signalCategory"] as? String).orEmpty()
            val meas = (entry["observedMeasurement"] as? String).orEmpty()
            val est = (entry["factualEstimate"] as? String).orEmpty()
            if (cat.isNotBlank() && est.isNotBlank()) {
                FactualEstimateItem(cat, meas.ifBlank { "Observed" }, est)
            } else {
                null
            }
        }
        val parsedLog = detailedLog.mapNotNull { entry ->
            val ts = (entry["timestampLabel"] as? String).orEmpty().ifBlank { "00:00" }
            val q = (entry["questionAsked"] as? String).orEmpty()
            val r = (entry["responseGiven"] as? String).orEmpty()
            val obs = (entry["aiObservation"] as? String).orEmpty()
            val flag = (entry["cueFlag"] as? String).orEmpty()
            if (q.isNotBlank() || r.isNotBlank() || obs.isNotBlank()) {
                DetailedLogEntry(
                    timestampLabel = ts,
                    questionAsked = q,
                    responseGiven = r,
                    aiObservation = obs,
                    cueFlag = flag
                )
            } else {
                null
            }
        }
        return AiCueAnalysisReport(
            id = id,
            timestampMs = createdAt?.toDate()?.time ?: System.currentTimeMillis(),
            question = question,
            subjectResponse = subjectResponse,
            detailedLog = parsedLog,
            mediaFileName = mediaFileName,
            snapshotFileName = snapshotFileName,
            mediaType = EvidenceMediaType.fromWire(mediaType),
            truthLikelihoodPercent = truthLikelihoodPercent.toInt().coerceIn(0, 100),
            lieLikelihoodPercent = lieLikelihoodPercent.toInt().coerceIn(0, 100),
            stressDeceptionIndex = stressDeceptionIndex.toInt().coerceIn(0, 100),
            verdictBand = verdictBand,
            executiveSummary = executiveSummary,
            confidenceNote = confidenceNote,
            factualEstimates = estimates,
            eyeMovement = ModalityBreakdown(
                score = eyeMovementScore.toInt().coerceIn(0, 100),
                status = eyeMovementStatus,
                detail = eyeMovementDetail
            ),
            pupilDilation = ModalityBreakdown(
                score = pupilDilationScore.toInt().coerceIn(0, 100),
                status = pupilDilationStatus,
                detail = pupilDilationDetail
            ),
            microExpressions = ModalityBreakdown(
                score = microExpressionsScore.toInt().coerceIn(0, 100),
                status = microExpressionsStatus,
                detail = microExpressionsDetail
            ),
            breathingAndVoice = ModalityBreakdown(
                score = breathingVoiceScore.toInt().coerceIn(0, 100),
                status = breathingVoiceStatus,
                detail = breathingVoiceDetail
            ),
            keyCues = keyCues,
            calibrationUsed = calibrationUsed
        )
    }

    companion object {
        private val REPORT_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
        private val MEDIA_FILE_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}\\.(mp4|webm|mov|3gp|mkv|wav)$")
        private val SNAPSHOT_FILE_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}\\.(jpg|jpeg|png)$")
    }
}
