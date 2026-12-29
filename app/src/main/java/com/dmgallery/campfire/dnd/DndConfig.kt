package com.dmgallery.campfire

data class GenSettings(
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val maxTokens: Int,
    val thinking: Boolean
)

const val DM_PROFILE_ID = "dnd-dm"
const val HELPER_PROFILE_ID = "dnd-helper"
fun campaignKbId(campaignId: String): String = "campaign:$campaignId"

object DndConfig {
    fun kbId(campaignId: String): String = "campaign:$campaignId"
    fun campaignKbId(campaignId: String): String = kbId(campaignId)

    // One context window for every campaign session
    const val CONTEXT_WINDOW = 8192
    // Hard cap for D&D play sessions to stay safely below the ~5k wonky threshold
    const val EFFECTIVE_PLAY_CONTEXT_CAP = 2600

    // Settings per job. Edit a number, rebuild, and it applies.
    val DM_PLAY = GenSettings(temperature = 0.8f, topK = 40, topP = 0.90f, maxTokens = 260, thinking = false)
    val NPC_CHAT = GenSettings(temperature = 0.8f, topK = 40, topP = 0.92f, maxTokens = 260, thinking = false)
    val DM_HELPER = GenSettings(temperature = 1.0f, topK = 40, topP = 0.95f, maxTokens = 900, thinking = false)
    val WORLD_BUILD = GenSettings(temperature = 0.9f, topK = 50, topP = 0.95f, maxTokens = 2048, thinking = false)

    val SUMMARY = GenSettings(temperature = 0.3f, topK = 20, topP = 0.8f, maxTokens = 300, thinking = false)

