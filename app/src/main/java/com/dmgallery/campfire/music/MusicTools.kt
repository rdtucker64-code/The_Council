package com.dmgallery.campfire.music

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.util.Locale

class MusicTools(
    private val onMusicGenerated: (String, MusicTrack) -> Unit = { _, _ -> }
) : ToolSet {

    companion object {
        /** Every scene and genre the composer knows. */
        val STYLES: List<String> get() = MusicComposer.styleNames()

        fun buildPromptForRequest(userPrompt: String): String = MusicComposer.SPEC_PROMPT

        /** Every call builds a fresh variation (new key, tempo, progression, melody) unless you pass a seed. */
        fun getPresetMml(style: String, seed: Long = System.nanoTime(), targetBpm: Int? = null): String {
            var params = MusicComposer.paramsForStyle(style, seed)
            if (targetBpm != null) params = params.copy(bpm = targetBpm.coerceIn(50, 220))
            return MusicComposer.compose(params)
        }

        /** Free-text prompt -> MML. `spec` is the optional reply from the LLM (see MusicComposer.SPEC_PROMPT). */
        fun composeFromPrompt(prompt: String, spec: String = "", targetBpm: Int? = null): String =
            MusicComposer.compose(MusicComposer.paramsFromPrompt(prompt, spec, targetBpm = targetBpm))

        /** Free-text prompt -> SongComposition (MML + 2-4 word title). */
        fun composeFromPromptWithTitle(prompt: String, spec: String = "", targetBpm: Int? = null): SongComposition {
            val params = MusicComposer.paramsFromPrompt(prompt, spec, targetBpm = targetBpm)
            val mml = MusicComposer.compose(params)
            val title = MusicComposer.extractTitle(spec, prompt)
            return SongComposition(mml = mml, title = title)
        }

        // Old prompt, no longer used by the studio. Kept so existing references still compile.
        const val MUSIC_PROMPT_INSTRUCTIONS = MusicComposerPromptHolder.LEGACY
    }

    @Tool(description = "Generate a 16-bit chiptune music loop (lead melody, harmony, bass and drums) for atmosphere, combat, dungeons, taverns, etc.")
    fun generateMusicLoop(
        @ToolParam(description = "Music style or genre. Scenes: combat, boss, chase, stealth, dungeon, horror, mystery, sad, calm, cozy, tavern, town, adventure, victory, romance, whimsical. Genres: lofi, trap, dubstep, dnb, hiphop, synthwave, edm, metal, rock, funk, soul, jazz, reggae, western, pirate, ambient, classical, orchestral, bluegrass, country. You may combine a genre and a scene in one phrase, e.g. 'hiphop combat' or 'western boss'.") style: String,
        @ToolParam(description = "Target tempo in BPM, e.g. 140. Use 0 to let the composer choose.") tempoBpm: Int
    ): String {
        val cleanStyle = style.lowercase().trim()
        // Exact name -> that style; anything else ("hiphop combat", "spooky western") goes through keyword matching.
        var params = if (cleanStyle in STYLES) MusicComposer.paramsForStyle(cleanStyle) else MusicComposer.paramsFromPrompt(cleanStyle)
        if (tempoBpm in 50..220) params = params.copy(bpm = tempoBpm)

        val mml = MusicComposer.compose(params)
        val track = MusicNotationParser.parseMml("16-Bit $cleanStyle Loop", mml, isLooping = true)
        onMusicGenerated(cleanStyle, track)

        // Keep the reply short: the MML itself is thousands of characters and would flood the model's context.
        val secs = String.format(Locale.US, "%.0f", track.totalDurationMs / 1000.0)
        return "Generated a $secs second $cleanStyle loop at ${params.bpm} BPM with ${track.channels.size} channels (lead, harmony, bass, drums)."
    }
}

private object MusicComposerPromptHolder {
    const val LEGACY = "Legacy prompt unused. Use MusicComposer.SPEC_PROMPT."
}
