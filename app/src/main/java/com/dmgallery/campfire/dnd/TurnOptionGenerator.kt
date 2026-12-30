package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*

/**
 * Generates 0 to 3 strictly Room-STATE-grounded, direction-aware numbered options —
 * or omits options entirely when no grounded choices apply. Free text input is always available.
 *
 * Guarantees:
 * - Never invents items, prices, NPCs, or exits outside [DmStateSnapshot].
 * - Never suggests entering/going to the current location.
 * - Direction-aware: ranks forward/unvisited exits ahead of the location the player just left;
 *   if only the previous location is reachable, explicitly labels it "Return to <PrevName>".
 */
object TurnOptionGenerator {

    private val NUMBERED_CHOICE_LINE = Regex("^\\s*\\d+[.)]\\s+\\S+")

    fun stripLlmNumberedChoices(text: String): String {
        val lines = text.lines()
        var cutIdx = lines.size
        // Trim any trailing block of numbered choices (2+ consecutive numbered lines at the tail)
        var i = lines.lastIndex
        var trailingCount = 0
        while (i >= 0) {
            val trimmed = lines[i].trim()
            if (trimmed.isBlank()) {
                if (trailingCount >= 2) cutIdx = i
                i--
                continue
            }
            if (NUMBERED_CHOICE_LINE.containsMatchIn(trimmed)) {
                trailingCount++
                cutIdx = i
                i--
            } else {
                break
            }
        }
        return if (trailingCount >= 2) {
            lines.take(cutIdx).joinToString("\n").trimEnd()
        } else {
            text.trim()
        }
    }

    fun generate(snapshot: DmStateSnapshot, maxOptions: Int = 3): List<String> {
        if (maxOptions <= 0) return emptyList()
        val options = mutableListOf<String>()
        val usedNpcIds = mutableSetOf<String>()

        // 1. Present NPC with an unoffered/offered quest lead first
        val leadNpc = snapshot.presentNpcs.firstOrNull { it.hasQuestLead }
        if (leadNpc != null && options.size < maxOptions) {
            options.add("Ask ${leadNpc.displayName} about available work.")
            usedNpcIds.add(leadNpc.id)
        }

        // 2. Present shopkeeper NPC (grounded in committed shop)
        val shopNpc = snapshot.presentNpcs.firstOrNull { it.shopName.isNotBlank() && it.id !in usedNpcIds }
        if (shopNpc != null && options.size < maxOptions) {
            options.add("Browse ${shopNpc.shopName} with ${shopNpc.displayName}.")
            usedNpcIds.add(shopNpc.id)
        }

        // 3. Another present NPC to speak with
        val otherNpc = snapshot.presentNpcs.firstOrNull { it.id !in usedNpcIds }
        if (otherNpc != null && options.size < maxOptions) {
            options.add("Speak with ${otherNpc.displayName}.")
            usedNpcIds.add(otherNpc.id)
        }

        // 4. Current-location concrete POI (only if present in Room state)
        val firstPoi = snapshot.pois.firstOrNull { poi ->
            poi.isNotBlank() && !poi.equals(snapshot.locationName, ignoreCase = true)
        }
        if (firstPoi != null && options.size < maxOptions) {
            options.add("Inspect $firstPoi.")
        }

        // 5. Direction-aware exits: NEVER current location; prioritize forward / unvisited exits over backtracking
        val openExits = snapshot.exits.filter { ex ->
            !ex.locked &&
                ex.locationId != snapshot.locationId &&
                !ex.name.equals(snapshot.locationName, ignoreCase = true)
        }
        val forwardExits = openExits
            .filter { !it.isPreviousLocation }
            .sortedBy { it.visited } // unvisited forward exits first
        val backExit = openExits.firstOrNull { it.isPreviousLocation }

        for (ex in forwardExits) {
            if (options.size >= maxOptions) break
            options.add("Head toward ${ex.name}.")
        }
        // Only offer returning to previousLocationId if we have room AND either no forward exits exist or fewer than 2 options exist
        if (backExit != null && options.size < maxOptions && (forwardExits.isEmpty() || options.size < 2)) {
            options.add("Return to ${backExit.name}.")
        }

        return options.distinct().take(maxOptions)
    }

    fun formatBlock(options: List<String>): String {
        if (options.isEmpty()) return ""
        return options.mapIndexed { idx, opt -> "${idx + 1}. $opt" }.joinToString("\n")
    }

    fun appendStateGroundedOptions(narrative: String, snapshot: DmStateSnapshot): String {
        val body = stripLlmNumberedChoices(narrative).trim()
        if (body.isBlank()) return body
        val opts = generate(snapshot)
        if (opts.isEmpty()) return body
        return "$body\n\n${formatBlock(opts)}"
    }
}
