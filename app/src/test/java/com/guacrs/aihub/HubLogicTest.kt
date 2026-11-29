package com.guacrs.aihub

import com.guacrs.aihub.provider.AnswerPath
import com.guacrs.aihub.provider.ClaudeConnector
import com.guacrs.aihub.provider.ClaudeSite
import com.guacrs.aihub.provider.ConnectorTimings
import com.guacrs.aihub.provider.GeminiSite
import com.guacrs.aihub.provider.GrokSite
import com.guacrs.aihub.provider.NotSignedInException
import com.guacrs.aihub.provider.ProviderAsker
import com.guacrs.aihub.provider.ProviderConnector
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.provider.RelayGateway
import com.guacrs.aihub.provider.RelayHealth
import com.guacrs.aihub.provider.CliStatus
import com.guacrs.aihub.provider.RelayUrlPolicy
import com.guacrs.aihub.provider.ScriptedConnector
import com.guacrs.aihub.provider.WebSession
import com.guacrs.aihub.provider.cleartextRequestBytes
import com.guacrs.aihub.provider.js.AnswerSnapshot
import com.guacrs.aihub.provider.js.AnswerStability
import com.guacrs.aihub.provider.js.ConnectorScripts
import com.guacrs.aihub.provider.js.FlatJson
import com.guacrs.aihub.provider.js.HtmlToMarkdown
import com.guacrs.aihub.provider.js.jsString
import com.guacrs.aihub.provider.js.stripWebViewMarker
import com.guacrs.aihub.provider.pageChangedMessage
import com.guacrs.aihub.router.QuestionRouter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionRouterTest {
    @Test
    fun codingDebugAndMathGoToClaude() {
        assertEquals(ProviderId.CLAUDE, QuestionRouter.route("Fix this Python bug").provider)
        assertEquals(ProviderId.CLAUDE, QuestionRouter.route("debug the null pointer").provider)
        assertEquals(ProviderId.CLAUDE, QuestionRouter.route("calculate the integral of x").provider)
        assertEquals(ProviderId.CLAUDE, QuestionRouter.route("what is 12 + 7").provider)
        assertTrue(QuestionRouter.route("refactor this kotlin function").reason.contains("Coding"))
    }

    @Test
    fun researchWritingAndExplainGoToGemini() {
        assertEquals(ProviderId.GEMINI, QuestionRouter.route("Summarize this article").provider)
        assertEquals(ProviderId.GEMINI, QuestionRouter.route("Research the history of vaccines").provider)
        assertEquals(ProviderId.GEMINI, QuestionRouter.route("Explain how photosynthesis works").provider)
        assertEquals(ProviderId.GEMINI, QuestionRouter.route("Write a poem about the sea").provider)
    }

    @Test
    fun newsAndSocialGoToGrok() {
        assertEquals(ProviderId.GROK, QuestionRouter.route("What's in the news today?").provider)
        assertEquals(ProviderId.GROK, QuestionRouter.route("What is trending on Twitter?").provider)
        assertEquals(ProviderId.GROK, QuestionRouter.route("Any viral posts on x.com?").provider)
        assertTrue(QuestionRouter.route("current events this week").reason.contains("Current"))
    }

    @Test
    fun tiesAndUnknownUseTheDefault() {
        val tie = QuestionRouter.route("explain the news")
        assertEquals(ProviderId.CLAUDE, tie.provider)
        assertTrue(tie.reason.contains("default"))
        val unknown = QuestionRouter.route("hello there")
        assertEquals(ProviderId.CLAUDE, unknown.provider)
        assertEquals(ProviderId.GEMINI, QuestionRouter.route("hello there", ProviderId.GEMINI).provider)
        assertEquals(ProviderId.GROK, QuestionRouter.route("", ProviderId.GROK).provider)
    }

    @Test
    fun matchingIsCaseInsensitive() {
        assertEquals(ProviderId.CLAUDE, QuestionRouter.route("DEBUG this stack trace").provider)
    }
}

