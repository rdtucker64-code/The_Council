package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.BuildingClass
import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.RoomGenerator
import com.dmgallery.campfire.dnd.SiteLayoutEngine
import com.dmgallery.campfire.dnd.TownLayoutType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairedDoorwayInvariantTest {

    private class InMemoryRoomMapDao : RoomMapDao {
        private val rows = LinkedHashMap<String, RoomMapEntity>()
        override suspend fun getById(id: String): RoomMapEntity? = rows[id]
        override suspend fun getForLocationFloor(campaignId: String, locationId: String, floorIndex: Int): RoomMapEntity? =
            rows.values.firstOrNull { it.campaignId == campaignId && it.locationId == locationId && it.floorIndex == floorIndex }
        override suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity> =
            rows.values.filter { it.campaignId == campaignId }
        override suspend fun save(roomMap: RoomMapEntity) { rows[roomMap.id] = roomMap }
        override suspend fun deleteForCampaign(campaignId: String) {
            rows.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    private fun assertStrictReciprocalPairs(label: String, mapsById: Map<String, ActiveRoomMapState>) {
        for ((mapId, room) in mapsById) {
            val doorExits = room.exits.filter {
                it.kind == MapExitKind.DOOR || it.kind == MapExitKind.DOOR_OPEN ||
                    it.kind == MapExitKind.STAIRS_UP || it.kind == MapExitKind.STAIRS_DOWN
            }
            // No two exits on the same map may collide on the same tile
            val coords = doorExits.map { GridPos(it.x, it.y) }
            assertEquals(
                "$label: duplicate exit coordinates on ${room.locationName} ($mapId)",
                coords.size,
                coords.toSet().size
            )

            for (exit in doorExits) {
                val dest = mapsById[exit.destMapId]
                assertNotNull("$label: missing destMap ${exit.destMapId} from ${room.locationName}", dest)
                dest!!
                assertTrue(
                    "$label: landing (${exit.destX},${exit.destY}) on ${dest.locationName} must be passable",
                    dest.grid.isPassable(exit.destX, exit.destY)
                )
                // The door immediately adjacent to our landing square MUST lead exclusively back to THIS room's exit!
                val adjacentDoors = dest.exits.filter { rev ->
                    rev.kind != MapExitKind.WINDOW &&
                        BattleMap.chebyshevDistance(rev.x, rev.y, exit.destX, exit.destY) <= 1
                }
                assertTrue(
                    "$label: no adjacent return door near (${exit.destX},${exit.destY}) on ${dest.locationName} (came from ${room.locationName})",
                    adjacentDoors.isNotEmpty()
                )
                val matchingReturn = adjacentDoors.firstOrNull { it.destMapId == mapId }
                assertNotNull(
                    "$label: door on ${room.locationName} (${exit.x},${exit.y}) -> ${dest.locationName} (${exit.destX},${exit.destY}) landed at a door pointing to ${adjacentDoors.map { it.label }} instead of ${room.locationName}!",
                    matchingReturn
                )
                assertTrue(
                    "$label: return door on ${dest.locationName} must land adjacent to original door (${exit.x},${exit.y}) on ${room.locationName}, got (${matchingReturn!!.destX},${matchingReturn.destY})",
                    BattleMap.chebyshevDistance(matchingReturn.destX, matchingReturn.destY, exit.x, exit.y) <= 1
                )
            }
        }
    }

    @Test
    fun allSiteLayoutEngineBuildingClassesHaveStrictlyPairedDoorways() {
        val sampleLocations = listOf(
            LocationEntity("loc_house", "c1", "L1", "Miller Cottage", baseDescription = "Small timber house"),
            LocationEntity("loc_tavern", "c1", "L2", "The Rusty Anchor Tavern", baseDescription = "Lively inn and taproom"),
            LocationEntity("loc_shop", "c1", "L3", "Ironforge Smithy", baseDescription = "Blacksmith shop and backroom"),
            LocationEntity("loc_manor", "c1", "L4", "Guildhall Manor", baseDescription = "Grand commercial guild hall"),
            LocationEntity("loc_crypt", "c1", "L5", "Sunken Crypt", baseDescription = "Dark dungeon vault")
        )
        for (loc in sampleLocations) {
            val site = SiteLayoutEngine.buildSiteSpec("c1", loc, CampaignSkin.defaultFantasy(), seed = 42L)
            val mapsById = site.spaces.associate { sp ->
                sp.spaceId to RoomGenerator.generateSpace(site, sp, seed = 42L, skin = CampaignSkin.defaultFantasy())
            }
            assertStrictReciprocalPairs(loc.name, mapsById)
        }
    }

    @Test
    fun allTownLayoutsHaveStrictlyPairedStreetAndBuildingDoors() {
        for (townType in TownLayoutType.entries) {
            val bundle = DndTownMapGenerator.generateTownBundle(
                campaignId = "c_town_${townType.name}",
                settlementLocationId = "loc_${townType.name}",
                townName = "Test ${townType.label}",
                townType = townType,
                seed = 77L
            )
            val allMaps = (listOf(bundle.townMap) + bundle.buildingFloors).associateBy { it.mapId }
            // Verify every town building door pairs 1-to-1 with its floor 0 street door
            val townDoors = bundle.townMap.exits.filter { it.kind == MapExitKind.DOOR }
            assertTrue("${townType.name} must have at least 4 enterable buildings", townDoors.size >= 4)
            for (door in townDoors) {
                val interior = allMaps[door.destMapId]
                assertNotNull("${townType.name} missing interior for ${door.label}", interior)
                val streetDoor = interior!!.exits.firstOrNull { it.destMapId == bundle.townMap.mapId && it.kind == MapExitKind.DOOR }
                assertNotNull("${townType.name} ${interior.locationName} missing return street door", streetDoor)
                assertTrue(
                    "${townType.name} entering ${door.label} must land adjacent to interior street door",
                    BattleMap.chebyshevDistance(door.destX, door.destY, streetDoor!!.x, streetDoor.y) <= 1
                )
                assertTrue(
                    "${townType.name} exiting ${door.label} must land adjacent to exterior town door",
                    BattleMap.chebyshevDistance(streetDoor.destX, streetDoor.destY, door.x, door.y) <= 1
                )
            }
        }
    }
}
