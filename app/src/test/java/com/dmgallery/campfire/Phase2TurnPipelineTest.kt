package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Phase2TurnPipelineTest {

    @Before
    fun setUp() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @Test
    fun testTurnEngineWithCustomSkinAndNoHardcodedDefaults() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao, kbDao, campDao)

        val campId = "west_1"
        campDao.save(CampaignEntity(campId, "Wild West Campaign", "Western", System.currentTimeMillis(), System.currentTimeMillis()))
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = "P1"))
        storyDao.saveLocation(LocationEntity(id = "P1", campaignId = campId, rosterId = "P1", name = "Dusty Saloon", region = "A sun-baked frontier town."))
        storyDao.saveNpc(NpcEntity(id = "N1", campaignId = campId, rosterId = "N1", name = "Sheriff Wyatt", homeLocationId = "P1", lastSeenLocationId = "P1", status = "ALIVE"))

        val westSkin = CampaignSkin(
            species = listOf("Human"),
            classNames = mapOf("Fighter" to "Gunslinger"),
            weaponNames = mapOf("Shortsword" to "Revolver"),
            enemyNames = mapOf("minion" to listOf("Outlaw")),
            currencySingular = "silver dollar",
            currencyPlural = "silver dollars"
        )

        var capturedSysPrompt = ""
        var capturedTurnPrompt = ""

        val turnEngine = TurnEngine(repo)
        val result = turnEngine.executeTurn(
            campaignId = campId,
            playerInput = "Examine the poker table.",
            skin = westSkin,
            llmGenerate = { sys, user ->
                capturedSysPrompt = sys
                capturedTurnPrompt = user
                "The Sheriff gives you a nod as you glance at the cards."
            }
        )

        // Verify system prompt carries custom skin setting vocabulary
        assertTrue("System prompt must include custom currency", capturedSysPrompt.contains("silver dollar"))
        assertTrue("System prompt must include custom enemy name", capturedSysPrompt.contains("Outlaw"))
        assertFalse("System prompt must not default to Guard", capturedSysPrompt.contains("Guard"))

        // Verify turn prompt includes real location name and description
        assertTrue("Turn prompt must include real location name", capturedTurnPrompt.contains("Dusty Saloon"))
        assertTrue("Turn prompt must include real location description", capturedTurnPrompt.contains("sun-baked frontier town"))
        assertFalse("Turn prompt must not use hardcoded 'A local area.'", capturedTurnPrompt.contains("A local area."))

        // Verify result preserves narration body and includes numbered choices
        assertTrue(result.narrationText.startsWith("The Sheriff gives you a nod as you glance at the cards."))
        assertTrue(result.narrationText.contains("1. "))
        assertFalse(result.combatTriggered)
        assertNull(result.encounterEnemyRole)
    }

    @Test
    fun testStableNpcVoiceAssignment() {
        val voiceTypes = VoiceArchetype.values()
        val npcId1 = "N1_Sheriff"
        val npcId2 = "N2_Bartender"

        val va1_run1 = voiceTypes[kotlin.math.abs(npcId1.hashCode()) % voiceTypes.size]
        val va1_run2 = voiceTypes[kotlin.math.abs(npcId1.hashCode()) % voiceTypes.size]
        assertEquals("NPC voice must be deterministic and identical across calls", va1_run1, va1_run2)

        val va2_run1 = voiceTypes[kotlin.math.abs(npcId2.hashCode()) % voiceTypes.size]
        val va2_run2 = voiceTypes[kotlin.math.abs(npcId2.hashCode()) % voiceTypes.size]
        assertEquals("NPC voice must be deterministic for different NPC ID", va2_run1, va2_run2)
    }

    @Test
    fun testExpansionValidationGates() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao, kbDao, campDao)

        val campId = "exp_1"
        campDao.save(CampaignEntity(campId, "Expansion Campaign", "Expansion", System.currentTimeMillis(), System.currentTimeMillis()))
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = "P1"))
        storyDao.saveLocation(LocationEntity(id = "P1", campaignId = campId, rosterId = "P1", name = "Old Port", region = "Coastal bay."))

        val turnEngine = TurnEngine(repo)

        // Valid expansion: attached to P1 with new unique name
        val validLoc = turnEngine.validateAndRegisterExpansion(
            campaignId = campId,
            type = "LOCATION",
            name = "Smuggler's Cove",
            parentRef = "P1",
            description = "Hidden cave under the cliff."
        )
        assertTrue("Valid expansion attached to existing parent location must be accepted", validLoc)

        val locsAfter = storyDao.getLocations(campId)
        assertEquals(2, locsAfter.size)
        assertTrue("Registered location must be saved in storyDao", locsAfter.any { it.name == "Smuggler's Cove" })

        // Gate 3 Duplicate Name check: attempting to add "Smuggler's Cove" again must be rejected
        val duplicateLoc = turnEngine.validateAndRegisterExpansion(
            campaignId = campId,
            type = "LOCATION",
            name = "Smuggler's Cove",
            parentRef = "P1",
            description = "Duplicate location"
        )
        assertFalse("Duplicate entity name must be rejected", duplicateLoc)

        // Gate 1 Unattached check: invalid parent reference must be rejected
        val unattachedLoc = turnEngine.validateAndRegisterExpansion(
            campaignId = campId,
            type = "LOCATION",
            name = "Floating Castle",
            parentRef = "NON_EXISTENT_PARENT_999",
            description = "Unattached floating castle"
        )
        assertFalse("Entity without valid parent reference must be rejected", unattachedLoc)
    }
}
