package com.dmgallery.campfire

data class ClassifiedAction(
    val requiresRoll: Boolean,
    val skill: String?,
    val difficulty: Difficulty,
    val isAttackIntent: Boolean,
    val isMovementIntent: Boolean,
    val targetId: String?
)

class ActionClassifier(
    private val modelProvider: (suspend (String) -> String)? = null
) {
    suspend fun classify(
        playerInput: String,
        currentLocationExits: List<Pair<String, String>>,
        presentNpcs: List<Pair<String, String>>,
        pois: List<String>
    ): ClassifiedAction {
        val cleanInput = playerInput.trim()
        if (cleanInput.isBlank()) {
            return ClassifiedAction(
                requiresRoll = false,
                skill = null,
                difficulty = Difficulty.EASY,
                isAttackIntent = false,
                isMovementIntent = false,
                targetId = null
            )
        }

        // 1. Attack detection
        val isAttack = AttackDetector.isAttackIntent(cleanInput)
        if (isAttack) {
            val npcName = AttackDetector.findTargetNpcName(cleanInput, presentNpcs.map { it.second }.joinToString(", "), presentNpcs.map { it.second })
            val matchedNpc = presentNpcs.firstOrNull { it.second.equals(npcName, ignoreCase = true) }
            return ClassifiedAction(
                requiresRoll = true,
                skill = "Athletics",
                difficulty = Difficulty.MEDIUM,
                isAttackIntent = true,
                isMovementIntent = false,
                targetId = matchedNpc?.first
            )
        }

        // 2. Movement detection
        val lowerInput = cleanInput.lowercase()
        val exitMatch = currentLocationExits.firstOrNull { exit ->
            lowerInput.contains("go to ${exit.second.lowercase()}") ||
            lowerInput.contains("head to ${exit.second.lowercase()}") ||
            lowerInput.contains("travel to ${exit.second.lowercase()}") ||
            lowerInput.contains(exit.second.lowercase())
        }
        if (exitMatch != null) {
            return ClassifiedAction(
                requiresRoll = false,
                skill = null,
                difficulty = Difficulty.EASY,
                isAttackIntent = false,
                isMovementIntent = true,
                targetId = exitMatch.first
            )
        }

        // 3. Skill resolution
        val resolvedSkill = SkillResolver.resolve(cleanInput)
        if (resolvedSkill != null) {
            val diff = when {
                lowerInput.contains("hard") || lowerInput.contains("carefully") -> Difficulty.HARD
                lowerInput.contains("quick") || lowerInput.contains("simple") -> Difficulty.EASY
                else -> Difficulty.MEDIUM
            }
            return ClassifiedAction(
                requiresRoll = true,
                skill = resolvedSkill,
                difficulty = diff,
                isAttackIntent = false,
                isMovementIntent = false,
                targetId = null
            )
        }

        // 4. Safe action fallback (talking or simple observation)
        val isSocial = lowerInput.contains("talk") || lowerInput.contains("ask") || lowerInput.contains("speak") || lowerInput.contains("say")
        if (isSocial) {
            val npcMatch = presentNpcs.firstOrNull { lowerInput.contains(it.second.lowercase()) }
            return ClassifiedAction(
                requiresRoll = false,
                skill = "Persuasion",
                difficulty = Difficulty.EASY,
                isAttackIntent = false,
                isMovementIntent = false,
                targetId = npcMatch?.first
            )
        }

        // 5. Tiny model provider fallback if available
        if (modelProvider != null) {
            try {
                val prompt = "Classify this D&D player action into [ROLL: Skill, Difficulty] or [SAFE]: \"$cleanInput\""
                val response = modelProvider.invoke(prompt)
                if (response.contains("[ROLL:", ignoreCase = true)) {
                    val skillPart = response.substringAfter("[ROLL:").substringBefore("]").trim()
                    val parts = skillPart.split(",")
                    val sk = parts.getOrNull(0)?.trim() ?: "Perception"
                    val diffStr = parts.getOrNull(1)?.trim() ?: "Medium"
                    val diff = Difficulty.parse(diffStr)
                    return ClassifiedAction(
                        requiresRoll = true,
                        skill = SkillResolver.resolve(sk) ?: "Perception",
                        difficulty = diff,
                        isAttackIntent = false,
                        isMovementIntent = false,
                        targetId = null
                    )
                }
            } catch (t: Throwable) {
                // Fallback on exception
            }
        }

        return ClassifiedAction(
            requiresRoll = false,
            skill = null,
            difficulty = Difficulty.MEDIUM,
            isAttackIntent = false,
            isMovementIntent = false,
            targetId = null
        )
    }
}
