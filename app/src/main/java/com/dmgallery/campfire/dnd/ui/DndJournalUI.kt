package com.dmgallery.campfire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
    myNotes: String = "",
    onSaveMyNotes: (String) -> Unit = {},
    onDismiss: () -> Unit,
    storyQuests: List<QuestJournalItem>? = null,
    storyPeople: List<NpcJournalItem>? = null,
    activeCrawl: ActiveCrawlState? = null,
    worldChangesAndRumors: List<WorldChangeAndRumorItem> = emptyList(),
    unattachedClues: List<UnattachedClueJournalItem> = emptyList(),
    visitedPlaces: List<VisitedPlaceJournalItem> = emptyList(),
    onPinQuest: (String) -> Unit = {},
    mapSnapshot: TieredMapSnapshot? = null,
    onTravelToLocation: (TieredMapNode) -> Unit = {},
    chatMessages: List<ChatMessage> = emptyList(),
    tabUnreads: Map<String, Int> = emptyMap(),
    onTabSelected: (String) -> Unit = {},
    onSpeak: (text: String, speakerName: String) -> Unit = { _, _ -> },
    isSpeakingText: (String) -> Boolean = { false },
    onStopSpeaking: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val clampedTab = selectedTab.coerceIn(0, 3)

    val tabKeys = remember {
        listOf(
            JournalTabCounts.TAB_QUESTS to "Notes",
            JournalTabCounts.TAB_PEOPLE to "People",
            JournalTabCounts.TAB_MAP to "Places",
            JournalTabCounts.TAB_LOG to "Log"
        )
    }

    LaunchedEffect(clampedTab) {
        onTabSelected(tabKeys[clampedTab].first)
    }

    val quests = storyQuests.orEmpty()
    val metNpcs = storyPeople.orEmpty()
    val worldMap = remember(entries) { WorldMap.buildLayout(entries) }
    val resolvedVisitedPlaces = visitedPlaces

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
                    "📖 Adventurer's Journal",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            TabRow(selectedTabIndex = clampedTab) {
                tabKeys.forEachIndexed { i, (key, title) ->
                    val unread = tabUnreads[key] ?: 0
                    Tab(
                        selected = clampedTab == i,
                        onClick = { selectedTab = i },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                if (unread > 0) {
                                    Badge {
                                        Text(if (unread > 99) "99+" else "$unread")
                                    }
                                }
                            }
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (clampedTab) {
                    0 -> JournalQuestsTab(
                        quests = quests,
                        activeCrawl = activeCrawl,
                        unattachedClues = unattachedClues,
                        worldChangesAndRumors = worldChangesAndRumors,
                        onPinQuest = onPinQuest
                    )
                    1 -> JournalPeopleTab(metNpcs)
                    2 -> JournalVisitedAndMapTab(
                        visitedPlaces = resolvedVisitedPlaces,
                        layout = worldMap,
                        snapshot = mapSnapshot,
                        onTravelToLocation = onTravelToLocation
                    )
                    else -> JournalLogTab(
                        messages = chatMessages,
                        onSpeak = onSpeak,
                        isSpeakingText = isSpeakingText,
                        onStopSpeaking = onStopSpeaking
                    )
                }
            }
        }
    }
}

