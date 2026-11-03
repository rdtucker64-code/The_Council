package com.dmgallery.campfire.estimator

data class ExtractionParse(
    val items: List<WorkItem>,
    val exclusions: Set<String>,
    val lengthFt: Double?,
    val widthFt: Double?,
    val ceilingFt: Double?
)

object WorkItemExtractor {

    const val SYSTEM = """You are a contractor's estimating assistant. Read the job brief and list EVERY distinct piece of work as an ITEM block. Do not ask questions. Do not invent work that the brief does not state or clearly imply. Output only blocks in exactly this form:
ITEM: <short name>
Trade: <one of: demo, site_prep, foundation, framing, roofing, siding, windows_doors, electrical, plumbing, hvac, insulation, drywall, finish_carpentry, paint, fixtures, cleanup>
Action: <new, replace, remove, repair, or keep>
Supplier: <client if the client/customer/homeowner supplies it, contractor if we supply it, unknown if not stated>
Qty: <number or unknown>
Unit: <ea, sqft, lf, lot, or hrs>
Location: <room or area, or unknown>
Details: <sizes, materials, specifics stated in the brief>
Stated: <the exact words from the brief that support this item>
Then optional lines:
ROOM: Length=<ft or unknown>; Width=<ft or unknown>; Ceiling=<ft or unknown>
EXCLUDE: <things the brief says are not included, separated by semicolons>
Rules: 'keep', 'leave', 'stays', 'not touching' means Action: keep. A thing the client supplies has Supplier: client. If the brief says something is relocated or moved, Action is replace and say so in Details. Every ITEM must have a Stated line quoting the brief."""

