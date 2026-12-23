package com.dmgallery.campfire

data class EnemyTemplate(
    val name: String,
    val ac: Int,
    val hp: Int,
    val attackName: String,
    val attackBonus: Int,
    val damageExpr: String,
    val initMod: Int,
    val rangedAttackName: String = "",
    val rangedAttackBonus: Int = 0,
    val rangedDamageExpr: String = "",
    val rangedRangeSpaces: Int = 0,
    val speedSpaces: Int = 6,
    val bonusActionName: String = "",
    val role: String = "minion",
    val passivePerception: Int = 10
)

object EnemyTemplates {
    val ROLES = listOf("minion", "brute", "ranged", "fast", "tough", "elite")

    val TABLE = listOf(
        EnemyTemplate(
            "Goblin", 15, 7, "Scimitar", 4, "1d6+2 slashing", 2,
            rangedAttackName = "Shortbow", rangedAttackBonus = 4, rangedDamageExpr = "1d6+2 piercing", rangedRangeSpaces = 16,
            speedSpaces = 6, bonusActionName = "Nimble Escape",
            role = "minion"
        ),
        EnemyTemplate(
            "Skeleton", 13, 13, "Shortsword", 4, "1d6+2 piercing", 2,
            rangedAttackName = "Shortbow", rangedAttackBonus = 4, rangedDamageExpr = "1d6+2 piercing", rangedRangeSpaces = 16,
            speedSpaces = 6,
            role = "ranged"
        ),
        EnemyTemplate("Zombie", 8, 22, "Slam", 3, "1d6+1 bludgeoning", -2, speedSpaces = 4, role = "brute"),
        EnemyTemplate("Wolf", 13, 11, "Bite", 4, "2d4+2 piercing", 2, speedSpaces = 8, role = "fast"),
        EnemyTemplate(
            "Bandit", 12, 11, "Scimitar", 3, "1d6+1 slashing", 1,
            rangedAttackName = "Light Crossbow", rangedAttackBonus = 3, rangedDamageExpr = "1d8+1 piercing", rangedRangeSpaces = 16,
            speedSpaces = 6,
            role = "ranged"
        ),
        EnemyTemplate(
            "Orc", 13, 15, "Greataxe", 5, "1d12+3 slashing", 1,
            rangedAttackName = "Javelin", rangedAttackBonus = 5, rangedDamageExpr = "1d6+3 piercing", rangedRangeSpaces = 6,
            speedSpaces = 6, bonusActionName = "Aggressive",
            role = "brute"
        ),
        EnemyTemplate("Giant Rat", 12, 7, "Bite", 4, "1d4+2 piercing", 2, speedSpaces = 6, role = "minion"),
        EnemyTemplate(
            "Kobold", 12, 5, "Dagger", 4, "1d4+2 piercing", 2,
            rangedAttackName = "Sling", rangedAttackBonus = 4, rangedDamageExpr = "1d4+2 bludgeoning", rangedRangeSpaces = 6,
            speedSpaces = 6,
            role = "minion"
        ),
        EnemyTemplate("Cultist", 12, 9, "Scimitar", 3, "1d6+1 slashing", 1, speedSpaces = 6, role = "minion"),
        EnemyTemplate(
            "Guard", 16, 11, "Spear", 3, "1d6+1 piercing", 1,
            rangedAttackName = "Thrown Spear", rangedAttackBonus = 3, rangedDamageExpr = "1d6+1 piercing", rangedRangeSpaces = 4,
            speedSpaces = 6,
            role = "tough"
        ),
        EnemyTemplate(
            "Thug", 11, 32, "Mace", 4, "1d6+2 bludgeoning", 0,
            rangedAttackName = "Heavy Crossbow", rangedAttackBonus = 2, rangedDamageExpr = "1d10 piercing", rangedRangeSpaces = 10,
            speedSpaces = 6,
            role = "brute"
        ),
        EnemyTemplate("Commoner", 10, 4, "Club", 2, "1d4 bludgeoning", 0, speedSpaces = 6, role = "minion"),
        EnemyTemplate(
            "Ogre", 11, 59, "Greatclub", 6, "2d8+4 bludgeoning", -1,
            rangedAttackName = "Javelin", rangedAttackBonus = 6, rangedDamageExpr = "2d6+4 piercing", rangedRangeSpaces = 6,
            speedSpaces = 8,
            role = "elite"
        ),
        EnemyTemplate("Giant Spider", 14, 26, "Bite", 5, "1d8+3 piercing", 3, speedSpaces = 6, role = "fast"),
        EnemyTemplate(
            "Bugbear", 16, 27, "Morningstar", 4, "2d8+2 piercing", 2,
            rangedAttackName = "Javelin", rangedAttackBonus = 4, rangedDamageExpr = "2d6+2 piercing", rangedRangeSpaces = 6,
            speedSpaces = 6,
            role = "elite"
        ),
        EnemyTemplate(
            "Hobgoblin", 18, 11, "Longsword", 3, "1d8+1 slashing", 1,
            rangedAttackName = "Longbow", rangedAttackBonus = 3, rangedDamageExpr = "1d8+1 piercing", rangedRangeSpaces = 16,
            speedSpaces = 6,
            role = "tough"
        ),
        EnemyTemplate(
            "Gnoll", 15, 22, "Spear", 4, "1d6+2 piercing", 1,
            rangedAttackName = "Longbow", rangedAttackBonus = 3, rangedDamageExpr = "1d8+1 piercing", rangedRangeSpaces = 16,
            speedSpaces = 6,
            role = "tough"
        ),
        EnemyTemplate("Ghoul", 12, 22, "Claws", 4, "2d4+2 slashing", 2, speedSpaces = 6, role = "fast")
    )

