package com.dmgallery.campfire

object PromptAssembler {

    fun buildNarratorSystemPrompt(
        tone: String,
        skin: CampaignSkin,
        canonHint: String = "",
        includeChoices: Boolean = true
    ): String {
        val normalizedTone = tone.trim().ifBlank { "serious" }
        val toneDetail = when (normalizedTone.lowercase()) {
            "light" -> "light (witty, fun)"
            "absurd" -> "absurd (playfully silly)"
            "serious" -> "serious (grounded, tense)"
            else -> normalizedTone
        }
        val currency = skin.currencySingular.ifBlank { "gold" }
        val sampleEnemy = skin.enemyNames["minion"]?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: skin.enemyNames.values.flatten().firstOrNull { it.isNotBlank() }
            ?: ""
        val settingTerms = if (sampleEnemy.isNotBlank()) "$currency, $sampleEnemy." else "$currency."
        val canonLine = if (canonHint.isNotBlank()) "\nWORLD CANON (honor tone, themes, and lore): $canonHint" else ""
        val endingRule = if (includeChoices) {
            "Give NPCs posture or 1 brief line; end with 3 numbered choices (1., 2., 3.)."
        } else {
            "Give NPCs posture or 1 brief line; full dialogue stays in conversation mode."
        }
        return """Second-person RPG narrator ("you"/"your"). Tone: $toneDetail. Terms: $settingTerms
Write 3-5 concise sentences, plain prose (no markdown). On room entry, describe scene; on action, state attempt and result.
Ground every detail in SCENE CARD/APP OUTCOME; changes via TRANSFERS; quote Time.
$endingRule$canonLine"""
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
        val lockoutLine = if (beat.lockoutNotice.isNotBlank()) "LOCKED AREAS: ${beat.lockoutNotice}\n" else ""
        val mergedFacts = buildList {
            val seen = LinkedHashSet<String>()
            for (raw in beat.journalNotes + beat.recentWorldFacts.take(3)) {
                val cleaned = raw.trim()
                if (cleaned.isNotBlank() && seen.add(cleaned.lowercase())) {
                    add(cleaned)
                }
            }
        }
        val timeLine = if (beat.clockTimeText.isNotBlank()) "Time: ${beat.clockTimeText}\n" else ""
        val moodLine = if (beat.sceneMoodLine.isNotBlank()) "Mood: ${beat.sceneMoodLine}\n" else ""
        val locEventsLine = if (beat.locationEvents.isNotEmpty()) {
            "\nLOCATION EVENTS: ${beat.locationEvents.takeLast(3).joinToString(" | ")}"
        } else ""
        val visibleRecordsLine = if (beat.visibleCluesAndItems.isNotEmpty()) {
            "\nVISIBLE HERE: ${beat.visibleCluesAndItems.joinToString(" ; ")}"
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

        fun assemble(
            factsLimit: Int,
            includeRecent: Boolean,
            includePoi: Boolean,
            includeLayout: Boolean,
            includeScenery: Boolean
        ): String {
            val factsLine = if (mergedFacts.isNotEmpty() && factsLimit > 0) {
                "KNOWN FACTS: ${mergedFacts.take(factsLimit).joinToString(" | ")}\n"
            } else ""
            val locHeader = if (includeScenery && beat.includeLocationScenery) {
                "Location: ${beat.locationName} — ${beat.locationDescription}"
            } else {
                "Location: ${beat.locationName}"
            }
            val layoutLine = if (includeLayout && beat.locationLayoutNotes.isNotBlank()) "\nLayout: ${beat.locationLayoutNotes}" else ""
            val poiLine = if (includePoi && beat.pointsOfInterest.isNotEmpty()) {
                "\nNotable spots: ${beat.pointsOfInterest.joinToString(", ")}."
            } else ""
            val recentLine = if (includeRecent && beat.recentExchangeSummary.isNotBlank()) {
                "\nRecent:\n${beat.recentExchangeSummary}"
            } else ""
            return """SCENE CARD:
$arcLine$crawlLine$questLine$evidenceLine$foundCluesLine$lockoutLine$factsLine$timeLine$moodLine$locHeader$layoutLine$locEventsLine$visibleRecordsLine$poiLine
Present: $presentLine$recentLine

PLAYER ACTION: ${beat.playerAction}$outcomeLine$transfersLine$revealLine$nudgeLine$allyBellLine$clockLine"""
        }

        val maxBudget = 650
        val candidates = listOf(
            assemble(factsLimit = 5, includeRecent = true, includePoi = true, includeLayout = true, includeScenery = true),
            assemble(factsLimit = 4, includeRecent = false, includePoi = true, includeLayout = true, includeScenery = true),
            assemble(factsLimit = 3, includeRecent = false, includePoi = false, includeLayout = false, includeScenery = true),
            assemble(factsLimit = 2, includeRecent = false, includePoi = false, includeLayout = false, includeScenery = false),
            assemble(factsLimit = 0, includeRecent = false, includePoi = false, includeLayout = false, includeScenery = false)
        )
        for (c in candidates) {
            if (SentencePieceTokenEstimator.countTokens(c) <= maxBudget) return c
        }
        // Even if clues + action alone exceed the soft budget, never cut clue text or outcome mid-sentence.
        return candidates.last()
    }
}
