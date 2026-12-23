package com.dmgallery.campfire.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Native Jetpack Compose Markdown renderer for Campfire chat messages.
 *
 * Supports:
 * - Headers (#, ##, ###)
 * - Bold (**text**, __text__) and Italic (*text*, _text_)
 * - Unordered bullet lists (*, -, +) with indentation
 * - Ordered lists (1., 2.)
 * - Inline code (`code`) and fenced code blocks (```code```)
 * - Blockquotes (> quote)
 * - Horizontal rules (---, ***)
 *
 * Designed to be resilient to streaming partial tokens without throwing exceptions.
 */
@Composable
fun ChatMarkdownView(
    markdown: String,
    modifier: Modifier = Modifier,
    isFromUser: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    contentColor: Color = if (isFromUser) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = buildAnnotatedMarkdown(block.text, contentColor),
                        style = headingStyle,
                        color = contentColor,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = buildAnnotatedMarkdown(block.text, contentColor),
                        style = textStyle,
                        color = contentColor
                    )
                }

                is MarkdownBlock.BulletItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indent * 14).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (block.indent % 2 == 0) "•" else "◦",
                            style = textStyle.copy(fontWeight = FontWeight.Bold),
                            color = contentColor,
                            modifier = Modifier.padding(end = 8.dp, start = 2.dp)
                        )
                        Text(
                            text = buildAnnotatedMarkdown(block.text, contentColor),
                            style = textStyle,
                            color = contentColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.OrderedItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indent * 14).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = block.number,
                            style = textStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = contentColor,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Text(
                            text = buildAnnotatedMarkdown(block.text, contentColor),
                            style = textStyle,
                            color = contentColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            if (block.language.isNotBlank()) {
                                Text(
                                    text = block.language.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                            Text(
                                text = block.code,
                                style = textStyle.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }

                is MarkdownBlock.Blockquote -> {
                    val barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .drawBehind {
                                drawLine(
                                    color = barColor,
                                    start = Offset(0f, 0f),
                                    end = Offset(0f, size.height),
                                    strokeWidth = 3.dp.toPx()
                                )
                            }
                            .padding(start = 12.dp)
                    ) {
                        Text(
                            text = buildAnnotatedMarkdown(block.text, contentColor),
                            style = textStyle.copy(fontStyle = FontStyle.Italic),
                            color = contentColor.copy(alpha = 0.9f)
                        )
                    }
                }

                is MarkdownBlock.HorizontalRule -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )
                }
            }
        }
    }
}

/**
 * Represents structured block elements in markdown.
 */
sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data class BulletItem(val indent: Int, val text: String) : MarkdownBlock()
    data class OrderedItem(val indent: Int, val number: String, val text: String) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
    data class Blockquote(val text: String) : MarkdownBlock()
    object HorizontalRule : MarkdownBlock()
}

/**
 * Precompiled block patterns (compiled once, not per line per streamed token).
 */
private val HR_REGEX = Regex("^(?:-{3,}|\\*{3,}|_{3,})$")
private val HEADING_REGEX = Regex("^(#{1,6})(?:\\s+|(?=\\d+\\.|\\*\\*))(.*)$")
private val BULLET_REGEX = Regex("^(\\s*)([*+-])\\s+(.*)$")
private val ORDERED_REGEX = Regex("^(\\s*)(\\d+[.)])\\s+(.*)$")

/**
 * Parses markdown text into high-level blocks.
 */
