package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TieredMapEngineTest {

    private fun setupRepo(): Triple<StoryRepository, InMemoryKbEntryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        return Triple(StoryRepository(storyDao, kbDao, campDao, charDao, relDao), kbDao, charDao)
    }

    @Test
    fun testThreeTierMapSnapshotAndStrictNpcContainment() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_map_tiers"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val snap = repo.getTieredMapSnapshot(cid)
        assertEquals(MapTier.LOCATION, snap.defaultTier)
        assertTrue(snap.worldMap.nodes.any { it.name == "Red Rock" })
        assertTrue(snap.worldMap.nodes.any { it.name == "Whispering Veil Hideout" })

        val locMap = snap.locationMap!!
        val squareNode = locMap.nodes.first { it.name == "Red Rock Square" }
        val innNode = locMap.nodes.first { it.name == "Red Rock Inn" }
        assertTrue(squareNode.current)
        assertTrue("Mayor Vance" in squareNode.npcNames)
        assertFalse("Mayor Vance" in innNode.npcNames)
        assertTrue("Brother Malakor" in innNode.npcNames)
        assertTrue("Barkeep Tessa" in innNode.npcNames)

        // Move via TurnEngine ("head to the inn") -> unmet NPCs shown as strangers (woman behind the bar / hooded man), NEVER Mayor Vance!
        var capturedPrompt = ""
        TurnEngine(repo).executeTurn(
            campaignId = cid,
            playerInput = "i nod and head to the inn",
            skin = CampaignSkin.defaultFantasy(),
            sheet = sheet
        ) { _, turnPrompt ->
            capturedPrompt = turnPrompt
            "A woman behind the bar looks up from the counter."
        }
        assertEquals("${cid}_L2", repo.storyDao.getState(cid)!!.currentLocationId)
        assertTrue(capturedPrompt.contains("a woman behind the bar"))
        assertTrue(capturedPrompt.contains("a nervous hooded man in the corner"))
        assertFalse("Unmet NPC names must not leak before introduction", capturedPrompt.contains("Brother Malakor"))
        assertFalse("Unmet NPC names must not leak before introduction", capturedPrompt.contains("Barkeep Tessa"))
        assertFalse("Mayor Vance must not appear in Red Rock Inn", capturedPrompt.contains("Mayor Vance"))
    }

    @Test
    fun testSafeIntraSettlementTravelVsOverlandRoadEncounters() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_road_encounters"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val locs = repo.storyDao.getLocations(cid)
        val square = locs.first { it.name == "Red Rock Square" }
        val inn = locs.first { it.name == "Red Rock Inn" }
        val crossroads = locs.first { it.name == "Crossroads Camp" }
        val skin = CampaignSkin.defaultFantasy()

        // Safe intra-settlement walk never triggers random road encounters
        repeat(100) { seed ->
            val res = TieredMapEngine.rollRoadEncounter(square, inn, 10, skin, Random(seed))
            assertFalse("Intra-town travel must never roll a random encounter", res.triggered)
        }

        // Overland travel (>= 30m) can trigger a road encounter
        val overlandRolls = (1..50).map { seed ->
            TieredMapEngine.rollRoadEncounter(square, crossroads, 60, skin, Random(seed))
        }
        assertTrue("Overland travel should occasionally trigger a road encounter", overlandRolls.any { it.triggered })
    }

    @Test
    fun testDungeonFogOfWarMasksUnvisitedRoomsUntilEntered() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_dungeon_fow"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val q1Id = "${cid}_Q1"
        val steps = dao.getStepsForQuest(q1Id).sortedBy { it.idx }
        dao.saveQuestStep(steps[0].copy(status = "DONE"))
        dao.saveQuestStep(steps[1].copy(status = "DONE"))
        dao.saveQuestStep(steps[2].copy(status = "DONE"))
        dao.saveQuestStep(steps[3].copy(status = "ACTIVE"))

        // Enter Whispering Veil Hideout
        NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = "${cid}_L3")
        val snap = repo.getTieredMapSnapshot(cid)
        assertEquals(MapTier.DUNGEON, snap.defaultTier)
        val dungeon = snap.dungeonMap!!
        assertEquals(4, dungeon.nodes.size)
        assertTrue(dungeon.nodes[0].current)
        assertEquals("Outer Guardhouse", dungeon.nodes[0].name)
        // Far unvisited room (index 3 = Cult Leader's Study) must be fog-of-war masked
        assertEquals("Unexplored Room (?)", dungeon.nodes[3].name)
        assertFalse(dungeon.nodes[3].isObjectiveRoom)
    }

    @Test
    fun testNpcCannotTeleportAndMustTravelOverEdgesWithTime() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_npc_travel_edges"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val vanceId = "${cid}_N1" // Starts at Red Rock Square (L1)
        val tessaId = "${cid}_N3" // Starts at Red Rock Inn (L2)

        // 1. Mayor Vance requests travel from L1 -> L3 (45m road) with only 10m elapsed -> stays at L1, in transit (35m left)
        val startMove = TieredMapEngine.requestNpcTravel(repo, cid, vanceId, "${cid}_L3", elapsedMinutes = 10)
        assertFalse("Vance must not teleport instantly", startMove.arrived)
        assertTrue("Vance should be in transit", startMove.inTransit)
        assertEquals("${cid}_L1", dao.getNpcs(cid).first { it.id == vanceId }.lastSeenLocationId)
        assertEquals(35, startMove.remainingMinutes)

        // 2. Advance time +20m -> still in transit (15m left), still at L1
        repo.advanceTime(cid, "explore", minutesOverride = 20)
        assertEquals("${cid}_L1", dao.getNpcs(cid).first { it.id == vanceId }.lastSeenLocationId)

        // 3. Advance time +15m -> arrives at L3 naturally!
        repo.advanceTime(cid, "explore", minutesOverride = 15)
        assertEquals("${cid}_L3", dao.getNpcs(cid).first { it.id == vanceId }.lastSeenLocationId)

        // 4. Multi-hop travel: Tessa goes L2 (Inn) -> L1 (Square, 10m) -> L6 (Smithy, 5m) with 10m elapsed
        val multiHop = TieredMapEngine.requestNpcTravel(repo, cid, tessaId, "${cid}_L6", elapsedMinutes = 10)
        assertTrue("Tessa should have moved to intermediate node L1", multiHop.moved)
        assertFalse("Tessa should not have arrived at L6 yet", multiHop.arrived)
        assertTrue("Tessa should still be in transit", multiHop.inTransit)
        assertEquals("${cid}_L1", dao.getNpcs(cid).first { it.id == tessaId }.lastSeenLocationId)
        assertEquals(5, multiHop.remainingMinutes)

        // Advance time +5m -> Tessa arrives at Red Rock Smithy (L6)
        repo.advanceTime(cid, "explore", minutesOverride = 5)
        assertEquals("${cid}_L6", dao.getNpcs(cid).first { it.id == tessaId }.lastSeenLocationId)

        // 5. Locked/unconnected node blocks NPC travel completely (no teleport)
        val lockedRoomId = "${cid}_LOCKED_VAULT"
        dao.saveLocation(LocationEntity(lockedRoomId, cid, "LV1", "Sealed Vault", parentId = "${cid}_L0"))
        dao.saveEdge(LocationEdgeEntity("${cid}_L1_vault", cid, "${cid}_L1", lockedRoomId, travelMinutes = 5, locked = true))
        val blocked = TieredMapEngine.requestNpcTravel(repo, cid, tessaId, lockedRoomId, elapsedMinutes = 120)
        assertFalse(blocked.moved)
        assertFalse(blocked.arrived)
        assertFalse(blocked.inTransit)
        assertEquals("${cid}_L6", dao.getNpcs(cid).first { it.id == tessaId }.lastSeenLocationId)
    }

    @Test
    fun testScribeCannotTeleportAbsentNpcIntoCurrentRoom() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_scribe_no_teleport"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        // Move player to Red Rock Inn (L2); Mayor Vance is locked in Red Rock Square (L1)
        val moveRes = TieredMapEngine.travelToLocation(repo, cid, "${cid}_L2", CampaignSkin.defaultFantasy(), Random(1))
        assertTrue(moveRes.moved)
        assertEquals("${cid}_L2", dao.getState(cid)!!.currentLocationId)

        // Scribe hallucinates Mayor Vance in SCENE.present at Red Rock Inn, and player mentions Mayor Vance
        val scribeJson = """
            {
              "scene": {
                "location": "Red Rock Inn",
                "present": ["Mayor Vance", "Barkeep Tessa"]
              }
            }
        """.trimIndent()
        val outcome = repo.validateAndApplyScribeJson(
            campaignId = cid,
            rawScribeJson = scribeJson,
            playerAction = "Ask Barkeep Tessa if she saw Mayor Vance",
            dmReply = "Barkeep Tessa shakes her head and says Mayor Vance stayed in the square."
        )

        val vance = dao.getNpcs(cid).first { it.id == "${cid}_N1" }
        val tessa = dao.getNpcs(cid).first { it.id == "${cid}_N3" }
        assertEquals("Mayor Vance must remain locked in Red Rock Square (L1)", "${cid}_L1", vance.lastSeenLocationId)
        assertTrue("Teleport block should be logged as rejected", outcome.rejectedReasons.any { it.contains("Blocked NPC teleport") })
        assertEquals("Barkeep Tessa is actually in L2 and should be MET", "MET", tessa.metState)
        assertEquals("${cid}_L2", tessa.lastSeenLocationId)
    }

    @Test
    fun testCluesQuestItemsAndNpcsLockedToExactDirectRooms() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_exact_room_containment"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val clueDirector = ClueDirector(pityThreshold = 4)

        // 1. Clue bound to "Red Rock Inn" / L2 must NOT leak into "Red Rock Square" (L1) or parent "Red Rock" (L0)
        assertFalse(clueDirector.matchesLocationOrPresentExact("${cid}_L2", "${cid}_L1", "Red Rock Square", emptyList(), emptyList()))
        assertFalse(clueDirector.matchesLocationOrPresentExact("Red Rock", "${cid}_L2", "Red Rock Inn", emptyList(), emptyList()))
        assertFalse(clueDirector.matchesLocationOrPresentExact("Red Rock Inn", "${cid}_L0", "Red Rock", emptyList(), emptyList()))
        assertTrue(clueDirector.matchesLocationOrPresentExact("${cid}_L2", "${cid}_L2", "Red Rock Inn", emptyList(), emptyList()))

        // 2. If Brother Malakor travels away from his homeLocationId (L2 -> L1), ACQUIRE beat at L2 must NOT match him!
        val q1Id = "${cid}_Q1"
        val steps = dao.getStepsForQuest(q1Id).sortedBy { it.idx }
        dao.saveQuestStep(steps[0].copy(status = "DONE"))
        dao.saveQuestStep(steps[1].copy(status = "DONE"))
        dao.saveQuestStep(steps[2].copy(status = "ACTIVE"))
        // Move player to L2 (Inn) and move Malakor out of L2 to L1 (Square)
        TieredMapEngine.travelToLocation(repo, cid, "${cid}_L2", CampaignSkin.defaultFantasy(), Random(1))
        val malakorMoved = TieredMapEngine.requestNpcTravel(repo, cid, "${cid}_N2", "${cid}_L1", elapsedMinutes = 10)
        assertTrue(malakorMoved.arrived)

        val beatOut = NestedArcEngine.evaluateBeatProgression(
            repo = repo,
            campaignId = cid,
            actionSkill = "Persuasion",
            actionSuccess = true,
            sheetIn = sheet
        )
        assertFalse("Cannot acquire Cultist Robes at L2 when Malakor physically traveled to L1", beatOut.beatCompleted)
        assertFalse(beatOut.updatedSheet?.inventory?.any { it.name == "Cultist Robes" } == true)

        // 3. Dungeon crawl rooms have parentId == L3 (Site inside World) and boss NPC is pinned directly to targetRoomId
        dao.saveQuestStep(steps[2].copy(status = "DONE"))
        dao.saveQuestStep(steps[3].copy(status = "ACTIVE"))
        NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = "${cid}_L3")
        val stateAfterCrawl = dao.getState(cid)!!
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(org.json.JSONObject(stateAfterCrawl.flags))!!
        val crawlRooms = activeCrawl.roomIds.mapNotNull { id -> dao.getLocations(cid).firstOrNull { it.id == id } }
        assertTrue("Every crawl room must have parentId = siteLocationId", crawlRooms.all { it.parentId == "${cid}_L3" })

        val boss = dao.getNpcs(cid).firstOrNull { it.name == "High Confessor Vane" }
        assertNotNull("Crawl boss NPC should be pinned to targetRoomId", boss)
        assertEquals(activeCrawl.targetRoomId, boss!!.lastSeenLocationId)
        assertNotEquals("Boss must not be in entrance room R1", activeCrawl.roomIds.first(), boss.lastSeenLocationId)
    }

    @Test
    fun testSceneCardMasksSecretsEnforcesTransfersAndFixesSecondPerson() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_scene_card_guardrails"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        // Move to Red Rock Inn (L2) where Brother Malakor (Hidden Cultist) and Barkeep Tessa are present
        TieredMapEngine.travelToLocation(repo, cid, "${cid}_L2", CampaignSkin.defaultFantasy(), Random(1))

        var capturedSys = ""
        var capturedTurn = ""
        val turnRes = TurnEngine(repo).executeTurn(
            campaignId = cid,
            playerInput = "I sit at the bar and order a mug of ale",
            skin = CampaignSkin.defaultFantasy(),
            sheet = sheet
        ) { sys, turn ->
            capturedSys = sys
            capturedTurn = turn
            "Tessa sets a mug in front of the player and wipes the player's table."
        }
        assertTrue("debugPrompt should contain exact system and turn prompts", turnRes.debugPrompt.contains("SCENE CARD") && turnRes.debugPrompt.contains("PLAYER ACTION:"))

        // 1. System prompt is compact (~3 lines), enforces 2nd person, closed-world card, and transfers guardrail (no campaign leaks!)
        assertTrue(capturedSys.contains("Second-person RPG narrator"))
        assertTrue(capturedSys.contains("Ground every detail") && capturedSys.contains("SCENE CARD"))
        assertTrue(capturedSys.contains("TRANSFERS"))
        assertTrue("System prompt must stay short (< 400 chars)", capturedSys.length < 400)
        assertFalse("System prompt must not reference Tessa or cellar hatch", capturedSys.contains("Tessa") || capturedSys.contains("cellar hatch"))
        assertFalse("System prompt must not include riverboat/quarterdeck example", capturedSys.contains("quarterdeck"))

        // 2. Turn prompt masks Malakor's hidden cultist role & Cultist Robes, omits Exits/POIs/ARC/empty TRANSFERS, and puts PLAYER ACTION at the end
        assertTrue(capturedTurn.contains("SCENE CARD:"))
        assertTrue("Player action must appear in the bottom section", capturedTurn.contains("\nPLAYER ACTION: I sit at the bar and order a mug of ale"))
        assertFalse("Must never emit generic 'Completed action.'", capturedTurn.contains("Completed action"))
        assertFalse("Empty TRANSFERS must be omitted", capturedTurn.contains("TRANSFERS:"))
        assertFalse("ARC reminder must not appear in narration prompt", capturedTurn.contains("ARC:"))
        assertFalse("Exits must not appear on narration scene card", capturedTurn.contains("Exits:"))
        assertFalse("POIs must not appear on ordinary non-look turns", capturedTurn.contains("Notable spots:"))
        assertFalse("DM narration must NOT leak Tessa's conversation clues before talking to her", capturedTurn.contains("ashen wax seal", ignoreCase = true))
        assertFalse("Must not leak 'Hidden Cultist' before reveal", capturedTurn.contains("Hidden Cultist", ignoreCase = true))
        assertFalse("Must not leak 'Cultist Robes' before acquisition", capturedTurn.contains("Cultist Robes", ignoreCase = true))
        assertFalse("Turn prompt should not use 'the player'", capturedTurn.contains("the player", ignoreCase = true))

        // 3. BeatTextCleaner fixes any stray "the player" / "the player's" to "you" / "your"
        assertEquals("Tessa sets a mug in front of you and wipes your table.", turnRes.narrationText)
    }

    @Test
    fun testInConversationLockStaysOnTargetNpcAndExitsCleanly() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_conv_lock"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        // Move to Red Rock Inn (L2)
        TieredMapEngine.travelToLocation(repo, cid, "${cid}_L2", CampaignSkin.defaultFantasy(), Random(1))
        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()
        var lastSys = ""
        var lastTurn = ""

        // 1. Talk to Tessa -> enters CONVERSATION mode with first-person Tessa system prompt
        val r1 = engine.executeTurn(cid, "i sit at the bar and order a drink and try to talk to tessa", skin = skin, sheet = sheet) { sys, turn ->
            lastSys = sys
            lastTurn = turn
            "Quiet night. Check the back booth if you want a look around."
        }
        assertEquals(ChatInteractionMode.CONVERSATION, r1.interactionMode)
        assertEquals("Barkeep Tessa", r1.activeConversationNpcName)
        assertEquals("Barkeep Tessa", r1.speakerName)
        assertTrue("System prompt must be first-person NPC persona", lastSys.startsWith("You are Barkeep Tessa"))
        assertFalse("Internal fact IDs must be stripped from conversation prompt", lastSys.contains("[F_MOTIVE_") || lastSys.contains("[POI_"))
        assertFalse("REVEALED must be omitted when empty", lastTurn.contains("REVEALED"))
        assertTrue("Turn prompt must include RELATIONSHIP", lastTurn.contains("RELATIONSHIP:"))
        assertFalse("Turn prompt must NOT include DM SCENE CARD", lastTurn.contains("SCENE CARD"))

        // 2. Follow-up without naming her stays locked on Tessa
        val r2 = engine.executeTurn(cid, "i wait for her to answer", skin = skin, sheet = sheet) { sys, turn ->
            lastSys = sys
            lastTurn = turn
            "Three townsfolk vanished near my cellar hatch this week."
        }
        assertEquals("Barkeep Tessa", r2.activeConversationNpcName)
        assertTrue(lastSys.startsWith("You are Barkeep Tessa"))

        // 3. Walk over to Brother Malakor -> explicitly switches conversation to Brother Malakor
        val r3 = engine.executeTurn(cid, "i go back towards brother malakor and sit down at the table next to him", skin = skin, sheet = sheet) { sys, turn ->
            lastSys = sys
            lastTurn = turn
            "Can I help you?"
        }
        assertEquals("Brother Malakor", r3.activeConversationNpcName)
        assertTrue(lastSys.startsWith("You are Brother Malakor"))

        // 4. Ask Malakor about Tessa -> MUST stay locked on Brother Malakor (never flip back to Tessa!)
        val r4 = engine.executeTurn(cid, "i ask him whats in the cellar and why tessa is being so weird with me?", skin = skin, sheet = sheet) { sys, turn ->
            lastSys = sys
            lastTurn = turn
            "Tessa worries too much. I know nothing about her cellar."
        }
        assertEquals("Brother Malakor", r4.activeConversationNpcName)
        assertEquals("Brother Malakor", r4.speakerName)
        assertTrue(lastSys.startsWith("You are Brother Malakor"))

        // 5. Leave button clears the conversation and saves a 1-sentence summary for next DM beat
        val summary = repo.clearActiveConversation(cid) { _, _ -> "You questioned Brother Malakor about the cellar and he denied knowing anything." }
        assertTrue(summary.contains("Brother Malakor"))
        assertNull(repo.getActiveConversationNpcName(cid))

        // Next DM narration beat receives the conversation summary
        engine.executeTurn(cid, "I glance around the tavern", skin = skin, sheet = sheet) { _, turn ->
            lastTurn = turn
            "The tavern hums quietly around you."
        }
        assertTrue("Next DM beat must receive the conversation summary", lastTurn.contains("Brother Malakor"))
    }

    @Test
    fun testConversationModeThreeStartsAndFourEnds() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_conv_all_paths"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)
        TieredMapEngine.travelToLocation(repo, cid, "${cid}_L2", CampaignSkin.defaultFantasy(), Random(1))

        val dao = repo.storyDao
        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()

        // Way 3 (DM-side [[TALK:N1]] for ABSENT Mayor Vance) must be stripped and IGNORED
        val ignoredTalk = engine.executeTurn(cid, "I check the rafters", skin = skin, sheet = sheet) { _, _ ->
            "Dust drifts from the beams. [[TALK:N1]]"
        }
        assertFalse(ignoredTalk.narrationText.contains("[[TALK"))
        assertNull("Absent NPC [[TALK:N1]] must be ignored", ignoredTalk.activeConversationNpcName)

        // Way 3 (DM-side [[TALK:N3]] for PRESENT Barkeep Tessa) strips tag and enters conversation!
        var callCount = 0
        val dmTalk = engine.executeTurn(cid, "I look toward the counter", skin = skin, sheet = sheet) { _, _ ->
            callCount++
            if (callCount == 1) "Tessa waves you over. [[TALK:N3]]"
            else "Pull up a stool—I heard you're looking into the disappearances."
        }
        assertFalse(dmTalk.narrationText.contains("[[TALK"))
        assertEquals(ChatInteractionMode.CONVERSATION, dmTalk.interactionMode)
        assertEquals("Barkeep Tessa", dmTalk.activeConversationNpcName)
        assertNotNull(dmTalk.npcInitiatedOpeningLine)

        // End Way 3: NPC replies with [[END]] -> strips tag, shows end notice, switches back to NARRATION
        val npcEnd = engine.executeTurn(cid, "Anything else?", skin = skin, sheet = sheet) { _, _ ->
            "That's all I know, I have mugs to wash. [[END]]"
        }
        assertFalse(npcEnd.narrationText.contains("[[END]]"))
        assertEquals(ChatInteractionMode.NARRATION, npcEnd.interactionMode)
        assertEquals("Barkeep Tessa ends the conversation.", npcEnd.conversationEndNotice)
        assertNull(npcEnd.activeConversationNpcName)

        // Way 2 (App-side initiates rule: "on_player_action:linger" for Brother Malakor)
        val st = dao.getState(cid)!!
        val fl = org.json.JSONObject(st.flags)
        NestedFlagsCodec.setNpcInitiatesRule(fl, "${cid}_N2", "on_player_action:linger")
        dao.saveState(st.copy(flags = fl.toString()))

        var lingerCalls = 0
        val appInit = engine.executeTurn(cid, "I linger quietly at the bar", skin = skin, sheet = sheet) { _, _ ->
            lingerCalls++
            if (lingerCalls == 1) "The tavern stays quiet as you wait."
            else "You're asking a lot of questions for a stranger."
        }
        assertEquals(ChatInteractionMode.CONVERSATION, appInit.interactionMode)
        assertEquals("Brother Malakor", appInit.activeConversationNpcName)
        assertNotNull(appInit.npcInitiatedApproach)
        assertNotNull(appInit.npcInitiatedOpeningLine)

        // End Way 4 (Safety net: 3 consecutive NPC replies revealing nothing new auto-ends conversation!)
        val s1 = engine.executeTurn(cid, "Nice weather?", skin = skin, sheet = sheet) { _, _ -> "Hmph." }
        assertEquals(ChatInteractionMode.CONVERSATION, s1.interactionMode)
        val s2 = engine.executeTurn(cid, "Like the ale?", skin = skin, sheet = sheet) { _, _ -> "It's fine." }
        assertEquals(ChatInteractionMode.CONVERSATION, s2.interactionMode)
        val s3 = engine.executeTurn(cid, "Busy night?", skin = skin, sheet = sheet) { _, _ -> "No comment." }
        assertEquals(ChatInteractionMode.NARRATION, s3.interactionMode)
        assertTrue(
            "Auto-ended conversation must emit an end notice naming the NPC",
            !s3.conversationEndNotice.isNullOrBlank() && s3.conversationEndNotice!!.contains("Brother Malakor")
        )
        assertNull(s3.activeConversationNpcName)

        // End Way 2 (Player goodbye text)
        NpcConversationEngine.enterConversation(repo, cid, "${cid}_N3", sheet = sheet)
        val bye = engine.executeTurn(cid, "Goodbye Tessa, I walk away", skin = skin, sheet = sheet) { _, _ -> "" }
        assertEquals(ChatInteractionMode.NARRATION, bye.interactionMode)
        assertNull(bye.activeConversationNpcName)
    }

    @Test
    fun testTypoMovementAndAlreadyMetNpcCannotSpamInterrupt() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_anti_nag_and_typo"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()

        // 1. Mayor Vance is already MET at Red Rock Square (L1): DM [[TALK:N1]] must be stripped & NOT re-open conversation!
        val noInterrupt = engine.executeTurn(cid, "I check out the steps", skin = skin, sheet = sheet) { _, _ ->
            "The stone steps are weathered and quiet. [[TALK:N1]]"
        }
        assertFalse(noInterrupt.narrationText.contains("[[TALK"))
        assertEquals(ChatInteractionMode.NARRATION, noInterrupt.interactionMode)
        assertNull("Already-met Mayor Vance must not spam-interrupt via [[TALK:N1]]", noInterrupt.activeConversationNpcName)

        // 2. Typo "head to the red rock rinn" MUST move player into Red Rock Inn (L2)
        val moveTypo = engine.executeTurn(cid, "head to the red rock rinn", skin = skin, sheet = sheet) { _, _ ->
            "You step into Red Rock Inn."
        }
        assertEquals("${cid}_L2", repo.storyDao.getState(cid)!!.currentLocationId)
        assertEquals(ChatInteractionMode.NARRATION, moveTypo.interactionMode)

        // 3. Move back to Square (L1), then "go inside" MUST move player into Red Rock Inn (L2)
        TieredMapEngine.travelToLocation(repo, cid, "${cid}_L1", skin, Random(1))
        engine.executeTurn(cid, "go inside", skin = skin, sheet = sheet) { _, _ ->
            "You push open the door of Red Rock Inn."
        }
        assertEquals("${cid}_L2", repo.storyDao.getState(cid)!!.currentLocationId)
    }

    @Test
    fun testProgressiveQuestStepsStrangerMaskingAndNoPocketClues() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_progressive_and_strangers"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        // 1. Journal shows ONLY Step 1 initially (never spoils future steps like Cultist Robes or Ledger!)
        val initialQuests = repo.getJournalQuests(cid)
        val q1 = initialQuests.first { it.title == "Investigate the Disappearances" }
        assertEquals("Only the single active step should be visible initially", 1, q1.steps.size)
        assertTrue(q1.steps.first().text.contains("Talk to townsfolk"))
        assertFalse(q1.steps.any { it.text.contains("Cultist Robes", ignoreCase = true) })

        // 2. Move to Red Rock Inn and buy a drink -> MUST NOT pity-unlock a clue into your pocket!
        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()
        engine.executeTurn(cid, "head to the red rock inn", skin = skin, sheet = sheet) { _, _ ->
            "You enter the tavern."
        }
        var drinkTurnPrompt = ""
        val drinkRes = engine.executeTurn(cid, "take a seat at the bar and buy a drink", skin = skin, sheet = sheet) { _, turn ->
            drinkTurnPrompt = turn
            "The woman behind the bar pours you an ale."
        }
        assertNull("Ordering a drink must NOT materialize a clue", drinkRes.revealedClue)
        assertFalse("Prompt must not have REVEAL NOW on a drink order", drinkTurnPrompt.contains("REVEAL NOW:"))

        // 3. Talking to "the bar tender" (with a space!) matches unmet Barkeep Tessa and enters conversation!
        val talkWoman = engine.executeTurn(cid, "i talk to the bar tender 'what are you pointing at?'", skin = skin, sheet = sheet) { _, _ ->
            "Name's Tessa. What brings you to Red Rock?"
        }
        assertEquals(ChatInteractionMode.CONVERSATION, talkWoman.interactionMode)
        assertEquals("Barkeep Tessa", talkWoman.activeConversationNpcName)
    }

    @Test
    fun testStep3bContextFilteringLocationEventsAndHiddenRecordsExcluded() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_step3b_filter"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val innId = "${cid}_L2"
        val squareId = "${cid}_L1"
        val activeQId = "${cid}_Q1"
        val inactiveQId = "${cid}_Q2" // OFFERED (not ACTIVE)

        // Seed location events: one at Inn, one at Square
        dao.saveLocationEvent(LocationEventEntity("ev_inn", cid, innId, turnNumber = 1, text = "Tavern sign cracked in the wind.", source = "APP"))
        dao.saveLocationEvent(LocationEventEntity("ev_sq", cid, squareId, turnNumber = 1, text = "Square bell rang twice.", source = "APP"))

        // Seed clue/item records at Red Rock Inn:
        // 1. Active plain-sight item -> MUST appear
        dao.saveClue(ClueEntity("${cid}_PS1", cid, "PS1", activeQId, "Brass Key", "Hanging on a hook behind the counter", locationId = innId, recordType = "ITEM", status = "HIDDEN", plainSight = true, active = true))
        // 2. Active already-FOUND clue -> MUST appear
        dao.saveClue(ClueEntity("${cid}_FD1", cid, "FD1", activeQId, "Torn Receipt", "Dated three nights ago", locationId = innId, recordType = "CLUE", status = "FOUND", plainSight = false, active = true))
        // 3. Hidden record (not plain sight) -> MUST NOT appear
        dao.saveClue(ClueEntity("${cid}_HD1", cid, "HD1", activeQId, "Secret Trapdoor", "Under the hearth rug", locationId = innId, recordType = "CLUE", status = "HIDDEN", plainSight = false, active = true))
        // 4. SPENT item -> MUST NOT appear
        dao.saveClue(ClueEntity("${cid}_SP1", cid, "SP1", activeQId, "Used Candle", "Already burned down", locationId = innId, recordType = "ITEM", status = "SPENT", plainSight = false, active = true))
        // 5. Inactive quest plain-sight record -> MUST NOT appear
        dao.saveClue(ClueEntity("${cid}_IQ1", cid, "IQ1", inactiveQId, "Farmhouse Deed", "Belongs to inactive Q2", locationId = innId, recordType = "ITEM", status = "HIDDEN", plainSight = true, active = true))

        TieredMapEngine.travelToLocation(repo, cid, innId, CampaignSkin.defaultFantasy(), Random(1))

        var capturedSys = ""
        var capturedTurn = ""
        TurnEngine(repo).executeTurn(cid, "I take a seat and look at the room", skin = CampaignSkin.defaultFantasy(), sheet = sheet) { sys, turn ->
            capturedSys = sys
            capturedTurn = turn
            "You sit down in the tavern."
        }

        assertTrue(capturedSys.contains("Ground every detail") && capturedSys.contains("SCENE CARD"))
        assertTrue("Current location event must appear", capturedTurn.contains("Tavern sign cracked in the wind."))
        assertFalse("Other location event must NOT appear", capturedTurn.contains("Square bell rang twice."))
        assertTrue("Active plain-sight item must appear", capturedTurn.contains("[ITEM] Brass Key"))
        assertTrue("Active FOUND clue must appear", capturedTurn.contains("[CLUE] Torn Receipt"))
        assertFalse("Hidden record must NOT appear", capturedTurn.contains("Secret Trapdoor"))
        assertFalse("SPENT record must NOT appear", capturedTurn.contains("Used Candle"))
        assertFalse("Inactive quest record must NOT appear", capturedTurn.contains("Farmhouse Deed"))
    }

    @Test
    fun testEmptyVisibleCluesSectionOmittedAndPoiSearchProducesConcreteNothingHere() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_empty_and_poi_search"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()

        // 1. Ordinary movement to Red Rock Inn with zero visible clues -> omit VISIBLE CLUES section & NO "nothing hidden here"
        var moveTurnPrompt = ""
        engine.executeTurn(cid, "head to the red rock inn", skin = skin, sheet = sheet) { _, turn ->
            moveTurnPrompt = turn
            "You enter the tavern."
        }
        assertFalse("Empty VISIBLE CLUES section must be omitted", moveTurnPrompt.contains("VISIBLE CLUES & ITEMS HERE"))
        assertFalse("Movement must not inject nothing-hidden search text", moveTurnPrompt.contains("Search result: nothing hidden here"))
        assertFalse("Footer must not nudge 'find nothing' on non-search turns", moveTurnPrompt.contains("say you find nothing"))

        // 2. Searching a POI ("Town Hall Steps") at Red Rock Square where no hidden clue exists
        TieredMapEngine.travelToLocation(repo, cid, "${cid}_L1", skin, Random(1))
        val invMod = RollEngine.modifierFor(sheet, "Investigation")
        val invPassSeed = (1..200).first { s -> RollEngine.roll(invMod, Difficulty.MEDIUM, RollMode.NORMAL, Random(s)).success }
        var searchPrompt = ""
        val searchRes = engine.executeTurn(cid, "search for hidden gold around the steps", skin = skin, sheet = sheet, rollRandom = Random(invPassSeed)) { _, turn ->
            searchPrompt = turn
            "You check the steps and find nothing."
        }
        assertTrue("Expected Investigation roll success", searchRes.rollCardStats.contains("SUCCESS"))
        assertTrue("APP OUTCOME must resolve POI 'Town Hall Steps', got:\n$searchPrompt", searchPrompt.contains("Town Hall Steps"))
        assertTrue("APP OUTCOME must explicitly state nothing hidden here", searchPrompt.contains("nothing hidden here", ignoreCase = true))
        assertFalse("Must not leave raw CRIT_SUCCESS/SUCCESS wording that invites NPC interruptions", searchPrompt.contains("CRIT_SUCCESS"))
    }

    @Test
    fun testPureApproachGreetingIgnoresEndAndNoDuplicateRecentSummary() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_prompt_trim_verify"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()

        // 1. Pure approach "i talk to mayor vance" -> passes greeting trigger (not raw action), ignores [[END]] on first reply!
        var convSys = ""
        var convTurn = ""
        val firstRes = engine.executeTurn(cid, "i talk to mayor vance", skin = skin, sheet = sheet) { sys, turn ->
            convSys = sys
            convTurn = turn
            "Good day, traveler. I need help with the missing townsfolk. [[END]]"
        }
        assertEquals("[[END]] must be ignored on the NPC's first greeting reply", ChatInteractionMode.CONVERSATION, firstRes.interactionMode)
        assertEquals("Mayor Vance", firstRes.activeConversationNpcName)
        assertFalse("Pure approach text must not be sent as spoken speech", convTurn.contains("i talk to mayor vance"))
        assertTrue("Must prompt NPC to greet first", convTurn.contains("Greet them briefly"))
        assertFalse("Mayor Vance's want must be in his own perspective, not 'You are a newcomer'", convSys.contains("You are a newcomer"))

        // 2. Exit conversation -> if summary is already in recentExchangeSummary, it must NOT be duplicated!
        val summary = repo.clearActiveConversation(cid) { _, _ -> "Mayor Vance asked for help finding the missing townsfolk." }
        var nextNarrationTurn = ""
        engine.executeTurn(
            campaignId = cid,
            playerInput = "I head to the red rock inn",
            skin = skin,
            sheet = sheet,
            recentExchangeSummary = "DM: $summary"
        ) { _, turn ->
            nextNarrationTurn = turn
            "You walk into Red Rock Inn."
        }
        val occurrences = Regex(Regex.escape(summary)).findAll(nextNarrationTurn).count()
        assertEquals("Conversation summary must appear at most once in RECENT", 1, occurrences)
    }

    @Test
    fun testStep3cTriggerDiscoveryExactDcNoPityAndLocationEvent() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_step3c_triggers"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val innId = "${cid}_L2"
        TieredMapEngine.travelToLocation(repo, cid, innId, CampaignSkin.defaultFantasy(), Random(1))

        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()

        // Find a Random seed that rolls low (fails DC 12) and one that rolls high (passes DC 12)
        val mod = RollEngine.modifierFor(sheet, "Investigation")
        val failSeed = (1..200).first { s -> !RollEngine.roll(mod, Difficulty.MEDIUM, RollMode.NORMAL, Random(s), dcOverride = 12).success }
        val passSeed = (1..200).first { s -> RollEngine.roll(mod, Difficulty.MEDIUM, RollMode.NORMAL, Random(s), dcOverride = 12).success }

        // 1. Five consecutive FAILED searches against C1 (triggerDc = 12) -> NO pity trigger! Remains HIDDEN!
        var lastFailPrompt = ""
        var lastFailRes: com.dmgallery.campfire.dnd.TurnResult? = null
        repeat(5) {
            lastFailRes = engine.executeTurn(cid, "inspect the back booth", skin = skin, sheet = sheet, rollRandom = Random(failSeed)) { _, turn ->
                lastFailPrompt = turn
                "You check the booth but spot nothing unusual."
            }
        }
        val c1AfterFails = dao.getClues(cid).first { it.id == "${cid}_C1" }
        assertEquals("Trigger-equipped clue must NEVER pity-unlock on failed rolls", "HIDDEN", c1AfterFails.status)
        assertTrue("Roll must use clue's exact triggerDc (12)", lastFailRes!!.rollCardStats.contains("DC 12"))
        assertFalse("Hidden clue must not leak on failure", lastFailPrompt.contains("Ashen Wax Scrap"))
        assertTrue(
            "Failure outcome must record the failed check without revealing the clue",
            lastFailPrompt.contains("Failed", ignoreCase = true) || lastFailPrompt.contains("fell short", ignoreCase = true)
        )

        // 2. Successful Investigation roll -> marks C1 FOUND, writes APP location_event, passes REVEAL NOW in same turn!
        var passPrompt = ""
        val passRes = engine.executeTurn(cid, "inspect the back booth", skin = skin, sheet = sheet, rollRandom = Random(passSeed)) { _, turn ->
            passPrompt = turn
            "Tucked beneath the table, you pry loose a torn parchment scrap stamped with an ashen-gray sigil."
        }
        val c1AfterPass = dao.getClues(cid).first { it.id == "${cid}_C1" }
        assertEquals("FOUND", c1AfterPass.status)
        assertTrue(c1AfterPass.found)
        assertNotNull(passRes.revealedClue)
        assertTrue("Same-turn prompt must include REVEAL NOW with found clue", passPrompt.contains("REVEAL NOW:") && passPrompt.contains("Ashen Wax Scrap"))
        assertFalse("Quest beat status messages must NOT leak into narration prompt", passPrompt.contains("Next objective") || passPrompt.contains("Objective completed"))

        val innEvents = dao.getLocationEvents(cid, innId)
        assertTrue("App must write a location_event when clue is found", innEvents.any { it.source == "APP" && it.text.contains("Ashen Wax Scrap") })
    }

    @Test
    fun testOpenWorldNpcSchedulesTravelAlongEdgesAndRespectPins() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_open_world_schedules"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val malakorId = "${cid}_N2"
        val innId = "${cid}_L2"
        val squareId = "${cid}_L1"
        val hideoutId = "${cid}_L3"

        // Starts at Day 1, 08:00 (480m) at Red Rock Inn
        assertEquals(innId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)

        // Advance +360m to 14:00 (840m) -> Malakor's afternoon schedule triggers walk to Red Rock Square (10m edge), no instant teleport
        repo.advanceTime(cid, "explore", minutesOverride = 360)
        assertEquals("Malakor should start walking, not teleport", innId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)

        // Advance +10m -> arrives at Red Rock Square
        repo.advanceTime(cid, "explore", minutesOverride = 10)
        assertEquals(squareId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)

        // Advance +410m to 21:00 (1260m) -> Malakor's night schedule triggers 45m walk to Whispering Veil Hideout
        repo.advanceTime(cid, "explore", minutesOverride = 410)
        assertEquals(squareId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)

        // Advance +45m -> arrives at Whispering Veil Hideout
        repo.advanceTime(cid, "explore", minutesOverride = 45)
        assertEquals(hideoutId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)

        // Pin Malakor at Hideout -> advancing to morning (08:00 next day, +615m) keeps him pinned at Hideout!
        TieredMapEngine.pinNpcToCurrentLocation(repo, cid, malakorId, "Overseeing ritual")
        repo.advanceTime(cid, "long_rest", minutesOverride = 615)
        assertEquals("Pinned NPC must stay put", hideoutId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)

        // Unpin -> next time advance starts him walking back toward Red Rock Inn (45m + 10m = 55m via Square)
        TieredMapEngine.unpinNpc(repo, cid, malakorId)
        repo.advanceTime(cid, "explore", minutesOverride = 5)
        repo.advanceTime(cid, "explore", minutesOverride = 55)
        assertEquals(innId, dao.getNpcs(cid).first { it.id == malakorId }.lastSeenLocationId)
    }

    @Test
    fun testStep3eScribeLocationEventsValidatedAndNeverTouchesCluesOrNpcs() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_step3e_scribe_events"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val innId = "${cid}_L2"
        val squareId = "${cid}_L1"
        val c1Before = dao.getClues(cid).first { it.id == "${cid}_C1" }
        assertEquals("HIDDEN", c1Before.status)

        // Scribe attempts: 1 valid narrative event at L2, 1 unknown location, 1 forbidden clue-found event, plus forbidden clues & move_npc blocks
        val scribeJson = """
            {
              "location_events": [
                {"location_id": "$innId", "text": "A lantern shattered and scorched the floorboards."},
                {"location_id": "UNKNOWN_LOC_999", "text": "A ghost appeared in a nonexistent tower."},
                {"location_id": "$innId", "text": "Clue found: Ashen Wax Scrap"}
              ],
              "clues": [{"id": "${cid}_C1", "status": "FOUND"}],
              "move_npc": [{"npc": "Mayor Vance", "to": "$innId"}]
            }
        """.trimIndent()

        val (saved, rejected) = repo.applyScribeLocationEvents(cid, scribeJson, turnNumber = 4)

        // 1. Only the single valid narrative event at existing location L2 was saved
        assertEquals(1, saved.size)
        assertEquals(innId, saved[0].locationId)
        assertEquals("SCRIBE", saved[0].source)
        assertEquals("A lantern shattered and scorched the floorboards.", saved[0].text)

        // 2. Unknown location, clue-found event, clue status update, and NPC move were ALL rejected
        assertTrue(rejected.any { it.contains("unknown location") })
        assertTrue(rejected.any { it.contains("clue-found") })
        assertTrue(rejected.any { it.contains("clue status") })
        assertTrue(rejected.any { it.contains("NPC movement") })

        // 3. Clue C1 stayed HIDDEN and Mayor Vance stayed at Red Rock Square (L1)
        assertEquals("HIDDEN", dao.getClues(cid).first { it.id == "${cid}_C1" }.status)
        assertEquals(squareId, dao.getNpcs(cid).first { it.id == "${cid}_N1" }.lastSeenLocationId)

        // 4. Next TurnEngine turn at Red Rock Inn automatically receives the Scribe location_event!
        TieredMapEngine.travelToLocation(repo, cid, innId, CampaignSkin.defaultFantasy(), Random(1))
        var nextTurnPrompt = ""
        TurnEngine(repo).executeTurn(cid, "I glance at the floor", skin = CampaignSkin.defaultFantasy(), sheet = sheet) { _, turn ->
            nextTurnPrompt = turn
            "You notice the scorched floorboards near the bar."
        }
        assertTrue("TurnEngine must pass Scribe location_event into LOCATION EVENTS", nextTurnPrompt.contains("A lantern shattered and scorched the floorboards."))
    }

    @Test
    fun testP0_HiddenCluesNeverLeakIntoNpcKnowsAndGatedFactsRequireAllConditions() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_p0_npc_gating"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val innId = "${cid}_L2"
        val tessa = dao.getNpcs(cid).first { it.rosterId == "N3" } // Barkeep Tessa at L2
        val hiddenClue = dao.getClues(cid).first { it.id == "${cid}_C1" } // Ashen Wax Seal (HIDDEN at L2)
        assertEquals("HIDDEN", hiddenClue.status)

        // 1. Before discovery, hidden clue MUST NOT appear in Tessa's Knows list
        val cardBefore = NpcConversationEngine.buildNpcCard(repo, cid, tessa, innId, emptyList(), sheet)
        assertFalse(
            "Unfound HIDDEN clue must NEVER leak into NPC Knows list",
            cardBefore.knows.any { it.text.contains("Ashen Wax", ignoreCase = true) }
        )

        // 2. Attach a gated fact requiring minAttitude=2, requiredClueIds=[C1], topicKeywords=["bribe", "seal"]
        val st = dao.getState(cid)!!
        val flagsObj = org.json.JSONObject(st.flags)
        NestedFlagsCodec.setNpcGatedFacts(
            flagsObj,
            tessa.id,
            listOf(
                NpcFact(
                    id = "F_GATE_BRIBE",
                    text = "I saw a stranger slip silver coins to the hooded man behind the booth.",
                    revealCondition = FactRevealCondition(
                        minAttitude = 2,
                        requiredClueIds = listOf(hiddenClue.id),
                        topicKeywords = listOf("bribe", "seal")
                    )
                )
            )
        )
        dao.saveState(st.copy(flags = flagsObj.toString()))

        // 2a. Attitude too low (0) & clue unfound & wrong topic -> locked
        val cardLocked1 = NpcConversationEngine.buildNpcCard(
            repo, cid, tessa.copy(attitude = 0), innId, emptyList(), sheet, playerMessage = "Nice weather today."
        )
        assertFalse(cardLocked1.knows.any { it.id == "F_GATE_BRIBE" })

        // 2b. Attitude met (2) & topic matched ("seal"), but clue still HIDDEN -> still locked
        val cardLocked2 = NpcConversationEngine.buildNpcCard(
            repo, cid, tessa.copy(attitude = 2), innId, emptyList(), sheet, playerMessage = "What do you know about this seal?"
        )
        assertFalse(cardLocked2.knows.any { it.id == "F_GATE_BRIBE" })

        // 2c. Mark clue FOUND -> now clue is visible, but wrong topic still keeps gated fact locked
        dao.saveClue(hiddenClue.copy(status = "FOUND"))
        val cardLocked3 = NpcConversationEngine.buildNpcCard(
            repo, cid, tessa.copy(attitude = 2), innId, emptyList(), sheet, playerMessage = "Got any ale?"
        )
        assertTrue("FOUND clue may now appear in NPC Knows", cardLocked3.knows.any { it.text.contains("Ashen Wax", ignoreCase = true) })
        assertFalse("Wrong topic must still keep gated fact locked", cardLocked3.knows.any { it.id == "F_GATE_BRIBE" })

        // 2d. Attitude >= 2 AND clue FOUND AND topic keyword matches ("seal") -> UNLOCKED!
        val cardUnlocked = NpcConversationEngine.buildNpcCard(
            repo, cid, tessa.copy(attitude = 2), innId, emptyList(), sheet, playerMessage = "Tell me about this wax seal."
        )
        assertTrue("Gated fact must unlock when all 3 conditions are met", cardUnlocked.knows.any { it.id == "F_GATE_BRIBE" })
    }

    @Test
    fun testP1_RepeatQuietTravelUsesTemplateAndZeroLlmCalls() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_p1_travel_template"
        val sheet = CharacterSheet.fromFields("Alden", mapOf("level" to "4", "class" to "Ranger"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val engine = TurnEngine(repo)
        val skin = CampaignSkin.defaultFantasy()
        val innId = "${cid}_L2"
        val squareId = "${cid}_L1"

        var llmCalls = 0
        val stubLlm: suspend (String, String) -> String = { _, _ ->
            llmCalls++
            "You step into the room and take in your surroundings."
        }

        // 1. First visit to Red Rock Inn (unvisited) -> MUST call LLM (1 call)
        val firstVisit = engine.executeTurn(cid, "go to the red rock inn", skin = skin, sheet = sheet, llmGenerate = stubLlm)
        assertEquals("First visit must call LLM", 1, llmCalls)
        assertFalse(firstVisit.debugPrompt.contains("TEMPLATE (REPEAT TRAVEL"))

        // 2. Return to Red Rock Square (already visited at start, no new events) -> 0 LLM calls!
        val returnSquare = engine.executeTurn(cid, "go back to red rock square", skin = skin, sheet = sheet, llmGenerate = stubLlm)
        assertEquals("Repeat quiet visit to Square must make 0 LLM calls", 1, llmCalls)
        assertTrue(returnSquare.narrationText.startsWith("You return to Red Rock Square."))
        assertTrue(returnSquare.debugPrompt.contains("TEMPLATE (REPEAT TRAVEL, 0 LLM CALLS)"))

        // 3. Return to Red Rock Inn (already visited, no new events) -> 0 LLM calls!
        val returnInn = engine.executeTurn(cid, "head back to red rock inn", skin = skin, sheet = sheet, llmGenerate = stubLlm)
        assertEquals("Repeat quiet visit to Inn must make 0 LLM calls", 1, llmCalls)
        assertTrue(returnInn.narrationText.startsWith("You return to Red Rock Inn."))

        // 4. Go back to Square (0 calls), then inject a NEW location_event at the Inn, then return to Inn -> MUST call LLM!
        engine.executeTurn(cid, "go back to red rock square", skin = skin, sheet = sheet, llmGenerate = stubLlm)
        assertEquals(1, llmCalls)
        dao.saveLocationEvent(
            LocationEventEntity(
                id = "ev_inn_fire",
                campaignId = cid,
                locationId = innId,
                turnNumber = 5,
                day = 1,
                minute = 600,
                text = "Smoke drifts from a charred stool near the hearth.",
                source = "SCRIBE"
            )
        )
        val returnInnWithNewEvent = engine.executeTurn(cid, "go to the red rock inn", skin = skin, sheet = sheet, llmGenerate = stubLlm)
        assertEquals("Repeat visit WITH a new location_event must call LLM", 2, llmCalls)
        assertFalse(returnInnWithNewEvent.debugPrompt.contains("TEMPLATE (REPEAT TRAVEL"))
    }
}
