package app.moneta.server

import app.moneta.sync.protocol.api.ApiError
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import java.sql.Timestamp
import java.util.UUID
import kotlin.time.Clock

class ApiException(val status: HttpStatusCode, val error: String, message: String? = null) : Exception(message ?: error)

suspend fun ApplicationCall.respondError(status: HttpStatusCode, error: String, message: String? = null) =
    respond(status, ApiError(error, message))

fun Clock.millis(): Long = now().toEpochMilliseconds()

fun ts(millis: Long): Timestamp = Timestamp(millis)

fun parseUuid(text: String?): UUID? = try {
    text?.let(UUID::fromString)
} catch (_: IllegalArgumentException) {
    null
}

/** Лимит тела срабатывает внутри чтения, так что 413 может прийти обёрнутым в другое исключение. */
internal fun Throwable.isTooLarge(): Boolean =
    generateSequence(this) { it.cause }.any { it is io.ktor.server.plugins.PayloadTooLargeException }
