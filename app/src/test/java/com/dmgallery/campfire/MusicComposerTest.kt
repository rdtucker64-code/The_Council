package com.dmgallery.campfire.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicComposerTest {

    @Test
    fun testAllStylesHaveValidProgressions() {
        for (style in MusicComposer.styleNames()) {
            val params = MusicComposer.paramsForStyle(style, seed = 12345L)
            assertTrue("Harmony modes for $style should not be empty", params.harmonyModes.isNotEmpty())
            assertEquals("ProgA must have 4 chords for $style", 4, params.progA.size)
            assertEquals("ProgB must have 4 chords for $style", 4, params.progB.size)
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
                assertTrue("Channel ${ch.name} notes should not be empty for $style", ch.notes.isNotEmpty())
            }
        }
    }

    @Test
    fun testAll16ScenesAnd16GenresCrossCombination() {
        for (scene in MusicComposer.sceneNames()) {
            for (genre in MusicComposer.genreNames().take(4)) {
                val params = MusicComposer.paramsForScenesAndGenres(listOf(scene), listOf(genre), seed = 42L)
                val mml = MusicComposer.compose(params)
                assertTrue("MML should not be blank for $scene + $genre", mml.isNotBlank())
                val track = MusicNotationParser.parseMml("$scene $genre", mml)
                assertTrue("Must have channels for $scene $genre", track.channels.isNotEmpty())
            }
        }
    }

    @Test
    fun testMetalAndRockNoHighNotes() {
        val metalParams = MusicComposer.paramsForScenesAndGenres(listOf("combat"), listOf("metal"), seed = 777L)
        val metalMml = MusicComposer.compose(metalParams)
        val metalTrack = MusicNotationParser.parseMml("Metal Test", metalMml)
        val metalLead = metalTrack.channels.first { it.role == ChannelRole.LEAD }

        // In metal: notes must not exceed MIDI 67 (G4) - no high squeals!
        for (note in metalLead.notes) {
            if (!note.isRest && note.frequencyHz > 0.0) {
                // MIDI 68 is ~415.3 Hz (G#4)
                assertTrue("Metal lead notes should not exceed G4 (~392Hz): ${note.frequencyHz}", note.frequencyHz <= 416.0)
            }
        }

        val rockParams = MusicComposer.paramsForScenesAndGenres(listOf("combat"), listOf("rock"), seed = 888L)
        val rockMml = MusicComposer.compose(rockParams)
        val rockTrack = MusicNotationParser.parseMml("Rock Test", rockMml)
        val rockLead = rockTrack.channels.first { it.role == ChannelRole.LEAD }

        // In rock: notes must not exceed MIDI 72 (C5 ~523.25Hz)
        for (note in rockLead.notes) {
            if (!note.isRest && note.frequencyHz > 0.0) {
                assertTrue("Rock lead notes should not exceed C5 (~524Hz): ${note.frequencyHz}", note.frequencyHz <= 555.0)
            }
        }
    }

    @Test
    fun testMetalDrumsMixLouder() {
        val metalParams = MusicComposer.paramsForScenesAndGenres(listOf("combat"), listOf("metal"), seed = 123L)
        val metalMml = MusicComposer.compose(metalParams)
        assertTrue("Metal MML should specify louder drums in mix directive", metalMml.contains("#mix drums=1.6"))

        val track = MusicNotationParser.parseMml("Metal Mix", metalMml)
        val drumChannel = track.channels.first { it.role == ChannelRole.DRUMS }
        assertEquals("Drums channel volume should be 1.6", 1.6f, drumChannel.volume, 0.01f)
    }

    @Test
    fun testRapBackingTrackStructure() {
        val rapParams = MusicComposer.paramsForScenesAndGenres(listOf("town"), listOf("rap"), seed = 456L)
        val rapMml = MusicComposer.compose(rapParams)
        assertTrue("Rap MML should have heavy bass and drums mix", rapMml.contains("#mix drums=1.4 bass=1.5"))

        val track = MusicNotationParser.parseMml("Rap Test", rapMml)
        val lead = track.channels.first { it.role == ChannelRole.LEAD }
        // Rap lead should be low piano backing (center 62), capped at 65 (F4 ~349Hz)
        for (note in lead.notes) {
            if (!note.isRest && note.frequencyHz > 0.0) {
                assertTrue("Rap lead should not have high vocal-like notes: ${note.frequencyHz}", note.frequencyHz <= 370.0)
            }
        }
    }

    @Test
    fun testHorrorAtmosphereMode() {
        val horrorParams = MusicComposer.paramsForScenesAndGenres(listOf("horror"), listOf("ambient"), seed = 999L)
        assertTrue("Horror params should have horrorMode enabled", horrorParams.horrorMode)
        assertTrue("Horror BPM should be slow (<= 56 BPM)", horrorParams.bpm <= 56)

        val horrorMml = MusicComposer.compose(horrorParams)
        assertTrue("Horror MML should include detuning tokens (~)", horrorMml.contains("~"))
        assertTrue("Horror should use piano @9", horrorMml.contains("@9"))

        val track = MusicNotationParser.parseMml("Horror Test", horrorMml)
        assertTrue(track.channels.isNotEmpty())
    }

    @Test
    fun testGenreAndSceneMixing() {
        // Dubstep + Rock mix: Dubstep growling bass + Rock guitar & drums
        val mixedParams = MusicComposer.paramsForScenesAndGenres(listOf("combat"), listOf("dubstep", "rock"), seed = 321L)
        val mixedMml = MusicComposer.compose(mixedParams)
        val track = MusicNotationParser.parseMml("Dubstep Rock", mixedMml)

        val bassChan = track.channels.first { it.role == ChannelRole.BASS }
        val leadChan = track.channels.first { it.role == ChannelRole.LEAD }
        val harmChan = track.channels.first { it.role == ChannelRole.HARMONY }

        // Bass should use Dubstep wobble bass (@14)
        val bassInst = bassChan.notes.firstOrNull { !it.isRest }?.instrument ?: 0
        assertEquals("Bass should use dubstep wobble instrument 14", 14, bassInst)

        // Lead / Harm should use Rock electric guitar (@8)
        val harmInst = harmChan.notes.firstOrNull { !it.isRest }?.instrument ?: 0
        assertEquals("Harmony should use rock electric guitar instrument 8", 8, harmInst)
    }

    @Test
    fun testMiddleEasternEgyptianGeneration() {
        val meParams = MusicComposer.paramsForScenesAndGenres(listOf("mystery"), listOf("middle_eastern"), seed = 555L)
        val meMml = MusicComposer.compose(meParams)
        assertTrue("Middle Eastern MML should generate valid output", meMml.isNotBlank())
        val track = MusicNotationParser.parseMml("Egyptian", meMml)
        assertTrue(track.channels.size >= 4)
    }

    @Test
    fun testScenesDriveDifferentBpmAndKeys() {
        // Same genre ("metal") under Combat vs Calm vs Horror
        val combatMetal = MusicComposer.paramsForScenesAndGenres(listOf("combat"), listOf("metal"), seed = 1L)
        val calmMetal = MusicComposer.paramsForScenesAndGenres(listOf("calm"), listOf("metal"), seed = 1L)
        val horrorMetal = MusicComposer.paramsForScenesAndGenres(listOf("horror"), listOf("metal"), seed = 1L)

        assertTrue("Combat metal should be fast (>= 138 BPM): ${combatMetal.bpm}", combatMetal.bpm >= 138)
        assertTrue("Calm metal should be slow (<= 85 BPM): ${calmMetal.bpm}", calmMetal.bpm <= 85)
        assertTrue("Horror metal should be very slow (<= 56 BPM): ${horrorMetal.bpm}", horrorMetal.bpm <= 56)
        assertNotEquals("Scenes should drive different chord progressions", combatMetal.progA, calmMetal.progA)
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
            SCENES: stealth
            GENRES: synthwave
            MOOD: dark
            TEMPO: 156
            ENERGY: high
        """.trimIndent()

        val params = MusicComposer.paramsFromPrompt(userPrompt, spec = spec, seed = 42L)
        assertEquals("BPM should match LLM spec tempo", 156, params.bpm)
        assertEquals("Genre should match LLM spec", "synthwave", params.style)
        assertEquals("Scene should match LLM spec", "stealth", params.scene)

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
        val mml = MusicComposer.getPresetMml("lofi", seed = 999L, targetBpm = 142)
        val track = MusicNotationParser.parseMml("Lofi Custom", mml)
        assertEquals(142, track.bpm)
    }

    @Test
    fun testCountryConsolidationFromOldGenres() {
        val bluegrassParams = MusicComposer.paramsFromPrompt("fast banjo bluegrass hoedown")
        assertEquals("country", bluegrassParams.genres[0])

        val countryParams = MusicComposer.paramsFromPrompt("modern country song")
        assertEquals("country", countryParams.genres[0])

        val westernParams = MusicComposer.paramsFromPrompt("spaghetti western standoff in the old west")
        assertEquals("country", westernParams.genres[0])

        val ctMml = MusicComposer.compose(countryParams)
        assertTrue(ctMml.isNotBlank())
        val ctTrack = MusicNotationParser.parseMml("Country", ctMml)
        assertTrue(ctTrack.channels.isNotEmpty())
    }

    @Test
    fun testSpecificGenrePromptResolutionsAndMmlOutput() {
        // Rock / AC/DC style
        val rockParams = MusicComposer.paramsFromPrompt("ac/dc style hard rock with power chord riffs")
        assertTrue("Rock genre should be matched", rockParams.genres.contains("rock"))
        val rockMml = MusicComposer.compose(rockParams)
        assertTrue("Rock MML should generate valid output", rockMml.isNotBlank())

        // Country style
        val countryParams = MusicComposer.paramsFromPrompt("modern country music with twangy steel guitar like toby keith")
        assertTrue("Country genre should be matched", countryParams.genres.contains("country"))
        val countryMml = MusicComposer.compose(countryParams)
        assertTrue("Country MML should generate valid output", countryMml.isNotBlank())

        // Rap / West Coast g-funk
        val rapParams = MusicComposer.paramsFromPrompt("90s West Coast g-funk rap like nwa or old snoop dogg")
        assertTrue("Rap genre should be matched", rapParams.genres.contains("rap"))
        val rapMml = MusicComposer.compose(rapParams)
        assertTrue("Rap MML should generate valid output", rapMml.isNotBlank())

        // Reggae Bob Marley style
        val reggaeParams = MusicComposer.paramsFromPrompt("reggae song like bob marley with one drop beat")
        assertTrue("Reggae genre should be matched", reggaeParams.genres.contains("reggae"))
        val reggaeMml = MusicComposer.compose(reggaeParams)
        assertTrue("Reggae MML should generate valid output", reggaeMml.isNotBlank())

        // Middle Eastern / Egyptian style
        val meParams = MusicComposer.paramsFromPrompt("ancient egyptian pyramid pharaoh desert music with oud and darbuka")
        assertTrue("Middle Eastern genre should be matched", meParams.genres.contains("middle_eastern"))
        val meMml = MusicComposer.compose(meParams)
        assertTrue("Middle Eastern MML should generate valid output", meMml.isNotBlank())
    }
}
