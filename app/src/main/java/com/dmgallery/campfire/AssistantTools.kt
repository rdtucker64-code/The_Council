package com.dmgallery.campfire

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class DateTimeTools(
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Get the current day of the week, date, time, and device time zone. Call this before answering anything about today's date, the time, or relative dates like tomorrow or next Friday.")
    fun getDateTime(): String {
        return try {
            val zdt = ZonedDateTime.now()
            val formatter = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy, h:mm a (VV)", Locale.ENGLISH)
            val res = zdt.format(formatter)
            onSources("Current date/time: $res")
            res
        } catch (t: Throwable) {
            Log.e("DateTimeTools", "getDateTime error", t)
            "Could not determine date and time: ${t.message}"
        }
    }
}

class CalculateTools(
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Calculate a mathematical, unit-conversion, electrical, or construction expression. Supports arithmetic (+, -, *, /, ^), fractions, feet-inches (e.g. 5' 3 1/2\"), percentages, sqrt(), construction helpers: boardfeet(tIn, wIn, lFt), sqft(lFt, wFt), cuyd(lFt, wFt, dIn), area_circle(r), pythag(a, b), acres(sqft), unit conversions: c_to_f, f_to_c, nm_to_ftlb, ftlb_to_nm, psi_to_bar, bar_to_psi, gal_to_l, l_to_gal, lb_to_kg, kg_to_lb, and electrical: amps(w,v), watts(v,a), ohms(v,a).")
    fun calculate(
        @ToolParam(description = "Mathematical or construction expression, e.g. '5\\' 3 1/2\" + 2\\' 9 3/4\"' or '12 * boardfeet(2, 6, 10)'") expression: String
    ): String {
        return try {
            val res = evaluateExpression(expression)
            onSources("Calculated: $expression = $res")
            res
        } catch (t: Throwable) {
            val reason = t.message ?: "Invalid expression"
            onSources("Calculate error: $reason")
            "Could not calculate: $reason. Rewrite the expression using numbers only."
        }
    }

    private data class ValueWithDim(
        val value: Double,
        val dim: Int = 0,
        val isPercentage: Boolean = false
    )

    companion object {
        fun evaluateExpression(rawExpression: String): String {
            if (rawExpression.isBlank()) {
                throw IllegalArgumentException("Empty expression")
            }

            var expr = rawExpression.trim()

            // Feet and Inches: e.g. 5'-3 1/2", 5' 3-1/2", 5' 3 1/2", 5ft 3in, 5' 3", 5'-3", 10' 6
            val ftInRegex = Regex(
                """(\d+(?:\.\d+)?)\s*(?:'|ft\b)(?:\s*-\s*|\s+)(?:(\d+)\s*[- ]\s*(\d+)\/(\d+)|(\d+)\/(\d+)|(\d+(?:\.\d+)?))\s*(?:"|in\b)?(?!\s*(?:'|ft\b))""",
                RegexOption.IGNORE_CASE
            )
            expr = ftInRegex.replace(expr) { m ->
                val feet = m.groupValues[1].toDouble()
                val wholeStr = m.groupValues[2]
                val num1Str = m.groupValues[3]
                val den1Str = m.groupValues[4]
                val num2Str = m.groupValues[5]
                val den2Str = m.groupValues[6]
                val decStr = m.groupValues[7]

                val inches = when {
                    wholeStr.isNotEmpty() -> wholeStr.toDouble() + (num1Str.toDouble() / den1Str.toDouble())
                    num2Str.isNotEmpty() -> num2Str.toDouble() / den2Str.toDouble()
                    decStr.isNotEmpty() -> decStr.toDouble()
                    else -> 0.0
                }
                "len(${feet * 12.0 + inches})"
            }

            // Feet only: 5' or 5ft
            val ftOnlyRegex = Regex("""(\d+(?:\.\d+)?)\s*(?:'|ft\b)""", RegexOption.IGNORE_CASE)
            expr = ftOnlyRegex.replace(expr) { m ->
                val feet = m.groupValues[1].toDouble()
                "len(${feet * 12.0})"
            }

            // Inches with mixed number: 3 1/2" or 3 1/2 in
            val inMixedRegex = Regex("""(\d+)\s*[- ]\s*(\d+)\/(\d+)\s*(?:"|in\b)""", RegexOption.IGNORE_CASE)
            expr = inMixedRegex.replace(expr) { m ->
                val whole = m.groupValues[1].toDouble()
                val num = m.groupValues[2].toDouble()
                val den = m.groupValues[3].toDouble()
                "len(${whole + num / den})"
            }

            // Plain inch fraction: 3/4" or 3/4 in
            val inFracRegex = Regex("""(\d+)\/(\d+)\s*(?:"|in\b)""", RegexOption.IGNORE_CASE)
            expr = inFracRegex.replace(expr) { m ->
                val num = m.groupValues[1].toDouble()
                val den = m.groupValues[2].toDouble()
                "len(${num / den})"
            }

            // Inches with decimal/int: 63.5" or 63.5 in
            val inNumRegex = Regex("""(\d+(?:\.\d+)?)\s*(?:"|in\b)""", RegexOption.IGNORE_CASE)
            expr = inNumRegex.replace(expr) { m ->
                "len(${m.groupValues[1]})"
            }

            // Mixed numbers without unit: e.g. 3 1/2 or 5-1/2
            val mixedNumRegex = Regex("""(?<=\s|^|\()(\d+)\s+([0-9]+)\/([0-9]+)(?=\s|$|\)|\+|-|\*|\/|\^)""")
            expr = mixedNumRegex.replace(expr) { m ->
                val whole = m.groupValues[1].toDouble()
                val num = m.groupValues[2].toDouble()
                val den = m.groupValues[3].toDouble()
                (whole + num / den).toString()
            }

            val parser = ExpressionParser(expr)
            val res = parser.parse()

            return when (res.dim) {
                1 -> {
                    val decInches = formatDecimal(res.value)
                    val ftIn = formatInchesToFeetInches(res.value)
                    "$decInches in = $ftIn"
                }
                2 -> {
                    val sqInches = formatDecimal(res.value)
                    val sqFtVal = res.value / 144.0
                    val sqFt = formatDecimal(sqFtVal)
                    "$sqInches sq in = $sqFt sq ft"
                }
                else -> formatDecimal(res.value)
            }
        }

        private fun formatDecimal(value: Double): String {
            if (value.isNaN()) return "NaN"
            if (value.isInfinite()) throw ArithmeticException("Division by zero")
            return if (value == Math.rint(value)) {
                value.toLong().toString()
            } else {
                String.format(Locale.US, "%.4f", value).trimEnd('0').trimEnd('.')
            }
        }

        fun formatInchesToFeetInches(totalInches: Double): String {
            val isNeg = totalInches < 0
            val absVal = Math.abs(totalInches)
            val totalSixteenths = Math.round(absVal * 16.0)
            val wholeInchesTotal = totalSixteenths / 16
            val remSixteenths = (totalSixteenths % 16).toInt()

            val feet = wholeInchesTotal / 12
            val inches = wholeInchesTotal % 12

            val fracStr = if (remSixteenths == 0) {
                ""
            } else {
                val g = gcd(remSixteenths, 16)
                "${remSixteenths / g}/${16 / g}"
            }

            val s = when {
                fracStr.isEmpty() -> "$feet' $inches\""
                inches == 0L -> "$feet' $fracStr\""
                else -> "$feet' $inches $fracStr\""
            }
            return if (isNeg) "-$s" else s
        }

        private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }

    private class ExpressionParser(private val input: String) {
        private var pos = 0

        fun parse(): ValueWithDim {
            val result = parseExpression()
            skipWhitespace()
            if (pos < input.length) {
                throw IllegalArgumentException("Unexpected character '${input[pos]}'")
            }
            return result
        }

        private fun parseExpression(): ValueWithDim {
            var lhs = parseTerm()
            while (true) {
                skipWhitespace()
                if (pos >= input.length) break
                val c = input[pos]
                if (c == '+') {
                    pos++
                    val rhs = parseTerm()
                    lhs = if (rhs.isPercentage) {
                        ValueWithDim(lhs.value * (1.0 + rhs.value), lhs.dim)
                    } else {
                        ValueWithDim(lhs.value + rhs.value, maxOf(lhs.dim, rhs.dim))
                    }
                } else if (c == '-') {
                    pos++
                    val rhs = parseTerm()
                    lhs = if (rhs.isPercentage) {
                        ValueWithDim(lhs.value * (1.0 - rhs.value), lhs.dim)
                    } else {
                        ValueWithDim(lhs.value - rhs.value, maxOf(lhs.dim, rhs.dim))
                    }
                } else {
                    break
                }
            }
            return lhs
        }

        private fun parseTerm(): ValueWithDim {
            var lhs = parseUnary()
            while (true) {
                skipWhitespace()
                if (pos >= input.length) break
                val c = input[pos]
                if (c == '*') {
                    pos++
                    val rhs = parseUnary()
                    lhs = ValueWithDim(lhs.value * rhs.value, lhs.dim + rhs.dim)
                } else if (c == '/') {
                    pos++
                    val rhs = parseUnary()
                    if (Math.abs(rhs.value) < 1e-15) {
                        throw ArithmeticException("Division by zero")
                    }
                    lhs = ValueWithDim(lhs.value / rhs.value, lhs.dim - rhs.dim)
                } else {
                    break
                }
            }
            return lhs
        }

        private fun parseUnary(): ValueWithDim {
            skipWhitespace()
            if (pos < input.length) {
                val c = input[pos]
                if (c == '+') {
                    pos++
                    return parseUnary()
                }
                if (c == '-') {
                    pos++
                    val sub = parseUnary()
                    return ValueWithDim(-sub.value, sub.dim)
                }
            }
            return parsePower()
        }

        private fun parsePower(): ValueWithDim {
            val lhs = parseFactor()
            skipWhitespace()
            if (pos < input.length && input[pos] == '^') {
                pos++
                val rhs = parseUnary()
                return ValueWithDim(Math.pow(lhs.value, rhs.value), lhs.dim)
            }
            return lhs
        }

        private fun parseFactor(): ValueWithDim {
            skipWhitespace()
            if (pos >= input.length) {
                throw IllegalArgumentException("Unexpected end of expression")
            }

            var factor: ValueWithDim = when {
                input[pos] == '(' -> {
                    pos++
                    val valInside = parseExpression()
                    skipWhitespace()
                    if (pos >= input.length || input[pos] != ')') {
                        throw IllegalArgumentException("Missing closing parenthesis")
                    }
                    pos++
                    valInside
                }
                input[pos].isDigit() || input[pos] == '.' -> {
                    parseNumber()
                }
                input[pos].isLetter() || input[pos] == '_' -> {
                    parseIdentifierOrFunction()
                }
                else -> throw IllegalArgumentException("Unexpected character '${input[pos]}'")
            }

            skipWhitespace()
            if (pos < input.length && input[pos] == '%') {
                pos++
                skipWhitespace()
                if (pos + 1 < input.length && input.substring(pos, pos + 2).equals("of", ignoreCase = true) &&
                    (pos + 2 >= input.length || !input[pos + 2].isLetterOrDigit())) {
                    pos += 2
                    val target = parseExpression()
                    factor = ValueWithDim((factor.value / 100.0) * target.value, target.dim)
                } else {
                    factor = ValueWithDim(factor.value / 100.0, factor.dim, isPercentage = true)
                }
            }
            return factor
        }

        private fun parseNumber(): ValueWithDim {
            val start = pos
            var dotSeen = false
            while (pos < input.length) {
                val ch = input[pos]
                if (ch.isDigit()) {
                    pos++
                } else if (ch == '.' && !dotSeen) {
                    dotSeen = true
                    pos++
                } else {
                    break
                }
            }
            val numStr = input.substring(start, pos)
            val v = numStr.toDoubleOrNull()
                ?: throw IllegalArgumentException("Invalid number '$numStr'")
            return ValueWithDim(v, 0)
        }

        private fun parseIdentifierOrFunction(): ValueWithDim {
            val start = pos
            while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_')) {
                pos++
            }
            val name = input.substring(start, pos).lowercase()
            skipWhitespace()

            if (name == "pi") {
                return ValueWithDim(Math.PI, 0)
            }

            if (pos < input.length && input[pos] == '(') {
                pos++
                val args = mutableListOf<ValueWithDim>()
                skipWhitespace()
                if (pos < input.length && input[pos] != ')') {
                    while (true) {
                        args.add(parseExpression())
                        skipWhitespace()
                        if (pos < input.length && input[pos] == ',') {
                            pos++
                        } else {
                            break
                        }
                    }
                }
                skipWhitespace()
                if (pos >= input.length || input[pos] != ')') {
                    throw IllegalArgumentException("Missing closing parenthesis for function '$name'")
                }
                pos++

                return when (name) {
                    "len" -> {
                        if (args.size != 1) throw IllegalArgumentException("len expects 1 argument")
                        ValueWithDim(args[0].value, 1)
                    }
                    "sqrt" -> {
                        if (args.size != 1) throw IllegalArgumentException("sqrt expects 1 argument")
                        if (args[0].value < 0) throw IllegalArgumentException("sqrt of negative number")
                        ValueWithDim(Math.sqrt(args[0].value), args[0].dim / 2)
                    }
                    "boardfeet" -> {
                        if (args.size != 3) throw IllegalArgumentException("boardfeet(thicknessIn, widthIn, lengthFt) expects 3 arguments")
                        ValueWithDim((args[0].value * args[1].value * args[2].value) / 12.0, 0)
                    }
                    "sqft" -> {
                        if (args.size != 2) throw IllegalArgumentException("sqft(lengthFt, widthFt) expects 2 arguments")
                        ValueWithDim((args[0].value * 12.0) * (args[1].value * 12.0), 2)
                    }
                    "cuyd" -> {
                        if (args.size != 3) throw IllegalArgumentException("cuyd(lengthFt, widthFt, depthIn) expects 3 arguments")
                        ValueWithDim((args[0].value * args[1].value * (args[2].value / 12.0)) / 27.0, 0)
                    }
                    "area_circle" -> {
                        if (args.size != 1) throw IllegalArgumentException("area_circle(r) expects 1 argument")
                        ValueWithDim(Math.PI * args[0].value * args[0].value, if (args[0].dim > 0) args[0].dim * 2 else 0)
                    }
                    "pythag" -> {
                        if (args.size != 2) throw IllegalArgumentException("pythag(a, b) expects 2 arguments")
                        ValueWithDim(Math.hypot(args[0].value, args[1].value), maxOf(args[0].dim, args[1].dim))
                    }
                    "c_to_f" -> {
                        if (args.size != 1) throw IllegalArgumentException("c_to_f(c) expects 1 argument")
                        ValueWithDim(args[0].value * 9.0 / 5.0 + 32.0, 0)
                    }
                    "f_to_c" -> {
                        if (args.size != 1) throw IllegalArgumentException("f_to_c(f) expects 1 argument")
                        ValueWithDim((args[0].value - 32.0) * 5.0 / 9.0, 0)
                    }
                    "nm_to_ftlb" -> {
                        if (args.size != 1) throw IllegalArgumentException("nm_to_ftlb(nm) expects 1 argument")
                        ValueWithDim(args[0].value * 0.73756215, 0)
                    }
                    "ftlb_to_nm" -> {
                        if (args.size != 1) throw IllegalArgumentException("ftlb_to_nm(ftlb) expects 1 argument")
                        ValueWithDim(args[0].value * 1.35581795, 0)
                    }
                    "psi_to_bar" -> {
                        if (args.size != 1) throw IllegalArgumentException("psi_to_bar(psi) expects 1 argument")
                        ValueWithDim(args[0].value * 0.06894757, 0)
                    }
                    "bar_to_psi" -> {
                        if (args.size != 1) throw IllegalArgumentException("bar_to_psi(bar) expects 1 argument")
                        ValueWithDim(args[0].value * 14.5037738, 0)
                    }
                    "gal_to_l" -> {
                        if (args.size != 1) throw IllegalArgumentException("gal_to_l(gal) expects 1 argument")
                        ValueWithDim(args[0].value * 3.78541178, 0)
                    }
                    "l_to_gal" -> {
                        if (args.size != 1) throw IllegalArgumentException("l_to_gal(l) expects 1 argument")
                        ValueWithDim(args[0].value / 3.78541178, 0)
                    }
                    "lb_to_kg" -> {
                        if (args.size != 1) throw IllegalArgumentException("lb_to_kg(lb) expects 1 argument")
                        ValueWithDim(args[0].value * 0.45359237, 0)
                    }
                    "kg_to_lb" -> {
                        if (args.size != 1) throw IllegalArgumentException("kg_to_lb(kg) expects 1 argument")
                        ValueWithDim(args[0].value * 2.20462262, 0)
                    }
                    "amps" -> {
                        if (args.size != 2) throw IllegalArgumentException("amps(watts, volts) expects 2 arguments")
                        if (Math.abs(args[1].value) < 1e-15) throw ArithmeticException("Division by zero")
                        ValueWithDim(args[0].value / args[1].value, 0)
                    }
                    "watts" -> {
                        if (args.size != 2) throw IllegalArgumentException("watts(volts, amps) expects 2 arguments")
                        ValueWithDim(args[0].value * args[1].value, 0)
                    }
                    "ohms" -> {
                        if (args.size != 2) throw IllegalArgumentException("ohms(volts, amps) expects 2 arguments")
                        if (Math.abs(args[1].value) < 1e-15) throw ArithmeticException("Division by zero")
                        ValueWithDim(args[0].value / args[1].value, 0)
                    }
                    "acres" -> {
                        if (args.size != 1) throw IllegalArgumentException("acres(sqft) expects 1 argument")
                        val sqFt = if (args[0].dim == 2) args[0].value / 144.0 else args[0].value
                        ValueWithDim(sqFt / 43560.0, 0)
                    }
                    else -> throw IllegalArgumentException("Unknown function '$name'")
                }
            }

            throw IllegalArgumentException("Unknown variable or function '$name'")
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }
    }
}

