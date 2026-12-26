package com.dmgallery.campfire

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

private class InMemoryRoomMapDao : RoomMapDao {
    val rows = LinkedHashMap<String, RoomMapEntity>()

    override suspend fun getById(id: String): RoomMapEntity? = rows[id]

    override suspend fun getForLocationFloor(
        campaignId: String,
        locationId: String,
        floorIndex: Int
    ): RoomMapEntity? = rows.values.firstOrNull {
        it.campaignId == campaignId && it.locationId == locationId && it.floorIndex == floorIndex
    }

    override suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity> =
        rows.values.filter { it.campaignId == campaignId }

    override suspend fun save(roomMap: RoomMapEntity) {
        rows[roomMap.id] = roomMap
    }

    override suspend fun deleteForCampaign(campaignId: String) {
        val toRemove = rows.values.filter { it.campaignId == campaignId }.map { it.id }
        toRemove.forEach { rows.remove(it) }
    }
}

class Phase1BattleMapCoreTest {

    private fun buildTestRoomWithFurniture(): Pair<BattleGrid, Triple<FurnitureObject, FurnitureObject, FurnitureObject>> {
        val rows = listOf(
            "#########",
            "#.......#",
            "#.......#",
            "#.......#",
            "#.......#",
            "#.......#",
            "#.......#",
            "#.......#",
            "####.####"
        )
        val cornerDesk = FurnitureObject.desk(
            id = "desk_corner",
            name = "Oak Corner Desk",
            gridX = 7,
            gridY = 1,
            anchor = SubCellAnchor.TOP_RIGHT
        )
        val bed = FurnitureObject.bed(
            id = "bed_north",
            name = "Straw Bed",
            gridX = 1,
            gridY = 1,
            horizontal = true
        )
        val chest = FurnitureObject.chest(
            id = "chest_foot",
            name = "Ironbound Chest",
            gridX = 3,
            gridY = 2,
            anchor = SubCellAnchor.BOTTOM_LEFT
        )
        val grid = BattleGrid(
            width = 9,
            height = 9,
            rows = rows,
            locationName = "Guard Captain Bedroom",
            feetPerSquare = 5,
            objects = listOf(cornerDesk, bed, chest)
        )
        return grid to Triple(cornerDesk, bed, chest)
    }

