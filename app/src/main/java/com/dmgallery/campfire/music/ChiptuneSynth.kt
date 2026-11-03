package com.dmgallery.campfire.music

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

class ChiptuneSynth {

    companion object {
        const val SAMPLE_RATE = 44100
        private const val TAG = "ChiptuneSynth"
        private const val MASTER_GAIN = 1.1f
        private const val TWO_PI = 2.0 * Math.PI
        private const val TAIL_SECONDS = 1
    }

    private var audioTrack: AudioTrack? = null
    private var playbackJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default)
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
    fun synthesizeTrackPcm(track: MusicTrack): ShortArray {
        if (track.channels.isEmpty()) return ShortArray(0)
        val loopMs = track.totalDurationMs
        val loopLen = msToSamples(loopMs)
        if (loopLen <= 0) return ShortArray(0)

        val tail = SAMPLE_RATE * TAIL_SECONDS
        val mix = FloatArray(loopLen + tail)
        val rng = Random(7)

        for (ch in track.channels) {
            var cursorMs = 0L
            for (note in ch.notes) {
                val start = msToSamples(cursorMs)
                cursorMs += note.durationMs
                if (note.isRest) continue
                val amp = note.volume * ch.volume
                if (note.drums.isNotEmpty()) {
                    for (d in note.drums) renderDrum(mix, start, d, amp, rng)
                } else {
                    renderPitched(mix, start, note, ch.volume, rng)
                }
            }
        }

        if (track.isLooping) {
            for (i in loopLen until mix.size) {
                mix[(i - loopLen) % loopLen] += mix[i]
            }
        }

        val out = ShortArray(loopLen)
        for (i in 0 until loopLen) {
            val y = tanh((mix[i] * MASTER_GAIN).toDouble())
            out[i] = (y * 32000.0).toInt().toShort()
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
        val baseInc = n.frequencyHz / SAMPLE_RATE

        var phase = 0.0
        var held = 0f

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
            val vib = if (n.vibrato && t > 0.12) {
                1.0 + 0.007 * sin(TWO_PI * 5.5 * t) * min(1.0, (t - 0.12) / 0.25)
            } else 1.0

            phase += baseInc * vib
            var wrapped = false
            if (phase >= 1.0) { phase -= 1.0; wrapped = true }

            val s: Double = when (n.waveform) {
                Waveform.SQUARE -> if (phase < n.duty) 1.0 else -1.0
                Waveform.SAWTOOTH -> 2.0 * phase - 1.0
                Waveform.TRIANGLE -> {
                    var tri = 4.0 * abs(phase - 0.5) - 1.0
                    // Phone speakers can't reproduce deep fundamentals, so add a 2nd harmonic to low notes
                    if (n.frequencyHz < 150.0) tri = 0.75 * tri + 0.35 * sin(2.0 * TWO_PI * phase)
                    tri
                }
                Waveform.SINE -> sin(TWO_PI * phase)
                Waveform.NOISE -> {
                    if (wrapped) held = rng.nextFloat() * 2f - 1f
                    held.toDouble()
                }
            }
            mix[idx] += (s * env * amp).toFloat()
        }
    }

    private fun renderDrum(mix: FloatArray, start: Int, drum: DrumType, amp: Float, rng: Random) {
        val seconds = when (drum) {
            DrumType.KICK -> 0.22
            DrumType.SNARE -> 0.20
            DrumType.HAT -> 0.07
            DrumType.CRASH -> 0.75
            DrumType.TOM_HI -> 0.25
            DrumType.TOM_LO -> 0.30
        }
        val n = (seconds * SAMPLE_RATE).toInt()
        var phase = 0.0
        var held = 0f
        var prev = 0f

        for (i in 0 until n) {
            val idx = start + i
            if (idx >= mix.size) break
            val t = i.toDouble() / SAMPLE_RATE

            val s: Double = when (drum) {
                DrumType.KICK -> {
                    phase += (50.0 + 170.0 * exp(-t * 38.0)) / SAMPLE_RATE
                    tanh(1.8 * sin(TWO_PI * phase) * exp(-t * 14.0))
                }
                DrumType.SNARE -> {
                    if (i % 3 == 0) held = rng.nextFloat() * 2f - 1f   // sample-and-hold = crunchy 8-bit noise
                    held * exp(-t * 26.0) * 0.7 + sin(TWO_PI * 190.0 * t) * exp(-t * 38.0) * 0.45
                }
                DrumType.HAT -> {
                    val nz = rng.nextFloat() * 2f - 1f
                    val hp = nz - prev
                    prev = nz
                    hp * exp(-t * 80.0) * 0.5
                }
                DrumType.CRASH -> {
                    val nz = rng.nextFloat() * 2f - 1f
                    val hp = nz - prev
                    prev = nz
                    hp * exp(-t * 5.5) * 0.35
                }
                DrumType.TOM_HI -> {
                    phase += (120.0 + 130.0 * exp(-t * 18.0)) / SAMPLE_RATE
                    sin(TWO_PI * phase) * exp(-t * 12.0) * 0.8
                }
                DrumType.TOM_LO -> {
                    phase += (75.0 + 90.0 * exp(-t * 16.0)) / SAMPLE_RATE
                    sin(TWO_PI * phase) * exp(-t * 10.0) * 0.85
                }
            }
            mix[idx] += (s * amp).toFloat()
        }
    }

    /** Plays a MusicTrack; looping uses AudioTrack loop points so there is no gap at the seam. */
    fun playTrack(track: MusicTrack, onComplete: () -> Unit = {}) {
        stop()
        val myGen = generation.incrementAndGet()

        playbackJob = scope.launch {
            var local: AudioTrack? = null
            var finishedNaturally = false
            try {
                val pcm = synthesizeTrackPcm(track)
                if (pcm.isEmpty() || myGen != generation.get()) return@launch

                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                val t = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                local = t

                t.write(pcm, 0, pcm.size)
                if (track.isLooping) t.setLoopPoints(0, pcm.size, -1)
                if (myGen != generation.get()) return@launch

                audioTrack = t
                isPlayingState.set(true)
                t.play()

                if (track.isLooping) {
                    while (myGen == generation.get()) delay(100)
                } else {
                    while (myGen == generation.get() &&
                        t.playState == AudioTrack.PLAYSTATE_PLAYING &&
                        t.playbackHeadPosition < pcm.size
                    ) delay(50)
                    finishedNaturally = myGen == generation.get()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "AudioTrack playback error: ${t.message}", t)
            } finally {
                try { local?.stop() } catch (_: Exception) {}
                try { local?.release() } catch (_: Exception) {}
                if (audioTrack === local) audioTrack = null
                if (myGen == generation.get()) isPlayingState.set(false)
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
        try { audioTrack?.stop() } catch (_: Exception) {}
    }
}
