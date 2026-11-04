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
    LYDIAN(intArrayOf(0, 2, 4, 6, 7, 9, 11))
}

enum class DrumKit {
    ROCK, DRIVE, FOUR_FLOOR, HALF_TIME, POLKA, SPARSE, FANFARE,
    BOOM_BAP, TRAP, DUBSTEP, DNB, METAL, FUNK, SOUL, JAZZ, ONE_DROP, MARCH, ORCHESTRA, FOLK_STOMP, NONE
}
enum class BassStyle {
    DRIVING, OCTAVE_PUMP, GALLOP, WALKING, SPARSE, SYNCOPATED,
    ROOT_FIFTH, SUB, WOBBLE, FUNK, HALVES, ROOTS, OFFBEAT_PUMP,
    POWER_BASS, COUNTRY_WALK, ROOTS_REGGAE, G_FUNK_SUB, WESTERN_BASS
}
enum class HarmonyMode {
    ARP, OFFBEAT, THIRDS, SUSTAIN, ALBERTI, STRUM, STAB, COMP,
    POWER_RIFF, SKANK, WESTERN_STRUM, TWANG_COMP, G_FUNK_STAB, FOLK_STOMP_COMP,
    JAZZ_COMP, SOUL_COMP, LOFI_CHORDS, DUBSTEP_GROWLS, CLASSICAL_COUNTERPOINT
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
    val scene: String = ""           // set when a scene was blended onto a genre
)

private const val REST = -1
private const val HOLD = -2

internal enum class Sec { INTRO, A, B }
internal class Ev(val step: Int, val len: Int, val idx: Int, val vel: Int)
internal class Lane(size: Int) {
    val note = IntArray(size) { REST }
    val chord = Array<IntArray?>(size) { null }
    val vel = IntArray(size)
}
internal class BNote(val step: Int, val len: Int, val tone: Int, val vel: Int)
internal class Theme(val ante: List<List<Ev>>, val cons: List<List<Ev>>)
internal class KitPattern(val k: String, val s: String, val h: String)
internal class StyleDef(
    val bpm: IntRange,
    val scales: List<ScaleType>,
    val energy: Float,
    val kits: List<DrumKit>,
    val bass: List<BassStyle>,
    val harmony: List<HarmonyMode>,
    val progA: List<List<Int>>,
    val progB: List<List<Int>>,
    val center: Int,
    val genre: Boolean = false,       // true = a "sound" (genre), false = a "situation" (scene)
    val leadInst: Int = 1,            // @N instrument per channel (see MusicNotationParser)
    val harmInst: Int = 0,
    val bassInst: Int = 5,
    val leadGate: Int = 7,            // qN articulation per channel (8 = full length)
    val harmGate: Int = 6,
    val bassGate: Int = 6,
    val sevenths: Boolean = false
)

data class SongComposition(
    val mml: String,
    val title: String
)

/**
 * Builds a 4-channel MML song (A lead, B harmony, C bass, D drums) with real structure:
 * intro -> A theme (question / answer phrases) -> B contrast section -> A return,
 * with rests, fills, accents, crashes and per-section dynamics.
 */
object MusicComposer {

    const val SPEC_PROMPT = """You pick settings for a chiptune music generator. Reply with exactly these 6 lines and nothing else:
TITLE: a creative 2 to 4 word title for this track without quotes
STYLE: the scene, one of combat, boss, chase, stealth, dungeon, horror, mystery, sad, calm, cozy, tavern, town, adventure, victory, romance, whimsical
GENRE: the sound, one of lofi, trap, dubstep, dnb, hiphop, synthwave, edm, metal, rock, funk, soul, jazz, reggae, western, pirate, ambient, classical, orchestral, bluegrass, country, folk, or none
MOOD: dark or bright
TEMPO: a number from 60 to 175
ENERGY: low, medium or high"""

    private val NOTE_NAMES = arrayOf("c", "c#", "d", "d#", "e", "f", "f#", "g", "g#", "a", "a#", "b")

    private const val B_KICK = 1
    private const val B_SNARE = 2
    private const val B_HAT = 4
    private const val B_CRASH = 8
    private const val B_TOM_HI = 16
    private const val B_TOM_LO = 32

