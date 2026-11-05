package com.dmgallery.campfire

sealed class AppOptionAction {
    data class Move(val targetLocationId: String, val locationName: String) : AppOptionAction()
    data class Talk(val npcId: String, val npcName: String) : AppOptionAction()
    data class Examine(val poiText: String) : AppOptionAction()
    data class SkillCheck(val skill: String, val difficulty: Difficulty, val intent: String) : AppOptionAction()
    data class SafeAction(val description: String) : AppOptionAction()
}

data class StructuredAppOption(
    val text: String,
    val skill: String?,
    val difficulty: Difficulty?,
    val action: AppOptionAction
)

object AppOptionGenerator {

    fun generateOptions(
        currentLocationExits: List<Pair<String, String>>, // id to name
        unexaminedPois: List<String>,
        presentNpcs: List<Pair<String, String>>,           // id to name
        currentQuestStepGoal: String,
        hasEligibleClueHere: Boolean,
        previousTurnOptions: List<StructuredAppOption> = emptyList()
    ): List<StructuredAppOption> {

        val resultOptions = mutableListOf<StructuredAppOption>()
        val previousTexts = previousTurnOptions.map { it.text.trim().lowercase() }.toSet()

        // 1. Safe Non-Roll Option (Move or Talk or Safe Action)
        val moveExit = currentLocationExits.firstOrNull()
        if (moveExit != null) {
            val text = "Head to ${moveExit.second}."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, null, null, AppOptionAction.Move(moveExit.first, moveExit.second)))
            }
        }

        if (resultOptions.isEmpty() && presentNpcs.isNotEmpty()) {
            val npc = presentNpcs.first()
            val text = "Speak with ${npc.second}."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, null, null, AppOptionAction.Talk(npc.first, npc.second)))
            }
        }

        if (resultOptions.isEmpty()) {
            val text = "Assess your surroundings carefully."
            resultOptions.add(StructuredAppOption(text, null, null, AppOptionAction.SafeAction("Assess surroundings")))
        }

        // 2. Quest Step / POI Interaction Option
        val poi = unexaminedPois.firstOrNull()
        if (poi != null && (hasEligibleClueHere || unexaminedPois.isNotEmpty())) {
            val text = "Examine $poi."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, "Investigation", Difficulty.MEDIUM, AppOptionAction.Examine(poi)))
            }
        } else if (hasEligibleClueHere) {
            val text = "Search the area for hidden details."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, "Perception", Difficulty.MEDIUM, AppOptionAction.SkillCheck("Perception", Difficulty.MEDIUM, "search_area")))
            }
        } else if (currentQuestStepGoal.isNotBlank()) {
            val text = "Pursue objective: $currentQuestStepGoal."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, "Athletics", Difficulty.MEDIUM, AppOptionAction.SkillCheck("Athletics", Difficulty.MEDIUM, "quest_step")))
            }
        }

        if (resultOptions.size < 2 && currentLocationExits.size > 1) {
            val secondExit = currentLocationExits[1]
            val text = "Travel towards ${secondExit.second}."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, null, null, AppOptionAction.Move(secondExit.first, secondExit.second)))
            }
        }

        // 3. Social / Skill Option
        val remainingNpc = presentNpcs.firstOrNull { npc -> resultOptions.none { it.action is AppOptionAction.Talk && (it.action as AppOptionAction.Talk).npcId == npc.first } }
        if (remainingNpc != null) {
            val text = "Question ${remainingNpc.second} about recent events."
            if (text.lowercase() !in previousTexts) {
                resultOptions.add(StructuredAppOption(text, "Persuasion", Difficulty.MEDIUM, AppOptionAction.Talk(remainingNpc.first, remainingNpc.second)))
            }
        }

        // Fill remaining options up to 3 if needed
        if (resultOptions.size < 3) {
            val backupOptions = listOf(
                StructuredAppOption("Keep a watchful eye on the area.", null, null, AppOptionAction.SafeAction("Watchful eye")),
                StructuredAppOption("Prepare your gear for what lies ahead.", null, null, AppOptionAction.SafeAction("Prepare gear")),
                StructuredAppOption("Review your map and notes.", null, null, AppOptionAction.SafeAction("Review notes"))
            )
            for (opt in backupOptions) {
                if (resultOptions.size >= 3) break
                if (opt.text.lowercase() !in previousTexts && resultOptions.none { it.text == opt.text }) {
                    resultOptions.add(opt)
                }
            }
        }

        return resultOptions.take(3)
    }
}
