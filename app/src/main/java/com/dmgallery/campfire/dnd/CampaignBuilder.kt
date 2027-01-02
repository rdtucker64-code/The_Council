package com.dmgallery.campfire

import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class BuildInput(
    val name: String = "",
    val idea: String = "",
    val genres: List<String> = emptyList(),
    val length: String = "Short arc",
    val ownCharacter: Boolean = false,
    val charName: String = "",
    val charRace: String = "",
    val charClass: String = "",
    val charHp: String = "",
    val charNotes: String = "",
    val charLevel: Int = 0,
    val charBackground: String = "",
    val charFeats: List<String> = emptyList(),
    val charFaction: String = "",
    val charFaith: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name); put("idea", idea); put("genres", JSONArray(genres)); put("length", length)
        put("ownCharacter", ownCharacter); put("charName", charName); put("charRace", charRace)
        put("charClass", charClass); put("charHp", charHp); put("charNotes", charNotes)
        put("charLevel", charLevel); put("charBackground", charBackground)
        put("charFeats", JSONArray(charFeats))
        put("charFaction", charFaction); put("charFaith", charFaith)
    }

    companion object {
        fun fromJson(o: JSONObject): BuildInput {
            val g = o.optJSONArray("genres")
            val genres = ArrayList<String>()
            if (g != null) for (i in 0 until g.length()) genres.add(g.getString(i))
            val fArr = o.optJSONArray("charFeats")
            val feats = ArrayList<String>()
            if (fArr != null) for (i in 0 until fArr.length()) feats.add(fArr.optString(i))
            return BuildInput(
                name = o.optString("name"), idea = o.optString("idea"), genres = genres,
                length = o.optString("length", "Short arc"), ownCharacter = o.optBoolean("ownCharacter"),
                charName = o.optString("charName"), charRace = o.optString("charRace"),
                charClass = o.optString("charClass"), charHp = o.optString("charHp"),
                charNotes = o.optString("charNotes"),
                charLevel = o.optInt("charLevel", 0),
                charBackground = o.optString("charBackground"),
                charFeats = feats.filter { it.isNotBlank() },
                charFaction = o.optString("charFaction"),
                charFaith = o.optString("charFaith")
            )
        }
    }
}

data class RolledHeroSpec(
    val level: Int,
    val baseRace: String,
    val skinRace: String,
    val baseClass: String,
    val skinClass: String,
    val baseBackground: String,
    val skinBackground: String,
    val feats: List<String>,
    val faction: String = "",
    val faith: String = ""
)

data class BuildRound(val id: String, val label: String)

// state: 0 waiting, 1 running, 2 done, 3 failed, 4 not needed
data class BuildStep(val id: String, val label: String, val state: Int)
data class RawBlock(val kind: String, val name: String, val body: List<String>)

data class StructureValidationResult(
    val isValid: Boolean,
    val violations: List<String>
)

data class BuildPlan(
    val length: String = "Short arc",
    val structure: String = "adventure",
    val locationType: String = "mixed",
    val mainLocation: String = "",
    val factions: Boolean = false,
    val religions: Boolean = false,
    val lore: String = "brief",
    val places: Int = 5,
    val cast: Int = 6,
    val nameStyle: String = "",
    val archetype: String = "",
    val scale: String = "local area",
    val shape: String = "graph",
    val drive: String = "hidden answer",
    val clockUnit: String = "none",
    val tone: String = "serious",
    val naming: String = "real-world",
    val secretsCount: Int = 3
) {
    val knobs: CampaignKnobs
        get() = CampaignKnobs(
            scale = scale,
            shape = shape,
            drive = drive,
            clockUnit = clockUnit,
            tone = tone,
            naming = naming
        )

    val isOneShot: Boolean
        get() = length.equals("One-shot", ignoreCase = true)

    val isShortArc: Boolean
        get() = length.equals("Short arc", ignoreCase = true)

    fun defaultLevelRange(): IntRange = when {
        isOneShot -> 5..10
        isShortArc -> 3..6
        else -> 1..1
    }

    val isMystery: Boolean
        get() = archetype.equals("mystery", ignoreCase = true) ||
                structure.contains("mystery", ignoreCase = true)

    val isEscapeOrSiege: Boolean
        get() = !isMystery && (
                archetype.equals("escape_siege", ignoreCase = true) ||
                archetype.equals("escape", ignoreCase = true) ||
                archetype.equals("siege", ignoreCase = true) ||
                structure.contains("escape", ignoreCase = true) ||
                structure.contains("siege", ignoreCase = true) ||
                structure.contains("tower defense", ignoreCase = true) ||
                structure.contains("survival", ignoreCase = true)
        )

    val isDungeon: Boolean
        get() = !isMystery && !isEscapeOrSiege && (
                archetype.equals("dungeon", ignoreCase = true) ||
                structure.contains("dungeon", ignoreCase = true) ||
                locationType.equals("dungeon", ignoreCase = true)
        )

    val isOpenWorld: Boolean
        get() = !isMystery && !isEscapeOrSiege && !isDungeon && !length.equals("One-shot", ignoreCase = true) && (
                length.equals("Open world", ignoreCase = true) ||
                archetype.equals("open-world", ignoreCase = true) ||
                archetype.equals("open_world", ignoreCase = true) ||
                structure.contains("sandbox", ignoreCase = true) ||
                (length.startsWith("Long", ignoreCase = true) && (
                    structure.contains("journey", ignoreCase = true) ||
                    structure.contains("political intrigue", ignoreCase = true) ||
                    structure.contains("sandbox", ignoreCase = true)
                ))
        )

    fun toJson(): JSONObject = JSONObject().apply {
        put("length", length); put("structure", structure); put("locationType", locationType)
        put("mainLocation", mainLocation); put("factions", factions); put("religions", religions); put("lore", lore)
        put("places", places); put("cast", cast); put("nameStyle", nameStyle)
        put("archetype", archetype)
        put("scale", scale); put("shape", shape); put("drive", drive)
        put("clockUnit", clockUnit); put("tone", tone); put("naming", naming)
        put("secretsCount", secretsCount)
    }

    companion object {
        fun fromJson(o: JSONObject?): BuildPlan =
            if (o == null) BuildPlan() else BuildPlan(
                length = o.optString("length", "Short arc"),
                structure = o.optString("structure", "adventure"),
                locationType = o.optString("locationType", "mixed"),
                mainLocation = o.optString("mainLocation"),
                factions = o.optBoolean("factions"),
                religions = o.optBoolean("religions", !o.optString("length", "Short arc").equals("One-shot", ignoreCase = true)),
                lore = o.optString("lore", "brief"),
                places = o.optInt("places", 5),
                cast = o.optInt("cast", 6),
                nameStyle = o.optString("nameStyle"),
                archetype = o.optString("archetype", ""),
                scale = o.optString("scale", "local area"),
                shape = o.optString("shape", "graph"),
                drive = o.optString("drive", "hidden answer"),
                clockUnit = o.optString("clockUnit", "none"),
                tone = o.optString("tone", "serious"),
                naming = o.optString("naming", "real-world"),
                secretsCount = o.optInt("secretsCount", 3)
            )
    }
}

fun CampaignEntity.awaitingCharacterCreation(): Boolean {
    if (buildState.isBlank()) return false
    return try { JSONObject(buildState).optBoolean("awaitingCharacterCreation", false) } catch (t: Throwable) { false }
}

fun CampaignEntity.buildIncomplete(): Boolean {
    if (buildState.isBlank()) return false
    return try { !JSONObject(buildState).optBoolean("complete", false) } catch (t: Throwable) { false }
}

object BuilderPrompts {
    private const val BASE = "You are the lead designer of a tabletop role-playing campaign. "

    const val NO_GATES_RULES =
            " DESIGN RULES — MULTI-ROUTE PROGRESSION:\n" +
            "- Every required step offers at least 2 distinct routes (from: search, talk, skill, item).\n" +
            "- NPCs may ask for a trade or supply cost for extra help while keeping basic mechanics (such as how an elevator, door, radio, or generator works) and at least one route forward open.\n" +
            "- Cap SECRET blocks at 3, each supported by at least 2 CLUE blocks, as optional twists that enrich rather than block the main story.\n"

    private const val UNIQUE_SURNAME_RULE =
            "Give every unrelated character a distinct surname or moniker (sharing a family name only for related family members). "

    private const val STYLE_TAIL =
            "Use the MAIN LOCATION exactly as written whenever you mention it. Keep every field to one or two sentences, write plain text with no markdown formatting (**bold**, *italics*, or # headers), and output only the requested blocks."

    fun style(p: BuildPlan = BuildPlan(), skin: CampaignSkin? = null): String {
        val skinStyle = skin?.nameStyleSummary().orEmpty().ifBlank { p.nameStyle.trim() }
        val styleCue = if (skinStyle.isNotBlank()) " ($skinStyle)" else ""
        val namingRule = when (p.naming.trim().lowercase()) {
            "epithet" ->
                "Name people and places following the SKIN NAME STYLE$styleCue: give memorable characters colorful nicknames, epithets, ranks, or monikers fitting the setting alongside grounded names. "
            "themed" ->
                "Name people and places following the SKIN NAME STYLE$styleCue: use evocative, setting-native themed names that unmistakably belong to this world. "
            else ->
                "Name people and places following the SKIN NAME STYLE$styleCue: give characters distinct, easy-to-read names rooted in the setting's culture and era. "
        }
        return " Be concrete, specific and original. $namingRule$UNIQUE_SURNAME_RULE$STYLE_TAIL"
    }

    private const val UNIQUE = " Pick fresh names outside NAMES SO FAR."

    const val CLASSIFY_PREMISE = BASE +
            "Classify the campaign request into one of four archetypes:\n" +
            "- escape_siege: tower defense, tower escape, siege survival, holding out for rescue/extraction, surviving waves, or escaping a lockdown/facility.\n" +
            "- mystery: murder mystery, detective case, whodunit, or crime investigation.\n" +
            "- dungeon: dungeon crawl, crypt, labyrinth, vault delve, or subterranean ruin exploration.\n" +
            "- open-world: open-world sandbox, regional exploration, or freeform wanderer campaign.\n" +
            "Output exactly these labeled lines and nothing else:\n" +
            "Archetype: <escape_siege, mystery, dungeon, or open-world>\n" +
            "Reason: <1 short sentence>"

    const val BRIEF = BASE + "Turn the request into a design brief. If the request is vague or empty, make confident creative choices and invent something original. " +
            "Scale everything to the request and the campaign length, and do not add elements the story does not need. " +
            "Output exactly these labeled lines and nothing else:\n" +
            "Title: <campaign name>\n" +
            "Archetype: <escape_siege, mystery, open-world, dungeon, or adventure>\n" +
            "Genre: <genre>\n" +
            "Tone: <tone>\n" +
            "Setting: <where and when, 1 or 2 sentences>\n" +
            "Main location: <the single most important place, with its proper name>\n" +
            "Location type: <building interior, town, wilderness, dungeon, or mixed>\n" +
            "Structure: <escape_siege, investigation, dungeon crawl, journey, political intrigue, war, heist, or sandbox>\n" +
            "Scale: <one site, local area, or region. One site is a single building, ship or vehicle. Local area is a town or district. Region is many separate places such as planets, kingdoms or islands>\n" +
            "Shape: <chain, hub, or graph. Chain is places in a line, such as floors of a tower or stages of a journey. Hub is one central place with places around it. Graph is anything else>\n" +
            "Drive: <hidden answer, threat clock, job board, or faction war. Hidden answer is a mystery with a culprit or secret to uncover. Threat clock is a danger arriving on a schedule whether or not the player acts. Job board is a series of separate paid tasks. Faction war is groups fighting for control>\n" +
            "Clock unit: <turns, days, per-job deadlines, or none>\n" +
            "Tone: <serious, light, or absurd>\n" +
            "Naming: <real-world, themed, or epithet. Use epithet for pirates, outlaws, gangs, or crews who go by colorful nicknames and epithets; use themed for strong genre settings (high fantasy, sci-fi, cyberpunk, mythic, toys, animals, or machines); use real-world for grounded everyday settings>\n" +
            "Factions: <yes or no. Open-world and regional campaigns ALWAYS say yes. Say no ONLY for a tight single-site murder mystery, siege/escape, or dungeon>\n" +
            "Lore: <none, brief, or full. One-shots, sieges, and small settings need none. Only long campaigns in large worlds need full>\n" +
            "Place count: <a number from 4 to 7: how many locations or floors this story needs>\n" +
            "Cast size: <a number from 4 to 8: how many named NPCs this story needs>\n" +
            "Themes: <3 themes>\n" +
            "Conflict: <the central problem, 1 or 2 sentences>\n" +
            "Avoid: <things that should not appear>\n" +
            "Premise: <2 or 3 sentences that make a player want to begin>"

    fun skinPrompt(
        baseClasses: List<String> = DndRules.BASE_CLASSES,
        baseWeapons: List<String> = DndRules.BASE_WEAPONS,
        baseSpells: List<String> = DndRules.BASE_SPELLS,
        enemyRoles: List<String> = EnemyTemplates.ROLES,
        baseBackgrounds: List<String> = DndRules.BASE_BACKGROUNDS
    ): String =
        "You are the lead designer of a tabletop role-playing campaign. Using the brief, write the SKIN: the setting's words for game things. You only choose names. You never change rules, numbers or dice.\n" +
        "Output exactly these labeled lines and nothing else:\n" +
        "Species: <4 to 6 playable kinds of characters for this setting, 1 to 3 words each, separated by semicolons>\n" +
        "Class names: <for each base class write base=Setting Name, separated by semicolons. Base classes: ${baseClasses.joinToString("; ")}>\n" +
        "Background names: <for each base background write base=Setting Name, separated by semicolons. Base backgrounds: ${baseBackgrounds.joinToString("; ")}>\n" +
        "Weapon names: <for each base weapon write base=Setting Name, separated by semicolons. Base weapons: ${baseWeapons.joinToString("; ")}>\n" +
        "Spell names: <for each base spell write base=Setting Name, separated by semicolons. If the setting has no magic, name them as gadgets, tools, tricks or abilities that fit. Base spells: ${baseSpells.joinToString("; ")}>\n" +
        "Armor names: Light=<name>; Medium=<name>; Heavy=<name>; Shield=<name>\n" +
        "Enemy names: <for each role write role=Name; Name; Name, 2 or 3 names that fit this story's enemies. Roles: ${enemyRoles.joinToString("; ")}>\n" +
        "Name tradition: <cultural, historical, or genre naming tradition fitting the brief's setting and tone>\n" +
        "Epithet policy: <how characters use nicknames, epithets, or titles in this world — e.g. pirates/outlaws using colorful epithets and sea nicknames, sci-fi using callsigns, or plain names>\n" +
        "Shop types: <3 setting-fitting local shop or vendor types separated by semicolons>\n" +
        "Currency: <singular and plural, for example credit and credits>\n" +
        "Rules: Every species, class, weapon, spell, armor, enemy, and currency name is 1 to 3 words, plain and easy to say, with no dice or numbers. Use each base item exactly once, written exactly as given on the left of =. Match the setting and tone. Do not reuse names of people or places from the brief. If the setting is ordinary fantasy, write each base name unchanged."

