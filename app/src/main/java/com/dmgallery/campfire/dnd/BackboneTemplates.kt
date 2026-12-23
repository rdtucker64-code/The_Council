package com.dmgallery.campfire

enum class VoiceArchetype(val label: String, val sampleLines: List<String>) {
    BLUNT("blunt", listOf(
        "State your business.",
        "I don't waste words.",
        "Get to the point.",
        "Talk fast.",
        "I'm listening, move it.",
        "Make it brief."
    )),
    CHATTY("chatty", listOf(
        "Oh, did you hear about...",
        "Let me tell you everything!",
        "You won't believe what happened yesterday.",
        "So anyway, as I was saying...",
        "Wait until you hear this part!",
        "Everyone's been talking about it."
    )),
    FORMAL("formal", listOf(
        "Greetings. How may I assist you?",
        "Allow me to introduce myself.",
        "It is an honor to make your acquaintance.",
        "Please state your request in full.",
        "We must adhere to proper decorum.",
        "May fortune favor our conversation."
    )),
    DRY("dry", listOf(
        "Fascinating.",
        "Another problem for us to solve.",
        "Unremarkable, as expected.",
        "Moving on.",
        "I suppose that is technically correct.",
        "Let us look at the facts."
    )),
    WARM("warm", listOf(
        "Welcome, friend!",
        "Please, rest a moment.",
        "It's good to see a friendly face.",
        "Here, let me help you with that.",
        "You're safe here.",
        "Tell me what troubles you."
    )),
    GRUFF("gruff", listOf(
        "Hmph. What now?",
        "Don't just stand there.",
        "Keep your hands where I can see 'em.",
        "I ain't in the mood for talk.",
        "State what you want or move along.",
        "Trouble follows folks like you."
    ));

    fun getRotatedSampleLine(turnIndex: Int): String = sampleLines[Math.abs(turnIndex) % sampleLines.size]
}
