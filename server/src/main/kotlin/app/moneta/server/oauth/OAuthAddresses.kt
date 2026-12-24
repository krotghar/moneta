package app.moneta.server.oauth

import app.moneta.server.CONNECTOR_PATH
import java.net.URI
import java.net.URISyntaxException

internal object OAuthPaths {
    const val RESOURCE_METADATA = "/.well-known/oauth-protected-resource"
    const val SERVER_METADATA = "/.well-known/oauth-authorization-server"
    const val REGISTER = "/oauth/register"
    const val AUTHORIZE = "/oauth/authorize"
    const val AUTHORIZE_STATUS = "/oauth/authorize/status"
    const val TOKEN = "/oauth/token"
    const val REVOKE = "/oauth/revoke"
}

/** Внешние адреса входа. Строятся только из настройки: `Host` и `X-Forwarded-*` присылает клиент. */
internal class OAuthAddresses(val resource: String) {
    val issuer: String = resource.removeSuffix(CONNECTOR_PATH)
    val resourceMetadata: String = issuer + OAuthPaths.RESOURCE_METADATA + CONNECTOR_PATH

    private val normalizedResource = normalize(resource)

    fun isResource(value: String): Boolean = normalize(value).let { it != null && it == normalizedResource }

    /** Регистр схемы и хоста и порт по умолчанию не важны (RFC 3986), остальное сравнивается точно. */
    private fun normalize(value: String): String? {
        val uri = try {
            URI(value)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val defaultPort = if (scheme == "https") 443 else 80
        val port = uri.port.takeIf { it != -1 } ?: defaultPort
        return "$scheme://$host:$port${uri.rawPath}"
    }
}

/** Адрес возврата из белого списка: веб-Claude или Claude Code на этом же компьютере. */
internal class RedirectUri private constructor(val value: String, val host: String, private val loopback: Boolean) {

    /** Имя выбирает сервер: `client_name` из регистрации может написать кто угодно. */
    val clientName: String get() = if (loopback) "Claude Code" else "Claude"

    /** Loopback — с любым портом: Claude Code открывает случайный (RFC 8252, 7.3). */
    fun matchesRegistered(registered: String): Boolean {
        if (!loopback) return value == registered
        val other = parse(registered) ?: return false
        return other.loopback && other.host == host
    }

    companion object {
        private val CLAUDE = mapOf(
            "https://claude.ai/api/mcp/auth_callback" to "claude.ai",
            "https://claude.com/api/mcp/auth_callback" to "claude.com",
        )
        private val LOOPBACK = Regex("""http://(localhost|127\.0\.0\.1|\[::1])(?::([1-9][0-9]{0,4}))?/callback""")
        private const val MAX_PORT = 65_535

        /** `null` — адреса нет в белом списке. Образец разбирает строку целиком, ничего лишнего в ней не остаётся. */
        fun parse(value: String): RedirectUri? {
            CLAUDE[value]?.let { return RedirectUri(value, it, loopback = false) }
            val match = LOOPBACK.matchEntire(value) ?: return null
            val port = match.groupValues[2]
            if (port.isNotEmpty() && port.toInt() > MAX_PORT) return null
            return RedirectUri(value, match.groupValues[1], loopback = true)
        }
    }
}
