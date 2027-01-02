package com.mlbbassistant

import android.content.Context
import android.content.SharedPreferences

/**
 * Shared state contract between MainActivity, ScreenCaptureService, and FloatingAssistantService.
 * Uses typed booleans and structured fields instead of fragile UI-status string matching.
 */
object AssistantPrefs {
    private const val PREFS_NAME = "capture_state"

    const val KEY_CAPTURE_ACTIVE = "capture_active"
    const val KEY_STATUS = "status"
    const val KEY_FRAME_INFO = "frame_info"
    const val KEY_OCR_TEXT = "ocr_text"
    const val KEY_OCR_PHASE = "ocr_phase"
    const val KEY_DETECTED_OCR = "detected"
    const val KEY_AI_READY = "ai_ready"
    const val KEY_AI_STATUS = "ai_status"
    const val KEY_VISION_LEFT = "vision_left"
    const val KEY_VISION_RIGHT = "vision_right"
    const val KEY_LOCAL_SIDE = "local_side"
    const val KEY_PREFERRED_ROLE = "preferred_role"
    const val KEY_MANUAL_ENEMIES = "manual_enemies"
    const val KEY_MANUAL_ALLIES = "manual_allies"
    const val KEY_SELECTED_HERO = "selected_hero"
    const val KEY_RESET_SEQ = "reset_seq"
    const val KEY_UPDATED = "updated"

    const val SIDE_LEFT = "Chap"
    const val SIDE_RIGHT = "O‘ng"

    val ALL_ROLES = listOf(
        "Barchasi",
        "Roam / Tank",
        "Mid / Mage",
        "Gold / MM",
        "EXP / Fighter",
        "Jungle / Assassin"
    )

    fun roleShortLabel(role: String): String = when {
        role.contains("Roam", true) || role.contains("Tank", true) -> "Roam"
        role.contains("Mid", true) || role.contains("Mage", true) -> "Mid"
        role.contains("Gold", true) || role.contains("Marksman", true) || role.contains("MM", true) -> "Gold"
        role.contains("EXP", true) || role.contains("Fighter", true) -> "EXP"
        role.contains("Jungle", true) || role.contains("Assassin", true) -> "Jgl"
        else -> "All"
    }

    fun normalizeRole(role: String?): String = when {
        role.isNullOrBlank() -> "Barchasi"
        role.contains("Roam", true) || role.contains("Tank", true) -> "Roam / Tank"
        role.contains("Mid", true) || role.contains("Mage", true) -> "Mid / Mage"
        role.contains("Gold", true) || role.contains("Marksman", true) || role.contains("MM", true) -> "Gold / MM"
        role.contains("EXP", true) || role.contains("Fighter", true) -> "EXP / Fighter"
        role.contains("Jungle", true) || role.contains("Assassin", true) -> "Jungle / Assassin"
        else -> "Barchasi"
    }

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun encodeVision(items: List<Pair<String, Float>>): String =
        items.joinToString(",") { "${it.first}|${String.format(java.util.Locale.US, "%.3f", it.second)}" }

    fun parseVision(raw: String, minConfidence: Float = 0.55f): List<Pair<String, Float>> =
        raw.split(",").mapNotNull { entry ->
            val parts = entry.split("|")
            if (parts.size < 2) null else {
                val name = parts[0].trim()
                val conf = parts[1].trim().replace(',', '.').toFloatOrNull() ?: 0f
                if (name.isBlank() || conf < minConfidence) null else name to conf
            }
        }.distinctBy { it.first }.take(5)

    fun parseNameSet(raw: String): Set<String> =
        raw.split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()

    fun encodeNameSet(names: Set<String>): String =
        names.map { it.trim() }.filter { it.isNotBlank() }.joinToString(",")

    fun clearDraftState(context: Context) {
        val p = prefs(context)
        val nextSeq = p.getInt(KEY_RESET_SEQ, 0) + 1
        p.edit()
            .putString(KEY_VISION_LEFT, "")
            .putString(KEY_VISION_RIGHT, "")
            .putString(KEY_DETECTED_OCR, "")
            .putString(KEY_MANUAL_ENEMIES, "")
            .putString(KEY_MANUAL_ALLIES, "")
            .putString(KEY_OCR_PHASE, "")
            .putInt(KEY_RESET_SEQ, nextSeq)
            .apply()
    }

    /**
     * Combines manual picks (highest priority) with live AI detections without exceeding 5 per side.
     */
    fun mergedEnemies(context: Context, minConfidence: Float = 0.55f): Set<String> {
        val p = prefs(context)
        val manual = parseNameSet(p.getString(KEY_MANUAL_ENEMIES, "").orEmpty())
        val localSide = p.getString(KEY_LOCAL_SIDE, SIDE_LEFT) ?: SIDE_LEFT
        val enemyVisionRaw = if (localSide == SIDE_LEFT) p.getString(KEY_VISION_RIGHT, "") else p.getString(KEY_VISION_LEFT, "")
        val ai = parseVision(enemyVisionRaw.orEmpty(), minConfidence).map { it.first }
        val manualAllies = parseNameSet(p.getString(KEY_MANUAL_ALLIES, "").orEmpty())
        return (manual + ai.filter { it !in manualAllies }).take(5).toSet()
    }

    fun mergedAllies(context: Context, minConfidence: Float = 0.55f): Set<String> {
        val p = prefs(context)
        val manual = parseNameSet(p.getString(KEY_MANUAL_ALLIES, "").orEmpty())
        val localSide = p.getString(KEY_LOCAL_SIDE, SIDE_LEFT) ?: SIDE_LEFT
        val allyVisionRaw = if (localSide == SIDE_LEFT) p.getString(KEY_VISION_LEFT, "") else p.getString(KEY_VISION_RIGHT, "")
        val ai = parseVision(allyVisionRaw.orEmpty(), minConfidence).map { it.first }
        val manualEnemies = parseNameSet(p.getString(KEY_MANUAL_ENEMIES, "").orEmpty())
        return (manual + ai.filter { it !in manualEnemies }).take(5).toSet()
    }
}
