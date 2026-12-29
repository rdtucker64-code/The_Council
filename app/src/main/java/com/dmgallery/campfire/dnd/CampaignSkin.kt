package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

data class CampaignKnobs(
    val scale: String = "local area",      // "one site", "local area", "region"
    val shape: String = "graph",           // "chain", "hub", "graph"
    val drive: String = "threat clock",    // "hidden answer", "threat clock", "job board", "faction war"
    val clockUnit: String = "days",        // "turns", "days", "per-job deadlines", "none"
    val tone: String = "serious",          // "serious", "light", "absurd"
    val naming: String = "real-world"      // "real-world", "themed", "epithet"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("scale", scale)
        put("shape", shape)
        put("drive", drive)
        put("clockUnit", clockUnit)
        put("tone", tone)
        put("naming", naming)
    }

    fun toneLine(): String = when (tone.lowercase().trim()) {
        "light" -> "Warm, quick and a little playful. Danger is real but never grim."
        "absurd" -> "Playfully ridiculous. Take the stakes seriously while the world is silly."
        else -> "Grounded and tense. Danger is real."
    }

    companion object {
        val VALID_SCALES = setOf("one site", "local area", "region")
        val VALID_SHAPES = setOf("chain", "hub", "graph")
        val VALID_DRIVES = setOf("hidden answer", "threat clock", "job board", "faction war")
        val VALID_CLOCK_UNITS = setOf("turns", "days", "per-job deadlines", "none")
        val VALID_TONES = setOf("serious", "light", "absurd")
        val VALID_NAMING = setOf("real-world", "themed", "epithet")

        fun fromJson(o: JSONObject?): CampaignKnobs {
            if (o == null) return CampaignKnobs()
            return CampaignKnobs(
                scale = o.optString("scale", "local area").ifBlank { "local area" },
                shape = o.optString("shape", "graph").ifBlank { "graph" },
                drive = o.optString("drive", "threat clock").ifBlank { "threat clock" },
                clockUnit = o.optString("clockUnit", "days").ifBlank { "days" },
                tone = o.optString("tone", "serious").ifBlank { "serious" },
                naming = o.optString("naming", "real-world").ifBlank { "real-world" }
            )
        }

        fun parseTolerant(
            briefFields: Map<String, String>,
            idea: String = "",
            genres: List<String> = emptyList(),
            length: String = "Short arc",
            archetype: String = "",
            isMystery: Boolean = false,
            isOpenWorld: Boolean = false,
            isEscapeOrSiege: Boolean = false,
            isDungeon: Boolean = false
        ): CampaignKnobs {
            val lf = briefFields.mapKeys { it.key.lowercase().trim() }
            val combined = listOf(
                idea,
                genres.joinToString(" "),
                lf["premise"].orEmpty(),
                lf["setting"].orEmpty(),
                lf["conflict"].orEmpty(),
                lf["genre"].orEmpty(),
                lf["tone"].orEmpty(),
                archetype
            ).joinToString(" ").lowercase()

            val mysteryFlag = isMystery || archetype.equals("mystery", ignoreCase = true) ||
                lf["structure"].orEmpty().contains("mystery", ignoreCase = true) ||
                genres.any { it.contains("mystery", ignoreCase = true) } ||
                Regex("\\b(murder\\w*|mystery|whodunit|detective|alibi|suspect\\w*|crime scene|investigat\\w*)\\b").containsMatchIn(combined)

            val escapeSiegeFlag = isEscapeOrSiege || (!mysteryFlag && (
                archetype.equals("escape_siege", ignoreCase = true) ||
                lf["structure"].orEmpty().contains("escape", ignoreCase = true) ||
                lf["structure"].orEmpty().contains("siege", ignoreCase = true) ||
                Regex("\\b(zombie\\w*|horde\\w*|siege|tower escape|tower defense|skyscraper|helicopter|evacuat\\w*|outbreak|infected)\\b").containsMatchIn(combined)
            ))

            val isJobBoard = !mysteryFlag && !escapeSiegeFlag && (
                Regex("\\b(job board|courier|deliver\\w*|bounty|bounties|contract\\w*|freelance\\w*|odd jobs|cargo|dispatch)\\b").containsMatchIn(combined)
            )

            val isFactionWar = !mysteryFlag && !escapeSiegeFlag && !isJobBoard && (
                Regex("\\b(faction war|toy[- ]?soldier\\w*|army|armies|battlefield|frontline|regiment|platoon|battalion|war across|turf war|conquest)\\b").containsMatchIn(combined)
            )

            // 1. Drive
            val rawDrive = lf["drive"].orEmpty().lowercase().trim()
            val drive = when {
                rawDrive.contains("hidden answer") -> "hidden answer"
                rawDrive.contains("threat clock") -> "threat clock"
                rawDrive.contains("job board") -> "job board"
                rawDrive.contains("faction war") -> "faction war"
                mysteryFlag || isOpenWorld -> "hidden answer"
                escapeSiegeFlag -> "threat clock"
                isJobBoard -> "job board"
                isFactionWar -> "faction war"
                else -> "threat clock"
            }

            // 2. Scale
            val rawScale = lf["scale"].orEmpty().lowercase().trim()
            val scale = when {
                rawScale.contains("one site") || rawScale.contains("single building") -> "one site"
                rawScale.contains("local area") -> "local area"
                rawScale.contains("region") -> "region"
                escapeSiegeFlag || isDungeon || archetype.equals("dungeon", ignoreCase = true) ||
                    Regex("\\b(skyscraper|tower|bunker|dungeon|manor|mansion|vault|facility)\\b").containsMatchIn(combined) -> "one site"
                isJobBoard || isOpenWorld || length.startsWith("Long", ignoreCase = true) ||
                    Regex("\\b(planet\\w*|sector|galaxy|space|starship|kingdom\\w*|island\\w*|archipelago|frontier|open[- ]?world|sandbox)\\b").containsMatchIn(combined) -> "region"
                else -> "local area"
            }

            // 3. Shape
            val rawShape = lf["shape"].orEmpty().lowercase().trim()
            val shape = when {
                rawShape.contains("chain") -> "chain"
                rawShape.contains("hub") -> "hub"
                rawShape.contains("graph") -> "graph"
                escapeSiegeFlag || Regex("\\b(floors|tower|skyscraper|train|gauntlet)\\b").containsMatchIn(combined) -> "chain"
                drive == "job board" || Regex("\\b(hub|courier|station|guildhall)\\b").containsMatchIn(combined) -> "hub"
                else -> "graph"
            }

            // 4. Clock unit
            val rawClock = (lf["clock unit"] ?: lf["clockunit"] ?: lf["clock_unit"]).orEmpty().lowercase().trim()
            val clockUnit = when {
                rawClock.contains("per-job") || rawClock.contains("deadline") -> "per-job deadlines"
                rawClock.contains("turn") -> "turns"
                rawClock.contains("day") -> "days"
                rawClock.contains("none") -> "none"
                escapeSiegeFlag || (drive == "threat clock" && scale == "one site") -> "turns"
                drive == "job board" -> "per-job deadlines"
                drive == "threat clock" || drive == "faction war" || isOpenWorld -> "days"
                else -> "none"
            }

            // 5. Tone
            val rawTone = lf["tone"].orEmpty().lowercase().trim()
            val tone = when {
                rawTone.contains("absurd") || rawTone.contains("ridiculous") || rawTone.contains("silly") -> "absurd"
                rawTone.contains("light") || rawTone.contains("playful") || rawTone.contains("warm") -> "light"
                rawTone.contains("serious") || rawTone.contains("grounded") || rawTone.contains("grim") -> "serious"
                Regex("\\b(toy\\w*|plastic|plush|teddy|silly|absurd|ridiculous|cartoon|living room)\\b").containsMatchIn(combined) -> "absurd"
                Regex("\\b(courier|cozy|lighthearted|playful|whimsical|breezy)\\b").containsMatchIn(combined) -> "light"
                else -> "serious"
            }

            // 6. Naming (real-world / themed / epithet)
            val rawNaming = lf["naming"].orEmpty().lowercase().trim()
            val naming = when {
                rawNaming.contains("epithet") || rawNaming.contains("nickname") -> "epithet"
                rawNaming.contains("themed") -> "themed"
                rawNaming.contains("real-world") || rawNaming.contains("real world") -> "real-world"
                Regex("\\b(pirate\\w*|buccaneer\\w*|corsair\\w*|privateer\\w*|freebooter\\w*|swashbuckl\\w*|black\\s+flag|sea\\s+dog\\w*|outlaw\\w*|bandit\\w*|gang\\w*|syndicate\\w*|smuggler\\w*|gunslinger\\w*|wrestl\\w*)\\b").containsMatchIn(combined) -> "epithet"
                Regex("\\b(toy\\w*|plastic|plush|action figure\\w*|robot\\w*|android\\w*|machine\\w*|animal\\w*|critter\\w*|insect\\w*|bug\\w*|cyberpunk|sci[- ]?fi|space\\s+opera|starship|alien\\w*|steampunk|clockwork|eldritch|mythic|fae|fey|high\\s+fantasy|dark\\s+fantasy|magical|sorcer\\w*|post[- ]?apocalyptic|wasteland)\\b").containsMatchIn(combined) -> "themed"
                else -> "real-world"
            }

            return CampaignKnobs(
                scale = scale,
                shape = shape,
                drive = drive,
                clockUnit = clockUnit,
                tone = tone,
                naming = naming
            )
        }
    }
}