class ConnectorHelperTest {
    @Test
    fun jsStringEscapesQuotesNewlinesAndScript() {
        val encoded = jsString("he said \"hi\"\n</script>")
        assertFalse(encoded.contains("</script>"))
        assertTrue(encoded.contains("\\u003c"))
        assertTrue(encoded.contains("\\\""))
        assertTrue(encoded.contains("\\n"))
    }

    @Test
    fun userAgentDropsWebViewMarker() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"
        val stripped = stripWebViewMarker(raw)
        assertFalse(stripped.contains("wv"))
        assertFalse(stripped.contains("Version/4.0"))
        assertTrue(stripped.contains("Chrome/131"))
    }

    @Test
    fun eachProviderHasFallbackSelectors() {
        listOf(ClaudeSite.spec, GeminiSite.spec, GrokSite.spec).forEach { spec ->
            assertTrue(spec.inputSelectors.size >= 3)
            assertTrue(spec.sendSelectors.size >= 2)
            assertTrue(spec.stopSelectors.size >= 2)
            assertTrue(spec.answerSelectors.size >= 2)
            assertTrue(spec.homeUrl.startsWith("https://"))
            val probe = ConnectorScripts.probe(spec)
            spec.inputSelectors.forEach { assertTrue(probe.contains(it)) }
            assertTrue(probe.contains("aihub:probe"))
        }
    }

    @Test
    fun fillScriptCarriesSelectorsAndEscapedPrompt() {
        val prompt = "line\n\"quoted\" </script>"
        val script = ConnectorScripts.fill(ClaudeSite.spec, prompt)
        assertTrue(script.contains("aihub:fill"))
        assertFalse(script.contains("</script>"))
        assertTrue(script.contains("\\u003c"))
        ClaudeSite.spec.inputSelectors.forEach { selector ->
            assertTrue(script.contains(selector))
        }
    }

    @Test
    fun pageChangedMessageNamesTheProvider() {
        assertEquals(
            "Claude's page changed, connector needs a fix (input box not found).",
            pageChangedMessage(ProviderId.CLAUDE, "input box not found"),
        )
    }

    @Test
    fun flatJsonReadsStringsAndBools() {
        val parsed = FlatJson.parse("""{"ok":true,"html":"a \"b\"\n<c>","generating":false,"state":"in"}""")
        assertNotNull(parsed)
        assertEquals(true, FlatJson.boolean(parsed!!, "ok"))
        assertEquals(false, FlatJson.boolean(parsed, "generating"))
        assertEquals("a \"b\"\n<c>", FlatJson.string(parsed, "html"))
        assertNull(FlatJson.parse("null"))
    }

    @Test
    fun htmlBecomesReadableMarkdown() {
        val text = HtmlToMarkdown.convert(
            "<p>Hello <strong>there</strong></p><pre><code>print(1)</code></pre><ul><li>one</li></ul><a href=\"https://example.com\">Docs</a>",
        )
        assertTrue(text.contains("**there**"))
        assertTrue(text.contains("```"))
        assertTrue(text.contains("print(1)"))
        assertTrue(text.contains("- one"))
        assertTrue(text.contains("[Docs](https://example.com)"))
    }

    @Test
    fun answerWaitsUntilTextStopsAndGenerationEnds() {
        val stability = AnswerStability(stablePolls = 3, stablePollsWithoutStop = 5)
        assertFalse(stability.consider(AnswerSnapshot("", false)))
        assertFalse(stability.consider(AnswerSnapshot("Hi", true)))
        assertFalse(stability.consider(AnswerSnapshot("Hi there", true)))
        assertFalse(stability.consider(AnswerSnapshot("Hi there", false)))
        assertFalse(stability.consider(AnswerSnapshot("Hi there", false)))
        assertTrue(stability.consider(AnswerSnapshot("Hi there", false)))
    }
}

