package com.dmgallery.campfire.music

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * MML dialect:
 *   Channels separated by ';' or newline. Prefix picks the role:
 *     A: lead   B: harmony   C: bass   D: drums
 *   tNNN tempo   oN octave   < >  octave down/up   lN default length   vN volume (0-15)
 *   qN gate (1-8, 8 = full length, lower = staccato)
 *   @N instrument: 0=pulse 12.5%, 1=pulse 25%, 2=pulse 50%, 3=pulse 75%, 4=saw, 5=triangle, 6=sine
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
            val env = envFor(role)

            var octave = 4
            var defaultLength = 4
            var tempo = globalBpm
            var volume = 0.8f
            var cursorMs = 0.0          // exact running time, so all channels stay aligned
            var pendingTie = false
            val notes = mutableListOf<SynthNote>()
            var pos = 0

            fun nextDuration(noteLength: Int, dotted: Boolean): Long {
                var raw = (60000.0 / tempo) * (4.0 / noteLength)
                if (dotted) raw *= 1.5
                val start = cursorMs.roundToLong()
                cursorMs += raw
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
                    ch == '@' -> {
                        pos++
                        val (num, np) = readNumber(line, pos)
                        when (num) {
                            0 -> { waveform = Waveform.SQUARE; duty = 0.125f }
                            1 -> { waveform = Waveform.SQUARE; duty = 0.25f }
                            2 -> { waveform = Waveform.SQUARE; duty = 0.5f }
                            3 -> { waveform = Waveform.SQUARE; duty = 0.75f }
                            4 -> waveform = Waveform.SAWTOOTH
                            5 -> waveform = Waveform.TRIANGLE
                            6 -> waveform = Waveform.SINE
                        }
                        pos = np
                    }
                    ch == '&' -> { pendingTie = true; pos++ }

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
                                if (pendingTie && last != null && !last.isRest && last.frequencyHz == freq) {
                                    val total = last.durationMs + durationMs
                                    notes[notes.lastIndex] = last.copy(
                                        durationMs = total,
                                        vibrato = role == ChannelRole.LEAD && total >= 220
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
                                            vibrato = role == ChannelRole.LEAD && durationMs >= 220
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
                            ChannelRole.LEAD -> 0.42f
                            ChannelRole.HARMONY -> 0.32f
                            ChannelRole.BASS -> 0.55f
                            ChannelRole.DRUMS -> 0.6f
                        }
                    )
                )
            }
        }

        return MusicTrack(title = title, bpm = globalBpm, channels = channels, isLooping = isLooping)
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