/**
 * App-side deterministic header structural estimator (NOT exposed as an LLM @Tool).
 *
 * Called ONLY by the app when Session Facts (plus current user message) contain all four
 * required inputs: span, depth/plies, ground snow load, and building width.
 * Result is injected as reference context; otherwise the model asks one clarifying question.
 */
object HeaderCheckCalculator {

    const val DISCLAIMER = "engineering estimate, verify against code table or engineer"
    const val DEFAULT_SPECIES_GRADE = "SPF #2"
    const val DEFAULT_OVERHANG_FT = 2.0
    const val ROOF_SNOW_FACTOR = 0.7
    const val ROOF_DEAD_PSF = 10.0
    const val WALL_HEADER_DEAD_PSF = 5.0
    const val SNOW_LOAD_DURATION_CD = 1.15
    const val REPETITIVE_MEMBER_CR = 1.0

    data class SpeciesDesignValues(
        val canonicalName: String,
        val fbPsi: Double,
        val fvPsi: Double,
        val fcPerpPsi: Double,
        val ePsi: Double
    )

    // NDS Supplement Table 4A (2" to 4" thick visually graded dimension lumber)
    private val SPECIES_TABLE = mapOf(
        "spf #2" to SpeciesDesignValues("SPF #2", fbPsi = 875.0, fvPsi = 135.0, fcPerpPsi = 425.0, ePsi = 1_400_000.0),
        "spf" to SpeciesDesignValues("SPF #2", fbPsi = 875.0, fvPsi = 135.0, fcPerpPsi = 425.0, ePsi = 1_400_000.0),
        "spruce-pine-fir #2" to SpeciesDesignValues("SPF #2", fbPsi = 875.0, fvPsi = 135.0, fcPerpPsi = 425.0, ePsi = 1_400_000.0),
        "df-l #2" to SpeciesDesignValues("DF-L #2", fbPsi = 900.0, fvPsi = 180.0, fcPerpPsi = 625.0, ePsi = 1_600_000.0),
        "df-l" to SpeciesDesignValues("DF-L #2", fbPsi = 900.0, fvPsi = 180.0, fcPerpPsi = 625.0, ePsi = 1_600_000.0),
        "douglas fir #2" to SpeciesDesignValues("DF-L #2", fbPsi = 900.0, fvPsi = 180.0, fcPerpPsi = 625.0, ePsi = 1_600_000.0),
        "douglas fir-larch #2" to SpeciesDesignValues("DF-L #2", fbPsi = 900.0, fvPsi = 180.0, fcPerpPsi = 625.0, ePsi = 1_600_000.0),
        "hem-fir #2" to SpeciesDesignValues("Hem-Fir #2", fbPsi = 850.0, fvPsi = 150.0, fcPerpPsi = 405.0, ePsi = 1_300_000.0),
        "hem-fir" to SpeciesDesignValues("Hem-Fir #2", fbPsi = 850.0, fvPsi = 150.0, fcPerpPsi = 405.0, ePsi = 1_300_000.0)
    )

