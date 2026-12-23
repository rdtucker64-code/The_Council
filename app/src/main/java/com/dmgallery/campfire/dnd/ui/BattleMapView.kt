package com.dmgallery.campfire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * Pure, unit-testable pointer classifier solving tap-vs-drag on the scrollable battlemap.
 * - Any pointer movement whose distance from initial down exceeds [touchSlopPx] transitions to drag/pan mode
 *   and suppresses tap emission on pointer up.
 * - Pointer release while [!isDragging] emits the exact tap coordinates.
 */
class TapOrDragGestureTracker(private val touchSlopPx: Float) {
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var lastX: Float = 0f
    private var lastY: Float = 0f
    private var active: Boolean = false

    var isDragging: Boolean = false
        private set

    fun onDown(x: Float, y: Float) {
        downX = x
        downY = y
        lastX = x
        lastY = y
        active = true
        isDragging = false
    }

    /**
     * Processes pointer move and returns the pan delta (dx, dy) to apply to camera offset.
     * Returns (0f, 0f) while still inside touch slop so finger micro-jitter never shifts the map.
     */
    fun onMove(x: Float, y: Float): Pair<Float, Float> {
        if (!active) return 0f to 0f
        if (!isDragging) {
            val distFromDown = hypot(x - downX, y - downY)
            if (distFromDown > touchSlopPx) {
                isDragging = true
                // Start panning smoothly from current threshold point
                val dx = x - lastX
                val dy = y - lastY
                lastX = x
                lastY = y
                return dx to dy
            }
            lastX = x
            lastY = y
            return 0f to 0f
        }
        val dx = x - lastX
        val dy = y - lastY
        lastX = x
        lastY = y
        return dx to dy
    }

    /**
     * Finishes the gesture. Returns tap (x, y) ONLY if the pointer never exceeded [touchSlopPx];
     * returns null if the user dragged to pan.
     */
    fun onUp(x: Float, y: Float): Pair<Float, Float>? {
        if (!active) return null
        active = false
        return if (isDragging) null else (x to y)
    }

    fun onCancel() {
        active = false
        isDragging = false
    }
}

/**
 * Bug #14 guard: whenever the Android IME soft keyboard is visible (or NpcConversationCard is expanded
 * out of combat), auto-collapse the map view to a single compact header strip so the chat input box
 * stays 100% visible above the keyboard.
 */
fun computeEffectiveMapExpanded(
    userExpanded: Boolean,
    isImeVisible: Boolean,
    isConversationExpanded: Boolean,
    isCombatActive: Boolean
): Boolean {
    if (isImeVisible) return false
    if (!isCombatActive && isConversationExpanded) return false
    return userExpanded
}

sealed class MapTapTarget {
    data object Self : MapTapTarget()
    data class EnemyToken(val enemy: Enemy) : MapTapTarget()
    data class NpcToken(val npc: MapNpcToken) : MapTapTarget()
    data class TroopToken(val troop: TroopEntity) : MapTapTarget()
    data class Furniture(val furniture: FurnitureObject, val gridX: Int, val gridY: Int) : MapTapTarget()
    data class ExitTile(val exit: MapExit) : MapTapTarget()
    data class Ground(val gridX: Int, val gridY: Int) : MapTapTarget()
}

fun asciiTokenForEnemy(enemy: Enemy, index: Int): String {
    val first = enemy.label.trim().firstOrNull { it.isLetter() }?.uppercaseChar() ?: 'E'
    val numMatch = Regex("(\\d+)$").find(enemy.label.trim())
    return if (numMatch != null) {
        "$first${numMatch.groupValues[1]}"
    } else {
        "$first${index + 1}"
    }
}

/**
 * Pure hit-test resolver converting Canvas tap coordinates into an OSRS [MapTapTarget].
 * Checks sub-square furniture bounds first when standing on or tapping a square with small furniture
 * (e.g. a 2x2 ft chest in the corner of the player's own square) so both [ch] and @ remain tappable.
 */
