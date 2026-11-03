package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlinx.coroutines.runBlocking

class Part4QuestsTest {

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

    private suspend fun seedBaseCampaign(id: String = "camp_part4"): Pair<StoryStateEntity, CharacterSheet> {
        val state = StoryStateEntity(
            campaignId = id,
            schemaVersion = 1,
            day = 1,
            minuteOfDay = 480, // 08:00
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
            name = "Village Inn",
            region = "Cozy village inn",
            layoutType = "tavern",
            visited = true
        )
        val loc2 = LocationEntity(
            id = "${id}_L2",
            campaignId = id,
            rosterId = "L2",
            name = "Ancient Shrine",
            region = "Overgrown stone ruins",
            layoutType = "ruins",
            visited = false
        )
        val loc3 = LocationEntity(
            id = "${id}_L3",
            campaignId = id,
            rosterId = "L3",
            name = "Mountain Outpost",
            region = "High defensive outpost",
            layoutType = "fort",
            visited = false
        )
        storyDao.saveLocations(listOf(loc1, loc2, loc3))

        val edge1 = LocationEdgeEntity("${id}_E1", id, "${id}_L1", "${id}_L2", travelMinutes = 30)
        val edge2 = LocationEdgeEntity("${id}_E2", id, "${id}_L2", "${id}_L3", travelMinutes = 60)
        storyDao.saveEdges(listOf(edge1, edge2))

        val npc1 = NpcEntity(
            id = "${id}_N1",
            campaignId = id,
            rosterId = "N1",
            name = "Elder Brian",
            attitude = 2,
            metState = "MET",
            homeLocationId = "${id}_L1",
            lastSeenLocationId = "${id}_L1"
        )
        val npc2 = NpcEntity(
            id = "${id}_N2",
            campaignId = id,
            rosterId = "N2",
            name = "Commander Vane",
            attitude = 0,
            metState = "HEARD_OF",
            homeLocationId = "${id}_L3",
            lastSeenLocationId = "${id}_L3"
        )
        storyDao.saveNpcs(listOf(npc1, npc2))

        val sheet = CharacterSheet(
            name = "Hero",
            cls = "Fighter",
            race = "Human",
            level = 1,
            xp = 0,
            hp = 12,
            hpMax = 12,
            gold = 10,
            inventory = listOf(ItemEntry("Rations", 3))
        )
        charDao.save(CharacterEntity(id, sheet.toJson().toString(), System.currentTimeMillis()))

        return state to sheet
    }

