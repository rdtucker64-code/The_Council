package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndRoomService
import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.RoomTemplateType
import com.dmgallery.campfire.dnd.TownLayoutType

/**
 * Exterior town layer for a closed-circle episode.
 * The episode's location slots stay the building's interior rooms. This creates one town location
 * next to the starting room, linked with a normal door so the room map can step outside and back.
 */
object EpisodeTownMap {
    const val LAYOUT_TYPE = "EPISODE_EXTERIOR_TOWN"
    const val LOCATION_ROSTER_ID = "episode_exterior_town"
    const val LOCATION_NAME = "Town"
    private const val EDGE_TRAVEL_MINUTES = 1

    fun isExteriorLocation(location: LocationEntity?): Boolean =
        location != null &&
            (location.layoutType == LAYOUT_TYPE || location.rosterId == LOCATION_ROSTER_ID)

    suspend fun ensureForClosedCircleEpisode(
        dao: StoryRepository,
        campaignId: String,
        hubLocationId: String,
        episodeLocationIds: Set<String> = emptySet()
    ): String? {
        if (hubLocationId.isBlank()) return null
        val locations = dao.getLocations(campaignId)
        val hubLoc = locations.firstOrNull { it.id == hubLocationId }
        if (hubLoc != null && hubLoc.parentId.isNotBlank()) {
            return null
        }
        val existingEdges = dao.getEdges(campaignId)
        val locsById = locations.associateBy { it.id }
        val connectedToRealWorld = existingEdges.any { edge ->
            val otherId = when {
                edge.fromId == hubLocationId -> edge.toId
                edge.toId == hubLocationId -> edge.fromId
                else -> ""
            }
            if (otherId.isBlank() || otherId == hubLocationId) {
                false
            } else {
                val other = locsById[otherId]
                val isEpisodeRoom = if (episodeLocationIds.isNotEmpty()) {
                    otherId in episodeLocationIds
                } else {
                    otherId.startsWith("ep_")
                }
                other != null && !isExteriorLocation(other) && !isEpisodeRoom
            }
        }
        if (connectedToRealWorld) {
            return null
        }

        val existing = locations.firstOrNull { isExteriorLocation(it) }
        val townId = existing?.id ?: "${campaignId}_episode_town"
        val hubName = hubLoc?.name ?: "Building"

        if (existing == null) {
            dao.saveLocation(
                LocationEntity(
                    id = townId,
                    campaignId = campaignId,
                    rosterId = LOCATION_ROSTER_ID,
                    name = LOCATION_NAME,
                    region = "Streets outside $hubName",
                    baseDescription = "A small town square and streets outside $hubName.",
                    visited = false,
                    layoutType = LAYOUT_TYPE
                )
            )
        }

        val edges = dao.getEdges(campaignId)
        if (edges.none { it.fromId == hubLocationId && it.toId == townId }) {
            dao.saveEdge(
                LocationEdgeEntity(
                    id = "${campaignId}_edge_${hubLocationId}_$townId",
                    campaignId = campaignId,
                    fromId = hubLocationId,
                    toId = townId,
                    travelMinutes = EDGE_TRAVEL_MINUTES,
                    locked = false,
                    hidden = false
                )
            )
        }
        if (edges.none { it.fromId == townId && it.toId == hubLocationId }) {
            dao.saveEdge(
                LocationEdgeEntity(
                    id = "${campaignId}_edge_${townId}_$hubLocationId",
                    campaignId = campaignId,
                    fromId = townId,
                    toId = hubLocationId,
                    travelMinutes = EDGE_TRAVEL_MINUTES,
                    locked = false,
                    hidden = false
                )
            )
        }
        return townId
    }

    suspend fun resolveOrCreateExteriorTownMap(
        campaignId: String,
        location: LocationEntity,
        storyRepository: StoryRepository,
        skin: CampaignSkin
    ): ActiveRoomMapState? {
        val townMapId = "town_${campaignId}_${location.id}"
        val existing = storyRepository.getRoomMap(townMapId)
            ?: storyRepository.getRoomMapForLocationFloor(campaignId, location.id, 0)
        if (existing != null) {
            ActiveRoomMapState.fromEntity(existing, location.name)?.let { return it }
        }

        val allLocs = storyRepository.getLocations(campaignId)
        val edges = storyRepository.getEdges(campaignId)
        val hubId = edges.firstOrNull { it.fromId == location.id && it.toId != location.id }?.toId
            ?: edges.firstOrNull { it.toId == location.id && it.fromId != location.id }?.fromId
            ?: allLocs.firstOrNull { !isExteriorLocation(it) }?.id
            ?: return null
        val hubName = allLocs.firstOrNull { it.id == hubId }?.name ?: "Building"

        val seed = DndRoomService.computeRoomSeed(campaignId, location.id, 0, RoomTemplateType.MARKETPLACE)
        val townType = TownLayoutType.infer(location.name, location.baseDescription, location.layoutType)
        val bundle = DndTownMapGenerator.generateTownBundle(
            campaignId = campaignId,
            settlementLocationId = location.id,
            townName = location.name,
            townType = townType,
            seed = seed,
            skin = skin,
            presentNpcs = emptyList(),
            townDescription = location.baseDescription
        )
        val anchorBuilding = bundle.buildings.firstOrNull()
        val entryExit = anchorBuilding?.let { bp ->
            MapExit(
                id = "${townMapId}_enter_building",
                kind = MapExitKind.DOOR,
                x = bp.doorPos.x,
                y = bp.doorPos.y,
                label = hubName,
                destLocationId = hubId,
                destMapId = "",
                sourceFloorIndex = 0
            )
        }
        val spawnX = anchorBuilding?.outsideDoorPos?.x ?: bundle.townMap.playerX
        val spawnY = anchorBuilding?.outsideDoorPos?.y ?: bundle.townMap.playerY
        val townMap = bundle.townMap.copy(
            mapId = townMapId,
            locationId = location.id,
            locationName = location.name,
            roomType = townType.roomTypeTag,
            seed = seed,
            grid = bundle.townMap.grid.copy(locationName = location.name),
            playerX = spawnX,
            playerY = spawnY,
            exits = listOfNotNull(entryExit)
        )
        storyRepository.saveRoomMap(townMap.toEntity())
        return townMap
    }
}
