package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class OptionsParserTest {

    @Test
    fun testValidNumericStyles() {
        val replyDot = "You enter the dark cavern. What do you do?\n1. Light a torch\n2. Sneak forward\n3. Turn back"
        val parsedDot = OptionsParser.parse(replyDot)
        assertNotNull(parsedDot)
        assertEquals("You enter the dark cavern. What do you do?", parsedDot?.body)
        assertEquals(3, parsedDot?.options?.size)
        assertEquals("Light a torch", parsedDot?.options?.get(0))
        assertEquals("Sneak forward", parsedDot?.options?.get(1))
        assertEquals("Turn back", parsedDot?.options?.get(2))

        val replyParen = "What do you do?\n1) Light a torch\n2) Sneak forward\n3) Turn back"
        val parsedParen = OptionsParser.parse(replyParen)
        assertNotNull(parsedParen)
        assertEquals(3, parsedParen?.options?.size)
        assertEquals("Light a torch", parsedParen?.options?.get(0))

        val replyDash = "What do you do?\n1 - Light a torch\n2 - Sneak forward"
        val parsedDash = OptionsParser.parse(replyDash)
        assertNotNull(parsedDash)
        assertEquals(2, parsedDash?.options?.size)

        val replyColon = "What do you do?\n1: Light a torch\n2: Sneak forward"
        val parsedColon = OptionsParser.parse(replyColon)
        assertNotNull(parsedColon)
        assertEquals(2, parsedColon?.options?.size)
    }

    @Test
    fun testBoldAndOptionPrefixStyles() {
        val replyBoldDot = "Action:\n**1.** Open the chest\n**2.** Leave it alone"
        val parsedBoldDot = OptionsParser.parse(replyBoldDot)
        assertNotNull(parsedBoldDot)
        assertEquals("Action:", parsedBoldDot?.body)
        assertEquals(2, parsedBoldDot?.options?.size)
        assertEquals("Open the chest", parsedBoldDot?.options?.get(0))

        val replyBoldParen = "Action:\n**1)** Open the chest\n**2)** Leave it alone"
        val parsedBoldParen = OptionsParser.parse(replyBoldParen)
        assertNotNull(parsedBoldParen)
        assertEquals(2, parsedBoldParen?.options?.size)

        val replyOptionPrefix = "Choose:\nOption 1: Search the room\nOption 2: Open the door"
        val parsedOptionPrefix = OptionsParser.parse(replyOptionPrefix)
        assertNotNull(parsedOptionPrefix)
        assertEquals(2, parsedOptionPrefix?.options?.size)
        assertEquals("Search the room", parsedOptionPrefix?.options?.get(0))

        val replyBullet = "Choose:\n- 1. Search the room\n- 2. Open the door"
        val parsedBullet = OptionsParser.parse(replyBullet)
        assertNotNull(parsedBullet)
        assertEquals(2, parsedBullet?.options?.size)
    }

    @Test
    fun testLetteredStyles() {
        val replyUpper = "The guard watches you.\nA) Bribe the guard\nB) Attack\nC) Run away"
        val parsedUpper = OptionsParser.parse(replyUpper)
        assertNotNull(parsedUpper)
        assertEquals(3, parsedUpper?.options?.size)
        assertEquals("Bribe the guard", parsedUpper?.options?.get(0))

        val replyLower = "The guard watches you.\na. Bribe the guard\nb. Attack\nc. Run away"
        val parsedLower = OptionsParser.parse(replyLower)
        assertNotNull(parsedLower)
        assertEquals(3, parsedLower?.options?.size)
        assertEquals("Bribe the guard", parsedLower?.options?.get(0))
    }

    @Test
    fun testMiddleNumberedListIgnored() {
        val reply = "You check your inventory:\n1. Sword\n2. Shield\n\nWhat is your next move?"
        val parsed = OptionsParser.parse(reply)
        assertNull(parsed)
    }

    @Test
    fun testReplyNoOptions() {
        val reply = "The dragon roars and flies away into the night sky."
        val parsed = OptionsParser.parse(reply)
        assertNull(parsed)
    }

    @Test
    fun testSingleItemOnly() {
        val reply = "Room:\n1. Only one option"
        assertNull(OptionsParser.parse(reply))
    }

    @Test
    fun testSixOrMoreItems() {
        val reply = "Room:\n1. A\n2. B\n3. C\n4. D\n5. E\n6. F"
        assertNull(OptionsParser.parse(reply))
    }

    @Test
    fun testClosingSentenceAfterOptions() {
        val reply = "You find three paths:\n1. Left\n2. Middle\n3. Right\nChoose your path wisely."
        val parsed = OptionsParser.parse(reply)
        assertNull(parsed)
    }

    @Test
    fun testTolerateBlankLineBetweenItems() {
        val reply = "What will you do?\n\n1. Fight\n\n2. Run"
        val parsed = OptionsParser.parse(reply)
        assertNotNull(parsed)
        assertEquals(2, parsed?.options?.size)
        assertEquals("Fight", parsed?.options?.get(0))
        assertEquals("Run", parsed?.options?.get(1))
    }

    @Test
    fun testOptionExceedingMaxLength() {
        val longText = "A".repeat(161)
        val reply = "What will you do?\n1. Short option\n2. $longText"
        val parsed = OptionsParser.parse(reply)
        assertNull(parsed)
    }
}
