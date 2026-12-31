package com.example.sensors

import android.content.Context
import androidx.core.content.edit
import com.example.ai.LocalAiConfig
import com.example.ai.LocalAiMode
import com.example.model.AiFeedbackRule
import com.example.model.EnrolledFaceProfile
import com.example.ui.theme.AppThemeStyle
import com.example.viewmodel.MAX_SCAN_DURATION_SEC
import com.example.viewmodel.MIN_SCAN_DURATION_SEC
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS_NAME = "verisense_settings"
private const val KEY_LIVE_SCAN_DURATION_SEC = "live_scan_duration_sec"
private const val KEY_AI_FEEDBACK_RULES_JSON = "ai_feedback_rules_json"
private const val KEY_APP_THEME_STYLE = "app_theme_style"
private const val KEY_JARVIS_DEFAULT_MIGRATED = "jarvis_hud_v4_default_migrated"
private const val KEY_SOUND_ENABLED = "sound_effects_enabled"
private const val KEY_VOICE_BRIEFINGS_ENABLED = "jarvis_voice_briefings_enabled"
private const val KEY_SHOW_LIVE_FACE_LABELS = "show_live_face_labels"
private const val KEY_LIVE_FACE_AUTO_MATCH = "live_face_auto_match_enabled"
private const val KEY_ENROLLED_FACE_PROFILES_JSON = "enrolled_face_profiles_json"
private const val KEY_LOCAL_AI_ENABLED = "local_ai_enabled"
private const val KEY_LOCAL_AI_MODE = "local_ai_mode"
private const val KEY_LOCAL_AI_ENDPOINT = "local_ai_endpoint"
private const val KEY_LOCAL_AI_MODEL_NAME = "local_ai_model_name"
private const val KEY_LOCAL_AI_FILE_NAME = "local_ai_file_name"
private const val KEY_LOCAL_AI_FILE_URI = "local_ai_file_uri"
private const val MAX_LOCAL_RULES = 25
private const val MAX_LOCAL_FACE_PROFILES = 50

/**
 * Lightweight app-private preference store for client-only scanner settings,
 * selected visual/audio theme, optional Local AI Co-Pilot config, and local
 * mirror of user-taught AI calibration lessons and enrolled face profiles.
 */
