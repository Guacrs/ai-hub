package com.guacrs.aihub.provider.js

/** JSON string literal safe to drop into an injected script. */
fun jsString(value: String): String = buildString {
    append('"')
    value.forEach { char ->
        when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '<' -> append("\\u003c")
            else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
        }
    }
    append('"')
}

fun jsStringArray(values: List<String>): String =
    values.joinToString(prefix = "[", postfix = "]") { jsString(it) }

/**
 * A mobile Chrome user agent. Google blocks sign-in when the string contains the
 * WebView "wv" marker, so that marker (and the WebView "Version/4.0" token) is removed.
 */
fun stripWebViewMarker(userAgent: String): String =
    userAgent.replace("; wv", "").replace("Version/4.0 ", "")
