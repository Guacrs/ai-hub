package com.guacrs.aihub.provider

data class CliStatus(
    val installed: Boolean,
    val signedIn: Boolean,
    val detail: String,
)

data class RelayHealth(
    val providers: Map<ProviderId, CliStatus>,
)

interface RelayGateway {
    suspend fun configured(): Boolean

    suspend fun health(): Result<RelayHealth>

    suspend fun ask(provider: ProviderId, prompt: String): Result<String>
}

data class AskOutcome(
    val text: String,
    val path: AnswerPath,
    val note: String,
)

class AnswerFailure(
    val provider: ProviderId,
    message: String,
    val needsSignIn: Boolean,
    val blockedByGoogle: Boolean,
) : Exception(message)

/**
 * Tries the CLI relay first when it is configured and that provider's CLI is signed in.
 * Otherwise, or if the CLI fails, uses the website connector for the same provider.
 */
class ProviderAsker(
    val provider: ProviderId,
    private val website: ProviderConnector,
    private val relay: RelayGateway,
) {
    suspend fun ask(
        prompt: String,
        onPartial: (String) -> Unit,
        onStatus: (String) -> Unit,
    ): Result<AskOutcome> {
        val notes = mutableListOf<String>()
        if (relay.configured()) {
            onStatus("Asking ${provider.label} on the CLI relay…")
            val health = relay.health()
            if (health.isFailure) {
                notes += "CLI relay could not be reached (${health.exceptionOrNull()?.message ?: "no connection"})."
            } else {
                val cli = health.getOrThrow().providers[provider]
                if (cli == null || !cli.installed || !cli.signedIn) {
                    val why = cli?.detail ?: "The relay did not report ${provider.label}."
                    notes += "CLI relay is up, but ${provider.label} is not ready there. $why"
                } else {
                    val answer = relay.ask(provider, prompt)
                    if (answer.isSuccess) {
                        val text = answer.getOrThrow()
                        if (text.isNotBlank()) onPartial(text)
                        return Result.success(AskOutcome(text, AnswerPath.CLI_RELAY, ""))
                    }
                    notes += "CLI relay: ${answer.exceptionOrNull()?.message ?: "${provider.label} CLI failed."}"
                }
            }
        }
        onStatus(
            if (notes.isEmpty()) "Asking ${provider.label} on the website…"
            else "CLI relay did not answer. Asking ${provider.label} on the website…",
        )
        val web = website.ask(prompt, onPartial)
        if (web.isSuccess) {
            val note = if (notes.isEmpty()) "" else "Website backup. ${notes.joinToString(" ")}"
            return Result.success(AskOutcome(web.getOrThrow(), AnswerPath.WEBSITE, note))
        }
        val webError = web.exceptionOrNull()
        val webText = webError?.message ?: "the website did not answer."
        val summary = (notes + "Website: $webText").joinToString(" ")
        val signIn = webError as? NotSignedInException
        return Result.failure(
            AnswerFailure(
                provider = provider,
                message = summary,
                needsSignIn = signIn != null,
                blockedByGoogle = signIn?.blockedByGoogle == true,
            ),
        )
    }
}
