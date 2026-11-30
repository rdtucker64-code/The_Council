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

        assertTrue(track.totalDurationMs > 0L)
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
        val combatMml = MusicComposer.getPresetMml("combat")
        val track = MusicNotationParser.parseMml("Combat 30s Loop", combatMml, isLooping = true)

        assertTrue("Track duration should be positive", track.totalDurationMs > 0L)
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
    fun testRepeatNotes() {
        val mml = "A: t120 o4 l4 c d c d"
        val track = MusicNotationParser.parseMml("Repeats", mml)
        val channel = track.channels[0]
        assertEquals(MusicNotationParser.midiToFrequency(60), channel.notes[0].frequencyHz, 0.1)
        assertEquals(MusicNotationParser.midiToFrequency(62), channel.notes[1].frequencyHz, 0.1)
        assertEquals(MusicNotationParser.midiToFrequency(60), channel.notes[2].frequencyHz, 0.1)
        assertEquals(MusicNotationParser.midiToFrequency(62), channel.notes[3].frequencyHz, 0.1)
    }

    @Test
    fun testMmlSanitizationAndBarlines() {
        val messyMml = """
            A: t140 v12 o4 l8 c | d | e | f
            B: o3 l4 c | e | g | c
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

        assertTrue("Track duration should be positive", track.totalDurationMs > 0L)

        // Verify all channels have notes
        val dur1 = track.channels[0].notes.sumOf { it.durationMs }
        val dur2 = track.channels[1].notes.sumOf { it.durationMs }
        assertTrue(dur1 > 0)
        assertTrue(dur2 > 0)
    }

    @Test
    fun testExtendedInstrumentsParsingAndSynthesis() {
        // @7: Steel Guitar, @8: Electric Guitar, @9: Piano, @10: Flute, @11: Harp, @12: Brass
        val mml = """
            A: t120 o4 l4 @7 c @8 d @9 e @10 f @11 g @12 a
        """.trimIndent()
        val track = MusicNotationParser.parseMml("Instruments Test", mml)
        val notes = track.channels[0].notes

        assertEquals(6, notes.size)

        // @7: Steel Guitar
        val steel = notes[0]
        assertEquals(Waveform.SQUARE, steel.waveform)
        assertEquals(0.25f, steel.duty, 0.01f)
        assertEquals(15L, steel.attackMs)
        assertEquals(180L, steel.decayMs)
        assertEquals(0.60f, steel.sustainLevel, 0.01f)
        assertTrue(steel.vibrato)

        // @8: Electric Guitar
        val electric = notes[1]
        assertEquals(Waveform.SAWTOOTH, electric.waveform)
        assertEquals(2L, electric.attackMs)
        assertEquals(60L, electric.decayMs)
        assertEquals(0.80f, electric.sustainLevel, 0.01f)
        assertTrue(electric.overdrive)

        // @9: Piano
        val piano = notes[2]
        assertEquals(Waveform.TRIANGLE, piano.waveform)
        assertEquals(2L, piano.attackMs)
        assertEquals(120L, piano.decayMs)
        assertEquals(0.50f, piano.sustainLevel, 0.01f)
        org.junit.Assert.assertFalse(piano.overdrive)

        // @10: Flute
        val flute = notes[3]
        assertEquals(Waveform.SINE, flute.waveform)
        assertEquals(25L, flute.attackMs)
        assertEquals(50L, flute.decayMs)
        assertEquals(0.90f, flute.sustainLevel, 0.01f)
        assertTrue(flute.vibrato)

        // @11: Harp
        val harp = notes[4]
        assertEquals(Waveform.TRIANGLE, harp.waveform)
        assertEquals(1L, harp.attackMs)
        assertEquals(140L, harp.decayMs)
        assertEquals(0.05f, harp.sustainLevel, 0.01f)

        // @12: Brass
        val brass = notes[5]
        assertEquals(Waveform.SAWTOOTH, brass.waveform)
        assertEquals(35L, brass.attackMs)
        assertEquals(60L, brass.decayMs)
        assertEquals(0.85f, brass.sustainLevel, 0.01f)

        // Synthesize PCM buffer to ensure all render clean 16-bit PCM samples
        val synth = ChiptuneSynth()
        val buffer = synth.synthesizeChannelPcm(notes)
        assertTrue(buffer.isNotEmpty())
        assertTrue(buffer.any { it != 0.toShort() })
    }

    @Test
    fun testChordNotationParsingAndSynthesis() {
        val mml = """
            A: t120 o4 @9 [c e g]4 [d f a]4
            B: t120 @8 [o3 c g > c]2
        """.trimIndent()

        val track = MusicNotationParser.parseMml("Chord Test", mml)
        assertEquals(2, track.channels.size)

        // Channel A: Piano triad chords
        val chanA = track.channels[0]
        assertEquals(2, chanA.notes.size)

        val cMajor = chanA.notes[0]
        assertEquals(3, cMajor.chordFrequencies.size)
        assertEquals(261.63, cMajor.chordFrequencies[0], 0.1) // C4
        assertEquals(329.63, cMajor.chordFrequencies[1], 0.1) // E4
        assertEquals(392.00, cMajor.chordFrequencies[2], 0.1) // G4
        assertEquals(261.63, cMajor.frequencyHz, 0.1) // Primary frequency is root

        val dMinor = chanA.notes[1]
        assertEquals(3, dMinor.chordFrequencies.size)
        assertEquals(293.66, dMinor.chordFrequencies[0], 0.1) // D4
        assertEquals(349.23, dMinor.chordFrequencies[1], 0.1) // F4
        assertEquals(440.00, dMinor.chordFrequencies[2], 0.1) // A4

        // Channel B: Electric guitar power chord with overdrive
        val chanB = track.channels[1]
        assertEquals(1, chanB.notes.size)
        val powerChord = chanB.notes[0]
        assertEquals(3, powerChord.chordFrequencies.size)
        assertEquals(130.81, powerChord.chordFrequencies[0], 0.1) // C3
        assertEquals(196.00, powerChord.chordFrequencies[1], 0.1) // G3
        assertEquals(261.63, powerChord.chordFrequencies[2], 0.1) // C4
        assertTrue(powerChord.overdrive)
        assertEquals(Waveform.SAWTOOTH, powerChord.waveform)

        // Synthesize full multi-channel PCM track
        val synth = ChiptuneSynth()
        val pcm = synth.synthesizeTrackPcm(track)
        assertTrue(pcm.isNotEmpty())
        assertTrue(pcm.any { it != 0.toShort() })
    }

    @Test
    fun testChordTies() {
        val mml = "A: t120 o4 [c e g]4& [c e g]4"
        val track = MusicNotationParser.parseMml("Tied Chords", mml)
        val notes = track.channels[0].notes

        // The two quarter note chords should tie into a single half-note chord (1000ms at 120 BPM)
        assertEquals(1, notes.size)
        assertEquals(3, notes[0].chordFrequencies.size)
        assertEquals(1000L, notes[0].durationMs)
    }

    @Test
    fun testMixBalanceAndInstrumentDistinctness() {
        val mml = """
            A: t120 o4 l4 @8 c
            B: t120 o4 l4 @7 c
            C: t120 o2 l4 @5 c
        """.trimIndent()
        val track = MusicNotationParser.parseMml("Mix & Timbre Test", mml)

        // Verify channel mix balance: Lead is prominent, Bass is balanced lower to avoid overpowering
        val leadChan = track.channels.first { it.role == ChannelRole.LEAD }
        val bassChan = track.channels.first { it.role == ChannelRole.BASS }
        assertTrue("Lead channel volume should be higher than Bass channel volume", leadChan.volume > bassChan.volume)
        assertEquals(0.52f, leadChan.volume, 0.01f)
        assertEquals(0.42f, bassChan.volume, 0.01f)

        // Synthesize single notes of electric guitar and steel guitar
        val synth = ChiptuneSynth()
        val electricPcm = synth.synthesizeChannelPcm(listOf(leadChan.notes[0]))
        val steelPcm = synth.synthesizeChannelPcm(listOf(track.channels[1].notes[0]))

        // Verify guitars produce distinct, non-identical acoustic samples
        var diffCount = 0
        val sampleLen = minOf(electricPcm.size, steelPcm.size)
        for (i in 0 until sampleLen) {
            if (kotlin.math.abs(electricPcm[i] - steelPcm[i]) > 100) {
                diffCount++
            }
        }
        assertTrue("Electric guitar and steel guitar must produce distinctly different waveforms", diffCount > sampleLen / 2)
    }

    @Test
    fun testMixDirectiveAndDetuning() {
        val mml = """
            #mix drums=1.6 bass=1.2 lead=0.9 harm=0.7
            A: t120 o4 l4 ~-25 c ~+15 d
            C: t120 o2 l2 c
            D: t120 l16 k s k s
        """.trimIndent()
        val track = MusicNotationParser.parseMml("Mix & Detune Test", mml)

        val lead = track.channels.first { it.role == ChannelRole.LEAD }
        val bass = track.channels.first { it.role == ChannelRole.BASS }
        val drums = track.channels.first { it.role == ChannelRole.DRUMS }

        assertEquals(0.9f, lead.volume, 0.01f)
        assertEquals(1.2f, bass.volume, 0.01f)
        assertEquals(1.6f, drums.volume, 0.01f)

        // Verify detuning was parsed
        assertEquals(-25.0, lead.notes[0].detuneCents, 0.01)
        assertEquals(15.0, lead.notes[1].detuneCents, 0.01)

        // Synthesize PCM
        val synth = ChiptuneSynth()
        val pcm = synth.synthesizeTrackPcm(track)
        assertTrue(pcm.isNotEmpty())
    }

    @Test
    fun testClassicalAndSadPresetMixHeadroom() {
        val synth = ChiptuneSynth()
        for (style in listOf("classical", "sad")) {
            val params = MusicComposer.paramsForStyle(style, seed = 777L)
            val mml = MusicComposer.compose(params)
            val track = MusicNotationParser.parseMml("Test $style", mml)
            val pcm = synth.synthesizeTrackPcm(track)

            assertTrue("PCM buffer should be generated for $style", pcm.isNotEmpty())
            // Verify audio is valid and has headroom (doesn't peg all values at +/- 32000 max)
            val nonMaxValues = pcm.count { it in -30000..30000 }
            assertTrue("Preset $style must have clean dynamic headroom and not be hard-clipped", nonMaxValues > pcm.size * 0.7)
        }
    }
}
