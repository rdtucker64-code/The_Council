package com.dmgallery.campfire

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.ln

data class CodeBookSection(
    val sectionId: String,
    val title: String,
    val body: String,
    val entryPath: String,
    val archiveName: String
)

data class CleanedCodeQuery(
    val rawQuery: String,
    val sectionRef: String?,
    val isTableRef: Boolean,
    val keywords: List<String>,
    val cleanedQueryString: String,
    val spanHint: String?
)

/**
 * Cleans natural-language building code questions in the app so small LLMs (like Gemma E2B/E4B)
 * do not need to rewrite questions into perfect search queries:
 * 1. Detects direct IRC/ICC section or table references (e.g. "R602.7", "R602.7.5", "Table R602.7(1)").
 * 2. Strips conversational filler, question words, and mangled dimension tokens (like "41 inch" or "4x").
 * 3. Extracts a span conversion hint when inch measurements >= 12" are present (e.g. 41" -> 3.42 ft -> 4 ft row).
 */
object CodeBookQueryCleaner {

    // Matches explicit IRC/IBC section or table numbers such as R602.7, R602.7.5, Table R602.7(1), N1102.1.2, E3601.1
    private val EXPLICIT_SECTION_REGEX = Regex(
        """(?i)\b(table\s+|section\s+|sec\.?\s*)?([RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)*(?:\([0-9A-Za-z]+\)|\b))"""
    )

    // Matches numeric section/table references when preceded by "section", "sec", or "table" (e.g. "section 602.7.5")
    private val NUMERIC_SECTION_REGEX = Regex(
        """(?i)\b(table|section|sec\.?)\s+(\d{3,4}(?:\.\d+)+(?:\([0-9A-Za-z]+\)|\b))"""
    )

    // Matches inch measurements like "41 inch", "41 inches", "41 in", "41-inch", or "41\""
    private val INCH_MEASUREMENT_REGEX = Regex(
        """(?i)\b(\d+(?:\.\d+)?)\s*(?:-\s*)?(?:inches|inch|in\b|")"""
    )

    // Mangled dimension tokens produced by small models (e.g. "4x", "6x") or raw dimensions ("41in", "4ft")
    private val DIMENSION_TOKEN_REGEX = Regex(
        """(?i)^(?:\d+(?:\.\d+)?(?:x\d*)?|\d+(?:\.\d+)?(?:ft|in|inch|inches|feet|mm|cm|m|mph|psf|psi|lb|lbs)|x\d+)$"""
    )

    val FILLER_WORDS = setOf(
        "a", "an", "the", "and", "or", "but", "if", "in", "on", "at", "to", "for", "of", "with", "by",
        "from", "as", "into", "about", "like", "over", "under", "between", "through", "during", "before",
        "after", "above", "below", "up", "down", "out", "off", "per", "according",
        "how", "many", "much", "what", "whats", "which", "who", "whom", "whose", "where", "when", "why",
        "is", "are", "was", "were", "be", "been", "being", "am",
        "do", "does", "did", "done", "doing",
        "have", "has", "had", "having",
        "can", "could", "shall", "should", "will", "would", "may", "might", "must",
        "i", "me", "my", "mine", "we", "us", "our", "ours", "you", "your", "yours",
        "he", "him", "his", "she", "her", "hers", "it", "its", "they", "them", "their", "theirs",
        "this", "that", "these", "those", "there", "here",
        "need", "needs", "needed", "require", "requires", "required", "requirement", "requirements",
        "minimum", "maximum", "min", "max", "number", "amount", "count", "total", "size", "sizes", "sizing",
        "use", "used", "using", "get", "got", "make", "made", "put", "go", "goes", "going",
        "code", "codes", "book", "irc", "icc", "ibc", "building", "residential", "international",
        "standard", "standards", "rule", "rules", "regulation", "regulations",
        "section", "sections", "sec", "chapter", "chapters", "part", "page", "pages", "article", "table", "tables",
        "tell", "show", "find", "search", "lookup", "look", "check", "give", "please", "help",
        "question", "answer", "allowed", "allow", "long", "wide", "tall", "high", "deep", "big", "small",
        "inch", "inches", "in", "foot", "feet", "ft", "yard", "yards", "yd"
    )

    private val CODE_QUESTION_KEYWORDS = setOf(
        "jack stud", "jack studs", "king stud", "king studs", "cripple stud",
        "header span", "girder span", "rafter span", "joist span", "ceiling joist",
        "floor joist", "ridge board", "ridge beam", "ledger board", "wall bracing",
        "braced wall", "anchor bolt", "sill plate", "sole plate", "top plate",
        "double top plate", "stud spacing", "fireblocking", "draftstopping",
        "fire barrier", "fire-rated", "fire rated", "dwelling unit separation",
        "stair riser", "stair tread", "handrail", "guardrail", "egress window",
        "footing depth", "footing width", "frost line", "building code", "irc", "icc"
    )

    fun looksLikeCodeBookQuery(query: String, userPrompt: String = ""): Boolean {
        val combined = "$query $userPrompt".lowercase(Locale.ROOT)
        if (EXPLICIT_SECTION_REGEX.containsMatchIn(combined)) return true
        if (CODE_QUESTION_KEYWORDS.any { combined.contains(it) }) return true
        val hasFramingNoun = combined.contains("stud") || combined.contains("header") ||
                combined.contains("joist") || combined.contains("rafter") ||
                combined.contains("footing") || combined.contains("girder") ||
                combined.contains("bearing wall") || combined.contains("load bearing") ||
                combined.contains("load-bearing")
        val hasCodeOrSpan = combined.contains("span") || combined.contains("code") ||
                combined.contains("irc") || combined.contains("table") ||
                combined.contains("how many") || combined.contains("minimum") ||
                combined.contains("size") || combined.contains("opening") ||
                combined.contains("ply") || combined.contains("snow load") ||
                combined.contains("truss") ||
                Regex("""\b2x(?:4|6|8|10|12)\b""").containsMatchIn(combined)
        return hasFramingNoun && hasCodeOrSpan
    }

    fun clean(rawQuery: String, fallbackUserPrompt: String = ""): CleanedCodeQuery {
        val combinedForSpan = if (fallbackUserPrompt.isNotBlank()) "$rawQuery $fallbackUserPrompt" else rawQuery
        val spanHint = extractSpanHint(combinedForSpan)

        // 1. Check for direct section or table reference in rawQuery (or fallbackUserPrompt if omitted by model)
        var sectionRef: String? = null
        var isTableRef = false
        var remainingText = rawQuery

        val explicitMatch = EXPLICIT_SECTION_REGEX.find(rawQuery)
            ?: (if (fallbackUserPrompt.isNotBlank()) EXPLICIT_SECTION_REGEX.find(fallbackUserPrompt) else null)

        if (explicitMatch != null) {
            val prefix = explicitMatch.groupValues[1].trim().lowercase(Locale.ROOT)
            val secCode = explicitMatch.groupValues[2].uppercase(Locale.ROOT)
            sectionRef = secCode
            isTableRef = prefix.startsWith("table") || secCode.contains("(") || rawQuery.contains("table", ignoreCase = true)
            remainingText = rawQuery.replace(explicitMatch.value, " ")
        } else {
            val numericMatch = NUMERIC_SECTION_REGEX.find(rawQuery)
                ?: (if (fallbackUserPrompt.isNotBlank()) NUMERIC_SECTION_REGEX.find(fallbackUserPrompt) else null)
            if (numericMatch != null) {
                val prefix = numericMatch.groupValues[1].trim().lowercase(Locale.ROOT)
                val numCode = numericMatch.groupValues[2].uppercase(Locale.ROOT)
                sectionRef = "R$numCode"
                isTableRef = prefix.startsWith("table") || numCode.contains("(")
                remainingText = rawQuery.replace(numericMatch.value, " ")
            }
        }

        // 2. Extract clean keywords from remainingText
        var keywords = extractKeywords(remainingText)

        // If the LLM stripped away key terms (or passed only "4x"), recover keywords from fallbackUserPrompt
        if (keywords.size < 2 && fallbackUserPrompt.isNotBlank()) {
            val promptWithoutSec = if (explicitMatch != null) {
                fallbackUserPrompt.replace(explicitMatch.value, " ")
            } else {
                fallbackUserPrompt
            }
            val promptKeywords = extractKeywords(promptWithoutSec)
            for (pk in promptKeywords) {
                if (keywords.none { stemWord(it) == stemWord(pk) }) {
                    keywords = keywords + pk
                }
            }
        }

        val cleanedStr = when {
            keywords.isNotEmpty() -> keywords.joinToString(" ")
            sectionRef != null -> if (isTableRef) "Table $sectionRef" else sectionRef
            else -> rawQuery.trim()
        }

        return CleanedCodeQuery(
            rawQuery = rawQuery,
            sectionRef = sectionRef,
            isTableRef = isTableRef,
            keywords = keywords,
            cleanedQueryString = cleanedStr,
            spanHint = spanHint
        )
    }

