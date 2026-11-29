package com.guacrs.aihub.provider.js

/** Turns a provider message's HTML into readable text with light markdown. */
object HtmlToMarkdown {
    fun convert(html: String): String {
        if (html.isBlank()) return ""
        var text = html
        text = text.replace(Regex("(?is)<script[\\s\\S]*?</script>"), "")
        text = text.replace(Regex("(?is)<style[\\s\\S]*?</style>"), "")
        text = Regex("(?is)<pre[^>]*>\\s*<code[^>]*>([\\s\\S]*?)</code>\\s*</pre>").replace(text) { match ->
            "\n```\n${decode(match.groupValues[1]).trim()}\n```\n"
        }
        text = Regex("(?is)<pre[^>]*>([\\s\\S]*?)</pre>").replace(text) { match ->
            "\n```\n${decode(match.groupValues[1]).trim()}\n```\n"
        }
        text = Regex("(?is)<code[^>]*>([\\s\\S]*?)</code>").replace(text) { match ->
            "`${decode(match.groupValues[1]).trim()}`"
        }
        text = Regex("(?is)<a[^>]*href\\s*=\\s*['\"]([^'\"]+)['\"][^>]*>([\\s\\S]*?)</a>").replace(text) { match ->
            val href = decode(match.groupValues[1]).trim()
            val label = decode(stripTags(match.groupValues[2])).trim()
            if (label.isEmpty()) href else "[$label]($href)"
        }
        text = Regex("(?is)<h([1-6])[^>]*>([\\s\\S]*?)</h\\1>").replace(text) { match ->
            val level = match.groupValues[1].toInt()
            "\n${"#".repeat(level)} ${decode(stripTags(match.groupValues[2])).trim()}\n"
        }
        text = text.replace(Regex("(?is)<(strong|b)[^>]*>([\\s\\S]*?)</\\1>")) { match ->
            "**${decode(stripTags(match.groupValues[2])).trim()}**"
        }
        text = text.replace(Regex("(?is)<(em|i)[^>]*>([\\s\\S]*?)</\\1>")) { match ->
            "*${decode(stripTags(match.groupValues[2])).trim()}*"
        }
        text = text.replace(Regex("(?is)<li[^>]*>"), "\n- ")
        text = text.replace(Regex("(?is)<br\\s*/?>"), "\n")
        text = text.replace(Regex("(?is)</p>"), "\n\n")
        text = text.replace(Regex("(?is)<p[^>]*>"), "")
        text = stripTags(text)
        text = decode(text)
        return text
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun stripTags(value: String): String = value.replace(Regex("(?is)<[^>]+>"), "")

    private fun decode(value: String): String = value
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}
