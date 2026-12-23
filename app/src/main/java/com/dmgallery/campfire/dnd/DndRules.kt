package com.dmgallery.campfire

import kotlin.random.Random

data class ActiveCondition(
    val name: String,
    val durationRounds: Int = -1
) {
    fun label(): String = if (durationRounds >= 0) "$name ($durationRounds)" else name
}

data class ConditionRule(
    val name: String,
    val description: String,
    val grantsAdvantageToAttacker: Boolean = false,
    val grantsDisadvantageToAttacker: Boolean = false,
    val grantsDisadvantageToTargetAttacks: Boolean = false,
    val grantsAdvantageToAttacksVsTarget: Boolean = false,
    val grantsDisadvantageToAttacksVsTarget: Boolean = false,
    val causesDisadvantageOnChecks: Boolean = false,
    val causesDisadvantageOnSightPerception: Boolean = false,
    val causesDisadvantageOnHearingChecks: Boolean = false,
    val causesDisadvantageOnDexSaves: Boolean = false,
    val autoFailsStrDexSaves: Boolean = false,
    val cannotAct: Boolean = false,
    val meleeHitsAreCrits: Boolean = false,
    val blocksMovement: Boolean = false
)

data class WeaponInfo(
    val name: String,
    val properties: Set<String>,
    val damageDice: String = "1d6 bludgeoning",
    val normalRangeSpaces: Int = 1,
    val longRangeSpaces: Int = 1
) {
    val isRanged: Boolean get() = "ranged" in properties
    val isThrown: Boolean get() = "thrown" in properties
    val isReach: Boolean get() = "reach" in properties
    val isFinesse: Boolean get() = "finesse" in properties
    val isMelee: Boolean get() = !isRanged
    val meleeReachSpaces: Int get() = if (isReach) 2 else 1
}

data class FeatureRule(
    val name: String,
    val className: String,
    val minLevel: Int,
    val description: String,
    val isAutomated: Boolean = true,
    val usesMax: Int = -1,
    val resetOn: String = "long"
)

data class SpellRule(
    val name: String,
    val level: Int,
    val isAttack: Boolean = false,
    val isSave: Boolean = false,
    val isAutoHit: Boolean = false,
    val isHealing: Boolean = false,
    val diceExpr: String = "",
    val targetsEnemy: Boolean = true,
    val saveAbility: String = "",
    val isMeleeSpell: Boolean = false,
    val isRangedSpell: Boolean = false,
    val isAoe: Boolean = false,
    val aoeRadiusSpaces: Int = 1,
    val rangeSpaces: Int = 12,
    val isBonusAction: Boolean = false
)

data class ConsumableRule(
    val name: String,
    val healingExpr: String = "",
    val isConsumable: Boolean = true
)

data class EnemyRewardInfo(
    val xp: Int,
    val minGold: Int,
    val maxGold: Int
)

data class LootReward(
    val xp: Int,
    val gold: Int,
    val item: ItemEntry?
)

data class ClassHitDieInfo(
    val dieSides: Int,
    val avgRoll: Int
)

data class InitiativeParticipant(
    val id: String,
    val name: String,
    val isPlayer: Boolean,
    val roll: Int,
    val modifier: Int,
    val total: Int
)

object DndRules {

    val CONDITION_RULES = listOf(
        ConditionRule("blinded", "Disadvantage on attacks; attacks vs you have advantage; disadvantage on sight Perception.",
            grantsDisadvantageToAttacker = true,
            grantsAdvantageToAttacksVsTarget = true,
            causesDisadvantageOnSightPerception = true
        ),
        ConditionRule("charmed", "Can't attack charmer or target charmer with harmful abilities; charmer has advantage on social ability checks against target."
        ),
        ConditionRule("deafened", "Can't hear and automatically fails ability checks that require hearing.",
            causesDisadvantageOnHearingChecks = true
        ),
        ConditionRule("frightened", "Disadvantage on checks and attacks while source is visible.",
            grantsDisadvantageToAttacker = true,
            causesDisadvantageOnChecks = true
        ),
        ConditionRule("grappled", "Speed 0. No inherent penalty to attack rolls.",
            blocksMovement = true
        ),
        ConditionRule("poisoned", "Disadvantage on attack rolls and ability checks.",
            grantsDisadvantageToAttacker = true,
            causesDisadvantageOnChecks = true
        ),
        ConditionRule("prone", "Disadvantage on attacks. Attacks vs you have advantage if melee, disadvantage if ranged.",
            grantsDisadvantageToAttacker = true
        ),
        ConditionRule("restrained", "Disadvantage on attacks and DEX saves. Attacks vs you have advantage. Speed 0.",
            grantsDisadvantageToAttacker = true,
            grantsAdvantageToAttacksVsTarget = true,
            causesDisadvantageOnDexSaves = true,
            blocksMovement = true
        ),
        ConditionRule("stunned", "Incapacitated, auto-fail STR/DEX saves. Attacks vs you have advantage.",
            autoFailsStrDexSaves = true,
            cannotAct = true,
            grantsAdvantageToAttacksVsTarget = true
        ),
        ConditionRule("paralyzed", "Incapacitated, auto-fail STR/DEX saves. Attacks vs you have advantage. Melee hits are crits.",
            autoFailsStrDexSaves = true,
            cannotAct = true,
            grantsAdvantageToAttacksVsTarget = true,
            meleeHitsAreCrits = true
        ),
        ConditionRule("petrified", "Transformed to stone. Incapacitated, unaware, auto-fail STR/DEX saves. Attacks vs you have advantage.",
            autoFailsStrDexSaves = true,
            cannotAct = true,
            grantsAdvantageToAttacksVsTarget = true
        ),
        ConditionRule("unconscious", "Incapacitated, auto-fail STR/DEX saves. Attacks vs you have advantage. Melee hits are crits.",
            autoFailsStrDexSaves = true,
            cannotAct = true,
            grantsAdvantageToAttacksVsTarget = true,
            meleeHitsAreCrits = true
        ),
        ConditionRule("invisible", "Advantage on attacks. Attacks vs you have disadvantage.",
            grantsAdvantageToAttacker = true,
            grantsDisadvantageToAttacksVsTarget = true
        ),
        ConditionRule("incapacitated", "Cannot take actions or reactions.",
            cannotAct = true
        ),
        ConditionRule("hidden", "Advantage on attacks. Revealed after attacking.",
            grantsAdvantageToAttacker = true
        )
    )

