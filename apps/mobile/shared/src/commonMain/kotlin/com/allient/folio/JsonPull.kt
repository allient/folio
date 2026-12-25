package com.allient.folio

/** Where JSON text comes from: a platform reader, a string, a file. */
interface CharSource {
    /** Reads up to [length] characters into [buffer] and returns how many, or -1 at the end. */
    fun read(buffer: CharArray, offset: Int, length: Int): Int

    /** Lets go of what the source holds (a file, a stream). */
    fun close() {}
}

/** A [CharSource] over text already in memory. */
class StringCharSource(private val text: String) : CharSource {
    private var index = 0
    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        if (index >= text.length) return -1
        val count = minOf(length, text.length - index)
        text.toCharArray(buffer, offset, index, index + count)
        index += count
        return count
    }
}

/**
 * Passes [source] on, failing through [onExceeded] when more than [remaining] characters are read, so hostile data
 * can't grow without bound. Skips a byte order mark. [remaining] may be changed between reads.
 */
class BudgetedSource(private val source: CharSource, var remaining: Long, private val onExceeded: () -> Unit) : CharSource {
    private var start = true

    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        var count = source.read(buffer, offset, length)
        if (start && count > 0) {
            start = false
            if (buffer[offset] == '\uFEFF') {
                buffer.copyInto(buffer, offset, offset + 1, offset + count)
                count--
                if (count == 0) return read(buffer, offset, length)
            }
        }
        if (count > 0) {
            if (remaining != Long.MAX_VALUE) remaining -= count
            if (remaining < 0) onExceeded()
        }
        return count
    }

    override fun close() = source.close()

    /** Reads what is left, so a cut or oversized stream is noticed. */
    fun drain() {
        val buffer = CharArray(8192)
        while (read(buffer, 0, buffer.size) >= 0) Unit
    }
}

/** Text that is not valid JSON, or JSON that does not hold what it must. */
class JsonFormatException(message: String) : IllegalArgumentException(message)

enum class JsonToken { BEGIN_OBJECT, END_OBJECT, BEGIN_ARRAY, END_ARRAY, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }

/**
 * A pull parser for JSON text of any size: it reads one token at a time and keeps only the current one, so a notebook
 * page of tens of millions of characters never exists as a tree. Strict JSON; anything after the first value is left unread.
 */
class JsonPull(private val source: CharSource) {
    private val buffer = CharArray(8192)
    private var position = 0
    private var limit = 0
    private var ended = false

    private enum class Where { DOCUMENT, ARRAY_FIRST, ARRAY_NEXT, OBJECT_FIRST, OBJECT_NEXT, OBJECT_VALUE }
    private val stack = ArrayList<Where>().apply { add(Where.DOCUMENT) }
    private var peeked: JsonToken? = null
    private var text = ""

    private fun fill(): Boolean {
        if (ended) return false
        val count = source.read(buffer, 0, buffer.size)
        if (count <= 0) { ended = true; return false }
        position = 0; limit = count
        return true
    }

    private fun next(): Int {
        if (position >= limit && !fill()) return -1
        return buffer[position++].code
    }

    private fun nextNonSpace(): Int {
        while (true) {
            val c = next()
            if (c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code) return c
        }
    }

    private fun fail(what: String): Nothing = throw JsonFormatException("Malformed JSON: $what")

    fun peek(): JsonToken {
        peeked?.let { return it }
        var c = nextNonSpace()
        val token = when (stack.last()) {
            Where.DOCUMENT -> if (c == -1) JsonToken.END_DOCUMENT else value(c)
            Where.ARRAY_FIRST -> if (c == ']'.code) JsonToken.END_ARRAY else if (c == -1) fail("unterminated array") else value(c)
            Where.ARRAY_NEXT -> when (c) {
                ']'.code -> JsonToken.END_ARRAY
                ','.code -> { c = nextNonSpace(); if (c == -1) fail("unterminated array"); value(c) }
                else -> fail("expected , or ] in an array")
            }
            Where.OBJECT_FIRST -> if (c == '}'.code) JsonToken.END_OBJECT else name(c)
            Where.OBJECT_NEXT -> when (c) {
                '}'.code -> JsonToken.END_OBJECT
                ','.code -> name(nextNonSpace())
                else -> fail("expected , or } in an object")
            }
            Where.OBJECT_VALUE -> {
                if (c != ':'.code) fail("expected : after a name")
                c = nextNonSpace(); if (c == -1) fail("unterminated object"); value(c)
            }
        }
        peeked = token
        return token
    }

    private fun name(c: Int): JsonToken {
        if (c != '"'.code) fail("expected a name")
        text = string()
        return JsonToken.NAME
    }

    private fun value(c: Int): JsonToken = when (c) {
        '{'.code -> JsonToken.BEGIN_OBJECT
        '['.code -> JsonToken.BEGIN_ARRAY
        '"'.code -> { text = string(); JsonToken.STRING }
        't'.code -> { literal("rue"); JsonToken.BOOLEAN.also { text = "true" } }
        'f'.code -> { literal("alse"); JsonToken.BOOLEAN.also { text = "false" } }
        'n'.code -> { literal("ull"); JsonToken.NULL }
        '-'.code, in '0'.code..'9'.code -> { text = number(c); JsonToken.NUMBER }
        -1 -> fail("unexpected end")
        else -> fail("unexpected character")
    }

