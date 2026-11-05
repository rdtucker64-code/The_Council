package com.dmgallery.campfire

object PromptAssembler {

    fun buildNarratorSystemPrompt(tone: String, skin: CampaignSkin): String {
        val currency = "${skin.currencySingular} and ${skin.currencyPlural}"
        val enemies = skin.allEnemyNamesFlat().ifEmpty { listOf("Guard", "Cultist", "Bandit", "Thug") }.joinToString(", ")

        return """You are the narrator for a solo D&D campaign.
TONE: $tone
SETTING VOCABULARY: Currency is $currency. Known enemies: $enemies.

INSTRUCTIONS:
1. Write 1 to 2 short paragraphs of atmospheric, grounded narration describing what happens in this scene.
2. Character sample lines show each character's voice style and speaking tone. Do NOT quote sample lines verbatim. Speak naturally in that character's voice.
3. Use ONLY the character and place names provided in the turn beat. Never introduce new names, new places, or new clues.
4. Describe outcomes plainly. Do NOT output numbered options, bracketed tags, [ENCOUNTER:] tags, dice rolls, or stats.

FORMAT: Output plain narrative text only."""
    }

    fun buildNarratorTurnPrompt(beat: Beat, options: List<StructuredAppOption>): String {
        val npcBlock = if (beat.presentNpcs.isEmpty()) "None present." else {
            beat.presentNpcs.joinToString("\n") { npc ->
                "- ${npc.name} (${npc.attitudeWord}): Voice style '${npc.voiceArchetype.label}' (e.g. \"${npc.sampleLine}\")"
            }
        }

        val revealLine = if (!beat.revealText.isNullOrBlank()) "\nREVEAL NOW: ${beat.revealText}" else ""
        val clockLine = if (!beat.worldClockEvent.isNullOrBlank()) "\nWORLD EVENT: ${beat.worldClockEvent}" else ""
        val exitLine = if (beat.exits.isNotEmpty()) "Exits: ${beat.exits.joinToString(", ")}." else ""
        val poiLine = if (beat.pointsOfInterest.isNotEmpty()) "Points of interest: ${beat.pointsOfInterest.joinToString("; ")}." else ""

        val optionsBlock = options.mapIndexed { idx, opt ->
            val bracket = if (opt.skill != null && opt.difficulty != null) "[${opt.skill}, ${opt.difficulty.name.replace('_', ' ')}] " else ""
            "${idx + 1}. $bracket${opt.text}"
        }.joinToString("\n")

        return """=== CURRENT SCENE BEAT ===
LOCATION: ${beat.locationName} — ${beat.locationDescription}
$exitLine
$poiLine
PRESENT CHARACTERS:
$npcBlock
$revealLine$clockLine
SCENE GOAL: ${beat.sceneGoal}

PLAYER ACTION: ${beat.playerAction}
MECHANICAL OUTCOME: ${beat.mechanicalOutcome}

Write 1-2 paragraphs narrating this turn. Afterwards, append these exact pre-built options word-for-word:

$optionsBlock"""
    }
}
