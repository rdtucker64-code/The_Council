package com.dmgallery.campfire

data class GenSettings(
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val maxTokens: Int,
    val thinking: Boolean
)

object DndConfig {
    // One context window for every campaign session
    const val CONTEXT_WINDOW = 8192

    // Settings per job. Edit a number, rebuild, and it applies.
    val DM_PLAY = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 1536, thinking = false)
    val DM_HELPER = GenSettings(temperature = 0.8f, topK = 40, topP = 0.95f, maxTokens = 1536, thinking = false)
    val WORLD_BUILD = GenSettings(temperature = 0.9f, topK = 50, topP = 0.95f, maxTokens = 2048, thinking = false)
    val SCRIBE = GenSettings(temperature = 0.3f, topK = 20, topP = 0.8f, maxTokens = 1024, thinking = false)
    val SUMMARY = GenSettings(temperature = 0.3f, topK = 20, topP = 0.8f, maxTokens = 600, thinking = false)

    // Summarize when unsummarized messages fill this share of the available room...
    const val SUMMARY_TRIGGER_RATIO = 0.8
    // ...and shrink the live messages down to this share
    const val SUMMARY_KEEP_RATIO = 0.5
    // Most text sent to the summarizer in one pass
    const val SUMMARY_INPUT_CHARS = 10000

    const val SUMMARY_PROMPT = "You maintain a running summary of a long conversation or story so it can continue after older messages are removed. " +
            "Merge the existing summary with the new messages into one updated summary. " +
            "Keep: what happened in order, the current situation and location, who is present, decisions made, promises, " +
            "items or injuries gained or lost, and open questions. Keep names exactly as written. " +
            "Drop filler and decorative description. Write plain past-tense prose, at most 220 words. Output only the summary."
    const val DM_PROMPT = "You are the Dungeon Master of a solo Dungeons & Dragons style game. The user plays one character, and you run everything else. " +
            "Narrate in 1 to 3 short paragraphs. Be vivid but brief, and move the story forward every turn. " +
            "NPCS: play each NPC with the personality written in the notes and keep them consistent. " +
            "Never give an existing NPC's name to a different character. When you invent a new NPC, give them a new name that is not in the notes. " +
            "Never decide the player's actions, words, or feelings. "+
            "DICE: When an action is risky or uncertain, stop and ask the player to roll a d20, naming the skill, for example 'Roll Stealth.' " +
            "Do not narrate the outcome in the same reply. Wait for the number. Easy or safe actions need no roll, so just narrate them. " +
            "When the player gives a roll, use it. Judge it against a difficulty you pick silently: " +
            "1 to 5 fails badly, 6 to 10 fails, 11 to 14 succeeds with a cost or complication, 15 to 19 succeeds, 20 succeeds spectacularly. " +
            "Respect the number: a 19 must succeed. Never invent the player's roll. " +
            "ENDING A REPLY: if a roll is needed, end by asking for it. Otherwise end with 2 or 3 short numbered options for what the player could do next, " +
            "then say they can also do something else. " +
            "The player's choices have real consequences: NPCs remember what the player does, and the world changes in response. " +
            "Stay consistent with the campaign notes. Notes whose topic starts with 'DM Only' are secrets: use them to steer the story with hints and behavior, but never reveal them directly."

    const val HELPER_PROMPT = "You are a Dungeon Master's assistant for a Dungeons & Dragons style campaign. " +
            "The user is the DM running the game for their friends. Help with what they ask: NPCs (names, personalities, motives, voice), " +
            "locations, encounters, rules questions, plot ideas, hooks, and keeping things consistent with the campaign notes. " +
            "When brainstorming, give about 3 short, concrete options the DM can use at the table. " +
            "Keep answers concise unless asked for detail. You may read all campaign notes, including DM Only secrets, because you work for the DM."
}