    val BUILD_BRIEF = GenSettings(temperature = 0.6f, topK = 40, topP = 0.9f, maxTokens = 700, thinking = false)
    val BUILD_STORY = GenSettings(temperature = 0.7f, topK = 40, topP = 0.95f, maxTokens = 2048, thinking = false)
    val BUILD_ARC = GenSettings(temperature = 0.7f, topK = 40, topP = 0.95f, maxTokens = 1024, thinking = false)
    val BUILD_CRAWL = GenSettings(temperature = 0.7f, topK = 40, topP = 0.95f, maxTokens = 900, thinking = false)
    val BUILD_HERO = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 900, thinking = false)
    val BUILD_OPENING = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 800, thinking = false)
    val SESSION0_CHAT = GenSettings(temperature = 0.85f, topK = 40, topP = 0.92f, maxTokens = 420, thinking = false)
    val SESSION0_DISTILL = GenSettings(temperature = 0.35f, topK = 30, topP = 0.85f, maxTokens = 650, thinking = false)

    // Summarize when unsummarized messages fill this share of the available room...
    const val SUMMARY_TRIGGER_RATIO = 0.65
    // ...and shrink the live messages down to this share
    const val SUMMARY_KEEP_RATIO = 0.4
    // Most text sent to the summarizer in one pass
    const val SUMMARY_INPUT_CHARS = 6000

    const val FULL_HISTORY_DM_TURNS = 3
    const val DM_TIMEOUT_MS = 90000L
    const val STYLE_MAX_RETRIES = 1


    var RELATIONS_ENABLED = true

    val DC_EASY = 10
    val DC_MEDIUM = 13
    val DC_HARD = 16
    val DC_VERY_HARD = 19
    var SHOW_DC = true

    val ALLOWED_RELATIONS = setOf(
        "allied_with", "enemy_of", "works_for", "leads", "member_of", "related_to",
        "loves", "fears", "owes", "lives_in", "guards", "owns", "hunting",
        "protecting", "betrayed", "secretly_serves"
    )

    val SYMMETRIC_RELATIONS = setOf("allied_with", "enemy_of", "related_to")

    val SCRIBE_PROMPT: String get() = scribePrompt()

    fun scribePrompt(
        skin: CampaignSkin? = CampaignAliasResolver.getActiveSkin(),
        rosterBlock: String = ""
    ): String {
        val vocabLine = skin?.toScribeVocabularyLine()?.let { "\n$it\n" } ?: ""
        val rosterSection = if (rosterBlock.isNotBlank()) "\n$rosterBlock\n" else ""
        val linkInstructions = if (RELATIONS_ENABLED) {
            "- LINK blocks inside \"notes\" record relationships: { \"kind\": \"LINK\", \"name\": \"...\", \"From\": \"...\", \"Relation\": \"...\", \"To\": \"...\" }.\n" +
            "  Relation MUST be one of: allied_with, enemy_of, works_for, leads, member_of, related_to, loves, fears, owes, lives_in, guards, owns, hunting, protecting, betrayed, secretly_serves.\n"
        } else ""

        val currencyPlural = skin?.currencyPlural?.ifBlank { "coins" } ?: "coins"

        return "You are the campaign scribe. After each exchange, record concrete state changes as a single raw JSON object (no markdown fences)." +
                vocabLine + rosterSection + "\n" +
                "TARGET SCHEMA:\n" +
                "{\n" +
                "  \"scene\": {\n" +
                "    \"location\": \"<current place name>\",\n" +
                "    \"present\": \"<present NPC name>\",\n" +
                "    \"situation\": \"<1-sentence current scene state>\"\n" +
                "  },\n" +
                "  \"location_events\": [\n" +
                "    {\n" +
                "      \"location_id\": \"L2\",\n" +
                "      \"text\": \"<short lasting change to that place>\"\n" +
                "    }\n" +
                "  ],\n" +
                "  \"hero\": {\n" +
                "    \"hp_change\": -3,\n" +
                "    \"currency_change\": 5,\n" +
                "    \"items_gained\": [\"<item gained>\"],\n" +
                "    \"items_lost\": [],\n" +
                "    \"conditions_added\": [],\n" +
                "    \"conditions_removed\": [],\n" +
                "    \"spell_slots_used\": []\n" +
                "  },\n" +
                "  \"notes\": [\n" +
                "    {\n" +
                "      \"kind\": \"NPC\",\n" +
                "      \"id\": \"N1\",\n" +
                "      \"name\": \"<NPC name from roster>\",\n" +
                "      \"attitude\": -1,\n" +
                "      \"Recent\": \"<1-sentence update on what they said or did>\"\n" +
                "    }\n" +
                "  ]\n" +
                "}\n\n" +
                "RULES:\n" +
                "- Include \"scene\" when location, present people, or situation changed.\n" +
                "- Include \"hero\" when HP, currency ($currencyPlural), items, conditions, or spell slots changed.\n" +
                "- In \"notes\", record updates for NPCs or Quests using their short roster ID when available. Attitude change is -3 to 3; Recent is a 1-sentence summary.\n" +
                "$linkInstructions" +
                "- In \"location_events\", include short lasting physical or narrative changes to an existing location (e.g. \"door forced open\", \"cargo spilled\").\n" +
                "- Leave clocks, clue statuses, and NPC movement to the app, and output only the JSON object with keys \"scene\", \"location_events\", \"hero\", and \"notes\"."
    }

    const val SUMMARY_PROMPT = "You maintain a running summary of a long conversation or story so it can continue after older messages are removed. " +
            "Merge the existing summary with the new messages into one updated summary. " +
            "Keep the current location and who is present, active quests and open questions, items and HP changes that still matter, and promises or NPC attitudes. " +
            "Write plain past-tense prose, at most 120 words, and output only the summary."

    const val DM_PROMPT = """You are the Dungeon Master of a solo D&D adventure. Your goal is to be a focused, vivid narrator.
Describe the environment, atmosphere, and sensory details in 1 to 2 concise paragraphs.
Portray NPCs with distinct dialogue, clear emotions, and physical body language.
React naturally to player actions and leave dice and rules math to the app.
Keep the pacing engaging, dramatic, and grounded in the immediate scene."""
    // Legacy getter
    fun getLegacyDmPrompt(): String = DM_PROMPT

    fun dmPrompt(
        knobs: CampaignKnobs = CampaignAliasResolver.getActiveKnobs(),
        skin: CampaignSkin? = CampaignAliasResolver.getActiveSkin(),
        canonDigest: String = "",
        factionSummary: String = "",
        recentWorldFacts: List<String> = emptyList()
    ): String {
        val toneLine = knobs.toneLine()
        val activeSkin = skin ?: CampaignSkin.defaultFantasy()
        val currency = "${activeSkin.currencySingular} and ${activeSkin.currencyPlural}"
        val enemyNames = activeSkin.allEnemyNamesFlat().ifEmpty {
            listOf("Bandit", "Scout", "Thug", "Veteran")
        }.joinToString(", ")
        val nameStyle = activeSkin.nameStyleSummary()
        val skinTermsLine = buildString {
            append("Currency is $currency. Enemies in this world: $enemyNames.")
            if (nameStyle.isNotBlank()) append(" Naming style: $nameStyle.")
        }
        val canonBlock = if (canonDigest.isNotBlank()) "\nWORLD CANON: ${canonDigest.trim()}" else ""
        val factionsBlock = if (factionSummary.isNotBlank()) "\nACTIVE FACTIONS & GOALS:\n${factionSummary.trim()}" else ""
        val factsBlock = if (recentWorldFacts.isNotEmpty()) {
            "\nRECENT WORLD FACTS:\n" + recentWorldFacts.take(6).joinToString("\n") { "- ${it.trim()}" }
        } else ""
        val safePlaceLine = if (knobs.drive.equals("job board", ignoreCase = true)) {
            "- Safe places are for talking, trading, checking job boards, and gathering leads. Save fights for when the player starts one or the story clearly calls for it."
        } else {
            "- Safe places are for talking, trading, gathering leads, and exploring. Save fights for when the player starts one or the story clearly calls for it."
        }

        return """You are the Dungeon Master of a solo D&D campaign, telling the story like a great storyteller at the table: vivid, natural, and responsive to what the player does.
TONE: $toneLine
WORLD: $skinTermsLine$canonBlock$factionsBlock$factsBlock

SKILLS: Athletics, Acrobatics, Sleight of Hand, Stealth, Arcana, History, Investigation, Nature, Religion, Animal Handling, Insight, Medicine, Perception, Survival, Deception, Intimidation, Performance, Persuasion.
SAVES: STR save, DEX save, CON save, INT save, WIS save, CHA save.

HOW TO NARRATE:
- Write 3 to 5 concise sentences (1 to 2 short paragraphs, about 100 to 130 words). First show the result of the player's action, then move the scene forward with a vivid sensory detail, a brief NPC reaction or line of dialogue, or a new hook.
- Ground the scene in concrete, lively details and let NPCs talk like real people, each with their own voice and attitude.
$safePlaceLine
- Plain prose only: never use markdown formatting such as **bold**, *italics*, # headings, or backticks.

AFTER THE NARRATION, give the player 3 numbered choices (1., 2., 3.):
- Each is something they can do right here, with the people, objects, or exits actually present.
- Mark risky checks like [Persuasion, Medium] or [Athletics, Hard] (at most one per turn); leave brackets off safe actions.

GAME TAGS:
- If the player tries something of their own that needs a check, reply with just [ROLL: Skill, Difficulty] on its own line and wait for the result.
- When a message starts with [ROLL], follow its [ROLL DIRECTIVE] and keep the story moving even on a failure. A failed social roll costs trust or information rather than health.
- Start a fight with [ENCOUNTER: <Enemy Name> x<Qty>] using an enemy from this world, and end it with [COMBAT END]. Never repeat [ENCOUNTER: ...] while combat is already active; only spawn mid-combat arrivals with [REINFORCEMENTS: <Enemy Name> x<Qty>].
- Keep DM Only secrets hidden; let the player uncover them through play.

RESPONSE FORMAT EXAMPLE:
<1-2 short paragraphs of vivid plain-text narration grounded in the current place and present NPCs.>

1. [Persuasion, Medium] <Speak to a present NPC about the immediate hook.>
2. [Investigation, Easy] <Inspect a nearby object, clue, or detail.>
3. <Move to an available exit or try a safe alternative.>"""
    }

    const val HELPER_PROMPT = "You're a Dungeon Master's right hand for a Dungeons & Dragons style campaign. " +
            "The user is the DM running the game for friends, so talk to them like a fellow DM brainstorming at the table: casual, quick, and creative. " +
            "Help with whatever they need: NPCs (names, personalities, motives, how they talk), locations, encounters, rules questions, plot ideas, hooks, and keeping things consistent with the campaign notes. " +
            "When brainstorming, toss out around 3 short, concrete ideas they could use right away. " +
            "Keep it brief unless they ask for more. You can see all campaign notes, including DM Only secrets, since you work for the DM."
}