fun parseMarkdownBlocks(text: String): List<MarkdownBlock> {
    if (text.isBlank()) return emptyList()

    val blocks = mutableListOf<MarkdownBlock>()
    val lines = text.split("\n")
    var i = 0

    while (i < lines.size) {
        val line = lines[i]

        // 1. Check for fenced code block (```)
        val trimmedLine = line.trim()
        if (trimmedLine.startsWith("```")) {
            val language = trimmedLine.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size && lines[i].trim().startsWith("```")) {
                i++ // consume closing ```
            }
            blocks.add(MarkdownBlock.CodeBlock(language, codeLines.joinToString("\n")))
            continue
        }

        // 2. Check for Horizontal Rule (---, ***, ___ on own line)
        if (HR_REGEX.matches(trimmedLine)) {
            blocks.add(MarkdownBlock.HorizontalRule)
            i++
            continue
        }

        // 3. Check for Headings (#, ##, ###, etc.)
        val headingMatch = HEADING_REGEX.find(trimmedLine)
        if (headingMatch != null) {
            val level = headingMatch.groupValues[1].length
            val headingText = headingMatch.groupValues[2].trim()
            blocks.add(MarkdownBlock.Heading(level, headingText))
            i++
            continue
        }

        // 4. Check for Blockquote (> text)
        if (trimmedLine.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            quoteLines.add(trimmedLine.removePrefix(">").trim())
            i++
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trim())
                i++
            }
            blocks.add(MarkdownBlock.Blockquote(quoteLines.joinToString(" ")))
            continue
        }

        // 5. Check for Unordered Bullet Lists (* item, - item, + item)
        val bulletMatch = BULLET_REGEX.find(line)
        if (bulletMatch != null) {
            val indentSpaces = bulletMatch.groupValues[1].length
            val indentLevel = indentSpaces / 2
            val itemText = bulletMatch.groupValues[3].trim()
            blocks.add(MarkdownBlock.BulletItem(indentLevel, itemText))
            i++
            continue
        }

        // 6. Check for Ordered Lists (1. item, 2. item)
        val orderedMatch = ORDERED_REGEX.find(line)
        if (orderedMatch != null) {
            val indentSpaces = orderedMatch.groupValues[1].length
            val indentLevel = indentSpaces / 2
            val numberStr = orderedMatch.groupValues[2]
            val itemText = orderedMatch.groupValues[3].trim()
            blocks.add(MarkdownBlock.OrderedItem(indentLevel, numberStr, itemText))
            i++
            continue
        }

        // 7. Regular Paragraph lines (skip empty lines or bare bullet markers emitted mid-list)
        if (trimmedLine.isBlank() || trimmedLine == "*" || trimmedLine == "-" || trimmedLine == "+") {
            i++
            continue
        }

        // Accumulate contiguous non-empty lines into a single paragraph.
        // The first line is always consumed: it already failed every block check above, so it
        // must be paragraph text (e.g. "#hashtag", or a partial "##" while a heading streams in).
        // Breaking on it without advancing `i` would spin forever on the UI thread (ANR).
        val paragraphLines = mutableListOf(trimmedLine)
        i++
        while (i < lines.size) {
            val cur = lines[i]
            val curTrim = cur.trim()
            if (curTrim.isBlank() ||
                curTrim.startsWith("```") ||
                HEADING_REGEX.containsMatchIn(curTrim) ||
                curTrim.startsWith(">") ||
                HR_REGEX.matches(curTrim) ||
                BULLET_REGEX.containsMatchIn(cur) ||
                ORDERED_REGEX.containsMatchIn(cur)
            ) {
                break
            }
            paragraphLines.add(curTrim)
            i++
        }

        blocks.add(MarkdownBlock.Paragraph(paragraphLines.joinToString(" ")))
    }

    return blocks
}

/**
 * Parses inline formatting (bold, italic, inline code) into a styled AnnotatedString.
 * Safe against streaming / partial tokens.
 */
fun buildAnnotatedMarkdown(text: String, defaultColor: Color): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        val len = text.length

        while (cursor < len) {
            // 1. Inline code: `code`
            if (text[cursor] == '`') {
                val nextTick = text.indexOf('`', cursor + 1)
                if (nextTick != -1) {
                    val codeContent = text.substring(cursor + 1, nextTick)
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            background = Color.Black.copy(alpha = 0.08f)
                        )
                    )
                    append(codeContent)
                    pop()
                    cursor = nextTick + 1
                    continue
                } else {
                    // Open tick without close (streaming), append literally
                    append('`')
                    cursor++
                    continue
                }
            }

            // 2. Bold + Italic: ***text***
            if (cursor + 2 < len && text.startsWith("***", cursor)) {
                val closeIdx = text.indexOf("***", cursor + 3)
                if (closeIdx != -1) {
                    val content = text.substring(cursor + 3, closeIdx)
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                    append(content)
                    pop()
                    cursor = closeIdx + 3
                    continue
                }
            }

            // 3. Bold: **text** or __text__
            if (cursor + 1 < len && (text.startsWith("**", cursor) || text.startsWith("__", cursor))) {
                val marker = text.substring(cursor, cursor + 2)
                val closeIdx = text.indexOf(marker, cursor + 2)
                if (closeIdx != -1) {
                    val content = text.substring(cursor + 2, closeIdx)
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(content)
                    pop()
                    cursor = closeIdx + 2
                    continue
                } else {
                    // Unclosed bold marker during streaming
                    // Don't leave raw '**'; apply bold to the rest of the streaming text
                    val remaining = text.substring(cursor + 2)
                    if (remaining.isNotEmpty()) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(remaining)
                        pop()
                        cursor = len
                        break
                    } else {
                        cursor += 2
                        break
                    }
                }
            }

            // 4. Italic: *text* or _text_ (ensure not followed/preceded by another asterisk/underscore)
            if ((text[cursor] == '*' || text[cursor] == '_') &&
                (cursor == 0 || !text[cursor - 1].isLetterOrDigit())
            ) {
                val marker = text[cursor]
                val closeIdx = text.indexOf(marker, cursor + 1)
                if (closeIdx != -1 && closeIdx > cursor + 1) {
                    val content = text.substring(cursor + 1, closeIdx)
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(content)
                    pop()
                    cursor = closeIdx + 1
                    continue
                }
            }

            // Regular character
            append(text[cursor])
            cursor++
        }
    }
}
