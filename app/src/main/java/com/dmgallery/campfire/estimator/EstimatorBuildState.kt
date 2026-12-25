package com.dmgallery.campfire.estimator

import org.json.JSONArray
import org.json.JSONObject

/**
 * ESTIMATOR BUILD STATE (PERSISTENCE PATTERN)
 * ─────────────────────────────────────────────────────────────────────────────
 * Modeled after Campfire's DnD [CampaignBuilder] state machine.
 *
 * Persists the cumulative project notes, overview, confirmed measurements,
 * gatekeeper decisions, and question answers between every generation pass
 * and interactive question round.
 */
data class EstimatorBuildState(
    val projectId: String,
    val projectName: String,
    val originalBrief: String,
    val projectOverview: String = "",
    val explicitTrades: Set<String> = emptySet(),
    val confirmedTrades: Set<String> = emptySet(),
    val excludedTrades: Set<String> = emptySet(),
    val measurements: Map<String, Double> = emptyMap(),
    val durationDays: Double = 0.0,
    val permitRequired: Boolean = false,
    val notes: List<String> = emptyList(),
    val flags: Map<String, Boolean> = emptyMap(),
    val rawAnswers: Map<String, String> = emptyMap(),
    val workflowJson: String? = null,
    val structuredFacts: List<StructuredFact> = emptyList(),
    val exclusions: List<String> = emptyList(),
    val roundNumber: Int = 1,
    val isComplete: Boolean = false
) {

    fun withAnswerEffects(effects: AnswerEffects, questions: List<Question>, answers: Map<String, Answer>): EstimatorBuildState {
        val newNotes = notes.toMutableList()
        val newMeasurements = measurements.toMutableMap()
        newMeasurements.putAll(effects.takeoff)

        val newConfirmed = confirmedTrades.toMutableSet()
        newConfirmed.addAll(effects.forcePhases)

        val newExcluded = excludedTrades.toMutableSet()
        newExcluded.addAll(effects.excludePhases)

        val newFlags = flags.toMutableMap()
        newFlags.putAll(effects.flags)

        val newRaw = rawAnswers.toMutableMap()
        newRaw.putAll(effects.raw)

        // Document each user answer into notes
        answers.forEach { (qid, ans) ->
            val q = questions.find { it.id == qid }
            val prompt = q?.prompt ?: qid
            val label = q?.options?.find { it.value == ans.value }?.label ?: ans.custom ?: ans.value
            val noteEntry = "$prompt: $label"
            if (noteEntry !in newNotes) {
                newNotes.add(noteEntry)
            }
        }

        val days = effects.takeoff[TakeoffKeys.DURATION_DAYS] ?: durationDays
        val permit = newFlags["permit"] == true

        return copy(
            measurements = newMeasurements,
            confirmedTrades = newConfirmed,
            excludedTrades = newExcluded,
            durationDays = days,
            permitRequired = permit,
            notes = newNotes,
            flags = newFlags,
            rawAnswers = newRaw,
            roundNumber = roundNumber + 1
        )
    }

    /** Reconstructs structured [AnswerEffects] losslessly from persisted build state + optional Room takeoff rows. */
    fun toAnswerEffects(persistedTakeoff: Map<String, Double> = emptyMap()): AnswerEffects {
        val mergedTakeoff = measurements.toMutableMap().apply {
            putAll(persistedTakeoff)
            if (durationDays > 0.0 && TakeoffKeys.DURATION_DAYS !in this) {
                put(TakeoffKeys.DURATION_DAYS, durationDays)
            }
        }
        val mergedFlags = flags.toMutableMap()
        if (permitRequired && "permit" !in mergedFlags) {
            mergedFlags["permit"] = true
        }
        return AnswerEffects(
            takeoff = mergedTakeoff,
            forcePhases = confirmedTrades,
            excludePhases = excludedTrades,
            notes = notes,
            flags = mergedFlags,
            raw = rawAnswers
        )
    }

    /** Formats a full cumulative brief including original text and clarified decisions. */
    fun buildFullNarrativeBrief(): String {
        val sb = StringBuilder()
        sb.appendLine(originalBrief.trim())
        if (projectOverview.isNotBlank() && !originalBrief.contains(projectOverview, ignoreCase = true)) {
            sb.appendLine()
            sb.appendLine("PROJECT OVERVIEW:")
            sb.appendLine(projectOverview)
        }
        if (notes.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("CLARIFIED SCOPE DECISIONS:")
            notes.forEach { sb.appendLine("• $it") }
        }
        if (measurements.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("CONFIRMED MEASUREMENTS:")
            measurements.forEach { (k, v) -> sb.appendLine("• $k = $v") }
        }
        if (excludedTrades.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("EXCLUDED TRADES: ${excludedTrades.joinToString(", ") { Phases.display(it) }}")
        }
        return sb.toString().trim()
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("projectId", projectId)
        o.put("projectName", projectName)
        o.put("originalBrief", originalBrief)
        o.put("projectOverview", projectOverview)
        o.put("explicitTrades", JSONArray(explicitTrades.toList()))
        o.put("confirmedTrades", JSONArray(confirmedTrades.toList()))
        o.put("excludedTrades", JSONArray(excludedTrades.toList()))

        val measObj = JSONObject()
        measurements.forEach { (k, v) -> measObj.put(k, v) }
        o.put("measurements", measObj)

        o.put("durationDays", durationDays)
        o.put("permitRequired", permitRequired)
        o.put("notes", JSONArray(notes))

        val flagsObj = JSONObject()
        flags.forEach { (k, v) -> flagsObj.put(k, v) }
        o.put("flags", flagsObj)

        val rawObj = JSONObject()
        rawAnswers.forEach { (k, v) -> rawObj.put(k, v) }
        o.put("rawAnswers", rawObj)

        if (!workflowJson.isNullOrBlank()) {
            o.put("workflowJson", workflowJson)
        }
        if (structuredFacts.isNotEmpty()) {
            val fArr = JSONArray()
            structuredFacts.forEach { fArr.put(it.toJson()) }
            o.put("structuredFacts", fArr)
        }
        if (exclusions.isNotEmpty()) {
            o.put("exclusions", JSONArray(exclusions))
        }

        o.put("roundNumber", roundNumber)
        o.put("isComplete", isComplete)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): EstimatorBuildState {
            val explTrades = mutableSetOf<String>()
            o.optJSONArray("explicitTrades")?.let { for (i in 0 until it.length()) explTrades.add(it.getString(i)) }

            val confTrades = mutableSetOf<String>()
            o.optJSONArray("confirmedTrades")?.let { for (i in 0 until it.length()) confTrades.add(it.getString(i)) }

            val exclTrades = mutableSetOf<String>()
            o.optJSONArray("excludedTrades")?.let { for (i in 0 until it.length()) exclTrades.add(it.getString(i)) }

            val meas = mutableMapOf<String, Double>()
            o.optJSONObject("measurements")?.let { mObj ->
                mObj.keys().forEach { k -> meas[k] = mObj.optDouble(k, 0.0) }
            }

            val notesList = mutableListOf<String>()
            o.optJSONArray("notes")?.let { for (i in 0 until it.length()) notesList.add(it.getString(i)) }

            val flagsMap = mutableMapOf<String, Boolean>()
            o.optJSONObject("flags")?.let { fObj ->
                fObj.keys().forEach { k -> flagsMap[k] = fObj.optBoolean(k, false) }
            }

            val rawMap = mutableMapOf<String, String>()
            o.optJSONObject("rawAnswers")?.let { rObj ->
                rObj.keys().forEach { k -> rawMap[k] = rObj.optString(k, "") }
            }

            val wfJson = o.optString("workflowJson", "").takeIf { it.isNotBlank() }
            val factsList = mutableListOf<StructuredFact>()
            o.optJSONArray("structuredFacts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { StructuredFact.fromJson(it) }?.let { factsList.add(it) }
                }
            }
            val exclList = mutableListOf<String>()
            o.optJSONArray("exclusions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotBlank()) exclList.add(s)
                }
            }

            return EstimatorBuildState(
                projectId = o.optString("projectId"),
                projectName = o.optString("projectName"),
                originalBrief = o.optString("originalBrief"),
                projectOverview = o.optString("projectOverview"),
                explicitTrades = explTrades,
                confirmedTrades = confTrades,
                excludedTrades = exclTrades,
                measurements = meas,
                durationDays = o.optDouble("durationDays", 0.0),
                permitRequired = o.optBoolean("permitRequired", false),
                notes = notesList,
                flags = flagsMap,
                rawAnswers = rawMap,
                workflowJson = wfJson,
                structuredFacts = factsList,
                exclusions = exclList,
                roundNumber = o.optInt("roundNumber", 1),
                isComplete = o.optBoolean("isComplete", false)
            )
        }
    }
}
