package com.dmgallery.campfire

object PromptAssembler {

    fun buildNarratorSystemPrompt(tone: String, skin: CampaignSkin, canonHint: String = ""): String {
        val canonLine = if (canonHint.isNotBlank()) "\nWORLD CANON (honor tone, themes, and lore): $canonHint" else ""
        return """Second-person RPG narrator ("you"/"your"). Never write "the player". Tone: $tone.
2-3 short sentences of plain prose reacting directly to PLAYER ACTION.
Describe ONLY what is on the SCENE CARD and APP OUTCOME. Never invent items, clues, people, or places, never change items/money unless TRANSFERS is shown, and use Time as-is without inventing bell counts.
NEVER write spoken dialogue or quote words for any NPC in narration — describe only their posture, expression, or physical actions; all NPC speech happens in conversation mode.$canonLine"""
    }

    fun buildNarratorTurnPrompt(beat: Beat): String {
        val presentLine = if (beat.presentNpcs.isEmpty()) "None." else {
            beat.presentNpcs.joinToString(", ") { npc ->
                val hint = if (npc.roleHint.isNotBlank()) ", ${npc.roleHint}" else ""
                "${npc.name} (${npc.attitudeWord}$hint)"
            }
        }

        val arcLine = if (beat.parentArcSummary.isNotBlank()) "ARC: ${beat.parentArcSummary}\n" else ""
        val crawlLine = if (beat.crawlStatusLine.isNotBlank()) "CRAWL: ${beat.crawlStatusLine}\n" else ""
        val questLine = if (beat.sceneGoal.isNotBlank()) "CURRENT QUEST STEP: ${beat.sceneGoal}\n" else ""
        val evidenceLine = if (beat.evidenceProgress.isNotBlank()) "EVIDENCE: ${beat.evidenceProgress}\n" else ""
        val foundCluesLine = if (beat.foundClueSummaries.isNotEmpty()) {
            "FOUND CLUES: ${beat.foundClueSummaries.joinToString(" | ")}\n"
        } else ""
        val journalNotesLine = if (beat.journalNotes.isNotEmpty()) {
            "JOURNAL NOTES: ${beat.journalNotes.takeLast(4).joinToString(" | ")}\n"
        } else ""
        val lockoutLine = if (beat.lockoutNotice.isNotBlank()) "LOCKED AREAS: ${beat.lockoutNotice}\n" else ""
        val factsLine = if (beat.recentWorldFacts.isNotEmpty()) {
            "KNOWN FACTS: ${beat.recentWorldFacts.take(3).joinToString(" | ")}\n"
        } else ""
        val timeLine = if (beat.clockTimeText.isNotBlank()) "Time: ${beat.clockTimeText}\n" else ""
        val locHeader = if (beat.includeLocationScenery) {
            "Location: ${beat.locationName} — ${beat.locationDescription}"
        } else {
            "Location: ${beat.locationName}"
        }
        val layoutLine = if (beat.locationLayoutNotes.isNotBlank()) "\nLayout: ${beat.locationLayoutNotes}" else ""
        val locEventsLine = if (beat.locationEvents.isNotEmpty()) {
            "\nLOCATION EVENTS: ${beat.locationEvents.takeLast(3).joinToString(" | ")}"
        } else ""
        val visibleRecordsLine = if (beat.visibleCluesAndItems.isNotEmpty()) {
            "\nVISIBLE HERE: ${beat.visibleCluesAndItems.joinToString(" ; ")}"
        } else ""
        val poiLine = if (beat.pointsOfInterest.isNotEmpty()) {
            "\nNotable spots: ${beat.pointsOfInterest.joinToString(", ")}."
        } else ""
        val recentLine = if (beat.recentExchangeSummary.isNotBlank()) {
            "\nRecent:\n${beat.recentExchangeSummary}"
        } else ""

        val cleanOutcome = beat.mechanicalOutcome.trim()
        val outcomeLine = if (cleanOutcome.isNotBlank() &&
            !cleanOutcome.equals("Completed action.", ignoreCase = true) &&
            !cleanOutcome.equals("Action attempted.", ignoreCase = true)
        ) {
            "\nAPP OUTCOME: $cleanOutcome"
        } else ""
        val transfersLine = if (beat.transfersThisTurn.isNotEmpty()) {
            "\nTRANSFERS: ${beat.transfersThisTurn.joinToString(", ")}"
        } else ""
        val revealLine = if (!beat.revealText.isNullOrBlank()) "\nREVEAL NOW: ${beat.revealText}" else ""
        val nudgeLine = if (!beat.pacingNudge.isNullOrBlank()) "\nNUDGE: ${beat.pacingNudge}" else ""
        val allyBellLine = if (beat.allyBellActions.isNotEmpty()) {
            "\nALLY ACTIONS THIS BELL: ${beat.allyBellActions.joinToString(" | ")}"
        } else ""
        val clockLine = if (!beat.worldClockEvent.isNullOrBlank()) "\nWORLD EVENT: ${beat.worldClockEvent}" else ""

        val rawPrompt = """SCENE CARD:
$arcLine$crawlLine$questLine$evidenceLine$foundCluesLine$journalNotesLine$lockoutLine$factsLine$timeLine$locHeader$layoutLine$locEventsLine$visibleRecordsLine$poiLine
Present: $presentLine$recentLine

PLAYER ACTION: ${beat.playerAction}$outcomeLine$transfersLine$revealLine$nudgeLine$allyBellLine$clockLine"""

        return NestedArcGenerator.trimPromptToTokenBudget(rawPrompt, 550)
    }
}
