package com.dmgallery.campfire.research

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** File-based persistence for research ledgers: <root>/research/<chatId>/<runId>.json (no Room migration). */
class ResearchStore(private val root: File, private val maxRunsPerChat: Int = 20) {

    private fun chatDir(chatId: String) = File(File(root, "research"), chatId.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    @Synchronized
    fun save(chatId: String, ledger: ResearchLedger) {
        val dir = chatDir(chatId).also { it.mkdirs() }
        val target = File(dir, "${ledger.runId}.json")
        val tmp = File(dir, "${ledger.runId}.json.tmp")
        tmp.writeText(toJson(ledger).toString())
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        dir.listFiles { f -> f.extension == "json" }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(maxRunsPerChat)
            ?.forEach { it.delete() }
    }

    @Synchronized
    fun loadLatest(chatId: String): ResearchLedger? {
        val f = chatDir(chatId).listFiles { x -> x.extension == "json" }?.maxByOrNull { it.lastModified() } ?: return null
        return try { fromJson(JSONObject(f.readText())) } catch (_: Throwable) { null }
    }

    companion object {
        fun toJson(l: ResearchLedger): JSONObject = JSONObject().apply {
            put("runId", l.runId)
            put("question", l.question)
            put("createdAt", l.createdAt)
            put("plan", JSONArray().also { arr ->
                l.plan.forEach { sq ->
                    arr.put(JSONObject().put("id", sq.id).put("q", sq.text).put("queries", JSONArray(sq.queries)))
                }
            })
            put("sources", JSONArray().also { arr ->
                l.sources.forEach { s ->
                    arr.put(
                        JSONObject().put("id", s.id).put("title", s.title).put("url", s.url)
                            .put("domain", s.domain).put("authority", s.authority).put("sq", s.subQuestionId)
                    )
                }
            })
            put("notes", JSONArray().also { arr ->
                l.notes.forEach { n ->
                    arr.put(JSONObject().put("sourceId", n.sourceId).put("sq", n.subQuestionId).put("facts", JSONArray(n.facts)))
                }
            })
            put("uncovered", JSONArray(l.uncovered))
        }

        private fun strings(arr: JSONArray?): List<String> =
            if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it, "") }

        fun fromJson(o: JSONObject): ResearchLedger {
            val plan = o.optJSONArray("plan")?.let { a ->
                (0 until a.length()).map { i ->
                    val x = a.getJSONObject(i)
                    SubQuestion(x.getInt("id"), x.getString("q"), strings(x.optJSONArray("queries")))
                }
            }.orEmpty()
            val sources = o.optJSONArray("sources")?.let { a ->
                (0 until a.length()).map { i ->
                    val x = a.getJSONObject(i)
                    ResearchSource(
                        x.getInt("id"), x.optString("title"), x.optString("url"),
                        x.optString("domain"), x.optInt("authority"), x.optInt("sq")
                    )
                }
            }.orEmpty()
            val notes = o.optJSONArray("notes")?.let { a ->
                (0 until a.length()).map { i ->
                    val x = a.getJSONObject(i)
                    EvidenceNote(x.getInt("sourceId"), x.optInt("sq"), strings(x.optJSONArray("facts")))
                }
            }.orEmpty()
            return ResearchLedger(
                runId = o.getString("runId"),
                question = o.optString("question"),
                createdAt = o.optLong("createdAt"),
                plan = plan,
                sources = sources,
                notes = notes,
                uncovered = strings(o.optJSONArray("uncovered"))
            )
        }
    }
}
