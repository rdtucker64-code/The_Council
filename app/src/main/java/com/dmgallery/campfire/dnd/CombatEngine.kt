package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

data class Enemy(
    val id: String,
    val baseName: String,
    val label: String,
    val hpMax: Int,
    var hp: Int,
    val ac: Int,
    val attackName: String = "Attack",
    val attackBonus: Int = 3,
    val damageExpr: String = "1d6+1",
    val initMod: Int = 0,
    var initiative: Int = 0,
    val activeConditions: List<ActiveCondition> = emptyList(),
    val resistances: List<String> = emptyList(),
    val vulnerabilities: List<String> = emptyList(),
    val immunities: List<String> = emptyList(),
    val x: Int = 4,
    val y: Int = 2,
    val rangedAttackName: String = "",
    val rangedAttackBonus: Int = 0,
    val rangedDamageExpr: String = "",
    val rangedRangeSpaces: Int = 0,
    val speedSpaces: Int = 6,
    val bonusActionName: String = "",
    val passivePerception: Int = 10,
    val sourceNpcId: String = ""
) {
    val isDown: Boolean get() = hp <= 0
    val isBloodied: Boolean get() = hp > 0 && hp <= hpMax / 2
    val hasRangedAttack: Boolean get() = rangedAttackName.isNotBlank() && rangedRangeSpaces > 0

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("baseName", baseName)
        put("label", label)
        put("hpMax", hpMax)
        put("hp", hp)
        put("ac", ac)
        put("attackName", attackName)
        put("attackBonus", attackBonus)
        put("damageExpr", damageExpr)
        put("initMod", initMod)
        put("initiative", initiative)
        put("activeConditions", JSONArray(activeConditions.map { JSONObject().put("n", it.name).put("d", it.durationRounds) }))
        put("resistances", JSONArray(resistances))
        put("vulnerabilities", JSONArray(vulnerabilities))
        put("immunities", JSONArray(immunities))
        put("x", x)
        put("y", y)
        put("rangedAttackName", rangedAttackName)
        put("rangedAttackBonus", rangedAttackBonus)
        put("rangedDamageExpr", rangedDamageExpr)
        put("rangedRangeSpaces", rangedRangeSpaces)
        put("speedSpaces", speedSpaces)
        put("bonusActionName", bonusActionName)
        put("passivePerception", passivePerception)
        if (sourceNpcId.isNotBlank()) put("sourceNpcId", sourceNpcId)
    }

    companion object {
        fun fromJson(o: JSONObject): Enemy {
            val conds = o.optJSONArray("activeConditions")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { ActiveCondition(it.optString("n"), it.optInt("d", -1)) }
                }
            } ?: emptyList()
            fun strList(key: String): List<String> = o.optJSONArray(key)?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()

            val base = o.optString("baseName")
            val tpl = EnemyTemplates.find(base.ifBlank { o.optString("label", "Enemy") })

            return Enemy(
                id = o.optString("id"),
                baseName = base,
                label = o.optString("label"),
                hpMax = o.optInt("hpMax", tpl.hp),
                hp = o.optInt("hp", tpl.hp),
                ac = o.optInt("ac", tpl.ac),
                attackName = o.optString("attackName", tpl.attackName).let { if (it == "Attack") tpl.attackName else it },
                attackBonus = o.optInt("attackBonus", tpl.attackBonus),
                damageExpr = o.optString("damageExpr", tpl.damageExpr),
                initMod = o.optInt("initMod", tpl.initMod),
                initiative = o.optInt("initiative", 0),
                activeConditions = conds,
                resistances = strList("resistances"),
                vulnerabilities = strList("vulnerabilities"),
                immunities = strList("immunities"),
                x = o.optInt("x", 4),
                y = o.optInt("y", 2),
                rangedAttackName = o.optString("rangedAttackName", tpl.rangedAttackName),
                rangedAttackBonus = o.optInt("rangedAttackBonus", tpl.rangedAttackBonus),
                rangedDamageExpr = o.optString("rangedDamageExpr", tpl.rangedDamageExpr),
                rangedRangeSpaces = o.optInt("rangedRangeSpaces", tpl.rangedRangeSpaces),
                speedSpaces = o.optInt("speedSpaces", tpl.speedSpaces),
                bonusActionName = o.optString("bonusActionName", tpl.bonusActionName),
                passivePerception = o.optInt("passivePerception", tpl.passivePerception),
                sourceNpcId = o.optString("sourceNpcId", "")
            )
        }
    }
}

