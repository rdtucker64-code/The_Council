package com.dmgallery.campfire

import java.util.UUID
import kotlin.random.Random

// Turn-based combat layer. Sits on top of CombatEngine / RulesEngine / DndRules / BattleMap.
// Flow: player spends Movement / Action / Bonus Action / Reaction during their turn, taps End Turn
// (or auto-ends when all movement, action, and bonus action slots are used), then every enemy
// and companion moves and acts in initiative order until it is the player's turn again.

data class TurnEconomy(
    val actionUsed: Boolean = false,
    val bonusUsed: Boolean = false,
    val reactionUsed: Boolean = false,
    val attacksLeft: Int = 0,          // attacks remaining inside the Attack action already started
    val extraActions: Int = 0,         // from Action Surge
    val dodging: Boolean = false,      // attacks against you have disadvantage until your next turn
    val dashed: Boolean = false,
    val disengaged: Boolean = false,
    val sneakUsed: Boolean = false,    // Sneak Attack is once per turn
    val readiedReaction: String = "",  // "Shield" or "Uncanny Dodge", triggers when you are hit
    val acBonus: Int = 0,              // e.g. +5 from Shield until your next turn
    val movementLeft: Int = 6,         // remaining 5-ft grid spaces this turn
    val movementMax: Int = 6,          // total 5-ft grid spaces this turn
    val colossusSlayerUsed: Boolean = false // Hunter Ranger Colossus Slayer (once per turn)
) {
    val actionAvailable: Boolean get() = !actionUsed || extraActions > 0 || attacksLeft > 0
    val canStartAction: Boolean get() = !actionUsed || extraActions > 0

    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        put("actionUsed", actionUsed)
        put("bonusUsed", bonusUsed)
        put("reactionUsed", reactionUsed)
        put("attacksLeft", attacksLeft)
        put("extraActions", extraActions)
        put("dodging", dodging)
        put("dashed", dashed)
        put("disengaged", disengaged)
        put("sneakUsed", sneakUsed)
        put("readiedReaction", readiedReaction)
        put("acBonus", acBonus)
        put("movementLeft", movementLeft)
        put("movementMax", movementMax)
        if (colossusSlayerUsed) put("colossusSlayerUsed", true)
    }

    companion object {
        fun fromJson(o: org.json.JSONObject?): TurnEconomy {
            if (o == null) return TurnEconomy()
            return TurnEconomy(
                actionUsed = o.optBoolean("actionUsed", false),
                bonusUsed = o.optBoolean("bonusUsed", false),
                reactionUsed = o.optBoolean("reactionUsed", false),
                attacksLeft = o.optInt("attacksLeft", 0),
                extraActions = o.optInt("extraActions", 0),
                dodging = o.optBoolean("dodging", false),
                dashed = o.optBoolean("dashed", false),
                disengaged = o.optBoolean("disengaged", false),
                sneakUsed = o.optBoolean("sneakUsed", false),
                readiedReaction = o.optString("readiedReaction", ""),
                acBonus = o.optInt("acBonus", 0),
                movementLeft = o.optInt("movementLeft", 6),
                movementMax = o.optInt("movementMax", 6),
                colossusSlayerUsed = o.optBoolean("colossusSlayerUsed", false)
            )
        }
    }
}

data class TurnState(
    val economy: TurnEconomy = TurnEconomy(),
    val allies: List<Enemy> = emptyList(),      // companions (reuses the Enemy stat block)
    val log: List<String> = emptyList(),        // shown in the panel (with numbers)
    val dmPieces: List<String> = emptyList(),   // fed to the DM narration (no numbers)
    val helpedAllyId: String = "",              // single-use Help target ally id (matches Enemy.id in allies)
    val precisionAttackBonus: Int = 0,          // Battle Master Precision Attack bonus for next attack
    val tripAttackReadied: Boolean = false,     // Battle Master Trip Attack on next hit
    val vowOfEnmityActive: Boolean = false,     // Oath of Vengeance advantage on attacks this combat
    val sacredWeaponActive: Boolean = false,    // Oath of Devotion +CHA mod to attacks this combat
    val tidesOfChaosActive: Boolean = false     // Wild Magic advantage on next attack
) {
    fun note(ui: String, dm: String = ""): TurnState =
        copy(log = log + ui, dmPieces = if (dm.isBlank()) dmPieces else dmPieces + dm)

    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        put("economy", economy.toJson())
        put("allies", org.json.JSONArray(allies.map { it.toJson() }))
        put("log", org.json.JSONArray(log.takeLast(20)))
        put("dmPieces", org.json.JSONArray(dmPieces.takeLast(20)))
        if (helpedAllyId.isNotBlank()) put("helpedAllyId", helpedAllyId)
        if (precisionAttackBonus != 0) put("precisionAttackBonus", precisionAttackBonus)
        if (tripAttackReadied) put("tripAttackReadied", true)
        if (vowOfEnmityActive) put("vowOfEnmityActive", true)
        if (sacredWeaponActive) put("sacredWeaponActive", true)
        if (tidesOfChaosActive) put("tidesOfChaosActive", true)
    }

    companion object {
        fun fromJson(o: org.json.JSONObject?): TurnState {
            if (o == null) return TurnState()
            val econ = TurnEconomy.fromJson(o.optJSONObject("economy"))
            val alliesList = o.optJSONArray("allies")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Enemy.fromJson(it) } }
            } ?: emptyList()
            val logList = o.optJSONArray("log")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()
            val dmPiecesList = o.optJSONArray("dmPieces")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()

            return TurnState(
                economy = econ,
                allies = alliesList,
                log = logList,
                dmPieces = dmPiecesList,
                helpedAllyId = o.optString("helpedAllyId", ""),
                precisionAttackBonus = o.optInt("precisionAttackBonus", 0),
                tripAttackReadied = o.optBoolean("tripAttackReadied", false),
                vowOfEnmityActive = o.optBoolean("vowOfEnmityActive", false),
                sacredWeaponActive = o.optBoolean("sacredWeaponActive", false),
                tidesOfChaosActive = o.optBoolean("tidesOfChaosActive", false)
            )
        }
    }
}

data class TurnOutcome(
    val combat: CombatState,
    val turn: TurnState,
    val sheet: CharacterSheet,
    val message: String = "",
    val ok: Boolean = true,
    val combatOver: Boolean = false,
    val shouldAutoEndTurn: Boolean = false,
    val moveAnimations: List<ActorMoveAnimation> = emptyList()
)

data class EndTurnOutcome(val outcome: TurnOutcome, val round: CombatRoundResult)

object CombatTurns {

    private val DAMAGE_TYPES = listOf(
        "bludgeoning", "piercing", "slashing", "fire", "cold", "lightning", "thunder",
        "acid", "poison", "necrotic", "radiant", "force", "psychic"
    )
    private val BONUS_SPELLS = setOf("healing word", "misty step")

    private class Ctx(
        var combat: CombatState,
        var turn: TurnState,
        var sheet: CharacterSheet,
        var round: Int,
        val enemyDecisions: Map<String, EnemyTurnDecision> = emptyMap(),
        val canSparePlayer: Boolean = false
    ) {
        val hits = mutableListOf<AttackResolution>()
        val moveAnimations = mutableListOf<ActorMoveAnimation>()
    }

    private data class Actor(val id: String, val init: Int, val mod: Int)

    private fun Ctx.say(ui: String, dm: String = "") { turn = turn.note(ui, dm) }

    // ------------------------------------------------------------------ helpers
    fun enemySaveModifier(enemy: Enemy, saveAbility: String): Int {
        val ab = saveAbility.lowercase()
        return when {
            ab.contains("dex") -> enemy.initMod
            ab.contains("str") || ab.contains("con") -> (enemy.hpMax / 10).coerceIn(0, 5)
            ab.contains("wis") || ab.contains("int") || ab.contains("cha") -> 1
            else -> enemy.initMod
        }
    }

    fun damageTypeOf(expr: String): String =
        DAMAGE_TYPES.firstOrNull { expr.contains(it, ignoreCase = true) } ?: ""

    fun attacksPerAction(sheet: CharacterSheet): Int = attacksPerAction(sheet.cls, sheet.level)

    fun attacksPerAction(cls: String, level: Int): Int {
        val c = CampaignAliasResolver.resolveClass(cls).lowercase()
        return when {
            c.contains("fighter") -> when { level >= 20 -> 4; level >= 11 -> 3; level >= 5 -> 2; else -> 1 }
            c.contains("barbarian") || c.contains("paladin") || c.contains("ranger") || c.contains("monk") ->
                if (level >= 5) 2 else 1
            else -> 1
        }
    }

    fun spellAbilityIdx(cls: String): Int {
        val c = CampaignAliasResolver.resolveClass(cls).lowercase()
        return when {
            c.contains("wizard") -> 3
            c.contains("cleric") || c.contains("druid") || c.contains("ranger") || c.contains("monk") -> 4
            else -> 5
        }
    }

    private fun fail(combat: CombatState, turn: TurnState, sheet: CharacterSheet, msg: String) =
        TurnOutcome(combat, turn, sheet, msg, ok = false, shouldAutoEndTurn = false)

    private fun done(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        message: String = "",
        combatOver: Boolean = false,
        moveAnimations: List<ActorMoveAnimation> = emptyList()
    ): TurnOutcome {
        val econ = turn.economy
        val autoEnd = !combatOver &&
            sheet.hp > 0 &&
            econ.movementLeft <= 0 &&
            !econ.actionAvailable &&
            econ.bonusUsed
        return TurnOutcome(
            combat = combat,
            turn = turn,
            sheet = sheet,
            message = message,
            ok = true,
            combatOver = combatOver,
            shouldAutoEndTurn = autoEnd,
            moveAnimations = moveAnimations
        )
    }

    private fun spendAction(e: TurnEconomy): TurnEconomy? = when {
        !e.actionUsed -> e.copy(actionUsed = true)
        e.extraActions > 0 -> e.copy(extraActions = e.extraActions - 1)
        else -> null
    }

    private fun occupiedByOthers(combat: CombatState, turn: TurnState, ignoreId: String = ""): Set<GridPos> {
        val set = mutableSetOf<GridPos>()
        if (ignoreId != "player") set.add(GridPos(combat.playerX, combat.playerY))
        for (e in combat.enemies) {
            if (!e.isDown && e.id != ignoreId) set.add(GridPos(e.x, e.y))
        }
        for (a in turn.allies) {
            if (!a.isDown && a.id != ignoreId) set.add(GridPos(a.x, a.y))
        }
        return set
    }

    // ------------------------------------------------------------- initiative
    fun orderOf(combat: CombatState, turn: TurnState, playerDexMod: Int): List<String> {
        val actors = mutableListOf(Actor("player", combat.playerInitiative ?: 10, playerDexMod))
        combat.enemies.forEach { actors.add(Actor(it.id, it.initiative, it.initMod)) }
        turn.allies.forEach { actors.add(Actor(it.id, it.initiative, it.initMod)) }
        return actors.sortedWith(
            compareByDescending<Actor> { it.init }
                .thenByDescending { it.mod }
                .thenBy { if (it.id == "player") 0 else 1 }
        ).map { it.id }
    }

    fun withOrder(combat: CombatState, turn: TurnState, dexMod: Int): CombatState {
        val order = orderOf(combat, turn, dexMod)
        return combat.copy(turnOrder = order, turnIndex = order.indexOf("player").coerceAtLeast(0))
    }

