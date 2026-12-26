package com.dmgallery.campfire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DndAuditFixesRegressionTest {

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

    @Test
    fun testNextRosterIdMonotonicAcrossDeletionsAndMixedPrefixes() {
        assertEquals("L1", StoryRepository.nextRosterId("L", emptyList()))
        assertEquals("L5", StoryRepository.nextRosterId("L", listOf("L1", "L4", "P10")))
        assertEquals("N3", StoryRepository.nextRosterId("N", listOf("N2", "NB9")))
        assertEquals("Q4", StoryRepository.nextRosterId("Q", listOf("Q1", "Q3", "QH7")))
    }

    @Test
    fun testUpdateStateFlagsConcurrentNoLostUpdates() = runBlocking {
        val cid = "camp_flags_race"
        storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, flags = "{}"))

        val jobs = (1..20).map { idx ->
            async(Dispatchers.Default) {
                repo.updateStateFlags(cid) { st, flags ->
                    flags.put("k_$idx", idx)
                    st
                }
            }
        }
        jobs.awaitAll()

        val finalFlags = JSONObject(storyDao.getState(cid)!!.flags)
        for (idx in 1..20) {
            assertEquals("Key k_$idx should not be lost under concurrency", idx, finalFlags.optInt("k_$idx", -1))
        }
    }

    @Test
    fun testScribeRejectsSceneTimeAndAppliesHeroAndLinkFields() = runBlocking {
        val cid = "camp_scribe_fixes"
        storyDao.saveState(
            StoryStateEntity(
                campaignId = cid,
                schemaVersion = 2,
                day = 1,
                minuteOfDay = 480,
                currentLocationId = "${cid}_L1",
                flags = "{}"
            )
        )
        storyDao.saveLocation(LocationEntity("${cid}_L1", cid, "L1", "Iron Keep", visited = true))
        storyDao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Gareth", homeLocationId = "${cid}_L1", lastSeenLocationId = "${cid}_L1", metState = "MET"))
        storyDao.saveNpc(NpcEntity("${cid}_N2", cid, "N2", "Mira", homeLocationId = "${cid}_L1", lastSeenLocationId = "${cid}_L1", metState = "MET"))

        val sheet = CharacterSheet(
            name = "Hero",
            cls = "Wizard",
            level = 3,
            hp = 20,
            hpMax = 20,
            gold = 50,
            inventory = listOf(ItemEntry("Iron Key", 1)),
            slotsMax = listOf(4, 2, 0, 0, 0, 0, 0, 0, 0),
            slotsUsed = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0),
            conditions = listOf("frightened")
        )
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))

        val scribeJson = """
            {
              "scene": {
                "location": "Iron Keep",
                "time": "midnight",
                "present": "Gareth"
              },
              "hero": {
                "hp_change": -40,
                "gold_change": -5,
                "items_lost": ["Iron Key"],
                "conditions_added": ["poisoned", "super_fake_status"],
                "conditions_removed": ["frightened"],
                "spell_slots_used": [1]
              },
              "notes": [
                { "kind": "LINK", "From": "N1", "Relation": "allied_with", "To": "Mira" },
                { "kind": "LINK", "From": "N1", "Relation": "allied_with", "To": "Mira" },
                { "kind": "LINK", "From": "N1", "Relation": "bogus_rel", "To": "Mira" }
              ]
            }
        """.trimIndent()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = cid,
            rawScribeJson = scribeJson,
            dmReply = "The trap deals damage and poisons you, shattering your Iron Key as you pay 5 gold to the healer.",
            playerAction = "I open the chest"
        )

        assertTrue("scene.time must be rejected", outcome.rejectedReasons.any { it.contains("scene.time") })
        assertTrue("fake condition must be rejected", outcome.rejectedReasons.any { it.contains("super_fake_status") })
        assertTrue("bogus LINK relation must be rejected", outcome.rejectedReasons.any { it.contains("bogus_rel") })
        assertTrue("out-of-bounds hp_change must be clamped", outcome.rejectedReasons.any { it.contains("Clamped") })

        val updated = outcome.updatedSheet!!
        assertTrue("HP loss should be clamped to at most half max HP", updated.hp >= 10)
        assertEquals(45, updated.gold)
        assertTrue("Iron Key should be removed", updated.inventory.none { it.name.equals("Iron Key", ignoreCase = true) })
        assertTrue("poisoned should be added", updated.conditions.contains("poisoned"))
        assertFalse("frightened should be removed", updated.conditions.contains("frightened"))
        assertEquals(1, updated.slotsUsed[0])

        val rels = relDao.getAllForKb(DndConfig.campaignKbId(cid))
        assertEquals("Valid LINK should be deduplicated to 1 edge", 1, rels.size)
        assertEquals("Gareth", rels[0].fromName)
        assertEquals("allied_with", rels[0].rel)
        assertEquals("Mira", rels[0].toName)
    }

    @Test
    fun testSyncMirrorResetsBogusNpcStatusBackToAlive() = runBlocking {
        val cid = "camp_status_fix"
        val kbId = DndConfig.campaignKbId(cid)
        storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, currentLocationId = "${cid}_L1", flags = "{}"))
        storyDao.saveLocation(LocationEntity("${cid}_L1", cid, "L1", "Square", visited = true))

        val noteData = NoteData("NPC", "Tilda", linkedMapOf("Status" to "mysteriously brooding"))
        val savedNote = KbNotes.saveFromData(kbDao, kbId, null, noteData, pinned = false, topic = "NPCs")
        storyDao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Tilda", status = "ALIVE", kbEntryId = savedNote.id))

        repo.syncMirror(cid)
        val refreshed = kbDao.getAllForKb(kbId).first { it.title == "Tilda" }
        val fields = KbNotes.getOrUpgradeData(refreshed).fields
        assertEquals("alive", fields["Status"]?.toString()?.lowercase())
    }

    @Test
    fun testWithHpChangeAddsUnconsciousAtZeroAndClearsOnHeal() {
        val sheet = CharacterSheet(hp = 5, hpMax = 20)
        val downed = sheet.withHpChange(-10)
        assertEquals(0, downed.hp)
        assertTrue("0 HP must apply unconscious", downed.conditions.contains("unconscious"))

        val healed = downed.withHpChange(3)
        assertEquals(3, healed.hp)
        assertFalse("Healing from 0 HP must clear unconscious", healed.conditions.contains("unconscious"))
    }

    @Test
    fun testCombatReinforcementWavesAllowSameGenericEnemyType() {
        val initial = CombatEngine.startOrUpdateCombat(
            currentState = CombatState.EMPTY,
            encounterPairs = listOf("Goblin" to 2),
            namedNpcList = listOf("Baroness Vex"),
            playerLevel = 1
        )
        assertEquals(2, initial.enemies.size)

        val reinforced = CombatEngine.startOrUpdateCombat(
            currentState = initial,
            encounterPairs = listOf("Goblin" to 2),
            namedNpcList = listOf("Baroness Vex"),
            playerLevel = 1,
            isReinforcements = true
        )
        assertEquals("Reinforcement wave should add 2 more goblins", 4, reinforced.enemies.size)
        assertEquals(setOf("Goblin 1", "Goblin 2", "Goblin 3", "Goblin 4"), reinforced.enemies.map { it.label }.toSet())
    }

    @Test
    fun testNoteFormatParsePatchPreservesAllItemsGained() {
        val json = """{"hero":{"items_gained":["Silver Key","Healing Potion","Old Map"]}}"""
        val blocks = NoteFormat.parsePatch(json)
        val heroBlock = blocks.first { it.kind == "PLAYER" }
        val gained = heroBlock.fields.filter { it.first == "Item gained" }.map { it.second }
        assertEquals(listOf("Silver Key", "Healing Potion", "Old Map"), gained)
    }
}
