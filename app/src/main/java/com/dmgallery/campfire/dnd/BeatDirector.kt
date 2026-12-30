package com.dmgallery.campfire

data class BeatNpc(
    val id: String,
    val name: String,
    val voiceArchetype: VoiceArchetype,
    val sampleLine: String,
    val attitudeWord: String,
    val roleHint: String = "",
    val publicKnows: List<String> = emptyList()
)

data class Beat(
    val playerAction: String,
    val mechanicalOutcome: String,
    val locationName: String,
    val locationDescription: String,
    val presentNpcs: List<BeatNpc>,
    val revealText: String?,        // Max 1 reveal per turn, if unlocked
    val worldClockEvent: String?,   // Max 1 clock event per turn
    val exits: List<String>,
    val pointsOfInterest: List<String>,
    val sceneGoal: String,
    val parentArcSummary: String = "",
    val crawlStatusLine: String = "",
    val recentWorldFacts: List<String> = emptyList(),
    val recentExchangeSummary: String = "",
    val includeLocationScenery: Boolean = true,
    val transfersThisTurn: List<String> = emptyList(),
    val pacingNudge: String? = null,
    val activeConversationNpcName: String? = null,
    val locationLayoutNotes: String = "",
    val locationEvents: List<String> = emptyList(),
    val visibleCluesAndItems: List<String> = emptyList(),
    val clockTimeText: String = "",
    val foundClueSummaries: List<String> = emptyList(),
    val evidenceProgress: String = "",
    val journalNotes: List<String> = emptyList(),
    val lockoutNotice: String = "",
    val allyBellActions: List<String> = emptyList(),
    val sceneMoodLine: String = "",
    val dmStateBlock: String = ""
)

object BeatDirector {

    fun assembleBeat(
        playerAction: String,
        outcome: String,
        locationName: String,
        locationDescription: String,
        presentNpcs: List<BeatNpc>,
        revealText: String?,
        worldClockEvent: String?,
        exits: List<String>,
        pois: List<String>,
        sceneGoal: String,
        parentArcSummary: String = "",
        crawlStatusLine: String = "",
        recentWorldFacts: List<String> = emptyList(),
        recentExchangeSummary: String = "",
        includeLocationScenery: Boolean = true,
        transfersThisTurn: List<String> = emptyList(),
        pacingNudge: String? = null,
        activeConversationNpcName: String? = null,
        locationLayoutNotes: String = "",
        locationEvents: List<String> = emptyList(),
        visibleCluesAndItems: List<String> = emptyList(),
        clockTimeText: String = "",
        foundClueSummaries: List<String> = emptyList(),
        evidenceProgress: String = "",
        journalNotes: List<String> = emptyList(),
        lockoutNotice: String = "",
        allyBellActions: List<String> = emptyList(),
        sceneMoodLine: String = "",
        dmStateBlock: String = ""
    ): Beat {
        return Beat(
            playerAction = playerAction,
            mechanicalOutcome = outcome,
            locationName = locationName,
            locationDescription = locationDescription,
            presentNpcs = presentNpcs,
            revealText = revealText,
            worldClockEvent = worldClockEvent,
            exits = exits,
            pointsOfInterest = pois,
            sceneGoal = sceneGoal,
            parentArcSummary = parentArcSummary,
            crawlStatusLine = crawlStatusLine,
            recentWorldFacts = recentWorldFacts,
            recentExchangeSummary = recentExchangeSummary,
            includeLocationScenery = includeLocationScenery,
            transfersThisTurn = transfersThisTurn,
            pacingNudge = pacingNudge,
            activeConversationNpcName = activeConversationNpcName,
            locationLayoutNotes = locationLayoutNotes,
            locationEvents = locationEvents,
            visibleCluesAndItems = visibleCluesAndItems,
            clockTimeText = clockTimeText,
            foundClueSummaries = foundClueSummaries,
            evidenceProgress = evidenceProgress,
            journalNotes = journalNotes,
            lockoutNotice = lockoutNotice,
            allyBellActions = allyBellActions,
            sceneMoodLine = sceneMoodLine,
            dmStateBlock = dmStateBlock
        )
    }
}
