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
    private val FIELD_REGEX = Regex("^([A-Za-z][A-Za-z \\-_]{0,24}):\\s*(.*)$")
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

    // ---- Relationship score: -10..+10 ----
    fun attitudeLabel(score: Int): String = when {
        score <= -6 -> "hostile"
        score <= -2 -> "wary"
        score <= 1 -> "neutral"
        score <= 5 -> "friendly"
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
                    if (heroObj.has("gold_change")) fieldsList.add("Gold change" to heroObj.optString("gold_change"))
                    if (heroObj.has("items_gained")) {
                        val arr = heroObj.optJSONArray("items_gained")
                        if (arr != null && arr.length() > 0) {
                            fieldsList.add("Item gained" to arr.optString(0))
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

class ScribeApplier(
    private val dao: KbEntryDao,
    private val relationDao: RelationDao? = null
) {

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

    private fun resolveName(name: String, newNpcs: List<String>, allNotes: List<KbEntryEntity>): String? {
        val trimmed = name.trim()
        if (trimmed.equals("Player", ignoreCase = true)) return "Player"

        val newNpcMatch = newNpcs.firstOrNull { it.equals(trimmed, ignoreCase = true) }
        if (newNpcMatch != null) return newNpcMatch

        val pool = allNotes.filter { !it.topic.equals("Scene", ignoreCase = true) }
        val exactMatch = pool.firstOrNull { it.title.equals(trimmed, ignoreCase = true) }
        if (exactMatch != null) return exactMatch.title

        val n = trimmed.lowercase()
        if (n.length >= 4) {
            val hits = pool.filter {
                val t = it.title.lowercase()
                t.contains(n) || (t.length >= 4 && n.contains(t))
            }
            if (hits.size == 1) return hits[0].title
        }
        return null
    }

    private fun short(s: String) = if (s.length > 80) s.take(80) + "…" else s

    /** Applies the blocks and returns a human-readable list of what changed. */
    suspend fun apply(kbId: String, blocks: List<ScribeBlock>): List<String> {
        val changes = ArrayList<String>()
        var newNpcs = 0
        var newQuests = 0
        var newLinks = 0

        val newNpcNamesSoFar = mutableListOf<String>()

        for (b in blocks.take(8)) {
            if (b.kind == "LINK") {
                if (!DndConfig.RELATIONS_ENABLED || relationDao == null) continue
                val fieldsMap = b.fields.toMap()
                val rawFrom = fieldsMap["From"] ?: fieldsMap["from"] ?: ""
                val rawRel = fieldsMap["Relation"] ?: fieldsMap["relation"] ?: ""
                val rawTo = fieldsMap["To"] ?: fieldsMap["to"] ?: ""
                val isSecret = (fieldsMap["Secret"] ?: "").equals("yes", ignoreCase = true)
                val isEnded = (fieldsMap["Ended"] ?: "").equals("yes", ignoreCase = true)

                val rel = rawRel.trim().lowercase().replace(" ", "_")
                if (rel !in DndConfig.ALLOWED_RELATIONS) continue

                val allNotes = dao.getAllForKb(kbId)
                val canonicalFrom = resolveName(rawFrom, newNpcNamesSoFar, allNotes)
                val canonicalTo = resolveName(rawTo, newNpcNamesSoFar, allNotes)

                if (canonicalFrom == null || canonicalTo == null || canonicalFrom.equals(canonicalTo, ignoreCase = true)) {
                    continue
                }

                val allRelations = relationDao.getAllForKb(kbId)
                val isSymmetric = rel in DndConfig.SYMMETRIC_RELATIONS
                val existingRel = allRelations.firstOrNull { r ->
                    if (isSymmetric) {
                        (r.fromName.equals(canonicalFrom, ignoreCase = true) && r.rel.equals(rel, ignoreCase = true) && r.toName.equals(canonicalTo, ignoreCase = true)) ||
                        (r.fromName.equals(canonicalTo, ignoreCase = true) && r.rel.equals(rel, ignoreCase = true) && r.toName.equals(canonicalFrom, ignoreCase = true))
                    } else {
                        r.fromName.equals(canonicalFrom, ignoreCase = true) && r.rel.equals(rel, ignoreCase = true) && r.toName.equals(canonicalTo, ignoreCase = true)
                    }
                }

                if (isEnded) {
                    if (existingRel != null) {
                        relationDao.delete(existingRel.id)
                        changes.add("Ended link: $canonicalFrom ${rel.replace('_', ' ')} $canonicalTo")
                    }
                } else {
                    if (existingRel != null) {
                        relationDao.save(existingRel.copy(secret = isSecret, updatedAt = System.currentTimeMillis()))
                    } else {
                        if (newLinks >= 3) continue
                        newLinks++
                        val newEntity = RelationEntity(
                            id = UUID.randomUUID().toString(),
                            kbId = kbId,
                            fromName = canonicalFrom,
                            rel = rel,
                            toName = canonicalTo,
                            secret = isSecret,
                            note = "",
                            createdAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                        relationDao.save(newEntity)
                        val secretTag = if (isSecret) " (secret)" else ""
                        changes.add("Link: $canonicalFrom ${rel.replace('_', ' ')} $canonicalTo$secretTag")
                    }
                }
                continue
            }

            val allowed = NoteFormat.allowedFor(b.kind) ?: continue
            val fields = b.fields.filter { it.first in allowed }
            if (fields.isEmpty()) continue
            if (b.kind != "SCENE" && b.name.isBlank()) continue

            val all = dao.getAllForKb(kbId)
            val existing = if (b.kind == "SCENE") all.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) } else find(all, b.kind, b.name)
            val isNew = existing == null

            if (b.kind == "NPC") {
                if (!isNew) { /* existing NPC */ } else if (b.name.lowercase() in notNpc) continue
                // A brand new NPC needs at least a role or personality, otherwise it's probably a mistake
                if (isNew && fields.none { it.first == "Role" || it.first == "Personality" }) continue
                if (isNew && newNpcs >= 2) continue
                if (isNew) { newNpcs++; newNpcNamesSoFar.add(b.name.trim()) }

            }
            if (isNew && b.kind == "QUEST") {
                if (newQuests >= 1) continue
                newQuests++
            }

            val topic = existing?.topic ?: when (b.kind) { "NPC" -> "NPCs"; "QUEST" -> "Quests"; else -> "Scene" }
            val title = existing?.title ?: if (b.kind == "SCENE") "Current Scene" else b.name

            val noteData = if (existing != null) KbNotes.getOrUpgradeData(existing) else NoteData(topic, title)
            val beforeRender = noteData.render()
            // Where the player was before this update, so the world map can join the two places.
            val prevLocation = if (b.kind != "SCENE") null else
                (existing ?: all.filter { it.topic.equals("Scene", ignoreCase = true) }.maxByOrNull { it.updatedAt })
                    ?.let { KbNotes.getOrUpgradeData(it).fields["Location"]?.toString() }
            val pieces = ArrayList<String>()

            if (b.kind == "NPC") {
                if (!noteData.fields.containsKey("Status")) noteData.fields["Status"] = "alive"
                if (!noteData.fields.containsKey("Attitude")) noteData.fields["Attitude"] = 0
                noteData.fields["Met"] = "yes"
                if (!noteData.fields.containsKey("Recent") && fields.none { it.first == "Recent" }) {
                    noteData.fields["Recent"] = listOf(if (isNew) "Introduced in campaign" else "Encountered in campaign")
                }
            }

            for ((label, raw) in fields) {
                val value = NoteFormat.cleanValue(raw, if (label == "Recent") 160 else 200) ?: continue
                when {
                    label == "Attitude change" -> {
                        val delta = Regex("[+-]?\\d+").find(value)?.value?.toIntOrNull()?.coerceIn(-3, 3) ?: 0
                        if (delta != 0) {
                            val oldScore = (noteData.fields["Attitude"] as? Int)
                                ?: NoteFormat.attitudeScore(noteData.fields["Attitude"]?.toString())
                            val updatedScore = (oldScore + delta).coerceIn(-10, 10)
                            noteData.fields["Attitude"] = updatedScore
                            val why = Regex("[\\[(](.*?)[\\])]").find(value)?.groupValues?.get(1)?.trim().orEmpty()
                            pieces.add(
                                "Attitude ${NoteFormat.attitudeText(oldScore)} → ${NoteFormat.attitudeText(updatedScore)}" +
                                        if (why.isNotBlank()) " ($why)" else ""
                            )
                        }
                    }
                    label == "Recent" -> {
                        val recentList = (noteData.fields["Recent"] as? List<*>)?.map { it.toString() }?.toMutableList()
                            ?: (noteData.fields["Recent"]?.toString()?.split(" | ")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toMutableList() ?: mutableListOf())

                        if (!recentList.any { it.equals(value, ignoreCase = true) }) {
                            recentList.add(value)
                            while (recentList.size > 5) {
                                val dropped = recentList.removeAt(0)
                                val oldHist = noteData.fields["History"]?.toString().orEmpty()
                                val newHist = (oldHist + " " + dropped).trim()
                                noteData.fields["History"] = if (newHist.length > 400) "…" + newHist.takeLast(400) else newHist
                            }
                            noteData.fields["Recent"] = recentList
                            pieces.add("noted: $value")
                        }
                    }
                    label in NoteFormat.APPEND -> {
                        val list = (noteData.fields[label] as? List<*>)?.map { it.toString() }?.toMutableList()
                            ?: (noteData.fields[label]?.toString()?.split("; ")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toMutableList() ?: mutableListOf())

                        if (!list.any { it.equals(value, ignoreCase = true) }) {
                            list.add(value)
                            noteData.fields[label] = list
                            pieces.add("$label + $value")
                        }
                    }
                    label in NoteFormat.SET_ONCE -> {
                        val curr = noteData.fields[label]?.toString().orEmpty()
                        if (curr.isBlank()) {
                            noteData.fields[label] = value
                            pieces.add("$label set")
                        }
                    }
                    else -> {
                        val nv = if (label == "Status") value.lowercase().take(40) else value
                        val old = noteData.fields[label]?.toString()
                        if (!old.equals(nv, ignoreCase = true)) {
                            noteData.fields[label] = nv
                            pieces.add(if (old.isNullOrBlank()) "$label: $nv" else "$label: $old → $nv")
                        }
                    }
                }
            }

            val afterRender = noteData.render()
            if (!isNew && afterRender == beforeRender) continue

            val savedEntry = KbNotes.saveFromData(
                dao = dao,
                kbId = kbId,
                id = existing?.id,
                noteData = noteData,
                pinned = existing?.pinned ?: (b.kind == "SCENE")
            )

            android.util.Log.d("ScribeData", "Updated note ${savedEntry.title} data JSON: ${savedEntry.data}")

            if (b.kind == "SCENE") {
                try {
                    WorldMap.recordVisit(
                        dao, kbId,
                        rawLocation = noteData.fields["Location"]?.toString(),
                        previousLocation = prevLocation,
                        situation = noteData.fields["Situation"]?.toString()
                    )?.let { changes.add(it) }
                } catch (t: Exception) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    android.util.Log.e("ScribeData", "World map update failed", t)
                }
            }

            changes.add(
                when {
                    b.kind == "SCENE" -> "Scene: " + pieces.joinToString("; ") { short(it) }
                    isNew && b.kind == "NPC" -> "New NPC: $title" + (noteData.fields["Role"]?.toString()?.let { " ($it)" } ?: "")
                    isNew -> "New quest: $title"
                    else -> "$title: " + pieces.joinToString("; ") { short(it) }
                }
            )
        }
        return changes
    }
}
