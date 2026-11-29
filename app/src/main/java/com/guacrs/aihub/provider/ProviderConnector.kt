package com.guacrs.aihub.provider

interface ProviderConnector {
    val provider: ProviderId

    suspend fun isSignedIn(): Boolean

    suspend fun ask(prompt: String, onPartial: (String) -> Unit): Result<String>

    suspend fun signInDetail(): SignInDetail = SignInDetail(signedIn = isSignedIn(), blockedByGoogle = false)
}

data class SignInDetail(
    val signedIn: Boolean,
    val blockedByGoogle: Boolean,
    val detail: String = "",
)

class NotSignedInException(
    val provider: ProviderId,
    val blockedByGoogle: Boolean,
) : Exception(
    if (blockedByGoogle) {
        "Google blocked sign-in inside the app for ${provider.label}. AI Hub will not switch to another AI."
    } else {
        "${provider.label} is not signed in. AI Hub will not switch to another AI."
    },
)

fun pageChangedMessage(provider: ProviderId, detail: String): String =
    "${provider.label}'s page changed, connector needs a fix ($detail)."
