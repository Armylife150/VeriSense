package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.SubjectBaselineProfile
import com.example.sensors.SubjectDossierStore
import com.example.sensors.VOICEPRINT_DIM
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
data class FirestoreSubjectBaselineDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val subjectKey: String = "",
    val subjectName: String = "",
    val restingPupilRatio: Double = 0.34,
    val restingBlinkRatePerMin: Double = 14.0,
    val restingBrowTension: Double = 0.25,
    val restingLipCompression: Double = 0.25,
    val restingVoicePitchHz: Double = 145.0,
    val restingBreathRateBpm: Double = 14.0,
    val voiceprintVector: List<Double> = emptyList(),
    val sampleSeconds: Long = 10L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Cloud-synced private per-user Subject Baseline & Voiceprint repository backed by
 * Firestore /users/{uid}/subjectBaselines/{baselineId}.
 */
class SubjectBaselineRepository(private val db: FirebaseFirestore) {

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
            throw IllegalStateException("User must be signed in with Google before accessing Subject Baselines.")
        }
        return uid
    }

    fun observeBaselines(): Flow<List<SubjectBaselineProfile>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/subjectBaselines"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("subjectBaselines")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val model = doc.toObject(
                            FirestoreSubjectBaselineDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: return@mapNotNull null
                        model.toDomainProfile()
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

    suspend fun upsertBaseline(profile: SubjectBaselineProfile): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/subjectBaselines"
        return try {
            val uid = requireUserId()
            val cleanName = profile.subjectName.trim().ifBlank { "Subject" }.take(100)
            val normalizedKey = SubjectDossierStore.normalizeSubjectKey(
                profile.subjectKey.ifBlank { cleanName }
            ).ifBlank { "subject" }
            val docId = toSafeDocId(normalizedKey)
            val docRef = db.collection("users")
                .document(uid)
                .collection("subjectBaselines")
                .document(docId)
            docPath = docRef.path

            val safeVoiceprint = if (profile.voiceprintVector.size == VOICEPRINT_DIM) {
                profile.voiceprintVector.map { v ->
                    if (v.isFinite()) v.toDouble().coerceIn(-1.0, 1.0) else 0.0
                }
            } else {
                emptyList()
            }

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updates = mapOf(
                    "subjectName" to cleanName,
                    "restingPupilRatio" to safeDouble(profile.restingPupilRatio, 0.34, 0.05, 0.95),
                    "restingBlinkRatePerMin" to safeDouble(profile.restingBlinkRatePerMin, 14.0, 1.0, 60.0),
                    "restingBrowTension" to safeDouble(profile.restingBrowTension, 0.25, 0.0, 1.0),
                    "restingLipCompression" to safeDouble(profile.restingLipCompression, 0.25, 0.0, 1.0),
                    "restingVoicePitchHz" to safeDouble(profile.restingVoicePitchHz, 145.0, 50.0, 450.0),
                    "restingBreathRateBpm" to safeDouble(profile.restingBreathRateBpm, 14.0, 4.0, 45.0),
                    "voiceprintVector" to safeVoiceprint,
                    "sampleSeconds" to profile.sampleSeconds.coerceIn(5, 30),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "subjectKey" to normalizedKey.take(80),
                    "subjectName" to cleanName,
                    "restingPupilRatio" to safeDouble(profile.restingPupilRatio, 0.34, 0.05, 0.95),
                    "restingBlinkRatePerMin" to safeDouble(profile.restingBlinkRatePerMin, 14.0, 1.0, 60.0),
                    "restingBrowTension" to safeDouble(profile.restingBrowTension, 0.25, 0.0, 1.0),
                    "restingLipCompression" to safeDouble(profile.restingLipCompression, 0.25, 0.0, 1.0),
                    "restingVoicePitchHz" to safeDouble(profile.restingVoicePitchHz, 145.0, 50.0, 450.0),
                    "restingBreathRateBpm" to safeDouble(profile.restingBreathRateBpm, 14.0, 4.0, 45.0),
                    "voiceprintVector" to safeVoiceprint,
                    "sampleSeconds" to profile.sampleSeconds.coerceIn(5, 30),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteBaseline(baselineId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/subjectBaselines/$baselineId"
        return try {
            val uid = requireUserId()
            require(DOC_ID_REGEX.matches(baselineId)) {
                "Invalid baseline ID format."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("subjectBaselines")
                .document(baselineId)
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

    private fun FirestoreSubjectBaselineDoc.toDomainProfile(): SubjectBaselineProfile? {
        if (subjectName.isBlank()) return null
        val vp = if (voiceprintVector.size == VOICEPRINT_DIM) {
            voiceprintVector.map { if (it.isFinite()) it.toFloat().coerceIn(-1f, 1f) else 0f }
        } else {
            emptyList()
        }
        return SubjectBaselineProfile(
            id = id,
            subjectKey = subjectKey.ifBlank { SubjectDossierStore.normalizeSubjectKey(subjectName) },
            subjectName = subjectName,
            restingPupilRatio = restingPupilRatio.toFloat().coerceIn(0.05f, 0.95f),
            restingBlinkRatePerMin = restingBlinkRatePerMin.toFloat().coerceIn(1f, 60f),
            restingBrowTension = restingBrowTension.toFloat().coerceIn(0f, 1f),
            restingLipCompression = restingLipCompression.toFloat().coerceIn(0f, 1f),
            restingVoicePitchHz = restingVoicePitchHz.toFloat().coerceIn(50f, 450f),
            restingBreathRateBpm = restingBreathRateBpm.toFloat().coerceIn(4f, 45f),
            voiceprintVector = vp,
            sampleSeconds = sampleSeconds.toInt().coerceIn(5, 30),
            calibratedAtMs = updatedAt?.toDate()?.time ?: createdAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }

    companion object {
        private val DOC_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")

        private fun safeDouble(value: Float, fallback: Double, min: Double, max: Double): Double {
            return if (value.isFinite()) value.toDouble().coerceIn(min, max) else fallback
        }

        fun toSafeDocId(subjectKey: String): String {
            val cleaned = subjectKey
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(64)
            return if (cleaned.isNotBlank()) "bl_$cleaned" else "bl_subject"
        }
    }
}