data class SkillDef(
    val name: String,
    val ability: String
)

data class ResourceDef(
    val name: String,
    val level: Int = 1,
    val max: Int = 0,
    val used: Int = 0
)

data class CampaignSystem(
    val name: String = "D&D 5e",
    val abilities: List<String> = listOf("STR", "DEX", "CON", "INT", "WIS", "CHA"),
    val skills: List<SkillDef> = DEFAULT_5E_SKILLS,
    val damageTypes: List<String> = DEFAULT_5E_DAMAGE_TYPES,
    val resources: List<ResourceDef> = emptyList(),
    val weaponProperties: List<String> = listOf("finesse", "light", "heavy", "ranged", "thrown", "reach", "versatile", "two-handed")
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("abilities", JSONArray(abilities))
        put("skills", JSONArray(skills.map { JSONObject().put("name", it.name).put("ability", it.ability) }))
        put("damageTypes", JSONArray(damageTypes))
        put("resources", JSONArray(resources.map { JSONObject().put("name", it.name).put("level", it.level).put("max", it.max).put("used", it.used) }))
        put("weaponProperties", JSONArray(weaponProperties))
    }

    companion object {
        val DEFAULT_5E_SKILLS = listOf(
            SkillDef("Athletics", "STR"), SkillDef("Acrobatics", "DEX"), SkillDef("Sleight of Hand", "DEX"),
            SkillDef("Stealth", "DEX"), SkillDef("Arcana", "INT"), SkillDef("History", "INT"),
            SkillDef("Investigation", "INT"), SkillDef("Nature", "INT"), SkillDef("Religion", "INT"),
            SkillDef("Animal Handling", "WIS"), SkillDef("Insight", "WIS"), SkillDef("Medicine", "WIS"),
            SkillDef("Perception", "WIS"), SkillDef("Survival", "WIS"), SkillDef("Deception", "CHA"),
            SkillDef("Intimidation", "CHA"), SkillDef("Performance", "CHA"), SkillDef("Persuasion", "CHA")
        )

        val DEFAULT_5E_DAMAGE_TYPES = listOf(
            "bludgeoning", "piercing", "slashing", "fire", "cold", "lightning", "thunder",
            "acid", "poison", "necrotic", "radiant", "force", "psychic"
        )

        fun preset5e(): CampaignSystem = CampaignSystem()

        fun fromJson(o: JSONObject?): CampaignSystem {
            if (o == null) return preset5e()
            val name = o.optString("name", "D&D 5e")
            val abArr = o.optJSONArray("abilities")
            val abList = if (abArr != null && abArr.length() > 0) {
                (0 until abArr.length()).map { abArr.optString(it) }
            } else listOf("STR", "DEX", "CON", "INT", "WIS", "CHA")

            val skArr = o.optJSONArray("skills")
            val skList = if (skArr != null && skArr.length() > 0) {
                (0 until skArr.length()).mapNotNull { i ->
                    val obj = skArr.optJSONObject(i)
                    if (obj != null) SkillDef(obj.optString("name"), obj.optString("ability")) else null
                }
            } else DEFAULT_5E_SKILLS

            val dtArr = o.optJSONArray("damageTypes")
            val dtList = if (dtArr != null && dtArr.length() > 0) {
                (0 until dtArr.length()).map { dtArr.optString(it) }
            } else DEFAULT_5E_DAMAGE_TYPES

            val resArr = o.optJSONArray("resources")
            val resList = if (resArr != null) {
                (0 until resArr.length()).mapNotNull { i ->
                    val obj = resArr.optJSONObject(i)
                    if (obj != null) ResourceDef(obj.optString("name"), obj.optInt("level", 1), obj.optInt("max", 0), obj.optInt("used", 0)) else null
                }
            } else emptyList()

            val wpArr = o.optJSONArray("weaponProperties")
            val wpList = if (wpArr != null) {
                (0 until wpArr.length()).map { wpArr.optString(it) }
            } else listOf("finesse", "light", "heavy", "ranged", "thrown", "reach", "versatile", "two-handed")

            return CampaignSystem(name, abList, skList, dtList, resList, wpList)
        }
    }
}

