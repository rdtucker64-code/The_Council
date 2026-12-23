package com.dmgallery.campfire

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class JournalBadgeTest {

    @Test
    fun computesPerTabUnreadCountsAndClearsIndividually() {
        val quests = listOf(
            QuestEntity(id = "q1", campaignId = "c1", rosterId = "Q1", title = "Main", status = "ACTIVE"),
            QuestEntity(id = "q2", campaignId = "c1", rosterId = "Q2", title = "Secret", status = "HIDDEN")
        )
        val steps = listOf(
            QuestStepEntity(id = "s1", campaignId = "c1", questId = "q1", rosterId = "Q1.1", idx = 1, text = "Go", status = "ACTIVE"),
            QuestStepEntity(id = "s2", campaignId = "c1", questId = "q1", rosterId = "Q1.2", idx = 2, text = "Later", status = "PENDING")
        )
        val clues = listOf(
            ClueEntity(id = "cl1", campaignId = "c1", rosterId = "C1", title = "Note", text = "Found", status = "FOUND"),
            ClueEntity(id = "cl2", campaignId = "c1", rosterId = "C2", title = "Hidden", text = "Hidden", status = "HIDDEN")
        )
        val npcs = listOf(
            NpcEntity(id = "n1", campaignId = "c1", rosterId = "N1", name = "Tessa", metState = "MET"),
            NpcEntity(id = "n2", campaignId = "c1", rosterId = "N2", name = "Malakor", metState = "UNKNOWN")
        )
        val locs = listOf(
            LocationEntity(id = "l1", campaignId = "c1", rosterId = "L1", name = "Inn", visited = true),
            LocationEntity(id = "l2", campaignId = "c1", rosterId = "L2", name = "Dock", visited = false)
        )

        val counts = JournalBadgeTracker.computeCounts(
            quests = quests,
            steps = steps,
            clues = clues,
            npcs = npcs,
            locations = locs,
            logMessageCount = 4
        )
        // quests = 1 visible quest + 1 active step + 1 found clue = 3
        assertEquals(3, counts.quests)
        assertEquals(1, counts.people)
        assertEquals(1, counts.map)
        assertEquals(4, counts.log)

        val flags = JSONObject()
        var unreads = JournalBadgeTracker.computeUnreads(counts, NestedFlagsCodec.getJournalLastSeen(flags))
        assertEquals(9, JournalBadgeTracker.totalUnread(unreads))

        // Mark "quests" tab seen -> quests unread drops to 0, others stay
        NestedFlagsCodec.setJournalLastSeen(flags, JournalTabCounts.TAB_QUESTS, counts.quests)
        unreads = JournalBadgeTracker.computeUnreads(counts, NestedFlagsCodec.getJournalLastSeen(flags))
        assertEquals(0, unreads[JournalTabCounts.TAB_QUESTS])
        assertEquals(1, unreads[JournalTabCounts.TAB_PEOPLE])
        assertEquals(1, unreads[JournalTabCounts.TAB_MAP])
        assertEquals(4, unreads[JournalTabCounts.TAB_LOG])
        assertEquals(6, JournalBadgeTracker.totalUnread(unreads))

        // Mark all seen -> 0
        JournalTabCounts.ALL_TABS.forEach { tab ->
            NestedFlagsCodec.setJournalLastSeen(flags, tab, counts.countFor(tab))
        }
        unreads = JournalBadgeTracker.computeUnreads(counts, NestedFlagsCodec.getJournalLastSeen(flags))
        assertEquals(0, JournalBadgeTracker.totalUnread(unreads))
    }
}
