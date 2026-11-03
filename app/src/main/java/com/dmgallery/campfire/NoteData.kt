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
        topic: String? = null
    ): KbEntryEntity {
        val noteData = NoteData.fromContent(kind, title, content)
        return saveFromData(dao, kbId, id, noteData, pinned, topic)
    }

    fun getOrUpgradeData(entry: KbEntryEntity): NoteData {
        if (entry.data.isNotBlank()) {
            val parsed = NoteData.fromJson(entry.data, entry.topic, entry.title)
            if (parsed != null) return parsed
        }
        return NoteData.fromContent(entry.topic, entry.title, entry.content)
    }
}