    fun extractKeywords(text: String): List<String> {
        val cleaned = text
            .lowercase(Locale.ROOT)
            .replace(INCH_MEASUREMENT_REGEX, " ")
            .replace(Regex("""\b\d+\s*'\s*\d*(?:\s*\d+/\d+)?\s*"?"""), " ")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()

        if (cleaned.isBlank()) return emptyList()

        val result = mutableListOf<String>()
        for (token in cleaned.split(Regex("""\s+"""))) {
            if (token.length < 2) continue
            if (token in FILLER_WORDS) continue
            if (DIMENSION_TOKEN_REGEX.matches(token)) continue
            if (token.all { it.isDigit() }) continue
            if (result.none { it == token }) {
                result.add(token)
            }
        }
        return result
    }

    private fun extractSpanHint(text: String): String? {
        val m = INCH_MEASUREMENT_REGEX.find(text) ?: return null
        val inches = m.groupValues[1].toDoubleOrNull() ?: return null
        if (inches < 12.0 || inches > 360.0) return null
        val feetDec = inches / 12.0
        val wholeFeet = inches.toInt() / 12
        val remInches = inches - (wholeFeet * 12)
        val feetFormatted = String.format(Locale.US, "%.2f", feetDec).trimEnd('0').trimEnd('.')
        val ftInStr = if (remInches == 0.0) "${wholeFeet}'" else "${wholeFeet}' ${String.format(Locale.US, "%.0f", remInches)}\""
        val standardSpans = listOf(4, 6, 8, 10, 12, 14, 16, 18)
        val nextTableSpan = standardSpans.firstOrNull { it.toDouble() >= feetDec }
        val tableRowNote = if (nextTableSpan != null) {
            " In IRC span/stud tables, round up to the next tabulated span row ($nextTableSpan ft)."
        } else ""
        return "[Span conversion: ${m.groupValues[1]} inches = $feetFormatted ft ($ftInStr).$tableRowNote]"
    }

    fun stemWord(word: String): String {
        var w = word.lowercase(Locale.ROOT).trim()
        if (w.length <= 3) return w
        if (w.endsWith("ies") && w.length > 4) return w.dropLast(3) + "y"
        if (w.endsWith("es") && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") || w.endsWith("sses"))) {
            return w.dropLast(2)
        }
        if (w.endsWith("ing") && w.length > 5) {
            val base = w.dropLast(3)
            return if (base.length >= 3 && base.last() == base[base.length - 2]) base.dropLast(1) else base
        }
        if (w.endsWith("ed") && w.length > 4) {
            return w.dropLast(2)
        }
        if (w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")) {
            w = w.dropLast(1)
        }
        return w
    }
}

/**
 * Formats HTML code book pages into clean plain text while converting HTML `<table>` elements
 * into simple pipe-separated (`|`) rows with `rowspan` and `colspan` properly aligned.
 */
object CodeBookHtmlFormatter {

    private data class GridCell(
        val text: String,
        val isHeader: Boolean
    )

    fun formatHtmlToPlainText(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""
        return try {
            val doc = Jsoup.parse(rawHtml)
            doc.select("script, style, nav, footer, form, noscript, svg, iframe, button, .navbar, .nav, .sidebar, .toc, .breadcrumb, .breadcrumbs").remove()

            val sb = StringBuilder()
            val root: Node = doc.body()
            renderNode(root, sb)

            sb.toString()
                .replace("\r\n", "\n")
                .lines()
                .map { line -> line.replace(Regex("""[ \t]+"""), " ").trim() }
                .fold(mutableListOf<String>()) { acc, line ->
                    if (line.isBlank()) {
                        if (acc.isNotEmpty() && acc.last().isNotBlank()) {
                            acc.add("")
                        }
                    } else {
                        acc.add(line)
                    }
                    acc
                }
                .joinToString("\n")
                .trim()
        } catch (_: Throwable) {
            rawHtml.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
        }
    }

    private fun renderNode(node: Node, sb: StringBuilder) {
        when (node) {
            is TextNode -> {
                val t = node.wholeText.replace(Regex("""[\r\n\t]+"""), " ")
                if (t.isNotBlank() || (t.isNotEmpty() && sb.isNotEmpty() && !sb.last().isWhitespace())) {
                    sb.append(t)
                }
            }
            is Element -> {
                val tag = node.tagName().lowercase(Locale.ROOT)
                if (tag in setOf("script", "style", "nav", "footer", "form", "noscript", "svg", "iframe", "button")) {
                    return
                }
                if (tag == "table") {
                    val tableText = formatTable(node)
                    if (tableText.isNotBlank()) {
                        ensureBlankLine(sb)
                        sb.append(tableText)
                        ensureBlankLine(sb)
                    }
                    return
                }
                if (tag == "br") {
                    sb.append("\n")
                    return
                }
                if (tag == "sup") {
                    val supText = node.text().trim()
                    if (supText.isNotEmpty()) {
                        if (sb.isNotEmpty() && sb.last().isDigit()) {
                            sb.append(" [").append(supText).append("]")
                        } else {
                            sb.append(" ").append(supText)
                        }
                    }
                    return
                }

                val isBlock = tag in setOf(
                    "p", "div", "section", "article", "blockquote", "pre",
                    "ul", "ol", "dl", "dt", "dd", "figcaption", "caption", "header"
                )
                val isHeading = tag in setOf("h1", "h2", "h3", "h4", "h5", "h6")

                if (isHeading) {
                    ensureBlankLine(sb)
                } else if (isBlock) {
                    ensureNewline(sb)
                } else if (tag == "li") {
                    ensureNewline(sb)
                    sb.append("- ")
                }

                for (child in node.childNodes()) {
                    renderNode(child, sb)
                }

                if (isHeading) {
                    ensureNewline(sb)
                } else if (isBlock || tag == "li") {
                    ensureNewline(sb)
                }
            }
        }
    }

    fun formatTable(table: Element): String {
        val sb = StringBuilder()

        val caption = table.selectFirst("caption")?.takeIf { it.closest("table") == table }
        if (caption != null) {
            val capText = cleanCellText(caption)
            if (capText.isNotBlank()) {
                sb.append(capText).append("\n")
            }
        }

        val rows = table.select("tr").filter { it.closest("table") == table }
        if (rows.isEmpty()) return sb.toString().trim()

        val grid = ArrayList<MutableList<GridCell?>>(rows.size)
        for (i in rows.indices) {
            grid.add(mutableListOf())
        }

        for (rIdx in rows.indices) {
            val tr = rows[rIdx]
            val parentTag = tr.parent()?.tagName()?.lowercase(Locale.ROOT).orEmpty()
            val inThead = parentTag == "thead"
            val cells = tr.children().filter {
                val t = it.tagName().lowercase(Locale.ROOT)
                t == "td" || t == "th"
            }

            var cIdx = 0
            for (cell in cells) {
                while (cIdx < grid[rIdx].size && grid[rIdx][cIdx] != null) {
                    cIdx++
                }
                val rowspan = (cell.attr("rowspan").toIntOrNull() ?: 1).coerceIn(1, rows.size - rIdx)
                val colspan = (cell.attr("colspan").toIntOrNull() ?: 1).coerceIn(1, 24)
                val isHeader = inThead || cell.tagName().equals("th", ignoreCase = true)
                val text = cleanCellText(cell)

                for (dr in 0 until rowspan) {
                    val targetRow = grid[rIdx + dr]
                    for (dc in 0 until colspan) {
                        val targetCol = cIdx + dc
                        while (targetRow.size <= targetCol) {
                            targetRow.add(null)
                        }
                        targetRow[targetCol] = GridCell(text, isHeader)
                    }
                }
                cIdx += colspan
            }
        }

        val maxCols = grid.maxOfOrNull { it.size } ?: 0
        if (maxCols == 0) return sb.toString().trim()

        // Count consecutive leading header rows
        var headerRowCount = 0
        if (grid.size > 1) {
            for (r in 0 until minOf(4, grid.size - 1)) {
                val nonNull = grid[r].filterNotNull()
                if (nonNull.isNotEmpty() && nonNull.all { it.isHeader }) {
                    headerRowCount++
                } else {
                    break
                }
            }
        }

        var bodyStartRow = 0
        if (headerRowCount > 1 && maxCols > 1) {
            val bannerRows = mutableSetOf<Int>()
            for (r in 0 until headerRowCount) {
                val distinctTexts = (0 until maxCols)
                    .mapNotNull { c -> grid[r].getOrNull(c)?.text?.takeIf { it.isNotBlank() } }
                    .distinct()
                if (distinctTexts.size == 1) {
                    sb.append(distinctTexts[0]).append("\n")
                    bannerRows.add(r)
                }
            }

            val remainingHeaderRows = (0 until headerRowCount).filter { it !in bannerRows }
            if (remainingHeaderRows.isNotEmpty()) {
                val mergedHeaders = (0 until maxCols).map { c ->
                    remainingHeaderRows
                        .mapNotNull { r -> grid[r].getOrNull(c)?.text?.takeIf { it.isNotBlank() } }
                        .distinct()
                        .joinToString(": ")
                }
                if (mergedHeaders.any { it.isNotBlank() }) {
                    sb.append(mergedHeaders.joinToString(" | ")).append("\n")
                }
            }
            bodyStartRow = headerRowCount
        }

        for (r in bodyStartRow until grid.size) {
            val rowCells = (0 until maxCols).map { c -> grid[r].getOrNull(c)?.text.orEmpty() }
            val nonBlank = rowCells.filter { it.isNotBlank() }
            if (nonBlank.isEmpty()) continue

            val distinctNonBlank = nonBlank.distinct()
            if (distinctNonBlank.size == 1 && maxCols > 1 && rowCells.count { it.isNotBlank() } == maxCols) {
                // Full-width subheader or footnote row
                sb.append(distinctNonBlank[0]).append("\n")
            } else {
                // Trim trailing empty columns if any
                var lastNonEmpty = rowCells.indexOfLast { it.isNotBlank() }
                if (lastNonEmpty < 0) lastNonEmpty = 0
                val trimmedCells = rowCells.subList(0, lastNonEmpty + 1)
                sb.append(trimmedCells.joinToString(" | ")).append("\n")
            }
        }

        return sb.toString().trim()
    }

