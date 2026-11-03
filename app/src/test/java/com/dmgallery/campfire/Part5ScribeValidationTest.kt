package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlinx.coroutines.runBlocking

class Part5ScribeValidationTest {

    private lateinit var storyDao: InMemoryStoryDao
    private lateinit var kbDao: InMemoryKbEntryDao
    private lateinit var campDao: InMemoryCampaignDao
    private lateinit var charDao: InMemoryCharacterDao
    private lateinit var relDao: InMemoryRelationDao
    private lateinit var repo: StoryRepository

    @Before
    fun setup() {
        DndLogger.clearMemoryLogs()
        storyDao = InMemoryStoryDao()
        kbDao = InMemoryKbEntryDao()
        campDao = InMemoryCampaignDao()
        charDao = InMemoryCharacterDao()
        relDao = InMemoryRelationDao()
        repo = StoryRepository(storyDao, kbDao, campDao, charDao, relDao)
    }

    private suspend fun seedTestCampaign(id: String = "camp_part5"): Pair<StoryStateEntity, CharacterSheet> {
        val state = StoryStateEntity(
            campaignId = id,
            schemaVersion = 1,
            day = 1,
            minuteOfDay = 480,
            currentLocationId = "${id}_L1",
            worldStage = "Approaching storm",
            clockUnit = "days",
            clockValue = 0,
            clockMax = 5,
            flags = JSONObject().toString(),
            legacyMode = false
        )
        storyDao.saveState(state)

        val loc1 = LocationEntity(
            id = "${id}_L1",
            campaignId = id,
            rosterId = "L1",
            name = "Iron Keep",
            region = "Fortified castle",
            visited = true
        )
        val loc2 = LocationEntity(
            id = "${id}_L2",
            campaignId = id,
            rosterId = "L2",
            name = "Dark Cave",
            region = "Dank cavern",
            visited = false
        )
        storyDao.saveLocations(listOf(loc1, loc2))

        val npc1 = NpcEntity(
            id = "${id}_N1",
            campaignId = id,
            rosterId = "N1",
            name = "Gareth",
            attitude = 0,
            metState = "MET",
            homeLocationId = "${id}_L1",
            lastSeenLocationId = "${id}_L1"
        )
        storyDao.saveNpc(npc1)

        val q1 = QuestEntity(
            id = "${id}_Q1",
            campaignId = id,
            rosterId = "Q1",
            title = "Rescue the Courier",
            status = "ACTIVE"
        )
        val s1 = QuestStepEntity(
            id = "${id}_S1",
            campaignId = id,
            questId = q1.id,
            rosterId = "Q1.1",
            idx = 1,
            text = "Enter Dark Cave",
            triggerType = "VISIT_LOC",
            triggerRef = "L2",
            status = "ACTIVE"
        )
        val s2 = QuestStepEntity(
            id = "${id}_S2",
            campaignId = id,
            questId = q1.id,
            rosterId = "Q1.2",
            idx = 2,
            text = "Defeat the captor",
            triggerType = "MANUAL",
            status = "PENDING"
        )
        storyDao.saveQuest(q1)
        storyDao.saveQuestSteps(listOf(s1, s2))

        val sheet = CharacterSheet(
            name = "Hero",
            cls = "Fighter",
            race = "Human",
            level = 1,
            hp = 12,
            hpMax = 12,
            gold = 10,
            inventory = listOf(ItemEntry("Torch", 2))
        )
        charDao.save(CharacterEntity(id, sheet.toJson().toString(), System.currentTimeMillis()))

        return state to sheet
    }

    @Test
    fun testRosterBlockGeneration() = runBlocking {
        val campId = "camp_roster"
        seedTestCampaign(campId)

        val rosterBlock = repo.buildScribeRosterBlock(campId)
        assertTrue(rosterBlock.startsWith("ROSTER:"))
        assertTrue(rosterBlock.contains("Places: L1=Iron Keep; L2=Dark Cave"))
        assertTrue(rosterBlock.contains("NPCs: N1=Gareth"))
        assertTrue(rosterBlock.contains("Quests: Q1=Rescue the Courier [ACTIVE] (Q1.1:Enter Dark Cave [ACTIVE], Q1.2:Defeat the captor [PENDING])"))
    }

