package com.dmgallery.campfire

import java.util.UUID

data class ScribeBlock(
    val kind: String,
    val name: String,
    val fields: List<Pair<String, String>>,
    val id: String = ""
)

object NoteFormat {
    private val ATTITUDE_SCORE_REGEX = Regex("\\(([+-]?\\d+)\\)")
    private val FIELD_REGEX = Regex("^([A-Za-z][A-Za-z0-9 \\-_]{0,24}):\\s*(.*)$")
    private val MARKDOWN_CODE_REGEX = Regex("```(?:json)?")

    private val KNOWN = listOf(
        "Role", "Status", "Attitude", "Attitude change", "Personality", "Voice", "Motivation", "Knows", "Stats",
        "DM only", "Points of interest", "Recent", "History", "Location", "Present", "Time", "Situation",
        "Goal", "Steps", "Routes", "Reward", "Deadline", "Giver", "Target place", "Found", "Next", "Notes",
        "From", "Relation", "To", "Secret", "Ended"
    )
    private val ORDER = listOf(
        "Role", "Status", "Attitude", "Personality", "Voice", "Motivation", "Knows", "Stats", "DM only", "Points of interest",
        "Recent", "History", "Location", "Present", "Time", "Situation",
        "Goal", "Giver", "Target place", "Steps", "Routes", "Reward", "Deadline", "Found", "Next"
    )
    private val ALLOWED = mapOf(
        "NPC" to setOf("Role", "Status", "Personality", "Voice", "Motivation", "Knows", "Stats", "DM only", "Recent", "Attitude change"),
        "SCENE" to setOf("Location", "Present", "Time", "Situation"),
        "QUEST" to setOf("Status", "Goal", "Found", "Next"),
        "PROPOSE" to setOf("Type", "type", "Summary", "summary", "Role", "Personality", "Voice", "Motivation", "Stats", "Description", "Goal"),
        "LINK" to setOf("From", "Relation", "To", "Secret", "Ended")
    )
    val APPEND = setOf("Knows", "DM only", "Found")
    val SET_ONCE = setOf("Stats", "Personality", "Voice")
    private val EMPTY = setOf("none", "n/a", "na", "unchanged", "no change", "-", "nothing", "null", "unknown")

    fun allowedFor(kind: String): Set<String>? = ALLOWED[kind]

    fun canonKey(label: String): String {
        val l = label.trim().replace(Regex("\\s+"), " ")
        return when (l.lowercase()) {
            "dm only", "dm-only", "dm_only", "secret", "secrets", "dm secret" -> "DM only"
            "motive", "motives" -> "Motivation"
            "occupation" -> "Role"
            "from" -> "From"
            "relation", "rel" -> "Relation"
            "to" -> "To"
            "ended" -> "Ended"
            else -> KNOWN.firstOrNull { it.equals(l, ignoreCase = true) } ?: l
        }
    }

    // ---- Relationship score (supports both -3..+3 One-Shot scale and -10..+10 scale) ----
    fun attitudeLabel(score: Int): String = when {
        score <= -2 -> "hostile"
        score == -1 -> "wary"
        score == 0 -> "neutral"
        score <= 2 -> "friendly"
        else -> "devoted"
    }

