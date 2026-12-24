package app.moneta.server.oauth

/**
 * Помощники, которым можно подключиться; остальным — отказ. [recipient] — чьи серверы получают прочитанное,
 * [confirmWrites] — [app.moneta.connector.ConnectorPrincipal.confirmWrites].
 */
internal enum class Assistant(val title: String, val recipient: String, val confirmWrites: Boolean) {
    CLAUDE("Claude", "Anthropic", confirmWrites = false),
    GEMINI("Gemini", "Google", confirmWrites = true),
}

/**
 * Адрес возврата из списка разрешённых. По нему сервер и узнаёт помощника: `client_name` из регистрации может написать
 * кто угодно.
 */
internal class RedirectUri private constructor(
    val value: String,
    val host: String,
    val assistant: Assistant,
    val clientName: String,
    /** Программа на компьютере человека: порт любой, она открывает случайный (RFC 8252, 7.3). */
    private val loopback: Boolean = false,
    /** Приложение Gemini: вход и продление доступа идут с серверов Google, секрет клиента там не утекает к человеку. */
    val geminiApp: Boolean = false,
    /** `false` — адрес только для регистрации: Google присылает свои тестовые вместе с основным. */
    val acceptsLogin: Boolean = true,
) {
    fun matchesRegistered(registered: String): Boolean {
        if (!loopback) return value == registered
        val other = parse(registered) ?: return false
        return other.loopback && other.host == host && other.assistant == assistant
    }

    companion object {
        private val CLAUDE = mapOf(
            "https://claude.ai/api/mcp/auth_callback" to "claude.ai",
            "https://claude.com/api/mcp/auth_callback" to "claude.com",
        )

        // Под /r/ и /a/ этот домен возвращает вход для любых проектов Google; `user_bound_custom-mcp-` — подключения MCP,
        // которые человек добавил в Gemini сам.
        private val GEMINI_APP = Regex(
            """https://(oauth-redirect(-sandbox|-test)?\.googleusercontent\.com)/[ra]/user_bound_custom-mcp-[A-Za-z0-9._~-]{1,300}""",
        )
        private val LOOPBACK = Regex("""http://(localhost|127\.0\.0\.1|\[::1])(?::([1-9][0-9]{0,4}))?(/callback|/oauth/callback)""")
        private const val MAX_PORT = 65_535

        /** `null` — адреса нет в списке. Образец разбирает строку целиком, ничего лишнего в ней не остаётся. */
        fun parse(value: String): RedirectUri? {
            CLAUDE[value]?.let { return RedirectUri(value, it, Assistant.CLAUDE, "Claude") }
            GEMINI_APP.matchEntire(value)?.let { match ->
                return RedirectUri(
                    value, match.groupValues[1], Assistant.GEMINI, "Gemini",
                    geminiApp = true, acceptsLogin = match.groupValues[2].isEmpty(),
                )
            }
            val match = LOOPBACK.matchEntire(value) ?: return null
            val (host, port, path) = match.destructured
            if (port.isNotEmpty() && port.toInt() > MAX_PORT) return null
            return if (path == "/callback") {
                RedirectUri(value, host, Assistant.CLAUDE, "Claude Code", loopback = true)
            } else {
                RedirectUri(value, host, Assistant.GEMINI, "Gemini CLI", loopback = true)
            }
        }
    }
}
