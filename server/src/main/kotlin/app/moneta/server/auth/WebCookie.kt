package app.moneta.server.auth

import io.ktor.http.Cookie
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin

private const val NAME = "moneta_web"

/** Дольше 400 дней браузеры не хранят; срок продлевается при каждом открытии страницы. */
private const val MAX_AGE_SECONDS = 400 * 24 * 3_600

internal fun ApplicationCall.webCookie(): String? = request.cookies[NAME]?.takeIf(String::isNotEmpty)

/**
 * Вход браузера: странице не виден, с чужих сайтов не уходит. В cookie, а не в `localStorage`: записанное скриптом Safari
 * стирает через неделю без захода на сайт.
 */
internal fun ApplicationCall.rememberWebToken(token: String) = setWebCookie(token, MAX_AGE_SECONDS)

internal fun ApplicationCall.forgetWebCookie() = setWebCookie("", 0)

private fun ApplicationCall.setWebCookie(value: String, maxAge: Int) = response.cookies.append(
    Cookie(
        name = NAME,
        value = value,
        maxAge = maxAge,
        path = "/v1",
        // Без TLS сервер работает только на своей машине; Safari не хранит там Secure-cookie.
        secure = request.origin.scheme == "https",
        httpOnly = true,
        extensions = mapOf("SameSite" to "Strict"),
    ),
)
