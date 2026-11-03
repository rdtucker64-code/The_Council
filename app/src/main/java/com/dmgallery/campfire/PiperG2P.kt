package com.dmgallery.campfire

import android.content.Context
import android.util.Log
import java.text.Normalizer
import java.util.Locale

/**
 * English grapheme-to-phoneme for Piper voices (eSpeak-ng style IPA).
 *
 * Pipeline per word:
 *   1. CMUdict lookup (assets/cmudict.dict)  -> ARPAbet with stress digits
 *   2. morphology on dictionary stems (plurals, -ed, -ing, -ly, -er ...)
 *   3. compound splitting (campfire = camp + fire)
 *   4. letter-to-sound rules for anything else (names, invented words)
 *   then ARPAbet -> IPA, with the stress mark placed right before the vowel,
 *   exactly like eSpeak ("vˈɔɪs", "stˈɑːp", "wˈɜːld").
 *
 * Public API is the same as the old object: normalizeText, wordToIpa, tokenizeToIpa.
 * Call PiperG2P.init(context) once at startup so the dictionary loads in the background.
 */
object PiperG2P {

    const val G_IPA = "ɡ"
    const val R_IPA = "ɹ"

    private const val TAG = "PiperG2P"
    private const val DICT_ASSET = "cmudict.dict"

    @Volatile private var dict: Map<String, String> = emptyMap()
    @Volatile private var loader: Thread? = null

    val isDictionaryLoaded: Boolean get() = dict.isNotEmpty()

    // ---------------------------------------------------------------- dictionary

    @Synchronized
    fun init(context: Context) {
        if (loader != null) return
        val app = context.applicationContext
        loader = Thread({ loadDictionary(app) }, "PiperG2P-dict").apply {
            isDaemon = true
            start()
        }
    }

    private val DICT_NAMES = listOf("cmudict.dict", "cmudict-0.7b", "cmudict.txt", "cmudict")

    private fun loadDictionary(ctx: Context) {
        try {
            val name = DICT_NAMES.firstOrNull { n ->
                try { ctx.assets.open(n).close(); true } catch (_: Throwable) { false }
            }
            if (name == null) {
                Log.e(TAG, "NO DICTIONARY FOUND. Assets root contains: " +
                        (ctx.assets.list("")?.joinToString() ?: "nothing"))
                return
            }
            val map = HashMap<String, String>(160_000)
            ctx.assets.open(name).bufferedReader(Charsets.ISO_8859_1).useLines { lines ->
                for (raw in lines) {
                    if (raw.isEmpty() || raw[0] == ';' || raw[0] == '#') continue
                    val hash = raw.indexOf('#')
                    val line = (if (hash >= 0) raw.substring(0, hash) else raw).trim()
                    val sp = line.indexOf(' ')
                    if (sp <= 0) continue
                    val w = line.substring(0, sp).lowercase(Locale.ROOT)
                    if (w.indexOf('(') >= 0) continue
                    val ph = line.substring(sp + 1).trim()
                    if (ph.isNotEmpty() && !map.containsKey(w)) map[w] = ph
                }
            }
            dict = map
            Log.i(TAG, "Loaded $name: ${map.size} words. journey=${map["journey"]} saved=${map["saved"]} i=${map["i"]}")
        } catch (t: Throwable) {
            Log.e(TAG, "Dictionary load failed: ${t.message}", t)
        }
    }

    private fun awaitDictionary() {
        val t = loader ?: return
        if (t.isAlive) {
            try { t.join(20_000) } catch (_: InterruptedException) {}
        }
    }

    private fun lookup(w: String): List<String>? {
        val raw = OVERRIDES[w] ?: dict[w] ?: return null
        return raw.split(' ')
    }

    /** Words CMUdict lacks or gets wrong for this app. ARPAbet with stress digits. */
    private val OVERRIDES: Map<String, String> = mapOf(
        "a" to "AH0",
        "to" to "T AH0",
        "of" to "AH0 V",
        "gemma" to "JH EH1 M AH0",
        "kiwix" to "K IH1 W IH0 K S",
        "onnx" to "AA1 N IH0 K S",
        "piper" to "P AY1 P ER0",
        "campfire" to "K AE1 M P F AY2 ER0",
        "hmm" to "HH AH1 M",
        "ok" to "OW2 K EY1",
        "okay" to "OW2 K EY1"
    )