data class EnemyStats(
    val hpMax: Int,
    val ac: Int,
    val attackBonus: Int,
    val damageExpr: String,
    val attackName: String = "Club",
    val rangedAttackName: String = "",
    val rangedAttackBonus: Int = 0,
    val rangedDamageExpr: String = "",
    val rangedRangeSpaces: Int = 0,
    val speedSpaces: Int = 6,
    val bonusActionName: String = "",
    val initMod: Int = 1,
    val passivePerception: Int = 10
)

data class DamageRollResult(
    val diceRolls: List<Int>,
    val modifier: Int,
    val total: Int,
    val isCrit: Boolean,
    val rawExpr: String
)

data class AttackResolution(
    val attackerName: String,
    val targetName: String,
    val d20Result: D20Result,
    val targetAc: Int,
    val isHit: Boolean,
    val isCrit: Boolean,
    val damageResult: DamageRollResult?,
    val targetHpBefore: Int,
    val targetHpAfter: Int,
    val targetHpMax: Int
)

data class CombatRoundResult(
    val playerAttack: AttackResolution?,
    val enemyAttacks: List<AttackResolution>,
    val updatedCombatState: CombatState,
    val updatedSheet: CharacterSheet,
    val combatEnded: Boolean,
    val victory: Boolean,
    val defeat: Boolean,
    val fled: Boolean = false,
    val dmCombatMessage: String,
    val logSummary: String,
    val lootReward: LootReward? = null,
    val moveAnimations: List<ActorMoveAnimation> = emptyList()
)

data class CombatState(
    val active: Boolean,
    val round: Int,
    val enemies: List<Enemy>,
    val turnOrder: List<String>,
    val turnIndex: Int,
    val playerInitiative: Int?,
    val playerX: Int = BattleMap.DEFAULT_PLAYER_X,
    val playerY: Int = BattleMap.DEFAULT_PLAYER_Y,
    val grid: BattleGrid = BattleGrid(),
    val playerElevatedObjectId: String = "",
    val encounterId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("active", active)
        put("round", round)
        put("enemies", JSONArray(enemies.map { it.toJson() }))
        put("turnOrder", JSONArray(turnOrder))
        put("turnIndex", turnIndex)
        if (playerInitiative != null) put("playerInitiative", playerInitiative)
        put("playerX", playerX)
        put("playerY", playerY)
        put("grid", grid.toJson())
        if (playerElevatedObjectId.isNotBlank()) put("playerElevatedObjectId", playerElevatedObjectId)
        if (encounterId.isNotBlank()) put("encounterId", encounterId)
    }

    companion object {
        val EMPTY = CombatState(false, 1, emptyList(), emptyList(), 0, null)

        fun fromJson(o: JSONObject?): CombatState {
            if (o == null || !o.optBoolean("active", false)) return EMPTY
            val enemies = o.optJSONArray("enemies")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Enemy.fromJson(it) } }
            } ?: emptyList()
            val turnOrder = o.optJSONArray("turnOrder")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            } ?: emptyList()
            val g = BattleGrid.fromJson(o.optJSONObject("grid")) ?: BattleGrid()
            return CombatState(
                active = true,
                round = o.optInt("round", 1),
                enemies = enemies,
                turnOrder = turnOrder,
                turnIndex = o.optInt("turnIndex", 0),
                playerInitiative = if (o.has("playerInitiative")) o.optInt("playerInitiative") else null,
                playerX = o.optInt("playerX", BattleMap.DEFAULT_PLAYER_X).coerceIn(0, g.width - 1),
                playerY = o.optInt("playerY", BattleMap.DEFAULT_PLAYER_Y).coerceIn(0, g.height - 1),
                grid = g,
                playerElevatedObjectId = o.optString("playerElevatedObjectId", ""),
                encounterId = o.optString("encounterId", "")
            )
        }
    }
}

