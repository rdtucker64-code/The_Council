package com.dmgallery.campfire

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

@Composable
fun TravelOverlay(
    originId: String,
    initialDestId: String?,
    nodes: List<LocationEntity>,
    edges: List<LocationEdgeEntity>,
    progress: TravelProgress?,
    clockText: String,
    questTargetIds: Set<String>,
    busy: Boolean,
    onStartTravel: (TravelPlan) -> Unit,
    onAdvanceLeg: () -> Unit,
    onResolveEncounter: (String) -> Unit,
    onTurnBack: () -> Unit,
    onMakeCamp: () -> Unit,
    onDismiss: () -> Unit,
    isSiteMap: Boolean = false,
    modifier: Modifier = Modifier
) {
    val positionedNodes = remember(nodes, edges, isSiteMap) {
        val allPositioned = TieredMapEngine.ensureWorldCoordinates(nodes, edges)
        if (isSiteMap) {
            allPositioned.filter { it.parentId.isNotBlank() }.ifEmpty { allPositioned }
        } else {
            allPositioned.filter { it.parentId.isBlank() }.ifEmpty { allPositioned }
        }
    }
    var selectedDestId by remember(initialDestId, positionedNodes) {
        mutableStateOf(
            initialDestId?.takeIf { id -> positionedNodes.any { it.id == id && it.id != originId } }
                ?: positionedNodes.firstOrNull { it.id != originId }?.id
        )
    }
    var routeKind by remember { mutableStateOf(RouteKind.ROAD) }

    val activeOriginId = progress?.plan?.originId ?: originId
    val activeDestId = progress?.plan?.destId ?: selectedDestId
    val originNode = positionedNodes.firstOrNull { it.id == activeOriginId } ?: positionedNodes.firstOrNull()
    val destNode = positionedNodes.firstOrNull { it.id == activeDestId }

    val roadPlan = remember(activeOriginId, activeDestId, positionedNodes, edges) {
        if (activeDestId != null) {
            TieredMapEngine.planTravel(activeOriginId, activeDestId, positionedNodes, edges, RouteKind.ROAD)
        } else null
    }
    val offRoadPlan = remember(activeOriginId, activeDestId, positionedNodes, edges) {
        if (activeDestId != null) {
            TieredMapEngine.planTravel(activeOriginId, activeDestId, positionedNodes, edges, RouteKind.OFF_ROAD)
        } else null
    }
    val effectiveKind = if (routeKind == RouteKind.ROAD && roadPlan == null) RouteKind.OFF_ROAD else routeKind
    val selectedPlan = if (effectiveKind == RouteKind.ROAD) roadPlan else offRoadPlan

    // Compute normalized @ pip position
    val targetPipNorm: Pair<Float, Float> = remember(progress, originNode) {
        if (progress != null && progress.plan.legs.isNotEmpty()) {
            val idx = progress.currentLegIndex.coerceIn(0, progress.plan.legs.lastIndex)
            val leg = progress.plan.legs[idx]
            val f = progress.legProgressFraction.coerceIn(0f, 1f)
            val px = leg.fromX + (leg.toX - leg.fromX) * f
            val py = leg.fromY + (leg.toY - leg.fromY) * f
            px to py
        } else {
            val ox = (originNode?.worldX?.div(1000f)) ?: 0.5f
            val oy = (originNode?.worldY?.div(1000f)) ?: 0.5f
            ox to oy
        }
    }
    val animPipX by animateFloatAsState(
        targetValue = targetPipNorm.first,
        animationSpec = tween(durationMillis = 420),
        label = "pipX"
    )
    val animPipY by animateFloatAsState(
        targetValue = targetPipNorm.second,
        animationSpec = tween(durationMillis = 420),
        label = "pipY"
    )

    val textMeasurer = rememberTextMeasurer()

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xF7111720),
        border = BorderStroke(2.dp, Color(0xFF80CBC4))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isSiteMap) "Floorplan / Site Map" else "World Map & Travel",
                        color = Color(0xFF80CBC4),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (clockText.isNotBlank()) {
                        Text(clockText, color = Color(0xFFB0BEC5), style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (progress == null) {
                    OutlinedButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Close", fontSize = 11.sp) }
                }
            }

            // Interactive Edge-Relation World Map Canvas
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0C1118),
                border = BorderStroke(1.dp, Color(0xFF283545)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .pointerInput(positionedNodes, progress, originId) {
                            detectTapGestures { offset ->
                                if (progress != null) return@detectTapGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                var bestId: String? = null
                                var bestDist = 48f
                                for (loc in positionedNodes) {
                                    if (loc.id == originId) continue
                                    val nx = (loc.worldX / 1000f) * w
                                    val ny = (loc.worldY / 1000f) * h
                                    val d = hypot((offset.x - nx).toDouble(), (offset.y - ny).toDouble()).toFloat()
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestId = loc.id
                                    }
                                }
                                if (bestId != null) selectedDestId = bestId
                            }
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val byId = positionedNodes.associateBy { it.id }

                    // Subtle coordinate grid
                    val gridStep = 40f
                    var gx = gridStep
                    while (gx < w) {
                        drawLine(Color(0xFF17202B), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                        gx += gridStep
                    }
                    var gy = gridStep
                    while (gy < h) {
                        drawLine(Color(0xFF17202B), Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                        gy += gridStep
                    }

                    // Road edges
                    val drawnPairs = HashSet<String>()
                    for (edge in edges) {
                        if (edge.hidden) continue
                        val key = listOf(edge.fromId, edge.toId).sorted().joinToString("|")
                        if (!drawnPairs.add(key)) continue
                        val u = byId[edge.fromId] ?: continue
                        val v = byId[edge.toId] ?: continue
                        val p1 = Offset((u.worldX / 1000f) * w, (u.worldY / 1000f) * h)
                        val p2 = Offset((v.worldX / 1000f) * w, (v.worldY / 1000f) * h)
                        if (edge.locked) {
                            drawLine(
                                color = Color(0x99E57373),
                                start = p1,
                                end = p2,
                                strokeWidth = 3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                            )
                        } else {
                            drawLine(
                                color = Color(0xFF546E7A),
                                start = p1,
                                end = p2,
                                strokeWidth = 3.5f
                            )
                        }
                        val labelLayout = textMeasurer.measure(
                            text = "${edge.travelMinutes}m",
                            style = TextStyle(color = Color(0xFF78909C), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                        )
                        drawText(
                            textLayoutResult = labelLayout,
                            topLeft = Offset((p1.x + p2.x) / 2f - labelLayout.size.width / 2f, (p1.y + p2.y) / 2f - labelLayout.size.height / 2f)
                        )
                    }

                    // Diagonal dashed preview/active OFF_ROAD route
                    val showDiagonal = (progress?.plan?.routeKind == RouteKind.OFF_ROAD) ||
                        (progress == null && effectiveKind == RouteKind.OFF_ROAD)
                    if (showDiagonal && originNode != null && destNode != null) {
                        drawLine(
                            color = Color(0xFFFFB74D),
                            start = Offset((originNode.worldX / 1000f) * w, (originNode.worldY / 1000f) * h),
                            end = Offset((destNode.worldX / 1000f) * w, (destNode.worldY / 1000f) * h),
                            strokeWidth = 4f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                        )
                    } else if (progress?.plan?.routeKind == RouteKind.ROAD) {
                        for (leg in progress.plan.legs) {
                            drawLine(
                                color = Color(0xFF4FC3F7),
                                start = Offset(leg.fromX * w, leg.fromY * h),
                                end = Offset(leg.toX * w, leg.toY * h),
                                strokeWidth = 5f
                            )
                        }
                    }

                    // Location nodes
                    for (loc in positionedNodes) {
                        val center = Offset((loc.worldX / 1000f) * w, (loc.worldY / 1000f) * h)
                        val isOrigin = loc.id == activeOriginId
                        val isSelected = loc.id == activeDestId
                        val hasQuest = loc.id in questTargetIds
                        val fillColor = when {
                            isOrigin -> Color(0xFF29B6F6)
                            isSelected -> Color(0xFFFFD54F)
                            loc.visited -> Color(0xFF66BB6A)
                            else -> Color(0xFF90A4AE)
                        }
                        if (hasQuest) {
                            drawCircle(
                                color = Color(0xFFFF8A65),
                                radius = 22f,
                                center = center,
                                style = Stroke(width = 3f)
                            )
                        }
                        drawCircle(color = fillColor, radius = if (isOrigin || isSelected) 16f else 13f, center = center)
                        drawCircle(color = Color(0xFF0C1118), radius = 16f, center = center, style = Stroke(width = 2f))

                        val nameLayout = textMeasurer.measure(
                            text = loc.name.take(16),
                            style = TextStyle(
                                color = if (isOrigin || isSelected) Color.White else Color(0xFFCFD8DC),
                                fontSize = 10.sp,
                                fontWeight = if (isOrigin || isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        )
                        val lx = (center.x - nameLayout.size.width / 2f).coerceIn(4f, (w - nameLayout.size.width - 4f).coerceAtLeast(4f))
                        val ly = (center.y + 18f).coerceAtMost(h - nameLayout.size.height - 2f)
                        drawText(nameLayout, topLeft = Offset(lx, ly))
                    }

                    // Animated '@' Player Pip
                    val pipCenter = Offset(animPipX * w, animPipY * h)
                    drawCircle(color = Color(0xFF0D1B2A), radius = 15f, center = pipCenter)
                    drawCircle(color = Color(0xFFFFEE58), radius = 15f, center = pipCenter, style = Stroke(width = 3f))
                    val pipGlyph = textMeasurer.measure(
                        text = "@",
                        style = TextStyle(
                            color = Color(0xFFFFEE58),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    )
                    drawText(
                        pipGlyph,
                        topLeft = Offset(pipCenter.x - pipGlyph.size.width / 2f, pipCenter.y - pipGlyph.size.height / 2f)
                    )
                }
            }

            // Bottom route planner OR encounter card
            if (progress != null && progress.pausedForEncounter) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1A222D),
                    border = BorderStroke(1.dp, Color(0xFFFFB74D)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            progress.pendingEncounterTitle.ifBlank { "Road Encounter" },
                            color = Color(0xFFFFB74D),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            progress.pendingEncounterText,
                            color = Color(0xFFECEFF1),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            when (progress.pendingEncounterKind) {
                                EncKind.COMBAT.name -> {
                                    Button(
                                        onClick = { onResolveEncounter("FIGHT") },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Fight!", fontSize = 12.sp) }
                                    OutlinedButton(
                                        onClick = onTurnBack,
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Turn Back", fontSize = 12.sp) }
                                }
                                EncKind.MERCHANT.name, EncKind.NPC_TRAVELER.name -> {
                                    Button(
                                        onClick = { onResolveEncounter("TALK") },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Engage", fontSize = 12.sp) }
                                    FilledTonalButton(
                                        onClick = { onResolveEncounter("CONTINUE") },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Pass On", fontSize = 12.sp) }
                                }
                                else -> {
                                    Button(
                                        onClick = { onResolveEncounter("CONTINUE") },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Continue", fontSize = 12.sp) }
                                    FilledTonalButton(
                                        onClick = onMakeCamp,
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Camp (60m)", fontSize = 11.sp) }
                                    OutlinedButton(
                                        onClick = onTurnBack,
                                        enabled = !busy
                                    ) { Text("Turn Back", fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                }
            } else if (progress != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "En route to ${destNode?.name ?: "destination"} · Leg ${progress.currentLegIndex + 1}/${progress.plan.legs.size} (${progress.elapsedMinutes}m elapsed)",
                        color = Color(0xFFB0BEC5),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onAdvanceLeg,
                        enabled = !busy
                    ) { Text(if (busy) "..." else "Continue", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = onTurnBack,
                        enabled = !busy
                    ) { Text("Turn Back", fontSize = 11.sp) }
                }
            } else if (destNode != null && selectedPlan != null) {
                if (!isSiteMap) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { routeKind = RouteKind.ROAD },
                            enabled = roadPlan != null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (roadPlan != null) "Roads (${roadPlan.totalMinutes}m)" else "Roads (Blocked)",
                                fontSize = 11.sp,
                                maxLines = 1,
                                color = if (effectiveKind == RouteKind.ROAD) Color(0xFF80CBC4) else Color(0xFFB0BEC5)
                            )
                        }
                        FilledTonalButton(
                            onClick = { routeKind = RouteKind.OFF_ROAD },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Direct Off-Road (${offRoadPlan?.totalMinutes ?: 0}m)",
                                fontSize = 11.sp,
                                maxLines = 1,
                                color = if (effectiveKind == RouteKind.OFF_ROAD) Color(0xFFFFB74D) else Color(0xFFB0BEC5)
                            )
                        }
                    }
                    if (effectiveKind == RouteKind.OFF_ROAD && selectedPlan.bypassedIds.isNotEmpty()) {
                        val bypassedNames = selectedPlan.bypassedIds.mapNotNull { bid ->
                            positionedNodes.firstOrNull { it.id == bid }?.name
                        }
                        if (bypassedNames.isNotEmpty()) {
                            Text(
                                "Bypasses: ${bypassedNames.joinToString(", ")} · Risk: ${selectedPlan.encounterRiskLabel}",
                                color = Color(0xFFFFCC80),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    } else {
                        Text(
                            "${destNode.name} · ${destNode.terrain.ifBlank { "road" }} · Encounter risk: ${selectedPlan.encounterRiskLabel}",
                            color = Color(0xFF90A4AE),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                } else {
                    Text(
                        "${destNode.name} — ${destNode.region.ifBlank { "Linked area" }}",
                        color = Color(0xFF90A4AE),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = { onStartTravel(selectedPlan) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isSiteMap) "Go to ${destNode.name}" else "Set Out to ${destNode.name} (${selectedPlan.totalMinutes}m)")
                }
            } else {
                Text(
                    "Tap any node on the map to plot a road or direct off-road route.",
                    color = Color(0xFF90A4AE),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
