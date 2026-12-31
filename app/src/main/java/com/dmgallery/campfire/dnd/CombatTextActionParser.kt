package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*

enum class CombatMoveDirection {
    CLOSER,
    AWAY
}

enum class WeaponIntentKind {
    UNARMED,
    NAMED_WEAPON,
    GENERIC_MELEE,
    GENERIC_RANGED,
    GENERIC_ANY
}

data class WeaponResolutionResult(
    val attack: Attack?,
    val kind: WeaponIntentKind,
    val errorMessage: String = ""
)

data class ParsedCombatTextAction(
    val moveDirection: CombatMoveDirection? = null,
    val hasAttack: Boolean = false,
    val targetEnemyId: String? = null,
    val rawText: String = ""
) {
    val isHandledInCombat: Boolean get() = moveDirection != null || hasAttack
}

/**
 * Deterministic weapon selection from player wording + committed CharacterSheet attacks/inventory.
 * Guarantees unarmed wording (punch/kick/fist/etc.) NEVER silently falls back to an equipped
 * ranged weapon (e.g., Aether-Dart).
 */
object CombatWeaponResolver {

    private val UNARMED_REGEX = Regex(
        "\\b(punch|punches|punched|punching|fist|fists|kick|kicks|kicked|kicking|" +
            "headbutt|slap|elbow|knee|unarmed|bare\\s+hands?|bare-handed|" +
            "sock|uppercut|slug|jab|right\\s+hook|left\\s+hook|brawl|swing\\s+at\\s+(?:him|her|them|the\\s+\\w+)\\s+with\\s+my\\s+fists?)\\b",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_MELEE_REGEX = Regex(
        "\\b(slash|stab|swing|cleave|hack|bash|chop|thrust|impale|whack|smash|slice|cut|strike\\s+melee|melee)\\b",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_RANGED_REGEX = Regex(
        "\\b(shoot|fire|snipe|loose|throw|hurl|toss|blast|bolt|arrow|dart|ranged)\\b",
        RegexOption.IGNORE_CASE
    )

    private val WITH_WEAPON_HINT_REGEX = Regex(
        "\\b(?:with|using)\\s+(?:my\\s+|a\\s+|an\\s+|the\\s+)?([a-z][a-z0-9'-]*(?:\\s+[a-z][a-z0-9'-]*)?)\\b",
        RegexOption.IGNORE_CASE
    )

    private val VERB_OWNED_WEAPON_HINT_REGEX = Regex(
        "\\b(?:fire|shoot|swing)\\s+(?:my\\s+|a\\s+|an\\s+|the\\s+)([a-z][a-z0-9'-]*(?:\\s+[a-z][a-z0-9'-]*)?)\\b",
        RegexOption.IGNORE_CASE
    )

    private val KNOWN_WEAPON_NOUNS = setOf(
        "sword", "longsword", "shortsword", "greatsword", "cutlass", "rapier", "scimitar", "blade",
        "dagger", "knife", "dirk", "axe", "handaxe", "greataxe", "battleaxe", "mace", "hammer",
        "warhammer", "maul", "club", "quarterstaff", "staff", "spear", "pike", "halberd", "glaive",
        "flail", "morningstar", "whip", "bow", "longbow", "shortbow", "crossbow", "sling",
        "pistol", "rifle", "blaster", "gun", "carbine", "shotgun", "musket", "flintlock",
        "dart", "javelin", "lance", "trident", "scourge", "katana", "saber", "sabre"
    )

    fun isExplicitUnarmedWording(playerText: String): Boolean =
        UNARMED_REGEX.containsMatchIn(playerText)

    fun isRangedIntentWording(playerText: String): Boolean =
        !isExplicitUnarmedWording(playerText) && GENERIC_RANGED_REGEX.containsMatchIn(playerText)

    fun isMeleeIntentWording(playerText: String): Boolean =
        isExplicitUnarmedWording(playerText) || GENERIC_MELEE_REGEX.containsMatchIn(playerText)

    fun unarmedStrikeFor(sheet: CharacterSheet): Attack {
        val isMonk = CampaignAliasResolver.resolveClass(sheet.cls).contains("monk", ignoreCase = true)
        val strMod = sheet.mod(0)
        val dexMod = sheet.mod(1)
        val abilityMod = if (isMonk) maxOf(strMod, dexMod) else strMod
        val bonus = abilityMod + sheet.profBonus
        val dmg = if (isMonk) {
            val die = when {
                sheet.level >= 17 -> "1d10"
                sheet.level >= 11 -> "1d8"
                sheet.level >= 5 -> "1d6"
                else -> "1d4"
            }
            val modPart = if (abilityMod >= 0) "+$abilityMod" else "$abilityMod"
            "$die$modPart bludgeoning"
        } else {
            "${(1 + strMod).coerceAtLeast(1)} bludgeoning"
        }
        return Attack("Unarmed Strike", bonus, dmg)
    }

    private fun isAttackRanged(attack: Attack): Boolean {
        val n = attack.name.lowercase()
        return DndRules.isRangedWeapon(attack.name) ||
            n.contains("dart") || n.contains("pistol") || n.contains("rifle") ||
            n.contains("blaster") || n.contains("bow") || n.contains("sling") ||
            n.contains("bolt") || n.contains("beam") || n.contains("ray")
    }

    private fun findNamedAttackInSheet(playerText: String, sheet: CharacterSheet): Attack? {
        val low = playerText.lowercase()
        // 1. Exact/substring match on Attack.name
        sheet.attacks.firstOrNull { atk ->
            atk.name.isNotBlank() && low.contains(atk.name.lowercase())
        }?.let { return it }

        // 2. Distinctive token match on Attack.name (e.g., "dart" for "Aether-Dart", "cutlass" for "Rusty Cutlass")
        val stopWords = setOf("the", "and", "with", "from", "strike", "attack", "heavy", "light", "rusty", "old", "iron", "steel")
        sheet.attacks.firstOrNull { atk ->
            val tokens = atk.name.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 4 && it !in stopWords }
            tokens.any { tok -> Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(low) }
        }?.let { return it }

        // 3. Weapon present in sheet.inventory (not yet listed in sheet.attacks)
        val invMatch = sheet.inventory.firstOrNull { item ->
            val itemLow = item.name.lowercase()
            val hasWeaponWord = KNOWN_WEAPON_NOUNS.any { w -> Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(itemLow) }
            hasWeaponWord && (low.contains(itemLow) ||
                itemLow.split(Regex("[^a-z0-9]+")).any { tok ->
                    tok.length >= 4 && tok in KNOWN_WEAPON_NOUNS && Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(low)
                })
        }
        if (invMatch != null) {
            val info = DndRules.findWeaponInfo(invMatch.name)
            val ranged = info?.isRanged == true || DndRules.isRangedWeapon(invMatch.name)
            val mod = if (ranged || info?.isFinesse == true) maxOf(sheet.mod(0), sheet.mod(1)) else sheet.mod(0)
            val dmgMod = if (mod >= 0) "+$mod" else "$mod"
            val dmg = if (ranged) "1d6$dmgMod piercing" else "1d6$dmgMod slashing"
            return Attack(invMatch.name, mod + sheet.profBonus, dmg)
        }
        return null
    }

    private fun extractUnownedWeaponNoun(playerText: String): String? {
        val candidates = WITH_WEAPON_HINT_REGEX.findAll(playerText) + VERB_OWNED_WEAPON_HINT_REGEX.findAll(playerText)
        for (match in candidates) {
            val phrase = match.groupValues[1].trim().lowercase()
            val words = phrase.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
            if (words.any { it in KNOWN_WEAPON_NOUNS }) {
                return phrase
            }
        }
        return null
    }

    fun resolve(
        playerText: String,
        sheet: CharacterSheet,
        distanceSpaces: Int = 1
    ): WeaponResolutionResult {
        val text = playerText.trim()
        // 1. Explicit unarmed wording ALWAYS resolves to Unarmed Strike (never an equipped ranged weapon!)
        if (isExplicitUnarmedWording(text)) {
            return WeaponResolutionResult(unarmedStrikeFor(sheet), WeaponIntentKind.UNARMED)
        }

        // 2. Named weapon from player's sheet.attacks or sheet.inventory
        findNamedAttackInSheet(text, sheet)?.let { matched ->
            return WeaponResolutionResult(matched, WeaponIntentKind.NAMED_WEAPON)
        }

        // 3. Explicit mention of a weapon the player does NOT possess
        val unowned = extractUnownedWeaponNoun(text)
        if (unowned != null) {
            return WeaponResolutionResult(
                attack = null,
                kind = WeaponIntentKind.NAMED_WEAPON,
                errorMessage = "You don't have a $unowned equipped or in your inventory."
            )
        }

        val meleeAttacks = sheet.attacks.filterNot { isAttackRanged(it) }
        val rangedAttacks = sheet.attacks.filter { isAttackRanged(it) }

        // 4. Generic melee verb -> prefer melee weapon or unarmed, NEVER ranged
        if (GENERIC_MELEE_REGEX.containsMatchIn(text)) {
            val melee = meleeAttacks.firstOrNull() ?: unarmedStrikeFor(sheet)
            return WeaponResolutionResult(melee, WeaponIntentKind.GENERIC_MELEE)
        }

        // 5. Generic ranged verb -> prefer ranged weapon, else honest error
        if (GENERIC_RANGED_REGEX.containsMatchIn(text)) {
            val ranged = rangedAttacks.firstOrNull()
            return if (ranged != null) {
                WeaponResolutionResult(ranged, WeaponIntentKind.GENERIC_RANGED)
            } else {
                WeaponResolutionResult(
                    attack = null,
                    kind = WeaponIntentKind.GENERIC_RANGED,
                    errorMessage = "You don't have a ranged weapon equipped."
                )
            }
        }

        // 6. Generic "attack <target>" -> distance-appropriate choice
        val fallback = if (distanceSpaces <= 1) {
            meleeAttacks.firstOrNull() ?: unarmedStrikeFor(sheet)
        } else {
            rangedAttacks.firstOrNull() ?: meleeAttacks.firstOrNull() ?: unarmedStrikeFor(sheet)
        }
        return WeaponResolutionResult(fallback, WeaponIntentKind.GENERIC_ANY)
    }
}

/**
 * Parses free-text player combat commands (movement, combined move+attack, or attack)
 * and picks deterministic grid tiles using BattleMap pathfinding so combat distance
 * actually updates instead of staying stuck at 25 ft.
 */
object CombatTextActionParser {