object CombatEngine {

    fun enemyDescriptor(hp: Int, hpMax: Int): String = when {
        hp <= 0 -> "dead"
        hp <= hpMax * 0.25f -> "nearly dead"
        hp <= hpMax * 0.74f -> "bloodied"
        hp < hpMax -> "hurt"
        else -> "unhurt"
    }

    fun playerDescriptor(hp: Int, hpMax: Int): String = when {
        hp <= 0 -> "unconscious"
        hp <= hpMax * 0.5f -> "bloodied"
        hp < hpMax -> "hurt"
        else -> "healthy"
    }

    fun parseAndRollDamage(
        expr: String,
        isCrit: Boolean,
        random: Random = Random.Default
    ): DamageRollResult {
        val clean = expr.trim()

        val diceRegex = Regex("(?i)(?:(\\d*)\\s*d\\s*(\\d+))(?:\\s*([+-])\\s*(\\d+))?", RegexOption.IGNORE_CASE)
        val bareNumRegex = Regex("\\b(\\d+)\\b")

        val diceMatch = diceRegex.find(clean)
        val bareMatch = if (diceMatch == null) bareNumRegex.find(clean) else null

        return when {
            diceMatch != null -> {
                val rawCountStr = diceMatch.groupValues[1]
                val baseCount = if (rawCountStr.isBlank()) 1 else (rawCountStr.toIntOrNull() ?: 1)
                val sides = diceMatch.groupValues[2].toIntOrNull() ?: 4
                val sign = diceMatch.groupValues[3]
                val modVal = diceMatch.groupValues[4].toIntOrNull() ?: 0
                val flatMod = if (sign == "-") -modVal else modVal

                val diceCount = if (isCrit) baseCount * 2 else baseCount
                val rolls = (1..diceCount).map { random.nextInt(1, sides + 1) }
                val total = (rolls.sum() + flatMod).coerceAtLeast(1)
                DamageRollResult(rolls, flatMod, total, isCrit, clean)
            }
            bareMatch != null -> {
                val flatVal = bareMatch.groupValues[1].toIntOrNull() ?: 0
                DamageRollResult(emptyList(), flatVal, flatVal.coerceAtLeast(1), isCrit, clean)
            }
            else -> {
                val diceCount = if (isCrit) 2 else 1
                val rolls = (1..diceCount).map { random.nextInt(1, 5) }
                DamageRollResult(rolls, 0, rolls.sum(), isCrit, "1d4")
            }
        }
    }

    private val ARMED_COMBATANT_ROLE_REGEX = Regex(
        "\\b(guard|soldier|watch|knight|warden|sentinel|enforcer|patrol|militia|bandit|raider|brigand|marauder|assassin|cultist|thug|cutthroat|pirate|corsair|mercenary|warrior|fighter|barbarian|champion|boss|captain|warlord|monster|beast|goblin|orc|ogre|skeleton|zombie|wolf|spider|gnoll|ghoul|bugbear|hobgoblin)\\b",
        RegexOption.IGNORE_CASE
    )

    private val CIVILIAN_NONCOMBATANT_ROLE_REGEX = Regex(
        "\\b(merchant|proprietor|shopkeeper|vendor|trader|stall|artisan|craftsman|smith|blacksmith|armorer|antiquarian|baker|clothier|weaver|tinker|tinkerer|scholar|sage|librarian|clerk|scribe|herbalist|apothecary|healer|farmer|villager|commoner|citizen|townsfolk|resident|bard|innkeeper|barkeep|tavern|courier|broker|fixer|caretaker|mystic|relic|curio|collector|local\\s+contact|acquaintance)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isCivilianNonCombatantRole(roleHint: String): Boolean {
        val clean = roleHint.trim()
        if (clean.isBlank()) return false
        if (ARMED_COMBATANT_ROLE_REGEX.containsMatchIn(clean)) return false
        return CIVILIAN_NONCOMBATANT_ROLE_REGEX.containsMatchIn(clean)
    }

