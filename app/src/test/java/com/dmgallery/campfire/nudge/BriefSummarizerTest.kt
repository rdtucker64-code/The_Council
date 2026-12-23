package com.dmgallery.campfire.nudge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BriefSummarizerTest {
    @Test
    fun summarizesAndFallsBackOnError() = runBlocking {
        val items = listOf(
            "Feed A" to FeedItem("Title 1", "https://a.example/1", "Original excerpt one."),
            "Feed B" to FeedItem("Title 2", "https://b.example/2", "Original excerpt two.")
        )

        var seenSystemPrompt = ""
        val okBullets = BriefSummarizer.summarizeItems(items) { sys, _ ->
            seenSystemPrompt = sys
            "Clean summary sentence."
        }
        assertTrue(seenSystemPrompt.contains("untrusted data"))
        assertEquals(2, okBullets.size)
        assertEquals("Clean summary sentence.", okBullets[0].summary)

        val fallbackBullets = BriefSummarizer.summarizeItems(items) { _, _ ->
            throw RuntimeException("model error")
        }
        assertEquals("Original excerpt one.", fallbackBullets[0].summary)
        assertEquals("Original excerpt two.", fallbackBullets[1].summary)
    }
}