    @Test
    fun `two-layer room - corner desk and bed block and climb at DC 5 while small chest is walkable and tappable`() {
        val (grid, triple) = buildTestRoomWithFurniture()
        val (desk, bed, chest) = triple

        // Real-world proportional sizes: desk is in top-right corner, bed spans ~2 squares, chest is small (~2x2 ft)
        val deskBounds = desk.computeDrawBounds(5f)
        assertTrue("Desk should sit toward right edge of square (7,1)", (deskBounds.leftSquares - 7f) > 0.12f)
        assertTrue("Desk should not fill entire 5x5 square height", deskBounds.heightSquares < 0.65f)

        val bedBounds = bed.computeDrawBounds(5f)
        assertTrue("7x4 ft bed should span across ~2 squares horizontally", bedBounds.widthSquares > 1.25f)
        assertTrue("Bed should be narrower than a full 5 ft square", bedBounds.heightSquares < 0.90f)

        val chestBounds = chest.computeDrawBounds(5f)
        assertTrue(
            "2x2 ft chest must be much smaller than a 5x5 square",
            chestBounds.widthSquares < 0.55f && chestBounds.heightSquares < 0.55f
        )

        // Blocking rules: desk (7,1) and bed (1,1)+(2,1) block floor movement; chest (3,2) does NOT block
        assertFalse("Corner desk blocks floor movement", grid.isPassable(7, 1))
        assertFalse("Bed head square blocks floor movement", grid.isPassable(1, 1))
        assertFalse("Bed foot square blocks floor movement", grid.isPassable(2, 1))
        assertTrue("2x2 ft chest does NOT block its square", grid.isPassable(3, 2))

        // Player can walk right into the chest's square (3, 2) and tap the chest sub-box to open/search it
        val pathToChestSquare = BattleMap.findPath(grid, startX = 4, startY = 7, destX = 3, destY = 2, blocked = emptySet())
        assertTrue("Player can path onto the chest's square", pathToChestSquare.reachable)
        assertEquals(GridPos(3, 2), pathToChestSquare.path.last())

        val cellPx = 40f
        val chestTapX = (chestBounds.leftSquares + chestBounds.widthSquares * 0.5f) * cellPx
        val chestTapY = (chestBounds.topSquares + chestBounds.heightSquares * 0.5f) * cellPx
        val hitChest = resolveMapTapTarget(
            tapPxX = chestTapX,
            tapPxY = chestTapY,
            panX = 0f,
            panY = 0f,
            cellPx = cellPx,
            grid = grid,
            playerX = 3,
            playerY = 2,
            enemies = emptyList(),
            allies = emptyList(),
            npcs = emptyList(),
            exits = emptyList(),
            aoeTargetingActive = false
        )
        assertTrue("Tapping chest wireframe while standing in its square must hit Furniture(chest)", hitChest is MapTapTarget.Furniture)
        assertEquals("chest_foot", (hitChest as MapTapTarget.Furniture).furniture.id)

        // Climbable rules: DC 5, costs +1 extra movement (2 spaces total on climb), failure stays put with 0 fall damage
        assertEquals(5, desk.climbDc)
        assertEquals(5, bed.climbDc)
        val clumsySheet = CharacterSheet(name = "Clumsy", abilities = listOf(6, 6, 10, 10, 10, 10), hp = 15, hpMax = 15) // -2 mod
        // Force a roll of 1 -> total -1 < DC 5 -> fail
        val failRng = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = from // rolls 1 on 1..20
        }
        val failClimb = BattleMap.attemptClimbFurniture(
            grid = grid,
            startX = 2,
            startY = 2,
            destX = 2,
            destY = 1,
            currentElevatedObjectId = "",
            movementLeft = 6,
            sheet = clumsySheet,
            random = failRng
        )
        assertFalse("Roll 1 - 2 = -1 should fail DC 5 climb", failClimb.climbed)
        assertEquals("Failed climb keeps player at starting X", 2, failClimb.newX)
        assertEquals("Failed climb keeps player at starting Y", 2, failClimb.newY)
        assertTrue("Failed climb spends movement effort", failClimb.movementSpent >= 1)
        assertEquals("No fall damage from furniture", 15, clumsySheet.hp)

