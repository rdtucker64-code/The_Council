package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 2b Phase 3c tests:
 * - Read-only EpisodeDebugSnapshot (no-episode, active episode, fired rules, counters, slot bindings,
 *   upcoming scheduled events, pending messages)
 * - Strictly read-only: calling buildDebugSnapshot never mutates state or drains pendingMessages
 */
class EpisodeSkeletonStage3cTest {

    private fun newRepo(): Pair<StoryRepository, InMemoryStoryDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        return StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao) to storyDao
    }

    @Test
    fun debugSnapshotHandlesNoActiveEpisodeGracefully() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "c3_no_ep"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 2, minuteOfDay = 540))

        val snap = EpisodeRunner.buildDebugSnapshot(repo, cid)
        assertFalse(snap.hasActiveEpisode)
        val rendered = snap.formatForDisplay()
        assertTrue(rendered.contains("No active episode", ignoreCase = true))
    }

    @Test
    fun debugSnapshotShowsAllSectionsAndIsStrictlyReadOnly() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "c3_active_ep"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 1200))
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        // Fire a rule while episode is still active to verify upcoming scheduled events appear in snapshot
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("REQUEST_ACCESS"))
        val midSnap = EpisodeRunner.buildDebugSnapshot(repo, cid)
        assertTrue(midSnap.scheduledEvents.isNotEmpty())

        // Now complete episode so firedRuleIds and pendingMessages are populated and episode events are purged
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))

        val beforeFlags = storyDao.getState(cid)!!.flags
        val snap = EpisodeRunner.buildDebugSnapshot(repo, cid)
        val afterFlags = storyDao.getState(cid)!!.flags

        assertEquals("buildDebugSnapshot must be strictly read-only", beforeFlags, afterFlags)
        assertTrue(snap.hasActiveEpisode)
        assertEquals("murder_mystery_closed_circle", snap.skeletonId)
        assertEquals("CLOSED_CIRCLE", snap.isolationMode)
        assertEquals("INVESTIGATION", snap.stage)
        assertTrue(snap.completed)
        assertEquals("FAIL", snap.resolvedOutcome)
        assertTrue("unlock_office_via_official" in snap.firedRuleIds)
        assertTrue(snap.counters.any { it.key == "clues_found" })
        assertTrue(snap.counters.any { it.key == "tension" })
        assertTrue(snap.castBindings.any { it.startsWith("insider ->") })
        assertTrue(snap.locationBindings.any { it.startsWith("hub_lounge ->") })
        assertTrue(snap.itemBindings.any { it.startsWith("office_key ->") })
        assertTrue(snap.factionBindings.any { it.startsWith("local_authority ->") })
        assertTrue("Unfired episode-owned scheduled events must be purged on END_EPISODE", snap.scheduledEvents.isEmpty())
        assertEquals("Pending messages must NOT be drained by read-only snapshot", 1, snap.pendingMessages.size)

        val formatted = snap.formatForDisplay()
        assertTrue(formatted.contains("=== EPISODE ==="))
        assertTrue(formatted.contains("=== FIRED RULES"))
        assertTrue(formatted.contains("=== COUNTERS"))
        assertTrue(formatted.contains("=== SLOT BINDINGS ==="))
        assertTrue(formatted.contains("=== UPCOMING SCHEDULED EVENTS"))
        assertTrue(formatted.contains("=== PENDING EPISODE MESSAGES"))
    }
}
