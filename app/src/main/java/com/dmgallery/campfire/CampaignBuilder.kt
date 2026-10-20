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
data class BuildStep(val id: String, val label: String, val state: Int) // 0 waiting, 1 running, 2 done, 3 failed
data class RawBlock(val kind: String, val name: String, val body: List<String>)

fun CampaignEntity.buildIncomplete(): Boolean {
    if (buildState.isBlank()) return false
    return try { !JSONObject(buildState).optBoolean("complete", false) } catch (t: Throwable) { false }
}

object BuilderPrompts {
    private const val STYLE = " Be concrete, specific and original. Give people and places distinctive names that fit the setting, " +
            "and avoid overused fantasy names such as Elara, Kael, Thorne, Lyra, Aldric, Seraphina, Blackthorn, Whisperwind and Shadowfen. " +
            "Keep every field to one or two sentences. Output only the requested blocks, with no introduction and no commentary."
    private const val UNIQUE = " Never reuse a name from NAMES SO FAR."

    const val BRIEF = "You are the lead designer of a tabletop role-playing campaign. Turn the request into a short design brief. " +
            "If the request is vague or empty, make confident creative choices and invent something original. " +
            "Output exactly these labeled lines and nothing else:\n" +
            "Title: <campaign name>\nGenre: <genre>\nTone: <tone>\nSetting: <where and when, 1 or 2 sentences>\n" +
            "Scale: <a village, a city, a region, a continent...>\nThemes: <3 themes>\n" +
            "Conflict: <the central problem driving the campaign, 1 or 2 sentences>\nAvoid: <things that should not appear>\n" +
            "Premise: <2 or 3 sentences that make a player want to begin>"

    const val WORLD = "You are the lead designer of a tabletop role-playing campaign. Using the brief, write the world. Output these blocks. " +
            "First, OVERVIEW: followed by one paragraph of 80 to 120 words describing the world as a newcomer first experiences it. " +
            "Then exactly three blocks, each written as LORE: <title> followed by 2 to 4 sentences. " +
            "Cover the world's history, how power, magic or technology works, and daily life or culture. Use plain text, no lists." + STYLE

    const val FACTIONS = "You are the lead designer of a tabletop role-playing campaign. Design 3 or 4 factions that want different things and conflict with each other. " +
            "Output each one in exactly this form:\nFACTION: <name>\nGoal: <what they want>\nLeader: <a named person and a short description>\n" +
            "Methods: <how they pursue it>\nResources: <what they have>\nDM only: <a secret the faction hides>" + STYLE + UNIQUE

    const val PLACES = "You are the lead designer of a tabletop role-playing campaign. Design 5 locations the player can visit, mixing safe and dangerous ones. " +
            "Output each one in exactly this form:\nPLACE: <name>\nDescription: <what it looks like and who uses it>\n" +
            "Connected to: <factions or places it is tied to>\nDM only: <something hidden here>" + STYLE + UNIQUE

    const val NPCS = "You are the lead designer of a tabletop role-playing campaign. Design 6 to 8 NPCs. " +
            "Include each faction's leader, using the name exactly as given in the faction list, and at least two ordinary people the player can meet early. " +
            "Every other NPC needs a new name that is not in NAMES SO FAR. Tie every NPC to a faction and a place from the lists. " +
            "Output each one in exactly this form:\nNPC: <name>\nRole: <job or position>\nFaction: <faction name or none>\nFound at: <place name>\n" +
            "Personality: <how they act>\nMotivation: <what they want right now>\nKnows: <useful information they hold>\n" +
            "Stats: <short stat line, for example: Level 2 guard, HP 13, AC 14, spear +4>\nDM only: <a secret>" + STYLE

    const val STORY = "You are plotting the backbone of a tabletop role-playing campaign. Using everything provided, write the plot. " +
            "Use only names from the lists. The main antagonist must be one of the listed NPCs or faction leaders. " +
            "Length guide: One-shot is a tight story of about 3 sessions, Short arc is about 8 sessions, Long campaign is a large story with a big finale. Output these blocks:\n" +
            "ARC:\nHook: <the event that pulls the player in>\nFirst act: <...>\nSecond act: <...>\nThird act: <...>\nVillain plan: <...>\nTwist: <...>\nFinale: <...>\n" +
            "Current beat: <what the player's first steps should lead to>\n\n" +
            "Then 3 or 4 blocks like:\nSECRET: <short title>\nTruth: <the hidden fact>\nRevealed by: <what the player must do or find>\n\n" +
            "Then 6 to 8 blocks like:\nCLUE: <short title>\nClue: <what the player discovers>\nFound at: <place or NPC name>\nPoints to: <secret title>\n\n" +
            "Then exactly one block:\nQUEST: <title>\nStatus: active\nGoal: <the first task the player is given>\nNext: <the first concrete step>\n\n" +
            "Keep every field to one or two sentences. Output only the blocks."

