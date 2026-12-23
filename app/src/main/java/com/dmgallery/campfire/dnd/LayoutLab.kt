package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.ActiveRoomMapState
import com.dmgallery.campfire.CampaignSkin
import com.dmgallery.campfire.GridPos
import com.dmgallery.campfire.MapExit
import com.dmgallery.campfire.MapExitKind

enum class LayoutLabKind(val label: String, val limitation: String) {
    LONG_SKINNY_HOUSE(
        "Long Skinny House",
        "One 22x7 room box. No interior partitions; furniture only."
    ),
    TWO_STORY_SQUARE_HOUSE(
        "Two-Story Square House",
        "Two 11x11 open floors linked by stairs. The bottom floor has no interior walls or partitioned rooms."
    ),
    DUNGEON(
        "Dungeon",
        "DUNGEON_WEAVE carves connected chambers and corridors on one floor."
    ),
    SPACESHIP(
        "Spaceship",
        "One 15x9 warehouse box with the default fantasy furniture. No hull shape, airlocks, bridge, or corridors."
    ),
    SHOPPING_MALL(
        "Shopping Mall",
        "One 22x14 open marketplace box with stalls. No indoor concourse or separate shop units."
    )
}

data class LayoutLabSample(
    val kind: LayoutLabKind,
    val seed: Long,
    val floors: List<ActiveRoomMapState>,
    val limitation: String
)

object LayoutLab {

    fun generate(
        kind: LayoutLabKind,
        seed: Long,
        campaignId: String = "layout_lab",
        locationId: String = "lab_${kind.name.lowercase()}"
    ): LayoutLabSample {
        val locId = locationId
        val baseSeed = seed xor (kind.ordinal.toLong() * 7919L)
        val skin = CampaignSkin.defaultFantasy()
        val floors: List<ActiveRoomMapState> = when (kind) {
            LayoutLabKind.LONG_SKINNY_HOUSE -> listOf(
                DndRoomService.generateRoomLayout(
                    mapId = "${campaignId}_${locId}_f0",
                    campaignId = campaignId,
                    locationId = locId,
                    locationName = "Long Skinny House",
                    roomType = RoomTemplateType.BEDROOM,
                    width = 22,
                    height = 7,
                    seed = baseSeed,
                    skin = skin,
                    doorOverridePositions = listOf(
                        GridPos(11, 6) to door("lab_long_house_door", 11, 6, "Front Door")
                    )
                )
            )
            LayoutLabKind.TWO_STORY_SQUARE_HOUSE -> {
                val w = 11
                val h = 11
                val stairsX = w - 2
                val stairsY = 2
                val floor0Id = "${campaignId}_${locId}_f0"
                val floor1Id = "${campaignId}_${locId}_f1"
                val floor0 = DndRoomService.generateRoomLayout(
                    mapId = floor0Id,
                    campaignId = campaignId,
                    locationId = locId,
                    locationName = "Square House - Ground Floor",
                    roomType = RoomTemplateType.BEDROOM,
                    width = w,
                    height = h,
                    seed = baseSeed,
                    skin = skin,
                    extraExits = listOf(
                        MapExit(
                            id = "lab_square_house_stairs_up",
                            kind = MapExitKind.STAIRS_UP,
                            x = stairsX,
                            y = stairsY,
                            label = "Stairs Up",
                            destLocationId = locId,
                            destMapId = floor1Id,
                            destX = stairsX,
                            destY = stairsY,
                            sourceFloorIndex = 0
                        )
                    ),
                    doorOverridePositions = listOf(
                        GridPos(w / 2, h - 1) to door("lab_square_house_door", w / 2, h - 1, "Front Door")
                    )
                )
                val floor1 = DndRoomService.generateRoomLayout(
                    mapId = floor1Id,
                    campaignId = campaignId,
                    locationId = locId,
                    locationName = "Square House - Upper Floor",
                    floorIndex = 1,
                    roomType = RoomTemplateType.BEDROOM,
                    width = w,
                    height = h,
                    seed = baseSeed + 97L,
                    skin = skin,
                    extraExits = listOf(
                        MapExit(
                            id = "lab_square_house_stairs_down",
                            kind = MapExitKind.STAIRS_DOWN,
                            x = stairsX,
                            y = stairsY,
                            label = "Stairs Down",
                            destLocationId = locId,
                            destMapId = floor0Id,
                            destX = stairsX,
                            destY = stairsY,
                            sourceFloorIndex = 1
                        )
                    ),
                    doorOverridePositions = listOf(
                        GridPos(w / 2, h - 1) to door("lab_square_house_balcony", w / 2, h - 1, "Balcony Door")
                    )
                )
                listOf(floor0, floor1)
            }
            LayoutLabKind.DUNGEON -> listOf(
                DndRoomService.generateRoomLayout(
                    mapId = "${campaignId}_${locId}_f0",
                    campaignId = campaignId,
                    locationId = locId,
                    locationName = "Dungeon",
                    roomType = RoomTemplateType.DUNGEON_WEAVE,
                    width = 15,
                    height = 13,
                    seed = baseSeed,
                    skin = skin,
                    doorOverridePositions = listOf(
                        GridPos(7, 12) to door("lab_dungeon_entrance", 7, 12, "Dungeon Entrance")
                    )
                )
            )
            LayoutLabKind.SPACESHIP -> listOf(
                DndRoomService.generateRoomLayout(
                    mapId = "${campaignId}_${locId}_f0",
                    campaignId = campaignId,
                    locationId = locId,
                    locationName = "Spaceship",
                    roomType = RoomTemplateType.WAREHOUSE,
                    width = 15,
                    height = 9,
                    seed = baseSeed,
                    skin = skin,
                    doorOverridePositions = listOf(
                        GridPos(7, 8) to door("lab_spaceship_airlock", 7, 8, "Airlock")
                    )
                )
            )
            LayoutLabKind.SHOPPING_MALL -> listOf(
                DndRoomService.generateRoomLayout(
                    mapId = "${campaignId}_${locId}_f0",
                    campaignId = campaignId,
                    locationId = locId,
                    locationName = "Shopping Mall",
                    roomType = RoomTemplateType.MARKETPLACE,
                    width = 22,
                    height = 14,
                    seed = baseSeed,
                    skin = skin,
                    doorOverridePositions = listOf(
                        GridPos(11, 13) to door("lab_mall_entrance", 11, 13, "Main Entrance")
                    )
                )
            )
        }
        return LayoutLabSample(
            kind = kind,
            seed = seed,
            floors = floors,
            limitation = kind.limitation
        )
    }