    fun findConditionRule(name: String): ConditionRule? {
        val clean = name.trim().lowercase()
        return CONDITION_RULES.firstOrNull { it.name.lowercase() == clean }
    }

    val WEAPON_TABLE = listOf(
        WeaponInfo("Unarmed Strike", setOf("melee"), "1 bludgeoning", 1, 1),
        WeaponInfo("Dagger", setOf("finesse", "light", "thrown"), "1d4 piercing", 4, 12),
        WeaponInfo("Shortsword", setOf("finesse", "light"), "1d6 piercing", 1, 1),
        WeaponInfo("Scimitar", setOf("finesse", "light"), "1d6 slashing", 1, 1),
        WeaponInfo("Rapier", setOf("finesse"), "1d8 piercing", 1, 1),
        WeaponInfo("Whip", setOf("finesse", "reach"), "1d4 slashing", 2, 2),
        WeaponInfo("Longsword", setOf("versatile"), "1d8 slashing", 1, 1),
        WeaponInfo("Battleaxe", setOf("versatile"), "1d8 slashing", 1, 1),
        WeaponInfo("Warhammer", setOf("versatile"), "1d8 bludgeoning", 1, 1),
        WeaponInfo("Quarterstaff", setOf("versatile"), "1d6 bludgeoning", 1, 1),
        WeaponInfo("Mace", setOf("melee"), "1d6 bludgeoning", 1, 1),
        WeaponInfo("Club", setOf("light"), "1d4 bludgeoning", 1, 1),
        WeaponInfo("Greatclub", setOf("two-handed"), "1d8 bludgeoning", 1, 1),
        WeaponInfo("Morningstar", setOf("melee"), "1d8 piercing", 1, 1),
        WeaponInfo("Flail", setOf("melee"), "1d8 bludgeoning", 1, 1),
        WeaponInfo("Halberd", setOf("heavy", "reach", "two-handed"), "1d10 slashing", 2, 2),
        WeaponInfo("Glaive", setOf("heavy", "reach", "two-handed"), "1d10 slashing", 2, 2),
        WeaponInfo("Pike", setOf("heavy", "reach", "two-handed"), "1d10 piercing", 2, 2),
        WeaponInfo("Shortbow", setOf("ranged", "two-handed"), "1d6 piercing", 16, 64),
        WeaponInfo("Longbow", setOf("ranged", "two-handed"), "1d8 piercing", 30, 120),
        WeaponInfo("Light Crossbow", setOf("ranged", "two-handed"), "1d8 piercing", 16, 64),
        WeaponInfo("Heavy Crossbow", setOf("ranged", "two-handed"), "1d10 piercing", 20, 80),
        WeaponInfo("Hand Crossbow", setOf("ranged", "light"), "1d6 piercing", 6, 24),
        WeaponInfo("Dart", setOf("finesse", "thrown", "ranged"), "1d4 piercing", 4, 12),
        WeaponInfo("Sling", setOf("ranged"), "1d4 bludgeoning", 6, 24),
        WeaponInfo("Handaxe", setOf("light", "thrown"), "1d6 slashing", 4, 12),
        WeaponInfo("Javelin", setOf("thrown"), "1d6 piercing", 6, 24),
        WeaponInfo("Spear", setOf("thrown", "versatile"), "1d6 piercing", 4, 12),
        WeaponInfo("Trident", setOf("thrown", "versatile"), "1d6 piercing", 4, 12),
        WeaponInfo("Greatsword", setOf("two-handed", "heavy"), "2d6 slashing", 1, 1),
        WeaponInfo("Greataxe", setOf("two-handed", "heavy"), "1d12 slashing", 1, 1),
        WeaponInfo("Maul", setOf("two-handed", "heavy"), "2d6 bludgeoning", 1, 1)
    )

    val BASE_RACES: List<String>
        get() = DndData.RACES.map { it.name }

    val BASE_CLASSES: List<String>
        get() = DndData.CLASSES.map { it.name }

    val BASE_BACKGROUNDS: List<String>
        get() = DndData.BACKGROUNDS.map { it.name }

    val BASE_WEAPONS: List<String>
        get() = WEAPON_TABLE.map { it.name }.filter { it != "Unarmed Strike" }

    val BASE_SPELLS: List<String>
        get() = SPELL_TABLE.map { it.name }

    val BASE_ARMORS: List<String> = listOf("Light", "Medium", "Heavy", "Shield")

    fun findWeaponInfo(weaponName: String): WeaponInfo? {
        val resolved = CampaignAliasResolver.resolveWeapon(weaponName)
        val clean = resolved.removePrefix("Thrown ").removePrefix("thrown ").trim().lowercase()
        if (clean.isBlank()) return null
        val exact = WEAPON_TABLE.firstOrNull { it.name.lowercase() == clean }
        if (exact != null) return exact
        return WEAPON_TABLE.firstOrNull { clean.contains(it.name.lowercase()) || it.name.lowercase().contains(clean) }
    }

    fun isRangedWeapon(weaponName: String): Boolean {
        val resolved = CampaignAliasResolver.resolveWeapon(weaponName)
        val clean = resolved.trim().lowercase()
        val info = findWeaponInfo(clean)
        if (info != null) return info.isRanged || clean.startsWith("thrown ") || weaponName.trim().startsWith("thrown ", ignoreCase = true)
        return listOf("bow", "crossbow", "sling", "dart", "rifle", "pistol", "gun", "blaster", "carbine").any { clean.contains(it) }
    }

