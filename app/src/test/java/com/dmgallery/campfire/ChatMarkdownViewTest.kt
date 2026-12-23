package com.dmgallery.campfire

import com.dmgallery.campfire.ui.MarkdownBlock
import com.dmgallery.campfire.ui.buildAnnotatedMarkdown
import com.dmgallery.campfire.ui.parseMarkdownBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.graphics.Color

class ChatMarkdownViewTest {

    @Test
    fun testParseHeaders() {
        val md = """
            # Header 1
            ## Header 2
            ### Header 3
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Heading && (blocks[0] as MarkdownBlock.Heading).level == 1)
        assertTrue(blocks[1] is MarkdownBlock.Heading && (blocks[1] as MarkdownBlock.Heading).level == 2)
        assertTrue(blocks[2] is MarkdownBlock.Heading && (blocks[2] as MarkdownBlock.Heading).level == 3)
    }

    @Test
    fun testParseBulletListWithIndentation() {
        val md = """
            * **1861:** The War Begins
              * **Fort Sumter:** Guns open fire.
            * **1862:** The Bloodiest Year
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.BulletItem)
        assertEquals(0, (blocks[0] as MarkdownBlock.BulletItem).indent)
        assertTrue(blocks[1] is MarkdownBlock.BulletItem)
        assertEquals(1, (blocks[1] as MarkdownBlock.BulletItem).indent)
        assertTrue(blocks[2] is MarkdownBlock.BulletItem)
        assertEquals(0, (blocks[2] as MarkdownBlock.BulletItem).indent)
    }

    @Test
    fun testParseOrderedList() {
        val md = """
            1. **Diversify:** Don't stick to just a few crops.
            2. **Build Soil Health:** Focus on crops that help soil.
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.OrderedItem)
        assertEquals("1.", (blocks[0] as MarkdownBlock.OrderedItem).number)
        assertTrue(blocks[1] is MarkdownBlock.OrderedItem)
        assertEquals("2.", (blocks[1] as MarkdownBlock.OrderedItem).number)
    }

    @Test
    fun testParseCodeBlock() {
        val md = """
            Here is some code:
            ```kotlin
            val year = 1861
            println(year)
            ```
            Done.
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Paragraph)
        assertTrue(blocks[1] is MarkdownBlock.CodeBlock)
        assertEquals("kotlin", (blocks[1] as MarkdownBlock.CodeBlock).language)
        assertTrue(blocks[2] is MarkdownBlock.Paragraph)
    }

    @Test
    fun testBuildAnnotatedMarkdownStreamingSafe() {
        // Test unclosed bold during streaming
        val partialStreaming = "The war began in **1861"
        val annotated = buildAnnotatedMarkdown(partialStreaming, Color.White)
        assertEquals("The war began in 1861", annotated.text)
        assertTrue(annotated.spanStyles.isNotEmpty())

        // Test fully closed bold
        val closed = "The American Civil War started in **1861**."
        val annotatedClosed = buildAnnotatedMarkdown(closed, Color.White)
        assertEquals("The American Civil War started in 1861.", annotatedClosed.text)
        assertTrue(annotatedClosed.spanStyles.isNotEmpty())
    }

    @Test
    fun testParseHeadersWithoutSpaceAndStreamingHashesDoesNotHang() {
        val md = """
            ### 1. **Layout and Markings**
            *   **Measure** Mark out the exact location of the exterior walls on the subfloor.
            *
            *   Use a level and chalk line to ensure they are straight and square.

            ###2. **Framing the Walls**
            *   **Build the wall frames (studs) off the floor.

            #hashtag without space
            ###
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        assertTrue(blocks.isNotEmpty())
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.text.contains("2. **Framing the Walls**") })
        assertTrue(blocks.any { it is MarkdownBlock.Paragraph && it.text.contains("#hashtag") })
    }
}
