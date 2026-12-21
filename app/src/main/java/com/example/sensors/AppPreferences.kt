package com.example.sensors

import android.content.Context
import com.example.model.AiFeedbackRule
import com.example.viewmodel.MAX_SCAN_DURATION_SEC
import com.example.viewmodel.MIN_SCAN_DURATION_SEC
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS_NAME = "verisense_settings"
private const val KEY_LIVE_SCAN_DURATION_SEC = "live_scan_duration_sec"
private const val KEY_AI_FEEDBACK_RULES_JSON = "ai_feedback_rules_json"
private const val MAX_LOCAL_RULES = 25

/**
 * Lightweight app-private preference store for client-only scanner settings
 * and local mirror of user-taught AI calibration lessons.
 */
class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLiveScanDurationSec(): Int {
        return prefs.getInt(KEY_LIVE_SCAN_DURATION_SEC, MIN_SCAN_DURATION_SEC)
            .coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
    }

    fun setLiveScanDurationSec(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
        prefs.edit().putInt(KEY_LIVE_SCAN_DURATION_SEC, clamped).apply()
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
        prefs.edit().putString(KEY_AI_FEEDBACK_RULES_JSON, arr.toString()).apply()
    }
}
