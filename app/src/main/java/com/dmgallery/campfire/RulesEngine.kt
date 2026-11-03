package com.dmgallery.campfire

import kotlin.random.Random

enum class RollType { CHECK, SAVE, ATTACK }

data class RollContext(
    val rollType: RollType,
    val label: String,
    val attackerSheet: CharacterSheet? = null,
    val targetEnemy: Enemy? = null,
    val attackerConditions: List<ActiveCondition> = emptyList(),
    val targetConditions: List<ActiveCondition> = emptyList(),
    val isMelee: Boolean = false,
    val isRanged: Boolean = false,
    val hasAdjacentEnemy: Boolean = false,
    val weaponName: String = "",
    val sourceName: String = ""
)

data class AdvantageResolution(
    val advantageReasons: List<String>,
    val disadvantageReasons: List<String>,
    val finalMode: RollMode,
    val rulesApplied: List<String>
)

object RulesEngine {

    fun resolveRollAdvantage(ctx: RollContext): AdvantageResolution {
        val adv = mutableListOf<String>()
        val dis = mutableListOf<String>()

        val atkCondNames = ctx.attackerConditions.map { it.name.lowercase() }
        val tgtCondNames = ctx.targetConditions.map { it.name.lowercase() }
        val labelLower = ctx.label.lowercase()

        // 1. Attacker Conditions
        if (ctx.rollType == RollType.ATTACK) {
            if (atkCondNames.contains("poisoned")) dis.add("Attacker is poisoned")
            if (atkCondNames.contains("frightened")) dis.add("Attacker is frightened")
            if (atkCondNames.contains("restrained")) dis.add("Attacker is restrained")
            if (atkCondNames.contains("prone")) dis.add("Attacker is prone")
            if (atkCondNames.contains("invisible")) adv.add("Attacker is invisible")
            if (atkCondNames.contains("hidden")) adv.add("Attacker is hidden")

            // Target Conditions vs Attack
            if (tgtCondNames.contains("prone")) {
                if (ctx.isMelee) adv.add("Target is prone (melee)")
                if (ctx.isRanged) dis.add("Target is prone (ranged)")
            }
            if (tgtCondNames.any { it in setOf("restrained", "blinded", "stunned", "paralyzed", "unconscious") }) {
                val found = tgtCondNames.first { it in setOf("restrained", "blinded", "stunned", "paralyzed", "unconscious") }
                adv.add("Target is $found")
            }
            if (tgtCondNames.contains("invisible")) dis.add("Target is invisible")

            if (ctx.isRanged && ctx.hasAdjacentEnemy) {
                dis.add("Ranged attack with enemy in melee")
            }
        }

        // 2. Ability Checks
        if (ctx.rollType == RollType.CHECK) {
            if (atkCondNames.contains("poisoned")) dis.add("Poisoned")
            if (atkCondNames.contains("frightened")) dis.add("Frightened")
            if (atkCondNames.contains("blinded") && labelLower.contains("perception")) {
                dis.add("Blinded (sight Perception)")
            }
        }

        // 3. Saving Throws
        if (ctx.rollType == RollType.SAVE) {
            if (atkCondNames.contains("restrained") && (labelLower.contains("dex") || labelLower.contains("dexterity"))) {
                dis.add("Restrained (DEX save)")
            }
        }

        val mode = when {
            adv.isNotEmpty() && dis.isNotEmpty() -> RollMode.NORMAL
            adv.isNotEmpty() -> RollMode.ADVANTAGE
            dis.isNotEmpty() -> RollMode.DISADVANTAGE
            else -> RollMode.NORMAL
        }

        val rules = mutableListOf<String>()
        adv.forEach { rules.add("Advantage: $it") }
        dis.forEach { rules.add("Disadvantage: $it") }
        if (adv.isNotEmpty() && dis.isNotEmpty()) {
            rules.add("Advantage and Disadvantage canceled to Normal")
        }

        return AdvantageResolution(adv, dis, mode, rules)
    }

    fun autoFailsSave(conditions: List<ActiveCondition>, saveLabel: String): Boolean {
        val names = conditions.map { it.name.lowercase() }
        val labelLower = saveLabel.lowercase()
        val isStrOrDex = labelLower.contains("str") || labelLower.contains("strength") || labelLower.contains("dex") || labelLower.contains("dexterity")
        return isStrOrDex && names.any { it in setOf("unconscious", "paralyzed", "stunned") }
    }

    fun cannotAct(conditions: List<ActiveCondition>): Boolean {
        val names = conditions.map { it.name.lowercase() }
        return names.any { it in setOf("incapacitated", "paralyzed", "stunned", "unconscious") }
    }