    fun isThrownWeapon(weaponName: String): Boolean {
        val resolved = CampaignAliasResolver.resolveWeapon(weaponName)
        val clean = resolved.trim().lowercase()
        return findWeaponInfo(clean)?.isThrown == true || clean.startsWith("thrown ") || weaponName.trim().startsWith("thrown ", ignoreCase = true)
    }

    fun isMeleeWeapon(weaponName: String): Boolean = !isRangedWeapon(weaponName)

    fun canUseWeaponAtDistance(weaponName: String, distanceSpaces: Int): Boolean {
        if (distanceSpaces <= 0) return false
        val resolved = CampaignAliasResolver.resolveWeapon(weaponName)
        val clean = resolved.trim().lowercase()
        if (clean == "unarmed strike") return distanceSpaces == 1
        val info = findWeaponInfo(clean)
        return when {
            distanceSpaces == 1 -> {
                // Standing next to enemy: melee weapons (and thrown melee weapons used in melee)
                info == null || info.isMelee
            }
            distanceSpaces == 2 -> {
                // 2 spaces away: reach weapons, ranged weapons, or thrown weapons
                if (info == null) isRangedWeapon(clean)
                else info.isReach || info.isRanged || info.isThrown
            }
            else -> {
                // More than 2 spaces away: ONLY ranged or thrown weapons within their range
                if (info == null) isRangedWeapon(clean) && distanceSpaces <= 16
                else (info.isRanged || info.isThrown) && distanceSpaces <= info.longRangeSpaces
            }
        }
    }

    /**
     * Builds the list of valid weapon/unarmed attacks the player can make at [distanceSpaces] (1 space = 5 ft),
     * combining `sheet.attacks` and any weapons in `sheet.inventory`.
     * - At distance == 1 (adjacent): Unarmed Strike + melee weapons in `attacks` or `inventory`.
     * - At distance == 2 (10 ft): Reach melee weapons + ranged/thrown weapons in `attacks` or `inventory`.
     * - At distance > 2 (>10 ft): Ranged or thrown weapons in `attacks` or `inventory` within range.
     */
    /**
     * Collects every weapon attack on `sheet.attacks`, any weapon items in `sheet.inventory`,
     * and ensures `Unarmed Strike` is always available.
     */
    fun resolveAllPlayerAttacks(sheet: CharacterSheet): List<Attack> {
        val strMod = sheet.mod(0)
        val dexMod = sheet.mod(1)
        val prof = sheet.profBonus

        val allAttacks = mutableListOf<Attack>()
        allAttacks.addAll(sheet.attacks)

        for (item in sheet.inventory) {
            if (item.qty <= 0) continue
            val wInfo = findWeaponInfo(item.name) ?: continue
            val alreadyListed = allAttacks.any {
                it.name.equals(item.name, ignoreCase = true) ||
                it.name.equals(wInfo.name, ignoreCase = true)
            }
            if (!alreadyListed) {
                val abilityMod = when {
                    wInfo.isRanged -> dexMod
                    wInfo.isFinesse -> maxOf(strMod, dexMod)
                    else -> strMod
                }
                val dmgParts = wInfo.damageDice.split(" ", limit = 2)
                val dicePart = dmgParts[0]
                val typePart = dmgParts.getOrElse(1) { "slashing" }
                val modStr = when {
                    abilityMod > 0 -> "+$abilityMod"
                    abilityMod < 0 -> "$abilityMod"
                    else -> ""
                }
                allAttacks.add(
                    Attack(
                        name = wInfo.name,
                        bonus = abilityMod + prof,
                        damage = "$dicePart$modStr $typePart".trim()
                    )
                )
            }
        }

        val hasUnarmed = allAttacks.any { it.name.equals("Unarmed Strike", ignoreCase = true) }
        if (!hasUnarmed) {
            val unarmedDmg = (1 + strMod).coerceAtLeast(1)
            allAttacks.add(
                Attack(
                    name = "Unarmed Strike",
                    bonus = strMod + prof,
                    damage = "$unarmedDmg bludgeoning"
                )
            )
        }
        return allAttacks
    }

    fun resolvePlayerAttacksForDistance(sheet: CharacterSheet, distanceSpaces: Int): List<Attack> {
        val allAttacks = resolveAllPlayerAttacks(sheet)
        val result = mutableListOf<Attack>()
        for (atk in allAttacks) {
            if (!canUseWeaponAtDistance(atk.name, distanceSpaces)) continue
            val info = findWeaponInfo(atk.name)
            // Label thrown melee weapons clearly when used at range >= 2
            if (distanceSpaces >= 2 && info != null && info.isThrown && !info.isRanged && !atk.name.startsWith("Thrown ", ignoreCase = true)) {
                result.add(atk.copy(name = "Thrown ${atk.name}"))
            } else {
                result.add(atk)
            }
        }
        return result
    }

