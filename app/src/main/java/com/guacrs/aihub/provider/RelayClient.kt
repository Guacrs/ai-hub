package com.guacrs.aihub.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.HttpsURLConnection

class RelayClient {
    fun health(baseUrl: String, token: String): RelayHealth {
        val body = exchange("GET", baseUrl, "/health", token, null, timeoutMs = 15_000)
        val providers = JSONObject(body).getJSONObject("providers")
        val parsed = ProviderId.entries.associateWith { id ->
            val item = providers.getJSONObject(id.wire)
            CliStatus(
                installed = item.optBoolean("installed"),
                signedIn = item.optBoolean("signedIn"),
                detail = item.optString("detail"),
            )
        }
        return RelayHealth(parsed)
    }

    fun ask(baseUrl: String, token: String, provider: ProviderId, prompt: String): String {
        val payload = JSONObject()
            .put("provider", provider.wire)
            .put("prompt", prompt)
            .toString()
        val body = exchange("POST", baseUrl, "/ask", token, payload, timeoutMs = 190_000)
        val obj = JSONObject(body)
        val answer = obj.optString("answer")
        if (answer.isBlank()) {
            throw IllegalStateException(obj.optString("error").ifBlank { "The relay returned an empty answer." })
        }
        return answer
    }

    private fun exchange(
        method: String,
        baseUrl: String,
        path: String,
        token: String,
        body: String?,
        timeoutMs: Int,
    ): String {
        val uri = URI(baseUrl.trim().trimEnd('/') + path)
        when (val decision = RelayUrlPolicy.decide(uri.toString())) {
            is RelayUrlPolicy.Decision.Reject -> throw IllegalArgumentException(decision.reason)
            is RelayUrlPolicy.Decision.Resolve -> {
                val addresses = try {
                    InetAddress.getAllByName(decision.host)
                } catch (_: Exception) {
                    throw IllegalArgumentException("Could not look up ${decision.host}.")
                }
                val onTailscale = addresses.any { RelayUrlPolicy.isTailscaleCgnat(it.hostAddress ?: "") }
                if (!onTailscale) {
                    throw IllegalArgumentException(
                        "Cleartext HTTP is only allowed for Tailscale addresses (100.64.0.0/10). Use https for any other host.",
                    )
                }
            }
            is RelayUrlPolicy.Decision.Allow -> Unit
        }
        val raw = if (uri.scheme.equals("https", ignoreCase = true)) {
            https(method, uri, token, body, timeoutMs)
        } else {
            cleartext(method, uri, token, body, timeoutMs)
        }
        return interpret(raw.first, raw.second)
    }

    private fun cleartext(method: String, uri: URI, token: String, body: String?, timeoutMs: Int): Pair<Int, String> {
        val host = uri.host
        val port = if (uri.port == -1) 80 else uri.port
        val path = requestPath(uri)
        val payload = body?.toByteArray(Charsets.UTF_8)
        val request = cleartextRequestBytes(method, path, host, port, token, payload)
        Socket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(java.net.InetSocketAddress(host, port), timeoutMs.coerceAtMost(30_000))
            val output = socket.getOutputStream()
            output.write(request)
            output.flush()
            val buffer = ByteArrayOutputStream()
            socket.getInputStream().copyTo(buffer)
            return splitStatusAndBody(buffer.toByteArray())
        }
    }

    private fun https(method: String, uri: URI, token: String, body: String?, timeoutMs: Int): Pair<Int, String> {
        val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs.coerceAtMost(30_000)
            readTimeout = timeoutMs
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        return try {
            val status = connection.responseCode
            if (status in 300..399) {
                throw IllegalStateException("The relay redirected the request. AI Hub will not follow it.")
            }
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            status to text
        } finally {
            connection.disconnect()
        }
    }

    private fun interpret(status: Int, body: String): String {
        if (status == 401) throw IllegalStateException("The relay refused the token.")
        if (status !in 200..299) {
            val message = runCatching { JSONObject(body).optString("error") }.getOrDefault("")
            throw IllegalStateException(message.ifBlank { "The relay returned status $status." })
        }
        return body
    }

    private fun requestPath(uri: URI): String {
        val path = uri.rawPath?.takeIf { it.isNotBlank() } ?: "/"
        val query = uri.rawQuery
        return if (query.isNullOrBlank()) path else "$path?$query"
    }

    private fun splitStatusAndBody(raw: ByteArray): Pair<Int, String> {
        val marker = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
        val split = indexOf(raw, marker)
        if (split < 0) throw IllegalStateException("The relay sent a response the app could not read.")
        val head = raw.copyOfRange(0, split).toString(Charsets.ISO_8859_1)
        val body = raw.copyOfRange(split + marker.size, raw.size).toString(Charsets.UTF_8)
        val status = head.lineSequence().firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull()
            ?: throw IllegalStateException("The relay sent an unexpected status line.")
        return status to body.trim()
    }

    private fun indexOf(data: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || data.size < needle.size) return -1
        for (start in 0..data.size - needle.size) {
            var matches = true
            for (offset in needle.indices) {
                if (data[start + offset] != needle[offset]) {
                    matches = false
                    break
                }
            }
            if (matches) return start
        }
        return -1
    }
}

class AndroidRelayGateway(
    private val secrets: com.guacrs.aihub.data.RelaySecrets,
    private val client: RelayClient,
) : RelayGateway {
    override suspend fun configured(): Boolean = withContext(Dispatchers.IO) {
        runCatching { secrets.load() != null }.getOrDefault(false)
    }

    override suspend fun health(): Result<RelayHealth> = withContext(Dispatchers.IO) {
        runCatching {
            val saved = secrets.load() ?: error("The relay is not configured.")
            runInterruptible { client.health(saved.url, saved.token) }
        }
    }

    override suspend fun ask(provider: ProviderId, prompt: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val saved = secrets.load() ?: error("The relay is not configured.")
            runInterruptible { client.ask(saved.url, saved.token, provider, prompt) }
        }
    }
}