    data class HeaderCheckParams(
        val spanIn: Double,
        val depthIn: Double,
        val plies: Int,
        val buildingWidthFt: Double,
        val groundSnowPsf: Double,
        val speciesGrade: String = DEFAULT_SPECIES_GRADE,
        val overhangFt: Double = DEFAULT_OVERHANG_FT,
        val tribWidthFt: Double? = null
    )

    fun resolveSpecies(raw: String): SpeciesDesignValues? {
        val key = raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        if (key.isBlank()) return SPECIES_TABLE["spf #2"]
        return SPECIES_TABLE[key]
    }

    fun actualDepthInches(depthIn: Double): Double = when (depthIn) {
        4.0 -> 3.5
        6.0 -> 5.5
        8.0 -> 7.25
        10.0 -> 9.25
        12.0 -> 11.25
        else -> depthIn
    }

    // NDS Table 4A size factor C_F for F_b (2"-4" thick)
    fun bendingSizeFactorCf(actualDepthIn: Double): Double = when {
        actualDepthIn <= 3.6 -> 1.5
        actualDepthIn <= 5.6 -> 1.3
        actualDepthIn <= 7.35 -> 1.2
        actualDepthIn <= 9.35 -> 1.1
        else -> 1.0
    }

    fun headerCheck(
        spanIn: Double,
        depthIn: Double,
        plies: Int,
        speciesGrade: String = DEFAULT_SPECIES_GRADE,
        buildingWidthFt: Double,
        groundSnowPsf: Double,
        overhangFt: Double = DEFAULT_OVERHANG_FT,
        tribWidthFt: Double? = null
    ): String = check(
        HeaderCheckParams(
            spanIn = spanIn,
            depthIn = depthIn,
            plies = plies,
            buildingWidthFt = buildingWidthFt,
            groundSnowPsf = groundSnowPsf,
            speciesGrade = speciesGrade,
            overhangFt = overhangFt,
            tribWidthFt = tribWidthFt
        )
    )

