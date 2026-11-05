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

data class PlaceSlot(
    val slotId: String,
    val role: String, // "start", "midpoint", "finale"
    val defaultPoiCount: Int = 2
)

data class NpcRoleSlot(
    val slotId: String,
    val roleName: String, // e.g. "victim", "suspect_1", "suspect_2", "witness", "ally"
    val voiceArchetype: VoiceArchetype
)

data class SecretSlot(
    val secretId: String,
    val title: String,
    val truthRule: String
)

data class ClueSlot(
    val clueId: String,
    val locationSlotId: String,
    val route: String, // "search", "talk", "skill", "item"
    val prerequisiteClueId: String? = null,
    val minNpcAttitude: Int? = null,
    val poiExamined: String? = null,
    val pointsToSecretId: String
)

enum class EncounterTrigger { ON_ENTER, ON_SEARCH_FAIL, CLOCK_STAGE, DIALOGUE_THREAT }

data class EncounterSlot(
    val slotId: String,
    val locationSlotId: String,
    val enemyRole: String,
    val quantity: Int = 1,
    val trigger: EncounterTrigger
)

data class QuestStepSkeleton(
    val stepIdx: Int,
    val sceneGoal: String,
    val primaryRoute: String,
    val secondaryRoute: String
)

data class CampaignTemplate(
    val templateId: String,
    val archetype: String,
    val variantName: String,
    val places: List<PlaceSlot>,
    val npcs: List<NpcRoleSlot>,
    val secrets: List<SecretSlot>,
    val clues: List<ClueSlot>,
    val encounters: List<EncounterSlot>,
    val questSteps: List<QuestStepSkeleton>,
    val threatClockMax: Int = 6
)

object BackboneTemplates {

    private val MYSTERY_VARIANTS = listOf(
        CampaignTemplate(
            templateId = "mystery_manor_v1",
            archetype = "mystery",
            variantName = "The Manor Poisoning",
            places = listOf(
                PlaceSlot("P1", "start", 2),
                PlaceSlot("P2", "midpoint", 2),
                PlaceSlot("P3", "midpoint", 2),
                PlaceSlot("P4", "midpoint", 2),
                PlaceSlot("P5", "finale", 3)
            ),
            npcs = listOf(
                NpcRoleSlot("N1", "victim", VoiceArchetype.DRY),
                NpcRoleSlot("N2", "suspect_1", VoiceArchetype.FORMAL),
                NpcRoleSlot("N3", "suspect_2", VoiceArchetype.BLUNT),
                NpcRoleSlot("N4", "suspect_3", VoiceArchetype.CHATTY),
                NpcRoleSlot("N5", "witness", VoiceArchetype.WARM),
                NpcRoleSlot("N6", "ally", VoiceArchetype.GRUFF)
            ),
            secrets = listOf(
                SecretSlot("SEC1", "Motive of Greed", "killer_is_suspect_2"),
                SecretSlot("SEC2", "Poison Source", "poison_from_conservatory"),
                SecretSlot("SEC3", "Hidden Will", "will_concealed_in_library")
            ),
            clues = listOf(
                ClueSlot("CL1", "P1", "search", pointsToSecretId = "SEC2"),
                ClueSlot("CL2", "P2", "search", prerequisiteClueId = "CL1", pointsToSecretId = "SEC3"),
                ClueSlot("CL3", "P3", "talk", minNpcAttitude = 1, pointsToSecretId = "SEC2"),
                ClueSlot("CL4", "P2", "skill", poiExamined = "POI_LIB_1", pointsToSecretId = "SEC3"),
                ClueSlot("CL5", "P4", "talk", prerequisiteClueId = "CL3", pointsToSecretId = "SEC1"),
                ClueSlot("CL6", "P5", "item", prerequisiteClueId = "CL5", pointsToSecretId = "SEC1")
            ),
            encounters = listOf(
                EncounterSlot("ENC1", "P4", "Rival Henchman", 2, EncounterTrigger.DIALOGUE_THREAT),
                EncounterSlot("ENC2", "P5", "Desperate Assassin", 1, EncounterTrigger.ON_ENTER)
            ),
            questSteps = listOf(
                QuestStepSkeleton(1, "Investigate the crime scene and gather initial testimonies.", "search", "talk"),
                QuestStepSkeleton(2, "Uncover the poison source and locate the hidden documentation.", "skill", "item"),
                QuestStepSkeleton(3, "Confront the true perpetrator before they escape.", "talk", "skill")
            ),
            threatClockMax = 6
        ),
        CampaignTemplate(
            templateId = "mystery_dockside_v2",
            archetype = "mystery",
            variantName = "The Dockside Murder",
            places = listOf(
                PlaceSlot("P1", "start", 2),
                PlaceSlot("P2", "midpoint", 2),
                PlaceSlot("P3", "midpoint", 2),
                PlaceSlot("P4", "midpoint", 2),
                PlaceSlot("P5", "finale", 3)
            ),
            npcs = listOf(
                NpcRoleSlot("N1", "victim", VoiceArchetype.BLUNT),
                NpcRoleSlot("N2", "suspect_1", VoiceArchetype.GRUFF),
                NpcRoleSlot("N3", "suspect_2", VoiceArchetype.CHATTY),
                NpcRoleSlot("N4", "witness", VoiceArchetype.WARM),
                NpcRoleSlot("N5", "ally", VoiceArchetype.FORMAL)
            ),
            secrets = listOf(
                SecretSlot("SEC1", "Smuggler Payoff", "harbor_master_bribed"),
                SecretSlot("SEC2", "Murder Weapon", "dagger_thrown_in_harbor")
            ),
            clues = listOf(
                ClueSlot("CL1", "P1", "talk", pointsToSecretId = "SEC1"),
                ClueSlot("CL2", "P2", "search", pointsToSecretId = "SEC2"),
                ClueSlot("CL3", "P3", "skill", prerequisiteClueId = "CL1", pointsToSecretId = "SEC1"),
                ClueSlot("CL4", "P4", "item", prerequisiteClueId = "CL2", pointsToSecretId = "SEC2")
            ),
            encounters = listOf(
                EncounterSlot("ENC1", "P3", "Dockside Thugs", 2, EncounterTrigger.ON_SEARCH_FAIL),
                EncounterSlot("ENC2", "P5", "Traitorous Captain", 1, EncounterTrigger.ON_ENTER)
            ),
            questSteps = listOf(
                QuestStepSkeleton(1, "Question the harbor crew at the tavern.", "talk", "skill"),
                QuestStepSkeleton(2, "Search the warehouse and pier for the discarded weapon.", "search", "item"),
                QuestStepSkeleton(3, "Corner the bribed official on the flagship.", "talk", "skill")
            ),
            threatClockMax = 6
        )
    )

