package com.guacrs.aihub.provider.js

data class AnswerSnapshot(val text: String, val generating: Boolean)

/**
 * The reply is finished when the text stops changing and the site is not still generating.
 * If the stop button was never seen, wait a little longer so a pause mid-answer is not the end.
 */
class AnswerStability(
    private val stablePolls: Int = 3,
    private val stablePollsWithoutStop: Int = 5,
) {
    private val recent = ArrayDeque<AnswerSnapshot>()
    private var sawGenerating = false

    fun consider(snapshot: AnswerSnapshot): Boolean {
        if (snapshot.generating) sawGenerating = true
        val needed = if (sawGenerating) stablePolls else stablePollsWithoutStop
        recent.addLast(snapshot)
        while (recent.size > needed) recent.removeFirst()
        if (recent.size < needed) return false
        if (recent.last().text.trim().isEmpty()) return false
        if (recent.any { it.generating }) return false
        return recent.all { it.text == recent.last().text }
    }
}
