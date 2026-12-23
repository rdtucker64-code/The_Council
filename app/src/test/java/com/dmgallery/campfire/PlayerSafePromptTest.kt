package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlayerSafePromptTest {

    @Test
    fun playerSafeViewMasksSecretTopicsAndFields() {
        val secretTopicNote = KbEntryEntity(
            id = "kb_sec_1",
            kbId = "dnd_camp_1",
            topic = "DM Only: Secrets",
            title = "Harbor Murder",
            content = "DM only: Tilda Marsh poisoned the dockmaster's rum.",
            data = NoteData(
                "LORE",
                "Harbor Murder",
                linkedMapOf<String, Any>("DM only" to "Tilda Marsh poisoned the dockmaster's rum.")
            ).toJson(),
            createdAt = 1L,
            updatedAt = 1L
        )
        assertTrue(PlayerSafeView.fields(secretTopicNote).isEmpty())
        assertTrue(PlayerSafeView.secretFields(secretTopicNote).values.any { it.contains("poisoned") })

        val npcNote = KbEntryEntity(
            id = "kb_npc_1",
            kbId = "dnd_camp_1",
            topic = "NPCs",
            title = "Tilda Marsh",
            content = "Role: Baker\nPublic want: Keep the bakery ovens lit\nMotivation: Embezzling harbor funds\nAlibi: Baking bread\nDM only: Poisons rivals",
            data = NoteData(
                "NPC",
                "Tilda Marsh",
                linkedMapOf<String, Any>(
                    "Role" to "Baker",
                    "Personality" to "Warm and chatty",
                    "Public want" to "Keep the bakery ovens lit",
                    "Motivation" to "Embezzling harbor funds",
                    "Alibi" to "Baking bread",
                    "DM only" to "Poisons rivals"
                )
            ).toJson(),
            createdAt = 2L,
            updatedAt = 2L
        )
        val safe = PlayerSafeView.fields(npcNote)
        assertEquals("Baker", safe["Role"])
        assertEquals("Keep the bakery ovens lit", safe["Public want"])
        assertFalse(safe.containsKey("Motivation"))
        assertFalse(safe.containsKey("Alibi"))
        assertFalse(safe.containsKey("DM only"))
    }

    @Test
    fun narratorAndNpcPromptsContainZeroSecretStrings() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        val repo = StoryRepository(storyDao, kbDao, campDao, charDao, relDao)

        val cid = "camp_leak_audit"
        val kbId = DndConfig.campaignKbId(cid)
        val sheet = CharacterSheet.fromFields("Kael", mapOf("level" to "2", "class" to "Rogue"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))

        val loc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Harbor Bakery",
            visited = true,
            baseDescription = "Warm flour dust hangs over stone ovens."
        )
        storyDao.saveLocation(loc)

        // Secret does NOT use any old blocklist words ("hidden", "secret", "spy", "traitor")!
        val npcSecretMotive = "Embezzling harbor customs silver to pay off syndicate smugglers"
        val stepSecretText = "Confront Tilda Marsh about embezzling customs silver (Routes: accuse Tilda OR steal ledger)"
        val secretTruth = "The harbor master was poisoned with nightshade in his morning tea"

        val npcNote = KbEntryEntity(
            id = "${cid}_kb_npc",
            kbId = kbId,
            topic = "NPCs",
            title = "Tilda Marsh",
            content = "",
            data = NoteData(
                "NPC",
                "Tilda Marsh",
                linkedMapOf<String, Any>(
                    "Role" to "Village Baker",
                    "Personality" to "Brisk and polite",
                    "Public want" to "Buy cheap grain before winter",
                    "Motivation" to npcSecretMotive,
                    "DM only" to secretTruth
                )
            ).toJson(),
            createdAt = 1L,
            updatedAt = 1L
        )
        val secretNote = KbEntryEntity(
            id = "${cid}_kb_sec",
            kbId = kbId,
            topic = "DM Only: Secrets",
            title = "Poison Plot",
            content = "",
            data = NoteData("LORE", "Poison Plot", linkedMapOf<String, Any>("DM only" to secretTruth)).toJson(),
            createdAt = 2L,
            updatedAt = 2L
        )
        kbDao.save(npcNote)
        kbDao.save(secretNote)

        val npc = NpcEntity(
            id = "${cid}_N1",
            campaignId = cid,
            rosterId = "N1",
            name = "Tilda Marsh",
            kbEntryId = npcNote.id,
            homeLocationId = loc.id,
            lastSeenLocationId = loc.id,
            metState = "MET",
            role = "Village Baker",
            personality = "Brisk and polite",
            motivation = npcSecretMotive
        )
        storyDao.saveNpc(npc)

        val flags = org.json.JSONObject()
        NestedFlagsCodec.setNpcProfile(
            flags,
            npc.id,
            NpcCharacterProfile(
                publicRole = "Village Baker",
                publicWant = "Buy cheap grain before winter",
                publicPersonality = "Brisk and polite"
            )
        )
        storyDao.saveState(
            StoryStateEntity(
                campaignId = cid,
                currentLocationId = loc.id,
                flags = flags.toString()
            )
        )
        storyDao.saveQuest(QuestEntity(id = "${cid}_Q1", campaignId = cid, rosterId = "Q1", title = "Harbor Trouble", status = "ACTIVE"))
        storyDao.saveQuestStep(
            QuestStepEntity(
                id = "${cid}_Q1.1",
                campaignId = cid,
                questId = "${cid}_Q1",
                rosterId = "Q1.1",
                idx = 1,
                text = stepSecretText,
                playerText = "Ask around the harbor about the missing customs silver.",
                status = "ACTIVE",
                routes = "[\"Accuse Tilda\", \"Steal ledger\"]"
            )
        )
        storyDao.saveClue(
            ClueEntity(
                id = "${cid}_C1",
                campaignId = cid,
                rosterId = "C1",
                title = "Nightshade Vial",
                text = "A crystal vial still smelling of crushed nightshade blossoms.",
                locationId = loc.id,
                status = "HIDDEN"
            )
        )

        var capturedNarratorPrompt = ""
        TurnEngine(repo).executeTurn(
            campaignId = cid,
            playerInput = "I look around the bakery",
            skin = CampaignSkin.defaultFantasy(),
            sheet = sheet
        ) { sys, turn ->
            capturedNarratorPrompt = "$sys\n$turn"
            "Flour drifts across the warm counter."
        }
        assertFalse(capturedNarratorPrompt.contains("embezzling", ignoreCase = true))
        assertFalse(capturedNarratorPrompt.contains("syndicate smugglers", ignoreCase = true))
        assertFalse(capturedNarratorPrompt.contains("nightshade", ignoreCase = true))
        assertFalse(capturedNarratorPrompt.contains("Confront Tilda", ignoreCase = true))

        val storyBlock = repo.buildStoryBlock(cid)
        assertFalse(storyBlock.contains("Routes:", ignoreCase = true))
        assertFalse(storyBlock.contains("Confront Tilda", ignoreCase = true))
        assertTrue(storyBlock.contains("Ask around the harbor"))

        val card = NpcConversationEngine.buildNpcCard(repo, cid, npc, loc.id, emptyList(), sheet)
        val convSys = NpcConversationEngine.buildConversationSystemPrompt(card)
        assertFalse(convSys.contains("embezzling", ignoreCase = true))
        assertFalse(convSys.contains("syndicate smugglers", ignoreCase = true))
        assertFalse(convSys.contains("nightshade", ignoreCase = true))
        assertTrue(convSys.contains("Buy cheap grain before winter"))
    }
}
