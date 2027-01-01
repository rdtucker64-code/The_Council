package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*

/**
 * Generates 0 to 3 strictly Room-STATE-grounded, direction-aware numbered options —
 * or omits options entirely when no grounded choices apply. Free text input is always available.
 *
 * Guarantees (Phase A + Phase B):
 * - Never invents items, prices, NPCs, or exits outside [DmStateSnapshot].
 * - Never suggests entering/going to the current location.
 * - Excludes just-taken semantic actions (`snapshot.recentTakenActions`) in the current `sceneEpoch`.
 * - Surfaces Accept / Decline options when `OFFERED` quests are present at the current location.
 * - Direction-aware: ranks forward/unvisited exits ahead of the location the player just left;
 *   if only the previous location is reachable, explicitly labels it "Return to <PrevName>".
 */
object TurnOptionGenerator {

    private val NUMBERED_CHOICE_LINE = Regex("^\\s*\\d+[.)]\\s+\\S+")

    fun stripLlmNumberedChoices(text: String): String {
        val lines = text.lines()
        var cutIdx = lines.size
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
        val taken = snapshot.recentTakenActions

        // 0. If an OFFERED quest is on the table here, prioritize Accept / Decline choices!
        val firstOffered = snapshot.offeredQuestsHere.firstOrNull { (qid, _) ->
            "accept_quest:${qid.lowercase()}" !in taken && "decline_quest:${qid.lowercase()}" !in taken
        }
        if (firstOffered != null) {
            val (_, title) = firstOffered
            if (options.size < maxOptions) options.add("Accept $title.")
            if (options.size < maxOptions) options.add("Decline $title.")
        }

        fun npcAlreadyEngagedThisEpoch(npcId: String): Boolean {
            val low = npcId.lowercase()
            return "speak:$low" in taken || "ask_work:$low" in taken || "browse_shop:$low" in taken
        }

        // 1. Present NPC with an unoffered quest lead (exclude just-asked NPCs in this epoch)
        val leadNpc = snapshot.presentNpcs.firstOrNull { npc ->
            npc.hasQuestLead &&
                !npcAlreadyEngagedThisEpoch(npc.id) &&
                firstOffered == null
        }
        if (leadNpc != null && options.size < maxOptions) {
            options.add("Ask ${leadNpc.displayName} about available work.")
            usedNpcIds.add(leadNpc.id)
        }

        // 2. Unspoken non-merchant present NPC (ensures town merchants never crowd out story NPCs like River-Vein)
        val unspokenNonMerchantNpc = snapshot.presentNpcs.firstOrNull { npc ->
            npc.shopName.isBlank() &&
                npc.id !in usedNpcIds &&
                !npcAlreadyEngagedThisEpoch(npc.id)
        }
        if (unspokenNonMerchantNpc != null && options.size < maxOptions) {
            val promptVerb = if (unspokenNonMerchantNpc.attitudeScore <= -2) "Confront or apologize to" else "Speak with"
            options.add("$promptVerb ${unspokenNonMerchantNpc.displayName}.")
            usedNpcIds.add(unspokenNonMerchantNpc.id)
        }

        // 3. Present shopkeeper NPC (grounded in committed shop, NEVER browse if refusing service, skip just-engaged)
        val shopNpc = snapshot.presentNpcs.firstOrNull { npc ->
            npc.shopName.isNotBlank() &&
                !npc.refusesService &&
                npc.id !in usedNpcIds &&
                !npcAlreadyEngagedThisEpoch(npc.id)
        }
        if (shopNpc != null && options.size < maxOptions) {
            options.add("Browse ${shopNpc.shopName} with ${shopNpc.displayName}.")
            usedNpcIds.add(shopNpc.id)
        }

        // 4. Another unspoken present NPC (including hostile/service-refusing NPCs who remain talkable for confrontation/apology!)
        val otherNpc = snapshot.presentNpcs.firstOrNull { npc ->
            npc.id !in usedNpcIds &&
                !npcAlreadyEngagedThisEpoch(npc.id)
        }
        if (otherNpc != null && options.size < maxOptions) {
            val promptVerb = if (otherNpc.attitudeScore <= -2 || otherNpc.refusesService) "Confront or apologize to" else "Speak with"
            options.add("$promptVerb ${otherNpc.displayName}.")
            usedNpcIds.add(otherNpc.id)
        }

        // 4. Current-location concrete POI (exclude just-inspected POIs in this epoch)
        val firstPoi = snapshot.pois.firstOrNull { poi ->
            poi.isNotBlank() &&
                !poi.equals(snapshot.locationName, ignoreCase = true) &&
                "inspect:${poi.lowercase()}" !in taken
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
            .sortedBy { it.visited }
        val backExit = openExits.firstOrNull { it.isPreviousLocation }

        for (ex in forwardExits) {
            if (options.size >= maxOptions) break
            options.add("Head toward ${ex.name}.")
        }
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