    @Test
    fun testStrictStepOrderingAndOutOfOrderRejection() = runBlocking {
        val campId = "camp_strict_order"
        seedBaseCampaign(campId)

        val q1 = QuestEntity(
            id = "${campId}_Q1",
            campaignId = campId,
            rosterId = "Q1",
            title = "Sanctuary Search",
            giverNpcId = "${campId}_N1",
            targetLocationId = "${campId}_L2",
            status = "ACTIVE",
            rewardXp = 100,
            rewardGold = 25,
            rewardItems = JSONArray().put("Silver Ring").toString()
        )
        storyDao.saveQuest(q1)

        val step1 = QuestStepEntity(
            id = "${campId}_S1",
            campaignId = campId,
            questId = q1.id,
            rosterId = "Q1.1",
            idx = 1,
            text = "Travel to the Ancient Shrine",
            triggerType = "VISIT_LOC",
            triggerRef = "L2",
            status = "ACTIVE",
            routes = JSONArray().put("Follow forest trail").put("Climb ridge").toString()
        )
        val step2 = QuestStepEntity(
            id = "${campId}_S2",
            campaignId = campId,
            questId = q1.id,
            rosterId = "Q1.2",
            idx = 2,
            text = "Speak with Elder Brian at the shrine",
            triggerType = "TALK_NPC",
            triggerRef = "N1",
            status = "PENDING"
        )
        val step3 = QuestStepEntity(
            id = "${campId}_S3",
            campaignId = campId,
            questId = q1.id,
            rosterId = "Q1.3",
            idx = 3,
            text = "Recover the Golden Key",
            triggerType = "HAVE_ITEM",
            triggerRef = "Golden Key",
            status = "PENDING"
        )
        storyDao.saveQuestSteps(listOf(step1, step2, step3))

        // Attempt out of order: player talks to N1 and has Golden Key, but has NOT visited L2
        val outcomeOutOfOrder = repo.evaluateQuestTriggers(
            campaignId = campId,
            visitedLocationId = "${campId}_L1", // at L1, not L2
            metNpcId = "${campId}_N1",
            inventoryItems = listOf("Golden Key")
        )
        assertEquals("Step 2 and 3 must not complete out of order", 0, outcomeOutOfOrder.completedSteps.size)
        assertEquals("Quest must not complete", 0, outcomeOutOfOrder.completedQuests.size)

        var freshSteps = storyDao.getQuestSteps(campId).sortedBy { it.idx }
        assertEquals("Step 1 must still be ACTIVE", "ACTIVE", freshSteps[0].status)
        assertEquals("Step 2 must still be PENDING", "PENDING", freshSteps[1].status)
        assertEquals("Step 3 must still be PENDING", "PENDING", freshSteps[2].status)

        // Now trigger Step 1: visit L2
        val outcomeStep1 = repo.evaluateQuestTriggers(
            campaignId = campId,
            visitedLocationId = "${campId}_L2"
        )
        assertEquals(1, outcomeStep1.completedSteps.size)
        assertEquals("Q1.1", outcomeStep1.completedSteps[0].rosterId)

        freshSteps = storyDao.getQuestSteps(campId).sortedBy { it.idx }
        assertEquals("Step 1 is DONE", "DONE", freshSteps[0].status)
        assertEquals("Step 2 is now ACTIVE", "ACTIVE", freshSteps[1].status)
        assertEquals("Step 3 is still PENDING", "PENDING", freshSteps[2].status)

        // Now trigger Step 2: talk to N1
        val outcomeStep2 = repo.evaluateQuestTriggers(
            campaignId = campId,
            metNpcId = "${campId}_N1"
        )
        assertEquals(1, outcomeStep2.completedSteps.size)
        assertEquals("Q1.2", outcomeStep2.completedSteps[0].rosterId)

        freshSteps = storyDao.getQuestSteps(campId).sortedBy { it.idx }
        assertEquals("Step 2 is DONE", "DONE", freshSteps[1].status)
        assertEquals("Step 3 is now ACTIVE", "ACTIVE", freshSteps[2].status)

        // Finally trigger Step 3: have item "Golden Key"
        val outcomeStep3 = repo.evaluateQuestTriggers(
            campaignId = campId,
            inventoryItems = listOf("Golden Key")
        )
        assertEquals(1, outcomeStep3.completedSteps.size)
        assertEquals("Q1.3", outcomeStep3.completedSteps[0].rosterId)
        assertEquals(1, outcomeStep3.completedQuests.size)
        assertEquals("Q1", outcomeStep3.completedQuests[0].rosterId)

        val freshQuest = storyDao.getQuests(campId).first { it.id == q1.id }
        assertEquals("Quest is DONE", "DONE", freshQuest.status)
        assertTrue("rewardGranted flag is true", freshQuest.rewardGranted)

        val logs = DndLogger.getMemoryLogs()
        assertTrue("Logged QUEST_STEP_DONE", logs.any { it.contains("QUEST_STEP_DONE") && it.contains("Q1.1") })
        assertTrue("Logged REWARD_GRANTED", logs.any { it.contains("REWARD_GRANTED") && it.contains("Silver Ring") })
    }

    @Test
    fun testRewardsGrantedOnceAndUpdateSheetDirectly() = runBlocking {
        val campId = "camp_rewards_once"
        val (_, initialSheet) = seedBaseCampaign(campId)
        assertEquals(0, initialSheet.xp)
        assertEquals(1, initialSheet.level)
        assertEquals(10, initialSheet.gold)

        // Create quest with 350 XP (crosses 300 XP threshold for Level 2), 40 gold, and "Ruby Gem"
        val q = QuestEntity(
            id = "${campId}_Q2",
            campaignId = campId,
            rosterId = "Q2",
            title = "Clear the Ruins",
            status = "ACTIVE",
            rewardXp = 350,
            rewardGold = 40,
            rewardItems = JSONArray().put("Ruby Gem").toString(),
            rewardGranted = false
        )
        val s = QuestStepEntity(
            id = "${campId}_S2_1",
            campaignId = campId,
            questId = q.id,
            rosterId = "Q2.1",
            idx = 1,
            text = "Enter the ruins",
            triggerType = "VISIT_LOC",
            triggerRef = "L2",
            status = "ACTIVE"
        )
        storyDao.saveQuest(q)
        storyDao.saveQuestStep(s)

        // First completion grants rewards
        val outcome = repo.evaluateQuestTriggers(campId, visitedLocationId = "${campId}_L2")
        assertEquals(1, outcome.completedQuests.size)
        assertEquals(350, outcome.totalXpGranted)
        assertEquals(40, outcome.totalGoldGranted)
        assertTrue(outcome.itemsGranted.any { it.name == "Ruby Gem" })
        assertTrue(outcome.rewardChatLines.isNotEmpty())
        assertTrue(outcome.rewardChatLines[0].contains("Ruby Gem"))

        // Verify sheet updated directly
        val updatedSheet = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals(350, updatedSheet.xp)
        assertEquals(2, updatedSheet.level) // Leveled up from 1 to 2!
        assertEquals(50, updatedSheet.gold) // 10 + 40
        assertTrue(updatedSheet.inventory.any { it.name.equals("Ruby Gem", ignoreCase = true) })

        val questAfter = storyDao.getQuests(campId).first { it.id == q.id }
        assertTrue(questAfter.rewardGranted)
        assertEquals("DONE", questAfter.status)

        // Second call must NOT re-grant rewards
        val secondOutcome = repo.evaluateQuestTriggers(campId, visitedLocationId = "${campId}_L2")
        assertEquals(0, secondOutcome.completedQuests.size)
        assertEquals(0, secondOutcome.rewardChatLines.size)
        assertEquals(0, secondOutcome.totalXpGranted)

        val sheetAfterSecond = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals(350, sheetAfterSecond.xp)
        assertEquals(50, sheetAfterSecond.gold)
        assertEquals(1, sheetAfterSecond.inventory.count { it.name.equals("Ruby Gem", ignoreCase = true) })
    }