    private fun cleanCellText(element: Element): String {
        val clone = element.clone()
        for (sup in clone.select("sup")) {
            val st = sup.text().trim()
            if (st.isNotEmpty()) {
                sup.replaceWith(TextNode(" [$st]"))
            } else {
                sup.remove()
            }
        }
        for (br in clone.select("br")) {
            br.replaceWith(TextNode(" "))
        }
        return clone.text().replace(Regex("""\s+"""), " ").trim()
    }

    private fun ensureNewline(sb: StringBuilder) {
        if (sb.isNotEmpty() && sb.last() != '\n') {
            sb.append('\n')
        }
    }

    private fun ensureBlankLine(sb: StringBuilder) {
        val len = sb.length
        if (len == 0) return
        if (sb[len - 1] != '\n') {
            sb.append("\n\n")
        } else if (len >= 2 && sb[len - 2] != '\n') {
            sb.append('\n')
        }
    }
}

/**
 * Manages the SQLite FTS5 index (with BM25 ranking weighting section_id and section title higher
 * than body) for the IRC / ICC building code ZIM archive.
 * Falls back to an equivalent in-memory BM25 index (with identical 10.0 / 5.0 / 1.0 column weights)
 * when running in JVM unit tests where Android's SQLiteDatabase stub returns null.
 */
object CodeBookIndex {
    private const val TAG = "CodeBookIndex"
    private const val DB_FILE_NAME = "irc_codebook_fts_v1.db"

    private val SECTION_ID_REGEX = Regex(
        """(?i)\b(Table\s+[RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)*(?:\([0-9A-Za-z]+\)|\b)|[RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)*(?:\([0-9A-Za-z]+\)|\b))"""
    )

    private val LINE_SECTION_START_REGEX = Regex(
        """^(?i)((?:SECTION\s+|TABLE\s+)?[RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)+(?:\([0-9A-Za-z]+\)|\b)|TABLE\s+[RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)*(?:\([0-9A-Za-z]+\)|\b))\s*[-:.—]?\s*(.*)$"""
    )

    private val isCodeBookCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val inMemorySections = java.util.concurrent.ConcurrentHashMap<String, List<CodeBookSection>>()

    /**
     * Determines whether a ZIM file is an IRC / ICC / Building Code archive (as opposed to Wikipedia, Wiktionary, etc.).
     */
    fun isCodeBookZim(file: File, assignedCategory: String = ""): Boolean {
        if (!file.exists() || file.length() < 80L) return false
        val cacheKey = "${file.absolutePath}:${file.length()}:${assignedCategory.lowercase(Locale.ROOT)}"
        isCodeBookCache[cacheKey]?.let { return it }

        val nameLower = file.name.lowercase(Locale.ROOT)
        val nonCodePrefixes = listOf(
            "wikipedia", "wiktionary", "wikiquote", "wikivoyage", "wikibooks",
            "wikisource", "wikinews", "wikiversity", "gutenberg", "ted_", "phet_"
        )
        if (nonCodePrefixes.any { nameLower.startsWith(it) }) {
            isCodeBookCache[cacheKey] = false
            return false
        }

        val codeNameTokens = listOf(
            "irc", "icc", "building_code", "building-code", "buildingcode",
            "residential_code", "residential-code", "code_book", "codebook", "upcodes", "ibc"
        )
        if (codeNameTokens.any { nameLower.contains(it) }) {
            isCodeBookCache[cacheKey] = true
            return true
        }

        val catLower = assignedCategory.trim().lowercase(Locale.ROOT)
        if (catLower in setOf("code", "codes", "building code", "irc", "icc", "code book")) {
            isCodeBookCache[cacheKey] = true
            return true
        }

        // Check ZIM metadata Title / Description
        val metaTitle = ZimArchiveManager.getMetadataString(file, "Title").orEmpty().lowercase(Locale.ROOT)
        val metaDesc = ZimArchiveManager.getMetadataString(file, "Description").orEmpty().lowercase(Locale.ROOT)
        val combinedMeta = "$metaTitle $metaDesc"
        if (combinedMeta.contains("international residential code") ||
            combinedMeta.contains("building code") ||
            combinedMeta.contains("irc") ||
            combinedMeta.contains("icc")
        ) {
            isCodeBookCache[cacheKey] = true
            return true
        }

        // Fast binary-search content probe for R602 or R301 in the ZIM URL directory
        val hasIrcEntries = try {
            val header = ZimArchiveManager.readZimHeader(file)
            if (!header.isValid || header.articleCount <= 0) {
                false
            } else {
                RandomAccessFile(file, "r").use { raf ->
                    var found = false
                    val probeTerms = listOf("R602", "r602", "Section_R602", "R301", "r301")
                    for (ns in charArrayOf('C', 'A')) {
                        if (found) break
                        for (probe in probeTerms) {
                            val lb = ZimArchiveManager.findLowerBound(raf, header, ns, probe)
                            val end = minOf(lb + 5L, header.articleCount)
                            for (idx in lb until end) {
                                val d = ZimArchiveManager.readDirentAtIndex(raf, header, idx) ?: break
                                if (d.namespace != ns) break
                                if (d.url.contains("R602", ignoreCase = true) ||
                                    d.title.contains("R602", ignoreCase = true) ||
                                    d.url.contains("R301", ignoreCase = true) ||
                                    d.title.contains("R301", ignoreCase = true)
                                ) {
                                    found = true
                                    break
                                }
                            }
                            if (found) break
                        }
                    }
                    found
                }
            }
        } catch (_: Throwable) {
            false
        }

        isCodeBookCache[cacheKey] = hasIrcEntries
        return hasIrcEntries
    }

    /**
     * Finds all installed IRC / building code ZIM files on the device, independent of profile category filters.
     */
    fun findCodeBookZimFiles(context: Context, bookDao: KiwixBookDao? = null): List<File> {
        ZimArchiveManager.initNative(context)
        val allFiles = ZimArchiveManager.findAllZimFiles(context)
        if (allFiles.isEmpty()) return emptyList()

        val savedMap = try {
            if (bookDao != null) {
                runBlocking(Dispatchers.IO) { bookDao.getAllList().associate { it.bookName to it.category } }
            } else emptyMap()
        } catch (_: Throwable) {
            emptyMap()
        }

        return allFiles.filter { file ->
            isCodeBookZim(file, savedMap[file.name].orEmpty())
        }
    }

