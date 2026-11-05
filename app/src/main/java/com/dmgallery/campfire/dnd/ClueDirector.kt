package com.dmgallery.campfire

data class ClueEvaluation(
    val eligibleClue: TrackedClue?,
    val isPityTriggered: Boolean
)

class ClueDirector(
    val pityThreshold: Int = 4
) {
    fun matchesLocationOrPresentExact(
        clueLocation: String,
        currentLocationId: String,
        currentLocationName: String,
        presentNpcIds: List<String>,
        presentNpcNames: List<String>
    ): Boolean {
        val cLoc = clueLocation.trim().lowercase()
        if (cLoc.isBlank()) return false

        val curLocId = currentLocationId.trim().lowercase()
        val curLocName = currentLocationName.trim().lowercase()

        if (cLoc == curLocId || cLoc == curLocName) return true
        if (curLocName.isNotBlank() && (curLocName.contains(cLoc) || cLoc.contains(curLocName))) return true

        for (i in presentNpcIds.indices) {
            val npcId = presentNpcIds[i].trim().lowercase()
            val npcName = presentNpcNames.getOrNull(i)?.trim()?.lowercase().orEmpty()
            if (cLoc == npcId || cLoc == npcName) return true
            if (npcName.isNotBlank() && (npcName.contains(cLoc) || cLoc.contains(npcName))) return true
        }

        return false
    }

    fun isPrerequisiteSatisfied(
        clue: TrackedClue,
        allClues: List<TrackedClue>,
        npcAttitudeMap: Map<String, Int> = emptyMap(),
        examinedPois: Set<String> = emptySet(),
        prerequisiteClueId: String? = null,
        minNpcAttitude: Int? = null,
        poiExamined: String? = null
    ): Boolean {
        if (prerequisiteClueId != null && prerequisiteClueId.isNotBlank()) {
            val prereq = allClues.firstOrNull { it.title.contains(prerequisiteClueId, ignoreCase = true) || it.clueText.contains(prerequisiteClueId, ignoreCase = true) }
            if (prereq == null || !prereq.found) return false
        }

        if (minNpcAttitude != null) {
            val npcAttitude = npcAttitudeMap[clue.foundAt] ?: 0
            if (npcAttitude < minNpcAttitude) return false
        }

        if (poiExamined != null && poiExamined.isNotBlank()) {
            if (poiExamined !in examinedPois) return false
        }

        return true
    }

    fun evaluateClueReveal(
        clues: List<TrackedClue>,
        currentLocationId: String,
        currentLocationName: String,
        presentNpcIds: List<String>,
        presentNpcNames: List<String>,
        visitedLocationTurnCount: Int,
        turnsSinceLastReveal: Int,
        isSearchOrTalkSuccess: Boolean,
        turnsWithoutRevealInLocation: Int = 0,
        npcAttitudeMap: Map<String, Int> = emptyMap(),
        examinedPois: Set<String> = emptySet()
    ): ClueEvaluation {

        // Rule 1: Cooldown of at least 2 turns between reveals
        if (turnsSinceLastReveal in 0..1) {
            return ClueEvaluation(eligibleClue = null, isPityTriggered = false)
        }

        val matchingUnfound = clues.filter { !it.found && matchesLocationOrPresentExact(it.location, currentLocationId, currentLocationName, presentNpcIds, presentNpcNames) }
        val eligiblePrereqMet = matchingUnfound.filter { isPrerequisiteSatisfied(it, clues, npcAttitudeMap, examinedPois) }

        if (eligiblePrereqMet.isEmpty()) {
            return ClueEvaluation(eligibleClue = null, isPityTriggered = false)
        }

        // Rule 3: Pity Rule — after N turns with no reveal, next search/talk automatically succeeds
        if (turnsWithoutRevealInLocation >= pityThreshold) {
            return ClueEvaluation(eligibleClue = eligiblePrereqMet.first(), isPityTriggered = true)
        }

        // Rule 4: Normal roll success reveals clue
        if (isSearchOrTalkSuccess) {
            return ClueEvaluation(eligibleClue = eligiblePrereqMet.first(), isPityTriggered = false)
        }

        return ClueEvaluation(eligibleClue = null, isPityTriggered = false)
    }
}
