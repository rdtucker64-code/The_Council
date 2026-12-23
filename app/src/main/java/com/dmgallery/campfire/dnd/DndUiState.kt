package com.dmgallery.campfire

/**
 * Sealed overlay state rendered on top of the full-screen top-down map in D&D mode.
 */
sealed interface DndOverlay {
    data object None : DndOverlay

    data class Dialogue(
        val npcId: String,
        val npcName: String
    ) : DndOverlay

    data class Result(
        val title: String,
        val text: String,
        val loot: List<String> = emptyList(),
        val clueTitle: String? = null,
        val rollSummary: String? = null
    ) : DndOverlay

    data class Shop(
        val shop: ShopEntity,
        val npcName: String
    ) : DndOverlay

    data object Combat : DndOverlay

    data class Travel(
        val targetLocationId: String? = null,
        val activePlanJson: String = "",
        val encounterTitle: String = "",
        val encounterNarration: String = "",
        val waitingForContinue: Boolean = false
    ) : DndOverlay
}

data class JournalTabCounts(
    val quests: Int = 0,
    val people: Int = 0,
    val map: Int = 0,
    val log: Int = 0
) {
    fun countFor(tabKey: String): Int = when (tabKey) {
        TAB_QUESTS -> quests
        TAB_PEOPLE -> people
        TAB_MAP -> map
        TAB_LOG -> log
        else -> 0
    }

    companion object {
        const val TAB_QUESTS = "quests"
        const val TAB_PEOPLE = "people"
        const val TAB_MAP = "map"
        const val TAB_LOG = "log"

        val ALL_TABS = listOf(TAB_QUESTS, TAB_PEOPLE, TAB_MAP, TAB_LOG)
    }
}

/**
 * Pure computation of per-tab unread counts and total Journal badge count
 * from current campaign entity counts vs persisted `journalLastSeen` counts.
 */
object JournalBadgeTracker {

    fun computeCounts(
        quests: List<QuestEntity>,
        steps: List<QuestStepEntity>,
        clues: List<ClueEntity>,
        npcs: List<NpcEntity>,
        locations: List<LocationEntity>,
        logMessageCount: Int
    ): JournalTabCounts {
        val questsTotal = quests.count { !it.status.equals("HIDDEN", ignoreCase = true) } +
            steps.count { it.status.equals("ACTIVE", ignoreCase = true) || it.status.equals("DONE", ignoreCase = true) } +
            clues.count { it.found }
        val peopleTotal = npcs.count {
            it.metState.equals("MET", ignoreCase = true) || it.metState.equals("HEARD_OF", ignoreCase = true)
        }
        val mapTotal = locations.count { it.visited }
        return JournalTabCounts(
            quests = questsTotal,
            people = peopleTotal,
            map = mapTotal,
            log = logMessageCount.coerceAtLeast(0)
        )
    }

    fun computeUnreads(
        current: JournalTabCounts,
        lastSeen: Map<String, Int>
    ): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (tab in JournalTabCounts.ALL_TABS) {
            val cur = current.countFor(tab)
            val seen = lastSeen[tab] ?: 0
            out[tab] = (cur - seen).coerceAtLeast(0)
        }
        return out
    }

    fun totalUnread(unreads: Map<String, Int>): Int =
        unreads.values.sum().coerceAtLeast(0)
}

data class CombatRollBadge(
    val actor: String,
    val attackName: String,
    val rollText: String,
    val outcomeText: String,
    val isPlayer: Boolean,
    val isHit: Boolean
) {
    fun compactLine(): String = when {
        rollText.isNotBlank() && outcomeText.isNotBlank() -> "$actor · $attackName: $rollText ($outcomeText)"
        rollText.isNotBlank() -> "$actor · $attackName: $rollText"
        else -> "$actor · $attackName ($outcomeText)"
    }
}

/**
 * Parses [TurnState.log] and [CombatRoundResult.logSummary] lines into compact
 * roll-total + attack-name badges for the combat HUD strip.
 */
