package org.json

/**
 * Pure Kotlin test-classpath implementation of [JSONObject] and [JSONArray] so JVM unit tests
 * can run offline without Android framework stub exceptions ("Method ... in org.json.JSONObject not mocked").
 */
open class JSONException(message: String) : RuntimeException(message)

open class JSONObject() {
    internal val map = LinkedHashMap<String, Any?>()

    constructor(json: String) : this() {
        val trimmed = json.trim()
        if (trimmed.isNotEmpty()) {
            val parsed = SimpleJsonParser(trimmed).parseObject()
            map.putAll(parsed.map)
        }
    }

    constructor(copyFrom: Map<*, *>) : this() {
        for ((k, v) in copyFrom) {
            if (k != null) map[k.toString()] = wrap(v)
        }
    }

    fun put(name: String, value: Boolean): JSONObject {
        map[name] = value
        return this
    }

    fun put(name: String, value: Double): JSONObject {
        map[name] = value
        return this
    }

    fun put(name: String, value: Int): JSONObject {
        map[name] = value
        return this
    }

    fun put(name: String, value: Long): JSONObject {
        map[name] = value
        return this
    }

    fun put(name: String, value: Any?): JSONObject {
        if (value == null || value === NULL) {
            map.remove(name)
        } else {
            map[name] = value
        }
        return this
    }

    fun has(name: String): Boolean = map.containsKey(name) && map[name] !== NULL

    fun isNull(name: String): Boolean = !map.containsKey(name) || map[name] == null || map[name] === NULL

    fun remove(name: String): Any? = map.remove(name)

    fun length(): Int = map.size

    fun keys(): Iterator<String> = map.keys.toList().iterator()

    fun names(): JSONArray? {
        if (map.isEmpty()) return null
        val arr = JSONArray()
        map.keys.forEach { arr.put(it) }
        return arr
    }

    fun opt(name: String): Any? = map[name]

    fun get(name: String): Any = map[name] ?: throw JSONException("No value for $name")

    fun optString(name: String): String = optString(name, "")

    fun optString(name: String, fallback: String): String {
        val v = map[name]
        return if (v == null || v === NULL) fallback else v.toString()
    }

    fun getString(name: String): String {
        val v = map[name] ?: throw JSONException("No value for $name")
        if (v === NULL) throw JSONException("Null value for $name")
        return v.toString()
    }

    fun optInt(name: String): Int = optInt(name, 0)

    fun optInt(name: String, fallback: Int): Int {
        val v = map[name] ?: return fallback
        return when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: fallback
            else -> fallback
        }
    }

    fun getInt(name: String): Int {
        val v = map[name] ?: throw JSONException("No value for $name")
        return when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: throw JSONException("Not an int: $name")
            else -> throw JSONException("Not an int: $name")
        }
    }

    fun optLong(name: String): Long = optLong(name, 0L)

    fun optLong(name: String, fallback: Long): Long {
        val v = map[name] ?: return fallback
        return when (v) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull() ?: fallback
            else -> fallback
        }
    }

    fun getLong(name: String): Long {
        val v = map[name] ?: throw JSONException("No value for $name")
        return when (v) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull() ?: throw JSONException("Not a long: $name")
            else -> throw JSONException("Not a long: $name")
        }
    }

    fun optDouble(name: String): Double = optDouble(name, Double.NaN)

    fun optDouble(name: String, fallback: Double): Double {
        val v = map[name] ?: return fallback
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optBoolean(name: String): Boolean = optBoolean(name, false)

    fun optBoolean(name: String, fallback: Boolean): Boolean {
        val v = map[name] ?: return fallback
        return when (v) {
            is Boolean -> v
            is String -> when (v.trim().lowercase()) {
                "true" -> true
                "false" -> false
                else -> fallback
            }
            else -> fallback
        }
    }

    fun getBoolean(name: String): Boolean {
        val v = map[name] ?: throw JSONException("No value for $name")
        return when (v) {
            is Boolean -> v
            is String -> v.trim().toBooleanStrictOrNull() ?: throw JSONException("Not a boolean: $name")
            else -> throw JSONException("Not a boolean: $name")
        }
    }

    fun optJSONObject(name: String): JSONObject? = map[name] as? JSONObject

    fun getJSONObject(name: String): JSONObject =
        map[name] as? JSONObject ?: throw JSONException("Not a JSONObject: $name")

    fun optJSONArray(name: String): JSONArray? = map[name] as? JSONArray

    fun getJSONArray(name: String): JSONArray =
        map[name] as? JSONArray ?: throw JSONException("Not a JSONArray: $name")

    override fun toString(): String = buildString {
        append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) append(',')
            first = false
            append(quote(k))
            append(':')
            append(valueToString(v))
        }
        append('}')
    }

    fun toString(indentSpaces: Int): String = toString()

    companion object {
        @JvmField
        val NULL: Any = object {
            override fun toString(): String = "null"
            override fun equals(other: Any?): Boolean = other === this || other == null
            override fun hashCode(): Int = 0
        }

        @JvmStatic
        fun quote(data: String?): String {
            if (data == null) return "\"\""
            return buildString(data.length + 2) {
                append('"')
                for (ch in data) {
                    when (ch) {
                        '\\' -> append("\\\\")
                        '"' -> append("\\\"")
                        '\b' -> append("\\b")
                        '\u000C' -> append("\\f")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        else -> if (ch < ' ') {
                            append(String.format("\\u%04x", ch.code))
                        } else {
                            append(ch)
                        }
                    }
                }
                append('"')
            }
        }

        internal fun wrap(v: Any?): Any? = when (v) {
            null, NULL -> NULL
            is JSONObject, is JSONArray, is Boolean, is Number, is String -> v
            is Collection<*> -> JSONArray(v)
            is Array<*> -> JSONArray(v.toList())
            is Map<*, *> -> JSONObject(v)
            else -> v.toString()
        }

        internal fun valueToString(v: Any?): String = when (v) {
            null, NULL -> "null"
            is Boolean, is Number, is JSONObject, is JSONArray -> v.toString()
            else -> quote(v.toString())
        }
    }
}

