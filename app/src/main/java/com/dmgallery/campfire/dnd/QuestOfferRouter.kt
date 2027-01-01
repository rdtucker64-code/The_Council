package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import org.json.JSONObject

/**
 * Unified Quest Offer / Accept / Decline Router (Phase B folded Phase A fix).
 *
 * Works identically from BOTH DM-chat (`TurnEngine`) and formal conversation (`NpcConversationEngine`):
 * - Asking about work/jobs promotes a present NPC's `LEAD` quest -> `OFFERED` (with `QUEST_OFFERED` event)
 *   and returns a guaranteed pitch line so narration never drops the job offer.
 * - Accepts an `OFFERED` quest -> `ACTIVE` (activates first step, records `QUEST_ACCEPTED`).
 * - Declines an `OFFERED` quest -> `LEAD` (sets 2-day cooldown in `questDeclinedUntilDay`, records `QUEST_DECLINED`).
 * - Handles ambiguity cleanly when multiple present NPCs hold leads and the player didn't name one.
 * - Never fires on hypothetical/negated questions ("what if I decline?").
 */
object QuestOfferRouter {

    enum class IntentKind {
        NONE,
        ASK_WORK,
        ACCEPT_OFFER,
        DECLINE_OFFER
    }

    data class RouteOutcome(
        val handled: Boolean,
        val intent: IntentKind = IntentKind.NONE,
        val quest: QuestEntity? = null,
        val giverNpc: NpcEntity? = null,
        val promotedLeadToOffered: Boolean = false,
        val accepted: Boolean = false,
        val declined: Boolean = false,
        val ambiguousCandidates: List<String> = emptyList(),
        val outcomeForNarrator: String = "",
        val guaranteedPitchLine: String = "",
        val semanticActionKey: String = "",
        val confirmationBadge: String = ""
    )

    private val ASK_WORK_REGEX = Regex(
        "\\b(ask(?:\\s+\\w+){0,3}\\s+about\\s+(?:available\\s+)?(?:work|jobs?|contracts?|bount(?:y|ies)|errands?|tasks?|leads?|trouble|favors?)|" +
            "any\\s+(?:work|jobs?|contracts?|bount(?:y|ies)|leads?|errands?|trouble)|" +
            "looking\\s+for\\s+(?:work|a\\s+job|jobs|contracts?|bount(?:y|ies))|" +
            "need\\s+(?:any\\s+)?(?:help|work|a\\s+hand)|" +
            "got\\s+(?:any\\s+)?(?:work|jobs?|contracts?)|" +
            "what\\s+(?:work|jobs?)\\s+(?:do\\s+you\\s+have|are\\s+available)|" +
            "how\\s+can\\s+i\\s+help|got\\s+a\\s+job)\\b",
        RegexOption.IGNORE_CASE
    )

    private val ACCEPT_OFFER_REGEX = Regex(
        "^(?:(?:yes|yeah|yep|sure|alright|all\\s+right|fine|ok|okay)[,!.\\s]+)?(?:i\\s+)?(?:accept|take\\s+(?:it|the\\s+(?:job|quest|offer|contract|bounty|task|mission))|agree(?:\\s+to)?|sign\\s+(?:on|me\\s+up)(?:\\s+for)?|i'?ll\\s+(?:take|do)\\s+(?:it|the\\s+(?:job|quest|offer|contract|bounty|task|mission))|count\\s+me\\s+in|i'?m\\s+in|deal\\b|agreed\\b)\\b|" +
            "\\b(accept\\s+(?:the\\s+)?(?:quest|job|offer|contract|bounty|task|mission)|i'?ll\\s+take\\s+the\\s+(?:job|contract|offer|quest|bounty)|count\\s+me\\s+in)\\b",
        RegexOption.IGNORE_CASE
    )

    private val DECLINE_OFFER_REGEX = Regex(
        "^(?:(?:no|nah|nope)[,!.\\s]+)?(?:i\\s+)?(?:decline|refuse|turn\\s+down|pass\\s+on|reject|i'?ll\\s+pass)\\b|" +
            "\\b(decline\\s+(?:the\\s+)?(?:quest|job|offer|contract|bounty|task|mission)|turn\\s+down\\s+(?:the\\s+)?(?:job|offer|quest|bounty)|not\\s+interested\\s+in\\s+(?:the\\s+)?(?:job|offer|quest|bounty))\\b",
        RegexOption.IGNORE_CASE
    )

