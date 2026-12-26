package com.example.model

/**
 * An enrolled subject profile stored in the user's private Facial Recognition Database
 * (synced to Firestore /users/{uid}/faceProfiles and mirrored locally for offline/guest use).
 */
data class EnrolledFaceProfile(
    val id: String = "",
    val fullName: String = "",
    val roleOrTitle: String = "",
    val organization: String = "",
    val primaryHandle: String = "",
    val notes: String = "",
    val sourceLabel: String = "Photo Import",
    val snapshotFileName: String = "",
    val faceEmbedding: List<Float> = emptyList(),
    val embeddingVersion: Int = 1,
    val sampleCount: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val compactSubline: String
        get() = listOf(roleOrTitle, organization, primaryHandle)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" • ")
            .ifBlank { "$sourceLabel • $sampleCount sample${if (sampleCount == 1) "" else "s"}" }

    fun toActiveIdentifiedSubject(matchPercent: Int? = null): ActiveIdentifiedSubject {
        val badge = if (matchPercent != null) "Face DB • $matchPercent%" else "Face DB"
        val confidence = when {
            matchPercent == null -> "Enrolled Subject"
            matchPercent >= 84 -> "High Biometric Match ($matchPercent%)"
            matchPercent >= 72 -> "Probable Match ($matchPercent%)"
            else -> "Possible Match ($matchPercent%)"
        }
        return ActiveIdentifiedSubject(
            fullName = fullName,
            roleOrTitle = roleOrTitle.ifBlank { organization },
            primaryHandle = primaryHandle,
            confidenceLevel = confidence,
            sourcePlatform = badge
        )
    }
}

/**
 * Ranked biometric match produced by searching a query faceprint against the Face Database.
 */
data class FaceMatchCandidate(
    val profile: EnrolledFaceProfile,
    val similarity: Float,
    val matchPercent: Int,
    val confidenceBand: String,
    val isStrongMatch: Boolean
)

/**
 * Result of extracting a 128-dimensional faceprint from a photo or camera frame.
 */
data class FaceSearchResult(
    val querySummary: String = "",
    val faceDetected: Boolean = false,
    val qualityScore: Int = 0,
    val poseNote: String = "",
    val searchedCount: Int = 0,
    val matches: List<FaceMatchCandidate> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis()
)

sealed interface FaceSearchUiState {
    data object Idle : FaceSearchUiState
    data class Searching(val statusMessage: String) : FaceSearchUiState
    data class Success(val result: FaceSearchResult) : FaceSearchUiState
    data class Error(val message: String) : FaceSearchUiState
}
