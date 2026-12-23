package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KbUtilsTest {

    @Test
    fun testApplySectionPatchesCreateMergeDedupeAndTrim() {
        val created = KbUtils.applySectionPatches(
            existingContent = "",
            patches = listOf(
                KbUtils.SectionPatch("Overview", "add", listOf("Client: Joel", "Build: New house")),
                KbUtils.SectionPatch("Progress", "add", listOf("Framed front wall"))
            ),
            category = "User Projects"
        )
        assertTrue(created.contains("## Overview"))
        assertTrue(created.contains("- Client: Joel"))
        assertTrue(created.contains("## Progress"))
        assertTrue(created.contains("- Framed front wall"))

        // Duplicate bullet is ignored; Next Steps becomes checklist
        val updated = KbUtils.applySectionPatches(
            existingContent = created,
            patches = listOf(
                KbUtils.SectionPatch("Progress", "add", listOf("Framed front wall", "Installed 36\" header")),
                KbUtils.SectionPatch("Next Steps", "add", listOf("Sheathe exterior"))
            ),
            category = "User Projects"
        )
        assertEquals(1, Regex("Framed front wall").findAll(updated).count())
        assertTrue(updated.contains("## Next Steps\n- [ ] Sheathe exterior"))

        // Trimming preserves Overview and trims oldest Progress bullets first
        val manyProgress = (1..25).map { "Progress item number $it with extra descriptive text to fill space" }
        val bigNote = KbUtils.applySectionPatches(
            existingContent = updated,
            patches = listOf(KbUtils.SectionPatch("Progress", "add", manyProgress)),
            category = "User Projects",
            maxChars = 400
        )
        assertTrue(bigNote.length <= 400)
        assertTrue(bigNote.contains("## Overview"))
        assertTrue(bigNote.contains("- Client: Joel"))
    }

    @Test
    fun testShouldRunNoteCuratorGate() {
        assertFalse(KbUtils.shouldRunNoteCurator("How many jack studs do I need for a 36\" header?"))
        assertFalse(KbUtils.shouldRunNoteCurator("Change the title of the note"))
        assertFalse(KbUtils.shouldRunNoteCurator("Rename the note to Joel's House"))
        assertFalse(KbUtils.shouldRunNoteCurator("Hey there!"))
        assertFalse(KbUtils.shouldRunNoteCurator("Thanks"))

        assertTrue(KbUtils.shouldRunNoteCurator("We framed the front wall today"))
        assertTrue(KbUtils.shouldRunNoteCurator("This is a new house build for Joel"))
        assertTrue(KbUtils.shouldRunNoteCurator("Save this to my project note: 36 inch header needs 1 jack stud"))
    }

    @Test
    fun testStripLeadingGreeting() {
        assertEquals(
            "You need 1 jack stud on each side for a 36-inch header.",
            KbUtils.stripLeadingGreeting(
                "Hey there! You need 1 jack stud on each side for a 36-inch header.",
                isOngoingConversation = true
            )
        )
        assertEquals(
            "Let's look at the framing.",
            KbUtils.stripLeadingGreeting(
                "Hello Ryan, Let's look at the framing.",
                isOngoingConversation = true
            )
        )
        assertEquals(
            "Hello! How can I help you today?",
            KbUtils.stripLeadingGreeting(
                "Hello! How can I help you today?",
                isOngoingConversation = false
            )
        )
    }

    @Test
    fun testIsGenericTitle() {
        assertTrue(KbUtils.isGenericTitle("Front wall framing progress"))
        assertTrue(KbUtils.isGenericTitle("New project"))
        assertFalse(KbUtils.isGenericTitle("Joel's House – New Build"))
        assertFalse(KbUtils.isGenericTitle("Kitchen Remodel"))
    }

    @Test
    fun testRecallOmitsTitlesIndexAndBlocksSubstringAndLowSpecificityFalsePositives() {
        val notes = listOf(
            KbEntryEntity(
                id = "n1",
                kbId = "general",
                topic = "User Projects",
                title = "Joel's House – New Build",
                content = "## Overview\n- Outdoor deck and location category details",
                createdAt = 100L,
                updatedAt = 300L
            ),
            KbEntryEntity(
                id = "n2",
                kbId = "general",
                topic = "User Projects",
                title = "Pocket Door Estimate",
                content = "## Overview\n- Check overhead track and rollers on two interior doors",
                createdAt = 100L,
                updatedAt = 200L
            )
        )

        // Substrings ("cat" in "category"/"location", "door" in "outdoor") and generic "house" alone must NOT pull in n1
        val unrelated = KbUtils.buildInjectionBlock(
            notes = notes.take(1),
            promptText = "house is ~ 20 to 30 years old, im going to look at my cat later today"
        )
        assertEquals("Unrelated notes and unconditional title index must not be injected", "", unrelated)

        // Relevant note matches on current turn, and stays recalled on turn 2 via recentContextText
        val recalledTurn2 = KbUtils.buildInjectionBlock(
            notes = notes,
            promptText = "house is ~ 20 to 30 years old, im going to look at them later today for an estimate",
            recentContextText = "I need to repair some pocket doors"
        )
        assertFalse(recalledTurn2.contains("Saved notes index:"))
        assertFalse("Unrelated Joel's House note must not leak in", recalledTurn2.contains("Joel's House"))
        assertTrue("Pocket Door Estimate must be recalled across turns", recalledTurn2.contains("Pocket Door Estimate"))
    }

    @Test
    fun testPermissiveNoteCuratorGateAndMultiTurnPassThrough() {
        // Apostrophe-free mobile typing passes
        assertTrue(KbUtils.shouldRunNoteCurator("house is ~ 20 to 30 years old, im going to look at them later today for an estimate"))
        assertTrue(KbUtils.shouldRunNoteCurator("My dog weighs 45 lbs, how much Benadryl is safe?"))
        // Short multi-turn follow-up passes when prior user messages exist
        assertTrue(
            KbUtils.shouldRunNoteCurator(
                message = "What material are the doors made of?: Wood",
                recentUserMessages = listOf("I need to repair some pocket doors")
            )
        )
        // Greetings still skip even in multi-turn chats
        assertFalse(
            KbUtils.shouldRunNoteCurator(
                message = "Thanks!",
                recentUserMessages = listOf("I need to repair some pocket doors")
            )
        )
    }

    @Test
    fun testFuzzyDedupeAndFactReplacement() {
        val existing = listOf(
            KbEntryEntity(
                id = "u1",
                kbId = "general",
                topic = "User Info",
                title = "User Info",
                content = "- Lives in New Hampshire",
                createdAt = 1L,
                updatedAt = 10L
            ),
            KbEntryEntity(
                id = "p1",
                kbId = "general",
                topic = "User Projects",
                title = "Pocket Door Estimate",
                content = "## Overview\n- House is 20 to 30 years old\n- Two wood pocket doors",
                createdAt = 1L,
                updatedAt = 20L
            ),
            KbEntryEntity(
                id = "t1",
                kbId = "general",
                topic = "To Do",
                title = "Fix faucet",
                content = "Location: Kitchen",
                createdAt = 1L,
                updatedAt = 30L
            )
        )

        val matchedProject = KbUtils.findBestMatchingNote(existing, "Pocket Door Repair", "User Projects")
        assertEquals("p1", matchedProject?.id)

        val matchedProfile = KbUtils.findBestMatchingNote(existing, "User Background", "User Info")
        assertEquals("u1", matchedProfile?.id)

        val distinctTodo = KbUtils.findBestMatchingNote(existing, "Change oil", "To Do")
        assertEquals(null, distinctTodo)

        val corrected = KbUtils.removeReplacedLines(existing[1].content, "20 to 30 years old")
        assertTrue(corrected.contains("## Overview"))
        assertFalse(corrected.contains("20 to 30 years old"))
        assertTrue(corrected.contains("Two wood pocket doors"))
    }

    @Test
    fun testUserInfoTitlePrioritizedOverNewerFallbackTopicNote() {
        val notes = listOf(
            // Newer note whose topic fell back to "User Info" (appears first when sorted by updatedAt DESC)
            KbEntryEntity(
                id = "hobby",
                kbId = "general",
                topic = "User Info",
                title = "Woodworking Hobby",
                content = "- Likes building cabinets on weekends",
                createdAt = 100L,
                updatedAt = 500L
            ),
            // Canonical "User Info" profile note (older updatedAt)
            KbEntryEntity(
                id = "profile",
                kbId = "general",
                topic = "User Info",
                title = "User Info",
                content = "- Works in residential construction and does client estimates",
                createdAt = 50L,
                updatedAt = 200L
            )
        )

        val injected = KbUtils.buildInjectionBlock(
            notes = notes,
            promptText = "how can i check the hardware when i go there tonight"
        )
        assertTrue("Must label User Info as User Profile", injected.contains("User Profile"))
        assertTrue("Must pick canonical 'User Info' note over newer fallback note", injected.contains("does client estimates"))
        assertFalse("Unrelated fallback note must not hijack User Info slot", injected.contains("Woodworking Hobby"))
    }
}