    fun casterSpellSlots(className: String, level: Int): List<Int> {
        val c = CampaignAliasResolver.resolveClass(className).lowercase()
        val lvl = level.coerceIn(1, 20)
        return when {
            c.contains("wizard") || c.contains("sorcerer") || c.contains("cleric") || c.contains("druid") || c.contains("bard") -> {
                when {
                    lvl == 1 -> listOf(2, 0, 0, 0, 0, 0, 0, 0, 0)
                    lvl == 2 -> listOf(3, 0, 0, 0, 0, 0, 0, 0, 0)
                    lvl == 3 -> listOf(4, 2, 0, 0, 0, 0, 0, 0, 0)
                    lvl == 4 -> listOf(4, 3, 0, 0, 0, 0, 0, 0, 0)
                    lvl == 5 -> listOf(4, 3, 2, 0, 0, 0, 0, 0, 0)
                    lvl == 6 -> listOf(4, 3, 3, 0, 0, 0, 0, 0, 0)
                    lvl == 7 -> listOf(4, 3, 3, 1, 0, 0, 0, 0, 0)
                    lvl == 8 -> listOf(4, 3, 3, 2, 0, 0, 0, 0, 0)
                    lvl == 9 -> listOf(4, 3, 3, 3, 1, 0, 0, 0, 0)
                    lvl == 10 -> listOf(4, 3, 3, 3, 2, 0, 0, 0, 0)
                    lvl in 11..12 -> listOf(4, 3, 3, 3, 2, 1, 0, 0, 0)
                    lvl in 13..14 -> listOf(4, 3, 3, 3, 2, 1, 1, 0, 0)
                    lvl in 15..16 -> listOf(4, 3, 3, 3, 2, 1, 1, 1, 0)
                    else -> listOf(4, 3, 3, 3, 2, 1, 1, 1, 1)
                }
            }
            c.contains("paladin") || c.contains("ranger") -> {
                when {
                    lvl < 2 -> listOf(0, 0, 0, 0, 0, 0, 0, 0, 0)
                    lvl == 2 -> listOf(2, 0, 0, 0, 0, 0, 0, 0, 0)
                    lvl in 3..4 -> listOf(3, 0, 0, 0, 0, 0, 0, 0, 0)
                    lvl in 5..6 -> listOf(4, 2, 0, 0, 0, 0, 0, 0, 0)
                    lvl in 7..8 -> listOf(4, 3, 0, 0, 0, 0, 0, 0, 0)
                    lvl in 9..10 -> listOf(4, 3, 2, 0, 0, 0, 0, 0, 0)
                    lvl in 11..12 -> listOf(4, 3, 3, 0, 0, 0, 0, 0, 0)
                    lvl in 13..14 -> listOf(4, 3, 3, 1, 0, 0, 0, 0, 0)
                    lvl in 15..16 -> listOf(4, 3, 3, 2, 0, 0, 0, 0, 0)
                    else -> listOf(4, 3, 3, 3, 0, 0, 0, 0, 0)
                }
            }
            c.contains("warlock") -> {
                val slotLvl = when {
                    lvl >= 9 -> 5
                    lvl >= 7 -> 4
                    lvl >= 5 -> 3
                    lvl >= 3 -> 2
                    else -> 1
                }
                val count = when {
                    lvl >= 17 -> 4
                    lvl >= 11 -> 3
                    lvl >= 2 -> 2
                    else -> 1
                }
                List(9) { i -> if (i == slotLvl - 1) count else 0 }
            }
            else -> List(9) { 0 }
        }
    }

    fun bardicInspirationDie(level: Int): Int = when {
        level >= 15 -> 12
        level >= 10 -> 10
        level >= 5 -> 8
        else -> 6
    }

