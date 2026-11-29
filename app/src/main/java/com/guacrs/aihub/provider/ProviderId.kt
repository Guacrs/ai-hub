package com.guacrs.aihub.provider

enum class ProviderId(val label: String, val wire: String) {
    GROK("Grok", "grok"),
    GEMINI("Gemini", "gemini"),
    CLAUDE("Claude", "claude"),
    ;

    companion object {
        fun fromWire(value: String?): ProviderId? = entries.firstOrNull {
            it.wire.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
        }
    }
}

enum class AnswerPath(val label: String, val wire: String) {
    CLI_RELAY("CLI relay", "cli"),
    WEBSITE("Website", "website"),
}

enum class PickerChoice(val label: String, val provider: ProviderId?) {
    AUTO("Auto", null),
    GROK("Grok", ProviderId.GROK),
    GEMINI("Gemini", ProviderId.GEMINI),
    CLAUDE("Claude", ProviderId.CLAUDE),
}