    private fun literal(rest: String) {
        for (expected in rest) if (next() != expected.code) fail("bad literal")
        if (position < limit || fill()) {
            val after = buffer[position]
            if (after.isLetterOrDigit()) fail("bad literal")
        }
    }

    private fun number(first: Int): String {
        val out = StringBuilder().append(first.toChar())
        while (position < limit || fill()) {
            val c = buffer[position]
            if (c in '0'..'9' || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') { out.append(c); position++ } else break
        }
        val s = out.toString()
        if (s.last() in ".eE+-") fail("bad number")
        return s
    }

    private fun string(): String {
        var out: StringBuilder? = null
        while (true) {
            if (position >= limit && !fill()) fail("unterminated string")
            val start = position
            while (position < limit) {
                val c = buffer[position]
                if (c == '"' || c == '\\') break
                position++
            }
            if (position >= limit) {
                (out ?: StringBuilder().also { out = it }).appendRange(buffer, start, position)
                continue
            }
            val c = buffer[position++]
            if (c == '"') {
                val tail = out
                return if (tail == null) buffer.concatToString(start, position - 1) else tail.appendRange(buffer, start, position - 1).toString()
            }
            val builder = out ?: StringBuilder().also { out = it }
            builder.appendRange(buffer, start, position - 1)
            when (val escaped = next()) {
                '"'.code, '\\'.code, '/'.code -> builder.append(escaped.toChar())
                'b'.code -> builder.append('\b')
                'f'.code -> builder.append('\u000c')
                'n'.code -> builder.append('\n')
                'r'.code -> builder.append('\r')
                't'.code -> builder.append('\t')
                'u'.code -> {
                    var code = 0
                    repeat(4) {
                        val digit = next().let { if (it == -1) fail("unterminated string") else it.toChar().digitToIntOrNull(16) ?: fail("bad escape") }
                        code = code * 16 + digit
                    }
                    builder.append(code.toChar())
                }
                else -> fail("bad escape")
            }
        }
    }

    private fun expect(token: JsonToken) {
        if (peek() != token) fail("expected $token but was ${peek()}")
    }

    /** What has been read is a value: the container around it moves on. */
    private fun valueDone() {
        val last = stack.size - 1
        when (stack[last]) {
            Where.ARRAY_FIRST, Where.ARRAY_NEXT -> stack[last] = Where.ARRAY_NEXT
            Where.OBJECT_VALUE -> stack[last] = Where.OBJECT_NEXT
            else -> Unit
        }
    }

    fun hasNext(): Boolean = peek().let { it != JsonToken.END_OBJECT && it != JsonToken.END_ARRAY && it != JsonToken.END_DOCUMENT }

    /** Whoever reads a tree calls itself for each level, so hostile nesting would end the stack. Folio's own data has a handful. */
    private fun open(where: Where) { if (stack.size > MAX_DEPTH) fail("too deep"); peeked = null; stack.add(where) }

    fun beginObject() { expect(JsonToken.BEGIN_OBJECT); open(Where.OBJECT_FIRST) }
    fun endObject() { expect(JsonToken.END_OBJECT); peeked = null; stack.removeAt(stack.size - 1); valueDone() }
    fun beginArray() { expect(JsonToken.BEGIN_ARRAY); open(Where.ARRAY_FIRST) }
    fun endArray() { expect(JsonToken.END_ARRAY); peeked = null; stack.removeAt(stack.size - 1); valueDone() }

    fun nextName(): String { expect(JsonToken.NAME); peeked = null; stack[stack.size - 1] = Where.OBJECT_VALUE; return text }

    fun nextString(): String {
        if (peek() != JsonToken.STRING && peek() != JsonToken.NUMBER) fail("expected a string but was ${peek()}")
        peeked = null; valueDone(); return text
    }

    /** The text of a number as written. */
    fun nextNumberText(): String { expect(JsonToken.NUMBER); peeked = null; valueDone(); return text }

    fun nextDouble(): Double = nextNumberText().toDoubleOrNull() ?: fail("bad number")
    fun nextBoolean(): Boolean { expect(JsonToken.BOOLEAN); peeked = null; valueDone(); return text == "true" }
    fun nextNull() { expect(JsonToken.NULL); peeked = null; valueDone() }

    /** Reads past the next value, whatever it is. */
    fun skipValue() {
        var depth = 0
        do {
            when (peek()) {
                JsonToken.BEGIN_ARRAY -> { beginArray(); depth++ }
                JsonToken.BEGIN_OBJECT -> { beginObject(); depth++ }
                JsonToken.END_ARRAY -> { endArray(); depth-- }
                JsonToken.END_OBJECT -> { endObject(); depth-- }
                JsonToken.NAME -> nextName()
                JsonToken.STRING, JsonToken.NUMBER -> nextString()
                JsonToken.BOOLEAN -> nextBoolean()
                JsonToken.NULL -> nextNull()
                JsonToken.END_DOCUMENT -> fail("unexpected end")
            }
        } while (depth > 0)
    }

    private companion object { const val MAX_DEPTH = 512 }
}