    fun featuresForClassAndLevel(
        clsName: String,
        level: Int,
        subclass: String = "",
        abilities: List<Int> = emptyList()
    ): List<FeatureRule> {
        val c = CampaignAliasResolver.resolveClass(clsName).trim().lowercase()
        val sub = subclass.trim().lowercase()
        val features = mutableListOf<FeatureRule>()
        fun abMod(idx: Int): Int = Math.floorDiv(abilities.getOrElse(idx) { 10 } - 10, 2)

        if (c.contains("rogue")) {
            if (level >= 1) {
                val diceCount = (level + 1) / 2
                features.add(FeatureRule("Sneak Attack", "Rogue", 1, "Deal +${diceCount}d6 extra damage once/turn with finesse or ranged weapon when you have advantage.", isAutomated = true))
            }
            if (level >= 2) {
                features.add(FeatureRule("Cunning Action", "Rogue", 2, "Bonus action to Hide, Dash, or Disengage in combat.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("assassin")) {
                features.add(FeatureRule("Assassinate", "Rogue", 3, "Advantage on Round 1 / hidden attacks; hits auto-crit on Round 1 or from hiding.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("thief")) {
                features.add(FeatureRule("Fast Hands", "Rogue", 3, "Use a potion or object interaction as a bonus action.", isAutomated = true))
            }
            if (level >= 5) {
                features.add(FeatureRule("Uncanny Dodge", "Rogue", 5, "Halve damage from an attack you can see (reaction).", isAutomated = true))
            }
        }

        if (c.contains("fighter")) {
            if (level >= 1) {
                features.add(FeatureRule("Second Wind", "Fighter", 1, "Heal 1d10 + level once per short/long rest as bonus action.", isAutomated = true, usesMax = 1, resetOn = "short"))
            }
            if (level >= 2) {
                features.add(FeatureRule("Action Surge", "Fighter", 2, "Gain 1 extra action in your turn once per short/long rest.", isAutomated = true, usesMax = if (level >= 17) 2 else 1, resetOn = "short"))
            }
            if (level >= 3 && sub.contains("champion")) {
                features.add(FeatureRule("Improved Critical", "Fighter", 3, "Weapon attacks score a critical hit on a roll of 19 or 20.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("battle master")) {
                val diceMax = if (level >= 15) 6 else if (level >= 7) 5 else 4
                features.add(FeatureRule("Precision Attack", "Fighter", 3, "Spend a Superiority Die (+1d8) to boost your next attack roll (short rest).", isAutomated = true, usesMax = diceMax, resetOn = "short"))
                features.add(FeatureRule("Trip Attack", "Fighter", 3, "Spend a Superiority Die (+1d8 damage & knock prone on failed STR save, short rest).", isAutomated = true, usesMax = diceMax, resetOn = "short"))
            }
            if (level >= 5) {
                features.add(FeatureRule("Extra Attack", "Fighter", 5, "Two attacks per attack action.", isAutomated = true))
            }
        }

        if (c.contains("barbarian")) {
            if (level >= 1) {
                val rages = when {
                    level >= 17 -> 6
                    level >= 12 -> 5
                    level >= 6 -> 4
                    level >= 3 -> 3
                    else -> 2
                }
                val rageDmg = when {
                    level >= 16 -> 4
                    level >= 9 -> 3
                    else -> 2
                }
                features.add(FeatureRule("Rage", "Barbarian", 1, "Gain +$rageDmg melee damage and damage resistance for 10 rounds.", isAutomated = true, usesMax = rages, resetOn = "long"))
            }
            if (level >= 2) {
                features.add(FeatureRule("Reckless Attack", "Barbarian", 2, "Gain advantage on STR melee attacks this turn; enemies get advantage against you until your next turn.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("berserker")) {
                features.add(FeatureRule("Frenzy", "Barbarian", 3, "Make a bonus-action melee weapon attack while raging.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("totem")) {
                features.add(FeatureRule("Totem Spirit: Bear", "Barbarian", 3, "While raging, resist all damage except psychic.", isAutomated = true))
            }
            if (level >= 5) {
                features.add(FeatureRule("Extra Attack", "Barbarian", 5, "Two attacks per attack action.", isAutomated = true))
            }
        }

        if (c.contains("paladin")) {
            if (level >= 1) {
                features.add(FeatureRule("Lay on Hands", "Paladin", 1, "Heal 5 HP per paladin level once per long rest.", isAutomated = true, usesMax = level, resetOn = "long"))
            }
            if (level >= 2) {
                features.add(FeatureRule("Divine Smite", "Paladin", 2, "Expend a spell slot to deal +2d8 radiant damage on next melee hit.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("devotion")) {
                features.add(FeatureRule("Sacred Weapon", "Paladin", 3, "Add +CHA modifier to attack rolls (short rest).", isAutomated = true, usesMax = 1, resetOn = "short"))
            }
            if (level >= 3 && sub.contains("vengeance")) {
                features.add(FeatureRule("Vow of Enmity", "Paladin", 3, "Bonus action for advantage on attacks against a foe (short rest).", isAutomated = true, usesMax = 1, resetOn = "short"))
            }
            if (level >= 5) {
                features.add(FeatureRule("Extra Attack", "Paladin", 5, "Two attacks per attack action.", isAutomated = true))
            }
        }

        if (c.contains("ranger")) {
            if (level >= 2) {
                features.add(FeatureRule("Hunter's Mark", "Ranger", 2, "Bonus action (concentration, 1st-level slot): deal +1d6 extra weapon damage on hits.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("hunter")) {
                features.add(FeatureRule("Colossus Slayer", "Ranger", 3, "Once per turn, deal +1d8 extra damage to an injured foe.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("gloom")) {
                features.add(FeatureRule("Dread Ambusher", "Ranger", 3, "+WIS to initiative and +1d8 extra damage on your Round 1 strike.", isAutomated = true))
            }
            if (level >= 5) {
                features.add(FeatureRule("Extra Attack", "Ranger", 5, "Two attacks per attack action.", isAutomated = true))
            }
        }

        if (c.contains("monk")) {
            if (level >= 2) {
                features.add(FeatureRule("Flurry of Blows", "Monk", 2, "Spend 1 Ki + bonus action for an extra unarmed strike (short rest).", isAutomated = true, usesMax = level, resetOn = "short"))
                features.add(FeatureRule("Patient Defense", "Monk", 2, "Spend 1 Ki + bonus action to Dodge (short rest).", isAutomated = true, usesMax = level, resetOn = "short"))
                features.add(FeatureRule("Step of the Wind", "Monk", 2, "Spend 1 Ki + bonus action to Dash or Disengage (short rest).", isAutomated = true, usesMax = level, resetOn = "short"))
            }
            if (level >= 3 && sub.contains("open hand")) {
                features.add(FeatureRule("Open Hand Technique", "Monk", 3, "Flurry of Blows can knock foes prone.", isAutomated = true))
            }
            if (level >= 3 && sub.contains("shadow")) {
                features.add(FeatureRule("Shadow Arts", "Monk", 3, "Spend Ki to cloak yourself in shadow (Hide/Stealth advantage).", isAutomated = true, usesMax = level, resetOn = "short"))
            }
            if (level >= 5) {
                features.add(FeatureRule("Extra Attack", "Monk", 5, "Two attacks per attack action.", isAutomated = true))
            }
        }

        if (c.contains("cleric")) {
            if (level >= 1 && (sub.isBlank() || sub.contains("life"))) {
                features.add(FeatureRule("Disciple of Life", "Cleric", 1, "Healing spells restore an additional 2 + spell level HP.", isAutomated = true))
            }
            if (level >= 1 && sub.contains("light")) {
                val flareUses = abMod(4).coerceAtLeast(1)
                features.add(FeatureRule("Warding Flare", "Cleric", 1, "Reaction: impose disadvantage on an attacker ($flareUses/long rest).", isAutomated = true, usesMax = flareUses, resetOn = "long"))
            }
            if (level >= 2) {
                val cdUses = if (level >= 18) 3 else if (level >= 6) 2 else 1
                features.add(FeatureRule("Channel Divinity: Preserve Life", "Cleric", 2, "Heal for 5 × level HP (short rest).", isAutomated = true, usesMax = cdUses, resetOn = "short"))
            }
        }

        if (c.contains("bard")) {
            if (level >= 1) {
                val die = bardicInspirationDie(level)
                val uses = if (abilities.size >= 6) abMod(5).coerceAtLeast(1) else 3
                val reset = if (level >= 5) "short" else "long"
                features.add(FeatureRule("Bardic Inspiration", "Bard", 1, "Bonus action: grant 1d$die inspiration die to add to your next attack/check/save ($uses/$reset rest).", isAutomated = true, usesMax = uses, resetOn = reset))
            }
            if (level >= 2) {
                features.add(FeatureRule("Jack of All Trades", "Bard", 2, "Add half proficiency bonus to non-proficient ability checks and initiative.", isAutomated = true))
            }
        }

        if (c.contains("druid")) {
            if (level >= 2) {
                val tempFormula = if (sub.contains("moon")) "3 × level" else "2 × level"
                features.add(FeatureRule("Wild Shape", "Druid", 2, "Shift into beast form gaining $tempFormula temp HP twice per short rest.", isAutomated = true, usesMax = 2, resetOn = "short"))
                if (sub.contains("moon")) {
                    features.add(FeatureRule("Combat Wild Shape: Heal", "Druid", 2, "Bonus action: expend a 1st-level spell slot to heal 1d8 HP while shifted.", isAutomated = true))
                }
                if (sub.isBlank() || sub.contains("land")) {
                    features.add(FeatureRule("Natural Recovery", "Druid", 2, "Regain a spell slot on short rest once per long rest.", isAutomated = true, usesMax = 1, resetOn = "long"))
                }
            }
        }

        if (c.contains("sorcerer")) {
            if (level >= 1 && sub.contains("wild")) {
                features.add(FeatureRule("Tides of Chaos", "Sorcerer", 1, "Gain advantage on one attack, check, or save (long rest).", isAutomated = true, usesMax = 1, resetOn = "long"))
            }
            if (level >= 2) {
                features.add(FeatureRule("Quickened Spell", "Sorcerer", 2, "Spend 2 Sorcery Points to cast a spell as a bonus action (long rest).", isAutomated = true, usesMax = (level / 2).coerceAtLeast(1), resetOn = "long"))
            }
        }

        if (c.contains("warlock")) {
            if (level >= 1) {
                features.add(FeatureRule("Hex", "Warlock", 1, "Bonus action (concentration, 1st-level slot): deal +1d6 necrotic damage on hits.", isAutomated = true))
            }
            if (level >= 1 && sub.contains("fiend")) {
                features.add(FeatureRule("Dark One's Blessing", "Warlock", 1, "Gain CHA mod + level temp HP when reducing a hostile creature to 0 HP.", isAutomated = true))
            }
            if (level >= 2) {
                features.add(FeatureRule("Eldritch Invocations", "Warlock", 2, "Add CHA modifier to Eldritch Blast damage.", isAutomated = true))
            }
        }

        if (c.contains("wizard")) {
            if (level >= 1) {
                features.add(FeatureRule("Arcane Recovery", "Wizard", 1, "Regain expended spell slots equal to half Wizard level once per long rest.", isAutomated = true, usesMax = 1, resetOn = "long"))
            }
            if (level >= 2 && sub.contains("abjuration")) {
                features.add(FeatureRule("Arcane Ward", "Wizard", 2, "Manifest a protective ward granting 2 × level + INT mod temp HP (long rest).", isAutomated = true, usesMax = 1, resetOn = "long"))
            }
            if (level >= 2 && sub.contains("evocation")) {
                features.add(FeatureRule("Empowered Evocation", "Wizard", 2, "Add +INT modifier to evocation spell damage.", isAutomated = true))
            }
        }

        return features
    }

    val OUT_OF_SCOPE_RULES = listOf(
        "Grapple and Shove" to "Contested Athletics vs Athletics/Acrobatics to restrain or knock prone.",
        "Exhaustion" to "6-tier cumulative exhaustion penalties.",
        "Multiclassing" to "Combining levels across multiple base classes."
    )

    val XP_THRESHOLDS = listOf(
        0,       // Lvl 1
        300,     // Lvl 2
        900,     // Lvl 3
        2700,    // Lvl 4
        6500,    // Lvl 5
        14000,   // Lvl 6
        23000,   // Lvl 7
        34000,   // Lvl 8
        48000,   // Lvl 9
        64000,   // Lvl 10
        85000,   // Lvl 11
        100000,  // Lvl 12
        120000,  // Lvl 13
        140000,  // Lvl 14
        165000,  // Lvl 15
        195000,  // Lvl 16
        225000,  // Lvl 17
        265000,  // Lvl 18
        305000,  // Lvl 19
        355000   // Lvl 20
    )

    fun xpForNextLevel(currentLevel: Int): Int {
        if (currentLevel >= 20) return 355000
        return XP_THRESHOLDS.getOrElse(currentLevel) { 355000 }
    }

    fun levelForXp(xp: Int): Int {
        var lvl = 1
        for (i in 1..19) {
            if (xp >= XP_THRESHOLDS[i]) {
                lvl = i + 1
            } else break
        }
        return lvl
    }

    fun classHitDieInfo(className: String): ClassHitDieInfo {
        val c = CampaignAliasResolver.resolveClass(className).lowercase()
        return when {
            c.contains("barbarian") -> ClassHitDieInfo(12, 7)
            c.contains("fighter") || c.contains("paladin") || c.contains("ranger") -> ClassHitDieInfo(10, 6)
            c.contains("bard") || c.contains("cleric") || c.contains("druid") ||
            c.contains("monk") || c.contains("rogue") || c.contains("warlock") -> ClassHitDieInfo(8, 5)
            c.contains("sorcerer") || c.contains("wizard") -> ClassHitDieInfo(6, 4)
            else -> ClassHitDieInfo(8, 5)
        }
    }

    fun enemyRewardInfo(enemyName: String, level: Int = 1): EnemyRewardInfo {
        val skinRole = CampaignAliasResolver.resolveEnemyRole(enemyName)
        if (skinRole != null) {
            return when (skinRole.lowercase()) {
                "minion" -> EnemyRewardInfo(25, 1, 4)
                "ranged" -> EnemyRewardInfo(25, 1, 6)
                "fast" -> EnemyRewardInfo(50, 1, 5)
                "tough" -> EnemyRewardInfo(50, 2, 8)
                "brute" -> EnemyRewardInfo(100, 2, 8)
                "elite" -> EnemyRewardInfo(150, 4, 12)
                else -> EnemyRewardInfo(25 * level.coerceAtLeast(1), 1 * level.coerceAtLeast(1), 5 * level.coerceAtLeast(1))
            }
        }
        val clean = enemyName.trim().lowercase()
        return when {
            clean.contains("commoner") -> EnemyRewardInfo(10, 0, 2)
            clean.contains("guard") -> EnemyRewardInfo(25, 1, 5)
            clean.contains("thug") -> EnemyRewardInfo(50, 2, 10)
            clean.contains("bandit") -> EnemyRewardInfo(25, 1, 6)
            clean.contains("wolf") -> EnemyRewardInfo(50, 0, 0)
            clean.contains("goblin") -> EnemyRewardInfo(50, 1, 4)
            clean.contains("cultist") -> EnemyRewardInfo(25, 1, 5)
            clean.contains("orc") -> EnemyRewardInfo(100, 2, 8)
            clean.contains("skeleton") -> EnemyRewardInfo(50, 0, 0)
            clean.contains("zombie") -> EnemyRewardInfo(50, 0, 0)
            else -> {
                val lvl = level.coerceAtLeast(1)
                EnemyRewardInfo(25 * lvl, 1 * lvl, 5 * lvl)
            }
        }
    }

    val DROP_TABLE = listOf("Potion of Healing", "Rations", "Torch", "Antitoxin", "none")

    fun rollLoot(enemies: List<Enemy>, playerLevel: Int = 1, random: Random = Random.Default): LootReward {
        var totalXp = 0
        var totalGold = 0
        for (e in enemies) {
            val reward = enemyRewardInfo(e.baseName.ifBlank { e.label }, playerLevel)
            totalXp += reward.xp
            val goldRange = (reward.maxGold - reward.minGold).coerceAtLeast(0)
            val goldRolled = if (goldRange > 0) {
                reward.minGold + (Math.abs(random.nextInt()) % (goldRange + 1))
            } else reward.minGold
            totalGold += goldRolled
        }
        val dropIdx = Math.abs(random.nextInt()) % DROP_TABLE.size
        val dropChoice = DROP_TABLE[dropIdx]
        val itemFound = if (dropChoice != "none") ItemEntry(dropChoice, 1) else null
        return LootReward(totalXp, totalGold, itemFound)
    }

    fun sortInitiative(
        playerDexMod: Int,
        enemies: List<Enemy>,
        random: Random = Random.Default
    ): Pair<List<InitiativeParticipant>, Map<String, Int>> {
        val d20Player = random.nextInt(1, 21)
        val playerTotal = d20Player + playerDexMod
        val playerPart = InitiativeParticipant("player", "Player", true, d20Player, playerDexMod, playerTotal)

        val enemyParts = enemies.map { e ->
            val d20Enemy = random.nextInt(1, 21)
            val eTotal = d20Enemy + e.initMod
            InitiativeParticipant(e.id, e.label, false, d20Enemy, e.initMod, eTotal)
        }

        val allParts = (listOf(playerPart) + enemyParts).sortedWith(
            Comparator { a, b ->
                if (a.total != b.total) {
                    b.total.compareTo(a.total)
                } else if (a.modifier != b.modifier) {
                    b.modifier.compareTo(a.modifier)
                } else if (a.isPlayer != b.isPlayer) {
                    if (a.isPlayer) -1 else 1
                } else {
                    a.id.compareTo(b.id)
                }
            }
        )

        val initMap = allParts.associate { it.id to it.total }
        return Pair(allParts, initMap)
    }

    val SPELL_TABLE = listOf(
        SpellRule("Fire Bolt", 0, isAttack = true, diceExpr = "1d10 fire", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 24),
        SpellRule("Eldritch Blast", 0, isAttack = true, diceExpr = "1d10 force", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 24),
        SpellRule("Ray of Frost", 0, isAttack = true, diceExpr = "1d8 cold", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 12),
        SpellRule("Chill Touch", 0, isAttack = true, diceExpr = "1d8 necrotic", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 24),
        SpellRule("Shocking Grasp", 0, isAttack = true, diceExpr = "1d8 lightning", targetsEnemy = true, isMeleeSpell = true, rangeSpaces = 1),
        SpellRule("Inflict Wounds", 1, isAttack = true, diceExpr = "3d10 necrotic", targetsEnemy = true, isMeleeSpell = true, rangeSpaces = 1),
        SpellRule("Guiding Bolt", 1, isAttack = true, diceExpr = "4d6 radiant", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 24),
        SpellRule("Sacred Flame", 0, isSave = true, saveAbility = "DEX save", diceExpr = "1d8 radiant", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 12),
        SpellRule("Vicious Mockery", 0, isSave = true, saveAbility = "WIS save", diceExpr = "1d4 psychic", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 12),
        SpellRule("Magic Missile", 1, isAutoHit = true, diceExpr = "3d4+3 force", targetsEnemy = true, isRangedSpell = true, rangeSpaces = 24),
        SpellRule("Cure Wounds", 1, isHealing = true, diceExpr = "1d8+3", targetsEnemy = false, isMeleeSpell = true, rangeSpaces = 1),
        SpellRule("Healing Word", 1, isHealing = true, diceExpr = "1d4+3", targetsEnemy = false, isRangedSpell = true, rangeSpaces = 12, isBonusAction = true),
        SpellRule("Burning Hands", 1, isSave = true, saveAbility = "DEX save", diceExpr = "3d6 fire", targetsEnemy = true, isAoe = true, aoeRadiusSpaces = 1, rangeSpaces = 3),
        SpellRule("Thunderwave", 1, isSave = true, saveAbility = "CON save", diceExpr = "2d8 thunder", targetsEnemy = true, isAoe = true, aoeRadiusSpaces = 1, rangeSpaces = 3),
        SpellRule("Shatter", 2, isSave = true, saveAbility = "CON save", diceExpr = "3d8 thunder", targetsEnemy = true, isAoe = true, aoeRadiusSpaces = 2, rangeSpaces = 12),
        SpellRule("Fireball", 3, isSave = true, saveAbility = "DEX save", diceExpr = "8d6 fire", targetsEnemy = true, isAoe = true, aoeRadiusSpaces = 2, rangeSpaces = 30),
        SpellRule("Sleep", 1, targetsEnemy = true, isAoe = true, aoeRadiusSpaces = 2, rangeSpaces = 18),
        SpellRule("Shield", 1, targetsEnemy = false, rangeSpaces = 0),
        SpellRule("Guidance", 0, targetsEnemy = false, rangeSpaces = 1),
        SpellRule("Mage Hand", 0, targetsEnemy = false, rangeSpaces = 6)
    )

    fun findSpellRule(spellName: String): SpellRule? {
        val resolved = CampaignAliasResolver.resolveSpell(spellName)
        val clean = resolved.trim().lowercase()
        return SPELL_TABLE.firstOrNull { it.name.lowercase() == clean || clean.contains(it.name.lowercase()) || it.name.lowercase().contains(clean) }
    }

    /**
     * Returns the player's offensive/enemy-targeting spells that are valid at [distanceSpaces]:
     * - At distance == 1 (adjacent): Melee spell attacks + Touch/Close save spells + Ranged spells (at close range).
     * - At distance >= 2: Ranged spell attacks and ranged save/auto-hit spells within `rangeSpaces`.
     */
    fun spellsForEnemyAtDistance(sheet: CharacterSheet, distanceSpaces: Int): List<SpellEntry> {
        return sheet.spells.filter { sp ->
            val rule = findSpellRule(sp.name)
            if (rule == null) {
                distanceSpaces <= 12
            } else if (!rule.targetsEnemy) {
                false
            } else if (distanceSpaces == 1) {
                rule.isMeleeSpell || rule.rangeSpaces >= 1
            } else {
                !rule.isMeleeSpell && distanceSpaces <= rule.rangeSpaces
            }
        }
    }

    /**
     * Returns the player's Area of Effect (AoE) spells that can be cast on open ground at [distanceSpaces].
     */
    fun aoeSpellsForGround(sheet: CharacterSheet, distanceSpaces: Int): List<SpellEntry> {
        return sheet.spells.filter { sp ->
            val rule = findSpellRule(sp.name)
            val isKnownAoe = rule?.isAoe == true ||
                listOf("burning hands", "thunderwave", "fireball", "shatter", "sleep", "web", "entangle", "ice knife", "cloud of daggers", "faerie fire")
                    .any { sp.name.contains(it, ignoreCase = true) }
            val maxRange = rule?.rangeSpaces ?: 12
            isKnownAoe && distanceSpaces <= maxRange
        }
    }

    fun scaleCantripDice(baseDice: String, level: Int): String {
        val multiplier = when {
            level >= 17 -> 4
            level >= 11 -> 3
            level >= 5 -> 2
            else -> 1
        }
        if (multiplier == 1) return baseDice
        val match = Regex("^(\\d*)d(\\d+)(.*)$").find(baseDice.trim()) ?: return baseDice
        val baseCount = match.groupValues[1].toIntOrNull() ?: 1
        val sides = match.groupValues[2]
        val rest = match.groupValues[3]
        val newCount = baseCount * multiplier
        return "${newCount}d${sides}${rest}"
    }

    val CONSUMABLE_TABLE = listOf(
        ConsumableRule("Potion of Healing", healingExpr = "2d4+2", isConsumable = true),
        ConsumableRule("Greater Potion of Healing", healingExpr = "4d4+4", isConsumable = true),
        ConsumableRule("Rations", healingExpr = "1d4+1", isConsumable = true),
        ConsumableRule("Torch", healingExpr = "", isConsumable = true),
        ConsumableRule("Antitoxin", healingExpr = "", isConsumable = true)
    )

    fun findConsumableRule(itemName: String): ConsumableRule? {
        val clean = itemName.trim().lowercase()
        val exactOrMatch = CONSUMABLE_TABLE.firstOrNull { it.name.lowercase() == clean || clean.contains(it.name.lowercase()) || it.name.lowercase().contains(clean) }
        if (exactOrMatch != null) return exactOrMatch
        if (clean.contains("potion")) {
            return ConsumableRule(itemName, healingExpr = "1d4+1", isConsumable = true)
        }
        return null
    }

    val ACTION_VERBS = setOf(
        "use", "drink", "eat", "throw", "toss", "equip", "wield", "draw", "fire", "light", "read", "open"
    )

    val BODY_OR_SCENERY_PHRASES = setOf(
        "draw closer", "draw near", "draw back",
        "open door", "open the door", "open chest", "open the chest", "open window", "open the window", "open gate", "open the gate",
        "light fire", "light a fire"
    )

    fun findMissingItemNoun(
        text: String,
        sheet: CharacterSheet,
        latestDmNarration: String = ""
    ): String? {
        val cleanText = text.trim().lowercase()
        if (cleanText.isBlank()) return null

        val words = cleanText.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size < 2) return null

        val verb = words[0]
        if (!ACTION_VERBS.contains(verb)) return null

        if (BODY_OR_SCENERY_PHRASES.any { cleanText.contains(it) }) return null

        val stopWords = setOf("a", "an", "the", "my", "our", "some", "this", "that", "at", "to", "on")
        val nounWords = words.drop(1).filterNot { stopWords.contains(it) }
        if (nounWords.isEmpty()) return null

        val objectNoun = nounWords.joinToString(" ")

        if (setOf("closer", "near", "back", "away", "in", "out").contains(objectNoun)) return null

        fun containsNoun(fullName: String, noun: String): Boolean {
            val regex = Regex("\\b" + Regex.escape(noun) + "\\b", RegexOption.IGNORE_CASE)
            return regex.containsMatchIn(fullName) || fullName.lowercase().contains(noun.lowercase())
        }

        val hasInInventory = sheet.inventory.any { containsNoun(it.name, objectNoun) || containsNoun(objectNoun, it.name) }
        val hasInAttacks = sheet.attacks.any { containsNoun(it.name, objectNoun) || containsNoun(objectNoun, it.name) }
        val hasInSpells = sheet.spells.any { containsNoun(it.name, objectNoun) || containsNoun(objectNoun, it.name) }

        if (hasInInventory || hasInAttacks || hasInSpells) return null

        if (latestDmNarration.isNotBlank()) {
            val cleanNarration = latestDmNarration.lowercase()
            for (nw in nounWords) {
                val regex = Regex("\\b" + Regex.escape(nw) + "\\b", RegexOption.IGNORE_CASE)
                if (regex.containsMatchIn(cleanNarration)) {
                    return null
                }
            }
        }

        return objectNoun
    }
}
