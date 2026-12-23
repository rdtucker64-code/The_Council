package com.dmgallery.campfire.dnd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.DndRulesEngine
import com.dmgallery.campfire.PlayerStateEntity

@Composable
fun HeroStatusPill(
    state: PlayerStateEntity,
    onModifyHp: (Int) -> Unit,
    onModifyGold: (Int) -> Unit,
    onClick: () -> Unit = {}
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${state.name} • Lvl ${state.level} ${state.className}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.race} • 🛡️ AC ${state.armorClass}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val hpColor = when {
                    state.hpCurrent <= state.hpMax * 0.25f -> MaterialTheme.colorScheme.error
                    state.hpCurrent <= state.hpMax * 0.5f -> Color(0xFFFF9800)
                    else -> Color(0xFF4CAF50)
                }
                IconButton(
                    onClick = { onModifyHp(-1) },
                    modifier = Modifier.size(24.dp)
                ) {
                    Text("-", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "❤️ ${state.hpCurrent}/${state.hpMax}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = hpColor
                )
                IconButton(
                    onClick = { onModifyHp(1) },
                    modifier = Modifier.size(24.dp)
                ) {
                    Text("+", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }

            Spacer(Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = { onModifyGold(-5) },
                    modifier = Modifier.size(24.dp)
                ) {
                    Text("-", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                val currencyText = com.dmgallery.campfire.CampaignAliasResolver.getActiveSkin()?.formatCurrencyCompact(state.goldGp) ?: "${state.goldGp}g"
                Text(
                    text = if (currencyText.startsWith("$")) currencyText else "🪙 $currencyText",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFFD700)
                )
                IconButton(
                    onClick = { onModifyGold(5) },
                    modifier = Modifier.size(24.dp)
                ) {
                    Text("+", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiceRollDialog(
    hero: PlayerStateEntity?,
    onDismiss: () -> Unit,
    onRollSubmitted: (String) -> Unit
) {
    var actionText by rememberSaveable { mutableStateOf("") }
    var selectedAbility by rememberSaveable { mutableStateOf("Strength") }
    var selectedDcLabel by rememberSaveable { mutableStateOf("Medium") }
    var rollMode by rememberSaveable { mutableStateOf("Normal") }

    val abilities = listOf("Strength", "Dexterity", "Constitution", "Intelligence", "Wisdom", "Charisma", "Flat d20")
    val dcOptions = listOf("Easy" to 10, "Medium" to 15, "Hard" to 20, "Very Hard" to 25)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🎲 Dice Check (d20)", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = actionText,
                    onValueChange = { actionText = it },
                    label = { Text("What are you attempting? (optional)") },
                    placeholder = { Text("e.g. Force open the locked chest") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Ability Check / Save:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    abilities.forEach { ab ->
                        val mod = if (hero != null) {
                            when (ab) {
                                "Strength" -> DndRulesEngine.modifierFor(hero.str)
                                "Dexterity" -> DndRulesEngine.modifierFor(hero.dex)
                                "Constitution" -> DndRulesEngine.modifierFor(hero.con)
                                "Intelligence" -> DndRulesEngine.modifierFor(hero.intScore)
                                "Wisdom" -> DndRulesEngine.modifierFor(hero.wis)
                                "Charisma" -> DndRulesEngine.modifierFor(hero.cha)
                                else -> 0
                            }
                        } else 0
                        val modStr = if (ab == "Flat d20") "" else if (mod >= 0) " (+$mod)" else " ($mod)"
                        FilterChip(
                            selected = selectedAbility == ab,
                            onClick = { selectedAbility = ab },
                            label = { Text("$ab$modStr", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text("Difficulty Class (DC):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dcOptions.forEach { (label, dcVal) ->
                        FilterChip(
                            selected = selectedDcLabel == label,
                            onClick = { selectedDcLabel = label },
                            label = { Text("$label ($dcVal)", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text("Roll Mode:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Advantage", "Normal", "Disadvantage").forEach { mode ->
                        FilterChip(
                            selected = rollMode == mode,
                            onClick = { rollMode = mode },
                            label = { Text(mode, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mod = if (hero != null) {
                        when (selectedAbility) {
                            "Strength" -> DndRulesEngine.modifierFor(hero.str)
                            "Dexterity" -> DndRulesEngine.modifierFor(hero.dex)
                            "Constitution" -> DndRulesEngine.modifierFor(hero.con)
                            "Intelligence" -> DndRulesEngine.modifierFor(hero.intScore)
                            "Wisdom" -> DndRulesEngine.modifierFor(hero.wis)
                            "Charisma" -> DndRulesEngine.modifierFor(hero.cha)
                            else -> 0
                        }
                    } else 0
                    val dc = dcOptions.firstOrNull { it.first == selectedDcLabel }?.second ?: 15
                    val advantage = (rollMode == "Advantage")
                    val disadvantage = (rollMode == "Disadvantage")

                    val res = DndRulesEngine.rollD20(
                        modifier = mod,
                        advantage = advantage,
                        disadvantage = disadvantage,
                        dc = dc
                    )

                    val outcomeStr = when {
                        res.isCritSuccess -> "NATURAL 20! Critical Success!"
                        res.isCritFail -> "NATURAL 1! Critical Failure!"
                        res.meetsDc == true -> "Success!"
                        else -> "Failure!"
                    }

                    val rollBreakdown = if (res.secondRoll != null) {
                        val modeLabel = if (advantage) "Advantage" else "Disadvantage"
                        "d20($modeLabel: picked ${res.naturalRoll})"
                    } else {
                        "d20(${res.naturalRoll})"
                    }
                    val modDisplay = if (mod >= 0) "+$mod" else "$mod"
                    val finalMsg = buildString {
                        if (actionText.isNotBlank()) {
                            append(actionText.trim()).append("\n\n")
                        }
                        append("[Check: $selectedAbility vs DC $dc -> $rollBreakdown $modDisplay = **${res.total}** ($outcomeStr)]")
                    }
                    onRollSubmitted(finalMsg)
                }
            ) {
                Text("Roll Dice 🎲")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
