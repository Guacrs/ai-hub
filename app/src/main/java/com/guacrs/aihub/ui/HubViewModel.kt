package com.guacrs.aihub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.guacrs.aihub.AppContainer
import com.guacrs.aihub.data.SavedRelay
import com.guacrs.aihub.data.Turn
import com.guacrs.aihub.provider.AndroidRelayGateway
import com.guacrs.aihub.provider.AnswerFailure
import com.guacrs.aihub.provider.AnswerPath
import com.guacrs.aihub.provider.ClaudeConnector
import com.guacrs.aihub.provider.CliStatus
import com.guacrs.aihub.provider.DeferredSession
import com.guacrs.aihub.provider.GeminiConnector
import com.guacrs.aihub.provider.GrokConnector
import com.guacrs.aihub.provider.PickerChoice
import com.guacrs.aihub.provider.ProviderAsker
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.provider.RelayClient
import com.guacrs.aihub.provider.RelayUrlPolicy
import com.guacrs.aihub.provider.SignInDetail
import com.guacrs.aihub.router.QuestionRouter
import com.guacrs.aihub.router.RouteDecision
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val input: String = "",
    val picker: PickerChoice = PickerChoice.AUTO,
    val loadingNote: String? = null,
    val partial: String? = null,
    val banner: Banner? = null,
)

sealed interface Banner {
    data class Text(val text: String) : Banner
    data class SignIn(val text: String) : Banner
}

sealed interface ChatMessage {
    val id: Long

    data class User(override val id: Long, val text: String) : ChatMessage

    data class Assistant(
        override val id: Long,
        val text: String,
        val provider: ProviderId,
        val path: AnswerPath,
        val auto: Boolean,
        val reason: String,
        val note: String,
    ) : ChatMessage
}

