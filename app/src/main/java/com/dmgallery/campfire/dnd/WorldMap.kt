package com.dmgallery.campfire

/**
 * Campaign world map.
 *
 * Places come from the campaign's LOCATION notes (written by the campaign builder, plus any new
 * places the player travels to during play). A place counts as visited once the player's scene
 * has been there; visits are stored as a "Visited: yes" field on the LOCATION note so they survive
 * the single, constantly overwritten "Current Scene" note.
 *
 * Paths between places come from each note's "Connected to" field, and from the route the player
 * actually travelled.
 */
data class MapNode(
    val id: String,
    val name: String,
    val description: String,
    val visited: Boolean,
    val current: Boolean,
    /** Grid position: row is the depth from the starting place, col may be fractional (centered over children). */
    val row: Int,
    val col: Float
)

data class MapEdge(val from: String, val to: String)

data class WorldMapLayout(
    val nodes: List<MapNode>,
    val edges: List<MapEdge>,
    val rows: Int,
    val cols: Float
) {
    val currentNode: MapNode? get() = nodes.firstOrNull { it.current }
    fun neighbours(id: String): List<MapNode> {
        val ids = edges.mapNotNull { e -> if (e.from == id) e.to else if (e.to == id) e.from else null }.toSet()
        return nodes.filter { it.id in ids }
    }

    companion object {
        val EMPTY = WorldMapLayout(emptyList(), emptyList(), 0, 0f)
    }
}

object WorldMap {
    const val TOPIC = "Locations"
    const val KIND = "LOCATION"
    const val VISITED = "Visited"
    const val CONNECTED = "Connected to"

    private val NOT_A_PLACE = setOf(
        "none", "n/a", "na", "unknown", "same", "unchanged", "no change", "-", "nothing", "null", "here", "elsewhere"
    )

    // ---------------------------------------------------------------- name matching

    fun normalize(s: String): String {
        val cleaned = s.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        return cleaned.removePrefix("the ").trim()
    }

    /** The part of a scene location before any qualifier: "The Gilded Goose, back room" -> "The Gilded Goose". */
    fun headOf(location: String): String =
        location.split(",", "(", " - ", " – ", " — ", ":", ";").first().trim()

    private fun containsWords(haystack: String, needle: String): Boolean =
        needle.isNotBlank() && " $haystack ".contains(" $needle ")

    /** Returns the index in [names] of the place the scene [location] refers to, or null. */
    fun matchPlace(location: String, names: List<String>): Int? {
        val nq = normalize(location)
        if (nq.isBlank()) return null
        val normNames = names.map { normalize(it) }

        normNames.indexOfFirst { it == nq }.takeIf { it >= 0 }?.let { return it }

        val head = normalize(headOf(location))
        if (head.isNotBlank()) normNames.indexOfFirst { it == head }.takeIf { it >= 0 }?.let { return it }

        // "upstairs at the Gilded Goose" -> Gilded Goose (prefer the longest, most specific name)
        normNames.withIndex()
            .filter { it.value.length >= 4 && containsWords(nq, it.value) }
            .maxByOrNull { it.value.length }
            ?.let { return it.index }

        // "Goose" -> Gilded Goose, only when unambiguous
        if (head.length >= 4) {
            val hits = normNames.withIndex().filter { containsWords(it.value, head) }
            if (hits.size == 1) return hits[0].index
        }
        return null
    }

    private fun isPlaceEntry(e: KbEntryEntity): Boolean {
        if (e.topic.startsWith("DM Only", ignoreCase = true)) return false
        if (e.topic.equals(TOPIC, ignoreCase = true) || e.topic.equals(KIND, ignoreCase = true)) return true
        return e.data.isNotBlank() && KbNotes.getOrUpgradeData(e).kind == KIND
    }

    private fun isSceneEntry(e: KbEntryEntity): Boolean =
        e.topic.equals("Scene", ignoreCase = true) || e.title.equals("Current Scene", ignoreCase = true)