    private val MOVE_CLOSER_REGEX = Regex(
        "\\b(move\\s+closer|step\\s+closer|get\\s+closer|close\\s+(?:the\\s+)?(?:distance|gap|in)|" +
            "advance(?:\\s+toward|\\s+on)?|rush(?:\\s+at|\\s+toward|\\s+up\\s+to)?|" +
            "charge(?:\\s+at|\\s+toward)?|run\\s+(?:up\\s+to|toward|at|closer)|" +
            "walk\\s+(?:up\\s+to|toward|closer)|approach|move\\s+(?:up\\s+to|into\\s+melee|in\\s+close|toward))\\b",
        RegexOption.IGNORE_CASE
    )

    private val MOVE_AWAY_REGEX = Regex(
        "\\b(step\\s+back|move\\s+back|back\\s+away|back\\s+up|retreat|fall\\s+back|" +
            "pull\\s+back|put\\s+distance|keep\\s+(?:my\\s+)?distance|move\\s+away)\\b",
        RegexOption.IGNORE_CASE
    )

    fun parse(playerText: String, combatState: CombatState): ParsedCombatTextAction {
        val trimmed = playerText.trim()
        if (trimmed.isBlank() || !combatState.active) return ParsedCombatTextAction(rawText = trimmed)
        if (InputRouteClassifier.isNegated(trimmed)) return ParsedCombatTextAction(rawText = trimmed)

        val moveDir = when {
            MOVE_CLOSER_REGEX.containsMatchIn(trimmed) -> CombatMoveDirection.CLOSER
            MOVE_AWAY_REGEX.containsMatchIn(trimmed) -> CombatMoveDirection.AWAY
            else -> null
        }

        val hasAttack = AttackDetector.isAttackIntent(trimmed) ||
            CombatWeaponResolver.isExplicitUnarmedWording(trimmed) ||
            CombatWeaponResolver.isMeleeIntentWording(trimmed) ||
            CombatWeaponResolver.isRangedIntentWording(trimmed)

        val livingEnemies = combatState.enemies.filter { !it.isDown }
        val matchedName = AttackDetector.findTargetNpcName(
            trimmed,
            livingEnemies.joinToString(", ") { it.label },
            livingEnemies.map { it.baseName }
        )
        val targetId = livingEnemies.firstOrNull { enemy ->
            matchedName != null && (
                enemy.label.equals(matchedName, ignoreCase = true) ||
                    enemy.baseName.equals(matchedName, ignoreCase = true)
                )
        }?.id ?: livingEnemies.firstOrNull { enemy ->
            val low = trimmed.lowercase()
            low.contains(enemy.label.lowercase()) || low.contains(enemy.baseName.lowercase()) ||
                enemy.baseName.split(" ").any { part -> part.length >= 4 && low.contains(part.lowercase()) }
        }?.id ?: livingEnemies.minByOrNull {
            BattleMap.chebyshevDistance(combatState.playerX, combatState.playerY, it.x, it.y)
        }?.id

        return ParsedCombatTextAction(
            moveDirection = moveDir,
            hasAttack = hasAttack,
            targetEnemyId = targetId,
            rawText = trimmed
        )
    }

