package com.dmgallery.campfire

// Static 5e (2014 SRD-style) reference data: classes, spell slots, weapons, armor.
// Plain data + small helpers. Does not touch DndRules.kt, so nothing existing breaks.

enum class CasterType { NONE, FULL, HALF, PACT }

data class ClassFeature(val name: String, val description: String)

data class ClassProfile(
    val name: String,
    val hitDie: Int,
    val saves: List<String>,
    val caster: CasterType,
    val spellAbility: String,          // "INT", "WIS", "CHA" or "" for non-casters
    val armorProfs: Set<String>,       // "light", "medium", "heavy", "shield"
    val features: Map<Int, List<ClassFeature>>
) {
    val asiLevels: List<Int>
        get() = when (name) {
            "Fighter" -> listOf(4, 6, 8, 12, 14, 16, 19)
            "Rogue" -> listOf(4, 8, 10, 12, 16, 19)
            else -> listOf(4, 8, 12, 16, 19)
        }

    fun featuresAt(level: Int): List<ClassFeature> = features[level].orEmpty()

    fun featuresThrough(level: Int): List<ClassFeature> =
        features.filterKeys { it <= level }.toSortedMap().flatMap { it.value }
}

data class WeaponStats(
    val name: String,
    val dice: String,
    val damageType: String,
    val category: String,              // simple melee, simple ranged, martial melee, martial ranged
    val properties: Set<String> = emptySet(),
    val versatileDice: String = "",
    val costGp: Double = 0.0
) {
    val isFinesse: Boolean get() = "finesse" in properties
    val isRanged: Boolean get() = category.endsWith("ranged")

    /** Which ability modifier a character would normally attack with. */
    fun attackMod(strMod: Int, dexMod: Int): Int = when {
        isRanged -> dexMod
        isFinesse -> maxOf(strMod, dexMod)
        else -> strMod
    }
}

data class ArmorStats(
    val name: String,
    val category: String,              // light, medium, heavy
    val baseAc: Int,
    val dexCap: Int?,                  // null = no cap (light), 2 = medium, 0 = heavy
    val minStr: Int = 0,
    val stealthDisadvantage: Boolean = false,
    val costGp: Int = 0
)

data class RaceProfile(
    val name: String,
    val abilityBonuses: Map<String, Int>,
    val speed: Int = 30,
    val traits: List<String> = emptyList()
)

data class BackgroundProfile(
    val name: String,
    val skills: List<String>,
    val feature: String
)

data class FeatProfile(
    val name: String,
    val description: String,
    val preferredClasses: Set<String> = emptySet(),
    val hpPerLevelBonus: Int = 0,
    val speedBonus: Int = 0,
    val initBonus: Int = 0
)

object DndData {

    private fun f(name: String, desc: String) = ClassFeature(name, desc)

    // ---------------------------------------------------------------- RACES
    val RACES: List<RaceProfile> = listOf(
        RaceProfile("Human", mapOf("STR" to 1, "DEX" to 1, "CON" to 1, "INT" to 1, "WIS" to 1, "CHA" to 1), 30, listOf("Versatile")),
        RaceProfile("Elf", mapOf("DEX" to 2, "WIS" to 1), 30, listOf("Darkvision", "Keen Senses", "Fey Ancestry")),
        RaceProfile("Dwarf", mapOf("CON" to 2, "STR" to 1), 25, listOf("Darkvision", "Dwarven Resilience", "Stonecunning")),
        RaceProfile("Halfling", mapOf("DEX" to 2, "CHA" to 1), 25, listOf("Lucky", "Brave", "Halfling Nimbleness")),
        RaceProfile("Half-Orc", mapOf("STR" to 2, "CON" to 1), 30, listOf("Darkvision", "Relentless Endurance", "Savage Attacks")),
        RaceProfile("Tiefling", mapOf("CHA" to 2, "INT" to 1), 30, listOf("Darkvision", "Hellish Resistance", "Infernal Legacy"))
    )

    fun findRace(name: String): RaceProfile? {
        val resolved = CampaignAliasResolver.resolveRace(name)
        val n = resolved.trim().lowercase()
        if (n.isEmpty()) return null
        return RACES.firstOrNull { it.name.lowercase() == n }
            ?: RACES.firstOrNull { n.contains(it.name.lowercase()) }
    }

    // ------------------------------------------------------------ BACKGROUNDS
    val BACKGROUNDS: List<BackgroundProfile> = listOf(
        BackgroundProfile("Acolyte", listOf("Insight", "Religion"), "Shelter of the Faithful"),
        BackgroundProfile("Criminal", listOf("Deception", "Stealth"), "Criminal Contact"),
        BackgroundProfile("Folk Hero", listOf("Animal Handling", "Survival"), "Rustic Hospitality"),
        BackgroundProfile("Noble", listOf("History", "Persuasion"), "Position of Privilege"),
        BackgroundProfile("Outlander", listOf("Athletics", "Survival"), "Wanderer"),
        BackgroundProfile("Sage", listOf("Arcana", "History"), "Researcher"),
        BackgroundProfile("Soldier", listOf("Athletics", "Intimidation"), "Military Rank"),
        BackgroundProfile("Urchin", listOf("Sleight of Hand", "Stealth"), "City Secrets")
    )

    fun findBackground(name: String): BackgroundProfile? {
        val resolved = CampaignAliasResolver.resolveBackground(name)
        val n = resolved.trim().lowercase()
        if (n.isEmpty()) return null
        return BACKGROUNDS.firstOrNull { it.name.lowercase() == n }
            ?: BACKGROUNDS.firstOrNull { n.contains(it.name.lowercase()) }
    }

    // ------------------------------------------------------------------ FEATS
    val FEATS: List<FeatProfile> = listOf(
        FeatProfile("Alert", "+5 to initiative; cannot be surprised while conscious.", setOf("Rogue", "Ranger", "Wizard", "Sorcerer", "Bard"), initBonus = 5),
        FeatProfile("Tough", "Your HP maximum increases by 2 for every level you have.", setOf("Barbarian", "Fighter", "Paladin", "Cleric", "Druid", "Monk"), hpPerLevelBonus = 2),
        FeatProfile("Lucky", "3 luck points per long rest to reroll an attack, ability check, or saving throw.", setOf("Bard", "Rogue", "Wizard", "Sorcerer", "Warlock")),
        FeatProfile("Mobile", "Speed increases by 10 ft; melee targets cannot make opportunity attacks against you.", setOf("Monk", "Rogue", "Ranger", "Barbarian"), speedBonus = 10),
        FeatProfile("Sharpshooter", "Ignore long range and cover penalties on ranged weapon attacks; power shot option.", setOf("Ranger", "Fighter", "Rogue")),
        FeatProfile("Great Weapon Master", "Bonus melee attack on critical hit or reducing a foe to 0 HP; heavy power cleave.", setOf("Barbarian", "Fighter", "Paladin")),
        FeatProfile("War Caster", "Advantage on CON saves for concentration; cast spells as opportunity attacks.", setOf("Cleric", "Druid", "Sorcerer", "Warlock", "Wizard", "Bard", "Paladin")),
        FeatProfile("Sentinel", "Opportunity attacks drop enemy speed to 0; strike enemies attacking allies within 5 ft.", setOf("Fighter", "Paladin", "Barbarian", "Monk")),
        FeatProfile("Resilient", "+1 to a key ability score and proficiency in saving throws using that ability.", setOf("Cleric", "Druid", "Wizard", "Sorcerer", "Warlock", "Fighter")),
        FeatProfile("Observant", "+5 bonus to passive Perception and passive Investigation.", setOf("Rogue", "Ranger", "Cleric", "Druid", "Wizard", "Bard")),
        FeatProfile("Fey Touched", "Learn Misty Step and a 1st-level divination/enchantment spell, cast once free per long rest.", setOf("Bard", "Sorcerer", "Warlock", "Wizard", "Cleric", "Druid")),
        FeatProfile("Healer", "Use a healer's kit to stabilize and restore 1d6+4+level HP once per rest.", setOf("Cleric", "Bard", "Druid", "Paladin", "Rogue", "Monk")),
        FeatProfile("Inspiring Leader", "Bolster companions with a speech granting temporary HP equal to level + CHA mod.", setOf("Bard", "Paladin", "Sorcerer", "Warlock")),
        FeatProfile("Crossbow Expert", "Ignore loading on crossbows; no disadvantage in melee range.", setOf("Ranger", "Rogue", "Fighter")),
        FeatProfile("Dual Wielder", "+1 AC while wielding two melee weapons; dual-wield non-light one-handed weapons.", setOf("Ranger", "Rogue", "Fighter", "Barbarian"))
    )