    private fun door(id: String, x: Int, y: Int, label: String): MapExit =
        MapExit(
            id = id,
            kind = MapExitKind.DOOR,
            x = x,
            y = y,
            label = label,
            sourceFloorIndex = 0
        )

    fun preview(sample: LayoutLabSample): String = buildString {
        append("Case: ${sample.kind.label}  |  Seed: ${sample.seed}\n")
        append("Limit: ${sample.limitation}\n")
        sample.floors.forEachIndexed { idx, map ->
            append("\nFloor ${idx + 1} - ${map.locationName} (${map.grid.width}x${map.grid.height} tiles, ${map.roomType})\n")
            val rows = map.grid.rows.map { it.toCharArray() }
            for (exit in map.exits) {
                if (exit.y in rows.indices && exit.x in rows[exit.y].indices) {
                    rows[exit.y][exit.x] = when (exit.kind) {
                        MapExitKind.STAIRS_UP -> '<'
                        MapExitKind.STAIRS_DOWN -> '>'
                        MapExitKind.WINDOW -> ':'
                        else -> '+'
                    }
                }
            }
            append(rows.joinToString("\n") { String(it) })
            append("\n")
            append("Exits: ")
            if (map.exits.isEmpty()) {
                append("none")
            } else {
                append(map.exits.joinToString(", ") { "${it.label} (${it.x},${it.y})" })
            }
            append("\nFurniture placed: ${map.grid.objects.size}\n")
        }
        append("\nLegend: # wall  . floor  + door  < stairs up  > stairs down  : window")
    }
}
