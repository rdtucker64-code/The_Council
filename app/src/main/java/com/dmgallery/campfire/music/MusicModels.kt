package com.dmgallery.campfire.music

enum class Waveform {
    SQUARE,     // Pulse wave (duty cycle set per note)
    SAWTOOTH,   // Rich synth bass & lead
    TRIANGLE,   // Smooth bassline & flute-like lead
    NOISE,      // Pitched noise
    SINE        // Pure warm tone
}

enum class DrumType { KICK, SNARE, HAT, CRASH, TOM_HI, TOM_LO }

enum class ChannelRole { LEAD, HARMONY, BASS, DRUMS }

data class SynthNote(
    val frequencyHz: Double,
    val durationMs: Long,
    val volume: Float = 0.8f,
    val waveform: Waveform = Waveform.SQUARE,
    val attackMs: Long = 5,
    val releaseMs: Long = 30,
    val decayMs: Long = 0,            // time to fall from peak to sustainLevel
    val sustainLevel: Float = 1f,     // 0..1
    val duty: Float = 0.5f,           // pulse width for SQUARE
    val gate: Float = 1f,             // fraction of durationMs that actually sounds (articulation)
    val vibrato: Boolean = false,
    val overdrive: Boolean = false,
    val drums: List<DrumType> = emptyList(),
    val chordFrequencies: List<Double> = emptyList(),
    val instrument: Int = 0,
    val filterCutoffHz: Double = 18000.0,
    val lfoRateHz: Double = 0.0,
    val slideSemitones: Double = 0.0,
    val detuneCents: Double = 0.0
) {
    val isRest: Boolean get() = frequencyHz <= 0.0 && chordFrequencies.isEmpty() && drums.isEmpty()
    val allFrequencies: List<Double> get() = if (chordFrequencies.isNotEmpty()) chordFrequencies else if (frequencyHz > 0.0) listOf(frequencyHz) else emptyList()
}

data class MusicChannel(
    val name: String = "Lead",
    val defaultWaveform: Waveform = Waveform.SQUARE,
    val notes: List<SynthNote>,
    val role: ChannelRole = ChannelRole.LEAD,
    val volume: Float = 0.5f          // channel mix level
)

data class MusicTrack(
    val title: String,
    val bpm: Int = 120,
    val channels: List<MusicChannel> = emptyList(),
    val isLooping: Boolean = true,
    val swingPercent: Float = 0f,
    val styleName: String = ""
) {
    val totalDurationMs: Long get() = channels.maxOfOrNull { chan -> chan.notes.sumOf { it.durationMs } } ?: 0L
}

data class SavedSongItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String,
    val mmlCode: String,
    val source: String = "User"
)

object MusicStore {
    private const val PREFS_NAME = "campfire_music_store"
    private const val KEY_SONGS = "saved_songs"

    fun getAll(context: android.content.Context): List<SavedSongItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_SONGS, null)
        if (jsonStr.isNullOrBlank()) {
            val defaultSongs = getDefaultPresets()
            saveAll(context, defaultSongs)
            return defaultSongs
        }
        return try {
            val array = org.json.JSONArray(jsonStr)
            val result = mutableListOf<SavedSongItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result.add(
                    SavedSongItem(
                        id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                        title = obj.optString("title", "Untitled"),
                        mmlCode = obj.optString("mmlCode", ""),
                        source = obj.optString("source", "User")
                    )
                )
            }
            if (result.isEmpty()) getDefaultPresets() else result
        } catch (e: Exception) {
            getDefaultPresets()
        }
    }

    fun add(context: android.content.Context, song: SavedSongItem) {
        val songs = getAll(context).toMutableList()
        songs.removeAll { it.id == song.id }
        songs.add(song)
        saveAll(context, songs)
    }

    fun update(context: android.content.Context, song: SavedSongItem) {
        val songs = getAll(context).toMutableList()
        val idx = songs.indexOfFirst { it.id == song.id }
        if (idx != -1) {
            songs[idx] = song
        } else {
            songs.add(song)
        }
        saveAll(context, songs)
    }

    fun remove(context: android.content.Context, id: String) {
        val songs = getAll(context).toMutableList()
        songs.removeAll { it.id == id }
        saveAll(context, songs)
    }

    private fun saveAll(context: android.content.Context, songs: List<SavedSongItem>) {
        val array = org.json.JSONArray()
        for (song in songs) {
            val obj = org.json.JSONObject().apply {
                put("id", song.id)
                put("title", song.title)
                put("mmlCode", song.mmlCode)
                put("source", song.source)
            }
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SONGS, array.toString())
            .apply()
    }

    private fun getDefaultPresets(): List<SavedSongItem> {
        return listOf(
            SavedSongItem(
                id = "preset_combat",
                title = "Combat Preset",
                mmlCode = MusicComposer.getPresetMml("combat"),
                source = "Preset"
            ),
            SavedSongItem(
                id = "preset_tavern",
                title = "Tavern Preset",
                mmlCode = MusicComposer.getPresetMml("tavern"),
                source = "Preset"
            ),
            SavedSongItem(
                id = "preset_boss",
                title = "Boss Preset",
                mmlCode = MusicComposer.getPresetMml("boss"),
                source = "Preset"
            ),
            SavedSongItem(
                id = "preset_victory",
                title = "Victory Preset",
                mmlCode = MusicComposer.getPresetMml("victory"),
                source = "Preset"
            )
        )
    }
}
