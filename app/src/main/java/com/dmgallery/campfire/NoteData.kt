package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class NoteData(
    val kind: String,
    val title: String,
    val fields: LinkedHashMap<String, Any> = LinkedHashMap()
) {
    fun toJson(): String {
        val root = JSONObject()
        root.put("kind", kind)
        root.put("title", title)
        val fieldsObj = JSONObject()
        for ((k, v) in fields) {
            when (v) {
                is List<*> -> {
                    val arr = JSONArray()
                    for (item in v) {
                        if (item != null) arr.put(item.toString())
                    }
                    fieldsObj.put(k, arr)
                }
                is Int -> fieldsObj.put(k, v)
                is Number -> fieldsObj.put(k, v.toInt())
                else -> fieldsObj.put(k, v.toString())
            }
        }
        root.put("fields", fieldsObj)
        return root.toString()
    }

    fun render(): String {
        val textMap = LinkedHashMap<String, String>()
        for ((k, v) in fields) {
            val formatted = when {
                k.equals("Attitude", ignoreCase = true) && v is Int -> {
                    NoteFormat.attitudeText(v)
                }
                k.equals("Recent", ignoreCase = true) && v is List<*> -> {
                    v.filterNotNull().joinToString(" | ")
                }
                v is List<*> -> {
                    v.filterNotNull().joinToString("; ")
                }
                else -> v.toString()
            }
            if (formatted.isNotBlank()) {
                textMap[k] = formatted
            }
        }
        return NoteFormat.render(textMap)
    }

    companion object {
        fun fromJson(jsonStr: String, defaultKind: String = "", defaultTitle: String = ""): NoteData? {
            if (jsonStr.isBlank()) return null
            return try {
                val root = JSONObject(jsonStr)
                val kind = root.optString("kind", defaultKind)
                val title = root.optString("title", defaultTitle)
                val fieldsObj = root.optJSONObject("fields") ?: JSONObject()
                val fields = LinkedHashMap<String, Any>()
                val keys = fieldsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val value = fieldsObj.get(k)
                    when {
                        k.equals("Attitude", ignoreCase = true) -> {
                            val num = when (value) {
                                is Number -> value.toInt()
                                is String -> NoteFormat.attitudeScore(value)
                                else -> 0
                            }
                            fields[k] = num.coerceIn(-10, 10)
                        }
                        value is JSONArray -> {
                            val list = mutableListOf<String>()
                            for (i in 0 until value.length()) {
                                list.add(value.getString(i))
                            }
                            fields[k] = list
                        }
                        value is Int -> fields[k] = value
                        else -> fields[k] = value.toString()
                    }
                }
                NoteData(kind, title, fields)
            } catch (_: Exception) {
                null
            }
        }

        fun fromContent(kind: String, title: String, content: String): NoteData {
            val parsedMap = NoteFormat.parseContent(content)
            val fields = LinkedHashMap<String, Any>()
            for ((k, v) in parsedMap) {
                when {
                    k.equals("Attitude", ignoreCase = true) -> {
                        fields[k] = NoteFormat.attitudeScore(v).coerceIn(-10, 10)
                    }
                    k.equals("Recent", ignoreCase = true) -> {
                        val list = v.split(" | ").map { it.trim() }.filter { it.isNotEmpty() }
                        fields[k] = list
                    }
                    k in NoteFormat.APPEND -> {
                        val list = v.split("; ").map { it.trim() }.filter { it.isNotEmpty() }
                        fields[k] = list
                    }
                    else -> {
                        fields[k] = v
                    }
                }
            }
            return NoteData(kind, title, fields)
        }
    }
}

object KbNotes {

