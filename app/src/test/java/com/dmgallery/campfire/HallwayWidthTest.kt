package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.BuildingClass
import com.dmgallery.campfire.dnd.RoomArchetypes
import com.dmgallery.campfire.dnd.RoomGenerator
import com.dmgallery.campfire.dnd.SiteLayoutEngine
import com.dmgallery.campfire.dnd.SpaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HallwayWidthTest {

    @Test
    fun deterministicHallwayWidthsNeverVaryAcrossSeeds() {
        for (seed in 1L..100L) {
            assertEquals(2, RoomArchetypes.hallwayWidthFor(BuildingClass.RESIDENTIAL, isSecondary = false))
            assertEquals(2, RoomArchetypes.hallwayWidthFor(BuildingClass.RESIDENTIAL, isSecondary = true))

            assertEquals(3, RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_STANDARD, isSecondary = false))
            assertEquals(3, RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_STANDARD, isSecondary = true))

            assertEquals(4, RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_LARGE, isSecondary = false))
            assertEquals(3, RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_LARGE, isSecondary = true))

            assertEquals(3, RoomArchetypes.hallwayWidthFor(BuildingClass.DUNGEON, isSecondary = false))
            assertEquals(2, RoomArchetypes.hallwayWidthFor(BuildingClass.DUNGEON, isSecondary = true))
        }
    }

    @Test
    fun siteSpecsEnforceDeterministicHallwayInteriorWidthsAcross100Seeds() {
        val house = LocationEntity(id = "h1", campaignId = "c1", rosterId = "L1", name = "Miller's Cottage", baseDescription = "A small residential house")
        val tavern = LocationEntity(id = "t1", campaignId = "c1", rosterId = "L2", name = "Oak & Barrel Tavern", baseDescription = "A cozy roadside inn")
        val guildHall = LocationEntity(id = "g1", campaignId = "c1", rosterId = "L3", name = "Ironclad Guild Hall", baseDescription = "Grand guild headquarters and manor")

        for (seed in 1L..100L) {
            val houseSite = SiteLayoutEngine.buildSiteSpec("c1", house, CampaignSkin.defaultFantasy(), seed)
            assertEquals(BuildingClass.RESIDENTIAL, houseSite.buildingClass)
            houseSite.spaces.filter { it.kind == SpaceKind.HALLWAY }.forEach { hall ->
                assertEquals(2, hall.hallwayWidth)
                if (seed <= 10L) {
                    val map = RoomGenerator.generateSpace(houseSite, hall, seed)
                    // height = hallwayWidth + 2 perimeter walls = 4
                    assertEquals(4, map.grid.height)
                }
            }

            val tavernSite = SiteLayoutEngine.buildSiteSpec("c1", tavern, CampaignSkin.defaultFantasy(), seed)
            assertEquals(BuildingClass.COMMERCIAL_STANDARD, tavernSite.buildingClass)
            tavernSite.spaces.filter { it.kind == SpaceKind.HALLWAY }.forEach { hall ->
                assertEquals(3, hall.hallwayWidth)
                if (seed <= 10L) {
                    val map = RoomGenerator.generateSpace(tavernSite, hall, seed)
                    assertEquals(5, map.grid.height)
                }
            }

            val guildSite = SiteLayoutEngine.buildSiteSpec("c1", guildHall, CampaignSkin.defaultFantasy(), seed)
            assertEquals(BuildingClass.COMMERCIAL_LARGE, guildSite.buildingClass)
            val guildHalls = guildSite.spaces.filter { it.kind == SpaceKind.HALLWAY }
            assertTrue("Expected at least one main hall in guild hall", guildHalls.isNotEmpty())
            assertTrue("Expected primary hall width 4", guildHalls.any { it.hallwayWidth == 4 })
            guildHalls.filter { it.floorIndex > 0 }.forEach { sec ->
                assertEquals(3, sec.hallwayWidth)
            }
            if (seed <= 10L) {
                val mainHall = guildHalls.first { it.hallwayWidth == 4 }
                val map = RoomGenerator.generateSpace(guildSite, mainHall, seed)
                assertEquals(6, map.grid.height)
            }
        }
    }
}