fun resolveMapTapTarget(
    tapPxX: Float,
    tapPxY: Float,
    panX: Float,
    panY: Float,
    cellPx: Float,
    grid: BattleGrid,
    playerX: Int,
    playerY: Int,
    enemies: List<Enemy>,
    allies: List<Enemy>,
    npcs: List<MapNpcToken>,
    exits: List<MapExit>,
    aoeTargetingActive: Boolean = false,
    troops: List<TroopEntity> = emptyList()
): MapTapTarget? {
    if (cellPx <= 0f) return null
    val gxFloat = (tapPxX - panX) / cellPx
    val gyFloat = (tapPxY - panY) / cellPx
    if (gxFloat < 0f || gyFloat < 0f) return null
    val gx = gxFloat.toInt()
    val gy = gyFloat.toInt()
    if (!grid.inBounds(gx, gy)) return null

    if (aoeTargetingActive) {
        return MapTapTarget.Ground(gx, gy)
    }

    // 1. Living enemy on this square
    enemies.firstOrNull { !it.isDown && it.x == gx && it.y == gy }?.let {
        return MapTapTarget.EnemyToken(it)
    }

    // 2. Non-hostile NPC on this square (only if not superseded by an enemy/ally at same spot)
    val allyHere = allies.firstOrNull { !it.isDown && it.x == gx && it.y == gy }
    if (allyHere == null) {
        npcs.firstOrNull { it.x == gx && it.y == gy }?.let {
            return MapTapTarget.NpcToken(it)
        }
    }

    // 3. Sub-square furniture hit check (allows tapping a 2x2 ft chest even when standing in its square!)
    val objsHere = grid.objectsAt(gx, gy)
    val hitSubFurniture = objsHere.firstOrNull { obj ->
        (obj.interactable || obj.climbable || obj.blocksMovement) &&
            obj.computeDrawBounds(grid.feetPerSquare.toFloat()).containsGridPoint(gxFloat, gyFloat)
    }
    if (hitSubFurniture != null && !(gx == playerX && gy == playerY && hitSubFurniture.blocksMovement)) {
        return MapTapTarget.Furniture(hitSubFurniture, gx, gy)
    }

    // 4. Player self-tap (@) — keeps Self menu responsive even while attached to an allied troop
    if (gx == playerX && gy == playerY) {
        return MapTapTarget.Self
    }

    // 5. Active town/battlefield troop formations (1x1, 2x2, or 3x3 squares)
    troops.firstOrNull { t ->
        t.isActive() && TroopEngine.occupiedSquaresForTroop(t, grid.width, grid.height).contains(GridPos(gx, gy))
    }?.let { hitTroop ->
        return MapTapTarget.TroopToken(hitTroop)
    }

    // 5. Blocking or climbable/interactable furniture occupying the square broadly
    val primaryObj = objsHere.firstOrNull { it.blocksMovement || it.climbable || it.interactable }
    if (primaryObj != null) {
        return MapTapTarget.Furniture(primaryObj, gx, gy)
    }

    // 6. Exit glyph (+ / < > :)
    exits.firstOrNull { it.x == gx && it.y == gy }?.let {
        return MapTapTarget.ExitTile(it)
    }

    // 7. Ground square
    return MapTapTarget.Ground(gx, gy)
}

fun clampPanOffset(
    panX: Float,
    panY: Float,
    viewportW: Float,
    viewportH: Float,
    mapW: Float,
    mapH: Float,
    marginPx: Float = 24f
): Offset {
    val clampedX = if (mapW + marginPx * 2 <= viewportW) {
        (viewportW - mapW) * 0.5f
    } else {
        panX.coerceIn(viewportW - mapW - marginPx, marginPx)
    }
    val clampedY = if (mapH + marginPx * 2 <= viewportH) {
        (viewportH - mapH) * 0.5f
    } else {
        panY.coerceIn(viewportH - mapH - marginPx, marginPx)
    }
    return Offset(clampedX, clampedY)
}

fun centerPanOnGridPos(
    gx: Int,
    gy: Int,
    cellPx: Float,
    viewportW: Float,
    viewportH: Float,
    gridW: Int,
    gridH: Int
): Offset {
    if (viewportW <= 0f || viewportH <= 0f) return Offset.Zero
    val targetCenterX = (gx + 0.5f) * cellPx
    val targetCenterY = (gy + 0.5f) * cellPx
    val rawPanX = viewportW * 0.5f - targetCenterX
    val rawPanY = viewportH * 0.5f - targetCenterY
    return clampPanOffset(rawPanX, rawPanY, viewportW, viewportH, gridW * cellPx, gridH * cellPx)
}

/**
 * Unified scrollable/pannable two-layer ASCII battlemap view used for both out-of-combat room walking
 * and in-combat tactical turns on the exact same map.
 * Uses pure monospace ASCII glyphs and proportional wireframe furniture boxes (zero emojis).
 */
