package com.dmgallery.campfire.music

import kotlin.random.Random

data class RiffNote(
    val step: Int,              // 0..15 for 1-bar, 0..31 for 2-bar
    val len: Int,               // duration in 16th steps
    val semitoneOffset: Int,    // chromatic offset from root (0 = root, 3 = minor 3rd, 4 = major 3rd, 7 = 5th, etc.)
    val vel: Int = 12,          // velocity (0..15)
    val isChord: Boolean = false,
    val chordIntervals: List<Int> = emptyList() // e.g. listOf(0, 7) for power chords
)

data class Riff(
    val name: String,
    val tags: List<String>,      // e.g. "rock", "metal", "rap", "middle_eastern", "horror", "combat", "boss", "country", "edm", "synthwave", "classic_game"
    val lengthBars: Int = 1,     // 1 or 2 bars
    val targetRole: ChannelRole = ChannelRole.LEAD,
    val notes: List<RiffNote>
)

object RiffLibrary {
    val RIFFS: List<Riff> = listOf(
        // ========================= ROCK & METAL RIFFS =========================
        Riff(
            name = "Smoke Power Chords",
            tags = listOf("rock", "metal", "combat", "adventure"),
            lengthBars = 2,
            targetRole = ChannelRole.HARMONY,
            notes = listOf(
                // 0 -> 3 -> 5
                RiffNote(0, 3, 0, 14, isChord = true, chordIntervals = listOf(0, 7, 12)),
                RiffNote(4, 3, 3, 14, isChord = true, chordIntervals = listOf(0, 7, 12)),
                RiffNote(8, 5, 5, 14, isChord = true, chordIntervals = listOf(0, 7, 12)),
                // 0 -> 3 -> 6 -> 5
                RiffNote(16, 3, 0, 14, isChord = true, chordIntervals = listOf(0, 7, 12)),
                RiffNote(20, 3, 3, 14, isChord = true, chordIntervals = listOf(0, 7, 12)),
                RiffNote(24, 2, 6, 15, isChord = true, chordIntervals = listOf(0, 7, 12)),
                RiffNote(26, 5, 5, 14, isChord = true, chordIntervals = listOf(0, 7, 12))
            )
        ),
        Riff(
            name = "Doom E1M1 Gallop",
            tags = listOf("metal", "combat", "boss", "chase"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 1, 0, 14), RiffNote(2, 1, 0, 12), RiffNote(4, 2, 12, 15),
                RiffNote(6, 1, 0, 12), RiffNote(8, 1, 0, 12), RiffNote(10, 2, 10, 14),
                RiffNote(12, 1, 0, 12), RiffNote(14, 2, 8, 13),
                RiffNote(16, 1, 0, 14), RiffNote(18, 1, 0, 12), RiffNote(20, 2, 12, 15),
                RiffNote(22, 1, 0, 12), RiffNote(24, 1, 0, 12), RiffNote(26, 2, 6, 14),
                RiffNote(28, 2, 5, 13), RiffNote(30, 2, 3, 13)
            )
        ),
        Riff(
            name = "Iron Man Stride",
            tags = listOf("metal", "rock", "boss", "combat"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 6, 0, 14),
                RiffNote(8, 4, 3, 13),
                RiffNote(12, 4, 3, 13),
                RiffNote(16, 3, 5, 14),
                RiffNote(20, 3, 5, 14),
                RiffNote(24, 2, 8, 13),
                RiffNote(26, 2, 7, 13),
                RiffNote(28, 2, 8, 13),
                RiffNote(30, 2, 7, 13)
            )
        ),
        Riff(
            name = "Peter Gunn Bass Groove",
            tags = listOf("rock", "stealth", "chase", "combat"),
            lengthBars = 1,
            targetRole = ChannelRole.BASS,
            notes = listOf(
                RiffNote(0, 2, 0, 14), RiffNote(2, 2, 0, 11),
                RiffNote(4, 2, 2, 12), RiffNote(6, 2, 0, 11),
                RiffNote(8, 2, 3, 13), RiffNote(10, 2, 0, 11),
                RiffNote(12, 2, 4, 14), RiffNote(14, 2, 3, 12)
            )
        ),
        Riff(
            name = "Seven Nation March",
            tags = listOf("rock", "combat", "adventure", "victory"),
            lengthBars = 2,
            targetRole = ChannelRole.BASS,
            notes = listOf(
                RiffNote(0, 6, 12, 14), RiffNote(6, 2, 12, 12), RiffNote(8, 3, 15, 14),
                RiffNote(12, 3, 12, 13), RiffNote(16, 4, 10, 12), RiffNote(20, 6, 8, 13),
                RiffNote(26, 6, 7, 12)
            )
        ),

        // ========================= RAP / HIP-HOP BACKING RIFFS =========================
        Riff(
            name = "Still D.R.E. Piano Stabs",
            tags = listOf("rap", "town", "cozy", "calm"),
            lengthBars = 2,
            targetRole = ChannelRole.HARMONY,
            notes = listOf(
                // Crisp syncopated 8th stabs on piano
                RiffNote(0, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(2, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(4, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(6, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(8, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(10, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(12, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(14, 1, 0, 11, isChord = true, chordIntervals = listOf(0, 3, 7)),
                RiffNote(16, 1, 2, 11, isChord = true, chordIntervals = listOf(2, 5, 9)),
                RiffNote(18, 1, 2, 11, isChord = true, chordIntervals = listOf(2, 5, 9)),
                RiffNote(20, 1, 2, 11, isChord = true, chordIntervals = listOf(2, 5, 9)),
                RiffNote(22, 1, -2, 11, isChord = true, chordIntervals = listOf(-2, 2, 5)),
                RiffNote(24, 1, -2, 11, isChord = true, chordIntervals = listOf(-2, 2, 5)),
                RiffNote(26, 1, -2, 11, isChord = true, chordIntervals = listOf(-2, 2, 5)),
                RiffNote(28, 1, -2, 11, isChord = true, chordIntervals = listOf(-2, 2, 5)),
                RiffNote(30, 1, -2, 11, isChord = true, chordIntervals = listOf(-2, 2, 5))
            )
        ),
        Riff(
            name = "Eminem Dark Piano Loop",
            tags = listOf("rap", "stealth", "mystery", "dungeon"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                // Slow brooding minor piano motif, NOT fast vocal imitation
                RiffNote(0, 4, 0, 12),
                RiffNote(4, 2, 3, 11),
                RiffNote(6, 2, 2, 10),
                RiffNote(8, 4, 0, 12),
                RiffNote(12, 4, -5, 11),
                RiffNote(16, 4, 0, 12),
                RiffNote(20, 2, 3, 11),
                RiffNote(22, 2, 5, 12),
                RiffNote(24, 4, 3, 11),
                RiffNote(28, 4, 2, 10)
            )
        ),
        Riff(
            name = "Snoop G-Funk Whistle Accent",
            tags = listOf("rap", "calm", "cozy", "town"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                // High smooth sine accent phrase with long rests
                RiffNote(4, 4, 12, 10),
                RiffNote(8, 2, 15, 11),
                RiffNote(10, 4, 14, 10),
                RiffNote(20, 3, 12, 10),
                RiffNote(24, 4, 10, 9)
            )
        ),

        // ========================= HORROR / CREEPY RIFFS =========================
        Riff(
            name = "Jaws Suspense Ostinato",
            tags = listOf("horror", "stealth", "dungeon", "boss"),
            lengthBars = 1,
            targetRole = ChannelRole.BASS,
            notes = listOf(
                RiffNote(0, 3, 0, 12),
                RiffNote(4, 3, 1, 13),
                RiffNote(8, 3, 0, 13),
                RiffNote(12, 3, 1, 14)
            )
        ),
        Riff(
            name = "Halloween Chime",
            tags = listOf("horror", "mystery", "stealth"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 1, 6, 12), RiffNote(1, 1, 1, 10), RiffNote(2, 1, 6, 11),
                RiffNote(3, 1, 1, 10), RiffNote(4, 1, 6, 11), RiffNote(5, 1, 1, 10),
                RiffNote(6, 1, 7, 13), RiffNote(7, 1, 1, 10), RiffNote(8, 1, 6, 11),
                RiffNote(9, 1, 1, 10), RiffNote(10, 1, 6, 11), RiffNote(11, 1, 1, 10),
                RiffNote(12, 1, 8, 13), RiffNote(13, 1, 1, 10), RiffNote(14, 1, 6, 11),
                RiffNote(15, 1, 1, 10)
            )
        ),
        Riff(
            name = "Creepy Broken Music Box",
            tags = listOf("horror", "mystery", "sad"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 3, 12, 9),
                RiffNote(6, 2, 18, 10),  // tritone ping
                RiffNote(14, 2, 13, 8),  // minor second dissonant reply
                RiffNote(20, 4, 19, 10),
                RiffNote(28, 2, 18, 7)
            )
        ),

        // ========================= MIDDLE EASTERN (EGYPTIAN) RIFFS =========================
        Riff(
            name = "Hijaz Snake Charmer Turn",
            tags = listOf("middle_eastern", "mystery", "adventure", "combat"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                // Hijaz characteristic intervals: 0, 1, 4, 5, 7, 8, 7, 5, 4, 1, 0
                RiffNote(0, 2, 0, 13),
                RiffNote(2, 1, 1, 11),
                RiffNote(3, 1, 4, 13),
                RiffNote(4, 3, 5, 14),
                RiffNote(8, 2, 7, 14),
                RiffNote(10, 2, 8, 12),
                RiffNote(12, 2, 7, 13),
                RiffNote(14, 2, 5, 12),
                RiffNote(16, 3, 4, 14),
                RiffNote(20, 2, 1, 12),
                RiffNote(22, 1, 0, 11),
                RiffNote(23, 1, 1, 12),
                RiffNote(24, 6, 0, 14)
            )
        ),
        Riff(
            name = "Oud Tremolo Flutter",
            tags = listOf("middle_eastern", "desert", "boss", "stealth"),
            lengthBars = 1,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 1, 0, 14), RiffNote(1, 1, 1, 11),
                RiffNote(2, 1, 0, 13), RiffNote(3, 1, 1, 11),
                RiffNote(4, 2, 4, 14), RiffNote(6, 2, 5, 13),
                RiffNote(8, 2, 7, 14), RiffNote(10, 2, 5, 12),
                RiffNote(12, 4, 4, 13)
            )
        ),

        // ========================= ICONIC VIDEO GAME RIFFS =========================
        Riff(
            name = "Zelda Secret Fanfare",
            tags = listOf("classic_game", "adventure", "mystery", "victory"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 1, 7, 12), RiffNote(2, 1, 6, 12),
                RiffNote(4, 1, 3, 12), RiffNote(6, 1, -3, 11),
                RiffNote(8, 1, -4, 11), RiffNote(10, 1, 4, 13),
                RiffNote(12, 1, 8, 14), RiffNote(14, 6, 12, 15)
            )
        ),
        Riff(
            name = "Mario Overworld Bounce",
            tags = listOf("classic_game", "whimsical", "town", "adventure"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 2, 4, 13), RiffNote(2, 2, 4, 13), RiffNote(6, 2, 4, 13),
                RiffNote(10, 2, 0, 12), RiffNote(12, 2, 4, 13), RiffNote(16, 4, 7, 14),
                RiffNote(24, 4, -5, 13)
            )
        ),
        Riff(
            name = "Megalovania Lead Motif",
            tags = listOf("classic_game", "boss", "combat", "metal"),
            lengthBars = 1,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 1, 0, 13), RiffNote(1, 1, 0, 13), RiffNote(2, 2, 12, 15),
                RiffNote(4, 3, 7, 14), RiffNote(8, 2, 6, 13), RiffNote(10, 2, 5, 13),
                RiffNote(12, 2, 3, 13), RiffNote(14, 1, 0, 12), RiffNote(15, 1, 3, 13)
            )
        ),
        Riff(
            name = "Vampire Killer Castlevania",
            tags = listOf("classic_game", "combat", "boss", "chase"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 2, 0, 14), RiffNote(2, 1, 3, 12), RiffNote(3, 1, 2, 11),
                RiffNote(4, 2, 0, 13), RiffNote(6, 2, 7, 14), RiffNote(8, 2, 5, 13),
                RiffNote(10, 2, 3, 12), RiffNote(12, 2, 2, 11), RiffNote(14, 2, 3, 12),
                RiffNote(16, 2, 0, 14), RiffNote(18, 1, 3, 12), RiffNote(19, 1, 2, 11),
                RiffNote(20, 2, 0, 13), RiffNote(22, 2, 8, 14), RiffNote(24, 4, 7, 13)
            )
        ),

        // ========================= EDM / SYNTHWAVE RIFFS =========================
        Riff(
            name = "Sandstorm Running Lead",
            tags = listOf("edm", "chase", "combat", "synthwave"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 1, 0, 13), RiffNote(1, 1, 0, 13), RiffNote(2, 1, 0, 13), RiffNote(3, 1, 0, 13),
                RiffNote(4, 2, 0, 14), RiffNote(6, 1, 0, 12), RiffNote(7, 1, 0, 12), RiffNote(8, 1, 0, 12),
                RiffNote(9, 1, 0, 12), RiffNote(10, 1, 0, 12), RiffNote(11, 1, 0, 12), RiffNote(12, 2, 0, 14),
                RiffNote(16, 1, 5, 13), RiffNote(17, 1, 5, 13), RiffNote(18, 1, 5, 13), RiffNote(19, 1, 5, 13),
                RiffNote(20, 2, 5, 14), RiffNote(22, 1, 5, 12), RiffNote(24, 2, 3, 13), RiffNote(28, 2, 2, 12)
            )
        ),
        Riff(
            name = "Stranger Synthwave Pulse",
            tags = listOf("synthwave", "mystery", "stealth", "edm"),
            lengthBars = 1,
            targetRole = ChannelRole.HARMONY,
            notes = listOf(
                RiffNote(0, 2, 0, 12), RiffNote(2, 2, 4, 12),
                RiffNote(4, 2, 7, 13), RiffNote(6, 2, 11, 13),
                RiffNote(8, 2, 12, 14), RiffNote(10, 2, 11, 13),
                RiffNote(12, 2, 7, 13), RiffNote(14, 2, 4, 12)
            )
        ),

        // ========================= COUNTRY / TRADITIONAL RIFFS =========================
        Riff(
            name = "Country Banjo Roll Lick",
            tags = listOf("country", "tavern", "town", "adventure"),
            lengthBars = 2,
            targetRole = ChannelRole.LEAD,
            notes = listOf(
                RiffNote(0, 2, 0, 13), RiffNote(2, 1, 2, 11), RiffNote(3, 1, 4, 12),
                RiffNote(4, 2, 7, 14), RiffNote(6, 2, 4, 11), RiffNote(8, 2, 2, 12),
                RiffNote(10, 2, 0, 13), RiffNote(12, 2, -3, 11), RiffNote(14, 2, 0, 13),
                RiffNote(16, 3, 3, 12), RiffNote(19, 1, 4, 13), RiffNote(20, 2, 7, 14),
                RiffNote(24, 4, 0, 14)
            )
        ),
        Riff(
            name = "Traditional Country Double-Stop Twang",
            tags = listOf("country", "cozy", "calm", "sad"),
            lengthBars = 1,
            targetRole = ChannelRole.HARMONY,
            notes = listOf(
                RiffNote(0, 4, 0, 13, isChord = true, chordIntervals = listOf(0, 7)),
                RiffNote(6, 2, 2, 11, isChord = true, chordIntervals = listOf(2, 9)),
                RiffNote(8, 4, 3, 14, isChord = true, chordIntervals = listOf(4, 11)), // blue note slide to major 3rd
                RiffNote(12, 4, 0, 13, isChord = true, chordIntervals = listOf(0, 7))
            )
        )
    )

    fun findRiffsFor(tags: Collection<String>, role: ChannelRole? = null): List<Riff> {
        val lowerTags = tags.map { it.lowercase() }.toSet()
        val matches = RIFFS.filter { r ->
            (role == null || r.targetRole == role) && r.tags.any { it.lowercase() in lowerTags }
        }
        return if (matches.isNotEmpty()) matches else {
            if (role != null) RIFFS.filter { it.targetRole == role } else RIFFS
        }
    }
}