    fun parseNpcStats(statsText: String, defaultName: String, level: Int = 1, roleHint: String = ""): EnemyStats {
        val hpMatch = Regex("HP\\s*(\\d+)", RegexOption.IGNORE_CASE).find(statsText)
        val acMatch = Regex("AC\\s*(\\d+)", RegexOption.IGNORE_CASE).find(statsText)
        val atkMatch = Regex("([A-Za-z ]+?)\\s*([+-]\\d+)\\s*(?:\\(([^)]+)\\))?", RegexOption.IGNORE_CASE)
            .findAll(statsText)
            .firstOrNull { m ->
                val n = m.groupValues[1].trim().uppercase()
                n != "HP" && n != "AC" && !n.endsWith("HP") && !n.endsWith("AC")
            }

        val tpl = if (statsText.isBlank() && isCivilianNonCombatantRole(roleHint)) {
            EnemyTemplates.TABLE.first { it.name == "Commoner" }
        } else {
            EnemyTemplates.find(defaultName)
        }
        val extraLevels = (level - 1).coerceAtLeast(0)
        val roleHpStep = when (tpl.role) {
            "elite" -> 8
            "brute", "tough" -> 6
            else -> 4
        }
        val scaledDefaultHp = if (extraLevels > 0) tpl.hp + extraLevels * roleHpStep else tpl.hp
        val scaledDefaultAc = if (extraLevels > 0) (tpl.ac + extraLevels / 3).coerceAtMost(19) else tpl.ac
        val hp = hpMatch?.groupValues?.get(1)?.toIntOrNull() ?: scaledDefaultHp
        val ac = acMatch?.groupValues?.get(1)?.toIntOrNull() ?: scaledDefaultAc

        val parsedWeaponName = atkMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
        val levelBonusDelta = extraLevels / 2
        val atkBonus = atkMatch?.groupValues?.get(2)?.toIntOrNull() ?: (tpl.attackBonus + levelBonusDelta)
        val dmgExpr = atkMatch?.groupValues?.get(3)?.trim()?.ifBlank { null } ?: tpl.damageExpr

        val ppMatch = Regex("(?:PP|Passive\\s*Perception)\\s*(\\d+)", RegexOption.IGNORE_CASE).find(statsText)
        val passivePerception = ppMatch?.groupValues?.get(1)?.toIntOrNull() ?: tpl.passivePerception

        return if (parsedWeaponName != null && DndRules.isRangedWeapon(parsedWeaponName)) {
            val wInfo = DndRules.findWeaponInfo(parsedWeaponName)
            EnemyStats(
                hpMax = hp,
                ac = ac,
                attackBonus = atkBonus,
                damageExpr = "1d4+1 bludgeoning",
                attackName = "Dagger",
                rangedAttackName = parsedWeaponName,
                rangedAttackBonus = atkBonus,
                rangedDamageExpr = dmgExpr,
                rangedRangeSpaces = wInfo?.normalRangeSpaces ?: 12,
                speedSpaces = tpl.speedSpaces,
                bonusActionName = tpl.bonusActionName,
                initMod = tpl.initMod,
                passivePerception = passivePerception
            )
        } else {
            val meleeWeapon = parsedWeaponName ?: tpl.attackName
            val wInfo = DndRules.findWeaponInfo(meleeWeapon)
            val hasThrown = wInfo?.isThrown == true
            EnemyStats(
                hpMax = hp,
                ac = ac,
                attackBonus = atkBonus,
                damageExpr = dmgExpr,
                attackName = meleeWeapon,
                rangedAttackName = if (tpl.rangedAttackName.isNotBlank()) tpl.rangedAttackName else if (hasThrown) "Thrown $meleeWeapon" else "",
                rangedAttackBonus = if (tpl.rangedAttackName.isNotBlank()) tpl.rangedAttackBonus else if (hasThrown) atkBonus else 0,
                rangedDamageExpr = if (tpl.rangedAttackName.isNotBlank()) tpl.rangedDamageExpr else if (hasThrown) dmgExpr else "",
                rangedRangeSpaces = if (tpl.rangedAttackName.isNotBlank()) tpl.rangedRangeSpaces else if (hasThrown) (wInfo?.normalRangeSpaces ?: 4) else 0,
                speedSpaces = tpl.speedSpaces,
                bonusActionName = tpl.bonusActionName,
                initMod = tpl.initMod,
                passivePerception = passivePerception
            )
        }
    }

