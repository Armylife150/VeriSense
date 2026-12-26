package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.EnrolledFaceProfile
import com.example.sensors.FACE_EMBEDDING_DIM
import com.example.sensors.FACE_EMBEDDING_VERSION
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
data class FirestoreFaceProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val roleOrTitle: String = "",
    val organization: String = "",
    val primaryHandle: String = "",
    val notes: String = "",
    val sourceLabel: String = "Photo Import",
    val snapshotFileName: String = "",
    val faceEmbedding: List<Double> = emptyList(),
    val embeddingVersion: Long = FACE_EMBEDDING_VERSION.toLong(),
    val sampleCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Cloud-synced private per-user Facial Recognition Database repository backed by
 * Firestore /users/{uid}/faceProfiles/{profileId}.
 */
class FaceDatabaseRepository(private val db: FirebaseFirestore) {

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
            throw IllegalStateException("User must be signed in with Google before accessing Face Database.")
        }
        return uid
    }

    fun observeProfiles(): Flow<List<EnrolledFaceProfile>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/faceProfiles"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("faceProfiles")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val model = doc.toObject(
                            FirestoreFaceProfileDoc::class.java,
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

    suspend fun saveProfile(profile: EnrolledFaceProfile): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/faceProfiles"
        return try {
            val uid = requireUserId()
            require(profile.faceEmbedding.size == FACE_EMBEDDING_DIM) {
                "Face embedding must contain exactly $FACE_EMBEDDING_DIM values."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("faceProfiles")
                .document()
            docPath = docRef.path

            val safeName = profile.fullName.trim().ifBlank { "Unnamed Subject" }.take(100)
            val safeSource = profile.sourceLabel.trim().ifBlank { "Photo Import" }.take(40)
            val safeSnapshot = profile.snapshotFileName.trim().takeIf { SNAPSHOT_FILE_REGEX.matches(it) } ?: ""
            val sanitizedEmbedding = profile.faceEmbedding.map { v ->
                if (v.isFinite()) v.toDouble().coerceIn(-1.0, 1.0) else 0.0
            }

            val payload = mapOf(
                "userId" to uid,
                "fullName" to safeName,
                "roleOrTitle" to profile.roleOrTitle.trim().take(120),
                "organization" to profile.organization.trim().take(100),
                "primaryHandle" to profile.primaryHandle.trim().take(80),
                "notes" to profile.notes.trim().take(1000),
                "sourceLabel" to safeSource,
                "snapshotFileName" to safeSnapshot,
                "faceEmbedding" to sanitizedEmbedding,
                "embeddingVersion" to profile.embeddingVersion.coerceIn(1, 10),
                "sampleCount" to profile.sampleCount.coerceIn(1, 20),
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

    suspend fun updateProfile(profile: EnrolledFaceProfile): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/faceProfiles/${profile.id}"
        return try {
            val uid = requireUserId()
            require(DOC_ID_REGEX.matches(profile.id)) {
                "Invalid face profile ID format."
            }
            require(profile.faceEmbedding.size == FACE_EMBEDDING_DIM) {
                "Face embedding must contain exactly $FACE_EMBEDDING_DIM values."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("faceProfiles")
                .document(profile.id)
            docPath = docRef.path

            val safeName = profile.fullName.trim().ifBlank { "Unnamed Subject" }.take(100)
            val safeSnapshot = profile.snapshotFileName.trim().takeIf { SNAPSHOT_FILE_REGEX.matches(it) } ?: ""
            val sanitizedEmbedding = profile.faceEmbedding.map { v ->
                if (v.isFinite()) v.toDouble().coerceIn(-1.0, 1.0) else 0.0
            }

            val updates = mapOf(
                "fullName" to safeName,
                "roleOrTitle" to profile.roleOrTitle.trim().take(120),
                "organization" to profile.organization.trim().take(100),
                "primaryHandle" to profile.primaryHandle.trim().take(80),
                "notes" to profile.notes.trim().take(1000),
                "snapshotFileName" to safeSnapshot,
                "faceEmbedding" to sanitizedEmbedding,
                "embeddingVersion" to profile.embeddingVersion.coerceIn(1, 10),
                "sampleCount" to profile.sampleCount.coerceIn(1, 20),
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

    suspend fun deleteProfile(profileId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/faceProfiles/$profileId"
        return try {
            val uid = requireUserId()
            require(DOC_ID_REGEX.matches(profileId)) {
                "Invalid face profile ID format."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("faceProfiles")
                .document(profileId)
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

    private fun FirestoreFaceProfileDoc.toDomainProfile(): EnrolledFaceProfile? {
        if (fullName.isBlank() || faceEmbedding.size != FACE_EMBEDDING_DIM) return null
        val floatVec = faceEmbedding.map { d ->
            if (d.isFinite()) d.toFloat().coerceIn(-1f, 1f) else 0f
        }
        return EnrolledFaceProfile(
            id = id,
            fullName = fullName,
            roleOrTitle = roleOrTitle,
            organization = organization,
            primaryHandle = primaryHandle,
            notes = notes,
            sourceLabel = sourceLabel.ifBlank { "Photo Import" },
            snapshotFileName = snapshotFileName,
            faceEmbedding = floatVec,
            embeddingVersion = embeddingVersion.toInt().coerceIn(1, 10),
            sampleCount = sampleCount.toInt().coerceIn(1, 20),
            createdAtMs = createdAt?.toDate()?.time ?: System.currentTimeMillis(),
            updatedAtMs = updatedAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }

    companion object {
        private val DOC_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
        private val SNAPSHOT_FILE_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}\\.(jpg|jpeg|png)$")
    }
}