    private fun isYes(v: Any?): Boolean {
        val s = v?.toString()?.trim()?.lowercase().orEmpty()
        return s.startsWith("yes") || s == "true"
    }

    private fun str(v: Any?): String = when (v) {
        null -> ""
        is List<*> -> v.filterNotNull().joinToString("; ")
        else -> v.toString()
    }.trim()

    /** The player's current location according to the most recently updated scene note. */
    fun currentLocation(entries: List<KbEntryEntity>): String? =
        entries.filter { isSceneEntry(it) }
            .maxByOrNull { it.updatedAt }
            ?.let { str(KbNotes.getOrUpgradeData(it).fields["Location"]) }
            ?.takeIf { it.isNotBlank() && it.lowercase() !in NOT_A_PLACE }

    // ---------------------------------------------------------------- layout

    private class Place(
        val id: String,
        val name: String,
        val description: String,
        val connectedText: String,
        var visited: Boolean,
        var current: Boolean = false
    )

    fun buildLayout(entries: List<KbEntryEntity>): WorldMapLayout {
        val places = entries.filter { isPlaceEntry(it) }
            .sortedWith(compareBy<KbEntryEntity> { it.createdAt }.thenBy { it.title.lowercase() })
            .filter { it.title.isNotBlank() }
            .map { e ->
                val d = KbNotes.getOrUpgradeData(e)
                Place(
                    id = e.id,
                    name = e.title.trim(),
                    description = str(d.fields["Description"]).ifBlank { str(d.fields["Notes"]) },
                    connectedText = str(d.fields[CONNECTED]),
                    visited = isYes(d.fields[VISITED])
                )
            }
            .distinctBy { normalize(it.name) }
            .toMutableList()

        // Mark (or add) where the player is right now, even if no visit has been recorded yet.
        val here = currentLocation(entries)
        if (here != null) {
            val idx = matchPlace(here, places.map { it.name })
            if (idx != null) {
                places[idx].visited = true
                places[idx].current = true
            } else {
                val scene = entries.filter { isSceneEntry(it) }.maxByOrNull { it.updatedAt }
                val situation = scene?.let { str(KbNotes.getOrUpgradeData(it).fields["Situation"]) }.orEmpty()
                places.add(Place("scene:${normalize(here)}", headOf(here).ifBlank { here }, situation, "", visited = true, current = true))
            }
        }
        if (places.isEmpty()) return WorldMapLayout.EMPTY

        // Paths: any place named in another place's "Connected to" text.
        val n = places.size
        val adj = List(n) { sortedSetOf<Int>() }
        val normNames = places.map { normalize(it.name) }
        for (i in 0 until n) {
            val text = normalize(places[i].connectedText)
            if (text.isBlank()) continue
            for (j in 0 until n) {
                if (i != j && normNames[j].length >= 3 && containsWords(text, normNames[j])) {
                    adj[i].add(j); adj[j].add(i)
                }
            }
        }

        // Tidy tree layout from a BFS spanning tree of each connected group, groups side by side.
        val row = IntArray(n) { -1 }
        val col = FloatArray(n)
        val children = List(n) { ArrayList<Int>() }
        var nextCol = 0f
        var maxRow = 0

        fun placeSubtree(v: Int) {
            val kids = children[v]
            if (kids.isEmpty()) {
                col[v] = nextCol
                nextCol += 1f
            } else {
                kids.forEach { placeSubtree(it) }
                col[v] = (col[kids.first()] + col[kids.last()]) / 2f
            }
        }

        // The oldest place (the builder's first, usually the main location) roots the first group.
        for (root in 0 until n) {
            if (row[root] >= 0) continue
            row[root] = 0
            val queue = ArrayDeque<Int>().apply { add(root) }
            while (queue.isNotEmpty()) {
                val v = queue.removeFirst()
                for (w in adj[v]) {
                    if (row[w] < 0) {
                        row[w] = row[v] + 1
                        maxRow = maxOf(maxRow, row[w])
                        children[v].add(w)
                        queue.add(w)
                    }
                }
            }
            placeSubtree(root)
        }

        val nodes = places.mapIndexed { i, p ->
            MapNode(p.id, p.name, p.description, p.visited, p.current, row[i], col[i])
        }
        val edges = ArrayList<MapEdge>()
        for (i in 0 until n) for (j in adj[i]) if (i < j) edges.add(MapEdge(places[i].id, places[j].id))

        return WorldMapLayout(nodes, edges, maxRow + 1, nextCol)
    }