    // --------------------------------------------------------------- turn start
    fun startPlayerTurn(combat: CombatState, turn: TurnState, sheet: CharacterSheet): TurnOutcome {
        var s = sheet.copy(recklessActive = false)
        val baseMoveSpaces = (s.speed / combat.grid.feetPerSquare.coerceAtLeast(5)).coerceAtLeast(1)
        var t = turn.copy(
            economy = TurnEconomy(
                movementLeft = baseMoveSpaces,
                movementMax = baseMoveSpaces,
                acBonus = 0,
                reactionUsed = false,
                readiedReaction = ""
            )
        )
        if (s.isRaging) {
            val left = s.rageRoundsLeft - 1
            if (left <= 0) {
                s = s.copy(isRaging = false, rageRoundsLeft = 0)
                t = t.note("🔥 Your rage ends.", "Your rage burns out.")
            } else {
                s = s.copy(rageRoundsLeft = left)
            }
        }
        return TurnOutcome(combat, t, s)
    }

    /** Call once when combat begins. Rolls companion initiative and lets anyone who beat you act first. */
    fun openCombat(combat: CombatState, turn: TurnState, sheet: CharacterSheet, random: Random = Random.Default): TurnOutcome {
        val occupied = occupiedByOthers(combat, turn).toMutableSet()
        val allies = turn.allies.mapIndexed { idx, ally ->
            val pos = BattleMap.pickSpawnPosition(
                combat.grid,
                idx,
                occupied,
                preferAdjacentTo = GridPos(combat.playerX, combat.playerY)
            )
            occupied.add(pos)
            ally.copy(
                initiative = random.nextInt(1, 21) + ally.initMod,
                x = pos.x,
                y = pos.y
            )
        }
        val t = turn.copy(allies = allies, log = emptyList(), dmPieces = emptyList())
        val c = Ctx(combat, t, sheet, combat.round)
        val order = orderOf(combat, t, sheet.mod(1))
        runActors(c, order.size - 1, false, random)
        return startPlayerTurn(withOrder(c.combat, c.turn, sheet.mod(1)), c.turn, c.sheet)
            .copy(moveAnimations = c.moveAnimations.toList())
    }

    // ------------------------------------------------------------ player: move & climb
    fun movePlayer(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        destX: Int,
        destY: Int,
        random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't move.")
        if (destX == combat.playerX && destY == combat.playerY) {
            return fail(combat, turn, sheet, "You are already on that tile.")
        }
        if (!combat.grid.inBounds(destX, destY) || !combat.grid.isPassableForMover(destX, destY, combat.playerElevatedObjectId)) {
            val climbableHere = combat.grid.climbableObjectAt(destX, destY)
            val hint = if (climbableHere != null) " (Tap the ${climbableHere.name.lowercase()} to Climb onto it — DC ${climbableHere.climbDc}.)" else ""
            return fail(combat, turn, sheet, "That tile is blocked by an obstacle.$hint")
        }
        val blocked = occupiedByOthers(combat, turn, ignoreId = "player")
        if (GridPos(destX, destY) in blocked) {
            return fail(combat, turn, sheet, "That space is occupied.")
        }

        val pathRes = BattleMap.findPath(
            grid = combat.grid,
            startX = combat.playerX,
            startY = combat.playerY,
            destX = destX,
            destY = destY,
            blocked = blocked,
            elevatedObjectId = combat.playerElevatedObjectId
        )
        if (!pathRes.reachable) {
            return fail(combat, turn, sheet, "No clear path to (${destX}, ${destY}).")
        }
        val scaleFt = combat.grid.feetPerSquare
        if (pathRes.totalCost > turn.economy.movementLeft) {
            return fail(
                combat,
                turn,
                sheet,
                "Requires ${pathRes.totalCost} movement (${pathRes.totalCost * scaleFt} ft), but you only have ${turn.economy.movementLeft} left."
            )
        }

        var s = sheet
        var e = turn.economy
        var t = turn

        // Check Opportunity Attacks from living enemies that were adjacent (distance == 1) and are now > 1 space away
        if (!e.disengaged) {
            val provokers = combat.enemies.filter { foe ->
                !foe.isDown &&
                !RulesEngine.cannotAct(foe.activeConditions) &&
                BattleMap.chebyshevDistance(combat.playerX, combat.playerY, foe.x, foe.y) == 1 &&
                BattleMap.chebyshevDistance(destX, destY, foe.x, foe.y) > 1
            }
            for (foe in provokers) {
                if (s.hp <= 0) break
                val ac = s.ac + e.acBonus
                val oaRes = CombatEngine.resolveAttack(
                    foe.label, s.name, foe.attackBonus, ac, foe.damageExpr, s.hp, s.hpMax,
                    if (e.dodging) RollMode.DISADVANTAGE else RollMode.NORMAL,
                    random
                )
                if (oaRes.isHit) {
                    val rawDmg = oaRes.damageResult?.total ?: 0
                    val dmg = RulesEngine.calculateDamageWithResistances(rawDmg, damageTypeOf(foe.damageExpr), isRaging = s.isRaging).first
                    s = s.withHpChange(-dmg)
                    if (s.hp == 0) s = s.withCondition("unconscious")
                    t = t.note(
                        "⚠️ Opportunity Attack! ${foe.label} hits you with ${foe.attackName} for $dmg as you move away (${s.hp}/${s.hpMax} HP).",
                        "As you pull away, ${foe.label} strikes you."
                    )
                } else {
                    t = t.note(
                        "↩️ Opportunity Attack: ${foe.label} swings with ${foe.attackName} as you move away, but misses.",
                        "${foe.label} swings at you as you move away, missing."
                    )
                }
            }
        }

        if (s.hp <= 0) {
            return done(combat, t, s, combatOver = false)
        }

        val newMoveLeft = (e.movementLeft - pathRes.totalCost).coerceAtLeast(0)
        e = e.copy(movementLeft = newMoveLeft)
        // Stepping onto open ground from elevated furniture clears elevation with 0 fall damage.
        val nextElevatedId = if (combat.playerElevatedObjectId.isNotBlank() &&
            combat.grid.blockingObjectAt(destX, destY)?.id == combat.playerElevatedObjectId
        ) combat.playerElevatedObjectId else ""
        val tileLabel = when {
            nextElevatedId.isNotBlank() -> " (Elevated)"
            combat.grid.grantsFloorCoverAt(destX, destY) -> " (Low Cover +2 AC vs ranged)"
            else -> ""
        }
        t = t.copy(economy = e).note(
            "🥾 You move ${pathRes.totalCost * scaleFt} ft to ($destX, $destY)$tileLabel ($newMoveLeft/${e.movementMax} move left).",
            "You reposition across the battlefield."
        )
        val updatedCombat = combat.copy(
            playerX = destX,
            playerY = destY,
            playerElevatedObjectId = nextElevatedId
        )
        val anim = listOf(ActorMoveAnimation("player", pathRes.path))
        return done(updatedCombat, t, s, moveAnimations = anim)
    }

    /**
     * Climbs onto an adjacent climbable FurnitureObject (bed, desk, table; DC 5 default, costs +1 extra movement).
     * Failure leaves the player in their starting square with zero fall damage.
     */
    fun climbFurniture(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        destX: Int,
        destY: Int,
        random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't climb.")
        val blocked = occupiedByOthers(combat, turn, ignoreId = "player")
        val res = BattleMap.attemptClimbFurniture(
            grid = combat.grid,
            startX = combat.playerX,
            startY = combat.playerY,
            destX = destX,
            destY = destY,
            currentElevatedObjectId = combat.playerElevatedObjectId,
            movementLeft = turn.economy.movementLeft,
            sheet = sheet,
            blocked = blocked,
            random = random
        )
        if (!res.attempted) {
            return fail(combat, turn, sheet, res.message)
        }
        val newMoveLeft = (turn.economy.movementLeft - res.movementSpent).coerceAtLeast(0)
        val updatedEcon = turn.economy.copy(movementLeft = newMoveLeft)
        val dmLine = if (res.climbed) {
            val objName = combat.grid.objectById(res.elevatedObjectId)?.name ?: "the furniture"
            "You scramble up onto $objName."
        } else {
            "You try to climb up, but slip back onto your feet."
        }
        val updatedTurn = turn.copy(economy = updatedEcon).note("🧗 ${res.message}", dmLine)
        val updatedCombat = combat.copy(
            playerX = res.newX,
            playerY = res.newY,
            playerElevatedObjectId = res.elevatedObjectId
        )
        val anim = if (res.climbed && (res.newX != combat.playerX || res.newY != combat.playerY)) {
            listOf(ActorMoveAnimation("player", listOf(GridPos(res.newX, res.newY))))
        } else emptyList()
        return done(updatedCombat, updatedTurn, sheet, message = if (res.climbed) "" else res.message, moveAnimations = anim)
    }

