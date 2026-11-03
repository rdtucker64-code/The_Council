package com.dmgallery.campfire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndJournalScreen(
    entries: List<KbEntryEntity>,
    myNotes: String,
    onSaveMyNotes: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable { mutableStateOf(0) }

    val quests = remember(entries) { DndJournal.extractQuests(entries) }
    val metNpcs = remember(entries) { DndJournal.extractMetNpcs(entries) }
    val places = remember(entries) { DndJournal.extractPlaces(entries) }
    val worldMap = remember(entries) { WorldMap.buildLayout(entries) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxHeight(0.95f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "📖 Campaign Journal",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                listOf("Quests", "People", "Places", "Map", "My Notes").forEachIndexed { i, title ->
                    Tab(
                        selected = selectedTab == i,
                        onClick = { selectedTab = i },
                        text = { Text(title, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (selectedTab) {
                    0 -> JournalQuestsTab(quests)
                    1 -> JournalPeopleTab(metNpcs)
                    2 -> JournalPlacesTab(places)
                    3 -> JournalMapTab(worldMap)
                    else -> JournalMyNotesTab(myNotes, onSaveMyNotes)
                }
            }
        }
    }
}

@Composable
fun JournalQuestsTab(quests: List<QuestJournalItem>) {
    if (quests.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No quests yet", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            quests.forEach { quest ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                quest.title,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            val (bgColor, fgColor) = when (quest.status) {
                                "completed" -> Color(0xFFE8F5E9) to Color(0xFF2E7D32)
                                "failed" -> Color(0xFFFFEBEE) to Color(0xFFC62828)
                                else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = bgColor
                            ) {
                                Text(
                                    quest.status.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = fgColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (quest.giverName.isNotBlank() || quest.targetPlaceName.isNotBlank()) {
                            val details = listOfNotNull(
                                quest.giverName.takeIf { it.isNotBlank() }?.let { "Giver: $it" },
                                quest.targetPlaceName.takeIf { it.isNotBlank() }?.let { "Target: $it" }
                            ).joinToString(" • ")
                            Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }

                        if (quest.deadlineSummary.isNotBlank()) {
                            Text("⏳ ${quest.deadlineSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                        }

                        if (quest.goal.isNotBlank()) {
                            Text(
                                "Goal: ${quest.goal}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        // Every step in order with checkmark for completed and highlight for active
                        if (quest.steps.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Steps:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.outline
                            )
                            quest.steps.forEach { step ->
                                val isDone = step.status == "DONE"
                                val isActive = step.status == "ACTIVE"
                                val checkPrefix = if (isDone) "✓ " else "○ "
                                val textColor = if (isActive) MaterialTheme.colorScheme.primary else if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline
                                val textWeight = if (isActive) FontWeight.Bold else FontWeight.Normal

                                Column(modifier = Modifier.padding(start = 4.dp, top = 2.dp)) {
                                    Text(
                                        "$checkPrefix${step.idx}. ${step.text}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = textWeight,
                                        color = textColor
                                    )
                                    if (isActive && step.routes.isNotEmpty()) {
                                        Text(
                                            "Routes: ${step.routes.joinToString(" OR ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.padding(start = 16.dp, top = 1.dp)
                                        )
                                    }
                                }
                            }
                        } else if (quest.nextStep.isNotBlank()) {
                            Text(
                                "Next step: ${quest.nextStep}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (quest.rewardSummary.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text("🏆 Reward: ${quest.rewardSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
                        }

                        if (quest.clues.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Clues Found:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.outline
                            )
                            quest.clues.forEach { clue ->
                                Text("• $clue", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun JournalPeopleTab(npcs: List<NpcJournalItem>) {
    var selectedNpc by remember { mutableStateOf<NpcJournalItem?>(null) }

    if (npcs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No people met yet", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            npcs.forEach { npc ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedNpc = npc },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                npc.name,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            val attitudeColor = when (npc.attitudeWord) {
                                "hostile" -> Color(0xFFC62828)
                                "wary" -> Color(0xFFE65100)
                                "friendly" -> Color(0xFF2E7D32)
                                "devoted" -> Color(0xFF1565C0)
                                else -> MaterialTheme.colorScheme.outline
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = attitudeColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    npc.attitudeWord.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = attitudeColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (npc.role.isNotBlank()) {
                            Text(npc.role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }

                        if (npc.lastInteraction.isNotBlank()) {
                            Text("Last interaction: ${npc.lastInteraction}", style = MaterialTheme.typography.bodySmall)
                        }

                        if (npc.lastSeenLocation.isNotBlank() && npc.lastSeenLocation != "Unknown") {
                            Text("Last seen at: ${npc.lastSeenLocation}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }

                        if (npc.links.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                npc.links.forEach { link ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            "${link.relation} ${link.otherName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (selectedNpc != null) {
        val npc = selectedNpc!!
        AlertDialog(
            onDismissRequest = { selectedNpc = null },
            title = { Text(npc.name) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (npc.role.isNotBlank()) Text("Role: ${npc.role}", fontWeight = FontWeight.Bold)
                    Text("Attitude: ${npc.attitudeWord.replaceFirstChar { it.uppercase() }}", fontWeight = FontWeight.Bold)
                    if (npc.personality.isNotBlank()) Text("Personality: ${npc.personality}")
                    if (npc.motivation.isNotBlank()) Text("Motivation: ${npc.motivation}")
                    if (npc.lastSeenLocation.isNotBlank()) Text("Last seen at: ${npc.lastSeenLocation}")
                    Text("Recent activity: ${npc.lastInteraction}")
                    if (npc.links.isNotEmpty()) {
                        Text("Relationships:", fontWeight = FontWeight.Bold)
                        npc.links.forEach { link ->
                            Text("• ${link.relation} ${link.otherName}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedNpc = null }) { Text("Close") }
            }
        )
    }
}

@Composable
fun JournalPlacesTab(places: List<PlaceJournalItem>) {
    if (places.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No places visited yet", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            places.forEach { place ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            place.name,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )

                        if (place.description.isNotBlank()) {
                            Text(place.description, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (place.peopleLastSeen.isNotEmpty()) {
                            Text(
                                "People last seen here: ${place.peopleLastSeen.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun JournalMyNotesTab(
    myNotes: String,
    onSaveMyNotes: (String) -> Unit
) {
    var text by remember(myNotes) { mutableStateOf(myNotes) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "Personal Notes (Private to you)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline
        )

        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                onSaveMyNotes(it)
            },
            placeholder = { Text("Write your personal notes here... (Not shared with DM or Scribe)") },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(12.dp)
        )
    }
}

// ---- WORLD MAP ----

private val MAP_CELL_W = 132.dp
private val MAP_CELL_H = 92.dp
private val MAP_NODE_W = 116.dp
private val MAP_NODE_H = 52.dp
private val MAP_PAD = 12.dp

/** Spoiler-safe stand-in for an unexplored place's name, roughly the same length. */
private fun fogText(name: String): String {
    val shades = "░▒▓"
    return name.take(14).mapIndexed { i, c -> if (c == ' ') ' ' else shades[(c.code + i) % shades.length] }.joinToString("")
}

@Composable
fun JournalMapTab(layout: WorldMapLayout) {
    if (layout.nodes.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No map yet. Explore the world to fill it in.", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    var selectedId by remember(layout) { mutableStateOf(layout.currentNode?.id ?: layout.nodes.firstOrNull { it.visited }?.id) }
    val selected = layout.nodes.firstOrNull { it.id == selectedId }
    val visitedCount = layout.nodes.count { it.visited }

    val mono = FontFamily.Monospace
    val trail = MaterialTheme.colorScheme.onSurfaceVariant
    val parchment = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val density = LocalDensity.current

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "@ you   ■ visited   ▒ unexplored",
                fontFamily = mono,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.weight(1f)
            )
            Text(
                "$visitedCount/${layout.nodes.size} explored",
                fontFamily = mono,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(parchment)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
        ) {
            val hScroll = rememberScrollState()
            val vScroll = rememberScrollState()
            val mapW = MAP_CELL_W * maxOf(layout.cols, 1f) + MAP_PAD * 2
            val mapH = MAP_CELL_H * maxOf(layout.rows, 1) + MAP_PAD * 2
            val viewW = maxWidth
            val viewH = maxHeight

            fun centerX(n: MapNode) = MAP_PAD + MAP_CELL_W * n.col + MAP_CELL_W / 2
            fun centerY(n: MapNode) = MAP_PAD + MAP_CELL_H * n.row + MAP_CELL_H / 2

            // Start with the player's position in view.
            LaunchedEffect(layout) {
                val here = layout.currentNode ?: return@LaunchedEffect
                with(density) {
                    hScroll.scrollTo((centerX(here) - viewW / 2).toPx().toInt().coerceAtLeast(0))
                    vScroll.scrollTo((centerY(here) - viewH / 2).toPx().toInt().coerceAtLeast(0))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(hScroll)
                    .verticalScroll(vScroll)
            ) {
                Box(modifier = Modifier.size(width = maxOf(mapW, viewW), height = maxOf(mapH, viewH))) {
                    val byId = layout.nodes.associateBy { it.id }

                    // Trails, drawn as dotted lines like a hand-drawn ASCII path.
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val dots = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx()))
                        layout.edges.forEach { e ->
                            val a = byId[e.from] ?: return@forEach
                            val b = byId[e.to] ?: return@forEach
                            val known = a.visited && b.visited
                            drawLine(
                                color = trail.copy(alpha = if (known) 0.7f else 0.25f),
                                start = Offset(centerX(a).toPx(), centerY(a).toPx()),
                                end = Offset(centerX(b).toPx(), centerY(b).toPx()),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = dots
                            )
                        }
                    }

                    layout.nodes.forEach { node ->
                        val isSelected = node.id == selectedId
                        val borderColor = when {
                            node.current -> MaterialTheme.colorScheme.primary
                            isSelected -> MaterialTheme.colorScheme.tertiary
                            node.visited -> MaterialTheme.colorScheme.outline
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (node.current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(if (node.current || isSelected) 2.dp else 1.dp, borderColor),
                            modifier = Modifier
                                .offset(x = centerX(node) - MAP_NODE_W / 2, y = centerY(node) - MAP_NODE_H / 2)
                                .size(MAP_NODE_W, MAP_NODE_H)
                                .alpha(if (node.visited) 1f else 0.6f)
                                .clickable { selectedId = node.id }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                                if (node.visited) {
                                    Text(
                                        (if (node.current) "@ " else "■ ") + node.name,
                                        fontFamily = mono,
                                        fontWeight = if (node.current) FontWeight.Bold else FontWeight.Normal,
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (node.current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    Text(
                                        "? " + fogText(node.name),
                                        fontFamily = mono,
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip,
                                        color = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.blur(2.5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selected != null) {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (selected.visited) {
                        Text(
                            selected.name + if (selected.current) "  (you are here)" else "",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (selected.description.isNotBlank()) {
                            Text(selected.description, style = MaterialTheme.typography.bodyMedium)
                        }
                        val near = layout.neighbours(selected.id)
                        if (near.isNotEmpty()) {
                            val known = near.filter { it.visited }.map { it.name }
                            val unknown = near.count { !it.visited }
                            val parts = known + if (unknown > 0) listOf(if (unknown == 1) "1 unexplored path" else "$unknown unexplored paths") else emptyList()
                            Text(
                                "Leads to: ${parts.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else {
                        Text("Unexplored", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "You haven't been here yet. Travel there to reveal it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

// ---- PREVIEWS ----

@Preview
@Composable
fun QuestsTabPreview() {
    val quests = listOf(
        QuestJournalItem("1", "Rescue the Baker", "active", "Find Tilda Marsh's missing flour supplier", "Investigate the old mill", listOf("Footprints leading to the forest", "Sack marked with skull")),
        QuestJournalItem("2", "Goblin Pest Control", "completed", "Clear goblin camp", "", listOf("Defeated Goblin Boss"))
    )
    MaterialTheme { Surface { JournalQuestsTab(quests) } }
}

@Preview
@Composable
fun PeopleTabPreview() {
    val npcs = listOf(
        NpcJournalItem("1", "Tilda Marsh", "Baker", "friendly", 3, "Admitted flour went missing", "Oakhollow Bakery", listOf(NpcLink("Mayor Hale", "owes money to", false))),
        NpcJournalItem("2", "Mayor Hale", "Town Mayor", "wary", -3, "Refused to speak with you", "Town Hall", emptyList())
    )
    MaterialTheme { Surface { JournalPeopleTab(npcs) } }
}

@Preview
@Composable
fun PlacesTabPreview() {
    val places = listOf(
        PlaceJournalItem("1", "Oakhollow Bakery", "Tilda is nervously kneading dough.", listOf("Tilda Marsh")),
        PlaceJournalItem("2", "Old Mill", "Abandoned stone building near the river.", listOf("Goblin Scout"))
    )
    MaterialTheme { Surface { JournalPlacesTab(places) } }
}

@Preview
@Composable
fun MyNotesTabPreview() {
    MaterialTheme { Surface { JournalMyNotesTab("Remember to check the potion in the chest.", {}) } }
}