    fun world(p: BuildPlan, skin: CampaignSkin? = null): String {
        val building = p.locationType == "building" || p.isEscapeOrSiege
        val lore = when (p.lore) {
            "none" -> "Do not write any LORE blocks."
            "brief" -> "Then write exactly one block, LORE: <title> followed by 2 to 4 sentences about the history that matters most to this story."
            else -> "Then write exactly three blocks, each LORE: <title> followed by 2 to 4 sentences, covering the world's history, how power, magic or technology works, and daily life or culture."
        }
        return BASE + "Using the brief and SETTING SKIN, write the setting. Output OVERVIEW: followed by one paragraph of 80 to 120 words describing " +
                (if (building) "the place and the situation as the player first experiences it" else "the world as a newcomer first experiences it") +
                ". $lore Use plain text, no lists or markdown." + style(p, skin)
    }

    fun factions(p: BuildPlan = BuildPlan(), skin: CampaignSkin? = null): String = BASE + "Design 2 to 4 factions that want different things and conflict with each other. " +
            "Output each one in exactly this form:\nFACTION: <name>\nGoal: <what they want>\nLeader: <a named person and a short description>\n" +
            "Methods: <how they pursue it>\nResources: <what they have>\n" +
            "Progress: <0/4 — starting stage of their campaign toward their goal>\n" +
            "Threshold event: <the major world-state change triggered when this faction completes its goal>\n" +
            "DM only: <a secret the faction hides>" + style(p, skin) + UNIQUE

    fun isHighFantasySetting(briefText: String, p: BuildPlan = BuildPlan()): Boolean {
        val bt = briefText.lowercase()
        if (bt.contains("high fantasy") || bt.contains("dark fantasy") || bt.contains("epic fantasy") || bt.contains("mythic")) return true
        val isGrounded = bt.contains("western") || bt.contains("real-world") || bt.contains("real world") ||
                bt.contains("modern") || bt.contains("noir") || bt.contains("historical") || bt.contains("cowboy") ||
                bt.contains("cyberpunk") || bt.contains("space opera") || bt.contains("sci-fi") || bt.contains("post-apocalyptic")
        if (isGrounded) return false
        return bt.contains("fantasy") || bt.contains("magic") || bt.contains("gods") || bt.contains("demons")
    }

    fun religions(p: BuildPlan = BuildPlan(), briefText: String = ""): String {
        val highFantasy = isHighFantasySetting(briefText, p)
        val divineRule = if (highFantasy) {
            "DIVINE INTERACTION (HIGH FANTASY): Gods, celestials, avatars, and demons are real forces in this world and can actively intervene, grant miracles or omens, and appear."
        } else {
            "DIVINE INTERACTION (GROUNDED SETTING): Faiths, churches, and cults operate through human institutions, believers, politics, and rituals rather than physical divine appearances."
        }
        return BASE + "Design 3 to 4 religions or faiths reskinned to fit this campaign setting and tone. " +
                "Include both large established churches or faiths that have many followers and are well known, AND small cult sects who worship lesser-known or even forgotten gods or entities. " +
                "$divineRule " +
                "Output each one in exactly this form:\n" +
                "RELIGION: <name reskinned to the setting>\n" +
                "Scale: <Established Church / Major Faith OR Small Cult / Forgotten Sect>\n" +
                "Deity or Focus: <what god, forgotten entity, creed, or force they worship/revere>\n" +
                "Followers: <who follows them and how widespread they are>\n" +
                "Tenets: <their core beliefs and rituals>\n" +
                "Divine Interaction: <in high fantasy: how their deity or demon manifests or intervenes; in real-world/grounded settings: strictly human belief and social influence with no supernatural appearances>\n" +
                "Leader or Shrine: <a named leader or key sanctuary>\n" +
                "DM only: <a hidden agenda, schism, or dark secret of this faith or cult>" + style(p) + UNIQUE
    }

    fun places(p: BuildPlan): String {
        val main = p.mainLocation.ifBlank { "the main location" }
        val scaleShapeRule = " Scale is ${p.scale} and shape is ${p.shape}. Chain: each place connects only to the one before and the one after it. Hub: one central place connects to all the others, which connect only to it. Graph: connect places sensibly, with 2 or 3 links each. \"Connected to\" may only name places in this list."
        val placeForm = "\nPLACE: <name>\nDescription: <what it looks like and what is in it>\n" +
                "Connected to: <rooms or places it links to>\n" +
                "Points of interest: <2 or 3 things here a player could examine. For each write what it leads to: a clue, an item, a way forward, a danger, or nothing>\n" +
                "DM only: <something hidden, or a clue, here>"
        if (p.isEscapeOrSiege) {
            return BASE + "Design ${p.places} locations inside $main arranged as a linear location chain from the starting holdout to the extraction point (for example: Floor 1 Barricaded Lobby -> Mezzanine Triage Clinic -> Service Elevator & Stairwell -> Comms Control Floor -> Rooftop Helipad). " +
                    "In 'Connected to' list the previous and next floor/area in the linear chain, plus at least 2 ways to move forward (e.g. stairwell, service shaft, maintenance bypass, or freight lift) so no single door or NPC can ever block progress." +
                    scaleShapeRule +
                    " Output each one in exactly this form:\nPLACE: <name>\nDescription: <what it looks like, defensive features, and the 2+ routes forward>\n" +
                    "Connected to: <adjacent locations in the linear chain>\n" +
                    "Points of interest: <2 or 3 things here a player could examine. For each write what it leads to: a clue, an item, a way forward, a danger, or nothing>\n" +
                    "DM only: <a supply cache, hazard, or clue here>" + style(p) + UNIQUE
        }
        if (p.isOpenWorld) {
            val placeCount = p.places.coerceIn(3, 5)
            return BASE + "Design $placeCount major regional locations in and around $main (such as the starting settlement, 1 or 2 neighboring outposts or districts, and key regional landmarks). " +
                    "Focus on major regional locations—individual shops, taverns, and local buildings are generated on demand when the player visits settlements. " +
                    scaleShapeRule +
                    " Output each one in exactly this form:\nPLACE: <name>\nDescription: <what it looks like and key regional features>\n" +
                    "Connected to: <adjacent major locations>\n" +
                    "Points of interest: <2 or 3 things here a player could examine or visit>\n" +
                    "DM only: <a secret, discovery, or regional thread here>" + style(p) + UNIQUE
        }
        val what = when (p.locationType) {
            "building" -> "Design ${p.places} distinct rooms or areas inside $main. Use real room types such as a kitchen, dining hall, study, library, bedroom, " +
                    "cellar, boiler room or attic, each with a plain, evocative name. Mix public rooms, private rooms and service areas, and include at least two connected paths to key rooms. " +
                    "In 'Connected to' list the rooms it opens onto, so the layout makes sense. Every location must be inside the building."
            "town" -> "Design ${p.places} locations inside $main: buildings, streets or districts the player can visit."
            "wilderness" -> "Design ${p.places} distinct locations in the wilderness surrounding $main, connected by trails or rivers."
            "dungeon" -> "Design ${p.places} distinct chambers or levels in the dungeon $main, ensuring each chamber has at least 2 routes forward (such as a main passage and a side vent, mechanism, or key)."
            else -> "Design ${p.places} locations in and around $main."
        }
        return BASE + what + scaleShapeRule + " Output each one in exactly this form:" + placeForm + style(p) + UNIQUE
    }

    const val HERO_SKIN_LINE =
        "SKIN: choose Race only from Species and Class only from Class names, written exactly as given. Choose weapons from Weapon names and spells from Spell names. The app sets all attack numbers, so write only each weapon's name and your best guess at its numbers. "

    private fun heroForm(currencyPlural: String = "coins"): String =
        "CHARACTER:\nName: <name>\nRace: <race from SKIN Species>\n" +
        "Class: <class from SKIN Class names>\n" +
        "Level: 1\nHP: <number>\nAC: <number>\nSpeed: <number, usually 30>\nSaves: <2 proficient saving throws, for example STR, CON>\n" +
        "Abilities: STR 10, DEX 14, CON 12, INT 10, WIS 13, CHA 8 (use 15, 14, 13, 12, 10, 8 assigned to suit the class)\n" +
        "Skills: <3 or 4 proficient skills with modifiers, for example Stealth +4, Perception +3>\n" +
        "Attacks: <1 to 3 weapons from SKIN Weapon names with +bonus and damage>\n" +
        "Spells: <up to 4 from SKIN Spell names, each as name (level), or none>\n" +
        "Spell slots: <only if class uses spells/abilities: slot count e.g. 2. Otherwise none>\n" +
        "Inventory: <short setting-appropriate list with quantities>\n" +
        "Currency: <starting amount of $currencyPlural>\nFaction: <faction name from FACTIONS, or none>\nFaith: <religion name from RELIGIONS, or none>\nBackground: <1 or 2 sentences>\nPersonality: <1 sentence>\nGoal: <one personal goal>"

    val HERO: String
        get() = BASE + "You are creating the player character: a level 1 hero who fits the setting and has a believable reason to be at the starting location when the story begins. " +
            "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. " +
            "If no name was chosen, follow the SETTING SKIN Name style and never reuse a name from NAMES SO FAR. " +
            HERO_SKIN_LINE +
            "Output plain text (no markdown) in exactly this form:\n${heroForm()}"

    fun hero(p: BuildPlan, hasPlayerCanon: Boolean = false, skin: CampaignSkin? = null): String {
        val currencyPlural = skin?.currencyPlural?.takeIf { it.isNotBlank() } ?: "coins"
        val form = heroForm(currencyPlural)
        val nameInstruction = when (p.naming.trim().lowercase()) {
            "epithet" -> "If no name was chosen, pick a vivid setting-fitting name or epithet following SETTING SKIN Name style and never reuse a name from NAMES SO FAR. "
            "themed" -> "If no name was chosen, pick a fitting themed name following SETTING SKIN Name style and never reuse a name from NAMES SO FAR. "
            else -> "If no name was chosen, follow the SETTING SKIN Name style and never reuse a name from NAMES SO FAR. "
        }
        if (p.isOpenWorld) {
            val personDesc = if (hasPlayerCanon) "a level 1 person" else "an ordinary level 1 person"
            val tieInInstruction = if (hasPlayerCanon) {
                "Honor the Player Character / Tie-In established in CAMPAIGN CANON verbatim, grounding them in the starting location. "
            } else {
                "Give them a practical trade, a modest personal want (a boat, a debt paid, a better job), and an ordinary everyday starting life. "
            }
            return BASE + "You are creating the player character: $personDesc who fits the setting and has an everyday reason to be at the starting location (lives, works, or just arrived there). " +
                    tieInInstruction +
                    "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. " +
                    nameInstruction +
                    HERO_SKIN_LINE +
                    "Output plain text (no markdown) in exactly this form:\n$form"
        }
        return BASE + "You are creating the player character: a level 1 hero who fits the setting and has a believable reason to be at the starting location when the story begins. " +
                "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. " +
                nameInstruction +
                HERO_SKIN_LINE +
                "Output plain text (no markdown) in exactly this form:\n$form"
    }

    fun npcs(p: BuildPlan): String {
        val form = "NPC: <name>\nRole: <job or relationship>\n" +
                (if (p.factions) "Faction: <faction name or none>\n" else "") +
                (if (p.religions) "Faith: <religion name or none>\n" else "") +
                (if (p.isOneShot) "Companion: <yes for 1 or 2 allied companions who travel and fight with the player, otherwise no>\nCombat help: <how they assist in combat>\nExploration help: <how they spot clues, bypass hazards, or push the story forward>\n" else "") +
                "Found at: <place name>\nPersonality: <how they act>\nVoice: <their speaking tone and speech patterns>\nPublic want: <everyday public goal they openly state>\nMotivation: <what they really want or fear right now>\n" +
                (if (p.isMystery) "Alibi: <what they claim they were doing>\n" else "") +
                "Knows: <useful facts or operational info they share willingly>\n" +
                "Stats: <short stat line, for example: Level 1 commoner, HP 6, AC 10, fists +1>\nDM only: <their real secret>"
        return when {
            p.isMystery -> {
                BASE + "Design the cast of a murder mystery: exactly ${p.cast} named NPCs. One is the VICTIM (Role includes the word victim, Status: dead, found at the place where the body lies). " +
                        "The others are suspects and witnesses who were all present, each with a reason to want the victim gone or to hide something. " +
                        "Leave the killer undecided for now, and tie each NPC to a place from the list. " +
                        "Output each one in exactly this form (add a Status line for the victim only):\n$form" +
                        style(p) + UNIQUE
            }
            p.isEscapeOrSiege -> {
                BASE + "Design ${p.cast} named survivor NPCs tied to places from the list. " +
                        "Survivors cooperate by default and freely share basic operational facts (how elevators, doors, generators, or radios work); conflict comes from dwindling supplies and at most one covert saboteur. " +
                        "Output each one in exactly this form:\n$form" +
                        NO_GATES_RULES + style(p) + UNIQUE
            }
            p.isOneShot -> {
                BASE + "Design ${p.cast} named NPCs for this high-momentum Level 5 to 10 One-Shot campaign. " +
                        "Include 1 or 2 allied companions (Role includes 'Companion', Companion: yes) who accompany the player, fight alongside them in leveled combats (scaled to Level 5-7), and help in exploration by spotting hazards and suggesting routes. " +
                        "Make the remaining NPCs key quest drivers or the main antagonist, using active dialogue and choices to propel the plot forward. " +
                        "Output each one in exactly this form:\n$form" +
                        NO_GATES_RULES + style(p) + UNIQUE
            }
            p.isOpenWorld -> {
                val castCount = p.cast.coerceIn(3, 5)
                BASE + "Design $castCount major characters for this open world: key figures such as faction contacts, regional leaders, or prominent quest-givers. " +
                        "Focus on major regional figures—local shopkeepers, barkeeps, and townspeople are generated on demand when the player visits settlements. Tie every major NPC to a place from the list" +
                        (if (p.factions) " and to a faction." else ".") +
                        " Output each one in exactly this form:\n$form" + NO_GATES_RULES + style(p)
            }
            else -> {
                BASE + "Design ${p.cast} named NPCs, including at least two ordinary people the player can meet early. Tie every NPC to a place from the list" +
                        (if (p.factions) " and to a faction. Include each faction's leader using their exact name, and give every other NPC a fresh name outside NAMES SO FAR" else ". Give every NPC a fresh name outside NAMES SO FAR") +
                        ". NPCs should actively offer leads, react to player choices, and help keep quests moving forward. " +
                        "Output each one in exactly this form:\n$form" + NO_GATES_RULES + style(p)
            }
        }
    }

