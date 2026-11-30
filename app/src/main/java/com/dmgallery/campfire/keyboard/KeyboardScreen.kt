package com.dmgallery.campfire.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class KeyboardPage {
    QWERTY,
    SYMBOLS_1,
    SYMBOLS_2,
    EMOJI
}

enum class ShiftState {
    OFF,
    ON,
    CAPS_LOCK
}

@Composable
fun KeyboardScreen(
    onChar: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onSpaceTap: () -> Unit,
    onSpaceLongPress: () -> Unit
) {
    var page by remember { mutableStateOf(KeyboardPage.QWERTY) }
    var shiftState by remember { mutableStateOf(ShiftState.OFF) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(290.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            when (page) {
                KeyboardPage.QWERTY -> {
                    QwertyLayout(
                        shiftState = shiftState,
                        onShiftClick = {
                            shiftState = when (shiftState) {
                                ShiftState.OFF -> ShiftState.ON
                                ShiftState.ON -> ShiftState.CAPS_LOCK
                                ShiftState.CAPS_LOCK -> ShiftState.OFF
                            }
                        },
                        onKey = { char ->
                            onChar(char)
                            if (shiftState == ShiftState.ON) {
                                shiftState = ShiftState.OFF
                            }
                        },
                        onBackspace = onBackspace,
                        onEnter = onEnter,
                        onSpaceTap = onSpaceTap,
                        onSpaceLongPress = onSpaceLongPress,
                        onSwitchToSymbols = { page = KeyboardPage.SYMBOLS_1 },
                        onSwitchToEmoji = { page = KeyboardPage.EMOJI }
                    )
                }

                KeyboardPage.SYMBOLS_1 -> {
                    Symbols1Layout(
                        onKey = onChar,
                        onBackspace = onBackspace,
                        onEnter = onEnter,
                        onSpaceTap = onSpaceTap,
                        onSpaceLongPress = onSpaceLongPress,
                        onSwitchToAbc = { page = KeyboardPage.QWERTY },
                        onSwitchToSymbols2 = { page = KeyboardPage.SYMBOLS_2 },
                        onSwitchToEmoji = { page = KeyboardPage.EMOJI }
                    )
                }

                KeyboardPage.SYMBOLS_2 -> {
                    Symbols2Layout(
                        onKey = onChar,
                        onBackspace = onBackspace,
                        onEnter = onEnter,
                        onSpaceTap = onSpaceTap,
                        onSpaceLongPress = onSpaceLongPress,
                        onSwitchToAbc = { page = KeyboardPage.QWERTY },
                        onSwitchToSymbols1 = { page = KeyboardPage.SYMBOLS_1 },
                        onSwitchToEmoji = { page = KeyboardPage.EMOJI }
                    )
                }

                KeyboardPage.EMOJI -> {
                    EmojiLayout(
                        onEmojiClick = onChar,
                        onBackspace = onBackspace,
                        onSwitchToAbc = { page = KeyboardPage.QWERTY },
                        onSpaceTap = onSpaceTap,
                        onSpaceLongPress = onSpaceLongPress
                    )
                }
            }
        }
    }
}