    fun findFeat(name: String): FeatProfile? {
        val n = name.trim().lowercase()
        if (n.isEmpty()) return null
        return FEATS.firstOrNull { it.name.lowercase() == n }
            ?: FEATS.firstOrNull { n.contains(it.name.lowercase()) || it.name.lowercase().contains(n) }
    }

    fun featCountForClassAndLevel(className: String, level: Int): Int {
        val lvl = level.coerceIn(1, 20)
        val cls = findClass(className)
        val asiLevels = cls?.asiLevels ?: listOf(4, 8, 12, 16, 19)
        return asiLevels.count { it <= lvl }
    }

    fun rollRandomFeatsForClass(
        className: String,
        count: Int,
        rng: kotlin.random.Random = kotlin.random.Random.Default
    ): List<FeatProfile> {
        if (count <= 0) return emptyList()
        val canonClass = findClass(className)?.name ?: className.trim()
        val preferred = FEATS.filter { canonClass in it.preferredClasses }.shuffled(rng).toMutableList()
        val others = FEATS.filter { canonClass !in it.preferredClasses }.shuffled(rng).toMutableList()
        val chosen = mutableListOf<FeatProfile>()
        repeat(count.coerceAtMost(FEATS.size)) {
            val pickFromPreferred = preferred.isNotEmpty() && (others.isEmpty() || rng.nextFloat() < 0.7f)
            if (pickFromPreferred) {
                chosen.add(preferred.removeAt(0))
            } else if (others.isNotEmpty()) {
                chosen.add(others.removeAt(0))
            }
        }
        return chosen
    }

