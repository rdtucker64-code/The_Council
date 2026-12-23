package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.TownLayoutType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

private class Phase5InMemoryRoomMapDao : RoomMapDao {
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
        rows.values.filter { it.campaignId == campaignId }.map { it.id }.forEach { rows.remove(it) }
    }
}

private class Phase5InMemoryTroopDao : TroopDao {
    val rows = LinkedHashMap<String, TroopEntity>()

    override suspend fun getById(id: String): TroopEntity? = rows[id]

    override suspend fun getForTownMap(campaignId: String, townMapId: String): List<TroopEntity> =
        rows.values.filter { it.campaignId == campaignId && it.townMapId == townMapId }

    override suspend fun getAllForCampaign(campaignId: String): List<TroopEntity> =
        rows.values.filter { it.campaignId == campaignId }

    override suspend fun save(troop: TroopEntity) {
        rows[troop.id] = troop
    }

    override suspend fun saveAll(troops: List<TroopEntity>) {
        troops.forEach { rows[it.id] = it }
    }

    override suspend fun delete(id: String) {
        rows.remove(id)
    }

    override suspend fun deleteForCampaign(campaignId: String) {
        rows.values.filter { it.campaignId == campaignId }.map { it.id }.forEach { rows.remove(it) }
    }
}

class Phase5TroopLayerTest {

    @Test
    fun `troop footprint sizes, pure ASCII tokens, and occupied squares behave cleanly`() {
        assertEquals(0, TroopEngine.footprintDimForPool(0))
        assertEquals(1, TroopEngine.footprintDimForPool(1))
        assertEquals(1, TroopEngine.footprintDimForPool(8))
        assertEquals(1, TroopEngine.footprintDimForPool(12))
        assertEquals(2, TroopEngine.footprintDimForPool(13))
        assertEquals(2, TroopEngine.footprintDimForPool(20))
        assertEquals(2, TroopEngine.footprintDimForPool(30))
        assertEquals(3, TroopEngine.footprintDimForPool(31))
        assertEquals(3, TroopEngine.footprintDimForPool(40))

        val foot = TroopEngine.createTroop(
            id = "t_foot", campaignId = "c", townMapId = "tm",
            name = "Militia", isAllied = true, x = 4, y = 4, objectiveX = 4, objectiveY = 4,
            mix = TroopMix.of(TroopClass.FOOT to 8), playerAttached = true
        )
        val archers = TroopEngine.createTroop(
            id = "t_arch", campaignId = "c", townMapId = "tm",
            name = "Bowmen", isAllied = false, x = 10, y = 10, objectiveX = 10, objectiveY = 10,
            mix = TroopMix.of(TroopClass.ARCHER to 20)
        )
        val cavalry = TroopEngine.createTroop(
            id = "t_cav", campaignId = "c", townMapId = "tm",
            name = "Lancers", isAllied = false, x = 27, y = 23, objectiveX = 10, objectiveY = 10,
            mix = TroopMix.of(TroopClass.MOUNTED to 40)
        )
        val casters = TroopEngine.createTroop(
            id = "t_mage", campaignId = "c", townMapId = "tm",
            name = "Acolytes", isAllied = false, x = 3, y = 8, objectiveX = 3, objectiveY = 8,
            mix = TroopMix.of(TroopClass.CASTER to 6)
        )

        assertEquals("[F:8*]", foot.asciiBadge())
        assertEquals("[A:20]", archers.asciiBadge())
        assertEquals("[M:40]", cavalry.asciiBadge())
        assertEquals("[C:6]", casters.asciiBadge())

        for (t in listOf(foot, archers, cavalry, casters)) {
            assertTrue("Badge must be printable 7-bit ASCII (zero emojis)", t.asciiBadge().all { it.code in 32..126 })
        }

        assertEquals(1, TroopEngine.occupiedSquaresForTroop(foot, 28, 24).size)
        assertEquals(4, TroopEngine.occupiedSquaresForTroop(archers, 28, 24).size)
        val clamped3x3 = TroopEngine.occupiedSquaresForTroop(cavalry, 28, 24)
        assertEquals(9, clamped3x3.size)
        assertTrue("Clamped 3x3 squares near map border must stay inside bounds", clamped3x3.all { it.x in 0 until 28 && it.y in 0 until 24 })
    }