    const val HERO = "You are creating the player character for a tabletop role-playing campaign. Make a level 1 character who fits the setting and has a reason to be drawn into the story's hook. " +
            "The player has chosen the values listed under PLAYER CHOICES. Keep every chosen value exactly, and fill in everything else. Output exactly:\n" +
            "CHARACTER:\nName: <name>\nRace: <race>\nClass: <class>\nLevel: 1\nHP: <number>\nAC: <number>\n" +
            "Abilities: STR 10, DEX 14, CON 12, INT 10, WIS 13, CHA 8 (use 15, 14, 13, 12, 10, 8 assigned to suit the class)\n" +
            "Skills: <3 or 4 proficient skills with modifiers, for example Stealth +4>\nEquipment: <short list>\n" +
            "Background: <1 or 2 sentences>\nPersonality: <1 sentence>\nGoal: <one personal goal that connects to the campaign>"

    const val OPENING = "You are the Dungeon Master opening a campaign. Using the material provided, set the first scene. Output exactly:\n" +
            "SCENE:\nLocation: <where>\nPresent: <the player character and anyone else there>\nTime: <time of day>\nSituation: <1 or 2 sentences>\n" +
            "NARRATION:\n<Write 120 to 180 words in second person, speaking to the player. Plain, concrete description that starts at the player's first moment in the story " +
            "and ends at a decision point. Then give 2 or 3 short numbered options, then say they can also do something else.>"
}