    /**
     * Parses an HTML entry from the IRC ZIM into one or more [CodeBookSection] items.
     */
    fun extractSectionsFromHtml(
        entryPath: String,
        entryTitle: String,
        rawHtml: String,
        archiveName: String
    ): List<CodeBookSection> {
        val plainText = CodeBookHtmlFormatter.formatHtmlToPlainText(rawHtml)
        if (plainText.isBlank()) return emptyList()

        val cleanEntryTitle = entryTitle.replace('_', ' ').trim()

        // If the page is a single section or compact (< 3800 chars), keep it together
        if (plainText.length <= 3800) {
            val sectionIds = extractAllSectionIds("$cleanEntryTitle\n$entryPath\n${plainText.take(600)}")
            val primaryId = sectionIds.firstOrNull().orEmpty()
            val allIdsStr = sectionIds.joinToString(" ")
            val displayTitle = buildSectionTitle(primaryId, cleanEntryTitle, plainText)
            return listOf(
                CodeBookSection(
                    sectionId = allIdsStr.ifBlank { primaryId },
                    title = displayTitle,
                    body = plainText,
                    entryPath = entryPath,
                    archiveName = archiveName
                )
            )
        }

        // For larger multi-section chapter pages, split at IRC section/table headings
        val lines = plainText.lines()
        val sections = mutableListOf<CodeBookSection>()
        var currentHeaderId = ""
        var currentTitle = cleanEntryTitle
        val currentLines = mutableListOf<String>()

        fun flushCurrent() {
            val chunkBody = currentLines.joinToString("\n").trim()
            if (chunkBody.isNotBlank()) {
                val ids = extractAllSectionIds("$currentHeaderId $currentTitle\n${chunkBody.take(500)}")
                val primary = currentHeaderId.ifBlank { ids.firstOrNull().orEmpty() }
                val allIds = (listOf(primary) + ids).filter { it.isNotBlank() }.distinct().joinToString(" ")
                val title = buildSectionTitle(primary, currentTitle, chunkBody)
                sections.add(
                    CodeBookSection(
                        sectionId = allIds,
                        title = title,
                        body = chunkBody,
                        entryPath = entryPath,
                        archiveName = archiveName
                    )
                )
            }
            currentLines.clear()
        }

        for (line in lines) {
            val match = LINE_SECTION_START_REGEX.matchEntire(line.trim())
            if (match != null && line.length <= 160) {
                val rawSecToken = match.groupValues[1].trim().replace(Regex("\\s+"), " ")
                val isTableLine = rawSecToken.startsWith("TABLE", ignoreCase = true)
                val normalizedId = rawSecToken
                    .replace(Regex("(?i)^SECTION\\s+"), "")
                    .replace(Regex("(?i)^TABLE\\s+"), "Table ")
                    .trim()
                val baseNumber = normalizedId.removePrefix("Table ").substringBefore("(").trim()
                val currentBaseNumber = currentHeaderId.removePrefix("Table ").substringBefore("(").trim()

                // Keep a companion table (e.g. TABLE R602.7.5) attached to its own section (R602.7.5)
                val isSameBaseTable = isTableLine && baseNumber.equals(currentBaseNumber, ignoreCase = true) &&
                        currentLines.joinToString("\n").length < 2800

                if (!isSameBaseTable && currentLines.isNotEmpty() && currentLines.joinToString("\n").length >= 120) {
                    flushCurrent()
                }
                if (currentLines.isEmpty()) {
                    currentHeaderId = normalizedId
                    val restTitle = match.groupValues[2].trim()
                    currentTitle = if (restTitle.isNotBlank()) "$normalizedId $restTitle" else normalizedId
                }
            }
            currentLines.add(line)
        }
        flushCurrent()

        return if (sections.isNotEmpty()) sections else {
            val sectionIds = extractAllSectionIds("$cleanEntryTitle\n$entryPath\n${plainText.take(600)}")
            val primaryId = sectionIds.firstOrNull().orEmpty()
            listOf(
                CodeBookSection(
                    sectionId = sectionIds.joinToString(" "),
                    title = buildSectionTitle(primaryId, cleanEntryTitle, plainText),
                    body = plainText,
                    entryPath = entryPath,
                    archiveName = archiveName
                )
            )
        }
    }

    private fun extractAllSectionIds(text: String): List<String> {
        return SECTION_ID_REGEX.findAll(text)
            .map { m ->
                val raw = m.value.trim().replace(Regex("\\s+"), " ")
                if (raw.startsWith("table ", ignoreCase = true)) {
                    "Table " + raw.substring(6).trim().uppercase(Locale.ROOT)
                } else {
                    raw.uppercase(Locale.ROOT)
                }
            }
            .distinct()
            .toList()
    }

    private fun buildSectionTitle(primaryId: String, entryTitle: String, body: String): String {
        val firstNonBlank = body.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val baseTitle = when {
            entryTitle.isNotBlank() && !entryTitle.endsWith(".html", ignoreCase = true) && !entryTitle.endsWith(".htm", ignoreCase = true) -> entryTitle
            firstNonBlank.length in 3..140 -> firstNonBlank
            else -> entryTitle
        }
        return if (primaryId.isNotBlank() && !baseTitle.contains(primaryId, ignoreCase = true)) {
            "$primaryId $baseTitle".trim()
        } else {
            baseTitle.ifBlank { primaryId }
        }
    }

    /**
     * Reads all HTML entries from a ZIM archive and extracts [CodeBookSection] records.
     * Sorts HTML dirents by (clusterNumber, blobNumber) so cluster decompression is sequential.
     */
    fun loadSectionsFromZim(file: File, context: Context? = null): List<CodeBookSection> {
        val cacheKey = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        inMemorySections[cacheKey]?.let { return it }

        if (context != null) {
            ZimArchiveManager.initNative(context)
        }

        val header = ZimArchiveManager.readZimHeader(file)
        if (!header.isValid || header.articleCount <= 0) return emptyList()

        val mimes = ZimArchiveManager.getMimeList(file, header)
        val htmlDirents = mutableListOf<ZimDirent>()

        try {
            RandomAccessFile(file, "r").use { raf ->
                for (idx in 0 until header.articleCount) {
                    val dirent = ZimArchiveManager.readDirentAtIndex(raf, header, idx) ?: continue
                    if (dirent.isRedirect) continue
                    if (dirent.namespace != 'C' && dirent.namespace != 'A') continue

                    val u = dirent.url
                    if (u.startsWith("-/") || u.startsWith("I/") || u.startsWith("M/") || u.startsWith("X/")) continue
                    val uLower = u.lowercase(Locale.ROOT)
                    if (uLower.endsWith(".css") || uLower.endsWith(".js") || uLower.endsWith(".png") ||
                        uLower.endsWith(".jpg") || uLower.endsWith(".jpeg") || uLower.endsWith(".gif") ||
                        uLower.endsWith(".svg") || uLower.endsWith(".woff") || uLower.endsWith(".woff2") ||
                        uLower.endsWith(".ttf") || uLower.endsWith(".json") || uLower.endsWith(".ico") ||
                        uLower.endsWith(".webp")
                    ) continue

                    val mime = mimes.getOrNull(dirent.mimeId).orEmpty().lowercase(Locale.ROOT)
                    if (mimes.isNotEmpty() && mime.isNotBlank() && !mime.contains("html") && !mime.contains("text/plain")) {
                        continue
                    }

                    htmlDirents.add(dirent)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error scanning dirents in ${file.name}: ${t.message}", t)
        }

        // Sort by clusterNumber, then blobNumber so each compressed cluster is decompressed only once
        htmlDirents.sortWith(compareBy<ZimDirent> { it.clusterNumber }.thenBy { it.blobNumber })

        val sections = mutableListOf<CodeBookSection>()
        for (dirent in htmlDirents) {
            val bytes = ZimArchiveManager.readEntryData(file, dirent, context) ?: continue
            if (bytes.isEmpty()) continue
            val html = String(bytes, Charsets.UTF_8)
            val pathKey = "${dirent.namespace}/${dirent.url}"
            val extracted = extractSectionsFromHtml(pathKey, dirent.title, html, file.name)
            sections.addAll(extracted)
        }

        if (sections.isNotEmpty()) {
            inMemorySections[cacheKey] = sections
        }
        return sections
    }

    /**
     * Ensures the SQLite FTS5 index is built and up to date for the given ZIM files.
     * Returns the open [SQLiteDatabase] if available on Android runtime, or null in JVM unit tests.
     */
    @Synchronized
    fun ensureFtsDatabase(context: Context?, zimFiles: List<File>): SQLiteDatabase? {
        if (context == null || zimFiles.isEmpty()) return null
        val baseDir = try { context.filesDir } catch (_: Throwable) { null } ?: return null
        val dbFile = File(baseDir, DB_FILE_NAME)

        return try {
            val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null) ?: return null
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS indexed_archives (" +
                        "archive_path TEXT NOT NULL PRIMARY KEY, " +
                        "file_size INTEGER NOT NULL, " +
                        "last_modified INTEGER NOT NULL, " +
                        "section_count INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS code_sections_fts USING fts5(" +
                        "section_id, " +
                        "title, " +
                        "body, " +
                        "entry_path UNINDEXED, " +
                        "archive_name UNINDEXED, " +
                        "tokenize = 'porter unicode61')"
            )

            for (file in zimFiles) {
                val path = file.absolutePath
                val size = file.length()
                val lastMod = file.lastModified()

                var upToDate = false
                db.rawQuery(
                    "SELECT file_size, last_modified, section_count FROM indexed_archives WHERE archive_path = ?",
                    arrayOf(path)
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val savedSize = cursor.getLong(0)
                        val savedMod = cursor.getLong(1)
                        val count = cursor.getInt(2)
                        upToDate = (savedSize == size && savedMod == lastMod && count > 0)
                    }
                }

                if (!upToDate) {
                    val sections = loadSectionsFromZim(file, context)
                    if (sections.isNotEmpty()) {
                        db.beginTransaction()
                        try {
                            db.execSQL("DELETE FROM code_sections_fts WHERE archive_name = ?", arrayOf(file.name))
                            db.execSQL("DELETE FROM indexed_archives WHERE archive_path = ?", arrayOf(path))

                            val insertStmt = db.compileStatement(
                                "INSERT INTO code_sections_fts (section_id, title, body, entry_path, archive_name) VALUES (?, ?, ?, ?, ?)"
                            )
                            for (sec in sections) {
                                insertStmt.clearBindings()
                                insertStmt.bindString(1, sec.sectionId)
                                insertStmt.bindString(2, sec.title)
                                insertStmt.bindString(3, sec.body)
                                insertStmt.bindString(4, sec.entryPath)
                                insertStmt.bindString(5, sec.archiveName)
                                insertStmt.executeInsert()
                            }

                            db.execSQL(
                                "INSERT INTO indexed_archives (archive_path, file_size, last_modified, section_count) VALUES (?, ?, ?, ?)",
                                arrayOf(path, size, lastMod, sections.size)
                            )
                            db.setTransactionSuccessful()
                            Log.d(TAG, "Indexed ${sections.size} code sections from ${file.name} into FTS5")
                        } finally {
                            db.endTransaction()
                        }
                    }
                }
            }
            db
        } catch (t: Throwable) {
            Log.w(TAG, "SQLite FTS5 unavailable (${t.message}), using in-memory BM25 fallback")
            null
        }
    }