data class CampaignSkin(
    val species: List<String> = listOf("Human", "Elf", "Dwarf", "Halfling"),
    val classNames: Map<String, String> = DndRules.BASE_CLASSES.associateWith { it },
    val weaponNames: Map<String, String> = DndRules.BASE_WEAPONS.associateWith { it },
    val spellNames: Map<String, String> = DndRules.BASE_SPELLS.associateWith { it },
    val armorNames: Map<String, String> = DndRules.BASE_ARMORS.associateWith { it },
    val enemyNames: Map<String, List<String>> = EnemyTemplates.DEFAULT_ROLE_NAMES,
    val currencySingular: String = "gold coin",
    val currencyPlural: String = "gold coins",
    val system: CampaignSystem = CampaignSystem.preset5e(),
    val raceNames: Map<String, String> = buildDefaultRaceNames(species),
    val backgroundNames: Map<String, String> = DndRules.BASE_BACKGROUNDS.associateWith { it },
    val nameTradition: String = "",
    val epithetPolicy: String = "",
    val shopTypes: List<String> = emptyList()
) {
    fun nameStyleSummary(): String {
        val parts = listOfNotNull(
            nameTradition.trim().takeIf { it.isNotBlank() }?.let { "Tradition: $it" },
            epithetPolicy.trim().takeIf { it.isNotBlank() }?.let { "Epithets: $it" }
        )
        return parts.joinToString(". ")
    }

    fun effectiveShopTypes(settlementType: String = "", region: String = ""): List<String> {
        val explicit = shopTypes.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (explicit.size >= 2) return explicit.take(3)
        val hint = listOf(
            nameTradition,
            epithetPolicy,
            settlementType,
            region,
            currencySingular,
            currencyPlural,
            classNames.values.joinToString(" "),
            weaponNames.values.joinToString(" ")
        ).joinToString(" ")
        return deriveShopTypesFromContext(hint, currencySingular, currencyPlural)
    }

    /** Compact multi-line setting skin block injected into builder rounds via ctx() and generators. */
    fun toCompactSkinBlock(): String = buildString {
        appendLine("SETTING SKIN (use these setting terms and naming conventions everywhere):")
        appendLine("- Currency: $currencySingular / $currencyPlural")
        appendLine("- Playable kinds: ${species.take(6).joinToString(", ")}")
        val distinctClasses = classNames.values.distinct().take(8).joinToString(", ")
        if (distinctClasses.isNotBlank()) appendLine("- Archetypes/Classes: $distinctClasses")
        val distinctWeapons = weaponNames.values.distinct().take(8).joinToString(", ")
        if (distinctWeapons.isNotBlank()) appendLine("- Weapons: $distinctWeapons")
        val enemies = allEnemyDisplayNames().take(8).joinToString(", ")
        if (enemies.isNotBlank()) appendLine("- Enemies: $enemies")
        val styleLine = nameStyleSummary()
        if (styleLine.isNotBlank()) appendLine("- Name style: $styleLine")
        val shops = effectiveShopTypes()
        if (shops.isNotEmpty()) append("- Typical local shops: ${shops.joinToString("; ")}")
    }.trimEnd()

    /** Single-line setting digest for tight token budgets (NPC conversations, episode slot-filler). */
    fun toCompactSkinLine(): String {
        val enemies = allEnemyDisplayNames().take(5).joinToString(", ")
        val stylePart = nameStyleSummary().takeIf { it.isNotBlank() }?.let { " Naming: $it." }.orEmpty()
        return "Currency: $currencySingular/$currencyPlural. Enemies: $enemies.$stylePart"
    }
    fun allEnemyDisplayNames(): List<String> =
        enemyNames.values.flatten().map { it.trim() }.filter { it.isNotBlank() }.distinct()

    fun allEnemyNamesFlat(): List<String> = allEnemyDisplayNames()

    /** Compact HUD currency formatting, e.g. "$45" for dollars, "45g" for gold, or "45 buttons". */
    fun formatCurrencyCompact(amount: Int): String {
        val sing = currencySingular.trim().lowercase()
        return when {
            sing.contains("dollar") || sing == "usd" || sing == "$" -> "$$amount"
            sing.contains("gold") || sing == "gp" || sing == "g" -> "${amount}g"
            sing.contains("credit") -> "${amount}cr"
            else -> "$amount ${if (amount == 1) currencySingular else currencyPlural}"
        }
    }

    /** Long currency formatting for sheet / loot displays. */
    fun formatCurrencyLong(amount: Int): String {
        val sing = currencySingular.trim().lowercase()
        return if (sing.contains("dollar") || sing == "usd" || sing == "$") {
            "$$amount"
        } else {
            "$amount ${if (amount == 1) currencySingular else currencyPlural}"
        }
    }

    /** Formats a reskinned class with its base 5e class in parentheses, e.g. "Gunslinger (Ranger)". */
    fun classDisplayWithBase(baseClass: String): String {
        val disp = classNames[baseClass]?.trim().orEmpty().ifBlank { baseClass }
        return "$disp ($baseClass)"
    }

    /** Formats a reskinned species/race with its base 5e race in parentheses, e.g. "Voidborn (Elf)". */
    fun raceDisplayWithBase(baseRace: String): String {
        val disp = raceNames[baseRace]?.trim().orEmpty().ifBlank { baseRace }
        return "$disp ($baseRace)"
    }

    /** Formats a reskinned background with its base 5e background in parentheses, e.g. "Bounty Hunter (Outlander)". */
    fun backgroundDisplayWithBase(baseBg: String): String {
        val disp = backgroundNames[baseBg]?.trim().orEmpty().ifBlank { baseBg }
        return "$disp ($baseBg)"
    }

    /** Returns triples of (baseClass, skinClass, "SkinClass (BaseClass)"). */
    fun classOptionsWithBase(): List<Triple<String, String, String>> =
        DndRules.BASE_CLASSES.map { base ->
            val disp = classNames[base]?.trim().orEmpty().ifBlank { base }
            Triple(base, disp, "$disp ($base)")
        }

    /** Returns triples of (baseRace, skinSpecies, "SkinSpecies (BaseRace)"). */
    fun raceOptionsWithBase(): List<Triple<String, String, String>> {
        val baseList = DndRules.BASE_RACES
        val spList = species.ifEmpty { listOf("Human", "Elf", "Dwarf", "Halfling") }
        return spList.mapIndexed { idx, sp ->
            val base = raceNames.entries.firstOrNull { it.value.equals(sp, ignoreCase = true) }?.key
                ?: baseList.getOrElse(idx) { "Human" }
            Triple(base, sp, "$sp ($base)")
        }
    }

    /** Returns triples of (baseBackground, skinBackground, "SkinBackground (BaseBackground)"). */
    fun backgroundOptionsWithBase(): List<Triple<String, String, String>> =
        DndRules.BASE_BACKGROUNDS.map { base ->
            val disp = backgroundNames[base]?.trim().orEmpty().ifBlank { base }
            Triple(base, disp, "$disp ($base)")
        }

    fun buildAliasMap(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        classNames.forEach { (base, disp) -> m[disp] = base }
        raceNames.forEach { (base, disp) -> m[disp] = base }
        backgroundNames.forEach { (base, disp) -> m[disp] = base }
        weaponNames.forEach { (base, disp) -> m[disp] = base }
        spellNames.forEach { (base, disp) -> m[disp] = base }
        armorNames.forEach { (base, disp) -> m[disp] = base }
        enemyNames.forEach { (role, list) -> list.forEach { disp -> m[disp] = role } }
        return m
    }

    fun defaultMinionName(): String =
        enemyNames["minion"]?.firstOrNull { it.isNotBlank() }
            ?: allEnemyDisplayNames().firstOrNull()
            ?: "Guard"

    fun toLabeledLines(): String = buildString {
        appendLine("Species: ${species.joinToString("; ")}")
        appendLine("Class names: ${classNames.entries.joinToString("; ") { "${it.key}=${it.value}" }}")
        if (backgroundNames.any { !it.key.equals(it.value, ignoreCase = true) }) {
            appendLine("Background names: ${backgroundNames.entries.joinToString("; ") { "${it.key}=${it.value}" }}")
        }
        appendLine("Weapon names: ${weaponNames.entries.joinToString("; ") { "${it.key}=${it.value}" }}")
        appendLine("Spell names: ${spellNames.entries.joinToString("; ") { "${it.key}=${it.value}" }}")
        appendLine("Armor names: ${armorNames.entries.joinToString("; ") { "${it.key}=${it.value}" }}")
        appendLine("Enemy names: ${enemyNames.entries.joinToString("; ") { "${it.key}=${it.value.joinToString("; ")}" }}")
        if (nameTradition.isNotBlank()) appendLine("Name tradition: $nameTradition")
        if (epithetPolicy.isNotBlank()) appendLine("Epithet policy: $epithetPolicy")
        if (shopTypes.isNotEmpty()) appendLine("Shop types: ${shopTypes.joinToString("; ")}")
        append("Currency: $currencySingular and $currencyPlural")
    }

    fun toHeroPromptBlock(): String = buildString {
        appendLine("SKIN:")
        appendLine("Species: ${species.joinToString("; ")}")
        appendLine("Class names: ${classNames.values.distinct().joinToString("; ")}")
        appendLine("Background names: ${backgroundNames.values.distinct().joinToString("; ")}")
        appendLine("Weapon names: ${weaponNames.values.distinct().joinToString("; ")}")
        appendLine("Spell names: ${spellNames.values.distinct().joinToString("; ")}")
        appendLine("Armor names: ${armorNames.values.distinct().joinToString("; ")}")
        append("Currency: $currencySingular / $currencyPlural")
    }

    /** One-line vocabulary summary for the Scribe prompt (< 150 tokens). */
    fun toScribeVocabularyLine(): String {
        val enemies = allEnemyDisplayNames().take(12).joinToString(", ")
        return "WORLD VOCABULARY: Currency is $currencySingular/$currencyPlural. Known enemy types: $enemies."
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("species", JSONArray(species))
        put("classNames", JSONObject(classNames))
        put("raceNames", JSONObject(raceNames))
        put("backgroundNames", JSONObject(backgroundNames))
        put("weaponNames", JSONObject(weaponNames))
        put("spellNames", JSONObject(spellNames))
        put("armorNames", JSONObject(armorNames))
        val eObj = JSONObject()
        enemyNames.forEach { (role, list) -> eObj.put(role, JSONArray(list)) }
        put("enemyNames", eObj)
        put("currencySingular", currencySingular)
        put("currencyPlural", currencyPlural)
        put("system", system.toJson())
        if (nameTradition.isNotBlank()) put("nameTradition", nameTradition)
        if (epithetPolicy.isNotBlank()) put("epithetPolicy", epithetPolicy)
        if (shopTypes.isNotEmpty()) put("shopTypes", JSONArray(shopTypes))
    }

    companion object {
        private val PIRATE_OR_NAUTICAL_REGEX = Regex(
            "\\b(pirate\\w*|buccaneer\\w*|corsair\\w*|privateer\\w*|freebooter\\w*|swashbuckl\\w*|black\\s+flag|caribbean|nautical|seafar\\w*|galleon\\w*|schooner\\w*|tortuga|nassau|archipelago|high\\s+seas|smuggler\\w*|sea\\s+dog\\w*)\\b",
            RegexOption.IGNORE_CASE
        )
        private val OUTLAW_OR_WESTERN_REGEX = Regex(
            "\\b(western|cowboy|frontier|gunslinger\\w*|outlaw\\w*|bandit\\w*|gang\\w*|syndicate|mafia|mobster|biker\\w*|noir|crime\\s+ring)\\b",
            RegexOption.IGNORE_CASE
        )
        private val SCIFI_OR_CYBER_REGEX = Regex(
            "\\b(sci[- ]?fi|cyberpunk|space\\s+opera|starship|orbital|station|neon|chrome|android|cybernetic|galaxy|planet\\w*|wasteland|post[- ]?apocalyptic|scrap|credit\\w*)\\b",
            RegexOption.IGNORE_CASE
        )
        private val MODERN_REGEX = Regex(
            "\\b(modern|contemporary|city|urban|detective|police|office|skyscraper|subway|dollar\\w*|usd|zombie\\w*|outbreak)\\b",
            RegexOption.IGNORE_CASE
        )

        /**
         * Derives a setting-appropriate `(nameTradition, epithetPolicy)` pair from the brief/premise
         * and naming knob. Never picks random unrelated ethnic traditions.
         */
        fun deriveNameStyleFromBrief(
            briefText: String,
            namingKnob: String = "",
            genres: List<String> = emptyList()
        ): Pair<String, String> {
            val combined = "$briefText ${genres.joinToString(" ")}".trim()
            val knob = namingKnob.trim().lowercase()
            return when {
                PIRATE_OR_NAUTICAL_REGEX.containsMatchIn(combined) -> {
                    "Maritime Caribbean & Age-of-Sail nautical (English, Spanish, French, and port-town seafaring names)" to
                        "Frequent colorful pirate epithets, sea nicknames, and ranks (like Captain Peg Leg, Red-Handed Mara, Iron-Jaw Pete, or Calico Jack style) alongside salt-worn crew monikers"
                }
                OUTLAW_OR_WESTERN_REGEX.containsMatchIn(combined) -> {
                    "Frontier & underworld colloquial names fitting the setting's era" to
                        "Frequent memorable nicknames, handles, and outlaw epithets alongside gritty given names"
                }
                knob == "epithet" -> {
                    "Setting-native names shaped by the premise's culture and era" to
                        "Frequent colorful epithets, nicknames, and titles earned from deeds, quirks, or reputation"
                }
                SCIFI_OR_CYBER_REGEX.containsMatchIn(combined) -> {
                    "Cosmopolitan sci-fi / tech-frontier names and callsigns" to
                        "Occasional callsigns, street handles, or hull-tags for runners, pilots, and crew"
                }
                MODERN_REGEX.containsMatchIn(combined) -> {
                    "Grounded contemporary everyday names fitting the city and workplace" to
                        "Plain everyday names with occasional workplace nicknames"
                }
                knob == "themed" -> {
                    "Distinctive genre-themed names crafted specifically for this world's premise and species" to
                        "Use evocative setting-specific titles or descriptors where they heighten flavor"
                }
                else -> {
                    "Grounded, plainspoken names rooted in the setting's own culture and era" to
                        "Use natural trade or local nicknames only when earned by a character's role"
                }
            }
        }

        fun deriveShopTypesFromContext(
            contextText: String,
            currencySingular: String = "",
            currencyPlural: String = ""
        ): List<String> {
            val combined = "$contextText $currencySingular $currencyPlural"
            return when {
                PIRATE_OR_NAUTICAL_REGEX.containsMatchIn(combined) ->
                    listOf("Shipwright & Rigging", "Harbor Rumhouse & Tavern", "Quartermaster & Chandlery")
                SCIFI_OR_CYBER_REGEX.containsMatchIn(combined) ->
                    listOf("Gear & Salvage Depot", "Med & Stim Dispensary", "Cantina & Rations")
                OUTLAW_OR_WESTERN_REGEX.containsMatchIn(combined) ->
                    listOf("Gunsmith & Saddlery", "Sawbones & Tonic Shop", "Saloon & Provisioner")
                MODERN_REGEX.containsMatchIn(combined) ->
                    listOf("Hardware & Surplus", "Pharmacy & Clinic", "Corner Diner & Bar")
                else ->
                    listOf("Smithy & Armory", "Apothecary & Remedies", "Tavern & Outfitter")
            }
        }
        fun buildDefaultRaceNames(speciesList: List<String>): Map<String, String> {
            val res = LinkedHashMap<String, String>()
            val bases = DndRules.BASE_RACES
            for (i in bases.indices) {
                val base = bases[i]
                val sp = speciesList.getOrNull(i)?.takeIf { it.isNotBlank() } ?: base
                res[base] = sp
            }
            return res
        }

        fun defaultFantasy(): CampaignSkin = CampaignSkin()

        fun fromJson(o: JSONObject?): CampaignSkin {
            if (o == null) return CampaignSkin()
            fun readMap(key: String, defaults: List<String>): LinkedHashMap<String, String> {
                val res = LinkedHashMap<String, String>()
                val sub = o.optJSONObject(key)
                for (base in defaults) {
                    val v = sub?.optString(base, base)?.trim().orEmpty().ifBlank { base }
                    res[base] = v
                }
                return res
            }
            val spArr = o.optJSONArray("species")
            val sp = mutableListOf<String>()
            if (spArr != null) {
                for (i in 0 until spArr.length()) {
                    val v = spArr.optString(i).trim()
                    if (v.isNotBlank()) sp.add(v)
                }
            }
            val finalSp = if (sp.isNotEmpty()) sp else listOf("Human", "Elf", "Dwarf", "Halfling")
            val eObj = o.optJSONObject("enemyNames")
            val eMap = LinkedHashMap<String, List<String>>()
            for (role in EnemyTemplates.ROLES) {
                val arr = eObj?.optJSONArray(role)
                val list = mutableListOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) list.add(v)
                    }
                }
                eMap[role] = if (list.isNotEmpty()) list else EnemyTemplates.DEFAULT_ROLE_NAMES[role].orEmpty()
            }

            val sys = CampaignSystem.fromJson(o.optJSONObject("system"))
            val raceMap = if (o.has("raceNames")) readMap("raceNames", DndRules.BASE_RACES) else LinkedHashMap(buildDefaultRaceNames(finalSp))
            val bgMap = readMap("backgroundNames", DndRules.BASE_BACKGROUNDS)

            val shopTypesArr = o.optJSONArray("shopTypes")
            val shopTypesList = mutableListOf<String>()
            if (shopTypesArr != null) {
                for (i in 0 until shopTypesArr.length()) {
                    val v = shopTypesArr.optString(i).trim()
                    if (v.isNotBlank()) shopTypesList.add(v)
                }
            }

            return CampaignSkin(
                species = finalSp,
                classNames = readMap("classNames", DndRules.BASE_CLASSES),
                weaponNames = readMap("weaponNames", DndRules.BASE_WEAPONS),
                spellNames = readMap("spellNames", DndRules.BASE_SPELLS),
                armorNames = readMap("armorNames", DndRules.BASE_ARMORS),
                enemyNames = eMap,
                currencySingular = o.optString("currencySingular", "gold coin").ifBlank { "gold coin" },
                currencyPlural = o.optString("currencyPlural", "gold coins").ifBlank { "gold coins" },
                system = sys,
                raceNames = raceMap,
                backgroundNames = bgMap,
                nameTradition = o.optString("nameTradition", "").trim(),
                epithetPolicy = o.optString("epithetPolicy", "").trim(),
                shopTypes = shopTypesList
            )
        }
    }
}