    fun check(params: HeaderCheckParams): String {
        if (params.spanIn <= 0.0 || params.depthIn <= 0.0 || params.plies <= 0 ||
            params.buildingWidthFt <= 0.0 || params.groundSnowPsf < 0.0
        ) {
            return "Header check error: all dimensions and plies must be positive (ground snow >= 0). ($DISCLAIMER)"
        }

        val species = resolveSpecies(params.speciesGrade)
            ?: return "Header check error: unsupported species/grade '${params.speciesGrade}'. " +
                    "Supported grades: SPF #2, DF-L #2, Hem-Fir #2. ($DISCLAIMER)"

        val d = actualDepthInches(params.depthIn)
        val b = 1.5 * params.plies
        val area = b * d
        val sectionModulus = b * d * d / 6.0
        val momentOfInertia = b * d * d * d / 12.0

        val roofSnowPsf = ROOF_SNOW_FACTOR * params.groundSnowPsf
        val deadPsf = ROOF_DEAD_PSF + WALL_HEADER_DEAD_PSF
        val totalPsf = roofSnowPsf + deadPsf

        val tribAssumed = params.tribWidthFt == null
        val effTribFt = params.tribWidthFt ?: (params.buildingWidthFt / 2.0 + params.overhangFt)

        val wTotalPlf = totalPsf * effTribFt
        val wTotalPli = wTotalPlf / 12.0
        val wLivePli = (roofSnowPsf * effTribFt) / 12.0

        val l = params.spanIn

        // 1. Bending (C_r = 1.0, C_D = 1.15 snow, C_F from NDS Table 4A)
        val momentLbIn = wTotalPli * l * l / 8.0
        val fbActual = momentLbIn / sectionModulus
        val cf = bendingSizeFactorCf(d)
        val fbAllow = species.fbPsi * SNOW_LOAD_DURATION_CD * cf * REPETITIVE_MEMBER_CR
        val bendingRatio = (fbActual / fbAllow) * 100.0

        // 2. Shear (conservative V = wL/2)
        val shearLb = wTotalPli * l / 2.0
        val fvActual = 1.5 * shearLb / area
        val fvAllow = species.fvPsi * SNOW_LOAD_DURATION_CD
        val shearRatio = (fvActual / fvAllow) * 100.0

        // 3. Snow/live deflection vs L/240
        val deltaIn = if (wLivePli > 0.0) {
            (5.0 * wLivePli * Math.pow(l, 4.0)) / (384.0 * species.ePsi * momentOfInertia)
        } else 0.0
        val deltaLimitIn = l / 240.0
        val deflectionRatio = (deltaIn / deltaLimitIn) * 100.0

        // 4. End bearing & minimum jack studs per end
        val reactionLb = shearLb
        val reqBearingIn = reactionLb / (species.fcPerpPsi * b)
        val jackStudsPerEnd = maxOf(1, Math.ceil(reqBearingIn / 1.5).toInt())

        val checks = listOf(
            "Bending" to bendingRatio,
            "Shear" to shearRatio,
            "Deflection (L/240)" to deflectionRatio
        )
        val governing = checks.maxByOrNull { it.second }!!
        val overallPass = bendingRatio <= 100.0 && shearRatio <= 100.0 && deflectionRatio <= 100.0

        fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
        fun fmt2(v: Double) = String.format(Locale.US, "%.2f", v)
        fun fmt3(v: Double) = String.format(Locale.US, "%.3f", v)

        val tribLine = if (tribAssumed) {
            "Tributary width: ${fmt1(effTribFt)} ft (assumed ${fmt1(params.buildingWidthFt)}/2 + ${fmt1(params.overhangFt)} ft overhang)"
        } else {
            "Tributary width: ${fmt1(effTribFt)} ft (specified)"
        }

        return buildString {
            append("=== HEADER CHECK (${params.plies}-ply actual ${fmt2(b)}\"x${fmt2(d)}\" ${species.canonicalName}, span ${fmt1(l)}\" = ${fmt2(l / 12.0)} ft) ===\n")
            append("Load assumptions: Roof snow = 0.7 x ${fmt1(params.groundSnowPsf)} psf ground = ${fmt1(roofSnowPsf)} psf; ")
            append("Dead = ${fmt1(ROOF_DEAD_PSF)} psf roof + ${fmt1(WALL_HEADER_DEAD_PSF)} psf wall/header = ${fmt1(deadPsf)} psf; ")
            append("Total = ${fmt1(totalPsf)} psf. $tribLine -> w = ${fmt1(wTotalPlf)} plf.\n")
            append("Factors: C_D = $SNOW_LOAD_DURATION_CD (snow), C_F = $cf, C_r = $REPETITIVE_MEMBER_CR, S = ${fmt1(sectionModulus)} in^3.\n")
            append("- Bending: ${fmt1(bendingRatio)}% (${fmt1(fbActual)} / ${fmt1(fbAllow)} psi) -> ${if (bendingRatio <= 100.0) "PASS" else "FAIL"}\n")
            append("- Shear: ${fmt1(shearRatio)}% (${fmt1(fvActual)} / ${fmt1(fvAllow)} psi) -> ${if (shearRatio <= 100.0) "PASS" else "FAIL"}\n")
            append("- Deflection (snow vs L/240): ${fmt1(deflectionRatio)}% (${fmt3(deltaIn)}\" / ${fmt3(deltaLimitIn)}\") -> ${if (deflectionRatio <= 100.0) "PASS" else "FAIL"}\n")
            append("- End bearing: R = ${fmt1(reactionLb)} lb/end, min bearing ${fmt2(reqBearingIn)}\" -> >= $jackStudsPerEnd jack stud(s)/end (bearing only; check code table for NJ)\n")
            append("Result: ${if (overallPass) "PASS" else "FAIL"} (governing: ${governing.first} at ${fmt1(governing.second)}%).\n")
            append("Note: $DISCLAIMER")
        }
    }