    private val ESCAPE_SIEGE_VARIANTS = listOf(
        CampaignTemplate(
            templateId = "escape_tower_v1",
            archetype = "escape_siege",
            variantName = "Tower Siege",
            places = listOf(
                PlaceSlot("P1", "start", 2),
                PlaceSlot("P2", "midpoint", 2),
                PlaceSlot("P3", "midpoint", 2),
                PlaceSlot("P4", "midpoint", 2),
                PlaceSlot("P5", "finale", 3)
            ),
            npcs = listOf(
                NpcRoleSlot("N1", "commander", VoiceArchetype.BLUNT),
                NpcRoleSlot("N2", "engineer", VoiceArchetype.DRY),
                NpcRoleSlot("N3", "scout", VoiceArchetype.GRUFF),
                NpcRoleSlot("N4", "refugee", VoiceArchetype.WARM)
            ),
            secrets = listOf(
                SecretSlot("SEC1", "Siege Engine Weakness", "catapult_gear_jammed"),
                SecretSlot("SEC2", "Secret Tunnel Exit", "passage_under_armory")
            ),
            clues = listOf(
                ClueSlot("CL1", "P1", "talk", pointsToSecretId = "SEC1"),
                ClueSlot("CL2", "P2", "search", pointsToSecretId = "SEC2"),
                ClueSlot("CL3", "P3", "skill", prerequisiteClueId = "CL1", pointsToSecretId = "SEC1"),
                ClueSlot("CL4", "P4", "item", prerequisiteClueId = "CL2", pointsToSecretId = "SEC2")
            ),
            encounters = listOf(
                EncounterSlot("ENC1", "P2", "Vanguard Raiders", 2, EncounterTrigger.CLOCK_STAGE),
                EncounterSlot("ENC2", "P4", "Breaching Squad", 3, EncounterTrigger.CLOCK_STAGE),
                EncounterSlot("ENC3", "P5", "Siege Commander", 1, EncounterTrigger.ON_ENTER)
            ),
            questSteps = listOf(
                QuestStepSkeleton(1, "Secure the inner gatehouse and organize defenders.", "talk", "skill"),
                QuestStepSkeleton(2, "Sabotage the enemy siege engine or uncover the escape tunnel.", "search", "item"),
                QuestStepSkeleton(3, "Hold off the breaching wave until the evacuation is complete.", "skill", "talk")
            ),
            threatClockMax = 5
        )
    )

