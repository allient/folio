package com.allient.folio

/** Just enough JSON writing: no spaces, keys in the order written. */
internal class JsonWriter(val out: StringBuilder) {
    private var comma = false
    private var afterName = false

    private fun prefix() {
        if (afterName) afterName = false else if (comma) out.append(',')
    }

    fun beginObject() = apply { prefix(); out.append('{'); comma = false }
    fun endObject() = apply { out.append('}'); comma = true }
    fun beginArray() = apply { prefix(); out.append('['); comma = false }
    fun endArray() = apply { out.append(']'); comma = true }
    fun name(key: String) = apply { if (comma) out.append(','); quote(key); out.append(':'); comma = false; afterName = true }

    fun string(value: String) = apply { prefix(); quote(value); comma = true }
    fun number(value: Int) = apply { prefix(); out.append(value); comma = true }
    fun number(value: Long) = apply { prefix(); out.append(value); comma = true }
    fun number(value: Float) = apply { prefix(); out.append(spell(value.toDouble(), value.toString())); comma = true }
    fun number(value: Double) = apply { prefix(); out.append(if (value == 0.0 && 1.0 / value < 0) "-0" else spell(value, value.toString())); comma = true }
    /** Text that is already JSON, as the next value. */
    fun raw(json: String) = apply { prefix(); out.append(json); comma = true }
    fun nullValue() = apply { prefix(); out.append("null"); comma = true }

    fun field(key: String, value: String) = name(key).string(value)
    fun field(key: String, value: Int) = name(key).number(value)
    fun field(key: String, value: Long) = name(key).number(value)
    fun field(key: String, value: Float) = name(key).number(value)
    fun field(key: String, value: Double) = name(key).number(value)
    fun field(key: String, value: Boolean) = apply { name(key); prefix(); out.append(if (value) "true" else "false"); comma = true }

    /**
     * A number the way org.json's `numberToString` spells it: a whole number without a decimal point, anything else
     * as the number's own text. A NaN or infinite number throws, so a broken value fails the save instead of
     * writing broken JSON.
     */
    private fun spell(double: Double, text: String): String {
        require(double.isFinite()) { "Forbidden numeric value: $double" }
        val whole = double.toLong()
        return if (double == whole.toDouble()) whole.toString() else text
    }

    /** The escapes org.json's writer uses: quote, backslash and slash with a backslash, and the control characters. */
    private fun quote(value: String) {
        out.append('"')
        for (c in value) {
            when (c) {
                '"', '\\', '/' -> out.append('\\').append(c)
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\u000c' -> out.append("\\f")
                else -> if (c.code <= 0x1F) out.append("\\u").append(c.code.toString(16).padStart(4, '0')) else out.append(c)
            }
        }
        out.append('"')
    }
}
