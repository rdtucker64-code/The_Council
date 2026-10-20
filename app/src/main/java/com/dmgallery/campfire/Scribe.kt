package com.dmgallery.campfire


import java.util.UUID

data class ScribeBlock(val kind: String, val name: String, val fields: List<Pair<String, String>>)

object NoteFormat {
    private val KNOWN = listOf(
        "Role", "Status", "Attitude", "Attitude change", "Personality", "Motivation", "Knows", "Stats",
        "DM only", "Recent", "History", "Location", "Present", "Time", "Situation", "Goal", "Found", "Next", "Notes"
    )
    private val ORDER = listOf(
        "Role", "Status", "Attitude", "Personality", "Motivation", "Knows", "Stats", "DM only",
        "Recent", "History", "Location", "Present", "Time", "Situation", "Goal", "Found", "Next"
    )
    private val ALLOWED = mapOf(
        "NPC" to setOf("Role", "Status", "Personality", "Motivation", "Knows", "Stats", "DM only", "Recent", "Attitude change"),
        "SCENE" to setOf("Location", "Present", "Time", "Situation"),
        "QUEST" to setOf("Status", "Goal", "Found", "Next")
    )
    val APPEND = setOf("Knows", "DM only", "Found")
    val SET_ONCE = setOf("Stats", "Personality")
    private val EMPTY = setOf("none", "n/a", "na", "unchanged", "no change", "-", "nothing", "null", "unknown")

    fun allowedFor(kind: String): Set<String>? = ALLOWED[kind]

    fun canonKey(label: String): String {
        val l = label.trim().replace(Regex("\\s+"), " ")
        return when (l.lowercase()) {
            "dm only", "dm-only", "dm_only", "secret", "secrets", "dm secret" -> "DM only"
            "motive", "motives" -> "Motivation"
            "occupation" -> "Role"
            else -> KNOWN.firstOrNull { it.equals(l, ignoreCase = true) } ?: l
        }
    }

    // ---- Relationship score: -10..+10 ----
    fun attitudeLabel(score: Int): String = when {
        score <= -6 -> "hostile"
        score <= -2 -> "wary"
        score <= 1 -> "neutral"
        score <= 5 -> "friendly"
        else -> "devoted"
    }

