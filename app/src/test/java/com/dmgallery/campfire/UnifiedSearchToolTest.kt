package com.dmgallery.campfire

import android.content.Context
import android.content.ContextWrapper
import com.google.ai.edge.litertlm.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedSearchToolTest {

    private val mockContext: Context = ContextWrapper(null)

    @Test
    fun testEmptyOrBlankQueryReturnsPrompt() {
        val tool = object : UnifiedSearchTool(mockContext, null, null) {
            override fun isOnline(): Boolean = true
        }

        val resBlank = tool.smartSearch("   ")
        assertEquals("Please provide a valid search query.", resBlank)
    }

    @Test
    fun testWebSearchReturnsDirectlyWithoutKiwixWhenOnline() {
        val sources = mutableListOf<String>()
        val tool = object : UnifiedSearchTool(mockContext, null, null, onSources = { sources.add(it) }) {
            override fun isOnline(): Boolean = true
        }

        val res = tool.smartSearch("quantum physics")
        assertEquals("No information found on the Web or Offline Library for \"quantum physics\".", res)
        val webAliasRes = tool.webSearch("quantum physics")
        assertEquals("No information found on the Web or Offline Library for \"quantum physics\".", webAliasRes)
    }

    @Test
    fun testReadAndSearchKiwixDelegatesGracefullyWhenNull() {
        val tool = object : UnifiedSearchTool(mockContext, null, null) {
            override fun isOnline(): Boolean = false
        }

        assertEquals("Kiwix offline library is not available.", tool.readKiwixArticle(1))
        assertEquals("Kiwix offline library is not available.", tool.searchKiwixLibrary("Einstein"))
    }

    @Test
    fun testAllAnnotatedToolMethodsTakeSingleParameterForReflection() {
        val toolMethods = UnifiedSearchTool::class.java.declaredMethods.filter {
            it.isAnnotationPresent(Tool::class.java)
        }
        assertTrue("Expected at least 4 @Tool methods on UnifiedSearchTool", toolMethods.size >= 4)
        for (method in toolMethods) {
            assertEquals(
                "@Tool method '${method.name}' must take exactly 1 parameter for LiteRT-LM reflection",
                1,
                method.parameterCount
            )
        }
    }
}