    /**
     * Builds the WorldMapLayout directly from StoryState / Location / LocationEdge tables,
     * falling back to [buildLayout] when [legacyMode] is true or [locations] is empty.
     */
    fun buildLayoutFromTables(
        locations: List<LocationEntity>,
        edges: List<LocationEdgeEntity>,
        currentLocationId: String,
        entries: List<KbEntryEntity>,
        legacyMode: Boolean = false
    ): WorldMapLayout {
        if (legacyMode || locations.isEmpty()) {
            return buildLayout(entries)
        }
        val entryById = entries.associateBy { it.id }
        val entryByNormTitle = entries.filter { isPlaceEntry(it) }.associateBy { normalize(it.title) }

        val places = locations.map { loc ->
            val note = entryById[loc.kbEntryId] ?: entryByNormTitle[normalize(loc.name)]
            val desc = if (note != null) {
                val d = KbNotes.getOrUpgradeData(note)
                str(d.fields["Description"]).ifBlank { str(d.fields["Notes"]) }
            } else {
                loc.region
            }
            Place(
                id = loc.kbEntryId.ifBlank { loc.id },
                name = loc.name,
                description = desc,
                connectedText = "",
                visited = loc.visited || loc.id == currentLocationId,
                current = loc.id == currentLocationId
            )
        }.toMutableList()

        if (places.none { it.current }) {
            val here = currentLocation(entries)
            if (here != null) {
                val idx = matchPlace(here, places.map { it.name })
                if (idx != null) {
                    places[idx].visited = true
                    places[idx].current = true
                }
            }
        }
        if (places.isEmpty()) return WorldMapLayout.EMPTY

        val n = places.size
        val locIndexById = locations.mapIndexed { idx, l -> l.id to idx }.toMap()
        val adj = List(n) { sortedSetOf<Int>() }
        for (edge in edges) {
            if (edge.hidden) continue
            val i = locIndexById[edge.fromId] ?: continue
            val j = locIndexById[edge.toId] ?: continue
            if (i != j) {
                adj[i].add(j)
                adj[j].add(i)
            }
        }

        // Also supplement with Connected to from notes if edges weren't populated yet
        val normNames = places.map { normalize(it.name) }
        for (i in 0 until n) {
            val loc = locations[i]
            val note = entryById[loc.kbEntryId] ?: entryByNormTitle[normalize(loc.name)] ?: continue
            val text = normalize(str(KbNotes.getOrUpgradeData(note).fields[CONNECTED]))
            if (text.isBlank()) continue
            for (j in 0 until n) {
                if (i != j && normNames[j].length >= 3 && containsWords(text, normNames[j])) {
                    adj[i].add(j)
                    adj[j].add(i)
                }
            }
        }

        val row = IntArray(n) { -1 }
        val col = FloatArray(n)
        val children = List(n) { ArrayList<Int>() }
        var nextCol = 0f
        var maxRow = 0

        fun placeSubtree(v: Int) {
            val kids = children[v]
            if (kids.isEmpty()) {
                col[v] = nextCol
                nextCol += 1f
            } else {
                kids.forEach { placeSubtree(it) }
                col[v] = (col[kids.first()] + col[kids.last()]) / 2f
            }
        }

        for (root in 0 until n) {
            if (row[root] >= 0) continue
            row[root] = 0
            val queue = ArrayDeque<Int>().apply { add(root) }
            while (queue.isNotEmpty()) {
                val v = queue.removeFirst()
                for (w in adj[v]) {
                    if (row[w] < 0) {
                        row[w] = row[v] + 1
                        maxRow = maxOf(maxRow, row[w])
                        children[v].add(w)
                        queue.add(w)
                    }
                }
            }
            placeSubtree(root)
        }

        val nodes = places.mapIndexed { i, p ->
            MapNode(p.id, p.name, p.description, p.visited, p.current, row[i], col[i])
        }
        val mapEdges = ArrayList<MapEdge>()
        for (i in 0 until n) for (j in adj[i]) if (i < j) mapEdges.add(MapEdge(places[i].id, places[j].id))

        return WorldMapLayout(nodes, mapEdges, maxRow + 1, nextCol)
    }