    private val DUNGEON_VARIANTS = listOf(
        CampaignTemplate(
            templateId = "dungeon_crypt_v1",
            archetype = "dungeon",
            variantName = "Crypt of the Sunken King",
            places = listOf(
                PlaceSlot("P1", "start", 2),
                PlaceSlot("P2", "midpoint", 2),
                PlaceSlot("P3", "midpoint", 2),
                PlaceSlot("P4", "midpoint", 2),
                PlaceSlot("P5", "finale", 3)
            ),
            npcs = listOf(
                NpcRoleSlot("N1", "trapped_explorer", VoiceArchetype.WARM),
                NpcRoleSlot("N2", "ghostly_guardian", VoiceArchetype.FORMAL),
                NpcRoleSlot("N3", "rival_delver", VoiceArchetype.GRUFF)
            ),
            secrets = listOf(
                SecretSlot("SEC1", "King's Phylactery", "gem_embedded_in_throne"),
                SecretSlot("SEC2", "Trap Mechanism", "pressure_plates_disarmed_by_rune")
            ),
            clues = listOf(
                ClueSlot("CL1", "P1", "search", pointsToSecretId = "SEC2"),
                ClueSlot("CL2", "P2", "skill", prerequisiteClueId = "CL1", pointsToSecretId = "SEC2"),
                ClueSlot("CL3", "P3", "talk", pointsToSecretId = "SEC1"),
                ClueSlot("CL4", "P4", "item", prerequisiteClueId = "CL3", pointsToSecretId = "SEC1")
            ),
            encounters = listOf(
                EncounterSlot("ENC1", "P2", "Skeleton Warriors", 2, EncounterTrigger.ON_ENTER),
                EncounterSlot("ENC2", "P4", "Crypt Wight", 1, EncounterTrigger.ON_SEARCH_FAIL),
                EncounterSlot("ENC3", "P5", "Undead King", 1, EncounterTrigger.ON_ENTER)
            ),
            questSteps = listOf(
                QuestStepSkeleton(1, "Bypass the trapped entryway into the burial vault.", "search", "skill"),
                QuestStepSkeleton(2, "Retrieve the sanctified key from the guardian.", "talk", "item"),
                QuestStepSkeleton(3, "Destroy the king's phylactery and cleanse the inner sanctum.", "skill", "item")
            ),
            threatClockMax = 6
        )
    )

    private val OPEN_WORLD_VARIANTS = listOf(
        CampaignTemplate(
            templateId = "open_world_borderlands_v1",
            archetype = "open-world",
            variantName = "Borderlands Frontier",
            places = listOf(
                PlaceSlot("P1", "start", 2),
                PlaceSlot("P2", "midpoint", 2),
                PlaceSlot("P3", "midpoint", 2),
                PlaceSlot("P4", "midpoint", 2),
                PlaceSlot("P5", "finale", 3)
            ),
            npcs = listOf(
                NpcRoleSlot("N1", "mayor", VoiceArchetype.FORMAL),
                NpcRoleSlot("N2", "merchant", VoiceArchetype.CHATTY),
                NpcRoleSlot("N3", "ranger", VoiceArchetype.BLUNT),
                NpcRoleSlot("N4", "outcast", VoiceArchetype.GRUFF)
            ),
            secrets = listOf(
                SecretSlot("SEC1", "Corrupt Warden", "warden_allied_with_bandits"),
                SecretSlot("SEC2", "Ancient Relic Location", "relic_buried_at_sunken_village"),
                SecretSlot("SEC3", "Bandit Stronghold Entry", "secret_grate_behind_waterfall")
            ),
            clues = listOf(
                ClueSlot("CL1", "P1", "talk", pointsToSecretId = "SEC1"),
                ClueSlot("CL2", "P2", "search", pointsToSecretId = "SEC2"),
                ClueSlot("CL3", "P3", "skill", prerequisiteClueId = "CL1", pointsToSecretId = "SEC1"),
                ClueSlot("CL4", "P2", "item", prerequisiteClueId = "CL2", pointsToSecretId = "SEC2"),
                ClueSlot("CL5", "P4", "talk", pointsToSecretId = "SEC3"),
                ClueSlot("CL6", "P4", "search", prerequisiteClueId = "CL5", pointsToSecretId = "SEC3")
            ),
            encounters = listOf(
                EncounterSlot("ENC1", "P3", "Highway Bandits", 2, EncounterTrigger.ON_ENTER),
                EncounterSlot("ENC2", "P5", "Bandit Warlord", 1, EncounterTrigger.ON_ENTER)
            ),
            questSteps = listOf(
                QuestStepSkeleton(1, "Investigate rumors at the crossroads settlement.", "talk", "search"),
                QuestStepSkeleton(2, "Explore the wilderness landmarks for clues to the corruption.", "search", "skill"),
                QuestStepSkeleton(3, "Infiltrate the bandit stronghold and restore peace to the frontier.", "skill", "item")
            ),
            threatClockMax = 8
        )
    )

