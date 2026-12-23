package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class TravelPlannerTest {

    private fun sampleWorld(): Pair<List<LocationEntity>, List<LocationEdgeEntity>> {
        val a = LocationEntity(
            id = "loc_a", campaignId = "c1", rosterId = "A", name = "Oakvale",
            baseDescription = "Starting village", worldX = 200, worldY = 500, terrain = "road", dangerLevel = 1, visited = true
        )
        val b = LocationEntity(
            id = "loc_b", campaignId = "c1", rosterId = "B", name = "Crossroads Inn",
            baseDescription = "Midway inn", worldX = 500, worldY = 200, terrain = "road", dangerLevel = 2, visited = false
        )
        val c = LocationEntity(
            id = "loc_c", campaignId = "c1", rosterId = "C", name = "Whispering Mill",
            baseDescription = "Forest outpost", worldX = 700, worldY = 400, terrain = "forest", dangerLevel = 2, visited = false
        )
        val d = LocationEntity(
            id = "loc_d", campaignId = "c1", rosterId = "D", name = "Blackfen Keep",
            baseDescription = "Swamp fortress", worldX = 850, worldY = 800, terrain = "swamp", dangerLevel = 4, visited = false
        )
        val edges = listOf(
            LocationEdgeEntity("e_ab", "c1", "loc_a", "loc_b", travelMinutes = 120),
            LocationEdgeEntity("e_bc", "c1", "loc_b", "loc_c", travelMinutes = 100),
            LocationEdgeEntity("e_cd", "c1", "loc_c", "loc_d", travelMinutes = 140)
        )
        return listOf(a, b, c, d) to edges
    }

    @Test
    fun diagonalOffRoadTravelComputesTerrainScaledFractionAndTracksBypassedNodes() {
        val (locs, edges) = sampleWorld()
        val roadPlan = TieredMapEngine.planTravel("loc_a", "loc_c", locs, edges, RouteKind.ROAD)
        assertNotNull(roadPlan)
        assertEquals(220, roadPlan!!.totalMinutes)
        assertEquals(2, roadPlan.legs.size)
        assertTrue(roadPlan.bypassedIds.isEmpty())

        val offRoadPlan = TieredMapEngine.planTravel("loc_a", "loc_c", locs, edges, RouteKind.OFF_ROAD)
        assertNotNull(offRoadPlan)
        // Shortest path sum = 220m, forest mult = 1.10 -> frac = 0.78 * 1.10 = 0.858 -> round(220 * 0.858) = 189
        val minBound = (roadPlan.totalMinutes * 0.65).roundToInt()
        val maxBound = (roadPlan.totalMinutes * 0.95).roundToInt()
        assertTrue(
            "Direct off-road (${offRoadPlan!!.totalMinutes}) must lie within [$minBound, $maxBound]",
            offRoadPlan.totalMinutes in minBound..maxBound
        )
        assertEquals(listOf("loc_b"), offRoadPlan.bypassedIds)
        // 189m > 180m -> splits into 2 interpolated sub-legs summing to 189m
        assertEquals(2, offRoadPlan.legs.size)
        assertEquals(offRoadPlan.totalMinutes, offRoadPlan.legs.sumOf { it.minutes })
        assertTrue(offRoadPlan.legs.all { it.isOffRoad && it.isSubLeg })
        assertEquals(0.2f, offRoadPlan.legs.first().fromX, 0.001f)
        assertEquals(0.7f, offRoadPlan.legs.last().toX, 0.001f)
    }

    @Test
    fun longDiagonalRoutePastMultipleNodesSplitsIntoSubLegsAndWorksEvenWhenRoadBlocked() {
        val (locs, edges) = sampleWorld()
        val blockedEdges = edges.map {
            if (it.id == "e_bc") it.copy(locked = true) else it
        }
        val blockedRoad = TieredMapEngine.planTravel("loc_a", "loc_d", locs, blockedEdges, RouteKind.ROAD)
        assertNull("Road route should be blocked when bridge/edge is locked", blockedRoad)

        // Direct diagonal travel STILL works to any known node!
        val offRoad = TieredMapEngine.planTravel("loc_a", "loc_d", locs, blockedEdges, RouteKind.OFF_ROAD)
        assertNotNull(offRoad)
        assertTrue(offRoad!!.totalMinutes >= 15)
        assertEquals(offRoad.totalMinutes, offRoad.legs.sumOf { it.minutes })
    }

    @Test
    fun completeTravelMarksOnlyDestinationVisitedLeavingBypassedUnvisited() = runBlocking {
        val (locs, edges) = sampleWorld()
        val storyDao = InMemoryStoryDao()
        storyDao.saveLocations(locs)
        storyDao.saveEdges(edges)
        storyDao.saveState(StoryStateEntity(campaignId = "c1", currentLocationId = "loc_a", flags = "{}"))
        val repo = StoryRepository(
            storyDao,
            InMemoryKbEntryDao(),
            InMemoryCampaignDao(),
            InMemoryCharacterDao(),
            InMemoryRelationDao()
        )

        val plan = TieredMapEngine.planTravel("loc_a", "loc_d", locs, edges, RouteKind.OFF_ROAD)!!
        assertEquals(listOf("loc_b", "loc_c"), plan.bypassedIds)

        TieredMapEngine.completeTravel(repo, "c1", "loc_d")

        val after = storyDao.getLocations("c1").associateBy { it.id }
        assertTrue(after.getValue("loc_d").visited)
        assertFalse("Bypassed node loc_b must remain unvisited", after.getValue("loc_b").visited)
        assertFalse("Bypassed node loc_c must remain unvisited", after.getValue("loc_c").visited)
        assertEquals("loc_d", storyDao.getState("c1")?.currentLocationId)
    }

    @Test
    fun ensureWorldCoordinatesAssignsDistinctNormalizedPositionsWhenZeroed() {
        val zeroLocs = listOf("a", "b", "c", "d", "e").mapIndexed { idx, id ->
            LocationEntity(id = id, campaignId = "c1", rosterId = "R$idx", name = "Node $id", baseDescription = "desc")
        }
        val edges = listOf(
            LocationEdgeEntity("e1", "c1", "a", "b", 30),
            LocationEdgeEntity("e2", "c1", "a", "c", 30)
        )
        val positioned = TieredMapEngine.ensureWorldCoordinates(zeroLocs, edges)
        assertTrue(positioned.all { it.worldX in 100..900 && it.worldY in 100..900 })
        assertEquals(5, positioned.map { "${it.worldX},${it.worldY}" }.toSet().size)
    }
}
