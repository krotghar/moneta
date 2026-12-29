package app.moneta.core.model.common

/** «Сообщить о проблеме» in More: the bug-report form next to the family server. */
interface ProblemReports {
    /** Whether there is a form to open (it is derived from the server address). */
    suspend fun isAvailable(): Boolean

    /** The form to open in the browser, signed by this device when it is in a family; `null` — no form. */
    suspend fun formUrl(): String?

    /** Who the report site sees after a sign-in approved here, «Member (device)»; `null` — not in a family. */
    suspend fun identity(): String?

    /** Approves signing in to the report site by the [code] the site shows. */
    suspend fun approveSignIn(code: String): SignInResult

    companion object {
        val None: ProblemReports = object : ProblemReports {
            override suspend fun isAvailable(): Boolean = false

            override suspend fun formUrl(): String? = null

            override suspend fun identity(): String? = null

            override suspend fun approveSignIn(code: String) = SignInResult.NotInFamily
        }
    }
}

enum class SignInResult { Approved, NotFound, NotInFamily, RateLimited, ServerError, Offline }

/** Version name of the installed app; `null` where there is none (desktop). */
fun interface AppVersion {
    fun name(): String?

    companion object {
        val None = AppVersion { null }
    }
}

/** `https://sync.<domain>` → `https://issue.<domain>/`; a local server → `http://issue.localhost/`; otherwise `null`. */
fun issueFormAddress(serverUrl: String): String? {
    val host = serverUrl.trim().substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
    return when {
        host.startsWith("sync.") && host.length > "sync.".length -> "https://issue.${host.removePrefix("sync.")}/"
        host in LOCAL_HOSTS -> "http://issue.localhost/"
        else -> null
    }
}

/** The form of the landing site, which stands at the root of the domain: `https://<domain>` → `https://issue.<domain>/`. */
fun landingFormAddress(siteUrl: String): String? {
    val scheme = siteUrl.trim().substringBefore("://", "")
    val site = siteUrl.trim().substringAfter("://", "").substringBefore('/').lowercase()
    return if (scheme.isEmpty() || site.isEmpty()) null else "$scheme://issue.$site/"
}

/** The form address with the one-time [token] and app [version] in the fragment (`#t=…&v=…`), so they never reach logs. */
fun issueFormUrl(base: String, token: String?, version: String?): String {
    val params = listOfNotNull(
        token?.takeIf { it.isNotBlank() }?.let { "t=" + percentEncode(it) },
        version?.takeIf { it.isNotBlank() }?.let { "v=" + percentEncode(it) },
    )
    return if (params.isEmpty()) base else base + "#" + params.joinToString("&")
}

private fun percentEncode(text: String): String = buildString {
    text.encodeToByteArray().forEach { byte ->
        val code = byte.toInt() and 0xFF
        val c = code.toChar()
        if (code < 0x80 && (c.isLetterOrDigit() || c in "-._~")) {
            append(c)
        } else {
            append('%').append(HEX[code shr 4]).append(HEX[code and 0xF])
        }
    }
}

/** `site.localhost` is the landing of `server/deploy` run locally. */
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "site.localhost")

private const val HEX = "0123456789ABCDEF"