@Composable
fun BattleMapView(
    grid: BattleGrid,
    playerX: Int,
    playerY: Int,
    playerElevatedObjectId: String = "",
    enemies: List<Enemy> = emptyList(),
    allies: List<Enemy> = emptyList(),
    npcs: List<MapNpcToken> = emptyList(),
    exits: List<MapExit> = emptyList(),
    troops: List<TroopEntity> = emptyList(),
    isCombatActive: Boolean = false,
    movementBudgetSpaces: Int = 0,
    aoeTargetingSpellName: String? = null,
    aoeRangeSpaces: Int = 0,
    moveAnimations: List<ActorMoveAnimation> = emptyList(),
    animationNonce: Long = 0L,
    mapKey: String = "${grid.locationName}_${grid.width}x${grid.height}",
    userExpanded: Boolean = true,
    onToggleExpanded: () -> Unit = {},
    isConversationExpanded: Boolean = false,
    interactionEnabled: Boolean = true,
    onTapTarget: (MapTapTarget) -> Unit,
    onCancelAoeTargeting: (() -> Unit)? = null,
    floorIndex: Int = 0,
    roomType: String = "",
    isDashEnabled: Boolean = false,
    onToggleDash: (() -> Unit)? = null,
    fullScreen: Boolean = false,
    skin: CampaignSkin? = null,
    pursuerNpcIds: Set<String> = emptySet(),
    highlightExitsForFlee: Boolean = false,
    playerHpFraction: Float = 1f,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val effectiveExpanded = if (fullScreen) true else computeEffectiveMapExpanded(
        userExpanded = userExpanded,
        isImeVisible = isImeVisible,
        isConversationExpanded = isConversationExpanded,
        isCombatActive = isCombatActive
    )

    val cellPx = with(density) { 36.dp.toPx() }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var panOffset by remember(mapKey) { mutableStateOf(Offset.Zero) }
    var initializedCamera by remember(mapKey) { mutableStateOf(false) }

    // Animated token overrides during step-by-square path playback (keyed per room so transitions never replay stale steps)
    val animatedPositions = remember(mapKey) { mutableStateMapOf<String, GridPos>() }
    var isAnimatingMove by remember(mapKey) { mutableStateOf(false) }
    var lastPlayedNonce by remember(mapKey) { mutableStateOf(0L) }

    // Center camera on player when viewport first measures or room changes
    LaunchedEffect(viewportSize, mapKey) {
        if (!initializedCamera && viewportSize.width > 0 && viewportSize.height > 0) {
            panOffset = centerPanOnGridPos(
                gx = playerX,
                gy = playerY,
                cellPx = cellPx,
                viewportW = viewportSize.width.toFloat(),
                viewportH = viewportSize.height.toFloat(),
                gridW = grid.width,
                gridH = grid.height
            )
            initializedCamera = true
        }
    }

    // Play square-by-square movement animations simultaneously across moving actors and follow player/active actor with the camera
    LaunchedEffect(animationNonce, mapKey) {
        if (animationNonce <= 0L || animationNonce == lastPlayedNonce || moveAnimations.isEmpty()) return@LaunchedEffect
        lastPlayedNonce = animationNonce
        isAnimatingMove = true
        val stepDelayMs = if (!isCombatActive && isDashEnabled) 95L else 165L
        try {
            val activeSeqs = moveAnimations.filter { it.steps.isNotEmpty() }
            val maxSteps = activeSeqs.maxOfOrNull { it.steps.size } ?: 0
            for (stepIdx in 0 until maxSteps) {
                var cameraFocus: GridPos? = null
                for (seq in activeSeqs) {
                    if (stepIdx < seq.steps.size) {
                        val pos = seq.steps[stepIdx]
                        animatedPositions[seq.actorId] = pos
                        if (seq.actorId == "player" || (isCombatActive && cameraFocus == null)) {
                            cameraFocus = pos
                        }
                    }
                }
                if (cameraFocus != null && viewportSize.width > 0 && viewportSize.height > 0) {
                    panOffset = centerPanOnGridPos(
                        gx = cameraFocus.x,
                        gy = cameraFocus.y,
                        cellPx = cellPx,
                        viewportW = viewportSize.width.toFloat(),
                        viewportH = viewportSize.height.toFloat(),
                        gridW = grid.width,
                        gridH = grid.height
                    )
                }
                delay(stepDelayMs)
            }
        } finally {
            animatedPositions.clear()
            isAnimatingMove = false
        }
    }

    val renderedPlayerPos = animatedPositions["player"] ?: GridPos(playerX, playerY)

    // Filter out non-hostile NPC tokens whose name matches an active combat enemy or ally so tokens never double-draw
    val visibleNpcs = remember(npcs, enemies, allies, isCombatActive) {
        if (!isCombatActive) npcs
        else {
            val combatNames = (enemies.map { it.baseName.lowercase() } +
                enemies.map { it.label.lowercase() } +
                allies.map { it.label.lowercase() }).toSet()
            npcs.filter { n -> n.name.lowercase() !in combatNames }
        }
    }

    // Single-pass BFS distance field computed ONCE per state change (zero per-cell findPath calls!)
    val blockedForPlayer = remember(enemies, allies, visibleNpcs, isCombatActive) {
        val set = HashSet<GridPos>()
        enemies.filter { !it.isDown }.forEach { set.add(GridPos(it.x, it.y)) }
        allies.filter { !it.isDown }.forEach { set.add(GridPos(it.x, it.y)) }
        if (!isCombatActive) {
            visibleNpcs.forEach { set.add(GridPos(it.x, it.y)) }
        }
        set
    }
    val distanceField = remember(grid, renderedPlayerPos, blockedForPlayer, playerElevatedObjectId) {
        BattleMap.computeDistanceField(
            grid = grid,
            startX = renderedPlayerPos.x,
            startY = renderedPlayerPos.y,
            blocked = blockedForPlayer,
            elevatedObjectId = playerElevatedObjectId
        )
    }

    val textMeasurer = rememberTextMeasurer()
    val glyphStyle = remember {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    }
    val tagStyle = remember {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
    }

    val elevObjName = grid.objectById(playerElevatedObjectId)?.name
    val headerStatus = buildString {
        append("[Map] ${grid.locationName}")
        if (floorIndex > 0) append(" [Fl.${floorIndex + 1}]")
        else if (roomType.startsWith("TOWN_", ignoreCase = true)) append(" [Town]")
        append(" (${grid.width}x${grid.height} · ${grid.feetPerSquare}ft) ")
        append("· @(${renderedPlayerPos.x},${renderedPlayerPos.y})")
        if (!elevObjName.isNullOrBlank()) append(" [on $elevObjName]")
    }

    val skinKey = skin?.currencySingular?.lowercase().orEmpty()
    val paletteFloor = when {
        skinKey.contains("scrap") -> Color(0xFF211C17)
        skinKey.contains("credit") -> Color(0xFF151C24)
        else -> Color(0xFF181D24)
    }
    val paletteWall = when {
        skinKey.contains("scrap") -> Color(0xFF3E3024)
        skinKey.contains("credit") -> Color(0xFF2B3745)
        else -> Color(0xFF282D36)
    }

    Surface(
        modifier = if (fullScreen) modifier.fillMaxSize() else modifier.fillMaxWidth(),
        shape = if (fullScreen) RoundedCornerShape(0.dp) else RoundedCornerShape(8.dp),
        color = Color(0xFF10151B),
        border = if (fullScreen) null else BorderStroke(1.dp, if (isCombatActive) Color(0xFF8E3B3B) else Color(0xFF33404F))
    ) {
        Column(modifier = if (fullScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            // Compact ASCII header bar (omitted in fullScreen map mode where HUD replaces it)
            if (!fullScreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 32.dp)
                        .clickable { onToggleExpanded() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = headerStatus,
                        color = Color(0xFFCFD8DC),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (!isCombatActive && onToggleDash != null) {
                        Text(
                            text = if (isDashEnabled) "[Dash:ON]" else "[Dash:OFF]",
                            color = if (isDashEnabled) Color(0xFFA5D6A7) else Color(0xFF90A4AE),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clickable { onToggleDash() }
                                .padding(end = 8.dp)
                        )
                    }
                    Text(
                        text = when {
                            isImeVisible -> "[IME Auto-Hidden]"
                            effectiveExpanded -> "[- Hide]"
                            else -> "[+ Show]"
                        },
                        color = Color(0xFF80CBC4),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            if (!aoeTargetingSpellName.isNullOrBlank() && effectiveExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "TARGETING AoE: $aoeTargetingSpellName — tap ground square within ${aoeRangeSpaces * grid.feetPerSquare}ft",
                        color = Color(0xFFFFAB91),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (onCancelAoeTargeting != null) {
                        Text(
                            text = "[Cancel]",
                            color = Color(0xFFEF9A9A),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier
                                .clickable { onCancelAoeTargeting() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (effectiveExpanded) {
                val mapViewportHeight = if (isCombatActive) 240.dp else 192.dp
                val latestGrid by rememberUpdatedState(grid)
                val latestPlayerPos by rememberUpdatedState(renderedPlayerPos)
                val latestEnemies by rememberUpdatedState(enemies)
                val latestAllies by rememberUpdatedState(allies)
                val latestNpcs by rememberUpdatedState(visibleNpcs)
                val latestExits by rememberUpdatedState(exits)
                val latestTroops by rememberUpdatedState(if (isCombatActive) emptyList() else troops)
                val latestEnabled by rememberUpdatedState(interactionEnabled && !isAnimatingMove)
                val latestAoeActive by rememberUpdatedState(!aoeTargetingSpellName.isNullOrBlank())
                val latestOnTap by rememberUpdatedState(onTapTarget)

                Box(
                    modifier = (if (fullScreen) {
                        Modifier.fillMaxWidth().weight(1f)
                    } else {
                        Modifier.fillMaxWidth().height(mapViewportHeight).padding(horizontal = 6.dp)
                    })
                        .clipToBounds()
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(grid.width, grid.height, cellPx) {
                            val tracker = TapOrDragGestureTracker(viewConfiguration.touchSlop)
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                tracker.onDown(down.position.x, down.position.y)
                                var upPos: Offset? = null
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    if (!change.pressed) {
                                        upPos = change.position
                                        change.consume()
                                        break
                                    }
                                    val (dx, dy) = tracker.onMove(change.position.x, change.position.y)
                                    if (tracker.isDragging) {
                                        change.consume()
                                        if (dx != 0f || dy != 0f) {
                                            panOffset = clampPanOffset(
                                                panX = panOffset.x + dx,
                                                panY = panOffset.y + dy,
                                                viewportW = size.width.toFloat(),
                                                viewportH = size.height.toFloat(),
                                                mapW = latestGrid.width * cellPx,
                                                mapH = latestGrid.height * cellPx
                                            )
                                        }
                                    }
                                }
                                val finalUp = upPos
                                if (finalUp != null) {
                                    val tapCoord = tracker.onUp(finalUp.x, finalUp.y)
                                    if (tapCoord != null && latestEnabled) {
                                        val target = resolveMapTapTarget(
                                            tapPxX = tapCoord.first,
                                            tapPxY = tapCoord.second,
                                            panX = panOffset.x,
                                            panY = panOffset.y,
                                            cellPx = cellPx,
                                            grid = latestGrid,
                                            playerX = latestPlayerPos.x,
                                            playerY = latestPlayerPos.y,
                                            enemies = latestEnemies,
                                            allies = latestAllies,
                                            npcs = latestNpcs,
                                            exits = latestExits,
                                            aoeTargetingActive = latestAoeActive,
                                            troops = latestTroops
                                        )
                                        if (target != null) {
                                            latestOnTap(target)
                                        }
                                    }
                                } else {
                                    tracker.onCancel()
                                }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val ox = panOffset.x
                        val oy = panOffset.y
                        val exitMap = exits.associateBy { GridPos(it.x, it.y) }

                        // ---------------- LAYER 1: 5-FT RULES GRID ----------------
                        for (y in 0 until grid.height) {
                            val top = oy + y * cellPx
                            if (top + cellPx < 0f || top > size.height) continue
                            for (x in 0 until grid.width) {
                                val left = ox + x * cellPx
                                if (left + cellPx < 0f || left > size.width) continue

                                val tile = grid.tileAt(x, y)
                                val exitHere = exitMap[GridPos(x, y)]
                                val reachableInCombat = isCombatActive &&
                                    movementBudgetSpaces > 0 &&
                                    !(x == renderedPlayerPos.x && y == renderedPlayerPos.y) &&
                                    distanceField.isReachable(x, y, movementBudgetSpaces)
                                val inAoeRange = !aoeTargetingSpellName.isNullOrBlank() &&
                                    BattleMap.chebyshevDistance(renderedPlayerPos.x, renderedPlayerPos.y, x, y) <= aoeRangeSpaces

                                val cellBg = when {
                                    highlightExitsForFlee && exitHere != null -> Color(0xFF1F4B43)
                                    tile == TileType.WALL && exitHere == null -> paletteWall
                                    tile == TileType.TREE -> Color(0xFF18301F)
                                    tile == TileType.FENCE -> Color(0xFF33281D)
                                    tile == TileType.WATER -> Color(0xFF0E2B44)
                                    tile == TileType.CLIFF -> Color(0xFF2D231E)
                                    inAoeRange -> Color(0xFF36221F)
                                    reachableInCombat -> Color(0xFF1A2F26)
                                    tile == TileType.COVER -> Color(0xFF352E20)
                                    tile == TileType.DIFFICULT -> Color(0xFF252134)
                                    else -> paletteFloor
                                }

                                drawRect(
                                    color = cellBg,
                                    topLeft = Offset(left + 1f, top + 1f),
                                    size = Size(cellPx - 2f, cellPx - 2f)
                                )
                                drawRect(
                                    color = when {
                                        highlightExitsForFlee && exitHere != null -> Color(0xFF4DD0E1)
                                        reachableInCombat -> Color(0xFF2B523F)
                                        else -> Color(0xFF232B36)
                                    },
                                    topLeft = Offset(left + 1f, top + 1f),
                                    size = Size(cellPx - 2f, cellPx - 2f),
                                    style = Stroke(width = if (highlightExitsForFlee && exitHere != null) 2f else 1f)
                                )

                                val drewDetail = with(FurnitureSpriteRenderer) {
                                    drawDetailedTile(
                                        tile = tile,
                                        exit = exitHere,
                                        left = left,
                                        top = top,
                                        cellPx = cellPx,
                                        paletteWall = paletteWall,
                                        highlightExit = highlightExitsForFlee && exitHere != null
                                    )
                                }
                                if (!drewDetail) {
                                    val dotColor = if (reachableInCombat) Color(0xFF66BB6A) else Color(0xFF394B59)
                                    drawCircle(
                                        color = dotColor,
                                        radius = (cellPx * 0.045f).coerceAtLeast(1.3f),
                                        center = Offset(left + cellPx * 0.5f, top + cellPx * 0.5f)
                                    )
                                }
                            }
                        }

                        // ---------------- LAYER 2: DETAILED TOP-DOWN FURNITURE & SET PIECES ----------------
                        for (obj in grid.objects) {
                            val bounds = obj.computeDrawBounds(grid.feetPerSquare.toFloat())
                            val fLeft = ox + bounds.leftSquares * cellPx
                            val fTop = oy + bounds.topSquares * cellPx
                            val fW = bounds.widthSquares * cellPx
                            val fH = bounds.heightSquares * cellPx
                            if (fLeft + fW < 0f || fLeft > size.width || fTop + fH < 0f || fTop > size.height) continue

                            with(FurnitureSpriteRenderer) {
                                drawDetailedFurniture(
                                    obj = obj,
                                    fLeft = fLeft,
                                    fTop = fTop,
                                    fW = fW,
                                    fH = fH,
                                    isPlayerElevatedHere = playerElevatedObjectId == obj.id
                                )
                            }
                        }

                        // ---------------- TOKENS (NPCs, Allies, Enemies, Player @) ----------------
                        fun drawAsciiToken(
                            gx: Int,
                            gy: Int,
                            label: String,
                            bg: Color,
                            border: Color,
                            fg: Color,
                            subOffset: Offset = Offset.Zero,
                            tokenScale: Float = 0.76f
                        ) {
                            val left = ox + gx * cellPx
                            val top = oy + gy * cellPx
                            if (left + cellPx < 0f || left > size.width || top + cellPx < 0f || top > size.height) return
                            val boxSize = cellPx * tokenScale
                            val bx = left + (cellPx - boxSize) * 0.5f + subOffset.x
                            val by = top + (cellPx - boxSize) * 0.5f + subOffset.y
                            drawRoundRect(
                                color = bg,
                                topLeft = Offset(bx, by),
                                size = Size(boxSize, boxSize),
                                cornerRadius = CornerRadius(5f, 5f)
                            )
                            drawRoundRect(
                                color = border,
                                topLeft = Offset(bx, by),
                                size = Size(boxSize, boxSize),
                                cornerRadius = CornerRadius(5f, 5f),
                                style = Stroke(width = 1.6f)
                            )
                            val measured = textMeasurer.measure(label, style = glyphStyle)
                            drawText(
                                textLayoutResult = measured,
                                color = fg,
                                topLeft = Offset(
                                    bx + (boxSize - measured.size.width) * 0.5f,
                                    by + (boxSize - measured.size.height) * 0.5f
                                )
                            )
                        }

                        // ---------------- TOWN / BATTLEFIELD TROOP FORMATIONS (1x1 / 2x2 / 3x3 ASCII) ----------------
                        if (!isCombatActive) {
                            for (troop in troops) {
                                if (!troop.isActive()) continue
                                val animPos = animatedPositions[troop.id]
                                val renderedTroop = if (animPos != null) troop.copy(x = animPos.x, y = animPos.y) else troop
                                val sqs = TroopEngine.occupiedSquaresForTroop(renderedTroop, grid.width, grid.height)
                                if (sqs.isEmpty()) continue
                                val minX = sqs.minOf { it.x }
                                val minY = sqs.minOf { it.y }
                                val maxX = sqs.maxOf { it.x }
                                val maxY = sqs.maxOf { it.y }
                                val tLeft = ox + minX * cellPx + 2f
                                val tTop = oy + minY * cellPx + 2f
                                val tW = (maxX - minX + 1) * cellPx - 4f
                                val tH = (maxY - minY + 1) * cellPx - 4f
                                if (tLeft + tW < 0f || tLeft > size.width || tTop + tH < 0f || tTop > size.height) continue

                                val tBg = if (renderedTroop.isAllied) Color(0xFF103766) else Color(0xFF5D1318)
                                val tBorder = if (renderedTroop.isAllied) Color(0xFF64B5F6) else Color(0xFFEF5350)
                                val tFg = if (renderedTroop.isAllied) Color(0xFFE3F2FD) else Color(0xFFFFEBEE)

                                drawRoundRect(
                                    color = tBg.copy(alpha = 0.88f),
                                    topLeft = Offset(tLeft, tTop),
                                    size = Size(tW, tH),
                                    cornerRadius = CornerRadius(5f, 5f)
                                )
                                drawRoundRect(
                                    color = tBorder,
                                    topLeft = Offset(tLeft, tTop),
                                    size = Size(tW, tH),
                                    cornerRadius = CornerRadius(5f, 5f),
                                    style = Stroke(width = 2f)
                                )
                                val badge = renderedTroop.asciiBadge()
                                val badgeMeasured = textMeasurer.measure(badge, style = if (maxX == minX) tagStyle else glyphStyle)
                                drawText(
                                    textLayoutResult = badgeMeasured,
                                    color = tFg,
                                    topLeft = Offset(
                                        (tLeft + (tW - badgeMeasured.size.width) * 0.5f).coerceAtLeast(tLeft + 1f),
                                        (tTop + (tH - badgeMeasured.size.height) * 0.5f).coerceAtLeast(tTop + 1f)
                                    )
                                )
                            }
                        }

                        fun drawTokenHpBar(gx: Int, gy: Int, hpFraction: Float, subOffset: Offset = Offset.Zero) {
                            val left = ox + gx * cellPx + subOffset.x
                            val top = oy + gy * cellPx + subOffset.y
                            if (left + cellPx < 0f || left > size.width || top + cellPx < 0f || top > size.height) return
                            val barW = cellPx * 0.78f
                            val barH = 4f
                            val bx = left + (cellPx - barW) * 0.5f
                            val by = top + 2f
                            val frac = hpFraction.coerceIn(0f, 1f)
                            val fill = when {
                                frac <= 0.25f -> Color(0xFFEF5350)
                                frac <= 0.50f -> Color(0xFFFFB74D)
                                else -> Color(0xFF66BB6A)
                            }
                            drawRect(Color(0xFF0A0D12), topLeft = Offset(bx, by), size = Size(barW, barH))
                            drawRect(fill, topLeft = Offset(bx, by), size = Size(barW * frac, barH))
                        }

                        visibleNpcs.forEach { npc ->
                            val pos = animatedPositions[npc.npcId] ?: GridPos(npc.x, npc.y)
                            val isPursuer = npc.npcId in pursuerNpcIds
                            drawAsciiToken(
                                gx = pos.x,
                                gy = pos.y,
                                label = npc.renderedAscii,
                                bg = if (isPursuer) Color(0xFF6A1B1B) else Color(0xFF004D40),
                                border = if (isPursuer) Color(0xFFFF8A65) else Color(0xFF4DB6AC),
                                fg = Color(0xFFE0F2F1)
                            )
                            if (isPursuer) {
                                val alertMeasured = textMeasurer.measure("!", style = tagStyle)
                                drawText(
                                    textLayoutResult = alertMeasured,
                                    color = Color(0xFFFFD54F),
                                    topLeft = Offset(ox + (pos.x + 0.72f) * cellPx, oy + pos.y * cellPx + 1f)
                                )
                            }
                        }

                        allies.forEachIndexed { idx, ally ->
                            if (!ally.isDown) {
                                val pos = animatedPositions[ally.id] ?: GridPos(ally.x, ally.y)
                                drawAsciiToken(
                                    gx = pos.x,
                                    gy = pos.y,
                                    label = "A${idx + 1}",
                                    bg = Color(0xFF0D47A1),
                                    border = Color(0xFF64B5F6),
                                    fg = Color(0xFFE3F2FD)
                                )
                                if (isCombatActive && ally.hpMax > 0) {
                                    drawTokenHpBar(pos.x, pos.y, ally.hp.toFloat() / ally.hpMax.toFloat())
                                }
                            }
                        }

                        enemies.forEachIndexed { idx, foe ->
                            if (!foe.isDown) {
                                val pos = animatedPositions[foe.id] ?: GridPos(foe.x, foe.y)
                                drawAsciiToken(
                                    gx = pos.x,
                                    gy = pos.y,
                                    label = asciiTokenForEnemy(foe, idx),
                                    bg = Color(0xFFB71C1C),
                                    border = Color(0xFFEF5350),
                                    fg = Color(0xFFFFEBEE)
                                )
                                if (isCombatActive && foe.hpMax > 0) {
                                    drawTokenHpBar(pos.x, pos.y, foe.hp.toFloat() / foe.hpMax.toFloat())
                                }
                            }
                        }

                        // If standing on a square that also holds a small non-blocking object (e.g. [ch] in TOP_LEFT),
                        // nudge @ slightly toward the opposite corner so both [ch] and @ are clearly visible & tappable!
                        val smallObjUnderPlayer = grid.objectsAt(renderedPlayerPos.x, renderedPlayerPos.y)
                            .firstOrNull { !it.blocksMovement }
                        val playerNudge = when (smallObjUnderPlayer?.anchor) {
                            SubCellAnchor.TOP_LEFT -> Offset(cellPx * 0.16f, cellPx * 0.16f)
                            SubCellAnchor.TOP_RIGHT -> Offset(-cellPx * 0.16f, cellPx * 0.16f)
                            SubCellAnchor.BOTTOM_LEFT -> Offset(cellPx * 0.16f, -cellPx * 0.16f)
                            SubCellAnchor.BOTTOM_RIGHT -> Offset(-cellPx * 0.16f, -cellPx * 0.16f)
                            else -> if (smallObjUnderPlayer != null) Offset(cellPx * 0.14f, cellPx * 0.14f) else Offset.Zero
                        }
                        val playerAscii = if (playerElevatedObjectId.isNotBlank()) "@^" else "@"
                        drawAsciiToken(
                            gx = renderedPlayerPos.x,
                            gy = renderedPlayerPos.y,
                            label = playerAscii,
                            bg = Color(0xFF1B5E20),
                            border = Color(0xFF81C784),
                            fg = Color(0xFFE8F5E9),
                            subOffset = playerNudge,
                            tokenScale = if (smallObjUnderPlayer != null) 0.64f else 0.76f
                        )
                        if (isCombatActive) {
                            drawTokenHpBar(renderedPlayerPos.x, renderedPlayerPos.y, playerHpFraction, playerNudge)
                        }
                    }
                }

                if (!fullScreen) {
                    // Pure ASCII legend line
                    val hasActiveTroops = !isCombatActive && troops.any { it.isActive() }
                    Text(
                        text = if (hasActiveTroops) {
                            "@ You · [F:N]/[A:N] Troop · N# NPC · + Door · < > Stairs · Drag=Pan"
                        } else {
                            "@ You · N# NPC · [bed]/[dsk] Climb · + Door · < Up · > Down · : Window · Drag=Pan"
                        },
                        color = Color(0xFF90A4AE),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
