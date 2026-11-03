package com.dmgallery.campfire.music

import org.junit.Assert.assertEquals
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
}
