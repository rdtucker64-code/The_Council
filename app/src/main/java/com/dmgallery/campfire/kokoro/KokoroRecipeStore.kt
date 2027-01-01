package com.dmgallery.campfire.kokoro

import android.content.Context

/**
 * Persists the last audition recipe (voice A, voice B, blend %, speed) in SharedPreferences.
 */
class KokoroRecipeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): KokoroRecipe {
        return KokoroRecipe.deserialize(prefs.getString(KEY_RECIPE, null))
    }

    fun save(recipe: KokoroRecipe) {
        prefs.edit().putString(KEY_RECIPE, recipe.normalized().serialize()).apply()
    }

    companion object {
        private const val PREFS_NAME = "kokoro_spike_prefs"
        private const val KEY_RECIPE = "last_recipe"
    }
}