class RelayPolicyTest {
    @Test
    fun tailscaleRangeAndRejectsPublicCleartext() {
        assertTrue(RelayUrlPolicy.isTailscaleCgnat("100.80.50.31"))
        assertTrue(RelayUrlPolicy.isTailscaleCgnat("100.64.0.0"))
        assertTrue(RelayUrlPolicy.isTailscaleCgnat("100.127.255.255"))
        assertFalse(RelayUrlPolicy.isTailscaleCgnat("100.63.255.255"))
        assertFalse(RelayUrlPolicy.isTailscaleCgnat("100.128.0.0"))
        assertFalse(RelayUrlPolicy.isTailscaleCgnat("8.8.8.8"))
        val allowed = RelayUrlPolicy.decide("http://100.80.50.31:8787")
        assertTrue(allowed is RelayUrlPolicy.Decision.Allow)
        val rejected = RelayUrlPolicy.decide("http://1.2.3.4:8787")
        assertTrue(rejected is RelayUrlPolicy.Decision.Reject)
        val https = RelayUrlPolicy.decide("https://relay.example.com")
        assertTrue(https is RelayUrlPolicy.Decision.Allow)
        val named = RelayUrlPolicy.decide("http://my-box.tailnet.ts.net:8787")
        assertTrue(named is RelayUrlPolicy.Decision.Resolve)
    }

    @Test
    fun cleartextRequestKeepsTheTokenOutOfThePath() {
        val body = """{"provider":"claude","prompt":"secret question"}""".toByteArray()
        val bytes = cleartextRequestBytes("POST", "/ask", "100.80.50.31", 8787, "relay-token", body)
        val text = bytes.toString(Charsets.UTF_8)
        assertTrue(text.startsWith("POST /ask HTTP/1.1"))
        assertFalse(text.lineSequence().first().contains("relay-token"))
        assertTrue(text.contains("Authorization: Bearer relay-token"))
        assertTrue(text.contains("secret question"))
        assertTrue(text.contains("Content-Length: ${body.size}"))
    }
}

class ProviderAskerTest {
    @Test
    fun relaySuccessSkipsTheWebsite() = runBlocking {
        val website = FakeConnector()
        val asker = ProviderAsker(ProviderId.CLAUDE, website, FakeRelay(configured = true, signedIn = true, answer = "from cli"))
        val result = asker.ask("hello", {}, {})
        assertTrue(result.isSuccess)
        assertEquals(AnswerPath.CLI_RELAY, result.getOrThrow().path)
        assertEquals("from cli", result.getOrThrow().text)
        assertEquals(0, website.asks)
    }

    @Test
    fun unreachableRelayUsesTheWebsite() = runBlocking {
        val website = FakeConnector(answer = "from site")
        val asker = ProviderAsker(
            ProviderId.GEMINI,
            website,
            FakeRelay(configured = true, healthError = "connection refused"),
        )
        val result = asker.ask("explain", {}, {})
        assertEquals(AnswerPath.WEBSITE, result.getOrThrow().path)
        assertTrue(result.getOrThrow().note.contains("could not be reached"))
        assertEquals(1, website.asks)
    }

    @Test
    fun bothFailuresStayOnTheSameProvider() = runBlocking {
        val website = FakeConnector(failure = NotSignedInException(ProviderId.GROK, blockedByGoogle = false))
        val asker = ProviderAsker(
            ProviderId.GROK,
            website,
            FakeRelay(configured = true, signedIn = true, askError = "grok CLI failed"),
        )
        val error = asker.ask("news", {}, {}).exceptionOrNull()
        assertTrue(error is com.guacrs.aihub.provider.AnswerFailure)
        val failure = error as com.guacrs.aihub.provider.AnswerFailure
        assertEquals(ProviderId.GROK, failure.provider)
        assertTrue(failure.needsSignIn)
        assertTrue(failure.message!!.contains("CLI relay"))
        assertTrue(failure.message!!.contains("Website"))
        assertEquals(1, website.asks)
    }

    @Test
    fun unconfiguredRelayUsesOnlyTheWebsite() = runBlocking {
        val website = FakeConnector(answer = "site only")
        val asker = ProviderAsker(ProviderId.CLAUDE, website, FakeRelay(configured = false))
        val result = asker.ask("hi", {}, {}).getOrThrow()
        assertEquals(AnswerPath.WEBSITE, result.path)
        assertEquals("", result.note)
    }
}

