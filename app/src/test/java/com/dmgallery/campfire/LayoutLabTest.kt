package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.LayoutLab
import com.dmgallery.campfire.dnd.LayoutLabKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutLabTest {

    @Test
    fun everyLabCaseGeneratesPreviewWithFloorsAndLimits() {
        for (kind in LayoutLabKind.values()) {
            val sample = LayoutLab.generate(kind, seed = 7L)
            assertTrue("${kind.label} needs at least one floor", sample.floors.isNotEmpty())
            assertTrue("${kind.label} needs a limitation note", sample.limitation.isNotBlank())
            val preview = LayoutLab.preview(sample)
            assertTrue(preview.contains(kind.label))
            assertTrue(preview.contains("Limit:"))
            assertTrue(preview.contains("Furniture placed:"))
            for (floor in sample.floors) {
                assertTrue("${kind.label} grid must have rows", floor.grid.rows.isNotEmpty())
                assertTrue("${kind.label} must have an exit", floor.exits.isNotEmpty())
            }
        }
    }

    @Test
    fun longSkinnyHouseIsWiderThanTallAndTwoStoryHouseHasTwoSquareFloors() {
        val skinny = LayoutLab.generate(LayoutLabKind.LONG_SKINNY_HOUSE, 7L)
        assertEquals(1, skinny.floors.size)
        assertEquals(22, skinny.floors[0].grid.width)
        assertEquals(7, skinny.floors[0].grid.height)

        val twoStory = LayoutLab.generate(LayoutLabKind.TWO_STORY_SQUARE_HOUSE, 7L)
        assertEquals(2, twoStory.floors.size)
        assertTrue(twoStory.floors.all { it.grid.width == 11 && it.grid.height == 11 })
        assertTrue(twoStory.floors[0].exits.any { it.kind.name == "STAIRS_UP" })
        assertTrue(twoStory.floors[1].exits.any { it.kind.name == "STAIRS_DOWN" })
    }

    @Test
    fun customCampaignRemapsStairsBetweenSavedFloors() {
        val sample = LayoutLab.generate(
            LayoutLabKind.TWO_STORY_SQUARE_HOUSE,
            seed = 7L,
            campaignId = "c1",
            locationId = "lab_x"
        )
        assertEquals("c1_lab_x_f0", sample.floors[0].mapId)
        assertEquals("c1_lab_x_f1", sample.floors[1].mapId)
        val stairsUp = sample.floors[0].exits.first { it.kind.name == "STAIRS_UP" }
        assertEquals("c1_lab_x_f1", stairsUp.destMapId)
        assertEquals("lab_x", stairsUp.destLocationId)
    }
}