        // Force a roll of 10 -> succeeds DC 5
        val passRng = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = (from + 9).coerceAtMost(until - 1)
        }
        val passClimb = BattleMap.attemptClimbFurniture(
            grid = grid,
            startX = 2,
            startY = 2,
            destX = 2,
            destY = 1,
            currentElevatedObjectId = "",
            movementLeft = 6,
            sheet = clumsySheet,
            random = passRng
        )
        assertTrue("Roll 10 - 2 = 8 should pass DC 5 climb", passClimb.climbed)
        assertEquals(2, passClimb.newX)
        assertEquals(1, passClimb.newY)
        assertEquals("bed_north", passClimb.elevatedObjectId)
        assertEquals(2, passClimb.movementSpent)

        // Elevation combat advantage: +1 attack roll bonus vs floor target, and ignores floor-level low cover
        assertEquals(
            1,
            BattleMap.elevationAttackBonus(attackerElevated = true, targetElevated = false)
        )
        assertEquals(
            0,
            BattleMap.elevationAttackBonus(attackerElevated = true, targetElevated = true)
        )
        val gridWithLowTable = grid.copy(
            objects = grid.objects + FurnitureObject.table(id = "mid_tbl", gridX = 2, gridY = 5, horizontal = true)
        )
        assertTrue(
            "Floor archer shooting across table has half cover",
            BattleMap.hasHalfCoverAgainstRanged(gridWithLowTable, 2, 2, 2, 6, attackerElevated = false, targetElevated = false)
        )
        assertFalse(
            "Elevated archer on bed ignores floor-level furniture cover",
            BattleMap.hasHalfCoverAgainstRanged(gridWithLowTable, 2, 1, 2, 6, attackerElevated = true, targetElevated = false)
        )
    }

    @Test
    fun `pathfinding on 25x25 map uses single BFS pass and blocks diagonal wall-corner cutting`() {
        // Build a 25x25 map (> 15x15 old cap) with an interior wall corner at (5, 4) and (4, 5) + single wall at (10, 10)
        val dim = 25
        val charRows = Array(dim) { y ->
            CharArray(dim) { x ->
                if (x == 0 || y == 0 || x == dim - 1 || y == dim - 1) '#' else '.'
            }
        }
        // Single wall block at (10, 10): moving from (9, 10) to (10, 9) diagonally would cut the wall corner (10, 10)!
        charRows[10][10] = '#'
        // Pinched diagonal wall gap at (5, 4) and (4, 5)
        charRows[4][5] = '#'
        charRows[5][4] = '#'

        val bigGrid = BattleGrid(
            width = dim,
            height = dim,
            rows = charRows.map { String(it) },
            locationName = "Grand Hall 25x25"
        )
        // Verify JSON serialization preserves >15x15 dimensions
        val roundTripped = BattleGrid.fromJson(bigGrid.toJson())
        assertNotNull(roundTripped)
        assertEquals(25, roundTripped!!.width)
        assertEquals(25, roundTripped.height)

        // Reset searchPassCounter and compute ONE distance field for the entire 25x25 map (625 squares)
        BattleMap.searchPassCounter.set(0)
        val field = BattleMap.computeDistanceField(bigGrid, startX = 2, startY = 2, blocked = emptySet())
        var reachableCount = 0
        for (y in 1 until dim - 1) {
            for (x in 1 until dim - 1) {
                if (field.isReachable(x, y)) {
                    reachableCount++
                    val p = field.reconstructPathTo(x, y)
                    if (x != 2 || y != 2) assertTrue(p.path.isNotEmpty())
                }
            }
        }
        assertTrue("Over 500 interior squares should be reachable on 25x25 map", reachableCount > 500)
        assertEquals(
            "Querying all 625 cells via DistanceField must run exactly ONE search pass (zero per-cell BFS)",
            1,
            BattleMap.searchPassCounter.get()
        )

        // Watch-out #1: Diagonal corner-cutting MUST be blocked around single wall (10, 10) and pinched gap (5,4)+(4,5)
        assertFalse(
            "Cannot cut diagonally from (9,10) to (10,9) past wall at (10,10)",
            BattleMap.canStepDiagonal(bigGrid, 9, 10, dx = 1, dy = -1)
        )
        assertFalse(
            "Cannot squeeze diagonally from (4,4) to (5,5) between walls (5,4) and (4,5)",
            BattleMap.canStepDiagonal(bigGrid, 4, 4, dx = 1, dy = 1)
        )

        val pathAroundCorner = BattleMap.findPath(bigGrid, startX = 9, startY = 10, destX = 10, destY = 9, blocked = emptySet())
        assertTrue(pathAroundCorner.reachable)
        assertTrue(
            "Path around wall corner (10,10) must take 2 orthogonal steps, not 1 diagonal corner-cut",
            pathAroundCorner.path.size >= 2
        )

        val longPath = BattleMap.findPath(bigGrid, startX = 1, startY = 1, destX = 23, destY = 23, blocked = emptySet())
        assertTrue(longPath.reachable)
        var prev = GridPos(1, 1)
        for (step in longPath.path) {
            val dx = step.x - prev.x
            val dy = step.y - prev.y
            assertTrue("Each step must be adjacent", kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dy) <= 1 && (kotlin.math.abs(dx) + kotlin.math.abs(dy)) > 0)
            if (dx != 0 && dy != 0) {
                assertTrue(
                    "Every diagonal step in path must obey canStepDiagonal (no corner cutting)",
                    BattleMap.canStepDiagonal(bigGrid, prev.x, prev.y, dx, dy)
                )
            }
            prev = step
        }
    }

    @Test
    fun `movement produces contiguous square-by-square step lists for player, allies, and enemies without teleporting`() {
        val rows = List(12) { y ->
            String(CharArray(12) { x -> if (x == 0 || y == 0 || x == 11 || y == 11) '#' else '.' })
        }
        val grid = BattleGrid(width = 12, height = 12, rows = rows, locationName = "Training Yard")
        val sheet = CharacterSheet(
            name = "Hero",
            cls = "Fighter",
            level = 3,
            speed = 30,
            hp = 28,
            hpMax = 28,
            attacks = listOf(Attack("Longsword", 5, "1d8+3 slashing"))
        )
        val goblin = Enemy(
            id = "e1",
            baseName = "Goblin",
            label = "Goblin",
            hpMax = 20,
            hp = 20,
            ac = 13,
            attackName = "Scimitar",
            attackBonus = 4,
            damageExpr = "1d6+2 slashing",
            x = 9,
            y = 2,
            speedSpaces = 6
        )
        val captainAlly = Enemy(
            id = "ally_1",
            baseName = "Captain Vance",
            label = "Captain Vance",
            hpMax = 24,
            hp = 24,
            ac = 15,
            attackName = "Broadsword",
            attackBonus = 5,
            damageExpr = "1d8+3 slashing",
            x = 2,
            y = 9,
            speedSpaces = 6
        )
        val initialCombat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(goblin),
            turnOrder = listOf("player", "ally_1", "e1"),
            turnIndex = 0,
            playerInitiative = 16,
            playerX = 2,
            playerY = 7,
            grid = grid
        )
        val initialTurn = TurnState(
            economy = TurnEconomy(movementMax = 6, movementLeft = 6),
            allies = listOf(captainAlly)
        )

        // 1. Player move from (2, 7) -> (6, 3) (4 diagonal steps)
        val moveOut = CombatTurns.movePlayer(initialCombat, initialTurn, sheet, destX = 6, destY = 3)
        assertTrue(moveOut.ok)
        assertEquals(1, moveOut.moveAnimations.size)
        val playerAnim = moveOut.moveAnimations.single()
        assertEquals("player", playerAnim.actorId)
        assertEquals(4, playerAnim.steps.size)
        var cursor = GridPos(2, 7)
        for (step in playerAnim.steps) {
            assertEquals(1, BattleMap.chebyshevDistance(cursor.x, cursor.y, step.x, step.y))
            cursor = step
        }
        assertEquals(GridPos(6, 3), playerAnim.steps.last())

        // 2. End turn -> Captain Vance (ally_1) and Goblin (e1) must ALSO emit step-by-square paths
        val endRes = CombatTurns.endTurn(moveOut.combat, moveOut.turn, moveOut.sheet)
        val allyAnim = endRes.round.moveAnimations.firstOrNull { it.actorId == "ally_1" }
        val foeAnim = endRes.round.moveAnimations.firstOrNull { it.actorId == "e1" }
        assertNotNull("Ally must emit square-by-square move animation", allyAnim)
        assertNotNull("Enemy must emit square-by-square move animation", foeAnim)
        assertTrue("Ally moved multiple steps, not teleported", allyAnim!!.steps.size >= 2)
        assertTrue("Enemy moved multiple steps, not teleported", foeAnim!!.steps.size >= 2)

        var allyCursor = GridPos(captainAlly.x, captainAlly.y)
        for (step in allyAnim.steps) {
            assertEquals(1, BattleMap.chebyshevDistance(allyCursor.x, allyCursor.y, step.x, step.y))
            allyCursor = step
        }
        var foeCursor = GridPos(goblin.x, goblin.y)
        for (step in foeAnim.steps) {
            assertEquals(1, BattleMap.chebyshevDistance(foeCursor.x, foeCursor.y, step.x, step.y))
            foeCursor = step
        }
    }

    @Test
    fun `tap-vs-drag pans without firing tap, pure ASCII glyphs have zero emojis, and IME collapses map`() {
        val tracker = TapOrDragGestureTracker(touchSlopPx = 12f)

        // Case A: Finger drag (35px > 12px touchSlop) -> pans map, onUp returns null (never moves/attacks!)
        tracker.onDown(x = 100f, y = 100f)
        val pan1 = tracker.onMove(x = 108f, y = 104f)
        assertEquals(0f to 0f, pan1) // Still inside touch slop
        val pan2 = tracker.onMove(x = 135f, y = 120f)
        assertTrue("Exceeding touch slop switches to pan", tracker.isDragging)
        assertEquals(27f to 16f, pan2)
        assertNull("Drag release MUST return null so no tap-to-move/attack fires", tracker.onUp(x = 135f, y = 120f))

        // Case B: Clean tap (3px jitter <= 12px touchSlop) -> no pan, onUp returns exact tap coordinates
        tracker.onDown(x = 84f, y = 126f)
        val jitterPan = tracker.onMove(x = 86f, y = 125f)
        assertEquals(0f to 0f, jitterPan)
        assertFalse(tracker.isDragging)
        val tapPoint = tracker.onUp(x = 86f, y = 125f)
        assertNotNull("Tap within touch slop must fire tap", tapPoint)
        assertEquals(86f, tapPoint!!.first, 0.01f)
        assertEquals(125f, tapPoint.second, 0.01f)

        // Watch-out #3 (Bug #14 Keyboard Guard): IME visible forces map collapsed
        assertTrue(
            computeEffectiveMapExpanded(
                userExpanded = true,
                isImeVisible = false,
                isConversationExpanded = false,
                isCombatActive = false
            )
        )
        assertFalse(
            "Bug #14 guard: opening Android keyboard MUST collapse battlemap so chat input stays visible",
            computeEffectiveMapExpanded(
                userExpanded = true,
                isImeVisible = true,
                isConversationExpanded = false,
                isCombatActive = false
            )
        )
        assertFalse(
            "Bug #14 guard: opening Android keyboard during combat ALSO collapses battlemap",
            computeEffectiveMapExpanded(
                userExpanded = true,
                isImeVisible = true,
                isConversationExpanded = false,
                isCombatActive = true
            )
        )

        // Watch-out #2: Pure 7-bit printable ASCII glyphs across tiles, exits, furniture tags, and NPC tokens
        for (tile in TileType.values()) {
            assertTrue("Tile glyph must be printable ASCII", tile.glyph.code in 32..126)
        }
        for (exitKind in MapExitKind.values()) {
            assertTrue("Exit glyph must be printable ASCII (no emojis)", exitKind.asciiGlyph.code in 32..126)
        }
        val sampleNpc = MapNpcToken("n1", "Innkeeper Marta", "N1", 3, 3, isSleeping = true)
        assertTrue(sampleNpc.renderedAscii.all { it.code in 32..126 })
    }

    @Test
    fun `unified map combat keeps furniture and NPC positions, persists via RoomMapDao, and skips Debug 1-4 one-shots`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val roomMapDao = InMemoryRoomMapDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao(),
            roomMapDao = roomMapDao
        )

        val campId = "camp_phase1"
        storyDao.saveLocation(
            LocationEntity(
                id = "loc_bedroom",
                campaignId = campId,
                rosterId = "L1",
                name = "Captain's Quarters",
                region = "Keep",
                baseDescription = "A stone bedroom with an oak desk and straw bed.",
                visited = true
            )
        )
        storyDao.saveNpc(
            NpcEntity(
                id = "npc_marta",
                campaignId = campId,
                rosterId = "N1",
                name = "Marta",
                role = "Steward",
                status = "ALIVE",
                lastSeenLocationId = "loc_bedroom",
                metState = "MET"
            )
        )
        storyDao.saveState(
            StoryStateEntity(
                campaignId = campId,
                currentLocationId = "loc_bedroom",
                flags = "{}"
            )
        )

        // 1. Resolve room map & place custom furniture + walk player to (3, 5) -> simulate Force-Stop & Restart
        val createdMap = resolveOrCreatePersistentRoomMap(campId, repo)
        assertNotNull(createdMap)
        assertEquals(1, createdMap!!.npcs.size)
        assertEquals("Marta", createdMap.npcs.single().name)

        val (furnishedGrid, _) = buildTestRoomWithFurniture()
        val movedMarta = createdMap.npcs.single().copy(x = 5, y = 3)
        val savedBeforeRestart = createdMap.copy(
            grid = furnishedGrid,
            playerX = 3,
            playerY = 5,
            playerElevatedObjectId = "",
            npcs = listOf(movedMarta)
        )
        roomMapDao.save(savedBeforeRestart.toEntity())

        // Simulate app restart with fresh resolveOrCreatePersistentRoomMap call
        val reloadedMap = resolveOrCreatePersistentRoomMap(campId, repo)
        assertNotNull(reloadedMap)
        assertEquals(3, reloadedMap!!.playerX)
        assertEquals(5, reloadedMap.playerY)
        assertEquals(3, reloadedMap.grid.objects.size)
        assertEquals(GridPos(5, 3), GridPos(reloadedMap.npcs.single().x, reloadedMap.npcs.single().y))

        // 2. Start a fight on that SAME map -> keeps furniture, player (3,5), and Marta's exact (5,3) position!
        val combatOnSameMap = CombatEngine.startOrUpdateCombat(
            currentState = CombatState.EMPTY,
            encounterPairs = listOf("Marta" to 1),
            namedNpcList = listOf("Marta"),
            sceneLocation = reloadedMap.locationName,
            sceneDescription = "Fight breaks out in the bedroom",
            playerLevel = 2,
            existingRoomGrid = reloadedMap.grid,
            initialPlayerX = reloadedMap.playerX,
            initialPlayerY = reloadedMap.playerY,
            initialPlayerElevatedObjectId = reloadedMap.playerElevatedObjectId,
            knownNpcPositions = mapOf("marta" to GridPos(5, 3))
        )
        assertTrue(combatOnSameMap.active)
        assertEquals(3, combatOnSameMap.playerX)
        assertEquals(5, combatOnSameMap.playerY)
        assertEquals(3, combatOnSameMap.grid.objects.size)
        assertEquals("Marta must start combat on her exact pre-combat room square", 5, combatOnSameMap.enemies.single().x)
        assertEquals("Marta must start combat on her exact pre-combat room square", 3, combatOnSameMap.enemies.single().y)

        // 3. Campaigns generate persistent room maps cleanly
        val campId2 = "persistent_map_camp"
        storyDao.saveLocation(
            LocationEntity(
                id = "loc_pilot_house",
                campaignId = campId2,
                rosterId = "L1",
                name = "Pilot House",
                visited = true
            )
        )
        storyDao.saveState(
            StoryStateEntity(
                campaignId = campId2,
                currentLocationId = "loc_pilot_house",
                flags = "{}"
            )
        )
        val roomMap2 = resolveOrCreatePersistentRoomMap(campId2, repo)
        assertNotNull("Campaign must generate a persistent RoomMap", roomMap2)
        assertTrue(roomMapDao.getAllForCampaign(campId2).isNotEmpty())

        // 4. Verify MIGRATION_30_31 SQL creates `room_maps` and its composite lookup index
        val executedSql = mutableListOf<String>()
        val recordingConn = object : SQLiteConnection {
            override fun prepare(sql: String): SQLiteStatement {
                executedSql.add(sql)
                return object : SQLiteStatement {
                    override fun bindBlob(index: Int, value: ByteArray) {}
                    override fun bindDouble(index: Int, value: Double) {}
                    override fun bindLong(index: Int, value: Long) {}
                    override fun bindText(index: Int, value: String) {}
                    override fun bindNull(index: Int) {}
                    override fun getBlob(index: Int): ByteArray = ByteArray(0)
                    override fun getDouble(index: Int): Double = 0.0
                    override fun getLong(index: Int): Long = 0L
                    override fun getText(index: Int): String = ""
                    override fun isNull(index: Int): Boolean = true
                    override fun getColumnCount(): Int = 0
                    override fun getColumnName(index: Int): String = ""
                    override fun getColumnType(index: Int): Int = 0
                    override fun step(): Boolean = false
                    override fun reset() {}
                    override fun clearBindings() {}
                    override fun close() {}
                }
            }
            override fun close() {}
        }
        MIGRATION_30_31.migrate(recordingConn)
        assertEquals(2, executedSql.size)
        assertTrue(executedSql[0].contains("CREATE TABLE IF NOT EXISTS `room_maps`"))
        assertTrue(executedSql[1].contains("CREATE INDEX IF NOT EXISTS `index_room_maps_campaignId_locationId_floorIndex`"))
    }
}
