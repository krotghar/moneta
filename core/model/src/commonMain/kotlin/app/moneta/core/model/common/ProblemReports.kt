package app.moneta.core.model.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** «Сообщить о проблеме» in More: the bug-report form next to the family server. */
interface ProblemReports {
    /** Whether there is a form to open (it is derived from the server address). */
    suspend fun isAvailable(): Boolean

    /** The form to open in the browser, signed by this device when it is in a family; `null` — no form. */
    suspend fun formUrl(): String?

    /** Who the report site sees after a sign-in approved here, «Member (device)»; `null` — not in a family. */
    suspend fun identity(): String?

    /** Approves signing in to the report site: [requestId] from a `moneta://report-login` link or a typed [code]. */
    suspend fun approveSignIn(requestId: String?, code: String?): SignInResult

    companion object {
        val None: ProblemReports = object : ProblemReports {
            override suspend fun isAvailable(): Boolean = false

            override suspend fun formUrl(): String? = null

            override suspend fun identity(): String? = null

            override suspend fun approveSignIn(requestId: String?, code: String?) = SignInResult.NotInFamily
        }
    }
}

enum class SignInResult { Approved, NotFound, NotInFamily, Failed }

private const val REPORT_LOGIN_PREFIX = "moneta://report-login"

/** The sign-in request id of a `moneta://report-login?r=<id>` link; `null` for anything else. */
fun parseReportLoginLink(raw: String): String? {
    val text = raw.trim()
    if (!text.startsWith(REPORT_LOGIN_PREFIX, ignoreCase = true)) return null
    val query = text.substring(REPORT_LOGIN_PREFIX.length).takeIf { it.startsWith("?") }?.substring(1) ?: return null
    return query.substringBefore('#').split('&')
        .firstOrNull { it.startsWith("r=") }
        ?.substring(2)
        ?.takeIf { id -> id.isNotEmpty() && id.length <= MAX_REQUEST_ID && id.all { it.isLetterOrDigit() || it == '-' || it == '_' } }
}

private const val MAX_REQUEST_ID = 64

/** Report-site sign-in requests the app was opened with, waiting for the dialog that confirms them. */
class ReportLoginInbox {
    private val mutablePending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = mutablePending.asStateFlow()

    fun offer(requestId: String) {
        mutablePending.value = requestId
    }

    fun consume() {
        mutablePending.value = null
    }
}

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
        host == "localhost" || host == "127.0.0.1" -> "http://issue.localhost/"
        else -> null
    }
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

private const val HEX = "0123456789ABCDEF"
