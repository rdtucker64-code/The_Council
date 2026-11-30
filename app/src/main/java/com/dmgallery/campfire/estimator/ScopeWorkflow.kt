package com.dmgallery.campfire.estimator

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * SCOPE OF WORK (SOW) WORKFLOW MODEL
 * ─────────────────────────────────────────────────────────────────────────────
 * Represents the chronological execution workflow of a construction project.
 * Structured as sequential phases (e.g. Site Prep, Demolition, Rough-In, etc.),
 * with each phase containing bulletized, actionable tasks.
 *
 * This is generated and reviewed/approved BEFORE any cost calculation occurs.
 */
data class ScopeWorkflow(
    val projectId: String,
    val projectName: String,
    val brief: String,
    val phases: List<WorkflowPhase>,
    val gaps: List<Question> = emptyList(),
    val removedItems: List<String> = emptyList()
) {
    /** Total count of active/included tasks across all included phases. */
    val totalTaskCount: Int
        get() = phases.filter { it.isIncluded }.sumOf { phase -> phase.items.count { it.isIncluded } }

    /** Returns all included tasks across all included phases. */
    val allActiveTasks: List<ScopeTaskItem>
        get() = phases.filter { it.isIncluded }.flatMap { phase -> phase.items.filter { it.isIncluded } }

    /** Converts active phases and items into flat database entities for Room. */
    fun toEntities(): List<ScopeItemEntity> {
        val result = mutableListOf<ScopeItemEntity>()
        var sortOrder = 0

        phases.filter { it.isIncluded }.forEach { phase ->
            phase.items.filter { it.isIncluded }.forEach { item ->
                result.add(
                    ScopeItemEntity(
                        id = item.id.ifBlank { UUID.randomUUID().toString() },
                        projectId = projectId,
                        phase = phase.id,
                        trade = item.trade.ifBlank { phase.id },
                        description = item.description,
                        qty = item.qty,
                        unit = item.unit.ifBlank { "lot" },
                        done = false,
                        notes = item.notes,
                        sortOrder = sortOrder++,
                        origin = "workflow_scope"
                    )
                )
            }
        }
        return result
    }

    fun toJson(): JSONObject {
        val root = JSONObject()
        root.put("projectId", projectId)
        root.put("projectName", projectName)
        root.put("brief", brief)

        val phasesArray = JSONArray()
        phases.forEach { phase ->
            phasesArray.put(phase.toJson())
        }
        root.put("phases", phasesArray)

        if (removedItems.isNotEmpty()) {
            val removedArr = JSONArray()
            removedItems.forEach { removedArr.put(it) }
            root.put("removedItems", removedArr)
        }
        return root
    }

    companion object {
        fun fromEntities(
            projectId: String,
            projectName: String,
            brief: String,
            items: List<ScopeItemEntity>
        ): ScopeWorkflow {
            val groupedByPhase = items.groupBy { it.phase }
            val orderedPhaseIds = (Phases.ORDER.filter { it in groupedByPhase.keys } +
                groupedByPhase.keys.filter { it !in Phases.ORDER })

            val phases = orderedPhaseIds.mapIndexed { idx, phaseId ->
                val phaseItems = groupedByPhase[phaseId] ?: emptyList()
                WorkflowPhase(
                    id = phaseId,
                    name = Phases.display(phaseId),
                    order = idx + 1,
                    isIncluded = true,
                    items = phaseItems.map { entity ->
                        ScopeTaskItem(
                            id = entity.id,
                            phaseId = phaseId,
                            description = entity.description,
                            trade = entity.trade,
                            qty = if (entity.qty > 0.0) entity.qty else 1.0,
                            unit = entity.unit.ifBlank { "lot" },
                            notes = entity.notes,
                            isIncluded = true
                        )
                    }
                )
            }

            return ScopeWorkflow(
                projectId = projectId,
                projectName = projectName,
                brief = brief,
                phases = phases
            )
        }

        fun fromJson(json: JSONObject): ScopeWorkflow {
            val projectId = json.optString("projectId", UUID.randomUUID().toString())
            val projectName = json.optString("projectName", "New Project")
            val brief = json.optString("brief", "")

            val phasesList = mutableListOf<WorkflowPhase>()
            val phasesArray = json.optJSONArray("phases")
            if (phasesArray != null) {
                for (i in 0 until phasesArray.length()) {
                    val pObj = phasesArray.optJSONObject(i) ?: continue
                    phasesList.add(WorkflowPhase.fromJson(pObj))
                }
            }

            val removedList = mutableListOf<String>()
            val removedArr = json.optJSONArray("removedItems")
            if (removedArr != null) {
                for (i in 0 until removedArr.length()) {
                    val v = removedArr.optString(i, "")
                    if (v.isNotBlank()) removedList.add(v)
                }
            }

            return ScopeWorkflow(
                projectId = projectId,
                projectName = projectName,
                brief = brief,
                phases = phasesList,
                removedItems = removedList
            )
        }
    }
}

/**
 * A chronological phase in a construction project workflow.
 */
data class WorkflowPhase(
    val id: String,
    val name: String,
    val order: Int,
    val isIncluded: Boolean = true,
    val items: List<ScopeTaskItem>
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("name", name)
        o.put("order", order)
        o.put("isIncluded", isIncluded)

        val itemsArr = JSONArray()
        items.forEach { itemsArr.put(it.toJson()) }
        o.put("items", itemsArr)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): WorkflowPhase {
            val id = o.optString("id", "")
            val name = o.optString("name", Phases.display(id))
            val order = o.optInt("order", 1)
            val isIncluded = o.optBoolean("isIncluded", true)

            val itemsList = mutableListOf<ScopeTaskItem>()
            val itemsArr = o.optJSONArray("items")
            if (itemsArr != null) {
                for (i in 0 until itemsArr.length()) {
                    val itemObj = itemsArr.optJSONObject(i) ?: continue
                    itemsList.add(ScopeTaskItem.fromJson(itemObj))
                }
            }

            return WorkflowPhase(
                id = id,
                name = name,
                order = order,
                isIncluded = isIncluded,
                items = itemsList
            )
        }
    }
}

object QtySource {
    const val MEASURED = "measured"
    const val UNKNOWN = "unknown"
    const val DEFAULT = "default"
}

/**
 * A bulletized, actionable task within a workflow phase.
 */
data class ScopeTaskItem(
    val id: String = UUID.randomUUID().toString(),
    val phaseId: String,
    val description: String,
    val trade: String = "",
    val qty: Double = 1.0,
    val unit: String = "lot",
    val notes: String = "",
    val isIncluded: Boolean = true,
    val qtyKnown: Boolean = true,
    val qtySource: String = QtySource.MEASURED
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("phaseId", phaseId)
        o.put("description", description)
        o.put("trade", trade)
        o.put("qty", qty)
        o.put("unit", unit)
        o.put("notes", notes)
        o.put("isIncluded", isIncluded)
        o.put("qtyKnown", qtyKnown)
        o.put("qtySource", qtySource)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): ScopeTaskItem {
            return ScopeTaskItem(
                id = o.optString("id", UUID.randomUUID().toString()),
                phaseId = o.optString("phaseId", ""),
                description = o.optString("description", ""),
                trade = o.optString("trade", ""),
                qty = o.optDouble("qty", 1.0),
                unit = o.optString("unit", "lot"),
                notes = o.optString("notes", ""),
                isIncluded = o.optBoolean("isIncluded", true),
                qtyKnown = o.optBoolean("qtyKnown", true),
                qtySource = o.optString("qtySource", QtySource.MEASURED)
            )
        }
    }
}