data class SkinValidationResult(
    val skin: CampaignSkin,
    val repairs: List<String>
)

object SkinValidator {
    private val DICE_OR_NUM_LINE_REGEX = Regex("\\b(\\d+d\\d+|d20|d12|d10|d8|d6|d4|dice|dc\\s*\\d+)\\b", RegexOption.IGNORE_CASE)
    private val HAS_DIGIT_REGEX = Regex("\\d")

    fun isValidDisplayName(name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        if (HAS_DIGIT_REGEX.containsMatchIn(clean)) return false
        if (DICE_OR_NUM_LINE_REGEX.containsMatchIn(clean)) return false
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.size in 1..3
    }

    private fun lineHasNumbersOrDice(line: String): Boolean {
        return HAS_DIGIT_REGEX.containsMatchIn(line) || DICE_OR_NUM_LINE_REGEX.containsMatchIn(line)
    }

    private val PROSE_SKIN_LABELS = setOf("name tradition", "epithet policy", "name style", "shop types")

    fun validate(
        rawText: String,
        briefNamesToAvoid: Set<String> = emptySet(),
        briefHint: String = "",
        namingKnob: String = ""
    ): SkinValidationResult {
        val repairs = mutableListOf<String>()
        val rawLines = LinkedHashMap<String, String>()

        for (rawLine in rawText.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank()) continue
            val colonIdx = trimmed.indexOf(':')
            if (colonIdx <= 0) continue
            val label = trimmed.substring(0, colonIdx).trim().lowercase()
            val value = trimmed.substring(colonIdx + 1).trim()
            val rejectForNums = if (label in PROSE_SKIN_LABELS) {
                DICE_OR_NUM_LINE_REGEX.containsMatchIn(value)
            } else {
                lineHasNumbersOrDice(value)
            }
            if (rejectForNums) {
                repairs.add("Rejected line '$label' mentioning numbers or dice: '$value'")
                continue
            }
            rawLines[label] = value
        }