    // Each bar = 16 sixteenth-note steps. Positive = note length, negative = rest length.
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
    private val WESTERN_RHYTHMS = listOf(
        intArrayOf(6, 2, 4, 4),
        intArrayOf(3, 3, 2, 4, 4),
        intArrayOf(8, 4, 4),
        intArrayOf(4, 4, 4, 4),
        intArrayOf(12, -4),
        intArrayOf(2, 2, 4, 2, 2, 4),
        intArrayOf(3, 1, 2, 2, 4, 4)
    )
    private val COUNTRY_RHYTHMS = listOf(
        intArrayOf(4, 2, 2, 4, 4),
        intArrayOf(3, 1, 4, 2, 2, 4),
        intArrayOf(2, 2, 4, 4, 4),
        intArrayOf(4, 4, 2, 2, 4),
        intArrayOf(2, 1, 1, 4, 4, 4)
    )
    private val HIPHOP_RHYTHMS = listOf(
        intArrayOf(3, 1, 4, 3, 1, 4),
        intArrayOf(4, 2, 2, 4, -4),
        intArrayOf(6, 2, 4, 4),
        intArrayOf(2, 2, 4, 3, 1, 4),
        intArrayOf(4, -2, 2, 4, 4)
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
    private val COUNTRY_BALLAD_RHYTHMS = listOf(
        intArrayOf(4, 2, 2, 6, -2),
        intArrayOf(-2, 2, 4, 6, -2),
        intArrayOf(2, 2, 3, 1, 6, -2),
        intArrayOf(4, 4, 6, -2)
    )
    private val JAZZ_SOUL_RHYTHMS = listOf(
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

    private val CADENCES = listOf(
        intArrayOf(4, 4, 6, -2),
        intArrayOf(2, 2, 4, 8),
        intArrayOf(3, 1, 4, 6, -2),
        intArrayOf(4, 2, 2, 8)
    )

    private val STYLES: Map<String, StyleDef> = linkedMapOf(
        "combat" to StyleDef(
            bpm = 138..160,
            scales = listOf(ScaleType.MINOR, ScaleType.HARMONIC_MINOR, ScaleType.DORIAN),
            energy = 0.85f,
            kits = listOf(DrumKit.DRIVE, DrumKit.ROCK),
            bass = listOf(BassStyle.GALLOP, BassStyle.DRIVING, BassStyle.OCTAVE_PUMP),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.OFFBEAT, HarmonyMode.THIRDS, HarmonyMode.COMP),
            progA = listOf(listOf(0, 5, 2, 6), listOf(0, 6, 5, 6), listOf(0, 3, 5, 4), listOf(0, 0, 5, 6)),
            progB = listOf(listOf(5, 6, 0, 4), listOf(3, 6, 2, 5), listOf(3, 4, 5, 4)),
            center = 72,
            leadInst = 8, harmInst = 12, bassInst = 4
        ),
        "boss" to StyleDef(
            bpm = 150..172,
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            energy = 0.95f,
            kits = listOf(DrumKit.DRIVE, DrumKit.FOUR_FLOOR),
            bass = listOf(BassStyle.OCTAVE_PUMP, BassStyle.GALLOP),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.THIRDS, HarmonyMode.OFFBEAT, HarmonyMode.COMP),
            progA = listOf(listOf(0, 1, 0, 6), listOf(0, 5, 6, 1), listOf(0, 0, 1, 6)),
            progB = listOf(listOf(5, 6, 1, 0), listOf(3, 1, 5, 6)),
            center = 72,
            leadInst = 8, harmInst = 12, bassInst = 4
        ),
        "dungeon" to StyleDef(
            bpm = 62..82,
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.MINOR, ScaleType.DORIAN),
            energy = 0.3f,
            kits = listOf(DrumKit.SPARSE, DrumKit.HALF_TIME),
            bass = listOf(BassStyle.SPARSE, BassStyle.SYNCOPATED),
            harmony = listOf(HarmonyMode.SUSTAIN, HarmonyMode.ARP, HarmonyMode.COMP),
            progA = listOf(listOf(0, 3, 0, 5), listOf(0, 5, 3, 6), listOf(0, 0, 5, 4)),
            progB = listOf(listOf(3, 0, 5, 4), listOf(5, 6, 3, 0)),
            center = 67,
            leadInst = 10, harmInst = 12, bassInst = 5
        ),
        "tavern" to StyleDef(
            bpm = 108..128,
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN),
            energy = 0.6f,
            kits = listOf(DrumKit.POLKA, DrumKit.ROCK),
            bass = listOf(BassStyle.WALKING, BassStyle.DRIVING),
            harmony = listOf(HarmonyMode.OFFBEAT, HarmonyMode.THIRDS, HarmonyMode.ARP, HarmonyMode.COMP),
            progA = listOf(listOf(0, 3, 4, 0), listOf(0, 4, 5, 3), listOf(0, 0, 3, 4), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 3, 0, 4)),
            center = 72,
            leadInst = 10, harmInst = 11, bassInst = 5
        ),
        "victory" to StyleDef(
            bpm = 120..140,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            energy = 0.8f,
            kits = listOf(DrumKit.FANFARE, DrumKit.FOUR_FLOOR),
            bass = listOf(BassStyle.DRIVING, BassStyle.OCTAVE_PUMP, BassStyle.WALKING),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.THIRDS, HarmonyMode.COMP),
            progA = listOf(listOf(0, 4, 5, 3), listOf(0, 3, 4, 0), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 0), listOf(5, 3, 4, 0)),
            center = 74,
            leadInst = 12, harmInst = 9, bassInst = 5
        ),
        "calm" to StyleDef(
            bpm = 70..90,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN, ScaleType.DORIAN),
            energy = 0.25f,
            kits = listOf(DrumKit.SPARSE),
            bass = listOf(BassStyle.SPARSE, BassStyle.WALKING),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.SUSTAIN, HarmonyMode.COMP),
            progA = listOf(listOf(0, 3, 4, 3), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 4, 0, 0)),
            center = 72,
            leadInst = 10, harmInst = 11, bassInst = 5
        ),
        "mystery" to StyleDef(
            bpm = 80..100,
            scales = listOf(ScaleType.DORIAN, ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            energy = 0.4f,
            kits = listOf(DrumKit.HALF_TIME, DrumKit.SPARSE),
            bass = listOf(BassStyle.SPARSE, BassStyle.SYNCOPATED),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.SUSTAIN, HarmonyMode.COMP),
            progA = listOf(listOf(0, 3, 0, 6), listOf(0, 5, 0, 1)),
            progB = listOf(listOf(3, 6, 0, 0), listOf(5, 3, 6, 0)),
            center = 70,
            leadInst = 11, harmInst = 12, bassInst = 5
        ),
        "sad" to StyleDef(
            bpm = 60..78,
            scales = listOf(ScaleType.MINOR),
            energy = 0.2f,
            kits = listOf(DrumKit.SPARSE),
            bass = listOf(BassStyle.SPARSE),
            harmony = listOf(HarmonyMode.SUSTAIN, HarmonyMode.ARP, HarmonyMode.COMP),
            progA = listOf(listOf(0, 5, 2, 6), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 5, 6, 0)),
            center = 69,
            leadInst = 9, harmInst = 11, bassInst = 5,
            leadGate = 7, harmGate = 6, bassGate = 5
        ),

        // ================================================================== MORE SCENES

        "chase" to StyleDef(
            bpm = 150..175,
            scales = listOf(ScaleType.MINOR, ScaleType.DORIAN, ScaleType.HARMONIC_MINOR),
            energy = 0.9f,
            kits = listOf(DrumKit.DRIVE, DrumKit.FOUR_FLOOR),
            bass = listOf(BassStyle.GALLOP, BassStyle.DRIVING),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.OFFBEAT, HarmonyMode.COMP),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 6, 5, 6), listOf(0, 3, 6, 5)),
            progB = listOf(listOf(5, 6, 0, 0), listOf(3, 4, 0, 6)),
            center = 74,
            leadInst = 8, harmInst = 12, bassInst = 4
        ),
        "stealth" to StyleDef(
            bpm = 78..96,
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR, ScaleType.DORIAN),
            energy = 0.3f,
            kits = listOf(DrumKit.SPARSE, DrumKit.HALF_TIME),
            bass = listOf(BassStyle.SYNCOPATED, BassStyle.SPARSE),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.SUSTAIN, HarmonyMode.COMP),
            progA = listOf(listOf(0, 1, 0, 6), listOf(0, 3, 0, 1)),
            progB = listOf(listOf(5, 6, 0, 0), listOf(3, 6, 0, 1)),
            center = 66,
            leadInst = 0, harmInst = 11, leadGate = 5
        ),
        "horror" to StyleDef(
            bpm = 55..75,
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            energy = 0.25f,
            kits = listOf(DrumKit.SPARSE, DrumKit.NONE),
            bass = listOf(BassStyle.SPARSE),
            harmony = listOf(HarmonyMode.SUSTAIN, HarmonyMode.ARP, HarmonyMode.COMP),
            progA = listOf(listOf(0, 1, 0, 1), listOf(0, 1, 5, 1), listOf(0, 6, 1, 0)),
            progB = listOf(listOf(1, 0, 6, 0), listOf(3, 1, 0, 1)),
            center = 68,
            leadInst = 6, harmInst = 3
        ),
        "cozy" to StyleDef(
            bpm = 68..88,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN, ScaleType.MIXOLYDIAN),
            energy = 0.3f,
            kits = listOf(DrumKit.SPARSE),
            bass = listOf(BassStyle.WALKING, BassStyle.HALVES, BassStyle.SPARSE),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.SUSTAIN, HarmonyMode.ALBERTI, HarmonyMode.COMP),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 3, 0, 4), listOf(0, 2, 3, 4)),
            progB = listOf(listOf(3, 0, 4, 5), listOf(5, 3, 0, 4)),
            center = 72,
            leadInst = 10, harmInst = 11, bassInst = 5
        ),
        "town" to StyleDef(
            bpm = 100..120,
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN),
            energy = 0.5f,
            kits = listOf(DrumKit.POLKA, DrumKit.ROCK),
            bass = listOf(BassStyle.WALKING, BassStyle.ROOT_FIFTH),
            harmony = listOf(HarmonyMode.OFFBEAT, HarmonyMode.ARP, HarmonyMode.ALBERTI, HarmonyMode.COMP),
            progA = listOf(listOf(0, 3, 4, 0), listOf(0, 4, 3, 4), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 0, 4, 0), listOf(5, 3, 4, 0)),
            center = 74,
            leadInst = 9, harmInst = 11, bassInst = 5
        ),
        "adventure" to StyleDef(
            bpm = 112..136,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN, ScaleType.MIXOLYDIAN),
            energy = 0.65f,
            kits = listOf(DrumKit.DRIVE, DrumKit.FANFARE, DrumKit.ROCK),
            bass = listOf(BassStyle.DRIVING, BassStyle.WALKING, BassStyle.OCTAVE_PUMP),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.THIRDS, HarmonyMode.COMP),
            progA = listOf(listOf(0, 4, 5, 3), listOf(0, 3, 4, 0), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 5), listOf(5, 3, 4, 0)),
            center = 74,
            leadInst = 12, harmInst = 11, bassInst = 5
        ),
        "romance" to StyleDef(
            bpm = 66..84,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            energy = 0.25f,
            kits = listOf(DrumKit.SPARSE),
            bass = listOf(BassStyle.HALVES, BassStyle.SPARSE),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.ALBERTI, HarmonyMode.SUSTAIN, HarmonyMode.COMP),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 2, 3, 4), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(3, 4, 2, 5), listOf(5, 3, 0, 4)),
            center = 74,
            leadInst = 10, harmInst = 11, bassInst = 6
        ),
        "whimsical" to StyleDef(
            bpm = 118..142,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            energy = 0.55f,
            kits = listOf(DrumKit.POLKA, DrumKit.MARCH),
            bass = listOf(BassStyle.WALKING, BassStyle.ROOT_FIFTH),
            harmony = listOf(HarmonyMode.OFFBEAT, HarmonyMode.ARP, HarmonyMode.STAB, HarmonyMode.COMP),
            progA = listOf(listOf(0, 3, 0, 4), listOf(0, 5, 1, 4), listOf(0, 2, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 0), listOf(5, 1, 4, 0)),
            center = 78,
            leadInst = 10, harmInst = 9, bassInst = 5, leadGate = 6
        ),

        // ================================================================== GENRES (how it sounds)

        "lofi" to StyleDef(
            bpm = 70..82,
            scales = listOf(ScaleType.DORIAN, ScaleType.MAJOR, ScaleType.MIXOLYDIAN),
            energy = 0.25f,
            kits = listOf(DrumKit.BOOM_BAP, DrumKit.HALF_TIME),
            bass = listOf(BassStyle.SUB, BassStyle.SYNCOPATED),
            harmony = listOf(HarmonyMode.LOFI_CHORDS),
            progA = listOf(listOf(1, 4, 0, 5), listOf(0, 5, 1, 4), listOf(3, 2, 1, 0)),
            progB = listOf(listOf(3, 4, 2, 5), listOf(0, 3, 1, 4)),
            center = 70,
            genre = true, leadInst = 13, harmInst = 9, bassInst = 6, leadGate = 7, harmGate = 8,
            sevenths = true
        ),
        "trap" to StyleDef(
            bpm = 130..150,
            scales = listOf(ScaleType.MINOR, ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            energy = 0.6f,
            kits = listOf(DrumKit.TRAP),
            bass = listOf(BassStyle.SUB),
            harmony = listOf(HarmonyMode.STAB, HarmonyMode.SUSTAIN),
            progA = listOf(listOf(0, 0, 5, 6), listOf(0, 5, 0, 6), listOf(0, 3, 5, 6)),
            progB = listOf(listOf(5, 6, 0, 0), listOf(3, 5, 6, 0)),
            center = 70,
            genre = true, leadInst = 0, leadGate = 4
        ),
        "dubstep" to StyleDef(
            bpm = 140..142,
            scales = listOf(ScaleType.MINOR, ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR),
            energy = 0.9f,
            kits = listOf(DrumKit.DUBSTEP),
            bass = listOf(BassStyle.WOBBLE),
            harmony = listOf(HarmonyMode.DUBSTEP_GROWLS),
            progA = listOf(listOf(0, 0, 5, 6), listOf(0, 5, 0, 6), listOf(0, 6, 0, 5)),
            progB = listOf(listOf(0, 1, 0, 6), listOf(5, 6, 0, 0)),
            center = 72,
            genre = true, leadInst = 14, harmInst = 14, bassInst = 14, leadGate = 6
        ),
        "dnb" to StyleDef(
            bpm = 168..176,
            scales = listOf(ScaleType.MINOR, ScaleType.DORIAN, ScaleType.PHRYGIAN),
            energy = 0.85f,
            kits = listOf(DrumKit.DNB),
            bass = listOf(BassStyle.SYNCOPATED, BassStyle.SUB),
            harmony = listOf(HarmonyMode.STAB, HarmonyMode.SUSTAIN),
            progA = listOf(listOf(0, 5, 3, 4), listOf(0, 6, 5, 6)),
            progB = listOf(listOf(5, 3, 4, 0), listOf(3, 6, 0, 0)),
            center = 72,
            genre = true, bassInst = 4
        ),
        "hiphop" to StyleDef(
            bpm = 85..98,
            scales = listOf(ScaleType.MINOR, ScaleType.DORIAN, ScaleType.PHRYGIAN),
            energy = 0.6f,
            kits = listOf(DrumKit.BOOM_BAP),
            bass = listOf(BassStyle.G_FUNK_SUB, BassStyle.SUB, BassStyle.SYNCOPATED),
            harmony = listOf(HarmonyMode.G_FUNK_STAB, HarmonyMode.STAB),
            progA = listOf(listOf(0, 3, 0, 3), listOf(0, 4, 3, 4), listOf(1, 4, 0, 5), listOf(0, 6, 5, 6)),
            progB = listOf(listOf(3, 4, 0, 0), listOf(5, 6, 0, 0)),
            center = 79,
            genre = true, leadInst = 0, harmInst = 9, bassInst = 6, leadGate = 7, harmGate = 5, bassGate = 6,
            sevenths = true
        ),
        "synthwave" to StyleDef(
            bpm = 100..124,
            scales = listOf(ScaleType.MINOR, ScaleType.DORIAN),
            energy = 0.65f,
            kits = listOf(DrumKit.FOUR_FLOOR, DrumKit.DRIVE),
            bass = listOf(BassStyle.DRIVING, BassStyle.OCTAVE_PUMP),
            harmony = listOf(HarmonyMode.ARP, HarmonyMode.THIRDS),
            progA = listOf(listOf(0, 5, 2, 6), listOf(0, 6, 5, 6), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 5, 2, 6)),
            center = 74,
            genre = true, leadInst = 4, harmInst = 1, bassInst = 4
        ),
        "edm" to StyleDef(
            bpm = 124..132,
            scales = listOf(ScaleType.MINOR, ScaleType.MAJOR, ScaleType.DORIAN),
            energy = 0.8f,
            kits = listOf(DrumKit.FOUR_FLOOR),
            bass = listOf(BassStyle.OFFBEAT_PUMP, BassStyle.OCTAVE_PUMP),
            harmony = listOf(HarmonyMode.STAB, HarmonyMode.ARP, HarmonyMode.SUSTAIN),
            progA = listOf(listOf(0, 5, 3, 4), listOf(5, 3, 0, 4), listOf(0, 6, 5, 6)),
            progB = listOf(listOf(3, 4, 5, 0), listOf(3, 0, 4, 5)),
            center = 74,
            genre = true, leadInst = 4, harmInst = 1, bassInst = 4
        ),
        "metal" to StyleDef(
            bpm = 150..185,
            scales = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR, ScaleType.MINOR),
            energy = 0.95f,
            kits = listOf(DrumKit.METAL),
            bass = listOf(BassStyle.GALLOP, BassStyle.DRIVING),
            harmony = listOf(HarmonyMode.POWER_RIFF, HarmonyMode.THIRDS),
            progA = listOf(listOf(0, 1, 0, 6), listOf(0, 5, 6, 0), listOf(0, 0, 1, 6)),
            progB = listOf(listOf(5, 6, 0, 0), listOf(3, 1, 0, 6)),
            center = 69,
            genre = true, leadInst = 8, harmInst = 8, bassInst = 4, leadGate = 7, harmGate = 6
        ),
        "rock" to StyleDef(
            bpm = 115..140,
            scales = listOf(ScaleType.MIXOLYDIAN, ScaleType.MINOR, ScaleType.DORIAN),
            energy = 0.8f,
            kits = listOf(DrumKit.ROCK),
            bass = listOf(BassStyle.POWER_BASS, BassStyle.DRIVING, BassStyle.OCTAVE_PUMP),
            harmony = listOf(HarmonyMode.POWER_RIFF, HarmonyMode.STRUM),
            progA = listOf(listOf(0, 6, 3, 0), listOf(0, 3, 6, 3), listOf(0, 4, 3, 0)),
            progB = listOf(listOf(3, 6, 0, 0), listOf(6, 3, 4, 0)),
            center = 71,
            genre = true, leadInst = 8, harmInst = 8, bassInst = 4, leadGate = 7, harmGate = 6, bassGate = 6
        ),
        "funk" to StyleDef(
            bpm = 100..118,
            scales = listOf(ScaleType.DORIAN, ScaleType.MIXOLYDIAN, ScaleType.MINOR),
            energy = 0.7f,
            kits = listOf(DrumKit.FUNK),
            bass = listOf(BassStyle.FUNK),
            harmony = listOf(HarmonyMode.STAB, HarmonyMode.OFFBEAT),
            progA = listOf(listOf(0, 0, 3, 3), listOf(0, 3, 0, 3)),
            progB = listOf(listOf(3, 3, 0, 0), listOf(4, 3, 0, 0)),
            center = 70,
            genre = true, leadInst = 12, harmInst = 8, bassInst = 2,
            sevenths = true
        ),
        "soul" to StyleDef(
            bpm = 72..92,
            scales = listOf(ScaleType.MAJOR, ScaleType.DORIAN, ScaleType.MIXOLYDIAN),
            energy = 0.45f,
            kits = listOf(DrumKit.SOUL),
            bass = listOf(BassStyle.WALKING, BassStyle.SYNCOPATED, BassStyle.ROOTS),
            harmony = listOf(HarmonyMode.SOUL_COMP, HarmonyMode.STAB),
            progA = listOf(listOf(0, 5, 1, 4), listOf(0, 2, 3, 4), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 2, 5), listOf(1, 4, 0, 5)),
            center = 72,
            genre = true, leadInst = 15, harmInst = 13, bassInst = 5,
            sevenths = true
        ),
        "jazz" to StyleDef(
            bpm = 98..126,
            scales = listOf(ScaleType.DORIAN, ScaleType.MIXOLYDIAN, ScaleType.MAJOR, ScaleType.MINOR),
            energy = 0.45f,
            kits = listOf(DrumKit.JAZZ),
            bass = listOf(BassStyle.WALKING),
            harmony = listOf(HarmonyMode.JAZZ_COMP),
            progA = listOf(listOf(1, 4, 0, 5), listOf(0, 5, 1, 4), listOf(1, 4, 0, 0)),
            progB = listOf(listOf(3, 2, 1, 4), listOf(5, 1, 4, 0)),
            center = 72,
            genre = true, leadInst = 10, harmInst = 13, bassInst = 5,
            sevenths = true
        ),
        "reggae" to StyleDef(
            bpm = 72..84,
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN, ScaleType.DORIAN),
            energy = 0.45f,
            kits = listOf(DrumKit.ONE_DROP),
            bass = listOf(BassStyle.ROOTS_REGGAE, BassStyle.ROOTS),
            harmony = listOf(HarmonyMode.SKANK),
            progA = listOf(listOf(0, 3, 4, 3), listOf(0, 4, 0, 3), listOf(0, 6, 5, 6), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 0), listOf(5, 3, 0, 4)),
            center = 72,
            genre = true, leadInst = 15, harmInst = 15, bassInst = 6, harmGate = 3
        ),
        "western" to StyleDef(
            bpm = 78..100,
            scales = listOf(ScaleType.MINOR, ScaleType.HARMONIC_MINOR, ScaleType.DORIAN),
            energy = 0.45f,
            kits = listOf(DrumKit.MARCH, DrumKit.SPARSE),
            bass = listOf(BassStyle.WESTERN_BASS, BassStyle.ROOT_FIFTH),
            harmony = listOf(HarmonyMode.WESTERN_STRUM, HarmonyMode.TWANG_COMP),
            progA = listOf(listOf(0, 5, 6, 7), listOf(0, 6, 5, 6), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(5, 6, 0, 7), listOf(3, 5, 6, 0)),
            center = 74,
            genre = true, leadInst = 7, harmInst = 11, bassInst = 5, leadGate = 8, harmGate = 7, bassGate = 6
        ),
        "bluegrass" to StyleDef(
            bpm = 136..160,
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN, ScaleType.DORIAN),
            energy = 0.85f,
            kits = listOf(DrumKit.POLKA, DrumKit.SPARSE),
            bass = listOf(BassStyle.ROOT_FIFTH, BassStyle.WALKING),
            harmony = listOf(HarmonyMode.TWANG_COMP, HarmonyMode.STRUM),
            progA = listOf(listOf(0, 3, 0, 4), listOf(0, 0, 3, 4), listOf(0, 4, 3, 0), listOf(0, 3, 4, 0)),
            progB = listOf(listOf(3, 0, 4, 0), listOf(3, 3, 0, 4), listOf(4, 3, 0, 0)),
            center = 74,
            genre = true, leadInst = 11, harmInst = 11, bassInst = 5,
            leadGate = 6, harmGate = 5, bassGate = 5
        ),
        "country" to StyleDef(
            bpm = 96..118,
            scales = listOf(ScaleType.MAJOR, ScaleType.MIXOLYDIAN),
            energy = 0.65f,
            kits = listOf(DrumKit.ROCK, DrumKit.DRIVE),
            bass = listOf(BassStyle.COUNTRY_WALK, BassStyle.ROOT_FIFTH),
            harmony = listOf(HarmonyMode.TWANG_COMP, HarmonyMode.STRUM),
            progA = listOf(listOf(0, 4, 5, 3), listOf(0, 3, 4, 0), listOf(0, 4, 3, 4), listOf(0, 3, 5, 4)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 4, 0, 4), listOf(5, 4, 3, 0)),
            center = 72,
            genre = true, leadInst = 7, harmInst = 11, bassInst = 5, leadGate = 7, harmGate = 6, bassGate = 6
        ),
        "folk" to StyleDef(
            bpm = 104..126,
            scales = listOf(ScaleType.MAJOR, ScaleType.LYDIAN),
            energy = 0.70f,
            kits = listOf(DrumKit.FOLK_STOMP),
            bass = listOf(BassStyle.DRIVING, BassStyle.WALKING),
            harmony = listOf(HarmonyMode.FOLK_STOMP_COMP, HarmonyMode.STRUM),
            progA = listOf(listOf(0, 4, 5, 3), listOf(0, 3, 0, 4), listOf(0, 5, 3, 4)),
            progB = listOf(listOf(3, 4, 0, 5), listOf(5, 3, 4, 0)),
            center = 74,
            genre = true, leadInst = 11, harmInst = 11, bassInst = 5, leadGate = 7, harmGate = 6, bassGate = 6
        ),
        "pirate" to StyleDef(
            bpm = 110..140,
            scales = listOf(ScaleType.DORIAN, ScaleType.MIXOLYDIAN, ScaleType.MINOR),
            energy = 0.65f,
            kits = listOf(DrumKit.POLKA, DrumKit.MARCH),
            bass = listOf(BassStyle.ROOT_FIFTH, BassStyle.DRIVING),
            harmony = listOf(HarmonyMode.OFFBEAT, HarmonyMode.STRUM),
            progA = listOf(listOf(0, 6, 5, 6), listOf(0, 6, 0, 6), listOf(0, 3, 0, 4)),
            progB = listOf(listOf(3, 0, 6, 0), listOf(5, 6, 0, 0)),
            center = 72,
            genre = true, leadInst = 7, harmInst = 10, bassInst = 5
        ),
        "ambient" to StyleDef(
            bpm = 60..78,
            scales = listOf(ScaleType.LYDIAN, ScaleType.MAJOR, ScaleType.DORIAN, ScaleType.MIXOLYDIAN),
            energy = 0.12f,
            kits = listOf(DrumKit.NONE),
            bass = listOf(BassStyle.SPARSE),
            harmony = listOf(HarmonyMode.SUSTAIN, HarmonyMode.ARP),
            progA = listOf(listOf(0, 3, 0, 4), listOf(0, 5, 3, 0)),
            progB = listOf(listOf(3, 0, 5, 4), listOf(5, 3, 4, 0)),
            center = 76,
            genre = true, leadInst = 6, harmInst = 6
        ),
        "classical" to StyleDef(
            bpm = 92..118,
            scales = listOf(ScaleType.MAJOR, ScaleType.HARMONIC_MINOR, ScaleType.MAJOR),
            energy = 0.4f,
            kits = listOf(DrumKit.ORCHESTRA, DrumKit.NONE),
            bass = listOf(BassStyle.HALVES, BassStyle.WALKING),
            harmony = listOf(HarmonyMode.ALBERTI, HarmonyMode.CLASSICAL_COUNTERPOINT),
            progA = listOf(listOf(0, 3, 4, 0), listOf(0, 4, 5, 3), listOf(0, 5, 3, 4), listOf(0, 1, 4, 0)),
            progB = listOf(listOf(5, 3, 4, 0), listOf(3, 0, 4, 0), listOf(1, 4, 0, 5)),
            center = 76,
            genre = true, leadInst = 10, harmInst = 9, bassInst = 5,
            leadGate = 7, harmGate = 6, bassGate = 5
        ),
        "orchestral" to StyleDef(
            bpm = 100..132,
            scales = listOf(ScaleType.MINOR, ScaleType.HARMONIC_MINOR, ScaleType.DORIAN),
            energy = 0.75f,
            kits = listOf(DrumKit.ORCHESTRA, DrumKit.MARCH),
            bass = listOf(BassStyle.OCTAVE_PUMP, BassStyle.HALVES, BassStyle.DRIVING),
            harmony = listOf(HarmonyMode.SUSTAIN, HarmonyMode.THIRDS),
            progA = listOf(listOf(0, 5, 2, 6), listOf(0, 6, 5, 6), listOf(0, 3, 6, 2)),
            progB = listOf(listOf(5, 3, 0, 4), listOf(3, 6, 2, 5)),
            center = 72,
            genre = true, leadInst = 12, harmInst = 11, bassInst = 5
        )
    )

    private val MINORISH = setOf(ScaleType.MINOR, ScaleType.DORIAN, ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR)
    private val QUIET_KITS = setOf(
        DrumKit.SPARSE, DrumKit.HALF_TIME, DrumKit.TRAP, DrumKit.DUBSTEP,
        DrumKit.ONE_DROP, DrumKit.ORCHESTRA, DrumKit.NONE
    )
    private val NO_APPROACH = setOf(BassStyle.SPARSE, BassStyle.WOBBLE, BassStyle.SUB)

    // ------------------------------------------------------------------ keywords
    // Order matters: the first match in each list wins. A prompt can match one SCENE and one GENRE;
    // when it matches both ("fight scene in nyc") the two are blended.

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
        "tavern" to listOf("tavern", "inn\\b", "pub\\b", "bar\\b", "drinking", "jig\\b", "folk", "festive", "dance\\b", "dancing", "ale\\b", "bard", "cantina", "feast", "hearty"),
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
        "trap" to listOf("trap (beat|music|rap)", "drill\\b", "808", "atlanta", "mumble rap"),
        "dubstep" to listOf("dubstep", "wobble", "brostep", "bass drop", "skrillex", "riddim", "wub"),
        "dnb" to listOf("drum and bass", "drum n bass", "drum & bass", "dnb", "d&b", "breakbeat", "neurofunk"),
        "synthwave" to listOf(
            "synthwave", "retrowave", "outrun", "80s", "eighties", "cyberpunk", "cyber", "neon", "sci-fi", "scifi",
            "science fiction", "spaceship", "spacecraft", "outer space", "galaxy", "interstellar", "futur", "robot",
            "android", "hacker", "arcade", "vaporwave", "alien"
        ),
        "hiphop" to listOf(
            "hip hop", "hip-hop", "hiphop", "rap\\b", "rapper", "boom bap", "boombap", "nyc", "new york", "brooklyn",
            "bronx", "harlem", "manhattan", "urban", "graffiti", "street", "cypher", "old school", "gangster", "mixtape", "bodega", "nwa", "snoop", "g-funk", "g funk", "west coast"
        ),
        "edm" to listOf("edm", "electronic", "house music", "deep house", "tech house", "techno", "trance", "dance music", "club", "rave", "dancefloor", "electro\\b"),
        "metal" to listOf("metal\\b", "heavy metal", "thrash", "shred", "metalcore", "headbang", "hardcore", "death metal", "black metal", "djent"),
        "rock" to listOf("rock\\b", "punk", "grunge", "riff", "stadium", "rocker", "ac/dc", "acdc", "power chord", "hard rock"),
        "funk" to listOf("funk", "funky", "disco", "groove", "groovy", "boogie", "slap bass", "70s", "seventies"),
        "soul" to listOf("soul\\b", "soulful", "motown", "r&b", "rnb", "r and b", "gospel", "blues", "neo soul", "smooth"),
        "jazz" to listOf("jazz", "jazzy", "swing\\b", "bebop", "lounge", "noir", "detective", "speakeasy", "saxophone", "sax\\b", "bossa", "big band", "smoky", "cocktail"),
        "reggae" to listOf("reggae", "ska\\b", "dub\\b", "caribbean", "tropical", "jamaica", "rasta", "calypso", "beach", "marley", "one drop", "one-drop"),
        "western" to listOf(
            "western", "wild west", "spaghetti", "saloon", "frontier", "outlaw", "gunslinger", "tumbleweed",
            "sheriff", "high noon", "desperado", "morricone", "standoff", "old west", "showdown", "good bad ugly"
        ),
        "bluegrass" to listOf("bluegrass", "banjo", "fiddle", "picker", "mountain", "appalachian", "flatpick", "hoedown", "breakdown"),
        "country" to listOf("country\\b", "nashville", "honky", "honkytonk", "rodeo", "twang", "cowboy song", "country rock", "country pop", "toby keith"),
        "folk" to listOf("folk\\b", "indie folk", "fun\\b", "lumineers", "mumford", "acoustic rock", "singalong", "stomp"),
        "pirate" to listOf("pirate", "sea shanty", "shanty", "sailing", "sail\\b", "ships?\\b", "nautical", "buccaneer", "ocean", "seafar", "maritime", "kraken", "high seas"),
        "ambient" to listOf("ambient", "drone", "soundscape", "atmospheric", "new age"),
        "classical" to listOf("classical", "baroque", "mozart", "bach\\b", "beethoven", "chopin", "symphon", "sonata", "minuet", "concerto", "harpsichord", "chamber", "string quartet", "vivaldi", "renaissance"),
        "orchestral" to listOf("orchestra", "cinematic", "epic", "hollywood", "film score", "movie score", "trailer", "grand\\b", "majestic", "soundtrack")
    )

    private val SCENE_RX = SCENE_KEYWORDS.map { (name, kws) -> name to Regex("\\b(" + kws.joinToString("|") + ")") }
    private val GENRE_RX = GENRE_KEYWORDS.map { (name, kws) -> name to Regex("\\b(" + kws.joinToString("|") + ")") }
    private val SCENE_NAMES = SCENE_KEYWORDS.map { it.first }
    private val GENRE_NAMES = GENRE_KEYWORDS.map { it.first }

    private val DARK = Regex("\\b(spooky|gothic|dark|creepy|evil|sinister|ominous|haunt)")
    private val BRIGHT = Regex("\\b(happy|cheerful|bright|heroic|joyful|upbeat)")
    private val FAST = Regex("\\b(fast|frantic|intense|heavy|furious|urgent|relentless)")
    private val SLOW = Regex("\\b(slow|chill|relax|soft|quiet|gentle|calm|ambient)")
    private val HEAVY_BASS = Regex("\\b(heavy bass|bassy|big bass|thumping)")
    private val BPM_RE = Regex("(\\d{2,3})\\s*bpm")
    private val KEY_RE = Regex("\\b([a-g])(#|b|sharp|flat)?\\s*(major|minor)")

    // ------------------------------------------------------------------ parameter building

    fun styleNames(): List<String> = STYLES.keys.toList()
    fun sceneNames(): List<String> = SCENE_NAMES
    fun genreNames(): List<String> = GENRE_NAMES

    private val NEXT_MINOR = mapOf(
        0 to listOf(3, 5, 6, 4, 2, 1),
        1 to listOf(4, 6, 0),
        2 to listOf(5, 3, 6),
        3 to listOf(0, 6, 4, 5),
        4 to listOf(0, 5, 2),
        5 to listOf(3, 6, 2, 4),
        6 to listOf(0, 2, 5, 4)
    )
    private val NEXT_MAJOR = mapOf(
        0 to listOf(3, 4, 5, 1, 2),
        1 to listOf(4, 6, 3),
        2 to listOf(5, 3, 1),
        3 to listOf(4, 0, 1, 5),
        4 to listOf(0, 5, 3),
        5 to listOf(3, 1, 4, 2),
        6 to listOf(0, 2, 5)
    )

    private fun genProg(r: Random, scale: ScaleType, start: Int): List<Int> {
        val table = if (scale in MINORISH) NEXT_MINOR else NEXT_MAJOR
        val out = mutableListOf(start)
        while (out.size < 4) {
            val opts = table.getValue(out.last()).filter { it != out.last() }
            out.add(opts[(r.nextFloat() * r.nextFloat() * opts.size).toInt()])  // earlier options likelier
        }
        return out
    }

    fun paramsForStyle(style: String, seed: Long = System.nanoTime()): ComposeParams {
        val key = style.lowercase().trim().let { if (STYLES.containsKey(it)) it else "combat" }
        val def = STYLES.getValue(key)
        val r = Random(seed xor 0x5DEECE66DL)
        val scale = def.scales[r.nextInt(def.scales.size)]
        val progA = if (r.nextFloat() < 0.6f) genProg(r, scale, 0) else def.progA[r.nextInt(def.progA.size)]
        val progB = if (r.nextFloat() < 0.6f) genProg(r, scale, listOf(3, 5, 1, 4)[r.nextInt(4)]) else def.progB[r.nextInt(def.progB.size)]
        return ComposeParams(
            style = key,
            bpm = r.nextInt(def.bpm.first, def.bpm.last + 1),
            rootPc = r.nextInt(12),
            scale = scale,
            energy = def.energy,
            kit = def.kits[r.nextInt(def.kits.size)],
            bassStyles = def.bass.shuffled(r),
            harmonyModes = def.harmony.shuffled(r),
            progA = progA,
            progB = progB,
            leadCenter = def.center,
            seed = seed
        )
    }

    private fun firstMatch(rx: List<Pair<String, Regex>>, text: String): String? =
        rx.firstOrNull { it.second.containsMatchIn(text) }?.first

    private fun parseSpec(spec: String): Map<String, String> =
        spec.lines().mapNotNull { l ->
            val i = l.indexOf(':')
            if (i < 0) null else l.substring(0, i).trim().lowercase() to l.substring(i + 1).trim().lowercase()
        }.toMap()

    /**
     * Genre supplies the SOUND (drums, bass, harmony, instruments, tempo range).
     * Scene supplies the SITUATION: pushes energy and tempo, can flip the key colour dark/bright,
     * and lends its chord progression to the B section so the song has the scene's character.
     */
    private fun blend(p: ComposeParams, g: StyleDef, sName: String, s: StyleDef, r: Random): ComposeParams {
        var scale = p.scale
        val sDark = s.scales.all { it in MINORISH }
        val sBright = s.scales.none { it in MINORISH }
        if (sDark && scale !in MINORISH) {
            scale = s.scales[r.nextInt(s.scales.size)]
        } else if (sBright && scale in MINORISH) {
            scale = s.scales[r.nextInt(s.scales.size)]
        }
        val bpm = (p.bpm * (1.0 + (s.energy - g.energy) * 0.25)).roundToInt()
        val energy = (g.energy + s.energy) / 2f + if (s.energy >= 0.7f) 0.1f else 0f
        return p.copy(
            scale = scale,
            bpm = bpm,
            energy = energy.coerceIn(0.1f, 1f),
            progB = s.progB[r.nextInt(s.progB.size)],
            scene = sName
        )
    }

    /** Extracts a concise 2 to 4 word title from the LLM spec, or derives one from prompt keywords. */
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

    /** Free text (and optional LLM spec lines) -> parameters. When spec is present, LLM choices take precedence. */
    fun paramsFromPrompt(
        prompt: String,
        spec: String = "",
        targetBpm: Int? = null,
        seed: Long = System.nanoTime()
    ): ComposeParams {
        val t = prompt.lowercase()
        val specMap = parseSpec(spec)
        val r = Random(seed)

        // LLM interpretation takes priority when spec is supplied
        val llmStyle = specMap["style"]?.let { s -> SCENE_NAMES.firstOrNull { s.contains(it) } ?: firstMatch(SCENE_RX, s) }
        val llmGenre = specMap["genre"]?.let { g ->
            if (g.contains("none")) null else (GENRE_NAMES.firstOrNull { g.contains(it) } ?: firstMatch(GENRE_RX, g))
        }

        val sceneName: String? = llmStyle ?: firstMatch(SCENE_RX, t)
        val genreName: String? = llmGenre ?: firstMatch(GENRE_RX, t)
        val baseName = genreName ?: sceneName ?: "combat"
        val def = STYLES.getValue(baseName)
        var p = paramsForStyle(baseName, seed)
        if (genreName != null && sceneName != null && sceneName != genreName) {
            p = blend(p, def, sceneName, STYLES.getValue(sceneName), r)
        }

        // Mood
        val moodText = specMap["mood"].orEmpty()
        val wantDark = moodText.contains("dark") || (DARK.containsMatchIn(t) && !BRIGHT.containsMatchIn(t))
        val wantBright = moodText.contains("bright") || (BRIGHT.containsMatchIn(t) && !DARK.containsMatchIn(t))
        if (wantDark && !wantBright && p.scale !in MINORISH) {
            p = p.copy(scale = listOf(ScaleType.PHRYGIAN, ScaleType.HARMONIC_MINOR)[r.nextInt(2)])
        } else if (wantBright && !wantDark && p.scale in MINORISH) {
            p = p.copy(scale = if (r.nextBoolean()) ScaleType.MAJOR else ScaleType.LYDIAN)
        }

        // Tempo & energy
        var bpm = p.bpm
        var energy = p.energy
        if (targetBpm != null) {
            bpm = targetBpm
        } else {
            var explicitBpm = false
            BPM_RE.find(t)?.groupValues?.get(1)?.toIntOrNull()?.let { bpm = it; explicitBpm = true }
            if (!explicitBpm) {
                // If LLM specified a tempo, prioritize it
                val llmTempo = specMap["tempo"]?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }
                if (llmTempo != null && llmTempo in 50..220) {
                    bpm = llmTempo
                }
            }
            if (FAST.containsMatchIn(t)) { bpm += 14; energy += 0.1f }
            if (SLOW.containsMatchIn(t)) { bpm -= 15; energy -= 0.2f }
        }
        when {
            specMap["energy"]?.contains("high") == true -> energy = maxOf(energy + 0.2f, 0.75f).coerceAtMost(1f)
            specMap["energy"]?.contains("low") == true -> energy = minOf(energy - 0.2f, 0.40f).coerceAtLeast(0.1f)
            specMap["energy"]?.contains("medium") == true -> energy = 0.55f
        }

        // Key
        KEY_RE.find(t)?.let { m ->
            val letter = m.groupValues[1][0]
            var pc = when (letter) { 'c' -> 0; 'd' -> 2; 'e' -> 4; 'f' -> 5; 'g' -> 7; 'a' -> 9; else -> 11 }
            when (m.groupValues[2]) { "#", "sharp" -> pc += 1; "b", "flat" -> pc -= 1 }
            p = p.copy(
                rootPc = Math.floorMod(pc, 12),
                scale = if (m.groupValues[3] == "major") ScaleType.MAJOR else ScaleType.MINOR
            )
        }

        if (HEAVY_BASS.containsMatchIn(t) && p.style != "dubstep" && p.style != "trap") {
            p = p.copy(bassStyles = listOf(BassStyle.OCTAVE_PUMP) + p.bassStyles.filter { it != BassStyle.OCTAVE_PUMP })
        }

        return p.copy(bpm = bpm.coerceIn(50, 220), energy = energy.coerceIn(0.1f, 1f))
    }

    // ------------------------------------------------------------------ composition

    fun compose(p: ComposeParams): String {
        val def = STYLES[p.style] ?: STYLES.getValue("combat")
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
        fun degPc(d: Int) = (p.rootPc + intervals[Math.floorMod(d, 7)]) % 12
        fun chordPcs(d: Int) = listOf(degPc(d), degPc(d + 2), degPc(d + 4))
        fun nextAbove(m: Int, pc: Int): Int {
            val d = Math.floorMod(pc - m, 12)
            return m + (if (d == 0) 12 else d)
        }

        val scalePcs = intervals.map { (p.rootPc + it) % 12 }.toSet()
        val ladder = ((p.leadCenter - 10)..(p.leadCenter + 14)).filter { it % 12 in scalePcs }.toIntArray()
        val centerIdx = ladder.indices.minByOrNull { abs(ladder[it] - p.leadCenter) } ?: (ladder.size / 2)

        fun snap(idx0: Int, chord: List<Int>, dir: Int): Int {
            val idx = idx0.coerceIn(0, ladder.lastIndex)
            for (off in listOf(0, dir, -dir, 2 * dir, -2 * dir)) {
                val j = idx + off
                if (j in ladder.indices && ladder[j] % 12 in chord) return j
            }
            return idx
        }

        fun pickRhythm(energy: Float, avoid: IntArray?, style: String = p.style): IntArray {
            val pool = when (style.lowercase()) {
                "rock", "metal" -> ROCK_RHYTHMS
                "western" -> WESTERN_RHYTHMS
                "country", "bluegrass" -> COUNTRY_BALLAD_RHYTHMS
                "jazz", "soul" -> JAZZ_SOUL_RHYTHMS
                "lofi" -> LOFI_RHYTHMS
                "classical", "orchestral" -> CLASSICAL_RHYTHMS
                "dubstep" -> DUBSTEP_RHYTHMS
                "hiphop", "trap" -> HIPHOP_RHYTHMS
                "reggae" -> REGGAE_RHYTHMS
                "folk" -> FOLK_RHYTHMS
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

        val isPentatonicGenre = p.style in listOf("rock", "metal", "funk", "soul", "blues", "hiphop", "country", "western", "bluegrass", "folk")
        val pentSet = if (p.scale in MINORISH) setOf(0, 2, 3, 4, 6) else setOf(0, 1, 2, 4, 5)

        /** Walks the scale along a rhythm; strong/long notes snap to chord tones, last note of a cadence lands home. */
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

        /** 8-bar theme: bars 1-2 are a motif + variation, bar 3 varies, bar 4 cadences (question, then answer). */
        fun genTheme(prog: List<Int>, startIdx: Int, energy: Float): Theme {
            val c = prog.map { chordPcs(it) }
            val r1 = pickRhythm(energy, null)
            val r2 = pickRhythm(energy, r1)
            val r3 = pickRhythm(energy, r2)
            val (b1, e1) = genBar(r1, c[0], startIdx, 1, false, false)

            // Motif variation mode for bar 2
            val motifMode = r.nextInt(4)
            val shift = listOf(-2, -1, 1, 2)[r.nextInt(4)]
            val pivot = b1.firstOrNull()?.idx ?: startIdx
            val b2 = when (motifMode) {
                1 -> {
                    // Melodic Inversion: intervals mirrored around the pivot
                    b1.map { ev ->
                        val diff = ev.idx - pivot
                        var ni = (pivot - diff + shift).coerceIn(0, ladder.lastIndex)
                        if (ev.step % 4 == 0 && ev.len >= 2) ni = snap(ni, c[1], 1)
                        Ev(ev.step, ev.len, ni, ev.vel)
                    }
                }
                2 -> {
                    // Octave displacement / leap
                    val octShift = if (energy > 0.6f) 3 else -3
                    b1.map { ev ->
                        var ni = (ev.idx + octShift).coerceIn(0, ladder.lastIndex)
                        if (ev.step % 4 == 0 && ev.len >= 2) ni = snap(ni, c[1], 1)
                        Ev(ev.step, ev.len, ni, ev.vel)
                    }
                }
                3 -> {
                    // Rhythmic variation: answering contour
                    val (gen, _) = genBar(r2, c[1], (e1 + shift).coerceIn(0, ladder.lastIndex), if (r.nextBoolean()) 1 else -1, false, false)
                    gen
                }
                else -> {
                    // Sequence (parallel transposition)
                    b1.map { ev ->
                        var ni = (ev.idx + shift).coerceIn(0, ladder.lastIndex)
                        if (ev.step % 4 == 0 && ev.len >= 2) ni = snap(ni, c[1], 1)
                        Ev(ev.step, ev.len, ni, ev.vel)
                    }
                }
            }
            val e2 = b2.lastOrNull()?.idx ?: e1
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

        fun put(lane: Lane, step: Int, midi: Int, len: Int, vel: Int) {
            if (step < 0 || step >= lane.note.size) return
            lane.note[step] = midi
            lane.chord[step] = null
            lane.vel[step] = vel
            for (k in 1 until len) {
                val s = step + k
                if (s < lane.note.size) {
                    lane.note[s] = HOLD
                    lane.chord[s] = null
                } else break
            }
        }

        fun putChord(lane: Lane, step: Int, midis: List<Int>, len: Int, vel: Int) {
            if (step < 0 || step >= lane.note.size || midis.isEmpty()) return
            lane.note[step] = midis[0]
            lane.chord[step] = midis.toIntArray()
            lane.vel[step] = vel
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
            (centerIdx + 3).coerceAtMost(ladder.lastIndex - 3),
            (p.energy + 0.1f).coerceAtMost(1f)
        )

        var aOcc = 0
        var bOcc = 0
        val arpMasks = listOf(
            "x.x.x.x.x.x.x.x.",
            "xxxxxxxxxxxxxxxx",
            "x.xx.xx.x.xx.xx.",
            "xxx.xxx.xxx.xxx.",
            "x..x..x.x..x..x.",
            "xx.xx.xx.xx.xx.x",
            "x.xxx.xxx.xxx.xx"
        )
        val arpPats = listOf(
            listOf(0, 1, 2, 1),
            listOf(0, 1, 2, 3),
            listOf(0, 2, 1, 3),
            listOf(3, 2, 1, 0),
            listOf(0, 2, 1, 2),
            listOf(0, 1, 0, 2),
            listOf(2, 1, 0, 1),
            listOf(0, 3, 2, 1)
        )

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
                Sec.INTRO -> if (HarmonyMode.ARP in p.harmonyModes) HarmonyMode.ARP else p.harmonyModes[r.nextInt(p.harmonyModes.size)]
                else -> p.harmonyModes[r.nextInt(p.harmonyModes.size)]
            }
            val sevenths = def.sevenths || r.nextFloat() < 0.25f
            val e2 = p.energy + if (sec == Sec.B) 0.15f else 0f
            val arpMask = when {
                e2 < 0.4f -> listOf(arpMasks[0], arpMasks[4])[r.nextInt(2)]
                e2 < 0.7f -> listOf(arpMasks[0], arpMasks[2], arpMasks[4], arpMasks[5])[r.nextInt(4)]
                else -> listOf(arpMasks[1], arpMasks[3], arpMasks[5], arpMasks[6])[r.nextInt(4)]
            }
            val arpPat = arpPats[r.nextInt(arpPats.size)]
            val kit = kitFor(p.kit, alt = sec == Sec.B || (p.energy > 0.8f && occ >= 1))

            var compRh = pickRhythm(p.energy * 0.7f, null)
            val compOrder = listOf(listOf(0, 2, 1, 2), listOf(1, 2, 1, 0), listOf(2, 1, 0, 1), listOf(0, 1, 2, 3))[r.nextInt(4)]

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
                    put(bass, base + bn.step, toneMidi(bn.tone), bn.len, (bn.vel * 0.70f * quiet).roundToInt().coerceIn(2, 11))
                }
                if (j == 3 && bStyle !in NO_APPROACH) {
                    val nextRoot = 36 + degPc(nextDeg)
                    val approach = if (nextRoot > rootMidi) nextRoot - 1 else nextRoot + 1
                    put(bass, base + 14, approach, 2, 8)
                }

                // ---------- HARMONY
                val hBase = if (def.harmInst == 8 || p.style in listOf("metal", "rock", "combat", "boss")) 48 else p.leadCenter - 12
                val h0 = hBase + Math.floorMod(chord[0] - hBase, 12)
                val h3 = nextAbove(h0, chord[1])
                val h5 = nextAbove(h3, chord[2])
                val h7 = nextAbove(h5, degPc(prog[j] + 6))
                val h9 = nextAbove(h5, degPc(prog[j] + 1))
                val inversion = if (r.nextFloat() < 0.35f) r.nextInt(1, 3) else 0
                val useNinth = r.nextFloat() < 0.20f && (def.sevenths || p.energy < 0.6f)
                val tones = when (inversion) {
                    1 -> listOf(h3, h5, h0 + 12, if (useNinth) h9 else if (sevenths) h7 else h3 + 12)
                    2 -> listOf(h5, h0 + 12, h3 + 12, if (useNinth) h9 else if (sevenths) h7 else h5 + 12)
                    else -> listOf(h0, h3, h5, if (useNinth) h9 else if (sevenths) h7 else h0 + 12)
                }
                val hv = if (sec == Sec.INTRO) 0.7f else 1f
                fun hvel(v: Int) = (v * hv).roundToInt().coerceIn(2, 15)

                if (j % 2 == 0) compRh = pickRhythm(p.energy * 0.7f, compRh)

                var mode = hMode
                if (mode == HarmonyMode.THIRDS && scaled.isEmpty()) mode = HarmonyMode.SUSTAIN
                val isPowerChord = def.harmInst == 8 || p.style in listOf("metal", "rock", "combat", "boss")
                val chordTones = if (isPowerChord) {
                    listOf(tones[0], tones[0] + 7, tones[0] + 12)
                } else {
                    listOf(tones[0], tones[1], tones[2])
                }

                when (mode) {
                    HarmonyMode.COMP -> {
                        var step = 0; var k = 0
                        for (d in compRh) {
                            if (d < 0) { step += -d; continue }
                            if (step % 4 == 0 || k % 2 == 0) {
                                putChord(harm, base + step, chordTones, d.coerceAtMost(4), hvel(if (step % 4 == 0) 10 else 8))
                            } else {
                                put(harm, base + step, tones[compOrder[k % 4]], d.coerceAtMost(4), hvel(if (step % 4 == 0) 10 else 8))
                            }
                            step += d; k++
                        }
                    }
                    HarmonyMode.ARP -> {
                        var k = 0
                        for (s in 0 until 16) {
                            if (arpMask[s] != 'x') continue
                            val len = if (s + 1 < 16 && arpMask[s + 1] == 'x') 1 else 2
                            val tone = tones[arpPat[k % arpPat.size]]
                            put(harm, base + s, tone, len, hvel(if (s % 4 == 0) 9 else 7))
                            k++
                        }
                    }
                    HarmonyMode.OFFBEAT -> {
                        val order = listOf(1, 2, 1, 3)
                        for ((k, s) in listOf(2, 6, 10, 14).withIndex()) {
                            put(harm, base + s, tones[order[k]], 2, hvel(9))
                        }
                    }
                    HarmonyMode.THIRDS -> {
                        for (ev in scaled) {
                            val hi = (ev.idx - 2).coerceAtLeast(0)
                            put(harm, base + ev.step, ladder[hi], ev.len, (ev.vel - 2).coerceIn(2, 15))
                        }
                    }
                    HarmonyMode.SUSTAIN -> {
                        if (j % 2 == 0) {
                            putChord(harm, base, chordTones, 12, hvel(8))
                        } else {
                            putChord(harm, base, chordTones, 6, hvel(7))
                            putChord(harm, base + 8, chordTones, 6, hvel(7))
                        }
                    }
                    HarmonyMode.ALBERTI -> {
                        // classical broken chord: root - fifth - third - fifth in eighth notes
                        val pat = listOf(0, 2, 1, 2)
                        for (k in 0 until 8) {
                            put(harm, base + k * 2, tones[pat[k % 4]], 2, hvel(if (k % 4 == 0) 9 else 7))
                        }
                    }
                    HarmonyMode.STRUM -> {
                        // quick rolled "chick" on beats 2 and 4 landing on full chord
                        for (s0 in listOf(4, 12)) {
                            put(harm, base + s0, tones[0], 1, hvel(10))
                            put(harm, base + s0 + 1, tones[1], 1, hvel(8))
                            putChord(harm, base + s0 + 2, chordTones, 2, hvel(9))
                        }
                    }
                    HarmonyMode.STAB -> {
                        // short syncopated chord hits: power chords for guitars, triad stabs for piano/brass/EP
                        val steps = listOf(0, 3, 6, 10)
                        val lens = listOf(2, 2, 3, 2)
                        for ((k, s0) in steps.withIndex()) {
                            putChord(harm, base + s0, chordTones, lens[k], hvel(if (k == 0) 10 else 8))
                        }
                    }
                    HarmonyMode.POWER_RIFF -> {
                        val accentSteps = setOf(0, 3, 6, 8, 11, 14)
                        var s = 0
                        while (s < 16) {
                            if (s in accentSteps) {
                                putChord(harm, base + s, chordTones, 2, hvel(13))
                                s += 2
                            } else {
                                put(harm, base + s, tones[0], 1, hvel(8))
                                s += 1
                            }
                        }
                    }
                    HarmonyMode.SKANK -> {
                        for (s0 in listOf(4, 12)) {
                            putChord(harm, base + s0, chordTones, 1, hvel(11))
                        }
                    }
                    HarmonyMode.WESTERN_STRUM -> {
                        putChord(harm, base, chordTones, 4, hvel(10))
                        putChord(harm, base + 6, chordTones, 2, hvel(8))
                        putChord(harm, base + 10, chordTones, 4, hvel(11))
                    }
                    HarmonyMode.TWANG_COMP -> {
                        put(harm, base, tones[0], 2, hvel(10))
                        putChord(harm, base + 3, chordTones, 2, hvel(9))
                        put(harm, base + 6, tones[2], 2, hvel(8))
                        putChord(harm, base + 8, chordTones, 3, hvel(10))
                        putChord(harm, base + 12, chordTones, 2, hvel(9))
                    }
                    HarmonyMode.G_FUNK_STAB -> {
                        for (s0 in listOf(2, 6, 10, 14)) {
                            putChord(harm, base + s0, tones.take(3), 2, hvel(9))
                        }
                    }
                    HarmonyMode.FOLK_STOMP_COMP -> {
                        for (s0 in listOf(0, 4, 8, 12)) {
                            putChord(harm, base + s0, chordTones, 3, hvel(if (s0 == 0 || s0 == 8) 11 else 9))
                        }
                    }
                    HarmonyMode.JAZZ_COMP -> {
                        for (s0 in listOf(0, 6, 10, 14)) {
                            putChord(harm, base + s0, tones.take(4), 2, hvel(if (s0 == 0) 10 else 8))
                        }
                    }
                    HarmonyMode.SOUL_COMP -> {
                        for (s0 in listOf(0, 4, 7, 10, 12)) {
                            putChord(harm, base + s0, tones.take(4), 2, hvel(if (s0 == 0 || s0 == 10) 10 else 8))
                        }
                    }
                    HarmonyMode.LOFI_CHORDS -> {
                        putChord(harm, base, tones.take(4), 6, hvel(9))
                        putChord(harm, base + 7, tones.take(4), 5, hvel(8))
                    }
                    HarmonyMode.DUBSTEP_GROWLS -> {
                        for (s0 in listOf(0, 3, 6, 10, 12, 14)) {
                            putChord(harm, base + s0, chordTones, 2, hvel(13))
                        }
                    }
                    HarmonyMode.CLASSICAL_COUNTERPOINT -> {
                        val pat = listOf(0, 1, 2, 1)
                        for (k in 0 until 4) {
                            put(harm, base + k * 4, tones[pat[k % 4]], 3, hvel(if (k == 0) 10 else 8))
                        }
                    }
                }

                // ---------- DRUMS
                fun sv(v: Int) = (v * quiet).roundToInt().coerceIn(2, 15)
                val noSnare = sec == Sec.INTRO && j < 2
                for (s in 0 until 16) {
                    when (kit.k.getOrElse(s) { '.' }) {
                        'x' -> hit(base + s, B_KICK, sv(13))
                        'X' -> hit(base + s, B_KICK, sv(15))
                    }
                    if (!noSnare && kit.s.getOrElse(s) { '.' } == 'x') hit(base + s, B_SNARE, sv(12))
                    when (kit.h.getOrElse(s) { '.' }) {
                        'x' -> hit(base + s, B_HAT, sv(7))
                        'X' -> hit(base + s, B_HAT, sv(10))
                    }
                }
                if (j == 0 && (sec == Sec.B || (sec == Sec.A && occ > 0)) && p.kit != DrumKit.NONE) {
                    hit(base, B_CRASH, sv(14))
                } else if (j == 0 && sec == Sec.A && occ == 0 && p.kit != DrumKit.NONE) {
                    hit(base, B_CRASH, sv(12))
                }

                if (p.kit !in QUIET_KITS && j != 3) {
                    val snareProb = if (occ > 0) 0.50f else 0.35f
                    if (r.nextFloat() < snareProb) {
                        val s = listOf(7, 10, 15)[r.nextInt(3)]
                        if (dMask[base + s] == 0) hit(base + s, B_SNARE, 5)           // ghost snare
                    }
                    if ((p.kit == DrumKit.ROCK || p.kit == DrumKit.DRIVE || p.kit == DrumKit.FANFARE) && r.nextFloat() < 0.3f) {
                        val s = listOf(10, 14)[r.nextInt(2)]
                        if ((dMask[base + s] and B_KICK) == 0) hit(base + s, B_KICK, sv(10))
                    }
                }

                if (j == 3 && p.kit != DrumKit.NONE) {
                    val fill = if (p.kit in QUIET_KITS) {
                        if (r.nextFloat() < 0.6f) 3 else 4
                    } else r.nextInt(3)
                    when (fill) {
                        0 -> {
                            clearDrums(base + 12, base + 15)
                            for (q in 0..3) hit(base + 12 + q, B_SNARE, sv(8 + 2 * q))
                        }
                        1 -> {
                            clearDrums(base + 12, base + 15)
                            hit(base + 12, B_TOM_HI, sv(11))
                            hit(base + 13, B_TOM_HI, sv(11))
                            hit(base + 14, B_TOM_LO, sv(12))
                            hit(base + 15, B_TOM_LO, sv(13))
                        }
                        2 -> {
                            clearDrums(base + 8, base + 15)
                            for (s in listOf(8, 10, 12, 13, 14, 15)) hit(base + s, B_SNARE, sv(7 + (s - 8)))
                        }
                        3 -> {
                            hit(base + 12, B_TOM_LO, 8)
                            hit(base + 14, B_TOM_LO, 9)
                        }
                    }
                }
            }
        }

        val leadInst = pickLeadInst(def.leadInst, p.energy, r, isGenre = def.genre)
        val harmInst = pickHarmInst(def.harmInst, leadInst, r, isGenre = def.genre)
        val bassInst = pickBassInst(def.bassInst, p.energy, r, isGenre = def.genre)

        val swingToken = when (p.style.lowercase()) {
            "hiphop", "lofi", "jazz", "soul", "blues", "country", "bluegrass" -> " sw52"
            "reggae", "funk" -> " sw28"
            else -> ""
        }
        val label = if (p.scene.isNotEmpty()) "${p.style}+${p.scene}" else p.style
        val head = "// $label ${NOTE_NAMES[p.rootPc]} ${p.scale.name.lowercase()} ${p.bpm}bpm"
        return listOf(
            head,
            emitPitched("A", "t${p.bpm}$swingToken l16 q${def.leadGate} @$leadInst", lead),
            emitPitched("B", "t${p.bpm}$swingToken l16 q${def.harmGate} @$harmInst", harm),
            emitPitched("C", "t${p.bpm}$swingToken l16 q${def.bassGate} @$bassInst", bass),
            emitDrums("D", "t${p.bpm}$swingToken l16", dMask, dVel)
        ).joinToString("\n")
    }

    private fun pickLeadInst(base: Int, energy: Float, r: Random, isGenre: Boolean = false): Int {
        if (isGenre) return base
        if (base in 7..15) {
            if (r.nextFloat() < 0.85f) return base
        } else if (r.nextFloat() < 0.40f) {
            return base
        }
        val candidates = when (base) {
            0 -> listOf(0, 1, 3)
            1 -> listOf(1, 2, 0, if (energy > 0.7f) 4 else 3)
            2 -> listOf(2, 1, 4, 3)
            4 -> listOf(4, 2, 1, 8)
            5 -> listOf(5, 6, 2, 1, 9)
            6 -> listOf(6, 5, 2, 10)
            7 -> listOf(7, 9)
            8 -> listOf(8, 4)
            9 -> listOf(9, 2, 5, 11)
            10 -> listOf(10, 6, 5)
            11 -> listOf(11, 5, 9)
            12 -> listOf(12, 4, 3)
            13 -> listOf(13, 9, 11)
            14 -> listOf(14, 4, 0)
            15 -> listOf(15, 12, 8)
            else -> listOf(1, 2, 4)
        }
        return candidates[r.nextInt(candidates.size)]
    }

    private fun pickHarmInst(base: Int, leadInst: Int, r: Random, isGenre: Boolean = false): Int {
        if (isGenre) return base
        if (base in 7..15) {
            if (r.nextFloat() < 0.85f) return base
        } else if (r.nextFloat() < 0.40f) {
            return base
        }
        val candidates = when (base) {
            0 -> listOf(0, 1, 5)
            1 -> listOf(1, 2, 5, 6)
            2 -> listOf(2, 1, 5)
            3 -> listOf(3, 0, 5, 12)
            4 -> listOf(4, 2, 5, 8)
            5 -> listOf(5, 6, 1, 9)
            6 -> listOf(6, 5, 2, 10)
            7 -> listOf(7, 9)
            8 -> listOf(8, 4)
            9 -> listOf(9, 5, 11, 2)
            10 -> listOf(10, 6, 5)
            11 -> listOf(11, 5, 9, 6)
            12 -> listOf(12, 4, 3, 9)
            13 -> listOf(13, 9, 11)
            14 -> listOf(14, 4)
            15 -> listOf(15, 12)
            else -> listOf(0, 1, 5)
        }.filter { it != leadInst || r.nextFloat() < 0.3f }
        return if (candidates.isNotEmpty()) candidates[r.nextInt(candidates.size)] else base
    }

    private fun pickBassInst(base: Int, energy: Float, r: Random, isGenre: Boolean = false): Int {
        if (isGenre) return base
        if (base in 7..15) {
            if (r.nextFloat() < 0.85f) return base
        } else if (r.nextFloat() < 0.45f) {
            return base
        }
        return when (base) {
            4 -> if (r.nextBoolean()) 4 else 2
            5 -> listOf(5, 2, 6, 4)[r.nextInt(4)]
            6 -> listOf(6, 5, 2)[r.nextInt(3)]
            2 -> listOf(2, 4, 5)[r.nextInt(3)]
            else -> base
        }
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
        // tone codes: 0 root, 1 third, 2 fifth, 3 octave
        BassStyle.ROOT_FIFTH -> listOf(BNote(0, 3, 0, 13), BNote(4, 3, 2, 10), BNote(8, 3, 0, 12), BNote(12, 3, 2, 10))
        BassStyle.SUB -> when (r.nextInt(3)) {
            0 -> listOf(BNote(0, 6, 0, 14), BNote(6, 2, 0, 9), BNote(10, 6, 0, 12))
            1 -> listOf(BNote(0, 10, 0, 14), BNote(10, 3, 2, 10), BNote(13, 3, 0, 11))
            else -> listOf(BNote(0, 4, 0, 14), BNote(6, 2, 3, 9), BNote(8, 8, 0, 12))
        }
        BassStyle.WOBBLE -> {
            val lfo = listOf(14, 9, 5, 9)   // volume "wub" cycle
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

    // k = kick lane, s = snare lane, h = hat lane. x = hit, X = accent, . = rest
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
        DrumKit.METAL -> KitPattern(if (alt) "x.xxx.xxx.xxx.xx" else "x.x.x.x.x.x.x.x.", "....x.......x...", "X.x.X.x.X.x.X.x.")
        DrumKit.FUNK -> KitPattern("x..x......x.x...", "....x.......x..x", if (alt) "X.xxX.xxX.xxX.xx" else "x.x.x.x.x.x.x.x.")
        DrumKit.SOUL -> KitPattern("x.....x...x..x..", "....x.......x...", if (alt) "X.x.X.x.X.x.X.x." else "x.x.x.x.x.x.x.x.")
        DrumKit.JAZZ -> KitPattern("x.......x.......", "....x.......x...", if (alt) "x.x.x.x.x.x.x.x." else "x...x.x.x...x.x.")
        DrumKit.ONE_DROP -> KitPattern("........x.......", "........x.......", if (alt) "x.x.x.x.x.x.x.x." else "..x...x...x...x.")
        DrumKit.MARCH -> KitPattern("x...x...x...x...", if (alt) "x.x.xxx.x.x.xxx." else "..x...x...x...x.", "................")
        DrumKit.ORCHESTRA -> KitPattern(if (alt) "x.......x......." else "x...............", "................", "................")
        DrumKit.FOLK_STOMP -> KitPattern("x...x...x...x...", "....x.......x...", "X.X.X.X.X.X.X.X.")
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
            if (m >= 0) {
                flushRest()
                var len = 1
                while (i + len < n && lane.note[i + len] == HOLD) len++
                val v = lane.vel[i].coerceIn(1, 15)
                if (v != curVel) { sb.append(" v").append(v); curVel = v }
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
            } else {
                restRun++
                i++
            }
        }
        flushRest()
        return sb.toString()
    }

    private fun emitDrums(prefix: String, header: String, mask: IntArray, vel: IntArray): String {
        val sb = StringBuilder("$prefix: $header")
        var restRun = 0
        var curVel = -1
        fun flushRest() {
            if (restRun > 0) {
                for (t in durTokens(restRun)) sb.append(" r").append(t)
                restRun = 0
            }
        }
        for (s in mask.indices) {
            val m = mask[s]
            if (m == 0) { restRun++; continue }
            flushRest()
            val v = vel[s].coerceIn(1, 15)
            if (v != curVel) { sb.append(" v").append(v); curVel = v }
            sb.append(' ')
            if ((m and B_KICK) != 0) sb.append('k')
            if ((m and B_SNARE) != 0) sb.append('s')
            if ((m and B_HAT) != 0) sb.append('h')
            if ((m and B_CRASH) != 0) sb.append('c')
            if ((m and B_TOM_HI) != 0) sb.append('m')
            if ((m and B_TOM_LO) != 0) sb.append('n')
        }
        flushRest()
        return sb.toString()
    }
}