    /**
     * Extracts HeaderCheckParams ONLY when all four required inputs (span, depth/plies,
     * ground snow load, and building width) are explicitly present in user-supplied facts.
     * Returns null if any required input is missing so the model asks a clarifying question.
     */
    fun extractFromFacts(sessionNotes: String, currentUserMessage: String = ""): HeaderCheckParams? {
        val combined = listOf(sessionNotes, currentUserMessage)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        if (combined.isBlank()) return null

        val lower = combined.lowercase(Locale.ROOT)
        // Must look like a header/framing discussion
        if (!lower.contains("header") && !lower.contains("lintel") && !lower.contains("2x6") &&
            !lower.contains("2x8") && !lower.contains("2x10") && !lower.contains("2x12")
        ) {
            return null
        }

        val (plies, depthNominal) = extractPliesAndDepth(combined) ?: return null
        val spanIn = extractSpanInches(combined) ?: return null
        val buildingWidthFt = extractBuildingWidthFt(combined) ?: return null
        val groundSnowPsf = extractGroundSnowPsf(combined) ?: return null

        val species = when {
            Regex("""(?i)\b(?:df-?l|doug(?:las)?\s*fir)\b""").containsMatchIn(combined) -> "DF-L #2"
            Regex("""(?i)\bhem-?fir\b""").containsMatchIn(combined) -> "Hem-Fir #2"
            else -> DEFAULT_SPECIES_GRADE
        }

        val overhangFt = extractOverhangFt(combined) ?: DEFAULT_OVERHANG_FT

        return HeaderCheckParams(
            spanIn = spanIn,
            depthIn = depthNominal,
            plies = plies,
            buildingWidthFt = buildingWidthFt,
            groundSnowPsf = groundSnowPsf,
            speciesGrade = species,
            overhangFt = overhangFt
        )
    }

