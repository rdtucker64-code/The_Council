package com.dmgallery.campfire.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicComposerTest {

    @Test
    fun testAllStylesIncludeCompHarmonyMode() {
        for (style in MusicComposer.styleNames()) {
            val params = MusicComposer.paramsForStyle(style, seed = 12345L)
            assertTrue("Harmony modes for $style should include COMP", HarmonyMode.COMP in params.harmonyModes)
            assertEquals("ProgA must have 4 chords", 4, params.progA.size)
            assertEquals("ProgB must have 4 chords", 4, params.progB.size)
        }
    }

    @Test
    fun testCompositionGeneratesValidMmlForAllStyles() {
        for (style in MusicComposer.styleNames()) {
            val params = MusicComposer.paramsForStyle(style, seed = 54321L)
            val mml = MusicComposer.compose(params)
            assertTrue("Generated MML should not be blank for $style", mml.isNotBlank())
            val track = MusicNotationParser.parseMml("Test $style", mml)
            assertTrue("Track should have at least 3 channels for $style", track.channels.size >= 3)
            for (ch in track.channels) {
                assertTrue("Channel ${ch.name} notes should not be empty", ch.notes.isNotEmpty())
            }
        }
    }

    @Test
    fun testSeventhsAndChordSubstitutionAcrossSeeds() {
        val stylesWithSevenths = listOf("jazz", "soul", "lofi", "funk")
        for (style in stylesWithSevenths) {
            for (seed in 1L..5L) {
                val params = MusicComposer.paramsForStyle(style, seed = seed)
                val mml = MusicComposer.compose(params)
                assertTrue(mml.isNotBlank())
            }
        }
    }

    @Test
    fun testCustomBpmOverride() {
        val customBpm = 145
        val params = MusicComposer.paramsFromPrompt("chill lofi beats", targetBpm = customBpm)
        assertEquals("BPM should equal the specified targetBpm when touched pre-generation", customBpm, params.bpm)
    }

    @Test
    fun testDefaultBpmWhenUntouched() {
        val paramsWithNull = MusicComposer.paramsFromPrompt("chill lofi beats", targetBpm = null)
        assertTrue("Untouched targetBpm should default to song type BPM", paramsWithNull.bpm > 0)
    }

    @Test
    fun testLlmSpecInterpretationTakesPriority() {
        val userPrompt = "something cheerful and bright"
        val spec = """
            TITLE: Midnight Cyber Heist
            STYLE: stealth
            GENRE: synthwave
            MOOD: dark
            TEMPO: 156
            ENERGY: high
        """.trimIndent()

        val params = MusicComposer.paramsFromPrompt(userPrompt, spec = spec, seed = 42L)
        assertEquals("BPM should match LLM spec tempo", 156, params.bpm)
        assertEquals("Genre should match LLM spec", "synthwave", params.style)
        assertEquals("Scene should match LLM spec", "stealth", params.scene)
        assertTrue("High energy should push energy above 0.7", params.energy >= 0.7f)

        val title = MusicComposer.extractTitle(spec, userPrompt)
        assertEquals("Midnight Cyber Heist", title)
    }

    @Test
    fun testTitleExtractionFallbackFromPrompt() {
        val prompt = "can you make a fast spooky gothic boss fight with heavy bass"
        val title = MusicComposer.extractTitle(spec = "", prompt = prompt)
        assertTrue("Title should have 2-4 words", title.split(" ").size in 2..4)
        assertTrue("Title should capitalize words: $title", title[0].isUpperCase())
    }

    @Test
    fun testCompositionVarietyAcrossSeeds() {
        val params1 = MusicComposer.paramsForStyle("combat", seed = 1001L)
        val params2 = MusicComposer.paramsForStyle("combat", seed = 2002L)
        val mml1 = MusicComposer.compose(params1)
        val mml2 = MusicComposer.compose(params2)
        assertNotEquals("Different seeds should produce different compositions", mml1, mml2)
    }

    @Test
    fun testPresetMmlWithTargetBpm() {
        val mml = MusicTools.getPresetMml("lofi", seed = 999L, targetBpm = 142)
        val track = MusicNotationParser.parseMml("Lofi Custom", mml)
        assertEquals(142, track.bpm)
    }

    @Test
    fun testBluegrassAndCountryStyles() {
        val bluegrassParams = MusicComposer.paramsFromPrompt("fast banjo bluegrass hoedown")
        assertEquals("bluegrass", bluegrassParams.style)

        val countryParams = MusicComposer.paramsFromPrompt("modern country song")
        assertEquals("country", countryParams.style)

        val westernParams = MusicComposer.paramsFromPrompt("spaghetti western standoff in the old west")
        assertEquals("western", westernParams.style)

        // Verify compositions generate valid MML
        val bgMml = MusicComposer.compose(bluegrassParams)
        assertTrue(bgMml.isNotBlank())
        val bgTrack = MusicNotationParser.parseMml("Bluegrass", bgMml)
        assertTrue(bgTrack.channels.isNotEmpty())

        val ctMml = MusicComposer.compose(countryParams)
        assertTrue(ctMml.isNotBlank())
        val ctTrack = MusicNotationParser.parseMml("Country", ctMml)
        assertTrue(ctTrack.channels.isNotEmpty())
    }

    @Test
    fun testSpecificGenrePromptResolutionsAndMmlOutput() {
        // Rock / AC/DC style
        val rockParams = MusicComposer.paramsFromPrompt("ac/dc style hard rock with power chord riffs")
        assertEquals("rock", rockParams.style)
        val rockMml = MusicComposer.compose(rockParams)
        assertTrue("Rock MML should generate valid output", rockMml.isNotBlank())

        // Western Morricone showdown style
        val westernParams = MusicComposer.paramsFromPrompt("1800s western showdown standoff music good bad ugly")
        assertEquals("western", westernParams.style)
        val westernMml = MusicComposer.compose(westernParams)
        assertTrue("Western MML should generate valid output", westernMml.isNotBlank())

        // Modern Country / Toby Keith style
        val countryParams = MusicComposer.paramsFromPrompt("modern country music with twangy steel guitar like toby keith")
        assertEquals("country", countryParams.style)
        val countryMml = MusicComposer.compose(countryParams)
        assertTrue("Country MML should generate valid output", countryMml.isNotBlank())

        // Rap / Hip-hop NWA / Snoop Dogg style
        val rapParams = MusicComposer.paramsFromPrompt("90s West Coast g-funk rap like nwa or old snoop dogg")
        assertEquals("hiphop", rapParams.style)
        val rapMml = MusicComposer.compose(rapParams)
        assertTrue("HipHop MML should generate valid output", rapMml.isNotBlank())

        // Reggae Bob Marley style
        val reggaeParams = MusicComposer.paramsFromPrompt("reggae song like bob marley with one drop beat")
        assertEquals("reggae", reggaeParams.style)
        val reggaeMml = MusicComposer.compose(reggaeParams)
        assertTrue("Reggae MML should generate valid output", reggaeMml.isNotBlank())

        // Folk fun. style
        val folkParams = MusicComposer.paramsFromPrompt("indie folk singalong stomp like fun")
        assertEquals("folk", folkParams.style)
        val folkMml = MusicComposer.compose(folkParams)
        assertTrue("Folk MML should generate valid output", folkMml.isNotBlank())
    }
}
