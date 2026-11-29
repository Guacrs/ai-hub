package com.guacrs.aihub.provider

data class SiteSpec(
    val provider: ProviderId,
    val homeUrl: String,
    val newChatUrl: String,
    val inputSelectors: List<String>,
    val sendSelectors: List<String>,
    val stopSelectors: List<String>,
    val answerSelectors: List<String>,
    val newChatSelectors: List<String>,
    val loginUrlHints: List<String>,
)