    val DEFAULT_ROLE_NAMES: Map<String, List<String>> = mapOf(
        "minion" to listOf("Goblin", "Kobold", "Cultist"),
        "brute" to listOf("Orc", "Berserker"),
        "ranged" to listOf("Bandit", "Skeleton"),
        "fast" to listOf("Wolf", "Giant Spider"),
        "tough" to listOf("Guard", "Hobgoblin", "Gnoll"),
        "elite" to listOf("Bugbear", "Ogre")
    )

    fun templateForRole(role: String): EnemyTemplate {
        return when (role.lowercase().trim()) {
            "minion" -> TABLE.first { it.name == "Goblin" }
            "brute" -> TABLE.first { it.name == "Orc" }
            "ranged" -> TABLE.first { it.name == "Bandit" }
            "fast" -> TABLE.first { it.name == "Wolf" }
            "tough" -> TABLE.first { it.name == "Guard" }
            "elite" -> TABLE.first { it.name == "Bugbear" }
            else -> TABLE.first { it.name == "Guard" }
        }
    }

    fun inferNearestRole(query: String): String {
        val q = query.trim().lowercase()
        return when {
            Regex("\\b(archer|sniper|gunner|shooter|rifle\\w*|turret|drone|blaster|bow\\w*|crossbow\\w*|skiff|ranged|spitter|artillery|marksman|pistol\\w*)\\b").containsMatchIn(q) -> "ranged"
            Regex("\\b(boss|captain|commander|general|warlord|chief|elite|mech|tank|golem|juggernaut|champion|officer|alpha|knight|overlord)\\b").containsMatchIn(q) -> "elite"
            Regex("\\b(brute|heavy|berserker|hulk|brawler|bruiser|crusher|enforcer|ogre|giant|thug|boomer|wrecker|bulldozer|goliath)\\b").containsMatchIn(q) -> "brute"
            Regex("\\b(scout|runner|hound|stalker|leaper|raptor|interceptor|fast|skirmisher|viper|crawler|flanker|bike|spider|wolf|feral|prowler)\\b").containsMatchIn(q) -> "fast"
            Regex("\\b(guard|sentry|sentinel|trooper|soldier|warden|shield\\w*|armored|patrol|marine|veteran|defender|peacekeeper)\\b").containsMatchIn(q) -> "tough"
            else -> "minion"
        }
    }

    fun find(query: String): EnemyTemplate {
        val q = query.trim()
        if (q.isBlank()) {
            val tpl = templateForRole("minion")
            DndLogger.logTag("ALIAS_RESOLVE", "WARN: Blank enemy name resolved to role 'minion' -> '${tpl.name}'")
            return tpl
        }

        // 1. Resolve through active campaign skin alias -> role -> template
        val skinRole = CampaignAliasResolver.resolveEnemyRole(q)
        if (skinRole != null) {
            val tpl = templateForRole(skinRole)
            DndLogger.logTag("ALIAS_RESOLVE", "enemy '$q' -> role '$skinRole' -> template '${tpl.name}'")
            return tpl
        }

        val lower = q.lowercase()
        if (lower in ROLES) {
            return templateForRole(lower)
        }

        // 2. Match by exact name or plural/contains in EnemyTemplates.TABLE
        val exact = TABLE.firstOrNull { it.name.equals(lower, ignoreCase = true) }
        if (exact != null) return exact

        val singularQ = if (lower.endsWith("s") && lower.length > 3) lower.dropLast(1) else lower
        val match = TABLE.firstOrNull {
            val n = it.name.lowercase()
            n == singularQ || lower.contains(n) || n.contains(singularQ)
        }
        if (match != null) return match

        // 3. Unknown enemy name: infer nearest role and log warning (never falls through to generic "Enemy" club)
        val nearestRole = inferNearestRole(q)
        val fallbackTemplate = templateForRole(nearestRole)
        DndLogger.logTag(
            "ALIAS_RESOLVE",
            "WARN: Unknown enemy '$q' resolved to nearest role '$nearestRole' -> template '${fallbackTemplate.name}'"
        )
        return fallbackTemplate
    }
}
