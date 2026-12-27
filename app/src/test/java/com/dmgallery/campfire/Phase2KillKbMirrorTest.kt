package com.dmgallery.campfire

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 (DND_STATE_CONSOLIDATION_SPEC) verification tests:
 * 1. Legacy KB campaign fixture imports once via openCampaign, stamps schemaVersion = 3,
 *    backfills campaigns.canonJson, and reopens cleanly from Room even after all KB notes are deleted.
 * 2. Import failure preserves original KB data untouched and returns a plain error (never silently opens empty).
 * 3. New campaign generation via CampaignBuilder writes ZERO kb_entries rows and populates Room directly.
 * 4. MIGRATION_35_36 adds canonJson and skinJson columns with non-null defaults without destroying rows.
 * 5. DndTownService.ensureShopsForSettlement writes directly to Room with zero kb_entries writes.
 */
class Phase2KillKbMirrorTest {

    @Test
    fun legacyKbCampaign_importsOnceAndReopensFromRoomAfterKbDeleted() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao
        )
        val cid = "phase2_legacy_kb"
        val kbId = DndConfig.campaignKbId(cid)
        val now = System.currentTimeMillis()

        campDao.save(
            CampaignEntity(
                id = cid,
                name = "Ashen Wharf",
                premise = "Smugglers and missing ships.",
                createdAt = now,
                updatedAt = now
            )
        )
        kbDao.save(
            KbEntryEntity(
                id = "kb_loc_1",
                kbId = kbId,
                topic = "Locations",
                title = "Old Pier",
                content = "Description: Creaking timber docks.\nVisited: yes",
                pinned = false,
                createdAt = now,
                updatedAt = now
            )
        )
        kbDao.save(
            KbEntryEntity(
                id = "kb_npc_1",
                kbId = kbId,
                topic = "NPCs",
                title = "Mara Vance",
                content = "Role: Harbor Clerk\nAttitude: friendly (+1)\nMet: yes\nFound at: Old Pier",
                pinned = false,
                createdAt = now,
                updatedAt = now
            )
        )
        kbDao.save(
            KbEntryEntity(
                id = "kb_quest_1",
                kbId = kbId,
                topic = "Quests",
                title = "Find the Manifest",
                content = "Status: active\nGoal: Recover the missing ledger.\nNext: Search Old Pier",
                pinned = true,
                createdAt = now,
                updatedAt = now
            )
        )
        kbDao.save(
            KbEntryEntity(
                id = "kb_canon_1",
                kbId = kbId,
                topic = "Canon",
                title = "World Canon",
                content = "Setting & Tone: Foggy coastal mystery\nCentral Tension: A dockside syndicate controls the lighthouse",
                pinned = true,
                createdAt = now,
                updatedAt = now
            )
        )

        // 1. First open: migrates legacy KB -> Room and stamps schemaVersion = 3
        val firstOpen = repo.openCampaign(cid)
        assertTrue("Expected openCampaign to succeed: ${firstOpen.errorMessage}", firstOpen.ok)
        assertTrue("Expected migratedFromKb=true on first open", firstOpen.migratedFromKb)
        assertEquals(3, firstOpen.schemaVersion)
        assertEquals(3, repo.getState(cid)?.schemaVersion)
        assertEquals(1, repo.getLocations(cid).size)
        assertEquals("Old Pier", repo.getLocations(cid).first().name)
        assertEquals(1, repo.getNpcs(cid).size)
        assertEquals("Mara Vance", repo.getNpcs(cid).first().name)
        assertEquals(1, repo.getQuests(cid).size)
        assertEquals("Find the Manifest", repo.getQuests(cid).first().title)

        // Canon backfilled to campaigns.canonJson
        val campAfter = campDao.getById(cid)!!
        assertTrue("campaigns.canonJson must be backfilled", campAfter.canonJson.isNotBlank())
        assertTrue(repo.loadActiveCanon(cid).settingAndTone.contains("Foggy coastal mystery"))

        // 2. Delete ALL KB notes and reopen with a fresh StoryRepository -> Room still has everything!
        kbDao.deleteAllForKb(kbId)
        assertTrue(kbDao.getAllForKb(kbId).isEmpty())

        val freshRepo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao
        )
        val secondOpen = freshRepo.openCampaign(cid)
        assertTrue(secondOpen.ok)
        assertFalse("Second open must not re-import from KB", secondOpen.migratedFromKb)
        assertEquals(3, secondOpen.schemaVersion)
        assertEquals("Old Pier", freshRepo.getJournalVisitedPlaces(cid).first().name)
        assertEquals("Mara Vance", freshRepo.getJournalPeople(cid).first().name)
        assertEquals("Find the Manifest", freshRepo.getJournalQuests(cid).first().title)
        assertTrue(freshRepo.loadActiveCanon(cid).settingAndTone.contains("Foggy coastal mystery"))
    }

    @Test
    fun legacyImportFailure_preservesOriginalKbAndReturnsPlainError() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao)
        val cid = "phase2_corrupt_import"
        val kbId = DndConfig.campaignKbId(cid)
        val now = System.currentTimeMillis()

        val sourceNote = KbEntryEntity(
            id = "kb_source_1",
            kbId = kbId,
            topic = "Locations",
            title = "__CORRUPT_IMPORT__",
            content = "Description: Should remain untouched.",
            pinned = false,
            createdAt = now,
            updatedAt = now
        )
        kbDao.save(sourceNote)

        val openRes = repo.openCampaign(cid)
        assertFalse("Corrupt import must fail", openRes.ok)
        assertTrue("Error message must be non-blank", openRes.errorMessage.isNotBlank())
        assertNull("Failed import must NOT stamp an empty StoryStateEntity", repo.getState(cid))
        val surviving = kbDao.getAllForKb(kbId)
        assertEquals("Original KB source notes must remain completely untouched", 1, surviving.size)
        assertEquals(sourceNote.content, surviving.first().content)
    }

    @Test
    fun newCampaignGeneration_writesZeroKbEntriesAndPopulatesRoomDirectly() = runBlocking {
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val storyDao = InMemoryStoryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao
        )

        val cid = "phase2_builder_zero_kb"
        val input = BuildInput(
            name = "Glass Harbor",
            idea = "A coastal trading town plagued by lantern smugglers.",
            length = "Short",
            ownCharacter = false
        )
        val canon = CampaignCanon(
            settingAndTone = "Salty coastal intrigue",
            centralTension = "Lantern smugglers vs harbor watch"
        )
        val initState = JSONObject()
            .put("input", input.toJson())
            .put("canon", canon.toJson())
            .put("done", JSONArray())
            .toString()
        campDao.save(CampaignEntity(cid, input.name, input.idea, 0L, 0L, initState))

        val builder = CampaignBuilder(
            campaignDao = campDao,
            storyRepository = repo,
            call = { sys, _, _ ->
                when {
                    sys.contains("Classify the campaign request") -> "Archetype: adventure\nReason: coastal"
                    sys.contains("Turn the request into a design brief") -> """
                        Title: Glass Harbor
                        Premise: A coastal trading town is plagued by lantern smugglers stealing moon-glass from the docks.
                        Conflict: Stop the Lantern Ring before they seize control of Salt Wharf.
                        Archetype: adventure
                        Genre: Fantasy
                        Setting: Foggy coastal port
                        Main location: Salt Wharf
                        Factions: yes
                        Religions: no
                    """.trimIndent()
                    sys.contains("write the SKIN") -> """
                        Genre: Fantasy
                        Currency: silver / silvers
                        Weapon terms: cutlass, harpoon
                    """.trimIndent()
                    sys.contains("OVERVIEW:") -> "OVERVIEW: A bustling port wrapped in mist.\nLORE: Salt Guild\nNotes: Controls the piers."
                    sys.contains("FACTION:") -> """
                        FACTION: Harbor Watch
                        Goal: Protect the docks
                        Leader: Captain Dren
                        FACTION: Lantern Ring
                        Goal: Smuggle moon-glass
                        Leader: Maren Vale
                    """.trimIndent()
                    sys.contains("PLACE:") -> """
                        PLACE: Salt Wharf
                        Description: Wet stone piers lined with brass lanterns.
                        Connected to: Tide Market
                        PLACE: Tide Market
                        Description: Covered stalls selling ropes and dried fish.
                        Connected to: Salt Wharf
                    """.trimIndent()
                    sys.contains("NPC:") -> """
                        NPC: Captain Dren
                        Role: Watch Commander
                        Found at: Salt Wharf
                        Personality: Blunt and steady.
                        NPC: Maren Vale
                        Role: Warehouse Broker
                        Found at: Tide Market
                        Personality: Smooth and watchful.
                    """.trimIndent()
                    sys.contains("QUEST:") -> """
                        QUEST: Missing Cargo
                        Status: active
                        Goal: Track the stolen moon-glass crates.
                        Next: Question Captain Dren at Salt Wharf.
                    """.trimIndent()
                    sys.contains("CHARACTER:") -> """
                        CHARACTER: Rowan Pike
                        Race: Human
                        Class: Fighter
                        Level: 1
                        Background: Sailor
                    """.trimIndent()
                    else -> "SCENE:\nLocation: Salt Wharf\nPresent: Captain Dren\nSituation: Fog rolls over the pier.\nNARRATION:\nMist clings to the brass lanterns of Salt Wharf as Captain Dren waves you over."
                }
            },
            onStep = { _, _ -> }
        )

        try {
            builder.run(cid)
        } finally {
            CampaignAliasResolver.clear()
        }

        // ZERO kb_entries written!
        assertTrue("CampaignBuilder must write ZERO kb_entries rows", kbDao.getAllForKb(DndConfig.campaignKbId(cid)).isEmpty())
        assertTrue("CampaignBuilder must write ZERO kb_entries rows under raw cid", kbDao.getAllForKb(cid).isEmpty())

        // Room tables populated directly with schemaVersion = 3
        val state = repo.getState(cid)
        assertNotNull("StoryStateEntity must be created in Room", state)
        assertEquals(3, state!!.schemaVersion)
        assertTrue("Locations must be written to Room", repo.getLocations(cid).size >= 2)
        assertTrue("Factions must be written to Room", repo.getFactions(cid).size >= 2)
        assertTrue("NPCs must be written to Room", repo.getNpcs(cid).size >= 2)
        assertTrue("Quests must be written to Room", repo.getQuests(cid).isNotEmpty())
        assertNotNull("CharacterSheet must be saved to Room", repo.getCharacterSheet(cid))

        // campaigns.canonJson and campaigns.skinJson populated
        val savedCamp = campDao.getById(cid)!!
        assertTrue("campaigns.canonJson must be saved", savedCamp.canonJson.isNotBlank())
        assertTrue("campaigns.skinJson must be saved", savedCamp.skinJson.isNotBlank())
        assertEquals("Salty coastal intrigue", repo.loadActiveCanon(cid).settingAndTone)
    }

    @Test
    fun migration35To36_addsCanonAndSkinColumnsWithDefaults() = runBlocking {
        val executedSql = mutableListOf<String>()
        val recordingConn = object : SQLiteConnection {
            override fun prepare(sql: String): SQLiteStatement {
                executedSql.add(sql)
                return object : SQLiteStatement {
                    override fun bindBlob(index: Int, value: ByteArray) {}
                    override fun bindDouble(index: Int, value: Double) {}
                    override fun bindLong(index: Int, value: Long) {}
                    override fun bindText(index: Int, value: String) {}
                    override fun bindNull(index: Int) {}
                    override fun getBlob(index: Int): ByteArray = ByteArray(0)
                    override fun getDouble(index: Int): Double = 0.0
                    override fun getLong(index: Int): Long = 0L
                    override fun getText(index: Int): String = ""
                    override fun isNull(index: Int): Boolean = false
                    override fun getColumnCount(): Int = 0
                    override fun getColumnName(index: Int): String = ""
                    override fun getColumnType(index: Int): Int = 0
                    override fun step(): Boolean = false
                    override fun reset() {}
                    override fun clearBindings() {}
                    override fun close() {}
                }
            }
            override fun close() {}
        }

        MIGRATION_35_36.migrate(recordingConn)

        assertEquals(2, executedSql.size)
        assertTrue(executedSql[0].contains("ALTER TABLE `campaigns` ADD COLUMN `canonJson` TEXT NOT NULL DEFAULT ''"))
        assertTrue(executedSql[1].contains("ALTER TABLE `campaigns` ADD COLUMN `skinJson` TEXT NOT NULL DEFAULT ''"))
        // Existing rows retain default empty strings without data loss
        val row = CampaignEntity("c1", "Test", "Premise", 1L, 2L)
        assertEquals("", row.canonJson)
        assertEquals("", row.skinJson)
    }

    @Test
    fun dndTownService_ensureShopsWritesToRoomWithZeroKbEntries() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val shopDao = object : ShopDao {
            private val map = LinkedHashMap<String, ShopEntity>()
            override fun observeForSettlement(settlementId: String) = kotlinx.coroutines.flow.flowOf(map.values.filter { it.settlementId == settlementId })
            override suspend fun getForSettlement(settlementId: String) = map.values.filter { it.settlementId == settlementId }
            override suspend fun getAllForCampaign(campaignId: String) = map.values.filter { it.campaignId == campaignId }
            override suspend fun getById(id: String) = map[id]
            override suspend fun save(shop: ShopEntity) { map[shop.id] = shop }
            override suspend fun delete(id: String) { map.remove(id) }
            override suspend fun deleteForCampaign(campaignId: String) { map.entries.removeAll { it.value.campaignId == campaignId } }
        }
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, shopDao = shopDao)
        val cid = "phase2_town_shops"
        val settlement = SettlementEntity(
            id = "${cid}_s1",
            campaignId = cid,
            name = "Millford",
            type = "Village",
            region = "Riverlands",
            description = "A quiet river village.",
            controllingFaction = "Town Watch"
        )

        val shops = com.dmgallery.campfire.dnd.DndTownService.ensureShopsForSettlement(
            campaignId = cid,
            settlement = settlement,
            storyRepository = repo,
            skin = CampaignSkin.defaultFantasy()
        )

        assertTrue("Shops must be persisted in Room", shops.isNotEmpty())
        assertEquals(shops.size, repo.getShopsForSettlement(settlement.id).size)
        assertEquals(shops.size, repo.getNpcs(cid).size)
        assertTrue("ensureShopsForSettlement must write ZERO kb_entries rows", kbDao.getAllForKb(DndConfig.campaignKbId(cid)).isEmpty())
    }
}