    /**
     * Searches the indexed IRC sections using:
     * 1. Direct section/table jump when a section reference like "R602.7" or "R602.7.5" or "Table R602.7(1)" is present.
     * 2. FTS5 BM25 ranking (`bm25(code_sections_fts, 10.0, 5.0, 1.0)`) weighting section_id (10x) and title (5x) higher than body (1x).
     */
    fun search(
        zimFiles: List<File>,
        rawQuery: String,
        fallbackUserPrompt: String = "",
        context: Context? = null,
        maxResults: Int = 5
    ): Pair<CleanedCodeQuery, List<CodeBookSection>> {
        val cleaned = CodeBookQueryCleaner.clean(rawQuery, fallbackUserPrompt)
        if (zimFiles.isEmpty()) return cleaned to emptyList()

        val db = ensureFtsDatabase(context, zimFiles)
        if (db != null) {
            try {
                val results = searchViaFts5(db, cleaned, maxResults)
                if (results.isNotEmpty()) {
                    return cleaned to attachCompanionTablesFts(db, results)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "FTS5 query error: ${t.message}, falling back to in-memory BM25")
            } finally {
                try { db.close() } catch (_: Throwable) {}
            }
        }

        val allSections = zimFiles.flatMap { loadSectionsFromZim(it, context) }
        val results = searchInMemoryBm25(allSections, cleaned, maxResults)
        return cleaned to attachCompanionTablesInMemory(allSections, results)
    }

    private fun searchViaFts5(
        db: SQLiteDatabase,
        cleaned: CleanedCodeQuery,
        maxResults: Int
    ): List<CodeBookSection> {
        val candidates = mutableListOf<CodeBookSection>()
        val seenKeys = HashSet<String>()

        fun addCandidate(sec: CodeBookSection) {
            val key = "${sec.archiveName}:${sec.title}:${sec.body.hashCode()}"
            if (seenKeys.add(key)) {
                candidates.add(sec)
            }
        }

        // 1. Direct section / table jump
        if (cleaned.sectionRef != null) {
            val ref = cleaned.sectionRef.uppercase(Locale.ROOT)
            val likeExact = "%$ref%"
            val directRows = mutableListOf<CodeBookSection>()
            db.rawQuery(
                "SELECT section_id, title, body, entry_path, archive_name FROM code_sections_fts " +
                        "WHERE UPPER(section_id) LIKE ? OR UPPER(title) LIKE ? LIMIT 20",
                arrayOf(likeExact, likeExact)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    directRows.add(
                        CodeBookSection(
                            sectionId = cursor.getString(0).orEmpty(),
                            title = cursor.getString(1).orEmpty(),
                            body = cursor.getString(2).orEmpty(),
                            entryPath = cursor.getString(3).orEmpty(),
                            archiveName = cursor.getString(4).orEmpty()
                        )
                    )
                }
            }
            if (directRows.isNotEmpty()) {
                val rankedDirect = rankDirectMatches(directRows, ref, cleaned.isTableRef, cleaned.keywords)
                rankedDirect.forEach { addCandidate(it) }
                if (candidates.size >= maxResults) return candidates.take(maxResults)
            }
        }

        // 2. FTS5 BM25 keyword search (section_id weight = 10.0, title weight = 5.0, body weight = 1.0)
        val ftsTokens = cleaned.keywords
            .map { it.replace(Regex("[^a-zA-Z0-9]"), "") }
            .filter { it.length >= 2 }

        if (ftsTokens.isNotEmpty()) {
            val ftsAndQuery = ftsTokens.joinToString(" AND ")
            val ftsRows = queryFtsMatch(db, ftsAndQuery, 12)
            val reranked = rerankCandidates(ftsRows, cleaned.keywords)
            reranked.forEach { addCandidate(it) }

            if (candidates.size < 2 && ftsTokens.size >= 2) {
                val ftsOrQuery = ftsTokens.joinToString(" OR ")
                val orRows = queryFtsMatch(db, ftsOrQuery, 12)
                rerankCandidates(orRows, cleaned.keywords).forEach { addCandidate(it) }
            }
        }