@Composable
fun JournalLogTab(
    messages: List<ChatMessage>,
    onSpeak: (text: String, speakerName: String) -> Unit = { _, _ -> },
    isSpeakingText: (String) -> Boolean = { false },
    onStopSpeaking: () -> Unit = {}
) {
    val grouped = remember(messages.size, messages.lastOrNull()?.text, messages.lastOrNull()?.stats) {
        groupDndMessages(messages, isDndMode = true)
    }
    if (grouped.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "No adventure log entries yet.",
                color = MaterialTheme.colorScheme.outline,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(grouped.size) {
        if (grouped.isNotEmpty()) {
            listState.scrollToItem(grouped.lastIndex)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 6.dp)
    ) {
        items(grouped) { chatItem ->
            when (chatItem) {
                is DndChatItem.CombatGroup -> {
                    CollapsibleCombatLogCard(sessionGroup = chatItem.sessionGroup)
                }
                is DndChatItem.SingleMessage -> {
                    val m = chatItem.message
                    val parsed = remember(m.text) { DmReplyParser.parse(m.text) }
                    val isRoll = m.text.contains("[ROLL]") && m.fromUser
                    val archived = if (!m.fromUser && m.stats == "ConversationCard") {
                        remember(m.text) { com.dmgallery.campfire.dnd.ui.ArchivedConversationPayload.fromJsonString(m.text) }
                    } else null

                    when {
                        isRoll -> {
                            val rollPart = "[ROLL]" + m.text.substringAfter("[ROLL]")
                            RollCardView(cardText = rollPart, showDc = DndConfig.SHOW_DC)
                        }
                        archived != null -> {
                            com.dmgallery.campfire.dnd.ui.ArchivedConversationCard(
                                payload = archived,
                                onSpeak = onSpeak,
                                isSpeakingText = isSpeakingText,
                                onStopSpeaking = onStopSpeaking
                            )
                        }
                        else -> {
                            val display = if (!m.fromUser) parsed.narration.ifBlank { m.text } else m.text
                            if (display.isNotBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (m.fromUser) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = if (m.fromUser) "You" else "Narrator",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (m.fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(text = display, style = MaterialTheme.typography.bodySmall)
                                        if (m.stats.isNotBlank() && m.stats !in setOf("Combat", "CombatRecord", "ConversationCard", "PropInteraction") && !m.stats.contains("first text")) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = m.stats,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
    }
}

@Composable
fun JournalQuestsTab(
    quests: List<QuestJournalItem>,
    activeCrawl: ActiveCrawlState? = null,
    unattachedClues: List<UnattachedClueJournalItem> = emptyList(),
    worldChangesAndRumors: List<WorldChangeAndRumorItem> = emptyList(),
    onPinQuest: (String) -> Unit = {}
) {
    if (quests.isEmpty() && activeCrawl == null && unattachedClues.isEmpty() && worldChangesAndRumors.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No notes or leads recorded yet.", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (activeCrawl != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "⚔️ ${activeCrawl.siteName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            "${activeCrawl.targetRoomName} • ${activeCrawl.objectiveText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            val activeQuests = quests.filter { it.status == "active" }
            val offeredQuests = quests.filter { it.status == "offered" }
            val leadQuests = quests.filter { it.status == "lead" }
            val resolvedQuests = quests.filter { it.status == "completed" || it.status == "failed" }
            val questSections = listOf(
                "Active" to activeQuests,
                "Offered" to offeredQuests,
                "Leads" to leadQuests,
                "Completed & Failed" to resolvedQuests
            ).filter { it.second.isNotEmpty() }

            questSections.forEach { (sectionTitle, sectionQuests) ->
                Text(
                    sectionTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                )
                sectionQuests.forEach { quest ->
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
                            if (quest.status == "active" && quest.rawQuestId.isNotBlank()) {
                                TextButton(
                                    onClick = { onPinQuest(quest.rawQuestId) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        if (quest.isPinned) "📌 Pinned" else "Pin",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            val (bgColor, fgColor) = when (quest.status) {
                                "completed" -> Color(0xFFE8F5E9) to Color(0xFF2E7D32)
                                "failed" -> Color(0xFFFFEBEE) to Color(0xFFC62828)
                                "lead" -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                                else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                            }
                            val statusLabel = when (quest.status) {
                                "lead" -> "Lead"
                                else -> quest.status.replaceFirstChar { it.uppercase() }
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = bgColor
                            ) {
                                Text(
                                    statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = fgColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (!quest.worldOutcomeSummary.isNullOrBlank()) {
                            Text(
                                quest.worldOutcomeSummary,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (quest.giverName.isNotBlank() || quest.targetPlaceName.isNotBlank()) {
                            val details = listOfNotNull(
                                quest.giverName.takeIf { it.isNotBlank() }?.let { "From: $it" },
                                quest.targetPlaceName.takeIf { it.isNotBlank() }?.let { "Where: $it" }
                            ).joinToString(" • ")
                            Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }

                        val goalDuplicatesStep = quest.steps.any { it.text.trim().equals(quest.goal.trim(), ignoreCase = true) }
                        if (quest.goal.isNotBlank() && !goalDuplicatesStep) {
                            Text(
                                quest.goal,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        val briefing = quest.briefing
                        if (briefing != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "Notes",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    if (briefing.target.isNotBlank()) {
                                        Text("Target: ${briefing.target}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (briefing.exitOrRendezvous.isNotBlank()) {
                                        Text("Rendezvous: ${briefing.exitOrRendezvous}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (briefing.successCondition.isNotBlank()) {
                                        Text("Goal: ${briefing.successCondition}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (briefing.crew.isNotEmpty()) {
                                        Text(
                                            "Companions: " + briefing.crew.joinToString(" • ") { "${it.name} (${it.jobSummary})" },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    if (briefing.planSteps.isNotEmpty()) {
                                        briefing.planSteps.forEach { ps ->
                                            val icon = if (ps.completed) "✅" else "▸"
                                            Text(
                                                "$icon ${ps.text}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (!ps.completed) FontWeight.Medium else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (quest.steps.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            quest.steps.forEach { step ->
                                val isDone = step.status == "DONE"
                                val isActive = step.status == "ACTIVE"
                                val checkPrefix = if (isDone) "✓ " else "○ "
                                val textColor = if (isActive) MaterialTheme.colorScheme.primary else if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline
                                val textWeight = if (isActive) FontWeight.Bold else FontWeight.Normal

                                Column(modifier = Modifier.padding(start = 4.dp, top = 2.dp)) {
                                    Text(
                                        "$checkPrefix${step.text}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = textWeight,
                                        color = textColor
                                    )
                                }
                            }
                        } else if (quest.nextStep.isNotBlank()) {
                            Text(
                                quest.nextStep,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (quest.rewardSummary.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text("🏆 Promised: ${quest.rewardSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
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

            if (unattachedClues.isNotEmpty()) {
                Text(
                    "Clues Found",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        unattachedClues.forEach { clue ->
                            val wherePart = if (clue.locationName.isNotBlank()) " (${clue.locationName})" else ""
                            Text(
                                "• ${clue.title}$wherePart: ${clue.text}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            if (worldChangesAndRumors.isNotEmpty()) {
                Text(
                    "Heard & Witnessed",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
                worldChangesAndRumors.forEach { item ->
                    val isRumor = item.kind == "RUMOR"
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isRumor) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                if (isRumor) "🗣️ ${item.title}" else "🌍 ${item.title}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(item.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun JournalWorldAndRumorsTab(items: List<WorldChangeAndRumorItem>) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No known rumors or world changes yet.", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items.forEach { item ->
                val isRumor = item.kind == "RUMOR"
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = if (isRumor) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (isRumor) "🗣️ ${item.title}" else "🌍 ${item.title}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(item.detail, style = MaterialTheme.typography.bodySmall)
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
                            val rivalSuffix = if (npc.isRival) " • Rival" else ""
                            Text("${npc.role}$rivalSuffix", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }

                        if (npc.shopName.isNotBlank() && npc.shopWares.isNotEmpty()) {
                            Text(
                                "${npc.shopName}: ${npc.shopWares.take(3).joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (npc.lastInteraction.isNotBlank()) {
                            Text("Last interaction: ${npc.lastInteraction}", style = MaterialTheme.typography.bodySmall)
                        }

                        if (npc.learnedNotes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Notes:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                                npc.learnedNotes.forEach { note ->
                                    Text("• $note", style = MaterialTheme.typography.bodySmall)
                                }
                            }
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
                    if (npc.isRival) Text("Status: Active Rival", fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
                    Text("Attitude: ${npc.attitudeWord.replaceFirstChar { it.uppercase() }}", fontWeight = FontWeight.Bold)
                    if (npc.personality.isNotBlank()) Text("Personality: ${npc.personality}")
                    if (npc.shopName.isNotBlank() && npc.shopWares.isNotEmpty()) {
                        Text("${npc.shopName} Wares:", fontWeight = FontWeight.Bold)
                        npc.shopWares.forEach { ware ->
                            Text("• $ware")
                        }
                    }
                    if (npc.motivation.isNotBlank()) Text("Motivation: ${npc.motivation}")
                    if (npc.lastSeenLocation.isNotBlank()) Text("Last seen at: ${npc.lastSeenLocation}")
                    Text("Recent activity: ${npc.lastInteraction}")
                    if (npc.learnedNotes.isNotEmpty()) {
                        Text("Known notes:", fontWeight = FontWeight.Bold)
                        npc.learnedNotes.forEach { note ->
                            Text("• $note")
                        }
                    }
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
fun JournalVisitedAndMapTab(
    visitedPlaces: List<VisitedPlaceJournalItem>,
    layout: WorldMapLayout,
    snapshot: TieredMapSnapshot? = null,
    onTravelToLocation: (TieredMapNode) -> Unit = {}
) {
    var showMap by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !showMap,
                onClick = { showMap = false },
                label = { Text("Places Visited (${visitedPlaces.size})", style = MaterialTheme.typography.labelSmall) }
            )
            FilterChip(
                selected = showMap,
                onClick = { showMap = true },
                label = { Text("Travel Map", style = MaterialTheme.typography.labelSmall) }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (showMap) {
                JournalMapTab(
                    layout = layout,
                    snapshot = snapshot,
                    onTravelToLocation = onTravelToLocation
                )
            } else if (visitedPlaces.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No places visited yet.",
                        color = MaterialTheme.colorScheme.outline,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    visitedPlaces.forEach { place ->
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
                                        place.name,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (place.controllingFaction.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                place.controllingFaction,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                if (place.description.isNotBlank()) {
                                    Text(place.description, style = MaterialTheme.typography.bodyMedium)
                                }

                                if (place.peopleLastSeen.isNotEmpty()) {
                                    Text(
                                        "Seen here: ${place.peopleLastSeen.joinToString(", ")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                if (place.recentNotes.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "Notes:",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                        place.recentNotes.forEach { note ->
                                            Text("• $note", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                place.name,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (place.lockedReason.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFFC62828).copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        "🔒 Locked",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFC62828),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (place.lockedReason.isNotBlank()) {
                            Text(
                                place.lockedReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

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
fun JournalMapTab(
    layout: WorldMapLayout,
    snapshot: TieredMapSnapshot? = null,
    onTravelToLocation: (TieredMapNode) -> Unit = {}
) {
    if (snapshot != null && (snapshot.worldMap.nodes.isNotEmpty() || snapshot.locationMap != null || snapshot.dungeonMap != null)) {
        var selectedTier by remember(snapshot.defaultTier) { mutableStateOf(snapshot.defaultTier) }
        val activeGraph = when (selectedTier) {
            MapTier.DUNGEON -> snapshot.dungeonMap ?: snapshot.locationMap ?: snapshot.worldMap
            MapTier.LOCATION -> snapshot.locationMap ?: snapshot.worldMap
            MapTier.WORLD -> snapshot.worldMap
        }

        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 3-Tier Breadcrumb Switcher: World > Location > Dungeon
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = activeGraph.tier == MapTier.WORLD,
                    onClick = { selectedTier = MapTier.WORLD },
                    label = { Text("🌍 World", style = MaterialTheme.typography.labelSmall) }
                )
                if (snapshot.locationMap != null) {
                    Text("›", color = MaterialTheme.colorScheme.outline)
                    FilterChip(
                        selected = activeGraph.tier == MapTier.LOCATION,
                        onClick = { selectedTier = MapTier.LOCATION },
                        label = { Text("🏘️ ${snapshot.locationMap.title.removeSuffix(" Map")}", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (snapshot.dungeonMap != null) {
                    Text("›", color = MaterialTheme.colorScheme.outline)
                    FilterChip(
                        selected = activeGraph.tier == MapTier.DUNGEON,
                        onClick = { selectedTier = MapTier.DUNGEON },
                        label = { Text("⚔️ ${snapshot.dungeonMap.title}", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            if (activeGraph.subtitle.isNotBlank()) {
                Text(
                    activeGraph.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                activeGraph.nodes.forEach { node ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            node.current -> MaterialTheme.colorScheme.primaryContainer
                            node.isObjectiveRoom -> MaterialTheme.colorScheme.tertiaryContainer
                            node.visited -> MaterialTheme.colorScheme.surfaceVariant
                            else -> MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            if (node.current) 2.dp else 1.dp,
                            if (node.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val icon = when {
                                    node.current -> "@ "
                                    node.isObjectiveRoom -> "★ "
                                    node.visited -> "■ "
                                    else -> "? "
                                }
                                Text(
                                    "$icon${node.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (node.hasActiveQuest) {
                                    Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                        Text("Quest", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                }
                            }
                            if (node.description.isNotBlank()) {
                                Text(node.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (node.npcNames.isNotEmpty()) {
                                Text("NPCs: ${node.npcNames.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            if (node.poiNames.isNotEmpty()) {
                                Text("POIs: ${node.poiNames.joinToString(" • ")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            if (node.reachableFromCurrent && activeGraph.tier == MapTier.WORLD && activeGraph.nodes.size >= 2) {
                                val timeLabel = if (node.travelMinutesFromCurrent >= 60) "${node.travelMinutesFromCurrent / 60}h ${node.travelMinutesFromCurrent % 60}m" else "${node.travelMinutesFromCurrent}m"
                                OutlinedButton(
                                    onClick = { onTravelToLocation(node) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                ) {
                                    Text("Travel here ($timeLabel)", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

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
        QuestJournalItem("1", "Missing Cargo", "active", "Track down the missing supply shipment", "Inspect the old warehouse", listOf("Boot prints near the gate", "Crate stamped with a red crest")),
        QuestJournalItem("2", "Border Patrol", "completed", "Clear the roadblock", "", listOf("Cleared the ambush"))
    )
    MaterialTheme { Surface { JournalQuestsTab(quests) } }
}

@Preview
@Composable
fun PeopleTabPreview() {
    val npcs = listOf(
        NpcJournalItem("1", "Maren Cole", "Quartermaster", "friendly", 3, "Shared the manifest discrepancy", "Harbor Depot", listOf(NpcLink("Harbor Master", "owes money to", false))),
        NpcJournalItem("2", "Harbor Master", "Port Official", "wary", -3, "Refused to open the ledger", "Customs House", emptyList())
    )
    MaterialTheme { Surface { JournalPeopleTab(npcs) } }
}

@Preview
@Composable
fun PlacesTabPreview() {
    val places = listOf(
        PlaceJournalItem("1", "Harbor Depot", "Lanterns sway over stacked crates.", listOf("Maren Cole")),
        PlaceJournalItem("2", "Old Warehouse", "Weathered timber building near the water.", listOf("Lookout"))
    )
    MaterialTheme { Surface { JournalPlacesTab(places) } }
}

@Preview
@Composable
fun MyNotesTabPreview() {
    MaterialTheme { Surface { JournalMyNotesTab("Remember to check the potion in the chest.", {}) } }
}