    // ---------------------------------------------------------------- text normalisation

    private val ONES = arrayOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
    )
    private val TENS = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    private val LETTER_NAMES = mapOf(
        'A' to "ay", 'B' to "bee", 'C' to "see", 'D' to "dee", 'E' to "ee", 'F' to "eff", 'G' to "jee",
        'H' to "aitch", 'I' to "eye", 'J' to "jay", 'K' to "kay", 'L' to "ell", 'M' to "em", 'N' to "en",
        'O' to "oh", 'P' to "pee", 'Q' to "cue", 'R' to "are", 'S' to "ess", 'T' to "tee", 'U' to "you",
        'V' to "vee", 'W' to "double you", 'X' to "ex", 'Y' to "why", 'Z' to "zee"
    )

    private val SPELLED = setOf(
        "ai", "ui", "tts", "stt", "llm", "dm", "hp", "ac", "dc", "npc", "pc", "gpu", "cpu", "usb",
        "pdf", "tv", "gps", "diy", "hvac", "pvc", "mdf", "xp", "gp", "sp", "cp"
    )

    private val ABBREVIATIONS = mapOf(
        "dr" to "doctor", "mr" to "mister", "mrs" to "missus", "ms" to "miss",
        "vs" to "versus", "etc" to "et cetera"
    )

    private fun below1000(n: Int): String {
        val parts = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h > 0) { parts.add(ONES[h]); parts.add("hundred") }
        if (r > 0) {
            if (r < 20) parts.add(ONES[r])
            else {
                parts.add(TENS[r / 10])
                if (r % 10 > 0) parts.add(ONES[r % 10])
            }
        }
        return parts.joinToString(" ")
    }

    private fun cardinal(n: Long): String {
        if (n == 0L) return "zero"
        val parts = ArrayList<String>()
        var rest = n
        val scales = longArrayOf(1_000_000_000L, 1_000_000L, 1_000L)
        val names = arrayOf("billion", "million", "thousand")
        for (k in scales.indices) {
            val q = rest / scales[k]
            if (q > 0) {
                parts.add(below1000(q.toInt()))
                parts.add(names[k])
                rest %= scales[k]
            }
        }
        if (rest > 0) parts.add(below1000(rest.toInt()))
        return parts.joinToString(" ")
    }

    private fun spokenNumber(raw: String): String {
        val s = raw.replace(",", "")
        val dot = s.indexOf('.')
        val intPart = if (dot >= 0) s.substring(0, dot) else s
        val frac = if (dot >= 0) s.substring(dot + 1) else ""
        val intWords = if (intPart.length > 12) {
            intPart.map { ONES[it - '0'] }.joinToString(" ")
        } else {
            cardinal(intPart.toLong())
        }
        return if (frac.isEmpty()) intWords
        else intWords + " point " + frac.map { ONES[it - '0'] }.joinToString(" ")
    }

    private fun ordinalize(words: String): String {
        val idx = words.lastIndexOf(' ')
        val head = if (idx >= 0) words.substring(0, idx + 1) else ""
        val last = if (idx >= 0) words.substring(idx + 1) else words
        val o = when (last) {
            "one" -> "first"
            "two" -> "second"
            "three" -> "third"
            "five" -> "fifth"
            "eight" -> "eighth"
            "nine" -> "ninth"
            "twelve" -> "twelfth"
            else -> if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        }
        return head + o
    }

    /**
     * Turns raw chat text into plain lowercase words and , . ! ? ; : punctuation.
     */
    fun normalizeText(raw: String): String {
        awaitDictionary()

        var t = raw
            .replace('\u2019', '\'').replace('\u2018', '\'')
            .replace('\u201C', '"').replace('\u201D', '"')
            .replace("\u2026", ".").replace('\u00A0', ' ')
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

        t = t.replace("D&D", " dee and dee ")

        // Spell out acronyms such as NPC, DM, HP, AI
        val canGuess = dict.isNotEmpty()
        t = Regex("\\b[A-Z]{2,5}\\b").replace(t) { m ->
            val lc = m.value.lowercase(Locale.ROOT)
            if (lc in SPELLED || (canGuess && lookup(lc) == null)) {
                m.value.map { LETTER_NAMES[it] ?: "" }.joinToString(" ", prefix = " ", postfix = " ")
            } else m.value
        }

        // Money, percent, ordinals, numbers
        t = Regex("""\$\s?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{2}))?""").replace(t) { m ->
            val d = m.groupValues[1].replace(",", "")
            val unit = if (d.toLongOrNull() == 1L) "dollar" else "dollars"
            val cents = m.groupValues[2]
            val centsText = if (cents.isNotEmpty() && cents != "00") {
                " and " + spokenNumber(cents.trimStart('0').ifEmpty { "0" }) + " cents"
            } else ""
            " " + spokenNumber(d) + " " + unit + centsText + " "
        }
        t = Regex("""(\d[\d,]*(?:\.\d+)?)\s?%""").replace(t) { m ->
            " " + spokenNumber(m.groupValues[1].trimEnd(',')) + " percent "
        }
        t = Regex("""\b(\d+)(?:st|nd|rd|th)\b""", RegexOption.IGNORE_CASE).replace(t) { m ->
            " " + ordinalize(spokenNumber(m.groupValues[1])) + " "
        }
        t = Regex("""(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?""").replace(t) { m ->
            " " + spokenNumber(m.value) + " "
        }

        // Symbols
        t = t.replace(Regex("[\\u2014\\u2013]+"), ", ")
            .replace("&", " and ")
            .replace("+", " plus ")
            .replace("=", " equals ")
            .replace("@", " at ")
            .replace("#", " number ")
            .replace("%", " percent ")
            .replace("/", " ")

        t = t.lowercase(Locale.ROOT)
        t = Regex("\\b(dr|mr|mrs|ms|vs|etc)\\b").replace(t) { ABBREVIATIONS[it.value] ?: it.value }

        t = t.replace(Regex("(?<=[a-z])-(?=[a-z])"), " ")
        t = t.replace(Regex("[^a-z',.!?;:\\s]"), " ")
        t = t.replace(Regex("\\s+([,.!?;:])"), "$1")
        t = t.replace(Regex("([,.!?;:])(?:\\s*[,.!?;:])+"), "$1")
        t = t.replace(Regex("\\s+"), " ")
        return t.trim()
    }

    // ---------------------------------------------------------------- phone helpers

    private val VOWEL_BASES = setOf(
        "AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW"
    )
    private val SIBILANT = setOf("S", "Z", "SH", "ZH", "CH", "JH")
    private val VOICELESS_S = setOf("P", "T", "K", "F", "TH")
    private val VOICELESS_ED = setOf("P", "K", "F", "TH", "S", "SH", "CH")

    private fun baseOf(p: String): String = p.trimEnd('0', '1', '2')
    private fun isVowelPhone(p: String): Boolean = baseOf(p) in VOWEL_BASES

    private fun addS(p: List<String>): List<String> {
        if (p.isEmpty()) return p
        val last = p.last()
        return p + when {
            last in SIBILANT -> listOf("IH0", "Z")
            last in VOICELESS_S -> listOf("S")
            else -> listOf("Z")
        }
    }

    private fun addEd(p: List<String>): List<String> {
        if (p.isEmpty()) return p
        val last = p.last()
        return p + when {
            last == "T" || last == "D" -> listOf("IH0", "D")
            last in VOICELESS_ED -> listOf("T")
            else -> listOf("D")
        }
    }

    // ---------------------------------------------------------------- word -> phones

    private fun phonesFor(word: String): List<String> {
        if (word.isEmpty()) return emptyList()

        if (word.indexOf('\'') >= 0) {
            lookup(word)?.let { return it }
            return when {
                word.endsWith("'s") -> addS(phonesFor(word.dropLast(2)))
                word.endsWith("'ll") -> phonesFor(word.dropLast(3)) + listOf("AH0", "L")
                word.endsWith("'ve") -> phonesFor(word.dropLast(3)) + listOf("AH0", "V")
                word.endsWith("'re") -> phonesFor(word.dropLast(3)) + listOf("ER0")
                word.endsWith("'d") -> phonesFor(word.dropLast(2)) + listOf("D")
                else -> phonesFor(word.replace("'", ""))
            }
        }

        lookup(word)?.let { return it }
        morph(word)?.let { return it }
        compound(word)?.let { return it }
        return rules(word)
    }

    private fun morph(w: String): List<String>? {
        val n = w.length
        if (n < 4) return null

        fun find(base: String): List<String>? {
            if (base.length < 2) return null
            lookup(base)?.let { return it }
            lookup(base + "e")?.let { return it }
            if (base.length > 2 && base[base.length - 1] == base[base.length - 2]) {
                lookup(base.dropLast(1))?.let { return it }
            }
            return null
        }

        if (w.endsWith("ies") && n > 4) lookup(w.dropLast(3) + "y")?.let { return addS(it) }
        if (w.endsWith("es")) {
            lookup(w.dropLast(2))?.let { return addS(it) }
            lookup(w.dropLast(1))?.let { return addS(it) }
        }
        if (w.endsWith("s") && !w.endsWith("ss")) lookup(w.dropLast(1))?.let { return addS(it) }

        if (w.endsWith("ied")) lookup(w.dropLast(3) + "y")?.let { return addEd(it) }
        if (w.endsWith("ed")) find(w.dropLast(2))?.let { return addEd(it) }
        if (w.endsWith("ing")) find(w.dropLast(3))?.let { return it + listOf("IH0", "NG") }

        val suffixes = listOf(
            "ness" to listOf("N", "AH0", "S"),
            "less" to listOf("L", "AH0", "S"),
            "ment" to listOf("M", "AH0", "N", "T"),
            "ful" to listOf("F", "AH0", "L"),
            "ly" to listOf("L", "IY0"),
            "est" to listOf("IH0", "S", "T"),
            "ers" to listOf("ER0", "Z"),
            "er" to listOf("ER0")
        )
        for ((suf, ph) in suffixes) {
            if (w.endsWith(suf) && n - suf.length >= 3) {
                find(w.dropLast(suf.length))?.let { return it + ph }
            }
        }
        return null
    }

    private fun compound(w: String): List<String>? {
        val n = w.length
        if (n < 6) return null
        var best: Pair<List<String>, List<String>>? = null
        var bestScore = 0
        for (k in 3..(n - 3)) {
            val l = lookup(w.substring(0, k)) ?: continue
            val r = lookup(w.substring(k)) ?: continue
            val score = minOf(k, n - k)
            if (score > bestScore) {
                bestScore = score
                best = l to r
            }
        }
        val b = best ?: return null
        return b.first + b.second.map { if (it.endsWith("1")) it.dropLast(1) + "2" else it }
    }

    /** Letter-to-sound fallback for words that are in no dictionary. Output is ARPAbet. */
    private fun rules(wordIn: String): List<String> {
        val w = wordIn.lowercase(Locale.ROOT).filter { it in 'a'..'z' }
        if (w.isEmpty()) return emptyList()

        if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")) {
            return addS(rules(w.dropLast(1)))
        }
        if (w.length > 4 && w.endsWith("ed")) {
            return addEd(rules(w.dropLast(2)))
        }

        val n = w.length
        val out = ArrayList<String>()
        var i = 0

        fun v(k: Int): Boolean = k in 0 until n && w[k] in "aeiouy"
        fun at(k: Int): Char = if (k in 0 until n) w[k] else ' '
        fun longAt(k: Int): Boolean = k + 2 == n - 1 && w[n - 1] == 'e' && !v(k + 1)
        fun sw(p: String): Boolean = w.startsWith(p, i)
        fun emit(len: Int, vararg p: String) {
            for (x in p) out.add(x)
            i += len
        }

        while (i < n) {
            val c = w[i]

            // doubled consonant letters make one sound
            if (!v(i) && c != 'c' && i + 1 < n && w[i + 1] == c) {
                i++
                continue
            }

            when {
                sw("tch") -> emit(3, "CH")
                sw("dge") && i + 3 == n -> emit(3, "JH")
                sw("dg") -> emit(2, "JH")
                sw("igh") -> emit(3, "AY")
                sw("eigh") -> emit(4, "EY")
                sw("augh") -> emit(4, "AO")
                sw("ough") -> emit(4, "OW")
                sw("tion") || sw("sion") ->
                    emit(4, if (c == 's' && i > 0 && v(i - 1)) "ZH" else "SH", "AH0", "N")
                sw("cious") || sw("tious") -> emit(5, "SH", "AH0", "S")
                sw("ture") && i + 4 == n -> emit(4, "CH", "ER0")
                sw("all") -> emit(3, "AO", "L")
                sw("alk") -> emit(3, "AO", "K")
                sw("old") && i + 3 == n -> emit(3, "OW", "L", "D")
                sw("ild") && i + 3 == n -> emit(3, "AY", "L", "D")
                sw("ind") && i + 3 == n -> emit(3, "AY", "N", "D")
                sw("are") && i + 3 == n -> emit(3, "EH", "R")
                sw("ire") && i + 3 == n -> emit(3, "AY", "ER0")
                sw("ore") && i + 3 == n -> emit(3, "AO", "R")
                sw("ure") && i + 3 == n -> emit(3, "UH", "R")
                sw("ere") && i + 3 == n -> emit(3, "IH", "R")
                sw("ph") -> emit(2, "F")
                sw("wh") -> emit(2, "W")
                sw("ck") -> emit(2, "K")
                sw("sh") -> emit(2, "SH")
                sw("ch") -> emit(2, "CH")
                sw("th") -> emit(2, "TH")
                i == 0 && sw("kn") -> emit(2, "N")
                i == 0 && sw("wr") -> emit(2, "R")
                sw("gh") -> if (i == 0) emit(2, "G") else emit(2)
                sw("ng") -> emit(2, "NG")
                sw("nk") -> emit(2, "NG", "K")
                sw("qu") -> emit(2, "K", "W")
                sw("ee") || sw("ea") -> emit(2, "IY")
                sw("oo") -> emit(2, "UW")
                sw("ou") -> emit(2, "AW")
                sw("ow") -> emit(2, "OW")
                sw("oi") || sw("oy") -> emit(2, "OY")
                sw("ai") || sw("ay") -> emit(2, "EY")
                sw("oa") -> emit(2, "OW")
                sw("au") || sw("aw") -> emit(2, "AO")
                sw("ew") -> emit(2, "UW")
                sw("ie") -> emit(2, "IY")
                sw("ei") -> emit(2, "EY")
                sw("ar") -> emit(2, "AA", "R")
                sw("or") -> emit(2, "AO", "R")
                sw("er") || sw("ir") || sw("ur") -> emit(2, "ER")
                else -> {
                    when (c) {
                        'a' -> out.add(if (longAt(i)) "EY" else "AE")
                        'e' -> {
                            val silentFinal = i == n - 1 && n > 2 && !v(i - 1)
                            if (!silentFinal) out.add(if (longAt(i)) "IY" else "EH")
                        }
                        'i' -> out.add(if (longAt(i)) "AY" else "IH")
                        'o' -> out.add(if (longAt(i) || i == n - 1) "OW" else "AA")
                        'u' -> out.add(if (longAt(i)) "UW" else "AH")
                        'y' -> when {
                            i == 0 -> out.add("Y")
                            i == n - 1 -> out.add(if (n <= 3) "AY" else "IY0")
                            else -> out.add("IH")
                        }
                        'c' -> if (at(i + 1) in "eiy") out.add("S") else {
                            if (at(i + 1) == 'c' && at(i + 2) in "eiy") {
                                out.add("K"); out.add("S"); i++
                            } else out.add("K")
                        }
                        'g' -> out.add(if (i > 0 && at(i + 1) in "eiy") "JH" else "G")
                        'x' -> { out.add("K"); out.add("S") }
                        's' -> out.add(if (i > 0 && v(i - 1) && v(i + 1)) "Z" else "S")
                        'l' -> {
                            if (i + 2 == n && w[n - 1] == 'e' && i > 0 && !v(i - 1)) {
                                out.add("AH0"); out.add("L"); i++
                            } else out.add("L")
                        }
                        'b' -> out.add("B")
                        'd' -> out.add("D")
                        'f' -> out.add("F")
                        'h' -> out.add("HH")
                        'j' -> out.add("JH")
                        'k' -> out.add("K")
                        'm' -> out.add("M")
                        'n' -> out.add("N")
                        'p' -> out.add("P")
                        'q' -> out.add("K")
                        'r' -> out.add("R")
                        't' -> out.add("T")
                        'v' -> out.add("V")
                        'w' -> out.add("W")
                        'z' -> out.add("Z")
                        else -> {}
                    }
                    i++
                }
            }
        }
        return assignStress(out, w)
    }

    /** Gives stress digits to vowels that the rules left bare. */
    private fun assignStress(raw: List<String>, w: String): List<String> {
        val open = raw.indices.filter { isVowelPhone(raw[it]) && raw[it].last().isLetter() }
        if (open.isEmpty()) return raw

        var primary = open.first()
        if (open.size >= 2 && w.length > 4 &&
            (w.startsWith("be") || w.startsWith("de") || w.startsWith("re") || w.startsWith("ex"))
        ) {
            primary = open[1]
        }

        val out = raw.toMutableList()
        for (idx in open) {
            val b = raw[idx]
            out[idx] = when {
                idx == primary -> b + "1"
                idx < primary -> if (b == "EH" || b == "IH") "IH0" else "AH0"
                b == "AY" || b == "EY" || b == "OW" || b == "OY" || b == "AW" -> b + "2"
                b == "ER" -> "ER0"
                b == "IY" -> "IY0"
                b == "IH" -> "IH0"
                else -> "AH0"
            }
        }
        return out
    }

    // ---------------------------------------------------------------- phones -> IPA

    private val CONSONANT_IPA = mapOf(
        "B" to "b", "CH" to "tʃ", "D" to "d", "DH" to "ð", "F" to "f", "G" to G_IPA, "HH" to "h",
        "JH" to "dʒ", "K" to "k", "L" to "l", "M" to "m", "N" to "n", "NG" to "ŋ", "P" to "p",
        "R" to R_IPA, "S" to "s", "SH" to "ʃ", "T" to "t", "TH" to "θ", "V" to "v", "W" to "w",
        "Y" to "j", "Z" to "z", "ZH" to "ʒ"
    )

    private fun vowelIpa(base: String, stress: Int): String? = when (base) {
        "AA" -> "ɑː"
        "AE" -> "æ"
        "AH" -> if (stress == 0) "ə" else "ʌ"
        "AO" -> "ɔː"
        "AW" -> "aʊ"
        "AY" -> "aɪ"
        "EH" -> "ɛ"
        "ER" -> if (stress == 0) "ɚ" else "ɜː"
        "EY" -> "eɪ"
        "IH" -> "ɪ"
        "IY" -> if (stress == 0) "i" else "iː"
        "OW" -> "oʊ"
        "OY" -> "ɔɪ"
        "UH" -> "ʊ"
        "UW" -> "uː"
        else -> null
    }

    private val FUNCTION_WORDS = setOf(
        "the", "a", "an", "and", "of", "to", "in", "is", "it", "for", "on", "at", "as", "with",
        "by", "from", "or", "but", "are", "was", "were", "be", "been", "his", "her", "him", "he",
        "she", "we", "you", "your", "my", "me", "us", "our", "their", "them", "they", "its", "if",
        "so", "than", "then", "can", "will", "would", "should", "could", "has", "have", "had",
        "do", "does", "did", "am", "i", "there"
    )

    private fun phonesToIpa(phones: List<String>, unstressed: Boolean): String {
        val sb = StringBuilder()
        for (p in phones) {
            if (p.isEmpty()) continue
            val base = baseOf(p)
            if (base in VOWEL_BASES) {
                var stress = if (p.last().isDigit()) p.last() - '0' else -1
                if (unstressed && stress > 0) stress = 0
                if (stress == 1) sb.append('ˈ') else if (stress == 2) sb.append('ˌ')
                sb.append(vowelIpa(base, stress) ?: "")
            } else {
                sb.append(CONSONANT_IPA[base] ?: "")
            }
        }
        return sb.toString()
    }

    /** One English word to eSpeak-style IPA with stress marks. */
    fun wordToIpa(word: String): String {
        val lower = word.lowercase(Locale.ROOT).replace('\u2019', '\'')
        if (lower.isEmpty()) return ""
        awaitDictionary()
        val phones = phonesFor(lower)
        return phonesToIpa(phones, lower in FUNCTION_WORDS)
    }

    /**
     * Splits already-normalised text into tokens: one IPA string per word, " " between words,
     * and single punctuation characters (, . ! ? ; :).
     */
    fun tokenizeToIpa(text: String): List<String> {
        awaitDictionary()
        val result = ArrayList<String>()
        val rx = Regex("[A-Za-z]+(?:'[A-Za-z]+)*|[,.!?;:]|\\s+")
        for (m in rx.findAll(text)) {
            val tok = m.value
            val c = tok[0]
            when {
                c.isWhitespace() -> if (result.isNotEmpty() && result.last() != " ") result.add(" ")
                c.isLetter() -> result.add(wordToIpa(tok))
                else -> result.add(tok)
            }
        }
        while (result.isNotEmpty() && result.last() == " ") result.removeAt(result.lastIndex)
        Log.d(TAG, "ipa: " + result.joinToString(""))
        return result
    }
}
