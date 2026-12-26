package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.AiFeedbackRule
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
data class FirestoreAiMemoryDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val reportId: String = "",
    val originalVerdict: String = "",
    val userCorrection: String = "",
    val learnedLesson: String = "",
    val aiAcknowledgement: String = "",
    val category: String = "General",
    @ServerTimestamp val createdAt: Timestamp? = null
)

class AiMemoryRepository(private val db: FirebaseFirestore) {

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

    fun observeRules(): Flow<List<AiFeedbackRule>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/aiMemory"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("aiMemory")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(25)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc -> doc.toAiFeedbackRule() }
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

    suspend fun saveRule(rule: AiFeedbackRule): Result<String> {
        val uid = try {
            requireUserId()
        } catch (e: IllegalStateException) {
            return Result.failure(e)
        }
        val docRef = if (rule.id.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
            db.collection("users").document(uid).collection("aiMemory").document(rule.id)
        } else {
            db.collection("users").document(uid).collection("aiMemory").document()
        }
        val path = "users/$uid/aiMemory/${docRef.id}"
        val payload = hashMapOf<String, Any>(
            "userId" to uid,
            "reportId" to rule.reportId.trim().take(128),
            "originalVerdict" to rule.originalVerdict.trim().take(100),
            "userCorrection" to rule.userCorrection.trim().ifBlank { "Calibration feedback" }.take(600),
            "learnedLesson" to rule.learnedLesson.trim().ifBlank { "Apply user calibration correction." }.take(300),
            "aiAcknowledgement" to rule.aiAcknowledgement.trim().take(600),
            "category" to rule.category.trim().ifBlank { "General" }.take(40),
            "createdAt" to FieldValue.serverTimestamp()
        )
        return try {
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteRule(ruleId: String): Result<Unit> {
        if (!ruleId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
            return Result.failure(IllegalArgumentException("Invalid AI memory rule ID."))
        }
        val uid = try {
            requireUserId()
        } catch (e: IllegalStateException) {
            return Result.failure(e)
        }
        val path = "users/$uid/aiMemory/$ruleId"
        return try {
            db.collection("users")
                .document(uid)
                .collection("aiMemory")
                .document(ruleId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun DocumentSnapshot.toAiFeedbackRule(): AiFeedbackRule? {
        val doc = toObject(
            FirestoreAiMemoryDoc::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        ) ?: return null
        if (doc.userCorrection.isBlank() || doc.learnedLesson.isBlank()) return null
        return AiFeedbackRule(
            id = id,
            reportId = doc.reportId,
            originalVerdict = doc.originalVerdict,
            userCorrection = doc.userCorrection,
            learnedLesson = doc.learnedLesson,
            aiAcknowledgement = doc.aiAcknowledgement,
            category = doc.category.ifBlank { "General" },
            createdAtMs = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }
}
