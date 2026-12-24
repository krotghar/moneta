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
