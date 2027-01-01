package com.dmgallery.campfire.kokoro

import android.content.Context
import com.dmgallery.campfire.PiperG2P

/**
 * English G2P adapter for Kokoro-82M.
 *
 * Reuses Campfire's existing `PiperG2P` (which loads `assets/cmudict.dict`, ~3.6 MB,
 * CMU Pronouncing Dictionary — permissive BSD-like license, plus morphology, compound
 * splitting, and letter-to-sound rules). No new G2P binaries or assets are added.
 *
 * Known limitations:
 *  - Outputs General American pronunciations even for British (`bf_`/`bm_`) voices.
 *  - Unknown proper nouns and invented words fall back to `PiperG2P` letter-to-sound rules.
 *  - Not `espeak-ng` / `misaki`, so subtle heteronyms ("read", "lead") and some prosody
 *    markers differ from upstream Python `kokoro`.
 */
object KokoroG2P {

    data class PhonemizedResult(
        val tokenIds: LongArray,
        val ipaPreview: String
    )

    private val DIMENSION_RX = Regex("""\b(\d+)\s*[xX\u00D7]\s*(\d+)\b""")
    private val CODE_SECTION_RX = Regex("""\b([A-Za-z])(\d+(?:\.\d+)*)\b""")
    private val UNDERSCORE_RX = Regex("""_""")
    private val CAMEL_CASE_RX = Regex("""([a-z])([A-Z])""")
    private val BACKTICK_RX = Regex("""`""")
    private val PARENS_EMPTY_RX = Regex("""\(\s*\)""")

    private val DIGIT_WORDS = arrayOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
    )

    private val LETTER_WORDS = mapOf(
        'A' to "ay", 'B' to "bee", 'C' to "see", 'D' to "dee", 'E' to "ee", 'F' to "eff",
        'G' to "jee", 'H' to "aitch", 'I' to "eye", 'J' to "jay", 'K' to "kay", 'L' to "ell",
        'M' to "em", 'N' to "en", 'O' to "oh", 'P' to "pee", 'Q' to "cue", 'R' to "are",
        'S' to "ess", 'T' to "tee", 'U' to "you", 'V' to "vee", 'W' to "double you",
        'X' to "ex", 'Y' to "why", 'Z' to "zee"
    )

    fun init(context: Context) {
        PiperG2P.init(context)
    }

    /**
     * Pre-normalizes construction/code terms that plain number/text normalizers flatten poorly,
     * before handing the text to `PiperG2P.normalizeText`.
     */
    fun preNormalize(raw: String): String {
        var t = raw
        // Strip markdown backticks and empty function parens like `calcHeaderSpan()`
        t = t.replace(BACKTICK_RX, "")
        t = t.replace(PARENS_EMPTY_RX, "")
        // Dimensions: "2x6 studs" -> "2 by 6 studs"
        t = DIMENSION_RX.replace(t) { m ->
            "${m.groupValues[1]} by ${m.groupValues[2]}"
        }
        // Alphanumeric code references: "R602.7" -> "are six zero two point seven"
        t = CODE_SECTION_RX.replace(t) { m ->
            val letter = m.groupValues[1][0].uppercaseChar()
            val letterWord = LETTER_WORDS[letter] ?: m.groupValues[1]
            val digits = m.groupValues[2].map { ch ->
                when (ch) {
                    '.' -> "point"
                    in '0'..'9' -> DIGIT_WORDS[ch - '0']
                    else -> ch.toString()
                }
            }.joinToString(" ")
            " $letterWord $digits "
        }
        // Split snake_case and camelCase code identifiers so G2P reads words, not gibberish
        t = t.replace(UNDERSCORE_RX, " ")
        t = CAMEL_CASE_RX.replace(t) { m -> "${m.groupValues[1]} ${m.groupValues[2]}" }
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Full text -> Kokoro token IDs using `PiperG2P` + the model's `vocab` map.
     */
    fun textToTokenIds(text: String, vocab: Map<String, Int>): PhonemizedResult {
        val pre = preNormalize(text)
        val normalized = PiperG2P.normalizeText(pre)
        val ipaTokens = PiperG2P.tokenizeToIpa(normalized)
        return ipaTokensToIds(ipaTokens, vocab)
    }

    /**
     * Maps PiperG2P's IPA tokens to Kokoro token IDs wrapped with BOS/EOS `0L`.
     * Pure JVM function so it can be unit-tested with a synthetic vocab map.
     */
    fun ipaTokensToIds(
        ipaTokens: List<String>,
        vocab: Map<String, Int>,
        maxTokens: Int = KokoroCatalog.MAX_PHONEME_TOKENS
    ): PhonemizedResult {
        val rawIpa = ipaTokens.joinToString("")
        val ids = ArrayList<Long>(rawIpa.length + 2)
        ids.add(0L) // BOS

        val normalizedIpa = normalizeIpaForKokoro(rawIpa)
        var i = 0
        while (i < normalizedIpa.length && ids.size - 1 < maxTokens) {
            // Try 2-char match first (for affricates/diphthongs if present in vocab)
            var matched = false
            if (i + 2 <= normalizedIpa.length) {
                val two = normalizedIpa.substring(i, i + 2)
                val id = vocab[two]
                if (id != null) {
                    ids.add(id.toLong())
                    i += 2
                    matched = true
                }
            }
            if (!matched) {
                val ch = normalizedIpa[i]
                val s = ch.toString()
                val direct = vocab[s]
                if (direct != null) {
                    ids.add(direct.toLong())
                } else {
                    val alias = aliasFor(ch, vocab)
                    if (alias != null) {
                        ids.add(alias.toLong())
                    }
                }
                i++
            }
        }

        ids.add(0L) // EOS
        return PhonemizedResult(
            tokenIds = ids.toLongArray(),
            ipaPreview = normalizedIpa
        )
    }

    private fun normalizeIpaForKokoro(ipa: String): String {
        return ipa
            .replace("tʃ", "ʧ")
            .replace("dʒ", "ʤ")
            .replace("ɡ", "ɡ")
            .replace("ɹ", "ɹ")
    }

    private fun aliasFor(ch: Char, vocab: Map<String, Int>): Int? {
        return when (ch) {
            'g' -> vocab["ɡ"]
            'ɡ' -> vocab["g"]
            'r' -> vocab["ɹ"]
            'ɹ' -> vocab["r"]
            'ʧ' -> vocab["t"]
            'ʤ' -> vocab["d"]
            'ɚ' -> vocab["ə"]
            'ː' -> null
            else -> vocab[ch.lowercaseChar().toString()]
        }
    }
}