class CampaignBuilder(
    private val dao: KbEntryDao,
    private val campaignDao: CampaignDao,
    private val call: suspend (system: String, input: String, settings: GenSettings) -> String,
    private val onStep: (String, Int) -> Unit
) {
    companion object {
        val ROUNDS = listOf(
            BuildRound("brief", "Design brief"),
            BuildRound("world", "World and lore"),
            BuildRound("factions", "Factions"),
            BuildRound("places", "Locations"),
            BuildRound("npcs", "Characters and NPCs"),
            BuildRound("story", "Story and secrets"),
            BuildRound("hero", "Your character"),
            BuildRound("opening", "Opening scene")
        )
    }

    private val header = Regex("^(OVERVIEW|LORE|FACTION|PLACE|NPC|ARC|SECRET|CLUE|QUEST|CHARACTER|SCENE|NARRATION)\\s*:\\s*(.*)$")
    private val named = setOf("LORE", "FACTION", "PLACE", "NPC", "SECRET", "CLUE", "QUEST")

    // ---------- helpers ----------
    private fun one(s: String) = s.replace(Regex("\\s+"), " ").trim()
    private fun cap(s: String, n: Int) = if (s.length > n) s.take(n).trimEnd() + "…" else s

    private fun parseBlocks(raw: String): List<RawBlock> {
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

    private fun fieldsOf(b: RawBlock): LinkedHashMap<String, String> {
        val m = NoteFormat.parseContent(b.body.joinToString("\n"))
        for (k in m.keys.toList()) m[k] = cap(one(m[k].orEmpty()), 400)
        return m
    }

    private suspend fun generate(system: String, input: String, s: GenSettings, required: String, min: Int): List<RawBlock> {
        var blocks = parseBlocks(call(system, input, s))
        if (blocks.count { it.kind == required } < min) {
            blocks = parseBlocks(
                call(system, input + "\n\nYour last answer was not in the required format. Start each block with its header in capital letters, for example $required:", s)
            )
        }
        if (blocks.count { it.kind == required } < min) {
            throw IllegalStateException("The model's answer for this step could not be read. Tap Resume to try it again.")
        }
        return blocks
    }

    private suspend fun save(kbId: String, topic: String, title: String, content: String, pinned: Boolean = false) {
        val now = System.currentTimeMillis()
        dao.save(KbEntryEntity(UUID.randomUUID().toString(), kbId, topic, title.take(60), content.trim(), pinned, now, now))
    }

    private suspend fun clearTopics(kbId: String, vararg topics: String) {
        dao.getAllForKb(kbId).filter { it.topic in topics }.forEach { dao.delete(it.id, kbId) }
    }

    private fun digest(entries: List<KbEntryEntity>, topic: String, keys: List<String>): String =
        entries.filter { it.topic == topic }.joinToString("\n") { e ->
            val m = NoteFormat.parseContent(e.content)
            "- ${e.title}: " + keys.mapNotNull { k -> m[k]?.let { cap(it, 100) } }.joinToString(" | ")
        }

    private fun namesSoFar(entries: List<KbEntryEntity>): String {
        val names = ArrayList<String>()
        for (e in entries.filter { it.topic in setOf("Factions", "Locations", "NPCs") }) {
            names.add(e.title)
            if (e.topic == "Factions") {
                NoteFormat.parseContent(e.content)["Leader"]?.let { names.add(it.substringBefore(',').substringBefore('(').trim()) }
            }
        }
        return names.joinToString(", ").ifBlank { "(none yet)" }
    }

    private suspend fun persist(campaignId: String, state: JSONObject) {
        val c = campaignDao.getById(campaignId) ?: return
        campaignDao.save(c.copy(buildState = state.toString(), updatedAt = System.currentTimeMillis()))
    }

    // ---------- the run ----------
    suspend fun run(campaignId: String) {
        val kbId = campaignKbId(campaignId)
        val camp = campaignDao.getById(campaignId) ?: throw IllegalStateException("Campaign not found.")
        val state = JSONObject(camp.buildState.ifBlank { "{}" })
        val input = BuildInput.fromJson(state.optJSONObject("input") ?: JSONObject())
        val done = HashSet<String>()
        state.optJSONArray("done")?.let { for (i in 0 until it.length()) done.add(it.getString(i)) }

        for (round in ROUNDS) {
            if (round.id in done) { onStep(round.id, 2); continue }
            onStep(round.id, 1)
            try {
                when (round.id) {
                    "brief" -> roundBrief(campaignId, state, input)
                    "world" -> roundWorld(kbId, state)
                    "factions" -> roundFactions(kbId, state)
                    "places" -> roundPlaces(kbId, state)
                    "npcs" -> roundNpcs(kbId, state)
                    "story" -> roundStory(kbId, state, input)
                    "hero" -> roundHero(kbId, state, input)
                    "opening" -> roundOpening(kbId, state)
                }
            } catch (t: Throwable) {
                onStep(round.id, if (t is CancellationException) 0 else 3)
                throw t
            }
            done.add(round.id)
            state.put("done", JSONArray(done.toList()))
            persist(campaignId, state)
            onStep(round.id, 2)
        }
        state.put("complete", true)
        persist(campaignId, state)
    }

    // ---------- the rounds ----------
    private suspend fun roundBrief(campaignId: String, state: JSONObject, input: BuildInput) {
        val request = buildString {
            append("REQUEST: ").append(input.idea.ifBlank { "(none: surprise me with something original)" })
            if (input.genres.isNotEmpty()) append("\nGENRE HINTS: ").append(input.genres.joinToString(", "))
            append("\nCAMPAIGN LENGTH: ").append(input.length)
            if (input.name.isNotBlank()) append("\nTITLE: ").append(input.name)
        }
        val f = NoteFormat.parseContent(call(BuilderPrompts.BRIEF, request, DndConfig.BUILD_BRIEF))
        if (f["Premise"].isNullOrBlank() && f["Conflict"].isNullOrBlank()) {
            throw IllegalStateException("The design brief could not be read. Tap Resume to try it again.")
        }
        state.put("brief", f.entries.filter { it.key != "Notes" }.joinToString("\n") { "${it.key}: ${cap(one(it.value), 300)}" })
        val c = campaignDao.getById(campaignId)
        if (c != null) {
            campaignDao.save(
                c.copy(
                    name = input.name.ifBlank { cap(f["Title"] ?: c.name, 50) },
                    premise = cap(f["Premise"] ?: input.idea, 400)
                )
            )
        }
    }

    private suspend fun roundWorld(kbId: String, state: JSONObject) {
        val blocks = generate(BuilderPrompts.WORLD, "BRIEF:\n${state.optString("brief")}", DndConfig.WORLD_BUILD, "OVERVIEW", 1)
        clearTopics(kbId, "World", "Lore")
        blocks.firstOrNull { it.kind == "OVERVIEW" }?.let {
            save(kbId, "World", "World Overview", cap(one(it.body.joinToString(" ")), 900), pinned = true)
        }
        blocks.filter { it.kind == "LORE" }.take(3).forEach {
            save(kbId, "Lore", it.name.ifBlank { "Lore" }, cap(one(it.body.joinToString(" ")), 700))
        }
    }

    private suspend fun roundFactions(kbId: String, state: JSONObject) {
        val entries = dao.getAllForKb(kbId)
        val overview = entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()
        val input = "BRIEF:\n${state.optString("brief")}\n\nWORLD OVERVIEW:\n$overview\n\nNAMES SO FAR: ${namesSoFar(entries)}"
        val blocks = generate(BuilderPrompts.FACTIONS, input, DndConfig.WORLD_BUILD, "FACTION", 2)
        clearTopics(kbId, "Factions")
        val seen = HashSet<String>()
        blocks.filter { it.kind == "FACTION" && it.name.isNotBlank() && seen.add(it.name.lowercase()) }.take(4).forEach { b ->
            val m = fieldsOf(b)
            m["Attitude"] = NoteFormat.attitudeText(0)
            save(kbId, "Factions", b.name, NoteFormat.render(m))
        }
    }

    private suspend fun roundPlaces(kbId: String, state: JSONObject) {
        val entries = dao.getAllForKb(kbId)
        val overview = entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()
        val input = "BRIEF:\n${state.optString("brief")}\n\nWORLD OVERVIEW:\n$overview\n\n" +
                "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\nNAMES SO FAR: ${namesSoFar(entries)}"
        val blocks = generate(BuilderPrompts.PLACES, input, DndConfig.WORLD_BUILD, "PLACE", 3)
        clearTopics(kbId, "Locations")
        val used = namesSoFar(entries).lowercase().split(", ").toHashSet()
        blocks.filter { it.kind == "PLACE" && it.name.isNotBlank() && used.add(it.name.lowercase()) }.take(6).forEach { b ->
            save(kbId, "Locations", b.name, NoteFormat.render(fieldsOf(b)))
        }
    }

    private suspend fun roundNpcs(kbId: String, state: JSONObject) {
        val entries = dao.getAllForKb(kbId)
        val input = "BRIEF:\n${state.optString("brief")}\n\n" +
                "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\n" +
                "PLACES:\n${digest(entries, "Locations", listOf("Description"))}\n\nNAMES SO FAR: ${namesSoFar(entries)}"
        val blocks = generate(BuilderPrompts.NPCS, input, DndConfig.WORLD_BUILD, "NPC", 3)
        clearTopics(kbId, "NPCs")
        val seen = HashSet<String>()
        blocks.filter { it.kind == "NPC" && it.name.isNotBlank() && seen.add(it.name.lowercase()) }.take(8).forEach { b ->
            val m = fieldsOf(b)
            if (m["Status"].isNullOrBlank()) m["Status"] = "alive"
            m["Attitude"] = NoteFormat.attitudeText(0)
            save(kbId, "NPCs", b.name, NoteFormat.render(m))
        }
    }

    private suspend fun roundStory(kbId: String, state: JSONObject, input: BuildInput) {
        val entries = dao.getAllForKb(kbId)
        val prompt = "BRIEF:\n${state.optString("brief")}\n\nCAMPAIGN LENGTH: ${input.length}\n\n" +
                "WORLD OVERVIEW:\n${entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()}\n\n" +
                "FACTIONS:\n${digest(entries, "Factions", listOf("Goal", "Leader"))}\n\n" +
                "PLACES:\n${digest(entries, "Locations", listOf("Description"))}\n\n" +
                "NPCS:\n${digest(entries, "NPCs", listOf("Role", "Faction", "Motivation"))}"
        val blocks = generate(BuilderPrompts.STORY, prompt, DndConfig.BUILD_STORY, "ARC", 1)
        clearTopics(kbId, "DM Only: Story", "DM Only: Secrets", "Quests")

        blocks.firstOrNull { it.kind == "ARC" }?.let { b ->
            val lines = fieldsOf(b).entries.filter { it.key != "Notes" }.joinToString("\n") { "DM only: ${it.key}: ${cap(it.value, 260)}" }
            save(kbId, "DM Only: Story", "Story Arc", lines, pinned = true)
        }
        blocks.filter { it.kind == "SECRET" && it.name.isNotBlank() }.take(4).forEach { b ->
            val m = fieldsOf(b)
            val truth = m["Truth"] ?: m["Notes"] ?: ""
            if (truth.isNotBlank()) save(kbId, "DM Only: Secrets", b.name, "DM only: $truth (revealed by: ${m["Revealed by"] ?: "investigation"})")
        }
        val clues = blocks.filter { it.kind == "CLUE" && it.name.isNotBlank() }.take(8).mapNotNull { b ->
            val m = fieldsOf(b)
            val clue = m["Clue"] ?: m["Notes"] ?: return@mapNotNull null
            "DM only: ${b.name}: $clue (found at: ${m["Found at"] ?: "?"}; points to: ${m["Points to"] ?: "?"})"
        }
        if (clues.isNotEmpty()) save(kbId, "DM Only: Story", "Clue Trail", clues.joinToString("\n"))

        blocks.firstOrNull { it.kind == "QUEST" && it.name.isNotBlank() }?.let { b ->
            val m = fieldsOf(b)
            m["Status"] = "active"
            save(kbId, "Quests", b.name, NoteFormat.render(m))
        }
    }

    private suspend fun roundHero(kbId: String, state: JSONObject, input: BuildInput) {
        val entries = dao.getAllForKb(kbId)
        val choices = buildString {
            if (input.ownCharacter) {
                if (input.charName.isNotBlank()) append("Name: ${input.charName}\n")
                if (input.charRace.isNotBlank()) append("Race: ${input.charRace}\n")
                if (input.charClass.isNotBlank()) append("Class: ${input.charClass}\n")
                if (input.charHp.isNotBlank()) append("HP: ${input.charHp}\n")
                if (input.charNotes.isNotBlank()) append("Notes: ${input.charNotes}\n")
            }
            if (isEmpty()) append("(nothing: choose everything)")
        }
        val prompt = "BRIEF:\n${state.optString("brief")}\n\n" +
                "WORLD OVERVIEW:\n${entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()}\n\n" +
                "STORY HOOK:\n${entries.firstOrNull { it.title == "Story Arc" }?.content?.lines()?.firstOrNull { it.contains("Hook") }.orEmpty()}\n\n" +
                "PLAYER CHOICES:\n$choices"
        val blocks = generate(BuilderPrompts.HERO, prompt, DndConfig.BUILD_HERO, "CHARACTER", 1)
        val f = fieldsOf(blocks.first { it.kind == "CHARACTER" }).mapKeys { it.key.lowercase() }
        val name = input.charName.ifBlank { f["name"] ?: "Wanderer" }.trim()
        val lines = listOf(
            "Race" to input.charRace.ifBlank { f["race"] ?: "Human" },
            "Class" to input.charClass.ifBlank { f["class"] ?: "Fighter" },
            "Level" to (f["level"] ?: "1"),
            "HP" to input.charHp.ifBlank { f["hp"] ?: "10" },
            "AC" to (f["ac"] ?: "12"),
            "Abilities" to (f["abilities"] ?: ""),
            "Skills" to (f["skills"] ?: ""),
            "Equipment" to (f["equipment"] ?: ""),
            "Background" to (f["background"] ?: ""),
            "Personality" to (f["personality"] ?: ""),
            "Goal" to (f["goal"] ?: "")
        ).filter { it.second.isNotBlank() }.joinToString("\n") { "${it.first}: ${it.second}" }
        clearTopics(kbId, "Player")
        save(kbId, "Player", name, lines, pinned = true)
    }

    private suspend fun roundOpening(kbId: String, state: JSONObject) {
        val entries = dao.getAllForKb(kbId)
        val hero = entries.firstOrNull { it.topic == "Player" }
        val prompt = "BRIEF:\n${state.optString("brief")}\n\n" +
                "WORLD OVERVIEW:\n${entries.firstOrNull { it.title == "World Overview" }?.content.orEmpty()}\n\n" +
                "PLAYER CHARACTER: ${hero?.title.orEmpty()}\n${hero?.content.orEmpty()}\n\n" +
                "FIRST QUEST:\n${entries.firstOrNull { it.topic == "Quests" }?.let { it.title + "\n" + it.content }.orEmpty()}\n\n" +
                "PLACES:\n${digest(entries, "Locations", listOf("Description"))}\n\n" +
                "NPCS:\n${digest(entries, "NPCs", listOf("Role", "Found at"))}"
        val blocks = generate(BuilderPrompts.OPENING, prompt, DndConfig.BUILD_OPENING, "NARRATION", 1)
        val narration = blocks.first { it.kind == "NARRATION" }.body.joinToString("\n").trim()
        val scene = blocks.firstOrNull { it.kind == "SCENE" }?.let { fieldsOf(it) } ?: LinkedHashMap()
        if (scene["Present"].isNullOrBlank()) scene["Present"] = hero?.title ?: "the player"
        clearTopics(kbId, "Scene")
        save(kbId, "Scene", "Current Scene", NoteFormat.render(scene), pinned = true)
        state.put("opening", cap(narration, 1600))
    }
}