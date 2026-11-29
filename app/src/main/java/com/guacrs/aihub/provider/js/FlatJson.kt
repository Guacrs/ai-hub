package com.guacrs.aihub.provider.js

/**
 * Parses one flat JSON object (string, boolean, null). Enough for the connector scripts,
 * which return a single object and never nest.
 */
object FlatJson {
    fun parse(raw: String?): Map<String, Any?>? {
        if (raw.isNullOrBlank() || raw == "null") return null
        val text = raw.trim()
        if (text.length < 2 || text.first() != '{' || text.last() != '}') return null
        val values = linkedMapOf<String, Any?>()
        var index = 1
        while (index < text.lastIndex) {
            skipWs(text, index).also { index = it }
            if (index >= text.lastIndex) break
            if (text[index] == ',') {
                index += 1
                continue
            }
            if (text[index] != '"') return null
            val key = readString(text, index) ?: return null
            index = key.second
            index = skipWs(text, index)
            if (index >= text.length || text[index] != ':') return null
            index = skipWs(text, index + 1)
            val value = readValue(text, index) ?: return null
            values[key.first] = value.first
            index = value.second
        }
        return values
    }

    fun string(map: Map<String, Any?>, key: String): String? = map[key] as? String

    fun boolean(map: Map<String, Any?>, key: String): Boolean? = map[key] as? Boolean

    private fun skipWs(text: String, start: Int): Int {
        var index = start
        while (index < text.length && text[index].isWhitespace()) index += 1
        return index
    }

    private fun readValue(text: String, start: Int): Pair<Any?, Int>? {
        if (start >= text.length) return null
        return when {
            text.startsWith("true", start) -> true to start + 4
            text.startsWith("false", start) -> false to start + 5
            text.startsWith("null", start) -> null to start + 4
            text[start] == '"' -> {
                val parsed = readString(text, start) ?: return null
                parsed.first to parsed.second
            }
            else -> null
        }
    }

    private fun readString(text: String, start: Int): Pair<String, Int>? {
        if (text.getOrNull(start) != '"') return null
        val out = StringBuilder()
        var index = start + 1
        while (index < text.length) {
            val char = text[index]
            if (char == '"') return out.toString() to index + 1
            if (char != '\\') {
                out.append(char)
                index += 1
                continue
            }
            if (index + 1 >= text.length) return null
            when (val escaped = text[index + 1]) {
                '"', '\\', '/' -> {
                    out.append(escaped)
                    index += 2
                }
                'n' -> {
                    out.append('\n')
                    index += 2
                }
                'r' -> {
                    out.append('\r')
                    index += 2
                }
                't' -> {
                    out.append('\t')
                    index += 2
                }
                'u' -> {
                    if (index + 5 >= text.length) return null
                    val hex = text.substring(index + 2, index + 6)
                    val code = hex.toIntOrNull(16) ?: return null
                    out.append(code.toChar())
                    index += 6
                }
                else -> return null
            }
        }
        return null
    }
}
