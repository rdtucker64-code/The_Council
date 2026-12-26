package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

/**
 * Test-only fixture builder moved out of production [NestedArcEngine] so no hardcoded
 * crawl/boss fixtures remain in `app/src/main`.
 */
object CultTestFixture {
    suspend fun buildCultFixtureCampaign(
        repo: StoryRepository,
        campaignId: String,
        kbDao: KbEntryDao
    ) {
        val dao = repo
        repo.clearStoryData(campaignId)

        val locSettlementId = "${campaignId}_L0"
        val locTownId = "${campaignId}_L1"
        val locInnId = "${campaignId}_L2"
        val locHideoutId = "${campaignId}_L3"
        val locFarmId = "${campaignId}_L4"
        val locCrossroadsId = "${campaignId}_L5"
        val locSmithyId = "${campaignId}_L6"

        dao.saveLocation(LocationEntity(locSettlementId, campaignId, "L0", "Red Rock", region = "Frontier mining town anchored by Red Rock Square.", baseDescription = "Frontier mining town anchored by Red Rock Square.", visited = true))
        dao.saveLocation(LocationEntity(locTownId, campaignId, "L1", "Red Rock Square", parentId = locSettlementId, region = "Bustling frontier town square beside the hall.", baseDescription = "Bustling frontier town square beside the hall.", visited = true, pointsOfInterest = JSONArray(listOf("Notice Board", "Town Hall Steps")).toString()))
        dao.saveLocation(LocationEntity(locInnId, campaignId, "L2", "Red Rock Inn", parentId = locSettlementId, region = "Smoke-stained tavern where locals trade rumors.", baseDescription = "Smoke-stained tavern where locals trade rumors.", visited = false, pointsOfInterest = JSONArray(listOf("Back Booth", "Cellar Hatch")).toString()))
        dao.saveLocation(LocationEntity(locSmithyId, campaignId, "L6", "Red Rock Smithy", parentId = locSettlementId, region = "Open-front forge ringing with hammer blows.", baseDescription = "Open-front forge ringing with hammer blows.", visited = false, pointsOfInterest = JSONArray(listOf("Anvil", "Weapon Rack")).toString()))

        dao.saveLocation(LocationEntity(locHideoutId, campaignId, "L3", "Whispering Veil Hideout", region = "Old abandoned mine shaft north of Red Rock.", baseDescription = "Old abandoned mine shaft north of Red Rock.", visited = false, layoutType = CrawlTopology.LINEAR_GAUNTLET.name))
        dao.saveLocation(LocationEntity(locFarmId, campaignId, "L4", "Miller Farmhouse", region = "Abandoned timber homestead rumored to be haunted.", baseDescription = "Abandoned timber homestead rumored to be haunted.", visited = false, layoutType = CrawlTopology.EXPLORATION_ROOMS.name))
        dao.saveLocation(LocationEntity(locCrossroadsId, campaignId, "L5", "Crossroads Camp", region = "Open clearing along the north ridge road.", baseDescription = "Open clearing along the north ridge road.", visited = false, layoutType = CrawlTopology.SINGLE_SITE_ENCOUNTER.name))

        dao.saveEdge(LocationEdgeEntity("${locTownId}_${locInnId}", campaignId, locTownId, locInnId, travelMinutes = 10))
        dao.saveEdge(LocationEdgeEntity("${locInnId}_${locTownId}", campaignId, locInnId, locTownId, travelMinutes = 10))
        dao.saveEdge(LocationEdgeEntity("${locTownId}_${locSmithyId}", campaignId, locTownId, locSmithyId, travelMinutes = 5))
        dao.saveEdge(LocationEdgeEntity("${locSmithyId}_${locTownId}", campaignId, locSmithyId, locTownId, travelMinutes = 5))

        dao.saveEdge(LocationEdgeEntity("${locSettlementId}_${locHideoutId}", campaignId, locSettlementId, locHideoutId, travelMinutes = 45))
        dao.saveEdge(LocationEdgeEntity("${locSettlementId}_${locFarmId}", campaignId, locSettlementId, locFarmId, travelMinutes = 30))
        dao.saveEdge(LocationEdgeEntity("${locSettlementId}_${locCrossroadsId}", campaignId, locSettlementId, locCrossroadsId, travelMinutes = 60))
        dao.saveEdge(LocationEdgeEntity("${locTownId}_${locHideoutId}", campaignId, locTownId, locHideoutId, travelMinutes = 45))
        dao.saveEdge(LocationEdgeEntity("${locHideoutId}_${locTownId}", campaignId, locHideoutId, locTownId, travelMinutes = 45))
        dao.saveEdge(LocationEdgeEntity("${locTownId}_${locFarmId}", campaignId, locTownId, locFarmId, travelMinutes = 30))
        dao.saveEdge(LocationEdgeEntity("${locFarmId}_${locTownId}", campaignId, locFarmId, locTownId, travelMinutes = 30))
        dao.saveEdge(LocationEdgeEntity("${locTownId}_${locCrossroadsId}", campaignId, locTownId, locCrossroadsId, travelMinutes = 60))
        dao.saveEdge(LocationEdgeEntity("${locCrossroadsId}_${locTownId}", campaignId, locCrossroadsId, locTownId, travelMinutes = 60))

        dao.saveFaction(FactionEntity("${campaignId}_F1", campaignId, "F1", "Whispering Veil Cult", standing = -2, ideology = "Secrecy and blood tithes", influence = "Moderate"))
        dao.saveFaction(FactionEntity("${campaignId}_F2", campaignId, "F2", "Red Rock Watch", standing = 2, ideology = "Law and order", influence = "Strong"))

        dao.saveNpc(NpcEntity("${campaignId}_N1", campaignId, "N1", "Mayor Vance", homeLocationId = locTownId, lastSeenLocationId = locTownId, metState = "MET", attitude = 2, role = "Mayor of Red Rock", personality = "Formal, tired, and worried about his townsfolk.", motivation = "Find out who took the baker's son, a miner, and a woodcutter near Red Rock Inn this week; ask capable travelers to question witnesses at Red Rock Inn."))
        dao.saveNpc(NpcEntity("${campaignId}_N2", campaignId, "N2", "Brother Malakor", homeLocationId = locInnId, lastSeenLocationId = locInnId, metState = "UNKNOWN", attitude = 0, role = "Hidden Cultist", factionId = "${campaignId}_F1", personality = "Nervous, quiet, and watchful.", motivation = "Protect my cover and keep my Cultist Robes hidden."))
        dao.saveNpc(NpcEntity("${campaignId}_N3", campaignId, "N3", "Barkeep Tessa", homeLocationId = locInnId, lastSeenLocationId = locInnId, metState = "UNKNOWN", attitude = 1, role = "Innkeeper", personality = "Warm, sharp-eyed, and protective of her regulars.", motivation = "Keep my tavern safe; all three missing regulars drank near the Back Booth before vanishing, and the quiet hooded man in the corner always watches that booth."))
        dao.saveNpc(NpcEntity("${campaignId}_N4", campaignId, "N4", "Smith Bram", homeLocationId = locSmithyId, lastSeenLocationId = locSmithyId, metState = "UNKNOWN", attitude = 1, role = "Blacksmith", personality = "Gruff, steady, and observant.", motivation = "I forged three heavy iron locks for a hooded man who paid in old silver and hauled them north to the abandoned mine shaft; he muttered that only robed initiates get past the mine gate."))

        val q1Id = "${campaignId}_Q1"
        dao.saveQuest(QuestEntity(q1Id, campaignId, "Q1", "Investigate the Disappearances", status = "ACTIVE", giverNpcId = "${campaignId}_N1", targetLocationId = locTownId, rewardXp = 450, rewardGold = 150, deadlineDay = 10, sortIndex = 0))
        val q1S1 = "${q1Id}_S1"
        val q1S2 = "${q1Id}_S2"
        val q1S3 = "${q1Id}_S3"
        val q1S4 = "${q1Id}_S4"
        val q1S5 = "${q1Id}_S5"

        dao.saveQuestStep(QuestStepEntity(q1S1, campaignId, q1Id, "Q1.1", 0, "Talk to townsfolk about the disappearances.", status = "ACTIVE", triggerType = "CLUE_FOUND", triggerRef = "${campaignId}_C1", routes = BeatMetaSpec(ArcBeatType.INVESTIGATE, plainRoutes = listOf("Question locals at Red Rock Inn", "Inspect the Back Booth at Red Rock Inn")).toJsonString()))
        dao.saveQuestStep(QuestStepEntity(q1S2, campaignId, q1Id, "Q1.2", 1, "Follow the smith's chalk mark to find where the locks were taken.", status = "PENDING", triggerType = "CLUE_FOUND", triggerRef = "${campaignId}_C2", routes = BeatMetaSpec(ArcBeatType.INVESTIGATE, plainRoutes = listOf("Ask the smith at Red Rock Smithy about the iron locks order")).toJsonString()))
        dao.saveQuestStep(QuestStepEntity(q1S3, campaignId, q1Id, "Q1.3", 2, "Find a way into the mine hideout — obtain Cultist Robes or force your way in.", status = "PENDING", triggerType = "HAVE_ITEM", triggerRef = "${campaignId}_N2", carryItem = "Cultist Robes", routes = BeatMetaSpec(ArcBeatType.ACQUIRE, rewardItem = "Cultist Robes", complicationOnFail = "HIGH_ALERT", plainRoutes = listOf("Get Cultist Robes from the hooded man at Red Rock Inn", "Steal the robes via Stealth", "Force your way into the abandoned mine")).toJsonString()))
        dao.saveQuestStep(QuestStepEntity(q1S4, campaignId, q1Id, "Q1.4", 3, "Search the mine hideout for evidence of who took the townsfolk.", status = "PENDING", triggerType = "VISIT_LOCATION", triggerRef = locHideoutId, carryItem = "Cultist Ledger", routes = BeatMetaSpec(ArcBeatType.DUNGEON_CRAWL, crawlTopology = CrawlTopology.LINEAR_GAUNTLET, targetRoomName = "Cult Leader's Study", requiredEntryItem = "Cultist Robes", rewardItem = "Cultist Ledger", plainRoutes = listOf("Infiltrate Whispering Veil Hideout and search the Cult Leader's Study")).toJsonString()))
        dao.saveQuestStep(QuestStepEntity(q1S5, campaignId, q1Id, "Q1.5", 4, "Deliver the Cultist Ledger to Mayor Vance.", status = "PENDING", triggerType = "MEET_NPC", triggerRef = "${campaignId}_N1", carryItem = "Cultist Ledger", routes = BeatMetaSpec(ArcBeatType.TURN_IN, requiredEntryItem = "Cultist Ledger", isClimax = true, plainRoutes = listOf("Return to Red Rock Square and hand the ledger to Mayor Vance")).toJsonString()))

        dao.saveClue(ClueEntity("${campaignId}_C1", campaignId, "C1_B0", q1Id, "Ashen Wax Scrap", "A torn parchment corner stamped with an ashen-gray veil sigil and a smith's chalk tally: 'Three iron locks ready at the forge — bring silver after dusk.'", locationId = locInnId, route = "search", pointsTo = "Red Rock Smithy", recordType = "CLUE", status = "HIDDEN", triggerSkill = "Investigation", triggerDc = 12, plainSight = false, active = true))
        dao.saveClue(ClueEntity("${campaignId}_C2", campaignId, "C2_B1", q1Id, "North Mine Trail", "Bram's forge ledger logs three iron locks hauled north to the abandoned mine shaft by a robed stranger who said only initiates in robes pass the outer gate.", locationId = locSmithyId, route = "talk", pointsTo = "Whispering Veil Hideout", recordType = "CLUE", status = "HIDDEN", triggerSkill = "Persuasion", triggerDc = 11, plainSight = false, active = true))

        val q2Id = "${campaignId}_Q2"
        dao.saveQuest(QuestEntity(q2Id, campaignId, "Q2", "Clear the Haunted Miller Farmhouse", status = "OFFERED", targetLocationId = locFarmId, rewardXp = 250, rewardGold = 80, deadlineDay = 12, sortIndex = 1))
        dao.saveQuestStep(QuestStepEntity("${q2Id}_S1", campaignId, q2Id, "Q2.1", 0, "Clear the restless spirits from Miller Farmhouse.", status = "PENDING", triggerType = "VISIT_LOCATION", triggerRef = locFarmId, routes = BeatMetaSpec(ArcBeatType.DUNGEON_CRAWL, crawlTopology = CrawlTopology.EXPLORATION_ROOMS, targetRoomName = "Attic Shrine").toJsonString()))

        val q3Id = "${campaignId}_Q3"
        dao.saveQuest(QuestEntity(q3Id, campaignId, "Q3", "Crossroads Caravan Ambush", status = "OFFERED", targetLocationId = locCrossroadsId, rewardXp = 300, rewardGold = 100, deadlineDay = 5, sortIndex = 2))
        dao.saveQuestStep(QuestStepEntity("${q3Id}_S1", campaignId, q3Id, "Q3.1", 0, "Stop the ambush at Crossroads Camp.", status = "PENDING", triggerType = "VISIT_LOCATION", triggerRef = locCrossroadsId, routes = BeatMetaSpec(ArcBeatType.DUNGEON_CRAWL, crawlTopology = CrawlTopology.SINGLE_SITE_ENCOUNTER, targetRoomName = "Crossroads Camp").toJsonString()))

        val flagsObj = JSONObject()
        NestedFlagsCodec.setPinnedQuestId(flagsObj, q1Id)

        TieredMapEngine.putNpcSchedule(
            flagsObj,
            "${campaignId}_N2",
            listOf(
                NpcScheduleSlot(300, 840, locInnId, "Sitting quietly in the corner booth"),
                NpcScheduleSlot(840, 1140, locTownId, "Scouting Red Rock Square for lonely travelers"),
                NpcScheduleSlot(1140, 1260, locInnId, "Watching regulars at Red Rock Inn"),
                NpcScheduleSlot(1260, 300, locHideoutId, "Reporting to Whispering Veil Hideout after dark")
            )
        )
        TieredMapEngine.putNpcSchedule(
            flagsObj,
            "${campaignId}_N1",
            listOf(
                NpcScheduleSlot(420, 1140, locTownId, "Overseeing Town Hall business"),
                NpcScheduleSlot(1140, 1320, locInnId, "Checking in with locals over supper"),
                NpcScheduleSlot(1320, 420, locTownId, "Resting near Town Hall")
            )
        )
        TieredMapEngine.putNpcSchedule(
            flagsObj,
            "${campaignId}_N4",
            listOf(
                NpcScheduleSlot(360, 1080, locSmithyId, "Working the forge"),
                NpcScheduleSlot(1080, 1320, locInnId, "Having an ale after a day at the anvil"),
                NpcScheduleSlot(1320, 360, locSmithyId, "Resting above the smithy")
            )
        )
        NestedFlagsCodec.putArcMeta(
            flagsObj,
            ArcMetaSpec(
                questId = q1Id,
                arcTier = "SHORT_ARC",
                factionOrFaithName = "Whispering Veil Cult",
                discoveryState = ArcDiscoveryState.ACTIVE,
                deadlineDay = 10,
                onSuccess = WorldMutationSpec(
                    factionName = "Whispering Veil Cult",
                    factionInfluenceDelta = -1,
                    settlementName = "Red Rock",
                    newControllingFaction = "Red Rock Watch",
                    worldFactText = "The Whispering Veil Cult cell in Red Rock was exposed and shattered after Mayor Vance received the Cultist Ledger."
                ),
                onFailure = WorldMutationSpec(
                    factionName = "Whispering Veil Cult",
                    factionInfluenceDelta = 1,
                    settlementName = "Red Rock",
                    newControllingFaction = "Whispering Veil Cult",
                    worldFactText = "The Whispering Veil Cult tightened its grip over Red Rock unopposed."
                )
            )
        )
        NestedFlagsCodec.putArcMeta(
            flagsObj,
            ArcMetaSpec(
                questId = q3Id,
                arcTier = "OPEN_WORLD_HOOK",
                factionOrFaithName = "Whispering Veil Cult",
                discoveryState = ArcDiscoveryState.UNDISCOVERED,
                rumorText = "Travelers whisper that cult raiders are massing at Crossroads Camp.",
                deadlineDay = 5,
                clockStage = 0,
                maxClockStage = 3,
                onUnchecked = WorldMutationSpec(
                    factionName = "Whispering Veil Cult",
                    factionInfluenceDelta = 1,
                    worldFactText = "Unchecked cult raiders seized the Crossroads Camp trade road."
                )
            )
        )

        val hideoutCrawl = DungeonCrawlSpec(
            questId = q1Id,
            stepId = q1S4,
            siteLocationId = locHideoutId,
            siteName = "Whispering Veil Hideout",
            topology = CrawlTopology.LINEAR_GAUNTLET,
            objectiveText = "Find the Cultist Ledger in the Cult Leader's Study",
            targetRoomName = "Cult Leader's Study",
            rewardItem = "Cultist Ledger",
            bossName = "High Confessor Vane",
            isClimax = false,
            rooms = listOf(
                CrawlRoomSpec("R1", "Outer Guardhouse", "Damp mine entry lit by tallow torches.", listOf("Guard Roster", "Torch Sconce"), enemyName = "Guard", enemyCount = 1, canBypassWhenDisguised = true),
                CrawlRoomSpec("R2", "Robed Cloister", "Narrow gallery lined with hooded alcoves.", listOf("Prayer Alcove"), enemyName = "Cultist", enemyCount = 1, canBypassWhenDisguised = true),
                CrawlRoomSpec("R3", "Ritual Ante-chamber", "Chalk sigils circle an iron brazier.", listOf("Iron Brazier"), enemyName = "Cultist", enemyCount = 2, canBypassWhenDisguised = false),
                CrawlRoomSpec("R4", "Cult Leader's Study", "An oak desk piled with coded ledgers and wax seals.", listOf("Leader's Desk"), enemyName = "High Confessor Vane", enemyCount = 1, isObjectiveRoom = true)
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3)
        )
        NestedFlagsCodec.putPrefetchedCrawl(flagsObj, hideoutCrawl)

        val farmhouseCrawl = DungeonCrawlSpec(
            questId = q2Id,
            stepId = "${q2Id}_S1",
            siteLocationId = locFarmId,
            siteName = "Miller Farmhouse",
            topology = CrawlTopology.EXPLORATION_ROOMS,
            objectiveText = "Banish the restless spirits from the Attic Shrine",
            targetRoomName = "Attic Shrine",
            bossName = "Wailing Shade",
            rooms = listOf(
                CrawlRoomSpec("R1", "Mudroom Porch", "Sagging porch steps covered in frost."),
                CrawlRoomSpec("R2", "Dusty Parlor", "Overturned chairs and cracked portraits.", enemyName = "Ghost", enemyCount = 1),
                CrawlRoomSpec("R3", "Farmhouse Kitchen", "Cold hearth with scattered ironware."),
                CrawlRoomSpec("R4", "Root Cellar", "Dark stone cellar smelling of damp earth.", enemyName = "Skeleton", enemyCount = 1),
                CrawlRoomSpec("R5", "Attic Shrine", "Rafters draped in tattered mourning cloth.", enemyName = "Wailing Shade", enemyCount = 1, isObjectiveRoom = true)
            ),
            edges = listOf(0 to 1, 1 to 2, 1 to 3, 1 to 4)
        )
        NestedFlagsCodec.putPrefetchedCrawl(flagsObj, farmhouseCrawl)

        dao.saveStateLocked(
            campaignId,
            StoryStateEntity(
                campaignId = campaignId,
                schemaVersion = 2,
                day = 1,
                minuteOfDay = 480,
                currentLocationId = locTownId,
                worldStage = "Disappearances in Red Rock",
                clockUnit = "days",
                clockValue = 0,
                clockMax = 10,
                flags = flagsObj.toString(),
                legacyMode = false
            )
        )

        repo.rebuildKbMirrorFromTables(campaignId, kbDao)
    }
}