    /**
     * Interacts with a furniture object in combat (e.g. opening a chest in your square or bracing behind cover).
     */
    fun interactWithFurniture(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        furnitureId: String
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val obj = combat.grid.objectById(furnitureId)
            ?: return fail(combat, turn, sheet, "Object not found.")
        val dist = obj.occupiedSquares().minOfOrNull { BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) } ?: 99
        if (dist > 1) {
            return fail(combat, turn, sheet, "Move up to the ${obj.name.lowercase()} first.")
        }
        val updatedObj = if (obj.interactable && !obj.opened) obj.copy(opened = true) else obj
        val updatedGrid = combat.grid.withUpdatedObject(updatedObj)
        val uiNote = when {
            !obj.blocksMovement && !obj.opened -> "📦 You open ${obj.name}."
            obj.grantsCover -> "🛡️ You brace behind ${obj.name} (+2 AC vs ranged attacks from across it)."
            else -> "🔎 You check ${obj.name}."
        }
        val dmNote = when {
            !obj.blocksMovement && !obj.opened -> "You flip open ${obj.name}."
            obj.grantsCover -> "You use ${obj.name} for cover."
            else -> "You inspect ${obj.name}."
        }
        return done(combat.copy(grid = updatedGrid), turn.note(uiNote, dmNote), sheet)
    }

    // ------------------------------------------------------------ player: attack
    fun playerAttack(
        combat: CombatState, turn: TurnState, sheet: CharacterSheet,
        attack: Attack, targetId: String?, mode: RollMode = RollMode.NORMAL,
        random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val target = combat.enemies.firstOrNull { it.id == targetId && !it.isDown }
            ?: combat.enemies.firstOrNull { !it.isDown }
            ?: return fail(combat, turn, sheet, "No target left.")

        val distSpaces = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, target.x, target.y)
        if (!DndRules.canUseWeaponAtDistance(attack.name, distSpaces)) {
            val msg = if (distSpaces == 1) {
                "${target.label} is adjacent (${combat.grid.feetPerSquare} ft) — choose a melee attack instead of ${attack.name}."
            } else {
                "${target.label} is ${distSpaces * combat.grid.feetPerSquare} ft away ($distSpaces spaces) — ${attack.name} cannot reach from here. Move closer or use a ranged attack."
            }
            return fail(combat, turn, sheet, msg)
        }

        var e = turn.economy
        if (e.attacksLeft > 0) {
            e = e.copy(attacksLeft = e.attacksLeft - 1)
        } else {
            val begun = spendAction(e) ?: return fail(combat, turn, sheet, "No action left this turn.")
            e = begun.copy(attacksLeft = attacksPerAction(sheet.cls, sheet.level) - 1)
        }

        var s = sheet
        var t = turn.copy(economy = e)
        val isHidden = s.conditions.any { it.equals("hidden", ignoreCase = true) }
        val isAssassinAmbush = s.subclass.equals("Assassin", ignoreCase = true) && (combat.round == 1 || isHidden)
        val isChampion = s.subclass.equals("Champion", ignoreCase = true) && s.level >= 3
        val critThreshold = when {
            isChampion && s.level >= 15 -> 18
            isChampion -> 19
            else -> 20
        }

        val info = DndRules.findWeaponInfo(attack.name)
        val ranged = DndRules.isRangedWeapon(attack.name) || (distSpaces >= 2 && info?.isThrown == true)
        val inLongRange = ranged && info != null && distSpaces > info.normalRangeSpaces
        val enemyAdjacentWhileRanged = ranged && combat.enemies.any {
            !it.isDown && BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) <= 1
        }
        val adv = RulesEngine.resolveRollAdvantage(
            RollContext(
                rollType = RollType.ATTACK, label = attack.name,
                attackerConditions = sheet.conditions.map { ActiveCondition(it) },
                targetConditions = target.activeConditions,
                isMelee = !ranged, isRanged = ranged, weaponName = attack.name
            )
        )
        val up = mode == RollMode.ADVANTAGE ||
            adv.finalMode == RollMode.ADVANTAGE ||
            (s.recklessActive && !ranged) ||
            isAssassinAmbush ||
            t.vowOfEnmityActive ||
            t.tidesOfChaosActive
        val down = mode == RollMode.DISADVANTAGE || adv.finalMode == RollMode.DISADVANTAGE || inLongRange || enemyAdjacentWhileRanged
        val finalMode = when {
            up && down -> RollMode.NORMAL
            up -> RollMode.ADVANTAGE
            down -> RollMode.DISADVANTAGE
            else -> RollMode.NORMAL
        }
        if (t.tidesOfChaosActive) t = t.copy(tidesOfChaosActive = false)

        val playerElevated = combat.playerElevatedObjectId.isNotBlank()
        val targetElevated = combat.grid.climbableObjectAt(target.x, target.y) != null
        val elevAtkBonus = BattleMap.elevationAttackBonus(playerElevated, targetElevated)
        val coverBonus = if (ranged && BattleMap.hasHalfCoverAgainstRanged(
                grid = combat.grid,
                attackerX = combat.playerX,
                attackerY = combat.playerY,
                targetX = target.x,
                targetY = target.y,
                attackerElevated = playerElevated,
                targetElevated = targetElevated
            )
        ) 2 else 0
        val effectiveAc = target.ac + coverBonus

        var extraAtkBonus = elevAtkBonus
        val atkBonusNotes = mutableListOf<String>()
        if (s.activeInspirationDie > 0) {
            val inspRoll = random.nextInt(1, s.activeInspirationDie + 1)
            extraAtkBonus += inspRoll
            atkBonusNotes.add("inspiration +$inspRoll")
            s = s.copy(activeInspirationDie = 0)
        }
        if (t.precisionAttackBonus > 0) {
            extraAtkBonus += t.precisionAttackBonus
            atkBonusNotes.add("precision +${t.precisionAttackBonus}")
            t = t.copy(precisionAttackBonus = 0)
        }
        if (t.sacredWeaponActive) {
            val chaBonus = s.mod(5).coerceAtLeast(1)
            extraAtkBonus += chaBonus
            atkBonusNotes.add("sacred +$chaBonus")
        }

        val r = CombatEngine.resolveAttack(
            sheet.name, target.label, attack.bonus + extraAtkBonus, effectiveAc, attack.damage,
            target.hp, target.hpMax, finalMode, random,
            targetConditions = target.activeConditions,
            isMelee = !ranged,
            critThreshold = critThreshold,
            forceAutoCritOnHit = isAssassinAmbush
        )
        if (isHidden) s = s.withoutCondition("hidden")
        val roll = r.d20Result.toString() + if (atkBonusNotes.isNotEmpty()) " [${atkBonusNotes.joinToString(", ")}]" else ""

        if (!r.isHit) {
            val missedTurn = t.note(
                "🛡️ You missed ${target.label} with ${attack.name} at ${distSpaces * 5} ft ($roll vs AC $effectiveAc)",
                "You miss ${target.label}."
            )
            return done(combat, missedTurn, s)
        }

        var dmg = r.damageResult?.total ?: 0
        val extras = mutableListOf<String>()
        if (s.isRaging && !ranged) {
            val rageBonus = when {
                s.level >= 16 -> 4
                s.level >= 9 -> 3
                else -> 2
            }
            dmg += rageBonus
            extras.add("rage +$rageBonus")
        }
        if (s.smiteReadiedSlotLevel > 0 && !ranged) {
            val diceCount = (1 + s.smiteReadiedSlotLevel).coerceIn(2, 5) * (if (r.isCrit) 2 else 1)
            val smiteDmg = (1..diceCount).sumOf { random.nextInt(1, 9) }
            dmg += smiteDmg
            extras.add("divine smite +$smiteDmg radiant")
            s = s.copy(smiteReadiedSlotLevel = 0)
        }
        if (s.hexActive) {
            val hexDmg = (1..(if (r.isCrit) 2 else 1)).sumOf { random.nextInt(1, 7) }
            dmg += hexDmg
            extras.add("hex +$hexDmg")
        }
        if (s.huntersMarkActive) {
            val markDmg = (1..(if (r.isCrit) 2 else 1)).sumOf { random.nextInt(1, 7) }
            dmg += markDmg
            extras.add("hunter's mark +$markDmg")
        }
        if (s.subclass.equals("Hunter", ignoreCase = true) && s.level >= 3 && !e.colossusSlayerUsed && target.hp < target.hpMax) {
            val csDmg = (1..(if (r.isCrit) 2 else 1)).sumOf { random.nextInt(1, 9) }
            dmg += csDmg
            extras.add("colossus slayer +$csDmg")
            e = e.copy(colossusSlayerUsed = true)
        }
        if (s.subclass.equals("Gloom Stalker", ignoreCase = true) && s.level >= 3 && combat.round == 1) {
            val gsDmg = (1..(if (r.isCrit) 2 else 1)).sumOf { random.nextInt(1, 9) }
            dmg += gsDmg
            extras.add("dread ambusher +$gsDmg")
        }
        var knockedProne = false
        if (t.tripAttackReadied) {
            val tripDmg = (1..(if (r.isCrit) 2 else 1)).sumOf { random.nextInt(1, 9) }
            dmg += tripDmg
            extras.add("trip attack +$tripDmg")
            t = t.copy(tripAttackReadied = false)
            knockedProne = true
        }
        if (!e.sneakUsed) {
            val hasAllyAdjacent = turn.allies.any { !it.isDown && BattleMap.chebyshevDistance(it.x, it.y, target.x, target.y) <= 1 }
            val sneak = RulesEngine.calculateSneakAttack(
                s, attack.name, finalMode, r.isCrit, finalMode == RollMode.DISADVANTAGE, hasAllyAdjacent, random
            )
            if (sneak != null) {
                dmg += sneak.first
                extras.add("sneak attack +${sneak.first}")
                e = e.copy(sneakUsed = true)
            }
        }
        val (finalDmg, ruleTag) = RulesEngine.calculateDamageWithResistances(
            dmg, damageTypeOf(attack.damage), target.resistances, target.vulnerabilities, target.immunities
        )
        if (ruleTag != null) extras.add(ruleTag)

        val hpAfter = (target.hp - finalDmg).coerceAtLeast(0)
        val enemies = combat.enemies.map { foe ->
            if (foe.id != target.id) foe
            else {
                val updatedConds = if (knockedProne && hpAfter > 0 && foe.activeConditions.none { it.name.equals("prone", ignoreCase = true) }) {
                    extras.add("knocked prone")
                    foe.activeConditions + ActiveCondition("prone")
                } else foe.activeConditions
                foe.copy(hp = hpAfter, activeConditions = updatedConds)
            }
        }
        if (hpAfter == 0 && s.subclass.equals("The Fiend", ignoreCase = true)) {
            val blessing = (s.mod(5) + s.level).coerceAtLeast(1)
            s = s.copy(tempHp = maxOf(s.tempHp, blessing))
            extras.add("dark one's blessing +$blessing temp HP")
        }
        val desc = CombatEngine.enemyDescriptor(hpAfter, target.hpMax)
        val crit = if (r.isCrit) "CRIT! " else ""
        val extraText = if (extras.isEmpty()) "" else " [" + extras.joinToString(", ") + "]"
        val hitTurn = t.copy(economy = e).note(
            "⚔️ ${crit}You hit ${target.label} with ${attack.name} (${distSpaces * 5} ft) for $finalDmg$extraText ($roll vs AC $effectiveAc) → $desc",
            if (hpAfter == 0) "You strike down ${target.label}." else "You hit ${target.label}, who is $desc."
        )
        return done(combat.copy(enemies = enemies), hitTurn, s, combatOver = enemies.all { it.isDown })
    }

    // ------------------------------------------------- player: other actions
    /** Dodge, Dash, Disengage, Hide, Help (or any label, treated as a plain action). */
    fun takeAction(
        combat: CombatState, turn: TurnState, sheet: CharacterSheet,
        kind: String, random: Random = Random.Default, targetAllyId: String? = null
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val e = spendAction(turn.economy) ?: return fail(combat, turn, sheet, "No action left this turn.")
        return applyStandard(kind, e, combat, turn, sheet, random, targetAllyId)
    }

    private fun applyStandard(
        kind: String, e: TurnEconomy, combat: CombatState, turn: TurnState,
        sheet: CharacterSheet, random: Random, targetAllyId: String? = null
    ): TurnOutcome {
        var t = turn.copy(economy = e)
        var s = sheet
        when (kind) {
            "Dodge" -> t = t.copy(economy = e.copy(dodging = true))
                .note("🛡️ You take the Dodge action. Attacks against you have disadvantage.", "You focus entirely on defense.")
            "Dash" -> {
                val scaleFt = combat.grid.feetPerSquare.coerceAtLeast(5)
                val extraSpaces = (s.speed / scaleFt).coerceAtLeast(1)
                val updatedEcon = e.copy(
                    dashed = true,
                    movementLeft = e.movementLeft + extraSpaces,
                    movementMax = e.movementMax + extraSpaces
                )
                t = t.copy(economy = updatedEcon)
                    .note("💨 You Dash (+${extraSpaces * scaleFt} ft movement, ${updatedEcon.movementLeft} spaces left).", "You dash across the area.")
            }
            "Disengage" -> t = t.copy(economy = e.copy(disengaged = true))
                .note("↪️ You Disengage (no opportunity attacks this turn).", "You pull back carefully.")
            "Hide" -> {
                val (ok, msg) = RulesEngine.attemptHide(s, combat.enemies, random)
                if (ok) s = s.withCondition("hidden")
                t = t.note("🫥 $msg", if (ok) "You slip out of sight." else "You try to hide, but they still see you.")
            }
            "Help" -> {
                val livingAllies = turn.allies.filter { !it.isDown }
                val targetAlly = if (!targetAllyId.isNullOrBlank()) {
                    livingAllies.firstOrNull { it.id == targetAllyId || it.label.equals(targetAllyId, ignoreCase = true) }
                } else {
                    livingAllies.firstOrNull()
                }
                when {
                    targetAlly == null -> {
                        // Help requires presence & availability, and still costs the action on a fail
                        t = t.note("⚠️ You try to Help, but no living ally is available here.", "You look for an opening to assist, but no ally is in position.")
                    }
                    t.helpedAllyId == targetAlly.id -> {
                        t = t.note("⚠️ ${targetAlly.label} already has Help this round (no stacking).", "You press to assist ${targetAlly.label}, though they already have an opening.")
                    }
                    else -> {
                        t = t.copy(helpedAllyId = targetAlly.id)
                            .note("🤝 You Help ${targetAlly.label} (their next attack has advantage).", "You create an opening for ${targetAlly.label}.")
                    }
                }
            }
            else -> t = t.note("🎬 You use your action: $kind.", "You ${kind.lowercase()}.")
        }
        return done(combat, t, s)
    }

    fun useItem(
        combat: CombatState, turn: TurnState, sheet: CharacterSheet,
        item: ItemEntry, random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val rule = DndRules.findConsumableRule(item.name)
            ?: return fail(combat, turn, sheet, "${item.name} can't be used in combat.")
        val e = spendAction(turn.economy) ?: return fail(combat, turn, sheet, "No action left this turn.")
        var s = sheet
        var t = turn.copy(economy = e)
        if (rule.healingExpr.isNotBlank()) {
            val heal = DiceRoller.rollDamage(rule.healingExpr, false, random)?.total ?: 0
            val before = s.hp
            s = s.withHpChange(heal)
            t = t.note("🧪 You use ${item.name}: +${s.hp - before} HP.", "You use the ${item.name.lowercase()} and look healthier.")
        } else {
            t = t.note("🎒 You use ${item.name}.", "You use your ${item.name.lowercase()}.")
        }
        if (rule.isConsumable) s = s.withoutItem(ItemEntry(item.name, 1))
        return done(combat, t, s)
    }

    fun castSpell(
        combat: CombatState, turn: TurnState, sheet: CharacterSheet,
        spell: SpellEntry, targetId: String?, random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val rule = DndRules.findSpellRule(spell.name)
        val target = combat.enemies.firstOrNull { it.id == targetId && !it.isDown }
            ?: combat.enemies.firstOrNull { !it.isDown }

        if (rule != null && rule.targetsEnemy && target != null) {
            val dist = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, target.x, target.y)
            if (rule.isMeleeSpell && dist > 1) {
                return fail(combat, turn, sheet, "${spell.name} is a melee spell attack (5 ft range), but ${target.label} is ${dist * 5} ft away.")
            }
            if (dist > rule.rangeSpaces) {
                return fail(combat, turn, sheet, "${target.label} is ${dist * 5} ft away — out of range for ${spell.name} (${rule.rangeSpaces * 5} ft).")
            }
        }

        val bonus = spell.name.lowercase() in BONUS_SPELLS || rule?.isBonusAction == true
        var e = turn.economy
        e = if (bonus) {
            if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
            e.copy(bonusUsed = true)
        } else {
            spendAction(e) ?: return fail(combat, turn, sheet, "No action left this turn.")
        }

        var s = sheet
        if (spell.level >= 1) {
            val i = (spell.level - 1).coerceIn(0, 8)
            if (s.slotsMax[i] - s.slotsUsed[i] <= 0) return fail(combat, turn, sheet, "No level ${spell.level} spell slots left.")
            s = s.useSlot(spell.level)
        }

        val atkBonus = s.spellAttackBonus()
        val dc = s.spellSaveDc()
        val dice = rule?.diceExpr.orEmpty().let { if (spell.level == 0) DndRules.scaleCantripDice(it, s.level) else it }
        var t = turn.copy(economy = e)
        var enemies = combat.enemies

        if (spell.name.equals("Hex", ignoreCase = true) || spell.name.equals("Hunter's Mark", ignoreCase = true)) {
            val concName = if (spell.name.equals("Hex", ignoreCase = true)) "Hex" else "Hunter's Mark"
            s = s.copy(concentrationSpell = concName)
            t = t.note(
                "🎯 You cast $concName (Concentration: +1d6 damage on weapon hits).",
                "You focus your mark on the foe."
            )
        } else if (rule == null || dice.isBlank()) {
            t = t.note("✨ You cast ${spell.name}.", "You cast ${spell.name}.")
        } else if (rule.isHealing) {
            var heal = CombatEngine.parseAndRollDamage(dice, false, random).total
            val lifeBonus = if (s.subclass.equals("Life Domain", ignoreCase = true) && spell.level >= 1) 2 + spell.level else 0
            heal += lifeBonus
            val before = s.hp
            s = s.withHpChange(heal)
            val lifeTag = if (lifeBonus > 0) " (Disciple of Life +$lifeBonus)" else ""
            t = t.note("💚 ${spell.name} heals ${s.hp - before} HP$lifeTag.", "Healing magic washes over you.")
        } else {
            if (target == null) {
                t = t.note("✨ You cast ${spell.name}, but nothing is left to target.")
            } else {
                val dist = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, target.x, target.y)
                var dmg: Int
                var landed = true
                val detail: String
                if (rule.isAttack) {
                    val adjDisadv = rule.isRangedSpell && enemies.any {
                        !it.isDown && BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) <= 1
                    }
                    val spellMode = if (adjDisadv) RollMode.DISADVANTAGE else RollMode.NORMAL
                    val r = CombatEngine.resolveAttack(s.name, target.label, atkBonus, target.ac, dice, target.hp, target.hpMax, spellMode, random)
                    landed = r.isHit
                    dmg = r.damageResult?.total ?: 0
                    detail = "(${r.d20Result} vs AC ${target.ac}, ${dist * 5} ft)"
                } else if (rule.isSave) {
                    val saveMod = enemySaveModifier(target, rule.saveAbility)
                    val save = random.nextInt(1, 21) + saveMod
                    val saved = save >= dc
                    dmg = CombatEngine.parseAndRollDamage(dice, false, random).total
                    if (saved) {
                        landed = spell.level >= 1          // leveled save spells deal half, cantrips deal nothing
                        dmg = if (landed) dmg / 2 else 0
                    }
                    detail = "(${rule.saveAbility.ifBlank { "save" }}: ${if (saved) "saved" else "failed"}, $save vs DC $dc)"
                } else {
                    dmg = CombatEngine.parseAndRollDamage(dice, false, random).total
                    detail = "(auto-hit)"
                }
                if (landed && dmg > 0) {
                    if (spell.name.equals("Eldritch Blast", ignoreCase = true) && s.cls.contains("warlock", ignoreCase = true) && s.level >= 2) {
                        dmg += s.mod(5).coerceAtLeast(1)
                    }
                    if (s.subclass.equals("School of Evocation", ignoreCase = true) && s.level >= 10) {
                        dmg += s.mod(3).coerceAtLeast(1)
                    }
                }
                val hpAfter = (target.hp - dmg).coerceAtLeast(0)
                enemies = enemies.map { if (it.id == target.id) it.copy(hp = hpAfter) else it }
                if (hpAfter == 0 && s.subclass.equals("The Fiend", ignoreCase = true)) {
                    val blessing = (s.mod(5) + s.level).coerceAtLeast(1)
                    s = s.copy(tempHp = maxOf(s.tempHp, blessing))
                }
                val desc = CombatEngine.enemyDescriptor(hpAfter, target.hpMax)
                t = if (landed && dmg > 0) {
                    t.note(
                        "✨ ${spell.name} hits ${target.label} for $dmg $detail → $desc",
                        if (hpAfter == 0) "Your ${spell.name} destroys ${target.label}." else "Your ${spell.name} strikes ${target.label}, who is $desc."
                    )
                } else {
                    t.note("✨ ${spell.name} fails to harm ${target.label} $detail", "Your ${spell.name} does not hurt ${target.label}.")
                }
            }
        }
        return done(combat.copy(enemies = enemies), t, s, combatOver = enemies.all { it.isDown })
    }

    /**
     * Casts an Area of Effect (AoE) spell centered on open ground at (targetX, targetY).
     */
    fun castAoeSpellOnGround(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        spell: SpellEntry,
        targetX: Int,
        targetY: Int,
        random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val rule = DndRules.findSpellRule(spell.name)
        val dist = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, targetX, targetY)
        val maxRange = rule?.rangeSpaces ?: 12
        if (dist > maxRange) {
            return fail(
                combat,
                turn,
                sheet,
                "Target tile ($targetX, $targetY) is ${dist * 5} ft away — out of range for ${spell.name} (${maxRange * 5} ft)."
            )
        }

        val bonus = spell.name.lowercase() in BONUS_SPELLS || rule?.isBonusAction == true
        var e = turn.economy
        e = if (bonus) {
            if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
            e.copy(bonusUsed = true)
        } else {
            spendAction(e) ?: return fail(combat, turn, sheet, "No action left this turn.")
        }

        var s = sheet
        if (spell.level >= 1) {
            val i = (spell.level - 1).coerceIn(0, 8)
            if (s.slotsMax[i] - s.slotsUsed[i] <= 0) return fail(combat, turn, sheet, "No level ${spell.level} spell slots left.")
            s = s.useSlot(spell.level)
        }

        val radius = rule?.aoeRadiusSpaces ?: 1
        val atkBonus = s.mod(spellAbilityIdx(s.cls)) + s.profBonus
        val dc = 8 + atkBonus
        val dice = rule?.diceExpr.orEmpty().ifBlank { "2d6" }
            .let { if (spell.level == 0) DndRules.scaleCantripDice(it, s.level) else it }

        var t = turn.copy(economy = e)
        var enemies = combat.enemies
        val affected = enemies.filter {
            !it.isDown && BattleMap.chebyshevDistance(it.x, it.y, targetX, targetY) <= radius
        }

        if (affected.isEmpty()) {
            t = t.note(
                "💥 You cast ${spell.name} at ($targetX, $targetY), but no enemies are inside the ${radius * 5}-ft blast radius.",
                "You unleash ${spell.name}, scorching empty ground."
            )
            return done(combat, t, s)
        }

        val baseRoll = CombatEngine.parseAndRollDamage(dice, false, random).total
        for (foe in affected) {
            val saveMod = enemySaveModifier(foe, rule?.saveAbility.orEmpty())
            val save = random.nextInt(1, 21) + saveMod
            val saved = save >= dc
            val dmg = if (saved) {
                if (spell.level >= 1) baseRoll / 2 else 0
            } else baseRoll
            val hpAfter = (foe.hp - dmg).coerceAtLeast(0)
            enemies = enemies.map { if (it.id == foe.id) it.copy(hp = hpAfter) else it }
            val desc = CombatEngine.enemyDescriptor(hpAfter, foe.hpMax)
            t = t.note(
                "💥 ${spell.name} blasts ${foe.label} for $dmg (${if (saved) "saved" else "failed"} $save vs DC $dc) → $desc",
                if (hpAfter == 0) "Your ${spell.name} consumes ${foe.label}." else "Your ${spell.name} blasts ${foe.label}, who is $desc."
            )
        }
        return done(combat.copy(enemies = enemies), t, s, combatOver = enemies.all { it.isDown })
    }

    // ------------------------------------------------------- player: features
    /** Automated class & subclass features (Second Wind, Action Surge, Rage, Cunning Action, Ki, Maneuvers, etc.). */
    fun useFeature(
        combat: CombatState, turn: TurnState, sheet: CharacterSheet,
        featureName: String, option: String = "", random: Random = Random.Default
    ): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val rule = DndRules.featuresForClassAndLevel(sheet.cls, sheet.level, sheet.subclass, sheet.abilities)
            .firstOrNull { it.name == featureName }
            ?: return fail(combat, turn, sheet, "You don't have $featureName.")

        // Shared resource pools for Monk Ki and Battle Master Superiority Dice
        val poolKey = when (featureName) {
            "Flurry of Blows", "Patient Defense", "Step of the Wind" -> "Ki"
            "Precision Attack", "Trip Attack" -> "Superiority Dice"
            else -> featureName
        }
        val poolMax = when (poolKey) {
            "Ki" -> sheet.level
            "Superiority Dice" -> if (sheet.level >= 7) 5 else 4
            else -> rule.usesMax
        }
        val used = sheet.featureUses[poolKey] ?: 0
        if (poolMax > 0 && used >= poolMax) {
            return fail(combat, turn, sheet, "$featureName has no uses left (rest to recover).")
        }

        var e = turn.economy
        var s = sheet
        var t = turn
        var enemies = combat.enemies
        when (featureName) {
            "Second Wind" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                e = e.copy(bonusUsed = true)
                val before = s.hp
                s = s.withHpChange(random.nextInt(1, 11) + s.level)
                t = t.note("💚 Second Wind heals ${s.hp - before} HP.", "You catch your breath and your wounds ease.")
            }
            "Action Surge" -> {
                e = e.copy(extraActions = e.extraActions + 1)
                t = t.note("⚡ Action Surge: you gain one extra action.", "You surge with sudden energy.")
            }
            "Rage" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                if (s.isRaging) return fail(combat, turn, sheet, "You are already raging.")
                e = e.copy(bonusUsed = true)
                s = s.copy(isRaging = true, rageRoundsLeft = 10)
                val rageBonus = when { s.level >= 16 -> 4; s.level >= 9 -> 3; else -> 2 }
                val resistLabel = if (s.subclass.equals("Path of the Totem Warrior", ignoreCase = true) && s.level >= 3) {
                    "resist all non-psychic damage (Bear Totem)"
                } else {
                    "resist physical damage"
                }
                t = t.note("😡 You Rage! +$rageBonus melee damage, $resistLabel.", "You roar and fly into a rage.")
            }
            "Reckless Attack" -> {
                if (s.recklessActive) return fail(combat, turn, sheet, "Reckless Attack is already active this turn.")
                s = s.copy(recklessActive = true)
                t = t.note("🪓 Reckless Attack! Melee attacks gain advantage this turn (enemies also have advantage vs you).", "You throw caution aside and swing wildly.")
            }
            "Frenzy" -> {
                if (!s.isRaging) return fail(combat, turn, sheet, "You must be Raging to use Frenzy.")
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                val target = enemies.firstOrNull { !it.isDown && BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) <= 1 }
                    ?: return fail(combat, turn, sheet, "No adjacent enemy in melee reach for Frenzy.")
                val meleeAtk = s.attacks.firstOrNull { !DndRules.isRangedWeapon(it.name) } ?: Attack("Unarmed Strike", s.mod(0) + s.profBonus, "1d4+${s.mod(0)} bludgeoning")
                e = e.copy(bonusUsed = true)
                val r = CombatEngine.resolveAttack(s.name, target.label, meleeAtk.bonus, target.ac, meleeAtk.damage, target.hp, target.hpMax, if (s.recklessActive) RollMode.ADVANTAGE else RollMode.NORMAL, random)
                if (r.isHit) {
                    val dmg = (r.damageResult?.total ?: 0) + (if (s.level >= 16) 4 else if (s.level >= 9) 3 else 2)
                    val hpAfter = (target.hp - dmg).coerceAtLeast(0)
                    enemies = enemies.map { if (it.id == target.id) it.copy(hp = hpAfter) else it }
                    t = t.note("🪓 Frenzy bonus strike hits ${target.label} for $dmg!", "In a blind fury, you cleave into ${target.label}.")
                } else {
                    t = t.note("🪓 Frenzy bonus strike misses ${target.label}.", "Your frenzied swing goes wide.")
                }
            }
            "Cunning Action" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                if (option !in listOf("Hide", "Dash", "Disengage")) return fail(combat, turn, sheet, "Choose Hide, Dash or Disengage.")
                return applyStandard(option, e.copy(bonusUsed = true), combat, t, s, random)
            }
            "Fast Hands" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                val potion = s.inventory.firstOrNull { DndRules.findConsumableRule(it.name)?.healingExpr?.isNotBlank() == true }
                    ?: return fail(combat, turn, sheet, "No healing potion in inventory for Fast Hands.")
                val cRule = DndRules.findConsumableRule(potion.name)!!
                e = e.copy(bonusUsed = true)
                val heal = DiceRoller.rollDamage(cRule.healingExpr, false, random)?.total ?: 0
                val before = s.hp
                s = s.withHpChange(heal).withoutItem(ItemEntry(potion.name, 1))
                t = t.note("⚡ Fast Hands: drank ${potion.name} as a bonus action (+${s.hp - before} HP).", "With practiced speed, you down a potion.")
            }
            "Lay on Hands" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                e = e.copy(bonusUsed = true)
                val before = s.hp
                s = s.withHpChange((s.level * 5).coerceAtLeast(5))
                t = t.note("💚 Lay on Hands heals ${s.hp - before} HP.", "Healing warmth flows through you.")
            }
            "Divine Smite" -> {
                if (s.slotsMax.getOrElse(0) { 0 } - s.slotsUsed.getOrElse(0) { 0 } <= 0) return fail(combat, turn, sheet, "No 1st-level spell slots left for Divine Smite.")
                s = s.useSlot(1).copy(smiteReadiedSlotLevel = 1)
                t = t.note("✨ Divine Smite readied (+2d8 radiant damage on next melee hit).", "Your weapon gleams with holy energy.")
            }
            "Sacred Weapon" -> {
                val begun = spendAction(e) ?: return fail(combat, turn, sheet, "No action left this turn.")
                e = begun
                t = t.copy(sacredWeaponActive = true)
                    .note("🌟 Sacred Weapon active (+${s.mod(5).coerceAtLeast(1)} to weapon attacks).", "Holy radiance wreathes your weapon.")
            }
            "Vow of Enmity" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                e = e.copy(bonusUsed = true)
                t = t.copy(vowOfEnmityActive = true)
                    .note("⚔️ Vow of Enmity sworn (advantage on weapon attacks).", "You swear an oath of vengeance.")
            }
            "Channel Divinity: Preserve Life" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                e = e.copy(bonusUsed = true)
                val before = s.hp
                s = s.withHpChange((s.level * 5).coerceAtLeast(5))
                t = t.note("✨ Preserve Life restores ${s.hp - before} HP.", "Divine energy heals your wounds.")
            }
            "Channel Divinity: Radiance of the Dawn" -> {
                val begun = spendAction(e) ?: return fail(combat, turn, sheet, "No action left this turn.")
                e = begun
                val dc = s.spellSaveDc()
                val baseDmg = random.nextInt(1, 11) + random.nextInt(1, 11) + s.level
                val targets = enemies.filter { !it.isDown && BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) <= 6 }
                for (foe in targets) {
                    val save = random.nextInt(1, 21) + enemySaveModifier(foe, "con")
                    val dmg = if (save >= dc) baseDmg / 2 else baseDmg
                    val hpAfter = (foe.hp - dmg).coerceAtLeast(0)
                    enemies = enemies.map { if (it.id == foe.id) it.copy(hp = hpAfter) else it }
                    t = t.note("☀️ Radiance of the Dawn sears ${foe.label} for $dmg radiant (${if (save >= dc) "saved" else "failed"} $save vs DC $dc).")
                }
                if (targets.isEmpty()) t = t.note("☀️ Radiance of the Dawn flares brightly, but no foes are within 30 ft.")
            }
            "Bardic Inspiration" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                e = e.copy(bonusUsed = true)
                val die = DndRules.bardicInspirationDie(s.level)
                s = s.copy(activeInspirationDie = die)
                t = t.note("🎵 Bardic Inspiration active (+1d$die added automatically to your next attack or check).", "An inspiring melody fills the air.")
            }
            "Cutting Words" -> {
                if (e.reactionUsed) return fail(combat, turn, sheet, "Reaction already used.")
                e = e.copy(reactionUsed = true, acBonus = e.acBonus + 3)
                t = t.note("🎭 Cutting Words: you distract foes (+3 effective AC until your next turn).", "Your cutting wit throws your foes off balance.")
            }
            "Wild Shape" -> {
                val isMoon = s.subclass.equals("Circle of the Moon", ignoreCase = true)
                if (isMoon) {
                    if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                    e = e.copy(bonusUsed = true)
                } else {
                    val begun = spendAction(e) ?: return fail(combat, turn, sheet, "No action left this turn.")
                    e = begun
                }
                val tempHp = if (isMoon) (s.level * 3).coerceAtLeast(3) else (s.level * 2).coerceAtLeast(2)
                s = s.copy(tempHp = maxOf(s.tempHp, tempHp))
                val styleNote = if (isMoon) "Combat Wild Shape (bonus action, +$tempHp temp HP)" else "Wild Shape (+$tempHp temp HP)"
                t = t.note("🐻 $styleNote.", "You shift into a fierce beast form.")
            }
            "Combat Wild Shape: Heal" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                if (s.slotsMax.getOrElse(0) { 0 } - s.slotsUsed.getOrElse(0) { 0 } <= 0) {
                    return fail(combat, turn, sheet, "No 1st-level spell slots left to heal in Wild Shape.")
                }
                e = e.copy(bonusUsed = true)
                s = s.useSlot(1)
                val heal = random.nextInt(1, 9)
                val before = s.hp
                s = s.withHpChange(heal)
                t = t.note("🐻 Combat Wild Shape Heal: spent 1st-level slot for +${s.hp - before} HP.", "Primal magic knits your wounds in beast form.")
            }
            "Natural Recovery", "Arcane Recovery" -> {
                s = s.recoverSlot(1)
                t = t.note("🔮 $featureName restores a 1st-level spell slot.", "Arcane energies replenish your magic.")
            }
            "Arcane Ward" -> {
                val wardHp = (s.level * 2 + s.mod(3).coerceAtLeast(1)).coerceAtLeast(3)
                s = s.copy(tempHp = maxOf(s.tempHp, wardHp))
                t = t.note("🛡️ Arcane Ward raised (+$wardHp temp HP).", "A shimmering ward of abjuration surrounds you.")
            }
            "Hex" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                val hasSlot = s.slotsMax.getOrElse(0) { 0 } - s.slotsUsed.getOrElse(0) { 0 } > 0
                if (!hasSlot) return fail(combat, turn, sheet, "No 1st-level spell slots left for Hex.")
                e = e.copy(bonusUsed = true)
                s = s.useSlot(1).copy(concentrationSpell = "Hex")
                t = t.note("👁️ Hex cast (Concentration: +1d6 necrotic damage on hits).", "You place a hex on your foe.")
            }
            "Hunter's Mark" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                val hasSlot = s.slotsMax.getOrElse(0) { 0 } - s.slotsUsed.getOrElse(0) { 0 } > 0
                if (!hasSlot) return fail(combat, turn, sheet, "No 1st-level spell slots left for Hunter's Mark.")
                e = e.copy(bonusUsed = true)
                s = s.useSlot(1).copy(concentrationSpell = "Hunter's Mark")
                t = t.note("🎯 Hunter's Mark cast (Concentration: +1d6 damage on weapon hits).", "You mark your quarry.")
            }
            "Flurry of Blows" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                val target = enemies.firstOrNull { !it.isDown && BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) <= 1 }
                    ?: return fail(combat, turn, sheet, "No adjacent enemy in melee reach for Flurry of Blows.")
                e = e.copy(bonusUsed = true)
                val martialDie = when { s.level >= 17 -> 10; s.level >= 11 -> 8; s.level >= 5 -> 6; else -> 4 }
                val atkMod = maxOf(s.mod(0), s.mod(1))
                val atkBonus = atkMod + s.profBonus
                val dmgExpr = "1d$martialDie+$atkMod bludgeoning"
                var totalDmg = 0
                var hits = 0
                var curHp = target.hp
                repeat(2) {
                    if (curHp > 0) {
                        val r = CombatEngine.resolveAttack(s.name, target.label, atkBonus, target.ac, dmgExpr, curHp, target.hpMax, RollMode.NORMAL, random)
                        if (r.isHit) {
                            hits++
                            val d = r.damageResult?.total ?: 0
                            totalDmg += d
                            curHp = (curHp - d).coerceAtLeast(0)
                        }
                    }
                }
                enemies = enemies.map { if (it.id == target.id) it.copy(hp = curHp) else it }
                t = if (hits > 0) {
                    t.note("🥋 Flurry of Blows (1 Ki): $hits/2 strikes hit ${target.label} for $totalDmg total!", "You unleash a rapid pair of unarmed strikes on ${target.label}.")
                } else {
                    t.note("🥋 Flurry of Blows (1 Ki): both unarmed strikes miss ${target.label}.", "Your rapid strikes miss ${target.label}.")
                }
            }
            "Patient Defense" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                e = e.copy(bonusUsed = true, dodging = true)
                t = t.note("🥋 Patient Defense (1 Ki): you take the Dodge action as a bonus action.", "You settle into a defensive stance.")
            }
            "Step of the Wind" -> {
                if (e.bonusUsed) return fail(combat, turn, sheet, "Bonus action already used.")
                val scaleFt = combat.grid.feetPerSquare.coerceAtLeast(5)
                val extraSpaces = (s.speed / scaleFt).coerceAtLeast(1)
                e = e.copy(
                    bonusUsed = true,
                    dashed = true,
                    disengaged = true,
                    movementLeft = e.movementLeft + extraSpaces,
                    movementMax = e.movementMax + extraSpaces
                )
                t = t.note("🥋 Step of the Wind (1 Ki): bonus Dash/Disengage (+${extraSpaces * scaleFt} ft movement).", "You glide across the battlefield.")
            }
            "Precision Attack" -> {
                val dieRoll = random.nextInt(1, 9)
                t = t.copy(precisionAttackBonus = t.precisionAttackBonus + dieRoll)
                    .note("🎯 Precision Attack (1 Superiority Die): +$dieRoll to your next attack roll.", "You steady your aim with practiced precision.")
            }
            "Trip Attack" -> {
                t = t.copy(tripAttackReadied = true)
                    .note("⚔️ Trip Attack readied (1 Superiority Die): +1d8 damage and knocks target prone on next hit.", "You prepare a sweeping strike.")
            }
            "Tides of Chaos" -> {
                t = t.copy(tidesOfChaosActive = true)
                    .note("🌀 Tides of Chaos: your next attack roll has advantage.", "Wild magic surges around your fingertips.")
            }
            "Quickened Spell" -> {
                e = e.copy(extraActions = e.extraActions + 1)
                t = t.note("✨ Quickened Spell: you gain an extra action to cast a spell this turn.", "Arcane power accelerates your casting.")
            }
            "Eldritch Invocations" -> {
                t = t.note("⚡ Agonizing Blast (+${s.mod(5).coerceAtLeast(1)} CHA mod applied automatically to Eldritch Blast).", "Your Eldritch Blast crackles with force.")
            }
            else -> return fail(combat, turn, sheet, "$featureName is passive or not automated.")
        }
        if (poolMax > 0) s = s.copy(featureUses = s.featureUses + (poolKey to (used + 1)))
        return done(combat.copy(enemies = enemies), t.copy(economy = e), s, combatOver = enemies.all { it.isDown })
    }

    // --------------------------------------------------------- player: reaction
    fun availableReactions(sheet: CharacterSheet): List<String> {
        val out = mutableListOf("Opportunity Attack", "Other reaction")
        val hasShield = sheet.spells.any {
            it.name.equals("Shield", ignoreCase = true) ||
                DndRules.findSpellRule(it.name)?.name.equals("Shield", ignoreCase = true)
        } && sheet.slotsMax.getOrElse(0) { 0 } - sheet.slotsUsed.getOrElse(0) { 0 } > 0
        if (hasShield) out.add("Shield")
        if (DndRules.featuresForClassAndLevel(sheet.cls, sheet.level, sheet.subclass, sheet.abilities).any { it.name == "Uncanny Dodge" }) {
            out.add("Uncanny Dodge")
        }
        return out
    }

    /** Shield / Uncanny Dodge are readied and trigger automatically when an enemy hits you. Anything else is spent now. */
    fun useReaction(combat: CombatState, turn: TurnState, sheet: CharacterSheet, label: String): TurnOutcome {
        if (sheet.hp <= 0) return fail(combat, turn, sheet, "You are down and can't act.")
        val e = turn.economy
        if (e.reactionUsed) return fail(combat, turn, sheet, "Reaction already used (it refreshes at the start of your turn).")
        if (e.readiedReaction.isNotEmpty()) return fail(combat, turn, sheet, "You already readied ${e.readiedReaction}.")
        return when (label) {
            "Shield", "Uncanny Dodge" ->
                done(combat, turn.copy(economy = e.copy(readiedReaction = label)).note("↩️ Readied $label (triggers when you are hit)."), sheet)
            else ->
                done(combat, turn.copy(economy = e.copy(reactionUsed = true)).note("↩️ Reaction used: $label", "You react: ${label.lowercase()}."), sheet)
        }
    }

    // ------------------------------------------------------------- companions
    fun addCompanion(
        turn: TurnState,
        name: String,
        template: String = name,
        random: Random = Random.Default,
        level: Int = 1,
        statsText: String = ""
    ): TurnState {
        val cleanName = name.trim().ifBlank { template.trim().ifBlank { "Companion" } }
        if (turn.allies.any { it.label.equals(cleanName, ignoreCase = true) }) {
            return turn
        }
        val t = EnemyTemplates.find(template)
        val scaled = if (level > 1 || statsText.isNotBlank()) {
            CombatEngine.parseNpcStats(statsText, template.ifBlank { t.name }, level)
        } else null

        val hpMax = scaled?.hpMax ?: t.hp
        val ac = scaled?.ac ?: t.ac
        val atkName = scaled?.attackName ?: t.attackName
        val atkBonus = scaled?.attackBonus ?: t.attackBonus
        val dmgExpr = scaled?.damageExpr ?: t.damageExpr
        val initMod = scaled?.initMod ?: t.initMod
        val rAtkName = scaled?.rangedAttackName ?: t.rangedAttackName
        val rAtkBonus = scaled?.rangedAttackBonus ?: t.rangedAttackBonus
        val rDmgExpr = scaled?.rangedDamageExpr ?: t.rangedDamageExpr
        val rRange = scaled?.rangedRangeSpaces ?: t.rangedRangeSpaces
        val speedSpaces = scaled?.speedSpaces ?: t.speedSpaces
        val bonusAction = scaled?.bonusActionName ?: t.bonusActionName

        val ally = Enemy(
            id = UUID.randomUUID().toString(), baseName = t.name,
            label = cleanName,
            hpMax = hpMax, hp = hpMax, ac = ac,
            attackName = atkName, attackBonus = atkBonus, damageExpr = dmgExpr,
            initMod = initMod, initiative = random.nextInt(1, 21) + initMod,
            x = (BattleMap.DEFAULT_PLAYER_X - 1).coerceAtLeast(1),
            y = BattleMap.DEFAULT_PLAYER_Y,
            rangedAttackName = rAtkName,
            rangedAttackBonus = rAtkBonus,
            rangedDamageExpr = rDmgExpr,
            rangedRangeSpaces = rRange,
            speedSpaces = speedSpaces,
            bonusActionName = bonusAction
        )
        return turn.copy(allies = turn.allies + ally)
    }

    // ---------------------------------------------------------------- end turn
    fun endTurn(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        random: Random = Random.Default,
        enemyDecisions: Map<String, EnemyTurnDecision> = emptyMap(),
        canSparePlayer: Boolean = false
    ): EndTurnOutcome {
        var base = turn
        if (base.dmPieces.isEmpty()) base = base.note("⏭️ You end your turn.", "You hold your ground.")
        val c = Ctx(combat, base, sheet, combat.round, enemyDecisions, canSparePlayer)
        if (!combat.enemies.all { it.isDown }) {
            val order = orderOf(combat, base, sheet.mod(1))
            runActors(c, order.indexOf("player"), true, random)
        }
        return finish(c, random)
    }

    /** Roll a death save as your turn, then enemies act. */
    fun deathSaveTurn(
        combat: CombatState, turn: TurnState, sheet: CharacterSheet,
        mode: RollMode = RollMode.NORMAL, random: Random = Random.Default,
        canSparePlayer: Boolean = false
    ): EndTurnOutcome {
        var s = sheet
        var t = turn
        val d20 = DiceRoller.rollD20(0, mode, random)
        when {
            d20.kept == 20 -> {
                s = s.copy(hp = 1, deathSaveSuccesses = 0, deathSaveFailures = 0).withoutCondition("unconscious")
                t = t.note("🌟 Natural 20 death save! You wake with 1 HP.", "You claw your way back to consciousness.")
            }
            d20.kept == 1 -> {
                val f = s.deathSaveFailures + 2
                s = s.copy(deathSaveFailures = f)
                t = t.note("💔 Natural 1 death save! ($f/3 failures)", if (f >= 3) "You succumb to your injuries." else "Your life slips further away.")
            }
            d20.kept >= 10 -> {
                val n = s.deathSaveSuccesses + 1
                s = s.copy(deathSaveSuccesses = n)
                t = t.note("💚 Death save success ($n/3)", if (n >= 3) "You stabilize." else "You cling to life.")
            }
            else -> {
                val f = s.deathSaveFailures + 1
                s = s.copy(deathSaveFailures = f)
                t = t.note("💔 Death save failure ($f/3)", if (f >= 3) "You succumb to your injuries." else "You slip closer to death.")
            }
        }
        return endTurn(combat, t, s, random, canSparePlayer = canSparePlayer)
    }

    fun fleeCombat(
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        random: Random = Random.Default
    ): EndTurnOutcome {
        if (sheet.hp <= 0 || sheet.conditions.any { it.equals("unconscious", ignoreCase = true) }) {
            val blockedTurn = turn.note("⚠️ You are unconscious and cannot flee!")
            return EndTurnOutcome(
                TurnOutcome(combat, blockedTurn, sheet),
                CombatRoundResult(
                    playerAttack = null,
                    enemyAttacks = emptyList(),
                    updatedCombatState = combat,
                    updatedSheet = sheet,
                    combatEnded = false,
                    victory = false,
                    defeat = false,
                    fled = false,
                    dmCombatMessage = "[COMBAT] You are unconscious and cannot flee.",
                    logSummary = "Cannot flee while unconscious."
                )
            )
        }
        val econ = spendAction(turn.economy)
        if (econ == null) {
            val failedTurn = turn.note("⚠️ You need an Action to attempt to flee!")
            return EndTurnOutcome(
                TurnOutcome(combat, failedTurn, sheet),
                CombatRoundResult(
                    playerAttack = null,
                    enemyAttacks = emptyList(),
                    updatedCombatState = combat,
                    updatedSheet = sheet,
                    combatEnded = false,
                    victory = false,
                    defeat = false,
                    fled = false,
                    dmCombatMessage = "[COMBAT] You have no Action left to flee this turn.",
                    logSummary = "No action left to flee."
                )
            )
        }

        // Contested check: Acrobatics (DEX) or Athletics (STR)
        val dexMod = sheet.mod(1)
        val strMod = sheet.mod(0)
        val bonus = maxOf(dexMod, strMod)
        val skillName = if (dexMod >= strMod) "Acrobatics" else "Athletics"

        // Disengage grants advantage
        val d1 = random.nextInt(20) + 1
        val roll = if (turn.economy.disengaged) {
            val d2 = random.nextInt(20) + 1
            maxOf(d1, d2)
        } else d1
        val total = roll + bonus

        // DC: 10 + 2 per adjacent conscious enemy
        val consciousEnemies = combat.enemies.filter { !it.isDown }
        val adjacentCount = consciousEnemies.count {
            kotlin.math.abs(it.x - combat.playerX) <= 1 && kotlin.math.abs(it.y - combat.playerY) <= 1
        }
        val dc = 10 + (adjacentCount * 2)
        val success = total >= dc

        var updatedTurn = turn.copy(economy = econ)
        if (success) {
            updatedTurn = updatedTurn.note("💨 You successfully flee from combat! ($skillName check $total vs DC $dc)", "You break away from the battle and retreat to safety.")
            val result = CombatRoundResult(
                playerAttack = null,
                enemyAttacks = emptyList(),
                updatedCombatState = CombatState.EMPTY,
                updatedSheet = sheet,
                combatEnded = true,
                victory = false,
                defeat = false,
                fled = true,
                dmCombatMessage = "[COMBAT END] You successfully broke away and fled to safety.",
                logSummary = updatedTurn.log.joinToString("\n")
            )
            val outcome = TurnOutcome(CombatState.EMPTY, updatedTurn, sheet)
            return EndTurnOutcome(outcome, result)
        } else {
            updatedTurn = updatedTurn.note("⚠️ Failed to flee! ($skillName check $total vs DC $dc) - Enemies cut off your escape!", "You attempt to flee, but your enemies cut off your retreat.")
            return endTurn(combat, updatedTurn, sheet, random)
        }
    }

    private fun finish(c: Ctx, random: Random): EndTurnOutcome {
        val victory = c.combat.enemies.all { it.isDown }
        val stabilizedCaptive = c.sheet.hp <= 0 && c.sheet.deathSaveSuccesses >= 3 && c.canSparePlayer && c.turn.allies.none { !it.isDown }
        val defeat = c.sheet.deathSaveFailures >= 3 || stabilizedCaptive
        val ended = victory || defeat
        val loot = if (victory) DndRules.rollLoot(c.combat.enemies, c.sheet.level, random) else null
        val newCombat = if (ended) CombatState.EMPTY
        else withOrder(c.combat.copy(round = c.round), c.turn, c.sheet.mod(1))
        val roundAnims = c.moveAnimations.toList()

        val result = CombatRoundResult(
            playerAttack = null,
            enemyAttacks = c.hits.toList(),
            updatedCombatState = newCombat,
            updatedSheet = c.sheet,
            combatEnded = ended,
            victory = victory,
            defeat = defeat,
            dmCombatMessage = "[COMBAT] " + c.turn.dmPieces.joinToString(" "),
            logSummary = c.turn.log.joinToString("\n"),
            lootReward = loot,
            moveAnimations = roundAnims
        )
        val fresh = TurnState(allies = c.turn.allies)
        val outcome = if (ended) TurnOutcome(newCombat, fresh, c.sheet, moveAnimations = roundAnims)
        else startPlayerTurn(newCombat, fresh, c.sheet).copy(moveAnimations = roundAnims)
        return EndTurnOutcome(outcome, result)
    }

    /**
     * Phase B.1.2 (Defect 3): Builds ONE canonical structured combat record from committed
     * round log lines (captured from `endRes.round.logSummary` or `openAtk.turn.log` before reset)
     * plus explicit before/after HP for both sides so no HP change is ever silent.
     */
    fun formatCombatExchangeRecord(
        enemyLabel: String,
        distFt: Int,
        enemyAc: Int,
        enemyHpBefore: Int,
        enemyHpAfter: Int,
        enemyHpMax: Int,
        playerHpBefore: Int,
        playerHpAfter: Int,
        playerHpMax: Int,
        roundLogLines: List<String>
    ): String = buildString {
        append("⚔️ Combat vs $enemyLabel ($distFt ft · AC $enemyAc)")
        val cleanLines = roundLogLines.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanLines.isNotEmpty()) {
            append("\n").append(cleanLines.joinToString("\n"))
        }
        val hpDeltas = buildList {
            if (enemyHpAfter != enemyHpBefore) {
                add("$enemyLabel HP: $enemyHpBefore → $enemyHpAfter/$enemyHpMax")
            } else {
                add("$enemyLabel HP: $enemyHpAfter/$enemyHpMax")
            }
            if (playerHpAfter != playerHpBefore) {
                add("Your HP: $playerHpBefore → $playerHpAfter/$playerHpMax")
            } else {
                add("Your HP: $playerHpAfter/$playerHpMax")
            }
        }
        append("\n").append(hpDeltas.joinToString(" · "))
    }

    /**
     * Builds a scene-grounded narration prompt for combat turns and combat-end/flee events
     * so the narrator never invents ungrounded dungeons, crypts, or pursuers.
     */
    fun buildGroundedCombatPrompt(
        dmText: String,
        stateBlock: String,
        opponentNames: List<String>,
        isCombatEnd: Boolean
    ): String = buildString {
        if (stateBlock.isNotBlank()) {
            append(stateBlock.trim()).append("\n\n")
        }
        if (opponentNames.isNotEmpty()) {
            append("COMMITTED OPPONENT(S): ").append(opponentNames.distinct().joinToString(", ")).append("\n")
        }
        append("COMMITTED OUTCOME: ").append(dmText.trim()).append("\n\n")
        if (isCombatEnd) {
            append("[Narrate this combat ending in 2 concise sentences using ONLY the committed location, committed exits, and committed opponent(s) above. Do NOT invent crypts, dungeons, new locations, pursuers, or new enemies. Do not mention numbers, AC, HP or dice. Do not output options or tags.]")
        } else {
            append("[Narrate this combat exchange in 2 to 3 concise sentences using ONLY the committed location and opponent(s) above. Do NOT invent new locations or enemies. Do not mention numbers, AC, HP or dice. Do not output options or tags.]")
        }
    }

    // ------------------------------------------------------------ enemy phase
    private fun runActors(c: Ctx, startIdx: Int, bumpRound: Boolean, random: Random) {
        val order = orderOf(c.combat, c.turn, c.sheet.mod(1))
        if (order.size <= 1) return
        var i = startIdx
        repeat(order.size) {
            i = (i + 1) % order.size
            if (i == 0 && bumpRound) c.round++
            val id = order[i]
            if (id == "player") return
            if (c.combat.enemies.all { it.isDown } || c.sheet.deathSaveFailures >= 3) return
            val foe = c.combat.enemies.firstOrNull { it.id == id }
            val ally = c.turn.allies.firstOrNull { it.id == id }
            if (foe != null && !foe.isDown) foeTurn(c, foe, random)
            else if (ally != null && !ally.isDown) allyTurn(c, ally, random)
        }
    }

    private fun foeTurn(c: Ctx, initialFoe: Enemy, random: Random) {
        var foe = c.combat.enemies.firstOrNull { it.id == initialFoe.id } ?: return
        if (RulesEngine.cannotAct(foe.activeConditions)) {
            c.say("💤 ${foe.label} can't act.", "${foe.label} is unable to act.")
            return
        }
        val s = c.sheet
        val playerTargetable = s.deathSaveFailures < 3 && !(s.hp == 0 && s.deathSaveSuccesses >= 3) && !(s.hp == 0 && c.canSparePlayer)
        val livingAllies = c.turn.allies.filter { !it.isDown }
        if (!playerTargetable && livingAllies.isEmpty()) return

        val decision = c.enemyDecisions[foe.id]
            ?: BattleMap.defaultDecisionFor(foe, c.combat, livingAllies, playerTargetable)

        // 1. Enemy Bonus Action (only if enemy actually has one defined)
        var moveBudget = foe.speedSpaces
        when (decision.bonusAction) {
            "AGGRESSIVE_MOVE" -> if (foe.bonusActionName == "Aggressive") {
                moveBudget += foe.speedSpaces
                c.say("💢 ${foe.label} uses bonus action: Aggressive (charges toward you).")
            }
            "DISENGAGE" -> if (foe.bonusActionName == "Nimble Escape") {
                c.say("↪️ ${foe.label} uses bonus action: Nimble Escape (Disengage).")
            }
            "HIDE" -> if (foe.bonusActionName == "Nimble Escape") {
                c.say("🫥 ${foe.label} uses bonus action: Nimble Escape (Hide).")
            }
        }
        if (decision.action == "DASH") {
            moveBudget += foe.speedSpaces
        }

        // 2. Enemy Movement on the grid (step-by-square, no teleport)
        val blocked = occupiedByOthers(c.combat, c.turn, ignoreId = foe.id)
        val wantsTargetTile = (decision.moveToX == c.combat.playerX && decision.moveToY == c.combat.playerY) ||
            livingAllies.any { it.x == decision.moveToX && it.y == decision.moveToY }
        val moveSteps = BattleMap.moveTowardsSteps(
            grid = c.combat.grid,
            startX = foe.x,
            startY = foe.y,
            targetX = decision.moveToX,
            targetY = decision.moveToY,
            maxSpaces = moveBudget,
            blocked = blocked,
            stopAdjacent = wantsTargetTile || decision.action == "MELEE"
        )
        val accumulatedSteps = ArrayList<GridPos>(moveSteps)
        if (moveSteps.isNotEmpty()) {
            val newPos = moveSteps.last()
            val movedSpaces = moveSteps.size
            foe = foe.copy(x = newPos.x, y = newPos.y)
            c.combat = c.combat.copy(enemies = c.combat.enemies.map { if (it.id == foe.id) foe else it })
            c.say("👣 ${foe.label} moves ${movedSpaces * c.combat.grid.feetPerSquare} ft to (${foe.x}, ${foe.y}).", "${foe.label} moves across the battlefield.")
        }

        // 3. Enemy Action (strictly enforced by distance and enemy's actual weapons)
        if (decision.action == "DODGE") {
            if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
            c.say("🛡️ ${foe.label} takes the Dodge action.", "${foe.label} braces defensively.")
            return
        }
        if (decision.action == "DASH") {
            if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
            c.say("💨 ${foe.label} Dashes to close the distance.", "${foe.label} rushes closer.")
            return
        }

        // Check if attacking an adjacent ally or the player
        val adjacentAlly = livingAllies.firstOrNull { BattleMap.chebyshevDistance(foe.x, foe.y, it.x, it.y) <= 1 }
        val distToPlayer = BattleMap.chebyshevDistance(foe.x, foe.y, c.combat.playerX, c.combat.playerY)

        when {
            playerTargetable && distToPlayer <= 1 -> {
                if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
                foeAttacksPlayer(c, foe, isRanged = false, random = random)
            }
            adjacentAlly != null -> {
                if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
                foeAttacksAlly(c, foe, adjacentAlly, isRanged = false, random = random)
            }
            playerTargetable && foe.hasRangedAttack && distToPlayer in 2..foe.rangedRangeSpaces -> {
                if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
                foeAttacksPlayer(c, foe, isRanged = true, random = random)
            }
            foe.hasRangedAttack && livingAllies.isNotEmpty() -> {
                if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
                val rangedAlly = livingAllies.firstOrNull {
                    BattleMap.chebyshevDistance(foe.x, foe.y, it.x, it.y) in 2..foe.rangedRangeSpaces
                }
                if (rangedAlly != null) {
                    foeAttacksAlly(c, foe, rangedAlly, isRanged = true, random = random)
                } else {
                    c.say("⏳ ${foe.label} is out of range (${distToPlayer * c.combat.grid.feetPerSquare} ft) and cannot reach.", "${foe.label} tries to get into position.")
                }
            }
            else -> {
                // If enemy wanted to melee but is still > 1 space away, use Dash to move further toward nearest target
                val dashSteps = BattleMap.moveTowardsSteps(
                    grid = c.combat.grid,
                    startX = foe.x,
                    startY = foe.y,
                    targetX = decision.moveToX,
                    targetY = decision.moveToY,
                    maxSpaces = foe.speedSpaces,
                    blocked = blocked,
                    stopAdjacent = true
                )
                if (dashSteps.isNotEmpty()) {
                    accumulatedSteps.addAll(dashSteps)
                    val dashPos = dashSteps.last()
                    foe = foe.copy(x = dashPos.x, y = dashPos.y)
                    c.combat = c.combat.copy(enemies = c.combat.enemies.map { if (it.id == foe.id) foe else it })
                    c.say("💨 ${foe.label} Dashes to (${foe.x}, ${foe.y}).", "${foe.label} dashes closer to you.")
                } else {
                    c.say("⏳ ${foe.label} is at (${foe.x}, ${foe.y}) (${distToPlayer * c.combat.grid.feetPerSquare} ft away) and out of melee reach.", "${foe.label} circles warily.")
                }
                if (accumulatedSteps.isNotEmpty()) c.moveAnimations.add(ActorMoveAnimation(foe.id, accumulatedSteps))
            }
        }
    }

    private fun foeAttacksAlly(c: Ctx, foe: Enemy, ally: Enemy, isRanged: Boolean, random: Random) {
        val weapon = if (isRanged) foe.rangedAttackName else foe.attackName
        val bonus = if (isRanged) foe.rangedAttackBonus else foe.attackBonus
        val dmgExpr = if (isRanged) foe.rangedDamageExpr else foe.damageExpr
        val r = CombatEngine.resolveAttack(foe.label, ally.label, bonus, ally.ac, dmgExpr, ally.hp, ally.hpMax, RollMode.NORMAL, random)
        if (!r.isHit) {
            c.say("🛡️ ${foe.label} missed ${ally.label} with $weapon", "${foe.label} misses ${ally.label} with $weapon.")
            return
        }
        c.turn = c.turn.copy(allies = c.turn.allies.map { if (it.id == ally.id) it.copy(hp = r.targetHpAfter) else it })
        val desc = CombatEngine.enemyDescriptor(r.targetHpAfter, ally.hpMax)
        c.say(
            "💥 ${foe.label} hit ${ally.label} with $weapon for ${r.damageResult?.total ?: 0} (${r.targetHpAfter}/${ally.hpMax} HP)",
            if (r.targetHpAfter == 0) "${foe.label} cuts down ${ally.label} with $weapon." else "${foe.label} hits ${ally.label} with $weapon, who is $desc."
        )
    }

    private fun foeAttacksPlayer(c: Ctx, foe: Enemy, isRanged: Boolean, random: Random) {
        var s = c.sheet
        val e = c.turn.economy
        val weapon = if (isRanged) foe.rangedAttackName else foe.attackName
        val bonus = if (isRanged) foe.rangedAttackBonus else foe.attackBonus
        val dmgExpr = if (isRanged) foe.rangedDamageExpr else foe.damageExpr
        val dist = BattleMap.chebyshevDistance(foe.x, foe.y, c.combat.playerX, c.combat.playerY)

        val adv = RulesEngine.resolveRollAdvantage(
            RollContext(
                rollType = RollType.ATTACK, label = weapon,
                attackerConditions = foe.activeConditions,
                targetConditions = s.conditions.map { ActiveCondition(it) },
                isMelee = !isRanged,
                isRanged = isRanged
            )
        )
        var mode = adv.finalMode
        if (s.recklessActive) mode = if (mode == RollMode.DISADVANTAGE) RollMode.NORMAL else RollMode.ADVANTAGE
        if (e.dodging) mode = if (mode == RollMode.ADVANTAGE) RollMode.NORMAL else RollMode.DISADVANTAGE
        val playerElevated = c.combat.playerElevatedObjectId.isNotBlank()
        val coverBonus = if (isRanged && BattleMap.hasHalfCoverAgainstRanged(
                grid = c.combat.grid,
                attackerX = foe.x,
                attackerY = foe.y,
                targetX = c.combat.playerX,
                targetY = c.combat.playerY,
                attackerElevated = false,
                targetElevated = playerElevated
            )
        ) 2 else 0
        val ac = s.ac + e.acBonus + coverBonus
        val r = CombatEngine.resolveAttack(foe.label, s.name, bonus, ac, dmgExpr, s.hp, s.hpMax, mode, random)
        c.hits.add(r)
        val roll = r.d20Result.toString()

        if (!r.isHit) {
            c.say("🛡️ ${foe.label} missed you with $weapon (${dist * 5} ft, $roll vs AC $ac)", "${foe.label} attacks with $weapon and misses you.")
            return
        }

        // Readied Shield: +5 AC, may turn the hit into a miss
        if (e.readiedReaction == "Shield" && !e.reactionUsed && !r.isCrit && s.hp > 0 &&
            s.slotsMax.getOrElse(0) { 0 } - s.slotsUsed.getOrElse(0) { 0 } > 0
        ) {
            s = s.useSlot(1)
            c.sheet = s
            c.turn = c.turn.copy(economy = e.copy(reactionUsed = true, acBonus = 5, readiedReaction = ""))
            if (r.d20Result.total < ac + 5) {
                c.say("✨ Shield! ${foe.label}'s $weapon is turned aside ($roll vs AC ${ac + 5})", "A shimmering barrier turns aside ${foe.label}'s $weapon.")
                return
            }
            c.say("✨ Shield cast, but ${foe.label}'s roll still beats AC ${ac + 5}.")
        }

        if (s.hp == 0) {
            // Strict 5e melee execution: any melee hit while unconscious at 0 HP is an automatic critical hit (2 failed death saves).
            val failsAdded = if (!isRanged || r.isCrit) 2 else 1
            val fails = s.deathSaveFailures + failsAdded
            c.sheet = s.copy(deathSaveFailures = fails)
            if (fails >= 3) c.say("💀 ${foe.label} hit you while down with $weapon. You died.", "${foe.label} strikes you while you are down. You succumb to your injuries.")
            else c.say("💥 ${foe.label} hit you while down with $weapon ($fails/3 failed saves)", "${foe.label} hits you while you are down.")
            return
        }

        val raw = r.damageResult?.total ?: 0
        val dmgType = damageTypeOf(dmgExpr)
        val isBearTotem = s.isRaging && s.subclass.equals("Path of the Totem Warrior", ignoreCase = true) && s.level >= 3 && !dmgType.equals("psychic", ignoreCase = true)
        var dmg = if (isBearTotem) {
            (raw / 2).coerceAtLeast(1)
        } else {
            RulesEngine.calculateDamageWithResistances(raw, dmgType, isRaging = s.isRaging).first
        }
        var tail = if (isBearTotem) " (Bear Totem resists)" else ""
        val e2 = c.turn.economy
        if (e2.readiedReaction == "Uncanny Dodge" && !e2.reactionUsed) {
            dmg /= 2
            tail += " (Uncanny Dodge halves it)"
            c.turn = c.turn.copy(economy = e2.copy(reactionUsed = true, readiedReaction = ""))
        }
        var ns = s.withHpChange(-dmg)
        if (ns.hp == 0) {
            val droppedConc = ns.concentrationSpell
            ns = ns.withCondition("unconscious").copy(concentrationSpell = "")
            val concNote = if (droppedConc.isNotBlank()) " Concentration on $droppedConc breaks." else ""
            c.say("💥 ${foe.label} hit you with $weapon for $dmg$tail ($roll). You're down!$concNote", "${foe.label} hits you with $weapon and you collapse, unconscious.")
        } else {
            c.say(
                "💥 ${foe.label} hit you with $weapon (${dist * 5} ft) for $dmg$tail ($roll) → ${ns.hp}/${ns.hpMax} HP",
                "${foe.label} hits you with $weapon. You are ${CombatEngine.playerDescriptor(ns.hp, ns.hpMax)}."
            )
            // Concentration check on taking damage: CON save DC = max(10, dmg / 2)
            if (dmg > 0 && ns.concentrationSpell.isNotBlank()) {
                val concSpell = ns.concentrationSpell
                val concDc = maxOf(10, dmg / 2)
                val concMode = if (ns.hasFeat("War Caster")) RollMode.ADVANTAGE else RollMode.NORMAL
                val concRoll = DiceRoller.rollD20(ns.saveModifier(2), concMode, random)
                if (concRoll.total >= concDc) {
                    c.say("🧠 Concentration check ($concSpell): $concRoll vs DC $concDc — maintained!")
                } else {
                    ns = ns.copy(concentrationSpell = "")
                    c.say("💔 Concentration check ($concSpell): $concRoll vs DC $concDc — concentration broken!", "Your focus slips and $concSpell fades.")
                }
            }
        }
        c.sheet = ns
    }

    private fun allyTurn(c: Ctx, initialAlly: Enemy, random: Random) {
        var ally = c.turn.allies.firstOrNull { it.id == initialAlly.id } ?: return
        val foes = c.combat.enemies.filter { !it.isDown }
        if (foes.isEmpty()) return
        val target = foes.minByOrNull { BattleMap.chebyshevDistance(ally.x, ally.y, it.x, it.y) } ?: foes[random.nextInt(foes.size)]

        val blocked = occupiedByOthers(c.combat, c.turn, ignoreId = ally.id)
        val allySteps = BattleMap.moveTowardsSteps(
            grid = c.combat.grid,
            startX = ally.x,
            startY = ally.y,
            targetX = target.x,
            targetY = target.y,
            maxSpaces = ally.speedSpaces,
            blocked = blocked,
            stopAdjacent = true
        )
        if (allySteps.isNotEmpty()) {
            c.moveAnimations.add(ActorMoveAnimation(ally.id, allySteps))
            val movedPos = allySteps.last()
            ally = ally.copy(x = movedPos.x, y = movedPos.y)
            c.turn = c.turn.copy(allies = c.turn.allies.map { if (it.id == ally.id) ally else it })
        }

        val dist = BattleMap.chebyshevDistance(ally.x, ally.y, target.x, target.y)
        val useRanged = dist > 1 && ally.hasRangedAttack && dist <= ally.rangedRangeSpaces
        if (dist > 1 && !useRanged) {
            c.say("👣 ${ally.label} moves toward ${target.label}.")
            return
        }

        val weapon = if (useRanged) ally.rangedAttackName else ally.attackName
        val bonus = if (useRanged) ally.rangedAttackBonus else ally.attackBonus
        val dmgExpr = if (useRanged) ally.rangedDamageExpr else ally.damageExpr
        val hasHelpAdvantage = c.turn.helpedAllyId.isNotBlank() &&
            (c.turn.helpedAllyId == ally.id || c.turn.helpedAllyId.equals(ally.label, ignoreCase = true))
        val attackMode = if (hasHelpAdvantage) RollMode.ADVANTAGE else RollMode.NORMAL
        if (hasHelpAdvantage) {
            c.turn = c.turn.copy(helpedAllyId = "")
        }
        val r = CombatEngine.resolveAttack(ally.label, target.label, bonus, target.ac, dmgExpr, target.hp, target.hpMax, attackMode, random)
        if (!r.isHit) {
            c.say("🛡️ ${ally.label} missed ${target.label} with $weapon", "${ally.label} misses ${target.label}.")
            return
        }
        c.combat = c.combat.copy(enemies = c.combat.enemies.map { if (it.id == target.id) it.copy(hp = r.targetHpAfter) else it })
        val desc = CombatEngine.enemyDescriptor(r.targetHpAfter, target.hpMax)
        c.say(
            "⚔️ ${ally.label} hit ${target.label} with $weapon for ${r.damageResult?.total ?: 0} → $desc",
            if (r.targetHpAfter == 0) "${ally.label} cuts down ${target.label}." else "${ally.label} hits ${target.label}, who is $desc."
        )
    }
}