class ScriptedConnectorTest {
    private val timings = ConnectorTimings(
        pollMs = 0,
        readyTimeoutMs = 200,
        answerTimeoutMs = 1_000,
        pageTimeoutMs = 200,
        stablePolls = 2,
        stablePollsWithoutStop = 2,
    )

    @Test
    fun newChatIsLoadedAndTheAnswerIsRead() = runBlocking {
        val session = FakeSession(ProviderId.CLAUDE)
        session.handler = { readyJson("<p>Hello <b>there</b></p>") }
        val connector = ScriptedConnector(ClaudeSite.spec, session, timings)
        val result = connector.ask("What is up?", {})
        assertEquals("Hello **there**", result.getOrThrow())
        assertTrue(session.urls.contains(ClaudeSite.spec.newChatUrl))
        assertTrue(session.scripts.any { it.contains("aihub:fill") && it.contains("What is up?") })
    }

    @Test
    fun missingInputFailsWithAPageChangedMessage() = runBlocking {
        val session = FakeSession(ProviderId.CLAUDE)
        session.handler = { script ->
            if (script.contains("aihub:fill")) """{"ok":false,"error":"input_not_found"}""" else readyJson("<p>x</p>")
        }
        val result = ScriptedConnector(ClaudeSite.spec, session, timings).ask("hi", {})
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("Claude's page changed, connector needs a fix"))
        assertTrue(message.contains("input_not_found"))
    }

    @Test
    fun signedOutDoesNotPretendToAnswer() = runBlocking {
        val session = FakeSession(ProviderId.GEMINI)
        session.handler = { """{"state":"out","hasInput":false,"ok":false,"detail":"https://accounts.google.com"}""" }
        val error = ScriptedConnector(GeminiSite.spec, session, timings).ask("hi", {}).exceptionOrNull()
        assertTrue(error is NotSignedInException)
        assertFalse((error as NotSignedInException).blockedByGoogle)
    }

    @Test
    fun claudeConnectorUsesTheClaudeSpec() {
        val connector: ProviderConnector = ClaudeConnector(FakeSession(ProviderId.CLAUDE))
        assertEquals(ProviderId.CLAUDE, connector.provider)
        assertTrue(GrokSite.spec.newChatUrl.contains("grok.com"))
        assertTrue(GeminiSite.spec.newChatUrl.contains("gemini.google.com"))
    }

    private fun readyJson(html: String) =
        """{"state":"in","hasInput":true,"detail":"box","ok":true,"html":${jsString(html)},"generating":false}"""
}

private class FakeSession(override val provider: ProviderId) : WebSession {
    val urls = mutableListOf<String>()
    val scripts = mutableListOf<String>()
    var url: String = ""
    var handler: (String) -> String = { """{"ok":true}""" }

    override suspend fun load(url: String) {
        this.url = url
        urls += url
    }

    override suspend fun currentUrl(): String = url

    override suspend fun evaluate(script: String): String {
        scripts += script
        return handler(script)
    }
}

private class FakeConnector(
    private val answer: String? = null,
    private val failure: Exception? = null,
) : ProviderConnector {
    override val provider: ProviderId = ProviderId.CLAUDE
    var asks: Int = 0

    override suspend fun isSignedIn(): Boolean = failure !is NotSignedInException

    override suspend fun ask(prompt: String, onPartial: (String) -> Unit): Result<String> {
        asks += 1
        failure?.let { return Result.failure(it) }
        return Result.success(answer ?: "")
    }
}

private class FakeRelay(
    private val configured: Boolean,
    private val signedIn: Boolean = false,
    private val answer: String? = null,
    private val askError: String? = null,
    private val healthError: String? = null,
) : RelayGateway {
    override suspend fun configured(): Boolean = configured

    override suspend fun health(): Result<RelayHealth> {
        healthError?.let { return Result.failure(IllegalStateException(it)) }
        val status = CliStatus(installed = true, signedIn = signedIn, detail = if (signedIn) "ready" else "not signed in")
        return Result.success(RelayHealth(ProviderId.entries.associateWith { status }))
    }

    override suspend fun ask(provider: ProviderId, prompt: String): Result<String> {
        askError?.let { return Result.failure(IllegalStateException(it)) }
        return Result.success(answer ?: "")
    }
}