    fun story(p: BuildPlan, skin: CampaignSkin? = null): String {
        val currencyPlural = skin?.currencyPlural?.takeIf { it.isNotBlank() }
            ?: CampaignAliasResolver.getActiveSkin()?.currencyPlural?.takeIf { it.isNotBlank() }
            ?: "currency"
        val common = BASE + "You are plotting the backbone of the campaign. Using everything provided (including SETTING SKIN), write the plot. Use only names from the lists. " +
                "The PLAYER CHARACTER is the hero the user plays. Never treat them as an NPC, and never give the player a task that involves talking to themselves. " +
                "Use NPCs (and companions in one-shots) along with meaningful player choices to actively push quests and the storyline forward—NPCs should offer leads, react to choices, and prevent dead ends. " +
                "Length guide: One-shot is a tight story of about 3 sessions, Short arc is about 8 sessions, Long campaign is a large story with a big finale. " +
                NO_GATES_RULES
        val clueInstructions = "Then 2 or 3 blocks (MAXIMUM 3 secrets) like:\n" +
                "SECRET: <short title>\nTruth: <the hidden fact; optional complication, never required to progress>\nRevealed by: <at least 2 routes from search, talk, skill, or item>\n\n" +
                "Then 6 blocks (at least 2 clues pointing to EACH secret, using different routes) like:\n" +
                "CLUE: <short title>\nClue: <concrete fact or item the player discovers>\nFound at: <place or NPC name from the lists>\nRoute: <search, talk, skill, or item>\nPoints to: <exact secret title>\n\n"
        val questForm = "QUEST: <title>\nStatus: active\nGoal: <the first task the player is given>\n" +
                "Player objective: <vague player-facing goal without naming culprits or secrets>\n" +
                "Steps: <3 to 5 steps in order, separated by semicolons, each naming a place or NPC from the lists>\n" +
                "Routes: <two ways to do the first step, separated by semicolons>\n" +
                "Reward: <XP and $currencyPlural, or an item>\n" +
                "Deadline: <only for job-board jobs, in the campaign's clock unit, otherwise none>\n" +
                "Next: <the first concrete step with at least 2 ways to approach it, naming a place or NPC from the lists>\n\n"
        val tail = if (p.drive.equals("job board", ignoreCase = true)) {
            "Then 3 JOB blocks (first active, others offered) like:\n" +
            "JOB: <title>\nStatus: <active for the first job, offered for the others>\nGoal: <what this paid contract requires>\n" +
            "Player objective: <vague player-facing goal without naming culprits or secrets>\n" +
            "Giver: <NPC name from the lists>\nTarget place: <place name from the lists>\n" +
            "Steps: <3 to 5 steps in order, separated by semicolons, each naming a place or NPC from the lists>\n" +
            "Routes: <two ways to do the first step, separated by semicolons>\n" +
            "Reward: <XP and $currencyPlural, or an item>\n" +
            "Deadline: <in ${p.clockUnit.ifBlank { "days" }}, for example 3 days>\n" +
            "Next: <the first concrete step with at least 2 ways to approach it>\n\n" +
            "Keep every field to one or two sentences. Output plain text only (no markdown)."
        } else {
            "Then 3 QUEST blocks (1 active Main Quest + 2 offered Side Quests tied to specific NPCs and places) like:\n" + questForm +
            "Keep every field to one or two sentences. Output plain text only (no markdown)."
        }

        if (p.isEscapeOrSiege) {
            val sampleMinion = CampaignAliasResolver.defaultMinionName()
            return common + "This is an escape or siege survival campaign. Floors/areas form a linear location chain leading to extraction, the rescue ETA is a countdown clock measured in TURNS (never days), and every time the clock advances a stage, an enemy wave triggers. Survivors cooperate by default; conflict comes from supply scarcity and at most one hidden saboteur (whose twist is NEVER required to operate elevators/doors or reach the roof). " +
                    "Output these blocks:\n" +
                    "ESCAPE STATE:\n" +
                    "Objective: <reach the final location and hold out until extraction arrives>\n" +
                    "Location chain: <Floor/Area 1 -> Floor/Area 2 -> ... -> Extraction Zone, using exact place names in linear order>\n" +
                    "Clock: <5 stages counted in turns (not days), separated by semicolons, where each stage advance triggers a wave: Stage 1 (Turn 0): Perimeter breached; Stage 2 (Turn 3): First wave hits lower floor [WAVE]; Stage 3 (Turn 6): Barricades buckle and second wave surges [WAVE]; Stage 4 (Turn 9): Enemies breach upper access [WAVE]; Stage 5 (Turn 12): Extraction arrives amid final wave [WAVE]>\n" +
                    "Current stage: <Stage 1 (Turn 0): initial breach description>\n" +
                    "Turn counter: 0\n" +
                    "Turns per stage: 3\n" +
                    "Wave enemy: <setting-fitting enemy and count triggered per stage, e.g. $sampleMinion x2>\n" +
                    "Scarcity: <what supplies are running low: ammo, medkits, battery power, barricades>\n" +
                    "Saboteur: <optional saboteur twist or none; never blocks main progression>\n" +
                    "Routes: <for each floor transition, list at least 2 routes (search, talk, skill, item) so no single check or NPC blocks progress>\n\n" +
                    clueInstructions + tail
        }

        if (p.isOpenWorld) {
            return common + "This is an open-world sandbox campaign featuring an ordinary grounded adventurer living or working in the region. " +
                    "Output these blocks:\n" +
                    "WORLD STATE:\nThreat: <the major threat or tension in the region, written as background events already happening that locals talk about in rumors, independent of the player.>\n" +
                    "Clock: <5 to 7 stages that advance over time whether or not the player acts, separated by semicolons>\n" +
                    "Current stage: <Stage 1: current initial background stage description>\n\n" +
                    "LOCAL HOOKS:\n<4 to 5 small, local problems in or near the starting location, each solvable by an ordinary level 1 character: a missing animal, a debt, a feud, a broken bridge, a stolen shipment. At least two have no connection to the main threat; one or two have a faint, discoverable thread to it, and nobody says so.>\n\n" +
                    "THREADS:\n<how the main threat could eventually touch the player: through a character the player befriends, a job they take, or something they find. Written as 'if the player does X, then Y becomes available', never as events that happen to them.>\n\n" +
                    clueInstructions + tail
        }

        if (p.isMystery) {
            return common + "This is a murder mystery. Decide the full solution now and state it definitively, with no 'maybe' or 'potentially'. " +
                    "The killer must be one of the listed NPCs, not the victim. Output these blocks:\n" +
                    "ARC:\nHook: <how the player character is drawn into the case>\nVictim: <name, cause of death, where and when found>\nKiller: <one NPC name>\n" +
                    "Motive: <why>\nMethod: <how it was done, in 2 sentences>\nTimeline: <4 to 6 key moments with times, separated by semicolons>\n" +
                    "Red herrings: <2 or 3 misleading leads>\nFinale: <what happens when the player confronts the killer>\nCurrent beat: <what the player should do first>\n\n" +
                    "Then 2 or 3 blocks (MAXIMUM 3 secrets) like:\nSECRET: <short title>\nTruth: <a hidden fact that complicates the case>\nRevealed by: <at least 2 routes from search, talk, skill, or item>\n\n" +
                    "Then 6 to 8 blocks (at least 2 clues per secret) like:\nCLUE: <short title>\nClue: <what the player finds or learns>\nFound at: <place or NPC name>\nRoute: <search, talk, skill, or item>\nPoints to: <the killer, a red herring, or a secret title>\n\n" + tail
        }

        if (p.isDungeon) {
            return common + "This is a dungeon delve campaign. Every chamber or obstacle must have at least 2 distinct routes (search, talk, skill, or item) so a failed check never dead-ends the delve. " +
                    "Output these blocks:\n" +
                    "ARC:\nHook: <why the player enters the dungeon>\nFirst act: <entry levels and initial hazards, with 2+ routes>\nSecond act: <deeper chambers and guardian challenges, with 2+ routes>\nThird act: <the sanctum and final objective>\nVillain plan: <what lurks in the depths>\nTwist: <optional discovery, never required to progress>\nFinale: <the climax in the inner sanctum>\n" +
                    "Current beat: <what the player's first steps should lead to>\n\n" +
                    clueInstructions + tail
        }

        if (p.isOneShot) {
            val sampleMinion = CampaignAliasResolver.defaultMinionName()
            return common + "This is a high-momentum One-Shot campaign (for a Level 5 to 10 hero). " +
                    "One-shot campaigns MUST feature a series of leveled combats and high-stakes encounters with explicit rewards or punishments that lead directly toward the finished storyline finale. " +
                    "Allied companions from NPCS should actively fight alongside the player in combats and help keep exploration and story momentum moving forward through player choices and NPC leads. " +
                    "Output these blocks:\n" +
                    "ARC:\nHook: <the urgent crisis that launches the one-shot>\nFirst act: <opening leveled encounter and initial breakthrough>\nSecond act: <escalating mid-point combat or gauntlet challenge>\nThird act: <the final boss confrontation and resolution>\nVillain plan: <what the main antagonist is doing right now>\nTwist: <optional complication, never required to progress>\nFinale: <the climactic battle and finished storyline>\n" +
                    "Current beat: <what the player's first steps and encounter lead to>\n\n" +
                    "Then 3 or 4 leveled ENCOUNTER blocks (escalating in challenge for Level 5-10 toward the finale) like:\n" +
                    "ENCOUNTER: <short title>\nLocation: <place name from the lists>\nEnemies: <setting-fitting enemy from SKIN Enemy names and count, e.g. $sampleMinion x3, scaled for Level 5-10>\nDifficulty: <Medium, Hard, or Deadly Boss>\nTrigger: <what initiates this combat or encounter, involving an NPC lead or player choice>\nReward: <concrete reward on victory: XP, currency, healing/consumable item, or tactical advantage for the finale>\nPunishment: <concrete punishment on defeat, retreat, or failed check: HP loss, lost supply, condition, or reinforced finale>\nLeads to: <how winning or surviving this encounter advances directly toward the finished storyline>\n\n" +
                    clueInstructions +
                    "Then 1 active Main QUEST block whose steps lead through the leveled encounters, companions, and NPCs to finish the storyline:\n" + questForm +
                    "Keep every field to one or two sentences. Output only the blocks."
        }

        return common + "Output these blocks:\n" +
                "ARC:\nHook: <the event that pulls the player character in>\nFirst act: <...>\nSecond act: <...>\nThird act: <...>\nVillain plan: <...>\nTwist: <optional twist, never required for progress>\nFinale: <...>\n" +
                "Current beat: <what the player's first steps should lead to>\n\n" +
                clueInstructions + tail
    }

    const val OPENING = BASE + "You are now the Dungeon Master opening the campaign for one player. Using the material provided (including SETTING SKIN), write the first scene. " +
            "The player knows nothing about this world except what their character would know, so the opening must orient them. Write plain prose with NO markdown (**bold**, *italics*, or # headers). Output exactly:\n" +
            "SCENE:\nLocation: <where>\nPresent: <the player character and anyone else there>\nTime: <time of day>\nSituation: <1 or 2 sentences>\n" +
            "NARRATION:\n<Write 180 to 250 words in second person, speaking to the player, in three parts with no labels. " +
            "Part 1, about 80 words: who the character is and why they are here right now, using their background and goal, the event from STORY HOOK that set things in motion, and what is at stake, all as the character would know it. " +
            "Part 2, about 90 words: the place as the player sees it right now, in plain concrete description. Name at most two NPCs, and the first time you name one, say in a few words who they are and what they are to the player. Only mention places from PLACES, and say what each one is. " +
            "Part 3: end on a natural moment of tension, then give 3 concrete numbered choices (1., 2., 3.) the player can take right here with the people and places present.> " +
            "Keep DM-only notes and hidden twists private, briefly explain any unfamiliar order, faction, god, or law in context, and stick to names from the material."

    fun opening(p: BuildPlan): String {
        if (p.isOpenWorld) {
            return BASE + "You are now the Dungeon Master opening an open-world sandbox campaign for one player. Using the material provided (including SETTING SKIN), write the first scene. " +
                    "Start with an ordinary grounded moment in the starting location: a place, a few locals, a small problem or errand, and one subtle background rumor. Write plain prose with NO markdown (**bold**, *italics*, or # headers). Output exactly:\n" +
                    "SCENE:\nLocation: <where>\nPresent: <the player character and anyone else there>\nTime: <time of day>\nSituation: <1 or 2 sentences>\n" +
                    "NARRATION:\n<Write 180 to 250 words in second person, speaking to the player, in three parts with no labels. " +
                    "Part 1, about 80 words: who the character is and why they are here right now doing an ordinary task or errand, using their background and goal, and a background rumor. " +
                    "Part 2, about 90 words: the place as the player sees it right now, in plain concrete description. Name at most two NPCs, and the first time you name one, say in a few words who they are and what they are to the player. Only mention places from PLACES, and say what each one is. " +
                    "Part 3: end on an inviting moment, then give 3 concrete numbered choices (1., 2., 3.) the player can take right here with the people and places present.> " +
                    "Keep DM-only notes, hidden twists, and the overarching regional threat private, briefly explain any unfamiliar order, faction, god, or law in context, and stick to names from the material."
        }
        return OPENING
    }
}

val ROUNDS = listOf(
    BuildRound("classify", "Classify premise"),
    BuildRound("brief", "Design brief"),
    BuildRound("skin", "Setting skin"),
    BuildRound("world", "World overview"),
    BuildRound("factions", "Factions and leaders"),
    BuildRound("religions", "Religions and faiths"),
    BuildRound("places", "Locations and rooms"),
    BuildRound("npcs", "NPCs and relationships"),
    BuildRound("story", "Story, secrets and clues"),
    BuildRound("hero", "Player character"),
    BuildRound("opening", "Opening scene")
)