    // ---------------------------------------------------------------- CLASSES
    // Features listed for levels 1-10.
    val CLASSES: List<ClassProfile> = listOf(
        ClassProfile("Barbarian", 12, listOf("STR", "CON"), CasterType.NONE, "",
            setOf("light", "medium", "shield"),
            mapOf(
                1 to listOf(f("Rage", "Bonus damage and resistance to physical damage while raging."), f("Unarmored Defense", "AC = 10 + DEX + CON when unarmored.")),
                2 to listOf(f("Reckless Attack", "Advantage on your attacks, enemies get advantage on you."), f("Danger Sense", "Advantage on DEX saves against effects you can see.")),
                3 to listOf(f("Primal Path", "Choose a subclass.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Extra Attack", "Attack twice per Attack action."), f("Fast Movement", "+10 ft speed without heavy armor.")),
                7 to listOf(f("Feral Instinct", "Advantage on initiative rolls.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                9 to listOf(f("Brutal Critical", "Roll one additional weapon damage die on a melee critical hit."))
            )),
        ClassProfile("Bard", 8, listOf("DEX", "CHA"), CasterType.FULL, "CHA",
            setOf("light"),
            mapOf(
                1 to listOf(f("Spellcasting", "CHA-based spellcasting."), f("Bardic Inspiration", "Give an ally a d6 to add to a roll.")),
                2 to listOf(f("Jack of All Trades", "Add half proficiency to unproficient checks."), f("Song of Rest", "Extra healing on short rests.")),
                3 to listOf(f("Bard College", "Choose a subclass."), f("Expertise", "Double proficiency in two skills.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Bardic Inspiration (d8)", "Inspiration die becomes d8."), f("Font of Inspiration", "Inspiration recharges on short rest.")),
                6 to listOf(f("Countercharm", "Grant advantage against being frightened or charmed.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                10 to listOf(f("Magical Secrets", "Learn two spells from any class."), f("Bardic Inspiration (d10)", "Inspiration die becomes d10."))
            )),
        ClassProfile("Cleric", 8, listOf("WIS", "CHA"), CasterType.FULL, "WIS",
            setOf("light", "medium", "shield"),
            mapOf(
                1 to listOf(f("Spellcasting", "WIS-based spellcasting."), f("Divine Domain", "Choose a subclass.")),
                2 to listOf(f("Channel Divinity", "One use per rest."), f("Turn Undead", "Undead nearby must save or flee.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Destroy Undead", "Turned undead of CR 1/2 or lower are destroyed.")),
                6 to listOf(f("Channel Divinity (2/rest)", "Two uses per rest.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat."), f("Blessed Strikes", "+1d8 radiant damage once per turn.")),
                10 to listOf(f("Divine Intervention", "Implore your deity's aid in a moment of great need."))
            )),
        ClassProfile("Druid", 8, listOf("INT", "WIS"), CasterType.FULL, "WIS",
            setOf("light", "medium", "shield"),
            mapOf(
                1 to listOf(f("Druidic", "Secret druid language."), f("Spellcasting", "WIS-based spellcasting.")),
                2 to listOf(f("Wild Shape", "Turn into a beast, 2 uses per short rest."), f("Druid Circle", "Choose a subclass.")),
                4 to listOf(f("Wild Shape Improvement", "Can take swimming-speed beast forms."), f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                8 to listOf(f("Wild Shape (Flying)", "Can take flying beast forms."), f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat."))
            )),
        ClassProfile("Fighter", 10, listOf("STR", "CON"), CasterType.NONE, "",
            setOf("light", "medium", "heavy", "shield"),
            mapOf(
                1 to listOf(f("Fighting Style", "Pick a combat specialty."), f("Second Wind", "Heal 1d10 + level once per short rest.")),
                2 to listOf(f("Action Surge", "One extra action once per short rest.")),
                3 to listOf(f("Martial Archetype", "Choose a subclass.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Extra Attack", "Attack twice per Attack action.")),
                6 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                9 to listOf(f("Indomitable", "Reroll a failed saving throw once per long rest."))
            )),
        ClassProfile("Monk", 8, listOf("STR", "DEX"), CasterType.NONE, "",
            emptySet(),
            mapOf(
                1 to listOf(f("Unarmored Defense", "AC = 10 + DEX + WIS when unarmored."), f("Martial Arts", "DEX unarmed strikes, d4 damage, bonus-action strike.")),
                2 to listOf(f("Ki", "Ki points fuel Flurry of Blows, Patient Defense, Step of the Wind."), f("Unarmored Movement", "+10 ft speed.")),
                3 to listOf(f("Monastic Tradition", "Choose a subclass."), f("Deflect Missiles", "Reduce ranged weapon damage as a reaction.")),
                4 to listOf(f("Slow Fall", "Reduce fall damage."), f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Extra Attack", "Attack twice per Attack action."), f("Stunning Strike", "Spend ki to stun a hit target (CON save).")),
                6 to listOf(f("Ki-Empowered Strikes", "Unarmed strikes count as magical.")),
                7 to listOf(f("Evasion", "Take no damage on successful DEX saves, half on failure.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat."))
            )),
        ClassProfile("Paladin", 10, listOf("WIS", "CHA"), CasterType.HALF, "CHA",
            setOf("light", "medium", "heavy", "shield"),
            mapOf(
                1 to listOf(f("Divine Sense", "Detect celestials, fiends, undead."), f("Lay on Hands", "Pool of healing equal to 5 x level.")),
                2 to listOf(f("Fighting Style", "Pick a combat specialty."), f("Spellcasting", "CHA-based, half caster."), f("Divine Smite", "Spend a slot for extra radiant damage on a hit.")),
                3 to listOf(f("Divine Health", "Immune to disease."), f("Sacred Oath", "Choose a subclass.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Extra Attack", "Attack twice per Attack action.")),
                6 to listOf(f("Aura of Protection", "Add CHA mod to saving throws within 10 ft.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                10 to listOf(f("Aura of Courage", "You and nearby allies cannot be frightened."))
            )),
        ClassProfile("Ranger", 10, listOf("STR", "DEX"), CasterType.HALF, "WIS",
            setOf("light", "medium", "shield"),
            mapOf(
                1 to listOf(f("Favored Enemy", "Bonus tracking and lore vs a chosen enemy type."), f("Natural Explorer", "Bonus when traveling in a favored terrain.")),
                2 to listOf(f("Fighting Style", "Pick a combat specialty."), f("Spellcasting", "WIS-based, half caster.")),
                3 to listOf(f("Ranger Archetype", "Choose a subclass."), f("Primeval Awareness", "Sense certain creature types nearby.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Extra Attack", "Attack twice per Attack action.")),
                8 to listOf(f("Land's Stride", "Move through nonmagical difficult terrain with no extra cost."), f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                10 to listOf(f("Hide in Plain Sight", "Camouflage for +10 Stealth."))
            )),
        ClassProfile("Rogue", 8, listOf("DEX", "INT"), CasterType.NONE, "",
            setOf("light"),
            mapOf(
                1 to listOf(f("Expertise", "Double proficiency in two skills."), f("Sneak Attack", "Extra damage with advantage or an adjacent ally."), f("Thieves' Cant", "Secret rogue language.")),
                2 to listOf(f("Cunning Action", "Dash, Disengage or Hide as a bonus action.")),
                3 to listOf(f("Roguish Archetype", "Choose a subclass.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                5 to listOf(f("Uncanny Dodge", "Halve damage from an attack you can see.")),
                7 to listOf(f("Evasion", "Take no damage on successful DEX saves, half on failure.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                10 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat."))
            )),
        ClassProfile("Sorcerer", 6, listOf("CON", "CHA"), CasterType.FULL, "CHA",
            emptySet(),
            mapOf(
                1 to listOf(f("Spellcasting", "CHA-based spellcasting."), f("Sorcerous Origin", "Choose a subclass.")),
                2 to listOf(f("Font of Magic", "Sorcery points convert to and from spell slots.")),
                3 to listOf(f("Metamagic", "Two Metamagic options to twist spells.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                10 to listOf(f("Metamagic", "Gain an additional Metamagic option."))
            )),
        ClassProfile("Warlock", 8, listOf("WIS", "CHA"), CasterType.PACT, "CHA",
            setOf("light"),
            mapOf(
                1 to listOf(f("Otherworldly Patron", "Choose a subclass."), f("Pact Magic", "Few slots, all one level, refresh on short rest.")),
                2 to listOf(f("Eldritch Invocations", "Two magical customizations.")),
                3 to listOf(f("Pact Boon", "Blade, Chain, or Tome.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat."))
            )),
        ClassProfile("Wizard", 6, listOf("INT", "WIS"), CasterType.FULL, "INT",
            emptySet(),
            mapOf(
                1 to listOf(f("Spellcasting", "INT-based, uses a spellbook."), f("Arcane Recovery", "Recover slots on a short rest.")),
                2 to listOf(f("Arcane Tradition", "Choose a subclass.")),
                4 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat.")),
                8 to listOf(f("Ability Score Improvement / Feat", "+2 to one score, +1 to two, or a Feat."))
            ))
    )

    fun recommendedAbilitiesForClassAndRace(className: String, raceName: String = ""): List<Int> {
        val cls = findClass(className)?.name ?: "Fighter"
        // Base standard array (15, 14, 13, 12, 10, 8) mapped to [STR, DEX, CON, INT, WIS, CHA]
        val base = when (cls) {
            "Barbarian" -> mutableListOf(15, 13, 14, 8, 12, 10)
            "Bard" -> mutableListOf(8, 14, 13, 10, 12, 15)
            "Cleric" -> mutableListOf(13, 10, 14, 8, 15, 12)
            "Druid" -> mutableListOf(8, 13, 14, 12, 15, 10)
            "Fighter" -> mutableListOf(15, 13, 14, 10, 12, 8)
            "Monk" -> mutableListOf(10, 15, 13, 8, 14, 12)
            "Paladin" -> mutableListOf(15, 10, 13, 8, 12, 14)
            "Ranger" -> mutableListOf(12, 15, 13, 10, 14, 8)
            "Rogue" -> mutableListOf(8, 15, 13, 14, 12, 10)
            "Sorcerer" -> mutableListOf(8, 13, 14, 10, 12, 15)
            "Warlock" -> mutableListOf(8, 13, 14, 12, 10, 15)
            "Wizard" -> mutableListOf(8, 13, 14, 15, 12, 10)
            else -> mutableListOf(15, 14, 13, 10, 12, 8)
        }
        val race = findRace(raceName)
        if (race != null) {
            ABILITY_NAMES.forEachIndexed { i, ab ->
                base[i] = (base[i] + (race.abilityBonuses[ab] ?: 0)).coerceIn(1, 20)
            }
        }
        return base
    }

    fun defaultSkillsForClassAndBackground(className: String, backgroundName: String = ""): List<String> {
        val cls = findClass(className)?.name ?: "Fighter"
        val classSkills = when (cls) {
            "Barbarian" -> listOf("Athletics", "Survival")
            "Bard" -> listOf("Persuasion", "Performance", "Deception")
            "Cleric" -> listOf("Medicine", "Insight")
            "Druid" -> listOf("Nature", "Perception")
            "Fighter" -> listOf("Athletics", "Perception")
            "Monk" -> listOf("Acrobatics", "Stealth")
            "Paladin" -> listOf("Athletics", "Persuasion")
            "Ranger" -> listOf("Perception", "Stealth", "Survival")
            "Rogue" -> listOf("Stealth", "Sleight of Hand", "Investigation", "Perception")
            "Sorcerer" -> listOf("Arcana", "Persuasion")
            "Warlock" -> listOf("Arcana", "Deception")
            "Wizard" -> listOf("Arcana", "Investigation")
            else -> listOf("Athletics", "Perception")
        }
        val bgSkills = findBackground(backgroundName)?.skills.orEmpty()
        return (classSkills + bgSkills).distinct().take(6)
    }

    fun defaultBaseWeaponsForClass(className: String): List<String> {
        val cls = findClass(className)?.name ?: "Fighter"
        return when (cls) {
            "Barbarian" -> listOf("Greataxe", "Handaxe")
            "Bard" -> listOf("Rapier", "Dagger")
            "Cleric" -> listOf("Mace", "Light Crossbow")
            "Druid" -> listOf("Quarterstaff", "Scimitar")
            "Fighter" -> listOf("Longsword", "Heavy Crossbow")
            "Monk" -> listOf("Quarterstaff", "Dart")
            "Paladin" -> listOf("Warhammer", "Javelin")
            "Ranger" -> listOf("Longbow", "Shortsword")
            "Rogue" -> listOf("Rapier", "Shortbow", "Dagger")
            "Sorcerer" -> listOf("Light Crossbow", "Dagger")
            "Warlock" -> listOf("Light Crossbow", "Dagger")
            "Wizard" -> listOf("Quarterstaff", "Dagger")
            else -> listOf("Shortsword", "Light Crossbow")
        }
    }

    fun defaultBaseSpellsForClassAndLevel(className: String, level: Int): List<Pair<String, Int>> {
        val cls = findClass(className) ?: return emptyList()
        if (cls.caster == CasterType.NONE) return emptyList()
        val slots = slotsFor(cls.name, level)
        val maxSpellLevel = (slots.indexOfLast { it > 0 } + 1).coerceAtLeast(1)
        val base = when (cls.name) {
            "Bard" -> listOf("Vicious Mockery" to 0, "Guidance" to 0, "Healing Word" to 1, "Thunderwave" to 1, "Shatter" to 2)
            "Cleric" -> listOf("Sacred Flame" to 0, "Guidance" to 0, "Cure Wounds" to 1, "Guiding Bolt" to 1, "Inflict Wounds" to 1)
            "Druid" -> listOf("Guidance" to 0, "Ray of Frost" to 0, "Cure Wounds" to 1, "Thunderwave" to 1, "Shatter" to 2)
            "Paladin" -> listOf("Cure Wounds" to 1, "Shield" to 1, "Guiding Bolt" to 1)
            "Ranger" -> listOf("Cure Wounds" to 1, "Healing Word" to 1)
            "Sorcerer" -> listOf("Fire Bolt" to 0, "Ray of Frost" to 0, "Magic Missile" to 1, "Burning Hands" to 1, "Shatter" to 2, "Fireball" to 3)
            "Warlock" -> listOf("Eldritch Blast" to 0, "Chill Touch" to 0, "Burning Hands" to 1, "Shatter" to 2, "Fireball" to 3)
            "Wizard" -> listOf("Fire Bolt" to 0, "Mage Hand" to 0, "Magic Missile" to 1, "Shield" to 1, "Shatter" to 2, "Fireball" to 3)
            else -> emptyList()
        }
        return base.filter { (_, spLvl) -> spLvl == 0 || (level >= 2 && spLvl <= maxSpellLevel) || (cls.caster != CasterType.HALF && spLvl <= maxSpellLevel) }
    }

    fun findClass(name: String): ClassProfile? {
        val resolved = CampaignAliasResolver.resolveClass(name)
        val n = resolved.trim().lowercase()
        if (n.isEmpty()) return null
        return CLASSES.firstOrNull { it.name.lowercase() == n }
            ?: CLASSES.firstOrNull { n.contains(it.name.lowercase()) }
    }

    // ------------------------------------------------------------ SPELL SLOTS
    // Each string is one digit per spell level: "432" = 4 L1, 3 L2, 2 L3 slots. Index 0 = character level 1.
    private val FULL_CASTER = listOf(
        "2", "3", "42", "43", "432", "433", "4331", "4332", "43331", "43332",
        "433321", "433321", "4333211", "4333211", "43332111", "43332111",
        "433321111", "433331111", "433332111", "433332211"
    )
    private val HALF_CASTER = listOf(
        "", "2", "3", "3", "42", "42", "43", "43", "432", "432",
        "433", "433", "4331", "4331", "4332", "4332", "43331", "43331", "43332", "43332"
    )
    // Warlock Pact Magic: (slot count, slot level) per character level
    private val PACT = listOf(
        1 to 1, 2 to 1, 2 to 2, 2 to 2, 2 to 3, 2 to 3, 2 to 4, 2 to 4, 2 to 5, 2 to 5,
        3 to 5, 3 to 5, 3 to 5, 3 to 5, 3 to 5, 3 to 5, 4 to 5, 4 to 5, 4 to 5, 4 to 5
    )

    /** Max spell slots for spell levels 1..9 (always a list of 9), matching CharacterSheet.slotsMax. */
    fun slotsFor(className: String, level: Int): List<Int> {
        val out = MutableList(9) { 0 }
        val cls = findClass(className) ?: return out
        val idx = (level.coerceIn(1, 20)) - 1
        when (cls.caster) {
            CasterType.FULL -> FULL_CASTER[idx].forEachIndexed { i, c -> out[i] = c.digitToInt() }
            CasterType.HALF -> HALF_CASTER[idx].forEachIndexed { i, c -> out[i] = c.digitToInt() }
            CasterType.PACT -> { val (count, slotLevel) = PACT[idx]; out[slotLevel - 1] = count }
            CasterType.NONE -> {}
        }
        return out
    }

    // ---------------------------------------------------------------- WEAPONS
    private fun w(name: String, dice: String, type: String, cat: String, props: String = "", vers: String = "", cost: Double = 0.0) =
        WeaponStats(name, dice, type, cat, props.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet(), vers, cost)

    val WEAPONS: List<WeaponStats> = listOf(
        // Simple melee
        w("Club", "1d4", "bludgeoning", "simple melee", "light", cost = 0.1),
        w("Dagger", "1d4", "piercing", "simple melee", "finesse,light,thrown", cost = 2.0),
        w("Greatclub", "1d8", "bludgeoning", "simple melee", "two-handed", cost = 0.2),
        w("Handaxe", "1d6", "slashing", "simple melee", "light,thrown", cost = 5.0),
        w("Javelin", "1d6", "piercing", "simple melee", "thrown", cost = 0.5),
        w("Light Hammer", "1d4", "bludgeoning", "simple melee", "light,thrown", cost = 2.0),
        w("Mace", "1d6", "bludgeoning", "simple melee", cost = 5.0),
        w("Quarterstaff", "1d6", "bludgeoning", "simple melee", "versatile", "1d8", 0.2),
        w("Sickle", "1d4", "slashing", "simple melee", "light", cost = 1.0),
        w("Spear", "1d6", "piercing", "simple melee", "thrown,versatile", "1d8", 1.0),
        // Simple ranged
        w("Light Crossbow", "1d8", "piercing", "simple ranged", "ammunition,loading,two-handed", cost = 25.0),
        w("Dart", "1d4", "piercing", "simple ranged", "finesse,thrown", cost = 0.05),
        w("Shortbow", "1d6", "piercing", "simple ranged", "ammunition,two-handed", cost = 25.0),
        w("Sling", "1d4", "bludgeoning", "simple ranged", "ammunition", cost = 0.1),
        // Martial melee
        w("Battleaxe", "1d8", "slashing", "martial melee", "versatile", "1d10", 10.0),
        w("Flail", "1d8", "bludgeoning", "martial melee", cost = 10.0),
        w("Glaive", "1d10", "slashing", "martial melee", "heavy,reach,two-handed", cost = 20.0),
        w("Greataxe", "1d12", "slashing", "martial melee", "heavy,two-handed", cost = 30.0),
        w("Greatsword", "2d6", "slashing", "martial melee", "heavy,two-handed", cost = 50.0),
        w("Halberd", "1d10", "slashing", "martial melee", "heavy,reach,two-handed", cost = 20.0),
        w("Lance", "1d12", "piercing", "martial melee", "reach,special", cost = 10.0),
        w("Longsword", "1d8", "slashing", "martial melee", "versatile", "1d10", 15.0),
        w("Maul", "2d6", "bludgeoning", "martial melee", "heavy,two-handed", cost = 10.0),
        w("Morningstar", "1d8", "piercing", "martial melee", cost = 15.0),
        w("Pike", "1d10", "piercing", "martial melee", "heavy,reach,two-handed", cost = 5.0),
        w("Rapier", "1d8", "piercing", "martial melee", "finesse", cost = 25.0),
        w("Scimitar", "1d6", "slashing", "martial melee", "finesse,light", cost = 25.0),
        w("Shortsword", "1d6", "piercing", "martial melee", "finesse,light", cost = 10.0),
        w("Trident", "1d6", "piercing", "martial melee", "thrown,versatile", "1d8", 5.0),
        w("War Pick", "1d8", "piercing", "martial melee", cost = 5.0),
        w("Warhammer", "1d8", "bludgeoning", "martial melee", "versatile", "1d10", 15.0),
        w("Whip", "1d4", "slashing", "martial melee", "finesse,reach", cost = 2.0),
        // Martial ranged
        w("Hand Crossbow", "1d6", "piercing", "martial ranged", "ammunition,light,loading", cost = 75.0),
        w("Heavy Crossbow", "1d10", "piercing", "martial ranged", "ammunition,heavy,loading,two-handed", cost = 50.0),
        w("Longbow", "1d8", "piercing", "martial ranged", "ammunition,heavy,two-handed", cost = 50.0)
    )

    fun findWeapon(name: String): WeaponStats? {
        val resolved = CampaignAliasResolver.resolveWeapon(name)
        val n = resolved.trim().lowercase()
        if (n.isEmpty()) return null
        return WEAPONS.firstOrNull { it.name.lowercase() == n }
            ?: WEAPONS.filter { n.contains(it.name.lowercase()) }.maxByOrNull { it.name.length }
    }

    // ------------------------------------------------------------------ ARMOR
    val ARMOR: List<ArmorStats> = listOf(
        ArmorStats("Padded", "light", 11, null, 0, true, 5),
        ArmorStats("Leather", "light", 11, null, 0, false, 10),
        ArmorStats("Studded Leather", "light", 12, null, 0, false, 45),
        ArmorStats("Hide", "medium", 12, 2, 0, false, 10),
        ArmorStats("Chain Shirt", "medium", 13, 2, 0, false, 50),
        ArmorStats("Scale Mail", "medium", 14, 2, 0, true, 50),
        ArmorStats("Breastplate", "medium", 14, 2, 0, false, 400),
        ArmorStats("Half Plate", "medium", 15, 2, 0, true, 750),
        ArmorStats("Ring Mail", "heavy", 14, 0, 0, true, 30),
        ArmorStats("Chain Mail", "heavy", 16, 0, 13, true, 75),
        ArmorStats("Splint", "heavy", 17, 0, 15, true, 200),
        ArmorStats("Plate", "heavy", 18, 0, 15, true, 1500)
    )
    const val SHIELD_BONUS = 2

    fun findArmor(name: String): ArmorStats? {
        val resolved = CampaignAliasResolver.resolveArmor(name)
        val n = resolved.trim().lowercase()
        if (n.isEmpty()) return null
        when (n) {
            "light" -> return ARMOR.first { it.name == "Leather" }
            "medium" -> return ARMOR.first { it.name == "Scale Mail" }
            "heavy" -> return ARMOR.first { it.name == "Chain Mail" }
        }
        return ARMOR.firstOrNull { it.name.lowercase() == n }
            ?: ARMOR.filter { n.contains(it.name.lowercase()) }.maxByOrNull { it.name.length }
    }

    /** Armor class from worn armor (null = unarmored). Applies the DEX cap for medium/heavy armor. */
    fun computeAc(armor: ArmorStats?, dexMod: Int, shield: Boolean = false): Int {
        val base = if (armor == null) 10 + dexMod else {
            val cap = armor.dexCap
            armor.baseAc + if (cap == null) dexMod else dexMod.coerceAtMost(cap)
        }
        return base + if (shield) SHIELD_BONUS else 0
    }

    /** Unarmored Defense for Barbarian (CON) and Monk (WIS). Returns null for other classes. */
    fun unarmoredDefenseAc(className: String, sheet: CharacterSheet, shield: Boolean = false): Int? {
        val extra = when (findClass(className)?.name) {
            "Barbarian" -> sheet.mod(2)
            "Monk" -> if (shield) return null else sheet.mod(4)
            else -> return null
        }
        return 10 + sheet.mod(1) + extra + if (shield) SHIELD_BONUS else 0
    }

    // ------------------------------------------------- 5E STARTING KIT & SHEET
    // Class starting equipment from the 5e Player's Handbook, used by character creation
    // and the dev launchers so a character always starts with real 5e gear and stats.
    data class StartingKit(
        val armor: String? = null,
        val shield: Boolean = false,
        val items: List<ItemEntry> = emptyList()
    )

    fun startingKitForClass(className: String): StartingKit {
        val cls = findClass(className)?.name ?: "Fighter"
        return when (cls) {
            "Barbarian" -> StartingKit(null, false, listOf(
                ItemEntry("Greataxe"), ItemEntry("Handaxe", 2), ItemEntry("Javelin", 4), ItemEntry("Explorer's Pack")
            ))
            "Bard" -> StartingKit("Leather", false, listOf(
                ItemEntry("Leather Armor"), ItemEntry("Rapier"), ItemEntry("Dagger"),
                ItemEntry("Lute"), ItemEntry("Entertainer's Pack")
            ))
            "Cleric" -> StartingKit("Scale Mail", true, listOf(
                ItemEntry("Scale Mail"), ItemEntry("Shield"), ItemEntry("Mace"),
                ItemEntry("Light Crossbow"), ItemEntry("Crossbow Bolts", 20),
                ItemEntry("Priest's Pack"), ItemEntry("Holy Symbol")
            ))
            "Druid" -> StartingKit("Leather", true, listOf(
                ItemEntry("Leather Armor"), ItemEntry("Shield"), ItemEntry("Scimitar"),
                ItemEntry("Quarterstaff"), ItemEntry("Explorer's Pack"), ItemEntry("Druidic Focus")
            ))
            "Fighter" -> StartingKit("Chain Mail", true, listOf(
                ItemEntry("Chain Mail"), ItemEntry("Shield"), ItemEntry("Longsword"),
                ItemEntry("Heavy Crossbow"), ItemEntry("Crossbow Bolts", 20), ItemEntry("Dungeoneer's Pack")
            ))
            "Monk" -> StartingKit(null, false, listOf(
                ItemEntry("Quarterstaff"), ItemEntry("Dart", 10), ItemEntry("Explorer's Pack")
            ))
            "Paladin" -> StartingKit("Chain Mail", true, listOf(
                ItemEntry("Chain Mail"), ItemEntry("Shield"), ItemEntry("Warhammer"),
                ItemEntry("Javelin", 5), ItemEntry("Priest's Pack"), ItemEntry("Holy Symbol")
            ))
            "Ranger" -> StartingKit("Leather", false, listOf(
                ItemEntry("Leather Armor"), ItemEntry("Longbow"), ItemEntry("Shortsword"),
                ItemEntry("Arrows", 20), ItemEntry("Explorer's Pack")
            ))
            "Rogue" -> StartingKit("Leather", false, listOf(
                ItemEntry("Leather Armor"), ItemEntry("Rapier"), ItemEntry("Shortbow"),
                ItemEntry("Arrows", 20), ItemEntry("Dagger", 2),
                ItemEntry("Thieves' Tools"), ItemEntry("Burglar's Pack")
            ))
            "Sorcerer" -> StartingKit(null, false, listOf(
                ItemEntry("Light Crossbow"), ItemEntry("Crossbow Bolts", 20), ItemEntry("Dagger", 2),
                ItemEntry("Arcane Focus"), ItemEntry("Dungeoneer's Pack")
            ))
            "Warlock" -> StartingKit("Leather", false, listOf(
                ItemEntry("Leather Armor"), ItemEntry("Light Crossbow"), ItemEntry("Crossbow Bolts", 20),
                ItemEntry("Dagger", 2), ItemEntry("Arcane Focus"), ItemEntry("Dungeoneer's Pack")
            ))
            "Wizard" -> StartingKit(null, false, listOf(
                ItemEntry("Quarterstaff"), ItemEntry("Dagger"), ItemEntry("Spellbook"),
                ItemEntry("Arcane Focus"), ItemEntry("Scholar's Pack")
            ))
            else -> StartingKit("Leather", false, listOf(
                ItemEntry("Leather Armor"), ItemEntry("Shortsword"), ItemEntry("Light Crossbow"),
                ItemEntry("Crossbow Bolts", 20), ItemEntry("Explorer's Pack")
            ))
        }
    }

    private fun startingInventoryForClass(className: String, skin: CampaignSkin? = null): List<ItemEntry> {
        val merged = LinkedHashMap<String, Int>()
        for (item in startingKitForClass(className).items) {
            val display = skin?.weaponNames?.get(item.name)?.takeIf { it.isNotBlank() } ?: item.name
            merged[display] = (merged[display] ?: 0) + item.qty
        }
        return merged.map { ItemEntry(it.key, it.value) }
    }

    /**
     * Builds a complete 5e character sheet from the hardcoded class, race, background,
     * weapon, armor, skill, and spell data above. Display names can use campaign-skin aliases
     * while mechanics always resolve from the base 5e race/class/background.
     */
    fun buildCharacterSheet(
        name: String,
        baseClass: String,
        baseRace: String = "Human",
        level: Int = 1,
        background: String = "",
        displayClass: String = baseClass,
        displayRace: String = baseRace,
        displayBackground: String = background,
        feats: List<String> = emptyList(),
        skin: CampaignSkin? = null,
        notes: String = "",
        faction: String = "",
        faith: String = "",
        subclass: String = ""
    ): CharacterSheet {
        val clsCanon = findClass(baseClass)?.name ?: "Fighter"
        val raceCanon = findRace(baseRace)?.name ?: baseRace.ifBlank { "Human" }
        val bgCanon = findBackground(background)?.name ?: background.trim()
        val lvl = level.coerceIn(1, 20)
        val prof = 2 + (lvl - 1) / 4
        val abilities = recommendedAbilitiesForClassAndRace(clsCanon, raceCanon)
        val mods = abilities.map { Math.floorDiv(it - 10, 2) }
        val hpMax = CharacterSheet.calculateMaxHpForLevel(clsCanon, lvl, mods[2], feats)
        val kit = startingKitForClass(clsCanon)
        val armor = kit.armor?.let { findArmor(it) }
        val baseAc = when {
            armor == null && clsCanon == "Barbarian" -> 10 + mods[1] + mods[2]
            armor == null && clsCanon == "Monk" -> 10 + mods[1] + mods[4]
            else -> computeAc(armor, mods[1], kit.shield)
        }
        val ac = (baseAc + if (feats.any { it.equals("Dual Wielder", ignoreCase = true) }) 1 else 0).coerceAtLeast(10)
        val speed = (findRace(raceCanon)?.speed ?: 30) + if (feats.any { it.equals("Mobile", ignoreCase = true) }) 10 else 0
        val expertise = when (clsCanon) {
            "Rogue" -> listOf("Stealth", "Sleight of Hand")
            "Bard" -> if (lvl >= 3) listOf("Persuasion", "Deception") else emptyList()
            else -> emptyList()
        }
        val skills = defaultSkillsForClassAndBackground(clsCanon, bgCanon).map { skillName ->
            val abMod = mods[RollEngine.SKILL_ABILITY[skillName] ?: 0]
            val mult = if (expertise.any { it.equals(skillName, ignoreCase = true) }) 2 else 1
            SkillEntry(skillName, abMod + prof * mult)
        }
        val attacks = defaultBaseWeaponsForClass(clsCanon).map { baseWeapon ->
            val displayWeapon = skin?.weaponNames?.get(baseWeapon)?.takeIf { it.isNotBlank() } ?: baseWeapon
            val weapon = findWeapon(baseWeapon)
            val abMod = weapon?.attackMod(mods[0], mods[1]) ?: mods[0]
            val dmgMod = if (abMod > 0) "+$abMod" else if (abMod < 0) "$abMod" else ""
            val dice = weapon?.dice ?: "1d6"
            val type = weapon?.damageType ?: "slashing"
            Attack(displayWeapon, abMod + prof, "$dice$dmgMod $type".trim())
        }
        val spells = defaultBaseSpellsForClassAndLevel(clsCanon, lvl).map { (baseSpell, spellLevel) ->
            val displaySpell = skin?.spellNames?.get(baseSpell)?.takeIf { it.isNotBlank() } ?: baseSpell
            SpellEntry(displaySpell, spellLevel)
        }
        val inventory = startingInventoryForClass(clsCanon, skin)
        val finalBg = displayBackground.trim().ifBlank { bgCanon }
        return CharacterSheet(
            name = name.trim().ifBlank { "Adventurer" },
            race = displayRace.trim().ifBlank { raceCanon },
            cls = displayClass.trim().ifBlank { clsCanon },
            level = lvl,
            hpMax = hpMax,
            hp = hpMax,
            ac = ac,
            speed = speed,
            abilities = abilities,
            skills = skills,
            attacks = attacks,
            slotsMax = slotsFor(clsCanon, lvl),
            spells = spells,
            inventory = inventory,
            gold = lvl * 15,
            notes = notes.trim(),
            saveProfs = CharacterSheet.classDefaultSaves(clsCanon),
            xp = DndRules.XP_THRESHOLDS.getOrElse(lvl - 1) { 0 },
            hitDiceMax = lvl,
            background = finalBg,
            feats = feats,
            faction = faction.trim(),
            faith = faith.trim(),
            subclass = subclass.trim(),
            expertiseSkills = expertise
        )
    }

    // --------------------------------------------------------------- SUBCLASSES & FEATS
    data class SubclassSpec(
        val name: String,
        val className: String,
        val summary: String,
        val featuresByLevel: Map<Int, List<ClassFeature>>
    )

    data class FeatSpec(
        val name: String,
        val summary: String
    )

    data class LevelUpChoices(
        val hpRollOverride: Int? = null,
        val chosenSubclass: String? = null,
        val asiBonuses: Map<Int, Int> = emptyMap(),
        val chosenFeat: String? = null,
        val chosenExpertise: List<String> = emptyList()
    )

    val CORE_FEATS: List<FeatSpec> = listOf(
        FeatSpec("Alert", "+5 to initiative; can't be surprised while conscious."),
        FeatSpec("Tough", "+2 max HP per character level (retroactive and future)."),
        FeatSpec("War Caster", "Advantage on CON saves to maintain spell concentration."),
        FeatSpec("Lucky", "3 luck points per long rest to reroll a d20."),
        FeatSpec("Mobile", "+10 ft speed; melee targets can't make opportunity attacks against you."),
        FeatSpec("Sharpshooter", "Ignore half/three-quarters cover and long-range disadvantage on ranged attacks."),
        FeatSpec("Great Weapon Master", "Bonus melee attack on crit or kill with heavy weapon."),
        FeatSpec("Resilient", "+1 to one ability score and proficiency in its saving throws.")
    )

    fun subclassUnlockLevel(className: String): Int {
        val c = CampaignAliasResolver.resolveClass(className).lowercase()
        return when {
            c.contains("cleric") || c.contains("sorcerer") || c.contains("warlock") -> 1
            c.contains("druid") || c.contains("wizard") -> 2
            else -> 3
        }
    }

    fun expertiseGrantCountAt(className: String, newLevel: Int): Int {
        val c = CampaignAliasResolver.resolveClass(className).lowercase()
        return when {
            c.contains("rogue") && (newLevel == 1 || newLevel == 6) -> 2
            c.contains("bard") && (newLevel == 3 || newLevel == 10) -> 2
            else -> 0
        }
    }

    val SUBCLASSES: List<SubclassSpec> = listOf(
        // Barbarian (L3)
        SubclassSpec(
            "Path of the Berserker", "Barbarian",
            "Channel untamed fury into a bonus-action Frenzy melee strike while raging.",
            mapOf(3 to listOf(f("Frenzy", "Make a bonus-action melee weapon attack while raging.")))
        ),
        SubclassSpec(
            "Path of the Totem Warrior", "Barbarian",
            "Bear totem spirit grants resistance to all damage except psychic while raging.",
            mapOf(3 to listOf(f("Totem Spirit: Bear", "While raging, resist all damage except psychic.")))
        ),
        // Bard (L3)
        SubclassSpec(
            "College of Lore", "Bard",
            "Master of wit and secrets — Cutting Words reaction and bonus skills.",
            mapOf(3 to listOf(f("Cutting Words", "Spend Bardic Inspiration as a reaction to subtract from an enemy's roll.")))
        ),
        SubclassSpec(
            "College of Valor", "Bard",
            "Skald and warrior — medium armor/shields and Combat Inspiration.",
            mapOf(3 to listOf(f("Combat Inspiration", "Inspiration die can add to weapon damage or AC as a reaction.")))
        ),
        // Cleric (L1)
        SubclassSpec(
            "Life Domain", "Cleric",
            "Supreme healer — boosted healing spells and Preserve Life Channel Divinity.",
            mapOf(
                1 to listOf(f("Disciple of Life", "Healing spells restore an extra 2 + spell level HP.")),
                2 to listOf(f("Channel Divinity: Preserve Life", "Restore 5 × level HP once per short rest."))
            )
        ),
        SubclassSpec(
            "Light Domain", "Cleric",
            "Radiant protector — Warding Flare reaction and fire domain spells.",
            mapOf(
                1 to listOf(f("Warding Flare", "Impose disadvantage on an attacker within 30 ft (WIS mod/long rest).")),
                2 to listOf(f("Channel Divinity: Radiance of the Dawn", "2d10 + level radiant damage around you (short rest)."))
            )
        ),
        // Druid (L2)
        SubclassSpec(
            "Circle of the Land", "Druid",
            "Mystic of the wild — recover expended spell slots on a short rest.",
            mapOf(2 to listOf(f("Natural Recovery", "Recover spell slots on a short rest once per long rest.")))
        ),
        SubclassSpec(
            "Circle of the Moon", "Druid",
            "Fierce shapeshifter — bonus-action Combat Wild Shape (3×level temp HP) and slot healing (1d8/slot level).",
            mapOf(2 to listOf(f("Combat Wild Shape", "Shift as a bonus action (3 × level temp HP) and spend a slot to heal 1d8 per slot level.")))
        ),
        // Fighter (L3)
        SubclassSpec(
            "Champion", "Fighter",
            "Pure martial excellence — score critical hits on a natural 19 or 20.",
            mapOf(3 to listOf(f("Improved Critical", "Weapon attacks score a critical hit on a roll of 19 or 20.")))
        ),
        SubclassSpec(
            "Battle Master", "Fighter",
            "Tactical commander — 4 Superiority Dice (d8, short rest) for Precision & Trip maneuvers.",
            mapOf(3 to listOf(f("Combat Superiority", "4d8 Superiority Dice per short rest for Precision Attack and Trip Attack.")))
        ),
        // Monk (L3)
        SubclassSpec(
            "Way of the Open Hand", "Monk",
            "Master of unarmed combat — Flurry of Blows can knock foes prone.",
            mapOf(3 to listOf(f("Open Hand Technique", "Flurry of Blows strikes can knock the target prone (DEX save).")))
        ),
        SubclassSpec(
            "Way of Shadow", "Monk",
            "Ninja of the dark — spend Ki to cloak yourself in shadow for Stealth advantage.",
            mapOf(3 to listOf(f("Shadow Arts", "Spend 2 Ki to veil yourself in darkness / Stealth advantage.")))
        ),
        // Paladin (L3)
        SubclassSpec(
            "Oath of Devotion", "Paladin",
            "Shining exemplar — Sacred Weapon adds +CHA modifier to weapon attack rolls.",
            mapOf(3 to listOf(f("Sacred Weapon", "Add CHA modifier to attack rolls for 1 minute (short rest).")))
        ),
        SubclassSpec(
            "Oath of Vengeance", "Paladin",
            "Relentless hunter — Vow of Enmity grants advantage on attacks against a foe.",
            mapOf(3 to listOf(f("Vow of Enmity", "Bonus action for advantage on attacks against a target (short rest).")))
        ),
        // Ranger (L3)
        SubclassSpec(
            "Hunter", "Ranger",
            "Deadly skirmisher — Colossus Slayer deals +1d8 extra damage once/turn to injured foes.",
            mapOf(3 to listOf(f("Colossus Slayer", "Once per turn, deal +1d8 weapon damage to a creature below its max HP.")))
        ),
        SubclassSpec(
            "Gloom Stalker", "Ranger",
            "Shadow ambusher — +WIS to initiative and an extra +1d8 strike on Round 1.",
            mapOf(3 to listOf(f("Dread Ambusher", "+WIS to initiative and +1d8 bonus damage on your first-round attack.")))
        ),
        // Rogue (L3)
        SubclassSpec(
            "Assassin", "Rogue",
            "Lethal infiltrator — advantage and automatic critical hits on Round 1 / hidden openers.",
            mapOf(3 to listOf(f("Assassinate", "Advantage on Round 1 / hidden attacks; hits on surprised or hidden openers auto-crit.")))
        ),
        SubclassSpec(
            "Thief", "Rogue",
            "Nimble opportunist — Fast Hands lets you use potions/items as a bonus action.",
            mapOf(3 to listOf(f("Fast Hands", "Use a potion, item, or object interaction as a Cunning Action bonus action.")))
        ),
        // Sorcerer (L1)
        SubclassSpec(
            "Draconic Bloodline", "Sorcerer",
            "Innate draconic resilience — +1 max HP per level and natural AC 13 + DEX.",
            mapOf(1 to listOf(f("Draconic Resilience", "+1 HP per level and unarmored AC equals 13 + DEX modifier.")))
        ),
        SubclassSpec(
            "Wild Magic", "Sorcerer",
            "Chaotic surge — Tides of Chaos grants advantage on an attack, ability check, or save.",
            mapOf(1 to listOf(f("Tides of Chaos", "Gain advantage on one attack roll, ability check, or saving throw (long rest).")))
        ),
        // Warlock (L1)
        SubclassSpec(
            "The Fiend", "Warlock",
            "Infernal resilience — gain CHA mod + level temp HP whenever you reduce a foe to 0 HP.",
            mapOf(1 to listOf(f("Dark One's Blessing", "Gain max(1, CHA mod + level) temp HP on killing a hostile creature.")))
        ),
        SubclassSpec(
            "The Great Old One", "Warlock",
            "Eldritch mind — telepathic insight and Entropic Ward reaction.",
            mapOf(1 to listOf(f("Awakened Mind", "Telepathic communication and psychic defense (Entropic Ward at L6).")))
        ),
        // Wizard (L2)
        SubclassSpec(
            "School of Evocation", "Wizard",
            "Master of elemental blasts — Empowered Evocation adds +INT mod to evocation spell damage.",
            mapOf(2 to listOf(f("Sculpt & Empower Evocation", "Protect allies from AoE blasts and add +INT mod to evocation damage.")))
        ),
        SubclassSpec(
            "School of Abjuration", "Wizard",
            "Arcane protector — Arcane Ward absorbs 2 × level + INT mod damage as temp HP.",
            mapOf(2 to listOf(f("Arcane Ward", "Manifest a protective ward granting 2 × level + INT mod temp HP (long rest).")))
        )
    )

    fun subclassesForClass(className: String): List<SubclassSpec> {
        val resolved = CampaignAliasResolver.resolveClass(className).trim()
        return SUBCLASSES.filter { it.className.equals(resolved, ignoreCase = true) }
    }

    fun findSubclass(className: String, subclassName: String): SubclassSpec? {
        if (subclassName.isBlank()) return null
        return subclassesForClass(className).firstOrNull {
            it.name.equals(subclassName.trim(), ignoreCase = true) ||
                it.name.contains(subclassName.trim(), ignoreCase = true)
        }
    }

    // --------------------------------------------------------------- LEVEL UP
    /**
     * Applies one level to the sheet with explicit player choices (HP roll/average, Subclass,
     * ASI or Feat, and Expertise), then recalculates all derived bonuses (attacks, skills, saves).
     */
    fun applyLevelUpWithChoices(
        sheet: CharacterSheet,
        choices: LevelUpChoices = LevelUpChoices()
    ): Pair<CharacterSheet, List<String>> {
        if (sheet.level >= 20) return sheet to listOf("Already level 20.")
        val cls = findClass(sheet.cls)
        val newLevel = sheet.level + 1
        val notes = mutableListOf<String>()

        // 1. Apply ASI bonuses first so a CON bump immediately increases HP!
        var newAbilities = sheet.abilities.toMutableList()
        if (newAbilities.size < 6) newAbilities = MutableList(6) { i -> sheet.abilities.getOrElse(i) { 10 } }
        val prevConMod = sheet.mod(2)
        if (choices.asiBonuses.isNotEmpty()) {
            for ((abIdx, delta) in choices.asiBonuses) {
                if (abIdx in 0..5 && delta > 0) {
                    newAbilities[abIdx] = (newAbilities[abIdx] + delta).coerceAtMost(20)
                    notes.add("${ABILITY_NAMES[abIdx]} +$delta (now ${newAbilities[abIdx]})")
                }
            }
        }
        val newConMod = Math.floorDiv(newAbilities[2] - 10, 2)
        val retroConHp = ((newConMod - prevConMod).coerceAtLeast(0)) * sheet.level

        // 2. Feat selection
        var newFeats = sheet.feats
        var newSpeed = sheet.speed
        var featHpBonus = 0
        val featName = choices.chosenFeat?.trim().orEmpty()
        if (featName.isNotBlank() && newFeats.none { it.equals(featName, ignoreCase = true) }) {
            newFeats = newFeats + featName
            notes.add("Feat: $featName")
            if (featName.equals("Tough", ignoreCase = true)) {
                featHpBonus += newLevel * 2
            } else if (featName.equals("Mobile", ignoreCase = true)) {
                newSpeed += 10
            }
        } else if (newFeats.any { it.equals("Tough", ignoreCase = true) }) {
            featHpBonus += 2
        }

        // 3. Subclass selection
        val finalSubclass = choices.chosenSubclass?.trim()?.takeIf { it.isNotBlank() } ?: sheet.subclass
        if (finalSubclass.isNotBlank() && !finalSubclass.equals(sheet.subclass, ignoreCase = true)) {
            notes.add("Subclass: $finalSubclass")
        }

        // 4. HP gain (including Draconic Resilience +1/lvl)
        val die = cls?.hitDie ?: 8
        val baseRoll = choices.hpRollOverride?.coerceIn(1, die) ?: (die / 2 + 1)
        val isDraconic = finalSubclass.equals("Draconic Bloodline", ignoreCase = true)
        val draconicBonus = if (isDraconic) {
            if (sheet.subclass.equals("Draconic Bloodline", ignoreCase = true)) 1 else newLevel
        } else 0
        val hpGain = (baseRoll + newConMod).coerceAtLeast(1) + retroConHp + featHpBonus + draconicBonus
        notes.add("HP +$hpGain")

        // 5. Draconic unarmored AC check
        val newDexMod = Math.floorDiv(newAbilities[1] - 10, 2)
        val newAc = if (isDraconic) maxOf(sheet.ac, 13 + newDexMod) else sheet.ac

        // 6. Spell slots
        val newMax = slotsFor(sheet.cls, newLevel)
        val newUsed = sheet.slotsUsed.mapIndexed { i, used -> used.coerceAtMost(newMax[i]) }
        if (newMax != sheet.slotsMax) notes.add("Spell slots updated")

        // 7. Proficiency bonus notification
        val oldProf = sheet.profBonus
        val newProf = 2 + (newLevel - 1) / 4
        if (newProf > oldProf) notes.add("Proficiency Bonus +$newProf")

        // 8. Expertise
        var newExpertise = sheet.expertiseSkills
        if (choices.chosenExpertise.isNotEmpty()) {
            val added = choices.chosenExpertise.filter { sk -> newExpertise.none { it.equals(sk, ignoreCase = true) } }
            if (added.isNotEmpty()) {
                newExpertise = newExpertise + added
                notes.add("Expertise: ${added.joinToString(", ")}")
            }
        }

        // 9. New class & subclass features
        if (cls != null) {
            cls.featuresAt(newLevel).forEach { notes.add("New feature: ${it.name}") }
        }
        findSubclass(sheet.cls, finalSubclass)?.featuresByLevel?.get(newLevel)?.forEach {
            notes.add("Subclass feature: ${it.name}")
        }

        val leveled = sheet.copy(
            level = newLevel,
            hpMax = sheet.hpMax + hpGain,
            hp = (sheet.hp + hpGain).coerceAtMost(sheet.hpMax + hpGain),
            ac = newAc,
            speed = newSpeed,
            abilities = newAbilities,
            slotsMax = newMax,
            slotsUsed = newUsed,
            hitDiceMax = newLevel,
            feats = newFeats,
            subclass = finalSubclass,
            expertiseSkills = newExpertise
        ).recalculateDerivedStats()
        return leveled to notes
    }

    /**
     * Backward-compatible zero-choice level up delegating to [applyLevelUpWithChoices].
     */
    fun levelUp(sheet: CharacterSheet): Pair<CharacterSheet, List<String>> =
        applyLevelUpWithChoices(sheet, LevelUpChoices())
}
