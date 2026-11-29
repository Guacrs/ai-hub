package com.guacrs.aihub.provider

import com.guacrs.aihub.provider.js.AnswerSnapshot
import com.guacrs.aihub.provider.js.AnswerStability
import com.guacrs.aihub.provider.js.ConnectorScripts
import com.guacrs.aihub.provider.js.FlatJson
import com.guacrs.aihub.provider.js.HtmlToMarkdown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

data class ConnectorTimings(
    val pollMs: Long = 800,
    val readyTimeoutMs: Long = 25_000,
    val answerTimeoutMs: Long = 150_000,
    val pageTimeoutMs: Long = 30_000,
    val stablePolls: Int = 3,
    val stablePollsWithoutStop: Int = 5,
)

class ScriptedConnector(
    private val spec: SiteSpec,
    private val session: WebSession,
    private val timings: ConnectorTimings = ConnectorTimings(),
) : ProviderConnector {
    override val provider: ProviderId = spec.provider

    override suspend fun isSignedIn(): Boolean = signInDetail().signedIn

    override suspend fun signInDetail(): SignInDetail {
        if (session.currentUrl().isBlank() || session.currentUrl() == "about:blank") {
            runCatching { withTimeout(timings.pageTimeoutMs) { session.load(spec.homeUrl) } }
            pause(timings.pollMs)
        }
        return readProbe().toDetail()
    }

    override suspend fun ask(prompt: String, onPartial: (String) -> Unit): Result<String> {
        return try {
            withTimeout(timings.pageTimeoutMs) { session.load(spec.newChatUrl) }
            session.evaluate(ConnectorScripts.clickNewChat(spec))
            pause(timings.pollMs)
            val ready = waitUntilReady()
            when (ready.state) {
                "blocked" -> return Result.failure(NotSignedInException(spec.provider, blockedByGoogle = true))
                "in" -> Unit
                else -> return Result.failure(NotSignedInException(spec.provider, blockedByGoogle = false))
            }
            if (!ready.hasInput) {
                return Result.failure(Exception(pageChangedMessage(spec.provider, "input box not found")))
            }
            val filled = readMap(session.evaluate(ConnectorScripts.fill(spec, prompt)))
            if (FlatJson.boolean(filled, "ok") != true) {
                return Result.failure(
                    Exception(pageChangedMessage(spec.provider, FlatJson.string(filled, "error") ?: "input box not found")),
                )
            }
            val sent = readMap(session.evaluate(ConnectorScripts.send(spec)))
            if (FlatJson.boolean(sent, "ok") != true) {
                return Result.failure(
                    Exception(pageChangedMessage(spec.provider, FlatJson.string(sent, "error") ?: "send button not found")),
                )
            }
            val stability = AnswerStability(timings.stablePolls, timings.stablePollsWithoutStop)
            val deadline = System.currentTimeMillis() + timings.answerTimeoutMs
            var last = ""
            while (System.currentTimeMillis() < deadline) {
                coroutineContext.ensureActive()
                val snapshot = readSnapshot()
                val text = snapshot.text
                if (text.isNotBlank() && text != last && !text.equals(prompt.trim(), ignoreCase = false)) {
                    last = text
                    onPartial(text)
                }
                val considered = if (text.equals(prompt.trim(), ignoreCase = true)) {
                    AnswerSnapshot("", snapshot.generating)
                } else {
                    snapshot
                }
                if (stability.consider(considered)) return Result.success(considered.text)
                pause(timings.pollMs)
            }
            if (last.isNotBlank()) {
                Result.success("$last\n\n(Timed out before the site finished.)")
            } else {
                Result.failure(Exception(pageChangedMessage(spec.provider, "no answer appeared before the timeout")))
            }
        } catch (cancelled: CancellationException) {
            if (cancelled is TimeoutCancellationException) {
                return Result.failure(
                    Exception("${spec.provider.label} took too long to open. Check the connection, or the page may have changed."),
                )
            }
            throw cancelled
        } catch (failed: Exception) {
            Result.failure(Exception("${spec.provider.label} could not answer. ${failed.message ?: "Something went wrong."}"))
        }
    }

    private suspend fun waitUntilReady(): Probe {
        val deadline = System.currentTimeMillis() + timings.readyTimeoutMs
        var last = Probe("unknown", false, "")
        while (System.currentTimeMillis() < deadline) {
            coroutineContext.ensureActive()
            last = readProbe()
            if (last.state == "blocked" || last.state == "out") return last
            if (last.state == "in" && last.hasInput) return last
            pause(timings.pollMs)
        }
        return last
    }

    private suspend fun readProbe(): Probe {
        val map = readMap(session.evaluate(ConnectorScripts.probe(spec)))
        return Probe(
            state = FlatJson.string(map, "state") ?: "unknown",
            hasInput = FlatJson.boolean(map, "hasInput") == true,
            detail = FlatJson.string(map, "detail").orEmpty(),
        )
    }

    private suspend fun readSnapshot(): AnswerSnapshot {
        val map = readMap(session.evaluate(ConnectorScripts.read(spec)))
        val html = FlatJson.string(map, "html").orEmpty()
        val text = HtmlToMarkdown.convert(html)
        return AnswerSnapshot(text = text, generating = FlatJson.boolean(map, "generating") == true)
    }

    private fun readMap(raw: String?): Map<String, Any?> = FlatJson.parse(raw) ?: emptyMap()

    private suspend fun pause(ms: Long) {
        if (ms > 0) delay(ms)
    }

    private fun Probe.toDetail(): SignInDetail = SignInDetail(
        signedIn = state == "in" && hasInput,
        blockedByGoogle = state == "blocked",
        detail = detail,
    )

    private data class Probe(val state: String, val hasInput: Boolean, val detail: String)
}