    suspend fun saveFromData(
        dao: KbEntryDao,
        kbId: String,
        id: String?,
        noteData: NoteData,
        pinned: Boolean = false,
        topic: String? = null
    ): KbEntryEntity {
        val now = System.currentTimeMillis()
        val renderedContent = noteData.render()
        val json = noteData.toJson()

        val existing = id?.let { dao.getById(it, kbId) }
        val targetTopic = topic?.trim()?.ifBlank { null } ?: noteData.kind.trim().ifBlank { "General" }
        val entry = KbEntryEntity(
            id = existing?.id ?: id ?: UUID.randomUUID().toString(),
            kbId = kbId,
            topic = targetTopic,
            title = noteData.title.trim(),
            content = renderedContent,
            pinned = pinned,
            data = json,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        dao.save(entry)
        return entry
    }

    suspend fun saveFromText(
        dao: KbEntryDao,
        kbId: String,
        id: String?,
        kind: String,
        title: String,
        content: String,
        pinned: Boolean = false,
        topic: String? = null,
        extraData: Map<String, String> = emptyMap()
    ): KbEntryEntity {
        val existing = id?.let { dao.getById(it, kbId) }
        val targetTopic = topic?.trim()?.ifBlank { null } ?: kind.trim().ifBlank { "General" }

        // Preserve Markdown formatting verbatim so headings (#) and bullet lists (- / *)
        // are never flattened into a single-line "Notes: ..." string by NoteFormat.
        if (KbUtils.isMarkdown(content)) {
            val now = System.currentTimeMillis()
            val mergedData = runCatching {
                val obj = if (!existing?.data.isNullOrBlank()) JSONObject(existing!!.data) else JSONObject()
                obj.put("kind", targetTopic)
                obj.put("title", title.trim())
                for ((k, v) in extraData) {
                    if (v.isNotBlank()) obj.put(k, v)
                }
                obj.toString()
            }.getOrDefault(existing?.data.orEmpty())

            val entry = KbEntryEntity(
                id = existing?.id ?: id ?: UUID.randomUUID().toString(),
                kbId = kbId,
                topic = targetTopic,
                title = title.trim(),
                content = content.trim(),
                pinned = pinned,
                data = mergedData,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            dao.save(entry)
            return entry
        }

        val noteData = NoteData.fromContent(kind, title, content)
        val saved = saveFromData(dao, kbId, id, noteData, pinned, topic)
        if (extraData.isNotEmpty() || !existing?.data.isNullOrBlank()) {
            val mergedData = runCatching {
                val obj = if (saved.data.isNotBlank()) JSONObject(saved.data) else JSONObject()
                if (!existing?.data.isNullOrBlank()) {
                    val prev = JSONObject(existing!!.data)
                    for (k in listOf("chatId", "imagePath", "pdfPath", "projectId", "estimateId")) {
                        if (prev.has(k) && !obj.has(k)) obj.put(k, prev.optString(k))
                    }
                }
                for ((k, v) in extraData) {
                    if (v.isNotBlank()) obj.put(k, v)
                }
                obj.toString()
            }.getOrDefault(saved.data)
            if (mergedData != saved.data) {
                val updated = saved.copy(data = mergedData)
                dao.save(updated)
                return updated
            }
        }
        return saved
    }

    fun getTitleSource(entry: KbEntryEntity): String {
        if (entry.data.isBlank()) return "auto"
        return runCatching {
            JSONObject(entry.data).optString("titleSource", "auto").ifBlank { "auto" }
        }.getOrDefault("auto")
    }

    suspend fun renameEntry(
        dao: KbEntryDao,
        relationDao: RelationDao? = null,
        kbId: String,
        entry: KbEntryEntity,
        newTitle: String,
        newTopic: String? = null,
        titleSource: String = "user"
    ): KbEntryEntity {
        val cleanTitle = newTitle.trim().ifBlank { entry.title }
        val cleanTopic = newTopic?.trim()?.ifBlank { null } ?: entry.topic
        val now = System.currentTimeMillis()
        val updatedData = runCatching {
            val obj = if (entry.data.isNotBlank()) JSONObject(entry.data) else JSONObject()
            obj.put("title", cleanTitle)
            obj.put("kind", cleanTopic)
            obj.put("titleSource", titleSource)
            obj.toString()
        }.getOrDefault(entry.data)

        val updated = entry.copy(
            title = cleanTitle,
            topic = cleanTopic,
            data = updatedData,
            updatedAt = now
        )
        dao.save(updated)

        if (relationDao != null && !entry.title.equals(cleanTitle, ignoreCase = true)) {
            val touching = relationDao.getTouching(kbId, listOf(entry.title.lowercase()), 50)
            for (rel in touching) {
                val updatedRel = rel.copy(
                    fromName = if (rel.fromName.equals(entry.title, ignoreCase = true)) cleanTitle else rel.fromName,
                    toName = if (rel.toName.equals(entry.title, ignoreCase = true)) cleanTitle else rel.toName,
                    updatedAt = now
                )
                relationDao.save(updatedRel)
            }
        }
        return updated
    }

    fun getOrUpgradeData(entry: KbEntryEntity): NoteData {
        if (entry.data.isNotBlank()) {
            val parsed = NoteData.fromJson(entry.data, entry.topic, entry.title)
            if (parsed != null) return parsed
        }
        return NoteData.fromContent(entry.topic, entry.title, entry.content)
    }
}