    @Test
    fun testValidScribeApplicationUpdatesEntity() = runBlocking {
        val campId = "camp_valid_scribe"
        seedTestCampaign(campId)

        val scribeJson = """
        {
            "scene": {
                "location": "Dark Cave",
                "present": ["Gareth"],
                "situation": "Standing inside the mouth of Dark Cave."
            },
            "notes": [
                {
                    "kind": "NPC",
                    "id": "N1",
                    "attitude": 2,
                    "status": "ALIVE"
                }
            ]
        }
        """.trimIndent()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = scribeJson,
            playerAction = "I walk into the cave with Gareth",
            dmReply = "You and Gareth enter the damp shadows of Dark Cave."
        )

        assertTrue("Valid updates applied", outcome.appliedCount >= 2)
        assertNotNull("Cave visited", outcome.newlyVisitedLocation)
        assertEquals("Dark Cave", outcome.newlyVisitedLocation!!.name)

        val freshNpc = storyDao.getNpcs(campId).first { it.rosterId == "N1" }
        assertEquals("Attitude increased to 2", 2, freshNpc.attitude)

        val logs = DndLogger.getMemoryLogs()
        assertTrue("LOC_VISITED logged", logs.any { it.contains("LOC_VISITED") && it.contains("Dark Cave") })
    }

    @Test
    fun testScribeOutOfOrderStepJumpRejected() = runBlocking {
        val campId = "camp_step_jump"
        seedTestCampaign(campId)

        // Attempt to complete step Q1.2 directly while Q1.1 is still pending
        val scribeJson = """
        {
            "notes": [
                {
                    "kind": "QUEST_STEP",
                    "id": "Q1.2",
                    "status": "DONE"
                }
            ]
        }
        """.trimIndent()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = scribeJson,
            playerAction = "I fight the boss",
            dmReply = "The captor falls before your blade!"
        )

        assertTrue(outcome.rejectedReasons.any { it.contains("illegal out-of-order quest step jump") })
        val s2 = storyDao.getQuestSteps(campId).first { it.rosterId == "Q1.2" }
        assertEquals("Step Q1.2 must remain PENDING", "PENDING", s2.status)
    }

    @Test
    fun testAttitudeChangeClampedToThree() = runBlocking {
        val campId = "camp_attitude"
        seedTestCampaign(campId)

        // Attempt attitude jump of +5
        val scribeJson = """
        {
            "notes": [
                {
                    "kind": "NPC",
                    "id": "N1",
                    "attitude": 5
                }
            ]
        }
        """.trimIndent()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = scribeJson,
            playerAction = "I save Gareth's life",
            dmReply = "Gareth beams with immense gratitude!"
        )

        assertTrue(outcome.rejectedReasons.any { it.contains("clamped to -3..3") })
        val npcAfter = storyDao.getNpcs(campId).first { it.rosterId == "N1" }
        assertEquals("Attitude change must be clamped to +3", 3, npcAfter.attitude)
    }

    @Test
    fun testHeroHpGoldAndItemValidationAgainstDmReply() = runBlocking {
        val campId = "camp_hero_validation"
        seedTestCampaign(campId)

        // 1. DM does NOT mention damage -> hp_change rejected
        val fakeDamageJson = """
        {
            "hero": {
                "hp_change": -4
            }
        }
        """.trimIndent()

        val outcome1 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = fakeDamageJson,
            playerAction = "I look at the wall",
            dmReply = "The stones are smooth and cool to the touch."
        )
        assertTrue(outcome1.rejectedReasons.any { it.contains("did not state damage or healing") })

        var sheetNow = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals(12, sheetNow.hp)

        // 2. DM explicitly mentions damage -> hp_change accepted
        val outcome2 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = fakeDamageJson,
            playerAction = "I trigger the trap",
            dmReply = "A dart shoots from the wall! You take 4 piercing damage."
        )
        assertNotNull(outcome2.updatedSheet)
        sheetNow = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals(8, sheetNow.hp) // 12 - 4

        // 3. DM does NOT mention gold -> gold_change rejected
        val fakeGoldJson = """
        {
            "hero": {
                "gold_change": 50
            }
        }
        """.trimIndent()
        val outcome3 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = fakeGoldJson,
            playerAction = "I meditate",
            dmReply = "You find inner peace."
        )
        assertTrue(outcome3.rejectedReasons.any { it.contains("did not state currency change") })
        sheetNow = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals(10, sheetNow.gold)

        // 4. DM mentions gold -> gold_change accepted
        val outcome4 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = fakeGoldJson,
            playerAction = "I ask for payment",
            dmReply = "Here is 50 gold coins for your trouble."
        )
        assertNotNull(outcome4.updatedSheet)
        sheetNow = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals(60, sheetNow.gold) // 10 + 50
    }

    @Test
    fun testForbiddenClockAndRewardDirectModificationsRejected() = runBlocking {
        val campId = "camp_forbidden"
        seedTestCampaign(campId)

        val forbiddenJson = """
        {
            "clock": 5,
            "rewards": "500 gold",
            "deadline": "Day 3",
            "notes": [
                {
                    "kind": "QUEST",
                    "id": "Q1",
                    "reward": "1000 gold",
                    "deadline": "tomorrow"
                }
            ]
        }
        """.trimIndent()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = forbiddenJson,
            playerAction = "test",
            dmReply = "test reply"
        )

        assertTrue(outcome.rejectedReasons.any { it.contains("Scribe tried to modify 'clock'") })
        assertTrue(outcome.rejectedReasons.any { it.contains("app owns rewards") })
        assertTrue(outcome.rejectedReasons.any { it.contains("app owns deadlines") })
    }

    @Test
    fun testProposalLifecycleShowAcceptAndReject() = runBlocking {
        val campId = "camp_proposals"
        seedTestCampaign(campId)

        // 1. Scribe proposes new NPC introduced in DM reply
        val proposeJson = """
        {
            "notes": [
                {
                    "kind": "PROPOSE",
                    "type": "NPC",
                    "name": "Captain Varis",
                    "summary": "Steadfast guard captain investigating the missing courier."
                }
            ]
        }
        """.trimIndent()

        val outcome1 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = proposeJson,
            playerAction = "Who approaches?",
            dmReply = "A heavily armored soldier named Captain Varis steps forward."
        )

        assertNotNull("Proposal card shown", outcome1.shownProposal)
        val prop = outcome1.shownProposal!!
        assertEquals("NPC", prop.kind)
        assertEquals("PENDING", prop.status)

        val logs = DndLogger.getMemoryLogs()
        assertTrue("PROPOSAL_SHOWN logged", logs.any { it.contains("PROPOSAL_SHOWN") && it.contains("Captain Varis") })

        // 2. Accept proposal: adds to roster as N2 and saves note
        val acceptResult = repo.acceptProposal(campId, prop.id)
        assertTrue(acceptResult)

        val freshNpcs = storyDao.getNpcs(campId)
        val varis = freshNpcs.firstOrNull { it.name == "Captain Varis" }
        assertNotNull("Varis added to NPC roster", varis)
        assertEquals("N2", varis!!.rosterId)
        assertEquals("MET", varis.metState)

        val propAfter = storyDao.getProposals(campId).first { it.id == prop.id }
        assertEquals("ACCEPTED", propAfter.status)

        val freshLogs = DndLogger.getMemoryLogs()
        assertTrue("PROPOSAL_APPLIED logged", freshLogs.any { it.contains("PROPOSAL_APPLIED") && it.contains("Captain Varis") })

        // 3. Reject a new proposal: marks REJECTED and adds to rejectedProposals
        val proposePlaceJson = """
        {
            "notes": [
                {
                    "kind": "PROPOSE",
                    "type": "PLACE",
                    "name": "Whispering Woods",
                    "summary": "Mysterious dense forest."
                }
            ]
        }
        """.trimIndent()

        val outcome2 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = proposePlaceJson,
            playerAction = "Where to next?",
            dmReply = "You could head toward Whispering Woods."
        )
        val placeProp = outcome2.shownProposal!!

        val rejectResult = repo.rejectProposal(campId, placeProp.id)
        assertTrue(rejectResult)

        val placeAfter = storyDao.getProposals(campId).first { it.id == placeProp.id }
        assertEquals("REJECTED", placeAfter.status)

        val stateAfter = storyDao.getState(campId)!!
        val flags = JSONObject(stateAfter.flags)
        val rejectedArr = flags.getJSONArray("rejectedProposals")
        assertTrue(rejectedArr.toString().contains("whispering woods"))

        // Future attempt to propose the same place is automatically rejected!
        val outcome3 = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = proposePlaceJson,
            playerAction = "Where?",
            dmReply = "Whispering Woods."
        )
        assertNull("Rejected item must not be proposed again", outcome3.shownProposal)
        assertTrue(outcome3.rejectedReasons.any { it.contains("previously rejected by user") })
    }
}