object CombatRollFormatter {

    private val ROLL_TOTAL_REGEX = Regex("""=\s*(-?\d+)""")
    private val SAVE_ROLL_REGEX = Regex("""(?:saved|failed),\s*(-?\d+)\s*vs\s*DC\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val PLAYER_HIT_REGEX = Regex("""^(?:⚔️\s*)?(CRIT!\s*)?You hit .+? with (.+?)\s*(?:\(\d+\s*ft\)|at\s+\d+\s*ft)?\s*for\s+(\d+)""", RegexOption.IGNORE_CASE)
    private val PLAYER_MISS_REGEX = Regex("""^(?:🛡️\s*)?You missed .+? with (.+?)\s*(?:at\s+\d+\s*ft|\()""", RegexOption.IGNORE_CASE)
    private val SPELL_HIT_REGEX = Regex("""^✨\s*(.+?)\s+hits\s+.+?\s+for\s+(\d+)""", RegexOption.IGNORE_CASE)
    private val SPELL_MISS_REGEX = Regex("""^✨\s*(.+?)\s+fails to harm\s+""", RegexOption.IGNORE_CASE)
    private val HEAL_REGEX = Regex("""^(?:💚|🧪)\s*(?:You use\s+)?(.+?)(?:\s+heals\s+|:\s*\+)(\d+)\s*HP""", RegexOption.IGNORE_CASE)
    private val ENEMY_HIT_REGEX = Regex("""^💥\s*(.+?)\s+hit\s+(?:you|.+?)\s+with\s+(.+?)\s*(?:\(\d+\s*ft\)\s*)?for\s+(\d+)""", RegexOption.IGNORE_CASE)
    private val ENEMY_MISS_REGEX = Regex("""^🛡️\s*(?!You missed)(.+?)\s+missed\s+(?:you|.+?)\s+with\s+(.+?)(?:\s*\(|$)""", RegexOption.IGNORE_CASE)
    private val OA_HIT_REGEX = Regex("""^⚠️\s*Opportunity Attack!\s*(.+?)\s+hits you with\s+(.+?)\s+for\s+(\d+)""", RegexOption.IGNORE_CASE)
    private val OA_MISS_REGEX = Regex("""^↩️\s*Opportunity Attack:\s*(.+?)\s+swings with\s+(.+?)\s+as you move away""", RegexOption.IGNORE_CASE)

    fun fromAttackResolution(
        res: AttackResolution,
        weaponName: String,
        isPlayer: Boolean
    ): CombatRollBadge {
        val total = res.d20Result.total.toString()
        val outcome = when {
            !res.isHit -> "Miss"
            res.isCrit -> "CRIT ${res.damageResult?.total ?: 0} dmg"
            else -> "${res.damageResult?.total ?: 0} dmg"
        }
        return CombatRollBadge(
            actor = if (isPlayer) "You" else res.attackerName,
            attackName = weaponName.ifBlank { "Attack" },
            rollText = total,
            outcomeText = outcome,
            isPlayer = isPlayer,
            isHit = res.isHit
        )
    }

    fun parseLogLines(lines: List<String>): List<CombatRollBadge> {
        val out = ArrayList<CombatRollBadge>()
        for (raw in lines) {
            val line = raw.trim()
            if (line.isBlank()) continue
            val totalMatch = ROLL_TOTAL_REGEX.find(line)?.groupValues?.getOrNull(1).orEmpty()

            PLAYER_HIT_REGEX.find(line)?.let { m ->
                val isCrit = m.groupValues[1].isNotBlank()
                val atk = m.groupValues[2].trim()
                val dmg = m.groupValues[3]
                out.add(
                    CombatRollBadge(
                        actor = "You",
                        attackName = atk,
                        rollText = totalMatch,
                        outcomeText = if (isCrit) "CRIT $dmg dmg" else "$dmg dmg",
                        isPlayer = true,
                        isHit = true
                    )
                )
                continue
            }

            PLAYER_MISS_REGEX.find(line)?.let { m ->
                val atk = m.groupValues[1].trim()
                out.add(
                    CombatRollBadge(
                        actor = "You",
                        attackName = atk,
                        rollText = totalMatch,
                        outcomeText = "Miss",
                        isPlayer = true,
                        isHit = false
                    )
                )
                continue
            }

            SPELL_HIT_REGEX.find(line)?.let { m ->
                val spell = m.groupValues[1].trim()
                val dmg = m.groupValues[2]
                val saveMatch = SAVE_ROLL_REGEX.find(line)
                val rollLabel = when {
                    totalMatch.isNotBlank() -> totalMatch
                    saveMatch != null -> "DC ${saveMatch.groupValues[2]}"
                    line.contains("auto-hit", ignoreCase = true) -> "Auto"
                    else -> ""
                }
                out.add(
                    CombatRollBadge(
                        actor = "You",
                        attackName = spell,
                        rollText = rollLabel,
                        outcomeText = "$dmg dmg",
                        isPlayer = true,
                        isHit = true
                    )
                )
                continue
            }

            SPELL_MISS_REGEX.find(line)?.let { m ->
                val spell = m.groupValues[1].trim()
                val saveMatch = SAVE_ROLL_REGEX.find(line)
                val rollLabel = when {
                    totalMatch.isNotBlank() -> totalMatch
                    saveMatch != null -> "Save ${saveMatch.groupValues[1]}"
                    else -> ""
                }
                out.add(
                    CombatRollBadge(
                        actor = "You",
                        attackName = spell,
                        rollText = rollLabel,
                        outcomeText = "Miss",
                        isPlayer = true,
                        isHit = false
                    )
                )
                continue
            }

            HEAL_REGEX.find(line)?.let { m ->
                val name = m.groupValues[1].trim()
                val hp = m.groupValues[2]
                out.add(
                    CombatRollBadge(
                        actor = "You",
                        attackName = name,
                        rollText = "",
                        outcomeText = "+$hp HP",
                        isPlayer = true,
                        isHit = true
                    )
                )
                continue
            }

            ENEMY_HIT_REGEX.find(line)?.let { m ->
                val foe = m.groupValues[1].trim()
                val weapon = m.groupValues[2].trim()
                val dmg = m.groupValues[3]
                out.add(
                    CombatRollBadge(
                        actor = foe,
                        attackName = weapon,
                        rollText = totalMatch,
                        outcomeText = "$dmg dmg",
                        isPlayer = false,
                        isHit = true
                    )
                )
                continue
            }

            ENEMY_MISS_REGEX.find(line)?.let { m ->
                val foe = m.groupValues[1].trim()
                val weapon = m.groupValues[2].trim()
                out.add(
                    CombatRollBadge(
                        actor = foe,
                        attackName = weapon,
                        rollText = totalMatch,
                        outcomeText = "Miss",
                        isPlayer = false,
                        isHit = false
                    )
                )
                continue
            }

            OA_HIT_REGEX.find(line)?.let { m ->
                val foe = m.groupValues[1].trim()
                val weapon = m.groupValues[2].trim()
                val dmg = m.groupValues[3]
                out.add(
                    CombatRollBadge(
                        actor = foe,
                        attackName = "$weapon OA",
                        rollText = totalMatch,
                        outcomeText = "$dmg dmg",
                        isPlayer = false,
                        isHit = true
                    )
                )
                continue
            }

            OA_MISS_REGEX.find(line)?.let { m ->
                val foe = m.groupValues[1].trim()
                val weapon = m.groupValues[2].trim()
                out.add(
                    CombatRollBadge(
                        actor = foe,
                        attackName = "$weapon OA",
                        rollText = totalMatch,
                        outcomeText = "Miss",
                        isPlayer = false,
                        isHit = false
                    )
                )
            }
        }
        return out
    }
}
