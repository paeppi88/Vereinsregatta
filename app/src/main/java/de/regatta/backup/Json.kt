package de.regatta.backup

/**
 * Kleiner JSON-Leser/-Schreiber ohne Zusatzbibliothek (reicht für die Sicherungsdatei).
 * Werte: Map<String, Any?>, List<Any?>, String, Long, Double, Boolean, null.
 */
object Json {

    fun write(value: Any?): String = StringBuilder().also { write(value, it, 0) }.toString()

    /** Ohne Leerzeichen und Zeilenumbrüche (für QR-Codes). */
    fun writeCompact(value: Any?): String = StringBuilder().also { compact(value, it) }.toString()

    private fun compact(v: Any?, sb: StringBuilder) {
        when (v) {
            is Map<*, *> -> {
                sb.append('{')
                v.entries.forEachIndexed { i, (k, x) ->
                    if (i > 0) sb.append(',')
                    str(k.toString(), sb); sb.append(':'); compact(x, sb)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                v.forEachIndexed { i, x -> if (i > 0) sb.append(','); compact(x, sb) }
                sb.append(']')
            }
            else -> write(v, sb, 0)
        }
    }

    private fun write(v: Any?, sb: StringBuilder, indent: Int) {
        when (v) {
            null -> sb.append("null")
            is String -> str(v, sb)
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v)
            is Double -> {
                require(!v.isNaN() && !v.isInfinite()) { "Zahl nicht darstellbar: $v" }
                sb.append(v)
            }
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append("{\n")
                v.entries.forEachIndexed { i, (k, x) ->
                    pad(sb, indent + 1); str(k.toString(), sb); sb.append(": "); write(x, sb, indent + 1)
                    if (i < v.size - 1) sb.append(',')
                    sb.append('\n')
                }
                pad(sb, indent); sb.append('}')
            }
            is List<*> -> {
                if (v.isEmpty()) { sb.append("[]"); return }
                // Zeilen (Objekte) untereinander, einfache Werte in einer Zeile
                val objects = v.any { it is Map<*, *> || it is List<*> }
                sb.append('[')
                if (objects) sb.append('\n')
                v.forEachIndexed { i, x ->
                    if (objects) pad(sb, indent + 1)
                    write(x, sb, indent + 1)
                    if (i < v.size - 1) sb.append(if (objects) ",\n" else ", ")
                }
                if (objects) { sb.append('\n'); pad(sb, indent) }
                sb.append(']')
            }
            else -> throw IllegalArgumentException("Typ nicht unterstützt: ${v::class}")
        }
    }

    private fun pad(sb: StringBuilder, n: Int) { repeat(n) { sb.append("  ") } }

    private fun str(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append(String.format("\\u%04x", c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    class ParseException(msg: String) : Exception(msg)

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        if (!p.end()) p.fail("Unerwartete Zeichen am Ende")
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        fun end() = i >= s.length
        fun fail(msg: String): Nothing = throw ParseException("$msg (Zeichen ${i + 1})")
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            if (end()) fail("Unerwartetes Ende")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) number() else fail("Unerwartetes Zeichen '$c'")
            }
        }

        fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) fail("Ungültiger Wert")
            i += w.length
            return v
        }

        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; ws()
            if (!end() && s[i] == '}') { i++; return m }
            while (true) {
                ws()
                if (end() || s[i] != '"') fail("Name erwartet")
                val k = string()
                ws()
                if (end() || s[i] != ':') fail("':' erwartet")
                i++; ws()
                m[k] = value()
                ws()
                if (end()) fail("Unerwartetes Ende")
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return m }
                    else -> fail("',' oder '}' erwartet")
                }
            }
        }

        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++; ws()
            if (!end() && s[i] == ']') { i++; return l }
            while (true) {
                ws()
                l += value()
                ws()
                if (end()) fail("Unerwartetes Ende")
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return l }
                    else -> fail("',' oder ']' erwartet")
                }
            }
        }

        fun string(): String {
            val sb = StringBuilder()
            i++
            while (true) {
                if (end()) fail("Text nicht abgeschlossen")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (end()) fail("Text nicht abgeschlossen")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("Ungültiges \\u")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail("Ungültiges \\u"))
                                i += 4
                            }
                            else -> fail("Ungültiges Escape '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun number(): Any {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(start, i)
            return if (t.any { it in ".eE" }) t.toDoubleOrNull() ?: fail("Ungültige Zahl '$t'")
            else t.toLongOrNull() ?: fail("Ungültige Zahl '$t'")
        }
    }
}