open class JSONArray() {
    internal val list = ArrayList<Any?>()

    constructor(json: String) : this() {
        val trimmed = json.trim()
        if (trimmed.isNotEmpty()) {
            val parsed = SimpleJsonParser(trimmed).parseArray()
            list.addAll(parsed.list)
        }
    }

    constructor(copyFrom: Collection<*>?) : this() {
        copyFrom?.forEach { list.add(JSONObject.wrap(it)) }
    }

    fun length(): Int = list.size

    fun put(value: Boolean): JSONArray {
        list.add(value)
        return this
    }

    fun put(value: Double): JSONArray {
        list.add(value)
        return this
    }

    fun put(value: Int): JSONArray {
        list.add(value)
        return this
    }

    fun put(value: Long): JSONArray {
        list.add(value)
        return this
    }

    fun put(value: Any?): JSONArray {
        list.add(value ?: JSONObject.NULL)
        return this
    }

    fun put(index: Int, value: Any?): JSONArray {
        while (list.size <= index) list.add(JSONObject.NULL)
        list[index] = value ?: JSONObject.NULL
        return this
    }

    fun opt(index: Int): Any? = list.getOrNull(index)

    fun get(index: Int): Any = list.getOrElse(index) { throw JSONException("Index $index out of range") }
        ?: JSONObject.NULL

    fun isNull(index: Int): Boolean {
        val v = list.getOrNull(index)
        return v == null || v === JSONObject.NULL
    }

    fun optString(index: Int): String = optString(index, "")

    fun optString(index: Int, fallback: String): String {
        val v = list.getOrNull(index)
        return if (v == null || v === JSONObject.NULL) fallback else v.toString()
    }

    fun getString(index: Int): String {
        val v = list.getOrElse(index) { throw JSONException("Index $index out of range") }
        if (v == null || v === JSONObject.NULL) throw JSONException("Null at $index")
        return v.toString()
    }

    fun optInt(index: Int): Int = optInt(index, 0)

