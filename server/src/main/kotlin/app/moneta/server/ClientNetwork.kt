package app.moneta.server

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.netty.util.NetUtil

/** Ключ лимитов: с какой сети пришёл запрос. */
internal fun ApplicationCall.clientNetwork(): String = clientNetwork(request.origin.remoteAddress)

/**
 * IPv4 — сам адрес, IPv6 — сеть /64: она целиком у одного абонента, и по адресу лимит обходился бы сменой адреса.
 * Адрес только разбирается, без обращений к DNS; не адрес остаётся как есть.
 */
internal fun clientNetwork(address: String): String {
    val bytes = NetUtil.createByteArrayFromIpAddressString(address) ?: return address
    val mappedV4 = bytes.size == 16 && (0..9).all { bytes[it].toInt() == 0 } && bytes[10].toInt() == -1 && bytes[11].toInt() == -1
    return when {
        bytes.size == 4 -> bytes.joinToString(".") { it.toUByte().toString() }
        mappedV4 -> bytes.drop(12).joinToString(".") { it.toUByte().toString() }
        else -> bytes.take(8).joinToString("") { "%02x".format(it) } + "/64"
    }
}
