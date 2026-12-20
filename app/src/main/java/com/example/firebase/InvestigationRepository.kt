package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.DetailedLogEntry
import com.example.model.EvidenceMediaType
import com.example.model.InvestigationStatus
import com.example.model.SavedInvestigation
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
data class FirestoreInvestigationDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val subjectName: String = "",
    val notes: String = "",
    val status: String = InvestigationStatus.OPEN.name,
    val linkedReportId: String = "",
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
    val keyCues: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class InvestigationRepository(private val db: FirebaseFirestore) {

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

    fun observeInvestigations(): Flow<List<SavedInvestigation>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/investigations"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("investigations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val model = doc.toObject(
                            FirestoreInvestigationDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: return@mapNotNull null
                        model.toDomainInvestigation()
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

    suspend fun saveInvestigation(investigation: SavedInvestigation): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/investigations"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users")
                .document(uid)
                .collection("investigations")
                .document()
            docPath = docRef.path

            val boundedCues = investigation.keyCues
                .map { it.trim().take(160) }
                .filter { it.isNotEmpty() }
                .take(4)

            val boundedLog = investigation.detailedLog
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

            val safeMediaFile = investigation.mediaFileName.trim().takeIf { MEDIA_FILE_REGEX.matches(it) } ?: ""
            val safeSnapshotFile = investigation.snapshotFileName.trim().takeIf { SNAPSHOT_FILE_REGEX.matches(it) } ?: ""

            val normalizedTruth = investigation.truthLikelihoodPercent.coerceIn(0, 100)
            val normalizedLie = 100 - normalizedTruth
            val safeTitle = investigation.title.trim().ifBlank { "Untitled Investigation" }.take(120)

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "subjectName" to investigation.subjectName.trim().take(80),
                "notes" to investigation.notes.trim().take(2000),
                "status" to investigation.status.name,
                "linkedReportId" to investigation.linkedReportId.trim().take(128),
                "question" to investigation.question.trim().take(300),
                "subjectResponse" to investigation.subjectResponse.trim().take(1200),
                "detailedLog" to boundedLog,
                "mediaFileName" to safeMediaFile,
                "snapshotFileName" to safeSnapshotFile,
                "mediaType" to investigation.mediaType.name,
                "truthLikelihoodPercent" to normalizedTruth,
                "lieLikelihoodPercent" to normalizedLie,
                "stressDeceptionIndex" to investigation.stressDeceptionIndex.coerceIn(0, 100),
                "verdictBand" to investigation.verdictBand.trim().take(100),
                "executiveSummary" to investigation.executiveSummary.trim().take(2000),
                "keyCues" to boundedCues,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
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

    suspend fun updateInvestigation(
        investigationId: String,
        title: String,
        subjectName: String,
        notes: String,
        status: InvestigationStatus
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/investigations/$investigationId"
        return try {
            val uid = requireUserId()
            require(DOC_ID_REGEX.matches(investigationId)) {
                "Invalid investigation ID format."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("investigations")
                .document(investigationId)
            docPath = docRef.path

            val safeTitle = title.trim().ifBlank { "Untitled Investigation" }.take(120)
            val updates = mapOf(
                "title" to safeTitle,
                "subjectName" to subjectName.trim().take(80),
                "notes" to notes.trim().take(2000),
                "status" to status.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteInvestigation(investigationId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/investigations/$investigationId"
        return try {
            val uid = requireUserId()
            require(DOC_ID_REGEX.matches(investigationId)) {
                "Invalid investigation ID format."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("investigations")
                .document(investigationId)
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

    private fun FirestoreInvestigationDoc.toDomainInvestigation(): SavedInvestigation {
        val normTruth = truthLikelihoodPercent.toInt().coerceIn(0, 100)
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
        return SavedInvestigation(
            id = id,
            title = title,
            subjectName = subjectName,
            notes = notes,
            status = InvestigationStatus.fromWire(status),
            linkedReportId = linkedReportId,
            question = question,
            subjectResponse = subjectResponse,
            detailedLog = parsedLog,
            mediaFileName = mediaFileName,
            snapshotFileName = snapshotFileName,
            mediaType = EvidenceMediaType.fromWire(mediaType),
            truthLikelihoodPercent = normTruth,
            lieLikelihoodPercent = 100 - normTruth,
            stressDeceptionIndex = stressDeceptionIndex.toInt().coerceIn(0, 100),
            verdictBand = verdictBand,
            executiveSummary = executiveSummary,
            keyCues = keyCues,
            createdAtMs = createdAt?.toDate()?.time ?: System.currentTimeMillis(),
            updatedAtMs = updatedAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }

    companion object {
        private val DOC_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
        private val MEDIA_FILE_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}\\.(mp4|webm|mov|3gp|mkv|wav)$")
        private val SNAPSHOT_FILE_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}\\.(jpg|jpeg|png)$")
    }
}