        val avoidLower = briefNamesToAvoid.map { it.lowercase().trim() }.filter { it.isNotBlank() }.toSet()

        // 1. Species (4 to 6 playable kinds, 1 to 3 words, no digits; supports plain list or Base=Setting Name)
        val rawSpecies = rawLines["species"].orEmpty()
            .split(";", ",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val validSpecies = mutableListOf<String>()
        val explicitRaceNames = LinkedHashMap<String, String>()
        val baseRacesLower = DndRules.BASE_RACES.associateBy { it.lowercase() }
        for (rawEntry in rawSpecies) {
            val sp = if (rawEntry.contains("=")) {
                val rawBase = rawEntry.substringBefore('=').trim()
                val rawDisp = rawEntry.substringAfter('=').trim()
                val canonBase = baseRacesLower[rawBase.lowercase()]
                if (canonBase != null && isValidDisplayName(rawDisp) && rawDisp.lowercase() !in avoidLower) {
                    explicitRaceNames[canonBase] = rawDisp
                }
                rawDisp
            } else rawEntry

            if (!isValidDisplayName(sp)) {
                repairs.add("Dropped invalid species '$sp'")
                continue
            }
            if (sp.lowercase() in avoidLower) {
                repairs.add("Dropped species '$sp' reusing brief name")
                continue
            }
            if (validSpecies.none { it.equals(sp, ignoreCase = true) }) {
                validSpecies.add(sp)
            }
        }
        val fallbackSpecies = listOf("Human", "Survivor", "Veteran", "Outlander", "Scout", "Specialist")
        for (fb in fallbackSpecies) {
            if (validSpecies.size >= 4) break
            if (validSpecies.none { it.equals(fb, ignoreCase = true) }) {
                validSpecies.add(fb)
            }
        }
        if (rawSpecies.isEmpty()) {
            repairs.add("Missing Species line; used fallback species")
        }
        val finalSpecies = validSpecies.take(6)
        val raceNames = LinkedHashMap<String, String>()
        DndRules.BASE_RACES.forEachIndexed { idx, baseRace ->
            raceNames[baseRace] = explicitRaceNames[baseRace] ?: finalSpecies.getOrElse(idx) { baseRace }
        }

        // Helper for base=Setting Name maps
        fun validateMappedCategory(
            categoryLabel: String,
            rawValue: String?,
            baseItems: List<String>
        ): LinkedHashMap<String, String> {
            val baseByLower = baseItems.associateBy { it.lowercase() }
            val result = LinkedHashMap<String, String>()
            val seenBases = mutableSetOf<String>()
            val usedDisplayLower = mutableSetOf<String>()

            if (!rawValue.isNullOrBlank()) {
                val entries = rawValue.split(";").map { it.trim() }.filter { it.isNotBlank() }
                for (entry in entries) {
                    val eqIdx = entry.indexOf('=')
                    if (eqIdx <= 0) {
                        repairs.add("$categoryLabel: dropped malformed entry '$entry'")
                        continue
                    }
                    val rawBase = entry.substring(0, eqIdx).trim()
                    val rawDisp = entry.substring(eqIdx + 1).trim()
                    val canonBase = baseByLower[rawBase.lowercase()]
                    if (canonBase == null) {
                        repairs.add("$categoryLabel: dropped unknown base '$rawBase'")
                        continue
                    }
                    if (!seenBases.add(canonBase)) {
                        repairs.add("$categoryLabel: dropped duplicate base '$canonBase'")
                        continue
                    }
                    if (!isValidDisplayName(rawDisp) || rawDisp.lowercase() in avoidLower) {
                        repairs.add("$categoryLabel: invalid display name '$rawDisp' for '$canonBase', fell back to '$canonBase'")
                        result[canonBase] = canonBase
                        usedDisplayLower.add(canonBase.lowercase())
                    } else if (!usedDisplayLower.add(rawDisp.lowercase()) && !rawDisp.equals(canonBase, ignoreCase = true)) {
                        repairs.add("$categoryLabel: duplicate display name '$rawDisp' for '$canonBase', fell back to '$canonBase'")
                        result[canonBase] = canonBase
                        usedDisplayLower.add(canonBase.lowercase())
                    } else {
                        result[canonBase] = rawDisp
                    }
                }
            } else {
                repairs.add("Missing $categoryLabel line; all fell back to base names")
            }

            // Ensure every base item appears exactly once in canonical order
            val ordered = LinkedHashMap<String, String>()
            for (base in baseItems) {
                val chosen = result[base]
                if (chosen == null) {
                    if (!rawValue.isNullOrBlank()) {
                        repairs.add("$categoryLabel: missing base '$base', fell back to '$base'")
                    }
                    ordered[base] = base
                } else {
                    ordered[base] = chosen
                }
            }
            return ordered
        }

        val classNames = validateMappedCategory("Class names", rawLines["class names"], DndRules.BASE_CLASSES)
        val backgroundNames = if (rawLines.containsKey("background names")) {
            validateMappedCategory("Background names", rawLines["background names"], DndRules.BASE_BACKGROUNDS)
        } else {
            LinkedHashMap(DndRules.BASE_BACKGROUNDS.associateWith { it })
        }
        val weaponNames = validateMappedCategory("Weapon names", rawLines["weapon names"], DndRules.BASE_WEAPONS)
        val spellNames = validateMappedCategory("Spell names", rawLines["spell names"], DndRules.BASE_SPELLS)
        val armorNames = validateMappedCategory("Armor names", rawLines["armor names"], DndRules.BASE_ARMORS)

        // Enemy names: role=Name; Name; Name
        val enemyNames = LinkedHashMap<String, List<String>>()
        val rawEnemies = rawLines["enemy names"].orEmpty()
        val roleByLower = EnemyTemplates.ROLES.associateBy { it.lowercase() }
        val tempRoleLists = LinkedHashMap<String, MutableList<String>>()
        val seenRoles = mutableSetOf<String>()

        if (rawEnemies.isNotBlank()) {
            var currentRole: String? = null
            val segments = rawEnemies.split(";").map { it.trim() }.filter { it.isNotBlank() }
            for (seg in segments) {
                if (seg.contains("=")) {
                    val eqIdx = seg.indexOf('=')
                    val rawRole = seg.substring(0, eqIdx).trim()
                    val rest = seg.substring(eqIdx + 1).trim()
                    val canonRole = roleByLower[rawRole.lowercase()]
                    if (canonRole == null) {
                        repairs.add("Enemy names: dropped unknown role '$rawRole'")
                        currentRole = null
                        continue
                    }
                    if (!seenRoles.add(canonRole)) {
                        repairs.add("Enemy names: ignored duplicate role '$canonRole'")
                        currentRole = null
                        continue
                    }
                    currentRole = canonRole
                    val list = tempRoleLists.getOrPut(canonRole) { mutableListOf() }
                    rest.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { candidate ->
                        if (isValidDisplayName(candidate) && candidate.lowercase() !in avoidLower) {
                            if (list.none { it.equals(candidate, ignoreCase = true) }) list.add(candidate)
                        } else {
                            repairs.add("Enemy names: dropped invalid name '$candidate' for role '$canonRole'")
                        }
                    }
                } else if (currentRole != null) {
                    val list = tempRoleLists.getOrPut(currentRole) { mutableListOf() }
                    seg.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { candidate ->
                        if (isValidDisplayName(candidate) && candidate.lowercase() !in avoidLower) {
                            if (list.none { it.equals(candidate, ignoreCase = true) }) list.add(candidate)
                        } else {
                            repairs.add("Enemy names: dropped invalid name '$candidate' for role '$currentRole'")
                        }
                    }
                }
            }
        } else {
            repairs.add("Missing Enemy names line; fell back to default enemy role names")
        }

        for (role in EnemyTemplates.ROLES) {
            val list = tempRoleLists[role]?.take(3).orEmpty()
            if (list.isEmpty()) {
                val fb = EnemyTemplates.DEFAULT_ROLE_NAMES[role].orEmpty()
                if (rawEnemies.isNotBlank()) {
                    repairs.add("Enemy names: role '$role' had no valid names, fell back to ${fb.joinToString("/")}")
                }
                enemyNames[role] = fb
            } else {
                enemyNames[role] = list
            }
        }

        // Currency
        val rawCurrency = rawLines["currency"].orEmpty()
        var currSingular = "gold coin"
        var currPlural = "gold coins"
        if (rawCurrency.isNotBlank()) {
            val parts = rawCurrency.split(Regex("\\band\\b|/|,|;", RegexOption.IGNORE_CASE))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val s = parts.getOrNull(0).orEmpty()
            val p = parts.getOrNull(1).orEmpty().ifBlank { if (s.endsWith("s")) s else "${s}s" }
            if (isValidDisplayName(s) && isValidDisplayName(p)) {
                currSingular = s
                currPlural = p
            } else {
                repairs.add("Currency: invalid '$rawCurrency', fell back to gold coin/gold coins")
            }
        } else {
            repairs.add("Missing Currency line; fell back to gold coin/gold coins")
        }

        // Name tradition & Epithet policy (derived from brief if omitted)
        val (derivedTradition, derivedEpithet) = CampaignSkin.deriveNameStyleFromBrief(
            briefText = "$briefHint ${rawLines["species"].orEmpty()} ${rawLines["enemy names"].orEmpty()}",
            namingKnob = namingKnob
        )
        val parsedTradition = rawLines["name tradition"]?.ifBlank { null }
            ?: rawLines["name style"]?.ifBlank { null }
            ?: if (briefHint.isNotBlank() || namingKnob.isNotBlank()) derivedTradition else ""
        val parsedEpithet = rawLines["epithet policy"]?.ifBlank { null }
            ?: if (briefHint.isNotBlank() || namingKnob.isNotBlank()) derivedEpithet else ""

        // Shop types (3 setting-fitting local shop categories)
        val parsedShopTypes = rawLines["shop types"].orEmpty()
            .split(";", ",")
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 48 }
            .distinct()
            .take(3)
        val finalShopTypes = if (parsedShopTypes.size >= 2) {
            parsedShopTypes
        } else if (briefHint.isNotBlank()) {
            CampaignSkin.deriveShopTypesFromContext(briefHint, currSingular, currPlural)
        } else {
            emptyList()
        }

