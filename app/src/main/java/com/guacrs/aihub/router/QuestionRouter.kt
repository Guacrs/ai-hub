package com.guacrs.aihub.router

import com.guacrs.aihub.provider.ProviderId

data class RouteDecision(
    val provider: ProviderId,
    val reason: String,
    val auto: Boolean = true,
)

/**
 * Rule-based Auto picker. Highest score wins. An exact tie, or no match, uses [tieDefault].
 */
object QuestionRouter {
    private data class Rule(val provider: ProviderId, val weight: Int, val pattern: Regex)

    private val claudeReason = "Coding, math, or step-by-step reasoning"
    private val geminiReason = "Research, writing, or an explanation"
    private val grokReason = "Current events, news, or social"

    private val rules: List<Rule> = listOf(
        rule(ProviderId.CLAUDE, 4, """\b(debug|debugging|bug|bugs|stacktrace|stack trace|exception|nullpointer|null pointer)\b"""),
        rule(ProviderId.CLAUDE, 4, """```"""),
        rule(ProviderId.CLAUDE, 3, """\b(code|coding|function|implement|refactor|compile|algorithm|regex|unittest|unit test)\b"""),
        rule(ProviderId.CLAUDE, 3, """\b(kotlin|python|javascript|typescript|java|rust|golang|swift|sql)\b"""),
        rule(ProviderId.CLAUDE, 3, """\b(math|calculate|calculation|equation|algebra|integral|derivative|theorem|prove|proof)\b"""),
        rule(ProviderId.CLAUDE, 3, """\bstep by step\b"""),
        rule(ProviderId.CLAUDE, 3, """\d+\s*[+\-*/]\s*\d+"""),
        rule(ProviderId.GEMINI, 4, """\b(summarize|summary|tl;dr|tldr)\b"""),
        rule(ProviderId.GEMINI, 4, """\bresearch\b"""),
        rule(ProviderId.GEMINI, 3, """\bexplain\b"""),
        rule(ProviderId.GEMINI, 3, """\b(essay|blog post|poem|short story)\b"""),
        rule(ProviderId.GEMINI, 3, """\b(in depth|long-form|overview)\b"""),
        rule(ProviderId.GEMINI, 2, """\b(what is|what are|who is|who was|describe|elaborate)\b"""),
        rule(ProviderId.GEMINI, 2, """\b(write a|draft)\b"""),
        rule(ProviderId.GROK, 4, """\b(twitter|tweet|tweets)\b"""),
        rule(ProviderId.GROK, 4, """\b(on x|x\.com)\b"""),
        rule(ProviderId.GROK, 4, """\bcurrent events\b"""),
        rule(ProviderId.GROK, 3, """\b(trending|viral|news|headline|breaking)\b"""),
        rule(ProviderId.GROK, 3, """\b(today|right now|this morning|this week)\b"""),
        rule(ProviderId.GROK, 3, """\bsocial media\b"""),
    )

    fun route(question: String, tieDefault: ProviderId = ProviderId.CLAUDE): RouteDecision {
        val scores = mutableMapOf(
            ProviderId.GROK to 0,
            ProviderId.GEMINI to 0,
            ProviderId.CLAUDE to 0,
        )
        for (rule in rules) {
            if (rule.pattern.containsMatchIn(question)) {
                scores[rule.provider] = scores.getValue(rule.provider) + rule.weight
            }
        }
        val top = scores.values.maxOrNull() ?: 0
        if (top == 0) {
            return RouteDecision(tieDefault, "No strong match, using your default (${tieDefault.label}).")
        }
        val winners = scores.filterValues { it == top }.keys
        if (winners.size != 1) {
            return RouteDecision(
                tieDefault,
                "Matched more than one kind of question, using your default (${tieDefault.label}).",
            )
        }
        val winner = winners.first()
        val reason = when (winner) {
            ProviderId.CLAUDE -> claudeReason
            ProviderId.GEMINI -> geminiReason
            ProviderId.GROK -> grokReason
        }
        return RouteDecision(winner, reason)
    }

    private fun rule(provider: ProviderId, weight: Int, pattern: String) =
        Rule(provider, weight, Regex(pattern, RegexOption.IGNORE_CASE))
}