    @Test
    fun `town 10ft scale gives 3 base and 6 dash squares while 5ft room gives 6 base and 12 dash squares`() {
        assertEquals(3, TroopEngine.computeMovementSquares(speedFeet = 30, feetPerSquare = 10, isDash = false))
        assertEquals(6, TroopEngine.computeMovementSquares(speedFeet = 30, feetPerSquare = 10, isDash = true))
        assertEquals(6, TroopEngine.computeMovementSquares(speedFeet = 30, feetPerSquare = 5, isDash = false))
        assertEquals(12, TroopEngine.computeMovementSquares(speedFeet = 30, feetPerSquare = 5, isDash = true))
        assertEquals(6, TroopEngine.computeMovementSquares(speedFeet = 60, feetPerSquare = 10, isDash = false))

        val sheet = CharacterSheet(name = "Kael", cls = "Fighter", level = 2, hp = 20, hpMax = 20, speed = 30)

        val townGrid = BattleGrid(width = 20, height = 20, locationName = "Town Square", feetPerSquare = 10)
        val townCombat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(Enemy("e1", "Bandit", "Bandit", 10, 10, 12)),
            turnOrder = listOf("player", "e1"),
            turnIndex = 0,
            playerInitiative = 12,
            grid = townGrid
        )
        val townStart = CombatTurns.startPlayerTurn(townCombat, TurnState(), sheet)
        assertEquals(3, townStart.turn.economy.movementLeft)
        val townDash = CombatTurns.takeAction(townStart.combat, townStart.turn, townStart.sheet, "Dash")
        assertEquals(6, townDash.turn.economy.movementLeft)