class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLiveScanDurationSec(): Int {
        return prefs.getInt(KEY_LIVE_SCAN_DURATION_SEC, MIN_SCAN_DURATION_SEC)
            .coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
    }

    fun setLiveScanDurationSec(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
        prefs.edit { putInt(KEY_LIVE_SCAN_DURATION_SEC, clamped) }
    }

    fun getThemeStyle(): AppThemeStyle {
        if (!prefs.getBoolean(KEY_JARVIS_DEFAULT_MIGRATED, false)) {
            prefs.edit {
                putBoolean(KEY_JARVIS_DEFAULT_MIGRATED, true)
                putString(KEY_APP_THEME_STYLE, AppThemeStyle.JARVIS_HUD.id)
            }
            return AppThemeStyle.JARVIS_HUD
        }
        return AppThemeStyle.fromId(prefs.getString(KEY_APP_THEME_STYLE, null))
    }

    fun setThemeStyle(style: AppThemeStyle) {
        prefs.edit {
            putBoolean(KEY_JARVIS_DEFAULT_MIGRATED, true)
            putString(KEY_APP_THEME_STYLE, style.id)
        }
    }

    fun getSoundEnabled(): Boolean {
        return prefs.getBoolean(KEY_SOUND_ENABLED, true)
    }

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SOUND_ENABLED, enabled) }
    }

    fun getVoiceBriefingsEnabled(): Boolean {
        return prefs.getBoolean(KEY_VOICE_BRIEFINGS_ENABLED, true)
    }

    fun setVoiceBriefingsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_VOICE_BRIEFINGS_ENABLED, enabled) }
    }

    fun getShowLiveFaceLabels(): Boolean {
        return prefs.getBoolean(KEY_SHOW_LIVE_FACE_LABELS, true)
    }

    fun setShowLiveFaceLabels(show: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_LIVE_FACE_LABELS, show) }
    }

    fun getLiveFaceAutoMatchEnabled(): Boolean {
        return prefs.getBoolean(KEY_LIVE_FACE_AUTO_MATCH, true)
    }

    fun setLiveFaceAutoMatchEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_LIVE_FACE_AUTO_MATCH, enabled) }
    }

    fun getLocalAiConfig(): LocalAiConfig {
        val rawUri = prefs.getString(KEY_LOCAL_AI_FILE_URI, "").orEmpty().trim()
        val safeUri = if (rawUri.startsWith("content://", ignoreCase = true)) rawUri.take(400) else ""
        return LocalAiConfig(
            enabled = prefs.getBoolean(KEY_LOCAL_AI_ENABLED, false),
            mode = LocalAiMode.fromId(prefs.getString(KEY_LOCAL_AI_MODE, null)),
            endpointUrl = prefs.getString(KEY_LOCAL_AI_ENDPOINT, "http://127.0.0.1:11434/v1/chat/completions")
                ?: "http://127.0.0.1:11434/v1/chat/completions",
            modelName = prefs.getString(KEY_LOCAL_AI_MODEL_NAME, "gemma3:4b") ?: "gemma3:4b",
            localModelFileName = prefs.getString(KEY_LOCAL_AI_FILE_NAME, "").orEmpty(),
            localModelUri = safeUri
        )
    }

    fun setLocalAiConfig(config: LocalAiConfig) {
        val rawUri = config.localModelUri.trim()
        val safeUri = if (rawUri.startsWith("content://", ignoreCase = true)) rawUri.take(400) else ""
        prefs.edit {
            putBoolean(KEY_LOCAL_AI_ENABLED, config.enabled)
            putString(KEY_LOCAL_AI_MODE, config.mode.id)
            putString(KEY_LOCAL_AI_ENDPOINT, config.endpointUrl.trim().take(300))
            putString(KEY_LOCAL_AI_MODEL_NAME, config.modelName.trim().take(80))
            putString(KEY_LOCAL_AI_FILE_NAME, config.localModelFileName.trim().take(180))
            putString(KEY_LOCAL_AI_FILE_URI, safeUri)
        }
    }

    fun getAiFeedbackRules(): List<AiFeedbackRule> {
        val raw = prefs.getString(KEY_AI_FEEDBACK_RULES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val correction = obj.optString("userCorrection").trim()
                    val lesson = obj.optString("learnedLesson").trim()
                    if (id.isNotBlank() && correction.isNotBlank() && lesson.isNotBlank() && size < MAX_LOCAL_RULES) {
                        add(
                            AiFeedbackRule(
                                id = id.take(128),
                                reportId = obj.optString("reportId").trim().take(128),
                                originalVerdict = obj.optString("originalVerdict").trim().take(100),
                                userCorrection = correction.take(600),
                                learnedLesson = lesson.take(300),
                                aiAcknowledgement = obj.optString("aiAcknowledgement").trim().take(600),
                                category = obj.optString("category", "General").trim().ifBlank { "General" }.take(40),
                                createdAtMs = obj.optLong("createdAtMs", 0L).coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAiFeedbackRules(rules: List<AiFeedbackRule>) {
        val arr = JSONArray()
        rules.take(MAX_LOCAL_RULES).forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("id", rule.id.take(128))
                    put("reportId", rule.reportId.take(128))
                    put("originalVerdict", rule.originalVerdict.take(100))
                    put("userCorrection", rule.userCorrection.take(600))
                    put("learnedLesson", rule.learnedLesson.take(300))
                    put("aiAcknowledgement", rule.aiAcknowledgement.take(600))
                    put("category", rule.category.take(40))
                    put("createdAtMs", rule.createdAtMs)
                }
            )
        }
        prefs.edit { putString(KEY_AI_FEEDBACK_RULES_JSON, arr.toString()) }
    }

    fun getEnrolledFaceProfiles(): List<EnrolledFaceProfile> {
        val raw = prefs.getString(KEY_ENROLLED_FACE_PROFILES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val fullName = obj.optString("fullName").trim()
                    val vecArr = obj.optJSONArray("faceEmbedding") ?: continue
                    if (id.isBlank() || fullName.isBlank() || vecArr.length() != FACE_EMBEDDING_DIM || size >= MAX_LOCAL_FACE_PROFILES) {
                        continue
                    }
                    val embedding = List(FACE_EMBEDDING_DIM) { idx ->
                        val d = vecArr.optDouble(idx, 0.0)
                        if (d.isFinite()) d.toFloat().coerceIn(-1f, 1f) else 0f
                    }
                    add(
                        EnrolledFaceProfile(
                            id = id.take(128),
                            fullName = fullName.take(100),
                            roleOrTitle = obj.optString("roleOrTitle").trim().take(120),
                            organization = obj.optString("organization").trim().take(100),
                            primaryHandle = obj.optString("primaryHandle").trim().take(80),
                            notes = obj.optString("notes").trim().take(1000),
                            sourceLabel = obj.optString("sourceLabel", "Photo Import").trim().ifBlank { "Photo Import" }.take(40),
                            snapshotFileName = obj.optString("snapshotFileName").trim().take(80)
                                .takeIf { EvidenceMediaStore.SAFE_FILE_NAME_REGEX.matches(it) } ?: "",
                            faceEmbedding = embedding,
                            embeddingVersion = obj.optInt("embeddingVersion", FACE_EMBEDDING_VERSION).coerceIn(1, 10),
                            sampleCount = obj.optInt("sampleCount", 1).coerceIn(1, 20),
                            createdAtMs = obj.optLong("createdAtMs", 0L).coerceAtLeast(0L),
                            updatedAtMs = obj.optLong("updatedAtMs", 0L).coerceAtLeast(0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveEnrolledFaceProfiles(profiles: List<EnrolledFaceProfile>) {
        val arr = JSONArray()
        profiles.take(MAX_LOCAL_FACE_PROFILES).forEach { profile ->
            if (profile.faceEmbedding.size != FACE_EMBEDDING_DIM) return@forEach
            val vecArr = JSONArray()
            profile.faceEmbedding.forEach { v ->
                vecArr.put(if (v.isFinite()) v.toDouble().coerceIn(-1.0, 1.0) else 0.0)
            }
            arr.put(
                JSONObject().apply {
                    put("id", profile.id.take(128))
                    put("fullName", profile.fullName.take(100))
                    put("roleOrTitle", profile.roleOrTitle.take(120))
                    put("organization", profile.organization.take(100))
                    put("primaryHandle", profile.primaryHandle.take(80))
                    put("notes", profile.notes.take(1000))
                    put("sourceLabel", profile.sourceLabel.take(40))
                    put(
                        "snapshotFileName",
                        profile.snapshotFileName.trim().take(80)
                            .takeIf { EvidenceMediaStore.SAFE_FILE_NAME_REGEX.matches(it) } ?: ""
                    )
                    put("faceEmbedding", vecArr)
                    put("embeddingVersion", profile.embeddingVersion.coerceIn(1, 10))
                    put("sampleCount", profile.sampleCount.coerceIn(1, 20))
                    put("createdAtMs", profile.createdAtMs)
                    put("updatedAtMs", profile.updatedAtMs)
                }
            )
        }
        prefs.edit { putString(KEY_ENROLLED_FACE_PROFILES_JSON, arr.toString()) }
    }
}
