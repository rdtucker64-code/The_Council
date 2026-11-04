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
    val charNotes: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name); put("idea", idea); put("genres", JSONArray(genres)); put("length", length)
        put("ownCharacter", ownCharacter); put("charName", charName); put("charRace", charRace)
        put("charClass", charClass); put("charHp", charHp); put("charNotes", charNotes)
    }

    companion object {
        fun fromJson(o: JSONObject): BuildInput {
            val g = o.optJSONArray("genres")
            val genres = ArrayList<String>()
            if (g != null) for (i in 0 until g.length()) genres.add(g.getString(i))
            return BuildInput(
                name = o.optString("name"), idea = o.optString("idea"), genres = genres,
                length = o.optString("length", "Short arc"), ownCharacter = o.optBoolean("ownCharacter"),
                charName = o.optString("charName"), charRace = o.optString("charRace"),
                charClass = o.optString("charClass"), charHp = o.optString("charHp"),
                charNotes = o.optString("charNotes")
            )
        }
    }
}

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
        put("mainLocation", mainLocation); put("factions", factions); put("lore", lore)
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

fun CampaignEntity.buildIncomplete(): Boolean {
    if (buildState.isBlank()) return false
    return try { !JSONObject(buildState).optBoolean("complete", false) } catch (t: Throwable) { false }
}

val NAME_STYLES = listOf(
    "Welsh", "Dutch", "Basque", "Slavic", "Norse", "Scots Gaelic", "Spanish", "Mexican", "Hungarian", "Georgian",
    "Finnish", "Breton", "Japanese", "Italian", "Czech", "Irish", "Armenian"
)

object BuilderPrompts {
    private const val BASE = "You are the lead designer of a tabletop role-playing campaign. "

    const val NO_GATES_RULES =
            " DESIGN RULES — NO GATES & MULTI-ROUTE PROGRESSION:\n" +
            "- Every required step in the campaign MUST have at least 2 distinct routes (from: search, talk, skill, item).\n" +
            "- An NPC may charge a supply cost or ask a trade, but may NEVER block the only route forward or demand a persuasion check to reveal basic mechanics (such as how an elevator, door, radio, or generator works).\n" +
            "- Never write forbidden gate phrases such as 'demands', 'only if', 'must pass a check', 'will only reveal', or 'cannot proceed unless'.\n" +
            "- Cap SECRET blocks at 3 maximum. Every SECRET must have at least 2 CLUE blocks pointing to it.\n" +
            "- A twist or secret is NEVER required for main story progress.\n"

    private const val REAL_WORLD_NAME_RULE =
            "Name people and places using the NAME STYLE given, " +
            "and avoid overused fantasy names such as Elara, Kael, Thorne, Lyra, Aldric, Seraphina, Silas, Blackthorn and Whisperwind. Use ONE naming tradition. Give people ordinary real first names and surnames from it, short and easy to read, with no invented or blended spellings. "

    private const val UNIQUE_SURNAME_RULE =
            "NEVER give two named characters the same surname unless they are explicitly meant to be related (e.g. family members). Every unrelated character must have a completely unique surname. "

    private const val STYLE_TAIL =
            "Use the MAIN LOCATION exactly as written whenever you mention it. Keep every field to one or two sentences. " +
            "Output only the requested blocks, with no introduction and no commentary."

    private const val STYLE = " Be concrete, specific and original. " +
            REAL_WORLD_NAME_RULE +
            UNIQUE_SURNAME_RULE +
            STYLE_TAIL

    fun style(p: BuildPlan = BuildPlan()): String =
        if (p.naming.equals("themed", ignoreCase = true)) {
            " Be concrete, specific and original. Use themed names fitting the setting's characters. " +
                UNIQUE_SURNAME_RULE +
                STYLE_TAIL
        } else {
            STYLE
        }

