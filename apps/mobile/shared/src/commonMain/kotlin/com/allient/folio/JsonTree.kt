package com.allient.folio

/** The JSON `null` as a value, apart from a key that is missing. */
object JNull {
    override fun toString() = "null"
}

/**
 * A JSON object read into memory. Values are String, Int, Long, Double, Boolean, [JNull], [JObject], [JArray] or (for a
 * stroke's points) [PointArrays]. The `opt` and `get` readers convert between types the way `org.json` always did, so a
 * stored value of an odd type reads the same as it did before the reader moved to common code.
 */
class JObject {
    private val values = LinkedHashMap<String, Any>()

    fun put(key: String, value: Any) { values[key] = value }
    fun remove(key: String) = values.remove(key)
    fun has(key: String) = values.containsKey(key)
    fun keys(): List<String> = values.keys.toList()
    fun opt(key: String): Any? = values[key]
    fun get(key: String): Any = values[key] ?: throw JsonFormatException("No value for $key")
    fun isNull(key: String) = values[key].let { it == null || it === JNull }

    fun optString(key: String, fallback: String = ""): String = values[key]?.let(::stringOf) ?: fallback
    fun optInt(key: String, fallback: Int = 0): Int = toInt(values[key]) ?: fallback
    fun optLong(key: String, fallback: Long = 0): Long = toLong(values[key]) ?: fallback
    fun optDouble(key: String, fallback: Double = Double.NaN): Double = toDouble(values[key]) ?: fallback
    fun optBoolean(key: String, fallback: Boolean = false): Boolean = toBoolean(values[key]) ?: fallback
    fun optObject(key: String): JObject? = values[key] as? JObject
    fun optArray(key: String): JArray? = values[key] as? JArray
    fun getString(key: String): String = stringOf(get(key))
    fun getLong(key: String): Long = toLong(get(key)) ?: throw JsonFormatException("Value for $key cannot be converted to long")
    fun getObject(key: String): JObject = get(key) as? JObject ?: throw JsonFormatException("Value for $key is not an object")
    fun getInt(key: String): Int = toInt(get(key)) ?: throw JsonFormatException("Value for $key cannot be converted to int")
    fun getArray(key: String): JArray = get(key) as? JArray ?: throw JsonFormatException("Value for $key is not an array")

    override fun toString(): String = buildString { render(this@JObject, this) }
}

/** A JSON array read into memory; see [JObject]. */
class JArray {
    private val items = ArrayList<Any>()

    fun put(value: Any) { items.add(value) }
    val length: Int get() = items.size
    fun opt(index: Int): Any? = items.getOrNull(index)
    fun get(index: Int): Any = items.getOrNull(index) ?: throw JsonFormatException("Index $index out of range")
    fun getObject(index: Int): JObject = get(index) as? JObject ?: throw JsonFormatException("Value at $index is not an object")
    fun getString(index: Int): String = stringOf(get(index))
    fun optObject(index: Int): JObject? = items.getOrNull(index) as? JObject
    fun optArray(index: Int): JArray? = items.getOrNull(index) as? JArray
    fun optInt(index: Int, fallback: Int = 0): Int = toInt(items.getOrNull(index)) ?: fallback
    fun optDouble(index: Int, fallback: Double = Double.NaN): Double = toDouble(items.getOrNull(index)) ?: fallback

    override fun toString(): String = buildString { render(this@JArray, this) }
}

/** A stroke's points read straight from the stream: four primitives per point instead of an object and boxed numbers. */
class PointArrays(val size: Int, val x: DoubleArray, val y: DoubleArray, val pressure: DoubleArray, val elapsed: LongArray)

private fun stringOf(value: Any): String = if (value is String) value else value.toString()

private fun toInt(value: Any?): Int? = when (value) {
    is Int -> value
    is Long -> value.toInt()
    is Double -> value.toInt()
    is String -> value.trim().toDoubleOrNull()?.toInt()
    else -> null
}

private fun toLong(value: Any?): Long? = when (value) {
    is Long -> value
    is Int -> value.toLong()
    is Double -> value.toLong()
    is String -> value.trim().toDoubleOrNull()?.toLong()
    else -> null
}

private fun toDouble(value: Any?): Double? = when (value) {
    is Double -> value
    is Int -> value.toDouble()
    is Long -> value.toDouble()
    is String -> value.trim().toDoubleOrNull()
    else -> null
}

private fun toBoolean(value: Any?): Boolean? = when (value) {
    is Boolean -> value
    is String -> if (value.equals("true", ignoreCase = true)) true else if (value.equals("false", ignoreCase = true)) false else null
    else -> null
}

private fun render(value: Any?, out: StringBuilder) {
    when (value) {
        is JObject -> {
            out.append('{')
            value.keys().forEachIndexed { index, key -> if (index > 0) out.append(','); render(key, out); out.append(':'); render(value.opt(key), out) }
            out.append('}')
        }
        is JArray -> {
            out.append('[')
            for (index in 0 until value.length) { if (index > 0) out.append(','); render(value.opt(index), out) }
            out.append(']')
        }
        is String -> {
            out.append('"')
            for (c in value) when (c) {
                '"', '\\', '/' -> out.append('\\').append(c)
                '\t' -> out.append("\\t"); '\b' -> out.append("\\b"); '\n' -> out.append("\\n"); '\r' -> out.append("\\r"); '\u000c' -> out.append("\\f")
                else -> if (c.code <= 0x1F) out.append("\\u").append(c.code.toString(16).padStart(4, '0')) else out.append(c)
            }
            out.append('"')
        }
        is PointArrays -> out.append("[]")
        else -> out.append(value.toString())
    }
}
