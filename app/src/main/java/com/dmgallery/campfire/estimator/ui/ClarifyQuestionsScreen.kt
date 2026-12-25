package com.dmgallery.campfire.estimator.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.dmgallery.campfire.estimator.Answer
import com.dmgallery.campfire.estimator.QuestionEngine
import com.dmgallery.campfire.estimator.QuestionKind
import com.dmgallery.campfire.estimator.QuestionOption
import com.dmgallery.campfire.estimator.QuestionSet

/**
 * Further Questions screen — step-by-step wizard recreation matching SimplyWise.
 *
 * Features:
 *  - One question at a time with smooth step indicator progress bar.
 *  - Top bar back navigation (previous question or back to brief).
 *  - Distinctive emojis and typography for each question prompt.
 *  - Clean rounded pill cards for each option.
 *  - Recommended AI/industry standard options decorated with an amber star ⭐.
 *  - Dedicated "Other" option allowing free-text custom answers.
 *  - Prominent bottom pill button ("Next" when answered, "Skip" when skipped, "Generate Estimate" at the end).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClarifyQuestionsScreen(
    questionSet: QuestionSet,
    onBack: () -> Unit,
    onGenerate: (answers: Map<String, Answer>) -> Unit,
    skipAllLabel: String = "Skip all & Build Scope",
    finishAnsweredLabel: String = "Save & Build Scope of Work",
    finishSkipLabel: String = "Skip & Build Scope",
    onSkipAll: (() -> Unit)? = null
) {
    var answers by remember(questionSet) { mutableStateOf<Map<String, Answer>>(emptyMap()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var customDraft by remember { mutableStateOf("") }
    var isCustomActive by remember { mutableStateOf(false) }

    val visible = QuestionEngine.visibleQuestions(questionSet.questions, answers)
    val safeIndex = currentIndex.coerceIn(0, (visible.size - 1).coerceAtLeast(0))
    val currentQ = visible.getOrNull(safeIndex)

    val isLast = safeIndex >= visible.size - 1
    val progress = if (visible.isNotEmpty()) (safeIndex + 1).toFloat() / visible.size else 1f

    val currentAnswer = currentQ?.let { answers[it.id] }
    val isAnswered = currentAnswer != null

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            "Further Questions",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (safeIndex > 0) {
                                    currentIndex = safeIndex - 1
                                    isCustomActive = false
                                    customDraft = ""
                                } else {
                                    onBack()
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        TextButton(onClick = {
                            if (onSkipAll != null) onSkipAll() else onGenerate(answers)
                        }) {
                            Text(skipAllLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Button(
                        onClick = {
                            if (isLast) {
                                onGenerate(answers)
                            } else {
                                currentIndex = safeIndex + 1
                                isCustomActive = false
                                customDraft = ""
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(26.dp),
                        colors = if (isAnswered) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        } else {
                            ButtonDefaults.outlinedButtonColors()
                        },
                        border = if (!isAnswered) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        } else null
                    ) {
                        Text(
                            text = when {
                                isLast && isAnswered -> finishAnsweredLabel
                                isLast && !isAnswered -> finishSkipLabel
                                isAnswered -> "Next"
                                else -> "Skip"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = if (isAnswered) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (currentQ != null) {
            AnimatedContent(
                targetState = currentQ,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                label = "QuestionWizard"
            ) { q ->
                val qAnswer = answers[q.id]
                val qCustom = qAnswer?.custom

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 24.dp)
                ) {
                    // ── Header: Emoji & Prompt ──────────────────────────────────────
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = q.emoji.ifBlank { "❓" },
                            fontSize = 32.sp,
                            modifier = Modifier.padding(end = 12.dp, top = 2.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = q.prompt,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 28.sp
                            )
                            if (q.help.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = q.help,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(28.dp))

                    // ── Options List ────────────────────────────────────────────────
                    val filteredOptions = remember(q.options, q.allowCustom) {
                        if (q.allowCustom) {
                            q.options.filterNot { opt ->
                                val lbl = opt.label.trim().lowercase()
                                val v = opt.value.trim().lowercase()
                                lbl == "other" || lbl.startsWith("other") || lbl == "something else" ||
                                v == "other" || v.endsWith("_other") || v.startsWith("other_")
                            }
                        } else {
                            q.options
                        }
                    }

                    if (q.kind == QuestionKind.MEASUREMENT || q.kind == QuestionKind.NUMERIC) {
                        val currentNum = qCustom ?: (if (qAnswer?.value != "__num__") qAnswer?.value else "") ?: ""
                        var numDraft by remember(q.id, currentNum) { mutableStateOf(currentNum) }
                        val unitSuffix = when {
                            q.targetKey?.contains("sqft") == true || q.bindsTo?.contains("sqft") == true -> "sq ft"
                            q.targetKey?.contains("length") == true || q.targetKey?.contains("width") == true || q.targetKey?.contains("height") == true ||
                                q.bindsTo?.contains("_ft") == true -> "ft"
                            q.bindsTo?.contains("_in") == true -> "in"
                            else -> ""
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            OutlinedTextField(
                                value = numDraft,
                                onValueChange = {
                                    numDraft = it
                                    answers = answers + (q.id to Answer("__num__", custom = it))
                                },
                                label = { Text(if (q.kind == QuestionKind.NUMERIC) "Enter value" else "Enter measurement") },
                                suffix = { if (unitSuffix.isNotBlank()) Text(unitSuffix) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (filteredOptions.isNotEmpty()) {
                                Text("Or select a standard option:", style = MaterialTheme.typography.labelMedium)
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    filteredOptions.forEach { opt ->
                                        val isSelected = (qAnswer?.value == opt.value) ||
                                            (qCustom != null && opt.numeric != null && qCustom.toDoubleOrNull() == opt.numeric)
                                        OptionCard(
                                            label = opt.label,
                                            isSelected = isSelected,
                                            isRecommended = opt.isRecommended,
                                            onClick = {
                                                val customVal = opt.numeric?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: opt.value
                                                numDraft = customVal
                                                answers = answers + (q.id to Answer(opt.value, custom = customVal))
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } else if (q.kind == QuestionKind.DIMENSIONS) {
                        var lenDraft by remember(q.id) { mutableStateOf("") }
                        var widDraft by remember(q.id) { mutableStateOf("") }
                        var hgtDraft by remember(q.id) { mutableStateOf("") }
                        fun commitDims(l: String, w: String, h: String) {
                            val parts = listOf(l.trim(), w.trim(), h.trim()).filter { it.isNotBlank() }
                            if (parts.size >= 2) {
                                answers = answers + (q.id to Answer("__dims__", custom = parts.joinToString("x")))
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = lenDraft,
                                    onValueChange = { lenDraft = it; commitDims(it, widDraft, hgtDraft) },
                                    label = { Text("Length (ft)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = widDraft,
                                    onValueChange = { widDraft = it; commitDims(lenDraft, it, hgtDraft) },
                                    label = { Text("Width (ft)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedTextField(
                                value = hgtDraft,
                                onValueChange = { hgtDraft = it; commitDims(lenDraft, widDraft, it) },
                                label = { Text("Height (ft, optional)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else if (q.kind == QuestionKind.FREE_TEXT) {
                        var textDraft by remember(q.id, qCustom) { mutableStateOf(qCustom ?: "") }
                        OutlinedTextField(
                            value = textDraft,
                            onValueChange = {
                                textDraft = it
                                if (it.isNotBlank()) {
                                    answers = answers + (q.id to Answer("__text__", custom = it))
                                } else {
                                    answers = answers - q.id
                                }
                            },
                            label = { Text("Your answer") },
                            placeholder = { Text("Type details here...") },
                            minLines = 2,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            filteredOptions.forEach { opt ->
                                val isSelected = qAnswer?.value == opt.value && qCustom == null
                                OptionCard(
                                    label = opt.label,
                                    isSelected = isSelected,
                                    isRecommended = opt.isRecommended,
                                    onClick = {
                                        answers = answers + (q.id to Answer(opt.value))
                                        isCustomActive = false
                                    }
                                )
                            }

                            // ── Dedicated "Other" Option ────────────────────────────────
                            if (q.allowCustom) {
                                val isOtherSelected = qCustom != null || isCustomActive
                                OptionCard(
                                    label = if (qCustom != null) "Other: $qCustom" else "Other",
                                    isSelected = isOtherSelected,
                                    isRecommended = false,
                                    onClick = {
                                        isCustomActive = !isCustomActive
                                        if (isCustomActive && qCustom != null) {
                                            customDraft = qCustom
                                        }
                                    }
                                )

                                if (isCustomActive) {
                                    Spacer(Modifier.height(6.dp))
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                        )
                                    ) {
                                        Column(Modifier.padding(14.dp)) {
                                            OutlinedTextField(
                                                value = customDraft,
                                                onValueChange = { customDraft = it },
                                                label = { Text("Your custom answer") },
                                                placeholder = { Text("Type custom details here...") },
                                                minLines = 2,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End
                                            ) {
                                                TextButton(onClick = { isCustomActive = false }) {
                                                    Text("CANCEL")
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Button(
                                                    onClick = {
                                                        val trimmed = customDraft.trim()
                                                        if (trimmed.isNotEmpty()) {
                                                            answers = answers + (q.id to Answer("__custom__", trimmed))
                                                            isCustomActive = false
                                                        }
                                                    },
                                                    enabled = customDraft.isNotBlank(),
                                                    shape = RoundedCornerShape(16.dp)
                                                ) {
                                                    Text("USE THIS")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

/**
 * Reusable rounded card representing an option in SimplyWise style.
 */
@Composable
private fun OptionCard(
    label: String,
    isSelected: Boolean,
    isRecommended: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = if (isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        tonalElevation = if (isSelected) 2.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )

            if (isRecommended) {
                Text(
                    text = "⭐",
                    fontSize = 18.sp,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }
    }
}