    @Test
    fun testDeadlinesDayBasedExpiration() = runBlocking {
        val campId = "camp_deadline_days"
        seedBaseCampaign(campId)

        // Quest deadline: Day 2, 12:00 PM (minute 720)
        val q = QuestEntity(
            id = "${campId}_QD",
            campaignId = campId,
            rosterId = "QD",
            title = "Urgent Delivery",
            status = "ACTIVE",
            deadlineDay = 2,
            deadlineMinute = 720
        )
        storyDao.saveQuest(q)

        // Time is Day 1, 08:00 AM (480 min) -> not expired
        val exp1 = repo.checkQuestDeadlines(campId)
        assertTrue("Quest should not be expired yet", exp1.isEmpty())
        assertEquals("ACTIVE", storyDao.getQuests(campId).first { it.id == q.id }.status)

        // Advance time to Day 2, 01:00 PM (minute 780) -> expired!
        repo.advanceTime(campId, reason = "Long journey", minutesOverride = 1740) // +29 hours
        val stateNow = storyDao.getState(campId)!!
        assertEquals(2, stateNow.day)
        assertEquals(780, stateNow.minuteOfDay)

        val questAfter = storyDao.getQuests(campId).first { it.id == q.id }
        assertEquals("Quest status must be FAILED after deadline passes", "FAILED", questAfter.status)

        val logs = DndLogger.getMemoryLogs()
        assertTrue("Logs indicate quest FAILED", logs.any { it.contains("FAILED") && it.contains("QD") })
    }

    @Test
    fun testDeadlinesTurnBasedExpirationInEscapeClock() = runBlocking {
        val campId = "camp_deadline_turns"
        seedBaseCampaign(campId)

        // Switch to turns clockUnit
        val state = storyDao.getState(campId)!!.copy(clockUnit = "turns", clockValue = 1, clockMax = 10)
        storyDao.saveState(state)

        // Deadline encoded as 1000 + 4 turns = max turn 4
        val q = QuestEntity(
            id = "${campId}_QT",
            campaignId = campId,
            rosterId = "QT",
            title = "Escape the Building",
            status = "ACTIVE",
            deadlineDay = 1004
        )
        storyDao.saveQuest(q)

        val expBefore = repo.checkQuestDeadlines(campId)
        assertTrue(expBefore.isEmpty())

        // Tick clock past turn 4 to turn 5
        repo.tickWorldClock(campId, ticks = 4) // clockValue becomes 5
        val expAfter = repo.checkQuestDeadlines(campId)
        assertEquals(1, expAfter.size)
        assertEquals("FAILED", storyDao.getQuests(campId).first { it.id == q.id }.status)
    }

