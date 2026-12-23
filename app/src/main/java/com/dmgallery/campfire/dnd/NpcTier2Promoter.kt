package com.dmgallery.campfire

import org.json.JSONObject

/**
 * Deterministic, zero-LLM promoter for generated NPC secrets:
 * promotes eligible NPC "DM only" secrets into Tier 2 gated [NpcFact] twins
 * (minAttitude = 2, requiredClueIds = nearest clue in location graph, or rollGate fallback if no clues exist),
 * while keeping pure DM-only plot/culprit truths strictly Tier 3.
 */
object NpcTier2Promoter {

    private val PURE_TIER3_DM_MARKERS = listOf(
        "killer", "murderer", "true culprit", "final boss",
        "villain plan", "ending", "solution", "the twist", "campaign plot"
    )

    private val STOPWORDS = setOf(
        "this", "that", "these", "those", "with", "from", "into", "about", "what", "where",
        "when", "which", "their", "there", "they", "them", "have", "been", "were", "your",
        "just", "some", "very", "much", "more", "most", "only", "also", "then", "than",
        "here", "does", "secret", "secretly", "hidden", "actually", "really", "keeps", "wants"
    )

    fun isPureTier3Secret(text: String): Boolean {
        val lower = text.lowercase()
        return PURE_TIER3_DM_MARKERS.any { lower.contains(it) }
    }

    fun findNearestClueId(
        startLocationId: String,
        edges: List<LocationEdgeEntity>,
        clues: List<ClueEntity>
    ): String? {
        val activeClues = clues.filter { it.active }
        if (activeClues.isEmpty()) return null
        if (startLocationId.isBlank()) return activeClues.first().let { it.rosterId.ifBlank { it.id } }

        val adj = HashMap<String, MutableList<String>>()
        for (e in edges) {
            adj.getOrPut(e.fromId) { mutableListOf() }.add(e.toId)
            adj.getOrPut(e.toId) { mutableListOf() }.add(e.fromId)
        }
        val cluesByLoc = activeClues.groupBy { it.locationId }
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        visited.add(startLocationId)
        queue.add(startLocationId)

        while (queue.isNotEmpty()) {
            val locId = queue.removeFirst()
            val here = cluesByLoc[locId]?.firstOrNull()
            if (here != null) return here.rosterId.ifBlank { here.id }
            for (next in adj[locId].orEmpty()) {
                if (visited.add(next)) queue.add(next)
            }
        }
        return activeClues.first().let { it.rosterId.ifBlank { it.id } }
    }

    fun extractTopicKeywords(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in STOPWORDS }
            .distinct()
            .take(6)

    fun promoteGeneratedNpcSecrets(
        npcs: List<NpcEntity>,
        npcSecretsById: Map<String, String>,
        edges: List<LocationEdgeEntity>,
        clues: List<ClueEntity>,
        flagsObj: JSONObject
    ): Int {
        var promotedCount = 0
        for (npc in npcs) {
            val rawSecret = npcSecretsById[npc.id]?.trim().orEmpty()
            if (rawSecret.length < 10 || isPureTier3Secret(rawSecret)) continue
            val existing = NestedFlagsCodec.getNpcGatedFacts(flagsObj, npc.id)
            val factId = "F_GEN_T2_${npc.rosterId.ifBlank { npc.id }}"
            if (existing.any { it.id == factId }) continue

            val nearestClue = findNearestClueId(
                startLocationId = npc.homeLocationId.ifBlank { npc.lastSeenLocationId },
                edges = edges,
                clues = clues
            )
            val keywords = extractTopicKeywords(rawSecret)
            val cond = FactRevealCondition(
                minAttitude = 2,
                requiredClueIds = listOfNotNull(nearestClue),
                topicKeywords = keywords,
                rollGate = if (nearestClue == null) RollGateSpec("Persuasion", 13) else null
            )
            val twin = NpcFact(
                id = factId,
                text = rawSecret,
                revealCondition = cond
            )
            NestedFlagsCodec.setNpcGatedFacts(flagsObj, npc.id, existing + twin)
            promotedCount++
        }
        return promotedCount
    }
}
