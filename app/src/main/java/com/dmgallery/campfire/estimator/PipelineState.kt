package com.dmgallery.campfire.estimator

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PipelineStateSnapshot(
    val projectId: String,
    val estimateId: String,
    val projectName: String = "",
    val brief: String,
    val spec: JobSpec,
    val answerEffects: AnswerEffects,
    val completedItemKeys: Set<String> = emptySet(),
    val completedTrades: Set<String> = emptySet(),
    val lines: List<CalcLine> = emptyList()
)

object PipelineState {

    fun answerEffectsToJson(ae: AnswerEffects): JSONObject {
        val o = JSONObject()
        val takeoffObj = JSONObject()
        ae.takeoff.forEach { (k, v) -> takeoffObj.put(k, v) }
        o.put("takeoff", takeoffObj)

        val flagsObj = JSONObject()
        ae.flags.forEach { (k, v) -> flagsObj.put(k, v) }
        o.put("flags", flagsObj)

        val forceArr = JSONArray()
        ae.forcePhases.forEach { forceArr.put(it) }
        o.put("forcePhases", forceArr)

        val excludeArr = JSONArray()
        ae.excludePhases.forEach { excludeArr.put(it) }
        o.put("excludePhases", excludeArr)

        val rawObj = JSONObject()
        ae.raw.forEach { (k, v) -> rawObj.put(k, v) }
        o.put("raw", rawObj)

        val notesArr = JSONArray()
        ae.notes.forEach { notesArr.put(it) }
        o.put("notes", notesArr)

        return o
    }

    fun answerEffectsFromJson(o: JSONObject): AnswerEffects {
        val takeoff = mutableMapOf<String, Double>()
        val takeoffObj = o.optJSONObject("takeoff")
        takeoffObj?.keys()?.forEach { k -> takeoff[k] = takeoffObj.optDouble(k) }

        val flags = mutableMapOf<String, Boolean>()
        val flagsObj = o.optJSONObject("flags")
        flagsObj?.keys()?.forEach { k -> flags[k] = flagsObj.optBoolean(k) }

        val forcePhases = mutableSetOf<String>()
        val forceArr = o.optJSONArray("forcePhases")
        if (forceArr != null) {
            for (i in 0 until forceArr.length()) forcePhases += forceArr.optString(i)
        }

        val excludePhases = mutableSetOf<String>()
        val excludeArr = o.optJSONArray("excludePhases")
        if (excludeArr != null) {
            for (i in 0 until excludeArr.length()) excludePhases += excludeArr.optString(i)
        }

        val raw = mutableMapOf<String, String>()
        val rawObj = o.optJSONObject("raw")
        rawObj?.keys()?.forEach { k -> raw[k] = rawObj.optString(k) }

        val notes = mutableListOf<String>()
        val notesArr = o.optJSONArray("notes")
        if (notesArr != null) {
            for (i in 0 until notesArr.length()) notes += notesArr.optString(i)
        }

        return AnswerEffects(
            takeoff = takeoff,
            forcePhases = forcePhases,
            excludePhases = excludePhases,
            notes = notes,
            flags = flags,
            raw = raw
        )
    }

    fun calcLineToJson(line: CalcLine): JSONObject {
        val o = JSONObject()
        o.put("phase", line.phase)
        o.put("trade", line.trade)
        o.put("description", line.description)
        o.put("qty", line.qty)
        o.put("unit", line.unit)
        o.put("materialUnitCost", line.materialUnitCost)
        o.put("laborUnitCost", line.laborUnitCost)
        o.put("wastePct", line.wastePct)
        o.put("confidence", line.confidence)
        o.put("source", line.source)
        return o
    }

    fun calcLineFromJson(o: JSONObject): CalcLine {
        return CalcLine(
            phase = o.optString("phase"),
            trade = o.optString("trade"),
            description = o.optString("description"),
            qty = o.optDouble("qty", 1.0),
            unit = o.optString("unit", "ea"),
            materialUnitCost = o.optDouble("materialUnitCost", 0.0),
            laborUnitCost = o.optDouble("laborUnitCost", 0.0),
            wastePct = o.optDouble("wastePct", EstimatorDefaults.WASTE_DEFAULT),
            confidence = o.optDouble("confidence", 0.75),
            source = o.optString("source", LineSource.CALCULATOR)
        )
    }

    fun save(runsDir: File, snapshot: PipelineStateSnapshot) {
        try {
            if (!runsDir.exists()) runsDir.mkdirs()
            val file = File(runsDir, "${snapshot.projectId}.json")
            val root = JSONObject()
            root.put("projectId", snapshot.projectId)
            root.put("estimateId", snapshot.estimateId)
            root.put("projectName", snapshot.projectName)
            root.put("brief", snapshot.brief)
            root.put("spec", snapshot.spec.toJson())
            root.put("answerEffects", answerEffectsToJson(snapshot.answerEffects))

            val itemsArr = JSONArray()
            snapshot.completedItemKeys.forEach { itemsArr.put(it) }
            root.put("completedItemKeys", itemsArr)

            val tradesArr = JSONArray()
            snapshot.completedTrades.forEach { tradesArr.put(it) }
            root.put("completedTrades", tradesArr)

            val linesArr = JSONArray()
            snapshot.lines.forEach { linesArr.put(calcLineToJson(it)) }
            root.put("lines", linesArr)
            root.put("timestamp", System.currentTimeMillis())

            file.writeText(root.toString())
        } catch (_: Throwable) {}
    }

    fun load(file: File): PipelineStateSnapshot? {
        return try {
            if (!file.exists()) return null
            val text = file.readText()
            val root = JSONObject(text)
            val projectId = root.optString("projectId")
            val estimateId = root.optString("estimateId")
            val projectName = root.optString("projectName")
            val brief = root.optString("brief")
            val specObj = root.optJSONObject("spec") ?: JSONObject()
            val spec = JobSpec.fromJson(specObj)
            val aeObj = root.optJSONObject("answerEffects") ?: JSONObject()
            val ae = answerEffectsFromJson(aeObj)

            val completedItems = mutableSetOf<String>()
            val itemsArr = root.optJSONArray("completedItemKeys")
            if (itemsArr != null) {
                for (i in 0 until itemsArr.length()) completedItems += itemsArr.optString(i)
            }

            val completedTrades = mutableSetOf<String>()
            val tradesArr = root.optJSONArray("completedTrades")
            if (tradesArr != null) {
                for (i in 0 until tradesArr.length()) completedTrades += tradesArr.optString(i)
            }

            val lines = mutableListOf<CalcLine>()
            val linesArr = root.optJSONArray("lines")
            if (linesArr != null) {
                for (i in 0 until linesArr.length()) {
                    val lineObj = linesArr.optJSONObject(i) ?: continue
                    lines += calcLineFromJson(lineObj)
                }
            }

            PipelineStateSnapshot(
                projectId = projectId,
                estimateId = estimateId,
                projectName = projectName,
                brief = brief,
                spec = spec,
                answerEffects = ae,
                completedItemKeys = completedItems,
                completedTrades = completedTrades,
                lines = lines
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun delete(runsDir: File, projectId: String) {
        try {
            val file = File(runsDir, "$projectId.json")
            if (file.exists()) file.delete()
        } catch (_: Throwable) {}
    }

    fun getLatestUnfinished(runsDir: File): File? {
        return try {
            if (!runsDir.exists()) return null
            runsDir.listFiles { f -> f.extension == "json" }
                ?.maxByOrNull { it.lastModified() }
        } catch (_: Throwable) {
            null
        }
    }
}