    /**
     * Picks the best reachable passable unoccupied tile within [turn.economy.movementLeft]
     * that moves the player closer to [target] (stopping adjacent if reachable).
     */
    fun pickStepTowardTarget(
        combat: CombatState,
        turn: TurnState,
        target: Enemy
    ): Pair<Int, Int>? {
        val moveLeft = turn.economy.movementLeft
        if (moveLeft <= 0) return null
        val curDist = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, target.x, target.y)
        if (curDist <= 1) return null

        val occupied = buildSet {
            combat.enemies.filter { !it.isDown }.forEach { add(GridPos(it.x, it.y)) }
            turn.allies.filter { !it.isDown }.forEach { add(GridPos(it.x, it.y)) }
        }

        var bestPos: Pair<Int, Int>? = null
        var bestDist = curDist
        var bestCost = Int.MAX_VALUE

        for (y in 0 until combat.grid.height) {
            for (x in 0 until combat.grid.width) {
                if (x == combat.playerX && y == combat.playerY) continue
                val pos = GridPos(x, y)
                if (pos in occupied) continue
                if (!combat.grid.isPassableForMover(x, y, combat.playerElevatedObjectId)) continue
                val d = BattleMap.chebyshevDistance(x, y, target.x, target.y)
                if (d >= curDist) continue
                if (d > bestDist) continue
                val path = BattleMap.findPath(
                    grid = combat.grid,
                    startX = combat.playerX,
                    startY = combat.playerY,
                    destX = x,
                    destY = y,
                    blocked = occupied,
                    elevatedObjectId = combat.playerElevatedObjectId
                )
                if (!path.reachable || path.totalCost > moveLeft) continue
                if (d < bestDist || (d == bestDist && path.totalCost < bestCost)) {
                    bestDist = d
                    bestCost = path.totalCost
                    bestPos = x to y
                }
            }
        }
        return bestPos
    }