    private fun extractPliesAndDepth(text: String): Pair<Int, Double>? {
        // Explicit ply count + nominal 2xN: "3-ply 2x6", "3 ply 2x6", "triple 2x6", "double 2x10", "3-2x6", "2-2x10"
        val wordPlyRegex = Regex("""(?i)\b(single|double|triple|quad|\d)\s*(?:-?\s*ply\s+|-)\s*2\s*x\s*(4|6|8|10|12)\b""")
        val allMatches = wordPlyRegex.findAll(text).toList()
        if (allMatches.isNotEmpty()) {
            // Prefer the last match (most recent user update)
            val m = allMatches.last()
            val plyToken = m.groupValues[1].lowercase(Locale.ROOT)
            val plies = when (plyToken) {
                "single" -> 1
                "double" -> 2
                "triple" -> 3
                "quad" -> 4
                else -> plyToken.toIntOrNull() ?: return null
            }
            val depth = m.groupValues[2].toDoubleOrNull() ?: return null
            if (plies in 1..6) return plies to depth
        }
        return null
    }

    private fun extractSpanInches(text: String): Double? {
        // 1. Feet-inches near span/opening/door/window: e.g. 3'-2 1/2" span or 3' 2" opening
        val ftInSpanRegex = Regex(
            """(?i)(?:span|opening|door|window|header)[^.\n]{0,28}?\b(\d+)\s*'\s*[-]?\s*(\d+)(?:\s+(\d+)/(\d+))?\s*"?|\b(\d+)\s*'\s*[-]?\s*(\d+)(?:\s+(\d+)/(\d+))?\s*"?\s*(?:span|opening|door|window|header)"""
        )
        val ftInMatches = ftInSpanRegex.findAll(text).toList()
        if (ftInMatches.isNotEmpty()) {
            val m = ftInMatches.last()
            val ft = (m.groupValues[1].ifEmpty { m.groupValues[5] }).toDoubleOrNull()
            val ins = (m.groupValues[2].ifEmpty { m.groupValues[6] }).toDoubleOrNull()
            val num = (m.groupValues[3].ifEmpty { m.groupValues[7] }).toDoubleOrNull() ?: 0.0
            val den = (m.groupValues[4].ifEmpty { m.groupValues[8] }).toDoubleOrNull() ?: 1.0
            if (ft != null && ins != null) {
                val total = ft * 12.0 + ins + (if (den > 0) num / den else 0.0)
                if (total in 12.0..240.0) return total
            }
        }

        // 2. Inches near span/opening/door/window: e.g. "38 1/2 inch", "38.5\" span", "span is 38 1/2", "36\" windows"
        val inSpanRegex = Regex(
            """(?i)(?:span|opening|rough\s+opening|ro|door|window)[^.\n]{0,24}?\b(\d{2,3})(?:\s+(\d+)/(\d+)|\.(\d+))?\s*(?:"|in(?:ch(?:es)?)?)?\b|\b(\d{2,3})(?:\s+(\d+)/(\d+)|\.(\d+))?\s*(?:"|in(?:ch(?:es)?)?)\s*(?:span|opening|wide|door|window)"""
        )
        val inMatches = inSpanRegex.findAll(text).toList()
        if (inMatches.isNotEmpty()) {
            val m = inMatches.last()
            val whole = (m.groupValues[1].ifEmpty { m.groupValues[5] }).toDoubleOrNull()
            val num = (m.groupValues[2].ifEmpty { m.groupValues[6] }).toDoubleOrNull()
            val den = (m.groupValues[3].ifEmpty { m.groupValues[7] }).toDoubleOrNull()
            val dec = (m.groupValues[4].ifEmpty { m.groupValues[8] })
            if (whole != null) {
                val frac = when {
                    num != null && den != null && den > 0 -> num / den
                    dec.isNotEmpty() -> ("0.$dec").toDoubleOrNull() ?: 0.0
                    else -> 0.0
                }
                val total = whole + frac
                if (total in 18.0..240.0 && total !in 91.0..97.0) return total // skip 92 5/8" stud lengths
            }
        }

        // 3. Feet near span/opening: e.g. "openings under 4ft", "4 ft span", "span of 4 feet"
        val ftSpanRegex = Regex(
            """(?i)(?:openings?|spans?|headers?)[^.\n]{0,20}?\b(\d+(?:\.\d+)?)\s*(?:'|ft\b|feet\b|foot\b)|\b(\d+(?:\.\d+)?)\s*(?:'|ft\b|feet\b|foot\b)\s*(?:span|opening|header)"""
        )
        val ftMatches = ftSpanRegex.findAll(text).toList()
        if (ftMatches.isNotEmpty()) {
            val m = ftMatches.last()
            val ft = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toDoubleOrNull()
            if (ft != null && ft in 1.5..20.0) return ft * 12.0
        }

        return null
    }

