package com.dmgallery.campfire.music

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * MML dialect:
 *   Channels separated by ';' or newline. Prefix picks the role:
 *     A: lead   B: harmony   C: bass   D: drums
 *   tNNN tempo   oN octave   < >  octave down/up   lN default length   vN volume (0-15)
 *   qN gate (1-8, 8 = full length, lower = staccato)
 *   @N instrument:
 *     0=pulse 12.5%, 1=pulse 25%, 2=pulse 50%, 3=pulse 75%, 4=saw, 5=triangle, 6=sine
 *     7=steel guitar, 8=electric guitar, 9=piano, 10=flute, 11=harp, 12=brass
 *   [c e g]4 chords: multiple pitches sounded simultaneously (power chords, piano stabs, pads)
 *   c d e f g a b  (+ '#' sharp, '-' flat), r = rest, trailing '.' = dotted
 *   '&' after a note ties it into the next note of the same pitch:  c4& c8
 *   Drum channel letters (stack them for simultaneous hits, e.g. "kh"):
 *     k kick  s snare  h hat  c crash  m high tom  n low tom  r rest
 */
object MusicNotationParser {

    fun midiToFrequency(midiNote: Int): Double {
        return 440.0 * 2.0.pow((midiNote - 69) / 12.0)
    }

    /** C4 = 60, A4 = 69. */
    fun noteToMidi(noteChar: Char, accidental: String, octave: Int): Int {
        val baseSemitone = when (noteChar.lowercaseChar()) {
            'c' -> 0
            'd' -> 2
            'e' -> 4
            'f' -> 5
            'g' -> 7
            'a' -> 9
            'b' -> 11
            else -> 0
        }
        val accidentalOffset = when (accidental) {
            "#", "+" -> 1
            "-", "b" -> -1
            else -> 0
        }
        return (octave + 1) * 12 + baseSemitone + accidentalOffset
    }

    private const val DRUM_CHARS = "kshcmn"

    private fun drumFor(c: Char): DrumType? = when (c) {
        'k' -> DrumType.KICK
        's' -> DrumType.SNARE
        'h' -> DrumType.HAT
        'c' -> DrumType.CRASH
        'm' -> DrumType.TOM_HI
        'n' -> DrumType.TOM_LO
        else -> null
    }

    private fun roleFromPrefix(prefix: String): ChannelRole? = when (prefix) {
        "A", "LEAD", "MELODY", "SQUARE" -> ChannelRole.LEAD
        "B", "HARM", "HARMONY", "PAD", "ARP", "SAWTOOTH" -> ChannelRole.HARMONY
        "C", "BASS", "TRIANGLE" -> ChannelRole.BASS
        "D", "DRUM", "DRUMS", "PERC", "NOISE" -> ChannelRole.DRUMS
        else -> null
    }

    private class Env(val attack: Long, val decay: Long, val sustain: Float, val release: Long)

    private fun envFor(role: ChannelRole) = when (role) {
        ChannelRole.LEAD -> Env(4, 110, 0.75f, 45)
        ChannelRole.HARMONY -> Env(3, 80, 0.35f, 30)
        ChannelRole.BASS -> Env(3, 60, 0.85f, 25)
        ChannelRole.DRUMS -> Env(1, 0, 1f, 5)
    }

    fun parseMml(title: String, mmlCode: String, isLooping: Boolean = true): MusicTrack {
        val lines = mmlCode.split(";", "\n")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("//") && !it.startsWith("#") }

        var trackSwing = 0f
        var trackStyle = ""
        var mixLead = 0.52f
        var mixHarm = 0.48f
        var mixBass = 0.42f
        var mixDrums = 0.48f

        val headerComments = mmlCode.split("\n", ";")
            .map { it.trim() }
        for (hc in headerComments) {
            if (hc.startsWith("//")) {
                val text = hc.removePrefix("//").trim()
                if (text.isNotBlank() && trackStyle.isEmpty()) {
                    trackStyle = text.split(" ").first().lowercase(Locale.ROOT)
                }
            } else if (hc.startsWith("#mix", ignoreCase = true)) {
                val parts = hc.substring(4).trim().split(Regex("\\s+"))
                for (part in parts) {
                    val kv = part.split("=")
                    if (kv.size == 2) {
                        val v = kv[1].toFloatOrNull()
                        if (v != null) {
                            when (kv[0].lowercase(Locale.ROOT)) {
                                "lead" -> mixLead = v
                                "harm", "harmony" -> mixHarm = v
                                "bass" -> mixBass = v
                                "drums", "drum" -> mixDrums = v
                            }
                        }
                    }
                }
            }
        }

