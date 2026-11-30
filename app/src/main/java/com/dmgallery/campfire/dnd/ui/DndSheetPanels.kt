package com.dmgallery.campfire

import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@Composable
fun PlayerStickyHeader(
    sheet: CharacterSheet,
    onExpandClick: () -> Unit = {}
) {
    val frac = if (sheet.hpMax > 0) (sheet.hp.toFloat() / sheet.hpMax).coerceIn(0f, 1f) else 0f
    val barColor = when {
        frac > 0.5f -> Color(0xFF4CAF50)
        frac > 0.25f -> Color(0xFFFF9800)
        else -> Color(0xFFE53935)
    }

    Surface(
        onClick = onExpandClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Row 1: Top Left (Player Name | Level | Class) & Top Right (HP current/total)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val playerClass = sheet.cls.ifBlank { "Adventurer" }
                Text(
                    text = "${sheet.name} | Level ${sheet.level} | $playerClass",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                val animatedHp by animateIntAsState(targetValue = sheet.hp, label = "hpAnim")
                Text(
                    text = "HP $animatedHp/${sheet.hpMax}${if (sheet.tempHp > 0) " (+${sheet.tempHp})" else ""}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (sheet.hp == 0) Color(0xFFE53935) else barColor
                )
            }

            // Death Save pips if 0 HP
            if (sheet.hp == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Succ: ", style = MaterialTheme.typography.labelSmall)
                    repeat(3) { i ->
                        val filled = i < sheet.deathSaveSuccesses
                        Text(if (filled) "●" else "○", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4CAF50))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Fail: ", style = MaterialTheme.typography.labelSmall)
                    repeat(3) { i ->
                        val filled = i < sheet.deathSaveFailures
                        Text(if (filled) "●" else "○", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE53935))
                    }
                }
            }

            // Row 2: Bottom row (Gold, Hit Dice, Spell Slots if present, Conditions if any)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text(
                        CampaignAliasResolver.getActiveSkin()?.formatCurrencyCompact(sheet.gold) ?: "${sheet.gold} gp",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                val unusedDice = (sheet.hitDiceMax - sheet.hitDiceUsed).coerceAtLeast(0)
                Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        "HD $unusedDice/${sheet.hitDiceMax}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                for (i in 0 until 9) {
                    if (sheet.slotsMax[i] > 0) {
                        val left = sheet.slotsMax[i] - sheet.slotsUsed[i]
                        Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                "L${i + 1} $left/${sheet.slotsMax[i]}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                sheet.conditions.forEach { cond ->
                    Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            cond,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CompactStickyHeader(sheet: CharacterSheet, onClick: () -> Unit = {}) {
    val frac = if (sheet.hpMax > 0) (sheet.hp.toFloat() / sheet.hpMax).coerceIn(0f, 1f) else 0f
    val barColor = when {
        frac > 0.5f -> Color(0xFF4CAF50)
        frac > 0.25f -> Color(0xFFFF9800)
        else -> Color(0xFFE53935)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${sheet.name} Lvl ${sheet.level}",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text("HP ${sheet.hp}/${sheet.hpMax}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, color = barColor)
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Text("AC ${sheet.ac}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            val mods = ABILITY_NAMES.mapIndexed { i, n -> "$n ${signed(sheet.mod(i))}" }.joinToString(" ")
            Text(mods, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AbilityStrip(
    sheet: CharacterSheet,
    onRollAbility: (abilityName: String, isSave: Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ABILITY_NAMES.forEachIndexed { idx, name ->
                val mod = sheet.mod(idx)
                val score = sheet.abilities.getOrElse(idx) { 10 }
                val isProficientSave = sheet.saveProfs.any { it.equals(name, ignoreCase = true) }

                Card(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { onRollAbility(name, false) },
                            onLongClick = { onRollAbility("$name save", true) }
                        ),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isProficientSave) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = signed(mod),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "$score",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuickAddDialog(
    title: String,
    labels: List<String>,
    initial: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val values = remember {
        mutableStateListOf<String>().apply { labels.indices.forEach { add(initial.getOrElse(it) { "" }) } }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.forEachIndexed { i, l ->
                    OutlinedTextField(
                        value = values[i],
                        onValueChange = { values[i] = it },
                        label = { Text(l) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(values.toList()) }, enabled = values.firstOrNull().orEmpty().isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CharacterSheetPanel(
    vm: ChatViewModel,
    sheet: CharacterSheet,
    initialTab: Int = 0,
    inCombat: Boolean = false,
    enabled: Boolean = true,
    myNotes: String = "",
    onSaveMyNotes: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onTabSelected: (Int) -> Unit = {},
    onRollSkill: (skillOrSave: String) -> Unit = {},
    onAttack: (Attack) -> Unit = {},
    onCastSpell: (SpellEntry) -> Unit = {},
    onUseItem: (ItemEntry) -> Unit = {},
    onDropItem: (ItemEntry) -> Unit = {},
    onNoSlotsNotice: (level: Int) -> Unit = {},
    onShortRest: (hitDiceToSpend: Int) -> Unit = {},
    onLongRest: () -> Unit = {},
    onUseFeature: (FeatureRule) -> Unit = {},
    onUseFeatureOption: (FeatureRule, String) -> Unit = { f, _ -> onUseFeature(f) }
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab.coerceIn(0, 3)) }
    val clampedTab = selectedTab.coerceIn(0, 3)
    var dialog by remember { mutableStateOf("") }
    val upd: ((CharacterSheet) -> CharacterSheet) -> Unit = { f -> vm.updateSheet(f) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        modifier = Modifier.fillMaxHeight(0.92f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val bgPart = if (sheet.background.isNotBlank()) " • ${sheet.background}" else ""
                    Text(
                        "${sheet.name} • ${sheet.race.ifBlank { "Human" }} ${sheet.cls.ifBlank { "Hero" }}$bgPart, Lvl ${sheet.level}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val sheetCurrency = CampaignAliasResolver.getActiveSkin()?.formatCurrencyCompact(sheet.gold) ?: "${sheet.gold}gp"
                    Text(
                        "HP ${sheet.hp}/${sheet.hpMax} · AC ${sheet.ac} · ${sheet.speed}ft · $sheetCurrency · XP ${sheet.xp}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (sheet.faction.isNotBlank() || sheet.faith.isNotBlank()) {
                        val aff = listOfNotNull(
                            sheet.faction.takeIf { it.isNotBlank() }?.let { "Faction: $it" },
                            sheet.faith.takeIf { it.isNotBlank() }?.let { "Faith: $it" }
                        ).joinToString(" · ")
                        Text(
                            aff,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (sheet.feats.isNotEmpty()) {
                        Text(
                            "Feats: ${sheet.feats.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            // 4 Selectable Tabs
            val tabs = listOf("Skills/Abilities", "Actions", "Items", "Journal")
            TabRow(
                selectedTabIndex = clampedTab,
                modifier = Modifier.fillMaxWidth()
            ) {
                tabs.forEachIndexed { i, title ->
                    Tab(
                        selected = clampedTab == i,
                        onClick = {
                            if (enabled) {
                                selectedTab = i
                                onTabSelected(i)
                            }
                        },
                        text = {
                            Text(
                                title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        enabled = enabled
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (clampedTab) {
                    0 -> SheetSkillsTab(sheet = sheet, enabled = enabled, onRollSkill = { skill -> onRollSkill(skill); onDismiss() })
                    1 -> SheetActionsTab(
                        sheet = sheet,
                        inCombat = inCombat,
                        enabled = enabled,
                        onAttack = { atk -> onAttack(atk); onDismiss() },
                        onAddAttack = { dialog = "attack" },
                        onUseFeature = { feat -> onUseFeature(feat); onDismiss() },
                        onUseFeatureOption = { feat, opt -> onUseFeatureOption(feat, opt); onDismiss() },
                        onCastSpell = { sp -> onCastSpell(sp); onDismiss() },
                        onNoSlotsNotice = onNoSlotsNotice,
                        onAddSpell = { dialog = "spell" },
                        onAddSlots = { dialog = "slots" }
                    )
                    2 -> SheetItemsTab(
                        sheet = sheet,
                        inCombat = inCombat,
                        enabled = enabled,
                        onUseItem = { item -> onUseItem(item); onDismiss() },
                        onDropItem = onDropItem,
                        onAddItem = { dialog = "item" },
                        onShortRestClick = { dialog = "short_rest" },
                        onLongRestClick = { dialog = "long_rest_confirm" }
                    )
                    else -> {
                        var journalSubTab by rememberSaveable { mutableStateOf(0) }
                        val clampedSubTab = journalSubTab.coerceIn(0, 2)
                        val entries = vm.kbEntries
                        val worldMap = remember(entries) { WorldMap.buildLayout(entries) }

                        var storyQuests by remember { mutableStateOf<List<QuestJournalItem>?>(null) }
                        var storyPeople by remember { mutableStateOf<List<NpcJournalItem>?>(null) }
                        var activeCrawl by remember { mutableStateOf<ActiveCrawlState?>(null) }
                        var mapSnapshot by remember { mutableStateOf<TieredMapSnapshot?>(null) }
                        var pinVersion by remember { mutableStateOf(0) }

                        LaunchedEffect(vm.currentCampaignId, entries.size, vm.sheet, pinVersion) {
                            val cid = vm.currentCampaignId ?: return@LaunchedEffect
                            storyQuests = vm.storyRepository.getJournalQuests(cid)
                            storyPeople = vm.storyRepository.getJournalPeople(cid)
                            activeCrawl = vm.storyRepository.getActiveCrawlState(cid)
                            mapSnapshot = vm.storyRepository.getTieredMapSnapshot(cid)
                        }
                        val quests = storyQuests ?: remember(entries) { DndJournal.extractQuests(entries) }
                        val metNpcs = storyPeople ?: remember(entries) { DndJournal.extractMetNpcs(entries) }

                        Column(modifier = Modifier.fillMaxSize()) {
                            TabRow(selectedTabIndex = clampedSubTab) {
                                listOf("Quests", "People", "Map").forEachIndexed { j, subTitle ->
                                    Tab(
                                        selected = clampedSubTab == j,
                                        onClick = { journalSubTab = j },
                                        text = { Text(subTitle, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
                                when (clampedSubTab) {
                                    0 -> JournalQuestsTab(
                                        quests = quests,
                                        activeCrawl = activeCrawl,
                                        onPinQuest = { qId ->
                                            val cid = vm.currentCampaignId
                                            if (cid != null) {
                                                vm.scope.launch {
                                                    vm.storyRepository.setPinnedQuest(cid, qId)
                                                    pinVersion++
                                                }
                                            }
                                        }
                                    )
                                    1 -> JournalPeopleTab(metNpcs)
                                    else -> JournalMapTab(
                                        layout = worldMap,
                                        snapshot = mapSnapshot,
                                        onTravelToLocation = { node ->
                                            onDismiss()
                                            vm.send("Head to ${node.name}.")
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (dialog) {
        "attack" -> QuickAddDialog("Add attack", listOf("Name", "Attack bonus (e.g. 5)", "Damage (e.g. 1d6+3 piercing)"), onDismiss = { dialog = "" }) { v ->
            upd { it.copy(attacks = it.attacks + Attack(v[0].trim(), v[1].trim().toIntOrNull() ?: 0, v[2].trim())) }
            dialog = ""
        }
        "spell" -> QuickAddDialog("Add spell", listOf("Name", "Level (0 for cantrip)"), onDismiss = { dialog = "" }) { v ->
            upd { it.copy(spells = it.spells + SpellEntry(v[0].trim(), v[1].trim().toIntOrNull()?.coerceIn(0, 9) ?: 1)) }
            dialog = ""
        }
        "slots" -> QuickAddDialog("Set spell slots", listOf("Spell level (1-9)", "Number of slots"), onDismiss = { dialog = "" }) { v ->
            val lv = v[0].trim().toIntOrNull()?.coerceIn(1, 9) ?: 1
            val n = v[1].trim().toIntOrNull()?.coerceIn(0, 9) ?: 0
            upd { s ->
                val max = s.slotsMax.toMutableList(); max[lv - 1] = n
                val used = s.slotsUsed.toMutableList(); used[lv - 1] = minOf(used[lv - 1], n)
                s.copy(slotsMax = max, slotsUsed = used)
            }
            dialog = ""
        }
        "item" -> QuickAddDialog("Add item", listOf("Item", "Quantity"), initial = listOf("", "1"), onDismiss = { dialog = "" }) { v ->
            upd { it.withItem(ItemEntry(v[0].trim(), v[1].trim().toIntOrNull()?.coerceIn(1, 999) ?: 1)) }
            dialog = ""
        }
        "short_rest" -> {
            val unusedDice = (sheet.hitDiceMax - sheet.hitDiceUsed).coerceAtLeast(0)
            var countToSpend by remember { mutableStateOf(if (unusedDice > 0) 1 else 0) }
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("Short Rest") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Hit dice available: $unusedDice / ${sheet.hitDiceMax}")
                        if (unusedDice > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Spend hit dice: $countToSpend")
                                Spacer(Modifier.width(12.dp))
                                OutlinedButton(
                                    onClick = { countToSpend = (countToSpend - 1).coerceAtLeast(1) },
                                    enabled = countToSpend > 1
                                ) { Text("-") }
                                Spacer(Modifier.width(4.dp))
                                OutlinedButton(
                                    onClick = { countToSpend = (countToSpend + 1).coerceAtMost(unusedDice) },
                                    enabled = countToSpend < unusedDice
                                ) { Text("+") }
                            }
                        } else {
                            Text("No hit dice available to spend.", color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            dialog = ""
                            onDismiss()
                            onShortRest(countToSpend)
                        },
                        enabled = unusedDice > 0 && countToSpend in 1..unusedDice
                    ) { Text("Rest") }
                },
                dismissButton = {
                    TextButton(onClick = { dialog = "" }) { Text("Cancel") }
                }
            )
        }
        "long_rest_confirm" -> {
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("Long Rest") },
                text = { Text("Take a 8-hour long rest? This restores full HP, all spell slots, resets death saves, and recovers up to half your hit dice.") },
                confirmButton = {
                    Button(onClick = {
                        dialog = ""
                        onDismiss()
                        onLongRest()
                    }) { Text("Confirm Long Rest") }
                },
                dismissButton = {
                    TextButton(onClick = { dialog = "" }) { Text("Cancel") }
                }
            )
        }
    }
}

@Composable
fun SheetSkillsTab(
    sheet: CharacterSheet,
    enabled: Boolean = true,
    onRollSkill: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Ability Scores", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ABILITY_NAMES.forEachIndexed { i, name ->
                val score = sheet.abilities.getOrElse(i) { 10 }
                val mod = sheet.mod(i)

                Card(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = enabled) { onRollSkill(name) },
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(signed(mod), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.ExtraBold)
                        Text("$score", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        Text("Saving Throws", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ABILITY_NAMES.forEachIndexed { i, name ->
                val isProf = sheet.saveProfs.any { it.equals(name, ignoreCase = true) }
                val saveMod = sheet.mod(i) + if (isProf) sheet.profBonus else 0
                val dot = if (isProf) "●" else "○"

                Card(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = enabled) { onRollSkill("$name save") },
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isProf) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(signed(saveMod), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.ExtraBold)
                        Text(dot, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text("Skills", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        val skillGroups = listOf(
            "STR" to listOf("Athletics"),
            "DEX" to listOf("Acrobatics", "Sleight of Hand", "Stealth"),
            "INT" to listOf("Arcana", "History", "Investigation", "Nature", "Religion"),
            "WIS" to listOf("Animal Handling", "Insight", "Medicine", "Perception", "Survival"),
            "CHA" to listOf("Deception", "Intimidation", "Performance", "Persuasion")
        )

        skillGroups.forEach { (abbrev, skillList) ->
            val abbrevIdx = ABILITY_NAMES.indexOf(abbrev)
            val abilityMod = sheet.mod(abbrevIdx)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "$abbrev (${signed(abilityMod)})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                skillList.forEach { skillName ->
                    val entry = sheet.skills.firstOrNull { it.name.equals(skillName, ignoreCase = true) }
                    val mod = entry?.mod ?: abilityMod
                    val isListed = entry != null
                    val dot = if (isListed) "●" else "○"

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled) { onRollSkill(skillName) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isListed) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(dot, modifier = Modifier.padding(end = 8.dp), color = MaterialTheme.colorScheme.primary)
                            Text(skillName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(signed(mod), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SheetActionsTab(
    sheet: CharacterSheet,
    inCombat: Boolean = false,
    enabled: Boolean = true,
    onAttack: (Attack) -> Unit,
    onAddAttack: () -> Unit = {},
    onUseFeature: (FeatureRule) -> Unit = {},
    onUseFeatureOption: (FeatureRule, String) -> Unit = { f, _ -> onUseFeature(f) },
    onCastSpell: (SpellEntry) -> Unit,
    onNoSlotsNotice: (Int) -> Unit = {},
    onAddSpell: () -> Unit = {},
    onAddSlots: () -> Unit = {}
) {
    var actionSubTab by rememberSaveable { mutableStateOf(0) }
    val clampedSubTab = actionSubTab.coerceIn(0, 1)

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = clampedSubTab) {
            listOf("Actions/Attacks", "Spells").forEachIndexed { idx, title ->
                Tab(
                    selected = clampedSubTab == idx,
                    onClick = { actionSubTab = idx },
                    text = { Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
            when (clampedSubTab) {
                0 -> SheetAttacksTab(
                    sheet = sheet,
                    inCombat = inCombat,
                    enabled = enabled,
                    onAttack = onAttack,
                    onAddAttack = onAddAttack,
                    onUseFeature = onUseFeature,
                    onUseFeatureOption = onUseFeatureOption
                )
                else -> SheetSpellsTab(
                    sheet = sheet,
                    enabled = enabled,
                    onCastSpell = onCastSpell,
                    onNoSlotsNotice = onNoSlotsNotice,
                    onAddSpell = onAddSpell,
                    onAddSlots = onAddSlots
                )
            }
        }
    }
}

@Composable
fun SheetAttacksTab(
    sheet: CharacterSheet,
    inCombat: Boolean = false,
    enabled: Boolean = true,
    onAttack: (Attack) -> Unit,
    onAddAttack: () -> Unit = {},
    onUseFeature: (FeatureRule) -> Unit = {},
    onUseFeatureOption: (FeatureRule, String) -> Unit = { f, _ -> onUseFeature(f) }
) {
    val allAttacks = remember(sheet.attacks, sheet.inventory, sheet.abilities, sheet.level) {
        DndRules.resolveAllPlayerAttacks(sheet)
    }
    val features = remember(sheet.cls, sheet.level) {
        DndRules.featuresForClassAndLevel(sheet.cls, sheet.level)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Attacks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (!inCombat) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ) {
                Text(
                    "Attacks start combat when you attack someone",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        allAttacks.forEach { a ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = inCombat && enabled) { onAttack(a) },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (inCombat) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(a.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                        Text("${signed(a.bonus)} to hit  ·  ${a.damage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (inCombat) {
                        Button(
                            onClick = { onAttack(a) },
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("Attack")
                        }
                    }
                }
            }
        }

        OutlinedButton(onClick = onAddAttack, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("+ Add attack")
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Special Class Actions (${sheet.cls.ifBlank { "Class" }} Lvl ${sheet.level})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        if (features.isEmpty()) {
            Text("No special class actions at this level.", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodySmall)
        }

        features.forEach { feature ->
            val usesUsed = sheet.featureUses[feature.name] ?: 0
            val usesLeft = if (feature.usesMax > 0) (feature.usesMax - usesUsed).coerceAtLeast(0) else -1
            val isPassive = feature.name in setOf("Sneak Attack", "Extra Attack", "Disciple of Life", "Eldritch Invocations", "Uncanny Dodge")

            Card(
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(feature.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (isPassive) {
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Text("Passive", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        } else if (feature.usesMax > 0) {
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text("$usesLeft/${feature.usesMax} left", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        } else {
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                                Text("At will", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }

                    Text(feature.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    if (feature.name == "Cunning Action") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("Hide", "Dash", "Disengage").forEach { opt ->
                                OutlinedButton(
                                    onClick = { if (enabled) onUseFeatureOption(feature, opt) },
                                    enabled = enabled && inCombat,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(opt, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    } else if (!isPassive && feature.isAutomated && (feature.usesMax <= 0 || usesLeft > 0)) {
                        Button(
                            onClick = { if (enabled) onUseFeature(feature) },
                            enabled = enabled,
                            modifier = Modifier.align(Alignment.End),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(if (feature.name == "Rage") "Rage!" else "Use")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SheetSpellsTab(
    sheet: CharacterSheet,
    enabled: Boolean = true,
    onCastSpell: (SpellEntry) -> Unit,
    onNoSlotsNotice: (Int) -> Unit = {},
    onAddSpell: () -> Unit = {},
    onAddSlots: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Spell Slots", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        val hasSlots = sheet.slotsMax.any { it > 0 }
        if (hasSlots) {
            for (lv in 0 until 9) {
                val max = sheet.slotsMax[lv]
                if (max > 0) {
                    val used = sheet.slotsUsed[lv]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 2.dp)
                    ) {
                        Text("Level ${lv + 1}", modifier = Modifier.width(70.dp), style = MaterialTheme.typography.labelMedium)
                        repeat(max) { i ->
                            val available = i < (max - used)
                            Box(
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text("${max - used}/$max left", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        } else {
            Text("No spell slots set.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Known Spells", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        if (sheet.spells.isEmpty()) {
            Text("No spells learned.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }

        val sortedSpells = sheet.spells.sortedBy { it.level }
        sortedSpells.forEach { sp ->
            Card(
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sp.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (sp.level == 0) "Cantrip" else "Level ${sp.level}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            if (!enabled) return@Button
                            if (sp.level >= 1 && (sheet.slotsMax[sp.level - 1] - sheet.slotsUsed[sp.level - 1]) <= 0) {
                                onNoSlotsNotice(sp.level)
                            } else {
                                onCastSpell(sp)
                            }
                        },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("Cast")
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onAddSpell, enabled = enabled, modifier = Modifier.weight(1f)) { Text("+ Spell") }
            OutlinedButton(onClick = onAddSlots, enabled = enabled, modifier = Modifier.weight(1f)) { Text("Set slots") }
        }
    }
}

@Composable
fun SheetItemsTab(
    sheet: CharacterSheet,
    inCombat: Boolean = false,
    enabled: Boolean = true,
    onUseItem: (ItemEntry) -> Unit,
    onDropItem: (ItemEntry) -> Unit,
    onAddItem: () -> Unit = {},
    onShortRestClick: () -> Unit = {},
    onLongRestClick: () -> Unit = {}
) {
    var selectedItem by remember { mutableStateOf<ItemEntry?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val curLong = CampaignAliasResolver.getActiveSkin()?.formatCurrencyLong(sheet.gold) ?: "${sheet.gold} gp"
            Text("Money: $curLong", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onShortRestClick,
                enabled = enabled && !inCombat,
                modifier = Modifier.weight(1f)
            ) { Text("Short rest") }
            OutlinedButton(
                onClick = onLongRestClick,
                enabled = enabled && !inCombat,
                modifier = Modifier.weight(1f)
            ) { Text("Long rest") }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        if (sheet.inventory.isEmpty()) {
            Text("Nothing in inventory.", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodySmall)
        }

        sheet.inventory.forEach { item ->
            Card(
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { selectedItem = item }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(item.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    Text("x${item.qty}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 12.dp))
                    OutlinedButton(
                        onClick = { selectedItem = item },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text("Option")
                    }
                }
            }
        }

        OutlinedButton(onClick = onAddItem, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("+ Add item")
        }
    }

    if (selectedItem != null) {
        val item = selectedItem!!
        AlertDialog(
            onDismissRequest = { selectedItem = null },
            title = { Text(item.name) },
            text = { Text("Choose an action for ${item.name} (x${item.qty}).") },
            confirmButton = {
                Button(onClick = {
                    val itm = selectedItem
                    selectedItem = null
                    if (itm != null) onUseItem(itm)
                }) { Text("Use") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val itm = selectedItem
                        selectedItem = null
                        if (itm != null) onDropItem(itm)
                    }) { Text("Drop") }
                    TextButton(onClick = { selectedItem = null }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
fun SheetFeaturesTab(
    sheet: CharacterSheet,
    enabled: Boolean = true,
    onUseFeature: (FeatureRule) -> Unit = {}
) {
    val features = remember(sheet.cls, sheet.level) {
        DndRules.featuresForClassAndLevel(sheet.cls, sheet.level)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Class Features (${sheet.cls} Lvl ${sheet.level})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        if (features.isEmpty()) {
            Text("No class features at this level.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }

        features.forEach { feature ->
            val usesUsed = sheet.featureUses[feature.name] ?: 0
            val usesLeft = if (feature.usesMax > 0) (feature.usesMax - usesUsed).coerceAtLeast(0) else -1

            Card(
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(feature.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (!feature.isAutomated) {
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Text("Not automated", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.outline)
                            }
                        } else if (feature.usesMax > 0) {
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text("$usesLeft/${feature.usesMax} left", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }

                    Text(feature.description, style = MaterialTheme.typography.bodyMedium)

                    if (feature.isAutomated && (feature.usesMax <= 0 || usesLeft > 0)) {
                        Button(
                            onClick = { if (enabled) onUseFeature(feature) },
                            enabled = enabled,
                            modifier = Modifier.align(Alignment.End),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(if (feature.name == "Rage") "Rage!" else "Use Feature")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SheetRulesTab() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("5e Conditions Reference", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        DndRules.CONDITION_RULES.forEach { cond ->
            Card(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(cond.name.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(2.dp))
                    Text(cond.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text("Not Automated Rules Reference", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        DndRules.OUT_OF_SCOPE_RULES.forEach { (topic, desc) ->
            Card(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(topic, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text("Not automated", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(desc, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ---- PREVIEWS ----

@Composable
fun PhoneFramePreview(content: @Composable () -> Unit) {
    MaterialTheme {
        Box(
            modifier = Modifier
                .size(width = 360.dp, height = 640.dp)
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                content()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Chat Content Area", color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Preview(name = "1. Header Healthy (360x640)")
@Composable
fun PreviewHeaderHealthyPhone() {
    val sheet = CharacterSheet(
        name = "Kaelen", race = "Human", cls = "Fighter", level = 3,
        hpMax = 28, hp = 28, ac = 16, speed = 30, gold = 45, xp = 900
    )
    PhoneFramePreview {
        PlayerStickyHeader(sheet = sheet)
        AbilityStrip(sheet = sheet, onRollAbility = { _, _ -> })
    }
}

@Preview(name = "2. Header Hurt (360x640)")
@Composable
fun PreviewHeaderHurtPhone() {
    val sheet = CharacterSheet(
        name = "Kaelen", race = "Human", cls = "Fighter", level = 3,
        hpMax = 28, hp = 10, ac = 16, speed = 30, gold = 45, xp = 900,
        conditions = listOf("bloodied")
    )
    PhoneFramePreview {
        PlayerStickyHeader(sheet = sheet)
        AbilityStrip(sheet = sheet, onRollAbility = { _, _ -> })
    }
}

@Preview(name = "3. Header Downed In Combat (360x640)")
@Composable
fun PreviewHeaderDownedInCombatPhone() {
    val sheet = CharacterSheet(
        name = "Kaelen", race = "Human", cls = "Fighter", level = 3,
        hpMax = 28, hp = 0, ac = 16, speed = 30, gold = 45, xp = 900,
        deathSaveSuccesses = 1, deathSaveFailures = 1,
        conditions = listOf("unconscious", "bleeding")
    )
    PhoneFramePreview {
        PlayerStickyHeader(sheet = sheet)
        AbilityStrip(sheet = sheet, onRollAbility = { _, _ -> })
    }
}

@Preview(name = "4. Header Downed Outside Combat (360x640)")
@Composable
fun PreviewHeaderDownedOutsideCombatPhone() {
    val sheet = CharacterSheet(
        name = "Kaelen", race = "Human", cls = "Fighter", level = 3,
        hpMax = 28, hp = 0, ac = 16, speed = 30, gold = 45, xp = 900,
        deathSaveSuccesses = 0, deathSaveFailures = 0,
        conditions = listOf("unconscious")
    )
    PhoneFramePreview {
        PlayerStickyHeader(sheet = sheet)
        AbilityStrip(sheet = sheet, onRollAbility = { _, _ -> })
    }
}

@Preview
@Composable
fun SkillsTabPreview() {
    val sheet = CharacterSheet(
        abilities = listOf(16, 14, 12, 10, 18, 8),
        saveProfs = listOf("STR", "WIS"),
        skills = listOf(SkillEntry("Athletics", 5), SkillEntry("Perception", 6))
    )
    MaterialTheme { Surface { SheetSkillsTab(sheet = sheet, onRollSkill = {}) } }
}

@Preview
@Composable
fun AttacksTabPreview() {
    val sheet = CharacterSheet(
        attacks = listOf(Attack("Longsword", 5, "1d8+3 slashing"), Attack("Shortbow", 4, "1d6+2 piercing"))
    )
    MaterialTheme { Surface { SheetAttacksTab(sheet = sheet, inCombat = true, onAttack = {}) } }
}

@Preview
@Composable
fun SpellsTabPreview() {
    val sheet = CharacterSheet(
        slotsMax = listOf(4, 3, 2, 0, 0, 0, 0, 0, 0),
        slotsUsed = listOf(1, 0, 2, 0, 0, 0, 0, 0, 0),
        spells = listOf(SpellEntry("Fire Bolt", 0), SpellEntry("Cure Wounds", 1), SpellEntry("Mage Armor", 1))
    )
    MaterialTheme { Surface { SheetSpellsTab(sheet = sheet, onCastSpell = {}) } }
}

@Preview
@Composable
fun ItemsTabPreview() {
    val sheet = CharacterSheet(
        gold = 25,
        inventory = listOf(ItemEntry("Potion of Healing", 2), ItemEntry("Rope (50ft)", 1), ItemEntry("Torch", 5))
    )
    MaterialTheme { Surface { SheetItemsTab(sheet = sheet, onUseItem = {}, onDropItem = {}) } }
}