class CampaignBuilder(
    private val dao: KbEntryDao? = null,
    private val campaignDao: CampaignDao,
    private val storyRepository: StoryRepository? = null,
    private val legacySaveCharacter: (suspend (CharacterEntity) -> Unit)? = null,
    private val relationDao: RelationDao? = null,
    private val call: suspend (system: String, input: String, settings: GenSettings) -> String,
    private val onStep: (String, Int) -> Unit
) {
    var job: kotlinx.coroutines.Job? = null
    private val stagedNotes = ArrayList<KbEntryEntity>()

    sealed class BuildResumability {
        data object Complete : BuildResumability()
        data class Resumable(
            val completedCount: Int,
            val totalCount: Int,
            val nextStepLabel: String
        ) : BuildResumability()
        data class LegacyUnresumable(val reason: String) : BuildResumability()
    }

    companion object {
        private val NOTE_PRODUCING_ROUNDS = setOf("world", "factions", "religions", "places", "npcs", "story", "hero")

        /**
         * Classifies whether an unfinished campaign checkpoint can safely resume from saved
         * `stagedNotes` / `buildState` JSON, or is a legacy pre-Phase-2 build lacking stagedNotes.
         */
        fun assessResumability(campaign: CampaignEntity): BuildResumability {
            if (!campaign.buildIncomplete()) return BuildResumability.Complete
            val raw = campaign.buildState.trim()
            if (raw.isBlank()) return BuildResumability.Complete
            val state = runCatching { JSONObject(raw) }.getOrNull()
                ?: return BuildResumability.LegacyUnresumable("Saved build progress data could not be read.")
            if (state.optBoolean("complete", false)) return BuildResumability.Complete

            val done = HashSet<String>()
            val skipped = HashSet<String>()
            state.optJSONArray("done")?.let { arr ->
                for (i in 0 until arr.length()) done.add(arr.optString(i))
            }
            state.optJSONArray("skipped")?.let { arr ->
                for (i in 0 until arr.length()) skipped.add(arr.optString(i))
            }
            if (done.isNotEmpty() && !state.has("input")) {
                return BuildResumability.LegacyUnresumable("Missing original build inputs; restart from scratch or discard.")
            }
            if ("brief" in done && (state.optString("brief").isBlank() || !state.has("plan"))) {
                return BuildResumability.LegacyUnresumable("Design brief checkpoint is missing; restart or discard.")
            }
            if ("skin" in done && !state.has("skin") && campaign.skinJson.isBlank()) {
                return BuildResumability.LegacyUnresumable("Setting skin checkpoint is missing; restart or discard.")
            }
            val completedNoteRounds = done.filter { it in NOTE_PRODUCING_ROUNDS && it !in skipped }
            if (completedNoteRounds.isNotEmpty()) {
                val staged = state.optJSONArray("stagedNotes")
                if (staged == null || staged.length() == 0) {
                    return BuildResumability.LegacyUnresumable(
                        "This older unfinished build was saved before checkpoint notes existed and cannot resume safely."
                    )
                }
            }
            val nextRound = ROUNDS.firstOrNull { it.id !in done }
            val nextLabel = nextRound?.label ?: "Opening scene"
            return BuildResumability.Resumable(
                completedCount = done.size.coerceAtMost(ROUNDS.size),
                totalCount = ROUNDS.size,
                nextStepLabel = nextLabel
            )
        }
        private val header = Regex("^(OVERVIEW|ESCAPE STATE|WORLD STATE|LOCAL HOOKS|THREADS|LORE|FACTION|RELIGION|PLACE|NPC|ARC|ENCOUNTER|SECRET|CLUE|QUEST|JOB|CHARACTER|SCENE|NARRATION)\\*?\\s*:\\s*\\*?(.*)$", RegexOption.IGNORE_CASE)
        private val named = setOf("LORE", "FACTION", "RELIGION", "PLACE", "NPC", "ENCOUNTER", "SECRET", "CLUE", "QUEST", "JOB")

        private val ESCAPE_SIEGE_KEYWORDS = Regex(
            "\\b(zombie|zombies|horde|hordes|siege|tower defense|tower escape|escape|escaping|skyscraper|helicopter|evacuat\\w*|barricad\\w*|hold out|outbreak|infected|apocalypse|last stand|quarantine|bunker|defenses broken|survive until|extraction|overrun)\\b",
            RegexOption.IGNORE_CASE
        )
        private val MYSTERY_KEYWORDS = Regex(
            "\\b(murder\\w*|mystery|mysteries|whodunit|detective|alibi|alibis|suspect\\w*|crime scene|homicide|investigat\\w*)\\b",
            RegexOption.IGNORE_CASE
        )
        private val DUNGEON_KEYWORDS = Regex(
            "\\b(dungeon\\w*|labyrinth\\w*|catacomb\\w*|crypt\\w*|tomb\\w*|underdark|delv\\w*|subterranean)\\b",
            RegexOption.IGNORE_CASE
        )
        private val OPEN_WORLD_KEYWORDS = Regex(
            "\\b(open world|open-world|sandbox|freeform|wanderer|roam the)\\b",
            RegexOption.IGNORE_CASE
        )

        val FORBIDDEN_GATE_REGEX = Regex(
            "\\b(demands|only if|must pass a check|must pass an? [a-z]+ check|will only reveal|refuses to [a-z ]+ unless|only way to|cannot proceed unless|blocks the only)\\b",
            RegexOption.IGNORE_CASE
        )

        /**
         * Classifies a campaign premise into: "escape_siege", "mystery", "dungeon", "open-world", or "adventure".
         */
        fun classifyPremise(
            idea: String,
            genres: List<String> = emptyList(),
            briefFields: Map<String, String> = emptyMap(),
            length: String = "Short arc"
        ): String {
            val lf = briefFields.mapKeys { it.key.lowercase() }
            val explicitArch = lf["archetype"].orEmpty().trim().lowercase()
            val structure = lf["structure"].orEmpty().trim().lowercase()
            val locType = lf["location type"].orEmpty().trim().lowercase()
            val combinedText = listOf(
                idea,
                genres.joinToString(" "),
                explicitArch,
                structure,
                lf["conflict"].orEmpty(),
                lf["premise"].orEmpty()
            ).joinToString(" ")

            // 1. Strong Escape / Siege match
            if (ESCAPE_SIEGE_KEYWORDS.containsMatchIn(idea) ||
                genres.any { ESCAPE_SIEGE_KEYWORDS.containsMatchIn(it) } ||
                explicitArch.contains("escape") || explicitArch.contains("siege") ||
                structure.contains("escape") || structure.contains("siege") ||
                ESCAPE_SIEGE_KEYWORDS.containsMatchIn(combinedText)
            ) {
                return "escape_siege"
            }

            // 2. Mystery match
            if (genres.any { it.contains("mystery", ignoreCase = true) } ||
                explicitArch == "mystery" ||
                structure.contains("mystery") ||
                MYSTERY_KEYWORDS.containsMatchIn(idea)
            ) {
                return "mystery"
            }

            // 3. Dungeon match
            if (explicitArch == "dungeon" ||
                structure.contains("dungeon") ||
                locType.contains("dungeon") ||
                DUNGEON_KEYWORDS.containsMatchIn(idea) ||
                genres.any { DUNGEON_KEYWORDS.containsMatchIn(it) }
            ) {
                return "dungeon"
            }

            // 4. Open-World match
            val oneShot = length.equals("One-shot", ignoreCase = true)
            val openWorldLength = length.equals("Open world", ignoreCase = true)
            val long = length.startsWith("Long", ignoreCase = true)
            if (!oneShot && (
                    openWorldLength ||
                    explicitArch == "open-world" || explicitArch == "open_world" ||
                    structure.contains("sandbox") ||
                    OPEN_WORLD_KEYWORDS.containsMatchIn(idea) ||
                    (long && (structure.contains("journey") || structure.contains("political intrigue")))
                )
            ) {
                return "open-world"
            }

            if (structure.contains("investigation")) return "mystery"

            return "adventure"
        }

        /**
         * Validates story blocks after generation for:
         * - Forbidden gate patterns ("demands", "only if", "must pass a check", etc.)
         * - Secret count <= 3
         * - Each secret reachable by >= 2 clues
         * - At least 2 distinct routes across clues/steps
         */
        fun validateStoryStructure(blocks: List<RawBlock>, plan: BuildPlan = BuildPlan()): StructureValidationResult {
            val violations = mutableListOf<String>()

            // 1. Check forbidden gate patterns in key blocks
            for (b in blocks) {
                for (line in b.body) {
                    val m = FORBIDDEN_GATE_REGEX.find(line)
                    if (m != null) {
                        violations.add("Forbidden gate pattern '${m.value}' in ${b.kind} '${b.name}': $line")
                    }
                }
            }

            // 2. Check secret cap (<= plan.secretsCount)
            val secrets = blocks.filter { it.kind == "SECRET" && it.name.isNotBlank() }
            if (secrets.size > plan.secretsCount) {
                violations.add("Too many secrets (${secrets.size}); maximum allowed is ${plan.secretsCount}.")
            }

            // 3. Check each secret is reachable by at least 2 clues
            val clues = blocks.filter { it.kind == "CLUE" && it.name.isNotBlank() }
            for (sec in secrets.take(3)) {
                val secTitle = sec.name.trim().lowercase()
                val matchingClues = clues.count { c ->
                    val pts = c.body.firstOrNull { it.startsWith("Points to:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim()?.lowercase().orEmpty()
                    pts.isNotBlank() && (pts.contains(secTitle) || secTitle.contains(pts))
                }
                if (matchingClues < 2) {
                    violations.add("Secret '${sec.name}' has only $matchingClues clue(s) pointing to it; needs at least 2.")
                }
            }

            // 4. Check route diversity (at least 2 distinct routes)
            if (clues.isNotEmpty()) {
                val routes = clues.map { c ->
                    val rawRoute = c.body.firstOrNull { it.startsWith("Route:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim().orEmpty()
                    val loc = c.body.firstOrNull { it.startsWith("Found at:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim().orEmpty()
                    val txt = c.body.firstOrNull { it.startsWith("Clue:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim().orEmpty()
                    ClueTracker.normalizeRoute(rawRoute, loc, txt)
                }.toSet()
                if (routes.size < 2) {
                    violations.add("Clues only use route(s) $routes; at least 2 distinct routes (search, talk, skill, item) are required.")
                }
            }

            // 5. Escape clock check
            if (plan.isEscapeOrSiege) {
                val esc = blocks.firstOrNull { it.kind == "ESCAPE STATE" || it.kind == "WORLD STATE" || it.kind == "ARC" }
                val clockLine = esc?.body?.firstOrNull { it.startsWith("Clock:", ignoreCase = true) }.orEmpty()
                if (clockLine.contains("Day ", ignoreCase = true) && !clockLine.contains("Turn", ignoreCase = true)) {
                    violations.add("Escape clock must be counted in turns, not days.")
                }
            }

            return StructureValidationResult(violations.isEmpty(), violations)
        }

        /**
         * Strips forbidden gate phrases from lines, caps secrets at 3, and ensures every secret has
         * at least 2 clues with distinct routes.
         */
        fun stripAndRepairStoryBlocks(
            blocks: List<RawBlock>,
            placeNames: List<String> = emptyList(),
            npcNames: List<String> = emptyList()
        ): List<RawBlock> {
            val progressionKeys = setOf("revealed by", "routes", "next")
            val sanitizedBlocks = blocks.map { b ->
                val cleanedBody = b.body.mapNotNull { line ->
                    val key = line.substringBefore(':', "").trim().lowercase()
                    if (key !in progressionKeys) {
                        // Preserve ordinary lore fields (Truth, Goal, DM only text, Description, etc.)
                        line
                    } else if (!FORBIDDEN_GATE_REGEX.containsMatchIn(line)) {
                        line
                    } else {
                        val origKey = line.substringBefore(':', "").trim()
                        val value = line.substringAfter(':', "").trim()
                        if (origKey.equals("Revealed by", ignoreCase = true) || origKey.equals("Routes", ignoreCase = true)) {
                            "$origKey: Multiple routes available (search, talk, skill, or item)"
                        } else if (origKey.equals("Next", ignoreCase = true)) {
                            "$origKey: Search the area, talk with allies, or use a tool/skill to advance"
                        } else if (origKey.isNotBlank() && value.isNotBlank()) {
                            val cleanedVal = value
                                .replace(Regex("\\bdemands\\b[^.;]*", RegexOption.IGNORE_CASE), "insists on a trade or favor for")
                                .replace(Regex("\\bonly if\\b[^.;]*", RegexOption.IGNORE_CASE), "through investigation or dialogue")
                                .replace(Regex("\\bmust pass an? [a-z]*\\s*check\\b[^.;]*", RegexOption.IGNORE_CASE), "via search, talk, skill, or item")
                                .replace(Regex("\\bwill only reveal\\b[^.;]*", RegexOption.IGNORE_CASE), "can be learned")
                                .replace(Regex("\\brefuses to [a-z ]+ unless\\b[^.;]*", RegexOption.IGNORE_CASE), "drives a hard bargain before helping, though other routes exist")
                                .replace(Regex("\\bonly way to\\b[^.;]*", RegexOption.IGNORE_CASE), "one way to")
                                .replace(Regex("\\bcannot proceed unless\\b[^.;]*", RegexOption.IGNORE_CASE), "can proceed by multiple routes")
                                .trim()
                            if (cleanedVal.isBlank()) null else "$origKey: $cleanedVal"
                        } else {
                            null
                        }
                    }
                }
                RawBlock(b.kind, b.name, cleanedBody)
            }

            val nonSecretNonClue = sanitizedBlocks.filter { it.kind != "SECRET" && it.kind != "CLUE" }
            val keptSecrets = sanitizedBlocks.filter { it.kind == "SECRET" && it.name.isNotBlank() }.take(3)
            val existingClues = sanitizedBlocks.filter { it.kind == "CLUE" && it.name.isNotBlank() }.toMutableList()

            // Ensure every clue has a normalized Route line
            val normalizedClues = existingClues.mapIndexed { idx, c ->
                val hasRoute = c.body.any { it.startsWith("Route:", ignoreCase = true) }
                val loc = c.body.firstOrNull { it.startsWith("Found at:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
                val txt = c.body.firstOrNull { it.startsWith("Clue:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
                val inferred = ClueTracker.normalizeRoute("", loc, txt)
                val finalRoute = if (idx == 1 && inferred == "search") "talk" else inferred
                if (hasRoute) c else RawBlock(c.kind, c.name, c.body + "Route: $finalRoute")
            }

            val quests = nonSecretNonClue.filter { it.kind == "QUEST" || it.kind == "JOB" }
            val beforeQuests = nonSecretNonClue.filter { it.kind != "QUEST" && it.kind != "JOB" }
            return beforeQuests + keptSecrets + normalizedClues + quests
        }

        fun parseBlocks(raw: String): List<RawBlock> {
            val out = ArrayList<RawBlock>()
            var kind: String? = null
            var name = ""
            var body = ArrayList<String>()
            for (rawLine in raw.replace("```", "").lines()) {
                val line = rawLine.replace("**", "").trim().trimStart('#', '-', '•', '*', ' ')
                if (line.isEmpty()) continue
                val h = header.find(line)
                if (h != null) {
                    val rawMatchedKind = h.groupValues[1].trim()
                    val upperKind = rawMatchedKind.uppercase(java.util.Locale.ROOT)
                    val isNpcOrCharFactionField = (kind == "NPC" || kind == "CHARACTER") &&
                        upperKind == "FACTION" && rawMatchedKind != "FACTION"
                    val isClueDescriptionField = kind == "CLUE" && upperKind == "CLUE" &&
                        rawMatchedKind != "CLUE" && body.none { it.startsWith("Clue:", ignoreCase = true) }
                    if (isNpcOrCharFactionField || isClueDescriptionField) {
                        body.add(line)
                        continue
                    }
                    val k0 = kind
                    if (k0 != null) out.add(RawBlock(k0, name, body))
                    val newKind = upperKind
                    val rest = h.groupValues[2].trim().trim('"', '[', ']', '<', '>').trim()
                    kind = newKind
                    body = ArrayList()
                    if (newKind in named) name = rest.take(50) else { name = ""; if (rest.isNotEmpty()) body.add(rest) }
                    continue
                }
                if (kind != null) body.add(line)
            }
            val k1 = kind
            if (k1 != null) out.add(RawBlock(k1, name, body))
            return out
        }

        private val RELATION_KEYWORDS = setOf(
            "brother", "sister", "father", "mother", "son", "daughter", "wife", "husband",
            "spouse", "cousin", "uncle", "aunt", "nephew", "niece", "relative", "family",
            "related", "twin", "parent", "child", "ancestor", "descendant"
        )

        private val ALTERNATIVE_SURNAMES = listOf(
            "Yilmaz", "Demir", "Celik", "Sahin", "Ozturk", "Aydin", "Ozkan", "Arslan", "Dogan", "Koc",
            "Jansen", "De Jong", "Bakker", "Smit", "Meijer", "De Cruz", "Visser", "Vos", "Mulder", "Schipper",
            "Novak", "Kovacs", "Dvorak", "Horvat", "Nagy", "Molnar", "Szabo", "Cerny", "Varga", "Toth",
            "Evans", "Morgan", "Hughes", "Griffiths", "Davies", "Owen", "Jenkins", "Reid", "Campbell", "Stewart",
            "Lindqvist", "Berg", "Nygard", "Hansen", "Lund", "Strom", "Holm", "Solberg", "Dahl", "Eriksen"
        )

        private val MULTI_WORD_PREFIXES = setOf(
            "de", "le", "la", "van", "von", "del", "della", "st.", "st", "dos", "das", "da", "di", "du", "bin", "ibn", "al", "san", "santa"
        )

        fun extractSurname(fullName: String): String? {
            val clean = fullName.substringBefore('(').substringBefore(',').trim()
            val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.size >= 2) {
                val lastWord = words.last().trim()
                if (lastWord.length > 1 && lastWord.all { it.isLetter() || it == '\'' || it == '-' }) {
                    if (words.size >= 3) {
                        val secondToLast = words[words.size - 2].trim().lowercase()
                        val thirdToLast = words[words.size - 3].trim().lowercase()
                        if (thirdToLast in MULTI_WORD_PREFIXES && secondToLast in MULTI_WORD_PREFIXES) {
                            return "${words[words.size - 3]} ${words[words.size - 2]} $lastWord"
                        }
                    }
                    if (words.size >= 2) {
                        val secondToLast = words[words.size - 2].trim().lowercase()
                        if (secondToLast in MULTI_WORD_PREFIXES) {
                            return "${words[words.size - 2]} $lastWord"
                        }
                    }
                    return lastWord
                }
            }
            return null
        }

        fun isExplicitlyRelated(b: RawBlock): Boolean {
            val text = (b.name + " " + b.body.joinToString(" ")).lowercase()
            return RELATION_KEYWORDS.any { text.contains(it) }
        }

        private fun replaceWord(text: String, targetWord: String, replacement: String): String {
            if (targetWord.isBlank()) return text
            val regex = Regex("\\b${Regex.escape(targetWord)}\\b", RegexOption.IGNORE_CASE)
            return regex.replace(text, replacement)
        }

        fun deduplicateSurnames(blocks: List<RawBlock>, existingNames: List<String>): List<RawBlock> {
            val usedSurnames = mutableSetOf<String>()
            for (eName in existingNames) {
                extractSurname(eName)?.let { usedSurnames.add(it.lowercase()) }
            }

            var altIndex = 0

            return blocks.map { b ->
                if (b.kind != "NPC" && b.kind != "FACTION" && b.kind != "CHARACTER") return@map b

                val currentSurname = extractSurname(b.name) ?: return@map b
                val lowerSurname = currentSurname.lowercase()

                if (usedSurnames.contains(lowerSurname) && !isExplicitlyRelated(b)) {
                    var newSurname = ""
                    while (altIndex < ALTERNATIVE_SURNAMES.size) {
                        val candidate = ALTERNATIVE_SURNAMES[altIndex++]
                        if (!usedSurnames.contains(candidate.lowercase())) {
                            newSurname = candidate
                            break
                        }
                    }
                    if (newSurname.isEmpty()) {
                        newSurname = currentSurname + "son"
                    }

                    usedSurnames.add(newSurname.lowercase())

                    val oldName = b.name
                    val newName = replaceWord(oldName, currentSurname, newSurname)

                    val newBody = b.body.map { line ->
                        replaceWord(replaceWord(line, oldName, newName), currentSurname, newSurname)
                    }

                    RawBlock(b.kind, newName, newBody)
                } else {
                    usedSurnames.add(lowerSurname)
                    b
                }
            }
        }

        fun rollRandomHeroChoices(
            plan: BuildPlan,
            skin: CampaignSkin = CampaignSkin.defaultFantasy(),
            rng: kotlin.random.Random = kotlin.random.Random.Default,
            factionNames: List<String> = emptyList(),
            religionNames: List<String> = emptyList()
        ): RolledHeroSpec {
            val lvlRange = plan.defaultLevelRange()
            val level = if (lvlRange.first == lvlRange.last) lvlRange.first else rng.nextInt(lvlRange.first, lvlRange.last + 1)

            val raceOptions = skin.raceOptionsWithBase()
            val (baseRace, skinRace, _) = raceOptions[rng.nextInt(raceOptions.size)]

            val classOptions = skin.classOptionsWithBase()
            val (baseClass, skinClass, _) = classOptions[rng.nextInt(classOptions.size)]

            val bgOptions = skin.backgroundOptionsWithBase()
            val (baseBg, skinBg, _) = bgOptions[rng.nextInt(bgOptions.size)]

            val featCount = DndData.featCountForClassAndLevel(baseClass, level)
            val feats = DndData.rollRandomFeatsForClass(baseClass, featCount, rng).map { it.name }

            val factionTieClasses = setOf("Fighter", "Rogue", "Ranger", "Bard", "Wizard")
            val factionTieBgs = setOf("Soldier", "Noble", "Criminal", "Folk Hero", "Urchin")
            val chosenFaction = if (factionNames.isNotEmpty()) {
                val strongFit = baseClass in factionTieClasses || baseBg in factionTieBgs
                if (strongFit || rng.nextFloat() < 0.75f) factionNames[rng.nextInt(factionNames.size)] else ""
            } else ""

            val faithTieClasses = setOf("Cleric", "Paladin", "Monk", "Druid", "Warlock")
            val faithTieBgs = setOf("Acolyte", "Sage")
            val chosenFaith = if (religionNames.isNotEmpty()) {
                val strongFit = baseClass in faithTieClasses || baseBg in faithTieBgs
                if (strongFit || rng.nextFloat() < 0.6f) religionNames[rng.nextInt(religionNames.size)] else ""
            } else ""

            return RolledHeroSpec(
                level = level,
                baseRace = baseRace,
                skinRace = skinRace,
                baseClass = baseClass,
                skinClass = skinClass,
                baseBackground = baseBg,
                skinBackground = skinBg,
                feats = feats,
                faction = chosenFaction,
                faith = chosenFaith
            )
        }

        fun sanitizeHeroBlock(b: RawBlock, briefText: String, skin: CampaignSkin? = null): RawBlock {
            if (skin != null) {
                val newBody = b.body.map { line ->
                    var updated = line
                    val lower = line.lowercase()
                    if (lower.startsWith("race:")) {
                        val currentRace = line.substringAfter(':').trim()
                        if (skin.species.isNotEmpty() && skin.species.none { it.equals(currentRace, ignoreCase = true) }) {
                            updated = "Race: ${skin.species.first()}"
                        }
                    } else if (lower.startsWith("class:")) {
                        val currentClass = line.substringAfter(':').trim()
                        val validClasses = skin.classNames.values.toList()
                        if (validClasses.isNotEmpty() && validClasses.none { it.equals(currentClass, ignoreCase = true) }) {
                            val mapped = skin.classNames.entries.firstOrNull { it.key.equals(currentClass, ignoreCase = true) }?.value
                                ?: validClasses.first()
                            updated = "Class: $mapped"
                        }
                    } else if (lower.startsWith("attacks:")) {
                        for ((baseW, skinW) in skin.weaponNames) {
                            if (!baseW.equals(skinW, ignoreCase = true)) {
                                updated = updated.replace(Regex("\\b${Regex.escape(baseW)}\\b", RegexOption.IGNORE_CASE), skinW)
                            }
                        }
                    } else if (lower.startsWith("spells:")) {
                        for ((baseS, skinS) in skin.spellNames) {
                            if (!baseS.equals(skinS, ignoreCase = true)) {
                                updated = updated.replace(Regex("\\b${Regex.escape(baseS)}\\b", RegexOption.IGNORE_CASE), skinS)
                            }
                        }
                    }
                    updated
                }
                return RawBlock(b.kind, b.name, newBody)
            }

            val bt = briefText.lowercase()
            val isRealWorld = bt.contains("western") || bt.contains("real-world") || bt.contains("real world") ||
                    bt.contains("modern") || bt.contains("noir") || bt.contains("historical") || bt.contains("cowboy") ||
                    bt.contains("zombie") || bt.contains("skyscraper") || bt.contains("apocalypse")

            if (!isRealWorld) return b

            val newBody = b.body.map { line ->
                var updated = line
                val lower = line.lowercase()

                if (lower.startsWith("race:")) {
                    val currentRace = line.substringAfter(':').trim()
                    if (!currentRace.lowercase().contains("human")) {
                        updated = "Race: Human"
                    }
                }

                if (lower.startsWith("class:")) {
                    val currentClass = line.substringAfter(':').trim().lowercase()
                    if (currentClass.contains("wizard") || currentClass.contains("sorcerer")) {
                        updated = "Class: Specialist"
                    } else if (currentClass.contains("cleric") || currentClass.contains("druid")) {
                        updated = "Class: Medic"
                    }
                }

                if (lower.startsWith("attacks:")) {
                    updated = updated
                        .replace("Light Crossbow", "Colt Revolver", ignoreCase = true)
                        .replace("Heavy Crossbow", "Shotgun", ignoreCase = true)
                        .replace("Longbow", "Winchester Rifle", ignoreCase = true)
                        .replace("Shortbow", "Carbine Rifle", ignoreCase = true)
                        .replace("Shortsword", "Bowie Knife", ignoreCase = true)
                }

                if (lower.startsWith("spells:")) {
                    updated = updated
                        .replace("Cure Wounds", "First Aid Kit", ignoreCase = true)
                        .replace("Healing Word", "Bandage", ignoreCase = true)
                        .replace("Fire Bolt", "Flare Shot", ignoreCase = true)
                        .replace("Shield", "Tactical Cover", ignoreCase = true)
                        .replace("Magic Missile", "Targeted Burst", ignoreCase = true)
                }

                updated
            }

            return RawBlock(b.kind, b.name, newBody)
        }
    }

    private fun serializeStagedNotes(): JSONArray = JSONArray().apply {
        stagedNotes.forEach { n ->
            put(
                JSONObject().apply {
                    put("id", n.id)
                    put("kbId", n.kbId)
                    put("topic", n.topic)
                    put("title", n.title)
                    put("content", n.content)
                    put("pinned", n.pinned)
                    put("data", n.data)
                }
            )
        }
    }

    private fun restoreStagedNotes(state: JSONObject) {
        stagedNotes.clear()
        val arr = state.optJSONArray("stagedNotes") ?: return
        val now = System.currentTimeMillis()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            stagedNotes.add(
                KbEntryEntity(
                    id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    kbId = o.optString("kbId"),
                    topic = o.optString("topic"),
                    title = o.optString("title"),
                    content = o.optString("content"),
                    pinned = o.optBoolean("pinned", false),
                    createdAt = now,
                    updatedAt = now,
                    data = o.optString("data")
                )
            )
        }
    }

    private suspend fun persist(campaignId: String, state: JSONObject, includeStaged: Boolean = true) {
        val c = campaignDao.getById(campaignId) ?: return
        if (includeStaged && stagedNotes.isNotEmpty()) {
            state.put("stagedNotes", serializeStagedNotes())
        } else if (!includeStaged) {
            state.remove("stagedNotes")
        }
        val canonObj = state.optJSONObject("canon")
        val canonStr = if (canonObj != null && CampaignCanon.fromJson(canonObj).hasContent()) {
            canonObj.toString()
        } else {
            c.canonJson
        }
        val skinObj = state.optJSONObject("skin") ?: state.optJSONObject("plan")?.optJSONObject("skin")
        val skinStr = skinObj?.toString() ?: c.skinJson
        campaignDao.save(
            c.copy(
                buildState = state.toString(),
                canonJson = canonStr,
                skinJson = skinStr,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun run(campaignId: String) {
        val kbId = campaignKbId(campaignId)
        val camp = campaignDao.getById(campaignId) ?: throw IllegalStateException("Campaign not found.")
        val state = JSONObject(camp.buildState.ifBlank { "{}" })
        restoreStagedNotes(state)
        // Defect 6: restore skin/alias resolver when resuming past the "skin" round (even after process restart)
        CampaignAliasResolver.loadFromCampaign(camp)
        val input = BuildInput.fromJson(state.optJSONObject("input") ?: JSONObject())
        val done = HashSet<String>()
        val skipped = HashSet<String>()
        state.optJSONArray("done")?.let { for (i in 0 until it.length()) done.add(it.getString(i)) }
        state.optJSONArray("skipped")?.let { for (i in 0 until it.length()) skipped.add(it.getString(i)) }

        for (round in ROUNDS) {
            if (round.id in done) { onStep(round.id, if (round.id in skipped) 4 else 2); continue }
            val plan = BuildPlan.fromJson(state.optJSONObject("plan"))

            if (round.id == "factions" && state.has("plan") && !plan.factions) {
                skipped.add(round.id)
                done.add(round.id)
                state.put("skipped", JSONArray(skipped.toList()))
                state.put("done", JSONArray(done.toList()))
                persist(campaignId, state)
                onStep(round.id, 4)
                continue
            }

            if (round.id == "religions" && state.has("plan") && !plan.religions) {
                skipped.add(round.id)
                done.add(round.id)
                state.put("skipped", JSONArray(skipped.toList()))
                state.put("done", JSONArray(done.toList()))
                persist(campaignId, state)
                onStep(round.id, 4)
                continue
            }

            if (round.id == "hero" && input.ownCharacter && input.charName.isBlank()) {
                state.put("awaitingCharacterCreation", true)
                persist(campaignId, state)
                onStep(round.id, 0)
                return
            }

            onStep(round.id, 1)
            try {
                when (round.id) {
                    "classify" -> roundClassify(state, input)
                    "brief" -> roundBrief(campaignId, state, input)
                    "skin" -> roundSkin(campaignId, state, plan)
                    "world" -> roundWorld(kbId, state, plan)
                    "factions" -> roundFactions(kbId, state, plan)
                    "religions" -> roundReligions(kbId, state, plan)
                    "places" -> roundPlaces(kbId, state, plan)
                    "npcs" -> roundNpcs(kbId, state, plan)
                    "story" -> roundStory(kbId, state, plan, input)
                    "hero" -> {
                        state.remove("awaitingCharacterCreation")
                        roundHero(campaignId, kbId, state, plan, input)
                    }
                    "opening" -> {
                        storyRepository?.materializeCampaignFromNotes(campaignId, stagedNotes.toList())
                        storyRepository?.commitOpeningState(
                            campaignId = campaignId,
                            preferredLocationName = plan.mainLocation,
                            allowActiveQuest = !plan.isOpenWorld
                        )
                        roundOpening(campaignId, kbId, state, plan)
                    }
                }
                done.add(round.id)
                state.put("done", JSONArray(done.toList()))
                persist(campaignId, state)
                onStep(round.id, 2)
            } catch (t: Throwable) {
                onStep(round.id, if (t is CancellationException) 0 else 3)
                throw t
            }
        }
        // If opening was already done on an earlier resumed run, ensure Room entities are materialized
        if ("opening" !in done || storyRepository?.getState(campaignId) == null) {
            val fallbackPlan = BuildPlan.fromJson(state.optJSONObject("plan"))
            storyRepository?.materializeCampaignFromNotes(campaignId, stagedNotes.toList())
            storyRepository?.commitOpeningState(
                campaignId = campaignId,
                preferredLocationName = fallbackPlan.mainLocation,
                allowActiveQuest = !fallbackPlan.isOpenWorld
            )
        }
        state.remove("awaitingCharacterCreation")
        state.put("complete", true)
        persist(campaignId, state, includeStaged = false)
    }

    private suspend fun generate(system: String, user: String, settings: GenSettings, firstKind: String, minCount: Int = 1): List<RawBlock> {
        var raw = ""
        repeat(2) { attempt ->
            val sys = if (attempt == 0) system else "$system\n\nYour previous reply could not be parsed into labeled blocks. You MUST start with $firstKind: and output ONLY labeled blocks. No Markdown headers, no intro text."
            raw = call(sys, user, settings)
            val parsed = parseBlocks(raw)
            if (parsed.size >= minCount && (firstKind.isEmpty() || parsed.any { it.kind.equals(firstKind, ignoreCase = true) })) {
                return parsed
            }
        }
        return parseBlocks(raw)
    }

    private fun digest(entries: List<KbEntryEntity>, topic: String, keys: List<String>): String =
        entries.filter { it.topic == topic }.joinToString("\n\n") { e ->
            val m = NoteFormat.parseContent(e.content)
            "## ${e.title}\n" + keys.mapNotNull { k -> m[k]?.let { "$k: $it" } }.joinToString("\n")
        }

    private fun namesSoFar(entries: List<KbEntryEntity>, plan: BuildPlan): String {
        val names = mutableSetOf<String>()
        entries.firstOrNull { it.topic == "Player" }?.title?.let { names.add(it) }
        entries.filter { it.topic == "Factions" }.mapNotNull { e ->
            NoteFormat.parseContent(e.content)["Leader"]?.let { names.add(it.substringBefore(',').substringBefore('(').trim()) }
        }
        entries.filter { it.topic == "Religions" }.mapNotNull { e ->
            NoteFormat.parseContent(e.content)["Leader or Shrine"]?.let { names.add(it.substringBefore(',').substringBefore('(').trim()) }
        }
        entries.filter { it.topic == "NPCs" }.forEach { names.add(it.title) }
        return if (names.isEmpty()) "none" else names.joinToString(", ")
    }

    internal fun ctx(state: JSONObject, plan: BuildPlan): String = buildString {
        append("BRIEF:\n").append(state.optString("brief")).append("\n\n")
        val canon = CampaignCanon.fromJson(state.optJSONObject("canon"))
        if (canon.hasContent()) {
            append(canon.toBuilderPromptBlock()).append("\n\n")
        }
        val skinObj = state.optJSONObject("skin")
        val skin = if (skinObj != null) CampaignSkin.fromJson(skinObj) else null
        if (skin != null) {
            append(skin.toCompactSkinBlock()).append("\n\n")
        }
        if (plan.archetype.isNotBlank()) append("ARCHETYPE: ").append(plan.archetype).append("\n")
        val effectiveNameStyle = skin?.nameStyleSummary()?.takeIf { it.isNotBlank() } ?: plan.nameStyle
        if (effectiveNameStyle.isNotBlank()) {
            append("NAME STYLE: ").append(effectiveNameStyle).append("\n")
        }
        append("MAIN LOCATION: ").append(plan.mainLocation).append("\n")
    }

    private fun fieldsOf(b: RawBlock): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        b.body.forEach { line ->
            val k = line.substringBefore(':').trim()
            val v = line.substringAfter(':').trim()
            if (k.isNotBlank() && v.isNotBlank()) m[k] = v
        }
        return m
    }

    private fun cap(s: String, n: Int) = if (s.length > n) s.take(n).trimEnd() + "…" else s
    private fun one(s: String) = s.lines().firstOrNull { it.isNotBlank() }.orEmpty()

    // ---------- the rounds ----------
    private suspend fun roundClassify(state: JSONObject, input: BuildInput) {
        val heuristic = classifyPremise(input.idea, input.genres, emptyMap(), input.length)
        if (heuristic != "adventure") {
            state.put("archetype", heuristic)
            return
        }
        val req = buildString {
            append("PREMISE: ").append(input.idea.ifBlank { "Surprise me" })
            if (input.genres.isNotEmpty()) append("\nGENRES: ").append(input.genres.joinToString(", "))
            append("\nLENGTH: ").append(input.length)
        }
        val parsed = NoteFormat.parseContent(call(BuilderPrompts.CLASSIFY_PREMISE, req, DndConfig.BUILD_BRIEF))
        val combined = classifyPremise(input.idea, input.genres, parsed, input.length)
        state.put("archetype", combined)
    }

    fun makePlan(
        f: Map<String, String>,
        input: BuildInput,
        classifiedArchetype: String = "",
        canon: CampaignCanon = CampaignCanon()
    ): BuildPlan {
        val lf = f.mapKeys { it.key.lowercase() }
        val oneShot = input.length.equals("One-shot", ignoreCase = true)
        val openWorldLength = input.length.equals("Open world", ignoreCase = true)
        val long = input.length.startsWith("Long", ignoreCase = true)
        val archetype = classifiedArchetype.ifBlank { classifyPremise(input.idea, input.genres, f, input.length) }
        val rawStructure = lf["structure"].orEmpty().lowercase()
        val mystery = archetype == "mystery" || input.genres.any { it.contains("mystery", ignoreCase = true) }
        val escapeSiege = archetype == "escape_siege"
        val dungeon = archetype == "dungeon"
        val openWorld = !mystery && !escapeSiege && !dungeon && !oneShot && (
                openWorldLength ||
                archetype == "open-world" || archetype == "open_world" ||
                rawStructure.contains("sandbox") ||
                (long && (rawStructure.contains("journey") || rawStructure.contains("political intrigue")))
        )
        val knobs = CampaignKnobs.parseTolerant(
            briefFields = f,
            idea = input.idea,
            genres = input.genres,
            archetype = archetype,
            isMystery = mystery,
            isOpenWorld = openWorld,
            isEscapeOrSiege = escapeSiege,
            isDungeon = dungeon
        )
        val wantsFactions = canon.factionsAndGoals.isNotBlank() ||
            lf["factions"].orEmpty().trim().lowercase().startsWith("yes") ||
            knobs.drive == "faction war" ||
            openWorld
        val religionsRaw = lf["religions"].orEmpty().trim().lowercase()
        val wantsReligions = !oneShot && !escapeSiege && !religionsRaw.startsWith("no") && !religionsRaw.startsWith("none")
        val loreRaw = lf["lore"].orEmpty().trim().lowercase()
        val lore = when {
            oneShot || escapeSiege || loreRaw.startsWith("none") -> "none"
            loreRaw.startsWith("full") && (long || openWorld) -> "full"
            else -> "brief"
        }
        fun num(key: String, def: Int, lo: Int, hi: Int): Int =
            (Regex("\\d+").find(lf[key].orEmpty())?.value?.toIntOrNull() ?: def).coerceIn(lo, hi)
        val locType = lf["location type"].orEmpty().lowercase()
        val (derivedTradition, derivedEpithet) = CampaignSkin.deriveNameStyleFromBrief(
            briefText = listOf(input.idea, lf["genre"].orEmpty(), lf["setting"].orEmpty(), lf["premise"].orEmpty(), canon.settingAndTone).joinToString(" "),
            namingKnob = knobs.naming,
            genres = input.genres
        )
        val initialNameStyle = listOf(derivedTradition, derivedEpithet).filter { it.isNotBlank() }.joinToString(". ")
        val allowFactions = openWorld || (wantsFactions && !oneShot && !mystery && !escapeSiege && !dungeon)
        return BuildPlan(
            length = input.length,
            structure = when {
                mystery -> "closed mystery"
                escapeSiege -> "escape_siege"
                dungeon -> "dungeon crawl"
                else -> rawStructure.ifBlank { "adventure" }
            },
            locationType = when {
                escapeSiege -> "building"
                dungeon || locType.contains("dungeon") -> "dungeon"
                locType.contains("building") || locType.contains("interior") -> "building"
                locType.contains("town") || locType.contains("city") || locType.contains("village") -> "town"
                locType.contains("wilder") -> "wilderness"
                else -> "mixed"
            },
            mainLocation = cap(lf["main location"].orEmpty().ifBlank { lf["title"].orEmpty() }, 50),
            factions = allowFactions,
            religions = wantsReligions,
            lore = lore,
            places = num("place count", if (escapeSiege) 5 else if (oneShot) 4 else if (openWorld) 4 else 5, 3, if (openWorld || oneShot) 5 else 8),
            cast = num("cast size", if (escapeSiege) 5 else if (oneShot) 4 else if (openWorld) 4 else 7, 3, if (openWorld || oneShot) 5 else 9),
            nameStyle = initialNameStyle,
            archetype = archetype,
            scale = knobs.scale,
            shape = knobs.shape,
            drive = knobs.drive,
            clockUnit = knobs.clockUnit,
            tone = knobs.tone,
            naming = knobs.naming
        )
    }

    private suspend fun roundBrief(campaignId: String, state: JSONObject, input: BuildInput) {
        val canon = CampaignCanon.fromJson(state.optJSONObject("canon"))
        val preClassified = state.optString("archetype").ifBlank {
            classifyPremise(input.idea, input.genres, emptyMap(), input.length)
        }
        val request = buildString {
            append("REQUEST: ").append(input.idea.ifBlank { "(none: surprise me with something original)" })
            if (input.genres.isNotEmpty()) append("\nGENRE HINTS: ").append(input.genres.joinToString(", "))
            append("\nCLASSIFIED ARCHETYPE: ").append(preClassified)
            append("\nCAMPAIGN LENGTH: ").append(input.length)
            if (input.name.isNotBlank()) append("\nTITLE: ").append(input.name)
            if (canon.hasContent()) {
                append("\n\n").append(canon.toBuilderPromptBlock())
            }
        }
        val f = NoteFormat.parseContent(call(BuilderPrompts.BRIEF, request, DndConfig.BUILD_BRIEF))
        val lf = f.mapKeys { it.key.lowercase() }
        if (lf["premise"].isNullOrBlank() && lf["conflict"].isNullOrBlank()) {
            throw IllegalStateException("The design brief could not be read. Tap Resume to try it again.")
        }
        val finalArchetype = if (preClassified != "adventure") preClassified else classifyPremise(input.idea, input.genres, f, input.length)
        state.put("archetype", finalArchetype)
        state.put("brief", f.entries.filter { it.key != "Notes" }.joinToString("\n") { "${it.key}: ${cap(one(it.value), 300)}" })
        val plan = makePlan(f, input, finalArchetype, canon)
        state.put("plan", plan.toJson())
        state.put("knobs", plan.knobs.toJson())

        var title = lf["title"].orEmpty().trim().trim('"')
        if (title.isBlank()) title = input.name.ifBlank { "Untitled Campaign" }
        val camp = campaignDao.getById(campaignId)
        if (camp != null) {
            val premise = camp.premise.ifBlank { lf["premise"].orEmpty().take(300) }
            campaignDao.save(camp.copy(name = cap(title, 60), premise = premise, buildState = state.toString(), updatedAt = System.currentTimeMillis()))
        }
    }

    private suspend fun roundSkin(campaignId: String, state: JSONObject, plan: BuildPlan) {
        val briefText = state.optString("brief")
        val canon = CampaignCanon.fromJson(state.optJSONObject("canon"))
        val userPrompt = buildString {
            append("BRIEF:\n").append(briefText).append("\n\n")
            if (canon.hasContent()) {
                append(canon.toBuilderPromptBlock()).append("\n\n")
            }
            append("KNOBS:\n")
            append("Scale: ").append(plan.scale).append("\n")
            append("Shape: ").append(plan.shape).append("\n")
            append("Drive: ").append(plan.drive).append("\n")
            append("Clock unit: ").append(plan.clockUnit).append("\n")
            append("Tone: ").append(plan.tone).append("\n")
            append("Naming: ").append(plan.naming).append("\n")
        }
        val rawSkin = call(BuilderPrompts.skinPrompt(), userPrompt, DndConfig.BUILD_BRIEF)
        val briefNamesToAvoid = mutableSetOf<String>()
        if (plan.mainLocation.isNotBlank()) briefNamesToAvoid.add(plan.mainLocation)
        val validation = SkinValidator.validate(
            rawText = rawSkin,
            briefNamesToAvoid = briefNamesToAvoid,
            briefHint = "$briefText ${canon.settingAndTone} ${canon.coreThemes}",
            namingKnob = plan.naming
        )
        state.put("skin", validation.skin.toJson())
        state.put("aliasMap", JSONObject(validation.skin.buildAliasMap()))
        val skinStyle = validation.skin.nameStyleSummary()
        if (skinStyle.isNotBlank()) {
            state.put("plan", plan.copy(nameStyle = skinStyle).toJson())
        }
        CampaignAliasResolver.setActiveSkin(campaignId, validation.skin, plan.knobs, legacyMode = false)
    }

    private suspend fun roundWorld(kbId: String, state: JSONObject, plan: BuildPlan) {
        val skin = state.optJSONObject("skin")?.let { CampaignSkin.fromJson(it) }
        val settings = if (plan.lore == "none") DndConfig.WORLD_BUILD.copy(maxTokens = 400) else DndConfig.WORLD_BUILD
        val raw = call(BuilderPrompts.world(plan, skin), ctx(state, plan), settings)
        clearTopics(kbId, "World", "Lore")

        val worldBlocks = parseBlocks(raw)
        val overview = worldBlocks.firstOrNull { it.kind == "OVERVIEW" }?.body?.joinToString(" ")?.trim()?.takeIf { it.isNotBlank() }
            ?: raw.split(Regex("(?i)\\bLORE\\s*:"), limit = 2).first().trim().replace(Regex("(?i)^OVERVIEW\\s*:"), "").trim()
        saveNoteData(kbId, "World", "LORE", "World Overview", mapOf("Notes" to cap(one(overview), 400)), pinned = true)

        val canon = CampaignCanon.fromJson(state.optJSONObject("canon"))
        if (canon.hasContent()) {
            saveNoteData(kbId, CampaignCanon.KB_TOPIC, "LORE", CampaignCanon.KB_TITLE, canon.toKbNoteFields(), pinned = true)
        }

        if (plan.lore != "none") {
            val patch = NoteFormat.parsePatch(raw).filter { it.kind.equals("LORE", ignoreCase = true) && it.name.isNotBlank() }
            patch.forEach { b ->
                val text = b.fields.firstOrNull { it.first == "Notes" }?.second ?: b.fields.firstOrNull()?.second.orEmpty()
                saveNoteData(kbId, "Lore", "LORE", b.name.ifBlank { "Lore" }, mapOf("Notes" to cap(one(text), 400)))
            }
            if (patch.isEmpty()) {
                worldBlocks.filter { it.kind == "LORE" && it.name.isNotBlank() }.forEach { b ->
                    saveNoteData(kbId, "Lore", "LORE", b.name, mapOf("Notes" to cap(one(b.body.joinToString(" ")), 400)))
                }
            }
        }
    }

    private suspend fun roundFactions(kbId: String, state: JSONObject, plan: BuildPlan) {
        if (!plan.factions) return
        val skin = state.optJSONObject("skin")?.let { CampaignSkin.fromJson(it) }
        val prompt = ctx(state, plan) + "\n\nNAMES SO FAR: ${namesSoFar(stagedNotes, plan)}"
        val blocks = generate(BuilderPrompts.factions(plan, skin), prompt, DndConfig.WORLD_BUILD, "FACTION", 2)
        clearTopics(kbId, "Factions")
        blocks.take(4).forEach { b ->
            if (b.name.isNotBlank()) {
                val m = fieldsOf(b)
                saveNoteData(kbId, "Factions", "FACTION", b.name, m)
            }
        }
    }

    private suspend fun roundReligions(kbId: String, state: JSONObject, plan: BuildPlan) {
        if (!plan.religions || plan.isOneShot) return
        val entries = stagedNotes.toList()
        val skin = CampaignSkin.fromJson(state.optJSONObject("skin"))
        val skinHint = "\nSKIN VOCABULARY:\nCurrency: ${skin.currencySingular}/${skin.currencyPlural}\nClasses: ${skin.classNames.values.distinct().joinToString(", ")}"
        val prompt = ctx(state, plan) + skinHint + "\n\nNAMES SO FAR: ${namesSoFar(entries, plan)}"
        val sys = BuilderPrompts.religions(plan, state.optString("brief"))
        var raw = call(sys, prompt, DndConfig.WORLD_BUILD)
        var blocks = parseBlocks(raw).filter { it.kind == "RELIGION" }
        if (blocks.isEmpty() && !raw.contains("SCENE:")) {
            raw = call("$sys\n\nYour previous reply could not be parsed into labeled blocks. You MUST start with RELIGION: and output ONLY labeled blocks.", prompt, DndConfig.WORLD_BUILD)
            blocks = parseBlocks(raw).filter { it.kind == "RELIGION" }
        }
        clearTopics(kbId, "Religions")
        blocks.take(4).forEach { b ->
            if (b.name.isNotBlank()) {
                val m = fieldsOf(b)
                saveNoteData(kbId, "Religions", "RELIGION", b.name, m)
            }
        }
    }

    private suspend fun roundPlaces(kbId: String, state: JSONObject, plan: BuildPlan) {
        val entries = stagedNotes.toList()
        val religionsDigest = if (plan.religions) digest(entries, "Religions", listOf("Scale", "Leader or Shrine")) else ""
        val prompt = ctx(state, plan) +
                (if (religionsDigest.isNotBlank()) "\n\nRELIGIONS:\n$religionsDigest" else "") +
                "\n\nPLACES NEEDED: ${plan.places}"
        val blocks = generate(BuilderPrompts.places(plan), prompt, DndConfig.WORLD_BUILD, "PLACE", plan.places)
        clearTopics(kbId, "Locations")
        blocks.take(8).forEach { b ->
            if (b.name.isNotBlank()) {
                saveNoteData(kbId, "Locations", "LOCATION", b.name, fieldsOf(b))
            }
        }
    }

    private suspend fun roundNpcs(kbId: String, state: JSONObject, plan: BuildPlan) {
        val entries = stagedNotes.toList()
        val existingNames = entries.map { it.title }
        val religionsDigest = if (plan.religions) digest(entries, "Religions", listOf("Scale", "Deity or Focus", "Leader or Shrine")) else ""
        val prompt = ctx(state, plan) + "\n\nNAMES SO FAR: ${namesSoFar(entries, plan)}\n\n" +
                (if (plan.factions) "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\n" else "") +
                (if (religionsDigest.isNotBlank()) "RELIGIONS:\n$religionsDigest\n\n" else "") +
                "PLACES:\n${digest(entries, "Locations", listOf("Description"))}"
        val rawBlocks = generate(BuilderPrompts.npcs(plan), prompt, DndConfig.WORLD_BUILD, "NPC", plan.cast)
        val deduped = deduplicateSurnames(rawBlocks, existingNames)
        clearTopics(kbId, "NPCs")
        val savedNpcs = mutableListOf<Pair<String, LinkedHashMap<String, String>>>()
        deduped.take(9).forEach { b ->
            if (b.name.isNotBlank()) {
                val m = fieldsOf(b)
                if (plan.isEscapeOrSiege && !m.containsKey("Attitude")) {
                    m["Attitude"] = "friendly (+2)"
                }
                savedNpcs.add(b.name to m)
            }
        }
        if (plan.isOneShot && savedNpcs.isNotEmpty()) {
            val hasCompanion = savedNpcs.any { (_, m) ->
                m["Companion"]?.trim()?.lowercase()?.startsWith("yes") == true ||
                    m["Role"]?.contains("companion", ignoreCase = true) == true
            }
            if (!hasCompanion) {
                val targetIdx = savedNpcs.indexOfFirst { (_, m) ->
                    val status = m["Status"]?.lowercase().orEmpty()
                    val role = m["Role"]?.lowercase().orEmpty()
                    !status.contains("dead") && !status.contains("detained") && !role.contains("villain") && !role.contains("boss") && !role.contains("antagonist")
                }.let { if (it >= 0) it else 0 }
                val (_, m) = savedNpcs[targetIdx]
                val oldRole = m["Role"].orEmpty().trim()
                m["Role"] = if (oldRole.isNotBlank()) "$oldRole (Companion)" else "Allied Companion"
                m["Companion"] = "yes"
                if (m["Combat help"].isNullOrBlank()) m["Combat help"] = "Fights alongside you in combat"
                if (m["Exploration help"].isNullOrBlank()) m["Exploration help"] = "Helps spot clues, disarm hazards, and keep the mission moving forward"
                m["Attitude"] = "friendly (+4)"
            }
        }
        savedNpcs.forEach { (npcName, m) ->
            saveNoteData(kbId, "NPCs", "NPC", npcName, m)
        }
    }

    private fun sheetFields(
        sheet: CharacterSheet,
        race: String,
        cls: String,
        background: String,
        feats: List<String>
    ): LinkedHashMap<String, String> {
        val f = LinkedHashMap<String, String>()
        f["Race"] = race
        f["Class"] = cls
        f["Level"] = sheet.level.toString()
        f["HP"] = sheet.hpMax.toString()
        f["AC"] = sheet.ac.toString()
        f["Speed"] = sheet.speed.toString()
        f["Saves"] = sheet.saveProfs.joinToString(", ")
        f["Abilities"] = ABILITY_NAMES.mapIndexed { i, ab -> "$ab ${sheet.abilities.getOrElse(i) { 10 }}" }.joinToString(", ")
        f["Skills"] = sheet.skills.joinToString(", ") { "${it.name} ${signed(it.mod)}" }
        f["Attacks"] = sheet.attacks.joinToString("; ") { "${it.name} ${signed(it.bonus)} (${it.damage})" }
        f["Spells"] = if (sheet.spells.isEmpty()) "none" else sheet.spells.joinToString(", ") { "${it.name} (${it.level})" }
        f["Inventory"] = sheet.inventory.joinToString(", ") { if (it.qty > 1) "${it.name} x${it.qty}" else it.name }
        f["Gold"] = sheet.gold.toString()
        f["Background title"] = background
        if (feats.isNotEmpty()) f["Feats"] = feats.joinToString("; ")
        return f
    }

    private suspend fun roundHero(campaignId: String, kbId: String, state: JSONObject, plan: BuildPlan, input: BuildInput) {
        clearTopics(kbId, "Player")
        val entries = stagedNotes.toList()
        val factionNames = entries.filter { it.topic == "Factions" }.map { it.title }.filter { it.isNotBlank() }
        val religionNames = entries.filter { it.topic == "Religions" }.map { it.title }.filter { it.isNotBlank() }
        val skin = CampaignSkin.fromJson(state.optJSONObject("skin"))
        val rolled = rollRandomHeroChoices(
            plan = plan,
            skin = skin,
            factionNames = factionNames,
            religionNames = religionNames
        )

        if (input.ownCharacter && input.charName.isNotBlank()) {
            val chosenLevel = (if (input.charLevel > 0) input.charLevel else rolled.level).coerceIn(1, 20)
            val rawRace = input.charRace.substringBefore('(').trim().ifBlank { rolled.skinRace }
            val rawClass = input.charClass.substringBefore('(').trim().ifBlank { rolled.skinClass }
            val rawBg = input.charBackground.substringBefore('(').trim().ifBlank { rolled.skinBackground }
            val chosenFaction = input.charFaction.trim()
                .takeUnless { it.equals("none", ignoreCase = true) || it.startsWith("None ", ignoreCase = true) }
                .orEmpty()
            val chosenFaith = input.charFaith.trim()
                .takeUnless { it.equals("none", ignoreCase = true) || it.startsWith("None ", ignoreCase = true) }
                .orEmpty()

            val baseClass = skin.classNames.entries.firstOrNull {
                it.value.equals(rawClass, ignoreCase = true) || it.key.equals(rawClass, ignoreCase = true)
            }?.key ?: CampaignAliasResolver.resolveClass(rawClass).ifBlank { rolled.baseClass }
            val baseRace = skin.raceNames.entries.firstOrNull {
                it.value.equals(rawRace, ignoreCase = true) || it.key.equals(rawRace, ignoreCase = true)
            }?.key ?: CampaignAliasResolver.resolveRace(rawRace).ifBlank { rolled.baseRace }
            val baseBg = skin.backgroundNames.entries.firstOrNull {
                it.value.equals(rawBg, ignoreCase = true) || it.key.equals(rawBg, ignoreCase = true)
            }?.key ?: CampaignAliasResolver.resolveBackground(rawBg).ifBlank { rolled.baseBackground }

            val featCount = DndData.featCountForClassAndLevel(baseClass, chosenLevel)
            val chosenFeats = if (input.charFeats.isNotEmpty()) {
                input.charFeats
            } else {
                DndData.rollRandomFeatsForClass(baseClass, featCount).map { it.name }
            }

            val builtSheet = DndData.buildCharacterSheet(
                name = input.charName,
                baseClass = baseClass,
                baseRace = baseRace,
                level = chosenLevel,
                background = baseBg,
                displayClass = rawClass,
                displayRace = rawRace,
                displayBackground = rawBg,
                feats = chosenFeats,
                skin = skin,
                notes = input.charNotes,
                faction = chosenFaction,
                faith = chosenFaith
            ).let { sheet ->
                val overrideHp = input.charHp.toIntOrNull()?.takeIf { it > 0 }
                if (overrideHp != null) sheet.copy(hpMax = overrideHp, hp = overrideHp) else sheet
            }
            val fieldsMap = sheetFields(builtSheet, rawRace, rawClass, rawBg, chosenFeats)
            if (chosenFaction.isNotBlank()) fieldsMap["Faction"] = chosenFaction
            if (chosenFaith.isNotBlank()) fieldsMap["Faith"] = chosenFaith
            if (input.charNotes.isNotBlank()) {
                fieldsMap["Background"] = "$rawBg. ${input.charNotes}"
                fieldsMap["Notes"] = input.charNotes
            } else {
                fieldsMap["Background"] = "A seasoned $rawBg ($rawRace $rawClass)."
            }
            saveNoteData(kbId, "Player", "LORE", input.charName, fieldsMap, pinned = false)
            val charRow = CharacterEntity(campaignId, builtSheet.toJson().toString(), System.currentTimeMillis())
        if (storyRepository != null) storyRepository.saveCharacterEntity(charRow) else legacySaveCharacter?.invoke(charRow)
            return
        }

        val skinBlock = skin.toHeroPromptBlock().let { "\n\n$it" }
        val chosenLevel = if (input.charLevel > 0) input.charLevel else rolled.level
        val chosenRace = input.charRace.ifBlank { rolled.skinRace }
        val chosenClass = input.charClass.ifBlank { rolled.skinClass }
        val chosenBg = input.charBackground.ifBlank { rolled.skinBackground }
        val chosenFeats = if (input.charFeats.isNotEmpty()) input.charFeats else rolled.feats
        val chosenFaction = input.charFaction.trim()
            .takeUnless { it.equals("none", ignoreCase = true) || it.startsWith("None ", ignoreCase = true) }
            .orEmpty()
            .ifBlank { rolled.faction }
        val chosenFaith = input.charFaith.trim()
            .takeUnless { it.equals("none", ignoreCase = true) || it.startsWith("None ", ignoreCase = true) }
            .orEmpty()
            .ifBlank { rolled.faith }

        val nameChoice = if (input.charName.isNotBlank()) "Name: ${input.charName}" else "Name: pick a fitting name"
        val levelChoice = "Level: $chosenLevel"
        val raceChoice = "Race: $chosenRace"
        val classChoice = "Class: $chosenClass"
        val bgChoice = "Background: $chosenBg"
        val featChoice = "Feats: ${if (chosenFeats.isEmpty()) "none" else chosenFeats.joinToString(", ")}"
        val factionChoice = "Faction: ${chosenFaction.ifBlank { "none" }}"
        val faithChoice = "Faith: ${chosenFaith.ifBlank { "none" }}"

        val factionsDigest = if (factionNames.isNotEmpty()) "\n\nFACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}" else ""
        val religionsDigest = if (religionNames.isNotEmpty()) "\n\nRELIGIONS:\n${digest(entries, "Religions", listOf("Scale", "Deity or Focus", "Tenets"))}" else ""

        val canon = CampaignCanon.fromJson(state.optJSONObject("canon"))
        val tieInLine = if (canon.playerCharacterTieIn.isNotBlank()) "\nSession 0 Tie-In: ${canon.playerCharacterTieIn}" else ""

        val prompt = ctx(state, plan) + skinBlock + factionsDigest + religionsDigest +
                "\n\nNAMES SO FAR: ${namesSoFar(entries, plan)}\n\n" +
                "PLAYER CHOICES:\n$nameChoice\n$levelChoice\n$raceChoice\n$classChoice\n$bgChoice\n$featChoice\n$factionChoice\n$faithChoice$tieInLine"
        val blocks = generate(BuilderPrompts.hero(plan, hasPlayerCanon = canon.playerCharacterTieIn.isNotBlank(), skin = skin), prompt, DndConfig.BUILD_HERO, "CHARACTER", 1)
        val rawB = blocks.firstOrNull { it.kind == "CHARACTER" } ?: RawBlock("CHARACTER", input.charName.ifBlank { "Adventurer" }, emptyList())
        val b = sanitizeHeroBlock(rawB, state.optString("brief"), skin)
        val m = fieldsOf(b)
        val name = b.name.ifBlank { m["Name"] ?: input.charName.ifBlank { "Adventurer" } }

        // Enforce chosen level, race, class, background, feats, faction, faith, and hardcoded 5e stats/gear
        val baseClass = skin.classNames.entries.firstOrNull {
            it.value.equals(chosenClass, ignoreCase = true) || it.key.equals(chosenClass, ignoreCase = true)
        }?.key ?: CampaignAliasResolver.resolveClass(chosenClass).ifBlank { rolled.baseClass }
        val baseRace = skin.raceNames.entries.firstOrNull {
            it.value.equals(chosenRace, ignoreCase = true) || it.key.equals(chosenRace, ignoreCase = true)
        }?.key ?: CampaignAliasResolver.resolveRace(chosenRace).ifBlank { rolled.baseRace }
        val baseBg = skin.backgroundNames.entries.firstOrNull {
            it.value.equals(chosenBg, ignoreCase = true) || it.key.equals(chosenBg, ignoreCase = true)
        }?.key ?: CampaignAliasResolver.resolveBackground(chosenBg).ifBlank { rolled.baseBackground }
        val existingBgNarrative = m["Background"].orEmpty()
        val bgNote = if (existingBgNarrative.isNotBlank() && !existingBgNarrative.equals(chosenBg, ignoreCase = true)) {
            "$chosenBg — $existingBgNarrative"
        } else ""
        val builtSheet = DndData.buildCharacterSheet(
            name = name,
            baseClass = baseClass,
            baseRace = baseRace,
            level = chosenLevel,
            background = baseBg,
            displayClass = chosenClass,
            displayRace = chosenRace,
            displayBackground = chosenBg,
            feats = chosenFeats,
            skin = skin,
            notes = bgNote,
            faction = chosenFaction,
            faith = chosenFaith
        )
        m.putAll(sheetFields(builtSheet, chosenRace, chosenClass, chosenBg, chosenFeats))
        if (chosenFaction.isNotBlank()) m["Faction"] = chosenFaction else m.remove("Faction")
        if (chosenFaith.isNotBlank()) m["Faith"] = chosenFaith else m.remove("Faith")
        if (chosenFeats.isEmpty()) m.remove("Feats")
        m["Background"] = if (bgNote.isNotBlank()) bgNote else "$chosenBg background."

        saveNoteData(kbId, "Player", "LORE", name, m, pinned = false)
        val charRow = CharacterEntity(campaignId, builtSheet.toJson().toString(), System.currentTimeMillis())
        if (storyRepository != null) storyRepository.saveCharacterEntity(charRow) else legacySaveCharacter?.invoke(charRow)
    }

    private suspend fun roundStory(kbId: String, state: JSONObject, plan: BuildPlan, input: BuildInput) {
        val entries = stagedNotes.toList()
        val hero = entries.firstOrNull { it.topic == "Player" }
        val placeNames = entries.filter { it.topic == "Locations" }.map { it.title }
        val npcNames = entries.filter { it.topic == "NPCs" }.map { it.title }
        val religionsDigest = if (plan.religions) digest(entries, "Religions", listOf("Scale", "Deity or Focus", "Divine Interaction", "Leader or Shrine")) else ""
        val skin = CampaignSkin.fromJson(state.optJSONObject("skin"))
        val heroSection = if (hero != null) "PLAYER CHARACTER: ${hero.title}\n${hero.content}\n\n" else "TARGET CHARACTER LEVEL: ${plan.defaultLevelRange().first} to ${plan.defaultLevelRange().last}\n\n"
        val prompt = ctx(state, plan) + "\n\nCAMPAIGN LENGTH: ${input.length}\n\n" +
                "OVERVIEW:\n${entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()}\n\n" +
                heroSection +
                (if (plan.factions) "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\n" else "") +
                (if (religionsDigest.isNotBlank()) "RELIGIONS:\n$religionsDigest\n\n" else "") +
                "PLACES:\n${digest(entries, "Locations", listOf("Description", "Connected to"))}\n\n" +
                "NPCS:\n${digest(entries, "NPCs", listOf("Role", "Status", "Found at", "Motivation", "Alibi"))}"

        val firstKind = when {
            plan.isEscapeOrSiege -> "ESCAPE STATE"
            plan.isOpenWorld -> "WORLD STATE"
            else -> "ARC"
        }

        val baseStoryPrompt = BuilderPrompts.story(plan, skin)
        var rawBlocks = generate(baseStoryPrompt, prompt, DndConfig.BUILD_STORY, firstKind, 1)

        // Structural validation + 1 repair retry
        val validation = validateStoryStructure(rawBlocks, plan)
        if (!validation.isValid) {
            val repairNote = "\n\nREPAIR NOTE — YOUR PREVIOUS STORY OUTPUT FAILED STRUCTURAL VALIDATION:\n" +
                    validation.violations.joinToString("\n") { "- $it" } +
                    "\nFix every issue above: remove all progression gates ('demands', 'only if', 'must pass a check'), cap SECRET blocks at 3, give each SECRET at least 2 CLUE blocks with distinct routes (search, talk, skill, or item), and ensure every step has at least 2 routes."
            val retried = generate(baseStoryPrompt + repairNote, prompt, DndConfig.BUILD_STORY, firstKind, 1)
            if (retried.isNotEmpty()) {
                rawBlocks = retried
            }
        }

        // Strip any remaining offending gate lines and repair secret/clue counts
        val blocks = stripAndRepairStoryBlocks(rawBlocks, placeNames, npcNames)

        clearTopics(kbId, "DM Only: Story", "DM Only: Secrets", "Quests")

        val mainStoryBlock = blocks.firstOrNull { it.kind == "ESCAPE STATE" || it.kind == "WORLD STATE" || it.kind == "ARC" }
        if (mainStoryBlock != null) {
            val m = fieldsOf(mainStoryBlock)
            if (plan.isEscapeOrSiege) {
                if (!m.containsKey("Location chain") && placeNames.isNotEmpty()) {
                    m["Location chain"] = placeNames.joinToString(" -> ")
                }
                if (!m.containsKey("Clock") || m["Clock"]?.contains("Day ", ignoreCase = true) == true) {
                    m["Clock"] = "Stage 1 (Turn 0): Perimeter breached; Stage 2 (Turn 3): Wave 1 assaults lower level [WAVE]; Stage 3 (Turn 6): Barricades buckle and Wave 2 breaches [WAVE]; Stage 4 (Turn 9): Enemies surge up stairwells [WAVE]; Stage 5 (Turn 12): Extraction arrives at roof [WAVE]"
                }
                if (!m.containsKey("Current stage")) {
                    m["Current stage"] = m["Clock"]?.substringBefore(";")?.trim() ?: "Stage 1 (Turn 0): Perimeter breached"
                }
                if (!m.containsKey("Turn counter")) m["Turn counter"] = "0"
                if (!m.containsKey("Turns per stage")) m["Turns per stage"] = "3"
                if (!m.containsKey("Wave enemy")) m["Wave enemy"] = "${skin.defaultMinionName()} x2"
            }
            val title = when (mainStoryBlock.kind) {
                "ESCAPE STATE" -> "Escape State"
                "WORLD STATE" -> "World State"
                else -> "Story Arc"
            }
            saveNoteData(kbId, "DM Only: Story", "LORE", title, m, pinned = true)
        }

        val encounterBlocks = blocks.filter { it.kind == "ENCOUNTER" && it.name.isNotBlank() }
        if (encounterBlocks.isNotEmpty()) {
            val encSummary = LinkedHashMap<String, String>()
            encounterBlocks.forEachIndexed { idx, b ->
                val m = fieldsOf(b)
                val loc = m["Location"] ?: placeNames.getOrElse(idx) { "Main Area" }
                val enemies = m["Enemies"] ?: "${skin.defaultMinionName()} x2"
                val diff = m["Difficulty"] ?: "Hard"
                val reward = m["Reward"] ?: "100 XP, 50 ${skin.currencyPlural}"
                val punishment = m["Punishment"] ?: "Lose HP or supplies; enemy reinforces the next stage"
                val leadsTo = m["Leads to"] ?: "Advances toward the finale"
                encSummary["Encounter ${idx + 1}: ${b.name}"] = "At $loc — Enemies: $enemies ($diff) | Reward: $reward | Punishment: $punishment | Leads to: $leadsTo"
            }
            saveNoteData(kbId, "DM Only: Story", "LORE", "One-Shot Encounters", encSummary, pinned = true)
        } else if (plan.isOneShot && placeNames.isNotEmpty()) {
            // Ensure One-Shot always has a leveled encounter chain with rewards & punishments even if LLM omitted ENCOUNTER headers
            val minion = skin.defaultMinionName()
            val brute = skin.enemyNames["brute"]?.firstOrNull() ?: minion
            val elite = skin.enemyNames["elite"]?.firstOrNull() ?: brute
            val fallbackEncounters = linkedMapOf(
                "Encounter 1: Vanguard Skirmish" to "At ${placeNames.first()} — Enemies: $minion x3 (Medium, Lvl 5-10) | Reward: 150 XP, 40 ${skin.currencyPlural}, tactical opening | Punishment: Take damage and lose 1 supply; guards go on high alert | Leads to: Opens the route deeper into ${plan.mainLocation}",
                "Encounter 2: Midpoint Ambush" to "At ${placeNames.getOrElse(1) { placeNames.first() }} — Enemies: $brute x2 (Hard, Lvl 5-10) | Reward: 250 XP, healing item, key intelligence | Punishment: HP drain and reinforced boss guard | Leads to: Unlocks access to the final sanctum",
                "Encounter 3: Finale Showdown" to "At ${placeNames.last()} — Enemies: $elite x1, $minion x2 (Deadly Boss, Lvl 5-10) | Reward: 500 XP, 150 ${skin.currencyPlural}, storyline victory | Punishment: Setback or desperate last stand | Leads to: Completes the one-shot storyline"
            )
            saveNoteData(kbId, "DM Only: Story", "LORE", "One-Shot Encounters", fallbackEncounters, pinned = true)
        }

        blocks.filter { it.kind == "LOCAL HOOKS" || it.kind == "THREADS" }.forEach { b ->
            val m = fieldsOf(b)
            saveNoteData(kbId, "DM Only: Story", "LORE", b.kind.replace('_', ' ').replaceFirstChar { it.uppercase() }, m)
        }

        // Cap secrets at 3
        blocks.filter { it.kind == "SECRET" && it.name.isNotBlank() }.take(3).forEach { b ->
            val m = fieldsOf(b)
            val truth = m["Truth"] ?: m["Notes"] ?: ""
            if (truth.isNotBlank()) {
                val routes = m["Revealed by"] ?: m["Routes"] ?: "search, talk, skill, or item"
                saveNoteData(kbId, "DM Only: Secrets", "LORE", b.name, mapOf("DM only" to "$truth (routes: $routes)"))
            }
        }

        // Store clues as one line each, with location, route, and [UNFOUND] marker
        val trackedClues = blocks.filter { it.kind == "CLUE" && it.name.isNotBlank() }.take(9).mapNotNull { b ->
            val m = fieldsOf(b)
            val clueText = m["Clue"] ?: m["Notes"] ?: return@mapNotNull null
            val foundAt = m["Found at"] ?: placeNames.firstOrNull() ?: "Any"
            val route = ClueTracker.normalizeRoute(m["Route"].orEmpty(), foundAt, clueText)
            val pointsTo = m["Points to"] ?: "Story"
            TrackedClue(
                title = b.name,
                text = clueText,
                location = foundAt,
                route = route,
                pointsTo = pointsTo,
                found = false
            )
        }
        if (trackedClues.isNotEmpty()) {
            saveNoteData(
                kbId,
                "DM Only: Story",
                "LORE",
                "Clue Trail",
                mapOf("DM only" to ClueTracker.renderClueTrail(trackedClues))
            )
            saveNoteData(
                kbId,
                "DM Only: Story",
                "LORE",
                "Clue Progress",
                mapOf("DM only" to ClueTracker.renderClueProgress(trackedClues)),
                pinned = true
            )
        }

        val questBlocks = blocks.filter { (it.kind == "QUEST" || it.kind == "JOB") && it.name.isNotBlank() }
        questBlocks.forEachIndexed { idx, b ->
            val m = fieldsOf(b)
            if (plan.isOpenWorld) {
                // Open-world campaigns start with no phantom active/offered quests; all seeded hooks begin as LEAD
                m["Status"] = "lead"
            } else if (b.kind == "JOB") {
                m["Status"] = if (idx == 0) "active" else "lead"
            } else if (!m.containsKey("Status")) {
                m["Status"] = if (idx == 0) "active" else "lead"
            } else if (idx == 0) {
                m["Status"] = "active"
            } else {
                m["Status"] = "lead"
            }
            val heroName = hero?.title.orEmpty()
            if (heroName.isNotBlank()) {
                if (m["Goal"]?.contains(heroName, ignoreCase = true) == true) m["Goal"] = "Find out what happened here."
                if (m["Next"]?.contains(heroName, ignoreCase = true) == true) m["Next"] = "Look around ${plan.mainLocation} and question the people there."
            }
            saveNoteData(kbId, "Quests", "QUEST", b.name, m)
        }
    }

    private fun countOptions(text: String): Int {
        return text.lines().count { Regex("^\\s*\\d+[.)]\\s").containsMatchIn(it) }
    }

    private suspend fun roundOpening(campaignId: String, kbId: String, state: JSONObject, plan: BuildPlan) {
        val entries = stagedNotes.toList()
        val hero = entries.firstOrNull { it.topic == "Player" }
        val hook = entries.firstOrNull { it.title == "Escape State" || it.title == "Story Arc" || it.title == "World State" }
            ?.content?.lines()?.firstOrNull { it.contains(":") }
        val religionsDigest = if (plan.religions) digest(entries, "Religions", listOf("Scale", "Deity or Focus")) else ""
        val npcFields = if (plan.isOneShot) listOf("Role", "Found at", "Companion", "Combat help", "Exploration help") else listOf("Role", "Found at")
        val committedSnapshot = storyRepository?.buildDmStateSnapshot(campaignId)
        val committedStateBlock = if (committedSnapshot != null && storyRepository != null) {
            storyRepository.formatDmStateBlock(committedSnapshot, includeExitsAndPois = true, includeMerchantCatalog = true)
        } else ""
        val stateRule = if (committedStateBlock.isNotBlank()) {
            "\n\n$committedStateBlock\n\nSTRICT OPENING RULE: Narrate strictly from the committed STATE above (exact inventory, currency, active quest or explicit none, and present NPCs with their role/want/wares). Do NOT invent extra items, quests, quest offers, or prices."
        } else ""
        val prompt = ctx(state, plan) + stateRule + "\n\n" +
                "STORY HOOK:\n${hook?.removePrefix("DM only: ").orEmpty()}\n\n" +
                "PLAYER CHARACTER: ${hero?.title.orEmpty()}\n${hero?.content.orEmpty()}\n\n" +
                (if (religionsDigest.isNotBlank()) "RELIGIONS:\n$religionsDigest\n\n" else "") +
                "PLACES:\n${digest(entries, "Locations", listOf("Description", "Connected to"))}\n\n" +
                "NPCS:\n${digest(entries, "NPCs", npcFields)}"
        var raw = ""
        repeat(2) { attempt ->
            val sys = if (attempt == 0) {
                BuilderPrompts.opening(plan)
            } else {
                BuilderPrompts.opening(plan) + "\n\nInclude both SCENE: and NARRATION: sections clearly in plain text (no markdown). Narrate strictly from STATE."
            }
            raw = call(sys, prompt, DndConfig.BUILD_OPENING)
            if (raw.contains("SCENE:") && raw.contains("NARRATION:")) {
                val (_, rawNarr) = splitOpeningScene(raw)
                storyRepository?.reconcileOpeningActiveQuest(campaignId, rawNarr.ifBlank { raw })
                val finalSnap = storyRepository?.buildDmStateSnapshot(campaignId)
                val cleaned = ensureOpeningChoicesAndClean(raw, entries, plan, finalSnap)
                state.put("opening", cleaned)
                saveNoteData(kbId, "DM Only: Story", "LORE", "Opening Scene", mapOf("Notes" to cleaned))
                return
            }
        }
        val (_, rawNarr) = splitOpeningScene(raw)
        storyRepository?.reconcileOpeningActiveQuest(campaignId, rawNarr.ifBlank { raw })
        val finalSnap = storyRepository?.buildDmStateSnapshot(campaignId)
        val cleaned = ensureOpeningChoicesAndClean(raw, entries, plan, finalSnap)
        state.put("opening", cleaned)
        saveNoteData(kbId, "DM Only: Story", "LORE", "Opening Scene", mapOf("Notes" to cleaned))
    }

    internal fun ensureOpeningChoicesAndClean(
        raw: String,
        entries: List<KbEntryEntity>,
        plan: BuildPlan,
        committedSnapshot: DmStateSnapshot? = null
    ): String {
        val (scenePart, narrPart) = splitOpeningScene(raw)
        val cleanNarr = BeatTextCleaner.stripMarkdown(narrPart.ifBlank { raw })
        val finalNarr = if (committedSnapshot != null) {
            com.dmgallery.campfire.dnd.TurnOptionGenerator.appendStateGroundedOptions(cleanNarr, committedSnapshot)
        } else {
            val body = com.dmgallery.campfire.dnd.TurnOptionGenerator.stripLlmNumberedChoices(cleanNarr)
            val firstNpc = entries.firstOrNull { it.topic == "NPCs" }?.title?.takeIf { it.isNotBlank() }
            val otherPlace = entries.filter { it.topic == "Locations" }
                .firstOrNull { !it.title.equals(plan.mainLocation, ignoreCase = true) }
                ?.title?.takeIf { it.isNotBlank() }
            val opts = buildList {
                if (firstNpc != null) add("Speak with $firstNpc.")
                if (plan.mainLocation.isNotBlank()) add("Look around ${plan.mainLocation}.")
                if (otherPlace != null) add("Head toward $otherPlace.")
            }
            if (opts.isEmpty()) body
            else "$body\n\n${com.dmgallery.campfire.dnd.TurnOptionGenerator.formatBlock(opts)}"
        }
        return if (scenePart.isNotBlank()) {
            "SCENE:\n${BeatTextCleaner.stripMarkdown(scenePart)}\n\nNARRATION:\n$finalNarr"
        } else {
            finalNarr
        }
    }

    private fun clearTopics(kbId: String, vararg topics: String) {
        val set = topics.toSet()
        stagedNotes.removeAll { it.kbId == kbId && it.topic in set }
    }

    private fun saveNoteData(
        kbId: String,
        topic: String,
        kind: String,
        title: String,
        fieldsMap: Map<String, String>,
        pinned: Boolean = false
    ) {
        val fields = LinkedHashMap<String, Any>()
        fieldsMap.forEach { (k, v) -> fields[k] = v }
        val noteData = NoteData(kind, title, fields)
        val rendered = noteData.render()
        val now = System.currentTimeMillis()
        val entry = KbEntryEntity(
            id = java.util.UUID.randomUUID().toString(),
            kbId = kbId,
            topic = topic,
            title = title,
            content = rendered,
            pinned = pinned,
            createdAt = now,
            updatedAt = now,
            data = noteData.toJson()
        )
        stagedNotes.add(entry)
    }
}