        return candidates.take(maxResults)
    }

    private fun queryFtsMatch(db: SQLiteDatabase, matchExpr: String, limit: Int): List<Pair<CodeBookSection, Double>> {
        val list = mutableListOf<Pair<CodeBookSection, Double>>()
        db.rawQuery(
            "SELECT section_id, title, body, entry_path, archive_name, " +
                    "bm25(code_sections_fts, 10.0, 5.0, 1.0) AS rank " +
                    "FROM code_sections_fts WHERE code_sections_fts MATCH ? ORDER BY rank ASC LIMIT ?",
            arrayOf(matchExpr, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sec = CodeBookSection(
                    sectionId = cursor.getString(0).orEmpty(),
                    title = cursor.getString(1).orEmpty(),
                    body = cursor.getString(2).orEmpty(),
                    entryPath = cursor.getString(3).orEmpty(),
                    archiveName = cursor.getString(4).orEmpty()
                )
                val bm25Raw = cursor.getDouble(5) // negative in SQLite FTS5; more negative = better
                list.add(sec to (-bm25Raw))
            }
        }
        return list
    }

    /**
     * Equivalent Okapi BM25 search with field weights (section_id = 10.0, title = 5.0, body = 1.0)
     * and Porter stemming for pure-JVM unit tests or fallback.
     */
    fun searchInMemoryBm25(
        allSections: List<CodeBookSection>,
        cleaned: CleanedCodeQuery,
        maxResults: Int = 5
    ): List<CodeBookSection> {
        if (allSections.isEmpty()) return emptyList()
        val candidates = mutableListOf<CodeBookSection>()
        val seenKeys = HashSet<String>()

        fun addCandidate(sec: CodeBookSection) {
            val key = "${sec.archiveName}:${sec.title}:${sec.body.hashCode()}"
            if (seenKeys.add(key)) {
                candidates.add(sec)
            }
        }

        // 1. Direct section / table jump
        if (cleaned.sectionRef != null) {
            val ref = cleaned.sectionRef.uppercase(Locale.ROOT)
            val directMatches = allSections.filter {
                it.sectionId.uppercase(Locale.ROOT).contains(ref) ||
                        it.title.uppercase(Locale.ROOT).contains(ref)
            }
            if (directMatches.isNotEmpty()) {
                val rankedDirect = rankDirectMatches(directMatches, ref, cleaned.isTableRef, cleaned.keywords)
                rankedDirect.forEach { addCandidate(it) }
                if (candidates.size >= maxResults) return candidates.take(maxResults)
            }
        }

        if (cleaned.keywords.isEmpty()) return candidates.take(maxResults)

        val queryStems = cleaned.keywords.map { CodeBookQueryCleaner.stemWord(it) }.distinct()

        data class TokenizedDoc(
            val section: CodeBookSection,
            val idStems: List<String>,
            val titleStems: List<String>,
            val bodyStems: List<String>
        )

        fun tokenizeAndStem(text: String): List<String> {
            return text.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 }
                .map { CodeBookQueryCleaner.stemWord(it) }
        }

        val docs = allSections.map { sec ->
            TokenizedDoc(
                section = sec,
                idStems = tokenizeAndStem(sec.sectionId),
                titleStems = tokenizeAndStem(sec.title),
                bodyStems = tokenizeAndStem(sec.body)
            )
        }

        val n = docs.size.toDouble()
        val avgIdLen = docs.map { it.idStems.size }.average().coerceAtLeast(1.0)
        val avgTitleLen = docs.map { it.titleStems.size }.average().coerceAtLeast(1.0)
        val avgBodyLen = docs.map { it.bodyStems.size }.average().coerceAtLeast(1.0)

        val k1 = 1.2
        val b = 0.75

        val idfMap = queryStems.associateWith { qStem ->
            val df = docs.count { d ->
                qStem in d.idStems || qStem in d.titleStems || qStem in d.bodyStems
            }
            ln(1.0 + (n - df + 0.5) / (df + 0.5))
        }

        fun bm25Field(tf: Int, docLen: Int, avgLen: Double): Double {
            if (tf <= 0) return 0.0
            val norm = 1.0 - b + b * (docLen.toDouble() / avgLen)
            return (tf * (k1 + 1.0)) / (tf + k1 * norm)
        }

        val scored = mutableListOf<Pair<CodeBookSection, Double>>()
        for (doc in docs) {
            var score = 0.0
            for (qStem in queryStems) {
                val idf = idfMap[qStem] ?: 0.0
                val tfId = doc.idStems.count { it == qStem }
                val tfTitle = doc.titleStems.count { it == qStem }
                val tfBody = doc.bodyStems.count { it == qStem }

                val fieldScore = 10.0 * bm25Field(tfId, doc.idStems.size, avgIdLen) +
                        5.0 * bm25Field(tfTitle, doc.titleStems.size, avgTitleLen) +
                        1.0 * bm25Field(tfBody, doc.bodyStems.size, avgBodyLen)
                score += idf * fieldScore
            }
            if (score > 0.0) {
                scored.add(doc.section to score)
            }
        }

        rerankCandidates(scored, cleaned.keywords).forEach { addCandidate(it) }
        return candidates.take(maxResults)
    }

    private fun rankDirectMatches(
        matches: List<CodeBookSection>,
        refUpper: String,
        isTableRef: Boolean,
        keywords: List<String>
    ): List<CodeBookSection> {
        val exactWordRegex = Regex("""(?i)\b${Regex.escape(refUpper)}\b""")
        val tableWordRegex = Regex("""(?i)\bTable\s+${Regex.escape(refUpper)}\b""")
        val queryStems = keywords.map { CodeBookQueryCleaner.stemWord(it) }

        return matches.sortedByDescending { sec ->
            var score = 0
            val idUpper = sec.sectionId.uppercase(Locale.ROOT)
            val titleUpper = sec.title.uppercase(Locale.ROOT)
            val combinedHeader = "$idUpper $titleUpper"

            if (isTableRef && tableWordRegex.containsMatchIn(combinedHeader)) score += 100
            if (idUpper == refUpper || idUpper == "TABLE $refUpper") score += 80
            if (exactWordRegex.containsMatchIn(combinedHeader)) score += 50
            if (titleUpper.startsWith(refUpper) || titleUpper.startsWith("TABLE $refUpper")) score += 30

            if (queryStems.isNotEmpty()) {
                val lowerAll = "${sec.title} ${sec.body}".lowercase(Locale.ROOT)
                for (stem in queryStems) {
                    if (sec.title.lowercase(Locale.ROOT).contains(stem)) score += 20
                    if (lowerAll.contains(stem)) score += 10
                }
            }
            score
        }
    }

    private fun rerankCandidates(
        scored: List<Pair<CodeBookSection, Double>>,
        keywords: List<String>
    ): List<CodeBookSection> {
        if (scored.isEmpty()) return emptyList()
        val queryStems = keywords.map { CodeBookQueryCleaner.stemWord(it) }.distinct()
        val wantsSteel = keywords.any { it == "steel" || it == "cold" || it == "cfs" }

        return scored.map { (sec, baseBm25) ->
            val titleLower = sec.title.lowercase(Locale.ROOT)
            val bodyLower = sec.body.lowercase(Locale.ROOT)
            val combinedLower = "$titleLower\n$bodyLower"
            val titleStems = titleLower.split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 }
                .map { CodeBookQueryCleaner.stemWord(it) }
                .toSet()
            val docStems = combinedLower.split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 }
                .map { CodeBookQueryCleaner.stemWord(it) }
                .toSet()

            val matchedCount = queryStems.count { it in docStems }
            val titleMatchedCount = queryStems.count { it in titleStems }
            val coverageRatio = if (queryStems.isNotEmpty()) matchedCount.toDouble() / queryStems.size else 1.0

            var adjusted = baseBm25 * (1.0 + coverageRatio)

            // Reward distinct query terms matched in the section title
            if (titleMatchedCount > 0) {
                adjusted *= (1.0 + 0.35 * titleMatchedCount)
            }

            // Boost when all query stems are present in the section
            if (queryStems.isNotEmpty() && matchedCount == queryStems.size) {
                adjusted *= 1.6
            }

            // Boost phrase match for adjacent query terms (e.g. "jack stud" / "jack studs")
            if (keywords.size >= 2) {
                for (i in 0 until keywords.size - 1) {
                    val s1 = CodeBookQueryCleaner.stemWord(keywords[i])
                    val s2 = CodeBookQueryCleaner.stemWord(keywords[i + 1])
                    if (Regex("""\b${Regex.escape(s1)}[a-z]*\s+${Regex.escape(s2)}[a-z]*\b""").containsMatchIn(combinedLower)) {
                        adjusted *= 1.35
                    }
                }
            }

            // Prefer explanatory code sections over standalone span tables when user didn't ask for a table specifically
            val isStandaloneTable = sec.title.trimStart().startsWith("Table ", ignoreCase = true)
            if (!isStandaloneTable) {
                adjusted *= 1.25
                // Slight preference for wood framing (R602) over cold-formed steel (R603) when steel isn't requested
                if (!wantsSteel && sec.sectionId.contains("R602", ignoreCase = true)) {
                    adjusted *= 1.15
                }
            }

            sec to adjusted
        }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun attachCompanionTablesFts(
        db: SQLiteDatabase,
        results: List<CodeBookSection>
    ): List<CodeBookSection> {
        if (results.isEmpty()) return results
        val top = results[0]
        val primarySec = SECTION_ID_REGEX.find(top.sectionId)?.value
            ?: SECTION_ID_REGEX.find(top.title)?.value
            ?: return results
        if (primarySec.startsWith("Table", ignoreCase = true)) return results

        val tableRef = "Table ${primarySec.uppercase(Locale.ROOT)}"
        if (top.body.contains("MAXIMUM HEADER SPAN", ignoreCase = true) ||
            top.body.lines().count { it.contains(" | ") } >= 2
        ) {
            return results
        }

        var companionBody: String? = null
        db.rawQuery(
            "SELECT body FROM code_sections_fts WHERE UPPER(section_id) LIKE ? OR UPPER(title) LIKE ? LIMIT 1",
            arrayOf("%${tableRef.uppercase(Locale.ROOT)}%", "%${tableRef.uppercase(Locale.ROOT)}%")
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val b = cursor.getString(0).orEmpty()
                if (b.isNotBlank() && b != top.body) {
                    companionBody = b
                }
            }
        }

        return if (companionBody != null) {
            val mergedTop = top.copy(body = "${top.body}\n\n$companionBody")
            listOf(mergedTop) + results.drop(1)
        } else {
            results
        }
    }

    private fun attachCompanionTablesInMemory(
        allSections: List<CodeBookSection>,
        results: List<CodeBookSection>
    ): List<CodeBookSection> {
        if (results.isEmpty()) return results
        val top = results[0]
        val primarySec = SECTION_ID_REGEX.find(top.sectionId)?.value
            ?: SECTION_ID_REGEX.find(top.title)?.value
            ?: return results
        if (primarySec.startsWith("Table", ignoreCase = true)) return results
        if (top.body.lines().count { it.contains(" | ") } >= 2) return results

        val tableRef = "TABLE ${primarySec.uppercase(Locale.ROOT)}"
        val companion = allSections.firstOrNull {
            it != top && (it.sectionId.uppercase(Locale.ROOT).contains(tableRef) ||
                    it.title.uppercase(Locale.ROOT).contains(tableRef))
        }
        return if (companion != null) {
            listOf(top.copy(body = "${top.body}\n\n${companion.body}")) + results.drop(1)
        } else {
            results
        }
    }
}

