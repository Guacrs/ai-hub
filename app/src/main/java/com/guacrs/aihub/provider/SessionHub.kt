package com.guacrs.aihub.provider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

class SessionHub {
    private val slots = ProviderId.entries.associateWith { CompletableDeferred<WebSession>() }

    fun attach(id: ProviderId, session: WebSession) {
        val slot = slots.getValue(id)
        if (!slot.isCompleted) slot.complete(session)
    }

    suspend fun await(id: ProviderId): WebSession = withTimeout(20_000) { slots.getValue(id).await() }
}

class DeferredSession(
    private val hub: SessionHub,
    override val provider: ProviderId,
) : WebSession {
    private suspend fun real(): WebSession = hub.await(provider)

    override suspend fun load(url: String) = real().load(url)

    override suspend fun currentUrl(): String = real().currentUrl()

    override suspend fun evaluate(script: String): String? = real().evaluate(script)
}