        val skin = CampaignSkin(
            species = finalSpecies,
            classNames = classNames,
            weaponNames = weaponNames,
            spellNames = spellNames,
            armorNames = armorNames,
            enemyNames = enemyNames,
            currencySingular = currSingular,
            currencyPlural = currPlural,
            raceNames = raceNames,
            backgroundNames = backgroundNames,
            nameTradition = parsedTradition.take(180),
            epithetPolicy = parsedEpithet.take(220),
            shopTypes = finalShopTypes
        )

        DndLogger.logTag(
            "SKIN_VALIDATE",
            "species=${skin.species.size}, classes=${skin.classNames.size}, weapons=${skin.weaponNames.size}, " +
                "spells=${skin.spellNames.size}, enemies=${skin.allEnemyDisplayNames().size}, " +
                "currency='${skin.currencySingular}/${skin.currencyPlural}', repairs=${repairs.size}" +
                (if (repairs.isNotEmpty()) " [${repairs.take(5).joinToString("; ")}]" else "")
        )

        return SkinValidationResult(skin, repairs)
    }
}

object CampaignAliasResolver {
    private var activeCampaignId: String = ""
    private var activeSkin: CampaignSkin? = null
    private var activeKnobs: CampaignKnobs = CampaignKnobs()
    private var legacyMode: Boolean = false