    private const val UNIQUE = " Never reuse a name from NAMES SO FAR."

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
            "Naming: <real-world, or themed. Use themed only when the characters are not ordinary people, such as toys, animals or machines>\n" +
            "Factions: <yes or no. Say yes ONLY if distinct organized groups would naturally compete in this story. A murder mystery, a siege/escape, or a dungeon needs none>\n" +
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
        enemyRoles: List<String> = EnemyTemplates.ROLES
    ): String =
        "You are the lead designer of a tabletop role-playing campaign. Using the brief, write the SKIN: the setting's words for game things. You only choose names. You never change rules, numbers or dice.\n" +
        "Output exactly these labeled lines and nothing else:\n" +
        "Species: <4 to 6 playable kinds of characters for this setting, 1 to 3 words each, separated by semicolons>\n" +
        "Class names: <for each base class write base=Setting Name, separated by semicolons. Base classes: ${baseClasses.joinToString("; ")}>\n" +
        "Weapon names: <for each base weapon write base=Setting Name, separated by semicolons. Base weapons: ${baseWeapons.joinToString("; ")}>\n" +
        "Spell names: <for each base spell write base=Setting Name, separated by semicolons. If the setting has no magic, name them as gadgets, tools, tricks or abilities that fit. Base spells: ${baseSpells.joinToString("; ")}>\n" +
        "Armor names: Light=<name>; Medium=<name>; Heavy=<name>; Shield=<name>\n" +
        "Enemy names: <for each role write role=Name; Name; Name, 2 or 3 names that fit this story's enemies. Roles: ${enemyRoles.joinToString("; ")}>\n" +
        "Currency: <singular and plural, for example credit and credits>\n" +
        "Rules: Every name is 1 to 3 words, plain and easy to say, with no numbers. Use each base item exactly once, written exactly as given on the left of =. Match the setting and tone. Do not reuse names of people or places from the brief. If the setting is ordinary fantasy, write each base name unchanged."

    fun world(p: BuildPlan): String {
        val building = p.locationType == "building" || p.isEscapeOrSiege
        val lore = when (p.lore) {
            "none" -> "Do not write any LORE blocks."
            "brief" -> "Then write exactly one block, LORE: <title> followed by 2 to 4 sentences about the history that matters most to this story."
            else -> "Then write exactly three blocks, each LORE: <title> followed by 2 to 4 sentences, covering the world's history, how power, magic or technology works, and daily life or culture."
        }
        return BASE + "Using the brief, write the setting. Output OVERVIEW: followed by one paragraph of 80 to 120 words describing " +
                (if (building) "the place and the situation as the player first experiences it" else "the world as a newcomer first experiences it") +
                ". $lore Use plain text, no lists." + style(p)
    }

    fun factions(p: BuildPlan = BuildPlan()): String = BASE + "Design 2 to 4 factions that want different things and conflict with each other. " +
            "Output each one in exactly this form:\nFACTION: <name>\nGoal: <what they want>\nLeader: <a named person and a short description>\n" +
            "Methods: <how they pursue it>\nResources: <what they have>\nDM only: <a secret the faction hides>" + style(p) + UNIQUE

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

    private const val HERO_FORM =
        "CHARACTER:\nName: <name>\nRace: <race from SKIN Species>\n" +
        "Class: <class from SKIN Class names>\n" +
        "Level: 1\nHP: <number>\nAC: <number>\nSpeed: <number, usually 30>\nSaves: <2 proficient saving throws, for example STR, CON>\n" +
        "Abilities: STR 10, DEX 14, CON 12, INT 10, WIS 13, CHA 8 (use 15, 14, 13, 12, 10, 8 assigned to suit the class)\n" +
        "Skills: <3 or 4 proficient skills with modifiers, for example Stealth +4, Perception +3>\n" +
        "Attacks: <1 to 3 weapons from SKIN Weapon names with +bonus and damage>\n" +
        "Spells: <up to 4 from SKIN Spell names, each as name (level), or none>\n" +
        "Spell slots: <only if class uses spells/abilities: slot count e.g. 2. Otherwise none>\n" +
        "Inventory: <short setting-appropriate list with quantities>\n" +
        "Gold: <number or currency>\nBackground: <1 or 2 sentences>\nPersonality: <1 sentence>\nGoal: <one personal goal>"

    const val HERO = BASE + "You are creating the player character: a level 1 hero who fits the setting and has a believable reason to be at the starting location when the story begins. " +
            "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. " +
            "If no name was chosen, use the NAME STYLE and never reuse a name from NAMES SO FAR. " +
            HERO_SKIN_LINE +
            "Output exactly:\n$HERO_FORM"

    fun hero(p: BuildPlan): String {
        val nameInstruction = if (p.naming.equals("themed", ignoreCase = true)) {
            "If no name was chosen, pick a fitting themed name and never reuse a name from NAMES SO FAR. "
        } else {
            "If no name was chosen, use the NAME STYLE and never reuse a name from NAMES SO FAR. "
        }
        if (p.isOpenWorld) {
            return BASE + "You are creating the player character: an ordinary level 1 person who fits the setting and has an everyday reason to be at the starting location (lives, works, or just arrived there). " +
                    "The character has a trade, a modest personal want (a boat, a debt paid, a better job), and NO tragic backstory, NO secret heritage, NO destiny, and is not special or chosen. " +
                    "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. " +
                    nameInstruction +
                    HERO_SKIN_LINE +
                    "Output exactly:\n$HERO_FORM"
        }
        if (p.naming.equals("themed", ignoreCase = true)) {
            return BASE + "You are creating the player character: a level 1 hero who fits the setting and has a believable reason to be at the starting location when the story begins. " +
                    "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. " +
                    nameInstruction +
                    HERO_SKIN_LINE +
                    "Output exactly:\n$HERO_FORM"
        }
        return HERO
    }

    fun npcs(p: BuildPlan): String {
        val form = "NPC: <name>\nRole: <job or relationship>\n" +
                (if (p.factions) "Faction: <faction name or none>\n" else "") +
                "Found at: <place name>\nPersonality: <how they act>\nVoice: <their speaking tone and speech patterns>\nMotivation: <what they want or fear right now>\n" +
                (if (p.isMystery) "Alibi: <what they claim they were doing>\n" else "") +
                "Knows: <useful facts or operational info they share willingly>\n" +
                "Stats: <short stat line, for example: Level 1 commoner, HP 6, AC 10, fists +1>\nDM only: <their real secret>"
        return when {
            p.isMystery -> {
                BASE + "Design the cast of a murder mystery: exactly ${p.cast} named NPCs. One is the VICTIM (Role includes the word victim, Status: dead, found at the place where the body lies). " +
                        "The others are suspects and witnesses who were all present, each with a reason to want the victim gone or to hide something. " +
                        "Do not decide who the killer is yet. Tie each NPC to a place from the list. " +
                        "CRITICAL: No two named characters (hero, victim, suspects, witnesses) may share a surname unless they are explicitly specified as related family members. Every unrelated character MUST have a unique surname. " +
                        "Output each one in exactly this form (add a Status line for the victim only):\n$form" +
                        style(p) + UNIQUE
            }
            p.isEscapeOrSiege -> {
                BASE + "Design ${p.cast} named survivor NPCs tied to places from the list. " +
                        "CRITICAL ESCAPE/SIEGE RULE: Survivors cooperate by default! Allies want to survive and freely share basic operational facts (how elevators, doors, generators, or radios work) without demanding bribes, safe-passage deals, or persuasion checks. " +
                        "Conflict comes from dwindling supplies (scarcity) and at most one covert saboteur—never from allies gatekeeping basic survival steps. " +
                        "Every unrelated character MUST have a unique surname. Output each one in exactly this form:\n$form" +
                        NO_GATES_RULES + style(p) + UNIQUE
            }
            else -> {
                BASE + "Design ${p.cast} named NPCs, including at least two ordinary people the player can meet early. Tie every NPC to a place from the list" +
                        (if (p.factions) " and to a faction. Include each faction's leader, using the name exactly as given. Every other NPC needs a new name that is not in NAMES SO FAR" else ". Every NPC needs a new name that is not in NAMES SO FAR") +
                        ". CRITICAL: Every unrelated character MUST have a unique surname. An NPC may charge a cost for extra help, but never block the only route forward. " +
                        "Output each one in exactly this form:\n$form" + NO_GATES_RULES + style(p)
            }
        }
    }

    fun story(p: BuildPlan): String {
        val common = BASE + "You are plotting the backbone of the campaign. Using everything provided, write the plot. Use only names from the lists. " +
                "The PLAYER CHARACTER is the hero the user plays. Never treat them as an NPC, and never give the player a task that involves talking to themselves. " +
                "Length guide: One-shot is a tight story of about 3 sessions, Short arc is about 8 sessions, Long campaign is a large story with a big finale. " +
                NO_GATES_RULES
        val clueInstructions = "Then 2 or 3 blocks (MAXIMUM 3 secrets) like:\n" +
                "SECRET: <short title>\nTruth: <the hidden fact; optional complication, never required to progress>\nRevealed by: <at least 2 routes from search, talk, skill, or item>\n\n" +
                "Then 6 blocks (at least 2 clues pointing to EACH secret, using different routes) like:\n" +
                "CLUE: <short title>\nClue: <concrete fact or item the player discovers>\nFound at: <place or NPC name from the lists>\nRoute: <search, talk, skill, or item>\nPoints to: <exact secret title>\n\n"
        val questForm = "QUEST: <title>\nStatus: active\nGoal: <the first task the player is given>\n" +
                "Steps: <3 to 5 steps in order, separated by semicolons, each naming a place or NPC from the lists>\n" +
                "Routes: <two ways to do the first step, separated by semicolons>\n" +
                "Reward: <XP and gold, or an item>\n" +
                "Deadline: <only for job-board jobs, in the campaign's clock unit, otherwise none>\n" +
                "Next: <the first concrete step with at least 2 ways to approach it, naming a place or NPC from the lists>\n\n"
        val tail = if (p.drive.equals("job board", ignoreCase = true)) {
            "Then 3 JOB blocks (first active, others offered) like:\n" +
            "JOB: <title>\nStatus: <active for the first job, offered for the others>\nGoal: <what this paid contract requires>\n" +
            "Giver: <NPC name from the lists>\nTarget place: <place name from the lists>\n" +
            "Steps: <3 to 5 steps in order, separated by semicolons, each naming a place or NPC from the lists>\n" +
            "Routes: <two ways to do the first step, separated by semicolons>\n" +
            "Reward: <XP and gold, or an item>\n" +
            "Deadline: <in ${p.clockUnit.ifBlank { "days" }}, for example 3 days>\n" +
            "Next: <the first concrete step with at least 2 ways to approach it>\n\n" +
            "Keep every field to one or two sentences. Output only the blocks."
        } else {
            "Then 3 QUEST blocks (1 active Main Quest + 2 offered Side Quests tied to specific NPCs and places) like:\n" + questForm +
            "Keep every field to one or two sentences. Output only the blocks."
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
            return common + "This is an open-world sandbox campaign. The player character is an ordinary person, not chosen, destined, special, related to anyone important, or carrying a mystery. " +
                    "Output these blocks:\n" +
                    "WORLD STATE:\nThreat: <the major threat or tension in the region, written as background events already happening that locals talk about in rumors. It does not revolve around the player.>\n" +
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

        return common + "Output these blocks:\n" +
                "ARC:\nHook: <the event that pulls the player character in>\nFirst act: <...>\nSecond act: <...>\nThird act: <...>\nVillain plan: <...>\nTwist: <optional twist, never required for progress>\nFinale: <...>\n" +
                "Current beat: <what the player's first steps should lead to>\n\n" +
                clueInstructions + tail
    }

    const val OPENING = BASE + "You are now the Dungeon Master opening the campaign for one player. Using the material provided, write the first scene. " +
            "The player knows nothing about this world except what their character would know, so the opening must orient them. Output exactly:\n" +
            "SCENE:\nLocation: <where>\nPresent: <the player character and anyone else there>\nTime: <time of day>\nSituation: <1 or 2 sentences>\n" +
            "NARRATION:\n<Write 220 to 280 words in second person, speaking to the player, in three parts with no labels. " +
            "Part 1, about 90 words: who the character is and why they are here right now, using their background and goal, the event from STORY HOOK that set things in motion, and what is at stake, all as the character would know it. " +
            "Part 2, about 100 words: the place as the player sees it right now, in plain concrete description. Name at most two NPCs, and the first time you name one, say in a few words who they are and what they are to the player. Only mention places from PLACES, and say what each one is. " +
            "Part 3: end on a decision point, then give exactly 3 numbered options written as '1.' '2.' '3.' on separate lines, and write nothing after them.> " +
            "Rules: Never reveal anything marked DM only and never state the solution or the twist. Do not mention an oath, order, god, faction, curse or law unless you explain it in the same sentence. Do not use any name that is not in the material."

    fun opening(p: BuildPlan): String {
        if (p.isOpenWorld) {
            return BASE + "You are now the Dungeon Master opening an open-world sandbox campaign for one player. Using the material provided, write the first scene. " +
                    "The first scene is an ordinary moment in the starting location: a place, a few locals, a small problem or errand, and rumors in the background (one line, no stakes spoken aloud). " +
                    "Do not state the main threat or what is at stake in the world. Output exactly:\n" +
                    "SCENE:\nLocation: <where>\nPresent: <the player character and anyone else there>\nTime: <time of day>\nSituation: <1 or 2 sentences>\n" +
                    "NARRATION:\n<Write 220 to 280 words in second person, speaking to the player, in three parts with no labels. " +
                    "Part 1, about 90 words: who the character is and why they are here right now doing an ordinary task or errand, using their background and goal, and a background rumor. " +
                    "Part 2, about 100 words: the place as the player sees it right now, in plain concrete description. Name at most two NPCs, and the first time you name one, say in a few words who they are and what they are to the player. Only mention places from PLACES, and say what each one is. " +
                    "Part 3: end on a decision point, then give exactly 3 numbered options written as '1.' '2.' '3.' on separate lines, and write nothing after them.> " +
                    "Rules: Never reveal anything marked DM only and never state the solution or the twist. Do not state the main threat. Do not mention an oath, order, god, faction, curse or law unless you explain it in the same sentence. Do not use any name that is not in the material."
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
    BuildRound("places", "Locations and rooms"),
    BuildRound("npcs", "NPCs and relationships"),
    BuildRound("hero", "Player character"),
    BuildRound("story", "Story, secrets and clues"),
    BuildRound("opening", "Opening scene")
)

class CampaignBuilder(
    private val dao: KbEntryDao,
    private val campaignDao: CampaignDao,
    private val characterDao: CharacterDao,
    private val relationDao: RelationDao? = null,
    private val call: suspend (system: String, input: String, settings: GenSettings) -> String,
    private val onStep: (String, Int) -> Unit
) {
    var job: kotlinx.coroutines.Job? = null

    companion object {
        private val header = Regex("^(OVERVIEW|ESCAPE STATE|WORLD STATE|LOCAL HOOKS|THREADS|LORE|FACTION|PLACE|NPC|ARC|SECRET|CLUE|QUEST|JOB|CHARACTER|SCENE|NARRATION)\\s*:\\s*(.*)$")
        private val named = setOf("LORE", "FACTION", "PLACE", "NPC", "SECRET", "CLUE", "QUEST", "JOB")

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
            val long = length.startsWith("Long", ignoreCase = true)
            if (!oneShot && (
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
            val sanitizedBlocks = blocks.map { b ->
                val cleanedBody = b.body.mapNotNull { line ->
                    if (!FORBIDDEN_GATE_REGEX.containsMatchIn(line)) {
                        line
                    } else {
                        val key = line.substringBefore(':', "").trim()
                        val value = line.substringAfter(':', "").trim()
                        if (key.equals("Revealed by", ignoreCase = true) || key.equals("Routes", ignoreCase = true)) {
                            "$key: Multiple routes available (search, talk, skill, or item)"
                        } else if (key.equals("Next", ignoreCase = true)) {
                            "$key: Search the area, talk with allies, or use a tool/skill to advance"
                        } else if (key.isNotBlank() && value.isNotBlank()) {
                            // Strip the offending gate clause while keeping the field key valid
                            val cleanedVal = value
                                .replace(Regex("\\bdemands\\b[^.;]*", RegexOption.IGNORE_CASE), "insists on a trade or favor for")
                                .replace(Regex("\\bonly if\\b[^.;]*", RegexOption.IGNORE_CASE), "through investigation or dialogue")
                                .replace(Regex("\\bmust pass an? [a-z]*\\s*check\\b[^.;]*", RegexOption.IGNORE_CASE), "via search, talk, skill, or item")
                                .replace(Regex("\\bwill only reveal\\b[^.;]*", RegexOption.IGNORE_CASE), "can be learned")
                                .replace(Regex("\\brefuses to [a-z ]+ unless\\b[^.;]*", RegexOption.IGNORE_CASE), "drives a hard bargain before helping, though other routes exist")
                                .replace(Regex("\\bonly way to\\b[^.;]*", RegexOption.IGNORE_CASE), "one way to")
                                .replace(Regex("\\bcannot proceed unless\\b[^.;]*", RegexOption.IGNORE_CASE), "can proceed by multiple routes")
                                .trim()
                            if (cleanedVal.isBlank()) null else "$key: $cleanedVal"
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

            val allLocations = (placeNames + npcNames).ifEmpty { listOf("Main Area", "Side Room") }
            val routeCycle = listOf("search", "talk", "skill", "item")
            var synthCounter = 1

            for ((sIdx, sec) in keptSecrets.withIndex()) {
                val secTitle = sec.name.trim()
                val secLower = secTitle.lowercase()
                val secTruth = sec.body.firstOrNull { it.startsWith("Truth:", ignoreCase = true) }
                    ?.substringAfter(':')?.trim() ?: "something hidden is going on"

                val matching = existingClues.filter { c ->
                    val pts = c.body.firstOrNull { it.startsWith("Points to:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim()?.lowercase().orEmpty()
                    pts.isNotBlank() && (pts.contains(secLower) || secLower.contains(pts))
                }.toMutableList()

                while (matching.size < 2) {
                    val usedRoutes = matching.mapNotNull { c ->
                        c.body.firstOrNull { it.startsWith("Route:", ignoreCase = true) }?.substringAfter(':')?.trim()?.lowercase()
                    }.toSet()
                    val pickedRoute = routeCycle.firstOrNull { it !in usedRoutes } ?: routeCycle[(sIdx + matching.size) % routeCycle.size]
                    val pickedLoc = when (pickedRoute) {
                        "talk" -> npcNames.getOrElse((sIdx + matching.size) % maxOf(1, npcNames.size)) { allLocations.first() }
                        else -> placeNames.getOrElse((sIdx + matching.size) % maxOf(1, placeNames.size)) { allLocations.first() }
                    }
                    val newClue = RawBlock(
                        kind = "CLUE",
                        name = "${secTitle} Lead ${matching.size + 1}",
                        body = listOf(
                            "Clue: Observable trace pointing toward $secTitle",
                            "Found at: $pickedLoc",
                            "Route: $pickedRoute",
                            "Points to: $secTitle"
                        )
                    )
                    existingClues.add(newClue)
                    matching.add(newClue)
                    synthCounter++
                }
            }

            // Ensure every clue has a normalized Route line and uses at least 2 distinct routes overall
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
                    val k0 = kind
                    if (k0 != null) out.add(RawBlock(k0, name, body))
                    val newKind = h.groupValues[1]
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

        fun extractSurname(fullName: String): String? {
            val clean = fullName.substringBefore('(').substringBefore(',').trim()
            val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() && it[0].isUpperCase() }
            if (words.size >= 2) {
                val lastWord = words.last().trim()
                if (lastWord.length > 1 && lastWord.all { it.isLetter() || it == '\'' || it == '-' }) {
                    return lastWord
                }
            }
            return null
        }

        fun isExplicitlyRelated(b: RawBlock): Boolean {
            val text = (b.name + " " + b.body.joinToString(" ")).lowercase()
            return RELATION_KEYWORDS.any { text.contains(it) }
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
                    val newName = oldName.replace(currentSurname, newSurname)

                    val newBody = b.body.map { line ->
                        line.replace(oldName, newName).replace(currentSurname, newSurname)
                    }

                    RawBlock(b.kind, newName, newBody)
                } else {
                    usedSurnames.add(lowerSurname)
                    b
                }
            }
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

    private suspend fun persist(campaignId: String, state: JSONObject) {
        val c = campaignDao.getById(campaignId) ?: return
        campaignDao.save(c.copy(buildState = state.toString(), updatedAt = System.currentTimeMillis()))
    }

    suspend fun run(campaignId: String) {
        val kbId = campaignKbId(campaignId)
        val camp = campaignDao.getById(campaignId) ?: throw IllegalStateException("Campaign not found.")
        val state = JSONObject(camp.buildState.ifBlank { "{}" })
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

            onStep(round.id, 1)
            try {
                when (round.id) {
                    "classify" -> roundClassify(state, input)
                    "brief" -> roundBrief(campaignId, state, input)
                    "skin" -> roundSkin(campaignId, state, plan)
                    "world" -> roundWorld(kbId, state, plan)
                    "factions" -> roundFactions(kbId, state, plan)
                    "places" -> roundPlaces(kbId, state, plan)
                    "npcs" -> roundNpcs(kbId, state, plan)
                    "hero" -> roundHero(kbId, state, plan, input)
                    "story" -> roundStory(kbId, state, plan, input)
                    "opening" -> roundOpening(kbId, state, plan)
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
        state.put("complete", true)
        persist(campaignId, state)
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
        entries.filter { it.topic == "NPCs" }.forEach { names.add(it.title) }
        return if (names.isEmpty()) "none" else names.joinToString(", ")
    }

    private fun ctx(state: JSONObject, plan: BuildPlan): String = buildString {
        append("BRIEF:\n").append(state.optString("brief")).append("\n\n")
        if (plan.archetype.isNotBlank()) append("ARCHETYPE: ").append(plan.archetype).append("\n")
        if (!plan.naming.equals("themed", ignoreCase = true) && plan.nameStyle.isNotBlank()) {
            append("NAME STYLE: ").append(plan.nameStyle).append("\n")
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

    fun makePlan(f: Map<String, String>, input: BuildInput, classifiedArchetype: String = ""): BuildPlan {
        val lf = f.mapKeys { it.key.lowercase() }
        val oneShot = input.length.equals("One-shot", ignoreCase = true)
        val long = input.length.startsWith("Long", ignoreCase = true)
        val archetype = classifiedArchetype.ifBlank { classifyPremise(input.idea, input.genres, f, input.length) }
        val rawStructure = lf["structure"].orEmpty().lowercase()
        val mystery = archetype == "mystery" || input.genres.any { it.contains("mystery", ignoreCase = true) }
        val escapeSiege = archetype == "escape_siege"
        val dungeon = archetype == "dungeon"
        val openWorld = !mystery && !escapeSiege && !dungeon && !oneShot && (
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
        val wantsFactions = lf["factions"].orEmpty().trim().lowercase().startsWith("yes") || knobs.drive == "faction war"
        val loreRaw = lf["lore"].orEmpty().trim().lowercase()
        val lore = when {
            oneShot || escapeSiege || loreRaw.startsWith("none") -> "none"
            loreRaw.startsWith("full") && long -> "full"
            else -> "brief"
        }
        fun num(key: String, def: Int, lo: Int, hi: Int): Int =
            (Regex("\\d+").find(lf[key].orEmpty())?.value?.toIntOrNull() ?: def).coerceIn(lo, hi)
        val locType = lf["location type"].orEmpty().lowercase()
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
            factions = wantsFactions && !oneShot && !mystery && !escapeSiege && !dungeon,
            lore = lore,
            places = num("place count", if (escapeSiege) 5 else if (oneShot) 6 else 5, 3, 8),
            cast = num("cast size", if (escapeSiege) 5 else if (oneShot) 6 else 7, 4, 9),
            nameStyle = if (knobs.naming == "themed") "" else NAME_STYLES.shuffled().take(2).joinToString(" and "),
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
        val preClassified = state.optString("archetype").ifBlank {
            classifyPremise(input.idea, input.genres, emptyMap(), input.length)
        }
        val request = buildString {
            append("REQUEST: ").append(input.idea.ifBlank { "(none: surprise me with something original)" })
            if (input.genres.isNotEmpty()) append("\nGENRE HINTS: ").append(input.genres.joinToString(", "))
            append("\nCLASSIFIED ARCHETYPE: ").append(preClassified)
            append("\nCAMPAIGN LENGTH: ").append(input.length)
            if (input.name.isNotBlank()) append("\nTITLE: ").append(input.name)
        }
        val f = NoteFormat.parseContent(call(BuilderPrompts.BRIEF, request, DndConfig.BUILD_BRIEF))
        val lf = f.mapKeys { it.key.lowercase() }
        if (lf["premise"].isNullOrBlank() && lf["conflict"].isNullOrBlank()) {
            throw IllegalStateException("The design brief could not be read. Tap Resume to try it again.")
        }
        val finalArchetype = if (preClassified != "adventure") preClassified else classifyPremise(input.idea, input.genres, f, input.length)
        state.put("archetype", finalArchetype)
        state.put("brief", f.entries.filter { it.key != "Notes" }.joinToString("\n") { "${it.key}: ${cap(one(it.value), 300)}" })
        val plan = makePlan(f, input, finalArchetype)
        state.put("plan", plan.toJson())
        state.put("knobs", plan.knobs.toJson())

        var title = lf["title"].orEmpty().trim().trim('"')
        if (title.isBlank()) title = input.name.ifBlank { "Untitled Campaign" }
        val camp = campaignDao.getById(campaignId)
        if (camp != null) {
            campaignDao.save(camp.copy(name = cap(title, 60), buildState = state.toString(), updatedAt = System.currentTimeMillis()))
        }
    }

    private suspend fun roundSkin(campaignId: String, state: JSONObject, plan: BuildPlan) {
        val briefText = state.optString("brief")
        val userPrompt = buildString {
            append("BRIEF:\n").append(briefText).append("\n\n")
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
        val validation = SkinValidator.validate(rawSkin, briefNamesToAvoid = briefNamesToAvoid)
        state.put("skin", validation.skin.toJson())
        state.put("aliasMap", JSONObject(validation.skin.buildAliasMap()))
        CampaignAliasResolver.setActiveSkin(campaignId, validation.skin, plan.knobs, legacyMode = false)
    }

    private suspend fun roundWorld(kbId: String, state: JSONObject, plan: BuildPlan) {
        val raw = call(BuilderPrompts.world(plan), ctx(state, plan), DndConfig.WORLD_BUILD)
        clearTopics(kbId, "World", "Lore")

        val overview = raw.substringBefore("LORE:").trim().removePrefix("OVERVIEW:").trim()
        saveNoteData(kbId, "World", "LORE", "World Overview", mapOf("Notes" to cap(one(overview), 400)), pinned = true)

        val patch = NoteFormat.parsePatch(raw).filter { it.kind == "LORE" && it.name.isNotBlank() }
        patch.forEach { b ->
            val text = b.fields.firstOrNull { it.first == "Notes" }?.second ?: b.fields.firstOrNull()?.second.orEmpty()
            saveNoteData(kbId, "Lore", "LORE", b.name.ifBlank { "Lore" }, mapOf("Notes" to cap(one(text), 400)))
        }
    }

    private suspend fun roundFactions(kbId: String, state: JSONObject, plan: BuildPlan) {
        if (!plan.factions) return
        val prompt = ctx(state, plan) + "\n\nNAMES SO FAR: ${namesSoFar(dao.getAllForKb(kbId), plan)}"
        val blocks = generate(BuilderPrompts.factions(plan), prompt, DndConfig.WORLD_BUILD, "FACTION", 2)
        clearTopics(kbId, "Factions")
        blocks.take(4).forEach { b ->
            if (b.name.isNotBlank()) {
                val m = fieldsOf(b)
                saveNoteData(kbId, "Factions", "FACTION", b.name, m)
            }
        }
    }

    private suspend fun roundPlaces(kbId: String, state: JSONObject, plan: BuildPlan) {
        val prompt = ctx(state, plan) + "\n\nPLACES NEEDED: ${plan.places}"
        val blocks = generate(BuilderPrompts.places(plan), prompt, DndConfig.WORLD_BUILD, "PLACE", plan.places)
        clearTopics(kbId, "Locations")
        blocks.take(8).forEach { b ->
            if (b.name.isNotBlank()) {
                saveNoteData(kbId, "Locations", "LOCATION", b.name, fieldsOf(b))
            }
        }
    }

    private suspend fun roundNpcs(kbId: String, state: JSONObject, plan: BuildPlan) {
        val entries = dao.getAllForKb(kbId)
        val existingNames = entries.map { it.title }
        val prompt = ctx(state, plan) + "\n\nNAMES SO FAR: ${namesSoFar(entries, plan)}\n\n" +
                (if (plan.factions) "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\n" else "") +
                "PLACES:\n${digest(entries, "Locations", listOf("Description"))}"
        val rawBlocks = generate(BuilderPrompts.npcs(plan), prompt, DndConfig.WORLD_BUILD, "NPC", plan.cast)
        val deduped = deduplicateSurnames(rawBlocks, existingNames)
        clearTopics(kbId, "NPCs")
        deduped.take(9).forEach { b ->
            if (b.name.isNotBlank()) {
                val m = fieldsOf(b)
                if (plan.isEscapeOrSiege && !m.containsKey("Attitude")) {
                    m["Attitude"] = "friendly (+2)"
                }
                saveNoteData(kbId, "NPCs", "NPC", b.name, m)
            }
        }
    }

    private suspend fun roundHero(kbId: String, state: JSONObject, plan: BuildPlan, input: BuildInput) {
        clearTopics(kbId, "Player")
        if (input.ownCharacter && input.charName.isNotBlank()) {
            val fieldsMap = LinkedHashMap<String, String>()
            if (input.charRace.isNotBlank()) fieldsMap["Race"] = input.charRace
            if (input.charClass.isNotBlank()) fieldsMap["Class"] = input.charClass
            fieldsMap["Level"] = "1"
            if (input.charHp.isNotBlank()) fieldsMap["HP"] = input.charHp
            if (input.charNotes.isNotBlank()) fieldsMap["Notes"] = input.charNotes
            saveNoteData(kbId, "Player", "LORE", input.charName, fieldsMap, pinned = false)
            return
        }

        val skin = CampaignSkin.fromJson(state.optJSONObject("skin"))
        val skinBlock = skin?.toHeroPromptBlock()?.let { "\n\n$it" } ?: ""
        val nameChoice = if (input.charName.isNotBlank()) "Name: ${input.charName}" else "Name: pick a fitting name"
        val raceChoice = if (input.charRace.isNotBlank()) "Race: ${input.charRace}" else "Race: any"
        val classChoice = if (input.charClass.isNotBlank()) "Class: ${input.charClass}" else "Class: any"
        val prompt = ctx(state, plan) + skinBlock + "\n\nNAMES SO FAR: ${namesSoFar(dao.getAllForKb(kbId), plan)}\n\n" +
                "PLAYER CHOICES:\n$nameChoice\n$raceChoice\n$classChoice"
        val blocks = generate(BuilderPrompts.hero(plan), prompt, DndConfig.BUILD_HERO, "CHARACTER", 1)
        val rawB = blocks.firstOrNull { it.kind == "CHARACTER" } ?: return
        val b = sanitizeHeroBlock(rawB, state.optString("brief"), skin)
        val m = fieldsOf(b)
        val name = b.name.ifBlank { m["Name"] ?: "Adventurer" }
        saveNoteData(kbId, "Player", "LORE", name, m, pinned = false)
    }

    private suspend fun roundStory(kbId: String, state: JSONObject, plan: BuildPlan, input: BuildInput) {
        val entries = dao.getAllForKb(kbId)
        val hero = entries.firstOrNull { it.topic == "Player" }
        val placeNames = entries.filter { it.topic == "Locations" }.map { it.title }
        val npcNames = entries.filter { it.topic == "NPCs" }.map { it.title }
        val skin = CampaignSkin.fromJson(state.optJSONObject("skin")) ?: CampaignSkin.defaultFantasy()
        val prompt = ctx(state, plan) + "\n\nCAMPAIGN LENGTH: ${input.length}\n\n" +
                "OVERVIEW:\n${entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()}\n\n" +
                "PLAYER CHARACTER: ${hero?.title.orEmpty()}\n${hero?.content.orEmpty()}\n\n" +
                (if (plan.factions) "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\n" else "") +
                "PLACES:\n${digest(entries, "Locations", listOf("Description", "Connected to"))}\n\n" +
                "NPCS:\n${digest(entries, "NPCs", listOf("Role", "Status", "Found at", "Motivation", "Alibi"))}"

        val firstKind = when {
            plan.isEscapeOrSiege -> "ESCAPE STATE"
            plan.isOpenWorld -> "WORLD STATE"
            else -> "ARC"
        }

        val baseStoryPrompt = BuilderPrompts.story(plan)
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
            if (b.kind == "JOB") {
                m["Status"] = if (idx == 0) "active" else "offered"
            } else if (!m.containsKey("Status")) {
                m["Status"] = if (idx == 0) "active" else "offered"
            } else if (idx == 0) {
                m["Status"] = "active"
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

    private suspend fun roundOpening(kbId: String, state: JSONObject, plan: BuildPlan) {
        val entries = dao.getAllForKb(kbId)
        val hero = entries.firstOrNull { it.topic == "Player" }
        val hook = entries.firstOrNull { it.title == "Escape State" || it.title == "Story Arc" || it.title == "World State" }
            ?.content?.lines()?.firstOrNull { it.contains(":") }
        val prompt = ctx(state, plan) + "\n\n" +
                "STORY HOOK:\n${hook?.removePrefix("DM only: ").orEmpty()}\n\n" +
                "PLAYER CHARACTER: ${hero?.title.orEmpty()}\n${hero?.content.orEmpty()}\n\n" +
                "PLACES:\n${digest(entries, "Locations", listOf("Description", "Connected to"))}\n\n" +
                "NPCS:\n${digest(entries, "NPCs", listOf("Role", "Found at"))}"
        var raw = ""
        repeat(2) { attempt ->
            val sys = if (attempt == 0) BuilderPrompts.opening(plan) else BuilderPrompts.opening(plan) + "\n\nYour previous opening did not end with 3 numbered options written '1.' '2.' '3.' on separate lines. You MUST end with exactly 3 numbered options."
            raw = call(sys, prompt, DndConfig.BUILD_OPENING)
            if (countOptions(raw) == 3 && raw.contains("SCENE:") && raw.contains("NARRATION:")) {
                saveNoteData(kbId, "DM Only: Story", "LORE", "Opening Scene", mapOf("Notes" to raw))
                return
            }
        }
        saveNoteData(kbId, "DM Only: Story", "LORE", "Opening Scene", mapOf("Notes" to raw))
    }

    private suspend fun clearTopics(kbId: String, vararg topics: String) {
        val set = topics.toSet()
        dao.getAllForKb(kbId).filter { it.topic in set }.forEach { dao.delete(it.id, kbId) }
    }

    private suspend fun saveNoteData(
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
        KbNotes.saveFromData(dao, kbId, null, noteData, pinned = pinned, topic = topic)
    }
}
