package com.dmgallery.campfire.nudge

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

object NudgePrefs {
    private const val PREFS_NAME = "nudge_prefs"

    private const val KEY_ENABLED = "enabled"
    private const val KEY_QUIET_START = "quiet_start_min"
    private const val KEY_QUIET_END = "quiet_end_min"
    private const val KEY_DAILY_CAP = "daily_cap"
    private const val KEY_MUTED_TYPES = "muted_types"
    private const val KEY_SNOOZE_PREFIX = "snooze_type_"
    private const val KEY_CAL_KEYWORDS = "calendar_keywords"
    private const val KEY_CAL_IDS = "enabled_calendar_ids"
    private const val KEY_BRIEF_ENABLED = "brief_enabled"
    private const val KEY_BRIEF_BACKEND = "brief_backend"
    private const val KEY_BATTERY_TIP_SHOWN = "battery_tip_shown"
    private const val KEY_DIAG_RUNS = "diag_worker_runs"
    private const val KEY_LAST_BRIEF_AT = "last_brief_at"
    private const val KEY_LAST_BRIEF_STATUS = "last_brief_status"

    const val BACKEND_CPU = "CPU"
    const val BACKEND_GPU = "GPU"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(context: Context): NudgeSettings {
        val p = prefs(context)
        val mutedSet = p.getStringSet(KEY_MUTED_TYPES, emptySet()).orEmpty()
            .mapNotNull { key -> NudgeType.entries.firstOrNull { it.prefKey == key } }
            .toSet()

        val snoozes = mutableMapOf<NudgeType, Long>()
        for (t in NudgeType.entries) {
            val until = p.getLong(KEY_SNOOZE_PREFIX + t.prefKey, 0L)
            if (until > 0L) snoozes[t] = until
        }

        return NudgeSettings(
            enabled = p.getBoolean(KEY_ENABLED, false),
            quietStartMin = p.getInt(KEY_QUIET_START, 22 * 60),
            quietEndMin = p.getInt(KEY_QUIET_END, 8 * 60),
            dailyCap = p.getInt(KEY_DAILY_CAP, 2).coerceIn(1, 10),
            mutedTypes = mutedSet,
            typeSnoozedUntil = snoozes
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun setQuietHours(context: Context, startMin: Int, endMin: Int) {
        prefs(context).edit()
            .putInt(KEY_QUIET_START, startMin.coerceIn(0, 23 * 60 + 59))
            .putInt(KEY_QUIET_END, endMin.coerceIn(0, 23 * 60 + 59))
            .apply()
    }

    fun setDailyCap(context: Context, cap: Int) {
        prefs(context).edit().putInt(KEY_DAILY_CAP, cap.coerceIn(1, 10)).apply()
    }

    fun setTypeMuted(context: Context, type: NudgeType, muted: Boolean) {
        val p = prefs(context)
        val current = p.getStringSet(KEY_MUTED_TYPES, emptySet()).orEmpty().toMutableSet()
        if (muted) current.add(type.prefKey) else current.remove(type.prefKey)
        p.edit().putStringSet(KEY_MUTED_TYPES, current).apply()
    }

    fun snoozeType(context: Context, type: NudgeType, untilMillis: Long) {
        prefs(context).edit().putLong(KEY_SNOOZE_PREFIX + type.prefKey, untilMillis).apply()
    }

    fun getCalendarKeywords(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_CAL_KEYWORDS, null) ?: return EventMatcher.DEFAULT_KEYWORDS
        val parsed = EventMatcher.parseKeywords(raw)
        return parsed.ifEmpty { EventMatcher.DEFAULT_KEYWORDS }
    }

    fun getCalendarKeywordsRaw(context: Context): String {
        return prefs(context).getString(KEY_CAL_KEYWORDS, null)
            ?: EventMatcher.DEFAULT_KEYWORDS.joinToString(", ")
    }

    fun setCalendarKeywordsRaw(context: Context, raw: String) {
        prefs(context).edit().putString(KEY_CAL_KEYWORDS, raw).apply()
    }

    /**
     * Null means all visible calendars are enabled.
     */
    fun getEnabledCalendarIds(context: Context): Set<Long>? {
        val p = prefs(context)
        if (!p.contains(KEY_CAL_IDS)) return null
        return p.getStringSet(KEY_CAL_IDS, emptySet()).orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()
    }

    fun setEnabledCalendarIds(context: Context, ids: Set<Long>?) {
        val ed = prefs(context).edit()
        if (ids == null) {
            ed.remove(KEY_CAL_IDS)
        } else {
            ed.putStringSet(KEY_CAL_IDS, ids.map { it.toString() }.toSet())
        }
        ed.apply()
    }

    fun isBriefEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BRIEF_ENABLED, false)

    fun setBriefEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BRIEF_ENABLED, enabled).apply()
    }

    fun getBriefBackend(context: Context): String =
        prefs(context).getString(KEY_BRIEF_BACKEND, BACKEND_CPU) ?: BACKEND_CPU

    fun setBriefBackend(context: Context, backend: String) {
        prefs(context).edit().putString(KEY_BRIEF_BACKEND, backend).apply()
    }

    fun isBatteryTipShown(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BATTERY_TIP_SHOWN, false)

    fun markBatteryTipShown(context: Context) {
        prefs(context).edit().putBoolean(KEY_BATTERY_TIP_SHOWN, true).apply()
    }

    data class WorkerRunRecord(
        val worker: String,
        val expectedAt: Long,
        val actualAt: Long,
        val note: String
    ) {
        val lagMinutes: Long get() = ((actualAt - expectedAt) / 60_000L).coerceAtLeast(0L)
    }

    fun recordWorkerRun(
        context: Context,
        worker: String,
        expectedAt: Long,
        actualAt: Long,
        note: String = ""
    ) {
        val p = prefs(context)
        val arr = try {
            JSONArray(p.getString(KEY_DIAG_RUNS, "[]") ?: "[]")
        } catch (_: Throwable) {
            JSONArray()
        }
        val list = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { list.add(it) }
        }
        list.add(
            JSONObject().apply {
                put("worker", worker)
                put("expectedAt", expectedAt)
                put("actualAt", actualAt)
                put("note", note)
            }
        )
        val trimmed = list.takeLast(15)
        val out = JSONArray()
        trimmed.forEach { out.put(it) }
        p.edit().putString(KEY_DIAG_RUNS, out.toString()).apply()
    }

    fun getWorkerRuns(context: Context): List<WorkerRunRecord> {
        val raw = prefs(context).getString(KEY_DIAG_RUNS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                WorkerRunRecord(
                    worker = o.optString("worker"),
                    expectedAt = o.optLong("expectedAt"),
                    actualAt = o.optLong("actualAt"),
                    note = o.optString("note")
                )
            }.reversed()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun recordBriefStatus(context: Context, atMillis: Long, status: String) {
        prefs(context).edit()
            .putLong(KEY_LAST_BRIEF_AT, atMillis)
            .putString(KEY_LAST_BRIEF_STATUS, status)
            .apply()
    }

    fun getLastBriefStatus(context: Context): Pair<Long, String> {
        val p = prefs(context)
        return p.getLong(KEY_LAST_BRIEF_AT, 0L) to (p.getString(KEY_LAST_BRIEF_STATUS, "Never run") ?: "Never run")
    }
}
