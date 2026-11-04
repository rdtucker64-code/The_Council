package com.dmgallery.campfire

data class GenSettings(
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val maxTokens: Int,
    val thinking: Boolean
)

object DndConfig {
    fun kbId(campaignId: String): String = "campaign:$campaignId"
    fun campaignKbId(campaignId: String): String = kbId(campaignId)

    // One context window for every campaign session
    const val CONTEXT_WINDOW = 8192

    // Settings per job. Edit a number, rebuild, and it applies.
    val DM_PLAY = GenSettings(temperature = 0.75f, topK = 40, topP = 0.95f, maxTokens = 900, thinking = false)
    val DM_HELPER = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 900, thinking = false)
    val WORLD_BUILD = GenSettings(temperature = 0.9f, topK = 50, topP = 0.95f, maxTokens = 2048, thinking = false)
    val SCRIBE = GenSettings(temperature = 0.3f, topK = 20, topP = 0.8f, maxTokens = 1024, thinking = false)
    val SUMMARY = GenSettings(temperature = 0.3f, topK = 20, topP = 0.8f, maxTokens = 300, thinking = false)

    val BUILD_BRIEF = GenSettings(temperature = 0.6f, topK = 40, topP = 0.9f, maxTokens = 700, thinking = false)
    val BUILD_STORY = GenSettings(temperature = 0.7f, topK = 40, topP = 0.95f, maxTokens = 2048, thinking = false)
    val BUILD_HERO = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 900, thinking = false)
    val BUILD_OPENING = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 800, thinking = false)

    // Summarize when unsummarized messages fill this share of the available room...
    const val SUMMARY_TRIGGER_RATIO = 0.65
    // ...and shrink the live messages down to this share
    const val SUMMARY_KEEP_RATIO = 0.4
    // Most text sent to the summarizer in one pass
    const val SUMMARY_INPUT_CHARS = 6000

    const val FULL_HISTORY_DM_TURNS = 3
    const val DM_TIMEOUT_MS = 90000L
    const val STYLE_MAX_RETRIES = 1

    const val SCRIBE_ENABLED = true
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

        return "You are the scribe for a Dungeons & Dragons campaign. After each exchange you record what changed in campaign notes. You never write story." +
                vocabLine + rosterSection + "\n" +
                "OUTPUT FORMAT: You MUST output a valid JSON object, and absolutely nothing else. Do not wrap in markdown.\n\n" +
                "TARGET SCHEMA:\n" +
                "{\n" +
                "  \"scene\": {\n" +
                "    \"location\": \"Oakhollow bakery\",\n" +
                "    \"present\": \"Tilda Marsh\",\n" +
                "    \"time\": \"early morning\",\n" +
                "    \"situation\": \"Tilda is nervously kneading dough.\"\n" +
                "  },\n" +
                "  \"hero\": {\n" +
                "    \"hp_change\": -3,\n" +
                "    \"gold_change\": 5,\n" +
                "    \"items_gained\": [\"Iron Key\"],\n" +
                "    \"items_lost\": [],\n" +
                "    \"conditions_added\": [],\n" +
                "    \"conditions_removed\": [],\n" +
                "    \"spell_slots_used\": []\n" +
                "  },\n" +
                "  \"notes\": [\n" +
                "    {\n" +
                "      \"kind\": \"NPC\",\n" +
                "      \"id\": \"N1\",\n" +
                "      \"name\": \"Tilda Marsh\",\n" +
                "      \"attitude\": -1,\n" +
                "      \"Recent\": \"Admitted the flour went missing.\"\n" +
                "    }\n" +
                "  ]\n" +
                "}\n\n" +
                "RULES:\n" +
                "- Include \"scene\" whenever location, present people, time, or situation changed.\n" +
                "- Include \"hero\" ONLY when HP, gold, items, conditions, or spell slots changed in the exchange.\n" +
                "- In \"notes\", record updates for NPCs, Quests, or Proposals using their short roster ID when available.\n" +
                "- Attitude change is -3 to 3. Recent on an NPC is a 1-sentence action summary.\n" +
                "$linkInstructions" +
                "- Output ONLY valid JSON object with keys \"scene\", \"hero\", and \"notes\"."
    }

    const val SUMMARY_PROMPT = "You maintain a running summary of a long conversation or story so it can continue after older messages are removed. " +
            "Merge the existing summary with the new messages into one updated summary. " +
            "Keep ONLY: current location and who is present, active quests and open questions, items and HP changes that still matter, and promises or NPC attitudes. " +
            "Drop everything else. Drop filler and decorative description. Write plain past-tense prose, at most 120 words. Output only the summary."

    val DM_PROMPT: String get() = dmPrompt()

    fun dmPrompt(
        knobs: CampaignKnobs = CampaignAliasResolver.getActiveKnobs(),
        skin: CampaignSkin? = CampaignAliasResolver.getActiveSkin()
    ): String {
        val toneLine = knobs.toneLine()
        val activeSkin = skin ?: CampaignSkin.defaultFantasy()
        val currency = "${activeSkin.currencySingular} and ${activeSkin.currencyPlural}"
        val enemyNames = activeSkin.allEnemyNamesFlat().ifEmpty {
            listOf("Bandit", "Guard", "Cultist", "Scout", "Thug", "Veteran")
        }.joinToString(", ")

        return """You are the Dungeon Master of a solo D&D campaign.
TONE: $toneLine
WORLD WORDS: Currency is $currency. Allowed enemies: $enemyNames.

SKILLS: Athletics, Acrobatics, Sleight of Hand, Stealth, Arcana, History, Investigation, Nature, Religion, Animal Handling, Insight, Medicine, Perception, Survival, Deception, Intimidation, Performance, Persuasion.
SAVES: STR save, DEX save, CON save, INT save, WIS save, CHA save.

STYLE:
- Write 2 short paragraphs of immersive, atmospheric prose rich in sensory details, physical NPC body language, and spoken dialogue matching each character's Voice, then 3 options.
- State what happens directly. Never use "not X, but Y" contrasts, "devoid of", "a look of pure", "almost", "seems to", "a sound like", or "something they shouldn't". At most one simile per reply.
- Write natural, complete-sentence dialogue matching character Voice with no stammering or trailing ellipses.

RULES:
1. OPTIONS: End every normal turn with 3 distinct, non-repeating numbered options that move the scene forward. Prefix risky options with [Skill, Difficulty] using Easy, Medium, Hard, or Very Hard. Omit brackets for safe actions or talking to allies. Only offer Perception/Investigation if an unrevealed clue exists here.
2. CUSTOM ROLLS: If the player's custom action requires a check, output ONLY [ROLL: Skill, Difficulty] on its own line and stop (no narration or options).
3. ROLL RESOLUTION: When a message starts with [ROLL], follow its [ROLL DIRECTIVE] exactly and fail forward. Never mention dice, numbers, DCs, or modifiers.
4. COMBAT & SECRETS: Start fights with [ENCOUNTER: <Enemy Name> x<Qty>] using only allowed enemies. End fights with [COMBAT END]. Never state "DM Only" secrets outright.

FORMAT EXAMPLE:
The guard blocks the doorway, hand on his hilt. "Halt! State your business."

1. [Persuasion, Medium] "I have a dispatch for the captain."
2. [Stealth, Hard] Slip behind the stacked crates.
3. Step back into the street."""
    }

    const val HELPER_PROMPT = "You are a Dungeon Master's assistant for a Dungeons & Dragons style campaign. " +
            "The user is the DM running the game for their friends. Help with what they ask: NPCs (names, personalities, motives, voice), " +
            "locations, encounters, rules questions, plot ideas, hooks, and keeping things consistent with the campaign notes. " +
            "When brainstorming, give about 3 short, concrete options the DM can use at the table. " +
            "Keep answers concise unless asked for detail. You may read all campaign notes, including DM Only secrets, because you work for the DM."
}
