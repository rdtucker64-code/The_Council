package com.dmgallery.campfire

import kotlin.random.Random

enum class PropRollKind {
    LOCKPICK,
    TRAP_SAVE,
    CLUE_CHECK
}

data class PropRollRequest(
    val skill: String,
    val dc: Int,
    val reason: String,
    val kind: PropRollKind
)

data class PropOutcome(
    val propId: String,
    val propName: String,
    val unlockedClue: ClueEntity? = null,
    val lootItems: List<String> = emptyList(),
    val goldFound: Int = 0,
    val needsRoll: PropRollRequest? = null,
    val trapTriggered: Boolean = false,
    val trapDamage: Int = 0,
    val unlockedNow: Boolean = false,
    val alreadySearched: Boolean = false,
    val mechanicalSummary: String
)

/**
 * Deterministic loot tables by furniture catalog ID so searching chests, desks, shelves,
 * crates, and altars feels genuinely game-like without letting the LLM invent items.
 */
object LootTables {

    fun roll(
        catalogId: String,
        level: Int,
        rng: Random,
        skin: CampaignSkin
    ): Pair<Int, List<String>> {
        val id = catalogId.trim().lowercase()
        val scale = level.coerceIn(1, 10)
        return when {
            id.contains("chest") || id.contains("strongbox") || id.contains("footlocker") || id.contains("safe") -> {
                val gold = rng.nextInt(5, 16) + scale * 3
                val items = when (rng.nextInt(5)) {
                    0 -> listOf("Potion of Healing")
                    1 -> listOf("Lockpicks")
                    2 -> listOf("Torch", "Rations")
                    3 -> listOf("Antitoxin")
                    else -> emptyList()
                }
                gold to items
            }
            id.contains("desk") || id.contains("counter") || id.contains("bar") -> {
                val gold = if (rng.nextInt(100) < 60) rng.nextInt(2, 10) + scale else 0
                val items = when (rng.nextInt(6)) {
                    0 -> listOf("Ink & Quill")
                    1 -> listOf("Wax Seal Ring")
                    2 -> listOf("Brass Key")
                    else -> emptyList()
                }
                gold to items
            }
            id.contains("bookshelf") || id.contains("shelf") || id.contains("cabinet") || id.contains("wardrobe") -> {
                val gold = if (rng.nextInt(100) < 25) rng.nextInt(1, 6) else 0
                val items = when (rng.nextInt(6)) {
                    0 -> listOf("Scroll of Minor Lore")
                    1 -> listOf("Old Ledger")
                    2 -> listOf("Bandages")
                    else -> emptyList()
                }
                gold to items
            }
            id.contains("crate") || id.contains("barrel") || id.contains("cask") -> {
                val gold = if (rng.nextInt(100) < 35) rng.nextInt(1, 5) else 0
                val items = when (rng.nextInt(5)) {
                    0 -> listOf("Rations")
                    1 -> listOf("Torch")
                    2 -> listOf("Rope (50ft)")
                    else -> emptyList()
                }
                gold to items
            }
            id.contains("altar") || id.contains("shrine") -> {
                val gold = if (rng.nextInt(100) < 45) rng.nextInt(3, 12) else 0
                val items = if (rng.nextInt(4) == 0) listOf("Potion of Healing") else emptyList()
                gold to items
            }
            else -> 0 to emptyList()
        }
    }
}

/**
 * App-owned prop interaction & clue-anchoring engine.
 * Binds unfound location clues to specific interactable furniture objects on room creation
 * and resolves locks, traps, skill checks, and loot deterministically before calling the LLM
 * for short flavor narration.
 */
object PropInteraction {

    /**
     * Deterministically binds unfound clues at [locationId] with blank `anchorObjectId`
     * onto interactable furniture props in [grid]. Clues without an available prop keep
     * `anchorObjectId = ""` so [ClueDirector] can still surface them on room search.
     */
    fun anchorCluesToProps(
        clues: List<ClueEntity>,
        locationId: String,
        grid: BattleGrid,
        seed: Long
    ): List<ClueEntity> {
        val interactables = grid.objects.filter { it.interactable }
        if (interactables.isEmpty()) return clues

        val alreadyUsed = clues
            .filter { it.locationId == locationId && it.anchorObjectId.isNotBlank() }
            .map { it.anchorObjectId }
            .toMutableSet()
        val freeProps = interactables
            .filter { it.id !in alreadyUsed }
            .shuffled(Random(seed))
            .toMutableList()
        if (freeProps.isEmpty()) return clues

        fun pickPropForClue(clue: ClueEntity): FurnitureObject? {
            if (freeProps.isEmpty()) return null
            val text = "${clue.title} ${clue.text}".lowercase()
            val preferredIdx = when {
                listOf("ledger", "letter", "note", "journal", "paper", "book", "receipt", "map", "seal")
                    .any { text.contains(it) } ->
                    freeProps.indexOfFirst {
                        val c = it.catalogId.lowercase()
                        c.contains("desk") || c.contains("shelf") || c.contains("counter") || c.contains("cabinet")
                    }
                listOf("key", "vial", "dagger", "coin", "ring", "lockbox", "amulet")
                    .any { text.contains(it) } ->
                    freeProps.indexOfFirst {
                        val c = it.catalogId.lowercase()
                        c.contains("chest") || c.contains("strongbox") || c.contains("crate") || c.contains("bed")
                    }
                else -> -1
            }
            return if (preferredIdx >= 0) freeProps.removeAt(preferredIdx) else freeProps.removeAt(0)
        }

        return clues.map { c ->
            if (c.locationId == locationId && !c.found && c.anchorObjectId.isBlank() && c.active) {
                val chosen = pickPropForClue(c)
                if (chosen != null) c.copy(anchorObjectId = chosen.id) else c
            } else {
                c
            }
        }
    }

