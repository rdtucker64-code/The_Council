package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

val ABILITY_NAMES = listOf("STR", "DEX", "CON", "INT", "WIS", "CHA")

fun signed(n: Int): String = if (n >= 0) "+$n" else "$n"

data class SkillEntry(val name: String, val mod: Int)
data class Attack(val name: String, val bonus: Int, val damage: String)
data class SpellEntry(val name: String, val level: Int)
data class ItemEntry(val name: String, val qty: Int = 1)

private fun JSONArray?.objs(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.ints(size: Int, def: Int): List<Int> = List(size) { i -> this?.optInt(i, def) ?: def }

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

data class RestSummary(
    val updatedSheet: CharacterSheet,
    val hpHealed: Int = 0,
    val hitDiceSpent: Int = 0,
    val hitDiceRolls: List<Int> = emptyList(),
    val slotsRestored: Boolean = false,
    val featuresReset: List<String> = emptyList()
) {
    fun toDisplayString(isLongRest: Boolean = false): String {
        val parts = mutableListOf<String>()
        if (isLongRest) {
            parts.add("Long rest taken: HP ${updatedSheet.hp}/${updatedSheet.hpMax}")
            if (slotsRestored) parts.add("all spell slots restored")
            if (featuresReset.isNotEmpty()) parts.add("features reset (${featuresReset.joinToString(", ")})")
            parts.add("1 exhaustion cleared")
        } else {
            val hdPart = if (hitDiceSpent > 0) "spent $hitDiceSpent hit dice (+$hpHealed HP)" else "0 hit dice spent"
            parts.add("Short rest taken: $hdPart, HP ${updatedSheet.hp}/${updatedSheet.hpMax}")
            if (slotsRestored) parts.add("Pact Magic slots restored")
            if (featuresReset.isNotEmpty()) parts.add("recovered ${featuresReset.joinToString(", ")}")
        }
        return parts.joinToString("; ") + "."
    }
}

data class CharacterSheet(
    val name: String = "Adventurer",
    val race: String = "",
    val cls: String = "",
    val level: Int = 1,
    val hpMax: Int = 10,
    val hp: Int = 10,
    val tempHp: Int = 0,
    val ac: Int = 10,
    val speed: Int = 30,
    val abilities: List<Int> = List(6) { 10 },
    val skills: List<SkillEntry> = emptyList(),
    val attacks: List<Attack> = emptyList(),
    val slotsMax: List<Int> = List(9) { 0 },
    val slotsUsed: List<Int> = List(9) { 0 },
    val spells: List<SpellEntry> = emptyList(),
    val inventory: List<ItemEntry> = emptyList(),
    val gold: Int = 0,
    val conditions: List<String> = emptyList(),
    val notes: String = "",
    val saveProfs: List<String> = emptyList(),
    val xp: Int = 0,
    val deathSaveSuccesses: Int = 0,
    val deathSaveFailures: Int = 0,
    val hitDiceMax: Int = level,
    val hitDiceUsed: Int = 0,
    val featureUses: Map<String, Int> = emptyMap(),
    val isRaging: Boolean = false,
    val rageRoundsLeft: Int = 0,
    val background: String = "",
    val feats: List<String> = emptyList(),
    val faction: String = "",
    val faith: String = "",
    val subclass: String = "",
    val expertiseSkills: List<String> = emptyList(),
    val concentrationSpell: String = "",
    val activeInspirationDie: Int = 0,
    val smiteReadiedSlotLevel: Int = 0,
    val recklessActive: Boolean = false
) {
    fun mod(i: Int): Int = Math.floorDiv(abilities.getOrElse(i) { 10 } - 10, 2)
    val profBonus: Int get() = 2 + (level - 1) / 4

    val hexActive: Boolean get() = concentrationSpell.equals("Hex", ignoreCase = true)
    val huntersMarkActive: Boolean get() = concentrationSpell.equals("Hunter's Mark", ignoreCase = true)

    fun hasFeat(name: String): Boolean =
        feats.any { it.equals(name.trim(), ignoreCase = true) }

    fun effectiveSaveProfs(): List<String> =
        if (saveProfs.isNotEmpty()) saveProfs else DndData.findClass(cls)?.saves.orEmpty()

    fun isSaveProficient(abilityIdx: Int): Boolean {
        val abbrev = ABILITY_NAMES.getOrNull(abilityIdx) ?: return false
        return effectiveSaveProfs().any { it.equals(abbrev, ignoreCase = true) }
    }

    fun saveModifier(abilityIdx: Int): Int =
        mod(abilityIdx) + if (isSaveProficient(abilityIdx)) profBonus else 0

    fun isSkillProficient(skillName: String): Boolean =
        skills.any { it.name.equals(skillName, ignoreCase = true) }

    fun hasExpertise(skillName: String): Boolean =
        expertiseSkills.any { it.equals(skillName, ignoreCase = true) }

    fun hasJackOfAllTrades(): Boolean {
        val resolved = CampaignAliasResolver.resolveClass(cls).lowercase()
        return resolved.contains("bard") && level >= 2
    }

    fun skillModifier(skillName: String): Int {
        val abilityIdx = RollEngine.SKILL_ABILITY.entries
            .firstOrNull { it.key.equals(skillName.trim(), ignoreCase = true) }?.value
        if (abilityIdx == null) {
            return skills.firstOrNull { it.name.equals(skillName, ignoreCase = true) }?.mod ?: 0
        }
        val base = mod(abilityIdx)
        return when {
            hasExpertise(skillName) -> base + profBonus * 2
            isSkillProficient(skillName) -> base + profBonus
            hasJackOfAllTrades() -> base + (profBonus / 2)
            else -> base
        }
    }

    fun spellAbilityIdx(): Int = CombatTurns.spellAbilityIdx(cls)
    fun spellAttackBonus(): Int = mod(spellAbilityIdx()) + profBonus
    fun spellSaveDc(): Int = 8 + mod(spellAbilityIdx()) + profBonus

    /**
     * Recomputes derived modifiers (save proficiencies, proficient skill modifiers, weapon attack
     * bonuses including proficiency, and hitDiceMax) from live abilities, level, and expertise.
     */
    fun recalculateDerivedStats(): CharacterSheet {
        val resolvedSaves = effectiveSaveProfs()
        val updatedSkills = skills.map { s ->
            val abilityIdx = RollEngine.SKILL_ABILITY.entries
                .firstOrNull { it.key.equals(s.name.trim(), ignoreCase = true) }?.value
            if (abilityIdx != null) {
                val mult = if (hasExpertise(s.name)) 2 else 1
                s.copy(mod = mod(abilityIdx) + profBonus * mult)
            } else s
        }
        val isMonk = CampaignAliasResolver.resolveClass(cls).lowercase().contains("monk")
        val updatedAttacks = attacks.map { atk ->
            val wInfo = DndRules.findWeaponInfo(atk.name)
            if (wInfo != null) {
                val abilityMod = when {
                    wInfo.isRanged -> mod(1)
                    wInfo.isFinesse || (isMonk && (wInfo.name.equals("Unarmed Strike", true) || "light" in wInfo.properties || wInfo.name.equals("Quarterstaff", true) || wInfo.name.equals("Spear", true))) ->
                        maxOf(mod(0), mod(1))
                    else -> mod(0)
                }
                atk.copy(bonus = abilityMod + profBonus)
            } else atk
        }
        return copy(
            saveProfs = resolvedSaves,
            skills = updatedSkills,
            attacks = updatedAttacks,
            hitDiceMax = level.coerceAtLeast(1)
        )
    }

    // ---- changes ----
    fun withHpChange(delta: Int): CharacterSheet {
        if (delta >= 0) {
            val newHp = (hp + delta).coerceAtMost(hpMax)
            val isWaking = (hp == 0 && newHp > 0)
            val isAboveHalf = (newHp > hpMax / 2)
            var newConditions = conditions
            if (isWaking) {
                newConditions = newConditions.filterNot {
                    it.equals("unconscious", ignoreCase = true) || it.equals("bleeding", ignoreCase = true)
                }
            }
            if (isAboveHalf) {
                newConditions = newConditions.filterNot { it.equals("bloodied", ignoreCase = true) }
            }
            return copy(
                hp = newHp,
                deathSaveSuccesses = if (isWaking) 0 else deathSaveSuccesses,
                deathSaveFailures = if (isWaking) 0 else deathSaveFailures,
                conditions = newConditions
            )
        }
        var dmg = -delta
        var temp = tempHp
        val absorbed = minOf(temp, dmg)
        temp -= absorbed
        dmg -= absorbed
        val finalHp = (hp - dmg).coerceAtLeast(0)
        var newConditions = conditions
        if (finalHp == 0) {
            if (!newConditions.any { it.equals("unconscious", ignoreCase = true) }) {
                newConditions = newConditions + "unconscious"
            }
        } else if (finalHp <= hpMax / 2) {
            if (!newConditions.any { it.equals("bloodied", ignoreCase = true) }) {
                newConditions = newConditions + "bloodied"
            }
        }
        val ragingStill = if (finalHp == 0) false else isRaging
        return copy(
            tempHp = temp,
            hp = finalHp,
            conditions = newConditions,
            isRaging = ragingStill,
            rageRoundsLeft = if (finalHp == 0) 0 else rageRoundsLeft,
            concentrationSpell = if (finalHp == 0) "" else concentrationSpell
        )
    }

    fun withItem(item: ItemEntry): CharacterSheet {
        val i = inventory.indexOfFirst { it.name.equals(item.name, ignoreCase = true) }
        return if (i < 0) copy(inventory = inventory + item)
        else copy(inventory = inventory.toMutableList().also { it[i] = it[i].copy(qty = it[i].qty + item.qty) })
    }

    fun withItemAdded(itemName: String, qty: Int = 1): CharacterSheet =
        if (itemName.isBlank()) this else withItem(ItemEntry(itemName.trim(), qty.coerceAtLeast(1)))

    fun withItemRemoved(itemName: String, qty: Int = 1): CharacterSheet {
        if (itemName.isBlank() || qty <= 0) return this
        val i = inventory.indexOfFirst { it.name.equals(itemName.trim(), ignoreCase = true) }
        if (i < 0) return this
        val cur = inventory[i]
        val nextQty = cur.qty - qty
        return if (nextQty <= 0) {
            copy(inventory = inventory.filterIndexed { idx, _ -> idx != i })
        } else {
            copy(inventory = inventory.toMutableList().also { it[i] = cur.copy(qty = nextQty) })
        }
    }

    fun withGoldChange(delta: Int): CharacterSheet =
        copy(gold = (gold + delta).coerceAtLeast(0))

    fun withXpAdded(delta: Int): CharacterSheet =
        copy(xp = (xp + delta).coerceAtLeast(0))

    fun levelUp(): CharacterSheet {
        val newLevel = (level + 1).coerceAtMost(20)
        if (newLevel <= level) return this
        val hitDie = DndRules.classHitDieInfo(cls)
        val conMod = mod(2)
        val hpGain = (hitDie.avgRoll + conMod).coerceAtLeast(1)
        val newHpMax = hpMax + hpGain
        val newSlotsMax = DndRules.casterSpellSlots(cls, newLevel)
        val finalSlotsMax = if (newSlotsMax.any { it > 0 }) newSlotsMax else slotsMax
        return copy(
            level = newLevel,
            hpMax = newHpMax,
            hp = (hp + hpGain).coerceAtMost(newHpMax),
            hitDiceMax = newLevel,
            slotsMax = finalSlotsMax
        ).recalculateDerivedStats()
    }

    fun withoutItem(item: ItemEntry): CharacterSheet {
        if (item.name.isBlank()) return this
        val i = inventory.indexOfFirst {
            it.name.equals(item.name, ignoreCase = true) ||
                    it.name.contains(item.name, ignoreCase = true) ||
                    item.name.contains(it.name, ignoreCase = true)
        }
        if (i < 0) return this
        val left = inventory[i].qty - item.qty
        return copy(inventory = inventory.toMutableList().also {
            if (left > 0) it[i] = it[i].copy(qty = left) else it.removeAt(i)
        })
    }

    fun withCondition(c: String): CharacterSheet {
        val v = c.trim().lowercase().take(24)
        return if (v.isBlank() || conditions.contains(v)) this else copy(conditions = conditions + v)
    }

    fun withoutCondition(c: String): CharacterSheet =
        copy(conditions = conditions.filterNot { it.equals(c.trim(), ignoreCase = true) })

    fun useSlot(level: Int): CharacterSheet {
        val i = level - 1
        if (i !in 0..8) return this
        val used = slotsUsed.toMutableList()
        used[i] = (used[i] + 1).coerceAtMost(slotsMax[i])
        return copy(slotsUsed = used)
    }

    fun recoverSlot(level: Int): CharacterSheet {
        val i = level - 1
        if (i !in 0..8) return this
        val used = slotsUsed.toMutableList()
        used[i] = (used[i] - 1).coerceAtLeast(0)
        return copy(slotsUsed = used)
    }

    fun shortRest(hitDiceToSpend: Int): CharacterSheet =
        shortRestDetailed(hitDiceToSpend).updatedSheet

    fun shortRestDetailed(
        hitDiceToSpend: Int,
        random: kotlin.random.Random = kotlin.random.Random.Default
    ): RestSummary {
        val available = (hitDiceMax - hitDiceUsed).coerceAtLeast(0)
        val count = if (available > 0 && hitDiceToSpend > 0) hitDiceToSpend.coerceAtMost(available) else 0
        val hitDie = DndRules.classHitDieInfo(cls)
        val conMod = mod(2)
        val rolls = mutableListOf<Int>()
        var healedTotal = 0
        for (i in 0 until count) {
            val roll = random.nextInt(1, hitDie.dieSides + 1)
            rolls.add(roll)
            healedTotal += (roll + conMod).coerceAtLeast(1)
        }
        val newHp = (hp + healedTotal).coerceAtMost(hpMax)
        val actualHealed = (newHp - hp).coerceAtLeast(0)

        val rules = DndRules.featuresForClassAndLevel(cls, level, subclass, abilities)
        val shortResetNames = rules
            .filter { rule -> rule.resetOn.contains("short", ignoreCase = true) }
            .map { rule -> rule.name }
            .toSet()

        val resetFeatures = mutableListOf<String>()
        val updatedFeatureUses = featureUses.toMutableMap()
        shortResetNames.forEach { fName ->
            if ((updatedFeatureUses.remove(fName) ?: 0) > 0) {
                resetFeatures.add(fName)
            }
        }

        // Warlock Pact Magic restores all spell slots on Short Rest
        val isWarlock = CampaignAliasResolver.resolveClass(cls).lowercase().contains("warlock")
        val hadUsedSlots = slotsUsed.any { it > 0 }
        val nextSlotsUsed = if (isWarlock) List(9) { 0 } else slotsUsed
        val slotsRestored = isWarlock && hadUsedSlots

        val updated = copy(
            hp = newHp,
            hitDiceUsed = (hitDiceUsed + count).coerceAtMost(hitDiceMax),
            slotsUsed = nextSlotsUsed,
            featureUses = updatedFeatureUses,
            isRaging = false,
            rageRoundsLeft = 0,
            concentrationSpell = "",
            smiteReadiedSlotLevel = 0,
            recklessActive = false
        )
        return RestSummary(
            updatedSheet = updated,
            hpHealed = actualHealed,
            hitDiceSpent = count,
            hitDiceRolls = rolls,
            slotsRestored = slotsRestored,
            featuresReset = resetFeatures
        )
    }

    fun longRest(): CharacterSheet = longRestDetailed().updatedSheet

    fun longRestDetailed(): RestSummary {
        val recoveredDice = (hitDiceMax / 2).coerceAtLeast(1)
        val newHitDiceUsed = (hitDiceUsed - recoveredDice).coerceAtLeast(0)
        val newConditions = conditions.mapNotNull { cond ->
            if (cond.startsWith("exhaustion", ignoreCase = true)) {
                val exLevel = Regex("\\d+").find(cond)?.value?.toIntOrNull() ?: 1
                if (exLevel > 1) "exhaustion ${exLevel - 1}" else null
            } else cond
        }
        val hpHealed = (hpMax - hp).coerceAtLeast(0)
        val slotsRestored = slotsUsed.any { it > 0 }
        val resetFeatures = featureUses.filterValues { it > 0 }.keys.toList()
        val updated = copy(
            hp = hpMax,
            hitDiceUsed = newHitDiceUsed,
            slotsUsed = List(9) { 0 },
            featureUses = emptyMap(),
            isRaging = false,
            rageRoundsLeft = 0,
            conditions = newConditions,
            deathSaveSuccesses = 0,
            deathSaveFailures = 0,
            tempHp = 0,
            concentrationSpell = "",
            activeInspirationDie = 0,
            smiteReadiedSlotLevel = 0,
            recklessActive = false
        )
        return RestSummary(
            updatedSheet = updated,
            hpHealed = hpHealed,
            hitDiceSpent = 0,
            hitDiceRolls = emptyList(),
            slotsRestored = slotsRestored,
            featuresReset = resetFeatures
        )
    }

    // ---- text for the DM ----
    fun statusLine(): String {
        val slots = (0 until 9).filter { slotsMax[it] > 0 }
            .joinToString(", ") { "L${it + 1} ${slotsMax[it] - slotsUsed[it]}/${slotsMax[it]}" }
        return "HP $hp/$hpMax" + (if (tempHp > 0) " (+$tempHp temp)" else "") + ", AC $ac" +
                (if (conditions.isNotEmpty()) ", conditions: ${conditions.joinToString(", ")}" else "") +
                (if (slots.isNotEmpty()) ", spell slots left: $slots" else "") + ", gold $gold" + ", XP $xp" +
                (if (isRaging) ", RAGING" else "")
    }

    fun promptText(): String = buildString {
        val bgSuffix = if (background.isNotBlank()) ", $background" else ""
        append("Name: $name ($race $cls$bgSuffix, level $level)\n")
        append(statusLine()).append(", speed $speed\n")
        if (faction.isNotBlank() || faith.isNotBlank()) {
            append("Affiliations: ")
            append(
                listOfNotNull(
                    faction.takeIf { it.isNotBlank() }?.let { "Faction: $it" },
                    faith.takeIf { it.isNotBlank() }?.let { "Faith: $it" }
                ).joinToString(", ")
            )
            append('\n')
        }
        if (feats.isNotEmpty()) append("Feats: ").append(feats.joinToString(", ")).append('\n')
        if (attacks.isNotEmpty()) append("Attacks: ").append(attacks.joinToString(", ") { it.name }).append('\n')
        if (spells.isNotEmpty()) append("Spells: ").append(spells.joinToString(", ") { it.name + if (it.level == 0) " (cantrip)" else " (L${it.level})" }).append('\n')
        append("Inventory: ").append(if (inventory.isEmpty()) "nothing" else inventory.joinToString(", ") { if (it.qty > 1) "${it.name} x${it.qty}" else it.name })
        if (notes.isNotBlank()) append("\nNotes: ").append(notes.take(300))
    }

    // ---- saving ----
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name); put("race", race); put("cls", cls); put("level", level)
        put("hpMax", hpMax); put("hp", hp); put("tempHp", tempHp); put("ac", ac); put("speed", speed)
        put("abilities", JSONArray(abilities))
        put("skills", JSONArray(skills.map { JSONObject().put("n", it.name).put("m", it.mod) }))
        put("attacks", JSONArray(attacks.map { JSONObject().put("n", it.name).put("b", it.bonus).put("d", it.damage) }))
        put("slotsMax", JSONArray(slotsMax)); put("slotsUsed", JSONArray(slotsUsed))
        put("spells", JSONArray(spells.map { JSONObject().put("n", it.name).put("l", it.level) }))
        put("inventory", JSONArray(inventory.map { JSONObject().put("n", it.name).put("q", it.qty) }))
        put("gold", gold); put("conditions", JSONArray(conditions)); put("notes", notes)
        put("saveProfs", JSONArray(saveProfs))
        put("xp", xp)
        put("deathSaveSuccesses", deathSaveSuccesses)
        put("deathSaveFailures", deathSaveFailures)
        put("hitDiceMax", hitDiceMax)
        put("hitDiceUsed", hitDiceUsed)
        val fuObj = JSONObject()
        for ((k, v) in featureUses) {
            fuObj.put(k, v)
        }
        put("featureUses", fuObj)
        put("isRaging", isRaging)
        put("rageRoundsLeft", rageRoundsLeft)
        put("background", background)
        put("feats", JSONArray(feats))
        put("faction", faction)
        put("faith", faith)
        if (subclass.isNotBlank()) put("subclass", subclass)
        if (expertiseSkills.isNotEmpty()) put("expertiseSkills", JSONArray(expertiseSkills))
        if (concentrationSpell.isNotBlank()) put("concentrationSpell", concentrationSpell)
        if (activeInspirationDie > 0) put("activeInspirationDie", activeInspirationDie)
        if (smiteReadiedSlotLevel > 0) put("smiteReadiedSlotLevel", smiteReadiedSlotLevel)
        if (recklessActive) put("recklessActive", recklessActive)
    }

    companion object {
        fun fromJson(jsonStr: String): CharacterSheet =
            runCatching { fromJson(JSONObject(jsonStr)) }.getOrDefault(CharacterSheet())

        fun fromJson(o: JSONObject): CharacterSheet {
            val lvl = o.optInt("level", 1)
            val fuMap = mutableMapOf<String, Int>()
            o.optJSONObject("featureUses")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    fuMap[k] = obj.optInt(k, 0)
                }
            }
            return CharacterSheet(
                name = o.optString("name", "Adventurer"), race = o.optString("race"), cls = o.optString("cls"),
                level = lvl, hpMax = o.optInt("hpMax", 10), hp = o.optInt("hp", 10),
                tempHp = o.optInt("tempHp", 0), ac = o.optInt("ac", 10), speed = o.optInt("speed", 30),
                abilities = o.optJSONArray("abilities").ints(6, 10),
                skills = o.optJSONArray("skills").objs().map { SkillEntry(it.optString("n"), it.optInt("m")) },
                attacks = o.optJSONArray("attacks").objs().map { Attack(it.optString("n"), it.optInt("b"), it.optString("d")) },
                slotsMax = o.optJSONArray("slotsMax").ints(9, 0),
                slotsUsed = o.optJSONArray("slotsUsed").ints(9, 0),
                spells = o.optJSONArray("spells").objs().map { SpellEntry(it.optString("n"), it.optInt("l")) },
                inventory = o.optJSONArray("inventory").objs().map { ItemEntry(it.optString("n"), it.optInt("q", 1)) },
                gold = o.optInt("gold"), conditions = o.optJSONArray("conditions").strings(), notes = o.optString("notes"),
                saveProfs = o.optJSONArray("saveProfs").strings(),
                xp = o.optInt("xp", 0),
                deathSaveSuccesses = o.optInt("deathSaveSuccesses", 0),
                deathSaveFailures = o.optInt("deathSaveFailures", 0),
                hitDiceMax = o.optInt("hitDiceMax", lvl),
                hitDiceUsed = o.optInt("hitDiceUsed", 0),
                featureUses = fuMap,
                isRaging = o.optBoolean("isRaging", false),
                rageRoundsLeft = o.optInt("rageRoundsLeft", 0),
                background = o.optString("background"),
                feats = o.optJSONArray("feats").strings(),
                faction = o.optString("faction"),
                faith = o.optString("faith"),
                subclass = o.optString("subclass"),
                expertiseSkills = o.optJSONArray("expertiseSkills").strings(),
                concentrationSpell = o.optString("concentrationSpell"),
                activeInspirationDie = o.optInt("activeInspirationDie", 0),
                smiteReadiedSlotLevel = o.optInt("smiteReadiedSlotLevel", 0),
                recklessActive = o.optBoolean("recklessActive", false)
            )
        }

        private val ITEM_PAREN_REGEX = Regex("^(.+?)\\s*\\((?:x)?(\\d+)\\)$")
        private val ITEM_PREFIX_REGEX = Regex("^(\\d+)\\s*x?\\s+(.+)$")
        private val NUM_REGEX = Regex("-?\\d+")
        private val SKILL_PAIR_REGEX = Regex("([A-Za-z][A-Za-z ]*?)\\s*([+-]\\d+)")
        private val ATTACK_PARSE_REGEX = Regex("^(.+?)\\s*([+-]\\d+)\\s*\\((.*)\\)\\s*$")
        private val SPELL_PAREN_REGEX = Regex("^(.+?)\\s*\\((\\d)\\)")

        fun parseItem(text: String): ItemEntry? {
            val t = text.trim().trim('.', ' ')
            if (t.isEmpty() || t.equals("none", ignoreCase = true)) return null
            ITEM_PAREN_REGEX.find(t)?.let {
                return ItemEntry(it.groupValues[1].trim(), it.groupValues[2].toInt().coerceIn(1, 999))
            }
            ITEM_PREFIX_REGEX.find(t)?.let {
                return ItemEntry(it.groupValues[2].trim(), it.groupValues[1].toInt().coerceIn(1, 999))
            }
            return ItemEntry(t.take(40), 1)
        }

        fun calculateMaxHpForLevel(className: String, level: Int, conMod: Int, feats: List<String> = emptyList()): Int {
            val lvl = level.coerceIn(1, 20)
            val hitDie = DndRules.classHitDieInfo(className)
            val level1Hp = (hitDie.dieSides + conMod).coerceAtLeast(1)
            val subsequentHp = if (lvl > 1) (lvl - 1) * (hitDie.avgRoll + conMod).coerceAtLeast(1) else 0
            val toughBonus = if (feats.any { it.contains("Tough", ignoreCase = true) }) 2 * lvl else 0
            return (level1Hp + subsequentHp + toughBonus).coerceAtLeast(lvl)
        }

        /** f has lowercase keys: race, class, level, hp, ac, speed, abilities, skills, attacks, spells, spell slots, inventory/equipment, gold, background, feats... */
        fun fromFields(name: String, f: Map<String, String>): CharacterSheet {
            fun num(key: String, def: Int): Int = NUM_REGEX.find(f[key].orEmpty())?.value?.toIntOrNull() ?: def
            fun parts(s: String?): List<String> =
                s.orEmpty().split(';', ',', '\n').map { it.trim() }.filter { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }

            val clsName = f["class"].orEmpty()
            val raceName = f["race"].orEmpty()
            val bgTitle = (f["background title"] ?: f["background_title"] ?: f["origin"]).orEmpty().ifBlank {
                val rawBg = f["background"].orEmpty().trim()
                if (rawBg.split(Regex("\\s+")).size <= 4 && !rawBg.endsWith(".")) rawBg else ""
            }
            val parsedFeats = parts(f["feats"])

            val hasExplicitAbilities = f["abilities"]?.isNotBlank() == true
            val abilities = if (hasExplicitAbilities) {
                ABILITY_NAMES.map { a ->
                    Regex("$a\\s*[:=]?\\s*(\\d+)", RegexOption.IGNORE_CASE).find(f["abilities"].orEmpty())
                        ?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 30) ?: 10
                }
            } else if (clsName.isNotBlank()) {
                DndData.recommendedAbilitiesForClassAndRace(clsName, raceName)
            } else {
                List(6) { 10 }
            }

            val lvl = num("level", 1).coerceIn(1, 20)
            val prof = 2 + (lvl - 1) / 4
            val strMod = Math.floorDiv(abilities[0] - 10, 2)
            val dexMod = Math.floorDiv(abilities[1] - 10, 2)
            val conMod = Math.floorDiv(abilities[2] - 10, 2)

            val explicitSkills = SKILL_PAIR_REGEX.findAll(f["skills"].orEmpty())
                .map { SkillEntry(it.groupValues[1].trim(), it.groupValues[2].toInt()) }.toList()
            val plainSkillNames = if (explicitSkills.isEmpty() && !f["skills"].isNullOrBlank()) {
                parts(f["skills"]).mapNotNull { raw ->
                    RollEngine.SKILL_ABILITY.keys.firstOrNull { it.equals(raw, ignoreCase = true) }
                }.distinct()
            } else emptyList()
            val skills = when {
                explicitSkills.isNotEmpty() -> explicitSkills
                plainSkillNames.isNotEmpty() -> plainSkillNames.map { skName ->
                    val abIdx = RollEngine.SKILL_ABILITY[skName] ?: 0
                    val abMod = Math.floorDiv(abilities[abIdx] - 10, 2)
                    SkillEntry(skName, abMod + prof)
                }
                clsName.isNotBlank() -> DndData.defaultSkillsForClassAndBackground(clsName, bgTitle).map { skName ->
                    val abIdx = RollEngine.SKILL_ABILITY[skName] ?: 0
                    val abMod = Math.floorDiv(abilities[abIdx] - 10, 2)
                    SkillEntry(skName, abMod + prof)
                }
                else -> emptyList()
            }

            fun buildWeaponAttack(displayName: String, baseWeaponName: String = displayName): Attack {
                val wInfo = DndRules.findWeaponInfo(baseWeaponName) ?: DndRules.findWeaponInfo(displayName)
                return if (wInfo != null) {
                    val abMod = when {
                        wInfo.isRanged -> dexMod
                        wInfo.isFinesse -> maxOf(strMod, dexMod)
                        else -> strMod
                    }
                    val dmgParts = wInfo.damageDice.split(" ", limit = 2)
                    val dicePart = dmgParts[0]
                    val typePart = dmgParts.getOrElse(1) { "slashing" }
                    val modStr = when {
                        abMod > 0 -> "+$abMod"
                        abMod < 0 -> "$abMod"
                        else -> ""
                    }
                    Attack(displayName, abMod + prof, "$dicePart$modStr $typePart".trim())
                } else {
                    Attack(displayName, strMod + prof, "1d6${if (strMod > 0) "+$strMod" else if (strMod < 0) "$strMod" else ""} bludgeoning")
                }
            }

            val parsedAttacks = f["attacks"].orEmpty().split(';', '\n').map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                .map { s ->
                    val m = ATTACK_PARSE_REGEX.find(s)
                    if (m != null) {
                        Attack(m.groupValues[1].trim(), m.groupValues[2].toInt(), m.groupValues[3].trim())
                    } else {
                        buildWeaponAttack(s.take(40).trim())
                    }
                }
            val attacks = if (parsedAttacks.isNotEmpty()) {
                parsedAttacks
            } else if (clsName.isNotBlank()) {
                val activeSkin = CampaignAliasResolver.getActiveSkin()
                DndData.defaultBaseWeaponsForClass(clsName).map { baseW ->
                    val disp = activeSkin?.weaponNames?.get(baseW)?.takeIf { it.isNotBlank() } ?: baseW
                    buildWeaponAttack(disp, baseW)
                }
            } else emptyList()
            val spells = parts(f["spells"]).map { s ->
                val m = SPELL_PAREN_REGEX.find(s)
                if (m != null) {
                    SpellEntry(m.groupValues[1].trim(), m.groupValues[2].toInt())
                } else {
                    val spName = s.take(40).trim()
                    val spRule = DndRules.findSpellRule(spName)
                    SpellEntry(spName, spRule?.level ?: 1)
                }
            }
            val defaultSlots = DndRules.casterSpellSlots(clsName, lvl)
            val slots = defaultSlots.toMutableList()
            val specifiedSlots = num("spell slots", -1)
            if (specifiedSlots > 0 && slots[0] == 0) {
                slots[0] = specifiedSlots.coerceIn(0, 9)
            }

            val computedLevelHp = calculateMaxHpForLevel(clsName, lvl, conMod, parsedFeats)
            val rawHp = num("hp", -1)
            val hpMax = when {
                rawHp <= 0 -> if (clsName.isNotBlank()) computedLevelHp else 10
                lvl > 1 && rawHp < computedLevelHp -> computedLevelHp
                else -> rawHp.coerceAtLeast(1)
            }

            val baseSpeed = num("speed", DndData.findRace(raceName)?.speed ?: 30)
            val featSpeedBonus = if (parsedFeats.any { it.contains("Mobile", ignoreCase = true) }) 10 else 0
            val finalSpeed = baseSpeed + featSpeedBonus

            val rawSaves = f["saves"].orEmpty()
            val parsedSaves = ABILITY_NAMES.filter { abbrev ->
                val regex = Regex("\\b${abbrev}\\b", RegexOption.IGNORE_CASE)
                regex.containsMatchIn(rawSaves)
            }
            val saveProfs = if (parsedSaves.isNotEmpty()) parsedSaves else classDefaultSaves(clsName)
            val startingXp = DndRules.XP_THRESHOLDS.getOrElse(lvl - 1) { 0 }

            fun cleanAffiliation(raw: String?): String {
                val t = raw.orEmpty().trim()
                val lower = t.lowercase()
                if (lower.isEmpty() || lower == "n/a" || lower == "no" ||
                    lower.startsWith("none") || lower.contains("unaffiliated")
                ) {
                    return ""
                }
                return t
            }
            val rawFaction = cleanAffiliation(f["faction"] ?: f["affiliation"])
            val rawFaith = cleanAffiliation(f["faith"] ?: f["religion"])

            val defaultAc = if (clsName.isNotBlank()) {
                val clsProf = DndData.findClass(clsName)
                val baseCls = clsProf?.name.orEmpty()
                when {
                    clsProf != null && "heavy" in clsProf.armorProfs -> 16
                    clsProf != null && "medium" in clsProf.armorProfs -> 14 + dexMod.coerceAtMost(2)
                    clsProf != null && "light" in clsProf.armorProfs -> 12 + dexMod
                    baseCls == "Barbarian" -> 10 + dexMod + conMod
                    baseCls == "Monk" -> 10 + dexMod + Math.floorDiv(abilities[4] - 10, 2)
                    else -> 10 + dexMod
                }.coerceAtLeast(10)
            } else 10
            val finalAc = if (f["ac"].isNullOrBlank()) defaultAc else num("ac", defaultAc)

            val baseInventory = parts(f["inventory"] ?: f["equipment"]).mapNotNull { parseItem(it) }.toMutableList()
            for (atk in attacks) {
                if (atk.name.equals("Unarmed Strike", ignoreCase = true)) continue
                if (baseInventory.none { it.name.equals(atk.name, ignoreCase = true) }) {
                    baseInventory.add(ItemEntry(atk.name, 1))
                }
            }

            return CharacterSheet(
                name = name.ifBlank { "Adventurer" },
                race = raceName, cls = clsName,
                level = lvl,
                hpMax = hpMax, hp = hpMax, ac = finalAc, speed = finalSpeed,
                abilities = abilities, skills = skills, attacks = attacks,
                slotsMax = slots, spells = spells,
                inventory = baseInventory,
                gold = run {
                    val rawCur = f["currency"] ?: f["gold"] ?: f.entries.firstOrNull { it.key.startsWith("currency") }?.value
                    if (rawCur != null) (NUM_REGEX.find(rawCur)?.value?.toIntOrNull() ?: 0).coerceAtLeast(0)
                    else (if (lvl > 1) lvl * 15 else 0)
                },
                notes = listOf(f["background"], f["personality"], f["goal"], f["notes"]).filter { !it.isNullOrBlank() }.distinct().joinToString(" "),
                saveProfs = saveProfs,
                xp = startingXp,
                hitDiceMax = lvl,
                hitDiceUsed = 0,
                background = bgTitle,
                feats = parsedFeats,
                faction = rawFaction,
                faith = rawFaith
            )
        }

        fun classDefaultSaves(className: String): List<String> {
            val c = CampaignAliasResolver.resolveClass(className).lowercase()
            return when {
                c.contains("barbarian") -> listOf("STR", "CON")
                c.contains("bard") -> listOf("DEX", "CHA")
                c.contains("cleric") -> listOf("WIS", "CHA")
                c.contains("druid") -> listOf("INT", "WIS")
                c.contains("fighter") -> listOf("STR", "CON")
                c.contains("monk") -> listOf("STR", "DEX")
                c.contains("paladin") -> listOf("WIS", "CHA")
                c.contains("ranger") -> listOf("STR", "DEX")
                c.contains("rogue") -> listOf("DEX", "INT")
                c.contains("sorcerer") -> listOf("CON", "CHA")
                c.contains("warlock") -> listOf("WIS", "CHA")
                c.contains("wizard") -> listOf("INT", "WIS")
                else -> emptyList()
            }
        }

        fun fromNote(title: String, content: String): CharacterSheet =
            fromFields(title, NoteFormat.parseContent(content).mapKeys { it.key.lowercase() })
    }
}
