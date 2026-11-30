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
    val passivePerception: Int = 10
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
                passivePerception = o.optInt("passivePerception", tpl.passivePerception)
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
    val lootReward: LootReward? = null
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
    val grid: BattleGrid = BattleGrid()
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
                grid = g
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

    fun parseNpcStats(statsText: String, defaultName: String, level: Int = 1): EnemyStats {
        val hpMatch = Regex("HP\\s*(\\d+)", RegexOption.IGNORE_CASE).find(statsText)
        val acMatch = Regex("AC\\s*(\\d+)", RegexOption.IGNORE_CASE).find(statsText)
        val atkMatch = Regex("([A-Za-z ]+?)\\s*([+-]\\d+)\\s*(?:\\(([^)]+)\\))?", RegexOption.IGNORE_CASE)
            .findAll(statsText)
            .firstOrNull { m ->
                val n = m.groupValues[1].trim().uppercase()
                n != "HP" && n != "AC" && !n.endsWith("HP") && !n.endsWith("AC")
            }

        val tpl = EnemyTemplates.find(defaultName)
        val defaultStats = AttackDetector.defaultEnemyStats(defaultName, level)
        val extraLevels = (level - 1).coerceAtLeast(0)
        val roleHpStep = when (tpl.role) {
            "elite" -> 8
            "brute", "tough" -> 6
            else -> 4
        }
        val scaledDefaultHp = if (extraLevels > 0) defaultStats.first + extraLevels * roleHpStep else defaultStats.first
        val scaledDefaultAc = if (extraLevels > 0) (defaultStats.second + extraLevels / 3).coerceAtMost(19) else defaultStats.second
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
        isMelee: Boolean = true
    ): AttackResolution {
        val d20 = DiceRoller.rollD20(attackBonus, mode, random)
        val isNat20 = d20.kept == 20
        val isNat1 = d20.kept == 1
        val isHit = if (isNat20) true else if (isNat1) false else (d20.total >= targetAc)
        val isCrit = isNat20 || (isHit && RulesEngine.isAutoCrit(targetConditions, isMelee))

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

    fun processCombatRound(
        currentState: CombatState,
        playerSheet: CharacterSheet,
        playerAttack: Attack?,
        targetEnemyId: String?,
        customPlayerAction: String? = null,
        isDeathSave: Boolean = false,
        mode: RollMode = RollMode.NORMAL,
        random: Random = Random.Default
    ): CombatRoundResult {
        var currentSheet = playerSheet
        val updatedEnemies = currentState.enemies.map { it.copy() }.toMutableList()
        var playerAttackRes: AttackResolution? = null
        val enemyAttackResList = mutableListOf<AttackResolution>()
        val dmPieces = mutableListOf<String>()
        val logPieces = mutableListOf<String>()

        // 1. Player Turn
        if (isDeathSave || customPlayerAction == "Death save") {
            val d20 = DiceRoller.rollD20(0, mode, random)
            when {
                d20.kept == 20 -> {
                    currentSheet = currentSheet.copy(hp = 1, deathSaveSuccesses = 0, deathSaveFailures = 0)
                        .withoutCondition("unconscious")
                    dmPieces.add("You rolled a natural 20 on your death save! You recover 1 HP and regain consciousness.")
                    logPieces.add("🌟 Natural 20 death save! Recovered 1 HP.")
                }
                d20.kept == 1 -> {
                    val fails = currentSheet.deathSaveFailures + 2
                    currentSheet = currentSheet.copy(deathSaveFailures = fails)
                    if (fails >= 3) {
                        dmPieces.add("You rolled a natural 1 on your death save (2 failures) and succumbed to your injuries.")
                        logPieces.add("💀 Natural 1 death save! You died.")
                    } else {
                        dmPieces.add("You rolled a natural 1 on your death save (2 failures).")
                        logPieces.add("💔 Natural 1 death save! ($fails/3 failures)")
                    }
                }
                d20.kept >= 10 -> {
                    val succ = currentSheet.deathSaveSuccesses + 1
                    currentSheet = currentSheet.copy(deathSaveSuccesses = succ)
                    if (succ >= 3) {
                        dmPieces.add("You succeeded on a death save and stabilized.")
                        logPieces.add("💚 Death save success ($succ/3). You stabilized.")
                    } else {
                        dmPieces.add("You succeeded on a death save.")
                        logPieces.add("💚 Death save success ($succ/3)")
                    }
                }
                else -> {
                    val fails = currentSheet.deathSaveFailures + 1
                    currentSheet = currentSheet.copy(deathSaveFailures = fails)
                    if (fails >= 3) {
                        dmPieces.add("You failed a death save and succumbed to your injuries.")
                        logPieces.add("💀 Death save failure! You died.")
                    } else {
                        dmPieces.add("You failed a death save.")
                        logPieces.add("💔 Death save failure ($fails/3)")
                    }
                }
            }
        } else if (customPlayerAction != null) {
            dmPieces.add(customPlayerAction)
            logPieces.add("✨ $customPlayerAction")
        } else if (playerAttack != null && targetEnemyId != null) {
            val targetIndex = updatedEnemies.indexOfFirst { it.id == targetEnemyId && !it.isDown }
            val enemyToAttack = if (targetIndex >= 0) updatedEnemies[targetIndex] else updatedEnemies.firstOrNull { !it.isDown }

            if (enemyToAttack != null) {
                val atkRes = resolveAttack(
                    attackerName = playerSheet.name,
                    targetName = enemyToAttack.label,
                    attackBonus = playerAttack.bonus,
                    targetAc = enemyToAttack.ac,
                    damageExpr = playerAttack.damage,
                    targetHp = enemyToAttack.hp,
                    targetHpMax = enemyToAttack.hpMax,
                    mode = mode,
                    random = random
                )
                playerAttackRes = atkRes
                val idx = updatedEnemies.indexOfFirst { it.id == enemyToAttack.id }
                if (idx >= 0) {
                    updatedEnemies[idx] = updatedEnemies[idx].copy(hp = atkRes.targetHpAfter)
                }

                val desc = enemyDescriptor(atkRes.targetHpAfter, enemyToAttack.hpMax)
                if (atkRes.isHit) {
                    dmPieces.add("You hit ${enemyToAttack.label}, he is $desc.")
                    logPieces.add("⚔️ You hit ${enemyToAttack.label} with ${playerAttack.name} for ${atkRes.damageResult?.total ?: 0} dmg ($desc)")
                } else {
                    dmPieces.add("You miss ${enemyToAttack.label}.")
                    logPieces.add("🛡️ You missed ${enemyToAttack.label} with ${playerAttack.name}")
                }
            }
        }

        val playerDead = currentSheet.deathSaveFailures >= 3
        val allEnemiesDead = updatedEnemies.all { it.isDown }

        // 2. Enemy Turns (if player is not dead and enemies are alive and player is not stabilized)
        if (!playerDead && !allEnemiesDead && currentSheet.deathSaveSuccesses < 3) {
            for (enemy in updatedEnemies.filter { !it.isDown }) {
                val eRes = resolveAttack(
                    attackerName = enemy.label,
                    targetName = playerSheet.name,
                    attackBonus = enemy.attackBonus,
                    targetAc = currentSheet.ac,
                    damageExpr = enemy.damageExpr,
                    targetHp = currentSheet.hp,
                    targetHpMax = currentSheet.hpMax,
                    mode = RollMode.NORMAL,
                    random = random
                )
                enemyAttackResList.add(eRes)

                if (eRes.isHit) {
                    if (currentSheet.hp == 0) {
                        val fails = currentSheet.deathSaveFailures + (if (eRes.isCrit) 2 else 1)
                        currentSheet = currentSheet.copy(deathSaveFailures = fails)
                        if (fails >= 3) {
                            dmPieces.add("${enemy.label} strikes you while down! You have succumbed to your injuries.")
                            logPieces.add("💀 ${enemy.label} hit you while down! You died.")
                            break
                        } else {
                            dmPieces.add("${enemy.label} hits you while down! ($fails/3 failed saves).")
                            logPieces.add("💥 ${enemy.label} hit you while down! ($fails/3 failed saves)")
                        }
                    } else {
                        val dmg = eRes.damageResult?.total ?: 0
                        currentSheet = currentSheet.withHpChange(-dmg)
                        if (currentSheet.hp == 0) {
                            currentSheet = currentSheet.withCondition("unconscious")
                            dmPieces.add("${enemy.label} hits you for $dmg damage! You fall unconscious at 0 HP.")
                            logPieces.add("💥 ${enemy.label} hit you for $dmg dmg (0 HP, down!)")
                        } else {
                            val pDesc = playerDescriptor(currentSheet.hp, currentSheet.hpMax)
                            dmPieces.add("${enemy.label} hits you. You are $pDesc.")
                            logPieces.add("💥 ${enemy.label} hit you for $dmg dmg (${currentSheet.hp}/${currentSheet.hpMax} HP)")
                        }
                    }
                } else {
                    dmPieces.add("${enemy.label} misses you.")
                    logPieces.add("🛡️ ${enemy.label} missed you")
                }

                if (currentSheet.deathSaveFailures >= 3) {
                    break
                }
            }
        }

        val victory = updatedEnemies.all { it.isDown }
        val defeat = currentSheet.deathSaveFailures >= 3
        val ended = victory || defeat

        val loot = if (victory) DndRules.rollLoot(updatedEnemies, currentSheet.level, random) else null

        val nextRound = if (ended) currentState.round else currentState.round + 1
        val nextCombatState = if (ended) CombatState.EMPTY else currentState.copy(
            round = nextRound,
            enemies = updatedEnemies,
            turnIndex = currentState.turnOrder.indexOf("player").let { if (it >= 0) it else 0 }
        )

        val dmCombatMessage = "[COMBAT] " + dmPieces.joinToString(" ")

        return CombatRoundResult(
            playerAttack = playerAttackRes,
            enemyAttacks = enemyAttackResList,
            updatedCombatState = nextCombatState,
            updatedSheet = currentSheet,
            combatEnded = ended,
            victory = victory,
            defeat = defeat,
            dmCombatMessage = dmCombatMessage,
            logSummary = logPieces.joinToString("\n"),
            lootReward = loot
        )
    }

    fun parseEncounterTag(text: String): List<Pair<String, Int>> {
        val regex = Regex("\\[ENCOUNTER:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        val match = regex.find(text) ?: return emptyList()
        val content = match.groupValues[1]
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
        playerLevel: Int = 1
    ): CombatState {
        val existingEnemies = currentState.enemies.toMutableList()
        val isAlreadyActive = currentState.active
        val battleGrid = if (isAlreadyActive) {
            currentState.grid
        } else {
            BattleMap.generateForScene(sceneLocation, sceneDescription)
        }
        val playerX = if (isAlreadyActive) currentState.playerX else BattleMap.DEFAULT_PLAYER_X
        val playerY = if (isAlreadyActive) currentState.playerY else BattleMap.DEFAULT_PLAYER_Y

        val occupiedPositions = mutableSetOf(GridPos(playerX, playerY))
        existingEnemies.filter { !it.isDown }.forEach { occupiedPositions.add(GridPos(it.x, it.y)) }

        val newEnemies = mutableListOf<Enemy>()
        for ((rawBaseName, requestedCount) in encounterPairs) {
            val baseName = rawBaseName.trim()
            val cleanBaseName = baseName.lowercase().replace(Regex("\\s+\\d+$"), "")

            val isAlreadyPresent = existingEnemies.any {
                val existingClean = it.baseName.lowercase().replace(Regex("\\s+\\d+$"), "")
                existingClean == cleanBaseName
            }
            if (isAlreadyPresent) continue

            val isNamedCharacter = namedNpcList.any { it.equals(baseName, ignoreCase = true) } ||
                    !AttackDetector.isGenericCreature(baseName)

            val allowedCount = if (isNamedCharacter) 1 else requestedCount

            val stats = npcStatsMap[cleanBaseName]
                ?: parseNpcStats("", baseName, playerLevel)

            for (i in 1..allowedCount) {
                val label = if (allowedCount > 1) "$baseName $i" else baseName
                val eInitRoll = random.nextInt(1, 21)
                val spawnIdx = existingEnemies.size + newEnemies.size
                val spawnPos = BattleMap.pickSpawnPosition(battleGrid, spawnIdx, occupiedPositions)
                occupiedPositions.add(spawnPos)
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
                    bonusActionName = stats.bonusActionName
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
            return CombatState(
                active = true,
                round = 1,
                enemies = allEnemies,
                turnOrder = turnOrder,
                turnIndex = playerIdx,
                playerInitiative = pTotalInit,
                playerX = playerX,
                playerY = playerY,
                grid = battleGrid
            )
        }
    }
}
