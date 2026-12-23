package com.dmgallery.campfire

import android.content.ContextWrapper
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class ParallelToolCallsTest {

    private val fullProfile = ProfileEntity(
        id = "general",
        name = "Chat",
        systemPrompt = SYSTEM_PROMPT,
        createdAt = 0L,
        toolsEnabled = true,
        webSearchEnabled = true,
        kiwixEnabled = true,
        smartSearchEnabled = true,
        contactsEnabled = true,
        phoneToolsEnabled = true,
        imageGenEnabled = true,
        musicGenEnabled = true,
        sessionNotesEnabled = true
    )

    @Test
    fun executeBatchParallelRunsConcurrentlyAndPreservesOrder() = runBlocking {
        val start = System.currentTimeMillis()
        val results = ParallelToolRunner.executeBatchParallel(listOf(0, 1, 2)) { idx ->
            delay(150L)
            idx
        }
        val elapsed = System.currentTimeMillis() - start

        assertEquals(listOf(0, 1, 2), results)
        assertTrue(
            "Expected 3x150ms tasks to run concurrently (<380ms), took ${elapsed}ms",
            elapsed < 380L
        )
    }

    @Test
    fun toolGateAttachesSearchAlongsideLocalToolsForCompoundPrompts() {
        val calcPlusSearch = ToolGate.selectTools(
            "calculate 24 * 12 and look up the latest IRC code for header spans",
            fullProfile
        )
        assertTrue("Expected CALCULATE", GatedTool.CALCULATE in calcPlusSearch)
        assertTrue("Expected SEARCH", GatedTool.SEARCH in calcPlusSearch)

        val kbPlusSearch = ToolGate.selectTools(
            "check my notes for the barn roof and research current price of metal roofing",
            fullProfile
        )
        assertTrue("Expected KB_READ", GatedTool.KB_READ in kbPlusSearch)
        assertTrue("Expected SEARCH", GatedTool.SEARCH in kbPlusSearch)

        val docsPlusSearch = ToolGate.selectTools(
            "compare this attached spec sheet vs the latest model specs",
            fullProfile,
            hasAttachment = true
        )
        assertTrue("Expected DOCS_OCR", GatedTool.DOCS_OCR in docsPlusSearch)
        assertTrue("Expected SEARCH", GatedTool.SEARCH in docsPlusSearch)

        val pureCalc = ToolGate.selectTools("calculate 5' 3 1/2\" + 2' 9 3/4\"", fullProfile)
        assertEquals(setOf(GatedTool.CALCULATE), pureCalc)
    }

    @Test
    fun chatReplyGuardAllowsPartialSuccessInParallelBatch() {
        val partialEmpty = ChatReplyGuard.evaluate(
            rawReply = "The board feet total is 48 bf based on your dimensions; offline notes had no matching entry.",
            cleanReply = "The board feet total is 48 bf based on your dimensions; offline notes had no matching entry.",
            toolOutcomes = listOf(
                ToolOutcome("calculate", ToolCallStatus.OK, "48 bf"),
                ToolOutcome("kb", ToolCallStatus.EMPTY, "no notes found")
            ),
            toolsWereAttached = true
        )
        assertFalse("Partial batch [OK, EMPTY] with non-blank reply must not retry", partialEmpty.shouldRetry)

        val partialError = ChatReplyGuard.evaluate(
            rawReply = "Here is the calculation result: 48 bf.",
            cleanReply = "Here is the calculation result: 48 bf.",
            toolOutcomes = listOf(
                ToolOutcome("calculate", ToolCallStatus.OK, "48 bf"),
                ToolOutcome("webSearch", ToolCallStatus.ERROR, "Web search unavailable")
            ),
            toolsWereAttached = true
        )
        assertFalse("Partial batch [OK, ERROR] with non-blank reply must not retry", partialError.shouldRetry)

        val partialBlank = ChatReplyGuard.evaluate(
            rawReply = "",
            cleanReply = "",
            toolOutcomes = listOf(
                ToolOutcome("calculate", ToolCallStatus.OK, "48 bf"),
                ToolOutcome("webSearch", ToolCallStatus.ERROR, "Web search unavailable")
            ),
            toolsWereAttached = true
        )
        assertTrue("Partial batch with blank reply must retry", partialBlank.shouldRetry)

        val allFailed = ChatReplyGuard.evaluate(
            rawReply = "Sorry, nothing worked.",
            cleanReply = "Sorry, nothing worked.",
            toolOutcomes = listOf(
                ToolOutcome("kb", ToolCallStatus.EMPTY, "no notes found"),
                ToolOutcome("webSearch", ToolCallStatus.ERROR, "Web search unavailable")
            ),
            toolsWereAttached = true
        )
        assertTrue("Batch where all tools failed must retry", allFailed.shouldRetry)
    }

    @Test
    fun unifiedSearchMultiSearchRunsConcurrentlyAndLabelsSections() {
        val callCount = AtomicInteger(0)
        val seenQueries = Collections.synchronizedList(mutableListOf<String>())
        val tool = object : UnifiedSearchTool(ContextWrapper(null), null, null) {
            override fun isOnline(): Boolean = true
            override fun executeSearch(query: String, scope: String): String {
                callCount.incrementAndGet()
                seenQueries.add(query)
                Thread.sleep(150L)
                return "result for $query"
            }
        }

        val start = System.currentTimeMillis()
        val output = tool.multiSearch(
            listOf("alpha query", "  ALPHA QUERY  ", "beta query", "gamma query", "delta query", "fifth ignored")
        )
        val elapsed = System.currentTimeMillis() - start

        assertEquals("Duplicates removed and capped at 4", 4, callCount.get())
        assertTrue("Expected 4x150ms searches to run concurrently (<420ms), took ${elapsed}ms", elapsed < 420L)
        assertTrue(output.contains("=== Query: alpha query ===\nresult for alpha query"))
        assertTrue(output.contains("=== Query: beta query ===\nresult for beta query"))
        assertTrue(output.contains("=== Query: gamma query ===\nresult for gamma query"))
        assertTrue(output.contains("=== Query: delta query ===\nresult for delta query"))
        assertFalse(output.contains("fifth ignored"))
    }

    @Test
    fun turnGuardBatchModePreventsSiblingRaceAndCommitsAfterBatch() {
        val guard = TurnGuard()
        val alarmTools = AlarmTools(context = ContextWrapper(null), turnGuard = guard)
        val reminderTools = ReminderTools(context = ContextWrapper(null), turnGuard = guard)

        guard.batchMode = true
        guard.recordWebSearch()

        assertFalse("isWebSearchTurn must stay false until commitBatch()", guard.isWebSearchTurn)
        assertFalse(
            "Sibling AlarmTools must not refuse during batch before commit",
            alarmTools.setAlarm("07:30", "Work", "").startsWith("Refused:")
        )
        assertFalse(
            "Sibling ReminderTools must not refuse during batch before commit",
            reminderTools.addReminder("Meeting", "2026-11-03 14:30").startsWith("Refused:")
        )

        guard.batchMode = false
        guard.commitBatch()

        assertTrue("isWebSearchTurn must be true after commitBatch()", guard.isWebSearchTurn)
        assertTrue(
            "AlarmTools must refuse after webSearch batch commits",
            alarmTools.setAlarm("07:30", "Work", "").startsWith("Refused:")
        )

        guard.reset()
        assertFalse(guard.isWebSearchTurn)
        assertFalse(guard.batchMode)
    }
}
