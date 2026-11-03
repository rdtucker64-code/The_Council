package com.dmgallery.campfire

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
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

    @Tool(description = "Calculate a mathematical or construction expression. Supports arithmetic (+, -, *, /, ^), fractions, feet-inches (e.g. 5' 3 1/2\"), percentages, sqrt(), and construction helpers: boardfeet(tIn, wIn, lFt), sqft(lFt, wFt), cuyd(lFt, wFt, dIn), area_circle(r), pythag(a, b).")
    fun calculate(
        @ToolParam(description = "Mathematical or construction expression, e.g. '5\\' 3 1/2\" + 2\\' 9 3/4\"' or '12 * boardfeet(2, 6, 10)'") expression: String
    ): String {
        return try {
            val res = evaluateExpression(expression)
            onSources("Calculated: $expression = $res")
            res
        } catch (t: Throwable) {
            val reason = t.message ?: "Invalid expression"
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

class CalendarTools(
    private val context: Context,
    private val onSources: (String) -> Unit = {}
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
        } catch (t: Throwable) {
            Log.e("CalendarTools", "calendarAdd error", t)
            "Could not open calendar: ${t.message}"
        }
    }
}
