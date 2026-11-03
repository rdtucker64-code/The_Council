package com.dmgallery.campfire.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCleanerTest {

    @Test
    fun testSelfCorrectionActually() {
        val input = "um, uh, meeting at 6, actually at 7"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("Meeting at 7.", cleaned)
    }

    @Test
    fun testSelfCorrectionSorry() {
        val input = "the party is on Friday, sorry on Saturday"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("The party is on Saturday.", cleaned)
    }

    @Test
    fun testSelfCorrectionIMean() {
        val input = "call Dave, I mean call Bob"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("Call Bob.", cleaned)
    }

    @Test
    fun testFillerRemoval() {
        val input = "um you know we should uh start the presentation"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("We should start the presentation.", cleaned)
    }

    @Test
    fun testSpokenListFormattingThreeItems() {
        val input = "we need milk, eggs, and bread"
        val cleaned = TextCleaner.deterministicClean(input)
        val expected = "- Milk\n- Eggs\n- Bread"
        assertEquals(expected, cleaned)
    }

    @Test
    fun testSpokenListWithListKeyword() {
        val input = "list apples and bananas"
        val cleaned = TextCleaner.deterministicClean(input)
        val expected = "- Apples\n- Bananas"
        assertEquals(expected, cleaned)
    }

    @Test
    fun testOrdinarySentenceNotBulleted() {
        val input = "let's go to the park this afternoon"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("Let's go to the park this afternoon.", cleaned)
        assertFalse(cleaned.startsWith("- "))
    }

    @Test
    fun testSentenceCapitalizationAndPunctuation() {
        val input = "hello world"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("Hello world.", cleaned)
    }

    @Test
    fun testPreservesMeaning() {
        val input = "the project deadline is tomorrow at 5 pm"
        val cleaned = TextCleaner.deterministicClean(input)
        assertEquals("The project deadline is tomorrow at 5 pm.", cleaned)
    }
}
