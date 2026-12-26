package com.example.model

/**
 * Verified public social media or web profile link returned by AI Person Lookup.
 */
data class SocialProfileLink(
    val platform: String = "",
    val handleOrTitle: String = "",
    val url: String = ""
)

/**
 * Probable public identity candidate matched from user clues, spoken transcript,
 * broadcast lower-thirds/chyrons, and grounded public web/social search.
 */
data class PersonLookupCandidate(
    val fullName: String = "",
    val confidenceLevel: String = "Possible Match",
    val roleOrTitle: String = "",
    val organization: String = "",
    val summary: String = "",
    val matchRationale: String = "",
    val socialProfiles: List<SocialProfileLink> = emptyList()
)

/**
 * Active subject ID pinned onto the Live Camera HUD and Live Screen Watch feed
 * like a tactical Flock-camera identification plate.
 */
data class ActiveIdentifiedSubject(
    val fullName: String,
    val roleOrTitle: String = "",
    val primaryHandle: String = "",
    val confidenceLevel: String = "Match",
    val sourcePlatform: String = "Public Web"
) {
    val compactSubline: String
        get() = listOf(roleOrTitle, primaryHandle)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" • ")
            .ifBlank { "$sourcePlatform • $confidenceLevel" }
}

/**
 * Complete result payload from an AI Person & Social Media Lookup query.
 */
data class PersonLookupResult(
    val querySummary: String = "",
    val visualTextExtracted: String = "",
    val candidates: List<PersonLookupCandidate> = emptyList(),
    val groundedSources: List<SocialProfileLink> = emptyList(),
    val privacyNotice: String = "Researched via public web & social listings, visible broadcast text, and user clues.",
    val timestampMs: Long = System.currentTimeMillis()
)

sealed interface PersonLookupUiState {
    data object Idle : PersonLookupUiState
    data class Searching(val statusMessage: String) : PersonLookupUiState
    data class Success(val result: PersonLookupResult) : PersonLookupUiState
    data class Error(val message: String) : PersonLookupUiState
}