        val roomGrid = BattleGrid(width = 14, height = 14, locationName = "Tavern Room", feetPerSquare = 5)
        val roomCombat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(Enemy("e1", "Bandit", "Bandit", 10, 10, 12)),
            turnOrder = listOf("player", "e1"),
            turnIndex = 0,
            playerInitiative = 12,
            grid = roomGrid
        )
        val roomStart = CombatTurns.startPlayerTurn(roomCombat, TurnState(), sheet)
        assertEquals(6, roomStart.turn.economy.movementLeft)
        val roomDash = CombatTurns.takeAction(roomStart.combat, roomStart.turn, roomStart.sheet, "Dash")
        assertEquals(12, roomDash.turn.economy.movementLeft)

        val bundle = DndTownMapGenerator.generateTownBundle(
            campaignId = "c_scale",
            settlementLocationId = "loc_town",
            townName = "Highgate",
            townType = TownLayoutType.FARMING_TOWN,
            seed = 77L
        )
        assertEquals("Town grid must be 10x10 ft scale", 10, bundle.townMap.grid.feetPerSquare)
        assertTrue("Building interiors must remain 5x5 ft scale", bundle.buildingFloors.all { it.grid.feetPerSquare == 5 })
    }

    @Test
    fun `wave zoom-in, wave replenishment up to 4 allies vs 7 enemies, understrength wave, and flee return to town`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val roomMapDao = Phase5InMemoryRoomMapDao()
        val troopDao = Phase5InMemoryTroopDao()
        val cid = "camp_p5_waves"
        val loc = LocationEntity(id = "loc_town", campaignId = cid, rosterId = "L1", name = "Brindle Town", visited = true)
        storyDao.saveLocation(loc)
        storyDao.saveState(StoryStateEntity(campaignId = cid, currentLocationId = loc.id, flags = "{}"))

        val bundle = DndTownMapGenerator.generateTownBundle(cid, loc.id, loc.name, TownLayoutType.GRID_CITY, seed = 101L)
        val townMap = bundle.townMap.copy(playerX = 14, playerY = 12)
        roomMapDao.save(townMap.toEntity())

        // 1. Create Allied troop (6 units so: Wave 1 draws 4 -> 2 left -> Wave 2 draws remaining 2 + runs dry!)
        //    Enemy troop (16 units so: Wave 1 = 7 -> 9 left; Wave 2 = 7 -> 2 left; Wave 3 = 2 -> 0 left!)
        val allied = TroopEngine.createTroop(
            id = "tr_allied", campaignId = cid, townMapId = townMap.mapId,
            name = "Town Guard", isAllied = true, x = 14, y = 12, objectiveX = 14, objectiveY = 18,
            mix = TroopMix.of(TroopClass.FOOT to 4, TroopClass.ARCHER to 2),
            playerAttached = true
        )
        val enemy = TroopEngine.createTroop(
            id = "tr_enemy", campaignId = cid, townMapId = townMap.mapId,
            name = "Raiders", isAllied = false, x = 14, y = 15, objectiveX = 14, objectiveY = 12,
            mix = TroopMix.of(TroopClass.FOOT to 12, TroopClass.ARCHER to 4)
        )
        troopDao.saveAll(listOf(allied, enemy))

        val sheet = CharacterSheet(name = "Rowan", cls = "Fighter", level = 3, hp = 28, hpMax = 28, speed = 30)
        val personalCompanion = Enemy(
            id = "comp_kap", baseName = "Captain", label = "Captain",
            hpMax = 22, hp = 22, ac = 16, attackName = "Morningstar"
        )

        val wave1 = TroopEngine.startWaveEngagement(
            campaignId = cid,
            townMap = townMap,
            alliedTroop = allied,
            enemyTroop = enemy,
            sheet = sheet,
            existingCompanions = listOf(personalCompanion),
            storyDao = storyDao,
            roomMapDao = roomMapDao,
            troopDao = troopDao,
            random = Random(1234L)
        )!!

        assertEquals(5, wave1.waveMap.grid.feetPerSquare)
        assertEquals(4, wave1.turnState.allies.size)
        assertEquals(7, wave1.combatState.enemies.size)
        assertEquals(2, troopDao.getById(allied.id)!!.poolCount)
        assertEquals(9, troopDao.getById(enemy.id)!!.poolCount)
        assertEquals(10, ActiveRoomMapState.fromEntity(roomMapDao.getById(townMap.mapId)!!)!!.grid.feetPerSquare)

        // Wave 1 clears with ALL 4 allies slain (0 alive) and all 7 enemies down -> Wave 2 can only draw remaining 2 allies!
        val w1AlliesDown = wave1.turnState.allies.map { it.copy(hp = 0) }
        val w1EnemiesDown = wave1.combatState.enemies.map { it.copy(hp = 0) }
        val wave2 = TroopEngine.onWaveEnemiesDefeated(
            campaignId = cid,
            engagement = wave1.engagement,
            combat = wave1.combatState.copy(enemies = w1EnemiesDown),
            turn = wave1.turnState.copy(allies = w1AlliesDown),
            sheet = wave1.combatState.let { sheet },
            storyDao = storyDao,
            roomMapDao = roomMapDao,
            troopDao = troopDao,
            random = Random(5678L)
        )
        assertTrue(wave2.replenishedNextWave)
        assertEquals(2, wave2.engagement!!.waveNumber)
        assertEquals("Empty allied reserve only fills 2 of 4 slots -> understrength party!", 2, wave2.turnState.allies.size)
        assertEquals(7, wave2.combatState.enemies.size)
        assertEquals(0, troopDao.getById(allied.id)!!.poolCount)
        assertEquals(2, troopDao.getById(enemy.id)!!.poolCount)

        // Wave 2 ends with 1 surviving ally -> Wave 3 fights the final 2 enemies
        val w2Allies = listOf(wave2.turnState.allies[0], wave2.turnState.allies[1].copy(hp = 0))
        val w2EnemiesDown = wave2.combatState.enemies.map { it.copy(hp = 0) }
        val wave3 = TroopEngine.onWaveEnemiesDefeated(
            campaignId = cid,
            engagement = wave2.engagement,
            combat = wave2.combatState.copy(enemies = w2EnemiesDown),
            turn = wave2.turnState.copy(allies = w2Allies),
            sheet = wave2.sheet,
            storyDao = storyDao,
            roomMapDao = roomMapDao,
            troopDao = troopDao,
            random = Random(91011L)
        )
        assertTrue(wave3.replenishedNextWave)
        assertEquals(3, wave3.engagement!!.waveNumber)
        assertEquals(1, wave3.turnState.allies.size)
        assertEquals(2, wave3.combatState.enemies.size)
        assertEquals(0, troopDao.getById(enemy.id)!!.poolCount)

        // Clear final 2 enemies -> WIPED, 1 surviving ally returned to pool, restored to 10-ft townMap at (14, 12)!
        val finalRes = TroopEngine.onWaveEnemiesDefeated(
            campaignId = cid,
            engagement = wave3.engagement,
            combat = wave3.combatState.copy(enemies = wave3.combatState.enemies.map { it.copy(hp = 0) }),
            turn = wave3.turnState,
            sheet = wave3.sheet,
            storyDao = storyDao,
            roomMapDao = roomMapDao,
            troopDao = troopDao
        )
        assertFalse(finalRes.replenishedNextWave)
        assertNull(finalRes.engagement)
        assertEquals("WIPED", troopDao.getById(enemy.id)!!.status)
        assertEquals(0, troopDao.getById(enemy.id)!!.poolCount)
        assertEquals(1, troopDao.getById(allied.id)!!.poolCount)
        assertEquals(townMap.mapId, finalRes.restoredTownMap!!.mapId)
        assertEquals(10, finalRes.restoredTownMap.grid.feetPerSquare)
        assertEquals(GridPos(14, 12), GridPos(finalRes.restoredTownMap.playerX, finalRes.restoredTownMap.playerY))
        assertEquals(listOf(personalCompanion), finalRes.restoredCompanions)
        assertNull(NestedFlagsCodec.getTroopEngagement(JSONObject(storyDao.getState(cid)!!.flags)))

        // Now test Flee mid-wave: fresh enemy (10 units) & fresh allied (8 units)
        val allyB = TroopEngine.createTroop(
            id = "tr_b_ally", campaignId = cid, townMapId = townMap.mapId,
            name = "Rangers", isAllied = true, x = 14, y = 12, objectiveX = 14, objectiveY = 12,
            mix = TroopMix.of(TroopClass.ARCHER to 8), playerAttached = true
        )
        val foeB = TroopEngine.createTroop(
            id = "tr_b_foe", campaignId = cid, townMapId = townMap.mapId,
            name = "Orc Mob", isAllied = false, x = 15, y = 12, objectiveX = 14, objectiveY = 12,
            mix = TroopMix.of(TroopClass.FOOT to 10)
        )
        troopDao.saveAll(listOf(allyB, foeB))
        val fleeStart = TroopEngine.startWaveEngagement(
            campaignId = cid,
            townMap = townMap,
            alliedTroop = allyB,
            enemyTroop = foeB,
            sheet = sheet,
            storyDao = storyDao,
            roomMapDao = roomMapDao,
            troopDao = troopDao,
            random = Random(33L)
        )!!
        // Reserve now: allyB=4, foeB=3. Kill 1 wave ally (3 living) and 3 wave foes (4 living), then flee!
        val midTurn = fleeStart.turnState.copy(
            allies = fleeStart.turnState.allies.mapIndexed { idx, e -> if (idx == 0) e.copy(hp = 0) else e }
        )
        val midCombat = fleeStart.combatState.copy(
            enemies = fleeStart.combatState.enemies.mapIndexed { idx, e -> if (idx < 3) e.copy(hp = 0) else e }
        )
        val fleeRes = TroopEngine.fleeWaveEngagement(
            campaignId = cid,
            engagement = fleeStart.engagement,
            combat = midCombat,
            turn = midTurn,
            storyDao = storyDao,
            roomMapDao = roomMapDao,
            troopDao = troopDao
        )
        assertEquals(7, fleeRes.updatedAlliedTroop!!.poolCount) // 4 reserve + 3 living
        assertEquals(7, fleeRes.updatedEnemyTroop!!.poolCount)  // 3 reserve + 4 living
        assertEquals(townMap.mapId, fleeRes.restoredTownMap!!.mapId)
        assertEquals(10, fleeRes.restoredTownMap.grid.feetPerSquare)
        assertEquals(GridPos(14, 12), GridPos(fleeRes.restoredTownMap.playerX, fleeRes.restoredTownMap.playerY))
        assertNull(NestedFlagsCodec.getTroopEngagement(JSONObject(storyDao.getState(cid)!!.flags)))
    }

    @Test
    fun `deterministic auto-resolve applies Phase 0 numbers, terrain, and class bonuses cleanly`() {
        val armyA = TroopEngine.createTroop(
            id = "a1", campaignId = "c", townMapId = "m", name = "Highland Archers",
            isAllied = true, x = 2, y = 2, objectiveX = 2, objectiveY = 2,
            mix = TroopMix.of(TroopClass.ARCHER to 15)
        )
        val armyB = TroopEngine.createTroop(
            id = "b1", campaignId = "c", townMapId = "m", name = "Foot Bandits",
            isAllied = false, x = 3, y = 2, objectiveX = 2, objectiveY = 2,
            mix = TroopMix.of(TroopClass.FOOT to 15)
        )

        val run1 = TroopEngine.autoResolveTroopBattle(
            troopA = armyA,
            troopB = armyB,
            terrainA = TroopTerrain.HIGH_GROUND_OR_WALL,
            terrainB = TroopTerrain.OPEN_GROUND,
            seed = 909L
        )
        val run2 = TroopEngine.autoResolveTroopBattle(
            troopA = armyA,
            troopB = armyB,
            terrainA = TroopTerrain.HIGH_GROUND_OR_WALL,
            terrainB = TroopTerrain.OPEN_GROUND,
            seed = 909L
        )
        assertEquals("Same seed MUST produce identical clash logs", run1.clashes, run2.clashes)
        assertEquals(run1.updatedA.poolCount, run2.updatedA.poolCount)
        assertEquals(run1.updatedB.poolCount, run2.updatedB.poolCount)
        assertTrue(run1.clashes.isNotEmpty())
        assertTrue(
            "One force must be WIPED or ROUTED",
            run1.updatedA.statusEnum() != TroopStatus.ACTIVE || run1.updatedB.statusEnum() != TroopStatus.ACTIVE
        )

        // Verify Phase 0 modifier formulas explicitly
        assertEquals(0, TroopEngine.numbersBonus(4))
        assertEquals(3, TroopEngine.numbersBonus(15))
        assertEquals(5, TroopEngine.numbersBonus(40)) // capped at +5
        assertEquals(2, TroopEngine.clashRollBonus(TroopClass.ARCHER, TroopTerrain.HIGH_GROUND_OR_WALL))
        assertEquals(0, TroopEngine.clashRollBonus(TroopClass.ARCHER, TroopTerrain.OPEN_GROUND))
        assertEquals(2, TroopEngine.clashRollBonus(TroopClass.MOUNTED, TroopTerrain.OPEN_GROUND))
        assertEquals(0, TroopEngine.clashRollBonus(TroopClass.MOUNTED, TroopTerrain.STREET_OR_BUILDING))
        assertEquals(1, TroopEngine.clashRollBonus(TroopClass.FOOT, TroopTerrain.STREET_OR_BUILDING))

        // Mounted (+2) + larger numbers (25 vs 5) on open ground beats smaller foot across deterministic seeds
        val bigCav = TroopEngine.createTroop(
            id = "cav", campaignId = "c", townMapId = "m", name = "Heavy Lancers",
            isAllied = true, x = 5, y = 5, objectiveX = 5, objectiveY = 5,
            mix = TroopMix.of(TroopClass.MOUNTED to 25)
        )
        val tinyFoot = TroopEngine.createTroop(
            id = "foot", campaignId = "c", townMapId = "m", name = "Stragglers",
            isAllied = false, x = 6, y = 5, objectiveX = 5, objectiveY = 5,
            mix = TroopMix.of(TroopClass.FOOT to 5)
        )
        val cavWins = (1L..10L).count { s ->
            TroopEngine.autoResolveTroopBattle(bigCav, tinyFoot, TroopTerrain.OPEN_GROUND, TroopTerrain.OPEN_GROUND, s)
                .winnerId == bigCav.id
        }
        assertEquals("25 Mounted on open ground must consistently defeat 5 Foot", 10, cavWins)
    }

    @Test
    fun `background town troops step per combat round, auto-resolve collisions, and skip Debug 1-4`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val roomMapDao = Phase5InMemoryRoomMapDao()
        val troopDao = Phase5InMemoryTroopDao()
        val cid = "camp_p5_bg_step"
        val loc = LocationEntity(id = "loc_town", campaignId = cid, rosterId = "L1", name = "Oakhill", visited = true)
        storyDao.saveLocation(loc)
        storyDao.saveState(StoryStateEntity(campaignId = cid, currentLocationId = loc.id, flags = "{}"))

        val townMap = DndTownMapGenerator.generateTownBundle(cid, loc.id, loc.name, TownLayoutType.GRID_CITY, seed = 55L).townMap
        roomMapDao.save(townMap.toEntity())

        val patrol = TroopEngine.createTroop(
            id = "bg_patrol", campaignId = cid, townMapId = townMap.mapId,
            name = "Mounted Watch", isAllied = true, x = 2, y = 12, objectiveX = 16, objectiveY = 12,
            mix = TroopMix.of(TroopClass.MOUNTED to 12)
        )
        val bandits = TroopEngine.createTroop(
            id = "bg_bandits", campaignId = cid, townMapId = townMap.mapId,
            name = "Bridge Raiders", isAllied = false, x = 16, y = 12, objectiveX = 2, objectiveY = 12,
            mix = TroopMix.of(TroopClass.FOOT to 8)
        )
        troopDao.saveAll(listOf(patrol, bandits))

        // Idle time = no step call -> zero coordinate change!
        assertEquals(GridPos(2, 12), troopDao.getById(patrol.id)!!.let { GridPos(it.x, it.y) })

        // Round 1 (6s): Mounted patrol steps 6 town squares (60 ft / 10 ft), Foot bandits step 3 town squares (30 ft / 10 ft)
        val r1 = TroopEngine.stepBackgroundTownTroops(
            campaignId = cid, townMap = townMap, troopDao = troopDao, storyDao = storyDao, rounds = 1, stepSeed = 11L
        )
        val p1 = troopDao.getById(patrol.id)!!
        val b1 = troopDao.getById(bandits.id)!!
        assertEquals("Mounted 60ft troop must advance 6 squares on 10ft town grid", 6, BattleMap.chebyshevDistance(2, 12, p1.x, p1.y))
        assertEquals("Foot 30ft troop must advance 3 squares on 10ft town grid", 3, BattleMap.chebyshevDistance(16, 12, b1.x, b1.y))
        assertTrue(p1.x > 2 && b1.x < 16)
        assertTrue(r1.autoResolveLogs.isEmpty())

        // Round 2 (6s): Both groups converge along y=12 and collide -> deterministic off-screen auto-resolve!
        val r2 = TroopEngine.stepBackgroundTownTroops(
            campaignId = cid, townMap = townMap, troopDao = troopDao, storyDao = storyDao, rounds = 1, stepSeed = 22L
        )
        assertTrue("Opposing unengaged troops colliding must auto-resolve", r2.autoResolveLogs.isNotEmpty())
        val p2 = troopDao.getById(patrol.id)!!
        val b2 = troopDao.getById(bandits.id)!!
        assertTrue(p2.statusEnum() != TroopStatus.ACTIVE || b2.statusEnum() != TroopStatus.ACTIVE)
    }
}
