package app.moneta.core.model.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val JOIN_PREFIX = "moneta://join"
private const val INVITE_CODE_LENGTH = 8

/**
 * An invitation link: `https://<site>/join?c=<code>` (App Links; the server is `https://sync.<site>`) or
 * `moneta://join?server=<url>&code=<code>`; [server] is `null` for a link without an address (older clients).
 */
data class JoinLink(val server: String?, val code: String)

/** The public site next to the sync server: `https://sync.<domain>` → `https://<domain>`; otherwise `null`. */
fun siteAddress(serverUrl: String): String? {
    val text = serverUrl.trim()
    if (!text.startsWith("https://", ignoreCase = true)) return null
    val host = text.substring("https://".length).substringBefore('/').substringBefore(':').lowercase()
    return if (host.startsWith("sync.") && host.length > "sync.".length) "https://" + host.removePrefix("sync.") else null
}

/** The sync server next to a public site: `https://<domain>` → `https://sync.<domain>`; otherwise `null`. */
fun syncAddressOfSite(site: String): String? {
    val text = site.trim()
    if (!text.startsWith("https://", ignoreCase = true)) return null
    val host = text.substring("https://".length).substringBefore('/').substringBefore(':').lowercase()
    return if (host.isNotEmpty()) "https://sync.$host" else null
}

/** `https://<site>/join?c=<code>` — a link messengers recognise; the app opens it via App Links. */
fun httpsJoinLink(site: String, code: String): String = site.trimEnd('/') + "/join?c=" + code

/** Reads a join link; `null` for anything else, for a code that is not 8 letters or digits, or a server that is not http(s). */
fun parseJoinLink(raw: String): JoinLink? {
    val text = raw.trim()
    val query = when {
        text.startsWith(JOIN_PREFIX, ignoreCase = true) -> text.substring(JOIN_PREFIX.length).takeIf { it.startsWith("?") } ?: return null
        text.startsWith("https://", ignoreCase = true) -> {
            val path = text.substring("https://".length).dropWhile { it != '/' }
            if (!path.startsWith("/join?")) return null
            path.substring("/join".length)
        }
        else -> return null
    }
    val params = query.substring(1).substringBefore('#').split('&').mapNotNull { part ->
        val index = part.indexOf('=')
        if (index <= 0) null else part.substring(0, index) to percentDecode(part.substring(index + 1))
    }.toMap()
    val code = (params["code"] ?: params["c"])?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.length == INVITE_CODE_LENGTH } ?: return null
    // An https link never carries its own server (the `server` parameter is ignored): its host gives `https://sync.<host>`.
    val server = if (text.startsWith(JOIN_PREFIX, ignoreCase = true)) {
        params["server"]?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    } else {
        syncAddressOfSite("https://" + text.substring("https://".length).substringBefore('/'))
    }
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