    fun resolveAttack(
        attackerName: String,
        targetName: String,
        attackBonus: Int,
        targetAc: Int,
        damageExpr: String,
        targetHp: Int,
        targetHpMax: Int,
        mode: RollMode = RollMode.NORMAL,
        random: Random = Random.Default,
        targetConditions: List<ActiveCondition> = emptyList(),
        isMelee: Boolean = true,
        critThreshold: Int = 20,
        forceAutoCritOnHit: Boolean = false
    ): AttackResolution {
        val d20 = DiceRoller.rollD20(attackBonus, mode, random)
        val isNatCrit = d20.kept >= critThreshold.coerceIn(2, 20)
        val isNat1 = d20.kept == 1
        val isHit = if (isNatCrit) true else if (isNat1) false else (d20.total >= targetAc)
        val isCrit = isNatCrit || (isHit && (forceAutoCritOnHit || RulesEngine.isAutoCrit(targetConditions, isMelee)))

        val damageResult = if (isHit) {
            parseAndRollDamage(damageExpr, isCrit, random)
        } else null

        val damageAmount = damageResult?.total ?: 0
        val hpAfter = (targetHp - damageAmount).coerceAtLeast(0)

        DndLogger.logEvent(
            "Attack: $attackerName -> $targetName | Mode: $mode | D20: ${d20.kept} + $attackBonus = ${d20.total} vs AC $targetAc | " +
            "Result: ${if (isCrit) "CRIT HIT" else if (isHit) "HIT" else "MISS"} | Damage: ${damageResult?.total ?: 0} ($damageExpr) | " +
            "Target HP: $targetHp -> $hpAfter/$targetHpMax"
        )

        return AttackResolution(
            attackerName = attackerName,
            targetName = targetName,
            d20Result = d20,
            targetAc = targetAc,
            isHit = isHit,
            isCrit = isCrit,
            damageResult = damageResult,
            targetHpBefore = targetHp,
            targetHpAfter = hpAfter,
            targetHpMax = targetHpMax
        )
    }

