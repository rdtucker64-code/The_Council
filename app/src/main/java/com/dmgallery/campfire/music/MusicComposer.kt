package com.dmgallery.campfire.music

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

enum class ScaleType(val intervals: IntArray) {
    MAJOR(intArrayOf(0, 2, 4, 5, 7, 9, 11)),
    MINOR(intArrayOf(0, 2, 3, 5, 7, 8, 10)),
    DORIAN(intArrayOf(0, 2, 3, 5, 7, 9, 10)),
    PHRYGIAN(intArrayOf(0, 1, 3, 5, 7, 8, 10)),
    HARMONIC_MINOR(intArrayOf(0, 2, 3, 5, 7, 8, 11)),
    MIXOLYDIAN(intArrayOf(0, 2, 4, 5, 7, 9, 10)),
    LYDIAN(intArrayOf(0, 2, 4, 6, 7, 9, 11)),
    PHRYGIAN_DOMINANT(intArrayOf(0, 1, 4, 5, 7, 8, 10)),  // Maqam Hijaz (Egyptian / Middle Eastern)
    DOUBLE_HARMONIC(intArrayOf(0, 1, 4, 5, 7, 8, 11))     // Byzantine / Arabic
}

enum class DrumKit {
    ROCK, DRIVE, FOUR_FLOOR, HALF_TIME, POLKA, SPARSE, FANFARE,
    BOOM_BAP, TRAP, DUBSTEP, DNB, METAL, FUNK, SOUL, JAZZ, ONE_DROP, MARCH, ORCHESTRA, FOLK_STOMP, DARBUKA, NONE
}

enum class BassStyle {
    DRIVING, OCTAVE_PUMP, GALLOP, WALKING, SPARSE, SYNCOPATED,
    ROOT_FIFTH, SUB, WOBBLE, FUNK, HALVES, ROOTS, OFFBEAT_PUMP,
    POWER_BASS, COUNTRY_WALK, ROOTS_REGGAE, G_FUNK_SUB, WESTERN_BASS,
    ROLLING_16TH, MIDDLE_EAST_DRONE
}

enum class HarmonyMode {
    ARP, OFFBEAT, THIRDS, SUSTAIN, ALBERTI, STRUM, STAB, COMP,
    POWER_RIFF, SKANK, WESTERN_STRUM, TWANG_COMP, G_FUNK_STAB, FOLK_STOMP_COMP,
    JAZZ_COMP, SOUL_COMP, LOFI_CHORDS, DUBSTEP_GROWLS, CLASSICAL_COUNTERPOINT,
    MIDDLE_EAST_DRONE
}

data class ComposeParams(
    val style: String,
    val bpm: Int,
    val rootPc: Int,                 // 0 = C ... 11 = B
    val scale: ScaleType,
    val energy: Float,               // 0..1, drives note density
    val kit: DrumKit,
    val bassStyles: List<BassStyle>,
    val harmonyModes: List<HarmonyMode>,
    val progA: List<Int>,            // 4 scale degrees (0-based), one chord per bar
    val progB: List<Int>,
    val leadCenter: Int,             // MIDI note the melody centres on
    val seed: Long,
    val scene: String = "",          // set when a scene was blended onto a genre
    val scenes: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val mixDirective: String = "",
    val horrorMode: Boolean = false,
    val leadInst: Int = 1,
    val harmInst: Int = 0,
    val bassInst: Int = 5,
    val leadGate: Int = 7,
    val harmGate: Int = 6,
    val bassGate: Int = 6,
    val leadCeiling: Int = 96
)

private const val REST = -1
private const val HOLD = -2

internal enum class Sec { INTRO, A, B }
internal class Ev(val step: Int, val len: Int, val idx: Int, val vel: Int, val detuneCents: Int = 0)
internal class Lane(size: Int) {
    val note = IntArray(size) { REST }
    val chord = Array<IntArray?>(size) { null }
    val vel = IntArray(size)
    val detune = IntArray(size)
}
internal class BNote(val step: Int, val len: Int, val tone: Int, val vel: Int)
internal class Theme(val ante: List<List<Ev>>, val cons: List<List<Ev>>)
internal class KitPattern(val k: String, val s: String, val h: String)

internal class SceneProfile(
    val bpmRange: IntRange,
    val preferredKeys: List<Int>,
    val scales: List<ScaleType>,
    val progA: List<List<Int>>,
    val progB: List<List<Int>>,
    val energy: Float,
    val density: Float,
    val restChance: Float,
    val centerOffset: Int = 0,
    val riffTags: List<String> = emptyList(),
    val horrorMode: Boolean = false
)

internal class GenreDef(
    val kits: List<DrumKit>,
    val bassStyles: List<BassStyle>,
    val harmonyModes: List<HarmonyMode>,
    val leadInst: Int = 1,
    val harmInst: Int = 0,
    val bassInst: Int = 5,
    val leadGate: Int = 7,
    val harmGate: Int = 6,
    val bassGate: Int = 6,
    val sevenths: Boolean = false,
    val primaryRole: ChannelRole = ChannelRole.LEAD,
    val mixDirective: String = "",
    val riffTags: List<String> = emptyList(),
    val leadCeiling: Int = 96
)

data class SongComposition(
    val mml: String,
    val title: String
)

object MusicComposer {

    const val SPEC_PROMPT = """You pick settings for a 16-bit chiptune music generator. Reply with exactly these 6 lines and nothing else:
TITLE: a creative 2 to 4 word title for this track without quotes
SCENES: 1 or 2 comma-separated scenes from: combat, boss, chase, stealth, dungeon, horror, mystery, sad, calm, cozy, tavern, town, adventure, victory, romance, whimsical
GENRES: 1 or 2 comma-separated genres from: lofi, dubstep, rap, synthwave, edm, metal, rock, funk, jazz, reggae, country, folk, pirate, ambient, classical, middle_eastern
MOOD: dark or bright
TEMPO: a number from 50 to 180
ENERGY: low, medium or high"""

    private val NOTE_NAMES = arrayOf("c", "c#", "d", "d#", "e", "f", "f#", "g", "g#", "a", "a#", "b")

    private const val B_KICK = 1
    private const val B_SNARE = 2
    private const val B_HAT = 4
    private const val B_CRASH = 8
    private const val B_TOM_HI = 16
    private const val B_TOM_LO = 32

    // 16-step bar rhythms
    private val RHYTHMS = listOf(
        intArrayOf(3, 3, 2, 3, 3, 2),
        intArrayOf(4, 2, 2, 4, 4),
        intArrayOf(2, 2, 4, -2, 2, 4),
        intArrayOf(6, 2, -2, 2, 2, 2),
        intArrayOf(2, 1, 1, 2, -2, 2, 2, 4),
        intArrayOf(8, 4, 4),
        intArrayOf(3, 1, 2, -2, 4, 2, 2),
        intArrayOf(1, 1, 2, 4, -4, 2, 2),
        intArrayOf(4, -4, 4, -2, 2),
        intArrayOf(2, 2, 2, 2, 2, 2, 2, 2),
        intArrayOf(1, 1, 1, 1, 2, 2, 4, -4),
        intArrayOf(-2, 2, 3, 3, 2, 4),
        intArrayOf(4, 4, 3, 1, 4),
        intArrayOf(12, -4),
        intArrayOf(6, -2, 4, -2, 2),
        intArrayOf(1, 1, 2, -2, 2, 2, -2, 4),
        intArrayOf(3, 3, -2, 3, 3, 2),
        intArrayOf(2, 2, 2, 2, -4, 4)
    )

    private val ROCK_RHYTHMS = listOf(
        intArrayOf(4, -4, 4, -4),
        intArrayOf(2, 2, -4, 4, -4),
        intArrayOf(3, 1, 4, -4, 4),
        intArrayOf(4, 2, 2, -4, 4),
        intArrayOf(2, -2, 4, 4, -4),
        intArrayOf(6, 2, -4, 4),
        intArrayOf(4, 4, -4, 4)
    )
    private val COUNTRY_RHYTHMS = listOf(
        intArrayOf(4, 2, 2, 4, 4),
        intArrayOf(3, 1, 4, 2, 2, 4),
        intArrayOf(2, 2, 4, 4, 4),
        intArrayOf(4, 4, 2, 2, 4),
        intArrayOf(2, 1, 1, 4, 4, 4),
        intArrayOf(6, 2, 4, 4),
        intArrayOf(8, 4, 4)
    )
    private val RAP_RHYTHMS = listOf(
        intArrayOf(8, 8),
        intArrayOf(4, 4, 8),
        intArrayOf(4, -4, 4, 4),
        intArrayOf(16),
        intArrayOf(6, 2, 8),
        intArrayOf(4, 12),
        intArrayOf(-4, 4, 8)
    )
    private val REGGAE_RHYTHMS = listOf(
        intArrayOf(-2, 2, 4, -2, 2, 4),
        intArrayOf(-4, 4, -4, 4),
        intArrayOf(2, 4, 2, 4, 4),
        intArrayOf(-2, 4, 2, -2, 4, 2)
    )
    private val FOLK_RHYTHMS = listOf(
        intArrayOf(4, 4, 4, 4),
        intArrayOf(2, 2, 4, 4, 4),
        intArrayOf(3, 1, 4, 4, 4),
        intArrayOf(8, 4, 4),
        intArrayOf(4, 2, 2, 2, 2, 4)
    )
    private val JAZZ_RHYTHMS = listOf(
        intArrayOf(-2, 3, 3, 2, 4, -2),
        intArrayOf(4, -2, 2, 2, 4, 2),
        intArrayOf(-4, 2, 2, 4, 4),
        intArrayOf(3, 1, 4, -2, 2, 4)
    )
    private val LOFI_RHYTHMS = listOf(
        intArrayOf(6, 2, 6, -2),
        intArrayOf(-4, 4, 6, -2),
        intArrayOf(4, 4, -4, 4),
        intArrayOf(8, -4, 4)
    )
    private val CLASSICAL_RHYTHMS = listOf(
        intArrayOf(4, 4, 2, 2, 4),
        intArrayOf(2, 2, 2, 2, 4, 4),
        intArrayOf(6, 2, 4, 4),
        intArrayOf(4, 2, 2, 4, 4)
    )
    private val DUBSTEP_RHYTHMS = listOf(
        intArrayOf(4, 2, 2, 8),
        intArrayOf(6, 2, -2, 2, 4),
        intArrayOf(8, 4, 4),
        intArrayOf(2, 2, 4, 8)
    )
    private val MIDDLE_EASTERN_RHYTHMS = listOf(
        intArrayOf(3, 1, 4, 4, 4),
        intArrayOf(2, 1, 1, 4, 4, 4),
        intArrayOf(4, 2, 2, 4, 4),
        intArrayOf(6, 2, 4, 4),
        intArrayOf(2, 2, 4, 2, 2, 4)
    )

    private val CADENCES = listOf(
        intArrayOf(4, 4, 6, -2),
        intArrayOf(2, 2, 4, 8),
        intArrayOf(3, 1, 4, 6, -2),
        intArrayOf(4, 2, 2, 8)
    )

