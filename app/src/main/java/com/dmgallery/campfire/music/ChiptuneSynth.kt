package com.dmgallery.campfire.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

class ChiptuneSynth(private val context: Context? = null) {

    companion object {
        const val SAMPLE_RATE = 44100
        private const val TAG = "ChiptuneSynth"
        private const val MASTER_GAIN = 0.95f
        private const val TWO_PI = 2.0 * Math.PI
        private const val TAIL_SECONDS = 1
    }

    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var audioFocusRequest: AudioFocusRequest? = null
    private var playbackJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generation = AtomicInteger(0)
    private val isPlayingState = AtomicBoolean(false)

    val isPlaying: Boolean get() = isPlayingState.get()

    private fun msToSamples(ms: Long): Int = (ms * SAMPLE_RATE / 1000L).toInt()

    fun synthesizeChannelPcm(notes: List<SynthNote>): ShortArray {
        return synthesizeTrackPcm(MusicTrack("Channel", channels = listOf(MusicChannel(notes = notes)), isLooping = false))
    }

    /**
     * Renders every channel additively into one float buffer (drum tails may ring past their note),
     * folds the tail back onto the start when looping so the loop point is seamless,
     * then soft-limits to 16-bit PCM.
     */
    fun synthesizeTrackPcm(track: MusicTrack, isCancelled: () -> Boolean = { false }): ShortArray {
        if (track.channels.isEmpty()) return ShortArray(0)
        val loopMs = track.totalDurationMs
        val loopLen = msToSamples(loopMs)
        if (loopLen <= 0) return ShortArray(0)

        val tail = SAMPLE_RATE * TAIL_SECONDS
        val mix = FloatArray(loopLen + tail)
        val rng = Random(7)

        val style = track.styleName
        for (ch in track.channels) {
            if (isCancelled()) return ShortArray(0)
            var cursorMs = 0L
            for (note in ch.notes) {
                if (isCancelled()) return ShortArray(0)
                val start = msToSamples(cursorMs)
                cursorMs += note.durationMs
                if (note.isRest) continue
                val amp = note.volume * ch.volume
                if (note.drums.isNotEmpty()) {
                    for (d in note.drums) renderDrum(mix, start, d, amp, rng, styleName = style)
                } else {
                    renderPitched(mix, start, note, ch.volume, rng)
                }
            }
        }

        if (isCancelled()) return ShortArray(0)

        if (track.isLooping) {
            for (i in loopLen until mix.size) {
                mix[(i - loopLen) % loopLen] += mix[i]
            }
        }

        val out = ShortArray(loopLen)
        for (i in 0 until loopLen) {
            val y = tanh((mix[i] * MASTER_GAIN).toDouble())
            out[i] = if (y.isNaN() || y.isInfinite()) 0.toShort() else (y * 32000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun renderPitched(mix: FloatArray, start: Int, n: SynthNote, chVol: Float, rng: Random) {
        val total = msToSamples(n.durationMs)
        val sounding = (total * n.gate).toInt().coerceAtLeast(8)
        val attack = msToSamples(n.attackMs).coerceIn(1, sounding / 2)
        val decay = msToSamples(n.decayMs)
        val release = msToSamples(n.releaseMs).coerceIn(1, sounding / 2)
        val amp = n.volume * chVol
        val freqs = n.allFrequencies
        if (freqs.isEmpty()) return

        val count = freqs.size
        val phases = DoubleArray(count)
        val detuneRatio = if (n.detuneCents != 0.0) 2.0.pow(n.detuneCents / 1200.0) else 1.0
        val baseIncs = DoubleArray(count) { (freqs[it] * detuneRatio) / SAMPLE_RATE }
        val chordGain = if (count > 1) 1.0 / count.toDouble().pow(0.5) else 1.0
        var held = 0f

        var lpState1 = 0.0
        var lpState2 = 0.0
        var svfLp = 0.0
        var svfBp = 0.0
        var dcPrevX = 0.0
        var dcPrevY = 0.0

        for (i in 0 until sounding) {
            val idx = start + i
            if (idx >= mix.size) break

            var env = when {
                i < attack -> i.toFloat() / attack
                decay > 0 && i < attack + decay -> 1f - (1f - n.sustainLevel) * ((i - attack).toFloat() / decay)
                decay > 0 -> n.sustainLevel
                else -> 1f
            }
            val toEnd = sounding - i
            if (toEnd < release) env *= toEnd.toFloat() / release

            val t = i.toDouble() / SAMPLE_RATE
            val vib = if (n.vibrato && t > 0.08) {
                1.0 + 0.007 * sin(TWO_PI * 5.5 * t) * min(1.0, (t - 0.08) / 0.20)
            } else 1.0

            val slideMult = if (n.slideSemitones != 0.0 && t < 0.075) 2.0.pow((n.slideSemitones * (1.0 - t / 0.075)) / 12.0) else 1.0

            var chordSample = 0.0
            for (p in 0 until count) {
                phases[p] += baseIncs[p] * vib * slideMult
                var wrapped = false
                if (phases[p] >= 1.0) { phases[p] -= 1.0; wrapped = true }

                val ph = phases[p]
                var s: Double = when (n.instrument) {
                    7 -> {
                        // PEDAL STEEL / TELECASTER TWANG: Plucked-string harmonic decay model + pick transient
                        val pick = if (t < 0.006) (rng.nextFloat() * 2.0 - 1.0) * (1.0 - t / 0.006) * 0.35 else 0.0
                        var harmonics = 0.0
                        for (k in 1..5) {
                            val ampK = (1.0 / k.toDouble()) * exp(-t * (4.0 * k))
                            harmonics += ampK * sin(k * TWO_PI * ph)
                        }
                        harmonics + pick
                    }
                    8 -> {
                        // ELECTRIC GUITAR: Dual-pickup detuned string signal + harmonics + pick scrape transient
                        val saw1 = 2.0 * ph - 1.0
                        val phDetuned = (ph * 1.003 + i * 0.00004) % 1.0
                        val detunedWave = 2.0 * phDetuned - 1.0
                        val harmDecay = exp(-t * 6.0)
                        val stringBody = 0.55 * saw1 + 0.35 * detunedWave + harmDecay * (0.35 * sin(2.0 * TWO_PI * ph) + 0.22 * sin(3.0 * TWO_PI * ph))

                        val pickTransient = if (t < 0.012) {
                            val env12 = 1.0 - t / 0.012
                            val noise = (rng.nextFloat() * 2.0 - 1.0) * 0.35
                            val punch = sin(TWO_PI * ph) * 0.45
                            (noise + punch) * env12
                        } else 0.0

                        stringBody + pickTransient
                    }
                    9 -> {
                        // WARM ACOUSTIC / LO-FI FELT PIANO: Inharmonic string model with upper harmonic decay
                        val hammer = if (t < 0.005) sin(TWO_PI * 180.0 * t) * (1.0 - t / 0.005) * 0.30 else 0.0
                        val h1 = sin(TWO_PI * ph)
                        val h2 = 0.45 * sin(2.002 * TWO_PI * ph) * exp(-t * 7.0)
                        val h3 = 0.25 * sin(3.005 * TWO_PI * ph) * exp(-t * 12.0)
                        val h4 = 0.12 * sin(4.009 * TWO_PI * ph) * exp(-t * 18.0)
                        val h5 = 0.06 * sin(5.014 * TWO_PI * ph) * exp(-t * 24.0)
                        (h1 + h2 + h3 + h4 + h5 + hammer) * 0.80
                    }
                    10 -> {
                        // WOODWIND / SAXOPHONE / JAZZ LEAD: Reed excitation with breath chiff
                        val chiff = if (t < 0.022) (rng.nextFloat() * 2.0 - 1.0) * (1.0 - t / 0.022) * 0.12 else 0.0
                        val reedExcitation = sin(TWO_PI * ph) + 0.3 * (if (ph < 0.5) 1.0 else -1.0)
                        tanh(1.6 * reedExcitation) + chiff
                    }
                    11 -> {
                        // ACOUSTIC GUITAR / HARP: Multi-harmonic body resonance with natural pluck decay
                        val pick = if (t < 0.005) (rng.nextFloat() * 2.0 - 1.0) * (1.0 - t / 0.005) * 0.35 else 0.0
                        val h1 = sin(TWO_PI * ph)
                        val h2 = 0.5 * sin(2.0 * TWO_PI * ph) * exp(-t * 8.0)
                        val h3 = 0.3 * sin(3.0 * TWO_PI * ph) * exp(-t * 12.0)
                        val h4 = 0.2 * sin(4.0 * TWO_PI * ph) * exp(-t * 16.0)
                        val h5 = 0.1 * sin(5.0 * TWO_PI * ph) * exp(-t * 20.0)
                        val h6 = 0.05 * sin(6.0 * TWO_PI * ph) * exp(-t * 25.0)
                        (h1 + h2 + h3 + h4 + h5 + h6 + pick) * 0.85
                    }
                    12 -> {
                        // BRASS / HORN SECTION: Dynamic filter swell
                        val filterOpen = min(1.0, t / 0.045)
                        val saw = 2.0 * ph - 1.0
                        val sine = sin(TWO_PI * ph)
                        (1.0 - 0.55 * filterOpen) * sine + (0.85 * filterOpen) * saw + 0.20 * filterOpen * sin(3.0 * TWO_PI * ph)
                    }
                    13 -> {
                        // FENDER RHODES / LO-FI SOUL EP: Tine bell transient + fundamental/2nd harmonic
                        val tine = sin(TWO_PI * 7.0 * ph) * exp(-t * 28.0) * 0.40
                        val body = sin(TWO_PI * ph) + 0.35 * sin(2.0 * TWO_PI * ph) * exp(-t * 6.0)
                        (body + tine) * 0.85
                    }
                    14 -> {
                        // DUBSTEP WOBBLE / REESE BASS: Dual detuned saw + sub-octave sine
                        val saw1 = 2.0 * ph - 1.0
                        val phDetuned = (ph * 1.008 + i * 0.00005) % 1.0
                        val saw2 = 2.0 * phDetuned - 1.0
                        val subSine = sin(TWO_PI * (ph * 0.5) % 1.0)
                        0.45 * saw1 + 0.45 * saw2 + 0.40 * subSine
                    }
                    15 -> {
                        // HAMMOND ORGAN: Multi-drawbar additive synthesis (16', 8', 5-1/3', 4', 2-2/3', 2')
                        val drawbar = sin(TWO_PI * ph) + 0.8 * sin(2.0 * TWO_PI * ph) + 0.6 * sin(3.0 * TWO_PI * ph) + 0.5 * sin(4.0 * TWO_PI * ph) + 0.3 * sin(6.0 * TWO_PI * ph)
                        drawbar * 0.35
                    }
                    else -> {
                        when (n.waveform) {
                            Waveform.SQUARE -> if (ph < n.duty) 1.0 else -1.0
                            Waveform.SAWTOOTH -> 2.0 * ph - 1.0
                            Waveform.TRIANGLE -> {
                                var tri = 4.0 * abs(ph - 0.5) - 1.0
                                if (freqs[p] < 140.0) {
                                    val subSine = sin(TWO_PI * ph)
                                    val bassPluck = if (t < 0.015) exp(-t * 45.0) * 0.35 * (rng.nextFloat() * 2.0 - 1.0 + sin(TWO_PI * ph)) else 0.0
                                    0.55 * tri + 0.55 * subSine + bassPluck
                                } else {
                                    tri
                                }
                            }
                            Waveform.SINE -> sin(TWO_PI * ph)
                            Waveform.NOISE -> {
                                if (wrapped) held = rng.nextFloat() * 2f - 1f
                                held.toDouble()
                            }
                        }
                    }
                }
                if (n.instrument !in listOf(7, 8, 14) && freqs[p] < 140.0 && n.waveform != Waveform.TRIANGLE) {
                    val subSine = sin(TWO_PI * ph)
                    val bassPluck = if (t < 0.015) exp(-t * 45.0) * 0.35 * (rng.nextFloat() * 2.0 - 1.0 + sin(TWO_PI * ph)) else 0.0
                    s = 0.5 * s + 0.5 * subSine + bassPluck
                }
                chordSample += s
            }

            val mixedWave = chordSample * chordGain
            var sample = when (n.instrument) {
                14 -> {
                    // DUBSTEP WOBBLE: High-resonance 2-pole State Variable Filter (SVF) with LFO cutoff sweep
                    val rate = if (n.lfoRateHz > 0.0) n.lfoRateHz else 3.5
                    val lfo = 0.5 + 0.5 * sin(TWO_PI * rate * t)
                    val svfCutoff = 250.0 + 3350.0 * lfo
                    val f = (2.0 * sin(Math.PI * svfCutoff / SAMPLE_RATE)).coerceIn(0.01, 0.95)
                    val q = 0.25 // resonance damp factor
                    val hp = mixedWave - svfLp - q * svfBp
                    svfBp += f * hp
                    svfLp += f * svfBp
                    tanh(1.5 * svfLp)
                }
                13 -> {
                    // RHODES EP: Tremolo LFO (4.5Hz) + low-pass filter + tape saturation
                    val tremolo = 1.0 + 0.18 * sin(TWO_PI * 4.5 * t)
                    val cutoffHz = if (n.filterCutoffHz < 18000.0) n.filterCutoffHz else 2800.0
                    val alpha = (TWO_PI * cutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                    lpState1 += alpha * (mixedWave * tremolo - lpState1)
                    tanh(1.2 * lpState1)
                }
                15 -> {
                    // HAMMOND ORGAN: Leslie rotary speaker modulation LFO (6.0Hz)
                    val leslie = 1.0 + 0.20 * sin(TWO_PI * 6.0 * t)
                    val cutoffHz = if (n.filterCutoffHz < 18000.0) n.filterCutoffHz else 4500.0
                    val alpha = (TWO_PI * cutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                    lpState1 += alpha * (mixedWave * leslie - lpState1)
                    tanh(1.1 * lpState1)
                }
                8 -> {
                    // ELECTRIC GUITAR: Asymmetric tube saturation + 2-pole speaker cabinet filter
                    val pre = mixedWave * (if (count > 1) 4.2 else 3.2)
                    val saturated = tanh(pre + 0.28 * pre * pre) - 0.12
                    val cutoffHz = 2800.0 + 1400.0 * exp(-t * 28.0)
                    val alpha = (TWO_PI * cutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                    lpState1 += alpha * (saturated - lpState1)
                    lpState2 += alpha * (lpState1 - lpState2)
                    lpState2 * 1.35
                }
                7 -> {
                    val cutoffHz = 1800.0 + 3000.0 * exp(-t * 18.0)
                    val alpha = (TWO_PI * cutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                    lpState1 += alpha * (mixedWave - lpState1)
                    lpState1 * 1.25
                }
                9, 11 -> {
                    val cutoffHz = if (n.filterCutoffHz < 18000.0) n.filterCutoffHz else 2200.0
                    val alpha = (TWO_PI * cutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                    lpState1 += alpha * (mixedWave - lpState1)
                    lpState1 * 1.15
                }
                10, 12 -> {
                    val open = min(1.0, t / 0.045)
                    val cutoffHz = 600.0 + 3200.0 * open
                    val alpha = (TWO_PI * cutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                    lpState1 += alpha * (mixedWave - lpState1)
                    lpState1 * 1.1
                }
                else -> {
                    if (n.filterCutoffHz < 18000.0) {
                        val alpha = (TWO_PI * n.filterCutoffHz / SAMPLE_RATE).coerceIn(0.05, 0.48)
                        lpState1 += alpha * (mixedWave - lpState1)
                        if (n.overdrive) tanh(1.8 * lpState1) else lpState1
                    } else {
                        if (n.overdrive) tanh(1.8 * mixedWave) else mixedWave
                    }
                }
            }

            val dcOut = sample - dcPrevX + 0.995 * dcPrevY
            dcPrevX = sample
            dcPrevY = dcOut
            sample = dcOut

            mix[idx] += (sample * env * amp).toFloat()
        }
    }

    private fun renderDrum(mix: FloatArray, start: Int, drum: DrumType, amp: Float, rng: Random, styleName: String = "") {
        val style = styleName.lowercase(java.util.Locale.ROOT)
        val isTrapOrHiphop = style == "trap" || style == "hiphop" || style == "rap"
        val isLofi = style == "lofi"
        val isReggae = style == "reggae"
        val isJazzOrSoul = style == "jazz" || style == "soul"
        val isCountryOrFolk = style in listOf("country", "western", "bluegrass", "folk")
        val isMetalOrRock = style == "metal" || style == "rock"

        val seconds = when (drum) {
            DrumType.KICK -> if (isTrapOrHiphop) 0.42 else if (isLofi) 0.28 else 0.22
            DrumType.SNARE -> if (isReggae) 0.12 else if (isLofi) 0.15 else 0.24
            DrumType.HAT -> if (isJazzOrSoul) 0.16 else 0.08
            DrumType.CRASH -> 0.75
            DrumType.TOM_HI -> 0.25
            DrumType.TOM_LO -> 0.30
        }
        val n = (seconds * SAMPLE_RATE).toInt()
        var phase1 = 0.0
        var phase2 = 0.0
        var bpNoiseState = 0.0
        var lpFilterState = 0.0
        var prev = 0f

        for (i in 0 until n) {
            val idx = start + i
            if (idx >= mix.size) break
            val t = i.toDouble() / SAMPLE_RATE

            val s: Double = when (drum) {
                DrumType.KICK -> {
                    if (isTrapOrHiphop) {
                        // 808 Sub-bass kick (0.42s decay, pitch drop to 46 Hz with warm tanh saturation)
                        phase1 += (46.0 + 94.0 * exp(-t * 22.0)) / SAMPLE_RATE
                        val subBody = sin(TWO_PI * phase1) * exp(-t * 7.0)
                        val click = if (t < 0.004) sin(TWO_PI * 800.0 * t) * (1.0 - t / 0.004) * 0.3 else 0.0
                        tanh(2.2 * subBody) + click
                    } else if (isLofi) {
                        // Warm muffled vinyl kick (low-pass filtered at 180 Hz)
                        phase1 += (50.0 + 80.0 * exp(-t * 35.0)) / SAMPLE_RATE
                        val rawThump = sin(TWO_PI * phase1) * exp(-t * 18.0)
                        val alpha = (TWO_PI * 180.0 / SAMPLE_RATE).coerceIn(0.01, 0.48)
                        lpFilterState += alpha * (rawThump - lpFilterState)
                        lpFilterState * 1.3
                    } else {
                        // Punchy acoustic/electronic kick with 1.1 kHz beater click transient and 52 Hz chest thump
                        val click = if (t < 0.005) sin(TWO_PI * 1100.0 * t) * exp(-t * 220.0) * 0.45 else 0.0
                        phase1 += (52.0 + 190.0 * exp(-t * 45.0)) / SAMPLE_RATE
                        val body = sin(TWO_PI * phase1) * exp(-t * 16.0)
                        tanh(2.0 * body) + click
                    }
                }
                DrumType.SNARE -> {
                    if (isReggae) {
                        // Jamaican side-stick / rimshot (820 Hz + 1450 Hz resonant wood click + spring reverb)
                        phase1 += 820.0 / SAMPLE_RATE
                        phase2 += 1450.0 / SAMPLE_RATE
                        val wood = (sin(TWO_PI * phase1) + 0.6 * sin(TWO_PI * phase2)) * exp(-t * 45.0)
                        val reverbTail = (rng.nextFloat() * 2f - 1f) * exp(-t * 18.0) * 0.15
                        wood + reverbTail
                    } else if (isLofi) {
                        // Dusty low-passed boom-bap rim/snare (cutoff ~ 2200 Hz, short 110ms crisp snap)
                        phase1 += 180.0 / SAMPLE_RATE
                        val body = sin(TWO_PI * phase1) * exp(-t * 30.0) * 0.4
                        val rawNoise = (rng.nextFloat() * 2f - 1f) * exp(-t * 25.0) * 0.6
                        val alpha = (TWO_PI * 2200.0 / SAMPLE_RATE).coerceIn(0.01, 0.48)
                        lpFilterState += alpha * (rawNoise - lpFilterState)
                        body + lpFilterState
                    } else if (isCountryOrFolk) {
                        // Train-beat brush/snare with snappy wire response
                        phase1 += 220.0 / SAMPLE_RATE
                        val body = sin(TWO_PI * phase1) * exp(-t * 40.0) * 0.35
                        val rawNoise = rng.nextFloat() * 2f - 1f
                        val hp = rawNoise - prev
                        prev = rawNoise
                        bpNoiseState += 0.5 * (hp - bpNoiseState)
                        body + bpNoiseState * exp(-t * 30.0) * 0.70
                    } else if (isJazzOrSoul) {
                        // Warm tuned acoustic snare (210 Hz body + smooth band-passed wire noise)
                        phase1 += 210.0 / SAMPLE_RATE
                        val body = sin(TWO_PI * phase1) * exp(-t * 32.0) * 0.45
                        val rawNoise = rng.nextFloat() * 2f - 1f
                        bpNoiseState += 0.35 * (rawNoise - bpNoiseState)
                        body + bpNoiseState * exp(-t * 22.0) * 0.55
                    } else {
                        // Heavy gated/compressed rock snare (195 Hz fundamental punch + wide crisp wires)
                        phase1 += (195.0 * exp(-t * 25.0)) / SAMPLE_RATE
                        val punch = sin(TWO_PI * phase1) * exp(-t * 28.0) * 0.50
                        val rawNoise = rng.nextFloat() * 2f - 1f
                        val hp = rawNoise - prev
                        prev = rawNoise
                        bpNoiseState += 0.45 * (hp - bpNoiseState)
                        val wires = bpNoiseState * exp(-t * 18.0) * 0.65
                        tanh(1.4 * (punch + wires))
                    }
                }
                DrumType.HAT -> {
                    if (isJazzOrSoul || isCountryOrFolk) {
                        // Warm metallic ride cymbal shimmer (inharmonic ratios 1.0, 1.47, 1.83, 2.54 + brush noise)
                        val f0 = 2800.0
                        phase1 += f0 / SAMPLE_RATE
                        phase2 += (f0 * 1.47) / SAMPLE_RATE
                        val shim = (sin(TWO_PI * phase1) + sin(TWO_PI * phase2) + sin(TWO_PI * (phase1 * 1.83)) + sin(TWO_PI * (phase1 * 2.54))) * 0.22
                        val brushNoise = (rng.nextFloat() * 2f - 1f) * 0.30
                        (shim + brushNoise) * exp(-t * 18.0)
                    } else if (isMetalOrRock) {
                        // Tight, less harsh high hat so drums are heavy without ear-piercing sizzle
                        val nz = rng.nextFloat() * 2f - 1f
                        val hp = nz - prev
                        prev = nz
                        hp * exp(-t * 95.0) * 0.35
                    } else {
                        val nz = rng.nextFloat() * 2f - 1f
                        val hp = nz - prev
                        prev = nz
                        hp * exp(-t * 80.0) * 0.50
                    }
                }
                DrumType.CRASH -> {
                    val nz = rng.nextFloat() * 2f - 1f
                    val hp = nz - prev
                    prev = nz
                    val decay = if (isMetalOrRock) 4.5 else 5.5
                    val mult = if (isMetalOrRock) 0.30 else 0.35
                    hp * exp(-t * decay) * mult
                }
                DrumType.TOM_HI -> {
                    phase1 += (120.0 + 130.0 * exp(-t * 18.0)) / SAMPLE_RATE
                    sin(TWO_PI * phase1) * exp(-t * 12.0) * 0.80
                }
                DrumType.TOM_LO -> {
                    phase1 += (75.0 + 90.0 * exp(-t * 16.0)) / SAMPLE_RATE
                    sin(TWO_PI * phase1) * exp(-t * 10.0) * 0.85
                }
            }
            mix[idx] += (s * amp).toFloat()
        }
    }

    private fun requestAudioFocus(attributes: AudioAttributes) {
        val ctx = context ?: return
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(false)
                .build()
            audioFocusRequest = req
            val res = am.requestAudioFocus(req)
            Log.i(TAG, "requestAudioFocus result=$res")
        } catch (t: Throwable) {
            Log.w(TAG, "requestAudioFocus failed: ${t.message}")
        }
    }

    private fun abandonAudioFocus() {
        val ctx = context ?: return
        val req = audioFocusRequest ?: return
        audioFocusRequest = null
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.abandonAudioFocusRequest(req)
        } catch (_: Throwable) {}
    }

    /** Plays a MusicTrack; uses MODE_STREAM for seamless looping and safe memory usage across all devices. */
    fun playTrack(
        track: MusicTrack,
        onStarted: () -> Unit = {},
        onComplete: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val prevJob = playbackJob
        stop()
        val myGen = generation.incrementAndGet()

        playbackJob = scope.launch(Dispatchers.Default) {
            // Wait for any previous playback coroutine to finish releasing its AudioTrack cleanly
            try { prevJob?.join() } catch (_: Exception) {}
            if (myGen != generation.get()) return@launch

            var local: AudioTrack? = null
            var finishedNaturally = false
            try {
                val t0 = System.currentTimeMillis()
                val pcm = synthesizeTrackPcm(track) { myGen != generation.get() }
                val synthMs = System.currentTimeMillis() - t0
                if (myGen != generation.get()) return@launch
                if (pcm.isEmpty()) {
                    Log.w(TAG, "synthesizeTrackPcm returned empty PCM for '${track.title}'")
                    withContext(Dispatchers.Main) { onError("Generated audio buffer was empty") }
                    return@launch
                }

                var peak = 0
                for (s in pcm) {
                    val a = abs(s.toInt())
                    if (a > peak) peak = a
                }
                Log.i(TAG, "Synthesized '${track.title}': ${pcm.size} samples in ${synthMs}ms (peak=$peak, looping=${track.isLooping})")
                if (peak == 0) {
                    Log.w(TAG, "Synthesized PCM for '${track.title}' is silent (peak=0)")
                }

                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufferSize = if (minBuf > 0) maxOf(minBuf * 4, 16384) else 16384

                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                requestAudioFocus(attributes)

                val t = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                local = t

                if (t.state != AudioTrack.STATE_INITIALIZED) {
                    val msg = "AudioTrack failed to initialize (state=${t.state}, minBuf=$minBuf, buf=$bufferSize)"
                    Log.e(TAG, msg)
                    withContext(Dispatchers.Main) { onError(msg) }
                    return@launch
                }

                if (myGen != generation.get()) return@launch

                t.setVolume(AudioTrack.getMaxVolume())
                audioTrack = t
                isPlayingState.set(true)
                t.play()
                Log.i(TAG, "AudioTrack started: state=${t.state}, playState=${t.playState}, buf=$bufferSize")
                withContext(Dispatchers.Main) { onStarted() }

                val chunkSize = 4096
                var writeErrorCode = 0
                outer@ do {
                    var offset = 0
                    while (offset < pcm.size && myGen == generation.get()) {
                        val toWrite = minOf(chunkSize, pcm.size - offset)
                        val written = t.write(pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                        if (written < 0) {
                            writeErrorCode = written
                            break@outer
                        }
                        if (written == 0) {
                            if (myGen != generation.get() || t.playState != AudioTrack.PLAYSTATE_PLAYING) {
                                break@outer
                            }
                            delay(10)
                            continue
                        }
                        offset += written
                    }
                } while (track.isLooping && myGen == generation.get())

                if (writeErrorCode < 0 && myGen == generation.get()) {
                    val msg = "AudioTrack write error ($writeErrorCode)"
                    Log.e(TAG, msg)
                    withContext(Dispatchers.Main) { onError(msg) }
                } else if (myGen == generation.get() && !track.isLooping) {
                    val tailDelayMs = (bufferSize.toDouble() / (SAMPLE_RATE * 2) * 1000.0).toLong() + 100L
                    delay(tailDelayMs)
                    finishedNaturally = (myGen == generation.get())
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "AudioTrack playback error: ${t.message}", t)
                withContext(Dispatchers.Main) { onError(t.message ?: "Playback error") }
            } finally {
                if (audioTrack === local) audioTrack = null
                try { local?.pause() } catch (_: Exception) {}
                try { local?.flush() } catch (_: Exception) {}
                try { local?.stop() } catch (_: Exception) {}
                try { local?.release() } catch (_: Exception) {}
                if (myGen == generation.get()) {
                    isPlayingState.set(false)
                    abandonAudioFocus()
                }
            }

            if (finishedNaturally) {
                withContext(Dispatchers.Main) { onComplete() }
            }
        }
    }

    fun stop() {
        generation.incrementAndGet()
        isPlayingState.set(false)
        playbackJob?.cancel()
        playbackJob = null
        // Stop/flush unblocks any active WRITE_BLOCKING call; release() happens exclusively in playTrack's finally block.
        val t = audioTrack
        audioTrack = null
        try { t?.pause() } catch (_: Exception) {}
        try { t?.flush() } catch (_: Exception) {}
        try { t?.stop() } catch (_: Exception) {}
        abandonAudioFocus()
    }
}