    @Test
    fun testCourierDeliveryPickupTravelAndDropoff() = runBlocking {
        val campId = "camp_courier"
        seedBaseCampaign(campId)

        val courierQuest = QuestEntity(
            id = "${campId}_QC",
            campaignId = campId,
            rosterId = "QC",
            title = "Medical Courier",
            giverNpcId = "${campId}_N1",
            targetLocationId = "${campId}_L3",
            status = "ACTIVE",
            rewardGold = 30
        )
        storyDao.saveQuest(courierQuest)

        // Step 1: Speak with Elder Brian to pick up Medical Supplies
        val step1 = QuestStepEntity(
            id = "${campId}_QC1",
            campaignId = campId,
            questId = courierQuest.id,
            rosterId = "QC.1",
            idx = 1,
            text = "Receive the Medical Supplies from Elder Brian",
            triggerType = "TALK_NPC",
            triggerRef = "N1",
            carryItem = "Medical Supplies",
            status = "ACTIVE"
        )
        // Step 2: Travel to Mountain Outpost
        val step2 = QuestStepEntity(
            id = "${campId}_QC2",
            campaignId = campId,
            questId = courierQuest.id,
            rosterId = "QC.2",
            idx = 2,
            text = "Travel through the pass to the Mountain Outpost",
            triggerType = "VISIT_LOC",
            triggerRef = "L3",
            carryItem = "Medical Supplies",
            status = "PENDING"
        )
        // Step 3: Deliver supplies to Commander Vane
        val step3 = QuestStepEntity(
            id = "${campId}_QC3",
            campaignId = campId,
            questId = courierQuest.id,
            rosterId = "QC.3",
            idx = 3,
            text = "Deliver the Medical Supplies to Commander Vane",
            triggerType = "TALK_NPC",
            triggerRef = "N2",
            carryItem = "Medical Supplies",
            status = "PENDING"
        )
        storyDao.saveQuestSteps(listOf(step1, step2, step3))

        // Initially hero has no Medical Supplies
        var heroSheet = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertFalse(heroSheet.inventory.any { it.name == "Medical Supplies" })

        // Complete Step 1
        repo.evaluateQuestTriggers(campId, metNpcId = "${campId}_N1")
        heroSheet = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertTrue("Step 1 gives carryItem to player", heroSheet.inventory.any { it.name == "Medical Supplies" })

        // Complete Step 2: Travel to L3
        repo.evaluateQuestTriggers(campId, visitedLocationId = "${campId}_L3")
        heroSheet = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertTrue("Player still carries Medical Supplies while traveling", heroSheet.inventory.any { it.name == "Medical Supplies" })

        // Complete Step 3: Deliver to Commander Vane
        val outcomeDeliver = repo.evaluateQuestTriggers(campId, metNpcId = "${campId}_N2")
        assertEquals(1, outcomeDeliver.completedQuests.size)

        heroSheet = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertFalse("Delivery step removes carryItem from inventory", heroSheet.inventory.any { it.name == "Medical Supplies" })
        assertEquals("Gold reward added", 40, heroSheet.gold) // 10 initial + 30 reward
    }

    @Test
    fun testJournalQuestsOmitsSecretsAndFormatsSteps() = runBlocking {
        val campId = "camp_journal_q"
        seedBaseCampaign(campId)

        val q = QuestEntity(
            id = "${campId}_QJ",
            campaignId = campId,
            rosterId = "QJ",
            title = "Rescue Hostage",
            giverNpcId = "${campId}_N1",
            targetLocationId = "${campId}_L2",
            status = "ACTIVE",
            rewardXp = 150,
            rewardGold = 20,
            rewardItems = JSONArray().put("Elixir of Health").toString()
        )
        val s1 = QuestStepEntity(
            id = "${campId}_QS1",
            campaignId = campId,
            questId = q.id,
            rosterId = "QJ.1",
            idx = 1,
            text = "Infiltrate the bandit hideout",
            triggerType = "VISIT_LOC",
            triggerRef = "L2",
            status = "DONE",
            routes = JSONArray().put("Front gate").put("Secret drainage grate").toString()
        )
        val s2 = QuestStepEntity(
            id = "${campId}_QS2",
            campaignId = campId,
            questId = q.id,
            rosterId = "QJ.2",
            idx = 2,
            text = "Locate cell key",
            triggerType = "HAVE_ITEM",
            triggerRef = "Cell Key",
            status = "ACTIVE",
            routes = JSONArray().put("Pickpocket jailer").put("Search guard room").toString()
        )
        val hiddenQuest = QuestEntity(
            id = "${campId}_Q_HIDDEN",
            campaignId = campId,
            rosterId = "QH",
            title = "Secret DM Trap",
            status = "HIDDEN"
        )
        storyDao.saveQuests(listOf(q, hiddenQuest))
        storyDao.saveQuestSteps(listOf(s1, s2))

        val journalQuests = repo.getJournalQuests(campId)
        assertEquals("Hidden quest must be omitted", 1, journalQuests.size)

        val jq = journalQuests[0]
        assertEquals("Rescue Hostage", jq.title)
        assertEquals("Elder Brian", jq.giverName)
        assertEquals("Ancient Shrine", jq.targetPlaceName)
        assertEquals(2, jq.steps.size)
        assertEquals("DONE", jq.steps[0].status)
        assertEquals("ACTIVE", jq.steps[1].status)
        assertEquals(listOf("Pickpocket jailer", "Search guard room"), jq.steps[1].routes)
        assertTrue(jq.rewardSummary.contains("150 XP"))
        assertTrue(jq.rewardSummary.contains("20 gold"))
        assertTrue(jq.rewardSummary.contains("Elixir of Health"))
    }
}
