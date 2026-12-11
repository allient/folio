package com.allient.folio

/**
 * Colours for code blocks: splits code into keywords, strings, comments and numbers for the common languages (C-like,
 * Kotlin, Java, JavaScript, Python, Swift, Go, Rust, SQL, shell). It is a light tokenizer, not a parser: good enough to
 * make handwritten code read like code, never used to change the text.
 */
object CodeHighlight {
    enum class Kind { Keyword, Text, Comment, Number }

    /** A coloured run: [start] inclusive, [end] exclusive, in the code's characters. Plain text has no span. */
    data class Span(val start: Int, val end: Int, val kind: Kind)

    private val keywords = setOf(
        "if", "else", "elif", "for", "while", "do", "return", "break", "continue", "switch", "case", "default", "when", "match",
        "try", "catch", "except", "finally", "throw", "throws", "raise", "new", "delete", "class", "struct", "interface", "enum",
        "object", "trait", "impl", "fun", "fn", "func", "function", "def", "lambda", "val", "var", "let", "const", "static", "final",
        "public", "private", "protected", "internal", "import", "from", "package", "module", "export", "use", "as", "in", "is",
        "not", "and", "or", "true", "false", "null", "nil", "None", "True", "False", "this", "self", "super", "void", "int",
        "long", "float", "double", "char", "bool", "boolean", "string", "String", "async", "await", "yield", "with", "pass",
        "typeof", "instanceof", "extends", "implements", "override", "abstract", "data", "sealed", "go", "defer", "chan", "type",
        "select", "where", "insert", "update", "into", "values", "join", "on", "group", "by", "order", "having", "limit",
        "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "INTO", "VALUES", "JOIN", "ON", "GROUP", "BY", "ORDER", "HAVING", "LIMIT",
        "echo", "then", "fi", "done", "esac",
    )

    fun spans(code: String): List<Span> {
        val out = mutableListOf<Span>()
        var i = 0
        val n = code.length
        while (i < n) {
            val c = code[i]
            when {
                c == '/' && i + 1 < n && code[i + 1] == '/' || c == '#' || c == '-' && i + 1 < n && code[i + 1] == '-' && lineStart(code, i) -> {
                    val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                    out += Span(i, end, Kind.Comment); i = end
                }
                c == '/' && i + 1 < n && code[i + 1] == '*' -> {
                    val end = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    out += Span(i, end, Kind.Comment); i = end
                }
                c == '"' || c == '\'' || c == '`' -> {
                    var j = i + 1
                    while (j < n && code[j] != c && code[j] != '\n') { if (code[j] == '\\') j++; j++ }
                    val end = if (j < n && code[j] == c) j + 1 else j.coerceAtMost(n)
                    out += Span(i, end, Kind.Text); i = end
                }
                c.isDigit() && (i == 0 || !code[i - 1].isLetterOrDigit() && code[i - 1] != '_') -> {
                    var j = i
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_')) j++
                    out += Span(i, j, Kind.Number); i = j
                }
                c.isLetter() || c == '_' -> {
                    var j = i
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    if (code.substring(i, j) in keywords) out += Span(i, j, Kind.Keyword)
                    i = j
                }
                else -> i++
            }
        }
        return out
    }

    /** "--" starts a comment (SQL, Lua) only as the first thing on its line, so `i--` stays code. */
    private fun lineStart(code: String, at: Int): Boolean {
        var k = at - 1
        while (k >= 0 && code[k] != '\n') { if (!code[k].isWhitespace()) return false; k-- }
        return true
    }

    /** [code] with tabs as four spaces, so a monospace layout keeps columns. */
    fun expandTabs(code: String): String = code.replace("\t", "    ")
}