class HubViewModel(private val container: AppContainer) : ViewModel() {
    val settings = container.settings.flow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        com.guacrs.aihub.data.HubSettings(),
    )
    val history = container.history.observe().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    private val websites = ProviderId.entries.associateWith { id ->
        val session = DeferredSession(container.sessions, id)
        when (id) {
            ProviderId.CLAUDE -> ClaudeConnector(session)
            ProviderId.GEMINI -> GeminiConnector(session)
            ProviderId.GROK -> GrokConnector(session)
        }
    }
    private val relay = AndroidRelayGateway(container.secrets, RelayClient())
    private val askers = websites.mapValues { (id, site) -> ProviderAsker(id, site, relay) }

    private val _chat = MutableStateFlow(ChatState())
    val chat: StateFlow<ChatState> = _chat.asStateFlow()

    private val _signIn = MutableStateFlow<Map<ProviderId, SignInDetail>>(emptyMap())
    val signIn: StateFlow<Map<ProviderId, SignInDetail>> = _signIn.asStateFlow()

    private val _cli = MutableStateFlow<Map<ProviderId, CliStatus>>(emptyMap())
    val cli: StateFlow<Map<ProviderId, CliStatus>> = _cli.asStateFlow()

    private val _relayMessage = MutableStateFlow("")
    val relayMessage: StateFlow<String> = _relayMessage.asStateFlow()

    private var askJob: Job? = null
    private var inflightPrompt: String? = null

    fun updateInput(value: String) = _chat.update { it.copy(input = value) }

    fun updatePicker(choice: PickerChoice) = _chat.update { it.copy(picker = choice) }

    fun ask() {
        val prompt = _chat.value.input.trim()
        if (prompt.isEmpty() || _chat.value.loadingNote != null) return
        val choice = _chat.value.picker
        val decision = if (choice == PickerChoice.AUTO) {
            QuestionRouter.route(prompt, settings.value.defaultProvider)
        } else {
            RouteDecision(choice.provider ?: ProviderId.CLAUDE, "You chose ${choice.label}.", auto = false)
        }
        val userId = System.nanoTime()
        inflightPrompt = prompt
        _chat.update {
            it.copy(
                input = "",
                banner = null,
                partial = null,
                loadingNote = "Asking ${decision.provider.label}…",
                messages = it.messages + ChatMessage.User(userId, prompt),
            )
        }
        askJob = viewModelScope.launch {
            val result = askers.getValue(decision.provider).ask(
                prompt = prompt,
                onPartial = { text -> _chat.update { state -> state.copy(partial = text) } },
                onStatus = { note -> _chat.update { state -> state.copy(loadingNote = note) } },
            )
            inflightPrompt = null
            result.fold(
                onSuccess = { outcome ->
                    _chat.update {
                        it.copy(
                            loadingNote = null,
                            partial = null,
                            messages = it.messages + ChatMessage.Assistant(
                                id = System.nanoTime(),
                                text = outcome.text,
                                provider = decision.provider,
                                path = outcome.path,
                                auto = decision.auto,
                                reason = decision.reason,
                                note = outcome.note,
                            ),
                        )
                    }
                    container.history.add(
                        question = prompt,
                        answer = outcome.text,
                        provider = decision.provider,
                        path = outcome.path,
                        auto = decision.auto,
                        reason = decision.reason,
                    )
                },
                onFailure = { error ->
                    val failure = error as? AnswerFailure
                    _chat.update {
                        it.copy(
                            loadingNote = null,
                            partial = null,
                            input = prompt,
                            messages = it.messages.filterNot { message -> message.id == userId },
                            banner = if (failure?.needsSignIn == true) {
                                Banner.SignIn(failure.message ?: "${decision.provider.label} is not signed in.")
                            } else {
                                Banner.Text(error.message ?: "Something went wrong.")
                            },
                        )
                    }
                },
            )
        }
    }

    fun cancel() {
        askJob?.cancel()
        askJob = null
        val prompt = inflightPrompt
        inflightPrompt = null
        _chat.update { state ->
            state.copy(
                loadingNote = null,
                partial = null,
                input = prompt ?: state.input,
                messages = if (prompt == null) state.messages else state.messages.filterNot { it is ChatMessage.User && it.text == prompt },
                banner = Banner.Text("Cancelled."),
            )
        }
    }

    fun dismissBanner() = _chat.update { it.copy(banner = null) }

    fun clearTranscript() = _chat.update { it.copy(messages = emptyList(), banner = null, partial = null) }

    fun showTurn(turn: Turn) {
        _chat.value = ChatState(
            messages = listOf(
                ChatMessage.User(turn.id, turn.question),
                ChatMessage.Assistant(
                    id = turn.id + 1,
                    text = turn.answer,
                    provider = turn.provider,
                    path = turn.path,
                    auto = turn.autoPicked,
                    reason = turn.reason,
                    note = "",
                ),
            ),
            picker = _chat.value.picker,
        )
    }

    fun refreshSignIn() {
        viewModelScope.launch {
            if (relay.configured()) {
                _cli.value = relay.health().getOrNull()?.providers ?: emptyMap()
            } else {
                _cli.value = emptyMap()
            }
            val details = ProviderId.entries.map { id ->
                async {
                    id to runCatching { websites.getValue(id).signInDetail() }
                        .getOrElse { SignInDetail(signedIn = false, blockedByGoogle = false, detail = "Could not check the page.") }
                }
            }.awaitAll().toMap()
            _signIn.value = details
        }
    }

    fun savedRelay(): SavedRelay = container.secrets.load() ?: SavedRelay("", "")

    fun saveRelay(url: String, token: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank() || token.isBlank()) {
            container.secrets.clear()
            _relayMessage.value = "Relay cleared. Questions will use the websites."
            return
        }
        when (val decision = RelayUrlPolicy.decide(trimmed)) {
            is RelayUrlPolicy.Decision.Reject -> _relayMessage.value = decision.reason
            else -> {
                container.secrets.save(trimmed, token)
                _relayMessage.value = "Saved. Use Test relay to see which CLIs are signed in."
            }
        }
    }

    fun testRelay() {
        viewModelScope.launch {
            _relayMessage.value = "Checking the relay…"
            if (!relay.configured()) {
                _relayMessage.value = "Save a relay URL and a token first."
                return@launch
            }
            val health = relay.health()
            _relayMessage.value = health.fold(
                onSuccess = { body ->
                    _cli.value = body.providers
                    ProviderId.entries.joinToString("\n") { id ->
                        val status = body.providers[id]
                        val ready = if (status?.installed == true && status.signedIn) "ready" else "not ready"
                        "${id.label}: $ready. ${status?.detail.orEmpty()}"
                    }
                },
                onFailure = { it.message ?: "Could not reach the relay." },
            )
        }
    }

    fun setDefault(provider: ProviderId) {
        viewModelScope.launch { container.settings.setDefault(provider) }
    }

    fun setHideDebug(hide: Boolean) {
        viewModelScope.launch { container.settings.setHideDebug(hide) }
    }

    fun deleteTurn(id: Long) {
        viewModelScope.launch { container.history.delete(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { container.history.clear() }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = HubViewModel(container) as T
            }
    }
}
