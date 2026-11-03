package com.dmgallery.campfire.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSynthTest {

    @Test
    fun testNoteToMidiAndFrequency() {
        val midiA4 = MusicNotationParser.noteToMidi('a', "", 4)
        assertEquals(69, midiA4)

        val freqA4 = MusicNotationParser.midiToFrequency(midiA4)
        assertEquals(440.0, freqA4, 0.01)

        val midiC4 = MusicNotationParser.noteToMidi('c', "", 4)
        assertEquals(60, midiC4)

        val freqC4 = MusicNotationParser.midiToFrequency(midiC4)
        assertEquals(261.63, freqC4, 0.05)

        val midiC5 = MusicNotationParser.noteToMidi('c', "", 5)
        assertEquals(72, midiC5)

        val freqC5 = MusicNotationParser.midiToFrequency(midiC5)
        assertEquals(523.25, freqC5, 0.05)
    }

    @Test
    fun testMmlParser() {
        val mml = "A: t140 o4 l8 c d e f g a b > c"
        val track = MusicNotationParser.parseMml("Test Track", mml)

        assertEquals(140, track.bpm)
        assertEquals(1, track.channels.size)

        val channel = track.channels[0]
        assertTrue(channel.notes.size >= 8)

        // Verify C4 frequency
        assertEquals(261.63, channel.notes[0].frequencyHz, 0.1)

        // Verify C5 frequency (after > octave up)
        assertEquals(523.25, channel.notes[7].frequencyHz, 0.1)

        // Duration of l8 note at t140: (60000 / 140) * (4/8) = 214 ms
        val expectedNoteMs = (60000.0 / 140.0 * 0.5).toLong()
        assertEquals(expectedNoteMs, channel.notes[0].durationMs)

        // Auto-extended to ~40 seconds
        assertTrue(track.totalDurationMs >= 38000L)
    }

    @Test
    fun testSynthesizePcmBuffer() {
        val synth = ChiptuneSynth()
        val notes = listOf(
            SynthNote(frequencyHz = 440.0, durationMs = 1000, volume = 0.8f, waveform = Waveform.SQUARE)
        )

        val buffer = synth.synthesizeChannelPcm(notes)

        // 1 second at 44100 Hz = 44100 samples
        assertEquals(44100, buffer.size)

        // Verify buffer has non-zero 16-bit PCM values
        val hasAudioData = buffer.any { it != 0.toShort() }
        assertTrue(hasAudioData)
    }

    @Test
    fun testExtended30SecondPresetDuration() {
        val combatMml = MusicTools.getPresetMml("combat")
        val track = MusicNotationParser.parseMml("Combat 30s Loop", combatMml, isLooping = true)

        // Verify total duration is >= 30,000 ms (30 seconds)
        assertTrue("Track duration (${track.totalDurationMs}ms) should be >= 30,000ms", track.totalDurationMs >= 30000L)
    }

    @Test
    fun testLoopingToggle() {
        val mml = "A: t120 o4 l4 c e g > c"
        val loopingTrack = MusicNotationParser.parseMml("Looping", mml, isLooping = true)
        assertTrue(loopingTrack.isLooping)

        val nonLoopingTrack = MusicNotationParser.parseMml("Non-Looping", mml, isLooping = false)
        org.junit.Assert.assertFalse(nonLoopingTrack.isLooping)
    }

    @Test
    fun testRepeatBrackets() {
        val mml = "A: t120 o4 l4 [ c d ]3"
        val track = MusicNotationParser.parseMml("Repeats", mml)
        val channel = track.channels[0]
        // Verify first 6 notes correspond to [c, d] * 3
        assertEquals(MusicNotationParser.midiToFrequency(60), channel.notes[0].frequencyHz, 0.1)
        assertEquals(MusicNotationParser.midiToFrequency(62), channel.notes[1].frequencyHz, 0.1)
        assertEquals(MusicNotationParser.midiToFrequency(60), channel.notes[2].frequencyHz, 0.1)
        assertEquals(MusicNotationParser.midiToFrequency(62), channel.notes[3].frequencyHz, 0.1)
    }

    @Test
    fun testMmlSanitizationAndBarlines() {
        val messyMml = """
            ```mml
            T140 v12
            A: o4 l8 c | d | e | f A: o4 l8 g | a | b | > c
            B: o3 l4 c | e | g | c
            ```
        """.trimIndent()

        val track = MusicNotationParser.parseMml("Sanitized Track", messyMml)
        assertEquals(140, track.bpm)
        assertTrue(track.channels.size >= 2)
        // Verify barlines did not cause parse errors and notes were extracted
        assertTrue(track.channels[0].notes.isNotEmpty())
    }

    @Test
    fun testChannelAutoSyncAndExtension() {
        // Short 5-second channel MML
        val shortMml = "A: t120 o4 l4 c e g b > c e g b ; B: t120 o3 l2 c g c g"
        val track = MusicNotationParser.parseMml("AutoSync", shortMml)

        // Verify total duration auto-extended to ~40 seconds
        assertTrue("Track duration (${track.totalDurationMs}ms) should be >= 38,000ms", track.totalDurationMs >= 38000L)

        // Verify all channels have equal total duration
        val dur1 = track.channels[0].notes.sumOf { it.durationMs }
        val dur2 = track.channels[1].notes.sumOf { it.durationMs }
        assertEquals(dur1, dur2)
    }
}