    // ================================================================== SCENE PROFILES
    private val SCENE_PROFILES: Map<String, SceneProfile> = linkedMapOf(
        "combat" to SceneProfile(
            bpmRange = 140..164,
            preferredKeys = listOf(4, 2, 9), // E, D, A
            scales = listOf(ScaleType.MINOR, ScaleType.DORIAN, ScaleType.HARMONIC_MINOR),
            progA = listOf(listOf(0, 5, 2, 6), listOf(0, 6, 5, 6), listOf(0, 3, 5, 4), listOf(0, 0, 5, 6)),
            progB = listOf(listOf(5, 6, 0, 4), listOf(3, 6, 2, 5), listOf(3, 4, 5, 4)),
            energy = 0.85f, density = 0.85f, restChance = 0.15f,
            riffTags = listOf("combat", "rock", "metal")
        ),
        "boss" to SceneProfile(
            bpmRange = 152..174,
            preferredKeys = listOf(2, 0, 4), // D, C, E
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR, ScaleType.DOUBLE_HARMONIC),
            progA = listOf(listOf(0, 1, 0, 6), listOf(0, 5, 6, 1), listOf(0, 0, 1, 6)),
            progB = listOf(listOf(5, 6, 1, 0), listOf(3, 1, 5, 6)),
            energy = 0.95f, density = 0.90f, restChance = 0.10f,
            riffTags = listOf("boss", "metal", "dramatic")
        ),
        "chase" to SceneProfile(
            bpmRange = 152..176,
            preferredKeys = listOf(9, 4, 11), // A, E, B
            scales = listOf(ScaleType.MINOR, ScaleType.DORIAN),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 6, 5, 6), listOf(0, 3, 6, 5)),
            progB = listOf(listOf(5, 6, 0, 0), listOf(3, 4, 0, 6)),
            energy = 0.90f, density = 0.88f, restChance = 0.12f,
            riffTags = listOf("chase", "combat", "fast")
        ),
        "stealth" to SceneProfile(
            bpmRange = 74..90,
            preferredKeys = listOf(0, 6, 11), // C, F#, B
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.DORIAN, ScaleType.HARMONIC_MINOR),
            progA = listOf(listOf(0, 1, 0, 6), listOf(0, 3, 0, 1)),
            progB = listOf(listOf(5, 6, 0, 0), listOf(3, 6, 0, 1)),
            energy = 0.30f, density = 0.40f, restChance = 0.45f, centerOffset = -4,
            riffTags = listOf("stealth", "spy")
        ),
        "dungeon" to SceneProfile(
            bpmRange = 62..78,
            preferredKeys = listOf(2, 0, 10), // D, C, Bb
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR, ScaleType.MINOR),
            progA = listOf(listOf(0, 3, 0, 5), listOf(0, 5, 3, 6), listOf(0, 0, 5, 4)),
            progB = listOf(listOf(3, 0, 5, 4), listOf(5, 6, 3, 0)),
            energy = 0.30f, density = 0.35f, restChance = 0.50f, centerOffset = -8,
            riffTags = listOf("dungeon", "dark")
        ),
        "horror" to SceneProfile(
            bpmRange = 42..56,
            preferredKeys = listOf(0, 6, 3), // C, F#, Eb
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            progA = listOf(listOf(0, 1, 0, 1), listOf(0, 6, 1, 0)),
            progB = listOf(listOf(1, 0, 6, 0), listOf(3, 1, 0, 1)),
            energy = 0.20f, density = 0.15f, restChance = 0.70f, centerOffset = -2,
            riffTags = listOf("horror", "creepy"),
            horrorMode = true
        ),
        "mystery" to SceneProfile(
            bpmRange = 80..98,
            preferredKeys = listOf(9, 2, 7), // A, D, G
            scales = listOf(ScaleType.DORIAN, ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            progA = listOf(listOf(0, 3, 0, 6), listOf(0, 5, 0, 1)),
            progB = listOf(listOf(3, 6, 0, 0), listOf(5, 3, 6, 0)),
            energy = 0.40f, density = 0.50f, restChance = 0.35f,
            riffTags = listOf("mystery", "ethereal")
        ),
        "sad" to SceneProfile(
            bpmRange = 58..72,
            preferredKeys = listOf(2, 9, 4), // D, A, E
            scales = listOf(ScaleType.MINOR),
            progA = listOf(listOf(0, 5, 2, 6), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 5, 6, 0)),
            energy = 0.22f, density = 0.40f, restChance = 0.40f, centerOffset = -3,
            riffTags = listOf("sad", "melancholy")
        ),
        "calm" to SceneProfile(
            bpmRange = 68..84,
            preferredKeys = listOf(0, 5, 7), // C, F, G
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN, ScaleType.DORIAN),
            progA = listOf(listOf(0, 3, 4, 3), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 4, 0, 0)),
            energy = 0.25f, density = 0.45f, restChance = 0.35f,
            riffTags = listOf("calm", "gentle")
        ),
        "cozy" to SceneProfile(
            bpmRange = 70..88,
            preferredKeys = listOf(7, 0, 2), // G, C, D
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN, ScaleType.LYDIAN),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 3, 0, 4), listOf(0, 2, 3, 4)),
            progB = listOf(listOf(3, 0, 4, 5), listOf(5, 3, 0, 4)),
            energy = 0.35f, density = 0.55f, restChance = 0.25f,
            riffTags = listOf("cozy", "warm")
        ),
        "tavern" to SceneProfile(
            bpmRange = 112..130,
            preferredKeys = listOf(7, 2, 9), // G, D, A
            scales = listOf(ScaleType.MIXOLYDIAN, ScaleType.MAJOR),
            progA = listOf(listOf(0, 3, 4, 0), listOf(0, 4, 5, 3), listOf(0, 0, 3, 4), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 3, 0, 4)),
            energy = 0.65f, density = 0.75f, restChance = 0.15f,
            riffTags = listOf("tavern", "jig", "bounce")
        ),
        "town" to SceneProfile(
            bpmRange = 100..118,
            preferredKeys = listOf(0, 5, 7), // C, F, G
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN),
            progA = listOf(listOf(0, 3, 4, 0), listOf(0, 4, 3, 4), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 0, 4, 0), listOf(5, 3, 4, 0)),
            energy = 0.50f, density = 0.65f, restChance = 0.20f,
            riffTags = listOf("town", "market")
        ),
        "adventure" to SceneProfile(
            bpmRange = 118..138,
            preferredKeys = listOf(2, 7, 0), // D, G, C
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN, ScaleType.MIXOLYDIAN),
            progA = listOf(listOf(0, 4, 5, 3), listOf(0, 3, 4, 0), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 5), listOf(5, 3, 4, 0)),
            energy = 0.70f, density = 0.75f, restChance = 0.15f,
            riffTags = listOf("adventure", "heroic")
        ),
        "victory" to SceneProfile(
            bpmRange = 124..144,
            preferredKeys = listOf(0, 2, 5), // C, D, F
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            progA = listOf(listOf(0, 4, 5, 3), listOf(0, 3, 4, 0), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 0), listOf(5, 3, 4, 0)),
            energy = 0.85f, density = 0.80f, restChance = 0.10f,
            riffTags = listOf("victory", "fanfare")
        ),
        "romance" to SceneProfile(
            bpmRange = 64..80,
            preferredKeys = listOf(3, 8, 5), // Eb, Ab, F
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 2, 3, 4), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(3, 4, 2, 5), listOf(5, 3, 0, 4)),
            energy = 0.25f, density = 0.45f, restChance = 0.30f,
            riffTags = listOf("romance", "tender")
        ),
        "whimsical" to SceneProfile(
            bpmRange = 120..144,
            preferredKeys = listOf(5, 10, 0), // F, Bb, C
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            progA = listOf(listOf(0, 3, 0, 4), listOf(0, 5, 1, 4), listOf(0, 2, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 0), listOf(5, 1, 4, 0)),
            energy = 0.60f, density = 0.70f, restChance = 0.20f,
            riffTags = listOf("whimsical", "playful")
        )
    )

    // ================================================================== GENRE DEFINITIONS
    private val GENRE_DEFS: Map<String, GenreDef> = linkedMapOf(
        "lofi" to GenreDef(
            kits = listOf(DrumKit.BOOM_BAP, DrumKit.HALF_TIME),
            bassStyles = listOf(BassStyle.SUB, BassStyle.SYNCOPATED),
            harmonyModes = listOf(HarmonyMode.LOFI_CHORDS),
            leadInst = 13, harmInst = 9, bassInst = 6, leadGate = 7, harmGate = 8,
            sevenths = true, primaryRole = ChannelRole.HARMONY
        ),
        "dubstep" to GenreDef(
            kits = listOf(DrumKit.DUBSTEP),
            bassStyles = listOf(BassStyle.WOBBLE),
            harmonyModes = listOf(HarmonyMode.DUBSTEP_GROWLS),
            leadInst = 14, harmInst = 14, bassInst = 14, leadGate = 6,
            primaryRole = ChannelRole.BASS,
            mixDirective = "#mix bass=1.35 drums=1.2",
            riffTags = listOf("dubstep", "edm")
        ),
        "rap" to GenreDef(
            kits = listOf(DrumKit.BOOM_BAP),
            bassStyles = listOf(BassStyle.G_FUNK_SUB, BassStyle.SUB, BassStyle.SYNCOPATED),
            harmonyModes = listOf(HarmonyMode.G_FUNK_STAB, HarmonyMode.STAB),
            leadInst = 9, harmInst = 13, bassInst = 6, leadGate = 6, harmGate = 5, bassGate = 6,
            sevenths = true, primaryRole = ChannelRole.BASS,
            mixDirective = "#mix drums=1.4 bass=1.5 lead=0.75 harm=0.8",
            riffTags = listOf("rap"),
            leadCeiling = 65
        ),
        "synthwave" to GenreDef(
            kits = listOf(DrumKit.FOUR_FLOOR, DrumKit.DRIVE),
            bassStyles = listOf(BassStyle.DRIVING, BassStyle.OCTAVE_PUMP),
            harmonyModes = listOf(HarmonyMode.ARP, HarmonyMode.THIRDS),
            leadInst = 4, harmInst = 1, bassInst = 4,
            primaryRole = ChannelRole.HARMONY,
            riffTags = listOf("synthwave", "edm")
        ),
        "edm" to GenreDef(
            kits = listOf(DrumKit.FOUR_FLOOR),
            bassStyles = listOf(BassStyle.ROLLING_16TH, BassStyle.OFFBEAT_PUMP, BassStyle.OCTAVE_PUMP),
            harmonyModes = listOf(HarmonyMode.STAB, HarmonyMode.SUSTAIN),
            leadInst = 4, harmInst = 1, bassInst = 4,
            primaryRole = ChannelRole.BASS,
            mixDirective = "#mix bass=1.4 drums=1.25",
            riffTags = listOf("edm"),
            leadCeiling = 70
        ),
        "metal" to GenreDef(
            kits = listOf(DrumKit.METAL),
            bassStyles = listOf(BassStyle.GALLOP, BassStyle.DRIVING),
            harmonyModes = listOf(HarmonyMode.POWER_RIFF),
            leadInst = 8, harmInst = 8, bassInst = 4, leadGate = 7, harmGate = 6,
            primaryRole = ChannelRole.DRUMS,
            mixDirective = "#mix drums=1.6 bass=1.1 lead=0.85 harm=0.9",
            riffTags = listOf("metal", "rock"),
            leadCeiling = 67 // Less high notes, strict cap at G4!
        ),
        "rock" to GenreDef(
            kits = listOf(DrumKit.ROCK),
            bassStyles = listOf(BassStyle.POWER_BASS, BassStyle.DRIVING, BassStyle.OCTAVE_PUMP),
            harmonyModes = listOf(HarmonyMode.POWER_RIFF, HarmonyMode.STRUM),
            leadInst = 8, harmInst = 8, bassInst = 4, leadGate = 7, harmGate = 6, bassGate = 6,
            primaryRole = ChannelRole.LEAD,
            mixDirective = "#mix drums=1.25 lead=1.0 harm=0.95",
            riffTags = listOf("rock"),
            leadCeiling = 72 // Less high notes, capped at C5!
        ),
        "funk" to GenreDef(
            kits = listOf(DrumKit.FUNK),
            bassStyles = listOf(BassStyle.FUNK),
            harmonyModes = listOf(HarmonyMode.STAB, HarmonyMode.OFFBEAT),
            leadInst = 12, harmInst = 8, bassInst = 2,
            sevenths = true, primaryRole = ChannelRole.BASS,
            riffTags = listOf("funk")
        ),
        "jazz" to GenreDef(
            kits = listOf(DrumKit.JAZZ),
            bassStyles = listOf(BassStyle.WALKING),
            harmonyModes = listOf(HarmonyMode.JAZZ_COMP),
            leadInst = 10, harmInst = 13, bassInst = 5,
            sevenths = true, primaryRole = ChannelRole.HARMONY
        ),
        "reggae" to GenreDef(
            kits = listOf(DrumKit.ONE_DROP),
            bassStyles = listOf(BassStyle.ROOTS_REGGAE, BassStyle.ROOTS),
            harmonyModes = listOf(HarmonyMode.SKANK),
            leadInst = 15, harmInst = 15, bassInst = 6, harmGate = 3,
            primaryRole = ChannelRole.HARMONY
        ),
        "country" to GenreDef(
            kits = listOf(DrumKit.ROCK, DrumKit.DRIVE),
            bassStyles = listOf(BassStyle.COUNTRY_WALK, BassStyle.ROOT_FIFTH),
            harmonyModes = listOf(HarmonyMode.TWANG_COMP, HarmonyMode.STRUM),
            leadInst = 7, harmInst = 11, bassInst = 5, leadGate = 7, harmGate = 6, bassGate = 6,
            primaryRole = ChannelRole.LEAD,
            mixDirective = "#mix lead=1.0 harm=0.95 bass=1.0 drums=1.1",
            riffTags = listOf("country")
        ),
        "folk" to GenreDef(
            kits = listOf(DrumKit.FOLK_STOMP),
            bassStyles = listOf(BassStyle.DRIVING, BassStyle.WALKING),
            harmonyModes = listOf(HarmonyMode.FOLK_STOMP_COMP, HarmonyMode.STRUM),
            leadInst = 11, harmInst = 11, bassInst = 5, leadGate = 7, harmGate = 6, bassGate = 6,
            primaryRole = ChannelRole.HARMONY
        ),
        "pirate" to GenreDef(
            kits = listOf(DrumKit.POLKA, DrumKit.MARCH),
            bassStyles = listOf(BassStyle.ROOT_FIFTH, BassStyle.DRIVING),
            harmonyModes = listOf(HarmonyMode.OFFBEAT, HarmonyMode.STRUM),
            leadInst = 7, harmInst = 10, bassInst = 5,
            primaryRole = ChannelRole.LEAD
        ),
        "ambient" to GenreDef(
            kits = listOf(DrumKit.NONE),
            bassStyles = listOf(BassStyle.SPARSE),
            harmonyModes = listOf(HarmonyMode.SUSTAIN, HarmonyMode.ARP),
            leadInst = 6, harmInst = 6, bassInst = 5,
            primaryRole = ChannelRole.LEAD
        ),
        "classical" to GenreDef(
            kits = listOf(DrumKit.ORCHESTRA, DrumKit.NONE),
            bassStyles = listOf(BassStyle.HALVES, BassStyle.WALKING),
            harmonyModes = listOf(HarmonyMode.ALBERTI, HarmonyMode.CLASSICAL_COUNTERPOINT),
            leadInst = 10, harmInst = 9, bassInst = 5,
            leadGate = 7, harmGate = 6, bassGate = 5,
            primaryRole = ChannelRole.HARMONY
        ),
        "middle_eastern" to GenreDef(
            kits = listOf(DrumKit.DARBUKA),
            bassStyles = listOf(BassStyle.MIDDLE_EAST_DRONE),
            harmonyModes = listOf(HarmonyMode.MIDDLE_EAST_DRONE, HarmonyMode.SUSTAIN),
            leadInst = 10, harmInst = 12, bassInst = 5, leadGate = 7, harmGate = 8,
            primaryRole = ChannelRole.LEAD,
            mixDirective = "#mix drums=1.25 bass=1.15 lead=1.05 harm=0.8",
            riffTags = listOf("middle_eastern")
        )
    )

    private val MINORISH = setOf(
        ScaleType.MINOR, ScaleType.DORIAN, ScaleType.PHRYGIAN,
        ScaleType.HARMONIC_MINOR, ScaleType.PHRYGIAN_DOMINANT, ScaleType.DOUBLE_HARMONIC
    )
    private val QUIET_KITS = setOf(
        DrumKit.SPARSE, DrumKit.HALF_TIME, DrumKit.TRAP, DrumKit.DUBSTEP,
        DrumKit.ONE_DROP, DrumKit.ORCHESTRA, DrumKit.NONE
    )
    private val NO_APPROACH = setOf(
        BassStyle.SPARSE, BassStyle.WOBBLE, BassStyle.SUB, BassStyle.MIDDLE_EAST_DRONE
    )

    // ------------------------------------------------------------------ keywords

    private val SCENE_KEYWORDS = listOf(
        "boss" to listOf("boss", "dragon", "demon", "final", "villain", "lich", "overlord", "titan", "nemesis", "raid\\b"),
        "combat" to listOf(
            "combat", "fight", "battle", "action", "attack", "war\\b", "warfare", "ambush", "skirmish", "brawl",
            "duel", "clash", "showdown", "shootout", "gunfight", "rumble", "melee", "encounter", "assault", "invasion", "siege"
        ),
        "chase" to listOf("chase", "escape", "flee", "fleeing", "run\\b", "running", "pursuit", "getaway", "hunted", "race\\b", "racing", "sprint"),
        "stealth" to listOf("stealth", "sneak", "heist", "spy\\b", "spies", "infiltrat", "shadow", "thie(f|ves)", "rogue", "assassin", "covert", "lurk", "tiptoe", "burglar"),
        "horror" to listOf(
            "horror", "scary", "terrif", "dread", "nightmare", "haunt", "undead", "zombie", "cursed", "eerie", "creepy",
            "spooky", "macabre", "ghost", "possess", "sinister", "ominous", "gothic", "cosmic", "lovecraft", "eldritch", "madness"
        ),
        "dungeon" to listOf(
            "dungeon", "cave", "crypt", "tomb", "sewer", "catacomb", "labyrinth", "mines?\\b", "underground",
            "ruins?\\b", "crawl", "depths", "cavern", "abyss", "dark"
        ),
        "mystery" to listOf(
            "mystery", "mysterious", "forest", "magic", "ethereal", "enchant", "puzzle", "strange", "arcane", "wizard",
            "mystic", "ancient", "temple", "curious", "clue", "secret", "fog", "mist", "twilight"
        ),
        "sad" to listOf(
            "sad(ness)?\\b", "melanchol", "funeral", "tragic", "tragedy", "sorrow", "lament", "grief", "farewell",
            "mourn", "goodbye", "heartbreak", "somber", "elegy", "regret", "lonely"
        ),
        "victory" to listOf(
            "victor", "triumph", "fanfare", "celebrat", "level up", "winning", "win\\b", "won\\b", "success",
            "reward", "quest complete", "mission complete"
        ),
        "tavern" to listOf("tavern", "inn\\b", "pub\\b", "bar\\b", "drinking", "jig\\b", "festive", "dance\\b", "dancing", "ale\\b", "bard", "cantina", "feast", "hearty"),
        "town" to listOf("town", "village", "city", "market", "bazaar", "shop", "merchant", "peasant", "kingdom"),
        "adventure" to listOf("adventure", "journey", "quest", "travel", "overworld", "explor", "wander", "hero", "voyage", "expedition", "discover", "hopeful", "roaming", "trek"),
        "romance" to listOf("romance", "romantic", "love\\b", "lovers?\\b", "tender", "wedding", "longing", "serenade", "passion", "intimate", "date night"),
        "whimsical" to listOf(
            "whimsical", "whimsy", "playful", "quirky", "silly", "funny", "comedy", "cartoon", "cute\\b", "fairy",
            "fairies", "pixie", "goofy", "carnival", "circus", "toy\\b", "toys", "mischie", "bouncy", "lighthearted", "happy"
        ),
        "cozy" to listOf(
            "cozy", "cosy", "warm", "hearth", "fireside", "campfire", "camp\\b", "camping", "homey", "comfy",
            "snug", "rainy", "cabin", "tea\\b", "bakery", "fireplace", "cottage", "home\\b", "inviting"
        ),
        "calm" to listOf(
            "calm", "peaceful", "relax", "resting", "rest\\b", "lullaby", "gentle", "serene", "chill", "tranquil",
            "soothing", "meditat", "quiet", "sleep", "dream", "soft", "zen", "nature", "meadow", "morning"
        )
    )

    private val GENRE_KEYWORDS = listOf(
        "lofi" to listOf("lofi", "lo-fi", "lo fi", "chillhop", "study (beats|music)", "coffee shop", "cafe\\b"),
        "dubstep" to listOf("dubstep", "wobble", "brostep", "bass drop", "skrillex", "riddim", "wub"),
        "rap" to listOf(
            "rap\\b", "rapper", "hip hop", "hip-hop", "hiphop", "boom bap", "boombap", "eminem", "snoop",
            "dr dre", "g-funk", "g funk", "west coast", "808", "urban", "street", "cypher", "mixtape", "bodega", "nwa", "trap", "drill"
        ),
        "synthwave" to listOf(
            "synthwave", "retrowave", "outrun", "80s", "eighties", "cyberpunk", "cyber", "neon", "sci-fi", "scifi",
            "science fiction", "spaceship", "spacecraft", "outer space", "galaxy", "interstellar", "futur", "robot",
            "android", "hacker", "arcade", "vaporwave", "alien"
        ),
        "edm" to listOf(
            "edm", "electronic", "house music", "deep house", "tech house", "techno", "trance",
            "dance music", "club", "rave", "dancefloor", "electro\\b", "dnb", "drum and bass", "drum n bass"
        ),
        "metal" to listOf("metal\\b", "heavy metal", "thrash", "shred", "metalcore", "headbang", "hardcore", "death metal", "black metal", "djent"),
        "rock" to listOf("rock\\b", "punk", "grunge", "riff", "stadium", "rocker", "ac/dc", "acdc", "power chord", "hard rock"),
        "funk" to listOf("funk", "funky", "disco", "groove", "groovy", "boogie", "slap bass", "70s", "seventies"),
        "jazz" to listOf("jazz", "jazzy", "swing\\b", "bebop", "lounge", "noir", "detective", "speakeasy", "saxophone", "sax\\b", "bossa", "big band", "smoky", "cocktail", "soul\\b", "soulful", "motown"),
        "reggae" to listOf("reggae", "ska\\b", "dub\\b", "caribbean", "tropical", "jamaica", "rasta", "calypso", "beach", "marley", "one drop", "one-drop"),
        "country" to listOf(
            "country\\b", "bluegrass", "western", "wild west", "saloon", "nashville", "honky", "honkytonk", "twang",
            "cowboy", "banjo", "fiddle", "appalachian", "flatpick", "hoedown", "breakdown", "rodeo", "morricone",
            "spaghetti", "outlaw", "gunslinger", "tumbleweed", "sheriff", "high noon", "desperado", "standoff", "old west"
        ),
        "folk" to listOf("folk\\b", "indie folk", "fun\\b", "lumineers", "mumford", "acoustic rock", "singalong", "stomp"),
        "pirate" to listOf("pirate", "sea shanty", "shanty", "sailing", "sail\\b", "ships?\\b", "nautical", "buccaneer", "ocean", "seafar", "maritime", "kraken", "high seas"),
        "ambient" to listOf("ambient", "drone", "soundscape", "atmospheric", "new age"),
        "classical" to listOf("classical", "baroque", "mozart", "bach\\b", "beethoven", "chopin", "symphon", "sonata", "minuet", "concerto", "harpsichord", "chamber", "string quartet", "vivaldi", "renaissance"),
        "middle_eastern" to listOf(
            "middle eastern", "middle-eastern", "middle_eastern", "egyptian", "egypt", "arabic", "arabian", "oriental",
            "maqam", "hijaz", "oud", "darbuka", "doumbek", "desert", "caravan", "pharaoh", "pyramid", "cairo", "nile",
            "orchestral", "orchestra", "cinematic", "film score", "movie score", "trailer", "grand\\b", "majestic", "soundtrack"
        )
    )

    private val SCENE_RX = SCENE_KEYWORDS.map { (name, kws) -> name to Regex("\\b(" + kws.joinToString("|") + ")") }
    private val GENRE_RX = GENRE_KEYWORDS.map { (name, kws) -> name to Regex("\\b(" + kws.joinToString("|") + ")") }
    private val SCENE_NAMES = SCENE_KEYWORDS.map { it.first }
    private val GENRE_NAMES = GENRE_KEYWORDS.map { it.first }

    private val DARK = Regex("\\b(spooky|gothic|dark|creepy|evil|sinister|ominous|haunt|horror)")
    private val BRIGHT = Regex("\\b(happy|cheerful|bright|heroic|joyful|upbeat)")
    private val FAST = Regex("\\b(fast|frantic|intense|heavy|furious|urgent|relentless)")
    private val SLOW = Regex("\\b(slow|chill|relax|soft|quiet|gentle|calm|ambient)")
    private val HEAVY_BASS = Regex("\\b(heavy bass|bassy|big bass|thumping|808)")
    private val BPM_RE = Regex("(\\d{2,3})\\s*bpm")
    private val KEY_RE = Regex("\\b([a-g])(#|b|sharp|flat)?\\s*(major|minor)")

    fun styleNames(): List<String> = SCENE_NAMES + GENRE_NAMES
    fun sceneNames(): List<String> = SCENE_NAMES
    fun genreNames(): List<String> = GENRE_NAMES

    fun normalizeGenre(raw: String): String = when (raw.lowercase().trim()) {
        "hiphop", "hip-hop", "hip hop", "trap", "boombap" -> "rap"
        "western", "bluegrass" -> "country"
        "orchestral", "orchestra", "egyptian", "arabic" -> "middle_eastern"
        "soul" -> "jazz"
        "dnb" -> "edm"
        else -> raw.lowercase().trim()
    }

    private fun firstMatch(rx: List<Pair<String, Regex>>, text: String): String? =
        rx.firstOrNull { it.second.containsMatchIn(text) }?.first

    private fun allMatches(rx: List<Pair<String, Regex>>, text: String): List<String> =
        rx.filter { it.second.containsMatchIn(text) }.map { it.first }

    private fun parseSpec(spec: String): Map<String, String> =
        spec.lines().mapNotNull { l ->
            val i = l.indexOf(':')
            if (i < 0) null else l.substring(0, i).trim().lowercase() to l.substring(i + 1).trim().lowercase()
        }.toMap()

    // ------------------------------------------------------------------ parameter building

    fun paramsForScenesAndGenres(
        scenes: List<String>,
        genres: List<String>,
        seed: Long = System.nanoTime(),
        targetBpm: Int? = null
    ): ComposeParams {
        val r = Random(seed xor 0x5DEECE66DL)

        val cleanScenes = scenes.map { it.lowercase().trim() }
            .filter { it in SCENE_PROFILES }
            .ifEmpty { listOf("combat") }
        val cleanGenres = genres.map { normalizeGenre(it) }
            .filter { it in GENRE_DEFS }
            .ifEmpty { listOf("rock") }

        val s1Name = cleanScenes[0]
        val s1 = SCENE_PROFILES.getValue(s1Name)
        val s2 = cleanScenes.getOrNull(1)?.let { SCENE_PROFILES[it] }

        val g1Name = cleanGenres[0]
        val g1 = GENRE_DEFS.getValue(g1Name)
        val g2 = cleanGenres.getOrNull(1)?.let { GENRE_DEFS[it] }

        // 1. Scene drives Tempo
        val bpmMin = if (s2 != null) (s1.bpmRange.first + s2.bpmRange.first) / 2 else s1.bpmRange.first
        val bpmMax = if (s2 != null) (s1.bpmRange.last + s2.bpmRange.last) / 2 else s1.bpmRange.last
        val bpm = targetBpm?.coerceIn(40, 220) ?: r.nextInt(bpmMin, bpmMax + 1)

        // 2. Scene drives Key, Scales, Progressions
        val rootPc = s1.preferredKeys[r.nextInt(s1.preferredKeys.size)]
        val scale = if (s2 != null && r.nextBoolean()) s2.scales[r.nextInt(s2.scales.size)] else s1.scales[r.nextInt(s1.scales.size)]
        val progA = s1.progA[r.nextInt(s1.progA.size)]
        val progB = (s2?.progB ?: s1.progB)[r.nextInt((s2?.progB ?: s1.progB).size)]
        val energy = if (s2 != null) (s1.energy + s2.energy) / 2f else s1.energy

        // 3. Genre mixing & primary roles
        val bassGenre = listOfNotNull(g1, g2).firstOrNull { it.primaryRole == ChannelRole.BASS } ?: g1
        val leadGenre = listOfNotNull(g1, g2).firstOrNull { it.primaryRole == ChannelRole.LEAD } ?: (if (g2 != null && g2 != bassGenre) g2 else g1)
        val harmGenre = listOfNotNull(g1, g2).firstOrNull { it.primaryRole == ChannelRole.HARMONY } ?: leadGenre
        val drumGenre = listOfNotNull(g1, g2).firstOrNull { it.primaryRole == ChannelRole.DRUMS } ?: (if (g2 != null && g2 != bassGenre) g2 else g1)

        val kit = drumGenre.kits[r.nextInt(drumGenre.kits.size)]
        val bassStyles = bassGenre.bassStyles.shuffled(r)
        val harmonyModes = harmGenre.harmonyModes.shuffled(r)

        val leadInst = leadGenre.leadInst
        val harmInst = harmGenre.harmInst
        val bassInst = bassGenre.bassInst

        val leadGate = leadGenre.leadGate
        val harmGate = harmGenre.harmGate
        val bassGate = bassGenre.bassGate

        val leadCeiling = minOf(g1.leadCeiling, g2?.leadCeiling ?: 96)

        // Pitch center and lead ceiling
        val isMetal = cleanGenres.contains("metal")
        val isRock = cleanGenres.contains("rock")
        val isRap = cleanGenres.contains("rap")
        val isEdm = cleanGenres.contains("edm")
        val leadCenter = when {
            isMetal -> 55
            isRock -> 60
            isRap -> 62
            isEdm -> 62
            else -> (70 + s1.centerOffset).coerceIn(52, 78)
        }

        // Mix directive
        val mix = when {
            isMetal -> "#mix drums=1.6 bass=1.1 lead=0.85 harm=0.9"
            isRap -> "#mix drums=1.4 bass=1.5 lead=0.75 harm=0.8"
            isEdm -> "#mix bass=1.4 drums=1.25"
            g1.mixDirective.isNotEmpty() -> g1.mixDirective
            g2?.mixDirective?.isNotEmpty() == true -> g2.mixDirective
            else -> ""
        }

        val styleLabel = if (cleanGenres.size > 1) "${cleanGenres[0]}_${cleanGenres[1]}" else cleanGenres[0]
        val sceneLabel = if (cleanScenes.size > 1) "${cleanScenes[0]}+${cleanScenes[1]}" else cleanScenes[0]

        return ComposeParams(
            style = styleLabel,
            bpm = bpm,
            rootPc = rootPc,
            scale = scale,
            energy = energy.coerceIn(0.1f, 1f),
            kit = kit,
            bassStyles = bassStyles,
            harmonyModes = harmonyModes,
            progA = progA,
            progB = progB,
            leadCenter = leadCenter,
            seed = seed,
            scene = sceneLabel,
            scenes = cleanScenes,
            genres = cleanGenres,
            mixDirective = mix,
            horrorMode = s1.horrorMode || (s2?.horrorMode == true),
            leadInst = leadInst,
            harmInst = harmInst,
            bassInst = bassInst,
            leadGate = leadGate,
            harmGate = harmGate,
            bassGate = bassGate,
            leadCeiling = leadCeiling
        )
    }

    fun buildPromptForRequest(userPrompt: String): String = SPEC_PROMPT

    fun getPresetMml(style: String, seed: Long = System.nanoTime(), targetBpm: Int? = null): String {
        var params = paramsForStyle(style, seed)
        if (targetBpm != null) params = params.copy(bpm = targetBpm.coerceIn(40, 220))
        return compose(params)
    }

    fun getPresetMml(scenes: List<String>, genres: List<String>, seed: Long = System.nanoTime(), targetBpm: Int? = null): String {
        val params = paramsForScenesAndGenres(scenes, genres, seed, targetBpm)
        return compose(params)
    }

    fun composeFromPrompt(prompt: String, spec: String = "", targetBpm: Int? = null): String =
        compose(paramsFromPrompt(prompt, spec, targetBpm = targetBpm))

    fun composeFromPromptWithTitle(prompt: String, spec: String = "", targetBpm: Int? = null): SongComposition {
        val params = paramsFromPrompt(prompt, spec, targetBpm = targetBpm)
        val mml = compose(params)
        val title = extractTitle(spec, prompt)
        return SongComposition(mml = mml, title = title)
    }

    fun paramsForStyle(style: String, seed: Long = System.nanoTime()): ComposeParams {
        val clean = style.lowercase().trim()
        val parts = clean.split("+", " ", "_").filter { it.isNotBlank() }
        val foundScenes = parts.filter { it in SCENE_PROFILES }
        val foundGenres = parts.map { normalizeGenre(it) }.filter { it in GENRE_DEFS }

        val scenes = if (foundScenes.isNotEmpty()) foundScenes else {
            val sMatch = SCENE_NAMES.firstOrNull { clean.contains(it) } ?: firstMatch(SCENE_RX, clean)
            if (sMatch != null) listOf(sMatch) else listOf("combat")
        }

        val genres = if (foundGenres.isNotEmpty()) foundGenres else {
            val gMatch = GENRE_NAMES.firstOrNull { clean.contains(it) } ?: firstMatch(GENRE_RX, clean)
            if (gMatch != null) listOf(gMatch) else listOf("rock")
        }

        return paramsForScenesAndGenres(scenes, genres, seed)
    }

    fun extractTitle(spec: String, prompt: String): String {
        val specMap = parseSpec(spec)
        val candidate = specMap["title"]?.trim('"', '\'', '.', '*', '#', ' ')
        if (!candidate.isNullOrBlank()) {
            val words = candidate.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.isNotEmpty()) {
                return words.take(4).joinToString(" ") { word ->
                    word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                }
            }
        }
        val stopWords = setOf(
            "a", "an", "the", "and", "or", "in", "on", "at", "to", "for", "with",
            "make", "compose", "create", "generate", "write", "play", "music", "song", "loop",
            "chiptune", "16-bit", "16bit", "8-bit", "8bit", "can", "you", "please", "some", "me", "track"
        )
        val cleanedWords = prompt.replace(Regex("[^a-zA-Z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() && it.lowercase() !in stopWords }

        val titleWords = if (cleanedWords.size >= 2) cleanedWords.take(4) else prompt.split(Regex("\\s+")).filter { it.isNotBlank() }.take(4)
        return if (titleWords.isNotEmpty()) {
            titleWords.joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            }
        } else {
            "Chiptune Track"
        }
    }

    fun paramsFromPrompt(
        prompt: String,
        spec: String = "",
        targetBpm: Int? = null,
        seed: Long = System.nanoTime()
    ): ComposeParams {
        val t = prompt.lowercase()
        val specMap = parseSpec(spec)
        val r = Random(seed)

        val scenes = mutableListOf<String>()
        val genres = mutableListOf<String>()

        // 1. LLM spec interpretation
        specMap["scenes"]?.split(",")?.forEach { s ->
            val clean = s.trim().lowercase()
            val match = SCENE_NAMES.firstOrNull { clean.contains(it) } ?: firstMatch(SCENE_RX, clean)
            if (match != null && match !in scenes) scenes.add(match)
        }
        if (scenes.isEmpty()) {
            specMap["style"]?.let { s ->
                val match = SCENE_NAMES.firstOrNull { s.contains(it) } ?: firstMatch(SCENE_RX, s)
                if (match != null) scenes.add(match)
            }
        }

        specMap["genres"]?.split(",")?.forEach { g ->
            val clean = normalizeGenre(g.trim())
            val match = GENRE_NAMES.firstOrNull { clean.contains(it) } ?: firstMatch(GENRE_RX, clean)
            if (match != null && match !in genres) genres.add(match)
        }
        if (genres.isEmpty()) {
            specMap["genre"]?.let { g ->
                val match = GENRE_NAMES.firstOrNull { g.contains(it) } ?: firstMatch(GENRE_RX, normalizeGenre(g))
                if (match != null) genres.add(match)
            }
        }

        // 2. Keyword matching from prompt
        if (scenes.isEmpty()) {
            val allS = allMatches(SCENE_RX, t)
            scenes.addAll(allS.take(2))
        }
        if (genres.isEmpty()) {
            val allG = allMatches(GENRE_RX, t)
            genres.addAll(allG.take(2))
        }

        // 3. Fallback: prompt MUST resolve to at least 1 scene and 1 genre
        if (scenes.isEmpty() && genres.isEmpty()) {
            scenes.add("combat")
            genres.add("rock")
        } else if (scenes.isEmpty()) {
            val inferred = when {
                DARK.containsMatchIn(t) -> "dungeon"
                BRIGHT.containsMatchIn(t) -> "adventure"
                genres.contains("metal") || genres.contains("rock") -> "combat"
                genres.contains("rap") || genres.contains("lofi") -> "town"
                genres.contains("middle_eastern") -> "mystery"
                genres.contains("country") -> "cozy"
                else -> "adventure"
            }
            scenes.add(inferred)
        } else if (genres.isEmpty()) {
            val inferred = when (scenes[0]) {
                "combat", "boss", "chase" -> "metal"
                "horror" -> "ambient"
                "tavern", "whimsical" -> "folk"
                "dungeon", "stealth" -> "ambient"
                "town", "cozy" -> "country"
                else -> "rock"
            }
            genres.add(inferred)
        }

        // Check explicit tempo overrides
        var finalBpm = targetBpm
        if (finalBpm == null) {
            BPM_RE.find(t)?.groupValues?.get(1)?.toIntOrNull()?.let { finalBpm = it }
            if (finalBpm == null) {
                specMap["tempo"]?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }?.let {
                    if (it in 40..220) finalBpm = it
                }
            }
        }

        var p = paramsForScenesAndGenres(scenes, genres, seed = seed, targetBpm = finalBpm)

        // Mood adjustments
        val moodText = specMap["mood"].orEmpty()
        val wantDark = moodText.contains("dark") || (DARK.containsMatchIn(t) && !BRIGHT.containsMatchIn(t))
        val wantBright = moodText.contains("bright") || (BRIGHT.containsMatchIn(t) && !DARK.containsMatchIn(t))
        if (wantDark && !wantBright && p.scale !in MINORISH) {
            p = p.copy(scale = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR)[r.nextInt(2)])
        } else if (wantBright && !wantDark && p.scale in MINORISH) {
            p = p.copy(scale = if (r.nextBoolean()) ScaleType.MAJOR else ScaleType.LYDIAN)
        }

        // Energy adjustments
        var energy = p.energy
        if (FAST.containsMatchIn(t)) { energy += 0.1f }
        if (SLOW.containsMatchIn(t)) { energy -= 0.15f }
        when {
            specMap["energy"]?.contains("high") == true -> energy = maxOf(energy + 0.2f, 0.75f).coerceAtMost(1f)
            specMap["energy"]?.contains("low") == true -> energy = minOf(energy - 0.2f, 0.40f).coerceAtLeast(0.1f)
            specMap["energy"]?.contains("medium") == true -> energy = 0.55f
        }

        // Key override
        KEY_RE.find(t)?.let { m ->
            val letter = m.groupValues[1][0]
            var pc = when (letter) { 'c' -> 0; 'd' -> 2; 'e' -> 4; 'f' -> 5; 'g' -> 7; 'a' -> 9; else -> 11 }
            when (m.groupValues[2]) { "#", "sharp" -> pc += 1; "b", "flat" -> pc -= 1 }
            p = p.copy(
                rootPc = Math.floorMod(pc, 12),
                scale = if (m.groupValues[3] == "major") ScaleType.MAJOR else ScaleType.MINOR
            )
        }

        return p.copy(energy = energy.coerceIn(0.1f, 1f))
    }

    // ------------------------------------------------------------------ composition

    fun compose(p: ComposeParams): String {
        if (p.horrorMode) {
            return composeHorror(p)
        }

        val gDef = GENRE_DEFS[p.genres.firstOrNull() ?: p.style] ?: GENRE_DEFS.getValue("rock")
        val r = Random(p.seed)
        val barSec = 240.0 / p.bpm
        val phrases = (45.0 / (barSec * 4.0)).roundToInt().coerceIn(4, 8)
        val layout: List<Sec> = when (phrases) {
            4 -> listOf(Sec.INTRO, Sec.A, Sec.B, Sec.A)
            5 -> listOf(Sec.INTRO, Sec.A, Sec.B, Sec.B, Sec.A)
            6 -> listOf(Sec.INTRO, Sec.A, Sec.A, Sec.B, Sec.B, Sec.A)
            7 -> listOf(Sec.INTRO, Sec.A, Sec.A, Sec.B, Sec.B, Sec.A, Sec.A)
            else -> listOf(Sec.INTRO, Sec.A, Sec.A, Sec.B, Sec.B, Sec.A, Sec.B, Sec.A)
        }
        val bars = layout.size * 4
        val steps = bars * 16

        val intervals = p.scale.intervals
        fun degPc(d: Int) = (p.rootPc + intervals[Math.floorMod(d, intervals.size)]) % 12
        fun chordPcs(d: Int) = listOf(degPc(d), degPc(d + 2), degPc(d + 4))
        fun nextAbove(m: Int, pc: Int): Int {
            val d = Math.floorMod(pc - m, 12)
            return m + (if (d == 0) 12 else d)
        }

        val scalePcs = intervals.map { (p.rootPc + it) % 12 }.toSet()

        val isMetal = p.genres.contains("metal") || p.style.contains("metal")
        val isRock = p.genres.contains("rock") || p.style.contains("rock")
        val isRap = p.genres.contains("rap") || p.style.contains("rap")
        val isEdm = p.genres.contains("edm") || p.style.contains("edm")
        val isCountry = p.genres.contains("country") || p.style.contains("country")
        val isMiddleEastern = p.genres.contains("middle_eastern") || p.style.contains("middle_eastern")

        val leadCeiling = when {
            isMetal -> 67 // Less high notes, strict cap at G4!
            isRock -> 72  // Less high notes, capped at C5!
            isRap -> 65   // F4 cap, low piano backing
            isEdm -> 70
            else -> p.leadCeiling
        }

        val ladder = ((p.leadCenter - 10)..(p.leadCenter + 14))
            .filter { it <= leadCeiling && it % 12 in scalePcs }
            .let { if (it.isEmpty()) intArrayOf(p.leadCenter.coerceAtMost(leadCeiling)) else it.toIntArray() }
        val centerIdx = ladder.indices.minByOrNull { abs(ladder[it] - p.leadCenter) } ?: (ladder.size / 2)

        fun snap(idx0: Int, chord: List<Int>, dir: Int): Int {
            val idx = idx0.coerceIn(0, ladder.lastIndex)
            for (off in listOf(0, dir, -dir, 2 * dir, -2 * dir)) {
                val j = idx + off
                if (j in ladder.indices && ladder[j] % 12 in chord) return j
            }
            return idx
        }

        fun pickRhythm(energy: Float, avoid: IntArray?): IntArray {
            val pool = when {
                isMetal || isRock -> ROCK_RHYTHMS
                isRap -> RAP_RHYTHMS
                isCountry -> COUNTRY_RHYTHMS
                isMiddleEastern -> MIDDLE_EASTERN_RHYTHMS
                p.genres.contains("jazz") -> JAZZ_RHYTHMS
                p.genres.contains("lofi") -> LOFI_RHYTHMS
                p.genres.contains("classical") -> CLASSICAL_RHYTHMS
                p.genres.contains("dubstep") -> DUBSTEP_RHYTHMS
                p.genres.contains("reggae") -> REGGAE_RHYTHMS
                p.genres.contains("folk") -> FOLK_RHYTHMS
                else -> RHYTHMS
            }
            val target = 2.5 + 5.5 * energy
            val w = pool.map { rh ->
                var x = exp(-abs(rh.count { it > 0 } - target) * 0.9)
                if (rh === avoid) x *= 0.05
                x
            }
            var roll = r.nextDouble() * w.sum()
            for (i in w.indices) {
                roll -= w[i]
                if (roll <= 0) return pool[i]
            }
            return pool.last()
        }

        val isPentatonicGenre = isRock || isMetal || isRap || isCountry || p.genres.contains("funk")
        val pentSet = if (p.scale in MINORISH) setOf(0, 2, 3, 4, 6) else setOf(0, 1, 2, 4, 5)

        fun genBar(
            rhythm: IntArray, chord: List<Int>, startIdx: Int, dir0: Int,
            cadence: Boolean, preferRoot: Boolean
        ): Pair<List<Ev>, Int> {
            val out = ArrayList<Ev>()
            var idx = startIdx.coerceIn(0, ladder.lastIndex)
            var dir = dir0
            var step = 0
            val lastOn = rhythm.indexOfLast { it > 0 }
            for ((ri, d) in rhythm.withIndex()) {
                if (d < 0) { step += -d; continue }
                val roll = r.nextFloat()
                val move = when {
                    roll < 0.50f -> 1
                    roll < 0.70f -> 2
                    roll < 0.80f -> 0
                    roll < 0.90f -> 3 + r.nextInt(2)
                    else -> -1
                }
                val d0 = dir
                var next = idx + move * d0
                if (next !in ladder.indices) {
                    next = (idx - move * d0).coerceIn(0, ladder.lastIndex)
                    dir = -d0
                } else if (move >= 3) {
                    dir = -d0
                } else if (r.nextFloat() < 0.18f) {
                    dir = -d0
                }
                if (isPentatonicGenre && Math.floorMod(next, 7) !in pentSet && r.nextFloat() < 0.80f) {
                    val cand = listOf(next + dir, next - dir, next + 1, next - 1)
                        .filter { it in ladder.indices && Math.floorMod(it, 7) in pentSet }
                        .minByOrNull { abs(it - next) }
                    if (cand != null) next = cand
                }
                val strong = step % 4 == 0
                val isLast = ri == lastOn
                if (isLast && cadence) {
                    val wantPc = if (preferRoot) chord[0] else chord[2]
                    val cand = ((next - 3)..(next + 3))
                        .filter { it in ladder.indices && ladder[it] % 12 == wantPc }
                        .minByOrNull { abs(it - next) }
                    next = cand ?: snap(next, chord, dir)
                } else if (strong && d >= 2) {
                    next = snap(next, chord, dir)
                }
                val vel = when {
                    step % 4 == 0 -> 13
                    step % 2 == 0 -> 11
                    else -> 9
                } + if (d >= 4) 1 else 0
                out.add(Ev(step, d, next, vel))
                idx = next
                step += d
            }
            return out to idx
        }

        // Riff selection from RiffLibrary
        val combinedTags = p.scenes + p.genres + listOf(p.style)
        val selectedLeadRiff = RiffLibrary.findRiffsFor(combinedTags, ChannelRole.LEAD).let {
            if (it.isNotEmpty() && r.nextFloat() < 0.75f) it[r.nextInt(it.size)] else null
        }

        fun genTheme(prog: List<Int>, startIdx: Int, energy: Float): Theme {
            val c = prog.map { chordPcs(it) }
            val r1 = pickRhythm(energy, null)
            val r2 = pickRhythm(energy, r1)
            val r3 = pickRhythm(energy, r2)

            val b1 = if (selectedLeadRiff != null) {
                val riffRoot = ladder[startIdx.coerceIn(0, ladder.lastIndex)]
                selectedLeadRiff.notes.filter { it.step < 16 }.map { rn ->
                    val targetMidi = (riffRoot + rn.semitoneOffset).coerceAtMost(leadCeiling)
                    val nearestIdx = ladder.indices.minByOrNull { abs(ladder[it] - targetMidi) } ?: startIdx
                    Ev(rn.step, rn.len, nearestIdx, rn.vel)
                }
            } else {
                genBar(r1, c[0], startIdx, 1, false, false).first
            }

            val e1 = b1.lastOrNull()?.idx ?: startIdx
            val (b2, e2) = genBar(r2, c[1], (e1 + 1).coerceIn(0, ladder.lastIndex), -1, false, false)
            val (a3, e3) = genBar(r2, c[2], (e2 + 2).coerceIn(0, ladder.lastIndex), 1, false, false)
            val (a4, _) = genBar(CADENCES[r.nextInt(CADENCES.size)], c[3], e3, -1, true, false)
            val (k3, k3e) = genBar(r3, c[2], (e2 - 1).coerceIn(0, ladder.lastIndex), -1, false, false)
            val (k4, _) = genBar(CADENCES[r.nextInt(CADENCES.size)], c[3], k3e, -1, true, true)
            return Theme(listOf(b1, b2, a3, a4), listOf(b1, b2, k3, k4))
        }

        val lead = Lane(steps)
        val harm = Lane(steps)
        val bass = Lane(steps)
        val dMask = IntArray(steps)
        val dVel = IntArray(steps)
        val leadBars = arrayOfNulls<List<Ev>>(bars)

        fun put(lane: Lane, step: Int, midi: Int, len: Int, vel: Int, detuneCents: Int = 0) {
            if (step < 0 || step >= lane.note.size) return
            lane.note[step] = midi
            lane.chord[step] = null
            lane.vel[step] = vel
            lane.detune[step] = detuneCents
            for (k in 1 until len) {
                val s = step + k
                if (s < lane.note.size) {
                    lane.note[s] = HOLD
                    lane.chord[s] = null
                } else break
            }
        }

        fun putChord(lane: Lane, step: Int, midis: List<Int>, len: Int, vel: Int, detuneCents: Int = 0) {
            if (step < 0 || step >= lane.note.size || midis.isEmpty()) return
            lane.note[step] = midis[0]
            lane.chord[step] = midis.toIntArray()
            lane.vel[step] = vel
            lane.detune[step] = detuneCents
            for (k in 1 until len) {
                val s = step + k
                if (s < lane.note.size) {
                    lane.note[s] = HOLD
                    lane.chord[s] = null
                } else break
            }
        }

        fun hit(step: Int, bit: Int, v: Int) {
            if (step < 0 || step >= steps) return
            dMask[step] = dMask[step] or bit
            dVel[step] = maxOf(dVel[step], v)
        }

        fun clearDrums(from: Int, to: Int) {
            for (s in from..to) if (s in 0 until steps) { dMask[s] = 0; dVel[s] = 0 }
        }

        val themeA = genTheme(p.progA, centerIdx, p.energy)
        val themeB = genTheme(
            p.progB,
            (centerIdx + 2).coerceAtMost(ladder.lastIndex),
            (p.energy + 0.1f).coerceAtMost(1f)
        )

        var aOcc = 0
        var bOcc = 0

        for ((pi, sec) in layout.withIndex()) {
            val isLast = pi == layout.lastIndex
            val occ = when (sec) {
                Sec.A -> aOcc++
                Sec.B -> bOcc++
                Sec.INTRO -> 0
            }
            val prog = when (sec) {
                Sec.B -> p.progB
                Sec.A -> if (occ % 2 == 1) {
                    p.progA.toMutableList().also { it[2] = (it[2] + listOf(2, 5)[r.nextInt(2)]) % 7 }
                } else {
                    p.progA
                }
                Sec.INTRO -> p.progA
            }
            val theme = if (sec == Sec.B) themeB else themeA
            val melody = if (occ % 2 == 0) theme.ante else theme.cons
            val leadScale = when (sec) {
                Sec.INTRO -> 0.65f
                Sec.A -> if (occ == 0) 0.9f else 1f
                Sec.B -> 1f
            }
            val quiet = if (sec == Sec.INTRO) 0.8f else 1f
            val nextProg = if (isLast) p.progA else if (layout[pi + 1] == Sec.B) p.progB else p.progA

            val bStyle = if (sec == Sec.B) p.bassStyles[minOf(1, p.bassStyles.lastIndex)] else p.bassStyles[0]
            val hMode = when (sec) {
                Sec.INTRO -> if (HarmonyMode.ARP in p.harmonyModes && !isMetal && !isRock) HarmonyMode.ARP else p.harmonyModes[r.nextInt(p.harmonyModes.size)]
                else -> p.harmonyModes[r.nextInt(p.harmonyModes.size)]
            }
            val kit = kitFor(p.kit, alt = sec == Sec.B || (p.energy > 0.8f && occ >= 1))

            var compRh = pickRhythm(p.energy * 0.7f, null)

            for (j in 0 until 4) {
                val bar = pi * 4 + j
                val base = bar * 16
                val chord = chordPcs(prog[j])
                val nextDeg = if (j < 3) prog[j + 1] else nextProg[0]

                // ---------- LEAD (main melody)
                val evs: List<Ev> = if (sec == Sec.INTRO) {
                    if (j >= 2) themeA.ante[j] else emptyList()
                } else melody[j]
                val scaled = evs.map { Ev(it.step, it.len, it.idx, (it.vel * leadScale).roundToInt().coerceIn(2, 15)) }
                leadBars[bar] = scaled
                for (ev in scaled) put(lead, base + ev.step, ladder[ev.idx], ev.len, ev.vel)

                // ---------- BASS
                val rootMidi = 36 + chord[0]
                val third = nextAbove(rootMidi, chord[1])
                val fifth = nextAbove(third, chord[2])
                fun toneMidi(code: Int) = when (code) {
                    0 -> rootMidi
                    1 -> third
                    2 -> fifth
                    else -> rootMidi + 12
                }
                for (bn in bassPattern(bStyle, r)) {
                    put(bass, base + bn.step, toneMidi(bn.tone), bn.len, (bn.vel * 0.72f * quiet).roundToInt().coerceIn(2, 12))
                }
                if (j == 3 && bStyle !in NO_APPROACH) {
                    val nextRoot = 36 + degPc(nextDeg)
                    val approach = if (nextRoot > rootMidi) nextRoot - 1 else nextRoot + 1
                    put(bass, base + 14, approach, 2, 8)
                }

                // ---------- HARMONY
                val isPowerChord = isMetal || isRock || p.harmInst == 8 || p.style in listOf("combat", "boss")
                val hBase = if (isPowerChord) 45 else (ladder[centerIdx] - 12).coerceIn(44, 60)
                val h0 = hBase + Math.floorMod(chord[0] - hBase, 12)
                val h3 = nextAbove(h0, chord[1])
                val h5 = nextAbove(h3, chord[2])

                val chordTones = if (isPowerChord) {
                    listOf(h0, h0 + 7, h0 + 12) // Low heavy power chords!
                } else {
                    listOf(h0, h3, h5)
                }

                val hv = if (sec == Sec.INTRO) 0.7f else 1f
                fun hvel(v: Int) = (v * hv).roundToInt().coerceIn(2, 15)

                if (j % 2 == 0) compRh = pickRhythm(p.energy * 0.7f, compRh)

                var mode = hMode
                if ((isMetal || isRock) && (mode == HarmonyMode.ARP || mode == HarmonyMode.THIRDS)) {
                    mode = HarmonyMode.POWER_RIFF
                }

                when (mode) {
                    HarmonyMode.POWER_RIFF -> {
                        val accentSteps = setOf(0, 3, 6, 8, 11, 14)
                        var s = 0
                        while (s < 16) {
                            if (s in accentSteps) {
                                putChord(harm, base + s, chordTones, 2, hvel(13))
                                s += 2
                            } else {
                                put(harm, base + s, chordTones[0], 1, hvel(8))
                                s += 1
                            }
                        }
                    }
                    HarmonyMode.STAB, HarmonyMode.G_FUNK_STAB -> {
                        for (s0 in listOf(0, 4, 8, 12)) {
                            putChord(harm, base + s0, chordTones, 2, hvel(if (s0 == 0 || s0 == 8) 11 else 9))
                        }
                    }
                    HarmonyMode.STRUM, HarmonyMode.TWANG_COMP -> {
                        put(harm, base, chordTones[0], 2, hvel(10))
                        putChord(harm, base + 4, chordTones, 3, hvel(9))
                        put(harm, base + 8, chordTones[1], 2, hvel(8))
                        putChord(harm, base + 12, chordTones, 3, hvel(10))
                    }
                    HarmonyMode.SUSTAIN, HarmonyMode.MIDDLE_EAST_DRONE -> {
                        putChord(harm, base, chordTones, 16, hvel(8))
                    }
                    HarmonyMode.COMP -> {
                        var step = 0
                        for (d in compRh) {
                            if (d < 0) { step += -d; continue }
                            putChord(harm, base + step, chordTones, d.coerceAtMost(4), hvel(9))
                            step += d
                        }
                    }
                    else -> {
                        putChord(harm, base, chordTones, 8, hvel(9))
                        putChord(harm, base + 8, chordTones, 8, hvel(9))
                    }
                }

                // ---------- DRUMS
                fun sv(v: Int) = (v * quiet).roundToInt().coerceIn(2, 15)
                val noSnare = sec == Sec.INTRO && j < 2
                for (s in 0 until 16) {
                    when (kit.k.getOrElse(s) { '.' }) {
                        'x' -> hit(base + s, B_KICK, sv(if (isMetal) 15 else 13))
                        'X' -> hit(base + s, B_KICK, sv(15))
                    }
                    if (!noSnare && kit.s.getOrElse(s) { '.' } == 'x') hit(base + s, B_SNARE, sv(if (isMetal) 14 else 12))
                    when (kit.h.getOrElse(s) { '.' }) {
                        'x' -> hit(base + s, B_HAT, sv(if (isMetal) 5 else 7)) // Softer hats in metal!
                        'X' -> hit(base + s, B_HAT, sv(if (isMetal) 7 else 10))
                    }
                }

                // Metal double kick support
                if (isMetal && j != 3) {
                    for (s in listOf(2, 6, 10, 14)) {
                        hit(base + s, B_KICK, sv(12))
                    }
                }

                if (j == 0 && (sec == Sec.B || (sec == Sec.A && occ > 0)) && p.kit != DrumKit.NONE) {
                    hit(base, B_CRASH, sv(if (isMetal) 12 else 14))
                }

                if (j == 3 && p.kit != DrumKit.NONE) {
                    clearDrums(base + 12, base + 15)
                    for (q in 0..3) hit(base + 12 + q, B_SNARE, sv(8 + 2 * q))
                }
            }
        }

        val leadInst = p.leadInst
        val harmInst = p.harmInst
        val bassInst = p.bassInst

        val swingToken = when {
            isRap || isCountry || p.genres.contains("jazz") || p.genres.contains("lofi") -> " sw52"
            p.genres.contains("reggae") || p.genres.contains("funk") -> " sw28"
            else -> ""
        }
        val label = if (p.scene.isNotEmpty()) "${p.style}+${p.scene}" else p.style
        val head = "// $label ${NOTE_NAMES[p.rootPc]} ${p.scale.name.lowercase()} ${p.bpm}bpm"
        val outLines = mutableListOf<String>()
        outLines.add(head)
        if (p.mixDirective.isNotEmpty()) {
            outLines.add(p.mixDirective)
        }
        outLines.add(emitPitched("A", "t${p.bpm}$swingToken l16 q${p.leadGate} @$leadInst", lead))
        outLines.add(emitPitched("B", "t${p.bpm}$swingToken l16 q${p.harmGate} @$harmInst", harm))
        outLines.add(emitPitched("C", "t${p.bpm}$swingToken l16 q${p.bassGate} @$bassInst", bass))
        outLines.add(emitDrums("D", "t${p.bpm}$swingToken l16", dMask, dVel))

        return outLines.joinToString("\n")
    }

    private fun composeHorror(p: ComposeParams): String {
        // Horror mode: Slow (42..56 bpm), off-key detuned piano, long rests, sub drone bass, no songs
        val bpm = p.bpm.coerceIn(40, 56)
        val r = Random(p.seed)
        val bars = 16
        val steps = bars * 16

        val lead = Lane(steps)
        val harm = Lane(steps)
        val bass = Lane(steps)
        val dMask = IntArray(steps)
        val dVel = IntArray(steps)

        val rootMidi = 48 + p.rootPc // C3 / root in low/mid register
        val dissonantIntervals = listOf(0, 1, 6, 11, 13, 18, -1, -6) // minor 2nd, tritone, maj 7th, b9

        fun put(lane: Lane, step: Int, midi: Int, len: Int, vel: Int, detuneCents: Int = 0) {
            if (step < 0 || step >= lane.note.size) return
            lane.note[step] = midi
            lane.chord[step] = null
            lane.vel[step] = vel
            lane.detune[step] = detuneCents
            for (k in 1 until len) {
                val s = step + k
                if (s < lane.note.size) {
                    lane.note[s] = HOLD
                    lane.chord[s] = null
                } else break
            }
        }

        // Single eerie piano notes separated by long pauses of 6..14 steps
        var cursor = 4
        while (cursor < steps - 8) {
            val interval = dissonantIntervals[r.nextInt(dissonantIntervals.size)]
            val noteMidi = rootMidi + interval + if (r.nextFloat() < 0.25f) 12 else 0
            val detune = listOf(-35, -22, 18, 25, 0)[r.nextInt(5)]
            val len = listOf(4, 6, 8)[r.nextInt(3)]
            val vel = r.nextInt(7, 11)

            put(lead, cursor, noteMidi, len, vel, detuneCents = detune)
            cursor += len + r.nextInt(8, 16) // Long terrifying rests
        }

        // Bass: deep sub drone (inst 6 sine or inst 5 triangle)
        for (bar in 0 until bars step 2) {
            val step = bar * 16
            val bassPitch = if (bar % 4 == 0) 36 + p.rootPc else 36 + p.rootPc + if (r.nextBoolean()) 1 else 6
            put(bass, step, bassPitch, 28, 8)
        }

        // Drums: faint heartbeat kick on beat 1 every 2 bars
        for (bar in 0 until bars step 2) {
            val step = bar * 16
            dMask[step] = B_KICK
            dVel[step] = 8
        }

        val head = "// horror+${p.style} ${NOTE_NAMES[p.rootPc]} phrygian ${bpm}bpm"
        return listOf(
            head,
            "#mix lead=0.85 harm=0.5 bass=1.0 drums=0.7",
            emitPitched("A", "t$bpm l16 q7 @9", lead),   // Felt piano
            emitPitched("B", "t$bpm l16 q8 @6", harm),   // Sine ambient
            emitPitched("C", "t$bpm l16 q8 @5", bass),   // Low triangle sub drone
            emitDrums("D", "t$bpm l16", dMask, dVel)
        ).joinToString("\n")
    }

    // ------------------------------------------------------------------ patterns

    private fun bassPattern(style: BassStyle, r: Random): List<BNote> = when (style) {
        BassStyle.DRIVING -> {
            val popStep = if (r.nextFloat() < 0.35f) listOf(6, 14)[r.nextInt(2)] else -1
            (0 until 16 step 2).map { s ->
                val tone = if (s == popStep) 3 else 0
                BNote(s, 2, tone, if (s == 0) 14 else if (s == 8) 12 else 10)
            }
        }
        BassStyle.ROLLING_16TH -> (0 until 16).map { s ->
            val tone = if (s % 4 == 0) 0 else if (s % 2 == 0) 3 else 0
            BNote(s, 1, tone, if (s % 4 == 0) 14 else if (s % 2 == 0) 11 else 9)
        }
        BassStyle.MIDDLE_EAST_DRONE -> listOf(
            BNote(0, 8, 0, 13),
            BNote(8, 4, 2, 11),
            BNote(12, 4, 0, 12)
        )
        BassStyle.OCTAVE_PUMP -> {
            val altPattern = r.nextFloat() < 0.25f
            (0 until 16 step 2).map { s ->
                val stepIdx = s / 2
                val tone = if (altPattern) {
                    when (stepIdx % 4) { 0 -> 0; 1 -> 3; 2 -> 2; else -> 3 }
                } else {
                    if (stepIdx % 2 == 1) 3 else 0
                }
                BNote(s, 2, tone, if (s == 0) 14 else 10)
            }
        }
        BassStyle.GALLOP -> listOf(0, 2, 3, 4, 6, 7, 8, 10, 11, 12, 14, 15).map { s ->
            BNote(s, 1, 0, if (s == 0) 14 else if (s == 8) 12 else if (s % 2 == 1) 8 else 10)
        }
        BassStyle.WALKING -> {
            val seq = listOf(listOf(0, 2, 1, 2), listOf(0, 1, 2, 1), listOf(0, 2, 3, 2))[r.nextInt(3)]
            listOf(0, 4, 8, 12).mapIndexed { i, s -> BNote(s, 4, seq[i], if (i == 0) 13 else 10) }
        }
        BassStyle.SPARSE -> when (r.nextInt(3)) {
            0 -> listOf(BNote(0, 10, 0, 12), BNote(10, 6, 2, 9))
            1 -> listOf(BNote(0, 6, 0, 12), BNote(8, 4, 2, 9), BNote(12, 4, 0, 10))
            else -> listOf(BNote(0, 16, 0, 11))
        }
        BassStyle.SYNCOPATED -> listOf(0 to 3, 3 to 3, 6 to 2, 8 to 3, 11 to 3, 14 to 2)
            .mapIndexed { i, (s, l) -> BNote(s, l, if (i == 2 || i == 5) 2 else 0, if (i == 0) 14 else 10) }
        BassStyle.ROOT_FIFTH -> listOf(BNote(0, 3, 0, 13), BNote(4, 3, 2, 10), BNote(8, 3, 0, 12), BNote(12, 3, 2, 10))
        BassStyle.SUB -> when (r.nextInt(3)) {
            0 -> listOf(BNote(0, 6, 0, 14), BNote(6, 2, 0, 9), BNote(10, 6, 0, 12))
            1 -> listOf(BNote(0, 10, 0, 14), BNote(10, 3, 2, 10), BNote(13, 3, 0, 11))
            else -> listOf(BNote(0, 4, 0, 14), BNote(6, 2, 3, 9), BNote(8, 8, 0, 12))
        }
        BassStyle.WOBBLE -> {
            val lfo = listOf(14, 9, 5, 9)
            when (r.nextInt(3)) {
                0 -> (0 until 16).map { s -> BNote(s, 1, 0, lfo[s % 4]) }
                1 -> (0 until 8).map { s -> BNote(s, 1, 0, lfo[s % 4]) } +
                    listOf(BNote(8, 4, 0, 13), BNote(12, 4, 3, 12))
                else -> listOf(BNote(0, 6, 0, 14)) +
                    (6 until 12).map { s -> BNote(s, 1, 0, lfo[s % 4]) } +
                    listOf(BNote(12, 4, 2, 12))
            }
        }
        BassStyle.FUNK -> listOf(
            BNote(0, 2, 0, 14), BNote(3, 1, 0, 9), BNote(4, 1, 3, 10), BNote(6, 2, 0, 11),
            BNote(10, 2, 0, 12), BNote(12, 1, 2, 9), BNote(14, 2, 3, 10)
        )
        BassStyle.HALVES -> listOf(BNote(0, 8, 0, 12), BNote(8, 8, 2, 10))
        BassStyle.ROOTS -> listOf(BNote(0, 6, 0, 13), BNote(6, 2, 2, 9), BNote(8, 4, 0, 12), BNote(12, 2, 3, 9), BNote(14, 2, 2, 9))
        BassStyle.OFFBEAT_PUMP -> listOf(2, 6, 10, 14).map { s -> BNote(s, 2, 0, 12) }
        BassStyle.POWER_BASS -> (0 until 16 step 2).map { s ->
            val tone = if (s == 0 || s == 8) 0 else if (s == 6 || s == 14) 2 else 0
            BNote(s, 2, tone, if (s % 4 == 0) 14 else 11)
        }
        BassStyle.COUNTRY_WALK -> listOf(
            BNote(0, 3, 0, 13), BNote(4, 3, 2, 11), BNote(8, 3, 0, 12), BNote(12, 2, 1, 10), BNote(14, 2, 2, 11)
        )
        BassStyle.ROOTS_REGGAE -> listOf(
            BNote(2, 3, 0, 14), BNote(6, 2, 2, 11), BNote(8, 4, 0, 13), BNote(13, 3, 3, 10)
        )
        BassStyle.G_FUNK_SUB -> listOf(
            BNote(0, 3, 0, 14), BNote(4, 2, 2, 10), BNote(7, 3, 3, 12), BNote(11, 2, 0, 11), BNote(14, 2, 2, 10)
        )
        BassStyle.WESTERN_BASS -> listOf(
            BNote(0, 5, 0, 14), BNote(6, 4, 2, 11), BNote(12, 4, 3, 12)
        )
    }

    private fun kitFor(kit: DrumKit, alt: Boolean): KitPattern = when (kit) {
        DrumKit.ROCK -> KitPattern("x...x...x..x....", "....x.......x...", if (alt) "XxxxXxxxXxxxXxxx" else "X.x.X.x.X.x.X.x.")
        DrumKit.DRIVE -> KitPattern("x..x..x.x..x..x.", "....x.......x...", if (alt) "XxxxXxxxXxxxXxxx" else "X.x.X.x.X.x.X.x.")
        DrumKit.FOUR_FLOOR -> KitPattern("x...x...x...x...", "....x.......x...", "..X...X...X...X.")
        DrumKit.HALF_TIME -> KitPattern("x.........x.....", "........x.......", "X...x...X...x...")
        DrumKit.POLKA -> KitPattern("x...x...x...x...", "..x...x...x...x.", "X.x.X.x.X.x.X.x.")
        DrumKit.SPARSE -> KitPattern("x...............", "........x.......", if (alt) "X...x...X...x..." else "................")
        DrumKit.FANFARE -> KitPattern("x..x..x.x..x..x.", "....x.......x..x", "X.x.X.x.X.x.X.x.")
        DrumKit.BOOM_BAP -> KitPattern("x...x.....x.....", "....x.......x...", if (alt) "X.xxX.xxX.xxX.xx" else "X.x.X.x.X.x.X.x.")
        DrumKit.TRAP -> KitPattern("x.....x...x.....", "........x.......", if (alt) "x.x.xxx.x.x.xxxx" else "x.x.x.x.x.x.x.x.")
        DrumKit.DUBSTEP -> KitPattern("x.........x.....", "........x.......", if (alt) "x.x.x.x.xxxxxxxx" else "..x...x...x...x.")
        DrumKit.DNB -> KitPattern("x.........x.....", "....x.......x...", if (alt) "XxxxXxxxXxxxXxxx" else "x.x.x.x.x.x.x.x.")
        DrumKit.METAL -> KitPattern(if (alt) "x.xxx.xxx.xxx.xx" else "x.x.x.x.x.x.x.x.", "....x.......x...", "x.x.x.x.x.x.x.x.")
        DrumKit.FUNK -> KitPattern("x..x......x.x...", "....x.......x..x", if (alt) "X.xxX.xxX.xxX.xx" else "x.x.x.x.x.x.x.x.")
        DrumKit.SOUL -> KitPattern("x.....x...x..x..", "....x.......x...", if (alt) "X.x.X.x.X.x.X.x." else "x.x.x.x.x.x.x.x.")
        DrumKit.JAZZ -> KitPattern("x.......x.......", "....x.......x...", if (alt) "x.x.x.x.x.x.x.x." else "x...x.x.x...x.x.")
        DrumKit.ONE_DROP -> KitPattern("........x.......", "........x.......", if (alt) "x.x.x.x.x.x.x.x." else "..x...x...x...x.")
        DrumKit.MARCH -> KitPattern("x...x...x...x...", if (alt) "x.x.xxx.x.x.xxx." else "..x...x...x...x.", "................")
        DrumKit.ORCHESTRA -> KitPattern(if (alt) "x.......x......." else "x...............", "................", "................")
        DrumKit.FOLK_STOMP -> KitPattern("x...x...x...x...", "....x.......x...", "X.X.X.X.X.X.X.X.")
        DrumKit.DARBUKA -> KitPattern("x.........x.....", "....x...x.....x.", "X.x.X.x.X.x.X.x.")
        DrumKit.NONE -> KitPattern("................", "................", "................")
    }

    // ------------------------------------------------------------------ MML emitting

    private val DUR = listOf(16 to "1", 12 to "2.", 8 to "2", 6 to "4.", 4 to "4", 3 to "8.", 2 to "8", 1 to "16")

    private fun durTokens(steps: Int): List<String> {
        var rem = steps
        val out = ArrayList<String>()
        while (rem > 0) {
            val (s, t) = DUR.first { it.first <= rem }
            out.add(t)
            rem -= s
        }
        return out
    }

    private fun emitPitched(prefix: String, header: String, lane: Lane): String {
        val sb = StringBuilder("$prefix: $header")
        var curOct = -1
        var curVel = -1
        var curDetune = 0
        var restRun = 0
        fun flushRest() {
            if (restRun > 0) {
                for (t in durTokens(restRun)) sb.append(" r").append(t)
                restRun = 0
            }
        }
        var i = 0
        val n = lane.note.size
        while (i < n) {
            val m = lane.note[i]
            val ch = lane.chord[i]
            val dt = lane.detune[i]
            if (m >= 0) {
                flushRest()
                var len = 1
                while (i + len < n && lane.note[i + len] == HOLD) len++
                val v = lane.vel[i].coerceIn(1, 15)
                if (v != curVel) { sb.append(" v").append(v); curVel = v }
                if (dt != curDetune) {
                    val sign = if (dt >= 0) "+$dt" else "$dt"
                    sb.append(" ~").append(sign)
                    curDetune = dt
                }
                val toks = durTokens(len)

                if (ch != null && ch.size > 1) {
                    val chordSb = StringBuilder("[")
                    for ((cIdx, noteMidi) in ch.withIndex()) {
                        val oct = noteMidi / 12 - 1
                        if (oct != curOct) {
                            if (cIdx > 0) chordSb.append(" ")
                            chordSb.append("o").append(oct)
                            curOct = oct
                        }
                        val name = NOTE_NAMES[noteMidi % 12]
                        if (chordSb.length > 1 && !chordSb.endsWith(" ") && !chordSb.endsWith("[")) chordSb.append(" ")
                        chordSb.append(name)
                    }
                    chordSb.append("]")
                    val chordStr = chordSb.toString()
                    for ((ti, t) in toks.withIndex()) {
                        sb.append(' ').append(chordStr).append(t)
                        if (ti < toks.lastIndex) sb.append('&')
                    }
                } else {
                    val oct = m / 12 - 1
                    if (oct != curOct) { sb.append(" o").append(oct); curOct = oct }
                    val name = NOTE_NAMES[m % 12]
                    for ((ti, t) in toks.withIndex()) {
                        sb.append(' ').append(name).append(t)
                        if (ti < toks.lastIndex) sb.append('&')
                    }
                }
                i += len
            } else if (m == REST) {
                restRun++
                i++
            } else {
                i++
            }
        }
        flushRest()
        return sb.toString()
    }

    private fun emitDrums(prefix: String, header: String, dMask: IntArray, dVel: IntArray): String {
        val sb = StringBuilder("$prefix: $header")
        var curVel = -1
        var restRun = 0
        fun flushRest() {
            if (restRun > 0) {
                for (t in durTokens(restRun)) sb.append(" r").append(t)
                restRun = 0
            }
        }
        for (i in dMask.indices) {
            val mask = dMask[i]
            if (mask == 0) {
                restRun++
            } else {
                flushRest()
                val v = dVel[i].coerceIn(1, 15)
                if (v != curVel) { sb.append(" v").append(v); curVel = v }
                val letters = StringBuilder()
                if ((mask and B_KICK) != 0) letters.append('k')
                if ((mask and B_SNARE) != 0) letters.append('s')
                if ((mask and B_HAT) != 0) letters.append('h')
                if ((mask and B_CRASH) != 0) letters.append('c')
                if ((mask and B_TOM_HI) != 0) letters.append('m')
                if ((mask and B_TOM_LO) != 0) letters.append('n')
                sb.append(' ').append(letters.toString()).append("16")
            }
        }
        flushRest()
        return sb.toString()
    }
}