    fun optInt(index: Int, fallback: Int): Int {
        val v = list.getOrNull(index) ?: return fallback
        return when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: fallback
            else -> fallback
        }
    }

    fun getInt(index: Int): Int {
        val v = list.getOrElse(index) { throw JSONException("Index $index out of range") }
        return when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: throw JSONException("Not an int at $index")
            else -> throw JSONException("Not an int at $index")
        }
    }

    fun optLong(index: Int): Long = optLong(index, 0L)

    fun optLong(index: Int, fallback: Long): Long {
        val v = list.getOrNull(index) ?: return fallback
        return when (v) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optBoolean(index: Int): Boolean = optBoolean(index, false)

    fun optBoolean(index: Int, fallback: Boolean): Boolean {
        val v = list.getOrNull(index) ?: return fallback
        return when (v) {
            is Boolean -> v
            is String -> v.trim().toBooleanStrictOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optJSONObject(index: Int): JSONObject? = list.getOrNull(index) as? JSONObject

    fun getJSONObject(index: Int): JSONObject =
        list.getOrNull(index) as? JSONObject ?: throw JSONException("Not a JSONObject at $index")

    fun optJSONArray(index: Int): JSONArray? = list.getOrNull(index) as? JSONArray

    fun getJSONArray(index: Int): JSONArray =
        list.getOrNull(index) as? JSONArray ?: throw JSONException("Not a JSONArray at $index")

    override fun toString(): String = buildString {
        append('[')
        for (i in list.indices) {
            if (i > 0) append(',')
            append(JSONObject.valueToString(list[i]))
        }
        append(']')
    }
}

private class SimpleJsonParser(private val s: String) {
    private var pos = 0

    private fun skipWhitespace() {
        while (pos < s.length && s[pos].isWhitespace()) pos++
    }

    fun parseObject(): JSONObject {
        skipWhitespace()
        if (pos >= s.length || s[pos] != '{') throw JSONException("Expected '{' at $pos")
        pos++
        val obj = JSONObject()
        skipWhitespace()
        if (pos < s.length && s[pos] == '}') {
            pos++
            return obj
        }
        while (pos < s.length) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            if (pos >= s.length || s[pos] != ':') throw JSONException("Expected ':' at $pos")
            pos++
            skipWhitespace()
            val value = parseValue()
            if (value === JSONObject.NULL) {
                obj.map[key] = JSONObject.NULL
            } else {
                obj.put(key, value)
            }
            skipWhitespace()
            if (pos < s.length && s[pos] == ',') {
                pos++
                continue
            }
            if (pos < s.length && s[pos] == '}') {
                pos++
                return obj
            }
            throw JSONException("Expected ',' or '}' at $pos")
        }
        throw JSONException("Unterminated JSONObject")
    }

    fun parseArray(): JSONArray {
        skipWhitespace()
        if (pos >= s.length || s[pos] != '[') throw JSONException("Expected '[' at $pos")
        pos++
        val arr = JSONArray()
        skipWhitespace()
        if (pos < s.length && s[pos] == ']') {
            pos++
            return arr
        }
        while (pos < s.length) {
            skipWhitespace()
            arr.put(parseValue())
            skipWhitespace()
            if (pos < s.length && s[pos] == ',') {
                pos++
                continue
            }
            if (pos < s.length && s[pos] == ']') {
                pos++
                return arr
            }
            throw JSONException("Expected ',' or ']' at $pos")
        }
        throw JSONException("Unterminated JSONArray")
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= s.length) throw JSONException("Unexpected EOF")
        return when (val ch = s[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            else -> if (ch == '-' || ch.isDigit()) parseNumber() else throw JSONException("Unexpected char '$ch' at $pos")
        }
    }

    private fun parseString(): String {
        if (s[pos] != '"') throw JSONException("Expected '\"' at $pos")
        pos++
        val sb = StringBuilder()
        while (pos < s.length) {
            val ch = s[pos++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                if (pos >= s.length) throw JSONException("Untruncated escape")
                when (val esc = s[pos++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        val hex = s.substring(pos, (pos + 4).coerceAtMost(s.length))
                        pos += 4
                        sb.append(hex.toInt(16).toChar())
                    }
                    else -> sb.append(esc)
                }
            } else {
                sb.append(ch)
            }
        }
        throw JSONException("Unterminated string")
    }

    private fun parseBoolean(): Boolean {
        if (s.startsWith("true", pos)) {
            pos += 4
            return true
        }
        if (s.startsWith("false", pos)) {
            pos += 5
            return false
        }
        throw JSONException("Invalid boolean at $pos")
    }

    private fun parseNull(): Any {
        if (s.startsWith("null", pos)) {
            pos += 4
            return JSONObject.NULL
        }
        throw JSONException("Invalid null at $pos")
    }

    private fun parseNumber(): Number {
        val start = pos
        while (pos < s.length && (s[pos].isDigit() || s[pos] in "-+.eE")) pos++
        val raw = s.substring(start, pos)
        return if (raw.contains('.') || raw.contains('e', ignoreCase = true)) {
            raw.toDoubleOrNull() ?: throw JSONException("Invalid number '$raw'")
        } else {
            raw.toIntOrNull() ?: raw.toLongOrNull() ?: throw JSONException("Invalid number '$raw'")
        }
    }
}