    private fun extractBuildingWidthFt(text: String): Double? {
        // 1. Footprint dimensions like "28x64" or "28 x 64 ft" (ignore small lumber dims where first < 12)
        val footprintRegex = Regex("""(?i)\b(\d{2,3})\s*x\s*(\d{2,3})\s*(?:ft\b|feet\b|')?""")
        for (m in footprintRegex.findAll(text).toList().reversed()) {
            val a = m.groupValues[1].toDoubleOrNull() ?: continue
            val b = m.groupValues[2].toDoubleOrNull() ?: continue
            val smaller = minOf(a, b)
            val larger = maxOf(a, b)
            if (smaller in 12.0..80.0 && larger in 16.0..200.0) {
                return smaller
            }
        }

        // 2. Explicit building/house width: "28 ft wide", "28' wide", "building width 28", "width is 28 ft"
        val widthRegex = Regex(
            """(?i)(?:building|house|structure|truss)?\s*width\s*(?:is|of|:|=)?\s*(\d{2,3}(?:\.\d+)?)\s*(?:'|ft\b|feet\b)?|\b(\d{2,3}(?:\.\d+)?)\s*(?:'|ft\b|feet\b)\s*wide\b"""
        )
        val m = widthRegex.findAll(text).lastOrNull()
        if (m != null) {
            val w = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toDoubleOrNull()
            if (w != null && w in 12.0..80.0) return w
        }
        return null
    }

    private fun extractGroundSnowPsf(text: String): Double? {
        // "50 psf", "50 psf ground snow", "ground snow load 60", "snow load is 70 psf"
        val snowBeforeRegex = Regex(
            """(?i)\b(\d{2,3}(?:\.\d+)?)\s*psf\b"""
        )
        val m1 = snowBeforeRegex.findAll(text).lastOrNull()
        if (m1 != null) {
            val v = m1.groupValues[1].toDoubleOrNull()
            if (v != null && v in 10.0..200.0) return v
        }

        val snowAfterRegex = Regex(
            """(?i)(?:ground\s+)?snow\s*(?:load)?\s*(?:is|of|:|=)?\s*(\d{2,3}(?:\.\d+)?)\b"""
        )
        val m2 = snowAfterRegex.findAll(text).lastOrNull()
        if (m2 != null) {
            val v = m2.groupValues[1].toDoubleOrNull()
            if (v != null && v in 10.0..200.0) return v
        }
        return null
    }

    private fun extractOverhangFt(text: String): Double? {
        val ftRegex = Regex("""(?i)\b(\d+(?:\.\d+)?)\s*(?:'|ft\b|feet\b)\s*(?:eave\s+)?overhang""")
        ftRegex.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let {
            if (it in 0.0..6.0) return it
        }
        val inRegex = Regex("""(?i)\b(\d+(?:\.\d+)?)\s*(?:"|in(?:ch(?:es)?)?)\s*(?:eave\s+)?overhang""")
        inRegex.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let {
            if (it in 0.0..72.0) return it / 12.0
        }
        return null
    }
}