    private val ADVENTURE_VARIANTS = listOf(
        CampaignTemplate(
            templateId = "adventure_bounty_v1",
            archetype = "adventure",
            variantName = "Bounty at Oakhaven",
            places = listOf(
                PlaceSlot("P1", "start", 2),
                PlaceSlot("P2", "midpoint", 2),
                PlaceSlot("P3", "midpoint", 2),
                PlaceSlot("P4", "midpoint", 2),
                PlaceSlot("P5", "finale", 3)
            ),
            npcs = listOf(
                NpcRoleSlot("N1", "guildmaster", VoiceArchetype.FORMAL),
                NpcRoleSlot("N2", "client", VoiceArchetype.WARM),
                NpcRoleSlot("N3", "veteran_mercenary", VoiceArchetype.GRUFF),
                NpcRoleSlot("N4", "informant", VoiceArchetype.CHATTY)
            ),
            secrets = listOf(
                SecretSlot("SEC1", "Stolen Ledger", "ledger_hidden_in_mine"),
                SecretSlot("SEC2", "Client's Secret Betrayal", "client_hired_the_thieves")
            ),
            clues = listOf(
                ClueSlot("CL1", "P1", "talk", pointsToSecretId = "SEC1"),
                ClueSlot("CL2", "P2", "search", pointsToSecretId = "SEC1"),
                ClueSlot("CL3", "P3", "skill", prerequisiteClueId = "CL1", pointsToSecretId = "SEC2"),
                ClueSlot("CL4", "P4", "item", prerequisiteClueId = "CL3", pointsToSecretId = "SEC2")
            ),
            encounters = listOf(
                EncounterSlot("ENC1", "P3", "Mercenary Scouts", 2, EncounterTrigger.ON_ENTER),
                EncounterSlot("ENC2", "P5", "Rogue Mercenary Captain", 1, EncounterTrigger.ON_ENTER)
            ),
            questSteps = listOf(
                QuestStepSkeleton(1, "Accept the contract at the Guild Hall and interview the client.", "talk", "search"),
                QuestStepSkeleton(2, "Track the thieves through the woods to the abandoned mine.", "search", "skill"),
                QuestStepSkeleton(3, "Recover the stolen ledger and confront the true mastermind.", "talk", "item")
            ),
            threatClockMax = 6
        )
    )

    fun getTemplate(archetype: String, shape: String = "graph", variantSeed: Int = 0): CampaignTemplate {
        val cleanArch = archetype.lowercase().trim()
        val templates = when {
            cleanArch.contains("mystery") -> MYSTERY_VARIANTS
            cleanArch.contains("escape") || cleanArch.contains("siege") || cleanArch.contains("survival") -> ESCAPE_SIEGE_VARIANTS
            cleanArch.contains("dungeon") || cleanArch.contains("crypt") || cleanArch.contains("vault") -> DUNGEON_VARIANTS
            cleanArch.contains("open") || cleanArch.contains("sandbox") -> OPEN_WORLD_VARIANTS
            else -> ADVENTURE_VARIANTS
        }
        val idx = Math.abs(variantSeed) % templates.size
        return templates[idx]
    }
}
