package com.allient.folio.assistant

/** The two ways services speak: Anthropic's Messages, and the chat completions most others offer. */
enum class ApiKind { Claude, Chat }

/**
 * A service the person may use with a key of their own. [address] is empty for [Custom], which speaks chat completions.
 * Ids are saved: never rename one.
 */
enum class AssistantService(val id: String, val title: String, val kind: ApiKind, val address: String, val model: String = "", val keyPage: String = "") {
    Claude("claude", "Claude", ApiKind.Claude, "https://api.anthropic.com/v1", "claude-opus-5-6", "https://platform.claude.com/settings/keys"),
    OpenAi("openai", "OpenAI", ApiKind.Chat, "https://api.openai.com/v1", keyPage = "https://platform.openai.com/api-keys"),
    Gemini("gemini", "Gemini", ApiKind.Chat, "https://generativelanguage.googleapis.com/v1beta/openai", keyPage = "https://aistudio.google.com/apikey"),
    OpenRouter("openrouter", "OpenRouter", ApiKind.Chat, "https://openrouter.ai/api/v1", keyPage = "https://openrouter.ai/settings/keys"),
    Custom("custom", "", ApiKind.Chat, "");

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Claude }
}

/** What the person chose in Preferences, without the key, which never leaves the place it is kept in but for a request. */
data class AssistantSetup(val service: AssistantService = AssistantService.Claude, val customAddress: String = "", val model: String = service.model) {
    val kind get() = service.kind

    /** Where requests go, or null while what was typed is no address Folio may send a key to. */
    val address: String? get() = if (service == AssistantService.Custom) cleanAddress(customAddress) else service.address

    /** The name to show for it: a service of its own is told by its host. */
    val title: String get() = service.title.ifEmpty { host(address.orEmpty()) }

    val complete get() = address != null && model.isNotBlank()

    companion object {
        /** An https address without a user, a query or a fragment, and without the last part people often paste with it. */
        fun cleanAddress(typed: String): String? {
            var text = typed.trim().trimEnd('/')
            if ("://" !in text) text = "https://$text"
            if (!text.startsWith("https://", ignoreCase = true) || text.length > 300) return null
            for (end in listOf("/chat/completions", "/models")) text = text.removeSuffix(end)
            val rest = text.substring("https://".length)
            val name = rest.substringBefore('/')
            if (name.isEmpty() || '.' !in name || rest.any { it.isWhitespace() || it in "@?#\\\"<>" }) return null
            return "https://$rest"
        }

        fun host(address: String) = address.substringAfter("://").substringBefore('/').substringBefore(':')
    }
}
