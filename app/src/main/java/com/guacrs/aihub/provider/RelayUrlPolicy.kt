package com.guacrs.aihub.provider

import java.net.URI

/**
 * Cleartext HTTP is only for Tailscale's CGNAT range (100.64.0.0/10), whose packets are
 * already encrypted by Tailscale, or for a hostname that resolves into that range.
 * https is allowed for any host. Android's network security XML cannot express a CIDR,
 * so the WebView config allows cleartext only for the known relay IP and this check
 * guards the relay client.
 */
object RelayUrlPolicy {
    fun isTailscaleCgnat(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val numbers = parts.map { it.toIntOrNull() ?: return false }
        if (numbers.any { it !in 0..255 }) return false
        return numbers[0] == 100 && numbers[1] in 64..127
    }

    fun isIpLiteral(host: String): Boolean {
        val parts = host.split('.')
        return parts.size == 4 && parts.all { part ->
            val number = part.toIntOrNull() ?: return false
            number in 0..255 && part == number.toString()
        }
    }

    fun decide(raw: String): Decision {
        val uri = try {
            URI(raw.trim())
        } catch (_: Exception) {
            return Decision.Reject("That relay URL is not valid.")
        }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.trim().orEmpty()
        if (host.isEmpty()) return Decision.Reject("The relay URL needs a host.")
        return when (scheme) {
            "https" -> Decision.Allow(uri, cleartext = false)
            "http" -> when {
                isTailscaleCgnat(host) -> Decision.Allow(uri, cleartext = true)
                isIpLiteral(host) -> Decision.Reject(
                    "Cleartext HTTP is only allowed for Tailscale addresses (100.64.0.0/10). Use https for any other host.",
                )
                else -> Decision.Resolve(uri, host)
            }
            else -> Decision.Reject("Use http for a Tailscale address, or https.")
        }
    }

    sealed interface Decision {
        data class Allow(val uri: URI, val cleartext: Boolean) : Decision
        data class Resolve(val uri: URI, val host: String) : Decision
        data class Reject(val reason: String) : Decision
    }
}

/** The bytes of one cleartext relay request. The token is a header, never part of the path. */
fun cleartextRequestBytes(
    method: String,
    path: String,
    host: String,
    port: Int,
    token: String,
    body: ByteArray?,
): ByteArray {
    val head = buildString {
        append(method)
        append(' ')
        append(if (path.isBlank()) "/" else path)
        append(" HTTP/1.1\r\n")
        append("Host: ")
        append(host)
        append(':')
        append(port)
        append("\r\n")
        append("Authorization: Bearer ")
        append(token)
        append("\r\n")
        append("Accept: application/json\r\n")
        append("Connection: close\r\n")
        if (body != null) {
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ")
            append(body.size)
            append("\r\n")
        }
        append("\r\n")
    }.toByteArray(Charsets.UTF_8)
    return if (body == null) head else head + body
}