    fun attitudeScore(text: String?): Int =
        ATTITUDE_SCORE_REGEX.find(text ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun attitudeText(score: Int): String {
        val s = score.coerceIn(-10, 10)
        return "${attitudeLabel(s)} (${if (s > 0) "+$s" else "$s"})"
    }

    // ---- Reading and writing a note's labeled lines ----
    fun parseContent(content: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        val loose = StringBuilder()
        for (line in content.lines()) {
            val t = line.trim()
            if (t.isEmpty()) continue
            val m = FIELD_REGEX.find(t)
            if (m != null) {
                val k = canonKey(m.groupValues[1])
                val v = m.groupValues[2].trim()
                map[k] = if (map.containsKey(k)) "${map[k]}; $v" else v
            } else {
                if (loose.isNotEmpty()) loose.append(' ')
                loose.append(t)
            }
        }
        // Hand-written text that has no labels is kept under Notes
        if (loose.isNotEmpty()) {
            map["Notes"] = (if (map.containsKey("Notes")) "${map["Notes"]} " else "") + loose.toString()
        }
        return map
    }

    fun render(map: Map<String, String>): String {
        val sb = StringBuilder()
        val done = HashSet<String>()
        fun line(k: String) {
            val v = map[k]
            if (!v.isNullOrBlank() && done.add(k)) sb.append(k).append(": ").append(v).append('\n')
        }
        ORDER.forEach { line(it) }
        map.keys.filter { it != "Notes" }.forEach { line(it) }
        line("Notes")
        return sb.toString().trim()
    }

    // Notes list preview: hides "DM only" and "Points of interest" lines unless spoilers are on
    fun preview(content: String, showSpoilers: Boolean): String =
        content.lines()
            .filter {
                val trimmed = it.trimStart()
                showSpoilers || (
                    !trimmed.startsWith("DM only", ignoreCase = true) &&
                    !trimmed.startsWith("Points of interest", ignoreCase = true)
                )
            }
            .joinToString("\n")

    fun cleanValue(raw: String, max: Int = 200): String? {
        val v = raw.replace("**", "").replace("|", "/").trim().trim('"').trim()
        if (v.isEmpty() || v.lowercase().trim('.', ' ') in EMPTY) return null
        return if (v.length > max) v.take(max).trimEnd() + "…" else v
    }

    // Keeps the last 5 events; older ones fold into a short History line
    fun addRecent(map: MutableMap<String, String>, event: String): Boolean {
        val items = (map["Recent"] ?: "").split(" | ").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        if (items.any { it.equals(event, ignoreCase = true) }) return false
        items.add(event)
        while (items.size > 5) {
            val dropped = items.removeAt(0)
            val h = ((map["History"] ?: "") + " " + dropped).trim()
            map["History"] = if (h.length > 400) "…" + h.takeLast(400) else h
        }
        map["Recent"] = items.joinToString(" | ")
        return true
    }

    fun appendTo(map: MutableMap<String, String>, key: String, value: String): Boolean {
        val old = map[key].orEmpty()
        if (old.contains(value, ignoreCase = true)) return false
        val merged = if (old.isBlank()) value else "$old; $value"
        map[key] = if (merged.length > 500) merged.takeLast(500) else merged
        return true
    }

    // ---- Turning the scribe's text output into blocks ----
    fun parsePatch(raw: String): List<ScribeBlock> {
        val sanitized = raw.replace(MARKDOWN_CODE_REGEX, "").replace("```", "").trim()
        if (sanitized.isBlank()) return emptyList()

        val blocks = mutableListOf<ScribeBlock>()

        // Check if raw is a compact JSON object { "scene": ..., "hero": ..., "notes": [...] }
        val isObject = sanitized.startsWith("{") || (sanitized.contains("{") && (!sanitized.contains("[") || sanitized.indexOf("{") < sanitized.indexOf("[")))
        if (isObject) {
            val root = try {
                val startIdx = sanitized.indexOf('{')
                val endIdx = sanitized.lastIndexOf('}')
                if (startIdx >= 0 && endIdx > startIdx) {
                    org.json.JSONObject(sanitized.substring(startIdx, endIdx + 1))
                } else null
            } catch (e: Exception) {
                null
            }
            if (root != null) {
                val sceneObj = root.optJSONObject("scene")
                if (sceneObj != null) {
                    val fieldsList = mutableListOf<Pair<String, String>>()
                    if (sceneObj.has("location")) fieldsList.add("Location" to sceneObj.optString("location"))
                    if (sceneObj.has("present")) fieldsList.add("Present" to sceneObj.optString("present"))
                    if (sceneObj.has("time")) fieldsList.add("Time" to sceneObj.optString("time"))
                    if (sceneObj.has("situation")) fieldsList.add("Situation" to sceneObj.optString("situation"))
                    blocks.add(ScribeBlock("SCENE", "Current Scene", fieldsList))
                }
                val heroObj = root.optJSONObject("hero")
                if (heroObj != null) {
                    val fieldsList = mutableListOf<Pair<String, String>>()
                    if (heroObj.has("hp_change")) fieldsList.add("HP change" to heroObj.optString("hp_change"))
                    if (heroObj.has("currency_change")) {
                        fieldsList.add("Currency change" to heroObj.optString("currency_change"))
                    } else if (heroObj.has("gold_change")) {
                        fieldsList.add("Currency change" to heroObj.optString("gold_change"))
                    }
                    if (heroObj.has("items_gained")) {
                        val arr = heroObj.optJSONArray("items_gained")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optString(i).trim()
                                if (item.isNotBlank()) fieldsList.add("Item gained" to item)
                            }
                        }
                    }
                    blocks.add(ScribeBlock("PLAYER", "Hero", fieldsList))
                }
                val notesArr = root.optJSONArray("notes")
                if (notesArr != null) {
                    for (i in 0 until notesArr.length()) {
                        val obj = notesArr.optJSONObject(i) ?: continue
                        val kind = obj.optString("kind", "").uppercase()
                        val id = obj.optString("id", "").trim()
                        val name = obj.optString("name", "")
                        val fieldsList = mutableListOf<Pair<String, String>>()
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (k == "kind" || k == "id" || k == "name") continue
                            fieldsList.add(canonKey(k) to obj.optString(k, ""))
                        }
                        if (kind.isNotBlank()) {
                            blocks.add(ScribeBlock(kind, name, fieldsList, id))
                        }
                    }
                }
                return blocks
            }
        }

        val cleanRaw = if (sanitized.contains("[")) "[" + sanitized.substringAfter("[").substringBeforeLast("]") + "]" else sanitized.trim()
        if (cleanRaw.isBlank() || cleanRaw == "[]" || !cleanRaw.startsWith("[")) return emptyList()

        val array = try {
            org.json.JSONArray(cleanRaw)
        } catch (e: Exception) {
            android.util.Log.e("Scribe", "Failed to parse JSON array: $cleanRaw", e)
            return emptyList()
        }

        for (i in 0 until array.length()) {
            try {
                val obj = array.optJSONObject(i) ?: continue
                val kind = obj.optString("kind", "").uppercase()
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "")
                val fieldsObj = obj.optJSONObject("fields")

                val fieldsList = mutableListOf<Pair<String, String>>()
                if (fieldsObj != null) {
                    val keys = fieldsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val valStr = fieldsObj.optString(key, "")
                        fieldsList.add(canonKey(key) to valStr)
                    }
                }
                if (kind.isNotBlank()) {
                    blocks.add(ScribeBlock(kind, name, fieldsList, id))
                }
            } catch (e: Exception) {
                android.util.Log.e("Scribe", "Failed to parse block at index $i", e)
            }
        }
        return blocks
    }
}
