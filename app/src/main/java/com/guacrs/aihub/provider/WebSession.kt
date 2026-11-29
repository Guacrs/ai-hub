package com.guacrs.aihub.provider

interface WebSession {
    val provider: ProviderId

    suspend fun load(url: String)

    suspend fun currentUrl(): String

    suspend fun evaluate(script: String): String?
}