/**
 * Dedicated tool for searching the IRC / ICC Building Code ZIM archive on device,
 * completely separate from general Kiwix Wikipedia/encyclopedia lookups.
 */
class CodeBookTool(
    private val context: Context,
    private val bookDao: KiwixBookDao? = null,
    private val currentUserPrompt: () -> String = { "" },
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    companion object {
        fun looksLikeCodeBookQuery(query: String, userPrompt: String = ""): Boolean =
            CodeBookQueryCleaner.looksLikeCodeBookQuery(query, userPrompt)
    }

    fun hasCodeBookInstalled(): Boolean {
        return CodeBookIndex.findCodeBookZimFiles(context, bookDao).isNotEmpty()
    }

    @Tool(
        description = "Search the 2021 IRC (International Residential Code) building code book for construction rules, " +
                "framing, headers, jack studs, full-height king studs, spans, footings, stairs, or specific IRC sections/tables " +
                "(e.g. 'R602.7.5' or 'Table R602.7(1)'). Returns the clean plain-text code section and tables as simple rows."
    )
    fun searchCodeBook(
        @ToolParam(description = "Building code keywords or IRC section/table number, e.g. 'jack studs header', 'R602.7.5', or 'Table R602.7(1)'") query: String
    ): String {
        return runBlocking(Dispatchers.IO) {
            try {
                val zimFiles = CodeBookIndex.findCodeBookZimFiles(context, bookDao)
                if (zimFiles.isEmpty()) {
                    return@runBlocking "No IRC / building code ZIM archive found on device."
                }

                val userPrompt = currentUserPrompt()
                val (cleaned, results) = CodeBookIndex.search(
                    zimFiles = zimFiles,
                    rawQuery = query,
                    fallbackUserPrompt = userPrompt,
                    context = context,
                    maxResults = 5
                )

                val effectiveQueryLabel = cleaned.cleanedQueryString.ifBlank { query.trim() }
                onSources(
                    "IRC Code Book \"$effectiveQueryLabel\": " +
                            if (results.isEmpty()) "no sections found"
                            else results.take(3).joinToString("; ") { it.title }
                )

                if (results.isEmpty()) {
                    return@runBlocking "No IRC code sections found matching '$effectiveQueryLabel'."
                }

                formatSearchResults(cleaned, results)
            } catch (t: Throwable) {
                Log.e("CodeBookTool", "searchCodeBook error: ${t.message}", t)
                "Code book search error: ${t.message}"
            }
        }
    }

    internal fun formatSearchResults(
        cleaned: CleanedCodeQuery,
        results: List<CodeBookSection>
    ): String {
        val top = results[0]
        val sb = StringBuilder()

        if (!cleaned.spanHint.isNullOrBlank()) {
            sb.append(cleaned.spanHint).append("\n\n")
        }

        sb.append("=== IRC Code Book: ${top.title} (${top.archiveName}) ===\n")
        val headerOverhead = sb.length
        val bodyBudget = (RowSafeTruncator.DEFAULT_CODE_BOOK_BUDGET - headerOverhead).coerceAtLeast(800)
        sb.append(
            RowSafeTruncator.truncate(
                body = top.body,
                maxChars = bodyBudget,
                spanHint = cleaned.spanHint,
                keywords = cleaned.keywords,
                tableRefHint = top.sectionId.ifBlank { top.title }
            )
        )

        // Mention referenced tables (e.g. Table R602.7(1), Table R602.7(2)) for a second lookup if needed
        val referencedTables = Regex("""(?i)\bTable\s+[RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)*(?:\([0-9A-Za-z]+\))?""")
            .findAll(top.body)
            .map { "Table " + it.value.substringAfter(" ").trim().uppercase(Locale.ROOT) }
            .filter { ref -> !top.title.contains(ref, ignoreCase = true) && !top.sectionId.contains(ref, ignoreCase = true) }
            .distinct()
            .toList()

        if (results.size > 1 || referencedTables.isNotEmpty()) {
            sb.append("\n\n---\n")
            if (results.size > 1) {
                sb.append("Other matching IRC sections:\n")
                results.drop(1).take(4).forEachIndexed { idx, sec ->
                    sb.append("${idx + 2}. ${sec.title}\n")
                }
            }
            if (referencedTables.isNotEmpty()) {
                sb.append("Referenced tables for follow-up lookup (call searchCodeBook with table name if needed): ")
                sb.append(referencedTables.joinToString(", "))
                sb.append("\n")
            }
        }

        return sb.toString().trim()
    }
}

/**
 * Truncates IRC / building code text and pipe-delimited tables to a strict character budget
 * without ever splitting a table row in half.
 *
 * Priority when a table exceeds [maxChars]:
 * 1. Always preserve section title, table caption, and table header row(s).
 * 2. Prioritize data rows matching [spanHint] (e.g. 4 ft row for a 41" opening).
 * 3. Prioritize data rows matching query [keywords] (lumber size, snow load, building width, etc.).
 * 4. Fill remaining budget with other data rows in order.
 * 5. Keep all selected rows in their original top-to-bottom order and append a truncation note
 *    whenever rows are omitted.
 */
object RowSafeTruncator {
    const val DEFAULT_CODE_BOOK_BUDGET = 2400

    private val TABLE_REF_REGEX = Regex(
        """(?i)\bTable\s+[RMNPEGA][A-Z]?\d{3,4}(?:\.\d+)*(?:\([0-9A-Za-z]+\))?"""
    )

    private val SPAN_HINT_FT_REGEX = Regex(
        """(?i)\((\d+)\s*ft\)|\b(\d+(?:\.\d+)?)\s*ft\b"""
    )