@Composable
private fun QwertyLayout(
    shiftState: ShiftState,
    onShiftClick: () -> Unit,
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onSpaceTap: () -> Unit,
    onSpaceLongPress: () -> Unit,
    onSwitchToSymbols: () -> Unit,
    onSwitchToEmoji: () -> Unit
) {
    val isUpper = shiftState != ShiftState.OFF

    val numbersRow = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    val row1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    val row2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    val row3 = listOf("z", "x", "c", "v", "b", "n", "m")

    // Number Row
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (num in numbersRow) {
            KeyButton(
                modifier = Modifier.weight(1f),
                text = num,
                height = 44.dp,
                onClick = { onKey(num) }
            )
        }
    }

    // Row 1
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (k in row1) {
            val text = if (isUpper) k.uppercase() else k
            KeyButton(
                modifier = Modifier.weight(1f),
                text = text,
                height = 46.dp,
                onClick = { onKey(text) }
            )
        }
    }

    // Row 2
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Spacer(Modifier.weight(0.5f))
        for (k in row2) {
            val text = if (isUpper) k.uppercase() else k
            KeyButton(
                modifier = Modifier.weight(1f),
                text = text,
                height = 46.dp,
                onClick = { onKey(text) }
            )
        }
        Spacer(Modifier.weight(0.5f))
    }

    // Row 3 (Shift, letters, Backspace)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val shiftTint = when (shiftState) {
            ShiftState.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
            ShiftState.ON -> MaterialTheme.colorScheme.primary
            ShiftState.CAPS_LOCK -> MaterialTheme.colorScheme.error
        }
        FunctionButton(
            modifier = Modifier.weight(1.5f),
            height = 46.dp,
            onClick = onShiftClick
        ) {
            Icon(
                imageVector = Icons.Default.ArrowUpward,
                contentDescription = "Shift",
                tint = shiftTint,
                modifier = Modifier.size(20.dp)
            )
        }

        for (k in row3) {
            val text = if (isUpper) k.uppercase() else k
            KeyButton(
                modifier = Modifier.weight(1f),
                text = text,
                height = 46.dp,
                onClick = { onKey(text) }
            )
        }

        FunctionButton(
            modifier = Modifier.weight(1.5f),
            height = 46.dp,
            onClick = onBackspace
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Backspace,
                contentDescription = "Backspace",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    // Row 4 (Symbols, Emoji, Comma, Space bar with dictation long-press, Period, Enter)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FunctionButton(
            modifier = Modifier.weight(1.3f),
            height = 46.dp,
            onClick = onSwitchToSymbols
        ) {
            Text("?123", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }

        FunctionButton(
            modifier = Modifier.weight(1f),
            height = 46.dp,
            onClick = onSwitchToEmoji
        ) {
            Icon(
                imageVector = Icons.Default.Mood,
                contentDescription = "Emoji",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }

        KeyButton(
            modifier = Modifier.weight(1f),
            text = ",",
            height = 46.dp,
            onClick = { onKey(",") }
        )

        SpaceBar(
            modifier = Modifier.weight(4.2f),
            height = 46.dp,
            onTap = onSpaceTap,
            onLongPress = onSpaceLongPress
        )

        KeyButton(
            modifier = Modifier.weight(1f),
            text = ".",
            height = 46.dp,
            onClick = { onKey(".") }
        )

        FunctionButton(
            modifier = Modifier.weight(1.5f),
            height = 46.dp,
            onClick = onEnter,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardReturn,
                contentDescription = "Enter",
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun Symbols1Layout(
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onSpaceTap: () -> Unit,
    onSpaceLongPress: () -> Unit,
    onSwitchToAbc: () -> Unit,
    onSwitchToSymbols2: () -> Unit,
    onSwitchToEmoji: () -> Unit
) {
    val row1 = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    val row2 = listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/")
    val row3 = listOf("*", "\"", "'", ":", ";", "!", "?")

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (k in row1) KeyButton(modifier = Modifier.weight(1f), text = k, onClick = { onKey(k) })
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (k in row2) KeyButton(modifier = Modifier.weight(1f), text = k, onClick = { onKey(k) })
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FunctionButton(modifier = Modifier.weight(1.5f), onClick = onSwitchToSymbols2) {
            Text("=\\<", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        for (k in row3) KeyButton(modifier = Modifier.weight(1f), text = k, onClick = { onKey(k) })
        FunctionButton(modifier = Modifier.weight(1.5f), onClick = onBackspace) {
            Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace", modifier = Modifier.size(20.dp))
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FunctionButton(modifier = Modifier.weight(1.3f), onClick = onSwitchToAbc) {
            Text("ABC", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        FunctionButton(modifier = Modifier.weight(1f), onClick = onSwitchToEmoji) {
            Icon(Icons.Default.Mood, contentDescription = "Emoji", modifier = Modifier.size(20.dp))
        }
        KeyButton(modifier = Modifier.weight(1f), text = ",", onClick = { onKey(",") })
        SpaceBar(modifier = Modifier.weight(4.2f), onTap = onSpaceTap, onLongPress = onSpaceLongPress)
        KeyButton(modifier = Modifier.weight(1f), text = ".", onClick = { onKey(".") })
        FunctionButton(modifier = Modifier.weight(1.5f), onClick = onEnter, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Icon(Icons.AutoMirrored.Filled.KeyboardReturn, contentDescription = "Enter", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Symbols2Layout(
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onSpaceTap: () -> Unit,
    onSpaceLongPress: () -> Unit,
    onSwitchToAbc: () -> Unit,
    onSwitchToSymbols1: () -> Unit,
    onSwitchToEmoji: () -> Unit
) {
    val row1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆")
    val row2 = listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\")
    val row3 = listOf("%", "_", "<", ">", "[", "]", "©")

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (k in row1) KeyButton(modifier = Modifier.weight(1f), text = k, onClick = { onKey(k) })
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (k in row2) KeyButton(modifier = Modifier.weight(1f), text = k, onClick = { onKey(k) })
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FunctionButton(modifier = Modifier.weight(1.5f), onClick = onSwitchToSymbols1) {
            Text("?123", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        for (k in row3) KeyButton(modifier = Modifier.weight(1f), text = k, onClick = { onKey(k) })
        FunctionButton(modifier = Modifier.weight(1.5f), onClick = onBackspace) {
            Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace", modifier = Modifier.size(20.dp))
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FunctionButton(modifier = Modifier.weight(1.3f), onClick = onSwitchToAbc) {
            Text("ABC", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        FunctionButton(modifier = Modifier.weight(1f), onClick = onSwitchToEmoji) {
            Icon(Icons.Default.Mood, contentDescription = "Emoji", modifier = Modifier.size(20.dp))
        }
        KeyButton(modifier = Modifier.weight(1f), text = ",", onClick = { onKey(",") })
        SpaceBar(modifier = Modifier.weight(4.2f), onTap = onSpaceTap, onLongPress = onSpaceLongPress)
        KeyButton(modifier = Modifier.weight(1f), text = ".", onClick = { onKey(".") })
        FunctionButton(modifier = Modifier.weight(1.5f), onClick = onEnter, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Icon(Icons.AutoMirrored.Filled.KeyboardReturn, contentDescription = "Enter", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun EmojiLayout(
    onEmojiClick: (String) -> Unit,
    onBackspace: () -> Unit,
    onSwitchToAbc: () -> Unit,
    onSpaceTap: () -> Unit,
    onSpaceLongPress: () -> Unit
) {
    val emojis = remember {
        listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇",
            "🙂", "🙃", "😉", "😌", "😍", "🥰", "😘", "😋", "😛", "😜",
            "🤪", "🤨", "🧐", "🤓", "😎", "🥳", "😏", "😒", "😞", "😔",
            "😟", "😕", "🙁", "😣", "😖", "😫", "😩", "🥺", "😢", "😭",
            "😤", "😠", "😡", "🤯", "😳", "🥵", "🥶", "😱", "😨", "😰",
            "😥", "😓", "🤗", "🤔", "🤭", "🤫", "🤥", "😶", "😐", "😑",
            "👍", "👎", "👏", "🙌", "🤝", "✌️", "🤞", "🤟", "🤘", "👌",
            "❤️", "💔", "✨", "🔥", "💯", "🎉", "⭐", "🚀", "💡", "☕"
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(emojis) { emoji ->
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onEmojiClick(emoji) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emoji, fontSize = 22.sp, textAlign = TextAlign.Center)
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FunctionButton(modifier = Modifier.weight(1.5f), onClick = onSwitchToAbc) {
                Text("ABC", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            SpaceBar(modifier = Modifier.weight(5f), onTap = onSpaceTap, onLongPress = onSpaceLongPress)
            FunctionButton(modifier = Modifier.weight(1.5f), onClick = onBackspace) {
                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun KeyButton(
    modifier: Modifier = Modifier,
    text: String,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(5.dp),
        tonalElevation = 2.dp,
        shadowElevation = 1.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Normal
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun FunctionButton(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick),
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(5.dp),
        tonalElevation = 1.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun SpaceBar(
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(5.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        onTap()
                    },
                    onLongPress = {
                        // Long press (~400ms) starts dictation mode. Does NOT insert a space.
                        onLongPress()
                    }
                )
            },
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(5.dp),
        tonalElevation = 2.dp,
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "English (US)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = "Hold for Dictation",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
