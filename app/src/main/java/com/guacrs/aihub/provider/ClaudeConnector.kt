package com.guacrs.aihub.provider

/**
 * Claude's website (claude.ai). Selectors, URLs, and the connector class live in this file.
 * When the page changes, update the lists here. See docs/FIXING_A_CONNECTOR.md.
 */
internal object ClaudeSite {
    val spec = SiteSpec(
        provider = ProviderId.CLAUDE,
        homeUrl = "https://claude.ai/new",
        newChatUrl = "https://claude.ai/new",
        inputSelectors = listOf(
            "div.ProseMirror[contenteditable='true']",
            "[data-testid='chat-input']",
            "fieldset [contenteditable='true']",
            "div[contenteditable='true'][role='textbox']",
            "div[contenteditable='true']",
            "textarea",
        ),
        sendSelectors = listOf(
            "button[aria-label='Send message']",
            "button[aria-label='Send Message']",
            "button[data-testid='send-button']",
            "button[aria-label*='Send']",
        ),
        stopSelectors = listOf(
            "button[aria-label='Stop response']",
            "button[aria-label='Stop']",
            "button[data-testid='stop-button']",
            "button[aria-label*='Stop']",
        ),
        answerSelectors = listOf(
            "[data-testid='assistant-message']",
            "[data-testid='assistant-message-content']",
            "div.font-claude-response",
            "div.standard-markdown",
        ),
        newChatSelectors = listOf(
            "a[href='/new']",
            "a[aria-label='New chat']",
            "button[aria-label='New chat']",
        ),
        loginUrlHints = listOf(
            "/login",
            "accounts.google.com",
            "accounts.anthropic.com",
        ),
    )
}

class ClaudeConnector(session: WebSession) : ProviderConnector by ScriptedConnector(ClaudeSite.spec, session)