class CalendarTools(
    private val context: Context,
    private val onSources: (String) -> Unit = {},
    private val turnGuard: TurnGuard? = null,
    private val actionGate: PhoneActionGate? = null
) : ToolSet {

    private fun hasReadCalendarPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    @Tool(description = "Read calendar events between startDate and endDate (format 'yyyy-MM-dd', inclusive). Handles recurring events.")
    fun calendarEvents(
        @ToolParam(description = "Start date in 'yyyy-MM-dd' format, e.g. '2026-11-01'") startDate: String,
        @ToolParam(description = "End date in 'yyyy-MM-dd' format, e.g. '2026-11-07'") endDate: String
    ): String {
        if (!hasReadCalendarPermission()) {
            return "Calendar access not granted. Ask the user to enable it in Settings."
        }
        return try {
            val startLd = LocalDate.parse(startDate.trim())
            val endLd = LocalDate.parse(endDate.trim())
            val startMillis = startLd.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val endMillis = endLd.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
                ContentUris.appendId(this, startMillis)
                ContentUris.appendId(this, endMillis)
            }.build()

            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION
            )

            val selection = "${CalendarContract.Instances.VISIBLE} = 1"
            val sortOrder = "${CalendarContract.Instances.BEGIN} ASC"

            val events = mutableListOf<String>()
            var moreExist = false
            context.contentResolver.query(uri, projection, selection, null, sortOrder)?.use { cursor ->
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                val locIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)

                val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
                val dateFormatter = DateTimeFormatter.ofPattern("EEE MMM d", Locale.ENGLISH)

                while (cursor.moveToNext()) {
                    if (events.size >= 15) {
                        moreExist = true
                        break
                    }
                    val title = cursor.getString(titleIdx).orEmpty().ifBlank { "(No title)" }
                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx)
                    val allDay = cursor.getInt(allDayIdx) == 1
                    val location = cursor.getString(locIdx).orEmpty().trim()

                    val dateStr: String
                    val timeStr: String
                    if (allDay) {
                        val beginZdt = Instant.ofEpochMilli(begin).atZone(java.time.ZoneOffset.UTC)
                        val endZdt = Instant.ofEpochMilli(end).atZone(java.time.ZoneOffset.UTC)
                        dateStr = beginZdt.format(dateFormatter)
                        val endDateAdjusted = endZdt.minusDays(1)
                        timeStr = if (endDateAdjusted.toLocalDate().isAfter(beginZdt.toLocalDate())) {
                            "all day (${beginZdt.format(dateFormatter)} - ${endDateAdjusted.format(dateFormatter)})"
                        } else {
                            "all day"
                        }
                    } else {
                        val beginZdt = Instant.ofEpochMilli(begin).atZone(ZoneId.systemDefault())
                        val endZdt = Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault())
                        dateStr = beginZdt.format(dateFormatter)
                        timeStr = "${beginZdt.format(timeFormatter)}-${endZdt.format(timeFormatter)}"
                    }

                    val locSuffix = if (location.isNotBlank()) " ($location)" else ""
                    events.add("$dateStr, $timeStr: $title$locSuffix")
                }
            }

            if (events.isEmpty()) {
                onSources("Calendar: 0 events")
                return "No events."
            }

            val suffix = if (moreExist) "\n(showing first 15, more exist)" else ""
            onSources("Calendar: ${events.size} event${if (events.size == 1) "" else "s"}")
            events.joinToString("\n") + suffix

            onSources("Calendar: ${events.size} event${if (events.size == 1) "" else "s"}")
            events.joinToString("\n")
        } catch (t: Throwable) {
            Log.e("CalendarTools", "calendarEvents error", t)
            "Could not read calendar: ${t.message}"
        }
    }

    @Tool(description = "Read calendar events for today.")
    fun calendarToday(): String {
        val today = LocalDate.now().toString()
        return calendarEvents(today, today)
    }

    @Tool(description = "Read upcoming calendar events for the next N days (max 30 days).")
    fun calendarUpcoming(
        @ToolParam(description = "Number of upcoming days to check, up to 30") days: Int
    ): String {
        val d = days.coerceIn(1, 30)
        val today = LocalDate.now()
        val end = today.plusDays(d.toLong())
        return calendarEvents(today.toString(), end.toString())
    }

    @Tool(description = "Open the device calendar to add a new event. Does not save directly; opens calendar app for user confirmation.")
    fun calendarAdd(
        @ToolParam(description = "Event title") title: String,
        @ToolParam(description = "Start date and time in 'yyyy-MM-dd HH:mm' format, e.g. '2026-11-03 14:00'") startDateTime: String,
        @ToolParam(description = "Duration in minutes, e.g. 60") durationMinutes: Int,
        @ToolParam(description = "Location (optional, leave empty if none)") location: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.CALENDAR_ADD,
                "",
                "Blocked by TurnGuard (web search used in this turn): ${title.trim()}"
            )
            return "Refused: Web search was used in this turn. Adding calendar events based on web content requires explicit user confirmation. Ask the user if they would like to add this event."
        }
        return try {
            val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            val ldt = LocalDateTime.parse(startDateTime.trim(), formatter)
            val zdt = ldt.atZone(ZoneId.systemDefault())
            val startMillis = zdt.toInstant().toEpochMilli()
            val nowMillis = System.currentTimeMillis()

            if (startMillis < nowMillis) {
                return "Cannot add event in the past. Specified time is $startDateTime but current time is ${LocalDateTime.now().format(formatter)}."
            }

            val dur = if (durationMinutes <= 0) 60 else durationMinutes
            val endMillis = startMillis + dur * 60 * 1000L

            val openCalendarAction: () -> String = {
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(CalendarContract.Events.TITLE, title.trim())
                    if (location.isNotBlank()) {
                        putExtra(CalendarContract.Events.EVENT_LOCATION, location.trim())
                    }
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                    putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                onSources("Calendar: event prefilled for user confirmation")
                "Opened the calendar for the user to confirm. Not saved until they tap Save."
            }

            if (actionGate != null) {
                val details = buildString {
                    append("${title.trim()} at ${startDateTime.trim()} (${dur} min)")
                    if (location.isNotBlank()) append(" • ${location.trim()}")
                }
                actionGate.requestApproval(
                    kind = OutwardActionKind.CALENDAR_ADD,
                    title = "Add Calendar Event",
                    recipient = "Device Calendar",
                    content = details,
                    irreversible = false,
                    irreversibilityLabel = "Reversible — opens calendar event draft",
                    execute = openCalendarAction
                )
            } else {
                openCalendarAction()
            }
        } catch (t: Throwable) {
            Log.e("CalendarTools", "calendarAdd error", t)
            "Could not open calendar: ${t.message}"
        }
    }
}