    fun parseEncounterTag(text: String): List<Pair<String, Int>> {
        val regex = Regex("\\[ENCOUNTER:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        val match = regex.find(text) ?: return emptyList()
        return parseEnemyCountList(match.groupValues[1])
    }

    fun parseReinforcementsTag(text: String): List<Pair<String, Int>> {
        val regex = Regex("\\[REINFORCEMENTS:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        val match = regex.find(text) ?: return emptyList()
        return parseEnemyCountList(match.groupValues[1])
    }

    private fun parseEnemyCountList(content: String): List<Pair<String, Int>> {
        val parts = content.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val result = mutableListOf<Pair<String, Int>>()
        var totalCount = 0

        for (part in parts) {
            if (totalCount >= 12) break
            var name = part
            var count = 1

            val xMatch = Regex("(?i)x\\s*(\\d+)").find(name)
            val numPrefixMatch = Regex("(?i)^(\\d+)\\s*x\\s*").find(name)
            val parenMatch = Regex("\\((\\d+)\\)").find(name)

            when {
                xMatch != null -> {
                    count = xMatch.groupValues[1].toIntOrNull() ?: 1
                    name = name.replace(xMatch.value, "").trim()
                }
                numPrefixMatch != null -> {
                    count = numPrefixMatch.groupValues[1].toIntOrNull() ?: 1
                    name = name.replace(numPrefixMatch.value, "").trim()
                }
                parenMatch != null -> {
                    count = parenMatch.groupValues[1].toIntOrNull() ?: 1
                    name = name.replace(parenMatch.value, "").trim()
                }
            }
            name = name.trim().trimEnd(',', ';')
            if (name.isNotBlank()) {
                val allowed = minOf(count, 12 - totalCount)
                if (allowed > 0) {
                    result.add(name to allowed)
                    totalCount += allowed
                }
            }
        }
        return result
    }

    fun parseCombatEndTag(text: String): Boolean {
        return text.contains("[COMBAT END]", ignoreCase = true)
    }

    fun computeTurnOrder(playerInit: Int, playerDexMod: Int, enemies: List<Enemy>): List<String> {
        val list = mutableListOf<Triple<String, Int, Int>>()
        list.add(Triple("player", playerInit, playerDexMod))
        for (e in enemies) {
            list.add(Triple(e.id, e.initiative, e.initMod))
        }

        list.sortWith(compareByDescending<Triple<String, Int, Int>> { it.second }
            .thenByDescending { it.third }
            .thenBy { if (it.first == "player") 0 else 1 })

        return list.map { it.first }
    }

    fun startOrUpdateCombat(
        currentState: CombatState,
        encounterPairs: List<Pair<String, Int>>,
        playerDexMod: Int = 0,
        random: Random = Random.Default,
        npcStatsMap: Map<String, EnemyStats> = emptyMap(),
        namedNpcList: List<String> = emptyList(),
        sceneLocation: String = "Battlefield",
        sceneDescription: String = "",
        playerLevel: Int = 1,
        existingRoomGrid: BattleGrid? = null,
        initialPlayerX: Int? = null,
        initialPlayerY: Int? = null,
        initialPlayerElevatedObjectId: String = "",
        knownNpcPositions: Map<String, GridPos> = emptyMap(),
        isReinforcements: Boolean = false,
        encounterId: String = "",
        enemyNpcIdByName: Map<String, String> = emptyMap(),
        preferAdjacentForFirstEnemy: Boolean = false,
        enemyRoleByName: Map<String, String> = emptyMap()
    ): CombatState {
        val isAlreadyActive = currentState.active
        // Labeled-reinforcements ruling: unlabeled repeat [ENCOUNTER: ...] while combat is active
        // is treated as a duplicate and ignored without resetting HP, round, or spawning extra foes.
        if (isAlreadyActive && !isReinforcements) {
            return currentState
        }
        val existingEnemies = currentState.enemies.toMutableList()
        val battleGrid = when {
            isAlreadyActive -> currentState.grid
            existingRoomGrid != null -> existingRoomGrid
            else -> BattleMap.generateForScene(sceneLocation, sceneDescription)
        }
        val playerX = when {
            isAlreadyActive -> currentState.playerX
            initialPlayerX != null -> initialPlayerX.coerceIn(0, battleGrid.width - 1)
            else -> BattleMap.DEFAULT_PLAYER_X.coerceIn(0, battleGrid.width - 1)
        }
        val playerY = when {
            isAlreadyActive -> currentState.playerY
            initialPlayerY != null -> initialPlayerY.coerceIn(0, battleGrid.height - 1)
            else -> BattleMap.DEFAULT_PLAYER_Y.coerceIn(0, battleGrid.height - 1)
        }
        val playerElevatedId = if (isAlreadyActive) currentState.playerElevatedObjectId else initialPlayerElevatedObjectId

        val occupiedPositions = mutableSetOf(GridPos(playerX, playerY))
        existingEnemies.filter { !it.isDown }.forEach { occupiedPositions.add(GridPos(it.x, it.y)) }

        val newEnemies = mutableListOf<Enemy>()
        for ((rawBaseName, requestedCount) in encounterPairs) {
            val baseName = rawBaseName.trim()
            val cleanBaseName = baseName.lowercase().replace(Regex("\\s+\\d+$"), "")

            val isNamedCharacter = namedNpcList.any { it.equals(baseName, ignoreCase = true) } ||
                    !AttackDetector.isGenericCreature(baseName)

            val existingSameTypeCount = existingEnemies.count {
                val existingClean = it.baseName.lowercase().replace(Regex("\\s+\\d+$"), "")
                existingClean == cleanBaseName
            }
            if (isNamedCharacter && existingSameTypeCount > 0) continue

            val allowedCount = if (isNamedCharacter) 1 else requestedCount

            val roleHintForEnemy = enemyRoleByName.entries.firstOrNull { (name, _) ->
                name.equals(baseName, ignoreCase = true) || name.equals(cleanBaseName, ignoreCase = true)
            }?.value.orEmpty()
            val stats = npcStatsMap[cleanBaseName]
                ?: parseNpcStats("", baseName, playerLevel, roleHint = roleHintForEnemy)

            for (i in 1..allowedCount) {
                val num = existingSameTypeCount + i
                val label = if (allowedCount > 1 || existingSameTypeCount > 0) "$baseName $num" else baseName
                val eInitRoll = random.nextInt(1, 21)
                val spawnIdx = existingEnemies.size + newEnemies.size
                // Reuse the NPC's actual standing tile on the room map when fighting someone already in the room!
                val knownRoomPos = if (i == 1) {
                    knownNpcPositions[cleanBaseName]
                        ?: knownNpcPositions[baseName.lowercase()]
                        ?: knownNpcPositions.entries.firstOrNull { (k, _) ->
                            k.length >= 3 && (cleanBaseName.contains(k) || k.contains(cleanBaseName))
                        }?.value
                } else null
                val spawnPos = if (knownRoomPos != null &&
                    battleGrid.inBounds(knownRoomPos.x, knownRoomPos.y) &&
                    knownRoomPos !in occupiedPositions &&
                    battleGrid.tileAt(knownRoomPos.x, knownRoomPos.y).passable
                ) {
                    knownRoomPos
                } else if (preferAdjacentForFirstEnemy && i == 1 && existingEnemies.isEmpty() && newEnemies.isEmpty()) {
                    BattleMap.pickSpawnPosition(
                        battleGrid,
                        spawnIdx,
                        occupiedPositions,
                        preferAdjacentTo = GridPos(playerX, playerY)
                    )
                } else {
                    BattleMap.pickSpawnPosition(battleGrid, spawnIdx, occupiedPositions)
                }
                occupiedPositions.add(spawnPos)
                val mappedNpcId = if (i == 1) {
                    enemyNpcIdByName.entries.firstOrNull { (name, _) ->
                        name.equals(baseName, ignoreCase = true) || name.equals(label, ignoreCase = true)
                    }?.value.orEmpty()
                } else ""
                val newEnemy = Enemy(
                    id = java.util.UUID.randomUUID().toString(),
                    baseName = baseName,
                    label = label,
                    hpMax = stats.hpMax,
                    hp = stats.hpMax,
                    ac = stats.ac,
                    attackName = stats.attackName,
                    attackBonus = stats.attackBonus,
                    damageExpr = stats.damageExpr,
                    initMod = stats.initMod,
                    initiative = eInitRoll + stats.initMod,
                    x = spawnPos.x,
                    y = spawnPos.y,
                    rangedAttackName = stats.rangedAttackName,
                    rangedAttackBonus = stats.rangedAttackBonus,
                    rangedDamageExpr = stats.rangedDamageExpr,
                    rangedRangeSpaces = stats.rangedRangeSpaces,
                    speedSpaces = stats.speedSpaces,
                    bonusActionName = stats.bonusActionName,
                    sourceNpcId = mappedNpcId
                )
                newEnemies.add(newEnemy)
            }
        }

        if (isAlreadyActive) {
            if (newEnemies.isEmpty()) return currentState
            val updatedList = existingEnemies + newEnemies
            val turnOrder = computeTurnOrder(currentState.playerInitiative ?: 10, playerDexMod, updatedList)
            return currentState.copy(enemies = updatedList, turnOrder = turnOrder)
        } else {
            val allEnemies = existingEnemies + newEnemies
            if (allEnemies.isEmpty()) return CombatState.EMPTY
            val pInitRoll = random.nextInt(1, 21)
            val pTotalInit = pInitRoll + playerDexMod
            val turnOrder = computeTurnOrder(pTotalInit, playerDexMod, allEnemies)
            val playerIdx = turnOrder.indexOf("player").let { if (it >= 0) it else 0 }
            val resolvedEncounterId = encounterId.ifBlank { "enc_${java.util.UUID.randomUUID().toString().take(8)}" }
            return CombatState(
                active = true,
                round = 1,
                enemies = allEnemies,
                turnOrder = turnOrder,
                turnIndex = playerIdx,
                playerInitiative = pTotalInit,
                playerX = playerX,
                playerY = playerY,
                grid = battleGrid,
                playerElevatedObjectId = playerElevatedId,
                encounterId = resolvedEncounterId
            )
        }
    }
}