    fun truncate(
        body: String,
        maxChars: Int = DEFAULT_CODE_BOOK_BUDGET,
        spanHint: String? = null,
        keywords: List<String> = emptyList(),
        tableRefHint: String? = null
    ): String {
        val trimmed = body.trim()
        if (trimmed.length <= maxChars) return trimmed
        if (maxChars <= 0) return ""

        val lines = trimmed.lines()
        val hasPipeTable = lines.any { isPipeRow(it) }
        if (!hasPipeTable) {
            return truncateProseByLines(lines, maxChars)
        }

        // Detect table label for truncation notice
        val detectedTableRef = TABLE_REF_REGEX.find(trimmed)?.value
            ?: tableRefHint?.takeIf { it.isNotBlank() }?.let {
                if (it.startsWith("Table", ignoreCase = true)) it else "Table $it"
            }
            ?: "the full table"

        // Locate first pipe row
        val firstPipeIdx = lines.indexOfFirst { isPipeRow(it) }
        val lastPipeIdx = lines.indexOfLast { isPipeRow(it) }

        // Separate leading context (title, short prose, table caption), table lines, and trailing notes
        val leadingLines = lines.subList(0, firstPipeIdx)
        val tableLines = lines.subList(firstPipeIdx, lastPipeIdx + 1)
        val trailingLines = if (lastPipeIdx + 1 < lines.size) lines.subList(lastPipeIdx + 1, lines.size) else emptyList()

        // Identify header rows inside tableLines: first pipe row + optional separator/sub-header row
        val headerIndices = mutableSetOf<Int>()
        val dataRowIndices = mutableListOf<Int>()
        var seenFirstPipe = false
        for (i in tableLines.indices) {
            val l = tableLines[i].trim()
            if (l.isBlank()) continue
            if (!seenFirstPipe && isPipeRow(l)) {
                headerIndices.add(i)
                seenFirstPipe = true
            } else if (headerIndices.size == 1 && (isSeparatorRow(l) || isLikelySubHeaderRow(l))) {
                headerIndices.add(i)
            } else if (isPipeRow(l)) {
                dataRowIndices.add(i)
            }
        }

        // Build required prefix: keep table caption (last 1-2 non-blank lines before table) and leading title/prose
        val captionIndices = mutableSetOf<Int>()
        for (i in leadingLines.indices.reversed()) {
            val l = leadingLines[i].trim()
            if (l.isNotBlank()) {
                captionIndices.add(i)
                if (l.contains("TABLE", ignoreCase = true) || captionIndices.size >= 2) break
            }
        }

        // Reserve budget for required header rows + footer notice + caption
        val footerReserve = 90
        val headerBlock = headerIndices.sorted().joinToString("\n") { tableLines[it] }
        val captionBlock = captionIndices.sorted().joinToString("\n") { leadingLines[it] }

        // Allow leading prose up to 35% of budget (never dropping title/caption)
        val maxLeadingBudget = (maxChars * 0.35).toInt().coerceAtLeast(captionBlock.length)
        val keptLeading = buildLeadingBlock(leadingLines, captionIndices, maxLeadingBudget)

        val fixedPrefix = buildString {
            if (keptLeading.isNotBlank()) {
                append(keptLeading).append("\n")
            }
            if (headerBlock.isNotBlank()) {
                append(headerBlock)
            }
        }.trimEnd()

        if (fixedPrefix.length >= maxChars) {
            // Even the prefix is huge: keep caption + header rows intact if they fit
            val minimal = buildString {
                if (captionBlock.isNotBlank()) append(captionBlock).append("\n")
                append(headerBlock)
            }.trimEnd()
            return if (minimal.length <= maxChars) minimal else truncateProseByLines(minimal.lines(), maxChars)
        }

        val targetSpanFeet = extractTargetSpanFeet(spanHint)
        val normKeywords = keywords
            .map { it.lowercase(Locale.ROOT).trim() }
            .filter { it.length >= 2 }
            .distinct()

        // Score every data row: tier 2 = spanHint match, tier 1 = keyword match count, tier 0 = remaining
        data class ScoredRow(val index: Int, val line: String, val spanMatch: Boolean, val kwScore: Int)

        val scoredRows = dataRowIndices.map { idx ->
            val row = tableLines[idx]
            val lower = row.lowercase(Locale.ROOT)
            val matchesSpan = targetSpanFeet != null && rowMatchesSpanFeet(lower, targetSpanFeet)
            val kwHits = normKeywords.count { kw -> lower.contains(kw) }
            ScoredRow(idx, row, matchesSpan, kwHits)
        }

        // Order by priority: spanMatch desc, kwScore desc, original index asc
        val prioritized = scoredRows.sortedWith(
            compareByDescending<ScoredRow> { it.spanMatch }
                .thenByDescending { it.kwScore }
                .thenBy { it.index }
        )

        val selectedIndices = LinkedHashSet<Int>()
        var usedChars = fixedPrefix.length
        val remainingForRows = maxChars - usedChars - footerReserve

        var rowChars = 0
        for (sr in prioritized) {
            val addition = sr.line.length + 1 // +1 for newline
            if (rowChars + addition <= remainingForRows) {
                selectedIndices.add(sr.index)
                rowChars += addition
            }
        }

        // If ALL data rows fit without needing footerReserve, include any remaining ones that fit within maxChars
        if (selectedIndices.size < scoredRows.size) {
            val allRowsLen = scoredRows.sumOf { it.line.length + 1 }
            if (fixedPrefix.length + allRowsLen <= maxChars) {
                scoredRows.forEach { selectedIndices.add(it.index) }
            }
        }

        val droppedRows = scoredRows.size - selectedIndices.size
        val result = StringBuilder(fixedPrefix)
        for (idx in selectedIndices.sorted()) {
            if (result.isNotEmpty()) result.append("\n")
            result.append(tableLines[idx])
        }

        if (droppedRows > 0) {
            val notice = "\n[table truncated — $droppedRows more rows; ask for $detectedTableRef]"
            if (result.length + notice.length <= maxChars) {
                result.append(notice)
            } else {
                // Drop last added lowest-priority row to guarantee notice fits within maxChars
                val shortNotice = "\n[table truncated — $droppedRows more rows]"
                if (result.length + shortNotice.length <= maxChars) {
                    result.append(shortNotice)
                }
            }
        } else if (trailingLines.isNotEmpty()) {
            // Append trailing prose lines that fit cleanly
            for (tl in trailingLines) {
                val add = tl.length + 1
                if (result.length + add <= maxChars) {
                    result.append("\n").append(tl)
                } else {
                    break
                }
            }
        }

        return result.toString().trimEnd()
    }

    private fun isPipeRow(line: String): Boolean {
        val t = line.trim()
        return t.contains("|") && t.length >= 3
    }

    private fun isSeparatorRow(line: String): Boolean {
        val stripped = line.replace("|", "").replace("-", "").replace(":", "").trim()
        return line.contains("|") && line.contains("-") && stripped.isEmpty()
    }

    private fun isLikelySubHeaderRow(line: String): Boolean {
        if (!isPipeRow(line)) return false
        val cells = line.split("|").map { it.trim() }.filter { it.isNotEmpty() }
        if (cells.isEmpty()) return false
        // Sub-header rows have mostly letters/units and no typical span entries like "4-0" or bare row numbers
        val hasSpanValue = cells.any { Regex("""^\d+-\d+$""").matches(it) }
        if (hasSpanValue) return false
        val alphaCells = cells.count { cell -> cell.any { it.isLetter() } }
        return alphaCells == cells.size
    }

    private fun buildLeadingBlock(
        leadingLines: List<String>,
        captionIndices: Set<Int>,
        maxBudget: Int
    ): String {
        val nonBlank = leadingLines.mapIndexedNotNull { idx, s ->
            if (s.isNotBlank()) idx to s else null
        }
        if (nonBlank.isEmpty()) return ""

        val full = nonBlank.joinToString("\n") { it.second }
        if (full.length <= maxBudget) return full

        // Always keep first line (title) + caption lines, then fill middle lines while within budget
        val mustKeep = LinkedHashSet<Int>()
        mustKeep.add(nonBlank.first().first)
        mustKeep.addAll(captionIndices)

        val chosen = LinkedHashSet<Int>(mustKeep)
        var used = nonBlank.filter { it.first in chosen }.sumOf { it.second.length + 1 }
        for ((idx, line) in nonBlank) {
            if (idx in chosen) continue
            if (used + line.length + 1 <= maxBudget) {
                chosen.add(idx)
                used += line.length + 1
            }
        }
        return nonBlank.filter { it.first in chosen }.joinToString("\n") { it.second }
    }

    private fun truncateProseByLines(lines: List<String>, maxChars: Int): String {
        val sb = StringBuilder()
        for (line in lines) {
            val addition = if (sb.isEmpty()) line.length else line.length + 1
            if (sb.length + addition <= maxChars) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(line)
            } else {
                if (sb.isEmpty()) {
                    // Single line longer than maxChars: trim on word boundary
                    val cut = line.lastIndexOf(' ', maxChars).let { if (it > maxChars / 2) it else maxChars }
                    sb.append(line.take(cut).trimEnd())
                }
                break
            }
        }
        return sb.toString().trimEnd()
    }

    private fun extractTargetSpanFeet(spanHint: String?): Int? {
        if (spanHint.isNullOrBlank()) return null
        val m = SPAN_HINT_FT_REGEX.find(spanHint) ?: return null
        val rounded = m.groupValues[1].toIntOrNull()
        if (rounded != null) return rounded
        val dec = m.groupValues[2].toDoubleOrNull() ?: return null
        return kotlin.math.ceil(dec).toInt()
    }

    private fun rowMatchesSpanFeet(rowLower: String, targetFeet: Int): Boolean {
        val f = targetFeet.toString()
        val firstCell = rowLower.substringBefore("|").trim()
        if (firstCell == f || firstCell == "$f'" || firstCell == "$f ft" || firstCell == "$f-0") return true
        val pattern = Regex("""(?<![\d.])$f(?:-0|'|(?:\s*ft\b)|\s*\|)""")
        return pattern.containsMatchIn(rowLower)
    }
}
