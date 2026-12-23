package com.dmgallery.campfire.dnd.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.dnd.LayoutLab
import com.dmgallery.campfire.dnd.LayoutLabKind

@Composable
fun LayoutLabDialog(
    onDismiss: () -> Unit,
    onOpenWalkable: (LayoutLabKind, Long) -> Unit = { _, _ -> }
) {
    var kind by remember { mutableStateOf(LayoutLabKind.LONG_SKINNY_HOUSE) }
    var seed by remember { mutableStateOf(42L) }
    val sample = remember(kind, seed) { LayoutLab.generate(kind, seed) }
    val preview = remember(sample) { LayoutLab.preview(sample) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Layout Lab (Dev)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LayoutLabKind.values().forEach { option ->
                        FilterChip(
                            selected = option == kind,
                            onClick = { kind = option },
                            label = { Text(option.label, fontSize = 10.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { seed = kotlin.random.Random.nextLong(1L, 999_999L) }
                    ) { Text("Random Seed", fontSize = 11.sp) }
                    Text(
                        "Seed: $seed",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically)
                    )
                }
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.Button(
                onClick = { onOpenWalkable(kind, seed) },
                enabled = true
            ) { Text("Open Walkable Map", fontSize = 11.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