    private val TRANSCRIPT_OFFER_DISCUSSION_REGEX = Regex(
        "\\b(job|work|contract|bounty|quest|offer|task|mission|errand|favor|hire|pay|reward|need\\s+(?:someone|help|a\\s+hand)|looking\\s+for\\s+someone)\\b",
        RegexOption.IGNORE_CASE
    )

    fun detectIntent(playerInput: String): IntentKind {
        val trimmed = playerInput.trim()
        if (trimmed.isBlank()) return IntentKind.NONE
        val isAsk = ASK_WORK_REGEX.containsMatchIn(trimmed)
        if (isAsk) {
            // Asking "any work?" naturally contains a question mark; only reject negations ("don't ask about work").
            val negatedAsk = Regex("\\b(don'?t|do\\s+not|won'?t|refuse\\s+to)\\s+ask\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(trimmed)
            if (!negatedAsk) return IntentKind.ASK_WORK
        }
        // Accept / decline must NOT trigger on questions/hypotheticals ("would you accept?", "what if I decline?")
        if (trimmed.contains("?") || Regex("\\b(what\\s+if|would\\s+you|should\\s+i|could\\s+i|might\\s+i|maybe\\s+i)\\b", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
            return IntentKind.NONE
        }
        val negatedDecline = Regex("\\b(don'?t|do\\s+not|won'?t|will\\s+not)\\s+(?:decline|refuse|turn\\s+down|reject)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(trimmed)
        if (!negatedDecline && DECLINE_OFFER_REGEX.containsMatchIn(trimmed)) {
            return IntentKind.DECLINE_OFFER
        }
        if (ACCEPT_OFFER_REGEX.containsMatchIn(trimmed)) {
            val negatedAccept = Regex("\\b(don'?t|do\\s+not|won'?t|will\\s+not|refuse\\s+to|not\\s+going\\s+to|never|can'?t|cannot)\\s+(?:accept|take|agree|do|sign)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(trimmed)
            if (!negatedAccept) return IntentKind.ACCEPT_OFFER
        }
        return IntentKind.NONE
    }

    private fun npcMentionedInText(npc: NpcEntity, text: String): Boolean =
        NpcNameMatcher.matchesText(npc.name, text)

    private fun questMentionedInText(quest: QuestEntity, text: String): Boolean {
        val low = text.lowercase()
        val title = quest.title.trim().lowercase()
        if (title.length >= 3 && low.contains(title)) return true
        val words = title.split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
        return words.size >= 2 && words.count { low.contains(it) } >= 2
    }

    suspend fun route(
        repo: StoryRepository,
        campaignId: String,
        playerInput: String,
        scopedNpcId: String? = null,
        recentTranscript: List<String> = emptyList()
    ): RouteOutcome {
        val intent = detectIntent(playerInput)
        if (intent == IntentKind.NONE) return RouteOutcome(handled = false)

        val state = repo.getState(campaignId) ?: return RouteOutcome(handled = false)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val curLocId = state.currentLocationId
        val allNpcs = repo.getNpcs(campaignId)
        val presentNpcs = allNpcs.filter {
            it.isPresentAndTalkable() &&
                (it.lastSeenLocationId == curLocId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == curLocId))
        }
        val presentById = presentNpcs.associateBy { it.id }
        val allQuests = repo.getQuests(campaignId)
        val allSteps = repo.getQuestSteps(campaignId)
        val declinedCooldowns = NestedFlagsCodec.getQuestDeclinedUntilDay(flagsObj)
        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)

        when (intent) {
            IntentKind.ASK_WORK -> {
                val candidateNpcs = if (!scopedNpcId.isNullOrBlank()) {
                    listOfNotNull(presentById[scopedNpcId])
                } else {
                    val named = presentNpcs.filter { npcMentionedInText(it, playerInput) }
                    named.ifEmpty { presentNpcs }
                }
                if (candidateNpcs.isEmpty()) return RouteOutcome(handled = false)

                // Collect LEAD and already-OFFERED quests anchored to candidate present NPCs (or current location if unassigned)
                val eligibleLeads = mutableListOf<Pair<QuestEntity, NpcEntity>>()
                val alreadyOffered = mutableListOf<Pair<QuestEntity, NpcEntity>>()
                val candidateIds = candidateNpcs.map { it.id }.toSet()

                for (q in allQuests) {
                    if (q.status.equals("WITHDRAWN", ignoreCase = true)) continue
                    val giver = presentById[q.giverNpcId]
                        ?: if (q.giverNpcId.isBlank() && candidateNpcs.size == 1 && (q.targetLocationId == curLocId || q.targetLocationId.isBlank())) {
                            candidateNpcs.first()
                        } else null
                    if (giver == null || giver.id !in candidateIds) continue
                    when {
                        q.status.equals("LEAD", ignoreCase = true) -> {
                            val coolUntil = declinedCooldowns[q.id] ?: 0
                            val explicitlyNamed = questMentionedInText(q, playerInput)
                            if (state.day >= coolUntil || explicitlyNamed) {
                                eligibleLeads.add(q to giver)
                            }
                        }
                        q.status.equals("OFFERED", ignoreCase = true) -> {
                            alreadyOffered.add(q to giver)
                        }
                    }
                }

                // Also check FactionSeasonState leads anchored to candidate NPCs if their quest is still LEAD
                for (season in seasons) {
                    if (season.status != SeasonStatus.ACTIVE || season.activeEpisodeId.isNotBlank()) continue
                    val giver = presentById[season.leadNpcId] ?: continue
                    if (giver.id !in candidateIds) continue
                    val seasonQuest = allQuests.firstOrNull { it.id == season.leadQuestId }
                    if (seasonQuest != null && seasonQuest.status.equals("LEAD", ignoreCase = true)) {
                        if (eligibleLeads.none { it.first.id == seasonQuest.id }) {
                            val coolUntil = declinedCooldowns[seasonQuest.id] ?: 0
                            if (state.day >= coolUntil || questMentionedInText(seasonQuest, playerInput)) {
                                eligibleLeads.add(seasonQuest to giver)
                            }
                        }
                    }
                }

                // Ambiguity check: multiple distinct NPCs present with leads and player didn't name one (outside scoped convo)
                if (scopedNpcId.isNullOrBlank()) {
                    val distinctLeadGivers = (eligibleLeads + alreadyOffered).map { it.second }.distinctBy { it.id }
                    if (distinctLeadGivers.size > 1 && presentNpcs.none { npcMentionedInText(it, playerInput) }) {
                        val names = distinctLeadGivers.map { it.name }
                        return RouteOutcome(
                            handled = true,
                            intent = IntentKind.ASK_WORK,
                            ambiguousCandidates = names,
                            outcomeForNarrator = "Both ${names.joinToString(" and ")} have work to discuss; ask which one you want to approach.",
                            semanticActionKey = "ask_work_ambiguous"
                        )
                    }
                }

                val chosenLead = eligibleLeads.firstOrNull { questMentionedInText(it.first, playerInput) }
                    ?: eligibleLeads.firstOrNull()
                if (chosenLead != null) {
                    val (quest, giver) = chosenLead
                    val promoted = repo.markQuestOffered(
                        campaignId = campaignId,
                        questId = quest.id,
                        offeredByNpcId = giver.id,
                        source = "NPC"
                    ) ?: quest
                    val firstStep = allSteps.filter { it.questId == promoted.id && it.idx >= 0 }
                        .minByOrNull { it.idx }
                    val detail = firstStep?.playerText?.ifBlank { firstStep.text }.orEmpty().trim()
                    val pitch = if (detail.isNotBlank()) {
                        "${giver.name} offers you '${promoted.title}': $detail"
                    } else {
                        "${giver.name} offers you '${promoted.title}'."
                    }
                    return RouteOutcome(
                        handled = true,
                        intent = IntentKind.ASK_WORK,
                        quest = promoted,
                        giverNpc = giver,
                        promotedLeadToOffered = true,
                        outcomeForNarrator = "Quest offered: $pitch (You can accept or decline '${promoted.title}'.)",
                        guaranteedPitchLine = pitch,
                        semanticActionKey = "ask_work:${giver.id}"
                    )
                }

                val existingOffer = alreadyOffered.firstOrNull { questMentionedInText(it.first, playerInput) }
                    ?: alreadyOffered.firstOrNull()
                if (existingOffer != null) {
                    val (quest, giver) = existingOffer
                    val firstStep = allSteps.filter { it.questId == quest.id && it.idx >= 0 }
                        .minByOrNull { it.idx }
                    val detail = firstStep?.playerText?.ifBlank { firstStep.text }.orEmpty().trim()
                    val pitch = if (detail.isNotBlank()) {
                        "${giver.name} reminds you of '${quest.title}': $detail"
                    } else {
                        "${giver.name} still has '${quest.title}' on the table."
                    }
                    return RouteOutcome(
                        handled = true,
                        intent = IntentKind.ASK_WORK,
                        quest = quest,
                        giverNpc = giver,
                        promotedLeadToOffered = false,
                        outcomeForNarrator = "$pitch (You can accept or decline '${quest.title}'.)",
                        guaranteedPitchLine = pitch,
                        semanticActionKey = "ask_work:${giver.id}"
                    )
                }

                // Amendment 4: No local lead on candidate NPCs -> never promote another NPC's LEAD to OFFERED,
                // but provide a knowledge-grounded referral (never Room omniscience, never leaking hidden/secret/dead/undiscovered/unreachable givers).
                val askedNpc = if (candidateNpcs.size == 1) candidateNpcs.first() else {
                    NpcNameMatcher.findBestMatch(playerInput, candidateNpcs) ?: candidateNpcs.firstOrNull()
                }
                val askedName = askedNpc?.name ?: "No one here"
                val allLocs = repo.getLocations(campaignId).associateBy { it.id }
                val allEdges = repo.getEdges(campaignId).filter { !it.hidden && !it.locked }
                val reachableFromHere = allEdges
                    .filter { it.fromId == curLocId || it.toId == curLocId }
                    .map { if (it.fromId == curLocId) it.toId else it.fromId }
                    .toSet()
                val curLocObj = allLocs[curLocId]
                val curRegion = curLocObj?.region.orEmpty()
                val npcById = allNpcs.associateBy { it.id }

                data class SafeLeadReferral(val giver: NpcEntity?, val locName: String, val priority: Int)
                val referrals = mutableListOf<SafeLeadReferral>()
                for (q in allQuests) {
                    if (!q.status.equals("LEAD", ignoreCase = true) && !q.status.equals("OFFERED", ignoreCase = true)) continue
                    if (q.status.equals("WITHDRAWN", ignoreCase = true)) continue
                    val coolUntil = declinedCooldowns[q.id] ?: 0
                    if (q.status.equals("LEAD", ignoreCase = true) && state.day < coolUntil) continue

                    val giver = q.giverNpcId.takeIf { it.isNotBlank() }?.let { npcById[it] }
                    if (giver != null) {
                        if (giver.id in candidateIds) continue
                        if (repo.isHiddenOrSecretSceneNpc(giver)) continue
                        if (!giver.status.equals("ALIVE", ignoreCase = true)) continue
                        val gLocId = giver.lastSeenLocationId.ifBlank { giver.homeLocationId }
                        val gLoc = allLocs[gLocId]
                        val playerKnowsGiver = giver.metState.equals("MET", ignoreCase = true) || giver.metState.equals("HEARD_OF", ignoreCase = true)
                        val samePlaceOrSettlement = (gLocId.isNotBlank() && gLocId == curLocId) ||
                            (askedNpc != null && askedNpc.settlementId.isNotBlank() && askedNpc.settlementId == giver.settlementId)
                        val sharedFaction = askedNpc != null && askedNpc.factionId.isNotBlank() && askedNpc.factionId == giver.factionId
                        val reachablePublicPlace = gLoc != null && (gLoc.id in reachableFromHere) && (gLoc.visited || (curRegion.isNotBlank() && gLoc.region.equals(curRegion, ignoreCase = true)))
                        if (playerKnowsGiver || samePlaceOrSettlement || sharedFaction || reachablePublicPlace) {
                            val prio = when {
                                samePlaceOrSettlement -> 1
                                playerKnowsGiver -> 2
                                sharedFaction -> 3
                                else -> 4
                            }
                            referrals.add(SafeLeadReferral(giver, gLoc?.name.orEmpty(), prio))
                        } else if (gLoc != null && gLoc.id in reachableFromHere) {
                            // Reachable place exists, but giver is unknown -> place-level rumor only, never name undiscovered giver
                            referrals.add(SafeLeadReferral(null, gLoc.name, 5))
                        }
                    } else if (q.targetLocationId.isNotBlank() && q.targetLocationId in reachableFromHere) {
                        allLocs[q.targetLocationId]?.let { tLoc ->
                            referrals.add(SafeLeadReferral(null, tLoc.name, 5))
                        }
                    }
                }

                val bestRef = referrals.minByOrNull { it.priority }
                val referralText = when {
                    bestRef?.giver != null && bestRef.locName.isNotBlank() && bestRef.giver.lastSeenLocationId != curLocId ->
                        "$askedName has no work to offer you right now, but suggests checking with ${bestRef.giver.name} at ${bestRef.locName} if you're looking for work."
                    bestRef?.giver != null ->
                        "$askedName has no work to offer you right now, but suggests speaking with ${bestRef.giver.name} about available work."
                    bestRef != null && bestRef.locName.isNotBlank() ->
                        "$askedName has no work to offer you right now, though rumor has it folks around ${bestRef.locName} might need a hand."
                    else ->
                        "$askedName has no work to offer you right now."
                }
                return RouteOutcome(
                    handled = true,
                    intent = IntentKind.ASK_WORK,
                    giverNpc = askedNpc,
                    promotedLeadToOffered = false,
                    outcomeForNarrator = referralText,
                    semanticActionKey = askedNpc?.let { "ask_work:${it.id.lowercase()}" } ?: "ask_work:none"
                )
            }

            IntentKind.ACCEPT_OFFER -> {
                val offered = allQuests.filter { it.status.equals("OFFERED", ignoreCase = true) }
                val scopedOffered = if (!scopedNpcId.isNullOrBlank()) {
                    offered.filter {
                        it.giverNpcId == scopedNpcId ||
                            (it.giverNpcId.isBlank() && presentNpcs.size == 1 && (it.targetLocationId == curLocId || it.targetLocationId.isBlank()))
                    }
                } else {
                    val byTitle = offered.filter { questMentionedInText(it, playerInput) }
                    val byGiverHere = offered.filter { it.giverNpcId in presentById || it.targetLocationId == curLocId }
                    when {
                        byTitle.isNotEmpty() -> byTitle
                        byGiverHere.isNotEmpty() -> byGiverHere
                        offered.size == 1 -> offered
                        else -> emptyList()
                    }
                }

                // Amendment 3: in-dialog LEAD -> OFFERED -> ACTIVE ONLY when:
                // - single eligible lead from that scoped NPC
                // - explicit job/offer discussion in recentTranscript (NPC spoke about a job/offer/quest)
                // - no question/negation/hypothetical (already enforced by detectIntent)
                if (scopedOffered.isEmpty() && !scopedNpcId.isNullOrBlank()) {
                    val giver = presentById[scopedNpcId]
                    if (giver != null) {
                        val eligibleLeads = allQuests.filter { q ->
                            q.status.equals("LEAD", ignoreCase = true) &&
                                (q.giverNpcId == scopedNpcId ||
                                    (q.giverNpcId.isBlank() && presentNpcs.size == 1 && (q.targetLocationId == curLocId || q.targetLocationId.isBlank()))) &&
                                (state.day >= (declinedCooldowns[q.id] ?: 0) || questMentionedInText(q, playerInput))
                        }
                        val npcLines = recentTranscript.filter { line ->
                            !line.startsWith("Player:", ignoreCase = true) && !line.startsWith("You:", ignoreCase = true)
                        }
                        val transcriptHasOfferDiscussion = npcLines.any { line ->
                            TRANSCRIPT_OFFER_DISCUSSION_REGEX.containsMatchIn(line) ||
                                eligibleLeads.any { q -> questMentionedInText(q, line) }
                        }
                        if (eligibleLeads.size > 1 && eligibleLeads.none { questMentionedInText(it, playerInput) }) {
                            val titles = eligibleLeads.map { it.title }
                            return RouteOutcome(
                                handled = true,
                                intent = IntentKind.ACCEPT_OFFER,
                                ambiguousCandidates = titles,
                                outcomeForNarrator = "${giver.name} has multiple leads (${titles.joinToString(", ")}); name which one you accept."
                            )
                        }
                        if (eligibleLeads.size == 1 && transcriptHasOfferDiscussion) {
                            val leadQuest = eligibleLeads.single()
                            repo.markQuestOffered(
                                campaignId = campaignId,
                                questId = leadQuest.id,
                                offeredByNpcId = giver.id,
                                source = "NPC_CONVERSATION"
                            )
                            val acceptedQuest = repo.acceptOfferedQuest(campaignId, leadQuest.id)
                                ?: return RouteOutcome(handled = false)
                            return RouteOutcome(
                                handled = true,
                                intent = IntentKind.ACCEPT_OFFER,
                                quest = acceptedQuest,
                                giverNpc = giver,
                                promotedLeadToOffered = true,
                                accepted = true,
                                outcomeForNarrator = "Accepted quest '${acceptedQuest.title}'. It is now active in your journal.",
                                semanticActionKey = "accept_quest:${acceptedQuest.id}",
                                confirmationBadge = "[Quest Accepted: ${acceptedQuest.title} — Active in Journal]"
                            )
                        }
                    }
                    return RouteOutcome(handled = false)
                }

                if (scopedOffered.isEmpty()) return RouteOutcome(handled = false)
                if (scopedOffered.size > 1 && scopedOffered.none { questMentionedInText(it, playerInput) }) {
                    val titles = scopedOffered.map { it.title }
                    return RouteOutcome(
                        handled = true,
                        intent = IntentKind.ACCEPT_OFFER,
                        ambiguousCandidates = titles,
                        outcomeForNarrator = "You have multiple offered jobs (${titles.joinToString(", ")}); name which one you accept."
                    )
                }
                val targetQuest = scopedOffered.firstOrNull { questMentionedInText(it, playerInput) } ?: scopedOffered.first()
                val giver = allNpcs.firstOrNull { it.id == targetQuest.giverNpcId }
                val acceptedQuest = repo.acceptOfferedQuest(campaignId, targetQuest.id) ?: return RouteOutcome(handled = false)
                return RouteOutcome(
                    handled = true,
                    intent = IntentKind.ACCEPT_OFFER,
                    quest = acceptedQuest,
                    giverNpc = giver,
                    accepted = true,
                    outcomeForNarrator = "Accepted quest '${acceptedQuest.title}'. It is now active in your journal.",
                    semanticActionKey = "accept_quest:${acceptedQuest.id}",
                    confirmationBadge = "[Quest Accepted: ${acceptedQuest.title} — Active in Journal]"
                )
            }

            IntentKind.DECLINE_OFFER -> {
                val offered = allQuests.filter { it.status.equals("OFFERED", ignoreCase = true) }
                if (offered.isEmpty()) return RouteOutcome(handled = false)
                val scopedOffered = if (!scopedNpcId.isNullOrBlank()) {
                    offered.filter {
                        it.giverNpcId == scopedNpcId ||
                            (it.giverNpcId.isBlank() && presentNpcs.size == 1 && (it.targetLocationId == curLocId || it.targetLocationId.isBlank()))
                    }
                } else {
                    val byTitle = offered.filter { questMentionedInText(it, playerInput) }
                    val byGiverHere = offered.filter { it.giverNpcId in presentById || it.targetLocationId == curLocId }
                    when {
                        byTitle.isNotEmpty() -> byTitle
                        byGiverHere.isNotEmpty() -> byGiverHere
                        offered.size == 1 -> offered
                        else -> emptyList()
                    }
                }
                if (scopedOffered.isEmpty()) return RouteOutcome(handled = false)
                if (scopedOffered.size > 1 && scopedOffered.none { questMentionedInText(it, playerInput) }) {
                    val titles = scopedOffered.map { it.title }
                    return RouteOutcome(
                        handled = true,
                        intent = IntentKind.DECLINE_OFFER,
                        ambiguousCandidates = titles,
                        outcomeForNarrator = "You have multiple offered jobs (${titles.joinToString(", ")}); name which one you decline."
                    )
                }
                val targetQuest = scopedOffered.firstOrNull { questMentionedInText(it, playerInput) } ?: scopedOffered.first()
                val giver = allNpcs.firstOrNull { it.id == targetQuest.giverNpcId }
                val declinedQuest = repo.declineOfferedQuest(campaignId, targetQuest.id) ?: return RouteOutcome(handled = false)
                return RouteOutcome(
                    handled = true,
                    intent = IntentKind.DECLINE_OFFER,
                    quest = declinedQuest,
                    giverNpc = giver,
                    declined = true,
                    outcomeForNarrator = "Declined '${declinedQuest.title}'. ${giver?.name ?: "The giver"} sets the offer aside for now.",
                    semanticActionKey = "decline_quest:${declinedQuest.id}",
                    confirmationBadge = "[Quest Declined: ${declinedQuest.title}]"
                )
            }

            IntentKind.NONE -> return RouteOutcome(handled = false)
        }
    }
}