    private fun normalize(text: String): String {
        return text.lowercase()
            .replace(Regex("""[^\p{L}\p{Nd}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun mapTrade(raw: String): String {
        val t = raw.lowercase().trim().replace('-', '_').replace(' ', '_')
        return when (t) {
            Phases.DEMO -> Phases.DEMO
            Phases.SITEPREP, "siteprep" -> Phases.SITEPREP
            Phases.FOUNDATION -> Phases.FOUNDATION
            Phases.FRAMING -> Phases.FRAMING
            Phases.ROOFING -> Phases.ROOFING
            Phases.SIDING -> Phases.SIDING
            Phases.WINDOWS_DOORS, "windows_and_doors", "windows" -> Phases.WINDOWS_DOORS
            Phases.ELECTRICAL -> Phases.ELECTRICAL
            Phases.PLUMBING -> Phases.PLUMBING
            Phases.HVAC -> Phases.HVAC
            Phases.INSULATION -> Phases.INSULATION
            Phases.DRYWALL -> Phases.DRYWALL
            Phases.FINISH_CARPENTRY, "finishcarpentry", "carpentry", "trim" -> Phases.FINISH_CARPENTRY
            Phases.PAINT, "painting" -> Phases.PAINT
            Phases.FIXTURES, "fixture" -> Phases.FIXTURES
            Phases.CLEANUP -> Phases.CLEANUP
            else -> ""
        }
    }

    private fun mapAction(raw: String): WorkAction? {
        val a = raw.lowercase().trim()
        return when {
            a.contains("new") -> WorkAction.NEW
            a.contains("replace") || a.contains("relocate") || a.contains("move") -> WorkAction.REPLACE
            a.contains("remove") || a.contains("demo") || a.contains("tear") -> WorkAction.REMOVE
            a.contains("repair") || a.contains("fix") || a.contains("patch") -> WorkAction.REPAIR
            a.contains("keep") || a.contains("stay") || a.contains("leave") || a.contains("remain") -> WorkAction.KEEP
            else -> null
        }
    }

    private fun mapSupplier(raw: String): Supplier {
        val s = raw.lowercase().trim()
        return when {
            s.contains("client") || s.contains("customer") || s.contains("homeowner") || s.contains("owner") -> Supplier.CLIENT
            s.contains("contractor") || s.contains("builder") || s.contains("we supply") || s.contains("we provide") -> Supplier.CONTRACTOR
            else -> Supplier.UNKNOWN
        }
    }

    private fun mapQty(raw: String): Double? {
        val match = Regex("""(\d+(?:\.\d+)?)""").find(raw)
        return match?.groupValues?.get(1)?.toDoubleOrNull()
    }

    private fun mapUnit(raw: String): String {
        val u = raw.lowercase().trim()
        return when {
            u.contains("sqft") || u.contains("sq ft") || u.contains("sf") -> "sqft"
            u.contains("lf") || u.contains("lin") -> "lf"
            u.contains("hrs") || u.contains("hour") || u.contains("hr") -> "hrs"
            u.contains("lot") -> "lot"
            u.contains("ea") || u.contains("each") || u.contains("pc") || u.contains("piece") -> "ea"
            u.contains("unknown") -> ""
            else -> u
        }
    }

    fun parse(raw: String, brief: String = ""): ExtractionParse {
        val items = mutableListOf<WorkItem>()
        val exclusions = mutableSetOf<String>()
        var lengthFt: Double? = null
        var widthFt: Double? = null
        var ceilingFt: Double? = null

        for (line in raw.lines()) {
            val trimmed = line.trim()
            val upper = trimmed.uppercase()
            if (upper.startsWith("EXCLUDE:") || upper.startsWith("EXCLUDE ")) {
                val payload = trimmed.substringAfter(':').trim()
                val parts = payload.split(';').map { it.trim().trimEnd('.') }.filter { it.isNotBlank() }
                exclusions.addAll(parts)
            } else if (upper.startsWith("ROOM:") || upper.startsWith("ROOM ")) {
                val payload = trimmed.substringAfter(':').trim()
                val lenMatch = Regex("""Length\s*=\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(payload)
                    ?: Regex("""Length\s*[:\s]\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(payload)
                val widMatch = Regex("""Width\s*=\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(payload)
                    ?: Regex("""Width\s*[:\s]\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(payload)
                val ceilMatch = Regex("""Ceiling\s*=\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(payload)
                    ?: Regex("""Ceiling\s*[:\s]\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(payload)

                lengthFt = lenMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: lengthFt
                widthFt = widMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: widthFt
                ceilingFt = ceilMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: ceilingFt
            }
        }

        val chunks = raw.split(Regex("""(?im)(?:^|\n)\s*(?:[-*•]|\d+\.)?\s*ITEM:\s*"""))
        for (i in 1 until chunks.size) {
            val chunk = chunks[i]
            val chunkLines = chunk.lines()
            val label = chunkLines.firstOrNull()?.trim()?.removeSurrounding("**")?.removeSurrounding("\"")?.trim().orEmpty()
            if (label.isBlank()) continue

            var trade = ""
            var action: WorkAction? = null
            var supplier = Supplier.UNKNOWN
            var qty: Double? = null
            var unit = ""
            var location = ""
            var details = ""
            var stated = ""

            for (j in 1 until chunkLines.size) {
                val line = chunkLines[j].trim()
                val upperLine = line.uppercase()
                if (upperLine.startsWith("ITEM:") || upperLine.startsWith("ROOM:") || upperLine.startsWith("EXCLUDE:")) {
                    break
                }
                val colonIdx = line.indexOf(':')
                if (colonIdx <= 0) continue
                val field = line.substring(0, colonIdx).trim().lowercase().removePrefix("-").trim()
                val value = line.substring(colonIdx + 1).trim().removeSurrounding("**").removeSurrounding("\"").trim()

                when (field) {
                    "trade" -> trade = mapTrade(value)
                    "action" -> action = mapAction(value)
                    "supplier" -> supplier = mapSupplier(value)
                    "qty", "quantity" -> qty = mapQty(value)
                    "unit" -> unit = mapUnit(value)
                    "location" -> location = value.takeIf { !it.equals("unknown", ignoreCase = true) }.orEmpty()
                    "details" -> details = value.takeIf { !it.equals("unknown", ignoreCase = true) }.orEmpty()
                    "stated" -> stated = value.takeIf { !it.equals("unknown", ignoreCase = true) }.orEmpty()
                }
            }

            if (stated.isBlank()) {
                continue
            }

            if (brief.isNotBlank()) {
                val normBrief = normalize(brief)
                val normStated = normalize(stated)
                val isSubstring = normStated.isNotEmpty() && normBrief.contains(normStated)
                if (!isSubstring) {
                    val statedWords = normStated.split(' ').filter { it.isNotBlank() }
                    val briefWords = normBrief.split(' ').filter { it.isNotBlank() }.toSet()
                    val matchingCount = statedWords.count { it in briefWords }
                    val ratio = if (statedWords.isNotEmpty()) matchingCount.toDouble() / statedWords.size else 0.0
                    if (statedWords.size < 4 || ratio < 0.60) {
                        continue
                    }
                }
            }

            val canonicalKey = SpecExtractor.toCanonicalKey(label)
            val key = canonicalKey ?: JobSpec.keyFor(label, trade)

            items.add(
                WorkItem(
                    key = key,
                    label = label,
                    action = action,
                    supplier = supplier,
                    qty = qty,
                    unit = unit,
                    source = Source.BRIEF,
                    trade = trade,
                    location = location,
                    details = details,
                    stated = stated
                )
            )
        }

        return ExtractionParse(
            items = items,
            exclusions = exclusions,
            lengthFt = lengthFt,
            widthFt = widthFt,
            ceilingFt = ceilingFt
        )
    }

    fun parse(raw: String): ExtractionParse = parse(raw, "")

    suspend fun extract(
        brief: String,
        session: LlmSession,
        photoPath: String? = null
    ): ExtractionParse {
        val userPrompt1 = "Job brief: $brief"
        val reply1 = session.generate(
            system = SYSTEM,
            user = userPrompt1,
            maxTokens = 2500,
            temperature = 0.2,
            imagePath = photoPath,
            thinking = true
        )
        val parsed1 = parse(reply1, brief)
        if (parsed1.items.isNotEmpty()) {
            return parsed1
        }

        val userPrompt2 = "$userPrompt1\n\nYour previous reply could not be parsed. Output ONLY ITEM blocks."
        val reply2 = session.generate(
            system = SYSTEM,
            user = userPrompt2,
            maxTokens = 2500,
            temperature = 0.2,
            imagePath = photoPath,
            thinking = true
        )
        return parse(reply2, brief)
    }
}