    // ---------------------------------------------------------------- recording visits

    /**
     * Marks the place the scene moved to as visited. Unknown places become new LOCATION notes,
     * connected to the place the player came from. Returns a short change line, or null if nothing new.
     */
    suspend fun recordVisit(
        dao: KbEntryDao,
        kbId: String,
        rawLocation: String?,
        previousLocation: String?,
        situation: String?
    ): String? {
        val loc = rawLocation?.replace("**", "")?.trim()?.trim('"', '.')?.trim().orEmpty()
        if (loc.length < 3 || loc.lowercase() in NOT_A_PLACE) return null

        val all = dao.getAllForKb(kbId)
        val places = all.filter { isPlaceEntry(it) && it.title.isNotBlank() }
        val names = places.map { it.title }
        val prev = previousLocation?.trim()?.takeIf { it.isNotBlank() && it.lowercase() !in NOT_A_PLACE }
        val prevEntry = prev?.let { p -> matchPlace(p, names)?.let { places[it] } }

        val idx = matchPlace(loc, names)
        if (idx != null) {
            val entry = places[idx]
            val data = KbNotes.getOrUpgradeData(entry)
            var changed = false
            val firstVisit = !isYes(data.fields[VISITED])
            if (firstVisit) {
                data.fields[VISITED] = "yes"
                changed = true
            }
            if (prevEntry != null && prevEntry.id != entry.id) {
                val mine = normalize(str(data.fields[CONNECTED]))
                val theirs = normalize(str(KbNotes.getOrUpgradeData(prevEntry).fields[CONNECTED]))
                val linked = containsWords(mine, normalize(prevEntry.title)) || containsWords(theirs, normalize(entry.title))
                if (!linked) {
                    val old = str(data.fields[CONNECTED])
                    data.fields[CONNECTED] = if (old.isBlank()) prevEntry.title else "$old, ${prevEntry.title}"
                    changed = true
                }
            }
            if (changed) {
                KbNotes.saveFromData(dao, kbId, entry.id, data, pinned = entry.pinned, topic = entry.topic)
            }
            return if (firstVisit) "Map: visited ${entry.title}" else null
        }

        val title = headOf(loc).ifBlank { loc }.let { if (it.length > 50) it.take(50).trimEnd() else it }
        val fields = LinkedHashMap<String, Any>()
        situation?.trim()?.takeIf { it.isNotBlank() }?.let { fields["Description"] = if (it.length > 200) it.take(200).trimEnd() + "…" else it }
        val from = prevEntry?.title ?: prev?.let { headOf(it) }
        if (!from.isNullOrBlank() && !normalize(from).equals(normalize(title))) fields[CONNECTED] = from
        fields[VISITED] = "yes"
        KbNotes.saveFromData(dao, kbId, null, NoteData(KIND, title, fields), pinned = false, topic = TOPIC)
        return "Map: discovered $title"
    }
}