    fun attitudeScore(text: String?): Int =
        Regex("\\(([+-]?\\d+)\\)").find(text ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun attitudeText(score: Int): String {
        val s = score.coerceIn(-10, 10)
        return "${attitudeLabel(s)} (${if (s > 0) "+$s" else "$s"})"
    }

    // ---- Reading and writing a note's labeled lines ----
    fun parseContent(content: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        val field = Regex("^([A-Za-z][A-Za-z \\-_]{0,24}):\\s*(.*)$")
        val loose = StringBuilder()
        for (line in content.lines()) {
            val t = line.trim()
            if (t.isEmpty()) continue
            val m = field.find(t)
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

    // Notes list preview: hides "DM only" lines unless spoilers are on
    fun preview(content: String, showSpoilers: Boolean): String =
        content.lines()
            .filter { showSpoilers || !it.trimStart().startsWith("DM only", ignoreCase = true) }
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
        val text = raw.replace("```", "").trim()
        if (text.isBlank() || text.trim('.', ' ', '\n').equals("NONE", ignoreCase = true)) return emptyList()
        val header = Regex("^(SCENE|NPC|QUEST)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)
        val field = Regex("^([A-Za-z][A-Za-z \\-_]{0,24}):\\s*(.*)$")
        val blocks = ArrayList<ScribeBlock>()
        var kind: String? = null
        var name = ""
        var fields = ArrayList<Pair<String, String>>()

        for (rawLine in text.lines()) {
            val line = rawLine.trim().trimStart('-', '*', '•', ' ').replace("**", "")
            if (line.isEmpty()) continue
            val h = header.find(line)
            if (h != null) {
                val k = kind
                if (k != null) blocks.add(ScribeBlock(k, name, fields))
                kind = h.groupValues[1].uppercase()
                name = h.groupValues[2].replace("**", "").trim().trim('"', '\'', '*', '[', ']').take(40).trim()
                fields = ArrayList()
                continue
            }
            val f = field.find(line)
            if (f != null && kind != null) {
                fields.add(canonKey(f.groupValues[1]) to f.groupValues[2])
            }
        }
        val k = kind
        if (k != null) blocks.add(ScribeBlock(k, name, fields))
        return blocks
    }
}

class ScribeApplier(private val dao: KbEntryDao) {

    private val notNpc = setOf("player", "you", "the player", "dm", "narrator", "unknown", "none", "n/a")

    private fun find(all: List<KbEntryEntity>, kind: String, name: String): KbEntryEntity? {
        val pool = all.filter {
            val t = it.topic.lowercase()
            !t.startsWith("dm only") && t != "scene" &&
                    (if (kind == "QUEST") t.contains("quest") else !t.contains("quest"))
        }
        pool.firstOrNull { it.title.equals(name, ignoreCase = true) }?.let { return it }
        val n = name.lowercase()
        if (n.length < 4) return null
        val hits = pool.filter {
            val t = it.title.lowercase()
            t.contains(n) || (t.length >= 4 && n.contains(t))
        }
        return if (hits.size == 1) hits[0] else null
    }

    private fun short(s: String) = if (s.length > 80) s.take(80) + "…" else s

    /** Applies the blocks and returns a human-readable list of what changed. */
    suspend fun apply(kbId: String, blocks: List<ScribeBlock>): List<String> {
        val changes = ArrayList<String>()
        var newNpcs = 0
        var newQuests = 0

        for (b in blocks.take(6)) {
            val allowed = NoteFormat.allowedFor(b.kind) ?: continue
            val fields = b.fields.filter { it.first in allowed }
            if (fields.isEmpty()) continue
            if (b.kind != "SCENE" && b.name.isBlank()) continue

            val all = dao.getAllForKb(kbId)
            val existing = if (b.kind == "SCENE") all.firstOrNull { it.topic == "Scene" } else find(all, b.kind, b.name)
            val isNew = existing == null

            if (isNew && b.kind == "NPC") {
                if (b.name.lowercase() in notNpc) continue
                // A brand new NPC needs at least a role or personality, otherwise it's probably a mistake
                if (fields.none { it.first == "Role" || it.first == "Personality" }) continue
                if (newNpcs >= 2) continue
                newNpcs++
            }
            if (isNew && b.kind == "QUEST") {
                if (newQuests >= 1) continue
                newQuests++
            }

            val topic = existing?.topic ?: when (b.kind) { "NPC" -> "NPCs"; "QUEST" -> "Quests"; else -> "Scene" }
            val title = existing?.title ?: if (b.kind == "SCENE") "Current Scene" else b.name
            val map = NoteFormat.parseContent(existing?.content ?: "")
            val before = NoteFormat.render(map)
            val pieces = ArrayList<String>()

            if (isNew && b.kind == "NPC") {
                map["Status"] = "alive"
                map["Attitude"] = NoteFormat.attitudeText(0)
            }

            for ((label, raw) in fields) {
                val value = NoteFormat.cleanValue(raw, if (label == "Recent") 160 else 200) ?: continue
                when {
                    label == "Attitude change" -> {
                        val delta = Regex("[+-]?\\d+").find(value)?.value?.toIntOrNull()?.coerceIn(-3, 3) ?: 0
                        if (delta != 0) {
                            val old = NoteFormat.attitudeScore(map["Attitude"])
                            val updated = (old + delta).coerceIn(-10, 10)
                            map["Attitude"] = NoteFormat.attitudeText(updated)
                            val why = Regex("[\\[(](.*?)[\\])]").find(value)?.groupValues?.get(1)?.trim().orEmpty()
                            pieces.add(
                                "Attitude ${NoteFormat.attitudeText(old)} → ${NoteFormat.attitudeText(updated)}" +
                                        if (why.isNotBlank()) " ($why)" else ""
                            )
                        }
                    }
                    label == "Recent" -> {
                        if (NoteFormat.addRecent(map, value)) pieces.add("noted: $value")
                    }
                    label in NoteFormat.APPEND -> {
                        if (NoteFormat.appendTo(map, label, value)) pieces.add("$label + $value")
                    }
                    label in NoteFormat.SET_ONCE -> {
                        if (map[label].isNullOrBlank()) {
                            map[label] = value
                            pieces.add("$label set")
                        }
                    }
                    else -> {
                        val nv = if (label == "Status") value.lowercase().take(40) else value
                        val old = map[label]
                        if (!old.equals(nv, ignoreCase = true)) {
                            map[label] = nv
                            pieces.add(if (old.isNullOrBlank()) "$label: $nv" else "$label: $old → $nv")
                        }
                    }
                }
            }

            val after = NoteFormat.render(map)
            if (!isNew && after == before) continue

            val now = System.currentTimeMillis()
            dao.save(
                KbEntryEntity(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    kbId = kbId,
                    topic = topic,
                    title = title,
                    content = after,
                    pinned = existing?.pinned ?: (b.kind == "SCENE"),
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
            )

            changes.add(
                when {
                    b.kind == "SCENE" -> "Scene: " + pieces.joinToString("; ") { short(it) }
                    isNew && b.kind == "NPC" -> "New NPC: $title" + (map["Role"]?.let { " ($it)" } ?: "")
                    isNew -> "New quest: $title"
                    else -> "$title: " + pieces.joinToString("; ") { short(it) }
                }
            )
        }
        return changes
    }
}