package app.moneta.core.model.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val JOIN_PREFIX = "moneta://join"
private const val INVITE_CODE_LENGTH = 8

/** An invitation link `moneta://join?server=<url>&code=<code>`: [server] is absent when the link relies on the built-in one. */
data class JoinLink(val server: String?, val code: String)

/** Reads a join link; `null` for anything else, for a code that is not 8 letters or digits, or a server that is not http(s). */
fun parseJoinLink(raw: String): JoinLink? {
    val text = raw.trim()
    if (!text.startsWith(JOIN_PREFIX, ignoreCase = true)) return null
    val rest = text.substring(JOIN_PREFIX.length)
    if (!rest.startsWith("?")) return null
    val params = rest.substring(1).substringBefore('#').split('&').mapNotNull { part ->
        val index = part.indexOf('=')
        if (index <= 0) null else part.substring(0, index) to percentDecode(part.substring(index + 1))
    }.toMap()
    val code = params["code"]?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.length == INVITE_CODE_LENGTH } ?: return null
    val server = params["server"]?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    if (server != null && !server.startsWith("https://", ignoreCase = true) && !server.startsWith("http://", ignoreCase = true)) return null
    return JoinLink(server, code)
}

private fun percentDecode(value: String): String {
    if ('%' !in value) return value
    val bytes = ArrayList<Byte>(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        val hex = if (c == '%' && i + 2 < value.length) value.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) {
            bytes += hex.toByte()
            i += 3
        } else {
            bytes.addAll(c.toString().encodeToByteArray().toList())
            i++
        }
    }
    return bytes.toByteArray().decodeToString()
}

/** Join links the app was opened with, waiting for the screen that handles them. */
class JoinLinkInbox {
    private val mutablePending = MutableStateFlow<JoinLink?>(null)
    val pending: StateFlow<JoinLink?> = mutablePending.asStateFlow()

    fun offer(link: JoinLink) {
        mutablePending.value = link
    }

    fun consume() {
        mutablePending.value = null
    }
}
