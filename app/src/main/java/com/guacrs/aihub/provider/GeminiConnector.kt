package com.guacrs.aihub.provider

/**
 * Gemini's website (gemini.google.com). The composer is a rich-textarea, often inside a shadow root.
 * Selectors, URLs, and the connector class live in this file.
 */
internal object GeminiSite {
    val spec = SiteSpec(
        provider = ProviderId.GEMINI,
        homeUrl = "https://gemini.google.com/app",
        newChatUrl = "https://gemini.google.com/app",
        inputSelectors = listOf(
            "rich-textarea .ql-editor",
            "div.ql-editor[contenteditable='true']",
            "rich-textarea [contenteditable='true']",
            "div[aria-label*='Enter a prompt']",
            "div[contenteditable='true'][role='textbox']",
            "textarea",
        ),
        sendSelectors = listOf(
            "button[aria-label='Send message']",
            "button[aria-label*='Send']",
            "button.send-button",
            "button[data-test-id='send-button']",
        ),
        stopSelectors = listOf(
            "button[aria-label='Stop response']",
            "button[aria-label*='Stop']",
            "button[aria-label*='Cancel']",
        ),
        answerSelectors = listOf(
            "message-content",
            "model-response",
            ".model-response-text",
            ".markdown",
            "div.markdown-main-panel",
        ),
        newChatSelectors = listOf(
            "button[aria-label='New chat']",
            "a[aria-label='New chat']",
            "[data-test-id='new-chat-button']",
        ),
        loginUrlHints = listOf(
            "accounts.google.com",
            "ServiceLogin",
            "signin",
        ),
    )
}

class GeminiConnector(session: WebSession) : ProviderConnector by ScriptedConnector(GeminiSite.spec, session)
