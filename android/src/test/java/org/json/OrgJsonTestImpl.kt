package org.json

/**
 * Minimal offline unit-test implementation of org.json.JSONObject / JSONArray so JVM unit tests
 * can exercise production JSON parsing and serialization without mocked Android stubs or network deps.
 * Never packaged into the APK (lives exclusively under src/test).
 */
class JSONException(message: String) : RuntimeException(message)

class JSONObject {
    private val map = LinkedHashMap<String, Any?>()

    constructor()
    constructor(json: String) {
        val parsed = MiniJsonParser(json).parseValue()
        if (parsed !is JSONObject) throw JSONException("Expected JSON object")
        map.putAll(parsed.map)
    }

    fun put(key: String, value: Any?): JSONObject {
        map[key] = value
        return this
    }

    fun put(key: String, value: Int): JSONObject = put(key, value as Any)
    fun put(key: String, value: Long): JSONObject = put(key, value as Any)
    fun put(key: String, value: Boolean): JSONObject = put(key, value as Any)
    fun put(key: String, value: Double): JSONObject = put(key, value as Any)

    fun opt(key: String): Any? = map[key]

    fun isNull(key: String): Boolean {
        val v = map[key]
        return v == null || v === NULL
    }

    fun getString(key: String): String {
        val v = map[key] ?: throw JSONException("Missing key: $key")
        if (v === NULL) throw JSONException("Null value for key: $key")
        return v.toString()
    }

    fun optString(key: String): String = optString(key, "")
    fun optString(key: String, fallback: String): String {
        val v = map[key]
        return if (v == null || v === NULL) fallback else v.toString()
    }

    fun optInt(key: String): Int = optInt(key, 0)
    fun optInt(key: String, fallback: Int): Int {
        val v = map[key] ?: return fallback
        return when (v) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optLong(key: String): Long = optLong(key, 0L)
    fun optLong(key: String, fallback: Long): Long {
        val v = map[key] ?: return fallback
        return when (v) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optDouble(key: String): Double = optDouble(key, Double.NaN)
    fun optDouble(key: String, fallback: Double): Double {
        val v = map[key] ?: return fallback
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optBoolean(key: String): Boolean = optBoolean(key, false)
    fun optBoolean(key: String, fallback: Boolean): Boolean {
        val v = map[key] ?: return fallback
        return when (v) {
            is Boolean -> v
            is String -> v.equals("true", ignoreCase = true)
            else -> fallback
        }
    }

    fun optJSONObject(key: String): JSONObject? = map[key] as? JSONObject
    fun optJSONArray(key: String): JSONArray? = map[key] as? JSONArray

    fun keys(): MutableIterator<String> = map.keys.iterator()

    override fun toString(): String = buildString {
        append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) append(',')
            first = false
            append(quote(k)).append(':').append(encodeValue(v))
        }
        append('}')
    }

    companion object {
        @JvmField
        val NULL: Any = object : Any() {
            override fun toString(): String = "null"
        }

        internal fun quote(s: String): String = buildString {
            append('"')
            for (c in s) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }

        internal fun encodeValue(v: Any?): String = when (v) {
            null, NULL -> "null"
            is String -> quote(v)
            is Boolean, is Number, is JSONObject, is JSONArray -> v.toString()
            else -> quote(v.toString())
        }
    }
}

class JSONArray {
    private val list = ArrayList<Any?>()

    constructor()
    constructor(json: String) {
        val parsed = MiniJsonParser(json).parseValue()
        if (parsed !is JSONArray) throw JSONException("Expected JSON array")
        list.addAll(parsed.list)
    }

    fun put(value: Any?): JSONArray {
        list.add(value)
        return this
    }

    fun length(): Int = list.size
    fun optJSONObject(index: Int): JSONObject? = list.getOrNull(index) as? JSONObject
    fun optString(index: Int, fallback: String = ""): String {
        val v = list.getOrNull(index)
        return if (v == null || v === JSONObject.NULL) fallback else v.toString()
    }

    override fun toString(): String = list.joinToString(prefix = "[", postfix = "]") {
        JSONObject.encodeValue(it)
    }
}

private class MiniJsonParser(private val s: String) {
    private var i = 0

    private fun skipWs() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    fun parseValue(): Any? {
        skipWs()
        if (i >= s.length) throw JSONException("Unexpected end of JSON")
        return when (s[i]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> expectLiteral("true", true)
            'f' -> expectLiteral("false", false)
            'n' -> expectLiteral("null", JSONObject.NULL)
            '-', in '0'..'9' -> parseNumber()
            else -> throw JSONException("Unexpected character '${s[i]}' at $i")
        }
    }

    private fun expectLiteral(lit: String, value: Any): Any {
        if (!s.startsWith(lit, i)) throw JSONException("Expected $lit at $i")
        i += lit.length
        return value
    }

    private fun parseObject(): JSONObject {
        val obj = JSONObject()
        i++ // '{'
        skipWs()
        if (i < s.length && s[i] == '}') { i++; return obj }
        while (true) {
            skipWs()
            val key = parseString()
            skipWs()
            if (i >= s.length || s[i] != ':') throw JSONException("Expected ':' at $i")
            i++
            val value = parseValue()
            obj.put(key, value)
            skipWs()
            if (i >= s.length) throw JSONException("Unterminated object")
            when (s[i]) {
                ',' -> i++
                '}' -> { i++; return obj }
                else -> throw JSONException("Expected ',' or '}' at $i")
            }
        }
    }

    private fun parseArray(): JSONArray {
        val arr = JSONArray()
        i++ // '['
        skipWs()
        if (i < s.length && s[i] == ']') { i++; return arr }
        while (true) {
            arr.put(parseValue())
            skipWs()
            if (i >= s.length) throw JSONException("Unterminated array")
            when (s[i]) {
                ',' -> i++
                ']' -> { i++; return arr }
                else -> throw JSONException("Expected ',' or ']' at $i")
            }
        }
    }

    private fun parseString(): String {
        if (i >= s.length || s[i] != '"') throw JSONException("Expected '\"' at $i")
        i++
        val sb = StringBuilder()
        while (i < s.length) {
            val c = s[i++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (i >= s.length) throw JSONException("Unterminated escape")
                    when (val esc = s[i++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 > s.length) throw JSONException("Short unicode escape")
                            sb.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> throw JSONException("Invalid escape \\$esc")
                    }
                }
                else -> sb.append(c)
            }
        }
        throw JSONException("Unterminated string")
    }

    private fun parseNumber(): Number {
        val start = i
        if (s[i] == '-') i++
        while (i < s.length && s[i].isDigit()) i++
        var isFloat = false
        if (i < s.length && s[i] == '.') {
            isFloat = true; i++
            while (i < s.length && s[i].isDigit()) i++
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            isFloat = true; i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            while (i < s.length && s[i].isDigit()) i++
        }
        val token = s.substring(start, i)
        return if (isFloat) token.toDouble() else token.toLong()
    }
}
