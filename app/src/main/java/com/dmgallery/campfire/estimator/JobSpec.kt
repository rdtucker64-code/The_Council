package com.dmgallery.campfire.estimator

import org.json.JSONArray
import org.json.JSONObject

enum class WorkAction { REPLACE, KEEP, REMOVE, NEW, REPAIR }
enum class Supplier { CLIENT, CONTRACTOR, UNKNOWN }
enum class Source { BRIEF, PHOTO, ANSWER, DEFAULT } // provenance, shown in UI

data class WorkItem(
    val key: String,              // canonical: "shower.unit", "shower.valve", "shower.drain", "drywall.patch", "paint.walls"
    val label: String,            // human text, from the brief
    val action: WorkAction? = null,
    val supplier: Supplier = Supplier.UNKNOWN,
    val qty: Double? = null,
    val unit: String = "",
    val source: Source = Source.BRIEF,
    val note: String = "",
    val trade: String = "",        // a Phases.* id such as "plumbing","electrical","framing"
    val location: String = "",     // room or area
    val details: String = "",      // size, material, any stated specifics
    val stated: String = ""        // exact phrase from the brief that justified this item
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("key", key)
        o.put("label", label)
        if (action != null) o.put("action", action.name)
        o.put("supplier", supplier.name)
        if (qty != null) o.put("qty", qty)
        o.put("unit", unit)
        o.put("source", source.name)
        if (note.isNotEmpty()) o.put("note", note)
        if (trade.isNotEmpty()) o.put("trade", trade)
        if (location.isNotEmpty()) o.put("location", location)
        if (details.isNotEmpty()) o.put("details", details)
        if (stated.isNotEmpty()) o.put("stated", stated)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): WorkItem {
            val key = o.optString("key", "")
            val label = o.optString("label", "")
            val actionStr = if (o.has("action") && !o.isNull("action")) o.optString("action") else null
            val action = actionStr?.let { runCatching { WorkAction.valueOf(it.uppercase()) }.getOrNull() }
            val supplierStr = o.optString("supplier", Supplier.UNKNOWN.name)
            val supplier = runCatching { Supplier.valueOf(supplierStr.uppercase()) }.getOrDefault(Supplier.UNKNOWN)
            val qty = if (o.has("qty") && !o.isNull("qty")) o.optDouble("qty").takeIf { !it.isNaN() } else null
            val unit = o.optString("unit", "")
            val sourceStr = o.optString("source", Source.BRIEF.name)
            val source = runCatching { Source.valueOf(sourceStr.uppercase()) }.getOrDefault(Source.BRIEF)
            val note = o.optString("note", "")
            val trade = o.optString("trade", "")
            val location = o.optString("location", "")
            val details = o.optString("details", "")
            val stated = o.optString("stated", "")
            return WorkItem(
                key = key,
                label = label,
                action = action,
                supplier = supplier,
                qty = qty,
                unit = unit,
                source = source,
                note = note,
                trade = trade,
                location = location,
                details = details,
                stated = stated
            )
        }
    }
}

data class FieldGap(val itemKey: String, val itemLabel: String, val field: String)

data class JobSpec(
    val items: List<WorkItem> = emptyList(),
    val exclusions: Set<String> = emptySet(),
    val roomLengthFt: Double? = null,
    val roomWidthFt: Double? = null,
    val ceilingFt: Double? = null,
    val raw: String = ""
) {
    fun item(key: String): WorkItem? = items.firstOrNull { it.key == key }

    fun gaps(): List<FieldGap> {
        val result = mutableListOf<FieldGap>()
        for (item in items) {
            if (item.action == null) {
                result.add(FieldGap(item.key, item.label, "action"))
            }
            if (item.supplier == Supplier.UNKNOWN && item.action != WorkAction.KEEP && item.action != WorkAction.REMOVE) {
                result.add(FieldGap(item.key, item.label, "supplier"))
            }
            if (item.qty == null && item.unit.lowercase() in setOf("sqft", "lf")) {
                result.add(FieldGap(item.key, item.label, "qty"))
            }
        }
        return result
    }

    fun withItem(item: WorkItem): JobSpec {
        val idx = items.indexOfFirst { it.key == item.key }
        val newItems = if (idx >= 0) {
            items.toMutableList().apply { set(idx, item) }
        } else {
            items + item
        }
        return copy(items = newItems)
    }

    fun keyFor(label: String, trade: String): String = Companion.keyFor(label, trade)

    fun toJson(): JSONObject {
        val o = JSONObject()
        val itemsArr = JSONArray()
        items.forEach { itemsArr.put(it.toJson()) }
        o.put("items", itemsArr)
        val exclArr = JSONArray()
        exclusions.forEach { exclArr.put(it) }
        o.put("exclusions", exclArr)
        if (roomLengthFt != null) o.put("roomLengthFt", roomLengthFt)
        if (roomWidthFt != null) o.put("roomWidthFt", roomWidthFt)
        if (ceilingFt != null) o.put("ceilingFt", ceilingFt)
        o.put("raw", raw)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): JobSpec {
            val itemsArr = o.optJSONArray("items") ?: JSONArray()
            val items = mutableListOf<WorkItem>()
            for (i in 0 until itemsArr.length()) {
                val itemObj = itemsArr.optJSONObject(i) ?: continue
                items.add(WorkItem.fromJson(itemObj))
            }
            val exclArr = o.optJSONArray("exclusions") ?: JSONArray()
            val exclusions = mutableSetOf<String>()
            for (i in 0 until exclArr.length()) {
                exclusions.add(exclArr.getString(i))
            }
            val roomLengthFt = if (o.has("roomLengthFt") && !o.isNull("roomLengthFt")) o.optDouble("roomLengthFt").takeIf { !it.isNaN() } else null
            val roomWidthFt = if (o.has("roomWidthFt") && !o.isNull("roomWidthFt")) o.optDouble("roomWidthFt").takeIf { !it.isNaN() } else null
            val ceilingFt = if (o.has("ceilingFt") && !o.isNull("ceilingFt")) o.optDouble("ceilingFt").takeIf { !it.isNaN() } else null
            val raw = o.optString("raw", "")
            return JobSpec(
                items = items,
                exclusions = exclusions,
                roomLengthFt = roomLengthFt,
                roomWidthFt = roomWidthFt,
                ceilingFt = ceilingFt,
                raw = raw
            )
        }

        fun keyFor(label: String, trade: String): String {
            val cleanTrade = trade.lowercase().replace(Regex("[^a-z0-9]"), "_")
            val slug = label.lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(40)
            return "other.$cleanTrade.$slug"
        }

        fun fromJsonString(str: String): JobSpec {
            if (str.isBlank()) return JobSpec()
            return runCatching { fromJson(JSONObject(str)) }.getOrDefault(JobSpec(raw = str))
        }
    }
}
