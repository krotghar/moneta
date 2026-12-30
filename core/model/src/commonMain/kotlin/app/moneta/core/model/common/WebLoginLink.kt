package app.moneta.core.model.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val APP_LINK = "moneta://weblogin"
private const val SITE_PATH = "/weblogin"
private const val WEB_CODE_LENGTH = 6

/**
 * What the QR of the web sign-in page says: `https://<site>/weblogin#c=<code>` (App Links), without a [site] of ours
 * `moneta://weblogin?c=<code>`. The code is in the fragment: a browser does not send it to the site.
 */
fun webLoginLink(site: String?, code: String): String =
    if (site != null) site.trimEnd('/') + "$SITE_PATH#c=$code" else "$APP_LINK?c=$code"

/** The code of a web sign-in link; `null` for anything else. It only fills the code in: the user still allows the sign-in. */
fun parseWebLoginLink(raw: String): String? {
    val text = raw.trim()
    val rest = when {
        text.startsWith(APP_LINK, ignoreCase = true) -> text.substring(APP_LINK.length).removePrefix("/")
        text.startsWith("https://", ignoreCase = true) ->
            text.substring("https://".length).dropWhile { it != '/' }.takeIf { it.startsWith(SITE_PATH) }?.removePrefix(SITE_PATH)
        else -> null
    }
    if (rest == null || rest.firstOrNull() !in setOf('?', '#')) return null
    val code = rest.split('?', '#', '&').firstOrNull { it.startsWith("c=") }?.removePrefix("c=")?.uppercase() ?: return null
    return code.takeIf { it.length == WEB_CODE_LENGTH && it.all { c -> c in 'A'..'Z' || c in '0'..'9' } }
}

/** The code of the link the app was opened with, waiting for the shell to ask about it. */
class WebLoginLinkInbox {
    private val mutablePending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = mutablePending.asStateFlow()

    fun offer(code: String) {
        mutablePending.value = code
    }

    fun consume() {
        mutablePending.value = null
    }
}