    private val classAliasToBase = HashMap<String, String>()
    private val raceAliasToBase = HashMap<String, String>()
    private val backgroundAliasToBase = HashMap<String, String>()
    private val weaponAliasToBase = HashMap<String, String>()
    private val spellAliasToBase = HashMap<String, String>()
    private val armorAliasToBase = HashMap<String, String>()
    private val enemyAliasToRole = HashMap<String, String>()

    @Synchronized
    fun clear() {
        activeCampaignId = ""
        activeSkin = null
        activeKnobs = CampaignKnobs()
        legacyMode = false
        classAliasToBase.clear()
        raceAliasToBase.clear()
        backgroundAliasToBase.clear()
        weaponAliasToBase.clear()
        spellAliasToBase.clear()
        armorAliasToBase.clear()
        enemyAliasToRole.clear()
    }

    @Synchronized
    fun clearActiveSkin() = clear()

    @Synchronized
    fun setActiveSkin(campaignId: String = "", skin: CampaignSkin?, knobs: CampaignKnobs = CampaignKnobs(), legacyMode: Boolean = false) {
        activeCampaignId = campaignId
        activeSkin = skin
        activeKnobs = knobs
        this.legacyMode = legacyMode
        classAliasToBase.clear()
        raceAliasToBase.clear()
        backgroundAliasToBase.clear()
        weaponAliasToBase.clear()
        spellAliasToBase.clear()
        armorAliasToBase.clear()
        enemyAliasToRole.clear()

        if (skin == null) return
        try {
            skin.classNames.forEach { (base, disp) ->
                classAliasToBase[disp.lowercase().trim()] = base
                classAliasToBase[base.lowercase().trim()] = base
            }
            skin.raceNames.forEach { (base, disp) ->
                raceAliasToBase[disp.lowercase().trim()] = base
                raceAliasToBase[base.lowercase().trim()] = base
            }
            skin.backgroundNames.forEach { (base, disp) ->
                backgroundAliasToBase[disp.lowercase().trim()] = base
                backgroundAliasToBase[base.lowercase().trim()] = base
            }
            skin.weaponNames.forEach { (base, disp) ->
                weaponAliasToBase[disp.lowercase().trim()] = base
                weaponAliasToBase[base.lowercase().trim()] = base
            }
            skin.spellNames.forEach { (base, disp) ->
                spellAliasToBase[disp.lowercase().trim()] = base
                spellAliasToBase[base.lowercase().trim()] = base
            }
            skin.armorNames.forEach { (base, disp) ->
                armorAliasToBase[disp.lowercase().trim()] = base
                armorAliasToBase[base.lowercase().trim()] = base
            }
            skin.enemyNames.forEach { (role, names) ->
                names.forEach { disp ->
                    val key = disp.lowercase().trim()
                    if (key.isNotBlank()) {
                        enemyAliasToRole[key] = role
                        if (key.endsWith("s") && key.length > 3) {
                            enemyAliasToRole[key.dropLast(1)] = role
                        } else {
                            enemyAliasToRole["${key}s"] = role
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            this.legacyMode = true
            activeSkin = null
            DndLogger.logTag("ALIAS_RESOLVE", "ERROR: Failed to build alias map for campaign '$campaignId' (${t.message}); loading in legacy mode")
        }
    }

    @Synchronized
    fun loadFromCampaign(campaign: CampaignEntity): Boolean =
        loadFromBuildState(campaign.id, campaign.buildState, campaign.skinJson)

    @Synchronized
    fun loadFromBuildState(campaignId: String, buildStateJson: String, skinJson: String = ""): Boolean {
        if (skinJson.isBlank() && buildStateJson.isBlank()) {
            clear()
            activeCampaignId = campaignId
            return true
        }
        return try {
            val root = if (buildStateJson.isNotBlank()) JSONObject(buildStateJson) else JSONObject()
            val planObj = root.optJSONObject("plan")
            val knobsObj = root.optJSONObject("knobs") ?: planObj?.optJSONObject("knobs")
            val knobs = if (knobsObj != null) CampaignKnobs.fromJson(knobsObj) else CampaignKnobs()
            val skin = if (skinJson.isNotBlank()) {
                CampaignSkin.fromJson(JSONObject(skinJson))
            } else {
                val skinObj = root.optJSONObject("skin") ?: planObj?.optJSONObject("skin")
                if (skinObj != null) CampaignSkin.fromJson(skinObj) else null
            }
            setActiveSkin(campaignId, skin, knobs)
            true
        } catch (t: Throwable) {
            clear()
            activeCampaignId = campaignId
            legacyMode = true
            DndLogger.logTag("ALIAS_RESOLVE", "ERROR: Failed to load skin from buildState for campaign '$campaignId' (${t.message}); falling back to legacy mode")
            false
        }
    }

    @Synchronized
    fun getActiveSkin(): CampaignSkin? = if (legacyMode) null else activeSkin

    @Synchronized
    fun getActiveKnobs(): CampaignKnobs = activeKnobs

    @Synchronized
    fun isLegacyMode(): Boolean = legacyMode

    @Synchronized
    fun defaultMinionName(): String = activeSkin?.defaultMinionName() ?: "Guard"

    @Synchronized
    fun allEnemyKeywords(): List<String> {
        val skinEnemies = activeSkin?.allEnemyDisplayNames()?.map { it.lowercase() }.orEmpty()
        val baseEnemies = EnemyTemplates.TABLE.map { it.name.lowercase() }
        return (skinEnemies + baseEnemies).distinct()
    }

    @Synchronized
    fun resolveClass(name: String): String {
        val clean = name.substringBefore('(').trim()
        if (clean.isBlank() || legacyMode || activeSkin == null) return clean
        val lower = clean.lowercase()
        val exact = classAliasToBase[lower]
        if (exact != null) {
            if (!exact.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "class '$clean' -> '$exact'")
            }
            return exact
        }
        val match = classAliasToBase.entries.firstOrNull { (alias, _) ->
            alias.length >= 3 && (lower.contains(alias) || alias.contains(lower))
        }
        if (match != null) {
            if (!match.value.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "class '$clean' -> '${match.value}'")
            }
            return match.value
        }
        return clean
    }

    @Synchronized
    fun resolveRace(name: String): String {
        val clean = name.substringBefore('(').trim()
        if (clean.isBlank() || legacyMode || activeSkin == null) return clean
        val lower = clean.lowercase()
        val exact = raceAliasToBase[lower]
        if (exact != null) return exact
        val match = raceAliasToBase.entries.firstOrNull { (alias, _) ->
            alias.length >= 3 && (lower.contains(alias) || alias.contains(lower))
        }
        return match?.value ?: clean
    }

    @Synchronized
    fun resolveBackground(name: String): String {
        val clean = name.substringBefore('(').trim()
        if (clean.isBlank() || legacyMode || activeSkin == null) return clean
        val lower = clean.lowercase()
        val exact = backgroundAliasToBase[lower]
        if (exact != null) return exact
        val match = backgroundAliasToBase.entries.firstOrNull { (alias, _) ->
            alias.length >= 3 && (lower.contains(alias) || alias.contains(lower))
        }
        return match?.value ?: clean
    }

    @Synchronized
    fun resolveWeapon(name: String): String {
        val raw = name.trim()
        if (raw.isBlank() || legacyMode || activeSkin == null) return raw
        val isThrownPrefix = raw.startsWith("Thrown ", ignoreCase = true)
        val clean = if (isThrownPrefix) raw.substring(7).trim() else raw
        val lower = clean.lowercase()
        val exact = weaponAliasToBase[lower]
        if (exact != null) {
            if (!exact.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "weapon '$clean' -> '$exact'")
            }
            return if (isThrownPrefix) "Thrown $exact" else exact
        }
        val match = weaponAliasToBase.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (alias, _) ->
                alias.length >= 3 && (lower.contains(alias) || alias.contains(lower))
            }
        if (match != null) {
            if (!match.value.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "weapon '$clean' -> '${match.value}'")
            }
            return if (isThrownPrefix) "Thrown ${match.value}" else match.value
        }
        return raw
    }

    @Synchronized
    fun resolveSpell(name: String): String {
        val clean = name.trim()
        if (clean.isBlank() || legacyMode || activeSkin == null) return clean
        val lower = clean.lowercase()
        val exact = spellAliasToBase[lower]
        if (exact != null) {
            if (!exact.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "spell '$clean' -> '$exact'")
            }
            return exact
        }
        val match = spellAliasToBase.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (alias, _) ->
                alias.length >= 3 && (lower.contains(alias) || alias.contains(lower))
            }
        if (match != null) {
            if (!match.value.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "spell '$clean' -> '${match.value}'")
            }
            return match.value
        }
        return clean
    }

    @Synchronized
    fun resolveArmor(name: String): String {
        val clean = name.trim()
        if (clean.isBlank() || legacyMode || activeSkin == null) return clean
        val lower = clean.lowercase()
        val exact = armorAliasToBase[lower]
        if (exact != null) {
            if (!exact.equals(clean, ignoreCase = true)) {
                DndLogger.logTag("ALIAS_RESOLVE", "armor '$clean' -> '$exact'")
            }
            return exact
        }
        return clean
    }

    @Synchronized
    fun resolveEnemyRole(name: String): String? {
        val clean = name.trim().lowercase()
        if (clean.isBlank() || legacyMode || activeSkin == null) return null
        val exact = enemyAliasToRole[clean]
        if (exact != null) {
            DndLogger.logTag("ALIAS_RESOLVE", "enemy '$name' -> role '$exact'")
            return exact
        }
        val match = enemyAliasToRole.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (alias, _) ->
                alias.length >= 3 && (clean.contains(alias) || alias.contains(clean))
            }
        if (match != null) {
            DndLogger.logTag("ALIAS_RESOLVE", "enemy '$name' -> role '${match.value}'")
            return match.value
        }
        return null
    }
}

fun applyEditedSkinToBuildState(campaignId: String, buildStateJson: String, rawSkinText: String): String {
    val state = try { JSONObject(buildStateJson.ifBlank { "{}" }) } catch (_: Throwable) { JSONObject() }
    val knobs = CampaignKnobs.fromJson(state.optJSONObject("knobs"))
    val validation = SkinValidator.validate(rawSkinText)
    state.put("skin", validation.skin.toJson())
    state.put("aliasMap", JSONObject(validation.skin.buildAliasMap()))
    CampaignAliasResolver.setActiveSkin(campaignId, validation.skin, knobs, legacyMode = false)
    return state.toString()
}
