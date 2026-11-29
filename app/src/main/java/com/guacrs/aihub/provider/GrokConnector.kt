package com.guacrs.aihub.provider

/**
 * Grok's website (grok.com). The signed-in composer is a client-rendered page, so this file
 * keeps several fallback selectors. Update them here when the site changes.
 */
internal object GrokSite {
    val spec = SiteSpec(
        provider = ProviderId.GROK,
        homeUrl = "https://grok.com/",
        newChatUrl = "https://grok.com/",
        inputSelectors = listOf(
            "textarea[aria-label*='Ask']",
            "textarea[placeholder]",
            "form textarea",
            "textarea",
            "div[contenteditable='true'][role='textbox']",
            "div[contenteditable='true']",
        ),
        sendSelectors = listOf(
            "button[aria-label='Submit']",
            "button[aria-label='Send']",
            "button[aria-label*='Send']",
            "button[type='submit']",
        ),
        stopSelectors = listOf(
            "button[aria-label='Stop']",
            "button[aria-label*='Stop']",
            "button[aria-label*='Cancel']",
        ),
        answerSelectors = listOf(
            "[data-testid='assistant-message']",
            "[class*='message-bubble']",
            "div[class*='response']",
            "article",
        ),
        newChatSelectors = listOf(
            "a[aria-label='New chat']",
            "button[aria-label='New chat']",
            "a[href='/']",
        ),
        loginUrlHints = listOf(
            "/sign-in",
            "/login",
            "accounts.x.com",
            "x.com/i/flow",
        ),
    )
}

class GrokConnector(session: WebSession) : ProviderConnector by ScriptedConnector(GrokSite.spec, session)
