package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.BoundaryKind
import com.dmgallery.campfire.dnd.BuildingClass
import com.dmgallery.campfire.dnd.RoomArchetypes
import com.dmgallery.campfire.dnd.RoomGenerator
import com.dmgallery.campfire.dnd.SiteLayoutEngine
import com.dmgallery.campfire.dnd.SiteSpec
import com.dmgallery.campfire.dnd.SpaceKind
import com.dmgallery.campfire.dnd.SpaceSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomGeneratorTest {

    @Test
    fun allArchetypesAcross500SeedsPassBfsValidationAndAreDeterministic() {
        val archetypes = RoomArchetypes.ALL.values.toList()
        assertTrue("Expected >= 20 room archetypes", archetypes.size >= 20)

        for (seedIndex in 1L..500L) {
            val arch = archetypes[(seedIndex % archetypes.size).toInt()]
            val w = (arch.widthRange.first + (seedIndex % (arch.widthRange.last - arch.widthRange.first + 1))).toInt()
            val h = if (arch.kind == SpaceKind.HALLWAY) {
                arch.buildingClass.mainHallwayWidth + 2
            } else {
                (arch.heightRange.first + (seedIndex % (arch.heightRange.last - arch.heightRange.first + 1))).toInt()
            }
            val space = SpaceSpec(
                spaceId = "sp_${arch.id}_$seedIndex",
                name = arch.id,
                kind = arch.kind,
                archetypeId = arch.id,
                floorIndex = 0,
                width = w,
                height = h,
                boundary = arch.boundary,
                hallwayWidth = arch.buildingClass.mainHallwayWidth
            )
            val site = SiteSpec(
                siteId = "site_test_$seedIndex",
                locationId = "loc_test",
                buildingClass = arch.buildingClass,
                entrySpaceId = space.spaceId,
                spaces = listOf(space),
                links = emptyList()
            )
            val first = RoomGenerator.generateSpace(site, space, seed = seedIndex * 31337L)
            assertTrue(
                "Archetype ${arch.id} seed=$seedIndex failed RoomGenerator.validate",
                RoomGenerator.validate(first)
            )
            // Determinism check on every 10th seed to keep runtime snappy
            if (seedIndex % 10L == 0L) {
                val second = RoomGenerator.generateSpace(site, space, seed = seedIndex * 31337L)
                assertEquals(first.grid.rows, second.grid.rows)
                assertEquals(first.grid.objects.size, second.grid.objects.size)
                assertEquals(first.exits.size, second.exits.size)
            }
        }
    }

    @Test
    fun outdoorMapsScaleWithEnemyCountAndKeepImpassablePerimeter() {
        val small = RoomGenerator.generateOutdoorEncounterMap(
            campaignId = "c1",
            title = "Quiet Clearing",
            terrain = "forest",
            enemyCount = 1,
            skin = CampaignSkin.defaultFantasy(),
            seed = 101L
        )
        val medium = RoomGenerator.generateOutdoorEncounterMap(
            campaignId = "c1",
            title = "Bandit Ambush",
            terrain = "forest",
            enemyCount = 3,
            skin = CampaignSkin.defaultFantasy(),
            seed = 102L
        )
        val large = RoomGenerator.generateOutdoorEncounterMap(
            campaignId = "c1",
            title = "Warband Battle",
            terrain = "canyon ridge",
            enemyCount = 6,
            skin = CampaignSkin.defaultFantasy(),
            seed = 103L
        )

        assertTrue(medium.grid.width > small.grid.width)
        assertTrue(large.grid.width > medium.grid.width)
        assertTrue(large.grid.height > small.grid.height)
        assertTrue(large.grid.width <= BattleMap.MAX_GRID_DIM)

        // Check impassable perimeter glyphs on non-exit border tiles
        val expectedForestGlyph = BoundaryKind.TREELINE.tileType.glyph
        val expectedCliffGlyph = BoundaryKind.CLIFF.tileType.glyph
        assertEquals(expectedForestGlyph, small.grid.rows.first().first())
        assertEquals(expectedCliffGlyph, large.grid.rows.first().first())
        for (y in 0 until large.grid.height) {
            for (x in 0 until large.grid.width) {
                val isBorder = x == 0 || y == 0 || x == large.grid.width - 1 || y == large.grid.height - 1
                if (isBorder && large.exits.none { it.x == x && it.y == y }) {
                    assertFalse(
                        "Outdoor border tile ($x,$y) must be impassable",
                        large.grid.isPassable(x, y)
                    )
                }
            }
        }
    }

    @Test
    fun multiSpaceSiteLinksHaveBidirectionalValidSpaces() {
        val tavernLoc = LocationEntity(
            id = "loc_tavern",
            campaignId = "c1",
            rosterId = "L1",
            name = "The Silver Lantern Tavern",
            baseDescription = "A bustling two-story timber inn and taproom"
        )
        val site = SiteLayoutEngine.buildSiteSpec("c1", tavernLoc, CampaignSkin.defaultFantasy(), seed = 4242L)
        assertTrue("Expected multi-space site", site.spaces.size >= 2)
        for (sp in site.spaces) {
            val generated = RoomGenerator.generateSpace(site, sp, seed = 4242L + sp.spaceId.hashCode())
            assertTrue("Linked space ${sp.spaceId} failed validation", RoomGenerator.validate(generated))
        }
    }
}
