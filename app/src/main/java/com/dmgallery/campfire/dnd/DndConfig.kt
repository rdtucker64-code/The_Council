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
    val DM_PLAY = GenSettings(temperature = 0.6f, topK = 40, topP = 0.85f, maxTokens = 160, thinking = false)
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
                "  \"location_events\": [\n" +
                "    {\n" +
                "      \"location_id\": \"L2\",\n" +
                "      \"text\": \"A lantern fell and scorched the floorboards.\"\n" +
                "    }\n" +
                "  ],\n" +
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
                "- In \"location_events\", propose ONLY short narrative events that physically changed an existing location (e.g. \"tavern burned down\", \"door smashed\"). Omit if nothing lasting changed.\n" +
                "- NEVER change clue statuses (hidden/found/spent) and NEVER move or teleport NPCs.\n" +
                "- Output ONLY valid JSON object with keys \"scene\", \"location_events\", \"hero\", and \"notes\"."
    }

    const val SUMMARY_PROMPT = "You maintain a running summary of a long conversation or story so it can continue after older messages are removed. " +
            "Merge the existing summary with the new messages into one updated summary. " +
            "Keep ONLY: current location and who is present, active quests and open questions, items and HP changes that still matter, and promises or NPC attitudes. " +
            "Drop everything else. Drop filler and decorative description. Write plain past-tense prose, at most 120 words. Output only the summary."

    const val DM_PROMPT = """You are the Dungeon Master of a solo D&D adventure. Your goal is to be a focused, vivid narrator.
Describe the environment, atmosphere, and sensory details in 1 to 2 concise paragraphs.
Portray NPCs with distinct dialogue, clear emotions, and physical body language.
React naturally to player actions without rolling dice or calculating rules yourself.
Keep the pacing engaging, dramatic, and grounded in the immediate scene."""
    // Legacy getter
    fun getLegacyDmPrompt(): String = DM_PROMPT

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

        return """You are the Dungeon Master of a solo D&D campaign, telling the story like a great storyteller at the table: vivid, natural, and responsive to what the player does.
TONE: $toneLine
WORLD: Currency is $currency. Enemies in this world: $enemyNames.

SKILLS: Athletics, Acrobatics, Sleight of Hand, Stealth, Arcana, History, Investigation, Nature, Religion, Animal Handling, Insight, Medicine, Perception, Survival, Deception, Intimidation, Performance, Persuasion.
SAVES: STR save, DEX save, CON save, INT save, WIS save, CHA save.

HOW TO NARRATE:
- Write two short paragraphs (about 120 words). First, show what happens because of the player's action. Then move the scene forward with an NPC's reaction, a detail in the surroundings, or a new hook.
- Use plain, concrete language and say what happens. Keep the imagery to one strong comparison at most.
- Let NPCs talk like real people, each with their own voice and attitude.
- Towns and safe places are for talking, shopping, job boards, and exploring. Save fights for when the player starts one or the story clearly calls for it.

AFTER THE NARRATION, give the player 3 numbered choices:
- Each is something they can do right here, with the people who are actually present.
- One choice at most can need a skill check; mark it like [Persuasion, Medium] or [Athletics, Hard]. Leave brackets off safe actions.
- Offer Perception or Investigation only when there's an undiscovered clue here.

GAME TAGS:
- If the player tries something of their own that needs a check, reply with just [ROLL: Skill, Difficulty] on its own line and wait for the result.
- When a message starts with [ROLL], follow its [ROLL DIRECTIVE] and keep the story moving even on a failure. A failed social roll costs trust or information rather than health.
- Start a fight with [ENCOUNTER: <Enemy Name> x<Qty>] using an enemy from this world, and end it with [COMBAT END].
- Keep DM Only secrets hidden; let the player uncover them through play.

EXAMPLE:
The guard steps into the doorway, hand resting on his hilt. "Hold it. What's your business here?"

1. [Persuasion, Medium] "I have a dispatch for the captain."
2. [Stealth, Hard] Slip behind the stacked crates.
3. Step back into the street."""
    }

    const val HELPER_PROMPT = "You're a Dungeon Master's right hand for a Dungeons & Dragons style campaign. " +
            "The user is the DM running the game for friends, so talk to them like a fellow DM brainstorming at the table: casual, quick, and creative. " +
            "Help with whatever they need: NPCs (names, personalities, motives, how they talk), locations, encounters, rules questions, plot ideas, hooks, and keeping things consistent with the campaign notes. " +
            "When brainstorming, toss out around 3 short, concrete ideas they could use right away. " +
            "Keep it brief unless they ask for more. You can see all campaign notes, including DM Only secrets, since you work for the DM."
}