        var globalBpm = 120
        val channels = mutableListOf<MusicChannel>()
        val allRoles = ChannelRole.values()

        lines.forEachIndexed { channelIdx, rawLine ->
            var line = rawLine
            var role = allRoles.getOrElse(channelIdx) { ChannelRole.DRUMS }

            if (line.contains(":")) {
                val prefix = line.substringBefore(":").trim().uppercase(Locale.ROOT)
                line = line.substringAfter(":").trim()
                roleFromPrefix(prefix)?.let { role = it }
            }

            var waveform = when (role) {
                ChannelRole.LEAD, ChannelRole.HARMONY -> Waveform.SQUARE
                ChannelRole.BASS -> Waveform.TRIANGLE
                ChannelRole.DRUMS -> Waveform.NOISE
            }
            var duty = when (role) {
                ChannelRole.LEAD -> 0.25f
                ChannelRole.HARMONY -> 0.125f
                else -> 0.5f
            }
            var gate = when (role) {
                ChannelRole.LEAD -> 0.9f
                ChannelRole.HARMONY -> 0.8f
                ChannelRole.BASS -> 0.85f
                ChannelRole.DRUMS -> 1f
            }
            var env = envFor(role)
            var overdrive = false
            var instVibrato = false
            var filterCutoff = 18000.0
            var lfoRate = 0.0
            var slideSemi = 0.0
            var instNum = when (role) {
                ChannelRole.LEAD -> 1
                ChannelRole.HARMONY -> 0
                ChannelRole.BASS -> 5
                ChannelRole.DRUMS -> 0
            }

            var octave = 4
            var defaultLength = 4
            var tempo = globalBpm
            var volume = 0.8f
            var detuneCents = 0.0
            var cursorMs = 0.0          // exact running time, so all channels stay aligned
            var cursorBeats = 0.0       // running position in 16th-note beats
            var pendingTie = false
            val notes = mutableListOf<SynthNote>()
            var pos = 0

            fun nextDuration(noteLength: Int, dotted: Boolean): Long {
                var raw = (60000.0 / tempo) * (4.0 / noteLength)
                if (dotted) raw *= 1.5

                val steps = (4.0 / noteLength) * (if (dotted) 1.5 else 1.0)
                if (trackSwing > 0f && noteLength == 16 && !dotted) {
                    val stepIdx = cursorBeats.roundToInt()
                    val factor = if (stepIdx % 2 == 0) (1.0 + trackSwing * 0.6) else (1.0 - trackSwing * 0.6)
                    raw *= factor
                }

                val start = cursorMs.roundToLong()
                cursorMs += raw
                cursorBeats += steps
                return (cursorMs.roundToLong() - start).coerceAtLeast(1L)
            }

            while (pos < line.length) {
                val ch = line[pos]
                val lc = ch.lowercaseChar()

                when {
                    ch.isWhitespace() -> pos++
                    ch == '>' -> { octave = (octave + 1).coerceAtMost(8); pos++ }
                    ch == '<' -> { octave = (octave - 1).coerceAtLeast(1); pos++ }
                    lc == 't' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        if (num != null && num in 30..300) {
                            tempo = num
                            if (channelIdx == 0) globalBpm = num
                        }
                        pos = np
                    }
                    lc == 's' && pos + 1 < line.length && line[pos + 1].lowercaseChar() == 'w' -> {
                        pos += 2
                        val (num, np) = readNumber(line, pos)
                        if (num != null && num in 0..75) {
                            trackSwing = num / 100f
                        }
                        pos = np
                    }
                    lc == 'o' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        if (num != null && num in 1..8) octave = num
                        pos = np
                    }
                    lc == 'l' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        if (num != null && num in 1..64) defaultLength = num
                        pos = np
                    }
                    lc == 'v' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        if (num != null) volume = (num / 15.0f).coerceIn(0.1f, 1.0f)
                        pos = np
                    }
                    lc == 'q' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        if (num != null && num in 1..8) gate = num / 8f
                        pos = np
                    }
                    ch == '~' -> {
                        pos++
                        val neg = if (pos < line.length && line[pos] == '-') { pos++; -1.0 } else if (pos < line.length && line[pos] == '+') { pos++; 1.0 } else 1.0
                        val (num, np) = readNumber(line, pos)
                        if (num != null) detuneCents = neg * num.toDouble()
                        pos = np
                    }
                    ch == '@' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        if (num != null) instNum = num
                        filterCutoff = 18000.0
                        lfoRate = 0.0
                        slideSemi = 0.0
                        when (num) {
                            0 -> { waveform = Waveform.SQUARE; duty = 0.125f; env = envFor(role); overdrive = false; instVibrato = false }
                            1 -> { waveform = Waveform.SQUARE; duty = 0.25f; env = envFor(role); overdrive = false; instVibrato = false }
                            2 -> { waveform = Waveform.SQUARE; duty = 0.5f; env = envFor(role); overdrive = false; instVibrato = false }
                            3 -> { waveform = Waveform.SQUARE; duty = 0.75f; env = envFor(role); overdrive = false; instVibrato = false }
                            4 -> { waveform = Waveform.SAWTOOTH; env = envFor(role); overdrive = false; instVibrato = false }
                            5 -> { waveform = Waveform.TRIANGLE; env = envFor(role); overdrive = false; instVibrato = false }
                            6 -> { waveform = Waveform.SINE; env = envFor(role); overdrive = false; instVibrato = false }
                            7 -> { // Steel Guitar
                                waveform = Waveform.SQUARE
                                duty = 0.25f
                                env = Env(attack = 15, decay = 180, sustain = 0.60f, release = 50)
                                overdrive = false
                                instVibrato = true
                                slideSemi = -2.0
                                filterCutoff = 4800.0
                            }
                            8 -> { // Electric Guitar
                                waveform = Waveform.SAWTOOTH
                                env = Env(attack = 2, decay = 60, sustain = 0.80f, release = 40)
                                overdrive = true
                                instVibrato = false
                                filterCutoff = 2900.0
                            }
                            9 -> { // Piano
                                waveform = Waveform.TRIANGLE
                                env = Env(attack = 2, decay = 120, sustain = 0.50f, release = 35)
                                overdrive = false
                                instVibrato = false
                                filterCutoff = 2200.0
                            }
                            10 -> { // Flute
                                waveform = Waveform.SINE
                                env = Env(attack = 25, decay = 50, sustain = 0.90f, release = 40)
                                overdrive = false
                                instVibrato = true
                                filterCutoff = 1600.0
                            }
                            11 -> { // Harp / Acoustic Guitar
                                waveform = Waveform.TRIANGLE
                                env = Env(attack = 1, decay = 140, sustain = 0.05f, release = 60)
                                overdrive = false
                                instVibrato = false
                                filterCutoff = 3000.0
                            }
                            12 -> { // Brass
                                waveform = Waveform.SAWTOOTH
                                env = Env(attack = 35, decay = 60, sustain = 0.85f, release = 30)
                                overdrive = false
                                instVibrato = false
                                filterCutoff = 3800.0
                            }
                            13 -> { // Fender Rhodes EP
                                waveform = Waveform.SINE
                                env = Env(attack = 2, decay = 160, sustain = 0.45f, release = 50)
                                overdrive = false
                                instVibrato = false
                                lfoRate = 4.5
                                filterCutoff = 2800.0
                            }
                            14 -> { // Dubstep Wobble
                                waveform = Waveform.SAWTOOTH
                                env = Env(attack = 3, decay = 40, sustain = 0.90f, release = 30)
                                overdrive = false
                                instVibrato = false
                                lfoRate = 3.5
                                filterCutoff = 3200.0
                            }
                            15 -> { // Hammond Organ
                                waveform = Waveform.SINE
                                env = Env(attack = 8, decay = 20, sustain = 0.95f, release = 25)
                                overdrive = false
                                instVibrato = false
                                lfoRate = 6.0
                                filterCutoff = 4500.0
                            }
                        }
                        pos = np
                    }
                    ch == '&' -> { pendingTie = true; pos++ }

                    ch == '[' -> {
                        pos++
                        val chordFreqs = mutableListOf<Double>()
                        var chordNoteLength: Int? = null
                        var chordDotted = false
                        var insideOctave = octave

                        while (pos < line.length && line[pos] != ']') {
                            val c = line[pos]
                            val clc = c.lowercaseChar()
                            when {
                                c.isWhitespace() -> pos++
                                c == '>' -> { insideOctave = (insideOctave + 1).coerceAtMost(8); pos++ }
                                c == '<' -> { insideOctave = (insideOctave - 1).coerceAtLeast(1); pos++ }
                                clc == 'o' -> {
                                    pos++
                                    val (num, np) = readNumber(line, pos)
                                    if (num != null && num in 1..8) insideOctave = num
                                    pos = np
                                }
                                clc in 'a'..'g' -> {
                                    pos++
                                    var accidental = ""
                                    if (pos < line.length && (line[pos] == '#' || line[pos] == '+' || line[pos] == '-' || line[pos] == 'b')) {
                                        accidental = line[pos].toString()
                                        pos++
                                    }
                                    val (lNum, np) = readNumber(line, pos)
                                    if (lNum != null) {
                                        chordNoteLength = lNum
                                        pos = np
                                    }
                                    if (pos < line.length && line[pos] == '.') {
                                        chordDotted = true
                                        pos++
                                    }
                                    val freq = midiToFrequency(noteToMidi(clc, accidental, insideOctave))
                                    chordFreqs.add(freq)
                                }
                                else -> pos++
                            }
                        }
                        octave = insideOctave
                        if (pos < line.length && line[pos] == ']') pos++

                        val (postLenNum, np) = readNumber(line, pos)
                        pos = np
                        val finalLength = (postLenNum ?: chordNoteLength ?: defaultLength).coerceIn(1, 64)
                        var dotted = chordDotted
                        if (pos < line.length && line[pos] == '.') { dotted = true; pos++ }

                        var tp = pos
                        while (tp < line.length && line[tp].isWhitespace()) tp++
                        var tieAfter = false
                        if (tp < line.length && line[tp] == '&') { tieAfter = true; pos = tp + 1 }

                        val durationMs = nextDuration(finalLength, dotted)

                        if (chordFreqs.isNotEmpty()) {
                            val primaryFreq = chordFreqs.first()
                            val last = notes.lastOrNull()
                            val noteVib = instVibrato || (role == ChannelRole.LEAD && instNum in listOf(0, 1, 2, 3, 10, 12) && durationMs >= 320)
                            if (pendingTie && last != null && !last.isRest && last.chordFrequencies == chordFreqs) {
                                val total = last.durationMs + durationMs
                                notes[notes.lastIndex] = last.copy(
                                    durationMs = total,
                                    vibrato = instVibrato || (role == ChannelRole.LEAD && instNum in listOf(0, 1, 2, 3, 10, 12) && total >= 320)
                                )
                            } else {
                                notes.add(
                                    SynthNote(
                                        frequencyHz = primaryFreq,
                                        durationMs = durationMs,
                                        volume = volume,
                                        waveform = waveform,
                                        attackMs = env.attack,
                                        releaseMs = env.release,
                                        decayMs = env.decay,
                                        sustainLevel = env.sustain,
                                        duty = duty,
                                        gate = gate,
                                        vibrato = noteVib,
                                        overdrive = overdrive,
                                        chordFrequencies = chordFreqs,
                                        instrument = instNum,
                                        filterCutoffHz = filterCutoff,
                                        lfoRateHz = lfoRate,
                                        slideSemitones = slideSemi,
                                        detuneCents = detuneCents
                                    )
                                )
                            }
                        }
                        pendingTie = tieAfter
                    }

                    // Drum hits (possibly several letters stacked into one simultaneous hit)
                    role == ChannelRole.DRUMS && lc in DRUM_CHARS -> {
                        val hits = mutableListOf<DrumType>()
                        while (pos < line.length && line[pos].lowercaseChar() in DRUM_CHARS) {
                            drumFor(line[pos].lowercaseChar())?.let { hits.add(it) }
                            pos++
                        }
                        val (lengthNum, np) = readNumber(line, pos)
                        pos = np
                        val noteLength = (lengthNum ?: defaultLength).coerceIn(1, 64)
                        var dotted = false
                        if (pos < line.length && line[pos] == '.') { dotted = true; pos++ }
                        notes.add(
                            SynthNote(
                                frequencyHz = 0.0,
                                durationMs = nextDuration(noteLength, dotted),
                                volume = volume,
                                waveform = Waveform.NOISE,
                                drums = hits.distinct()
                            )
                        )
                        pendingTie = false
                    }

                    lc in 'a'..'g' || lc == 'r' || lc == 'p' -> {
                        pos++
                        if (role == ChannelRole.DRUMS && lc != 'r' && lc != 'p') {
                            // pitched letters are meaningless in a drum lane
                        } else {
                            val isRest = lc == 'r' || lc == 'p'
                            var accidental = ""
                            if (!isRest && pos < line.length &&
                                (line[pos] == '#' || line[pos] == '+' || line[pos] == '-' || line[pos] == 'b')
                            ) {
                                accidental = line[pos].toString()
                                pos++
                            }

                            val (lengthNum, np) = readNumber(line, pos)
                            pos = np
                            val noteLength = (lengthNum ?: defaultLength).coerceIn(1, 64)

                            var dotted = false
                            if (pos < line.length && line[pos] == '.') { dotted = true; pos++ }

                            // Tie marker may follow after whitespace
                            var tp = pos
                            while (tp < line.length && line[tp].isWhitespace()) tp++
                            var tieAfter = false
                            if (tp < line.length && line[tp] == '&') { tieAfter = true; pos = tp + 1 }

                            val durationMs = nextDuration(noteLength, dotted)

                            if (isRest) {
                                notes.add(
                                    SynthNote(frequencyHz = 0.0, durationMs = durationMs, volume = 0f, waveform = waveform)
                                )
                                pendingTie = false
                            } else {
                                val freq = midiToFrequency(noteToMidi(lc, accidental, octave))
                                val last = notes.lastOrNull()
                                val noteVib = instVibrato || (role == ChannelRole.LEAD && instNum in listOf(0, 1, 2, 3, 10, 12) && durationMs >= 320)
                                if (pendingTie && last != null && !last.isRest && last.frequencyHz == freq) {
                                    val total = last.durationMs + durationMs
                                    notes[notes.lastIndex] = last.copy(
                                        durationMs = total,
                                        vibrato = instVibrato || (role == ChannelRole.LEAD && instNum in listOf(0, 1, 2, 3, 10, 12) && total >= 320)
                                    )
                                } else {
                                    notes.add(
                                        SynthNote(
                                            frequencyHz = freq,
                                            durationMs = durationMs,
                                            volume = volume,
                                            waveform = waveform,
                                            attackMs = env.attack,
                                            releaseMs = env.release,
                                            decayMs = env.decay,
                                            sustainLevel = env.sustain,
                                            duty = duty,
                                            gate = gate,
                                            vibrato = noteVib,
                                            overdrive = overdrive,
                                            instrument = instNum,
                                            filterCutoffHz = filterCutoff,
                                            lfoRateHz = lfoRate,
                                            slideSemitones = slideSemi,
                                            detuneCents = detuneCents
                                        )
                                    )
                                }
                                pendingTie = tieAfter
                            }
                        }
                    }
                    else -> pos++
                }
            }

            if (notes.isNotEmpty()) {
                channels.add(
                    MusicChannel(
                        name = when (role) {
                            ChannelRole.LEAD -> "Lead"
                            ChannelRole.HARMONY -> "Harmony"
                            ChannelRole.BASS -> "Bass"
                            ChannelRole.DRUMS -> "Drums"
                        },
                        defaultWaveform = waveform,
                        notes = notes,
                        role = role,
                        volume = when (role) {
                            ChannelRole.LEAD -> mixLead
                            ChannelRole.HARMONY -> mixHarm
                            ChannelRole.BASS -> mixBass
                            ChannelRole.DRUMS -> mixDrums
                        }
                    )
                )
            }
        }

        return MusicTrack(
            title = title,
            bpm = globalBpm,
            channels = channels,
            isLooping = isLooping,
            swingPercent = trackSwing,
            styleName = trackStyle
        )
    }

    private fun readNumber(str: String, startPos: Int): Pair<Int?, Int> {
        var p = startPos
        val sb = StringBuilder()
        while (p < str.length && str[p].isDigit()) {
            sb.append(str[p])
            p++
        }
        return sb.toString().toIntOrNull() to p
    }
}
