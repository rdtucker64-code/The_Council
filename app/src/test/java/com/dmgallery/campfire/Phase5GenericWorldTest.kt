package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Phase5GenericWorldTest {

    @Test
    fun testCampaignSystemPresetAndCustomSerialization() {
        // 5e Preset
        val system5e = CampaignSystem.preset5e()
        assertEquals("D&D 5e", system5e.name)
        assertEquals(6, system5e.abilities.size)
        assertEquals("STR", system5e.abilities[0])
        assertTrue(system5e.skills.any { it.name == "Stealth" })

        // Custom Western System
        val westernSystem = CampaignSystem(
            name = "Wild West",
            abilities = listOf("GRIT", "AIM", "CHARM"),
            skills = listOf(
                SkillDef("Shoot", "AIM"),
                SkillDef("Ride", "GRIT"),
                SkillDef("Bargain", "CHARM")
            ),
            damageTypes = listOf("ballistic", "blunt", "fire"),
            resources = listOf(ResourceDef("Ammo", level = 1, max = 6, used = 0)),
            weaponProperties = listOf("reload", "ranged", "concealed")
        )

        val customSkin = CampaignSkin(
            species = listOf("Human"),
            currencySingular = "dollar",
            currencyPlural = "dollars",
            system = westernSystem
        )

        // Serialize and Deserialize
        val skinJson = customSkin.toJson()
        val restoredSkin = CampaignSkin.fromJson(skinJson)

        assertEquals("Wild West", restoredSkin.system.name)
        assertEquals(3, restoredSkin.system.abilities.size)
        assertEquals("GRIT", restoredSkin.system.abilities[0])
        assertEquals("Shoot", restoredSkin.system.skills[0].name)
        assertEquals("AIM", restoredSkin.system.skills[0].ability)
        assertEquals("ballistic", restoredSkin.system.damageTypes[0])
        assertEquals("Ammo", restoredSkin.system.resources[0].name)
    }

    @Test
    fun testDynamicSecretsCountInBuildPlan() {
        val plan5Secrets = BuildPlan(places = 8, cast = 10, secretsCount = 5)

        val rawBlocks = listOf(
            RawBlock("SECRET", "Secret 1", listOf("The mayor is a vampire.")),
            RawBlock("SECRET", "Secret 2", listOf("The mine holds dark ore.")),
            RawBlock("SECRET", "Secret 3", listOf("The sheriff was bribed.")),
            RawBlock("SECRET", "Secret 4", listOf("The train is carrying gold.")),
            RawBlock("SECRET", "Secret 5", listOf("The doctor has a cure.")),
            RawBlock("CLUE", "Clue 1", listOf("Points to Secret 1; Secret 2")),
            RawBlock("CLUE", "Clue 2", listOf("Points to Secret 1; Secret 3")),
            RawBlock("CLUE", "Clue 3", listOf("Points to Secret 2; Secret 4")),
            RawBlock("CLUE", "Clue 4", listOf("Points to Secret 3; Secret 5")),
            RawBlock("CLUE", "Clue 5", listOf("Points to Secret 4; Secret 5"))
        )

        val validationRes = CampaignBuilder.validateStoryStructure(rawBlocks, plan5Secrets)
        assertFalse("5 secrets with plan.secretsCount = 5 must pass secret count check",
            validationRes.violations.any { it.contains("Too many secrets") }
        )
    }

    @Test
    fun testRuntimeAppendApisAndExpansionGates() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao, kbDao, campDao)

        val campId = "append_camp_1"
        campDao.save(CampaignEntity(campId, "Append Test", "Test", System.currentTimeMillis(), System.currentTimeMillis()))
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = "P1"))
        storyDao.saveLocation(LocationEntity(id = "P1", campaignId = campId, rosterId = "P1", name = "Frontier Town", region = "Desert valley."))

        // Test Runtime Append APIs
        val newLoc = repo.addLocation(campId, "Trading Post", parentLocationId = "P1", region = "Outer town trading post")
        assertNotNull("addLocation must succeed", newLoc)
        assertEquals("P2", newLoc?.rosterId)

        val newNpc = repo.addNpc(campId, "Trader Dan", homeLocationId = newLoc!!.id)
        assertNotNull("addNpc must succeed", newNpc)
        assertEquals("N1", newNpc?.rosterId)

        val newClue = repo.addClue(campId, "Ledger Note", "Points to secret deal", locationId = newLoc.id, pointsTo = "SEC1")
        assertNotNull("addClue must succeed", newClue)
        assertEquals("C1", newClue?.rosterId)

        // Verify entities in DAO
        assertEquals(2, storyDao.getLocations(campId).size)
        assertEquals(1, storyDao.getNpcs(campId).size)
        assertEquals(1, storyDao.getClues(campId).size)
    }
}
