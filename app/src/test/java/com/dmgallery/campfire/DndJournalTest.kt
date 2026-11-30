package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class DndJournalTest {

    @Test
    fun testSpoilerFilter() {
        val fields = mapOf(
            "Role" to "Innkeeper",
            "Attitude" to "friendly (+3)",
            "DM only" to "Secretly a cult leader who worshipps Ash",
            "Knows" to "Knows location of the hidden vault",
            "Secret" to "yes"
        )

        val filtered = DndJournal.filterSpoilers(fields)

        assertTrue(filtered.containsKey("Role"))
        assertTrue(filtered.containsKey("Attitude"))
        assertFalse(filtered.containsKey("DM only"))
        assertFalse(filtered.containsKey("Knows"))
        assertFalse(filtered.containsKey("Secret"))
    }

    @Test
    fun testSpoilerFilterOnNpcAndSecretLink() {
        val npcContent = """
            Role: Mayor
            Attitude: neutral (0)
            Recent: Met at town hall
            DM only: Is secretly working for the Dragon Cult
            Knows: Password to the secret chamber
        """.trimIndent()

        val npcEntry = KbEntryEntity("npc1", "camp1", "NPC", "Mayor Hale", npcContent, false, 0L, 0L, "")

        val secretLinkContent = """
            From: Mayor Hale
            Relation: secretly serves
            To: Dragon Cult
            Secret: yes
        """.trimIndent()

        val publicLinkContent = """
            From: Mayor Hale
            Relation: governs
            To: Oakhollow
            Secret: no
        """.trimIndent()

        val secretLinkEntry = KbEntryEntity("link1", "camp1", "LINK", "Secret Ally", secretLinkContent, false, 0L, 0L, "")
        val publicLinkEntry = KbEntryEntity("link2", "camp1", "LINK", "Public Role", publicLinkContent, false, 0L, 0L, "")

        val entries = listOf(npcEntry, secretLinkEntry, publicLinkEntry)
        val metNpcs = DndJournal.extractMetNpcs(entries)

        assertEquals(1, metNpcs.size)
        val mayor = metNpcs[0]
        assertEquals("Mayor Hale", mayor.name)

        assertEquals(1, mayor.links.size)
        assertEquals("Oakhollow", mayor.links[0].otherName)
        assertEquals("governs", mayor.links[0].relation)
    }

    @Test
    fun testMetNpcDetection() {
        val metNpc1Content = "Role: Baker\nRecent: Sold bread to player"
        val metNpc1 = KbEntryEntity("1", "camp1", "NPC", "Tilda Marsh", metNpc1Content, false, 0L, 0L, "")

        val metNpc2Content = "Role: Guard"
        val metNpc2 = KbEntryEntity("2", "camp1", "NPC", "Guard Captain", metNpc2Content, false, 0L, 0L, "")

        val unmetNpcContent = "Role: Hermit"
        val unmetNpc = KbEntryEntity("3", "camp1", "NPC", "Old Hermit", unmetNpcContent, false, 0L, 0L, "")

        val sceneContent = "Location: Town Gate\nPresent: Guard Captain, Player\nSituation: Guiding visitors."
        val sceneEntry = KbEntryEntity("sc1", "camp1", "SCENE", "Current Scene", sceneContent, false, 0L, 0L, "")

        val entries = listOf(metNpc1, metNpc2, unmetNpc, sceneEntry)
        val metNpcs = DndJournal.extractMetNpcs(entries)

        val names = metNpcs.map { it.name }
        assertTrue(names.contains("Tilda Marsh")) // Has Recent interaction
        assertTrue(names.contains("Guard Captain")) // Listed in Scene Present
        assertFalse(names.contains("Old Hermit")) // Not met!
    }

    @Test
    fun testAttitudeWording() {
        assertEquals("hostile", NoteFormat.attitudeLabel(-10))
        assertEquals("hostile", NoteFormat.attitudeLabel(-6))
        assertEquals("hostile", NoteFormat.attitudeLabel(-5))
        assertEquals("hostile", NoteFormat.attitudeLabel(-2))
        assertEquals("wary", NoteFormat.attitudeLabel(-1))
        assertEquals("neutral", NoteFormat.attitudeLabel(0))
        assertEquals("friendly", NoteFormat.attitudeLabel(1))
        assertEquals("friendly", NoteFormat.attitudeLabel(2))
        assertEquals("devoted", NoteFormat.attitudeLabel(5))
        assertEquals("devoted", NoteFormat.attitudeLabel(6))
        assertEquals("devoted", NoteFormat.attitudeLabel(10))
    }

    @Test
    fun testOldCampaignLoadMissingFields() {
        val oldQuestEntry = KbEntryEntity("q1", "camp1", "Quests", "Find the Missing Ring", "Goal: Search the cellar", false, 0L, 0L, "")
        val oldNpcEntry = KbEntryEntity("n1", "camp1", "NPCs", "Barkeep", "Just a normal barkeep", false, 0L, 0L, "")

        val quests = DndJournal.extractQuests(listOf(oldQuestEntry))
        assertEquals(1, quests.size)
        assertEquals("Find the Missing Ring", quests[0].title)
        assertEquals("Search the cellar", quests[0].goal)
        assertEquals("active", quests[0].status)
        assertEquals("", quests[0].nextStep)

        val npcs = DndJournal.extractMetNpcs(listOf(oldNpcEntry))
        assertTrue(npcs.isEmpty())
    }

    @Test
    fun testNpcKnownBeforeCampaignStartsAndIntroduced() {
        val playerContent = "Race: Human\nClass: Fighter\nBackground: Grew up with his sister Maya and mentor Master Vane in Oakhollow."
        val playerEntry = KbEntryEntity("p1", "camp1", "Player", "Eldrin", playerContent, false, 0L, 0L, "")

        val sisterNpc = KbEntryEntity("n1", "camp1", "NPC", "Maya", "Role: Herbalist", false, 0L, 0L, "")
        val mentorNpc = KbEntryEntity("n2", "camp1", "NPC", "Master Vane", "Role: Mentor to the player", false, 0L, 0L, "")
        val friendNpc = KbEntryEntity("n3", "camp1", "NPC", "Goran", "Role: Blacksmith", false, 0L, 0L, "")
        val linkWithPlayer = KbEntryEntity("l1", "camp1", "LINK", "Friendship", "From: Player\nRelation: friend_of\nTo: Goran\nSecret: no", false, 0L, 0L, "")
        val introducedNpc = KbEntryEntity("n4", "camp1", "NPC", "Lyra", "Role: Scout\nMet: yes", false, 0L, 0L, "")
        val strangerNpc = KbEntryEntity("n5", "camp1", "NPC", "Stranger", "Role: Bandit", false, 0L, 0L, "")

        val entries = listOf(playerEntry, sisterNpc, mentorNpc, friendNpc, linkWithPlayer, introducedNpc, strangerNpc)
        val people = DndJournal.extractMetNpcs(entries)

        val names = people.map { it.name }
        assertTrue(names.contains("Maya"))
        assertTrue(names.contains("Master Vane"))
        assertTrue(names.contains("Goran"))
        assertTrue(names.contains("Lyra"))
        assertFalse(names.contains("Stranger"))

        val mayaItem = people.first { it.name == "Maya" }
        assertEquals("Known before campaign", mayaItem.lastInteraction)
    }
}
