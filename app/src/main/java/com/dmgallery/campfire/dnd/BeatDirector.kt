package com.dmgallery.campfire

data class BeatNpc(
    val id: String,
    val name: String,
    val voiceArchetype: VoiceArchetype,
    val sampleLine: String,
    val attitudeWord: String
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
    val sceneGoal: String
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
        sceneGoal: String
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
            sceneGoal = sceneGoal
        )
    }
}