    fun isAutoCrit(targetConditions: List<ActiveCondition>, isMelee: Boolean): Boolean {
        if (!isMelee) return false
        val names = targetConditions.map { it.name.lowercase() }
        return names.any { it in setOf("paralyzed", "unconscious") }
    }

    fun passivePerception(sheet: CharacterSheet): Int {
        val perceptionEntry = sheet.skills.firstOrNull { it.name.equals("Perception", ignoreCase = true) }
        val isListed = perceptionEntry != null
        val mod = sheet.mod(4) // WIS index = 4
        return 10 + mod + (if (isListed) sheet.profBonus else 0)
    }

    fun passiveInsight(sheet: CharacterSheet): Int {
        val insightEntry = sheet.skills.firstOrNull { it.name.equals("Insight", ignoreCase = true) }
        val isListed = insightEntry != null
        val mod = sheet.mod(4) // WIS index = 4
        return 10 + mod + (if (isListed) sheet.profBonus else 0)
    }

    fun calculateSneakAttack(
        sheet: CharacterSheet,
        weaponName: String,
        mode: RollMode,
        isCrit: Boolean,
        hasDisadvantageSources: Boolean,
        random: Random = Random.Default
    ): Pair<Int, String>? {
        val resolvedCls = CampaignAliasResolver.resolveClass(sheet.cls)
        if (!resolvedCls.contains("Rogue", ignoreCase = true)) return null

        val info = DndRules.findWeaponInfo(weaponName)
        val isFinesseOrRanged = info?.properties?.any { it == "finesse" || it == "ranged" } == true ||
                weaponName.lowercase().contains("shortsword") || weaponName.lowercase().contains("dagger") ||
                weaponName.lowercase().contains("bow") || weaponName.lowercase().contains("rapier")

        if (!isFinesseOrRanged) return null
        if (hasDisadvantageSources) return null
        if (mode != RollMode.ADVANTAGE) return null

        val diceCountBase = (sheet.level + 1) / 2
        val diceCount = if (isCrit) diceCountBase * 2 else diceCountBase
        val rolls = (1..diceCount).map { random.nextInt(1, 7) }
        val total = rolls.sum()
        val tag = "Sneak Attack +${diceCountBase}d6${if (isCrit) " (crit doubled)" else ""}: $total"
        return Pair(total, tag)
    }

    fun calculateDamageWithResistances(
        rawDamage: Int,
        damageType: String,
        resistances: List<String> = emptyList(),
        vulnerabilities: List<String> = emptyList(),
        immunities: List<String> = emptyList(),
        isRaging: Boolean = false
    ): Pair<Int, String?> {
        val typeLower = damageType.trim().lowercase()
        val resLower = resistances.map { it.lowercase() }
        val vulLower = vulnerabilities.map { it.lowercase() }
        val immLower = immunities.map { it.lowercase() }

        if (typeLower in immLower) {
            return Pair(0, "Immunity: $damageType (0 dmg)")
        }

        val hasRageRes = isRaging && typeLower in setOf("bludgeoning", "piercing", "slashing")
        val isResistant = typeLower in resLower || hasRageRes
        val isVulnerable = typeLower in vulLower

        var finalDmg = rawDamage
        var ruleTag: String? = null

        if (isResistant && isVulnerable) {
            finalDmg = rawDamage
        } else if (isResistant) {
            finalDmg = rawDamage / 2
            ruleTag = "Resistance: $damageType (${rawDamage / 2} dmg)"
        } else if (isVulnerable) {
            finalDmg = rawDamage * 2
            ruleTag = "Vulnerability: $damageType (${rawDamage * 2} dmg)"
        }

        return Pair(finalDmg, ruleTag)
    }

    fun attemptHide(
        sheet: CharacterSheet,
        enemies: List<Enemy>,
        random: Random = Random.Default
    ): Pair<Boolean, String> {
        val stealthEntry = sheet.skills.firstOrNull { it.name.equals("Stealth", ignoreCase = true) }
        val mod = stealthEntry?.mod ?: sheet.mod(1)
        val rollRes = RollEngine.roll(ResolvedRoll("Stealth", mod, RollSource.SHEET_SKILL), Difficulty.MEDIUM, RollMode.NORMAL, random)

        val highestEnemyPP = enemies.filter { !it.isDown }
            .map { 10 + it.initMod }
            .maxOrNull() ?: 11

        val success = rollRes.d20.total >= highestEnemyPP
        val msg = if (success) {
            "Hidden! Stealth ${rollRes.d20.total} vs Passive Perception $highestEnemyPP"
        } else {
            "Failed! Stealth ${rollRes.d20.total} vs Passive Perception $highestEnemyPP"
        }
        return Pair(success, msg)
    }
}