    /**
     * Resolves a player's Search/Open interaction with [prop].
     * Returns [PropOutcome] with `needsRoll` if a trap save, lockpick check, or clue check is required.
     */
    fun resolve(
        prop: FurnitureObject,
        anchoredClue: ClueEntity?,
        sheet: CharacterSheet?,
        rng: Random,
        skin: CampaignSkin,
        rollSuccess: Boolean? = null,
        rollKind: PropRollKind? = null
    ): PropOutcome {
        val activeAnchored = anchoredClue?.takeIf { !it.found }

        if (prop.opened && activeAnchored == null) {
            return PropOutcome(
                propId = prop.id,
                propName = prop.name,
                alreadySearched = true,
                mechanicalSummary = "You already searched the ${prop.name}; nothing else remains inside."
            )
        }

        var trapDamage = 0
        var trapTriggered = false
        if (prop.trapped && !prop.opened) {
            if (rollKind != PropRollKind.TRAP_SAVE && rollKind != PropRollKind.LOCKPICK && rollKind != PropRollKind.CLUE_CHECK) {
                return PropOutcome(
                    propId = prop.id,
                    propName = prop.name,
                    needsRoll = PropRollRequest(
                        skill = "DEX save",
                        dc = prop.trapDc,
                        reason = "A hidden trap springs inside ${prop.name}!",
                        kind = PropRollKind.TRAP_SAVE
                    ),
                    mechanicalSummary = "A trap clicks inside ${prop.name}!"
                )
            }
            if (rollKind == PropRollKind.TRAP_SAVE) {
                trapTriggered = true
                if (rollSuccess == false) {
                    trapDamage = (DiceRoller.rollDamage(prop.trapDamageDice, crit = false, random = rng)?.total ?: 3).coerceAtLeast(1)
                }
            }
        }

        var unlockedNow = false
        if (prop.locked && !prop.opened) {
            if (rollKind != PropRollKind.LOCKPICK && rollKind != PropRollKind.CLUE_CHECK) {
                return PropOutcome(
                    propId = prop.id,
                    propName = prop.name,
                    trapTriggered = trapTriggered,
                    trapDamage = trapDamage,
                    needsRoll = PropRollRequest(
                        skill = "Sleight of Hand",
                        dc = prop.lockDc,
                        reason = "${prop.name} is locked.",
                        kind = PropRollKind.LOCKPICK
                    ),
                    mechanicalSummary = "${prop.name} is locked."
                )
            }
            if (rollKind == PropRollKind.LOCKPICK) {
                if (rollSuccess != true) {
                    val trapPart = if (trapDamage > 0) " The trap deals $trapDamage damage." else ""
                    return PropOutcome(
                        propId = prop.id,
                        propName = prop.name,
                        trapTriggered = trapTriggered,
                        trapDamage = trapDamage,
                        mechanicalSummary = "You fail to pick the lock on ${prop.name}; it stays shut.$trapPart"
                    )
                }
                unlockedNow = true
            }
        }

        if (activeAnchored != null &&
            activeAnchored.triggerSkill.isNotBlank() &&
            activeAnchored.triggerDc > 0 &&
            rollKind != PropRollKind.CLUE_CHECK
        ) {
            return PropOutcome(
                propId = prop.id,
                propName = prop.name,
                trapTriggered = trapTriggered,
                trapDamage = trapDamage,
                unlockedNow = unlockedNow,
                needsRoll = PropRollRequest(
                    skill = activeAnchored.triggerSkill,
                    dc = activeAnchored.triggerDc,
                    reason = "Searching ${prop.name} closely...",
                    kind = PropRollKind.CLUE_CHECK
                ),
                mechanicalSummary = "Examining ${prop.name} closely."
            )
        }

        val clueUnlocked = if (activeAnchored != null &&
            (rollKind != PropRollKind.CLUE_CHECK || rollSuccess != false)
        ) {
            activeAnchored
        } else {
            null
        }

        val (goldFound, lootItems) = if (!prop.opened) {
            LootTables.roll(prop.catalogId, sheet?.level ?: 1, rng, skin)
        } else {
            0 to emptyList()
        }

        val parts = mutableListOf<String>()
        if (unlockedNow) parts.add("You pick the lock on ${prop.name}.")
        if (trapTriggered) {
            parts.add(
                if (trapDamage > 0) "A trap snaps shut for $trapDamage damage."
                else "You dodge a hidden trap."
            )
        }
        if (clueUnlocked != null) {
            parts.add("Found clue '${clueUnlocked.title}': ${clueUnlocked.text}")
        } else if (activeAnchored != null && rollKind == PropRollKind.CLUE_CHECK && rollSuccess == false) {
            parts.add("You rifle through ${prop.name} but miss what's hidden inside.")
        }
        if (goldFound > 0) {
            val curr = if (goldFound == 1) skin.currencySingular else skin.currencyPlural
            parts.add("Found $goldFound $curr.")
        }
        if (lootItems.isNotEmpty()) {
            parts.add("Found ${lootItems.joinToString(", ")}.")
        }
        if (parts.isEmpty()) {
            parts.add("You search ${prop.name} thoroughly, finding nothing of value.")
        }

        return PropOutcome(
            propId = prop.id,
            propName = prop.name,
            unlockedClue = clueUnlocked,
            lootItems = lootItems,
            goldFound = goldFound,
            trapTriggered = trapTriggered,
            trapDamage = trapDamage,
            unlockedNow = unlockedNow,
            alreadySearched = false,
            mechanicalSummary = parts.joinToString(" ")
        )
    }
}