    /**
     * Picks the best reachable tile within [turn.economy.movementLeft] that increases
     * distance from the nearest living enemy.
     */
    fun pickStepAwayFromEnemies(
        combat: CombatState,
        turn: TurnState
    ): Pair<Int, Int>? {
        val moveLeft = turn.economy.movementLeft
        val living = combat.enemies.filter { !it.isDown }
        if (moveLeft <= 0 || living.isEmpty()) return null
        val curMinDist = living.minOf { BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) }

        val occupied = buildSet {
            living.forEach { add(GridPos(it.x, it.y)) }
            turn.allies.filter { !it.isDown }.forEach { add(GridPos(it.x, it.y)) }
        }

        var bestPos: Pair<Int, Int>? = null
        var bestMinDist = curMinDist
        var bestCost = Int.MAX_VALUE

        for (y in 0 until combat.grid.height) {
            for (x in 0 until combat.grid.width) {
                if (x == combat.playerX && y == combat.playerY) continue
                val pos = GridPos(x, y)
                if (pos in occupied) continue
                if (!combat.grid.isPassableForMover(x, y, combat.playerElevatedObjectId)) continue
                val minD = living.minOf { BattleMap.chebyshevDistance(x, y, it.x, it.y) }
                if (minD <= curMinDist || minD < bestMinDist) continue
                val path = BattleMap.findPath(
                    grid = combat.grid,
                    startX = combat.playerX,
                    startY = combat.playerY,
                    destX = x,
                    destY = y,
                    blocked = occupied,
                    elevatedObjectId = combat.playerElevatedObjectId
                )
                if (!path.reachable || path.totalCost > moveLeft) continue
                if (minD > bestMinDist || (minD == bestMinDist && path.totalCost < bestCost)) {
                    bestMinDist = minD
                    bestCost = path.totalCost
                    bestPos = x to y
                }
            }
        }
        return bestPos
    }
}
